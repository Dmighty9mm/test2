package net.plebmc.client.cosmetics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Friends screen's data, as PlebioAPI last sent it on {@code plebmc:shop}
 * ({@code {"type":"friends",...}}): friends with their status, requests both
 * ways, invites, recently played with, blocked players, groups, the activity
 * feed, search results, a profile preview and the player's friend settings.
 * The proxy owns all of it and checks every action; this only shows it.
 */
public final class FriendList {

	/** A player in one of the lists. Fields a list doesn't use stay empty. */
	public static final class Person {
		public final String uuid;
		public final String name;
		public final boolean online;
		/** The server they're on now ("" when offline or hidden). */
		public final String server;
		/** The server they were last on, for offline friends. */
		public final String lastServer;
		/** When they were last online (local ms), 0 if unknown or online. */
		public final long seenAt;
		/** Friends since (local ms), 0 when not a friend. */
		public final long since;
		/** When it happened (requests, recent, feed; local ms). */
		public final long at;
		public final boolean favorite;
		public final String note;
		public final String group;
		/** On PlebClient. */
		public final boolean client;
		/** The proxy will let this player join them now. */
		public final boolean canJoin;
		public final boolean friend;
		/** This player sent them a request. */
		public final boolean pending;
		/** They sent this player a request. */
		public final boolean incoming;
		public final boolean blocked;
		/** Feed entries: online, offline, server, friend, win, quest. */
		public final String kind;
		public final String text;
		/** Invites: seconds left when it arrived. */
		public final long expiresAt;
		// profile preview only
		public final int mutual;
		public final List<String> mutualNames;
		public final int friendCount;
		public final Map<String, String> wearing;
		public final String latest;
		public final long latestAt;

		Person(Map<?, ?> m, long now) {
			uuid = str(m.get("uuid"), "");
			name = str(m.get("name"), "?");
			online = Boolean.TRUE.equals(m.get("online"));
			server = str(m.get("server"), "");
			lastServer = str(m.get("lastServer"), "");
			seenAt = m.containsKey("seenAgo") ? now - 1000L * num(m.get("seenAgo")) : 0;
			since = m.containsKey("since") ? now - 1000L * num(m.get("since")) : 0;
			at = m.containsKey("ago") ? now - 1000L * num(m.get("ago")) : 0;
			favorite = Boolean.TRUE.equals(m.get("favorite"));
			note = str(m.get("note"), "");
			group = str(m.get("group"), "");
			client = Boolean.TRUE.equals(m.get("client"));
			canJoin = Boolean.TRUE.equals(m.get("canJoin"));
			friend = m.containsKey("since") || Boolean.TRUE.equals(m.get("friend"));
			pending = Boolean.TRUE.equals(m.get("pending"));
			incoming = Boolean.TRUE.equals(m.get("incoming"));
			blocked = Boolean.TRUE.equals(m.get("blocked"));
			kind = str(m.get("kind"), "");
			text = str(m.get("text"), "");
			expiresAt = m.containsKey("expiresIn") ? now + 1000L * num(m.get("expiresIn")) : 0;
			mutual = (int) num(m.get("mutual"));
			List<String> mn = new ArrayList<>();
			if (m.get("mutualNames") instanceof List) {
				for (Object o : (List<?>) m.get("mutualNames")) {
					if (o instanceof String) {
						mn.add((String) o);
					}
				}
			}
			mutualNames = Collections.unmodifiableList(mn);
			friendCount = (int) num(m.get("friendCount"));
			Map<String, String> w = new LinkedHashMap<>();
			if (m.get("wearing") instanceof Map) {
				for (Map.Entry<?, ?> e : ((Map<?, ?>) m.get("wearing")).entrySet()) {
					if (e.getValue() instanceof String) {
						w.put(String.valueOf(e.getKey()), (String) e.getValue());
					}
				}
			}
			wearing = Collections.unmodifiableMap(w);
			latest = str(m.get("latest"), "");
			latestAt = m.containsKey("latestAgo") ? now - 1000L * num(m.get("latestAgo")) : 0;
		}
	}

	/** The server answered at all. */
	public boolean known;
	/** Friends are on for this network. */
	public boolean enabled = true;
	/** Not signed in yet: the proxy won't show the lists. */
	public boolean locked;
	public List<Person> friends = Collections.emptyList();
	public List<Person> incoming = Collections.emptyList();
	public List<Person> outgoing = Collections.emptyList();
	public List<Person> blocked = Collections.emptyList();
	public List<Person> recent = Collections.emptyList();
	public List<Person> feed = Collections.emptyList();
	public List<Person> invites = Collections.emptyList();
	public List<Person> search = Collections.emptyList();
	public String query = "";
	public List<String> groups = Collections.emptyList();
	public List<String> reasons = Collections.emptyList();
	/** The last profile preview, and whose it is. */
	public Person profile;
	public int max = 200;
	// settings
	public boolean allowRequests = true;
	public boolean showServer = true;
	/** friends, favorites or nobody */
	public String join = "friends";
	/** all, favorites or off */
	public String alerts = "all";
	/** The answer to the last action. */
	public String message;
	public boolean messageOk;
	public long messageAt;
	public boolean pending;
	public int version;

	void clear() {
		known = locked = pending = false;
		enabled = true;
		friends = incoming = outgoing = blocked = recent = feed = invites = search = Collections.emptyList();
		groups = reasons = Collections.emptyList();
		profile = null;
		message = null;
		query = "";
		version++;
	}

