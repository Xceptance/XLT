# Modern XLT Reporting Engine: Single-Run, Comparison & Trend Analytics

XLT provides a modernized, 100% offline HTML/JS reporting architecture alongside the classic XSLT 1.0 pipeline across both multi-run comparisons and single-run load test reports:

1. **Modernized Single-Run Load Report (`config/testreport-modern/`)**: Replaces static XSLT table pages with a high-density client-side architecture featuring a **Top Sticky Chart Workbench + Full Directory Table + Below-Table Continuous Chart Stream** ("Split Inspector without Split"), paired with upgraded high-resolution HiDPI charts, adaptive dot/density rendering, automatic split outlier axes, interactive ECharts 6 zoom, unified error forensics, and a filterable Load Profile table.
2. **Unified Comparison & Trend Report (`config/comparison-modern/`)**: Combines the separate **Diff Report** (2 runs) and **Trend Report** ($N$ runs) modern UIs into a single data-driven dashboard with baseline/target selection (`A` vs `B`), 5 Hero KPI delta cards, an interactive **Multi-Run Progression Timeline**, **Apache ECharts 6** quantile/comparison visualizations, and automated **Notable Shifts ("Top Movers")** detection.

Both report types open directly via `file:///` in any browser with zero network calls and no web server, and coexist non-destructively with classic XSLT templates (`ui = modern` by default, switchable to `classic`).

---

## 1. Motivation & Core Principles

Traditional comparison and single-run HTML reports required paging across separate files or manually scanning wide tables to answer basic engineering questions (*"Did performance improve or degrade vs. baseline?"* or *"Which endpoints had spikes, errors, or tail inflation over time?"*).

The modern reporting architecture is built around four principles:

1. **Unified Diff & Trend ($N \ge 2$)**: Comparing 2 runs (`create_diff_report.sh`) is handled by the same modern UI as comparing $N$ runs (`create_trend_report.sh`), switching seamlessly into Multi-Run Trend mode when $N \ge 3$.
2. **Executive-First Hierarchy + Deep Drill-Down**: Overview dashboards surface key KPIs, scorecards, progression charts, and top hotspots first, then link cleanly into sortable/filterable tier detail pages.
3. **100% Offline & Portable**: Requires no web server, external CDN, or APIs. All fonts (Roboto / Roboto Condensed / Roboto Mono), Apache ECharts 6, and report data (`js/*-data.js`) are bundled locally so reports work directly from disk via `file:///`.
4. **Preserving Visual Ground Truth**: Temporal charts are never hidden behind clicks or pagination; they remain visible at full width alongside fast, all-at-once client-side sorting and filtering across 1,000+ endpoints.

---

# Part I: Unified Modern Comparison & Trend Reporting (`config/comparison-modern/`)

## 2. Comparison Architecture & Overview Dashboard

When `com.xceptance.xlt.diffreportgenerator.ui` or `com.xceptance.xlt.trendreportgenerator.ui` is set to `modern` (default), [`ModernComparisonReportGenerator`](../../src/main/java/com/xceptance/xlt/report/modern/ModernComparisonReportGenerator.java) generates a 12-page multi-view comparison site using templates in [`config/comparison-modern/`](../../config/comparison-modern):

- **Baseline & Target Selection**:
  - Defaults Baseline (`A`) to the first run and Target (`B`) to the last run, with live switching via header selectors or the interactive timeline.
- **Run Sanity Summary (`#sec-runs-compare`)**:
  - Side-by-side Baseline vs. Target metadata (start time, duration, configured users, transaction count/rate, HTTP hits, received bytes, transaction errors, and Scorecard verdict pill when present).
- **Multi-Run Progression Timeline ($N \ge 3$, `#sec-trend`)**:
  - Displays all indexed runs on an interactive strip: click any run to set **Target (B)**, or <kbd>Shift</kbd>+Click to set **Baseline (A)**.
  - Interactive ECharts 6 trajectory chart with selectable tier (`Transactions`, `Actions`, `Requests`) and toolbar-toggleable metric series (`chart-trend-trajectory`).
- **5 Hero KPI Delta Cards (`#sec-kpis`, `.kpi-grid-5`)**:
  1. **Transaction Rate** (`tx/s` and `tx/h`)
  2. **Transaction Mean** (`ms`, absolute delta, Median)
  3. **Transaction Tail Percentile** (dynamic across configured percentiles, e.g., `P95` with `P50`/`P99`, falling back to `Transaction Median` when percentiles are disabled)
  4. **Request Throughput** (`req/s`, mean, representative percentile)
  5. **Transaction Errors** (`err`, paired with Events or Request Errors)
- **Side-by-Side ECharts 6 Comparisons (`#sec-charts`)**:
  - **Latency Distribution (A vs B)**: Quantile overlay across Transactions, Actions, or Requests.
  - **Top Scenario Mean Runtime (A vs B)**: Slowest scenarios compared side by side.
- **Notable Shifts / Top Movers (`#sec-movers`)**:
  - **Largest Latency Increases & Error Spikes** vs. **Largest Speedups & Error Drops**, filterable across `All`, `Transactions`, `Actions`, and `Requests`.
- **Detail Views & Theme Support**:
  - Dedicated comparison pages for `transactions.html`, `actions.html`, `requests.html`, `network.html`, `errors.html`, `events.html`, `configuration.html`, `custom-timers.html`, `custom-values.html`, `page-load-timings.html`, and `web-vitals.html`, with synchronized Light/Dark theme support and baseline-vs-target delta badges.
- **Source Report Links (`linkToReports`)**:
  - Relative `reportHref` metadata back to individual single-run load reports is **disabled by default** (`false`) so archived or separately hosted comparison reports contain no broken references; enable via properties or `-linkToReports yes` (rendered in classic XSLT; modern comparison UI link rendering is currently deferred).

