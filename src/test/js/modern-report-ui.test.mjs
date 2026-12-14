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

import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(__dirname, "../../..");

function readScript(relPath) {
  return fs.readFileSync(path.join(REPO_ROOT, relPath), "utf8");
}

function createClassList(initial = "") {
  const set = new Set(String(initial).split(/\s+/).filter(Boolean));
  return {
    add(...cls) { cls.forEach((c) => set.add(c)); },
    remove(...cls) { cls.forEach((c) => set.delete(c)); },
    contains(c) { return set.has(c); },
    toggle(c, force) {
      if (force === undefined) {
        if (set.has(c)) { set.delete(c); return false; }
        set.add(c); return true;
      }
      if (force) { set.add(c); return true; }
      set.delete(c); return false;
    },
    toString() { return Array.from(set).join(" "); }
  };
}

function createMockElement(tagName, opts = {}) {
  const attrs = new Map(Object.entries(opts.attrs || {}));
  const listeners = new Map();
  let clsList = createClassList(opts.className || "");
  const el = {
    tagName: tagName.toUpperCase(),
    id: opts.id || "",
    get className() { return clsList.toString(); },
    set className(v) { clsList = createClassList(v); },
    get classList() { return clsList; },
    textContent: opts.textContent || "",
    innerHTML: opts.innerHTML || "",
    hidden: Boolean(opts.hidden),
    style: Object.assign(
      { setProperty(k, v) { this[k] = v; } },
      opts.style || {}
    ),
    children: opts.children ? [...opts.children] : [],
    parentNode: null,
    isConnected: true,
    clientWidth: opts.clientWidth || 860,
    get rows() { return this.children.filter((c) => c.tagName === "TR"); },
    get cells() { return this.children.filter((c) => c.tagName === "TD" || c.tagName === "TH"); },
    get cellIndex() {
      if (!this.parentNode) return 0;
      return this.parentNode.cells.indexOf(this);
    },
    hasAttribute(k) { return attrs.has(k); },
    getAttribute(k) { return attrs.has(k) ? attrs.get(k) : null; },
    setAttribute(k, v) { attrs.set(k, String(v)); },
    removeAttribute(k) { attrs.delete(k); },
    addEventListener(type, fn) {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    dispatchEvent(evt) {
      const fns = listeners.get(evt.type) || [];
      fns.forEach((fn) => fn(evt));
    },
    appendChild(child) {
      if (child && child._isFragment) {
        child.children.forEach((c) => el.appendChild(c));
        child.children = [];
        return child;
      }
      if (child.parentNode && child.parentNode.children) {
        const idx = child.parentNode.children.indexOf(child);
        if (idx >= 0) child.parentNode.children.splice(idx, 1);
      }
      child.parentNode = el;
      el.children.push(child);
      return child;
    },
    insertBefore(child, refNode) {
      if (child.parentNode && child.parentNode.children) {
        const oldIdx = child.parentNode.children.indexOf(child);
        if (oldIdx >= 0) child.parentNode.children.splice(oldIdx, 1);
      }
      child.parentNode = el;
      const idx = refNode ? el.children.indexOf(refNode) : -1;
      if (idx >= 0) el.children.splice(idx, 0, child);
      else el.children.push(child);
      return child;
    },
    removeChild(child) {
      const idx = this.children.indexOf(child);
      if (idx >= 0) {
        this.children.splice(idx, 1);
        child.parentNode = null;
      }
      return child;
    },
    remove() {
      if (this.parentNode && this.parentNode.children) {
        this.parentNode.removeChild(this);
      }
    },
    contains(target) {
      if (target === this) return true;
      return this.children.some((c) => c.contains && c.contains(target));
    },
    closest(selector) {
      let cur = this;
      while (cur) {
        if (matchesSimpleSelector(cur, selector)) return cur;
        cur = cur.parentNode;
      }
      return null;
    },
    querySelector(selector) {
      const all = this.querySelectorAll(selector);
      return all.length ? all[0] : null;
    },
    querySelectorAll(selector) {
      const out = [];
      const walk = (node) => {
        for (const ch of node.children || []) {
          if (matchesSimpleSelector(ch, selector)) out.push(ch);
          walk(ch);
        }
      };
      walk(this);
      return out;
    },
    cloneNode(deep) {
      const clone = createMockElement(this.tagName, {
        id: this.id,
        className: this.classList.toString(),
        textContent: this.children.length ? undefined : this.textContent,
        children: this.children.length ? [] : undefined,
        hidden: this.hidden,
        attrs: Object.fromEntries(attrs.entries())
      });
      if (deep) {
        for (const ch of this.children) {
          clone.appendChild(ch.cloneNode(true));
        }
      }
      return clone;
    },
    getBoundingClientRect() {
      return opts.rect || { top: 100, bottom: 120, left: 50, right: 90, width: 40, height: 20 };
    },
    getClientRects() {
      return [this.getBoundingClientRect()];
    },
    focus() {}
  };
  if (opts.textContent === undefined && opts.children) {
    Object.defineProperty(el, "textContent", {
      get() {
        return this.children.map((c) => c.textContent || "").join("");
      },
      set(v) {
        this.children = [];
        this._rawText = String(v);
      }
    });
  }
  el.children.forEach((c) => { c.parentNode = el; });
  return el;
}

function matchesSimpleSelector(el, selector) {
  return selector.split(",").some((part) => {
    const s = part.trim();
    if (s === "[hidden]") return el.hidden || el.hasAttribute("hidden");
    if (s === "[data-copy-table], [data-table]") return el.hasAttribute("data-copy-table") || el.hasAttribute("data-table");
    if (s.startsWith("#")) return el.id === s.slice(1);
    if (s.startsWith(".")) return el.classList.contains(s.slice(1));
    if (s.includes("[") && s.endsWith("]") && !s.startsWith("[")) {
      const bIdx = s.indexOf("[");
      const tag = s.slice(0, bIdx);
      const attrPart = s.slice(bIdx);
      return (!tag || el.tagName.toLowerCase() === tag.toLowerCase()) && matchesSimpleSelector(el, attrPart);
    }
    if (s.startsWith("[") && s.endsWith("]")) {
      const eq = s.indexOf("=");
      if (eq === -1) return el.hasAttribute(s.slice(1, -1));
      const k = s.slice(1, eq);
      const v = s.slice(eq + 1, -1).replace(/^["']|["']$/g, "");
      return el.getAttribute(k) === v;
    }
    if (s === "table.js-static-sortable thead button.th-sort-btn") {
      return el.tagName === "BUTTON" && el.classList.contains("th-sort-btn");
    }
    if (s === "table.js-static-sortable") {
      return el.tagName === "TABLE" && el.classList.contains("js-static-sortable");
    }
    if (s.includes(".") && !s.includes(" ") && !s.startsWith("[")) {
      const [tag, ...cls] = s.split(".");
      return (!tag || el.tagName.toLowerCase() === tag.toLowerCase()) && cls.every((c) => el.classList.contains(c));
    }
    return el.tagName.toLowerCase() === s.toLowerCase();
  });
}

function createSandbox(overrides = {}) {
  const docListeners = new Map();
  const winListeners = new Map();
  const byId = new Map(Object.entries(overrides.elementsById || {}));
  const queryMap = overrides.queryMap || {};
  const head = createMockElement("head");

  const document = {
    documentElement: { clientWidth: 1280, clientHeight: 800, classList: createClassList() },
    head,
    body: createMockElement("body"),
    activeElement: null,
    addEventListener(type, fn) {
      if (!docListeners.has(type)) docListeners.set(type, []);
      docListeners.get(type).push(fn);
    },
    dispatchEvent(evt) {
      (docListeners.get(evt.type) || []).forEach((fn) => fn(evt));
    },
    getElementById(id) {
      if (byId.has(id)) return byId.get(id);
      for (const root of byId.values()) {
        if (root && typeof root.querySelector === "function") {
          const found = root.querySelector("#" + id);
          if (found) return found;
        }
      }
      return null;
    },
    querySelector(sel) {
      const list = this.querySelectorAll(sel);
      return list.length ? list[0] : null;
    },
    querySelectorAll(sel) {
      if (Object.prototype.hasOwnProperty.call(queryMap, sel)) {
        return queryMap[sel];
      }
      return [];
    },
    createElement(tag) { return createMockElement(tag); },
    createDocumentFragment() { return { _isFragment: true, children: [], appendChild(c) { this.children.push(c); return c; } }; }
  };

  const windowObj = {
    document,
    innerWidth: 1280,
    innerHeight: 800,
    location: overrides.location || { protocol: "https:", search: "", pathname: "/index.html", hash: "" },
    history: { replaceState() {} },
    sessionStorage: { getItem() { return null; }, setItem() {} },
    localStorage: { getItem() { return null; }, setItem() {} },
    navigator: {},
    URLSearchParams,
    CustomEvent: class CustomEvent {
      constructor(type, init = {}) { this.type = type; this.detail = init.detail; }
    },
    addEventListener(type, fn) {
      if (!winListeners.has(type)) winListeners.set(type, []);
      winListeners.get(type).push(fn);
    },
    dispatchEvent(evt) {
      (winListeners.get(evt.type) || []).forEach((fn) => fn(evt));
    },
    XLT_META: overrides.XLT_META || {},
    fetch: overrides.fetch
  };
  Object.keys(overrides).forEach((k) => {
    if (k.startsWith("XLT_")) windowObj[k] = overrides[k];
  });

  const context = vm.createContext({
    window: windowObj,
    document,
    Intl,
    Math,
    Number,
    String,
    Array,
    Object,
    Set,
    Map,
    WeakMap,
    Promise,
    Date,
    RegExp,
    Error,
    URLSearchParams,
    CustomEvent: windowObj.CustomEvent,
    HTMLElement: function HTMLElement() {},
    getComputedStyle() { return { direction: "ltr" }; },
    navigator: windowObj.navigator,
    sessionStorage: windowObj.sessionStorage,
    localStorage: windowObj.localStorage,
    setTimeout(fn, ms) {
      const t = setTimeout(fn, ms);
      if (t && typeof t.unref === "function") t.unref();
      return t;
    },
    clearTimeout,
    requestAnimationFrame(fn) { fn(); return 1; },
    cancelAnimationFrame() {},
    decodeURIComponent,
    encodeURIComponent,
    fetch: overrides.fetch,
    console
  });
  windowObj.window = windowObj;
  return { context, window: windowObj, document };
}

test("report-utils.js: UI.matchesFilter handles DSL fields, +Infinity dmean, Web Vitals, and null-metrics properties", () => {
  const { context, window } = createSandbox();
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  const UI = window.XLT_UI;

  // Comparison metric filter with +Infinity dmean (0 -> 500 regression) and sentTotal/sentMean
  const cmpMetrics = {
    dmean: Infinity,
    mean: 500,
    busy: 320,
    ttlb: 490,
    sentTotal: 150000,
    sentMean: 850,
    recvTotal: 2500000,
    value: 750
  };
  assert.equal(UI.matchesFilter("SubmitOrderApi checkout", "dmean > 10", cmpMetrics), true);
  assert.equal(UI.matchesFilter("SubmitOrderApi checkout", "dmean > 10%", cmpMetrics), true);
  assert.equal(UI.matchesFilter("SubmitOrderApi checkout", "busy > 0.3s", cmpMetrics), true);
  assert.equal(UI.matchesFilter("SubmitOrderApi checkout", "sentTotal > 100000", cmpMetrics), true);
  assert.equal(UI.matchesFilter("SubmitOrderApi checkout", "sentMean > 500", cmpMetrics), true);
  assert.equal(UI.matchesFilter("SubmitOrderApi checkout", "value > 500", cmpMetrics), true);

  // Web Vitals metrics (object { score } and flat numeric values)
  const wvMetrics = { lcp: { score: 2600 }, cls: { score: 0.15 }, inp: 180, fcp: 1100 };
  assert.equal(UI.matchesFilter("OpenHomePage", "lcp > 2.5s cls >= 0.1", wvMetrics), true);
  assert.equal(UI.matchesFilter("OpenHomePage", "lcp > 3s | inp >= 150", wvMetrics), true);
  assert.equal(UI.matchesFilter("OpenHomePage", "cls > 0.25", wvMetrics), false);

  // Configuration property search with null metrics must treat max=10 / status=200 as substring search
  assert.equal(UI.matchesFilter("xlt.pool.max=10 changed", "max=10", null), true);
  assert.equal(UI.matchesFilter("http.status=200 same", "status=200", null), true);
  assert.equal(UI.matchesFilter("xlt.retry.count=5 added", "count=5", null), true);
});

test("report-utils.js: UI.safeHref allows safe schemes/relative URLs and blocks dangerous or protocol-relative URLs", () => {
  const { context, window } = createSandbox();
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  const { safeHref } = window.XLT_UI;

  assert.equal(safeHref("https://example.com/path?a=1#b"), "https://example.com/path?a=1#b");
  assert.equal(safeHref("http://localhost:8080/index.html"), "http://localhost:8080/index.html");
  assert.equal(safeHref("resultBrowsers/dir/index.html"), "resultBrowsers/dir/index.html");
  assert.equal(safeHref("../run-1/index.html"), "../run-1/index.html");
  assert.equal(safeHref("/reports/index.html"), "/reports/index.html");

  assert.equal(safeHref("javascript:alert(1)", "#"), "#");
  assert.equal(safeHref("java\tscript:alert(1)", "#"), "#");
  assert.equal(safeHref("data:text/html,<script>alert(1)</script>", "#"), "#");
  assert.equal(safeHref("file:///etc/passwd", "#"), "#");
  assert.equal(safeHref("//evil.example/x", "#"), "#");
  assert.equal(safeHref("/\\evil.example/x", "#"), "#");
  assert.equal(safeHref("\\\\evil.example\\share", "#"), "#");
});

test("report-utils.js: UI.renderLabelPills emits popover='manual' markup and escapes HTML", () => {
  const { context, window } = createSandbox();
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  const html = window.XLT_UI.renderLabelPills(["checkout", "api", "<script>x</script>", "tier1"]);
  assert.match(html, /popover="manual"/);
  assert.match(html, /\+2<\/button>/);
  assert.doesNotMatch(html, /<script>/);
  assert.match(html, /&lt;script&gt;x&lt;\/script&gt;/);
  assert.equal(window.XLT_UI.hasOpenLabelPopover(), false);
});

test("report-utils.js: renderLoadProfileTable avoids 100.00% on 0 totals, formats iterations, and shows phase columns", () => {
  const thead = createMockElement("thead");
  const tbody = createMockElement("tbody");
  const tfoot = createMockElement("tfoot");
  const table = createMockElement("table", { children: [thead, tbody, tfoot] });
  table.tHead = thead;
  table.tBodies = [tbody];
  table.tFoot = tfoot;
  const { context, window } = createSandbox();
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);

  window.XLT_UI.renderLoadProfileTable({
    table,
    items: [{
      name: "TOrder",
      className: "com.acme.TOrder",
      users: 0,
      iterations: 10000,
      arrivalRate: 0,
      initialDelay: 10,
      initialDelayDisplay: "00:00:10",
      warmUp: 0,
      rampUp: 30,
      rampUpDisplay: "00:00:30",
      measurement: 300,
      measurementDisplay: "00:05:00",
      shutdown: 15,
      shutdownDisplay: "00:00:15",
      thinkTime: 1000
    }],
    totals: { totalUsers: 0, totalArrivalRate: 0, totalIterations: 10000, initialDelayDisplay: "00:00:10", shutdownDisplay: "00:00:15" }
  });

  assert.match(thead.innerHTML, /Initial Delay/);
  assert.match(thead.innerHTML, /Shutdown/);
  assert.doesNotMatch(thead.innerHTML, /Warm-Up/);
  assert.match(tbody.innerHTML, /10,000/);
  assert.doesNotMatch(tfoot.innerHTML, /100\.00%/);
});

test("comparison-nav.js: calcDelta, polarityClass, and Target Run B nav status badges", () => {
  const errPill = createMockElement("span", { id: "nav-errors-pill" });
  const errLink = createMockElement("a", { children: [errPill] });
  const evtPill = createMockElement("span", { attrs: { "data-nav-count": "events" } });
  const evtLink = createMockElement("a", { children: [evtPill] });

  const meta = {
    reportKind: "trend",
    defaultBaselineIdx: 0,
    defaultTargetIdx: 1,
    counts: { errors: 3, events: 2 },
    capabilities: { hasErrors: true, hasEvents: true },
    runs: [
      { idx: 0, name: "Run1", summary: { transactions: { errors: 5, events: 4 }, requests: { errors: 5 } } },
      { idx: 1, name: "Run2", summary: { transactions: { errors: 0, events: 0 }, requests: { errors: 0 } } }
    ]
  };

  const { context, window, document } = createSandbox({
    XLT_META: meta,
    elementsById: { "nav-errors-pill": errPill },
    queryMap: {
      "[data-nav-count]": [evtPill],
      '[data-nav-count="events"]': [evtPill]
    }
  });
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);

  const CMP = window.XLT_CMP;
  // 5% default deadband + 10 ms minAbs floor suppresses small latency jitter while keeping real shifts & errors active
  assert.equal(CMP.DEFAULT_DEADBAND_PCT, 5.0);
  assert.equal(CMP.DEFAULT_MIN_ABS_MS, 10);
  assert.equal(CMP.polarityClass(CMP.calcDelta(100, 103), "lower", undefined, { minAbs: 10 }), "delta-flat");
  assert.equal(CMP.polarityClass(CMP.calcDelta(7, 15), "lower", undefined, { minAbs: 10 }), "delta-flat");
  assert.equal(CMP.polarityClass(CMP.calcDelta(100, 110), "lower", undefined, { minAbs: 10 }), "delta-bad");
  assert.equal(CMP.polarityClass(CMP.calcDelta(100, 90), "lower", undefined, { minAbs: 10 }), "delta-good");
  assert.equal(CMP.polarityClass(CMP.calcDelta(0, 1), "error"), "delta-bad");

  // 0 -> 500 regression produces +Infinity and delta-bad
  const dInf = CMP.calcDelta(0, 500);
  assert.equal(dInf.isInf, true);
  assert.equal(dInf.rel, Infinity);
  assert.equal(CMP.polarityClass(dInf, "lower"), "delta-bad");

  // Added metrics: latency & 0 errors stay neutral-blue (delta-added); added >0 errors turn red (delta-bad)
  assert.equal(CMP.polarityClass(CMP.calcDelta(null, 250), "lower"), "delta-added");
  assert.equal(CMP.polarityClass(CMP.calcDelta(null, 0), "error"), "delta-added");
  assert.equal(CMP.polarityClass(CMP.calcDelta(null, 3), "error"), "delta-bad");
  assert.equal(CMP.polarityClass(CMP.calcDelta(null, 0), "warn"), "delta-added");
  assert.equal(CMP.polarityClass(CMP.calcDelta(null, 2), "warn"), "delta-warn");

  // Trigger DOMContentLoaded: default target is Run2 (0 errors, 0 events) -> pills must be neutral badge-tag with tooltip
  document.dispatchEvent({ type: "DOMContentLoaded" });
  assert.equal(errPill.className, "badge-tag");
  assert.match(errPill.title, /0 errors in selected target run/);
  assert.equal(evtPill.className, "badge-tag");
  assert.match(evtPill.title, /0 events in selected target run/);

  // Switch Target Run to Run1 (5 errors, 4 events) -> pills turn red fail / orange warn
  CMP.setState({ targetIdx: 0 });
  assert.equal(errPill.className, "nav-pill-count fail");
  assert.equal(evtPill.className, "nav-pill-count warn");
  assert.equal(errLink.classList.contains("is-empty"), false);
  assert.equal(evtLink.classList.contains("is-empty"), false);
});

test("table-copy-markdown.js: honors data-copy='', skips hidden descendants & data-no-copy, preserves colspan, and sorts NaN-free", () => {
  const thName = createMockElement("th", { className: "col-text", textContent: "Name" });
  const thSpark = createMockElement("th", { className: "col-text", attrs: { "data-no-copy": "" }, textContent: "Spark" });
  const thMean = createMockElement("th", {
    className: "col-num",
    attrs: { "data-type": "number" },
    children: [createMockElement("button", { className: "th-sort-btn", textContent: "Mean" })]
  });
  const headRow = createMockElement("tr", { children: [thName, thSpark, thMean] });
  const thead = createMockElement("thead", { children: [headRow] });

  const hiddenXpath = createMockElement("div", { hidden: true, textContent: "/hidden/xpath" });
  const row1 = createMockElement("tr", {
    children: [
      createMockElement("td", { children: [createMockElement("span", { textContent: "▸ Alpha" }), hiddenXpath] }),
      createMockElement("td", { attrs: { "data-copy": "" }, textContent: "Moving avg (5%): 120ms" }),
      createMockElement("td", { attrs: { "data-val": "1234.5" }, textContent: "1,234.5" })
    ]
  });
  const row2 = createMockElement("tr", {
    children: [
      createMockElement("td", { textContent: "Beta" }),
      createMockElement("td", { attrs: { "data-copy": "" }, textContent: "Spark text" }),
      createMockElement("td", { attrs: { "data-val": "" }, textContent: "—" })
    ]
  });
  const row3 = createMockElement("tr", {
    children: [
      createMockElement("td", { textContent: "Gamma" }),
      createMockElement("td", { attrs: { "data-copy": "" }, textContent: "Spark text" }),
      createMockElement("td", { attrs: { "data-val": "250" }, textContent: "250" })
    ]
  });
  const tbody = createMockElement("tbody", { children: [row1, row2, row3] });
  const table = createMockElement("table", { id: "t1", className: "js-static-sortable", children: [thead, tbody] });
  table.tHead = thead;
  table.tBodies = [tbody];

  let copiedMd = "";
  const { context, window, document } = createSandbox({ elementsById: { t1: table } });
  context.navigator.clipboard = { writeText(md) { copiedMd = md; return Promise.resolve(); } };

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/table-copy-markdown.js"), context);

  window.copyTableAsMarkdown("t1", null);
  assert.match(copiedMd, /\| Name \| Mean \|/);
  assert.match(copiedMd, /\| Alpha \| 1,234\.5 \|/);
  assert.doesNotMatch(copiedMd, /\/hidden\/xpath/);
  assert.doesNotMatch(copiedMd, /Moving avg/);
  assert.doesNotMatch(copiedMd, /▸/);

  // Sort ascending on Mean: 250 -> 1,234.5 -> missing ("—") at bottom
  const meanBtn = thMean.children[0];
  document.dispatchEvent({ type: "click", target: meanBtn });
  assert.deepEqual(tbody.rows.map((r) => r.cells[2].textContent), ["250", "1,234.5", "—"]);

  // Sort descending on Mean: 1,234.5 -> 250 -> missing ("—") still at bottom
  document.dispatchEvent({ type: "click", target: meanBtn });
  assert.deepEqual(tbody.rows.map((r) => r.cells[2].textContent), ["1,234.5", "250", "—"]);
});

test("dynamic-chart.js: normalizes series keys, rounds TZ fallback, escapes errors, and cancels stale container reuse races", async () => {
  const resolvers = new Map();
  const renderedTitles = [];
  const mockChart = {
    on() {},
    showLoading() {},
    hideLoading() {},
    setOption(opt) { if (opt && opt.title && opt.title.text) renderedTitles.push(opt.title.text); },
    dispatchAction() {},
    resize() {},
    dispose() { this._disposed = true; },
    isDisposed() { return Boolean(this._disposed); }
  };

  const { context, window } = createSandbox({
    location: { protocol: "https:", search: "", pathname: "/requests.html", hash: "" },
    XLT_META: {
      // 500 ms sub-second difference in startTimeMs must round cleanly to +02:00 (+7,200,000 ms), not +7,199,500 ms
      startTime: "2026-06-01 12:00:00 CEST",
      startTimeMs: Date.UTC(2026, 5, 1, 10, 0, 0, 500)
    },
    fetch(url) {
      return new Promise((resolve, reject) => {
        resolvers.set(url, { resolve, reject });
      });
    }
  });
  window.echarts = { init() { return mockChart; } };

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/dynamic-chart.js"), context);

  // Overlapping renders on the SAME reused container: first resolves late, second resolves first
  const stage = createMockElement("div");
  window.XltDynamicChart.render(stage, "charts/requests/Slow%20Api.json", "Slow Api");
  window.XltDynamicChart.render(stage, "charts/requests/Fast%20Api.json", "Fast Api");

  resolvers.get("charts/requests/Fast%20Api.json").resolve({
    ok: true,
    json: async () => [[Date.UTC(2026, 5, 1, 10, 0, 0), 100, 80, 120, 5]]
  });
  await new Promise((r) => setImmediate(r));
  assert.deepEqual(renderedTitles, ["Fast Api"]);

  // Now resolve the stale first request AND ensure it does NOT overwrite "Fast Api"
  resolvers.get("charts/requests/Slow%20Api.json").resolve({
    ok: true,
    json: async () => [[Date.UTC(2026, 5, 1, 10, 0, 0), 900, 800, 1000, 1]]
  });
  await new Promise((r) => setImmediate(r));
  assert.deepEqual(renderedTitles, ["Fast Api"]);

  // Error path escapes HTML in jsonUrl and error message
  const errStage = createMockElement("div");
  window.XltDynamicChart.render(errStage, "charts/requests/<img src=x>.json", "Bad");
  resolvers.get("charts/requests/<img src=x>.json").reject(new Error("<script>boom</script>"));
  await new Promise((r) => setImmediate(r));
  // Fallback script injection also fails on non-file protocol if no script runner executes onload -> trigger onerror
  const injectedScript = window.document.head.children.find((c) => c.tagName === "SCRIPT");
  if (injectedScript && typeof injectedScript.onerror === "function") {
    injectedScript.onerror();
    await new Promise((r) => setImmediate(r));
  }
  assert.doesNotMatch(errStage.innerHTML, /<img/);
  assert.doesNotMatch(errStage.innerHTML, /<script>/);
  assert.match(errStage.innerHTML, /&lt;img src=x&gt;/);
});

test("dynamic-chart.js: loads sharded batch JS bundles once, decodes delta timestamps, and avoids fetch() over https and file", async () => {
  const fetchCalls = [];
  const renderedOptions = [];
  const mockChart = {
    on() {},
    showLoading() {},
    hideLoading() {},
    setOption(opt) { if (opt && opt.series) renderedOptions.push(opt); },
    dispatchAction() {},
    resize() {},
    dispose() { this._disposed = true; },
    isDisposed() { return Boolean(this._disposed); }
  };

  const { context, window } = createSandbox({
    location: { protocol: "https:", search: "", pathname: "/requests.html", hash: "" },
    XLT_META: {
      reportGeneratorConfig: { timeZoneLabel: "UTC", timeZoneOffset: 0 }
    },
    fetch(url) {
      fetchCalls.push(url);
      return Promise.reject(new Error("fetch must not be called for sharded series"));
    }
  });
  window.echarts = { init() { return mockChart; } };

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/dynamic-chart.js"), context);

  const stageA = createMockElement("div");
  const stageB = createMockElement("div");

  // Two concurrent renders sharing the same shard URL must inject only ONE <script> tag
  window.XltDynamicChart.render(stageA, "charts/requests/Home%20Page.json", "Home Page", {
    shardUrl: "charts/series/requests-0.js"
  });
  window.XltDynamicChart.render(stageB, "charts/requests/Sub%20Second.json", "Sub Second", {
    shardUrl: "charts/series/requests-0.js"
  });

  const scripts = window.document.head.children.filter((c) => c.tagName === "SCRIPT");
  assert.equal(scripts.length, 1);
  assert.equal(scripts[0].src, "charts/series/requests-0.js");

  // Simulate shard script executing its batch registration callback and firing onload
  const t0 = Date.UTC(2026, 5, 1, 10, 0, 0);
  window.__xltRegisterChartSeriesBatch({
    "charts/requests/Home Page.json": {
      t0,
      s: 1000,
      d: [[0, 120, 80, 180, 5], [10, 140, 90, 210, 7]]
    },
    "charts/requests/Sub Second.json": {
      t0,
      s: 1,
      d: [[0, 50, 40, 60, 2], [250, 75, 65, 95, 3]]
    }
  });
  scripts[0].onload();
  await new Promise((r) => setImmediate(r));

  assert.equal(fetchCalls.length, 0);
  assert.equal(renderedOptions.length, 2);

  // Verify delta-second reconstruction (t0 and t0 + 10_000ms)
  const homeMeanSeries = JSON.parse(JSON.stringify(renderedOptions[0].series.find((s) => s.id === "xlt-s-mean").data));
  assert.deepEqual(homeMeanSeries, [[t0, 120], [t0 + 10_000, 140]]);

  // Verify delta-millisecond reconstruction (t0 and t0 + 250ms)
  const subSecMeanSeries = JSON.parse(JSON.stringify(renderedOptions[1].series.find((s) => s.id === "xlt-s-mean").data));
  assert.deepEqual(subSecMeanSeries, [[t0, 50], [t0 + 250, 75]]);

  // A subsequent render from the already-loaded shard injects NO additional script tag
  const stageC = createMockElement("div");
  window.XltDynamicChart.render(stageC, "charts/requests/Home%20Page.json", "Home Page", {
    shardUrl: "charts/series/requests-0.js"
  });
  await new Promise((r) => setImmediate(r));
  assert.equal(window.document.head.children.filter((c) => c.tagName === "SCRIPT").length, 0);
  assert.equal(renderedOptions.length, 3);
});

test("workbench.js: clicking a table row updates upper chart only; clicking trendline marks, updates upper chart, materializes lazy card, and scrolls", async () => {
  const scrollCalls = [];
  const topHeader = createMockElement("header", { className: "top-header", rect: { top: 0, bottom: 42, left: 0, right: 1280, width: 1280, height: 42 } });
  const streamHeader = createMockElement("div", { className: "stream-sticky-header", rect: { top: 42, bottom: 90, left: 0, right: 1280, width: 1280, height: 48 } });
  const wbName = createMockElement("div", { id: "wb-name" });
  const wbRoot = createMockElement("section", { id: "workbench-section", children: [wbName] });
  const wbStage = createMockElement("div", { id: "wb-stage" });
  const wbTabs = createMockElement("div", { id: "wb-tabs" });
  const wbCounter = createMockElement("span", { id: "wb-counter" });
  const thead = createMockElement("thead");
  const tbody = createMockElement("tbody");
  const tfoot = createMockElement("tfoot");
  const table = createMockElement("table", { id: "dir-table", children: [thead, tbody, tfoot] });
  table.tHead = thead;
  table.tBodies = [tbody];
  table.tFoot = tfoot;
  const dirRoot = createMockElement("section", { id: "directory-section", children: [table] });
  const streamGrid = createMockElement("div", { id: "stream-cards-grid" });
  const streamLoadBar = createMockElement("div", { id: "stream-load-bar" });
  const streamSentinel = createMockElement("div", { id: "stream-sentinel" });
  const streamRoot = createMockElement("section", { id: "stream-section", children: [streamHeader, streamGrid, streamLoadBar, streamSentinel] });

  // Keep dynamic innerHTML writes on streamRoot from wiping our mock child refs
  Object.defineProperty(streamRoot, "innerHTML", {
    get() { return this._html || ""; },
    set(v) { this._html = v; }
  });

  const elementsById = {
    "workbench-section": wbRoot,
    "stream-section": streamRoot,
    "directory-section": dirRoot,
    "wb-name": wbName,
    "wb-stage": wbStage,
    "wb-tabs": wbTabs,
    "wb-counter": wbCounter,
    "dir-table": table,
    "stream-cards-grid": streamGrid,
    "stream-load-bar": streamLoadBar,
    "stream-sentinel": streamSentinel
  };

  const { context, window } = createSandbox({
    XLT_META: { chartsGenerated: true, reportGeneratorConfig: { dynamicChartsEnabled: false } },
    elementsById,
    queryMap: {
      ".top-header": [topHeader]
    }
  });
  window.scrollY = 0;
  window.scrollTo = (opts) => {
    scrollCalls.push(opts);
    if (opts && typeof opts.top === "number") window.scrollY = opts.top;
    return Promise.resolve();
  };
  window.matchMedia = () => ({ matches: true });
  context.window.scrollY = 0;

  // Give each dynamically created stream card a deterministic document top based on its insertion index
  const origCreateEl = context.document.createElement.bind(context.document);
  let cardCount = 0;
  context.document.createElement = (tag) => {
    const el = origCreateEl(tag);
    if (tag === "article") {
      const idx = cardCount++;
      el.getBoundingClientRect = () => ({
        top: 1200 + idx * 500 - window.scrollY,
        bottom: 1680 + idx * 500 - window.scrollY,
        left: 0,
        right: 1200,
        width: 1200,
        height: 480
      });
    }
    return el;
  };
  // Track element innerHTML -> querySelector(".drawer-btn") and querySelector(".stream-card-body")
  const origCreateEl2 = context.document.createElement;
  context.document.createElement = (tag) => {
    const el = origCreateEl2(tag);
    const origQs = el.querySelector.bind(el);
    el.querySelector = (sel) => {
      const found = origQs(sel);
      if (found) return found;
      if (sel === ".drawer-btn") return createMockElement("button", { className: "drawer-btn" });
      if (sel === ".stream-card-body") return createMockElement("div", { className: "stream-card-body" });
      return null;
    };
    return el;
  };

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/workbench.js"), context);

  // Create 30 items (> initial stream batch size of 24) with non-empty sparklines
  const items = [];
  for (let i = 1; i <= 30; i++) {
    items.push({
      key: `Item${i}`,
      name: `Item ${i}`,
      count: 100 + i,
      mean: 50 + i,
      min: 10,
      max: 200,
      dev: 15,
      spark: [40, 50, 60, 55]
    });
  }

  window.XltWorkbench.init({
    entityLabel: "Request",
    items,
    columns: [
      { key: "name", label: "Name", type: "text", sortable: true },
      { key: "spark", label: "Trend", type: "spark", sortable: false },
      { key: "mean", label: "Mean", type: "num", sortable: true }
    ],
    tabs: [
      { key: "overview", label: "Overview", url: (it) => `charts/requests/${it.key}.webp` }
    ],
    defaultSort: { key: "mean", dir: "ascending" }
  });

  // Initial stream only materializes the first 24 cards
  assert.equal(streamGrid.children.length, 24);
  assert.equal(wbName.textContent, "Item 1");

  // 1) Clicking anywhere else in row #5 marks row #5 and updates upper workbench ONLY — zero scroll
  const row5 = tbody.rows.find((r) => r.getAttribute("data-key") === "Item5");
  assert.ok(row5, "Row for Item5 must exist");
  row5.dispatchEvent({ type: "click", stopPropagation() {} });
  assert.equal(wbName.textContent, "Item 5");
  assert.equal(row5.classList.contains("is-selected"), true);
  assert.equal(scrollCalls.length, 0, "Clicking non-trendline table cell must NOT scroll");

  // 2) Clicking trendline cell on row #28 marks row #28, updates upper workbench, materializes lazy cards through #28, AND scrolls!
  const row28 = tbody.rows.find((r) => r.getAttribute("data-key") === "Item28");
  assert.ok(row28, "Row for Item28 must exist");
  const sparkTd28 = row28.cells.find((td) => td.classList.contains("col-spark"));
  assert.ok(sparkTd28, "Trendline cell for Item28 must exist");
  assert.equal(sparkTd28.classList.contains("has-spark-jump"), true);
  assert.match(sparkTd28.innerHTML, /class="spark-jump-btn"/);

  let propagated = true;
  sparkTd28.dispatchEvent({ type: "click", stopPropagation() { propagated = false; } });
  await new Promise((r) => setImmediate(r));
  await new Promise((r) => setImmediate(r));

  assert.equal(propagated, false, "Trendline click must stop propagation to row handler");
  assert.equal(wbName.textContent, "Item 28");
  assert.equal(row28.classList.contains("is-selected"), true);
  assert.equal(row5.classList.contains("is-selected"), false);
  assert.equal(streamGrid.children.length, 28, "Lazy stream batches must materialize up through Item28");
  assert.ok(scrollCalls.length >= 1, "Trendline click must scroll down to matching stream card");
  const card28 = streamGrid.children.find((c) => c.getAttribute("data-stream-key") === "Item28");
  assert.ok(card28, "Stream card for Item28 must be mounted");
  assert.equal(card28.classList.contains("is-jump-target"), true, "Target stream card must receive jump highlight");
  // Expected top = (1200 + 27*500) - (42 + 48 + 14) = 14700 - 104 = 14596
  assert.equal(window.scrollY, 14596);
});

test("report-utils.js & overview-page.js: sanitizeRichHtml strips XSS payloads, renders ::markdown:: fallback, and copyTextToClipboard falls back on plain HTTP", async () => {
  const secVerdict = createMockElement("section", { id: "sec-verdict" });
  const secRating = createMockElement("section", { id: "sec-rating" });
  const secComment = createMockElement("section", { id: "sec-comment" });

  let execCopied = "";
  const { context, window, document } = createSandbox({
    XLT_META: { chartsGenerated: false },
    XLT_OVERVIEW: {
      scorecard: {
        present: true,
        result: "FAILED",
        points: 40,
        maxPoints: 100,
        pointsPercentage: 40,
        failedRules: [{ id: "checkout p95/sla", name: "Checkout SLA", value: "2100 ms", failsTest: true }]
      },
      rating: {
        score: "B",
        summary: "Solid run",
        evaluation: '<div class="markdown"><h3>Notes</h3><img src="x" onerror="alert(1)"/><script>window.pwn=1</script><a href="javascript:alert(2)">bad</a><a href="https://example.com/report" target="_blank">good</a></div>'
      },
      comments: [
        '::markdown::First paragraph with <tag> & symbols.\n\nSecond line',
        '<div onclick="evil()"><svg onload="evil()"></svg><strong>Safe bold</strong></div>'
      ],
      summary: { transactions: { count: 100 }, requests: { mean: 120 } }
    },
    elementsById: {
      "sec-verdict": secVerdict,
      "sec-rating": secRating,
      "sec-comment": secComment
    }
  });
  // Simulate plain HTTP (navigator.clipboard undefined) with execCommand("copy")
  delete context.navigator.clipboard;
  delete window.navigator.clipboard;
  document.execCommand = (cmd) => {
    if (cmd === "copy") {
      const ta = document.body.children.find((c) => c.tagName === "TEXTAREA");
      execCopied = ta ? ta.value : "";
      return true;
    }
    return false;
  };

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/overview-page.js"), context);
  document.dispatchEvent({ type: "DOMContentLoaded" });

  assert.doesNotMatch(secRating.innerHTML, /onerror|script|javascript:/i);
  assert.match(secRating.innerHTML, /<h3>Notes<\/h3>/);
  assert.match(secRating.innerHTML, /href="https:\/\/example\.com\/report"/);

  assert.doesNotMatch(secComment.innerHTML, /onclick|onload|<svg/i);
  assert.match(secComment.innerHTML, /<strong>Safe bold<\/strong>/);
  assert.match(secComment.innerHTML, /<p>First paragraph with &lt;tag&gt; &amp; symbols\.<\/p>/);

  assert.match(secVerdict.innerHTML, /scorecard\.html#rule-checkout%20p95%2Fsla/);

  const copiedOk = await window.XLT_UI.copyTextToClipboard("java.lang.RuntimeException: boom");
  assert.equal(copiedOk, true);
  assert.equal(execCopied, "java.lang.RuntimeException: boom");
});

test("external-page.js: honors chartsGenerated=false, preserves authored row order, and scans past n/a row-0 for numeric columns", () => {
  const kpiGrid = createMockElement("section", { id: "ext-kpi-grid" });
  const emptySec = createMockElement("section", { id: "ext-empty-section" });
  const contentSec = createMockElement("div", { id: "ext-sections-container" });

  const { context, document } = createSandbox({
    XLT_META: { chartsGenerated: false },
    XLT_EXTERNAL: {
      sections: [{
        headline: "CPU Metrics",
        tables: [{
          title: "Summary",
          headers: ["Statistic", "CPU %"],
          rows: [
            ["Minimum", "n/a"],
            ["Maximum", { value: 88.5, numeric: true }],
            ["Mean", { value: 41.2, numeric: true }]
          ]
        }],
        charts: [{ src: "charts/external/cpu.webp", title: "CPU" }]
      }]
    },
    elementsById: {
      "ext-kpi-grid": kpiGrid,
      "ext-empty-section": emptySec,
      "ext-sections-container": contentSec
    }
  });

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/external-page.js"), context);
  document.dispatchEvent({ type: "DOMContentLoaded" });

  assert.doesNotMatch(contentSec.innerHTML, /zoomable-chart/);
  assert.match(kpiGrid.innerHTML, /Chart generation disabled \(-noCharts\)/);

  const minIdx = contentSec.innerHTML.indexOf("Minimum");
  const maxIdx = contentSec.innerHTML.indexOf("Maximum");
  const meanIdx = contentSec.innerHTML.indexOf("Mean");
  assert.ok(minIdx > 0 && minIdx < maxIdx && maxIdx < meanIdx, "Authored row order Minimum -> Maximum -> Mean must be preserved");
  assert.match(contentSec.innerHTML, /data-col-idx="1" data-type="number"/);
});

test("comparison-workbench.js: empty filter shows 'No matching item', xlt-cmp-change updates pager, and neutralPolarity omits regressed/improved chips", () => {
  const wbName = createMockElement("span", { id: "wb-name" });
  const wbBadge = createMockElement("span", { id: "wb-badge" });
  const wbCounter = createMockElement("span", { id: "wb-counter" });
  const wbPrev = createMockElement("button", { id: "wb-prev" });
  const wbNext = createMockElement("button", { id: "wb-next" });
  const wbKpis = createMockElement("div", { id: "wb-kpis" });
  const wbTabs = createMockElement("div", { id: "wb-tabs" });
  const toolbar = createMockElement("div", { id: "cmp-table-controls" });
  const searchInput = createMockElement("input", { id: "dir-filter-input" });
  const thead = createMockElement("thead");
  const tbody = createMockElement("tbody");
  const tfoot = createMockElement("tfoot");
  const dirTable = createMockElement("table", { id: "dir-table", children: [thead, tbody, tfoot] });
  dirTable.tHead = thead;
  dirTable.tBodies = [tbody];
  dirTable.tFoot = tfoot;

  const { context, window } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "trend",
      defaultBaselineIdx: 0,
      defaultTargetIdx: 1,
      runs: [
        { idx: 0, name: "Run 1" },
        { idx: 1, name: "Run 2" },
        { idx: 2, name: "Run 3" }
      ],
      testReportConfig: { runtimePercentiles: ["95"] }
    },
    elementsById: {
      "wb-name": wbName,
      "wb-badge": wbBadge,
      "wb-counter": wbCounter,
      "wb-prev": wbPrev,
      "wb-next": wbNext,
      "wb-kpis": wbKpis,
      "wb-tabs": wbTabs,
      "cmp-table-controls": toolbar,
      "dir-filter-input": searchInput,
      "dir-table": dirTable
    },
    queryMap: {
      "#dir-table thead": [thead],
      "#dir-table tbody": [tbody],
      "#dir-table tfoot": [tfoot]
    }
  });

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-workbench.js"), context);

  window.XltComparisonWorkbench.init({
    badgeLabel: "VAL",
    valueUnit: "",
    showCounts: true,
    showErrors: false,
    neutralPolarity: true,
    items: [
      { key: "MetricA", name: "MetricA", runs: [{ count: 10, rate: 1, cph: 3600, mean: 50, min: 10, max: 90, percentiles: { "95": 80 } }, { count: 10, rate: 1, cph: 3600, mean: 55, min: 12, max: 95, percentiles: { "95": 85 } }, null] }
    ]
  });

  // Trend report defaults to Trend mode (neutralPolarity omits degrading/improving and volatile, keeps partial)
  assert.doesNotMatch(toolbar.innerHTML, /data-status-filter="degrading"/);
  assert.doesNotMatch(toolbar.innerHTML, /data-status-filter="improving"/);
  assert.doesNotMatch(toolbar.innerHTML, /data-status-filter="volatile"/);
  assert.match(toolbar.innerHTML, /data-status-filter="partial"/);
  assert.equal(wbName.textContent, "MetricA");

  // Switching to Compare A » B mode restores pairwise toolbar (neutralPolarity omits regressed/improved, keeps Unmatched/changed)
  window.XLT_CMP.setState({ mode: "compare" });
  assert.doesNotMatch(toolbar.innerHTML, /data-status-filter="regressed"/);
  assert.doesNotMatch(toolbar.innerHTML, /data-status-filter="improved"/);
  assert.match(toolbar.innerHTML, /data-status-filter="changed"/);

  // Filter that matches 0 rows must transition workbench to "No matching item" instead of keeping stale MetricA
  searchInput.value = "nonexistent_xyz";
  searchInput.dispatchEvent({ type: "input" });
  assert.equal(wbName.textContent, "No matching item");
  assert.equal(wbBadge.hidden, true);
});

