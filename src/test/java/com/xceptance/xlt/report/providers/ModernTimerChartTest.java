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
 * Verifies subplot collapsing and zero-error handling in {@link ActionDataProcessor} and
 * {@link TransactionDataProcessor} when modern chart styling is active while classic mode preserves all subplots.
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
        JFreeChartUtils.setModernRuntimePercentile(JFreeChartUtils.DEFAULT_MODERN_RUNTIME_PERCENTILE);
    }

    @Test
    public void actionZeroErrorSubplotCollapsedInModernModeOnly() throws IOException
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

        // Modern mode collapses the empty Errors subplot (left: Runtime, right: Distribution)
        JFreeChartUtils.setModernChartStyle(true);
        final TimeSeries modernErrSeries = JFreeChartUtils.toAccumulatedBarTimeSeries(processor.getErrorsPerSecondValueSet(),
                                                                                        config.getChartWidth(), START_TIME, END_TIME,
                                                                                        "Errors");
        final JFreeChart modernZeroErrChart = processor.createResponseTimeAndErrorsChart("HomePage", runtimeSeries, avgSeries, histSeries,
                                                                                         modernErrSeries, -1);
        assertSubplotCounts(modernZeroErrChart, 1, 1);
        JFreeChartUtils.saveChart(modernZeroErrChart, "HomePage_ZeroErr", config.getChartDirectory(), 900, 300);
        Assert.assertTrue(new File(config.getChartDirectory(), "HomePage_ZeroErr.webp").isFile());

        // Adding a failure restores the error subplot in modern mode
        final TimeSeries nonEmptyErrors = new TimeSeries("Errors/s");
        nonEmptyErrors.add(new Second(new Date(START_TIME + 30_000L)), 2);
        final JFreeChart modernWithErrChart = processor.createResponseTimeAndErrorsChart("HomePage", runtimeSeries, avgSeries, histSeries,
                                                                                         nonEmptyErrors, -1);
        assertSubplotCounts(modernWithErrChart, 2, 2);
    }

    @Test
    public void transactionZeroErrorAndEventSubplotsCollapsedInModernModeOnly() throws IOException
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

        // Modern mode with 0 errors and 0 events collapses down to 1 (Runtime + Distribution)
        JFreeChartUtils.setModernChartStyle(true);
        final JFreeChart modernCleanChart = processor.createResponseTimeAndErrorsChart("TOrder", runtimeSeries, avgSeries, histSeries,
                                                                                       new TimeSeries("Errors/s"), -1);
        assertSubplotCounts(modernCleanChart, 1, 1);
        JFreeChartUtils.saveChart(modernCleanChart, "TOrder_Clean", config.getChartDirectory(), 900, 450);

        // With errors present (>0) and 0 events: 3 subplots (Runtime, Errors, Errors [%])
        final TransactionData failedTxn = new TransactionData("TOrder");
        failedTxn.setTime(START_TIME + 45_000L);
        failedTxn.setRunTime(400);
        failedTxn.setFailed(true);
        processor.processDataRecord(failedTxn);

        final TimeSeries nonEmptyErrors = new TimeSeries("Errors/s");
        nonEmptyErrors.add(new Second(new Date(START_TIME + 45_000L)), 1);
        final JFreeChart modernErrOnlyChart = processor.createResponseTimeAndErrorsChart("TOrder", runtimeSeries, avgSeries, histSeries,
                                                                                         nonEmptyErrors, -1);
        assertSubplotCounts(modernErrOnlyChart, 3, 3);
        JFreeChartUtils.saveChart(modernErrOnlyChart, "TOrder_ErrOnly", config.getChartDirectory(), 900, 450);

        // Adding an event restores Events too (all 4 subplots)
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
