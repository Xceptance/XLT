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
 * XLT Modern Load Report — Shared Formatting, Escaping & Query Utilities (`window.XLT_UI`)
 *
 * @fileoverview
 * Standalone classic script loaded synchronously in `<head>` across every report HTML page
 * immediately after `js/report-meta.js` and before `js/nav.js`:
 *
 *   1. `js/theme.js`         — applies `html.dark-theme` before first paint to prevent FOUC
 *   2. `js/report-meta.js`   — generated global `window.XLT_META` bundle
 *   3. `js/report-utils.js`  — shared helpers (`window.XLT_UI`)
 *   4. `js/nav.js`           — header metadata badges, nav pills, accessible dropdowns
 *   5. Page data bundles (`window.XLT_*`) & page renderers (`*-page.js`, `workbench.js`)
 *
 * Architectural Note (`file://` Portability):
 * Generated XLT reports are self-contained static directories meant to be opened directly
 * from the filesystem (`file://`) as well as over HTTP(S). Because Chromium/Firefox block ES module
 * `<script type="module">` imports under `file://` due to opaque-origin CORS rules, all data
 * bundles and UI modules use classic IIFE scripts communicating through `window.XLT_*` globals.
 *
 * Formatting Conventions:
 * - Numeric output uses `en-US` locale grouping (`1,234.5`) paired with CSS `tabular-nums`.
 * - Missing-value fallback differs intentionally by context:
 *   * Summary/overview dashboards and count tables use `fmtInt(n)` / `fmtDec(n, d)` -> `"0"`.
 *   * Analytical workbench tables and Core Web Vitals metrics use `fmtIntOrDash(n)` /
 *     `fmtDecOrDash(n, d)` -> `"—"` so absent/unmeasured samples are visually distinct from zero.
 *
 * @global
 * @namespace XLT_UI
 */
