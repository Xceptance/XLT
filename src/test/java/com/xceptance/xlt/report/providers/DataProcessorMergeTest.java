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
package com.xceptance.xlt.report.providers;

import java.awt.Color;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.annotations.XYPointerAnnotation;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.ValueMarker;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.ui.Layer;
import org.jfree.chart.ui.TextAnchor;
import org.jfree.data.xy.XYIntervalSeries;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.xceptance.xlt.api.engine.ActionData;
import com.xceptance.xlt.api.engine.CustomValue;
import com.xceptance.xlt.api.engine.Data;
import com.xceptance.xlt.api.engine.RequestData;
import com.xceptance.xlt.api.engine.TransactionData;
import com.xceptance.xlt.api.engine.WebVitalData;
import com.xceptance.xlt.api.report.AbstractReportProvider;
import com.xceptance.xlt.api.report.PostProcessedDataContainer;
import com.xceptance.xlt.report.labelingrules.LabelingRule;
import com.xceptance.xlt.report.util.FixedSizeHistogramDoubleValueSet;
import com.xceptance.xlt.report.util.TaskManager;

/**
 * Tests the processing, URL deduplication, chart generation, and worker-to-master merge behavior
 * of {@link RequestDataProcessor}, {@link AbstractDataProcessorBasedReportProvider}, and sibling timer processors.
 */
public class DataProcessorMergeTest
{
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    private static final class ConfigurableTestReportConfiguration extends DummyReportGeneratorConfiguration
    {
        private int[] customBoundaries;
        private List<LabelingRule> customRules = Collections.emptyList();

        ConfigurableTestReportConfiguration() throws java.io.IOException
        {
            super();
        }

        void setRuntimeIntervalBoundaries(final int[] boundaries)
        {
            this.customBoundaries = boundaries;
        }

        void setLabelingRules(final List<LabelingRule> rules)
        {
            this.customRules = rules;
        }

        @Override
        public int[] getRuntimeIntervalBoundaries()
        {
            return customBoundaries != null ? customBoundaries : super.getRuntimeIntervalBoundaries();
        }

        @Override
        public List<LabelingRule> getLabelingRules()
        {
            return customRules;
        }
    }

    private ConfigurableTestReportConfiguration config;
    private RequestsReportProvider requestsProvider;
    private TransactionsReportProvider transactionsProvider;
    private ActionsReportProvider actionsProvider;

    @Before
    public void setUp() throws Exception
    {
        config = new ConfigurableTestReportConfiguration();
        config.setChartStartTime(1_000L);
        config.setChartEndTime(21_000L); // 20 seconds duration
        config.setReportDirectory(tempFolder.newFolder("report"));
        config.setLabelingRules(List.of(new LabelingRule("ReqLabel", "R", "Req.*", null, true, null, null)));

        requestsProvider = new RequestsReportProvider();
        requestsProvider.setConfiguration(config);

        transactionsProvider = new TransactionsReportProvider();
        transactionsProvider.setConfiguration(config);

        actionsProvider = new ActionsReportProvider();
        actionsProvider.setConfiguration(config);
    }

    /**
     * Creates a synthetic RequestData record whose network timing and byte counters vary with {@code seq}
     * so merging two processors alters min, max, mean, and standard deviation of every sub-statistic.
     */
    private RequestData createRequest(final String name, final long time, final int runTime, final boolean failed,
                                      final int responseCode, final int bytesReceived, final String url, final int seq)
    {
        final RequestData req = new RequestData(name);
        req.setTime(time);
        req.setRunTime(runTime);
        req.setFailed(failed);
        req.setResponseCode(responseCode);
        req.setBytesReceived(bytesReceived);
        req.setBytesSent(64 + seq * 3);
        req.setUrl(url);
        req.setDnsTime(2 + seq);
        req.setConnectTime(5 + seq * 2);
        req.setSendTime(3 + seq);
        req.setServerBusyTime(10 + seq * 3);
        req.setReceiveTime(8 + seq * 2);
        req.setTimeToFirstBytes(15 + seq * 4);
        req.setTimeToLastBytes(runTime + seq);
        return req;
    }

    private RequestData createRequest(final String name, final long time, final int runTime, final boolean failed,
                                      final int responseCode, final int bytesReceived, final String url)
    {
        return createRequest(name, time, runTime, failed, responseCode, bytesReceived, url, 1);
    }

    private TransactionData createTransaction(final String name, final long time, final int runTime, final boolean failed)
    {
        final TransactionData txn = new TransactionData(name);
        txn.setTime(time);
        txn.setRunTime(runTime);
        txn.setFailed(failed);
        return txn;
    }

    private ActionData createAction(final String name, final long time, final int runTime, final boolean failed)
    {
        final ActionData act = new ActionData(name);
        act.setTime(time);
        act.setRunTime(runTime);
        act.setFailed(failed);
        return act;
    }

    /**
     * Verifies that merging two {@link RequestDataProcessor} instances produces the exact same
     * report statistics, segmentation intervals, chart files, and labeling rules as a single processor
     * that observed the combined stream, while evacuating the worker processor's URL structures.
     */
    @Test
    public void testRequestDataProcessorMerge() throws Exception
    {
        final RequestDataProcessor p1 = new RequestDataProcessor("Req1", requestsProvider);
        final RequestDataProcessor p2 = new RequestDataProcessor("Req1", requestsProvider, true);
        final RequestDataProcessor pExpected = new RequestDataProcessor("Req1", requestsProvider, true);

        // Verify constructor setup: chart/csv subdirectories, capping info, and bounded histogram max value
        Assert.assertEquals("requests", p1.getChartDir().getName());
        Assert.assertEquals("requests", p1.getCsvDir().getName());
        Assert.assertSame(config.getRequestChartCappingInfo(), p1.getChartCappingInfo());
        final int[] defaultBounds = config.getRuntimeIntervalBoundaries();
        final double expectedMaxVal = ((double) defaultBounds[defaultBounds.length - 1]) * 101 / 100;
        Assert.assertEquals(expectedMaxVal, p1.runTimeHistogramValueSet.getMaxValue(), 0.0001);

        // Feed batch 1 to p1 (6 distinct URLs so p1 has fewer than MAXIMUM_NUMBER_OF_URLS=10 before merge)
        for (int i = 0; i < 50; i++)
        {
            final RequestData req = createRequest("Req1", 1000L + i * 100, 100 + i * 25, i % 10 == 0,
                                                  i % 10 == 0 ? 500 : 200, 1024 + i * 10, "http://host/path" + (i % 6), i + 10);
            p1.processDataRecord(req);
            pExpected.processDataRecord(req);
        }

        // Feed batch 2 to p2 (includes smaller seq=0..19 values and larger seq=50..99 values so both min and max change on merge,
        // and 10 sample URLs path4..path13 so merge adds 4 new sample URLs to p1 and then hits the MAXIMUM_NUMBER_OF_URLS=10 break)
        for (int i = 0; i < 70; i++)
        {
            final int seq = (i < 20) ? i : (i + 50);
            final RequestData req = createRequest("Req1", 6000L + i * 100, 50 + i * 60, i % 7 == 0,
                                                  i % 7 == 0 ? 503 : 200, 500 + i * 20, "http://host/path" + (4 + (i % 30)), seq);
            p2.processDataRecord(req);
            pExpected.processDataRecord(req);
        }

        // Merge p2 into p1
        p1.merge(p2);

        // Verify p2's URL state was evacuated during merge so worker memory is released
        Assert.assertNull(p2.distinctUrlHashes);
        Assert.assertEquals(0, p2.getDistinctUrlCount());
        Assert.assertTrue(((RequestReport) p2.createTimerReport(false)).urls.list.isEmpty());

        // Verify responseSizeValueSet and runTimeHistogramValueSet merged accurately and actually recorded all 120 values
        Assert.assertEquals(120, p1.responseSizeValueSet.getValueCount());
        Assert.assertEquals(pExpected.responseSizeValueSet.getValueCount(), p1.responseSizeValueSet.getValueCount());
        Assert.assertArrayEquals(pExpected.responseSizeValueSet.getValues(), p1.responseSizeValueSet.getValues());
        int totalHistogramBins = 0;
        for (final int binCount : p1.runTimeHistogramValueSet.getCountPerBin())
        {
            totalHistogramBins += binCount;
        }
        Assert.assertEquals(120, totalHistogramBins);
        Assert.assertArrayEquals(pExpected.runTimeHistogramValueSet.getCountPerBin(), p1.runTimeHistogramValueSet.getCountPerBin());

        final RequestReport rActual = (RequestReport) p1.createTimerReport(true);
        final RequestReport rExpected = (RequestReport) pExpected.createTimerReport(true);

        // Wait for asynchronous chart generation tasks to finish and verify chart files on disk
        TaskManager.getInstance().waitForAllTasksToComplete();
        final File responseSizeChartFile = new File(p1.getChartDir(), "Req1_ResponseSize.webp");
        final File histogramChartFile = new File(p1.getChartDir(), "Req1_Histogram.webp");
        Assert.assertTrue("Expected ResponseSize chart file to be generated", responseSizeChartFile.isFile() && responseSizeChartFile.length() > 0);
        Assert.assertTrue("Expected Histogram chart file to be generated", histogramChartFile.isFile() && histogramChartFile.length() > 0);

        Assert.assertEquals("Count mismatch", rExpected.count, rActual.count);
        Assert.assertEquals("Errors mismatch", rExpected.errors, rActual.errors);
        Assert.assertEquals("Min runtime mismatch", rExpected.min, rActual.min);
        Assert.assertEquals("Max runtime mismatch", rExpected.max, rActual.max);
        Assert.assertEquals("Mean runtime mismatch", rExpected.mean.doubleValue(), rActual.mean.doubleValue(), 0.001);

        // Verify labeling rules were applied
        Assert.assertEquals("ReqLabel", rActual.labels);

        // Verify segmentation counts and percentages per interval
        Assert.assertTrue(rActual.countPerInterval.length > 0);
        Assert.assertArrayEquals(rExpected.countPerInterval, rActual.countPerInterval);
        Assert.assertArrayEquals(rExpected.percentagePerInterval, rActual.percentagePerInterval);
        int sumIntervals = 0;
        for (int n = 0; n < rActual.countPerInterval.length; n++)
        {
            sumIntervals += rActual.countPerInterval[n];
            Assert.assertNotNull(rActual.percentagePerInterval[n]);
        }
        Assert.assertTrue(sumIntervals > 0);

        // Verify extended statistics (bytesSent and bytesReceived) including rates per second/minute/hour/day
        assertExtendedStatisticsEquals("bytesSent", rExpected.bytesSent, rActual.bytesSent, 20L);
        assertExtendedStatisticsEquals("bytesReceived", rExpected.bytesReceived, rActual.bytesReceived, 20L);

        // Verify all 7 network timing sub-statistics (min, max, mean, deviation)
        assertStatisticsEquals("dnsTime", rExpected.dnsTime, rActual.dnsTime);
        assertStatisticsEquals("connectTime", rExpected.connectTime, rActual.connectTime);
        assertStatisticsEquals("sendTime", rExpected.sendTime, rActual.sendTime);
        assertStatisticsEquals("serverBusyTime", rExpected.serverBusyTime, rActual.serverBusyTime);
        assertStatisticsEquals("receiveTime", rExpected.receiveTime, rActual.receiveTime);
        assertStatisticsEquals("timeToFirstBytes", rExpected.timeToFirstBytes, rActual.timeToFirstBytes);
        assertStatisticsEquals("timeToLastBytes", rExpected.timeToLastBytes, rActual.timeToLastBytes);

        // Check distinct URLs count and sample URL cap (6 from p1 + 4 from p2 = 10 max, 34 distinct total: path0..path33)
        Assert.assertEquals(34, rActual.urls.total);
        Assert.assertEquals("Distinct URLs mismatch", rExpected.urls.total, rActual.urls.total);
        Assert.assertEquals(10, rActual.urls.list.size());
    }

