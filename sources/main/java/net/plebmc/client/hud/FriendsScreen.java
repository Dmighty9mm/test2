package net.plebmc.client.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.plebmc.client.cosmetics.Cosmetics;
import net.plebmc.client.cosmetics.FriendList;
import net.plebmc.client.cosmetics.FriendList.Person;

/**
 * Right Shift > Friends. Tabs for Friends, Requests (with player search to
 * add someone), Recently played with, the friend Activity feed, Blocked and
 * Settings; a list on the left and the selected player's profile preview on
 * the right with every action for them: favorite, note, group, invite, join,
 * remove, block and report. PlebioAPI on the proxy keeps the lists and
 * checks every action; this screen only shows them and asks.
 */
public final class FriendsScreen extends PlebScreen {

	private enum Tab {
		FRIENDS("Friends", "squad"), REQUESTS("Requests", "plus"), RECENT("Recent", "clock"), ACTIVITY("Activity", "news"),
		BLOCKED("Blocked", "block"), SETTINGS("Settings", "settings");

		final String label;
		final String icon;

		Tab(String label, String icon) {
			this.label = label;
			this.icon = icon;
		}
	}

	/** Friends tab filters: All, Online, Favorites, then each group. */
	private static final String F_ALL = "All", F_ONLINE = "Online", F_FAV = "Favorites";

	private static Tab lastTab = Tab.FRIENDS;
	private Tab tab = lastTab;
	private String filter = F_ALL;
	private int wx, wy, ww, wh;
	private int listX, listY, listW, listH;
	private int paneX, paneW;
	private static final int ROW = 20;
	private final Scroll scroll = new Scroll();
	private GuiTextField search, note, newGroup, details;
	private String selected;
	/** What the pane's fields were filled for (selected + mode), so typing isn't overwritten. */
	private String paneFor;
	private boolean reporting;
	private int reasonIndex;
	private long removeArmedAt, blockArmedAt;
	private int seen = -1;
	private int ticks;
	private String lastSearch = "";
	private int searchAt = -1;

	/** Row buttons drawn this frame: {x, y, w, h} and what they do. */
	private final List<int[]> hitBoxes = new ArrayList<>();
	private final List<Runnable> hitActions = new ArrayList<>();

	private static final class Row {
		final Person p;
		/** A section title instead of a player. */
		final String section;
		/** invite, incoming, outgoing, search, recent, blocked, friend, feed */
		final String kind;

		Row(Person p, String kind) {
			this.p = p;
			this.kind = kind;
			this.section = null;
		}

		Row(String section) {
			this.p = null;
			this.kind = "section";
			this.section = section;
		}
	}

	public FriendsScreen(GuiScreen parent) {
		super(parent);
		Cosmetics.friendsOpen();
	}

	private static FriendList data() {
		return Cosmetics.friends();
	}

	private void act(String action, String uuid, Object... kv) {
		Cosmetics.friendAction(action, uuid, kv);
	}

	// ==================== lists ====================

	private String query() {
		return search == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
	}

	private List<Row> rows() {
		FriendList d = data();
		List<Row> out = new ArrayList<>();
		String q = query();
		switch (tab) {
		case FRIENDS: {
			List<Person> fs = new ArrayList<>();
			for (Person p : d.friends) {
				if (!q.isEmpty() && !p.name.toLowerCase(Locale.ROOT).contains(q) && !p.note.toLowerCase(Locale.ROOT).contains(q)
						&& !p.group.toLowerCase(Locale.ROOT).contains(q)) {
					continue;
				}
				if (F_ONLINE.equals(filter) && !p.online || F_FAV.equals(filter) && !p.favorite) {
					continue;
				}
				if (!F_ALL.equals(filter) && !F_ONLINE.equals(filter) && !F_FAV.equals(filter) && !filter.equalsIgnoreCase(p.group)) {
					continue;
				}
				fs.add(p);
			}
			fs.sort((a, b) -> {
				int c = Boolean.compare(b.favorite, a.favorite);
				if (c == 0) {
					c = Boolean.compare(b.online, a.online);
				}
				return c != 0 ? c : a.name.compareToIgnoreCase(b.name);
			});
			for (Person p : fs) {
				out.add(new Row(p, "friend"));
			}
			break;
		}
		case REQUESTS:
			if (!q.isEmpty()) {
				out.add(new Row("Players called \"" + search.getText().trim() + "\""));
				if (q.equalsIgnoreCase(d.query)) {
					for (Person p : d.search) {
						out.add(new Row(p, "search"));
					}
				}
			}
			if (!d.invites.isEmpty()) {
				out.add(new Row("Server invites"));
				for (Person p : d.invites) {
					out.add(new Row(p, "invite"));
				}
			}
			if (!d.incoming.isEmpty()) {
				out.add(new Row("Friend requests"));
				for (Person p : d.incoming) {
					out.add(new Row(p, "incoming"));
				}
			}
			if (!d.outgoing.isEmpty()) {
				out.add(new Row("Sent"));
				for (Person p : d.outgoing) {
					out.add(new Row(p, "outgoing"));
				}
			}
			break;
		case RECENT:
			for (Person p : d.recent) {
				if (q.isEmpty() || p.name.toLowerCase(Locale.ROOT).contains(q)) {
					out.add(new Row(p, "recent"));
				}
			}
			break;
		case BLOCKED:
			for (Person p : d.blocked) {
				if (q.isEmpty() || p.name.toLowerCase(Locale.ROOT).contains(q)) {
					out.add(new Row(p, "blocked"));
				}
			}
			break;
		case ACTIVITY:
			for (Person p : d.feed) {
				out.add(new Row(p, "feed"));
			}
			break;
		default:
			break;
		}
		return out;
	}

