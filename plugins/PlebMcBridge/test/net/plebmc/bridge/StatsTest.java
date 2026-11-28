package net.plebmc.bridge;

import java.util.LinkedHashMap;
import java.util.Map;

/** java -cp build/classes:build/stubs:build/test net.plebmc.bridge.StatsTest */
public final class StatsTest {
	static int fails;

	static void eq(Object want, Object got, String what) {
		if (want == null ? got != null : !want.equals(got)) {
			fails++;
			System.out.println("FAIL " + what + ": want " + want + " got " + got);
		}
	}

	public static void main(String[] a) {
		eq(1234.0, Stats.number("1,234"), "commas");
		eq(7.0, Stats.number("§a7"), "colors");
		eq(12.5, Stats.number("12.5"), "decimal");
		eq(9910.0, Stats.number("0D-2H-45M-10S"), "brx time");
		eq(3720.0, Stats.number("1h 2m"), "short time");
		eq(null, Stats.number(""), "empty");
		eq(null, Stats.number("none"), "no number");
		eq(5.0, Stats.value(null, "100 / 20"), "divide");
		eq(null, Stats.value(null, "%not_here%"), "no papi");
		Map<String, Map<String, Double>> many = new LinkedHashMap<>();
		for (int i = 0; i < 300; i++) {
			Map<String, Double> one = new LinkedHashMap<>();
			one.put("kills", (double) i);
			one.put("normal_wins", 2.0);
			many.put("Player_" + i, one);
		}
		java.util.List<String> parts = Stats.parts("plebnite", new LinkedHashMap<>(), many, 5000);
		eq(true, parts.size() > 3, "split into messages");
		int names = 0;
		for (String part : parts) {
			eq(true, part.length() < 8000 && part.startsWith("{\"game\":\"plebnite\""), "each part is a whole message");
			names += part.split("\"name\"").length - 1;
		}
		eq(300, names, "nobody lost in the split");
		eq(null, Stats.answer(200, "application/json", "https://x"), "saved");
		eq(true, Stats.answer(401, "application/json", "https://x").contains("PANEL_STATS_KEY"), "bad key");
		eq(true, Stats.answer(200, "text/html", "https://x").contains("no PlebMc panel"), "a website that isn't the panel");
		eq(true, Stats.answer(301, "null", "https://x").contains("panel-url"), "redirect");
		Map<String, Map<String, Double>> pl = new LinkedHashMap<>();
		Map<String, Double> s = new LinkedHashMap<>();
		s.put("kills", 10.0);
		s.put("kdr", 1.25);
		pl.put("Bob", s);
		Map<String, String> labels = new LinkedHashMap<>();
		labels.put("kills", "Kills \"all\"");
		eq("{\"game\":\"plebnite\",\"labels\":{\"kills\":\"Kills \\\"all\\\"\"},\"players\":[{\"name\":\"Bob\",\"stats\":{\"kills\":10,\"kdr\":1.25}}]}",
				Stats.json("plebnite", labels, pl), "json");
		System.out.println(fails == 0 ? "stats tests passed" : fails + " failed");
		System.exit(fails == 0 ? 0 : 1);
	}
}
