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
 * XLT Modern Comparison & Trend Report — Overview Dashboard Controller (`index.html`)
 */
(function () {
  "use strict";

  var UI = window.XLT_UI || {};
  var CMP = window.XLT_CMP || {};
  var esc = UI.esc;
  var fmtInt = UI.fmtInt;
  var fmtDec = UI.fmtDec;
  var fmtCompact = UI.fmtCompact;
  var fmtBytes = UI.fmtBytes;

  var activeTrendTier = "transactions";
  var activeProfileTier = "transactions";
  var activeMoverScope = "all";

  var trendChart = null;
  var profileChart = null;
  var scenarioChart = null;
  var resizeObservers = [];

  function tierVal(run, tier, field) {
    if (!run || !run.summary || !run.summary[tier]) return null;
    var v = run.summary[tier][field];
    return v === undefined ? null : v;
  }

  function tierPct(run, tier, pctKey) {
    if (!run || !run.summary || !run.summary[tier] || !pctKey) return null;
    return UI.getPercentile(run.summary[tier], pctKey);
  }

  function renderRunPanel(run, idx, roleClass, roleLabel) {
    if (!run) return "";
    var meta = window.XLT_META || {};
    var caps = meta.capabilities || {};
    var txCount = tierVal(run, "transactions", "count");
    var txRate = tierVal(run, "transactions", "rate");
    var txErr = tierVal(run, "transactions", "errors");

    var metrics = [];
    if (run.startTime) {
      metrics.push("<span>Start: <strong>" + esc(run.startTime) + "</strong></span>");
    }
    if (run.durationDisplay) {
      metrics.push("<span>Duration: <strong>" + esc(run.durationDisplay) + "</strong></span>");
    }
    if (run.configuredUsers != null && run.configuredUsers > 0) {
      metrics.push("<span>Users: <strong>" + fmtInt(run.configuredUsers) + "</strong></span>");
    }
    if (caps.hasCounts !== false && txCount != null) {
      metrics.push("<span>Transactions: <strong>" + fmtCompact(txCount) + "</strong></span>");
    } else if (txRate != null) {
      metrics.push("<span>Tx Rate: <strong>" + fmtDec(txRate, 1) + "/s</strong></span>");
    }
    if (run.hits != null) {
      metrics.push("<span>Hits: <strong>" + fmtCompact(run.hits) + "</strong></span>");
    }
    if (run.bytesReceived != null) {
      metrics.push("<span>Received: <strong>" + esc(fmtBytes(run.bytesReceived)) + "</strong></span>");
    }
    if (txErr != null) {
      var errCls = txErr > 0 ? ' class="cell-err"' : "";
      metrics.push("<span>Tx Errors: <strong" + errCls + ">" + fmtInt(txErr) + "</strong></span>");
    }

    var scHtml = "";
    if (run.scorecard && run.scorecard.present) {
      var res = String(run.scorecard.result || "EVALUATED").toUpperCase();
      var pillCls = res === "PASSED" ? "pass" : (res === "FAILED" || res === "ERROR" ? "fail" : "warn");
      scHtml = '<span class="status-pill ' + pillCls + '">Scorecard: ' + esc(res) + "</span>";
    }

    var headActionsHtml = scHtml
      ? '<div style="display:inline-flex;align-items:center;gap:6px">' + scHtml + "</div>"
      : "";

    var commentHtml = "";
    if (run.commentHeadline || run.commentPlain) {
      commentHtml =
        '<div class="cmp-run-comment">' +
          (run.commentHeadline ? '<div class="cmp-run-comment-head">' + esc(run.commentHeadline) + "</div>" : "") +
          (run.commentPlain ? "<div>" + esc(run.commentPlain) + "</div>" : "") +
        "</div>";
    }

    return (
      '<article class="cmp-run-panel ' + roleClass + '">' +
        '<div class="cmp-run-panel-head">' +
          '<div class="cmp-run-panel-title">' +
            '<span class="cmp-run-badge ' + roleClass + '">' + esc(roleLabel) + "</span>" +
            "<span>#" + (idx + 1) + " " + esc(run.name || ("Run " + (idx + 1))) + "</span>" +
          "</div>" +
          headActionsHtml +
        "</div>" +
        '<div class="cmp-run-panel-meta">' + metrics.join("") + "</div>" +
        commentHtml +
      "</article>"
    );
  }

  function isTrendOverviewMode(st) {
    var s = st || CMP.getState();
    return Boolean((CMP.isTrendReport && CMP.isTrendReport()) && s.mode === "trend");
  }

  function seriesMedian(vals) {
    var nums = [];
    for (var i = 0; i < vals.length; i++) {
      var v = vals[i];
      if (v !== null && v !== undefined && v !== "" && Number.isFinite(Number(v))) nums.push(Number(v));
    }
    if (!nums.length) return null;
    nums.sort(function (a, b) { return a - b; });
    var mid = Math.floor(nums.length / 2);
    return nums.length % 2 === 1 ? nums[mid] : (nums[mid - 1] + nums[mid]) / 2;
  }

  function renderSideBySideRuns(baseRun, targetRun, st) {
    var sec = document.getElementById("sec-runs-compare");
    if (!sec) return;
    if (isTrendOverviewMode(st) || !baseRun || !targetRun) {
      sec.hidden = true;
      return;
    }
    sec.hidden = false;
    sec.innerHTML =
      '<div class="cmp-runs-card">' +
        renderRunPanel(baseRun, st.baseIdx, "is-base", "Baseline (A)") +
        '<div class="cmp-runs-vs" aria-hidden="true">vs</div>' +
        renderRunPanel(targetRun, st.targetIdx, "is-target", "Target (B)") +
      "</div>";
  }

  function renderTimelineAndTrajectory(st) {
    var sec = document.getElementById("sec-trend");
    if (!sec) return;
    var runs = CMP.getRuns();
    if (runs.length < 3) {
      sec.hidden = true;
      disposeChart(trendChart);
      trendChart = null;
      return;
    }
    sec.hidden = false;
    var trendMode = isTrendOverviewMode(st);
    var lastIdx = runs.length - 1;

    var tipEl = document.getElementById("tip-cmp-timeline");
    if (tipEl) {
      tipEl.innerHTML = trendMode
        ? "Plots all " + runs.length + " runs chronologically. Click any run card to compare it against the latest run in <strong>Compare A » B</strong> mode."
        : "Click a run to set <strong>Target (B)</strong>, or <kbd>Shift</kbd>+Click to set <strong>Baseline (A)</strong>.";
    }

    var strip = document.getElementById("cmp-timeline-strip");
    if (strip) {
      strip.innerHTML = "";
      runs.forEach(function (run, idx) {
        var isLatest = idx === lastIdx;
        var isBase = !trendMode && idx === st.baseIdx;
        var isTarget = !trendMode && idx === st.targetIdx;
        var btn = document.createElement("button");
        btn.type = "button";
        btn.className = "cmp-timeline-node" +
          (trendMode && isLatest ? " is-target" : "") +
          (isBase ? " is-base" : "") +
          (isTarget ? " is-target" : "");
        btn.title = trendMode
          ? (isLatest
            ? "Latest run (#" + runs.length + ") — click to compare Prev » Latest"
            : "Click to compare Run #" + (idx + 1) + " against Latest (#" + runs.length + ")")
          : "Click to compare as Target (B) · Shift+Click to set Baseline (A)";

        var rolesHtml = "";
        if (trendMode) {
          if (isLatest) rolesHtml += '<span class="cmp-node-role target">Latest</span>';
        } else {
          if (isBase) rolesHtml += '<span class="cmp-node-role base">Base A</span>';
          if (isTarget) rolesHtml += '<span class="cmp-node-role target">Target B</span>';
        }

        var txRate = tierVal(run, "transactions", "rate");
        var txMean = tierVal(run, "transactions", "mean");
        var txErr = tierVal(run, "transactions", "errors");
        var statParts = [];
        if (txRate != null) statParts.push(fmtDec(txRate, 1) + " tx/s");
        if (txMean != null) statParts.push(fmtInt(txMean) + " ms");
        if (txErr != null) statParts.push(fmtInt(txErr) + " err");

        btn.innerHTML =
          '<div class="cmp-node-top">' +
            '<span class="cmp-node-idx">Run #' + (idx + 1) + "</span>" +
            '<span style="display:inline-flex;gap:4px">' + rolesHtml + "</span>" +
          "</div>" +
          '<div class="cmp-node-name">' + esc(run.commentHeadline || run.name || ("Run " + (idx + 1))) + "</div>" +
          (run.commentHeadline && run.name ? '<div class="cmp-node-date">' + esc(run.name) + "</div>" : "") +
          (run.startTime ? '<div class="cmp-node-date">' + esc(run.startTime) + "</div>" : "") +
          '<div class="cmp-node-stats">' + esc(statParts.join(" · ")) + "</div>";

        btn.addEventListener("click", function (e) {
          if (trendMode) {
            var basePick = isLatest ? Math.max(0, lastIdx - 1) : idx;
            CMP.setState({ mode: "compare", baseIdx: basePick, targetIdx: lastIdx });
          } else if (e.shiftKey) {
            CMP.setState({ baseIdx: idx });
          } else {
            CMP.setState({ targetIdx: idx });
          }
        });
        strip.appendChild(btn);
      });
    }

    renderTrendTrajectoryChart();
  }

  function renderKpiCardHtml(label, valA, valB, fmtFn, unit, polarity, subHtml, opts) {
    opts = opts || {};
    var delta = CMP.calcDelta(valA, valB);
    var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
    var defaultDb = (polarity === "error" || opts.isError) ? th.errorsRelativePercentage : th.runtimeRelativePercentage;
    var pClass = CMP.polarityClass(delta, polarity, opts.deadband !== undefined ? opts.deadband : defaultDb, opts);
    var pillUnit = opts.pillUnit !== undefined ? opts.pillUnit : unit;
    var pillText = (opts.absPill && delta.status === "both") ? CMP.formatAbsDelta(delta, fmtFn, pillUnit) : CMP.formatPct(delta);
    var u = unit ? " " + unit : "";
    var currHtml;
    if (delta.valB !== null) {
      if (opts.mutedUnit && unit) {
        currHtml = esc(fmtFn(delta.valB)) + ' <span class="cmp-kpi-unit-muted">' + esc(unit) + "</span>";
      } else {
        currHtml = esc(fmtFn(delta.valB) + u);
      }
    } else {
      currHtml = "—";
    }
    var prevUnit = opts.prevUnit !== undefined ? (opts.prevUnit ? " " + opts.prevUnit : "") : u;
    var prevText = delta.valA !== null ? "from " + fmtFn(delta.valA) + prevUnit : "not in baseline";
    var currClass = "cmp-kpi-curr";
    if (opts.statusErrorAccent && delta.valB !== null) {
      currClass += delta.valB > 0 ? " is-fail" : " is-pass";
    } else if (opts.warnAccent && delta.valB > 0) {
      currClass += " cell-warn";
    }

    return (
      '<article class="kpi-card">' +
        '<div class="cmp-kpi-head">' +
          '<span class="kpi-label">' + esc(label) + "</span>" +
          '<span class="cmp-delta-pill ' + pClass + '">' + esc(pillText) + "</span>" +
        "</div>" +
        '<div class="cmp-kpi-pair">' +
          '<span class="' + currClass + '">' + currHtml + "</span>" +
          '<span class="cmp-kpi-prev">' + esc(prevText) + "</span>" +
        "</div>" +
        '<div class="kpi-sub">' + subHtml + "</div>" +
      "</article>"
    );
  }

  function runTotalBytes(run) {
    if (!run) return null;
    if (run.bytesSent != null || run.bytesReceived != null) {
      return (Number(run.bytesSent) || 0) + (Number(run.bytesReceived) || 0);
    }
    var reqSent = tierVal(run, "requests", "sentTotal");
    var reqRecv = tierVal(run, "requests", "recvTotal");
    if (reqSent != null || reqRecv != null) {
      return (Number(reqSent) || 0) + (Number(reqRecv) || 0);
    }
    return null;
  }

  function tierErrPct(run, tier) {
    var pct = tierVal(run, tier, "errPct");
    if (pct != null) return Number(pct) || 0;
    var cnt = tierVal(run, tier, "count");
    var err = tierVal(run, tier, "errors");
    if (cnt != null && Number(cnt) > 0 && err != null) {
      return (Number(err) / Number(cnt)) * 100;
    }
    return err != null ? 0 : null;
  }

  function renderTrendKpiCardHtml(label, values, fmtFn, unit, polarity, subHtml, opts) {
    opts = opts || {};
    var stats = CMP.calcSeriesStats(values, {
      polarity: polarity,
      deadband: opts.deadband,
      minAbs: opts.minAbs,
      forceAbs: opts.forceAbs,
      isError: opts.isError
    });
    var u = unit ? " " + unit : "";
    var currHtml;
    if (stats.latest !== null) {
      if (opts.mutedUnit && unit) {
        currHtml = esc(fmtFn(stats.latest)) + ' <span class="cmp-kpi-unit-muted">' + esc(unit) + "</span>";
      } else {
        currHtml = esc(fmtFn(stats.latest) + u);
      }
    } else {
      currHtml = "—";
    }
    var prevUnit = opts.prevUnit !== undefined ? (opts.prevUnit ? " " + opts.prevUnit : "") : u;
    var medText = stats.median !== null ? ("med " + fmtFn(stats.median) + prevUnit) : "";
    var pillUnit = opts.pillUnit !== undefined ? opts.pillUnit : unit;
    var pillText = stats.hasLatest
      ? ((opts.absPill && stats.vsMedian.status === "both")
        ? (CMP.formatAbsDelta(stats.vsMedian, fmtFn, pillUnit) + " vs med")
        : (CMP.formatPct(stats.vsMedian) + " vs med"))
      : "—";
    var currClass = "cmp-kpi-curr";
    if (opts.statusErrorAccent && stats.latest !== null) {
      currClass += stats.latest > 0 ? " is-fail" : " is-pass";
    }
    var sparkHtml = CMP.renderSparklineSvg(values, {
      stats: stats,
      polarity: polarity,
      width: 220,
      height: 26,
      className: "cmp-kpi-spark",
      title: label + " across " + stats.presentCount + " runs · Min " +
        (stats.min !== null ? fmtFn(stats.min) + u : "—") + " · Med " +
        (stats.median !== null ? fmtFn(stats.median) + u : "—") + " · Max " +
        (stats.max !== null ? fmtFn(stats.max) + u : "—")
    });

    return (
      '<article class="kpi-card">' +
        '<div class="cmp-kpi-head">' +
          '<span class="kpi-label">' + esc(label) + "</span>" +
          '<span class="cmp-delta-pill ' + stats.latestClass + '">' + esc(pillText) + "</span>" +
        "</div>" +
        '<div class="cmp-kpi-pair">' +
          '<span class="' + currClass + '">' + currHtml + "</span>" +
          (medText ? '<span class="cmp-kpi-prev">' + esc(medText) + "</span>" : "") +
        "</div>" +
        '<div class="cmp-kpi-spark-wrap">' + sparkHtml + "</div>" +
        '<div class="kpi-sub">' + subHtml + "</div>" +
      "</article>"
    );
  }

  function renderTrendKpiCards() {
    var grid = document.getElementById("sec-kpis");
    if (!grid) return;
    var runs = CMP.getRuns();
    if (!runs.length) return;
    var meta = window.XLT_META || {};
    var caps = meta.capabilities || {};
    var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };

    // 1. Total Transactions across runs
    var txCounts = runs.map(function (r) { return tierVal(r, "transactions", "count"); });
    var txRates = runs.map(function (r) { return tierVal(r, "transactions", "rate"); });
    var hasTxCount = caps.hasCounts !== false && txCounts.some(function (v) { return v !== null; });
    var card1;
    if (hasTxCount) {
      var txSt = CMP.calcSeriesStats(txCounts, { polarity: "higher" });
      var rateSt = CMP.calcSeriesStats(txRates, { polarity: "higher" });
      var txSub = "Range: " + fmtInt(txSt.min, "—") + " – " + fmtInt(txSt.max, "—") + " tx" +
        (rateSt.latest !== null ? (" • Latest: " + fmtDec(rateSt.latest, 2) + " tx/s") : "");
      card1 = renderTrendKpiCardHtml("Total Transactions", txCounts, fmtInt, "tx", "higher", txSub);
    } else {
      var txRateSt = CMP.calcSeriesStats(txRates, { polarity: "higher" });
      card1 = renderTrendKpiCardHtml("Total Transactions", txRates, function (n) { return fmtDec(n, 2); }, "tx/s", "higher",
        "Range: " + fmtDec(txRateSt.min, 2, "—") + " – " + fmtDec(txRateSt.max, 2, "—") + " tx/s");
    }

    // 2. Request Runtime Mean across runs
    var reqMeans = runs.map(function (r) { return tierVal(r, "requests", "mean"); });
    var reqSt = CMP.calcSeriesStats(reqMeans, { polarity: "lower", minAbs: th.runtimeMinAbsMs, forceAbs: th.runtimeForceAbsMs });
    var latestRun = runs[runs.length - 1];
    var p50L = tierPct(latestRun, "requests", "50");
    var reqPcts = UI.getConfiguredPercentiles(runs.map(function (r) { return r && r.summary && r.summary.requests; }).filter(Boolean));
    var tailKey = UI.pickRepresentativePercentile(reqPcts.filter(function (p) { return String(p).trim() !== "50"; }));
    var tailL = tailKey ? tierPct(latestRun, "requests", tailKey) : null;
    var reqSubParts = ["Range: " + fmtInt(reqSt.min, "—") + " – " + fmtInt(reqSt.max, "—") + "\u00A0ms"];
    if (p50L != null) reqSubParts.push("Latest P50: " + fmtInt(p50L));
    if (tailKey && tailL != null) reqSubParts.push("P" + esc(tailKey) + ": " + fmtInt(tailL) + "\u00A0ms");
    var card2 = renderTrendKpiCardHtml("Request Runtime Mean", reqMeans, fmtInt, "ms", "lower",
      reqSubParts.join(" • "), { minAbs: th.runtimeMinAbsMs, forceAbs: th.runtimeForceAbsMs });

    // 3. Reliability across runs
    var txErrs = runs.map(function (r) { return tierVal(r, "transactions", "errors"); });
    var totalErrSum = 0;
    var errRunCount = 0;
    txErrs.forEach(function (e) {
      if (e !== null && Number.isFinite(Number(e))) {
        totalErrSum += Number(e);
        if (Number(e) > 0) errRunCount++;
      }
    });
    var latestTxErrPct = tierErrPct(latestRun, "transactions");
    var relSub = "Total: " + fmtInt(totalErrSum) + " err across " + errRunCount + "/" + runs.length + " runs" +
      (latestTxErrPct != null ? (" • Latest: " + fmtDec(latestTxErrPct, 3) + "% tx") : "");
    var card3 = renderTrendKpiCardHtml("Reliability", txErrs, fmtInt, "Errors", "error", relSub,
      { deadband: th.errorsRelativePercentage, minAbs: th.errorsMinAbs, absPill: true, isError: true, statusErrorAccent: true, mutedUnit: true, prevUnit: "", pillUnit: "err" });

    // 4. Data Transferred across runs
    var bytesArr = runs.map(runTotalBytes);
    var bSt = CMP.calcSeriesStats(bytesArr, { polarity: "neutral" });
    var latestHits = latestRun && (latestRun.hits != null ? latestRun.hits : tierVal(latestRun, "requests", "count"));
    var dataSub = "Range: " + (bSt.min !== null ? fmtBytes(bSt.min) : "—") + " – " + (bSt.max !== null ? fmtBytes(bSt.max) : "—") +
      (latestHits != null ? (" • Latest: " + fmtCompact(latestHits) + "\u00A0reqs") : "");
    var card4 = renderTrendKpiCardHtml("Data Transferred", bytesArr, fmtBytes, "", "neutral", dataSub);

    grid.innerHTML = card1 + card2 + card3 + card4;
  }

  function renderKpiCards(baseRun, targetRun, st) {
    if (isTrendOverviewMode(st)) {
      renderTrendKpiCards();
      return;
    }
    var grid = document.getElementById("sec-kpis");
    if (!grid || !baseRun || !targetRun) return;
    var meta = window.XLT_META || {};
    var caps = meta.capabilities || {};

    // 1. Completed Transactions (aligned with standard report Overview)
    var txCountA = tierVal(baseRun, "transactions", "count");
    var txCountB = tierVal(targetRun, "transactions", "count");
    var txRateA = tierVal(baseRun, "transactions", "rate");
    var txRateB = tierVal(targetRun, "transactions", "rate");
    var txCphA = tierVal(baseRun, "transactions", "cph");
    var txCphB = tierVal(targetRun, "transactions", "cph");
    var card1;
    if (caps.hasCounts !== false && (txCountA != null || txCountB != null)) {
      var txSubParts = [];
      if (txCphA != null || txCphB != null) {
        txSubParts.push((txCphA != null ? fmtInt(txCphA) : "—") + " » " + (txCphB != null ? fmtInt(txCphB) : "—") + " tx/h");
      }
      if (txRateA != null || txRateB != null) {
        txSubParts.push((txRateA != null ? fmtDec(txRateA, 2) : "—") + " » " + (txRateB != null ? fmtDec(txRateB, 2) : "—") + " tx/s");
      }
      card1 = renderKpiCardHtml("Total Transactions", txCountA, txCountB, fmtInt, "tx", "higher",
        txSubParts.length ? txSubParts.join(" • ") : "Total transactions");
    } else {
      var txFallbackSub = (txCphA != null || txCphB != null)
        ? (txCphA != null ? fmtInt(txCphA) : "—") + " » " + (txCphB != null ? fmtInt(txCphB) : "—") + " tx/h"
        : "Transaction throughput";
      card1 = renderKpiCardHtml("Total Transactions", txRateA, txRateB, function (n) { return fmtDec(n, 2); }, "tx/s", "higher", txFallbackSub);
    }

    // 2. Request Runtime Mean (aligned with standard report Overview)
    var reqMeanA = tierVal(baseRun, "requests", "mean");
    var reqMeanB = tierVal(targetRun, "requests", "mean");
    var reqPcts = UI.getConfiguredPercentiles(
      [baseRun.summary && baseRun.summary.requests, targetRun.summary && targetRun.summary.requests].filter(Boolean)
    );
    var p50A = tierPct(baseRun, "requests", "50");
    var p50B = tierPct(targetRun, "requests", "50");
    var tailPctKey = UI.pickRepresentativePercentile(
      reqPcts.filter(function (p) { return String(p).trim() !== "50"; })
    );
    var tailA = tailPctKey ? tierPct(baseRun, "requests", tailPctKey) : null;
    var tailB = tailPctKey ? tierPct(targetRun, "requests", tailPctKey) : null;
    var reqMaxA = tierVal(baseRun, "requests", "max");
    var reqMaxB = tierVal(targetRun, "requests", "max");
    var reqSubParts = [];
    if (p50A != null || p50B != null) {
      reqSubParts.push("P50: " + fmtInt(p50A, "—") + " » " + fmtInt(p50B, "—"));
    }
    if (tailPctKey && (tailA != null || tailB != null)) {
      reqSubParts.push("P" + esc(tailPctKey) + ": " + fmtInt(tailA, "—") + " » " + fmtInt(tailB, "—"));
    }
    if (reqMaxA != null || reqMaxB != null) {
      reqSubParts.push("Max: " + fmtInt(reqMaxA, "—") + " » " + fmtInt(reqMaxB, "—") + "\u00A0ms");
    } else if (reqSubParts.length) {
      reqSubParts[reqSubParts.length - 1] += "\u00A0ms";
    }
    var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
    var card2 = renderKpiCardHtml("Request Runtime Mean", reqMeanA, reqMeanB, fmtInt, "ms", "lower",
      reqSubParts.length ? reqSubParts.join(" • ") : "Mean HTTP request runtime",
      { minAbs: th.runtimeMinAbsMs, forceAbs: th.runtimeForceAbsMs });

    // 3. Reliability (aligned with standard report Overview)
    var errA = tierVal(baseRun, "transactions", "errors");
    var errB = tierVal(targetRun, "transactions", "errors");
    var txErrPctA = tierErrPct(baseRun, "transactions");
    var txErrPctB = tierErrPct(targetRun, "transactions");
    var reqErrPctA = tierErrPct(baseRun, "requests");
    var reqErrPctB = tierErrPct(targetRun, "requests");
    var relSubParts = [];
    if (txErrPctA != null || txErrPctB != null) {
      relSubParts.push((txErrPctA != null ? fmtDec(txErrPctA, 3) + "%" : "—") + " » " + (txErrPctB != null ? fmtDec(txErrPctB, 3) + "%" : "—") + " tx");
    }
    if (reqErrPctA != null || reqErrPctB != null) {
      relSubParts.push((reqErrPctA != null ? fmtDec(reqErrPctA, 3) + "%" : "—") + " » " + (reqErrPctB != null ? fmtDec(reqErrPctB, 3) + "%" : "—") + " req error rate");
    }
    var card3 = renderKpiCardHtml("Reliability", errA, errB, fmtInt, "Errors", "error",
      relSubParts.length ? relSubParts.join(" • ") : "Transaction & request error rates",
      { deadband: th.errorsRelativePercentage, minAbs: th.errorsMinAbs, absPill: true, isError: true, statusErrorAccent: true, mutedUnit: true, prevUnit: "", pillUnit: "err" });

    // 4. Data Transferred (aligned with standard report Overview)
    var totalBytesA = runTotalBytes(baseRun);
    var totalBytesB = runTotalBytes(targetRun);
    var durA = Number(baseRun.durationSec) || 0;
    var durB = Number(targetRun.durationSec) || 0;
    var bwA = (totalBytesA != null && durA > 0) ? totalBytesA / durA : null;
    var bwB = (totalBytesB != null && durB > 0) ? totalBytesB / durB : null;
    var reqsA = baseRun.hits != null ? baseRun.hits : tierVal(baseRun, "requests", "count");
    var reqsB = targetRun.hits != null ? targetRun.hits : tierVal(targetRun, "requests", "count");
    var dataSubParts = [];
    if (bwA != null || bwB != null) {
      dataSubParts.push((bwA != null ? fmtBytes(bwA) + "/s" : "—") + " » " + (bwB != null ? fmtBytes(bwB) + "/s" : "—"));
    }
    if (reqsA != null || reqsB != null) {
      dataSubParts.push((reqsA != null ? fmtInt(reqsA) : "—") + " » " + (reqsB != null ? fmtInt(reqsB) : "—") + "\u00A0requests");
    }
    var card4 = renderKpiCardHtml("Data Transferred", totalBytesA, totalBytesB, fmtBytes, "", "neutral",
      dataSubParts.length ? dataSubParts.join(" • ") : "Sent & received payload volume");

    grid.innerHTML = card1 + card2 + card3 + card4;
  }

  // =========================================================================
  // ECharts Visuals (Theme-aware, Offline)
  // =========================================================================

  function themePalette() {
    var dark = document.documentElement.classList.contains("dark-theme");
    return {
      dark: dark,
      text: dark ? "#e4e4e7" : "#18181b",
      muted: dark ? "#a1a1aa" : "#666e7a",
      split: dark ? "#2e2e36" : "#e5e7eb",
      axis: dark ? "#3f3f46" : "#cbd5e1",
      tipBg: dark ? "rgba(28, 28, 31, 0.96)" : "rgba(255, 255, 255, 0.96)",
      tipBorder: dark ? "#3f3f46" : "#c9d0d8",
      baseColor: dark ? "#60a5fa" : "#244b73",
      targetColor: dark ? "#fb923c" : "#e07000",
      errColor: dark ? "#f87171" : "#dc2626",
      throughputColor: dark ? "#3b82f6" : "#244b73"
    };
  }

  function ensureChart(domId, existing) {
    var dom = document.getElementById(domId);
    if (!dom || typeof window.echarts === "undefined") return null;
    if (existing && !existing.isDisposed()) return existing;
    var chart = window.echarts.init(dom, null, { renderer: "canvas" });
    if (typeof window.ResizeObserver !== "undefined") {
      var ro = new window.ResizeObserver(function () {
        if (!chart.isDisposed()) chart.resize();
      });
      ro.observe(dom);
      resizeObservers.push(ro);
    }
    return chart;
  }

  function disposeChart(ch) {
    if (ch && !ch.isDisposed()) ch.dispose();
  }

  function ensureTrendSeriesBar(chartDom) {
    var bar = document.getElementById("cmp-trend-series-bar");
    var status = document.getElementById("cmp-trend-series-status");
    if (!bar && chartDom && chartDom.parentNode) {
      bar = document.createElement("div");
      bar.id = "cmp-trend-series-bar";
      bar.className = "cmp-series-bar";
      bar.setAttribute("role", "toolbar");
      bar.setAttribute("focusgroup", "toolbar wrap");
      bar.setAttribute("aria-label", "Trajectory chart series");
      bar.setAttribute("aria-controls", "chart-trend-trajectory");
      chartDom.parentNode.insertBefore(bar, chartDom);
    }
    if (!status && chartDom && chartDom.parentNode) {
      status = document.createElement("span");
      status.id = "cmp-trend-series-status";
      status.className = "sr-only";
      status.setAttribute("role", "status");
      status.setAttribute("aria-live", "polite");
      chartDom.parentNode.insertBefore(status, chartDom);
    }
    return { bar: bar, status: status };
  }

  function renderTrendTrajectoryChart() {
    var dom = document.getElementById("chart-trend-trajectory");
    if (!dom) return;
    var runs = CMP.getRuns();
    if (runs.length < 3) return;
    trendChart = ensureChart("chart-trend-trajectory", trendChart);
    if (!trendChart) return;

    var pal = themePalette();
    var st = CMP.getState();
    var runMetrics = runs.map(function (r) {
      return r && r.summary && r.summary[activeTrendTier] ? r.summary[activeTrendTier] : null;
    });
    var pcts = UI.getConfiguredPercentiles(runMetrics.filter(Boolean));
    var traj = CMP.buildTrajectoryConfig({
      runs: runs,
      runMetrics: runMetrics,
      pcts: pcts,
      baseIdx: st.baseIdx,
      targetIdx: st.targetIdx,
      dark: pal.dark,
      valueUnit: "ms",
      valueFmt: fmtInt,
      showErrors: true,
      showEvents: activeTrendTier === "transactions",
      useHeadline: true
    });

    var els = ensureTrendSeriesBar(dom);
    if (els.bar && CMP.renderTrajectoryToolbar) {
      CMP.renderTrajectoryToolbar(els.bar, traj.seriesDefs, {
        statusEl: els.status,
        onChange: renderTrendTrajectoryChart
      });
    }

    trendChart.setOption(traj.echartOption, true);
  }

  function renderProfileChart(baseRun, targetRun, st) {
    profileChart = ensureChart("chart-profile-overlay", profileChart);
    if (!profileChart || !baseRun || !targetRun) return;

    var trendMode = isTrendOverviewMode(st);
    var runs = CMP.getRuns();
    var latestRun = runs[runs.length - 1] || targetRun;
    var profTitle = document.getElementById("cmp-profile-title");
    if (profTitle) {
      profTitle.textContent = trendMode ? "Latency Distribution (Median vs Latest)" : "Latency Distribution (A vs B)";
    }

    var pal = themePalette();
    var pcts = UI.getConfiguredPercentiles();
    var cats = ["Mean"];
    var valsA, valsB;
    if (trendMode) {
      valsA = [seriesMedian(runs.map(function (r) { return tierVal(r, activeProfileTier, "mean"); }))];
      valsB = [tierVal(latestRun, activeProfileTier, "mean")];
      var medSeries = runs.map(function (r) { return tierVal(r, activeProfileTier, "median"); });
      var hasConfiguredP50T = pcts.some(function (p) { return Number(p) === 50; });
      if (!hasConfiguredP50T && medSeries.some(function (v) { return v != null; })) {
        cats.push("Median");
        valsA.push(seriesMedian(medSeries));
        valsB.push(tierVal(latestRun, activeProfileTier, "median"));
      }
      if (pcts.length) {
        pcts.forEach(function (p) {
          cats.push("P" + p);
          valsA.push(seriesMedian(runs.map(function (r) { return tierPct(r, activeProfileTier, p); })));
          valsB.push(tierPct(latestRun, activeProfileTier, p));
        });
      } else {
        cats.unshift("Min");
        valsA.unshift(seriesMedian(runs.map(function (r) { return tierVal(r, activeProfileTier, "min"); })));
        valsB.unshift(tierVal(latestRun, activeProfileTier, "min"));
        cats.push("Max");
        valsA.push(seriesMedian(runs.map(function (r) { return tierVal(r, activeProfileTier, "max"); })));
        valsB.push(tierVal(latestRun, activeProfileTier, "max"));
      }
    } else {
      valsA = [tierVal(baseRun, activeProfileTier, "mean")];
      valsB = [tierVal(targetRun, activeProfileTier, "mean")];
      var profMedA = tierVal(baseRun, activeProfileTier, "median");
      var profMedB = tierVal(targetRun, activeProfileTier, "median");
      var hasConfiguredP50 = pcts.some(function (p) { return Number(p) === 50; });
      if (!hasConfiguredP50 && (profMedA != null || profMedB != null)) {
        cats.push("Median");
        valsA.push(profMedA);
        valsB.push(profMedB);
      }

      if (pcts.length) {
        pcts.forEach(function (p) {
          cats.push("P" + p);
          valsA.push(tierPct(baseRun, activeProfileTier, p));
          valsB.push(tierPct(targetRun, activeProfileTier, p));
        });
      } else {
        cats.unshift("Min");
        valsA.unshift(tierVal(baseRun, activeProfileTier, "min"));
        valsB.unshift(tierVal(targetRun, activeProfileTier, "min"));
        cats.push("Max");
        valsA.push(tierVal(baseRun, activeProfileTier, "max"));
        valsB.push(tierVal(targetRun, activeProfileTier, "max"));
      }
    }

    var nameA = trendMode ? ("Series Median (" + runs.length + " Runs)") : "Baseline (A)";
    var nameB = trendMode ? ("Latest (#" + runs.length + ")") : "Target (B)";

    profileChart.setOption({
      animationDuration: 220,
      textStyle: { fontFamily: CMP.CHART_FONT_FAMILY || '"Roboto Condensed", Roboto, sans-serif' },
      tooltip: {
        trigger: "axis",
        backgroundColor: pal.tipBg,
        borderColor: pal.tipBorder,
        borderWidth: 1,
        textStyle: { color: pal.text, fontSize: 12 },
        formatter: function (params) {
          if (!params || !params.length) return "";
          var s = "<strong>" + esc(params[0].axisValue) + " Runtime</strong><br/>";
          params.forEach(function (p) {
            s += p.marker + " " + esc(p.seriesName) + ": <strong>" + fmtInt(p.value, "—") + " ms</strong><br/>";
          });
          if (params.length >= 2 && params[0].value != null && params[1].value != null) {
            var d = CMP.calcDelta(params[0].value, params[1].value);
            s += "Δ: <strong>" + esc(CMP.formatAbsDelta(d, fmtInt, "ms")) + " (" + esc(CMP.formatPct(d)) + ")</strong>";
          }
          return s;
        }
      },
      legend: {
        type: "scroll",
        bottom: 4,
        textStyle: { color: pal.muted, fontSize: 11 }
      },
      grid: { left: 60, right: 20, top: 30, bottom: 56 },
      xAxis: {
        type: "category",
        data: cats,
        axisLine: { lineStyle: { color: pal.axis } },
        axisLabel: { color: pal.muted, fontSize: 11 }
      },
      yAxis: {
        type: "value",
        name: "Runtime [ms]",
        nameTextStyle: { color: pal.muted, fontSize: 10 },
        axisLabel: { color: pal.muted, fontSize: 11 },
        splitLine: { lineStyle: { color: pal.split } }
      },
      series: [
        {
          name: nameA,
          type: "bar",
          barGap: "18%",
          barMaxWidth: 28,
          data: valsA,
          itemStyle: { color: pal.baseColor, borderRadius: [3, 3, 0, 0] }
        },
        {
          name: nameB,
          type: "bar",
          barMaxWidth: 28,
          data: valsB,
          itemStyle: { color: pal.targetColor, borderRadius: [3, 3, 0, 0] }
        }
      ]
    }, true);
  }

  function renderTopScenarioChart(baseRun, targetRun, st) {
    scenarioChart = ensureChart("chart-scenario-shift", scenarioChart);
    if (!scenarioChart || !baseRun || !targetRun) return;

    var trendMode = isTrendOverviewMode(st);
    var runs = CMP.getRuns();
    var lastIdx = Math.max(0, runs.length - 1);
    var scenTitle = document.getElementById("cmp-scenario-title");
    if (scenTitle) {
      scenTitle.textContent = trendMode ? "Top Scenario Mean Runtime (Median vs Latest)" : "Top Scenario Mean Runtime (A vs B)";
    }
    var scenTip = document.getElementById("tip-cmp-top-scenarios");
    if (scenTip) {
      scenTip.textContent = trendMode
        ? "Compares the slowest key scenarios between their historical series median and the latest run."
        : "Compares the slowest key scenarios side-by-side between Baseline (A) and Target (B).";
    }

    var ov = window.XLT_OVERVIEW || {};
    var pool = (ov.transactions && ov.transactions.length) ? ov.transactions
      : ((ov.actions && ov.actions.length) ? ov.actions : (ov.requests || []));

    var ranked;
    if (trendMode) {
      ranked = pool.map(function (it) {
        var meanVals = runs.map(function (_, i) {
          var rm = it.runs && it.runs[i];
          return rm && rm.mean != null ? Number(rm.mean) : null;
        });
        var med = seriesMedian(meanVals);
        var last = meanVals[lastIdx];
        if (med === null && last === null) return null;
        return { name: it.name, mA: med, mB: last, rank: Math.max(med || 0, last || 0) };
      }).filter(Boolean).sort(function (a, b) { return b.rank - a.rank; }).slice(0, 10).reverse();
    } else {
      ranked = pool.filter(function (it) {
        var rA = it.runs && it.runs[st.baseIdx];
        var rB = it.runs && it.runs[st.targetIdx];
        return (rA && rA.mean != null) || (rB && rB.mean != null);
      }).map(function (it) {
        var rA = it.runs && it.runs[st.baseIdx];
        var rB = it.runs && it.runs[st.targetIdx];
        var mA = rA && rA.mean != null ? Number(rA.mean) : 0;
        var mB = rB && rB.mean != null ? Number(rB.mean) : 0;
        return { name: it.name, mA: rA ? rA.mean : null, mB: rB ? rB.mean : null, rank: Math.max(mA, mB) };
      }).sort(function (a, b) { return b.rank - a.rank; }).slice(0, 10).reverse();
    }

    var nameA = trendMode ? "Series Median" : "Baseline (A)";
    var nameB = trendMode ? ("Latest (#" + runs.length + ")") : "Target (B)";

    var pal = themePalette();
    scenarioChart.setOption({
      animationDuration: 220,
      textStyle: { fontFamily: CMP.CHART_FONT_FAMILY || '"Roboto Condensed", Roboto, sans-serif' },
      tooltip: {
        trigger: "axis",
        axisPointer: { type: "shadow" },
        backgroundColor: pal.tipBg,
        borderColor: pal.tipBorder,
        borderWidth: 1,
        textStyle: { color: pal.text, fontSize: 12 }
      },
      legend: {
        bottom: 4,
        textStyle: { color: pal.muted, fontSize: 11 }
      },
      grid: { left: 170, right: 24, top: 14, bottom: 56 },
      xAxis: {
        type: "value",
        name: "Mean [ms]",
        nameTextStyle: { color: pal.muted, fontSize: 10 },
        axisLabel: { color: pal.muted, fontSize: 11 },
        splitLine: { lineStyle: { color: pal.split } }
      },
      yAxis: {
        type: "category",
        data: ranked.map(function (x) { return x.name; }),
        axisLine: { lineStyle: { color: pal.axis } },
        axisLabel: { color: pal.muted, fontSize: 11, width: 155, overflow: "truncate" }
      },
      series: [
        {
          name: nameA,
          type: "bar",
          data: ranked.map(function (x) { return x.mA; }),
          barMaxWidth: 12,
          itemStyle: { color: pal.baseColor, borderRadius: [0, 3, 3, 0] }
        },
        {
          name: nameB,
          type: "bar",
          data: ranked.map(function (x) { return x.mB; }),
          barMaxWidth: 12,
          itemStyle: { color: pal.targetColor, borderRadius: [0, 3, 3, 0] }
        }
      ]
    }, true);
  }

  // =========================================================================
  // Top Regressions & Improvements
  // =========================================================================

  function renderMovers(st) {
    var trendMode = isTrendOverviewMode(st);
    var runs = CMP.getRuns();
    var lastIdx = Math.max(0, runs.length - 1);

    var mTitle = document.getElementById("cmp-movers-title");
    if (mTitle) {
      mTitle.textContent = trendMode
        ? "Notable Shifts (Latest Run vs Series Median)"
        : "Notable Shifts Between Baseline (A) and Target (B)";
    }
    var regTitle = document.getElementById("cmp-regressions-title");
    if (regTitle) {
      regTitle.textContent = trendMode
        ? "Slower Than Median & Error Spikes"
        : "Largest Latency Increases & Error Spikes";
    }
    var impTitle = document.getElementById("cmp-improvements-title");
    if (impTitle) {
      impTitle.textContent = trendMode
        ? "Faster Than Median & Error Drops"
        : "Largest Speedups & Error Drops";
    }

    var ov = window.XLT_OVERVIEW || {};
    var buckets = [];
    if (activeMoverScope === "all" || activeMoverScope === "transactions") {
      (ov.transactions || []).forEach(function (it) { buckets.push({ type: "TX", href: "transactions.html", item: it }); });
    }
    if (activeMoverScope === "all" || activeMoverScope === "actions") {
      (ov.actions || []).forEach(function (it) { buckets.push({ type: "ACT", href: "actions.html", item: it }); });
    }
    if (activeMoverScope === "all" || activeMoverScope === "requests") {
      (ov.requests || []).forEach(function (it) { buckets.push({ type: "REQ", href: "requests.html", item: it }); });
    }

    var regressions = [];
    var improvements = [];
    var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
    var dbPct = th.runtimeRelativePercentage;
    var minAbsMs = th.runtimeMinAbsMs;
    var forceAbsMs = th.runtimeForceAbsMs;
    var errMin = th.errorsMinAbs;
    var errPct = th.errorsRelativePercentage;

    buckets.forEach(function (b) {
      var valMeanA, valMeanB, valErrA, valErrB, sparkHtml = "";
      if (trendMode) {
        var meanSeries = runs.map(function (_, i) {
          var rm = b.item.runs && b.item.runs[i];
          return rm && rm.mean != null ? Number(rm.mean) : null;
        });
        var errSeries = runs.map(function (_, i) {
          var rm = b.item.runs && b.item.runs[i];
          return rm && rm.errors != null ? Number(rm.errors) : null;
        });
        var mStats = CMP.calcSeriesStats(meanSeries, { polarity: "lower", minAbs: minAbsMs, forceAbs: forceAbsMs });
        var eStats = CMP.calcSeriesStats(errSeries, { polarity: "error", deadband: errPct, minAbs: errMin, isError: true });
        if (!mStats.hasLatest && !eStats.hasLatest) return;
        valMeanA = mStats.median;
        valMeanB = mStats.latest;
        valErrA = eStats.median;
        valErrB = eStats.latest;
        sparkHtml = CMP.renderSparklineSvg(meanSeries, { stats: mStats, width: 64, height: 18, className: "cmp-mover-spark" });
      } else {
        var rA = b.item.runs && b.item.runs[st.baseIdx];
        var rB = b.item.runs && b.item.runs[st.targetIdx];
        if (!rA || !rB) return;
        valMeanA = rA.mean;
        valMeanB = rB.mean;
        valErrA = rA.errors;
        valErrB = rB.errors;
      }

      var dMean = CMP.calcDelta(valMeanA, valMeanB);
      var dErr = CMP.calcDelta(valErrA, valErrB);
      var isInfReg = dMean.status === "both" && dMean.isInf && dMean.abs > 0;
      var rel = dMean.status === "both" && Number.isFinite(dMean.rel) ? dMean.rel : 0;
      var absMs = dMean.status === "both" ? dMean.abs : 0;
      var absErr = dErr.status === "both" ? dErr.abs : 0;

      var effRelMag = isInfReg ? Math.max(100, absMs * 100) : (rel > 0 ? rel : -rel);
      var score = effRelMag + (Math.abs(absMs) > 25 ? Math.log10(Math.abs(absMs)) * 4 : 0);

      var forcedReg = forceAbsMs > 0 && absMs >= forceAbsMs;
      var forcedImp = forceAbsMs > 0 && absMs <= -forceAbsMs;
      var hasMeanReg = absMs >= minAbsMs && absMs > 0 && (forcedReg || isInfReg || rel >= dbPct);
      var hasMeanImp = absMs <= -minAbsMs && absMs < 0 && (forcedImp || rel <= -dbPct);
      var errSig = dErr.status === "both" && Math.abs(absErr) >= errMin && (dErr.isInf || errPct <= 0 || Math.abs(dErr.rel) >= errPct);
      var sigErrUp = errSig && absErr > 0;
      var sigErrDown = errSig && absErr < 0;

      if (sigErrDown && !hasMeanImp && (!hasMeanReg || Math.abs(absErr) * 5 >= score)) {
        improvements.push({
          type: b.type,
          href: b.href,
          name: b.item.name,
          key: b.item.key || b.item.name,
          sparkHtml: sparkHtml,
          valA: fmtInt(valErrA),
          valB: fmtInt(valErrB) + " err",
          pillText: CMP.formatAbsDelta(dErr, fmtInt, "err"),
          rank: score + Math.abs(absErr) * 5
        });
      } else if (hasMeanReg || sigErrUp) {
        var useErr = sigErrUp && (!hasMeanReg || (!isInfReg && !forcedReg && rel < dbPct));
        regressions.push({
          type: b.type,
          href: b.href,
          name: b.item.name,
          key: b.item.key || b.item.name,
          sparkHtml: sparkHtml,
          isErrorMover: useErr,
          valA: useErr ? fmtInt(valErrA) : fmtInt(valMeanA),
          valB: useErr ? (fmtInt(valErrB) + " err") : (fmtInt(valMeanB) + " ms"),
          pillText: useErr ? CMP.formatAbsDelta(dErr, fmtInt, "err") : CMP.formatPct(dMean),
          rank: score + (sigErrUp ? absErr * 5 : 0)
        });
      } else if (hasMeanImp || sigErrDown) {
        var useErrImp = sigErrDown && !forcedImp && rel > -dbPct;
        improvements.push({
          type: b.type,
          href: b.href,
          name: b.item.name,
          key: b.item.key || b.item.name,
          sparkHtml: sparkHtml,
          valA: useErrImp ? fmtInt(valErrA) : fmtInt(valMeanA),
          valB: useErrImp ? (fmtInt(valErrB) + " err") : (fmtInt(valMeanB) + " ms"),
          pillText: useErrImp ? CMP.formatAbsDelta(dErr, fmtInt, "err") : CMP.formatPct(dMean),
          rank: score + (sigErrDown ? Math.abs(absErr) * 5 : 0)
        });
      }
    });

    regressions.sort(function (a, b) { return b.rank - a.rank; });
    improvements.sort(function (a, b) { return b.rank - a.rank; });

    renderMoversList("cmp-regressions-list", "cmp-regressions-count", regressions.slice(0, 8), "delta-bad", st,
      trendMode
        ? "No notable regressions or error spikes vs series median in the latest run."
        : "No notable regressions or error increases detected between these runs.");
    renderMoversList("cmp-improvements-list", "cmp-improvements-count", improvements.slice(0, 8), "delta-good", st,
      trendMode
        ? "No notable speedups or error drops vs series median in the latest run."
        : "No notable runtime speedups or error reductions detected between these runs.");
  }

  function renderMoversList(listId, countId, list, pillCls, st, emptyMsg) {
    var ul = document.getElementById(listId);
    var cntEl = document.getElementById(countId);
    if (cntEl) cntEl.textContent = list.length + " shown";
    if (!ul) return;

    if (!list.length) {
      ul.innerHTML = '<li class="cmp-empty-panel" style="padding:18px 14px">' + esc(emptyMsg) + "</li>";
      return;
    }

    var trendMode = isTrendOverviewMode(st);
    ul.innerHTML = list.map(function (m) {
      var href = m.href + "?base=" + st.baseIdx + "&target=" + st.targetIdx +
        "&view=" + encodeURIComponent(st.viewMode) +
        "&sortBasis=" + encodeURIComponent(st.sortBasis) +
        (CMP.isTrendReport && CMP.isTrendReport() ? "&mode=" + encodeURIComponent(st.mode) : "") +
        "&item=" + encodeURIComponent(m.key);
      return (
        '<li class="cmp-mover-row">' +
          '<div class="cmp-mover-left">' +
            '<span class="cmp-mover-type">' + esc(m.type) + "</span>" +
            '<a class="cmp-mover-link" href="' + esc(href) + '" title="' + esc(m.name) + '">' + esc(m.name) + "</a>" +
          "</div>" +
          '<div class="cmp-mover-right-wrap">' +
            (trendMode && m.sparkHtml ? m.sparkHtml : "") +
            '<div class="cmp-mover-right cmp-cell">' +
              '<span class="cmp-cell-base">' + esc(m.valA) + "</span>" +
              '<span class="cmp-cell-arrow">»</span>' +
              '<span class="cmp-cell-target">' + esc(m.valB) + "</span>" +
              '<span class="cmp-delta-pill ' + pillCls + '">' + esc(m.pillText) + "</span>" +
            "</div>" +
          "</div>" +
        "</li>"
      );
    }).join("");
    if (CMP.syncListAlignment) CMP.syncListAlignment(ul);
  }

  function wireTablist(containerId, onSelect) {
    var box = document.getElementById(containerId);
    if (!box) return;
    if (CMP.wireAccessibleTablist) {
      CMP.wireAccessibleTablist(box, onSelect);
      return;
    }
    var btns = Array.prototype.slice.call(box.querySelectorAll('[role="tab"]'));
    var sync = function () {
      btns.forEach(function (b) {
        b.tabIndex = b.getAttribute("aria-selected") === "true" ? 0 : -1;
      });
    };
    var activate = function (btn, focusIt) {
      if (!btn) return;
      btns.forEach(function (b) { b.setAttribute("aria-selected", b === btn ? "true" : "false"); });
      sync();
      if (focusIt) btn.focus();
      onSelect(btn);
    };
    box.addEventListener("click", function (e) {
      var btn = e.target.closest('[role="tab"]');
      if (btn) activate(btn, false);
    });
    box.addEventListener("keydown", function (e) {
      if (e.key !== "ArrowRight" && e.key !== "ArrowLeft" && e.key !== "Home" && e.key !== "End") return;
      var cur = e.target.closest('[role="tab"]');
      var idx = btns.indexOf(cur);
      if (idx < 0 || btns.length < 2) return;
      var nextIdx = e.key === "Home" ? 0
        : (e.key === "End" ? btns.length - 1
          : (idx + (e.key === "ArrowRight" ? 1 : -1) + btns.length) % btns.length);
      e.preventDefault();
      activate(btns[nextIdx], true);
    });
    sync();
  }

  function renderTelemetryBadge(elId, prefix, valA, valB, fmtFn, unit, polarity, deadband, minAbs, forceAbs) {
    var el = document.getElementById(elId);
    if (!el) return;
    if (valA === null && valB === null) {
      el.innerHTML = "";
      return;
    }
    var u = unit ? " " + unit : "";
    var d = CMP.calcDelta(valA, valB);
    var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
    var defaultDb = polarity === "error" ? th.errorsRelativePercentage : th.runtimeRelativePercentage;
    var pCls = CMP.polarityClass(d, polarity, deadband !== undefined ? deadband : defaultDb,
      (minAbs || forceAbs) ? { minAbs: minAbs || 0, forceAbs: forceAbs || 0 } : undefined);
    var pill = d.status === "both"
      ? ' <span class="cmp-delta-pill ' + pCls + '">' + esc(polarity === "error" ? CMP.formatAbsDelta(d, fmtInt, "") : CMP.formatPct(d)) + "</span>"
      : "";
    el.innerHTML =
      '<span class="cmp-telemetry-badge-txt">' + esc(prefix) + ": <strong>" +
        esc(valA !== null ? fmtFn(valA) : "—") + " » " + esc(valB !== null ? fmtFn(valB) + u : "—") +
      "</strong></span>" + pill;
  }

  function renderDiffTelemetryGrid(baseRun, targetRun, st) {
    var sec = document.getElementById("sec-diff-telemetry");
    if (!sec) return;

    var panels = {
      users: document.getElementById("chart-ov-users"),
      rps: document.getElementById("chart-ov-rps"),
      runtime: document.getElementById("chart-ov-runtime"),
      errors: document.getElementById("chart-ov-errors")
    };

    var meta = window.XLT_META || {};
    var runs = CMP.getRuns();
    var ov = window.XLT_OVERVIEW || {};
    var tsArr = Array.isArray(ov.timeSeries) ? ov.timeSeries : [];
    var isDiff = meta.reportKind !== "trend" && runs.length <= 2;
    var tsA = tsArr[st.baseIdx] || null;
    var tsB = tsArr[st.targetIdx] || null;
    var hasData = Boolean(
      isDiff &&
      window.XltComparisonDynamicChart &&
      typeof window.XltComparisonDynamicChart.renderOverviewGrid === "function" &&
      ((tsA && Array.isArray(tsA.rows) && tsA.rows.length) ||
       (tsB && Array.isArray(tsB.rows) && tsB.rows.length))
    );

    if (!hasData) {
      sec.hidden = true;
      if (window.XltComparisonDynamicChart && typeof window.XltComparisonDynamicChart.disposeOverviewGrid === "function") {
        window.XltComparisonDynamicChart.disposeOverviewGrid(panels);
      }
      return;
    }

    sec.hidden = false;

    var bothHaveMaxUsers = baseRun && targetRun && baseRun.maxConcurrentUsers != null && targetRun.maxConcurrentUsers != null;
    var uLabel = bothHaveMaxUsers ? "Max" : "Configured";
    var uA = bothHaveMaxUsers ? baseRun.maxConcurrentUsers : (baseRun ? baseRun.configuredUsers : null);
    var uB = bothHaveMaxUsers ? targetRun.maxConcurrentUsers : (targetRun ? targetRun.configuredUsers : null);
    var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
    renderTelemetryBadge("badge-ov-users", uLabel, uA != null ? uA : null, uB != null ? uB : null, fmtInt, "Users", "neutral", th.runtimeRelativePercentage);
    renderTelemetryBadge("badge-ov-rps", "Avg", tierVal(baseRun, "requests", "rate"), tierVal(targetRun, "requests", "rate"), function (n) { return fmtDec(n, 1); }, "req/s", "higher", th.runtimeRelativePercentage);
    renderTelemetryBadge("badge-ov-runtime", "Mean", tierVal(baseRun, "requests", "mean"), tierVal(targetRun, "requests", "mean"), fmtInt, "ms", "lower", th.runtimeRelativePercentage, th.runtimeMinAbsMs, th.runtimeForceAbsMs);
    renderTelemetryBadge("badge-ov-errors", "Total", tierVal(baseRun, "transactions", "errors"), tierVal(targetRun, "transactions", "errors"), fmtInt, "err", "error", th.errorsRelativePercentage, th.errorsMinAbs);

    window.XltComparisonDynamicChart.renderOverviewGrid({
      baseIdx: st.baseIdx,
      targetIdx: st.targetIdx,
      baseRun: baseRun,
      targetRun: targetRun,
      tsA: tsA,
      tsB: tsB,
      panels: panels,
      toolbarEl: document.getElementById("cmp-ov-grid-bar"),
      statusEl: document.getElementById("cmp-ov-grid-status")
    });
  }

  function renderAll() {
    var st = CMP.getState();
    var baseRun = CMP.getBaseRun();
    var targetRun = CMP.getTargetRun();
    renderSideBySideRuns(baseRun, targetRun, st);
    renderTimelineAndTrajectory(st);
    renderKpiCards(baseRun, targetRun, st);
    renderDiffTelemetryGrid(baseRun, targetRun, st);
    renderProfileChart(baseRun, targetRun, st);
    renderTopScenarioChart(baseRun, targetRun, st);
    renderMovers(st);
  }

  document.addEventListener("DOMContentLoaded", function () {
    wireTablist("cmp-trend-tier-tabs", function (btn) {
      activeTrendTier = btn.getAttribute("data-tier") || "transactions";
      renderTrendTrajectoryChart();
    });
    wireTablist("cmp-profile-tier-tabs", function (btn) {
      activeProfileTier = btn.getAttribute("data-tier") || "transactions";
      renderProfileChart(CMP.getBaseRun(), CMP.getTargetRun(), CMP.getState());
    });
    wireTablist("cmp-movers-scope-tabs", function (btn) {
      activeMoverScope = btn.getAttribute("data-scope") || "all";
      renderMovers(CMP.getState());
    });

    renderAll();

    window.addEventListener("xlt-cmp-change", renderAll);
    window.addEventListener("xlt-theme-changed", function () {
      renderTrendTrajectoryChart();
      renderProfileChart(CMP.getBaseRun(), CMP.getTargetRun(), CMP.getState());
      renderTopScenarioChart(CMP.getBaseRun(), CMP.getTargetRun(), CMP.getState());
    });
  });
})();
