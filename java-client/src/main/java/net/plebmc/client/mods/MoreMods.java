package net.plebmc.client.mods;

import java.util.ArrayList;
import java.util.List;

/**
 * More Lunar-style mods: info HUDs (speed, day, biome, server, arrows,
 * light, session time) and visual tweaks (crosshair, scoreboard, chat,
 * hurt camera). Plain logic here; the game hooks read the settings.
 */
public final class MoreMods {

	private MoreMods() {
	}

	// ==================== info HUDs ====================

	/** How fast you move: the distance covered in the last game tick (20 a second), so it follows you at once. */
	public static final class Speed extends Mods.TextMod {
		public Speed() {
			super("speed", "Speed", "How fast you're moving", false, 0.005f, 0.30f);
			hudLook(true);
			unit = setting("unit", "Unit", "Blocks per second or km/h", new String[] { "Blocks/s", "km/h" }, 0);
			vertical = setting("vertical", "Count falling", "Include up and down movement", OFF_ON, 0);
			label = label("label", "Label", "Text before the number (empty for none)", "Speed: ");
		}

		private final Setting unit, vertical, label;
		private double lx, ly, lz = Double.NaN;
		private long lt;
		private long ltick = -1;
		private double speed;

		/**
		 * Blocks per second. With the game's tick count it is the move of the last
		 * tick; without one ({@code tick} below 0) it is measured over the time
		 * since the last call ({@code now} in ms).
		 */
		public double sample(double x, double y, double z, long now, long tick) {
			if (tick < 0) {
				return sample(x, y, z, now);
			}
			if (Double.isNaN(lz) || tick < ltick || tick - ltick > 40) {
				speed = 0;
			} else if (tick == ltick) {
				return speed;
			} else {
				double dx = x - lx, dy = vertical.on() ? y - ly : 0, dz = z - lz;
				double s = Math.sqrt(dx * dx + dy * dy + dz * dz) * 20.0 / (tick - ltick);
				speed = s > 200 ? speed : s; // a teleport is not speed
			}
			lx = x;
			ly = y;
			lz = z;
			ltick = tick;
			lt = now;
			return speed;
		}

		/** Blocks per second from positions and wall-clock time only (ms). */
		public double sample(double x, double y, double z, long now) {
			if (Double.isNaN(lz) || now < lt || now - lt > 2000) {
				lx = x;
				ly = y;
				lz = z;
				lt = now;
				speed = 0;
				return speed;
			}
			long dt = now - lt;
			if (dt >= 50) {
				double dx = x - lx, dy = vertical.on() ? y - ly : 0, dz = z - lz;
				double s = Math.sqrt(dx * dx + dy * dy + dz * dz) * 1000.0 / dt;
				speed = s > 200 ? speed : s; // a teleport is not speed
				lx = x;
				ly = y;
				lz = z;
				lt = now;
			}
			return speed;
		}

		@Override
		protected List<String> lines(ClientView v) {
			if (!v.inWorld()) {
				return new ArrayList<String>();
			}
			double s = sample(v.x(), v.y(), v.z(), System.currentTimeMillis(), v.gameTicks());
			return one(lab(label) + format(s, unit.get()));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			return HudBox.lines(one(lab(label) + format(4.32, unit.get())), m);
		}

		public static String format(double bps, int unit) {
			return unit == 1 ? Mods.Coordinates.fmt(bps * 3.6) + " km/h" : Mods.Coordinates.fmt(bps) + " m/s";
		}
	}

	/** Which in-game day it is, and the in-game time. */
	public static final class DayCounter extends Mods.TextMod {
		public DayCounter() {
			super("day-counter", "Day Counter", "The in-game day and time", false, 0.005f, 0.34f);
			hudLook(true);
			time = setting("time", "Show time", "Also show the in-game clock", OFF_ON, 1);
			label = label("label", "Label", "Text before the day number (empty for none)", "Day ");
		}

		private final Setting time;
		private final Setting label;

		@Override
		protected List<String> lines(ClientView v) {
			long t = v.worldTime();
			return t < 0 ? new ArrayList<String>() : one(text(t, time.on(), lab(label)));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			return HudBox.lines(one(text(24000L * 11 + 7000, time.on(), lab(label))), m);
		}

