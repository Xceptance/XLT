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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import org.apache.commons.io.FileUtils;
import org.apache.commons.vfs2.FileObject;
import org.apache.commons.vfs2.VFS;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.engine.XltEngine;
import com.xceptance.xlt.report.ReportGenerator;
import com.xceptance.xlt.report.diffreport.DiffReportGeneratorConfiguration;
import com.xceptance.xlt.report.diffreport.DiffReportGeneratorMain;
import com.xceptance.xlt.report.pdf.PdfReportGenerator;
import com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator.DatasetOptions;
import com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator.GeneratedRunSummary;
import com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator.RunProfile;
import com.xceptance.xlt.report.trendreport.TrendReportGeneratorConfiguration;
import com.xceptance.xlt.report.trendreport.TrendReportGeneratorMain;
import com.xceptance.xlt.report.util.JFreeChartUtils;
import com.xceptance.xlt.report.util.TaskManager;

/**
 * End-to-end regression test suite powered by {@link ReportRegressionDatasetGenerator}.
 * <p>
 * Exercises both <b>Modern</b> and <b>Classic</b> UI rendering across:
 * <ul>
 * <li>Single-run load reports (with/without Scorecard, with/without PDF, with charts)</li>
 * <li>Comparison (Diff) reports via {@link DiffReportGeneratorMain}</li>
 * <li>Multi-run Trend reports ({@code N = 3}) via {@link TrendReportGeneratorMain}</li>
 * </ul>
 */
public class ReportRegressionTest
{
    public static final String OUTPUT_DIR_PROPERTY = "xlt.regression.outputDir";

    public static final String DEFAULT_OUTPUT_DIR = "target/report-regression";

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final List<String> SINGLE_RUN_HTML_PAGES_NO_SCORECARD = List.of(
        "index.html",
        "transactions.html",
        "actions.html",
        "requests.html",
        "slowest-requests.html",
        "custom-timers.html",
        "custom-values.html",
        "page-load-timings.html",
        "web-vitals.html",
        "agents.html",
        "errors.html",
        "events.html",
        "network.html",
        "external.html",
        "configuration.html"
    );

    private static final List<String> MODERN_COMPARISON_HTML_PAGES = List.of(
        "index.html",
        "transactions.html",
        "actions.html",
        "requests.html",
        "network.html",
        "errors.html",
        "events.html",
        "configuration.html",
        "custom-timers.html",
        "custom-values.html",
        "page-load-timings.html",
        "web-vitals.html"
    );

    private static final List<String> CLASSIC_DIFF_HTML_PAGES = List.of(
        "index.html",
        "transactions.html",
        "actions.html",
        "requests.html",
        "page-load-timings.html",
        "web-vitals.html",
        "custom-timers.html",
        "custom-values.html"
    );

    private static final List<String> CLASSIC_TREND_HTML_PAGES = List.of(
        "index.html",
        "transactions.html",
        "actions.html",
        "requests.html",
        "page-load-timings.html",
        "custom-timers.html"
    );

    private static Locale savedLocale;
    private static File outputRoot;
    private static File resultsRoot;
    private static File reportsRoot;
    private static Map<RunProfile, GeneratedRunSummary> fullRuns;
    private static Path noScorecardResultsDir;
    private static File modernRun1ReportDir;
    private static File modernRun2ReportDir;
    private static File modernRun3ReportDir;
    private static File classicRun1ReportDir;
    private static File classicRun2ReportDir;
    private static File classicRun3ReportDir;

    @BeforeClass
    public static void generateCanonicalDatasetAndReports() throws Exception
    {
        savedLocale = Locale.getDefault();
        Locale.setDefault(Locale.US);

        outputRoot = new File(System.getProperty(OUTPUT_DIR_PROPERTY, DEFAULT_OUTPUT_DIR)).getAbsoluteFile();
        FileUtils.deleteQuietly(outputRoot);
        resultsRoot = new File(outputRoot, "results");
        reportsRoot = new File(outputRoot, "reports");
        FileUtils.forceMkdir(resultsRoot);
        FileUtils.forceMkdir(reportsRoot);

        fullRuns = ReportRegressionDatasetGenerator.generateAllRuns(resultsRoot.toPath(), DatasetOptions.full());

        noScorecardResultsDir = new File(resultsRoot, "run-1-baseline-no-scorecard").toPath();
        ReportRegressionDatasetGenerator.generateRun(noScorecardResultsDir, RunProfile.RUN_1_BASELINE, DatasetOptions.withoutScorecard());

        // Generate all 3 canonical runs with full charts in BOTH Modern and Classic UI modes:
        // - run-1-baseline: charts + scorecard (PASSED), NO PDF
        // - run-2-improved: charts + scorecard (PASSED), NO PDF
        // - run-3-regression: charts + scorecard (FAILED) + PDF
        modernRun1ReportDir = prepareReportDir("modern-run-1-baseline");
        runSingleReport(fullRuns.get(RunProfile.RUN_1_BASELINE).getResultDirectory(), modernRun1ReportDir, false, null);

        modernRun2ReportDir = prepareReportDir("modern-run-2-improved");
        runSingleReport(fullRuns.get(RunProfile.RUN_2_IMPROVED).getResultDirectory(), modernRun2ReportDir, false, null);

        modernRun3ReportDir = prepareReportDir("modern-run-3-regression");
        runSingleReport(fullRuns.get(RunProfile.RUN_3_REGRESSION).getResultDirectory(), modernRun3ReportDir, true, null);

        classicRun1ReportDir = prepareReportDir("classic-run-1-baseline");
        runSingleReport(fullRuns.get(RunProfile.RUN_1_BASELINE).getResultDirectory(), classicRun1ReportDir, false, classicUiProps());

        classicRun2ReportDir = prepareReportDir("classic-run-2-improved");
        runSingleReport(fullRuns.get(RunProfile.RUN_2_IMPROVED).getResultDirectory(), classicRun2ReportDir, false, classicUiProps());

        classicRun3ReportDir = prepareReportDir("classic-run-3-regression");
        runSingleReport(fullRuns.get(RunProfile.RUN_3_REGRESSION).getResultDirectory(), classicRun3ReportDir, true, classicUiProps());
    }

