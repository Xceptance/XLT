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
 * XLT Modern Diff Report — Interactive ECharts 6 Dynamic Comparison Overlay Engine
 * (`window.XltComparisonDynamicChart`)
 *
 * Powers both:
 * 1. Per-entity high-resolution Timeline Overlays in `comparison-workbench.js`
 *    (loaded lazily from self-contained `charts/series/r<runIdx>-<section>-<n>.js` shards)
 * 2. Whole-run Overview Timeline Overlays in `comparison-overview.js`
 *    (rendered directly from `window.XLT_OVERVIEW.timeSeries`)
 *
 * Features:
 * - Works identically over `http(s)://` and offline `file:///` via self-registering batch scripts
 *   (`window.__xltRegisterComparisonSeriesBatch(runIdx, map)`).
 * - Aligns two runs by Elapsed Time (`+MM:SS` / `+H:MM:SS`) or Normalized Run Progress (`0%–100%`).
 * - Supports Overlay (A vs B) and Delta (`B − A`) views with piecewise regression/improvement shading,
 *   centered moving-average smoothing, optional Min–Max envelopes, Count/s & Errors/s overlays,
 *   drag-to-zoom, and a zoom-aware live window summary strip.
 */
(function () {
  "use strict";

  var CHART_FONT_FAMILY = '"Roboto Condensed", Roboto, sans-serif';
  var DEFAULT_MAX_DELTA_POINTS = 260;
  var OVERVIEW_GRID_GROUP = "xlt-cmp-overview-grid";

  /** Maps DOM stage containers to their initialized ECharts instance. */
  var instances = new WeakMap();
  /** Maps DOM stage containers to their ResizeObserver. */
  var observers = new WeakMap();
  /** Monotonic per-container render tokens to discard stale async shard callbacks. */
  var renderTokens = new WeakMap();
  /** Maps DOM stage containers to their last render state for live re-theme / re-render. */
  var renderSpecs = new WeakMap();
  /** Tracks mounted containers so theme switches and print events update them automatically. */
  var activeContainers = new Set();
  /** Tracks active overview grid config so theme/print refreshes re-render the 2x2 grid cleanly. */
  var activeOverviewGrid = null;

  /** Decoded per-run series cache keyed by `runIdx + "|" + normKey`. */
  var cache = Object.create(null);
  /** Transient landing store populated by `charts/series/r<runIdx>-*.js` shards. */
  var seriesStore = Object.create(null);
  /** Deduplicates concurrent shard `<script>` loads keyed by shard URL. */
  var inflightShards = Object.create(null);
  /** Tracks already-loaded shard URLs for the page session. */
  var loadedShards = Object.create(null);

  /** Shared user preferences persisted per page session (within memory). */
  var userPrefs = {
    viewMode: "overlay", // "overlay" | "delta"
    alignMode: "elapsed", // "elapsed" | "progress"
    showMean: true,
    showSmooth: false,
    showMinMax: false,
    showRate: false,
    showErrors: true
  };

  function esc(s) {
    if (window.XLT_UI && typeof window.XLT_UI.esc === "function") {
      return window.XLT_UI.esc(s);
    }
    return String(s == null ? "" : s)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function fmtInt(n, fb) {
    if (window.XLT_UI && typeof window.XLT_UI.fmtInt === "function") {
      return window.XLT_UI.fmtInt(n, fb);
    }
    if (n === null || n === undefined || n === "" || Number.isNaN(Number(n))) return fb !== undefined ? fb : "—";
    return Math.round(Number(n)).toLocaleString("en-US");
  }

  function fmtDec(n, digits, fb) {
    if (window.XLT_UI && typeof window.XLT_UI.fmtDec === "function") {
      return window.XLT_UI.fmtDec(n, digits, fb);
    }
    if (n === null || n === undefined || n === "" || Number.isNaN(Number(n))) return fb !== undefined ? fb : "—";
    return Number(n).toLocaleString("en-US", {
      minimumFractionDigits: digits,
      maximumFractionDigits: digits
    });
  }

  function normalizeSeriesKey(url, isRawKey) {
    var clean = String(url == null ? "" : url).trim();
    if (!isRawKey) {
      clean = clean.replace(/[?#].*$/, "");
    }
    clean = clean.replace(/^(?:\.\/)+/, "");
    return clean
      .split("/")
      .map(function (seg) {
        try {
          return decodeURIComponent(seg);
        } catch (_) {
          return seg;
        }
      })
      .join("/");
  }

  function cacheKey(runIdx, normKey) {
    return String(runIdx) + "|" + normKey;
  }

  function decodeSeriesPayload(payload) {
    if (Array.isArray(payload)) {
      return payload;
    }
    if (payload && typeof payload === "object" && Array.isArray(payload.d)) {
      var t = Number(payload.t0) || 0;
      var scale = Number(payload.s) || 1;
      var rows = payload.d;
      var out = new Array(rows.length);
      for (var i = 0; i < rows.length; i++) {
        var r = rows[i];
        t += (Number(r[0]) || 0) * scale;
        out[i] = [t, r[1], r[2], r[3], r[4]];
      }
      return out;
    }
    return [];
  }

  function consumeStoredSeries(runIdx, normKey) {
    var ck = cacheKey(runIdx, normKey);
    if (!Object.prototype.hasOwnProperty.call(seriesStore, ck)) {
      return null;
    }
    var decoded = decodeSeriesPayload(seriesStore[ck]);
    delete seriesStore[ck];
    cache[ck] = decoded;
    return decoded;
  }

  window.__xltRegisterComparisonSeriesBatch = function (runIdx, map) {
    if (!map || typeof map !== "object") return;
    var rIdx = Number(runIdx);
    if (!Number.isFinite(rIdx)) return;
    var keys = Object.keys(map);
    for (var i = 0; i < keys.length; i++) {
      var nk = normalizeSeriesKey(keys[i], true);
      seriesStore[cacheKey(rIdx, nk)] = map[keys[i]];
    }
  };

  function loadShardScript(shardUrl) {
    if (loadedShards[shardUrl]) {
      return Promise.resolve();
    }
    if (inflightShards[shardUrl]) {
      return inflightShards[shardUrl];
    }

    var promise = new Promise(function (resolve, reject) {
      var script = document.createElement("script");
      script.async = true;
      script.src = shardUrl;

      function cleanup() {
        script.onload = null;
        script.onerror = null;
        if (script.parentNode) {
          script.parentNode.removeChild(script);
        }
        delete inflightShards[shardUrl];
      }

      script.onload = function () {
        loadedShards[shardUrl] = true;
        cleanup();
        resolve();
      };

      script.onerror = function () {
        cleanup();
        reject(new Error("Failed to load " + shardUrl));
      };

      (document.head || document.documentElement).appendChild(script);
    });

    inflightShards[shardUrl] = promise;
    return promise;
  }

  function fetchRunSeries(runIdx, seriesKey, shardUrl) {
    if (!seriesKey || !shardUrl) {
      return Promise.resolve(null);
    }
    var normKey = normalizeSeriesKey(seriesKey);
    var ck = cacheKey(runIdx, normKey);
    if (Object.prototype.hasOwnProperty.call(cache, ck)) {
      return Promise.resolve(cache[ck]);
    }
    var stored = consumeStoredSeries(runIdx, normKey);
    if (stored !== null) {
      return Promise.resolve(stored);
    }
    return loadShardScript(shardUrl).then(function () {
      if (Object.prototype.hasOwnProperty.call(cache, ck)) {
        return cache[ck];
      }
      var fromShard = consumeStoredSeries(runIdx, normKey);
      if (fromShard !== null) {
        return fromShard;
      }
      return null;
    });
  }

  // =========================================================================
  // Time Formatting & Timezone Helpers
  // =========================================================================

  function resolveRunTimezone(run) {
    var startStr = run && run.startTime ? String(run.startTime).trim() : "";
    var startMs = run && run.startTimeMs != null ? Number(run.startTimeMs) : NaN;
    var tzLabel = "";
    var tzOffset = NaN;

    if (startStr) {
      var mTz = /^\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}(?:[.,]\d+)?\s+(.+)$/.exec(startStr);
      if (mTz && mTz[1]) {
        tzLabel = mTz[1].trim();
      }
      var m = /^(\d{4})-(\d{2})-(\d{2})\s+(\d{2}):(\d{2}):(\d{2})/.exec(startStr);
      if (Number.isFinite(startMs) && startMs > 0 && m) {
        var utcWall = Date.UTC(
          Number(m[1]), Number(m[2]) - 1, Number(m[3]),
          Number(m[4]), Number(m[5]), Number(m[6])
        );
        tzOffset = Math.round((utcWall - startMs) / 60000) * 60000;
      }
    }

    return {
      tzLabel: tzLabel || "UTC",
      tzOffset: Number.isFinite(tzOffset) ? tzOffset : 0
    };
  }

  function formatWallClock(tsMs, tzInfo) {
    if (!Number.isFinite(tsMs) || tsMs <= 0) return "";
    var d = new Date(tsMs + ((tzInfo && tzInfo.tzOffset) || 0));
    var hh = String(d.getUTCHours()).padStart(2, "0");
    var mm = String(d.getUTCMinutes()).padStart(2, "0");
    var ss = String(d.getUTCSeconds()).padStart(2, "0");
    return hh + ":" + mm + ":" + ss + (tzInfo && tzInfo.tzLabel ? " " + tzInfo.tzLabel : "");
  }

  function formatElapsed(sec) {
    if (!Number.isFinite(sec)) return "—";
    var neg = sec < 0;
    var total = Math.round(Math.abs(sec));
    var h = Math.floor(total / 3600);
    var m = Math.floor((total % 3600) / 60);
    var s = total % 60;
    var body = h > 0
      ? (h + ":" + String(m).padStart(2, "0") + ":" + String(s).padStart(2, "0"))
      : (String(m).padStart(2, "0") + ":" + String(s).padStart(2, "0"));
    return (neg ? "-" : "+") + body;
  }

  function formatAxisCoord(x, alignMode) {
    if (!Number.isFinite(x)) return "—";
    if (alignMode === "progress") {
      return fmtDec(x, x >= 100 || x <= 0 || Math.abs(x - Math.round(x)) < 0.05 ? 0 : 1) + "%";
    }
    return formatElapsed(x);
  }

  // =========================================================================
  // Series Normalization, Smoothing, Alignment & Delta Computation
  // =========================================================================

  /**
   * Converts raw entity tuples `[[tsMs, mean, min, max, cps], ...]` into normalized points
   * `{ x, elapsedSec, tsMs, mean, min, max, rate, errRate }` in the active `alignMode`.
   */
  function normalizeEntitySeries(rows, run, alignMode) {
    if (!Array.isArray(rows) || !rows.length) return [];

    var firstTs = Number(rows[0][0]);
    var lastTs = Number(rows[rows.length - 1][0]);
    var runStartMs = run && Number(run.startTimeMs) > 0 ? Number(run.startTimeMs) : firstTs;
    // Guard against mismatched synthetic metadata (> 24h away from actual series timestamps)
    if (!Number.isFinite(runStartMs) || Math.abs(firstTs - runStartMs) > 86400000) {
      runStartMs = firstTs;
    }
    var rawSpanSec = Math.max(1, (lastTs - runStartMs) / 1000);
    var durationSec = run && Number(run.durationSec) > 0 ? Math.max(Number(run.durationSec), rawSpanSec) : rawSpanSec;

    var out = new Array(rows.length);
    for (var i = 0; i < rows.length; i++) {
      var r = rows[i];
      var ts = Number(r[0]);
      var elapsed = (ts - runStartMs) / 1000;
      if (elapsed < 0 && elapsed > -10) elapsed = 0;
      var x = alignMode === "progress" ? Math.max(0, Math.min(100, (elapsed / durationSec) * 100)) : elapsed;
      var mean = Number(r[1]);
      var min = Number(r[2]);
      var max = Number(r[3]);
      var rate = Number(r[4]);
      out[i] = {
        x: x,
        elapsedSec: elapsed,
        tsMs: ts,
        mean: Number.isFinite(mean) ? mean : null,
        min: Number.isFinite(min) ? min : null,
        max: Number.isFinite(max) ? max : null,
        rate: Number.isFinite(rate) ? rate : null,
        errRate: null
      };
    }
    return out;
  }

  /**
   * Converts `<summary><timeSeries>` rows `[elapsed, txMean, txCps, txErrPs, actMean, actCps, actErrPs, reqMean, reqCps, reqErrPs]`
   * for a specific tier (`transactions` | `actions` | `requests`) into normalized points.
   */
  function normalizeOverviewSeries(tsObj, tier, run, alignMode) {
    if (!tsObj || !Array.isArray(tsObj.rows) || !tsObj.rows.length) return [];
    var rows = tsObj.rows;
    var offset = tier === "actions" ? 4 : (tier === "requests" ? 7 : 1);
    var runStartMs = run && Number(run.startTimeMs) > 0 ? Number(run.startTimeMs) : 0;
    var lastElapsed = Number(rows[rows.length - 1][0]) || 0;
    var interval = Number(tsObj.interval) || 0;
    var durationSec = run && Number(run.durationSec) > 0
      ? Number(run.durationSec)
      : Math.max(1, lastElapsed + interval);

    var out = new Array(rows.length);
    for (var i = 0; i < rows.length; i++) {
      var r = rows[i];
      var elapsed = Number(r[0]) || 0;
      var x = alignMode === "progress" ? Math.max(0, Math.min(100, (elapsed / durationSec) * 100)) : elapsed;
      var mean = Number(r[offset]);
      var rate = Number(r[offset + 1]);
      var errRate = Number(r[offset + 2]);
      // In TimeSeriesDownsampler, empty buckets have mean === 0 and rate === 0; treat as gap for mean
      var isGap = mean === 0 && rate === 0 && errRate === 0;
      out[i] = {
        x: x,
        elapsedSec: elapsed,
        tsMs: runStartMs > 0 ? runStartMs + elapsed * 1000 : 0,
        mean: (!isGap && Number.isFinite(mean)) ? mean : null,
        min: null,
        max: null,
        rate: Number.isFinite(rate) ? rate : null,
        errRate: Number.isFinite(errRate) ? errRate : null
      };
    }
    return out;
  }

  /**
   * Computes a centered moving average over an array of `[x, y]` pairs, preserving null gaps.
   */
  function smoothPairs(pairs, windowSize) {
    if (!pairs || pairs.length < 3) return pairs ? pairs.slice() : [];
    var w = Math.max(3, Math.min(13, windowSize || Math.round(pairs.length / 28) * 2 + 3));
    if (w % 2 === 0) w += 1;
    var half = Math.floor(w / 2);
    var out = new Array(pairs.length);
    for (var i = 0; i < pairs.length; i++) {
      var y0 = pairs[i][1];
      if (y0 === null || y0 === undefined || !Number.isFinite(y0)) {
        out[i] = [pairs[i][0], null];
        continue;
      }
      var sum = 0;
      var cnt = 0;
      var lo = Math.max(0, i - half);
      var hi = Math.min(pairs.length - 1, i + half);
      for (var j = lo; j <= hi; j++) {
        var v = pairs[j][1];
        if (v !== null && v !== undefined && Number.isFinite(v)) {
          sum += v;
          cnt++;
        }
      }
      out[i] = [pairs[i][0], cnt > 0 ? Math.round((sum / cnt) * 100) / 100 : null];
    }
    return out;
  }

  /**
   * Binary-searches the point in `pts` (sorted by `x`) closest to `targetX` within `maxDist`.
   */
  function findNearestPoint(pts, targetX, maxDist) {
    if (!pts || !pts.length || !Number.isFinite(targetX)) return null;
    var lo = 0;
    var hi = pts.length - 1;
    while (lo < hi) {
      var mid = (lo + hi) >> 1;
      if (pts[mid].x < targetX) lo = mid + 1;
      else hi = mid;
    }
    var best = pts[lo];
    var bestDist = Math.abs(best.x - targetX);
    if (lo > 0) {
      var prev = pts[lo - 1];
      var dPrev = Math.abs(prev.x - targetX);
      if (dPrev < bestDist) {
        best = prev;
        bestDist = dPrev;
      }
    }
    return bestDist <= maxDist ? best : null;
  }

  function estimateMaxGap(pts) {
    if (!pts || pts.length < 2) return Infinity;
    var span = pts[pts.length - 1].x - pts[0].x;
    var avgStep = span / Math.max(1, pts.length - 1);
    return Math.max(avgStep * 3.5, 1e-6);
  }

  /**
   * Linearly interpolates `field` from `pts` at `targetX`, returning `null` outside bounds or across large gaps.
   */
  function interpolateAt(pts, field, targetX, maxGap) {
    if (!pts || !pts.length || !Number.isFinite(targetX)) return null;
    if (targetX < pts[0].x || targetX > pts[pts.length - 1].x) return null;
    var lo = 0;
    var hi = pts.length - 1;
    while (lo < hi) {
      var mid = (lo + hi) >> 1;
      if (pts[mid].x < targetX) lo = mid + 1;
      else hi = mid;
    }
    if (Math.abs(pts[lo].x - targetX) < 1e-9) {
      var exact = pts[lo][field];
      return exact !== null && Number.isFinite(exact) ? exact : null;
    }
    if (lo === 0) return null;
    var p0 = pts[lo - 1];
    var p1 = pts[lo];
    if ((p1.x - p0.x) > maxGap) return null;
    var v0 = p0[field];
    var v1 = p1[field];
    if (v0 === null || v1 === null || !Number.isFinite(v0) || !Number.isFinite(v1)) return null;
    var t = (targetX - p0.x) / Math.max(1e-9, p1.x - p0.x);
    return v0 + (v1 - v0) * t;
  }

  /**
   * Builds a shared aligned Delta (`B − A`) curve over the overlapping X range of `ptsA` and `ptsB`.
   */
  function buildDeltaSeries(ptsA, ptsB) {
    if (!ptsA || !ptsA.length || !ptsB || !ptsB.length) return [];
    var startX = Math.max(ptsA[0].x, ptsB[0].x);
    var endX = Math.min(ptsA[ptsA.length - 1].x, ptsB[ptsB.length - 1].x);
    if (endX <= startX) return [];

    var count = Math.max(24, Math.min(DEFAULT_MAX_DELTA_POINTS, Math.max(ptsA.length, ptsB.length)));
    var gapA = estimateMaxGap(ptsA);
    var gapB = estimateMaxGap(ptsB);
    var out = new Array(count);

    for (var i = 0; i < count; i++) {
      var x = startX + ((endX - startX) * i) / (count - 1);
      var mA = interpolateAt(ptsA, "mean", x, gapA);
      var mB = interpolateAt(ptsB, "mean", x, gapB);
      var delta = (mA !== null && mB !== null) ? Math.round((mB - mA) * 100) / 100 : null;
      var pct = (mA !== null && mB !== null && mA > 0) ? ((mB - mA) / mA) * 100 : null;
      var rA = interpolateAt(ptsA, "rate", x, gapA);
      var rB = interpolateAt(ptsB, "rate", x, gapB);
      var eA = interpolateAt(ptsA, "errRate", x, gapA);
      var eB = interpolateAt(ptsB, "errRate", x, gapB);
      out[i] = {
        x: x,
        meanA: mA,
        meanB: mB,
        delta: delta,
        pct: pct,
        rateA: rA,
        rateB: rB,
        errA: eA,
        errB: eB
      };
    }
    return out;
  }

  /**
   * Splits a signed `[x, y]` delta curve into `{ pos, neg }` series with exact linear zero-crossing
   * points inserted whenever adjacent samples cross `y = 0`, so positive and negative line/area
   * segments meet seamlessly at the zero axis without relying on ECharts visualMap gradients.
   */
  function splitSignedPairs(pairs) {
    var pos = [];
    var neg = [];
    if (!pairs || !pairs.length) return { pos: pos, neg: neg };

    for (var i = 0; i < pairs.length; i++) {
      var x = pairs[i][0];
      var y = pairs[i][1];
      if (y === null || y === undefined || !Number.isFinite(y)) {
        pos.push([x, null]);
        neg.push([x, null]);
        continue;
      }
      if (i > 0) {
        var px = pairs[i - 1][0];
        var py = pairs[i - 1][1];
        if (py !== null && py !== undefined && Number.isFinite(py) && ((py > 0 && y < 0) || (py < 0 && y > 0))) {
          var t = py / (py - y);
          var zx = px + (x - px) * t;
          pos.push([zx, 0]);
          neg.push([zx, 0]);
        }
      }
      if (y > 0) {
        pos.push([x, y]);
        neg.push([x, null]);
      } else if (y < 0) {
        pos.push([x, null]);
        neg.push([x, y]);
      } else {
        pos.push([x, 0]);
        neg.push([x, 0]);
      }
    }
    return { pos: pos, neg: neg };
  }

  /**
   * Computes live summary statistics inside an optional `[minX, maxX]` zoom window.
   */
  function computeWindowStats(ptsA, ptsB, deltaPts, minX, maxX) {
    var lo = Number.isFinite(minX) ? minX : -Infinity;
    var hi = Number.isFinite(maxX) ? maxX : Infinity;

    var sumA = 0, cntA = 0, sumRateA = 0, cntRateA = 0;
    for (var i = 0; i < ptsA.length; i++) {
      var pa = ptsA[i];
      if (pa.x < lo || pa.x > hi) continue;
      if (pa.mean !== null) { sumA += pa.mean; cntA++; }
      if (pa.rate !== null) { sumRateA += pa.rate; cntRateA++; }
    }

    var sumB = 0, cntB = 0, sumRateB = 0, cntRateB = 0;
    for (var j = 0; j < ptsB.length; j++) {
      var pb = ptsB[j];
      if (pb.x < lo || pb.x > hi) continue;
      if (pb.mean !== null) { sumB += pb.mean; cntB++; }
      if (pb.rate !== null) { sumRateB += pb.rate; cntRateB++; }
    }

    var avgA = cntA > 0 ? sumA / cntA : null;
    var avgB = cntB > 0 ? sumB / cntB : null;
    var avgRateA = cntRateA > 0 ? sumRateA / cntRateA : null;
    var avgRateB = cntRateB > 0 ? sumRateB / cntRateB : null;

    var peakPos = null;
    var peakNeg = null;
    for (var k = 0; k < deltaPts.length; k++) {
      var dp = deltaPts[k];
      if (dp.x < lo || dp.x > hi || dp.delta === null) continue;
      if (dp.delta > 0 && (!peakPos || dp.delta > peakPos.delta)) peakPos = dp;
      if (dp.delta < 0 && (!peakNeg || dp.delta < peakNeg.delta)) peakNeg = dp;
    }

    return {
      avgA: avgA,
      avgB: avgB,
      avgRateA: avgRateA,
      avgRateB: avgRateB,
      peakPos: peakPos,
      peakNeg: peakNeg
    };
  }

  // =========================================================================
  // Theme Palette
  // =========================================================================

  function themePalette(forceLight) {
    var dark = !forceLight && document.documentElement.classList.contains("dark-theme");
    return {
      dark: dark,
      title: dark ? "#f4f4f5" : "#18181b",
      text: dark ? "#d4d4d8" : "#3f3f46",
      muted: dark ? "#a1a1aa" : "#52525b",
      axis: dark ? "#525866" : "#a1a1aa",
      splitX: dark ? "#272a30" : "#e4e4e7",
      splitY: dark ? "#2e323a" : "#d4d4d8",
      tipBg: dark ? "rgba(24, 26, 31, 0.96)" : "rgba(255,255,255,0.97)",
      tipBorder: dark ? "#393e47" : "#d4d4d8",
      tipText: dark ? "#f4f4f5" : "#18181b",
      pointerLabelBg: dark ? "#272a30" : "#52525b",
      base: dark ? "#60a5fa" : "#244b73",
      baseFaint: dark ? "rgba(96, 165, 250, 0.28)" : "rgba(36, 75, 115, 0.24)",
      baseBand: dark ? "rgba(96, 165, 250, 0.14)" : "rgba(36, 75, 115, 0.11)",
      target: dark ? "#fb923c" : "#e07000",
      targetFaint: dark ? "rgba(251, 146, 60, 0.28)" : "rgba(224, 112, 0, 0.24)",
      targetBand: dark ? "rgba(251, 146, 60, 0.14)" : "rgba(224, 112, 0, 0.11)",
      deltaSlow: dark ? "#f87171" : "#dc2626",
      deltaSlowArea: dark ? "rgba(248, 113, 113, 0.22)" : "rgba(220, 38, 38, 0.14)",
      deltaFast: dark ? "#4ade80" : "#16a34a",
      deltaFastArea: dark ? "rgba(74, 222, 128, 0.20)" : "rgba(22, 163, 74, 0.14)",
      errBase: dark ? "#f472b6" : "#9d174d",
      errTarget: dark ? "#f87171" : "#dc2626",
      rateBase: dark ? "#93c5fd" : "#3b82f6",
      rateTarget: dark ? "#fdba74" : "#c2410c",
      loadingMask: dark ? "rgba(18, 18, 18, 0.82)" : "rgba(255, 255, 255, 0.82)",
      sliderBg: dark ? "rgba(24, 26, 31, 0.9)" : "rgba(244, 244, 245, 0.72)",
      sliderBorder: dark ? "#393e47" : "#d4d4d8",
      sliderFiller: dark ? "rgba(96, 165, 250, 0.22)" : "rgba(36, 75, 115, 0.16)",
      sliderHandle: dark ? "#272a30" : "#ffffff",
      sliderDataLine: dark ? "#525866" : "#a1a1aa",
      sliderDataArea: dark ? "rgba(82, 88, 102, 0.3)" : "rgba(161, 161, 170, 0.25)"
    };
  }

  // =========================================================================
  // Accessible Overlay Toolbar & Live Window Summary Strip
  // =========================================================================

  function renderOverlayToolbar(barEl, opts) {
    if (!barEl) return;
    opts = opts || {};
    var hasBoth = Boolean(opts.hasBoth);
    var hasMinMax = Boolean(opts.hasMinMax);
    var hasErrors = Boolean(opts.hasErrors);
    var pal = themePalette(false);

    var effectiveView = hasBoth ? userPrefs.viewMode : "overlay";
    var isDelta = effectiveView === "delta";

    var sig = [
      hasBoth ? "1" : "0",
      hasMinMax ? "1" : "0",
      hasErrors ? "1" : "0"
    ].join(":");

    if (barEl.getAttribute("data-ov-sig") !== sig) {
      var html = [];
      html.push('<span class="cmp-series-label" aria-hidden="true">View</span>');
      html.push(
        '<div role="group" class="cmp-series-group" aria-label="Comparison chart mode">' +
          '<button type="button" class="cmp-series-btn" data-ov-view="overlay" aria-pressed="true" style="--swatch-color:' + esc(pal.base) + '">' +
            '<span>Overlay</span>' +
          "</button>" +
          '<button type="button" class="cmp-series-btn" data-ov-view="delta" aria-pressed="false"' +
            (hasBoth ? "" : ' aria-disabled="true" title="Both runs need time-series data to plot Delta (B − A)"') +
            ' style="--swatch-color:' + esc(pal.deltaSlow) + '">' +
            '<span>Delta (B − A)</span>' +
          "</button>" +
        "</div>"
      );

      html.push('<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>');
      html.push('<span class="cmp-series-label" aria-hidden="true">Layers</span>');

      var layerBtns = [];
      layerBtns.push(
        '<button type="button" class="cmp-series-btn" data-ov-layer="mean" aria-pressed="true" style="--swatch-color:' + esc(pal.base) + '">' +
          '<span class="cmp-series-swatch is-line" aria-hidden="true"></span>' +
          '<span>Mean</span>' +
        "</button>"
      );
      layerBtns.push(
        '<button type="button" class="cmp-series-btn" data-ov-layer="smooth" aria-pressed="false" style="--swatch-color:' + esc(pal.target) + '" title="Overlay centered moving average to highlight trends">' +
          '<span class="cmp-series-swatch is-line" aria-hidden="true"></span>' +
          '<span>Smooth</span>' +
        "</button>"
      );
      if (hasMinMax) {
        layerBtns.push(
          '<button type="button" class="cmp-series-btn" data-ov-layer="minmax" aria-pressed="false" style="--swatch-color:' + esc(pal.base) + '" title="Show Min–Max spread envelopes for Baseline (A) and Target (B)">' +
            '<span class="cmp-series-swatch is-band" aria-hidden="true"></span>' +
            '<span>Min–Max</span>' +
          "</button>"
        );
      }
      layerBtns.push(
        '<button type="button" class="cmp-series-btn" data-ov-layer="rate" aria-pressed="false" style="--swatch-color:' + esc(pal.rateTarget) + '" title="Plot Count/s throughput on secondary axis">' +
          '<span class="cmp-series-swatch is-dashed" aria-hidden="true"></span>' +
          '<span>Count/s</span>' +
        "</button>"
      );
      if (hasErrors) {
        layerBtns.push(
          '<button type="button" class="cmp-series-btn" data-ov-layer="errors" aria-pressed="true" style="--swatch-color:' + esc(pal.errTarget) + '" title="Plot Errors/s on secondary axis">' +
            '<span class="cmp-series-swatch is-dotted" aria-hidden="true"></span>' +
            '<span>Errors/s</span>' +
          "</button>"
        );
      }
      html.push('<div role="group" class="cmp-series-group" aria-label="Chart layers">' + layerBtns.join("") + "</div>");

      html.push('<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>');
      html.push('<span class="cmp-series-label" aria-hidden="true">X-Axis</span>');
      html.push(
        '<div role="group" class="cmp-series-group" aria-label="Time axis alignment">' +
          '<button type="button" class="cmp-series-btn" data-ov-align="elapsed" aria-pressed="true" title="Align both runs by elapsed time since test start">Elapsed</button>' +
          '<button type="button" class="cmp-series-btn" data-ov-align="progress" aria-pressed="false" title="Normalize both runs to 0–100% of their duration">0–100%</button>' +
        "</div>"
      );

      barEl.innerHTML = html.join("");
      barEl.setAttribute("data-ov-sig", sig);
      if (window.XLT_CMP && typeof window.XLT_CMP.installToolbarFocusgroupFallback === "function") {
        window.XLT_CMP.installToolbarFocusgroupFallback(barEl);
      }
    }

    // Sync button pressed / disabled states and theme swatch colors in-place to preserve keyboard focus
    Array.prototype.forEach.call(barEl.querySelectorAll("button[data-ov-view]"), function (b) {
      var mode = b.getAttribute("data-ov-view");
      b.setAttribute("aria-pressed", mode === effectiveView ? "true" : "false");
      b.style.setProperty("--swatch-color", mode === "delta" ? pal.deltaSlow : pal.base);
      if (mode === "delta") {
        if (hasBoth) {
          b.removeAttribute("aria-disabled");
          b.title = "Plot Target (B) minus Baseline (A) over elapsed time";
        } else {
          b.setAttribute("aria-disabled", "true");
          b.title = "Both runs need time-series data to plot Delta (B − A)";
        }
      }
    });
    Array.prototype.forEach.call(barEl.querySelectorAll("button[data-ov-layer]"), function (b) {
      var layer = b.getAttribute("data-ov-layer");
      var on = false;
      var disabled = false;
      var swatch = pal.base;
      if (layer === "mean") {
        on = isDelta ? true : userPrefs.showMean;
        disabled = isDelta;
        swatch = pal.base;
      } else if (layer === "smooth") {
        on = userPrefs.showSmooth;
        swatch = pal.target;
      } else if (layer === "minmax") {
        on = !isDelta && userPrefs.showMinMax;
        disabled = isDelta;
        swatch = pal.base;
      } else if (layer === "rate") {
        on = !isDelta && userPrefs.showRate;
        disabled = isDelta;
        swatch = pal.rateTarget;
      } else if (layer === "errors") {
        on = !isDelta && userPrefs.showErrors;
        disabled = isDelta;
        swatch = pal.errTarget;
      }
      b.setAttribute("aria-pressed", on ? "true" : "false");
      b.style.setProperty("--swatch-color", swatch);
      if (disabled) b.setAttribute("aria-disabled", "true");
      else b.removeAttribute("aria-disabled");
    });
    Array.prototype.forEach.call(barEl.querySelectorAll("button[data-ov-align]"), function (b) {
      b.setAttribute("aria-pressed", b.getAttribute("data-ov-align") === userPrefs.alignMode ? "true" : "false");
    });

    barEl.hidden = false;
    barEl._ovOnChange = opts.onChange || null;
    barEl._ovStatusEl = opts.statusEl || null;

    if (!barEl.hasAttribute("data-ov-bound")) {
      barEl.setAttribute("data-ov-bound", "1");
      barEl.addEventListener("click", function (e) {
        var btn = e.target.closest("button[data-ov-view], button[data-ov-layer], button[data-ov-align]");
        if (!btn) return;
        if (btn.getAttribute("aria-disabled") === "true") return;

        var view = btn.getAttribute("data-ov-view");
        var layer = btn.getAttribute("data-ov-layer");
        var align = btn.getAttribute("data-ov-align");
        var stEl = barEl._ovStatusEl;

        if (view) {
          userPrefs.viewMode = view;
          if (stEl) stEl.textContent = view === "delta" ? "Switched to Delta B minus A view" : "Switched to Overlay view";
        } else if (align) {
          userPrefs.alignMode = align;
          if (stEl) stEl.textContent = align === "progress" ? "Aligned X-axis by normalized 0 to 100 percent progress" : "Aligned X-axis by elapsed time";
        } else if (layer) {
          if (layer === "mean") userPrefs.showMean = !userPrefs.showMean;
          else if (layer === "smooth") userPrefs.showSmooth = !userPrefs.showSmooth;
          else if (layer === "minmax") userPrefs.showMinMax = !userPrefs.showMinMax;
          else if (layer === "rate") userPrefs.showRate = !userPrefs.showRate;
          else if (layer === "errors") userPrefs.showErrors = !userPrefs.showErrors;
        }

        if (typeof barEl._ovOnChange === "function") {
          barEl._ovOnChange();
        }
      });
    }
  }

  function renderWindowSummary(summaryEl, stats, opts) {
    if (!summaryEl) return;
    opts = opts || {};
    var unit = opts.unit !== undefined ? opts.unit : "ms";
    var unitSuffix = unit ? " " + unit : "";
    var alignMode = opts.alignMode || "elapsed";
    var minX = opts.minX;
    var maxX = opts.maxX;
    var zoomed = Boolean(opts.zoomed);
    var polarity = opts.polarity || "lower";
    var CMP = window.XLT_CMP || {};

    var pills = [];
    if (Number.isFinite(minX) && Number.isFinite(maxX)) {
      pills.push(
        '<span class="cmp-ov-stat"><span class="cmp-ov-stat-lbl">' + (zoomed ? "Zoomed Window" : "Full Window") +
        '</span><strong>' + esc(formatAxisCoord(minX, alignMode)) + " – " + esc(formatAxisCoord(maxX, alignMode)) + "</strong></span>"
      );
    }

    if (stats.avgA !== null || stats.avgB !== null) {
      var dMean = CMP.calcDelta ? CMP.calcDelta(stats.avgA, stats.avgB) : null;
      var dbPct = CMP.DEFAULT_DEADBAND_PCT !== undefined ? CMP.DEFAULT_DEADBAND_PCT : 5.0;
      var minAbs = unit === "ms" ? (CMP.DEFAULT_MIN_ABS_MS !== undefined ? CMP.DEFAULT_MIN_ABS_MS : 5) : 0;
      var pCls = dMean && CMP.polarityClass ? CMP.polarityClass(dMean, polarity, dbPct, { minAbs: minAbs }) : "delta-neutral";
      var deltaBadge = dMean && dMean.status === "both"
        ? ' <span class="cmp-delta-pill ' + pCls + '">' + esc(CMP.formatAbsDelta(dMean, fmtInt, unit)) + " (" + esc(CMP.formatPct(dMean)) + ")</span>"
        : "";
      pills.push(
        '<span class="cmp-ov-stat"><span class="cmp-ov-stat-lbl">Window Mean</span>' +
        '<strong>' + (stats.avgA !== null ? esc(fmtInt(stats.avgA) + unitSuffix) : "—") +
        ' → ' + (stats.avgB !== null ? esc(fmtInt(stats.avgB) + unitSuffix) : "—") + '</strong>' + deltaBadge + "</span>"
      );
    }

    if (stats.peakPos) {
      pills.push(
        '<span class="cmp-ov-stat"><span class="cmp-ov-stat-lbl">Peak Slowdown</span>' +
        '<strong class="cmp-ov-pos">+' + esc(fmtInt(stats.peakPos.delta) + unitSuffix) + "</strong>" +
        ' <span class="cmp-ov-at">@ ' + esc(formatAxisCoord(stats.peakPos.x, alignMode)) + "</span></span>"
      );
    }

    if (stats.peakNeg) {
      pills.push(
        '<span class="cmp-ov-stat"><span class="cmp-ov-stat-lbl">Peak Speedup</span>' +
        '<strong class="cmp-ov-neg">' + esc(fmtInt(stats.peakNeg.delta) + unitSuffix) + "</strong>" +
        ' <span class="cmp-ov-at">@ ' + esc(formatAxisCoord(stats.peakNeg.x, alignMode)) + "</span></span>"
      );
    }

    if (!pills.length) {
      summaryEl.hidden = true;
      summaryEl.innerHTML = "";
      return;
    }

    summaryEl.hidden = false;
    summaryEl.innerHTML = pills.join("");
  }

  // =========================================================================
  // Core ECharts Option Builder & Renderer
  // =========================================================================

  function ensureChartInstance(container) {
    var chart = instances.get(container);
    if (chart && (typeof chart.isDisposed !== "function" || !chart.isDisposed())) {
      return chart;
    }
    chart = window.echarts.init(container, null, { renderer: "canvas" });
    instances.set(container, chart);

    chart.on("restore", function () {
      chart.dispatchAction({
        type: "takeGlobalCursor",
        key: "dataZoomSelect",
        dataZoomSelectActive: true
      });
      var spec = renderSpecs.get(container);
      if (spec && spec._updateSummaryForRange) {
        spec._updateSummaryForRange(spec._fullMinX, spec._fullMaxX, false);
      }
    });

    chart.on("datazoom", function () {
      var spec = renderSpecs.get(container);
      if (!spec || !spec._updateSummaryForRange) return;
      var opt = chart.getOption();
      var dz = opt && opt.dataZoom && opt.dataZoom[0];
      if (!dz) return;
      var minX = spec._fullMinX;
      var maxX = spec._fullMaxX;
      var zoomed = false;
      if (Number.isFinite(dz.startValue) && Number.isFinite(dz.endValue)) {
        minX = dz.startValue;
        maxX = dz.endValue;
        zoomed = (minX > spec._fullMinX + 1e-3) || (maxX < spec._fullMaxX - 1e-3);
      } else if (Number.isFinite(dz.start) && Number.isFinite(dz.end)) {
        var span = spec._fullMaxX - spec._fullMinX;
        minX = spec._fullMinX + (span * dz.start) / 100;
        maxX = spec._fullMinX + (span * dz.end) / 100;
        zoomed = dz.start > 0.1 || dz.end < 99.9;
      }
      spec._updateSummaryForRange(minX, maxX, zoomed);
    });

    if (typeof ResizeObserver !== "undefined") {
      var ro = new ResizeObserver(function () {
        if (instances.get(container) === chart && (typeof chart.isDisposed !== "function" || !chart.isDisposed())) {
          chart.resize();
        }
      });
      ro.observe(container);
      observers.set(container, ro);
    }

    return chart;
  }

  function renderComparisonOption(container, spec, forceLight) {
    if (!window.echarts || !container || !spec) return;
    var chart = ensureChartInstance(container);
    var pal = themePalette(forceLight);

    var alignMode = userPrefs.alignMode;
    var ptsA = spec.buildPointsA(alignMode);
    var ptsB = spec.buildPointsB(alignMode);
    var hasA = ptsA.length > 0;
    var hasB = ptsB.length > 0;
    var hasBoth = hasA && hasB;

    if (!hasA && !hasB) {
      if (spec.toolbarEl) spec.toolbarEl.hidden = true;
      if (spec.summaryEl) spec.summaryEl.hidden = true;
      chart.clear();
      chart.setOption({
        backgroundColor: "transparent",
        graphic: [{
          type: "text",
          left: "center",
          top: "middle",
          style: {
            text: "No time-series data available for this item",
            fill: pal.muted,
            fontSize: 12.5,
            fontFamily: CHART_FONT_FAMILY
          }
        }]
      }, true);
      return;
    }

    var hasMinMax = Boolean(spec.supportsMinMax) && (
      ptsA.some(function (p) { return p.min !== null && p.max !== null; }) ||
      ptsB.some(function (p) { return p.min !== null && p.max !== null; })
    );
    var hasErrors = Boolean(spec.supportsErrors) && (
      ptsA.some(function (p) { return p.errRate !== null && p.errRate > 0; }) ||
      ptsB.some(function (p) { return p.errRate !== null && p.errRate > 0; })
    );

    if (spec.toolbarEl) {
      renderOverlayToolbar(spec.toolbarEl, {
        hasBoth: hasBoth,
        hasMinMax: hasMinMax,
        hasErrors: hasErrors,
        statusEl: spec.statusEl,
        onChange: function () {
          renderComparisonOption(container, spec, false);
        }
      });
    }

    var isDelta = hasBoth && userPrefs.viewMode === "delta";
    var deltaPts = hasBoth ? buildDeltaSeries(ptsA, ptsB) : [];

    var fullMinX = Infinity;
    var fullMaxX = -Infinity;
    if (isDelta && deltaPts.length) {
      fullMinX = deltaPts[0].x;
      fullMaxX = deltaPts[deltaPts.length - 1].x;
    } else {
      if (hasA) {
        if (ptsA[0].x < fullMinX) fullMinX = ptsA[0].x;
        if (ptsA[ptsA.length - 1].x > fullMaxX) fullMaxX = ptsA[ptsA.length - 1].x;
      }
      if (hasB) {
        if (ptsB[0].x < fullMinX) fullMinX = ptsB[0].x;
        if (ptsB[ptsB.length - 1].x > fullMaxX) fullMaxX = ptsB[ptsB.length - 1].x;
      }
    }
    if (!Number.isFinite(fullMinX) || !Number.isFinite(fullMaxX)) {
      fullMinX = 0;
      fullMaxX = alignMode === "progress" ? 100 : 1;
    }

    var unit = spec.unit !== undefined ? spec.unit : "ms";
    var unitSuffix = unit ? " " + unit : "";
    var polarity = spec.polarity || "lower";
    var runA = spec.baseRun || { name: "Baseline" };
    var runB = spec.targetRun || { name: "Target" };
    var tzA = resolveRunTimezone(runA);
    var tzB = resolveRunTimezone(runB);
    var labelA = "Baseline #" + (spec.baseIdx + 1) + " (" + (runA.name || "A") + ")";
    var labelB = "Target #" + (spec.targetIdx + 1) + " (" + (runB.name || "B") + ")";

    spec._fullMinX = fullMinX;
    spec._fullMaxX = fullMaxX;
    spec._updateSummaryForRange = function (minX, maxX, zoomed) {
      var stats = computeWindowStats(ptsA, ptsB, deltaPts, minX, maxX);
      renderWindowSummary(spec.summaryEl, stats, {
        unit: unit,
        alignMode: alignMode,
        minX: minX,
        maxX: maxX,
        zoomed: zoomed,
        polarity: polarity
      });
    };
    spec._updateSummaryForRange(fullMinX, fullMaxX, false);

    var series = [];
    var yAxes = [];
    var gridRight = 24;

    if (isDelta) {
      var rawDeltaPairs = deltaPts.map(function (d) { return [d.x, d.delta]; });
      var plotDeltaPairs = userPrefs.showSmooth ? smoothPairs(rawDeltaPairs) : rawDeltaPairs;
      var splitDelta = splitSignedPairs(plotDeltaPairs);

      if (userPrefs.showSmooth) {
        series.push({
          id: "cmp-delta-raw",
          name: "Raw Δ (B − A)",
          type: "line",
          data: rawDeltaPairs,
          showSymbol: false,
          silent: true,
          lineStyle: { width: 1, opacity: 0.32, color: pal.muted },
          itemStyle: { color: pal.muted },
          z: 2
        });
      }

      series.push({
        id: "cmp-delta-pos",
        name: "Slower (B > A)",
        type: "line",
        data: splitDelta.pos,
        showSymbol: false,
        connectNulls: false,
        lineStyle: { width: 2, color: pal.deltaSlow },
        itemStyle: { color: pal.deltaSlow },
        areaStyle: { origin: 0, color: pal.deltaSlowArea },
        markLine: {
          silent: true,
          symbol: "none",
          label: { show: false },
          lineStyle: { color: pal.axis, width: 1.2, type: "dashed" },
          data: [{ yAxis: 0 }]
        },
        z: 5
      });

      series.push({
        id: "cmp-delta-neg",
        name: "Faster (B < A)",
        type: "line",
        data: splitDelta.neg,
        showSymbol: false,
        connectNulls: false,
        lineStyle: { width: 2, color: pal.deltaFast },
        itemStyle: { color: pal.deltaFast },
        areaStyle: { origin: 0, color: pal.deltaFastArea },
        z: 5
      });

      yAxes.push({
        type: "value",
        name: unit ? "Δ Runtime [" + unit + "]" : "Δ Value",
        nameLocation: "middle",
        nameGap: 50,
        nameTextStyle: { fontSize: 11, fontWeight: 600, color: pal.title },
        axisLine: { show: true, lineStyle: { color: pal.axis } },
        axisTick: { show: true, lineStyle: { color: pal.axis } },
        axisLabel: {
          fontSize: 10.5,
          color: pal.text,
          formatter: function (v) { return (v > 0 ? "+" : "") + fmtInt(v); }
        },
        splitLine: { lineStyle: { color: pal.splitY, type: "dashed" } }
      });
    } else {
      var showMean = userPrefs.showMean;
      var showSmooth = userPrefs.showSmooth;
      var showMinMax = hasMinMax && userPrefs.showMinMax;
      var showRate = userPrefs.showRate;
      var showErr = hasErrors && userPrefs.showErrors;

      var hasPrimaryRuntime = showMean || showMinMax;
      var hasSecondaryRate = showRate;
      var hasSecondaryErr = showErr;

      // Min–Max envelopes (drawn underneath lines)
      if (showMinMax) {
        if (hasA) {
          series.push({
            id: "cmp-a-minbase",
            name: "__a_min__",
            type: "line",
            data: ptsA.map(function (p) { return [p.x, p.min]; }),
            stack: "bandA",
            stackStrategy: "all",
            symbol: "none",
            silent: true,
            lineStyle: { opacity: 0 },
            tooltip: { show: false },
            z: 1
          });
          series.push({
            id: "cmp-a-band",
            name: "Baseline (A) Min–Max",
            type: "line",
            data: ptsA.map(function (p) { return [p.x, (p.min !== null && p.max !== null) ? Math.max(0, p.max - p.min) : null]; }),
            stack: "bandA",
            stackStrategy: "all",
            symbol: "none",
            silent: true,
            lineStyle: { opacity: 0 },
            itemStyle: { color: pal.base },
            areaStyle: { color: pal.baseBand },
            tooltip: { show: false },
            z: 1
          });
        }
        if (hasB) {
          series.push({
            id: "cmp-b-minbase",
            name: "__b_min__",
            type: "line",
            data: ptsB.map(function (p) { return [p.x, p.min]; }),
            stack: "bandB",
            stackStrategy: "all",
            symbol: "none",
            silent: true,
            lineStyle: { opacity: 0 },
            tooltip: { show: false },
            z: 2
          });
          series.push({
            id: "cmp-b-band",
            name: "Target (B) Min–Max",
            type: "line",
            data: ptsB.map(function (p) { return [p.x, (p.min !== null && p.max !== null) ? Math.max(0, p.max - p.min) : null]; }),
            stack: "bandB",
            stackStrategy: "all",
            symbol: "none",
            silent: true,
            lineStyle: { opacity: 0 },
            itemStyle: { color: pal.target },
            areaStyle: { color: pal.targetBand },
            tooltip: { show: false },
            z: 2
          });
        }
      }

      // Mean curves (with optional smoothed trend overlay)
      if (showMean) {
        var meanPairsA = hasA ? ptsA.map(function (p) { return [p.x, p.mean]; }) : [];
        var meanPairsB = hasB ? ptsB.map(function (p) { return [p.x, p.mean]; }) : [];

        if (showSmooth) {
          if (hasA) {
            series.push({
              id: "cmp-a-mean-raw",
              name: "__a_raw__",
              type: "line",
              data: meanPairsA,
              showSymbol: false,
              silent: true,
              lineStyle: { width: 1, color: pal.baseFaint },
              itemStyle: { color: pal.baseFaint },
              tooltip: { show: false },
              z: 3
            });
            series.push({
              id: "cmp-a-mean",
              name: labelA + " (Smoothed)",
              type: "line",
              data: smoothPairs(meanPairsA),
              showSymbol: false,
              lineStyle: { width: 2.2, color: pal.base },
              itemStyle: { color: pal.base },
              z: 6
            });
          }
          if (hasB) {
            series.push({
              id: "cmp-b-mean-raw",
              name: "__b_raw__",
              type: "line",
              data: meanPairsB,
              showSymbol: false,
              silent: true,
              lineStyle: { width: 1, color: pal.targetFaint },
              itemStyle: { color: pal.targetFaint },
              tooltip: { show: false },
              z: 4
            });
            series.push({
              id: "cmp-b-mean",
              name: labelB + " (Smoothed)",
              type: "line",
              data: smoothPairs(meanPairsB),
              showSymbol: false,
              lineStyle: { width: 2.2, color: pal.target },
              itemStyle: { color: pal.target },
              z: 7
            });
          }
        } else {
          if (hasA) {
            series.push({
              id: "cmp-a-mean",
              name: labelA,
              type: "line",
              data: meanPairsA,
              showSymbol: false,
              lineStyle: { width: 1.8, color: pal.base },
              itemStyle: { color: pal.base },
              z: 6
            });
          }
          if (hasB) {
            series.push({
              id: "cmp-b-mean",
              name: labelB,
              type: "line",
              data: meanPairsB,
              showSymbol: false,
              lineStyle: { width: 1.8, color: pal.target },
              itemStyle: { color: pal.target },
              z: 7
            });
          }
        }
      }

      // Secondary axes: Count/s and Errors/s
      var rateAxisIdx = 1;
      var errAxisIdx = hasSecondaryRate ? 2 : 1;

      if (hasSecondaryRate) {
        if (hasA) {
          series.push({
            id: "cmp-a-rate",
            name: "Baseline (A) Count/s",
            type: "line",
            yAxisIndex: rateAxisIdx,
            data: ptsA.map(function (p) { return [p.x, p.rate]; }),
            showSymbol: false,
            lineStyle: { width: 1.3, type: "dashed", color: pal.rateBase },
            itemStyle: { color: pal.rateBase },
            z: 5
          });
        }
        if (hasB) {
          series.push({
            id: "cmp-b-rate",
            name: "Target (B) Count/s",
            type: "line",
            yAxisIndex: rateAxisIdx,
            data: ptsB.map(function (p) { return [p.x, p.rate]; }),
            showSymbol: false,
            lineStyle: { width: 1.3, type: "dashed", color: pal.rateTarget },
            itemStyle: { color: pal.rateTarget },
            z: 5
          });
        }
      }

      if (hasSecondaryErr) {
        if (hasA) {
          series.push({
            id: "cmp-a-err",
            name: "Baseline (A) Errors/s",
            type: "line",
            yAxisIndex: errAxisIdx,
            data: ptsA.map(function (p) { return [p.x, p.errRate]; }),
            showSymbol: false,
            lineStyle: { width: 1.4, type: "dotted", color: pal.errBase },
            itemStyle: { color: pal.errBase },
            z: 8
          });
        }
        if (hasB) {
          series.push({
            id: "cmp-b-err",
            name: "Target (B) Errors/s",
            type: "line",
            yAxisIndex: errAxisIdx,
            data: ptsB.map(function (p) { return [p.x, p.errRate]; }),
            showSymbol: false,
            lineStyle: { width: 1.5, type: "dotted", color: pal.errTarget },
            itemStyle: { color: pal.errTarget },
            z: 8
          });
        }
      }

      yAxes.push({
        type: "value",
        show: hasPrimaryRuntime,
        name: unit ? "Runtime [" + unit + "]" : "Value",
        nameLocation: "middle",
        nameGap: 50,
        nameTextStyle: { fontSize: 11, fontWeight: 600, color: pal.title },
        axisLine: { show: hasPrimaryRuntime, lineStyle: { color: pal.axis } },
        axisTick: { show: hasPrimaryRuntime, lineStyle: { color: pal.axis } },
        axisLabel: { fontSize: 10.5, color: pal.text },
        splitLine: { show: hasPrimaryRuntime, lineStyle: { color: pal.splitY, type: "dashed" } }
      });

      if (hasSecondaryRate) {
        yAxes.push({
          type: "value",
          position: "right",
          offset: 0,
          name: "Count/s",
          nameLocation: "middle",
          nameRotate: 270,
          nameGap: 44,
          nameTextStyle: { fontSize: 10.5, fontWeight: 600, color: pal.rateTarget },
          axisLabel: { fontSize: 10.5, color: pal.muted },
          splitLine: { show: !hasPrimaryRuntime, lineStyle: { color: pal.splitY, type: "dashed" } }
        });
        gridRight = 62;
      }

      if (hasSecondaryErr) {
        yAxes.push({
          type: "value",
          position: "right",
          offset: hasSecondaryRate ? 58 : 0,
          name: "Errors/s",
          nameLocation: "middle",
          nameRotate: 270,
          nameGap: 42,
          nameTextStyle: { fontSize: 10.5, fontWeight: 600, color: pal.errTarget },
          axisLabel: { fontSize: 10.5, color: pal.errTarget },
          splitLine: { show: !hasPrimaryRuntime && !hasSecondaryRate, lineStyle: { color: pal.splitY, type: "dashed" } }
        });
        gridRight = hasSecondaryRate ? 116 : 62;
      }
    }

    var tolA = estimateMaxGap(ptsA);
    var tolB = estimateMaxGap(ptsB);
    var CMP = window.XLT_CMP || {};

    var legendData = [];
    series.forEach(function (s) {
      if (s.name && s.name.indexOf("__") !== 0) {
        legendData.push(s.name);
      }
    });

    var option = {
      animation: false,
      backgroundColor: "transparent",
      textStyle: { fontFamily: CHART_FONT_FAMILY },
      legend: {
        bottom: 4,
        left: "center",
        itemGap: 16,
        data: legendData,
        textStyle: { fontSize: 11, color: pal.text }
      },
      toolbox: {
        show: true,
        top: 0,
        right: 8,
        iconStyle: { borderColor: pal.muted },
        emphasis: { iconStyle: { borderColor: pal.title } },
        feature: {
          dataZoom: {
            yAxisIndex: false,
            filterMode: "none",
            icon: { zoom: "path://" },
            title: { zoom: "", back: "Step Back Zoom" },
            brushStyle: { color: pal.sliderFiller, borderColor: pal.base, borderWidth: 1 }
          },
          restore: { title: "Reset Zoom" }
        }
      },
      tooltip: {
        trigger: "axis",
        axisPointer: {
          type: "cross",
          animation: false,
          lineStyle: { color: pal.muted },
          crossStyle: { color: pal.muted },
          label: {
            backgroundColor: pal.pointerLabelBg,
            color: "#ffffff",
            formatter: function (p) {
              if (p.axisDimension === "x") return formatAxisCoord(p.value, alignMode);
              return fmtDec(p.value, Math.abs(p.value) < 10 ? 2 : 0);
            }
          }
        },
        backgroundColor: pal.tipBg,
        borderColor: pal.tipBorder,
        borderWidth: 1,
        textStyle: { color: pal.tipText, fontSize: 11.5 },
        formatter: function (params) {
          if (!params || !params.length) return "";
          var xVal = Array.isArray(params[0].value) ? params[0].value[0] : Number(params[0].axisValue);
          if (!Number.isFinite(xVal)) return "";

          var pA = hasA ? findNearestPoint(ptsA, xVal, tolA) : null;
          var pB = hasB ? findNearestPoint(ptsB, xVal, tolB) : null;
          var wallA = pA && pA.tsMs > 0 ? formatWallClock(pA.tsMs, tzA) : "";
          var wallB = pB && pB.tsMs > 0 ? formatWallClock(pB.tsMs, tzB) : "";

          var html = '<div style="font-weight:700;margin-bottom:3px">' +
            esc((alignMode === "progress" ? "Progress " : "Elapsed ") + formatAxisCoord(xVal, alignMode)) + "</div>";
          if (wallA || wallB) {
            html += '<div style="font-size:10.5px;color:' + pal.muted + ';margin-bottom:5px">';
            if (wallA) html += "A: " + esc(wallA);
            if (wallA && wallB) html += " &nbsp;·&nbsp; ";
            if (wallB) html += "B: " + esc(wallB);
            html += "</div>";
          }

          var row = function (swatchColor, lbl, val) {
            return '<div style="display:flex;align-items:center;justify-content:space-between;gap:14px;font-variant-numeric:tabular-nums">' +
              '<span><span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:' + swatchColor + ';margin-right:6px"></span>' + esc(lbl) + "</span>" +
              "<strong>" + esc(val) + "</strong></div>";
          };

          if (pA && pA.mean !== null) {
            html += row(pal.base, "Baseline (A) Mean", fmtInt(pA.mean) + unitSuffix);
          }
          if (pB && pB.mean !== null) {
            html += row(pal.target, "Target (B) Mean", fmtInt(pB.mean) + unitSuffix);
          }
          if (pA && pB && pA.mean !== null && pB.mean !== null && CMP.calcDelta) {
            var dM = CMP.calcDelta(pA.mean, pB.mean);
            var deltaColor = dM.abs > 0 ? pal.deltaSlow : (dM.abs < 0 ? pal.deltaFast : pal.muted);
            html +=
              '<div style="display:flex;align-items:center;justify-content:space-between;gap:14px;margin-top:3px;padding-top:3px;border-top:1px dashed ' + pal.tipBorder + ';font-variant-numeric:tabular-nums">' +
                '<span style="font-weight:700">Δ (B − A)</span>' +
                '<strong style="color:' + deltaColor + '">' + esc(CMP.formatAbsDelta(dM, fmtInt, unit)) + " (" + esc(CMP.formatPct(dM)) + ")</strong>" +
              "</div>";
          }

          if (!isDelta && hasMinMax && userPrefs.showMinMax) {
            if (pA && pA.min !== null && pA.max !== null) {
              html += row(pal.base, "A Range", fmtInt(pA.min) + " – " + fmtInt(pA.max) + unitSuffix);
            }
            if (pB && pB.min !== null && pB.max !== null) {
              html += row(pal.target, "B Range", fmtInt(pB.min) + " – " + fmtInt(pB.max) + unitSuffix);
            }
          }
          if (!isDelta && userPrefs.showRate) {
            if (pA && pA.rate !== null) html += row(pal.rateBase, "A Count/s", fmtDec(pA.rate, 2) + " /s");
            if (pB && pB.rate !== null) html += row(pal.rateTarget, "B Count/s", fmtDec(pB.rate, 2) + " /s");
          }
          if (!isDelta && hasErrors && userPrefs.showErrors) {
            if (pA && pA.errRate !== null) html += row(pal.errBase, "A Errors/s", fmtDec(pA.errRate, 3) + " /s");
            if (pB && pB.errRate !== null) html += row(pal.errTarget, "B Errors/s", fmtDec(pB.errRate, 3) + " /s");
          }

          return html;
        }
      },
      grid: { left: 66, right: gridRight, top: 26, bottom: 92 },
      dataZoom: [
        { id: "cmp-dz-inside", type: "inside", xAxisIndex: 0 },
        {
          id: "cmp-dz-slider",
          type: "slider",
          xAxisIndex: 0,
          height: 16,
          bottom: 34,
          showDetail: false,
          backgroundColor: pal.sliderBg,
          borderColor: pal.sliderBorder,
          fillerColor: pal.sliderFiller,
          handleStyle: { color: pal.sliderHandle, borderColor: pal.axis },
          moveHandleStyle: { color: pal.axis },
          dataBackground: {
            lineStyle: { color: pal.sliderDataLine },
            areaStyle: { color: pal.sliderDataArea }
          },
          selectedDataBackground: {
            lineStyle: { color: pal.base },
            areaStyle: { color: pal.baseBand }
          }
        }
      ],
      xAxis: {
        type: "value",
        min: fullMinX,
        max: fullMaxX,
        name: alignMode === "progress" ? "Run Progress [%]" : "Elapsed Time",
        nameLocation: "middle",
        nameGap: 24,
        nameTextStyle: { fontSize: 10.5, color: pal.text },
        axisLine: { lineStyle: { color: pal.axis } },
        axisTick: { lineStyle: { color: pal.axis } },
        axisLabel: {
          fontSize: 10.5,
          color: pal.text,
          formatter: function (v) { return formatAxisCoord(v, alignMode); }
        },
        splitLine: { show: true, lineStyle: { color: pal.splitX, type: "dashed" } }
      },
      yAxis: yAxes,
      series: series,
      graphic: series.length ? [] : [{
        type: "text",
        left: "center",
        top: "middle",
        style: {
          text: "Enable at least one layer above to plot",
          fill: pal.muted,
          fontSize: 12,
          fontFamily: CHART_FONT_FAMILY
        }
      }]
    };

    chart.setOption(option, true);
    activeContainers.add(container);
    renderSpecs.set(container, spec);

    chart.dispatchAction({
      type: "takeGlobalCursor",
      key: "dataZoomSelect",
      dataZoomSelectActive: true
    });
  }

  // =========================================================================
  // Public API
  // =========================================================================

  function dispose(container) {
    if (!container) return;
    renderTokens.set(container, (renderTokens.get(container) || 0) + 1);
    activeContainers.delete(container);
    renderSpecs.delete(container);
    var ro = observers.get(container);
    if (ro) {
      ro.disconnect();
      observers.delete(container);
    }
    var chart = instances.get(container);
    if (chart) {
      if (typeof chart.isDisposed !== "function" || !chart.isDisposed()) {
        chart.dispose();
      }
      instances.delete(container);
    }
  }

  /**
   * Renders an interactive per-entity Timeline Overlay (A vs B) inside `container`,
   * lazily loading each run's self-contained shard from `charts/series/r<idx>-*.js`.
   */
  function renderEntityOverlay(container, cfg) {
    if (!window.echarts || !container || !cfg) return;
    var token = (renderTokens.get(container) || 0) + 1;
    renderTokens.set(container, token);

    var chart = ensureChartInstance(container);
    var initPal = themePalette(false);
    chart.showLoading({
      text: "Loading comparison time series…",
      color: initPal.base,
      textColor: initPal.text,
      maskColor: initPal.loadingMask,
      fontFamily: CHART_FONT_FAMILY
    });

    var seriesKey = cfg.seriesKey || "";
    var shardA = cfg.shardA || "";
    var shardB = cfg.shardB || "";

    Promise.all([
      fetchRunSeries(cfg.baseIdx, seriesKey, shardA),
      fetchRunSeries(cfg.targetIdx, seriesKey, shardB)
    ]).then(function (results) {
      if (renderTokens.get(container) !== token || instances.get(container) !== chart ||
          (typeof chart.isDisposed === "function" && chart.isDisposed())) {
        return;
      }
      chart.hideLoading();
      var rowsA = results[0] || [];
      var rowsB = results[1] || [];

      var spec = {
        baseIdx: cfg.baseIdx,
        targetIdx: cfg.targetIdx,
        baseRun: cfg.baseRun,
        targetRun: cfg.targetRun,
        unit: cfg.unit !== undefined ? cfg.unit : "ms",
        polarity: cfg.polarity || "lower",
        supportsMinMax: true,
        supportsErrors: false,
        toolbarEl: cfg.toolbarEl || null,
        statusEl: cfg.statusEl || null,
        summaryEl: cfg.summaryEl || null,
        buildPointsA: function (alignMode) { return normalizeEntitySeries(rowsA, cfg.baseRun, alignMode); },
        buildPointsB: function (alignMode) { return normalizeEntitySeries(rowsB, cfg.targetRun, alignMode); }
      };

      renderComparisonOption(container, spec, false);
    }).catch(function (err) {
      if (renderTokens.get(container) !== token || instances.get(container) !== chart ||
          (typeof chart.isDisposed === "function" && chart.isDisposed())) {
        return;
      }
      chart.hideLoading();
      if (cfg.toolbarEl) cfg.toolbarEl.hidden = true;
      if (cfg.summaryEl) cfg.summaryEl.hidden = true;
      chart.clear();
      chart.setOption({
        backgroundColor: "transparent",
        graphic: [{
          type: "text",
          left: "center",
          top: "middle",
          style: {
            text: "Unable to load time-series overlay (" + String((err && err.message) || err) + ")",
            fill: themePalette(false).muted,
            fontSize: 12,
            fontFamily: CHART_FONT_FAMILY
          }
        }]
      }, true);
    });
  }

  /**
   * Extracts a single metric series from `<summary><timeSeries>` rows for the 2x2 overview grid.
   * Row schema: `[elapsed, txMean, txCps, txErrPs, actMean, actCps, actErrPs, reqMean, reqCps, reqErrPs, concurrentUsers?]`
   */
  function normalizeOverviewMetric(tsObj, metricId, run, alignMode) {
    if (!tsObj || !Array.isArray(tsObj.rows) || !tsObj.rows.length) return [];
    var rows = tsObj.rows;
    var runStartMs = run && Number(run.startTimeMs) > 0 ? Number(run.startTimeMs) : 0;
    var lastElapsed = Number(rows[rows.length - 1][0]) || 0;
    var interval = Number(tsObj.interval) || 0;
    var durationSec = run && Number(run.durationSec) > 0
      ? Number(run.durationSec)
      : Math.max(1, lastElapsed + interval);

    var out = [];
    for (var i = 0; i < rows.length; i++) {
      var r = rows[i];
      var elapsed = Number(r[0]) || 0;
      var x = alignMode === "progress" ? Math.max(0, Math.min(100, (elapsed / durationSec) * 100)) : elapsed;
      var val = null;
      var auxRate = null;

      if (metricId === "users") {
        if (r.length <= 10 || r[10] === null || r[10] === undefined) continue;
        val = Number(r[10]);
      } else if (metricId === "rps") {
        val = Number(r[8]);
      } else if (metricId === "runtime") {
        var reqMean = Number(r[7]);
        var reqCps = Number(r[8]);
        var reqErr = Number(r[9]);
        val = (reqMean === 0 && reqCps === 0 && reqErr === 0) ? null : reqMean;
      } else if (metricId === "errors") {
        val = Number(r[3]);
        var txCps = Number(r[2]);
        auxRate = (Number.isFinite(val) && Number.isFinite(txCps) && txCps > 0) ? (val / txCps) * 100 : 0;
      }

      out.push({
        x: x,
        elapsedSec: elapsed,
        tsMs: runStartMs > 0 ? runStartMs + elapsed * 1000 : 0,
        mean: (val !== null && Number.isFinite(val)) ? val : null,
        auxRate: auxRate,
        min: null,
        max: null,
        rate: null,
        errRate: null
      });
    }
    return out;
  }

  function renderOverviewGridToolbar(barEl, opts) {
    if (!barEl) return;
    opts = opts || {};
    var hasBoth = Boolean(opts.hasBoth);
    var pal = themePalette(false);
    var effectiveView = hasBoth ? userPrefs.viewMode : "overlay";
    var sig = hasBoth ? "grid:2" : "grid:1";

    if (barEl.getAttribute("data-ov-grid-sig") !== sig) {
      var html = [
        '<span class="cmp-series-label" aria-hidden="true">View</span>',
        '<div role="group" class="cmp-series-group" aria-label="Overview telemetry mode">',
          '<button type="button" class="cmp-series-btn" data-ovg-view="overlay" aria-pressed="true" style="--swatch-color:' + esc(pal.base) + '"><span>Overlay</span></button>',
          '<button type="button" class="cmp-series-btn" data-ovg-view="delta" aria-pressed="false"' +
            (hasBoth ? "" : ' aria-disabled="true" title="Both runs need time-series data to plot Delta (B − A)"') +
            ' style="--swatch-color:' + esc(pal.deltaSlow) + '"><span>Delta (B − A)</span></button>',
        "</div>",
        '<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>',
        '<div role="group" class="cmp-series-group" aria-label="Smoothing">',
          '<button type="button" class="cmp-series-btn" data-ovg-smooth="1" aria-pressed="false" style="--swatch-color:' + esc(pal.target) + '" title="Overlay centered moving average across all four charts">',
            '<span class="cmp-series-swatch is-line" aria-hidden="true"></span><span>Smooth</span>',
          "</button>",
        "</div>",
        '<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>',
        '<span class="cmp-series-label" aria-hidden="true">X-Axis</span>',
        '<div role="group" class="cmp-series-group" aria-label="Time axis alignment">',
          '<button type="button" class="cmp-series-btn" data-ovg-align="elapsed" aria-pressed="true" title="Align both runs by elapsed time since test start">Elapsed</button>',
          '<button type="button" class="cmp-series-btn" data-ovg-align="progress" aria-pressed="false" title="Normalize both runs to 0–100% of their duration">0–100%</button>',
        "</div>",
        '<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>',
        '<div role="group" class="cmp-series-group" aria-label="Zoom actions">',
          '<button type="button" class="cmp-series-action" data-ovg-action="reset-zoom" title="Reset zoom across all four charts">Reset Zoom</button>',
        "</div>"
      ];
      barEl.innerHTML = html.join("");
      barEl.setAttribute("data-ov-grid-sig", sig);
      if (window.XLT_CMP && typeof window.XLT_CMP.installToolbarFocusgroupFallback === "function") {
        window.XLT_CMP.installToolbarFocusgroupFallback(barEl);
      }
    }

    Array.prototype.forEach.call(barEl.querySelectorAll("button[data-ovg-view]"), function (b) {
      var mode = b.getAttribute("data-ovg-view");
      b.setAttribute("aria-pressed", mode === effectiveView ? "true" : "false");
      b.style.setProperty("--swatch-color", mode === "delta" ? pal.deltaSlow : pal.base);
      if (mode === "delta") {
        if (hasBoth) {
          b.removeAttribute("aria-disabled");
          b.title = "Plot Target (B) minus Baseline (A) over elapsed time";
        } else {
          b.setAttribute("aria-disabled", "true");
          b.title = "Both runs need time-series data to plot Delta (B − A)";
        }
      }
    });
    var smoothBtn = barEl.querySelector("button[data-ovg-smooth]");
    if (smoothBtn) {
      smoothBtn.setAttribute("aria-pressed", userPrefs.showSmooth ? "true" : "false");
      smoothBtn.style.setProperty("--swatch-color", pal.target);
    }
    Array.prototype.forEach.call(barEl.querySelectorAll("button[data-ovg-align]"), function (b) {
      b.setAttribute("aria-pressed", b.getAttribute("data-ovg-align") === userPrefs.alignMode ? "true" : "false");
    });

    barEl.hidden = false;
    barEl._ovgOnChange = opts.onChange || null;
    barEl._ovgOnResetZoom = opts.onResetZoom || null;
    barEl._ovgStatusEl = opts.statusEl || null;

    if (!barEl.hasAttribute("data-ovg-bound")) {
      barEl.setAttribute("data-ovg-bound", "1");
      barEl.addEventListener("click", function (e) {
        var btn = e.target.closest("button[data-ovg-view], button[data-ovg-smooth], button[data-ovg-align], button[data-ovg-action]");
        if (!btn || btn.getAttribute("aria-disabled") === "true") return;
        var stEl = barEl._ovgStatusEl;

        var view = btn.getAttribute("data-ovg-view");
        var align = btn.getAttribute("data-ovg-align");
        var action = btn.getAttribute("data-ovg-action");
        if (view) {
          userPrefs.viewMode = view;
          if (stEl) stEl.textContent = view === "delta" ? "Overview charts switched to Delta B minus A" : "Overview charts switched to Overlay";
          if (typeof barEl._ovgOnChange === "function") barEl._ovgOnChange();
        } else if (btn.hasAttribute("data-ovg-smooth")) {
          userPrefs.showSmooth = !userPrefs.showSmooth;
          if (typeof barEl._ovgOnChange === "function") barEl._ovgOnChange();
        } else if (align) {
          userPrefs.alignMode = align;
          if (stEl) stEl.textContent = align === "progress" ? "Overview charts aligned to 0 to 100 percent progress" : "Overview charts aligned by elapsed time";
          if (typeof barEl._ovgOnChange === "function") barEl._ovgOnChange();
        } else if (action === "reset-zoom") {
          if (stEl) stEl.textContent = "Overview chart zoom reset";
          if (typeof barEl._ovgOnResetZoom === "function") barEl._ovgOnResetZoom();
        }
      });
    }
  }

  function renderCompactMetricPanel(container, cfg, forceLight) {
    if (!window.echarts || !container) return null;
    var chart = ensureChartInstance(container);
    var pal = themePalette(forceLight);
    var alignMode = userPrefs.alignMode;
    var ptsA = normalizeOverviewMetric(cfg.tsA, cfg.metricId, cfg.baseRun, alignMode);
    var ptsB = normalizeOverviewMetric(cfg.tsB, cfg.metricId, cfg.targetRun, alignMode);
    var hasA = ptsA.length > 0;
    var hasB = ptsB.length > 0;
    var hasBoth = hasA && hasB;

    var runA = cfg.baseRun || { name: "Baseline" };
    var runB = cfg.targetRun || { name: "Target" };
    var labelA = "Baseline #" + (cfg.baseIdx + 1) + " (" + (runA.name || "A") + ")";
    var labelB = "Target #" + (cfg.targetIdx + 1) + " (" + (runB.name || "B") + ")";

    // Graceful fallback for Concurrent Users when comparing older reports without per-bucket user series
    if (cfg.metricId === "users" && !hasA && !hasB) {
      chart.group = "";
      var bothHaveMax = runA.maxConcurrentUsers != null && runB.maxConcurrentUsers != null;
      var uA = bothHaveMax ? Number(runA.maxConcurrentUsers) : (runA.configuredUsers != null ? Number(runA.configuredUsers) : null);
      var uB = bothHaveMax ? Number(runB.maxConcurrentUsers) : (runB.configuredUsers != null ? Number(runB.configuredUsers) : null);
      var hasScalar = uA !== null || uB !== null;
      var fallbackSeriesName = bothHaveMax ? "Max Concurrent Users" : "Configured Users";
      chart.setOption({
        animation: false,
        backgroundColor: "transparent",
        textStyle: { fontFamily: CHART_FONT_FAMILY },
        tooltip: {
          trigger: "axis",
          axisPointer: { type: "shadow" },
          backgroundColor: pal.tipBg,
          borderColor: pal.tipBorder,
          textStyle: { color: pal.tipText, fontSize: 11.5 },
          formatter: function (params) {
            if (!params || !params.length) return "";
            var p = params[0];
            var fullName = p.dataIndex === 0 ? labelA : labelB;
            return "<strong>" + esc(fullName) + "</strong><br/>" +
              esc(fallbackSeriesName) + ": <strong>" + (p.value != null ? fmtInt(p.value) : "—") + "</strong>";
          }
        },
        grid: { left: 56, right: 20, top: 44, bottom: 32 },
        xAxis: {
          type: "category",
          data: ["Baseline (A)", "Target (B)"],
          axisLine: { lineStyle: { color: pal.axis } },
          axisLabel: { color: pal.text, fontSize: 11, interval: 0 }
        },
        yAxis: {
          type: "value",
          name: "Users",
          nameTextStyle: { color: pal.muted, fontSize: 10 },
          axisLabel: { color: pal.muted, fontSize: 10.5 },
          splitLine: { lineStyle: { color: pal.splitY, type: "dashed" } }
        },
        series: hasScalar ? [{
          name: fallbackSeriesName,
          type: "bar",
          barMaxWidth: 48,
          data: [
            { value: uA, itemStyle: { color: pal.base, borderRadius: [4, 4, 0, 0] } },
            { value: uB, itemStyle: { color: pal.target, borderRadius: [4, 4, 0, 0] } }
          ],
          label: { show: true, position: "top", color: pal.text, fontSize: 11, fontWeight: 700, formatter: function (p) { return p.value != null ? fmtInt(p.value) : "—"; } }
        }] : [],
        graphic: [{
          type: "text",
          left: "center",
          top: hasScalar ? 6 : "middle",
          style: {
            text: hasScalar
              ? "Per-bucket user timeline unavailable in older source reports (" + fallbackSeriesName + ")"
              : "Concurrent Users timeline unavailable in source reports",
            fill: pal.muted,
            fontSize: 11,
            fontFamily: CHART_FONT_FAMILY
          }
        }]
      }, true);
      return chart;
    }

    if (!hasA && !hasB) {
      chart.group = "";
      chart.clear();
      chart.setOption({
        backgroundColor: "transparent",
        graphic: [{
          type: "text",
          left: "center",
          top: "middle",
          style: { text: "No time-series data available", fill: pal.muted, fontSize: 12, fontFamily: CHART_FONT_FAMILY }
        }]
      }, true);
      return chart;
    }

    var isDelta = hasBoth && userPrefs.viewMode === "delta";
    var deltaPts = hasBoth ? buildDeltaSeries(ptsA, ptsB) : [];
    var fullMinX = Infinity;
    var fullMaxX = -Infinity;
    if (isDelta && deltaPts.length) {
      fullMinX = deltaPts[0].x;
      fullMaxX = deltaPts[deltaPts.length - 1].x;
    } else {
      if (hasA) {
        if (ptsA[0].x < fullMinX) fullMinX = ptsA[0].x;
        if (ptsA[ptsA.length - 1].x > fullMaxX) fullMaxX = ptsA[ptsA.length - 1].x;
      }
      if (hasB) {
        if (ptsB[0].x < fullMinX) fullMinX = ptsB[0].x;
        if (ptsB[ptsB.length - 1].x > fullMaxX) fullMaxX = ptsB[ptsB.length - 1].x;
      }
    }
    if (!Number.isFinite(fullMinX) || !Number.isFinite(fullMaxX)) {
      fullMinX = 0;
      fullMaxX = alignMode === "progress" ? 100 : 1;
    }

    var unit = cfg.unit || "";
    var unitSuffix = unit ? " " + unit : "";
    var polarity = cfg.polarity || "lower";
    var valFmt = cfg.valFmt || fmtInt;
    var tzA = resolveRunTimezone(runA);
    var tzB = resolveRunTimezone(runB);
    var tolA = estimateMaxGap(ptsA);
    var tolB = estimateMaxGap(ptsB);
    var CMP = window.XLT_CMP || {};

    var posColor = polarity === "higher" ? pal.deltaFast : (polarity === "neutral" ? pal.target : pal.deltaSlow);
    var posArea = polarity === "higher" ? pal.deltaFastArea : (polarity === "neutral" ? pal.targetBand : pal.deltaSlowArea);
    var negColor = polarity === "higher" ? pal.deltaSlow : (polarity === "neutral" ? pal.base : pal.deltaFast);
    var negArea = polarity === "higher" ? pal.deltaSlowArea : (polarity === "neutral" ? pal.baseBand : pal.deltaFastArea);
    var posLegend = polarity === "higher" ? "Higher (B > A)" : (polarity === "neutral" ? "More (B > A)" : (cfg.metricId === "errors" ? "More Errors (B > A)" : "Slower (B > A)"));
    var negLegend = polarity === "higher" ? "Lower (B < A)" : (polarity === "neutral" ? "Fewer (B < A)" : (cfg.metricId === "errors" ? "Fewer Errors (B < A)" : "Faster (B < A)"));

    var series = [];

    if (isDelta) {
      var rawDelta = deltaPts.map(function (d) { return [d.x, d.delta]; });
      var plotDelta = userPrefs.showSmooth ? smoothPairs(rawDelta) : rawDelta;
      var splitOvg = splitSignedPairs(plotDelta);
      if (userPrefs.showSmooth) {
        series.push({
          id: "ovg-delta-raw",
          name: "Raw Δ",
          type: "line",
          data: rawDelta,
          showSymbol: false,
          silent: true,
          lineStyle: { width: 1, opacity: 0.32, color: pal.muted },
          itemStyle: { color: pal.muted },
          z: 2
        });
      }
      series.push({
        id: "ovg-delta-pos",
        name: posLegend,
        type: "line",
        data: splitOvg.pos,
        showSymbol: false,
        connectNulls: false,
        lineStyle: { width: 1.9, color: posColor },
        itemStyle: { color: posColor },
        areaStyle: { origin: 0, color: posArea },
        markLine: {
          silent: true,
          symbol: "none",
          label: { show: false },
          lineStyle: { color: pal.axis, width: 1.1, type: "dashed" },
          data: [{ yAxis: 0 }]
        },
        z: 5
      });
      series.push({
        id: "ovg-delta-neg",
        name: negLegend,
        type: "line",
        data: splitOvg.neg,
        showSymbol: false,
        connectNulls: false,
        lineStyle: { width: 1.9, color: negColor },
        itemStyle: { color: negColor },
        areaStyle: { origin: 0, color: negArea },
        z: 5
      });
    } else {
      var pairsA = hasA ? ptsA.map(function (p) { return [p.x, p.mean]; }) : [];
      var pairsB = hasB ? ptsB.map(function (p) { return [p.x, p.mean]; }) : [];
      var useArea = cfg.metricId === "users" || cfg.metricId === "errors";

      if (userPrefs.showSmooth) {
        if (hasA) {
          series.push({
            id: "ovg-a-raw",
            name: "__a_raw__",
            type: "line",
            data: pairsA,
            showSymbol: false,
            silent: true,
            lineStyle: { width: 1, color: pal.baseFaint },
            tooltip: { show: false },
            z: 2
          });
          series.push({
            id: "ovg-a",
            name: labelA,
            type: "line",
            data: smoothPairs(pairsA),
            showSymbol: false,
            lineStyle: { width: 2, color: pal.base },
            itemStyle: { color: pal.base },
            areaStyle: useArea ? { color: pal.baseBand } : undefined,
            z: 5
          });
        }
        if (hasB) {
          series.push({
            id: "ovg-b-raw",
            name: "__b_raw__",
            type: "line",
            data: pairsB,
            showSymbol: false,
            silent: true,
            lineStyle: { width: 1, color: pal.targetFaint },
            tooltip: { show: false },
            z: 3
          });
          series.push({
            id: "ovg-b",
            name: labelB,
            type: "line",
            data: smoothPairs(pairsB),
            showSymbol: false,
            lineStyle: { width: 2, color: pal.target },
            itemStyle: { color: pal.target },
            areaStyle: useArea ? { color: pal.targetBand } : undefined,
            z: 6
          });
        }
      } else {
        if (hasA) {
          series.push({
            id: "ovg-a",
            name: labelA,
            type: "line",
            data: pairsA,
            showSymbol: false,
            lineStyle: { width: 1.7, color: pal.base },
            itemStyle: { color: pal.base },
            areaStyle: useArea ? { color: pal.baseBand } : undefined,
            z: 5
          });
        }
        if (hasB) {
          series.push({
            id: "ovg-b",
            name: labelB,
            type: "line",
            data: pairsB,
            showSymbol: false,
            lineStyle: { width: 1.7, color: pal.target },
            itemStyle: { color: pal.target },
            areaStyle: useArea ? { color: pal.targetBand } : undefined,
            z: 6
          });
        }
      }
    }

    var option = {
      animation: false,
      backgroundColor: "transparent",
      textStyle: { fontFamily: CHART_FONT_FAMILY },
      legend: {
        bottom: 4,
        left: "center",
        itemGap: 14,
        data: isDelta ? [posLegend, negLegend] : [labelA, labelB],
        textStyle: { fontSize: 10.5, color: pal.text }
      },
      toolbox: {
        show: true,
        top: -2,
        right: 4,
        itemSize: 12,
        iconStyle: { borderColor: pal.muted },
        emphasis: { iconStyle: { borderColor: pal.title } },
        feature: {
          dataZoom: {
            yAxisIndex: false,
            filterMode: "none",
            icon: { zoom: "path://" },
            title: { zoom: "", back: "Step Back Zoom" },
            brushStyle: { color: pal.sliderFiller, borderColor: pal.base, borderWidth: 1 }
          },
          restore: { title: "Reset Zoom" }
        }
      },
      tooltip: {
        trigger: "axis",
        axisPointer: {
          type: "cross",
          animation: false,
          lineStyle: { color: pal.muted },
          crossStyle: { color: pal.muted },
          label: {
            backgroundColor: pal.pointerLabelBg,
            color: "#ffffff",
            formatter: function (p) {
              if (p.axisDimension === "x") return formatAxisCoord(p.value, alignMode);
              return valFmt(p.value);
            }
          }
        },
        backgroundColor: pal.tipBg,
        borderColor: pal.tipBorder,
        borderWidth: 1,
        textStyle: { color: pal.tipText, fontSize: 11.5 },
        formatter: function (params) {
          if (!params || !params.length) return "";
          var xVal = Array.isArray(params[0].value) ? params[0].value[0] : Number(params[0].axisValue);
          if (!Number.isFinite(xVal)) return "";

          var pA = hasA ? findNearestPoint(ptsA, xVal, tolA) : null;
          var pB = hasB ? findNearestPoint(ptsB, xVal, tolB) : null;
          var wallA = pA && pA.tsMs > 0 ? formatWallClock(pA.tsMs, tzA) : "";
          var wallB = pB && pB.tsMs > 0 ? formatWallClock(pB.tsMs, tzB) : "";

          var html = '<div style="font-weight:700;margin-bottom:2px">' +
            esc((alignMode === "progress" ? "Progress " : "Elapsed ") + formatAxisCoord(xVal, alignMode)) + "</div>";
          if (wallA || wallB) {
            html += '<div style="font-size:10px;color:' + pal.muted + ';margin-bottom:4px">';
            if (wallA) html += "A: " + esc(wallA);
            if (wallA && wallB) html += " &nbsp;·&nbsp; ";
            if (wallB) html += "B: " + esc(wallB);
            html += "</div>";
          }

          var row = function (swatchColor, lbl, val) {
            return '<div style="display:flex;align-items:center;justify-content:space-between;gap:12px;font-variant-numeric:tabular-nums">' +
              '<span><span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:' + swatchColor + ';margin-right:6px"></span>' + esc(lbl) + "</span>" +
              "<strong>" + esc(val) + "</strong></div>";
          };

          if (pA && pA.mean !== null) {
            var extraA = cfg.metricId === "errors" && pA.auxRate !== null ? " (" + fmtDec(pA.auxRate, 2) + "%)" : "";
            html += row(pal.base, "Baseline (A)", valFmt(pA.mean) + unitSuffix + extraA);
          }
          if (pB && pB.mean !== null) {
            var extraB = cfg.metricId === "errors" && pB.auxRate !== null ? " (" + fmtDec(pB.auxRate, 2) + "%)" : "";
            html += row(pal.target, "Target (B)", valFmt(pB.mean) + unitSuffix + extraB);
          }
          if (pA && pB && pA.mean !== null && pB.mean !== null && CMP.calcDelta) {
            var dM = CMP.calcDelta(pA.mean, pB.mean);
            var dCol = dM.abs > 0 ? posColor : (dM.abs < 0 ? negColor : pal.muted);
            html +=
              '<div style="display:flex;align-items:center;justify-content:space-between;gap:12px;margin-top:3px;padding-top:3px;border-top:1px dashed ' + pal.tipBorder + ';font-variant-numeric:tabular-nums">' +
                '<span style="font-weight:700">Δ (B − A)</span>' +
                '<strong style="color:' + dCol + '">' + esc(CMP.formatAbsDelta(dM, valFmt, unit)) + " (" + esc(CMP.formatPct(dM)) + ")</strong>" +
              "</div>";
          }
          return html;
        }
      },
      grid: { left: 56, right: 16, top: 24, bottom: 68 },
      dataZoom: [
        { id: "ovg-dz-inside", type: "inside", xAxisIndex: 0 },
        {
          id: "ovg-dz-slider",
          type: "slider",
          xAxisIndex: 0,
          height: 12,
          bottom: 32,
          showDetail: false,
          backgroundColor: pal.sliderBg,
          borderColor: pal.sliderBorder,
          fillerColor: pal.sliderFiller,
          handleStyle: { color: pal.sliderHandle, borderColor: pal.axis },
          moveHandleStyle: { color: pal.axis },
          dataBackground: { lineStyle: { color: pal.sliderDataLine }, areaStyle: { color: pal.sliderDataArea } },
          selectedDataBackground: { lineStyle: { color: pal.base }, areaStyle: { color: pal.baseBand } }
        }
      ],
      xAxis: {
        type: "value",
        min: fullMinX,
        max: fullMaxX,
        axisLine: { lineStyle: { color: pal.axis } },
        axisTick: { lineStyle: { color: pal.axis } },
        axisLabel: {
          fontSize: 10,
          color: pal.text,
          formatter: function (v) { return formatAxisCoord(v, alignMode); }
        },
        splitLine: { show: true, lineStyle: { color: pal.splitX, type: "dashed" } }
      },
      yAxis: {
        type: "value",
        name: isDelta ? ("Δ " + cfg.yAxisName) : cfg.yAxisName,
        nameTextStyle: { fontSize: 10, fontWeight: 600, color: pal.muted },
        axisLine: { show: true, lineStyle: { color: pal.axis } },
        axisTick: { show: true, lineStyle: { color: pal.axis } },
        axisLabel: {
          fontSize: 10,
          color: pal.text,
          formatter: function (v) { return (isDelta && v > 0 ? "+" : "") + valFmt(v); }
        },
        splitLine: { lineStyle: { color: pal.splitY, type: "dashed" } }
      },
      series: series
    };

    chart.group = OVERVIEW_GRID_GROUP;
    chart.setOption(option, true);
    chart.dispatchAction({
      type: "takeGlobalCursor",
      key: "dataZoomSelect",
      dataZoomSelectActive: true
    });
    return chart;
  }

  /**
   * Renders the synced 2x2 Overview Telemetry Overlay Grid matching the 4 standard report overview charts:
   * Concurrent Users, Requests per Second, Request Runtime, and Transaction Errors.
   */
  function renderOverviewGrid(cfg, forceLight) {
    if (!window.echarts || !cfg || !cfg.panels) return;
    activeOverviewGrid = cfg;

    var hasA = Boolean(cfg.tsA && Array.isArray(cfg.tsA.rows) && cfg.tsA.rows.length);
    var hasB = Boolean(cfg.tsB && Array.isArray(cfg.tsB.rows) && cfg.tsB.rows.length);
    var hasBoth = hasA && hasB;

    var panelDefs = [
      { metricId: "users", el: cfg.panels.users, yAxisName: "Users", unit: "users", polarity: "neutral", valFmt: fmtInt },
      { metricId: "rps", el: cfg.panels.rps, yAxisName: "Req/s", unit: "/s", polarity: "higher", valFmt: function (v) { return fmtDec(v, 1); } },
      { metricId: "runtime", el: cfg.panels.runtime, yAxisName: "Runtime [ms]", unit: "ms", polarity: "lower", valFmt: fmtInt },
      { metricId: "errors", el: cfg.panels.errors, yAxisName: "Errors/s", unit: "/s", polarity: "lower", valFmt: function (v) { return fmtDec(v, 2); } }
    ];

    var syncedCharts = [];
    panelDefs.forEach(function (def) {
      if (!def.el) return;
      var ch = renderCompactMetricPanel(def.el, {
        metricId: def.metricId,
        baseIdx: cfg.baseIdx,
        targetIdx: cfg.targetIdx,
        baseRun: cfg.baseRun,
        targetRun: cfg.targetRun,
        tsA: cfg.tsA,
        tsB: cfg.tsB,
        yAxisName: def.yAxisName,
        unit: def.unit,
        polarity: def.polarity,
        valFmt: def.valFmt
      }, forceLight);
      if (ch && ch.group === OVERVIEW_GRID_GROUP) {
        syncedCharts.push(ch);
      }
    });

    if (typeof window.echarts.connect === "function" && syncedCharts.length > 1) {
      window.echarts.connect(OVERVIEW_GRID_GROUP);
    }

    if (cfg.toolbarEl) {
      renderOverviewGridToolbar(cfg.toolbarEl, {
        hasBoth: hasBoth,
        statusEl: cfg.statusEl,
        onChange: function () {
          renderOverviewGrid(cfg, false);
        },
        onResetZoom: function () {
          syncedCharts.forEach(function (ch) {
            if (ch && (typeof ch.isDisposed !== "function" || !ch.isDisposed())) {
              ch.dispatchAction({ type: "restore" });
            }
          });
        }
      });
    }
  }

  function disposeOverviewGrid(panels) {
    activeOverviewGrid = null;
    if (!panels) return;
    ["users", "rps", "runtime", "errors"].forEach(function (k) {
      if (panels[k]) dispose(panels[k]);
    });
  }

  /**
   * Renders an interactive Overview Run Timeline Overlay (A vs B) from `<summary><timeSeries>`.
   */
  function renderOverviewOverlay(container, cfg) {
    if (!window.echarts || !container || !cfg) return;
    var token = (renderTokens.get(container) || 0) + 1;
    renderTokens.set(container, token);

    var spec = {
      baseIdx: cfg.baseIdx,
      targetIdx: cfg.targetIdx,
      baseRun: cfg.baseRun,
      targetRun: cfg.targetRun,
      unit: "ms",
      polarity: "lower",
      supportsMinMax: false,
      supportsErrors: true,
      toolbarEl: cfg.toolbarEl || null,
      statusEl: cfg.statusEl || null,
      summaryEl: cfg.summaryEl || null,
      buildPointsA: function (alignMode) { return normalizeOverviewSeries(cfg.tsA, cfg.tier, cfg.baseRun, alignMode); },
      buildPointsB: function (alignMode) { return normalizeOverviewSeries(cfg.tsB, cfg.tier, cfg.targetRun, alignMode); }
    };

    renderComparisonOption(container, spec, false);
  }

  function refreshAllThemes(forceLight) {
    activeContainers.forEach(function (container) {
      if (!container || !container.isConnected) {
        dispose(container);
        return;
      }
      var spec = renderSpecs.get(container);
      if (spec) {
        renderComparisonOption(container, spec, forceLight);
      }
    });
    if (activeOverviewGrid) {
      renderOverviewGrid(activeOverviewGrid, forceLight);
    }
  }

  function resize(container) {
    var chart = instances.get(container);
    if (chart && (typeof chart.isDisposed !== "function" || !chart.isDisposed())) {
      chart.resize();
    }
  }

  window.addEventListener("xlt-theme-changed", function () {
    refreshAllThemes(false);
  });
  window.addEventListener("beforeprint", function () {
    refreshAllThemes(true);
  });
  window.addEventListener("afterprint", function () {
    refreshAllThemes(false);
  });

  window.XltComparisonDynamicChart = {
    renderEntityOverlay: renderEntityOverlay,
    renderOverviewOverlay: renderOverviewOverlay,
    renderOverviewGrid: renderOverviewGrid,
    disposeOverviewGrid: disposeOverviewGrid,
    dispose: dispose,
    resize: resize,
    _formatElapsed: formatElapsed,
    _buildDeltaSeries: buildDeltaSeries,
    _smoothPairs: smoothPairs,
    _getPrefs: function () { return Object.assign({}, userPrefs); },
    _setPrefs: function (patch) { Object.assign(userPrefs, patch || {}); }
  };
})();
