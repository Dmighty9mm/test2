package net.plebmc.shop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * The friends system behind the PlebClient's Friends screen: requests,
 * favorites, notes, groups, online status with the server each friend is on,
 * last seen, an activity feed, popups, invites, joining a friend's server,
 * profile previews, recently played with, blocking and reports.
 * <p>
 * Everything goes over {@code plebmc:shop} as {@code {"type":"friends",...}}
 * (the protocol is in docs/PLEBMC.md). {@link ShopCore} owns this object and
 * calls it under its own lock, so nothing here is synchronized itself.
 */
final class Friends {

	/** What the friends system needs from the shop core. */
	interface Host {
		/** The player's client speaks plebmc:shop (PlebClient). */
		boolean client(UUID p);

		/** A message on plebmc:shop (only reaches PlebClient players). */
		void send(UUID p, Map<String, Object> m);

		/** A popup on PlebClient, a chat line for other clients. */
		void popup(UUID p, String title, String message);

		/** The player's name, online or from players.yml, or null. */
		String name(UUID p);

		/** When the player was last online (ms), 0 if never. */
		long seen(UUID p);

		/** What the player wears, as item names by slot. */
		Map<String, String> wearing(UUID p);

		/** Every player the network has seen. */
		List<UUID> known();
	}

	static final String REPORT_PERMISSION = "plebio.reports";
	static final List<String> REPORT_REASONS = Collections.unmodifiableList(
			Arrays.asList("cheating", "chat", "griefing", "name", "skin", "teaming", "other"));
	static final int MAX_NOTE = 100;
	static final int MAX_GROUP_NAME = 16;
	static final int MAX_GROUPS = 8;
	static final int MAX_ACTIVITY = 20;
	static final int FEED_SIZE = 40;
	static final int SEARCH_SIZE = 12;
	private static final long REPORT_EVERY_MS = 60_000L;
	private static final long SAME_REPORT_MS = 10 * 60_000L;
	/** Online popups for a friend who flickers (server restart, reconnect): at most one a minute. */
	private static final long ONLINE_ALERT_EVERY_MS = 60_000L;

	private final ShopCore.Net net;
	private final Host host;
	private final Logger log;
	final FriendStore store;
	private Cfg config;

	boolean enabled = true;
	int maxFriends = 200;
	int maxRequests = 50;
	long inviteMs = 5 * 60_000L;
	int recentSize = 20;
	/** Where reports go besides the log (the panel); set by the proxy plugin. */
	Consumer<Map<String, Object>> reports;

	/** Pending invites: invited player to (inviter to {server, until}). */
	private final Map<UUID, Map<UUID, Invite>> invites = new HashMap<>();
	private final Map<UUID, Long> lastReport = new HashMap<>();
	private final Map<String, Long> lastReportOf = new HashMap<>();
	private final Map<UUID, Long> lastOnlineAlert = new HashMap<>();

	static final class Invite {
		final String server;
		final long until;

		Invite(String server, long until) {
			this.server = server;
			this.until = until;
		}
	}

	Friends(ShopCore.Net net, Host host, FriendStore store, Cfg config, Logger log) {
		this.net = net;
		this.host = host;
		this.store = store;
		this.log = log;
		load(config);
	}

	void load(Cfg cfg) {
		config = cfg;
		enabled = cfg.bool("friends.enabled", true);
		maxFriends = Math.max(1, cfg.integer("friends.max-friends", 200));
		maxRequests = Math.max(1, cfg.integer("friends.max-requests", 50));
		inviteMs = Math.max(1, cfg.integer("friends.invite-minutes", 5)) * 60_000L;
		recentSize = Math.max(0, Math.min(100, cfg.integer("friends.recently-played", 20)));
	}

	private String msg(String key, String def) {
		return config.str("friends.messages." + key, def);
	}

	// ==================== helpers ====================

	private String name(UUID p) {
		String n = host.name(p);
		return n == null || n.isEmpty() ? "Someone" : n;
	}

	private boolean online(UUID p) {
		return net.online().contains(p);
	}

	private boolean friends(UUID a, UUID b) {
		FriendStore.Data d = store.peek(a);
		return d != null && d.friends.containsKey(b);
	}

	private boolean blocks(UUID a, UUID b) {
		FriendStore.Data d = store.peek(a);
		return d != null && d.blocked.contains(b);
	}

	/** The server a friend sees for this player, or null when offline or hidden. */
	private String shownServer(UUID p) {
		FriendStore.Data d = store.peek(p);
		if (d != null && !d.showServer) {
			return null;
		}
		return net.server(p);
	}

	/** Finds a player by name: online first, then everyone the network has seen. */
	UUID find(String name) {
		if (name == null) {
			return null;
		}
		String n = name.trim();
		if (n.isEmpty()) {
			return null;
		}
		for (UUID o : net.online()) {
			if (n.equalsIgnoreCase(net.name(o))) {
				return o;
			}
		}
		for (UUID o : host.known()) {
			if (n.equalsIgnoreCase(host.name(o))) {
				return o;
			}
		}
		return null;
	}