		/** Tick 0 is 6:00; day 1 is the first. */
		public static String text(long ticks, boolean clock) {
			return text(ticks, clock, "Day ");
		}

		public static String text(long ticks, boolean clock, String label) {
			long day = ticks / 24000L + 1;
			if (!clock) {
				return label + day;
			}
			long tod = (ticks % 24000L + 6000L) % 24000L;
			long h = tod / 1000L, mi = (tod % 1000L) * 60L / 1000L;
			return label + day + "  " + h + ":" + (mi < 10 ? "0" : "") + mi;
		}
	}

	public static final class Biome extends Mods.TextMod {
		public Biome() {
			super("biome", "Biome", "The biome you're standing in", false, 0.005f, 0.38f);
			hudLook(true);
			label = label("label", "Label", "Text before the biome (empty for none)", "Biome: ");
		}

		private final Setting label;

		@Override
		protected List<String> lines(ClientView v) {
			String b = v.biome();
			return b == null ? new ArrayList<String>() : one(lab(label) + b);
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			return HudBox.lines(one(lab(label) + "Plains"), m);
		}
	}

	public static final class Server extends Mods.TextMod {
		public Server() {
			super("server-address", "Server Address", "The server you're playing on", false, 0.005f, 0.42f);
			hudLook(true);
			label = label("label", "Label", "Text before the address (empty for none)", "");
		}

		private final Setting label;

		@Override
		protected List<String> lines(ClientView v) {
			String s = v.server();
			return s == null ? new ArrayList<String>() : one(lab(label) + strip(s));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			return HudBox.lines(one(lab(label) + "eagler.plebmc.top"), m);
		}

		/** "wss://eagler.plebmc.top/" -> "eagler.plebmc.top". */
		public static String strip(String s) {
			int i = s.indexOf("://");
			if (i >= 0) {
				s = s.substring(i + 3);
			}
			while (s.endsWith("/")) {
				s = s.substring(0, s.length() - 1);
			}
			return s;
		}
	}

	public static final class Arrows extends Mods.TextMod {
		public Arrows() {
			super("arrow-counter", "Arrow Counter", "Arrows in your inventory", false, 0.005f, 0.46f);
			hudLook(true);
			hideEmpty = setting("hide", "Hide at zero", "Only show it when you carry arrows", OFF_ON, 1);
			label = label("label", "Label", "Text before the count (empty for none)", "Arrows: ");
		}

		private final Setting hideEmpty, label;

		@Override
		protected List<String> lines(ClientView v) {
			int n = v.supply("arrows");
			if (!v.inWorld() || (n == 0 && hideEmpty.on())) {
				return new ArrayList<String>();
			}
			return one(lab(label) + n);
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			return HudBox.lines(one(lab(label) + "64"), m);
		}
	}

	public static final class LightLevel extends Mods.TextMod {
		public LightLevel() {
			super("light-level", "Light Level", "Block light where you stand (mobs spawn below 8)", false, 0.005f, 0.50f);
			hudLook(true);
			label = label("label", "Label", "Text before the level (empty for none)", "Light: ");
		}

		private final Setting label;

		@Override
		protected List<String> lines(ClientView v) {
			int l = v.light();
			return l < 0 ? new ArrayList<String>() : one(lab(label) + l + (l < 8 ? " (mobs)" : ""));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			return HudBox.lines(one(lab(label) + "12"), m);
		}
	}

	/** How long you've been in this world or server. */
	public static final class SessionTimer extends Mods.TextMod {
		public SessionTimer() {
			super("session-timer", "Session Timer", "How long you've been playing this session", false, 0.005f, 0.54f);
			hudLook(true);
			label = label("label", "Label", "Text before the time (empty for none)", "Session: ");
		}

		private final Setting label;
		private long start = -1;
		private String where;

		@Override
		protected List<String> lines(ClientView v) {
			if (!v.inWorld()) {
				start = -1;
				return new ArrayList<String>();
			}
			long now = System.currentTimeMillis();
			String s = v.server();
			if (start < 0 || (s != null && !s.equals(where))) {
				start = now;
				where = s;
			}
			return one(lab(label) + duration((now - start) / 1000L));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			return HudBox.lines(one(lab(label) + duration(754)), m);
		}

