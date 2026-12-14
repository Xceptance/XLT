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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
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

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.filefilter.FileFilterUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xceptance.common.util.ProductInformation;
import com.xceptance.xlt.common.XltConstants;

/**
 * Unified generator for modern client-rendered comparison (2-run diff) and trend (N-run progression) HTML/JS reports.
 * <p>
 * Builds report bundles directly from N source {@code testreport.xml} documents, preserving full details such as
 * labels, configured percentiles, errors, events, network breakdowns, and configurations.
 */
public class ModernComparisonReportGenerator
{
    private static final Logger LOG = LoggerFactory.getLogger(ModernComparisonReportGenerator.class);

    private static final DateTimeFormatter DATE_TO_STRING_FMT = DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss zzz yyyy", Locale.US);

    private static final Pattern HTTP_METHOD_TOKEN_PATTERN = Pattern.compile(
        "(?:^|\\s)\\[(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS|TRACE|CONNECT)\\](?=\\s|\\[\\d+\\]|$)");

    private static final Pattern COMMENT_BLOCK_BREAK_PATTERN = Pattern.compile("</?(?:p|div|li|br|h[1-6])[^>]*>",
                                                                       Pattern.CASE_INSENSITIVE);

    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("</?[a-zA-Z!][^>]*>");

    private static final List<String> SUMMARY_TIERS = List.of("transactions", "actions", "requests", "customTimers", "pageLoadTimings");

    private static final String AGGREGATE_ITEM_KEY = "\u0000__aggregate__";

    private static final List<String> WEB_VITAL_METRICS = List.of("lcp", "cls", "inp", "fcp", "fid", "ttfb");

    private static final List<String> SHARED_JS_ASSETS = List.of("theme.js", "page-loader.js", "report-utils.js", "table-copy-markdown.js",
                                                                 "echarts-6.0.0.min.js");

    private static final List<String> MODERN_COMPARISON_HTML_FILES = List.of(
        "index.html", "transactions.html", "actions.html", "requests.html",
        "network.html", "errors.html", "events.html", "configuration.html",
        "custom-timers.html", "custom-values.html", "page-load-timings.html", "web-vitals.html");

    private static final List<String> MODERN_ONLY_JS_FILES = List.of(
        "report-meta.js", "theme.js", "page-loader.js", "report-utils.js", "table-copy-markdown.js",
        "echarts-6.0.0.min.js", "comparison-nav.js", "comparison-dynamic-chart.js", "comparison-overview.js",
        "comparison-pages.js", "comparison-workbench.js");

    private static final List<String> DIFF_CHART_SERIES_SECTIONS = List.of(
        "transactions", "actions", "requests", "custom", "pageLoadTimings");

    private static final String COMPARISON_SERIES_BATCH_PREFIX =
        "window.__xltRegisterComparisonSeriesBatch&&window.__xltRegisterComparisonSeriesBatch(";

    private static final String COMPARISON_SERIES_BATCH_SUFFIX = ");\n";

    private final ModernReportGenerator reportHelper = new ModernReportGenerator();

    private final ObjectMapper compactMapper = createCompactMapper();

    private final JsonFactory jsonFactory = compactMapper.getFactory();

    /**
     * Input descriptor for a single test run when generating a comparison or trend report directly from source reports.
     */
    public static final class RunInput
    {
        private final String reportName;

        private final File reportDir;

        private final Document testReportDoc;

        private final File scorecardFile;

        public RunInput(final String reportName, final File reportDir, final Document testReportDoc)
        {
            this(reportName, reportDir, testReportDoc,
                 reportDir != null ? new File(reportDir, XltConstants.SCORECARD_REPORT_XML_FILENAME) : null);
        }

        public RunInput(final String reportName, final File reportDir, final Document testReportDoc, final File scorecardFile)
        {
            this.reportName = reportName;
            this.reportDir = reportDir;
            this.testReportDoc = testReportDoc;
            this.scorecardFile = scorecardFile;
        }

        public String getReportName()
        {
            return reportName;
        }

        public File getReportDir()
        {
            return reportDir;
        }

        public Document getTestReportDoc()
        {
            return testReportDoc;
        }

        public File getScorecardFile()
        {
            return scorecardFile;
        }
    }

    /**
     * Configurable comparison thresholds emitted into {@code window.XLT_META.thresholds} to govern highlighting and
     * regression/improvement classification in modern difference and trend reports.
     */
    public static final class ComparisonThresholds
    {
        public static final double DEFAULT_RUNTIME_RELATIVE_PERCENTAGE = 5.0;

        public static final long DEFAULT_RUNTIME_MIN_ABS_MS = 10L;

        public static final long DEFAULT_RUNTIME_FORCE_ABS_MS = 0L;

        public static final double DEFAULT_ERRORS_RELATIVE_PERCENTAGE = 0.0;

        public static final int DEFAULT_ERRORS_MIN_ABS = 1;

        private static final ComparisonThresholds DEFAULTS = new ComparisonThresholds(
            DEFAULT_RUNTIME_RELATIVE_PERCENTAGE, DEFAULT_RUNTIME_MIN_ABS_MS, DEFAULT_RUNTIME_FORCE_ABS_MS,
            DEFAULT_ERRORS_RELATIVE_PERCENTAGE, DEFAULT_ERRORS_MIN_ABS);

        private final double runtimeRelativePercentage;

        private final long runtimeMinAbsMs;

        private final long runtimeForceAbsMs;

        private final double errorsRelativePercentage;

        private final int errorsMinAbs;

        public ComparisonThresholds(final double runtimeRelativePercentage, final long runtimeMinAbsMs, final long runtimeForceAbsMs,
                                    final double errorsRelativePercentage, final int errorsMinAbs)
        {
            if (!Double.isFinite(runtimeRelativePercentage) || runtimeRelativePercentage < 0.0)
            {
                throw new IllegalArgumentException("Comparison threshold 'runtime.relativePercentage' must be a finite number >= 0 (was "
                                                   + runtimeRelativePercentage + ")");
            }
            if (runtimeMinAbsMs < 0L)
            {
                throw new IllegalArgumentException("Comparison threshold 'runtime.minAbsMs' must be >= 0 (was "
                                                   + runtimeMinAbsMs + ")");
            }
            if (runtimeForceAbsMs < 0L)
            {
                throw new IllegalArgumentException("Comparison threshold 'runtime.forceAbsMs' must be >= 0 (was "
                                                   + runtimeForceAbsMs + ")");
            }
            if (!Double.isFinite(errorsRelativePercentage) || errorsRelativePercentage < 0.0)
            {
                throw new IllegalArgumentException("Comparison threshold 'errors.relativePercentage' must be a finite number >= 0 (was "
                                                   + errorsRelativePercentage + ")");
            }
            if (errorsMinAbs < 0)
            {
                throw new IllegalArgumentException("Comparison threshold 'errors.minAbs' must be >= 0 (was "
                                                   + errorsMinAbs + ")");
            }
            this.runtimeRelativePercentage = runtimeRelativePercentage;
            this.runtimeMinAbsMs = runtimeMinAbsMs;
            this.runtimeForceAbsMs = runtimeForceAbsMs;
            this.errorsRelativePercentage = errorsRelativePercentage;
            this.errorsMinAbs = errorsMinAbs;
        }

        public static ComparisonThresholds defaults()
        {
            return DEFAULTS;
        }

        public double getRuntimeRelativePercentage()
        {
            return runtimeRelativePercentage;
        }

        public long getRuntimeMinAbsMs()
        {
            return runtimeMinAbsMs;
        }

        public long getRuntimeForceAbsMs()
        {
            return runtimeForceAbsMs;
        }

        public double getErrorsRelativePercentage()
        {
            return errorsRelativePercentage;
        }

        public int getErrorsMinAbs()
        {
            return errorsMinAbs;
        }

        public Map<String, Object> toMetaMap()
        {
            final Map<String, Object> map = new LinkedHashMap<>(5);
            map.put("runtimeRelativePercentage", Double.valueOf(runtimeRelativePercentage));
            map.put("runtimeMinAbsMs", Long.valueOf(runtimeMinAbsMs));
            map.put("runtimeForceAbsMs", Long.valueOf(runtimeForceAbsMs));
            map.put("errorsRelativePercentage", Double.valueOf(errorsRelativePercentage));
            map.put("errorsMinAbs", Integer.valueOf(errorsMinAbs));
            return map;
        }
    }

    /**
     * Parses a CLI flag value for {@code -linkToReports} (accepting {@code yes}/{@code true} or {@code no}/{@code false},
     * case-insensitively).
     *
     * @param value
     *            raw command-line option value
     * @return parsed boolean flag
     * @throws IllegalArgumentException
     *             if {@code value} is blank or not a recognized boolean token
     */
    public static boolean parseLinkToReportsOptionValue(final String value)
    {
        final String trimmed = StringUtils.trimToEmpty(value);
        if ("yes".equalsIgnoreCase(trimmed) || "true".equalsIgnoreCase(trimmed))
        {
            return true;
        }
        if ("no".equalsIgnoreCase(trimmed) || "false".equalsIgnoreCase(trimmed))
        {
            return false;
        }
        throw new IllegalArgumentException("Invalid value for '-" + XltConstants.COMMANDLINE_OPTION_LINK_TO_REPORTS
                                           + "': '" + value + "' (expected 'yes' or 'no')");
    }

    /**
     * Generates a complete modern comparison or trend report from N parsed single-run {@code testreport.xml} documents,
     * copies static templates, and emits all {@code js/*.js} bundles. Relative links to source single-run reports are
     * disabled by default.
     *
     * @param reportKind
     *            {@code "diff"} or {@code "trend"}
     * @param projectName
     *            resolved project name (may be blank)
     * @param runInputs
     *            ordered run inputs (index {@code 0..N-1})
     * @param configDir
     *            XLT {@code config/} directory containing {@code testreport-modern/} and {@code comparison-modern/}
     * @param outputDir
     *            target comparison/trend report output directory
     * @throws IOException
     *             if writing files or copying templates fails
     */
    public void generateFromTestReports(
        final String reportKind, final String projectName, final List<RunInput> runInputs,
        final File configDir, final File outputDir) throws IOException
    {
        generateFromTestReports(reportKind, projectName, runInputs, configDir, outputDir, false);
    }

    /**
     * Generates a complete modern comparison or trend report from N parsed single-run {@code testreport.xml} documents,
     * copies static templates, and emits all {@code js/*.js} bundles.
     *
     * @param reportKind
     *            {@code "diff"} or {@code "trend"}
     * @param projectName
     *            resolved project name (may be blank)
     * @param runInputs
     *            ordered run inputs (index {@code 0..N-1})
     * @param configDir
     *            XLT {@code config/} directory containing {@code testreport-modern/} and {@code comparison-modern/}
     * @param outputDir
     *            target comparison/trend report output directory
     * @param linkToReports
     *            whether to emit relative {@code reportHref} links to each source single-run report on disk
     * @throws IOException
     *             if writing files or copying templates fails
     */
    public void generateFromTestReports(
        final String reportKind, final String projectName, final List<RunInput> runInputs,
        final File configDir, final File outputDir, final boolean linkToReports) throws IOException
    {
        generateFromTestReports(reportKind, projectName, runInputs, configDir, outputDir, linkToReports,
                                ComparisonThresholds.defaults());
    }

