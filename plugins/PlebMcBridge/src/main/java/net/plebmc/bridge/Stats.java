package net.plebmc.bridge;

import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/**
 * Sends this server's game stats (PlebNite wins, PlebRPG levels, ...) to the
 * PlebMc Panel, which shows them per player and as leaderboards. Each stat is
 * read from a PlaceholderAPI placeholder ({@code %battleroyalex_kills%}) or a
 * vanilla statistic ({@code statistic:MOB_KILLS}); add {@code /20} to divide
 * (play time in ticks to seconds). Online players are sent every few minutes
 * and when they leave.
 */
final class Stats {

	private final PlebMcBridge plugin;
	final boolean enabled;
	/** enabled: true in the config, even if something else is missing */
	private final boolean wanted;
	private final boolean off;
	/** also post straight to the panel (enabled: true with a panel-url and key) */
	private final boolean direct;
	/** how many places of each ajLeaderboards board to send */
	private final int top;
	private final String url;
	private final String key;
	final String game;
	private final int every;
	/** stat id to where its number comes from, in config order */
	final Map<String, String> values = new LinkedHashMap<>();
	private final Map<String, String> labels = new LinkedHashMap<>();
	/** name to stats, filled on the main thread and sent off it */
	private final Map<String, Map<String, Double>> pending = new LinkedHashMap<>();
	private long lastWarn;

	Stats(PlebMcBridge plugin, ConfigurationSection c) {
		this.plugin = plugin;
		String u = c == null ? "" : c.getString("panel-url", "");
		url = u.replaceAll("/+$", "");
		key = c == null ? "" : c.getString("key", "");
		game = c == null ? "" : c.getString("game", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "");
		every = c == null ? 300 : Math.max(30, c.getInt("every-seconds", 300));
		ConfigurationSection v = c == null ? null : c.getConfigurationSection("values");
		if (v != null) {
			for (String id : v.getKeys(false)) {
				ConfigurationSection one = v.getConfigurationSection(id);
				String sid = id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
				if (one != null) { // kills: {value: '%...%', label: Kills}
					values.put(sid, one.getString("value", ""));
					if (one.getString("label") != null) {
						labels.put(sid, one.getString("label"));
					}
				} else {
					values.put(sid, v.getString(id, ""));
				}
			}
		}
		wanted = c != null && c.getBoolean("enabled", false);
		off = c != null && c.getBoolean("off", false);
		top = c == null ? 100 : Math.max(0, Math.min(200, c.getInt("ajleaderboards-top", 100)));
		// stats go through the proxy (PlebioAPI passes them to the website), so nothing has to be set up here
		enabled = !off && !game.isEmpty() && !values.isEmpty();
		direct = enabled && wanted && !url.isEmpty() && !key.isEmpty();
	}

	/** Why nothing is being sent, or null when stats are on. */
	String problem() {
		if (enabled) {
			return null;
		}
		if (off) {
			return "stats.off is true";
		}
		if (game.isEmpty()) {
			return "stats.game is empty (plebnite, plebrpg, ...)";
		}
		return "stats.values is empty";
	}

	void start() {
		if (!enabled) {
			plugin.getLogger().warning("Not sending stats to the website: " + problem() + ". See stats: in config.yml.");
			return;
		}
		// a first look warms ajLeaderboards up, so the first real batch has every board
		Bukkit.getScheduler().runTaskLater(plugin, this::leaderboards, 20L * 20);
		Bukkit.getScheduler().runTaskTimer(plugin, this::sendAll, 20L * 60, 20L * every);
		plugin.getLogger().info("Sending " + game + " stats (" + String.join(", ", values.keySet())
				+ ") to the website through the proxy" + (direct ? " and straight to " + url : "") + ".");
	}

	/** when the last batch went out (ms) */
	private long lastSent;
	private boolean retrying;

