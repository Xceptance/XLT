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
package com.xceptance.xlt.report.modern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Options;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.UiMode;
import com.xceptance.xlt.report.diffreport.DiffReportGeneratorConfiguration;
import com.xceptance.xlt.report.diffreport.DiffReportGeneratorMain;
import com.xceptance.xlt.report.scorecard.UpdateMain;
import com.xceptance.xlt.report.trendreport.TrendReportGeneratorConfiguration;
import com.xceptance.xlt.report.trendreport.TrendReportGeneratorMain;

/**
 * Unit tests for {@link ModernComparisonReportGenerator} and comparison/trend UI configuration modes.
 */
public class ModernComparisonReportGeneratorTest
{
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final List<String> EXPECTED_HTML_PAGES = List.of(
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

    @Test
    public void testConfigurationUiModeDefaultAndOverride() throws Exception
    {
        final File configDir = new File("config");
        final File homeDir = new File(".");

        final DiffReportGeneratorConfiguration diffDefault = new DiffReportGeneratorConfiguration(homeDir, configDir, null);
        assertEquals(UiMode.MODERN, diffDefault.getUiMode());
        assertTrue(diffDefault.isModernUi());

        final TrendReportGeneratorConfiguration trendDefault = new TrendReportGeneratorConfiguration(homeDir, configDir, null);
        assertEquals(UiMode.MODERN, trendDefault.getUiMode());
        assertTrue(trendDefault.isModernUi());

        final Properties overrideProps = new Properties();
        overrideProps.setProperty(DiffReportGeneratorConfiguration.PROP_UI_MODE, "classic");
        overrideProps.setProperty(TrendReportGeneratorConfiguration.PROP_UI_MODE, "classic");

        final DiffReportGeneratorConfiguration diffClassicProp = new DiffReportGeneratorConfiguration(homeDir, configDir, overrideProps);
        assertEquals(UiMode.CLASSIC, diffClassicProp.getUiMode());
        assertFalse(diffClassicProp.isModernUi());

        final TrendReportGeneratorConfiguration trendClassicProp = new TrendReportGeneratorConfiguration(homeDir, configDir, overrideProps);
        assertEquals(UiMode.CLASSIC, trendClassicProp.getUiMode());
        assertFalse(trendClassicProp.isModernUi());

        final String prevDiffSys = System.getProperty(DiffReportGeneratorConfiguration.PROP_UI_MODE);
        final String prevTrendSys = System.getProperty(TrendReportGeneratorConfiguration.PROP_UI_MODE);
        try
        {
            System.setProperty(DiffReportGeneratorConfiguration.PROP_UI_MODE, "classic");
            System.setProperty(TrendReportGeneratorConfiguration.PROP_UI_MODE, "classic");

            assertFalse(new DiffReportGeneratorConfiguration(homeDir, configDir, null).isModernUi());
            assertFalse(new TrendReportGeneratorConfiguration(homeDir, configDir, null).isModernUi());
        }
        finally
        {
            restoreSystemProperty(DiffReportGeneratorConfiguration.PROP_UI_MODE, prevDiffSys);
            restoreSystemProperty(TrendReportGeneratorConfiguration.PROP_UI_MODE, prevTrendSys);
        }
    }

    @Test
    public void testConfigurationLinkToReportsDefaultOffAndOverride() throws Exception
    {
        final File configDir = new File("config");
        final File homeDir = new File(".");

        final DiffReportGeneratorConfiguration diffDefault = new DiffReportGeneratorConfiguration(homeDir, configDir, null);
        assertFalse(diffDefault.isLinkToReports());

        final TrendReportGeneratorConfiguration trendDefault = new TrendReportGeneratorConfiguration(homeDir, configDir, null);
        assertFalse(trendDefault.isLinkToReports());

        final Properties overrideProps = new Properties();
        overrideProps.setProperty(DiffReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, "true");
        overrideProps.setProperty(TrendReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, "true");

        assertTrue(new DiffReportGeneratorConfiguration(homeDir, configDir, overrideProps).isLinkToReports());
        assertTrue(new TrendReportGeneratorConfiguration(homeDir, configDir, overrideProps).isLinkToReports());

        final String prevDiffSys = System.getProperty(DiffReportGeneratorConfiguration.PROP_LINK_TO_REPORTS);
        final String prevTrendSys = System.getProperty(TrendReportGeneratorConfiguration.PROP_LINK_TO_REPORTS);
        try
        {
            System.setProperty(DiffReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, "true");
            System.setProperty(TrendReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, "true");

            assertTrue(new DiffReportGeneratorConfiguration(homeDir, configDir, null).isLinkToReports());
            assertTrue(new TrendReportGeneratorConfiguration(homeDir, configDir, null).isLinkToReports());
        }
        finally
        {
            restoreSystemProperty(DiffReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, prevDiffSys);
            restoreSystemProperty(TrendReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, prevTrendSys);
        }

        assertTrue(ModernComparisonReportGenerator.parseLinkToReportsOptionValue("yes"));
        assertTrue(ModernComparisonReportGenerator.parseLinkToReportsOptionValue("YES"));
        assertTrue(ModernComparisonReportGenerator.parseLinkToReportsOptionValue("true"));
        assertFalse(ModernComparisonReportGenerator.parseLinkToReportsOptionValue("no"));
        assertFalse(ModernComparisonReportGenerator.parseLinkToReportsOptionValue("NO"));
        assertFalse(ModernComparisonReportGenerator.parseLinkToReportsOptionValue("false"));
        try
        {
            ModernComparisonReportGenerator.parseLinkToReportsOptionValue("maybe");
            org.junit.Assert.fail("Expected IllegalArgumentException for invalid linkToReports flag value");
        }
        catch (final IllegalArgumentException expected)
        {
            assertTrue(expected.getMessage().contains("linkToReports"));
        }
    }

    @Test
    public void testLinkToReportsFeatureFlagDefaultOffAndOptIn() throws Exception
    {
        final File run1Dir = tempFolder.newFolder("link-run-1");
        final File run2Dir = tempFolder.newFolder("link-run-2");
        final File outOffDir = tempFolder.newFolder("link-diff-off");
        final File outOnDir = tempFolder.newFolder("link-diff-on");

        final String xml = buildSampleTestReportXml("LinkShop", "Run", List.of("50"), 100.0, 0, false, false, 0);
        final File xml1File = new File(run1Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File xml2File = new File(run2Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        Files.writeString(xml1File.toPath(), xml, StandardCharsets.UTF_8);
        Files.writeString(xml2File.toPath(), xml, StandardCharsets.UTF_8);
        Files.writeString(new File(run1Dir, "index.html").toPath(), "<html></html>", StandardCharsets.UTF_8);
        Files.writeString(new File(run2Dir, "index.html").toPath(), "<html></html>", StandardCharsets.UTF_8);

        final ModernReportGenerator xmlHelper = new ModernReportGenerator();
        final List<ModernComparisonReportGenerator.RunInput> inputs = List.of(
            new ModernComparisonReportGenerator.RunInput("link-run-1", run1Dir, xmlHelper.parseXmlDocument(xml1File)),
            new ModernComparisonReportGenerator.RunInput("link-run-2", run2Dir, xmlHelper.parseXmlDocument(xml2File)));

        final ModernComparisonReportGenerator generator = new ModernComparisonReportGenerator();
        final File configDir = new File("config");

        // Default overload leaves reportHref disabled in js/report-meta.js
        generator.generateFromTestReports("diff", "LinkShop", inputs, configDir, outOffDir);
        final Map<String, Object> metaOff = readJsBundle(new File(outOffDir, "js/report-meta.js"), "XLT_META");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> runsOff = (List<Map<String, Object>>) metaOff.get("runs");
        assertEquals(2, runsOff.size());
        assertNull(runsOff.get(0).get("reportHref"));
        assertNull(runsOff.get(1).get("reportHref"));
        assertFalse(runsOff.get(0).containsKey("reportHref"));

        // Explicit opt-in emits relative reportHref links
        generator.generateFromTestReports("diff", "LinkShop", inputs, configDir, outOnDir, true);
        final Map<String, Object> metaOn = readJsBundle(new File(outOnDir, "js/report-meta.js"), "XLT_META");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> runsOn = (List<Map<String, Object>>) metaOn.get("runs");
        assertEquals("../link-run-1/index.html", runsOn.get(0).get("reportHref"));
        assertEquals("../link-run-2/index.html", runsOn.get(1).get("reportHref"));
    }

    @Test
    public void testGenerateDiffFromTestReports() throws Exception
    {
        final File run1Dir = tempFolder.newFolder("run-1");
        final File run2Dir = tempFolder.newFolder("run-2");
        final File outDir = tempFolder.newFolder("diff-out");

        final String xmlRun1 = buildSampleTestReportXml(
            "ShopProject",
            "Run One Baseline",
            List.of("50", "90"),
            100.0,
            0,
            false,
            true,
            0);

        final String xmlRun2 = buildSampleTestReportXml(
            "ShopProject",
            "Run Two Candidate",
            List.of("50", "90"),
            140.0,
            3,
            true,
            false,
            4);

        final File xml1File = new File(run1Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File xml2File = new File(run2Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        Files.writeString(xml1File.toPath(), xmlRun1, StandardCharsets.UTF_8);
        Files.writeString(xml2File.toPath(), xmlRun2, StandardCharsets.UTF_8);

        final ModernReportGenerator xmlHelper = new ModernReportGenerator();
        final Document doc1 = xmlHelper.parseXmlDocument(xml1File);
        final Document doc2 = xmlHelper.parseXmlDocument(xml2File);

        final ModernComparisonReportGenerator generator = new ModernComparisonReportGenerator();
        generator.generateFromTestReports(
            "diff",
            "ShopProject",
            List.of(
                new ModernComparisonReportGenerator.RunInput("run-1", run1Dir, doc1),
                new ModernComparisonReportGenerator.RunInput("run-2", run2Dir, doc2)),
            new File("config"),
            outDir);

        for (final String page : EXPECTED_HTML_PAGES)
        {
            assertTrue("Expected HTML page " + page, new File(outDir, page).isFile());
        }
        assertTrue(new File(outDir, "css/style.css").isFile());
        assertTrue(new File(outDir, "css/comparison.css").isFile());
        assertTrue(new File(outDir, "js/page-loader.js").isFile());
        assertTrue(new File(outDir, "js/echarts-6.0.0.min.js").isFile());
        assertTrue(new File(outDir, "js/report-utils.js").isFile());
        assertTrue(new File(outDir, "js/table-copy-markdown.js").isFile());
        assertFalse(new File(outDir, "comparison-runs.json.gz").exists());

        final Map<String, Object> meta = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        assertEquals("diff", meta.get("reportKind"));
        assertEquals("ShopProject", meta.get("projectName"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> runs = (List<Map<String, Object>>) meta.get("runs");
        assertEquals(2, runs.size());
        assertEquals("run-1", runs.get(0).get("name"));
        assertEquals("run-2", runs.get(1).get("name"));

        @SuppressWarnings("unchecked")
        final Map<String, Object> trCfg = (Map<String, Object>) meta.get("testReportConfig");
        assertEquals(List.of("50", "90"), trCfg.get("runtimePercentiles"));

        @SuppressWarnings("unchecked")
        final Map<String, Object> caps = (Map<String, Object>) meta.get("capabilities");
        assertEquals(Boolean.TRUE, caps.get("hasErrors"));
        assertEquals(Boolean.TRUE, caps.get("hasEvents"));
        assertEquals(Boolean.TRUE, caps.get("hasNetwork"));
        assertEquals(Boolean.TRUE, caps.get("hasConfiguration"));
        assertEquals(Boolean.TRUE, caps.get("hasCounts"));
        assertEquals(Boolean.TRUE, caps.get("hasPercentiles"));

        final Map<String, Object> txBundle = readJsBundle(new File(outDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> txItems = (List<Map<String, Object>>) txBundle.get("items");
        // Aggregate + TOrder + added TAdded
        assertEquals(3, txItems.size());

        final Map<String, Object> orderItem = findByName(txItems, "TOrder");
        assertNotNull(orderItem);
        assertEquals(List.of("guest", "checkout"), orderItem.get("labels"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> orderRuns = (List<Map<String, Object>>) orderItem.get("runs");
        @SuppressWarnings("unchecked")
        final Map<String, Object> pMap = (Map<String, Object>) orderRuns.get(1).get("percentiles");
        assertTrue(pMap.containsKey("p50"));
        assertTrue(pMap.containsKey("p90"));
        assertFalse(pMap.containsKey("p99.9"));

        final Map<String, Object> addedItem = findByName(txItems, "TAdded");
        assertNotNull(addedItem);
        @SuppressWarnings("unchecked")
        final List<Object> addedRuns = (List<Object>) addedItem.get("runs");
        assertNull(addedRuns.get(0));
        assertNotNull(addedRuns.get(1));

        // Verify removed request in requests-data.js
        final Map<String, Object> reqBundle = readJsBundle(new File(outDir, "js/requests-data.js"), "XLT_REQUESTS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> reqItems = (List<Map<String, Object>>) reqBundle.get("items");
        final Map<String, Object> removedReq = findByName(reqItems, "LegacyPing [GET]");
        assertNotNull(removedReq);
        assertEquals("GET", removedReq.get("method"));
        @SuppressWarnings("unchecked")
        final List<Object> removedRuns = (List<Object>) removedReq.get("runs");
        assertNotNull(removedRuns.get(0));
        assertNull(removedRuns.get(1));

        // Verify events & errors bundles
        final Map<String, Object> errBundle = readJsBundle(new File(outDir, "js/errors-data.js"), "XLT_ERRORS");
        assertEquals(Boolean.TRUE, errBundle.get("available"));
        assertFalse(((List<?>) errBundle.get("items")).isEmpty());

        final Map<String, Object> evBundle = readJsBundle(new File(outDir, "js/events-data.js"), "XLT_EVENTS");
        assertEquals(Boolean.TRUE, evBundle.get("available"));
        assertFalse(((List<?>) evBundle.get("items")).isEmpty());
    }

    @Test
    public void testEmptyRuntimePercentilesInComparison() throws Exception
    {
        final File run1Dir = tempFolder.newFolder("empty-1");
        final File run2Dir = tempFolder.newFolder("empty-2");
        final File outDir = tempFolder.newFolder("empty-out");

        final String xml1 = buildSampleTestReportXml("EmptyPct", "Run 1", List.of(), 80.0, 0, false, false, 0);
        final String xml2 = buildSampleTestReportXml("EmptyPct", "Run 2", List.of(), 90.0, 0, false, false, 0);
        final File f1 = new File(run1Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File f2 = new File(run2Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        Files.writeString(f1.toPath(), xml1, StandardCharsets.UTF_8);
        Files.writeString(f2.toPath(), xml2, StandardCharsets.UTF_8);

        final ModernReportGenerator xmlHelper = new ModernReportGenerator();
        new ModernComparisonReportGenerator().generateFromTestReports(
            "diff",
            "EmptyPct",
            List.of(
                new ModernComparisonReportGenerator.RunInput("empty-1", run1Dir, xmlHelper.parseXmlDocument(f1)),
                new ModernComparisonReportGenerator.RunInput("empty-2", run2Dir, xmlHelper.parseXmlDocument(f2))),
            new File("config"),
            outDir);

        final Map<String, Object> meta = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        @SuppressWarnings("unchecked")
        final Map<String, Object> trCfg = (Map<String, Object>) meta.get("testReportConfig");
        assertEquals(List.of(), trCfg.get("runtimePercentiles"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> caps = (Map<String, Object>) meta.get("capabilities");
        assertEquals(Boolean.FALSE, caps.get("hasPercentiles"));
    }

    @Test
    public void testGenerateTrendFromThreeTestReports() throws Exception
    {
        final File r1 = tempFolder.newFolder("trend-r1");
        final File r2 = tempFolder.newFolder("trend-r2");
        final File r3 = tempFolder.newFolder("trend-r3");
        final File outDir = tempFolder.newFolder("trend-out");

        final String xml1 = buildSampleTestReportXml("TrendProj", "Build 1", List.of("95"), 100.0, 0, true, false, 0);
        final String xml2 = buildSampleTestReportXml("TrendProj", "Build 2", List.of("95"), 120.0, 1, false, false, 1);
        final String xml3 = buildSampleTestReportXml("TrendProj", "Build 3", List.of("95"), 140.0, 2, true, false, 3);

        final File f1 = new File(r1, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File f2 = new File(r2, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File f3 = new File(r3, XltConstants.LOAD_REPORT_XML_FILENAME);
        Files.writeString(f1.toPath(), xml1, StandardCharsets.UTF_8);
        Files.writeString(f2.toPath(), xml2, StandardCharsets.UTF_8);
        Files.writeString(f3.toPath(), xml3, StandardCharsets.UTF_8);

        final ModernReportGenerator xmlHelper = new ModernReportGenerator();
        new ModernComparisonReportGenerator().generateFromTestReports(
            "trend",
            "TrendProj",
            List.of(
                new ModernComparisonReportGenerator.RunInput("Build 1", r1, xmlHelper.parseXmlDocument(f1)),
                new ModernComparisonReportGenerator.RunInput("Build 2", r2, xmlHelper.parseXmlDocument(f2)),
                new ModernComparisonReportGenerator.RunInput("Build 3", r3, xmlHelper.parseXmlDocument(f3))),
            new File("config"),
            outDir);

        final Map<String, Object> meta = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        assertEquals("trend", meta.get("reportKind"));
        assertEquals(3, ((List<?>) meta.get("runs")).size());

        final Map<String, Object> txBundle = readJsBundle(new File(outDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> txItems = (List<Map<String, Object>>) txBundle.get("items");
        final Map<String, Object> sparseItem = findByName(txItems, "TAdded");
        assertNotNull(sparseItem);
        @SuppressWarnings("unchecked")
        final List<Object> sparseRuns = (List<Object>) sparseItem.get("runs");
        assertEquals(3, sparseRuns.size());
        assertNotNull(sparseRuns.get(0));
        assertNull(sparseRuns.get(1));
        assertNotNull(sparseRuns.get(2));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testCustomValuesOmitFabricatedMedianSpecialCharReportHrefEncodingAndLegacyMillisTimestamps() throws Exception
    {
        final File run1Dir = tempFolder.newFolder("run#1%50");
        final File run2Dir = new File(tempFolder.getRoot(), "run#2%100");
        assertTrue(run2Dir.mkdirs());
        final File outDir = tempFolder.newFolder("cv-diff-out");

        final String xml1 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration><projectName>CvShop</projectName></configuration>
              <testReportConfig><runtimePercentiles><string>50</string><string>95</string></runtimePercentiles></testReportConfig>
              <general>
                <startTime>2026-08-31 12:00:00.250 UTC</startTime>
                <endTime>2026-08-31 12:10:00.250 UTC</endTime>
                <duration>600</duration>
              </general>
              <summary/>
              <customValues>
                <customValue>
                  <name>QueueDepth</name>
                  <description>Pending jobs</description>
                  <count>100</count>
                  <countPerSecond>0.17</countPerSecond>
                  <mean>14.5</mean>
                  <min>2</min>
                  <max>42</max>
                  <standardDeviation>5.2</standardDeviation>
                  <percentiles><p50>13.0</p50><p95>28.0</p95></percentiles>
                </customValue>
              </customValues>
            </testreport>
            """;
        final String xml2 = xml1.replace("14.5", "19.0").replace("12:00:00.250", "13:00:00.750").replace("12:10:00.250", "13:10:00.750");

        final File f1 = new File(run1Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File f2 = new File(run2Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        Files.writeString(f1.toPath(), xml1, StandardCharsets.UTF_8);
        Files.writeString(f2.toPath(), xml2, StandardCharsets.UTF_8);
        Files.writeString(new File(run1Dir, "index.html").toPath(), "<html></html>", StandardCharsets.UTF_8);
        Files.writeString(new File(run2Dir, "index.html").toPath(), "<html></html>", StandardCharsets.UTF_8);

        final List<ModernComparisonReportGenerator.RunInput> inputs = List.of(
            new ModernComparisonReportGenerator.RunInput("run#1%50", run1Dir, ModernReportGenerator.parseXmlDocument(f1)),
            new ModernComparisonReportGenerator.RunInput("run#2%100", run2Dir, ModernReportGenerator.parseXmlDocument(f2)));

        final ModernComparisonReportGenerator generator = new ModernComparisonReportGenerator();
        final File configDir = new File("config");

        // Initially generate with linkToReports = false (default)
        generator.generateFromTestReports("diff", "CvShop", inputs, configDir, outDir, false);

        // 1. Custom values must NOT fabricate median: 0.0
        final Map<String, Object> cvBundle = readJsBundle(new File(outDir, "js/custom-values-data.js"), "XLT_CUSTOM_VALUES");
        final List<Map<String, Object>> cvItems = (List<Map<String, Object>>) cvBundle.get("items");
        assertEquals(1, cvItems.size());
        final List<Map<String, Object>> cvRuns = (List<Map<String, Object>>) cvItems.get(0).get("runs");
        assertEquals(14.5, ((Number) cvRuns.get(0).get("mean")).doubleValue(), 0.001);
        assertEquals(19.0, ((Number) cvRuns.get(1).get("mean")).doubleValue(), 0.001);
        assertFalse("Custom value run 0 must NOT contain fabricated median", cvRuns.get(0).containsKey("median"));
        assertFalse("Custom value run 1 must NOT contain fabricated median", cvRuns.get(1).containsKey("median"));

        // 2. Legacy .SSS timestamps parsed accurately
        final Map<String, Object> metaInitial = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        final List<Map<String, Object>> initialRuns = (List<Map<String, Object>>) metaInitial.get("runs");
        assertEquals(Instant.parse("2026-08-31T12:00:00.250Z").toEpochMilli(),
                     ((Number) initialRuns.get(0).get("startTimeMs")).longValue());
        assertEquals(Instant.parse("2026-08-31T13:00:00.750Z").toEpochMilli(),
                     ((Number) initialRuns.get(1).get("startTimeMs")).longValue());
        assertFalse(initialRuns.get(0).containsKey("reportHref"));

        // 3. Enable linkToReports and verify #, ?, % encoding
        generator.generateFromTestReports("diff", "CvShop", inputs, configDir, outDir, true);
        final Map<String, Object> metaLinked = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        final List<Map<String, Object>> linkedRuns = (List<Map<String, Object>>) metaLinked.get("runs");
        assertEquals("../run%231%2550/index.html", linkedRuns.get(0).get("reportHref"));
        assertEquals("../run%232%25100/index.html", linkedRuns.get(1).get("reportHref"));
        assertEquals("../dir%23a%3Fb%25c/index.html",
                     ModernComparisonReportGenerator.encodeRelativeReportHref("../dir#a?b%c/index.html"));

        // 4. Switching modern -> classic cleans stale modern JS bundles, fonts/, CSS, and modern-only HTML shells
        assertTrue("Expected modern fonts directory to exist before cleanup", new File(outDir, "fonts").isDirectory());
        assertTrue(new File(outDir, "js/echarts-6.0.0.min.js").isFile());
        assertTrue(new File(outDir, "js/comparison-nav.js").isFile());
        assertTrue(new File(outDir, "js/comparison-overview.js").isFile());
        assertTrue(new File(outDir, "js/comparison-pages.js").isFile());
        assertTrue(new File(outDir, "js/comparison-workbench.js").isFile());

        ModernComparisonReportGenerator.cleanStaleModernArtifacts(
            outDir, List.of("index.html", "transactions.html", "actions.html", "requests.html", "custom-timers.html"));
        assertFalse(new File(outDir, "comparison-runs.json.gz").exists());
        assertFalse(new File(outDir, "js/report-meta.js").exists());
        assertFalse(new File(outDir, "js/transactions-data.js").exists());
        assertFalse(new File(outDir, "js/echarts-6.0.0.min.js").exists());
        assertFalse(new File(outDir, "js/comparison-nav.js").exists());
        assertFalse(new File(outDir, "js/comparison-overview.js").exists());
        assertFalse(new File(outDir, "js/comparison-pages.js").exists());
        assertFalse(new File(outDir, "js/comparison-workbench.js").exists());
        assertFalse(new File(outDir, "fonts").exists());
        assertFalse(new File(outDir, "css/comparison.css").exists());
        assertFalse(new File(outDir, "css/style.css").exists());
        assertFalse(new File(outDir, "network.html").exists());
        assertFalse(new File(outDir, "errors.html").exists());
        assertFalse(new File(outDir, "events.html").exists());
        assertFalse(new File(outDir, "configuration.html").exists());
        assertFalse(new File(outDir, "web-vitals.html").exists());
        assertTrue(new File(outDir, "index.html").isFile());
    }

    @Test
    public void testDiffElementTreeAddedChildrenAndEmptyContainerAndTrendHelpers() throws Exception
    {
        // 1. DiffReportGeneratorMain.diffElementTree: new-only child recorded as <newValue> and empty <percentiles/> vs populated
        final Document srcDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        final Document outDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();

        final Element oldPct = srcDoc.createElement("percentiles");
        final Element p50Old = srcDoc.createElement("p50");
        p50Old.setTextContent("100.0");
        oldPct.appendChild(p50Old);

        final Element newPct = srcDoc.createElement("percentiles");
        final Element p50New = srcDoc.createElement("p50");
        p50New.setTextContent("120.0");
        final Element p99New = srcDoc.createElement("p99");
        p99New.setTextContent("350.0");
        newPct.appendChild(p50New);
        newPct.appendChild(p99New);

        final DiffReportGeneratorMain diffMain = new DiffReportGeneratorMain();
        final Method diffMethod = DiffReportGeneratorMain.class.getDeclaredMethod(
            "diffElementTree", Element.class, Element.class, Document.class);
        diffMethod.setAccessible(true);

        final Element diffPct = (Element) diffMethod.invoke(diffMain, oldPct, newPct, outDoc);
        final Element diffP99 = ModernReportGenerator.firstChildElement(diffPct, "p99");
        assertNotNull("p99 present only in newElement must be emitted", diffP99);
        assertNull("p99 present only in newElement must NOT have <oldValue>",
                   ModernReportGenerator.firstChildElement(diffP99, "oldValue"));
        assertEquals("350", ModernReportGenerator.childText(diffP99, "newValue", null));

        // Empty <percentiles/> in Run A vs populated <percentiles> in Run B, and reverse (populated old vs empty new)
        final Element emptyOldPct = srcDoc.createElement("percentiles");
        final Element diffFromEmptyOld = (Element) diffMethod.invoke(diffMain, emptyOldPct, newPct, outDoc);
        final Element addedP50 = ModernReportGenerator.firstChildElement(diffFromEmptyOld, "p50");
        assertNotNull("Empty old <percentiles/> must still compare against populated new <percentiles>", addedP50);
        assertEquals("120", ModernReportGenerator.childText(addedP50, "newValue", null));

        final Element emptyNewPct = srcDoc.createElement("percentiles");
        final Element diffToEmptyNew = (Element) diffMethod.invoke(diffMain, newPct, emptyNewPct, outDoc);
        final Element removedP99 = ModernReportGenerator.firstChildElement(diffToEmptyNew, "p99");
        assertNotNull("Populated old <percentiles> vs empty new <percentiles/> must emit removed <oldValue>", removedP99);
        assertEquals("350", ModernReportGenerator.childText(removedP99, "oldValue", null));
        assertNull(ModernReportGenerator.firstChildElement(removedP99, "newValue"));

        // 2. TrendReportGeneratorMain.parseCommentFromFileContent & computeNewKey with '%'
        final TrendReportGeneratorMain trendMain = new TrendReportGeneratorMain();
        final Method parseComment = TrendReportGeneratorMain.class.getDeclaredMethod("parseCommentFromFileContent", String.class);
        parseComment.setAccessible(true);
        assertNull(parseComment.invoke(trendMain, "<testreport><configuration></configuration></testreport>"));
        assertNull(parseComment.invoke(trendMain, "<testreport><configuration><comments></comments></configuration></testreport>"));
        assertEquals("Hello", parseComment.invoke(
            trendMain, "<testreport><configuration><comments><string>Hello</string></comments></configuration></testreport>"));

        final Method computeNewKey = TrendReportGeneratorMain.class.getDeclaredMethod("computeNewKey", Set.class, String.class);
        computeNewKey.setAccessible(true);
        assertEquals("load-50%(2)", computeNewKey.invoke(null, Set.of("load-50%"), "load-50%"));
        assertEquals("load-50%(3)", computeNewKey.invoke(null, Set.of("load-50%", "load-50%(2)"), "load-50%"));
    }

    @Test
    public void testClassicDiffXslAlignsDifferingPercentilesAndCliDParsing() throws Exception
    {
        // 1) Classic diffreport XSLT: 4-percentile summary header vs 3-percentile added custom value + transaction row
        final String diffXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <summary>
                <transactions>
                  <name>Totals</name><count><oldValue>10</oldValue><newValue>10</newValue></count>
                  <countPerSecond><oldValue>1</oldValue><newValue>1</newValue></countPerSecond>
                  <countPerHour><oldValue>3600</oldValue><newValue>3600</newValue></countPerHour>
                  <errors><oldValue>0</oldValue><newValue>0</newValue></errors>
                  <errorPercentage><oldValue>0</oldValue><newValue>0</newValue></errorPercentage>
                  <mean><oldValue>100</oldValue><newValue>100</newValue></mean>
                  <min><oldValue>50</oldValue><newValue>50</newValue></min>
                  <max><oldValue>200</max><newValue>200</newValue></max>
                  <median><oldValue>90</oldValue><newValue>90</newValue></median>
                  <deviation><oldValue>10</oldValue><newValue>10</newValue></deviation>
                  <percentiles>
                    <p50><oldValue>90</oldValue><newValue>90</newValue></p50>
                    <p95><oldValue>150</oldValue><newValue>150</newValue></p95>
                    <p99><oldValue>180</oldValue><newValue>180</newValue></p99>
                    <p99.9><oldValue>199</oldValue></p99.9>
                  </percentiles>
                </transactions>
                <requests>
                  <percentiles>
                    <p50><oldValue>90</oldValue><newValue>90</newValue></p50>
                    <p95><oldValue>150</oldValue><newValue>150</newValue></p95>
                    <p99><oldValue>180</oldValue><newValue>180</newValue></p99>
                    <p99.9><oldValue>199</oldValue></p99.9>
                  </percentiles>
                </requests>
              </summary>
              <transactions>
                <transaction>
                  <name>TAddedThreePct</name>
                  <count><newValue>5</newValue></count>
                  <countPerSecond><newValue>0.5</newValue></countPerSecond>
                  <countPerHour><newValue>1800</newValue></countPerHour>
                  <errors><newValue>0</newValue></errors>
                  <errorPercentage><newValue>0</newValue></errorPercentage>
                  <mean><newValue>110</newValue></mean>
                  <min><newValue>60</newValue></min>
                  <max><newValue>210</newValue></max>
                  <median><newValue>100</newValue></median>
                  <deviation><newValue>12</newValue></deviation>
                  <percentiles>
                    <p50><newValue>100</newValue></p50>
                    <p95><newValue>160</newValue></p95>
                    <p99><newValue>200</newValue></p99>
                  </percentiles>
                </transaction>
              </transactions>
              <customValues>
                <customValue>
                  <name>CvAddedThreePct</name>
                  <count><newValue>12</newValue></count>
                  <countPerSecond><newValue>0.2</newValue></countPerSecond>
                  <countPerHour><newValue>720</newValue></countPerHour>
                  <countPerDay><newValue>17280</newValue></countPerDay>
                  <mean><newValue>20</newValue></mean>
                  <min><newValue>10</newValue></min>
                  <max><newValue>30</newValue></max>
                  <standardDeviation><newValue>3</newValue></standardDeviation>
                  <percentiles>
                    <p50><newValue>19</newValue></p50>
                    <p95><newValue>28</newValue></p95>
                    <p99><newValue>29</newValue></p99>
                  </percentiles>
                </customValue>
              </customValues>
            </testreport>
            """.replace("<max><oldValue>200</max><newValue>200</newValue></max>",
                        "<max><oldValue>200</oldValue><newValue>200</newValue></max>");

        final TransformerFactory tf = TransformerFactory.newInstance();
        final Transformer cvTx = tf.newTransformer(new StreamSource(new File("config/xsl/diffreport/custom-values.xsl")));
        final StringWriter cvOut = new StringWriter();
        cvTx.transform(new StreamSource(new StringReader(diffXml)), new StreamResult(cvOut));
        final String cvHtml = cvOut.toString();
        assertTrue("Custom values table must contain CvAddedThreePct", cvHtml.contains("CvAddedThreePct"));
        final Matcher cvRowM = Pattern.compile("<tbody>\\s*<tr>(.*?)</tr>\\s*</tbody>", Pattern.DOTALL).matcher(cvHtml);
        assertTrue("Expected customValues tbody row", cvRowM.find());
        final int cvTdCount = countOccurrences(cvRowM.group(1), "<td");
        // 1 name + 4 counts + 4 stats (mean, min, max, dev) + 4 aligned percentiles (p50, p95, p99, empty p99.9) = 13 cells
        assertEquals("Added 3-percentile customValue row must emit 13 <td> cells matching 4-percentile header", 13, cvTdCount);

        // 2) Commons CLI -D parsing across Diff, Trend, and UpdateMain without mutating System properties
        final String testPropKey = "com.xceptance.xlt.test.cli.prop.isolation";
        assertNull(System.getProperty(testPropKey));

        for (final Class<?> mainCls : List.of(DiffReportGeneratorMain.class, TrendReportGeneratorMain.class,
                                              UpdateMain.class))
        {
            final Method optMethod = mainCls.getDeclaredMethod("createCommandLineOptions");
            optMethod.setAccessible(true);
            final Object receiver;
            if (Modifier.isStatic(optMethod.getModifiers()))
            {
                receiver = null;
            }
            else
            {
                final Constructor<?> ctor = mainCls.getDeclaredConstructor();
                ctor.setAccessible(true);
                receiver = ctor.newInstance();
            }
            final Options opts = (Options) optMethod.invoke(receiver);
            final CommandLine parsed = new DefaultParser().parse(opts, new String[]
                {
                    "-D" + testPropKey + "=isolatedVal"
                });
            final Properties props = parsed.getOptionProperties("D");
            assertEquals(mainCls.getSimpleName() + " must parse -D key=value", "isolatedVal", props.getProperty(testPropKey));
        }

        assertNull("CLI -D properties must not leak into System properties", System.getProperty(testPropKey));
    }

    private static int countOccurrences(final String text, final String token)
    {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(token, idx)) != -1)
        {
            count++;
            idx += token.length();
        }
        return count;
    }

    private static String buildSampleTestReportXml(
        final String projectName, final String comment, final List<String> pctKeys,
        final double txMean, final int errCount, final boolean includeAddedTx,
        final boolean includeLegacyReq, final int eventCount)
    {
        final StringBuilder pctCfg = new StringBuilder();
        final StringBuilder pctTags = new StringBuilder();
        if (!pctKeys.isEmpty())
        {
            pctCfg.append("<runtimePercentiles>");
            pctTags.append("<percentiles>");
            for (final String p : pctKeys)
            {
                pctCfg.append("<string>").append(p).append("</string>");
                final double v = Math.round(txMean * (1.0 + Double.parseDouble(p) / 200.0) * 10.0) / 10.0;
                pctTags.append("<p").append(p).append(">").append(v).append("</p").append(p).append(">");
            }
            pctCfg.append("</runtimePercentiles>");
            pctTags.append("</percentiles>");
        }
        else
        {
            pctCfg.append("<runtimePercentiles/>");
        }

        final String addedTx = includeAddedTx
            ? "<transaction><name>TAdded</name><count>10</count><countPerSecond>0.1</countPerSecond><countPerHour>360</countPerHour><errors>0</errors><errorPercentage>0</errorPercentage><mean>210</mean><min>100</min><max>300</max><median>200</median>" +
              pctTags + "</transaction>"
            : "";

        final String legacyReq = includeLegacyReq
            ? "<request><name>LegacyPing [GET]</name><count>50</count><countPerSecond>0.5</countPerSecond><countPerHour>1800</countPerHour><errors>0</errors><errorPercentage>0</errorPercentage><mean>15</mean><min>5</min><max>40</max><median>14</median>" +
              pctTags + "</request>"
            : "";

        final String errBlock = errCount > 0
            ? "<errors><error><count>" + errCount + "</count><testCaseName>TOrder</testCaseName><actionName>Checkout</actionName><requestName>POST</requestName><message>HTTP 500</message><trace>java.lang.RuntimeException: boom</trace></error></errors>"
            : "<errors/>";

        final String evBlock = eventCount > 0
            ? "<events><event><name>SlowStep</name><testCaseName>TOrder</testCaseName><totalCount>" + eventCount + "</totalCount><messages><message><info>Step exceeded budget</info></message></messages></event></events>"
            : "<events/>";

        return String.format(
            Locale.ROOT,
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>%s</projectName>
                <comments><string>%s</string></comments>
                <loadProfile>
                  <testCase>
                    <userName>TOrder</userName>
                    <testCaseClassName>com.example.TOrder</testCaseClassName>
                    <numberOfUsers>5</numberOfUsers>
                    <arrivalRate>0</arrivalRate>
                    <rampUpPeriod>0</rampUpPeriod>
                    <measurementPeriod>600</measurementPeriod>
                    <actionThinkTime>1000</actionThinkTime>
                    <actionThinkTimeDeviation>0</actionThinkTimeDeviation>
                  </testCase>
                </loadProfile>
                <properties>
                  <property name="xlt.custom.flag" value="%s"/>
                </properties>
              </configuration>
              <testReportConfig>
                %s
              </testReportConfig>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 12:10:00 UTC</endTime>
                <duration>600</duration>
                <hits>1000</hits>
                <bytesSent>50000</bytesSent>
                <bytesReceived>500000</bytesReceived>
              </general>
              <summary>
                <transactions>
                  <name>Totals</name>
                  <count>200</count>
                  <countPerSecond>0.33</countPerSecond>
                  <countPerHour>1200</countPerHour>
                  <errors>%d</errors>
                  <errorPercentage>0</errorPercentage>
                  <mean>%.1f</mean>
                  <min>20</min>
                  <max>500</max>
                  <median>%.1f</median>
                  %s
                </transactions>
              </summary>
              <transactions>
                <transaction>
                  <name>TOrder</name>
                  <labels>guest checkout</labels>
                  <count>200</count>
                  <countPerSecond>0.33</countPerSecond>
                  <countPerHour>1200</countPerHour>
                  <errors>%d</errors>
                  <errorPercentage>0</errorPercentage>
                  <mean>%.1f</mean>
                  <min>20</min>
                  <max>500</max>
                  <median>%.1f</median>
                  %s
                </transaction>
                %s
              </transactions>
              <actions/>
              <requests>
                %s
              </requests>
              %s
              %s
              <responseCodes><responseCode><code>200</code><statusText>OK</statusText><count>100</count></responseCode></responseCodes>
              <requestMethods><requestMethod><method>GET</method><count>100</count></requestMethod></requestMethods>
              <contentTypes><contentType><contentType>text/html</contentType><count>100</count></contentType></contentTypes>
              <hosts><host><name>example.com</name><count>100</count></host></hosts>
            </testreport>
            """,
            projectName,
            comment,
            comment,
            pctCfg.toString(),
            errCount,
            txMean,
            txMean * 0.9,
            pctTags.toString(),
            errCount,
            txMean,
            txMean * 0.9,
            pctTags.toString(),
            addedTx,
            legacyReq,
            errBlock,
            evBlock);
    }

    private static Map<String, Object> findByName(final List<Map<String, Object>> items, final String name)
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

    private Map<String, Object> readJsBundle(final File jsFile, final String globalVarName) throws Exception
    {
        assertTrue("Expected JS bundle file to exist: " + jsFile, jsFile.isFile());
        final String raw = Files.readString(jsFile.toPath(), StandardCharsets.UTF_8).trim();
        final String prefix = "window." + globalVarName + " = ";
        assertTrue("Expected prefix '" + prefix + "' in " + jsFile.getName(), raw.startsWith(prefix));
        assertTrue("Expected trailing semicolon in " + jsFile.getName(), raw.endsWith(";"));
        final String json = raw.substring(prefix.length(), raw.length() - 1);
        return objectMapper.readValue(json, new TypeReference<Map<String, Object>>()
        {
        });
    }

    private static void restoreSystemProperty(final String key, final String prevVal)
    {
        if (prevVal == null)
        {
            System.clearProperty(key);
        }
        else
        {
            System.setProperty(key, prevVal);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testComparisonPlainCommentPreservesInequalitiesUnescapesEntitiesAndConfigAcceptsYesNo() throws Exception
    {
        // 1. Diff/Trend configuration accepts yes/no as well as true/false for linkToReports
        final Properties yesProps = new Properties();
        yesProps.setProperty(DiffReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, "yes");
        final DiffReportGeneratorConfiguration diffCfgYes = new DiffReportGeneratorConfiguration(
            new File("."), new File("config"), yesProps);
        assertTrue(diffCfgYes.isLinkToReports());

        final Properties noProps = new Properties();
        noProps.setProperty(TrendReportGeneratorConfiguration.PROP_LINK_TO_REPORTS, "no");
        final TrendReportGeneratorConfiguration trendCfgNo = new TrendReportGeneratorConfiguration(
            new File("."), new File("config"), noProps);
        assertFalse(trendCfgNo.isLinkToReports());

        // 2. commentPlain preserves "< 1% and rps > 50" and unescapes HTML entities (&amp;, &lt;=)
        final File run1Dir = tempFolder.newFolder("cmp-ent-1");
        final File run2Dir = tempFolder.newFolder("cmp-ent-2");
        final File outDir = tempFolder.newFolder("cmp-ent-out");
        final String runXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>EntityShop</projectName>
                <comments>
                  <string>&lt;div class="markdown"&gt;&lt;p&gt;R&amp;amp;D target: err &amp;lt; 1% and rps &amp;gt; 50&lt;/p&gt;&lt;/div&gt;</string>
                  <string>Plain check: latency &lt; 250 ms &amp; throughput &gt; 40/s</string>
                </comments>
              </configuration>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 12:05:00 UTC</endTime>
                <duration>300</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests/>
            </testreport>
            """;
        Files.writeString(new File(run1Dir, "testreport.xml").toPath(), runXml, StandardCharsets.UTF_8);
        Files.writeString(new File(run2Dir, "testreport.xml").toPath(), runXml, StandardCharsets.UTF_8);

        final Document doc1 = ModernReportGenerator.parseXmlDocument(new File(run1Dir, "testreport.xml"));
        final Document doc2 = ModernReportGenerator.parseXmlDocument(new File(run2Dir, "testreport.xml"));
        final ModernComparisonReportGenerator gen = new ModernComparisonReportGenerator();
        gen.generateFromTestReports(
            "diff",
            "EntityShop",
            List.of(
                new ModernComparisonReportGenerator.RunInput("run-1", run1Dir, doc1),
                new ModernComparisonReportGenerator.RunInput("run-2", run2Dir, doc2)),
            new File("config"),
            outDir,
            false);

        final Map<String, Object> meta = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        final List<Map<String, Object>> runs = (List<Map<String, Object>>) meta.get("runs");
        final String plain = String.valueOf(runs.get(0).get("commentPlain"));
        assertTrue("Expected unescaped '&' and '< 1% and rps > 50' in commentPlain, got: " + plain,
                   plain.contains("R&D target: err < 1% and rps > 50"));
        assertTrue("Expected plain inequality preserved without tag stripping, got: " + plain,
                   plain.contains("Plain check: latency < 250 ms & throughput > 40/s"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testAggregateSummaryDoesNotCollideWithRegularTimerNamedAllTransactions() throws Exception
    {
        final File run1Dir = tempFolder.newFolder("agg-collide-run-1");
        final File run2Dir = tempFolder.newFolder("agg-collide-run-2");
        final File outDir = tempFolder.newFolder("agg-collide-out");

        final String xml1 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration><projectName>P</projectName></configuration>
              <general><startTime>2026-08-31 12:00:00 UTC</startTime><endTime>2026-08-31 12:01:00 UTC</endTime><duration>60</duration></general>
              <summary>
                <transactions><name>All Transactions</name><count>100</count><mean>200</mean><min>10</min><max>500</max></transactions>
              </summary>
              <transactions>
                <transaction><name>All Transactions</name><count>5</count><mean>999</mean><min>900</min><max>1100</max></transaction>
              </transactions>
            </testreport>
            """;
        final String xml2 = xml1.replace("<count>100</count><mean>200</mean>", "<count>120</count><mean>210</mean>");
        final File f1 = new File(run1Dir, "testreport.xml");
        final File f2 = new File(run2Dir, "testreport.xml");
        Files.writeString(f1.toPath(), xml1, StandardCharsets.UTF_8);
        Files.writeString(f2.toPath(), xml2, StandardCharsets.UTF_8);
        final Document doc1 = ModernReportGenerator.parseXmlDocument(f1);
        final Document doc2 = ModernReportGenerator.parseXmlDocument(f2);

        new ModernComparisonReportGenerator().generateFromTestReports(
            "diff",
            "P",
            List.of(
                new ModernComparisonReportGenerator.RunInput("run-1", run1Dir, doc1),
                new ModernComparisonReportGenerator.RunInput("run-2", run2Dir, doc2)),
            new File("config"),
            outDir,
            false);

        final Map<String, Object> txBundle = readJsBundle(new File(outDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        final List<Map<String, Object>> items = (List<Map<String, Object>>) txBundle.get("items");
        assertEquals("Expected separate aggregate item and regular item despite identical names", 2, items.size());
        assertEquals(Boolean.TRUE, items.get(0).get("isAggregate"));
        assertEquals(100, ((Number) ((List<Map<String, Object>>) items.get(0).get("runs")).get(0).get("count")).intValue());
        assertEquals(Boolean.FALSE, items.get(1).get("isAggregate"));
        assertEquals(5, ((Number) ((List<Map<String, Object>>) items.get(1).get("runs")).get(0).get("count")).intValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testDiffBundlesSelfContainedTimeSeriesShardsAndSummaryTimeSeries() throws Exception
    {
        final File run1Dir = tempFolder.newFolder("ts-run-1");
        final File run2Dir = tempFolder.newFolder("ts-run-2");
        final File outDir = tempFolder.newFolder("ts-diff-out");

        final String xmlTemplate = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration><projectName>OverlayShop</projectName></configuration>
              <general>
                <startTime>%s</startTime>
                <endTime>%s</endTime>
                <duration>120</duration>
                <maxConcurrentUsers>%d</maxConcurrentUsers>
              </general>
              <summary>
                <transactions><name>All Transactions</name><count>100</count><mean>%d</mean><min>50</min><max>400</max></transactions>
                <timeSeries>
                  <interval>60</interval>
                  <buckets>2</buckets>
                  <sourceResolution>1</sourceResolution>
                  <rows>
                    <row>
                      <elapsed>0</elapsed>
                      <time>%s</time>
                      <transactionMean>%d</transactionMean>
                      <transactionCountPerSecond>1.5</transactionCountPerSecond>
                      <transactionErrorsPerSecond>0.0</transactionErrorsPerSecond>
                      <actionMean>80</actionMean>
                      <actionCountPerSecond>3.0</actionCountPerSecond>
                      <actionErrorsPerSecond>0.0</actionErrorsPerSecond>
                      <requestMean>25</requestMean>
                      <requestCountPerSecond>12.0</requestCountPerSecond>
                      <requestErrorsPerSecond>0.0</requestErrorsPerSecond>%s
                    </row>
                    <row>
                      <elapsed>60</elapsed>
                      <time>%s</time>
                      <transactionMean>%d</transactionMean>
                      <transactionCountPerSecond>2.0</transactionCountPerSecond>
                      <transactionErrorsPerSecond>0.1</transactionErrorsPerSecond>
                      <actionMean>95</actionMean>
                      <actionCountPerSecond>3.5</actionCountPerSecond>
                      <actionErrorsPerSecond>0.1</actionErrorsPerSecond>
                      <requestMean>30</requestMean>
                      <requestCountPerSecond>15.0</requestCountPerSecond>
                      <requestErrorsPerSecond>0.0</requestErrorsPerSecond>%s
                    </row>
                  </rows>
                </timeSeries>
              </summary>
              <transactions>
                <transaction><name>TBrowse</name><count>100</count><mean>%d</mean><min>50</min><max>400</max></transaction>
              </transactions>
              <actions/>
              <requests/>
            </testreport>
            """;

        final File xml1File = new File(run1Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File xml2File = new File(run2Dir, XltConstants.LOAD_REPORT_XML_FILENAME);
        Files.writeString(xml1File.toPath(),
                          String.format(Locale.US, xmlTemplate,
                                        "2026-09-24 08:00:00 UTC", "2026-09-24 08:02:00 UTC", 45,
                                        200, "2026-09-24 08:00:00 UTC", 190, "\n                      <concurrentUsers>30</concurrentUsers>",
                                        "2026-09-24 08:01:00 UTC", 210, "\n                      <concurrentUsers>45</concurrentUsers>", 200),
                          StandardCharsets.UTF_8);
        Files.writeString(xml2File.toPath(),
                          String.format(Locale.US, xmlTemplate,
                                        "2026-09-25 10:00:00 UTC", "2026-09-25 10:02:00 UTC", 50,
                                        260, "2026-09-25 10:00:00 UTC", 240, "",
                                        "2026-09-25 10:01:00 UTC", 280, "", 260),
                          StandardCharsets.UTF_8);

        // Run 1 uses modern sharded charts/series/transactions-0.js
        final File run1SeriesDir = new File(run1Dir, "charts/series");
        assertTrue(run1SeriesDir.mkdirs());
        final String run1ShardContent =
            "window.__xltRegisterChartSeriesBatch&&window.__xltRegisterChartSeriesBatch("
            + "{\"charts/transactions/All Transactions.json\":{\"t0\":1790236800000,\"s\":1000,\"d\":[[0,190,100,300,1.5],[60,210,120,340,2.0]]},"
            + "\"charts/transactions/TBrowse.json\":{\"t0\":1790236800000,\"s\":1000,\"d\":[[0,185,95,290,1.4],[60,205,110,330,1.9]]}});\n";
        Files.writeString(new File(run1SeriesDir, "transactions-0.js").toPath(), run1ShardContent, StandardCharsets.UTF_8);

        // Run 2 uses legacy loose charts/transactions/*.json files
        final File run2TxChartsDir = new File(run2Dir, "charts/transactions");
        assertTrue(run2TxChartsDir.mkdirs());
        final File run2AllJson = new File(run2TxChartsDir, "All Transactions.json");
        final File run2BrowseJson = new File(run2TxChartsDir, "TBrowse.json");
        Files.writeString(run2AllJson.toPath(),
                          "[[1790330400000,240,110,360,1.6],[1790330460000,280,140,420,2.1]]",
                          StandardCharsets.UTF_8);
        Files.writeString(run2BrowseJson.toPath(),
                          "[[1790330400000,235,105,355,1.5],[1790330460000,275,135,410,2.0]]",
                          StandardCharsets.UTF_8);

        final Document doc1 = ModernReportGenerator.parseXmlDocument(xml1File);
        final Document doc2 = ModernReportGenerator.parseXmlDocument(xml2File);
        final List<ModernComparisonReportGenerator.RunInput> inputs = List.of(
            new ModernComparisonReportGenerator.RunInput("run-1", run1Dir, doc1),
            new ModernComparisonReportGenerator.RunInput("run-2", run2Dir, doc2));

        new ModernComparisonReportGenerator().generateFromTestReports("diff", "OverlayShop", inputs, new File("config"), outDir, false);

        // Source legacy JSON files must remain completely untouched
        assertTrue("Source loose JSON files must not be modified or deleted", run2AllJson.isFile());
        assertTrue("Source loose JSON files must not be modified or deleted", run2BrowseJson.isFile());

        // Self-contained sharded bundles and dynamic chart JS must exist in diff output
        final File outShard0 = new File(outDir, "charts/series/r0-transactions-0.js");
        final File outShard1 = new File(outDir, "charts/series/r1-transactions-0.js");
        assertTrue("Expected self-contained shard for run 0", outShard0.isFile());
        assertTrue("Expected self-contained shard for run 1", outShard1.isFile());
        assertTrue("Expected comparison-dynamic-chart.js asset", new File(outDir, "js/comparison-dynamic-chart.js").isFile());

        final String shard0Raw = Files.readString(outShard0.toPath(), StandardCharsets.UTF_8);
        final String shard1Raw = Files.readString(outShard1.toPath(), StandardCharsets.UTF_8);
        assertTrue(shard0Raw.startsWith("window.__xltRegisterComparisonSeriesBatch&&window.__xltRegisterComparisonSeriesBatch(0,{"));
        assertTrue(shard1Raw.startsWith("window.__xltRegisterComparisonSeriesBatch&&window.__xltRegisterComparisonSeriesBatch(1,{"));
        assertTrue(shard1Raw.contains("\"t0\":1790330400000"));

        // Metadata capability flag and maxConcurrentUsers
        final Map<String, Object> meta = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        final Map<String, Object> caps = (Map<String, Object>) meta.get("capabilities");
        assertEquals(Boolean.TRUE, caps.get("hasTimeSeries"));
        final List<Map<String, Object>> metaRuns = (List<Map<String, Object>>) meta.get("runs");
        assertEquals(45, ((Number) metaRuns.get(0).get("maxConcurrentUsers")).intValue());
        assertEquals(50, ((Number) metaRuns.get(1).get("maxConcurrentUsers")).intValue());

        // Overview summary timeSeries bundled compactly (run 0 with concurrentUsers, run 1 legacy without)
        final Map<String, Object> overview = readJsBundle(new File(outDir, "js/overview-data.js"), "XLT_OVERVIEW");
        final List<Map<String, Object>> ovTs = (List<Map<String, Object>>) overview.get("timeSeries");
        assertNotNull(ovTs);
        assertEquals(2, ovTs.size());
        assertEquals(60, ((Number) ovTs.get(0).get("interval")).intValue());
        assertEquals(Boolean.TRUE, ovTs.get(0).get("hasConcurrentUsers"));
        assertNull(ovTs.get(1).get("hasConcurrentUsers"));
        final List<List<Number>> ovRows0 = (List<List<Number>>) ovTs.get(0).get("rows");
        final List<List<Number>> ovRows1 = (List<List<Number>>) ovTs.get(1).get("rows");
        assertEquals(2, ovRows0.size());
        assertEquals(11, ovRows0.get(0).size());
        assertEquals(30, ovRows0.get(0).get(10).intValue());
        assertEquals(45, ovRows0.get(1).get(10).intValue());
        assertEquals(10, ovRows1.get(0).size());
        assertEquals(190, ovRows0.get(0).get(1).intValue());

        // Transaction items carry seriesKey and per-run seriesShard pointers
        final Map<String, Object> txBundle = readJsBundle(new File(outDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        final List<Map<String, Object>> txItems = (List<Map<String, Object>>) txBundle.get("items");
        final Map<String, Object> browse = findByName(txItems, "TBrowse");
        assertNotNull(browse);
        assertEquals("charts/transactions/TBrowse.json", browse.get("seriesKey"));
        final List<Map<String, Object>> browseRuns = (List<Map<String, Object>>) browse.get("runs");
        assertEquals("charts/series/r0-transactions-0.js", browseRuns.get(0).get("seriesShard"));
        assertEquals("charts/series/r1-transactions-0.js", browseRuns.get(1).get("seriesShard"));

        // Trend reports must skip time-series bundling altogether
        final File trendOutDir = tempFolder.newFolder("ts-trend-out");
        new ModernComparisonReportGenerator().generateFromTestReports("trend", "OverlayShop", inputs, new File("config"), trendOutDir, false);
        assertFalse("Trend reports should not copy charts/series shards", new File(trendOutDir, "charts/series").exists());
        final Map<String, Object> trendMeta = readJsBundle(new File(trendOutDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.FALSE, ((Map<String, Object>) trendMeta.get("capabilities")).get("hasTimeSeries"));
        final Map<String, Object> trendOverview = readJsBundle(new File(trendOutDir, "js/overview-data.js"), "XLT_OVERVIEW");
        assertNull("Trend overview should omit timeSeries", trendOverview.get("timeSeries"));
        final Map<String, Object> trendTx = readJsBundle(new File(trendOutDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        final Map<String, Object> trendBrowse = findByName((List<Map<String, Object>>) trendTx.get("items"), "TBrowse");
        assertNull(trendBrowse.get("seriesKey"));

        // Classic cleanup removes self-contained diff shards and comparison-dynamic-chart.js
        ModernComparisonReportGenerator.cleanStaleModernArtifacts(outDir, List.of("index.html"));
        assertFalse(new File(outDir, "charts/series").exists());
        assertFalse(new File(outDir, "js/comparison-dynamic-chart.js").exists());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testComparisonThresholdsConfigAndMetaBundleEmission() throws Exception
    {
        final File homeDir = new File(".").getAbsoluteFile();
        final File configDir = new File("config").getAbsoluteFile();

        // 1. Default values for both diff and trend configurations
        final DiffReportGeneratorConfiguration defaultDiffCfg = new DiffReportGeneratorConfiguration(homeDir, configDir, null);
        final ModernComparisonReportGenerator.ComparisonThresholds dDef = defaultDiffCfg.getComparisonThresholds();
        assertEquals(5.0, dDef.getRuntimeRelativePercentage(), 0.0001);
        assertEquals(10L, dDef.getRuntimeMinAbsMs());
        assertEquals(0L, dDef.getRuntimeForceAbsMs());
        assertEquals(0.0, dDef.getErrorsRelativePercentage(), 0.0001);
        assertEquals(1, dDef.getErrorsMinAbs());

        final TrendReportGeneratorConfiguration defaultTrendCfg = new TrendReportGeneratorConfiguration(homeDir, configDir, null);
        final ModernComparisonReportGenerator.ComparisonThresholds tDef = defaultTrendCfg.getComparisonThresholds();
        assertEquals(5.0, tDef.getRuntimeRelativePercentage(), 0.0001);
        assertEquals(10L, tDef.getRuntimeMinAbsMs());
        assertEquals(0L, tDef.getRuntimeForceAbsMs());
        assertEquals(0.0, tDef.getErrorsRelativePercentage(), 0.0001);
        assertEquals(1, tDef.getErrorsMinAbs());

        // 2. Property overrides for both diff and trend configurations
        final Properties diffOverrides = new Properties();
        diffOverrides.setProperty(DiffReportGeneratorConfiguration.PROP_THRESHOLDS_RUNTIME_RELATIVE_PERCENTAGE, "10.0");
        diffOverrides.setProperty(DiffReportGeneratorConfiguration.PROP_THRESHOLDS_RUNTIME_MIN_ABS_MS, "15");
        diffOverrides.setProperty(DiffReportGeneratorConfiguration.PROP_THRESHOLDS_RUNTIME_FORCE_ABS_MS, "500");
        diffOverrides.setProperty(DiffReportGeneratorConfiguration.PROP_THRESHOLDS_ERRORS_RELATIVE_PERCENTAGE, "12.5");
        diffOverrides.setProperty(DiffReportGeneratorConfiguration.PROP_THRESHOLDS_ERRORS_MIN_ABS, "3");
        final DiffReportGeneratorConfiguration customDiffCfg = new DiffReportGeneratorConfiguration(homeDir, configDir, diffOverrides);
        final ModernComparisonReportGenerator.ComparisonThresholds dCustom = customDiffCfg.getComparisonThresholds();
        assertEquals(10.0, dCustom.getRuntimeRelativePercentage(), 0.0001);
        assertEquals(15L, dCustom.getRuntimeMinAbsMs());
        assertEquals(500L, dCustom.getRuntimeForceAbsMs());
        assertEquals(12.5, dCustom.getErrorsRelativePercentage(), 0.0001);
        assertEquals(3, dCustom.getErrorsMinAbs());

        final Properties trendOverrides = new Properties();
        trendOverrides.setProperty(TrendReportGeneratorConfiguration.PROP_THRESHOLDS_RUNTIME_RELATIVE_PERCENTAGE, "7.5");
        trendOverrides.setProperty(TrendReportGeneratorConfiguration.PROP_THRESHOLDS_RUNTIME_MIN_ABS_MS, "20");
        trendOverrides.setProperty(TrendReportGeneratorConfiguration.PROP_THRESHOLDS_RUNTIME_FORCE_ABS_MS, "250");
        trendOverrides.setProperty(TrendReportGeneratorConfiguration.PROP_THRESHOLDS_ERRORS_RELATIVE_PERCENTAGE, "5.0");
        trendOverrides.setProperty(TrendReportGeneratorConfiguration.PROP_THRESHOLDS_ERRORS_MIN_ABS, "2");
        final TrendReportGeneratorConfiguration customTrendCfg = new TrendReportGeneratorConfiguration(homeDir, configDir, trendOverrides);
        final ModernComparisonReportGenerator.ComparisonThresholds tCustom = customTrendCfg.getComparisonThresholds();
        assertEquals(7.5, tCustom.getRuntimeRelativePercentage(), 0.0001);
        assertEquals(20L, tCustom.getRuntimeMinAbsMs());
        assertEquals(250L, tCustom.getRuntimeForceAbsMs());
        assertEquals(5.0, tCustom.getErrorsRelativePercentage(), 0.0001);
        assertEquals(2, tCustom.getErrorsMinAbs());

        // 3. Reject negative threshold values
        assertThrows(IllegalArgumentException.class,
                     () -> new ModernComparisonReportGenerator.ComparisonThresholds(-1.0, 5L, 0L, 0.0, 1));
        assertThrows(IllegalArgumentException.class,
                     () -> new ModernComparisonReportGenerator.ComparisonThresholds(5.0, -5L, 0L, 0.0, 1));
        assertThrows(IllegalArgumentException.class,
                     () -> new ModernComparisonReportGenerator.ComparisonThresholds(5.0, 5L, -1L, 0.0, 1));
        assertThrows(IllegalArgumentException.class,
                     () -> new ModernComparisonReportGenerator.ComparisonThresholds(5.0, 5L, 0L, -2.0, 1));
        assertThrows(IllegalArgumentException.class,
                     () -> new ModernComparisonReportGenerator.ComparisonThresholds(5.0, 5L, 0L, 0.0, -1));

        // 4. Emitted into report-meta.js under window.XLT_META.thresholds
        final File run1Dir = tempFolder.newFolder("th-run-1");
        final File run2Dir = tempFolder.newFolder("th-run-2");
        final File xml1File = new File(run1Dir, "testreport.xml");
        final File xml2File = new File(run2Dir, "testreport.xml");
        Files.writeString(xml1File.toPath(),
                          buildSampleTestReportXml("ThresholdShop", "Run 1", List.of("50", "95"), 100.0, 0, false, false, 0),
                          StandardCharsets.UTF_8);
        Files.writeString(xml2File.toPath(),
                          buildSampleTestReportXml("ThresholdShop", "Run 2", List.of("50", "95"), 112.0, 2, false, false, 0),
                          StandardCharsets.UTF_8);
        final Document d1 = ModernReportGenerator.parseXmlDocument(xml1File);
        final Document d2 = ModernReportGenerator.parseXmlDocument(xml2File);
        final List<ModernComparisonReportGenerator.RunInput> inputs = List.of(
            new ModernComparisonReportGenerator.RunInput("th-run-1", run1Dir, d1),
            new ModernComparisonReportGenerator.RunInput("th-run-2", run2Dir, d2));

        final File outDir = tempFolder.newFolder("th-diff-out");
        new ModernComparisonReportGenerator().generateFromTestReports("diff", "ThresholdShop", inputs, configDir, outDir, false, dCustom);

        final Map<String, Object> meta = readJsBundle(new File(outDir, "js/report-meta.js"), "XLT_META");
        final Map<String, Object> th = (Map<String, Object>) meta.get("thresholds");
        assertNotNull("Expected thresholds block in report-meta.js", th);
        assertEquals(10.0, ((Number) th.get("runtimeRelativePercentage")).doubleValue(), 0.0001);
        assertEquals(15L, ((Number) th.get("runtimeMinAbsMs")).longValue());
        assertEquals(500L, ((Number) th.get("runtimeForceAbsMs")).longValue());
        assertEquals(12.5, ((Number) th.get("errorsRelativePercentage")).doubleValue(), 0.0001);
        assertEquals(3, ((Number) th.get("errorsMinAbs")).intValue());
    }
}
