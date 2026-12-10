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
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.apache.commons.vfs2.FileObject;
import org.apache.commons.vfs2.VFS;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.report.ReportGenerator;
import com.xceptance.xlt.report.diffreport.DiffReportGeneratorConfiguration;
import com.xceptance.xlt.report.diffreport.DiffReportGeneratorMain;
import com.xceptance.xlt.report.pdf.PdfReportGenerator;
import com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator.DatasetOptions;
import com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator.GeneratedRunSummary;
import com.xceptance.xlt.report.regression.ReportRegressionDatasetGenerator.RunProfile;
import com.xceptance.xlt.report.trendreport.TrendReportGeneratorConfiguration;
import com.xceptance.xlt.report.trendreport.TrendReportGeneratorMain;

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
    @ClassRule
    public static final TemporaryFolder TEMP_ROOT = new TemporaryFolder();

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

    private static Map<RunProfile, GeneratedRunSummary> fullRuns;
    private static Path noScorecardResultsDir;
    private static File run1ReportDir;
    private static File run2ReportDir;
    private static File run3ReportDir;

    @BeforeClass
    public static void generateCanonicalDatasetAndReports() throws Exception
    {
        Locale.setDefault(Locale.US);

        final Path datasetRoot = TEMP_ROOT.newFolder("regression-results").toPath();
        fullRuns = ReportRegressionDatasetGenerator.generateAllRuns(datasetRoot, DatasetOptions.full());

        noScorecardResultsDir = TEMP_ROOT.newFolder("regression-results-no-scorecard").toPath();
        ReportRegressionDatasetGenerator.generateRun(noScorecardResultsDir, RunProfile.RUN_1_BASELINE, DatasetOptions.withoutScorecard());

        // Generate all 3 canonical modern reports once for single-run, diff, and trend verification:
        // - run-1-baseline: charts + scorecard (PASSED), NO PDF
        // - run-2-improved: fast (noCharts) + scorecard (PASSED), NO PDF
        // - run-3-regression: FULL charts + scorecard (FAILED) + PDF
        run1ReportDir = TEMP_ROOT.newFolder("run-1-baseline");
        runSingleReport(fullRuns.get(RunProfile.RUN_1_BASELINE).getResultDirectory(), run1ReportDir, false, false, null);

        run2ReportDir = TEMP_ROOT.newFolder("run-2-improved");
        runSingleReport(fullRuns.get(RunProfile.RUN_2_IMPROVED).getResultDirectory(), run2ReportDir, true, false, null);

        run3ReportDir = TEMP_ROOT.newFolder("run-3-regression");
        runSingleReport(fullRuns.get(RunProfile.RUN_3_REGRESSION).getResultDirectory(), run3ReportDir, false, true, null);
    }

    @Test
    public void testDeterminism_TwoGenerationsProduceIdenticalCsvs() throws Exception
    {
        final Path dirA = TEMP_ROOT.newFolder("det-a").toPath();
        final Path dirB = TEMP_ROOT.newFolder("det-b").toPath();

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
        assertTrue("testreport.xml must exist", new File(run3ReportDir, XltConstants.LOAD_REPORT_XML_FILENAME).isFile());
        assertTrue("scorecard.xml must exist", new File(run3ReportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).isFile());
        assertTrue("scorecard.html must exist", new File(run3ReportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).isFile());
        assertTrue("ai-data.md must exist", new File(run3ReportDir, "ai-data.md").isFile());
        assertTrue("custom_data_logs/order_ids.zip must exist", new File(run3ReportDir, "custom_data_logs/order_ids.zip").isFile());

        for (final String page : SINGLE_RUN_HTML_PAGES_NO_SCORECARD)
        {
            assertTrue("Missing modern page: " + page, new File(run3ReportDir, page).isFile());
        }

        // 2. Valid standalone PDF report
        assertValidPdf(new File(run3ReportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME));

        // 3. Charts & time-series JSON (transaction/request/error/event WebP charts + dynamic zoom JSON)
        assertTrue("Transaction chart for TOrder must exist", new File(run3ReportDir, "charts/transactions/TOrder.webp").isFile());
        assertTrue("Request chart for SubmitOrderApi must exist", new File(run3ReportDir, "charts/requests/SubmitOrderApi.webp").isFile());
        assertTrue("Error overview chart must exist", new File(run3ReportDir, "charts/Errors.webp").isFile());
        assertTrue("Events chart must exist", new File(run3ReportDir, "charts/Events.webp").isFile());
        assertTrue("Request JSON for SubmitOrderApi must exist",
                   new File(run3ReportDir, "charts/requests/SubmitOrderApi.json").isFile());
        assertTrue("External data config must be copied into report config dir",
                   new File(run3ReportDir, "config/externaldataconfig.xml").isFile());
        final File externalChartsDir = new File(run3ReportDir, "charts/external");
        final File[] externalWebps = externalChartsDir.listFiles((d, n) -> n.endsWith(".webp"));
        assertTrue("External charts directory must contain generated WebP charts",
                   externalWebps != null && externalWebps.length >= 2);

        // 4. Metadata bundle (js/report-meta.js)
        final Map<String, Object> meta = parseJsGlobal(new File(run3ReportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(ReportRegressionDatasetGenerator.PROJECT_NAME, meta.get("projectName"));
        assertEquals(Boolean.TRUE, meta.get("chartsGenerated"));
        assertEquals(Boolean.TRUE, meta.get("aiDataGenerated"));
        assertEquals(Boolean.TRUE, meta.get("pdfReportGenerated"));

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
        final Map<String, Object> errors = parseJsGlobal(new File(run3ReportDir, "js/errors-data.js"), "XLT_ERRORS");
        final List<Map<String, Object>> txErrors = (List<Map<String, Object>>) errors.get("incidents");
        assertEquals("Regression run must have 3 distinct transaction error signatures", 3, txErrors.size());
        int totalDirectoryHints = 0;
        for (final Map<String, Object> err : txErrors)
        {
            final List<String> dirs = (List<String>) err.get("directories");
            assertNotNull("Each transaction error must carry Result Browser directoryHints", dirs);
            assertFalse("Each transaction error must link at least 1 Result Browser dump", dirs.isEmpty());
            totalDirectoryHints += dirs.size();
        }
        assertEquals(expected.getResultBrowserDumpCount(), totalDirectoryHints);

        // 6. Requests bundle: labels applied & SubmitOrderApi extreme outlier preserved
        final Map<String, Object> requests = parseJsGlobal(new File(run3ReportDir, "js/requests-data.js"), "XLT_REQUESTS");
        final List<Map<String, Object>> reqItems = (List<Map<String, Object>>) requests.get("items");
        final Map<String, Object> submitOrder = findItemByName(reqItems, "SubmitOrderApi");
        assertNotNull("SubmitOrderApi must be present (index '.1' removed)", submitOrder);
        assertEquals(List.of("checkout"), submitOrder.get("labels"));
        assertEquals(9200, ((Number) submitOrder.get("max")).intValue());

        // 7. Config bundle: secret properties masked, load profile + jvmargs + rating present
        final Map<String, Object> configBundle = parseJsGlobal(new File(run3ReportDir, "js/config-data.js"), "XLT_CONFIG");
        final String rawConfigJson = OBJECT_MAPPER.writeValueAsString(configBundle);
        assertFalse("secret.apiToken raw value must be masked", rawConfigJson.contains("regression-secret-token-value"));
        assertFalse("storefront.db.password raw value must be masked", rawConfigJson.contains("regression-db-password-value"));
        final List<Map<String, Object>> loadProfile = (List<Map<String, Object>>) configBundle.get("loadProfile");
        assertEquals("Load profile must list all 3 test cases", 3, loadProfile.size());

        // 8. Network bundle: methods, response codes, content types, hosts, IPs
        final Map<String, Object> network = parseJsGlobal(new File(run3ReportDir, "js/network-data.js"), "XLT_NETWORK");
        assertTrue("Multiple HTTP methods must be recorded", ((List<?>) network.get("methods")).size() >= 3);
        assertTrue("Multiple HTTP status codes must be recorded", ((List<?>) network.get("responseCodes")).size() >= 5);
        assertTrue("Multiple content types must be recorded", ((List<?>) network.get("contentTypes")).size() >= 4);
        assertTrue("Multiple target IPs must be recorded", ((List<?>) network.get("ips")).size() >= 4);

        // 9. Scorecard bundle
        final Map<String, Object> scorecard = parseJsGlobal(new File(run3ReportDir, "js/scorecard-data.js"), "XLT_SCORECARD");
        assertNotNull("js/scorecard-data.js must exist when scorecard is configured", scorecard);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_BaselineWithScorecardAndWithoutPdf() throws Exception
    {
        assertTrue("scorecard.xml must exist", new File(run1ReportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).isFile());
        assertTrue("scorecard.html must exist", new File(run1ReportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).isFile());
        assertFalse("load-report.pdf must NOT exist when --pdf is disabled",
                    new File(run1ReportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).exists());

        final Map<String, Object> meta = parseJsGlobal(new File(run1ReportDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.FALSE, meta.get("pdfReportGenerated"));

        final Map<String, Object> scorecardSummary = (Map<String, Object>) meta.get("scorecard");
        assertNotNull("Scorecard summary must be present", scorecardSummary);
        assertEquals(Boolean.TRUE, scorecardSummary.get("present"));
        assertEquals("PASSED", scorecardSummary.get("result"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_WithoutScorecardAndWithoutPdf() throws Exception
    {
        final File reportDir = TEMP_ROOT.newFolder("report-modern-no-sc-no-pdf");
        runSingleReport(noScorecardResultsDir, reportDir, true, false, null);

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
        final Map<String, Object> scorecardSummary = (Map<String, Object>) meta.get("scorecard");
        assertNotNull("meta.scorecard object must be present with present=false", scorecardSummary);
        assertEquals(Boolean.FALSE, scorecardSummary.get("present"));
        assertEquals(Boolean.FALSE, meta.get("pdfReportGenerated"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testModernSingleRun_WithoutScorecardWithPdf() throws Exception
    {
        final File reportDir = TEMP_ROOT.newFolder("report-modern-no-sc-with-pdf");
        runSingleReport(noScorecardResultsDir, reportDir, true, true, null);

        assertFalse("scorecard.xml must NOT exist", new File(reportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).exists());
        assertFalse("scorecard.html must NOT exist", new File(reportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).exists());
        assertValidPdf(new File(reportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME));

        final Map<String, Object> meta = parseJsGlobal(new File(reportDir, "js/report-meta.js"), "XLT_META");
        final Map<String, Object> scorecardSummary = (Map<String, Object>) meta.get("scorecard");
        assertNotNull(scorecardSummary);
        assertEquals(Boolean.FALSE, scorecardSummary.get("present"));
        assertEquals(Boolean.TRUE, meta.get("pdfReportGenerated"));
    }

    // -------------------------------------------------------------------------
    // Classic Single-Run Reports
    // -------------------------------------------------------------------------

    @Test
    public void testClassicSingleRun_RegressionWithChartsScorecardAndPdf() throws Exception
    {
        final File classicDir = TEMP_ROOT.newFolder("report-classic-full");
        runSingleReport(fullRuns.get(RunProfile.RUN_3_REGRESSION).getResultDirectory(), classicDir, false, true, classicUiProps());

        for (final String page : SINGLE_RUN_HTML_PAGES_NO_SCORECARD)
        {
            assertTrue("Missing classic page: " + page, new File(classicDir, page).isFile());
        }
        assertTrue("Classic scorecard.html must exist", new File(classicDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).isFile());
        assertTrue("Classic scorecard.xml must exist", new File(classicDir, XltConstants.SCORECARD_REPORT_XML_FILENAME).isFile());
        assertTrue("Classic ai-data.md must exist", new File(classicDir, "ai-data.md").isFile());
        assertTrue("Classic CSS must exist", new File(classicDir, "css/default.css").isFile());
        assertTrue("Classic TOrder chart must exist", new File(classicDir, "charts/transactions/TOrder.webp").isFile());
        assertTrue("Classic SubmitOrderApi chart must exist", new File(classicDir, "charts/requests/SubmitOrderApi.webp").isFile());
        assertFalse("Modern js/report-meta.js must NOT exist in classic mode", new File(classicDir, "js/report-meta.js").exists());

        assertValidPdf(new File(classicDir, PdfReportGenerator.DEFAULT_PDF_FILENAME));
    }

    @Test
    public void testClassicSingleRun_WithoutScorecardAndWithoutPdf() throws Exception
    {
        final File classicDir = TEMP_ROOT.newFolder("report-classic-no-sc-no-pdf");
        runSingleReport(noScorecardResultsDir, classicDir, true, false, classicUiProps());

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
        final File classicDir = TEMP_ROOT.newFolder("report-classic-no-sc-with-pdf");
        runSingleReport(noScorecardResultsDir, classicDir, true, true, classicUiProps());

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
        final File diffOutDir = TEMP_ROOT.newFolder("report-diff-modern");
        runJavaCli(DiffReportGeneratorMain.class,
                   Map.of(DiffReportGeneratorConfiguration.PROP_UI_MODE, "modern"),
                   "-o", diffOutDir.getAbsolutePath(),
                   run1ReportDir.getAbsolutePath(),
                   run3ReportDir.getAbsolutePath());

        assertTrue("diffreport.xml must exist", new File(diffOutDir, XltConstants.DIFF_REPORT_XML_FILENAME).isFile());
        assertTrue("comparison-snapshot.json must exist", new File(diffOutDir, XltConstants.COMPARISON_SNAPSHOT_FILENAME).isFile());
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
        final File diffOutDir = TEMP_ROOT.newFolder("report-diff-classic");
        runJavaCli(DiffReportGeneratorMain.class,
                   Map.of(DiffReportGeneratorConfiguration.PROP_UI_MODE, "classic"),
                   "-o", diffOutDir.getAbsolutePath(),
                   run1ReportDir.getAbsolutePath(),
                   run3ReportDir.getAbsolutePath());

        assertTrue("diffreport.xml must exist", new File(diffOutDir, XltConstants.DIFF_REPORT_XML_FILENAME).isFile());
        for (final String page : CLASSIC_DIFF_HTML_PAGES)
        {
            assertTrue("Missing classic diff HTML page: " + page, new File(diffOutDir, page).isFile());
        }
        assertTrue("Classic diff CSS must exist", new File(diffOutDir, "css/default.css").isFile());
        assertFalse("Modern js/report-meta.js must NOT exist in classic diff mode",
                    new File(diffOutDir, "js/report-meta.js").exists());
        assertFalse("Modern comparison-snapshot.json must NOT exist in classic diff mode",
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
        final File trendOutDir = TEMP_ROOT.newFolder("report-trend-modern");
        runJavaCli(TrendReportGeneratorMain.class,
                   Map.of(TrendReportGeneratorConfiguration.PROP_UI_MODE, "modern"),
                   "-o", trendOutDir.getAbsolutePath(),
                   run1ReportDir.getAbsolutePath(),
                   run2ReportDir.getAbsolutePath(),
                   run3ReportDir.getAbsolutePath());

        assertTrue("trendreport.xml must exist", new File(trendOutDir, XltConstants.TREND_REPORT_XML_FILENAME).isFile());
        assertTrue("comparison-snapshot.json must exist", new File(trendOutDir, XltConstants.COMPARISON_SNAPSHOT_FILENAME).isFile());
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
        final File trendOutDir = TEMP_ROOT.newFolder("report-trend-classic");
        runJavaCli(TrendReportGeneratorMain.class,
                   Map.of(TrendReportGeneratorConfiguration.PROP_UI_MODE, "classic"),
                   "-o", trendOutDir.getAbsolutePath(),
                   run1ReportDir.getAbsolutePath(),
                   run2ReportDir.getAbsolutePath(),
                   run3ReportDir.getAbsolutePath());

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
        assertFalse("Modern comparison-snapshot.json must NOT exist in classic trend mode",
                    new File(trendOutDir, XltConstants.COMPARISON_SNAPSHOT_FILENAME).exists());

        final String txHtml = Files.readString(new File(trendOutDir, "transactions.html").toPath(), StandardCharsets.UTF_8);
        assertTrue("Classic trend transactions.html must contain TOrder", txHtml.contains("TOrder"));
        assertTrue("Classic trend transactions.html must contain TBrowse", txHtml.contains("TBrowse"));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static Properties classicUiProps()
    {
        final Properties props = new Properties();
        props.setProperty("com.xceptance.xlt.reportgenerator.ui", "classic");
        return props;
    }

    private static void runSingleReport(final Path resultsDir, final File outputDir, final boolean noCharts,
                                        final boolean pdfReport, final Properties cliProps)
        throws Exception
    {
        final FileObject inputDirObj = VFS.getManager().resolveFile(resultsDir.toAbsolutePath().toString());
        final ReportGenerator generator = new ReportGenerator(inputDirObj, outputDir, noCharts, noCharts, pdfReport,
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