(function () {
  "use strict";

  /**
   * Shared natural numeric-aware collator for consistent lexical table sorting
   * (e.g., `"Agent-2"` sorts before `"Agent-10"`).
   * @type {Intl.Collator}
   */
  var collator = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });

  /**
   * Escapes HTML metacharacters for safe interpolation into text nodes and
   * double-quoted HTML attributes (`data-*`, `title`, `href`, etc.).
   *
   * @param {*} s Raw value (`null` and `undefined` serialize as `""`).
   * @returns {string} Escaped string safe for `innerHTML`.
   */
  function esc(s) {
    return String(s == null ? "" : s)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  /**
   * Formats a number rounded to the nearest integer with `en-US` thousands separators.
   *
   * @param {number|string|null|undefined} n Input numeric value.
   * @param {string} [fallback="0"] String returned when `n` is `null`, `undefined`, or `NaN`.
   * @returns {string} Formatted integer string or `fallback`.
   */
  function fmtInt(n, fallback) {
    var fb = fallback !== undefined ? fallback : "0";
    if (n === null || n === undefined || n === "" || Number.isNaN(Number(n))) return fb;
    return Math.round(Number(n)).toLocaleString("en-US");
  }

  /**
   * Formats an integer or returns `"—"` when absent (used by dense workbench tables
   * where an unrecorded metric must not be mistaken for a literal `0`).
   *
   * @param {number|string|null|undefined} n Input numeric value.
   * @returns {string} Formatted integer string or `"—"`.
   */
  function fmtIntOrDash(n) {
    return fmtInt(n, "—");
  }

  /**
   * Formats a number with fixed fractional precision and `en-US` thousands separators.
   *
   * @param {number|string|null|undefined} n Input numeric value.
   * @param {number} [digits=2] Fractional digit count (applied to both min and max digits).
   * @param {string} [fallback="0"] String returned when `n` is `null`, `undefined`, or `NaN`.
   * @returns {string} Formatted decimal string or `fallback`.
   */
  function fmtDec(n, digits, fallback) {
    var fb = fallback !== undefined ? fallback : "0";
    if (n === null || n === undefined || n === "" || Number.isNaN(Number(n))) return fb;
    var d = digits === undefined ? 2 : digits;
    return Number(n).toLocaleString("en-US", {
      minimumFractionDigits: d,
      maximumFractionDigits: d
    });
  }

  /**
   * Formats a decimal number or returns `"—"` when absent.
   *
   * @param {number|string|null|undefined} n Input numeric value.
   * @param {number} [digits=1] Fractional digit count.
   * @returns {string} Formatted decimal string or `"—"`.
   */
  function fmtDecOrDash(n, digits) {
    return fmtDec(n, digits === undefined ? 1 : digits, "—");
  }

  /**
   * Formats large integer counts compactly for header navigation pills (e.g., `1.2M`, `12.3k`).
   * Values under `10,000` render as full integers (`9,850`).
   *
   * @param {number|string|null|undefined} n Input count.
   * @returns {string} Compact formatted count string.
   */
  function fmtCompact(n) {
    if (n === null || n === undefined || n === "" || Number.isNaN(Number(n))) return "0";
    var v = Number(n);
    if (Math.abs(v) >= 1000000) {
      return (v / 1000000).toFixed(1).replace(/\.0$/, "") + "M";
    }
    if (Math.abs(v) >= 10000) {
      return (v / 1000).toFixed(1).replace(/\.0$/, "") + "k";
    }
    return fmtInt(v, "0");
  }

  /**
   * Splits a byte count into `{ val, unit }` using binary 1024-stepped units (`B`..`TB`),
   * matching Classic XLT bandwidth reporting conventions (`0` decimals for `B`, `1` for `KB`+).
   *
   * @param {number|string|null|undefined} bytes Total byte count.
   * @returns {{ val: string, unit: string }} Separated numeric value string and unit label.
   */
  function fmtBytesParts(bytes) {
    var b = Number(bytes) || 0;
    if (b >= 1099511627776) return { val: fmtDec(b / 1099511627776, 1, "0"), unit: "TB" };
    if (b >= 1073741824) return { val: fmtDec(b / 1073741824, 1, "0"), unit: "GB" };
    if (b >= 1048576) return { val: fmtDec(b / 1048576, 1, "0"), unit: "MB" };
    if (b >= 1024) return { val: fmtDec(b / 1024, 1, "0"), unit: "KB" };
    return { val: fmtInt(b, "0"), unit: "B" };
  }

  /**
   * Formats a byte count into a single human-readable string (e.g., `"46.8 GB"`).
   *
   * @param {number|string|null|undefined} bytes Total byte count.
   * @returns {string} Combined formatted value and unit.
   */
  function fmtBytes(bytes) {
    var p = fmtBytesParts(bytes);
    return p.val + " " + p.unit;
  }

  /**
   * Formats a duration in seconds as zero-padded `HH:MM:SS` (e.g., `01:05:09`).
   *
   * @param {number|string|null|undefined} sec Duration in seconds.
   * @returns {string} Zero-padded `HH:MM:SS` string.
   */
  function fmtDurationHms(sec) {
    var s = Math.max(0, Math.round(Number(sec) || 0));
    var h = Math.floor(s / 3600);
    var m = Math.floor((s % 3600) / 60);
    var rem = s % 60;
    return (
      String(h).padStart(2, "0") +
      ":" +
      String(m).padStart(2, "0") +
      ":" +
      String(rem).padStart(2, "0")
    );
  }

  /**
   * Formats an XLT load-profile think time + deviation pair into a human-readable range.
   *
   * @param {number|string|null|undefined} thinkMs Configured base think time in milliseconds.
   * @param {number|string|null|undefined} devMs Configured symmetric deviation in milliseconds.
   * @returns {string} Formatted think-time string (`"0 ms"`, `"min...max ms"`, or `"t ms"`).
   */
  function fmtThinkTime(thinkMs, devMs) {
    var t = Number(thinkMs) || 0;
    var d = Number(devMs) || 0;
    if (t === 0 && d === 0) return "0 ms";
    if (d > 0) {
      return fmtInt(Math.max(0, t - d), "0") + "..." + fmtInt(t + d, "0") + " ms";
    }
    return fmtInt(t, "0") + " ms";
  }

  /**
   * Looks up a configured percentile value from a summary or item record, accommodating
   * all `ModernReportGenerator` JSON shapes (`percentiles.p95`, `percentiles["95"]`,
   * `percentiles.p999`, and legacy flat `p95` / `p999` keys).
   *
   * @param {Object|null|undefined} item Metric record containing `percentiles` or flat `p*` keys.
   * @param {string|number|null|undefined} pctStr Percentile identifier (e.g., `"95"` or `"99.9"`).
   * @returns {number|undefined} Parsed finite numeric percentile value, or `undefined` if absent.
   */
  function getPercentile(item, pctStr) {
    if (!item || pctStr == null) return undefined;
    var s = String(pctStr).trim();
    if (!s) return undefined;
    var noDot = s.replace(/\./g, "");
    var val;
    if (item.percentiles && typeof item.percentiles === "object") {
      if (item.percentiles["p" + s] !== undefined) val = item.percentiles["p" + s];
      else if (item.percentiles[s] !== undefined) val = item.percentiles[s];
      else if (item.percentiles["p" + noDot] !== undefined) val = item.percentiles["p" + noDot];
    }
    if (val === undefined) {
      if (item["p" + s] !== undefined) val = item["p" + s];
      else if (item["p" + noDot] !== undefined) val = item["p" + noDot];
    }
    if (val === undefined || val === null || val === "") return undefined;
    var num = Number(val);
    return Number.isNaN(num) ? undefined : num;
  }

  /**
   * Resolves the ordered list of configured percentile labels (e.g. `["50", "95", "99"]`),
   * preferring `window.XLT_META.testReportConfig.runtimePercentiles`, falling back to keys
   * inspected on sample items, and finally defaulting to XLT's standard percentile set.
   *
   * @param {Array<Object>} [sampleItems] Optional array of metric records for key auto-detection.
   * @returns {Array<string>} Ordered list of percentile key suffixes without leading `"p"`.
   */
  function getConfiguredPercentiles(sampleItems) {
    var metaCfg = window.XLT_META && window.XLT_META.testReportConfig;
    if (metaCfg && Array.isArray(metaCfg.runtimePercentiles)) {
      return metaCfg.runtimePercentiles
        .map(function (p) { return String(p == null ? "" : p).trim(); })
        .filter(Boolean);
    }
    if (Array.isArray(sampleItems)) {
      for (var i = 0; i < sampleItems.length; i++) {
        var it = sampleItems[i];
        if (it && it.percentiles && typeof it.percentiles === "object") {
          var keys = Object.keys(it.percentiles);
          if (keys.length) {
            return keys.map(function (k) { return k.replace(/^p/i, ""); });
          }
        }
      }
    }
    return [];
  }

  /**
   * Selects a single representative percentile key from a configured list.
   * Prefers standard tail/summary percentiles when present, otherwise falls back
   * to a configured entry, or returns null when no percentiles are configured.
   */
  function pickRepresentativePercentile(pcts, preferred) {
    if (!Array.isArray(pcts) || !pcts.length) return null;
    var norm = pcts.map(function (p) { return String(p == null ? "" : p).trim(); }).filter(Boolean);
    if (!norm.length) return null;
    var prefs = Array.isArray(preferred) && preferred.length ? preferred : ["95", "90", "99", "50"];
    for (var i = 0; i < prefs.length; i++) {
      var cand = String(prefs[i]);
      if (norm.indexOf(cand) !== -1) return cand;
    }
    return norm[Math.min(1, norm.length - 1)];
  }

  /**
   * Partitions configured percentiles across headline KPI cards without duplicating keys:
   * - 0 pcts -> { headKey: null, tailKeys: [], subKey: null }
   * - 1 pct  -> { headKey: null, tailKeys: [p0], subKey: null }
   * - 2 pcts -> { headKey: p0, tailKeys: [p1], subKey: null }
   * - 3 pcts -> { headKey: p0, tailKeys: [p1, p2], subKey: null }
   * - 4+ pcts -> { headKey: p0, tailKeys: [p(n-3), p(n-2)], subKey: p(n-1) }
   */
  function partitionPercentilesForKpis(pcts) {
    var list = [];
    if (Array.isArray(pcts)) {
      pcts.forEach(function (p) {
        var s = String(p == null ? "" : p).trim();
        if (s && list.indexOf(s) === -1) list.push(s);
      });
    }
    var n = list.length;
    if (n === 0) return { headKey: null, tailKeys: [], subKey: null };
    if (n === 1) return { headKey: null, tailKeys: [list[0]], subKey: null };
    if (n === 2) return { headKey: list[0], tailKeys: [list[1]], subKey: null };
    if (n === 3) return { headKey: list[0], tailKeys: [list[1], list[2]], subKey: null };
    return { headKey: list[0], tailKeys: [list[n - 3], list[n - 2]], subKey: list[n - 1] };
  }

  var KNOWN_METRIC_FIELD_OP_RE = /(^|\s)(-?(?:bytesreceived|bytessent|senttotal|sentrate|sentmean|sentmin|sentmax|recvtotal|recvrate|recvmean|recvmin|recvmax|minorgccount|minorgctime|minorgccpu|fullgccount|fullgctime|fullgccpu|totalcpumean|totalcpumax|agentcpumean|agentcpumax|actualvalue|actual|value|maxpoints|points|basemean|basepct|totaltx|dmean|busy|ttlb|fcp|lcp|cls|fid|inp|count|cnt|n|hits|runs|errors?|err|failures?|fail|err%|errpct|error%|fail%|events?|evt|mean|avg|runtime|time|duration|min|max|dev|stddev|median|med|rate|rps|1\/s|cps|cph|1\/h|cpm|1\/min|cpd|1\/d|apdex|ttfb|conn|connect|recv|receive|send|dns|status|code|p\d+(?:\.\d+)?))\s+(<=|>=|!=|==|=|<|>)/g;
  var OP_VALUE_SPACE_RE = /(<=|>=|!=|==|=|<|>)\s*(-?\d[\d,._]*)\s*(ms|s|%|k|m)?(?=\s|$)/g;
  var PREDICATE_TOKEN_RE = /^([a-z0-9_.%/]+)?(<=|>=|!=|==|=|<|>)(-?\d[\d,._]*)(ms|s|%|k|m)?$/;

  /**
   * Normalizes boolean error/event phrases and whitespace around numeric
   * comparison operators within a single `|` OR branch before whitespace splitting.
   *
   * @param {string} branchStr Lowercased branch substring.
   * @returns {string} Normalized branch string.
   */
  function normalizeFilterBranch(branchStr) {
    return String(branchStr || "")
      .replace(/\bhas\s*:\s*errors?\b/g, "has:errors")
      .replace(/\bhas\s+errors?\b/g, "has:errors")
      .replace(/\b(?:no|without)\s+errors?\b/g, "-has:errors")
      .replace(/\bhas\s*:\s*events?\b/g, "has:events")
      .replace(/\bhas\s+events?\b/g, "has:events")
      .replace(/\b(?:no|without)\s+events?\b/g, "-has:events")
      .replace(KNOWN_METRIC_FIELD_OP_RE, "$1$2$3")
      .replace(OP_VALUE_SPACE_RE, "$1$2$3");
  }

  function hasItemErrors(item) {
    if (!item) return false;
    if (item.errors !== undefined) return (Number(item.errors) || 0) > 0;
    if (item.status !== undefined && item.count === undefined) {
      var st = Number(item.status);
      return st >= 400 || st === 0;
    }
    if (item.trace !== undefined || item.exceptionClass !== undefined ||
        item.detailChartId !== undefined || item.detailChartID !== undefined ||
        item.overviewChartId !== undefined || item.overviewChartID !== undefined) {
      return (Number(item.count) || 0) > 0;
    }
    return false;
  }

  function hasItemEvents(item) {
    if (!item) return false;
    var evVal = item.events !== undefined ? item.events : item.totalCount;
    return (Number(evVal) || 0) > 0;
  }

  function resolveItemMetric(item, rawField) {
    var f = String(rawField || "").toLowerCase();
    if (!f) {
      if (item.mean !== undefined) return { val: item.mean, isDurationMs: true };
      if (item.runtime !== undefined) return { val: item.runtime, isDurationMs: true };
      if (item.value !== undefined) return { val: item.value, isDurationMs: false };
      return { val: item.count, isDurationMs: false };
    }
    switch (f) {
      case "count":
      case "cnt":
      case "n":
      case "hits":
      case "runs":
        return { val: item.count !== undefined ? item.count : item.totalCount, isDurationMs: false };
      case "errors":
      case "error":
      case "err":
      case "failures":
      case "fail":
        if (item.errors !== undefined) return { val: item.errors, isDurationMs: false };
        if (item.trace !== undefined || item.exceptionClass !== undefined ||
            item.detailChartId !== undefined || item.detailChartID !== undefined) {
          return { val: item.count, isDurationMs: false };
        }
        return { val: undefined, isDurationMs: false };
      case "err%":
      case "errpct":
      case "error%":
      case "fail%":
        return { val: item.errPct, isDurationMs: false };
      case "events":
      case "event":
      case "evt":
        return { val: item.events !== undefined ? item.events : item.totalCount, isDurationMs: false };
      case "mean":
      case "avg":
      case "runtime":
      case "time":
      case "duration":
        return { val: item.mean !== undefined ? item.mean : item.runtime, isDurationMs: true };
      case "min":
        return { val: item.min, isDurationMs: true };
      case "max":
        return { val: item.max, isDurationMs: true };
      case "dev":
      case "stddev":
        return { val: item.dev, isDurationMs: true };
      case "median":
      case "med":
        return { val: item.median !== undefined ? item.median : getPercentile(item, "50"), isDurationMs: true };
      case "rate":
      case "rps":
      case "1/s":
      case "cps":
        return { val: item.rate, isDurationMs: false };
      case "cph":
      case "1/h":
        return { val: item.cph, isDurationMs: false };
      case "cpm":
      case "1/min":
        return { val: item.cpm, isDurationMs: false };
      case "cpd":
      case "1/d":
        return { val: item.cpd, isDurationMs: false };
      case "apdex":
        return { val: (item.apdex && typeof item.apdex === "object") ? item.apdex.value : item.apdex, isDurationMs: false };
      case "dmean":
        return { val: item.dMean !== undefined ? item.dMean : item.dmean, isDurationMs: false };
      case "ttfb":
        return { val: (item.ttfb && typeof item.ttfb === "object") ? item.ttfb.score : item.ttfb, isDurationMs: true };
      case "ttlb":
        return { val: item.ttlb, isDurationMs: true };
      case "busy":
        return { val: item.busy, isDurationMs: true };
      case "conn":
      case "connect":
        return { val: item.conn !== undefined ? item.conn : item.connect, isDurationMs: true };
      case "recv":
      case "receive":
        return { val: item.recv, isDurationMs: true };
      case "send":
        return { val: item.send, isDurationMs: true };
      case "dns":
        return { val: item.dns, isDurationMs: true };
      case "senttotal":
      case "bytessent":
        return { val: item.sentTotal !== undefined ? item.sentTotal : item.bytesSent, isDurationMs: false };
      case "recvtotal":
      case "bytesreceived":
        return { val: item.recvTotal !== undefined ? item.recvTotal : item.bytesReceived, isDurationMs: false };
      case "basemean":
        return { val: item.baseMean, isDurationMs: true };
      case "basepct":
        return { val: item.basePct !== undefined ? item.basePct : item.baseP95, isDurationMs: true };
      case "totaltx":
        return { val: item.totalTx, isDurationMs: false };
      case "fullgccount":
        return { val: item.fullGcCount, isDurationMs: false };
      case "minorgccount":
        return { val: item.minorGcCount, isDurationMs: false };
      case "minorgctime":
        return { val: item.minorGcTime, isDurationMs: true };
      case "fullgctime":
        return { val: item.fullGcTime, isDurationMs: true };
      case "totalcpumean":
        return { val: item.totalCpuMean, isDurationMs: false };
      case "totalcpumax":
        return { val: item.totalCpuMax, isDurationMs: false };
      case "agentcpumean":
        return { val: item.agentCpuMean, isDurationMs: false };
      case "agentcpumax":
        return { val: item.agentCpuMax, isDurationMs: false };
      case "fcp":
        return { val: (item.fcp && typeof item.fcp === "object") ? item.fcp.score : item.fcp, isDurationMs: true };
      case "lcp":
        return { val: (item.lcp && typeof item.lcp === "object") ? item.lcp.score : item.lcp, isDurationMs: true };
      case "cls":
        return { val: (item.cls && typeof item.cls === "object") ? item.cls.score : item.cls, isDurationMs: false };
      case "fid":
        return { val: (item.fid && typeof item.fid === "object") ? item.fid.score : item.fid, isDurationMs: true };
      case "inp":
        return { val: (item.inp && typeof item.inp === "object") ? item.inp.score : item.inp, isDurationMs: true };
      case "status":
      case "code":
        return { val: item.status, isDurationMs: false };
      default:
        var pMatch = /^p(\d+(?:\.\d+)?)$/.exec(f);
        if (pMatch) {
          return { val: getPercentile(item, pMatch[1]), isDurationMs: true };
        }
        if (Object.prototype.hasOwnProperty.call(item, f)) {
          return { val: item[f], isDurationMs: false };
        }
        var itemKeys = Object.keys(item);
        for (var ki = 0; ki < itemKeys.length; ki++) {
          if (itemKeys[ki].toLowerCase() === f) {
            return { val: item[itemKeys[ki]], isDurationMs: false };
          }
        }
        return { val: undefined, isDurationMs: false, unknownField: true };
    }
  }

  function compareNumeric(lhs, op, rhs) {
    switch (op) {
      case "<": return lhs < rhs;
      case "<=": return lhs <= rhs;
      case ">": return lhs > rhs;
      case ">=": return lhs >= rhs;
      case "=":
      case "==": return lhs === rhs;
      case "!=": return lhs !== rhs;
      default: return false;
    }
  }

  function evalSingleToken(tok, text, item) {
    if (item && typeof item === "object") {
      if (tok === "has:errors" || tok === "has:error" || tok === "is:error" || tok === "is:failed") {
        return hasItemErrors(item);
      }
      if (tok === "has:events" || tok === "has:event") {
        return hasItemEvents(item);
      }
      var m = PREDICATE_TOKEN_RE.exec(tok);
      if (m) {
        var field = m[1] || "";
        var op = m[2];
        var rhs = Number(m[3].replace(/[,_]/g, ""));
        var unit = m[4] || "";
        if (!Number.isNaN(rhs)) {
          var res = resolveItemMetric(item, field);
          if (!res.unknownField) {
            if (unit === "k") rhs *= 1000;
            else if (unit === "m") rhs *= 1000000;
            else if (unit === "s" && res.isDurationMs) rhs *= 1000;
            if (res.val === undefined || res.val === null || res.val === "" || Number.isNaN(Number(res.val))) {
              return false;
            }
            return compareNumeric(Number(res.val), op, rhs);
          }
        }
      }
    }
    return text.indexOf(tok) !== -1;
  }

  /**
   * Evaluates a search string using the XLT table filter DSL:
   * - `|` separates OR branches (a match in any non-empty branch returns `true`; empty branches are ignored).
   * - Whitespace separates AND tokens within each branch.
   * - Leading `-` negates any text token or predicate (e.g. `-bot`, `-has:errors`).
   * - When `item` is provided, also normalizes and evaluates boolean predicates (`has errors`,
   *   `no errors`, `has events`) and numeric metric comparisons (`< 500 ms`, `count > 100`, `p95 > 10,000`).
   * - Unrecognized tokens (and all tokens when `item` is omitted) fall back to case-insensitive
   *   substring comparison on `haystack`.
   *
   * @param {string} haystack Concatenated searchable text for a row or card.
   * @param {string} query User filter input string.
   * @param {Object|null} [item] Optional metric record for predicate evaluation.
   * @returns {boolean} `true` if `haystack`/`item` satisfies the filter query.
   */
  function matchesFilter(haystack, query, item) {
    var q = String(query == null ? "" : query).trim().toLowerCase();
    if (!q) return true;
    var hasItem = !!(item && typeof item === "object");
    var text = String(haystack == null ? "" : haystack).toLowerCase();
    var branches = q.split("|");
    var hasBranch = false;
    for (var b = 0; b < branches.length; b++) {
      var branchRaw = branches[b].trim();
      if (!branchRaw) continue;
      hasBranch = true;
      var normalized = hasItem ? normalizeFilterBranch(branchRaw) : branchRaw;
      var tokens = normalized.trim().split(/\s+/);
      var hasToken = false;
      var ok = true;
      for (var t = 0; t < tokens.length; t++) {
        var tok = tokens[t];
        if (!tok) continue;
        hasToken = true;
        var negated = tok.charAt(0) === "-" && tok.length > 1;
        var core = negated ? tok.slice(1) : tok;
        var matched = evalSingleToken(core, text, item);
        if (negated ? matched : !matched) {
          ok = false;
          break;
        }
      }
      if (hasToken && ok) return true;
    }
    return !hasBranch;
  }

  /**
   * Sanitizes a dynamic URL for safe use in `<a href="...">`, rejecting dangerous schemes
   * (`javascript:`, `data:`, `vbscript:`, and `file:` unless `opts.allowFile` is true) and
   * unknown URI schemes while allowing relative report paths and `http://`, `https://`, `mailto:` links.
   *
   * @param {*} rawUrl Candidate URL value.
   * @param {string} [fallback="#"] Fallback returned when `rawUrl` is empty or unsafe.
   * @param {{ allowFile?: boolean }} [opts] Optional flags (`allowFile` permits `file://` links).
   * @returns {string} Validated URL string or `fallback`.
   */
  function safeHref(rawUrl, fallback, opts) {
    var fb = fallback !== undefined ? fallback : "#";
    var allowFile = Boolean(opts && opts.allowFile);
    var trimmed = String(rawUrl == null ? "" : rawUrl).trim();
    if (!trimmed) return fb;
    var compact = trimmed.replace(/[\u0000-\u0020]+/g, "");
    if (/^(?:javascript|data|vbscript):/i.test(compact)) {
      return fb;
    }
    if (/^file:/i.test(compact)) {
      return allowFile ? trimmed : fb;
    }
    if (/^(?:\.\.?\/|\/(?![\/\\])|#|\?)/.test(trimmed)) {
      return trimmed;
    }
    var firstDelim = compact.search(/[/?#]/);
    var head = firstDelim === -1 ? compact : compact.slice(0, firstDelim);
    if (/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(head)) {
      if (/^(?:https?:\/\/|mailto:)/i.test(compact)) {
        return trimmed;
      }
      return fb;
    }
    if (/^(?:\/\/|\/\\|\\)/.test(compact)) {
      return fb;
    }
    return trimmed;
  }

  var FORBIDDEN_RICH_TAGS = {
    script: true, iframe: true, frame: true, frameset: true, object: true,
    embed: true, applet: true, svg: true, math: true, style: true,
    link: true, meta: true, base: true, form: true, input: true,
    button: true, textarea: true, select: true, option: true,
    template: true, noscript: true, audio: true, video: true,
    source: true, track: true, canvas: true, portal: true,
    plaintext: true, xmp: true, noembed: true, noframes: true
  };

  var URL_RICH_ATTRS = {
    href: true, src: true, action: true, "xlink:href": true, poster: true
  };

  /**
   * Sanitizes rich HTML snippets (such as Flexmark-rendered test comments and rating evaluations)
   * before assigning to `innerHTML`, stripping executable elements, inline event handlers, unsafe
   * URI schemes (`javascript:`, `data:`, `vbscript:`), and inline styles, while also gracefully
   * formatting legacy unrendered `::markdown::` text comments.
   *
   * @param {*} raw Input HTML or plain/markdown comment string.
   * @returns {string} Sanitized HTML fragment safe for `innerHTML`.
   */
  function sanitizeRichHtml(raw) {
    var str = String(raw == null ? "" : raw).trim();
    if (!str) return "";

    if (/^::markdown::/i.test(str)) {
      var mdBody = str.replace(/^::markdown::\s*/i, "");
      return mdBody
        .split(/\n{2,}/)
        .map(function (para) {
          return "<p>" + esc(para.trim()).replace(/\n/g, "<br/>") + "</p>";
        })
        .join("");
    }

    if (typeof DOMParser !== "undefined") {
      try {
        var doc = new DOMParser().parseFromString("<body>" + str + "</body>", "text/html");
        var body = doc && doc.body;
        if (body) {
          var all = Array.prototype.slice.call(body.querySelectorAll("*"));
          for (var i = 0; i < all.length; i++) {
            var el = all[i];
            var tag = String(el.tagName || "").toLowerCase();
            if (FORBIDDEN_RICH_TAGS[tag]) {
              if (el.parentNode) el.parentNode.removeChild(el);
              continue;
            }
            var attrs = el.attributes ? Array.prototype.slice.call(el.attributes) : [];
            for (var j = 0; j < attrs.length; j++) {
              var aName = String(attrs[j].name || "");
              var lowerName = aName.toLowerCase();
              if (
                lowerName.indexOf("on") === 0 ||
                lowerName === "id" ||
                lowerName === "style" ||
                lowerName === "srcdoc" ||
                lowerName === "formaction"
              ) {
                el.removeAttribute(aName);
              } else if (URL_RICH_ATTRS[lowerName]) {
                var cleanUrl = safeHref(attrs[j].value, "");
                if (!cleanUrl) {
                  el.removeAttribute(aName);
                } else {
                  el.setAttribute(aName, cleanUrl);
                }
              }
            }
            if (tag === "a" && String(el.getAttribute("target") || "").toLowerCase() === "_blank") {
              el.setAttribute("rel", "noopener noreferrer");
            }
          }
          return body.innerHTML;
        }
      } catch (_) {
        // Fall through to deterministic string sanitizer
      }
    }

    return str
      .replace(/<!--[\s\S]*?-->/g, "")
      .replace(/<\s*(script|iframe|frame|frameset|object|embed|applet|svg|math|style|template|noscript|audio|video|canvas|plaintext|xmp|noembed|noframes)\b[^>]*>[\s\S]*?<\s*\/\s*\1\s*>/gi, "")
      .replace(/<\s*\/?\s*(script|iframe|frame|frameset|object|embed|applet|svg|math|style|link|meta|base|form|input|button|textarea|select|option|template|noscript|audio|video|source|track|canvas|portal|plaintext|xmp|noembed|noframes)\b[^>]*>/gi, "")
      .replace(/\s+(?:on[a-z0-9_-]+|id|style|srcdoc|formaction)\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi, "")
      .replace(/\s+(href|src|action|xlink:href|poster)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))/gi, function (_m, attr, dq, sq, uq) {
        var val = dq !== undefined ? dq : (sq !== undefined ? sq : uq);
        var clean = safeHref(val, "");
        return clean ? " " + attr + '="' + esc(clean) + '"' : "";
      });
  }

  /**
   * Copies plain text to the system clipboard using `navigator.clipboard.writeText` when
   * available in secure contexts, falling back to an offscreen `<textarea>` + `execCommand("copy")`
   * on plain HTTP or `file://` report origins.
   *
   * @param {string} text Text to copy.
   * @returns {Promise<boolean>} Resolves to `true` when copied, `false` otherwise.
   */
  function copyTextToClipboard(text) {
    var payload = String(text == null ? "" : text);
    function execFallback() {
      if (typeof document === "undefined" || !document.body || typeof document.createElement !== "function") {
        return false;
      }
      var ta = document.createElement("textarea");
      ta.value = payload;
      ta.setAttribute("readonly", "");
      ta.style.position = "fixed";
      ta.style.top = "-9999px";
      ta.style.left = "-9999px";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      if (typeof ta.focus === "function") ta.focus();
      if (typeof ta.select === "function") ta.select();
      var ok = false;
      try {
        ok = Boolean(document.execCommand && document.execCommand("copy"));
      } catch (_) {
        ok = false;
      }
      if (ta.parentNode) ta.parentNode.removeChild(ta);
      return ok;
    }

    if (typeof navigator !== "undefined" && navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
      try {
        return navigator.clipboard.writeText(payload).then(
          function () { return true; },
          function () { return execFallback(); }
        );
      } catch (_) {
        return Promise.resolve(execFallback());
      }
    }
    return Promise.resolve(execFallback());
  }

  function hasPhaseValue(disp, rawNum) {
    if (disp !== undefined && disp !== null) {
      var s = String(disp).trim();
      if (s !== "" && s !== "-" && s !== "\u2013" && s !== "\u2014" && s !== "0" && s !== "00:00:00") {
        return true;
      }
    }
    return Number(rawNum) > 0;
  }

  function parsePhaseSortSec(rawNum, disp) {
    if (rawNum !== undefined && rawNum !== null && rawNum !== "" && Number.isFinite(Number(rawNum))) {
      return Number(rawNum);
    }
    var s = String(disp == null ? "" : disp).trim();
    var hms = /^(\d+):(\d{2}):(\d{2})$/.exec(s);
    if (hms) {
      return Number(hms[1]) * 3600 + Number(hms[2]) * 60 + Number(hms[3]);
    }
    return parseLoadProfileSortVal(s);
  }

  function formatPhaseDisplay(disp, rawNum) {
    if (disp !== undefined && disp !== null && String(disp).trim() !== "") {
      return String(disp).trim();
    }
    return fmtDurationHms(rawNum || 0);
  }

  /**
   * Extracts the largest numeric value from a formatted XLT load-profile value or range
   * (e.g., `"1,021"` -> `1021`, `"1...14,400"` -> `14400`) for `data-val` sorting.
   *
   * @param {string|number|null|undefined} raw Raw load-profile metric string or number.
   * @returns {number} Largest parsed numeric value, or `0` if none found.
   */
  function parseLoadProfileSortVal(raw) {
    if (typeof raw === "number") return Number.isFinite(raw) ? raw : 0;
    var s = String(raw == null ? "" : raw).replace(/(\d),(?=\d{3}\b)/g, "$1");
    var matches = s.match(/\d+(?:\.\d+)?/g);
    if (!matches || !matches.length) return 0;
    var maxVal = 0;
    for (var i = 0; i < matches.length; i++) {
      var n = Number(matches[i]);
      if (Number.isFinite(n) && n > maxVal) maxVal = n;
    }
    return maxVal;
  }

  /**
   * Renders the interactive Scenario Load Profile table (`#load-profile-table` /
   * `#profile-config-table`) with proportional share bars, optional phase columns
   * (`Initial Delay`, `Warm-Up`, `Shutdown`), total summary footer, and live
   * XLT filter DSL (`Space` = AND, `|` = OR, `-term` = exclude; `Escape` clears).
   *
   * @param {Object} opts
   * @param {HTMLTableElement|null} opts.table Target `<table>` containing `<tbody>` and `<tfoot>`.
   * @param {Array<Object>} [opts.items] Load profile scenario entries.
   * @param {Object} [opts.totals] Precomputed `loadProfileTotals` summary object.
   * @param {HTMLElement|null} [opts.subtitleEl] Summary/match-count element below the section title.
   * @param {HTMLInputElement|null} [opts.searchInput] Optional filter `<input>` bound to scenario names.
   */
  function renderLoadProfileTable(opts) {
    var cfg = opts || {};
    var table = cfg.table;
    if (!table) return;
    var thead = table.tHead || (table.querySelector ? table.querySelector("thead") : null);
    var tbody = (table.tBodies && table.tBodies[0]) || (table.querySelector ? table.querySelector("tbody") : null);
    var tfoot = table.tFoot || (table.querySelector ? table.querySelector("tfoot") : null);
    if (!tbody) return;

    var list = Array.isArray(cfg.items) ? cfg.items : [];
    var totals = cfg.totals || {};
    var subtitleEl = cfg.subtitleEl || null;
    var searchInput = cfg.searchInput || null;

    var showInitialDelay = list.some(function (tc) { return tc && hasPhaseValue(tc.initialDelayDisplay, tc.initialDelay); });
    var showWarmUp = list.some(function (tc) { return tc && hasPhaseValue(tc.warmUpDisplay, tc.warmUp); });
    var showShutdown = list.some(function (tc) { return tc && hasPhaseValue(tc.shutdownDisplay, tc.shutdown); });
    var totalColCount = 10 + (showInitialDelay ? 1 : 0) + (showWarmUp ? 1 : 0) + (showShutdown ? 1 : 0);

    if (thead) {
      var sortTh = function (label, cls, sorted) {
        return '<th scope="col" class="' + cls + '"' + (sorted ? ' aria-sort="ascending"' : "") + '><button type="button" class="th-sort-btn"><span>' + esc(label) + '</span><span class="sort-icon"></span></button></th>';
      };
      thead.innerHTML =
        "<tr>" +
          '<th scope="col" class="col-idx">#</th>' +
          sortTh("Name", "col-text", true) +
          sortTh("Users", "col-num", false) +
          sortTh("User Share", "col-num", false) +
          sortTh("Iterations", "col-num", false) +
          sortTh("Arrival Rate [1/h]", "col-num", false) +
          sortTh("Arrival Share", "col-num", false) +
          (showInitialDelay ? sortTh("Initial Delay", "col-num", false) : "") +
          sortTh("Ramp-Up", "col-num", false) +
          (showWarmUp ? sortTh("Warm-Up", "col-num", false) : "") +
          sortTh("Measurement", "col-num", false) +
          (showShutdown ? sortTh("Shutdown", "col-num", false) : "") +
          sortTh("Think Time", "col-num", false) +
        "</tr>";
    }

    var hasItersTotal = !!(totals.iterationsDisplay &&
      totals.iterationsDisplay !== "\u2013" &&
      totals.iterationsDisplay !== "\u2014" &&
      totals.iterationsDisplay !== "-" &&
      totals.iterationsDisplay !== "0");
    var defaultSummary = list.length
      ? fmtInt(list.length) + " test scenario(s) configured" +
        (totals.usersDisplay ? " \u2022 " + totals.usersDisplay + " configured users" : "") +
        (hasItersTotal ? " \u2022 " + totals.iterationsDisplay + " iterations" : "") +
        (totals.arrivalDisplay && totals.arrivalDisplay !== "0" && totals.arrivalDisplay !== "\u2014" ? " \u2022 " + totals.arrivalDisplay + " /h target arrival rate" : "")
      : "No load profile configured in testreport.xml";

    if (subtitleEl) subtitleEl.textContent = defaultSummary;

    if (!list.length) {
      tbody.innerHTML = '<tr><td colspan="' + totalColCount + '" class="col-text" style="text-align:center;padding:24px;color:var(--text-muted);">No load profile entries configured for this run.</td></tr>';
      if (tfoot) tfoot.innerHTML = "";
      return;
    }

    var sortedItems = list.slice().sort(function (a, b) {
      return collator.compare(a.name || a.userName || a.className || "", b.name || b.userName || b.className || "");
    });

    // Scale relative progress bars against the largest scenario share (guarded >= 1 to avoid 0/0)
    var maxUserPct = Math.max.apply(null, sortedItems.map(function (i) { return Number(i.usersPct) || 0; }).concat([1]));
    var maxArrPct = Math.max.apply(null, sortedItems.map(function (i) { return Number(i.arrivalPct) || 0; }).concat([1]));

    tbody.innerHTML = sortedItems.map(function (tc, idx) {
      var uPct = Number(tc.usersPct) || 0;
      var aPct = Number(tc.arrivalPct) || 0;
      var uBarW = Math.min(100, (uPct / maxUserPct) * 100).toFixed(1);
      var aBarW = Math.min(100, (aPct / maxArrPct) * 100).toFixed(1);
      var name = tc.name || tc.userName || tc.className || "Scenario";
      var itersRaw = tc.iterations != null ? String(tc.iterations).trim() : "";
      var hasIters = itersRaw !== "" && itersRaw !== "0" && itersRaw !== "\u2013" && itersRaw !== "\u2014" && itersRaw !== "-";
      var itersNum = hasIters && /^-?\d+(?:\.\d+)?$/.test(itersRaw) ? Number(itersRaw) : NaN;
      var itersDisp = hasIters ? (Number.isFinite(itersNum) ? fmtInt(itersNum) : itersRaw) : "";
      var arrDisp = tc.arrivalRate && String(tc.arrivalRate) !== "0" ? String(tc.arrivalRate) : "0";
      var rampDisp = formatPhaseDisplay(tc.rampUpDisplay, tc.rampUp);
      var measDisp = formatPhaseDisplay(tc.measurementDisplay, tc.measurement);
      var thinkDisp = (tc.thinkTimeDisplay && String(tc.thinkTimeDisplay).trim())
        ? String(tc.thinkTimeDisplay).trim()
        : fmtThinkTime(tc.thinkTime, tc.thinkTimeDev);
      return (
        "<tr>" +
          '<td class="col-idx">' + (idx + 1) + "</td>" +
          '<td class="col-text scenario-name"' + (tc.className ? ' title="' + esc(tc.className) + '"' : "") + '><a href="transactions.html?item=' + encodeURIComponent(name) + '">' + esc(name) + "</a></td>" +
          '<td class="col-num cell-primary-num" data-val="' + parseLoadProfileSortVal(tc.users) + '">' + esc(tc.users || "0") + "</td>" +
          '<td class="col-num" data-val="' + uPct.toFixed(4) + '"><span class="pct-bar-container"><span class="pct-bar-track"><span class="pct-bar" style="width:' + uBarW + '%"></span></span><span class="pct-text">' + fmtDec(uPct, 2) + "%</span></span></td>" +
          '<td class="col-num ' + (hasIters ? "cell-primary-num" : "cell-secondary-num") + '" data-val="' + (hasIters ? parseLoadProfileSortVal(itersRaw) : "") + '">' + (hasIters ? esc(itersDisp) : "&ndash;") + "</td>" +
          '<td class="col-num cell-primary-num" data-val="' + parseLoadProfileSortVal(arrDisp) + '">' + esc(arrDisp) + "</td>" +
          '<td class="col-num" data-val="' + aPct.toFixed(4) + '"><span class="pct-bar-container"><span class="pct-bar-track"><span class="pct-bar bar-purple" style="width:' + aBarW + '%"></span></span><span class="pct-text">' + fmtDec(aPct, 2) + "%</span></span></td>" +
          (showInitialDelay
            ? '<td class="col-num cell-secondary-num" data-val="' + parsePhaseSortSec(tc.initialDelay, tc.initialDelayDisplay) + '">' + esc(formatPhaseDisplay(tc.initialDelayDisplay, tc.initialDelay)) + "</td>"
            : "") +
          '<td class="col-num cell-secondary-num" data-val="' + parsePhaseSortSec(tc.rampUp, tc.rampUpDisplay) + '">' + esc(rampDisp) + "</td>" +
          (showWarmUp
            ? '<td class="col-num cell-secondary-num" data-val="' + parsePhaseSortSec(tc.warmUp, tc.warmUpDisplay) + '">' + esc(formatPhaseDisplay(tc.warmUpDisplay, tc.warmUp)) + "</td>"
            : "") +
          '<td class="col-num cell-secondary-num" data-val="' + parsePhaseSortSec(tc.measurement, tc.measurementDisplay) + '">' + esc(measDisp) + "</td>" +
          (showShutdown
            ? '<td class="col-num cell-secondary-num" data-val="' + parsePhaseSortSec(tc.shutdown, tc.shutdownDisplay) + '">' + esc(formatPhaseDisplay(tc.shutdownDisplay, tc.shutdown)) + "</td>"
            : "") +
          '<td class="col-num cell-secondary-num" data-val="' + (Number(tc.thinkTime) || parseLoadProfileSortVal(thinkDisp)) + '">' + esc(thinkDisp) + "</td>" +
        "</tr>"
      );
    }).join("");

    if (tfoot) {
      var hasTotalUsers = totals.totalUsers !== undefined
        ? Number(totals.totalUsers) > 0
        : (totals.usersDisplay !== undefined
            ? parseLoadProfileSortVal(totals.usersDisplay) > 0
            : sortedItems.some(function (tc) { return parseLoadProfileSortVal(tc.users) > 0; }));
      var hasTotalArrival = totals.totalArrivalRate !== undefined
        ? Number(totals.totalArrivalRate) > 0
        : (totals.arrivalDisplay !== undefined
            ? parseLoadProfileSortVal(totals.arrivalDisplay) > 0
            : sortedItems.some(function (tc) { return parseLoadProfileSortVal(tc.arrivalRate) > 0; }));

      tfoot.innerHTML =
        "<tr>" +
          '<td class="col-idx">\u03a3</td>' +
          '<td class="col-text">Totals (' + fmtInt(list.length) + " scenarios configured)</td>" +
          '<td class="col-num">' + esc(totals.usersDisplay || "0") + "</td>" +
          '<td class="col-num">' + (hasTotalUsers ? "100.00%" : "\u2014") + "</td>" +
          '<td class="col-num">' + esc(totals.iterationsDisplay || "\u2013") + "</td>" +
          '<td class="col-num">' + esc(totals.arrivalDisplay || "0") + "</td>" +
          '<td class="col-num">' + (hasTotalArrival ? "100.00%" : "\u2014") + "</td>" +
          (showInitialDelay ? '<td class="col-num">' + esc(totals.initialDelayDisplay || "\u2014") + "</td>" : "") +
          '<td class="col-num">' + esc(totals.rampUpDisplay || "\u2014") + "</td>" +
          (showWarmUp ? '<td class="col-num">' + esc(totals.warmUpDisplay || "\u2014") + "</td>" : "") +
          '<td class="col-num">' + esc(totals.measurementDisplay || "\u2014") + "</td>" +
          (showShutdown ? '<td class="col-num">' + esc(totals.shutdownDisplay || "\u2014") + "</td>" : "") +
          '<td class="col-num">' + esc(totals.thinkTimeDisplay || "\u2014") + "</td>" +
        "</tr>";
    }

    if (searchInput) {
      var applyProfileFilter = function () {
        var rawQuery = searchInput.value;
        var trimmedQuery = rawQuery.trim();
        var rows = tbody.querySelectorAll ? tbody.querySelectorAll("tr") : tbody.rows;
        var count = 0;
        Array.prototype.forEach.call(rows, function (row) {
          var cell = row.querySelector(".scenario-name");
          var txt = cell ? cell.textContent : "";
          var match = matchesFilter(txt, rawQuery);
          row.hidden = !match;
          if (match) {
            count++;
            if (row.cells && row.cells[0]) row.cells[0].textContent = String(count);
          }
        });
        if (subtitleEl) {
          subtitleEl.textContent = trimmedQuery
            ? fmtInt(count) + " of " + fmtInt(list.length) + ' scenarios match "' + trimmedQuery + '"'
            : defaultSummary;
        }
      };

      searchInput.addEventListener("input", applyProfileFilter);
      searchInput.addEventListener("keydown", function (e) {
        if (e.key === "Escape" && searchInput.value) {
          e.preventDefault();
          searchInput.value = "";
          applyProfileFilter();
        }
      });
      if (searchInput.value) applyProfileFilter();
    }
  }

  var INFO_ICON_SVG =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" ' +
    'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">' +
    '<circle cx="12" cy="12" r="10"/><path d="M12 16v-4"/><path d="M12 8h.01"/></svg>';

  /**
   * Builds declarative HTML markup for an accessible `(i)` info toggletip pairing
   * `interestfor` (hover/focus/long-press) and `popovertarget` with `popovertargetaction="show"`
   * (click/tap/Enter) over a `popover="hint"` element placed right after its trigger.
   *
   * @param {string} id Unique DOM id for the popover element.
   * @param {string} ariaLabel Accessible label describing what the info button reveals.
   * @param {string} bodyHtml Safe inner HTML for the popover body.
   * @returns {string} HTML string for `.info-tip-wrap`.
   */
  function renderInfoTip(id, ariaLabel, bodyHtml) {
    var safeId = esc(id);
    var safeLabel = esc(ariaLabel || "More information");
    return (
      '<span class="info-tip-wrap">' +
        '<button type="button" class="btn-info-tip" interestfor="' + safeId + '" popovertarget="' + safeId + '" popovertargetaction="show" aria-label="' + safeLabel + '">' +
          INFO_ICON_SVG +
        "</button>" +
        '<div id="' + safeId + '" class="info-tip-popover" popover="hint">' +
          String(bodyHtml == null ? "" : bodyHtml) +
        "</div>" +
      "</span>"
    );
  }

  var supportsPopover = typeof HTMLElement !== "undefined" &&
    Object.prototype.hasOwnProperty.call(HTMLElement.prototype, "popover");
  var supportsHint = false;
  if (supportsPopover && typeof document !== "undefined") {
    var hintProbe = document.createElement("div");
    hintProbe.setAttribute("popover", "hint");
    supportsHint = hintProbe.popover === "hint";
  }
  var supportsInterestFor = typeof HTMLButtonElement !== "undefined" &&
    ("interestForElement" in HTMLButtonElement.prototype);
  var supportsAnchorPositioning = typeof window !== "undefined" &&
    window.CSS && typeof window.CSS.supports === "function" &&
    window.CSS.supports("position-area: block-end");

  var infoTipGlobalsWired = false;
  var ownedExpandedTriggers = typeof WeakSet !== "undefined" ? new WeakSet() : null;
  var wiredHintTriggers = typeof WeakSet !== "undefined" ? new WeakSet() : null;
  var wiredPopovers = typeof WeakSet !== "undefined" ? new WeakSet() : null;
  var triggerByPopover = typeof WeakMap !== "undefined" ? new WeakMap() : null;
  var tipStateByPopover = typeof WeakMap !== "undefined" ? new WeakMap() : null;

  function cssEscapeId(str) {
    if (typeof window !== "undefined" && window.CSS && typeof window.CSS.escape === "function") {
      return window.CSS.escape(str);
    }
    return String(str).replace(/([^\w-])/g, "\\$1");
  }

  function normalizeWs(str) {
    return String(str == null ? "" : str).replace(/\s+/g, " ").trim();
  }

  function getTriggerAccessibleName(el) {
    var labelledBy = el.getAttribute("aria-labelledby");
    if (labelledBy) {
      var parts = labelledBy.trim().split(/\s+/).map(function (refId) {
        var refEl = document.getElementById(refId);
        return refEl ? refEl.textContent : "";
      });
      var joined = normalizeWs(parts.join(" "));
      if (joined) return joined;
    }
    var ariaLabel = normalizeWs(el.getAttribute("aria-label"));
    if (ariaLabel) return ariaLabel;
    var text = normalizeWs(el.textContent);
    if (!text && el.querySelector) {
      var img = el.querySelector("img[alt]");
      if (img) text = normalizeWs(img.getAttribute("alt"));
    }
    if (text) return text;
    return normalizeWs(el.getAttribute("title"));
  }

  function isPopoverOpen(pop) {
    if (!pop) return false;
    if (supportsPopover) {
      try {
        return pop.matches(":popover-open");
      } catch (_) {}
    }
    return pop.classList.contains(":popover-open");
  }

  function getTipState(pop) {
    if (!tipStateByPopover) return {};
    var st = tipStateByPopover.get(pop);
    if (!st) {
      st = { openTimer: null, closeTimer: null, pinnedByClick: false };
      tipStateByPopover.set(pop, st);
    }
    return st;
  }

  function clearTipTimers(st) {
    if (!st) return;
    if (st.openTimer) { clearTimeout(st.openTimer); st.openTimer = null; }
    if (st.closeTimer) { clearTimeout(st.closeTimer); st.closeTimer = null; }
  }

  function placePopoverFallback(pop, trigger) {
    if (!pop || !trigger || supportsAnchorPositioning) return;
    var r = trigger.getBoundingClientRect();
    var vw = window.innerWidth || document.documentElement.clientWidth || 1024;
    var vh = window.innerHeight || document.documentElement.clientHeight || 768;
    var gap = 6;
    var pad = 12;

    pop.style.inset = "auto";
    pop.style.margin = "0";
    pop.style.top = "0px";
    pop.style.left = "0px";

    var pr = pop.getBoundingClientRect();
    var pw = pr.width || 280;
    var ph = pr.height || 80;

    var top = r.bottom + gap;
    if (top + ph > vh - pad && r.top - gap - ph >= pad) {
      top = r.top - gap - ph;
    } else if (top + ph > vh - pad) {
      top = Math.max(pad, vh - pad - ph);
    }

    var left = r.left;
    if (left + pw > vw - pad) {
      left = Math.max(pad, r.right - pw);
    }
    if (left + pw > vw - pad) {
      left = Math.max(pad, vw - pad - pw);
    }
    if (left < pad) left = pad;

    pop.style.top = Math.round(top) + "px";
    pop.style.left = Math.round(left) + "px";
    pop.dataset.xltTipFallbackPlaced = "1";
  }

  function resetPopoverFallbackPlacement(pop) {
    if (!pop || pop.dataset.xltTipFallbackPlaced !== "1") return;
    pop.style.top = "";
    pop.style.left = "";
    pop.style.inset = "";
    pop.style.margin = "";
    delete pop.dataset.xltTipFallbackPlaced;
  }

  function syncOwnedExpandedForPopover(pop, open) {
    if (!pop || !pop.id || !ownedExpandedTriggers) return;
    var triggers = document.querySelectorAll('[interestfor="' + cssEscapeId(pop.id) + '"]');
    Array.prototype.forEach.call(triggers, function (tr) {
      if (ownedExpandedTriggers.has(tr)) {
        tr.setAttribute("aria-expanded", open ? "true" : "false");
      }
      if (!supportsInterestFor) {
        tr.classList.toggle("interest-source", open);
      }
    });
  }

  function openTipPopover(pop, trigger) {
    if (!pop) return;
    if (triggerByPopover && trigger) triggerByPopover.set(pop, trigger);
    // Mutual exclusion across other open info popovers (mirrors popover="hint")
    Array.prototype.forEach.call(document.querySelectorAll(".info-tip-popover"), function (other) {
      if (other !== pop && isPopoverOpen(other)) {
        closeTipPopover(other);
      }
    });
    if (isPopoverOpen(pop)) {
      if (!supportsAnchorPositioning && trigger) placePopoverFallback(pop, trigger);
      return;
    }
    if (supportsPopover) {
      try {
        pop.showPopover({ source: trigger });
      } catch (_) {
        try { pop.showPopover(); } catch (__) {}
      }
    } else {
      pop.classList.add(":popover-open");
      syncOwnedExpandedForPopover(pop, true);
      placePopoverFallback(pop, trigger);
    }
  }

  function closeTipPopover(pop) {
    if (!pop) return;
    var st = getTipState(pop);
    clearTipTimers(st);
    st.pinnedByClick = false;
    if (!isPopoverOpen(pop)) return;
    if (supportsPopover) {
      try { pop.hidePopover(); } catch (_) {}
    } else {
      pop.classList.remove(":popover-open");
      resetPopoverFallbackPlacement(pop);
      syncOwnedExpandedForPopover(pop, false);
    }
  }

  function ensureInfoTipGlobals() {
    if (infoTipGlobalsWired || typeof document === "undefined") return;
    infoTipGlobalsWired = true;

    // Fallback for browsers with native popover but without popover="hint":
    // switch toggletips to popover="auto" in capturing beforetoggle so Escape & light-dismiss work.
    if (supportsPopover && !supportsHint) {
      document.addEventListener("beforetoggle", function (e) {
        var target = e.target;
        if (!target || !target.id || e.newState !== "open") return;
        if (target.getAttribute("popover") === "hint" &&
            document.querySelector('[popovertarget="' + cssEscapeId(target.id) + '"]')) {
          target.popover = "auto";
        }
      }, true);
    }

    if (supportsPopover) {
      // Single capturing toggle listener (toggle does not bubble) to keep aria-expanded
      // and non-anchor fallback placement in sync across all dismissal paths.
      document.addEventListener("toggle", function (e) {
        var target = e.target;
        if (!target || !target.id) return;
        if (!target.classList.contains("info-tip-popover") && target.getAttribute("popover") !== "hint") {
          return;
        }
        var open = e.newState === "open";
        syncOwnedExpandedForPopover(target, open);
        if (open) {
          if (!supportsAnchorPositioning) {
            var tr = (triggerByPopover && triggerByPopover.get(target)) ||
              document.querySelector('[interestfor="' + cssEscapeId(target.id) + '"]');
            if (tr) placePopoverFallback(target, tr);
          }
        } else {
          var st = getTipState(target);
          clearTipTimers(st);
          st.pinnedByClick = false;
          resetPopoverFallbackPlacement(target);
        }
      }, true);
    }

    if (!supportsAnchorPositioning) {
      var repositionOpen = function () {
        Array.prototype.forEach.call(document.querySelectorAll(".info-tip-popover"), function (pop) {
          if (!isPopoverOpen(pop)) return;
          var tr = (triggerByPopover && triggerByPopover.get(pop)) ||
            (pop.id ? document.querySelector('[interestfor="' + cssEscapeId(pop.id) + '"]') : null);
          if (tr) placePopoverFallback(pop, tr);
        });
      };
      window.addEventListener("scroll", repositionOpen, { capture: true, passive: true });
      window.addEventListener("resize", repositionOpen, { passive: true });
    }

    if (!supportsPopover) {
      document.addEventListener("click", function (e) {
        Array.prototype.forEach.call(document.querySelectorAll(".info-tip-popover"), function (pop) {
          if (!isPopoverOpen(pop)) return;
          var tr = (triggerByPopover && triggerByPopover.get(pop)) ||
            (pop.id ? document.querySelector('[interestfor="' + cssEscapeId(pop.id) + '"]') : null);
          if (!pop.contains(e.target) && !(tr && tr.contains(e.target))) {
            closeTipPopover(pop);
          }
        });
      });
      document.addEventListener("keydown", function (e) {
        if (e.key !== "Escape") return;
        Array.prototype.forEach.call(document.querySelectorAll(".info-tip-popover"), function (pop) {
          if (isPopoverOpen(pop)) closeTipPopover(pop);
        });
      });
    }
  }

  /**
   * Scans `root` (defaults to `document`) for `[interestfor]` triggers targeting `popover="hint"`
   * / `.info-tip-popover` elements, wires consistent ARIA semantics (`role="tooltip"`,
   * `aria-expanded` / `aria-describedby` / `aria-labelledby`), pairs explicit CSS anchor names when
   * native Anchor Positioning is supported, and attaches an offline WCAG 1.4.13 hover/focus
   * fallback when native `interestfor` is unavailable.
   *
   * Safe to call repeatedly after dynamically rendering sections.
   *
   * @param {Document|Element} [root=document] Subtree to scan.
   */
  function initInfoTips(root) {
    if (typeof document === "undefined") return;
    ensureInfoTipGlobals();
    var scope = root && root.querySelectorAll ? root : document;
    var triggers = scope.querySelectorAll("[interestfor]");

    Array.prototype.forEach.call(triggers, function (trigger) {
      var targetId = trigger.getAttribute("interestfor");
      if (!targetId) return;
      var pop = document.getElementById(targetId);
      if (!pop) return;
      var popAttr = pop.getAttribute("popover");
      if (popAttr !== "hint" && !pop.classList.contains("info-tip-popover")) return;

      if (triggerByPopover && !triggerByPopover.has(pop)) {
        triggerByPopover.set(pop, trigger);
      }

      // 1. ARIA wiring (respecting author-supplied attributes)
      var triggerName = getTriggerAccessibleName(trigger);
      var hintText = normalizeWs(pop.textContent);
      if (!triggerName || triggerName !== hintText) {
        if (!pop.hasAttribute("role")) {
          pop.setAttribute("role", "tooltip");
        }
        if (!triggerName) {
          if (!trigger.hasAttribute("aria-labelledby")) {
            trigger.setAttribute("aria-labelledby", targetId);
          }
        } else if (
          trigger.getAttribute("popovertarget") === targetId ||
          trigger.getAttribute("commandfor") === targetId
        ) {
          if (!trigger.hasAttribute("aria-expanded")) {
            trigger.setAttribute("aria-expanded", isPopoverOpen(pop) ? "true" : "false");
            if (ownedExpandedTriggers) ownedExpandedTriggers.add(trigger);
          }
        } else if (!trigger.hasAttribute("aria-describedby")) {
          trigger.setAttribute("aria-describedby", targetId);
        }
      }

      // 2. Explicit anchor pairing for native CSS Anchor Positioning so both click and
      //    programmatic hover showPopover() anchor to the exact trigger button.
      if (supportsAnchorPositioning && pop.classList.contains("info-tip-popover")) {
        var anchorIdent = "--xlt-tip-" + targetId.replace(/[^a-zA-Z0-9_-]/g, "-");
        if (!trigger.style.anchorName) trigger.style.anchorName = anchorIdent;
        if (!pop.style.positionAnchor) pop.style.positionAnchor = anchorIdent;
      }

      // 3. Offline progressive fallback for hover/focus when native interestfor is missing
      if (!supportsInterestFor && wiredHintTriggers && !wiredHintTriggers.has(trigger)) {
        wiredHintTriggers.add(trigger);
        var st = getTipState(pop);

        var scheduleClose = function () {
          clearTipTimers(st);
          if (st.pinnedByClick) return;
          st.closeTimer = setTimeout(function () {
            st.closeTimer = null;
            if (!st.pinnedByClick) closeTipPopover(pop);
          }, 140);
        };

        trigger.addEventListener("pointerenter", function (e) {
          if (e.pointerType === "touch") return;
          clearTipTimers(st);
          var anyOpen = Array.prototype.some.call(
            document.querySelectorAll(".info-tip-popover"),
            function (other) { return isPopoverOpen(other); }
          );
          var delay = anyOpen ? 0 : 180;
          if (delay === 0) {
            openTipPopover(pop, trigger);
          } else {
            st.openTimer = setTimeout(function () {
              st.openTimer = null;
              openTipPopover(pop, trigger);
            }, delay);
          }
        });

        trigger.addEventListener("pointerleave", function (e) {
          if (e.pointerType === "touch") return;
          scheduleClose();
        });

        trigger.addEventListener("focusin", function () {
          var isKeyboardFocus = true;
          try { isKeyboardFocus = trigger.matches(":focus-visible"); } catch (_) {}
          if (isKeyboardFocus) {
            clearTipTimers(st);
            openTipPopover(pop, trigger);
          }
        });

        trigger.addEventListener("focusout", function (e) {
          if (e.relatedTarget && (trigger.contains(e.relatedTarget) || pop.contains(e.relatedTarget))) {
            return;
          }
          if (!st.pinnedByClick) {
            closeTipPopover(pop);
          }
        });

        trigger.addEventListener("click", function () {
          clearTipTimers(st);
          if (triggerByPopover) triggerByPopover.set(pop, trigger);
          if (!supportsPopover) {
            if (isPopoverOpen(pop)) {
              closeTipPopover(pop);
            } else {
              st.pinnedByClick = true;
              openTipPopover(pop, trigger);
            }
          } else {
            st.pinnedByClick = true;
          }
        });

        if (wiredPopovers && !wiredPopovers.has(pop)) {
          wiredPopovers.add(pop);
          pop.addEventListener("pointerenter", function (e) {
            if (e.pointerType === "touch") return;
            clearTipTimers(st);
          });
          pop.addEventListener("pointerleave", function (e) {
            if (e.pointerType === "touch") return;
            scheduleClose();
          });
          pop.addEventListener("focusout", function (e) {
            var activeTr = (triggerByPopover && triggerByPopover.get(pop)) || trigger;
            if (e.relatedTarget && (pop.contains(e.relatedTarget) || (activeTr && activeTr.contains(e.relatedTarget)))) {
              return;
            }
            if (!st.pinnedByClick) {
              closeTipPopover(pop);
            }
          });
        }
      }
    });
  }

  // Shared top-layer + viewport-clamped controller for +(N-2) label overflow popovers
  var labelPopoverSeq = 0;
  var activeLabelWrap = null;
  var labelCloseTimer = null;
  var labelPopoversInitialized = false;

  function renderLabelPills(labels) {
    if (!labels || !labels.length) return "";
    var visible = labels.slice(0, 2).map(function (lbl) {
      return '<span class="label-chip">' + esc(lbl) + "</span>";
    }).join("");
    var more = "";
    if (labels.length >= 3) {
      var rest = labels.slice(2);
      var popId = "lbl-pop-" + (++labelPopoverSeq);
      more =
        '<span class="label-more-wrap">' +
          '<button type="button" class="label-chip-more" aria-label="' + labels.length + ' labels" aria-describedby="' + popId + '" aria-expanded="false">+' + rest.length + "</button>" +
          '<span role="tooltip" id="' + popId + '" class="label-chip-popover" popover="manual">' +
            rest.map(function (l) { return '<span class="label-chip">' + esc(l) + "</span>"; }).join("") +
          "</span>" +
        "</span>";
    }
    return '<div class="labels-cell-wrap">' + visible + more + "</div>";
  }

  function clearLabelCloseTimer() {
    if (labelCloseTimer) {
      clearTimeout(labelCloseTimer);
      labelCloseTimer = null;
    }
  }

  function closeLabelPopover(wrap) {
    clearLabelCloseTimer();
    if (!wrap) return;
    wrap.classList.remove("is-open");
    var btn = wrap.querySelector ? wrap.querySelector(".label-chip-more") : null;
    var pop = wrap.querySelector ? wrap.querySelector(".label-chip-popover") : null;
    if (btn) btn.setAttribute("aria-expanded", "false");
    if (pop && typeof pop.hidePopover === "function") {
      try { pop.hidePopover(); } catch (_) {}
    }
    if (activeLabelWrap === wrap) {
      activeLabelWrap = null;
    }
  }

  function positionLabelPopover(wrap) {
    if (!wrap || !wrap.isConnected) return;
    var btn = wrap.querySelector(".label-chip-more");
    var pop = wrap.querySelector(".label-chip-popover");
    if (!btn || !pop) return;
    var r = btn.getBoundingClientRect();
    if (r.width === 0 && r.height === 0) {
      closeLabelPopover(wrap);
      return;
    }
    var vw = window.innerWidth || document.documentElement.clientWidth || 1024;
    var vh = window.innerHeight || document.documentElement.clientHeight || 768;
    if (r.bottom <= 0 || r.top >= vh || r.right <= 0 || r.left >= vw) {
      closeLabelPopover(wrap);
      return;
    }
    var scrollClip = btn.closest ? btn.closest(".table-scroll") : null;
    if (scrollClip) {
      var cr = scrollClip.getBoundingClientRect();
      if (r.bottom <= cr.top || r.top >= cr.bottom || r.right <= cr.left || r.left >= cr.right) {
        closeLabelPopover(wrap);
        return;
      }
    }
    pop.style.top = "0px";
    pop.style.left = "0px";
    var pr = pop.getBoundingClientRect();
    var pw = pr.width || 180;
    var ph = pr.height || 34;
    var gap = 5;
    var pad = 8;
    var top = r.bottom + gap;
    if (top + ph > vh - pad && r.top - gap - ph >= pad) {
      top = r.top - gap - ph;
    } else if (top + ph > vh - pad) {
      top = Math.max(pad, vh - pad - ph);
    }
    var left = Math.max(pad, Math.min(r.left, vw - pw - pad));
    pop.style.top = Math.round(top) + "px";
    pop.style.left = Math.round(left) + "px";
  }

  function openLabelPopover(wrap) {
    clearLabelCloseTimer();
    if (!wrap || wrap.classList.contains("is-dismissed")) return;
    if (activeLabelWrap === wrap && wrap.classList.contains("is-open")) {
      return;
    }
    if (activeLabelWrap && activeLabelWrap !== wrap) {
      closeLabelPopover(activeLabelWrap);
    }
    activeLabelWrap = wrap;
    wrap.classList.add("is-open");
    var btn = wrap.querySelector(".label-chip-more");
    var pop = wrap.querySelector(".label-chip-popover");
    if (btn) btn.setAttribute("aria-expanded", "true");
    if (pop && typeof pop.showPopover === "function") {
      try { pop.showPopover(); } catch (_) {}
    }
    positionLabelPopover(wrap);
  }

  function hasOpenLabelPopover() {
    return Boolean(activeLabelWrap && activeLabelWrap.isConnected && activeLabelWrap.classList.contains("is-open"));
  }

  function initLabelPopovers() {
    if (labelPopoversInitialized || typeof document === "undefined") return;
    labelPopoversInitialized = true;

    document.addEventListener("pointerover", function (e) {
      if (e.pointerType === "touch") return;
      var wrap = e.target && e.target.closest ? e.target.closest(".label-more-wrap") : null;
      if (wrap) {
        openLabelPopover(wrap);
      }
    });

    document.addEventListener("pointerout", function (e) {
      if (e.pointerType === "touch") return;
      var wrap = e.target && e.target.closest ? e.target.closest(".label-more-wrap") : null;
      if (wrap && (!e.relatedTarget || !wrap.contains(e.relatedTarget))) {
        wrap.classList.remove("is-dismissed");
        clearLabelCloseTimer();
        labelCloseTimer = setTimeout(function () {
          labelCloseTimer = null;
          if (activeLabelWrap === wrap && !wrap.contains(document.activeElement)) {
            closeLabelPopover(wrap);
          }
        }, 180);
      }
    });

    document.addEventListener("focusin", function (e) {
      var wrap = e.target && e.target.closest ? e.target.closest(".label-more-wrap") : null;
      if (wrap) {
        openLabelPopover(wrap);
      }
    });

    document.addEventListener("focusout", function (e) {
      var wrap = e.target && e.target.closest ? e.target.closest(".label-more-wrap") : null;
      if (wrap && (!e.relatedTarget || !wrap.contains(e.relatedTarget))) {
        wrap.classList.remove("is-dismissed");
        closeLabelPopover(wrap);
      }
    });

    document.addEventListener("keydown", function (e) {
      if (e.key !== "Escape") return;
      if (activeLabelWrap && activeLabelWrap.isConnected) {
        e.stopPropagation();
        activeLabelWrap.classList.add("is-dismissed");
        closeLabelPopover(activeLabelWrap);
      }
    }, true);

    document.addEventListener("click", function (e) {
      var moreBtn = e.target && e.target.closest ? e.target.closest(".label-chip-more") : null;
      if (moreBtn) {
        e.stopPropagation();
        var wrap = moreBtn.closest(".label-more-wrap");
        if (wrap) {
          wrap.classList.remove("is-dismissed");
          openLabelPopover(wrap);
        }
        moreBtn.focus();
        return;
      }
      if (activeLabelWrap && (!e.target || !activeLabelWrap.contains(e.target))) {
        closeLabelPopover(activeLabelWrap);
      }
    });

    if (typeof window !== "undefined") {
      var syncActiveLabelPos = function () {
        if (activeLabelWrap) {
          if (!activeLabelWrap.isConnected) {
            activeLabelWrap = null;
          } else {
            positionLabelPopover(activeLabelWrap);
          }
        }
      };
      window.addEventListener("scroll", syncActiveLabelPos, { capture: true, passive: true });
      window.addEventListener("resize", syncActiveLabelPos, { passive: true });
    }
  }

  if (typeof document !== "undefined") {
    initLabelPopovers();
    document.addEventListener("DOMContentLoaded", function () {
      initInfoTips(document);
    });
  }

  window.XLT_UI = {
    collator: collator,
    esc: esc,
    fmtInt: fmtInt,
    fmtIntOrDash: fmtIntOrDash,
    fmtDec: fmtDec,
    fmtDecOrDash: fmtDecOrDash,
    fmtCompact: fmtCompact,
    fmtBytesParts: fmtBytesParts,
    fmtBytes: fmtBytes,
    fmtDurationHms: fmtDurationHms,
    fmtThinkTime: fmtThinkTime,
    getPercentile: getPercentile,
    getConfiguredPercentiles: getConfiguredPercentiles,
    pickRepresentativePercentile: pickRepresentativePercentile,
    partitionPercentilesForKpis: partitionPercentilesForKpis,
    matchesFilter: matchesFilter,
    safeHref: safeHref,
    sanitizeRichHtml: sanitizeRichHtml,
    copyTextToClipboard: copyTextToClipboard,
    renderLoadProfileTable: renderLoadProfileTable,
    renderLabelPills: renderLabelPills,
    initLabelPopovers: initLabelPopovers,
    hasOpenLabelPopover: hasOpenLabelPopover,
    INFO_ICON_SVG: INFO_ICON_SVG,
    renderInfoTip: renderInfoTip,
    initInfoTips: initInfoTips
  };
})();
