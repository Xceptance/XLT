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
package com.xceptance.xlt.report.regression;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import com.xceptance.common.util.CsvUtils;
import com.xceptance.xlt.agent.JvmResourceUsageData;
import com.xceptance.xlt.agent.JvmResourceUsageDataGenerator;
import com.xceptance.xlt.api.engine.ActionData;
import com.xceptance.xlt.api.engine.CustomData;
import com.xceptance.xlt.api.engine.CustomValue;
import com.xceptance.xlt.api.engine.Data;
import com.xceptance.xlt.api.engine.EventData;
import com.xceptance.xlt.api.engine.PageLoadTimingData;
import com.xceptance.xlt.api.engine.RequestData;
import com.xceptance.xlt.api.engine.TransactionData;
import com.xceptance.xlt.api.engine.WebVitalData;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.report.providers.CustomLogsReportProvider;

/**
 * Deterministic generator for XLT's official report regression dataset.
 * <p>
 * Produces 3 compact, 100% reproducible XLT result directories ({@code run-1-baseline}, {@code run-2-improved},
 * {@code run-3-regression}) covering all 9 XLT data record types, multi-agent JVM telemetry, errors with stack traces
 * and Result Browser HTML dumps, slow requests ({@code >= 3000 ms}), extreme outliers ({@code > 2.5x P99} for chart
 * auto-splitting), Web Vitals, Page Load Timings, Custom Timers/Values/Logs, External Data, Load Profile, Labeling
 * Rules, Request Table Colorization, masked secrets, XTC metadata, rating/comments, and Scorecard v2 evaluation.
 * <p>
 * Can be invoked directly from JUnit tests or via {@link #main(String[])} to materialize results on disk for CLI
 * scripts ({@code bin/create_report.sh}, {@code bin/create_diff_report.sh}, {@code bin/create_trend_report.sh}).
 */
public final class ReportRegressionDatasetGenerator
{
    public static final String PROJECT_NAME = "ACME Demo Store";

    public static final long RUN_DURATION_MS = 300_000L; // 5 minutes

    private static final String RESOURCE_BASE = "/report-regression/";

    private static final List<String> AGENTS = List.of("ac0001_us-east_00", "ac0002_eu-central_00");

    private static final DateTimeFormatter EXTERNAL_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
                                                                                .withZone(ZoneOffset.UTC);

    /**
     * The 3 canonical regression test runs spaced 1 day apart in UTC.
     */
    public enum RunProfile
    {
        RUN_1_BASELINE(
            "run-1-baseline",
            Instant.parse("2026-06-01T10:00:00Z").toEpochMilli(),
            "REG-01",
            "RES-101",
            "REP-201",
            "4",
            "Baseline release candidate",
            "::markdown::Baseline run with **all SLAs green**.\n\n- Target load: 100%\n- Checkout SLA: <= 1500 ms P95",
            "Baseline build v2.4.0 — steady 5-minute load profile across 2 agents.",
            1.00, // browse latency factor
            1.00, // search latency factor
            1.00, // checkout latency factor
            1.00, // web vitals factor
            "PASSED"
        ),
        RUN_2_IMPROVED(
            "run-2-improved",
            Instant.parse("2026-06-02T10:00:00Z").toEpochMilli(),
            "REG-02",
            "RES-102",
            "REP-202",
            "5",
            "Improved build with query cache",
            "::markdown::Query cache and CDN tuning reduced browse/search latencies by **~20%**.",
            "Optimized build v2.4.1 — catalog cache enabled, improved Web Vitals.",
            0.80,
            0.82,
            0.86,
            0.85,
            "PASSED"
        ),
        RUN_3_REGRESSION(
            "run-3-regression",
            Instant.parse("2026-06-03T10:00:00Z").toEpochMilli(),
            "REG-03",
            "RES-103",
            "REP-203",
            "2",
            "Checkout regression and error spike",
            "::markdown::**Regression detected** in checkout service:\n\n- `SubmitOrderApi` latency doubled with outlier spikes\n- Shipping service timeouts and `503` responses breached error budget",
            "Candidate build v2.5.0-rc1 — checkout latency regression + 3 error signatures.",
            0.88, // slightly faster than baseline so diff Top Movers shows both speedups and regressions
            1.28,
            2.65,
            1.30,
            "FAILED"
        );

        private final String directoryName;
        private final long startTimeMs;
        private final String xtcRunId;
        private final String xtcResultId;
        private final String xtcReportId;
        private final String ratingScore;
        private final String ratingSummary;
        private final String ratingEvaluation;
        private final String testComment;
        private final double browseLatencyFactor;
        private final double searchLatencyFactor;
        private final double checkoutLatencyFactor;
        private final double webVitalsFactor;
        private final String expectedScorecardOutcome;

        RunProfile(final String directoryName, final long startTimeMs, final String xtcRunId, final String xtcResultId,
                   final String xtcReportId, final String ratingScore, final String ratingSummary, final String ratingEvaluation,
                   final String testComment, final double browseLatencyFactor, final double searchLatencyFactor,
                   final double checkoutLatencyFactor, final double webVitalsFactor, final String expectedScorecardOutcome)
        {
            this.directoryName = directoryName;
            this.startTimeMs = startTimeMs;
            this.xtcRunId = xtcRunId;
            this.xtcResultId = xtcResultId;
            this.xtcReportId = xtcReportId;
            this.ratingScore = ratingScore;
            this.ratingSummary = ratingSummary;
            this.ratingEvaluation = ratingEvaluation;
            this.testComment = testComment;
            this.browseLatencyFactor = browseLatencyFactor;
            this.searchLatencyFactor = searchLatencyFactor;
            this.checkoutLatencyFactor = checkoutLatencyFactor;
            this.webVitalsFactor = webVitalsFactor;
            this.expectedScorecardOutcome = expectedScorecardOutcome;
        }

        public String getDirectoryName()
        {
            return directoryName;
        }

        public long getStartTimeMs()
        {
            return startTimeMs;
        }

        public String getExpectedScorecardOutcome()
        {
            return expectedScorecardOutcome;
        }
    }

    /**
     * Configuration options controlling optional features in a generated result directory.
     */
    public static final class DatasetOptions
    {
        private final boolean includeScorecard;
        private final boolean includeExternalData;
        private final boolean includeXtcMetadata;
        private final boolean includeRating;
        private final boolean includeComment;
        private final boolean includeCustomLogs;
        private final boolean gzipTimers;

        private DatasetOptions(final boolean includeScorecard, final boolean includeExternalData, final boolean includeXtcMetadata,
                               final boolean includeRating, final boolean includeComment, final boolean includeCustomLogs,
                               final boolean gzipTimers)
        {
            this.includeScorecard = includeScorecard;
            this.includeExternalData = includeExternalData;
            this.includeXtcMetadata = includeXtcMetadata;
            this.includeRating = includeRating;
            this.includeComment = includeComment;
            this.includeCustomLogs = includeCustomLogs;
            this.gzipTimers = gzipTimers;
        }

        public static DatasetOptions full()
        {
            return new DatasetOptions(true, true, true, true, true, true, true);
        }

        public static DatasetOptions withoutScorecard()
        {
            return new DatasetOptions(false, true, true, true, true, true, true);
        }

        public DatasetOptions withScorecard(final boolean value)
        {
            return new DatasetOptions(value, includeExternalData, includeXtcMetadata, includeRating, includeComment, includeCustomLogs,
                                      gzipTimers);
        }

        public DatasetOptions withExternalData(final boolean value)
        {
            return new DatasetOptions(includeScorecard, value, includeXtcMetadata, includeRating, includeComment, includeCustomLogs,
                                      gzipTimers);
        }

        public DatasetOptions withXtcMetadata(final boolean value)
        {
            return new DatasetOptions(includeScorecard, includeExternalData, value, includeRating, includeComment, includeCustomLogs,
                                      gzipTimers);
        }

        public DatasetOptions withRating(final boolean value)
        {
            return new DatasetOptions(includeScorecard, includeExternalData, includeXtcMetadata, value, includeComment, includeCustomLogs,
                                      gzipTimers);
        }

        public DatasetOptions withComment(final boolean value)
        {
            return new DatasetOptions(includeScorecard, includeExternalData, includeXtcMetadata, includeRating, value, includeCustomLogs,
                                      gzipTimers);
        }

        public DatasetOptions withCustomLogs(final boolean value)
        {
            return new DatasetOptions(includeScorecard, includeExternalData, includeXtcMetadata, includeRating, includeComment, value,
                                      gzipTimers);
        }

        public DatasetOptions withGzipTimers(final boolean value)
        {
            return new DatasetOptions(includeScorecard, includeExternalData, includeXtcMetadata, includeRating, includeComment,
                                      includeCustomLogs, value);
        }