    private void assertExtendedStatisticsEquals(final String label, final ExtendedStatisticsReport expected,
                                                final ExtendedStatisticsReport actual, final long expectedDurationSec)
    {
        assertStatisticsEquals(label, expected, actual);
        Assert.assertEquals(label + " totalCount", expected.totalCount, actual.totalCount);
        Assert.assertTrue(label + " totalCount > 0", actual.totalCount.longValue() > 0);

        final double sum = actual.totalCount.doubleValue();
        Assert.assertEquals(label + " countPerSecond", sum / expectedDurationSec, actual.countPerSecond.doubleValue(), 0.2);
        Assert.assertEquals(label + " countPerMinute", sum * 60.0 / expectedDurationSec, actual.countPerMinute.doubleValue(), 0.2);
        Assert.assertEquals(label + " countPerHour", sum * 3600.0 / expectedDurationSec, actual.countPerHour.doubleValue(), 0.2);
        Assert.assertEquals(label + " countPerDay", sum * 86400.0 / expectedDurationSec, actual.countPerDay.doubleValue(), 0.2);
    }

    private void assertStatisticsEquals(final String label, final StatisticsReport expected, final StatisticsReport actual)
    {
        Assert.assertEquals(label + " min", expected.min, actual.min);
        Assert.assertEquals(label + " max", expected.max, actual.max);
        Assert.assertTrue(label + " min < max", actual.min < actual.max);
        Assert.assertEquals(label + " mean", expected.mean.doubleValue(), actual.mean.doubleValue(), 0.001);
        Assert.assertEquals(label + " deviation", expected.deviation.doubleValue(), actual.deviation.doubleValue(), 0.001);
        Assert.assertTrue(label + " deviation > 0", actual.deviation.doubleValue() > 0.0);
    }

    /**
     * Directly verifies {@link RequestDataProcessor#createHistogramChart} both with and without
     * runtime segmentation boundaries, checking axis bounds, domain markers, and pointer annotations.
     */
    @Test
    public void testCreateHistogramChartWithAndWithoutBoundaries()
    {
        // 1. With runtime interval boundaries configured
        final int[] bounds = new int[] { 1000, 2000, 3000 };
        config.setRuntimeIntervalBoundaries(bounds);
        final RequestDataProcessor pBounded = new RequestDataProcessor("BoundedChart", requestsProvider, false);
        pBounded.processDataRecord(createRequest("BoundedChart", 2000L, 500, false, 200, 256, "http://host/1"));
        pBounded.processDataRecord(createRequest("BoundedChart", 3000L, 2500, false, 200, 256, "http://host/2"));

        final XYIntervalSeries boundedSeries = pBounded.runTimeHistogramValueSet.toSeries("Number of Requests");
        final JFreeChart boundedChart = pBounded.createHistogramChart("BoundedTitle", boundedSeries, bounds);
        final XYPlot boundedPlot = boundedChart.getXYPlot();

        Assert.assertEquals(PlotOrientation.VERTICAL, boundedPlot.getOrientation());
        Assert.assertEquals(1, boundedPlot.getDataset().getSeriesCount());
        final double expectedUpper = boundedSeries.getXHighValue(boundedSeries.getItemCount() - 1);
        Assert.assertEquals(0.0, boundedPlot.getDomainAxis().getLowerBound(), 0.0001);
        Assert.assertEquals(expectedUpper, boundedPlot.getDomainAxis().getUpperBound(), 0.0001);

        final Collection<?> markers = boundedPlot.getDomainMarkers(Layer.BACKGROUND);
        Assert.assertEquals(bounds.length, markers.size());
        int idx = 0;
        for (final Object m : markers)
        {
            final ValueMarker vm = (ValueMarker) m;
            Assert.assertEquals(bounds[idx++], vm.getValue(), 0.0001);
            Assert.assertEquals(Color.GRAY, vm.getPaint());
        }

        final List<?> annotations = boundedPlot.getAnnotations();
        Assert.assertEquals(1, annotations.size());
        final XYPointerAnnotation annotation = (XYPointerAnnotation) annotations.get(0);
        Assert.assertTrue(annotation.getText().contains("3,000") || annotation.getText().contains("3.000"));
        final double binWidth = expectedUpper / boundedSeries.getItemCount();
        Assert.assertEquals(expectedUpper - binWidth / 2.0, annotation.getX(), 0.0001);
        Assert.assertEquals(boundedPlot.getRangeAxis().getUpperBound() * 0.75, annotation.getY(), 0.0001);
        Assert.assertEquals(TextAnchor.BOTTOM_RIGHT, annotation.getTextAnchor());
        Assert.assertEquals(Color.GRAY, annotation.getPaint());
        Assert.assertEquals(Color.GRAY, annotation.getArrowPaint());
        Assert.assertEquals(0.0, annotation.getArrowLength(), 0.0001);
        Assert.assertEquals(0.0, annotation.getTipRadius(), 0.0001);

        // 2. Without runtime interval boundaries configured
        config.setRuntimeIntervalBoundaries(new int[0]);
        final RequestDataProcessor pUnbounded = new RequestDataProcessor("UnboundedChart", requestsProvider, false);
        pUnbounded.processDataRecord(createRequest("UnboundedChart", 2000L, 400, false, 200, 256, "http://host/1"));
        final XYIntervalSeries unboundedSeries = pUnbounded.getTimeSeries().toVerticalHistogramSeries("Number of Requests", 300);
        final JFreeChart unboundedChart = pUnbounded.createHistogramChart("UnboundedTitle", unboundedSeries, new int[0]);
        final XYPlot unboundedPlot = unboundedChart.getXYPlot();

        Assert.assertNull(unboundedPlot.getDomainMarkers(Layer.BACKGROUND));
        Assert.assertTrue(unboundedPlot.getAnnotations().isEmpty());
    }

