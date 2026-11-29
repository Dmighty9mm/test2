package net.plebmc.client.mods;

import java.util.ArrayList;
import java.util.List;

/**
 * Scrollable tooltips, saturation, Esc closes menus, particles, view model,
 * item physics, centered inventory, freelook and reach display. Plain logic
 * and options here; the game hooks (PlebTweaks) read them.
 */
public final class ExtraMods {

	private ExtraMods() {
	}

	/** "-1.0" ... "+1.0" style labels for a slider that runs from {@code -steps} to {@code +steps}. */
	static String[] signed(int steps, float unit) {
		String[] out = new String[steps * 2 + 1];
		for (int i = -steps; i <= steps; i++) {
			int hundredths = Math.round(i * unit * 100f);
			String n = Math.abs(hundredths) / 100 + "." + (Math.abs(hundredths) % 100 < 10 ? "0" : "") + Math.abs(hundredths) % 100;
			out[i + steps] = i == 0 ? "0" : (i < 0 ? "-" : "+") + n;
		}
		return out;
	}

	// ==================== scrollable tooltips ====================

	/** Mouse wheel moves an item's tooltip, so a long one can be read to the end. */
	public static final class TooltipScroll extends Mod {
		public TooltipScroll() {
			super("scrollable-tooltips", "Scrollable Tooltips", "Scroll while hovering an item to move its tooltip, so a long one can be read (Shift: sideways)", true, 0f, 0f);
			category(Mod.GAMEPLAY);
			speed = setting("speed", "Scroll speed", "How far one notch of the wheel moves it", new String[] { "Slow", "Normal", "Fast" }, 1);
			fit = setting("fit", "Start on screen", "A tooltip taller than the screen starts at its first line instead of cut off", OFF_ON, 1);
		}

		private final Setting speed, fit;
		private int dx, dy;
		private Object subject;

		public int step() {
			return new int[] { 6, 12, 24 }[speed.get()];
		}

		public boolean fit() {
			return fit.on();
		}

		/** One wheel notch (+1 up, -1 down). */
		public void wheel(int dir, boolean shift) {
			if (shift) {
				dx += dir * step();
			} else {
				dy += dir * step();
			}
		}

		/** Hovering something else starts again from the normal place. */
		public void subject(Object o) {
			if (o == null ? subject != null : !o.equals(subject)) {
				subject = o;
				reset();
			}
		}

		public void reset() {
			dx = dy = 0;
		}

		public int dx() {
			return dx;
		}

		public int dy() {
			return dy;
		}

		/**
		 * Where a tooltip {@code h} tall that vanilla wants at {@code y} goes on a
		 * screen {@code screenH} tall: the scroll offset, kept so at least a line
		 * of it stays on screen.
		 */
		public int place(int y, int h, int screenH) {
			if (fit.on() && h > screenH - 8) {
				y = 6; // taller than the screen: begin at the top so the title can be read
			}
			int out = y + dy;
			int min = 12 - h, max = screenH - 12;
			if (out < min) {
				dy += min - out;
				out = min;
			} else if (out > max) {
				dy -= out - max;
				out = max;
			}
			return out;
		}
	}

	// ==================== saturation ====================

	/** The hidden food bar: as a number on the HUD and/or a yellow outline on the hunger bar. */
	public static final class Saturation extends Mods.TextMod {
		public Saturation() {
			super("saturation", "Saturation", "Shows your hidden saturation: a HUD number and a yellow outline on the hunger bar", false, 0.005f, 0.58f);
			hudLook(true);
			text = setting("text", "HUD text", "Show saturation as a number you can move around", OFF_ON, 1);
			outline = setting("outline", "Hunger bar outline", "Hunger icons get a yellow outline for the saturation you have left", OFF_ON, 1);
			decimals = setting("decimals", "Decimals", "Show one decimal place", OFF_ON, 1);
			label = label("label", "Label", "Text before the number (empty for none)", "Saturation: ");
		}

