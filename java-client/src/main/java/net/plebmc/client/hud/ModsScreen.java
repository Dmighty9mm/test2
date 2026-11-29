package net.plebmc.client.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.plebmc.client.mods.Mod;

/**
 * The mod menu. A sidebar on the left (the client's name, every category
 * with an on/total count, the HUD editor and Cosmetics), and on the right
 * a search bar with an All / On / Off filter over a grid of mod cards.
 * Under "All" the cards are grouped by category with a header per group.
 * Clicking a card toggles the mod, right-click or the gear opens its
 * settings, and HUD mods have a "move" button that opens the HUD editor
 * with that element picked. A mod the server forbids is shown locked.
 * The category and filter are remembered while the client runs.
 */
public final class ModsScreen extends PlebScreen {

	static final String[] CATEGORIES = { null, Mod.PLEBNITE, Mod.HUD, Mod.GAMEPLAY, Mod.VISUAL, Mod.PERFORMANCE };

	/** Remembered between openings (not saved). */
	private static String category;
	/** 0 = every mod, 1 = only the ones on, 2 = only the ones off. */
	private static int filter;

	private GuiTextField search;
	/** The search text the cards on screen were laid out for. */
	private String shownQuery = "";
	private final Scroll scroll = new Scroll();
	private final List<Card> cards = new ArrayList<>();
	private final List<Section> sections = new ArrayList<>();
	private int wx, wy, ww, wh;
	/** The sidebar's width. */
	private int sw;
	/** The card grid area. */
	private int gx, gy, gw, gh;
	/** The search bar. */
	private int sx, sy, sbw;
	private long builtAt;
	private boolean animateIn = true;
	/** A small window: the sidebar is a rail of icons (names and counts in the tooltips). */
	private boolean compact;

	public ModsScreen(GuiScreen parent) {
		super(parent);
	}

	static String icon(String category) {
		if (Mod.HUD.equals(category)) {
			return "hud";
		}
		if (Mod.GAMEPLAY.equals(category)) {
			return "gameplay";
		}
		if (Mod.PLEBNITE.equals(category)) {
			return "plebnite";
		}
		if (Mod.PERFORMANCE.equals(category)) {
			return "performance";
		}
		if (Mod.VISUAL.equals(category)) {
			return "eye";
		}
		return "all";
	}

	/** Each category's own color, so a card's group can be told at a glance. */
	static int color(String category) {
		if (Mod.PLEBNITE.equals(category)) {
			return Ui.PLEBNITE;
		}
		if (Mod.GAMEPLAY.equals(category)) {
			return Ui.GOOD;
		}
		if (Mod.VISUAL.equals(category)) {
			return 0xFFFF8AD8;
		}
		if (Mod.PERFORMANCE.equals(category)) {
			return Ui.GOLD;
		}
		return Ui.accent();
	}

	private static String title(String category) {
		return category == null ? "All mods" : category;
	}

	private static int[] count(String c) {
		int on = 0, total = 0;
		for (Mod m : PlebClient.mods().all()) {
			if (c == null || c.equals(m.category())) {
				total++;
				if (m.isEnabled() && !m.isBlockedByServer()) {
					on++;
				}
			}
		}
		return new int[] { on, total };
	}

	private boolean matches(Mod m, String q) {
		boolean on = m.isEnabled() && !m.isBlockedByServer();
		if (filter == 1 && !on || filter == 2 && on) {
			return false;
		}
		return q.isEmpty() || m.name().toLowerCase(Locale.ROOT).contains(q)
				|| m.description().toLowerCase(Locale.ROOT).contains(q)
				|| m.category().toLowerCase(Locale.ROOT).contains(q) || m.id().contains(q);
	}

	// ==================== layout ====================