    /**
     * Verifies RequestDataProcessor when runtime interval boundaries are empty (unbounded histogram mode)
     * and when chart generation is both enabled and disabled.
     */
    @Test
    public void testRequestDataProcessorWithoutBoundariesAndChartsDisabled() throws Exception
    {
        config.setRuntimeIntervalBoundaries(new int[0]);
        config.setChartStartTime(5_000L);
        config.setChartEndTime(5_200L); // duration < 1s -> clamped to 1s via Math.max(..., 1)

        final RequestDataProcessor pWithCharts = new RequestDataProcessor("NoBounds", requestsProvider, false);
        pWithCharts.processDataRecord((Data) createRequest("NoBounds", 5000L, 120, false, 200, 512, "http://host/a"));
        // Also exercise non-RequestData fallback in processDataRecord(Data)
        pWithCharts.processDataRecord((Data) createAction("NoBounds", 5100L, 80, false));

        final RequestReport report1 = (RequestReport) pWithCharts.createTimerReport(true);
        TaskManager.getInstance().waitForAllTasksToComplete();

        final File noBoundsHistogram = new File(pWithCharts.getChartDir(), "NoBounds_Histogram.webp");
        Assert.assertTrue("Expected unbounded histogram chart file", noBoundsHistogram.isFile() && noBoundsHistogram.length() > 0);
        Assert.assertEquals(2, report1.count);
        Assert.assertEquals(0, report1.countPerInterval.length);
        Assert.assertEquals(0, report1.percentagePerInterval.length);
        Assert.assertEquals(0, report1.urls.total);
        Assert.assertTrue(report1.urls.list.isEmpty());
        // With duration clamped to 1s, countPerSecond equals totalCount
        Assert.assertEquals(512.0, report1.bytesReceived.countPerSecond.doubleValue(), 0.001);

        // Now test with charts disabled and merging two processors via merge(BasicTimerDataProcessor)
        config.disableChartsGeneration();
        final RequestDataProcessor pNoCharts1 = new RequestDataProcessor("NoCharts", requestsProvider, false);
        final RequestDataProcessor pNoCharts2 = new RequestDataProcessor("NoCharts", requestsProvider, true);
        pNoCharts1.processDataRecord(createRequest("NoCharts", 5000L, 50, false, 200, 100, "http://host/1", 1));
        pNoCharts2.processDataRecord(createRequest("NoCharts", 5100L, 70, false, 200, 200, "http://host/2", 5));

        pNoCharts1.merge((BasicTimerDataProcessor) pNoCharts2);
        pNoCharts1.merge((BasicTimerDataProcessor) null);
        pNoCharts1.merge((RequestDataProcessor) null);
        // Because pNoCharts1 has countDistinctUrls == false, merging pNoCharts2 must not record URLs into pNoCharts1
        Assert.assertEquals(0, pNoCharts1.getDistinctUrlCount());
        // Merge a non-RequestDataProcessor BasicTimerDataProcessor
        final TransactionDataProcessor txnProc = new TransactionDataProcessor("Txn", transactionsProvider);
        txnProc.processDataRecord(createTransaction("Txn", 5050L, 60, false));
        pNoCharts1.merge((BasicTimerDataProcessor) txnProc);

        final RequestReport report2 = (RequestReport) pNoCharts1.createTimerReport(false);
        TaskManager.getInstance().waitForAllTasksToComplete();
        Assert.assertFalse("Expected no ResponseSize chart when charts are disabled",
                           new File(pNoCharts1.getChartDir(), "NoCharts_ResponseSize.webp").exists());
        Assert.assertFalse("Expected no Histogram chart when charts are disabled",
                           new File(pNoCharts1.getChartDir(), "NoCharts_Histogram.webp").exists());
        Assert.assertEquals(3, report2.count);
        // Verify mergeRequestSpecific was invoked by merge(BasicTimerDataProcessor)
        Assert.assertEquals(300L, report2.bytesReceived.totalCount.longValue());

        // Also test merging when one processor has boundaries and the other does not (in both directions on fresh instances)
        config.setRuntimeIntervalBoundaries(new int[] { 100, 200 });
        final RequestDataProcessor pWithBounds = new RequestDataProcessor("MixedBounds", requestsProvider, true);
        pWithBounds.merge(pNoCharts1);
        config.setRuntimeIntervalBoundaries(new int[0]);
        final RequestDataProcessor pWithoutBounds = new RequestDataProcessor("MixedBounds2", requestsProvider, true);
        pWithoutBounds.merge(pWithBounds);
    }

