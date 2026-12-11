/*
 * Copyright (c) 2005-2026 Xceptance Software Technologies GmbH
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * XLT Modern Load & Comparison Report — Page Loading Progress Controller (`window.XLT_LOADER`)
 *
 * @fileoverview
 * Loaded synchronously in `<head>` immediately after `js/theme.js` on every modern report page
 * (both single-run and comparison/trend reports).
 *
 * Lifecycle:
 * 1. In `<head>`: adds `html.xlt-loading` so unpopulated `<main>` content stays visually hidden
 *    (via `opacity: 0; pointer-events: none` — preserving full layout geometry for ECharts and
 *    table column alignment) while `<noscript>` users are never blocked.
 * 2. Right before bottom-of-body data/chart bundles: `XLT_LOADER.mount()` attaches a slim top
 *    `<progress>` bar under `.top-header`, a delayed centered loading card (`#xlt-page-loader`)
 *    with a semantic `<progress>` bar, and a polite `role="status"` live region. Because the
 *    loading card waits `140ms` before fading in, fast cached/local loads complete with zero flash.
 * 3. Between heavy bundles (`echarts-6.0.0.min.js`, `*-data.js`, page controllers):
 *    `XLT_LOADER.step(percent, label, countKey)` transitions the `<progress>` bar from
 *    indeterminate to determinate milestone values and enriches status text with item counts
 *    once `window.XLT_META` is available.
 * 4. After `DOMContentLoaded` finishes all page initializers: `XLT_LOADER.finish()` completes
 *    the bar to 100%, reveals `<main>`, hides the card, and announces completion politely when
 *    loading was visibly shown.
 * 5. Outgoing navigation: clicking an internal report link immediately shows the slim top
 *    indeterminate progress bar under `.top-header`, resetting cleanly on `pageshow` (bfcache).
 */