### Packaging & Regeneration
To avoid `file:///` CORS blocks and avoid monolithic script parsing, comparison data is emitted into split per-page bundles: `js/report-meta.js` (`window.XLT_META`), `js/overview-data.js`, `js/transactions-data.js`, `js/actions-data.js`, `js/requests-data.js`, `js/custom-timers-data.js`, `js/custom-values-data.js`, `js/page-load-timings-data.js`, `js/web-vitals-data.js`, `js/errors-data.js`, `js/events-data.js`, `js/network-data.js`, and `js/config-data.js`.

Both `bin/create_diff_report.sh` (`.cmd`) and `bin/create_trend_report.sh` (`.cmd`) keep full CLI compatibility (including `-Dkey=value` property overrides), and `bin/update_report_ui.sh` (`.cmd`) refreshes existing `diffreport.xml`, `trendreport.xml`, or `comparison-runs.json.gz` directories in place.

---

# Part II: Modernized Single-Run Reporting & Requests Temporal Analytics

While comparison reporting answers *"what changed between runs"*, single-run reporting answers: **"how did the system behave over time during this specific test?"** In tests with 1,000+ endpoints, engineers need full temporal resolution alongside instant multi-column sorting and filtering.

## 3. Core Design Philosophy: Visual Ground Truth & Full Rendering

1. **Behavior Over Time**: Summary averages hide GC pauses, thread-pool plateaus, and warm-up transients. Temporal charts stay visible on page without accordion clicks.
2. **Load All Rows Simultaneously**: Directory tables render all endpoints at once (`Load All`) instead of paginating, allowing global sorts (such as slowest P95 or highest `1/h`) and boolean filtering across the entire dataset with `DocumentFragment` DOM reordering and zero lag.
3. **Hourly Throughput (`1/h`) First-Class**: Surfaces `countPerHour` alongside `1/s` in both headline workbench metrics and sortable table columns.

---

## 4. Three-Zone Workbench Architecture

The 7 workbench pages (`transactions.html`, `actions.html`, `requests.html`, `page-load-timings.html`, `custom-timers.html`, `custom-values.html`, and `agents.html`) share a three-zone vertical layout driven by [`workbench.js`](../../config/testreport-modern/js/workbench.js):

1. **Top Sticky Chart Workbench (`#workbench-section` inside `.workbench-scope`)**:
   - Stays pinned while inspecting table rows inside `.workbench-scope`, then unsticks when scrolling into the chart stream below.
   - Multi-tab chart switching (`Overview`, `Moving Averages`, `Count/s`, `Dynamic Overview` powered by ECharts 6 reading `charts/*/*.json` over HTTP or `charts/*/*.js` callback wrappers over `file:///`, plus `Summary`/`Resource Usage` tabs on `agents.html`).
   - Headline KPI strip, URL-synced state (`?item=...&tab=...&tview=...&q=...&sort=...&view=...`), and high-resolution chart lightbox.