	/** Everything known about the selected player: the profile answer when it's theirs, else the list entry. */
	private Person current() {
		if (selected == null) {
			return null;
		}
		FriendList d = data();
		if (d.profile != null && d.profile.uuid.equals(selected)) {
			return d.profile;
		}
		Person f = d.friend(selected);
		if (f != null) {
			return f;
		}
		for (List<Person> l : new List[] { d.incoming, d.outgoing, d.invites, d.recent, d.search, d.blocked }) {
			for (Person p : l) {
				if (p.uuid.equals(selected)) {
					return p;
				}
			}
		}
		return null;
	}

	private void select(String uuid) {
		if (uuid == null || uuid.equals(selected)) {
			return;
		}
		selected = uuid;
		reporting = false;
		removeArmedAt = blockArmedAt = 0;
		act("profile", uuid);
		rebuild();
	}

	private boolean isFriend(String uuid) {
		return uuid != null && data().friend(uuid) != null;
	}

	private boolean has(List<Person> l, String uuid) {
		for (Person p : l) {
			if (p.uuid.equals(uuid)) {
				return true;
			}
		}
		return false;
	}

	private List<String> filters() {
		List<String> f = new ArrayList<>();
		f.add(F_ALL);
		f.add(F_ONLINE);
		f.add(F_FAV);
		f.addAll(data().groups);
		return f;
	}

	// ==================== layout ====================

	@Override
	protected void build() {
		FriendList d = data();
		seen = d.version;
		search = note = newGroup = details = null;
		ww = Math.min(this.width - 12, 460);
		wh = Math.min(this.height - 12, 290);
		wx = (this.width - ww) / 2;
		wy = (this.height - wh) / 2;
		closeButton(wx + ww - 22, wy + 10);
		Button refresh = button("", wx + ww - 42, wy + 10, 16, 16, Cosmetics::friendsOpen);
		refresh.icon("reset").style(Style.GHOST).tip("Refresh");

		// tabs
		Tab[] all = Tab.values();
		int ty = wy + 42;
		int tw = (ww - 20 - (all.length - 1) * 4) / all.length;
		for (int i = 0; i < all.length; i++) {
			Tab t = all[i];
			PlebScreen.Tab w = tab(t.label, t.icon, 0, wx + 10 + i * (tw + 4), ty, tw, 16, () -> tab == t, () -> {
				if (tab != t) {
					tab = lastTab = t;
					scroll.reset();
					if (search != null) {
						search.setText("");
					}
					rebuild();
				}
			});
			if (t == Tab.FRIENDS && !d.friends.isEmpty()) {
				w.badge = d.onlineCount() + "/" + d.friends.size();
			} else if (t == Tab.REQUESTS && d.waiting() > 0) {
				w.badge = Integer.toString(d.waiting());
				w.dot = true;
			}
		}
		if (!d.known || d.locked || !d.enabled) {
			return;
		}
		int top = ty + 24;
		if (tab == Tab.SETTINGS) {
			buildSettings(top);
			return;
		}
		boolean feed = tab == Tab.ACTIVITY;
		listX = wx + 10;
		listW = feed ? ww - 20 : Math.max(130, ww * 9 / 20);
		int listTop = top;
		if (!feed) {
			search = field(listX + 16, top + 4, listW - 20, 10, 16);
			listTop += 22;
			if (tab == Tab.FRIENDS) {
				List<String> fl = filters();
				if (!fl.contains(filter)) {
					filter = F_ALL;
				}
				choice("Show", null, listX, listTop, listW, 16, () -> filter, () -> cycleFilter(1), () -> cycleFilter(-1))
						.tip = "Online, favorites or one of your groups";
				listTop += 20;
			}
		} else {
			search = null;
		}
		listY = listTop;
		listH = wy + wh - 26 - listY;
		paneX = listX + listW + 10;
		paneW = wx + ww - 10 - paneX;
		if (!feed) {
			buildPane(top);
		}
	}

	private void cycleFilter(int dir) {
		List<String> fl = filters();
		int i = fl.indexOf(filter);
		filter = fl.get(Math.floorMod(i + dir, fl.size()));
		scroll.reset();
		rebuild();
	}

