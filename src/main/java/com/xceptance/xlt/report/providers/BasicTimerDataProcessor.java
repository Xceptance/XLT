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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.CombinedRangeXYPlot;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.xy.XYIntervalSeries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.xceptance.common.io.FileUtils;
import com.xceptance.xlt.api.engine.Data;
import com.xceptance.xlt.api.engine.TimerData;
import com.xceptance.xlt.api.report.AbstractReportProvider;
import com.xceptance.xlt.report.ReportGeneratorConfiguration;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartScale;
import com.xceptance.xlt.report.util.FixedSizeHistogramValueSet;
import com.xceptance.xlt.report.util.IntMinMaxTimeSeriesDataItem;
import com.xceptance.xlt.report.util.IntMinMaxValueSet;
import com.xceptance.xlt.report.util.IntSummaryStatistics;
import com.xceptance.xlt.report.util.JFreeChartUtils;
import com.xceptance.xlt.report.util.ReportUtils;
import com.xceptance.xlt.report.util.RuntimeHistogram;
import com.xceptance.xlt.report.util.TaskManager;
import com.xceptance.xlt.report.util.ValueSet;

/**
 * The {@link BasicTimerDataProcessor} class provides common functionality of a typical data processor that deals with
 * {@link TimerData} objects. This includes:
 * <ul>
 * <li>calculation of response time statistics</li>
 * <li>creation of response time charts</li>
 * </ul>
 */
public class BasicTimerDataProcessor extends AbstractDataProcessor
{
    private static final Logger log = LoggerFactory.getLogger(JFreeChartUtils.class);

    private final ValueSet countPerSecondValueSet = new ValueSet();

    private final ValueSet errorsPerSecondValueSet = new ValueSet();

    private final IntSummaryStatistics runTimeStatistics = new IntSummaryStatistics();

    private final RuntimeHistogram runTimeHistogram = new RuntimeHistogram(10);

    private final double[] percentiles;

    private final IntMinMaxValueSet runTimeValueSet;

    private final FixedSizeHistogramValueSet histogramValueSet;

    private int totalErrors = 0;

    private final int minMaxValueSetSize;

    /**
     * Constructor.
     *
     * @param name
     *            the timer name
     * @param provider
     *            the provider that owns this data processor
     */
    public BasicTimerDataProcessor(final String name, final AbstractReportProvider provider)
    {
        super(name, provider);

        // setup run time value set
        minMaxValueSetSize = getChartWidth();
        runTimeValueSet = new IntMinMaxValueSet(minMaxValueSetSize);

        // setup histogram value set
        histogramValueSet = new FixedSizeHistogramValueSet(getChartHeight());

        // get percentile configuration
        percentiles = ((ReportGeneratorConfiguration) getConfiguration()).getRuntimePercentiles();
    }

