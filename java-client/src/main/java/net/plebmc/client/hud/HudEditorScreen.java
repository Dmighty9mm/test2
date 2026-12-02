package net.plebmc.client.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import net.minecraft.client.gui.GuiScreen;
import net.plebmc.client.mods.ClientPrefs;
import net.plebmc.client.mods.HudBox;
import net.plebmc.client.mods.Mod;

/**
 * The HUD editor, drawn over the live game.
 *
 * <ul>
 * <li>A toolbar (bottom center, or top when elements sit there) with
 * Elements, Snapping, Grid, Undo, Reset all and Done.</li>
 * <li>Drag an element to move it. It snaps to the screen edges, the center,
 * other elements and (with Grid on) the grid; it always stays on screen,
 * and if it is dropped on another element it moves to the nearest free
 * spot. Holding Shift while dragging (or turning Snapping off) places it
 * exactly where the mouse puts it: no snapping, and it may overlap.</li>
 * <li>Drag any corner, or scroll over an element, to resize it (50% to
 * 200%); the opposite corner stays put.</li>
 * <li>The selected element gets an inspector beside it: size, text color
 * and background swatches, Hide, Reset and More options.</li>
 * <li>The Elements drawer lists every HUD element with a show/hide eye.</li>
 * <li>Keys: arrows nudge (Shift: 10 pixels), Tab picks the next element,
 * Delete hides it, Ctrl+Z undoes, G toggles the grid, E the drawer, Esc
 * deselects and then closes.</li>
 * </ul>
 * Positions are stored as fractions of the screen, so a layout survives
 * resizes and GUI scales.
 */
public final class HudEditorScreen extends PlebScreen {

	private static final int SNAP = 4;
	private static final int GRID = 8;
	private static final int DRAWER_W = 136;
	private static final int INSPECTOR_W = 160;
	private static final int BAR_H = 22;

	/** Remembered while the client runs. */
	private static boolean drawerOpen;
	private static boolean drawerLeft;

	private Mod selected;
	private Mod dragging;
	private boolean resizing;
	/** The corner being dragged: true when it is on the left / top side. */
	private boolean cornerLeft, cornerTop;
	/** The opposite corner, which stays where it is while resizing. */
	private int anchorX, anchorY;
	private float resizeBase;
	private int grabDX, grabDY;
	/** Where the mouse went down; a drag only starts once it has moved a little (a click just picks). */
	private int pressX, pressY;
	private boolean moved;
	private float dragFromX, dragFromY;
	/** What the element looked like when the drag started (for undo). */
	private List<State> dragBefore;
	/** Snap guide lines for this frame (x or y, -1 = none). */
	private int guideX = -1, guideY = -1;
	private String notice;
	private long noticeAt;
	private long resetAllArmedAt;
	private boolean barTop;
	private int barX, barY, barW;

	public HudEditorScreen(GuiScreen parent) {
		this(parent, null);
	}

	public HudEditorScreen(GuiScreen parent, Mod select) {
		super(parent);
		this.selected = select;
	}

	/** True while elements go exactly where they're dragged: Shift held, or Snapping switched off. */
	private static boolean free() {
		return GuiScreen.isShiftKeyDown() || !ClientPrefs.get().hudSnap;
	}

	private static boolean grid() {
		return ClientPrefs.get().hudGrid;
	}

	private static List<Mod> hudMods() {
		List<Mod> out = new ArrayList<>();
		for (Mod m : PlebClient.mods().all()) {
			if (m.hasHud()) {
				out.add(m);
			}
		}
		return out;
	}

	// ==================== undo ====================

	/** One element's place and look. */
	private static final class State {
		final Mod m;
		final float fx, fy;
		final boolean on;
		final int scale, color, background;

		State(Mod m) {
			this.m = m;
			this.fx = m.fx();
			this.fy = m.fy();
			this.on = m.isEnabled();
			this.scale = get(m, "scale");
			this.color = get(m, "color");
			this.background = get(m, "background");
		}

		private static int get(Mod m, String key) {
			Mod.Setting s = m.setting(key);
			return s == null ? -1 : s.get();
		}

		private static void put(Mod m, String key, int v) {
			Mod.Setting s = m.setting(key);
			if (s != null && v >= 0) {
				s.set(v);
			}
		}

		boolean same(State o) {
			return o.fx == fx && o.fy == fy && o.on == on && o.scale == scale && o.color == color && o.background == background;
		}

		void restore() {
			m.setPosition(fx, fy);
			put(m, "scale", scale);
			put(m, "color", color);
			put(m, "background", background);
			if (m.isEnabled() != on && !m.isBlockedByServer()) {
				m.setEnabled(on);
			}
		}
	}

	private final List<List<State>> undo = new ArrayList<>();
	private Mod lastNudged;
	private long lastNudgeAt;

	private static List<State> capture(Mod m) {
		List<State> s = new ArrayList<>();
		s.add(new State(m));
		return s;
	}

	private static List<State> captureAll() {
		List<State> s = new ArrayList<>();
		for (Mod m : hudMods()) {
			s.add(new State(m));
		}
		return s;
	}

	private void remember(List<State> before) {
		if (before == null || before.isEmpty()) {
			return;
		}
		boolean changed = false;
		for (State st : before) {
			if (!st.same(new State(st.m))) {
				changed = true;
				break;
			}
		}
		if (!changed) {
			return;
		}
		undo.add(before);
		while (undo.size() > 60) {
			undo.remove(0);
		}
		lastNudged = null;
	}

	/** Runs a change to one element and remembers how it was before. */
	private void change(Mod m, Runnable r) {
		List<State> before = capture(m);
		r.run();
		remember(before);
		PlebClient.saveSettings();
	}