    /**
     * Generates a complete modern comparison or trend report from N parsed single-run {@code testreport.xml} documents,
     * copies static templates, and emits all {@code js/*.js} bundles with explicit comparison thresholds.
     *
     * @param reportKind
     *            {@code "diff"} or {@code "trend"}
     * @param projectName
     *            resolved project name (may be blank)
     * @param runInputs
     *            ordered run inputs (index {@code 0..N-1})
     * @param configDir
     *            XLT {@code config/} directory containing {@code testreport-modern/} and {@code comparison-modern/}
     * @param outputDir
     *            target comparison/trend report output directory
     * @param linkToReports
     *            whether to emit relative {@code reportHref} links to each source single-run report on disk
     * @param thresholds
     *            comparison thresholds emitted into {@code report-meta.js} (defaults used when {@code null})
     * @throws IOException
     *             if writing files or copying templates fails
     */
    public void generateFromTestReports(
        final String reportKind, final String projectName, final List<RunInput> runInputs,
        final File configDir, final File outputDir, final boolean linkToReports,
        final ComparisonThresholds thresholds) throws IOException
    {
        FileUtils.forceMkdir(outputDir);
        final ComparisonModel model = buildModelFromTestReports(reportKind, projectName, runInputs, outputDir);
        copyTemplateResources(configDir, outputDir);
        writeBundlesFromModel(model, outputDir, linkToReports, thresholds);
    }

    /**
     * Copies shared base static assets from {@code config/testreport-modern/} and comparison templates/scripts from
     * {@code config/comparison-modern/} into {@code outputDir}, avoiding duplicated static libraries in the repository.
     *
     * @param configDir
     *            XLT {@code config/} directory
     * @param outputDir
     *            target report directory
     * @throws IOException
     *             if any required template directory or asset is missing or copy fails
     */
    public void copyTemplateResources(final File configDir, final File outputDir) throws IOException
    {
        if (configDir == null || !configDir.isDirectory())
        {
            throw new FileNotFoundException("Config directory not found: " + configDir);
        }

        final File sharedTemplateDir = new File(configDir, XltConstants.MODERN_REPORT_RESOURCES_PATH);
        if (!sharedTemplateDir.isDirectory())
        {
            throw new FileNotFoundException("Modern report template directory not found: " + sharedTemplateDir);
        }

        final File comparisonTemplateDir = new File(configDir, XltConstants.MODERN_COMPARISON_RESOURCES_PATH);
        if (!comparisonTemplateDir.isDirectory())
        {
            throw new FileNotFoundException("Modern comparison template directory not found: " + comparisonTemplateDir);
        }

        FileUtils.forceMkdir(outputDir);
        final File dstCssDir = new File(outputDir, "css");
        final File dstJsDir = new File(outputDir, "js");
        FileUtils.forceMkdir(dstCssDir);
        FileUtils.forceMkdir(dstJsDir);

        final var svnFilter = FileFilterUtils.makeSVNAware(null);

        final File srcFonts = new File(sharedTemplateDir, "fonts");
        if (srcFonts.isDirectory())
        {
            FileUtils.copyDirectory(srcFonts, new File(outputDir, "fonts"), svnFilter, false);
        }

        final File srcImages = new File(sharedTemplateDir, "images");
        if (srcImages.isDirectory())
        {
            FileUtils.copyDirectory(srcImages, new File(outputDir, "images"), svnFilter, false);
        }

        final File srcBaseCss = new File(new File(sharedTemplateDir, "css"), "style.css");
        if (srcBaseCss.isFile())
        {
            FileUtils.copyFile(srcBaseCss, new File(dstCssDir, "style.css"), false);
        }

        final File srcSharedJsDir = new File(sharedTemplateDir, "js");
        for (final String jsName : SHARED_JS_ASSETS)
        {
            final File srcJs = new File(srcSharedJsDir, jsName);
            if (srcJs.isFile())
            {
                FileUtils.copyFile(srcJs, new File(dstJsDir, jsName), false);
            }
        }

        FileUtils.copyDirectory(comparisonTemplateDir, outputDir, svnFilter, false);
    }

    /**
     * Removes modern comparison report artifacts from {@code outputDir} when regenerating a classic XSLT diff or trend
     * report into a directory that previously held a modern comparison report.
     *
     * @param outputDir
     *            target diff or trend report directory
     * @param classicOutputFileNames
     *            HTML file names configured for the classic XSLT transformation (preserved/overwritten by XSLT)
     */
    public static void cleanStaleModernArtifacts(final File outputDir, final Collection<String> classicOutputFileNames)
    {
        if (outputDir == null || !outputDir.isDirectory())
        {
            return;
        }

        FileUtils.deleteQuietly(new File(outputDir, "comparison-runs.json.gz"));

        final File jsDir = new File(outputDir, "js");
        if (jsDir.isDirectory())
        {
            for (final String modernJs : MODERN_ONLY_JS_FILES)
            {
                FileUtils.deleteQuietly(new File(jsDir, modernJs));
            }
            final File[] dataBundles = jsDir.listFiles((dir, name) -> name.endsWith("-data.js"));
            if (dataBundles != null)
            {
                for (final File f : dataBundles)
                {
                    FileUtils.deleteQuietly(f);
                }
            }
        }

        final File cssDir = new File(outputDir, "css");
        if (cssDir.isDirectory())
        {
            FileUtils.deleteQuietly(new File(cssDir, "comparison.css"));
            FileUtils.deleteQuietly(new File(cssDir, "style.css"));
        }

        FileUtils.deleteQuietly(new File(outputDir, "fonts"));

        final File chartsDir = new File(outputDir, "charts");
        FileUtils.deleteQuietly(new File(chartsDir, ModernReportGenerator.CHART_SERIES_SHARD_DIR));
        if (chartsDir.isDirectory())
        {
            final String[] remaining = chartsDir.list();
            if (remaining != null && remaining.length == 0)
            {
                FileUtils.deleteQuietly(chartsDir);
            }
        }

        for (final String htmlName : MODERN_COMPARISON_HTML_FILES)
        {
            if (classicOutputFileNames == null || !classicOutputFileNames.contains(htmlName))
            {
                FileUtils.deleteQuietly(new File(outputDir, htmlName));
            }
        }
    }

    // =========================================================================
    // Model Builders (TestReports / Diff XML / Trend XML)
    // =========================================================================

