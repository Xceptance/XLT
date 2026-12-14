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
 * XLT Modern Comparison & Trend Report — Generic Timer Comparison Workbench & Directory
 * (`window.XltComparisonWorkbench`)
 */
(function () {
  "use strict";

  var UI = window.XLT_UI || {};
  var CMP = window.XLT_CMP || {};
  var esc = UI.esc;
  var fmtInt = UI.fmtInt;
  var fmtDec = UI.fmtDec;
  var fmtBytes = UI.fmtBytes;

  var ICON_PIN =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">' +
    '<path d="M12 17v5"/>' +
    '<path d="M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1z"/>' +
    "</svg>";

  var ICON_PIN_OFF =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">' +
    '<line x1="2" y1="2" x2="22" y2="22"/>' +
    '<path d="M12 17v5"/>' +
    '<path d="M9 9v1.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h11"/>' +
    '<path d="M15 9.34V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H7.89"/>' +
    "</svg>";

  function init(config) {
    config = config || {};
    var items = Array.isArray(config.items) ? config.items : [];
    var meta = window.XLT_META || {};
    var caps = meta.capabilities || {};
    var pcts = UI.getConfiguredPercentiles(items);
    if (!pcts.length && !(meta.testReportConfig && Array.isArray(meta.testReportConfig.runtimePercentiles))) {
      var seenPct = [];
      items.forEach(function (it) {
        (it.runs || []).forEach(function (r) {
          if (r && r.percentiles && typeof r.percentiles === "object") {
            Object.keys(r.percentiles).forEach(function (k) {
              var s = String(k).replace(/^p/i, "");
              if (s && seenPct.indexOf(s) === -1) seenPct.push(s);
            });
          }
        });
      });
      pcts = seenPct;
    }
    var repPctKey = UI.pickRepresentativePercentile(pcts);
    var polarity = config.neutralPolarity ? "neutral" : "lower";

    var wbScope = document.getElementById("wb-scope");
    var emptySec = document.getElementById("empty-section");
    if (!items.length) {
      if (wbScope) wbScope.hidden = true;
      if (emptySec) emptySec.hidden = false;
      return;
    }
    if (wbScope) wbScope.hidden = false;
    if (emptySec) emptySec.hidden = true;

    var hasLabels = items.some(function (it) { return Array.isArray(it.labels) && it.labels.length > 0; });
    var hasMethods = Boolean(config.showMethod) && items.some(function (it) { return Boolean(it.method); });
    var hasApdex = Boolean(config.showApdex) && items.some(function (it) {
      return (it.runs || []).some(function (r) { return r && r.apdex != null; });
    });
    var hasP50 = pcts.some(function (p) { return Number(p) === 50; });
    var hasMedian = !hasP50 && items.some(function (it) {
      return (it.runs || []).some(function (r) { return r && r.median != null; });
    });
    var hasEvents = Boolean(config.showEvents) && caps.hasCounts !== false;
    var showErrors = config.showErrors !== false;
    var showCounts = caps.hasCounts !== false;

    var aggItem = null;
    var bodyItems = [];
    items.forEach(function (it) {
      if (it.isAggregate && !aggItem) aggItem = it;
      else bodyItems.push(it);
    });

    // URL query param item selection
    var urlParams = new URLSearchParams(window.location ? window.location.search : "");
    var requestedKey = urlParams.get("item") || "";

    var runs = CMP.getRuns();
    var isTrendReport = Boolean(CMP.isTrendReport ? CMP.isTrendReport() : (meta.reportKind === "trend" || runs.length > 2));
    var isDiffReport = !isTrendReport && runs.length <= 2;
    var hasDynamicTimeline = isDiffReport && typeof window.XltComparisonDynamicChart !== "undefined" && items.some(function (it) {
      return Boolean(it && it.seriesKey && Array.isArray(it.runs) && it.runs.some(function (r) {
        return Boolean(r && r.seriesShard);
      }));
    });
    var defaultTab = runs.length >= 3 ? "trajectory" : (hasDynamicTimeline ? "timeline" : "profile");

    function isTrendMode() {
      return isTrendReport && CMP.getState().mode === "trend";
    }

    var uiState = {
      selectedKey: requestedKey || (items[0] ? (items[0].key || items[0].name) : ""),
      activeTab: defaultTab,
      activeTableMode: isTrendMode() ? "trend" : "compare",
      trendMetric: "mean",
      sortCol: "name",
      sortDir: "asc",
      filterQuery: "",
      statusFilter: "all",
      labelFilter: "ALL",
      activeList: bodyItems.slice(),
      collapsed: false,
      pinned: false
    };

    var colOpts = {
      hasLabels: hasLabels,
      hasMethods: hasMethods,
      showCounts: showCounts,
      showErrors: showErrors,
      hasEvents: hasEvents,
      hasApdex: hasApdex,
      hasMedian: hasMedian,
      pcts: pcts,
      polarity: polarity
    };
    var colDefs = buildActiveColumnDefs();

    var rowMap = new Map();       // key -> HTMLTableRowElement
    var openDrawers = new Map();  // key -> HTMLTableRowElement (.drawer-row)
    var trendStatsCache = new WeakMap();
    var echartInst = null;
    var echartRo = null;
    var theadBound = false;
    var tbodyBound = false;
    var toolbarBound = false;

    var dirTable = document.getElementById("dir-table");
    var tbody = dirTable ? dirTable.querySelector("tbody") : null;
    var thead = dirTable ? dirTable.querySelector("thead") : null;
    var tfoot = dirTable ? dirTable.querySelector("tfoot") : null;

    syncDirectoryCardHeading();
    if (dirTable) dirTable.classList.toggle("is-trend-mode", isTrendMode());
    buildTableHeader();
    buildToolbar();
    buildLabelChips();
    buildAllRowElements();
    renderWorkbenchTabs();
    bindWorkbenchEvents();
    applyFilterAndSort(true);

    // Select initial item (or requested key)
    if (uiState.selectedKey) {
      var found = items.find(function (x) { return (x.key || x.name) === uiState.selectedKey; });
      if (!found && items.length) uiState.selectedKey = items[0].key || items[0].name;
    }
    selectItem(uiState.selectedKey, false);

    window.addEventListener("xlt-cmp-change", function () {
      var nextMode = isTrendMode() ? "trend" : "compare";
      if (nextMode !== uiState.activeTableMode) {
        uiState.activeTableMode = nextMode;
        uiState.statusFilter = "all";
        rebuildTableForSchema();
        updateWorkbench();
        return;
      }
      syncToolbarPressedState();
      refreshAllRowCells();
      applyFilterAndSort(true);
      updateWorkbench();
      refreshOpenDrawers();
    });
    window.addEventListener("xlt-theme-changed", function () {
      if (uiState.activeTab !== "timeline") {
        renderWorkbenchChart();
      }
    });

    function syncDirectoryCardHeading() {
      var sec = document.getElementById("directory-section");
      if (!sec) return;
      var titleSpan = sec.querySelector(".card-header .card-title > span:first-child");
      if (!titleSpan) return;
      if (!titleSpan.hasAttribute("data-compare-title")) {
        titleSpan.setAttribute("data-compare-title", titleSpan.textContent || "");
      }
      var orig = titleSpan.getAttribute("data-compare-title") || "";
      if (isTrendMode()) {
        titleSpan.textContent = orig.replace(/\bComparison\b/i, "Trend");
      } else {
        titleSpan.textContent = orig;
      }
    }

    function getTrendMetricSpec(metricKey) {
      var key = metricKey || uiState.trendMetric || "mean";
      var msUnit = config.valueUnit !== undefined ? config.valueUnit : "ms";
      var msFmt = config.valueFmt || fmtInt;
      var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
      var isMsMetric = msUnit === "ms";
      var minAbsMs = isMsMetric ? th.runtimeMinAbsMs : 0;
      var forceAbsMs = isMsMetric ? th.runtimeForceAbsMs : 0;

      if (key === "tail" && repPctKey) {
        return {
          key: "tail",
          colId: "pct:" + repPctKey,
          label: "P" + repPctKey,
          group: "P" + repPctKey + (msUnit ? " [" + msUnit + "]" : ""),
          unit: msUnit,
          fmt: msFmt,
          polarity: polarity,
          deadband: th.runtimeRelativePercentage,
          minAbs: minAbsMs,
          forceAbs: forceAbsMs
        };
      }
      if (key === "rate") {
        return {
          key: "rate",
          colId: "rate",
          label: "1/s",
          group: "Throughput [1/s]",
          unit: "",
          fmt: function (n) { return fmtDec(n, 2); },
          polarity: "higher",
          deadband: th.runtimeRelativePercentage,
          minAbs: 0,
          forceAbs: 0
        };
      }
      return {
        key: "mean",
        colId: "mean",
        label: "Mean",
        group: msUnit ? "Mean [" + msUnit + "]" : "Mean",
        unit: msUnit,
        fmt: msFmt,
        polarity: polarity,
        deadband: th.runtimeRelativePercentage,
        minAbs: minAbsMs,
        forceAbs: forceAbsMs
      };
    }

    function getItemTrendBundle(item) {
      var metricKey = uiState.trendMetric || "mean";
      var cached = trendStatsCache.get(item);
      if (cached && cached.metricKey === metricKey) return cached;

      var spec = getTrendMetricSpec(metricKey);
      var primaryVals = runs.map(function (_, i) { return readItemMetric(item, i, spec.colId); });
      var primary = CMP.calcSeriesStats(primaryVals, {
        polarity: spec.polarity,
        deadband: spec.deadband,
        minAbs: spec.minAbs,
        forceAbs: spec.forceAbs
      });

      var meanSpec = getTrendMetricSpec("mean");
      var meanStats = metricKey === "mean" ? primary : CMP.calcSeriesStats(
        runs.map(function (_, i) { return readItemMetric(item, i, "mean"); }),
        { polarity: meanSpec.polarity, deadband: meanSpec.deadband, minAbs: meanSpec.minAbs, forceAbs: meanSpec.forceAbs }
      );

      var tailStats = null;
      if (repPctKey) {
        var tailSpec = getTrendMetricSpec("tail");
        tailStats = metricKey === "tail" ? primary : CMP.calcSeriesStats(
          runs.map(function (_, i) { return readItemMetric(item, i, "pct:" + repPctKey); }),
          { polarity: tailSpec.polarity, deadband: tailSpec.deadband, minAbs: tailSpec.minAbs, forceAbs: tailSpec.forceAbs }
        );
      }

      var rateSpec = getTrendMetricSpec("rate");
      var rateStats = metricKey === "rate" ? primary : CMP.calcSeriesStats(
        runs.map(function (_, i) { return readItemMetric(item, i, "rate"); }),
        { polarity: rateSpec.polarity, deadband: rateSpec.deadband, minAbs: 0, forceAbs: 0 }
      );

      var errTotal = 0;
      var errRuns = 0;
      var errLatest = null;
      var errHasAny = false;
      if (showErrors) {
        for (var i = 0; i < runs.length; i++) {
          var ev = readItemMetric(item, i, "errors");
          if (ev !== null && Number.isFinite(Number(ev))) {
            var n = Number(ev);
            errHasAny = true;
            errTotal += n;
            if (n > 0) errRuns++;
            if (i === runs.length - 1) errLatest = n;
          }
        }
      }

      var presentRuns = 0;
      for (var r = 0; r < runs.length; r++) {
        if (item.runs && item.runs[r]) presentRuns++;
      }

      var bundle = {
        metricKey: metricKey,
        spec: spec,
        primaryVals: primaryVals,
        primary: primary,
        mean: meanStats,
        tail: tailStats,
        rate: rateStats,
        errTotal: errHasAny ? errTotal : null,
        errRuns: errRuns,
        errLatest: errLatest,
        presentRuns: presentRuns,
        totalRuns: runs.length
      };
      trendStatsCache.set(item, bundle);
      return bundle;
    }

    function buildActiveColumnDefs() {
      return isTrendMode() ? buildTrendColumnDefs(colOpts) : buildColumnDefs(colOpts);
    }

    function buildTrendColumnDefs(o) {
      var spec = getTrendMetricSpec();
      var cols = [
        { id: "idx", label: "#", cls: "col-idx", sortable: false },
        { id: "name", label: config.nameLabel || "Name", cls: "col-text", sortable: true, group: "Identity" }
      ];
      if (o.hasMethods) cols.push({ id: "method", label: "Method", cls: "col-cat", sortable: true, group: "Identity" });
      if (o.hasLabels) cols.push({ id: "labels", label: "Labels", cls: "col-labels", sortable: true, group: "Identity" });

      cols.push({ id: "t_spark", label: spec.label + " Trend", cls: "col-spark", sortable: true, group: "Trend (" + runs.length + " Runs)" });
      cols.push({ id: "t_latest", label: "Latest", cls: "col-num cg-alt", sortable: true, group: spec.group });
      cols.push({ id: "t_median", label: "Median", cls: "col-num cg-alt", sortable: true, group: spec.group });
      cols.push({ id: "t_range", label: "Min – Max", cls: "col-num cg-alt", sortable: true, group: spec.group });
      cols.push({ id: "t_vs_med", label: "vs Median", cls: "col-num cg-alt", sortable: true, group: spec.group });

      if (spec.key !== "tail" && repPctKey) {
        cols.push({ id: "t_tail", label: "P" + repPctKey, cls: "col-num", sortable: true, group: "Latest Context" });
      }
      if (spec.key !== "mean") {
        cols.push({ id: "t_mean_ctx", label: "Mean", cls: "col-num", sortable: true, group: "Latest Context" });
      }
      if (spec.key !== "rate") {
        cols.push({ id: "t_rate_ctx", label: "1/s", cls: "col-num", sortable: true, group: "Latest Context" });
      }
      if (o.showErrors) {
        cols.push({ id: "t_errors", label: "Errors", cls: "col-num cg-alt", sortable: true, group: "Reliability" });
      }
      cols.push({ id: "t_runs", label: "Runs", cls: "col-num cg-alt", sortable: true, group: "Reliability" });
      return cols;
    }

    function rebuildTableForSchema() {
      trendStatsCache = new WeakMap();
      colDefs = buildActiveColumnDefs();
      if (!colDefs.some(function (c) { return c.id === uiState.sortCol && c.sortable; })) {
        uiState.sortCol = "name";
        uiState.sortDir = "asc";
      }
      syncDirectoryCardHeading();
      if (dirTable) dirTable.classList.toggle("is-trend-mode", isTrendMode());
      buildTableHeader();
      buildToolbar();
      var openKeys = Array.from(openDrawers.keys());
      openDrawers.clear();
      rowMap.clear();
      if (tbody) tbody.innerHTML = "";
      buildAllRowElements();
      applyFilterAndSort(true);
      openKeys.forEach(function (k) {
        if (rowMap.has(k)) toggleRowDrawer(k);
      });
    }

    // =====================================================================
    // Column Definitions
    // =====================================================================

    function buildColumnDefs(o) {
      var cols = [
        { id: "idx", label: "#", cls: "col-idx", sortable: false },
        { id: "name", label: config.nameLabel || "Name", cls: "col-text", sortable: true, group: "Identity" }
      ];
      if (o.hasMethods) cols.push({ id: "method", label: "Method", cls: "col-cat", sortable: true, group: "Identity" });
      if (o.hasLabels) cols.push({ id: "labels", label: "Labels", cls: "col-labels", sortable: true, group: "Identity" });

      var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
      var dbPct = th.runtimeRelativePercentage;
      var isMsMetric = config.valueUnit === undefined || config.valueUnit === "ms";
      var minAbsMs = isMsMetric ? th.runtimeMinAbsMs : 0;
      var forceAbsMs = isMsMetric ? th.runtimeForceAbsMs : 0;

      if (o.showCounts) cols.push({ id: "count", label: "Count", cls: "col-num cg-alt", sortable: true, group: "Counts", fmt: fmtInt, unit: "", polarity: "higher", deadband: dbPct });
      cols.push({ id: "rate", label: "1/s", cls: "col-num" + (o.showCounts ? " cg-alt" : " cg-alt"), sortable: true, group: "Counts", fmt: function (n) { return fmtDec(n, 2); }, unit: "", polarity: "higher", deadband: dbPct });
      cols.push({ id: "cph", label: "1/h", cls: "col-num cg-alt", sortable: true, group: "Counts", fmt: fmtInt, unit: "", polarity: "higher", deadband: dbPct });

      if (o.showErrors) {
        cols.push({ id: "errors", label: "Errors", cls: "col-num", sortable: true, group: "Reliability", fmt: fmtInt, unit: "", polarity: "error", deadband: th.errorsRelativePercentage, minAbs: th.errorsMinAbs, isError: true, absPill: true });
      }
      if (o.hasEvents) {
        cols.push({ id: "events", label: "Events", cls: "col-num", sortable: true, group: "Reliability", fmt: fmtInt, unit: "", polarity: "warn", deadband: 0, isEvent: true, absPill: true });
      }
      if (o.hasApdex) {
        cols.push({ id: "apdex", label: "Apdex", cls: "col-num", sortable: true, group: "Reliability", fmt: function (n) { return fmtDec(n, 2); }, unit: "", polarity: "higher", deadband: dbPct });
      }

      var msUnit = config.valueUnit !== undefined ? config.valueUnit : "ms";
      var msFmt = config.valueFmt || fmtInt;
      cols.push({ id: "mean", label: "Mean", cls: "col-num cg-alt", sortable: true, group: msUnit ? "Runtime [" + msUnit + "]" : "Values", fmt: msFmt, unit: "", polarity: o.polarity, deadband: dbPct, minAbs: minAbsMs, forceAbs: forceAbsMs });
      cols.push({ id: "min", label: "Min", cls: "col-num cg-alt col-extra", sortable: true, group: msUnit ? "Runtime [" + msUnit + "]" : "Values", fmt: msFmt, unit: "", polarity: o.polarity, deadband: dbPct, minAbs: minAbsMs, forceAbs: forceAbsMs });
      cols.push({ id: "max", label: "Max", cls: "col-num cg-alt col-extra", sortable: true, group: msUnit ? "Runtime [" + msUnit + "]" : "Values", fmt: msFmt, unit: "", polarity: o.polarity, deadband: dbPct, minAbs: minAbsMs, forceAbs: forceAbsMs });
      if (o.hasMedian) {
        cols.push({ id: "median", label: "Median", cls: "col-num cg-alt col-extra", sortable: true, group: msUnit ? "Runtime [" + msUnit + "]" : "Values", fmt: msFmt, unit: "", polarity: o.polarity, deadband: dbPct, minAbs: minAbsMs, forceAbs: forceAbsMs });
      }

      o.pcts.forEach(function (p) {
        cols.push({
          id: "pct:" + p,
          pctKey: p,
          label: "P" + p,
          cls: "col-num",
          sortable: true,
          group: "Percentiles [" + (msUnit || "val") + "]",
          fmt: msFmt,
          unit: "",
          polarity: o.polarity,
          deadband: dbPct,
          minAbs: minAbsMs,
          forceAbs: forceAbsMs
        });
      });

      return cols;
    }

    function buildTableHeader() {
      if (!thead) return;
      // Group spans
      var groups = [];
      colDefs.forEach(function (col) {
        if (col.id === "idx") return;
        var gName = col.group || "";
        var last = groups[groups.length - 1];
        if (last && last.name === gName) last.span++;
        else groups.push({ name: gName, span: 1, cls: (col.cls || "").indexOf("cg-alt") !== -1 ? "cg-alt" : "" });
      });

      var gRow = '<tr class="group-header-row"><th></th>';
      groups.forEach(function (g) {
        gRow += '<th colspan="' + g.span + '"' + (g.cls ? ' class="' + g.cls + '"' : "") + ">" + esc(g.name) + "</th>";
      });
      gRow += "</tr>";

      var cRow = "<tr>";
      colDefs.forEach(function (col) {
        var sortAttr = (col.sortable && uiState.sortCol === col.id)
          ? ' aria-sort="' + (uiState.sortDir === "asc" ? "ascending" : "descending") + '"'
          : "";
        if (!col.sortable) {
          cRow += '<th scope="col" class="' + col.cls + '">' + esc(col.label) + "</th>";
        } else {
          cRow +=
            '<th scope="col" class="' + col.cls + '" data-sort-col="' + esc(col.id) + '"' + sortAttr + ">" +
              '<button type="button" class="th-sort-btn">' +
                "<span>" + esc(col.label) + "</span>" +
                '<span class="sort-icon" aria-hidden="true"></span>' +
              "</button>" +
            "</th>";
        }
      });
      cRow += "</tr>";
      thead.innerHTML = gRow + cRow;

      if (!theadBound) {
        theadBound = true;
        thead.addEventListener("click", function (e) {
          var btn = e.target.closest("th[data-sort-col] button.th-sort-btn");
          if (!btn) return;
          var th = btn.closest("th");
          var colId = th.getAttribute("data-sort-col");
          if (!colId) return;

          if (uiState.sortCol === colId) {
            uiState.sortDir = uiState.sortDir === "asc" ? "desc" : "asc";
          } else {
            uiState.sortCol = colId;
            uiState.sortDir = (colId === "name" || colId === "method" || colId === "labels") ? "asc" : "desc";
          }
          Array.prototype.forEach.call(thead.querySelectorAll("th[aria-sort]"), function (h) {
            h.removeAttribute("aria-sort");
          });
          th.setAttribute("aria-sort", uiState.sortDir === "asc" ? "ascending" : "descending");

          applyFilterAndSort(false, true);
          var statusEl = document.getElementById("table-sort-status");
          if (statusEl) {
            var sortedCount = uiState.activeList.filter(function (x) { return !x.isAggregate; }).length;
            statusEl.textContent = "Sorted by " + (th.textContent || "").trim() + ", " +
              (uiState.sortDir === "asc" ? "ascending" : "descending") + ", " + fmtInt(sortedCount) + " items";
          }
        });
      }
    }

    // =====================================================================
    // Toolbar Controls (Mode, Metric / View Mode, Sort Basis, Status Filter)
    // =====================================================================

    function syncToolbarPressedState() {
      var bar = document.getElementById("cmp-table-controls");
      if (!bar) return;
      var st = CMP.getState();
      Array.prototype.forEach.call(bar.querySelectorAll("[data-trend-metric]"), function (b) {
        b.setAttribute("aria-pressed", b.getAttribute("data-trend-metric") === uiState.trendMetric ? "true" : "false");
      });
      Array.prototype.forEach.call(bar.querySelectorAll("[data-cmp-view]"), function (b) {
        b.setAttribute("aria-pressed", b.getAttribute("data-cmp-view") === st.viewMode ? "true" : "false");
      });
      Array.prototype.forEach.call(bar.querySelectorAll("[data-sort-basis]"), function (b) {
        b.setAttribute("aria-pressed", b.getAttribute("data-sort-basis") === st.sortBasis ? "true" : "false");
      });
      Array.prototype.forEach.call(bar.querySelectorAll("[data-status-filter]"), function (b) {
        b.setAttribute("aria-pressed", b.getAttribute("data-status-filter") === uiState.statusFilter ? "true" : "false");
      });
    }

    function buildToolbar() {
      var bar = document.getElementById("cmp-table-controls");
      if (!bar) return;
      var st = CMP.getState();
      var trendActive = isTrendMode();

      if (trendActive) {
        bar.innerHTML =
          '<div role="group" class="cmp-toggle-group" aria-label="Trend sparkline metric">' +
            '<button type="button" class="cmp-toggle-btn" data-trend-metric="mean" aria-pressed="' + (uiState.trendMetric === "mean") + '">Mean</button>' +
            (repPctKey
              ? '<button type="button" class="cmp-toggle-btn" data-trend-metric="tail" aria-pressed="' + (uiState.trendMetric === "tail") + '">P' + esc(repPctKey) + "</button>"
              : "") +
            '<button type="button" class="cmp-toggle-btn" data-trend-metric="rate" aria-pressed="' + (uiState.trendMetric === "rate") + '">1/s</button>' +
          "</div>" +
          '<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>' +
          '<div role="group" class="cmp-toggle-group" aria-label="Trend status filter">' +
            '<button type="button" class="cmp-toggle-btn" data-status-filter="all" aria-pressed="' + (uiState.statusFilter === "all") + '">All</button>' +
            (config.neutralPolarity
              ? ""
              : '<button type="button" class="cmp-toggle-btn" data-status-filter="degrading" aria-pressed="' + (uiState.statusFilter === "degrading") + '" title="Latest run regressed vs median">Degrading</button>' +
                '<button type="button" class="cmp-toggle-btn" data-status-filter="improving" aria-pressed="' + (uiState.statusFilter === "improving") + '" title="Latest run improved vs median">Improving</button>') +
            '<button type="button" class="cmp-toggle-btn" data-status-filter="partial" aria-pressed="' + (uiState.statusFilter === "partial") + '" title="Missing from one or more runs in the series">Partial</button>' +
          "</div>";
      } else {
        bar.innerHTML =
          '<div role="group" class="cmp-toggle-group" aria-label="Cell display mode">' +
            '<button type="button" class="cmp-toggle-btn" data-cmp-view="inline" aria-pressed="' + (st.viewMode === "inline") + '">A » B (Δ%)</button>' +
            '<button type="button" class="cmp-toggle-btn" data-cmp-view="values" aria-pressed="' + (st.viewMode === "values") + '" title="Show Baseline » Target values only with color-coded direction">A » B</button>' +
            '<button type="button" class="cmp-toggle-btn" data-cmp-view="pct" aria-pressed="' + (st.viewMode === "pct") + '">Δ% Only</button>' +
          "</div>" +
          '<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>' +
          '<div role="group" class="cmp-toggle-group" aria-label="Numeric sort basis">' +
            '<button type="button" class="cmp-toggle-btn" data-sort-basis="rel" aria-pressed="' + (st.sortBasis === "rel") + '">Sort: Δ%</button>' +
            '<button type="button" class="cmp-toggle-btn" data-sort-basis="abs" aria-pressed="' + (st.sortBasis === "abs") + '">Δ Abs</button>' +
            '<button type="button" class="cmp-toggle-btn" data-sort-basis="target" aria-pressed="' + (st.sortBasis === "target") + '">Target (B)</button>' +
          "</div>" +
          '<span class="cmp-toolbar-sep" role="separator" aria-orientation="vertical"></span>' +
          '<div role="group" class="cmp-toggle-group" aria-label="Status filter">' +
            '<button type="button" class="cmp-toggle-btn" data-status-filter="all" aria-pressed="' + (uiState.statusFilter === "all") + '">All</button>' +
            (config.neutralPolarity
              ? ""
              : '<button type="button" class="cmp-toggle-btn" data-status-filter="regressed" aria-pressed="' + (uiState.statusFilter === "regressed") + '">Regressed</button>' +
                '<button type="button" class="cmp-toggle-btn" data-status-filter="improved" aria-pressed="' + (uiState.statusFilter === "improved") + '">Improved</button>') +
            '<button type="button" class="cmp-toggle-btn" data-status-filter="changed" aria-pressed="' + (uiState.statusFilter === "changed") + '" title="Items present in only Baseline (A) or only Target (B)">Unmatched</button>' +
          "</div>";
      }

      if (!toolbarBound) {
        toolbarBound = true;
        bar.addEventListener("click", function (e) {
          var metricBtn = e.target.closest("[data-trend-metric]");
          if (metricBtn) {
            var nextMetric = metricBtn.getAttribute("data-trend-metric") || "mean";
            if (nextMetric !== uiState.trendMetric) {
              uiState.trendMetric = nextMetric;
              rebuildTableForSchema();
            }
            return;
          }
          var viewBtn = e.target.closest("[data-cmp-view]");
          if (viewBtn) {
            var mode = viewBtn.getAttribute("data-cmp-view");
            Array.prototype.forEach.call(bar.querySelectorAll("[data-cmp-view]"), function (b) {
              b.setAttribute("aria-pressed", b === viewBtn ? "true" : "false");
            });
            CMP.setState({ viewMode: mode });
            return;
          }
          var basisBtn = e.target.closest("[data-sort-basis]");
          if (basisBtn) {
            var basis = basisBtn.getAttribute("data-sort-basis");
            Array.prototype.forEach.call(bar.querySelectorAll("[data-sort-basis]"), function (b) {
              b.setAttribute("aria-pressed", b === basisBtn ? "true" : "false");
            });
            CMP.setState({ sortBasis: basis });
            return;
          }
          var statusBtn = e.target.closest("[data-status-filter]");
          if (statusBtn) {
            uiState.statusFilter = statusBtn.getAttribute("data-status-filter") || "all";
            Array.prototype.forEach.call(bar.querySelectorAll("[data-status-filter]"), function (b) {
              b.setAttribute("aria-pressed", b === statusBtn ? "true" : "false");
            });
            applyFilterAndSort(true);
          }
        });

        var filterInput = document.getElementById("dir-filter-input");
        if (filterInput) {
          filterInput.addEventListener("input", function () {
            uiState.filterQuery = filterInput.value || "";
            applyFilterAndSort(true);
          });
        }
      }

      if (CMP.installToolbarFocusgroupFallback) CMP.installToolbarFocusgroupFallback(bar);
      if (CMP.mountComparisonTableHelpTip) {
        CMP.mountComparisonTableHelpTip(bar, {
          id: "tip-cmp-dir-options",
          tableMode: trendActive ? "trend" : "compare",
          neutralPolarity: Boolean(config.neutralPolarity),
          sortMode: "full",
          statusMode: config.neutralPolarity ? "changed" : "perf",
          filterHint: "workbench"
        });
      }
    }

    function buildLabelChips() {
      var box = document.getElementById("dir-category-chips");
      if (!box) return;
      if (!hasLabels) {
        box.hidden = true;
        box.innerHTML = "";
        return;
      }
      var counts = {};
      bodyItems.forEach(function (it) {
        (it.labels || []).forEach(function (lbl) {
          counts[lbl] = (counts[lbl] || 0) + 1;
        });
      });
      var names = Object.keys(counts).sort(function (a, b) { return UI.collator.compare(a, b); });
      if (!names.length) {
        box.hidden = true;
        return;
      }
      box.hidden = false;
      var html = '<button type="button" class="btn-chip active" data-lbl="ALL">All (' + bodyItems.length + ")</button>";
      names.forEach(function (lbl) {
        html += '<button type="button" class="btn-chip" data-lbl="' + esc(lbl) + '">' + esc(lbl) + " (" + counts[lbl] + ")</button>";
      });
      box.innerHTML = html;

      box.addEventListener("click", function (e) {
        var btn = e.target.closest("[data-lbl]");
        if (!btn) return;
        uiState.labelFilter = btn.getAttribute("data-lbl") || "ALL";
        Array.prototype.forEach.call(box.querySelectorAll("[data-lbl]"), function (b) {
          if (b === btn) b.classList.add("active");
          else b.classList.remove("active");
        });
        applyFilterAndSort(true);
      });
    }

    // =====================================================================
    // Row Creation, Cell Rendering & Identity-Preserving Sort
    // =====================================================================

    function readItemMetric(item, runIdx, colId) {
      var run = item && item.runs && item.runs[runIdx];
      if (!run) return null;
      if (colId.indexOf("pct:") === 0) {
        return UI.getPercentile(run, colId.slice(4));
      }
      var v = run[colId];
      return v === undefined ? null : v;
    }

    function computeRowStatus(item, baseIdx, targetIdx) {
      var rA = item.runs && item.runs[baseIdx];
      var rB = item.runs && item.runs[targetIdx];
      if (!rA && rB) return "added";
      if (rA && !rB) return "removed";
      if (!rA && !rB) return "empty";

      var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
      var dMean = CMP.calcDelta(rA.mean, rB.mean);
      var dErr = CMP.calcDelta(rA.errors, rB.errors);
      var errMin = th.errorsMinAbs;
      var errPct = th.errorsRelativePercentage;
      var errSig = dErr.status === "both" && Math.abs(dErr.abs) >= errMin && (dErr.isInf || errPct <= 0 || Math.abs(dErr.rel) >= errPct);
      var errUp = errSig && dErr.abs > 0;
      var errDown = errSig && dErr.abs < 0;

      if (polarity === "neutral") return "flat";
      var dbPct = th.runtimeRelativePercentage;
      var isMsMetric = config.valueUnit === undefined || config.valueUnit === "ms";
      var minAbsMs = isMsMetric ? th.runtimeMinAbsMs : 0;
      var forceAbsMs = isMsMetric ? th.runtimeForceAbsMs : 0;
      var absDelta = dMean.status === "both" ? Math.abs(dMean.abs) : 0;
      var absOk = dMean.status === "both" && absDelta >= minAbsMs;
      var forced = absOk && forceAbsMs > 0 && absDelta >= forceAbsMs;
      var meanUp = absOk && dMean.abs > 0 && (forced || dMean.isInf || dMean.rel >= dbPct);
      var meanDown = absOk && dMean.abs < 0 && (forced || dMean.isInf || dMean.rel <= -dbPct);
      if (errUp || meanUp) return "regressed";
      if (meanDown || errDown) return "improved";
      return "flat";
    }

    function renderLabelsCell(labels) {
      if (!labels || !labels.length) return '<span class="cell-muted">—</span>';
      if (typeof UI.renderLabelPills === "function") {
        return UI.renderLabelPills(labels);
      }
      return '<div class="labels-cell-wrap">' + labels.slice(0, 2).map(function (l) {
        return '<span class="label-chip">' + esc(l) + "</span>";
      }).join("") + "</div>";
    }

    function buildRowTr(item, isAgg) {
      var tr = document.createElement("tr");
      var key = item.key || item.name;
      tr.className = "wb-row" + (isAgg ? " is-aggregate-row" : "");
      tr.setAttribute("data-item-key", key);
      tr.tabIndex = -1;
      colDefs.forEach(function (col) {
        var td = document.createElement("td");
        td.className = col.cls || "";
        tr.appendChild(td);
      });
      populateRowCells(tr, item, isAgg);
      return tr;
    }

    function populateRowCells(tr, item, isAgg) {
      var st = CMP.getState();
      var key = item.key || item.name;
      var isSelected = uiState.selectedKey === key;
      if (isSelected) tr.classList.add("is-selected");
      else tr.classList.remove("is-selected");

      colDefs.forEach(function (col, idx) {
        var td = tr.cells[idx];
        if (!td) return;

        if (col.id === "idx") {
          td.textContent = isAgg ? "Σ" : "";
          return;
        }
        if (col.id === "name") {
          var subText = item.description || "";
          var isExpanded = openDrawers.has(key);
          td.innerHTML =
            '<div class="name-cell-wrap">' +
              '<button type="button" class="drawer-btn" aria-expanded="' + (isExpanded ? "true" : "false") +
              '" aria-label="Toggle details for ' + esc(item.name) + '" title="Toggle full comparison &amp; run history">' +
              (isExpanded ? "▾" : "▸") + "</button>" +
              '<div class="name-cell-stack">' +
                '<span class="name-cell-text" title="' + esc(item.name) + '">' + esc(item.name) + "</span>" +
                (subText ? '<span class="name-cell-sub" title="' + esc(subText) + '">' + esc(subText) + "</span>" : "") +
              "</div>" +
            "</div>";
          td.setAttribute("data-copy", item.name);
          return;
        }
        if (col.id === "method") {
          if (item.method) {
            td.innerHTML = '<span class="wb-badge method-' + esc(item.method.toLowerCase()) + '">' + esc(item.method) + "</span>";
            td.setAttribute("data-copy", item.method);
          } else {
            td.innerHTML = '<span class="cell-muted">—</span>';
            td.setAttribute("data-copy", "—");
          }
          return;
        }
        if (col.id === "labels") {
          td.innerHTML = renderLabelsCell(item.labels);
          td.setAttribute("data-copy", (item.labels || []).join(", ") || "—");
          return;
        }

        if (isTrendMode()) {
          renderTrendCellIntoTd(td, item, col);
          return;
        }

        var vA = readItemMetric(item, st.baseIdx, col.id);
        var vB = readItemMetric(item, st.targetIdx, col.id);
        var d = CMP.calcDelta(vA, vB);
        var cData = CMP.buildComparisonCellData(d, col.fmt, col.unit, col.polarity, st.viewMode, {
          deadband: col.deadband,
          minAbs: col.minAbs,
          forceAbs: col.forceAbs,
          isEvent: col.isEvent,
          isError: col.isError,
          absPill: col.absPill
        });
        td.innerHTML = cData.html;
        if (cData.title) td.title = cData.title;
        else td.removeAttribute("title");
        td.setAttribute("data-copy", cData.copyText);
      });
    }

    function buildTrendCellData(item, col) {
      var b = getItemTrendBundle(item);
      var sp = b.spec;
      var p = b.primary;
      var fmt = sp.fmt;
      var u = sp.unit ? " " + sp.unit : "";
      var msFmt = config.valueFmt || fmtInt;

      if (col.id === "t_spark") {
        if (!p.presentCount) return { html: '<span class="cell-muted">—</span>', title: "No recorded values", copyText: "—" };
        var tip = sp.label + " across " + p.presentCount + "/" + p.totalRuns + " runs · Latest: " +
          (p.latest !== null ? fmt(p.latest) + u : "missing") +
          " · Median: " + fmt(p.median) + u +
          " · Range: " + fmt(p.min) + "–" + fmt(p.max) + u +
          (p.maxIdx >= 0 ? " (peak #" + (p.maxIdx + 1) + ")" : "");
        return {
          html: CMP.renderSparklineSvg(b.primaryVals, {
            stats: p,
            width: 112,
            height: 24,
            title: tip
          }),
          title: tip,
          copyText: p.latest !== null ? (fmt(p.latest) + " vs med " + fmt(p.median) + " (" + CMP.formatPct(p.vsMedian) + ")") : "—"
        };
      }
      if (col.id === "t_latest") {
        if (p.latest === null) {
          return {
            html: '<span class="cell-muted">—</span>',
            title: p.presentCount ? ("Not present in latest run (#" + p.totalRuns + "); last seen " + fmt(p.lastPresent) + u) : "",
            copyText: "—"
          };
        }
        var cls = "cmp-trend-val";
        if (p.latestClass === "delta-bad" || p.latestClass === "delta-good" || p.latestClass === "delta-warn") {
          cls += " " + p.latestClass;
        }
        return {
          html: '<span class="' + cls + '">' + esc(fmt(p.latest)) + "</span>",
          title: "Latest (#" + p.totalRuns + "): " + fmt(p.latest) + u + " (Median: " + fmt(p.median) + u + ")",
          copyText: fmt(p.latest) + u
        };
      }
      if (col.id === "t_median") {
        if (p.median === null) return { html: '<span class="cell-muted">—</span>', title: "", copyText: "—" };
        return {
          html: '<span class="cmp-trend-med">' + esc(fmt(p.median)) + "</span>",
          title: "Series median: " + fmt(p.median) + u + " · Series mean: " + fmt(p.mean) + u,
          copyText: fmt(p.median) + u
        };
      }
      if (col.id === "t_range") {
        if (p.min === null || p.max === null) return { html: '<span class="cell-muted">—</span>', title: "", copyText: "—" };
        var rTxt = fmt(p.min) + " – " + fmt(p.max);
        return {
          html: '<span class="cmp-trend-range">' + esc(rTxt) + "</span>",
          title: "Min " + fmt(p.min) + u + " (Run #" + (p.minIdx + 1) + ") · Max " + fmt(p.max) + u + " (Run #" + (p.maxIdx + 1) + ")",
          copyText: rTxt + u
        };
      }
      if (col.id === "t_vs_med") {
        if (!p.presentCount) return { html: '<span class="cell-muted">—</span>', title: "", copyText: "—" };
        if (!p.hasLatest) {
          return {
            html: '<span class="cmp-delta-pill delta-removed">Missing</span>',
            title: "Absent in latest run (#" + p.totalRuns + ")",
            copyText: "Missing"
          };
        }
        var pctStr = CMP.formatPct(p.vsMedian);
        var absStr = CMP.formatAbsDelta(p.vsMedian, fmt, sp.unit);
        return {
          html: '<span class="cmp-delta-pill ' + p.latestClass + '">' + esc(pctStr) + "</span>",
          title: "Latest vs Series Median: " + absStr + " (" + pctStr + ")",
          copyText: pctStr
        };
      }
      if (col.id === "t_tail" || col.id === "t_mean_ctx" || col.id === "t_rate_ctx") {
        var subStats = col.id === "t_tail" ? b.tail : (col.id === "t_mean_ctx" ? b.mean : b.rate);
        var subFmt = col.id === "t_rate_ctx" ? function (n) { return fmtDec(n, 2); } : msFmt;
        var subUnit = col.id === "t_rate_ctx" ? "/s" : (config.valueUnit !== undefined ? (config.valueUnit ? " " + config.valueUnit : "") : " ms");
        if (!subStats || !subStats.presentCount) return { html: '<span class="cell-muted">—</span>', title: "", copyText: "—" };
        var latestStr = subStats.latest !== null ? subFmt(subStats.latest) : "—";
        var medStr = subStats.median !== null ? subFmt(subStats.median) : "—";
        var valCls = "cmp-trend-ctx-val";
        if (subStats.latestClass === "delta-bad" || subStats.latestClass === "delta-good") {
          valCls += " " + subStats.latestClass;
        }
        return {
          html:
            '<span class="cmp-trend-ctx">' +
              '<span class="' + valCls + '">' + esc(latestStr) + "</span>" +
              '<span class="cmp-trend-ctx-sub">med ' + esc(medStr) + "</span>" +
            "</span>",
          title: "Latest: " + latestStr + subUnit + " · Series median: " + medStr + subUnit + " (" + CMP.formatPct(subStats.vsMedian) + ")",
          copyText: latestStr + " (med " + medStr + ")"
        };
      }
      if (col.id === "t_errors") {
        if (b.errTotal === null) return { html: '<span class="cell-muted">—</span>', title: "", copyText: "—" };
        if (b.errTotal === 0) {
          return { html: '<span class="cmp-trend-med">0</span>', title: "0 errors across all " + b.totalRuns + " runs", copyText: "0" };
        }
        var latestErrHtml = b.errLatest !== null && b.errLatest > 0
          ? '<span class="cmp-delta-pill delta-bad">last ' + esc(fmtInt(b.errLatest)) + "</span>"
          : '<span class="cmp-trend-ctx-sub">' + esc(b.errRuns + "/" + b.totalRuns + " runs") + "</span>";
        var errTip = "Total " + fmtInt(b.errTotal) + " errors across " + b.errRuns + " of " + b.totalRuns + " runs" +
          (b.errLatest !== null ? " · Latest run: " + fmtInt(b.errLatest) : "");
        return {
          html:
            '<span class="cmp-trend-err">' +
              '<span class="cmp-trend-err-total' + (b.errLatest > 0 ? " cell-err" : "") + '">' + esc(fmtInt(b.errTotal)) + "</span>" +
              latestErrHtml +
            "</span>",
          title: errTip,
          copyText: fmtInt(b.errTotal) + " (last " + (b.errLatest !== null ? fmtInt(b.errLatest) : "—") + ")"
        };
      }
      if (col.id === "t_runs") {
        var covText = b.presentRuns + "/" + b.totalRuns;
        var isFull = b.presentRuns === b.totalRuns;
        return {
          html: isFull
            ? '<span class="cmp-trend-cov">' + esc(covText) + "</span>"
            : '<span class="cmp-delta-pill delta-added">' + esc(covText) + "</span>",
          title: isFull
            ? ("Present in all " + b.totalRuns + " runs")
            : ("Present in " + b.presentRuns + " of " + b.totalRuns + " runs"),
          copyText: covText
        };
      }
      return { html: '<span class="cell-muted">—</span>', title: "", copyText: "—" };
    }

    function renderTrendCellIntoTd(td, item, col) {
      var data = buildTrendCellData(item, col);
      td.innerHTML = data.html;
      if (data.title) td.title = data.title;
      else td.removeAttribute("title");
      td.setAttribute("data-copy", data.copyText);
    }

    function buildAllRowElements() {
      if (!tbody) return;
      bodyItems.forEach(function (it) {
        var tr = buildRowTr(it, false);
        rowMap.set(it.key || it.name, tr);
        tbody.appendChild(tr);
      });

      // Delegated row click & drawer toggle (bound once)
      if (!tbodyBound) {
        tbodyBound = true;
        tbody.addEventListener("click", function (e) {
          var dBtn = e.target.closest("button.drawer-btn");
          var tr = e.target.closest("tr.wb-row");
          if (!tr) return;
          var key = tr.getAttribute("data-item-key");
          if (!key) return;
          if (dBtn) {
            e.stopPropagation();
            toggleRowDrawer(key);
          } else if (!e.target.closest(".label-more-wrap")) {
            selectItem(key, false);
          }
        });
      }
    }

    function refreshAllRowCells() {
      bodyItems.forEach(function (it) {
        var tr = rowMap.get(it.key || it.name);
        if (tr) populateRowCells(tr, it, false);
      });
    }

    function matchesQuery(text, query, metrics) {
      var q = String(query == null ? "" : query).trim();
      if (!q) return true;
      if (typeof UI.matchesFilter === "function") {
        return UI.matchesFilter(text, q, metrics || {});
      }
      return String(text == null ? "" : text).toLowerCase().indexOf(q.toLowerCase()) !== -1;
    }

    function buildRowSearchRecord(item, st) {
      var latestIdx = Math.max(0, runs.length - 1);
      var trendActive = isTrendMode();
      var rA = (item.runs && item.runs[st.baseIdx]) || {};
      var rB = (item.runs && item.runs[trendActive ? latestIdx : st.targetIdx]) || {};
      var dMean = trendActive ? getItemTrendBundle(item).mean.vsMedian : CMP.calcDelta(rA.mean, rB.mean);
      var cps = rB.cps != null ? Number(rB.cps) : (rB.rate != null ? Number(rB.rate) : null);
      var cph = rB.cph != null ? Number(rB.cph) : (cps != null && Number.isFinite(cps) ? cps * 3600 : null);
      var cpm = rB.cpm != null ? Number(rB.cpm) : (cps != null && Number.isFinite(cps) ? cps * 60 : (cph != null && Number.isFinite(cph) ? cph / 60 : null));
      var cpd = rB.cpd != null ? Number(rB.cpd) : (cps != null && Number.isFinite(cps) ? cps * 86400 : (cph != null && Number.isFinite(cph) ? cph * 24 : null));
      var errPct = rB.errPct != null ? rB.errPct
        : (rB.errorPct != null ? rB.errorPct
          : (rB.errors != null && rB.count != null
            ? (Number(rB.count) > 0 ? (Number(rB.errors) * 100) / Number(rB.count) : (Number(rB.errors) > 0 ? 100 : 0))
            : null));
      var metricsObj = {
        dmean: dMean.status === "both" ? dMean.rel : null,
        mean: rB.mean,
        min: rB.min,
        max: rB.max,
        median: rB.median,
        count: rB.count,
        errors: rB.errors,
        errPct: errPct,
        errpct: errPct,
        events: rB.events,
        rate: cps,
        cps: cps,
        cph: cph,
        cpm: cpm,
        cpd: cpd,
        apdex: rB.apdex,
        dev: rB.dev,
        dns: rB.dns,
        conn: rB.conn,
        send: rB.send,
        busy: rB.busy,
        recv: rB.recv,
        ttfb: rB.ttfb,
        ttlb: rB.ttlb,
        sentTotal: rB.sentTotal,
        sentMean: rB.sentMean,
        sentRate: rB.sentRate,
        recvTotal: rB.recvTotal,
        recvMean: rB.recvMean,
        recvRate: rB.recvRate,
        bytesSent: rB.bytesSent != null ? rB.bytesSent : (rB.sentTotal != null ? rB.sentTotal : (rB.sentMean != null ? rB.sentMean : null)),
        bytesReceived: rB.bytesReceived != null ? rB.bytesReceived : (rB.recvTotal != null ? rB.recvTotal : (rB.recvMean != null ? rB.recvMean : null)),
        percentiles: rB.percentiles
      };
      var textParts = [item.name || "", item.description || "", item.method || ""]
        .concat(item.labels || [])
        .concat(item.sampleUrls || []);
      return { text: textParts.join(" "), metrics: metricsObj };
    }

    function cmpFinite(x, y) {
      return x < y ? -1 : (x > y ? 1 : 0);
    }

    function readTrendSortValue(item, colId) {
      var b = getItemTrendBundle(item);
      var p = b.primary;
      if (colId === "t_spark" || colId === "t_vs_med") {
        if (!p.hasLatest || p.vsMedian.status !== "both") return null;
        return p.vsMedian.isInf ? (p.vsMedian.abs > 0 ? 1e12 : -1e12) : p.vsMedian.rel;
      }
      if (colId === "t_latest") return p.latest;
      if (colId === "t_median") return p.median;
      if (colId === "t_range") return p.presentCount ? p.span : null;
      if (colId === "t_tail") return b.tail ? b.tail.latest : null;
      if (colId === "t_mean_ctx") return b.mean ? b.mean.latest : null;
      if (colId === "t_rate_ctx") return b.rate ? b.rate.latest : null;
      if (colId === "t_errors") return b.errTotal;
      if (colId === "t_runs") return b.presentRuns;
      return null;
    }

    function compareRows(a, b, col, factor, st) {
      var colId = col.id;
      if (colId === "name" || colId === "method" || colId === "labels") {
        var sa = colId === "name" ? String(a.name || "")
          : (colId === "method" ? String(a.method || "") : (a.labels || []).join(" "));
        var sb = colId === "name" ? String(b.name || "")
          : (colId === "method" ? String(b.method || "") : (b.labels || []).join(" "));
        var aEmpty = !sa.trim();
        var bEmpty = !sb.trim();
        if (aEmpty && bEmpty) return UI.collator.compare(String(a.name || ""), String(b.name || ""));
        if (aEmpty) return 1;
        if (bEmpty) return -1;
        var tc = factor * UI.collator.compare(sa, sb);
        return tc !== 0 ? tc : UI.collator.compare(String(a.name || ""), String(b.name || ""));
      }

      if (isTrendMode()) {
        var va = readTrendSortValue(a, colId);
        var vb = readTrendSortValue(b, colId);
        var aMiss = va === null || va === undefined || !Number.isFinite(va);
        var bMiss = vb === null || vb === undefined || !Number.isFinite(vb);
        if (aMiss && bMiss) return UI.collator.compare(String(a.name || ""), String(b.name || ""));
        if (aMiss) return 1;
        if (bMiss) return -1;
        var diffT = factor * cmpFinite(va, vb);
        return diffT !== 0 ? diffT : UI.collator.compare(String(a.name || ""), String(b.name || ""));
      }

      var dA = CMP.calcDelta(readItemMetric(a, st.baseIdx, colId), readItemMetric(a, st.targetIdx, colId));
      var dB = CMP.calcDelta(readItemMetric(b, st.baseIdx, colId), readItemMetric(b, st.targetIdx, colId));

      if (st.sortBasis === "target") {
        var aMissing = dA.valB === null;
        var bMissing = dB.valB === null;
        if (aMissing && bMissing) {
          var aRem = dA.valA !== null ? 0 : 1;
          var bRem = dB.valA !== null ? 0 : 1;
          if (aRem !== bRem) return aRem - bRem;
          if (dA.valA !== null && dB.valA !== null) {
            var rc = factor * cmpFinite(dA.valA, dB.valA);
            if (rc !== 0) return rc;
          }
          return UI.collator.compare(String(a.name || ""), String(b.name || ""));
        }
        if (aMissing) return 1;
        if (bMissing) return -1;
        var vc = factor * cmpFinite(dA.valB, dB.valB);
        return vc !== 0 ? vc : UI.collator.compare(String(a.name || ""), String(b.name || ""));
      }

      // Delta sort ("rel" or "abs"): rank comparable deltas ("both") ahead of structural
      // "added" / "removed" rows, and always keep unrecorded ("empty" / "—") rows at the bottom.
      var statusGroup = function (d) {
        if (d.status === "both") return 0;
        if (d.status === "added") return 1;
        if (d.status === "removed") return 2;
        return 3;
      };
      var gA = statusGroup(dA);
      var gB = statusGroup(dB);
      if (gA !== gB) return gA - gB;

      if (gA === 0) {
        var infA = dA.isInf ? (dA.abs > 0 ? 1 : -1) : 0;
        var infB = dB.isInf ? (dB.abs > 0 ? 1 : -1) : 0;
        if (st.sortBasis === "abs") {
          var ac = factor * cmpFinite(dA.abs, dB.abs);
          if (ac !== 0) return ac;
          if (infA !== infB) return factor * (infA - infB);
          if (infA === 0) {
            var rc2 = factor * cmpFinite(dA.rel, dB.rel);
            if (rc2 !== 0) return rc2;
          }
        } else {
          if (infA !== infB) return factor * (infA - infB);
          if (infA === 0) {
            var rc3 = factor * cmpFinite(dA.rel, dB.rel);
            if (rc3 !== 0) return rc3;
          }
          var ac2 = factor * cmpFinite(dA.abs, dB.abs);
          if (ac2 !== 0) return ac2;
        }
      } else if (gA === 1) {
        var addC = factor * cmpFinite(dA.valB, dB.valB);
        if (addC !== 0) return addC;
      } else if (gA === 2) {
        var remC = factor * cmpFinite(dA.valA, dB.valA);
        if (remC !== 0) return remC;
      }

      return UI.collator.compare(String(a.name || ""), String(b.name || ""));
    }

    function applyFilterAndSort(updatePager, skipAlign) {
      var st = CMP.getState();
      var trendActive = isTrendMode();
      var q = uiState.filterQuery.trim();
      var hasQuery = Boolean(q);
      var hasLabel = hasLabels && uiState.labelFilter !== "ALL";
      var hasStatus = uiState.statusFilter !== "all";
      var isFiltered = hasQuery || hasLabel || hasStatus;

      var matched = [];
      var hiddenKeys = new Set();

      bodyItems.forEach(function (it) {
        var key = it.key || it.name;
        var okLabel = !hasLabel || (it.labels && it.labels.indexOf(uiState.labelFilter) !== -1);
        var okStatus = true;
        if (hasStatus) {
          if (trendActive) {
            var tb = getItemTrendBundle(it);
            if (uiState.statusFilter === "degrading") okStatus = tb.primary.isDegrading;
            else if (uiState.statusFilter === "improving") okStatus = tb.primary.isImproving;
            else if (uiState.statusFilter === "partial") okStatus = tb.presentRuns < tb.totalRuns;
          } else {
            var status = computeRowStatus(it, st.baseIdx, st.targetIdx);
            if (uiState.statusFilter === "changed") okStatus = status === "added" || status === "removed";
            else okStatus = status === uiState.statusFilter;
          }
        }
        var okQuery = true;
        if (hasQuery) {
          var rec = buildRowSearchRecord(it, st);
          okQuery = matchesQuery(rec.text, q, rec.metrics);
        }
        if (okLabel && okStatus && okQuery) matched.push(it);
        else hiddenKeys.add(key);
      });

      var col = colDefs.find(function (c) { return c.id === uiState.sortCol; }) || colDefs[1];
      var factor = uiState.sortDir === "asc" ? 1 : -1;

      matched.sort(function (a, b) {
        return compareRows(a, b, col, factor, st);
      });

      // Reorder existing <tr> nodes without destroying them
      var frag = document.createDocumentFragment();

      var rank = 1;
      matched.forEach(function (it) {
        var key = it.key || it.name;
        var tr = rowMap.get(key);
        if (!tr) return;
        tr.hidden = false;
        tr.cells[0].textContent = String(rank++);
        frag.appendChild(tr);
        if (openDrawers.has(key)) {
          var dTr = openDrawers.get(key);
          dTr.hidden = false;
          frag.appendChild(dTr);
        }
      });

      bodyItems.forEach(function (it) {
        var key = it.key || it.name;
        if (!hiddenKeys.has(key)) return;
        var tr = rowMap.get(key);
        if (tr) {
          tr.hidden = true;
          frag.appendChild(tr);
        }
        if (openDrawers.has(key)) {
          var dTr = openDrawers.get(key);
          dTr.hidden = true;
          frag.appendChild(dTr);
        }
      });

      if (tbody) tbody.appendChild(frag);

      uiState.activeList = (!isFiltered && aggItem) ? [aggItem].concat(matched) : matched.slice();

      var cntBadge = document.getElementById("dir-visible-count");
      if (cntBadge) {
        cntBadge.textContent = isFiltered
          ? (fmtInt(matched.length) + " of " + fmtInt(bodyItems.length) + " shown")
          : (fmtInt(matched.length) + " shown");
      }

      renderTableFooter(matched, isFiltered, st);

      if (!skipAlign && dirTable && CMP.syncTableAlignment) {
        CMP.syncTableAlignment(dirTable);
      }

      if (updatePager) {
        if (!uiState.activeList.some(function (x) { return (x.key || x.name) === uiState.selectedKey; })) {
          if (uiState.activeList.length) {
            selectItem(uiState.activeList[0].key || uiState.activeList[0].name, false);
          } else {
            uiState.selectedKey = null;
            rowMap.forEach(function (tr) { tr.classList.remove("is-selected"); });
            updateWorkbench();
          }
        } else {
          updatePagerControls();
        }
      }
    }

    function buildSummedFooterRow(rows, idxGlyph, label, trClass, st) {
      var sumA = { count: 0, rate: 0, cph: 0, errors: 0, events: 0, hasCount: false, hasRate: false, hasErr: false, hasEv: false };
      var sumB = { count: 0, rate: 0, cph: 0, errors: 0, events: 0, hasCount: false, hasRate: false, hasErr: false, hasEv: false };
      rows.forEach(function (it) {
        var rA = it.runs && it.runs[st.baseIdx];
        var rB = it.runs && it.runs[st.targetIdx];
        if (rA) {
          if (rA.count != null) { sumA.count += Number(rA.count); sumA.hasCount = true; }
          if (rA.rate != null) { sumA.rate += Number(rA.rate); sumA.hasRate = true; }
          if (rA.cph != null) sumA.cph += Number(rA.cph);
          if (rA.errors != null) { sumA.errors += Number(rA.errors); sumA.hasErr = true; }
          if (rA.events != null) { sumA.events += Number(rA.events); sumA.hasEv = true; }
        }
        if (rB) {
          if (rB.count != null) { sumB.count += Number(rB.count); sumB.hasCount = true; }
          if (rB.rate != null) { sumB.rate += Number(rB.rate); sumB.hasRate = true; }
          if (rB.cph != null) sumB.cph += Number(rB.cph);
          if (rB.errors != null) { sumB.errors += Number(rB.errors); sumB.hasErr = true; }
          if (rB.events != null) { sumB.events += Number(rB.events); sumB.hasEv = true; }
        }
      });

      var trHtml = trClass ? ('<tr class="' + trClass + '">') : "<tr>";
      colDefs.forEach(function (col) {
        if (col.id === "idx") { trHtml += '<td class="col-idx">' + esc(idxGlyph) + "</td>"; return; }
        if (col.id === "name") { trHtml += '<td class="col-text">' + esc(label) + "</td>"; return; }
        if (col.id === "method" || col.id === "labels") { trHtml += '<td class="' + (col.cls || "") + '">—</td>'; return; }
        var cd = null;
        if (col.id === "count" && (sumA.hasCount || sumB.hasCount)) {
          cd = CMP.buildComparisonCellData(CMP.calcDelta(sumA.hasCount ? sumA.count : null, sumB.hasCount ? sumB.count : null), fmtInt, "", "higher", st.viewMode, {});
        } else if (col.id === "rate" && (sumA.hasRate || sumB.hasRate)) {
          cd = CMP.buildComparisonCellData(CMP.calcDelta(sumA.hasRate ? sumA.rate : null, sumB.hasRate ? sumB.rate : null), function (n) { return fmtDec(n, 2); }, "", "higher", st.viewMode, {});
        } else if (col.id === "cph" && (sumA.hasRate || sumB.hasRate)) {
          cd = CMP.buildComparisonCellData(CMP.calcDelta(sumA.hasRate ? sumA.cph : null, sumB.hasRate ? sumB.cph : null), fmtInt, "", "higher", st.viewMode, {});
        } else if (col.id === "errors" && (sumA.hasErr || sumB.hasErr)) {
          cd = CMP.buildComparisonCellData(CMP.calcDelta(sumA.hasErr ? sumA.errors : null, sumB.hasErr ? sumB.errors : null), fmtInt, "", "error", st.viewMode, { deadband: 0, isError: true, absPill: true });
        } else if (col.id === "events" && (sumA.hasEv || sumB.hasEv)) {
          cd = CMP.buildComparisonCellData(CMP.calcDelta(sumA.hasEv ? sumA.events : null, sumB.hasEv ? sumB.events : null), fmtInt, "", "warn", st.viewMode, { deadband: 0, isEvent: true, absPill: true });
        }
        trHtml += '<td class="' + (col.cls || "") + '"' + (cd ? ' data-copy="' + esc(cd.copyText) + '"' : "") + ">" + (cd ? cd.html : "") + "</td>";
      });
      trHtml += "</tr>";
      return trHtml;
    }

    function buildTrendFooterRowFromItem(item, idxGlyph, label, trClass) {
      var trHtml = trClass ? ('<tr class="' + trClass + '">') : "<tr>";
      colDefs.forEach(function (col) {
        if (col.id === "idx") { trHtml += '<td class="col-idx">' + esc(idxGlyph) + "</td>"; return; }
        if (col.id === "name") { trHtml += '<td class="col-text">' + esc(label) + "</td>"; return; }
        if (col.id === "method" || col.id === "labels") { trHtml += '<td class="' + (col.cls || "") + '">—</td>'; return; }
        var cd = buildTrendCellData(item, col);
        trHtml += '<td class="' + (col.cls || "") + '"' +
          (cd.title ? ' title="' + esc(cd.title) + '"' : "") +
          ' data-copy="' + esc(cd.copyText) + '">' + cd.html + "</td>";
      });
      trHtml += "</tr>";
      return trHtml;
    }

    function buildSummedTrendFooterRow(rows, idxGlyph, label, trClass) {
      var synthRuns = runs.map(function (_, rIdx) {
        var rateSum = 0, hasRate = false, errSum = 0, hasErr = false;
        rows.forEach(function (it) {
          var rm = it.runs && it.runs[rIdx];
          if (!rm) return;
          if (rm.rate != null) { rateSum += Number(rm.rate); hasRate = true; }
          if (rm.errors != null) { errSum += Number(rm.errors); hasErr = true; }
        });
        if (!hasRate && !hasErr) return null;
        return {
          rate: hasRate ? rateSum : null,
          errors: hasErr ? errSum : null
        };
      });
      var synthItem = { name: label, runs: synthRuns };
      return buildTrendFooterRowFromItem(synthItem, idxGlyph, label, trClass);
    }

    function renderTableFooter(matched, isFiltered, st) {
      if (!tfoot) return;

      if (isTrendMode()) {
        var totalTrendHtml = aggItem
          ? buildTrendFooterRowFromItem(aggItem, "Σ", "Totals (" + fmtInt(bodyItems.length) + " items)", "")
          : buildSummedTrendFooterRow(bodyItems, "Σ", "Totals (" + fmtInt(bodyItems.length) + " items)", "");
        var filteredTrendHtml = isFiltered
          ? buildSummedTrendFooterRow(matched, "ƒ", "Filtered Total (" + fmtInt(matched.length) + " of " + fmtInt(bodyItems.length) + ")", "filtered-totals-row")
          : "";
        tfoot.innerHTML = filteredTrendHtml + totalTrendHtml;
        return;
      }

      var totalRowHtml;
      if (aggItem) {
        totalRowHtml = "<tr>";
        colDefs.forEach(function (col) {
          if (col.id === "idx") { totalRowHtml += '<td class="col-idx">Σ</td>'; return; }
          if (col.id === "name") { totalRowHtml += '<td class="col-text">Totals (' + fmtInt(bodyItems.length) + " items)</td>"; return; }
          if (col.id === "method" || col.id === "labels") { totalRowHtml += '<td class="' + col.cls + '">—</td>'; return; }
          var vA = readItemMetric(aggItem, st.baseIdx, col.id);
          var vB = readItemMetric(aggItem, st.targetIdx, col.id);
          var d = CMP.calcDelta(vA, vB);
          var cd = CMP.buildComparisonCellData(d, col.fmt, col.unit, col.polarity, st.viewMode, {
            deadband: col.deadband, minAbs: col.minAbs, forceAbs: col.forceAbs, isEvent: col.isEvent, isError: col.isError, absPill: col.absPill
          });
          totalRowHtml += '<td class="' + col.cls + '" data-copy="' + esc(cd.copyText) + '">' + cd.html + "</td>";
        });
        totalRowHtml += "</tr>";
      } else {
        totalRowHtml = buildSummedFooterRow(bodyItems, "Σ", "Totals (" + fmtInt(bodyItems.length) + " items)", "", st);
      }

      var filteredRowHtml = isFiltered
        ? buildSummedFooterRow(matched, "ƒ", "Filtered Total (" + fmtInt(matched.length) + " of " + fmtInt(bodyItems.length) + ")", "filtered-totals-row", st)
        : "";

      tfoot.innerHTML = filteredRowHtml + totalRowHtml;
    }

    // =====================================================================
    // Expandable Row Drawer (Full Metrics + N-Run History)
    // =====================================================================

    function toggleRowDrawer(key) {
      var parentTr = rowMap.get(key);
      if (!parentTr) return;
      var btn = parentTr.querySelector("button.drawer-btn");
      if (openDrawers.has(key)) {
        openDrawers.get(key).remove();
        openDrawers.delete(key);
        if (btn) { btn.setAttribute("aria-expanded", "false"); btn.textContent = "▸"; }
        return;
      }
      var item = items.find(function (x) { return (x.key || x.name) === key; });
      if (!item) return;

      var dTr = document.createElement("tr");
      dTr.className = "drawer-row";
      var td = document.createElement("td");
      td.colSpan = colDefs.length;
      td.innerHTML = buildDrawerHtml(item);
      dTr.appendChild(td);
      parentTr.insertAdjacentElement("afterend", dTr);
      openDrawers.set(key, dTr);
      if (btn) { btn.setAttribute("aria-expanded", "true"); btn.textContent = "▾"; }
      if (CMP.syncTableAlignment) {
        var subTbl = dTr.querySelector(".cmp-subtable");
        if (subTbl) CMP.syncTableAlignment(subTbl);
      }
    }

    function refreshOpenDrawers() {
      var subTables = [];
      openDrawers.forEach(function (dTr, key) {
        var item = items.find(function (x) { return (x.key || x.name) === key; });
        if (item && dTr.cells[0]) {
          dTr.cells[0].innerHTML = buildDrawerHtml(item);
          var subTbl = dTr.querySelector(".cmp-subtable");
          if (subTbl) subTables.push(subTbl);
        }
      });
      if (subTables.length && CMP.syncTablesAlignment) {
        CMP.syncTablesAlignment(subTables);
      }
    }

    function buildDrawerHtml(item) {
      var st = CMP.getState();
      var rA = (item.runs && item.runs[st.baseIdx]) || {};
      var rB = (item.runs && item.runs[st.targetIdx]) || {};
      var msUnit = config.valueUnit !== undefined ? config.valueUnit : "ms";
      var msFmt = config.valueFmt || fmtInt;

      var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
      var dbPct = th.runtimeRelativePercentage;
      var minAbsMs = msUnit === "ms" ? th.runtimeMinAbsMs : 0;
      var forceAbsMs = msUnit === "ms" ? th.runtimeForceAbsMs : 0;
      var specRows = [];
      if (showCounts) specRows.push(["Count", rA.count, rB.count, fmtInt, "", "higher", dbPct, 0, 0]);
      specRows.push(["Rate (1/s)", rA.rate, rB.rate, function (n) { return fmtDec(n, 2); }, "/s", "higher", dbPct, 0, 0]);
      specRows.push(["Hourly Rate (1/h)", rA.cph, rB.cph, fmtInt, "/h", "higher", dbPct, 0, 0]);
      if (showErrors) specRows.push(["Errors", rA.errors, rB.errors, fmtInt, "", "error", th.errorsRelativePercentage, th.errorsMinAbs, 0]);
      if (hasEvents) specRows.push(["Events", rA.events, rB.events, fmtInt, "", "warn", 0, 0, 0]);
      if (hasApdex && (rA.apdex != null || rB.apdex != null)) specRows.push(["Apdex", rA.apdex, rB.apdex, function (n) { return fmtDec(n, 2); }, "", "higher", dbPct, 0, 0]);
      specRows.push(["Mean", rA.mean, rB.mean, msFmt, msUnit, polarity, dbPct, minAbsMs, forceAbsMs]);
      specRows.push(["Min", rA.min, rB.min, msFmt, msUnit, polarity, dbPct, minAbsMs, forceAbsMs]);
      if (hasMedian || rA.median != null || rB.median != null) {
        specRows.push(["Median", rA.median, rB.median, msFmt, msUnit, polarity, dbPct, minAbsMs, forceAbsMs]);
      }
      specRows.push(["Max", rA.max, rB.max, msFmt, msUnit, polarity, dbPct, minAbsMs, forceAbsMs]);
      if (rA.dev != null || rB.dev != null) specRows.push(["Std Dev", rA.dev, rB.dev, msFmt, msUnit, polarity, dbPct, minAbsMs, forceAbsMs]);
      pcts.forEach(function (p) {
        specRows.push(["P" + p, UI.getPercentile(rA, p), UI.getPercentile(rB, p), msFmt, msUnit, polarity, dbPct, minAbsMs, forceAbsMs]);
      });

      // Request-specific sub-metrics
      if (config.showMethod && (rA.distinctUrls != null || rB.distinctUrls != null)) {
        specRows.push(["Distinct URLs", rA.distinctUrls, rB.distinctUrls, fmtInt, "", "neutral", 0, 0, 0]);
      }
      if (rA.recvMean != null || rB.recvMean != null) {
        specRows.push(["Bytes Received (Mean)", rA.recvMean, rB.recvMean, fmtBytes, "", "neutral", 0, 0, 0]);
      }
      if (rA.sentMean != null || rB.sentMean != null) {
        specRows.push(["Bytes Sent (Mean)", rA.sentMean, rB.sentMean, fmtBytes, "", "neutral", 0, 0, 0]);
      }
      [["dns", "DNS Mean"], ["conn", "Connect Mean"], ["send", "Send Mean"], ["busy", "Server Busy Mean"],
       ["recv", "Receive Mean"], ["ttfb", "TTFB Mean"], ["ttlb", "TTLB Mean"]].forEach(function (pair) {
        if (rA[pair[0]] != null || rB[pair[0]] != null) {
          specRows.push([pair[1], rA[pair[0]], rB[pair[0]], function (n) { return fmtDec(n, 1); }, "ms", "lower", dbPct, th.runtimeMinAbsMs, th.runtimeForceAbsMs]);
        }
      });

      var leftTable =
        '<table class="cmp-subtable"><thead><tr><th>Metric</th><th>Baseline (A)</th><th>Target (B)</th><th>Δ Abs</th><th>Δ%</th></tr></thead><tbody>' +
        specRows.map(function (r) {
          var d = CMP.calcDelta(r[1], r[2]);
          var pc = CMP.polarityClass(d, r[5], r[6], (r[7] || r[8]) ? { minAbs: r[7], forceAbs: r[8] } : undefined);
          var u = r[4] ? " " + r[4] : "";
          return (
            "<tr><td>" + esc(r[0]) + "</td>" +
            "<td>" + (d.valA !== null ? esc(r[3](d.valA) + u) : "—") + "</td>" +
            "<td>" + (d.valB !== null ? esc(r[3](d.valB) + u) : "—") + "</td>" +
            "<td>" + esc(CMP.formatAbsDelta(d, r[3], r[4])) + "</td>" +
            '<td><span class="cmp-delta-pill ' + pc + '">' + esc(CMP.formatPct(d)) + "</span></td></tr>"
          );
        }).join("") +
        "</tbody></table>";

      var rightSide = "";
      if (runs.length >= 2) {
        var pctHead = repPctKey ? "<th>P" + esc(repPctKey) + "</th>" : "";
        var missingColspan = 3 + (pctHead ? 1 : 0) + (showErrors ? 1 : 0);
        rightSide +=
          '<table class="cmp-subtable"><thead><tr><th>Run</th><th>1/s</th><th>Mean</th>' + pctHead + "<th>Min–Max</th>" + (showErrors ? "<th>Errors</th>" : "") + "</tr></thead><tbody>" +
          runs.map(function (run, idx) {
            var rm = item.runs && item.runs[idx];
            var tag = (idx === st.baseIdx && idx === st.targetIdx) ? " [A/B]"
              : (idx === st.baseIdx ? " [A]" : (idx === st.targetIdx ? " [B]" : ""));
            if (!rm) {
              return "<tr><td>#" + (idx + 1) + " " + esc(run.name) + tag + '</td><td colspan="' + missingColspan + '" class="cell-muted">Not present</td></tr>';
            }
            var pv = repPctKey ? UI.getPercentile(rm, repPctKey) : null;
            return (
              "<tr><td>#" + (idx + 1) + " " + esc(run.name) + tag + "</td>" +
              "<td>" + (rm.rate != null ? esc(fmtDec(rm.rate, 2)) : "—") + "</td>" +
              "<td>" + (rm.mean != null ? esc(msFmt(rm.mean)) : "—") + "</td>" +
              (pctHead ? "<td>" + (pv != null ? esc(msFmt(pv)) : "—") + "</td>" : "") +
              "<td>" + esc((rm.min != null ? msFmt(rm.min) : "—") + "–" + (rm.max != null ? msFmt(rm.max) : "—")) + "</td>" +
              (showErrors ? "<td>" + (rm.errors != null ? esc(fmtInt(rm.errors)) : "—") + "</td>" : "") +
              "</tr>"
            );
          }).join("") +
          "</tbody></table>";
      }

      if (item.sampleUrls && item.sampleUrls.length) {
        rightSide += '<div class="cmp-drawer-urls"><div class="cmp-drawer-urls-title">Example URLs</div>' +
          item.sampleUrls.map(function (u) {
            return '<div class="cmp-drawer-url-item" title="' + esc(u) + '">' + esc(u) + "</div>";
          }).join("") + "</div>";
      }

      if (isTrendMode()) {
        var seriesRows = [
          ["Mean", "mean", msFmt, msUnit, polarity, minAbsMs, forceAbsMs],
          ["Min", "min", msFmt, msUnit, polarity, minAbsMs, forceAbsMs],
          ["Max", "max", msFmt, msUnit, polarity, minAbsMs, forceAbsMs]
        ];
        pcts.forEach(function (p) {
          seriesRows.push(["P" + p, "pct:" + p, msFmt, msUnit, polarity, minAbsMs, forceAbsMs]);
        });
        seriesRows.push(["Rate (1/s)", "rate", function (n) { return fmtDec(n, 2); }, "/s", "higher", 0, 0]);
        if (showErrors) {
          seriesRows.push(["Errors", "errors", fmtInt, "", "error", th.errorsMinAbs, 0]);
        }

        var trendSummaryTable =
          '<table class="cmp-subtable"><thead><tr><th>Metric</th><th>Latest</th><th>Median</th><th>Min–Max</th><th>vs Median</th></tr></thead><tbody>' +
          seriesRows.map(function (rowSpec) {
            var vals = runs.map(function (_, i) { return readItemMetric(item, i, rowSpec[1]); });
            var stObj = CMP.calcSeriesStats(vals, {
              polarity: rowSpec[4],
              deadband: rowSpec[4] === "error" ? th.errorsRelativePercentage : dbPct,
              minAbs: rowSpec[5],
              forceAbs: rowSpec[6],
              isError: rowSpec[4] === "error"
            });
            var unitTxt = rowSpec[3] ? " " + rowSpec[3] : "";
            var fmtFn = rowSpec[2];
            var latestTxt = stObj.latest !== null ? fmtFn(stObj.latest) + unitTxt : "—";
            var medTxt = stObj.median !== null ? fmtFn(stObj.median) + unitTxt : "—";
            var rngTxt = (stObj.min !== null && stObj.max !== null) ? (fmtFn(stObj.min) + "–" + fmtFn(stObj.max)) : "—";
            var vsPill = stObj.hasLatest
              ? '<span class="cmp-delta-pill ' + stObj.latestClass + '">' + esc(CMP.formatPct(stObj.vsMedian)) + "</span>"
              : '<span class="cell-muted">—</span>';
            return (
              "<tr><td>" + esc(rowSpec[0]) + "</td>" +
              "<td>" + esc(latestTxt) + "</td>" +
              "<td>" + esc(medTxt) + "</td>" +
              "<td>" + esc(rngTxt) + "</td>" +
              "<td>" + vsPill + "</td></tr>"
            );
          }).join("") +
          "</tbody></table>";

        if (item.sampleUrls && item.sampleUrls.length) {
          trendSummaryTable += '<div class="cmp-drawer-urls"><div class="cmp-drawer-urls-title">Example URLs</div>' +
            item.sampleUrls.map(function (u) {
              return '<div class="cmp-drawer-url-item" title="' + esc(u) + '">' + esc(u) + "</div>";
            }).join("") + "</div>";
        }

        // Run history table on right (without duplicate URLs)
        var pctHeadT = repPctKey ? "<th>P" + esc(repPctKey) + "</th>" : "";
        var missSpanT = 3 + (pctHeadT ? 1 : 0) + (showErrors ? 1 : 0);
        var histTable =
          '<table class="cmp-subtable"><thead><tr><th>Run</th><th>1/s</th><th>Mean</th>' + pctHeadT + "<th>Min–Max</th>" + (showErrors ? "<th>Errors</th>" : "") + "</tr></thead><tbody>" +
          runs.map(function (run, idx) {
            var rm = item.runs && item.runs[idx];
            var tag = idx === runs.length - 1 ? " [Latest]" : "";
            if (!rm) {
              return "<tr><td>#" + (idx + 1) + " " + esc(run.name) + tag + '</td><td colspan="' + missSpanT + '" class="cell-muted">Not present</td></tr>';
            }
            var pv = repPctKey ? UI.getPercentile(rm, repPctKey) : null;
            return (
              "<tr><td>#" + (idx + 1) + " " + esc(run.name) + tag + "</td>" +
              "<td>" + (rm.rate != null ? esc(fmtDec(rm.rate, 2)) : "—") + "</td>" +
              "<td>" + (rm.mean != null ? esc(msFmt(rm.mean)) : "—") + "</td>" +
              (pctHeadT ? "<td>" + (pv != null ? esc(msFmt(pv)) : "—") + "</td>" : "") +
              "<td>" + esc((rm.min != null ? msFmt(rm.min) : "—") + "–" + (rm.max != null ? msFmt(rm.max) : "—")) + "</td>" +
              (showErrors ? "<td>" + (rm.errors != null ? esc(fmtInt(rm.errors)) : "—") + "</td>" : "") +
              "</tr>"
            );
          }).join("") +
          "</tbody></table>";

        return '<div class="cmp-drawer-wrap"><div>' + trendSummaryTable + "</div><div>" + histTable + "</div></div>";
      }

      return '<div class="cmp-drawer-wrap"><div>' + leftTable + "</div><div>" + rightSide + "</div></div>";
    }

    // =====================================================================
    // Top Sticky Comparison Workbench
    // =====================================================================

    function selectItem(key, shouldScrollRow) {
      uiState.selectedKey = key;
      rowMap.forEach(function (tr, k) {
        if (k === key) tr.classList.add("is-selected");
        else tr.classList.remove("is-selected");
      });
      if (shouldScrollRow) {
        var tr = rowMap.get(key);
        if (tr && !tr.hidden) {
          if (tr.scrollIntoView) tr.scrollIntoView({ block: "nearest" });
          try { tr.focus({ preventScroll: true }); } catch (_) { tr.focus(); }
        }
      }
      updateWorkbench();
    }

    function updatePagerControls() {
      var list = uiState.activeList;
      var idx = list.findIndex(function (x) { return (x.key || x.name) === uiState.selectedKey; });
      var selected = idx >= 0 ? list[idx] : null;
      var regularItems = list.filter(function (x) { return !x.isAggregate; });
      var totalRegular = regularItems.length;
      var counter = document.getElementById("wb-counter");
      var prevBtn = document.getElementById("wb-prev");
      var nextBtn = document.getElementById("wb-next");
      if (counter) {
        if (!list.length) {
          counter.textContent = "0 items";
        } else if (selected && selected.isAggregate) {
          counter.textContent = totalRegular > 0
            ? ("Summary (" + fmtInt(totalRegular) + " " + (totalRegular === 1 ? "item" : "items") + ")")
            : "Summary";
        } else {
          var regIdx = selected ? regularItems.indexOf(selected) : -1;
          counter.textContent = "Item " + (regIdx >= 0 ? fmtInt(regIdx + 1) : "0") + " of " + fmtInt(totalRegular);
        }
      }
      if (prevBtn) prevBtn.disabled = idx <= 0;
      if (nextBtn) nextBtn.disabled = idx < 0 || idx >= list.length - 1;
    }

    function renderWorkbenchTabs() {
      var tabsBox = document.getElementById("wb-tabs");
      if (!tabsBox) return;
      var defs = [];
      if (runs.length >= 3) {
        defs.push({ id: "trajectory", label: "Run Trajectory (" + runs.length + " Runs)" });
        defs.push({ id: "profile", label: "Latency Profile (A vs B)" });
      } else {
        if (hasDynamicTimeline) {
          defs.push({ id: "timeline", label: "Timeline Overlay (A vs B)" });
        }
        defs.push({ id: "profile", label: "Latency Profile (A vs B)" });
        defs.push({ id: "trajectory", label: "Run Comparison Trend" });
      }
      defs.push({ id: "throughput", label: "Throughput" + (showErrors ? " & Errors" : "") });
      if (config.showMethod && caps.hasNetworkDetails !== false) {
        defs.push({ id: "network", label: "Socket Timings (A vs B)" });
      }

      tabsBox.setAttribute("role", "tablist");
      tabsBox.innerHTML = defs.map(function (t) {
        var sel = t.id === uiState.activeTab;
        return '<button type="button" class="wb-tab-btn' + (sel ? " active" : "") + '" role="tab" aria-selected="' +
          (sel ? "true" : "false") + '" tabindex="' + (sel ? "0" : "-1") + '" data-wb-tab="' + t.id + '">' + esc(t.label) + "</button>";
      }).join("");

      var onWbTabSelect = function (btn) {
        if (!btn) return;
        uiState.activeTab = btn.getAttribute("data-wb-tab") || uiState.activeTab;
        Array.prototype.forEach.call(tabsBox.querySelectorAll("[role='tab']"), function (b) {
          var active = b === btn;
          b.setAttribute("aria-selected", active ? "true" : "false");
          b.tabIndex = active ? 0 : -1;
          if (active) b.classList.add("active"); else b.classList.remove("active");
        });
        renderWorkbenchChart();
      };

      if (CMP.wireAccessibleTablist) {
        CMP.wireAccessibleTablist(tabsBox, onWbTabSelect);
      } else {
        tabsBox.addEventListener("click", function (e) {
          var btn = e.target.closest("[data-wb-tab]");
          if (btn) onWbTabSelect(btn);
        });
        tabsBox.addEventListener("keydown", function (e) {
          if (e.key !== "ArrowRight" && e.key !== "ArrowLeft" && e.key !== "Home" && e.key !== "End") return;
          var btns = Array.prototype.slice.call(tabsBox.querySelectorAll("[role='tab']"));
          var idx = btns.indexOf(e.target.closest("[role='tab']"));
          if (idx < 0 || btns.length < 2) return;
          var nextIdx = e.key === "Home" ? 0
            : (e.key === "End" ? btns.length - 1
              : (idx + (e.key === "ArrowRight" ? 1 : -1) + btns.length) % btns.length);
          e.preventDefault();
          btns[nextIdx].focus();
          onWbTabSelect(btns[nextIdx]);
        });
      }
    }

    function bindWorkbenchEvents() {
      var prevBtn = document.getElementById("wb-prev");
      var nextBtn = document.getElementById("wb-next");
      var linkBtn = document.getElementById("wb-link-btn");
      var pinBtn = document.getElementById("wb-pin-btn");
      var collapseBtn = document.getElementById("wb-collapse-btn");
      var wbSection = document.getElementById("workbench-section");
      var wbBody = document.getElementById("wb-body");
      var dirSection = document.getElementById("directory-section");
      var tableScroll = dirSection ? dirSection.querySelector(".table-scroll") : null;
      if (dirSection && !dirSection.hasAttribute("tabindex")) dirSection.tabIndex = -1;
      if (tableScroll && !tableScroll.hasAttribute("tabindex")) tableScroll.tabIndex = -1;

      function isWorkbenchInView() {
        if (!wbSection || wbSection.hidden) return false;
        var r = wbSection.getBoundingClientRect();
        if (r.height <= 0) return false;
        var header = document.querySelector(".top-header");
        var topOffset = header ? header.getBoundingClientRect().bottom : 0;
        var vh = window.innerHeight || document.documentElement.clientHeight || 0;
        return r.bottom > topOffset + 24 && r.top < vh - 24;
      }

      function stepItem(dir) {
        var list = uiState.activeList;
        if (!list.length) return;
        if (tbody && document.activeElement && tbody.contains(document.activeElement) && document.activeElement.tagName === "TR") {
          document.activeElement.blur();
        }
        var idx = list.findIndex(function (x) { return (x.key || x.name) === uiState.selectedKey; });
        var nextIdx = idx < 0 ? 0 : Math.max(0, Math.min(list.length - 1, idx + dir));
        selectItem(list[nextIdx].key || list[nextIdx].name, false);
      }

      if (prevBtn) prevBtn.addEventListener("click", function () { stepItem(-1); });
      if (nextBtn) nextBtn.addEventListener("click", function () { stepItem(1); });

      if (linkBtn) {
        linkBtn.addEventListener("click", function () {
          try {
            var st = CMP.getState();
            var u = new URL(window.location.href);
            u.searchParams.set("base", String(st.baseIdx));
            u.searchParams.set("target", String(st.targetIdx));
            u.searchParams.set("view", st.viewMode);
            u.searchParams.set("sortBasis", st.sortBasis);
            if (uiState.selectedKey) u.searchParams.set("item", uiState.selectedKey);
            else u.searchParams.delete("item");
            var href = u.toString();
            if (window.history && window.history.replaceState) window.history.replaceState(null, "", href);
            var markCopied = function (ok) {
              if (!ok) return;
              linkBtn.setAttribute("data-copied", "");
              setTimeout(function () { linkBtn.removeAttribute("data-copied"); }, 1400);
            };
            if (UI.copyTextToClipboard) {
              Promise.resolve(UI.copyTextToClipboard(href)).then(markCopied, function () {});
            } else if (navigator.clipboard && navigator.clipboard.writeText) {
              navigator.clipboard.writeText(href).then(function () { markCopied(true); }, function () {});
            }
          } catch (_) { /* ignore */ }
        });
      }

      function syncPinBtn() {
        if (!pinBtn || !wbSection) return;
        wbSection.classList.toggle("unpinned", !uiState.pinned);
        pinBtn.classList.toggle("active", uiState.pinned);
        pinBtn.setAttribute("aria-pressed", uiState.pinned ? "true" : "false");
        pinBtn.title = uiState.pinned ? "Pinned to top — click to unpin" : "Unpinned — click to pin to top";
        pinBtn.innerHTML = uiState.pinned ? ICON_PIN : ICON_PIN_OFF;
      }
      if (pinBtn && wbSection) {
        syncPinBtn();
        pinBtn.addEventListener("click", function () {
          uiState.pinned = !uiState.pinned;
          syncPinBtn();
        });
      }
      if (collapseBtn && wbBody) {
        collapseBtn.addEventListener("click", function () {
          uiState.collapsed = !uiState.collapsed;
          wbBody.hidden = uiState.collapsed;
          collapseBtn.setAttribute("aria-expanded", uiState.collapsed ? "false" : "true");
          if (!uiState.collapsed) {
            if (uiState.activeTab === "timeline" && window.XltComparisonDynamicChart) {
              window.XltComparisonDynamicChart.resize(document.getElementById("wb-stage"));
            } else if (echartInst && !echartInst.isDisposed()) {
              echartInst.resize();
            }
          }
        });
      }

      function hasOpenMenuOrPopover() {
        if (document.querySelector(".nav-submenu:not([hidden])")) return true;
        if (typeof UI.hasOpenLabelPopover === "function" && UI.hasOpenLabelPopover()) return true;
        var pops = document.querySelectorAll("[popover]");
        for (var i = 0; i < pops.length; i++) {
          try {
            if (pops[i].matches(":popover-open")) return true;
          } catch (_) {}
          if (pops[i].classList.contains(":popover-open")) return true;
        }
        return false;
      }

      document.addEventListener("keydown", function (e) {
        if (e.defaultPrevented) return;
        if (document.querySelector("dialog[open]")) return;
        var tag = e.target && e.target.tagName;
        if (tag === "INPUT" || tag === "SELECT" || tag === "TEXTAREA") return;
        if (e.altKey || e.ctrlKey || e.metaKey) return;
        if (e.target && e.target.closest && e.target.closest('[role="toolbar"], [role="tablist"]')) return;
        var inDirSection = Boolean(dirSection && e.target && dirSection.contains(e.target));
        var inTable = Boolean(dirTable && e.target && dirTable.contains(e.target));
        var inWorkbench = Boolean(wbSection && e.target && wbSection.contains(e.target));
        var isRootTarget = !e.target || e.target === document.body || e.target === document.documentElement;
        var inOverlayTrigger = Boolean(e.target && e.target.closest && e.target.closest("[popover], .nav-submenu, .top-header, .report-context-bar"));
        if (e.key === "ArrowLeft") {
          if (inDirSection || inOverlayTrigger || hasOpenMenuOrPopover() || !isWorkbenchInView()) return;
          e.preventDefault();
          stepItem(-1);
        } else if (e.key === "ArrowRight") {
          if (inDirSection || inOverlayTrigger || hasOpenMenuOrPopover() || !isWorkbenchInView()) return;
          e.preventDefault();
          stepItem(1);
        } else if (e.key === "ArrowDown") {
          if (isRootTarget || inOverlayTrigger || (!inTable && !inWorkbench) || hasOpenMenuOrPopover()) return;
          e.preventDefault();
          var list = uiState.activeList;
          var idx = list.findIndex(function (x) { return (x.key || x.name) === uiState.selectedKey; });
          if (idx + 1 < list.length) selectItem(list[idx + 1].key || list[idx + 1].name, true);
        } else if (e.key === "ArrowUp") {
          if (isRootTarget || inOverlayTrigger || (!inTable && !inWorkbench) || hasOpenMenuOrPopover()) return;
          e.preventDefault();
          var listU = uiState.activeList;
          var idxU = listU.findIndex(function (x) { return (x.key || x.name) === uiState.selectedKey; });
          if (idxU - 1 >= 0) selectItem(listU[idxU - 1].key || listU[idxU - 1].name, true);
        } else if (e.key === "Enter" && e.target && e.target.closest && !e.target.closest("button,a")) {
          var rowEl = e.target.closest("#dir-table tbody tr.wb-row");
          if (rowEl && !rowEl.hidden) {
            var rowKey = rowEl.getAttribute("data-item-key");
            if (rowKey) {
              e.preventDefault();
              toggleRowDrawer(rowKey);
            }
          }
        }
      });
    }

    function updateWorkbench() {
      var item = uiState.activeList.find(function (x) { return (x.key || x.name) === uiState.selectedKey; }) || uiState.activeList[0] || null;
      updatePagerControls();

      var nameEl = document.getElementById("wb-name");
      var subEl = document.getElementById("wb-sub");
      var badgeEl = document.getElementById("wb-badge");
      var labelsEl = document.getElementById("wb-labels");
      var kpisEl = document.getElementById("wb-kpis");
      var fnEl = document.getElementById("wb-footnote");

      if (!item) {
        if (nameEl) { nameEl.textContent = "No matching item"; nameEl.title = ""; }
        if (subEl) subEl.textContent = "";
        if (badgeEl) badgeEl.hidden = true;
        if (labelsEl) { labelsEl.hidden = true; labelsEl.innerHTML = ""; }
        if (kpisEl) kpisEl.innerHTML = "";
        if (fnEl) fnEl.innerHTML = "";
        var trajBar = document.getElementById("wb-traj-controls");
        if (trajBar) trajBar.hidden = true;
        var ovBar = document.getElementById("wb-overlay-controls");
        if (ovBar) ovBar.hidden = true;
        var ovSum = document.getElementById("wb-overlay-summary");
        if (ovSum) ovSum.hidden = true;
        if (window.XltComparisonDynamicChart) {
          window.XltComparisonDynamicChart.dispose(document.getElementById("wb-stage"));
        }
        if (echartInst && !echartInst.isDisposed()) echartInst.clear();
        return;
      }

      if (nameEl) { nameEl.textContent = item.name; nameEl.title = item.name; }
      if (subEl) subEl.textContent = (item.sampleUrls && item.sampleUrls[0]) || item.description || "";
      if (badgeEl) {
        var bTxt = item.isAggregate ? "ALL" : (item.method || config.badgeLabel || "");
        if (bTxt) {
          badgeEl.textContent = bTxt;
          badgeEl.hidden = false;
          badgeEl.className = "wb-badge" + (item.method ? " method-" + item.method.toLowerCase() : "");
        } else {
          badgeEl.hidden = true;
        }
      }
      if (labelsEl) {
        if (hasLabels && item.labels && item.labels.length) {
          labelsEl.hidden = false;
          labelsEl.innerHTML = item.labels.map(function (l) {
            return '<span class="label-chip">' + esc(l) + "</span>";
          }).join("");
        } else {
          labelsEl.hidden = true;
          labelsEl.innerHTML = "";
        }
      }

      var st = CMP.getState();
      var rA = (item.runs && item.runs[st.baseIdx]) || {};
      var rB = (item.runs && item.runs[st.targetIdx]) || {};
      var msUnit = config.valueUnit !== undefined ? config.valueUnit : "ms";
      var msFmt = config.valueFmt || fmtInt;

      if (isTrendMode()) {
        var tb = getItemTrendBundle(item);
        if (kpisEl) {
          var tailLabelT = repPctKey ? ("P" + repPctKey) : "Max";
          var tailStatsT = tb.tail;
          var errKpiHtml = "";
          if (showErrors) {
            var errValStr = tb.errTotal !== null ? fmtInt(tb.errTotal) : "—";
            var errPillCls = tb.errLatest > 0 ? "delta-bad" : (tb.errTotal > 0 ? "delta-warn" : "delta-flat");
            var errPillTxt = tb.errLatest !== null ? ("last " + fmtInt(tb.errLatest)) : "total";
            errKpiHtml =
              '<div class="wb-kpi-item">' +
                '<span class="wb-kpi-label">Total Errors</span>' +
                '<span class="wb-kpi-val">' + esc(errValStr) + ' <span class="cmp-delta-pill ' + errPillCls + '">' + esc(errPillTxt) + "</span></span>" +
              "</div>";
          }
          kpisEl.innerHTML =
            renderWbTrendKpi("Latest 1/s", tb.rate, function (n) { return fmtDec(n, 2); }, "") +
            renderWbTrendKpi("Latest Mean", tb.mean, msFmt, msUnit) +
            (tailStatsT ? renderWbTrendKpi("Latest " + tailLabelT, tailStatsT, msFmt, msUnit) : "") +
            errKpiHtml;
        }
        if (fnEl) {
          var unitSuffix = msUnit ? " " + msUnit : "";
          var meanFn = tb.mean.presentCount
            ? ("Min " + msFmt(tb.mean.min) + " · Med " + msFmt(tb.mean.median) + " · Max " + msFmt(tb.mean.max) + unitSuffix)
            : "—";
          var tailFn = tb.tail && tb.tail.presentCount
            ? ("P" + repPctKey + ": Min " + msFmt(tb.tail.min) + " · Med " + msFmt(tb.tail.median) + " · Max " + msFmt(tb.tail.max) + unitSuffix)
            : "—";
          var rateFn = tb.rate.presentCount
            ? ("1/s: Min " + fmtDec(tb.rate.min, 2) + " · Med " + fmtDec(tb.rate.median, 2) + " · Max " + fmtDec(tb.rate.max, 2))
            : "—";
          var relFn = "Coverage: " + tb.presentRuns + "/" + tb.totalRuns + " runs";
          if (showErrors && tb.errTotal !== null) {
            relFn += " · Errors: " + fmtInt(tb.errTotal) + " total (" + tb.errRuns + "/" + tb.totalRuns + " runs)";
          }
          fnEl.innerHTML =
            '<div class="fn-group"><span class="fn-label">Mean Across Runs</span><span class="fn-val">' + esc(meanFn) + "</span></div>" +
            '<div class="fn-group"><span class="fn-label">Tail Latency Range</span><span class="fn-val">' + esc(tailFn) + "</span></div>" +
            '<div class="fn-group"><span class="fn-label">Throughput Range</span><span class="fn-val">' + esc(rateFn) + "</span></div>" +
            '<div class="fn-group"><span class="fn-label">Coverage &amp; Reliability</span><span class="fn-val">' + esc(relFn) + "</span></div>";
        }
        renderWorkbenchChart();
        return;
      }

      if (kpisEl) {
        var dRate = CMP.calcDelta(rA.rate, rB.rate);
        var dMean = CMP.calcDelta(rA.mean, rB.mean);
        var pKey = repPctKey || null;
        var hasItemMedian = rA.median != null || rB.median != null;
        var dTail = pKey
          ? CMP.calcDelta(UI.getPercentile(rA, pKey), UI.getPercentile(rB, pKey))
          : (hasItemMedian ? CMP.calcDelta(rA.median, rB.median) : CMP.calcDelta(rA.max, rB.max));
        var tailLabel = pKey ? ("P" + pKey) : (hasItemMedian ? "Median" : "Max");
        var dErr = showErrors ? CMP.calcDelta(rA.errors, rB.errors) : null;

        kpisEl.innerHTML =
          renderWbKpi("1/s", dRate, function (n) { return fmtDec(n, 2); }, "", "higher") +
          renderWbKpi("Mean", dMean, msFmt, msUnit, polarity) +
          renderWbKpi(tailLabel, dTail, msFmt, msUnit, polarity) +
          (dErr ? renderWbKpi("Errors", dErr, fmtInt, "", "error") : "");
      }

      if (fnEl) {
        var pctSummary = pcts.length
          ? pcts.map(function (p) {
            var pa = UI.getPercentile(rA, p);
            var pb = UI.getPercentile(rB, p);
            return "P" + p + ": " + (pa != null ? msFmt(pa) : "—") + " » " + (pb != null ? msFmt(pb) : "—") + (msUnit ? " " + msUnit : "");
          }).join(" · ")
          : ((rA.median != null || rB.median != null)
            ? ("Median: " + (rA.median != null ? msFmt(rA.median) : "—") + " » " + (rB.median != null ? msFmt(rB.median) : "—") + (msUnit ? " " + msUnit : ""))
            : "—");
        var pctGroupLabel = hasMedian ? "Percentiles &amp; Median" : "Percentiles";

        var spreadSummary = "Min " + (rA.min != null ? msFmt(rA.min) : "—") + " » " + (rB.min != null ? msFmt(rB.min) : "—") +
          " · Max " + (rA.max != null ? msFmt(rA.max) : "—") + " » " + (rB.max != null ? msFmt(rB.max) : "—") + (msUnit ? " " + msUnit : "");

        var rateSummary = "1/h: " + (rA.cph != null ? fmtInt(rA.cph) : "—") + " » " + (rB.cph != null ? fmtInt(rB.cph) : "—");
        if (showCounts && (rA.count != null || rB.count != null)) {
          rateSummary += " · Count: " + (rA.count != null ? fmtInt(rA.count) : "—") + " » " + (rB.count != null ? fmtInt(rB.count) : "—");
        }

        var relSummary = [];
        if (showErrors) relSummary.push("Errors: " + (rA.errors != null ? fmtInt(rA.errors) : "—") + " » " + (rB.errors != null ? fmtInt(rB.errors) : "—"));
        if (hasEvents) relSummary.push("Events: " + (rA.events != null ? fmtInt(rA.events) : "—") + " » " + (rB.events != null ? fmtInt(rB.events) : "—"));
        if (hasApdex && (rA.apdex != null || rB.apdex != null)) relSummary.push("Apdex: " + fmtDec(rA.apdex, 2, "—") + " » " + fmtDec(rB.apdex, 2, "—"));

        fnEl.innerHTML =
          '<div class="fn-group"><span class="fn-label">' + pctGroupLabel + '</span><span class="fn-val">' + esc(pctSummary) + "</span></div>" +
          '<div class="fn-group"><span class="fn-label">Bounds &amp; Spread</span><span class="fn-val">' + esc(spreadSummary) + "</span></div>" +
          '<div class="fn-group"><span class="fn-label">Volume &amp; Throughput</span><span class="fn-val">' + esc(rateSummary) + "</span></div>" +
          '<div class="fn-group"><span class="fn-label">Reliability</span><span class="fn-val">' + esc(relSummary.join(" · ") || "—") + "</span></div>";
      }

      renderWorkbenchChart();
    }

    function renderWbTrendKpi(label, stats, fmtFn, unit) {
      var u = unit ? " " + unit : "";
      var valStr = stats && stats.latest !== null ? (fmtFn(stats.latest) + u) : "—";
      var pillTxt = stats && stats.hasLatest ? (CMP.formatPct(stats.vsMedian) + " vs med") : "missing";
      var pCls = stats ? stats.latestClass : "delta-flat";
      return (
        '<div class="wb-kpi-item">' +
          '<span class="wb-kpi-label">' + esc(label) + "</span>" +
          '<span class="wb-kpi-val">' + esc(valStr) + ' <span class="cmp-delta-pill ' + pCls + '">' + esc(pillTxt) + "</span></span>" +
        "</div>"
      );
    }

    function renderWbKpi(label, delta, fmtFn, unit, pol) {
      var u = unit ? " " + unit : "";
      var valStr = delta.valB !== null ? (fmtFn(delta.valB) + u) : "—";
      var th = CMP.getThresholds ? CMP.getThresholds() : { runtimeRelativePercentage: 5.0, runtimeMinAbsMs: 10, runtimeForceAbsMs: 0, errorsRelativePercentage: 0.0, errorsMinAbs: 1 };
      var dbPct = label === "Errors" ? th.errorsRelativePercentage : th.runtimeRelativePercentage;
      var kpiOpts = label === "Errors"
        ? { minAbs: th.errorsMinAbs }
        : (unit === "ms" ? { minAbs: th.runtimeMinAbsMs, forceAbs: th.runtimeForceAbsMs } : undefined);
      var pCls = CMP.polarityClass(delta, pol, dbPct, kpiOpts);
      return (
        '<div class="wb-kpi-item">' +
          '<span class="wb-kpi-label">' + esc(label) + "</span>" +
          '<span class="wb-kpi-val">' + esc(valStr) + ' <span class="cmp-delta-pill ' + pCls + '">' + esc(CMP.formatPct(delta)) + "</span></span>" +
        "</div>"
      );
    }

    function ensureWbTrajControls(stageDom) {
      var bar = document.getElementById("wb-traj-controls");
      var status = document.getElementById("wb-traj-status");
      if (!bar && stageDom && stageDom.parentNode) {
        bar = document.createElement("div");
        bar.id = "wb-traj-controls";
        bar.className = "cmp-series-bar";
        bar.setAttribute("role", "toolbar");
        bar.setAttribute("focusgroup", "toolbar wrap");
        bar.setAttribute("aria-label", "Trajectory chart series");
        bar.setAttribute("aria-controls", "wb-stage");
        bar.hidden = true;
        stageDom.parentNode.insertBefore(bar, stageDom);
      }
      if (!status && stageDom && stageDom.parentNode) {
        status = document.createElement("span");
        status.id = "wb-traj-status";
        status.className = "sr-only";
        status.setAttribute("role", "status");
        status.setAttribute("aria-live", "polite");
        stageDom.parentNode.insertBefore(status, stageDom);
      }
      return { bar: bar, status: status };
    }

    function ensureWbOverlayControls(stageDom) {
      var bar = document.getElementById("wb-overlay-controls");
      var summary = document.getElementById("wb-overlay-summary");
      var status = document.getElementById("wb-overlay-status");
      if (!bar && stageDom && stageDom.parentNode) {
        bar = document.createElement("div");
        bar.id = "wb-overlay-controls";
        bar.className = "cmp-series-bar";
        bar.setAttribute("role", "toolbar");
        bar.setAttribute("focusgroup", "toolbar wrap");
        bar.setAttribute("aria-label", "Timeline overlay controls");
        bar.setAttribute("aria-controls", "wb-stage");
        bar.hidden = true;
        stageDom.parentNode.insertBefore(bar, stageDom);
      }
      if (!summary && stageDom && stageDom.parentNode) {
        summary = document.createElement("div");
        summary.id = "wb-overlay-summary";
        summary.className = "cmp-ov-summary";
        summary.hidden = true;
        stageDom.parentNode.insertBefore(summary, stageDom);
      }
      if (!status && stageDom && stageDom.parentNode) {
        status = document.createElement("span");
        status.id = "wb-overlay-status";
        status.className = "sr-only";
        status.setAttribute("role", "status");
        status.setAttribute("aria-live", "polite");
        stageDom.parentNode.insertBefore(status, stageDom);
      }
      return { bar: bar, summary: summary, status: status };
    }

    function disposeLocalEchart() {
      if (echartRo) {
        echartRo.disconnect();
        echartRo = null;
      }
      if (echartInst) {
        if (typeof echartInst.isDisposed !== "function" || !echartInst.isDisposed()) {
          echartInst.dispose();
        }
        echartInst = null;
      }
    }

    function renderWorkbenchChart() {
      var dom = document.getElementById("wb-stage");
      if (!dom || typeof window.echarts === "undefined") return;
      var trajEls = ensureWbTrajControls(dom);
      var ovEls = ensureWbOverlayControls(dom);
      if (trajEls.bar && uiState.activeTab !== "trajectory") {
        trajEls.bar.hidden = true;
      }
      if (uiState.activeTab !== "timeline") {
        if (ovEls.bar) ovEls.bar.hidden = true;
        if (ovEls.summary) ovEls.summary.hidden = true;
        if (window.XltComparisonDynamicChart) {
          window.XltComparisonDynamicChart.dispose(dom);
        }
      }

      var item = uiState.activeList.find(function (x) { return (x.key || x.name) === uiState.selectedKey; }) || uiState.activeList[0] || null;
      if (!item) {
        if (trajEls.bar) trajEls.bar.hidden = true;
        if (ovEls.bar) ovEls.bar.hidden = true;
        if (ovEls.summary) ovEls.summary.hidden = true;
        if (window.XltComparisonDynamicChart) window.XltComparisonDynamicChart.dispose(dom);
        if (echartInst && !echartInst.isDisposed()) echartInst.clear();
        return;
      }

      var st = CMP.getState();
      var baseRun = CMP.getBaseRun() || { name: "Baseline" };
      var targetRun = CMP.getTargetRun() || { name: "Target" };
      var rA = (item.runs && item.runs[st.baseIdx]) || {};
      var rB = (item.runs && item.runs[st.targetIdx]) || {};
      var msUnit = config.valueUnit !== undefined ? config.valueUnit : "ms";

      if (uiState.activeTab === "timeline" && window.XltComparisonDynamicChart) {
        disposeLocalEchart();
        window.XltComparisonDynamicChart.renderEntityOverlay(dom, {
          baseIdx: st.baseIdx,
          targetIdx: st.targetIdx,
          baseRun: baseRun,
          targetRun: targetRun,
          seriesKey: item.seriesKey || "",
          shardA: rA.seriesShard || "",
          shardB: rB.seriesShard || "",
          unit: msUnit,
          polarity: polarity,
          toolbarEl: ovEls.bar,
          summaryEl: ovEls.summary,
          statusEl: ovEls.status
        });
        return;
      }

      if (!echartInst || echartInst.isDisposed()) {
        echartInst = window.echarts.init(dom, null, { renderer: "canvas" });
        if (typeof window.ResizeObserver !== "undefined") {
          echartRo = new window.ResizeObserver(function () {
            if (echartInst && !echartInst.isDisposed()) echartInst.resize();
          });
          echartRo.observe(dom);
        }
      }

      var yLabel = msUnit ? "Value [" + msUnit + "]" : "Value";

      var dark = document.documentElement.classList.contains("dark-theme");
      var textDark = dark ? "#e4e4e7" : "#18181b";
      var muted = dark ? "#a1a1aa" : "#666e7a";
      var split = dark ? "#2e2e36" : "#e5e7eb";
      var axisColor = dark ? "#3f3f46" : "#cbd5e1";
      var tipBg = dark ? "rgba(24, 26, 31, 0.96)" : "#fff";
      var tipBorder = dark ? "#393e47" : "#cbd5e1";
      var cBase = dark ? "#60a5fa" : "#244b73";
      var cTarget = dark ? "#fb923c" : "#e07000";
      var cErr = dark ? "#f87171" : "#dc2626";

      if (uiState.activeTab === "profile") {
        var cats = ["Min", "Mean"];
        var valsA = [rA.min != null ? rA.min : null, rA.mean != null ? rA.mean : null];
        var valsB = [rB.min != null ? rB.min : null, rB.mean != null ? rB.mean : null];
        if (!hasP50 && (rA.median != null || rB.median != null)) {
          cats.push("Median");
          valsA.push(rA.median != null ? rA.median : null);
          valsB.push(rB.median != null ? rB.median : null);
        }
        pcts.forEach(function (p) {
          cats.push("P" + p);
          valsA.push(UI.getPercentile(rA, p));
          valsB.push(UI.getPercentile(rB, p));
        });
        cats.push("Max");
        valsA.push(rA.max != null ? rA.max : null);
        valsB.push(rB.max != null ? rB.max : null);

        echartInst.setOption({
          animationDuration: 180,
          textStyle: { fontFamily: CMP.CHART_FONT_FAMILY || '"Roboto Condensed", Roboto, sans-serif' },
          tooltip: { trigger: "axis", backgroundColor: tipBg, borderColor: tipBorder, textStyle: { color: textDark, fontSize: 12 } },
          legend: { type: "scroll", bottom: 4, textStyle: { color: textDark, fontSize: 11 } },
          grid: { left: 68, right: 24, top: 30, bottom: 58 },
          xAxis: { type: "category", data: cats, axisLine: { lineStyle: { color: axisColor } }, axisLabel: { color: muted, fontSize: 11 } },
          yAxis: { type: "value", name: yLabel, nameTextStyle: { color: muted }, axisLabel: { color: muted }, splitLine: { lineStyle: { color: split } } },
          series: [
            { name: "Baseline (A)", type: "bar", barMaxWidth: 26, data: valsA, itemStyle: { color: cBase, borderRadius: [3, 3, 0, 0] } },
            { name: "Target (B)", type: "bar", barMaxWidth: 26, data: valsB, itemStyle: { color: cTarget, borderRadius: [3, 3, 0, 0] } }
          ]
        }, true);
        return;
      }

      if (uiState.activeTab === "network") {
        var socks = [["dns", "DNS"], ["conn", "Connect"], ["send", "Send"], ["busy", "Server Busy"], ["recv", "Receive"], ["ttfb", "TTFB"], ["ttlb", "TTLB"]];
        echartInst.setOption({
          animationDuration: 180,
          textStyle: { fontFamily: CMP.CHART_FONT_FAMILY || '"Roboto Condensed", Roboto, sans-serif' },
          tooltip: { trigger: "axis", backgroundColor: tipBg, borderColor: tipBorder, textStyle: { color: textDark, fontSize: 12 } },
          legend: { bottom: 4, textStyle: { color: textDark, fontSize: 11 } },
          grid: { left: 68, right: 24, top: 24, bottom: 58 },
          xAxis: { type: "category", data: socks.map(function (s) { return s[1]; }), axisLine: { lineStyle: { color: axisColor } }, axisLabel: { color: muted, fontSize: 11 } },
          yAxis: { type: "value", name: "Mean [ms]", nameTextStyle: { color: muted }, axisLabel: { color: muted }, splitLine: { lineStyle: { color: split } } },
          series: [
            { name: "Baseline (A)", type: "bar", barMaxWidth: 26, data: socks.map(function (s) { return rA[s[0]] != null ? rA[s[0]] : null; }), itemStyle: { color: cBase, borderRadius: [3, 3, 0, 0] } },
            { name: "Target (B)", type: "bar", barMaxWidth: 26, data: socks.map(function (s) { return rB[s[0]] != null ? rB[s[0]] : null; }), itemStyle: { color: cTarget, borderRadius: [3, 3, 0, 0] } }
          ]
        }, true);
        return;
      }

      var runLabels = runs.map(function (r, i) {
        var tag = (i === st.baseIdx && i === st.targetIdx) ? " [A/B]"
          : (i === st.baseIdx ? " [A]" : (i === st.targetIdx ? " [B]" : ""));
        return "#" + (i + 1) + " " + (r.name || ("Run " + (i + 1))) + tag;
      });
      var runAxisLabels = runs.map(function (_, i) {
        return "#" + (i + 1);
      });

      if (uiState.activeTab === "throughput") {
        var rates = runs.map(function (_, i) { var rm = item.runs && item.runs[i]; return rm && rm.rate != null ? rm.rate : null; });
        var errs = runs.map(function (_, i) { var rm = item.runs && item.runs[i]; return rm && rm.errors != null ? rm.errors : null; });
        var tSeries = [{ name: "Throughput (1/s)", type: "bar", barMaxWidth: 32, data: rates, itemStyle: { color: cBase, borderRadius: [3, 3, 0, 0] } }];
        if (showErrors && errs.some(function (v) { return v !== null; })) {
          tSeries.push({ name: "Errors", type: "line", yAxisIndex: 1, data: errs, symbolSize: 7, lineStyle: { color: cErr, width: 2 }, itemStyle: { color: cErr } });
        }
        echartInst.setOption({
          animationDuration: 180,
          textStyle: { fontFamily: CMP.CHART_FONT_FAMILY || '"Roboto Condensed", Roboto, sans-serif' },
          tooltip: {
            trigger: "axis",
            backgroundColor: tipBg,
            borderColor: tipBorder,
            textStyle: { color: textDark, fontSize: 12 },
            formatter: function (params) {
              if (!params || !params.length) return "";
              var idx = params[0].dataIndex;
              var html = '<div style="font-weight:700;margin-bottom:4px">' + esc(runLabels[idx] || params[0].axisValue || "") + "</div>";
              params.forEach(function (p) {
                var valTxt = "—";
                if (p.value !== null && p.value !== undefined) {
                  valTxt = p.seriesName.indexOf("Throughput") === 0 ? (fmtDec(p.value, 2) + " /s") : fmtInt(p.value);
                }
                html +=
                  '<div style="display:flex;align-items:center;justify-content:space-between;gap:14px;font-variant-numeric:tabular-nums">' +
                    "<span>" + p.marker + " " + esc(p.seriesName) + "</span>" +
                    "<strong>" + esc(valTxt) + "</strong>" +
                  "</div>";
              });
              return html;
            }
          },
          legend: { bottom: 4, textStyle: { color: textDark, fontSize: 11 } },
          grid: { left: 64, right: 56, top: 24, bottom: 58 },
          xAxis: { type: "category", data: runAxisLabels, axisLine: { lineStyle: { color: axisColor } }, axisLabel: { color: muted, fontSize: 11 } },
          yAxis: [
            { type: "value", name: "Rate [1/s]", nameTextStyle: { color: muted }, axisLabel: { color: muted }, splitLine: { lineStyle: { color: split } } },
            { type: "value", name: "Errors", show: tSeries.length > 1, nameTextStyle: { color: cErr }, axisLabel: { color: cErr }, splitLine: { show: false } }
          ],
          series: tSeries
        }, true);
        return;
      }

      // Run Trajectory across all runs (with selectable percentiles, Mean, Min-Max, 1/s, Errors, Events)
      var msFmt = config.valueFmt || fmtInt;
      var runMetrics = runs.map(function (_, i) {
        return item.runs && item.runs[i] ? item.runs[i] : null;
      });
      var traj = CMP.buildTrajectoryConfig({
        runs: runs,
        runMetrics: runMetrics,
        pcts: pcts,
        baseIdx: st.baseIdx,
        targetIdx: st.targetIdx,
        dark: dark,
        valueUnit: msUnit,
        valueFmt: msFmt,
        showErrors: showErrors,
        showEvents: hasEvents,
        useHeadline: false
      });

      if (trajEls.bar && CMP.renderTrajectoryToolbar) {
        CMP.renderTrajectoryToolbar(trajEls.bar, traj.seriesDefs, {
          statusEl: trajEls.status,
          onChange: renderWorkbenchChart
        });
      }

      echartInst.setOption(traj.echartOption, true);
    }
  }

  window.XltComparisonWorkbench = { init: init };
})();