	private void undo() {
		if (undo.isEmpty()) {
			notice("Nothing to undo");
			return;
		}
		List<State> step = undo.remove(undo.size() - 1);
		for (State st : step) {
			st.restore();
		}
		lastNudged = null;
		PlebClient.saveSettings();
		notice(step.size() == 1 ? "Undid the last change to " + step.get(0).m.name() : "Undid Reset all");
		rebuild();
	}

	// ==================== geometry ====================

	/** On-screen {x, y, w, h} of a mod's element, or null when it draws nothing. */
	private int[] rectOf(Mod m) {
		if (m == null || !m.isEnabled()) {
			return null;
		}
		HudBox box = m.preview(PlebClient.view(), PlebClient.MEASURE);
		if (box == null || box.width <= 0) {
			return null;
		}
		float sc = m.hudScale();
		int w = Math.max(1, Math.round(box.width * sc));
		int h = Math.max(1, Math.round(box.height * sc));
		int[] p = net.plebmc.client.mods.ModRegistry.place(m, w, h, this.width, this.height);
		return new int[] { p[0], p[1], w, h };
	}

	/** Puts the element's top-left at x,y (clamped on screen). */
	private void moveTo(Mod m, int x, int y, int w, int h) {
		x = Math.max(0, Math.min(this.width - w, x));
		y = Math.max(0, Math.min(this.height - h, y));
		m.setPosition((x + (m.centerAnchored() ? w / 2f : 0f)) / this.width, y / (float) this.height);
	}

	private static boolean overlaps(int[] a, int[] b) {
		return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
	}

	/** The first other element this one overlaps, or null. */
	private Mod overlapping(Mod m, int[] r) {
		for (Mod o : hudMods()) {
			if (o == m) {
				continue;
			}
			int[] or = rectOf(o);
			if (or != null && overlaps(r, or)) {
				return o;
			}
		}
		return null;
	}

	/**
	 * Moves an element off any element it covers: the nearest free spot
	 * (searching outward), or back where the drag started if there is none.
	 */
	private void resolveOverlap(Mod m) {
		int[] r = rectOf(m);
		if (r == null) {
			return;
		}
		Mod hit = overlapping(m, r);
		if (hit == null) {
			return;
		}
		for (int d = 2; d <= Math.max(this.width, this.height); d += 2) {
			int[][] tries = { { r[0], r[1] - d }, { r[0], r[1] + d }, { r[0] - d, r[1] }, { r[0] + d, r[1] },
					{ r[0] - d, r[1] - d }, { r[0] + d, r[1] - d }, { r[0] - d, r[1] + d }, { r[0] + d, r[1] + d } };
			for (int[] t : tries) {
				if (t[0] < 0 || t[1] < 0 || t[0] + r[2] > this.width || t[1] + r[3] > this.height) {
					continue;
				}
				int[] c = { t[0], t[1], r[2], r[3] };
				if (overlapping(m, c) == null) {
					moveTo(m, t[0], t[1], r[2], r[3]);
					notice("Moved " + m.name() + " so it doesn't cover " + hit.name());
					return;
				}
			}
		}
		m.setPosition(dragFromX, dragFromY);
		notice("No free space there, " + m.name() + " went back");
	}

	private void resolveOverlapFromDefault(Mod m) {
		dragFromX = m.fx();
		dragFromY = m.fy();
		resolveOverlap(m);
	}

	private void notice(String s) {
		notice = s;
		noticeAt = System.currentTimeMillis();
	}

	// ==================== small widgets ====================

	/** A toolbar button: icon, optional label, and a lit state for switches. */
	private final class Chip extends W {
		final String icon;
		final String label;
		final BooleanSupplier lit;
		final Runnable action;
		boolean primary, danger;

		Chip(String icon, String label, BooleanSupplier lit, Runnable action) {
			this.icon = icon;
			this.label = label;
			this.lit = lit;
			this.action = action;
		}

		@Override
		void draw(int mx, int my) {
			int acc = Ui.accent();
			boolean on = lit != null && lit.getAsBoolean();
			float hv = enabled ? hover : 0f;
			int fg;
			if (primary) {
				PlebTheme.gradientRound(x, y, w, h, Ui.mix(acc, 0xFFFFFFFF, 0.12f + 0.15f * hv), Ui.mix(acc, 0xFF000000, 0.15f));
				fg = Ui.ON_ACCENT;
			} else if (danger && armed()) {
				Ui.round(x, y, w, h, Ui.mix(0xF2512228, 0xF2702A30, hv));
				Ui.outline(x, y, w, h, Ui.BAD);
				fg = 0xFFFFC4C4;
			} else {
				int fill = on ? Ui.alpha(acc, 0x30 + Math.round(0x18 * hv)) : Ui.mix(0x00000000, 0x30FFFFFF, hv * 0.6f);
				Ui.round(x, y, w, h, fill);
				if (on) {
					Ui.outline(x, y, w, h, Ui.alpha(acc, 0x90));
				}
				fg = !enabled ? Ui.FAINT : on ? Ui.TEXT : Ui.mix(Ui.MUTED, Ui.TEXT, hv);
			}
			int ic = primary ? Ui.ON_ACCENT : danger ? Ui.mix(Ui.mix(Ui.MUTED, Ui.BAD, 0.5f), Ui.BAD, hv) : on ? acc : fg;
			int tw = label == null ? 0 : Ui.width(label) + 4;
			int cx = x + (w - 9 - tw) / 2;
			Ui.icon(icon, cx, y + (h - 9) / 2, 1, enabled ? ic : Ui.FAINT);
			if (label != null) {
				Ui.text(label, cx + 13, y + (h - 8) / 2, fg);
			}
		}

		@Override
		void click(int mx, int my, int button) {
			if (button == 0 && action != null) {
				action.run();
			}
		}
	}