    private ComparisonModel buildModelFromTestReports(
        final String reportKind, final String projectName, final List<RunInput> runInputs,
        final File outputDir)
    {
        final int runCount = runInputs.size();
        final ProductInformation prodInfo = ProductInformation.getProductInformation();

        String resolvedProdName = prodInfo.getProductName();
        String resolvedProdVersion = prodInfo.getVersion();
        String resolvedProdUrl = prodInfo.getProductURL() != null ? prodInfo.getProductURL().toString() : "";
        String resolvedProjectName = StringUtils.trimToEmpty(projectName);

        final Set<String> percentileSet = new LinkedHashSet<>();

        // Collectors keyed by item name / signature
        final Map<String, ItemAccumulator> txMap = new LinkedHashMap<>();
        final Map<String, ItemAccumulator> actMap = new LinkedHashMap<>();
        final Map<String, ItemAccumulator> reqMap = new LinkedHashMap<>();
        final Map<String, ItemAccumulator> ctMap = new LinkedHashMap<>();
        final Map<String, ItemAccumulator> cvMap = new LinkedHashMap<>();
        final Map<String, ItemAccumulator> pltMap = new LinkedHashMap<>();
        final Map<String, ItemAccumulator> wvMap = new LinkedHashMap<>();

        final Map<String, ErrorAccumulator> errorsMap = new LinkedHashMap<>();
        final Map<String, EventAccumulator> eventsMap = new LinkedHashMap<>();
        final Map<String, NetworkAccumulator> codesMap = new LinkedHashMap<>();
        final Map<String, NetworkAccumulator> methodsMap = new LinkedHashMap<>();
        final Map<String, NetworkAccumulator> typesMap = new LinkedHashMap<>();
        final Map<String, NetworkAccumulator> hostsMap = new LinkedHashMap<>();
        final Map<String, LoadProfileAccumulator> loadProfileMap = new LinkedHashMap<>();
        final Map<String, PropertyAccumulator> propertiesMap = new LinkedHashMap<>();

        final boolean isDiff = !"trend".equalsIgnoreCase(reportKind);
        final List<Map<String, Object>> runsMeta = new ArrayList<>(runCount);
        final List<Map<String, Object>> overviewTimeSeries = isDiff ? new ArrayList<>(runCount) : Collections.emptyList();
        final List<Map<String, String>> perRunSeriesShards = isDiff ? new ArrayList<>(runCount) : Collections.emptyList();

        File diffSeriesDir = null;
        if (isDiff && outputDir != null)
        {
            diffSeriesDir = new File(new File(outputDir, "charts"), ModernReportGenerator.CHART_SERIES_SHARD_DIR);
            cleanStaleDiffSeriesShards(diffSeriesDir);
        }

        for (int runIdx = 0; runIdx < runCount; runIdx++)
        {
            final RunInput input = runInputs.get(runIdx);
            final Document doc = input.getTestReportDoc();
            final Element root = doc.getDocumentElement();
            final Element generalEl = ModernReportGenerator.firstChildElement(root, "general");
            final Element summaryEl = ModernReportGenerator.firstChildElement(root, "summary");
            final Element configEl = ModernReportGenerator.firstChildElement(root, "configuration");
            final Element trCfgEl = ModernReportGenerator.firstChildElement(root, "testReportConfig");

            if (isDiff)
            {
                overviewTimeSeries.add(parseSummaryTimeSeries(summaryEl));
                perRunSeriesShards.add(bundleDiffRunSeriesShards(runIdx, input.getReportDir(), diffSeriesDir));
            }

            if (runIdx == runCount - 1)
            {
                final Element verEl = ModernReportGenerator.firstChildElement(configEl, "version");
                resolvedProdName = ModernReportGenerator.nonBlankOrDefault(
                    ModernReportGenerator.childText(verEl, "productName", null), resolvedProdName);
                resolvedProdVersion = ModernReportGenerator.nonBlankOrDefault(
                    ModernReportGenerator.childText(verEl, "version", null), resolvedProdVersion);
                resolvedProdUrl = ModernReportGenerator.nonBlankOrDefault(
                    ModernReportGenerator.childText(verEl, "productURL", null), resolvedProdUrl);
            }

            final String runProject = ModernReportGenerator.childText(configEl, "projectName", "").trim();
            if (resolvedProjectName.isEmpty() && !runProject.isEmpty())
            {
                resolvedProjectName = runProject;
            }

            final String startTimeStr = ModernReportGenerator.childText(generalEl, "startTime", "").trim();
            final String endTimeStr = ModernReportGenerator.childText(generalEl, "endTime", "").trim();
            final long durationSec = ModernReportGenerator.childLong(generalEl, "duration", 0L);
            final long startTimeMs = parseFlexibleTimestampMs(startTimeStr);
            final long endTimeMs = parseFlexibleTimestampMs(endTimeStr);
            final long effDurationSec = durationSec > 0 ? durationSec
                : (startTimeMs > 0L && endTimeMs > startTimeMs ? (endTimeMs - startTimeMs) / 1000L : 0L);

            final List<String> comments = ModernReportGenerator.readStringList(
                ModernReportGenerator.firstChildElement(configEl, "comments"), "string");

            // Configured percentiles
            final Element pctCfgEl = ModernReportGenerator.firstChildElement(trCfgEl, "runtimePercentiles");
            for (final String p : ModernReportGenerator.readStringList(pctCfgEl, "string"))
            {
                final String norm = normalizePercentileKey(p);
                if (!norm.isEmpty())
                {
                    percentileSet.add(norm);
                }
            }

            // Summary tiers
            final Map<String, Map<String, Object>> summaryMap = new LinkedHashMap<>();
            collectSummaryTierFromTestReport(summaryEl, "transactions", "All Transactions", false, false, txMap, summaryMap, runIdx, runCount, percentileSet);
            collectSummaryTierFromTestReport(summaryEl, "actions", "All Actions", true, false, actMap, summaryMap, runIdx, runCount, percentileSet);
            collectSummaryTierFromTestReport(summaryEl, "requests", "All Requests", false, true, reqMap, summaryMap, runIdx, runCount, percentileSet);
            collectSummaryTierFromTestReport(summaryEl, "customTimers", "All Custom Timers", false, false, ctMap, summaryMap, runIdx, runCount, percentileSet);
            collectSummaryTierFromTestReport(summaryEl, "pageLoadTimings", "All Page Load Timings", false, false, pltMap, summaryMap, runIdx, runCount, percentileSet);

            // Timer item sections
            collectTimerSectionFromTestReport(
                ModernReportGenerator.firstChildElement(root, "transactions"), "transaction",
                false, false, txMap, runIdx, runCount, percentileSet);
            collectTimerSectionFromTestReport(
                ModernReportGenerator.firstChildElement(root, "actions"), "action",
                true, false, actMap, runIdx, runCount, percentileSet);
            collectTimerSectionFromTestReport(
                ModernReportGenerator.firstChildElement(root, "requests"), "request",
                false, true, reqMap, runIdx, runCount, percentileSet);
            collectTimerSectionFromTestReport(
                ModernReportGenerator.firstChildElement(root, "customTimers"), "customTimer",
                false, false, ctMap, runIdx, runCount, percentileSet);
            collectTimerSectionFromTestReport(
                ModernReportGenerator.firstChildElement(root, "pageLoadTimings"), "pageLoadTiming",
                false, false, pltMap, runIdx, runCount, percentileSet);
            collectCustomValuesFromTestReport(
                ModernReportGenerator.firstChildElement(root, "customValues"),
                cvMap, runIdx, runCount, percentileSet);
            collectWebVitalsFromTestReport(
                ModernReportGenerator.firstChildElement(root, "webVitalsList"),
                wvMap, runIdx, runCount);

            // Errors
            final Element errorsEl = ModernReportGenerator.firstChildElement(root, "errors");
            if (errorsEl != null)
            {
                for (final Element errEl : ModernReportGenerator.childElements(errorsEl, "error"))
                {
                    final long cnt = ModernReportGenerator.childLong(errEl, "count", 0L);
                    final String tc = ModernReportGenerator.childText(errEl, "testCaseName", "");
                    final String act = ModernReportGenerator.childText(errEl, "actionName", "");
                    final String req = ModernReportGenerator.childText(errEl, "requestName", "");
                    final String msg = ModernReportGenerator.childText(errEl, "message", "");
                    final String trace = ModernReportGenerator.childText(errEl, "trace", "");
                    final String sig = tc + "\0" + act + "\0" + req + "\0" + msg;
                    final ErrorAccumulator acc = errorsMap.computeIfAbsent(
                        sig, k -> new ErrorAccumulator(sig, tc, act, req, msg, trace, runCount));
                    acc.counts[runIdx] += cnt;
                    if (StringUtils.isBlank(acc.traceSample) && StringUtils.isNotBlank(trace))
                    {
                        acc.traceSample = trace;
                    }
                }
            }

            // Events
            final Element eventsEl = ModernReportGenerator.firstChildElement(root, "events");
            if (eventsEl != null)
            {
                for (final Element evEl : ModernReportGenerator.childElements(eventsEl, "event"))
                {
                    final String name = ModernReportGenerator.childText(evEl, "name", "");
                    final String tc = ModernReportGenerator.childText(evEl, "testCaseName", "");
                    final long cnt = ModernReportGenerator.childLong(evEl, "totalCount", 0L);
                    final List<String> msgs = new ArrayList<>();
                    final Element msgsEl = ModernReportGenerator.firstChildElement(evEl, "messages");
                    if (msgsEl != null)
                    {
                        for (final Element mEl : ModernReportGenerator.childElements(msgsEl, "message"))
                        {
                            final String info = ModernReportGenerator.childText(mEl, "info", "").trim();
                            if (!info.isEmpty() && msgs.size() < 5)
                            {
                                msgs.add(info);
                            }
                        }
                    }
                    final String sig = tc + "\0" + name;
                    final EventAccumulator acc = eventsMap.computeIfAbsent(
                        sig, k -> new EventAccumulator(sig, tc, name, runCount));
                    acc.counts[runIdx] += cnt;
                    for (final String m : msgs)
                    {
                        if (acc.sampleMessages.size() < 5)
                        {
                            acc.sampleMessages.add(m);
                        }
                    }
                }
            }

            // Network
            collectNetworkList(ModernReportGenerator.firstChildElement(root, "responseCodes"), "responseCode", "code", "statusText",
                               codesMap, runIdx, runCount);
            collectNetworkList(ModernReportGenerator.firstChildElement(root, "requestMethods"), "requestMethod", "method", null,
                               methodsMap, runIdx, runCount);
            collectNetworkList(ModernReportGenerator.firstChildElement(root, "contentTypes"), "contentType", "contentType", null,
                               typesMap, runIdx, runCount);
            collectNetworkList(ModernReportGenerator.firstChildElement(root, "hosts"), "host", "name", null,
                               hostsMap, runIdx, runCount);

            // Load Profile & Properties
            final Element lpEl = ModernReportGenerator.firstChildElement(configEl, "loadProfile");
            final Long configuredUsers = collectLoadProfile(lpEl, loadProfileMap, runIdx, runCount);

            String xtcLoadTestName = "";
            final Element propsEl = ModernReportGenerator.firstChildElement(configEl, "properties");
            if (propsEl != null)
            {
                for (final Element propEl : ModernReportGenerator.childElements(propsEl, "property"))
                {
                    final String pName = propEl.getAttribute("name");
                    final String pVal = propEl.getAttribute("value");
                    if (StringUtils.isNotEmpty(pName))
                    {
                        propertiesMap.computeIfAbsent(pName, k -> new PropertyAccumulator(pName, runCount)).values.set(runIdx, pVal);
                        if ("com.xceptance.xtc.loadtest.name".equals(pName) && StringUtils.isNotBlank(pVal))
                        {
                            xtcLoadTestName = pVal.trim();
                        }
                    }
                }
            }

            final String runDisplayName = StringUtils.isNotBlank(input.getReportName())
                ? input.getReportName().trim()
                : (!xtcLoadTestName.isEmpty() ? xtcLoadTestName : ("Run " + (runIdx + 1)));

            final Element maxUsersEl = ModernReportGenerator.firstChildElement(generalEl, "maxConcurrentUsers");
            final Long maxConcurrentUsers = maxUsersEl != null && StringUtils.isNotBlank(maxUsersEl.getTextContent())
                ? Long.valueOf(ModernReportGenerator.parseLongSafe(maxUsersEl.getTextContent(), 0L))
                : null;

            final Map<String, Object> runMeta = buildRunMeta(
                runIdx, runDisplayName, xtcLoadTestName,
                startTimeStr, endTimeStr, startTimeMs, effDurationSec,
                Long.valueOf(ModernReportGenerator.childLong(generalEl, "bytesSent", 0L)),
                Long.valueOf(ModernReportGenerator.childLong(generalEl, "bytesReceived", 0L)),
                Long.valueOf(ModernReportGenerator.childLong(generalEl, "hits", 0L)),
                comments,
                computeRelativeReportHref(outputDir, input.getReportDir()),
                reportHelper.parseScorecardSummary(input.getScorecardFile()),
                configuredUsers,
                maxConcurrentUsers,
                summaryMap);
            runsMeta.add(runMeta);
        }

        final List<String> orderedPercentiles = sortPercentilesNumerically(percentileSet);

        boolean hasEntityTimeSeries = false;
        if (isDiff)
        {
            hasEntityTimeSeries |= attachSeriesShards(txMap, "transactions", perRunSeriesShards);
            hasEntityTimeSeries |= attachSeriesShards(actMap, "actions", perRunSeriesShards);
            hasEntityTimeSeries |= attachSeriesShards(reqMap, "requests", perRunSeriesShards);
            hasEntityTimeSeries |= attachSeriesShards(ctMap, "custom", perRunSeriesShards);
            hasEntityTimeSeries |= attachSeriesShards(pltMap, "pageLoadTimings", perRunSeriesShards);
        }

        boolean hasOverviewTimeSeries = false;
        for (final Map<String, Object> ts : overviewTimeSeries)
        {
            if (ts != null)
            {
                hasOverviewTimeSeries = true;
                break;
            }
        }

        final Map<String, Boolean> capabilities = new LinkedHashMap<>();
        capabilities.put("hasErrors", Boolean.TRUE);
        capabilities.put("hasEvents", Boolean.TRUE);
        capabilities.put("hasNetwork", Boolean.TRUE);
        capabilities.put("hasConfiguration", Boolean.TRUE);
        capabilities.put("hasCounts", Boolean.TRUE);
        capabilities.put("hasPercentiles", Boolean.valueOf(!orderedPercentiles.isEmpty()));
        capabilities.put("hasNetworkDetails", Boolean.TRUE);
        capabilities.put("hasTimeSeries", Boolean.valueOf(isDiff && (hasOverviewTimeSeries || hasEntityTimeSeries)));

        final ComparisonModel model = assembleComparisonModel(
            reportKind, resolvedProdName, resolvedProdVersion, resolvedProdUrl, resolvedProjectName,
            runsMeta, orderedPercentiles, capabilities,
            txMap, actMap, reqMap, ctMap, cvMap, pltMap, wvMap,
            errorsMap, eventsMap, codesMap, methodsMap, typesMap, hostsMap,
            loadProfileMap, propertiesMap);
        if (hasOverviewTimeSeries)
        {
            model.overviewTimeSeries = overviewTimeSeries;
        }
        return model;
    }