    /**
     * Verifies URL deduplication edge cases: {@link RequestDataProcessor#mixHash(int)}, null URLs,
     * consecutive identical URLs, URLs differing only by #fragment, zero hash codes, wrap-around
     * linear-probing collisions, exact capacity doubling boundaries, and spilling to HllSketch above 512 URLs.
     */
    @Test
    public void testUrlDeduplicationZeroHashFragmentsAndHllSpill()
    {
        // 0. Verify mixHash bit avalanching directly
        final int inputHash = 0x12345678;
        final int expectedMixed = (inputHash ^ (inputHash >>> 16)) * 0x85ebca6b;
        Assert.assertEquals(expectedMixed, RequestDataProcessor.mixHash(inputHash));

        // Verify wrap-around linear probing in slot 15 (of 16) and slot 31 (of 32)
        final RequestDataProcessor probeProc = new RequestDataProcessor("ProbeTest", requestsProvider, true);
        final int[] collidingAt31 = new int[10];
        int found = 0;
        for (int candidate = 1; found < collidingAt31.length; candidate++)
        {
            if ((RequestDataProcessor.mixHash(candidate) & 31) == 31)
            {
                collidingAt31[found++] = candidate;
            }
        }
        // Insert 8 colliding hashes (all map to slot 15 in the 16-slot table and wrap around via (slot + 1) & mask)
        for (int i = 0; i < 8; i++)
        {
            probeProc.recordUrlHash(collidingAt31[i]);
            probeProc.recordUrlHash(collidingAt31[i]);
            Assert.assertEquals(i + 1, probeProc.getDistinctUrlCount());
        }
        // At 8 elements (50% of 16), the table must NOT have grown yet
        Assert.assertEquals(RequestDataProcessor.INITIAL_URL_HASH_CAPACITY, probeProc.distinctUrlHashes.length);
        // Inserting the 9th element exceeds 50% load factor and doubles capacity to 32, re-probing from slot 31 -> 0..8
        probeProc.recordUrlHash(collidingAt31[8]);
        Assert.assertEquals(32, probeProc.distinctUrlHashes.length);
        Assert.assertEquals(9, probeProc.getDistinctUrlCount());
        for (int i = 0; i < 9; i++)
        {
            probeProc.recordUrlHash(collidingAt31[i]);
            Assert.assertEquals("Expected hash to be found after growUrlHashes", 9, probeProc.getDistinctUrlCount());
        }

        final RequestDataProcessor proc = new RequestDataProcessor("UrlEdgeCases", requestsProvider, true);

        // 1. Null URL is ignored (both initially when lastUrl == null and after a non-null URL when lastUrl != null)
        proc.processDataRecord(createRequest("UrlEdgeCases", 1000L, 10, false, 200, 100, null));
        Assert.assertEquals(0, proc.getDistinctUrlCount());

        // 2. Empty URL "" or "#frag" produces hashCodeOfUrlWithoutFragment() == 0
        final RequestData zeroHashReq1 = createRequest("UrlEdgeCases", 1010L, 10, false, 200, 100, "#frag1");
        final RequestData zeroHashReq2 = createRequest("UrlEdgeCases", 1020L, 10, false, 200, 100, "#frag2");
        Assert.assertEquals(0, zeroHashReq1.hashCodeOfUrlWithoutFragment());
        Assert.assertEquals(0, zeroHashReq2.hashCodeOfUrlWithoutFragment());

        proc.processDataRecord(zeroHashReq1);
        // Null URL after a non-null URL (when lastUrl != null) must also be ignored without throwing NPE
        proc.processDataRecord(createRequest("UrlEdgeCases", 1015L, 10, false, 200, 100, null));
        // Consecutive identical reference fast-path (url == lastUrl)
        proc.processDataRecord(zeroHashReq1);
        // Different #fragment on the same base URL: total distinct fragment-free URLs stays 1,
        // but both full URLs are captured in the sample URL list!
        proc.processDataRecord(zeroHashReq2);
        // Repeat zeroHashReq1 so addSampleUrl sees an already-present URL in distinctUrlSet
        proc.processDataRecord(zeroHashReq1);

        Assert.assertEquals(1, proc.getDistinctUrlCount());

        // 3. Add URLs with non-zero hashes that share fragment-free base URL
        final RequestData fragA = createRequest("UrlEdgeCases", 1030L, 10, false, 200, 100, "http://example.com/item#a");
        final RequestData fragB = createRequest("UrlEdgeCases", 1040L, 10, false, 200, 100, "http://example.com/item#b");
        proc.processDataRecord(fragA);
        proc.processDataRecord(fragB);
        proc.processDataRecord(fragA);
        Assert.assertEquals(2, proc.getDistinctUrlCount());

        // 4. Grow through all exact table capacities up to MAX_EXACT_URL_HASHES (512 non-zero + 1 zero = 513)
        //    Pick URLs that do not map to the same HLL register as urlHash == 0 so we can verify exact zero-hash register handling.
        final byte[] zeroHashProbe = new byte[RequestDataProcessor.HLL_REGISTERS];
        RequestDataProcessor.updateHll(zeroHashProbe, 0);
        int zeroHashRegIdx = -1;
        byte zeroHashRegRho = 0;
        for (int r = 0; r < zeroHashProbe.length; r++)
        {
            if (zeroHashProbe[r] != 0)
            {
                zeroHashRegIdx = r;
                zeroHashRegRho = zeroHashProbe[r];
                break;
            }
        }
        Assert.assertTrue(zeroHashRegIdx >= 0 && zeroHashRegRho > 0);

        final RequestDataProcessor procWithoutZero = new RequestDataProcessor("NoZero", requestsProvider, true);
        procWithoutZero.processDataRecord(fragA);
        int addedUrls = 1;
        int urlSeq = 1;
        String firstAddedUrl = null;
        while (addedUrls < RequestDataProcessor.MAX_EXACT_URL_HASHES)
        {
            final int i = urlSeq++;
            final String u = "http://example.com/page/" + i;
            final byte[] probe = new byte[RequestDataProcessor.HLL_REGISTERS];
            RequestDataProcessor.updateHll(probe, u.hashCode());
            if (probe[zeroHashRegIdx] != 0)
            {
                continue;
            }
            if (firstAddedUrl == null)
            {
                firstAddedUrl = u;
            }
            proc.processDataRecord(createRequest("UrlEdgeCases", 1100L + i, 10, false, 200, 100, u));
            procWithoutZero.processDataRecord(createRequest("NoZero", 1100L + i, 10, false, 200, 100, u));
            addedUrls++;
            // Duplicate with a different preceding URL to test open-addressed table hit
            if (addedUrls == 5)
            {
                proc.processDataRecord(createRequest("UrlEdgeCases", 1100L + i, 10, false, 200, 100, firstAddedUrl));
                proc.processDataRecord(createRequest("UrlEdgeCases", 1100L + i, 10, false, 200, 100, u));
            }
        }
        // At exactly 512 non-zero URLs, neither processor has spilled to HLL yet
        Assert.assertNull(proc.distinctUrlsHLL);
        Assert.assertNull(procWithoutZero.distinctUrlsHLL);
        Assert.assertEquals(RequestDataProcessor.MAX_EXACT_URL_HASHES + 1, proc.getDistinctUrlCount());
        Assert.assertEquals(RequestDataProcessor.MAX_EXACT_URL_HASHES, procWithoutZero.getDistinctUrlCount());

        // Verify the 4 URLs with distinct fragments (#frag1, #frag2, #a, #b) were all recorded in sample URLs and capped at 10
        final RequestReport beforeSpillReport = (RequestReport) proc.createTimerReport(false);
        Assert.assertEquals(10, beforeSpillReport.urls.list.size());
        Assert.assertTrue(beforeSpillReport.urls.list.contains("#frag1"));
        Assert.assertTrue(beforeSpillReport.urls.list.contains("#frag2"));
        Assert.assertTrue(beforeSpillReport.urls.list.contains("http://example.com/item#a"));
        Assert.assertTrue(beforeSpillReport.urls.list.contains("http://example.com/item#b"));

        // 5. Trigger spill to byte[4096] HLL on the 513th non-zero URL hash (comparing with and without hasZeroUrlHash)
        String spillUrl = "http://example.com/page/spill_513";
        while (true)
        {
            final byte[] probe = new byte[RequestDataProcessor.HLL_REGISTERS];
            RequestDataProcessor.updateHll(probe, spillUrl.hashCode());
            if (probe[zeroHashRegIdx] == 0)
            {
                break;
            }
            spillUrl = "http://example.com/page/spill_" + (urlSeq++);
        }
        proc.processDataRecord(createRequest("UrlEdgeCases", 2000L, 10, false, 200, 100, spillUrl));
        procWithoutZero.processDataRecord(createRequest("NoZero", 2000L, 10, false, 200, 100, spillUrl));
        Assert.assertNotNull(proc.distinctUrlsHLL);
        Assert.assertNull("Tier-1 int[] table must be freed upon HLL spill", proc.distinctUrlHashes);
        Assert.assertNotNull(procWithoutZero.distinctUrlsHLL);
        Assert.assertNull("Tier-1 int[] table must be freed upon HLL spill", procWithoutZero.distinctUrlHashes);

        // Verify spillToHll recorded urlHash == 0 only when hasZeroUrlHash == true, and skipped 0 slots in oldTable
        Assert.assertEquals(zeroHashRegRho, proc.distinctUrlsHLL[zeroHashRegIdx]);
        Assert.assertEquals(0, procWithoutZero.distinctUrlsHLL[zeroHashRegIdx]);

        final int spilledCountNoZero = procWithoutZero.getDistinctUrlCount();
        final int spilledCountWithZero = proc.getDistinctUrlCount();
        Assert.assertTrue("Expected ~513, got " + spilledCountNoZero, spilledCountNoZero >= 505 && spilledCountNoZero <= 525);
        Assert.assertTrue("Expected ~514, got " + spilledCountWithZero, spilledCountWithZero >= 506 && spilledCountWithZero <= 526);
        Assert.assertTrue("Zero hash in HLL must strictly increase estimate when its bucket was empty",
                          spilledCountWithZero > spilledCountNoZero);

        // Re-insert already-seen URLs in HLL mode: idempotent register max leaves estimate unchanged
        proc.recordUrlHash(spillUrl.hashCode());
        proc.processDataRecord(createRequest("UrlEdgeCases", 2001L, 10, false, 200, 100, firstAddedUrl));
        proc.processDataRecord(createRequest("UrlEdgeCases", 2002L, 10, false, 200, 100, spillUrl));
        // Re-record zero hash in HLL mode when already true, and first-time record zero hash in HLL mode when false
        proc.recordUrlHash(0);
        Assert.assertEquals(spilledCountWithZero, proc.getDistinctUrlCount());
        procWithoutZero.recordUrlHash(0);
        Assert.assertEquals(zeroHashRegRho, procWithoutZero.distinctUrlsHLL[zeroHashRegIdx]);
        Assert.assertEquals(spilledCountWithZero, procWithoutZero.getDistinctUrlCount());

        // 6. Verify TelemetryStore scan pattern: consecutive records sharing the same sample URL reference (url == lastUrl)
        //    but carrying distinct per-row URL hashes via setUrlFast(sampleUrl, host, urlHash)
        final RequestDataProcessor chunkSimProc = new RequestDataProcessor("ChunkSim", requestsProvider, true);
        final String sharedSampleUrl = "https://example.com/sample0";
        for (int i = 1; i <= 25; i++)
        {
            final RequestData r = createRequest("ChunkSim", 3000L + i, 10, false, 200, 100, sharedSampleUrl);
            r.setUrlFast(sharedSampleUrl, "example.com", 10_000 + i);
            chunkSimProc.processDataRecord(r);
        }
        Assert.assertEquals(25, chunkSimProc.getDistinctUrlCount());
        final RequestReport chunkSimReport = (RequestReport) chunkSimProc.createTimerReport(false);
        Assert.assertEquals(25, chunkSimReport.urls.total);
        Assert.assertEquals(1, chunkSimReport.urls.list.size());

        // 7. Verify updateHll SplitMix64 bit mixing (including negative hash and high-rho lower-32-bit avalanche)
        //    and estimateHll across small/large cardinality boundaries
        final int deepZerosHash = findDeepLeadingZerosHash();
        final byte[] deepProbe = new byte[RequestDataProcessor.HLL_REGISTERS];
        RequestDataProcessor.updateHll(deepProbe, deepZerosHash);
        long refZ = (deepZerosHash & 0xFFFFFFFFL) + 0x9e3779b97f4a7c15L;
        refZ = (refZ ^ (refZ >>> 30)) * 0xbf58476d1ce4e5b9L;
        refZ = (refZ ^ (refZ >>> 27)) * 0x94d049bb133111ebL;
        refZ = refZ ^ (refZ >>> 31);
        final int expectedDeepIdx = (int) (refZ >>> 52);
        final byte expectedDeepRho = (byte) (Long.numberOfLeadingZeros((refZ << 12) | (1L << 11)) + 1);
        Assert.assertEquals(expectedDeepRho, deepProbe[expectedDeepIdx]);

        final byte[] allOnesRegisters = new byte[RequestDataProcessor.HLL_REGISTERS];
        java.util.Arrays.fill(allOnesRegisters, (byte) 1);
        final int allOnesEstimate = RequestDataProcessor.estimateHll(allOnesRegisters);
        Assert.assertEquals(5907, allOnesEstimate);

        // Verify estimateHll when zeros > 0 AND estimate > 2.5 * HLL_REGISTERS (must NOT use LinearCounting)
        final byte[] highEstimateWithZero = new byte[RequestDataProcessor.HLL_REGISTERS];
        java.util.Arrays.fill(highEstimateWithZero, (byte) 10);
        highEstimateWithZero[0] = 0;
        Assert.assertEquals(2420116, RequestDataProcessor.estimateHll(highEstimateWithZero));

        final byte[] largeRegisters = new byte[RequestDataProcessor.HLL_REGISTERS];
        for (int i = 1; i <= 50_000; i++)
        {
            RequestDataProcessor.updateHll(largeRegisters, i * 31);
        }
        final int largeEstimate = RequestDataProcessor.estimateHll(largeRegisters);
        Assert.assertTrue("Expected ~50,000 in harmonic mean regime, got " + largeEstimate,
                          largeEstimate >= 48_000 && largeEstimate <= 52_000);
    }