test("comparison-nav.js: calcSeriesStats and renderSparklineSvg compute latest vs median, partial coverage, and SVG output", () => {
  const { context, window } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "trend",
      runs: [{ idx: 0, name: "R1" }, { idx: 1, name: "R2" }, { idx: 2, name: "R3" }, { idx: 3, name: "R4" }, { idx: 4, name: "R5" }]
    }
  });
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);
  const CMP = window.XLT_CMP;

  assert.equal(CMP.isTrendReport(), true);
  assert.equal(CMP.getState().mode, "trend");

  // Rising latency series -> latest worse than median
  const rising = CMP.calcSeriesStats([100, 110, 120, 135, 160], { polarity: "lower", minAbs: 10 });
  assert.equal(rising.presentCount, 5);
  assert.equal(rising.median, 120);
  assert.equal(rising.latest, 160);
  assert.equal(rising.latestClass, "delta-bad");
  assert.equal(rising.isDegrading, true);
  assert.equal(rising.isImproving, false);
  assert.equal(rising.isPartial, false);

  // Improving latency series -> latest faster than median
  const improving = CMP.calcSeriesStats([160, 150, 140, 130, 100], { polarity: "lower", minAbs: 10 });
  assert.equal(improving.latestClass, "delta-good");
  assert.equal(improving.isImproving, true);
  assert.equal(improving.isDegrading, false);

  // Partial coverage (null gap + missing latest)
  const partial = CMP.calcSeriesStats([100, null, 105, 102, null], { polarity: "lower", minAbs: 10 });
  assert.equal(partial.presentCount, 3);
  assert.equal(partial.isPartial, true);
  assert.equal(partial.hasLatest, false);

  // Sparkline SVG renders median reference, polyline, and latest dot
  const svg = CMP.renderSparklineSvg([100, 110, 120, 135, 160], { stats: rising, width: 112, height: 24, title: "Test spark" });
  assert.match(svg, /<svg class="cmp-sparkline is-bad"/);
  assert.match(svg, /class="cmp-spark-med"/);
  assert.match(svg, /class="cmp-spark-line"/);
  assert.match(svg, /class="cmp-spark-latest"/);
});

