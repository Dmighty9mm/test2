"use strict";
// Client Studio 2.0: what the tools share. The lists here match PlebClient's settings (Mod.java,
// Mods.java, MoreMods.java, ExtraMods.java, ClientPrefs.java) index for index, so a code made
// here means the same thing in game.
window.Studio = (() => {
  // ---------- PlebClient's option lists ----------
  const HUD_SCALES = ["50%", "75%", "100%", "125%", "150%", "200%"];
  const HUD_SCALE_F = [0.5, 0.75, 1, 1.25, 1.5, 2];
  const HUD_COLORS = [["White", "#ffffff"], ["Cyan", "#4fe3f0"], ["Green", "#6ee78a"], ["Gold", "#f5c542"], ["Red", "#ff6b6b"],
    ["Pink", "#ff8ad8"], ["Gray", "#b8c4cc"], ["Accent", null], ["Chroma", null]];
  // [name, rgba]; "Normal" (2) keeps the element's own box
  const HUD_BACKGROUNDS = [["None", "rgba(0,0,0,0)"], ["Light", "rgba(0,0,0,.25)"], ["Normal", null], ["Dark", "rgba(0,0,0,.63)"]];
  const HUD_BRACKETS = ["None", "[ ]", "( )", "< >", "| |"];
  const HUD_TEXT_STYLES = ["Normal", "Bold", "Italic", "Bold italic"];
  const ACCENTS = [["PlebClient Cyan", "#3fd8e6"], ["Blue", "#4c9bff"], ["Mint", "#4fe39a"], ["Violet", "#b085ff"], ["Amber", "#f5b942"],
    ["Rose", "#ff6fae"], ["Crimson", "#ff5a5a"], ["Orange", "#ff9a3c"], ["Lime", "#a6e34f"], ["Teal", "#2ec4b6"], ["Pink", "#ff7ac6"], ["Snow", "#e8eef2"]];

  /**
   * Every HUD element PlebClient can place. x/y are the default top-left as a fraction of the screen
   * (center: x is the box's middle). colorable: has the Text color option. labels: [option key, what it is, default].
   */
  const HUD = [
    { id: "fps", name: "FPS", on: true, x: 0.005, y: 0.10, colorable: true, labels: [["label", "After the number", " FPS"]] },
    { id: "cps", name: "CPS", on: true, x: 0.005, y: 0.14, colorable: true, labels: [["label", "After the number", " CPS"]] },
    { id: "coordinates", name: "Coordinates", on: true, x: 0.005, y: 0.18, colorable: true,
      labels: [["label_x", "X label", "X: "], ["label_y", "Y label", "Y: "], ["label_z", "Z label", "Z: "], ["label_facing", "Facing label", "Facing: "]],
      extra: [["compact", "Layout", ["Stacked", "One line"], 0]] },
    { id: "keystrokes", name: "Keystrokes", on: true, x: 0.005, y: 0.37, colorable: false },
    { id: "compass", name: "Compass", on: true, x: 0.5, y: 0.09, center: true, colorable: false, plebnite: true },
    { id: "stopwatch", name: "Playtime Counter", on: true, x: 0.5, y: 0.18, center: true, colorable: true, labels: [["label", "Before the time", ""]] },
    { id: "squad-hud", name: "Squad", on: true, x: 0.99, y: 0.40, colorable: false, plebnite: true },
    { id: "ping", name: "Ping", on: false, x: 0.90, y: 0.05, colorable: true, labels: [["label", "Before the number", "Ping: "], ["unit", "After the number", " ms"]] },
    { id: "clock", name: "Clock", on: false, x: 0.90, y: 0.01, colorable: true, labels: [["label", "Before the time", ""]],
      extra: [["format", "Format", ["24-hour", "12-hour"], 0]] },
    { id: "armorstatus", name: "Armor", on: false, x: 0.005, y: 0.68, colorable: false },
    { id: "potion-effects", name: "Potion effects", on: false, x: 0.80, y: 0.30, colorable: true },
    { id: "toggle-sneak", name: "Toggle Sprint", on: false, x: 0.005, y: 0.95, colorable: true, text: ["text", "On-screen label", "[Sprinting (Toggled)]"] },
    { id: "storm", name: "Storm Tracker", on: false, x: 0.5, y: 0.25, center: true, colorable: false, plebnite: true, labels: [["label", "Before the distance", "Storm "]] },
    { id: "supplies", name: "Supplies", on: false, x: 0.99, y: 0.60, colorable: false, plebnite: true },
    { id: "speed", name: "Speed", on: false, x: 0.005, y: 0.30, colorable: true, labels: [["label", "Before the number", "Speed: "]] },
    { id: "day-counter", name: "Day Counter", on: false, x: 0.005, y: 0.34, colorable: true, labels: [["label", "Before the day", "Day "]] },
    { id: "biome", name: "Biome", on: false, x: 0.005, y: 0.38, colorable: true, labels: [["label", "Before the biome", "Biome: "]] },
    { id: "server-address", name: "Server Address", on: false, x: 0.005, y: 0.42, colorable: true, labels: [["label", "Before the address", ""]] },
    { id: "arrow-counter", name: "Arrow Counter", on: false, x: 0.005, y: 0.46, colorable: true, labels: [["label", "Before the count", "Arrows: "]] },
    { id: "light-level", name: "Light Level", on: false, x: 0.005, y: 0.50, colorable: true, labels: [["label", "Before the level", "Light: "]] },
    { id: "session-timer", name: "Session Timer", on: false, x: 0.005, y: 0.54, colorable: true, labels: [["label", "Before the time", "Session: "]] },
    { id: "saturation", name: "Saturation", on: false, x: 0.005, y: 0.58, colorable: true, labels: [["label", "Before the number", "Saturation: "]] },
    { id: "reach-display", name: "Reach Display", on: false, x: 0.005, y: 0.62, colorable: true, labels: [["label", "Before the number", "Reach: "], ["unit", "After the number", " blocks"]] },
  ];
  const HUD_BY_ID = Object.fromEntries(HUD.map((e) => [e.id, e]));

  // ---------- Minecraft font widths (advance in GUI pixels, the shadow not counted) ----------
  const NARROW = { "!": 2, "'": 2, ",": 2, ".": 2, ":": 2, ";": 2, "i": 2, "|": 2, "l": 3, "`": 3, "I": 4, "[": 4, "]": 4, "t": 4, " ": 4,
    "(": 5, ")": 5, "*": 5, "<": 5, ">": 5, "f": 5, "k": 5, "{": 5, "}": 5, "\"": 5, "@": 7, "~": 7 };
  function mcWidth(s, bold) {
    let w = 0;
    for (const ch of s) w += (NARROW[ch] || 6) + (bold ? 1 : 0);
    return w;
  }

  // ---------- small helpers ----------
  const $ = (id) => document.getElementById(id);
  function h(tag, attrs, ...kids) {
    const el = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs || {})) {
      if (v == null || v === false) continue;
      if (k.startsWith("on")) el.addEventListener(k.slice(2), v);
      else if (k === "class") el.className = v;
      else if (k === "text") el.textContent = v;
      else el.setAttribute(k, v === true ? "" : v);
    }
    for (const k of kids.flat()) {
      if (k == null || k === false) continue;
      el.append(k instanceof Node ? k : document.createTextNode(String(k)));
    }
    return el;
  }
  const ICONS = {
    home: "M3 11l9-8 9 8M5 10v10h5v-6h4v6h5V10",
    look: "M12 3a9 9 0 100 18c1 0 1.5-.7 1.5-1.5 0-.4-.2-.8-.4-1.1-.3-.3-.4-.7-.4-1.1 0-.8.7-1.5 1.5-1.5H16a5 5 0 005-5c0-4.4-4-7.8-9-7.8zM7.5 12h.01M9.5 8h.01M14.5 8h.01M17 11.5h.01",
    hud: "M3 5h18v14H3zM6 8h4M6 11h3M15 15h3M12 12h.01",
    hat: "M4 17h16M7 17V9a5 5 0 0110 0v8M9 6h6",
    wings: "M12 8v10M12 9C9 5 4 4 2 5c1 4 3 8 10 9M12 9c3-4 8-5 10-4-1 4-3 8-10 9",
    cloak: "M8 3h8l3 18H5L8 3zM10 3v4M14 3v4",
    lock: "M6 11h12v10H6zM8 11V7a4 4 0 018 0v4",
    unlock: "M6 11h12v10H6zM8 11V7a4 4 0 017.5-2",
    eye: "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM12 15a3 3 0 100-6 3 3 0 000 6z",
    eyeoff: "M3 3l18 18M10.6 5.1A10 10 0 0112 5c6.5 0 10 7 10 7a17 17 0 01-3 3.9M6.6 6.6C3.8 8.4 2 12 2 12s3.5 7 10 7c1.6 0 3-.4 4.3-1M9.9 9.9a3 3 0 004.2 4.2",
    undo: "M9 14L4 9l5-5M4 9h11a5 5 0 010 10h-3",
    redo: "M15 14l5-5-5-5M20 9H9a5 5 0 000 10h3",
    grid: "M4 4h16v16H4zM4 9.3h16M4 14.6h16M9.3 4v16M14.6 4v16",
    magnet: "M6 3v8a6 6 0 0012 0V3M6 7h4M14 7h4M10 3v8a2 2 0 004 0V3",
    copy: "M9 9h11v11H9zM5 15H4V4h11v1",
    download: "M12 4v12M7 11l5 5 5-5M4 20h16",
    upload: "M12 16V4M7 9l5-5 5 5M4 16v4h16v-4",
    trash: "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13",
    plus: "M12 5v14M5 12h14",
    reset: "M4 12a8 8 0 108-8 8.5 8.5 0 00-6 2.5L4 8M4 3v5h5",
    alignL: "M4 3v18M8 7h12v4H8zM8 14h7v4H8z",
    alignCX: "M12 3v18M6 7h12v4H6zM8.5 14h7v4h-7z",
    alignR: "M20 3v18M4 7h12v4H4zM9 14h7v4H9z",
    alignT: "M3 4h18M7 8h4v12H7zM14 8h4v7h-4z",
    alignCY: "M3 12h18M7 6h4v12H7zM14 8.5h4v7h-4z",
    alignB: "M3 20h18M7 4h4v12H7zM14 9h4v7h-4z",
    distH: "M4 3v18M20 3v18M9 8h6v8H9z",
    distV: "M3 4h18M3 20h18M8 9h8v6H8z",
    sparkle: "M12 3l2 6 6 2-6 2-2 6-2-6-6-2 6-2 2-6zM19 3v4M17 5h4",
    arrow: "M5 12h14M13 6l6 6-6 6",
    save: "M5 3h11l3 3v15H5zM8 3v5h7V3M8 21v-7h8v7",
    shield: "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6l8-3z",
    paste: "M9 4h6v3H9zM7 5H5v16h14V5h-2",
    layers: "M12 3l9 5-9 5-9-5 9-5zM3 13l9 5 9-5",
  };
  function icon(name) {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("fill", "none");
    svg.setAttribute("stroke", "currentColor");
    svg.setAttribute("stroke-width", "1.8");
    svg.setAttribute("stroke-linecap", "round");
    svg.setAttribute("stroke-linejoin", "round");
    svg.setAttribute("aria-hidden", "true");
    const p = document.createElementNS("http://www.w3.org/2000/svg", "path");
    p.setAttribute("d", ICONS[name] || ICONS.sparkle);
    svg.append(p);
    return svg;
  }

  // browser storage can be missing (private windows, blocked site data): the studio still works without it
  const store = {
    get(k, def) { try { const v = localStorage.getItem("plebstudio." + k); return v == null ? def : JSON.parse(v); } catch (e) { return def; } },
    set(k, v) { try { localStorage.setItem("plebstudio." + k, JSON.stringify(v)); return true; } catch (e) { return false; } },
  };

  let toastTimer = 0;
  function toast(text, good = true) {
    let t = document.querySelector(".toast");
    if (!t) { t = h("div", { class: "toast", role: "status" }); document.body.append(t); }
    t.className = "toast " + (good ? "good" : "bad");
    t.textContent = text;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => t.remove(), 3200);
  }

  async function copyText(text, area) {
    try { await navigator.clipboard.writeText(text); return true; } catch (e) {
      if (area) { area.focus(); area.select(); }
      try { return document.execCommand("copy"); } catch (e2) { return false; }
    }
  }
  function downloadText(name, text) {
    const a = h("a", { href: URL.createObjectURL(new Blob([text], { type: "text/plain" })), download: name });
    document.body.append(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
  }

  /** A PlebClient "Export all" code as an object, or null when the text isn't one. */
  function parseCode(text) {
    try {
      const o = JSON.parse(String(text || "").trim());
      return o && typeof o === "object" && "plebclient-settings" in o ? o : null;
    } catch (e) { return null; }
  }

  /** Merges import codes the way PlebClient reads them: per mod, then per option. */
  function mergeCodes(parts) {
    const out = { "plebclient-settings": 1, mods: {}, prefs: {} };
    for (const p of parts) {
      if (!p) continue;
      for (const [id, m] of Object.entries(p.mods || {})) {
        const cur = out.mods[id] || (out.mods[id] = {});
        for (const [k, v] of Object.entries(m)) {
          if (k === "opts") cur.opts = Object.assign(cur.opts || {}, v);
          else cur[k] = v;
        }
      }
      Object.assign(out.prefs, p.prefs || {});
    }
    if (!Object.keys(out.prefs).length) delete out.prefs;
    if (!Object.keys(out.mods).length) delete out.mods;
    return out;
  }

  // tools register here so the shell can build one code and load a pasted one into every tool
  const tools = {};
  const listeners = [];
  return {
    HUD, HUD_BY_ID, HUD_SCALES, HUD_SCALE_F, HUD_COLORS, HUD_BACKGROUNDS, HUD_BRACKETS, HUD_TEXT_STYLES, ACCENTS,
    mcWidth, $, h, icon, store, toast, copyText, downloadText, parseCode, mergeCodes,
    register(name, tool) { tools[name] = tool; },
    tools,
    /** Tells the others something changed (the Look's accent shows in the HUD preview). */
    changed(what) { for (const f of listeners) f(what); },
    on(f) { listeners.push(f); },
  };
})();