    /**
     * Finds a 32-bit hash code whose SplitMix64 state has at least 20 leading zeros in bits 51..32
     * so that the final {@code z ^ (z >>> 31)} step directly determines {@code Long.numberOfLeadingZeros(w)}.
     */
    private static int findDeepLeadingZerosHash()
    {
        for (int h = -1; h != 0; h--)
        {
            long z = (h & 0xFFFFFFFFL) + 0x9e3779b97f4a7c15L;
            z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
            z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
            if ((z < 0) && ((z << 12) >>> 45) == 0L)
            {
                return h;
            }
        }
        throw new AssertionError("Unreachable");
    }

    /**
     * Verifies all merge combinations between exact-mode and HLL-spilled RequestDataProcessors:
     * (exact + exact), (exact + HLL), (empty + HLL), (HLL + exact), and (HLL + HLL).
     */
    @Test
    public void testMergeUrlHashStatesExactAndHll()
    {
        // Processor A: spills to HLL with 1,500 non-zero hashes (without zero hash)
        final RequestDataProcessor pHll1 = new RequestDataProcessor("MergeHll", requestsProvider, true);
        for (int i = 1; i <= 1500; i++)
        {
            pHll1.recordUrlHash(i * 17);
        }
        final int countHll1 = pHll1.getDistinctUrlCount();
        Assert.assertTrue("Expected ~1500 in pHll1, got " + countHll1, countHll1 >= 1450 && countHll1 <= 1550);

        // Processor B: exact mode with zero hash and 50 non-zero hashes disjoint from pHll1
        final RequestDataProcessor pExactWithZero = new RequestDataProcessor("MergeHll", requestsProvider, true);
        pExactWithZero.recordUrlHash(0);
        for (int i = 1; i <= 50; i++)
        {
            pExactWithZero.recordUrlHash(900_000 + i);
        }

        // Merge exact (with zero hash) into another exact processor
        final RequestDataProcessor pTargetExact = new RequestDataProcessor("MergeHll", requestsProvider, true);
        // Merge an empty processor into pTargetExact first
        final RequestDataProcessor pEmpty = new RequestDataProcessor("MergeHll", requestsProvider, true);
        pTargetExact.merge(pEmpty);
        Assert.assertEquals(0, pTargetExact.getDistinctUrlCount());
        pTargetExact.merge(pExactWithZero);
        Assert.assertEquals(51, pTargetExact.getDistinctUrlCount());

        // Reference processor for (pExactWithZero U pHll1)
        final RequestDataProcessor pRefExactPlusHll1 = new RequestDataProcessor("MergeHll", requestsProvider, true);
        pRefExactPlusHll1.recordUrlHash(0);
        for (int i = 1; i <= 50; i++)
        {
            pRefExactPlusHll1.recordUrlHash(900_000 + i);
        }
        for (int i = 1; i <= 1500; i++)
        {
            pRefExactPlusHll1.recordUrlHash(i * 17);
        }

        // Merge HLL (other.distinctUrlsHLL != null, other.hasZeroUrlHash == false) into exact (oldHasZero == true, oldHashes != null)
        pTargetExact.merge(pHll1);
        Assert.assertTrue(pTargetExact.hasZeroUrlHash);
        Assert.assertNull(pTargetExact.distinctUrlHashes);
        Assert.assertEquals(pRefExactPlusHll1.getDistinctUrlCount(), pTargetExact.getDistinctUrlCount());

        // Test merging HLL (without zero hash) into an exact processor that has non-zero hashes and oldHasZero == false
        // (verifies empty 0 slots in oldHashes are NOT recorded as hash 0!)
        final RequestDataProcessor pExactNoZero = new RequestDataProcessor("MergeHll", requestsProvider, true);
        pExactNoZero.recordUrlHash(888_881);
        pExactNoZero.recordUrlHash(888_882);
        final RequestDataProcessor pHllNoZero = new RequestDataProcessor("MergeHll", requestsProvider, true);
        final RequestDataProcessor pRefNoZero = new RequestDataProcessor("MergeHll", requestsProvider, true);
        pRefNoZero.recordUrlHash(888_881);
        pRefNoZero.recordUrlHash(888_882);
        for (int i = 1; i <= 600; i++)
        {
            pHllNoZero.recordUrlHash(i * 23);
            pRefNoZero.recordUrlHash(i * 23);
        }
        pExactNoZero.merge(pHllNoZero);
        Assert.assertFalse("Empty 0 slots in oldHashes must not set hasZeroUrlHash", pExactNoZero.hasZeroUrlHash);
        Assert.assertEquals(pRefNoZero.getDistinctUrlCount(), pExactNoZero.getDistinctUrlCount());
        // Now record 0 while already in HLL mode (covers hasZeroUrlHash == false && distinctUrlsHLL != null)
        pExactNoZero.recordUrlHash(0);
        pRefNoZero.recordUrlHash(0);
        Assert.assertTrue(pExactNoZero.hasZeroUrlHash);
        Assert.assertEquals(pRefNoZero.getDistinctUrlCount(), pExactNoZero.getDistinctUrlCount());

        // Also test merging HLL into a completely empty exact processor (oldHasZero == false, oldHashes == null)
        final RequestDataProcessor pHll2 = new RequestDataProcessor("MergeHll", requestsProvider, true);
        for (int i = 1; i <= 1500; i++)
        {
            pHll2.recordUrlHash(i * 31 + 100_000);
        }
        final RequestDataProcessor pEmptyTarget = new RequestDataProcessor("MergeHll", requestsProvider, true);
        pEmptyTarget.merge(pHll2);
        Assert.assertTrue(pEmptyTarget.getDistinctUrlCount() >= 1450);
        Assert.assertFalse(pEmptyTarget.hasZeroUrlHash);

        // Build a reference processor with the exact union of pEmptyTarget + pTargetExact to verify HLL+HLL register-max merge
        final RequestDataProcessor pUnionRef = new RequestDataProcessor("MergeHll", requestsProvider, true);
        for (int i = 1; i <= 1500; i++)
        {
            pUnionRef.recordUrlHash(i * 31 + 100_000);
        }
        pUnionRef.recordUrlHash(0);
        for (int i = 1; i <= 50; i++)
        {
            pUnionRef.recordUrlHash(900_000 + i);
        }
        for (int i = 1; i <= 1500; i++)
        {
            pUnionRef.recordUrlHash(i * 17);
        }

        // Merge pTargetExact (which has hasZeroUrlHash == true) into pEmptyTarget (which has hasZeroUrlHash == false)
        pEmptyTarget.merge(pTargetExact);
        Assert.assertTrue(pEmptyTarget.hasZeroUrlHash);
        Assert.assertEquals(pUnionRef.getDistinctUrlCount(), pEmptyTarget.getDistinctUrlCount());

        // Also merge an exact processor (both with and without zero hash) into an already-HLL processor
        final RequestDataProcessor pSmallExact = new RequestDataProcessor("MergeHll", requestsProvider, true);
        pSmallExact.recordUrlHash(0);
        pSmallExact.recordUrlHash(777_777);
        pUnionRef.recordUrlHash(777_777);
        pEmptyTarget.merge(pSmallExact);
        Assert.assertEquals(pUnionRef.getDistinctUrlCount(), pEmptyTarget.getDistinctUrlCount());
    }