	private void buildSettings(int top) {
		FriendList d = data();
		int x = wx + 20, w = ww - 40, h = 26, y = top;
		toggle("Friend requests", "Let anyone send you a friend request", x, y, w, h, () -> d.allowRequests,
				() -> act("settings", null, "requests", !d.allowRequests));
		y += h + 4;
		toggle("Show my server", "Friends see which server you're on (off: only online or offline)", x, y, w, h,
				() -> d.showServer, () -> act("settings", null, "showServer", !d.showServer));
		y += h + 4;
		String[] joins = { "friends", "favorites", "nobody" };
		String[] joinNames = { "All friends", "My favorites", "Nobody" };
		choice("Who can join my server", "Without an invite (an invite always works)", x, y, w, h,
				() -> joinNames[Math.max(0, indexOf(joins, d.join))],
				() -> act("settings", null, "join", joins[Math.floorMod(indexOf(joins, d.join) + 1, 3)]),
				() -> act("settings", null, "join", joins[Math.floorMod(indexOf(joins, d.join) - 1, 3)]));
		y += h + 4;
		String[] alerts = { "all", "favorites", "off" };
		String[] alertNames = { "All friends", "Favorites only", "Off" };
		choice("Online popups", "A popup when a friend comes online or leaves", x, y, w, h,
				() -> alertNames[Math.max(0, indexOf(alerts, d.alerts))],
				() -> act("settings", null, "alerts", alerts[Math.floorMod(indexOf(alerts, d.alerts) + 1, 3)]),
				() -> act("settings", null, "alerts", alerts[Math.floorMod(indexOf(alerts, d.alerts) - 1, 3)]));
	}

	private static int indexOf(String[] a, String v) {
		for (int i = 0; i < a.length; i++) {
			if (a[i].equals(v)) {
				return i;
			}
		}
		return 0;
	}

