"use strict";
// Client Studio 2.0: one place for everything you make for PlebClient. Look and the HUD Designer are for
// every player; the Cosmetic Maker (hats, wings) and the Cloak Maker are for admins, who publish to the shop.
(() => {
  const S = window.Studio, { h, icon } = S;

  const TOOLS = [
    { id: "home", name: "Overview", icon: "home" },
    { group: "Your client" },
    { id: "look", name: "Look", icon: "look", blurb: "Crosshair, menus, the title screen and the mods that don't draw on screen." },
    { id: "hud", name: "HUD Designer", icon: "hud", badge: "New", blurb: "Drag every HUD element into place on a real-size game screen, with snapping, alignment, styles, presets and saved layouts." },
    { group: "Shop cosmetics", admin: true },
    { id: "hat", name: "Hats", icon: "hat", admin: true, frame: "/static/tools/hat.html", blurb: "Build a hat out of blocks on a Minecraft head and publish it to the shop." },
    { id: "wings", name: "Wings", icon: "wings", admin: true, frame: "/static/tools/hat.html?mode=wings", shares: "hat", blurb: "Build one wing, the other is mirrored, and they flap in game." },
    { id: "cloak", name: "Cloaks", icon: "cloak", admin: true, frame: "/static/tools/cloak.html", blurb: "Turn a GIF, frames or a picture into an animated cloak, or use a generated effect." },
  ];
  const BY_ID = Object.fromEntries(TOOLS.filter((t) => t.id).map((t) => [t.id, t]));
  let me = null;
  const isAdmin = () => !!me && (me.role === "admin" || me.role === "owner");

  // ---------- rail ----------
  const rail = S.$("rail");
  function drawRail(current) {
    rail.replaceChildren(...TOOLS.map((t) => {
      if (t.group) return h("div", { class: "st-group" }, t.group, t.admin ? h("span", { class: "pill admin" }, "Admins") : null);
      const locked = t.admin && !isAdmin();
      return h("a", { href: "#" + t.id, class: "st-link" + (current === t.id ? " on" : ""), "aria-current": current === t.id ? "page" : null },
        icon(t.icon), h("span", {}, t.name), t.badge ? h("span", { class: "pill good" }, t.badge) : null, locked ? h("span", { class: "st-lock", title: "Admins only" }, icon("lock")) : null);
    }));
  }
  const menuBtn = S.$("menu");
  menuBtn.onclick = () => { const open = document.body.classList.toggle("rail-open"); menuBtn.setAttribute("aria-expanded", String(open)); };

  // ---------- pages ----------
  const frames = {};
  function show(id) {
    if (!BY_ID[id]) id = "home";
    document.body.classList.remove("rail-open");
    menuBtn.setAttribute("aria-expanded", "false");
    for (const p of document.querySelectorAll(".st-page")) p.hidden = p.dataset.page !== id;
    drawRail(id);
    const t = BY_ID[id];
    document.title = (id === "home" ? "Client Studio" : t.name + " · Client Studio") + " · PlebMc";
    if (t.frame) showFrame(t);
    if (id === "home") drawHome();
    S.changed("show:" + id);
    S.store.set("last", id);
  }
  window.addEventListener("hashchange", () => show(location.hash.slice(1)));

  /** The makers run as they are, in a frame, and keep their work while you switch tools. */
  function showFrame(t) {
    const pageEl = S.$("page-" + t.id);
    if (!isAdmin()) {
      pageEl.replaceChildren(h("div", { class: "st-locked card" },
        h("div", { class: "st-locked-ic" }, icon(t.icon)),
        h("h2", {}, t.name + " are made by PlebMc admins"),
        h("p", { class: "muted" }, "Admins use the " + t.name.toLowerCase() + " maker to make what goes in the shop. You can buy and wear everything they make in the shop, in game or on the website."),
        h("div", { class: "row" }, me ? null : h("a", { class: "btn primary", href: "/#login?next=" + encodeURIComponent("/static/tools/studio.html#" + t.id) }, "Sign in"),
          h("a", { class: "btn", href: "/#shop" }, "Open the shop"))));
      return;
    }
    const key = t.shares || t.id;
    let f = frames[key];
    if (!f) {
      f = frames[key] = h("iframe", { src: t.frame, title: t.name + " maker", class: "st-iframe" });
      pageEl.replaceChildren(f);
    }
    if (f.parentElement !== pageEl) pageEl.replaceChildren(f);
    if (key === "hat") {
      // Hats and Wings are two modes of the same maker
      const pick = () => { try { const b = f.contentDocument.querySelector('#mode button[data-mode="' + (t.id === "wings" ? "wings" : "hat") + '"]'); if (b && b.getAttribute("aria-pressed") !== "true") b.click(); } catch (e) { /* not loaded yet */ } };
      if (f.contentDocument && f.contentDocument.readyState === "complete") pick(); else f.addEventListener("load", pick, { once: true });
    }
  }

  // ---------- overview ----------
  function drawHome() {
    const home = S.$("page-home");
    const cards = TOOLS.filter((t) => t.blurb).map((t) => h("a", { class: "st-card" + (t.admin && !isAdmin() ? " dim" : ""), href: "#" + t.id },
      h("div", { class: "st-card-ic" }, icon(t.icon)),
      h("div", {}, h("h3", {}, t.name, t.badge ? h("span", { class: "pill good" }, t.badge) : null, t.admin ? h("span", { class: "pill admin" }, "Admins") : null),
        h("p", { class: "muted" }, t.blurb))));
    const hudThumb = S.tools.hud ? S.tools.hud.thumb() : null;
    const recent = h("div", { class: "st-recent" });
    const layouts = S.store.get("hud.layouts", []);
    for (const ly of layouts.slice(0, 4)) recent.append(h("a", { class: "st-mini", href: "#hud", title: "Open the HUD Designer" }, h("b", {}, ly.name), h("small", { class: "faint" }, "HUD layout · " + new Date(ly.updated).toLocaleDateString())));
    if (isAdmin()) {
      fetch("/api/designs/mine", { credentials: "same-origin" }).then((r) => r.json()).then((d) => {
        for (const x of (d.designs || []).slice(0, 6)) {
          const t = x.kind === "wings" ? "wings" : x.kind === "cloak" ? "cloak" : "hat";
          recent.append(h("a", { class: "st-mini", href: "#" + t, onclick: () => openDesign(t, x.id) },
            x.thumb ? h("img", { src: x.thumb, alt: "" }) : null, h("b", {}, x.name), h("small", { class: "faint" }, x.kind + (x.published ? " · in shop" : ""))));
        }
        if (!recent.children.length) recent.append(h("p", { class: "muted" }, "Nothing yet. Save a layout or a design and it shows up here."));
      }).catch(() => {});
    } else if (!recent.children.length) recent.append(h("p", { class: "muted" }, "Nothing yet. Save a layout in the HUD Designer and it shows up here."));
    home.replaceChildren(
      h("div", { class: "st-hero" },
        h("div", {},
          h("span", { class: "pill admin" }, "PlebClient 1.2"),
          h("h1", {}, "Client Studio ", h("span", {}, "2.0")),
          h("p", { class: "muted" }, "Everything you make for PlebClient in one place. Design your HUD and the look of your client and take it in game with one code. Admins also make the hats, wings and cloaks for the shop here."),
          h("div", { class: "row" },
            h("a", { class: "btn primary", href: "#hud" }, icon("hud"), "Open the HUD Designer"),
            h("button", { onclick: openPaste }, icon("paste"), "Start from my settings"))),
        hudThumb ? h("a", { class: "st-hero-pic", href: "#hud", title: "Your current HUD layout" }, hudThumb) : null),
      h("h2", { class: "st-h2" }, "Tools"),
      h("div", { class: "st-cards" }, ...cards),
      h("h2", { class: "st-h2" }, "Profiles"),
      profilesView(),
      h("h2", { class: "st-h2" }, "Recent"),
      recent,
      h("h2", { class: "st-h2" }, "Take it in game"),
      h("ol", { class: "st-steps" },
        h("li", {}, "Press ", h("b", {}, "Export all"), " at the top and copy the code."),
        h("li", {}, "In PlebClient press ", h("kbd", {}, "Right Shift"), ", open ", h("b", {}, "Settings"), " and pick ", h("b", {}, "Import all"), "."),
        h("li", {}, "To start from what you already have in game, use ", h("b", {}, "Export all"), " in PlebClient's Settings and paste it with ", h("b", {}, "Start from my settings"), ".")));
  }
  // ---------- profiles: your Look and HUD layout saved together (PvP, building, streaming...) ----------
  function profilesView() {
    let profiles = S.store.get("profiles", []);
    const box = h("div", { class: "st-profiles" });
    const save = () => S.store.set("profiles", profiles);
    const name = h("input", { type: "text", maxlength: 40, placeholder: "Name, like PvP or Building", "aria-label": "Profile name" });
    const draw = () => {
      box.replaceChildren(
        h("p", { class: "muted" }, "A profile keeps your Look and your HUD layout together, so you can switch between setups in one click and export the one you want."),
        h("div", { class: "row" }, name, h("button", { class: "primary", onclick: () => {
          const n = name.value.trim() || "Profile " + (profiles.length + 1);
          profiles.unshift({ name: n, updated: Date.now(), look: S.tools.look.snapshot(), hud: S.tools.hud.snapshot() });
          profiles = profiles.slice(0, 20);
          if (!save()) S.toast("This browser won't keep it (private window?).", false); else S.toast("Saved " + n + ".");
          name.value = ""; draw();
        } }, icon("save"), "Save current as a profile")),
        profiles.length ? h("div", { class: "st-profile-list" }, ...profiles.map((p, i) => h("div", { class: "st-profile" },
          h("button", { class: "st-profile-pic", title: "Switch to " + p.name, onclick: () => use(p) }, S.tools.hud.smallThumb(p.hud)),
          h("div", { class: "st-profile-b" }, h("b", {}, p.name), h("small", { class: "faint" }, "Saved " + new Date(p.updated).toLocaleDateString()),
            h("div", { class: "row tight" },
              h("button", { class: "small primary", onclick: () => use(p) }, "Use"),
              h("button", { class: "small", title: "Save what you have now over this profile", onclick: () => { p.look = S.tools.look.snapshot(); p.hud = S.tools.hud.snapshot(); p.updated = Date.now(); save(); S.toast("Updated " + p.name + "."); draw(); } }, "Update"),
              h("button", { class: "small", title: "Copy a link to this profile", onclick: async () => {
                const code = S.mergeCodes([S.tools.look.codeOf(p.look), S.tools.hud.codeOf(p.hud)]);
                const ok = await S.copyText(await shareLink(code, "hud"));
                S.toast(ok ? "Link to " + p.name + " copied." : "Couldn't copy the link.", ok);
              } }, icon("copy"), "Link"),
              h("button", { class: "icon-btn mini danger", title: "Delete " + p.name, "aria-label": "Delete " + p.name, onclick: () => { profiles.splice(i, 1); save(); draw(); } }, icon("trash"))))))) : null);
    };
    const use = (p) => { S.tools.look.restore(p.look); S.tools.hud.restore(p.hud); S.toast("Switched to " + p.name + ". Export all to take it in game."); drawHome(); };
    draw();
    return box;
  }

  function openDesign(kind, id) {
    const t = BY_ID[kind];
    const key = t.shares || t.id;
    const src = (kind === "cloak" ? "/static/tools/cloak.html" : "/static/tools/hat.html") + "?design=" + encodeURIComponent(id);
    if (frames[key]) frames[key].src = src; else frames[key] = h("iframe", { src, title: t.name + " maker", class: "st-iframe" });
  }

  // ---------- share links: the code, deflated, in the link itself (nothing is uploaded) ----------
  const b64url = (u8) => { let s = ""; for (let i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000)); return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, ""); };
  const unb64url = (s) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
  async function shareLink(obj, page) {
    const json = JSON.stringify(obj);
    let enc;
    if (window.CompressionStream) {
      const st = new Blob([json]).stream().pipeThrough(new CompressionStream("deflate-raw"));
      enc = "z" + b64url(new Uint8Array(await new Response(st).arrayBuffer()));
    } else enc = "j" + b64url(new TextEncoder().encode(json));
    return location.origin + "/static/tools/studio.html?share=" + enc + "#" + (page || "home");
  }
  async function readShare(enc) {
    const bytes = unb64url(enc.slice(1));
    if (enc[0] === "z") {
      const st = new Blob([bytes]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
      return await new Response(st).text();
    }
    return new TextDecoder().decode(bytes);
  }

  // ---------- Export all ----------
  const dlg = S.$("exportDlg"), parts = S.$("exportParts"), area = S.$("exportCode"), estatus = S.$("exportStatus");
  const chosen = { look: true, hud: true };
  function bundle() {
    const list = [];
    for (const k of ["look", "hud"]) if (chosen[k] && S.tools[k]) list.push(S.tools[k].code());
    return S.mergeCodes(list);
  }
  function drawExport() {
    parts.replaceChildren(...["look", "hud"].map((k) => {
      const t = S.tools[k], has = !!(t && t.code());
      const c = h("input", { type: "checkbox" }); c.checked = chosen[k] && has; c.disabled = !has;
      c.onchange = () => { chosen[k] = c.checked; drawExport(); };
      return h("label", { class: "t chip" }, c, " " + t.title, h("small", { class: "faint" }, has ? " " + (t.summary() || "") : " (nothing changed)"));
    }));
    const o = bundle();
    area.value = o.mods || o.prefs ? JSON.stringify(o) : "";
    estatus.textContent = area.value ? "" : "Pick what goes in the code.";
    estatus.className = "status";
  }
  S.$("exportAll").onclick = () => { drawExport(); dlg.showModal(); };
  S.$("exportCopy").onclick = async () => {
    if (!area.value) return;
    const ok = await S.copyText(area.value, area);
    estatus.textContent = ok ? "Copied. In PlebClient: Right Shift, Settings, Import all." : "Couldn't copy: the code is selected, press Ctrl+C.";
    estatus.className = ok ? "status" : "status bad";
  };
  S.$("exportLink").onclick = async () => {
    if (!area.value) return;
    const ok = await S.copyText(await shareLink(JSON.parse(area.value), location.hash.slice(1)));
    estatus.textContent = ok ? "Link copied. Whoever opens it can load this setup into their studio." : "Couldn't copy the link.";
    estatus.className = ok ? "status" : "status bad";
  };
  S.$("exportFile").onclick = () => { if (area.value) S.downloadText("plebclient-settings.txt", area.value); };
  function bundleInfo() {
    const bits = [];
    if (S.tools.look && S.tools.look.code()) bits.push("Look: " + S.tools.look.summary());
    if (S.tools.hud) bits.push("HUD: " + S.tools.hud.summary());
    S.$("bundleInfo").textContent = bits.join(" · ");
  }
  S.on((what) => { if (what === "look" || what === "hud") bundleInfo(); });

  // ---------- paste a code (Start from my settings) ----------
  let pasteDlg = null, pasteTa = null, pasteNote = null;
  function openPaste(prefill, note) {
    if (!pasteDlg) {
      const ta = pasteTa = h("textarea", { rows: 6, spellcheck: "false", placeholder: '{"plebclient-settings":1, ...}', "aria-label": "Your PlebClient code" });
      const st = h("div", { class: "status", role: "status" });
      const into = { look: h("input", { type: "checkbox", checked: true }), hud: h("input", { type: "checkbox", checked: true }) };
      const go = () => {
        const o = S.parseCode(ta.value);
        if (!o) { st.textContent = "That isn't a PlebClient code. In PlebClient: Right Shift, Settings, Export all, then paste here."; st.className = "status bad"; return; }
        const got = [];
        if (into.hud.checked && S.tools.hud) { const n = S.tools.hud.load(o); if (n) got.push(n + " HUD elements"); }
        if (into.look.checked && S.tools.look) { const n = S.tools.look.load(o); if (n) got.push(n + " Look settings"); }
        if (!got.length) { st.textContent = "Nothing in that code that the studio uses."; st.className = "status bad"; return; }
        pasteDlg.close();
        S.toast("Loaded " + got.join(" and ") + ".");
        if (location.hash === "#home" || !location.hash) drawHome();
      };
      pasteDlg = h("dialog", { class: "st-dialog", "aria-label": "Start from my settings" },
        h("div", { class: "st-dialog-in" },
          h("h2", {}, "Start from my settings"),
          pasteNote = h("p", { class: "muted" }),
          ta,
          h("div", { class: "row" }, h("span", { class: "muted small" }, "Load into"), h("label", { class: "t chip" }, into.hud, " HUD Designer"), h("label", { class: "t chip" }, into.look, " Look")),
          h("div", { class: "row" },
            h("button", { class: "primary", onclick: go }, "Load"),
            h("button", { onclick: async () => { try { ta.value = await navigator.clipboard.readText(); } catch (e) { ta.focus(); } } }, icon("paste"), "Paste"),
            h("span", { class: "spacer" }),
            h("button", { onclick: () => pasteDlg.close() }, "Close")),
          st));
      document.body.append(pasteDlg);
    }
    pasteDlg.querySelector("h2").textContent = typeof prefill === "string" ? "Open a shared setup" : "Start from my settings";
    pasteNote.textContent = note || "In PlebClient press Right Shift, open Settings and pick Export all. Then paste the code here. Your login is never in it.";
    pasteTa.value = typeof prefill === "string" ? prefill : "";
    pasteDlg.showModal();
  }
  window.StudioShell = { openPaste, shareLink };

  // ---------- account ----------
  const who = S.$("who");
  function drawWho() {
    const next = encodeURIComponent("/static/tools/studio.html" + (location.hash || ""));
    who.replaceChildren(me
      ? h("a", { class: "st-me", href: "/#me", title: "My account" }, h("span", { class: "st-av" }, (me.name || "?")[0].toUpperCase()), h("span", { class: "name" }, me.name), isAdmin() ? h("span", { class: "pill admin" }, me.role) : null)
      : h("a", { class: "btn small ghost", href: "/#login?next=" + next }, "Sign in"));
  }
  async function loadMe() {
    try {
      const r = await fetch("/api/me", { credentials: "same-origin" });
      const j = await r.json();
      me = j && j.account ? j.account : null;
    } catch (e) { me = null; }
    drawWho();
  }

  // ---------- start ----------
  const shared = new URLSearchParams(location.search).get("share");
  if (shared) {
    history.replaceState(null, "", location.pathname + location.hash);
    readShare(shared).then((text) => {
      if (!S.parseCode(text)) throw new Error("bad");
      openPaste(text, "Someone shared a PlebClient setup with you. Load it, then use Export all to take it in game. Undo in the HUD Designer brings your own layout back.");
    }).catch(() => S.toast("That share link is broken or cut off.", false));
  }
  drawWho();
  bundleInfo();
  const first = location.hash.slice(1) || S.store.get("last", "home");
  show(first);
  loadMe().then(() => show(location.hash.slice(1) || first));
})();