	private boolean armed() {
		return System.currentTimeMillis() - resetAllArmedAt < 3000;
	}

	/** A color or background swatch in the inspector. */
	private final class Swatch extends W {
		final String key;
		final int index;

		Swatch(String key, int index) {
			this.key = key;
			this.index = index;
		}

		@Override
		void draw(int mx, int my) {
			if (selected == null) {
				return;
			}
			Mod.Setting st = selected.setting(key);
			if (st == null) {
				return;
			}
			boolean sel = st.get() == index;
			int acc = Ui.accent();
			if (sel) {
				Ui.outline(x - 2, y - 2, w + 4, h + 4, acc);
			} else if (hover > 0.05f) {
				Ui.outline(x - 2, y - 2, w + 4, h + 4, Ui.alpha(0xFFFFFFFF, Math.round(0x70 * hover)));
			}
			if ("color".equals(key)) {
				int c = Mod.colorAt(index);
				if (c == Mod.CHROMA) {
					long now = System.currentTimeMillis();
					for (int i = 0; i < w; i++) {
						Ui.rect(x + i, y, 1, h, Mod.chroma(i * 25f, now));
					}
				} else {
					Ui.rect(x, y, w, h, c | 0xFF000000);
				}
				if (index == 7) {
					Ui.text("A", x + (w - Ui.width("A")) / 2 + 1, y + (h - 8) / 2 + 1, 0xA0000000);
				}
			} else {
				// a checkerboard so the see-through backgrounds read as see-through
				for (int i = 0; i < w; i += 3) {
					for (int j = 0; j < h; j += 3) {
						Ui.rect(x + i, y + j, Math.min(3, w - i), Math.min(3, h - j), ((i + j) / 3 % 2 == 0) ? 0xFF9AA5AE : 0xFF6A747C);
					}
				}
				int bg = Mod.BACKGROUNDS[index];
				if (bg != 0) {
					Ui.rect(x, y, w, h, bg);
				} else {
					Ui.rect(x + 1, y + h / 2, w - 2, 1, Ui.BAD);
				}
			}
			Ui.outline(x, y, w, h, 0x50000000);
		}

		@Override
		void click(int mx, int my, int button) {
			if (selected == null || button != 0) {
				return;
			}
			Mod m = selected;
			Mod.Setting st = m.setting(key);
			if (st != null && st.get() != index) {
				change(m, () -> st.set(index));
			}
		}
	}

	/** A row in the Elements drawer: eye (show/hide), name and size. */
	private final class ElementRow extends W {
		final Mod m;
		int baseY;

		ElementRow(Mod m) {
			this.m = m;
			this.tip = m.description();
		}

		@Override
		void draw(int mx, int my) {
			boolean blocked = m.isBlockedByServer();
			boolean on = m.isEnabled();
			boolean sel = m == selected;
			int acc = Ui.accent();
			Ui.round(x, y, w, h, sel ? Ui.alpha(acc, 0x2C) : Ui.mix(0x00000000, Ui.HOVER, hover));
			if (sel) {
				Ui.rect(x, y + 2, 2, h - 4, acc);
			}
			boolean eyeHover = mx >= x && mx < x + 15 && my >= y && my < y + h;
			if (eyeHover && !blocked) {
				Ui.round(x + 1, y + 1, 13, h - 2, 0x30FFFFFF);
			}
			Ui.icon(blocked ? "lock" : on ? "eye" : "close", x + 3, y + (h - 9) / 2, 1,
					blocked ? Ui.BAD : on ? (eyeHover ? Ui.TEXT : acc) : Ui.FAINT);
			String size = on && m.setting("scale") != null ? m.setting("scale").label() : null;
			int sw = size == null ? 0 : Ui.width(size) + 4;
			Ui.text(Ui.fit(m.name(), w - 22 - sw), x + 17, y + (h - 8) / 2, on && !blocked ? Ui.TEXT : Ui.FAINT);
			if (size != null && !"100%".equals(size)) {
				Ui.text(size, x + w - sw, y + (h - 8) / 2, Ui.FAINT);
			}
		}

		@Override
		void click(int mx, int my, int button) {
			if (m.isBlockedByServer()) {
				selected = m;
				rebuild();
				return;
			}
			boolean eye = mx < x + 15;
			if (eye || !m.isEnabled()) {
				change(m, () -> {
					m.setEnabled(!m.isEnabled());
					if (m.isEnabled()) {
						resolveOverlapFromDefault(m);
					}
				});
				if (!m.isEnabled() && selected == m) {
					selected = null;
				} else if (!eye) {
					selected = m;
				}
				rebuild();
				return;
			}
			selected = m;
			rebuild();
		}
	}

	// ==================== layout ====================

	private final List<ElementRow> listRows = new ArrayList<>();
	private final Scroll listScroll = new Scroll();
	/** Inspector widgets and where they sit inside it. */
	private final List<W> inspector = new ArrayList<>();
	private final List<int[]> inspectorAt = new ArrayList<>();
	/** Labels inside the inspector: text, x, y. */
	private final List<Object[]> inspectorText = new ArrayList<>();
	private int inspectorH;
	private int ix, iy;

	private int dx() {
		return drawerLeft ? 6 : this.width - DRAWER_W - 6;
	}

	private boolean overDrawer(int mx, int my) {
		return drawerOpen && mx >= dx() && mx < dx() + DRAWER_W && my >= 6 && my < this.height - 6;
	}

	private boolean overBar(int mx, int my) {
		return mx >= barX && mx < barX + barW && my >= barY && my < barY + BAR_H;
	}

	private boolean overInspector(int mx, int my) {
		return selected != null && rectOf(selected) != null && dragging == null && mx >= ix && mx < ix + INSPECTOR_W
				&& my >= iy && my < iy + inspectorH;
	}

