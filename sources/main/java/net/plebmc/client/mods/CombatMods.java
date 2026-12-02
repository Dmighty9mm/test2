package net.plebmc.client.mods;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hit Color, Hit Sound, Combo Counter and Kill Sound, plus the {@link Tracker}
 * that tells when one of your attacks landed or killed. Plain logic and
 * options here; the game hooks (PlebTweaks, RendererLivingEntity) read them.
 */
public final class CombatMods {

	private CombatMods() {
	}

	// ==================== sounds ====================

	/** Sounds a hit or kill can play: the names shown, then the game's sound ids. */
	public static final String[] HIT_SOUND_NAMES = { "Ding", "Arrow hit", "Click", "Pling", "Hi-hat", "Bass", "Harp",
			"Iron hit" };
	static final String[] HIT_SOUND_IDS = { "random.orb", "random.successful_hit", "random.click", "note.pling",
			"note.hat", "note.bass", "note.harp", "mob.irongolem.hit" };
	public static final String[] KILL_SOUND_NAMES = { "Level up", "Ding", "Anvil", "Firework", "Twinkle", "Blaze",
			"Ghast", "Explosion", "Wither", "Dragon" };
	static final String[] KILL_SOUND_IDS = { "random.levelup", "random.orb", "random.anvil_land", "fireworks.blast",
			"fireworks.twinkle", "mob.blaze.death", "mob.ghast.death", "random.explode", "mob.wither.death",
			"mob.enderdragon.growl" };

	public static final String[] VOLUMES = { "10%", "25%", "50%", "75%", "100%" };
	static final float[] VOLUME_VALUES = { 0.1f, 0.25f, 0.5f, 0.75f, 1f };
	public static final String[] PITCHES = { "Very low", "Low", "Normal", "High", "Very high" };
	static final float[] PITCH_VALUES = { 0.5f, 0.75f, 1f, 1.5f, 2f };
	public static final String[] TARGETS = { "Players", "Players and mobs" };

	/** A sound mod: which sound, how loud, how high, and for whom. */
	public abstract static class SoundMod extends Mod {
		private final String[] ids;
		private final Setting sound, volume, pitch, targets;

		SoundMod(String id, String name, String desc, String[] names, String[] ids, int defSound) {
			super(id, name, desc, false, 0f, 0f);
			category(Mod.GAMEPLAY);
			this.ids = ids;
			sound = setting("sound", "Sound", "The sound that plays", names, defSound);
			volume = setting("volume", "Volume", "How loud it plays", VOLUMES, 3);
			pitch = setting("pitch", "Pitch", "How high it sounds", PITCHES, 2);
			targets = setting("targets", "Plays for", "Only players, or mobs too", TARGETS, 1);
		}

		/** The game's id of the chosen sound ("random.orb"). */
		public String soundId() {
			return ids[sound.get()];
		}

		public float volume() {
			return VOLUME_VALUES[volume.get()];
		}

		public float pitch() {
			return PITCH_VALUES[pitch.get()];
		}

		/** Whether a hit on (or kill of) this kind of target plays the sound. */
		public boolean playsFor(boolean player) {
			return player || targets.get() == 1;
		}
	}

	/** A sound each time one of your hits lands. */
	public static final class HitSound extends SoundMod {
		public HitSound() {
			super("hit-sound", "Hit Sound", "Plays a sound each time one of your hits lands", HIT_SOUND_NAMES,
					HIT_SOUND_IDS, 0);
		}
	}

	/** A sound when something you just hit dies. */
	public static final class KillSound extends SoundMod {
		public KillSound() {
			super("kill-sound", "Kill Sound", "Plays a sound when a player or mob you hit dies", KILL_SOUND_NAMES,
					KILL_SOUND_IDS, 0);
		}
	}

	// ==================== hit color ====================