test("Phase 3 & 4 fixes: safeHref allowFile, sanitizeRichHtml DOM clobbering, zero-error HTTP KPI, +Inf sort, P50 dedup, negative Min-Max stack, regression classification", () => {
  // 1. safeHref blocks file: by default, permits when allowFile: true
  const utilSandbox = createSandbox();
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), utilSandbox.context);
  const UI = utilSandbox.window.XLT_UI;
  assert.equal(UI.safeHref("file:///C:/results/dump/index.html", ""), "");
  assert.equal(UI.safeHref("file:///C:/results/dump/index.html", "", { allowFile: true }), "file:///C:/results/dump/index.html");
  assert.equal(UI.safeHref("javascript:alert(1)", "", { allowFile: true }), "");

  // 2. sanitizeRichHtml strips id attributes and <plaintext>/<xmp> in both DOMParser and fallback regex modes
  const dirty = '<div id="sec-kpis" onclick="evil()">hi</div><plaintext>swallow';
  const cleaned = UI.sanitizeRichHtml(dirty);
  assert.doesNotMatch(cleaned, /id="sec-kpis"/i);
  assert.doesNotMatch(cleaned, /onclick=/i);
  assert.doesNotMatch(cleaned, /<plaintext/i);

  // 3. Negative Min-Max trajectory band uses stackStrategy: "all" and P50 dedup skips Median
  const { context: navCtx, window: navWin } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "trend",
      defaultBaselineIdx: 0,
      defaultTargetIdx: 1,
      runs: [{ idx: 0, name: "R1" }, { idx: 1, name: "R2" }],
      testReportConfig: { runtimePercentiles: ["50", "95"] }
    }
  });
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), navCtx);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), navCtx);
  navWin.XLT_CMP.setTrajectorySelection({ minmax: true, median: true });
  const traj = navWin.XLT_CMP.buildTrajectoryConfig({
    runs: [{ idx: 0, name: "R1" }, { idx: 1, name: "R2" }],
    runMetrics: [
      { min: -10, mean: 5, median: 4, max: 20, percentiles: { "50": 4, "95": 18 } },
      { min: -5, mean: 8, median: 7, max: 25, percentiles: { "50": 7, "95": 22 } }
    ],
    pcts: ["50", "95"],
    valueUnit: ""
  });
  const capturedOpt = traj.echartOption;
  const mmBase = capturedOpt.series.find((s) => s.name === "__min_base__");
  const mmBand = capturedOpt.series.find((s) => s.name === "Min–Max");
  assert.equal(mmBase.stackStrategy, "all");
  assert.equal(mmBand.stackStrategy, "all");
  assert.equal(capturedOpt.series.some((s) => s.name === "Median"), false);

  // 4. Healthy zero-error run renders "0" instead of "—" in Network HTTP Errors KPI
  const netKpis = createMockElement("div", { id: "net-kpis" });
  const netSub = createMockElement("div", { id: "net-subtitle" });
  const { context: netCtx } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "diff",
      defaultBaselineIdx: 0,
      defaultTargetIdx: 1,
      runs: [
        { idx: 0, name: "R1", hits: 1000, bytesSent: 5000, bytesReceived: 20000, durationSec: 60 },
        { idx: 1, name: "R2", hits: 1200, bytesSent: 6000, bytesReceived: 24000, durationSec: 60 }
      ]
    },
    XLT_NETWORK: {
      available: true,
      responseCodes: [{ code: "200", statusText: "OK", runs: [1000, 1200] }],
      requestMethods: [],
      contentTypes: [],
      hosts: []
    },
    elementsById: {
      "net-kpis": netKpis,
      "net-subtitle": netSub
    }
  });
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), netCtx);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), netCtx);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-pages.js"), netCtx);
  netCtx.window.XltComparisonPages.init("network");
  netCtx.document.dispatchEvent({ type: "DOMContentLoaded" });
  assert.match(netKpis.innerHTML, /HTTP Errors \(4xx\/5xx\)[\s\S]*?<span class="cmp-kpi-curr">0<\/span>/);
  assert.match(netKpis.innerHTML, /from 0/);

  // 5. Workbench regression status does not misclassify +400% latency spike with errors 2->1 as "improved"
  const wbElements = {
    "wb-name": createMockElement("span", { id: "wb-name" }),
    "wb-badge": createMockElement("span", { id: "wb-badge" }),
    "wb-counter": createMockElement("span", { id: "wb-counter" }),
    "wb-prev": createMockElement("button", { id: "wb-prev" }),
    "wb-next": createMockElement("button", { id: "wb-next" }),
    "wb-kpis": createMockElement("div", { id: "wb-kpis" }),
    "wb-tabs": createMockElement("div", { id: "wb-tabs" }),
    "cmp-table-controls": createMockElement("div", { id: "cmp-table-controls" }),
    "dir-filter-input": createMockElement("input", { id: "dir-filter-input" })
  };
  const wbThead = createMockElement("thead");
  const wbTbody = createMockElement("tbody");
  const wbTfoot = createMockElement("tfoot");
  const wbTable = createMockElement("table", { id: "dir-table", children: [wbThead, wbTbody, wbTfoot] });
  wbTable.tHead = wbThead;
  wbTable.tBodies = [wbTbody];
  wbTable.tFoot = wbTfoot;
  wbElements["dir-table"] = wbTable;
  const { context: wbCtx, window: wbWin } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "diff",
      defaultBaselineIdx: 0,
      defaultTargetIdx: 1,
      runs: [{ idx: 0, name: "R1" }, { idx: 1, name: "R2" }],
      testReportConfig: { runtimePercentiles: ["50", "95"] }
    },
    elementsById: wbElements,
    queryMap: { "#dir-table thead": [wbThead], "#dir-table tbody": [wbTbody], "#dir-table tfoot": [wbTfoot] }
  });
  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), wbCtx);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), wbCtx);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-workbench.js"), wbCtx);
  wbWin.XltComparisonWorkbench.init({
    badgeLabel: "REQ",
    items: [
      { key: "SlowSpike", name: "SlowSpike", runs: [{ count: 100, rate: 1, cph: 3600, errors: 2, mean: 100, median: 90, min: 10, max: 200, percentiles: { "50": 90, "95": 180 } }, { count: 100, rate: 1, cph: 3600, errors: 1, mean: 500, median: 450, min: 10, max: 900, percentiles: { "50": 450, "95": 800 } }] }
    ]
  });
  assert.doesNotMatch(wbThead.innerHTML, />Median</);
  const regBtn = wbElements["cmp-table-controls"].querySelector('[data-status-filter="regressed"]');
  if (regBtn) {
    assert.match(regBtn.textContent || "", /\(1\)/);
  }
});