	/** Whether any element sits in a band of the screen (to keep the toolbar off it). */
	private boolean anyIn(int y, int h) {
		int[] band = { barX, y, barW, h };
		for (Mod m : hudMods()) {
			int[] r = rectOf(m);
			if (r != null && overlaps(r, band)) {
				return true;
			}
		}
		return false;
	}

	@Override
	protected void build() {
		buildToolbar();
		buildDrawer();
		buildInspector();
	}

	private void buildToolbar() {
		List<Chip> chips = new ArrayList<>();
		Chip el = new Chip("hud", "Elements", () -> drawerOpen, () -> {
			drawerOpen = !drawerOpen;
			rebuild();
		});
		el.tip = "Every HUD element: show, hide and pick (E)";
		chips.add(el);
		Chip snap = new Chip("drag", "Snap", () -> ClientPrefs.get().hudSnap, () -> {
			ClientPrefs p = ClientPrefs.get();
			p.hudSnap = !p.hudSnap;
			PlebClient.saveSettings();
		});
		snap.tip = "Elements snap to edges, the center and each other, and move apart when they overlap. "
				+ "Off, or with Shift held while dragging, they go exactly where you put them.";
		chips.add(snap);
		Chip gridChip = new Chip("all", "Grid", HudEditorScreen::grid, () -> {
			ClientPrefs p = ClientPrefs.get();
			p.hudGrid = !p.hudGrid;
			PlebClient.saveSettings();
		});
		gridChip.tip = "Show a grid and snap to it while Snap is on (G)";
		chips.add(gridChip);
		Chip und = new Chip("back", "Undo", null, this::undo);
		und.tip = "Undo the last move or change (Ctrl+Z)";
		chips.add(und);
		Chip reset = new Chip("reset", null, null, () -> {
			if (!armed()) {
				resetAllArmedAt = System.currentTimeMillis();
				notice("Click Reset all again to put every element back");
				return;
			}
			resetAllArmedAt = 0;
			List<State> before = captureAll();
			for (Mod m : hudMods()) {
				m.resetPosition();
				m.resetSettings();
			}
			remember(before);
			PlebClient.saveSettings();
			notice("Every element is back to its default place and look (Ctrl+Z to undo)");
			rebuild();
		});
		reset.danger = true;
		reset.tip = "Reset all: every element's position, size and colors back to default (click twice)";
		chips.add(reset);
		Chip done = new Chip("check", "Done", null, this::back);
		done.primary = true;
		done.tip = "Save and close (Esc)";
		chips.add(done);

		int pad = 3, gap = 2;
		int total = pad * 2 - gap;
		int[] ws = new int[chips.size()];
		for (int i = 0; i < chips.size(); i++) {
			Chip c = chips.get(i);
			ws[i] = c.label == null ? 18 : Ui.width(c.label) + 26;
			total += ws[i] + gap;
		}
		barW = total;
		barX = (this.width - barW) / 2;
		int bottomY = this.height - BAR_H - 6;
		// the toolbar goes to the top when elements are in its way at the bottom and not at the top
		barTop = anyIn(bottomY - 2, BAR_H + 6) && !anyIn(4, BAR_H + 6);
		barY = barTop ? 6 : bottomY;
		int x = barX + pad;
		for (int i = 0; i < chips.size(); i++) {
			Chip c = chips.get(i);
			c.at(x, barY + 3, ws[i], BAR_H - 6);
			widgets.add(c);
			x += ws[i] + gap;
		}
		und.enabled = true;
	}

	private void buildDrawer() {
		listRows.clear();
		if (!drawerOpen) {
			return;
		}
		int x = dx(), w = DRAWER_W;
		Button side = button("", x + w - 34, 11, 14, 14, () -> {
			drawerLeft = !drawerLeft;
			rebuild();
		});
		side.icon("drag").style(Style.GHOST).tip("Move this list to the other side");
		Button close = button("", x + w - 18, 11, 14, 14, () -> {
			drawerOpen = false;
			rebuild();
		});
		close.icon("close").style(Style.GHOST).tip("Close the list (E)");

		int listTop = 48;
		int listH = Math.max(15, this.height - 6 - 22 - listTop);
		int[] clip = { x + 2, listTop, w - 4, listH };
		int y = listTop;
		// the elements on screen first, then the hidden ones
		List<Mod> order = new ArrayList<>();
		for (Mod m : hudMods()) {
			if (m.isEnabled() && !m.isBlockedByServer()) {
				order.add(m);
			}
		}
		for (Mod m : hudMods()) {
			if (!order.contains(m)) {
				order.add(m);
			}
		}
		for (Mod m : order) {
			ElementRow row = new ElementRow(m);
			row.at(x + 4, y, w - 12, 15);
			row.baseY = y;
			row.clip = clip;
			widgets.add(row);
			listRows.add(row);
			y += 16;
		}
		listScroll.set(listTop, listH, y - listTop);
	}