        public boolean isIncludeScorecard()
        {
            return includeScorecard;
        }

        public boolean isIncludeExternalData()
        {
            return includeExternalData;
        }

        public boolean isIncludeXtcMetadata()
        {
            return includeXtcMetadata;
        }

        public boolean isIncludeRating()
        {
            return includeRating;
        }

        public boolean isIncludeComment()
        {
            return includeComment;
        }

        public boolean isIncludeCustomLogs()
        {
            return includeCustomLogs;
        }

        public boolean isGzipTimers()
        {
            return gzipTimers;
        }
    }

    /**
     * Exact deterministic counts produced for a generated run, useful for regression assertions.
     */
    public static final class GeneratedRunSummary
    {
        private final RunProfile profile;
        private final Path resultDirectory;
        private final int transactionCount;
        private final int transactionErrors;
        private final int actionCount;
        private final int actionErrors;
        private final int requestCount;
        private final int requestErrors;
        private final int slowRequestCount;
        private final int customTimerCount;
        private final int customValueCount;
        private final int pageLoadTimingCount;
        private final int webVitalCount;
        private final int eventCount;
        private final int resultBrowserDumpCount;

        GeneratedRunSummary(final RunProfile profile, final Path resultDirectory, final int transactionCount, final int transactionErrors,
                            final int actionCount, final int actionErrors, final int requestCount, final int requestErrors,
                            final int slowRequestCount, final int customTimerCount, final int customValueCount,
                            final int pageLoadTimingCount, final int webVitalCount, final int eventCount,
                            final int resultBrowserDumpCount)
        {
            this.profile = profile;
            this.resultDirectory = resultDirectory;
            this.transactionCount = transactionCount;
            this.transactionErrors = transactionErrors;
            this.actionCount = actionCount;
            this.actionErrors = actionErrors;
            this.requestCount = requestCount;
            this.requestErrors = requestErrors;
            this.slowRequestCount = slowRequestCount;
            this.customTimerCount = customTimerCount;
            this.customValueCount = customValueCount;
            this.pageLoadTimingCount = pageLoadTimingCount;
            this.webVitalCount = webVitalCount;
            this.eventCount = eventCount;
            this.resultBrowserDumpCount = resultBrowserDumpCount;
        }

        public RunProfile getProfile()
        {
            return profile;
        }

        public Path getResultDirectory()
        {
            return resultDirectory;
        }

        public int getTransactionCount()
        {
            return transactionCount;
        }

        public int getTransactionErrors()
        {
            return transactionErrors;
        }

        public int getActionCount()
        {
            return actionCount;
        }

        public int getActionErrors()
        {
            return actionErrors;
        }

        public int getRequestCount()
        {
            return requestCount;
        }

        public int getRequestErrors()
        {
            return requestErrors;
        }

        public int getSlowRequestCount()
        {
            return slowRequestCount;
        }

        public int getCustomTimerCount()
        {
            return customTimerCount;
        }

        public int getCustomValueCount()
        {
            return customValueCount;
        }

        public int getPageLoadTimingCount()
        {
            return pageLoadTimingCount;
        }

        public int getWebVitalCount()
        {
            return webVitalCount;
        }

        public int getEventCount()
        {
            return eventCount;
        }

        public int getResultBrowserDumpCount()
        {
            return resultBrowserDumpCount;
        }
    }

    private ReportRegressionDatasetGenerator()
    {
    }

    /**
     * Generates all 3 regression runs ({@code run-1-baseline}, {@code run-2-improved}, {@code run-3-regression}) under
     * the given parent directory.
     */
    public static Map<RunProfile, GeneratedRunSummary> generateAllRuns(final Path parentDir, final DatasetOptions options)
        throws IOException
    {
        Files.createDirectories(parentDir);

        final Map<RunProfile, GeneratedRunSummary> summaries = new EnumMap<>(RunProfile.class);
        for (final RunProfile profile : RunProfile.values())
        {
            final Path runDir = parentDir.resolve(profile.getDirectoryName());
            summaries.put(profile, generateRun(runDir, profile, options));
        }

        return Collections.unmodifiableMap(summaries);
    }

    /**
     * Generates a single deterministic XLT result directory for the specified {@link RunProfile}.
     */
    public static GeneratedRunSummary generateRun(final Path runDir, final RunProfile profile, final DatasetOptions options)
        throws IOException
    {
        Files.createDirectories(runDir);

        writeConfigDirectory(runDir, profile, options);

        if (options.isIncludeExternalData())
        {
            writeExternalDataFiles(runDir, profile);
        }

        final Counters counters = new Counters();

        for (int agentIdx = 0; agentIdx < AGENTS.size(); agentIdx++)
        {
            final String agentName = AGENTS.get(agentIdx);
            final Path agentDir = runDir.resolve(agentName);

            writeAgentJvmMonitor(agentDir, agentName, agentIdx, profile, options);

            // TBrowse: 3 virtual users per agent x 80 iterations = 480 total transactions
            for (int u = 0; u < 3; u++)
            {
                writeBrowseUser(agentDir, agentName, agentIdx, u, profile, options, counters);
            }

            // TSearch: 2 virtual users per agent x 110 iterations = 440 total transactions
            for (int u = 0; u < 2; u++)
            {
                writeSearchUser(agentDir, agentName, agentIdx, u, profile, options, counters);
            }

            // TOrder: 1 virtual user per agent x 60 iterations = 120 total transactions
            writeOrderUser(agentDir, agentName, agentIdx, 0, profile, options, counters);
        }

        return new GeneratedRunSummary(
            profile,
            runDir,
            counters.transactions,
            counters.transactionErrors,
            counters.actions,
            counters.actionErrors,
            counters.requests,
            counters.requestErrors,
            counters.slowRequests,
            counters.customTimers,
            counters.customValues,
            counters.pageLoadTimings,
            counters.webVitals,
            counters.events,
            counters.resultBrowserDumps
        );
    }

    /**
     * CLI entry point to materialize the 3 official regression result directories on disk.
     *
     * <pre>
     * java -cp target/test-classes:target/classes:lib/* \
     *   com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator [outputDir] [--no-scorecard] [--no-external] [--no-gzip]
     * </pre>
     */
    public static void main(final String[] args) throws IOException
    {
        Path outputDir = Paths.get("results", "regression");
        DatasetOptions options = DatasetOptions.full();

        for (final String arg : args)
        {
            if ("--no-scorecard".equals(arg))
            {
                options = options.withScorecard(false);
            }
            else if ("--no-external".equals(arg))
            {
                options = options.withExternalData(false);
            }
            else if ("--no-xtc".equals(arg))
            {
                options = options.withXtcMetadata(false);
            }
            else if ("--no-rating".equals(arg))
            {
                options = options.withRating(false);
            }
            else if ("--no-comment".equals(arg))
            {
                options = options.withComment(false);
            }
            else if ("--no-gzip".equals(arg))
            {
                options = options.withGzipTimers(false);
            }
            else if (!arg.startsWith("--"))
            {
                outputDir = Paths.get(arg);
            }
        }

        final Map<RunProfile, GeneratedRunSummary> summaries = generateAllRuns(outputDir, options);
        System.out.println("Generated XLT regression dataset in: " + outputDir.toAbsolutePath());
        for (final GeneratedRunSummary s : summaries.values())
        {
            System.out.printf(Locale.US,
                              "  %-18s | tx=%d (err=%d) | act=%d | req=%d (err=%d, slow=%d) | events=%d | dumps=%d%n",
                              s.getProfile().getDirectoryName(),
                              s.getTransactionCount(),
                              s.getTransactionErrors(),
                              s.getActionCount(),
                              s.getRequestCount(),
                              s.getRequestErrors(),
                              s.getSlowRequestCount(),
                              s.getEventCount(),
                              s.getResultBrowserDumpCount());
        }
    }

    // -------------------------------------------------------------------------
    // Configuration & External Data
    // -------------------------------------------------------------------------