    @AfterClass
    public static void restoreJvmGlobalState()
    {
        // Intentionally preserve target/report-regression/ on disk after the test run for browser inspection
        // (cleaned before rendering at the start of @BeforeClass and in prepareReportDir).
        // Restore only in-memory JVM global state so subsequent tests in the same JVM are unpolluted.
        if (savedLocale != null)
        {
            Locale.setDefault(savedLocale);
        }
        XltEngine.reset();
        JFreeChartUtils.resetModernDefaults();
        TaskManager.getInstance().setMaximumThreadCount(Runtime.getRuntime().availableProcessors());
    }

    @Test
    public void testDeterminism_TwoGenerationsProduceIdenticalCsvs() throws Exception
    {
        final Path dirA = tempFolder.newFolder("det-a").toPath();
        final Path dirB = tempFolder.newFolder("det-b").toPath();

        final DatasetOptions plainOpts = DatasetOptions.full().withGzipTimers(false);
        final GeneratedRunSummary sumA = ReportRegressionDatasetGenerator.generateRun(dirA, RunProfile.RUN_1_BASELINE, plainOpts);
        final GeneratedRunSummary sumB = ReportRegressionDatasetGenerator.generateRun(dirB, RunProfile.RUN_1_BASELINE, plainOpts);

        assertEquals(sumA.getTransactionCount(), sumB.getTransactionCount());
        assertEquals(sumA.getTransactionErrors(), sumB.getTransactionErrors());
        assertEquals(sumA.getRequestCount(), sumB.getRequestCount());
        assertEquals(sumA.getRequestErrors(), sumB.getRequestErrors());
        assertEquals(sumA.getEventCount(), sumB.getEventCount());

        final String csvA = Files.readString(dirA.resolve("ac0001_us-east_00/TOrder/0/timers.csv"), StandardCharsets.UTF_8);
        final String csvB = Files.readString(dirB.resolve("ac0001_us-east_00/TOrder/0/timers.csv"), StandardCharsets.UTF_8);
        assertEquals("Uncompressed timers.csv must be bit-for-bit identical across runs", csvA, csvB);
    }