	private void buildInspector() {
		inspector.clear();
		inspectorAt.clear();
		inspectorText.clear();
		if (selected == null) {
			return;
		}
		Mod m = selected;
		int w = INSPECTOR_W, p = 6;
		int y = 22;
		Button close = new Button("", () -> {
			selected = null;
			rebuild();
		});
		close.icon("close").style(Style.GHOST).tip("Deselect (Esc)");
		addInspector(close, w - 18, 4, 14, 14);

		Mod.Setting scale = m.setting("scale");
		if (scale != null) {
			inspectorText.add(new Object[] { "Size", p, y + 3 });
			Button minus = new Button("-", () -> resize(m, -1));
			minus.tip("Smaller (scroll down over it)");
			addInspector(minus, w - p - 66, y, 16, 14);
			Button plus = new Button("+", () -> resize(m, 1));
			plus.tip("Bigger (scroll up over it)");
			addInspector(plus, w - p - 16, y, 16, 14);
			inspectorText.add(new Object[] { "#scale", w - p - 33, y + 3 });
			y += 20;
		}
		if (m.setting("color") != null) {
			inspectorText.add(new Object[] { "Text color", p, y });
			y += 11;
			for (int i = 0; i < Mod.COLOR_NAMES.length; i++) {
				Swatch s = new Swatch("color", i);
				s.tip = Mod.COLOR_NAMES[i] + (i == 0 ? " (the element's own colors)" : i == 7 ? " (your accent color)" : i == 8 ? " (a moving rainbow)" : "");
				addInspector(s, p + 2 + i * 15, y + 2, 11, 11);
			}
			y += 19;
		}
		if (m.setting("background") != null) {
			inspectorText.add(new Object[] { "Background", p, y });
			y += 11;
			for (int i = 0; i < Mod.BACKGROUND_NAMES.length; i++) {
				Swatch s = new Swatch("background", i);
				s.tip = Mod.BACKGROUND_NAMES[i] + (i == 2 ? " (default)" : "");
				addInspector(s, p + 2 + i * 15, y + 2, 11, 11);
			}
			y += 19;
		}
		y += 2;
		int bw = (w - 2 * p - 4) / 3;
		Button hide = new Button("Hide", () -> {
			change(m, () -> m.setEnabled(false));
			selected = null;
			notice(m.name() + " is hidden. Bring it back from Elements (Ctrl+Z to undo)");
			rebuild();
		});
		hide.icon("close").tip("Hide this element (Delete)");
		hide.enabled = !m.isBlockedByServer();
		addInspector(hide, p, y, bw, 15);
		Button reset = new Button("Reset", () -> change(m, () -> {
			m.resetPosition();
			for (String key : new String[] { "scale", "color", "background" }) {
				Mod.Setting st = m.setting(key);
				if (st != null) {
					st.set(st.def);
				}
			}
			resolveOverlapFromDefault(m);
		}));
		reset.icon("reset").tip("Back to its default place, size and colors");
		addInspector(reset, p + bw + 2, y, bw, 15);
		Button more = new Button("More", () -> this.mc.displayGuiScreen(new ModSettingsScreen(this, m)));
		more.icon("settings").tip("Everything else " + m.name() + " can do");
		more.enabled = !m.settings().isEmpty();
		addInspector(more, p + 2 * (bw + 2), y, bw, 15);
		y += 15 + p;
		inspectorH = y;
	}

	private void addInspector(W w, int rx, int ry, int ww, int wh) {
		w.at(rx, ry, ww, wh);
		inspector.add(w);
		inspectorAt.add(new int[] { rx, ry });
		widgets.add(w);
	}

	/** Puts the inspector beside the selected element and moves its widgets there. */
	private void placeInspector() {
		int[] r = rectOf(selected);
		boolean show = r != null && dragging == null;
		if (show) {
			int w = INSPECTOR_W, h = inspectorH;
			int left = drawerOpen && drawerLeft ? DRAWER_W + 12 : 4;
			int right = drawerOpen && !drawerLeft ? this.width - DRAWER_W - 12 : this.width - 4;
			if (r[0] + r[2] + 8 + w <= right) {
				ix = r[0] + r[2] + 8;
			} else if (r[0] - 8 - w >= left) {
				ix = r[0] - 8 - w;
			} else {
				ix = Math.max(left, Math.min(right - w, r[0]));
			}
			boolean side = ix >= r[0] + r[2] || ix + w <= r[0];
			if (side) {
				iy = Math.max(4, Math.min(this.height - h - 4, r[1]));
			} else if (r[1] + r[3] + 8 + h <= this.height - 4) {
				iy = r[1] + r[3] + 8;
			} else {
				iy = Math.max(4, r[1] - 8 - h);
			}
		}
		for (int i = 0; i < inspector.size(); i++) {
			W w = inspector.get(i);
			w.visible = show;
			w.x = ix + inspectorAt.get(i)[0];
			w.y = iy + inspectorAt.get(i)[1];
		}
	}

	private void resize(Mod m, int dir) {
		Mod.Setting st = m.setting("scale");
		if (st == null) {
			return;
		}
		int v = Math.max(0, Math.min(Mod.SCALES.length - 1, st.get() + dir));
		if (v == st.get()) {
			notice(dir > 0 ? "That's the biggest size" : "That's the smallest size");
			return;
		}
		change(m, () -> {
			int[] r = rectOf(m);
			st.set(v);
			int[] nr = rectOf(m);
			if (r != null && nr != null) {
				// grow around the middle, staying on screen
				moveTo(m, r[0] + (r[2] - nr[2]) / 2, r[1] + (r[3] - nr[3]) / 2, nr[2], nr[3]);
			}
			if (!free()) {
				resolveOverlapFromDefault(m);
			}
		});
	}

	// ==================== drawing ====================

	@Override
	protected void drawBackdrop() {
		Ui.rect(0, 0, this.width, this.height, 0x30000000);
		if (grid()) {
			for (int x = GRID; x < this.width; x += GRID) {
				Ui.rect(x, 0, 1, this.height, x % (GRID * 4) == 0 ? 0x1CFFFFFF : 0x0CFFFFFF);
			}
			for (int y = GRID; y < this.height; y += GRID) {
				Ui.rect(0, y, this.width, 1, y % (GRID * 4) == 0 ? 0x1CFFFFFF : 0x0CFFFFFF);
			}
		}
		// center lines to line things up with
		Ui.rect(this.width / 2, 0, 1, this.height, 0x22FFFFFF);
		Ui.rect(0, this.height / 2, this.width, 1, 0x22FFFFFF);
	}

