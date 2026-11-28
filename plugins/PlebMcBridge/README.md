# PlebMcBridge

Tiny backend plugin (Spigot/Paper/Purpur 1.13+) that tells **PlebMcShop** on the proxy
what players do, for quests. Put it on the lobby and PlebNite servers.

It sends, over the standard BungeeCord channel (sub-channel `PlebMcBridge`):

- `kill` for the killer, `death` and `match` for the victim of a player death
- the player's world on join and world change (for `hidden-in-worlds`)
- anything from `/plebquest <player> <type> [amount]` (`plebshop.admin`, console by
  default). `win` also counts a `match`.

Hook other plugins up with their reward commands, e.g. BRX `Player-Win`:
`- plebquest %player% win`, or a parkour finish: `plebquest {player} parkour`.

Which quests an event counts for depends on the server it came from; see
`quests.categories` in PlebMcShop's config.

## Stats for the panel

It also sends this server's game stats (from PlaceholderAPI placeholders or vanilla statistics) to the PlebMc
Panel's Stats and Leaderboards pages. Nothing needs setting up: the stats go to PlebioAPI on the proxy over the
same channel as quest events, and PlebioAPI passes them to the panel. Online players are sent every few minutes.
With **ajLeaderboards** on the server, the top 100 of each board are sent too (offline players included): a stat
read from `%battleroyalex_kills%` uses the board `battleroyalex_kills`. `/plebstats <player>` shows what is read
for a player and how many players each board gave, and sends it now. The panel's **Server info** page shows what
arrived. See `config.yml` for PlebNite and PlebRPG examples. Tests: `sh build.sh && javac -cp build/classes:build/stubs -d build/test
test/net/plebmc/bridge/StatsTest.java && java -cp build/classes:build/stubs:build/test
net.plebmc.bridge.StatsTest`.

Build: `sh build.sh` (the Bukkit classes in `stubs/` are compile-only stand-ins).
