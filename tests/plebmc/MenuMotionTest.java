import net.plebmc.client.hud.Transitions;
import net.plebmc.client.mods.ClientPrefs;

/** Menu transitions, the list cascade timing and the smooth scrolling option. */
public final class MenuMotionTest {

	private static int passed, failed;

	private static void check(String name, boolean ok) {
		if (ok) {
			passed++;
		} else {
			failed++;
			System.out.println("FAIL " + name);
		}
	}

	private static boolean near(float a, float b) {
		return Math.abs(a - b) < 0.001f;
	}

	public static void main(String[] args) {
		ClientPrefs d = new ClientPrefs();
		check("slide up by default", d.menuTransition == Transitions.SLIDE_UP);
		check("smooth scrolling on by default", d.smoothScroll);
		check("one name per style", ClientPrefs.TRANSITIONS.length == Transitions.NONE + 1);

		ClientPrefs p = new ClientPrefs();
		p.menuTransition = Transitions.ZOOM;
		p.smoothScroll = false;
		ClientPrefs q = new ClientPrefs();
		q.load(new MemStore(ClientPrefs.STORE_KEY, p.serialize()));
		check("transition round trip", q.menuTransition == Transitions.ZOOM);
		check("smooth scroll round trip", !q.smoothScroll);
		q.reset();
		check("reset restores transition", q.menuTransition == Transitions.SLIDE_UP && q.smoothScroll);
		ClientPrefs bad = new ClientPrefs();
		bad.load(new MemStore(ClientPrefs.STORE_KEY, "{\"menuTransition\":42,\"smoothScroll\":\"x\"}"));
		check("out of range transition clamps", bad.menuTransition >= 0 && bad.menuTransition < ClientPrefs.TRANSITIONS.length);
		check("junk smooth scroll keeps default", bad.smoothScroll);

		// the global prefs decide the style; animations off means no transition and no smooth scrolling
		ClientPrefs g = ClientPrefs.get();
		g.animations = true;
		g.menuTransition = Transitions.FADE;
		g.smoothScroll = true;
		check("style follows the pref", Transitions.style() == Transitions.FADE);
		check("smooth when on", Transitions.smoothScroll());
		g.animations = false;
		check("animations off: no transition", Transitions.style() == Transitions.NONE);
		check("animations off: no smooth scrolling", !Transitions.smoothScroll());
		g.animations = true;
		g.menuTransition = 99;
		check("bad style clamps to none", Transitions.style() == Transitions.NONE);
		g.reset();

		check("ease starts at 0", near(Transitions.out(0f), 0f));
		check("ease ends at 1", near(Transitions.out(1f), 1f));
		check("ease clamps", near(Transitions.out(-3f), 0f) && near(Transitions.out(7f), 1f));
		check("ease is ahead of linear (eases out)", Transitions.out(0.3f) > 0.3f);

		for (int s = 0; s <= Transitions.NONE; s++) {
			Transitions.Frame done = Transitions.enter(s, 1f, false);
			check("style " + s + " ends in place", near(done.dx, 0f) && near(done.dy, 0f) && near(done.scale, 1f) && near(done.alpha, 1f));
			Transitions.Frame start = Transitions.exit(s, 0f);
			check("style " + s + " exit starts in place", near(start.dx, 0f) && near(start.dy, 0f) && near(start.scale, 1f) && near(start.alpha, 1f));
			check("style " + s + " exit ends invisible", near(Transitions.exit(s, 1f).alpha, 0f));
		}
		check("slide comes in from the right", Transitions.enter(Transitions.SLIDE, 0f, false).dx > 0);
		check("slide comes back from the left", Transitions.enter(Transitions.SLIDE, 0f, true).dx < 0);
		check("slide leaves to the right", Transitions.exit(Transitions.SLIDE, 1f).dx > 0);
		check("slide up starts lower", Transitions.enter(Transitions.SLIDE_UP, 0f, false).dy > 0);
		check("zoom starts smaller", Transitions.enter(Transitions.ZOOM, 0f, false).scale < 1f);
		check("fade starts invisible", near(Transitions.enter(Transitions.FADE, 0f, false).alpha, 0f));
		check("none never hides the screen mid-exit", near(Transitions.exit(Transitions.NONE, 0.5f).alpha, 1f));
		float peak = 0f;
		for (int i = 0; i <= 100; i++) {
			peak = Math.max(peak, Transitions.enter(Transitions.ZOOM, i / 100f, false).scale);
		}
		check("zoom overshoots a little, not a lot", peak > 1f && peak < 1.03f);

		System.out.println("MenuMotionTest: " + passed + " passed, " + failed + " failed");
		if (failed > 0) {
			System.exit(1);
		}
	}

	private static final class MemStore implements net.plebmc.client.mods.SettingsStore {
		private final java.util.Map<String, String> m = new java.util.HashMap<>();

		MemStore(String k, String v) {
			m.put(k, v);
		}

		@Override
		public String get(String key) {
			return m.get(key);
		}

		@Override
		public void set(String key, String value) {
			m.put(key, value);
		}
	}
}