	/** The selected player's actions on the right. */
	private void buildPane(int top) {
		Person p = current();
		String key = selected + (reporting ? "/report" : "");
		boolean fresh = !key.equals(paneFor);
		paneFor = key;
		note = newGroup = details = null;
		if (p == null) {
			return;
		}
		FriendList d = data();
		int x = paneX, w = paneW;
		int by = wy + wh - 26 - 40; // two button rows at the bottom of the pane
		int bw3 = (w - 8) / 3;
		if (reporting) {
			List<String> reasons = d.reasons.isEmpty() ? java.util.Arrays.asList("cheating", "chat", "other") : d.reasons;
			reasonIndex = Math.floorMod(reasonIndex, reasons.size());
			choice("Reason", null, x, top + 52, w, 18, () -> cap(reasons.get(Math.floorMod(reasonIndex, reasons.size()))), () -> {
				reasonIndex++;
				rebuild();
			}, () -> {
				reasonIndex--;
				rebuild();
			});
			details = field(x + 6, top + 80, w - 12, 10, 200);
			if (fresh) {
				details.setText("");
				details.setFocused(true);
			}
			Button send = button("Send report", x, by + 20, (w - 4) / 2, 18, () -> {
				act("report", p.uuid, "reason", reasons.get(Math.floorMod(reasonIndex, reasons.size())), "details",
						details == null ? "" : details.getText().trim());
				reporting = false;
				rebuild();
			});
			send.style(Style.DANGER).icon("flag");
			button("Back", x + (w - 4) / 2 + 4, by + 20, (w - 4) / 2, 18, () -> {
				reporting = false;
				rebuild();
			}).icon("back");
			return;
		}
		boolean friend = isFriend(p.uuid);
		boolean blocked = p.blocked || has(d.blocked, p.uuid);
		if (friend) {
			Person f = d.friend(p.uuid);
			// note
			note = field(x + 6, top + 92, w - 12, 10, 100);
			if (fresh) {
				note.setText(f.note);
			}
			// group: none, each group, then a new one
			List<String> gs = new ArrayList<>();
			gs.add("");
			gs.addAll(d.groups);
			int gi = Math.max(0, indexOfIgnoreCase(gs, f.group));
			choice("Group", null, x, top + 108, w - 64, 16, () -> f.group.isEmpty() ? "None" : f.group,
					() -> act("group", f.uuid, "group", gs.get(Math.floorMod(gi + 1, gs.size()))),
					() -> act("group", f.uuid, "group", gs.get(Math.floorMod(gi - 1, gs.size())))).tip = "Put this friend in one of your groups";
			newGroup = field(x + w - 58, top + 112, 40, 10, 16);
			if (fresh) {
				newGroup.setText("");
			}
			Button add = button("", x + w - 16, top + 108, 16, 16, this::makeGroup);
			add.icon("plus").style(Style.GHOST).tip = "Make a new group with this name and put " + f.name + " in it";
			// actions
			Button fav = button(f.favorite ? "Favorite" : "Favorite", x, by, bw3, 18, () -> act("favorite", f.uuid, "on", !f.favorite));
			fav.icon("star").style(f.favorite ? Style.PRIMARY : Style.SECONDARY).tip = f.favorite ? "Remove from favorites"
					: "Favorites are listed first and can be the only ones who may join you";
			Button inv = button("Invite", x + bw3 + 4, by, bw3, 18, () -> act("invite", f.uuid));
			inv.icon("bell").enabled = f.online;
			inv.tip = f.online ? "Ask " + f.name + " to join you on your server" : f.name + " is offline";
			Button join = button("Join", x + (bw3 + 4) * 2, by, bw3, 18, () -> act("join", f.uuid));
			join.icon("play").style(f.canJoin ? Style.PRIMARY : Style.SECONDARY).enabled = f.canJoin;
			join.tip = f.canJoin ? "Go to " + f.server : !f.online ? f.name + " is offline"
					: f.name + " isn't letting friends join right now: ask for an invite";
			boolean rArmed = System.currentTimeMillis() - removeArmedAt < 4000;
			Button rem = button(rArmed ? "Sure?" : "Remove", x, by + 22, bw3, 18, () -> {
				if (System.currentTimeMillis() - removeArmedAt < 4000) {
					removeArmedAt = 0;
					act("remove", f.uuid);
				} else {
					removeArmedAt = System.currentTimeMillis();
				}
				rebuild();
			});
			rem.icon("close").style(rArmed ? Style.DANGER : Style.SECONDARY).tip = "Remove " + f.name + " from your friends (click twice)";
		} else if (!blocked) {
			boolean incoming = p.incoming || has(d.incoming, p.uuid);
			boolean outgoing = p.pending || has(d.outgoing, p.uuid);
			if (incoming) {
				button("Accept", x, by, (w - 4) / 2, 18, () -> act("accept", p.uuid)).style(Style.PRIMARY).icon("check");
				button("Decline", x + (w - 4) / 2 + 4, by, (w - 4) / 2, 18, () -> act("decline", p.uuid)).icon("close");
			} else if (outgoing) {
				button("Cancel request", x, by, w, 18, () -> act("cancel", p.uuid)).icon("close");
			} else {
				button("Add friend", x, by, w, 18, () -> act("add", p.uuid)).style(Style.PRIMARY).icon("plus");
			}
		}
		int bx = friend ? x + bw3 + 4 : x;
		int bwB = friend ? bw3 : (w - 4) / 2;
		if (blocked) {
			button("Unblock", x, by, w, 18, () -> act("unblock", p.uuid)).icon("block");
			by += 22;
			bx = x;
			bwB = w;
		} else {
			boolean bArmed = System.currentTimeMillis() - blockArmedAt < 4000;
			Button blk = button(bArmed ? "Sure?" : "Block", bx, by + 22, bwB, 18, () -> {
				if (System.currentTimeMillis() - blockArmedAt < 4000) {
					blockArmedAt = 0;
					act("block", p.uuid);
				} else {
					blockArmedAt = System.currentTimeMillis();
				}
				rebuild();
			});
			blk.icon("block").style(bArmed ? Style.DANGER : Style.SECONDARY).tip = "They can't add you, invite you or join you (click twice)";
			bx += bwB + 4;
		}
		if (!blocked) {
			Button rep = button("Report", bx, by + 22, friend ? bw3 : (w - 4) / 2, 18, () -> {
				reporting = true;
				rebuild();
			});
			rep.icon("flag").tip = "Tell the staff about cheating, chat abuse or anything else";
		} else {
			Button rep = button("Report", x, by + 22, w, 18, () -> {
				reporting = true;
				rebuild();
			});
			rep.icon("flag");
		}
	}

	private static int indexOfIgnoreCase(List<String> l, String v) {
		for (int i = 0; i < l.size(); i++) {
			if (l.get(i).equalsIgnoreCase(v)) {
				return i;
			}
		}
		return -1;
	}

