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
import org.jfree.data.time.Second;
import org.jfree.data.time.TimeSeries;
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
import com.xceptance.xlt.report.util.JFreeChartUtils;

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
