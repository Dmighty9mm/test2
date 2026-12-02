package net.plebmc.shop;

import java.io.File;
import java.util.*;
import java.util.logging.Logger;

import com.google.gson.Gson;

import net.plebmc.client.cosmetics.Cosmetics;
import net.plebmc.client.cosmetics.FriendList;

/**
 * The friends system: requests, accept/decline/cancel, favorites, notes,
 * groups, online status and servers, last seen, popups, invites and joining,
 * privacy settings, blocking, reports, search, profiles, recently played
 * with, the activity feed, /friend, saving to friends.yml, and the real
 * client's FriendList reading every message.
 */
public class FriendsTest {
    static int checks, failed;
    static void check(boolean ok, String what) { checks++; if (!ok) { failed++; System.out.println("FAIL " + what); } }

    /** The fake proxy, plus moving players between servers. */
    static class Net extends ShopTest.FakeNet {
        public boolean connect(UUID p, String server) {
            ShopTest.P x = online.get(p);
            if (x == null) return false;
            String from = x.server;
            x.server = server;
            core.connected(p, from, false);
            return true;
        }
    }

    static Net net;
    static ShopCore core;
    static final Gson gson = new Gson();

    static ShopTest.P join(String name, String server, boolean client) {
        ShopTest.P p = new ShopTest.P(name);
        p.server = server;
        net.online.put(p.id, p);
        if (client) core.fromClient(p.id, "{\"type\":\"open\"}");
        core.connected(p.id, null, true);
        return p;
    }

    static void move(ShopTest.P p, String to) { String from = p.server; p.server = to; core.connected(p.id, from, false); }

    static void quit(ShopTest.P p) { net.online.remove(p.id); core.quit(p.id, p.server); }

