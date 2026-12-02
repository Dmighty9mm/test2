package net.plebmc.client.hud;

import net.plebmc.client.mods.ClientPrefs;

/**
 * The motion of PlebClient menus: how a screen comes in and goes out (the
 * style picked under Settings, Menu transition), how list rows cascade in
 * when a page loads, and whether lists scroll smoothly. Pure math, so it is
 * the same in every client and easy to test.
 */
public final class Transitions {

	private Transitions() {
	}

	/** Matches {@link ClientPrefs#TRANSITIONS}. */
	public static final int SLIDE_UP = 0, SLIDE = 1, ZOOM = 2, FADE = 3, NONE = 4;

	public static final int ENTER_MS = 220, EXIT_MS = 120, ROW_MS = 200, ROW_STAGGER_MS = 22;

	/** The transition style for menus now: {@link #NONE} when animations are off. */
	public static int style() {
		ClientPrefs p = ClientPrefs.get();
		if (!p.animations) {
			return NONE;
		}
		return Math.max(0, Math.min(NONE, p.menuTransition));
	}

	/** Lists glide to where the wheel sends them (off: they jump, which some people prefer). */
	public static boolean smoothScroll() {
		ClientPrefs p = ClientPrefs.get();
		return p.animations && p.smoothScroll;
	}

	/** Ease-out cubic on 0..1 (clamped). */
	public static float out(float t) {
		t = t < 0f ? 0f : t > 1f ? 1f : t;
		float u = 1f - t;
		return 1f - u * u * u;
	}

	/** Ease-out with a small overshoot, for the zoom. */
	static float outBack(float t) {
		t = t < 0f ? 0f : t > 1f ? 1f : t;
		float c1 = 1.2f, c3 = c1 + 1f;
		float u = t - 1f;
		return 1f + c3 * u * u * u + c1 * u * u;
	}

	/** Ease-in quad on 0..1 (clamped), for leaving. */
	static float in(float t) {
		t = t < 0f ? 0f : t > 1f ? 1f : t;
		return t * t;
	}

	/** Where a screen is drawn this frame: an offset, a scale around the middle, and an alpha. */
	public static final class Frame {
		public final float dx, dy, scale, alpha;

		Frame(float dx, float dy, float scale, float alpha) {
			this.dx = dx;
			this.dy = dy;
			this.scale = scale;
			this.alpha = alpha;
		}
	}

	/**
	 * A screen coming in. {@code p} is the eased opening progress (0..1);
	 * {@code back} is true when it shows again because a screen on top of
	 * it closed (then a sliding screen comes in from the left).
	 */
	public static Frame enter(int style, float p, boolean back) {
		p = p < 0f ? 0f : p > 1f ? 1f : p;
		float r = 1f - p;
		switch (style) {
		case SLIDE_UP:
			return new Frame(0f, r * 12f, 1f, p);
		case SLIDE:
			return new Frame((back ? -1f : 1f) * r * 28f, 0f, 1f, p);
		case ZOOM: {
			// p is already eased; undo nothing, just give the scale a small overshoot of its own
			float z = outBack(p);
			return new Frame(0f, 0f, 0.92f + 0.08f * z, p);
		}
		case FADE:
			return new Frame(0f, 0f, 1f, p);
		default:
			return new Frame(0f, 0f, 1f, 1f);
		}
	}

	/** A screen going out (back to its parent or the game); {@code t} is 0..1 of {@link #EXIT_MS}. */
	public static Frame exit(int style, float t) {
		float e = in(t);
		float a = 1f - e;
		switch (style) {
		case SLIDE_UP:
			return new Frame(0f, e * 8f, 1f, a);
		case SLIDE:
			return new Frame(e * 28f, 0f, 1f, a);
		case ZOOM:
			return new Frame(0f, 0f, 1f - 0.04f * e, a);
		case FADE:
			return new Frame(0f, 0f, 1f, a);
		default:
			return new Frame(0f, 0f, 1f, t >= 1f ? 0f : 1f);
		}
	}
}