2. **High-Density Directory Table (`#directory-section`)**:
   - Dedicated `Method` (on `requests.html`) and `Labels` (hidden when unused) columns keep timer names aligned cleanly.
   - **24-Bucket `Trend` Sparkline**: [`ModernReportGenerator.SPARKLINE_BUCKETS`](../../src/main/java/com/xceptance/xlt/report/modern/ModernReportGenerator.java#L77) downsamples each item's time-series JSON into 24 equal time slices across the test run. Clicking anywhere else on a table row marks the row and updates only the upper workbench chart; clicking the `Trend` sparkline marks the row, updates the upper workbench chart, and scrolls smoothly to the matching chart card in `#stream-section` below (materializing lazy batches on demand).
   - Zero-scroll keyboard/button chart paging (`◀ Prev` / `Next ▶` / `←` / `→`), table row navigation (`↑` / `↓`), inline expandable diagnostic drawers (`Enter` or `▸`), and Copy-as-Markdown export ([`table-copy-markdown.js`](../../config/testreport-modern/js/table-copy-markdown.js)).
   - Rigid 3-column workbench header Grid keeps the center pager stationary across items (`grid-template-columns: minmax(220px, 1fr) 244px minmax(360px, 1.5fr); gap: 14px;` in [`style.css`](../../config/testreport-modern/css/style.css#L1095)).
3. **Below-Table Continuous Chart Stream (`#stream-section`)**:
   - Single-column stream ordered by the active table sort and filter, progressively rendered in batches of 24 cards via `IntersectionObserver` (`rootMargin: "800px"`) with `Load Next 24` / `Load All Remaining` controls and CSS `content-visibility: auto`.
   - Sticky stream bar provides global **`Switch Charts:`** tab controls (`data-stream-tab`) and an icon-only back-to-table jump button.

```
+----------------------------------------------------------------------------------------+
| .workbench-scope                                                                       |
| +------------------------------------------------------------------------------------+ |
| | 1. Top Sticky Chart Workbench (#workbench-section)                                 | |
| | [Badge] [Timer / Endpoint Name...........]  [◀ Prev] Item 8 of 1,065 [Next ▶]      | |
| | 1/h: 253,809 /h  |  1/s: 70.5 /s  |  Mean: 215 ms  |  P95: 270 ms  | [▲ Hide Chart] | |
| |------------------------------------------------------------------------------------| |
| | [Overview] [Moving Averages] [Count/s] [Dynamic Overview (Zoom)]                   | |
| |         +----------------------------------------------------------------+         | |
| |         |         High-Resolution Temporal Chart (WebP / ECharts)        |         | |
| |         +----------------------------------------------------------------+         | |
| +====================================================================================+ |
| | 2. Directory Table (#directory-section)                                            | |
| | [📌 Top Workbench] [📊 Continuous Stream] [📋 Copy as Markdown]      [🔎 Filter]   | |
| | Label Chips (shown when <labels> exist): [All] [checkout] [guest] ...              | |
| | # | Method | Labels | Name                 | Trend | Count | 1/s | 1/h | Mean ...  | |
| |---+--------+--------+----------------------+-------+-------+-----+-----+-----------| |
| | Σ | ALL    | —      | All Requests         | ────/ | 19.2M | 5335|19.2M| 226.6 ms  | |
| | 1 | GET    | [cart] | ClickCategory_CA ... | ──∧─  | 1.36M | 379 |1.36M| 194.2 ms  | |
| +------------------------------------------------------------------------------------+ |
+----------------------------------------------------------------------------------------+
| 3. Continuous Chart Stream (#stream-section — full-width single-column below table)    |
| Sticky Stream Bar: Switch Charts: [Overview] [Moving Averages] [Count/s]        [⬆]    |
| +------------------------------------------------------------------------------------+ |
| | #1 [ALL] All Requests                             [Overview][Moving Avg][Count/s]  | |
| | 1/h: 19,205,520   1/s: 5,334.87   Mean: 226.6 ms   P95: 380 ms   Errors: 2        | |
| |         +----------------------------------------------------------------+         | |
| |         |                 Full-Width 900px Chart (WebP)                  |         | |
| |         +----------------------------------------------------------------+         | |
| +------------------------------------------------------------------------------------+ |
| (Progressive batches of 24 cards via IntersectionObserver + Load Next 24 / Load All)   |
+----------------------------------------------------------------------------------------+
```

---

## 5. Overview Dashboard, Specialized Pages & Chart Engine

### A. Overview Dashboard (`index.html` / `overview-page.js`)
- **Scorecard Verdict Banner (`#sec-verdict`)**: Shown when `scorecard.xml` exists (`PASSED`, `FAILED`, `ERROR`), linking to `scorecard.html`.
- **Test Rating (`#sec-rating`) & Comments (`#sec-comment`)**: Renders `<configuration><rating>` (`score`, `summary`, `evaluation`) and `<configuration><comments>` cleanly (supporting plain text, HTML lists, `.xtc-comment` / `.xtc_comment` blocks, and `<div class="markdown">` output without duplicating comments into the red header).
- **4 Executive KPI Cards (`#sec-kpis`)**: Completed Transactions, Request Runtime Mean, Errors, and Data Transferred.
- **2×2 Telemetry Charts (`#sec-charts`)**: Concurrent Users (annotated with measured peak **`Max: <N> Users`** from `<general><maxConcurrentUsers>`), Requests per Second, Request Runtime, and Transaction Errors (`TransactionErrors.webp` with cumulative `Total Errors` overlay matching timer charts).
- **3-Column Hotspot Triage (`#sec-hotspots`)**: Top Transactions, Root Cause Diagnostics, and Agents summary.
- **Unified Scenario Load Profile Table (`#load-profile-table` & `configuration.html#profile-config-table`)**:
  - Rendered on both `index.html` and `configuration.html` by shared helper [`UI.renderLoadProfileTable`](../../config/testreport-modern/js/report-utils.js) with 10 core columns (`#`, `Name`, `Users`, `User Share`, `Iterations`, `Arrival Rate (1/h)`, `Arrival Share`, `Ramp-Up`, `Measurement`, and `Think Time`) plus dynamic `Initial Delay`, `Warm-Up`, and `Shutdown` columns when configured, proportional share bars, and filter DSL (`Space` = AND, `|` = OR, `-term` = exclude, `Esc` to clear).
- **Cross-Tier Performance Summary Matrix (`#perf-summary-table`)**: Throughput, Errors/Events, Runtime Stats, and dynamic percentile columns across all tiers.

### B. Error Forensics & Configurable Stack-Trace Highlighting (`errors.html` / `errors-page.js`)
- **Unified Error Overview + Incident Forensics**: Overview tables for Transaction/Action/Request errors with multi-select checkbox signature filtering, inline per-row error progression charts, Result Browser dump links (`resultBrowsers/<dir>/index.html`), copy/expand traces, and jump-to-incident navigation.
- **Configurable Stack Trace Frame Highlighting**: `errors-page.js` evaluates [`errors.stackTraces.highlight.include`](../../config/reportgenerator.properties#L141) first (what to highlight) and then [`errors.stackTraces.highlight.exclude`](../../config/reportgenerator.properties#L142) (what not to highlight) using module-stripped Java package/class prefixes (with optional trailing `*` wildcard, trailing `.`, or `.`/`$`/exact boundaries). By default, all stack frames are candidates and JDK, JUnit, HtmlUnit, and XLT base internals (`org.junit`, `java`, `javax`, `jdk`, `sun`, `com.sun`, `org.htmlunit`, `com.xceptance.xlt.api.actions.Abstract*`, `com.xceptance.xlt.engine`) remain visually secondary.

### C. Specialized Non-Workbench Pages
- **`slowest-requests.html`**: Displays slowest individual request traces with full network timings (`dns`, `conn`, `send`, `ttfb`, `recv`), IPs, and baseline request comparison.
- **`events.html`**: Grouped event messages with category chips, `hidden="until-found"` expandable cards (`beforematch`), and DSL + count filtering (`count > 10`).
- **`network.html`**: Response codes, HTTP methods, content types, hosts, and agent/target IPs.
- **`web-vitals.html`**: Dedicated Core Web Vitals breakdown (`LCP`, `CLS`, `INP`/`FID`, `FCP`, `TTFB`) driven by `web-vitals-page.js`.
- **`external.html` & `configuration.html` & `scorecard.html`**: External metrics (`external-page.js`), suite configuration/load profile/properties/`jvmargs.cfg`/environment (`config-page.js`), and Scorecard rule evaluation (`scorecard-page.js`).

### D. Cross-Page UX & Accessibility
- **Unified Filter Engine (`UI.matchesFilter`)**: Standard XLT text DSL (`Space` = AND, `|` = OR, `-term` = exclude, case-insensitive, ignoring empty `|` branches) on all filter boxes; metric-backed views (`workbench.js`, `errors-page.js`, `events-page.js`, `slowest-requests-page.js`, `web-vitals-page.js`, `scorecard-page.js`, `comparison-workbench.js`, `comparison-pages.js`) additionally support boolean (`has errors`, `no errors`, `has events`) and numeric predicates (`count > 100`, `< 500 ms`, `p95 > 10,000`).
- **Accessible `(i)` Toggletips**: Consistent `popover="hint"` + `interestfor` info popovers via `UI.renderInfoTip` / `UI.initInfoTips`.
- **Light & Dark Themes**: Toggleable via `theme.js`, including dark-mode-aware ECharts and trace highlights, plus optional `com.xceptance.xtc.*` run metadata in the header.

### E. Modern Chart Engine (`JFreeChartUtils` + `ModernDotsRenderer`)
When generating charts in `modern` UI mode, XLT renders higher-clarity WebP charts with bundled Roboto fonts:
- **900×400 default dimensions in modern mode** (`charts.width = 900`, `charts.modern.height = 400`; classic keeps `charts.height = 300`) rendered at **2.0× HiDPI** (`charts.scaleFactor = 2.0`, generating crisp `1800×800` images) and WebP compression `0.5` (`charts.modern.compressionFactor = 0.5`; classic keeps `charts.compressionFactor = 0.0`).
- **Moving Multi-Percentile Curves**: Renders `P95` and `P99` curves by default (`charts.runtimePercentile = 95, 99`), with the highest configured percentile anchoring auto-split scaling.
- **Crowding-Adaptive Scatter Dots vs. 2D Density**: Supports `charts.valueDisplay = dots` (default, crisp antialiased scatter dots with adaptive alpha/outline contrast for outliers via [`ModernDotsRenderer`](../../src/main/java/com/xceptance/xlt/report/util/ModernDotsRenderer.java)) or `density` (2D quantile heatmap / P25–P75 IQR band + highlighted outlier dots).
- **Automatic Linear/Log Outlier Split Axis**: [`charts.autoSplitOutliers`](../../config/reportgenerator.properties#L185) (`true` / ratio `2.5` by default) keeps the core runtime distribution linear while compressing extreme outliers into an upper logarithmic lane separated by a soft paper tear when the max-to-percentile ratio exceeds the threshold (ignored in classic mode, logarithmic scale, or when capping is active).
- **Error Total Overlays**: Both overview (`TransactionErrors.webp`) and detailed timer/error charts include a cumulative `Total Errors` step overlay on the error axis.

---

# Part III: Architecture, Data Bundles & Configuration Reference

## 6. Template Layouts & Coexistence with Classic XSLT

Classic XSLT templates in [`config/testreport/`](../../config/testreport), [`config/xsl/loadreport/`](../../config/xsl/loadreport), [`config/xsl/diffreport/`](../../config/xsl/diffreport), and [`config/xsl/trendreport/`](../../config/xsl/trendreport) remain untouched alongside the modern static directories:

- **Single-Run Modern Templates — [`config/testreport-modern/`](../../config/testreport-modern)**:
  - **16 HTML pages**: `index.html`, `transactions.html`, `actions.html`, `requests.html`, `slowest-requests.html`, `custom-timers.html`, `custom-values.html`, `page-load-timings.html`, `web-vitals.html`, `agents.html`, `errors.html`, `events.html`, `network.html`, `external.html`, `configuration.html`, `scorecard.html`.
  - **Assets**: `css/style.css`, `fonts/` (9 `.woff2` Roboto / Roboto Condensed / Roboto Mono subsets), `images/` (light/dark SVG logos, favicon SVG/PNG, caret icons).
  - **Client scripts (`js/`)**: `theme.js`, `page-loader.js`, `report-utils.js`, `nav.js`, `workbench.js`, `chart-lightbox.js`, `dynamic-chart.js`, `table-copy-markdown.js`, `echarts-6.0.0.min.js`, and dedicated page controllers (`overview-page.js`, `errors-page.js`, `events-page.js`, `slowest-requests-page.js`, `network-page.js`, `config-page.js`, `external-page.js`, `scorecard-page.js`, `web-vitals-page.js`).
- **Comparison & Trend Modern Templates — [`config/comparison-modern/`](../../config/comparison-modern)**:
  - **12 HTML pages**: `index.html`, `transactions.html`, `actions.html`, `requests.html`, `network.html`, `errors.html`, `events.html`, `configuration.html`, `custom-timers.html`, `custom-values.html`, `page-load-timings.html`, `web-vitals.html`, together with `css/comparison.css` and comparison controllers (`comparison-nav.js`, `comparison-overview.js`, `comparison-pages.js`, `comparison-workbench.js`). Shared `css/style.css`, `fonts/`, `images/`, and `js/{theme.js, page-loader.js, report-utils.js, table-copy-markdown.js, echarts-6.0.0.min.js}` are copied automatically from `config/testreport-modern/` into the generated comparison directory.

---

## 7. Generation Pipeline & Standalone UI Regeneration

### A. Single-Run Pipeline (`ReportGenerator.java` + `ModernReportGenerator.java`)
[`ModernReportGenerator`](../../src/main/java/com/xceptance/xlt/report/modern/ModernReportGenerator.java) decouples report rendering from internal `DataProcessor` state by reading `<outputDir>/testreport.xml`, optional `<outputDir>/scorecard.xml`, and `<outputDir>/charts/*/*.json`:

1. **Stages 1–3**: Log parsing $\rightarrow$ `testreport.xml` + `charts/*.webp` + `charts/*/*.json` + `csv/` $\rightarrow$ optional `scorecard.xml`.
2. **Stage 4 (`transformReport` / `transformScorecard`)**:
   - If `ui == classic`: executes existing XSLT 1.0 transformations.
   - If `ui == modern`:
     1. Calls `copyTemplateResources(modernResourcesDir, outputDir, scorecardPresent)` (omitting `scorecard.html` if `scorecard.xml` is absent).
     2. Calls `generateReportBundles(outputDir)` to write `js/report-meta.js` and all `js/*-data.js` bundles (passing `pdfReportEnabled` so `pdfReportGenerated` is set even before `createPdfReport` writes `load-report.pdf`).
     3. Preserves non-HTML auxiliary transformations (notably `ai-data.md`).
     4. PDF export (`-pdf` / `load-report.pdf`) stays UI-independent: [`PdfReportGenerator`](../../src/main/java/com/xceptance/xlt/report/pdf/PdfReportGenerator.java) resolves `config/testreport/css/pdf.css` directly from the XLT configuration directory without copying CSS into `outputDir`, and `nav.js` surfaces a `PDF Report ↗` link under `More ▾` when `pdfReportGenerated` is `true`.
   - [`ReportGenerator.updateScorecard()`](../../src/main/java/com/xceptance/xlt/report/ReportGenerator.java#L868) auto-detects the existing report UI in `outputDir` (`js/report-meta.js` → modern via `ModernReportGenerator.updateScorecardBundles(...)`, `css/default.css` → classic XSLT, otherwise falls back to `config.isModernUi()`) and preserves existing `load-report.pdf` links in both modes.

### B. Standalone UI Regeneration (`bin/update_report_ui.sh` / `.cmd`)
[`UpdateReportUiMain`](../../src/main/java/com/xceptance/xlt/report/UpdateReportUiMain.java) updates templates and regenerates all `js/*.js` bundles in ~1 second from an existing report directory without re-reading raw `timers.csv` logs:

- Detects `testreport.xml` (single-run), `diffreport.xml`, `trendreport.xml`, or `comparison-runs.json.gz` (and generates any missing `charts/*/*.js` wrappers for offline `file:///` dynamic charts).
- Supports `-linkToReports yes|no` and `-Dproperty=value` overrides.

---

## 8. Single-Run JS Data Bundles & Schema Contract

All data is written to `js/report-meta.js` (`window.XLT_META`) plus per-page scripts loaded via `<script src="...">`:

| Script File | Global Variable | Consumed By | Source XML / Artifacts |
| :--- | :--- | :--- | :--- |
| `js/report-meta.js` | `window.XLT_META` | All 16 `.html` pages (`nav.js`, page scripts) | `<general>`, `<summary>`, `<configuration>`, `<testReportConfig>`, counts, `scorecard.xml` summary |
| `js/overview-data.js` | `window.XLT_OVERVIEW` | `index.html` (`overview-page.js`) | `<general>`, `<rating>`, `<comments>`, `<summary>`, `<loadProfile>`, `<transactions>`, `<errors>`, `<responseCodes>` |
| `js/transactions-data.js` | `window.XLT_TRANSACTIONS` | `transactions.html` (`workbench.js`) | `<transactions>`, `<summary>/transactions`, `charts/transactions/*.json` |
| `js/actions-data.js` | `window.XLT_ACTIONS` | `actions.html` (`workbench.js`) | `<actions>`, `<summary>/actions`, `charts/actions/*.json` |
| `js/requests-data.js` | `window.XLT_REQUESTS` | `requests.html` (`workbench.js`) | `<requests>`, `<summary>/requests`, `charts/requests/*.json` |
| `js/slowest-requests-data.js` | `window.XLT_SLOWEST_REQUESTS` | `slowest-requests.html` (`slowest-requests-page.js`) | `<slowestRequests>`, baseline lookup from `<requests>` |
| `js/custom-timers-data.js` | `window.XLT_CUSTOM_TIMERS` | `custom-timers.html` (`workbench.js`) | `<customTimers>`, `<summary>/customTimers`, `charts/custom/*.json` |
| `js/custom-values-data.js` | `window.XLT_CUSTOM_VALUES` | `custom-values.html` (`workbench.js`) | `<customValues>`, `<customLogs>` |
| `js/page-load-timings-data.js` | `window.XLT_PAGE_LOAD_TIMINGS` | `page-load-timings.html` (`workbench.js`) | `<pageLoadTimings>`, `<summary>/pageLoadTimings`, `charts/pageLoadTimings/*.json` |
| `js/web-vitals-data.js` | `window.XLT_WEB_VITALS` | `web-vitals.html` (`web-vitals-page.js`) | `<webVitalsList>` |
| `js/agents-data.js` | `window.XLT_AGENTS` | `agents.html` (`workbench.js`) | `<agents>`, `charts/agents/*.webp` |
| `js/errors-data.js` | `window.XLT_ERRORS` | `errors.html` (`errors-page.js`) | `<errors>` |
| `js/events-data.js` | `window.XLT_EVENTS` | `events.html` (`events-page.js`) | `<events>` |
| `js/network-data.js` | `window.XLT_NETWORK` | `network.html` (`network-page.js`) | `<summary>`, `<responseCodes>`, `<requestMethods>`, `<contentTypes>`, `<hosts>`, `<ips>` |
| `js/external-data.js` | `window.XLT_EXTERNAL` | `external.html` (`external-page.js`) | `<genericReport>` (direct children of `<testreport>`, plus optional `<external>` wrapper) |
| `js/config-data.js` | `window.XLT_CONFIG` | `configuration.html` (`config-page.js`) | `<configuration>`, `<loadProfile>`, `version`, `reportGeneratorConfiguration` |
| `js/scorecard-data.js` | `window.XLT_SCORECARD` | `scorecard.html` (`scorecard-page.js`) | `scorecard.xml` (written only when Scorecard exists) |

### `window.XLT_META` Contract (`js/report-meta.js`)

```js
window.XLT_META = {
  productName: "Xceptance LoadTest",
  productVersion: "10.0.0",
  productUrl: "https://www.xceptance.com/en/xlt/",
  xltVersion: "10.0.0",
  projectName: "Posters Store",
  loadTestName: "Load Test #15",
  xtc: {
    organization: "xc",
    project: "posters",
    loadTestId: "15",
    resultId: "123",
    reportId: "456"
  },
  comments: ["50% load"],
  startTime: "2026-08-31 15:44:46 UTC",
  endTime: "2026-08-31 16:44:48 UTC",
  startTimeMs: 1788191086000,
  endTimeMs: 1788194688000,
  durationMs: 3602000,
  durationDisplay: "01:00:02",
  chartsGenerated: true,
  agentChartsGenerated: true,
  aiDataGenerated: true,
  pdfReportGenerated: false,
  linkToResultBrowser: false,
  counts: {
    transactions: 29,
    actions: 160,
    requests: 1065,
    slowestRequests: 500,
    customTimers: 2,
    customValues: 79,
    customLogs: 0,
    pageLoadTimings: 0,
    webVitals: 0,
    agents: 15,
    errors: 8,
    requestErrors: 3,
    actionErrors: 8,
    transactionErrors: 8,
    events: 11667,
    properties: 214,
    hosts: 4,
    ips: 6,
    externalCharts: 0
  },
  scorecard: {
    present: true,
    result: "FAILED", // "PASSED" | "FAILED" | "ERROR"
    points: 60,
    maxPoints: 100,
    pointsPercentage: 60.0
  },
  testReportConfig: {
    runtimePercentiles: ["50", "95", "99"],
    runtimeIntervals: [
      { from: 0, to: 1000 },
      { from: 1000, to: 3000 },
      { from: 3000, to: 5000 },
      { from: 5000, to: null }
    ],
    requestTableColorization: [
      {
        groupName: "default",
        rules: [
          { id: "mean", type: "mean", from: 250, target: 500, to: 1000 },
          { id: "p95", type: "percentile", from: 500, target: 1000, to: 2000 }
        ]
      }
    ],
    stackTraceHighlight: {
      include: [],
      exclude: [
        "org.junit", "java", "javax", "jdk", "sun", "com.sun",
        "org.htmlunit", "com.xceptance.xlt.api.actions.Abstract*",
        "com.xceptance.xlt.engine"
      ]
    }
  },
  reportGeneratorConfig: {
    timeZoneLabel: "UTC",
    timeZoneOffset: 0,
    slowestRequestsTotal: 500,
    slowestRequestsPerBucket: 20,
    slowestRequestsMinRuntime: 3000,
    slowestRequestsMaxRuntime: 600000,
    dynamicChartsEnabled: true
  }
};
```

> [!NOTE]
> `xtc` is omitted when `com.xceptance.xtc.organization` is not configured. `stackTraceHighlight` is omitted when reading older `testreport.xml` files without `<stackTraceHighlightInclude>`/`<stackTraceHighlightExclude>`, causing `errors-page.js` to fall back cleanly to built-in defaults.

---

## 9. Full XLT Feature Parity Details

All classic XLT features from `config/xsl/loadreport/*.xsl` and [`config/reportgenerator.properties`](../../config/reportgenerator.properties) are supported:

- **Labeling Rules (`<labels>`)**: Reads actual `<labels>` emitted by [`LabelingRuleProcessor`](../../src/main/java/com/xceptance/xlt/report/labelingrules/LabelingRuleProcessor.java) (`labels: ["guest", "checkout"]`) with zero synthetic guessing. Hides the `Labels` column and filter chips when unused; renders 1–2 chips inline or 2 chips + accessible `+N` hover/focus popover when 3+ labels exist.
- **Dynamic Percentile & Runtime Segmentation Columns**: Driven by `com.xceptance.xlt.reportgenerator.runtimePercentiles` and `com.xceptance.xlt.reportgenerator.runtimeIntervalBoundaries` in `window.XLT_META.testReportConfig`.
- **Request Table Colorization (`<requestTableColorization>`)**: Applies green $\rightarrow$ neutral $\rightarrow$ red interpolation per rule group (`default` fallback); percentile or segmentation rules referencing values absent from `runtimePercentiles` or `runtimeIntervalBoundaries` are ignored cleanly.
- **Action Apdex (`<apdex>`)**: Sortable `Apdex` column with color coding and threshold details on `actions.html`.
- **Result Browser Links (`resultBrowsers/`) & Custom Data Logs (`custom_data_logs/`)**: `errors.html` links incident directory hints when `linkToResultBrowser` is enabled; `custom-values.html` lists downloadable `custom_data_logs/` files when present.
- **External Data (`external.html`), Page Load Timings, & Web Vitals**: Dedicated renderers plus empty-state handling and `More ▾` zero-count indicators in `nav.js`.

---

## 10. Configuration Properties & CLI Reference

### A. Single-Run Report Generator ([`config/reportgenerator.properties`](../../config/reportgenerator.properties))

| Property Key (`com.xceptance.xlt.reportgenerator.*`) | Default | Valid Values / Format | Description |
| :--- | :--- | :--- | :--- |
| `ui` | `modern` | `modern` \| `classic` | Selects dynamic JS/HTML modern UI (`config/testreport-modern/`) or legacy XSLT 1.0 HTML UI (`config/testreport/`). Also configurable via `-Dcom.xceptance.xlt.reportgenerator.ui=classic`. |
| `linkToResultBrowsers` | `false` | `true` \| `false` | Controls whether error entries link to Result Browser dumps (`resultBrowsers/<dir>/index.html`). |
| `pdf.enabled` | `false` | `true` \| `false` | Generates `load-report.pdf` alongside the HTML report (also enabled via `-pdf` / `--pdf` CLI option) and exposes `PDF Report ↗` under `More ▾`. |
| `dynamicCharts.enabled` | `true` | `true` \| `false` | Enables interactive ECharts `Dynamic Overview` tabs and emits `charts/*/*.json` + `charts/*/*.js` time-series files. |
| `runtimePercentiles` | `50, 95, 99` *(updated from `50, 95, 99, 99.9`)* | Comma-separated doubles in `(0, 100]` | Quantiles computed into `testreport.xml` and rendered as dynamic percentile columns (empty disables percentiles). |
| `errors.stackTraces.highlight.include` | *(empty — all frames are candidates)* | Comma-, semicolon-, or whitespace-separated Java package/class prefixes (optional trailing `*`) | **Step 1 filter** for stack trace highlighting on `errors.html`. When non-empty, only matching frames are candidates before exclusions apply. |
| `errors.stackTraces.highlight.exclude` | `org.junit, java, javax, jdk, sun, com.sun, org.htmlunit, com.xceptance.xlt.api.actions.Abstract*, com.xceptance.xlt.engine` | Comma-, semicolon-, or whitespace-separated Java package/class prefixes (optional trailing `*`) | **Step 2 filter** subtracted from Step 1. Trailing `*` matches stem prefix; trailing `.` matches package prefix; plain names match `.`, `$`, or exact boundary. Leave empty (`=`) to exclude nothing. |
| `charts.width` / `charts.height` | `900` / `300` | Positive integers (px) | Logical pixel dimensions of generated telemetry charts (`height` defaults to `300` in classic mode and `400` in modern mode; an explicit `charts.height` override applies in both modes unless `charts.modern.height` is also set). |
| `charts.modern.height` | `400` *(ignored in classic mode)* | Positive integer (px) | Optional modern-only logical pixel height override when `ui = modern` (takes precedence over `charts.height`). |
| `charts.scaleFactor` | `2.0` *(ignored in classic mode)* | Double `>= 1.0` | HiDPI pixel multiplier for WebP charts in `modern` UI mode (classic always renders at `1.0x`; output dimensions capped at WebP's `16,383 px` limit). Set `1` to disable HiDPI scaling. |
| `charts.runtimePercentile` | `95, 99` *(ignored in classic mode)* | Comma-/whitespace-separated percentiles in `(0, 100)`, optional `p`/`P` prefix, or `0`/`off`/`none`/`false` | Moving percentile curve(s) drawn on runtime charts; highest configured percentile anchors automatic outlier axis splitting. |
| `charts.valueDisplay` | `dots` *(ignored in classic mode)* | `dots` \| `density` | `dots` renders crowding-adaptive antialiased scatter dots; `density` renders a 2D quantile density heatmap / P25–P75 band with highlighted outlier dots. |
| `charts.autoSplitOutliers` | `true` (ratio `2.5`) *(ignored in classic mode)* | `true`/`on`/`auto`/`yes`, `false`/`off`/`none`/`no`/`0`, or double `> 1.0` | Splits linear runtime y-axes with a lower linear core + log-compressed upper outlier lane when max exceeds `ratio × upperPercentile`. Ignored on log scale or active chart capping. |
| `charts.compressionFactor` | `0.0` | Double in `[0, 1]` | WebP compression quality/size trade-off factor in `classic` UI mode. |
| `charts.modern.compressionFactor` | `0.5` *(ignored in classic mode)* | Double in `[0, 1]` | WebP compression quality/size trade-off factor when `ui = modern`. |

### B. Diff & Trend Report Generators ([`config/diffreportgenerator.properties`](../../config/diffreportgenerator.properties), [`config/trendreportgenerator.properties`](../../config/trendreportgenerator.properties))

| File | Property Key | Default | Valid Values | Description |
| :--- | :--- | :--- | :--- | :--- |
| `diffreportgenerator.properties` | `com.xceptance.xlt.diffreportgenerator.ui` | `modern` | `modern` \| `classic` | Selects modern JS comparison UI (`config/comparison-modern/`) or classic XSLT diff UI. |
| `diffreportgenerator.properties` | `com.xceptance.xlt.diffreportgenerator.linkToReports` | `false` | `true` \| `false` (`yes` \| `no`) | Emits/strips relative `run.reportHref` metadata in `js/report-meta.js` pointing to individual single-run reports (modern comparison UI link rendering is currently deferred). |
| `trendreportgenerator.properties` | `com.xceptance.xlt.trendreportgenerator.ui` | `modern` | `modern` \| `classic` | Selects modern JS trend UI (`config/comparison-modern/`) or classic XSLT trend UI. |
| `trendreportgenerator.properties` | `com.xceptance.xlt.trendreportgenerator.linkToReports` | `false` | `true` \| `false` (`yes` \| `no`) | Emits/strips relative `run.reportHref` metadata in `js/report-meta.js` pointing to individual single-run reports (modern comparison UI link rendering is currently deferred). |

### C. CLI Commands & Overrides
- **Single-Run Report**: `bin/create_report.sh <options> <resultsDir>` (override any property via `-Dcom.xceptance.xlt.reportgenerator.<key>=<value>`, e.g. `-Dcom.xceptance.xlt.reportgenerator.ui=classic`).
- **Diff & Trend Reports**: `bin/create_diff_report.sh [-Dkey=value] [-linkToReports yes|no] <run1> <run2>` and `bin/create_trend_report.sh [-Dkey=value] [-linkToReports yes|no] <run1> <run2> <run3> ...`.
- **Fast Modern UI Updater**: `bin/update_report_ui.sh [-Dkey=value] [-linkToReports yes|no] <reportDir>` (and `.cmd` on Windows) refreshes templates and regenerates all `js/*.js` bundles from existing XML/JSON artifacts in place.

---

## 11. Official Regression Dataset & Automated Test Setup

To test single-run, comparison (diff), and trend reporting across both **Modern** and **Classic** UIs without bloating the repository with large CSV/binary fixtures, XLT provides a deterministic, on-demand regression dataset generator paired with an automated end-to-end JUnit suite:

- **Deterministic Generator**: [`ReportRegressionDatasetGenerator`](../../src/test/java/com/xceptance/xlt/report/regression/ReportRegressionDatasetGenerator.java) — serializes real XLT data records (`T`, `A`, `R`, `C`, `V`, `P`, `W`, `E`, `J`) via `CsvUtils.encode(record.toList())` along with Result Browser HTML error dumps, custom data logs, external CSVs, and configuration files.
- **Static Config Templates**: [`src/test/resources/report-regression/`](../../src/test/resources/report-regression) — `scorecard-config.json`, `externaldataconfig.xml`, `jvmargs.cfg`, and `README.md` (~24 KB total in git).
- **Automated Regression Suite**: [`ReportRegressionTest`](../../src/test/java/com/xceptance/xlt/report/regression/ReportRegressionTest.java) — 15 end-to-end JUnit tests exercising both Modern and Classic pipelines.

### A. Canonical 3-Run Dataset (`ACME Demo Store`)

Each run spans a deterministic 5-minute (300 s) window across 2 load agents (`ac0001_us-east_00`, `ac0002_eu-central_00`) on consecutive UTC days:

| Run Directory | UTC Window | Latency & Throughput Profile | Errors & Forensics | Scorecard |
| :--- | :--- | :--- | :--- | :--- |
| `run-1-baseline` | `2026-06-01 10:00–10:05` | Healthy baseline (1,040 tx: `TBrowse`, `TSearch`, `TOrder`) with isolated split-axis outliers (`SearchCatalogApi` `6,400 ms`, `ProductDetailPage` `8,400 ms`, `SubmitOrderApi` `6,400 ms`) alongside dense linear charts (`HomePageHtml`, `CategoryPage`) | 8 tx errors (0.8%), 8 req failures, 8 Result Browser dumps | **PASSED** |
| `run-2-improved` | `2026-06-02 10:00–10:05` | ~20% faster browse/search, improved Web Vitals (`LCP`, `CLS`, `INP`, `FCP`, `TTFB`), milder outliers (`1,650–3,400 ms`) | 4 tx errors (0.4%), 4 req failures, 4 Result Browser dumps | **PASSED** |
| `run-3-regression` | `2026-06-03 10:00–10:05` | `TOrder`/`SubmitOrderApi` ~2.6× slower with extreme multi-tier split-axis outliers (`All Requests` split > `1,500 ms`, `SubmitOrderApi` `16,800 ms`, `SearchCatalogApi` `14,500 ms`, `ProductDetailPage` `8,400 ms`, `TSearch` split > `4,000 ms` -> `autoSplitOutliers` torn break & `slowest-requests.html`); `TBrowse` remains faster than baseline (drives both positive and negative Top Movers in Diff/Trend) | 45 tx errors (4.3%) across 3 distinct stack-trace signatures (mixing user & framework frames) + clickable Result Browser dumps; 46 req failures (`404`/`500`/`503`) | **FAILED** |

Additional covered features include labeling rules, request table colorization, Apdex thresholds, Load Profile (users, arrival rate, iterations, ramp-up), masked secrets (`secret.properties`), `jvmargs.cfg`, Markdown comments, rating, XTC metadata (`com.xceptance.xtc.*`), custom data logs (`custom_data_logs/order_ids.zip`), and External Data (`externaldataconfig.xml` + charts/tables).

### B. Automated Coverage Matrix (`ReportRegressionTest`)

Run the full regression suite via Maven:

```bash
mvn test -Dtest=ReportRegressionTest
```

All generated raw results (`target/report-regression/results/`) and rendered full-chart HTML/PDF reports (`target/report-regression/reports/` — `modern-run-1..3`, `classic-run-1..3`, `{modern,classic}-no-scorecard-{no,with}-pdf`, `modern-{no-rating-no-comment,comment-only,rating-only}`, `diff-modern`, `diff-classic`, `trend-modern`, and `trend-classic`) are persisted under **`target/report-regression/`** by default for direct browser inspection (cleaned automatically by `mvn clean`; override with `-Dxlt.regression.outputDir=...`).

| Test Area | Modern UI | Classic UI | Variants Verified |
| :--- | :---: | :---: | :--- |
| **Determinism** | ✓ | ✓ | Bit-for-bit identical `timers.csv` and summary counts across generations |
| **Single-Run Reports (Full Charts)** | ✓ | ✓ | All 3 runs (`run-1..3`), Scorecard (`PASSED`/`FAILED`/OFF), PDF (ON/OFF), and Modern Rating/Comment matrix (both, comment-only, rating-only, neither) |
| **Comparison (Diff) Reports** | ✓ | ✓ | Executed via `DiffReportGeneratorMain` (`run-1-baseline` vs `run-3-regression`) |
| **Multi-Run Trend (`N = 3`)** | ✓ | ✓ | Executed via `TrendReportGeneratorMain` (`run-1` → `run-2` → `run-3`, V-shaped progression) |

### C. Materializing Results for CLI & Browser Inspection

To materialize the 3 result directories locally (e.g., into gitignored `results/regression/`) for manual or browser-based visual regression testing:

```bash
mvn test-compile
java -cp target/test-classes:target/classes:lib/* \
  com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator results/regression
```

Supported generator flags: `--no-scorecard`, `--no-external`, `--no-xtc`, `--no-rating`, `--no-comment`, `--no-gzip`.

```bash
# Modern reports (default)
bin/create_report.sh -o reports/reg-run-1-modern results/regression/run-1-baseline
bin/create_report.sh -o reports/reg-run-2-modern results/regression/run-2-improved
bin/create_report.sh -pdf -o reports/reg-run-3-modern results/regression/run-3-regression
bin/create_diff_report.sh -o reports/reg-diff-modern reports/reg-run-1-modern reports/reg-run-3-modern
bin/create_trend_report.sh -o reports/reg-trend-modern \
  reports/reg-run-1-modern reports/reg-run-2-modern reports/reg-run-3-modern

# Classic reports
bin/create_report.sh -Dcom.xceptance.xlt.reportgenerator.ui=classic \
  -o reports/reg-run-1-classic results/regression/run-1-baseline
bin/create_report.sh -Dcom.xceptance.xlt.reportgenerator.ui=classic \
  -o reports/reg-run-2-classic results/regression/run-2-improved
bin/create_report.sh -Dcom.xceptance.xlt.reportgenerator.ui=classic -pdf \
  -o reports/reg-run-3-classic results/regression/run-3-regression
bin/create_diff_report.sh -Dcom.xceptance.xlt.diffreportgenerator.ui=classic \
  -o reports/reg-diff-classic reports/reg-run-1-classic reports/reg-run-3-classic
bin/create_trend_report.sh -Dcom.xceptance.xlt.trendreportgenerator.ui=classic \
  -o reports/reg-trend-classic \
  reports/reg-run-1-classic reports/reg-run-2-classic reports/reg-run-3-classic
```