		private final Setting text, outline, decimals, label;

		public boolean outline() {
			return isActive() && outline.on();
		}

		String format(float s) {
			return lab(label) + (decimals.on() ? Mods.Coordinates.fmt(s) : Integer.toString(Math.round(s)));
		}

		@Override
		protected List<String> lines(ClientView v) {
			float s = v.saturation();
			return !text.on() || s < 0f || !v.inWorld() ? new ArrayList<String>() : one(format(s));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			if (!text.on()) {
				return null;
			}
			HudBox b = layout(v, m);
			return b != null ? b : HudBox.lines(one(format(5.2f)), m);
		}

		/**
		 * How much of hunger icon {@code i} (0 = the rightmost, the first to fill)
		 * the outline covers: 0 to 1. Each icon is two points of saturation.
		 */
		public static float iconFill(float saturation, int i) {
			return Math.max(0f, Math.min(1f, (saturation - i * 2f) / 2f));
		}
	}

	// ==================== Esc closes menus ====================

	/** The web client keeps Esc for the browser; this lets it close menus like on Java Edition. */
	public static final class EscClose extends Mod {
		public EscClose() {
			super("esc-close", "Esc Closes Menus", "Esc closes the inventory, chests, chat and other menus (not only the ` key)", true, 0f, 0f);
			category(Mod.GAMEPLAY);
		}
	}

	// ==================== particles ====================

	public static final class Particles extends Mod {
		public static final String[] AMOUNTS = { "None", "25%", "50%", "100%", "150%", "200%", "300%", "500%" };
		static final float[] AMOUNT = { 0f, 0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 5f };
		/** Vanilla particle ids. */
		public static final int CRIT = 9, CRIT_MAGIC = 10;

		public Particles() {
			super("particles", "Particles", "More, fewer or no particles; tune critical hit and sharpness particles", false, 0f, 0f);
			category(Mod.VISUAL);
			all = setting("amount", "All particles", "How many particles of every kind are drawn", AMOUNTS, 3).slider();
			crit = setting("crit", "Critical hits", "The stars of a critical hit (on top of All particles)", AMOUNTS, 3).slider();
			sharp = setting("sharpness", "Sharpness", "The blue sparks of an enchanted hit (on top of All particles)", AMOUNTS, 3).slider();
			always = setting("always_sharpness", "Always sharpness", "Your hits show sharpness sparks even without the enchantment", OFF_ON, 0);
			own = setting("own", "Only my hits", "Hide the hit particles of other players' fights", OFF_ON, 0);
		}

		private final Setting all, crit, sharp, always, own;

		/** How many times as many particles of this kind to make (1 = vanilla). */
		public float multiplier(int particleId) {
			if (!isActive()) {
				return 1f;
			}
			float m = AMOUNT[all.get()];
			if (particleId == CRIT) {
				m *= AMOUNT[crit.get()];
			} else if (particleId == CRIT_MAGIC) {
				m *= AMOUNT[sharp.get()];
			}
			return m;
		}

		/**
		 * How many particles to make in place of one: the whole part of the
		 * multiplier, plus one more with the chance of its fraction.
		 * {@code roll} is a random number from 0 to 1.
		 */
		public int count(int particleId, float roll) {
			float m = multiplier(particleId);
			int n = (int) m;
			return roll < m - n ? n + 1 : n;
		}

		public boolean alwaysSharpness() {
			return isActive() && always.on();
		}

		public boolean onlyOwn() {
			return isActive() && own.on();
		}
	}

	// ==================== view model ====================

	/** Where the item in your hand is drawn in first person, and in which hand. */
	public static final class ViewModel extends Mod {
		static final int STEPS = 10;
		static final String[] OFFSETS = signed(STEPS, 0.05f);
		public static final String[] SIZES = { "50%", "60%", "70%", "80%", "90%", "100%", "110%", "120%", "130%", "140%", "150%" };