    /**
     * Generates a run time timer report from the passed list of data records.
     *
     * @param generateHistogram
     *            whether histogram charts are to be generated as well
     * @return the timer report
     */
    public TimerReport createTimerReport(final boolean generateHistogram)
    {
        final String name = getName();

        // create report
        final TimerReport timerReport = createTimerReport();

        timerReport.mean = ReportUtils.convertToBigDecimal(runTimeStatistics.getMean());
        timerReport.errors = totalErrors;
        timerReport.max = runTimeStatistics.getMaximum();
        timerReport.min = runTimeStatistics.getMinimum();
        timerReport.name = name;
        timerReport.deviation = ReportUtils.convertToBigDecimal(runTimeStatistics.getStandardDeviation());
        timerReport.median = ReportUtils.convertToBigDecimal(runTimeHistogram.getMedianValue());

        // set the percentiles
        for (final double percentile : percentiles)
        {
            timerReport.percentiles.put("p" + ReportUtils.formatValue(percentile),
                                        ReportUtils.convertToBigDecimal(runTimeHistogram.getPercentile(percentile)));
        }

        // set the counts
        final double count = runTimeStatistics.getCount();
        final long duration = Math.max((getEndTime() - getStartTime()) / 1000, 1);

        timerReport.errorPercentage = ReportUtils.calculatePercentage(totalErrors, (int) count);
        timerReport.count = (int) count;
        timerReport.countPerSecond = ReportUtils.convertToBigDecimal(count / duration);
        timerReport.countPerMinute = ReportUtils.convertToBigDecimal(count * 60 / duration);
        timerReport.countPerHour = ReportUtils.convertToBigDecimal(count * 3600 / duration);
        timerReport.countPerDay = ReportUtils.convertToBigDecimal(count * 86400 / duration);

        if (getConfiguration().shouldChartsGenerated())
        {
            // post-process the run time series now as they will be needed for multiple charts
            final TimeSeries runTimeTimeSeries = JFreeChartUtils.toMinMaxTimeSeries(runTimeValueSet, "Runtime");

            // process common moving average
            final TimeSeries runTimeAverageTimeSeries = JFreeChartUtils.createChartMovingAverageTimeSeries(runTimeTimeSeries,
                                                                                                           getCommonMovingAverageConfig());
            // process additional moving averages, if they are configured
            final List<TimeSeries> additionalRunTimeAverageTimeSeriesList = getAdditionalMovingAverageConfigs().stream()
                                                                                                               .map(config -> JFreeChartUtils.createChartMovingAverageTimeSeries(runTimeTimeSeries,
                                                                                                                                                                                  config))
                                                                                                               .toList();

            final TimeSeries countPerSecondTimeSeries = JFreeChartUtils.toMinMaxTimeSeries(countPerSecondValueSet.toMinMaxValueSet(minMaxValueSetSize),
                                                                                           "Count/s");

            // create charts asynchronously
            final TaskManager taskManager = TaskManager.getInstance();

            taskManager.addTask(new Runnable()
            {
                @Override
                public void run()
                {
                    // determine the capping value
                    final int chartCappingValue = JFreeChartUtils.getChartCappingValue(getChartCappingInfo(), runTimeStatistics.getMean(),
                                                                                       runTimeStatistics.getMaximum());

                    final XYIntervalSeries runTimeHistogramSeries = histogramValueSet.toSeries("Distribution");

                    final TimeSeries errorsPerSecondTimeSeries = JFreeChartUtils.toAccumulatedBarTimeSeries(errorsPerSecondValueSet,
                                                                                                            minMaxValueSetSize,
                                                                                                            getStartTime(), getEndTime(),
                                                                                                            "Errors");

                    saveResponseTimeChart(name, runTimeTimeSeries, runTimeAverageTimeSeries, runTimeHistogramSeries,
                                          errorsPerSecondTimeSeries, chartCappingValue);
                }
            });

            taskManager.addTask(new Runnable()
            {
                @Override
                public void run()
                {
                    saveResponseTimeAverageChart(name, runTimeTimeSeries, runTimeAverageTimeSeries, timerReport.median.doubleValue(),
                                                 timerReport.mean.doubleValue(), additionalRunTimeAverageTimeSeriesList);
                }
            });

            taskManager.addTask(new Runnable()
            {
                @Override
                public void run()
                {
                    saveCountPerSecondChart(name, countPerSecondTimeSeries);
                }
            });

            // create JSON data file asynchronously
            if (((ReportGeneratorConfiguration) getConfiguration()).dynamicChartsEnabled())
            {
                taskManager.addTask(() -> saveResponseTimeSeriesAsJson(name, runTimeTimeSeries, countPerSecondTimeSeries));
            }
        }

        return timerReport;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void processDataRecord(final Data stat)
    {
        final TimerData timerStats = (TimerData) stat;

        // we record the data at the time the timer has finished
        final long endTime = timerStats.getEndTime();
        final int runTime = timerStats.getRunTime();

        // update the stats
        runTimeHistogram.addValue(runTime);
        runTimeStatistics.addValue(runTime);

        // update the time series
        runTimeValueSet.addOrUpdateValue(endTime, runTime);
        countPerSecondValueSet.addOrUpdateValue(endTime, 1);
        histogramValueSet.addValue(runTime);

        // handle errors
        if (timerStats.hasFailed())
        {
            totalErrors++;

            // we expect the timer to be failed around the same time as it has finished
            errorsPerSecondValueSet.addOrUpdateValue(endTime, 1);
        }
    }

    /**
     * Returns the collected runtimes. Used to build the AI data time series, which needs the values themselves rather
     * than the chart series derived from them.
     *
     * @return the runtime value set
     */
    protected IntMinMaxValueSet getRunTimeValueSet()
    {
        return runTimeValueSet;
    }

    protected ValueSet getCountPerSecondValueSet()
    {
        return countPerSecondValueSet;
    }

    protected ValueSet getErrorsPerSecondValueSet()
    {
        return errorsPerSecondValueSet;
    }

    protected FixedSizeHistogramValueSet getHistogramValueSet()
    {
        return histogramValueSet;
    }

    /**
     * Creates a combined chart with the given title where the response times as well as the errors are shown one upon
     * the other.
     *
     * @param chartTitle
     *            the chart title
     * @param responseTimeSeries
     *            the response time series
     * @param responseTimeAverageSeries
     *            the response time average series
     * @param responseTimeHistogramSeries
     *            the response time histogram series
     * @param errorsSeries
     *            the errors series
     * @param chartCappingValue
     *            the value at which to cap the chart's y-axis
     * @return the chart
     */
    protected JFreeChart createResponseTimeAndErrorsChart(final String chartTitle, final TimeSeries responseTimeSeries,
                                                          final TimeSeries responseTimeAverageSeries,
                                                          final XYIntervalSeries responseTimeHistogramSeries, final TimeSeries errorsSeries,
                                                          final int chartCappingValue)
    {
        final ChartScale chartScale = ((ReportGeneratorConfiguration) getConfiguration()).getChartScale();
        final boolean modern = JFreeChartUtils.isModernChartStyle();
        ValueAxis responseTimeRangeAxis = null;
        long cumulativeErrorTotal = 0L;

        // create outer combined plot
        final CombinedRangeXYPlot outerCombinedPlot = new CombinedRangeXYPlot();
        outerCombinedPlot.setGap(4);
        outerCombinedPlot.getRangeAxis().setVisible(false);

        // add the left plot
        {
            // create the left stacked plot
            final CombinedDomainXYPlot leftCombinedPlot = JFreeChartUtils.createCombinedPlot(getStartTime(), getEndTime());

            outerCombinedPlot.add(leftCombinedPlot, 15);

            // add response time plot
            final XYPlot responseTimePlot = JFreeChartUtils.createLinePlot(responseTimeSeries, responseTimeAverageSeries,
                                                                           getCommonMovingAverageConfig(), null, "Runtime [ms]", true, true,
                                                                           chartScale, chartCappingValue);

            leftCombinedPlot.add(responseTimePlot, 3);

            // always include the error plot so all timer charts share a consistent layout
            final String errorAxisTitle = modern ? String.valueOf(errorsSeries.getKey()) : "Errors";
            final XYPlot errorPlot = JFreeChartUtils.createBarPlot(new TimeSeriesCollection(errorsSeries), null, errorAxisTitle,
                                                                   JFreeChartUtils.COLOR_ERROR);
            if (modern)
            {
                cumulativeErrorTotal = JFreeChartUtils.addCumulativeErrorTotalOverlay(errorPlot, errorsPerSecondValueSet,
                                                                                      minMaxValueSetSize, getStartTime(), getEndTime(),
                                                                                      false);
            }

            leftCombinedPlot.add(errorPlot, 1);

            // remember response time range axis so the side histogram mirrors linear, log, or auto-split geometry
            responseTimeRangeAxis = responseTimePlot.getRangeAxis();
        }

        // add the right plot
        {
            // create the right stacked plot
            final CombinedDomainXYPlot rightCombinedPlot = new CombinedDomainXYPlot();
            rightCombinedPlot.setGap(16.0);
            rightCombinedPlot.getDomainAxis().setVisible(false);

            outerCombinedPlot.add(rightCombinedPlot, 1);

            // add histogram plot
            final XYPlot histogramPlot = JFreeChartUtils.createHistogramPlot(responseTimeHistogramSeries, responseTimeRangeAxis,
                                                                             responseTimeSeries, chartScale, chartCappingValue);

            rightCombinedPlot.add(histogramPlot, 3);

            // add right-hand cumulative total axis aligned with the error subplot when errors occurred, else blank spacer
            final XYPlot errorRightPlot = (modern && cumulativeErrorTotal > 0L)
                                                                                ? JFreeChartUtils.createErrorTotalRightAxisPlot(cumulativeErrorTotal)
                                                                                : JFreeChartUtils.createSpacerPlot();

            rightCombinedPlot.add(errorRightPlot, 1);
        }

        // finally create the chart
        return JFreeChartUtils.createChart(chartTitle, outerCombinedPlot);
    }

    /**
     * Creates a chart from the given run time values and stores it to the passed directory. The chart contains graphs
     * for the moving average, the median and the average, but not the actual timer values.
     *
     * @param name
     *            the chart title
     * @param responseTimeSeries
     *            the response time series
     * @param responseTimeAverageSeries
     *            the response time average series
     * @param median
     *            the median of the values in the response times series
     * @param mean
     *            the mean of the values in the response times series
     */
    private JFreeChart createResponseTimeAverageChart(final String name, final TimeSeries responseTimeSeries,
                                                      final TimeSeries responseTimeAverageSeries, final double median, final double mean,
                                                      final List<TimeSeries> additionalResponseTimeAverageSeriesList)
    {
        // create and setup chart
        final JFreeChart chart = JFreeChartUtils.createAverageLineChart("Runtime", name, "Runtime [ms]", responseTimeSeries,
                                                                        responseTimeAverageSeries, median, mean, getStartTime(),
                                                                        getEndTime(), additionalResponseTimeAverageSeriesList);

        return chart;
    }

    /**
     * Creates a new {@link TimerReport} instance. This method is intended to be overridden by sub classes.
     *
     * @return the timer report
     */
    protected TimerReport createTimerReport()
    {
        return new TimerReport();
    }

    /**
     * Creates a count per second chart from the values in the passed time series. The chart's title and file name are
     * derived from the specified timer name. The chart is generated to the charts directory.
     *
     * @param timerName
     *            the name of the timer
     * @param timeSeries
     *            the values
     */
    private void saveCountPerSecondChart(final String timerName, final TimeSeries timeSeries)
    {
        // System.out.println("Creating count per second chart for timer '" + timerName + "' ... ");

        // final long start = TimerUtils.getTime();

        final JFreeChart chart = JFreeChartUtils.createLineChart(timerName, "Count", timeSeries, getStartTime(), getEndTime(), true,
                                                                 getCommonMovingAverageConfig());

        JFreeChartUtils.saveChart(chart, timerName + "_CountPerSecond", getChartDir(), getChartWidth(), getChartHeight());

        // System.out.printf("OK (%,d values, %,d ms)\n", timeSeries.getItemCount(), TimerUtils.getTime() - start);
    }

    /**
     * Creates a chart from the run time values in the passed list of data records, which only contains graphs for the
     * moving average, the median and the average, but not the actual runtime values.
     *
     * @param timerName
     *            the name of the timer
     * @param responseTimeSeries
     *            the response time series
     * @param responseTimeAverageSeries
     *            the response time average series
     * @param median
     *            the median of the values in the response times series
     * @param mean
     *            the mean of the values in the response times series
     */
    private void saveResponseTimeAverageChart(final String timerName, final TimeSeries responseTimeSeries,
                                              final TimeSeries responseTimeAverageSeries, final double median, final double mean,
                                              final List<TimeSeries> additionalResponseTimeAverageSeriesList)
    {
        // System.out.println("Creating average chart for timer '" + timerName + "' ... ");

        // final long start = TimerUtils.getTime();

        final JFreeChart chart = createResponseTimeAverageChart(timerName, responseTimeSeries, responseTimeAverageSeries, median, mean,
                                                                additionalResponseTimeAverageSeriesList);

        JFreeChartUtils.saveChart(chart, timerName + "_Average", getChartDir(), getChartWidth(), getChartHeight());

        // System.out.printf("OK (%,d values, %,d ms)\n", runTimeTimeSeries.getItemCount(), TimerUtils.getTime() -
        // start);
    }

    /**
     * Creates a chart from the run time values in the passed list of data records. The chart contains not only the run
     * time values, but also indicators when an error had occurred. The chart's title and file name are derived from the
     * specified timer name. The chart is generated to the charts directory.
     *
     * @param timerName
     *            the name of the timer
     * @param responseTimeSeries
     *            the response time series
     * @param responseTimeAverageSeries
     *            the response time average series
     * @param responseTimeHistogramSeries
     *            the response time histogram series
     * @param errorsSeries
     *            the error series
     * @param chartCappingValue
     *            the value at which to cap the chart's y-axis
     */
    private void saveResponseTimeChart(final String timerName, final TimeSeries responseTimeSeries,
                                       final TimeSeries responseTimeAverageSeries, final XYIntervalSeries responseTimeHistogramSeries,
                                       final TimeSeries errorsSeries, final int chartCappingValue)
    {
        // System.out.println("Creating response time chart for timer '" + timerName + "' ... ");

        // final long start = TimerUtils.getTime();

        // create and save chart
        final JFreeChart chart = createResponseTimeAndErrorsChart(timerName, responseTimeSeries, responseTimeAverageSeries,
                                                                  responseTimeHistogramSeries, errorsSeries, chartCappingValue);

        // HACK: make transaction charts 150% of the height
        int height = getChartHeight();
        if (this instanceof TransactionDataProcessor)
        {
            height = height * 150 / 100;
        }

        JFreeChartUtils.saveChart(chart, timerName, getChartDir(), getChartWidth(), height);

        // System.out.printf("OK (%,d values, %,d ms)\n", runTimeTimeSeries.getItemCount(), TimerUtils.getTime() -
        // start);
    }

    /**
     * Writes the passed time series data to a JSON file in the charts directory. The data in this file is later read
     * from the load test report and forms the basis for interactive charts.
     *
     * @param timerName
     *            the name of the timer
     * @param responseTimeSeries
     *            the response time series
     * @param countPerSecondTimeSeries
     *            the count/s time series
     */
    private void saveResponseTimeSeriesAsJson(final String timerName, final TimeSeries responseTimeSeries,
                                              TimeSeries countPerSecondTimeSeries)
    {
        final int size = responseTimeSeries.getItems().size();

        // build a JSON string with the series data
        final StringBuilder sb = new StringBuilder();
        sb.append('[');
        for (int i = 0; i < size; i++)
        {
            final IntMinMaxTimeSeriesDataItem responseTimeDataItem = (IntMinMaxTimeSeriesDataItem) responseTimeSeries.getDataItem(i);

            // get the count/s value that corresponds to the runtime value
            // (we cannot use the index as there are potentially more data items in the count/s series)
            final IntMinMaxTimeSeriesDataItem countPerSecondDataItem = (IntMinMaxTimeSeriesDataItem) countPerSecondTimeSeries.getDataItem(responseTimeDataItem.getPeriod());

            sb.append('[');
            sb.append(responseTimeDataItem.getPeriod().getFirstMillisecond());
            sb.append(',');
            sb.append(responseTimeDataItem.getMinMaxValue().getAverageValue());
            sb.append(',');
            sb.append(responseTimeDataItem.getMinMaxValue().getMinimumValue());
            sb.append(',');
            sb.append(responseTimeDataItem.getMinMaxValue().getMaximumValue());
            sb.append(',');
            sb.append(countPerSecondDataItem.getMinMaxValue().getAverageValue());
            sb.append(']');

            if (i < size - 1)
            {
                sb.append(',');
            }
        }
        sb.append(']');

        // save the JSON string (and JS callback wrapper for offline file:/// dynamic charts) to the charts directory
        final String safeBaseName = FileUtils.convertIllegalCharsInFileName(timerName);
        final File chartDir = getChartDir();
        final File jsonFile = new File(chartDir, safeBaseName + ".json");
        final File jsFile = new File(chartDir, safeBaseName + ".js");

        try
        {
            Files.writeString(jsonFile.toPath(), sb, StandardCharsets.UTF_8);
            final String jsWrapper = com.xceptance.xlt.report.modern.ModernReportGenerator.buildChartSeriesJsWrapper(
                chartDir.getName(), safeBaseName, sb);
            Files.writeString(jsFile.toPath(), jsWrapper, StandardCharsets.UTF_8);
        }
        catch (final IOException e)
        {
            log.error("Failed to create JSON/JS chart data file '{}'", jsonFile, e);
        }
    }
}