    private static void writeConfigDirectory(final Path runDir, final RunProfile profile, final DatasetOptions options)
        throws IOException
    {
        final Path configDir = runDir.resolve(XltConstants.CONFIG_DIR_NAME);
        Files.createDirectories(configDir);

        // default.properties (baseline suite defaults)
        final String defaultProps = """
            # Deterministic regression suite defaults
            com.xceptance.xlt.output2disk = onError
            com.xceptance.xlt.output2disk.onError = true
            com.xceptance.xlt.javaScriptEnabled = false
            com.xceptance.xlt.cssEnabled = false
            com.xceptance.xlt.loadStaticContent = true
            """;
        Files.writeString(configDir.resolve("default.properties"), defaultProps, StandardCharsets.UTF_8);

        // project.properties (project metadata, test class mapping, labels, colorization, apdex, scorecard)
        final StringBuilder projectProps = new StringBuilder();
        projectProps.append("# Official regression test suite project configuration\n");
        projectProps.append(XltConstants.PROJECT_NAME_PROPERTY).append(" = ").append(PROJECT_NAME).append('\n');
        projectProps.append(XltConstants.TEST_PROPERTIES_FILE_PATH_PROPERTY).append(" = test.properties\n");
        projectProps.append(XltConstants.LOAD_TEST_START_DATE).append(" = ").append(profile.startTimeMs).append('\n');
        projectProps.append(XltConstants.LOAD_TEST_ELAPSED_TIME).append(" = ").append(RUN_DURATION_MS).append('\n');
        projectProps.append("com.xceptance.xlt.loadtests.TBrowse.class = com.acme.storefront.tests.TBrowse\n");
        projectProps.append("com.xceptance.xlt.loadtests.TSearch.class = com.acme.storefront.tests.TSearch\n");
        projectProps.append("com.xceptance.xlt.loadtests.TOrder.class = com.acme.storefront.tests.TOrder\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.linkToResultBrowsers = true\n");
        projectProps.append('\n');

        // Apdex thresholds
        projectProps.append("# Apdex thresholds\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.apdex.default.threshold = 1.0\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.apdex.Checkout.actions = (CheckoutShipping|PlaceOrder)\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.apdex.Checkout.threshold = 1.5\n\n");

        // Labeling rules (populates labels column and label filter chips on requests/actions/transactions)
        projectProps.append("# Labeling rules\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.1.newLabels = homepage\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.1.types = R,A\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.1.namePattern = ^(HomePage.*|OpenHomePage)$\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.1.stopOnMatch = false\n");

        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.2.newLabels = {l} catalog\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.2.types = R,A,T\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.2.namePattern = ^(CategoryPage|ProductDetailPage|RecommendationsApi|BrowseCategory|ViewProduct|TBrowse)$\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.2.stopOnMatch = false\n");

        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.3.newLabels = {l} search\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.3.types = R,A,T\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.3.namePattern = ^(SearchCatalog.*|TSearch)$\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.3.stopOnMatch = false\n");

        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.4.newLabels = {l} checkout\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.4.types = R,A,T\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.4.namePattern = ^(AddToCart.*|UpdateShippingApi|SubmitOrderApi|CheckoutShipping|PlaceOrder|TOrder)$\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.4.stopOnMatch = false\n");

        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.5.newLabels = {l} static\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.5.types = R\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.5.namePattern = ^HomePage(BundleJs|HeroImg)$\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.labelingRules.5.stopOnMatch = false\n\n");

        // Request table colorization rules
        projectProps.append("# Request table colorization rules\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.requests.table.colorization.default.mean = 200 450 900\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.requests.table.colorization.default.percentile.p95.id = 95\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.requests.table.colorization.default.percentile.p95 = 400 800 1500\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.requests.table.colorization.checkout.matching.label = checkout\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.requests.table.colorization.checkout.mean = 350 700 1400\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.requests.table.colorization.checkout.percentile.p95.id = 95\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.requests.table.colorization.checkout.percentile.p95 = 600 1200 2000\n\n");

        // Stack-trace highlight include/exclude (default behavior plus custom storefront highlight)
        projectProps.append("com.xceptance.xlt.reportgenerator.errors.stackTraces.highlight.include = com.acme.storefront\n");
        projectProps.append("com.xceptance.xlt.reportgenerator.errors.stackTraces.highlight.exclude = org.junit, java, com.xceptance.xlt.engine\n\n");

        if (options.isIncludeScorecard())
        {
            projectProps.append(XltConstants.SCORECARD_CONFIG_FILE_PROPERTY).append(" = scorecard-config.json\n");
            copyResource("scorecard-config.json", configDir.resolve("scorecard-config.json"));
        }

        if (options.isIncludeExternalData())
        {
            copyResource("externaldataconfig.xml", configDir.resolve("externaldataconfig.xml"));
        }

        if (options.isIncludeXtcMetadata())
        {
            projectProps.append("\n# Synthetic XTC metadata\n");
            projectProps.append("com.xceptance.xtc.organization = acme-org\n");
            projectProps.append("com.xceptance.xtc.project = demo-store\n");
            projectProps.append("com.xceptance.xtc.loadtest.run.id = ").append(profile.xtcRunId).append('\n');
            projectProps.append("com.xceptance.xtc.loadtest.result.id = ").append(profile.xtcResultId).append('\n');
            projectProps.append("com.xceptance.xtc.loadtest.report.id = ").append(profile.xtcReportId).append('\n');
        }

        if (options.isIncludeRating())
        {
            projectProps.append("\n# Test rating\n");
            projectProps.append(XltConstants.PROPERTY_RATING_SCORE).append(" = ").append(profile.ratingScore).append('\n');
            projectProps.append(XltConstants.PROPERTY_RATING_SUMMARY).append(" = ")
                        .append(escapePropertyValue(profile.ratingSummary)).append('\n');
            projectProps.append(XltConstants.PROPERTY_RATING_EVALUATION).append(" = ")
                        .append(escapePropertyValue(profile.ratingEvaluation)).append('\n');
        }

        Files.writeString(configDir.resolve("project.properties"), projectProps.toString(), StandardCharsets.UTF_8);

        // test.properties (load profile + optional test comment)
        final String commentLine = options.isIncludeComment()
                                   ? "com.xceptance.xlt.loadtests.comment = " + escapePropertyValue(profile.testComment) + "\n"
                                   : "";
        final String testProps = String.format(Locale.US, """
            # Load test profile configuration
            com.xceptance.xlt.loadtests = TBrowse TSearch TOrder
            %s
            com.xceptance.xlt.loadtests.default.measurementPeriod = 5m
            com.xceptance.xlt.loadtests.default.rampUpPeriod = 30s
            com.xceptance.xlt.loadtests.default.shutdownPeriod = 15s

            com.xceptance.xlt.loadtests.TBrowse.users = 6
            com.xceptance.xlt.loadtests.TBrowse.arrivalRate = 5760
            TBrowse.com.xceptance.xlt.thinktime.action = 1500
            TBrowse.com.xceptance.xlt.thinktime.action.deviation = 250

            com.xceptance.xlt.loadtests.TSearch.users = 4
            com.xceptance.xlt.loadtests.TSearch.arrivalRate = 5280
            TSearch.com.xceptance.xlt.thinktime.action = 2000
            TSearch.com.xceptance.xlt.thinktime.action.deviation = 300

            com.xceptance.xlt.loadtests.TOrder.users = 2
            com.xceptance.xlt.loadtests.TOrder.iterations = 60
            TOrder.com.xceptance.xlt.thinktime.action = 2500
            TOrder.com.xceptance.xlt.thinktime.action.deviation = 400
            """, commentLine);
        Files.writeString(configDir.resolve("test.properties"), testProps, StandardCharsets.UTF_8);

        // secret.properties (exercises password/secret masking in configuration report)
        final String secretProps = """
            secret.apiToken = regression-secret-token-value
            storefront.db.password = regression-db-password-value
            """;
        Files.writeString(configDir.resolve("secret.properties"), secretProps, StandardCharsets.UTF_8);

        // jvmargs.cfg
        copyResource("jvmargs.cfg", configDir.resolve(XltConstants.JVM_PARAMETER_FILENAME));
    }

