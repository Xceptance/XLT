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

import java.io.File;
import java.io.IOException;
import java.util.Date;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.CombinedRangeXYPlot;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.time.Second;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.xy.XYIntervalSeries;
import org.junit.After;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.xceptance.xlt.api.engine.ActionData;
import com.xceptance.xlt.api.engine.EventData;
import com.xceptance.xlt.api.engine.TransactionData;
import com.xceptance.xlt.api.report.MovingAverageConfiguration;
import com.xceptance.xlt.report.ReportGeneratorConfiguration;
import com.xceptance.xlt.report.util.ConcurrentUsersTable;
import com.xceptance.xlt.report.util.JFreeChartUtils;
import com.xceptance.xlt.report.util.ValueSet;

/**
 * Verifies consistent error and event subplot layout in {@link ActionDataProcessor} and
 * {@link TransactionDataProcessor} across both modern and classic chart styles, including when counts are zero.
 */
public class ModernTimerChartTest
{
    private static final long START_TIME = 1_700_000_000_000L;

    private static final long END_TIME = START_TIME + 120_000L;

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @After
    public void resetChartStyle()
    {
        JFreeChartUtils.setModernChartStyle(false);
        JFreeChartUtils.setModernChartScaleFactor(JFreeChartUtils.DEFAULT_MODERN_CHART_SCALE_FACTOR);
        JFreeChartUtils.setModernRuntimePercentiles(JFreeChartUtils.DEFAULT_MODERN_RUNTIME_PERCENTILES);
        JFreeChartUtils.setModernOutlierSplitRatio(JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO);
    }

    @Test
    public void actionErrorSubplotAlwaysPresentInClassicAndModernMode() throws IOException
    {
        final ReportGeneratorConfiguration config = createConfig();
        final ActionsReportProvider provider = new ActionsReportProvider();
        provider.setConfiguration(config);

        final ActionDataProcessor processor = new ActionDataProcessor("HomePage", provider);
        for (int i = 0; i < 20; i++)
        {
            final ActionData action = new ActionData("HomePage");
            action.setTime(START_TIME + i * 5_000L);
            action.setRunTime(150 + (i % 5) * 30);
            action.setFailed(false);
            processor.processDataRecord(action);
        }

        final TimeSeries runtimeSeries = JFreeChartUtils.toMinMaxTimeSeries(processor.getRunTimeValueSet(), "Runtime");
        final TimeSeries avgSeries = JFreeChartUtils.createChartMovingAverageTimeSeries(runtimeSeries,
                                                                                        config.getCommonMovingAverageConfig());
        final XYIntervalSeries histSeries = processor.getHistogramValueSet().toSeries("Distribution");

        // Classic mode keeps the empty Errors subplot
        JFreeChartUtils.setModernChartStyle(false);
        final TimeSeries classicErrSeries = JFreeChartUtils.toAccumulatedBarTimeSeries(processor.getErrorsPerSecondValueSet(),
                                                                                         config.getChartWidth(), START_TIME, END_TIME,
                                                                                         "Errors");
        final JFreeChart classicChart = processor.createResponseTimeAndErrorsChart("HomePage", runtimeSeries, avgSeries, histSeries,
                                                                                   classicErrSeries, -1);
        assertSubplotCounts(classicChart, 2, 2);

        // Modern mode also keeps the Errors subplot when there are zero errors for visual consistency
        JFreeChartUtils.setModernChartStyle(true);
        final TimeSeries modernErrSeries = JFreeChartUtils.toAccumulatedBarTimeSeries(processor.getErrorsPerSecondValueSet(),
                                                                                        config.getChartWidth(), START_TIME, END_TIME,
                                                                                        "Errors");
        final JFreeChart modernZeroErrChart = processor.createResponseTimeAndErrorsChart("HomePage", runtimeSeries, avgSeries, histSeries,
                                                                                         modernErrSeries, -1);
        assertSubplotCounts(modernZeroErrChart, 2, 2);
        JFreeChartUtils.saveChart(modernZeroErrChart, "HomePage_ZeroErr", config.getChartDirectory(), 900, 300);
        Assert.assertTrue(new File(config.getChartDirectory(), "HomePage_ZeroErr.webp").isFile());

        // Adding a failure keeps the same 2-subplot structure
        final TimeSeries nonEmptyErrors = new TimeSeries("Errors/s");
        nonEmptyErrors.add(new Second(new Date(START_TIME + 30_000L)), 2);
        final JFreeChart modernWithErrChart = processor.createResponseTimeAndErrorsChart("HomePage", runtimeSeries, avgSeries, histSeries,
                                                                                         nonEmptyErrors, -1);
        assertSubplotCounts(modernWithErrChart, 2, 2);
    }

