"use strict";
// Client Studio 2.0, HUD Designer: lay out every PlebClient HUD element on a life-size game screen,
// style it, try it on other screen sizes, save layouts and export one code for Settings > Import all.
//
// Positions work like the client (ModRegistry.place): x and y are fractions of the screen in GUI pixels,
// the box is clamped fully on screen, and the compass, storm tracker and playtime counter keep x as the
// middle of the box. A box against the right or bottom edge is saved as 1, so it stays on that edge on
// every screen size.
(() => {
  const S = window.Studio, { h, icon, HUD, HUD_BY_ID } = S;
  const page = S.$("page-hud");

  const SCREENS = [["1920×1080, GUI Auto", 480, 270], ["1920×1080, GUI 3", 640, 360], ["1920×1080, GUI 2", 960, 540],
    ["2560×1440, GUI Auto", 426, 240], ["1366×768, GUI Auto", 455, 256], ["1280×720, GUI Auto", 426, 240],
    ["1680×1050, GUI Auto", 420, 262], ["1024×768, GUI Auto", 341, 256], ["2560×1080 ultrawide", 640, 270]];
  const SCENES = ["Plains, day", "Plains, night", "Nether", "PlebNite match", "Plain gray"];
  const BG_OWN = "rgba(0,0,0,.435)"; // HudBox.BG 0x6F000000
  const BG_LIGHT = "rgba(0,0,0,.31)"; // HudBox.BG_LIGHT 0x50000000

  // ---------- state ----------
  const defEl = (d) => ({ on: d.on, x: d.x, y: d.y, scale: 2, color: 0, bg: 2, locked: false,
    labels: Object.fromEntries((d.labels || []).map((l) => [l[0], l[2]])),
    extra: Object.fromEntries((d.extra || []).map((x) => [x[0], x[3]])),
    text: d.text ? d.text[2] : undefined });
  const defPrefs = () => ({ hudShadow: true, hudBrackets: 0, hudTextStyle: 0, hudSnap: true });
  const defLayout = () => ({ els: Object.fromEntries(HUD.map((d) => [d.id, defEl(d)])), prefs: defPrefs() });
  const defView = () => ({ screen: 0, scene: 0, grid: false, gridSize: 8, snap: true, game: true, tab: "element" });

  function normalize(lay) {
    const base = defLayout();
    for (const d of HUD) {
      const e = Object.assign(base.els[d.id], (lay && lay.els && lay.els[d.id]) || {});
      e.labels = Object.assign(defEl(d).labels, e.labels || {});
      e.extra = Object.assign(defEl(d).extra, e.extra || {});
      base.els[d.id] = e;
    }
    base.prefs = Object.assign(defPrefs(), (lay && lay.prefs) || {});
    return base;
  }
  let L = normalize(S.store.get("hud.current", null));
  const V = Object.assign(defView(), S.store.get("hud.view", {}));
  let layouts = S.store.get("hud.layouts", []);
  let sel = new Set();
  let undoStack = [], redoStack = [];
  const snap = () => JSON.stringify(L);
  let lastSnap = snap();
  function commit() {
    const now = snap();
    if (now === lastSnap) return;
    undoStack.push(lastSnap); if (undoStack.length > 120) undoStack.shift();
    redoStack = []; lastSnap = now;
    persist();
  }
  function persist() { S.store.set("hud.current", L); S.store.set("hud.view", V); S.changed("hud"); updateButtons(); drawCheck(); }
  function undo() { if (!undoStack.length) return; redoStack.push(snap()); L = JSON.parse(undoStack.pop()); lastSnap = snap(); persist(); refresh(); }
  function redo() { if (!redoStack.length) return; undoStack.push(snap()); L = JSON.parse(redoStack.pop()); lastSnap = snap(); persist(); refresh(); }

  // ---------- what each element looks like (GUI pixels, before its Size) ----------
  const accent = () => (S.tools.look ? S.tools.look.accent() : "#3fd8e6");
  const decorate = (s) => {
    const b = L.prefs.hudBrackets;
    return b ? S.HUD_BRACKETS[b][0] + s + S.HUD_BRACKETS[b][2] : s;
  };
  function sampleLines(id, e) {
    const lb = (k) => e.labels[k] ?? "";
    switch (id) {
      case "fps": return ["144" + lb("label")];
      case "cps": return ["9 | 2" + lb("label")];
      case "coordinates": {
        const x = lb("label_x") + "-120.5", y = lb("label_y") + "64.0", z = lb("label_z") + "348.2", f = lb("label_facing") + "North (-Z)";
        return e.extra.compact ? [x + "  " + y + "  " + z + "  " + f] : [x, y, z, f];
      }
      case "ping": return [lb("label") + "42" + lb("unit")];
      case "clock": return [lb("label") + (e.extra.format ? "1:20 PM" : "13:20")];
      case "toggle-sneak": return [e.text || "[Sprinting (Toggled)]"];
      case "stopwatch": return [lb("label") + "12:34"];
      case "storm": return [lb("label") + "84m  1:20"];
      case "speed": return [lb("label") + "4.3 m/s"];
      case "day-counter": return [lb("label") + "12"];
      case "biome": return [lb("label") + "Plains"];
      case "server-address": return [lb("label") + "play.plebmc.top"];
      case "arrow-counter": return [lb("label") + "64"];
      case "light-level": return [lb("label") + "12"];
      case "session-timer": return [lb("label") + "1:02:45"];
      case "saturation": return [lb("label") + "5.6"];
      case "reach-display": return [lb("label") + "3.02" + lb("unit")];
      default: return null;
    }
  }
  const bold = () => L.prefs.hudTextStyle === 1 || L.prefs.hudTextStyle === 3;
  const italic = () => L.prefs.hudTextStyle >= 2;

  /** {w, h, paint(R)}: the element's box and how to draw it, like its HudBox in game. */
  function shape(id) {
    const e = L.els[id], d = HUD_BY_ID[id];
    const bgOf = (own) => S.HUD_BACKGROUNDS[e.bg][1] || own;
    const lines = sampleLines(id, e);
    if (lines && id !== "storm") {
      const ls = lines.map(decorate);
      const w = Math.max(...ls.map((s) => S.mcWidth(s, bold()))) + 4;
      return { w, h: ls.length * 10 + 2, paint(R) { R.rect(0, 0, w, ls.length * 10 + 2, bgOf(BG_OWN)); ls.forEach((s, i) => R.text(s, 2, 2 + i * 10, null, e)); } };
    }
    switch (id) {
      case "storm": {
        const s = decorate(lines[0]), w = S.mcWidth(s, bold()) + 4 + 9;
        return { w, h: 12, paint(R) { R.rect(0, 0, w, 12, bgOf(BG_OWN)); R.rect(2, 2, 7, 7, "#a855f7"); R.text(s, 11, 2, "#e9d5ff", e); } };
      }
      case "keystrokes": {
        const K = 20, G = 2, col = K + G, mw = (col * 3 - G - G) / 2, my = col * 2;
        return { w: col * 3 - G, h: my + 24 + 2 + 8, paint(R) {
          const bg = bgOf(BG_OWN), down = "rgba(255,255,255,.69)";
          const key = (lbl, x, y, w, on) => { R.rect(x, y, w, K, on ? down : bg); R.text(lbl, x + w / 2, y + 6, on ? "#000" : null, e, true); };
          key("W", col, 0, K, true); key("A", 0, col, K); key("S", col, col, K); key("D", col * 2, col, K);
          R.rect(0, my, mw, 24, bg); R.text("LMB", mw / 2, my + 3, null, e, true); R.text("9 CPS", mw / 2, my + 13, null, e, true, 0.5);
          R.rect(mw + G * 2, my, mw, 24, bg); R.text("RMB", mw + G * 2 + mw / 2, my + 3, null, e, true); R.text("2 CPS", mw + G * 2 + mw / 2, my + 13, null, e, true, 0.5);
          R.rect(0, my + 26, col * 3 - G, 8, bg); R.rect(col * 3 / 2 - 10, my + 29, 20, 1, "#fff");
        } };
      }
      case "armorstatus": {
        const rows = [["helmet", "363"], ["chest", "528"], ["legs", "495"], ["boots", "212"]];
        const tw = Math.max(...rows.map((r) => S.mcWidth(r[1]))), w = 2 + 16 + 3 + tw + 2, hh = 2 + rows.length * 17 + 2 - 1;
        return { w, h: hh, paint(R) { R.rect(0, 0, w, hh, bgOf(BG_OWN)); rows.forEach((r, i) => { R.item(2, 2 + i * 17, r[0]); R.text(r[1], 21, 2 + i * 17 + 5, i === 3 ? "#f5c542" : "#6ee78a", null); }); } };
      }
      case "potion-effects": {
        const rows = [["Speed II", "1:30", "#7cafc6"], ["Strength", "0:45", "#932423"], ["Fire Resistance", "2:58", "#e49a3a"]];
        const ls = rows.map((r) => decorate(r[0] + " " + r[1]));
        const w = 2 + 9 + 3 + Math.max(...ls.map((s) => S.mcWidth(s, bold()))) + 2, hh = rows.length * 11 + 3;
        return { w, h: hh, paint(R) { R.rect(0, 0, w, hh, bgOf(BG_OWN)); rows.forEach((r, i) => { R.rect(2, 2 + i * 11, 9, 9, r[2]); R.rect(4, 4 + i * 11, 5, 5, "rgba(255,255,255,.35)"); R.text(ls[i], 14, 3 + i * 11, null, e); }); } };
      }
      case "compass": {
        const W = 181, H = 18;
        return { w: W, h: H, paint(R) {
          R.rect(0, 0, W, H, bgOf(BG_LIGHT));
          const yaw = 180, span = 180; // facing north, 180 degrees across the strip
          for (let a = -90; a <= 90; a += 15) {
            const x = Math.round(W / 2 + a * (W / span)); const deg = ((yaw + a) % 360 + 360) % 360;
            const card = { 0: "S", 90: "W", 180: "N", 270: "E" }[deg], inter = { 45: "SW", 135: "NW", 225: "NE", 315: "SE" }[deg];
            if (card) R.text(card, x, 4, deg === 180 ? "#ff6b6b" : "#fff", null, true);
            else if (inter) R.text(inter, x, 5, "#b8c4cc", null, true, 0.75);
            else R.rect(x, H - 5, 1, 3, "rgba(255,255,255,.56)");
          }
          R.rect(W / 2 - 30 - 2, 0, 5, 4, "#4fe3f0"); R.rect(W / 2 + 52 - 2, 0, 5, 4, "#6ee78a");
          R.rect(W / 2 + 18 - 2, 0, 5, 1, "#ff6b6b"); R.rect(W / 2 + 18 - 2, 4, 5, 1, "#ff6b6b"); R.rect(W / 2 + 18 - 2, 1, 1, 3, "#ff6b6b"); R.rect(W / 2 + 18 + 2, 1, 1, 3, "#ff6b6b");
          R.rect(W / 2, H - 2, 1, 2, "#fff");
        } };
      }
      case "squad-hud": {
        const rows = [["Steve", 1, "12m", "#4fe3f0"], ["Alex", 0.55, "40m", "#6ee78a"], ["Pleb", 0.2, "128m", "#f5c542"]];
        const nameW = Math.max(...rows.map((r) => S.mcWidth(r[0]))), distW = Math.max(...rows.map((r) => S.mcWidth(r[2])));
        const p = 3, barX = p + 8 + nameW + 4, w = barX + 28 + 4 + distW + p, hh = p + rows.length * 11 + p - 1;
        return { w, h: hh, paint(R) {
          R.rect(0, 0, w, hh, bgOf(BG_OWN));
          rows.forEach((r, i) => {
            const y = p + i * 11; R.rect(p, y + 1, 5, 7, r[3]); R.text(r[0], p + 8, y, null, null);
            R.rect(barX, y + 3, 28, 3, "#000"); R.rect(barX, y + 3, Math.max(1, Math.round(28 * r[1])), 3, r[1] > 0.5 ? "#6ee78a" : r[1] > 0.25 ? "#f5c542" : "#ff6b6b");
            R.text(r[2], barX + 32, y, "#b8c4cc", null);
          });
        } };
      }
      case "supplies": {
        const items = [["blocks", "64"], ["arrows", "32"], ["gapple", "4"], ["pearl", "2"]], p = 2, step = 20;
        const w = p + items.length * step - 4 + p, hh = p + 16 + p;
        return { w, h: hh, paint(R) { R.rect(0, 0, w, hh, bgOf(BG_OWN)); items.forEach((it, i) => { R.item(p + i * step, p, it[0]); R.text(it[1], p + i * step + 17 - S.mcWidth(it[1]), p + 9, "#fff", null); }); } };
      }
    }
    return { w: 40, h: 12, paint(R) { R.rect(0, 0, 40, 12, BG_OWN); R.text(d.name, 2, 2, null, e); } };
  }

  // ---------- drawing (in GUI pixels; R maps them onto a canvas) ----------
  function painter(g, z, ox, oy, t) {
    const fontPx = 9;
    const R = {
      g, z,
      rect(x, y, w, hh, c) { if (!c) return; g.fillStyle = c; g.fillRect(ox + x * z, oy + y * z, w * z, hh * z); },
      /** One line of Minecraft text: drawn at its real width, with the HUD's shadow, color, bold and italic. */
      text(s, x, y, own, e, centered, small) {
        const sc = small || 1, b = bold() && e, it = italic() && e;
        const w = S.mcWidth(s, b) * sc;
        let px = centered ? x - w / 2 : x;
        let col = own || "#ffffff";
        const ci = e ? e.color : 0;
        const chroma = e && HUD_BY_ID[e._id]?.colorable && ci === 8;
        if (e && HUD_BY_ID[e._id]?.colorable && ci > 0 && ci < 8) col = S.HUD_COLORS[ci][1];
        if (e && HUD_BY_ID[e._id]?.colorable && ci === 7) col = accent();
        g.save();
        g.font = (it ? "italic " : "") + (b ? "bold " : "") + fontPx * z * sc + 'px "Jersey 25", ui-monospace, monospace';
        g.textBaseline = "top";
        const shadow = L.prefs.hudShadow;
        const drawRun = (str, X, color) => {
          const mw = g.measureText(str).width || 1, want = S.mcWidth(str, b) * sc * z;
          g.save(); g.translate(ox + X * z, oy + (y - 1.2 * sc) * z); g.scale(want / mw, 1);
          if (shadow) { g.fillStyle = shade(color); g.fillText(str, z * sc / (want / mw), z * sc); }
          g.fillStyle = color; g.fillText(str, 0, 0); g.restore();
        };
        if (chroma) {
          for (const ch of s) { const hue = ((px * 3 - t * 0.12) % 360 + 360) % 360; drawRun(ch, px, "hsl(" + hue + ",90%,65%)"); px += S.mcWidth(ch, b) * sc; }
        } else drawRun(s, px, col);
        g.restore();
      },
      item(x, y, kind) { drawItem(R, x, y, kind); },
    };
    return R;
  }
  function shade(c) {
    // Minecraft's text shadow: the same color at a quarter of the brightness
    const m = /^#([0-9a-f]{6})$/i.exec(c);
    if (!m) return "rgba(0,0,0,.75)";
    const n = parseInt(m[1], 16);
    return "rgb(" + ((n >> 16 & 255) >> 2) + "," + ((n >> 8 & 255) >> 2) + "," + ((n & 255) >> 2) + ")";
  }
  // tiny pixel items for the armor and supplies previews
  const ITEMS = {
    helmet: ["....", "  ########  ", " #oooooooo# ", " #o######o# ", " #o#    #o# ", " ##      ## "],
    chest: ["#  ####  #", "##oooooo##", "#oooooooo#", " #oooooo# ", " #oooooo# ", " #oooooo# ", " ######## "],
    legs: ["##########", "#oooooooo#", "#ooo##ooo#", "#oo#  #oo#", "#oo#  #oo#", "#oo#  #oo#", "###    ###"],
    boots: ["##      ##", "#o#    #o#", "#o#    #o#", "#oo#  #oo#", "####  ####"],
    blocks: ["##########", "#oooooooo#", "#o##oo##o#", "#oooooooo#", "#o##oo##o#", "#oooooooo#", "##########"],
    arrows: ["      ###", "       ##", "      # #", "     #   ", "    #    ", "o #      ", " o       ", "o o      "],
    gapple: ["    #    ", "   #     ", " ooo ooo ", "ooooooooo", "ooooooooo", "ooooooooo", " ooooooo ", "  ooooo  "],
    pearl: ["  ####  ", " #oooo# ", "#oo##oo#", "#o#oo#o#", "#oo##oo#", " #oooo# ", "  ####  "],
  };
  const ITEM_COL = { helmet: ["#1c8a87", "#4be3dc"], chest: ["#1c8a87", "#4be3dc"], legs: ["#1c8a87", "#4be3dc"], boots: ["#1c8a87", "#4be3dc"],
    blocks: ["#6b4a2b", "#b98a52"], arrows: ["#8b8b8b", "#ddd"], gapple: ["#7a5c00", "#f5c542"], pearl: ["#0a3d35", "#2e9d8c"] };
  function drawItem(R, x, y, kind) {
    const rows = ITEMS[kind]; if (!rows) return;
    const [dark, light] = ITEM_COL[kind], hh = rows.length, w = Math.max(...rows.map((r) => r.length));
    const ox = x + Math.floor((16 - w) / 2), oy = y + Math.floor((16 - hh) / 2);
    rows.forEach((r, j) => { for (let i = 0; i < r.length; i++) if (r[i] === "#" || r[i] === "o") R.rect(ox + i, oy + j, 1, 1, r[i] === "#" ? dark : light); });
  }

  function drawScene(R, W, H) {
    const g = R.g, z = R.z, s = V.scene;
    const sky = [["#7fb0ff", "#c4dcff"], ["#0b1230", "#1d2a55"], ["#3a0d0d", "#7a2512"], ["#7f9cff", "#c9b8ff"], ["#3b3f45", "#2a2d31"]][s];
    const gr = g.createLinearGradient(0, 0, 0, H * z);
    gr.addColorStop(0, sky[0]); gr.addColorStop(1, sky[1]);
    g.fillStyle = gr; g.fillRect(0, 0, W * z, H * z);
    if (s === 4) return;
    const horizon = Math.round(H * 0.56);
    if (s === 1) for (let i = 0; i < 40; i++) R.rect((i * 97) % W, (i * 53) % (horizon - 10), 1, 1, "rgba(255,255,255,.7)");
    if (s === 0 || s === 3) { R.rect(W * 0.72, H * 0.1, 18, 18, "#fff7c2"); }
    if (s === 1) { R.rect(W * 0.2, H * 0.12, 14, 14, "#e8ecf5"); }
    // hills and ground in 16px blocks
    const top = s === 2 ? ["#6e1f1f", "#4d1414"] : ["#5c9a3a", "#866043"];
    for (let x = 0; x < W; x += 16) {
      const hgt = horizon + Math.round(Math.sin(x * 0.03) * 6 + Math.sin(x * 0.011) * 10);
      R.rect(x, hgt, 16, 4, top[0]); R.rect(x, hgt + 4, 16, H - hgt, top[1]);
      for (let y = hgt + 4; y < H; y += 16) R.rect(x, y, 16, 1, "rgba(0,0,0,.08)");
      R.rect(x, hgt, 1, H - hgt, "rgba(0,0,0,.06)");
    }
    if (s === 3) { // the storm closing in at the edges
      const st = g.createLinearGradient(0, 0, W * z, 0);
      st.addColorStop(0, "rgba(140,60,255,.45)"); st.addColorStop(0.18, "rgba(140,60,255,0)"); st.addColorStop(0.82, "rgba(140,60,255,0)"); st.addColorStop(1, "rgba(140,60,255,.45)");
      g.fillStyle = st; g.fillRect(0, 0, W * z, H * z);
    }
    if (s === 2) for (let i = 0; i < 10; i++) R.rect((i * 71) % W, H * 0.2 + (i * 37) % 60, 2, 2, "rgba(255,140,40,.6)");
  }
  function drawGame(R, W, H) {
    // the vanilla HUD, so you can keep clear of the hotbar, hearts and crosshair
    const cx = Math.floor(W / 2);
    R.rect(cx - 91, H - 22, 182, 22, "rgba(0,0,0,.45)");
    for (let i = 0; i < 9; i++) { R.rect(cx - 90 + i * 20, H - 21, 20, 20, "rgba(255,255,255,.08)"); R.rect(cx - 89 + i * 20, H - 20, 18, 18, "rgba(40,40,40,.55)"); }
    R.rect(cx - 92, H - 23, 24, 24, "rgba(255,255,255,.75)"); R.rect(cx - 90, H - 21, 20, 20, "rgba(40,40,40,.8)");
    R.item(cx - 88, H - 19, "blocks"); R.item(cx - 68, H - 19, "gapple"); R.item(cx - 48, H - 19, "pearl");
    R.rect(cx - 91, H - 29, 182, 5, "#1b1b1b"); R.rect(cx - 91, H - 29, 120, 5, "#7ed321");
    for (let i = 0; i < 10; i++) { R.rect(cx - 91 + i * 8, H - 39, 7, 7, "#3a0a0a"); R.rect(cx - 90 + i * 8, H - 38, 5, 5, i < 8 ? "#e8312c" : "#5a1a1a"); }
    for (let i = 0; i < 10; i++) { R.rect(cx + 84 - i * 8, H - 39, 7, 7, "#3a250a"); R.rect(cx + 85 - i * 8, H - 38, 5, 5, i < 9 ? "#b5732c" : "#4a2e10"); }
    for (let i = 0; i < 10; i++) { R.rect(cx - 91 + i * 8, H - 49, 7, 7, "#2a2a2a"); R.rect(cx - 90 + i * 8, H - 48, 5, 5, "#c6c6c6"); }
    const cy = Math.floor(H / 2);
    R.rect(cx - 4, cy, 9, 1, "rgba(255,255,255,.85)"); R.rect(cx, cy - 4, 1, 9, "rgba(255,255,255,.85)");
  }

  /** Where an element's box sits on a W x H screen, clamped like ModRegistry.place. */
  function place(id, W, H) {
    const e = L.els[id], d = HUD_BY_ID[id], sh = shape(id), sc = S.HUD_SCALE_F[e.scale];
    const w = Math.round(sh.w * sc), hh = Math.round(sh.h * sc);
    let x = Math.round(e.x * W) - (d.center ? Math.floor(w / 2) : 0), y = Math.round(e.y * H);
    x = Math.max(0, Math.min(x, W - w)); y = Math.max(0, Math.min(y, H - hh));
    return { id, x, y, w, h: hh, sc, sh };
  }
  /** Saves a box's top-left back as fractions; a box on the right or bottom edge is pinned there. */
  function setPos(id, x, y, W, H, w, hh) {
    const e = L.els[id], d = HUD_BY_ID[id];
    e.x = x + w >= W ? 1 : x <= 0 ? 0 : +((x + (d.center ? Math.floor(w / 2) : 0)) / W).toFixed(4);
    if (d.center && Math.abs(x + w / 2 - W / 2) <= 0.5) e.x = 0.5;
    e.y = y + hh >= H ? 1 : y <= 0 ? 0 : +(y / H).toFixed(4);
  }
  const order = () => HUD.map((d) => d.id).filter((id) => L.els[id].on);

  function renderTo(g, W, H, z, t, opts = {}) {
    const R = painter(g, z, 0, 0, t);
    drawScene(R, W, H);
    if (opts.game !== false && V.game) drawGame(R, W, H);
    const boxes = [];
    for (const id of order()) {
      const b = place(id, W, H); boxes.push(b);
      const e = L.els[id]; e._id = id;
      const P = painter(g, z * b.sc, b.x * z, b.y * z, t);
      b.sh.paint(P);
    }
    return boxes;
  }

  // ---------- page ----------
  const cv = h("canvas", { class: "hud-canvas", tabindex: "0", "aria-label": "HUD layout. Drag elements to move them; arrow keys nudge the selected ones." });
  const g = cv.getContext("2d");
  const stage = h("div", { class: "hud-stage" }, cv);
  const tip = h("div", { class: "hud-tip", hidden: true });
  stage.append(tip);
  const readout = h("div", { class: "hud-readout", role: "status" });
  const checkBox = h("details", { class: "hud-check" });
  const layersList = h("div", { class: "hud-layers-list" });
  const layerSearch = h("input", { type: "search", placeholder: "Find an element", "aria-label": "Find an element" });
  const inspector = h("div", { class: "hud-insp" });
  const tabBtns = {};
  const tabs = h("div", { class: "seg", role: "tablist" }, ...[["element", "Element"], ["style", "Style"], ["layouts", "Layouts"]].map(([k, n]) =>
    (tabBtns[k] = h("button", { role: "tab", onclick: () => { V.tab = k; persist(); drawInspector(); } }, n))));
  const btnUndo = h("button", { class: "icon-btn", title: "Undo (Ctrl+Z)", "aria-label": "Undo", onclick: undo }, icon("undo"));
  const btnRedo = h("button", { class: "icon-btn", title: "Redo (Ctrl+Shift+Z)", "aria-label": "Redo", onclick: redo }, icon("redo"));
  const toggle = (key, ic, title) => {
    const b = h("button", { class: "icon-btn", title, "aria-label": title, "aria-pressed": String(!!V[key]), onclick: () => { V[key] = !V[key]; b.setAttribute("aria-pressed", String(V[key])); persist(); draw(); } }, icon(ic));
    return b;
  };
  const selScreen = h("select", { "aria-label": "Screen size", title: "Try your layout on another screen" }, SCREENS.map((s, i) => h("option", { value: i }, s[0] + "  (" + s[1] + "×" + s[2] + ")")));
  const selScene = h("select", { "aria-label": "Background" }, SCENES.map((s, i) => h("option", { value: i }, s)));
  const selGrid = h("select", { "aria-label": "Grid size", title: "Grid size in GUI pixels" }, [4, 8, 16].map((n) => h("option", { value: n }, n + " px")));
  selScreen.value = V.screen; selScene.value = V.scene; selGrid.value = V.gridSize;
  selScreen.onchange = () => { V.screen = +selScreen.value; persist(); fit(); };
  selScene.onchange = () => { V.scene = +selScene.value; persist(); draw(); };
  selGrid.onchange = () => { V.gridSize = +selGrid.value; persist(); draw(); };

  page.append(
    h("div", { class: "st-head" },
      h("div", {}, h("h1", {}, "HUD Designer"), h("p", { class: "muted" }, "Drag your HUD into place on a real-size game screen. Snap to edges and other elements, line things up, style them, then try the layout on other screens before you take it in game.")),
      h("div", { class: "row" },
        h("button", { onclick: () => openPaste() }, icon("paste"), "Load my settings"),
        h("button", { class: "primary", onclick: exportHud }, icon("copy"), "Copy HUD code"))),
    h("div", { class: "hud-bar" },
      h("div", { class: "row tight" }, btnUndo, btnRedo),
      h("div", { class: "row tight" }, toggle("snap", "magnet", "Snap to edges and elements (hold Alt to place freely)"), toggle("grid", "grid", "Show the grid and snap to it"), selGrid),
      h("div", { class: "row tight" }, toggle("game", "layers", "Show the hotbar, hearts and crosshair")),
      h("span", { class: "spacer" }),
      h("div", { class: "row tight" }, selScene, selScreen)),
    h("div", { class: "hud-bench" },
      h("aside", { class: "hud-layers" }, h("div", { class: "hud-panel-h" }, h("b", {}, "Elements"), h("span", { class: "muted", id: "hudCount" })), layerSearch, layersList),
      h("div", { class: "hud-center" }, stage, readout, checkBox,
        h("p", { class: "keys" }, h("kbd", {}, "Drag"), " move · ", h("kbd", {}, "Shift"), "-click to pick several · drag empty space to box-select · ",
          h("kbd", {}, "←↑→↓"), " nudge (", h("kbd", {}, "Shift"), " 10) · ", h("kbd", {}, "Alt"), " no snapping · ", h("kbd", {}, "Del"), " turn off · ",
          h("kbd", {}, "Ctrl"), "+", h("kbd", {}, "Z"), " undo · ", h("kbd", {}, "Ctrl"), "+", h("kbd", {}, "A"), " select all")),
      h("aside", { class: "hud-side" }, tabs, inspector)));

  // ---------- canvas sizing ----------
  let Z = 2, dpr = 1, boxes = [], guides = [], marquee = null, hover = null;
  const scr = () => SCREENS[V.screen] || SCREENS[0];
  function fit() {
    const [, W, H] = scr();
    const avail = stage.clientWidth || 800;
    dpr = Math.max(1, Math.min(3, window.devicePixelRatio || 1));
    Z = avail / W;
    cv.style.width = avail + "px"; cv.style.height = Math.round(H * Z) + "px";
    cv.width = Math.round(avail * dpr); cv.height = Math.round(H * Z * dpr);
    draw();
  }
  new ResizeObserver(() => fit()).observe(stage);

  function anyChroma() { return order().some((id) => L.els[id].color === 8 && HUD_BY_ID[id].colorable); }
  let raf = 0;
  function draw() {
    cancelAnimationFrame(raf);
    const [, W, H] = scr(), z = Z * dpr, t = performance.now();
    g.setTransform(1, 0, 0, 1, 0, 0);
    g.imageSmoothingEnabled = false;
    boxes = renderTo(g, W, H, z, t);
    // grid
    if (V.grid) {
      g.fillStyle = "rgba(255,255,255,.16)";
      for (let x = V.gridSize; x < W; x += V.gridSize) g.fillRect(Math.round(x * z), 0, 1, H * z);
      for (let y = V.gridSize; y < H; y += V.gridSize) g.fillRect(0, Math.round(y * z), W * z, 1);
    }
    // center lines while dragging, then snap guides
    g.lineWidth = Math.max(1, dpr);
    for (const gd of guides) {
      g.strokeStyle = gd.kind === "screen" ? "rgba(255,80,200,.95)" : "rgba(80,220,255,.95)";
      g.setLineDash(gd.kind === "grid" ? [4 * dpr, 4 * dpr] : []);
      g.beginPath();
      if (gd.axis === "x") { g.moveTo(gd.at * z + .5, 0); g.lineTo(gd.at * z + .5, H * z); } else { g.moveTo(0, gd.at * z + .5); g.lineTo(W * z, gd.at * z + .5); }
      g.stroke();
    }
    g.setLineDash([]);
    for (const b of boxes) {
      const on = sel.has(b.id), hv = hover === b.id;
      if (!on && !hv) continue;
      g.strokeStyle = on ? accent() : "rgba(255,255,255,.7)";
      g.lineWidth = (on ? 2 : 1) * dpr;
      g.strokeRect(b.x * z - g.lineWidth / 2, b.y * z - g.lineWidth / 2, b.w * z + g.lineWidth, b.h * z + g.lineWidth);
      if (on && L.els[b.id].locked) { g.fillStyle = accent(); g.fillRect(b.x * z + b.w * z - 6 * dpr, b.y * z - 6 * dpr, 8 * dpr, 8 * dpr); }
    }
    if (marquee) {
      g.fillStyle = "rgba(80,200,255,.12)"; g.strokeStyle = "rgba(80,200,255,.9)"; g.lineWidth = dpr;
      const x = Math.min(marquee.x0, marquee.x1), y = Math.min(marquee.y0, marquee.y1), w = Math.abs(marquee.x1 - marquee.x0), hh = Math.abs(marquee.y1 - marquee.y0);
      g.fillRect(x * z, y * z, w * z, hh * z); g.strokeRect(x * z, y * z, w * z, hh * z);
    }
    if (anyChroma() && !page.hidden) raf = requestAnimationFrame(draw);
  }

  // ---------- pointer: select, drag with snapping, box-select ----------
  const toGui = (ev) => { const r = cv.getBoundingClientRect(); return [(ev.clientX - r.left) / Z, (ev.clientY - r.top) / Z]; };
  const hit = (x, y) => { for (let i = boxes.length - 1; i >= 0; i--) { const b = boxes[i]; if (x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h) return b; } return null; };
  let drag = null;
  cv.addEventListener("pointerdown", (ev) => {
    if (ev.button !== 0) return;
    cv.focus();
    const [x, y] = toGui(ev), b = hit(x, y);
    if (b) {
      if (ev.shiftKey) { sel.has(b.id) ? sel.delete(b.id) : sel.add(b.id); }
      else if (!sel.has(b.id)) sel = new Set([b.id]);
      const movers = [...sel].filter((id) => L.els[id].on && !L.els[id].locked);
      if (sel.has(b.id) && movers.length) {
        const [, W, H] = scr();
        drag = { x0: x, y0: y, start: movers.map((id) => ({ ...place(id, W, H) })), moved: false };
        cv.setPointerCapture(ev.pointerId);
      }
    } else {
      if (!ev.shiftKey) sel = new Set();
      marquee = { x0: x, y0: y, x1: x, y1: y, base: new Set(sel) };
      cv.setPointerCapture(ev.pointerId);
    }
    refreshPanels(); draw();
  });
  cv.addEventListener("pointermove", (ev) => {
    const [x, y] = toGui(ev);
    if (drag) { moveDrag(x - drag.x0, y - drag.y0, ev.altKey); return; }
    if (marquee) {
      marquee.x1 = x; marquee.y1 = y;
      const mx = Math.min(marquee.x0, x), my = Math.min(marquee.y0, y), mw = Math.abs(x - marquee.x0), mh = Math.abs(y - marquee.y0);
      sel = new Set(marquee.base);
      for (const b of boxes) if (b.x < mx + mw && b.x + b.w > mx && b.y < my + mh && b.y + b.h > my) sel.add(b.id);
      draw(); return;
    }
    const b = hit(x, y);
    const nh = b ? b.id : null;
    cv.style.cursor = b ? (L.els[b.id].locked ? "not-allowed" : "move") : "crosshair";
    if (nh !== hover) { hover = nh; draw(); }
    if (b) { tip.hidden = false; tip.textContent = HUD_BY_ID[b.id].name + (L.els[b.id].locked ? " (locked)" : ""); tip.style.left = (b.x * Z) + "px"; tip.style.top = Math.max(0, b.y * Z - 24) + "px"; }
    else tip.hidden = true;
    readout.textContent = "x " + Math.floor(x) + ", y " + Math.floor(y) + " GUI px" + (sel.size ? " · " + selText() : "");
  });
  cv.addEventListener("pointerleave", () => { if (hover) { hover = null; draw(); } tip.hidden = true; });
  const endPointer = () => {
    if (drag) { if (drag.moved) commit(); drag = null; guides = []; refreshPanels(); draw(); }
    if (marquee) { marquee = null; refreshPanels(); draw(); }
  };
  cv.addEventListener("pointerup", endPointer);
  cv.addEventListener("pointercancel", endPointer);

  function moveDrag(dx, dy, free) {
    const [, W, H] = scr();
    const st = drag.start;
    const gx0 = Math.min(...st.map((b) => b.x)), gy0 = Math.min(...st.map((b) => b.y));
    const gx1 = Math.max(...st.map((b) => b.x + b.w)), gy1 = Math.max(...st.map((b) => b.y + b.h));
    const gw = gx1 - gx0, gh = gy1 - gy0;
    let nx = Math.round(gx0 + dx), ny = Math.round(gy0 + dy);
    guides = [];
    if (!free) {
      const th = Math.max(2, 6 / Z);
      const others = boxes.filter((b) => !sel.has(b.id));
      const xs = [[0, "screen"], [W / 2, "screen"], [W, "screen"]], ys = [[0, "screen"], [H / 2, "screen"], [H, "screen"]];
      if (V.snap) for (const b of others) { xs.push([b.x, "el"], [b.x + b.w / 2, "el"], [b.x + b.w, "el"]); ys.push([b.y, "el"], [b.y + b.h / 2, "el"], [b.y + b.h, "el"]); }
      const best = (pos, size, list) => {
        let r = null;
        for (const [at, kind] of list) for (const [off] of [[0], [size / 2], [size]]) {
          const d = Math.abs(pos + off - at);
          if (d <= th && (!r || d < r.d)) r = { d, v: Math.round(at - off), at, kind };
        }
        return r;
      };
      const sx = V.snap ? best(nx, gw, xs) : null, sy = V.snap ? best(ny, gh, ys) : null;
      if (sx) { nx = sx.v; guides.push({ axis: "x", at: sx.at, kind: sx.kind }); }
      else if (V.grid) { nx = Math.round(nx / V.gridSize) * V.gridSize; guides.push({ axis: "x", at: nx, kind: "grid" }); }
      if (sy) { ny = sy.v; guides.push({ axis: "y", at: sy.at, kind: sy.kind }); }
      else if (V.grid) { ny = Math.round(ny / V.gridSize) * V.gridSize; guides.push({ axis: "y", at: ny, kind: "grid" }); }
    }
    nx = Math.max(0, Math.min(nx, W - gw)); ny = Math.max(0, Math.min(ny, H - gh));
    const ddx = nx - gx0, ddy = ny - gy0;
    if (ddx || ddy) drag.moved = true;
    for (const b of st) setPos(b.id, b.x + ddx, b.y + ddy, W, H, b.w, b.h);
    readout.textContent = selText();
    draw();
    if (sel.size === 1) drawInspector(true);
  }
  function selText() {
    const [, W, H] = scr();
    if (sel.size !== 1) return sel.size + " selected";
    const id = [...sel][0], b = place(id, W, H);
    return HUD_BY_ID[id].name + ": x " + b.x + ", y " + b.y + " · " + b.w + "×" + b.h;
  }

  // ---------- keyboard ----------
  cv.addEventListener("keydown", (ev) => {
    const k = ev.key, ctrl = ev.ctrlKey || ev.metaKey;
    if (ctrl && k.toLowerCase() === "z") { ev.preventDefault(); ev.shiftKey ? redo() : undo(); return; }
    if (ctrl && k.toLowerCase() === "y") { ev.preventDefault(); redo(); return; }
    if (ctrl && k.toLowerCase() === "a") { ev.preventDefault(); sel = new Set(order()); refreshPanels(); draw(); return; }
    if (k === "Escape") { sel = new Set(); refreshPanels(); draw(); return; }
    if ((k === "Delete" || k === "Backspace") && sel.size) { ev.preventDefault(); for (const id of sel) L.els[id].on = false; sel = new Set(); commit(); refresh(); return; }
    const dir = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[k];
    if (dir && sel.size) {
      ev.preventDefault();
      const n = ev.shiftKey ? 10 : 1, [, W, H] = scr();
      for (const id of sel) {
        if (L.els[id].locked || !L.els[id].on) continue;
        const b = place(id, W, H);
        setPos(id, Math.max(0, Math.min(W - b.w, b.x + dir[0] * n)), Math.max(0, Math.min(H - b.h, b.y + dir[1] * n)), W, H, b.w, b.h);
      }
      commit(); draw(); drawInspector(true); readout.textContent = selText();
    }
  });

  // ---------- align and distribute ----------
  function align(how) {
    const [, W, H] = scr();
    const bs = [...sel].filter((id) => L.els[id].on && !L.els[id].locked).map((id) => place(id, W, H));
    if (!bs.length) return;
    // one element lines up with the screen, several with each other
    const one = bs.length === 1;
    const x0 = one ? 0 : Math.min(...bs.map((b) => b.x)), x1 = one ? W : Math.max(...bs.map((b) => b.x + b.w));
    const y0 = one ? 0 : Math.min(...bs.map((b) => b.y)), y1 = one ? H : Math.max(...bs.map((b) => b.y + b.h));
    for (const b of bs) {
      let x = b.x, y = b.y;
      if (how === "L") x = x0; if (how === "R") x = x1 - b.w; if (how === "CX") x = Math.round((x0 + x1) / 2 - b.w / 2);
      if (how === "T") y = y0; if (how === "B") y = y1 - b.h; if (how === "CY") y = Math.round((y0 + y1) / 2 - b.h / 2);
      setPos(b.id, x, y, W, H, b.w, b.h);
    }
    commit(); refresh();
  }
  function distribute(axis) {
    const [, W, H] = scr();
    const bs = [...sel].filter((id) => L.els[id].on && !L.els[id].locked).map((id) => place(id, W, H));
    if (bs.length < 3) { S.toast("Pick 3 or more elements to space them out.", false); return; }
    const k = axis === "x" ? "x" : "y", s = axis === "x" ? "w" : "h";
    bs.sort((a, b) => a[k] - b[k]);
    const start = bs[0][k], end = bs[bs.length - 1][k] + bs[bs.length - 1][s];
    const total = bs.reduce((n, b) => n + b[s], 0), gap = (end - start - total) / (bs.length - 1);
    let at = start;
    for (const b of bs) { const v = Math.round(at); setPos(b.id, k === "x" ? v : b.x, k === "y" ? v : b.y, W, H, b.w, b.h); at += b[s] + gap; }
    commit(); refresh();
  }
  /** Stacks the picked elements in a neat column under the topmost one, 2 px apart. */
  function stack() {
    const [, W, H] = scr();
    const bs = [...sel].filter((id) => L.els[id].on && !L.els[id].locked).map((id) => place(id, W, H)).sort((a, b) => a.y - b.y);
    if (bs.length < 2) return;
    const right = bs[0].x + bs[0].w >= W;
    let y = bs[0].y;
    for (const b of bs) { setPos(b.id, right ? W - b.w : bs[0].x, Math.min(y, H - b.h), W, H, b.w, b.h); y += b.h + 2; }
    commit(); refresh();
  }

  // ---------- the elements list ----------
  function drawLayers() {
    const q = layerSearch.value.trim().toLowerCase();
    const rows = [];
    const onN = order().length;
    S.$("hudCount").textContent = onN + " on";
    for (const group of [["On screen", true], ["Off", false]]) {
      const ids = HUD.filter((d) => L.els[d.id].on === group[1] && (!q || d.name.toLowerCase().includes(q))).map((d) => d.id);
      if (!ids.length) continue;
      rows.push(h("div", { class: "hud-group" }, group[0]));
      for (const id of ids) {
        const e = L.els[id], d = HUD_BY_ID[id];
        const row = h("div", { class: "hud-layer" + (sel.has(id) ? " on" : "") + (e.on ? "" : " off") },
          h("button", { class: "icon-btn mini", title: e.on ? "Turn off" : "Turn on", "aria-label": (e.on ? "Turn off " : "Turn on ") + d.name, onclick: (ev) => { ev.stopPropagation(); e.on = !e.on; if (e.on) sel = new Set([id]); else sel.delete(id); commit(); refresh(); } }, icon(e.on ? "eye" : "eyeoff")),
          h("button", { class: "hud-layer-name", onclick: (ev) => { if (!e.on) { e.on = true; commit(); } if (ev.shiftKey) { sel.has(id) ? sel.delete(id) : sel.add(id); } else sel = new Set([id]); V.tab = "element"; refresh(); } },
            d.name, d.plebnite ? h("span", { class: "dot", title: "PlebNite" }) : null),
          h("button", { class: "icon-btn mini", title: e.locked ? "Unlock" : "Lock in place", "aria-label": (e.locked ? "Unlock " : "Lock ") + d.name, "aria-pressed": String(!!e.locked), onclick: (ev) => { ev.stopPropagation(); e.locked = !e.locked; commit(); refresh(); } }, icon(e.locked ? "lock" : "unlock")));
        rows.push(row);
      }
    }
    layersList.replaceChildren(...rows);
  }
  layerSearch.addEventListener("input", drawLayers);

  // ---------- inspector ----------
  function field(label, ctl, hint) { return h("label", { class: "f" }, label, ctl, hint ? h("small", { class: "faint" }, hint) : null); }
  function sel_(items, val, onset) {
    const s = h("select", {}, items.map((it, i) => h("option", { value: i }, Array.isArray(it) ? it[0] : it)));
    s.value = val; s.onchange = () => { onset(+s.value); commit(); draw(); drawLayers(); };
    return s;
  }
  const iconBtn = (ic, title, f) => h("button", { class: "icon-btn", title, "aria-label": title, onclick: f }, icon(ic));
  function alignRow(multi) {
    return h("div", { class: "row tight" },
      iconBtn("alignL", multi ? "Align left edges" : "To the left edge", () => align("L")), iconBtn("alignCX", multi ? "Align centers" : "Center across", () => align("CX")), iconBtn("alignR", multi ? "Align right edges" : "To the right edge", () => align("R")),
      iconBtn("alignT", multi ? "Align tops" : "To the top", () => align("T")), iconBtn("alignCY", multi ? "Align middles" : "Center up and down", () => align("CY")), iconBtn("alignB", multi ? "Align bottoms" : "To the bottom", () => align("B")));
  }

  function drawInspector(positionOnly) {
    for (const [k, b] of Object.entries(tabBtns)) b.setAttribute("aria-selected", String(V.tab === k));
    if (positionOnly && V.tab === "element" && sel.size === 1) {
      const [, W, H] = scr(), id = [...sel][0], b = place(id, W, H);
      const xi = inspector.querySelector("#hx"), yi = inspector.querySelector("#hy"), pin = inspector.querySelector("#hpin");
      if (xi && document.activeElement !== xi) xi.value = b.x;
      if (yi && document.activeElement !== yi) yi.value = b.y;
      if (pin) pin.textContent = pinText(id);
      return;
    }
    if (V.tab === "style") return inspector.replaceChildren(styleTab());
    if (V.tab === "layouts") return inspector.replaceChildren(layoutsTab());
    inspector.replaceChildren(elementTab());
  }
  function pinText(id) {
    const e = L.els[id], d = HUD_BY_ID[id], p = [];
    if (e.x === 1) p.push("stays on the right edge"); else if (e.x === 0) p.push("stays on the left edge"); else if (d.center && e.x === 0.5) p.push("stays centered");
    if (e.y === 1) p.push("stays on the bottom edge"); else if (e.y === 0) p.push("stays on the top edge");
    return p.length ? "On every screen it " + p.join(" and ") + "." : "Saved as " + (e.x * 100).toFixed(1) + "% across, " + (e.y * 100).toFixed(1) + "% down" + (d.center ? " (its middle)" : "") + ".";
  }
  function elementTab() {
    const [, W, H] = scr();
    if (!sel.size) {
      return h("div", { class: "hud-empty" }, h("p", {}, h("b", {}, "Pick an element"), " on the screen or in the list to move and style it."),
        h("p", { class: "muted" }, "Start from a preset in Layouts, or load the layout you have in game with Load my settings."),
        h("div", { class: "row" }, h("button", { onclick: () => { V.tab = "layouts"; drawInspector(); } }, icon("layers"), "Presets and layouts")));
    }
    if (sel.size > 1) {
      const ids = [...sel];
      const same = (k) => (ids.every((id) => L.els[id][k] === L.els[ids[0]][k]) ? L.els[ids[0]][k] : "");
      const setAll = (k) => (v) => { for (const id of ids) L.els[id][k] = v; };
      const anyColor = ids.some((id) => HUD_BY_ID[id].colorable);
      return h("div", { class: "hud-form" },
        h("h3", {}, ids.length + " elements"),
        h("p", { class: "faint small" }, ids.map((id) => HUD_BY_ID[id].name).join(", ")),
        h("div", { class: "hud-sub" }, "Line them up"), alignRow(true),
        h("div", { class: "row tight" }, iconBtn("distH", "Space evenly across", () => distribute("x")), iconBtn("distV", "Space evenly up and down", () => distribute("y")),
          h("button", { class: "small", onclick: stack, title: "A tidy column under the top one" }, "Stack in a column")),
        h("div", { class: "hud-sub" }, "Style all"),
        field("Size", sel_(["(mixed)", ...S.HUD_SCALES], same("scale") === "" ? 0 : same("scale") + 1, (v) => v && setAll("scale")(v - 1))),
        anyColor ? field("Text color", sel_(["(mixed)", ...S.HUD_COLORS], same("color") === "" ? 0 : same("color") + 1, (v) => v && setAll("color")(v - 1))) : null,
        field("Background", sel_(["(mixed)", ...S.HUD_BACKGROUNDS], same("bg") === "" ? 0 : same("bg") + 1, (v) => v && setAll("bg")(v - 1))),
        h("div", { class: "row" },
          h("button", { class: "small", onclick: () => { for (const id of ids) L.els[id].locked = !ids.every((i) => L.els[i].locked); commit(); refresh(); } }, icon("lock"), "Lock / unlock"),
          h("button", { class: "small danger", onclick: () => { for (const id of ids) L.els[id].on = false; sel = new Set(); commit(); refresh(); } }, icon("eyeoff"), "Turn off")));
    }
    const id = [...sel][0], e = L.els[id], d = HUD_BY_ID[id], b = place(id, W, H);
    const num = (key, val, max) => {
      const i = h("input", { type: "number", id: key, value: val, min: 0, max, step: 1 });
      i.onchange = () => { const bb = place(id, W, H); const v = Math.max(0, Math.min(+i.value || 0, key === "hx" ? W - bb.w : H - bb.h)); setPos(id, key === "hx" ? v : bb.x, key === "hy" ? v : bb.y, W, H, bb.w, bb.h); commit(); draw(); drawInspector(true); };
      return i;
    };
    const onBox = h("input", { type: "checkbox" }); onBox.checked = e.on; onBox.onchange = () => { e.on = onBox.checked; commit(); refresh(); };
    const lockBox = h("input", { type: "checkbox" }); lockBox.checked = e.locked; lockBox.onchange = () => { e.locked = lockBox.checked; commit(); refresh(); };
    const textIn = (val, onset, max) => { const i = h("input", { type: "text", value: val ?? "", maxlength: max || 24, spellcheck: "false" }); i.oninput = () => { onset(i.value); draw(); }; i.onchange = () => { commit(); drawLayers(); }; return i; };
    return h("div", { class: "hud-form" },
      h("div", { class: "hud-title" }, h("h3", {}, d.name), d.plebnite ? h("span", { class: "tag" }, "PlebNite") : null),
      h("div", { class: "row" }, h("label", { class: "t" }, onBox, " On"), h("label", { class: "t", title: "Locked elements can't be dragged by accident" }, lockBox, " Locked")),
      h("div", { class: "hud-sub" }, "Position"),
      h("div", { class: "grid2" }, field("X (GUI px)", num("hx", b.x, W - b.w)), field("Y (GUI px)", num("hy", b.y, H - b.h))),
      h("small", { class: "faint", id: "hpin" }, pinText(id)),
      alignRow(false),
      h("div", { class: "hud-sub" }, "Look"),
      h("div", { class: "grid2" },
        field("Size", sel_(S.HUD_SCALES, e.scale, (v) => (e.scale = v))),
        field("Background", sel_(S.HUD_BACKGROUNDS, e.bg, (v) => (e.bg = v)), "Normal keeps its own box"),
        d.colorable ? field("Text color", sel_(S.HUD_COLORS, e.color, (v) => (e.color = v)), "Accent follows your Look") : null,
        ...(d.extra || []).map(([k, label, opts]) => field(label, sel_(opts, e.extra[k], (v) => (e.extra[k] = v))))),
      (d.labels || d.text) ? h("div", { class: "hud-sub" }, "Text") : null,
      d.text ? field(d.text[1], textIn(e.text, (v) => (e.text = v), 40)) : null,
      d.labels ? h("div", { class: "grid2" }, ...d.labels.map(([k, label]) => field(label, textIn(e.labels[k], (v) => (e.labels[k] = v))))) : null,
      h("div", { class: "row" },
        h("button", { class: "small", onclick: () => { const def = defEl(d); e.x = def.x; e.y = def.y; commit(); refresh(); } }, icon("reset"), "Default place"),
        h("button", { class: "small", onclick: () => { const def = defEl(d); Object.assign(e, { scale: def.scale, color: def.color, bg: def.bg, labels: def.labels, extra: def.extra, text: def.text }); commit(); refresh(); } }, icon("reset"), "Default look")));
  }

  function styleTab() {
    const p = L.prefs;
    const chk = (k, label, hint) => { const c = h("input", { type: "checkbox" }); c.checked = !!p[k]; c.onchange = () => { p[k] = c.checked; commit(); draw(); }; return h("label", { class: "t", title: hint || null }, c, " " + label); };
    return h("div", { class: "hud-form" },
      h("h3", {}, "Every HUD element"),
      h("p", { class: "muted small" }, "These go in the code too and change all your HUD text in game."),
      h("div", { class: "grid2" },
        field("Brackets", sel_(S.HUD_BRACKETS, p.hudBrackets, (v) => (p.hudBrackets = v))),
        field("Text style", sel_(S.HUD_TEXT_STYLES, p.hudTextStyle, (v) => (p.hudTextStyle = v)))),
      chk("hudShadow", "Text shadow"),
      chk("hudSnap", "Snapping in the in-game HUD editor", "When you move things in game with the HUD editor"),
      h("div", { class: "hud-sub" }, "Quick style for all elements that are on"),
      h("div", { class: "grid2" },
        field("Size", sel_(["Pick…", ...S.HUD_SCALES], 0, (v) => { if (v) for (const id of order()) L.els[id].scale = v - 1; })),
        field("Text color", sel_(["Pick…", ...S.HUD_COLORS], 0, (v) => { if (v) for (const id of order()) L.els[id].color = v - 1; })),
        field("Background", sel_(["Pick…", ...S.HUD_BACKGROUNDS], 0, (v) => { if (v) for (const id of order()) L.els[id].bg = v - 1; }))));
  }

  // ---------- presets ----------
  const P = (over) => () => {
    const lay = defLayout();
    for (const d of HUD) lay.els[d.id].on = false;
    for (const [id, o] of Object.entries(over.els)) Object.assign(lay.els[id], { on: true }, o);
    Object.assign(lay.prefs, over.prefs || {});
    return lay;
  };
  const PRESETS = [
    ["PlebClient default", "What a new player gets", () => defLayout()],
    ["PvP", "Keystrokes and CPS bottom right, armor and potions on the left, reach under your FPS", P({ els: {
      fps: { x: 0.005, y: 0.01 }, ping: { x: 0.005, y: 0.06 }, "reach-display": { x: 0.005, y: 0.11 }, cps: { x: 1, y: 1 }, keystrokes: { x: 1, y: 0.55 },
      armorstatus: { x: 0.005, y: 1 }, "potion-effects": { x: 0.005, y: 0.3 }, stopwatch: { x: 0.5, y: 0.01 } } })],
    ["PlebNite", "Compass and storm up top, squad on the right, supplies in the corner", P({ els: {
      compass: { x: 0.5, y: 0.01 }, storm: { x: 0.5, y: 0.09 }, stopwatch: { x: 0.5, y: 0.15 }, "squad-hud": { x: 1, y: 0.3 }, supplies: { x: 1, y: 1 },
      fps: { x: 0.005, y: 0.01, scale: 1 }, ping: { x: 0.005, y: 0.045, scale: 1 }, armorstatus: { x: 0.005, y: 1 } } })],
    ["Minimal", "FPS and coordinates on one line, small, no boxes", P({ els: {
      fps: { x: 0.005, y: 0.01, scale: 1, bg: 0 }, coordinates: { x: 0.005, y: 0.045, scale: 1, bg: 0, extra: { compact: 1 } } }, prefs: { hudShadow: true } })],
    ["Streamer", "Everything on the right so your camera fits on the left", P({ els: {
      clock: { x: 1, y: 0.01 }, ping: { x: 1, y: 0.06 }, fps: { x: 1, y: 0.11 }, cps: { x: 1, y: 0.16 }, coordinates: { x: 1, y: 0.21 }, keystrokes: { x: 1, y: 0.62 },
      "session-timer": { x: 1, y: 0.42 } }, prefs: { hudBrackets: 1 } })],
    ["Everything", "Every element in its default place, to see them all", () => { const l = defLayout(); for (const d of HUD) l.els[d.id].on = true; return l; }],
  ];
  function thumb(lay, z = 0.5, scene = 4) {
    const keep = L; L = normalize(lay);
    const c = document.createElement("canvas"), [, W, H] = SCREENS[0];
    c.width = W * z; c.height = H * z;
    const gg = c.getContext("2d"); gg.imageSmoothingEnabled = true;
    const sv = V.scene; V.scene = scene;
    renderTo(gg, W, H, z, 0, { game: true });
    V.scene = sv; L = keep;
    return c;
  }
  function applyLayout(lay, what) {
    L = normalize(JSON.parse(JSON.stringify(lay))); sel = new Set(); commit(); refresh();
    S.toast(what + " loaded. Undo brings your last layout back.");
  }

  function layoutsTab() {
    const name = h("input", { type: "text", placeholder: "Name this layout", maxlength: 40, value: "My layout " + (layouts.length + 1) });
    const mine = layouts.length ? h("div", { class: "hud-cards" }, ...layouts.map((ly, i) => h("div", { class: "hud-card" },
      h("button", { class: "hud-card-pic", title: "Load " + ly.name, onclick: () => applyLayout(ly.layout, ly.name) }, thumb(ly.layout)),
      h("div", { class: "hud-card-b" }, h("b", {}, ly.name), h("small", { class: "faint" }, new Date(ly.updated).toLocaleDateString()),
        h("div", { class: "row tight" },
          h("button", { class: "small", title: "Save the current layout over this one", onclick: () => { ly.layout = JSON.parse(snap()); ly.updated = Date.now(); saveLayouts(); S.toast("Saved over " + ly.name + "."); drawInspector(); } }, "Update"),
          h("button", { class: "icon-btn mini danger", title: "Delete " + ly.name, "aria-label": "Delete " + ly.name, onclick: () => { layouts.splice(i, 1); saveLayouts(); drawInspector(); } }, icon("trash"))))))) :
      h("p", { class: "muted small" }, "Nothing saved yet. Your layouts stay in this browser.");
    return h("div", { class: "hud-form" },
      h("h3", {}, "Presets"),
      h("div", { class: "hud-cards" }, ...PRESETS.map(([n, why, make]) => h("div", { class: "hud-card" },
        h("button", { class: "hud-card-pic", title: "Use " + n, onclick: () => applyLayout(make(), n) }, thumb(make())),
        h("div", { class: "hud-card-b" }, h("b", {}, n), h("small", { class: "faint" }, why))))),
      h("h3", {}, "My layouts"),
      h("div", { class: "row" }, name, h("button", { class: "primary small", onclick: () => {
        const n = name.value.trim() || "My layout";
        layouts.unshift({ name: n, updated: Date.now(), layout: JSON.parse(snap()) }); layouts = layouts.slice(0, 24);
        if (!saveLayouts()) S.toast("This browser won't keep it (private window?). Copy the HUD code instead.", false); else S.toast("Saved " + n + ".");
        drawInspector();
      } }, icon("save"), "Save")),
      mine,
      h("h3", {}, "Share"),
      h("div", { class: "row" },
        h("button", { class: "small", onclick: exportHud }, icon("copy"), "Copy HUD code"),
        h("button", { class: "small", onclick: () => S.downloadText("plebclient-hud.txt", JSON.stringify(code())) }, icon("download"), "Download"),
        h("button", { class: "small", onclick: () => openPaste() }, icon("paste"), "Paste a code")));
  }
  function saveLayouts() { return S.store.set("hud.layouts", layouts); }

  // ---------- code in and out ----------
  function code() {
    const mods = {};
    for (const d of HUD) {
      const e = L.els[d.id], opts = { scale: e.scale, background: e.bg };
      if (d.colorable) opts.color = e.color;
      for (const [k] of d.labels || []) opts[k] = e.labels[k];
      for (const [k] of d.extra || []) opts[k] = e.extra[k];
      if (d.text) opts[d.text[0]] = e.text;
      mods[d.id] = { on: e.on, x: e.x, y: e.y, opts };
    }
    return { "plebclient-settings": 1, mods, prefs: { ...L.prefs } };
  }
  async function exportHud() {
    const ok = await S.copyText(JSON.stringify(code()));
    S.toast(ok ? "HUD code copied. In PlebClient: Right Shift, Settings, Import all." : "Couldn't copy. Use Export all at the top instead.", ok);
  }
  /** Loads the HUD part of a PlebClient code (Export all from the client, or one made here). */
  function load(o) {
    let n = 0;
    for (const d of HUD) {
      const m = o.mods && o.mods[d.id];
      if (!m) continue;
      const e = L.els[d.id], op = m.opts || {};
      if ("on" in m) e.on = !!m.on;
      if (Number.isFinite(m.x)) e.x = Math.max(0, Math.min(1, m.x));
      if (Number.isFinite(m.y)) e.y = Math.max(0, Math.min(1, m.y));
      if (Number.isFinite(op.scale)) e.scale = Math.max(0, Math.min(5, op.scale));
      if (Number.isFinite(op.color)) e.color = Math.max(0, Math.min(8, op.color));
      if (Number.isFinite(op.background)) e.bg = Math.max(0, Math.min(3, op.background));
      for (const [k] of d.labels || []) if (typeof op[k] === "string") e.labels[k] = op[k];
      for (const [k] of d.extra || []) if (Number.isFinite(op[k])) e.extra[k] = op[k];
      if (d.text && typeof op[d.text[0]] === "string") e.text = op[d.text[0]];
      n++;
    }
    const p = o.prefs || {};
    for (const k of ["hudShadow", "hudSnap"]) if (k in p) L.prefs[k] = !!p[k];
    if (Number.isFinite(p.hudBrackets)) L.prefs.hudBrackets = Math.max(0, Math.min(4, p.hudBrackets));
    if (Number.isFinite(p.hudTextStyle)) L.prefs.hudTextStyle = Math.max(0, Math.min(3, p.hudTextStyle));
    if (n) { sel = new Set(); commit(); refresh(); }
    return n;
  }
  function openPaste() { if (window.StudioShell) window.StudioShell.openPaste(); }

  // ---------- layout check: what will look wrong in game, on any screen size ----------
  // boxes that only share their edge pixel (like PlebClient's own FPS and CPS) don't count
  const overlap = (a, b) => a.x < b.x + b.w - 1 && a.x + a.w - 1 > b.x && a.y < b.y + b.h - 1 && a.y + a.h - 1 > b.y;
  function vanillaZones(W, H) {
    const cx = Math.floor(W / 2), cy = Math.floor(H / 2);
    return [["the hotbar and health", { x: cx - 91, y: H - 49, w: 182, h: 49 }], ["the crosshair", { x: cx - 6, y: cy - 6, w: 13, h: 13 }]];
  }
  function problems() {
    const out = [], seen = new Set();
    const add = (key, text, ids, screen) => { if (seen.has(key)) return; seen.add(key); out.push({ text, ids, screen }); };
    SCREENS.forEach(([name, W, H], si) => {
      const bs = order().map((id) => place(id, W, H));
      for (let i = 0; i < bs.length; i++) {
        for (let j = i + 1; j < bs.length; j++) if (overlap(bs[i], bs[j])) {
          const a = HUD_BY_ID[bs[i].id].name, b = HUD_BY_ID[bs[j].id].name;
          add("o:" + bs[i].id + bs[j].id, a + " and " + b + " overlap", [bs[i].id, bs[j].id], si);
        }
        for (const [what, z] of vanillaZones(W, H)) if (overlap(bs[i], z)) add("v:" + bs[i].id + what, HUD_BY_ID[bs[i].id].name + " covers " + what, [bs[i].id], si);
      }
    });
    for (const id of order()) {
      if (L.els[id].scale === 0 && (HUD_BY_ID[id].colorable || sampleLines(id, L.els[id]))) add("s:" + id, HUD_BY_ID[id].name + " is at 50%: hard to read at GUI Auto", [id], null);
      if (L.els[id].bg === 0 && !L.prefs.hudShadow) add("b:" + id, HUD_BY_ID[id].name + " has no box and no text shadow: hard to read on bright ground", [id], null);
    }
    return out;
  }
  function drawCheck() {
    const ps = problems();
    const open = checkBox.open;
    checkBox.className = "hud-check " + (ps.length ? "warn" : "ok");
    checkBox.replaceChildren(
      h("summary", {}, ps.length ? ps.length + (ps.length === 1 ? " thing to look at" : " things to look at") + " (checked on all " + SCREENS.length + " screen sizes)" : "Layout check: nothing overlaps on any screen size"),
      ps.length ? h("ul", {}, ...ps.slice(0, 30).map((p) => h("li", {}, h("button", { class: "linkish", onclick: () => {
        sel = new Set(p.ids); if (p.screen != null && p.screen !== V.screen) { V.screen = p.screen; selScreen.value = p.screen; persist(); fit(); }
        V.tab = "element"; refreshPanels(); draw(); cv.focus();
      } }, p.text), p.screen != null && p.screen !== V.screen ? h("small", { class: "faint" }, " on " + SCREENS[p.screen][0]) : null))) : null);
    checkBox.open = open;
  }

  // ---------- refresh ----------
  function updateButtons() { btnUndo.disabled = !undoStack.length; btnRedo.disabled = !redoStack.length; }
  function refreshPanels() { drawLayers(); drawInspector(); }
  function refresh() { refreshPanels(); draw(); updateButtons(); drawCheck(); }

  S.on((what) => { if (what === "look" || what === "show:hud") { if (what === "show:hud") fit(); else draw(); } });
  S.register("hud", {
    title: "HUD layout",
    code, load,
    summary: () => order().length + " elements on",
    thumb: () => thumb(JSON.parse(snap()), 2, 0),
    smallThumb: (state) => thumb(state),
    snapshot: () => JSON.parse(snap()),
    codeOf(state) { const keep = L; L = normalize(state); try { return code(); } finally { L = keep; } },
    restore(state) { L = normalize(JSON.parse(JSON.stringify(state))); sel = new Set(); commit(); refresh(); },
  });
  updateButtons();
  drawCheck();
  refreshPanels();
  if (document.fonts) document.fonts.ready.then(() => draw());
})();
