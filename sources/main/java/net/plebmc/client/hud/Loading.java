package net.plebmc.client.hud;

/**
 * Loading animations for pages that wait on the server: a spinner, and
 * skeleton rows with a light sweeping across them where the content will be.
 */
public final class Loading {

	private Loading() {
	}

	private static float now() {
		return (System.currentTimeMillis() % 100000L) / 1000f;
	}

	/** A ring of dots spinning around (cx, cy); the bright dot leads and the others trail it. */
	public static void spinner(int cx, int cy, int radius, int color) {
		int dots = 8;
		float head = Transitions.style() == Transitions.NONE ? 0f : now() * 1.4f * dots;
		for (int i = 0; i < dots; i++) {
			double a = Math.PI * 2 * i / dots - Math.PI / 2;
			int x = cx + (int) Math.round(Math.cos(a) * radius);
			int y = cy + (int) Math.round(Math.sin(a) * radius);
			float behind = ((head - i) % dots + dots) % dots; // 0 = the leading dot
			float k = 1f - behind / dots;
			Ui.rect(x - 1, y - 1, 2, 2, Ui.alpha(color, Math.round(0x30 + 0xCF * k * k)));
		}
	}

	/** A placeholder bar with a light sweeping across it, left to right, every 1.2 seconds. */
	public static void skeleton(int x, int y, int w, int h, float phase) {
		Ui.round(x, y, w, h, 0x24FFFFFF);
		if (Transitions.style() == Transitions.NONE || w < 6) {
			return;
		}
		float t = ((now() + phase) % 1.2f) / 1.2f;
		int band = Math.max(12, w / 4);
		int bx = x - band + Math.round((w + band) * t);
		int steps = 6;
		for (int i = 0; i < steps; i++) {
			// brightest in the middle of the band
			float m = 1f - Math.abs((i + 0.5f) / steps * 2f - 1f);
			int sx = bx + band * i / steps;
			int sw = band / steps + 1;
			int x0 = Math.max(x + 1, sx);
			int x1 = Math.min(x + w - 1, sx + sw);
			if (x1 > x0) {
				Ui.rect(x0, y, x1 - x0, h, Ui.alpha(0xFFFFFFFF, Math.round(0x22 * m)));
			}
		}
	}

	/**
	 * A whole loading page for a list area: a spinner with a label at the
	 * top and skeleton rows under it, as many as fit.
	 */
	public static void page(int x, int y, int w, int h, String label) {
		int acc = Ui.accent();
		int cx = x + w / 2;
		spinner(cx, y + 18, 7, acc);
		Ui.centered(label, cx, y + 32, Ui.MUTED);
		int rowY = y + 50;
		int rowH = 22;
		int pad = Math.max(6, w / 14);
		for (int i = 0; rowY + rowH <= y + h - 4 && i < 6; i++) {
			int rx = x + pad;
			int rw = w - pad * 2;
			Ui.round(rx, rowY, rw, rowH, 0x14FFFFFF);
			skeleton(rx + 5, rowY + 5, 12, 12, i * 0.12f);
			skeleton(rx + 22, rowY + 5, Math.max(10, rw * (55 - (i % 3) * 10) / 100), 5, i * 0.12f);
			skeleton(rx + 22, rowY + 13, Math.max(8, rw * (35 + (i % 2) * 12) / 100), 4, i * 0.12f + 0.06f);
			rowY += rowH + 4;
		}
	}
}
