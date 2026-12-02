package net.plebmc.shop;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

/**
 * friends.yml: each player's friends (with their own favorite, note and group
 * for each), friend requests both ways, blocked players, friend groups,
 * recently played with, their friend settings and their latest activity.
 * Kept in memory and saved like players.yml (see {@link Store}).
 */
final class FriendStore {

	/** One side of a friendship: what this player set for that friend. */
	static final class Link {
		long since;
		boolean favorite;
		String note = "";
		String group = "";
	}

	/** Someone this player shared a server with. */
	static final class Recent {
		String name = "";
		String server = "";
		long at;
	}

	/** Something a player did, for their friends' activity feed. */
	static final class Event {
		long at;
		/** online, offline, server, friend, win, quest */
		String kind = "";
		String text = "";
		String server = "";
	}

	/** Who may join a player's server without an invite. */
	static final String JOIN_FRIENDS = "friends", JOIN_FAVORITES = "favorites", JOIN_NOBODY = "nobody";
	/** Which friends' online and offline popups a player gets. */
	static final String ALERTS_ALL = "all", ALERTS_FAVORITES = "favorites", ALERTS_OFF = "off";

	static final class Data {
		final Map<UUID, Link> friends = new LinkedHashMap<>();
		/** Requests to this player: who and when. */
		final Map<UUID, Long> incoming = new LinkedHashMap<>();
		/** Requests this player sent. */
		final Map<UUID, Long> outgoing = new LinkedHashMap<>();
		final Set<UUID> blocked = new LinkedHashSet<>();
		final List<String> groups = new ArrayList<>();
		final Map<UUID, Recent> recent = new LinkedHashMap<>();
		final List<Event> activity = new ArrayList<>();
		/** Anyone may send this player a request. */
		boolean requests = true;
		String join = JOIN_FRIENDS;
		/** Friends see which server this player is on. */
		boolean showServer = true;
		String alerts = ALERTS_ALL;
		/** The last server this player was on (shown with "last seen"). */
		String lastServer = "";

		boolean empty() {
			return friends.isEmpty() && incoming.isEmpty() && outgoing.isEmpty() && blocked.isEmpty() && groups.isEmpty()
					&& recent.isEmpty() && activity.isEmpty() && requests && JOIN_FRIENDS.equals(join) && showServer
					&& ALERTS_ALL.equals(alerts) && lastServer.isEmpty();
		}
	}

	private final File file;
	private final Logger log;
	private final Map<UUID, Data> players = new HashMap<>();
	private boolean dirty;

	FriendStore(File file, Logger log) {
		this.file = file;
		this.log = log;
		load();
	}

	private static UUID uuid(String s) {
		try {
			return UUID.fromString(s);
		} catch (IllegalArgumentException | NullPointerException e) {
			return null;
		}
	}

	private void load() {
		players.clear();
		if (file == null || !file.exists()) {
			return;
		}
		Cfg root;
		try {
			root = Cfg.load(file);
		} catch (IOException | RuntimeException e) {
			log.severe("Could not read " + file + ": " + e);
			file.renameTo(new File(file.getPath() + ".broken-" + System.currentTimeMillis()));
			return;
		}
		Cfg all = root.section("players");
		if (all == null) {
			return;
		}
		for (String key : all.keys()) {
			UUID id = uuid(key);
			Cfg s = all.section(key);
			if (id == null || s == null) {
				continue;
			}
			Data d = new Data();
			Cfg fr = s.section("friends");
			if (fr != null) {
				for (String k : fr.keys()) {
					UUID f = uuid(k);
					Cfg l = fr.section(k);
					if (f == null || l == null) {
						continue;
					}
					Link link = new Link();
					link.since = l.num("since", 0);
					link.favorite = l.bool("favorite", false);
					link.note = l.str("note", "");
					link.group = l.str("group", "");
					d.friends.put(f, link);
				}
			}
			readTimes(s.section("incoming"), d.incoming);
			readTimes(s.section("outgoing"), d.outgoing);
			for (String b : s.list("blocked")) {
				UUID u = uuid(b);
				if (u != null) {
					d.blocked.add(u);
				}
			}
			d.groups.addAll(s.list("groups"));
			Cfg rc = s.section("recent");
			if (rc != null) {
				for (String k : rc.keys()) {
					UUID u = uuid(k);
					Cfg r = rc.section(k);
					if (u == null || r == null) {
						continue;
					}
					Recent x = new Recent();
					x.name = r.str("name", "");
					x.server = r.str("server", "");
					x.at = r.num("at", 0);
					d.recent.put(u, x);
				}
			}
			Cfg ac = s.section("activity");
			if (ac != null) {
				for (String k : ac.keys()) {
					Cfg a = ac.section(k);
					if (a == null) {
						continue;
					}
					Event e = new Event();
					e.at = a.num("at", 0);
					e.kind = a.str("kind", "");
					e.text = a.str("text", "");
					e.server = a.str("server", "");
					d.activity.add(e);
				}
			}
			d.requests = s.bool("settings.requests", true);
			d.join = s.str("settings.join", JOIN_FRIENDS);
			d.showServer = s.bool("settings.show-server", true);
			d.alerts = s.str("settings.alerts", ALERTS_ALL);
			d.lastServer = s.str("last-server", "");
			players.put(id, d);
		}
	}