	@Override
	protected void build() {
		builtAt = System.currentTimeMillis();
		ww = Math.min(this.width - 12, 560);
		wh = Math.min(this.height - 12, 330);
		wx = (this.width - ww) / 2;
		wy = (this.height - wh) / 2;
		compact = ww < 420;
		sw = compact ? 30 : ww >= 460 ? 140 : 128;

		// ---- sidebar ----
		int rx = compact ? wx + 5 : wx + 8, rw = compact ? sw - 9 : sw - 16;
		int ry = compact ? wy + 36 : wy + 44;
		int tabH = compact ? (wh >= 200 ? 18 : 16) : wh >= 280 ? 20 : 17;
		for (String c : CATEGORIES) {
			int[] n = count(c);
			String name = c == null ? "All" : c;
			Tab t = tab(compact ? "" : name, icon(c), c == null ? 0 : color(c), rx, ry, rw, tabH, () -> eq(category, c), () -> {
				category = c;
				scroll.reset();
				animateIn = true;
				rebuild();
			});
			if (!compact) {
				t.badge = n[0] + "/" + n[1];
				t.rail = true;
			}
			t.tip = (compact ? name + ": " : "") + n[0] + " of " + n[1] + " on";
			ry += tabH + 2;
		}
		int by = wy + wh - 8 - 20;
		Button cos = button(compact ? "" : "Cosmetics", rx, by, rw, 20,
				() -> this.mc.displayGuiScreen(LoginGateScreen.orSignIn(this, () -> new ShopScreen(this))));
		cos.style(Style.PRIMARY).icon("shop").tip = (compact ? "Cosmetics: w" : "W") + "ear and try on your hats and cloaks";
		Button hud = button(compact ? "" : "HUD editor", rx, by - 23, rw, 20, () -> this.mc.displayGuiScreen(new HudEditorScreen(this)));
		hud.icon("hud").tip = (compact ? "HUD editor: m" : "M") + "ove, resize and recolor what's on your screen";

		// ---- main column ----
		int mx0 = wx + sw + 10;
		int mw = wx + ww - 10 - mx0;
		closeButton(wx + ww - 22, wy + 10);

		// search bar with the filter beside it
		int segW = 30;
		int segs = 3 * segW + 4;
		sx = mx0;
		sy = wy + 40;
		sbw = mw - segs - 6;
		search = field(sx + 17, sy + 5, sbw - 22, 12, 32);
		String[] names = { "All", "On", "Off" };
		String[] tips = { "Every mod", "Only the mods that are on", "Only the mods that are off" };
		for (int i = 0; i < 3; i++) {
			final int f = i;
			Tab t = tab(names[i], null, 0, sx + sbw + 6 + 2 + i * segW, sy + 2, segW, 14, () -> filter == f, () -> {
				filter = f;
				scroll.reset();
				animateIn = true;
				rebuild();
			});
			t.tip = tips[i];
		}

		gx = mx0;
		gw = mw - 6;
		gy = sy + 24;
		gh = wy + wh - 22 - gy;

		// ---- cards ----
		cards.clear();
		sections.clear();
		int cols = gw >= 390 ? 3 : gw >= 230 ? 2 : 1;
		int gap = 6;
		int cw = (gw - (cols - 1) * gap) / cols;
		int ch = 50;
		shownQuery = search.getText();
		String q = search.getText().trim().toLowerCase(Locale.ROOT);
		// a search looks through every category; "All" and search results are grouped by category
		boolean grouped = category == null || !q.isEmpty();
		String[] groups = grouped ? new String[] { Mod.PLEBNITE, Mod.HUD, Mod.GAMEPLAY, Mod.VISUAL, Mod.PERFORMANCE }
				: new String[] { category };
		int y = 0;
		int index = 0;
		for (String g : groups) {
			List<Mod> list = new ArrayList<>();
			for (Mod m : PlebClient.mods().all()) {
				if ((g == null || g.equals(m.category())) && matches(m, q)) {
					list.add(m);
				}
			}
			if (list.isEmpty()) {
				continue;
			}
			if (grouped) {
				sections.add(new Section(g, y));
				y += 16;
			}
			for (int i = 0; i < list.size(); i++) {
				Mod m = list.get(i);
				Card card = new Card(m, index++);
				card.at(gx + (i % cols) * (cw + gap), gy + y + (i / cols) * (ch + gap), cw, ch);
				card.baseY = card.y;
				card.clip = new int[] { gx - 2, gy, gw + 4, gh };
				widgets.add(card);
				cards.add(card);
				int bx = card.x + cw - 18;
				if (!m.settings().isEmpty() || m instanceof net.plebmc.client.mods.Mods.FpsBoost) {
					Button gear = new Button("", () -> open(m));
					gear.icon("settings").style(Style.GHOST).tip("Settings for " + m.name() + " (or right-click the card)");
					gear.at(bx, card.y + ch - 17, 14, 14);
					gear.clip = card.clip;
					card.gear = gear;
					widgets.add(gear);
					bx -= 16;
				}
				if (m.hasHud()) {
					Button move = new Button("", () -> this.mc.displayGuiScreen(new HudEditorScreen(this, m)));
					move.icon("drag").style(Style.GHOST).tip("Move " + m.name() + " on the HUD");
					move.at(bx, card.y + ch - 17, 14, 14);
					move.clip = card.clip;
					move.enabled = m.isEnabled() && !m.isBlockedByServer();
					card.move = move;
					widgets.add(move);
				}
			}
			y += ((list.size() + cols - 1) / cols) * (ch + gap);
		}
		scroll.set(gy, gh, Math.max(0, y - gap));
	}