	private static UUID uuid(Object o) {
		if (!(o instanceof String)) {
			return null;
		}
		try {
			return UUID.fromString((String) o);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	/** A player named by "uuid" or "name" in a client message. */
	private UUID target(Map<?, ?> m) {
		UUID u = uuid(m.get("uuid"));
		return u != null ? u : find(m.get("name") instanceof String ? (String) m.get("name") : null);
	}

	private static String clean(Object o, int max) {
		if (!(o instanceof String)) {
			return "";
		}
		String s = ((String) o).replaceAll("[\\u0000-\\u001f\\u007f§]", "").trim();
		return s.length() > max ? s.substring(0, max) : s;
	}

	private static String plain(String s) {
		return s == null ? "" : s.replaceAll("(?i)[&§][0-9a-fk-or]", "");
	}

	// ==================== lifecycle ====================

	/** The player is on a backend server (first join or a switch). */
	void connected(UUID p, String from, boolean firstJoin) {
		if (!enabled) {
			return;
		}
		String server = net.server(p);
		FriendStore.Data d = store.peek(p);
		if (d != null && server != null && !server.equals(d.lastServer)) {
			d.lastServer = server;
			store.changed();
		}
		if (d == null || d.friends.isEmpty()) {
			return;
		}
		if (firstJoin) {
			event(p, "online", "came online", server);
			long now = net.now();
			Long last = lastOnlineAlert.get(p);
			boolean alert = last == null || now - last > ONLINE_ALERT_EVERY_MS;
			lastOnlineAlert.put(p, now);
			for (UUID f : d.friends.keySet()) {
				if (!online(f)) {
					continue;
				}
				if (alert && wantsAlert(f, p)) {
					String where = shownServer(p);
					host.popup(f, msg("online-title", "&aFriend online"), msg("online-message", "%player% is online")
							.replace("%player%", name(p)) + (where == null ? "" : " (" + where + ")"));
				}
				pushFriend(f, p);
			}
		} else {
			if (d.showServer && server != null) {
				event(p, "server", "joined " + server, server);
			}
			for (UUID f : d.friends.keySet()) {
				if (online(f)) {
					pushFriend(f, p);
				}
			}
		}
	}

	/** The player left the network. */
	void quit(UUID p, String server) {
		invites.remove(p);
		for (Map<UUID, Invite> m : invites.values()) {
			m.remove(p); // invites to a server whose host left are no use
		}
		lastReport.remove(p);
		if (!enabled) {
			return;
		}
		FriendStore.Data d = store.peek(p);
		if (d == null) {
			return;
		}
		if (server != null && !server.isEmpty()) {
			d.lastServer = server;
			store.changed();
		}
		if (d.friends.isEmpty()) {
			return;
		}
		event(p, "offline", "went offline", null);
		for (UUID f : d.friends.keySet()) {
			if (!online(f) || f.equals(p)) {
				continue;
			}
			if (wantsAlert(f, p) && config.bool("friends.offline-popups", true)) {
				host.popup(f, msg("offline-title", "&7Friend offline"), msg("offline-message", "%player% went offline")
						.replace("%player%", name(p)));
			}
			// the player is gone from net.online() only after this returns: say offline explicitly
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("type", "friends");
			Map<String, Object> e = friendJson(f, p, store.get(f).friends.get(p));
			e.put("online", false);
			e.remove("server");
			e.put("seenAgo", 0L);
			e.put("canJoin", false);
			m.put("friend", e);
			host.send(f, m);
		}
	}

	/** Every minute: who played together (recently played with). */
	void minute() {
		if (!enabled || recentSize == 0) {
			return;
		}
		long now = net.now();
		Map<String, List<UUID>> byServer = new HashMap<>();
		for (UUID o : net.online()) {
			String s = net.server(o);
			if (s != null) {
				byServer.computeIfAbsent(s, k -> new ArrayList<>()).add(o);
			}
		}
		for (Map.Entry<String, List<UUID>> e : byServer.entrySet()) {
			List<UUID> ps = e.getValue();
			// a busy lobby isn't "playing with" anyone: only servers with a match-sized crowd count
			if (ps.size() < 2 || ps.size() > config.integer("friends.recently-played-max-players", 40)) {
				continue;
			}
			for (UUID a : ps) {
				if (!host.client(a)) {
					continue; // only PlebClient players have a Recent tab
				}
				FriendStore.Data d = store.get(a);
				for (UUID b : ps) {
					if (a.equals(b)) {
						continue;
					}
					FriendStore.Recent r = d.recent.remove(b);
					if (r == null) {
						r = new FriendStore.Recent();
					}
					r.name = name(b);
					r.server = e.getKey();
					r.at = now;
					d.recent.put(b, r); // most recent last
				}
				while (d.recent.size() > recentSize) {
					Iterator<UUID> it = d.recent.keySet().iterator();
					it.next();
					it.remove();
				}
				store.changed();
			}
		}
	}

	/** A quest event from a backend: wins go in the activity feed. */
	void progress(UUID p, String server, String type) {
		if (enabled && "win".equals(type)) {
			event(p, "win", "won a match" + (server == null ? "" : " on " + server), server);
		}
	}

	/** A finished quest, for the activity feed. */
	void quest(UUID p, String questName) {
		if (enabled) {
			event(p, "quest", "finished the quest " + plain(questName), null);
		}
	}

	private boolean wantsAlert(UUID viewer, UUID about) {
		FriendStore.Data v = store.peek(viewer);
		if (v == null || FriendStore.ALERTS_OFF.equals(v.alerts)) {
			return false;
		}
		if (FriendStore.ALERTS_FAVORITES.equals(v.alerts)) {
			FriendStore.Link l = v.friends.get(about);
			return l != null && l.favorite;
		}
		return true;
	}

	/** Adds to the player's activity (only kept for players with friends). */
	private void event(UUID p, String kind, String text, String server) {
		FriendStore.Data d = store.peek(p);
		if (d == null || d.friends.isEmpty()) {
			return;
		}
		if (server != null && !d.showServer) {
			server = null;
			if ("server".equals(kind)) {
				return;
			}
			text = text.replaceAll(" on .*$", "");
		}
		FriendStore.Event e = new FriendStore.Event();
		e.at = net.now();
		e.kind = kind;
		e.text = text;
		e.server = server == null ? "" : server;
		d.activity.add(e);
		while (d.activity.size() > MAX_ACTIVITY) {
			d.activity.remove(0);
		}
		store.changed();
	}

	// ==================== messages from the client ====================

	/** {"type":"friends","action":...} from a PlebClient player who has signed in. */
	void fromClient(UUID p, Map<?, ?> m) {
		if (!enabled) {
			Map<String, Object> r = new LinkedHashMap<>();
			r.put("type", "friends");
			r.put("enabled", false);
			host.send(p, r);
			return;
		}
		String action = m.get("action") instanceof String ? ((String) m.get("action")).toLowerCase(Locale.ROOT) : "open";
		UUID t = target(m);
		String result;
		switch (action) {
		case "open":
			sendAll(p);
			return;
		case "search":
			search(p, clean(m.get("query"), 16));
			return;
		case "profile":
			profile(p, t);
			return;
		case "add":
			result = t == null ? "!" + msg("unknown-player", "Nobody called %name% has played here").replace("%name%",
					clean(m.get("name"), 16)) : add(p, t);
			break;
		case "accept":
			result = accept(p, t);
			break;
		case "decline":
			result = decline(p, t);
			break;
		case "cancel":
			result = cancel(p, t);
			break;
		case "remove":
			result = remove(p, t);
			break;
		case "favorite":
			result = favorite(p, t, !Boolean.FALSE.equals(m.get("on")));
			break;
		case "note":
			result = note(p, t, clean(m.get("text"), MAX_NOTE));
			break;
		case "group":
			result = group(p, t, clean(m.get("group"), MAX_GROUP_NAME));
			break;
		case "group-create":
			result = groupCreate(p, clean(m.get("group"), MAX_GROUP_NAME));
			break;
		case "group-delete":
			result = groupDelete(p, clean(m.get("group"), MAX_GROUP_NAME));
			break;
		case "block":
			result = t == null ? "!Unknown player" : block(p, t);
			break;
		case "unblock":
			result = unblock(p, t);
			break;
		case "report":
			result = t == null ? "!Unknown player" : report(p, t, clean(m.get("reason"), 16), clean(m.get("details"), 200));
			break;
		case "invite":
			result = invite(p, t);
			break;
		case "join":
			result = join(p, t);
			break;
		case "settings":
			result = settings(p, m);
			break;
		default:
			return;
		}
		answer(p, result);
	}

	/** Tells the client how an action went, then sends the fresh lists. */
	private void answer(UUID p, String result) {
		if (result == null) {
			return;
		}
		boolean ok = !result.startsWith("!");
		Map<String, Object> m = full(p);
		m.put("ok", ok);
		m.put("message", ok ? result : result.substring(1));
		host.send(p, m);
	}

	// ==================== actions ====================

	String add(UUID p, UUID t) {
		if (t == null) {
			return "!Unknown player";
		}
		if (t.equals(p)) {
			return "!" + msg("self", "You can't add yourself");
		}
		FriendStore.Data d = store.get(p);
		String tn = name(t);
		if (d.friends.containsKey(t)) {
			return "!" + tn + " is already your friend";
		}
		if (d.blocked.contains(t)) {
			return "!Unblock " + tn + " first";
		}
		if (d.incoming.containsKey(t)) {
			return accept(p, t); // they asked first: that's a yes
		}
		if (d.outgoing.containsKey(t)) {
			return "!You already asked " + tn;
		}
		FriendStore.Data o = store.get(t);
		if (o.blocked.contains(p) || !o.requests) {
			// never tell someone they're blocked
			return "!" + msg("not-accepting", "%name% isn't taking friend requests").replace("%name%", tn);
		}
		if (d.friends.size() >= maxFriends) {
			return "!" + msg("full", "Your friends list is full (%max%)").replace("%max%", Integer.toString(maxFriends));
		}
		if (o.friends.size() >= maxFriends) {
			return "!" + tn + "'s friends list is full";
		}
		if (d.outgoing.size() >= maxRequests) {
			return "!You have " + maxRequests + " requests waiting: cancel some first";
		}
		if (o.incoming.size() >= maxRequests) {
			return "!" + tn + " has too many requests waiting";
		}
		long now = net.now();
		d.outgoing.put(t, now);
		o.incoming.put(p, now);
		store.changed();
		if (online(t)) {
			host.popup(t, msg("request-title", "&bFriend request"), msg("request-message",
					"%player% wants to be friends (Right Shift > Friends)").replace("%player%", name(p)));
			sendAll(t);
		}
		return "Friend request sent to " + tn;
	}

	String accept(UUID p, UUID t) {
		FriendStore.Data d = store.get(p);
		if (t == null || !d.incoming.containsKey(t)) {
			return "!No request from that player";
		}
		FriendStore.Data o = store.get(t);
		d.incoming.remove(t);
		o.outgoing.remove(p);
		if (d.friends.size() >= maxFriends) {
			store.changed();
			return "!" + msg("full", "Your friends list is full (%max%)").replace("%max%", Integer.toString(maxFriends));
		}
		long now = net.now();
		FriendStore.Link a = new FriendStore.Link();
		a.since = now;
		FriendStore.Link b = new FriendStore.Link();
		b.since = now;
		d.friends.put(t, a);
		o.friends.put(p, b);
		// a request the other way is answered too
		d.outgoing.remove(t);
		o.incoming.remove(p);
		store.changed();
		event(p, "friend", "is now friends with " + name(t), null);
		event(t, "friend", "is now friends with " + name(p), null);
		if (online(t)) {
			host.popup(t, msg("accepted-title", "&aNew friend"), msg("accepted-message", "%player% accepted your friend request")
					.replace("%player%", name(p)));
			sendAll(t);
		}
		return "You and " + name(t) + " are now friends";
	}

	String decline(UUID p, UUID t) {
		FriendStore.Data d = store.get(p);
		if (t == null || d.incoming.remove(t) == null) {
			return "!No request from that player";
		}
		FriendStore.Data o = store.peek(t);
		if (o != null) {
			o.outgoing.remove(p);
		}
		store.changed();
		if (online(t)) {
			sendAll(t); // their Sent list loses it, quietly
		}
		return "Declined " + name(t) + "'s request";
	}

	String cancel(UUID p, UUID t) {
		FriendStore.Data d = store.get(p);
		if (t == null || d.outgoing.remove(t) == null) {
			return "!No request to that player";
		}
		FriendStore.Data o = store.peek(t);
		if (o != null) {
			o.incoming.remove(p);
		}
		store.changed();
		if (online(t)) {
			sendAll(t);
		}
		return "Cancelled your request to " + name(t);
	}

	String remove(UUID p, UUID t) {
		FriendStore.Data d = store.get(p);
		if (t == null || d.friends.remove(t) == null) {
			return "!Not on your friends list";
		}
		FriendStore.Data o = store.peek(t);
		if (o != null) {
			o.friends.remove(p);
		}
		dropInvites(p, t);
		store.changed();
		if (online(t)) {
			sendAll(t);
		}
		return "Removed " + name(t) + " from your friends";
	}

	private void dropInvites(UUID a, UUID b) {
		Map<UUID, Invite> ia = invites.get(a);
		if (ia != null) {
			ia.remove(b);
		}
		Map<UUID, Invite> ib = invites.get(b);
		if (ib != null) {
			ib.remove(a);
		}
	}

	String favorite(UUID p, UUID t, boolean on) {
		FriendStore.Link l = t == null ? null : store.get(p).friends.get(t);
		if (l == null) {
			return "!Not on your friends list";
		}
		l.favorite = on;
		store.changed();
		return on ? name(t) + " is a favorite" : name(t) + " is no longer a favorite";
	}

	String note(UUID p, UUID t, String text) {
		FriendStore.Link l = t == null ? null : store.get(p).friends.get(t);
		if (l == null) {
			return "!Not on your friends list";
		}
		l.note = text;
		store.changed();
		return text.isEmpty() ? "Note removed" : "Note saved";
	}

	private static String findGroup(List<String> groups, String g) {
		for (String x : groups) {
			if (x.equalsIgnoreCase(g)) {
				return x;
			}
		}
		return null;
	}

	String group(UUID p, UUID t, String g) {
		FriendStore.Data d = store.get(p);
		FriendStore.Link l = t == null ? null : d.friends.get(t);
		if (l == null) {
			return "!Not on your friends list";
		}
		if (!g.isEmpty()) {
			String have = findGroup(d.groups, g);
			if (have == null) {
				if (d.groups.size() >= MAX_GROUPS) {
					return "!You can have " + MAX_GROUPS + " groups at most";
				}
				d.groups.add(g);
				have = g;
			}
			g = have;
		}
		l.group = g;
		store.changed();
		return g.isEmpty() ? name(t) + " is in no group" : name(t) + " is in " + g;
	}

	String groupCreate(UUID p, String g) {
		if (g.isEmpty()) {
			return "!Give the group a name";
		}
		FriendStore.Data d = store.get(p);
		if (findGroup(d.groups, g) != null) {
			return "!You already have a group called " + g;
		}
		if (d.groups.size() >= MAX_GROUPS) {
			return "!You can have " + MAX_GROUPS + " groups at most";
		}
		d.groups.add(g);
		store.changed();
		return "Made the group " + g;
	}

	String groupDelete(UUID p, String g) {
		FriendStore.Data d = store.get(p);
		String have = findGroup(d.groups, g);
		if (have == null) {
			return "!No group called " + g;
		}
		d.groups.remove(have);
		for (FriendStore.Link l : d.friends.values()) {
			if (l.group.equalsIgnoreCase(have)) {
				l.group = "";
			}
		}
		store.changed();
		return "Deleted the group " + have;
	}

	String block(UUID p, UUID t) {
		if (t.equals(p)) {
			return "!You can't block yourself";
		}
		FriendStore.Data d = store.get(p);
		if (d.blocked.contains(t)) {
			return "!" + name(t) + " is already blocked";
		}
		d.blocked.add(t);
		boolean wasFriend = d.friends.remove(t) != null;
		d.incoming.remove(t);
		d.outgoing.remove(t);
		FriendStore.Data o = store.peek(t);
		if (o != null) {
			o.friends.remove(p);
			o.incoming.remove(p);
			o.outgoing.remove(p);
		}
		dropInvites(p, t);
		store.changed();
		if (online(t) && (wasFriend || o != null)) {
			sendAll(t);
		}
		return "Blocked " + name(t) + ": they can't add you, invite you or join you";
	}

	String unblock(UUID p, UUID t) {
		FriendStore.Data d = store.get(p);
		if (t == null || !d.blocked.remove(t)) {
			return "!That player isn't blocked";
		}
		store.changed();
		return "Unblocked " + name(t);
	}

	String report(UUID p, UUID t, String reason, String details) {
		if (t.equals(p)) {
			return "!You can't report yourself";
		}
		reason = reason.toLowerCase(Locale.ROOT);
		if (!REPORT_REASONS.contains(reason)) {
			reason = "other";
		}
		long now = net.now();
		Long last = lastReport.get(p);
		if (last != null && now - last < REPORT_EVERY_MS) {
			return "!Wait a minute before sending another report";
		}
		String key = p + ">" + t;
		Long same = lastReportOf.get(key);
		if (same != null && now - same < SAME_REPORT_MS) {
			return "!You already reported " + name(t) + ". Staff will look at it";
		}
		lastReport.put(p, now);
		lastReportOf.put(key, now);
		Map<String, Object> r = new LinkedHashMap<>();
		r.put("reporter", p.toString());
		r.put("reporterName", name(p));
		r.put("target", t.toString());
		r.put("targetName", name(t));
		r.put("reason", reason);
		r.put("details", details);
		String server = net.server(t);
		if (server == null) {
			server = net.server(p);
		}
		r.put("server", server == null ? "" : server);
		r.put("at", now);
		if (log != null) {
			log.info("Report: " + name(p) + " reported " + name(t) + " for " + reason + (details.isEmpty() ? "" : ": " + details)
					+ (server == null ? "" : " (" + server + ")"));
		}
		if (reports != null) {
			reports.accept(r);
		}
		String line = msg("report-staff", "&c[Report] &f%reporter% &7reported &f%player% &7for &e%reason%&7: %details%")
				.replace("%reporter%", name(p)).replace("%player%", name(t)).replace("%reason%", reason)
				.replace("%details%", details.isEmpty() ? "-" : details);
		for (UUID o : net.online()) {
			if (!o.equals(p) && (net.hasPermission(o, REPORT_PERMISSION) || net.hasPermission(o, ShopCore.ADMIN))) {
				net.chat(o, ShopCore.color(line));
			}
		}
		return "Thanks: your report on " + name(t) + " went to the staff";
	}

	String invite(UUID p, UUID t) {
		if (t == null || !friends(p, t)) {
			return "!You can only invite friends";
		}
		if (!online(t)) {
			return "!" + name(t) + " is offline";
		}
		String server = net.server(p);
		if (server == null) {
			return "!You're not on a server";
		}
		if (server.equals(net.server(t))) {
			return "!" + name(t) + " is already on " + server;
		}
		invites.computeIfAbsent(t, k -> new HashMap<>()).put(p, new Invite(server, net.now() + inviteMs));
		host.popup(t, msg("invite-title", "&dServer invite"), msg("invite-message",
				"%player% invited you to %server% (Right Shift > Friends > Join)").replace("%player%", name(p))
				.replace("%server%", server));
		sendAll(t);
		return "Invited " + name(t) + " to " + server;
	}

	/** May {@code p} join {@code t}'s server right now? */
	boolean canJoin(UUID p, UUID t) {
		if (!online(t) || net.server(t) == null || !friends(p, t) || blocks(t, p)) {
			return false;
		}
		Invite inv = liveInvite(p, t);
		if (inv != null) {
			return true;
		}
		FriendStore.Data o = store.peek(t);
		if (o == null || !o.showServer || FriendStore.JOIN_NOBODY.equals(o.join)) {
			return false;
		}
		if (FriendStore.JOIN_FAVORITES.equals(o.join)) {
			FriendStore.Link l = o.friends.get(p);
			return l != null && l.favorite;
		}
		return true;
	}

	/** A live invite from t to p, or null. */
	private Invite liveInvite(UUID p, UUID t) {
		Map<UUID, Invite> m = invites.get(p);
		Invite i = m == null ? null : m.get(t);
		if (i != null && i.until < net.now()) {
			m.remove(t);
			return null;
		}
		return i;
	}

	String join(UUID p, UUID t) {
		if (t == null || !friends(p, t)) {
			return "!You can only join friends";
		}
		if (!online(t)) {
			return "!" + name(t) + " is offline";
		}
		String server = net.server(t);
		if (server != null && server.equals(net.server(p))) {
			return "!You're already on " + server;
		}
		if (!canJoin(p, t)) {
			return "!" + msg("join-closed", "%name% isn't letting friends join right now: ask for an invite")
					.replace("%name%", name(t));
		}
		Invite inv = liveInvite(p, t);
		if (inv != null) {
			invites.get(p).remove(t);
		}
		if (server == null || !net.connect(p, server)) {
			return "!Couldn't send you to " + (server == null ? "that server" : server);
		}
		return "Joining " + name(t) + " on " + server;
	}

	String settings(UUID p, Map<?, ?> m) {
		FriendStore.Data d = store.get(p);
		if (m.get("requests") instanceof Boolean) {
			d.requests = (Boolean) m.get("requests");
		}
		if (m.get("showServer") instanceof Boolean) {
			d.showServer = (Boolean) m.get("showServer");
		}
		Object j = m.get("join");
		if (FriendStore.JOIN_FRIENDS.equals(j) || FriendStore.JOIN_FAVORITES.equals(j) || FriendStore.JOIN_NOBODY.equals(j)) {
			d.join = (String) j;
		}
		Object a = m.get("alerts");
		if (FriendStore.ALERTS_ALL.equals(a) || FriendStore.ALERTS_FAVORITES.equals(a) || FriendStore.ALERTS_OFF.equals(a)) {
			d.alerts = (String) a;
		}
		store.changed();
		// friends see the server (or stop seeing it) right away
		for (UUID f : d.friends.keySet()) {
			if (online(f)) {
				pushFriend(f, p);
			}
		}
		return "Settings saved";
	}

	// ==================== what the client gets ====================

	private Map<String, Object> person(UUID viewer, UUID p) {
		Map<String, Object> e = new LinkedHashMap<>();
		e.put("uuid", p.toString());
		e.put("name", name(p));
		boolean on = online(p);
		e.put("online", on);
		long seen = host.seen(p);
		long now = net.now();
		if (!on && seen > 0) {
			e.put("seenAgo", Math.max(0, (now - seen) / 1000));
		}
		return e;
	}

	private Map<String, Object> friendJson(UUID viewer, UUID f, FriendStore.Link l) {
		Map<String, Object> e = person(viewer, f);
		boolean on = online(f);
		String server = on ? shownServer(f) : null;
		if (server != null) {
			e.put("server", server);
		}
		if (!on) {
			FriendStore.Data fd = store.peek(f);
			if (fd != null && fd.showServer && !fd.lastServer.isEmpty()) {
				e.put("lastServer", fd.lastServer);
			}
		}
		if (l != null) {
			e.put("since", Math.max(0, (net.now() - l.since) / 1000));
			e.put("favorite", l.favorite);
			e.put("note", l.note);
			e.put("group", l.group);
		}
		e.put("client", on && host.client(f));
		e.put("canJoin", on && canJoin(viewer, f) && (server == null || !server.equals(net.server(viewer))));
		return e;
	}

	/** One friend changed (came online, switched server, went offline). */
	private void pushFriend(UUID viewer, UUID f) {
		FriendStore.Data v = store.peek(viewer);
		FriendStore.Link l = v == null ? null : v.friends.get(f);
		if (l == null) {
			return;
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "friends");
		m.put("friend", friendJson(viewer, f, l));
		host.send(viewer, m);
	}

	/** Every list on the Friends screen. */
	Map<String, Object> full(UUID p) {
		FriendStore.Data d = store.get(p);
		long now = net.now();
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "friends");
		m.put("enabled", true);
		List<Map<String, Object>> fl = new ArrayList<>();
		for (Map.Entry<UUID, FriendStore.Link> e : d.friends.entrySet()) {
			fl.add(friendJson(p, e.getKey(), e.getValue()));
		}
		m.put("friends", fl);
		m.put("incoming", requests(p, d.incoming, now));
		m.put("outgoing", requests(p, d.outgoing, now));
		List<Map<String, Object>> bl = new ArrayList<>();
		for (UUID b : d.blocked) {
			Map<String, Object> e = new LinkedHashMap<>();
			e.put("uuid", b.toString());
			e.put("name", name(b));
			bl.add(e);
		}
		m.put("blocked", bl);
		m.put("groups", new ArrayList<>(d.groups));
		List<Map<String, Object>> rl = new ArrayList<>();
		List<Map.Entry<UUID, FriendStore.Recent>> rs = new ArrayList<>(d.recent.entrySet());
		Collections.reverse(rs);
		for (Map.Entry<UUID, FriendStore.Recent> e : rs) {
			if (d.blocked.contains(e.getKey())) {
				continue;
			}
			Map<String, Object> x = person(p, e.getKey());
			x.put("server", e.getValue().server);
			x.put("ago", Math.max(0, (now - e.getValue().at) / 1000));
			x.put("friend", d.friends.containsKey(e.getKey()));
			x.put("pending", d.outgoing.containsKey(e.getKey()));
			rl.add(x);
		}
		m.put("recent", rl);
		m.put("feed", feed(p, d, now));
		List<Map<String, Object>> il = new ArrayList<>();
		Map<UUID, Invite> mine = invites.get(p);
		if (mine != null) {
			for (Iterator<Map.Entry<UUID, Invite>> it = mine.entrySet().iterator(); it.hasNext();) {
				Map.Entry<UUID, Invite> e = it.next();
				if (e.getValue().until < now || !online(e.getKey())) {
					it.remove();
					continue;
				}
				Map<String, Object> x = new LinkedHashMap<>();
				x.put("uuid", e.getKey().toString());
				x.put("name", name(e.getKey()));
				x.put("server", e.getValue().server);
				x.put("expiresIn", (e.getValue().until - now) / 1000);
				il.add(x);
			}
		}
		m.put("invites", il);
		Map<String, Object> st = new LinkedHashMap<>();
		st.put("requests", d.requests);
		st.put("join", d.join);
		st.put("showServer", d.showServer);
		st.put("alerts", d.alerts);
		m.put("settings", st);
		m.put("max", maxFriends);
		m.put("reasons", REPORT_REASONS);
		return m;
	}

	private List<Map<String, Object>> requests(UUID viewer, Map<UUID, Long> in, long now) {
		List<Map<String, Object>> out = new ArrayList<>();
		for (Map.Entry<UUID, Long> e : in.entrySet()) {
			Map<String, Object> x = person(viewer, e.getKey());
			x.put("ago", Math.max(0, (now - e.getValue()) / 1000));
			out.add(x);
		}
		return out;
	}

	/** Friends' latest activity, newest first. */
	private List<Map<String, Object>> feed(UUID p, FriendStore.Data d, long now) {
		List<Object[]> all = new ArrayList<>();
		for (UUID f : d.friends.keySet()) {
			FriendStore.Data fd = store.peek(f);
			if (fd == null) {
				continue;
			}
			for (FriendStore.Event e : fd.activity) {
				all.add(new Object[] { f, e });
			}
		}
		all.sort((a, b) -> Long.compare(((FriendStore.Event) b[1]).at, ((FriendStore.Event) a[1]).at));
		List<Map<String, Object>> out = new ArrayList<>();
		for (int i = 0; i < all.size() && out.size() < FEED_SIZE; i++) {
			UUID f = (UUID) all.get(i)[0];
			FriendStore.Event e = (FriendStore.Event) all.get(i)[1];
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("uuid", f.toString());
			x.put("name", name(f));
			x.put("kind", e.kind);
			x.put("text", e.text);
			if (!e.server.isEmpty()) {
				x.put("server", e.server);
			}
			x.put("ago", Math.max(0, (now - e.at) / 1000));
			out.add(x);
		}
		return out;
	}

	void sendAll(UUID p) {
		host.send(p, full(p));
	}

	/** Players whose name starts with (or contains) the query, online first. */
	void search(UUID p, String q) {
		FriendStore.Data d = store.get(p);
		String ql = q.toLowerCase(Locale.ROOT);
		List<UUID> starts = new ArrayList<>();
		List<UUID> contains = new ArrayList<>();
		if (ql.length() >= 1) {
			java.util.Set<UUID> seen = new java.util.HashSet<>();
			List<UUID> pool = new ArrayList<>(net.online());
			pool.addAll(host.known());
			for (UUID o : pool) {
				if (o.equals(p) || !seen.add(o) || blocks(o, p)) {
					continue;
				}
				String n = host.name(o);
				if (n == null || n.isEmpty()) {
					continue;
				}
				String nl = n.toLowerCase(Locale.ROOT);
				if (nl.startsWith(ql)) {
					starts.add(o);
				} else if (nl.contains(ql)) {
					contains.add(o);
				}
			}
		}
		java.util.Comparator<UUID> order = (a, b) -> {
			int c = Boolean.compare(online(b), online(a));
			return c != 0 ? c : name(a).compareToIgnoreCase(name(b));
		};
		starts.sort(order);
		contains.sort(order);
		starts.addAll(contains);
		List<Map<String, Object>> out = new ArrayList<>();
		for (UUID o : starts) {
			if (out.size() >= SEARCH_SIZE) {
				break;
			}
			Map<String, Object> x = person(p, o);
			x.put("friend", d.friends.containsKey(o));
			x.put("pending", d.outgoing.containsKey(o));
			x.put("incoming", d.incoming.containsKey(o));
			x.put("blocked", d.blocked.contains(o));
			out.add(x);
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "friends");
		m.put("query", q);
		m.put("search", out);
		host.send(p, m);
	}

	/** The profile preview: status, server, last seen, friends since, mutual friends, what they wear. */
	void profile(UUID p, UUID t) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("type", "friends");
		if (t == null || host.name(t) == null) {
			m.put("profile", null);
			host.send(p, m);
			return;
		}
		FriendStore.Data d = store.get(p);
		FriendStore.Data o = store.peek(t);
		boolean hidden = o != null && o.blocked.contains(p);
		Map<String, Object> x = d.friends.containsKey(t) ? friendJson(p, t, d.friends.get(t)) : person(p, t);
		x.put("friend", d.friends.containsKey(t));
		x.put("pending", d.outgoing.containsKey(t));
		x.put("incoming", d.incoming.containsKey(t));
		x.put("blocked", d.blocked.contains(t));
		if (!hidden) {
			int mutual = 0;
			List<String> names = new ArrayList<>();
			if (o != null) {
				for (UUID f : o.friends.keySet()) {
					if (d.friends.containsKey(f)) {
						mutual++;
						if (names.size() < 5) {
							names.add(name(f));
						}
					}
				}
			}
			x.put("mutual", mutual);
			x.put("mutualNames", names);
			x.put("friendCount", o == null ? 0 : o.friends.size());
			x.put("wearing", host.wearing(t));
			if (o != null && !o.activity.isEmpty() && d.friends.containsKey(t)) {
				FriendStore.Event e = o.activity.get(o.activity.size() - 1);
				x.put("latest", e.text);
				x.put("latestAgo", Math.max(0, (net.now() - e.at) / 1000));
			}
		}
		m.put("profile", x);
		host.send(p, m);
	}