	private static void readTimes(Cfg c, Map<UUID, Long> out) {
		if (c == null) {
			return;
		}
		for (String k : c.keys()) {
			UUID u = uuid(k);
			if (u != null) {
				out.put(u, c.num(k, 0));
			}
		}
	}

	Data get(UUID id) {
		return players.computeIfAbsent(id, k -> new Data());
	}

	Data peek(UUID id) {
		return players.get(id);
	}

	void changed() {
		dirty = true;
	}

	void saveIfDirty() {
		if (dirty) {
			save();
		}
	}

	synchronized void save() {
		if (file == null) {
			dirty = false;
			return;
		}
		Map<String, Object> all = new LinkedHashMap<>();
		for (Map.Entry<UUID, Data> e : players.entrySet()) {
			Data d = e.getValue();
			if (d.empty()) {
				continue;
			}
			Map<String, Object> m = new LinkedHashMap<>();
			if (!d.friends.isEmpty()) {
				Map<String, Object> fr = new LinkedHashMap<>();
				for (Map.Entry<UUID, Link> f : d.friends.entrySet()) {
					Link l = f.getValue();
					Map<String, Object> x = new LinkedHashMap<>();
					x.put("since", l.since);
					if (l.favorite) {
						x.put("favorite", true);
					}
					if (!l.note.isEmpty()) {
						x.put("note", l.note);
					}
					if (!l.group.isEmpty()) {
						x.put("group", l.group);
					}
					fr.put(f.getKey().toString(), x);
				}
				m.put("friends", fr);
			}
			if (!d.incoming.isEmpty()) {
				m.put("incoming", times(d.incoming));
			}
			if (!d.outgoing.isEmpty()) {
				m.put("outgoing", times(d.outgoing));
			}
			if (!d.blocked.isEmpty()) {
				List<String> b = new ArrayList<>();
				for (UUID u : d.blocked) {
					b.add(u.toString());
				}
				m.put("blocked", b);
			}
			if (!d.groups.isEmpty()) {
				m.put("groups", new ArrayList<>(d.groups));
			}
			if (!d.recent.isEmpty()) {
				Map<String, Object> rc = new LinkedHashMap<>();
				for (Map.Entry<UUID, Recent> r : d.recent.entrySet()) {
					Map<String, Object> x = new LinkedHashMap<>();
					x.put("name", r.getValue().name);
					x.put("server", r.getValue().server);
					x.put("at", r.getValue().at);
					rc.put(r.getKey().toString(), x);
				}
				m.put("recent", rc);
			}
			if (!d.activity.isEmpty()) {
				Map<String, Object> ac = new LinkedHashMap<>();
				int i = 0;
				for (Event ev : d.activity) {
					Map<String, Object> x = new LinkedHashMap<>();
					x.put("at", ev.at);
					x.put("kind", ev.kind);
					x.put("text", ev.text);
					if (!ev.server.isEmpty()) {
						x.put("server", ev.server);
					}
					ac.put("e" + (i++), x);
				}
				m.put("activity", ac);
			}
			Map<String, Object> st = new LinkedHashMap<>();
			st.put("requests", d.requests);
			st.put("join", d.join);
			st.put("show-server", d.showServer);
			st.put("alerts", d.alerts);
			m.put("settings", st);
			if (!d.lastServer.isEmpty()) {
				m.put("last-server", d.lastServer);
			}
			all.put(e.getKey().toString(), m);
		}
		Map<String, Object> root = new LinkedHashMap<>();
		root.put("players", all);
		DumperOptions opt = new DumperOptions();
		opt.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
		try {
			File parent = file.getParentFile();
			if (parent != null) {
				parent.mkdirs();
			}
			File tmp = new File(file.getPath() + ".tmp");
			try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
				new Yaml(opt).dump(root, w);
			}
			if (!tmp.renameTo(file)) {
				file.delete();
				if (!tmp.renameTo(file)) {
					throw new IOException("could not replace " + file);
				}
			}
			dirty = false;
		} catch (IOException ex) {
			log.severe("Could not save " + file + ": " + ex);
		}
	}

	private static Map<String, Object> times(Map<UUID, Long> in) {
		Map<String, Object> out = new LinkedHashMap<>();
		for (Map.Entry<UUID, Long> e : in.entrySet()) {
			out.put(e.getKey().toString(), e.getValue());
		}
		return out;
	}
}