    private static void writeExternalDataFiles(final Path runDir, final RunProfile profile) throws IOException
    {
        final Path externalDir = runDir.resolve("external");
        Files.createDirectories(externalDir);

        // 1. Time-series server-metrics.csv (31 rows every 10s covering the exact 300s test window)
        final StringBuilder metrics = new StringBuilder();
        for (int i = 0; i <= 30; i++)
        {
            final long ts = profile.startTimeMs + i * 10_000L;
            final double wave = Math.sin(i * 0.45);
            final double cpu = round2((profile == RunProfile.RUN_3_REGRESSION ? 62.0 : profile == RunProfile.RUN_2_IMPROVED ? 34.0 : 44.0)
                                      + wave * 7.5);
            final double heap = round2(48.0 + (i * 0.35) + Math.cos(i * 0.3) * 3.0);
            final double dbP95 = round2((profile == RunProfile.RUN_3_REGRESSION ? 88.0 : profile == RunProfile.RUN_2_IMPROVED ? 22.0 : 32.0)
                                        + wave * 6.0);
            metrics.append(EXTERNAL_DATE_FMT.format(Instant.ofEpochMilli(ts)))
                   .append(',').append(cpu)
                   .append(',').append(heap)
                   .append(',').append(dbP95)
                   .append('\n');
        }
        Files.writeString(externalDir.resolve("server-metrics.csv"), metrics.toString(), StandardCharsets.UTF_8);

        // 2. Plain summary table tier-summary.csv
        final double apiAvg = round2(profile == RunProfile.RUN_3_REGRESSION ? 412.5 : profile == RunProfile.RUN_2_IMPROVED ? 148.2 : 196.4);
        final int apiErrors = profile == RunProfile.RUN_3_REGRESSION ? 7 : profile == RunProfile.RUN_2_IMPROVED ? 1 : 2;
        final String tierSummary = String.format(Locale.US, """
            Web Tier,%.1f,320,0,0.00
            API Tier,%.1f,250,%d,%.2f
            Database Tier,%.1f,570,0,0.00
            """,
            round2(140.0 * profile.browseLatencyFactor),
            apiAvg,
            apiErrors,
            round2((apiErrors * 100.0) / 250.0),
            round2(24.0 * profile.checkoutLatencyFactor));
        Files.writeString(externalDir.resolve("tier-summary.csv"), tierSummary, StandardCharsets.UTF_8);
    }

    // -------------------------------------------------------------------------
    // Agent JVM Telemetry (J records)
    // -------------------------------------------------------------------------

    private static void writeAgentJvmMonitor(final Path agentDir, final String agentName, final int agentIdx,
                                             final RunProfile profile, final DatasetOptions options)
        throws IOException
    {
        final List<Data> records = new ArrayList<>();
        long minorGcCount = 10 + agentIdx * 3L;
        long minorGcTime = 120 + agentIdx * 20L;
        long fullGcCount = 1;
        long fullGcTime = 45;

        for (int i = 0; i <= 30; i++)
        {
            final long ts = profile.startTimeMs + i * 10_000L;
            final double wave = Math.sin((i + agentIdx * 2) * 0.4);
            final double baseCpu = (profile == RunProfile.RUN_3_REGRESSION ? 34.0 : 26.0) + agentIdx * 3.0;
            final double cpuUsage = round2(baseCpu + wave * 6.0);
            final double totalCpuUsage = round2(cpuUsage + 14.0 + Math.cos(i * 0.3) * 4.0);

            final long totalHeap = 512L * 1024L * 1024L;
            final long usedHeap = (long) ((210 + (i % 6) * 24 + agentIdx * 12) * 1024L * 1024L);
            final double heapUsage = round2((usedHeap * 100.0) / totalHeap);
            final long committedMem = 640L * 1024L * 1024L;
            final double memUsage = round2(42.0 + (i % 6) * 2.5);

            final int minorDiff = (i % 3 == 0) ? 1 : 0;
            final int minorTimeDiff = minorDiff * 14;
            minorGcCount += minorDiff;
            minorGcTime += minorTimeDiff;

            final int fullDiff = (i == 15) ? 1 : 0;
            final int fullTimeDiff = fullDiff * 38;
            fullGcCount += fullDiff;
            fullGcTime += fullTimeDiff;

            final String jvmName = "Agent-" + agentName + "-10.0.0." + (agentIdx + 1) + "-8500";
            final JvmResourceUsageData jvm = new JvmResourceUsageData(jvmName);
            jvm.setAgentName(agentName);
            jvm.setTime(ts);
            jvm.setCpuUsage(cpuUsage);
            jvm.setCommittedMemorySize(committedMem);
            jvm.setMemoryUsage(memUsage);
            jvm.setUsedHeapSize(usedHeap);
            jvm.setTotalHeapSize(totalHeap);
            jvm.setHeapUsage(heapUsage);
            jvm.setRunnableThreadCount(6 + (i % 3));
            jvm.setBlockedThreadCount(profile == RunProfile.RUN_3_REGRESSION && i % 5 == 0 ? 1 : 0);
            jvm.setWaitingThreadCount(18 + (i % 4));
            jvm.setMinorGcCount(minorGcCount);
            jvm.setMinorGcTime(minorGcTime);
            jvm.setMinorGcCpuUsage(round2(minorDiff * 0.45));
            jvm.setFullGcCount(fullGcCount);
            jvm.setFullGcTime(fullGcTime);
            jvm.setFullGcCpuUsage(round2(fullDiff * 0.90));
            jvm.setMinorGcTimeDiff(minorTimeDiff);
            jvm.setFullGcTimeDiff(fullTimeDiff);
            jvm.setMinorGcCountDiff(minorDiff);
            jvm.setFullGcCountDiff(fullDiff);
            jvm.setTotalCpuUsage(totalCpuUsage);
            records.add(jvm);
        }

        final Path userDir = agentDir.resolve(JvmResourceUsageDataGenerator.RESULT_DIRECTORY_NAME).resolve("0");
        writeTimersFile(userDir, records, options.isGzipTimers());
    }

    // -------------------------------------------------------------------------
    // Scenarios: TBrowse, TSearch, TOrder
    // -------------------------------------------------------------------------

