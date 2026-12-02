"use strict";
// Client Studio 2.0, Look: crosshair, menus, title screen and the mods that don't draw on the HUD.
// (Client Studio 1's settings, grown up. Where things go on screen is the HUD Designer's job.)
(() => {
  const S = window.Studio, { h, icon } = S;
  const page = S.$("page-look");

  const XSTYLES = ["Cross", "Thin cross", "Dot", "Circle", "Square", "X", "Arrow"];
  const XCOLORS = [["White", "#ffffff"], ["Cyan", "#4fe3f0"], ["Green", "#6ee78a"], ["Gold", "#f5c542"], ["Red", "#ff6b6b"], ["Pink", "#ff8ad8"], ["Gray", "#b8c4cc"]];
  const XSIZES = ["Small", "Medium", "Large", "Huge"], XLEN = [3, 5, 7, 10];
  const XGAPS = ["None", "Small", "Medium", "Large"], XGAPPX = [0, 1, 2, 4];

  // [pref key, label, options (null = on/off), default, section, hint]
  const PREFS = [
    ["accent", "Accent color", S.ACCENTS.map((a) => a[0]), 0, "menus"],
    ["rainbow", "Rainbow accent", null, false, "menus", "The accent slowly cycles through every color"],
    ["menuBackground", "Menu background", ["Blurred wallpaper", "Wallpaper", "Dark", "Glow", "Retro grid"], 0, "menus"],
    ["windowOpacity", "Window style", ["Solid", "Glass", "Clear"], 0, "menus"],
    ["backdrop", "Game behind menus", ["Dim", "Dark", "Light"], 0, "menus"],
    ["animations", "Animations", null, true, "menus", "Menus slide and fade in"],
    ["sounds", "Click sounds", null, true, "menus"],
    ["shiftOpens", "Right Shift opens", ["Home", "Mods", "Quests", "Shop"], 0, "menus"],
    ["titleBackground", "Background", ["PlebMc wallpaper", "Minecraft panorama"], 0, "title"],
    ["titlePanorama", "Darken it", ["Clear", "Soft", "Dark"], 1, "title"],
    ["titleSidebar", "Sidebar", ["Opens on hover", "Always open", "Icons only"], 0, "title"],
    ["titleParticles", "Particles", ["None", "Snow", "Embers", "Fireflies"], 1, "title"],
    ["titleBuddy", "Mascot in the corner", null, true, "title"],
    ["titleMascot", "Mascot head on the sidebar", null, true, "title"],
    ["titleClock", "Clock", null, false, "title"],
    ["titleSplash", "Splash text", null, false, "title"],
  ];
  const PREF = Object.fromEntries(PREFS.map((p) => [p[0], p]));

  // mods with no HUD box: [id, name, default on]
  const MODS = [["zoom", "Zoom", true], ["freelook", "Freelook", false], ["lighting", "Fullbright", false], ["fps-boost", "FPS Boost", false],
    ["scoreboard", "Scoreboard tweaks", false], ["chat", "Chat tweaks", false], ["hurt-cam", "Less hurt shake", false],
    ["block-outline", "Block outline", false], ["clear-weather", "Clear weather", false], ["overlays", "Clean overlays", false],
    ["particles", "Particles", false], ["view-model", "View model", false], ["item-physics", "Item physics", false],
    ["own-nametag", "Own nametag", false], ["low-health", "Low health warning", true], ["death-coords", "Death coordinates", true],
    ["waypoints", "Waypoints", true], ["squad-ping", "Squad ping", true], ["centered-inventory", "Centered inventory", true],
    ["scrollable-tooltips", "Scrollable tooltips", true], ["esc-close", "Esc closes menus", true],
    ["password-hider", "Password hider", true], ["password-manager", "Password manager", true]];

  const fresh = () => ({
    x: { on: true, style: 0, color: 0, size: 1, gap: 1, dot: false, outline: true, invert: false },
    prefs: Object.fromEntries(PREFS.map((p) => [p[0], p[3]])),
    mods: Object.fromEntries(MODS.map((m) => [m[0], m[2]])),
    chatTs: 1,
    touched: [],
  });
  let st = Object.assign(fresh(), S.store.get("look", {}));
  st.x = Object.assign(fresh().x, st.x); st.prefs = Object.assign(fresh().prefs, st.prefs); st.mods = Object.assign(fresh().mods, st.mods);
  const touched = new Set(st.touched || []);
  const save = () => { st.touched = [...touched]; S.store.set("look", st); };

  // ---------- controls ----------
  const controls = []; // [el, read, write]
  function select(label, items, get, set, key) {
    const s = h("select", {}, items.map((it, i) => h("option", { value: i }, Array.isArray(it) ? it[0] : it)));
    s.addEventListener("input", () => { set(Number(s.value)); touched.add(key); changed(); });
    controls.push(() => { s.value = get(); });
    return h("label", { class: "f" }, label, s);
  }
  function check(label, get, set, key, hint) {
    const c = h("input", { type: "checkbox" });
    c.addEventListener("change", () => { set(c.checked); touched.add(key); changed(); });
    controls.push(() => { c.checked = !!get(); });
    return h("label", { class: "t", title: hint || null }, c, " " + label);
  }
  const prefCtl = (k) => {
    const [, label, opts, , , hint] = PREF[k];
    return opts ? select(label, opts, () => st.prefs[k], (v) => (st.prefs[k] = v), "p:" + k)
      : check(label, () => st.prefs[k], (v) => (st.prefs[k] = v), "p:" + k, hint);
  };
  const xs = (k, v) => { st.x[k] = v; };

  const cv = h("canvas", { width: 960, height: 600, "aria-label": "Preview of your crosshair and menus" });
  const g = cv.getContext("2d");
  const status = h("div", { class: "status", role: "status" });
  const codeBox = h("textarea", { readonly: true, spellcheck: "false", rows: 4, "aria-label": "Look import code" });
  const partInfo = h("p", { class: "hint" });

  page.append(
    h("div", { class: "st-head" },
      h("div", {}, h("h1", {}, "Look"), h("p", { class: "muted" }, "Your crosshair, menus, title screen and the mods that don't draw on the HUD. Only what you change here goes in the code: everything else stays the way you have it in game.")),
      h("div", { class: "row" }, h("button", { onclick: () => { st = fresh(); touched.clear(); sync(); changed(); S.toast("Look reset to PlebClient's defaults."); } }, icon("reset"), "Reset"))),
    h("div", { class: "look-bench" },
      h("div", { class: "look-side" },
        h("section", { class: "step" }, h("h2", {}, h("b", {}, "1"), "Crosshair"),
          check("Use a custom crosshair", () => st.x.on, (v) => xs("on", v), "x"),
          h("div", { class: "grid2" },
            select("Style", XSTYLES, () => st.x.style, (v) => xs("style", v), "x"),
            select("Color", XCOLORS, () => st.x.color, (v) => xs("color", v), "x"),
            select("Size", XSIZES, () => st.x.size, (v) => xs("size", v), "x"),
            select("Gap", XGAPS, () => st.x.gap, (v) => xs("gap", v), "x")),
          h("div", { class: "row" },
            check("Center dot", () => st.x.dot, (v) => xs("dot", v), "x"),
            check("Outline", () => st.x.outline, (v) => xs("outline", v), "x"),
            check("Invert colors", () => st.x.invert, (v) => xs("invert", v), "x"))),
        h("section", { class: "step" }, h("h2", {}, h("b", {}, "2"), "Menus"),
          h("div", { class: "grid2" }, ...["accent", "menuBackground", "windowOpacity", "backdrop", "shiftOpens"].map(prefCtl)),
          h("div", { class: "row" }, ...["rainbow", "animations", "sounds"].map(prefCtl))),
        h("section", { class: "step" }, h("h2", {}, h("b", {}, "3"), "Title screen"),
          h("div", { class: "grid2" }, ...["titleBackground", "titlePanorama", "titleSidebar", "titleParticles"].map(prefCtl)),
          h("div", { class: "row" }, ...["titleBuddy", "titleMascot", "titleClock", "titleSplash"].map(prefCtl))),
        h("section", { class: "step" }, h("h2", {}, h("b", {}, "4"), "Mods"),
          h("p", { class: "hint" }, "Mods that change the game without a box on screen. Turn HUD elements on and off in the HUD Designer."),
          h("div", { class: "mods" }, ...MODS.map(([id, name]) => check(name, () => st.mods[id], (v) => (st.mods[id] = v), "m:" + id))),
          h("div", { class: "grid2" }, select("Chat timestamps", ["Off", "24-hour", "12-hour"], () => st.chatTs, (v) => (st.chatTs = v), "chatTs")))),
      h("div", { class: "look-stage" },
        h("div", { class: "view" }, cv),
        h("section", { class: "step" }, h("h2", {}, "Look code"), partInfo, codeBox,
          h("div", { class: "row" },
            h("button", { class: "primary", onclick: async () => { const ok = await S.copyText(codeBox.value, codeBox); status.textContent = ok ? "Copied. In PlebClient: Right Shift, Settings, Import all." : "Couldn't copy: the code is selected, press Ctrl+C."; status.className = ok ? "status" : "status bad"; } }, icon("copy"), "Copy Look code"),
            h("span", { class: "hint" }, "Or use Export all at the top for your Look and HUD in one code.")),
          status))));

  function sync() { for (const f of controls) f(); }

  // ---------- the code ----------
  function code() {
    const mods = {}, prefs = {};
    if (touched.has("x")) mods.crosshair = { on: st.x.on, opts: { style: st.x.style, color: st.x.color, size: st.x.size, gap: st.x.gap, dot: st.x.dot ? 1 : 0, outline: st.x.outline ? 1 : 0, invert: st.x.invert ? 1 : 0 } };
    for (const [id] of MODS) if (touched.has("m:" + id)) mods[id] = { on: st.mods[id] };
    if (touched.has("chatTs")) (mods.chat = mods.chat || {}).opts = { timestamps: st.chatTs };
    for (const [k] of PREFS) if (touched.has("p:" + k)) prefs[k] = st.prefs[k];
    if (!Object.keys(mods).length && !Object.keys(prefs).length) return null;
    const o = { "plebclient-settings": 1 };
    if (Object.keys(mods).length) o.mods = mods;
    if (Object.keys(prefs).length) o.prefs = prefs;
    return o;
  }

  // ---------- preview: the crosshair in a world, and a PlebClient window ----------
  const accentHex = () => S.ACCENTS[st.prefs.accent][1];
  function scene() {
    const W = cv.width, H = cv.height;
    const gr = g.createLinearGradient(0, 0, 0, H);
    gr.addColorStop(0, "#7fb0ff"); gr.addColorStop(0.55, "#b9d6ff"); gr.addColorStop(0.551, "#5c9a3a"); gr.addColorStop(1, "#3d6b27");
    g.fillStyle = gr; g.fillRect(0, 0, W, H);
    const bx = W / 2 - 80, by = H / 2 - 48;
    g.fillStyle = "#8a8a8a"; g.fillRect(bx, by, 64, 64); g.fillStyle = "#6d4c30"; g.fillRect(bx + 80, by + 16, 64, 64);
    g.fillStyle = "#1a1a1a"; g.fillRect(bx + 28, by + 68, 48, 20);
  }
  function crosshair(cx, cy, P) {
    if (!st.x.on) {
      g.globalCompositeOperation = "difference"; g.fillStyle = "#fff";
      g.fillRect(cx - 4.5 * P, cy - P / 2, 9 * P, P); g.fillRect(cx - P / 2, cy - 4.5 * P, P, 9 * P);
      g.globalCompositeOperation = "source-over"; return;
    }
    const len = XLEN[st.x.size], gap = XGAPPX[st.x.gap], s = st.x.style, r = [];
    if (s === 0 || s === 1) {
      const th = s === 0 ? 2 : 1, o = Math.floor(th / 2), k = th === 2 ? 0 : 1;
      r.push([-gap - len, -o, len, th], [gap + k, -o, len, th], [-o, -gap - len, th, len], [-o, gap + k, th, len]);
    } else if (s === 2) { const d = Math.max(2, Math.floor(len / 2)); r.push([-Math.floor(d / 2), -Math.floor(d / 2), d, d]); }
    else if (s === 3) { const rr = len + gap; for (let a = 0; a < 360; a += 15) r.push([Math.round(Math.cos(a * Math.PI / 180) * rr), Math.round(Math.sin(a * Math.PI / 180) * rr), 1, 1]); }
    else if (s === 4) { const q = Math.floor(len / 2) + gap + 1; r.push([-q, -q, q * 2 + 1, 1], [-q, q, q * 2 + 1, 1], [-q, -q + 1, 1, q * 2 - 1], [q, -q + 1, 1, q * 2 - 1]); }
    else if (s === 5) { for (let i = gap + 1; i <= gap + len; i++) r.push([-i, -i, 1, 1], [i, -i, 1, 1], [-i, i, 1, 1], [i, i, 1, 1]); }
    else { for (let i = 0; i <= len; i++) r.push([-i, gap + i, 1, 1], [i, gap + i, 1, 1]); }
    if (st.x.dot && s !== 2) r.push([0, 0, 1, 1]);
    if (st.x.outline && !st.x.invert) { g.fillStyle = "rgba(0,0,0,.56)"; for (const q of r) g.fillRect(cx + (q[0] - 1) * P, cy + (q[1] - 1) * P, (q[2] + 2) * P, (q[3] + 2) * P); }
    if (st.x.invert) g.globalCompositeOperation = "difference";
    g.fillStyle = st.x.invert ? "#fff" : XCOLORS[st.x.color][1];
    for (const q of r) g.fillRect(cx + q[0] * P, cy + q[1] * P, q[2] * P, q[3] * P);
    g.globalCompositeOperation = "source-over";
  }
  function windowMock() {
    // a small PlebClient window in the corner, so the accent, window style and background show
    const W = cv.width, H = cv.height, acc = accentHex();
    const x = W - 330, y = 24, w = 306, hh = 200;
    const bgs = ["rgba(20,26,38,.95)", "rgba(16,24,36,.72)", "rgba(12,18,28,.42)"];
    g.save();
    g.fillStyle = "rgba(0,0,0,.35)"; g.fillRect(x + 6, y + 8, w, hh);
    g.fillStyle = bgs[st.prefs.windowOpacity]; g.fillRect(x, y, w, hh);
    g.fillStyle = acc; g.fillRect(x, y, w, 4);
    g.font = "600 20px Inter, sans-serif"; g.fillStyle = "#fff"; g.textBaseline = "top";
    g.fillText("PlebClient", x + 16, y + 18);
    g.font = "15px Inter, sans-serif"; g.fillStyle = "#a9b8c8"; g.fillText(["Home", "Mods", "Quests", "Shop"][st.prefs.shiftOpens], x + 16, y + 46);
    const rows = ["Zoom", "Fullbright", "Waypoints"];
    rows.forEach((n, i) => {
      const ry = y + 78 + i * 38;
      g.fillStyle = "rgba(255,255,255,.06)"; g.fillRect(x + 14, ry, w - 28, 30);
      g.fillStyle = "#e8eef5"; g.font = "15px Inter, sans-serif"; g.fillText(n, x + 26, ry + 7);
      const on = st.mods[["zoom", "lighting", "waypoints"][i]];
      g.fillStyle = on ? acc : "rgba(255,255,255,.18)"; g.fillRect(x + w - 70, ry + 8, 40, 14);
      g.fillStyle = "#fff"; g.fillRect(on ? x + w - 46 : x + w - 68, ry + 10, 14, 10);
    });
    g.restore();
  }
  function draw() {
    scene();
    if (st.prefs.backdrop !== 2) { // what menus put over the game (shown faintly, the world stays visible)
      g.fillStyle = st.prefs.backdrop === 1 ? "rgba(0,0,0,.18)" : "rgba(0,0,0,.08)"; g.fillRect(0, 0, cv.width, cv.height);
    }
    crosshair(cv.width / 2, cv.height / 2, 4);
    windowMock();
    const c = code();
    codeBox.value = c ? JSON.stringify(c) : "";
    const n = touched.size;
    partInfo.textContent = c ? n + (n === 1 ? " setting" : " settings") + " changed. Only these go in the code." : "Change something on the left and its code shows here.";
  }
  function changed() { save(); draw(); S.changed("look"); }

  sync();
  draw();
  if (document.fonts) document.fonts.ready.then(draw);

  S.register("look", {
    title: "Look",
    snapshot: () => { save(); return JSON.parse(JSON.stringify(st)); },
    codeOf(state) {
      const keepSt = st, keepT = [...touched];
      st = Object.assign(fresh(), state); st.x = Object.assign(fresh().x, state.x); st.prefs = Object.assign(fresh().prefs, state.prefs); st.mods = Object.assign(fresh().mods, state.mods);
      touched.clear(); for (const k of state.touched || []) touched.add(k);
      try { return code(); } finally { st = keepSt; touched.clear(); for (const k of keepT) touched.add(k); }
    },
    restore(state) {
      const f = fresh(), o = JSON.parse(JSON.stringify(state || {}));
      st = Object.assign(f, o); st.x = Object.assign(fresh().x, o.x); st.prefs = Object.assign(fresh().prefs, o.prefs); st.mods = Object.assign(fresh().mods, o.mods);
      touched.clear(); for (const k of st.touched || []) touched.add(k);
      sync(); changed();
    },
    code,
    accent: accentHex,
    summary: () => (touched.size ? touched.size + " changed" : null),
    /** Loads the Look part of a pasted Export all code. */
    load(o) {
      let n = 0;
      const m = o.mods || {}, p = o.prefs || {};
      if (m.crosshair) {
        const c = m.crosshair, op = c.opts || {};
        if ("on" in c) st.x.on = !!c.on;
        for (const k of ["style", "color", "size", "gap"]) if (Number.isFinite(op[k])) st.x[k] = op[k];
        for (const k of ["dot", "outline", "invert"]) if (k in op) st.x[k] = !!op[k];
        touched.add("x"); n++;
      }
      for (const [id] of MODS) if (m[id] && "on" in m[id]) { st.mods[id] = !!m[id].on; touched.add("m:" + id); n++; }
      if (m.chat && m.chat.opts && Number.isFinite(m.chat.opts.timestamps)) { st.chatTs = m.chat.opts.timestamps; touched.add("chatTs"); }
      for (const [k, , opts] of PREFS) {
        if (!(k in p)) continue;
        st.prefs[k] = opts ? Math.max(0, Math.min(opts.length - 1, Number(p[k]) || 0)) : !!p[k];
        touched.add("p:" + k); n++;
      }
      sync(); changed();
      return n;
    },
    preview() { return cv; },
  });
})();
