package net.plebmc.client.hud;

import net.lax1dude.eaglercraft.v1_8.internal.PlatformInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.plebmc.client.apollo.proto.Json;

/**
 * The FPS Boost mod: while it's on, the heavy video settings are switched
 * to their fastest values. The player's own values are saved first (in
 * browser storage, so a reload with the mod still on can put them back)
 * and restored when the mod is turned off. A setting the player changed by
 * hand while the boost was on is left as they set it.
 */
final class FpsBoost {

	private static final String KEY = "fpsboost";

	private FpsBoost() {
	}

	private static Boolean applied;
	private static double userScale = -1;
	private static double appliedScale = -1;
	private static boolean appliedCap;

	/** Resolution steps offered in the mod menu. */
	static final double[] SCALES = { 1.0, 0.85, 0.75, 0.6, 0.5 };
	/** What the boost lowers the resolution to (unless the player picked lower). */
	static final double BOOST_SCALE = 0.75;
	/** The boost's render distance cap, in chunks. */
	static final int BOOST_DISTANCE = 8;

	/** The player's own resolution choice (1.0 = full). */
	static double userScale() {
		if (userScale < 0) {
			userScale = 1.0;
			String raw = PlebClient.STORE.get("renderScale");
			if (raw != null) {
				try {
					userScale = Math.max(0.25, Math.min(1.0, Double.parseDouble(raw)));
				} catch (NumberFormatException e) {
					userScale = 1.0;
				}
			}
		}
		return userScale;
	}

	/** Moves to the next resolution step (wraps around). */
	static void cycleScale() {
		cycleScale(1);
	}

	/** Moves one resolution step forward (+1) or back (-1), wrapping around. */
	static void cycleScale(int dir) {
		double cur = userScale();
		int next = 0;
		for (int i = 0; i < SCALES.length; i++) {
			if (Math.abs(SCALES[i] - cur) < 0.01) {
				next = ((i + dir) % SCALES.length + SCALES.length) % SCALES.length;
				break;
			}
		}
		userScale = SCALES[next];
		PlebClient.STORE.set("renderScale", String.valueOf(userScale));
	}

	/** The resolution steps as text, for the Video Settings list. */
	static final String[] SCALE_NAMES = { "100%", "85%", "75%", "60%", "50%" };

	/** Which of {@link #SCALES} the player picked. */
	static int scaleIndex() {
		double cur = userScale();
		int best = 0;
		for (int i = 1; i < SCALES.length; i++) {
			if (Math.abs(SCALES[i] - cur) < Math.abs(SCALES[best] - cur)) {
				best = i;
			}
		}
		return best;
	}

	static void setScaleIndex(int i) {
		userScale = SCALES[Math.max(0, Math.min(SCALES.length - 1, i))];
		PlebClient.STORE.set("renderScale", String.valueOf(userScale));
	}

	/** "75%" (and what the boost makes it, if lower). */
	static String scaleLabel() {
		boolean boost = PlebClient.mods().fpsBoost.isActive();
		int user = (int) Math.round(userScale() * 100);
		int eff = (int) Math.round(effectiveScale(boost) * 100);
		return user + "%" + (eff != user ? " (" + eff + "% now)" : "");
	}

	/** The resolution the game draws at right now. */
	static double effectiveScale(boolean boost) {
		return boost ? Math.min(userScale(), BOOST_SCALE) : userScale();
	}

	// ==================== adaptive resolution ====================

	/** The lowest resolution adaptive resolution goes to. */
	static final double ADAPT_FLOOR = 0.5;
	/** How many steps down adaptive resolution is right now. */
	private static int adaptLevel, adaptSlow;
	private static boolean adaptRaised;
	private static long adaptCheckedAt, adaptChangedAt, adaptRaiseWait = 30_000;

	/** The resolution adaptive resolution is drawing at right now, as a percentage of the screen (for the settings screen). */
	static int adaptedPercent() {
		return (int) Math.round(Math.max(0, appliedScale) * 100);
	}

	/**
	 * Adaptive resolution: once a second in a world, with no menu open, steps
	 * the resolution down while the frame rate is under the target, and back up
	 * once it has held the target for a while. Each failed step up doubles the
	 * wait before the next try, so it settles instead of bouncing. The steps
	 * are whole GUI pixel sizes (3x to 2x, say), so the HUD and menus stay
	 * exactly the same size while the world behind them changes resolution.
	 */
	private static double adapt(Minecraft mc, double base) {
		int target = net.plebmc.client.mods.ClientPrefs.get().adaptiveResTarget();
		if (target <= 0) {
			adaptLevel = 0;
			adaptRaiseWait = 30_000;
			return base;
		}
		int gui;
		try {
			gui = Math.max(1, (int) Math.round(net.minecraft.client.gui.ScaledResolution.fullScaleFactor(mc) * base));
		} catch (Throwable t) {
			gui = 1;
		}
		int maxLevel = 0;
		while (maxLevel + 1 < gui && base * (gui - maxLevel - 1) / gui >= ADAPT_FLOOR - 0.001) {
			maxLevel++;
		}
		if (adaptLevel > maxLevel) {
			adaptLevel = maxLevel;
		}
		long now = System.currentTimeMillis();
		if (now - adaptCheckedAt >= 1000 && mc.theWorld != null && mc.currentScreen == null && !PlebPerf.idleCapped()) {
			boolean fresh = now - adaptCheckedAt < 2500; // else the game was paused or in a menu: wait for a clean second
			adaptCheckedAt = now;
			int limit = mc.gameSettings.limitFramerate;
			double want = limit > 0 && limit <= target ? limit * 0.9 : target;
			int fps = Minecraft.getDebugFPS();
			if (!fresh || fps <= 0 || now - adaptChangedAt < 15_000) {
				// not a full, settled second yet
			} else if (fps < want * 0.92 && adaptLevel < maxLevel && ++adaptSlow < 4) {
				// a few slow seconds are usually chunk loading: only a lasting slowdown counts
			} else if (fps < want * 0.92 && adaptLevel < maxLevel) {
				adaptSlow = 0;
				if (now - adaptChangedAt < 30_000 && adaptRaised) {
					adaptRaiseWait = Math.min(300_000, adaptRaiseWait * 2); // the last step up didn't hold
				}
				adaptLevel++;
				adaptChangedAt = now;
				adaptRaised = false;
			} else if (fps >= want * 0.92) {
				adaptSlow = 0;
				if (fps >= want * 0.97 && adaptLevel > 0 && now - adaptChangedAt > adaptRaiseWait) {
					adaptLevel--;
					adaptChangedAt = now;
					adaptRaised = true;
				}
			}
		}
		return adaptLevel == 0 ? base : base * (gui - adaptLevel) / gui;
	}