    private static void writeBrowseUser(final Path agentDir, final String agentName, final int agentIdx, final int userIdx,
                                        final RunProfile profile, final DatasetOptions options, final Counters counters)
        throws IOException
    {
        final String testCase = "TBrowse";
        final String userNumber = Integer.toString(userIdx);
        final Path userDir = agentDir.resolve(testCase).resolve(userNumber);
        final List<Data> records = new ArrayList<>();

        final int iterations = 80;
        final long stepMs = (RUN_DURATION_MS - 12_000L) / iterations;

        for (int iter = 0; iter < iterations; iter++)
        {
            final int seed = agentIdx * 1000 + userIdx * 200 + iter;
            final long txStart = profile.startTimeMs + 800L + (agentIdx * 450L) + (userIdx * 900L) + iter * stepMs;
            long cursor = txStart;

            // Action 1: OpenHomePage (HTML + JS + Hero WebP + PageLoadTimings + WebVitals)
            final long homeActionStart = cursor;
            final int homeHtmlMs = scaled(195 + jitter(seed, 55), profile.browseLatencyFactor);
            records.add(buildRequest("HomePageHtml.1", cursor, homeHtmlMs, false, 200, "GET",
                                     "https://shop.acme-demo.test/", "text/html",
                                     840, 42_500, (agentIdx == 0 ? "10.10.1.11" : "10.10.1.12"),
                                     "10.10.1.11|10.10.1.12", seed));
            counters.requests++;
            cursor += homeHtmlMs + 15;

            final int jsMs = scaled(72 + jitter(seed + 1, 24), profile.browseLatencyFactor);
            records.add(buildRequest("HomePageBundleJs.1", cursor, jsMs, false, 200, "GET",
                                     "https://cdn.acme-demo.test/assets/app.min.js", "application/javascript",
                                     620, 68_200, "10.30.3.31", "10.30.3.31|10.30.3.32", seed + 1));
            counters.requests++;
            cursor += jsMs + 10;

            final int imgMs = scaled(58 + jitter(seed + 2, 20), profile.browseLatencyFactor);
            records.add(buildRequest("HomePageHeroImg.1", cursor, imgMs, false, 200, "GET",
                                     "https://cdn.acme-demo.test/media/hero.webp", "image/webp",
                                     590, 94_800, "10.30.3.32", "10.30.3.31|10.30.3.32", seed + 2));
            counters.requests++;
            cursor += imgMs + 20;

            final int homeActionMs = (int) (cursor - homeActionStart);
            records.add(buildAction("OpenHomePage", homeActionStart, homeActionMs, false));
            counters.actions++;

            // Page Load Timings (P) and Web Vitals (W) on every 2nd iteration
            if (iter % 2 == 0)
            {
                records.add(buildPageLoadTiming("OpenHomePage [FirstPaint]", homeActionStart + 40,
                                                scaled(290 + jitter(seed + 3, 70), profile.webVitalsFactor)));
                records.add(buildPageLoadTiming("OpenHomePage [LoadEventEnd]", homeActionStart + 40,
                                                scaled(980 + jitter(seed + 4, 180), profile.webVitalsFactor)));
                counters.pageLoadTimings += 2;

                records.add(buildWebVital("OpenHomePage [LCP]", homeActionStart + 60,
                                          round2((1850 + jitter(seed + 5, 350)) * profile.webVitalsFactor)));
                records.add(buildWebVital("OpenHomePage [CLS]", homeActionStart + 60,
                                          round2(Math.min(0.32, (0.06 + (iter % 5) * 0.015) * profile.webVitalsFactor))));
                records.add(buildWebVital("OpenHomePage [INP]", homeActionStart + 60,
                                          round2((115 + jitter(seed + 6, 45)) * profile.webVitalsFactor)));
                records.add(buildWebVital("OpenHomePage [FCP]", homeActionStart + 60,
                                          round2((920 + jitter(seed + 7, 210)) * profile.webVitalsFactor)));
                records.add(buildWebVital("OpenHomePage [TTFB]", homeActionStart + 60,
                                          round2((homeHtmlMs * 0.78))));
                counters.webVitals += 5;
            }

            // Custom Value (V): CacheHitRatio
            final double cacheHit = profile == RunProfile.RUN_2_IMPROVED ? 94.5 - (iter % 4) * 0.8
                                    : profile == RunProfile.RUN_3_REGRESSION ? 79.0 - (iter % 5) * 1.2
                                    : 87.5 - (iter % 4) * 0.9;
            records.add(buildCustomValue("CacheHitRatio", cursor, round2(cacheHit)));
            counters.customValues++;

            cursor += 250; // short deterministic think time

            // Action 2: BrowseCategory (HTML + Recommendations JSON with occasional 404 soft failure in regression)
            final long catActionStart = cursor;
            final int catMs = scaled(230 + jitter(seed + 8, 65), profile.browseLatencyFactor);
            records.add(buildRequest("CategoryPage.1", cursor, catMs, false, 200, "GET",
                                     "https://shop.acme-demo.test/c/outdoor?page=" + ((iter % 3) + 1), "text/html",
                                     910, 38_400, "10.10.1.11", "10.10.1.11|10.10.1.12", seed + 8));
            counters.requests++;
            cursor += catMs + 15;

            final boolean rec404 = (profile == RunProfile.RUN_3_REGRESSION && agentIdx == 0 && userIdx == 0 && iter == 12);
            final int recMs = scaled(125 + jitter(seed + 9, 40), profile.browseLatencyFactor);
            records.add(buildRequest("RecommendationsApi.1", cursor, recMs, rec404, rec404 ? 404 : 200, "GET",
                                     "https://api.acme-demo.test/api/v1/recommendations?cat=outdoor", "application/json",
                                     740, rec404 ? 210 : 6_450, "10.20.2.21", "10.20.2.21|10.20.2.22", seed + 9));
            counters.requests++;
            if (rec404)
            {
                counters.requestErrors++;
            }
            cursor += recMs + 20;

            records.add(buildAction("BrowseCategory", catActionStart, (int) (cursor - catActionStart), false));
            counters.actions++;

            // Event (E): CacheMiss on select iterations
            if (iter == 5 || (profile == RunProfile.RUN_3_REGRESSION && iter == 14))
            {
                records.add(buildEvent("CacheMiss", cursor, testCase, "Category recommendations cache miss for key 'outdoor:v2'"));
                counters.events++;
            }

            cursor += 200;

            // Action 3: ViewProduct (occasional 302 redirect + CDN origin-miss outlier spikes for split-axis charts)
            final long pdpStart = cursor;
            final boolean redirect = (iter == 7 || iter == 31);
            final int pdpOutlierMs = getProductDetailOutlierMs(profile, agentIdx, userIdx, iter);
            final int pdpMs = (pdpOutlierMs > 0) ? pdpOutlierMs
                                                 : scaled(265 + jitter(seed + 10, 75), profile.browseLatencyFactor);
            records.add(buildRequest("ProductDetailPage.1", cursor, pdpMs, false, redirect ? 302 : 200, "GET",
                                     "https://shop.acme-demo.test/p/sku-420" + (iter % 5), "text/html",
                                     890, redirect ? 340 : 46_900, "10.10.1.12", "10.10.1.11|10.10.1.12", seed + 10));
            counters.requests++;
            if (pdpMs >= 3000)
            {
                counters.slowRequests++;
            }
            cursor += pdpMs + 25;

            records.add(buildAction("ViewProduct", pdpStart, (int) (cursor - pdpStart), false));
            counters.actions++;

            if (iter % 4 == 0)
            {
                records.add(buildPageLoadTiming("ViewProduct [DomContentLoaded]", pdpStart + 35,
                                                scaled(420 + jitter(seed + 11, 90), profile.webVitalsFactor)));
                records.add(buildPageLoadTiming("ViewProduct [LoadEventEnd]", pdpStart + 35,
                                                scaled(1140 + jitter(seed + 12, 200), profile.webVitalsFactor)));
                counters.pageLoadTimings += 2;

                records.add(buildWebVital("ViewProduct [LCP]", pdpStart + 50,
                                          round2((2150 + jitter(seed + 13, 380)) * profile.webVitalsFactor)));
                records.add(buildWebVital("ViewProduct [CLS]", pdpStart + 50,
                                          round2(Math.min(0.28, (0.08 + (iter % 4) * 0.02) * profile.webVitalsFactor))));
                records.add(buildWebVital("ViewProduct [INP]", pdpStart + 50,
                                          round2((140 + jitter(seed + 14, 55)) * profile.webVitalsFactor)));
                records.add(buildWebVital("ViewProduct [FCP]", pdpStart + 50,
                                          round2((1050 + jitter(seed + 15, 220)) * profile.webVitalsFactor)));
                records.add(buildWebVital("ViewProduct [TTFB]", pdpStart + 50,
                                          round2(pdpMs * 0.80)));
                counters.webVitals += 5;
            }

            // Transaction record (T)
            final TransactionData tx = new TransactionData(testCase);
            tx.setTime(txStart);
            tx.setRunTime((int) (cursor - txStart));
            tx.setFailed(false);
            records.add(tx);
            counters.transactions++;
        }

        writeTimersFile(userDir, records, options.isGzipTimers());
    }

    private static void writeSearchUser(final Path agentDir, final String agentName, final int agentIdx, final int userIdx,
                                        final RunProfile profile, final DatasetOptions options, final Counters counters)
        throws IOException
    {
        final String testCase = "TSearch";
        final String userNumber = Integer.toString(userIdx);
        final Path userDir = agentDir.resolve(testCase).resolve(userNumber);
        final List<Data> records = new ArrayList<>();

        final int iterations = 110;
        final long stepMs = (RUN_DURATION_MS - 12_000L) / iterations;

        for (int iter = 0; iter < iterations; iter++)
        {
            final int seed = 5000 + agentIdx * 1000 + userIdx * 300 + iter;
            final long txStart = profile.startTimeMs + 1_000L + (agentIdx * 500L) + (userIdx * 1_050L) + iter * stepMs;
            long cursor = txStart;

            // Action 1: OpenHomePage
            final long homeStart = cursor;
            final int homeMs = scaled(188 + jitter(seed, 50), profile.browseLatencyFactor);
            records.add(buildRequest("HomePageHtml.1", cursor, homeMs, false, 200, "GET",
                                     "https://shop.acme-demo.test/", "text/html",
                                     830, 42_100, "10.10.1.11", "10.10.1.11|10.10.1.12", seed));
            counters.requests++;
            cursor += homeMs + 20;

            records.add(buildAction("OpenHomePage", homeStart, (int) (cursor - homeStart), false));
            counters.actions++;

            cursor += 200;

            // Action 2: SearchCatalog (with split-axis outlier spikes across runs & validation errors in RUN_3_REGRESSION)
            final long searchStart = cursor;
            final int searchOutlierMs = getSearchOutlierMs(profile, agentIdx, userIdx, iter);
            final boolean isOutlierSpike = searchOutlierMs > 0;
            final boolean isSearchFailure = isSearchFailure(profile, agentIdx, userIdx, iter);

            final int searchMs = isOutlierSpike ? searchOutlierMs
                                                : scaled(260 + jitter(seed + 1, 90), profile.searchLatencyFactor);

            final int statusCode = isSearchFailure ? 500 : 200;
            records.add(buildRequest("SearchCatalogApi.1", cursor, searchMs, isSearchFailure, statusCode, "GET",
                                     "https://api.acme-demo.test/api/v1/search?q=hiking-boots&sort=relevance", "application/json",
                                     780, isSearchFailure ? 320 : 18_400,
                                     (agentIdx == 0 ? "10.20.2.21" : "10.20.2.22"),
                                     "10.20.2.21|10.20.2.22", seed + 1));
            counters.requests++;
            if (isSearchFailure)
            {
                counters.requestErrors++;
            }
            if (searchMs >= 3000)
            {
                counters.slowRequests++;
            }
            cursor += searchMs + 25;

            records.add(buildAction("SearchCatalog", searchStart, (int) (cursor - searchStart), isSearchFailure));
            counters.actions++;
            if (isSearchFailure)
            {
                counters.actionErrors++;
            }

            // Events: SlowQueryWarning
            if (isOutlierSpike || (iter == 10 && profile != RunProfile.RUN_2_IMPROVED))
            {
                records.add(buildEvent("SlowQueryWarning", cursor, testCase,
                                       "Search backend exceeded 1000 ms soft threshold for query 'hiking-boots'"));
                counters.events++;
            }

            final TransactionData tx = new TransactionData(testCase);
            tx.setTime(txStart);
            tx.setRunTime((int) (cursor - txStart));
            if (isSearchFailure)
            {
                final String dumpDir = Long.toString(txStart);
                tx.setFailed(true);
                tx.setFailedActionName("SearchCatalog");
                tx.setFailureStackTrace(
                    "com.acme.storefront.StorefrontValidationException: Empty search result grid for query 'hiking-boots'\n"
                        + "\tat com.acme.storefront.actions.SearchCatalog.postValidate(SearchCatalog.java:84)\n"
                        + "\tat com.xceptance.xlt.api.actions.AbstractAction.run(AbstractAction.java:320)\n"
                        + "\tat com.acme.storefront.tests.TSearch.test(TSearch.java:52)\n"
                        + "\tat org.junit.runners.model.FrameworkMethod$1.runReflectiveCall(FrameworkMethod.java:59)\n"
                        + "\tat com.xceptance.xlt.engine.XltEngine.execute(XltEngine.java:142)");
                tx.setTestUserNumber(userNumber);
                tx.setDirectoryName(dumpDir);
                writeResultBrowserDump(userDir, dumpDir, testCase, "SearchCatalog",
                                       "Empty search result grid for query 'hiking-boots'",
                                       "https://api.acme-demo.test/api/v1/search?q=hiking-boots&sort=relevance", 500);
                counters.transactionErrors++;
                counters.resultBrowserDumps++;
            }
            else
            {
                tx.setFailed(false);
            }
            records.add(tx);
            counters.transactions++;
        }

        writeTimersFile(userDir, records, options.isGzipTimers());
    }