(function () {
  "use strict";

  var root = document.documentElement;
  var startTime = typeof performance !== "undefined" && performance.now ? performance.now() : Date.now();
  var DELAY_MS = 140;

  var mounted = false;
  var finished = false;
  var pageTitle = "Report";
  var topWrap = null;
  var topBar = null;
  var cardEl = null;
  var labelEl = null;
  var pctEl = null;
  var detailEl = null;
  var cardBar = null;
  var statusEl = null;
  var hideTopTimer = null;
  var navSafetyTimer = null;
  var currentPct = null;

  // Activate loading state before <body> parses (safe for <noscript> users).
  root.classList.add("xlt-loading");

  function nowMs() {
    return typeof performance !== "undefined" && performance.now ? performance.now() : Date.now();
  }

  function resolvePageTitle() {
    var titleEl = document.querySelector("title");
    var attr = titleEl && titleEl.getAttribute("data-page-title");
    if (attr && attr.trim()) return attr.trim();
    return "Report";
  }

  function formatCount(n) {
    var num = Number(n);
    if (!Number.isFinite(num)) return "";
    return Math.round(num).toLocaleString("en-US");
  }

  function resolveCountDetail(countKey) {
    if (!countKey || !window.XLT_META || !window.XLT_META.counts) return "";
    var raw = window.XLT_META.counts[countKey];
    if (raw === undefined || raw === null) return "";
    var n = Number(raw);
    if (!Number.isFinite(n) || n <= 0) return "";
    var labels = {
      transactions: ["transaction", "transactions"],
      actions: ["action", "actions"],
      requests: ["request", "requests"],
      slowestRequests: ["slowest request", "slowest requests"],
      customTimers: ["custom timer", "custom timers"],
      customValues: ["custom value", "custom values"],
      pageLoadTimings: ["page load timing", "page load timings"],
      webVitals: ["web vital", "web vitals"],
      agents: ["agent", "agents"],
      errors: ["error", "errors"],
      events: ["event", "events"],
      properties: ["property", "properties"],
      hosts: ["host", "hosts"],
      externalCharts: ["external metric", "external metrics"]
    };
    var pair = labels[countKey];
    var unit = pair ? (n === 1 ? pair[0] : pair[1]) : "items";
    return formatCount(n) + " " + unit;
  }

  function setProgressValue(val) {
    if (val === null || val === undefined) {
      currentPct = null;
      if (topBar) topBar.removeAttribute("value");
      if (cardBar) cardBar.removeAttribute("value");
      if (pctEl) {
        pctEl.textContent = "";
        pctEl.hidden = true;
      }
      return;
    }
    var clamped = Math.max(0, Math.min(100, Number(val) || 0));
    if (currentPct !== null && clamped < currentPct) clamped = currentPct;
    currentPct = clamped;
    if (topBar) topBar.value = clamped;
    if (cardBar) cardBar.value = clamped;
    if (pctEl) {
      pctEl.textContent = Math.round(clamped) + "%";
      pctEl.hidden = false;
    }
  }

  /**
   * Mounts the slim top progress bar under `.top-header`, the delayed centered loading card,
   * and the polite status live region. Intended to be called synchronously once the static
   * shell (`<header>`, `<main>`, `<footer>`) has parsed and before heavy JS bundles load.
   */
  function mount() {
    if (mounted || finished) return;
    mounted = true;
    pageTitle = resolvePageTitle();

    var main = document.querySelector("main.main-content") || document.querySelector("main");
    if (main) {
      main.setAttribute("aria-hidden", "true");
    }

    // 1. Slim top progress bar pinned along the bottom edge of .top-header
    var header = document.querySelector(".top-header");
    topWrap = document.createElement("div");
    topWrap.className = "xlt-top-progress-wrap is-active";
    topWrap.setAttribute("aria-hidden", "true");

    topBar = document.createElement("progress");
    topBar.className = "xlt-progress-bar xlt-top-progress";
    topBar.id = "xlt-top-progress";
    topBar.max = 100;
    topWrap.appendChild(topBar);

    if (header) {
      header.appendChild(topWrap);
    } else if (document.body) {
      document.body.insertBefore(topWrap, document.body.firstChild);
    }

    // 2. Centered loading card (fades in smoothly only if loading exceeds ~140ms)
    cardEl = document.createElement("div");
    cardEl.id = "xlt-page-loader";
    cardEl.className = "xlt-page-loader";

    var panel = document.createElement("div");
    panel.className = "xlt-page-loader-card";

    var head = document.createElement("div");
    head.className = "xlt-page-loader-head";

    labelEl = document.createElement("span");
    labelEl.id = "xlt-loader-label";
    labelEl.className = "xlt-page-loader-label";
    labelEl.textContent = "Loading " + pageTitle + "\u2026";

    pctEl = document.createElement("span");
    pctEl.id = "xlt-loader-pct";
    pctEl.className = "xlt-page-loader-pct";
    pctEl.hidden = true;

    head.appendChild(labelEl);
    head.appendChild(pctEl);

    cardBar = document.createElement("progress");
    cardBar.id = "xlt-loader-bar";
    cardBar.className = "xlt-progress-bar xlt-loader-bar";
    cardBar.max = 100;
    cardBar.setAttribute("aria-labelledby", "xlt-loader-label");

    detailEl = document.createElement("div");
    detailEl.id = "xlt-loader-detail";
    detailEl.className = "xlt-page-loader-detail";
    detailEl.hidden = true;

    panel.appendChild(head);
    panel.appendChild(cardBar);
    panel.appendChild(detailEl);
    cardEl.appendChild(panel);

    if (document.body) {
      document.body.appendChild(cardEl);
    }

    // 3. Polite completion announcer (never steals focus)
    statusEl = document.createElement("div");
    statusEl.id = "xlt-loader-status";
    statusEl.className = "sr-only";
    statusEl.setAttribute("role", "status");
    statusEl.setAttribute("aria-live", "polite");
    if (document.body) {
      document.body.appendChild(statusEl);
    }
  }

  /**
   * Advances the progress indicator to a determinate milestone between script bundles.
   *
   * @param {number} percent Completion percentage (0-100).
   * @param {string} [label] Human-readable loading stage text.
   * @param {string} [countKey] Optional `window.XLT_META.counts` key to display item count context.
   */
  function step(percent, label, countKey) {
    if (finished) return;
    if (!mounted) mount();
    setProgressValue(percent);
    if (label && labelEl) {
      labelEl.textContent = label;
    }
    if (detailEl) {
      var detailParts = [];
      if (window.XLT_META && window.XLT_META.projectName) {
        detailParts.push(String(window.XLT_META.projectName));
      }
      var countText = resolveCountDetail(countKey);
      if (countText) {
        detailParts.push(countText);
      }
      if (detailParts.length) {
        detailEl.textContent = detailParts.join(" \u00B7 ");
        detailEl.hidden = false;
      }
    }
  }

  /**
   * Completes the page load, reveals `<main>`, hides the loading card, and fades out the
   * slim top progress bar. Safe to call multiple times (idempotent).
   */
  function finish() {
    if (finished) return;
    finished = true;

    var elapsed = nowMs() - startTime;
    var wasVisible = elapsed >= DELAY_MS;

    setProgressValue(100);

    var main = document.querySelector("main.main-content") || document.querySelector("main");
    if (main) {
      main.removeAttribute("aria-hidden");
    }

    if (cardEl) {
      cardEl.hidden = true;
    }

    root.classList.remove("xlt-loading");
    if (wasVisible) {
      root.classList.add("xlt-loaded-slow");
    }

    if (topWrap) {
      if (hideTopTimer) {
        clearTimeout(hideTopTimer);
        hideTopTimer = null;
      }
      if (wasVisible) {
        topWrap.classList.add("is-finishing");
        hideTopTimer = setTimeout(function () {
          if (topWrap) {
            topWrap.classList.remove("is-active", "is-finishing");
          }
          hideTopTimer = null;
        }, 260);
      } else {
        topWrap.classList.remove("is-active", "is-finishing");
      }
    }

    if (wasVisible && statusEl) {
      statusEl.textContent = pageTitle + " loaded";
    }
  }

  /**
   * Activates the slim top indeterminate progress bar when navigating to another report page.
   */
  function startNavigation() {
    if (!topWrap || !topBar) return;
    if (hideTopTimer) {
      clearTimeout(hideTopTimer);
      hideTopTimer = null;
    }
    if (navSafetyTimer) {
      clearTimeout(navSafetyTimer);
      navSafetyTimer = null;
    }
    root.classList.add("xlt-navigating");
    topBar.removeAttribute("value");
    topWrap.classList.remove("is-finishing");
    topWrap.classList.add("is-active", "is-immediate");
    topWrap.removeAttribute("aria-hidden");
    topBar.setAttribute("aria-label", "Navigating to report page");
    navSafetyTimer = setTimeout(function () {
      navSafetyTimer = null;
      resetNavigation();
    }, 4000);
  }

  /**
   * Clears any in-flight navigation indicator (e.g. when returning via browser Back/bfcache or Escape cancel).
   */
  function resetNavigation() {
    if (navSafetyTimer) {
      clearTimeout(navSafetyTimer);
      navSafetyTimer = null;
    }
    root.classList.remove("xlt-navigating");
    if (topWrap) {
      topWrap.classList.remove("is-active", "is-finishing", "is-immediate");
      topWrap.setAttribute("aria-hidden", "true");
    }
    if (topBar) {
      topBar.removeAttribute("aria-label");
    }
  }

  function isInternalReportLink(link) {
    if (!link || !link.getAttribute) return false;
    var rawHref = link.getAttribute("href");
    if (!rawHref || rawHref.charAt(0) === "#") return false;
    if (link.hasAttribute("download")) return false;
    var target = (link.getAttribute("target") || "").toLowerCase();
    if (target && target !== "_self") return false;
    if (/^(mailto:|tel:|javascript:)/i.test(rawHref)) return false;

    try {
      var resolved = new URL(link.href, window.location.href);
      var current = new URL(window.location.href);
      if (resolved.protocol !== current.protocol) return false;
      if (resolved.protocol !== "file:" && resolved.origin !== current.origin) return false;
      // Same-document hash jump does not trigger a full document reload
      if (resolved.pathname === current.pathname && resolved.search === current.search) return false;
      return /\.html$/i.test(resolved.pathname);
    } catch (_) {
      return /\.html(?:[?#].*)?$/i.test(rawHref);
    }
  }

  document.addEventListener("DOMContentLoaded", function () {
    // Wait one macrotask so every synchronous DOMContentLoaded page controller
    // completes its DOM construction before we reveal <main>.
    setTimeout(finish, 0);

    // Show immediate top-bar progress when clicking links to other report pages.
    document.addEventListener("click", function (e) {
      if (e.defaultPrevented || e.button !== 0) return;
      if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
      var link = e.target && e.target.closest ? e.target.closest("a[href]") : null;
      if (!link || !isInternalReportLink(link)) return;
      startNavigation();
    });
  });

  window.addEventListener("load", finish);
  window.addEventListener("keydown", function (e) {
    if (e.key === "Escape" && root.classList.contains("xlt-navigating")) {
      resetNavigation();
    }
  });
  window.addEventListener("pageshow", function (e) {
    if (e && e.persisted) {
      finish();
      resetNavigation();
    }
  });

  window.XLT_LOADER = {
    mount: mount,
    step: step,
    finish: finish,
    startNavigation: startNavigation,
    resetNavigation: resetNavigation
  };
})();