		public static String duration(long sec) {
			long h = sec / 3600, m = sec / 60 % 60, s = sec % 60;
			String ms = (m < 10 && h > 0 ? "0" : "") + m + ":" + (s < 10 ? "0" : "") + s;
			return h > 0 ? h + ":" + ms : ms;
		}
	}

	// ==================== visual tweaks (drawn by the game hooks) ====================

	public static final class Crosshair extends Mod {
		public static final String[] STYLES = { "Cross", "Thin cross", "Dot", "Circle", "Square", "X", "Arrow" };
		public static final String[] SIZES = { "Small", "Medium", "Large", "Huge" };
		public static final String[] GAPS = { "None", "Small", "Medium", "Large" };
		public static final String[] OUTLINES = { "Off", "On" };

		public Crosshair() {
			super("crosshair", "Crosshair", "Your own crosshair: style, color, size and gap", false, 0f, 0f);
			category(VISUAL);
			style = setting("style", "Style", "The crosshair's shape", STYLES, 0);
			color = setting("color", "Color", "The crosshair's color", COLOR_NAMES, 0);
			size = setting("size", "Size", "How big it is", SIZES, 1);
			gap = setting("gap", "Gap", "Space in the middle", GAPS, 1);
			dot = setting("dot", "Center dot", "A dot in the middle", OFF_ON, 0);
			outline = setting("outline", "Outline", "A dark edge so it shows on any background", OUTLINES, 1);
			invert = setting("invert", "Invert colors", "Vanilla-style: inverts what's behind it (ignores color)", OFF_ON, 0);
		}

		public final Setting style, color, size, gap, dot, outline, invert;

		public int argb() {
			int c = colorAt(color.get());
			return c == CHROMA ? chroma(0, System.currentTimeMillis()) : c;
		}

		public int length() {
			return new int[] { 3, 5, 7, 10 }[size.get()];
		}

		public int gapPx() {
			return new int[] { 0, 1, 2, 4 }[gap.get()];
		}
	}

	public static final class Scoreboard extends Mod {
		public static final String[] BACKGROUNDS = { "None", "Light", "Normal", "Dark" };
		public static final String[] POSITIONS = { "Right", "Left" };

		public Scoreboard() {
			super("scoreboard", "Scoreboard", "Hide the red numbers, resize, move and restyle the sidebar", false, 0f, 0f);
			category(VISUAL);
			numbers = setting("numbers", "Red numbers", "The score numbers on the right", OFF_ON, 0);
			background = setting("background", "Background", "How dark the panel is", BACKGROUNDS, 2);
			scale = setting("scale", "Size", "How big it is drawn", SCALE_NAMES, 2);
			side = setting("side", "Side", "Which side of the screen", POSITIONS, 0);
			shadow = setting("shadow", "Text shadow", "Shadow under the text", OFF_ON, 1);
			hide = setting("hide", "Hide it", "Don't draw the scoreboard at all", OFF_ON, 0);
		}

		public final Setting numbers, background, scale, side, shadow, hide;

		public int backgroundAlpha(boolean title) {
			int[] a = title ? new int[] { 0, 0x40, 0x60, 0xA0 } : new int[] { 0, 0x30, 0x50, 0x90 };
			return a[background.get()];
		}

		public float scaleF() {
			return SCALES[Math.max(0, Math.min(SCALES.length - 1, scale.get()))];
		}
	}

	public static final class Chat extends Mod {
		public static final String[] TIMESTAMPS = { "Off", "24-hour", "12-hour" };

		public Chat() {
			super("chat", "Chat", "Timestamps and stacking repeated messages", false, 0f, 0f);
			category(VISUAL);
			timestamps = setting("timestamps", "Timestamps", "The time before each message", TIMESTAMPS, 1);
			stack = setting("stack", "Stack repeats", "Show a repeated message once with a (x3) count", OFF_ON, 1);
		}

		public final Setting timestamps, stack;

		private String last;
		private int count;
		private int id;

		/** The chat line id to print this message with, and how many times it has repeated now. */
		public int[] place(String plainText) {
			if (stack.on() && plainText.equals(last)) {
				count++;
			} else {
				last = plainText;
				count = 1;
				id = (id + 1) & 0xFFFFF;
			}
			return new int[] { 0x50000000 + id, count };
		}