	/** On the main thread: the leaderboards' top players and everyone online, sent now. */
	void sendAll() {
		leaderboards();
		for (Player p : Bukkit.getOnlinePlayers()) {
			collect(p);
		}
		if (!Bukkit.getOnlinePlayers().isEmpty()) {
			lastSent = System.currentTimeMillis();
		}
		flush();
		// ajLeaderboards answers "loading" the first time a place is asked for: look again shortly after
		if (boards.containsValue(0) && !retrying) {
			retrying = true;
			Bukkit.getScheduler().runTaskLater(plugin, () -> {
				sendAll();
				retrying = false;
			}, 20L * 15);
		}
	}

	/** Someone joined: when nothing went out for a while (an empty server can't send), send soon. */
	void joined() {
		if (enabled && System.currentTimeMillis() - lastSent > 60_000L) {
			lastSent = System.currentTimeMillis();
			Bukkit.getScheduler().runTaskLater(plugin, this::sendAll, 20L * 10);
		}
	}

	private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
	private static final Pattern BOARD = Pattern.compile("^%([A-Za-z0-9_.:\\-]+)%$");
	/** stat id to how many players ajLeaderboards had for it at the last look */
	final Map<String, Integer> boards = new LinkedHashMap<>();

	/**
	 * ajLeaderboards already keeps every player's numbers, online or not. For each
	 * stat that is one placeholder ({@code %battleroyalex_kills%}), its board of the
	 * same name is read through ajLeaderboards' own placeholders, so the website
	 * gets the same top players the server's leaderboards show.
	 */
	void leaderboards() {
		boards.clear();
		if (!enabled || top == 0 || Bukkit.getPluginManager().getPlugin("ajLeaderboards") == null) {
			return;
		}
		for (Map.Entry<String, String> e : values.entrySet()) {
			String src = e.getValue() == null ? "" : e.getValue().trim();
			double div = 1;
			Matcher d = DIVIDE.matcher(src);
			if (d.matches() && !d.group(1).isEmpty()) {
				src = d.group(1).trim();
				div = Double.parseDouble(d.group(2));
				div = div == 0 ? 1 : div;
			}
			Matcher m = BOARD.matcher(src);
			if (!m.matches()) {
				continue;
			}
			int found = 0;
			for (int pos = 1; pos <= top; pos++) {
				String at = "%ajlb_lb_" + m.group(1) + "_" + pos + "_alltime_";
				String name = placeholders(null, at + "name%");
				name = name == null ? "" : name.replaceAll("§.", "").trim();
				if (!NAME.matcher(name).matches() || name.equals("---")) {
					break; // the end of the board, or it doesn't exist or is still loading
				}
				Double v = number(placeholders(null, at + "rawvalue%"));
				if (v == null) {
					v = number(placeholders(null, at + "value%"));
				}
				if (v == null) {
					continue;
				}
				pending.computeIfAbsent(name, k -> new LinkedHashMap<>()).put(e.getKey(), v / div);
				found++;
			}
			boards.put(e.getKey(), found);
		}
	}

	/** On the main thread: read one player's stats now. */
	void collect(Player p) {
		if (!enabled) {
			return;
		}
		Map<String, Double> got = read(p);
		if (!got.isEmpty()) {
			pending.computeIfAbsent(p.getName(), k -> new LinkedHashMap<>()).putAll(got);
		}
	}

	Map<String, Double> read(Player p) {
		Map<String, Double> got = new LinkedHashMap<>();
		for (Map.Entry<String, String> e : values.entrySet()) {
			Double d = value(p, e.getValue());
			if (d != null) {
				got.put(e.getKey(), d);
			}
		}
		return got;
	}

	private static final Pattern DIVIDE = Pattern.compile("^(.*?)\\s*/\\s*([0-9.]+)\\s*$");

	static Double value(Player p, String src) {
		if (src == null || src.trim().isEmpty()) {
			return null;
		}
		double div = 1;
		Matcher m = DIVIDE.matcher(src);
		if (m.matches() && !m.group(1).isEmpty()) {
			src = m.group(1);
			div = Double.parseDouble(m.group(2));
			if (div == 0) {
				div = 1;
			}
		}
		String text;
		if (src.startsWith("statistic:")) {
			text = statistic(p, src.substring("statistic:".length()).trim());
		} else if (src.contains("%")) {
			text = placeholders(p, src);
		} else {
			text = src;
		}
		Double d = number(text);
		return d == null ? null : d / div;
	}

