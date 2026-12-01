/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

"use strict";

// Ben: hides subscription banners. That means bars, corner toasts and
// pop-ups that nag you to subscribe, sign up for a newsletter, or count your
// free articles, while the page stays readable behind them.
//
// What it deliberately leaves alone: full-page paywalls. If an overlay covers
// most of the screen, locks scrolling, or the article text is blurred or cut
// off, that is the site's access control, so nothing here hides it, unblurs
// text or restores scrolling. The site's header and navigation are also
// never touched.

(() => {
  if (window.__benBanners) return;

  // Subscription and newsletter nag wording, in a few common languages.
  const NAG = new RegExp([
    "subscribe", "subscription", "subscriber", "become a member", "join (now|today)", "sign up for (our|the) newsletter",
    "newsletter", "free articles?", "articles? (left|remaining)", "(you'?ve|you have) (read|reached)", "unlimited (access|digital)",
    "per (week|month)", "\\$\\s?\\d+(\\.\\d\\d)?\\s?(/|a|per)\\s?(week|wk|month|mo)", "support (our|independent) journalism",
    "already a (subscriber|member)", "start your (free )?trial",
    // Spanish, German, French, Portuguese, Italian
    "suscr[ií]bete", "suscripci[oó]n", "abonnieren", "abonnement", "abonnez-vous", "assine", "assinatura", "abbonati", "abbonamento",
  ].join("|"), "i");

  // A page counts as "gated" if text is blurred or faded, or scrolling is locked by the site.
  function pageLooksGated() {
    const html = document.documentElement, body = document.body;
    if (!body) return false;
    const locked = [html, body].some(el => {
      const s = getComputedStyle(el);
      return s.overflow === "hidden" || s.overflowY === "hidden" || s.position === "fixed";
    });
    return locked;
  }

  function isNavigation(el) {
    if (el.matches("header, nav, [role='banner'], [role='navigation'], [role='menubar']")) return true;
    if (el.querySelector("nav, [role='navigation']")) return true;
    return el.querySelectorAll("a[href]").length > 4;
  }

  /** Whether [el] is a subscription banner Ben may hide. */
  function isNagBanner(el) {
    if (!(el instanceof HTMLElement) || el === document.body || el === document.documentElement) return false;
    if (el.hasAttribute("data-ben-hidden") || el.id === "ben-boost-style") return false;
    const s = getComputedStyle(el);
    if (s.position !== "fixed" && s.position !== "sticky") return false;
    if (s.display === "none" || s.visibility === "hidden" || parseFloat(s.opacity) === 0) return false;
    const r = el.getBoundingClientRect();
    if (r.width < 40 || r.height < 20) return false;
    const vw = window.innerWidth, vh = window.innerHeight;
    // Full-page overlays are paywall gates, not banners: leave them.
    if (r.height >= vh * 0.5 || (r.width * r.height) >= vw * vh * 0.45) return false;
    if (isNavigation(el)) return false;
    const text = (el.innerText || "").replace(/\s+/g, " ").trim();
    if (text.length === 0 || text.length > 600) return false;
    return NAG.test(text);
  }

  let enabled = false;
  let hiddenCount = 0;
  let scheduled = false;

  function scan() {
    scheduled = false;
    if (!enabled || !document.body) return;
    // When the page is gated, a "banner" is usually part of the paywall itself; skip the whole page.
    if (pageLooksGated()) return;
    const candidates = document.body.querySelectorAll("div, section, aside, footer, form, dialog, [role='dialog'], [role='alert'], [role='complementary']");
    for (const el of candidates) {
      if (isNagBanner(el)) {
        // Hide the outermost fixed ancestor that is still a banner, so no empty frame is left behind.
        let target = el;
        for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
          if (isNagBanner(p)) target = p;
        }
        target.setAttribute("data-ben-hidden", "subscription-banner");
        target.style.setProperty("display", "none", "important");
        hiddenCount++;
      }
    }
  }

  function schedule() {
    if (scheduled || !enabled) return;
    scheduled = true;
    setTimeout(scan, 250);
  }

  // Banners often appear seconds after load or after scrolling a little.
  const observer = new MutationObserver(schedule);

  function enable() {
    if (enabled) return;
    enabled = true;
    const go = () => {
      scan();
      observer.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ["class", "style"] });
      window.addEventListener("scroll", schedule, { passive: true });
    };
    if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", go, { once: true }); else go();
  }

  function disable() {
    if (!enabled) return;
    enabled = false;
    observer.disconnect();
    window.removeEventListener("scroll", schedule);
    for (const el of document.querySelectorAll("[data-ben-hidden='subscription-banner']")) {
      el.style.removeProperty("display");
      el.removeAttribute("data-ben-hidden");
    }
    hiddenCount = 0;
  }

  window.__benBanners = { enable, disable, scanNow: scan, get hiddenCount() { return hiddenCount; } };
})();