	private static boolean eq(String a, String b) {
		return a == null ? b == null : a.equals(b);
	}

	private void open(Mod m) {
		this.mc.displayGuiScreen(new ModSettingsScreen(this, m));
	}

	/** A group header in the "All" list. */
	private static final class Section {
		final String category;
		final int baseY;

		Section(String category, int baseY) {
			this.category = category;
			this.baseY = baseY;
		}
	}

	// ==================== the cards ====================

	/** 0..1 for card {@code i} coming in after a rebuild, a little after the one before it. */
	private float cardIn(int i) {
		if (!animateIn || !net.plebmc.client.mods.ClientPrefs.get().animations) {
			return 1f;
		}
		float t = (System.currentTimeMillis() - builtAt - Math.min(i, 14) * 18) / 180f;
		t = Math.max(0f, Math.min(1f, t));
		return 1f - (1f - t) * (1f - t) * (1f - t);
	}

	/**
	 * One mod: a colored icon tile, the name, two lines of description, a
	 * switch on the top right, and the move / settings buttons on the bottom
	 * right. Clicking anywhere else toggles the mod.
	 */
	private final class Card extends W {
		final Mod m;
		final int index;
		int baseY;
		Button gear, move;
		float knob = -1f;
		List<String> lines;

		Card(Mod m, int index) {
			this.m = m;
			this.index = index;
		}

		@Override
		void draw(int mx, int my) {
			float in = cardIn(index);
			float keep = Draw.fade;
			Draw.fade = keep * in;
			try {
				drawCard(Math.round((1f - in) * 5f));
			} finally {
				Draw.fade = keep;
			}
		}

