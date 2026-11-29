package net.plebmc.client.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.plebmc.client.mods.ClientPrefs;
import net.plebmc.client.mods.Mod;

/**
 * Video Settings in the layout of the Sodium mod: flat page tabs in the top
 * left corner, a column of flat option rows in groups (tick boxes, sliders
 * that appear under the mouse, values that cycle on click), a tooltip box
 * beside the row under the mouse with its performance impact, and Undo /
 * Apply / Done in the bottom right corner. Like there, nothing changes until
 * Apply (or Done) is pressed, and changed rows are shown in italics.
 * Minecraft's options are found by name, so an option this version of the
 * game doesn't have is simply left out.
 */
public final class VideoOptionsScreen extends PlebScreen {

	private static final String[] PAGES = { "General", "Quality", "Performance", "Advanced" };
	private static final String[] IMPACT = { null, "Low", "Medium", "High", "Varies" };
	private static final String[] IMPACT_CODE = { "", "§a", "§e", "§c", "§f" };

	/** Sodium's colors. */
	private static final int ACCENT = 0xFF94E4D3;
	private static final int ROW = 0x90000000;
	private static final int ROW_HOVER = 0xE0000000;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int GREY = 0xFFAAAAAA;
	private static final int DIM = 0xFF707070;

	private static final int ROW_H = 18;
	private static final int GROUP_GAP = 4;
	private static final int SLIDER_W = 90;

	/** Lets {@link PlebClient#swapScreen} open Minecraft's own list once. */
	static boolean openVanilla;

	private static int page;

	private static final int TICK = 0, CYCLE = 1, SLIDER = 2, ACTION = 3;

	/** One row. Its value is only written to the game by {@link #apply}. */
	private final class Opt {
		final int kind;
		final String name, tip;
		final int impact;
		boolean available = true;
		/** Starts a new group (a gap above this row). */
		boolean gap;
		/** The staged value and the value the game has. */
		double value, saved;
		DoubleSupplier get;
		DoubleConsumer set;
		/** Cycle: the names of the values. Slider: min, max and step. */
		String[] names;
		double min, max, step;
		DoubleFunction<String> text;
		Runnable action;
		int y;

		Opt(int kind, String name, String tip, int impact) {
			this.kind = kind;
			this.name = name;
			this.tip = tip;
			this.impact = impact;
		}

		boolean changed() {
			return kind != ACTION && Math.abs(value - saved) > 1e-6;
		}

		String valueText() {
			if (kind == CYCLE) {
				int i = (int) Math.round(value);
				return i >= 0 && i < names.length ? names[i] : "?";
			}
			return text == null ? String.valueOf((int) Math.round(value)) : text.apply(value);
		}

		void read() {
			saved = value = get.getAsDouble();
		}
	}

	/** Every page's rows; kept while the screen is open so staged changes survive a tab switch or resize. */
	private List<List<Opt>> pages;
	private final Scroll scroll = new Scroll();
	private int colX, colY, colW, colH;
	private int[] tabX = new int[PAGES.length], tabW = new int[PAGES.length];
	private Opt dragging;
	private long resetArmedAt;
	private boolean needsScale;

	public VideoOptionsScreen(GuiScreen parent) {
		super(parent);
	}

	private GameSettings gs() {
		return this.mc.gameSettings;
	}