    @Test
    public void transactionErrorAndEventSubplotsAlwaysPresentInClassicAndModernMode() throws IOException
    {
        final ReportGeneratorConfiguration config = createConfig();
        final TransactionsReportProvider provider = new TransactionsReportProvider();
        provider.setConfiguration(config);

        final TransactionDataProcessor processor = new TransactionDataProcessor("TOrder", provider);
        for (int i = 0; i < 20; i++)
        {
            final TransactionData txn = new TransactionData("TOrder");
            txn.setTime(START_TIME + i * 5_000L);
            txn.setRunTime(220 + (i % 4) * 40);
            txn.setFailed(false);
            processor.processDataRecord(txn);
        }

        final TimeSeries runtimeSeries = JFreeChartUtils.toMinMaxTimeSeries(processor.getRunTimeValueSet(), "Runtime");
        final TimeSeries avgSeries = JFreeChartUtils.createCenteredMovingAverageTimeSeries(runtimeSeries,
                                                                                           MovingAverageConfiguration.createPercentageConfig(5));
        final XYIntervalSeries histSeries = processor.getHistogramValueSet().toSeries("Distribution");

        // Classic mode keeps all 4 left subplots (Runtime, Errors, Errors [%], Events)
        JFreeChartUtils.setModernChartStyle(false);
        final JFreeChart classicChart = processor.createResponseTimeAndErrorsChart("TOrder", runtimeSeries, avgSeries, histSeries,
                                                                                   new TimeSeries("Errors/s"), -1);
        assertSubplotCounts(classicChart, 4, 4);

        // Modern mode with 0 errors and 0 events keeps all 4 subplots for consistent chart layout
        JFreeChartUtils.setModernChartStyle(true);
        final JFreeChart modernCleanChart = processor.createResponseTimeAndErrorsChart("TOrder", runtimeSeries, avgSeries, histSeries,
                                                                                       new TimeSeries("Errors/s"), -1);
        assertSubplotCounts(modernCleanChart, 4, 4);
        JFreeChartUtils.saveChart(modernCleanChart, "TOrder_Clean", config.getChartDirectory(), 900, 450);

        // With errors present (>0) and 0 events: still 4 subplots
        final TransactionData failedTxn = new TransactionData("TOrder");
        failedTxn.setTime(START_TIME + 45_000L);
        failedTxn.setRunTime(400);
        failedTxn.setFailed(true);
        processor.processDataRecord(failedTxn);

        final TimeSeries nonEmptyErrors = new TimeSeries("Errors/s");
        nonEmptyErrors.add(new Second(new Date(START_TIME + 45_000L)), 1);
        final JFreeChart modernErrOnlyChart = processor.createResponseTimeAndErrorsChart("TOrder", runtimeSeries, avgSeries, histSeries,
                                                                                         nonEmptyErrors, -1);
        assertSubplotCounts(modernErrOnlyChart, 4, 4);
        JFreeChartUtils.saveChart(modernErrOnlyChart, "TOrder_ErrOnly", config.getChartDirectory(), 900, 450);

        // Adding an event keeps all 4 subplots
        final EventData ev = new EventData("SlowCheckout");
        ev.setTime(START_TIME + 60_000L);
        ev.setTestCaseName("TOrder");
        processor.processDataRecord(ev);

        final JFreeChart modernAllChart = processor.createResponseTimeAndErrorsChart("TOrder", runtimeSeries, avgSeries, histSeries,
                                                                                     nonEmptyErrors, -1);
        assertSubplotCounts(modernAllChart, 4, 4);

        // Verify saved modern WebP charts exist
        Assert.assertTrue(new File(config.getChartDirectory(), "TOrder_Clean.webp").isFile());
        Assert.assertTrue(new File(config.getChartDirectory(), "TOrder_ErrOnly.webp").isFile());
    }