    /**
     * Verifies L1, L2, and L3 processor caching, alphabetical sorting of {@link AbstractDataProcessorBasedReportProvider#getProcessors()},
     * worker cache clearing during merge, null timer name handling, and reflection failure handling.
     */
    @Test
    public void testAbstractDataProcessorBasedReportProviderCachingAndEdgeCases()
    {
        // 1. L1 cache hit (same String reference consecutively)
        final String name1 = "TimerOne";
        final RequestDataProcessor p1a = requestsProvider.getProcessor(name1);
        final RequestDataProcessor p1b = requestsProvider.getProcessor(name1);
        Assert.assertSame(p1a, p1b);

        // 2. L2 cache hit via reference equality and via String.equals (distinct String instance)
        final String name2 = "TimerTwo";
        final RequestDataProcessor p2 = requestsProvider.getProcessor(name2);
        Assert.assertSame(p1a, requestsProvider.getProcessor(name1));
        Assert.assertSame(p2, requestsProvider.getProcessor(new String("TimerTwo")));

        // 3. L2 slot collision -> L3 map lookup hit for an already-created processor
        final int targetSlot = name1.hashCode() & 31;
        String collidingName = null;
        for (int i = 0; i < 500; i++)
        {
            final String candidate = "A_Collider_" + i;
            if ((candidate.hashCode() & 31) == targetSlot && !candidate.equals(name1))
            {
                collidingName = candidate;
                break;
            }
        }
        Assert.assertNotNull(collidingName);
        final RequestDataProcessor pCollider = requestsProvider.getProcessor(collidingName);
        Assert.assertNotSame(p1a, pCollider);
        // Now requesting name1 again misses L1 and L2 (occupied by collidingName), hitting L3 map!
        Assert.assertSame(p1a, requestsProvider.getProcessor(name1));

        // 4. Null timer name fallback (first call instantiates, second call returns cached nullProcessor)
        final RequestDataProcessor pNull1 = requestsProvider.getProcessor(null);
        final RequestDataProcessor pNull2 = requestsProvider.getProcessor(null);
        Assert.assertNotNull(pNull1);
        Assert.assertSame(pNull1, pNull2);

        // 5. Base processAll delegation and sorted order of getProcessors()
        final PostProcessedDataContainer nonRequestContainer = new PostProcessedDataContainer(4);
        nonRequestContainer.typeCode = 'A';
        nonRequestContainer.add(createRequest("B_FromContainer", 2000L, 25, false, 200, 100, "http://host/c"));
        requestsProvider.processAll(nonRequestContainer);

        final Collection<RequestDataProcessor> allProcs = requestsProvider.getProcessors();
        Assert.assertEquals(4, allProcs.size());
        final Iterator<RequestDataProcessor> it = allProcs.iterator();
        Assert.assertEquals(collidingName, it.next().getName());
        Assert.assertEquals("B_FromContainer", it.next().getName());
        Assert.assertEquals("TimerOne", it.next().getName());
        Assert.assertEquals("TimerTwo", it.next().getName());

        // 6. Verify merge clears worker L1/L2 caches and map entries
        final RequestsReportProvider workerProvider = new RequestsReportProvider();
        workerProvider.setConfiguration(config);
        final RequestDataProcessor workerProc = workerProvider.getProcessor("WorkerTimer");
        workerProc.processDataRecord(createRequest("WorkerTimer", 3000L, 40, false, 200, 128, "http://host/w"));
        Assert.assertNotNull(workerProvider.lastTimerName);
        Assert.assertNotNull(workerProvider.lastProcessor);

        requestsProvider.merge(workerProvider);
        Assert.assertNull(workerProvider.lastTimerName);
        Assert.assertNull(workerProvider.lastProcessor);
        Assert.assertEquals(0, workerProvider.processors.size());
        for (int i = 0; i < workerProvider.cachedNames.length; i++)
        {
            Assert.assertNull(workerProvider.cachedNames[i]);
            Assert.assertNull(workerProvider.cachedProcessors[i]);
        }
        // Adopted processor must now point to requestsProvider, not workerProvider
        Assert.assertSame(requestsProvider, workerProc.getReportProvider());

        requestsProvider.merge((com.xceptance.xlt.api.report.ReportProvider) new GeneralReportProvider());
        requestsProvider.merge((AbstractDataProcessorBasedReportProvider<RequestDataProcessor>) null);

        // 7. Reflection instantiation failure when processor class lacks expected constructor
        class BrokenProcessor extends AbstractDataProcessor
        {
            BrokenProcessor()
            {
                super("broken", requestsProvider);
            }

            @Override
            public void processDataRecord(final Data data)
            {
            }

            @Override
            public void merge(final AbstractDataProcessor other)
            {
            }
        }

        final AbstractDataProcessorBasedReportProvider<BrokenProcessor> brokenProvider =
            new AbstractDataProcessorBasedReportProvider<BrokenProcessor>(BrokenProcessor.class)
            {
                @Override
                public Object createReportFragment()
                {
                    return null;
                }
            };
        try
        {
            brokenProvider.getProcessor("test");
            Assert.fail("Expected RuntimeException when processor constructor is missing");
        }
        catch (final RuntimeException expected)
        {
            Assert.assertTrue(expected.getMessage().contains("Failed to instantiate processor"));
        }
    }

    @Test
    public void testTransactionDataProcessorMerge()
    {
        final TransactionDataProcessor p1 = new TransactionDataProcessor("Txn1", transactionsProvider);
        final TransactionDataProcessor p2 = new TransactionDataProcessor("Txn1", transactionsProvider);
        final TransactionDataProcessor pExpected = new TransactionDataProcessor("Txn1", transactionsProvider);

        for (int i = 0; i < 40; i++)
        {
            final TransactionData txn = createTransaction("Txn1", 5000L + i * 200, 500 + i * 10, i % 5 == 0);
            p1.processDataRecord(txn);
            pExpected.processDataRecord(txn);
        }

        for (int i = 40; i < 100; i++)
        {
            final TransactionData txn = createTransaction("Txn1", 5000L + i * 200, 500 + i * 10, i % 8 == 0);
            p2.processDataRecord(txn);
            pExpected.processDataRecord(txn);
        }

        p1.merge(p2);

        final TransactionReport rActual = (TransactionReport) p1.createTimerReport(false);
        final TransactionReport rExpected = (TransactionReport) pExpected.createTimerReport(false);

        Assert.assertEquals("Count mismatch", rExpected.count, rActual.count);
        Assert.assertEquals("Errors mismatch", rExpected.errors, rActual.errors);
        Assert.assertEquals("Min runtime mismatch", rExpected.min, rActual.min);
        Assert.assertEquals("Max runtime mismatch", rExpected.max, rActual.max);
        Assert.assertEquals("Mean runtime mismatch", rExpected.mean.doubleValue(), rActual.mean.doubleValue(), 0.001);
    }

    @Test
    public void testActionDataProcessorMerge()
    {
        final ActionDataProcessor p1 = new ActionDataProcessor("Act1", actionsProvider);
        final ActionDataProcessor p2 = new ActionDataProcessor("Act1", actionsProvider);
        final ActionDataProcessor pExpected = new ActionDataProcessor("Act1", actionsProvider);

        for (int i = 0; i < 30; i++)
        {
            final ActionData act = createAction("Act1", 2000L + i * 300, 200 + i * 20, i % 6 == 0);
            p1.processDataRecord(act);
            pExpected.processDataRecord(act);
        }

        for (int i = 30; i < 75; i++)
        {
            final ActionData act = createAction("Act1", 2000L + i * 300, 200 + i * 20, i % 4 == 0);
            p2.processDataRecord(act);
            pExpected.processDataRecord(act);
        }

        p1.merge(p2);

        final ActionReport rActual = (ActionReport) p1.createTimerReport(false);
        final ActionReport rExpected = (ActionReport) pExpected.createTimerReport(false);

        Assert.assertEquals("Count mismatch", rExpected.count, rActual.count);
        Assert.assertEquals("Errors mismatch", rExpected.errors, rActual.errors);
        Assert.assertEquals("Min runtime mismatch", rExpected.min, rActual.min);
        Assert.assertEquals("Max runtime mismatch", rExpected.max, rActual.max);
        Assert.assertEquals("Mean runtime mismatch", rExpected.mean.doubleValue(), rActual.mean.doubleValue(), 0.001);
        Assert.assertEquals("Apdex mismatch", rExpected.apdex.value.doubleValue(), rActual.apdex.value.doubleValue(), 0.01);
    }