	private static List<Person> people(Object o, long now) {
		List<Person> out = new ArrayList<>();
		if (o instanceof List) {
			for (Object e : (List<?>) o) {
				if (e instanceof Map && ((Map<?, ?>) e).get("uuid") instanceof String) {
					out.add(new Person((Map<?, ?>) e, now));
				}
			}
		}
		return Collections.unmodifiableList(out);
	}

	private static List<String> strings(Object o) {
		List<String> out = new ArrayList<>();
		if (o instanceof List) {
			for (Object e : (List<?>) o) {
				if (e instanceof String) {
					out.add((String) e);
				}
			}
		}
		return Collections.unmodifiableList(out);
	}

	/** One {"type":"friends"} message. Every field is optional; missing ones keep their value. */
	void update(Map<?, ?> m) {
		long now = System.currentTimeMillis();
		known = true;
		if (m.containsKey("enabled")) {
			enabled = !Boolean.FALSE.equals(m.get("enabled"));
		}
		locked = Boolean.TRUE.equals(m.get("locked"));
		if (m.containsKey("friends")) {
			friends = people(m.get("friends"), now);
		}
		if (m.containsKey("incoming")) {
			incoming = people(m.get("incoming"), now);
		}
		if (m.containsKey("outgoing")) {
			outgoing = people(m.get("outgoing"), now);
		}
		if (m.containsKey("blocked")) {
			blocked = people(m.get("blocked"), now);
		}
		if (m.containsKey("recent")) {
			recent = people(m.get("recent"), now);
		}
		if (m.containsKey("feed")) {
			feed = people(m.get("feed"), now);
		}
		if (m.containsKey("invites")) {
			invites = people(m.get("invites"), now);
		}
		if (m.containsKey("search")) {
			search = people(m.get("search"), now);
			query = str(m.get("query"), "");
		}
		if (m.containsKey("groups")) {
			groups = strings(m.get("groups"));
		}
		if (m.containsKey("reasons")) {
			reasons = strings(m.get("reasons"));
		}
		if (m.containsKey("max")) {
			max = (int) Math.max(1, num(m.get("max")));
		}
		if (m.containsKey("profile")) {
			profile = m.get("profile") instanceof Map ? new Person((Map<?, ?>) m.get("profile"), now) : null;
		}
		if (m.get("friend") instanceof Map) {
			// one friend changed (online, offline, switched server)
			Person p = new Person((Map<?, ?>) m.get("friend"), now);
			List<Person> fs = new ArrayList<>(friends);
			boolean found = false;
			for (int i = 0; i < fs.size(); i++) {
				if (fs.get(i).uuid.equals(p.uuid)) {
					fs.set(i, p);
					found = true;
				}
			}
			if (!found) {
				fs.add(p);
			}
			friends = Collections.unmodifiableList(fs);
		}
		if (m.get("settings") instanceof Map) {
			Map<?, ?> s = (Map<?, ?>) m.get("settings");
			allowRequests = !Boolean.FALSE.equals(s.get("requests"));
			showServer = !Boolean.FALSE.equals(s.get("showServer"));
			join = str(s.get("join"), join);
			alerts = str(s.get("alerts"), alerts);
		}
		if (m.containsKey("message")) {
			message = str(m.get("message"), null);
			messageOk = !Boolean.FALSE.equals(m.get("ok"));
			messageAt = now;
			pending = false;
		}
		version++;
	}

	// ==================== queries ====================

	public Person friend(String uuid) {
		for (Person p : friends) {
			if (p.uuid.equals(uuid)) {
				return p;
			}
		}
		return null;
	}

	public int onlineCount() {
		int n = 0;
		for (Person p : friends) {
			if (p.online) {
				n++;
			}
		}
		return n;
	}

	/** Requests and invites waiting for an answer (the badge on the Friends door). */
	public int waiting() {
		return incoming.size() + invites.size();
	}

	/** The last action's answer while it's fresh (8 seconds), else null. */
	public String recentMessage() {
		return message != null && System.currentTimeMillis() - messageAt < 8000 ? message : null;
	}

	/** "just now", "5m ago", "3h ago", "2d ago" for a local time. */
	public static String ago(long at) {
		if (at <= 0) {
			return "";
		}
		long s = Math.max(0, (System.currentTimeMillis() - at) / 1000);
		if (s < 60) {
			return "just now";
		}
		if (s < 3600) {
			return s / 60 + "m ago";
		}
		if (s < 86400) {
			return s / 3600 + "h ago";
		}
		if (s < 86400L * 60) {
			return s / 86400 + "d ago";
		}
		return s / (86400L * 30) + "mo ago";
	}

	/** "3 days", "5 months" for how long two players have been friends. */
	public static String duration(long since) {
		long d = Math.max(0, (System.currentTimeMillis() - since) / 86_400_000L);
		if (d < 1) {
			return "today";
		}
		if (d < 60) {
			return d + (d == 1 ? " day" : " days");
		}
		long mo = d / 30;
		if (mo < 24) {
			return mo + " months";
		}
		return d / 365 + " years";
	}

	private static String str(Object o, String def) {
		return o instanceof String ? (String) o : def;
	}

	private static long num(Object o) {
		return o instanceof Number ? ((Number) o).longValue() : 0;
	}
}