    @Test
    public void actionWithExtremeOutlierSplitsMainAndHistogramPlotsInModernMode() throws IOException
    {
        final ReportGeneratorConfiguration config = createConfig();
        final ActionsReportProvider provider = new ActionsReportProvider();
        provider.setConfiguration(config);

        final ActionDataProcessor processor = new ActionDataProcessor("AfterpayWidget", provider);
        for (int i = 0; i < 60; i++)
        {
            final ActionData action = new ActionData("AfterpayWidget");
            action.setTime(START_TIME + i * 2_000L);
            action.setRunTime(i == 42 ? 2_900 : (80 + (i % 5) * 12));
            action.setFailed(false);
            processor.processDataRecord(action);
        }

        final TimeSeries runtimeSeries = JFreeChartUtils.toMinMaxTimeSeries(processor.getRunTimeValueSet(), "Runtime");
        final TimeSeries avgSeries = JFreeChartUtils.createChartMovingAverageTimeSeries(runtimeSeries,
                                                                                        config.getCommonMovingAverageConfig());
        final XYIntervalSeries histSeries = processor.getHistogramValueSet().toSeries("Distribution");
        final TimeSeries errSeries = new TimeSeries("Errors/s");

        JFreeChartUtils.setModernChartStyle(true);
        final JFreeChart chart = processor.createResponseTimeAndErrorsChart("AfterpayWidget", runtimeSeries, avgSeries, histSeries,
                                                                            errSeries, -1);
        assertSubplotCounts(chart, 2, 2);

        final CombinedRangeXYPlot outerPlot = (CombinedRangeXYPlot) chart.getXYPlot();
        final CombinedDomainXYPlot leftPlot = (CombinedDomainXYPlot) outerPlot.getSubplots().get(0);
        final CombinedDomainXYPlot rightPlot = (CombinedDomainXYPlot) outerPlot.getSubplots().get(1);
        final org.jfree.chart.plot.XYPlot mainRuntimePlot = (org.jfree.chart.plot.XYPlot) leftPlot.getSubplots().get(0);
        final org.jfree.chart.plot.XYPlot sideHistogramPlot = (org.jfree.chart.plot.XYPlot) rightPlot.getSubplots().get(0);

        Assert.assertEquals("ModernSplitRangeAxis", mainRuntimePlot.getRangeAxis().getClass().getSimpleName());
        Assert.assertEquals("ModernSplitRangeAxis", sideHistogramPlot.getRangeAxis().getClass().getSimpleName());
        Assert.assertEquals(mainRuntimePlot.getRangeAxis().getUpperBound(), sideHistogramPlot.getRangeAxis().getUpperBound(), 1.0e-6);

        JFreeChartUtils.saveChart(chart, "AfterpayWidget_Split", config.getChartDirectory(), 900, 300);
        Assert.assertTrue(new File(config.getChartDirectory(), "AfterpayWidget_Split.webp").isFile());
    }

