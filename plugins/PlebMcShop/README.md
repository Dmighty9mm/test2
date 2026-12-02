# PlebioAPI (formerly PlebMcShop)

> Renamed from PlebMcShop. On its first start PlebioAPI moves `plugins/PlebMcShop/` to `plugins/PlebioAPI/`, so config, balances and quests carry over. Remove the old `PlebMcShop.jar` from `plugins/`.

The proxy plugin behind the PlebMc client's **Shop**, **Quests** and **Account** screens (Right Shift).
It runs on **BungeeCord**, so one balance, one set of quests and one wardrobe
work on every server behind the proxy.

- **PlebMc Coins**: the plugin's own coins, separate from every in-game economy (BRX coins etc.).
- **Earning**: a daily login reward with a streak, coins for time online, and daily and
  weekly quests in **categories**: by default **General** (counts on every server) and
  **PlebNite** (counts only on PlebNite). The client shows All / General / PlebNite.
- **Spending**: hats and HD cloaks, in shop collections (PlebMc, Partners, ...). Everyone on the PlebMc client sees each other's (per server).
- **PlebMc accounts**: players sign in to their PlebMc account (the panel, `panel/`), which
  proves who they are on a cracked server. Admin and owner accounts get the client's admin menu.
- **Punishments on the panel**: with LiteBans on the same proxy, its bans, mutes, warnings and
  kicks show on the panel's admin-only Punishments page (read-only, no IP addresses, nothing to
  set up; `accounts.punishments: false` turns it off).
- **Publish from the panel**: hats and cloaks made in the panel's makers go straight into the
  shop (the file is saved, the item is added to `items:` and the shop reloads).

Quest events (kills, wins, matches...) come from the small **PlebMcBridge** plugin on each
backend server (`plugins/PlebMcBridge`). The protocol is in `docs/PLEBMC.md`.

## Install

Updating: just replace the jar and restart. New settings are added to your `config.yml` by
themselves (with their comments), and new sample cloaks/hats are copied into the folder.
Nothing you set or deleted is changed; the old file is kept as `config.yml.before-update-<time>`.
Your items, collections and quests are never touched.

1. **Proxy:** put `PlebioAPI.jar` in the BungeeCord `plugins/` folder and restart the proxy.
2. **Backends:** put `PlebMcBridge.jar` in `plugins/` on the lobby and PlebNite servers
   (Spigot/Paper/Purpur 1.13+) and restart them.
3. **Wins (PlebNite):** in `plugins/BattleRoyaleX/config.yml`, under
   `Executed-Commands > Player-Win`, add `- plebquest %player% win`, then `/brx reload`.
4. **Accounts:** set up the PlebMc Panel and fill in `accounts:` (see below).
5. Edit `plugins/PlebioAPI/config.yml` on the proxy if you like, then `/pleb reload`.

## Quest categories

```yaml
quests:
  categories:
    general:
      name: 'General'        # shown in the client
      icon: general          # general, plebnite, quests, star, ...
      color: '#3FD8E6'       # optional
      servers: ['*']         # '*' = every server
      daily:   { ... }
      weekly:  { ... }
    plebnite:
      name: 'PlebNite'
      icon: plebnite
      color: '#FF9A3C'
      servers: [plebnite]    # Bungee server names that count for this category
      daily:   { ... }
      weekly:  { ... }
login-rewards:
  category: general          # where the daily login row shows
```

Each category picks `daily-count` daily and `weekly-count` weekly quests from its pools,
the same for everyone, and they change every day/week. An event counts for every
category covering the server it happened on: a minute on PlebNite counts for General
*and* PlebNite play quests, a kill in the lobby counts for nothing (PlebNite kill quests
only count on PlebNite). Adding a category is just another block here; the client picks
it up on its own. A quest pays once, the moment it's done. Progress for quests that are
no longer in the config (like the old Lobby ones) is dropped on the player's next update.

Quest types: `kill`, `death`, `match` (died or won), `win`, `play` (a minute online),
`join` (joining or switching servers), `chat` (a chat message, at most one every 10
seconds), `login`, or anything you send with `/plebquest <player> <type> [amount]` on a
backend.

**Upgrading from the Lobby/PlebNite version:** an existing `config.yml` is never
overwritten, so replace its `quests:` section with the one from the new default config
(and add `category: general` under `login-rewards`). Coins, items, PlebNite quest progress
and login streaks are kept. For cloaks, copy the three cloak lines from the default
config's `items:` into yours (the sample images are put in `cloaks/` on the next start).

## Earning