	public static final String[] HIT_COLOR_NAMES = { "Red", "Orange", "Gold", "Green", "Cyan", "Blue", "Purple", "Pink",
			"White", "Black", "Accent", "Chroma" };
	static final int[] HIT_COLORS = { 0xFF0000, 0xFF8A1F, 0xF5C542, 0x3FE36A, 0x4FE3F0, 0x3A6BFF, 0xA04BFF, 0xFF5FD0,
			0xFFFFFF, 0x000000 };
	public static final String[] STRENGTHS = { "15%", "30%", "45%", "60%", "75%" };
	static final float[] STRENGTH_VALUES = { 0.15f, 0.3f, 0.45f, 0.6f, 0.75f };

	/** The flash a mob or player gets when it is hurt, in any color and strength. */
	public static final class HitColor extends Mod {
		public HitColor() {
			super("hit-color", "Hit Color", "Changes the red flash on players and mobs when they get hurt", false, 0f, 0f);
			category(Mod.VISUAL);
			color = setting("color", "Color", "The color of the flash", HIT_COLOR_NAMES, 0);
			strength = setting("strength", "Strength", "How strongly the color covers the model", STRENGTHS, 1);
			targets = setting("targets", "Applies to", "Only players, or mobs too", TARGETS, 1);
		}

		private final Setting color, strength, targets;

		/** The flash's color (RGB, no alpha) at a time (ms). */
		public int rgb(long nowMs) {
			int c = color.get();
			if (c == 10) {
				return ClientPrefs.get().accentColor() & 0xFFFFFF;
			}
			if (c == 11) {
				return Mod.chroma(0f, nowMs) & 0xFFFFFF;
			}
			return HIT_COLORS[Math.max(0, Math.min(HIT_COLORS.length - 1, c))];
		}

		/** How much of the model the color covers, 0..1. */
		public float strength() {
			return STRENGTH_VALUES[strength.get()];
		}

		public boolean appliesTo(boolean player) {
			return player || targets.get() == 1;
		}

		/**
		 * {r, g, b, strength} (0..1 each) for a hurt entity, or null to keep the
		 * game's own flash (mod off, blocked, or a target it doesn't apply to).
		 */
		public float[] flash(boolean player, long nowMs) {
			if (!isActive() || !appliesTo(player)) {
				return null;
			}
			int c = rgb(nowMs);
			return new float[] { (c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, strength() };
		}
	}

	// ==================== combo counter ====================

	public static final String[] RESET_AFTER = { "2 seconds", "3 seconds", "5 seconds", "10 seconds" };
	static final long[] RESET_MS = { 2000L, 3000L, 5000L, 10000L };

	/** Hits landed in a row without getting hit back. */
	public static final class ComboCounter extends Mods.TextMod {
		public ComboCounter() {
			super("combo-counter", "Combo Counter", "How many hits you have landed in a row without getting hit", false,
					0.005f, 0.66f);
			hudLook(true);
			reset = setting("reset", "Ends after", "A combo ends when you land no hit for this long", RESET_AFTER, 1);
			idle = setting("idle", "Hide when idle", "Hide it while you have no combo going", OFF_ON, 1);
			label = label("label", "Label", "Text before the number (empty for none)", "Combo: ");
			unit = label("unit", "Unit", "Text after the number (empty for none)", "");
		}

		private final Setting reset, idle, label, unit;

		/** How long a combo lasts without a new hit (ms). */
		public long resetMs() {
			return RESET_MS[reset.get()];
		}

		String text(int n) {
			return lab(label) + n + lab(unit);
		}

		@Override
		protected List<String> lines(ClientView v) {
			if (!v.inWorld()) {
				return new ArrayList<String>();
			}
			int n = TRACKER.combo(System.currentTimeMillis(), resetMs());
			return n == 0 && idle.on() ? new ArrayList<String>() : one(text(n));
		}

		@Override
		public HudBox preview(ClientView v, HudBox.Measure m) {
			int n = TRACKER.combo(System.currentTimeMillis(), resetMs());
			return HudBox.lines(one(text(n == 0 ? 5 : n)), m);
		}
	}

	// ==================== hit and kill tracking ====================

	/** The one tracker the game hooks feed. */
	public static final Tracker TRACKER = new Tracker();