		private void drawCard(int dy) {
			int y = this.y + dy;
			boolean blocked = m.isBlockedByServer();
			boolean on = m.isEnabled() && !blocked;
			int acc = Ui.accent();
			int cc = color(m.category());
			float hv = hover;

			// body
			if (hv > 0.01f) {
				Ui.round(x, y + 2, w, h, Ui.alpha(0xFF000000, Math.round(0x40 * hv)));
			}
			int top = blocked ? 0xF21A1517 : on ? Ui.mix(0xF2172029, cc, 0.07f + 0.04f * hv) : Ui.mix(0xF2141A21, 0xF21B232C, hv);
			int bot = blocked ? 0xF2120E10 : on ? Ui.mix(0xF20F151C, cc, 0.03f) : Ui.mix(0xF20E1318, 0xF2141B22, hv);
			PlebTheme.gradientRound(x, y, w, h, top, bot);
			int border = blocked ? Ui.alpha(Ui.BAD, 0x60)
					: on ? Ui.mix(Ui.alpha(cc, 0x70), cc, hv) : Ui.mix(Ui.BORDER, Ui.alpha(cc, 0x90), hv);
			Ui.outline(x, y, w, h, border);
			// the category color as a stripe on the left edge while on
			if (on) {
				Ui.rect(x, y + 3, 2, h - 6, cc);
			}

			// icon tile
			int ic = blocked ? Ui.FAINT : on ? cc : Ui.mix(Ui.MUTED, cc, hv * 0.6f);
			Ui.round(x + 6, y + 6, 17, 17, Ui.alpha(ic, on ? 0x30 : 0x1C));
			Ui.outline(x + 6, y + 6, 17, 17, Ui.alpha(ic, on ? 0x70 : 0x30));
			Ui.icon(icon(m.category()), x + 10, y + 10, 1, ic);

			// name, and the switch on the right
			int tw = 18, th = 9;
			int tx = x + w - tw - 6, ty = y + 7;
			Ui.text(Ui.fit(m.name(), tx - 4 - (x + 28)), x + 28, y + 6, blocked ? Ui.MUTED : Ui.TEXT);
			String state = blocked ? "Blocked" : on ? "On" : "Off";
			Ui.text(state, x + 28, y + 15, blocked ? Ui.BAD : on ? cc : Ui.FAINT);
			float target = on ? 1f : 0f;
			knob = knob < 0 ? target : ease(knob, target, 18f);
			Ui.round(tx, ty, tw, th, blocked ? 0xFF20262C : Ui.mix(0xFF2A333C, cc, knob));
			Ui.round(tx + 1 + Math.round((tw - 9) * knob), ty + 1, 7, 7, blocked ? 0xFF59636B : 0xFFF4FAFC);
			if (blocked) {
				Ui.icon("lock", tx + 5, ty, 1, Ui.BAD);
			}

			// two lines of description (shorter when buttons sit on the bottom row)
			int buttons = (gear != null ? 16 : 0) + (move != null ? 16 : 0);
			if (lines == null) {
				lines = Ui.wrap(m.description(), w - 12 - buttons);
			}
			int dc = blocked ? Ui.FAINT : Ui.mix(Ui.MUTED, Ui.TEXT, hv * 0.3f);
			if (blocked) {
				Ui.text(Ui.fit("This server turned it off", w - 12 - buttons), x + 6, y + 28, Ui.alpha(Ui.BAD, 0xC0));
			} else if (!lines.isEmpty()) {
				Ui.text(lines.get(0), x + 6, y + 28, dc);
				if (lines.size() > 1) {
					String second = lines.size() > 2 ? lines.get(1) + " " + lines.get(2) : lines.get(1);
					Ui.text(Ui.fit(second, w - 12 - buttons), x + 6, y + 38, dc);
				}
			}
		}

		@Override
		void click(int mx, int my, int button) {
			if (button == 1 && gear != null) {
				open(m);
				return;
			}
			if (button == 0 && !m.isBlockedByServer()) {
				m.setEnabled(!m.isEnabled());
				PlebClient.saveSettings();
				rebuildKeepScroll();
			}
		}
	}

	private void rebuildKeepScroll() {
		float t = scroll.target, o = scroll.offset;
		animateIn = false;
		rebuild();
		scroll.target = t;
		scroll.offset = o;
		scroll.clamp();
	}

	// ==================== input ====================

	@Override
	protected void scrolled(int mx, int my, int dir) {
		scroll.wheel(dir);
	}