    private static void writeOrderUser(final Path agentDir, final String agentName, final int agentIdx, final int userIdx,
                                       final RunProfile profile, final DatasetOptions options, final Counters counters)
        throws IOException
    {
        final String testCase = "TOrder";
        final String userNumber = Integer.toString(userIdx);
        final Path userDir = agentDir.resolve(testCase).resolve(userNumber);
        final List<Data> records = new ArrayList<>();
        final StringBuilder orderLogCsv = new StringBuilder();

        if (options.isIncludeCustomLogs() && agentIdx == 0 && userIdx == 0)
        {
            orderLogCsv.append(CustomLogsReportProvider.CUSTOM_DATA_HEADER_MARKER).append('\n');
            orderLogCsv.append("timestamp,agent,orderId,totalUsd\n");
        }

        final int iterations = 60;
        final long stepMs = (RUN_DURATION_MS - 20_000L) / iterations;

        for (int iter = 0; iter < iterations; iter++)
        {
            final int seed = 9000 + agentIdx * 1000 + iter;
            final long txStart = profile.startTimeMs + 3_000L + (agentIdx * 1_100L) + iter * stepMs;
            long cursor = txStart;

            // Action 1: AddToCart (POST)
            final long cartStart = cursor;
            final int cartMs = scaled(190 + jitter(seed, 50), profile.checkoutLatencyFactor * 0.75);
            records.add(buildRequest("AddToCartApi.1", cursor, cartMs, false, 200, "POST",
                                     "https://api.acme-demo.test/api/v1/cart/items", "application/json",
                                     1_240, 2_890, "10.20.2.21", "10.20.2.21|10.20.2.22", seed));
            counters.requests++;
            cursor += cartMs + 20;

            records.add(buildAction("AddToCart", cartStart, (int) (cursor - cartStart), false));
            counters.actions++;

            // Custom Timer (C): CartTaxCalculation
            final CustomData taxTimer = new CustomData("CartTaxCalculation");
            taxTimer.setTime(cursor);
            taxTimer.setRunTime(scaled(38 + jitter(seed + 1, 16), profile.checkoutLatencyFactor * 0.8));
            taxTimer.setFailed(false);
            records.add(taxTimer);
            counters.customTimers++;

            // Custom Values (V): CartItemCount & OrderTotalAmount
            final int itemCount = 1 + (iter % 4);
            final double orderTotal = round2(39.95 * itemCount + (iter % 3) * 12.50);
            records.add(buildCustomValue("CartItemCount", cursor, itemCount));
            records.add(buildCustomValue("OrderTotalAmount", cursor, orderTotal));
            counters.customValues += 2;

            cursor += 220;

            // Action 2: CheckoutShipping (PUT) — SocketTimeoutException errors in RUN_3_REGRESSION
            final boolean shippingTimeout = isShippingTimeout(profile, agentIdx, iter);
            final long shipStart = cursor;
            final int shipMs = shippingTimeout ? 4_200
                                               : scaled(240 + jitter(seed + 2, 70), profile.checkoutLatencyFactor * 0.85);
            records.add(buildRequest("UpdateShippingApi.1", cursor, shipMs, shippingTimeout, shippingTimeout ? 500 : 200, "PUT",
                                     "https://api.acme-demo.test/api/v1/checkout/shipping", "application/json",
                                     1_480, shippingTimeout ? 280 : 3_120, "10.20.2.22", "10.20.2.21|10.20.2.22", seed + 2));
            counters.requests++;
            if (shippingTimeout)
            {
                counters.requestErrors++;
            }
            if (shipMs >= 3000)
            {
                counters.slowRequests++;
            }
            cursor += shipMs + 25;

            records.add(buildAction("CheckoutShipping", shipStart, (int) (cursor - shipStart), shippingTimeout));
            counters.actions++;
            if (shippingTimeout)
            {
                counters.actionErrors++;
                final String dumpDir = Long.toString(txStart);
                final TransactionData tx = new TransactionData(testCase);
                tx.setTime(txStart);
                tx.setRunTime((int) (cursor - txStart));
                tx.setFailed(true);
                tx.setFailedActionName("CheckoutShipping");
                tx.setFailureStackTrace(
                    "java.net.SocketTimeoutException: Read timed out waiting for shipping rate service\n"
                        + "\tat java.base/java.net.SocketInputStream.read(SocketInputStream.java:186)\n"
                        + "\tat com.acme.storefront.client.ShippingApiClient.fetchRates(ShippingApiClient.java:118)\n"
                        + "\tat com.acme.storefront.actions.CheckoutShipping.execute(CheckoutShipping.java:63)\n"
                        + "\tat com.xceptance.xlt.api.actions.AbstractAction.run(AbstractAction.java:311)\n"
                        + "\tat com.acme.storefront.tests.TOrder.test(TOrder.java:74)");
                tx.setTestUserNumber(userNumber);
                tx.setDirectoryName(dumpDir);
                records.add(tx);
                writeResultBrowserDump(userDir, dumpDir, testCase, "CheckoutShipping",
                                       "Read timed out waiting for shipping rate service",
                                       "https://api.acme-demo.test/api/v1/checkout/shipping", 500);
                counters.transactions++;
                counters.transactionErrors++;
                counters.resultBrowserDumps++;
                continue;
            }

            cursor += 200;

            // Action 3: PlaceOrder (POST 201 or 503 failure, plus slow requests & split-axis outliers)
            final boolean placeOrderFailure = isPlaceOrderFailure(profile, agentIdx, iter);
            final int orderOutlierMs = getPlaceOrderOutlierMs(profile, agentIdx, iter);

            final long orderStart = cursor;
            final int orderMs = (orderOutlierMs > 0) ? orderOutlierMs
                                                     : scaled(495 + jitter(seed + 3, 130), profile.checkoutLatencyFactor);

            records.add(buildRequest("SubmitOrderApi.1", cursor, orderMs, placeOrderFailure, placeOrderFailure ? 503 : 201, "POST",
                                     "https://api.acme-demo.test/api/v1/checkout/submit", "application/json",
                                     2_150, placeOrderFailure ? 410 : 4_820, "10.20.2.22", "10.20.2.21|10.20.2.22", seed + 3));
            counters.requests++;
            if (placeOrderFailure)
            {
                counters.requestErrors++;
            }
            if (orderMs >= 3000)
            {
                counters.slowRequests++;
            }
            cursor += orderMs + 25;

            // Custom Timer (C): InventoryReservation (with lock-contention outlier spikes for custom-timers split-axis)
            final CustomData invTimer = new CustomData("InventoryReservation");
            invTimer.setTime(cursor);
            final int invOutlierMs = getInventoryOutlierMs(profile, agentIdx, iter);
            invTimer.setRunTime((invOutlierMs > 0) ? invOutlierMs
                                                   : scaled(62 + jitter(seed + 4, 24), profile.checkoutLatencyFactor * 0.9));
            invTimer.setFailed(placeOrderFailure);
            records.add(invTimer);
            counters.customTimers++;

            records.add(buildAction("PlaceOrder", orderStart, (int) (cursor - orderStart), placeOrderFailure));
            counters.actions++;
            if (placeOrderFailure)
            {
                counters.actionErrors++;
            }

            // Events: OutOfStock
            if (iter == 9 || (profile == RunProfile.RUN_3_REGRESSION && iter == 16))
            {
                records.add(buildEvent("OutOfStock", cursor, testCase,
                                       "Fallback warehouse selected for SKU-4202 due to primary stock depletion"));
                counters.events++;
            }

            final TransactionData tx = new TransactionData(testCase);
            tx.setTime(txStart);
            tx.setRunTime((int) (cursor - txStart));
            if (placeOrderFailure)
            {
                final String dumpDir = Long.toString(txStart);
                tx.setFailed(true);
                tx.setFailedActionName("PlaceOrder");
                tx.setFailureStackTrace(
                    "java.lang.AssertionError: Expected HTTP 201 from /api/v1/checkout/submit but got 503 Service Unavailable\n"
                        + "\tat org.junit.Assert.fail(Assert.java:89)\n"
                        + "\tat com.acme.storefront.actions.PlaceOrder.postValidate(PlaceOrder.java:102)\n"
                        + "\tat com.xceptance.xlt.api.actions.AbstractAction.run(AbstractAction.java:320)\n"
                        + "\tat com.acme.storefront.tests.TOrder.test(TOrder.java:81)\n"
                        + "\tat com.xceptance.xlt.engine.XltEngine.execute(XltEngine.java:142)");
                tx.setTestUserNumber(userNumber);
                tx.setDirectoryName(dumpDir);
                writeResultBrowserDump(userDir, dumpDir, testCase, "PlaceOrder",
                                       "Expected HTTP 201 from /api/v1/checkout/submit but got 503 Service Unavailable",
                                       "https://api.acme-demo.test/api/v1/checkout/submit", 503);
                counters.transactionErrors++;
                counters.resultBrowserDumps++;
            }
            else
            {
                tx.setFailed(false);
                if (options.isIncludeCustomLogs() && agentIdx == 0 && userIdx == 0 && iter < 10)
                {
                    orderLogCsv.append(txStart).append(',')
                               .append(agentName).append(',')
                               .append(String.format(Locale.US, "ORD-%s-%04d", profile.xtcRunId, iter + 1)).append(',')
                               .append(orderTotal).append('\n');
                }
            }
            records.add(tx);
            counters.transactions++;
        }

        writeTimersFile(userDir, records, options.isGzipTimers());

        if (options.isIncludeCustomLogs() && agentIdx == 0 && userIdx == 0)
        {
            Files.writeString(userDir.resolve(XltConstants.CUSTOM_LOG_PREFIX + "order_ids.csv"),
                              orderLogCsv.toString(), StandardCharsets.UTF_8);
        }
    }