	private static String statistic(Player p, String name) {
		try {
			@SuppressWarnings({ "unchecked", "rawtypes" })
			Class<? extends Enum> st = (Class<? extends Enum>) Class.forName("org.bukkit.Statistic");
			@SuppressWarnings("unchecked")
			Object e = Enum.valueOf(st, name.toUpperCase(Locale.ROOT));
			Method get = p.getClass().getMethod("getStatistic", st);
			return String.valueOf(get.invoke(p, e));
		} catch (Throwable t) {
			return null;
		}
	}

	private static Method papi;
	private static boolean noPapi;

	private static String placeholders(Player p, String text) {
		if (noPapi) {
			return null;
		}
		try {
			if (papi == null) {
				papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI").getMethod("setPlaceholders",
						Class.forName("org.bukkit.OfflinePlayer"), String.class);
			}
			String out = (String) papi.invoke(null, p, text);
			return out == null || out.equals(text) ? null : out;
		} catch (ClassNotFoundException | NoSuchMethodException e) {
			noPapi = true;
			return null;
		} catch (Throwable t) {
			return null;
		}
	}

	private static final Pattern DURATION = Pattern.compile("(\\d+)\\s*([dhms])", Pattern.CASE_INSENSITIVE);
	private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");

	/** The number in a placeholder's text: "1,234", "12.5", "§a7", or a time like "0D-2H-45M-10S" (as seconds). */
	static Double number(String text) {
		if (text == null) {
			return null;
		}
		String t = text.replaceAll("§.", "").replace(",", "").trim();
		if (t.isEmpty()) {
			return null;
		}
		if (t.matches("(?i)^(\\d+\\s*[dhms][\\s:\\-,]*)+$")) {
			long secs = 0;
			Matcher m = DURATION.matcher(t);
			while (m.find()) {
				long n = Long.parseLong(m.group(1));
				switch (Character.toLowerCase(m.group(2).charAt(0))) {
				case 'd': secs += n * 86400; break;
				case 'h': secs += n * 3600; break;
				case 'm': secs += n * 60; break;
				default: secs += n;
				}
			}
			return (double) secs;
		}
		Matcher m = NUMBER.matcher(t);
		return m.find() ? Double.valueOf(m.group()) : null;
	}

	/** On the main thread: send what was collected (off the main thread). */
	void flush() {
		flush(null);
	}

	/** The same, and tells {@code then} how it went (null = sent). */
	void flush(java.util.function.Consumer<String> then) {
		if (!enabled || pending.isEmpty()) {
			if (then != null) {
				then.accept(enabled ? "Nothing to send: none of the stats gave a number." : "Sending is off: " + problem());
			}
			return;
		}
		// plugin messages ride on a player's connection
		Player carrier = null;
		for (Player p : Bukkit.getOnlinePlayers()) {
			carrier = p;
			break;
		}
		if (carrier == null && !direct) {
			if (pending.size() > 2000) {
				pending.clear();
			}
			if (then != null) {
				then.accept("Nobody is online to carry the stats to the proxy. They go out when someone joins.");
			}
			return;
		}
		if (carrier != null) {
			for (String part : parts(game, labels, pending, 20000)) {
				plugin.sendRaw(carrier, "{\"stats\":" + part + "}");
			}
		}
		String body = direct ? json(game, labels, pending) : null;
		pending.clear();
		if (body != null) {
			Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
				String said = post(body);
				if (said != null) {
					warn(said);
				}
			});
		}
		if (then != null) {
			then.accept(null);
		}
	}

	/** The players split into messages of about {@code max} characters, so each fits in a plugin message. */
	static java.util.List<String> parts(String game, Map<String, String> labels, Map<String, Map<String, Double>> players, int max) {
		java.util.List<String> out = new java.util.ArrayList<>();
		Map<String, Map<String, Double>> some = new LinkedHashMap<>();
		int size = 0;
		for (Map.Entry<String, Map<String, Double>> e : players.entrySet()) {
			int one = 40 + e.getKey().length() + e.getValue().size() * 30;
			if (!some.isEmpty() && size + one > max) {
				out.add(json(game, labels, some));
				some = new LinkedHashMap<>();
				size = 0;
			}
			some.put(e.getKey(), e.getValue());
			size += one;
		}
		if (!some.isEmpty()) {
			out.add(json(game, labels, some));
		}
		return out;
	}

	static String json(String game, Map<String, String> labels, Map<String, Map<String, Double>> players) {
		StringBuilder b = new StringBuilder("{\"game\":").append(quote(game)).append(",\"labels\":{");
		boolean first = true;
		for (Map.Entry<String, String> e : labels.entrySet()) {
			b.append(first ? "" : ",").append(quote(e.getKey())).append(':').append(quote(e.getValue()));
			first = false;
		}
		b.append("},\"players\":[");
		first = true;
		for (Map.Entry<String, Map<String, Double>> e : players.entrySet()) {
			b.append(first ? "" : ",").append("{\"name\":").append(quote(e.getKey())).append(",\"stats\":{");
			first = false;
			boolean f2 = true;
			for (Map.Entry<String, Double> s : e.getValue().entrySet()) {
				double v = s.getValue();
				b.append(f2 ? "" : ",").append(quote(s.getKey())).append(':')
						.append(v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v) : String.valueOf(v));
				f2 = false;
			}
			b.append("}}");
		}
		return b.append("]}").toString();
	}

	private static String quote(String s) {
		StringBuilder b = new StringBuilder("\"");
		for (char c : s.toCharArray()) {
			if (c == '"' || c == '\\') {
				b.append('\\').append(c);
			} else if (c < 0x20) {
				b.append(String.format("\\u%04x", (int) c));
			} else {
				b.append(c);
			}
		}
		return b.append('"').toString();
	}

	/** Sends one batch. Null when the panel saved it, or what went wrong in words an owner can act on. */
	private String post(String body) {
		try {
			HttpURLConnection c = (HttpURLConnection) new URL(url + "/api/server/stats").openConnection();
			c.setRequestMethod("POST");
			c.setConnectTimeout(5000);
			c.setReadTimeout(10000);
			c.setDoOutput(true);
			c.setInstanceFollowRedirects(false);
			c.setRequestProperty("Content-Type", "application/json");
			c.setRequestProperty("Authorization", "Bearer " + key);
			// some web hosts turn away Java's own "Java/1.8" agent
			c.setRequestProperty("User-Agent", "PlebMcBridge");
			try (OutputStream out = c.getOutputStream()) {
				out.write(body.getBytes(StandardCharsets.UTF_8));
			}
			int code = c.getResponseCode();
			String type = String.valueOf(c.getContentType());
			c.disconnect();
			return answer(code, type, url);
		} catch (Exception e) {
			return "Could not reach the panel at " + url + " (" + e + "). Check stats.panel-url.";
		}
	}

	/** What a reply to our stats means: null when they were saved. */
	static String answer(int code, String type, String url) {
		if (code == 200 && type.toLowerCase(Locale.ROOT).contains("json")) {
			return null;
		}
		if (code == 401) {
			return "The panel refused stats.key. It must be the panel's PANEL_STATS_KEY.";
		}
		if (code == 200 || code == 404 || code == 405 || (code >= 300 && code < 400)) {
			return "There is no PlebMc panel at " + url + " (it answered " + code
					+ "). Set stats.panel-url to the website's own address, like https://client.plebmc.top";
		}
		return "The panel said " + code + " to our stats.";
	}

	private void warn(String m) {
		long now = System.currentTimeMillis();
		if (now - lastWarn > 600_000L) { // once every 10 minutes at most
			lastWarn = now;
			plugin.getLogger().warning(m);
		}
	}
}
