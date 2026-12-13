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

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.filefilter.FileFilterUtils;
import org.apache.commons.io.filefilter.IOFileFilter;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xceptance.common.util.ProductInformation;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.report.pdf.PdfReportGenerator;

/**
 * Generates modern client-rendered report data bundles ({@code js/report-meta.js} and per-page {@code js/*-data.js})
 * from {@code testreport.xml}, optional {@code scorecard.xml}, and optional {@code charts/*&#47;*.json} /
 * {@code charts/series/*.js} time-series files, and manages copying static template assets from
 * {@code config/testreport-modern/}.
 */
public class ModernReportGenerator
{
    /** Default number of time-slice buckets used for duration-agnostic sparklines. */
    public static final int SPARKLINE_BUCKETS = 24;

    /** Default target maximum size (in UTF-8 characters/bytes) for each sharded dynamic chart series JS bundle. */
    public static final int DEFAULT_CHART_SERIES_SHARD_MAX_BYTES = 384 * 1024;

    static final String CHART_SERIES_SHARD_DIR = "series";

    private static final String CHART_SERIES_BATCH_PREFIX = "window.__xltRegisterChartSeriesBatch&&window.__xltRegisterChartSeriesBatch(";

    private static final String CHART_SERIES_BATCH_SUFFIX = ");\n";

    private static final Logger LOG = LoggerFactory.getLogger(ModernReportGenerator.class);

    private static final DateTimeFormatter XLT_DATE_FMT = new DateTimeFormatterBuilder()
        .appendPattern("yyyy-MM-dd HH:mm:ss")
        .optionalStart()
        .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
        .optionalEnd()
        .appendPattern(" z")
        .toFormatter(Locale.US);

    private static final List<String> CHART_SERIES_SUBDIRS = List.of(
        "transactions", "actions", "requests", "custom", "customvalues", "pageLoadTimings");