test("chart-lightbox.js & workbench.js: lightbox follows exact workbench order, includes all items past lazy batch, and stays synced", () => {
  const wbSection = createMockElement("section", { id: "workbench-section", className: "chart-workbench" });
  const wbName = createMockElement("span", { id: "wb-name" });
  const wbCounter = createMockElement("span", { id: "wb-counter" });
  const wbPrev = createMockElement("button", { id: "wb-prev" });
  const wbNext = createMockElement("button", { id: "wb-next" });
  const wbStage = createMockElement("div", { id: "wb-stage" });
  const wbTabs = createMockElement("div", { id: "wb-tabs" });
  const wbFootnote = createMockElement("footer", { id: "wb-footnote" });
  const wbBody = createMockElement("div", { id: "wb-body", children: [wbTabs, wbStage, wbFootnote] });
  wbSection.appendChild(wbName);
  wbSection.appendChild(wbBody);

  const thead = createMockElement("thead");
  const tbody = createMockElement("tbody");
  const tfoot = createMockElement("tfoot");
  const dirTable = createMockElement("table", { id: "dir-table", children: [thead, tbody, tfoot] });
  dirTable.tHead = thead;
  dirTable.tBodies = [tbody];
  dirTable.tFoot = tfoot;
  const dirSection = createMockElement("section", { id: "directory-section", children: [dirTable] });

  const streamGrid = createMockElement("div", { id: "stream-cards-grid", className: "stream-grid" });
  const streamSection = createMockElement("section", { id: "stream-section", children: [streamGrid] });

  const docListeners = new Map();
  const elementsById = {
    "workbench-section": wbSection,
    "wb-name": wbName,
    "wb-counter": wbCounter,
    "wb-prev": wbPrev,
    "wb-next": wbNext,
    "wb-stage": wbStage,
    "wb-tabs": wbTabs,
    "wb-footnote": wbFootnote,
    "wb-body": wbBody,
    "dir-table": dirTable,
    "directory-section": dirSection,
    "stream-section": streamSection,
    "stream-cards-grid": streamGrid
  };

  const { context, window, document } = createSandbox({
    elementsById,
    XLT_META: { chartsGenerated: true }
  });

  document.addEventListener = (type, fn) => {
    if (!docListeners.has(type)) docListeners.set(type, []);
    docListeners.get(type).push(fn);
  };
  document.dispatchEvent = (evt) => {
    for (const fn of (docListeners.get(evt.type) || [])) fn(evt);
  };
  window.HTMLDialogElement = function HTMLDialogElement() {};
  window.HTMLDialogElement.prototype = { closedBy: "any" };
  context.HTMLDialogElement = window.HTMLDialogElement;

  // Build mock dialog children & img inside wbStage when innerHTML is assigned
  const origCreate = document.createElement.bind(document);
  document.createElement = (tag) => {
    const el = origCreate(tag);
    if (String(tag).toLowerCase() === "dialog") {
      el.open = false;
      el.showModal = () => { el.open = true; };
      el.close = () => { el.open = false; el.dispatchEvent({ type: "close" }); };
      const lbImg = createMockElement("img", { id: "xlt-lightbox-img" });
      const lbTitle = createMockElement("h2", { id: "xlt-lightbox-title" });
      const lbCounter = createMockElement("span", { id: "xlt-lightbox-counter" });
      const lbPrev = createMockElement("button", { id: "xlt-lb-prev" });
      const lbNext = createMockElement("button", { id: "xlt-lb-next" });
      const origQs = el.querySelector.bind(el);
      el.querySelector = (sel) => {
        if (sel === "#xlt-lightbox-img") return lbImg;
        if (sel === "#xlt-lightbox-title") return lbTitle;
        if (sel === "#xlt-lightbox-counter") return lbCounter;
        if (sel === "#xlt-lb-prev") return lbPrev;
        if (sel === "#xlt-lb-next") return lbNext;
        return origQs(sel);
      };
    } else if (String(tag).toLowerCase() === "article") {
      const cardBody = createMockElement("div", { className: "stream-card-body" });
      let bodyImg = null;
      Object.defineProperty(cardBody, "innerHTML", {
        get() { return this._html || ""; },
        set(v) {
          this._html = String(v);
          cardBody.children = [];
          const mSrc = this._html.match(/src="([^"]+)"/);
          const mTitle = this._html.match(/data-chart-title="([^"]+)"/);
          if (mSrc) {
            bodyImg = createMockElement("img", {
              className: "zoomable-chart",
              attrs: { src: mSrc[1], "data-chart-title": mTitle ? mTitle[1] : "" }
            });
            bodyImg.src = mSrc[1];
            bodyImg.complete = true;
            cardBody.appendChild(bodyImg);
          }
        }
      });
      el.appendChild(cardBody);
      const origQs = el.querySelector.bind(el);
      el.querySelector = (sel) => (sel === ".stream-card-body" ? cardBody : origQs(sel));
    } else {
      const origQs = el.querySelector.bind(el);
      el.querySelector = (sel) => {
        const found = origQs(sel);
        if (found) return found;
        if (sel === ".drawer-btn") return createMockElement("button", { className: "drawer-btn" });
        return null;
      };
    }
    return el;
  };

  Object.defineProperty(wbStage, "innerHTML", {
    get() { return this._html || ""; },
    set(v) {
      this._html = String(v);
      wbStage.children = [];
      const mSrc = this._html.match(/src="([^"]+)"/);
      const mTitle = this._html.match(/data-chart-title="([^"]+)"/);
      if (mSrc) {
        const img = createMockElement("img", {
          className: "zoomable-chart",
          attrs: { src: mSrc[1], "data-chart-title": mTitle ? mTitle[1] : "" }
        });
        img.src = mSrc[1];
        img.complete = true;
        wbStage.appendChild(img);
      }
    }
  });

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/chart-lightbox.js"), context);
  vm.runInContext(readScript("config/testreport-modern/js/workbench.js"), context);

  // 1 Summary aggregate + 38 Actions (matching user report: 4th of 38, exceeding 24 lazy batch)
  const items = [
    { key: "__ALL__", name: "All Actions", isAggregate: true, count: 1000, mean: 100, min: 10, max: 500, dev: 20 }
  ];
  for (let i = 1; i <= 38; i++) {
    const num = String(i).padStart(2, "0");
    items.push({
      key: `Act_${num}`,
      name: `Action_${num}`,
      count: 100 + i,
      mean: 50 + i,
      min: 10,
      max: 200,
      dev: 15
    });
  }

  window.XltWorkbench.init({
    entityLabel: "Action",
    items,
    columns: [
      { key: "name", label: "Name", type: "text", sortable: true },
      { key: "mean", label: "Mean", type: "num", sortable: true }
    ],
    tabs: [
      { key: "overview", label: "Overview", url: (it) => `charts/actions/${it.key}.webp` },
      { key: "average", label: "Moving Averages", url: (it) => `charts/actions/${it.key}_Average.webp` }
    ],
    defaultSort: { key: "name", dir: "ascending" }
  });

  // Select 4th action of 38 in top workbench
  for (let s = 0; s < 4; s++) {
    wbNext.dispatchEvent({ type: "click" });
  }
  assert.equal(wbName.textContent, "Action_04");
  assert.equal(wbCounter.textContent, "Action 4 of 38");

  // Click the enlarged workbench chart image
  const stageImg = wbStage.querySelector("img.zoomable-chart");
  assert.ok(stageImg, "Workbench stage image must exist");
  document.dispatchEvent({ type: "click", target: stageImg });

  const dlg = document.body.children.find((c) => c.id === "xlt-chart-lightbox");
  assert.ok(dlg && dlg.open, "Lightbox dialog must open");
  const lbImg = dlg.querySelector("#xlt-lightbox-img");
  const lbTitle = dlg.querySelector("#xlt-lightbox-title");
  const lbCounter = dlg.querySelector("#xlt-lightbox-counter");
  const lbNext = dlg.querySelector("#xlt-lb-next");
  const lbPrev = dlg.querySelector("#xlt-lb-prev");

  // Must start on Action_04 ("Action 4 of 38"), NOT 1/25!
  assert.equal(lbTitle.textContent, "Action_04 — Overview");
  assert.equal(lbCounter.textContent, "Action 4 of 38");
  assert.equal(lbImg.src, "charts/actions/Act_04.webp");

  // Stepping Next goes cleanly to Action_05 and syncs the top workbench!
  lbNext.dispatchEvent({ type: "click" });
  assert.equal(lbTitle.textContent, "Action_05 — Overview");
  assert.equal(lbCounter.textContent, "Action 5 of 38");
  assert.equal(wbName.textContent, "Action_05");
  assert.equal(wbCounter.textContent, "Action 5 of 38");

  // Stepping Prev returns to Action_04 and syncs the top workbench
  lbPrev.dispatchEvent({ type: "click" });
  assert.equal(lbTitle.textContent, "Action_04 — Overview");
  assert.equal(wbName.textContent, "Action_04");

  // Stepping forward 34 times reaches Action_38 (well past the 24-card lazy stream batch)
  for (let k = 0; k < 34; k++) {
    lbNext.dispatchEvent({ type: "click" });
  }
  assert.equal(lbTitle.textContent, "Action_38 — Overview");
  assert.equal(lbCounter.textContent, "Action 38 of 38");
  assert.equal(wbName.textContent, "Action_38");
  dlg.close();

  // Clicking stream card #2 (Action_02) opens on Action_02 without duplicating wb-stage at index 0
  const card2 = streamGrid.children.find((c) => c.getAttribute("data-stream-key") === "Act_02");
  assert.ok(card2, "Stream card for Act_02 must exist");
  const card2Img = card2.querySelector(".stream-card-body").querySelector("img.zoomable-chart");
  assert.ok(card2Img, "Stream card image must exist");
  document.dispatchEvent({ type: "click", target: card2Img });
  assert.equal(lbTitle.textContent, "Action_02 — Overview");
  assert.equal(lbCounter.textContent, "Action 2 of 38");
  lbNext.dispatchEvent({ type: "click" });
  assert.equal(lbTitle.textContent, "Action_03 — Overview");
  assert.equal(lbCounter.textContent, "Action 3 of 38");
});