		public ViewModel() {
			super("view-model", "View Model", "Move and resize the item in your hand, or hold it in your left hand", false, 0f, 0f);
			category(Mod.VISUAL);
			left = setting("left", "Left hand", "Hold items on the left side of the screen", OFF_ON, 0);
			x = setting("x", "Sideways", "Move the item toward the middle (-) or the edge (+) of the screen", OFFSETS, STEPS).slider();
			y = setting("y", "Height", "Move the item down (-) or up (+)", OFFSETS, STEPS).slider();
			z = setting("z", "Distance", "Move the item closer (-) or further away (+)", OFFSETS, STEPS).slider();
			size = setting("size", "Size", "How big the item is drawn", SIZES, 5).slider();
			swing = setting("swing", "Swing", "How far the hand swings when you hit or place",
					new String[] { "Normal", "Small", "None" }, 0);
		}

		private final Setting left, x, y, z, size, swing;

		public boolean leftHand() {
			return isActive() && left.on();
		}

		/** Blocks to move the item in view space: {sideways, up, away}. */
		public float[] offset() {
			if (!isActive()) {
				return new float[] { 0f, 0f, 0f };
			}
			return new float[] { (x.get() - STEPS) * 0.05f, (y.get() - STEPS) * 0.05f, (z.get() - STEPS) * 0.05f };
		}

		public float scale() {
			return isActive() ? 0.5f + size.get() * 0.1f : 1f;
		}

		/** What the swing animation is multiplied by. */
		public float swing() {
			return isActive() ? new float[] { 1f, 0.4f, 0f }[swing.get()] : 1f;
		}

		/** True when the mod changes nothing (so the hooks can leave the matrix alone). */
		public boolean neutral() {
			return !isActive() || (x.get() == STEPS && y.get() == STEPS && z.get() == STEPS && size.get() == 5);
		}
	}

	// ==================== item physics ====================

	/** Dropped items tumble while they fall and lie flat on the ground. */
	public static final class ItemPhysics extends Mod {
		public ItemPhysics() {
			super("item-physics", "Item Physics", "Dropped items tumble as they fall and lie flat on the ground", false, 0f, 0f);
			category(Mod.VISUAL);
			spin = setting("spin", "Tumble speed", "How fast an item turns while it's in the air",
					new String[] { "Slow", "Normal", "Fast" }, 1);
		}

		private final Setting spin;

		/** Degrees an airborne item turns per game tick. */
		public float degreesPerTick() {
			return new float[] { 8f, 16f, 28f }[spin.get()];
		}

		/**
		 * The pitch (degrees) of a dropped item: flat (90) on the ground, turning
		 * while in the air. {@code seed} keeps items from turning in step.
		 */
		public float pitch(boolean onGround, float ageTicks, int seed) {
			if (onGround) {
				return 90f;
			}
			return (ageTicks * degreesPerTick() + (seed & 0xFF) * 1.4f) % 360f;
		}
	}

	// ==================== centered inventory ====================

	/** Potion effects no longer push the inventory to the right. */
	public static final class CenteredInventory extends Mod {
		public CenteredInventory() {
			super("centered-inventory", "Centered Inventory", "Potion effects don't move your inventory to the right", true, 0f, 0f);
			category(Mod.VISUAL);
		}
	}

	// ==================== freelook ====================

	/** Look around in third person without turning your character. */
	public static final class Freelook extends Mod {
		public Freelook() {
			super("freelook", "Freelook", "Hold a key (Left Alt) to look around you without turning", false, 0f, 0f);
			category(Mod.GAMEPLAY);
			key = keySetting("bind", "Key", "Look around while this key is held", 56, null);
			mode = setting("mode", "Mode", "Hold the key, or press it once to start and again to stop",
					new String[] { "Hold", "Toggle" }, 0);
			invert = setting("invert", "Invert up/down", "Moving the mouse up looks down", OFF_ON, 0);
		}