	private static String cap(String s) {
		return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private void makeGroup() {
		if (newGroup == null || selected == null) {
			return;
		}
		String g = newGroup.getText().trim();
		if (g.isEmpty()) {
			newGroup.setFocused(true);
			return;
		}
		act("group", selected, "group", g);
		newGroup.setText("");
	}

	private void saveNote() {
		if (note != null && selected != null && isFriend(selected)) {
			act("note", selected, "text", note.getText().trim());
			note.setFocused(false);
		}
	}

	// ==================== updates ====================

	@Override
	protected void tick() {
		ticks++;
		FriendList d = data();
		boolean expired = removeArmedAt != 0 && System.currentTimeMillis() - removeArmedAt > 4000
				|| blockArmedAt != 0 && System.currentTimeMillis() - blockArmedAt > 4000;
		if (expired) {
			removeArmedAt = blockArmedAt = 0;
		}
		if (d.version != seen || expired) {
			boolean typing = note != null && note.isFocused() || details != null && details.isFocused()
					|| newGroup != null && newGroup.isFocused();
			if (!typing || expired) {
				rebuild();
			} else {
				seen = d.version; // don't pull the field out from under the typing; the next change rebuilds
			}
		}
		// search for players to add, once typing pauses
		if (tab == Tab.REQUESTS && searchAt >= 0 && ticks - searchAt >= 6) {
			searchAt = -1;
			String q = search == null ? "" : search.getText().trim();
			if (!q.isEmpty() && !q.equalsIgnoreCase(lastSearch)) {
				lastSearch = q;
				act("search", null, "query", q);
			}
		}
		if (ticks % 400 == 0) {
			Cosmetics.friendsOpen(); // "last seen" and the feed stay fresh
		}
	}

	@Override
	protected void typed() {
		if (search != null && search.isFocused()) {
			scroll.reset();
			if (tab == Tab.REQUESTS) {
				searchAt = ticks;
			}
		}
	}

	@Override
	protected void keyTyped(char c, int key) {
		if (key == 28 || key == 156) { // Enter
			if (note != null && note.isFocused()) {
				saveNote();
				return;
			}
			if (newGroup != null && newGroup.isFocused()) {
				makeGroup();
				return;
			}
			if (search != null && search.isFocused() && tab == Tab.REQUESTS) {
				String q = search.getText().trim();
				if (!q.isEmpty()) {
					act("add", null, "name", q); // Enter: send the request to exactly that name
				}
				return;
			}
		}
		super.keyTyped(c, key);
	}

	// ==================== drawing ====================

	@Override
	protected void drawContent(int mx, int my, float pt) {
		hitBoxes.clear();
		hitActions.clear();
		FriendList d = data();
		Ui.window(wx, wy, ww, wh);
		String sub = !d.known ? "Your friends on PlebMc" : d.friends.isEmpty() ? "Add players to see when they're online"
				: d.onlineCount() + " online · " + d.friends.size() + (d.friends.size() == 1 ? " friend" : " friends");
		header(wx, wy, ww, "squad", "Friends", sub, false);
		int top = wy + 66;
		if (!d.known) {
			center("clock", Cosmetics.serverSupported() ? "Asking the server..." : "Join PlebMc to see your friends",
					Cosmetics.serverSupported() && ticks > 100 ? "No answer. Is PlebioAPI up to date on the proxy?"
							: "Friends live on the PlebMc network: join it, then open this again.");
			return;
		}
		if (!d.enabled) {
			center("lock", "Friends are off", "This network turned friends off.");
			return;
		}
		if (d.locked) {
			center("lock", "Sign in first", "On a cracked server anyone can use any name, so your friends show once you've signed in to your PlebMc account.");
			return;
		}
		if (tab == Tab.SETTINGS) {
			footer(d);
			return;
		}
		boolean feed = tab == Tab.ACTIVITY;
		if (!feed) {
			boolean f = search != null && search.isFocused();
			Ui.card(listX, top, listW, 18, 0xFF0D1217, f ? Ui.accent() : Ui.BORDER);
			Ui.icon(tab == Tab.REQUESTS ? "plus" : "search", listX + 4, top + 5, 1, Ui.FAINT);
			if (search != null && search.getText().isEmpty() && !f) {
				Ui.text(tab == Tab.REQUESTS ? "Add a friend: type a name" : "Search", listX + 16, top + 5, Ui.FAINT);
			}
		}
		List<Row> rs = rows();
		scroll.set(listY, listH, rs.size() * ROW);
		Ui.round(listX, listY, listW, listH, 0x40000000);
		int off = scroll.y();
		Ui.clip(listX, listY, listW, listH, this.width, this.height);
		for (int i = 0; i < rs.size(); i++) {
			int ry = listY + i * ROW - off;
			if (ry + ROW < listY || ry > listY + listH) {
				continue;
			}
			drawRow(rs.get(i), ry, mx, my);
		}
		Ui.unclip();
		scroll.drawBar(listX + listW - 4);
		if (rs.isEmpty()) {
			String empty;
			switch (tab) {
			case FRIENDS:
				empty = d.friends.isEmpty() ? "No friends yet: add some in Requests" : "Nobody matches";
				break;
			case REQUESTS:
				empty = "No requests. Type a name above to add a friend";
				break;
			case RECENT:
				empty = "Players you play with show here";
				break;
			case BLOCKED:
				empty = "You haven't blocked anyone";
				break;
			default:
				empty = "Nothing yet: your friends' games, wins and quests show here";
			}
			List<String> lines = Ui.wrap(empty, listW - 20);
			for (int i = 0; i < lines.size(); i++) {
				Ui.centered(lines.get(i), listX + listW / 2, listY + 10 + i * 10, Ui.FAINT);
			}
		}
		if (!feed) {
			drawPane(top);
		}
		footer(d);
	}

	private void footer(FriendList d) {
		String msg = d.recentMessage();
		int y = wy + wh - 18;
		if (msg != null) {
			Ui.icon(d.messageOk ? "check" : "close", wx + 10, y, 1, d.messageOk ? Ui.GOOD : Ui.BAD);
			Ui.text(Ui.fit(msg, ww - 34), wx + 22, y + 1, d.messageOk ? Ui.GOOD : Ui.BAD);
		} else if (d.pending) {
			Ui.text("Working...", wx + 10, y + 1, Ui.MUTED);
		} else if (tab == Tab.FRIENDS) {
			Ui.text(d.friends.size() + " / " + d.max + " friends", wx + 10, y + 1, Ui.FAINT);
		}
	}

	private void drawRow(Row r, int ry, int mx, int my) {
		if (r.section != null) {
			Ui.text(Ui.fit(r.section.toUpperCase(Locale.ROOT), listW - 16), listX + 6, ry + 8, Ui.FAINT);
			Ui.rect(listX + 6, ry + 18, listW - 16, 1, Ui.BORDER_SOFT);
			return;
		}
		Person p = r.p;
		boolean feed = "feed".equals(r.kind);
		boolean sel = !feed && p.uuid.equals(selected);
		boolean hov = mx >= listX && mx < listX + listW - 5 && my >= Math.max(ry, listY) && my < Math.min(ry + ROW, listY + listH);
		if (sel || hov && !feed) {
			Ui.round(listX + 2, ry + 1, listW - 9, ROW - 2, sel ? Ui.alpha(Ui.accent(), 0x40) : 0x20FFFFFF);
			if (sel) {
				Ui.rect(listX + 2, ry + 3, 2, ROW - 6, Ui.accent());
			}
		}
		if (feed) {
			int c = "win".equals(p.kind) ? Ui.GOLD : "online".equals(p.kind) || "server".equals(p.kind) ? Ui.GOOD
					: "friend".equals(p.kind) ? Ui.accent() : Ui.MUTED;
			Ui.icon(feedIcon(p.kind), listX + 6, ry + 6, 1, c);
			int nw = Ui.text(p.name, listX + 20, ry + 3, Ui.TEXT);
			Ui.text(Ui.fit(p.text, listW - 30 - nw - 70), listX + 20 + nw + 4, ry + 3, Ui.MUTED);
			String ago = FriendList.ago(p.at);
			Ui.text(ago, listX + listW - 10 - Ui.width(ago), ry + 3, Ui.FAINT);
			if (!p.server.isEmpty()) {
				Ui.text(Ui.fit(p.server, listW - 40), listX + 20, ry + 11, Ui.FAINT);
			}
			return;
		}
		boolean dot = "friend".equals(r.kind) || p.online;
		if (dot) {
			Ui.round(listX + 8, ry + 7, 5, 5, p.online ? Ui.GOOD : 0xFF3A444D);
		}
		int nx = listX + 18;
		if (p.favorite) {
			Ui.icon("star", nx, ry + 2, 1, Ui.GOLD);
			nx += 11;
		}
		int right = listX + listW - 10;
		// row buttons, right to left
		switch (r.kind) {
		case "incoming":
			right = rowButton(right, ry, "close", Ui.BAD, "Decline", () -> act("decline", p.uuid));
			right = rowButton(right, ry, "check", Ui.GOOD, "Accept", () -> act("accept", p.uuid));
			break;
		case "outgoing":
			right = rowButton(right, ry, "close", Ui.MUTED, "Cancel request", () -> act("cancel", p.uuid));
			break;
		case "invite":
			right = rowButton(right, ry, "play", Ui.GOOD, "Join " + p.server, () -> act("join", p.uuid));
			break;
		case "search":
		case "recent":
			if (p.friend || isFriend(p.uuid)) {
				right -= Ui.pillWidth("Friend");
				Ui.pill("Friend", right, ry + 4, Ui.ON_ACCENT, Ui.accent());
				right -= 4;
			} else if (p.pending || has(data().outgoing, p.uuid)) {
				right -= Ui.pillWidth("Sent");
				Ui.pill("Sent", right, ry + 4, Ui.MUTED, 0xFF0A0E12);
				right -= 4;
			} else if (p.blocked) {
				right -= Ui.pillWidth("Blocked");
				Ui.pill("Blocked", right, ry + 4, Ui.BAD, 0xFF0A0E12);
				right -= 4;
			} else {
				right = rowButton(right, ry, "plus", Ui.accent(), p.incoming ? "Accept their request" : "Send a friend request",
						() -> act(p.incoming ? "accept" : "add", p.uuid));
			}
			break;
		case "blocked":
			right = rowButton(right, ry, "block", Ui.MUTED, "Unblock", () -> act("unblock", p.uuid));
			break;
		case "friend":
			if (p.canJoin) {
				right = rowButton(right, ry, "play", Ui.GOOD, "Join " + p.server, () -> act("join", p.uuid));
			}
			if (!p.group.isEmpty()) {
				String g = Ui.fit(p.group, 50);
				right -= Ui.pillWidth(g);
				Ui.pill(g, right, ry + 4, Ui.MUTED, 0xFF0A0E12);
				right -= 4;
			}
			break;
		default:
			break;
		}
		Ui.text(Ui.fit(p.name, right - nx - 2), nx, ry + 3, p.online || !"friend".equals(r.kind) ? Ui.TEXT : Ui.MUTED);
		Ui.text(Ui.fit(rowSub(r), right - listX - 20), listX + 18, ry + 11, Ui.FAINT);
	}

	private static String feedIcon(String kind) {
		switch (kind) {
		case "win":
			return "star";
		case "quest":
			return "quests";
		case "friend":
			return "squad";
		case "server":
			return "server";
		case "offline":
			return "power";
		default:
			return "play";
		}
	}

	private String rowSub(Row r) {
		Person p = r.p;
		switch (r.kind) {
		case "friend":
			if (p.online) {
				return p.server.isEmpty() ? "Online" : "On " + p.server;
			}
			return p.seenAt > 0 ? "Seen " + FriendList.ago(p.seenAt) + (p.lastServer.isEmpty() ? "" : " on " + p.lastServer) : "Offline";
		case "incoming":
			return "Wants to be friends · " + FriendList.ago(p.at);
		case "outgoing":
			return "Sent " + FriendList.ago(p.at);
		case "invite":
			long left = Math.max(0, (p.expiresAt - System.currentTimeMillis()) / 1000);
			return "Invites you to " + p.server + " · " + (left >= 60 ? left / 60 + "m left" : left + "s left");
		case "recent":
			return p.server + " · " + FriendList.ago(p.at);
		case "search":
			return p.online ? "Online" : p.seenAt > 0 ? "Seen " + FriendList.ago(p.seenAt) : "Offline";
		case "blocked":
			return "Blocked";
		default:
			return "";
		}
	}

	/** A small icon button at the right of a row; returns the x left of it. */
	private int rowButton(int right, int ry, String icon, int color, String tip, Runnable action) {
		int x = right - 16, y = ry + 2;
		boolean hov = mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16 && mouseY >= listY && mouseY < listY + listH;
		Ui.round(x, y, 16, 16, hov ? Ui.alpha(color, 0x50) : 0x30FFFFFF);
		Ui.icon(icon, x + 4, y + 4, 1, color);
		if (hov) {
			tooltip(tip);
		}
		hitBoxes.add(new int[] { x, Math.max(y, listY), 16, Math.min(y + 16, listY + listH) - Math.max(y, listY) });
		hitActions.add(action);
		return x - 3;
	}

	private void drawPane(int top) {
		Person p = current();
		int x = paneX, w = paneW;
		if (p == null) {
			Ui.icon("user", x + w / 2 - 13, top + 30, 3, Ui.alpha(Ui.accent(), 0x60));
			Ui.centered("Pick a player", x + w / 2, top + 64, Ui.MUTED);
			Ui.centered("to see their profile", x + w / 2, top + 74, Ui.FAINT);
			return;
		}
		FriendList d = data();
		Person f = d.friend(p.uuid);
		boolean online = f != null ? f.online : p.online;
		String server = f != null ? f.server : p.server;
		// name card
		Ui.card(x, top, w, 44, Ui.RAISED, Ui.BORDER_SOFT);
		Ui.round(x + 8, top + 8, 6, 6, online ? Ui.GOOD : 0xFF3A444D);
		Ui.big(Ui.fit(p.name, (w - 70) * 2 / 3), x + 18, top + 6, 1.5f, Ui.TEXT, false);
		String state;
		if (online) {
			state = server.isEmpty() ? "Online" : "Online on " + server;
		} else {
			long seenAt = f != null ? f.seenAt : p.seenAt;
			String last = f != null ? f.lastServer : p.lastServer;
			state = seenAt > 0 ? "Last seen " + FriendList.ago(seenAt) + (last.isEmpty() ? "" : " on " + last) : "Offline";
		}
		Ui.text(Ui.fit(state, w - 16), x + 8, top + 22, online ? Ui.GOOD : Ui.MUTED);
		String tag = f != null ? (f.favorite ? "Favorite" : "Friend") : p.blocked || has(d.blocked, p.uuid) ? "Blocked"
				: p.incoming ? "Wants to be friends" : p.pending ? "Request sent" : null;
		if (tag != null) {
			int tw = Ui.pillWidth(tag);
			Ui.pill(tag, x + w - tw - 6, top + 6, Ui.ON_ACCENT, "Blocked".equals(tag) ? Ui.BAD : f != null && f.favorite ? Ui.GOLD : Ui.accent());
		}
		if ((f != null ? f.client : p.client) && online) {
			Ui.text("PlebClient", x + w - 6 - Ui.width("PlebClient"), top + 32, Ui.FAINT);
		}
		int y = top + 50;
		if (reporting) {
			Ui.text(Ui.fit("Report " + p.name + " to the staff", w), x, y, Ui.TEXT);
			Ui.text(Ui.fit("False reports can get you punished.", w), x, y + 10, Ui.FAINT);
			boolean df = details != null && details.isFocused();
			Ui.card(x, top + 76, w, 18, 0xFF0D1217, df ? Ui.BAD : Ui.BORDER);
			if (details != null && details.getText().isEmpty() && !df) {
				Ui.text("What happened? (optional)", x + 6, top + 81, Ui.FAINT);
			}
			return;
		}
		// facts
		List<String> facts = new ArrayList<>();
		if (f != null && f.since > 0) {
			facts.add("Friends for " + FriendList.duration(f.since));
		}
		boolean prof = d.profile != null && d.profile.uuid.equals(p.uuid);
		if (prof) {
			Person pr = d.profile;
			if (pr.mutual > 0) {
				facts.add(pr.mutual + " mutual: " + String.join(", ", pr.mutualNames) + (pr.mutual > pr.mutualNames.size() ? "..." : ""));
			} else if (f == null) {
				facts.add(pr.friendCount + (pr.friendCount == 1 ? " friend" : " friends"));
			}
			if (!pr.wearing.isEmpty()) {
				facts.add("Wearing " + String.join(", ", pr.wearing.values()));
			}
			if (!pr.latest.isEmpty()) {
				facts.add("Latest: " + pr.latest + " · " + FriendList.ago(pr.latestAt));
			}
		}
		int maxFacts = f != null ? 3 : 6;
		for (int i = 0; i < facts.size() && i < maxFacts; i++) {
			Ui.text(Ui.fit(facts.get(i), w), x, y + i * 10, i == 0 ? Ui.MUTED : Ui.FAINT);
		}
		if (f != null) {
			boolean nf = note != null && note.isFocused();
			Ui.card(x, top + 88, w, 18, 0xFF0D1217, nf ? Ui.accent() : Ui.BORDER);
			if (note != null && note.getText().isEmpty() && !nf) {
				Ui.icon("pencil", x + w - 14, top + 93, 1, Ui.FAINT);
				Ui.text("Private note (Enter to save)", x + 6, top + 93, Ui.FAINT);
			} else if (nf) {
				Ui.text("Enter", x + w - 6 - Ui.width("Enter"), top + 93, Ui.FAINT);
			}
			boolean gf = newGroup != null && newGroup.isFocused();
			Ui.card(x + w - 62, top + 108, 44, 16, 0xFF0D1217, gf ? Ui.accent() : Ui.BORDER);
			if (newGroup != null && newGroup.getText().isEmpty() && !gf) {
				Ui.text("New", x + w - 57, top + 112, Ui.FAINT);
			}
		}
	}

	private void center(String icon, String title, String text) {
		int cx = wx + ww / 2;
		int y = wy + 80;
		Ui.icon(icon, cx - 13, y, 3, Ui.alpha(Ui.accent(), 0x90));
		Ui.centered(title, cx, y + 34, Ui.TEXT);
		List<String> lines = Ui.wrap(text, ww - 60);
		for (int i = 0; i < lines.size(); i++) {
			Ui.centered(lines.get(i), cx, y + 46 + i * 10, Ui.MUTED);
		}
	}

	// ==================== input ====================

	@Override
	protected void clicked(int mx, int my, int button) {
		for (int i = hitBoxes.size() - 1; i >= 0; i--) {
			int[] b = hitBoxes.get(i);
			if (mx >= b[0] && mx < b[0] + b[2] && my >= b[1] && my < b[1] + b[3]) {
				click();
				hitActions.get(i).run();
				return;
			}
		}
		if (tab != Tab.ACTIVITY && tab != Tab.SETTINGS && mx >= listX && mx < listX + listW - 5 && my >= listY && my < listY + listH) {
			List<Row> rs = rows();
			int i = (my - listY + scroll.y()) / ROW;
			if (i >= 0 && i < rs.size() && rs.get(i).p != null) {
				click();
				select(rs.get(i).p.uuid);
			}
		}
	}

	@Override
	protected void scrolled(int mx, int my, int dir) {
		if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH) {
			scroll.wheel(dir);
		}
	}

	@Override
	protected void key(char c, int key) {
		// 1-6 switch tabs
		if (c >= '1' && c <= '6') {
			Tab t = Tab.values()[c - '1'];
			if (t != tab) {
				tab = lastTab = t;
				scroll.reset();
				rebuild();
			}
			return;
		}
		// up and down move through the list
		if (key == 200 || key == 208) {
			List<Row> rs = rows();
			int at = -1;
			for (int i = 0; i < rs.size(); i++) {
				if (rs.get(i).p != null && rs.get(i).p.uuid.equals(selected)) {
					at = i;
				}
			}
			int dir = key == 200 ? -1 : 1;
			for (int i = at + dir; i >= 0 && i < rs.size(); i += dir) {
				if (rs.get(i).p != null && !"feed".equals(rs.get(i).kind)) {
					select(rs.get(i).p.uuid);
					break;
				}
			}
		}
	}
}