	@Override
	protected float opened() {
		return 1f; // the HUD shouldn't slide
	}

	@Override
	protected void drawContent(int mx, int my, float pt) {
		guideX = guideY = -1;
		if (dragging != null) {
			drag(mx, my);
		}
		int acc = Ui.accent();
		Mod hover = elementAt(mx, my);
		for (Mod m : hudMods()) {
			int[] r = rectOf(m);
			if (r == null) {
				continue;
			}
			HudBox box = m.preview(PlebClient.view(), PlebClient.MEASURE);
			boolean sel = m == selected;
			boolean bad = m.isBlockedByServer() || (m == dragging && !free() && overlapping(m, r) != null);
			int outline = bad ? Ui.BAD : sel ? acc : m == hover ? 0xC0FFFFFF : 0x40FFFFFF;
			if (sel || m == hover) {
				Ui.rect(r[0], r[1], r[2], r[3], sel ? Ui.alpha(acc, 0x22) : 0x14FFFFFF);
			}
			PlebClient.drawMod(m, box, this.width, this.height, outline);
			if (sel && !m.isBlockedByServer() && m.setting("scale") != null) {
				// a handle on every corner (each one resizes)
				for (int[] c : new int[][] { { r[0], r[1] }, { r[0] + r[2], r[1] }, { r[0], r[1] + r[3] }, { r[0] + r[2], r[1] + r[3] } }) {
					Ui.rect(c[0] - 3, c[1] - 3, 6, 6, acc);
					Ui.rect(c[0] - 2, c[1] - 2, 4, 4, 0xFFFFFFFF);
				}
			}
		}
		// a name tag over the selected or hovered element
		// (not over the selected element while its inspector, which names it, is open)
		Mod tagged = dragging != null ? dragging : hover != null && hover != selected ? hover : null;
		int[] tr = rectOf(tagged);
		if (tr != null) {
			String tag = tagged.name();
			if (dragging != null && !resizing) {
				tag += "  " + tr[0] + ", " + tr[1];
			} else if (tagged.setting("scale") != null) {
				tag += "  " + tagged.setting("scale").label();
			}
			int pw = Ui.pillWidth(tag);
			int px = Math.max(0, Math.min(this.width - pw, tr[0]));
			int py = tr[1] - 14 >= 0 ? tr[1] - 14 : tr[1] + tr[3] + 3;
			Ui.pill(tag, px, py, tagged == selected || tagged == dragging ? Ui.ON_ACCENT : Ui.TEXT,
					tagged == selected || tagged == dragging ? acc : 0xE0101418);
		}
		if (guideX >= 0) {
			Ui.rect(guideX, 0, 1, this.height, Ui.alpha(acc, 0xC0));
		}
		if (guideY >= 0) {
			Ui.rect(0, guideY, this.width, 1, Ui.alpha(acc, 0xC0));
		}
		if (dragging != null && free() && !resizing) {
			Ui.pill("Free move", this.width / 2 - Ui.pillWidth("Free move") / 2, barTop ? barY + BAR_H + 4 : barY - 15, Ui.TEXT, 0xE0101418);
		}

		// ---- the inspector ----
		placeInspector();
		if (selected != null && !inspector.isEmpty() && inspector.get(0).visible) {
			int w = INSPECTOR_W, h = inspectorH;
			panel(ix, iy, w, h);
			Ui.icon(ModsScreen.icon(selected.category()), ix + 6, iy + 7, 1, acc);
			Ui.text(Ui.fit(selected.name(), w - 40), ix + 19, iy + 7, Ui.TEXT);
			Ui.rect(ix + 6, iy + 18, w - 12, 1, Ui.BORDER_SOFT);
			for (Object[] t : inspectorText) {
				String s = (String) t[0];
				int tx = ix + (Integer) t[1], ty = iy + (Integer) t[2];
				if ("#scale".equals(s)) {
					Mod.Setting st = selected.setting("scale");
					String v = st == null ? "" : st.label();
					Ui.centered(v, tx + 1, ty, acc);
				} else {
					Ui.text(s, tx, ty, Ui.MUTED);
				}
			}
			if (selected.isBlockedByServer()) {
				Ui.text("Blocked by this server", ix + 6, iy + h + 3, Ui.BAD);
			}
		}

		// ---- the drawer ----
		if (drawerOpen) {
			int x = dx(), w = DRAWER_W, h = this.height - 12;
			Ui.window(x, 6, w, h);
			Ui.icon("hud", x + 7, 14, 1, acc);
			Ui.text("Elements", x + 20, 15, Ui.TEXT);
			int on = 0, total = 0;
			for (Mod m : hudMods()) {
				total++;
				if (m.isEnabled() && !m.isBlockedByServer()) {
					on++;
				}
			}
			Ui.text(on + " of " + total + " on screen", x + 7, 31, Ui.FAINT);
			Ui.rect(x + 6, 43, w - 12, 1, Ui.BORDER_SOFT);
			int off = listScroll.y();
			for (ElementRow row : listRows) {
				row.y = row.baseY - off;
			}
			listScroll.drawBar(x + w - 6);
			Ui.text(Ui.fit("Eye: show / hide", w - 14), x + 7, this.height - 22, Ui.FAINT);
		}

		// ---- the toolbar ----
		panel(barX, barY, barW, BAR_H);

		// ---- notice, or the key help ----
		int ny = barTop ? barY + BAR_H + 6 : barY - 18;
		if (notice != null && System.currentTimeMillis() - noticeAt < 3500) {
			int nw = Math.min(this.width - 20, Ui.width(notice) + 14);
			int nx = (this.width - nw) / 2;
			Ui.card(nx, ny, nw, 15, 0xF0101418, Ui.alpha(acc, 0x90));
			Ui.text(Ui.fit(notice, nw - 12), nx + 7, ny + 4, Ui.TEXT);
		} else if (dragging == null && selected == null && !(dragging != null && free())) {
			String[][] keys = { { "Drag", "move" }, { "Shift", "free" }, { "Wheel", "size" }, { "Tab", "next" }, { "Ctrl+Z", "undo" } };
			int tw = 0;
			for (String[] k : keys) {
				tw += Ui.width(k[0]) + 6 + 3 + Ui.width(k[1]) + 9;
			}
			tw -= 9;
			if (tw < this.width - 12) {
				int hx = (this.width - tw) / 2;
				Ui.round(hx - 4, ny, tw + 8, 16, 0xA0080B10);
				for (String[] k : keys) {
					int kw = Ui.width(k[0]) + 6;
					Ui.round(hx, ny + 2, kw, 12, 0x60000000);
					Ui.text(k[0], hx + 3, ny + 4, Ui.alpha(Ui.TEXT, 0xD0));
					hx += kw + 3;
					hx += Ui.shadow(k[1], hx, ny + 4, Ui.alpha(Ui.MUTED, 0xE0)) + 9;
				}
			}
		}

		if (hover != null && dragging == null && hover != selected) {
			tooltip(hover.name() + (hover.isBlockedByServer() ? " (blocked by this server)" : "") + ": click to pick, drag to move, scroll to resize");
		}
	}