    private static boolean isSearchFailure(final RunProfile profile, final int agentIdx, final int userIdx, final int iter)
    {
        if (profile != RunProfile.RUN_3_REGRESSION)
        {
            return false;
        }
        // 13 search failures spread across agents/users in RUN_3_REGRESSION
        if (agentIdx == 0 && userIdx == 0)
        {
            return iter == 17 || iter == 42 || iter == 68 || iter == 94;
        }
        if (agentIdx == 0 && userIdx == 1)
        {
            return iter == 25 || iter == 58 || iter == 83;
        }
        if (agentIdx == 1 && userIdx == 0)
        {
            return iter == 22 || iter == 51 || iter == 89;
        }
        return iter == 33 || iter == 64 || iter == 99;
    }

    private static boolean isShippingTimeout(final RunProfile profile, final int agentIdx, final int iter)
    {
        if (profile != RunProfile.RUN_3_REGRESSION)
        {
            return false;
        }
        // 14 shipping timeouts in RUN_3_REGRESSION (spread cleanly across the 5-minute window)
        return (agentIdx == 0 && (iter == 6 || iter == 14 || iter == 22 || iter == 30 || iter == 38 || iter == 46 || iter == 54))
            || (agentIdx == 1 && (iter == 9 || iter == 17 || iter == 25 || iter == 33 || iter == 41 || iter == 49 || iter == 57));
    }

    private static boolean isPlaceOrderFailure(final RunProfile profile, final int agentIdx, final int iter)
    {
        return switch (profile)
        {
            // 8 errors / 1040 tx = 0.77% (< 4% SLA -> PASSED)
            case RUN_1_BASELINE -> (agentIdx == 0 && (iter == 10 || iter == 24 || iter == 38 || iter == 52))
                                   || (agentIdx == 1 && (iter == 15 || iter == 29 || iter == 43 || iter == 56));
            // 4 errors / 1040 tx = 0.38% (< 4% SLA -> PASSED)
            case RUN_2_IMPROVED -> (agentIdx == 0 && (iter == 18 || iter == 44))
                                   || (agentIdx == 1 && (iter == 27 || iter == 51));
            // 18 PlaceOrder errors (+ 14 shipping + 13 search = 45 / 1040 = 4.33% >= 4% SLA -> FAILED)
            case RUN_3_REGRESSION ->
                (agentIdx == 0 && (iter == 4 || iter == 11 || iter == 18 || iter == 24 || iter == 32 || iter == 39 || iter == 45 || iter == 51 || iter == 58))
                    || (agentIdx == 1 && (iter == 7 || iter == 13 || iter == 20 || iter == 27 || iter == 34 || iter == 42 || iter == 48 || iter == 53 || iter == 59));
        };
    }

    private static int getProductDetailOutlierMs(final RunProfile profile, final int agentIdx, final int userIdx, final int iter)
    {
        if (profile == RunProfile.RUN_2_IMPROVED)
        {
            if (agentIdx == 0 && userIdx == 0 && iter == 18) return 1_650;
            if (agentIdx == 1 && userIdx == 1 && iter == 46) return 2_450;
            if (agentIdx == 0 && userIdx == 2 && iter == 68) return 3_100;
            return 0;
        }
        // Baseline & Regression: 6 isolated CDN origin-miss spikes across 480 samples (~24 samples / 5% window)
        // keeps moving P95 flat in the linear core so autoSplitOutliers renders a clean torn break + log upper lane
        if (agentIdx == 0 && userIdx == 0 && iter == 10) return 1_850;
        if (agentIdx == 1 && userIdx == 1 && iter == 24) return 2_650;
        if (agentIdx == 0 && userIdx == 2 && iter == 37) return 3_850;
        if (agentIdx == 1 && userIdx == 0 && iter == 50) return 5_200;
        if (agentIdx == 0 && userIdx == 1 && iter == 63) return 6_800;
        if (agentIdx == 1 && userIdx == 2 && iter == 74) return 8_400;
        return 0;
    }

    private static int getSearchOutlierMs(final RunProfile profile, final int agentIdx, final int userIdx, final int iter)
    {
        // 440 total samples (~22 samples per 5% moving window) -> single spikes leave moving P95 flat in core!
        return switch (profile)
        {
            case RUN_1_BASELINE ->
            {
                if (agentIdx == 0 && userIdx == 0 && iter == 18) yield 2_100;
                if (agentIdx == 1 && userIdx == 1 && iter == 45) yield 3_500;
                if (agentIdx == 0 && userIdx == 1 && iter == 72) yield 4_800;
                if (agentIdx == 1 && userIdx == 0 && iter == 96) yield 6_400;
                yield 0;
            }
            case RUN_2_IMPROVED ->
            {
                if (agentIdx == 0 && userIdx == 0 && iter == 28) yield 1_900;
                if (agentIdx == 1 && userIdx == 1 && iter == 76) yield 3_200;
                yield 0;
            }
            case RUN_3_REGRESSION ->
            {
                if (agentIdx == 0 && userIdx == 0 && iter == 12) yield 2_900;
                if (agentIdx == 1 && userIdx == 1 && iter == 31) yield 4_100;
                if (agentIdx == 0 && userIdx == 1 && iter == 50) yield 5_800;
                if (agentIdx == 1 && userIdx == 0 && iter == 69) yield 8_400;
                if (agentIdx == 0 && userIdx == 0 && iter == 88) yield 11_400;
                if (agentIdx == 1 && userIdx == 1 && iter == 102) yield 14_500;
                yield 0;
            }
        };
    }