		public static String stamp(int hour, int minute, int mode) {
			String mm = (minute < 10 ? "0" : "") + minute;
			if (mode == 2) {
				int h = hour % 12 == 0 ? 12 : hour % 12;
				return h + ":" + mm + (hour < 12 ? " AM" : " PM");
			}
			return (hour < 10 ? "0" : "") + hour + ":" + mm;
		}
	}

	public static final class HurtCam extends Mod {
		public static final String[] AMOUNTS = { "Full", "Half", "Quarter", "None" };

		public HurtCam() {
			super("hurt-cam", "Hurt Camera", "Less (or no) screen shake when you take damage", false, 0f, 0f);
			category(VISUAL);
			amount = setting("amount", "Shake", "How much the camera tilts when hit", AMOUNTS, 3);
		}

		public final Setting amount;

		public float factor() {
			return new float[] { 1f, 0.5f, 0.25f, 0f }[amount.get()];
		}
	}

	public static final class BlockOutline extends Mod {
		public static final String[] COLORS_ = new String[COLOR_NAMES.length + 1];
		static {
			COLORS_[0] = "Black";
			System.arraycopy(COLOR_NAMES, 0, COLORS_, 1, COLOR_NAMES.length);
		}
		public static final String[] WIDTHS = { "Thin", "Normal", "Thick", "Extra thick" };
		public static final String[] OPACITY = { "25%", "50%", "75%", "100%" };
		public static final String[] FILLS = { "Off", "Light", "Medium", "Strong" };

		public BlockOutline() {
			super("block-outline", "Block Outline", "Color, thickness and fill for the box around the block you look at", false, 0f, 0f);
			category(VISUAL);
			color = setting("color", "Color", "The outline's color", COLORS_, 2);
			width = setting("width", "Thickness", "How thick the lines are", WIDTHS, 1);
			opacity = setting("opacity", "Opacity", "How see-through the lines are", OPACITY, 2);
			fill = setting("fill", "Fill", "Tint the faces of the block too", FILLS, 0);
		}

		public final Setting color, width, opacity, fill;

		/** Line color with the chosen opacity. */
		public int lineArgb(long now) {
			return withAlpha(rgb(now), new int[] { 0x40, 0x80, 0xC0, 0xFF }[opacity.get()]);
		}

		/** Fill color, or 0 for no fill. */
		public int fillArgb(long now) {
			int a = new int[] { 0, 0x22, 0x44, 0x70 }[fill.get()];
			return a == 0 ? 0 : withAlpha(rgb(now), a);
		}

		public float lineWidth() {
			return new float[] { 1f, 2f, 3.5f, 5f }[width.get()];
		}

		private int rgb(long now) {
			int i = color.get();
			if (i == 0) {
				return 0xFF000000;
			}
			int c = colorAt(i - 1);
			return c == CHROMA ? chroma(0, now) : c;
		}

		static int withAlpha(int c, int a) {
			return (a << 24) | (c & 0xFFFFFF);
		}
	}

	public static final class ClearWeather extends Mod {
		public ClearWeather() {
			super("clear-weather", "Clear Weather", "Hides rain and snow so you can see (the server still has weather)", false, 0f, 0f);
			category(VISUAL);
			splashes = setting("splashes", "Rain splashes", "Hide the splash particles and rain sound too", OFF_ON, 1);
		}

		public final Setting splashes;
	}

	public static final class Overlays extends Mod {
		public static final String[] FIRE = { "Normal", "Low", "Hidden" };

		public Overlays() {
			super("overlays", "Overlays", "Clean up screen overlays: pumpkin, fire and the dark vignette", false, 0f, 0f);
			category(VISUAL);
			pumpkin = setting("pumpkin", "Hide pumpkin", "No orange blur when wearing a pumpkin", OFF_ON, 1);
			fire = setting("fire", "Fire on screen", "How much fire covers your view when burning", FIRE, 1);
			vignette = setting("vignette", "Hide vignette", "No dark corners around the screen", OFF_ON, 0);
		}

		public final Setting pumpkin, fire, vignette;

		/** How far down the fire overlay is pushed (0 = normal), or -1 to hide it. */
		public float fireDrop() {
			return new float[] { 0f, 0.3f, -1f }[fire.get()];
		}
	}