	/** Called every frame from the HUD hook; does work only when the mod's state changes. */
	static void sync(Minecraft mc, boolean want) {
		if (mc.gameSettings == null) {
			return;
		}
		double scale = adapt(mc, effectiveScale(want));
		if (scale != appliedScale || want != appliedCap) {
			appliedScale = scale;
			appliedCap = want;
			try {
				PlatformInput.setRenderScale(scale, want);
			} catch (Throwable t) {
				// a runtime without resolution scaling
			}
		}
		if (applied == null) {
			// first frame: a saved copy means the boost was on when the page closed
			applied = PlebClient.STORE.get(KEY) != null;
		}
		if (want == applied) {
			return;
		}
		applied = want;
		GameSettings gs = mc.gameSettings;
		boolean reload;
		if (want) {
			java.util.Map<String, Object> saved = new java.util.LinkedHashMap<>();
			saved.put("clouds", (double) gs.clouds);
			saved.put("particles", (double) gs.particleSetting);
			saved.put("fancy", gs.fancyGraphics);
			saved.put("ao", (double) gs.ambientOcclusion);
			saved.put("shadows", gs.field_181151_V);
			saved.put("fxaa", (double) gs.fxaa);
			saved.put("fps", (double) gs.limitFramerate);
			saved.put("vsync", gs.enableVsync);
			saved.put("rd", (double) gs.renderDistanceChunks);
			PlebClient.STORE.set(KEY, Json.write(saved));
			reload = gs.fancyGraphics || gs.ambientOcclusion != 0;
			gs.clouds = 0;
			gs.particleSetting = 2;
			gs.fancyGraphics = false;
			gs.ambientOcclusion = 0;
			gs.field_181151_V = false;
			gs.fxaa = 2;
			gs.limitFramerate = 260;
			// vsync holds the browser to the screen's refresh rate; off, frames are drawn as fast as they can be
			gs.enableVsync = false;
			if (gs.renderDistanceChunks > BOOST_DISTANCE) {
				gs.renderDistanceChunks = BOOST_DISTANCE;
				reload = true;
			}
		} else {
			String raw = PlebClient.STORE.get(KEY);
			PlebClient.STORE.set(KEY, null);
			if (raw == null) {
				return;
			}
			Object o;
			try {
				o = Json.parse(raw);
			} catch (RuntimeException e) {
				return;
			}
			if (!(o instanceof java.util.Map)) {
				return;
			}
			java.util.Map<?, ?> m = (java.util.Map<?, ?>) o;
			reload = false;
			if (gs.clouds == 0) {
				gs.clouds = num(m, "clouds", gs.clouds);
			}
			if (gs.particleSetting == 2) {
				gs.particleSetting = num(m, "particles", gs.particleSetting);
			}
			if (!gs.fancyGraphics && bool(m, "fancy", false)) {
				gs.fancyGraphics = true;
				reload = true;
			}
			if (gs.ambientOcclusion == 0 && num(m, "ao", 0) != 0) {
				gs.ambientOcclusion = num(m, "ao", 0);
				reload = true;
			}
			if (!gs.field_181151_V) {
				gs.field_181151_V = bool(m, "shadows", true);
			}
			if (gs.fxaa == 2) {
				gs.fxaa = num(m, "fxaa", gs.fxaa);
			}
			if (gs.limitFramerate == 260) {
				gs.limitFramerate = num(m, "fps", gs.limitFramerate);
			}
			if (!gs.enableVsync) {
				gs.enableVsync = bool(m, "vsync", gs.enableVsync);
			}
			if (gs.renderDistanceChunks == BOOST_DISTANCE && num(m, "rd", BOOST_DISTANCE) > BOOST_DISTANCE) {
				gs.renderDistanceChunks = num(m, "rd", BOOST_DISTANCE);
				reload = true;
			}
		}
		gs.saveOptions();
		if (reload && mc.renderGlobal != null && mc.theWorld != null) {
			mc.renderGlobal.loadRenderers();
		}
	}

	private static int num(java.util.Map<?, ?> m, String k, int def) {
		Object v = m.get(k);
		return v instanceof Number ? ((Number) v).intValue() : def;
	}

	private static boolean bool(java.util.Map<?, ?> m, String k, boolean def) {
		Object v = m.get(k);
		return v instanceof Boolean ? (Boolean) v : def;
	}
}