    // =========================================================================
    // TestReport Section Collectors
    // =========================================================================

    private void collectSummaryTierFromTestReport(
        final Element summaryEl, final String tierTag, final String fallbackAggName,
        final boolean includeApdex, final boolean isRequests,
        final Map<String, ItemAccumulator> itemMap, final Map<String, Map<String, Object>> summaryMap,
        final int runIdx, final int runCount, final Set<String> percentileSet)
    {
        final Element tierEl = ModernReportGenerator.firstChildElement(summaryEl, tierTag);
        if (tierEl == null)
        {
            summaryMap.put(tierTag, Collections.emptyMap());
            return;
        }
        final Map<String, Object> runMetrics = parseTestReportTimerMetrics(tierEl, includeApdex, isRequests, null, null);
        collectPercentileKeys(runMetrics.get("percentiles"), percentileSet);
        summaryMap.put(tierTag, runMetrics);

        final String name = ModernReportGenerator.nonBlankOrDefault(
            ModernReportGenerator.childText(tierEl, "name", fallbackAggName), fallbackAggName);
        final ItemAccumulator acc = itemMap.computeIfAbsent(AGGREGATE_ITEM_KEY, k -> new ItemAccumulator(name, true, runCount));
        acc.runs.set(runIdx, runMetrics);
    }

    private void collectTimerSectionFromTestReport(
        final Element sectionEl, final String itemTag,
        final boolean includeApdex, final boolean isRequests,
        final Map<String, ItemAccumulator> itemMap, final int runIdx, final int runCount,
        final Set<String> percentileSet)
    {
        if (sectionEl == null)
        {
            return;
        }
        for (final Element el : ModernReportGenerator.childElements(sectionEl, itemTag))
        {
            final String name = ModernReportGenerator.childText(el, "name", "").trim();
            if (name.isEmpty())
            {
                continue;
            }
            final ItemAccumulator acc = itemMap.computeIfAbsent(name, k -> new ItemAccumulator(name, false, runCount));
            acc.labels.addAll(ModernReportGenerator.splitLabels(ModernReportGenerator.childText(el, "labels", null)));
            if (isRequests && acc.method.isEmpty())
            {
                acc.method = extractHttpMethodFromName(name);
            }
            final Map<String, Object> runMetrics = parseTestReportTimerMetrics(el, includeApdex, isRequests, acc.sampleUrls, null);
            collectPercentileKeys(runMetrics.get("percentiles"), percentileSet);
            acc.runs.set(runIdx, runMetrics);
        }
    }

    private void collectCustomValuesFromTestReport(
        final Element cvRootEl, final Map<String, ItemAccumulator> cvMap,
        final int runIdx, final int runCount, final Set<String> percentileSet)
    {
        if (cvRootEl == null)
        {
            return;
        }
        for (final Element el : ModernReportGenerator.childElements(cvRootEl, "customValue"))
        {
            final String name = ModernReportGenerator.childText(el, "name", "").trim();
            if (name.isEmpty())
            {
                continue;
            }
            final ItemAccumulator acc = cvMap.computeIfAbsent(name, k -> new ItemAccumulator(name, false, runCount));
            acc.labels.addAll(ModernReportGenerator.splitLabels(ModernReportGenerator.childText(el, "labels", null)));
            final String desc = ModernReportGenerator.childText(el, "description", "").trim();
            if (acc.description.isEmpty() && !desc.isEmpty())
            {
                acc.description = desc;
            }
            final Map<String, Object> m = parseTestReportTimerMetrics(el, false, false, null, null);
            collectPercentileKeys(m.get("percentiles"), percentileSet);
            acc.runs.set(runIdx, m);
        }
    }

    private void collectWebVitalsFromTestReport(
        final Element wvRootEl, final Map<String, ItemAccumulator> wvMap, final int runIdx, final int runCount)
    {
        if (wvRootEl == null)
        {
            return;
        }
        for (final Element wvEl : ModernReportGenerator.childElements(wvRootEl, "webVitals"))
        {
            final String name = ModernReportGenerator.childText(wvEl, "name", "").trim();
            if (name.isEmpty())
            {
                continue;
            }
            final Map<String, Object> entry = new LinkedHashMap<>();
            for (final String metric : WEB_VITAL_METRICS)
            {
                final Element mEl = ModernReportGenerator.firstChildElement(wvEl, metric);
                if (mEl != null)
                {
                    final Double score = parseNullableDouble(ModernReportGenerator.childText(mEl, "score", null));
                    if (score != null)
                    {
                        entry.put(metric, score);
                    }
                }
            }
            if (!entry.isEmpty())
            {
                wvMap.computeIfAbsent(name, k -> new ItemAccumulator(name, false, runCount)).runs.set(runIdx, entry);
            }
        }
    }

    private Map<String, Object> parseTestReportTimerMetrics(
        final Element el, final boolean includeApdex, final boolean isRequests,
        final Set<String> sampleUrlsOut, final Void unused)
    {
        final Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", Long.valueOf(ModernReportGenerator.childLong(el, "count", 0L)));
        m.put("rate", Double.valueOf(ModernReportGenerator.childDouble(el, "countPerSecond", 0.0)));
        m.put("cpm", Double.valueOf(ModernReportGenerator.childDouble(el, "countPerMinute", 0.0)));
        m.put("cph", Double.valueOf(ModernReportGenerator.childDouble(el, "countPerHour", 0.0)));
        m.put("cpd", Double.valueOf(ModernReportGenerator.childDouble(el, "countPerDay", 0.0)));
        m.put("errors", Long.valueOf(ModernReportGenerator.childLong(el, "errors", 0L)));
        m.put("errPct", Double.valueOf(ModernReportGenerator.childDouble(el, "errorPercentage", 0.0)));

        final Element evEl = ModernReportGenerator.firstChildElement(el, "events");
        if (evEl != null)
        {
            m.put("events", Long.valueOf(ModernReportGenerator.parseLongSafe(evEl.getTextContent(), 0L)));
        }

        m.put("mean", Double.valueOf(ModernReportGenerator.childDouble(el, "mean", 0.0)));
        m.put("min", Double.valueOf(ModernReportGenerator.childDouble(el, "min", 0.0)));
        m.put("max", Double.valueOf(ModernReportGenerator.childDouble(el, "max", 0.0)));
        final Element medianEl = ModernReportGenerator.firstChildElement(el, "median");
        if (medianEl != null)
        {
            final Double medianVal = parseNullableDouble(medianEl.getTextContent());
            if (medianVal != null)
            {
                m.put("median", medianVal);
            }
        }

        final Double stdDev = parseNullableDouble(ModernReportGenerator.childText(el, "standardDeviation", null));
        m.put("dev", stdDev != null ? stdDev : Double.valueOf(ModernReportGenerator.childDouble(el, "deviation", 0.0)));

        final Map<String, Double> pcts = ModernReportGenerator.parsePercentilesMap(
            ModernReportGenerator.firstChildElement(el, "percentiles"));
        if (!pcts.isEmpty())
        {
            m.put("percentiles", pcts);
        }

        if (includeApdex)
        {
            final Element apdexEl = ModernReportGenerator.firstChildElement(el, "apdex");
            if (apdexEl != null)
            {
                final Double val = parseNullableDouble(ModernReportGenerator.childText(apdexEl, "value", null));
                if (val != null)
                {
                    m.put("apdex", val);
                }
            }
        }

        if (isRequests)
        {
            final Element urlsEl = ModernReportGenerator.firstChildElement(el, "urls");
            if (urlsEl != null)
            {
                final Double distUrls = parseNullableDouble(ModernReportGenerator.childText(urlsEl, "total", null));
                if (distUrls != null)
                {
                    m.put("distinctUrls", Long.valueOf(distUrls.longValue()));
                }
                if (sampleUrlsOut != null)
                {
                    for (final String url : ModernReportGenerator.readStringList(
                        ModernReportGenerator.firstChildElement(urlsEl, "list"), "string"))
                    {
                        if (StringUtils.isNotBlank(url) && sampleUrlsOut.size() < 3)
                        {
                            sampleUrlsOut.add(url.trim());
                        }
                    }
                }
            }
            putByteStatsFromElement(m, ModernReportGenerator.firstChildElement(el, "bytesSent"), "sent");
            putByteStatsFromElement(m, ModernReportGenerator.firstChildElement(el, "bytesReceived"), "recv");
            putSubMeanFromElement(m, ModernReportGenerator.firstChildElement(el, "dnsTime"), "dns");
            putSubMeanFromElement(m, ModernReportGenerator.firstChildElement(el, "connectTime"), "conn");
            putSubMeanFromElement(m, ModernReportGenerator.firstChildElement(el, "sendTime"), "send");
            putSubMeanFromElement(m, ModernReportGenerator.firstChildElement(el, "serverBusyTime"), "busy");
            putSubMeanFromElement(m, ModernReportGenerator.firstChildElement(el, "receiveTime"), "recv");
            putSubMeanFromElement(m, ModernReportGenerator.firstChildElement(el, "timeToFirstBytes"), "ttfb");
            putSubMeanFromElement(m, ModernReportGenerator.firstChildElement(el, "timeToLastBytes"), "ttlb");
        }
        return m;
    }

    private static void putByteStatsFromElement(final Map<String, Object> target, final Element el, final String prefix)
    {
        if (el == null)
        {
            return;
        }
        target.put(prefix + "Mean", Double.valueOf(ModernReportGenerator.childDouble(el, "mean", 0.0)));
        target.put(prefix + "Rate", Double.valueOf(ModernReportGenerator.childDouble(el, "countPerSecond", 0.0)));
        target.put(prefix + "Total", Long.valueOf(ModernReportGenerator.childLong(el, "totalCount", 0L)));
    }

    private static void putSubMeanFromElement(final Map<String, Object> target, final Element el, final String key)
    {
        if (el != null)
        {
            target.put(key, Double.valueOf(ModernReportGenerator.childDouble(el, "mean", 0.0)));
        }
    }

    // =========================================================================
    // Diff Report Self-Contained Time-Series Bundling
    // =========================================================================