	/** Your own waypoints: a key opens the list, where you add one at your feet. */
	public static final class Waypoints extends Mod {
		private final Setting key;
		private final Setting beams;

		public Waypoints() {
			super("waypoints", "Waypoints", "Make your own waypoints: press a key (B) to add and manage them", true, 0f, 0f);
			category(GAMEPLAY);
			key = keySetting("bind", "Key", "Opens your waypoints", 48, "key");
			beams = setting("beams", "Sky beams", "A beam of light at each of your waypoints", OFF_ON, 1);
		}

		public int keyCode() {
			return key.get();
		}

		public boolean beams() {
			return beams.on();
		}
	}

	/**
	 * The timer a server runs for you (a match clock, a playtime counter): a HUD
	 * element like any other, so it can be turned off, moved, resized and recolored.
	 */
	public static final class ServerTimer extends Mod {
		public ServerTimer() {
			super("stopwatch", "Playtime Counter", "The server's timer (playtime, match time): turn it off or move it", true, 0.5f, 0.18f);
			hudLook(true);
			icon = setting("icon", "Clock icon", "The little stopwatch before the time", OFF_ON, 1);
			hundredths = setting("hundredths", "Hundredths", "Show hundredths of a second", OFF_ON, 1);
			label = label("label", "Label", "Text before the time (empty for none)", "");
		}

		private final Setting icon, hundredths, label;

		@Override
		public boolean hasHud() {
			return true;
		}

		@Override
		public boolean centerAnchored() {
			return true;
		}

		@Override
		public HudBox layout(ClientView v, HudBox.Measure m) {
			net.plebmc.client.apollo.module.StopwatchModule sw = net.plebmc.client.apollo.Apollo
					.module(net.plebmc.client.apollo.module.StopwatchModule.class);
			if (sw == null || !sw.isEnabled() || !sw.isShown()) {
				return null;
			}
			return box(sw.elapsedMs(net.plebmc.client.apollo.Apollo.now()), sw.isRunning(), m);
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			HudBox b = layout(v, m);
			return b != null ? b : box(754320, true, m);
		}

		public String text(long ms) {
			String s = net.plebmc.client.apollo.module.StopwatchModule.format(ms);
			return lab(label) + (hundredths.on() ? s : s.substring(0, s.length() - 3));
		}

		HudBox box(long ms, boolean running, HudBox.Measure m) {
			String s = text(ms);
			int left = icon.on() ? 12 : 4;
			HudBox b = new HudBox();
			b.rect(0, 0, left + m.width(s) + 3, 13, HudBox.BG);
			// a paused timer is yellow; a running one takes the Text color option
			int c = running ? HudBox.TEXT : 0xFFFFFF55;
			if (icon.on()) {
				b.rect(3, 4, 6, 6, 0xFF555555);
				b.rect(4, 5, 4, 4, c == HudBox.TEXT ? 0xFFFFFFFF : c);
				b.rect(5, 2, 2, 2, 0xFF555555);
				b.rect(6, 6, 1, 2, 0xFF000000);
			}
			b.text(s, left, 3, c, false);
			return b;
		}
	}

	/** Stars instead of your password while you type /login, /l, /register or /reg in chat. */
	public static final class PasswordHider extends Mod {
		public PasswordHider() {
			super("password-hider", "Password Hider", "Shows stars instead of your password when you type /login or /register", true, 0f, 0f);
			category(GAMEPLAY);
			history = setting("history", "Keep out of history", "Login commands aren't kept in the chat's up-arrow history", OFF_ON, 1);
		}

		private final Setting history;

		public boolean skipHistory() {
			return isActive() && history.on();
		}
	}

	/** Remembers one password per server and fills it in after /login or /register when you press Tab. */
	public static final class PasswordManager extends Mod {
		public PasswordManager() {
			super("password-manager", "Password Manager", "Saves your password for a server; type /login and press Tab to fill it in", true, 0f, 0f);
			category(GAMEPLAY);
			ask = setting("ask", "Offer to save", "After you log in, ask in chat whether to save that password", OFF_ON, 1);
		}

		private final Setting ask;

		public boolean asks() {
			return isActive() && ask.on();
		}
	}

