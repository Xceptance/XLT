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
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.commons.vfs2.VFS;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.report.ReportGenerator;
import com.xceptance.xlt.report.ReportGeneratorConfiguration;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.UiMode;
import com.xceptance.xlt.report.pdf.PdfReportGenerator;

public class ModernReportGeneratorTest
{
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    public void generateReportBundles_fullMetadataLabelsPercentilesIntervalsColorizationAndSparklines() throws Exception
    {
        final File reportDir = tempFolder.newFolder("report");
        final File chartsTxDir = new File(reportDir, "charts/transactions");
        final File chartsReqDir = new File(reportDir, "charts/requests");
        final File chartsCvDir = new File(reportDir, "charts/customvalues");
        assertTrue(chartsTxDir.mkdirs());
        assertTrue(chartsReqDir.mkdirs());
        assertTrue(chartsCvDir.mkdirs());

        // Create ai-data.md and resultBrowsers directory to verify flag detection
        Files.writeString(new File(reportDir, "ai-data.md").toPath(), "# AI Data\n", StandardCharsets.UTF_8);
        assertTrue(new File(reportDir, "resultBrowsers").mkdirs());

        // Write 100-point chart JSON for transaction TOrder (timestamps across 5 hours: 1000000 .. 19000000)
        final StringBuilder txJson = new StringBuilder("[");
        for (int i = 0; i < 100; i++)
        {
            if (i > 0)
            {
                txJson.append(',');
            }
            final long ts = 1_000_000L + i * 180_000L;
            final double mean = 100.0 + (i / 5) * 10.0; // bucket b (0..19) has 5 points each with mean 100 + b*10
            txJson.append('[').append(ts).append(',').append(mean).append(",50,250,2.5]");
        }
        txJson.append(']');
        Files.writeString(new File(chartsTxDir, "TOrder.json").toPath(), txJson.toString(), StandardCharsets.UTF_8);

        // Write custom value chart JSON using UUID chartFilename
        Files.writeString(new File(chartsCvDir, "cv-uuid-1234.json").toPath(),
                          "[[1000,12.5,10,15,1],[2000,17.5,12,20,1],[3000,20.0,15,25,1]]",
                          StandardCharsets.UTF_8);

        // Deliberately omit charts/requests/*.json to test missing-chart empty spark fallback alongside existing charts
        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>ACME Storefront</projectName>
                <comments>
                  <string>&lt;div class="name"&gt;Peak Run #42&lt;/div&gt;Release candidate soak test</string>
                </comments>
                <properties>
                  <property name="com.xceptance.xlt.users" value="250"/>
                </properties>
                <loadProfile>
                  <entry>
                    <name>TOrder</name>
                    <users><int>50</int></users>
                    <arrivalRate><int>100</int></arrivalRate>
                  </entry>
                </loadProfile>
              </configuration>
              <testReportConfig>
                <runtimePercentiles>
                  <string>50</string>
                  <string>90</string>
                  <string>95</string>
                  <string>99.9</string>
                </runtimePercentiles>
                <runtimeIntervals>
                  <interval from="0" to="500"/>
                  <interval from="501" to="1500"/>
                  <interval from="1501" to=""/>
                </runtimeIntervals>
                <requestTableColorization>
                  <colorization groupName="default">
                    <rules>
                      <rule id="mean" type="mean" from="200" target="500" to="1000"/>
                      <null/>
                      <rule id="p99.9" type="percentile" from="500" target="1000" to="2000"/>
                    </rules>
                  </colorization>
                  <colorization groupName="checkout">
                    <rules>
                      <rule id="500" type="segmentation" from="5" target="15" to="30"/>
                    </rules>
                  </colorization>
                </requestTableColorization>
                <stackTraceHighlightInclude>
                  <string>com.xceptance.loadtest</string>
                </stackTraceHighlightInclude>
                <stackTraceHighlightExclude>
                  <string>org.json</string>
                  <string>com.xceptance.loadtest.api</string>
                </stackTraceHighlightExclude>
              </testReportConfig>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 17:00:00 UTC</endTime>
                <duration>18000</duration>
                <hits>12000</hits>
                <maxConcurrentUsers>557</maxConcurrentUsers>
                <bytesSent><totalCount>1024000</totalCount><countPerSecond>56.8</countPerSecond></bytesSent>
                <bytesReceived><totalCount>20480000</totalCount><countPerSecond>1137.7</countPerSecond></bytesReceived>
              </general>
              <summary>
                <transactions>
                  <name>Totals</name>
                  <count>500</count>
                  <countPerSecond>0.028</countPerSecond>
                  <errors>2</errors>
                  <errorPercentage>0.4</errorPercentage>
                  <mean>195.0</mean>
                  <min>50</min>
                  <max>900</max>
                  <deviation>42.5</deviation>
                  <median>190.0</median>
                  <percentiles>
                    <p50>190.0</p50>
                    <p90>260.0</p90>
                    <p95>280.0</p95>
                    <p99.9>850.0</p99.9>
                  </percentiles>
                </transactions>
                <actions><name>Totals</name><count>1000</count><mean>80.0</mean></actions>
                <requests><name>Totals</name><count>4000</count><mean>45.0</mean></requests>
                <pageLoadTimings><name>Totals</name><count>0</count></pageLoadTimings>
                <customTimers><name>Totals</name><count>0</count></customTimers>
              </summary>
              <transactions>
                <transaction>
                  <name>TOrder</name>
                  <labels>guest   checkout  critical</labels>
                  <count>500</count>
                  <countPerSecond>0.028</countPerSecond>
                  <errors>2</errors>
                  <errorPercentage>0.4</errorPercentage>
                  <mean>195.0</mean>
                  <min>50</min>
                  <max>900</max>
                  <deviation>42.5</deviation>
                  <median>190.0</median>
                  <percentiles>
                    <p50>190.0</p50>
                    <p90>260.0</p90>
                    <p95>280.0</p95>
                    <p99.9>850.0</p99.9>
                  </percentiles>
                </transaction>
              </transactions>
              <actions>
                <action>
                  <name>PlaceOrder</name>
                  <labels></labels>
                  <count>500</count>
                  <mean>120.5</mean>
                  <min>40</min>
                  <max>450</max>
                  <apdex>
                    <value>0.94</value>
                    <longValue>0.942 [1.0s / 4.0s]</longValue>
                  </apdex>
                </action>
              </actions>
              <requests>
                <request>
                  <name>POST /checkout</name>
                  <labels>api</labels>
                  <colorizationGroupName>checkout</colorizationGroupName>
                  <count>500</count>
                  <mean>310.0</mean>
                  <min>80</min>
                  <max>1800</max>
                  <percentiles>
                    <p50>280.0</p50>
                    <p90>600.0</p90>
                    <p95>750.0</p95>
                    <p99.9>1750.0</p99.9>
                  </percentiles>
                  <countPerInterval>
                    <int>400</int>
                    <int>80</int>
                    <int>20</int>
                  </countPerInterval>
                  <percentagePerInterval>
                    <big-decimal>80.0</big-decimal>
                    <big-decimal>16.0</big-decimal>
                    <big-decimal>4.0</big-decimal>
                  </percentagePerInterval>
                  <bytesSent><mean>512.0</mean><min>400</min><max>700</max><countPerSecond>14.2</countPerSecond><totalCount>256000</totalCount></bytesSent>
                  <bytesReceived><mean>4096.0</mean><min>2048</min><max>8192</max><countPerSecond>113.7</countPerSecond><totalCount>2048000</totalCount></bytesReceived>
                  <dnsTime><mean>2.5</mean><max>15</max></dnsTime>
                  <connectTime><mean>8.0</mean><max>35</max></connectTime>
                  <serverBusyTime><mean>290.0</mean><max>1720</max></serverBusyTime>
                  <timeToFirstBytes><mean>300.5</mean><max>1770</max></timeToFirstBytes>
                </request>
                <request>
                  <name>GET /ambiguous</name>
                  <count>500</count>
                  <mean>25.0</mean>
                </request>
              </requests>
              <customValues>
                <customValue>
                  <name>CartItems</name>
                  <chartFilename>cv-uuid-1234</chartFilename>
                  <description>Items per cart</description>
                  <labels>cart</labels>
                  <count>500</count>
                  <mean>3.4</mean>
                  <min>1</min>
                  <max>12</max>
                  <standardDeviation>1.8</standardDeviation>
                </customValue>
              </customValues>
              <errors>
                <resultsPathPrefix>./resultBrowsers/run-42/</resultsPathPrefix>
              </errors>
              <pageLoadTimings/>
              <webVitals/>
              <external/>
            </testreport>
            """;

        final File xmlFile = new File(reportDir, "testreport.xml");
        Files.writeString(xmlFile.toPath(), xml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(reportDir);

        // 1. Validate report-meta.js
        final Map<String, Object> meta = readJsBundle(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals("ACME Storefront", meta.get("projectName"));
        assertEquals("", meta.get("loadTestName"));
        assertEquals(List.of("<div class=\"name\">Peak Run #42</div>Release candidate soak test"), meta.get("comments"));
        assertEquals(Boolean.TRUE, meta.get("chartsGenerated"));
        assertEquals(Boolean.TRUE, meta.get("aiDataGenerated"));
        assertEquals(Boolean.TRUE, meta.get("linkToResultBrowser"));

        final Map<String, Object> overview = readJsBundle(new File(reportDir, "js/overview-data.js"), "XLT_OVERVIEW");
        assertEquals(List.of("<div class=\"name\">Peak Run #42</div>Release candidate soak test"), overview.get("comments"));
        assertFalse("Overview should omit rating when absent", overview.containsKey("rating"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> ovGeneral = (Map<String, Object>) overview.get("general");
        assertEquals(557L, ((Number) ovGeneral.get("maxConcurrentUsers")).longValue());

        @SuppressWarnings("unchecked")
        final Map<String, Object> scorecardMeta = (Map<String, Object>) meta.get("scorecard");
        assertEquals(Boolean.FALSE, scorecardMeta.get("present"));
        assertFalse(new File(reportDir, "js/scorecard-data.js").exists());

        @SuppressWarnings("unchecked")
        final Map<String, Object> trConfig = (Map<String, Object>) meta.get("testReportConfig");
        assertEquals(List.of("50", "90", "95", "99.9"), trConfig.get("runtimePercentiles"));

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> intervals = (List<Map<String, Object>>) trConfig.get("runtimeIntervals");
        assertEquals(3, intervals.size());
        assertEquals(0, ((Number) intervals.get(0).get("from")).intValue());
        assertEquals(500, ((Number) intervals.get(0).get("to")).intValue());
        assertEquals(1501, ((Number) intervals.get(2).get("from")).intValue());
        assertNull(intervals.get(2).get("to"));

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> colorizations = (List<Map<String, Object>>) trConfig.get("requestTableColorization");
        assertEquals(2, colorizations.size());
        assertEquals("default", colorizations.get(0).get("groupName"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> defaultRules = (List<Map<String, Object>>) colorizations.get(0).get("rules");
        // <null/> rule must be skipped cleanly
        assertEquals(2, defaultRules.size());
        assertEquals("mean", defaultRules.get(0).get("id"));
        assertEquals("p99.9", defaultRules.get(1).get("id"));

        @SuppressWarnings("unchecked")
        final Map<String, Object> stHighlight = (Map<String, Object>) trConfig.get("stackTraceHighlight");
        assertNotNull("Expected stackTraceHighlight in testReportConfig", stHighlight);
        assertEquals(List.of("com.xceptance.loadtest"), stHighlight.get("include"));
        assertEquals(List.of("org.json", "com.xceptance.loadtest.api"), stHighlight.get("exclude"));

        // 2. Validate transactions-data.js: labels & 24-bucket moving-average sparkline downsampling
        final Map<String, Object> txBundle = readJsBundle(new File(reportDir, "js/transactions-data.js"), "XLT_TRANSACTIONS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> txItems = (List<Map<String, Object>>) txBundle.get("items");
        assertEquals(2, txItems.size()); // Totals + TOrder
        final Map<String, Object> tOrder = txItems.get(1);
        assertEquals("TOrder", tOrder.get("name"));
        assertEquals(List.of("guest", "checkout", "critical"), tOrder.get("labels"));

        @SuppressWarnings("unchecked")
        final List<Number> spark = (List<Number>) tOrder.get("spark");
        assertEquals(ModernReportGenerator.SPARKLINE_BUCKETS, spark.size());
        assertEquals(100.0, spark.get(0).doubleValue(), 0.01);
        assertTrue("Expected final trailing moving-average bucket between 280 and 290, got " + spark.get(spark.size() - 1),
                   spark.get(spark.size() - 1).doubleValue() > 280.0 && spark.get(spark.size() - 1).doubleValue() <= 290.0);

        // 3. Validate actions-data.js: empty labels + apdex
        final Map<String, Object> actBundle = readJsBundle(new File(reportDir, "js/actions-data.js"), "XLT_ACTIONS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> actItems = (List<Map<String, Object>>) actBundle.get("items");
        final Map<String, Object> placeOrder = actItems.get(1);
        assertEquals(List.of(), placeOrder.get("labels"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> apdex = (Map<String, Object>) placeOrder.get("apdex");
        assertNotNull(apdex);
        assertEquals(0.94, ((Number) apdex.get("value")).doubleValue(), 0.001);
        assertEquals("0.942 [1.0s / 4.0s]", apdex.get("longValue"));

        // 4. Validate requests-data.js: colorizationGroupName, segmentation, p99.9, network stats & missing chart spark []
        final Map<String, Object> reqBundle = readJsBundle(new File(reportDir, "js/requests-data.js"), "XLT_REQUESTS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> reqItems = (List<Map<String, Object>>) reqBundle.get("items");
        assertEquals(3, reqItems.size()); // Totals + 2 requests

        final Map<String, Object> postCheckout = reqItems.get(1);
        assertEquals("checkout", postCheckout.get("colorizationGroup"));
        assertEquals(List.of(), postCheckout.get("spark")); // missing JSON -> []
        @SuppressWarnings("unchecked")
        final Map<String, Number> reqPcts = (Map<String, Number>) postCheckout.get("percentiles");
        assertEquals(1750.0, reqPcts.get("p99.9").doubleValue(), 0.01);
        @SuppressWarnings("unchecked")
        final List<Map<String, Number>> segs = (List<Map<String, Number>>) postCheckout.get("segmentation");
        assertEquals(3, segs.size());
        assertEquals(400, segs.get(0).get("count").intValue());
        assertEquals(80.0, segs.get(0).get("pct").doubleValue(), 0.01);
        assertEquals(300.5, ((Number) postCheckout.get("ttfb")).doubleValue(), 0.01);
        assertEquals(2048000L, ((Number) postCheckout.get("recvTotal")).longValue());

        // Ambiguous request without <colorizationGroupName> when colorization is configured -> explicitly null
        final Map<String, Object> ambiguousReq = reqItems.get(2);
        assertTrue(ambiguousReq.containsKey("colorizationGroup"));
        assertNull(ambiguousReq.get("colorizationGroup"));

        // 5. Validate custom-values-data.js uses UUID chartFilename
        final Map<String, Object> cvBundle = readJsBundle(new File(reportDir, "js/custom-values-data.js"), "XLT_CUSTOM_VALUES");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> cvItems = (List<Map<String, Object>>) cvBundle.get("items");
        assertEquals(1, cvItems.size());
        assertEquals("cv-uuid-1234", cvItems.get(0).get("chartBase"));
        @SuppressWarnings("unchecked")
        final List<Number> cvSpark = (List<Number>) cvItems.get(0).get("spark");
        assertEquals(3, cvSpark.size());

        // 6. Validate empty sections emit items: [] even when summary has zero-count totals
        final Map<String, Object> pltBundle = readJsBundle(new File(reportDir, "js/page-load-timings-data.js"), "XLT_PAGE_LOAD_TIMINGS");
        assertEquals(List.of(), pltBundle.get("items"));
    }

    @Test
    public void downsampleChartJson_handlesSinglePointShortSeriesLongSeriesAndMissingFile() throws Exception
    {
        final ModernReportGenerator generator = new ModernReportGenerator();

        // Missing / null file -> empty list
        assertEquals(List.of(), generator.downsampleChartJson(null));
        assertEquals(List.of(), generator.downsampleChartJson(new File(tempFolder.getRoot(), "does-not-exist.json")));

        // Single point -> 1 bucket
        final File singleFile = tempFolder.newFile("single.json");
        Files.writeString(singleFile.toPath(), "[[1700000000000, 42.34, 40, 45, 1.0]]", StandardCharsets.UTF_8);
        assertEquals(List.of(Double.valueOf(42.3)), generator.downsampleChartJson(singleFile));

        // Malformed JSON -> graceful empty list
        final File badFile = tempFolder.newFile("bad.json");
        Files.writeString(badFile.toPath(), "{not-an-array", StandardCharsets.UTF_8);
        assertEquals(List.of(), generator.downsampleChartJson(badFile));

        // 400-point series with initial warm-up drop, flat 200ms body, and single final outlier
        final StringBuilder seriesSb = new StringBuilder("[");
        seriesSb.append("[0,1200,1200,1200,2]");
        for (int i = 1; i < 399; i++)
        {
            seriesSb.append(",[").append(i * 1000L).append(",200,180,220,10]");
        }
        seriesSb.append(",[399000,3700,3650,3750,2]]");
        final File maFile = tempFolder.newFile("moving-avg.json");
        Files.writeString(maFile.toPath(), seriesSb.toString(), StandardCharsets.UTF_8);

        final List<Double> res = generator.downsampleChartJson(maFile);
        assertEquals(ModernReportGenerator.SPARKLINE_BUCKETS, res.size());
        assertTrue("Expected initial warm-up drop > 350.0, got " + res.get(0), res.get(0).doubleValue() > 350.0);
        assertTrue("Expected final bucket close to 200ms after MA smoothing, got " + res.get(res.size() - 1),
                   Math.abs(res.get(res.size() - 1).doubleValue() - 200.0) < 25.0);
    }

    @Test
    public void copyTemplateResourcesAndUpdateScorecardBundles_handlesScorecardPresenceAndUpdates() throws Exception
    {
        final File templateDir = tempFolder.newFolder("template");
        assertTrue(new File(templateDir, "js").mkdirs());
        assertTrue(new File(templateDir, "fonts").mkdirs());
        Files.writeString(new File(templateDir, "index.html").toPath(), "<html>index</html>", StandardCharsets.UTF_8);
        Files.writeString(new File(templateDir, "scorecard.html").toPath(), "<html>scorecard</html>", StandardCharsets.UTF_8);
        Files.writeString(new File(templateDir, "js/nav.js").toPath(), "// nav", StandardCharsets.UTF_8);
        Files.writeString(new File(templateDir, "js/report-utils.js").toPath(), "// utils", StandardCharsets.UTF_8);
        Files.write(new File(templateDir, "fonts/roboto-latin.woff2").toPath(), new byte[] { 'w', 'O', 'F', '2' });

        final File reportDir = tempFolder.newFolder("report-sc");
        Files.writeString(new File(reportDir, "testreport.xml").toPath(),
                          "<?xml version=\"1.0\" encoding=\"UTF-8\"?><testreport>"
                              + "<configuration><projectName>Demo</projectName></configuration>"
                              + "<general><startTime>2026-08-31 12:00:00 UTC</startTime>"
                              + "<endTime>2026-08-31 12:05:00 UTC</endTime><duration>300</duration></general>"
                              + "</testreport>",
                          StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();

        // First copy without scorecard: scorecard.html must be omitted, fonts must be copied
        generator.copyTemplateResources(templateDir, reportDir, false);
        generator.generateReportBundles(reportDir);
        assertTrue(new File(reportDir, "index.html").isFile());
        assertTrue(new File(reportDir, "js/nav.js").isFile());
        assertTrue(new File(reportDir, "js/report-utils.js").isFile());
        assertTrue(new File(reportDir, "fonts/roboto-latin.woff2").isFile());
        assertFalse(new File(reportDir, "scorecard.html").exists());
        assertFalse(new File(reportDir, "js/scorecard-data.js").exists());

        // Now write scorecard.xml and run updateScorecardBundles
        final File scorecardXml = new File(reportDir, "scorecard.xml");
        Files.writeString(scorecardXml.toPath(), """
            <?xml version="1.0" encoding="UTF-8"?>
            <scorecard>
              <configuration>
                <groups>
                  <group id="grp-1" name="LatencySLAs" mode="default" points="10" failsTest="true"/>
                </groups>
                <rules>
                  <rule id="rule-1" group-id="grp-1" enabled="true" points="10" failsTest="true">
                    <checks>
                      <check>
                        <selector>$.requests[0].mean</selector>
                        <condition>&lt;= 500</condition>
                      </check>
                    </checks>
                  </rule>
                </rules>
                <ratings>
                  <rating id="success" name="Success" value="100.0" enabled="true" failsTest="false"/>
                </ratings>
              </configuration>
              <outcome points="10" totalPoints="10" pointsPercentage="100.0" testFailed="false">
                <rating>success</rating>
                <groups>
                  <group ref-id="grp-1" result="passed" points="10" totalPoints="10" testFailed="false">
                    <rules>
                      <rule ref-id="rule-1" result="passed" points="10" totalPoints="10" testFailed="false"/>
                    </rules>
                  </group>
                </groups>
              </outcome>
            </scorecard>
            """, StandardCharsets.UTF_8);

        generator.updateScorecardBundles(scorecardXml, reportDir, templateDir);

        assertTrue(new File(reportDir, "scorecard.html").isFile());
        assertTrue(new File(reportDir, "js/scorecard-data.js").isFile());

        final Map<String, Object> updatedMeta = readJsBundle(new File(reportDir, "js/report-meta.js"), "XLT_META");
        @SuppressWarnings("unchecked")
        final Map<String, Object> scSummary = (Map<String, Object>) updatedMeta.get("scorecard");
        assertEquals(Boolean.TRUE, scSummary.get("present"));
        assertEquals(Boolean.FALSE, scSummary.get("testFailed"));
        assertEquals("PASSED", scSummary.get("result"));
        assertEquals("Success", scSummary.get("ratingName"));

        final Map<String, Object> scFull = readJsBundle(new File(reportDir, "js/scorecard-data.js"), "XLT_SCORECARD");
        assertEquals("PASSED", scFull.get("result"));
    }

    @Test
    public void testExtractXtcCommentStrongHeadline() throws Exception
    {
        final File reportDir = tempFolder.newFolder("xtc-comment-report");
        final String xtcComment = "<div class='xtc_comment'><strong>50% target load + background traffic</strong><p>Cache warmup off, 5k logins/min</p></div>";
        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>Demo Shop</projectName>
                <comments>
                  <string>&lt;div class='xtc_comment'&gt;&lt;strong&gt;50% target load + background traffic&lt;/strong&gt;&lt;p&gt;Cache warmup off, 5k logins/min&lt;/p&gt;&lt;/div&gt;</string>
                </comments>
              </configuration>
              <general>
                <startTime>2026-02-02 23:00:12 CET</startTime>
                <endTime>2026-02-02 23:15:13 CET</endTime>
                <duration>901</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests/>
              <errors/>
              <events/>
              <agents/>
            </testreport>
            """;
        Files.writeString(new File(reportDir, "testreport.xml").toPath(), xml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(reportDir);

        final Map<String, Object> meta = readJsBundle(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals("", meta.get("loadTestName"));
        assertEquals(List.of(xtcComment), meta.get("comments"));

        final Map<String, Object> overview = readJsBundle(new File(reportDir, "js/overview-data.js"), "XLT_OVERVIEW");
        assertEquals(List.of(xtcComment), overview.get("comments"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> ovGeneral = (Map<String, Object>) overview.get("general");
        assertFalse("Legacy report without maxConcurrentUsers must omit field", ovGeneral.containsKey("maxConcurrentUsers"));

        assertEquals("50% target load + background traffic",
                     ModernReportGenerator.extractCommentHeadline(List.of(xtcComment)));
        assertEquals("50% load",
                     ModernReportGenerator.extractCommentHeadline(
                         List.of("<div class=\"xtc-comment\"><div class=\"name\"><strong>50% load</strong></div></div>")));
    }

    @Test
    public void testDynamicPercentilesWithoutP95AndEmpty() throws Exception
    {
        // Case A: custom runtimePercentiles (50, 90) without P95 or P99.9
        final File customPctDir = tempFolder.newFolder("custom-pct-report");
        final String customXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>DynamicPct</projectName>
              </configuration>
              <testReportConfig>
                <runtimePercentiles>
                  <string>50</string>
                  <string>90</string>
                </runtimePercentiles>
              </testReportConfig>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 12:10:00 UTC</endTime>
                <duration>600</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests>
                <request>
                  <name>Home</name>
                  <count>100</count>
                  <mean>150.0</mean>
                  <percentiles>
                    <p50>120.0</p50>
                    <p90>340.0</p90>
                  </percentiles>
                </request>
              </requests>
              <slowestRequests>
                <request>
                  <name>Home</name>
                  <runtime>2500</runtime>
                  <time>2026-08-31 12:05:00 UTC</time>
                  <httpMethod>GET</httpMethod>
                  <responseCode>200</responseCode>
                </request>
              </slowestRequests>
              <errors/>
              <events/>
              <agents/>
            </testreport>
            """;
        Files.writeString(new File(customPctDir, "testreport.xml").toPath(), customXml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(customPctDir);

        final Map<String, Object> customMeta = readJsBundle(new File(customPctDir, "js/report-meta.js"), "XLT_META");
        @SuppressWarnings("unchecked")
        final Map<String, Object> customTrCfg = (Map<String, Object>) customMeta.get("testReportConfig");
        assertEquals(List.of("50", "90"), customTrCfg.get("runtimePercentiles"));

        final Map<String, Object> customSlowest = readJsBundle(new File(customPctDir, "js/slowest-requests-data.js"), "XLT_SLOWEST_REQUESTS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> customSlowItems = (List<Map<String, Object>>) customSlowest.get("items");
        assertEquals(1, customSlowItems.size());
        @SuppressWarnings("unchecked")
        final Map<String, Object> basePercentiles = (Map<String, Object>) customSlowItems.get(0).get("basePercentiles");
        assertNotNull(basePercentiles);
        assertEquals(120.0, ((Number) basePercentiles.get("p50")).doubleValue(), 0.001);
        assertEquals(340.0, ((Number) basePercentiles.get("p90")).doubleValue(), 0.001);
        assertNull(customSlowItems.get(0).get("baseP95"));

        // Case B: empty runtimePercentiles (<runtimePercentiles/>) and no percentile tags
        final File emptyPctDir = tempFolder.newFolder("empty-pct-report");
        final String emptyXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>EmptyPct</projectName>
              </configuration>
              <testReportConfig>
                <runtimePercentiles/>
                <stackTraceHighlightExclude/>
              </testReportConfig>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 12:10:00 UTC</endTime>
                <duration>600</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests>
                <request>
                  <name>Home</name>
                  <count>100</count>
                  <mean>150.0</mean>
                </request>
              </requests>
              <slowestRequests>
                <request>
                  <name>Home</name>
                  <runtime>2500</runtime>
                  <time>2026-08-31 12:05:00 UTC</time>
                  <httpMethod>GET</httpMethod>
                  <responseCode>200</responseCode>
                </request>
              </slowestRequests>
              <errors/>
              <events/>
              <agents/>
            </testreport>
            """;
        Files.writeString(new File(emptyPctDir, "testreport.xml").toPath(), emptyXml, StandardCharsets.UTF_8);

        generator.generateReportBundles(emptyPctDir);

        final Map<String, Object> emptyMeta = readJsBundle(new File(emptyPctDir, "js/report-meta.js"), "XLT_META");
        @SuppressWarnings("unchecked")
        final Map<String, Object> emptyTrCfg = (Map<String, Object>) emptyMeta.get("testReportConfig");
        assertEquals(List.of(), emptyTrCfg.get("runtimePercentiles"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> emptyHighlight = (Map<String, Object>) emptyTrCfg.get("stackTraceHighlight");
        assertNotNull("Expected stackTraceHighlight when stackTraceHighlightExclude tag is present", emptyHighlight);
        assertNull(emptyHighlight.get("include"));
        assertEquals(List.of(), emptyHighlight.get("exclude"));

        // Verify legacy XML without stackTraceHighlight tags omits the stackTraceHighlight key
        @SuppressWarnings("unchecked")
        final Map<String, Object> legacyTrCfg = (Map<String, Object>) customTrCfg.get("stackTraceHighlight");
        assertNull("Expected stackTraceHighlight to be omitted when XML tags are absent", legacyTrCfg);

        final Map<String, Object> emptySlowest = readJsBundle(new File(emptyPctDir, "js/slowest-requests-data.js"), "XLT_SLOWEST_REQUESTS");
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> emptySlowItems = (List<Map<String, Object>>) emptySlowest.get("items");
        assertEquals(1, emptySlowItems.size());
        assertNull(emptySlowItems.get(0).get("basePercentiles"));
        assertNull(emptySlowItems.get(0).get("baseP95"));
        assertFalse("Non-XTC report should omit xtc metadata", emptyMeta.containsKey("xtc"));
    }

    @Test
    public void generateReportBundles_emitsOptionalXtcMetadataWhenOrganizationPresent() throws Exception
    {
        final File reportDir = tempFolder.newFolder("modern-xtc-meta");
        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>ACME Shop</projectName>
                <properties>
                  <property name="com.xceptance.xtc.organization" value="acme-org"/>
                  <property name="com.xceptance.xtc.project" value="demo-shop"/>
                  <property name="com.xceptance.xtc.loadtest.run.id" value="A12"/>
                  <property name="com.xceptance.xtc.loadtest.result.id" value="R42"/>
                  <property name="com.xceptance.xtc.loadtest.report.id" value="REP9"/>
                </properties>
              </configuration>
              <general>
                <startTime>2026-09-24 08:26:38 CEST</startTime>
                <endTime>2026-09-24 09:41:38 CEST</endTime>
                <duration>4500</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests/>
              <errors/>
              <events/>
              <agents/>
            </testreport>
            """;
        Files.writeString(new File(reportDir, "testreport.xml").toPath(), xml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(reportDir);

        final Map<String, Object> meta = readJsBundle(new File(reportDir, "js/report-meta.js"), "XLT_META");
        @SuppressWarnings("unchecked")
        final Map<String, Object> xtc = (Map<String, Object>) meta.get("xtc");
        assertNotNull("Expected xtc metadata block when com.xceptance.xtc.organization is set", xtc);
        assertEquals("acme-org", xtc.get("organization"));
        assertEquals("demo-shop", xtc.get("project"));
        assertEquals("A12", xtc.get("loadTestId"));
        assertEquals("R42", xtc.get("resultId"));
        assertEquals("REP9", xtc.get("reportId"));
    }

    @Test
    public void generateReportBundles_preservesAllCommentFormatsAndRating() throws Exception
    {
        final File reportDir = tempFolder.newFolder("comments-and-rating");
        final String plainComment = "Plain text comment";
        final String htmlListComment = "<ul><li>First bullet</li><li>Second bullet</li></ul>";
        final String xtcComment = "<div class=\"xtc-comment\"><div class=\"name\"><strong>50% load</strong></div><p class=\"description\">Details</p></div>";
        final String markdownComment = "<div class=\"markdown\"><h1>Title</h1>\n"
                                       + "<table><thead><tr><th>Col</th></tr></thead><tbody><tr><td>Val</td></tr></tbody></table>\n"
                                       + "<pre><code>line 1\nline 2</code></pre>\n"
                                       + "<blockquote><p>Quoted</p></blockquote>\n"
                                       + "<p><del>old</del></p></div>";
        final String ratingEval = "<div class=\"markdown\"><h3>Summary</h3>\n<p>Good</p></div>";

        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>CommentCheck</projectName>
                <comments>
                  <string>%s</string>
                  <string>%s</string>
                  <string>%s</string>
                  <string>%s</string>
                </comments>
                <rating>
                  <score>A+</score>
                  <summary>All SLAs met.</summary>
                  <evaluation>%s</evaluation>
                </rating>
              </configuration>
              <general>
                <startTime>2026-09-24 08:26:38 CEST</startTime>
                <endTime>2026-09-24 09:41:38 CEST</endTime>
                <duration>4500</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests/>
              <errors/>
              <events/>
              <agents/>
            </testreport>
            """.formatted(escapeXmlText(plainComment), escapeXmlText(htmlListComment),
                          escapeXmlText(xtcComment), escapeXmlText(markdownComment), escapeXmlText(ratingEval));
        Files.writeString(new File(reportDir, "testreport.xml").toPath(), xml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(reportDir);

        final Map<String, Object> meta = readJsBundle(new File(reportDir, "js/report-meta.js"), "XLT_META");
        assertEquals("", meta.get("loadTestName"));
        final List<String> expectedComments = List.of(plainComment, htmlListComment, xtcComment, markdownComment);
        assertEquals(expectedComments, meta.get("comments"));

        final Map<String, Object> overview = readJsBundle(new File(reportDir, "js/overview-data.js"), "XLT_OVERVIEW");
        assertEquals(expectedComments, overview.get("comments"));

        @SuppressWarnings("unchecked")
        final Map<String, Object> rating = (Map<String, Object>) overview.get("rating");
        assertNotNull("Expected rating object in overview bundle", rating);
        assertEquals("A+", rating.get("score"));
        assertEquals("All SLAs met.", rating.get("summary"));
        assertEquals(ratingEval, rating.get("evaluation"));

        // Verify real fixture src/test/resources/testreport.xml with rich Markdown comment
        final File fixtureSrc = new File("src/test/resources/testreport.xml");
        assertTrue("Expected fixture file to exist: " + fixtureSrc, fixtureSrc.isFile());
        final File fixtureReportDir = tempFolder.newFolder("fixture-markdown-report");
        Files.copy(fixtureSrc.toPath(), new File(fixtureReportDir, "testreport.xml").toPath());
        generator.generateReportBundles(fixtureReportDir);

        final Map<String, Object> fixtureMeta = readJsBundle(new File(fixtureReportDir, "js/report-meta.js"), "XLT_META");
        assertEquals("", fixtureMeta.get("loadTestName"));

        final Map<String, Object> fixtureOverview = readJsBundle(new File(fixtureReportDir, "js/overview-data.js"), "XLT_OVERVIEW");
        @SuppressWarnings("unchecked")
        final List<String> fixtureComments = (List<String>) fixtureOverview.get("comments");
        assertEquals(1, fixtureComments.size());
        final String renderedMd = fixtureComments.get(0);
        assertTrue(renderedMd.contains("<div class=\"markdown\">"));
        assertTrue(renderedMd.contains("<h1>Headline 1</h1>"));
        assertTrue(renderedMd.contains("<table>"));
        assertTrue(renderedMd.contains("<pre><code>"));
        assertTrue(renderedMd.contains("<blockquote>"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testReportGeneratorConfigInMetaChartJsWrappersEmptyExceptionLegacyTimestampsAgentsAndLoadProfile() throws Exception
    {
        final File reportDir = tempFolder.newFolder("contract-report");
        final File chartsTxDir = new File(reportDir, "charts/transactions");
        final File chartsReqDir = new File(reportDir, "charts/requests");
        final File chartsAgentsDir = new File(reportDir, "charts/agents/ac01:8500");
        assertTrue(chartsTxDir.mkdirs());
        assertTrue(chartsReqDir.mkdirs());
        assertTrue(chartsAgentsDir.mkdirs());

        final String txSeriesJson = "[[1788177600000,120.5,80,210,1.5],[1788177660000,135.0,90,240,2.0]]";
        final String reqSeriesJson = "[[1788177600000,45.0,20,95,4.0]]";
        Files.writeString(new File(chartsTxDir, "TOrder.json").toPath(), txSeriesJson, StandardCharsets.UTF_8);
        Files.writeString(new File(chartsReqDir, "SubmitOrder.json").toPath(), reqSeriesJson, StandardCharsets.UTF_8);
        Files.write(new File(chartsAgentsDir, "CpuUsage.webp").toPath(), new byte[] { 'R', 'I', 'F', 'F' });

        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>ContractSuite</projectName>
                <reportGeneratorConfiguration>
                  <timeZoneLabel>Europe/Berlin</timeZoneLabel>
                  <timeZoneOffset>7200000</timeZoneOffset>
                  <slowestRequestsTotal>250</slowestRequestsTotal>
                  <slowestRequestsPerBucket>15</slowestRequestsPerBucket>
                  <slowestRequestsMinRuntime>2000</slowestRequestsMinRuntime>
                  <slowestRequestsMaxRuntime>300000</slowestRequestsMaxRuntime>
                  <dynamicChartsEnabled>true</dynamicChartsEnabled>
                </reportGeneratorConfiguration>
                <loadProfile>
                  <testCase>
                    <userName>TOrder</userName>
                    <testCaseClassName>com.acme.TOrder</testCaseClassName>
                    <numberOfUsers>12</numberOfUsers>
                    <numberOfUsersPercentage>100.0</numberOfUsersPercentage>
                    <numberOfIterations>0</numberOfIterations>
                    <arrivalRate>0</arrivalRate>
                    <initialDelay>10</initialDelay>
                    <warmUpPeriod>45</warmUpPeriod>
                    <rampUpPeriod>30</rampUpPeriod>
                    <measurementPeriod>300</measurementPeriod>
                    <shutdownPeriod>15</shutdownPeriod>
                    <actionThinkTime>1000</actionThinkTime>
                    <actionThinkTimeDeviation>200</actionThinkTimeDeviation>
                  </testCase>
                </loadProfile>
              </configuration>
              <general>
                <startTime>2026-08-31 12:00:00.345 UTC</startTime>
                <endTime>2026-08-31 12:05:00.7 UTC</endTime>
                <duration>300</duration>
              </general>
              <summary>
                <transactions><name>Totals</name><count>10</count><errors>3</errors><errorPercentage>30.0</errorPercentage></transactions>
                <agents><name>All Agents</name><transactions>10</transactions><transactionErrors>3</transactionErrors></agents>
              </summary>
              <transactions/>
              <actions/>
              <requests/>
              <agents>
                <agent>
                  <name>ac01:8500</name>
                  <transactions>10</transactions>
                  <transactionErrors>3</transactionErrors>
                </agent>
              </agents>
              <errors>
                <transactionErrorOverviewCharts>
                  <chart>
                    <id>0</id>
                    <title></title>
                  </chart>
                </transactionErrorOverviewCharts>
                <error>
                  <count>3</count>
                  <testCaseName>TOrder</testCaseName>
                  <actionName>PlaceOrder</actionName>
                  <message></message>
                  <trace>java.lang.NullPointerException
            \tat com.acme.TOrder.placeOrder(TOrder.java:42)</trace>
                  <detailChartID>1</detailChartID>
                </error>
              </errors>
            </testreport>
            """;
        Files.writeString(new File(reportDir, "testreport.xml").toPath(), xml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(reportDir);

        // 1. XLT_META.reportGeneratorConfig presence (matching XLT_CONFIG.reportGeneratorConfig)
        final Map<String, Object> meta = readJsBundle(new File(reportDir, "js/report-meta.js"), "XLT_META");
        final Map<String, Object> cfgBundle = readJsBundle(new File(reportDir, "js/config-data.js"), "XLT_CONFIG");
        final Map<String, Object> metaRgCfg = (Map<String, Object>) meta.get("reportGeneratorConfig");
        assertNotNull("Expected reportGeneratorConfig in XLT_META", metaRgCfg);
        assertEquals("Europe/Berlin", metaRgCfg.get("timeZoneLabel"));
        assertEquals(7_200_000L, ((Number) metaRgCfg.get("timeZoneOffset")).longValue());
        assertEquals(250L, ((Number) metaRgCfg.get("slowestRequestsTotal")).longValue());
        assertEquals(Boolean.TRUE, metaRgCfg.get("dynamicChartsEnabled"));
        assertEquals(Boolean.FALSE, metaRgCfg.get("requestHistogramChartsEnabled"));
        assertEquals(cfgBundle.get("reportGeneratorConfig"), metaRgCfg);

        // 2. Sharded charts/series/<section>-<n>.js generation, compact delta encoding, and loose .json cleanup
        final File txShard = new File(reportDir, "charts/series/transactions-0.js");
        final File reqShard = new File(reportDir, "charts/series/requests-0.js");
        assertTrue("Expected charts/series/transactions-0.js shard", txShard.isFile());
        assertTrue("Expected charts/series/requests-0.js shard", reqShard.isFile());
        assertFalse("Loose charts/transactions/TOrder.json must be removed after sharding",
                    new File(chartsTxDir, "TOrder.json").exists());
        assertFalse("Loose charts/requests/SubmitOrder.json must be removed after sharding",
                    new File(chartsReqDir, "SubmitOrder.json").exists());
        assertFalse("Per-chart charts/transactions/TOrder.js must not be created",
                    new File(chartsTxDir, "TOrder.js").exists());
        assertFalse("Per-chart charts/requests/SubmitOrder.js must not be created",
                    new File(chartsReqDir, "SubmitOrder.js").exists());
        assertEquals("window.__xltRegisterChartSeriesBatch&&window.__xltRegisterChartSeriesBatch("
                         + "{\"charts/transactions/TOrder.json\":{\"t0\":1788177600000,\"s\":1000,"
                         + "\"d\":[[0,120.5,80,210,1.5],[60,135.0,90,240,2.0]]}});\n",
                     Files.readString(txShard.toPath(), StandardCharsets.UTF_8));
        assertEquals("window.__xltRegisterChartSeriesBatch&&window.__xltRegisterChartSeriesBatch("
                         + "{\"charts/requests/SubmitOrder.json\":{\"t0\":1788177600000,\"s\":1000,"
                         + "\"d\":[[0,45.0,20,95,4.0]]}});\n",
                     Files.readString(reqShard.toPath(), StandardCharsets.UTF_8));

        final String escapedWrapper = ModernReportGenerator.buildChartSeriesJsWrapper("requests", "a\"b\\c", "[[1,2,1,3,1]]");
        assertEquals("window.__xltRegisterChartSeries&&window.__xltRegisterChartSeries(\"charts/requests/a\\\"b\\\\c.json\",[[1,2,1,3,1]]);\n",
                     escapedWrapper);

        // 3. Legacy fractional-second (.SSS and .S) timestamps
        final long expectedStartMs = Instant.parse("2026-08-31T12:00:00.345Z").toEpochMilli();
        final long expectedEndMs = Instant.parse("2026-08-31T12:05:00.700Z").toEpochMilli();
        assertEquals(expectedStartMs, ((Number) meta.get("startTimeMs")).longValue());
        assertEquals(expectedEndMs, ((Number) meta.get("endTimeMs")).longValue());

        // 4. Empty-message exception maps to t0.webp (overviewChartId = "0", chartId = "0")
        final Map<String, Object> errors = readJsBundle(new File(reportDir, "js/errors-data.js"), "XLT_ERRORS");
        final List<Map<String, Object>> incidents = (List<Map<String, Object>>) errors.get("incidents");
        assertEquals(1, incidents.size());
        assertEquals("", incidents.get(0).get("message"));
        assertEquals("0", incidents.get(0).get("overviewChartId"));
        assertEquals("1", incidents.get(0).get("detailChartId"));
        final List<Map<String, Object>> byMsg = (List<Map<String, Object>>) errors.get("overviewByMessage");
        assertEquals(1, byMsg.size());
        assertEquals("(No error message)", byMsg.get(0).get("message"));
        assertEquals("0", byMsg.get(0).get("chartId"));

        // 5. Agent chartBase raw directory resolution & agentChartsGenerated flag
        assertEquals(Boolean.TRUE, meta.get("chartsGenerated"));
        assertEquals(Boolean.TRUE, meta.get("agentChartsGenerated"));
        final Map<String, Object> agents = readJsBundle(new File(reportDir, "js/agents-data.js"), "XLT_AGENTS");
        assertEquals(Boolean.TRUE, agents.get("chartsGenerated"));
        final List<Map<String, Object>> agentItems = (List<Map<String, Object>>) agents.get("items");
        assertEquals(2, agentItems.size());
        assertEquals("All Agents", agentItems.get(0).get("chartBase"));
        assertEquals("ac01:8500", agentItems.get(1).get("chartBase"));

        // Simulate -noAgentCharts (delete charts/agents while charts/transactions remains)
        org.apache.commons.io.FileUtils.deleteDirectory(new File(reportDir, "charts/agents"));
        generator.generateReportBundles(reportDir);
        final Map<String, Object> metaNoAgentCharts = readJsBundle(new File(reportDir, "js/report-meta.js"), "XLT_META");
        final Map<String, Object> agentsNoCharts = readJsBundle(new File(reportDir, "js/agents-data.js"), "XLT_AGENTS");
        assertEquals(Boolean.TRUE, metaNoAgentCharts.get("chartsGenerated"));
        assertEquals(Boolean.FALSE, metaNoAgentCharts.get("agentChartsGenerated"));
        assertEquals(Boolean.FALSE, agentsNoCharts.get("chartsGenerated"));

        // 6. Load profile initialDelay, warmUpPeriod, shutdownPeriod, totalUsers, and totalArrivalRate
        final List<Map<String, Object>> lpItems = (List<Map<String, Object>>) cfgBundle.get("loadProfile");
        assertEquals(1, lpItems.size());
        final Map<String, Object> tc = lpItems.get(0);
        assertEquals(10L, ((Number) tc.get("initialDelay")).longValue());
        assertEquals(10L, ((Number) tc.get("initialDelaySec")).longValue());
        assertEquals("00:00:10", tc.get("initialDelayDisplay"));
        assertEquals(45L, ((Number) tc.get("warmUp")).longValue());
        assertEquals(45L, ((Number) tc.get("warmUpSec")).longValue());
        assertEquals("00:00:45", tc.get("warmUpDisplay"));
        assertEquals(15L, ((Number) tc.get("shutdown")).longValue());
        assertEquals(15L, ((Number) tc.get("shutdownSec")).longValue());
        assertEquals("00:00:15", tc.get("shutdownDisplay"));

        final Map<String, Object> lpTotals = (Map<String, Object>) cfgBundle.get("loadProfileTotals");
        assertEquals(12, ((Number) lpTotals.get("totalUsers")).intValue());
        assertEquals(0, ((Number) lpTotals.get("totalArrivalRate")).intValue());
        assertEquals("00:00:10", lpTotals.get("initialDelayDisplay"));
        assertEquals("00:00:45", lpTotals.get("warmUpDisplay"));
        assertEquals("00:00:15", lpTotals.get("shutdownDisplay"));
    }

    @Test
    public void testClassicVsModernChartDefaultsAndLinkToResultBrowsersDefault() throws Exception
    {
        final ReportGeneratorConfiguration modernCfg = new ReportGeneratorConfiguration(new Properties(), null, null);
        assertEquals(UiMode.MODERN, modernCfg.getUiMode());
        assertEquals(400, modernCfg.getChartHeight());
        assertEquals(0.5f, modernCfg.getChartCompressionFactor(), 0.0001f);
        assertFalse("linkToResultBrowsers must default to false", modernCfg.isGenerateErrorLinks());

        final Properties classicOverride = new Properties();
        classicOverride.setProperty(ReportGeneratorConfiguration.PROP_UI_MODE, "classic");
        final ReportGeneratorConfiguration classicCfg = new ReportGeneratorConfiguration(
            new Properties(), null, classicOverride);
        assertEquals(UiMode.CLASSIC, classicCfg.getUiMode());
        assertEquals(300, classicCfg.getChartHeight());
        assertEquals(0.0f, classicCfg.getChartCompressionFactor(), 0.0001f);
        assertFalse(classicCfg.isGenerateErrorLinks());

        // User charts.height override must take effect in modern mode (not shadowed by config/reportgenerator.properties)
        final Properties baseHeightOverride = new Properties();
        baseHeightOverride.setProperty("com.xceptance.xlt.reportgenerator.charts.height", "500");
        baseHeightOverride.setProperty("com.xceptance.xlt.reportgenerator.charts.compressionFactor", "0.75");
        final ReportGeneratorConfiguration modernBaseOverride = new ReportGeneratorConfiguration(
            new Properties(), null, baseHeightOverride);
        assertEquals(500, modernBaseOverride.getChartHeight());
        assertEquals(0.75f, modernBaseOverride.getChartCompressionFactor(), 0.0001f);

        // Explicit charts.modern.height takes precedence in modern mode without eagerly parsing invalid classic value
        final Properties modernSpecific = new Properties();
        modernSpecific.setProperty("com.xceptance.xlt.reportgenerator.charts.height", "not-an-int");
        modernSpecific.setProperty("com.xceptance.xlt.reportgenerator.charts.modern.height", "450");
        modernSpecific.setProperty("com.xceptance.xlt.reportgenerator.charts.compressionFactor", "not-a-double");
        modernSpecific.setProperty("com.xceptance.xlt.reportgenerator.charts.modern.compressionFactor", "0.65");
        final ReportGeneratorConfiguration modernSpecificCfg = new ReportGeneratorConfiguration(
            new Properties(), null, modernSpecific);
        assertEquals(450, modernSpecificCfg.getChartHeight());
        assertEquals(0.65f, modernSpecificCfg.getChartCompressionFactor(), 0.0001f);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testUpdateScorecardAutoDetectsUiModeAndPreservesPdfLinks() throws Exception
    {
        final String minimalTestReportXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration><projectName>ScoreShop</projectName></configuration>
              <general>
                <startTime>2026-06-01 12:00:00 UTC</startTime>
                <endTime>2026-06-01 12:05:00 UTC</endTime>
                <duration>300</duration>
              </general>
              <summary>
                <transactions>
                  <name>Totals</name><count>100</count><errors>0</errors><errorPercentage>0</errorPercentage>
                  <mean>200</mean><min>100</min><max>500</max><median>190</median>
                </transactions>
              </summary>
            </testreport>
            """;
        final String scorecardConfigJson = """
            {
              "version": 2,
              "selectors": [
                { "id": "txMean", "expression": "/testreport/summary/transactions/mean" }
              ],
              "rules": [
                {
                  "id": "r1",
                  "name": "Tx Mean OK",
                  "enabled": true,
                  "failsTest": true,
                  "checks": [ { "selectorId": "txMean", "condition": "< 500" } ],
                  "points": 100
                }
              ],
              "groups": [
                { "id": "g1", "name": "Latency", "description": "SLA checks", "enabled": true, "failsTest": false, "mode": "allPassed", "rules": ["r1"] }
              ],
              "ratings": [
                { "id": "pass", "name": "Pass", "enabled": true, "value": 100.0, "failsTest": false }
              ]
            }
            """;

        // 1) Classic report dir (css/default.css present, no js/report-meta.js) + load-report.pdf under default ui=modern
        final File classicDir = tempFolder.newFolder("classic-scorecard-update");
        assertTrue(new File(classicDir, "css").mkdirs());
        assertTrue(new File(classicDir, "config").mkdirs());
        Files.writeString(new File(classicDir, "css/default.css").toPath(), "body {}", StandardCharsets.UTF_8);
        Files.writeString(new File(classicDir, XltConstants.LOAD_REPORT_XML_FILENAME).toPath(), minimalTestReportXml,
                          StandardCharsets.UTF_8);
        Files.writeString(new File(classicDir, "config/scorecard-config.json").toPath(), scorecardConfigJson,
                          StandardCharsets.UTF_8);
        Files.writeString(new File(classicDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).toPath(), "%PDF-1.4\n",
                          StandardCharsets.UTF_8);

        final Properties scProps = new Properties();
        scProps.setProperty("com.xceptance.xlt.scorecard.config", "scorecard-config.json");
        final ReportGenerator classicRg = new ReportGenerator(
            VFS.getManager().resolveFile(classicDir.toURI()), classicDir, true, false, null, scProps, null, null, null, null);
        classicRg.updateScorecard();

        assertFalse("Classic report must NOT be overwritten with modern js/report-meta.js",
                    new File(classicDir, "js/report-meta.js").exists());
        assertTrue("Classic scorecard.html must exist", new File(classicDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).isFile());
        final String classicScHtml = Files.readString(new File(classicDir, XltConstants.SCORECARD_REPORT_HTML_FILENAME).toPath(),
                                                      StandardCharsets.UTF_8);
        assertTrue("Classic scorecard.html must preserve load-report.pdf nav link",
                   classicScHtml.contains(PdfReportGenerator.DEFAULT_PDF_FILENAME));

        // 2) Modern report dir (js/report-meta.js present) + load-report.pdf under explicit ui=classic
        final File modernDir = tempFolder.newFolder("modern-scorecard-update");
        assertTrue(new File(modernDir, "config").mkdirs());
        Files.writeString(new File(modernDir, XltConstants.LOAD_REPORT_XML_FILENAME).toPath(), minimalTestReportXml,
                          StandardCharsets.UTF_8);
        Files.writeString(new File(modernDir, "config/scorecard-config.json").toPath(), scorecardConfigJson,
                          StandardCharsets.UTF_8);
        Files.writeString(new File(modernDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).toPath(), "%PDF-1.4\n",
                          StandardCharsets.UTF_8);
        new ModernReportGenerator().generateReportBundles(modernDir);
        assertTrue(new File(modernDir, "js/report-meta.js").isFile());

        final Properties forceClassicUi = new Properties();
        forceClassicUi.setProperty(ReportGeneratorConfiguration.PROP_UI_MODE, "classic");
        forceClassicUi.setProperty("com.xceptance.xlt.scorecard.config", "scorecard-config.json");
        final ReportGenerator modernRg = new ReportGenerator(
            VFS.getManager().resolveFile(modernDir.toURI()), modernDir, true, false, null, forceClassicUi, null, null, null, null);
        modernRg.updateScorecard();

        assertTrue("Modern scorecard data bundle must be emitted even when global ui=classic",
                   new File(modernDir, "js/scorecard-data.js").isFile());
        final Map<String, Object> modernMeta = readJsBundle(new File(modernDir, "js/report-meta.js"), "XLT_META");
        assertEquals(Boolean.TRUE, modernMeta.get("pdfReportGenerated"));
        final Map<String, Object> scSummary = (Map<String, Object>) modernMeta.get("scorecard");
        assertEquals(Boolean.TRUE, scSummary.get("present"));
        assertEquals("PASSED", scSummary.get("result"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testWindowsCustomLogPathsDuplicateAgentKeysAndCommentEntityUnescaping() throws Exception
    {
        final File reportDir = tempFolder.newFolder("win-logs-agents");
        final File logsDir = new File(reportDir, "custom_data_logs");
        assertTrue(logsDir.mkdirs());
        Files.writeString(new File(logsDir, "order_ids.zip").toPath(), "PK", StandardCharsets.UTF_8);

        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>WinPathSuite</projectName>
                <comments>
                  <string>&lt;div class="name"&gt;Release &amp;amp; SLA &amp;le; 200 ms (err &lt; 1% and rps &gt; 50)&lt;/div&gt;</string>
                </comments>
              </configuration>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 12:05:00 UTC</endTime>
                <duration>300</duration>
              </general>
              <summary>
                <agents><name>All Agents</name><transactions>20</transactions></agents>
              </summary>
              <transactions/>
              <actions/>
              <requests/>
              <errors/>
              <events/>
              <customLogs>
                <customLog>
                  <scope>order_ids</scope>
                  <path>custom_data_logs\\order_ids.zip</path>
                  <size>2</size>
                </customLog>
              </customLogs>
              <agents>
                <agent><name>Agent</name><transactions>10</transactions></agent>
                <agent><name>Agent</name><transactions>10</transactions></agent>
              </agents>
            </testreport>
            """;
        Files.writeString(new File(reportDir, "testreport.xml").toPath(), xml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(reportDir);

        // 1. Windows backslash custom log path normalized without duplicate disk entry
        final Map<String, Object> cvBundle = readJsBundle(new File(reportDir, "js/custom-values-data.js"), "XLT_CUSTOM_VALUES");
        final List<Map<String, Object>> logs = (List<Map<String, Object>>) cvBundle.get("logs");
        assertEquals("Windows backslash path must not duplicate custom_data_logs entry", 1, logs.size());
        assertEquals("order_ids.zip", logs.get(0).get("name"));
        assertEquals("custom_data_logs/order_ids.zip", logs.get(0).get("path"));

        // 2. Duplicate <agent><name>Agent</name> receives distinct keys
        final Map<String, Object> agentsBundle = readJsBundle(new File(reportDir, "js/agents-data.js"), "XLT_AGENTS");
        final List<Map<String, Object>> agents = (List<Map<String, Object>>) agentsBundle.get("items");
        assertEquals(3, agents.size());
        assertEquals("All Agents", agents.get(0).get("key"));
        assertEquals("Agent", agents.get(1).get("key"));
        assertEquals("Agent#2", agents.get(2).get("key"));

        // 3. extractCommentHeadline preserves "< 1% and rps > 50" and unescapes HTML entities
        assertEquals("Release & SLA \u2264 200 ms (err < 1% and rps > 50)",
                     ModernReportGenerator.extractCommentHeadline(List.of(
                         "<div class=\"name\">Release &amp; SLA &le; 200 ms (err < 1% and rps > 50)</div>")));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testChartSeriesShardingMultiShardAndIdempotentRegeneration() throws Exception
    {
        final File reportDir = tempFolder.newFolder("sharded-series-report");
        final File chartsReqDir = new File(reportDir, "charts/requests");
        assertTrue(chartsReqDir.mkdirs());

        // Three request series (including sub-second timestamps in ReqB and empty array in ReqC)
        final String reqA = "[[1788177600000,100,80,120,2],[1788177605000,200,150,250,3],[1788177610000,300,250,350,4]]";
        final String reqB = "[[1788177600000,50,40,60,1],[1788177600250,75,60,90,2]]";
        final String reqC = "[]";
        Files.writeString(new File(chartsReqDir, "ReqA.json").toPath(), reqA, StandardCharsets.UTF_8);
        Files.writeString(new File(chartsReqDir, "ReqA.js").toPath(), "/* legacy wrapper */", StandardCharsets.UTF_8);
        Files.writeString(new File(chartsReqDir, "ReqB.json").toPath(), reqB, StandardCharsets.UTF_8);
        Files.writeString(new File(chartsReqDir, "ReqC.json").toPath(), reqC, StandardCharsets.UTF_8);

        // Pre-seed a stale higher-numbered shard to verify cleanup
        final File seriesDir = new File(reportDir, "charts/series");
        assertTrue(seriesDir.mkdirs());
        final File staleShard = new File(seriesDir, "requests-99.js");
        Files.writeString(staleShard.toPath(), "// stale", StandardCharsets.UTF_8);

        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration><projectName>ShardTest</projectName></configuration>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 12:01:00 UTC</endTime>
                <duration>60</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests>
                <request><name>ReqA</name><count>10</count><mean>200</mean></request>
                <request><name>ReqB</name><count>5</count><mean>62</mean></request>
                <request><name>ReqC</name><count>0</count><mean>0</mean></request>
              </requests>
            </testreport>
            """;
        Files.writeString(new File(reportDir, "testreport.xml").toPath(), xml, StandardCharsets.UTF_8);

        // Small shard cap forces splitting across multiple shards
        final ModernReportGenerator generator = new ModernReportGenerator(240);
        generator.generateReportBundles(reportDir);

        assertFalse("Stale shard requests-99.js must be deleted", staleShard.exists());
        assertFalse("Loose ReqA.json must be deleted", new File(chartsReqDir, "ReqA.json").exists());
        assertFalse("Legacy ReqA.js wrapper must be deleted", new File(chartsReqDir, "ReqA.js").exists());
        assertFalse("Loose ReqB.json must be deleted", new File(chartsReqDir, "ReqB.json").exists());
        assertFalse("Loose ReqC.json must be deleted", new File(chartsReqDir, "ReqC.json").exists());

        final File shard0 = new File(seriesDir, "requests-0.js");
        final File shard1 = new File(seriesDir, "requests-1.js");
        assertTrue("Expected requests-0.js", shard0.isFile());
        assertTrue("Expected requests-1.js", shard1.isFile());

        // Verify ReqB uses millisecond scale (s:1) due to 250ms delta
        final String allShardsText = Files.readString(shard0.toPath(), StandardCharsets.UTF_8)
                                     + Files.readString(shard1.toPath(), StandardCharsets.UTF_8)
                                     + (new File(seriesDir, "requests-2.js").isFile()
                                        ? Files.readString(new File(seriesDir, "requests-2.js").toPath(), StandardCharsets.UTF_8)
                                        : "");
        assertTrue("Expected sub-second ReqB to use s:1", allShardsText.contains("\"s\":1,\"d\":[[0,50,40,60,1],[250,75,60,90,2]]"));
        assertTrue("Expected empty ReqC to be encoded as []", allShardsText.contains("\"charts/requests/ReqC.json\":[]"));

        final Map<String, Object> reqBundle1 = readJsBundle(new File(reportDir, "js/requests-data.js"), "XLT_REQUESTS");
        final List<Map<String, Object>> items1 = (List<Map<String, Object>>) reqBundle1.get("items");
        assertEquals(3, items1.size());
        assertEquals("charts/series/requests-0.js", items1.get(0).get("seriesShard"));
        assertEquals("charts/series/requests-1.js", items1.get(1).get("seriesShard"));
        assertEquals(List.of(100.0, 200.0, 300.0), items1.get(0).get("spark"));
        assertEquals(List.of(50.0, 75.0), items1.get(1).get("spark"));
        assertEquals(List.of(), items1.get(2).get("spark"));

        // Re-running generateReportBundles with ONLY shards present must be 100% idempotent
        generator.generateReportBundles(reportDir);

        final Map<String, Object> reqBundle2 = readJsBundle(new File(reportDir, "js/requests-data.js"), "XLT_REQUESTS");
        assertEquals("Re-generating from existing shards must preserve seriesShard and sparklines identically",
                     reqBundle1, reqBundle2);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testScorecardNamedSelectorsRefIdBlankErrorAndEffectiveChartDimensions() throws Exception
    {
        final File reportDir = tempFolder.newFolder("rgcfg-and-scorecard-refid");
        final String testXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>CfgDimTest</projectName>
                <reportGeneratorConfiguration>
                  <timeZoneLabel>UTC</timeZoneLabel>
                  <timeZoneOffset>0</timeZoneOffset>
                  <chartWidth>1200</chartWidth>
                  <chartHeight>520</chartHeight>
                </reportGeneratorConfiguration>
                <properties>
                  <property name="com.xceptance.xlt.reportgenerator.charts.width" value="777"/>
                  <property name="com.xceptance.xlt.reportgenerator.charts.height" value="333"/>
                </properties>
              </configuration>
              <general>
                <startTime>2026-08-31 12:00:00 UTC</startTime>
                <endTime>2026-08-31 12:01:00 UTC</endTime>
                <duration>60</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests/>
            </testreport>
            """;
        final String scorecardXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <scorecard>
              <configuration>
                <selectors>
                  <selector id="sel1">//transactions/transaction/mean</selector>
                </selectors>
                <rules>
                  <rule id="r1" name="Mean Rule" enabled="true" failsTest="true">
                    <checks>
                      <check>
                        <selector ref-id="sel1"/>
                        <condition>&lt;= 500</condition>
                      </check>
                    </checks>
                  </rule>
                </rules>
                <groups>
                  <group id="g1" name="Core" enabled="true"/>
                </groups>
              </configuration>
              <outcome testFailed="false" points="0" totalPoints="10" pointsPercentage="0">
                <groups>
                  <group ref-id="g1" points="0" totalPoints="10">
                    <result>PASSED</result>
                    <rules>
                      <rule ref-id="r1">
                        <result>PASSED</result>
                        <value>120</value>
                      </rule>
                    </rules>
                  </group>
                </groups>
              </outcome>
            </scorecard>
            """;
        final File xmlFile = new File(reportDir, "testreport.xml");
        final File scFile = new File(reportDir, "scorecard.xml");
        Files.writeString(xmlFile.toPath(), testXml, StandardCharsets.UTF_8);
        Files.writeString(scFile.toPath(), scorecardXml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        generator.generateReportBundles(xmlFile, reportDir, scFile, false);

        final Map<String, Object> cfgBundle = readJsBundle(new File(reportDir, "js/config-data.js"), "XLT_CONFIG");
        final Map<String, Object> rgCfg = (Map<String, Object>) cfgBundle.get("reportGeneratorConfig");
        assertEquals(1200, ((Number) rgCfg.get("chartWidth")).intValue());
        assertEquals(520, ((Number) rgCfg.get("chartHeight")).intValue());

        final Map<String, Object> scBundle = readJsBundle(new File(reportDir, "js/scorecard-data.js"), "XLT_SCORECARD");
        final List<Map<String, Object>> rules = (List<Map<String, Object>>) scBundle.get("rules");
        assertEquals(1, rules.size());
        assertEquals(List.of("//transactions/transaction/mean"), rules.get(0).get("selectors"));

        // Blank <error><message/></error> must still report verdict ERROR instead of PASSED
        final String blankErrSc = """
            <?xml version="1.0" encoding="UTF-8"?>
            <scorecard>
              <configuration/>
              <outcome testFailed="false" points="0" totalPoints="0" pointsPercentage="0">
                <error><message/><log>IO failure</log></error>
              </outcome>
            </scorecard>
            """;
        Files.writeString(scFile.toPath(), blankErrSc, StandardCharsets.UTF_8);
        generator.updateScorecardBundles(scFile, reportDir, null, false);
        final Map<String, Object> errScBundle = readJsBundle(new File(reportDir, "js/scorecard-data.js"), "XLT_SCORECARD");
        assertEquals("ERROR", errScBundle.get("result"));
        assertEquals("IO failure", errScBundle.get("errorMessage"));
    }

    private static String escapeXmlText(final String raw)
    {
        return raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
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
}