	// ==================== chat command (/friend) for every client ====================

	/** /friend for players on any client: add, accept, deny, remove, list, join, invite, block, unblock. */
	String command(UUID p, String[] a) {
		if (!enabled) {
			return "!Friends are turned off on this network";
		}
		String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
		UUID t = a.length > 1 ? find(a[1]) : null;
		if (a.length > 1 && t == null && !"list".equals(sub)) {
			return "!Nobody called " + a[1] + " has played here";
		}
		switch (sub) {
		case "add":
			return t == null ? "!Usage: /friend add <player>" : add(p, t);
		case "accept":
			return t == null ? "!Usage: /friend accept <player>" : accept(p, t);
		case "deny":
		case "decline":
			return t == null ? "!Usage: /friend deny <player>" : decline(p, t);
		case "remove":
			return t == null ? "!Usage: /friend remove <player>" : remove(p, t);
		case "join":
			return t == null ? "!Usage: /friend join <player>" : join(p, t);
		case "invite":
			return t == null ? "!Usage: /friend invite <player>" : invite(p, t);
		case "block":
			return t == null ? "!Usage: /friend block <player>" : block(p, t);
		case "unblock":
			return t == null ? "!Usage: /friend unblock <player>" : unblock(p, t);
		case "list": {
			FriendStore.Data d = store.get(p);
			if (d.friends.isEmpty() && d.incoming.isEmpty()) {
				return "No friends yet. Add one: /friend add <player>";
			}
			StringBuilder b = new StringBuilder();
			List<UUID> fs = new ArrayList<>(d.friends.keySet());
			fs.sort((x, y) -> Boolean.compare(online(y), online(x)));
			for (UUID f : fs) {
				if (b.length() > 0) {
					b.append("&7, ");
				}
				String s = online(f) ? shownServer(f) : null;
				b.append(online(f) ? "&a" : "&8").append(name(f)).append(s == null ? "" : " &7(" + s + ")");
			}
			String req = d.incoming.isEmpty() ? "" : " &e" + d.incoming.size() + " request(s): /friend accept <player>";
			return "Friends (" + d.friends.size() + "): " + b + req;
		}
		default:
			return "!Usage: /friend <add|accept|deny|remove|list|join|invite|block|unblock> [player]";
		}
	}
}