	/** A floating glass panel (toolbar, inspector). */
	private static void panel(int x, int y, int w, int h) {
		Ui.round(x - 1, y + 1, w + 2, h + 2, 0x50000000);
		PlebTheme.gradientRound(x, y, w, h, 0xF2141B23, 0xF20B1016);
		Ui.outline(x, y, w, h, Ui.BORDER);
		Ui.rect(x + 2, y, w - 4, 1, Ui.alpha(Ui.accent(), 0x90));
	}

	/** Topmost element under the mouse (not under the toolbar, drawer or inspector). */
	private Mod elementAt(int mx, int my) {
		if (overDrawer(mx, my) || overBar(mx, my) || overInspector(mx, my)) {
			return null;
		}
		Mod hit = null;
		for (Mod m : hudMods()) {
			int[] r = rectOf(m);
			if (r != null && mx >= r[0] - 3 && mx < r[0] + r[2] + 3 && my >= r[1] - 3 && my < r[1] + r[3] + 3) {
				hit = m;
			}
		}
		// the selected element wins where it overlaps others (so its corners can be grabbed)
		int[] s = rectOf(selected);
		if (s != null && mx >= s[0] - 3 && mx < s[0] + s[2] + 3 && my >= s[1] - 3 && my < s[1] + s[3] + 3) {
			return selected;
		}
		return hit;
	}

	private void drag(int mx, int my) {
		int[] r = rectOf(dragging);
		if (r == null) {
			dragging = null;
			return;
		}
		if (resizing) {
			Mod.Setting st = dragging.setting("scale");
			float wantW = cornerLeft ? anchorX - mx : mx - anchorX;
			float want = wantW / Math.max(1f, resizeBase);
			int best = 0;
			for (int i = 0; i < Mod.SCALES.length; i++) {
				if (Math.abs(Mod.SCALES[i] - want) < Math.abs(Mod.SCALES[best] - want)) {
					best = i;
				}
			}
			if (best != st.get()) {
				st.set(best);
			}
			int[] nr = rectOf(dragging);
			if (nr != null) {
				// the opposite corner stays where it was
				moveTo(dragging, cornerLeft ? anchorX - nr[2] : anchorX, cornerTop ? anchorY - nr[3] : anchorY, nr[2], nr[3]);
			}
			return;
		}
		if (!moved) {
			if (Math.abs(mx - pressX) < 2 && Math.abs(my - pressY) < 2) {
				return;
			}
			moved = true;
		}
		int x = mx - grabDX, y = my - grabDY;
		if (free()) {
			moveTo(dragging, x, y, r[2], r[3]);
			return;
		}
		if (grid()) {
			x = Math.round(x / (float) GRID) * GRID;
			y = Math.round(y / (float) GRID) * GRID;
		}
		// snap: screen edges and center, then other elements' edges
		int cx = this.width / 2, cy = this.height / 2;
		if (Math.abs(x + r[2] / 2 - cx) <= SNAP) {
			x = cx - r[2] / 2;
			guideX = cx;
		} else if (Math.abs(x) <= SNAP) {
			x = 0;
		} else if (Math.abs(x + r[2] - this.width) <= SNAP) {
			x = this.width - r[2];
		}
		if (Math.abs(y + r[3] / 2 - cy) <= SNAP) {
			y = cy - r[3] / 2;
			guideY = cy;
		} else if (Math.abs(y) <= SNAP) {
			y = 0;
		} else if (Math.abs(y + r[3] - this.height) <= SNAP) {
			y = this.height - r[3];
		}
		for (Mod o : hudMods()) {
			int[] or = o == dragging ? null : rectOf(o);
			if (or == null) {
				continue;
			}
			if (guideX < 0) {
				if (Math.abs(x - or[0]) <= SNAP) {
					x = or[0]; // left edges line up
					guideX = x;
				} else if (Math.abs(x + r[2] - (or[0] + or[2])) <= SNAP) {
					x = or[0] + or[2] - r[2]; // right edges line up
					guideX = or[0] + or[2] - 1;
				}
			}
			if (guideY < 0) {
				if (Math.abs(y - (or[1] + or[3] + 1)) <= SNAP) {
					y = or[1] + or[3] + 1; // just below it
					guideY = y;
				} else if (Math.abs(y + r[3] + 1 - or[1]) <= SNAP) {
					y = or[1] - r[3] - 1; // just above it
					guideY = or[1];
				} else if (Math.abs(y - or[1]) <= SNAP) {
					y = or[1]; // tops line up
					guideY = y;
				}
			}
		}
		moveTo(dragging, x, y, r[2], r[3]);
	}