    private static Map<String, Object> parseSummaryTimeSeries(final Element summaryEl)
    {
        final Element tsEl = ModernReportGenerator.firstChildElement(summaryEl, "timeSeries");
        if (tsEl == null)
        {
            return null;
        }
        final Element rowsEl = ModernReportGenerator.firstChildElement(tsEl, "rows");
        if (rowsEl == null)
        {
            return null;
        }
        final List<Element> rowEls = ModernReportGenerator.childElements(rowsEl, "row");
        if (rowEls.isEmpty())
        {
            return null;
        }

        final int interval = (int) ModernReportGenerator.childLong(tsEl, "interval", 0L);
        final List<List<Number>> rows = new ArrayList<>(rowEls.size());
        boolean hasConcurrentUsers = false;
        for (final Element rowEl : rowEls)
        {
            final long elapsed = ModernReportGenerator.childLong(rowEl, "elapsed", 0L);
            final long txMean = ModernReportGenerator.childLong(rowEl, "transactionMean", 0L);
            final double txCps = ModernReportGenerator.childDouble(rowEl, "transactionCountPerSecond", 0.0);
            final double txErrPs = ModernReportGenerator.childDouble(rowEl, "transactionErrorsPerSecond", 0.0);
            final long actMean = ModernReportGenerator.childLong(rowEl, "actionMean", 0L);
            final double actCps = ModernReportGenerator.childDouble(rowEl, "actionCountPerSecond", 0.0);
            final double actErrPs = ModernReportGenerator.childDouble(rowEl, "actionErrorsPerSecond", 0.0);
            final long reqMean = ModernReportGenerator.childLong(rowEl, "requestMean", 0L);
            final double reqCps = ModernReportGenerator.childDouble(rowEl, "requestCountPerSecond", 0.0);
            final double reqErrPs = ModernReportGenerator.childDouble(rowEl, "requestErrorsPerSecond", 0.0);

            final Element cuEl = ModernReportGenerator.firstChildElement(rowEl, "concurrentUsers");
            if (cuEl != null && StringUtils.isNotBlank(cuEl.getTextContent()))
            {
                hasConcurrentUsers = true;
                final long cu = ModernReportGenerator.parseLongSafe(cuEl.getTextContent(), 0L);
                rows.add(List.of(
                    Long.valueOf(elapsed),
                    Long.valueOf(txMean), Double.valueOf(txCps), Double.valueOf(txErrPs),
                    Long.valueOf(actMean), Double.valueOf(actCps), Double.valueOf(actErrPs),
                    Long.valueOf(reqMean), Double.valueOf(reqCps), Double.valueOf(reqErrPs),
                    Long.valueOf(cu)));
            }
            else
            {
                rows.add(List.of(
                    Long.valueOf(elapsed),
                    Long.valueOf(txMean), Double.valueOf(txCps), Double.valueOf(txErrPs),
                    Long.valueOf(actMean), Double.valueOf(actCps), Double.valueOf(actErrPs),
                    Long.valueOf(reqMean), Double.valueOf(reqCps), Double.valueOf(reqErrPs)));
            }
        }

        final Map<String, Object> out = new LinkedHashMap<>(3);
        out.put("interval", Integer.valueOf(interval));
        if (hasConcurrentUsers)
        {
            out.put("hasConcurrentUsers", Boolean.TRUE);
        }
        out.put("rows", rows);
        return out;
    }

    private static void cleanStaleDiffSeriesShards(final File diffSeriesDir)
    {
        if (diffSeriesDir == null || !diffSeriesDir.isDirectory())
        {
            return;
        }
        final File[] stale = diffSeriesDir.listFiles((dir, name) -> name.startsWith("r") && name.endsWith(".js"));
        if (stale != null)
        {
            for (final File f : stale)
            {
                FileUtils.deleteQuietly(f);
            }
        }
    }

    private Map<String, String> bundleDiffRunSeriesShards(
        final int runIdx, final File sourceReportDir, final File diffSeriesDir)
    {
        if (sourceReportDir == null || diffSeriesDir == null)
        {
            return Collections.emptyMap();
        }
        final File sourceChartsDir = new File(sourceReportDir, "charts");
        if (!sourceChartsDir.isDirectory())
        {
            return Collections.emptyMap();
        }

        final File sourceSeriesDir = new File(sourceChartsDir, ModernReportGenerator.CHART_SERIES_SHARD_DIR);
        final Map<String, String> keyToShard = new HashMap<>();

        for (final String section : DIFF_CHART_SERIES_SECTIONS)
        {
            final Pattern shardPattern = Pattern.compile("^" + Pattern.quote(section) + "-(\\d+)\\.js$");
            final File[] existingShards = sourceSeriesDir.isDirectory()
                ? sourceSeriesDir.listFiles((dir, name) -> shardPattern.matcher(name).matches())
                : null;

            if (existingShards != null && existingShards.length > 0)
            {
                Arrays.sort(existingShards, Comparator.comparingInt(f -> {
                    final Matcher m = shardPattern.matcher(f.getName());
                    return m.matches() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
                }));
                copyExistingRunSectionShards(runIdx, section, existingShards, diffSeriesDir, keyToShard);
            }
            else
            {
                final File subDir = new File(sourceChartsDir, section);
                final File[] looseJsonFiles = subDir.isDirectory()
                    ? subDir.listFiles((dir, name) -> name.endsWith(".json"))
                    : null;
                if (looseJsonFiles != null && looseJsonFiles.length > 0)
                {
                    Arrays.sort(looseJsonFiles, Comparator.comparing(File::getName));
                    packLooseJsonRunSectionShards(runIdx, section, looseJsonFiles, diffSeriesDir, keyToShard);
                }
            }
        }
        return keyToShard;
    }

    private void copyExistingRunSectionShards(
        final int runIdx, final String section, final File[] sourceShards,
        final File diffSeriesDir, final Map<String, String> keyToShard)
    {
        int outShardIdx = 0;
        for (final File srcShard : sourceShards)
        {
            if (!srcShard.isFile())
            {
                continue;
            }
            try
            {
                final String content = Files.readString(srcShard.toPath(), StandardCharsets.UTF_8);
                final int objStart = content.indexOf('{');
                final int objEnd = content.lastIndexOf('}');
                if (objStart < 0 || objEnd <= objStart)
                {
                    continue;
                }
                final String jsonObj = content.substring(objStart, objEnd + 1);
                final List<String> keys = extractTopLevelJsonKeys(jsonObj);
                if (keys.isEmpty())
                {
                    continue;
                }

                FileUtils.forceMkdir(diffSeriesDir);
                final String outFileName = "r" + runIdx + "-" + section + "-" + outShardIdx + ".js";
                final File outFile = new File(diffSeriesDir, outFileName);
                writeComparisonSeriesShard(outFile, runIdx, jsonObj);
                final String relPath = "charts/" + ModernReportGenerator.CHART_SERIES_SHARD_DIR + "/" + outFileName;
                for (final String k : keys)
                {
                    keyToShard.put(k, relPath);
                }
                outShardIdx++;
            }
            catch (final Exception ex)
            {
                LOG.debug("Skipping unreadable source chart series shard '{}': {}", srcShard, ex.getMessage());
            }
        }
    }

    private void packLooseJsonRunSectionShards(
        final int runIdx, final String section, final File[] jsonFiles,
        final File diffSeriesDir, final Map<String, String> keyToShard)
    {
        final StringBuilder shardEntries = new StringBuilder();
        final List<String> currentShardKeys = new ArrayList<>();
        int shardIdx = 0;
        final int maxBytes = ModernReportGenerator.DEFAULT_CHART_SERIES_SHARD_MAX_BYTES;
        final int overhead = COMPARISON_SERIES_BATCH_PREFIX.length() + COMPARISON_SERIES_BATCH_SUFFIX.length() + 12;

        for (final File jsonFile : jsonFiles)
        {
            if (!jsonFile.isFile())
            {
                continue;
            }
            final String fileName = jsonFile.getName();
            final String baseName = fileName.substring(0, fileName.length() - ".json".length());
            final ModernReportGenerator.ParsedSeries parsed = reportHelper.parseRawSeriesJson(jsonFile);
            if (parsed == null || parsed.count <= 0)
            {
                continue;
            }

            final String key = ModernReportGenerator.chartSeriesKey(section, baseName);
            final StringBuilder entryBuf = new StringBuilder(key.length() + Math.max(16, parsed.count * 24));
            entryBuf.append('"').append(ModernReportGenerator.escapeJsString(key)).append("\":");
            ModernReportGenerator.encodeCompactSeriesPayload(parsed, entryBuf);

            if (!currentShardKeys.isEmpty() && (overhead + shardEntries.length() + 1 + entryBuf.length()) > maxBytes)
            {
                if (!flushDiffSeriesShard(diffSeriesDir, runIdx, section, shardIdx, shardEntries, currentShardKeys, keyToShard))
                {
                    return;
                }
                shardIdx++;
                shardEntries.setLength(0);
                currentShardKeys.clear();
            }

            if (!currentShardKeys.isEmpty())
            {
                shardEntries.append(',');
            }
            shardEntries.append(entryBuf);
            currentShardKeys.add(key);
        }

        if (!currentShardKeys.isEmpty())
        {
            flushDiffSeriesShard(diffSeriesDir, runIdx, section, shardIdx, shardEntries, currentShardKeys, keyToShard);
        }
    }

    private boolean flushDiffSeriesShard(
        final File diffSeriesDir, final int runIdx, final String section, final int shardIdx,
        final StringBuilder shardEntries, final List<String> shardKeys, final Map<String, String> keyToShard)
    {
        try
        {
            FileUtils.forceMkdir(diffSeriesDir);
            final String outFileName = "r" + runIdx + "-" + section + "-" + shardIdx + ".js";
            final File outFile = new File(diffSeriesDir, outFileName);
            final StringBuilder objBody = new StringBuilder(shardEntries.length() + 2);
            objBody.append('{').append(shardEntries).append('}');
            writeComparisonSeriesShard(outFile, runIdx, objBody);
            final String relPath = "charts/" + ModernReportGenerator.CHART_SERIES_SHARD_DIR + "/" + outFileName;
            for (final String k : shardKeys)
            {
                keyToShard.put(k, relPath);
            }
            return true;
        }
        catch (final IOException ex)
        {
            LOG.warn("Failed to write comparison chart series shard for run {} section '{}'", runIdx, section, ex);
            return false;
        }
    }

    private List<String> extractTopLevelJsonKeys(final String jsonObj) throws IOException
    {
        final List<String> keys = new ArrayList<>();
        try (JsonParser parser = jsonFactory.createParser(jsonObj))
        {
            if (parser.nextToken() != JsonToken.START_OBJECT)
            {
                return keys;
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
                keys.add(key);
                if (valTok.isStructStart())
                {
                    parser.skipChildren();
                }
            }
        }
        return keys;
    }

    private static void writeComparisonSeriesShard(final File shardFile, final int runIdx, final CharSequence jsonObjectBody)
        throws IOException
    {
        final StringBuilder out = new StringBuilder(
            COMPARISON_SERIES_BATCH_PREFIX.length() + jsonObjectBody.length() + COMPARISON_SERIES_BATCH_SUFFIX.length() + 12);
        out.append(COMPARISON_SERIES_BATCH_PREFIX)
           .append(runIdx)
           .append(',')
           .append(jsonObjectBody)
           .append(COMPARISON_SERIES_BATCH_SUFFIX);
        Files.writeString(shardFile.toPath(), out, StandardCharsets.UTF_8);
    }

