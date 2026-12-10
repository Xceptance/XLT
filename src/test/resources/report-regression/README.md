# Official Report Regression Dataset

This directory holds the static configuration templates for XLT's deterministic report regression dataset.
To keep the repository lean and free of binary/CSV bloat, raw `timers.csv.gz` result directories are generated on demand by:

- **`com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator`** (`src/test/java/com/xceptance/xlt/report/regression/ReportRegressionDatasetGenerator.java`)
- **`com.xceptance.xlt.report.regression.ReportRegressionTest`** (`src/test/java/com/xceptance/xlt/report/regression/ReportRegressionTest.java`)

## The 3 Deterministic Runs

All three runs span a fixed **5-minute (300 s)** window on consecutive UTC days so reports, comparisons, and trends are 100% reproducible:

| Run Directory | UTC Window | Latency / Throughput Story | Errors | Scorecard |
|---|---|---|---|---|
| `run-1-baseline` | `2026-06-01 10:00:00` – `10:05:00` | Healthy baseline (`TBrowse`, `TSearch`, `TOrder`) | 2 tx errors, 2 req failures | **PASSED** |
| `run-2-improved` | `2026-06-02 10:00:00` – `10:05:00` | ~20% faster browse/search, improved Web Vitals | 1 tx error, 1 req failure | **PASSED** |
| `run-3-regression` | `2026-06-03 10:00:00` – `10:05:00` | `TOrder` / `SubmitOrderApi` ~2.6× slower + `> 2.5× P99` outliers; `TBrowse` still faster than baseline (exercises both positive and negative Top Movers) | 7 tx errors (3 distinct stack-trace signatures + clickable Result Browser dumps), 8 req failures (`404`/`500`/`503`) | **FAILED** |

## Covered Report Features

- **All 9 XLT data record types**: Transactions (`T`), Actions (`A`), Requests (`R`), Custom Timers (`C`), Custom Values (`V`), Page Load Timings (`P`), Web Vitals (`W`: `LCP`, `CLS`, `INP`, `FCP`, `TTFB`), Events (`E`), Agent JVM Resource Usage (`J` across 2 agents `ac0001_us-east_00` and `ac0002_eu-central_00`).
- **Errors & Forensics**: 3 stack-trace signatures combining user frames (`com.acme.storefront.*`) and framework frames (`com.xceptance.xlt.engine.*`, `org.junit.*`, `java.*`) for stack-trace highlighting, plus minimal Result Browser HTML dumps (`output/<timestamp>/index.html`) for `directoryHints`.
- **Network, Slowest Requests & Chart Auto-Split**: `GET`/`POST`/`PUT`, status codes `200`/`201`/`302`/`404`/`500`/`503`, multiple hosts (`shop/api/cdn.acme-demo.test`), target IPs, content types, slow requests (`>= 3000 ms`), and extreme outliers (`6600–9200 ms`, `> 2.5× P99`) to exercise `autoSplitOutliers`.
- **Configuration & Metadata**: Load Profile (users, arrival rate, iterations, ramp-up), labeling rules, request table colorization, Apdex thresholds, masked secrets (`secret.properties`), `jvmargs.cfg`, Markdown comments, rating, XTC metadata (`com.xceptance.xtc.*`), custom data logs (`custom_log_order_ids.csv`), External Data (`externaldataconfig.xml` + time-series & plain CSVs), and Scorecard v2 (`scorecard-config.json`).
- **Config & UI Matrix**: Automated tests verify **Modern** and **Classic** UI across Single-Run, Comparison (Diff), and Trend (`N = 3`) reports, with and without Scorecard, and with and without PDF (`load-report.pdf`).

## Materializing the Dataset on Disk (for CLI / Browser / Visual Regression)

Compile tests and run the generator CLI to materialize all 3 result directories into a target folder (e.g., `results/regression`, which is gitignored):

```bash
mvn test-compile
java -cp target/test-classes:target/classes:lib/* \
  com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator results/regression
```

Optional CLI flags for `ReportRegressionDatasetGenerator`:
- `--no-scorecard` — omits `scorecard-config.json` and `com.xceptance.xlt.scorecard.config`
- `--no-external` — omits `externaldataconfig.xml` and `external/*.csv`
- `--no-xtc` — omits `com.xceptance.xtc.*` metadata and rating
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
JDK_JAVA_OPTIONS="-Dcom.xceptance.xlt.diffreportgenerator.ui=classic" \
  bin/create_diff_report.sh -o reports/reg-diff-classic reports/reg-run-1-classic reports/reg-run-3-classic

# Classic Multi-Run Trend report (N = 3)
JDK_JAVA_OPTIONS="-Dcom.xceptance.xlt.trendreportgenerator.ui=classic" \
  bin/create_trend_report.sh -o reports/reg-trend-classic \
  reports/reg-run-1-classic reports/reg-run-2-classic reports/reg-run-3-classic
```