    @Test
    public void testErrorsReportProviderMergeEnforcesStackTracesLimit()
    {
        final int limit = config.getStackTracesLimit(); // 500
        Assert.assertEquals(500, limit);

        final ErrorsReportProvider master = new ErrorsReportProvider();
        master.setConfiguration(config);

        final ErrorsReportProvider w1 = new ErrorsReportProvider();
        w1.setConfiguration(config);

        final ErrorsReportProvider w2 = new ErrorsReportProvider();
        w2.setConfiguration(config);

        final ErrorsReportProvider w3 = new ErrorsReportProvider();
        w3.setConfiguration(config);

        // w1 processes 300 distinct stack traces (0..299)
        for (int i = 0; i < 300; i++)
        {
            final TransactionData txn = createTransaction("TTest", 2000L + i, 100, true);
            txn.setFailedActionName("Act");
            txn.setFailureStackTrace("java.lang.RuntimeException: Error trace #" + i);
            w1.processDataRecord(txn);
        }

        // w2 processes 300 stack traces: 50 overlapping (250..299) and 250 new (300..549)
        for (int i = 250; i < 550; i++)
        {
            final TransactionData txn = createTransaction("TTest", 3000L + i, 100, true);
            txn.setFailedActionName("Act");
            txn.setFailureStackTrace("java.lang.RuntimeException: Error trace #" + i);
            w2.processDataRecord(txn);
        }

        // w3 processes 300 stack traces: 50 overlapping (500..549) and 250 new (550..799)
        for (int i = 500; i < 800; i++)
        {
            final TransactionData txn = createTransaction("TTest", 4000L + i, 100, true);
            txn.setFailedActionName("Act");
            txn.setFailureStackTrace("java.lang.RuntimeException: Error trace #" + i);
            w3.processDataRecord(txn);
        }

        master.merge(w1);
        master.merge(w2);
        master.merge(w3);

        final ErrorsReport report = (ErrorsReport) master.createReportFragment();
        Assert.assertEquals("All 800 distinct error groups must be preserved", 800, report.errors.size());

        int fullTraceCount = 0;
        int naTraceCount = 0;
        int totalOccurrences = 0;
        for (final ErrorReport er : report.errors)
        {
            totalOccurrences += er.count;
            if ("n/a".equals(er.trace))
            {
                naTraceCount++;
            }
            else
            {
                Assert.assertTrue(er.trace.startsWith("java.lang.RuntimeException: Error trace #"));
                fullTraceCount++;
            }
        }

        Assert.assertEquals("Total error occurrences must equal 900 (300 + 300 + 300)", 900, totalOccurrences);
        Assert.assertEquals("Number of retained stack traces must never exceed stackTracesLimit", limit, fullTraceCount);
        Assert.assertEquals("Remaining errors beyond stackTracesLimit must have trace='n/a'", 800 - limit, naTraceCount);
    }

    @Test
    public void testSlowestRequestsLazyForensicResolutionFromDiskAndMemoryChunks() throws Exception
    {
        final File spoolDir = tempFolder.newFolder("slowest-forensic-spool");
        final com.xceptance.xlt.report.storage.TelemetryIngestionCollector collector =
            new com.xceptance.xlt.report.storage.TelemetryIngestionCollector(spoolDir);

        final long baseTime = 1_700_000_000_000L;

        // First ingest 20 fast requests with sample URLs so GlobalDictionaries sample URLs are filled
        for (int i = 0; i < 20; i++)
        {
            final RequestData fast = new RequestData("Search");
            fast.setTime(baseTime + i);
            fast.setRunTime(50);
            fast.setResponseCode(200);
            fast.setHttpMethod("GET");
            fast.setUrl("https://shop.example.com/search?q=sample-" + i);
            fast.setRequestId("fast-req-" + i);
            fast.setResponseId("fast-resp-" + i);
            fast.setFormData("");
            collector.collect(fast);
        }

        // Now ingest a slow outlier request (runtime = 4500 ms >= minRuntime 3000 ms) with a unique URL,
        // requestId, responseId, and POST formData that are NOT in GlobalDictionaries sample URLs
        final RequestData slow1 = new RequestData("Search");
        slow1.setTime(baseTime + 100);
        slow1.setRunTime(4_500);
        slow1.setResponseCode(200);
        slow1.setHttpMethod("POST");
        slow1.setUrl("https://shop.example.com/search?q=exact-outlier-url-999");
        slow1.setRequestId("exact-req-id-999");
        slow1.setResponseId("exact-resp-id-999");
        slow1.setFormDataEncoding("application/x-www-form-urlencoded");
        slow1.setFormData("query=outlier&page=99");
        collector.collect(slow1);

        // And a second slow request with empty formData and empty responseId (as produced by CSV parsing)
        final RequestData slow2 = new RequestData("Search");
        slow2.setTime(baseTime + 200);
        slow2.setRunTime(3_800);
        slow2.setResponseCode(200);
        slow2.setHttpMethod("GET");
        slow2.setUrl("https://shop.example.com/search?q=exact-outlier-url-888");
        slow2.setRequestId("exact-req-id-888");
        slow2.setResponseId("");
        slow2.setFormData("");
        collector.collect(slow2);

        try (final com.xceptance.xlt.report.storage.TelemetryStore active = collector.finish())
        {
            Assert.assertNotNull(active);
        }

        try (final com.xceptance.xlt.report.storage.TelemetryStore loaded =
                 com.xceptance.xlt.report.storage.TelemetryStore.loadFromDirectory(spoolDir))
        {
            final com.xceptance.xlt.report.storage.chunk.DiskChunk dc =
                (com.xceptance.xlt.report.storage.chunk.DiskChunk) loaded.getCatalog().getChunksForType('R').get(0);
            final com.xceptance.xlt.report.storage.chunk.RequestChunkHandler handler =
                (com.xceptance.xlt.report.storage.chunk.RequestChunkHandler)
                    com.xceptance.xlt.report.storage.chunk.ChunkTypeRegistry.getInstance().getHandler('R');

            final PostProcessedDataContainer container = new PostProcessedDataContainer(32);
            container.typeCode = 'R';
            handler.scan(dc, com.xceptance.xlt.report.storage.query.ScanPredicate.ALL, container, loaded.getDictionaries());

            Assert.assertSame(dc, container.getSourceChunk());
            Assert.assertEquals(20, container.getSourceRowIndex(20));
            Assert.assertEquals(21, container.getSourceRowIndex(21));

            final SlowestRequestsReportProvider worker = new SlowestRequestsReportProvider();
            worker.setConfiguration(config);
            worker.processAll(container);

            final SlowestRequestsReportProvider master = new SlowestRequestsReportProvider();
            master.setConfiguration(config);
            master.merge(worker);

            final SlowestRequestsReport report = (SlowestRequestsReport) master.createReportFragment();
            Assert.assertEquals(2, report.slowestRequests.size());

            final SlowRequestReport r0 = report.slowestRequests.get(0);
            Assert.assertEquals(4_500L, r0.runtime);
            Assert.assertEquals("https://shop.example.com/search?q=exact-outlier-url-999", r0.url);
            Assert.assertEquals("exact-req-id-999", r0.requestId);
            Assert.assertEquals("exact-resp-id-999", r0.responseId);
            Assert.assertEquals("query=outlier&page=99", r0.formData);

            final SlowRequestReport r1 = report.slowestRequests.get(1);
            Assert.assertEquals(3_800L, r1.runtime);
            Assert.assertEquals("https://shop.example.com/search?q=exact-outlier-url-888", r1.url);
            Assert.assertEquals("exact-req-id-888", r1.requestId);
            Assert.assertEquals("", r1.responseId);
            Assert.assertEquals("", r1.formData);
        }
    }