	@Override
	protected void typed() {
		String secret = EasterEggs.modSearch(search.getText());
		if (secret != null) {
			search.setText("");
			PlebClient.saveSettings();
			if ("fpslarp".equals(secret)) {
				this.mc.displayGuiScreen(new FpsLarpScreen(this));
				return;
			}
			// fall through so the list shows every mod again
		}
		if (!search.getText().equals(shownQuery)) {
			// only a changed search lays the cards out again (selecting text with Ctrl+A doesn't)
			scroll.reset();
			animateIn = false;
			rebuild();
		}
		search.setFocused(true);
	}

	@Override
	protected void key(char c, int key) {
		if (key == PlebClient.KEY_RSHIFT) {
			back();
			return;
		}
		// start typing anywhere to search; Ctrl+A / Ctrl+V / Ctrl+C / Ctrl+X work without clicking the box first
		if (Character.isLetterOrDigit(c) || GuiScreen.isKeyComboCtrlA(key) || GuiScreen.isKeyComboCtrlV(key)
				|| GuiScreen.isKeyComboCtrlC(key) || GuiScreen.isKeyComboCtrlX(key) || (key == 14 && !search.getText().isEmpty())) {
			search.setFocused(true);
			search.textboxKeyTyped(c, key);
			typed();
		}
	}

	@Override
	protected void clicked(int mx, int my, int button) {
		// a click on the search bar's frame (not only its text) focuses it
		if (mx >= sx && mx < sx + sbw && my >= sy && my < sy + 18) {
			search.setFocused(true);
		}
	}

	// ==================== drawing ====================