	/**
	 * Ping Equalizer: holds everything you send and receive back a little, so
	 * your ping comes out at the chosen number (when it is lower to begin
	 * with). The whole connection is delayed the same way a slower line would
	 * be; nothing is hidden from the server, and a server can turn it off.
	 */
	public static final class PingEqualizer extends Mod {
		public static final int[] TARGETS = { 50, 75, 100, 125, 150, 200, 250, 300 };
		public static final String[] TARGET_NAMES = { "50 ms", "75 ms", "100 ms", "125 ms", "150 ms", "200 ms", "250 ms",
				"300 ms" };
		/** The most this ever adds, both ways together. */
		public static final int MAX_ADDED = 400;
		static final long STEP_MS = 1000L;
		static final long SETTLE_MS = 15000L;
		static final long WARMUP_MS = 12000L;

		public PingEqualizer() {
			super("ping-equalizer", "Ping Equalizer", "Adds delay so your ping sits at the number you pick (never lowers it)", false, 0f, 0f);
			category(GAMEPLAY);
			target = setting("target", "Target ping", "The ping to bring a faster connection up to", TARGET_NAMES, 2);
		}

		private final Setting target;
		private double added;
		private long steppedAt;
		private long holdUntil;
		private long since;
		private int lastTarget = -1;

		public int targetMs() {
			return TARGETS[target.get()];
		}

		/**
		 * Call often with the ping the server reports (tab list, -1 when unknown)
		 * and the time in ms. The reported ping already includes the delay added
		 * so far and follows it slowly, so the delay is nudged toward the target a
		 * step at a time instead of being set in one go.
		 */
		public void update(int reportedPing, long now) {
			if (!isActive()) {
				reset();
				return;
			}
			if (since == 0) {
				since = now;
			}
			if (reportedPing == 0 && now - since < WARMUP_MS && now >= since) {
				return; // just joined: the server hasn't measured the ping yet
			}
			if (lastTarget != targetMs()) {
				// a new target: start from the delay that would be right if the ping shown is settled
				lastTarget = targetMs();
				if (reportedPing >= 0) {
					added = clamp(added + (lastTarget - reportedPing));
				}
				// the server's number takes a while to follow: leave it alone until it has
				holdUntil = now + SETTLE_MS;
				steppedAt = now;
				return;
			}
			if (reportedPing < 0 || now < holdUntil && holdUntil - now <= SETTLE_MS
					|| now - steppedAt < STEP_MS && now >= steppedAt) {
				return;
			}
			steppedAt = now;
			double err = targetMs() - reportedPing;
			if (Math.abs(err) >= 2) {
				added = clamp(added + err * 0.08);
			}
		}

		private static double clamp(double v) {
			return Math.max(0, Math.min(MAX_ADDED, v));
		}

		/** The delay for each direction right now, in ms (0 when off or blocked). */
		public int delayEachWay() {
			return isActive() ? (int) Math.round(added / 2) : 0;
		}

		/** The delay both ways together, in ms. */
		public int addedMs() {
			return isActive() ? (int) Math.round(added) : 0;
		}

		/** A new connection: start over. */
		public void reset() {
			added = 0;
			steppedAt = 0;
			holdUntil = 0;
			since = 0;
			lastTarget = -1;
		}
	}

	public static final class OwnNametag extends Mod {
		public OwnNametag() {
			super("own-nametag", "Own Nametag", "See your own name above your head in third person", false, 0f, 0f);
			category(VISUAL);
		}
	}

	public static final class DeathCoords extends Mod {
		public DeathCoords() {
			super("death-coords", "Death Coordinates", "Puts where you died in chat so you can go back for your stuff", true, 0f, 0f);
			category(VISUAL);
			dimension = setting("dimension", "Show dimension", "Say if it was the Nether or the End", OFF_ON, 1);
		}

		public final Setting dimension;

		/** The chat line for a death at x/y/z in a dimension (0 overworld, -1 nether, 1 end). */
		public String message(double x, double y, double z, int dim) {
			String where = "";
			if (dimension.on()) {
				where = dim == -1 ? " in the Nether" : dim == 1 ? " in the End" : " in the Overworld";
			}
			return "You died at X " + (int) Math.floor(x) + ", Y " + (int) Math.floor(y) + ", Z " + (int) Math.floor(z) + where;
		}
	}
}