| What | Default |
| --- | --- |
| Daily login (every 20 h; streak resets after 48 h) | 50, 75, 100, 125, 150, 200, 300, then repeats |
| Time online | 10 coins every 15 minutes |
| General: 3 daily from 4, 2 weekly from 3 | 40 to 500 each |
| PlebNite: 3 daily from 6, 2 weekly from 4 | 60 to 750 each |

Only players on the PlebMc client earn any of this (`plebclient-only: true`, the default).
Players on other clients get no login rewards, online-time coins or quest progress. Coins
they already had are kept; set `plebclient-only: false` to let everyone earn again.

## Friends

The PlebClient's **Friends** screen (Right Shift > Friends) runs here: friends, requests, favorites, notes, groups,
online status with the server each friend is on, last seen, an activity feed, popups, server invites, joining a
friend's server, profile previews, recently played with, blocking and reports. Players on other clients get
`/friend add|accept|deny|remove|list|join|invite|block|unblock` (alias `/friends`; `friends.command: false` turns
it off). Everything is in `friends.yml` next to `players.yml`; nothing to set up. Friend actions need a signed-in
player, like buying.

Reports are written to `reports.log`, shown to staff online with `plebio.reports` (or `plebshop.admin`) as a chat
line, and sent to the panel's **Admin > Reports** page when accounts are on. Settings are under `friends:` in
`config.yml` (list size, invite time, recently played, popup texts). Details and the protocol: `docs/PLEBMC.md`.

## Commands on the proxy (`plebshop.admin`)

The command is `/pleb` (the old `/plebshop` and `/pmshop` still work). The permission keeps its name, `plebshop.admin`, so your permission setup doesn't change.

| Command | What |
| --- | --- |
| `/pleb reload` | Reload config.yml and resend the shop to everyone |
| `/pleb quests` | Today's and this week's quests in every category |
| `/pleb list` | Items, prices and looks |
| `/pleb coins <give\|take\|set> <player> <amount>` | Change someone's PlebMc Coins |
| `/pleb coins wipe confirm` | Sets **every** player's coins to 0 (cosmetics stay). Saves `players.yml.before-wipe-<time>` first |
| `/pleb balance <player>` / `info <player>` | Someone's coins (and what they own) |
| `/pleb progress <player> <type> [amount]` | Count quest progress on the server they're on |
| `/pleb give <player> <item>` / `remove` | Give or take an item for free |
| `/pleb equip <player> <hat\|cloak> <item\|none>` | Put something on a player |

## PlebMc accounts (recommended): stop players spending each other's coins

Host the **PlebMc Panel** (`panel/` in this repo, steps in `panel/README.md`) on a VPS and
set `accounts:` in `config.yml`. Then a player must sign in to the account that owns their
name before they can buy, equip or open the admin menu, and a name with
an account that doesn't sign in within `sign-in-seconds` is kicked. It doesn't use IPs or
nLogin sessions, so Eaglercraft players sharing the proxy's IP can't ride on each other.

| In game | What |
| --- | --- |
| `/account register <password> <password>` | Make an account for this name (with nLogin: after `/login`) |
| `/account code` | A code to make the account on the panel website instead |
| `/account logout` | Sign out |
| Right Shift > **Sign in** | Sign in on the PlebMc client (the only way: there is no `/account login`); "Remember me" signs in by itself next time |

When a player changes their username on the panel website (or an admin does), the panel sends a
`rename` and PlebioAPI moves their coins, cosmetics, streak, quest progress and LuckPerms ranks
to the new name and kicks the old name if it is online.

The PlebMc client itself can't be used without an account: it opens on a start screen
(Sign in / Create account) that talks to the panel, and you then play under that account's
name. The server signs you in with the same sign-in automatically when you join.

Admins manage coins, cosmetics, kicks, locks, password resets, announcements and new shop items on the panel's website;
PlebioAPI applies the changes within seconds. With accounts on, the staff lock below is
skipped, and `/adminlogin` needs an account sign-in instead of nLogin's `/login`.

## Logins on a cracked server: do this first

On an offline-mode server a name proves nothing: anyone can join with the Owner's name and
gets the Owner's UUID, so the proxy needs a login plugin to know who is who.

**With nLogin on the proxy (recommended, what plebmc.top runs):** nothing to set up. PlebioAPI
asks nLogin whether each player has typed `/login` this session. Until they have, nothing on
their account can change: no admin menu, no buying or equipping,
and in-game `/pleb` is refused. The admin door appears within 2 seconds of `/login`.
Make sure staff names are registered in nLogin with strong passwords (an unregistered name
can be registered by whoever joins with it first). The staff lock below is skipped when
nLogin is installed.

