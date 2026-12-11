# Official Report Regression Dataset

This directory holds the static configuration templates for XLT's deterministic report regression dataset.
To keep the repository lean and free of binary/CSV bloat, raw `timers.csv.gz` result directories are generated on demand by:

- **`com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator`** (`src/test/java/com/xceptance/xlt/report/regression/ReportRegressionDatasetGenerator.java`)
- **`com.xceptance.xlt.report.regression.ReportRegressionTest`** (`src/test/java/com/xceptance/xlt/report/regression/ReportRegressionTest.java`)

## The 3 Deterministic Runs

All three runs span a fixed **5-minute (300 s)** window on consecutive UTC days so reports, comparisons, and trends are 100% reproducible:

| Run Directory | UTC Window | Latency / Throughput Story | Errors | Scorecard |
|---|---|---|---|---|
| `run-1-baseline` | `2026-06-01 10:00:00` – `10:05:00` | Healthy baseline (1,040 tx: `TBrowse`, `TSearch`, `TOrder`) with isolated split-axis outliers on `SearchCatalogApi` (up to `6,400 ms`), `ProductDetailPage` (`8,400 ms`), and `SubmitOrderApi` (`6,400 ms`) | 8 tx errors (0.8%), 8 req failures | **PASSED** |
| `run-2-improved` | `2026-06-02 10:00:00` – `10:05:00` | ~20% faster browse/search, improved Web Vitals, milder outliers (`1,650–3,400 ms`) | 4 tx errors (0.4%), 4 req failures | **PASSED** |
| `run-3-regression` | `2026-06-03 10:00:00` – `10:05:00` | `TOrder` / `SubmitOrderApi` ~2.6× slower with extreme split-axis outliers (`SubmitOrderApi` up to `16,800 ms`, `SearchCatalogApi` up to `14,500 ms`, `ProductDetailPage` up to `8,400 ms`, `All Requests` split > `1,500 ms`); `TBrowse` still faster than baseline (exercises both positive and negative Top Movers) | 45 tx errors (4.3%, 3 distinct stack-trace signatures + clickable Result Browser dumps), 46 req failures (`404`/`500`/`503`) | **FAILED** |

## Covered Report Features

- **All 9 XLT data record types**: Transactions (`T`), Actions (`A`), Requests (`R`), Custom Timers (`C`), Custom Values (`V`), Page Load Timings (`P`), Web Vitals (`W`: `LCP`, `CLS`, `INP`, `FCP`, `TTFB`), Events (`E`), Agent JVM Resource Usage (`J` across 2 agents `ac0001_us-east_00` and `ac0002_eu-central_00`).
- **Errors & Forensics**: 3 stack-trace signatures combining user frames (`com.acme.storefront.*`) and framework frames (`com.xceptance.xlt.engine.*`, `org.junit.*`, `java.*`) for stack-trace highlighting, plus minimal Result Browser HTML dumps (`output/<timestamp>/index.html`) for `directoryHints`.
- **Network, Slowest Requests & Split-Outlier Charts**: `GET`/`POST`/`PUT`, status codes `200`/`201`/`302`/`404`/`500`/`503`, multiple hosts (`shop/api/cdn.acme-demo.test`), target IPs, content types, slow requests (`>= 3000 ms`), and multi-tier outlier showcase charts (`All Requests`, `SearchCatalogApi`/`SearchCatalog`/`TSearch`, `ProductDetailPage`/`ViewProduct`, `SubmitOrderApi`/`PlaceOrder`) triggering `autoSplitOutliers` (`ModernSplitRangeAxis` torn break + `↑log` upper lane + split histogram), contrasted with clean dense linear charts (`HomePageHtml`, `CategoryPage`).
- **Configuration & Metadata**: Load Profile (users, arrival rate, iterations, ramp-up), labeling rules, request table colorization, Apdex thresholds, masked secrets (`secret.properties`), `jvmargs.cfg`, Markdown comments, rating, XTC metadata (`com.xceptance.xtc.*`), custom data logs (`custom_log_order_ids.csv`), External Data (`externaldataconfig.xml` + time-series & plain CSVs), and Scorecard v2 (`scorecard-config.json`).
- **Config & UI Matrix**: Automated tests verify **Modern** and **Classic** UI across Single-Run, Comparison (Diff), and Trend (`N = 3`) reports, with and without Scorecard, and with and without PDF (`load-report.pdf`).

## Running the Automated Regression Suite (Persists Reports in `target/report-regression/`)

```bash
mvn test -Dtest=ReportRegressionTest
```