test("comparison-dynamic-chart.js & comparison-workbench.js: self-contained diff overlay loads per-run shards, supports Overlay/Delta/Smooth/Progress, and hides on trend", async () => {
  const wbSection = createMockElement("section", { id: "workbench-section" });
  const wbBody = createMockElement("div", { id: "wb-body" });
  const wbName = createMockElement("span", { id: "wb-name" });
  const wbBadge = createMockElement("span", { id: "wb-badge" });
  const wbCounter = createMockElement("span", { id: "wb-counter" });
  const wbPrev = createMockElement("button", { id: "wb-prev" });
  const wbNext = createMockElement("button", { id: "wb-next" });
  const wbKpis = createMockElement("div", { id: "wb-kpis" });
  const wbTabs = createMockElement("div", { id: "wb-tabs" });
  const wbStage = createMockElement("div", { id: "wb-stage" });
  const ovBarEl = createMockElement("div", { id: "wb-overlay-controls" });
  const ovSummaryEl = createMockElement("div", { id: "wb-overlay-summary" });
  const ovStatusEl = createMockElement("span", { id: "wb-overlay-status" });
  // Parse <button ...> tags from innerHTML into mock child elements so toolbar/tab queries & clicks work
  const attachButtonHtmlParser = (hostEl) => {
    let raw = "";
    Object.defineProperty(hostEl, "innerHTML", {
      get() { return raw; },
      set(html) {
        raw = String(html || "");
        hostEl.children = [];
        const re = /<button\b([^>]*)>/gi;
        let m;
        while ((m = re.exec(raw)) !== null) {
          const attrStr = m[1];
          const attrs = {};
          const attrRe = /([a-zA-Z0-9_-]+)(?:="([^"]*)")?/g;
          let am;
          while ((am = attrRe.exec(attrStr)) !== null) {
            attrs[am[1]] = am[2] !== undefined ? am[2] : "";
          }
          hostEl.appendChild(createMockElement("button", { className: attrs.class || "", attrs }));
        }
      }
    });
  };
  attachButtonHtmlParser(wbTabs);
  attachButtonHtmlParser(ovBarEl);
  wbBody.appendChild(ovBarEl);
  wbBody.appendChild(ovSummaryEl);
  wbBody.appendChild(ovStatusEl);
  wbBody.appendChild(wbStage);
  wbSection.appendChild(wbBody);

  const toolbar = createMockElement("div", { id: "cmp-table-controls" });
  const searchInput = createMockElement("input", { id: "dir-filter-input" });
  const thead = createMockElement("thead");
  const tbody = createMockElement("tbody");
  const tfoot = createMockElement("tfoot");
  const dirTable = createMockElement("table", { id: "dir-table", children: [thead, tbody, tfoot] });
  dirTable.tHead = thead;
  dirTable.tBodies = [tbody];
  dirTable.tFoot = tfoot;

  let shardLoads = [];
  let lastChartOpt = null;
  let chartInitCount = 0;
  let chartDisposeCount = 0;

  const { context, window, document } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "diff",
      defaultBaselineIdx: 0,
      defaultTargetIdx: 1,
      capabilities: { hasTimeSeries: true },
      runs: [
        { idx: 0, name: "BaselineRun", startTime: "2026-09-24 08:00:00 UTC", startTimeMs: 1790236800000, durationSec: 120 },
        { idx: 1, name: "TargetRun", startTime: "2026-09-25 10:00:00 UTC", startTimeMs: 1790330400000, durationSec: 120 }
      ],
      testReportConfig: { runtimePercentiles: ["50", "95"] }
    },
    elementsById: {
      "workbench-section": wbSection,
      "wb-body": wbBody,
      "wb-name": wbName,
      "wb-badge": wbBadge,
      "wb-counter": wbCounter,
      "wb-prev": wbPrev,
      "wb-next": wbNext,
      "wb-kpis": wbKpis,
      "wb-tabs": wbTabs,
      "wb-stage": wbStage,
      "wb-overlay-controls": ovBarEl,
      "wb-overlay-summary": ovSummaryEl,
      "wb-overlay-status": ovStatusEl,
      "cmp-table-controls": toolbar,
      "dir-filter-input": searchInput,
      "dir-table": dirTable
    },
    queryMap: {
      "#dir-table thead": [thead],
      "#dir-table tbody": [tbody],
      "#dir-table tfoot": [tfoot]
    }
  });

  // Mock ECharts 6 instance
  window.echarts = {
    init() {
      chartInitCount++;
      let disposed = false;
      const handlers = Object.create(null);
      return {
        isDisposed: () => disposed,
        dispose() { disposed = true; chartDisposeCount++; },
        clear() {},
        resize() {},
        showLoading() {},
        hideLoading() {},
        on(ev, fn) { handlers[ev] = fn; },
        dispatchAction() {},
        getOption: () => lastChartOpt,
        setOption(opt) { lastChartOpt = opt; }
      };
    }
  };
  context.echarts = window.echarts;

  // Intercept dynamic <script> shard loading and deliver self-contained compact batches
  const origAppend = document.head.appendChild.bind(document.head);
  document.head.appendChild = (node) => {
    origAppend(node);
    if (node.tagName === "SCRIPT" && node.src) {
      shardLoads.push(node.src);
      queueMicrotask(() => {
        if (node.src === "charts/series/r0-transactions-0.js") {
          window.__xltRegisterComparisonSeriesBatch(0, {
            "charts/transactions/Checkout.json": {
              t0: 1790236800000,
              s: 1000,
              d: [[0, 100, 80, 140, 2], [30, 110, 90, 150, 2.5], [30, 105, 85, 145, 2.4], [30, 120, 95, 160, 2.2]]
            },
            "charts/transactions/OnlyA.json": {
              t0: 1790236800000,
              s: 1000,
              d: [[0, 90, 70, 120, 1], [60, 95, 75, 130, 1.2]]
            }
          });
          node.onload && node.onload();
        } else if (node.src === "charts/series/r1-transactions-0.js") {
          window.__xltRegisterComparisonSeriesBatch(1, {
            "charts/transactions/Checkout.json": {
              t0: 1790330400000,
              s: 1000,
              d: [[0, 130, 100, 190, 2.1], [30, 160, 120, 240, 2.6], [30, 180, 130, 260, 2.3], [30, 175, 125, 255, 2.2]]
            }
          });
          node.onload && node.onload();
        } else {
          node.onerror && node.onerror();
        }
      });
    }
    return node;
  };

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-dynamic-chart.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-workbench.js"), context);

  window.XltComparisonWorkbench.init({
    badgeLabel: "TX",
    valueUnit: "ms",
    showErrors: true,
    items: [
      {
        key: "Checkout",
        name: "Checkout",
        seriesKey: "charts/transactions/Checkout.json",
        runs: [
          { count: 100, rate: 2.2, cph: 7920, errors: 0, mean: 109, min: 80, max: 160, percentiles: { "50": 105, "95": 150 }, seriesShard: "charts/series/r0-transactions-0.js" },
          { count: 105, rate: 2.3, cph: 8280, errors: 0, mean: 161, min: 100, max: 260, percentiles: { "50": 160, "95": 240 }, seriesShard: "charts/series/r1-transactions-0.js" }
        ]
      },
      {
        key: "OnlyA",
        name: "OnlyA",
        seriesKey: "charts/transactions/OnlyA.json",
        runs: [
          { count: 50, rate: 1.1, cph: 3960, errors: 0, mean: 92, min: 70, max: 130, percentiles: { "50": 90, "95": 120 }, seriesShard: "charts/series/r0-transactions-0.js" },
          null
        ]
      }
    ]
  });

  // Flush microtasks for async shard loading
  await new Promise((r) => setTimeout(r, 10));

  // Timeline Overlay tab must be present and active by default on diff reports with series data
  assert.match(wbTabs.innerHTML, /data-wb-tab="timeline"/);
  assert.deepEqual(shardLoads.sort(), [
    "charts/series/r0-transactions-0.js",
    "charts/series/r1-transactions-0.js"
  ]);
  assert.ok(lastChartOpt && lastChartOpt.series.length === 2, "Expected Baseline A and Target B mean lines in Overlay mode");
  assert.equal(lastChartOpt.xAxis.name, "Elapsed Time");

  // Tooltip formatter pairs A & B at elapsed offset and shows Δ (B − A)
  const tipHtml = lastChartOpt.tooltip.formatter([{ value: [30, 160] }]);
  assert.match(tipHtml, /Elapsed \+00:30/);
  assert.match(tipHtml, /Baseline \(A\) Mean/);
  assert.match(tipHtml, /Target \(B\) Mean/);
  assert.match(tipHtml, /Δ \(B − A\)/);

  // Live window summary strip populated
  const summaryEl = wbBody.children.find((c) => c.id === "wb-overlay-summary");
  assert.ok(summaryEl && !summaryEl.hidden, "Expected overlay window summary strip to be visible");
  assert.match(summaryEl.innerHTML, /Window Mean/);
  assert.match(summaryEl.innerHTML, /Peak Slowdown/);

  // Switch to Delta (B - A) mode and Smooth + 0-100% progress alignment
  const ovBar = wbBody.children.find((c) => c.id === "wb-overlay-controls");
  assert.ok(ovBar && !ovBar.hidden, "Expected overlay toolbar to be visible");
  const deltaBtn = ovBar.querySelector('[data-ov-view="delta"]');
  const smoothBtn = ovBar.querySelector('[data-ov-layer="smooth"]');
  const progBtn = ovBar.querySelector('[data-ov-align="progress"]');
  assert.ok(deltaBtn && smoothBtn && progBtn);

  const clickInContainer = (container, btn) => {
    container.dispatchEvent({ type: "click", target: btn });
  };

  deltaBtn.dispatchEvent({ type: "click" });
  clickInContainer(ovBar, deltaBtn);
  assert.equal(lastChartOpt.series.some((s) => s.id === "cmp-delta-pos" && s.lineStyle.color === "#dc2626"), true, "Expected positive slowdown delta series in red");
  assert.equal(lastChartOpt.series.some((s) => s.id === "cmp-delta-neg" && s.lineStyle.color === "#16a34a"), true, "Expected negative speedup delta series in green");

  clickInContainer(ovBar, smoothBtn);
  assert.equal(lastChartOpt.series.some((s) => s.id === "cmp-delta-raw"), true);

  clickInContainer(ovBar, progBtn);
  assert.equal(lastChartOpt.xAxis.name, "Run Progress [%]");

  // Switching to item with only Run A data gracefully disables Delta button via aria-disabled="true"
  wbNext.dispatchEvent({ type: "click" });
  await new Promise((r) => setTimeout(r, 10));
  assert.equal(wbName.textContent, "OnlyA");
  // Shard 0 was already loaded, so no duplicate script load
  assert.equal(shardLoads.length, 2);
  const deltaBtnAfter = ovBar.querySelector('[data-ov-view="delta"]');
  assert.equal(deltaBtnAfter.getAttribute("aria-disabled"), "true");

  // Switching away from Timeline Overlay to Latency Profile disposes overlay chart cleanly
  const profileTab = wbTabs.querySelector('[data-wb-tab="profile"]');
  assert.ok(profileTab);
  const prevDisposes = chartDisposeCount;
  clickInContainer(wbTabs, profileTab);
  assert.ok(chartDisposeCount > prevDisposes, "Expected overlay ECharts instance to dispose when switching to Latency Profile");
  assert.equal(ovBar.hidden, true);
  assert.equal(lastChartOpt.series[0].type, "bar");

  // Overview 2x2 Telemetry Grid renders all 4 synced panels (Users, Req/s, Runtime, Tx Errors) + fallback for older reports
  const connectedGroups = [];
  const optsByContainer = new Map();
  const prevInit = window.echarts.init;
  window.echarts.connect = (grp) => { connectedGroups.push(grp); };
  window.echarts.init = (dom) => {
    const inst = prevInit(dom);
    const origSet = inst.setOption.bind(inst);
    inst.setOption = (opt) => {
      optsByContainer.set(dom.id, opt);
      origSet(opt);
    };
    return inst;
  };
  const gridPanels = {
    users: createMockElement("div", { id: "chart-ov-users" }),
    rps: createMockElement("div", { id: "chart-ov-rps" }),
    runtime: createMockElement("div", { id: "chart-ov-runtime" }),
    errors: createMockElement("div", { id: "chart-ov-errors" })
  };
  const gridBar = createMockElement("div", { id: "cmp-ov-grid-bar" });
  attachButtonHtmlParser(gridBar);
  window.XltComparisonDynamicChart._setPrefs({ viewMode: "overlay", alignMode: "elapsed", showSmooth: false });

  // 1) With full concurrentUsers column (index 10)
  window.XltComparisonDynamicChart.renderOverviewGrid({
    baseIdx: 0,
    targetIdx: 1,
    baseRun: { name: "BaselineRun", startTime: "2026-09-24 08:00:00 UTC", startTimeMs: 1790236800000, durationSec: 120, maxConcurrentUsers: 45 },
    targetRun: { name: "TargetRun", startTime: "2026-09-25 10:00:00 UTC", startTimeMs: 1790330400000, durationSec: 120, maxConcurrentUsers: 50 },
    tsA: { interval: 60, hasConcurrentUsers: true, rows: [[0, 190, 1.5, 0.0, 80, 3.0, 0.0, 25, 12.0, 0.0, 30], [60, 210, 2.0, 0.05, 95, 3.5, 0.05, 30, 15.0, 0.0, 45]] },
    tsB: { interval: 60, hasConcurrentUsers: true, rows: [[0, 240, 1.6, 0.0, 90, 3.1, 0.0, 28, 13.0, 0.0, 35], [60, 280, 2.1, 0.15, 105, 3.6, 0.10, 34, 16.0, 0.0, 50]] },
    panels: gridPanels,
    toolbarEl: gridBar
  });
  assert.equal(connectedGroups.includes("xlt-cmp-overview-grid"), true, "Expected echarts.connect to sync all 4 overview charts");
  assert.equal(optsByContainer.get("chart-ov-users").series.length, 2);
  assert.equal(optsByContainer.get("chart-ov-rps").series.length, 2);
  assert.equal(optsByContainer.get("chart-ov-runtime").series.length, 2);
  assert.equal(optsByContainer.get("chart-ov-errors").series.length, 2);

  // Switch grid to Delta mode: Req/s (higher=good) uses green for gt:0 while Runtime (lower=good) uses red for gt:0
  const gridDeltaBtn = gridBar.querySelector('[data-ovg-view="delta"]');
  assert.ok(gridDeltaBtn);
  clickInContainer(gridBar, gridDeltaBtn);
  assert.equal(optsByContainer.get("chart-ov-rps").series.find((s) => s.id === "ovg-delta-pos").lineStyle.color, "#16a34a");
  assert.equal(optsByContainer.get("chart-ov-runtime").series.find((s) => s.id === "ovg-delta-pos").lineStyle.color, "#dc2626");

  // 2) Legacy reports without concurrentUsers column fall back to Peak/Configured Users bar chart
  window.XltComparisonDynamicChart._setPrefs({ viewMode: "overlay" });
  window.XltComparisonDynamicChart.renderOverviewGrid({
    baseIdx: 0,
    targetIdx: 1,
    baseRun: { name: "BaselineRun", startTimeMs: 1790236800000, durationSec: 120, maxConcurrentUsers: 45 },
    targetRun: { name: "TargetRun", startTimeMs: 1790330400000, durationSec: 120, maxConcurrentUsers: 50 },
    tsA: { interval: 60, rows: [[0, 190, 1.5, 0.0, 80, 3.0, 0.0, 25, 12.0, 0.0]] },
    tsB: { interval: 60, rows: [[0, 240, 1.6, 0.0, 90, 3.1, 0.0, 28, 13.0, 0.0]] },
    panels: gridPanels,
    toolbarEl: gridBar
  });
  assert.equal(optsByContainer.get("chart-ov-users").series[0].type, "bar");

  // Values-only viewMode ("values"): persists state, omits pill, and colors target number semantically
  window.XLT_CMP.setState({ viewMode: "values" }, true);
  assert.equal(window.XLT_CMP.getState().viewMode, "values");
  const slowCell = window.XLT_CMP.buildComparisonCellData(
    window.XLT_CMP.calcDelta(100, 150),
    (n) => String(Math.round(n)),
    "ms",
    "lower",
    "values"
  );
  assert.match(slowCell.html, /cmp-cell-values/);
  assert.match(slowCell.html, /cmp-cell-target delta-bad">150 ms</);
  assert.doesNotMatch(slowCell.html, /cmp-delta-pill/);
  const fastCell = window.XLT_CMP.buildComparisonCellData(
    window.XLT_CMP.calcDelta(150, 100),
    (n) => String(Math.round(n)),
    "ms",
    "lower",
    "values"
  );
  assert.match(fastCell.html, /cmp-cell-target delta-good">100 ms</);
});