    private static boolean attachSeriesShards(
        final Map<String, ItemAccumulator> itemMap, final String sectionDir,
        final List<Map<String, String>> perRunSeriesShards)
    {
        boolean anyAttached = false;
        for (final ItemAccumulator acc : itemMap.values())
        {
            final String chartBase = com.xceptance.common.io.FileUtils.convertIllegalCharsInFileName(acc.name);
            final String key = ModernReportGenerator.chartSeriesKey(sectionDir, chartBase);
            boolean itemHasSeries = false;
            for (int runIdx = 0; runIdx < perRunSeriesShards.size() && runIdx < acc.runs.size(); runIdx++)
            {
                final Map<String, Object> runMetrics = acc.runs.get(runIdx);
                if (runMetrics == null)
                {
                    continue;
                }
                final String shardPath = perRunSeriesShards.get(runIdx).get(key);
                if (shardPath != null)
                {
                    runMetrics.put("seriesShard", shardPath);
                    itemHasSeries = true;
                }
            }
            if (itemHasSeries)
            {
                acc.seriesKey = key;
                anyAttached = true;
            }
        }
        return anyAttached;
    }

    // =========================================================================
    // Shared Accumulator Helpers (Network / Config / Metadata)
    // =========================================================================

    private static void collectNetworkList(
        final Element rootListEl, final String itemTag, final String keyTag, final String labelTag,
        final Map<String, NetworkAccumulator> accMap, final int runIdx, final int runCount)
    {
        if (rootListEl == null)
        {
            return;
        }
        for (final Element el : ModernReportGenerator.childElements(rootListEl, itemTag))
        {
            String key = ModernReportGenerator.childText(el, keyTag, "").trim();
            if ("contentType".equals(itemTag) && key.isEmpty())
            {
                key = "(empty / unspecified)";
            }
            if (key.isEmpty())
            {
                continue;
            }
            final String label = labelTag != null ? ModernReportGenerator.childText(el, labelTag, "").trim() : "";
            final long cnt = ModernReportGenerator.childLong(el, "count", 0L);
            final String accKey = key;
            final NetworkAccumulator acc = accMap.computeIfAbsent(accKey, k -> new NetworkAccumulator(accKey, label, runCount));
            if (acc.label.isEmpty() && !label.isEmpty())
            {
                acc.label = label;
            }
            acc.counts[runIdx] += cnt;
        }
    }

    private static Long collectLoadProfile(
        final Element lpEl, final Map<String, LoadProfileAccumulator> lpMap, final int runIdx, final int runCount)
    {
        if (lpEl == null)
        {
            return null;
        }
        final List<Element> testCases = ModernReportGenerator.childElements(lpEl, "testCase");
        if (testCases.isEmpty())
        {
            return null;
        }

        long totalUsers = 0L;
        for (final Element tcEl : testCases)
        {
            final String userName = ModernReportGenerator.childText(tcEl, "userName", "").trim();
            final String className = ModernReportGenerator.childText(tcEl, "testCaseClassName", "").trim();
            final String name = !userName.isEmpty() ? userName : className;
            if (name.isEmpty())
            {
                continue;
            }
            final String usersStr = ModernReportGenerator.childText(tcEl, "numberOfUsers", "0").trim();
            final String itersStr = ModernReportGenerator.childText(tcEl, "numberOfIterations", "0").trim();
            final String arrivalStr = ModernReportGenerator.childText(tcEl, "arrivalRate", "0").trim();
            final long initialDelay = ModernReportGenerator.childLong(tcEl, "initialDelay", 0L);
            final long warmUp = ModernReportGenerator.childLong(tcEl, "warmUpPeriod", 0L);
            final long rampUp = ModernReportGenerator.childLong(tcEl, "rampUpPeriod", 0L);
            final long measurement = ModernReportGenerator.childLong(tcEl, "measurementPeriod", 0L);
            final long shutdown = ModernReportGenerator.childLong(tcEl, "shutdownPeriod", 0L);
            final long thinkTime = ModernReportGenerator.childLong(tcEl, "actionThinkTime", 0L);
            final long thinkDev = ModernReportGenerator.childLong(tcEl, "actionThinkTimeDeviation", 0L);

            totalUsers += extractUsersCount(usersStr);

            final Map<String, Object> tcMap = new LinkedHashMap<>();
            tcMap.put("users", usersStr);
            tcMap.put("iterations", itersStr);
            tcMap.put("arrivalRate", arrivalStr);
            tcMap.put("initialDelay", Long.valueOf(initialDelay));
            tcMap.put("warmUp", Long.valueOf(warmUp));
            tcMap.put("rampUp", Long.valueOf(rampUp));
            tcMap.put("measurement", Long.valueOf(measurement));
            tcMap.put("shutdown", Long.valueOf(shutdown));
            tcMap.put("thinkTime", Long.valueOf(thinkTime));
            tcMap.put("thinkTimeDev", Long.valueOf(thinkDev));

            final String key = name + "|" + className;
            lpMap.computeIfAbsent(key, k -> new LoadProfileAccumulator(name, className, runCount)).runs.set(runIdx, tcMap);
        }
        return Long.valueOf(totalUsers);
    }

    private static Map<String, Object> buildRunMeta(
        final int idx, final String name, final String testName,
        final String startTime, final String endTime, final long startTimeMs, final long durationSec,
        final Long bytesSent, final Long bytesReceived, final Long hits,
        final List<String> comments, final String reportHref, final Map<String, Object> scorecardSummary,
        final Long configuredUsers, final Long maxConcurrentUsers, final Map<String, Map<String, Object>> summaryMap)
    {
        final String headline = ModernReportGenerator.extractCommentHeadline(comments);
        final String plainComment = extractPlainCommentBody(comments, headline);

        final Map<String, Object> run = new LinkedHashMap<>();
        run.put("idx", Integer.valueOf(idx));
        run.put("id", name);
        run.put("name", name);
        run.put("testName", testName != null ? testName : "");
        run.put("startTime", startTime);
        run.put("endTime", endTime);
        run.put("startTimeMs", Long.valueOf(startTimeMs));
        run.put("durationSec", Long.valueOf(durationSec));
        run.put("durationDisplay", durationSec > 0 ? ModernReportGenerator.formatDurationHms(durationSec) : "");
        run.put("bytesSent", bytesSent);
        run.put("bytesReceived", bytesReceived);
        run.put("hits", hits);
        run.put("comments", comments);
        run.put("commentHeadline", headline);
        run.put("commentPlain", plainComment);
        run.put("reportHref", reportHref);
        run.put("scorecard", scorecardSummary);
        run.put("configuredUsers", configuredUsers);
        run.put("maxConcurrentUsers", maxConcurrentUsers);
        run.put("summary", summaryMap);
        return run;
    }

    // =========================================================================
    // Assemble ComparisonModel & Serialize Bundles
    // =========================================================================

    private ComparisonModel assembleComparisonModel(
        final String reportKind, final String productName, final String productVersion,
        final String productUrl, final String projectName,
        final List<Map<String, Object>> runsMeta, final List<String> runtimePercentiles,
        final Map<String, Boolean> capabilities,
        final Map<String, ItemAccumulator> txMap, final Map<String, ItemAccumulator> actMap,
        final Map<String, ItemAccumulator> reqMap, final Map<String, ItemAccumulator> ctMap,
        final Map<String, ItemAccumulator> cvMap, final Map<String, ItemAccumulator> pltMap,
        final Map<String, ItemAccumulator> wvMap,
        final Map<String, ErrorAccumulator> errorsMap, final Map<String, EventAccumulator> eventsMap,
        final Map<String, NetworkAccumulator> codesMap, final Map<String, NetworkAccumulator> methodsMap,
        final Map<String, NetworkAccumulator> typesMap, final Map<String, NetworkAccumulator> hostsMap,
        final Map<String, LoadProfileAccumulator> loadProfileMap, final Map<String, PropertyAccumulator> propertiesMap)
    {
        final ComparisonModel model = new ComparisonModel();
        model.reportKind = "trend".equalsIgnoreCase(reportKind) ? "trend" : "diff";
        model.productName = productName;
        model.productVersion = productVersion;
        model.productUrl = productUrl;
        model.projectName = projectName;
        model.runs = runsMeta;
        model.runtimePercentiles = runtimePercentiles;
        model.capabilities = capabilities;

        model.transactions = finalizeItems(txMap.values(), false);
        model.actions = finalizeItems(actMap.values(), false);
        model.requests = finalizeItems(reqMap.values(), true);
        model.customTimers = finalizeItems(ctMap.values(), false);
        model.customValues = finalizeItems(cvMap.values(), false);
        model.pageLoadTimings = finalizeItems(pltMap.values(), false);
        model.webVitals = finalizeItems(wvMap.values(), false);

        model.errors = finalizeErrors(errorsMap.values());
        model.events = finalizeEvents(eventsMap.values());

        model.network = new LinkedHashMap<>();
        model.network.put("responseCodes", finalizeNetwork(codesMap.values(), "code", "statusText", true));
        model.network.put("methods", finalizeNetwork(methodsMap.values(), "method", null, false));
        model.network.put("contentTypes", finalizeNetwork(typesMap.values(), "contentType", null, false));
        model.network.put("hosts", finalizeNetwork(hostsMap.values(), "name", null, false));

        model.configuration = new LinkedHashMap<>();
        model.configuration.put("loadProfiles", finalizeLoadProfiles(loadProfileMap.values()));
        model.configuration.put("properties", finalizeProperties(propertiesMap.values()));

        model.counts = new LinkedHashMap<>();
        model.counts.put("transactions", Integer.valueOf(countNonAggregate(model.transactions)));
        model.counts.put("actions", Integer.valueOf(countNonAggregate(model.actions)));
        model.counts.put("requests", Integer.valueOf(countNonAggregate(model.requests)));
        model.counts.put("customTimers", Integer.valueOf(countNonAggregate(model.customTimers)));
        model.counts.put("customValues", Integer.valueOf(model.customValues.size()));
        model.counts.put("pageLoadTimings", Integer.valueOf(countNonAggregate(model.pageLoadTimings)));
        model.counts.put("webVitals", Integer.valueOf(model.webVitals.size()));
        model.counts.put("errors", Integer.valueOf(model.errors.size()));
        model.counts.put("events", Integer.valueOf(model.events.size()));
        model.counts.put("properties", Integer.valueOf(propertiesMap.size()));
        model.counts.put("hosts", Integer.valueOf(hostsMap.size()));
        model.counts.put("responseCodes", Integer.valueOf(codesMap.size()));

        return model;
    }

