/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

"use strict";

// Ben Boosts content script. The app owns the Boosts; this script only applies
// the CSS it is given and reports the elements the user Zaps.

(() => {
  if (window.__benBoosts) return;
  window.__benBoosts = true;

  const STYLE_ID = "ben-boost-style";
  let port = null;

  function connect() {
    try {
      port = browser.runtime.connectNative("benBoosts");
      port.onMessage.addListener(onMessage);
      port.onDisconnect.addListener(() => { port = null; });
      port.postMessage({ type: "getCss", url: location.href });
    } catch (e) {
      port = null;
    }
  }

  function send(msg) {
    if (!port) connect();
    if (port) port.postMessage(msg);
  }

  function applyCss(css) {
    let style = document.getElementById(STYLE_ID);
    if (!css) { if (style) style.remove(); return; }
    if (!style) {
      style = document.createElement("style");
      style.id = STYLE_ID;
      (document.head || document.documentElement).appendChild(style);
    }
    if (style.textContent !== css) style.textContent = css;
  }

  function onMessage(msg) {
    if (!msg || typeof msg !== "object") return;
    switch (msg.type) {
      case "css":
        applyCss(msg.css || "");
        if (window.__benBanners) {
          if (msg.hideBanners) window.__benBanners.enable(); else window.__benBanners.disable();
        }
        break;
      case "refresh": send({ type: "getCss", url: location.href }); break;
      case "zap": startZap(); break;
    }
  }

  // Keep the style element last in <head> as pages add their own styles.
  const keepLast = new MutationObserver(() => {
    const style = document.getElementById(STYLE_ID);
    if (style && style.parentNode && style.nextElementSibling) style.parentNode.appendChild(style);
  });
  document.addEventListener("DOMContentLoaded", () => {
    if (document.head) keepLast.observe(document.head, { childList: true });
  }, { once: true });

  /* ---------------- Zap ---------------- */

  let zapping = false;
  let highlight = null;
  let banner = null;

  // Classes that look generated (hashes, CSS-in-JS) make brittle selectors; skip them.
  const unstable = /^(css-|sc-|jsx-|_|[a-z]{1,3}[0-9a-f]{4,}$)|[0-9a-f]{6,}/i;

  function selectorFor(el) {
    if (!(el instanceof Element)) return null;
    if (el.id && !unstable.test(el.id)) return "#" + CSS.escape(el.id);
    const parts = [];
    let node = el;
    while (node && node.nodeType === 1 && node !== document.body && parts.length < 4) {
      let part = node.localName;
      const classes = Array.from(node.classList).filter(c => !unstable.test(c)).slice(0, 2);
      if (classes.length) part += "." + classes.map(c => CSS.escape(c)).join(".");
      const parent = node.parentElement;
      if (parent) {
        const same = Array.from(parent.children).filter(c => c.localName === node.localName);
        if (same.length > 1 && !classes.length) part += `:nth-of-type(${same.indexOf(node) + 1})`;
      }
      parts.unshift(part);
      const candidate = parts.join(" > ");
      try { if (document.querySelectorAll(candidate).length === 1) return candidate; } catch (e) { /* keep going */ }
      if (node.id && !unstable.test(node.id)) { parts[0] = "#" + CSS.escape(node.id); break; }
      node = parent;
    }
    return parts.join(" > ") || null;
  }

  function onPointerMove(e) {
    const t = document.elementFromPoint(e.clientX, e.clientY);
    if (!t || t === banner || (banner && banner.contains(t))) return;
    const r = t.getBoundingClientRect();
    Object.assign(highlight.style, { top: r.top + "px", left: r.left + "px", width: r.width + "px", height: r.height + "px", display: "block" });
  }

  function onClick(e) {
    if (banner && banner.contains(e.target)) return;
    e.preventDefault();
    e.stopPropagation();
    const target = document.elementFromPoint(e.clientX, e.clientY);
    const selector = selectorFor(target);
    if (selector) {
      target.style.setProperty("display", "none", "important");
      send({ type: "zapped", selector, url: location.href });
    }
  }

  function startZap() {
    if (zapping) return;
    zapping = true;
    highlight = document.createElement("div");
    Object.assign(highlight.style, {
      position: "fixed", zIndex: 2147483646, pointerEvents: "none", display: "none",
      outline: "2px solid #8b7cff", background: "rgba(139,124,255,0.18)", borderRadius: "4px",
    });
    banner = document.createElement("div");
    Object.assign(banner.style, {
      position: "fixed", left: "12px", right: "12px", bottom: "16px", zIndex: 2147483647,
      padding: "12px 16px", borderRadius: "14px", background: "#1f1d2b", color: "#fff",
      font: "15px system-ui, sans-serif", display: "flex", justifyContent: "space-between", alignItems: "center",
    });
    const label = document.createElement("span");
    label.textContent = "Tap elements to Zap them";
    const done = document.createElement("button");
    done.textContent = "Done";
    Object.assign(done.style, { background: "#8b7cff", color: "#fff", border: "0", borderRadius: "10px", padding: "8px 14px", font: "inherit" });
    done.addEventListener("click", stopZap);
    banner.append(label, done);
    document.documentElement.append(highlight, banner);
    document.addEventListener("pointermove", onPointerMove, true);
    document.addEventListener("pointerdown", onPointerMove, true);
    document.addEventListener("click", onClick, true);
  }

  function stopZap() {
    zapping = false;
    document.removeEventListener("pointermove", onPointerMove, true);
    document.removeEventListener("pointerdown", onPointerMove, true);
    document.removeEventListener("click", onClick, true);
    if (highlight) highlight.remove();
    if (banner) banner.remove();
    highlight = banner = null;
  }

  connect();
})();