	// ==================== input ====================

	@Override
	protected void clicked(int mx, int my, int button) {
		if (overDrawer(mx, my) || overBar(mx, my) || overInspector(mx, my)) {
			return;
		}
		Mod m = elementAt(mx, my);
		if (m == null) {
			if (selected != null) {
				selected = null;
				rebuild();
			}
			return;
		}
		if (selected != m) {
			selected = m;
			rebuild();
		}
		if (button != 0 || m.isBlockedByServer()) {
			return;
		}
		int[] r = rectOf(m);
		dragging = m;
		dragBefore = capture(m);
		dragFromX = m.fx();
		dragFromY = m.fy();
		resizing = false;
		if (m.setting("scale") != null) {
			// a corner handle: within 4 pixels of a corner
			boolean nearL = Math.abs(mx - r[0]) <= 4, nearR = Math.abs(mx - (r[0] + r[2])) <= 4;
			boolean nearT = Math.abs(my - r[1]) <= 4, nearB = Math.abs(my - (r[1] + r[3])) <= 4;
			if ((nearL || nearR) && (nearT || nearB)) {
				resizing = true;
				cornerLeft = nearL && !nearR;
				cornerTop = nearT && !nearB;
				anchorX = cornerLeft ? r[0] + r[2] : r[0];
				anchorY = cornerTop ? r[1] + r[3] : r[1];
				resizeBase = r[2] / m.hudScale();
			}
		}
		grabDX = mx - r[0];
		grabDY = my - r[1];
		pressX = mx;
		pressY = my;
		moved = false;
	}

	@Override
	protected void mouseReleased(int mx, int my, int button) {
		if (dragging != null) {
			Mod m = dragging;
			dragging = null;
			boolean move = !resizing;
			resizing = false;
			if (move && !moved) {
				dragBefore = null; // only a click: nothing changed
			} else if (!(move && free())) {
				resolveOverlap(m); // a free drop stays where it was put, on top of another element or not
			}
			remember(dragBefore);
			dragBefore = null;
			PlebClient.saveSettings();
			rebuild(); // the toolbar may need to move out of the way
		}
		super.mouseReleased(mx, my, button);
	}

	@Override
	protected void scrolled(int mx, int my, int dir) {
		if (overDrawer(mx, my)) {
			listScroll.wheel(dir);
			return;
		}
		if (overInspector(mx, my) || overBar(mx, my)) {
			return;
		}
		Mod m = elementAt(mx, my);
		if (m == null || m.setting("scale") == null || m.isBlockedByServer()) {
			return;
		}
		if (selected != m) {
			selected = m;
			rebuild();
		}
		resize(m, dir);
	}

	@Override
	protected void keyTyped(char c, int key) {
		if (key == 1 && selected != null) { // Esc: deselect first, close the second time
			selected = null;
			rebuild();
			return;
		}
		super.keyTyped(c, key);
	}

	@Override
	protected void key(char c, int key) {
		if (GuiScreen.isCtrlKeyDown() && key == 44) { // Ctrl+Z
			undo();
			return;
		}
		if (key == 34) { // G
			ClientPrefs p = ClientPrefs.get();
			p.hudGrid = !p.hudGrid;
			PlebClient.saveSettings();
			notice(p.hudGrid ? "Grid on" : "Grid off");
			return;
		}
		if (key == 18) { // E
			drawerOpen = !drawerOpen;
			rebuild();
			return;
		}
		if (key == 15) { // Tab: the next element on screen (Shift+Tab: the one before)
			List<Mod> on = new ArrayList<>();
			for (Mod m : hudMods()) {
				if (rectOf(m) != null) {
					on.add(m);
				}
			}
			if (!on.isEmpty()) {
				int i = on.indexOf(selected);
				int d = GuiScreen.isShiftKeyDown() ? -1 : 1;
				selected = on.get(i < 0 ? (d > 0 ? 0 : on.size() - 1) : (i + d + on.size()) % on.size());
				rebuild();
			}
			return;
		}
		if (selected == null) {
			return;
		}
		int step = GuiScreen.isShiftKeyDown() ? 10 : 1;
		int dx = key == 203 ? -step : key == 205 ? step : 0; // left / right
		int dy = key == 200 ? -step : key == 208 ? step : 0; // up / down
		if (dx != 0 || dy != 0) {
			int[] r = rectOf(selected);
			if (r != null && !selected.isBlockedByServer()) {
				long now = System.currentTimeMillis();
				// a run of nudges is one undo step
				List<State> before = lastNudged == selected && now - lastNudgeAt < 1500 ? null : capture(selected);
				moveTo(selected, r[0] + dx, r[1] + dy, r[2], r[3]);
				if (before != null) {
					remember(before);
				}
				lastNudged = selected;
				lastNudgeAt = now;
				PlebClient.saveSettings();
			}
		} else if (key == 211 && !selected.isBlockedByServer()) { // Delete hides it
			Mod m = selected;
			change(m, () -> m.setEnabled(false));
			selected = null;
			notice(m.name() + " is hidden. Bring it back from Elements (Ctrl+Z to undo)");
			rebuild();
		} else if (key == 13 || key == 78) { // = / numpad +
			resize(selected, 1);
		} else if (key == 12 || key == 74) { // - / numpad -
			resize(selected, -1);
		}
	}

	@Override
	protected void back() {
		dragging = null;
		super.back();
	}
}