    private void writeBundlesFromModel(final ComparisonModel model, final File outputDir, final boolean linkToReports,
                                       final ComparisonThresholds thresholds) throws IOException
    {
        final File jsDir = new File(outputDir, "js");
        FileUtils.forceMkdir(jsDir);

        final ComparisonThresholds effectiveThresholds = thresholds != null ? thresholds : ComparisonThresholds.defaults();
        final int runCount = model.runs != null ? model.runs.size() : 0;
        final Map<String, Object> metaBundle = new LinkedHashMap<>();
        metaBundle.put("reportType", "comparison");
        metaBundle.put("reportKind", model.reportKind);
        metaBundle.put("productName", model.productName);
        metaBundle.put("productVersion", model.productVersion);
        metaBundle.put("productUrl", model.productUrl);
        metaBundle.put("projectName", model.projectName);
        metaBundle.put("defaultBaselineIdx", Integer.valueOf(0));
        metaBundle.put("defaultTargetIdx", Integer.valueOf(Math.max(0, runCount - 1)));
        metaBundle.put("runs", linkToReports ? model.runs : stripReportHrefs(model.runs));
        metaBundle.put("counts", model.counts);
        metaBundle.put("capabilities", model.capabilities);
        metaBundle.put("thresholds", effectiveThresholds.toMetaMap());

        final Map<String, Object> testReportCfg = new LinkedHashMap<>(1);
        testReportCfg.put("runtimePercentiles", model.runtimePercentiles != null ? model.runtimePercentiles : Collections.emptyList());
        metaBundle.put("testReportConfig", testReportCfg);

        final Map<String, Object> overviewBundle = new LinkedHashMap<>();
        overviewBundle.put("transactions", toCompactOverviewList(model.transactions));
        overviewBundle.put("actions", toCompactOverviewList(model.actions));
        overviewBundle.put("requests", toCompactOverviewList(model.requests));
        if (model.overviewTimeSeries != null && !model.overviewTimeSeries.isEmpty())
        {
            overviewBundle.put("timeSeries", model.overviewTimeSeries);
        }

        writeCompactJsGlobal(new File(jsDir, "report-meta.js"), "XLT_META", metaBundle);
        writeCompactJsGlobal(new File(jsDir, "overview-data.js"), "XLT_OVERVIEW", overviewBundle);
        writeCompactJsGlobal(new File(jsDir, "transactions-data.js"), "XLT_TRANSACTIONS", Map.of("items", model.transactions));
        writeCompactJsGlobal(new File(jsDir, "actions-data.js"), "XLT_ACTIONS", Map.of("items", model.actions));
        writeCompactJsGlobal(new File(jsDir, "requests-data.js"), "XLT_REQUESTS", Map.of("items", model.requests));
        writeCompactJsGlobal(new File(jsDir, "custom-timers-data.js"), "XLT_CUSTOM_TIMERS", Map.of("items", model.customTimers));
        writeCompactJsGlobal(new File(jsDir, "custom-values-data.js"), "XLT_CUSTOM_VALUES", Map.of("items", model.customValues));
        writeCompactJsGlobal(new File(jsDir, "page-load-timings-data.js"), "XLT_PAGE_LOAD_TIMINGS", Map.of("items", model.pageLoadTimings));
        writeCompactJsGlobal(new File(jsDir, "web-vitals-data.js"), "XLT_WEB_VITALS", Map.of("items", model.webVitals));

        final boolean hasErrors = Boolean.TRUE.equals(model.capabilities.get("hasErrors"));
        final Map<String, Object> errPayload = new LinkedHashMap<>(2);
        errPayload.put("available", Boolean.valueOf(hasErrors));
        errPayload.put("items", model.errors);
        writeCompactJsGlobal(new File(jsDir, "errors-data.js"), "XLT_ERRORS", errPayload);

        final boolean hasEvents = Boolean.TRUE.equals(model.capabilities.get("hasEvents"));
        final Map<String, Object> evPayload = new LinkedHashMap<>(2);
        evPayload.put("available", Boolean.valueOf(hasEvents));
        evPayload.put("items", model.events);
        writeCompactJsGlobal(new File(jsDir, "events-data.js"), "XLT_EVENTS", evPayload);

        final boolean hasNetwork = Boolean.TRUE.equals(model.capabilities.get("hasNetwork"));
        final Map<String, Object> netPayload = new LinkedHashMap<>(model.network);
        netPayload.put("available", Boolean.valueOf(hasNetwork));
        writeCompactJsGlobal(new File(jsDir, "network-data.js"), "XLT_NETWORK", netPayload);

        final boolean hasCfg = Boolean.TRUE.equals(model.capabilities.get("hasConfiguration"));
        final Map<String, Object> cfgPayload = new LinkedHashMap<>(model.configuration);
        cfgPayload.put("available", Boolean.valueOf(hasCfg));
        writeCompactJsGlobal(new File(jsDir, "config-data.js"), "XLT_CONFIG", cfgPayload);
    }

    private void writeCompactJsGlobal(final File targetFile, final String globalVarName, final Object payload) throws IOException
    {
        final String json = compactMapper.writeValueAsString(payload);
        Files.writeString(targetFile.toPath(), "window." + globalVarName + " = " + json + ";\n");
    }

    // =========================================================================
    // Transformation & Formatting Utilities
    // =========================================================================

    private static ObjectMapper createCompactMapper()
    {
        final ObjectMapper mapper = new ObjectMapper();
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        return mapper;
    }

    private static List<Map<String, Object>> toCompactOverviewList(final List<Map<String, Object>> items)
    {
        final List<Map<String, Object>> out = new ArrayList<>();
        if (items == null)
        {
            return out;
        }
        for (final Map<String, Object> item : items)
        {
            if (Boolean.TRUE.equals(item.get("isAggregate")))
            {
                continue;
            }
            final Map<String, Object> slim = new LinkedHashMap<>(5);
            slim.put("key", item.get("key"));
            slim.put("name", item.get("name"));
            final Object labels = item.get("labels");
            if (labels instanceof List<?> l && !l.isEmpty())
            {
                slim.put("labels", l);
            }
            final Object method = item.get("method");
            if (method instanceof String s && !s.isEmpty())
            {
                slim.put("method", s);
            }
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> rawRuns = (List<Map<String, Object>>) item.get("runs");
            final List<Map<String, Object>> slimRuns = new ArrayList<>(rawRuns != null ? rawRuns.size() : 0);
            if (rawRuns != null)
            {
                for (final Map<String, Object> rm : rawRuns)
                {
                    if (rm == null)
                    {
                        slimRuns.add(null);
                        continue;
                    }
                    final Map<String, Object> sr = new LinkedHashMap<>();
                    putIfPresent(sr, "count", rm.get("count"));
                    putIfPresent(sr, "rate", rm.get("rate"));
                    putIfPresent(sr, "cph", rm.get("cph"));
                    putIfPresent(sr, "errors", rm.get("errors"));
                    putIfPresent(sr, "events", rm.get("events"));
                    putIfPresent(sr, "mean", rm.get("mean"));
                    putIfPresent(sr, "median", rm.get("median"));
                    putIfPresent(sr, "percentiles", rm.get("percentiles"));
                    slimRuns.add(sr);
                }
            }
            slim.put("runs", slimRuns);
            out.add(slim);
        }
        return out;
    }

    private static List<Map<String, Object>> finalizeItems(final Collection<ItemAccumulator> values, final boolean isRequests)
    {
        final List<ItemAccumulator> sorted = new ArrayList<>(values);
        sorted.sort((a, b) -> {
            if (a.isAggregate != b.isAggregate)
            {
                return a.isAggregate ? -1 : 1;
            }
            return a.name.compareToIgnoreCase(b.name);
        });

        final List<Map<String, Object>> out = new ArrayList<>(sorted.size());
        for (final ItemAccumulator acc : sorted)
        {
            final Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", acc.name);
            m.put("name", acc.name);
            m.put("isAggregate", Boolean.valueOf(acc.isAggregate));
            m.put("labels", acc.labels.isEmpty() ? Collections.emptyList() : new ArrayList<>(acc.labels));
            if (isRequests && !acc.method.isEmpty())
            {
                m.put("method", acc.method);
            }
            if (isRequests && !acc.sampleUrls.isEmpty())
            {
                m.put("sampleUrls", new ArrayList<>(acc.sampleUrls));
            }
            if (!acc.description.isEmpty())
            {
                m.put("description", acc.description);
            }
            if (!acc.seriesKey.isEmpty())
            {
                m.put("seriesKey", acc.seriesKey);
            }
            m.put("runs", acc.runs);
            out.add(m);
        }
        return out;
    }

    private static List<Map<String, Object>> finalizeErrors(final Collection<ErrorAccumulator> values)
    {
        final List<Map<String, Object>> out = new ArrayList<>(values.size());
        for (final ErrorAccumulator acc : values)
        {
            final Map<String, Object> m = new LinkedHashMap<>(7);
            m.put("key", acc.key);
            m.put("testCaseName", acc.testCaseName);
            m.put("actionName", acc.actionName);
            m.put("requestName", acc.requestName);
            m.put("message", acc.message);
            m.put("exceptionClass", ModernReportGenerator.extractExceptionClass(acc.traceSample, acc.message));
            if (StringUtils.isNotBlank(acc.traceSample))
            {
                m.put("traceSample", acc.traceSample);
            }
            m.put("runs", toLongList(acc.counts));
            out.add(m);
        }
        out.sort((a, b) -> Long.compare(maxInList(b.get("runs")), maxInList(a.get("runs"))));
        return out;
    }

    private static List<Map<String, Object>> finalizeEvents(final Collection<EventAccumulator> values)
    {
        final List<Map<String, Object>> out = new ArrayList<>(values.size());
        for (final EventAccumulator acc : values)
        {
            final Map<String, Object> m = new LinkedHashMap<>(5);
            m.put("key", acc.key);
            m.put("testCaseName", acc.testCaseName);
            m.put("name", acc.name);
            m.put("sampleMessages", new ArrayList<>(acc.sampleMessages));
            m.put("runs", toLongList(acc.counts));
            out.add(m);
        }
        out.sort((a, b) -> Long.compare(maxInList(b.get("runs")), maxInList(a.get("runs"))));
        return out;
    }

    private static List<Map<String, Object>> finalizeNetwork(
        final Collection<NetworkAccumulator> values, final String keyField, final String labelField, final boolean numericKey)
    {
        final List<NetworkAccumulator> sorted = new ArrayList<>(values);
        if (numericKey)
        {
            sorted.sort(Comparator.comparingInt(a -> (int) ModernReportGenerator.parseLongSafe(a.key, 0L)));
        }
        else
        {
            sorted.sort((a, b) -> Long.compare(maxArr(b.counts), maxArr(a.counts)));
        }

        final List<Map<String, Object>> out = new ArrayList<>(sorted.size());
        for (final NetworkAccumulator acc : sorted)
        {
            final Map<String, Object> m = new LinkedHashMap<>(3);
            m.put(keyField, numericKey ? Integer.valueOf((int) ModernReportGenerator.parseLongSafe(acc.key, 0L)) : acc.key);
            if (labelField != null)
            {
                m.put(labelField, acc.label);
            }
            m.put("runs", toLongList(acc.counts));
            out.add(m);
        }
        return out;
    }

    private static List<Map<String, Object>> finalizeLoadProfiles(final Collection<LoadProfileAccumulator> values)
    {
        final List<Map<String, Object>> out = new ArrayList<>(values.size());
        for (final LoadProfileAccumulator acc : values)
        {
            final Map<String, Object> m = new LinkedHashMap<>(3);
            m.put("name", acc.name);
            m.put("className", acc.className);
            m.put("runs", acc.runs);
            out.add(m);
        }
        return out;
    }