By default, `ReportRegressionTest` writes all generated results and rendered reports (Modern & Classic single-run, PDF/no-PDF, Scorecard/no-Scorecard, Diff, and 3-run Trend) into **`target/report-regression/`** so you can open them directly in a browser after the build (`mvn clean` wipes them automatically; override with `-Dxlt.regression.outputDir=...`):

- `target/report-regression/results/` — `run-1-baseline`, `run-2-improved`, `run-3-regression`, `run-1-baseline-no-scorecard`, plus rating/comment variants
- `target/report-regression/reports/modern-run-{1-baseline,2-improved,3-regression}/index.html` — Modern single-run reports with full charts (`run-3` includes Scorecard `FAILED` + `load-report.pdf`)
- `target/report-regression/reports/classic-run-{1-baseline,2-improved,3-regression}/index.html` — Classic single-run reports with full charts (`run-3` includes Scorecard `FAILED` + `load-report.pdf`)
- `target/report-regression/reports/{modern,classic}-no-scorecard-{no,with}-pdf/index.html` — Scorecard/PDF matrix variants (generated with `-noCharts` for fast matrix coverage)
- `target/report-regression/reports/modern-{no-rating-no-comment,comment-only,rating-only}/index.html` — Modern overview header/rating/comment matrix variants (generated with `-noCharts` for fast matrix coverage)
- `target/report-regression/reports/diff-modern/index.html` & `diff-classic/index.html` — Baseline vs. Regression Diff reports
- `target/report-regression/reports/trend-modern/index.html` & `trend-classic/index.html` — 3-run Trend reports

## Materializing the Dataset Manually (for CLI Scripts)

Compile tests (and ensure runtime JARs exist in `lib/`, e.g. via `ant copy-deps` or `mvn dependency:copy-dependencies -DoutputDirectory=lib` on a fresh Maven checkout) and run the generator CLI to materialize all 3 result directories into a target folder (e.g., `results/regression`, which is gitignored):

```bash
mvn test-compile
java -cp target/test-classes:target/classes:lib/* \
  com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator results/regression
```

Optional CLI flags for `ReportRegressionDatasetGenerator`:
- `--no-scorecard` — omits `scorecard-config.json` and `com.xceptance.xlt.scorecard.config`
- `--no-external` — omits `externaldataconfig.xml` and `external/*.csv`
- `--no-xtc` — omits `com.xceptance.xtc.*` metadata
- `--no-rating` — omits `com.xceptance.xtc.loadtest.rating.*`
- `--no-comment` — omits `com.xceptance.xlt.loadtests.comment`
- `--no-gzip` — writes plain `timers.csv` instead of `timers.csv.gz`

### Running Modern Reports (Default)

```bash
# Single-run modern reports (with / without PDF)
bin/create_report.sh -o reports/reg-run-1-modern results/regression/run-1-baseline
bin/create_report.sh -o reports/reg-run-2-modern results/regression/run-2-improved
bin/create_report.sh -pdf -o reports/reg-run-3-modern results/regression/run-3-regression

# Modern Comparison (Diff) report: baseline vs regression
bin/create_diff_report.sh -o reports/reg-diff-modern reports/reg-run-1-modern reports/reg-run-3-modern

# Modern Multi-Run Trend report (N = 3)
bin/create_trend_report.sh -o reports/reg-trend-modern \
  reports/reg-run-1-modern reports/reg-run-2-modern reports/reg-run-3-modern
```

### Running Classic Reports

```bash
# Single-run classic reports (with / without PDF)
bin/create_report.sh -Dcom.xceptance.xlt.reportgenerator.ui=classic \
  -o reports/reg-run-1-classic results/regression/run-1-baseline
bin/create_report.sh -Dcom.xceptance.xlt.reportgenerator.ui=classic \
  -o reports/reg-run-2-classic results/regression/run-2-improved
bin/create_report.sh -Dcom.xceptance.xlt.reportgenerator.ui=classic -pdf \
  -o reports/reg-run-3-classic results/regression/run-3-regression

# Classic Comparison (Diff) report
bin/create_diff_report.sh -Dcom.xceptance.xlt.diffreportgenerator.ui=classic \
  -o reports/reg-diff-classic reports/reg-run-1-classic reports/reg-run-3-classic

# Classic Multi-Run Trend report (N = 3)
bin/create_trend_report.sh -Dcom.xceptance.xlt.trendreportgenerator.ui=classic \
  -o reports/reg-trend-classic \
  reports/reg-run-1-classic reports/reg-run-2-classic reports/reg-run-3-classic
```