	@Override
	protected void drawContent(int mx, int my, float pt) {
		int acc = Ui.accent();
		Ui.window(wx, wy, ww, wh);

		// sidebar: a darker strip with a hairline on its right
		Ui.rect(wx + 1, wy + 1, sw - 1, wh - 2, 0x30000000);
		Ui.rect(wx + sw, wy + 8, 1, wh - 16, Ui.BORDER_SOFT);
		if (compact) {
			Ui.mascot(wx + 6, wy + 8, 18, Draw.fade);
			Ui.rect(wx + 5, wy + 31, sw - 10, 1, Ui.BORDER_SOFT);
		} else {
			Ui.mascot(wx + 9, wy + 9, 20, Draw.fade);
			String word = net.plebmc.client.mods.ClientInfo.NAME.toUpperCase(Locale.ROOT);
			boolean pleb = word.startsWith("PLEB");
			int nx = wx + 34;
			nx += Ui.text(pleb ? "PLEB" : word, nx, wy + 11, Ui.TEXT);
			if (pleb) {
				Ui.text(word.substring(4), nx, wy + 11, acc);
			}
			int[] all = count(null);
			Ui.text(all[0] + " of " + all[1] + " on", wx + 34, wy + 21, Ui.FAINT);
			Ui.rect(wx + 8, wy + 36, sw - 16, 1, Ui.BORDER_SOFT);
		}

		// main header: the category's name, its count and a hint
		int mx0 = wx + sw + 10;
		boolean searching = !search.getText().trim().isEmpty();
		int[] n = count(searching ? null : category);
		int cc = category == null || searching ? acc : color(category);
		Ui.round(mx0, wy + 9, 20, 20, Ui.alpha(cc, 0x2C));
		Ui.icon(searching ? "search" : icon(category), mx0 + 2, wy + 10, 2, cc);
		Ui.big(searching ? "Search" : title(category), mx0 + 26, wy + 9, 1.5f, Ui.TEXT, false);
		String sub = searching ? cards.size() + (cards.size() == 1 ? " mod matches" : " mods match") : n[0] + " of " + n[1] + " on";
		if (filter != 0) {
			sub += filter == 1 ? "  ·  showing on" : "  ·  showing off";
		}
		Ui.text(Ui.fit(sub, ww - sw - 80), mx0 + 26, wy + 23, Ui.MUTED);

		// search box
		boolean focused = search.isFocused();
		Ui.card(sx, sy, sbw, 18, 0xFF0B1015, focused ? acc : Ui.mix(Ui.BORDER, acc, inSearch(mx, my) ? 0.5f : 0f));
		Ui.icon("search", sx + 5, sy + 5, 1, focused ? acc : Ui.FAINT);
		if (search.getText().isEmpty() && !focused) {
			Ui.text(Ui.fit("Search every mod (just start typing)", sbw - 22), sx + 17, sy + 5, Ui.FAINT);
		}
		// the filter's frame
		int fx = sx + sbw + 6;
		Ui.card(fx, sy, 3 * 30 + 4, 18, 0xFF0B1015, Ui.BORDER);

		// cards and section headers follow the scroll
		int off = scroll.y();
		for (Card c : cards) {
			c.y = c.baseY - off;
			if (c.gear != null) {
				c.gear.y = c.y + c.h - 17;
			}
			if (c.move != null) {
				c.move.y = c.y + c.h - 17;
			}
		}
		if (!sections.isEmpty()) {
			Ui.clip(gx - 2, gy, gw + 4, gh, this.width, this.height);
			for (Section s : sections) {
				int y = gy + s.baseY - off;
				if (y + 14 < gy || y > gy + gh) {
					continue;
				}
				int col = color(s.category);
				int[] k = count(s.category);
				Ui.icon(icon(s.category), gx, y + 2, 1, col);
				int tx = gx + 13 + Ui.text(s.category.toUpperCase(Locale.ROOT), gx + 13, y + 3, Ui.mix(col, Ui.TEXT, 0.35f));
				String kk = k[0] + "/" + k[1];
				Ui.text(kk, tx + 6, y + 3, Ui.FAINT);
				int lx = tx + 12 + Ui.width(kk);
				Ui.rect(lx, y + 7, gx + gw - lx, 1, Ui.alpha(col, 0x30));
			}
			Ui.unclip();
		}
		scroll.drawBar(gx + gw + 3);
		// a soft fade where the list runs under the edges
		if (scroll.max() > 0) {
			if (off > 0) {
				Ui.gradient(gx - 2, gy, gw + 4, 6, 0x60000000, 0x00000000);
			}
			if (off < scroll.max()) {
				Ui.gradient(gx - 2, gy + gh - 6, gw + 4, 6, 0x00000000, 0x60000000);
			}
		}
		if (cards.isEmpty()) {
			Ui.icon("search", gx + gw / 2 - 13, gy + 30, 3, Ui.alpha(acc, 0x80));
			String why = !search.getText().isEmpty() ? "No mods match \"" + Ui.fit(search.getText(), 120) + "\""
					: filter == 1 ? "No mods are on here" : "Every mod here is on";
			Ui.centered(why, gx + gw / 2, gy + 62, Ui.MUTED);
		}

		// footer: what the mouse does
		int fy = wy + wh - 16;
		int hx = mx0;
		hx += hint("Click", "on / off", hx, fy) + 10;
		hx += hint("Right-click", "settings", hx, fy) + 10;
		hint("Type", "search", hx, fy);
	}

	private boolean inSearch(int mx, int my) {
		return mx >= sx && mx < sx + sbw && my >= sy && my < sy + 18;
	}

	/** A key cap and what it does; returns the width. */
	private int hint(String key, String what, int x, int y) {
		int kw = Ui.width(key) + 6;
		Ui.round(x, y - 2, kw, 12, 0x1CFFFFFF);
		Ui.rect(x + 1, y + 9, kw - 2, 1, 0x40000000);
		Ui.text(key, x + 3, y, Ui.alpha(Ui.MUTED, 0xD0));
		return kw + 4 + Ui.text(what, x + kw + 4, y, Ui.alpha(Ui.FAINT, 0xE0));
	}
}