    private static List<Map<String, Object>> finalizeProperties(final Collection<PropertyAccumulator> values)
    {
        final List<PropertyAccumulator> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.comparing(a -> a.key));
        final List<Map<String, Object>> out = new ArrayList<>(sorted.size());
        for (final PropertyAccumulator acc : sorted)
        {
            final Map<String, Object> m = new LinkedHashMap<>(2);
            m.put("key", acc.key);
            m.put("runs", acc.values);
            out.add(m);
        }
        return out;
    }

    private static List<Long> toLongList(final long[] arr)
    {
        final List<Long> list = new ArrayList<>(arr.length);
        for (final long v : arr)
        {
            list.add(Long.valueOf(v));
        }
        return list;
    }

    private static long maxArr(final long[] arr)
    {
        long max = 0L;
        for (final long v : arr)
        {
            if (v > max)
            {
                max = v;
            }
        }
        return max;
    }

    private static long maxInList(final Object raw)
    {
        if (!(raw instanceof List<?> list))
        {
            return 0L;
        }
        long max = 0L;
        for (final Object o : list)
        {
            if (o instanceof Number n && n.longValue() > max)
            {
                max = n.longValue();
            }
        }
        return max;
    }

    private static int countNonAggregate(final List<Map<String, Object>> list)
    {
        if (list == null)
        {
            return 0;
        }
        int count = 0;
        for (final Map<String, Object> m : list)
        {
            if (!Boolean.TRUE.equals(m.get("isAggregate")))
            {
                count++;
            }
        }
        return count;
    }

    private static void collectPercentileKeys(final Object pctMapObj, final Set<String> percentileSet)
    {
        if (!(pctMapObj instanceof Map<?, ?> map))
        {
            return;
        }
        for (final Object k : map.keySet())
        {
            final String norm = normalizePercentileKey(String.valueOf(k));
            if (!norm.isEmpty())
            {
                percentileSet.add(norm);
            }
        }
    }

    private static String normalizePercentileKey(final String raw)
    {
        if (StringUtils.isBlank(raw))
        {
            return "";
        }
        final String stripped = raw.trim().replaceFirst("^[pP]", "");
        return stripped;
    }

    private static List<String> sortPercentilesNumerically(final Set<String> rawSet)
    {
        final List<String> list = new ArrayList<>(rawSet);
        list.sort(Comparator.comparingDouble(s -> ModernReportGenerator.parseDoubleSafe(s, Double.MAX_VALUE)));
        return list;
    }

    private static Double parseNullableDouble(final String s)
    {
        if (StringUtils.isBlank(s))
        {
            return null;
        }
        final String trimmed = s.trim();
        if ("null".equalsIgnoreCase(trimmed) || "NaN".equalsIgnoreCase(trimmed))
        {
            return null;
        }
        try
        {
            final double d = Double.parseDouble(trimmed);
            return Double.isFinite(d) ? Double.valueOf(d) : null;
        }
        catch (final NumberFormatException e)
        {
            return null;
        }
    }

    private static void putIfPresent(final Map<String, Object> map, final String key, final Object val)
    {
        if (val != null)
        {
            map.put(key, val);
        }
    }

    private static String extractHttpMethodFromName(final String name)
    {
        if (StringUtils.isBlank(name))
        {
            return "";
        }
        final Matcher m = HTTP_METHOD_TOKEN_PATTERN.matcher(name);
        String last = "";
        while (m.find())
        {
            last = m.group(1);
        }
        return last;
    }

    private static long parseFlexibleTimestampMs(final String tsStr)
    {
        if (StringUtils.isBlank(tsStr))
        {
            return 0L;
        }
        final long xltMs = ModernReportGenerator.parseTimestampMs(tsStr);
        if (xltMs > 0L)
        {
            return xltMs;
        }
        try
        {
            return ZonedDateTime.parse(tsStr.trim(), DATE_TO_STRING_FMT).toInstant().toEpochMilli();
        }
        catch (final Exception e)
        {
            return 0L;
        }
    }

    private static long extractUsersCount(final String usersStr)
    {
        if (StringUtils.isBlank(usersStr))
        {
            return 0L;
        }
        final String normalized = usersStr.replaceAll("(?<=\\d),(?=\\d{3}\\b)", "");
        final Matcher m = Pattern.compile("\\d+").matcher(normalized);
        long maxVal = 0L;
        while (m.find())
        {
            final long v = ModernReportGenerator.parseLongSafe(m.group(), 0L);
            if (v > maxVal)
            {
                maxVal = v;
            }
        }
        return maxVal;
    }

    private static String extractPlainCommentBody(final List<String> comments, final String headline)
    {
        if (comments == null || comments.isEmpty())
        {
            return "";
        }
        final List<String> parts = new ArrayList<>();
        for (final String raw : comments)
        {
            if (StringUtils.isBlank(raw))
            {
                continue;
            }
            String text = raw.trim();
            if (text.regionMatches(true, 0, "::markdown::", 0, "::markdown::".length()))
            {
                text = text.substring("::markdown::".length()).trim();
            }
            text = COMMENT_BLOCK_BREAK_PATTERN.matcher(text).replaceAll("\n");
            text = HTML_TAG_PATTERN.matcher(text).replaceAll("");
            text = ModernReportGenerator.unescapeHtmlEntities(text);
            text = text.replaceAll("[ \\t\\r]+", " ").replaceAll("\\n\\s*\\n+", "\n").trim();
            if (StringUtils.isNotBlank(headline) && text.startsWith(headline))
            {
                text = text.substring(headline.length()).trim();
            }
            if (!text.isEmpty())
            {
                parts.add(text);
            }
        }
        return String.join("\n", parts);
    }

    private static List<Map<String, Object>> stripReportHrefs(final List<Map<String, Object>> runs)
    {
        if (runs == null)
        {
            return null;
        }
        final List<Map<String, Object>> sanitized = new ArrayList<>(runs.size());
        for (final Map<String, Object> run : runs)
        {
            if (run == null)
            {
                sanitized.add(null);
            }
            else if (run.containsKey("reportHref"))
            {
                final Map<String, Object> copy = new LinkedHashMap<>(run);
                copy.remove("reportHref");
                sanitized.add(copy);
            }
            else
            {
                sanitized.add(run);
            }
        }
        return sanitized;
    }

    private static String computeRelativeReportHref(final File outputDir, final File sourceReportDir)
    {
        if (outputDir == null || sourceReportDir == null)
        {
            return null;
        }
        final File indexFile = new File(sourceReportDir, "index.html");
        if (!indexFile.isFile())
        {
            return null;
        }
        try
        {
            final Path outPath = outputDir.getCanonicalFile().toPath();
            final Path targetPath = indexFile.getCanonicalFile().toPath();
            final String rawRel = outPath.relativize(targetPath).toString().replace(File.separatorChar, '/');
            return encodeRelativeReportHref(rawRel);
        }
        catch (final IOException | IllegalArgumentException e)
        {
            LOG.debug("Could not compute relative link from '{}' to '{}'", outputDir, indexFile, e);
            return null;
        }
    }

    static String encodeRelativeReportHref(final String relPath)
    {
        if (relPath == null || relPath.isEmpty())
        {
            return relPath;
        }
        final String[] segments = StringUtils.splitPreserveAllTokens(relPath, '/');
        final StringBuilder sb = new StringBuilder(relPath.length() + 8);
        for (int i = 0; i < segments.length; i++)
        {
            if (i > 0)
            {
                sb.append('/');
            }
            sb.append(segments[i].replace("%", "%25").replace("#", "%23").replace("?", "%3F"));
        }
        return sb.toString();
    }

    // =========================================================================
    // Internal Mutable Accumulators & Snapshot POJO
    // =========================================================================

    static final class ComparisonModel
    {
        public String reportKind;

        public String productName;

        public String productVersion;

        public String productUrl;

        public String projectName;

        public List<Map<String, Object>> runs = new ArrayList<>();

        public List<String> runtimePercentiles = new ArrayList<>();

        public Map<String, Boolean> capabilities = new LinkedHashMap<>();

        public Map<String, Integer> counts = new LinkedHashMap<>();

        public List<Map<String, Object>> transactions = new ArrayList<>();

        public List<Map<String, Object>> actions = new ArrayList<>();

        public List<Map<String, Object>> requests = new ArrayList<>();

        public List<Map<String, Object>> customTimers = new ArrayList<>();

        public List<Map<String, Object>> customValues = new ArrayList<>();

        public List<Map<String, Object>> pageLoadTimings = new ArrayList<>();

        public List<Map<String, Object>> webVitals = new ArrayList<>();

        public List<Map<String, Object>> errors = new ArrayList<>();

        public List<Map<String, Object>> events = new ArrayList<>();

        public Map<String, Object> network = new LinkedHashMap<>();

        public Map<String, Object> configuration = new LinkedHashMap<>();

        public List<Map<String, Object>> overviewTimeSeries = Collections.emptyList();
    }

    private static final class ItemAccumulator
    {
        final String name;

        final boolean isAggregate;

        final Set<String> labels = new LinkedHashSet<>();

        String method = "";

        String description = "";

        String seriesKey = "";

        final Set<String> sampleUrls = new LinkedHashSet<>();

        final List<Map<String, Object>> runs;

        ItemAccumulator(final String name, final boolean isAggregate, final int runCount)
        {
            this.name = name;
            this.isAggregate = isAggregate;
            this.runs = new ArrayList<>(Collections.nCopies(runCount, null));
        }
    }

    private static final class ErrorAccumulator
    {
        final String key;

        final String testCaseName;

        final String actionName;

        final String requestName;

        final String message;

        String traceSample;

        final long[] counts;

        ErrorAccumulator(
            final String key, final String testCaseName, final String actionName,
            final String requestName, final String message, final String traceSample, final int runCount)
        {
            this.key = key;
            this.testCaseName = testCaseName;
            this.actionName = actionName;
            this.requestName = requestName;
            this.message = message;
            this.traceSample = traceSample;
            this.counts = new long[runCount];
        }
    }

    private static final class EventAccumulator
    {
        final String key;

        final String testCaseName;

        final String name;

        final Set<String> sampleMessages = new LinkedHashSet<>();

        final long[] counts;

        EventAccumulator(final String key, final String testCaseName, final String name, final int runCount)
        {
            this.key = key;
            this.testCaseName = testCaseName;
            this.name = name;
            this.counts = new long[runCount];
        }
    }

    private static final class NetworkAccumulator
    {
        final String key;

        String label;

        final long[] counts;

        NetworkAccumulator(final String key, final String label, final int runCount)
        {
            this.key = key;
            this.label = label != null ? label : "";
            this.counts = new long[runCount];
        }
    }

    private static final class LoadProfileAccumulator
    {
        final String name;

        final String className;

        final List<Map<String, Object>> runs;

        LoadProfileAccumulator(final String name, final String className, final int runCount)
        {
            this.name = name;
            this.className = className;
            this.runs = new ArrayList<>(Collections.nCopies(runCount, null));
        }
    }

    private static final class PropertyAccumulator
    {
        final String key;

        final List<String> values;

        PropertyAccumulator(final String key, final int runCount)
        {
            this.key = key;
            this.values = new ArrayList<>(Collections.nCopies(runCount, null));
        }
    }
}