test("comparison-overview.js: aligns Overview KPI cards 1-to-1 with standard report (4 cards, matching naming)", () => {
  const secRuns = createMockElement("section", { id: "sec-runs-compare" });
  const secKpis = createMockElement("section", { id: "sec-kpis" });
  const secTrend = createMockElement("section", { id: "sec-trend" });
  const secDiffTel = createMockElement("section", { id: "sec-diff-telemetry" });
  const regList = createMockElement("ul", { id: "cmp-regressions-list" });
  const impList = createMockElement("ul", { id: "cmp-improvements-list" });
  const regCnt = createMockElement("span", { id: "cmp-regressions-count" });
  const impCnt = createMockElement("span", { id: "cmp-improvements-count" });

  const { context, document } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "diff",
      defaultBaselineIdx: 0,
      defaultTargetIdx: 1,
      testReportConfig: { runtimePercentiles: ["50", "95", "99"] },
      capabilities: { hasCounts: true },
      runs: [
        {
          idx: 0,
          name: "RunA",
          durationSec: 4798,
          bytesSent: 2476921825,
          bytesReceived: 17311094153,
          hits: 1790844,
          summary: {
            transactions: { count: 50015, rate: 10.426, cph: 37535, errors: 414, errPct: 0.828, mean: 43093, percentiles: { p50: 27730, p95: 149850 } },
            requests: { count: 1790844, rate: 373.326, errors: 0, errPct: 0.0, mean: 134, max: 6874, percentiles: { p50: 90, p95: 320, p99: 510 } }
          }
        },
        {
          idx: 1,
          name: "RunB",
          durationSec: 4500,
          bytesSent: 4989714512,
          bytesReceived: 34621169785,
          hits: 3612952,
          summary: {
            transactions: { count: 100001, rate: 22.222, cph: 80001, errors: 576, errPct: 0.576, mean: 43305, percentiles: { p50: 27990, p95: 150140 } },
            requests: { count: 3612952, rate: 802.878, errors: 0, errPct: 0.0, mean: 135, max: 13494, percentiles: { p50: 90, p95: 320, p99: 490 } }
          }
        }
      ]
    },
    XLT_OVERVIEW: { transactions: [], actions: [], requests: [], timeSeries: [] },
    elementsById: {
      "sec-runs-compare": secRuns,
      "sec-kpis": secKpis,
      "sec-trend": secTrend,
      "sec-diff-telemetry": secDiffTel,
      "cmp-regressions-list": regList,
      "cmp-improvements-list": impList,
      "cmp-regressions-count": regCnt,
      "cmp-improvements-count": impCnt
    }
  });

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-overview.js"), context);
  document.dispatchEvent({ type: "DOMContentLoaded" });

  const labels = Array.from(secKpis.innerHTML.matchAll(/<span class="kpi-label">([^<]+)<\/span>/g)).map((m) => m[1]);
  assert.deepEqual(labels, [
    "Total Transactions",
    "Request Runtime Mean",
    "Reliability",
    "Data Transferred"
  ]);
  assert.doesNotMatch(secKpis.innerHTML, /Transaction Mean|Transaction P95|Transaction Rate|Request Throughput|Transaction Errors/);
  assert.match(secKpis.innerHTML, /100,001 tx/);
  assert.match(secKpis.innerHTML, /135 ms/);
  assert.match(secKpis.innerHTML, /576 <span class="cmp-kpi-unit-muted">Errors<\/span>/);
  assert.match(secKpis.innerHTML, /36\.9 GB/);
  assert.match(secKpis.innerHTML, /from 18\.4 GB/);
});