    @Test
    public void overviewTransactionErrorsChartIncludesCumulativeTotalInModernModeOnly() throws IOException
    {
        final ReportGeneratorConfiguration config = createConfig();
        final GeneralReportProvider provider = new GeneralReportProvider();
        provider.setConfiguration(config);

        ConcurrentUsersTable.getInstance().clear();
        try
        {
            for (int i = 0; i < 10; i++)
            {
                final TransactionData txn = new TransactionData("TOrder");
                txn.setTestUserNumber("0");
                txn.setTime(START_TIME + 5_000L + i * 10_000L);
                txn.setRunTime(200);
                txn.setFailed(i == 2 || i == 5 || i == 8);
                provider.processDataRecord(txn);
            }

            final int width = config.getChartWidth();
            final ValueSet failedVs = provider.getFailedTransactionsValueSet();
            final ValueSet totalVs = provider.getTotalTransactionsValueSet();

            // Classic mode omits the cumulative overlay and secondary axis
            JFreeChartUtils.setModernChartStyle(false);
            final TimeSeries classicErrTs = JFreeChartUtils.toAccumulatedBarTimeSeries(failedVs, width, START_TIME, END_TIME,
                                                                                       "Transaction Errors");
            final TimeSeries classicRateTs = JFreeChartUtils.calculateRateTimeSeries(failedVs, totalVs, width, "Error Rate");
            final TimeSeries classicAvgRateTs = JFreeChartUtils.createChartMovingAverageTimeSeries(classicRateTs,
                                                                                                   config.getCommonMovingAverageConfig());
            final JFreeChart classicChart = provider.buildErrorsChart(classicErrTs, classicAvgRateTs, failedVs, "Transaction Errors");
            final CombinedDomainXYPlot classicCombined = (CombinedDomainXYPlot) classicChart.getXYPlot();
            final XYPlot classicTopPlot = (XYPlot) classicCombined.getSubplots().get(0);
            Assert.assertNull(classicTopPlot.getDataset(1));
            Assert.assertNull(classicTopPlot.getRangeAxis(1));

            // Modern mode overlays Total Errors (3) with a visible right-hand axis and renders cleanly
            JFreeChartUtils.setModernChartStyle(true);
            final TimeSeries modernErrTs = JFreeChartUtils.toAccumulatedBarTimeSeries(failedVs, width, START_TIME, END_TIME,
                                                                                      "Transaction Errors");
            final TimeSeries modernRateTs = JFreeChartUtils.calculateRateTimeSeries(failedVs, totalVs, width, "Error Rate");
            final TimeSeries modernAvgRateTs = JFreeChartUtils.createChartMovingAverageTimeSeries(modernRateTs,
                                                                                                  config.getCommonMovingAverageConfig());
            final JFreeChart modernChart = provider.buildErrorsChart(modernErrTs, modernAvgRateTs, failedVs, "Transaction Errors");
            final CombinedDomainXYPlot modernCombined = (CombinedDomainXYPlot) modernChart.getXYPlot();
            Assert.assertEquals(2, modernCombined.getSubplots().size());
            final XYPlot modernTopPlot = (XYPlot) modernCombined.getSubplots().get(0);

            final TimeSeriesCollection cumDs = (TimeSeriesCollection) modernTopPlot.getDataset(1);
            Assert.assertNotNull("Expected cumulative Total Errors dataset on overview chart", cumDs);
            final TimeSeries cumSeries = cumDs.getSeries(0);
            Assert.assertEquals("Total Errors (3)", cumSeries.getKey());
            Assert.assertEquals(0.0, cumSeries.getValue(0).doubleValue(), 0.01);
            Assert.assertEquals(3.0, cumSeries.getValue(cumSeries.getItemCount() - 1).doubleValue(), 0.01);
            Assert.assertNotNull("Expected right-hand total axis", modernTopPlot.getRangeAxis(1));
            Assert.assertTrue("Expected right-hand total axis to be visible", modernTopPlot.getRangeAxis(1).isVisible());

            JFreeChartUtils.saveChart(modernChart, "TransactionErrors", config.getChartDirectory(), width, config.getChartHeight());
            Assert.assertTrue(new File(config.getChartDirectory(), "TransactionErrors.webp").isFile());

            // Modern mode with zero errors adds no cumulative overlay or right axis
            final ValueSet emptyErrors = new ValueSet();
            final TimeSeries zeroErrTs = JFreeChartUtils.toAccumulatedBarTimeSeries(emptyErrors, width, START_TIME, END_TIME,
                                                                                    "Transaction Errors");
            final TimeSeries zeroRateTs = JFreeChartUtils.calculateRateTimeSeries(emptyErrors, totalVs, width, "Error Rate");
            final TimeSeries zeroAvgRateTs = JFreeChartUtils.createChartMovingAverageTimeSeries(zeroRateTs,
                                                                                                config.getCommonMovingAverageConfig());
            final JFreeChart zeroChart = provider.buildErrorsChart(zeroErrTs, zeroAvgRateTs, emptyErrors, "Transaction Errors");
            final XYPlot zeroTopPlot = (XYPlot) ((CombinedDomainXYPlot) zeroChart.getXYPlot()).getSubplots().get(0);
            Assert.assertNull(zeroTopPlot.getDataset(1));
            Assert.assertNull(zeroTopPlot.getRangeAxis(1));
        }
        finally
        {
            ConcurrentUsersTable.getInstance().clear();
        }
    }