    /**
     * Verifies that per-timer slowest request tracking in sparse mode preserves exact forensic details
     * for a secondary timer's slow requests even when another timer dominates the global top-256 heap,
     * that pooled RequestData instances reset URL/host state when scanning timers without sample URLs,
     * and that PostProcessedDataContainer.add(Data) sets hasFailedRecords for ErrorsReportProvider.
     */
    @Test
    public void testPerTimerSlowestForensicsAndPooledStateResetAndContainerFailures() throws Exception
    {
        final java.io.File spoolDir = java.nio.file.Files.createTempDirectory("xlt-pertimer-slowest-test").toFile();
        spoolDir.deleteOnExit();

        final com.xceptance.xlt.report.storage.TelemetryIngestionCollector collector =
            new com.xceptance.xlt.report.storage.TelemetryIngestionCollector(spoolDir);
        final long baseTime = 1_700_000_100_000L;

        // 1. Ingest 260 slow requests (5,000..5,259 ms) for "DominantTimer" to fill the global top-256 heap
        for (int i = 0; i < 260; i++)
        {
            final RequestData dom = new RequestData("DominantTimer");
            dom.setTime(baseTime + i);
            dom.setRunTime(5_000 + i);
            dom.setResponseCode(200);
            dom.setUrl("https://shop.example.com/dominant/" + i);
            dom.setRequestId("dom-req-" + i);
            collector.collect(dom);
        }

        // 2. Ingest 25 slow requests (3,500..3,524 ms) for "SecondaryTimer" (all < 5,000 ms, so none enter global top-256,
        //    and top-20 of SecondaryTimer should be retained in the per-timer heap while the fastest 5 are evicted)
        for (int i = 0; i < 25; i++)
        {
            final RequestData sec = new RequestData("SecondaryTimer");
            sec.setTime(baseTime + 500 + i);
            sec.setRunTime(3_500 + i);
            sec.setResponseCode(200);
            sec.setUrl("https://shop.example.com/secondary/exact-" + i);
            sec.setRequestId("sec-req-" + i);
            sec.setResponseId("sec-resp-" + i);
            collector.collect(sec);
        }

        // 3. Ingest a request with no URL ("NoUrlTimer") to verify pooled RequestData resets URL/host state
        final RequestData noUrlReq = new RequestData("NoUrlTimer");
        noUrlReq.setTime(baseTime + 900);
        noUrlReq.setRunTime(50);
        noUrlReq.setResponseCode(200);
        collector.collect(noUrlReq);

        try (final com.xceptance.xlt.report.storage.TelemetryStore storage = collector.finish())
        {
            final com.xceptance.xlt.report.storage.chunk.DiskChunk dc =
                (com.xceptance.xlt.report.storage.chunk.DiskChunk) storage.getCatalog().getChunksForType('R').get(0);
            final com.xceptance.xlt.report.storage.chunk.RequestChunkHandler handler =
                (com.xceptance.xlt.report.storage.chunk.RequestChunkHandler)
                    com.xceptance.xlt.report.storage.chunk.ChunkTypeRegistry.getInstance().getHandler('R');

            final PostProcessedDataContainer container = new PostProcessedDataContainer(512);
            container.typeCode = 'R';
            handler.scan(dc, com.xceptance.xlt.report.storage.query.ScanPredicate.ALL, container, storage.getDictionaries());

            // Verify the last scanned record ("NoUrlTimer") did not inherit a stale URL or host from previous records
            final RequestData scannedNoUrl = (RequestData) container.dataList.get(container.size() - 1);
            Assert.assertEquals("NoUrlTimer", scannedNoUrl.getName());
            Assert.assertNull(scannedNoUrl.getUrl());
            Assert.assertEquals(RequestData.UNKNOWN_HOST, scannedNoUrl.getHost());

            final SlowestRequestsReportProvider worker = new SlowestRequestsReportProvider();
            worker.setConfiguration(config);
            worker.processAll(container);

            final SlowestRequestsReportProvider master = new SlowestRequestsReportProvider();
            master.setConfiguration(config);
            master.merge(worker);

            final SlowestRequestsReport report = (SlowestRequestsReport) master.createReportFragment();
            // SecondaryTimer's slowest request (i=24, runtime=3,524 ms) must have its exact forensic URL & requestId
            SlowRequestReport slowestSecondary = null;
            for (final SlowRequestReport sr : report.slowestRequests)
            {
                if ("SecondaryTimer".equals(sr.name) && sr.runtime == 3_524L)
                {
                    slowestSecondary = sr;
                    break;
                }
            }
            Assert.assertNotNull("Expected SecondaryTimer slowest request in report", slowestSecondary);
            Assert.assertEquals("https://shop.example.com/secondary/exact-24", slowestSecondary.url);
            Assert.assertEquals("sec-req-24", slowestSecondary.requestId);
            Assert.assertEquals("sec-resp-24", slowestSecondary.responseId);
        }

        // 4. Verify PostProcessedDataContainer.add(Data) sets hasFailedRecords for failed/5xx/0 records
        final PostProcessedDataContainer okContainer = new PostProcessedDataContainer(4);
        okContainer.typeCode = 'R';
        okContainer.add(createRequest("OkReq", baseTime, 20, false, 200, 100, "http://host/ok"));
        Assert.assertFalse(okContainer.hasFailedRecords);

        final PostProcessedDataContainer status500Container = new PostProcessedDataContainer(4);
        status500Container.typeCode = 'R';
        status500Container.add(createRequest("Err500Req", baseTime, 20, false, 503, 100, "http://host/503"));
        Assert.assertTrue(status500Container.hasFailedRecords);

        final PostProcessedDataContainer failedTxnContainer = new PostProcessedDataContainer(4);
        failedTxnContainer.typeCode = 'T';
        final TransactionData failedTxn = new TransactionData("FailedTxn");
        failedTxn.setTime(baseTime);
        failedTxn.setFailed(true);
        failedTxn.setFailureStackTrace("java.lang.AssertionError: boom\n\tat Test.run(Test.java:10)");
        failedTxnContainer.add(failedTxn);
        Assert.assertTrue(failedTxnContainer.hasFailedRecords);
    }

    /**
     * Proves multi-worker CustomValueProcessor.merge() must preserve histogram counts and weight
     * percentiles by actual worker sample counts rather than collapsing each worker to one sample.
     */
    @Test
    public void testCustomValueProcessorMultiWorkerMerge() throws Exception
    {
        final CustomValuesReportProvider provider = new CustomValuesReportProvider();
        provider.setConfiguration(config);

        final CustomValueProcessor p1 = new CustomValueProcessor("CustomMetric", provider);
        final CustomValueProcessor p2 = new CustomValueProcessor("CustomMetric", provider);

        // Worker 1 has 2 tiny samples; Worker 2 has 1,000 samples at 100.0
        for (int i = 0; i < 2; i++)
        {
            final CustomValue v = new CustomValue("CustomMetric");
            v.setTime(1_000L + i * 10L);
            v.setValue(1.0);
            p1.processDataRecord(v);
        }
        for (int i = 0; i < 1_000; i++)
        {
            final CustomValue v = new CustomValue("CustomMetric");
            v.setTime(2_000L + i);
            v.setValue(100.0);
            p2.processDataRecord(v);
        }

        p1.merge(p2);

        final CustomValueReport report = p1.createReportFragment();
        TaskManager.getInstance().waitForAllTasksToComplete();

        Assert.assertEquals(1_002, report.count);
        Assert.assertEquals("Merged p50 must reflect 1000 vs 2 weighting", 100.0, report.percentiles.get("p50").doubleValue(), 1.0);
        Assert.assertEquals("Merged p95 must reflect 1000 vs 2 weighting", 100.0, report.percentiles.get("p95").doubleValue(), 1.0);

        final java.lang.reflect.Field histField = CustomValueProcessor.class.getDeclaredField("histogram");
        histField.setAccessible(true);
        final FixedSizeHistogramDoubleValueSet mergedHist = (FixedSizeHistogramDoubleValueSet) histField.get(p1);
        Assert.assertEquals("Merged histogram must retain all 1,002 observations", 1_002, mergedHist.getTotalCount());
    }

    /**
     * Proves multi-worker WebVitalsDataProcessor.merge() must combine underlying sample distributions
     * for p75 estimation instead of folding an entire worker's p75 into one observation.
     */
    @Test
    public void testWebVitalsDataProcessorMultiWorkerMerge()
    {
        final WebVitalsReportProvider provider = new WebVitalsReportProvider();
        provider.setConfiguration(config);

        final WebVitalsDataProcessor w1 = new WebVitalsDataProcessor("OpenPage", provider);
        final WebVitalsDataProcessor w2 = new WebVitalsDataProcessor("OpenPage", provider);

        // Worker 1 has 2 fast LCP observations (good); Worker 2 has 200 slower LCP observations (needs improvement)
        for (int i = 0; i < 2; i++)
        {
            final WebVitalData data = new WebVitalData("OpenPage [LCP]");
            data.setTime(1_000L + i * 10L);
            data.setValue(500.0);
            w1.processDataRecord(data);
        }
        for (int i = 0; i < 200; i++)
        {
            final WebVitalData data = new WebVitalData("OpenPage [LCP]");
            data.setTime(2_000L + i * 10L);
            data.setValue(3_500.0);
            w2.processDataRecord(data);
        }

        w1.merge(w2);

        final WebVitalsReport report = w1.createWebVitalsReport();
        Assert.assertNotNull(report.lcp);
        Assert.assertEquals(2, report.lcp.goodCount);
        Assert.assertEquals(200, report.lcp.improveCount);
        Assert.assertEquals(0, report.lcp.poorCount);
        Assert.assertEquals("Weighted merged LCP p75 must be ~3500 ms", 3_500, report.lcp.score.intValue());
        Assert.assertEquals(WebVitalReport.Rating.improve, report.lcp.rating);
    }
}