	/**
	 * Tells which of your attacks landed and which killed. An attack is only a
	 * swing at an entity; it landed when that entity's hurt animation starts
	 * shortly after (the server confirms damage that way, so a hit during the
	 * target's invulnerability, or one the server refused, doesn't count). A
	 * kill is an entity you hit in the last few seconds dying.
	 */
	public static final class Tracker {
		/** How long after a swing the server's hurt confirmation may arrive (covers ping). */
		public static final long HIT_WINDOW_MS = 1000L;
		/** How long after your last swing or hit a death still counts as your kill. */
		public static final long KILL_WINDOW_MS = 4000L;

		public static final int HIT = 1;
		public static final int KILL = 2;

		/** What the tracker asks the game about an entity. */
		public interface Probe {
			/** The entity's hurtTime (counts down from 10 when it is hurt), or -1 when it is gone. */
			int hurtTime(int entityId);

			/** True once it has died (no health left, or dying). */
			boolean dead(int entityId);
		}

		private static final class Target {
			long attackedAt;
			long hitAt;
			int prevHurt;
			boolean dead;
		}

		private final Map<Integer, Target> targets = new LinkedHashMap<>();
		private int prevSelfHurt;
		private int combo;
		private long comboAt;
		private int hitId = Integer.MIN_VALUE;
		private int killId = Integer.MIN_VALUE;

		/** You swung at an entity (Minecraft.clickMouse). */
		public void attack(int entityId, int hurtTimeNow, long now) {
			Target t = targets.get(entityId);
			if (t == null) {
				t = new Target();
				t.prevHurt = Math.max(0, hurtTimeNow);
				targets.put(entityId, t);
				if (targets.size() > 8) {
					Iterator<Integer> it = targets.keySet().iterator();
					it.next();
					it.remove();
				}
			}
			t.attackedAt = now;
		}

		/**
		 * Once a game tick: returns {@link #HIT} and/or {@link #KILL} for what
		 * happened since the last tick ({@link #hitId()} and {@link #killId()}
		 * say to whom). {@code selfHurt} is your own hurtTime: getting hit ends
		 * your combo.
		 */
		public int tick(Probe probe, int selfHurt, long now) {
			if (selfHurt > prevSelfHurt) {
				combo = 0;
			}
			prevSelfHurt = selfHurt;
			int events = 0;
			for (Iterator<Map.Entry<Integer, Target>> it = targets.entrySet().iterator(); it.hasNext();) {
				Map.Entry<Integer, Target> e = it.next();
				int id = e.getKey();
				Target t = e.getValue();
				int hurt = probe.hurtTime(id);
				long last = Math.max(t.attackedAt, t.hitAt);
				if (hurt < 0 || now - last > KILL_WINDOW_MS) {
					it.remove(); // gone, or too long ago to matter
					continue;
				}
				if (hurt > t.prevHurt && now - t.attackedAt <= HIT_WINDOW_MS && t.hitAt < t.attackedAt) {
					t.hitAt = now; // one landed hit per swing
					combo++;
					comboAt = now;
					hitId = id;
					events |= HIT;
				}
				t.prevHurt = hurt;
				if (!t.dead && probe.dead(id)) {
					t.dead = true;
					if (t.hitAt == 0 && now - t.attackedAt > HIT_WINDOW_MS) {
						continue; // you swung at it once but never hurt it: someone else's kill
					}
					killId = id;
					events |= KILL;
				}
			}
			return events;
		}

		/** The combo now: hits in a row, or 0 once {@code resetMs} passed without one. */
		public int combo(long now, long resetMs) {
			return combo > 0 && now - comboAt <= resetMs ? combo : 0;
		}

		public int hitId() {
			return hitId;
		}

		public int killId() {
			return killId;
		}

		/** Leaving a world: forget everything. */
		public void reset() {
			targets.clear();
			prevSelfHurt = 0;
			combo = 0;
			hitId = killId = Integer.MIN_VALUE;
		}
	}
}