    @Test
    public void generalReportRecordsMaxConcurrentUsersWithinChartWindow() throws IOException
    {
        Assert.assertEquals(0, GeneralReportProvider.computeMaxConcurrentUsers(new ValueSet(), START_TIME, END_TIME));

        final ReportGeneratorConfiguration config = createConfig();
        config.disableChartsGeneration();
        final GeneralReportProvider provider = new GeneralReportProvider();
        provider.setConfiguration(config);

        ConcurrentUsersTable.getInstance().clear();
        try
        {
            // Three distinct virtual users overlapping inside [START_TIME, END_TIME] -> peak = 3
            final long[][] inWindow = {
                { START_TIME + 20_000L, 20_000L },
                { START_TIME + 25_000L, 10_000L },
                { START_TIME + 30_000L, 20_000L }
            };
            for (int i = 0; i < inWindow.length; i++)
            {
                final TransactionData txn = new TransactionData("TInWindow");
                txn.setTestUserNumber(String.valueOf(i));
                txn.setTime(inWindow[i][0]);
                txn.setRunTime((int) inWindow[i][1]);
                provider.processDataRecord(txn);
            }

            // Four users overlapping strictly after END_TIME must be excluded by window bounds
            for (int i = 0; i < 4; i++)
            {
                final TransactionData outTxn = new TransactionData("TOutWindow");
                outTxn.setTestUserNumber(String.valueOf(i));
                outTxn.setTime(END_TIME + 20_000L);
                outTxn.setRunTime(15_000);
                provider.processDataRecord(outTxn);
            }

            final GeneralReport report = provider.createReportFragment();
            Assert.assertEquals(3, report.maxConcurrentUsers);
        }
        finally
        {
            ConcurrentUsersTable.getInstance().clear();
        }
    }

    private ReportGeneratorConfiguration createConfig() throws IOException
    {
        final ReportGeneratorConfiguration config = new ReportGeneratorConfiguration(null, null, null);
        config.setReportDirectory(tempFolder.newFolder("report_" + System.nanoTime()));
        config.setChartStartTime(START_TIME);
        config.setChartEndTime(END_TIME);
        return config;
    }

    private static void assertSubplotCounts(final JFreeChart chart, final int expectedLeft, final int expectedRight)
    {
        final CombinedRangeXYPlot outerPlot = (CombinedRangeXYPlot) chart.getXYPlot();
        final CombinedDomainXYPlot leftPlot = (CombinedDomainXYPlot) outerPlot.getSubplots().get(0);
        final CombinedDomainXYPlot rightPlot = (CombinedDomainXYPlot) outerPlot.getSubplots().get(1);
        Assert.assertEquals("Unexpected left subplot count", expectedLeft, leftPlot.getSubplots().size());
        Assert.assertEquals("Unexpected right subplot count", expectedRight, rightPlot.getSubplots().size());
    }
}