test("comparison-nav.js: mountComparisonTableHelpTip attaches tailored (i) popover to comparison card headers", () => {
  const badge = createMockElement("span", { id: "dir-visible-count", className: "badge-tag", textContent: "38 shown" });
  const heading = createMockElement("span", { textContent: "Actions Comparison" });
  const cardTitle = createMockElement("div", { className: "card-title", children: [heading, badge] });
  const cardHeader = createMockElement("div", { className: "card-header", children: [cardTitle] });
  const toolbar = createMockElement("div", { id: "cmp-table-controls", className: "cmp-toolbar" });
  const card = createMockElement("section", { id: "directory-section", className: "card", children: [cardHeader, toolbar] });
  toolbar.closest = (sel) => (sel.includes("card") ? card : null);
  card.querySelector = (sel) => (sel === ".card-header .card-title" ? cardTitle : null);
  cardTitle.querySelector = (sel) => (sel === ".badge-tag" ? badge : null);

  const { context, window } = createSandbox({
    XLT_META: { reportType: "comparison", reportKind: "diff", runs: [{ name: "A" }, { name: "B" }] },
    elementsById: { "cmp-table-controls": toolbar, "dir-visible-count": badge }
  });

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);

  const tip = window.XLT_CMP.mountComparisonTableHelpTip(toolbar, {
    id: "tip-cmp-dir-options",
    sortMode: "full",
    statusMode: "perf",
    filterHint: "workbench"
  });
  assert.ok(tip, "Expected (i) tip wrapper to mount");
  // Inserted right after heading and before the "38 shown" badge
  assert.equal(cardTitle.children[1], tip);
  assert.equal(cardTitle.children[2], badge);
  assert.match(tip.innerHTML, /btn-info-tip/);
  assert.match(tip.innerHTML, /A » B \(Δ%\)/);
  assert.match(tip.innerHTML, /Sort: Δ%/);
  assert.match(tip.innerHTML, /Regressed \/ Improved/);
  assert.match(tip.innerHTML, /dmean&gt;10/);
});