    private static int getPlaceOrderOutlierMs(final RunProfile profile, final int agentIdx, final int iter)
    {
        // Lower-volume endpoint (120 samples): cluster 2 extreme spikes in one brief burst so < 8% of moving
        // windows are affected, keeping quantile92(coreP95) in the core and cleanly triggering ModernSplitRangeAxis.
        return switch (profile)
        {
            case RUN_1_BASELINE ->
            {
                if (agentIdx == 0 && iter == 35) yield 4_200;
                if (agentIdx == 1 && iter == 35) yield 6_400;
                yield 0;
            }
            case RUN_2_IMPROVED ->
            {
                if (agentIdx == 0 && iter == 34) yield 3_400;
                yield 0;
            }
            case RUN_3_REGRESSION ->
            {
                if (agentIdx == 0 && iter == 35) yield 12_600;
                if (agentIdx == 1 && iter == 35) yield 16_800;
                yield 0;
            }
        };
    }

    private static int getInventoryOutlierMs(final RunProfile profile, final int agentIdx, final int iter)
    {
        // Brief lock-contention spike burst so quantile92(coreP95) stays in core and autoSplitOutliers triggers!
        return switch (profile)
        {
            case RUN_1_BASELINE ->
            {
                if (agentIdx == 0 && iter == 35) yield 820;
                if (agentIdx == 1 && iter == 35) yield 1_350;
                yield 0;
            }
            case RUN_2_IMPROVED -> 0;
            case RUN_3_REGRESSION ->
            {
                if (agentIdx == 0 && iter == 35) yield 1_850;
                if (agentIdx == 1 && iter == 35) yield 2_600;
                yield 0;
            }
        };
    }

    // -------------------------------------------------------------------------
    // Record Builders & Serialization
    // -------------------------------------------------------------------------

    private static RequestData buildRequest(final String name, final long time, final int runtimeMs, final boolean failed,
                                            final int responseCode, final String httpMethod, final String url,
                                            final String contentType, final int bytesSent, final int bytesReceived,
                                            final String usedIp, final String ipAddresses, final int seed)
    {
        final RequestData r = new RequestData(name);
        r.setTime(time);
        r.setRunTime(runtimeMs);
        r.setFailed(failed);
        r.setResponseCode(responseCode);
        r.setHttpMethod(httpMethod);
        r.setUrl(url);
        r.setContentType(contentType);
        r.setBytesSent(bytesSent);
        r.setBytesReceived(bytesReceived);

        // Realistic, consistent network breakdown summing cleanly inside runtimeMs
        final int dns = (seed % 5 == 0) ? 6 : 0;
        final int connect = (seed % 5 == 0) ? 14 : 0;
        final int send = Math.min(4, Math.max(1, runtimeMs / 50));
        final int receive = Math.max(2, Math.min(45, runtimeMs / 10));
        final int busy = Math.max(1, runtimeMs - dns - connect - send - receive);
        final int ttfb = connect + send + busy;
        final int ttlb = ttfb + receive;

        r.setDnsTime(dns);
        r.setConnectTime(connect);
        r.setSendTime(send);
        r.setServerBusyTime(busy);
        r.setReceiveTime(receive);
        r.setTimeToFirstBytes(ttfb);
        r.setTimeToLastBytes(ttlb);
        r.setRequestId(String.format(Locale.US, "req-%06d", seed));
        r.setResponseId(String.format(Locale.US, "resp-%06d", seed));
        r.setIpAddresses(ipAddresses.split("\\|"));
        r.setUsedIpAddress(usedIp);

        return r;
    }

    private static ActionData buildAction(final String name, final long time, final int runtimeMs, final boolean failed)
    {
        final ActionData a = new ActionData(name);
        a.setTime(time);
        a.setRunTime(runtimeMs);
        a.setFailed(failed);
        return a;
    }

    private static PageLoadTimingData buildPageLoadTiming(final String name, final long time, final int runtimeMs)
    {
        final PageLoadTimingData p = new PageLoadTimingData(name);
        p.setTime(time);
        p.setRunTime(runtimeMs);
        p.setFailed(false);
        return p;
    }

    private static WebVitalData buildWebVital(final String name, final long time, final double value)
    {
        final WebVitalData w = new WebVitalData(name);
        w.setTime(time);
        w.setValue(value);
        return w;
    }

    private static CustomValue buildCustomValue(final String name, final long time, final double value)
    {
        final CustomValue v = new CustomValue(name);
        v.setTime(time);
        v.setValue(value);
        return v;
    }

    private static EventData buildEvent(final String name, final long time, final String testCaseName, final String message)
    {
        final EventData e = new EventData(name);
        e.setTime(time);
        e.setTestCaseName(testCaseName);
        e.setMessage(message);
        return e;
    }

    private static void writeTimersFile(final Path userDir, final List<Data> records, final boolean gzip) throws IOException
    {
        Files.createDirectories(userDir);
        final Path file = userDir.resolve(gzip ? "timers.csv.gz" : "timers.csv");

        if (gzip)
        {
            try (BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(file)), StandardCharsets.UTF_8)))
            {
                writeRecords(writer, records);
            }
        }
        else
        {
            try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8))
            {
                writeRecords(writer, records);
            }
        }
    }

    private static void writeRecords(final BufferedWriter writer, final List<Data> records) throws IOException
    {
        for (final Data record : records)
        {
            writer.write(CsvUtils.encode(record.toList()).toString());
            writer.write('\n');
        }
    }

    private static void writeResultBrowserDump(final Path userDir, final String dumpDirName, final String testCase,
                                               final String actionName, final String errorMessage, final String url,
                                               final int statusCode)
        throws IOException
    {
        final Path dumpDir = userDir.resolve(XltConstants.DUMP_OUTPUT_DIR).resolve(dumpDirName);
        final Path responsesDir = dumpDir.resolve("responses");
        Files.createDirectories(responsesDir);

        final String responseJson = String.format(Locale.US, """
            {
              "status": %d,
              "error": "%s",
              "action": "%s",
              "url": "%s"
            }
            """, statusCode, errorMessage.replace("\"", "\\\""), actionName, url);
        Files.writeString(responsesDir.resolve("0000-response.json"), responseJson, StandardCharsets.UTF_8);

        final String html = String.format(Locale.US, """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8">
              <title>XLT Result Browser — %s / %s</title>
            </head>
            <body>
              <h1>Synthetic Result Browser Dump</h1>
              <p><strong>Test Case:</strong> %s</p>
              <p><strong>Failed Action:</strong> %s</p>
              <p><strong>HTTP Status:</strong> %d</p>
              <p><strong>URL:</strong> %s</p>
              <p><strong>Error:</strong> %s</p>
              <p><a href="responses/0000-response.json">View JSON Response</a></p>
            </body>
            </html>
            """, testCase, actionName, testCase, actionName, statusCode, url, errorMessage);
        Files.writeString(dumpDir.resolve("index.html"), html, StandardCharsets.UTF_8);
    }

    // -------------------------------------------------------------------------
    // Deterministic Math & Resource Helpers
    // -------------------------------------------------------------------------

    private static int jitter(final int seed, final int amplitude)
    {
        // Deterministic pseudo-wave in [-amplitude/2, +amplitude/2]
        final double wave = Math.sin(seed * 1.7320508) * 0.65 + Math.cos(seed * 0.6180339) * 0.35;
        return (int) Math.round(wave * (amplitude / 2.0));
    }

    private static int scaled(final int baseMs, final double factor)
    {
        return Math.max(5, (int) Math.round(baseMs * factor));
    }

    private static double round2(final double value)
    {
        return Math.round(value * 100.0) / 100.0;
    }

    private static String escapePropertyValue(final String raw)
    {
        if (raw == null || raw.isEmpty())
        {
            return "";
        }
        final StringBuilder sb = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++)
        {
            final char c = raw.charAt(i);
            switch (c)
            {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20 || c > 0x7F)
                    {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", Integer.valueOf(c)));
                    }
                    else
                    {
                        sb.append(c);
                    }
                    break;
            }
        }
        return sb.toString();
    }

    private static void copyResource(final String resourceName, final Path destination) throws IOException
    {
        try (InputStream in = ReportRegressionDatasetGenerator.class.getResourceAsStream(RESOURCE_BASE + resourceName))
        {
            if (in == null)
            {
                throw new IOException("Missing regression resource on classpath: " + RESOURCE_BASE + resourceName);
            }
            Files.write(destination, in.readAllBytes());
        }
    }

    private static final class Counters
    {
        int transactions;
        int transactionErrors;
        int actions;
        int actionErrors;
        int requests;
        int requestErrors;
        int slowRequests;
        int customTimers;
        int customValues;
        int pageLoadTimings;
        int webVitals;
        int events;
        int resultBrowserDumps;
    }
}