    // -------------------------------------------------------------------------
    // Modern Single-Run Reports
    // -------------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_RegressionWithChartsScorecardAndPdf() throws Exception
    {
        final GeneratedRunSummary expected = fullRuns.get(RunProfile.RUN_3_REGRESSION);

        // 1. Core files & all 16 modern HTML pages (including scorecard.html)
        assertTrue("testreport.xml must exist", new File(modernRun3ReportDir, XltConstants.LOAD_REPORT_XML_FILENAME).isFile());
        assertTrue("scorecard.xml must exist", new File(modernRun3ReportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).isFile());
        assertTrue("scorecard.html must exist", new File(modernRun3ReportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).isFile());
        assertTrue("ai-data.md must exist", new File(modernRun3ReportDir, "ai-data.md").isFile());
        assertTrue("custom_data_logs/order_ids.zip must exist", new File(modernRun3ReportDir, "custom_data_logs/order_ids.zip").isFile());

        for (final String page : SINGLE_RUN_HTML_PAGES_NO_SCORECARD)
        {
            assertTrue("Missing modern page: " + page, new File(modernRun3ReportDir, page).isFile());
        }

        // 2. Valid standalone PDF report
        assertValidPdf(new File(modernRun3ReportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME));

        // 3. Charts & time-series JSON (transaction/request/action/custom/error/event WebP charts + dynamic zoom JSON)
        assertTrue("Transaction chart for TOrder must exist", new File(modernRun3ReportDir, "charts/transactions/TOrder.webp").isFile());
        assertTrue("Transaction chart for TSearch must exist", new File(modernRun3ReportDir, "charts/transactions/TSearch.webp").isFile());
        assertTrue("Action chart for SearchCatalog must exist", new File(modernRun3ReportDir, "charts/actions/SearchCatalog.webp").isFile());
        assertTrue("Request chart for SubmitOrderApi must exist", new File(modernRun3ReportDir, "charts/requests/SubmitOrderApi.webp").isFile());
        assertTrue("Request chart for SearchCatalogApi must exist", new File(modernRun3ReportDir, "charts/requests/SearchCatalogApi.webp").isFile());
        assertTrue("Request chart for ProductDetailPage must exist", new File(modernRun3ReportDir, "charts/requests/ProductDetailPage.webp").isFile());
        assertTrue("Custom timer chart for InventoryReservation must exist", new File(modernRun3ReportDir, "charts/custom/InventoryReservation.webp").isFile());
        assertTrue("Error overview chart must exist", new File(modernRun3ReportDir, "charts/Errors.webp").isFile());
        assertTrue("Events chart must exist", new File(modernRun3ReportDir, "charts/Events.webp").isFile());
        assertTrue("Request JSON for SubmitOrderApi must exist",
                   new File(modernRun3ReportDir, "charts/requests/SubmitOrderApi.json").isFile());
        assertTrue("Request JS wrapper for offline file:/// ECharts must exist",
                   new File(modernRun3ReportDir, "charts/requests/SubmitOrderApi.js").isFile());
        assertTrue("External data config must be copied into report config dir",
                   new File(modernRun3ReportDir, "config/externaldataconfig.xml").isFile());
        final File externalChartsDir = new File(modernRun3ReportDir, "charts/external");
        final File[] externalWebps = externalChartsDir.listFiles((d, n) -> n.endsWith(".webp"));
        assertTrue("External charts directory must contain generated WebP charts",
                   externalWebps != null && externalWebps.length >= 2);

        // 4. Metadata bundle (js/report-meta.js)
        final Map<String, Object> meta = parseJsGlobal(new File(modernRun3ReportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(ReportRegressionDatasetGenerator.PROJECT_NAME, meta.get("projectName"));
        assertEquals(Boolean.TRUE, meta.get("chartsGenerated"));
        assertEquals(Boolean.TRUE, meta.get("agentChartsGenerated"));
        assertEquals(Boolean.TRUE, meta.get("aiDataGenerated"));
        assertEquals(Boolean.TRUE, meta.get("pdfReportGenerated"));
        final Map<String, Object> rgConfig = (Map<String, Object>) meta.get("reportGeneratorConfig");
        assertNotNull("XLT_META.reportGeneratorConfig must be emitted", rgConfig);
        assertEquals(Boolean.TRUE, rgConfig.get("dynamicChartsEnabled"));
        assertNotNull("timeZoneLabel must be emitted", rgConfig.get("timeZoneLabel"));
        assertNotNull("timeZoneOffset must be emitted", rgConfig.get("timeZoneOffset"));
        assertEquals(900, ((Number) rgConfig.get("chartWidth")).intValue());
        assertEquals(400, ((Number) rgConfig.get("chartHeight")).intValue());

        // Verify UTF-8 em-dash preservation (no ISO-8859-1 mojibake)
        final List<String> metaComments = (List<String>) meta.get("comments");
        assertFalse("meta.comments must be populated", metaComments.isEmpty());
        assertTrue("Comment must preserve Unicode em-dash U+2014",
                   metaComments.get(0).contains("\u2014"));
        assertFalse("Comment must NOT contain ISO-8859-1 mojibake",
                    metaComments.get(0).contains("\u00e2\u0080\u0094"));

        // Verify distinct per-agent keys & chart directories (no "Agent" overwrite collision)
        final Map<String, Object> agentsBundle = parseJsGlobal(new File(modernRun3ReportDir, "js/agents-data.js"), "XLT_AGENTS");
        final List<Map<String, Object>> agentItems = (List<Map<String, Object>>) agentsBundle.get("items");
        final Set<String> agentKeys = new HashSet<>();
        int nonAggAgents = 0;
        for (final Map<String, Object> ag : agentItems)
        {
            final String key = String.valueOf(ag.get("key"));
            assertTrue("Duplicate agent key in agents-data.js: " + key, agentKeys.add(key));
            if (!Boolean.TRUE.equals(ag.get("isAggregate")))
            {
                nonAggAgents++;
                final String chartBase = String.valueOf(ag.get("chartBase"));
                assertTrue("Agent CpuUsage chart must exist for " + chartBase,
                           new File(modernRun3ReportDir, "charts/agents/" + chartBase + "/CpuUsage.webp").isFile());
            }
        }
        assertEquals("Expected 2 distinct non-aggregate agents", 2, nonAggAgents);

        // Verify Load Profile think times are populated (> 0 ms)
        final Map<String, Object> cfgBundleForThink = parseJsGlobal(new File(modernRun3ReportDir, "js/config-data.js"), "XLT_CONFIG");
        final List<Map<String, Object>> loadProfileEntries = (List<Map<String, Object>>) cfgBundleForThink.get("loadProfile");
        assertEquals(3, loadProfileEntries.size());
        for (final Map<String, Object> lp : loadProfileEntries)
        {
            assertTrue("Expected positive thinkTime for " + lp.get("name"),
                       ((Number) lp.get("thinkTime")).intValue() > 0);
        }

        final Map<String, Object> xtc = (Map<String, Object>) meta.get("xtc");
        assertNotNull("XTC metadata must be populated", xtc);
        assertEquals("acme-org", xtc.get("organization"));
        assertEquals("demo-store", xtc.get("project"));
        assertEquals("REG-03", xtc.get("loadTestId"));

        final Map<String, Object> scorecardSummary = (Map<String, Object>) meta.get("scorecard");
        assertNotNull("Scorecard summary must be present in meta", scorecardSummary);
        assertEquals(Boolean.TRUE, scorecardSummary.get("present"));
        assertEquals("FAILED", scorecardSummary.get("result"));

        final Map<String, Object> counts = (Map<String, Object>) meta.get("counts");
        assertEquals(3, ((Number) counts.get("transactions")).intValue());
        assertEquals(7, ((Number) counts.get("actions")).intValue());
        assertEquals(10, ((Number) counts.get("requests")).intValue());
        assertEquals(2, ((Number) counts.get("customTimers")).intValue());
        assertEquals(3, ((Number) counts.get("customValues")).intValue());
        assertEquals(1, ((Number) counts.get("customLogs")).intValue());
        assertEquals(4, ((Number) counts.get("pageLoadTimings")).intValue());
        assertEquals(2, ((Number) counts.get("webVitals")).intValue());
        assertEquals(2, ((Number) counts.get("agents")).intValue());
        assertEquals(expected.getTransactionErrors(), ((Number) counts.get("transactionErrors")).intValue());
        assertEquals(expected.getActionErrors(), ((Number) counts.get("actionErrors")).intValue());
        assertEquals(expected.getRequestErrors(), ((Number) counts.get("requestErrors")).intValue());
        assertEquals(expected.getEventCount(), ((Number) counts.get("events")).intValue());
        assertEquals(expected.getSlowRequestCount(), ((Number) counts.get("slowestRequests")).intValue());
        assertEquals(3, ((Number) counts.get("hosts")).intValue());
        assertTrue("External data sections/charts must be populated",
                   ((Number) counts.get("externalCharts")).intValue() > 0);

        // 5. Errors bundle: 3 distinct transaction error signatures + clickable Result Browser directoryHints
        final Map<String, Object> errors = parseJsGlobal(new File(modernRun3ReportDir, "js/errors-data.js"), "XLT_ERRORS");
        final List<Map<String, Object>> txErrors = (List<Map<String, Object>>) errors.get("incidents");
        assertEquals("Regression run must have 3 distinct transaction error signatures", 3, txErrors.size());
        int totalDirectoryHints = 0;
        for (final Map<String, Object> err : txErrors)
        {
            final List<String> dirs = (List<String>) err.get("directories");
            assertNotNull("Each transaction error must carry Result Browser directoryHints", dirs);
            assertFalse("Each transaction error must link at least 1 Result Browser dump", dirs.isEmpty());
            assertTrue("Directory hints per error must respect directoryLimitPerError (10)", dirs.size() <= 10);
            totalDirectoryHints += dirs.size();
        }
        assertTrue("Expected at least 3 Result Browser dump links across signatures", totalDirectoryHints >= 3);

        // 6. Requests & Custom Timers bundles: labels applied & multi-tier extreme outliers preserved for split-axis charts
        final Map<String, Object> requests = parseJsGlobal(new File(modernRun3ReportDir, "js/requests-data.js"), "XLT_REQUESTS");
        final List<Map<String, Object>> reqItems = (List<Map<String, Object>>) requests.get("items");
        final Map<String, Object> submitOrder = findItemByName(reqItems, "SubmitOrderApi");
        assertNotNull("SubmitOrderApi must be present (index '.1' removed)", submitOrder);
        assertEquals(List.of("checkout"), submitOrder.get("labels"));
        assertEquals(16_800, ((Number) submitOrder.get("max")).intValue());

        final Map<String, Object> searchApi = findItemByName(reqItems, "SearchCatalogApi");
        assertNotNull("SearchCatalogApi must be present", searchApi);
        assertEquals(14_500, ((Number) searchApi.get("max")).intValue());

        final Map<String, Object> pdpReq = findItemByName(reqItems, "ProductDetailPage");
        assertNotNull("ProductDetailPage must be present", pdpReq);
        assertEquals(8_400, ((Number) pdpReq.get("max")).intValue());

        final Map<String, Object> customTimers = parseJsGlobal(new File(modernRun3ReportDir, "js/custom-timers-data.js"), "XLT_CUSTOM_TIMERS");
        final List<Map<String, Object>> ctItems = (List<Map<String, Object>>) customTimers.get("items");
        final Map<String, Object> invRes = findItemByName(ctItems, "InventoryReservation");
        assertNotNull("InventoryReservation custom timer must be present", invRes);
        assertEquals(2_600, ((Number) invRes.get("max")).intValue());

        // 7. Config bundle: secret properties masked, load profile + jvmargs + rating present
        final Map<String, Object> configBundle = parseJsGlobal(new File(modernRun3ReportDir, "js/config-data.js"), "XLT_CONFIG");
        final String rawConfigJson = OBJECT_MAPPER.writeValueAsString(configBundle);
        assertFalse("secret.apiToken raw value must be masked", rawConfigJson.contains("regression-secret-token-value"));
        assertFalse("storefront.db.password raw value must be masked", rawConfigJson.contains("regression-db-password-value"));
        final List<Map<String, Object>> loadProfile = (List<Map<String, Object>>) configBundle.get("loadProfile");
        assertEquals("Load profile must list all 3 test cases", 3, loadProfile.size());

        // 8. Network bundle: methods, response codes, content types, hosts, IPs
        final Map<String, Object> network = parseJsGlobal(new File(modernRun3ReportDir, "js/network-data.js"), "XLT_NETWORK");
        assertTrue("Multiple HTTP methods must be recorded", ((List<?>) network.get("methods")).size() >= 3);
        assertTrue("Multiple HTTP status codes must be recorded", ((List<?>) network.get("responseCodes")).size() >= 5);
        assertTrue("Multiple content types must be recorded", ((List<?>) network.get("contentTypes")).size() >= 4);
        assertTrue("Multiple target IPs must be recorded", ((List<?>) network.get("ips")).size() >= 4);

        // 9. Scorecard bundle
        final Map<String, Object> scorecard = parseJsGlobal(new File(modernRun3ReportDir, "js/scorecard-data.js"), "XLT_SCORECARD");
        assertNotNull("js/scorecard-data.js must exist when scorecard is configured", scorecard);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_BaselineAndImprovedWithScorecardAndWithoutPdf() throws Exception
    {
        for (final File reportDir : List.of(modernRun1ReportDir, modernRun2ReportDir))
        {
            assertTrue("scorecard.xml must exist in " + reportDir.getName(),
                       new File(reportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).isFile());
            assertTrue("scorecard.html must exist in " + reportDir.getName(),
                       new File(reportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).isFile());
            assertTrue("Charts must exist in " + reportDir.getName(),
                       new File(reportDir, "charts/requests/All Requests.webp").isFile());
            assertFalse("load-report.pdf must NOT exist when --pdf is disabled",
                        new File(reportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).exists());

            final Map<String, Object> meta = parseJsGlobal(new File(reportDir, "js/report-meta.js"), "XLT_META");
            assertEquals(Boolean.TRUE, meta.get("chartsGenerated"));
            assertEquals(Boolean.FALSE, meta.get("pdfReportGenerated"));

            final Map<String, Object> scorecardSummary = (Map<String, Object>) meta.get("scorecard");
            assertNotNull("Scorecard summary must be present", scorecardSummary);
            assertEquals(Boolean.TRUE, scorecardSummary.get("present"));
            assertEquals("PASSED", scorecardSummary.get("result"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_WithoutScorecardAndWithoutPdf() throws Exception
    {
        final File reportDir = prepareReportDir("modern-no-scorecard-no-pdf");
        runSingleReport(noScorecardResultsDir, reportDir, false, null, true);

        for (final String page : SINGLE_RUN_HTML_PAGES_NO_SCORECARD)
        {
            assertTrue("Missing modern page without scorecard: " + page, new File(reportDir, page).isFile());
        }
        assertFalse("scorecard.xml must NOT exist when scorecard is disabled",
                    new File(reportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).exists());
        assertFalse("scorecard.html must NOT exist when scorecard is disabled",
                    new File(reportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).exists());
        assertFalse("js/scorecard-data.js must NOT exist when scorecard is disabled",
                    new File(reportDir, "js/scorecard-data.js").exists());
        assertFalse("load-report.pdf must NOT exist when PDF is disabled",
                    new File(reportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).exists());

        final Map<String, Object> meta = parseJsGlobal(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.FALSE, meta.get("chartsGenerated"));
        final Map<String, Object> scorecardSummary = (Map<String, Object>) meta.get("scorecard");
        assertNotNull("meta.scorecard object must be present with present=false", scorecardSummary);
        assertEquals(Boolean.FALSE, scorecardSummary.get("present"));
        assertEquals(Boolean.FALSE, meta.get("pdfReportGenerated"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_WithoutScorecardWithPdf() throws Exception
    {
        final File reportDir = prepareReportDir("modern-no-scorecard-with-pdf");
        runSingleReport(noScorecardResultsDir, reportDir, true, null, true);

        assertFalse("scorecard.xml must NOT exist", new File(reportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).exists());
        assertFalse("scorecard.html must NOT exist", new File(reportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).exists());
        assertValidPdf(new File(reportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME));

        final Map<String, Object> meta = parseJsGlobal(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.FALSE, meta.get("chartsGenerated"));
        final Map<String, Object> scorecardSummary = (Map<String, Object>) meta.get("scorecard");
        assertNotNull(scorecardSummary);
        assertEquals(Boolean.FALSE, scorecardSummary.get("present"));
        assertEquals(Boolean.TRUE, meta.get("pdfReportGenerated"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_WithoutRatingAndWithoutComment() throws Exception
    {
        final Path resultsDir = new File(resultsRoot, "run-1-no-rating-no-comment").toPath();
        ReportRegressionDatasetGenerator.generateRun(resultsDir, RunProfile.RUN_1_BASELINE,
                                                     DatasetOptions.full().withRating(false).withComment(false));

        final File reportDir = prepareReportDir("modern-no-rating-no-comment");
        runSingleReport(resultsDir, reportDir, false, null, true);

        final Map<String, Object> meta = parseJsGlobal(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.FALSE, meta.get("chartsGenerated"));
        assertTrue("meta.comments must be empty", ((List<?>) meta.get("comments")).isEmpty());

        final Map<String, Object> overview = parseJsGlobal(new File(reportDir, "js/overview-data.js"), "XLT_OVERVIEW");
        assertTrue("overview.comments must be empty", ((List<?>) overview.get("comments")).isEmpty());
        assertNull("overview.rating must be omitted when rating is disabled", overview.get("rating"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_CommentOnlyWithoutRating() throws Exception
    {
        final Path resultsDir = new File(resultsRoot, "run-1-comment-only").toPath();
        ReportRegressionDatasetGenerator.generateRun(resultsDir, RunProfile.RUN_1_BASELINE,
                                                     DatasetOptions.full().withRating(false).withComment(true));

        final File reportDir = prepareReportDir("modern-comment-only");
        runSingleReport(resultsDir, reportDir, false, null, true);

        final Map<String, Object> meta = parseJsGlobal(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.FALSE, meta.get("chartsGenerated"));
        assertFalse("meta.comments must be populated", ((List<?>) meta.get("comments")).isEmpty());

        final Map<String, Object> overview = parseJsGlobal(new File(reportDir, "js/overview-data.js"), "XLT_OVERVIEW");
        assertFalse("overview.comments must be populated", ((List<?>) overview.get("comments")).isEmpty());
        assertNull("overview.rating must be omitted when rating is disabled", overview.get("rating"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_RatingOnlyWithoutComment() throws Exception
    {
        final Path resultsDir = new File(resultsRoot, "run-1-rating-only").toPath();
        ReportRegressionDatasetGenerator.generateRun(resultsDir, RunProfile.RUN_1_BASELINE,
                                                     DatasetOptions.full().withRating(true).withComment(false));

        final File reportDir = prepareReportDir("modern-rating-only");
        runSingleReport(resultsDir, reportDir, false, null, true);

        final Map<String, Object> meta = parseJsGlobal(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.FALSE, meta.get("chartsGenerated"));
        assertTrue("meta.comments must be empty", ((List<?>) meta.get("comments")).isEmpty());

        final Map<String, Object> overview = parseJsGlobal(new File(reportDir, "js/overview-data.js"), "XLT_OVERVIEW");
        assertTrue("overview.comments must be empty", ((List<?>) overview.get("comments")).isEmpty());
        final Map<String, Object> rating = (Map<String, Object>) overview.get("rating");
        assertNotNull("overview.rating must be populated when rating is enabled", rating);
        assertEquals("4", rating.get("score"));
        assertEquals("Baseline release candidate", rating.get("summary"));
    }

    // -------------------------------------------------------------------------
    // Classic Single-Run Reports (All 3 Runs + Config Variants)
    // -------------------------------------------------------------------------

    @Test
    public void testClassicSingleRun_AllThreeRunsWithChartsAndScorecard() throws Exception
    {
        for (final File classicDir : List.of(classicRun1ReportDir, classicRun2ReportDir, classicRun3ReportDir))
        {
            for (final String page : SINGLE_RUN_HTML_PAGES_NO_SCORECARD)
            {
                assertTrue("Missing classic page " + page + " in " + classicDir.getName(), new File(classicDir, page).isFile());
            }
            assertTrue("Classic scorecard.html must exist", new File(classicDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).isFile());
            assertTrue("Classic scorecard.xml must exist", new File(classicDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).isFile());
            assertTrue("Classic ai-data.md must exist", new File(classicDir, "ai-data.md").isFile());
            assertTrue("Classic CSS must exist", new File(classicDir, "css/default.css").isFile());
            assertTrue("Classic TOrder chart must exist", new File(classicDir, "charts/transactions/TOrder.webp").isFile());
            assertTrue("Classic SubmitOrderApi chart must exist", new File(classicDir, "charts/requests/SubmitOrderApi.webp").isFile());
            assertFalse("Modern js/report-meta.js must NOT exist in classic mode", new File(classicDir, "js/report-meta.js").exists());
        }

        // Verify classic external charts render at classic height 300 (900x300 @ 1x), not modern 400
        final File[] classicExtCharts = new File(classicRun1ReportDir, "charts/external").listFiles((d, n) -> n.endsWith(".webp"));
        assertNotNull("Classic external charts dir must exist", classicExtCharts);
        assertTrue("Classic external charts must be generated", classicExtCharts.length >= 1);
        final BufferedImage extImg = ImageIO.read(classicExtCharts[0]);
        assertNotNull("Classic external WebP must be readable", extImg);
        assertEquals("Classic external chart width must be 900", 900, extImg.getWidth());
        assertEquals("Classic external chart height must be 300", 300, extImg.getHeight());

        assertFalse("Classic run-1 should not have PDF", new File(classicRun1ReportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).exists());
        assertFalse("Classic run-2 should not have PDF", new File(classicRun2ReportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).exists());
        assertValidPdf(new File(classicRun3ReportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME));
    }

    @Test
    public void testClassicSingleRun_WithoutScorecardAndWithoutPdf() throws Exception
    {
        final File classicDir = prepareReportDir("classic-no-scorecard-no-pdf");
        runSingleReport(noScorecardResultsDir, classicDir, false, classicUiProps(), true);

        for (final String page : SINGLE_RUN_HTML_PAGES_NO_SCORECARD)
        {
            assertTrue("Missing classic page without scorecard: " + page, new File(classicDir, page).isFile());
        }
        assertFalse("scorecard.xml must NOT exist", new File(classicDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).exists());
        assertFalse("scorecard.html must NOT exist", new File(classicDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).exists());
        assertFalse("load-report.pdf must NOT exist", new File(classicDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).exists());
        assertFalse("Modern js/report-meta.js must NOT exist", new File(classicDir, "js/report-meta.js").exists());
    }

    @Test
    public void testClassicSingleRun_WithoutScorecardWithPdf() throws Exception
    {
        final File classicDir = prepareReportDir("classic-no-scorecard-with-pdf");
        runSingleReport(noScorecardResultsDir, classicDir, true, classicUiProps(), true);

        assertFalse("scorecard.xml must NOT exist", new File(classicDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).exists());
        assertFalse("scorecard.html must NOT exist", new File(classicDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).exists());
        assertFalse("Modern js/report-meta.js must NOT exist", new File(classicDir, "js/report-meta.js").exists());
        assertValidPdf(new File(classicDir, PdfReportGenerator.DEFAULT_PDF_FILENAME));
    }

    // -------------------------------------------------------------------------
    // Modern & Classic Comparison (Diff) Reports via DiffReportGeneratorMain
    // -------------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    public void testModernDiffReport_BaselineVsRegression() throws Exception
    {
        final File diffOutDir = prepareReportDir("diff-modern");
        runJavaCli(DiffReportGeneratorMain.class,
                   Map.of(),
                   "-D" + DiffReportGeneratorConfiguration.PROP_UI_MODE + "=modern",
                   "-o", diffOutDir.getAbsolutePath(),
                   modernRun1ReportDir.getAbsolutePath(),
                   modernRun3ReportDir.getAbsolutePath());

        assertTrue("diffreport.xml must exist", new File(diffOutDir, XltConstants.DIFF_REPORT_XML_FILENAME).isFile());
        assertTrue(XltConstants.COMPARISON_SNAPSHOT_FILENAME + " must exist",
                   new File(diffOutDir, XltConstants.COMPARISON_SNAPSHOT_FILENAME).isFile());
        for (final String page : MODERN_COMPARISON_HTML_PAGES)
        {
            assertTrue("Missing modern diff HTML page: " + page, new File(diffOutDir, page).isFile());
        }

        final Map<String, Object> meta = parseJsGlobal(new File(diffOutDir, "js/report-meta.js"), "XLT_META");
        assertEquals("comparison", meta.get("reportType"));
        assertEquals("diff", meta.get("reportKind"));
        final List<Map<String, Object>> runs = (List<Map<String, Object>>) meta.get("runs");
        assertEquals(2, runs.size());
        assertEquals("PASSED", ((Map<String, Object>) runs.get(0).get("scorecard")).get("result"));
        assertEquals("FAILED", ((Map<String, Object>) runs.get(1).get("scorecard")).get("result"));

        // Verify both regression (TOrder slower) and speedup (TBrowse faster) are visible in comparison transactions
        final Map<String, Object> txData = parseJsGlobal(new File(diffOutDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        final List<Map<String, Object>> txItems = (List<Map<String, Object>>) txData.get("items");

        final Map<String, Object> orderItem = findItemByName(txItems, "TOrder");
        final Map<String, Object> browseItem = findItemByName(txItems, "TBrowse");
        assertNotNull("TOrder must exist in diff transactions", orderItem);
        assertNotNull("TBrowse must exist in diff transactions", browseItem);

        final List<Map<String, Object>> orderRuns = (List<Map<String, Object>>) orderItem.get("runs");
        final double orderBaselineMean = ((Number) orderRuns.get(0).get("mean")).doubleValue();
        final double orderRegressionMean = ((Number) orderRuns.get(1).get("mean")).doubleValue();
        assertTrue("TOrder mean must regress significantly (baseline=" + orderBaselineMean + ", reg=" + orderRegressionMean + ")",
                   orderRegressionMean > orderBaselineMean * 1.8);

        final List<Map<String, Object>> browseRuns = (List<Map<String, Object>>) browseItem.get("runs");
        final double browseBaselineMean = ((Number) browseRuns.get(0).get("mean")).doubleValue();
        final double browseRegressionMean = ((Number) browseRuns.get(1).get("mean")).doubleValue();
        assertTrue("TBrowse mean must improve slightly vs baseline so Top Movers shows both directions",
                   browseRegressionMean < browseBaselineMean);
    }

    @Test
    public void testClassicDiffReport_BaselineVsRegression() throws Exception
    {
        final File diffOutDir = prepareReportDir("diff-classic");
        runJavaCli(DiffReportGeneratorMain.class,
                   Map.of(DiffReportGeneratorConfiguration.PROP_UI_MODE, "classic"),
                   "-o", diffOutDir.getAbsolutePath(),
                   classicRun1ReportDir.getAbsolutePath(),
                   classicRun3ReportDir.getAbsolutePath());

        assertTrue("diffreport.xml must exist", new File(diffOutDir, XltConstants.DIFF_REPORT_XML_FILENAME).isFile());
        for (final String page : CLASSIC_DIFF_HTML_PAGES)
        {
            assertTrue("Missing classic diff HTML page: " + page, new File(diffOutDir, page).isFile());
        }
        assertTrue("Classic diff CSS must exist", new File(diffOutDir, "css/default.css").isFile());
        assertFalse("Modern js/report-meta.js must NOT exist in classic diff mode",
                    new File(diffOutDir, "js/report-meta.js").exists());
        assertFalse("Modern " + XltConstants.COMPARISON_SNAPSHOT_FILENAME + " must NOT exist in classic diff mode",
                    new File(diffOutDir, XltConstants.COMPARISON_SNAPSHOT_FILENAME).exists());

        final String txHtml = Files.readString(new File(diffOutDir, "transactions.html").toPath(), StandardCharsets.UTF_8);
        assertTrue("Classic diff transactions.html must contain TOrder", txHtml.contains("TOrder"));
        assertTrue("Classic diff transactions.html must contain TBrowse", txHtml.contains("TBrowse"));
    }

    // -------------------------------------------------------------------------
    // Modern & Classic Trend Reports (N = 3) via TrendReportGeneratorMain
    // -------------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    public void testModernTrendReport_ThreeRunProgression() throws Exception
    {
        final File trendOutDir = prepareReportDir("trend-modern");
        runJavaCli(TrendReportGeneratorMain.class,
                   Map.of(TrendReportGeneratorConfiguration.PROP_UI_MODE, "modern"),
                   "-o", trendOutDir.getAbsolutePath(),
                   modernRun1ReportDir.getAbsolutePath(),
                   modernRun2ReportDir.getAbsolutePath(),
                   modernRun3ReportDir.getAbsolutePath());

        assertTrue("trendreport.xml must exist", new File(trendOutDir, XltConstants.TREND_REPORT_XML_FILENAME).isFile());
        assertTrue(XltConstants.COMPARISON_SNAPSHOT_FILENAME + " must exist",
                   new File(trendOutDir, XltConstants.COMPARISON_SNAPSHOT_FILENAME).isFile());
        for (final String page : MODERN_COMPARISON_HTML_PAGES)
        {
            assertTrue("Missing modern trend HTML page: " + page, new File(trendOutDir, page).isFile());
        }

        final Map<String, Object> meta = parseJsGlobal(new File(trendOutDir, "js/report-meta.js"), "XLT_META");
        assertEquals("comparison", meta.get("reportType"));
        assertEquals("trend", meta.get("reportKind"));
        final List<Map<String, Object>> runs = (List<Map<String, Object>>) meta.get("runs");
        assertEquals(3, runs.size());
        assertEquals("PASSED", ((Map<String, Object>) runs.get(0).get("scorecard")).get("result"));
        assertEquals("PASSED", ((Map<String, Object>) runs.get(1).get("scorecard")).get("result"));
        assertEquals("FAILED", ((Map<String, Object>) runs.get(2).get("scorecard")).get("result"));

        // Verify V-shaped progression across the 3 runs on TOrder: improved < baseline < regression
        final Map<String, Object> txData = parseJsGlobal(new File(trendOutDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        final List<Map<String, Object>> txItems = (List<Map<String, Object>>) txData.get("items");
        final Map<String, Object> orderItem = findItemByName(txItems, "TOrder");
        assertNotNull(orderItem);

        final List<Map<String, Object>> orderRuns = (List<Map<String, Object>>) orderItem.get("runs");
        final double m1 = ((Number) orderRuns.get(0).get("mean")).doubleValue();
        final double m2 = ((Number) orderRuns.get(1).get("mean")).doubleValue();
        final double m3 = ((Number) orderRuns.get(2).get("mean")).doubleValue();
        assertTrue("Expected V-shape mean latency (run2 < run1 < run3), got: " + m1 + ", " + m2 + ", " + m3,
                   m2 < m1 && m1 < m3);

        final int e1 = ((Number) orderRuns.get(0).get("errors")).intValue();
        final int e2 = ((Number) orderRuns.get(1).get("errors")).intValue();
        final int e3 = ((Number) orderRuns.get(2).get("errors")).intValue();
        assertTrue("Expected V-shape error progression (run2 < run1 < run3), got: " + e1 + ", " + e2 + ", " + e3,
                   e2 < e1 && e1 < e3);
    }

    @Test
    public void testClassicTrendReport_ThreeRunProgression() throws Exception
    {
        final File trendOutDir = prepareReportDir("trend-classic");
        runJavaCli(TrendReportGeneratorMain.class,
                   Map.of(TrendReportGeneratorConfiguration.PROP_UI_MODE, "classic"),
                   "-o", trendOutDir.getAbsolutePath(),
                   classicRun1ReportDir.getAbsolutePath(),
                   classicRun2ReportDir.getAbsolutePath(),
                   classicRun3ReportDir.getAbsolutePath());

        assertTrue("trendreport.xml must exist", new File(trendOutDir, XltConstants.TREND_REPORT_XML_FILENAME).isFile());
        for (final String page : CLASSIC_TREND_HTML_PAGES)
        {
            assertTrue("Missing classic trend HTML page: " + page, new File(trendOutDir, page).isFile());
        }
        assertTrue("Classic trend CSS must exist", new File(trendOutDir, "css/default.css").isFile());
        assertTrue("Classic trend chart for TOrder must exist",
                   new File(trendOutDir, "charts/transactions/TOrder_RunTime.webp").isFile());
        assertFalse("Modern js/report-meta.js must NOT exist in classic trend mode",
                    new File(trendOutDir, "js/report-meta.js").exists());
        assertFalse("Modern " + XltConstants.COMPARISON_SNAPSHOT_FILENAME + " must NOT exist in classic trend mode",
                    new File(trendOutDir, XltConstants.COMPARISON_SNAPSHOT_FILENAME).exists());

        final String txHtml = Files.readString(new File(trendOutDir, "transactions.html").toPath(), StandardCharsets.UTF_8);
        assertTrue("Classic trend transactions.html must contain TOrder", txHtml.contains("TOrder"));
        assertTrue("Classic trend transactions.html must contain TBrowse", txHtml.contains("TBrowse"));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static File prepareReportDir(final String name) throws IOException
    {
        final File dir = new File(reportsRoot, name);
        FileUtils.deleteQuietly(dir);
        FileUtils.forceMkdir(dir);
        return dir;
    }

    private static Properties classicUiProps()
    {
        final Properties props = new Properties();
        props.setProperty("com.xceptance.xlt.reportgenerator.ui", "classic");
        return props;
    }

    private static void runSingleReport(final Path resultsDir, final File outputDir, final boolean pdfReport, final Properties cliProps)
        throws Exception
    {
        runSingleReport(resultsDir, outputDir, pdfReport, cliProps, false);
    }

    private static void runSingleReport(final Path resultsDir, final File outputDir, final boolean pdfReport, final Properties cliProps,
                                        final boolean noCharts)
        throws Exception
    {
        final FileObject inputDirObj = VFS.getManager().resolveFile(resultsDir.toAbsolutePath().toString());
        final ReportGenerator generator = new ReportGenerator(inputDirObj, outputDir, noCharts, false, pdfReport,
                                                              null, cliProps, null, null, null, null);
        generator.generateReport(false);
    }

    private static void runJavaCli(final Class<?> mainClass, final Map<String, String> systemProps, final String... cliArgs)
        throws IOException, InterruptedException
    {
        final String javaBin = new File(System.getProperty("java.home"), "bin/java").getAbsolutePath();
        final String classpath = System.getProperty("java.class.path");
        final String xltHome = new File(".").getCanonicalPath();

        final List<String> cmd = new ArrayList<>();
        cmd.add(javaBin);
        cmd.add("-Djava.awt.headless=true");
        cmd.add("-XX:+IgnoreUnrecognizedVMOptions");
        cmd.add("--add-opens=java.base/java.lang.reflect=ALL-UNNAMED");
        cmd.add("--add-opens=java.base/java.text=ALL-UNNAMED");
        cmd.add("--add-opens=java.base/java.util=ALL-UNNAMED");
        cmd.add("--add-opens=java.desktop/java.awt.font=ALL-UNNAMED");
        cmd.add("-Dcom.xceptance.xlt.home=" + xltHome);
        for (final Map.Entry<String, String> entry : systemProps.entrySet())
        {
            cmd.add("-D" + entry.getKey() + "=" + entry.getValue());
        }
        cmd.add("-cp");
        cmd.add(classpath);
        cmd.add(mainClass.getName());
        cmd.addAll(List.of(cliArgs));

        final ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(new File(xltHome));
        pb.redirectErrorStream(true);

        final Process proc = pb.start();
        final String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        final boolean finished = proc.waitFor(90, TimeUnit.SECONDS);
        if (!finished)
        {
            proc.destroyForcibly();
            throw new AssertionError(mainClass.getSimpleName() + " timed out. Output:\n" + output);
        }
        assertEquals(mainClass.getSimpleName() + " exited with non-zero code. Output:\n" + output, 0, proc.exitValue());
    }

    private static void assertValidPdf(final File pdfFile) throws IOException
    {
        assertTrue("load-report.pdf must exist when --pdf is enabled", pdfFile.isFile());
        assertTrue("load-report.pdf must be non-empty", pdfFile.length() > 1024);
        try (PDDocument pdfDoc = PDDocument.load(pdfFile))
        {
            assertTrue("Generated PDF must contain at least 1 page", pdfDoc.getNumberOfPages() >= 1);
            final String pdfText = new PDFTextStripper().getText(pdfDoc);
            assertTrue("Generated PDF must render Unicode U+2264 (\u22641,000) via embedded Roboto instead of #1,000",
                       pdfText.contains("\u22641,000"));
            assertFalse("Generated PDF must NOT corrupt U+2264 into #1,000",
                        pdfText.contains("#1,000"));
            assertFalse("Generated PDF must NOT contain ISO-8859-1 em-dash mojibake",
                        pdfText.contains("\u00e2\u0080\u0094"));
        }
    }

    private static Map<String, Object> parseJsGlobal(final File jsFile, final String globalName) throws Exception
    {
        assertTrue("Expected JS bundle to exist: " + jsFile, jsFile.isFile());
        final String content = Files.readString(jsFile.toPath(), StandardCharsets.UTF_8).trim();
        final String prefix = "window." + globalName + " = ";
        assertTrue("Expected prefix '" + prefix + "' in " + jsFile.getName(), content.startsWith(prefix));
        String json = content.substring(prefix.length()).trim();
        if (json.endsWith(";"))
        {
            json = json.substring(0, json.length() - 1).trim();
        }
        return OBJECT_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
    }

    private static Map<String, Object> findItemByName(final List<Map<String, Object>> items, final String name)
    {
        for (final Map<String, Object> item : items)
        {
            if (name.equals(item.get("name")))
            {
                return item;
            }
        }
        return null;
    }
}