**Admin password (on by default):** the admin menu also needs a second password that only
the proxy console can set, typed in chat each session after `/login`:

```
pleb adminpass set <YourName> <a different password>     (proxy console)
/adminlogin <that password>                                    (in game, after /login)
```

This doesn't depend on nLogin's auto-login sessions or on players' IPs (with
`forward_ip: false` in EaglerXServer every Eaglercraft player shows up with the same IP, so
IP-based sessions can't tell them apart). 5 wrong admin passwords lock that name out of
`/adminlogin` for 10 minutes, and admins who are unlocked see a warning. Until a name has an
admin password the admin menu is off for it. `admin-menu.require-password: false` turns this off.

**Without nLogin:** use the staff lock.

### Staff lock (only without nLogin)

On an offline-mode (cracked) server the proxy can't check who someone is. Your UUID is made
from your name, so anyone who types an Owner's name gets that Owner's UUID, which means
their LuckPerms rank, their BungeeCord permissions, their plebmc.top link and the admin menu.
The staff lock closes that: protected names need a password at login.

1. Needs the older **EaglerXBungee** gateway (not EaglerXServer). In `plugins/EaglercraftXBungee/authservice.yml` on the proxy set
   ```yaml
   enable_authentication_system: true
   use_onboard_eaglerx_system: false
   ```
   (PlebioAPI answers the auth hooks: everyone else still joins with no password, only
   protected names get the password screen. Don't run another Eaglercraft auth plugin with it.)
2. Put the new `PlebioAPI.jar` in `plugins/` and restart the proxy.
3. In the **proxy console** (not in game), protect every staff name:
   ```
   pleb staff set <YourName> <password>
   pleb staff list
   ```
   `pleb staff remove <name>` unprotects one, `pleb staff add <name>` locks one
   until it has a password. Passwords are at least 8 characters and saved salted and hashed
   in `plugins/PlebioAPI/staff-lock.yml`.
4. Join as that name: the client shows a password screen. Type the password; Eaglercraft
   can remember it for that server.

What it does:

- A protected name only gets in after the right password (checked with Eaglercraft's
  challenge hash, so the password itself never crosses the network). Names compare ignoring
  case, so `owner` can't get around `Owner`. 5 wrong passwords from one address lock it out
  for 10 minutes. Without the password the proxy refuses the login before any server sees it.
- Java players (Forge, vanilla) can't use a protected name unless the proxy is in online mode.
- The admin menu and in-game `/pleb` also need a name that gave its password at this
  login. If an admin-role name or a `plebshop.admin` player shows up unprotected,
  that name is locked on the spot (logged in the console) until you set its password.
- Turn it off with `staff-lock.enabled: false` (not recommended on a cracked server).

## Ranks with LuckPerms

Put LuckPerms on the BungeeCord proxy (and keep it on your backends), with every
LuckPerms install pointed at the same MySQL/MariaDB database and `messaging-service: sql`
(or `pluginmsg`) so a change on the proxy reaches the backends straight away.
PlebioAPI finds LuckPerms on the proxy by itself. The panel then gets a **Ranks**
page: owners can make and delete ranks, set prefix/suffix (`&` and `&#hex` codes),
display name and weight, add or remove permissions and parents, and set a player's
rank from their player page. Admins can look but only owners can change ranks.
If LuckPerms is not on the proxy, the Ranks page just says so.

## Admin menu in the client

Players signed in to a PlebMc account whose role is in `admin-menu.roles` (default
`['admin', 'owner']`; set roles on the panel) get an **Admin** door on the client's home screen. From there they can
see everyone online, give/take/set PlebMc Coins, give or take cosmetics, send a player to
another server, kick them, broadcast an announcement and reload the config. Every action is
checked again on the proxy, so a modified client can't use it. Turn it off with
`admin-menu.enabled: false`.

## Items

Each item in `items:` has a `category` (`hat` or `cloak`; trails were removed and are skipped with a warning), a `render` (the look the
client draws; leave it out for cloaks), a `price` (`-1` = not for sale, give it by command), and optionally a
`color` (`'#RRGGBB'`, tints a hat or colors a plain cloak), a `description`, a `permission` needed to buy it, a `collection` (shop tab, default `plebmc`) and a `creator` (shown as "by ...").

### Collections (PlebMc, Partners)

The shop's top tabs come from `collections:` in `config.yml`:

```yaml
collections:
  plebmc: {name: 'PlebMc'}
  partners: {name: 'Partners', icon: partner, color: '#FF7AC6'}
```

Put a partner's item in their tab with `collection: partners` (and `creator: 'TheirName'`):

```yaml
  partner_hat: {name: 'Partner Hat', category: hat, render: wizard, color: '#FF7AC6', price: 2000, collection: partners, creator: 'Steve'}
```

Add more collections the same way. An item naming a collection that isn't listed goes under `plebmc` with a warning.

### HD cloaks

Put a PNG in the plugin folder (for example `plugins/PlebioAPI/cloaks/mycloak.png`) and add:

```yaml
  my_cloak: {name: 'My Cloak', category: cloak, texture: 'cloaks/mycloak.png', price: 5000, description: 'HD cloak'}
```

then `/pleb reload`. The image uses the normal Minecraft cape layout: 64x32, or any
multiple of it for more detail (128x64, 256x128, **512x256**, 1024x512, up to 4096x2048,
4 MB max). The art people see on your back is the 10x16 box at (1,1) of the 64x32 layout
(at 512x256: the 80x128 box starting at (8,8)); the inside is the box at (12,1), the edges
are the 1-pixel strips around them. Any cape template works. Players' clients download the
image from the proxy once and keep it until the file changes. A file with the wrong size
or outside the plugin folder is refused with a warning in the console, and the cloak shows
as a plain one in its `color`. Two examples ship with the plugin (`cloaks/plebmc.png`,
`cloaks/storm.png`, copied into the folder on first start) and are used by
`plebmc_cloak` and `storm_cloak` in the default config.

### Animated cloaks

Stack the frames top to bottom in one PNG, each frame in the cape layout above (so a
256x128 cloak with 16 frames is a 256x2048 image), and add `frametime` (milliseconds per
frame, default 100, 20 to 10000):

```yaml
  aurora_cloak: {name: 'Aurora Cloak', category: cloak, texture: 'cloaks/aurora.png', frametime: 90, price: 12000, description: 'Animated northern lights'}
```

The frame count is the image height divided by half its width. Limits: 64 frames,
8,388,608 pixels in total (for example 512x256 x 64 frames) and 8 MB per file. `aurora_cloak`, `inferno_cloak`,
`galaxy_cloak` and `rainbow_wave_cloak` (16 frames each, in `cloaks/`) ship as examples.

The easiest way to make one is the **Cloak Maker** (`tools/cloak-maker/index.html` in the repo;
open it in a browser or put it on GitHub Pages). Drop in a GIF, a set of frame images or one
picture (it can add a shine, sparkles, a glow pulse and more), or pick a built-in effect; it
shows the cloak on a 3D player, checks the limits and gives you the PNG plus the config line.

### 3D model hats (same as cloaks)

Make a hat in Blockbench, paint its texture, **File > Save Model** (`.bbmodel`), put it in
`plugins/PlebioAPI/hats/` and add one line, just like a cloak:

```yaml
  king_crown: {name: 'King Crown', category: hat, model: 'hats/king_crown.bbmodel', price: 10000, description: 'A 3D crown'}
```

then `/pleb reload`. The texture is read from inside the `.bbmodel`. A Java block/item
model `.json` works too (add `texture: 'hats/myhat.png'`). Rotated cubes and groups are fine.
By default the model is centered on the head and stood on top of it; to place it yourself:
`position: model` (keep Blockbench's coordinates: 0,0,0 is the bottom middle of the head, the
top of the head is y 8), `scale: 1.2`, `offset: [0, -1, 0]` (pixels). Players download the
model once and keep it until the file changes. `king_crown.bbmodel` ships as an example (copied
to `hats/` on first start); the line above is in the default config, commented out.

Hats: `tophat`, `crown`, `halo`, `partyhat`, `beanie`, `horns`, `cap`, `headphones`, `bunny`, `wizard`, `viking`, `cowboy`, `propeller`, `chef` (or `model:` above).

Item and quest ids are what `players.yml` saves, so don't rename ones players already have.
`hidden-in-worlds: [arena1, 'plebnite:arena2']` hides cosmetics in those worlds.

## Gifts to everyone online

`/pleb coins online <amount>` gives coins to everyone online who can earn (PlebMc client players when
`plebclient-only` is on). Add `all` or `client` to pick who gets that one gift whatever `plebclient-only` says:
`/pleb coins online 100 all` for everyone, `/pleb coins online 100 client` for PlebMc client players only. The
panel's "Give coins to everyone online" has the same choice as a switch.

## Build and test

Only a JDK is needed (the BungeeCord API is downloaded for compiling):

```
sh build.sh       # -> PlebioAPI.jar
sh test/run.sh    # the shop on a fake proxy with the real client code, and quest logic with a fixed clock
```