	private static GameSettings.Options option(String name) {
		try {
			return GameSettings.Options.valueOf(name);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	// ==================== the options ====================

	private List<Opt> list;
	private boolean nextGap;

	private void group() {
		nextGap = true;
	}

	private Opt add(Opt o) {
		o.gap = nextGap && !list.isEmpty();
		nextGap = false;
		if (o.kind != ACTION) {
			o.read();
		}
		list.add(o);
		return o;
	}

	/** A switch for one of Minecraft's on/off options. */
	private Opt tick(String option, String name, String tip, int impact) {
		final GameSettings.Options o = option(option);
		if (o == null) {
			return null;
		}
		Opt t = new Opt(TICK, name, tip, impact);
		t.get = () -> gs().getOptionOrdinalValue(o) ? 1 : 0;
		t.set = v -> {
			if (gs().getOptionOrdinalValue(o) != (v > 0.5)) {
				gs().setOptionValue(o, 1);
			}
		};
		t.available = VideoCompat.available(option);
		return add(t);
	}

	/** One of Minecraft's options that steps through a few values. */
	private Opt cycle(String option, String name, String tip, int impact, String... names) {
		final GameSettings.Options o = option(option);
		if (o == null || VideoCompat.index(gs(), option) < 0) {
			return null;
		}
		Opt c = new Opt(CYCLE, name, tip, impact);
		c.names = names;
		c.get = () -> Math.max(0, Math.min(names.length - 1, VideoCompat.index(gs(), option)));
		c.set = v -> {
			int want = (int) Math.round(v);
			for (int i = 0; i < names.length + 1 && VideoCompat.index(gs(), option) != want; i++) {
				gs().setOptionValue(o, 1);
			}
		};
		c.available = VideoCompat.available(option);
		return add(c);
	}

	/** One of Minecraft's slider options. */
	private Opt slide(String option, String name, String tip, int impact, double step, DoubleFunction<String> text) {
		final GameSettings.Options o = option(option);
		if (o == null) {
			return null;
		}
		Opt s = new Opt(SLIDER, name, tip, impact);
		s.min = o.denormalizeValue(0f);
		s.max = o.denormalizeValue(1f);
		s.step = step;
		s.text = text;
		s.get = () -> gs().getOptionFloatValue(o);
		s.set = v -> gs().setOptionFloatValue(o, (float) v);
		s.available = VideoCompat.available(option);
		return add(s);
	}

	private Opt tick(String name, String tip, int impact, java.util.function.BooleanSupplier get,
			java.util.function.Consumer<Boolean> set) {
		Opt t = new Opt(TICK, name, tip, impact);
		t.get = () -> get.getAsBoolean() ? 1 : 0;
		t.set = v -> set.accept(v > 0.5);
		return add(t);
	}

	private Opt cycle(String name, String tip, int impact, String[] names, java.util.function.IntSupplier get,
			java.util.function.IntConsumer set) {
		Opt c = new Opt(CYCLE, name, tip, impact);
		c.names = names;
		c.get = () -> Math.max(0, Math.min(names.length - 1, get.getAsInt()));
		c.set = v -> set.accept((int) Math.round(v));
		return add(c);
	}

	private Opt action(String name, String tip, Runnable run) {
		Opt a = new Opt(ACTION, name, tip, 0);
		a.action = run;
		return add(a);
	}

	private static String chunks(double v) {
		return (int) Math.round(v) + " chunks";
	}

	private void buildOptions() {
		pages = new ArrayList<>();
		final ClientPrefs pr = ClientPrefs.get();

		// ---- General ----
		pages.add(list = new ArrayList<>());
		slide("RENDER_DISTANCE", "Render Distance",
				"How many chunks you can see in every direction. Shorter distances mean less terrain is drawn, which is the biggest FPS gain in the game.",
				3, 1, VideoOptionsScreen::chunks);
		slide("GAMMA", "Brightness", "How bright dark places look. 0% is Moody and 100% is Bright.", 0, 0.01,
				v -> (int) Math.round(v * 100) + "%");
		group();
		cycle("GUI_SCALE", "GUI Scale", "The size of menus and the HUD. Auto picks the biggest size that fits.", 0, "Auto", "Small", "Normal",
				"Large");
		tick("FULLSCREEN", "Fullscreen", "Fill the whole screen with the game.", 0);
		tick("USE_FULLSCREEN", "Fullscreen", "Fill the whole screen with the game.", 0);
		tick("EAGLER_VSYNC", "V-Sync",
				"Matches frames to your screen's refresh rate. Smoother, but caps your FPS and adds a little input delay. Turn off for the highest FPS.",
				2);
		tick("ENABLE_VSYNC", "V-Sync",
				"Matches frames to your screen's refresh rate. Smoother, but caps your FPS and adds a little input delay.", 2);
		slide("FRAMERATE_LIMIT", "FPS Limit",
				"The most frames drawn each second. Lower saves battery and keeps laptops cool. Has no effect while V-Sync is on.", 2, 10,
				v -> v >= 260 ? "Unlimited" : (int) Math.round(v) + " FPS");
		group();
		tick("VIEW_BOBBING", "View Bobbing", "Your view sways as you walk.", 0);
		slide("FOV", "Field of View", "How wide you can see. Wider draws a few more chunks at the edges.", 1, 1,
				v -> v <= 70 ? "Normal" : v >= 110 ? "Quake Pro" : String.valueOf((int) Math.round(v)));

		// ---- Quality ----
		pages.add(list = new ArrayList<>());
		cycle("GRAPHICS", "Graphics Quality",
				"Fancy draws see-through leaves, nicer water and vignette. Fast hides the faces between leaf blocks and is much quicker in forests.",
				3, "Fast", "Fancy");
		group();
		cycle("RENDER_CLOUDS", "Clouds Quality", "Off is fastest, Fast draws flat clouds, Fancy draws 3D ones.", 1, "Off", "Fast", "Fancy");
		cycle("PARTICLES", "Particles", "How many particles you see. Fewer is faster in fights and near farms.", 2, "All", "Decreased",
				"Minimal");
		cycle("AMBIENT_OCCLUSION", "Smooth Lighting",
				"Soft shadows in corners and under blocks. Costs a little every time a chunk is built.", 1, "Off", "Minimum", "Maximum");
		tick("ENTITY_SHADOWS", "Entity Shadows", "The round shadow under mobs and players.", 1);
		tick("FOG", "Fog", "The haze at the edge of your render distance.", 1);
		cycle("FXAA", "Anti-Aliasing (FXAA)", "Smooths jagged edges. Draws the whole screen a second time, so Off is fastest.", 2, "Auto",
				"On", "Off");
		group();
		slide("MIPMAP_LEVELS", "Mipmap Levels", "Smooths far away block textures. Changing it reloads all textures.", 1, 1,
				v -> v < 0.5 ? "Off" : (int) Math.round(v) + "x");
		tick("EAGLER_DYNAMIC_LIGHTS", "Dynamic Lights", "Torches in hand and burning mobs light up around them. Costs a lot.", 3);
		tick("BLOCK_ALTERNATIVES", "Block Variations", "Random rotations for grass, stone and other blocks so the ground looks less tiled.",
				0);
		group();
		cycle("OF_BETTER_GRASS", "Better Grass", "Grass color on the sides of grass blocks.", 1, "Off", "Fast", "Fancy");
		cycle("OF_CONNECTED_TEXTURES", "Connected Textures",
				"Glass and other blocks join up into one texture (with a resource pack that has them).", 1, "Off", "Fast", "Fancy");
		tick("OF_SMART_LEAVES", "Smart Leaves", "Hides leaf faces you can't see. Faster with Fancy graphics.", 0);
		tick("OF_CUSTOM_SKIES", "Custom Skies", "Skies from your resource pack.", 1);
		tick("OF_CUSTOM_ITEMS", "Custom Items", "Item textures from your resource pack.", 1);

		// ---- Performance ----
		pages.add(list = new ArrayList<>());
		if (VideoCompat.hasRenderScale()) {
			cycle("Resolution",
					"Draws the game at a lower resolution and stretches it. Browsers are usually limited by how many pixels they fill, so this is a big FPS gain on weak computers and big screens.",
					3, FpsBoost.SCALE_NAMES, FpsBoost::scaleIndex, FpsBoost::setScaleIndex);
		}
		final Mod boost = PlebClient.mods().fpsBoost;
		Opt tb = tick("FPS Boost", boost.description(), 3, () -> boost.isEnabled() && !boost.isBlockedByServer(), boost::setEnabled);
		tb.available = !boost.isBlockedByServer();
		group();
		VideoCompat.engineOptions(this);
		group();
		cycle("Entity Distance",
				"Mobs, dropped items and armor stands farther than this aren't drawn. Players always are. Great near big farms.", 2,
				ClientPrefs.ENTITY_DISTANCES, () -> pr.entityDistance, v -> pr.entityDistance = v);
		cycle("Block Entity Distance",
				"Chests, signs, banners and heads farther than this aren't drawn. Huge in spawns full of signs and chests.", 2,
				ClientPrefs.BLOCK_ENTITY_DISTANCES, () -> pr.blockEntityDistance, v -> pr.blockEntityDistance = v);
		cycle("Max Particles", "The most particles of one kind alive at once. Lower keeps explosions and fights smooth.", 2,
				ClientPrefs.PARTICLE_CAPS, () -> pr.maxParticles, v -> pr.maxParticles = v);
		group();
		cycle("Menu Framerate", "The frame cap on the title screen and menus outside a world. Higher makes the menus smoother.", 1,
				ClientPrefs.MENU_FPS, () -> pr.menuFps, v -> pr.menuFps = v);
		cycle("Background Framerate",
				"Caps frames while you're in another window, so the game stops eating your computer. Works with V-Sync on too.", 0,
				ClientPrefs.IDLE_FPS, () -> pr.idleFps, v -> pr.idleFps = v);

		// ---- Advanced ----
		pages.add(list = new ArrayList<>());
		tick("CHUNK_FIX", "Chunk Fix", "Fixes chunks that load with holes in them, at a small cost.", 1);
		tick("USE_VBO", "Use VBOs", "Sends chunks to the graphics card in one go. Usually faster.", 4);
		tick("FBO_ENABLE", "Framebuffer", "Needed by some effects. Leave on unless your graphics driver has trouble.", 4);
		group();
		final Mod fps = PlebClient.mods().fps;
		tick("FPS Counter", "Shows your frame rate on the HUD, so you can see what each option does.", 0, fps::isEnabled, fps::setEnabled);
		tick("PlebClient Video Menu", "Video Settings opens this screen. Turn off to get Minecraft's own list back.", 0, () -> pr.videoMenu,
				v -> pr.videoMenu = v);
		group();
		action("Minecraft's Video Settings...", "Opens the game's own list, with every option it has.", () -> {
			apply();
			openVanilla = true;
			this.mc.displayGuiScreen(VideoCompat.vanilla(this.mc, this.parent));
		});
		action("Reset Performance Options", "Puts PlebClient's own performance options back to their defaults (not Minecraft's). Click twice.",
				() -> {
					if (System.currentTimeMillis() - resetArmedAt > 4000) {
						resetArmedAt = System.currentTimeMillis();
						return;
					}
					resetArmedAt = 0;
					ClientPrefs d = new ClientPrefs();
					pr.entityDistance = d.entityDistance;
					pr.blockEntityDistance = d.blockEntityDistance;
					pr.maxParticles = d.maxParticles;
					pr.menuFps = d.menuFps;
					pr.idleFps = d.idleFps;
					VideoCompat.resetEngineOptions(pr, d);
					PlebClient.saveSettings();
					for (Opt o : pages.get(2)) {
						if (o.kind != ACTION) {
							o.read();
						}
					}
				});
		list = null;
	}

	/** For {@link VideoCompat#engineOptions}: a switch on the Performance page. */
	void engineTick(String name, String tip, int impact, java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set) {
		tick(name, tip, impact, get, set);
	}

	/** For {@link VideoCompat#engineOptions}: a list of values on the Performance page. */
	void engineCycle(String name, String tip, int impact, String[] names, java.util.function.IntSupplier get,
			java.util.function.IntConsumer set) {
		cycle(name, tip, impact, names, get, set);
	}

	// ==================== apply / undo ====================

	private boolean anyChanged() {
		for (List<Opt> p : pages) {
			for (Opt o : p) {
				if (o.changed()) {
					return true;
				}
			}
		}
		return false;
	}

	private void apply() {
		boolean any = false;
		int scale = gs().guiScale;
		for (List<Opt> p : pages) {
			for (Opt o : p) {
				if (o.changed()) {
					any = true;
					try {
						o.set.accept(o.value);
					} catch (Throwable t) {
						// an option this device refused
					}
				}
			}
		}
		if (!any) {
			return;
		}
		gs().saveOptions();
		PlebClient.saveSettings();
		VideoCompat.applied(this.mc);
		for (List<Opt> p : pages) {
			for (Opt o : p) {
				if (o.kind != ACTION) {
					o.read();
				}
			}
		}
		if (gs().guiScale != scale) {
			needsScale = true;
		}
	}

	private void undo() {
		for (List<Opt> p : pages) {
			for (Opt o : p) {
				o.value = o.saved;
			}
		}
	}

	// ==================== layout ====================

	@Override
	protected void build() {
		if (pages == null) {
			buildOptions();
		}
		page = Math.max(0, Math.min(PAGES.length - 1, page));
		int x = 6;
		for (int i = 0; i < PAGES.length; i++) {
			tabX[i] = x;
			tabW[i] = Ui.width(PAGES[i]) + 20;
			x += tabW[i] + 6;
		}
		colX = 6;
		colY = 28;
		colW = Math.max(150, Math.min(240, this.width - 12));
		colH = this.height - colY - 36;
		layoutRows();
	}

	private void layoutRows() {
		int y = 0;
		for (Opt o : pages.get(page)) {
			if (o.gap) {
				y += GROUP_GAP;
			}
			o.y = y;
			y += ROW_H;
		}
		scroll.set(colY, colH, y);
	}

	private int buttonX(int i) {
		return this.width - 6 - (3 - i) * 65 - (2 - i) * 4;
	}

	private int buttonY() {
		return this.height - 26;
	}

	/** The row under the mouse, or null. */
	private Opt rowAt(int mx, int my) {
		if (mx < colX || mx >= colX + colW || my < colY || my >= colY + colH) {
			return null;
		}
		int off = scroll.y();
		for (Opt o : pages.get(page)) {
			int y = colY + o.y - off;
			if (my >= y && my < y + ROW_H) {
				return o;
			}
		}
		return null;
	}

	// ==================== drawing ====================

	@Override
	protected void drawBackdrop() {
		if (this.mc != null && this.mc.theWorld != null) {
			PlebTheme.gradient(0, 0, this.width, this.height, 0xC0101010, 0xD0101010);
		} else {
			super.drawBackdrop();
		}
	}

	@Override
	protected float opened() {
		return 1f;
	}

	private void flat(String label, int x, int y, int w, int h, boolean hover, boolean enabled, boolean selected) {
		Ui.rect(x, y, w, h, hover && enabled ? ROW_HOVER : ROW);
		Ui.shadow(label, x + (w - Ui.width(label)) / 2, y + (h - 8) / 2, enabled ? WHITE : 0x5FFFFFFF);
		if (selected) {
			Ui.rect(x, y + h - 1, w, 1, ACCENT);
		}
	}

	private static boolean in(int mx, int my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	@Override
	protected void drawContent(int mx, int my, float pt) {
		if (needsScale) {
			needsScale = false;
			VideoCompat.guiScaleChanged(this.mc, this);
			return;
		}
		// page tabs
		for (int i = 0; i < PAGES.length; i++) {
			flat(PAGES[i], tabX[i], 6, tabW[i], 18, in(mx, my, tabX[i], 6, tabW[i], 18), true, i == page);
		}
		String brand = "PlebClient";
		int bw = Ui.width(brand);
		if (tabX[PAGES.length - 1] + tabW[PAGES.length - 1] + 12 + bw < this.width - 8) {
			Ui.shadow(brand, this.width - 8 - bw, 11, 0x80FFFFFF);
		}

		// option rows
		int off = scroll.y();
		Opt hover = dragging != null ? dragging : rowAt(mx, my);
		boolean clipped = scroll.max() > 0;
		if (clipped) {
			Ui.clip(colX, colY, colW, colH, this.width, this.height);
		}
		for (Opt o : pages.get(page)) {
			int y = colY + o.y - off;
			if (y + ROW_H <= colY || y >= colY + colH) {
				continue;
			}
			drawRow(o, y, o == hover, mx);
		}
		if (clipped) {
			Ui.unclip();
			scroll.drawBar(colX + colW + 1);
		}

		// Undo, Apply, Done
		boolean changed = anyChanged();
		int by = buttonY();
		flat("Undo", buttonX(0), by, 65, 20, in(mx, my, buttonX(0), by, 65, 20), changed, false);
		flat("Apply", buttonX(1), by, 65, 20, in(mx, my, buttonX(1), by, 65, 20), changed, false);
		flat("Done", buttonX(2), by, 65, 20, in(mx, my, buttonX(2), by, 65, 20), true, false);

		if (hover != null) {
			drawTip(hover, colY + hover.y - off);
		}
	}

	private void drawRow(Opt o, int y, boolean hover, int mx) {
		int x = colX, w = colW;
		Ui.rect(x, y, w, ROW_H, hover && o.available ? ROW_HOVER : ROW);
		int right = x + w - 6;
		int ty = y + (ROW_H - 8) / 2;
		String label = o.name;
		if (o.kind == ACTION && o.name.startsWith("Reset") && System.currentTimeMillis() - resetArmedAt < 4000) {
			label = "Click again to reset";
		}
		int space = w - 12;
		if (!o.available) {
			Ui.shadow("§m" + Ui.fit(label, space), x + 6, ty, DIM);
			return;
		}
		if (o.kind == TICK) {
			boolean on = o.value > 0.5;
			int bx = right - 10, by = y + (ROW_H - 10) / 2;
			int c = on ? ACCENT : WHITE;
			Ui.rect(bx, by, 10, 1, c);
			Ui.rect(bx, by + 9, 10, 1, c);
			Ui.rect(bx, by + 1, 1, 8, c);
			Ui.rect(bx + 9, by + 1, 1, 8, c);
			if (on) {
				Ui.rect(bx + 2, by + 2, 6, 6, ACCENT);
			}
			space -= 16;
		} else if (o.kind == CYCLE) {
			String v = o.valueText();
			Ui.shadow(v, right - Ui.width(v), ty, WHITE);
			space -= Ui.width(v) + 6;
		} else if (o.kind == SLIDER) {
			String v = o.valueText();
			if (hover) {
				int sx = right - SLIDER_W, sy = y + (ROW_H - 10) / 2;
				double f = o.max > o.min ? (o.value - o.min) / (o.max - o.min) : 0;
				int tx = sx + (int) Math.round(f * (SLIDER_W - 4));
				Ui.rect(sx, sy + 4, SLIDER_W, 1, WHITE);
				Ui.rect(tx, sy, 4, 10, WHITE);
				Ui.shadow(v, sx - 6 - Ui.width(v), ty, WHITE);
				space -= SLIDER_W + 12 + Ui.width(v);
			} else {
				Ui.shadow(v, right - Ui.width(v), ty, WHITE);
				space -= Ui.width(v) + 6;
			}
		}
		String shown = Ui.fit(label, Math.max(20, space));
		Ui.shadow(o.changed() ? "§o" + shown : shown, x + 6, ty, WHITE);
	}

	/** Sodium's tooltip: a box beside the hovered row with what it does and what it costs. */
	private void drawTip(Opt o, int rowY) {
		int bx = colX + colW + 3 + (scroll.max() > 0 ? 4 : 0);
		int bw = Math.min(200, this.width - bx - 3);
		boolean below = bw < 110;
		if (below) {
			// no room beside the column: across the bottom instead
			bx = colX;
			bw = Math.min(this.width - 12, 240);
		}
		List<String> lines = new ArrayList<>(Ui.wrap(o.tip, bw - 12));
		if (!o.available) {
			lines.addAll(Ui.wrap("§7Not available on this device.", bw - 12));
		}
		if (IMPACT[o.impact] != null) {
			lines.add("§7Performance Impact: " + IMPACT_CODE[o.impact] + IMPACT[o.impact]);
		}
		int bh = lines.size() * 11 + 6;
		int by = below ? this.height - 32 - bh : Math.max(colY, Math.min(rowY, this.height - 34 - bh));
		Ui.rect(bx, by, bw, bh, ROW_HOVER);
		Ui.rect(bx, by, bw, 1, ACCENT);
		Ui.rect(bx, by + bh - 1, bw, 1, ACCENT);
		Ui.rect(bx, by + 1, 1, bh - 2, ACCENT);
		Ui.rect(bx + bw - 1, by + 1, 1, bh - 2, ACCENT);
		int ty = by + 4;
		for (String s : lines) {
			Ui.shadow(s, bx + 6, ty, WHITE);
			ty += 11;
		}
	}

	// ==================== input ====================

	private void slideTo(Opt o, int mx) {
		int sx = colX + colW - 6 - SLIDER_W;
		double f = Math.max(0, Math.min(1, (mx - sx - 2) / (double) (SLIDER_W - 4)));
		double v = o.min + f * (o.max - o.min);
		if (o.step > 0) {
			v = o.min + Math.round((v - o.min) / o.step) * o.step;
		}
		o.value = Math.max(o.min, Math.min(o.max, v));
	}

	@Override
	protected void clicked(int mx, int my, int button) {
		for (int i = 0; i < PAGES.length; i++) {
			if (in(mx, my, tabX[i], 6, tabW[i], 18)) {
				if (page != i) {
					page = i;
					scroll.reset();
					layoutRows();
				}
				click();
				return;
			}
		}
		int by = buttonY();
		if (in(mx, my, buttonX(2), by, 65, 20)) {
			click();
			back();
			return;
		}
		if (anyChanged()) {
			if (in(mx, my, buttonX(0), by, 65, 20)) {
				click();
				undo();
				return;
			}
			if (in(mx, my, buttonX(1), by, 65, 20)) {
				click();
				apply();
				return;
			}
		}
		if (my < 26 && mx > this.width - 80) {
			EasterEggs.videoTitleClicked();
			return;
		}
		Opt o = rowAt(mx, my);
		if (o == null || !o.available) {
			return;
		}
		switch (o.kind) {
		case TICK:
			o.value = o.value > 0.5 ? 0 : 1;
			click();
			break;
		case CYCLE: {
			int n = o.names.length;
			int dir = button == 1 || isShiftKeyDown() ? -1 : 1;
			o.value = (((int) Math.round(o.value) + dir) % n + n) % n;
			click();
			break;
		}
		case SLIDER:
			if (mx >= colX + colW - 6 - SLIDER_W - 4) {
				dragging = o;
				slideTo(o, mx);
			}
			break;
		default:
			click();
			o.action.run();
			break;
		}
	}

	@Override
	protected void mouseClickMove(int mx, int my, int button, long held) {
		super.mouseClickMove(mx, my, button, held);
		if (dragging != null) {
			slideTo(dragging, mx);
		}
	}

	@Override
	protected void mouseReleased(int mx, int my, int state) {
		super.mouseReleased(mx, my, state);
		if (dragging != null) {
			dragging = null;
			click();
		}
	}

	@Override
	protected void scrolled(int mx, int my, int dir) {
		Opt o = rowAt(mx, my);
		if (o != null && o.kind == SLIDER && o.available && mx >= colX + colW - 6 - SLIDER_W - 4 && scroll.max() <= 0) {
			double step = o.step > 0 ? o.step : (o.max - o.min) / 100;
			o.value = Math.max(o.min, Math.min(o.max, o.value + dir * step));
			return;
		}
		scroll.wheel(dir);
	}

	@Override
	protected void tick() {
		// something else changed the game's options (FPS Boost, a key): show the new values
		if (pages != null && dragging == null && !anyChanged()) {
			for (List<Opt> p : pages) {
				for (Opt o : p) {
					if (o.kind != ACTION) {
						o.read();
					}
				}
			}
		}
	}

	@Override
	protected void key(char c, int key) {
		if (key == 15) { // Tab: next page
			page = (page + (isShiftKeyDown() ? PAGES.length - 1 : 1)) % PAGES.length;
			scroll.reset();
			layoutRows();
		} else if (key == 28 || key == 156) { // Enter: apply
			apply();
		}
	}

	@Override
	protected void back() {
		apply();
		this.mc.gameSettings.saveOptions();
		PlebClient.saveSettings();
		this.mc.displayGuiScreen(VideoCompat.closeTo(this.mc, this.parent));
		if (this.parent == null && this.mc.theWorld != null) {
			this.mc.setIngameFocus();
		}
	}
}