    private static final Pattern COMMENT_NAME_PATTERN = Pattern.compile(
        "<[^>]*class\\s*=\\s*['\"][^'\"]*\\bname\\b[^'\"]*['\"][^>]*>(.*?)</div\\s*>",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern COMMENT_XTC_HEADING_PATTERN = Pattern.compile(
        "<div[^>]*class\\s*=\\s*['\"][^'\"]*\\bxtc[_-]comment\\b[^'\"]*['\"][^>]*>\\s*<(?:strong|b)[^>]*>(.*?)</(?:strong|b)>",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("</?[a-zA-Z!][^>]*>");

    private static final Pattern HTML_ENTITY_PATTERN = Pattern.compile("&(#x?[0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);");

    private static final Set<String> NUMERIC_CELL_TAGS = Set.of("int", "long", "double", "float", "big-decimal", "short", "byte");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final JsonFactory jsonFactory = objectMapper.getFactory();

    private final int chartSeriesShardMaxBytes;

    /**
     * Creates a {@link ModernReportGenerator} using the default chart series shard size
     * ({@value #DEFAULT_CHART_SERIES_SHARD_MAX_BYTES} bytes).
     */
    public ModernReportGenerator()
    {
        this(DEFAULT_CHART_SERIES_SHARD_MAX_BYTES);
    }

    /**
     * Creates a {@link ModernReportGenerator} with a custom maximum size per sharded dynamic chart series JS file.
     *
     * @param chartSeriesShardMaxBytes
     *            target maximum uncompressed size per shard file (must be positive)
     */
    public ModernReportGenerator(final int chartSeriesShardMaxBytes)
    {
        this.chartSeriesShardMaxBytes = Math.max(1, chartSeriesShardMaxBytes);
    }

    /**
     * Copies static HTML/CSS/JS/font/image template files from {@code templateDir} ({@code config/testreport-modern})
     * into {@code reportDir}, omitting {@code scorecard.html} when {@code scorecardPresent} is {@code false}.
     *
     * @param templateDir
     *            the source modern template directory
     * @param reportDir
     *            the target report directory
     * @param scorecardPresent
     *            whether scorecard output is present for this report
     * @throws IOException
     *             if copying template files fails
     */
    public void copyTemplateResources(final File templateDir, final File reportDir, final boolean scorecardPresent) throws IOException
    {
        if (templateDir == null || !templateDir.isDirectory())
        {
            throw new FileNotFoundException("Modern report template directory not found: " + templateDir);
        }

        FileUtils.forceMkdir(reportDir);

        IOFileFilter filter = FileFilterUtils.makeSVNAware(null);
        if (!scorecardPresent)
        {
            final IOFileFilter skipScorecardHtml = new IOFileFilter()
            {
                @Override
                public boolean accept(final File file)
                {
                    return !(file.isFile() && file.getParentFile() != null && file.getParentFile().equals(templateDir)
                             && XltConstants.SCORECARD_REPORT_HTML_FILENAME.equals(file.getName()));
                }

                @Override
                public boolean accept(final File dir, final String name)
                {
                    return !(dir != null && dir.equals(templateDir) && XltConstants.SCORECARD_REPORT_HTML_FILENAME.equals(name));
                }
            };
            filter = FileFilterUtils.and(filter, skipScorecardHtml);
        }

        FileUtils.copyDirectory(templateDir, reportDir, filter, false);

        if (!scorecardPresent)
        {
            FileUtils.deleteQuietly(new File(reportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME));
            FileUtils.deleteQuietly(new File(new File(reportDir, "js"), "scorecard-data.js"));
        }
    }

    /**
     * Generates {@code js/report-meta.js} and all per-page {@code js/*-data.js} bundles for {@code reportDir} by
     * reading {@code <reportDir>/testreport.xml}, optional {@code <reportDir>/scorecard.xml}, and optional
     * {@code <reportDir>/charts/*&#47;*.json}.
     *
     * @param reportDir
     *            the target report directory containing {@code testreport.xml}
     * @throws Exception
     *             if {@code testreport.xml} is missing or bundle generation fails
     */
    public void generateReportBundles(final File reportDir) throws Exception
    {
        final File xmlFile = new File(reportDir, XltConstants.LOAD_REPORT_XML_FILENAME);
        final File scFile = new File(reportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME);
        generateReportBundles(xmlFile, reportDir, scFile.isFile() ? scFile : null);
    }

    /**
     * Generates {@code js/report-meta.js} and all per-page {@code js/*-data.js} bundles from {@code testReportXmlFile}
     * and optional {@code scorecardXmlFile} into {@code <reportDir>/js/}.
     *
     * @param testReportXmlFile
     *            the {@code testreport.xml} file to read
     * @param reportDir
     *            the target report output directory
     * @param scorecardXmlFile
     *            optional {@code scorecard.xml} file (may be {@code null} or non-existent)
     * @throws Exception
     *             if XML parsing or JS bundle serialization fails
     */
    public void generateReportBundles(final File testReportXmlFile, final File reportDir, final File scorecardXmlFile) throws Exception
    {
        generateReportBundles(testReportXmlFile, reportDir, scorecardXmlFile, false);
    }

    /**
     * Generates {@code js/report-meta.js} and all per-page {@code js/*-data.js} bundles from {@code testReportXmlFile}
     * and optional {@code scorecardXmlFile} into {@code <reportDir>/js/}.
     *
     * @param testReportXmlFile
     *            the {@code testreport.xml} file to read
     * @param reportDir
     *            the target report output directory
     * @param scorecardXmlFile
     *            optional {@code scorecard.xml} file (may be {@code null} or non-existent)
     * @param pdfReportExpected
     *            whether a PDF report is enabled/expected to be generated alongside the HTML report
     * @throws Exception
     *             if XML parsing or JS bundle serialization fails
     */
    public void generateReportBundles(final File testReportXmlFile, final File reportDir, final File scorecardXmlFile,
                                      final boolean pdfReportExpected) throws Exception
    {
        if (testReportXmlFile == null || !testReportXmlFile.isFile())
        {
            throw new FileNotFoundException("Report XML file does not exist: " + testReportXmlFile);
        }

        final File jsDir = new File(reportDir, "js");
        FileUtils.forceMkdir(jsDir);

        final Document doc = parseXmlDocument(testReportXmlFile);
        final Element root = doc.getDocumentElement();

        final File effectiveScorecardXml = (scorecardXmlFile != null && scorecardXmlFile.isFile())
            ? scorecardXmlFile
            : new File(reportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME);
        final boolean hasScorecard = effectiveScorecardXml.isFile();

        Map<String, Object> fullScorecard = null;
        Map<String, Object> scorecardSummary = createAbsentScorecardSummary();
        if (hasScorecard)
        {
            final ScorecardParsed parsedSc = parseScorecardXmlSafe(effectiveScorecardXml);
            fullScorecard = parsedSc.fullBundle;
            scorecardSummary = parsedSc.summary;
        }

        // 1. General & Configuration metadata
        final Element generalEl = firstChildElement(root, "general");
        final Element summaryEl = firstChildElement(root, "summary");
        final Element configEl = firstChildElement(root, "configuration");
        final Element testReportCfgEl = firstChildElement(root, "testReportConfig");
        final Element errorsRootEl = firstChildElement(root, "errors");

        final String startTimeStr = childText(generalEl, "startTime", "");
        final String endTimeStr = childText(generalEl, "endTime", "");
        final long durationSec = childLong(generalEl, "duration", 0L);
        final long bytesSent = childLong(generalEl, "bytesSent", 0L);
        final long bytesReceived = childLong(generalEl, "bytesReceived", 0L);
        final long hits = childLong(generalEl, "hits", 0L);
        final Element maxConcurrentUsersEl = firstChildElement(generalEl, "maxConcurrentUsers");
        final Long maxConcurrentUsers = maxConcurrentUsersEl != null && StringUtils.isNotBlank(maxConcurrentUsersEl.getTextContent())
            ? Long.valueOf(parseLongSafe(maxConcurrentUsersEl.getTextContent(), 0L))
            : null;

        final long startTimeMs = parseTimestampMs(startTimeStr);
        final long endTimeMs = parseTimestampMs(endTimeStr);
        final long durationMs = durationSec > 0 ? durationSec * 1000L : Math.max(0L, endTimeMs - startTimeMs);
        final String durationDisplay = formatDurationHms(durationSec > 0 ? durationSec : durationMs / 1000L);

        // Version info
        final Element versionEl = firstChildElement(configEl, "version");
        final ProductInformation prodInfo = ProductInformation.getProductInformation();
        final String productName = nonBlankOrDefault(childText(versionEl, "productName", null), prodInfo.getProductName());
        final String productVersion = nonBlankOrDefault(childText(versionEl, "version", null), prodInfo.getVersion());
        final String productUrl = nonBlankOrDefault(
            childText(versionEl, "productURL", null),
            prodInfo.getProductURL() != null ? prodInfo.getProductURL().toString() : "");
        final String revisionNumber = childText(versionEl, "revisionNumber", "");
        final String buildDate = childText(versionEl, "buildDate", "");
        final String vendorName = childText(versionEl, "vendorName", "");

        final String projectName = childText(configEl, "projectName", "").trim();
        final List<String> comments = readStringList(firstChildElement(configEl, "comments"), "string");
        final Map<String, String> rating = parseRating(firstChildElement(configEl, "rating"));

        // Properties
        final List<Map<String, String>> propertiesList = new ArrayList<>();
        String xtcLoadTestName = null;
        String xtcOrganization = null;
        String xtcProject = null;
        String xtcLoadTestId = null;
        String xtcResultId = null;
        String xtcReportId = null;
        final Element propsEl = firstChildElement(configEl, "properties");
        if (propsEl != null)
        {
            for (final Element propEl : childElements(propsEl, "property"))
            {
                final String name = propEl.getAttribute("name");
                final String value = propEl.getAttribute("value");
                final Map<String, String> entry = new LinkedHashMap<>(2);
                entry.put("name", name);
                entry.put("value", value);
                propertiesList.add(entry);
                if ("com.xceptance.xtc.loadtest.name".equals(name) && StringUtils.isNotBlank(value))
                {
                    xtcLoadTestName = value.trim();
                }
                else if ("com.xceptance.xtc.organization".equals(name) && StringUtils.isNotBlank(value))
                {
                    xtcOrganization = value.trim();
                }
                else if ("com.xceptance.xtc.project".equals(name) && StringUtils.isNotBlank(value))
                {
                    xtcProject = value.trim();
                }
                else if ("com.xceptance.xtc.loadtest.run.id".equals(name) && StringUtils.isNotBlank(value))
                {
                    xtcLoadTestId = value.trim();
                }
                else if ("com.xceptance.xtc.loadtest.result.id".equals(name) && StringUtils.isNotBlank(value))
                {
                    xtcResultId = value.trim();
                }
                else if ("com.xceptance.xtc.loadtest.report.id".equals(name) && StringUtils.isNotBlank(value))
                {
                    xtcReportId = value.trim();
                }
            }
            propertiesList.sort(Comparator.comparing(m -> m.getOrDefault("name", "")));
        }

        Map<String, String> xtcMeta = null;
        if (StringUtils.isNotBlank(xtcOrganization))
        {
            xtcMeta = new LinkedHashMap<>(5);
            xtcMeta.put("organization", xtcOrganization);
            xtcMeta.put("project", StringUtils.defaultString(xtcProject));
            xtcMeta.put("loadTestId", StringUtils.defaultString(xtcLoadTestId));
            xtcMeta.put("resultId", StringUtils.defaultString(xtcResultId));
            xtcMeta.put("reportId", StringUtils.defaultString(xtcReportId));
        }

        final String loadTestName = StringUtils.defaultString(xtcLoadTestName);

        // testReportConfig: percentiles, runtimeIntervals, requestTableColorization
        final Map<String, Object> testReportConfig = parseTestReportConfig(testReportCfgEl);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> colorizationGroups = (List<Map<String, Object>>) testReportConfig.get("requestTableColorization");
        final boolean hasColorizationConfig = colorizationGroups != null && !colorizationGroups.isEmpty();

        // Charts, AI data & PDF flags
        final boolean chartsGenerated = hasGeneratedCharts(reportDir);
        final boolean aiDataGenerated = new File(reportDir, "ai-data.md").isFile();
        final File pdfReportFile = new File(reportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME);
        final boolean pdfReportGenerated = pdfReportExpected
                                           || (pdfReportFile.isFile() && pdfReportFile.length() > 0L);
        final String resultsPathPrefix = childText(errorsRootEl, "resultsPathPrefix", "").trim();
        final boolean linkToResultBrowser = StringUtils.isNotBlank(resultsPathPrefix);

        final File chartsDir = new File(reportDir, "charts");
        final ChartSeriesIndex chartSeriesIndex = prepareChartSeriesShards(chartsDir);
        final File agentsChartsDir = new File(chartsDir, "agents");
        final boolean agentChartsGenerated = chartsGenerated && hasGeneratedChartsInDir(agentsChartsDir);

        // 2. Timer sections: Transactions, Actions, Requests, Custom Timers, Page Load Timings
        final Map<String, Object> txBundle = buildTimerSectionBundle(
            firstChildElement(root, "transactions"), "transaction",
            firstChildElement(summaryEl, "transactions"),
            chartsGenerated ? new File(chartsDir, "transactions") : null,
            chartSeriesIndex,
            false, false, false, startTimeMs, endTimeMs);

        final Map<String, Object> actBundle = buildTimerSectionBundle(
            firstChildElement(root, "actions"), "action",
            firstChildElement(summaryEl, "actions"),
            chartsGenerated ? new File(chartsDir, "actions") : null,
            chartSeriesIndex,
            true, false, false, startTimeMs, endTimeMs);

        final Map<String, Object> reqBundle = buildTimerSectionBundle(
            firstChildElement(root, "requests"), "request",
            firstChildElement(summaryEl, "requests"),
            chartsGenerated ? new File(chartsDir, "requests") : null,
            chartSeriesIndex,
            false, true, hasColorizationConfig, startTimeMs, endTimeMs);

        final Map<String, Object> ctBundle = buildTimerSectionBundle(
            firstChildElement(root, "customTimers"), "customTimer",
            firstChildElement(summaryEl, "customTimers"),
            chartsGenerated ? new File(chartsDir, "custom") : null,
            chartSeriesIndex,
            false, false, false, startTimeMs, endTimeMs);

        final Map<String, Object> pltBundle = buildTimerSectionBundle(
            firstChildElement(root, "pageLoadTimings"), "pageLoadTiming",
            firstChildElement(summaryEl, "pageLoadTimings"),
            chartsGenerated ? new File(chartsDir, "pageLoadTimings") : null,
            chartSeriesIndex,
            false, false, false, startTimeMs, endTimeMs);

        // 3. Slowest Requests (cross-referencing baseline mean & p95 from requests)
        final Map<String, Map<String, Object>> reqLookupByName = buildRequestLookupByName(reqBundle);
        final Map<String, Object> slowestReqBundle = buildSlowestRequestsBundle(firstChildElement(root, "slowestRequests"), reqLookupByName);

        // 4. Custom Data Logs & Custom Values
        final List<Map<String, Object>> customLogsList = parseCustomLogs(firstChildElement(root, "customLogs"), reportDir);
        final Map<String, Object> customValuesBundle = buildCustomValuesBundle(
            firstChildElement(root, "customValues"),
            chartsGenerated ? new File(chartsDir, "customvalues") : null,
            chartSeriesIndex,
            customLogsList, startTimeMs, endTimeMs);

        // 5. Agents
        final Map<String, Object> agentsBundle = buildAgentsBundle(
            firstChildElement(root, "agents"),
            firstChildElement(summaryEl, "agents"),
            agentsChartsDir,
            agentChartsGenerated);

        // 6. Web Vitals
        final Map<String, Object> webVitalsBundle = buildWebVitalsBundle(firstChildElement(root, "webVitalsList"));

        // 7. Events
        final Map<String, Object> eventsBundle = buildEventsBundle(firstChildElement(root, "events"));

        // 8. Network (Hosts, IPs, Methods, Response Codes, Content Types)
        final Map<String, Object> networkBundle = buildNetworkBundle(root, bytesSent, bytesReceived, hits, durationSec);

        // 9. Errors
        final Map<String, Object> errorsBundle = buildErrorsBundle(errorsRootEl, summaryEl);

        // 10. External Data (direct <genericReport> children of <testreport>, plus optional <external> wrapper)
        final Map<String, Object> externalBundle = buildExternalBundle(root);

        // 11. Load Profile & Configuration Bundle
        final LoadProfileParsed loadProfileParsed = parseLoadProfile(firstChildElement(configEl, "loadProfile"));
        final Map<String, Object> configBundle = buildConfigBundle(
            propertiesList, loadProfileParsed, configEl,
            productName, productVersion, revisionNumber, buildDate, vendorName);

        // 12. Counts map for window.XLT_META
        final int txItemCount = countNonAggregate(txBundle);
        final int actItemCount = countNonAggregate(actBundle);
        final int reqItemCount = countNonAggregate(reqBundle);
        final int slowestCount = listSize(slowestReqBundle.get("items"));
        final int ctItemCount = countNonAggregate(ctBundle);
        final int cvItemCount = listSize(customValuesBundle.get("items"));
        final int customLogsCount = customLogsList.size();
        final int pltItemCount = countNonAggregate(pltBundle);
        final int wvItemCount = listSize(webVitalsBundle.get("items"));
        final int agentItemCount = countNonAggregate(agentsBundle);
        final int hostsCount = listSize(networkBundle.get("hosts"));
        final int ipsCount = listSize(networkBundle.get("ips"));
        final int externalSectionsCount = countExternalArtifacts(externalBundle);

        @SuppressWarnings("unchecked")
        final Map<String, Object> errSummary = (Map<String, Object>) errorsBundle.get("summary");
        final long txErrCount = ((Number) errSummary.getOrDefault("transactionErrors", Long.valueOf(0L))).longValue();
        final long actErrCount = ((Number) errSummary.getOrDefault("actionErrors", Long.valueOf(0L))).longValue();
        final long reqErrCount = ((Number) errSummary.getOrDefault("requestErrors", Long.valueOf(0L))).longValue();
        final long totalErrorsBadge = txErrCount > 0L ? txErrCount : (actErrCount > 0L ? actErrCount : reqErrCount);

        final long totalEventsCount = resolveTotalEventsCount(summaryEl, eventsBundle);

        final Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("transactions", Integer.valueOf(txItemCount));
        counts.put("actions", Integer.valueOf(actItemCount));
        counts.put("requests", Integer.valueOf(reqItemCount));
        counts.put("slowestRequests", Integer.valueOf(slowestCount));
        counts.put("customTimers", Integer.valueOf(ctItemCount));
        counts.put("customValues", Integer.valueOf(cvItemCount));
        counts.put("customLogs", Integer.valueOf(customLogsCount));
        counts.put("pageLoadTimings", Integer.valueOf(pltItemCount));
        counts.put("webVitals", Integer.valueOf(wvItemCount));
        counts.put("agents", Integer.valueOf(agentItemCount));
        counts.put("errors", Long.valueOf(totalErrorsBadge));
        counts.put("requestErrors", Long.valueOf(reqErrCount));
        counts.put("actionErrors", Long.valueOf(actErrCount));
        counts.put("transactionErrors", Long.valueOf(txErrCount));
        counts.put("events", Long.valueOf(totalEventsCount));
        counts.put("properties", Integer.valueOf(propertiesList.size()));
        counts.put("hosts", Integer.valueOf(hostsCount));
        counts.put("ips", Integer.valueOf(ipsCount));
        counts.put("externalCharts", Integer.valueOf(externalSectionsCount));

        // 13. Overview Bundle
        final Map<String, Object> overviewBundle = buildOverviewBundle(
            startTimeStr, endTimeStr, durationSec, bytesSent, bytesReceived, hits, maxConcurrentUsers,
            comments, rating, scorecardSummary, summaryEl, agentItemCount, txBundle, errorsBundle, networkBundle, loadProfileParsed);

        // 14. Shared Metadata Bundle (window.XLT_META)
        final Map<String, Object> metaBundle = new LinkedHashMap<>();
        metaBundle.put("productName", productName);
        metaBundle.put("productVersion", productVersion);
        metaBundle.put("productUrl", productUrl);
        metaBundle.put("xltVersion", productVersion);
        metaBundle.put("projectName", projectName);
        metaBundle.put("loadTestName", loadTestName);
        if (xtcMeta != null)
        {
            metaBundle.put("xtc", xtcMeta);
        }
        metaBundle.put("comments", comments);
        metaBundle.put("startTime", startTimeStr);
        metaBundle.put("endTime", endTimeStr);
        metaBundle.put("startTimeMs", Long.valueOf(startTimeMs));
        metaBundle.put("endTimeMs", Long.valueOf(endTimeMs));
        metaBundle.put("durationMs", Long.valueOf(durationMs));
        metaBundle.put("durationDisplay", durationDisplay);
        metaBundle.put("chartsGenerated", Boolean.valueOf(chartsGenerated));
        metaBundle.put("agentChartsGenerated", Boolean.valueOf(agentChartsGenerated));
        metaBundle.put("aiDataGenerated", Boolean.valueOf(aiDataGenerated));
        metaBundle.put("pdfReportGenerated", Boolean.valueOf(pdfReportGenerated));
        metaBundle.put("linkToResultBrowser", Boolean.valueOf(linkToResultBrowser));
        metaBundle.put("counts", counts);
        metaBundle.put("scorecard", scorecardSummary);
        metaBundle.put("testReportConfig", testReportConfig);
        metaBundle.put("reportGeneratorConfig", configBundle.get("reportGeneratorConfig"));

        // 15. Write all JS bundles deterministically
        writeJsGlobal(new File(jsDir, "report-meta.js"), "XLT_META", metaBundle);
        writeJsGlobal(new File(jsDir, "overview-data.js"), "XLT_OVERVIEW", overviewBundle);
        writeJsGlobal(new File(jsDir, "transactions-data.js"), "XLT_TRANSACTIONS", txBundle);
        writeJsGlobal(new File(jsDir, "actions-data.js"), "XLT_ACTIONS", actBundle);
        writeJsGlobal(new File(jsDir, "requests-data.js"), "XLT_REQUESTS", reqBundle);
        writeJsGlobal(new File(jsDir, "slowest-requests-data.js"), "XLT_SLOWEST_REQUESTS", slowestReqBundle);
        writeJsGlobal(new File(jsDir, "network-data.js"), "XLT_NETWORK", networkBundle);
        writeJsGlobal(new File(jsDir, "errors-data.js"), "XLT_ERRORS", errorsBundle);
        writeJsGlobal(new File(jsDir, "agents-data.js"), "XLT_AGENTS", agentsBundle);
        writeJsGlobal(new File(jsDir, "events-data.js"), "XLT_EVENTS", eventsBundle);
        writeJsGlobal(new File(jsDir, "config-data.js"), "XLT_CONFIG", configBundle);
        writeJsGlobal(new File(jsDir, "custom-timers-data.js"), "XLT_CUSTOM_TIMERS", ctBundle);
        writeJsGlobal(new File(jsDir, "custom-values-data.js"), "XLT_CUSTOM_VALUES", customValuesBundle);
        writeJsGlobal(new File(jsDir, "page-load-timings-data.js"), "XLT_PAGE_LOAD_TIMINGS", pltBundle);
        writeJsGlobal(new File(jsDir, "web-vitals-data.js"), "XLT_WEB_VITALS", webVitalsBundle);
        writeJsGlobal(new File(jsDir, "external-data.js"), "XLT_EXTERNAL", externalBundle);

        final File scorecardDataJs = new File(jsDir, "scorecard-data.js");
        if (hasScorecard && fullScorecard != null)
        {
            writeJsGlobal(scorecardDataJs, "XLT_SCORECARD", fullScorecard);
        }
        else
        {
            FileUtils.deleteQuietly(scorecardDataJs);
        }
    }

    /**
     * Updates the modern scorecard bundle ({@code js/scorecard-data.js}), ensures {@code scorecard.html} is present in
     * {@code reportDir}, and refreshes {@code scorecard} in {@code js/report-meta.js} and {@code js/overview-data.js}.
     * If {@code js/report-meta.js} does not exist yet (for instance when {@code update_scorecard} is run on a classic
     * report directory configured for modern UI), copies templates and generates all modern bundles.
     *
     * @param scorecardXmlFile
     *            the evaluated {@code scorecard.xml} file
     * @param reportDir
     *            the report directory
     * @param templateDir
     *            optional {@code config/testreport-modern} template directory
     * @throws Exception
     *             if parsing or writing fails
     */
    public void updateScorecardBundles(final File scorecardXmlFile, final File reportDir, final File templateDir) throws Exception
    {
        updateScorecardBundles(scorecardXmlFile, reportDir, templateDir, false);
    }

    /**
     * Updates {@code js/scorecard-data.js}, {@code js/report-meta.js}, {@code js/overview-data.js}, and
     * {@code scorecard.html} for an existing modern report directory. If modern JS bundles do not exist yet (e.g., old
     * report directory configured for modern UI), copies templates and generates all modern bundles.
     *
     * @param scorecardXmlFile
     *            the evaluated {@code scorecard.xml} file
     * @param reportDir
     *            the report directory
     * @param templateDir
     *            optional {@code config/testreport-modern} template directory
     * @param pdfReportExpected
     *            whether a PDF report is enabled/expected when regenerating full bundles
     * @throws Exception
     *             if parsing or writing fails
     */
    public void updateScorecardBundles(final File scorecardXmlFile, final File reportDir, final File templateDir,
                                       final boolean pdfReportExpected) throws Exception
    {
        if (scorecardXmlFile == null || !scorecardXmlFile.isFile())
        {
            throw new FileNotFoundException("Scorecard XML file does not exist: " + scorecardXmlFile);
        }

        final File jsDir = new File(reportDir, "js");
        final File metaJsFile = new File(jsDir, "report-meta.js");
        final File overviewJsFile = new File(jsDir, "overview-data.js");

        if (!metaJsFile.isFile())
        {
            if (templateDir != null && templateDir.isDirectory())
            {
                copyTemplateResources(templateDir, reportDir, true);
            }
            generateReportBundles(new File(reportDir, XltConstants.LOAD_REPORT_XML_FILENAME), reportDir, scorecardXmlFile,
                                  pdfReportExpected);
            return;
        }

        if (templateDir != null && templateDir.isDirectory())
        {
            final File srcScorecardHtml = new File(templateDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME);
            final File dstScorecardHtml = new File(reportDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME);
            if (srcScorecardHtml.isFile())
            {
                FileUtils.copyFile(srcScorecardHtml, dstScorecardHtml, false);
            }
        }

        final ScorecardParsed parsed = parseScorecardXmlSafe(scorecardXmlFile);
        FileUtils.forceMkdir(jsDir);
        writeJsGlobal(new File(jsDir, "scorecard-data.js"), "XLT_SCORECARD", parsed.fullBundle);

        patchScorecardFieldInJsBundle(metaJsFile, "XLT_META", parsed.summary);
        if (overviewJsFile.isFile())
        {
            patchScorecardFieldInJsBundle(overviewJsFile, "XLT_OVERVIEW", parsed.summary);
        }
    }

    /**
     * Downsamples a chart time-series JSON file ({@code [[timestampMs, mean, min, max, countPerSec], ...]}) into at
     * most {@link #SPARKLINE_BUCKETS} bucket averages across the test duration. Returns an empty list if the file is
     * {@code null}, missing, empty, or malformed.
     *
     * @param jsonFile
     *            the {@code charts/<section>/<chartBase>.json} file
     * @return downsampled bucket averages (empty list if unavailable)
     */
    public List<Double> downsampleChartJson(final File jsonFile)
    {
        return downsampleChartJson(jsonFile, SPARKLINE_BUCKETS, 0L, 0L);
    }

    /**
     * Downsamples a chart time-series JSON file into up to {@code maxBuckets} equal-width time-slice averages.
     *
     * @param jsonFile
     *            the chart JSON file
     * @param maxBuckets
     *            maximum number of buckets (typically 20)
     * @param reportStartMs
     *            optional overall report start timestamp in ms (0 to auto-detect from series)
     * @param reportEndMs
     *            optional overall report end timestamp in ms (0 to auto-detect from series)
     * @return list of rounded bucket averages, or {@code Collections.emptyList()} when absent
     */
    public List<Double> downsampleChartJson(final File jsonFile, final int maxBuckets, final long reportStartMs, final long reportEndMs)
    {
        if (jsonFile == null || !jsonFile.isFile() || maxBuckets <= 0)
        {
            return Collections.emptyList();
        }

        long[] timestamps = new long[256];
        double[] means = new double[256];
        int count = 0;

        try (JsonParser parser = jsonFactory.createParser(jsonFile))
        {
            if (parser.nextToken() != JsonToken.START_ARRAY)
            {
                return Collections.emptyList();
            }
            while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
            {
                if (parser.currentToken() == JsonToken.START_ARRAY)
                {
                    final JsonToken tokTs = parser.nextToken();
                    if (tokTs == null || tokTs == JsonToken.END_ARRAY)
                    {
                        continue;
                    }
                    final boolean tsValid = tokTs.isNumeric();
                    final long tsVal = tsValid ? parser.getLongValue() : 0L;
                    if (!tsValid)
                    {
                        parser.skipChildren();
                    }

                    final JsonToken tokMean = parser.nextToken();
                    if (tokMean == null || tokMean == JsonToken.END_ARRAY)
                    {
                        continue;
                    }
                    final boolean meanValid = tokMean.isNumeric();
                    final double meanVal = meanValid ? parser.getDoubleValue() : Double.NaN;
                    if (!meanValid)
                    {
                        parser.skipChildren();
                    }

                    // Consume remaining elements of the inner tuple until END_ARRAY
                    while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
                    {
                        if (parser.currentToken().isStructStart())
                        {
                            parser.skipChildren();
                        }
                    }

                    if (tsValid && meanValid && Double.isFinite(meanVal))
                    {
                        if (count == timestamps.length)
                        {
                            timestamps = Arrays.copyOf(timestamps, timestamps.length * 2);
                            means = Arrays.copyOf(means, means.length * 2);
                        }
                        timestamps[count] = tsVal;
                        means[count] = meanVal;
                        count++;
                    }
                }
                else if (parser.currentToken().isStructStart())
                {
                    parser.skipChildren();
                }
            }
        }
        catch (final Exception ex)
        {
            LOG.debug("Ignoring unreadable chart JSON file '{}': {}", jsonFile, ex.getMessage());
            return Collections.emptyList();
        }

        return computeSparkline(timestamps, means, count, maxBuckets);
    }

    static List<Double> computeSparkline(final long[] timestamps, final double[] means, final int count, final int maxBuckets)
    {
        if (count <= 0 || maxBuckets <= 0)
        {
            return Collections.emptyList();
        }
        if (count == 1)
        {
            return List.of(Double.valueOf(round1(means[0])));
        }

        long minTs = Long.MAX_VALUE;
        long maxTs = Long.MIN_VALUE;
        for (int i = 0; i < count; i++)
        {
            if (timestamps[i] < minTs)
            {
                minTs = timestamps[i];
            }
            if (timestamps[i] > maxTs)
            {
                maxTs = timestamps[i];
            }
        }

        // Compute the 5% moving average matching JFreeChartUtils.createMovingAverageTimeSeriesPercentage
        // so the sparkline reflects the smooth average curve without collapsing warm-ups or inflating end spikes
        final int samples = Math.max(1, (count * 5) / 100);
        final double[] maValues = new double[count];
        double maSum = 0.0;
        for (int i = 0; i < count; i++)
        {
            maSum += means[i];
            if (i < samples)
            {
                maValues[i] = maSum / (i + 1);
            }
            else
            {
                maSum -= means[i - samples];
                maValues[i] = maSum / samples;
            }
        }

        final int buckets = Math.min(maxBuckets, count);
        final double[] bucketSums = new double[buckets];
        final int[] bucketCounts = new int[buckets];

        // Anchor to [minTs, maxTs] so delayed-start items do not get flat-line padding before their first sample
        final long span = maxTs - minTs;
        for (int i = 0; i < count; i++)
        {
            final int b;
            if (span <= 0L)
            {
                b = Math.min(buckets - 1, (int) (((long) i * buckets) / count));
            }
            else
            {
                final long offset = Math.max(0L, timestamps[i] - minTs);
                b = (int) Math.min(buckets - 1L, (offset * buckets) / (span + 1L));
            }
            bucketSums[b] += maValues[i];
            bucketCounts[b]++;
        }

        final double[] bucketAvgs = new double[buckets];
        for (int b = 0; b < buckets; b++)
        {
            if (bucketCounts[b] > 0)
            {
                bucketAvgs[b] = bucketSums[b] / bucketCounts[b];
            }
        }

        // Linearly interpolate any empty interior buckets across quiet intervals (fall back to nearest edge)
        for (int b = 0; b < buckets; b++)
        {
            if (bucketCounts[b] == 0)
            {
                int leftIdx = b - 1;
                while (leftIdx >= 0 && bucketCounts[leftIdx] == 0)
                {
                    leftIdx--;
                }
                int rightIdx = b + 1;
                while (rightIdx < buckets && bucketCounts[rightIdx] == 0)
                {
                    rightIdx++;
                }
                if (leftIdx >= 0 && rightIdx < buckets)
                {
                    final double t = (double) (b - leftIdx) / (rightIdx - leftIdx);
                    bucketAvgs[b] = bucketAvgs[leftIdx] + t * (bucketAvgs[rightIdx] - bucketAvgs[leftIdx]);
                }
                else if (leftIdx >= 0)
                {
                    bucketAvgs[b] = bucketAvgs[leftIdx];
                }
                else if (rightIdx < buckets)
                {
                    bucketAvgs[b] = bucketAvgs[rightIdx];
                }
            }
        }

        final List<Double> result = new ArrayList<>(buckets);
        for (int b = 0; b < buckets; b++)
        {
            result.add(Double.valueOf(round1(bucketAvgs[b])));
        }
        return result;
    }

    // =========================================================================
    // Section Builders
    // =========================================================================

    private Map<String, Object> parseTestReportConfig(final Element cfgEl)
    {
        final Map<String, Object> out = new LinkedHashMap<>();

        // 1. runtimePercentiles
        final List<String> percentiles = readStringList(firstChildElement(cfgEl, "runtimePercentiles"), "string");
        out.put("runtimePercentiles", percentiles);

        // 2. runtimeIntervals
        final List<Map<String, Object>> intervals = new ArrayList<>();
        final Element intervalsEl = firstChildElement(cfgEl, "runtimeIntervals");
        if (intervalsEl != null)
        {
            for (final Element ivEl : childElements(intervalsEl, "interval"))
            {
                final String fromAttr = ivEl.getAttribute("from").trim();
                final String toAttr = ivEl.getAttribute("to").trim();
                final Map<String, Object> ivMap = new LinkedHashMap<>(2);
                ivMap.put("from", Long.valueOf(parseLongSafe(fromAttr, 0L)));
                ivMap.put("to", toAttr.isEmpty() ? null : Long.valueOf(parseLongSafe(toAttr, 0L)));
                intervals.add(ivMap);
            }
        }
        out.put("runtimeIntervals", intervals);

        // 3. requestTableColorization
        final List<Map<String, Object>> colorizationList = new ArrayList<>();
        final Element rtcEl = firstChildElement(cfgEl, "requestTableColorization");
        if (rtcEl != null)
        {
            for (final Element colEl : childElements(rtcEl, "colorization"))
            {
                final String groupName = colEl.getAttribute("groupName").trim();
                if (groupName.isEmpty())
                {
                    continue;
                }
                final List<Map<String, Object>> rules = new ArrayList<>();
                final Element rulesEl = firstChildElement(colEl, "rules");
                if (rulesEl != null)
                {
                    // Skip <null/> entries intentionally serialized by XStream for omitted rules
                    for (final Element ruleEl : childElements(rulesEl, "rule"))
                    {
                        final String type = ruleEl.getAttribute("type").trim();
                        if (type.isEmpty())
                        {
                            continue;
                        }
                        final Map<String, Object> rMap = new LinkedHashMap<>(5);
                        rMap.put("id", ruleEl.getAttribute("id"));
                        rMap.put("type", type);
                        rMap.put("from", Double.valueOf(parseDoubleSafe(ruleEl.getAttribute("from"), 0.0)));
                        rMap.put("target", Double.valueOf(parseDoubleSafe(ruleEl.getAttribute("target"), 0.0)));
                        rMap.put("to", Double.valueOf(parseDoubleSafe(ruleEl.getAttribute("to"), 0.0)));
                        rules.add(rMap);
                    }
                }
                final Map<String, Object> groupEntry = new LinkedHashMap<>(2);
                groupEntry.put("groupName", groupName);
                groupEntry.put("rules", rules);
                colorizationList.add(groupEntry);
            }
        }
        out.put("requestTableColorization", colorizationList);

        // 4. stackTraceHighlight
        final Element stIncludeEl = firstChildElement(cfgEl, "stackTraceHighlightInclude");
        final Element stExcludeEl = firstChildElement(cfgEl, "stackTraceHighlightExclude");
        if (stIncludeEl != null || stExcludeEl != null)
        {
            final Map<String, Object> stHighlight = new LinkedHashMap<>(2);
            if (stIncludeEl != null)
            {
                stHighlight.put("include", readStringList(stIncludeEl, "string"));
            }
            if (stExcludeEl != null)
            {
                stHighlight.put("exclude", readStringList(stExcludeEl, "string"));
            }
            out.put("stackTraceHighlight", stHighlight);
        }

        return out;
    }

    private Map<String, Object> buildTimerSectionBundle(
        final Element sectionEl, final String itemTagName, final Element summaryTimerEl, final File sectionChartsDir,
        final ChartSeriesIndex chartSeriesIndex,
        final boolean includeApdex, final boolean isRequests, final boolean hasColorizationConfig,
        final long startTimeMs, final long endTimeMs)
    {
        final List<Element> itemEls = sectionEl != null ? childElements(sectionEl, itemTagName) : Collections.emptyList();
        final Map<String, Object> bundle = new LinkedHashMap<>();

        if (itemEls.isEmpty())
        {
            bundle.put("totals", summaryTimerEl != null
                ? parseTimerElement(summaryTimerEl, true, null, chartSeriesIndex, includeApdex, isRequests, false, startTimeMs, endTimeMs)
                : Collections.emptyMap());
            bundle.put("items", Collections.emptyList());
            return bundle;
        }

        final List<Map<String, Object>> items = new ArrayList<>(itemEls.size() + 1);
        Map<String, Object> totals = null;
        if (summaryTimerEl != null)
        {
            totals = parseTimerElement(
                summaryTimerEl, true, sectionChartsDir, chartSeriesIndex, includeApdex, isRequests, false, startTimeMs, endTimeMs);
            items.add(totals);
        }

        for (final Element itemEl : itemEls)
        {
            items.add(parseTimerElement(
                itemEl, false, sectionChartsDir, chartSeriesIndex, includeApdex, isRequests, hasColorizationConfig, startTimeMs, endTimeMs));
        }

        bundle.put("totals", totals != null ? totals : items.get(0));
        bundle.put("items", items);
        return bundle;
    }

    private Map<String, Object> parseTimerElement(
        final Element el, final boolean isAggregate, final File sectionChartsDir,
        final ChartSeriesIndex chartSeriesIndex,
        final boolean includeApdex, final boolean isRequests, final boolean hasColorizationConfig,
        final long startTimeMs, final long endTimeMs)
    {
        final Map<String, Object> item = new LinkedHashMap<>();
        final String name = childText(el, "name", "");
        final String chartBase = com.xceptance.common.io.FileUtils.convertIllegalCharsInFileName(name);

        item.put("key", name);
        item.put("name", name);
        item.put("isAggregate", Boolean.valueOf(isAggregate));
        item.put("chartBase", chartBase);

        final List<String> labels = splitLabels(childText(el, "labels", null));
        item.put("labels", labels);

        item.put("count", Long.valueOf(childLong(el, "count", 0L)));
        item.put("rate", Double.valueOf(childDouble(el, "countPerSecond", 0.0)));
        item.put("cpm", Double.valueOf(childDouble(el, "countPerMinute", 0.0)));
        item.put("cph", Double.valueOf(childDouble(el, "countPerHour", 0.0)));
        item.put("cpd", Double.valueOf(childDouble(el, "countPerDay", 0.0)));
        item.put("errors", Long.valueOf(childLong(el, "errors", 0L)));
        item.put("errPct", Double.valueOf(childDouble(el, "errorPercentage", 0.0)));
        item.put("events", Long.valueOf(childLong(el, "events", 0L)));
        item.put("mean", Double.valueOf(childDouble(el, "mean", 0.0)));
        item.put("min", Long.valueOf(childLong(el, "min", 0L)));
        item.put("max", Long.valueOf(childLong(el, "max", 0L)));
        item.put("dev", Double.valueOf(childDouble(el, "deviation", 0.0)));
        item.put("median", Double.valueOf(childDouble(el, "median", 0.0)));

        final Map<String, Double> percentiles = parsePercentilesMap(firstChildElement(el, "percentiles"));
        item.put("percentiles", percentiles);

        // Runtime segmentation (present on requests and any timer that carries countPerInterval)
        final Element cpiEl = firstChildElement(el, "countPerInterval");
        final Element ppiEl = firstChildElement(el, "percentagePerInterval");
        if (cpiEl != null)
        {
            final List<Long> countsPerInterval = new ArrayList<>();
            for (final Element intEl : childElements(cpiEl))
            {
                countsPerInterval.add(Long.valueOf(parseLongSafe(intEl.getTextContent(), 0L)));
            }
            final List<Double> pctsPerInterval = new ArrayList<>();
            if (ppiEl != null)
            {
                for (final Element bdEl : childElements(ppiEl))
                {
                    pctsPerInterval.add(Double.valueOf(parseDoubleSafe(bdEl.getTextContent(), 0.0)));
                }
            }
            final List<Map<String, Object>> segmentation = new ArrayList<>(countsPerInterval.size());
            for (int i = 0; i < countsPerInterval.size(); i++)
            {
                final Map<String, Object> seg = new LinkedHashMap<>(2);
                seg.put("count", countsPerInterval.get(i));
                seg.put("pct", i < pctsPerInterval.size() ? pctsPerInterval.get(i) : Double.valueOf(0.0));
                segmentation.add(seg);
            }
            item.put("countPerInterval", countsPerInterval);
            item.put("percentagePerInterval", pctsPerInterval);
            item.put("segmentation", segmentation);
        }

        if (includeApdex)
        {
            final Element apdexEl = firstChildElement(el, "apdex");
            if (apdexEl != null)
            {
                final String valStr = childText(apdexEl, "value", "").trim();
                final String longValStr = childText(apdexEl, "longValue", "").trim();
                if (!valStr.isEmpty())
                {
                    final Map<String, Object> apdexMap = new LinkedHashMap<>(2);
                    apdexMap.put("value", Double.valueOf(parseDoubleSafe(valStr, 0.0)));
                    apdexMap.put("longValue", longValStr);
                    item.put("apdex", apdexMap);
                }
            }
        }

        if (isRequests)
        {
            if (!isAggregate)
            {
                final Element cgEl = firstChildElement(el, "colorizationGroupName");
                if (cgEl != null)
                {
                    final String cgName = cgEl.getTextContent().trim();
                    item.put("colorizationGroupName", cgName.isEmpty() ? null : cgName);
                    item.put("colorizationGroup", cgName.isEmpty() ? null : cgName);
                }
                else if (hasColorizationConfig)
                {
                    // Request matched multiple colorization groups in RequestsReportProvider -> intentionally uncolorized
                    item.put("colorizationGroupName", null);
                    item.put("colorizationGroup", null);
                }
            }

            // Bytes sent / received
            final Element bsEl = firstChildElement(el, "bytesSent");
            if (bsEl != null)
            {
                item.put("sentMean", Double.valueOf(childDouble(bsEl, "mean", 0.0)));
                item.put("sentMin", Long.valueOf(childLong(bsEl, "min", 0L)));
                item.put("sentMax", Long.valueOf(childLong(bsEl, "max", 0L)));
                item.put("sentRate", Double.valueOf(childDouble(bsEl, "countPerSecond", 0.0)));
                item.put("sentCpm", Double.valueOf(childDouble(bsEl, "countPerMinute", 0.0)));
                item.put("sentCph", Double.valueOf(childDouble(bsEl, "countPerHour", 0.0)));
                item.put("sentCpd", Double.valueOf(childDouble(bsEl, "countPerDay", 0.0)));
                item.put("sentTotal", Long.valueOf(childLong(bsEl, "totalCount", 0L)));
            }
            final Element brEl = firstChildElement(el, "bytesReceived");
            if (brEl != null)
            {
                item.put("recvMean", Double.valueOf(childDouble(brEl, "mean", 0.0)));
                item.put("recvMin", Long.valueOf(childLong(brEl, "min", 0L)));
                item.put("recvMax", Long.valueOf(childLong(brEl, "max", 0L)));
                item.put("recvRate", Double.valueOf(childDouble(brEl, "countPerSecond", 0.0)));
                item.put("recvCpm", Double.valueOf(childDouble(brEl, "countPerMinute", 0.0)));
                item.put("recvCph", Double.valueOf(childDouble(brEl, "countPerHour", 0.0)));
                item.put("recvCpd", Double.valueOf(childDouble(brEl, "countPerDay", 0.0)));
                item.put("recvTotal", Long.valueOf(childLong(brEl, "totalCount", 0L)));
            }

            // Network socket timing breakdown
            putSubStat(item, firstChildElement(el, "dnsTime"), "dns", "dnsMin", "dnsMax");
            putSubStat(item, firstChildElement(el, "connectTime"), "conn", "connMin", "connMax");
            putSubStat(item, firstChildElement(el, "sendTime"), "send", "sendMin", "sendMax");
            putSubStat(item, firstChildElement(el, "serverBusyTime"), "busy", "busyMin", "busyMax");
            putSubStat(item, firstChildElement(el, "receiveTime"), "recv", "recvTimeMin", "recvTimeMax");
            putSubStat(item, firstChildElement(el, "timeToFirstBytes"), "ttfb", "ttfbMin", "ttfbMax");
            putSubStat(item, firstChildElement(el, "timeToLastBytes"), "ttlb", "ttlbMin", "ttlbMax");

            // Distinct & exemplary URLs
            final Element urlsEl = firstChildElement(el, "urls");
            if (urlsEl != null)
            {
                item.put("distinctUrls", Long.valueOf(childLong(urlsEl, "total", 0L)));
                item.put("sampleUrls", readStringList(firstChildElement(urlsEl, "list"), "string"));
            }
            else
            {
                item.put("distinctUrls", null);
                item.put("sampleUrls", Collections.emptyList());
            }
        }

        // Sparkline downsampling & dynamic chart shard mapping
        final String seriesKey = sectionChartsDir != null ? chartSeriesKey(sectionChartsDir.getName(), chartBase) : null;
        final List<Double> spark;
        if (seriesKey != null && chartSeriesIndex != null && chartSeriesIndex.sparkByKey.containsKey(seriesKey))
        {
            spark = chartSeriesIndex.sparkByKey.get(seriesKey);
        }
        else
        {
            final File chartJson = sectionChartsDir != null ? new File(sectionChartsDir, chartBase + ".json") : null;
            spark = downsampleChartJson(chartJson, SPARKLINE_BUCKETS, startTimeMs, endTimeMs);
        }
        item.put("spark", spark != null ? spark : Collections.emptyList());

        if (seriesKey != null && chartSeriesIndex != null)
        {
            final String shardPath = chartSeriesIndex.shardByKey.get(seriesKey);
            if (shardPath != null)
            {
                item.put("seriesShard", shardPath);
            }
        }

        return item;
    }

    private void putSubStat(
        final Map<String, Object> target, final Element statEl,
        final String meanKey, final String minKey, final String maxKey)
    {
        if (statEl == null)
        {
            return;
        }
        target.put(meanKey, Double.valueOf(childDouble(statEl, "mean", 0.0)));
        if (minKey != null)
        {
            target.put(minKey, Long.valueOf(childLong(statEl, "min", 0L)));
        }
        if (maxKey != null)
        {
            target.put(maxKey, Long.valueOf(childLong(statEl, "max", 0L)));
        }
    }

    private Map<String, Map<String, Object>> buildRequestLookupByName(final Map<String, Object> reqBundle)
    {
        final Map<String, Map<String, Object>> map = new HashMap<>();
        final Object rawItems = reqBundle.get("items");
        if (rawItems instanceof List<?> list)
        {
            for (final Object o : list)
            {
                if (o instanceof Map<?, ?> m)
                {
                    @SuppressWarnings("unchecked")
                    final Map<String, Object> item = (Map<String, Object>) m;
                    if (!Boolean.TRUE.equals(item.get("isAggregate")))
                    {
                        final Object name = item.get("name");
                        if (name != null)
                        {
                            map.put(name.toString(), item);
                        }
                    }
                }
            }
        }
        return map;
    }

    private Map<String, Object> buildSlowestRequestsBundle(
        final Element slowestEl, final Map<String, Map<String, Object>> reqLookupByName)
    {
        final List<Map<String, Object>> items = new ArrayList<>();
        if (slowestEl != null)
        {
            int rank = 1;
            for (final Element reqEl : childElements(slowestEl, "request"))
            {
                final Map<String, Object> row = new LinkedHashMap<>();
                final String name = childText(reqEl, "name", "");
                row.put("rank", Integer.valueOf(rank++));
                row.put("name", name);
                row.put("runtime", Long.valueOf(childLong(reqEl, "runtime", 0L)));

                final Map<String, Object> baseReq = reqLookupByName.get(name);
                if (baseReq != null)
                {
                    row.put("baseMean", baseReq.get("mean"));
                    @SuppressWarnings("unchecked")
                    final Map<String, Double> pcts = (Map<String, Double>) baseReq.get("percentiles");
                    if (pcts != null && !pcts.isEmpty())
                    {
                        row.put("basePercentiles", pcts);
                        if (pcts.get("p95") != null)
                        {
                            row.put("baseP95", pcts.get("p95"));
                        }
                    }
                }

                row.put("time", childText(reqEl, "time", ""));
                row.put("requestId", childText(reqEl, "requestId", ""));
                row.put("method", childText(reqEl, "httpMethod", ""));
                row.put("url", childText(reqEl, "url", ""));
                row.put("status", Integer.valueOf((int) childLong(reqEl, "responseCode", 0L)));
                row.put("contentType", childText(reqEl, "contentType", ""));
                row.put("bytesSent", Long.valueOf(childLong(reqEl, "bytesSent", 0L)));
                row.put("bytesReceived", Long.valueOf(childLong(reqEl, "bytesReceived", 0L)));
                row.put("dns", Long.valueOf(childLong(reqEl, "dnsTime", 0L)));
                row.put("conn", Long.valueOf(childLong(reqEl, "connectTime", 0L)));
                row.put("send", Long.valueOf(childLong(reqEl, "sendTime", 0L)));
                row.put("busy", Long.valueOf(childLong(reqEl, "serverBusyTime", 0L)));
                row.put("recv", Long.valueOf(childLong(reqEl, "receiveTime", 0L)));
                row.put("ttfb", Long.valueOf(childLong(reqEl, "timeToFirstBytes", 0L)));
                row.put("ttlb", Long.valueOf(childLong(reqEl, "timeToLastBytes", 0L)));
                row.put("usedIp", childText(reqEl, "usedIpAddress", ""));
                row.put("ips", readStringList(firstChildElement(reqEl, "ipAddresses"), "string"));
                items.add(row);
            }
        }
        final Map<String, Object> out = new LinkedHashMap<>(1);
        out.put("items", items);
        return out;
    }

    private List<Map<String, Object>> parseCustomLogs(final Element customLogsEl, final File reportDir)
    {
        final List<Map<String, Object>> logs = new ArrayList<>();
        final Set<String> seenPaths = new LinkedHashSet<>();

        if (customLogsEl != null)
        {
            for (final Element lgEl : childElements(customLogsEl, "customLog"))
            {
                final String scope = childText(lgEl, "scope", "");
                final String path = childText(lgEl, "path", "").trim().replace('\\', '/');
                final long size = childLong(lgEl, "size", 0L);
                final String fileName = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
                final Map<String, Object> entry = new LinkedHashMap<>(4);
                entry.put("name", fileName.isEmpty() ? scope : fileName);
                entry.put("scope", scope);
                entry.put("path", path);
                entry.put("size", Long.valueOf(size));
                entry.put("sizeBytes", Long.valueOf(size));
                logs.add(entry);
                if (!path.isEmpty())
                {
                    seenPaths.add(path);
                }
            }
        }

        final File logsDir = new File(reportDir, "custom_data_logs");
        if (logsDir.isDirectory())
        {
            final File[] files = logsDir.listFiles(File::isFile);
            if (files != null)
            {
                Arrays.sort(files, Comparator.comparing(File::getName));
                for (final File f : files)
                {
                    final String relPath = "custom_data_logs/" + f.getName();
                    if (!seenPaths.contains(relPath))
                    {
                        final Map<String, Object> entry = new LinkedHashMap<>(4);
                        entry.put("name", f.getName());
                        entry.put("scope", StringUtils.substringBeforeLast(f.getName(), "."));
                        entry.put("path", relPath);
                        entry.put("size", Long.valueOf(f.length()));
                        entry.put("sizeBytes", Long.valueOf(f.length()));
                        logs.add(entry);
                    }
                }
            }
        }

        return logs;
    }

    private Map<String, Object> buildCustomValuesBundle(
        final Element cvRootEl, final File cvChartsDir, final ChartSeriesIndex chartSeriesIndex,
        final List<Map<String, Object>> customLogs,
        final long startTimeMs, final long endTimeMs)
    {
        final List<Map<String, Object>> items = new ArrayList<>();
        if (cvRootEl != null)
        {
            for (final Element cvEl : childElements(cvRootEl, "customValue"))
            {
                final Map<String, Object> item = new LinkedHashMap<>();
                final String name = childText(cvEl, "name", "");
                final String chartFilename = childText(cvEl, "chartFilename", "").trim();
                final String chartBase = !chartFilename.isEmpty()
                    ? chartFilename
                    : com.xceptance.common.io.FileUtils.convertIllegalCharsInFileName(name);

                item.put("key", name);
                item.put("name", name);
                item.put("description", childText(cvEl, "description", ""));
                item.put("isAggregate", Boolean.FALSE);
                item.put("chartBase", chartBase);
                item.put("labels", splitLabels(childText(cvEl, "labels", null)));
                item.put("count", Long.valueOf(childLong(cvEl, "count", 0L)));
                item.put("rate", Double.valueOf(childDouble(cvEl, "countPerSecond", 0.0)));
                item.put("cpm", Double.valueOf(childDouble(cvEl, "countPerMinute", 0.0)));
                item.put("cph", Double.valueOf(childDouble(cvEl, "countPerHour", 0.0)));
                item.put("cpd", Double.valueOf(childDouble(cvEl, "countPerDay", 0.0)));
                item.put("mean", Double.valueOf(childDouble(cvEl, "mean", 0.0)));
                item.put("min", Double.valueOf(childDouble(cvEl, "min", 0.0)));
                item.put("max", Double.valueOf(childDouble(cvEl, "max", 0.0)));
                final double stdDev = childDouble(cvEl, "standardDeviation", Double.NaN);
                item.put("dev", Double.valueOf(Double.isNaN(stdDev) ? childDouble(cvEl, "deviation", 0.0) : stdDev));
                item.put("percentiles", parsePercentilesMap(firstChildElement(cvEl, "percentiles")));

                final String seriesKey = cvChartsDir != null ? chartSeriesKey(cvChartsDir.getName(), chartBase) : null;
                final List<Double> spark;
                if (seriesKey != null && chartSeriesIndex != null && chartSeriesIndex.sparkByKey.containsKey(seriesKey))
                {
                    spark = chartSeriesIndex.sparkByKey.get(seriesKey);
                }
                else
                {
                    final File chartJson = cvChartsDir != null ? new File(cvChartsDir, chartBase + ".json") : null;
                    spark = downsampleChartJson(chartJson, SPARKLINE_BUCKETS, startTimeMs, endTimeMs);
                }
                item.put("spark", spark != null ? spark : Collections.emptyList());
                if (seriesKey != null && chartSeriesIndex != null)
                {
                    final String shardPath = chartSeriesIndex.shardByKey.get(seriesKey);
                    if (shardPath != null)
                    {
                        item.put("seriesShard", shardPath);
                    }
                }
                items.add(item);
            }
        }
        final Map<String, Object> out = new LinkedHashMap<>(2);
        out.put("items", items);
        out.put("logs", customLogs);
        return out;
    }

    private Map<String, Object> buildAgentsBundle(
        final Element agentsEl, final Element summaryAgentsEl, final File agentsChartsDir, final boolean agentChartsGenerated)
    {
        final List<Element> agentNodes = agentsEl != null ? childElements(agentsEl, "agent") : Collections.emptyList();
        final Map<String, Object> out = new LinkedHashMap<>(3);
        out.put("chartsGenerated", Boolean.valueOf(agentChartsGenerated));

        if (agentNodes.isEmpty())
        {
            out.put("totals", Collections.emptyMap());
            out.put("items", Collections.emptyList());
            return out;
        }

        final List<Map<String, Object>> items = new ArrayList<>(agentNodes.size() + 1);
        final Set<String> usedKeys = new LinkedHashSet<>();
        Map<String, Object> totals = null;
        if (summaryAgentsEl != null)
        {
            totals = parseAgentElement(summaryAgentsEl, true, agentsChartsDir);
            usedKeys.add(String.valueOf(totals.get("key")));
            items.add(totals);
        }
        for (final Element agEl : agentNodes)
        {
            final Map<String, Object> agentItem = parseAgentElement(agEl, false, agentsChartsDir);
            final String baseKey = String.valueOf(agentItem.get("key"));
            String uniqueKey = baseKey;
            int suffix = 2;
            while (!usedKeys.add(uniqueKey))
            {
                uniqueKey = baseKey + "#" + suffix++;
            }
            agentItem.put("key", uniqueKey);
            items.add(agentItem);
        }

        out.put("totals", totals != null ? totals : items.get(0));
        out.put("items", items);
        return out;
    }

    private Map<String, Object> parseAgentElement(final Element agEl, final boolean isAggregate, final File agentsChartsDir)
    {
        final Map<String, Object> item = new LinkedHashMap<>();
        final String name = childText(agEl, "name", isAggregate ? "All Agents" : "");
        final String sanitizedName = com.xceptance.common.io.FileUtils.convertIllegalCharsInFileName(name);
        final String chartBase;
        if (agentsChartsDir != null && !name.isEmpty() && !name.equals(sanitizedName)
            && !new File(agentsChartsDir, name).isDirectory()
            && new File(agentsChartsDir, sanitizedName).isDirectory())
        {
            chartBase = sanitizedName;
        }
        else
        {
            chartBase = name;
        }
        item.put("key", name);
        item.put("name", name);
        item.put("isAggregate", Boolean.valueOf(isAggregate));
        item.put("chartBase", chartBase);
        item.put("totalTx", Long.valueOf(childLong(agEl, "transactions", 0L)));
        item.put("errors", Long.valueOf(childLong(agEl, "transactionErrors", 0L)));
        item.put("errPct", Double.valueOf(childDouble(agEl, "transactionErrorPercentage", 0.0)));

        final Element totalCpuEl = firstChildElement(agEl, "totalCpuUsage");
        item.put("totalCpuMean", Double.valueOf(childDouble(totalCpuEl, "mean", 0.0)));
        item.put("totalCpuMax", Double.valueOf(childDouble(totalCpuEl, "max", 0.0)));

        final Element cpuEl = firstChildElement(agEl, "cpuUsage");
        item.put("agentCpuMean", Double.valueOf(childDouble(cpuEl, "mean", 0.0)));
        item.put("agentCpuMax", Double.valueOf(childDouble(cpuEl, "max", 0.0)));

        item.put("minorGcCount", Long.valueOf(childLong(agEl, "minorGcCount", 0L)));
        item.put("minorGcTime", Long.valueOf(childLong(agEl, "minorGcTime", 0L)));
        item.put("minorGcCpu", Double.valueOf(childDouble(agEl, "minorGcCpuUsage", 0.0)));

        item.put("fullGcCount", Long.valueOf(childLong(agEl, "fullGcCount", 0L)));
        item.put("fullGcTime", Long.valueOf(childLong(agEl, "fullGcTime", 0L)));
        item.put("fullGcCpu", Double.valueOf(childDouble(agEl, "fullGcCpuUsage", 0.0)));
        return item;
    }

    private Map<String, Object> buildWebVitalsBundle(final Element wvListEl)
    {
        final List<Map<String, Object>> items = new ArrayList<>();
        if (wvListEl != null)
        {
            for (final Element wvEl : childElements(wvListEl, "webVitals"))
            {
                final Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("name", childText(wvEl, "name", ""));
                for (final String metric : List.of("lcp", "cls", "inp", "fcp", "fid", "ttfb"))
                {
                    final Element mEl = firstChildElement(wvEl, metric);
                    if (mEl != null)
                    {
                        final String scoreTxt = childText(mEl, "score", "").trim();
                        if (!scoreTxt.isEmpty())
                        {
                            final Map<String, Object> mMap = new LinkedHashMap<>(5);
                            mMap.put("score", Double.valueOf(parseDoubleSafe(scoreTxt, 0.0)));
                            mMap.put("rating", childText(mEl, "rating", ""));
                            mMap.put("goodCount", Long.valueOf(childLong(mEl, "goodCount", 0L)));
                            mMap.put("improveCount", Long.valueOf(childLong(mEl, "improveCount", 0L)));
                            mMap.put("poorCount", Long.valueOf(childLong(mEl, "poorCount", 0L)));
                            entry.put(metric, mMap);
                        }
                    }
                }
                items.add(entry);
            }
        }
        final Map<String, Object> out = new LinkedHashMap<>(1);
        out.put("items", items);
        return out;
    }

    private Map<String, Object> buildEventsBundle(final Element eventsEl)
    {
        final List<Map<String, Object>> items = new ArrayList<>();
        if (eventsEl != null)
        {
            for (final Element evEl : childElements(eventsEl, "event"))
            {
                final Map<String, Object> ev = new LinkedHashMap<>(5);
                ev.put("name", childText(evEl, "name", ""));
                ev.put("testCase", childText(evEl, "testCaseName", ""));
                ev.put("totalCount", Long.valueOf(childLong(evEl, "totalCount", 0L)));
                ev.put("droppedCount", Long.valueOf(childLong(evEl, "droppedCount", 0L)));

                final List<Map<String, Object>> messages = new ArrayList<>();
                final Element msgsEl = firstChildElement(evEl, "messages");
                if (msgsEl != null)
                {
                    for (final Element mEl : childElements(msgsEl, "message"))
                    {
                        final Map<String, Object> msg = new LinkedHashMap<>(2);
                        msg.put("count", Long.valueOf(childLong(mEl, "count", 0L)));
                        msg.put("info", childText(mEl, "info", ""));
                        messages.add(msg);
                    }
                }
                ev.put("messages", messages);
                items.add(ev);
            }
        }
        final Map<String, Object> out = new LinkedHashMap<>(1);
        out.put("items", items);
        return out;
    }

    private Map<String, Object> buildNetworkBundle(
        final Element root, final long bytesSent, final long bytesReceived, final long hits, final long durationSec)
    {
        final Map<String, Object> out = new LinkedHashMap<>();
        final double dur = durationSec > 0 ? durationSec : 1.0;

        out.put("bytesSent", Long.valueOf(bytesSent));
        out.put("bytesReceived", Long.valueOf(bytesReceived));
        out.put("sentPerSec", Double.valueOf(durationSec > 0 ? bytesSent / dur : 0.0));
        out.put("receivedPerSec", Double.valueOf(durationSec > 0 ? bytesReceived / dur : 0.0));
        out.put("hits", Long.valueOf(hits));
        out.put("reqPerSec", Double.valueOf(durationSec > 0 ? hits / dur : 0.0));
        out.put("durationSec", Long.valueOf(durationSec));

        // Hosts
        final List<Map<String, Object>> hosts = new ArrayList<>();
        final Element hostsEl = firstChildElement(root, "hosts");
        if (hostsEl != null)
        {
            for (final Element hEl : childElements(hostsEl, "host"))
            {
                final Map<String, Object> h = new LinkedHashMap<>(2);
                h.put("name", childText(hEl, "name", ""));
                h.put("count", Long.valueOf(childLong(hEl, "count", 0L)));
                hosts.add(h);
            }
            hosts.sort((a, b) -> Long.compare(((Number) b.get("count")).longValue(), ((Number) a.get("count")).longValue()));
        }
        out.put("hosts", hosts);

        // IPs
        final List<Map<String, Object>> ips = new ArrayList<>();
        final Element ipsEl = firstChildElement(root, "ips");
        if (ipsEl != null)
        {
            for (final Element ipEl : childElements(ipsEl, "ip"))
            {
                final Map<String, Object> ip = new LinkedHashMap<>(3);
                ip.put("ip", childText(ipEl, "ip", ""));
                ip.put("host", childText(ipEl, "host", ""));
                ip.put("count", Long.valueOf(childLong(ipEl, "count", 0L)));
                ips.add(ip);
            }
            ips.sort((a, b) -> Long.compare(((Number) b.get("count")).longValue(), ((Number) a.get("count")).longValue()));
        }
        out.put("ips", ips);

        // Request Methods
        final List<Map<String, Object>> methods = new ArrayList<>();
        final Element methodsEl = firstChildElement(root, "requestMethods");
        if (methodsEl != null)
        {
            for (final Element mEl : childElements(methodsEl, "requestMethod"))
            {
                final Map<String, Object> m = new LinkedHashMap<>(2);
                m.put("method", childText(mEl, "method", ""));
                m.put("count", Long.valueOf(childLong(mEl, "count", 0L)));
                methods.add(m);
            }
            methods.sort((a, b) -> Long.compare(((Number) b.get("count")).longValue(), ((Number) a.get("count")).longValue()));
        }
        out.put("methods", methods);

        // Response Codes
        final List<Map<String, Object>> responseCodes = new ArrayList<>();
        final Element codesEl = firstChildElement(root, "responseCodes");
        if (codesEl != null)
        {
            for (final Element cEl : childElements(codesEl, "responseCode"))
            {
                final Map<String, Object> c = new LinkedHashMap<>(3);
                c.put("code", Integer.valueOf((int) childLong(cEl, "code", 0L)));
                c.put("statusText", childText(cEl, "statusText", ""));
                c.put("count", Long.valueOf(childLong(cEl, "count", 0L)));
                responseCodes.add(c);
            }
            responseCodes.sort(Comparator.comparingInt(m -> ((Number) m.get("code")).intValue()));
        }
        out.put("responseCodes", responseCodes);

        // Content Types
        final List<Map<String, Object>> contentTypes = new ArrayList<>();
        final Element ctEl = firstChildElement(root, "contentTypes");
        if (ctEl != null)
        {
            for (final Element cEl : childElements(ctEl, "contentType"))
            {
                final Map<String, Object> c = new LinkedHashMap<>(2);
                final String typeStr = childText(cEl, "contentType", "").trim();
                c.put("contentType", typeStr.isEmpty() ? "(empty / unspecified)" : typeStr);
                c.put("count", Long.valueOf(childLong(cEl, "count", 0L)));
                contentTypes.add(c);
            }
            contentTypes.sort((a, b) -> Long.compare(((Number) b.get("count")).longValue(), ((Number) a.get("count")).longValue()));
        }
        out.put("contentTypes", contentTypes);

        return out;
    }

    private Map<String, Object> buildErrorsBundle(final Element errorsEl, final Element summaryEl)
    {
        final Element sumTx = firstChildElement(summaryEl, "transactions");
        final Element sumAct = firstChildElement(summaryEl, "actions");
        final Element sumReq = firstChildElement(summaryEl, "requests");

        final Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("transactionErrors", Long.valueOf(childLong(sumTx, "errors", 0L)));
        summary.put("transactionCount", Long.valueOf(childLong(sumTx, "count", 0L)));
        summary.put("transactionErrPct", Double.valueOf(childDouble(sumTx, "errorPercentage", 0.0)));
        summary.put("actionErrors", Long.valueOf(childLong(sumAct, "errors", 0L)));
        summary.put("actionCount", Long.valueOf(childLong(sumAct, "count", 0L)));
        summary.put("requestErrors", Long.valueOf(childLong(sumReq, "errors", 0L)));
        summary.put("requestCount", Long.valueOf(childLong(sumReq, "count", 0L)));

        final String resultsPathPrefix = childText(errorsEl, "resultsPathPrefix", "").trim();

        // Request Error Overview Charts
        final List<Map<String, Object>> reqErrCharts = new ArrayList<>();
        final Element reqChartsEl = firstChildElement(errorsEl, "requestErrorOverviewCharts");
        if (reqChartsEl != null)
        {
            for (final Element cEl : childElements(reqChartsEl, "chart"))
            {
                final String id = childText(cEl, "id", "").trim();
                if (!id.isEmpty())
                {
                    final Map<String, Object> c = new LinkedHashMap<>(2);
                    c.put("id", id);
                    c.put("src", "charts/errors/r" + id + ".webp");
                    reqErrCharts.add(c);
                }
            }
        }

        // Transaction Error Overview Charts & lookup by title
        final List<Map<String, Object>> txErrCharts = new ArrayList<>();
        final Map<String, String> txChartIdByTitle = new HashMap<>();
        final Element txChartsEl = firstChildElement(errorsEl, "transactionErrorOverviewCharts");
        if (txChartsEl != null)
        {
            for (final Element cEl : childElements(txChartsEl, "chart"))
            {
                final String id = childText(cEl, "id", "").trim();
                final String title = childText(cEl, "title", "");
                if (!id.isEmpty())
                {
                    final Map<String, Object> c = new LinkedHashMap<>(3);
                    c.put("id", id);
                    c.put("title", title);
                    c.put("src", "charts/errors/t" + id + ".webp");
                    txErrCharts.add(c);
                    txChartIdByTitle.put(title, id);
                }
            }
        }

        // Error incidents & overviewByMessage
        final List<Map<String, Object>> incidents = new ArrayList<>();
        final Map<String, Map<String, Object>> byMessage = new LinkedHashMap<>();
        if (errorsEl != null)
        {
            for (final Element errEl : childElements(errorsEl, "error"))
            {
                final long cnt = childLong(errEl, "count", 0L);
                final String testCaseName = childText(errEl, "testCaseName", "");
                final String actionName = childText(errEl, "actionName", "");
                final String requestName = childText(errEl, "requestName", "");
                final String message = childText(errEl, "message", "");
                final String trace = childText(errEl, "trace", "");
                final String exClass = extractExceptionClass(trace, message);
                final String detailChartId = childText(errEl, "detailChartID", "0").trim();
                final String overviewChartId = txChartIdByTitle.get(message);
                final List<String> dirs = readStringList(firstChildElement(errEl, "directoryHints"), "string");

                final Map<String, Object> inc = new LinkedHashMap<>();
                inc.put("count", Long.valueOf(cnt));
                inc.put("testCaseName", testCaseName);
                inc.put("actionName", actionName);
                if (!requestName.isEmpty())
                {
                    inc.put("requestName", requestName);
                }
                inc.put("message", message);
                inc.put("exceptionClass", exClass);
                inc.put("trace", trace);
                if (!detailChartId.isEmpty() && !"0".equals(detailChartId))
                {
                    inc.put("detailChartId", detailChartId);
                }
                if (overviewChartId != null)
                {
                    inc.put("overviewChartId", overviewChartId);
                }
                inc.put("directories", dirs);
                incidents.add(inc);

                final String msgKey = message.isEmpty() ? "(No error message)" : message;
                Map<String, Object> agg = byMessage.get(msgKey);
                if (agg == null)
                {
                    agg = new LinkedHashMap<>(4);
                    agg.put("message", msgKey);
                    agg.put("count", Long.valueOf(0L));
                    agg.put("exceptionClass", exClass);
                    agg.put("chartId", overviewChartId);
                    byMessage.put(msgKey, agg);
                }
                agg.put("count", Long.valueOf(((Number) agg.get("count")).longValue() + cnt));
            }
        }

        incidents.sort((a, b) -> Long.compare(((Number) b.get("count")).longValue(), ((Number) a.get("count")).longValue()));
        final List<Map<String, Object>> overviewByMessage = new ArrayList<>(byMessage.values());
        overviewByMessage.sort((a, b) -> Long.compare(((Number) b.get("count")).longValue(), ((Number) a.get("count")).longValue()));

        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("summary", summary);
        out.put("resultsPathPrefix", resultsPathPrefix);
        out.put("requestErrorCharts", reqErrCharts);
        out.put("transactionErrorCharts", txErrCharts);
        out.put("overviewByMessage", overviewByMessage);
        out.put("incidents", incidents);
        return out;
    }

    private Map<String, Object> buildExternalBundle(final Element root)
    {
        final List<Map<String, Object>> sections = new ArrayList<>();
        final List<Element> genericReports = new ArrayList<>();
        if (root != null)
        {
            genericReports.addAll(childElements(root, "genericReport"));
            final Element externalEl = firstChildElement(root, "external");
            if (externalEl != null)
            {
                genericReports.addAll(childElements(externalEl, "genericReport"));
            }
        }
        for (final Element grEl : genericReports)
        {
                final Map<String, Object> sec = new LinkedHashMap<>(4);
                sec.put("headline", childText(grEl, "headline", ""));
                sec.put("description", childText(grEl, "description", ""));

                final List<Map<String, Object>> tables = new ArrayList<>();
                final Element tablesEl = firstChildElement(grEl, "tables");
                if (tablesEl != null)
                {
                    for (final Element tblEl : childElements(tablesEl, "table"))
                    {
                        final Map<String, Object> tbl = new LinkedHashMap<>(3);
                        tbl.put("title", childText(tblEl, "title", ""));

                        final List<String> headers = new ArrayList<>();
                        final Element headRowEl = firstChildElement(tblEl, "headRow");
                        final Element headCellsEl = firstChildElement(headRowEl, "cells");
                        if (headCellsEl != null)
                        {
                            for (final Element cellEl : childElements(headCellsEl))
                            {
                                headers.add(cellEl.getTextContent());
                            }
                        }
                        tbl.put("headers", headers);

                        final List<List<Map<String, Object>>> rows = new ArrayList<>();
                        final Element bodyRowsEl = firstChildElement(tblEl, "bodyRows");
                        if (bodyRowsEl != null)
                        {
                            for (final Element rowEl : childElements(bodyRowsEl, "row"))
                            {
                                final List<Map<String, Object>> rowCells = new ArrayList<>();
                                final Element cellsEl = firstChildElement(rowEl, "cells");
                                if (cellsEl != null)
                                {
                                    for (final Element cellEl : childElements(cellsEl))
                                    {
                                        final String tag = cellEl.getTagName();
                                        final String valTxt = cellEl.getTextContent();
                                        final boolean isNumeric = NUMERIC_CELL_TAGS.contains(tag);
                                        final Map<String, Object> cellMap = new LinkedHashMap<>(2);
                                        if (isNumeric)
                                        {
                                            cellMap.put("value", Double.valueOf(parseDoubleSafe(valTxt, 0.0)));
                                            cellMap.put("numeric", Boolean.TRUE);
                                        }
                                        else
                                        {
                                            cellMap.put("value", valTxt != null ? valTxt : "");
                                            cellMap.put("numeric", Boolean.FALSE);
                                        }
                                        rowCells.add(cellMap);
                                    }
                                }
                                rows.add(rowCells);
                            }
                        }
                        tbl.put("rows", rows);
                        tables.add(tbl);
                    }
                }
                sec.put("tables", tables);

                final List<Map<String, String>> charts = new ArrayList<>();
                final Element chartNamesEl = firstChildElement(grEl, "chartFileNames");
                if (chartNamesEl != null)
                {
                    for (final String rawName : readStringList(chartNamesEl, "string"))
                    {
                        final String encoded = com.xceptance.common.io.FileUtils.convertIllegalCharsInFileName(rawName);
                        final Map<String, String> ch = new LinkedHashMap<>(2);
                        ch.put("title", rawName);
                        ch.put("src", "charts/external/" + encoded + ".webp");
                        charts.add(ch);
                    }
                }
                sec.put("charts", charts);
                sections.add(sec);
        }
        final Map<String, Object> out = new LinkedHashMap<>(1);
        out.put("sections", sections);
        return out;
    }

    List<Map<String, Object>> parseLoadProfileItems(final Element lpEl)
    {
        return parseLoadProfile(lpEl).items;
    }

    private LoadProfileParsed parseLoadProfile(final Element lpEl)
    {
        final List<Map<String, Object>> items = new ArrayList<>();
        long sumUsers = 0L;
        boolean complexUsers = false;
        long sumIters = 0L;
        boolean anyIters = false;
        boolean complexIters = false;
        long sumArrival = 0L;
        boolean anyArrival = false;
        boolean complexArrival = false;
        long maxInitialDelay = 0L;
        long maxWarmUp = 0L;
        long maxRampUp = 0L;
        long maxMeasurement = 0L;
        long maxShutdown = 0L;
        String commonThinkDisplay = null;
        boolean sameThink = true;

        if (lpEl != null)
        {
            for (final Element tcEl : childElements(lpEl, "testCase"))
            {
                final Map<String, Object> tc = new LinkedHashMap<>();
                final String userName = childText(tcEl, "userName", "");
                final String className = childText(tcEl, "testCaseClassName", "");
                final String usersStr = childText(tcEl, "numberOfUsers", "0").trim();
                final String itersStr = childText(tcEl, "numberOfIterations", "0").trim();
                final String arrivalStr = childText(tcEl, "arrivalRate", "0").trim();
                final long initialDelay = childLong(tcEl, "initialDelay", 0L);
                final long warmUp = childLong(tcEl, "warmUpPeriod", 0L);
                final long rampUp = childLong(tcEl, "rampUpPeriod", 0L);
                final long measurement = childLong(tcEl, "measurementPeriod", 0L);
                final long shutdown = childLong(tcEl, "shutdownPeriod", 0L);
                final long thinkTime = childLong(tcEl, "actionThinkTime", 0L);
                final long thinkTimeDev = childLong(tcEl, "actionThinkTimeDeviation", 0L);

                tc.put("name", !userName.isEmpty() ? userName : className);
                tc.put("userName", userName);
                tc.put("className", className);
                tc.put("users", usersStr);
                tc.put("usersPct", Double.valueOf(childDouble(tcEl, "numberOfUsersPercentage", 0.0)));
                tc.put("iterations", itersStr);
                tc.put("arrivalRate", arrivalStr);
                tc.put("arrivalPct", Double.valueOf(childDouble(tcEl, "arrivalRatePercentage", 0.0)));
                tc.put("initialDelay", Long.valueOf(initialDelay));
                tc.put("initialDelaySec", Long.valueOf(initialDelay));
                tc.put("initialDelayDisplay", initialDelay > 0L ? formatDurationHms(initialDelay) : "");
                tc.put("warmUp", Long.valueOf(warmUp));
                tc.put("warmUpSec", Long.valueOf(warmUp));
                tc.put("warmUpDisplay", warmUp > 0L ? formatDurationHms(warmUp) : "");
                tc.put("rampUp", Long.valueOf(rampUp));
                tc.put("rampUpSec", Long.valueOf(rampUp));
                tc.put("rampUpDisplay", formatDurationHms(rampUp));
                tc.put("measurement", Long.valueOf(measurement));
                tc.put("measurementSec", Long.valueOf(measurement));
                tc.put("measurementDisplay", formatDurationHms(measurement));
                tc.put("shutdown", Long.valueOf(shutdown));
                tc.put("shutdownSec", Long.valueOf(shutdown));
                tc.put("shutdownDisplay", shutdown > 0L ? formatDurationHms(shutdown) : "");
                tc.put("thinkTime", Long.valueOf(thinkTime));
                tc.put("thinkTimeDev", Long.valueOf(thinkTimeDev));
                items.add(tc);

                final Long parsedUsers = tryParsePlainCount(usersStr);
                if (parsedUsers != null)
                {
                    sumUsers += parsedUsers.longValue();
                }
                else
                {
                    complexUsers = true;
                    sumUsers += extractPeakNumber(usersStr);
                }

                if (!itersStr.isEmpty() && !"0".equals(itersStr))
                {
                    anyIters = true;
                    final Long parsedIters = tryParsePlainCount(itersStr);
                    if (parsedIters != null)
                    {
                        sumIters += parsedIters.longValue();
                    }
                    else
                    {
                        complexIters = true;
                    }
                }

                if (!arrivalStr.isEmpty() && !"0".equals(arrivalStr))
                {
                    anyArrival = true;
                    final Long parsedArr = tryParsePlainCount(arrivalStr);
                    if (parsedArr != null)
                    {
                        sumArrival += parsedArr.longValue();
                    }
                    else
                    {
                        complexArrival = true;
                        sumArrival += extractPeakNumber(arrivalStr);
                    }
                }

                if (initialDelay > maxInitialDelay)
                {
                    maxInitialDelay = initialDelay;
                }
                if (warmUp > maxWarmUp)
                {
                    maxWarmUp = warmUp;
                }
                if (rampUp > maxRampUp)
                {
                    maxRampUp = rampUp;
                }
                if (measurement > maxMeasurement)
                {
                    maxMeasurement = measurement;
                }
                if (shutdown > maxShutdown)
                {
                    maxShutdown = shutdown;
                }

                final String thisThink = formatThinkTime(thinkTime, thinkTimeDev);
                if (commonThinkDisplay == null)
                {
                    commonThinkDisplay = thisThink;
                }
                else if (!commonThinkDisplay.equals(thisThink))
                {
                    sameThink = false;
                }
            }
        }

        final Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("totalUsers", Integer.valueOf((int) Math.min(Integer.MAX_VALUE, sumUsers)));
        totals.put("totalArrivalRate", Integer.valueOf((int) Math.min(Integer.MAX_VALUE, sumArrival)));
        totals.put("usersDisplay", (complexUsers ? "up to " : "") + String.format(Locale.US, "%,d", Long.valueOf(sumUsers)));
        totals.put("iterationsDisplay", !anyIters ? "–" : (complexIters ? "variable" : String.format(Locale.US, "%,d", Long.valueOf(sumIters))));
        totals.put("arrivalDisplay", !anyArrival ? "0" : ((complexArrival ? "up to " : "") + String.format(Locale.US, "%,d", Long.valueOf(sumArrival))));
        totals.put("initialDelayDisplay", maxInitialDelay > 0L ? formatDurationHms(maxInitialDelay) : "");
        totals.put("warmUpDisplay", maxWarmUp > 0L ? formatDurationHms(maxWarmUp) : "");
        totals.put("rampUpDisplay", formatDurationHms(maxRampUp));
        totals.put("measurementDisplay", formatDurationHms(maxMeasurement));
        totals.put("shutdownDisplay", maxShutdown > 0L ? formatDurationHms(maxShutdown) : "");
        totals.put("thinkTimeDisplay", items.isEmpty() ? "—" : (sameThink ? commonThinkDisplay : "mixed"));

        return new LoadProfileParsed(items, totals);
    }

    private Map<String, Object> buildConfigBundle(
        final List<Map<String, String>> propertiesList, final LoadProfileParsed loadProfile, final Element configEl,
        final String productName, final String productVersion, final String revisionNumber, final String buildDate, final String vendorName)
    {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("properties", propertiesList);
        out.put("loadProfile", loadProfile.items);
        out.put("loadProfileTotals", loadProfile.totals);
        out.put("customJvmArgs", readStringList(firstChildElement(configEl, "customJvmArgs"), "string"));

        final Map<String, Object> version = new LinkedHashMap<>(5);
        version.put("productName", productName);
        version.put("version", productVersion);
        version.put("revisionNumber", revisionNumber);
        version.put("buildDate", buildDate);
        version.put("vendorName", vendorName);
        out.put("version", version);

        final Element rgCfgEl = firstChildElement(configEl, "reportGeneratorConfiguration");
        final Map<String, Object> rgCfg = new LinkedHashMap<>();
        long rgChartWidth = 0L;
        long rgChartHeight = 0L;
        if (rgCfgEl != null)
        {
            rgCfg.put("timeZoneLabel", childText(rgCfgEl, "timeZoneLabel", "UTC"));
            rgCfg.put("timeZoneOffset", Long.valueOf(childLong(rgCfgEl, "timeZoneOffset", 0L)));
            rgCfg.put("slowestRequestsTotal", Long.valueOf(childLong(rgCfgEl, "slowestRequestsTotal", 0L)));
            rgCfg.put("slowestRequestsPerBucket", Long.valueOf(childLong(rgCfgEl, "slowestRequestsPerBucket", 0L)));
            rgCfg.put("slowestRequestsMinRuntime", Long.valueOf(childLong(rgCfgEl, "slowestRequestsMinRuntime", 0L)));
            rgCfg.put("slowestRequestsMaxRuntime", Long.valueOf(childLong(rgCfgEl, "slowestRequestsMaxRuntime", 0L)));
            rgCfg.put("dynamicChartsEnabled", Boolean.valueOf("true".equalsIgnoreCase(childText(rgCfgEl, "dynamicChartsEnabled", "true"))));
            rgCfg.put("requestHistogramChartsEnabled",
                      Boolean.valueOf("true".equalsIgnoreCase(childText(rgCfgEl, "requestHistogramChartsEnabled", "false"))));
            rgChartWidth = childLong(rgCfgEl, "chartWidth", 0L);
            rgChartHeight = childLong(rgCfgEl, "chartHeight", 0L);
        }
        long chartWidth = 900L;
        long chartHeight = 400L;
        Long explicitChartHeight = null;
        Long explicitModernHeight = null;
        if (propertiesList != null)
        {
            for (final Map<String, String> prop : propertiesList)
            {
                final String pName = prop.get("name");
                final String pVal = prop.get("value");
                if ("com.xceptance.xlt.reportgenerator.charts.width".equals(pName))
                {
                    final long parsed = parseLongSafe(pVal, 900L);
                    if (parsed > 0L)
                    {
                        chartWidth = parsed;
                    }
                }
                else if ("com.xceptance.xlt.reportgenerator.charts.height".equals(pName))
                {
                    final long parsed = parseLongSafe(pVal, 0L);
                    if (parsed > 0L)
                    {
                        explicitChartHeight = Long.valueOf(parsed);
                    }
                }
                else if ("com.xceptance.xlt.reportgenerator.charts.modern.height".equals(pName))
                {
                    final long parsed = parseLongSafe(pVal, 0L);
                    if (parsed > 0L)
                    {
                        explicitModernHeight = Long.valueOf(parsed);
                    }
                }
            }
        }
        if (explicitModernHeight != null)
        {
            chartHeight = explicitModernHeight.longValue();
        }
        else if (explicitChartHeight != null)
        {
            chartHeight = explicitChartHeight.longValue();
        }
        if (rgChartWidth > 0L)
        {
            chartWidth = rgChartWidth;
        }
        if (rgChartHeight > 0L)
        {
            chartHeight = rgChartHeight;
        }
        rgCfg.put("chartWidth", Long.valueOf(chartWidth));
        rgCfg.put("chartHeight", Long.valueOf(chartHeight));
        out.put("reportGeneratorConfig", rgCfg);

        return out;
    }

    private Map<String, Object> buildOverviewBundle(
        final String startTimeStr, final String endTimeStr, final long durationSec,
        final long bytesSent, final long bytesReceived, final long hits, final Long maxConcurrentUsers,
        final List<String> comments, final Map<String, String> rating, final Map<String, Object> scorecardSummary,
        final Element summaryEl, final int agentCount,
        final Map<String, Object> txBundle, final Map<String, Object> errorsBundle,
        final Map<String, Object> networkBundle, final LoadProfileParsed loadProfile)
    {
        final Map<String, Object> out = new LinkedHashMap<>();

        final Map<String, Object> general = new LinkedHashMap<>(7);
        general.put("startTime", startTimeStr);
        general.put("endTime", endTimeStr);
        general.put("durationSec", Long.valueOf(durationSec));
        general.put("bytesSent", Long.valueOf(bytesSent));
        general.put("bytesReceived", Long.valueOf(bytesReceived));
        general.put("hits", Long.valueOf(hits));
        if (maxConcurrentUsers != null)
        {
            general.put("maxConcurrentUsers", maxConcurrentUsers);
        }
        out.put("general", general);
        out.put("comments", comments);
        if (rating != null && !rating.isEmpty())
        {
            out.put("rating", rating);
        }
        out.put("scorecard", scorecardSummary);

        // Summary matrix tiers + agents summary
        final Map<String, Object> summary = new LinkedHashMap<>();
        for (final String tier : List.of("transactions", "actions", "requests", "pageLoadTimings", "customTimers"))
        {
            final Element tierEl = firstChildElement(summaryEl, tier);
            summary.put(tier, tierEl != null
                ? parseTimerElement(tierEl, true, null, null, "actions".equals(tier), false, false, 0L, 0L)
                : Collections.emptyMap());
        }
        final Element sumAgentsEl = firstChildElement(summaryEl, "agents");
        final Map<String, Object> agSummary = sumAgentsEl != null ? parseAgentElement(sumAgentsEl, true, null) : new LinkedHashMap<>();
        agSummary.put("count", Integer.valueOf(agentCount));
        summary.put("agents", agSummary);
        out.put("summary", summary);

        // Top transactions sorted by cph descending
        final List<Map<String, Object>> topTx = new ArrayList<>();
        final Object rawTxItems = txBundle.get("items");
        if (rawTxItems instanceof List<?> txList)
        {
            for (final Object o : txList)
            {
                if (o instanceof Map<?, ?> m)
                {
                    @SuppressWarnings("unchecked")
                    final Map<String, Object> item = (Map<String, Object>) m;
                    if (!Boolean.TRUE.equals(item.get("isAggregate")))
                    {
                        final Map<String, Object> entry = new LinkedHashMap<>(5);
                        entry.put("name", item.get("name"));
                        entry.put("cph", item.get("cph"));
                        entry.put("count", item.get("count"));
                        entry.put("mean", item.get("mean"));
                        entry.put("errors", item.get("errors"));
                        topTx.add(entry);
                    }
                }
            }
            topTx.sort((a, b) -> Double.compare(((Number) b.get("cph")).doubleValue(), ((Number) a.get("cph")).doubleValue()));
        }
        out.put("topTransactions", topTx.size() > 10 ? new ArrayList<>(topTx.subList(0, 10)) : topTx);

        // Root-cause diagnostics (top error messages + non-2xx/3xx HTTP response codes)
        final List<Map<String, Object>> diagnostics = new ArrayList<>();
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> errByMsg = (List<Map<String, Object>>) errorsBundle.get("overviewByMessage");
        if (errByMsg != null)
        {
            for (final Map<String, Object> e : errByMsg)
            {
                if (diagnostics.size() >= 4)
                {
                    break;
                }
                final long c = ((Number) e.getOrDefault("count", Long.valueOf(0L))).longValue();
                final Map<String, Object> d = new LinkedHashMap<>(4);
                d.put("label", String.valueOf(e.get("message")));
                d.put("count", Long.valueOf(c));
                d.put("detail", String.format(Locale.US, "%,d tx error%s", Long.valueOf(c), c == 1 ? "" : "s"));
                d.put("severity", "error");
                diagnostics.add(d);
            }
        }
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> respCodes = (List<Map<String, Object>>) networkBundle.get("responseCodes");
        if (respCodes != null)
        {
            final List<Map<String, Object>> badCodes = new ArrayList<>();
            for (final Map<String, Object> rc : respCodes)
            {
                final int code = ((Number) rc.getOrDefault("code", Integer.valueOf(200))).intValue();
                if (code == 0 || code >= 400)
                {
                    badCodes.add(rc);
                }
            }
            badCodes.sort((a, b) -> Long.compare(((Number) b.get("count")).longValue(), ((Number) a.get("count")).longValue()));
            for (final Map<String, Object> rc : badCodes)
            {
                if (diagnostics.size() >= 6)
                {
                    break;
                }
                final int code = ((Number) rc.get("code")).intValue();
                final long cnt = ((Number) rc.get("count")).longValue();
                final String statusText = String.valueOf(rc.getOrDefault("statusText", "")).trim();
                final Map<String, Object> d = new LinkedHashMap<>(4);
                d.put("label", code == 0 ? "HTTP 0 (Connection / Timeout)" : ("HTTP " + code + (statusText.isEmpty() ? "" : " " + statusText)));
                d.put("count", Long.valueOf(cnt));
                d.put("detail", String.format(Locale.US, "%,d resp", Long.valueOf(cnt)));
                d.put("severity", code >= 500 || code == 0 ? "error" : "warn");
                diagnostics.add(d);
            }
        }
        out.put("diagnostics", diagnostics);
        out.put("loadProfile", loadProfile.items);
        out.put("loadProfileTotals", loadProfile.totals);

        return out;
    }

    // =========================================================================
    // Scorecard XML Parser
    // =========================================================================

    static Map<String, Object> createAbsentScorecardSummary()
    {
        final Map<String, Object> sc = new LinkedHashMap<>(2);
        sc.put("present", Boolean.FALSE);
        sc.put("failedRules", Collections.emptyList());
        return sc;
    }

    Map<String, Object> parseScorecardSummary(final File scorecardXmlFile)
    {
        if (scorecardXmlFile == null || !scorecardXmlFile.isFile())
        {
            return createAbsentScorecardSummary();
        }
        return parseScorecardXmlSafe(scorecardXmlFile).summary;
    }

    private ScorecardParsed parseScorecardXmlSafe(final File scorecardXmlFile)
    {
        try
        {
            return parseScorecardXml(scorecardXmlFile);
        }
        catch (final Exception ex)
        {
            LOG.warn("Failed to parse scorecard XML '{}'", scorecardXmlFile, ex);
            final Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("present", Boolean.TRUE);
            summary.put("result", "ERROR");
            summary.put("points", Integer.valueOf(0));
            summary.put("maxPoints", Integer.valueOf(0));
            summary.put("pointsPercentage", Double.valueOf(0.0));
            summary.put("errorMessage", String.valueOf(ex.getMessage()));
            summary.put("failedRules", Collections.emptyList());

            final Map<String, Object> fullBundle = new LinkedHashMap<>(summary);
            fullBundle.put("groups", Collections.emptyList());
            fullBundle.put("rules", Collections.emptyList());
            fullBundle.put("ratings", Collections.emptyList());
            return new ScorecardParsed(summary, fullBundle);
        }
    }

    private ScorecardParsed parseScorecardXml(final File scorecardXmlFile) throws Exception
    {
        final Document doc = parseXmlDocument(scorecardXmlFile);
        final Element root = doc.getDocumentElement();
        final Element cfgEl = firstChildElement(root, "configuration");
        final Element outcomeEl = firstChildElement(root, "outcome");

        // 1. Named selectors lookup
        final Map<String, String> namedSelectors = new HashMap<>();
        final Element selectorsEl = firstChildElement(cfgEl, "selectors");
        if (selectorsEl != null)
        {
            for (final Element selEl : childElements(selectorsEl, "selector"))
            {
                final String id = selEl.getAttribute("id").trim();
                final String expr = childText(selEl, "expression", selEl.getTextContent()).trim();
                if (!id.isEmpty())
                {
                    namedSelectors.put(id, expr);
                }
            }
        }

        // 2. Rule definitions lookup
        final Map<String, RuleDefInfo> ruleDefs = new LinkedHashMap<>();
        final Element rulesCfgEl = firstChildElement(cfgEl, "rules");
        if (rulesCfgEl != null)
        {
            for (final Element rEl : childElements(rulesCfgEl, "rule"))
            {
                final String id = rEl.getAttribute("id").trim();
                final RuleDefInfo def = new RuleDefInfo();
                def.id = id;
                def.name = nonBlankOrDefault(rEl.getAttribute("name"), id);
                def.description = childText(rEl, "description", "").trim();
                def.enabled = !"false".equalsIgnoreCase(rEl.getAttribute("enabled"));
                def.failsTest = "true".equalsIgnoreCase(rEl.getAttribute("failsTest"));
                def.maxPoints = (int) parseLongSafe(rEl.getAttribute("points"), 0L);

                final Element checksEl = firstChildElement(rEl, "checks");
                if (checksEl != null)
                {
                    for (final Element chEl : childElements(checksEl, "check"))
                    {
                        final String cond = childText(chEl, "condition", "").trim();
                        if (!cond.isEmpty())
                        {
                            def.conditions.add(cond);
                        }
                        final Element selNode = firstChildElement(chEl, "selector");
                        if (selNode != null)
                        {
                            final String selRef = nonBlankOrDefault(selNode.getAttribute("ref-id"),
                                                                    selNode.getAttribute("selector-id")).trim();
                            final String selText = selNode.getTextContent().trim();
                            if (!selText.isEmpty())
                            {
                                def.selectors.add(selText);
                            }
                            else if (!selRef.isEmpty())
                            {
                                def.selectors.add(namedSelectors.getOrDefault(selRef, "@" + selRef));
                            }
                        }
                        else
                        {
                            final String selIdAttr = nonBlankOrDefault(chEl.getAttribute("ref-id"),
                                                                       chEl.getAttribute("selector-id")).trim();
                            if (!selIdAttr.isEmpty())
                            {
                                def.selectors.add(namedSelectors.getOrDefault(selIdAttr, "@" + selIdAttr));
                            }
                        }
                    }
                }
                if (!id.isEmpty())
                {
                    ruleDefs.put(id, def);
                }
            }
        }

        // 3. Group definitions lookup
        final Map<String, Element> groupDefs = new LinkedHashMap<>();
        final Element groupsCfgEl = firstChildElement(cfgEl, "groups");
        if (groupsCfgEl != null)
        {
            for (final Element gEl : childElements(groupsCfgEl, "group"))
            {
                final String gid = gEl.getAttribute("id").trim();
                if (!gid.isEmpty())
                {
                    groupDefs.put(gid, gEl);
                }
            }
        }

        // 4. Ratings definitions
        final List<Map<String, Object>> ratingsList = new ArrayList<>();
        final Map<String, Map<String, Object>> ratingById = new HashMap<>();
        final Element ratingsCfgEl = firstChildElement(cfgEl, "ratings");
        if (ratingsCfgEl != null)
        {
            for (final Element rtEl : childElements(ratingsCfgEl, "rating"))
            {
                final String rid = rtEl.getAttribute("id").trim();
                final Map<String, Object> rt = new LinkedHashMap<>(6);
                rt.put("id", rid);
                rt.put("name", nonBlankOrDefault(rtEl.getAttribute("name"), rid));
                rt.put("value", Double.valueOf(parseDoubleSafe(rtEl.getAttribute("value"), 0.0)));
                rt.put("enabled", Boolean.valueOf(!"false".equalsIgnoreCase(rtEl.getAttribute("enabled"))));
                rt.put("failsTest", Boolean.valueOf("true".equalsIgnoreCase(rtEl.getAttribute("failsTest"))));
                rt.put("description", childText(rtEl, "description", "").trim());
                ratingsList.add(rt);
                if (!rid.isEmpty())
                {
                    ratingById.put(rid, rt);
                }
            }
        }

        // 5. Outcome parsing
        final Element errEl = firstChildElement(outcomeEl, "error");
        final String rawErrMsg = errEl != null ? childText(errEl, "message", "").trim() : "";
        final String rawErrLog = errEl != null ? childText(errEl, "log", "").trim() : "";
        final String errorMessage = errEl != null ? (!rawErrMsg.isEmpty() ? rawErrMsg : (!rawErrLog.isEmpty() ? rawErrLog : "Scorecard evaluation failed.")) : "";
        final boolean testFailed = outcomeEl != null && "true".equalsIgnoreCase(outcomeEl.getAttribute("testFailed"));
        final String verdict = errEl != null ? "ERROR" : (testFailed ? "FAILED" : "PASSED");
        final int points = outcomeEl != null ? (int) parseLongSafe(outcomeEl.getAttribute("points"), 0L) : 0;
        final int maxPoints = outcomeEl != null ? (int) parseLongSafe(outcomeEl.getAttribute("totalPoints"), 0L) : 0;
        final double pointsPct = outcomeEl != null ? parseDoubleSafe(outcomeEl.getAttribute("pointsPercentage"), 0.0) : 0.0;
        final String ratingId = childText(outcomeEl, "rating", "").trim();
        final Map<String, Object> matchedRating = ratingById.get(ratingId);
        final String ratingName = matchedRating != null ? String.valueOf(matchedRating.get("name")) : ratingId;
        final String ratingDesc = matchedRating != null ? String.valueOf(matchedRating.get("description")) : "";

        final List<Map<String, Object>> groupsOut = new ArrayList<>();
        final List<Map<String, Object>> rulesOut = new ArrayList<>();
        final Map<String, Map<String, Object>> failedRulesSummaryById = new LinkedHashMap<>();

        final Element outcomeGroupsEl = firstChildElement(outcomeEl, "groups");
        if (outcomeGroupsEl != null)
        {
            for (final Element gOutEl : childElements(outcomeGroupsEl, "group"))
            {
                final String gId = nonBlankOrDefault(gOutEl.getAttribute("ref-id"), gOutEl.getAttribute("id"));
                final Element gDefEl = groupDefs.get(gId);
                final String gName = gDefEl != null ? nonBlankOrDefault(gDefEl.getAttribute("name"), gId) : nonBlankOrDefault(gId, "Default Group");
                final String gDesc = gDefEl != null ? childText(gDefEl, "description", "").trim() : "";
                final String gResult = childText(gOutEl, "result", "PASSED").trim();
                final int gPoints = (int) parseLongSafe(gOutEl.getAttribute("points"), 0L);
                final int gMaxPoints = (int) parseLongSafe(gOutEl.getAttribute("totalPoints"), 0L);
                final String gMessage = childText(gOutEl, "message", "").trim();

                final Element gRulesEl = firstChildElement(gOutEl, "rules");
                final List<Element> gRuleNodes = gRulesEl != null ? childElements(gRulesEl, "rule") : Collections.emptyList();

                final Map<String, Object> gMap = new LinkedHashMap<>(8);
                gMap.put("id", gId);
                gMap.put("name", gName);
                gMap.put("description", gDesc);
                gMap.put("result", gResult);
                gMap.put("ruleCount", Integer.valueOf(gRuleNodes.size()));
                gMap.put("points", Integer.valueOf(gPoints));
                gMap.put("maxPoints", Integer.valueOf(gMaxPoints));
                gMap.put("message", gMessage);
                groupsOut.add(gMap);

                for (final Element rOutEl : gRuleNodes)
                {
                    final String rId = nonBlankOrDefault(rOutEl.getAttribute("ref-id"), rOutEl.getAttribute("id"));
                    final RuleDefInfo rDef = ruleDefs.get(rId);
                    final String rName = rDef != null ? rDef.name : rId;
                    final String rResult = childText(rOutEl, "result", "PASSED").trim();
                    final boolean rTestFailed = "true".equalsIgnoreCase(rOutEl.getAttribute("testFailed"));
                    final boolean rFailsTest = rDef != null && rDef.failsTest;
                    final int rPoints = (int) parseLongSafe(rOutEl.getAttribute("points"), 0L);
                    final int rMaxPoints = rDef != null ? rDef.maxPoints : rPoints;
                    final String rMessage = childText(rOutEl, "message", "").trim();
                    final String conditionStr = rDef != null ? String.join(" && ", rDef.conditions) : "";

                    final List<String> actualValues = new ArrayList<>();
                    final Element checksOutEl = firstChildElement(rOutEl, "checks");
                    if (checksOutEl != null)
                    {
                        for (final Element cOutEl : childElements(checksOutEl, "check"))
                        {
                            final String v = childText(cOutEl, "value", "").trim();
                            if (!v.isEmpty())
                            {
                                actualValues.add(v);
                            }
                        }
                    }
                    final String actualValueStr = String.join(", ", actualValues);

                    final Map<String, Object> rMap = new LinkedHashMap<>();
                    rMap.put("id", rId);
                    rMap.put("name", rName);
                    rMap.put("groupName", gName);
                    rMap.put("description", rDef != null ? rDef.description : "");
                    rMap.put("enabled", Boolean.valueOf(rDef == null || rDef.enabled));
                    rMap.put("failsTest", Boolean.valueOf(rFailsTest));
                    rMap.put("testFailed", Boolean.valueOf(rTestFailed));
                    rMap.put("result", rResult);
                    rMap.put("condition", conditionStr);
                    rMap.put("actualValue", actualValueStr);
                    rMap.put("points", Integer.valueOf(rPoints));
                    rMap.put("maxPoints", Integer.valueOf(rMaxPoints));
                    rMap.put("message", rMessage);
                    rMap.put("selectors", rDef != null ? rDef.selectors : Collections.emptyList());
                    rulesOut.add(rMap);

                    final String upperRes = rResult.toUpperCase(Locale.ROOT);
                    if (!"PASSED".equals(upperRes) && !"SKIPPED".equals(upperRes) && !"DISABLED".equals(upperRes)
                        && !failedRulesSummaryById.containsKey(rId))
                    {
                        final Map<String, Object> miss = new LinkedHashMap<>(5);
                        miss.put("id", rId);
                        miss.put("name", rName);
                        miss.put("value", actualValueStr);
                        miss.put("condition", conditionStr);
                        miss.put("failsTest", Boolean.valueOf(rTestFailed || rFailsTest));
                        failedRulesSummaryById.put(rId, miss);
                    }
                }
            }
        }

        final Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("present", Boolean.TRUE);
        summary.put("result", verdict);
        summary.put("testFailed", Boolean.valueOf(testFailed));
        summary.put("points", Integer.valueOf(points));
        summary.put("maxPoints", Integer.valueOf(maxPoints));
        summary.put("pointsPercentage", Double.valueOf(pointsPct));
        summary.put("ratingId", ratingId);
        summary.put("ratingName", ratingName);
        summary.put("ratingDescription", ratingDesc);
        if (!errorMessage.isEmpty())
        {
            summary.put("errorMessage", errorMessage);
        }
        summary.put("failedRules", new ArrayList<>(failedRulesSummaryById.values()));

        final Map<String, Object> fullBundle = new LinkedHashMap<>(summary);
        fullBundle.put("groups", groupsOut);
        fullBundle.put("rules", rulesOut);
        fullBundle.put("ratings", ratingsList);

        return new ScorecardParsed(summary, fullBundle);
    }

    // =========================================================================
    // Serialization & XML / Formatting Helpers
    // =========================================================================

    void writeJsGlobal(final File targetFile, final String globalVarName, final Object payload) throws IOException
    {
        try (BufferedWriter writer = Files.newBufferedWriter(targetFile.toPath(), StandardCharsets.UTF_8))
        {
            writer.write("window.");
            writer.write(globalVarName);
            writer.write(" = ");
            objectMapper.writer().without(JsonGenerator.Feature.AUTO_CLOSE_TARGET).writeValue(writer, payload);
            writer.write(";\n");
        }
    }

    ObjectMapper getObjectMapper()
    {
        return objectMapper;
    }

    private void patchScorecardFieldInJsBundle(
        final File jsFile, final String globalVarName, final Map<String, Object> scorecardSummary) throws IOException
    {
        final String raw = Files.readString(jsFile.toPath(), StandardCharsets.UTF_8);
        final int eqIdx = raw.indexOf('=');
        final int endIdx = raw.lastIndexOf(';');
        if (eqIdx < 0 || endIdx <= eqIdx)
        {
            throw new IOException("Unexpected JS bundle format in " + jsFile);
        }
        final String jsonPart = raw.substring(eqIdx + 1, endIdx).trim();
        final Map<String, Object> obj = objectMapper.readValue(jsonPart, new TypeReference<LinkedHashMap<String, Object>>()
        {
        });
        obj.put("scorecard", scorecardSummary);
        writeJsGlobal(jsFile, globalVarName, obj);
    }

    static Document parseXmlDocument(final File xmlFile) throws ParserConfigurationException, Exception
    {
        final DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        dbf.setXIncludeAware(false);
        dbf.setExpandEntityReferences(false);
        final DocumentBuilder db = dbf.newDocumentBuilder();
        return db.parse(xmlFile);
    }

    /**
     * Builds the JavaScript callback wrapper content for a chart time-series JSON payload so interactive ECharts
     * work over both {@code file:///} and {@code http(s)://} protocols without XHR/CORS errors.
     *
     * @param chartType
     *            the chart subdirectory name (e.g. {@code "transactions"}, {@code "requests"})
     * @param baseName
     *            the chart base filename without extension
     * @param rawJsonArray
     *            the raw JSON array string ({@code [[ts,mean,min,max,cps],...]})
     * @return UTF-8 JS wrapper script content
     */
    public static String buildChartSeriesJsWrapper(final String chartType, final String baseName, final CharSequence rawJsonArray)
    {
        final String relPath = "charts/" + escapeJsString(chartType) + "/" + escapeJsString(baseName) + ".json";
        final StringBuilder out = new StringBuilder(relPath.length() + rawJsonArray.length() + 80);
        out.append("window.__xltRegisterChartSeries&&window.__xltRegisterChartSeries(\"")
           .append(relPath)
           .append("\",")
           .append(rawJsonArray)
           .append(");\n");
        return out.toString();
    }

    static String escapeJsString(final String s)
    {
        if (s == null || s.isEmpty())
        {
            return "";
        }
        final StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0, len = s.length(); i < len; i++)
        {
            final char c = s.charAt(i);
            switch (c)
            {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '"':
                    sb.append("\\\"");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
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
                case '\u2028':
                    sb.append("\\u2028");
                    break;
                case '\u2029':
                    sb.append("\\u2029");
                    break;
                default:
                    if (c < 0x20)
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

    private static final class ChartSeriesIndex
    {
        final Map<String, String> shardByKey = new HashMap<>();

        final Map<String, List<Double>> sparkByKey = new HashMap<>();
    }

    private static final class ParsedSeries
    {
        final long[] timestamps;

        final double[] means;

        final String[] meanTexts;

        final String[] minTexts;

        final String[] maxTexts;

        final String[] cpsTexts;

        final int count;

        ParsedSeries(final long[] timestamps, final double[] means, final String[] meanTexts,
                     final String[] minTexts, final String[] maxTexts, final String[] cpsTexts, final int count)
        {
            this.timestamps = timestamps;
            this.means = means;
            this.meanTexts = meanTexts;
            this.minTexts = minTexts;
            this.maxTexts = maxTexts;
            this.cpsTexts = cpsTexts;
            this.count = count;
        }
    }

    static String chartSeriesKey(final String chartType, final String baseName)
    {
        return "charts/" + chartType + "/" + baseName + ".json";
    }

    private ParsedSeries parseRawSeriesJson(final File jsonFile)
    {
        if (jsonFile == null || !jsonFile.isFile())
        {
            return null;
        }

        long[] timestamps = new long[256];
        double[] means = new double[256];
        String[] meanTexts = new String[256];
        String[] minTexts = new String[256];
        String[] maxTexts = new String[256];
        String[] cpsTexts = new String[256];
        int count = 0;

        try (JsonParser parser = jsonFactory.createParser(jsonFile))
        {
            if (parser.nextToken() != JsonToken.START_ARRAY)
            {
                return null;
            }
            while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
            {
                if (parser.currentToken() == JsonToken.START_ARRAY)
                {
                    final JsonToken tokTs = parser.nextToken();
                    if (tokTs == null || tokTs == JsonToken.END_ARRAY)
                    {
                        continue;
                    }
                    final boolean tsValid = tokTs.isNumeric();
                    final long tsVal = tsValid ? parser.getLongValue() : 0L;
                    if (!tsValid)
                    {
                        parser.skipChildren();
                    }

                    final JsonToken tokMean = parser.nextToken();
                    if (tokMean == null || tokMean == JsonToken.END_ARRAY)
                    {
                        continue;
                    }
                    final boolean meanValid = tokMean.isNumeric();
                    final double meanVal = meanValid ? parser.getDoubleValue() : Double.NaN;
                    final String meanText = meanValid ? parser.getText() : "0";
                    if (!meanValid)
                    {
                        parser.skipChildren();
                    }

                    String minText = meanText;
                    String maxText = meanText;
                    String cpsText = "0";
                    int elemIdx = 2;
                    while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
                    {
                        final JsonToken tok = parser.currentToken();
                        if (tok.isNumeric())
                        {
                            final String txt = parser.getText();
                            if (elemIdx == 2)
                            {
                                minText = txt;
                            }
                            else if (elemIdx == 3)
                            {
                                maxText = txt;
                            }
                            else if (elemIdx == 4)
                            {
                                cpsText = txt;
                            }
                        }
                        else if (tok.isStructStart())
                        {
                            parser.skipChildren();
                        }
                        elemIdx++;
                    }

                    if (tsValid && meanValid && Double.isFinite(meanVal))
                    {
                        if (count == timestamps.length)
                        {
                            final int nextLen = timestamps.length * 2;
                            timestamps = Arrays.copyOf(timestamps, nextLen);
                            means = Arrays.copyOf(means, nextLen);
                            meanTexts = Arrays.copyOf(meanTexts, nextLen);
                            minTexts = Arrays.copyOf(minTexts, nextLen);
                            maxTexts = Arrays.copyOf(maxTexts, nextLen);
                            cpsTexts = Arrays.copyOf(cpsTexts, nextLen);
                        }
                        timestamps[count] = tsVal;
                        means[count] = meanVal;
                        meanTexts[count] = meanText;
                        minTexts[count] = minText;
                        maxTexts[count] = maxText;
                        cpsTexts[count] = cpsText;
                        count++;
                    }
                }
                else if (parser.currentToken().isStructStart())
                {
                    parser.skipChildren();
                }
            }
        }
        catch (final Exception ex)
        {
            LOG.debug("Ignoring unreadable chart JSON file '{}': {}", jsonFile, ex.getMessage());
            return null;
        }

        return new ParsedSeries(timestamps, means, meanTexts, minTexts, maxTexts, cpsTexts, count);
    }

    private static void encodeCompactSeriesPayload(final ParsedSeries series, final StringBuilder out)
    {
        if (series == null || series.count <= 0)
        {
            out.append("[]");
            return;
        }

        final long t0 = series.timestamps[0];
        long scale = 1000L;
        for (int i = 1; i < series.count; i++)
        {
            if (((series.timestamps[i] - series.timestamps[i - 1]) % 1000L) != 0L)
            {
                scale = 1L;
                break;
            }
        }

        out.append("{\"t0\":").append(t0).append(",\"s\":").append(scale).append(",\"d\":[");
        for (int i = 0; i < series.count; i++)
        {
            if (i > 0)
            {
                out.append(',');
            }
            final long dt = (i == 0) ? 0L : (series.timestamps[i] - series.timestamps[i - 1]) / scale;
            out.append('[')
               .append(dt).append(',')
               .append(series.meanTexts[i]).append(',')
               .append(series.minTexts[i]).append(',')
               .append(series.maxTexts[i]).append(',')
               .append(series.cpsTexts[i])
               .append(']');
        }
        out.append("]}");
    }

    private static void writeChartSeriesShard(final File shardFile, final StringBuilder entriesBody) throws IOException
    {
        final StringBuilder out = new StringBuilder(CHART_SERIES_BATCH_PREFIX.length() + entriesBody.length()
                                                    + CHART_SERIES_BATCH_SUFFIX.length() + 4);
        out.append(CHART_SERIES_BATCH_PREFIX)
           .append('{')
           .append(entriesBody)
           .append('}')
           .append(CHART_SERIES_BATCH_SUFFIX);
        Files.writeString(shardFile.toPath(), out, StandardCharsets.UTF_8);
    }

    private void indexExistingShardFile(final File shardFile, final String relShardPath, final ChartSeriesIndex index)
    {
        try
        {
            final String content = Files.readString(shardFile.toPath(), StandardCharsets.UTF_8);
            final int objStart = content.indexOf('{');
            final int objEnd = content.lastIndexOf('}');
            if (objStart < 0 || objEnd <= objStart)
            {
                return;
            }

            final String jsonObj = content.substring(objStart, objEnd + 1);
            try (JsonParser parser = jsonFactory.createParser(jsonObj))
            {
                if (parser.nextToken() != JsonToken.START_OBJECT)
                {
                    return;
                }
                while (parser.nextToken() != JsonToken.END_OBJECT && parser.currentToken() != null)
                {
                    if (parser.currentToken() != JsonToken.FIELD_NAME)
                    {
                        continue;
                    }
                    final String key = parser.currentName();
                    final JsonToken valTok = parser.nextToken();
                    if (valTok == null)
                    {
                        break;
                    }
                    index.shardByKey.put(key, relShardPath);
                    if (valTok == JsonToken.START_OBJECT)
                    {
                        index.sparkByKey.put(key, parseDeltaSeriesSparkline(parser));
                    }
                    else if (valTok == JsonToken.START_ARRAY)
                    {
                        index.sparkByKey.put(key, parseRawArraySparkline(parser));
                    }
                    else if (valTok.isStructStart())
                    {
                        parser.skipChildren();
                    }
                }
            }
        }
        catch (final Exception ex)
        {
            LOG.debug("Ignoring unreadable chart series shard '{}': {}", shardFile, ex.getMessage());
        }
    }

    private static List<Double> parseDeltaSeriesSparkline(final JsonParser parser) throws IOException
    {
        long t0 = 0L;
        long scale = 1L;
        long[] dts = new long[256];
        double[] means = new double[256];
        int count = 0;

        while (parser.nextToken() != JsonToken.END_OBJECT && parser.currentToken() != null)
        {
            if (parser.currentToken() != JsonToken.FIELD_NAME)
            {
                continue;
            }
            final String field = parser.currentName();
            final JsonToken tok = parser.nextToken();
            if (tok == null)
            {
                break;
            }
            if ("t0".equals(field) && tok.isNumeric())
            {
                t0 = parser.getLongValue();
            }
            else if ("s".equals(field) && tok.isNumeric())
            {
                scale = parser.getLongValue();
            }
            else if ("d".equals(field) && tok == JsonToken.START_ARRAY)
            {
                while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
                {
                    if (parser.currentToken() == JsonToken.START_ARRAY)
                    {
                        final JsonToken tokDt = parser.nextToken();
                        if (tokDt == null || tokDt == JsonToken.END_ARRAY)
                        {
                            continue;
                        }
                        final boolean dtValid = tokDt.isNumeric();
                        final long dtVal = dtValid ? parser.getLongValue() : 0L;
                        if (!dtValid)
                        {
                            parser.skipChildren();
                        }

                        final JsonToken tokMean = parser.nextToken();
                        if (tokMean == null || tokMean == JsonToken.END_ARRAY)
                        {
                            continue;
                        }
                        final boolean meanValid = tokMean.isNumeric();
                        final double meanVal = meanValid ? parser.getDoubleValue() : Double.NaN;
                        if (!meanValid)
                        {
                            parser.skipChildren();
                        }

                        while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
                        {
                            if (parser.currentToken().isStructStart())
                            {
                                parser.skipChildren();
                            }
                        }

                        if (dtValid && meanValid && Double.isFinite(meanVal))
                        {
                            if (count == dts.length)
                            {
                                dts = Arrays.copyOf(dts, dts.length * 2);
                                means = Arrays.copyOf(means, means.length * 2);
                            }
                            dts[count] = dtVal;
                            means[count] = meanVal;
                            count++;
                        }
                    }
                    else if (parser.currentToken().isStructStart())
                    {
                        parser.skipChildren();
                    }
                }
            }
            else if (tok.isStructStart())
            {
                parser.skipChildren();
            }
        }

        if (count == 0)
        {
            return Collections.emptyList();
        }
        final long[] timestamps = new long[count];
        long cur = t0;
        for (int i = 0; i < count; i++)
        {
            cur += dts[i] * scale;
            timestamps[i] = cur;
        }
        return computeSparkline(timestamps, means, count, SPARKLINE_BUCKETS);
    }

    private static List<Double> parseRawArraySparkline(final JsonParser parser) throws IOException
    {
        long[] timestamps = new long[256];
        double[] means = new double[256];
        int count = 0;

        while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
        {
            if (parser.currentToken() == JsonToken.START_ARRAY)
            {
                final JsonToken tokTs = parser.nextToken();
                if (tokTs == null || tokTs == JsonToken.END_ARRAY)
                {
                    continue;
                }
                final boolean tsValid = tokTs.isNumeric();
                final long tsVal = tsValid ? parser.getLongValue() : 0L;
                if (!tsValid)
                {
                    parser.skipChildren();
                }

                final JsonToken tokMean = parser.nextToken();
                if (tokMean == null || tokMean == JsonToken.END_ARRAY)
                {
                    continue;
                }
                final boolean meanValid = tokMean.isNumeric();
                final double meanVal = meanValid ? parser.getDoubleValue() : Double.NaN;
                if (!meanValid)
                {
                    parser.skipChildren();
                }

                while (parser.nextToken() != JsonToken.END_ARRAY && parser.currentToken() != null)
                {
                    if (parser.currentToken().isStructStart())
                    {
                        parser.skipChildren();
                    }
                }

                if (tsValid && meanValid && Double.isFinite(meanVal))
                {
                    if (count == timestamps.length)
                    {
                        timestamps = Arrays.copyOf(timestamps, timestamps.length * 2);
                        means = Arrays.copyOf(means, means.length * 2);
                    }
                    timestamps[count] = tsVal;
                    means[count] = meanVal;
                    count++;
                }
            }
            else if (parser.currentToken().isStructStart())
            {
                parser.skipChildren();
            }
        }

        return computeSparkline(timestamps, means, count, SPARKLINE_BUCKETS);
    }

    private ChartSeriesIndex prepareChartSeriesShards(final File chartsDir)
    {
        final ChartSeriesIndex index = new ChartSeriesIndex();
        if (chartsDir == null || !chartsDir.isDirectory())
        {
            return index;
        }

        final File seriesDir = new File(chartsDir, CHART_SERIES_SHARD_DIR);
        for (final String subDirName : CHART_SERIES_SUBDIRS)
        {
            final File subDir = new File(chartsDir, subDirName);
            final File[] looseJsonFiles = subDir.isDirectory()
                ? subDir.listFiles((dir, name) -> name.endsWith(".json"))
                : null;

            if (looseJsonFiles != null && looseJsonFiles.length > 0)
            {
                Arrays.sort(looseJsonFiles, Comparator.comparing(File::getName));
                packSectionSeriesShards(subDirName, subDir, looseJsonFiles, seriesDir, index);
            }
            else if (seriesDir.isDirectory())
            {
                final Pattern shardPattern = Pattern.compile("^" + Pattern.quote(subDirName) + "-(\\d+)\\.js$");
                final File[] existingShards = seriesDir.listFiles((dir, name) -> shardPattern.matcher(name).matches());
                if (existingShards != null && existingShards.length > 0)
                {
                    Arrays.sort(existingShards, Comparator.comparingInt(f -> {
                        final Matcher m = shardPattern.matcher(f.getName());
                        return m.matches() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
                    }));
                    for (final File shardFile : existingShards)
                    {
                        final String relShardPath = "charts/" + CHART_SERIES_SHARD_DIR + "/" + shardFile.getName();
                        indexExistingShardFile(shardFile, relShardPath, index);
                    }
                }
            }
        }
        return index;
    }

    private void packSectionSeriesShards(final String subDirName, final File subDir, final File[] jsonFiles,
                                         final File seriesDir, final ChartSeriesIndex index)
    {
        try
        {
            FileUtils.forceMkdir(seriesDir);
        }
        catch (final IOException ex)
        {
            LOG.warn("Failed to create chart series shard directory '{}'", seriesDir, ex);
            return;
        }

        final StringBuilder shardEntries = new StringBuilder();
        final List<File> filesToDelete = new ArrayList<>(jsonFiles.length * 2);
        int shardIdx = 0;
        int entriesInShard = 0;
        int shardsWritten = 0;
        boolean writeFailed = false;

        for (final File jsonFile : jsonFiles)
        {
            if (!jsonFile.isFile())
            {
                continue;
            }
            final String fileName = jsonFile.getName();
            final String baseName = fileName.substring(0, fileName.length() - ".json".length());
            final ParsedSeries parsed = parseRawSeriesJson(jsonFile);
            if (parsed == null)
            {
                continue;
            }

            final String key = chartSeriesKey(subDirName, baseName);
            final List<Double> spark = computeSparkline(parsed.timestamps, parsed.means, parsed.count, SPARKLINE_BUCKETS);

            final StringBuilder entryBuf = new StringBuilder(key.length() + Math.max(16, parsed.count * 24));
            entryBuf.append('"').append(escapeJsString(key)).append("\":");
            encodeCompactSeriesPayload(parsed, entryBuf);

            final int overhead = CHART_SERIES_BATCH_PREFIX.length() + CHART_SERIES_BATCH_SUFFIX.length() + 4;
            if (entriesInShard > 0 && (overhead + shardEntries.length() + 1 + entryBuf.length()) > chartSeriesShardMaxBytes)
            {
                final File shardFile = new File(seriesDir, subDirName + "-" + shardIdx + ".js");
                try
                {
                    writeChartSeriesShard(shardFile, shardEntries);
                    shardsWritten++;
                }
                catch (final IOException ex)
                {
                    LOG.warn("Failed to write chart series shard '{}'", shardFile, ex);
                    writeFailed = true;
                    break;
                }
                shardIdx++;
                shardEntries.setLength(0);
                entriesInShard = 0;
            }

            if (entriesInShard > 0)
            {
                shardEntries.append(',');
            }
            shardEntries.append(entryBuf);
            entriesInShard++;

            final String relShardPath = "charts/" + CHART_SERIES_SHARD_DIR + "/" + subDirName + "-" + shardIdx + ".js";
            index.shardByKey.put(key, relShardPath);
            index.sparkByKey.put(key, spark);

            filesToDelete.add(jsonFile);
            final File legacyJsFile = new File(subDir, baseName + ".js");
            if (legacyJsFile.isFile())
            {
                filesToDelete.add(legacyJsFile);
            }
        }

        if (!writeFailed && entriesInShard > 0)
        {
            final File shardFile = new File(seriesDir, subDirName + "-" + shardIdx + ".js");
            try
            {
                writeChartSeriesShard(shardFile, shardEntries);
                shardsWritten++;
            }
            catch (final IOException ex)
            {
                LOG.warn("Failed to write chart series shard '{}'", shardFile, ex);
                writeFailed = true;
            }
        }

        if (!writeFailed && shardsWritten > 0)
        {
            // Clean up any stale higher-numbered shards from previous runs
            final Pattern shardPattern = Pattern.compile("^" + Pattern.quote(subDirName) + "-(\\d+)\\.js$");
            final File[] allSectionShards = seriesDir.listFiles((dir, name) -> shardPattern.matcher(name).matches());
            if (allSectionShards != null)
            {
                for (final File f : allSectionShards)
                {
                    final Matcher m = shardPattern.matcher(f.getName());
                    if (m.matches() && Integer.parseInt(m.group(1)) >= shardsWritten)
                    {
                        FileUtils.deleteQuietly(f);
                    }
                }
            }

            // Delete loose per-chart .json (and any legacy per-chart .js) files now safely packed into shards
            for (final File f : filesToDelete)
            {
                FileUtils.deleteQuietly(f);
            }
        }
    }

    private static boolean hasGeneratedCharts(final File reportDir)
    {
        return hasGeneratedChartsInDir(new File(reportDir, "charts"));
    }

    private static boolean hasGeneratedChartsInDir(final File dir)
    {
        if (dir == null || !dir.isDirectory())
        {
            return false;
        }
        try (Stream<Path> walk = Files.walk(dir.toPath(), 3, FileVisitOption.FOLLOW_LINKS))
        {
            return walk.filter(Files::isRegularFile).anyMatch(p -> {
                final String fileName = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return !fileName.equals("placeholder.webp")
                       && (fileName.endsWith(".webp") || fileName.endsWith(".json") || fileName.endsWith(".js"));
            });
        }
        catch (final IOException e)
        {
            return false;
        }
    }

    static Map<String, Double> parsePercentilesMap(final Element pctsEl)
    {
        final Map<String, Double> map = new LinkedHashMap<>();
        if (pctsEl != null)
        {
            for (final Element child : childElements(pctsEl))
            {
                final String key = child.getTagName();
                final String val = child.getTextContent();
                if (key != null && !key.isEmpty() && val != null && !val.trim().isEmpty())
                {
                    map.put(key, Double.valueOf(parseDoubleSafe(val, 0.0)));
                }
            }
        }
        return map;
    }

    static List<String> splitLabels(final String rawLabels)
    {
        if (StringUtils.isBlank(rawLabels))
        {
            return Collections.emptyList();
        }
        return Arrays.asList(StringUtils.split(rawLabels.trim()));
    }

    static String extractCommentHeadline(final List<String> comments)
    {
        if (comments == null || comments.isEmpty())
        {
            return "";
        }
        for (final String raw : comments)
        {
            if (raw == null)
            {
                continue;
            }
            final Matcher m = COMMENT_NAME_PATTERN.matcher(raw);
            if (m.find())
            {
                final String stripped = unescapeHtmlEntities(HTML_TAG_PATTERN.matcher(m.group(1)).replaceAll("")).trim();
                if (!stripped.isEmpty())
                {
                    return stripped;
                }
            }
            final Matcher xtcMatcher = COMMENT_XTC_HEADING_PATTERN.matcher(raw);
            if (xtcMatcher.find())
            {
                final String stripped = unescapeHtmlEntities(HTML_TAG_PATTERN.matcher(xtcMatcher.group(1)).replaceAll("")).trim();
                if (!stripped.isEmpty())
                {
                    return stripped;
                }
            }
        }
        return "";
    }

    static String unescapeHtmlEntities(final String input)
    {
        if (input == null || input.indexOf('&') < 0)
        {
            return input == null ? "" : input;
        }
        final Matcher m = HTML_ENTITY_PATTERN.matcher(input);
        final StringBuilder sb = new StringBuilder(input.length());
        while (m.find())
        {
            final String entity = m.group(1);
            String replacement = null;
            if (entity.startsWith("#x") || entity.startsWith("#X"))
            {
                try
                {
                    final int cp = Integer.parseInt(entity.substring(2), 16);
                    if (Character.isValidCodePoint(cp))
                    {
                        replacement = new String(Character.toChars(cp));
                    }
                }
                catch (final NumberFormatException ignored)
                {
                }
            }
            else if (entity.startsWith("#"))
            {
                try
                {
                    final int cp = Integer.parseInt(entity.substring(1), 10);
                    if (Character.isValidCodePoint(cp))
                    {
                        replacement = new String(Character.toChars(cp));
                    }
                }
                catch (final NumberFormatException ignored)
                {
                }
            }
            else
            {
                switch (entity)
                {
                    case "amp":
                        replacement = "&";
                        break;
                    case "lt":
                        replacement = "<";
                        break;
                    case "gt":
                        replacement = ">";
                        break;
                    case "quot":
                        replacement = "\"";
                        break;
                    case "apos":
                        replacement = "'";
                        break;
                    case "nbsp":
                        replacement = " ";
                        break;
                    case "mdash":
                        replacement = "\u2014";
                        break;
                    case "ndash":
                        replacement = "\u2013";
                        break;
                    case "le":
                        replacement = "\u2264";
                        break;
                    case "ge":
                        replacement = "\u2265";
                        break;
                    default:
                        break;
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement != null ? replacement : m.group(0)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String extractExceptionClass(final String trace, final String message)
    {
        if (StringUtils.isNotBlank(trace))
        {
            final String firstLine = trace.trim().split("\\R", 2)[0].trim();
            final int colon = firstLine.indexOf(':');
            if (colon > 0)
            {
                return firstLine.substring(0, colon).trim();
            }
            if (!firstLine.isEmpty())
            {
                return firstLine;
            }
        }
        return StringUtils.isNotBlank(message) ? "Error" : "—";
    }

    static long parseTimestampMs(final String tsStr)
    {
        if (StringUtils.isBlank(tsStr))
        {
            return 0L;
        }
        try
        {
            return ZonedDateTime.parse(tsStr.trim(), XLT_DATE_FMT).toInstant().toEpochMilli();
        }
        catch (final Exception e)
        {
            return 0L;
        }
    }

    static String formatDurationHms(final long durationSec)
    {
        final long s = Math.max(0L, durationSec);
        final long h = s / 3600L;
        final long m = (s % 3600L) / 60L;
        final long rem = s % 60L;
        return String.format(Locale.US, "%02d:%02d:%02d", Long.valueOf(h), Long.valueOf(m), Long.valueOf(rem));
    }

    private static String formatThinkTime(final long think, final long dev)
    {
        if (think == 0L && dev == 0L)
        {
            return "0 ms";
        }
        if (dev > 0L)
        {
            return String.format(Locale.US, "%,d...%,d ms", Long.valueOf(Math.max(0L, think - dev)), Long.valueOf(think + dev));
        }
        return String.format(Locale.US, "%,d ms", Long.valueOf(think));
    }

    private static Long tryParsePlainCount(final String s)
    {
        if (StringUtils.isBlank(s))
        {
            return Long.valueOf(0L);
        }
        final String cleaned = s.replace(",", "").trim();
        try
        {
            return Long.valueOf(Long.parseLong(cleaned));
        }
        catch (final NumberFormatException e)
        {
            return null;
        }
    }

    private static long extractPeakNumber(final String expr)
    {
        if (StringUtils.isBlank(expr))
        {
            return 0L;
        }
        long maxVal = 0L;
        // Strip commas between digits (e.g. "1...5,250" -> "1...5250") before scanning integers
        final String normalized = expr.replaceAll("(?<=\\d),(?=\\d{3}\\b)", "");
        final Matcher m = Pattern.compile("\\d+").matcher(normalized);
        while (m.find())
        {
            final long v = parseLongSafe(m.group(), 0L);
            if (v > maxVal)
            {
                maxVal = v;
            }
        }
        return maxVal;
    }

    private static int countNonAggregate(final Map<String, Object> bundle)
    {
        final Object raw = bundle.get("items");
        if (!(raw instanceof List<?> list))
        {
            return 0;
        }
        int cnt = 0;
        for (final Object o : list)
        {
            if (o instanceof Map<?, ?> m && !Boolean.TRUE.equals(m.get("isAggregate")))
            {
                cnt++;
            }
        }
        return cnt;
    }

    private static int listSize(final Object raw)
    {
        return raw instanceof List<?> list ? list.size() : 0;
    }

    private static int countExternalArtifacts(final Map<String, Object> externalBundle)
    {
        final Object raw = externalBundle.get("sections");
        if (!(raw instanceof List<?> secs))
        {
            return 0;
        }
        int total = 0;
        for (final Object s : secs)
        {
            if (s instanceof Map<?, ?> m)
            {
                total += listSize(m.get("charts")) + listSize(m.get("tables"));
            }
        }
        return total > 0 ? total : secs.size();
    }

    private static long resolveTotalEventsCount(final Element summaryEl, final Map<String, Object> eventsBundle)
    {
        final Element sumTx = firstChildElement(summaryEl, "transactions");
        final long txEvents = childLong(sumTx, "events", -1L);
        if (txEvents >= 0L)
        {
            return txEvents;
        }
        long sum = 0L;
        final Object raw = eventsBundle.get("items");
        if (raw instanceof List<?> list)
        {
            for (final Object o : list)
            {
                if (o instanceof Map<?, ?> m && m.get("totalCount") instanceof Number n)
                {
                    sum += n.longValue();
                }
            }
        }
        return sum;
    }

    static Element firstChildElement(final Element parent, final String tagName)
    {
        if (parent == null)
        {
            return null;
        }
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
        {
            if (n.getNodeType() == Node.ELEMENT_NODE && tagName.equals(n.getNodeName()))
            {
                return (Element) n;
            }
        }
        return null;
    }

    static List<Element> childElements(final Element parent)
    {
        if (parent == null)
        {
            return Collections.emptyList();
        }
        final List<Element> list = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
        {
            if (n.getNodeType() == Node.ELEMENT_NODE)
            {
                list.add((Element) n);
            }
        }
        return list;
    }

    static List<Element> childElements(final Element parent, final String tagName)
    {
        if (parent == null)
        {
            return Collections.emptyList();
        }
        final List<Element> list = new ArrayList<>();
        final NodeList nl = parent.getChildNodes();
        for (int i = 0, len = nl.getLength(); i < len; i++)
        {
            final Node n = nl.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE && tagName.equals(n.getNodeName()))
            {
                list.add((Element) n);
            }
        }
        return list;
    }

    static Map<String, String> parseRating(final Element ratingEl)
    {
        if (ratingEl == null)
        {
            return null;
        }
        final String score = childText(ratingEl, "score", "").trim();
        final String summary = childText(ratingEl, "summary", "").trim();
        final String evaluation = childText(ratingEl, "evaluation", "").trim();
        if (StringUtils.isAllBlank(score, summary, evaluation))
        {
            return null;
        }
        final Map<String, String> map = new LinkedHashMap<>(3);
        if (!score.isEmpty())
        {
            map.put("score", score);
        }
        if (!summary.isEmpty())
        {
            map.put("summary", summary);
        }
        if (!evaluation.isEmpty())
        {
            map.put("evaluation", evaluation);
        }
        return map;
    }

    static List<String> readStringList(final Element parent, final String itemTag)
    {
        if (parent == null)
        {
            return Collections.emptyList();
        }
        final List<String> out = new ArrayList<>();
        for (final Element el : childElements(parent, itemTag))
        {
            final String txt = el.getTextContent();
            if (txt != null)
            {
                out.add(txt);
            }
        }
        return out;
    }

    static String childText(final Element parent, final String tagName, final String defaultVal)
    {
        final Element el = firstChildElement(parent, tagName);
        if (el == null)
        {
            return defaultVal;
        }
        final String txt = el.getTextContent();
        return txt != null ? txt : defaultVal;
    }

    static long childLong(final Element parent, final String tagName, final long defaultVal)
    {
        final String s = childText(parent, tagName, null);
        return parseLongSafe(s, defaultVal);
    }

    static double childDouble(final Element parent, final String tagName, final double defaultVal)
    {
        final String s = childText(parent, tagName, null);
        return parseDoubleSafe(s, defaultVal);
    }

    static long parseLongSafe(final String s, final long defaultVal)
    {
        if (StringUtils.isBlank(s))
        {
            return defaultVal;
        }
        try
        {
            return Long.parseLong(s.trim());
        }
        catch (final NumberFormatException e)
        {
            try
            {
                return Math.round(Double.parseDouble(s.trim()));
            }
            catch (final NumberFormatException ex)
            {
                return defaultVal;
            }
        }
    }

    static double parseDoubleSafe(final String s, final double defaultVal)
    {
        if (StringUtils.isBlank(s))
        {
            return defaultVal;
        }
        try
        {
            final double d = Double.parseDouble(s.trim());
            return Double.isFinite(d) ? d : defaultVal;
        }
        catch (final NumberFormatException e)
        {
            return defaultVal;
        }
    }

    static String nonBlankOrDefault(final String candidate, final String fallback)
    {
        return StringUtils.isNotBlank(candidate) ? candidate : (fallback != null ? fallback : "");
    }

    private static double round1(final double val)
    {
        return Math.round(val * 10.0) / 10.0;
    }

    private static final class LoadProfileParsed
    {
        final List<Map<String, Object>> items;

        final Map<String, Object> totals;

        LoadProfileParsed(final List<Map<String, Object>> items, final Map<String, Object> totals)
        {
            this.items = items;
            this.totals = totals;
        }
    }

    private static final class RuleDefInfo
    {
        String id;

        String name;

        String description;

        boolean enabled = true;

        boolean failsTest;

        int maxPoints;

        final List<String> conditions = new ArrayList<>();

        final List<String> selectors = new ArrayList<>();
    }

    private static final class ScorecardParsed
    {
        final Map<String, Object> summary;

        final Map<String, Object> fullBundle;

        ScorecardParsed(final Map<String, Object> summary, final Map<String, Object> fullBundle)
        {
            this.summary = summary;
            this.fullBundle = fullBundle;
        }
    }
}