    /** A friends action from the client, past the double-click guard. */
    static Map<?, ?> act(ShopTest.P p, String action, Object... kv) throws InterruptedException {
        Thread.sleep(310);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "friends");
        m.put("action", action);
        for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        int before = p.got.size();
        core.fromClient(p.id, gson.toJson(m));
        for (int i = p.got.size() - 1; i >= before; i--) if ("friends".equals(p.got.get(i).get("type"))) return p.got.get(i);
        return null;
    }

    static Map<?, ?> lastFriends(ShopTest.P p) { return p.last("friends"); }

    @SuppressWarnings("unchecked")
    static Map<String, Object> entry(Map<?, ?> m, String list, ShopTest.P who) {
        Object l = m == null ? null : m.get(list);
        if (!(l instanceof List)) return null;
        for (Object o : (List<?>) l) if (who.id.toString().equals(((Map<?, ?>) o).get("uuid"))) return (Map<String, Object>) o;
        return null;
    }

    static String lastPopup(ShopTest.P p) {
        Map<?, ?> n = p.last("notify");
        return n == null ? "" : n.get("title") + " " + n.get("message");
    }

    static int run(File dir, Logger log) throws Exception {
        net = new Net();
        Cfg cfg = ShopTest.cfg();
        core = new ShopCore(net, new Store(new File(dir, "fr-players.yml"), log), cfg, log);
        File ff = new File(dir, "friends.yml");
        core.friendStore(new FriendStore(ff, log));
        List<Map<String, Object>> reports = new ArrayList<>();
        core.friends.reports = reports::add;

        ShopTest.P amy = join("Amy", "lobby", true);
        ShopTest.P ben = join("Ben", "lobby", true);
        ShopTest.P cal = join("Cal", "plebnite", true);
        ShopTest.P javaDan = join("Dan", "lobby", false);

        // the client asks on join; a fresh player has empty lists
        Map<?, ?> f0 = act(amy, "open");
        check(f0 != null && Boolean.TRUE.equals(f0.get("enabled")) && ((List<?>) f0.get("friends")).isEmpty()
                && f0.get("settings") instanceof Map && ((List<?>) f0.get("reasons")).contains("cheating"), "open: empty lists and settings " + f0);

        // ---- requests ----
        Map<?, ?> r = act(amy, "add", "name", "ben");
        check(Boolean.TRUE.equals(r.get("ok")) && entry(r, "outgoing", ben) != null, "request sent (name is case-insensitive): " + r.get("message"));
        check(lastPopup(ben).contains("Amy wants to be friends"), "Ben gets a popup: " + lastPopup(ben));
        check(entry(lastFriends(ben), "incoming", amy) != null, "Ben's Requests list has Amy");
        r = act(amy, "add", "name", "Ben");
        check(Boolean.FALSE.equals(r.get("ok")) && String.valueOf(r.get("message")).contains("already asked"), "no double request");
        r = act(amy, "add", "name", "Amy");
        check(Boolean.FALSE.equals(r.get("ok")), "can't add yourself");
        r = act(amy, "add", "name", "Nobody");
        check(Boolean.FALSE.equals(r.get("ok")) && String.valueOf(r.get("message")).contains("Nobody called Nobody"), "unknown name: " + r.get("message"));
        r = act(ben, "accept", "uuid", amy.id.toString());
        Map<String, Object> amyAtBen = entry(r, "friends", amy);
        check(Boolean.TRUE.equals(r.get("ok")) && amyAtBen != null && Boolean.TRUE.equals(amyAtBen.get("online"))
                && "lobby".equals(amyAtBen.get("server")) && entry(r, "incoming", amy) == null, "accepted: friends both ways, online on lobby");
        check(lastPopup(amy).contains("Ben accepted"), "Amy hears about it");
        check(entry(lastFriends(amy), "friends", ben) != null && entry(lastFriends(amy), "outgoing", ben) == null, "Amy's list has Ben, Sent is empty");
        // asking someone who asked you is a yes
        act(cal, "add", "name", "Amy");
        r = act(amy, "add", "uuid", cal.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && entry(r, "friends", cal) != null, "crossing requests: friends at once");
        // decline and cancel
        act(cal, "add", "name", "Ben");
        r = act(ben, "decline", "uuid", cal.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && entry(r, "incoming", cal) == null && entry(lastFriends(cal), "outgoing", cal) == null
                && ((List<?>) lastFriends(cal).get("outgoing")).isEmpty(), "declined, and Cal's Sent list empties quietly");
        act(cal, "add", "name", "Ben");
        r = act(cal, "cancel", "uuid", ben.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && ((List<?>) lastFriends(ben).get("incoming")).isEmpty(), "cancelled request leaves Ben's list");

        // ---- favorite, note, groups ----
        r = act(amy, "favorite", "uuid", ben.id.toString(), "on", true);
        check(Boolean.TRUE.equals(entry(r, "friends", ben).get("favorite")), "favorite");
        r = act(amy, "note", "uuid", ben.id.toString(), "text", "  owes me 5 §ccoins  ");
        check("owes me 5 ccoins".equals(entry(r, "friends", ben).get("note")), "note saved, color codes and spaces cleaned: " + entry(r, "friends", ben).get("note"));
        check("".equals(entry(lastFriends(ben), "friends", amy) == null ? "" : entry(lastFriends(ben), "friends", amy).get("note")), "notes are private");
        r = act(amy, "group", "uuid", ben.id.toString(), "group", "Squad");
        check("Squad".equals(entry(r, "friends", ben).get("group")) && ((List<?>) r.get("groups")).contains("Squad"), "group made by assigning");
        r = act(amy, "group", "uuid", cal.id.toString(), "group", "squad");
        check("Squad".equals(entry(r, "friends", cal).get("group")) && ((List<?>) r.get("groups")).size() == 1, "group names match ignoring case");
        act(amy, "group-create", "group", "PvP");
        r = act(amy, "group-delete", "group", "squad");
        check(((List<?>) r.get("groups")).equals(Arrays.asList("PvP")) && "".equals(entry(r, "friends", ben).get("group")), "deleting a group ungroups its friends");
        r = act(amy, "note", "uuid", javaDan.id.toString(), "text", "x");
        check(Boolean.FALSE.equals(r.get("ok")), "notes only for friends");

        // ---- status: switching servers, going offline, last seen ----
        int before = amy.got.size();
        move(ben, "plebnite");
        Map<?, ?> upd = null;
        for (int i = before; i < amy.got.size(); i++) if (amy.got.get(i).get("friend") instanceof Map) upd = (Map<?, ?>) amy.got.get(i).get("friend");
        check(upd != null && "plebnite".equals(upd.get("server")), "Amy sees Ben switch to plebnite live");
        net.now += 5 * 60_000L;
        quit(ben);
        check(lastPopup(amy).contains("Ben went offline"), "offline popup: " + lastPopup(amy));
        upd = (Map<?, ?>) lastFriends(amy).get("friend");
        check(upd != null && Boolean.FALSE.equals(upd.get("online")) && !upd.containsKey("server"), "Ben shows offline");
        net.now += 3 * 3600_000L;
        r = act(amy, "open");
        Map<String, Object> b = entry(r, "friends", ben);
        check(b != null && ((Number) b.get("seenAgo")).longValue() == 3 * 3600 && "plebnite".equals(b.get("lastServer")), "last seen 3h ago on plebnite: " + b);
        ben = join("Ben", "lobby", true);
        check(lastPopup(amy).contains("Ben is online (lobby)"), "online popup with the server: " + lastPopup(amy));

        // ---- alerts setting ----
        act(cal, "settings", "alerts", "off");
        int calPop = cal.got.size();
        quit(amy);
        amy = join("Amy", "lobby", true);
        boolean popped = false;
        for (int i = calPop; i < cal.got.size(); i++) if ("notify".equals(cal.got.get(i).get("type"))) popped = true;
        check(!popped, "alerts off: no online/offline popups");
        act(cal, "settings", "alerts", "all");

        // ---- invites and joining ----
        r = act(cal, "join", "uuid", amy.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && "lobby".equals(cal.server), "join a friend's server (all friends may by default)");
        r = act(cal, "join", "uuid", amy.id.toString());
        check(Boolean.FALSE.equals(r.get("ok")) && String.valueOf(r.get("message")).contains("already on lobby"), "already there");
        act(amy, "settings", "join", "nobody");
        move(cal, "plebnite");
        check(Boolean.FALSE.equals(entry(act(cal, "open"), "friends", amy).get("canJoin")), "canJoin false when Amy says nobody");
        r = act(cal, "join", "uuid", amy.id.toString());
        check(Boolean.FALSE.equals(r.get("ok")) && "plebnite".equals(cal.server), "join refused: " + r.get("message"));
        r = act(amy, "invite", "uuid", cal.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && lastPopup(cal).contains("invited you to lobby"), "invite popup: " + lastPopup(cal));
        Map<String, Object> inv = entry(lastFriends(cal), "invites", amy);
        check(inv != null && "lobby".equals(inv.get("server")) && ((Number) inv.get("expiresIn")).longValue() == 300, "invite listed with 5 minutes: " + inv);
        r = act(cal, "join", "uuid", amy.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && "lobby".equals(cal.server), "an invite lets Cal in anyway");
        move(cal, "plebnite");
        r = act(cal, "join", "uuid", amy.id.toString());
        check(Boolean.FALSE.equals(r.get("ok")), "the invite is used up");
        act(amy, "invite", "uuid", cal.id.toString());
        net.now += 6 * 60_000L;
        r = act(cal, "join", "uuid", amy.id.toString());
        check(Boolean.FALSE.equals(r.get("ok")) && ((List<?>) act(cal, "open").get("invites")).isEmpty(), "invites run out");
        act(amy, "settings", "join", "favorites");
        move(ben, "plebnite");
        r = act(ben, "join", "uuid", amy.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")), "favorites-only: Ben (a favorite) may join");
        r = act(cal, "join", "uuid", amy.id.toString());
        check(Boolean.FALSE.equals(r.get("ok")), "favorites-only: Cal may not");
        r = act(amy, "invite", "uuid", javaDan.id.toString());
        check(Boolean.FALSE.equals(r.get("ok")), "invites only for friends");
        // hidden server
        act(amy, "settings", "showServer", false, "join", "friends");
        Map<String, Object> hid = entry(act(cal, "open"), "friends", amy);
        check(hid != null && Boolean.TRUE.equals(hid.get("online")) && !hid.containsKey("server") && Boolean.FALSE.equals(hid.get("canJoin")),
                "hidden server: online, no server, can't join without an invite: " + hid);
        act(amy, "settings", "showServer", true);

        // ---- search and profile ----
        Map<?, ?> s = act(amy, "search", "query", "a");
        List<?> found = (List<?>) s.get("search");
        check(s.get("search") != null && found.size() == 2 && "Cal".equals(((Map<?, ?>) found.get(0)).get("name"))
                && Boolean.TRUE.equals(((Map<?, ?>) found.get(0)).get("friend")), "search: names with 'a', not yourself: " + found);
        s = act(amy, "search", "query", "D");
        check(((List<?>) s.get("search")).size() == 1 && Boolean.FALSE.equals(((Map<?, ?>) ((List<?>) s.get("search")).get(0)).get("friend")), "search finds Dan (any client)");
        core.store.get(cal.id).equipped.put("hat", "crown");
        act(ben, "add", "name", "Cal");
        act(cal, "accept", "uuid", ben.id.toString());
        Map<?, ?> pf = (Map<?, ?>) act(amy, "profile", "uuid", ben.id.toString()).get("profile");
        check(pf != null && ((Number) pf.get("mutual")).intValue() == 1 && ((List<?>) pf.get("mutualNames")).contains("Cal")
                && ((Number) pf.get("friendCount")).intValue() == 2 && pf.containsKey("since"), "profile: mutual friends and count: " + pf);
        pf = (Map<?, ?>) act(amy, "profile", "uuid", cal.id.toString()).get("profile");
        check(pf != null && ((Map<?, ?>) pf.get("wearing")).get("hat") != null, "profile: what they wear: " + pf.get("wearing"));
        check(pf.get("latest") != null, "profile: latest activity: " + pf.get("latest"));

        // ---- activity feed ----
        net.now += 60_000L;
        core.progress(ben.id, "plebnite", "win", 1);
        List<?> feed = (List<?>) act(amy, "open").get("feed");
        Map<?, ?> top = (Map<?, ?>) feed.get(0);
        check("win".equals(top.get("kind")) && "Ben".equals(top.get("name")) && String.valueOf(top.get("text")).contains("won a match on plebnite"), "feed: Ben's win on top: " + top);
        boolean friendEvent = false;
        for (Object o : feed) friendEvent |= "friend".equals(((Map<?, ?>) o).get("kind"));
        check(friendEvent, "feed has new friendships");

        // ---- recently played with ----
        ShopTest.P eve = join("Eve", "duels", true);
        move(amy, "duels");
        core.minute();
        Map<String, Object> rec = entry(act(amy, "open"), "recent", eve);
        check(rec != null && "duels".equals(rec.get("server")) && Boolean.FALSE.equals(rec.get("friend")), "Eve is in Recent: " + rec);

        // ---- blocking ----
        r = act(amy, "block", "uuid", cal.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && entry(r, "friends", cal) == null && entry(r, "blocked", cal) != null, "block removes the friend");
        check(entry(lastFriends(cal), "friends", amy) == null, "and Cal's side too");
        r = act(cal, "add", "name", "Amy");
        check(Boolean.FALSE.equals(r.get("ok")) && String.valueOf(r.get("message")).contains("isn't taking friend requests"), "blocked player can't add, without being told why");
        s = act(cal, "search", "query", "Am");
        check(((List<?>) s.get("search")).isEmpty(), "blocked player doesn't find you");
        r = act(amy, "add", "name", "Cal");
        check(Boolean.FALSE.equals(r.get("ok")) && String.valueOf(r.get("message")).contains("Unblock"), "unblock first");
        r = act(amy, "unblock", "uuid", cal.id.toString());
        check(Boolean.TRUE.equals(r.get("ok")) && ((List<?>) r.get("blocked")).isEmpty(), "unblocked");
        // requests off
        act(eve, "settings", "requests", false);
        r = act(amy, "add", "name", "Eve");
        check(Boolean.FALSE.equals(r.get("ok")), "requests off: refused");

        // ---- reports ----
        r = act(amy, "report", "uuid", eve.id.toString(), "reason", "cheating", "details", "fly");
        check(Boolean.TRUE.equals(r.get("ok")) && reports.size() == 1 && "Eve".equals(reports.get(0).get("targetName"))
                && "cheating".equals(reports.get(0).get("reason")) && "duels".equals(reports.get(0).get("server")), "report sent: " + reports);
        r = act(amy, "report", "uuid", ben.id.toString(), "reason", "chat");
        check(Boolean.FALSE.equals(r.get("ok")) && reports.size() == 1, "one report a minute");
        net.now += 61_000L;
        r = act(amy, "report", "uuid", eve.id.toString(), "reason", "weird");
        check(Boolean.FALSE.equals(r.get("ok")), "same player again within 10 minutes: refused");
        r = act(amy, "report", "uuid", ben.id.toString(), "reason", "weird");
        check(Boolean.TRUE.equals(r.get("ok")) && "other".equals(reports.get(1).get("reason")), "unknown reason becomes other");
        ShopTest.P staff = join("Staff", "lobby", false);
        staff.perms.add(Friends.REPORT_PERMISSION);
        net.now += 61_000L;
        act(ben, "report", "uuid", eve.id.toString(), "reason", "chat", "details", "spam");
        check(staff.chat.size() == 1 && staff.chat.get(0).contains("Ben") && staff.chat.get(0).contains("spam"), "staff online get it in chat: " + staff.chat);

        // ---- not signed in: nothing ----
        net.notLoggedIn.add(ben.id);
        int bn = ben.got.size();
        core.fromClient(ben.id, "{\"type\":\"friends\",\"action\":\"open\"}");
        Map<?, ?> lk = ben.got.size() > bn ? ben.got.get(ben.got.size() - 1) : null;
        check(lk != null && Boolean.TRUE.equals(lk.get("locked")) && !lk.containsKey("friends"), "not signed in: locked, no lists");
        check(core.friendCommand(ben.id, new String[] { "list" }).startsWith("!"), "/friend needs sign-in too");
        net.notLoggedIn.remove(ben.id);

        // ---- /friend for other clients ----
        String c = core.friendCommand(javaDan.id, new String[] { "add", "Amy" });
        check(!c.startsWith("!"), "/friend add: " + c);
        c = core.friendCommand(amy.id, new String[] { "accept", "Dan" });
        check(!c.startsWith("!") && entry(lastFriends(amy), "friends", javaDan) != null, "/friend accept, and Amy's screen updates");
        c = core.friendCommand(javaDan.id, new String[] { "list" });
        check(c.contains("Amy") && c.contains("duels"), "/friend list shows where friends are: " + c);
        check(javaDan.got.isEmpty(), "players on other clients get nothing on plebmc:shop");
        check(core.friendCommand(javaDan.id, new String[] { "wat" }).startsWith("!Usage"), "usage");

        // ---- limits ----
        core.friends.maxFriends = 2;
        r = act(amy, "add", "name", "Eve");
        check(Boolean.FALSE.equals(r.get("ok")), "still refused (requests off)");
        act(eve, "settings", "requests", true);
        r = act(amy, "add", "name", "Eve");
        check(Boolean.FALSE.equals(r.get("ok")) && String.valueOf(r.get("message")).contains("full"), "friends list full: " + r.get("message"));
        core.friends.maxFriends = 200;

        // ---- the real client reads it all ----
        Cosmetics.reset();
        for (String raw : amy.raw) Cosmetics.handle(raw);
        FriendList fl = Cosmetics.friends();
        check(fl.known && !fl.locked && fl.friend(ben.id.toString()) != null && fl.friend(ben.id.toString()).favorite
                && fl.friend(ben.id.toString()).friend, "client: Ben is a favorite friend");
        check(fl.onlineCount() == fl.friends.size() && fl.friends.size() == 2, "client: online count " + fl.onlineCount() + "/" + fl.friends.size());
        check(fl.feed.size() > 0 && fl.groups.equals(Arrays.asList("PvP")) && !fl.showServer == false && "friends".equals(fl.join), "client: feed, groups, settings");
        check(fl.search.size() == 1 && "D".equals(fl.query), "client: last search");
        check(fl.profile != null && fl.profile.wearing.containsKey("hat"), "client: profile");
        check(fl.recentMessage() != null && !fl.messageOk && fl.message.contains("full"), "client: the last answer (refused, list full): " + fl.message);
        // invites and requests make the door's badge
        act(cal, "add", "name", "Amy");
        for (String raw : amy.raw) Cosmetics.handle(raw);
        check(Cosmetics.friends().waiting() == 1, "client: one request waiting: " + Cosmetics.friends().waiting());
        check(FriendList.ago(System.currentTimeMillis() - 3 * 3600_000L).equals("3h ago") && FriendList.duration(System.currentTimeMillis() - 5 * 86_400_000L).equals("5 days"),
                "client: time words");
        Cosmetics.reset();
        check(!Cosmetics.friends().known && Cosmetics.friends().friends.isEmpty(), "client: cleared on disconnect");

        // ---- saved and loaded ----
        core.save();
        FriendStore again = new FriendStore(ff, log);
        FriendStore.Data ad = again.peek(amy.id);
        check(ad != null && ad.friends.get(ben.id).favorite && "owes me 5 ccoins".equals(ad.friends.get(ben.id).note)
                && ad.groups.equals(Arrays.asList("PvP")) && "friends".equals(ad.join) && ad.recent.containsKey(eve.id)
                && ad.incoming.containsKey(cal.id), "friends.yml round trip");
        check(again.peek(ben.id).activity.size() > 0 && "friends".equals(again.peek(amy.id).join) && again.peek(cal.id).friends.containsKey(ben.id), "activity and settings saved");

        // ---- turned off ----
        core.friends.enabled = false;
        r = act(amy, "open");
        check(r != null && Boolean.FALSE.equals(r.get("enabled")), "friends.enabled: false");
        core.friends.enabled = true;

        System.out.println(checks - failed + "/" + checks + " friends checks passed");
        return failed;
    }
}