		private final Setting key, mode, invert;
		private boolean looking;
		private boolean toggled;
		private float yaw, pitch;

		public int keyCode() {
			return key.get();
		}

		/**
		 * Once a frame: {@code keyDown} is the key's state, {@code playerYaw} and
		 * {@code playerPitch} where the player faces. Returns true while freelooking.
		 */
		public boolean update(boolean keyDown, boolean keyPressed, float playerYaw, float playerPitch) {
			boolean want;
			if (!isActive() || keyCode() == 0) {
				toggled = false;
				want = false;
			} else if (mode.get() == 1) {
				if (keyPressed) {
					toggled = !toggled;
				}
				want = toggled;
			} else {
				toggled = false;
				want = keyDown;
			}
			if (want && !looking) {
				yaw = playerYaw;
				pitch = playerPitch;
			}
			looking = want;
			return looking;
		}

		/** Stops looking (a menu opened, the world changed). */
		public void stop() {
			looking = false;
			toggled = false;
		}

		public boolean looking() {
			return looking;
		}

		/** Mouse movement while looking, in the degrees the player would have turned. */
		public void turn(float dYaw, float dPitch) {
			yaw += dYaw;
			pitch += invert.on() ? dPitch : -dPitch;
			pitch = Math.max(-90f, Math.min(90f, pitch));
		}

		public float yaw() {
			return yaw;
		}

		public float pitch() {
			return pitch;
		}
	}

	// ==================== reach display ====================

	/** How far away the last thing you hit was. */
	public static final class ReachDisplay extends Mods.TextMod {
		public static final String[] KEEP = { "2 seconds", "5 seconds", "Always" };
		static final long[] KEEP_MS = { 2000L, 5000L, Long.MAX_VALUE };

		public ReachDisplay() {
			super("reach-display", "Reach Display", "How far away your last hit landed, in blocks", false, 0.005f, 0.62f);
			hudLook(true);
			keep = setting("keep", "Show for", "How long a hit's distance stays on screen", KEEP, 1);
			decimals = setting("decimals", "Decimals", "How exact the number is", new String[] { "1", "2", "3" }, 1);
			idle = setting("idle", "Hide when idle", "Hide it until you hit something", OFF_ON, 0);
			label = label("label", "Label", "Text before the number (empty for none)", "Reach: ");
			unit = label("unit", "Unit", "Text after the number (empty for none)", " blocks");
		}

		private final Setting keep, decimals, idle, label, unit;
		private double last = -1;
		private long at;

		/** A hit landed {@code blocks} away. */
		public void record(double blocks, long nowMs) {
			if (blocks >= 0 && blocks < 64) {
				last = blocks;
				at = nowMs;
			}
		}

		public void reset() {
			last = -1;
		}

		/** The distance to show now, or -1 for none. */
		public double shown(long nowMs) {
			long ms = KEEP_MS[keep.get()];
			return last >= 0 && (ms == Long.MAX_VALUE || nowMs - at <= ms) ? last : -1;
		}

		public static String number(double v, int decimals) {
			long scale = decimals == 1 ? 10 : decimals == 2 ? 100 : 1000;
			long n = Math.round(v * scale);
			String frac = Long.toString(n % scale);
			while (frac.length() < decimals) {
				frac = "0" + frac;
			}
			return n / scale + "." + frac;
		}

		String text(double v) {
			return lab(label) + (v < 0 ? "-" : number(v, decimals.get() + 1) + lab(unit));
		}

		@Override
		protected List<String> lines(ClientView v) {
			if (!v.inWorld()) {
				return new ArrayList<String>();
			}
			double d = shown(System.currentTimeMillis());
			return d < 0 && idle.on() ? new ArrayList<String>() : one(text(d));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			double d = shown(System.currentTimeMillis());
			return HudBox.lines(one(text(d < 0 ? 2.87 : d)), m);
		}
	}
}