test("comparison-nav.js: honors custom XLT_META.thresholds (split runtime & errors percentages) and reflects them in (i) help tip", () => {
  const badge = createMockElement("span", { id: "dir-visible-count", className: "badge-tag", textContent: "10 shown" });
  const heading = createMockElement("span", { textContent: "Transactions Comparison" });
  const cardTitle = createMockElement("div", { className: "card-title", children: [heading, badge] });
  const cardHeader = createMockElement("div", { className: "card-header", children: [cardTitle] });
  const toolbar = createMockElement("div", { id: "cmp-table-controls", className: "cmp-toolbar" });
  const card = createMockElement("section", { id: "directory-section", className: "card", children: [cardHeader, toolbar] });
  toolbar.closest = (sel) => (sel.includes("card") ? card : null);
  card.querySelector = (sel) => (sel === ".card-header .card-title" ? cardTitle : null);
  cardTitle.querySelector = (sel) => (sel === ".badge-tag" ? badge : null);

  const { context, window } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "diff",
      thresholds: {
        runtimeRelativePercentage: 10.0,
        runtimeMinAbsMs: 15,
        runtimeForceAbsMs: 500,
        errorsRelativePercentage: 12.0,
        errorsMinAbs: 3
      },
      runs: [{ name: "A" }, { name: "B" }]
    },
    elementsById: { "cmp-table-controls": toolbar, "dir-visible-count": badge }
  });

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);

  const CMP = window.XLT_CMP;
  assert.deepEqual({ ...CMP.getThresholds() }, {
    runtimeRelativePercentage: 10.0,
    runtimeMinAbsMs: 15,
    runtimeForceAbsMs: 500,
    errorsRelativePercentage: 12.0,
    errorsMinAbs: 3
  });

  // Below runtimeMinAbsMs (10 ms -> 20 ms is +100% but only +10 ms < 15 ms) -> flat
  assert.equal(CMP.polarityClass(CMP.calcDelta(10, 20), "lower", undefined, { minAbs: 15, forceAbs: 500 }), "delta-flat");
  // Below runtimeRelativePercentage (1000 -> 1080 is +8% < 10% and +80 ms < 500 ms) -> flat
  assert.equal(CMP.polarityClass(CMP.calcDelta(1000, 1080), "lower", undefined, { minAbs: 15, forceAbs: 500 }), "delta-flat");
  // Above runtimeForceAbsMs (10000 -> 10600 is +6% < 10% BUT +600 ms >= 500 ms) -> regressed!
  assert.equal(CMP.polarityClass(CMP.calcDelta(10000, 10600), "lower", undefined, { minAbs: 15, forceAbs: 500 }), "delta-bad");
  // Errors below errorsMinAbs (10 -> 12 is +2 < 3) -> flat
  assert.equal(CMP.polarityClass(CMP.calcDelta(10, 12), "error"), "delta-flat");
  // Errors above errorsMinAbs (+5) BUT below errorsRelativePercentage (100 -> 105 is +5% < 12%) -> flat!
  assert.equal(CMP.polarityClass(CMP.calcDelta(100, 105), "error"), "delta-flat");
  // Errors meeting both errorsMinAbs and errorsRelativePercentage (100 -> 115 is +15% >= 12%) -> bad!
  assert.equal(CMP.polarityClass(CMP.calcDelta(100, 115), "error"), "delta-bad");
  // Errors 0 -> 3 (+Inf, >= 3) -> bad!
  assert.equal(CMP.polarityClass(CMP.calcDelta(0, 3), "error"), "delta-bad");
  // Help tip reflects exact active split runtime & error thresholds
  const tip = CMP.mountComparisonTableHelpTip(toolbar, { id: "tip-custom-th", sortMode: "full", statusMode: "perf" });
  assert.match(tip.innerHTML, /≥ 10% \(and ≥ 15 ms\) or ≥ 500 ms/);
  assert.match(tip.innerHTML, /≥ 12% \(and ≥ 3\) error count change/);
});

test("comparison-pages.js: Errors and Web Vitals render Trend sparklines by default on trend reports and switch cleanly to Compare A » B", () => {
  // 1. Web Vitals Trend + Compare switch
  const wvTitleSpan = createMockElement("span", { textContent: "Web Vitals Comparison" });
  const wvCardTitle = createMockElement("div", { className: "card-title", children: [wvTitleSpan] });
  const wvCardHeader = createMockElement("div", { className: "card-header", children: [wvCardTitle] });
  const wvToolbar = createMockElement("div", { id: "cmp-table-controls", innerHTML: '<button data-cmp-view="inline">A » B</button>' });
  const wvThead = createMockElement("thead", { innerHTML: "<tr><th>#</th><th>Name</th><th>LCP [ms]</th></tr>" });
  const wvTbody = createMockElement("tbody");
  const wvTable = createMockElement("table", { id: "wv-table", children: [wvThead, wvTbody] });
  wvTable.tHead = wvThead;
  wvTable.tBodies = [wvTbody];
  const wvBadge = createMockElement("span", { id: "dir-visible-count" });
  const wvContent = createMockElement("section", { id: "wv-content", className: "card", children: [wvCardHeader, wvToolbar, wvTable] });
  wvContent.querySelector = (sel) => (sel.includes("card-title") ? wvTitleSpan : null);
  wvTable.querySelector = (sel) => (sel === "thead" ? wvThead : (sel === "tbody" ? wvTbody : null));
  wvToolbar.closest = (sel) => (sel.includes("card") ? wvContent : null);

  const { context, window } = createSandbox({
    XLT_META: {
      reportType: "comparison",
      reportKind: "trend",
      runs: [{ name: "R1" }, { name: "R2" }, { name: "R3" }, { name: "R4" }]
    },
    elementsById: {
      "wv-content": wvContent,
      "wv-table": wvTable,
      "cmp-table-controls": wvToolbar,
      "dir-visible-count": wvBadge
    },
    queryMap: {
      "#wv-table thead": [wvThead],
      "#wv-table tbody": [wvTbody]
    }
  });
  window.XLT_WEB_VITALS = {
    items: [
      {
        name: "Checkout",
        runs: [
          { lcp: 1200, cls: 0.02, inp: 80 },
          { lcp: 1300, cls: 0.03, inp: 85 },
          { lcp: 1450, cls: 0.04, inp: 90 },
          { lcp: 1700, cls: 0.05, inp: 95 }
        ]
      }
    ]
  };

  vm.runInContext(readScript("config/testreport-modern/js/report-utils.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-nav.js"), context);
  vm.runInContext(readScript("config/comparison-modern/js/comparison-pages.js"), context);

  window.XltComparisonPages.init("web-vitals");
  context.document.dispatchEvent({ type: "DOMContentLoaded" });
  assert.equal(wvTitleSpan.textContent, "Web Vitals Trend");
  assert.match(wvToolbar.innerHTML, /data-wv-metric="lcp"/);
  assert.match(wvThead.innerHTML, /LCP Trend/);
  assert.match(wvTbody.innerHTML, /cmp-sparkline/);
  assert.match(wvTbody.innerHTML, /4\/4/);

  // Switching to Compare A » B restores pairwise header and cells
  window.XLT_CMP.setState({ mode: "compare" });
  assert.equal(wvTitleSpan.textContent, "Web Vitals Comparison");
  assert.match(wvToolbar.innerHTML, /data-cmp-view="inline"/);
  assert.match(wvTbody.innerHTML, /cmp-cell/);
});
