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
package com.xceptance.xlt.report.util;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.Date;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.LegendItem;
import org.jfree.chart.LegendItemCollection;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.block.BlockBorder;
import org.jfree.chart.block.LineBorder;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.CombinedRangeXYPlot;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYBarRenderer;
import org.jfree.chart.ui.HorizontalAlignment;
import org.jfree.data.Range;
import org.jfree.data.category.DefaultCategoryDataset;
import org.jfree.data.time.Minute;
import org.jfree.data.time.Second;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.xy.XYIntervalSeries;
import org.jfree.data.xy.XYIntervalSeriesCollection;
import org.junit.After;
import org.junit.Assert;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.xceptance.xlt.api.report.MovingAverageConfiguration;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartScale;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartValueDisplay;
import com.xceptance.xlt.report.ReportGeneratorMain;

import junitparams.JUnitParamsRunner;
import junitparams.Parameters;

/**
 * @author Sebastian Oerding
 */
@RunWith(JUnitParamsRunner.class)
public class JFreeChartUtilsTest
{
    /**
     * This tests {@link JFreeChartUtils#toMinMaxTimeSeries(IntMinMaxValueSet, String)} and causes an error due to a
     * large scale in the MinMaxValueSet and multiplication with 1000 in the method in JFreeChartUtils.
     */
    @Ignore
    @Test
    public void testToMinMaxTimeSeries_OverFlowProblem()
    {
        // System.out.println("TEST Overflow error due to large scale and multiplication with 1000");
        final IntMinMaxValueSet set = new IntMinMaxValueSet(2);
        set.addOrUpdateValue(1288483261166L, 3);
        set.addOrUpdateValue(0, 4);

        JFreeChartUtils.toMinMaxTimeSeries(set, "Test");
    }

    /**
     * Thus test was used to investigate for the problem. But it is sufficient to have a timers.csv with the timestamps
     * &quot;1288483983648&quot; and &quot;1288487582077&quot; for example.
     */
    @SuppressWarnings("unused")
    @Ignore
    @Test
    public void testDataFromBugTracker()
    {
        // You have to set an appropriate path
        final String path = null; // "/home/soerding/Downloads/xlt-4.1.7-r8411/results/20120305-113923"
        if (path != null)
        {
            ReportGeneratorMain.main(new String[]
                {
                    path
                });
        }
        else
        {
            Assert.fail("You should not call this test accidentally.");
        }
    }

    @Ignore
    @Test
    public void testNewSeconds()
    {
        final Second s1 = new Second(new Date(1288483983648L)); // Sun Oct 31 02:13:03 CEST 2010
        final Second s2 = new Second(new Date(1288487583648L)); // Sun Oct 31 02:13:03 CET 2010
        Assert.assertFalse("Equal first millisecond!", s1.getFirstMillisecond() == s2.getFirstMillisecond()); // fails
        Assert.assertFalse("Equal serial index!", s1.getSerialIndex() == s2.getSerialIndex()); // fails
        Assert.assertFalse("Equal hash code!", s1.hashCode() == s2.hashCode()); // fails
        final TimeSeries t = new TimeSeries("test");
        t.add(s1, 1.0);
        t.add(s2, 1.0); // fails
    }

    /**
     * Test that moving average series is calculated correctly for a source series with no time gaps between data
     * points.
     */
    @Test
    @Parameters(method = "provideMovingAverageConfigs")
    public void createMovingAverageTimeSeries(final MovingAverageConfiguration movingAverageConfig)
    {
        // Prepare source series with not time gaps between data points
        final TimeSeries series = new TimeSeries("Test");
        series.add(getSecond(10), 100);
        series.add(getSecond(11), 200);
        series.add(getSecond(12), 900);
        series.add(getSecond(13), 700);
        series.add(getSecond(14), 650);
        series.add(getSecond(15), 300);
        series.add(getSecond(16), 2200);
        series.add(getSecond(17), 200);
        series.add(getSecond(18), 0);
        series.add(getSecond(19), 422.5);
        series.add(getSecond(20), 27.5);
        series.add(getSecond(21), 450);

        // Calculate average over the last 25% of values or the last 3 seconds. Since there are 12 points in total with
        // no gaps, this results in the average over the last 3 points in both cases.
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(series, movingAverageConfig);

        // Validate result name and size
        Assert.assertEquals("Test Average (" + movingAverageConfig.getName() + ")", result.getKey());
        Assert.assertEquals(12, result.getItemCount());

        // Time periods of the result series should match time periods of the source series
        Assert.assertEquals(getSecond(10), result.getTimePeriod(0));
        Assert.assertEquals(getSecond(11), result.getTimePeriod(1));
        Assert.assertEquals(getSecond(12), result.getTimePeriod(2));
        Assert.assertEquals(getSecond(13), result.getTimePeriod(3));
        Assert.assertEquals(getSecond(14), result.getTimePeriod(4));
        Assert.assertEquals(getSecond(15), result.getTimePeriod(5));
        Assert.assertEquals(getSecond(16), result.getTimePeriod(6));
        Assert.assertEquals(getSecond(17), result.getTimePeriod(7));
        Assert.assertEquals(getSecond(18), result.getTimePeriod(8));
        Assert.assertEquals(getSecond(19), result.getTimePeriod(9));
        Assert.assertEquals(getSecond(20), result.getTimePeriod(10));
        Assert.assertEquals(getSecond(21), result.getTimePeriod(11));

        // Validate result values are average over the last 3 points of the source series
        Assert.assertEquals(100.0, result.getValue(0));
        Assert.assertEquals(150.0, result.getValue(1));
        Assert.assertEquals(400.0, result.getValue(2));
        Assert.assertEquals(600.0, result.getValue(3));
        Assert.assertEquals(750.0, result.getValue(4));
        Assert.assertEquals(550.0, result.getValue(5));
        Assert.assertEquals(1050.0, result.getValue(6));
        Assert.assertEquals(900.0, result.getValue(7));
        Assert.assertEquals(800.0, result.getValue(8));
        Assert.assertEquals(207.5, result.getValue(9));
        Assert.assertEquals(150.0, result.getValue(10));
        Assert.assertEquals(300.0, result.getValue(11));
    }

    /**
     * Test percentage average is calculated correctly if there are time gaps between points in the source series.
     */
    @Test
    public void createMovingAverageTimeSeries_percentageAverage_gapsBetweenPoints()
    {
        // Prepare series with gaps between time values
        final TimeSeries series = new TimeSeries("Test");
        series.add(getSecond(10), 100);
        series.add(getSecond(25), 200);
        series.add(getSecond(200), 900);
        series.add(getSecond(500), 700);
        series.add(getSecond(750), 650);
        series.add(getSecond(1521), 300);
        series.add(getSecond(2700), 2200);
        series.add(getSecond(2701), 200);
        series.add(getSecond(3600), 0);
        series.add(getSecond(3601), 422.5);

        // Calculate moving average over the last 33% of values.
        // In this case this means "over the last 3 data points"; time gaps between points are ignored.
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(series,
                                                                                MovingAverageConfiguration.createPercentageConfig(33));

        // Validate result series name and size
        Assert.assertEquals("Test Average (33%)", result.getKey());
        Assert.assertEquals(10, result.getItemCount());

        // Time periods in result series should match time periods of the source series
        Assert.assertEquals(getSecond(10), result.getTimePeriod(0));
        Assert.assertEquals(getSecond(25), result.getTimePeriod(1));
        Assert.assertEquals(getSecond(200), result.getTimePeriod(2));
        Assert.assertEquals(getSecond(500), result.getTimePeriod(3));
        Assert.assertEquals(getSecond(750), result.getTimePeriod(4));
        Assert.assertEquals(getSecond(1521), result.getTimePeriod(5));
        Assert.assertEquals(getSecond(2700), result.getTimePeriod(6));
        Assert.assertEquals(getSecond(2701), result.getTimePeriod(7));
        Assert.assertEquals(getSecond(3600), result.getTimePeriod(8));
        Assert.assertEquals(getSecond(3601), result.getTimePeriod(9));

        // Validate result values are the averages over the last 3 data points regardless of the time between points
        Assert.assertEquals(100.0, result.getValue(0));
        Assert.assertEquals(150.0, result.getValue(1));
        Assert.assertEquals(400.0, result.getValue(2));
        Assert.assertEquals(600.0, result.getValue(3));
        Assert.assertEquals(750.0, result.getValue(4));
        Assert.assertEquals(550.0, result.getValue(5));
        Assert.assertEquals(1050.0, result.getValue(6));
        Assert.assertEquals(900.0, result.getValue(7));
        Assert.assertEquals(800.0, result.getValue(8));
        Assert.assertEquals(207.5, result.getValue(9));
    }

    /**
     * Test time average is calculated correctly if there are time gaps between points in the source series.
     */
    @Test
    public void createMovingAverageTimeSeries_timeAverage_gapsBetweenPoints()
    {
        // Prepare series with gaps between time values, so the number of data points in the average interval fluctuates
        final TimeSeries series = new TimeSeries("Test");
        series.add(getSecond(10), 100);
        series.add(getSecond(25), 200);
        series.add(getSecond(200), 300);
        series.add(getSecond(500), 1000);
        series.add(getSecond(750), 150);
        series.add(getSecond(1521), 850);
        series.add(getSecond(2700), 1300);
        series.add(getSecond(2701), 100);
        series.add(getSecond(3600), 50);
        series.add(getSecond(3601), 2);

        // Calculate moving average over the last 900 seconds (i.e. 15 minutes)
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(series, MovingAverageConfiguration.createTimeConfig(900));

        // Validate result series name and size
        Assert.assertEquals("Test Average (900s)", result.getKey());
        Assert.assertEquals(10, result.getItemCount());

        // Time periods in result series should match time periods of the source series
        Assert.assertEquals(getSecond(10), result.getTimePeriod(0));
        Assert.assertEquals(getSecond(25), result.getTimePeriod(1));
        Assert.assertEquals(getSecond(200), result.getTimePeriod(2));
        Assert.assertEquals(getSecond(500), result.getTimePeriod(3));
        Assert.assertEquals(getSecond(750), result.getTimePeriod(4));
        Assert.assertEquals(getSecond(1521), result.getTimePeriod(5));
        Assert.assertEquals(getSecond(2700), result.getTimePeriod(6));
        Assert.assertEquals(getSecond(2701), result.getTimePeriod(7));
        Assert.assertEquals(getSecond(3600), result.getTimePeriod(8));
        Assert.assertEquals(getSecond(3601), result.getTimePeriod(9));

        // Validate result values are the averages over the last X data points in the average time interval
        Assert.assertEquals(100.0, result.getValue(0)); // average over 1 value
        Assert.assertEquals(150.0, result.getValue(1)); // average over 2 values
        Assert.assertEquals(200.0, result.getValue(2)); // average over 3 values
        Assert.assertEquals(400.0, result.getValue(3)); // average over 4 values
        Assert.assertEquals(350.0, result.getValue(4)); // average over 5 values
        Assert.assertEquals(500.0, result.getValue(5)); // average over 2 values
        Assert.assertEquals(1300.0, result.getValue(6)); // average over 1 value
        Assert.assertEquals(700.0, result.getValue(7)); // average over 2 values
        Assert.assertEquals(75.0, result.getValue(8)); // average over 2 values
        Assert.assertEquals(26.0, result.getValue(9)); // average over 2 values
    }

    /**
     * Test percentage average is calculated correctly for the min percentage value or even lower values (i.e. "1%" or
     * less). Values lower than the minimum of "1%" should still result in the average over 1% of values.
     */
    @Test
    @Parameters(value =
        {
            "1", "0", "-1"
    })
    public void createMovingAverageTimeSeries_percentageAverage_minOrLowerValues(final int percentage)
    {
        // Prepare a simple series with 200 values, so the average over the last 1% of values is the average over the
        // last 2 data points
        final TimeSeries series = new TimeSeries("Test");
        for (int i = 0; i < 200; i++)
        {
            // Use iteration index as the time and value for simplicity
            series.add(getSecond(i), i);
        }

        // The used percentage values result in "the average over the last 1% of values". In this case, this is the
        // average over the last 2 data points.
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(series,
                                                                                MovingAverageConfiguration.createPercentageConfig(percentage));

        // Validate result series name and size
        Assert.assertEquals("Test Average (" + percentage + "%)", result.getKey());
        Assert.assertEquals(200, result.getItemCount());

        // Validate first point of the result series matches source series
        Assert.assertEquals(getSecond(0), result.getTimePeriod(0));
        Assert.assertEquals(0.0, result.getValue(0));

        // The remaining points of the result series should be the average over the last 2 data points
        for (int i = 1; i < 200; i++)
        {
            Assert.assertEquals(getSecond(i), result.getTimePeriod(i));
            Assert.assertEquals(((double) (2 * i - 1)) / 2, result.getValue(i));
        }
    }

    /**
     * Test time average is calculated correctly for the min time interval value or even lower values (i.e. "1s" or
     * less). Config values lower than the minimum of "1s" should still result in the average over a 1s interval.
     */
    @Test
    @Parameters(value =
        {
            "1", "0", "-1"
    })
    public void createMovingAverageTimeSeries_timeAverage_minOrLowerValues(final int seconds)
    {
        // Prepare source series
        final TimeSeries series = new TimeSeries("Test");
        series.add(getSecond(11), 100);
        series.add(getSecond(12), 200);
        series.add(getSecond(13), 900);
        series.add(getSecond(15), 500);
        series.add(getSecond(16), 400);

        // The used second values result in "the average over the last 1 second". Since the resolution of the source
        // series is 1 second, this is the average over 1 data point, i.e. the result is identical to the source series.
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(series,
                                                                                MovingAverageConfiguration.createTimeConfig(seconds));

        // Validate result series name and size
        Assert.assertEquals("Test Average (" + seconds + "s)", result.getKey());
        Assert.assertEquals(5, result.getItemCount());

        // Time periods of the result series should match time periods of the source series
        Assert.assertEquals(getSecond(11), result.getTimePeriod(0));
        Assert.assertEquals(getSecond(12), result.getTimePeriod(1));
        Assert.assertEquals(getSecond(13), result.getTimePeriod(2));
        Assert.assertEquals(getSecond(15), result.getTimePeriod(3));
        Assert.assertEquals(getSecond(16), result.getTimePeriod(4));

        // Result values match values from the source series
        Assert.assertEquals(100.0, result.getValue(0));
        Assert.assertEquals(200.0, result.getValue(1));
        Assert.assertEquals(900.0, result.getValue(2));
        Assert.assertEquals(500.0, result.getValue(3));
        Assert.assertEquals(400.0, result.getValue(4));
    }

    /**
     * Test moving average is calculated correctly for configurations that reach or exceed the max value (i.e.
     * percentages of "100%" or higher, or times that are equal or greater than the source series runtime). In those
     * cases, the result series should return the averages over all previous points in the series.
     */
    @Test
    @Parameters(method = "provideMovingAverageConfigsWithMaxOrHigherValues")
    public void createMovingAverageTimeSeries_maxOrHigherValues(final MovingAverageConfiguration config)
    {
        // Prepare source series with a total time range of 3600 seconds
        final TimeSeries series = new TimeSeries("Test");
        series.add(getSecond(11), 100);
        series.add(getSecond(12), 200);
        series.add(getSecond(100), 900);
        series.add(getSecond(1500), 800);
        series.add(getSecond(3610), 1000);

        // Config values match or exceed 100% or the max series runtime, so average is calculated over all points in the
        // series so far
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(series, config);

        // Validate result series name and size
        Assert.assertEquals("Test Average (" + config.getName() + ")", result.getKey());
        Assert.assertEquals(5, result.getItemCount());

        // Time periods of the result series should match time periods of the source series
        Assert.assertEquals(getSecond(11), result.getTimePeriod(0));
        Assert.assertEquals(getSecond(12), result.getTimePeriod(1));
        Assert.assertEquals(getSecond(100), result.getTimePeriod(2));
        Assert.assertEquals(getSecond(1500), result.getTimePeriod(3));
        Assert.assertEquals(getSecond(3610), result.getTimePeriod(4));

        // Result values are average over all values in the series so far
        Assert.assertEquals(100.0, result.getValue(0)); // average over 1 value
        Assert.assertEquals(150.0, result.getValue(1)); // average over 2 values
        Assert.assertEquals(400.0, result.getValue(2)); // average over 3 values
        Assert.assertEquals(500.0, result.getValue(3)); // average over 4 values
        Assert.assertEquals(600.0, result.getValue(4)); // average over 5 values
    }

    /**
     * Test time average is calculated correctly if the time period setting of the source series is "Minute" instead of
     * "Second".
     */
    @Test
    public void createMovingAverageTimeSeries_timeAverage_seriesTimePeriodSettingIsMinute()
    {
        // Prepare source series with a "Minute" time period setting instead of "Second"
        final TimeSeries series = new TimeSeries("Test");
        series.add(getMinute(2), 100);
        series.add(getMinute(3), 200);
        series.add(getMinute(4), 900);
        series.add(getMinute(7), 700);
        series.add(getMinute(9), 600);

        // Calculate average over the last 121 seconds (i.e. 2 minutes and 1 second)
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(series, MovingAverageConfiguration.createTimeConfig(121));

        // Time periods of the result series should match time periods of the source series
        Assert.assertEquals(getMinute(2), result.getTimePeriod(0));
        Assert.assertEquals(getMinute(3), result.getTimePeriod(1));
        Assert.assertEquals(getMinute(4), result.getTimePeriod(2));
        Assert.assertEquals(getMinute(7), result.getTimePeriod(3));
        Assert.assertEquals(getMinute(9), result.getTimePeriod(4));

        // Result values are average over all values in the time interval
        Assert.assertEquals(100.0, result.getValue(0)); // average over 1 value
        Assert.assertEquals(150.0, result.getValue(1)); // average over 2 values
        Assert.assertEquals(400.0, result.getValue(2)); // average over 3 values
        Assert.assertEquals(700.0, result.getValue(3)); // average over 1 values
        Assert.assertEquals(650.0, result.getValue(4)); // average over 2 values
    }

    /**
     * Test moving average calculation returns an empty result series if the source series is empty.
     */
    @Test
    @Parameters(method = "provideMovingAverageConfigs")
    public void createMovingAverageTimeSeries_emptySeries(final MovingAverageConfiguration config)
    {
        final TimeSeries result = JFreeChartUtils.createMovingAverageTimeSeries(new TimeSeries("Test"), config);
        Assert.assertEquals("Test Average (" + config.getName() + ")", result.getKey());
        Assert.assertEquals(0, result.getItemCount());
    }

    @After
    public void resetChartStyle()
    {
        JFreeChartUtils.setModernChartStyle(false);
        JFreeChartUtils.setModernChartScaleFactor(JFreeChartUtils.DEFAULT_MODERN_CHART_SCALE_FACTOR);
        JFreeChartUtils.setModernRuntimePercentiles(JFreeChartUtils.DEFAULT_MODERN_RUNTIME_PERCENTILES);
        JFreeChartUtils.setModernChartValueDisplay(JFreeChartUtils.DEFAULT_MODERN_CHART_VALUE_DISPLAY);
        JFreeChartUtils.setModernOutlierSplitRatio(JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO);
    }

    /**
     * Verifies that classic chart styling remains unchanged when modern chart styling is disabled.
     */
    @Test
    public void testClassicChartStylePreserved()
    {
        JFreeChartUtils.setModernChartStyle(false);

        final CombinedChartFixture fixture = createSampleCombinedChart();
        final BufferedImage image = JFreeChartUtils.renderChart(fixture.chart, 700, 400);

        Assert.assertEquals(700, image.getWidth());
        Assert.assertEquals(400, image.getHeight());

        Assert.assertEquals(new Color(0xFAFAFA), fixture.chart.getBackgroundPaint());
        Assert.assertEquals(HorizontalAlignment.CENTER, fixture.chart.getTitle().getHorizontalAlignment());
        Assert.assertEquals(new Color(0x333333), fixture.chart.getTitle().getPaint());
        Assert.assertTrue(fixture.chart.getLegend().getFrame() instanceof LineBorder);

        Assert.assertTrue(fixture.runtimePlot.isOutlineVisible());
        Assert.assertEquals(JFreeChartUtils.COLOR_MOVING_AVERAGE, fixture.runtimePlot.getRenderer(0).getSeriesPaint(0));
        Assert.assertEquals(JFreeChartUtils.COLOR_LINE, fixture.runtimePlot.getRenderer(1).getSeriesPaint(0));
        Assert.assertEquals(JFreeChartUtils.COLOR_HISTOGRAM, fixture.histogramPlot.getRenderer(0).getSeriesPaint(0));
        Assert.assertEquals(new Color(0xFAFAFA).getRGB(), image.getRGB(2, 2));
    }

    /**
     * Verifies that modern chart styling applies the clean surface, left-aligned title, borderless legend, open dashed
     * gridlines, Slate-Blue histogram bars, translucent scatter dots with opaque legend swatch, and subtle gray XLT
     * watermark without a pill background.
     */
    @Test
    public void testModernChartStyle()
    {
        JFreeChartUtils.setModernChartStyle(true);

        final CombinedChartFixture fixture = createSampleCombinedChart();
        final BufferedImage image = JFreeChartUtils.renderChart(fixture.chart, 700, 400);

        Assert.assertEquals(1400, image.getWidth());
        Assert.assertEquals(800, image.getHeight());

        Assert.assertEquals(Color.WHITE, fixture.chart.getBackgroundPaint());
        Assert.assertEquals(HorizontalAlignment.LEFT, fixture.chart.getTitle().getHorizontalAlignment());
        Assert.assertEquals(new Color(0x0F172A), fixture.chart.getTitle().getPaint());
        Assert.assertEquals(BlockBorder.NONE, fixture.chart.getLegend().getFrame());

        Assert.assertFalse(fixture.runtimePlot.isOutlineVisible());
        Assert.assertTrue(fixture.runtimePlot.isDomainGridlinesVisible());
        Assert.assertEquals(new Color(0xE2E8F0), fixture.runtimePlot.getDomainGridlinePaint());
        Assert.assertTrue(fixture.runtimePlot.isRangeGridlinesVisible());
        Assert.assertEquals(new Color(0xE2E8F0), fixture.runtimePlot.getRangeGridlinePaint());
        Assert.assertNull("Modern gridlines should be continuous to stay distinct from dots",
                           ((BasicStroke) fixture.runtimePlot.getRangeGridlineStroke()).getDashArray());
        Assert.assertTrue(fixture.runtimePlot.isRangeZeroBaselineVisible());
        Assert.assertEquals(new Color(0x94A3B8), fixture.runtimePlot.getRangeZeroBaselinePaint());
        Assert.assertEquals(new Color(0x1E293B), fixture.runtimePlot.getRangeAxis().getLabelPaint());
        Assert.assertEquals(new Color(0x334155), fixture.runtimePlot.getRangeAxis().getTickLabelPaint());
        Assert.assertTrue(fixture.runtimePlot.getRangeAxis().isAxisLineVisible());

        Assert.assertEquals(new Color(0x1D4ED8), fixture.runtimePlot.getRenderer(0).getSeriesPaint(0));

        Assert.assertEquals(JFreeChartUtils.MODERN_COLOR_PERCENTILE, fixture.runtimePlot.getRenderer(1).getSeriesPaint(0));
        final LegendItem p95LegendItem = fixture.runtimePlot.getRenderer(1).getLegendItem(1, 0);
        Assert.assertNotNull(p95LegendItem);
        Assert.assertEquals("P95 (5%)", p95LegendItem.getLabel());

        Assert.assertEquals(JFreeChartUtils.MODERN_COLOR_PERCENTILE_HIGH, fixture.runtimePlot.getRenderer(2).getSeriesPaint(0));
        final LegendItem p99LegendItem = fixture.runtimePlot.getRenderer(2).getLegendItem(2, 0);
        Assert.assertNotNull(p99LegendItem);
        Assert.assertEquals("P99 (5%)", p99LegendItem.getLabel());

        final ModernDotsRenderer dotsRenderer = (ModernDotsRenderer) fixture.runtimePlot.getRenderer(3);
        final Color dotColor = (Color) dotsRenderer.getSeriesPaint(0);
        Assert.assertEquals(ModernDotsRenderer.DOT_COLOR, dotColor);
        Assert.assertTrue("Modern scatter dot color should be translucent", dotColor.getAlpha() < 255);
        final LegendItem dotLegendItem = dotsRenderer.getLegendItem(3, 0);
        Assert.assertNotNull(dotLegendItem);
        Assert.assertEquals("Runtime", dotLegendItem.getLabel());
        Assert.assertTrue(dotLegendItem.getShape() instanceof Ellipse2D);

        final LegendItemCollection runtimeLegend = fixture.runtimePlot.getLegendItems();
        Assert.assertEquals(4, runtimeLegend.getItemCount());
        Assert.assertEquals("Runtime Average (5%)", runtimeLegend.get(0).getLabel());
        Assert.assertEquals("P95 (5%)", runtimeLegend.get(1).getLabel());
        Assert.assertEquals("P99 (5%)", runtimeLegend.get(2).getLabel());
        Assert.assertEquals("Runtime", runtimeLegend.get(3).getLabel());

        Assert.assertFalse(fixture.histogramPlot.isOutlineVisible());
        Assert.assertFalse(fixture.histogramPlot.isDomainGridlinesVisible());
        Assert.assertFalse(fixture.histogramPlot.isRangeGridlinesVisible());
        Assert.assertTrue(fixture.histogramPlot.isDomainZeroBaselineVisible());
        final XYBarRenderer histRenderer = (XYBarRenderer) fixture.histogramPlot.getRenderer(0);
        Assert.assertEquals(new Color(59, 130, 246, 85), histRenderer.getSeriesPaint(0));
        Assert.assertEquals(new Color(0x3B82F6), histRenderer.getSeriesOutlinePaint(0));
        Assert.assertTrue(histRenderer.isDrawBarOutline());

        Assert.assertTrue(fixture.errorPlot.isDomainGridlinesVisible());
        Assert.assertEquals(new Color(0xE2E8F0), fixture.errorPlot.getDomainGridlinePaint());
        Assert.assertEquals(new Color(0xDC2626), fixture.errorPlot.getRenderer(0).getSeriesPaint(0));
        Assert.assertEquals(Color.WHITE.getRGB(), image.getRGB(2, 2));
        // Top-right corner has plain gray (#94A3B8) XLT watermark text on white background (no pill fill)
        Assert.assertEquals(Color.WHITE.getRGB(), image.getRGB(1316, 20));
        assertModernWatermarkPresent(image, 700, 2.0);
    }

    /**
     * Verifies switching back and forth between classic and modern styles produces independent results without state
     * leakage.
     */
    @Test
    public void testClassicAndModernSideBySide()
    {
        JFreeChartUtils.setModernChartStyle(false);
        final CombinedChartFixture classicFirst = createSampleCombinedChart();
        JFreeChartUtils.renderChart(classicFirst.chart, 600, 360);
        Assert.assertEquals(new Color(0xFAFAFA), classicFirst.chart.getBackgroundPaint());
        Assert.assertTrue(classicFirst.runtimePlot.isOutlineVisible());

        JFreeChartUtils.setModernChartStyle(true);
        final CombinedChartFixture modern = createSampleCombinedChart();
        JFreeChartUtils.renderChart(modern.chart, 600, 360);
        Assert.assertEquals(Color.WHITE, modern.chart.getBackgroundPaint());
        Assert.assertFalse(modern.runtimePlot.isOutlineVisible());

        JFreeChartUtils.setModernChartStyle(false);
        final CombinedChartFixture classicSecond = createSampleCombinedChart();
        JFreeChartUtils.renderChart(classicSecond.chart, 600, 360);
        Assert.assertEquals(new Color(0xFAFAFA), classicSecond.chart.getBackgroundPaint());
        Assert.assertTrue(classicSecond.runtimePlot.isOutlineVisible());
        Assert.assertEquals(JFreeChartUtils.COLOR_HISTOGRAM, classicSecond.histogramPlot.getRenderer(0).getSeriesPaint(0));
    }

    /**
     * Verifies that custom modern chart scale factors (1x, fractional 1.5x, and 3x) scale both image dimensions and
     * the modern branding overlay proportionally.
     */
    @Test
    public void testModernChartScaleFactorCustom()
    {
        JFreeChartUtils.setModernChartStyle(true);

        JFreeChartUtils.setModernChartScaleFactor(1.0);
        final BufferedImage img1x = JFreeChartUtils.renderChart(createSampleCombinedChart().chart, 700, 400);
        Assert.assertEquals(700, img1x.getWidth());
        Assert.assertEquals(400, img1x.getHeight());
        assertModernWatermarkPresent(img1x, 700, 1.0);

        JFreeChartUtils.setModernChartScaleFactor(1.5);
        final BufferedImage img15x = JFreeChartUtils.renderChart(createSampleCombinedChart().chart, 700, 400);
        Assert.assertEquals(1050, img15x.getWidth());
        Assert.assertEquals(600, img15x.getHeight());
        assertModernWatermarkPresent(img15x, 700, 1.5);

        JFreeChartUtils.setModernChartScaleFactor(3.0);
        final BufferedImage img3x = JFreeChartUtils.renderChart(createSampleCombinedChart().chart, 700, 400);
        Assert.assertEquals(2100, img3x.getWidth());
        Assert.assertEquals(1200, img3x.getHeight());
        assertModernWatermarkPresent(img3x, 700, 3.0);
    }

    private static void assertModernWatermarkPresent(final BufferedImage image, final int logicalWidth, final double scale)
    {
        final int startX = (int) Math.floor((logicalWidth - 44) * scale);
        final int endX = (int) Math.ceil((logicalWidth - 10) * scale);
        final int startY = (int) Math.floor(8 * scale);
        final int endY = (int) Math.ceil(26 * scale);
        final int oldPillRgb = new Color(0x64748B).getRGB();
        boolean foundWatermarkPixel = false;
        for (int y = startY; y < endY; y++)
        {
            for (int x = startX; x < endX; x++)
            {
                final int rgb = image.getRGB(x, y);
                Assert.assertNotEquals("Modern chart should not render a pill background around XLT", oldPillRgb, rgb);
                if (rgb != Color.WHITE.getRGB())
                {
                    foundWatermarkPixel = true;
                }
            }
        }
        Assert.assertTrue("Modern chart should render the gray XLT watermark at scale " + scale, foundWatermarkPixel);
    }

    /**
     * Verifies that classic charts continue to render at 1x regardless of the modern chart scale factor.
     */
    @Test
    public void testClassicChartIgnoresModernScaleFactor()
    {
        JFreeChartUtils.setModernChartScaleFactor(3.0);
        JFreeChartUtils.setModernChartStyle(false);

        final BufferedImage image = JFreeChartUtils.renderChart(createSampleCombinedChart().chart, 700, 400);
        Assert.assertEquals(700, image.getWidth());
        Assert.assertEquals(400, image.getHeight());
    }

    /**
     * Verifies that invalid modern chart scale factors are rejected while preserving the previous valid value.
     */
    @Test
    public void testSetModernChartScaleFactorInvalid()
    {
        JFreeChartUtils.setModernChartScaleFactor(3.0);

        final double[] invalidFactors =
            {
                0.0, 0.5, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY
            };
        for (final double invalidFactor : invalidFactors)
        {
            Assert.assertThrows(IllegalArgumentException.class, () -> JFreeChartUtils.setModernChartScaleFactor(invalidFactor));
            Assert.assertEquals(3.0, JFreeChartUtils.getModernChartScaleFactor(), 0.0);
        }
    }

    /**
     * Verifies that {@link XltChartTheme} loads the bundled Roboto TrueType fonts from the classpath rather than
     * falling back to a system font, and applies them to all chart elements including plot no-data messages.
     */
    @Test
    public void testBundledRobotoFontsAppliedToAllChartElements()
    {
        for (final boolean modern : new boolean[]
            {
                false, true
            })
        {
            JFreeChartUtils.setModernChartStyle(modern);

            final String expectedMediumFont = modern ? "Roboto Condensed Medium" : "Roboto Medium";
            final String expectedRegularFont = modern ? "Roboto Condensed" : "Roboto Regular";

            final XltChartTheme theme = new XltChartTheme(modern);
            assertBundledRobotoFont("extraLargeFont", theme.getExtraLargeFont(), expectedMediumFont);
            assertBundledRobotoFont("largeFont", theme.getLargeFont(), expectedRegularFont);
            assertBundledRobotoFont("regularFont", theme.getRegularFont(), expectedRegularFont);
            assertBundledRobotoFont("smallFont", theme.getSmallFont(), expectedRegularFont);

            final CombinedChartFixture fixture = createSampleCombinedChart();
            JFreeChartUtils.renderChart(fixture.chart, 700, 400);

            assertBundledRobotoFont("chart title", fixture.chart.getTitle().getFont(), expectedMediumFont);
            assertBundledRobotoFont("legend", fixture.chart.getLegend().getItemFont(), expectedRegularFont);
            assertBundledRobotoFont("outerPlot noDataMessage", fixture.chart.getPlot().getNoDataMessageFont(), expectedRegularFont);
            assertBundledRobotoFont("runtimePlot noDataMessage", fixture.runtimePlot.getNoDataMessageFont(), expectedRegularFont);
            assertBundledRobotoFont("runtimePlot range label", fixture.runtimePlot.getRangeAxis().getLabelFont(), expectedRegularFont);
            assertBundledRobotoFont("runtimePlot range tick", fixture.runtimePlot.getRangeAxis().getTickLabelFont(), expectedRegularFont);
            assertBundledRobotoFont("errorPlot noDataMessage", fixture.errorPlot.getNoDataMessageFont(), expectedRegularFont);
            assertBundledRobotoFont("histogramPlot noDataMessage", fixture.histogramPlot.getNoDataMessageFont(), expectedRegularFont);

            final DefaultCategoryDataset catDataset = new DefaultCategoryDataset();
            catDataset.addValue(120, "Mean", "Run 1");
            final NoOverlapCategoryAxis catAxis = new NoOverlapCategoryAxis("Report");
            final NumberAxis valAxis = new NumberAxis("Runtime [ms]");
            final CategoryPlot catPlot = new CategoryPlot(catDataset, catAxis, valAxis, new CategoryItemRenderer());
            final JFreeChart catChart = JFreeChartUtils.createChart("Trend Chart", catPlot);
            JFreeChartUtils.renderChart(catChart, 600, 300);

            assertBundledRobotoFont("category title", catChart.getTitle().getFont(), expectedMediumFont);
            assertBundledRobotoFont("category legend", catChart.getLegend().getItemFont(), expectedRegularFont);
            assertBundledRobotoFont("category noDataMessage", catPlot.getNoDataMessageFont(), expectedRegularFont);
            assertBundledRobotoFont("category axis label", catAxis.getLabelFont(), expectedRegularFont);
            assertBundledRobotoFont("category axis tick", catAxis.getTickLabelFont(), expectedRegularFont);
            assertBundledRobotoFont("category range label", valAxis.getLabelFont(), expectedRegularFont);
            assertBundledRobotoFont("category range tick", valAxis.getTickLabelFont(), expectedRegularFont);
        }
    }

    /**
     * Verifies that placeholder charts render with the active theme background and non-empty text pixels.
     */
    @Test
    public void testRenderPlaceholderChart()
    {
        JFreeChartUtils.setModernChartStyle(true);
        final BufferedImage modernPlaceholder = JFreeChartUtils.renderPlaceholderChart(400, 200);
        Assert.assertEquals(400, modernPlaceholder.getWidth());
        Assert.assertEquals(200, modernPlaceholder.getHeight());
        Assert.assertEquals(Color.WHITE.getRGB(), modernPlaceholder.getRGB(2, 2));

        boolean foundTextPixel = false;
        for (int y = 60; y < 140 && !foundTextPixel; y++)
        {
            for (int x = 20; x < 380; x++)
            {
                if (modernPlaceholder.getRGB(x, y) != Color.WHITE.getRGB())
                {
                    foundTextPixel = true;
                    break;
                }
            }
        }
        Assert.assertTrue("Placeholder chart should render visible placeholder message", foundTextPixel);
    }

    /**
     * Verifies that the modern runtime percentile curve defaults to P95, can be customized (e.g. P99) or hidden, and
     * never drops outlier maxima from range bounds.
     */
    @Test
    public void testModernRuntimePercentileConfigurableAndDisableable()
    {
        JFreeChartUtils.setModernChartStyle(true);

        final IntMinMaxValueSet runtimeSet = new IntMinMaxValueSet(1);
        for (int i = 0; i < 40; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int v = 120; v <= 360; v += 30)
            {
                runtimeSet.addOrUpdateValue(t, v);
            }
            if (i == 20)
            {
                runtimeSet.addOrUpdateValue(t, 6500);
            }
        }

        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(5);
        final TimeSeries runtimeSeries = JFreeChartUtils.toMinMaxTimeSeries(runtimeSet, "Runtime");
        final TimeSeries avgSeries = JFreeChartUtils.createChartMovingAverageTimeSeries(runtimeSeries, maConfig);

        // Default P95 + P99
        final XYPlot defaultPlot = JFreeChartUtils.createLinePlot(runtimeSeries, avgSeries, maConfig,
                                                                  JFreeChartUtils.createTimeAxis(100_000L, 140_000L), "Runtime [ms]", true,
                                                                  true, ChartScale.LINEAR, -1);
        Assert.assertEquals("P95 (5%)", defaultPlot.getRenderer(1).getLegendItem(1, 0).getLabel());
        Assert.assertEquals("P99 (5%)", defaultPlot.getRenderer(2).getLegendItem(2, 0).getLabel());
        Assert.assertTrue(defaultPlot.getRenderer(3) instanceof ModernDotsRenderer);
        Assert.assertEquals("Runtime", defaultPlot.getRenderer(3).getLegendItem(3, 0).getLabel());
        Assert.assertTrue("Max outlier must not be clipped from auto-range", defaultPlot.getRangeAxis().getUpperBound() >= 6500.0);
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("P95+P99", defaultPlot), 900, 300).getWidth());

        // Custom 3 curves (P90, P95, P99)
        JFreeChartUtils.setModernRuntimePercentiles(99.0, 90.0, 95.0);
        final XYPlot multiPlot = JFreeChartUtils.createLinePlot(runtimeSeries, avgSeries, maConfig,
                                                                JFreeChartUtils.createTimeAxis(100_000L, 140_000L), "Runtime [ms]", true,
                                                                true, ChartScale.LINEAR, -1);
        Assert.assertEquals("P90 (5%)", multiPlot.getRenderer(1).getLegendItem(1, 0).getLabel());
        Assert.assertEquals(JFreeChartUtils.MODERN_COLOR_PERCENTILE_LOW, multiPlot.getRenderer(1).getSeriesPaint(0));
        Assert.assertEquals("P95 (5%)", multiPlot.getRenderer(2).getLegendItem(2, 0).getLabel());
        Assert.assertEquals(JFreeChartUtils.MODERN_COLOR_PERCENTILE, multiPlot.getRenderer(2).getSeriesPaint(0));
        Assert.assertEquals("P99 (5%)", multiPlot.getRenderer(3).getLegendItem(3, 0).getLabel());
        Assert.assertEquals(JFreeChartUtils.MODERN_COLOR_PERCENTILE_HIGH, multiPlot.getRenderer(3).getSeriesPaint(0));
        Assert.assertTrue(multiPlot.getRenderer(4) instanceof ModernDotsRenderer);

        // Single custom P99
        JFreeChartUtils.setModernRuntimePercentile(99.0);
        final XYPlot p99Plot = JFreeChartUtils.createLinePlot(runtimeSeries, avgSeries, maConfig,
                                                              JFreeChartUtils.createTimeAxis(100_000L, 140_000L), "Runtime [ms]", true,
                                                              true, ChartScale.LINEAR, -1);
        Assert.assertEquals("P99 (5%)", p99Plot.getRenderer(1).getLegendItem(1, 0).getLabel());
        Assert.assertTrue(p99Plot.getRenderer(2) instanceof ModernDotsRenderer);

        // Disabled percentile line (still renders crisp scatter dots and preserves max)
        JFreeChartUtils.setModernRuntimePercentile(0.0);
        final XYPlot offPlot = JFreeChartUtils.createLinePlot(runtimeSeries, avgSeries, maConfig, JFreeChartUtils.createTimeAxis(100_000L, 140_000L),
                                                              "Runtime [ms]", true, true, ChartScale.LINEAR, -1);
        Assert.assertTrue("Dots renderer occupies slot 1 when percentile line is disabled",
                          offPlot.getRenderer(1) instanceof ModernDotsRenderer);
        Assert.assertNull("No extra slot should exist when percentile line is disabled", offPlot.getRenderer(2));
        Assert.assertEquals("Runtime", offPlot.getRenderer(1).getLegendItem(1, 0).getLabel());
        Assert.assertTrue("Max outlier must remain visible when percentile line is hidden",
                          offPlot.getRangeAxis().getUpperBound() >= 6500.0);
        JFreeChartUtils.renderChart(JFreeChartUtils.createChart("No Pct", offPlot), 900, 300);

        for (final double invalidPct : new double[]
            {
                -1.0, 100.0, 105.0, Double.NaN, Double.POSITIVE_INFINITY
            })
        {
            Assert.assertThrows(IllegalArgumentException.class, () -> JFreeChartUtils.setModernRuntimePercentile(invalidPct));
        }
    }

    /**
     * Verifies that non-runtime modern scatter charts (e.g. Concurrent Users) render centered Avg + crisp scatter dots
     * without a runtime percentile line.
     */
    @Test
    public void testModernNonRuntimePlotUsesDensityAndMinMaxWithoutPercentile()
    {
        JFreeChartUtils.setModernChartStyle(true);

        final IntMinMaxValueSet usersSet = new IntMinMaxValueSet(1);
        for (int i = 0; i < 20; i++)
        {
            final long t = 100_000L + i * 1000L;
            usersSet.addOrUpdateValue(t, 100 + i * 5);
            usersSet.addOrUpdateValue(t, 120 + i * 5);
        }

        final TimeSeries usersSeries = JFreeChartUtils.toMinMaxTimeSeries(usersSet, "Concurrent Users");
        final JFreeChart usersChart = JFreeChartUtils.createLineChart("Concurrent Users", "Users", usersSeries, 100_000L, 120_000L, true,
                                                                      MovingAverageConfiguration.createPercentageConfig(5), true);
        final BufferedImage img = JFreeChartUtils.renderChart(usersChart, 900, 300);
        Assert.assertEquals(1800, img.getWidth());

        final XYPlot plot = usersChart.getXYPlot();
        Assert.assertEquals(new Color(0x1D4ED8), plot.getRenderer(0).getSeriesPaint(0));
        Assert.assertTrue("Non-runtime plot should render crisp ModernDotsRenderer directly after average",
                          plot.getRenderer(1) instanceof ModernDotsRenderer);
        Assert.assertNull("Non-runtime plot must not attach a runtime percentile curve", plot.getRenderer(2));

        final LegendItemCollection legend = plot.getLegendItems();
        Assert.assertEquals(2, legend.getItemCount());
        Assert.assertEquals("Concurrent Users", legend.get(1).getLabel());
    }

    /**
     * Verifies that modern runtime plots render crisp {@link ModernDotsRenderer} scatter dots consistently across both
     * lower-volume and high-volume series without blurry 2D density overlays.
     */
    @Test
    public void testModernScatterDotsRenderCleanlyAcrossSampleVolumes()
    {
        JFreeChartUtils.setModernChartStyle(true);
        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(5);

        // 1) Lower-volume runtime series
        final IntMinMaxValueSet lowVolSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 80; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 10; k++)
            {
                lowVolSet.addOrUpdateValue(t, 350 + k * 10);
            }
            if (i == 40)
            {
                lowVolSet.addOrUpdateValue(t, 140);
            }
            if (i == 60)
            {
                lowVolSet.addOrUpdateValue(t, 1500);
            }
        }
        final TimeSeries lowSeries = JFreeChartUtils.toMinMaxTimeSeries(lowVolSet, "Runtime");
        final TimeSeries lowAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(lowSeries, maConfig);
        final XYPlot lowPlot = JFreeChartUtils.createLinePlot(lowSeries, lowAvg, maConfig,
                                                              JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                              true, ChartScale.LINEAR, -1);

        Assert.assertTrue(lowPlot.getRenderer(3) instanceof ModernDotsRenderer);
        Assert.assertNull(lowPlot.getRenderer(4));
        Assert.assertEquals("Runtime", lowPlot.getLegendItems().get(3).getLabel());
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Low Vol", lowPlot), 900, 300).getWidth());

        // 2) High-volume runtime series (12,000 samples across 100 buckets -> still crisp dots, no blurry density)
        final IntMinMaxValueSet highVolSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 100; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 120; k++)
            {
                highVolSet.addOrUpdateValue(t, 200 + (k % 20) * 15);
            }
        }
        final TimeSeries highSeries = JFreeChartUtils.toMinMaxTimeSeries(highVolSet, "Runtime");
        final TimeSeries highAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(highSeries, maConfig);
        final XYPlot highPlot = JFreeChartUtils.createLinePlot(highSeries, highAvg, maConfig,
                                                               JFreeChartUtils.createTimeAxis(100_000L, 200_000L), "Runtime [ms]", true,
                                                               true, ChartScale.LINEAR, -1);

        Assert.assertTrue(highPlot.getRenderer(3) instanceof ModernDotsRenderer);
        Assert.assertNull(highPlot.getRenderer(4));
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("High Vol", highPlot), 900, 300).getWidth());
    }

    /**
     * Verifies that optional {@link ChartValueDisplay#DENSITY} mode restores the adaptive 2D density heatmap / P25–P75
     * band with high ({@code > P99}) and low ({@code < P25}) outlier dots for runtime plots and Min/Max + band for
     * non-runtime plots.
     */
    @Test
    public void testModernDensityValueDisplayOption()
    {
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartValueDisplay(ChartValueDisplay.DENSITY);
        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(5);

        // 1) Lower-volume runtime series -> P25-P75 band + Outliers (>P99 and <P25)
        final IntMinMaxValueSet lowVolSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 80; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 10; k++)
            {
                lowVolSet.addOrUpdateValue(t, 350 + k * 10);
            }
            if (i == 40)
            {
                lowVolSet.addOrUpdateValue(t, 140);
            }
            if (i == 60)
            {
                lowVolSet.addOrUpdateValue(t, 1500);
            }
        }
        final TimeSeries lowSeries = JFreeChartUtils.toMinMaxTimeSeries(lowVolSet, "Runtime");
        final TimeSeries lowAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(lowSeries, maConfig);
        final XYPlot lowPlot = JFreeChartUtils.createLinePlot(lowSeries, lowAvg, maConfig,
                                                              JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                              true, ChartScale.LINEAR, -1);

        Assert.assertTrue(lowPlot.getRenderer(3) instanceof ModernOutliersRenderer);
        Assert.assertTrue(lowPlot.getRenderer(4) instanceof ModernDensityRenderer);
        final ModernOutliersRenderer outliers = (ModernOutliersRenderer) lowPlot.getRenderer(3);
        Assert.assertTrue("Lower outlier threshold should track P25 around ~370 ms", outliers.getLowerThresholds()[40] > 300.0);
        Assert.assertEquals("Outliers", lowPlot.getLegendItems().get(3).getLabel());
        Assert.assertEquals(ModernDensityRenderer.LEGEND_LABEL_IQR, lowPlot.getLegendItems().get(4).getLabel());
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Low Density", lowPlot), 900, 400).getWidth());

        // 2) High-volume runtime series -> 2D Density heatmap + Outliers
        final IntMinMaxValueSet highVolSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 100; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 120; k++)
            {
                highVolSet.addOrUpdateValue(t, 200 + (k % 20) * 15);
            }
        }
        final TimeSeries highSeries = JFreeChartUtils.toMinMaxTimeSeries(highVolSet, "Runtime");
        final TimeSeries highAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(highSeries, maConfig);
        final XYPlot highPlot = JFreeChartUtils.createLinePlot(highSeries, highAvg, maConfig,
                                                               JFreeChartUtils.createTimeAxis(100_000L, 200_000L), "Runtime [ms]", true,
                                                               true, ChartScale.LINEAR, -1);

        Assert.assertTrue(highPlot.getRenderer(3) instanceof ModernOutliersRenderer);
        Assert.assertTrue(highPlot.getRenderer(4) instanceof ModernDensityRenderer);
        Assert.assertEquals(ModernDensityRenderer.LEGEND_LABEL_DENSITY, highPlot.getLegendItems().get(4).getLabel());
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("High Density", highPlot), 900, 400).getWidth());

        // 3) Non-runtime series in density mode -> Min/Max + P25-P75 without percentile line
        final IntMinMaxValueSet usersSet = new IntMinMaxValueSet(1);
        for (int i = 0; i < 20; i++)
        {
            final long t = 100_000L + i * 1000L;
            usersSet.addOrUpdateValue(t, 100 + i * 5);
            usersSet.addOrUpdateValue(t, 120 + i * 5);
        }
        final TimeSeries usersSeries = JFreeChartUtils.toMinMaxTimeSeries(usersSet, "Concurrent Users");
        final JFreeChart usersChart = JFreeChartUtils.createLineChart("Concurrent Users", "Users", usersSeries, 100_000L, 120_000L, true,
                                                                      maConfig, true);
        final XYPlot usersPlot = usersChart.getXYPlot();
        Assert.assertNull("Non-runtime plot in density mode must not attach a runtime percentile curve", usersPlot.getRenderer(1));
        Assert.assertTrue(usersPlot.getRenderer(2) instanceof ModernOutliersRenderer);
        Assert.assertTrue(usersPlot.getRenderer(3) instanceof ModernDensityRenderer);
        Assert.assertEquals("Min/Max", usersPlot.getLegendItems().get(1).getLabel());
        Assert.assertEquals(ModernDensityRenderer.LEGEND_LABEL_IQR, usersPlot.getLegendItems().get(2).getLabel());
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(usersChart, 900, 400).getWidth());
    }

    /**
     * Verifies that {@link ModernDotsRenderer} draws all distinct recorded bucket values (including exact extremes)
     * without inventing stray dots for single-sample buckets.
     */
    @Test
    public void testModernDotsRenderer_drawsRecordedBucketValuesAccurately()
    {
        final TimeSeries series = new TimeSeries("Runtime");
        series.add(new IntMinMaxTimeSeriesDataItem(getSecond(10), new IntMinMaxValue(1500))); // single high spike
        final IntMinMaxValue bothExtremes = new IntMinMaxValue(140);
        bothExtremes.updateValue(1200);
        series.add(new IntMinMaxTimeSeriesDataItem(getSecond(40), bothExtremes));             // two distinct samples

        final MinMaxTimeSeriesCollection ds = new MinMaxTimeSeriesCollection(series);
        final ModernDotsRenderer renderer = new ModernDotsRenderer("Runtime");
        final XYPlot plot = new XYPlot(ds, JFreeChartUtils.createTimeAxis(0L, 60_000L), new NumberAxis("Runtime [ms]"), renderer);
        plot.getRangeAxis().setRange(0.0, 1600.0);

        final java.awt.geom.Rectangle2D dataArea = new java.awt.geom.Rectangle2D.Double(0.0, 0.0, 600.0, 200.0);
        for (int item = 0; item < 2; item++)
        {
            final BufferedImage single = new BufferedImage(600, 200, BufferedImage.TYPE_INT_ARGB);
            final java.awt.Graphics2D g2 = single.createGraphics();
            try
            {
                renderer.drawItem(g2, renderer.initialise(g2, dataArea, plot, ds, null), dataArea, null, plot, plot.getDomainAxis(),
                                  plot.getRangeAxis(), ds, 0, item, null, 0);
            }
            finally
            {
                g2.dispose();
            }

            boolean hasUpperDot = false;
            boolean hasLowerDot = false;
            for (int y = 0; y < 200; y++)
            {
                for (int x = 0; x < 600; x++)
                {
                    if ((single.getRGB(x, y) >>> 24) > 0)
                    {
                        if (y < 100)
                        {
                            hasUpperDot = true;
                        }
                        else if (y > 150)
                        {
                            hasLowerDot = true;
                        }
                    }
                }
            }
            if (item == 0)
            {
                Assert.assertTrue("Single high sample should draw upper dot", hasUpperDot);
                Assert.assertFalse("Single high sample must not draw lower dot", hasLowerDot);
            }
            else
            {
                Assert.assertTrue("Dual-sample bucket should draw upper dot", hasUpperDot);
                Assert.assertTrue("Dual-sample bucket should draw lower dot", hasLowerDot);
            }
        }
    }

    /**
     * Verifies that centered moving averages produce zero phase lag on linear ramps and weight buckets by sample count.
     */
    @Test
    public void testCreateCenteredMovingAverageTimeSeries_zeroRampLagAndWeighted()
    {
        final TimeSeries ramp = new TimeSeries("Ramp");
        for (int i = 0; i < 21; i++)
        {
            final IntMinMaxValue mm = new IntMinMaxValue((i + 1) * 100);
            ramp.add(new IntMinMaxTimeSeriesDataItem(getSecond(10 + i), mm));
        }

        final TimeSeries centered = JFreeChartUtils.createCenteredMovingAverageTimeSeries(ramp,
                                                                                          MovingAverageConfiguration.createTimeConfig(6));
        Assert.assertEquals(21, centered.getItemCount());
        for (int i = 3; i <= 17; i++)
        {
            Assert.assertEquals((i + 1) * 100.0, centered.getValue(i).doubleValue(), 0.01);
        }
        Assert.assertEquals(100.0, centered.getValue(0).doubleValue(), 0.01);
        Assert.assertEquals(200.0, centered.getValue(1).doubleValue(), 0.01);
        Assert.assertEquals(2100.0, centered.getValue(20).doubleValue(), 0.01);

        // Verify sample-count weighting
        final TimeSeries weightedSrc = new TimeSeries("Weighted");
        final IntMinMaxValue heavy = new IntMinMaxValue(100);
        for (int k = 1; k < 9; k++)
        {
            heavy.updateValue(100);
        }
        weightedSrc.add(new IntMinMaxTimeSeriesDataItem(getSecond(10), new IntMinMaxValue(1000)));
        weightedSrc.add(new IntMinMaxTimeSeriesDataItem(getSecond(11), heavy));
        weightedSrc.add(new IntMinMaxTimeSeriesDataItem(getSecond(12), new IntMinMaxValue(1000)));

        final TimeSeries weightedAvg = JFreeChartUtils.createCenteredMovingAverageTimeSeries(weightedSrc,
                                                                                             MovingAverageConfiguration.createTimeConfig(6));
        Assert.assertEquals(2900.0 / 11.0, weightedAvg.getValue(1).doubleValue(), 0.01);
    }

    /**
     * Verifies aligned accumulated error bars (summed per chart bucket) and the cumulative {@code Total Errors} overlay
     * with its secondary right-hand total axis.
     */
    @Test
    public void testModernAccumulatedBarTimeSeriesAndErrorRateOverlay()
    {
        final ValueSet errorVs = new ValueSet();
        final long start = 1_000_000L;
        final long end = start + 4_000_000L;
        // Three separate 1-error seconds within one 4s/8s bucket + 2 more later
        errorVs.addOrUpdateValue(start + 1_500_000L, 1);
        errorVs.addOrUpdateValue(start + 1_501_000L, 1);
        errorVs.addOrUpdateValue(start + 1_502_000L, 1);
        errorVs.addOrUpdateValue(start + 3_000_000L, 2);

        JFreeChartUtils.setModernChartStyle(false);
        final TimeSeries classicSeries = JFreeChartUtils.toAccumulatedBarTimeSeries(errorVs, 900, start, end, "Errors");
        Assert.assertEquals("Errors/s", classicSeries.getKey());
        Assert.assertEquals(2.0, classicSeries.getMaxY(), 0.01);

        JFreeChartUtils.setModernChartStyle(true);
        final TimeSeries modernSeries = JFreeChartUtils.toAccumulatedBarTimeSeries(errorVs, 900, start, end, "Errors");
        Assert.assertTrue("Modern label should include bucket scale, was " + modernSeries.getKey(),
                          modernSeries.getKey().toString().matches("Errors/\\d+s"));
        Assert.assertEquals("Modern bucket should sum errors rather than take 1s max", 3.0, modernSeries.getMaxY(), 0.01);

        final XYPlot barPlot = JFreeChartUtils.createBarPlot(new TimeSeriesCollection(modernSeries),
                                                             JFreeChartUtils.createTimeAxis(start, end),
                                                             modernSeries.getKey().toString(), JFreeChartUtils.COLOR_ERROR);
        Assert.assertTrue(barPlot.getRenderer(0) instanceof ModernThinBarRenderer);

        final long total = JFreeChartUtils.addCumulativeErrorTotalOverlay(barPlot, errorVs, 900, start, end, true);
        Assert.assertEquals(5L, total);
        Assert.assertTrue(barPlot.getRangeAxis(1) instanceof ModernErrorRateAxis);
        Assert.assertTrue(barPlot.getRenderer(1) instanceof ModernHaloLineRenderer);
        final TimeSeriesCollection cumDs = (TimeSeriesCollection) barPlot.getDataset(1);
        final TimeSeries cumSeries = cumDs.getSeries(0);
        Assert.assertEquals("Total Errors (5)", cumSeries.getKey());
        Assert.assertEquals(0.0, cumSeries.getValue(0).doubleValue(), 0.01);
        Assert.assertEquals(5.0, cumSeries.getValue(cumSeries.getItemCount() - 1).doubleValue(), 0.01);

        final BufferedImage img = JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Errors", barPlot), 900, 112);
        Assert.assertEquals(1800, img.getWidth());
        Assert.assertEquals(224, img.getHeight());

        // Companion right-hand total axis plot renders cleanly when paired in combined histogram layouts
        final XYPlot rightTotalPlot = JFreeChartUtils.createErrorTotalRightAxisPlot(5L);
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Total", rightTotalPlot), 900, 112).getWidth());
    }

    /**
     * Verifies square-root count scaling for the modern side distribution histogram while preserving full interval bars.
     */
    @Test
    public void testModernHistogramUsesSqrtScalingAndPreservesIntervalBars()
    {
        final XYIntervalSeries rawHist = new XYIntervalSeries("Distribution");
        rawHist.add(1.0, 0.0, 1.0, 50.0, 40.0, 50.0);
        rawHist.add(100.0, 0.0, 100.0, 10.0, 0.0, 10.0);

        JFreeChartUtils.setModernChartStyle(false);
        final XYPlot classicHistPlot = JFreeChartUtils.createHistogramPlot(rawHist, new Range(0.0, 100.0), ChartScale.LINEAR, -1);
        final XYIntervalSeriesCollection classicDs = (XYIntervalSeriesCollection) classicHistPlot.getDataset();
        Assert.assertEquals(1.0, classicDs.getEndXValue(0, 0), 0.001);
        Assert.assertEquals(100.0, classicDs.getEndXValue(0, 1), 0.001);
        Assert.assertEquals(1, classicHistPlot.getLegendItems().getItemCount());

        JFreeChartUtils.setModernChartStyle(true);
        final XYPlot modernHistPlot = JFreeChartUtils.createHistogramPlot(rawHist, new Range(0.0, 100.0), ChartScale.LINEAR, -1);
        final XYIntervalSeriesCollection modernDs = (XYIntervalSeriesCollection) modernHistPlot.getDataset();
        Assert.assertEquals("Dist. (\u221A)", modernDs.getSeriesKey(0));
        Assert.assertEquals(1.0, modernDs.getEndXValue(0, 0), 0.001);
        Assert.assertEquals(10.0, modernDs.getEndXValue(0, 1), 0.001);
        Assert.assertTrue(modernHistPlot.getRenderer(0) instanceof ModernHistogramBarRenderer);
        Assert.assertEquals("Modern marginal side histogram should be omitted from legend",
                            0, modernHistPlot.getLegendItems().getItemCount());

        // Request interval histogram chart via createBarPlot keeps ModernThinBarRenderer's interval delegation working
        final XYIntervalSeriesCollection reqHistDs = new XYIntervalSeriesCollection();
        reqHistDs.addSeries(rawHist);
        final XYPlot reqHistPlot = JFreeChartUtils.createBarPlot(reqHistDs, new NumberAxis("Runtime"), "Count",
                                                               JFreeChartUtils.COLOR_HISTOGRAM);
        Assert.assertTrue(reqHistPlot.getRenderer(0) instanceof ModernThinBarRenderer);
        JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Request Histogram", reqHistPlot), 900, 300);
    }

    /**
     * Verifies modern density, percentile, and outlier plots render cleanly with both logarithmic range axes and plot
     * capping.
     */
    @Test
    public void testModernLogarithmicAndCappedRuntimeChartRendersCleanly()
    {
        JFreeChartUtils.setModernChartStyle(true);

        final IntMinMaxValueSet runtimeSet = new IntMinMaxValueSet(1);
        for (int i = 0; i < 20; i++)
        {
            final long t = 100_000L + i * 1000L;
            runtimeSet.addOrUpdateValue(t, 0);
            runtimeSet.addOrUpdateValue(t, 25);
            runtimeSet.addOrUpdateValue(t, 150);
            runtimeSet.addOrUpdateValue(t, 600);
            runtimeSet.addOrUpdateValue(t, i == 10 ? 12000 : 1200);
        }

        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(5);
        final TimeSeries runtimeSeries = JFreeChartUtils.toMinMaxTimeSeries(runtimeSet, "Runtime");
        final TimeSeries avgSeries = JFreeChartUtils.createChartMovingAverageTimeSeries(runtimeSeries, maConfig);

        final XYPlot logPlot = JFreeChartUtils.createLinePlot(runtimeSeries, avgSeries, maConfig,
                                                              JFreeChartUtils.createTimeAxis(100_000L, 120_000L), "Runtime [ms]", true,
                                                              true, ChartScale.LOGARITHMIC, -1);
        final BufferedImage logImg = JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Log", logPlot), 900, 300);
        Assert.assertEquals(1800, logImg.getWidth());

        final XYPlot cappedPlot = JFreeChartUtils.createLinePlot(runtimeSeries, avgSeries, maConfig,
                                                                 JFreeChartUtils.createTimeAxis(100_000L, 120_000L), "Runtime [ms]", true,
                                                                 true, ChartScale.LINEAR, 2000);
        Assert.assertEquals(2000.0, cappedPlot.getRangeAxis().getUpperBound(), 0.01);
        final BufferedImage cappedImg = JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Capped", cappedPlot), 900, 300);
        Assert.assertEquals(1800, cappedImg.getWidth());
    }

    /**
     * Verifies that {@link JFreeChartUtils#markZeroErrorsBadge(JFreeChart)} renders a compact {@code 0 errors} badge
     * next to the XLT watermark in modern mode without altering classic charts.
     */
    @Test
    public void testModernZeroErrorsBadge()
    {
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);

        final TimeSeries empty = new TimeSeries("Users");
        final XYPlot plot = JFreeChartUtils.createLinePlot(empty, null, JFreeChartUtils.createTimeAxis(100_000L, 120_000L), "Users", false,
                                                           ChartScale.LINEAR, -1);
        final JFreeChart chart = JFreeChartUtils.createChart("All Requests", plot);
        JFreeChartUtils.markZeroErrorsBadge(chart);

        final BufferedImage img = JFreeChartUtils.renderChart(chart, 700, 300);
        boolean foundBadgePixel = false;
        for (int y = 7; y <= 21 && !foundBadgePixel; y++)
        {
            for (int x = 600; x <= 665; x++)
            {
                if (img.getRGB(x, y) != Color.WHITE.getRGB())
                {
                    foundBadgePixel = true;
                    break;
                }
            }
        }
        Assert.assertTrue("Modern chart with zero errors should render the 0-errors badge", foundBadgePixel);
    }

    private static void assertBundledRobotoFont(final String label, final Font font, final String expectedFontName)
    {
        Assert.assertNotNull(label + " font must not be null", font);
        Assert.assertEquals(label + " should use bundled " + expectedFontName + " rather than system fallback",
                            expectedFontName, font.getFontName());
    }

    private CombinedChartFixture createSampleCombinedChart()
    {
        final IntMinMaxValueSet runtimeSet = new IntMinMaxValueSet(1);
        runtimeSet.addOrUpdateValue(10_000L, 120);
        runtimeSet.addOrUpdateValue(11_000L, 240);
        runtimeSet.addOrUpdateValue(12_000L, 180);
        final TimeSeries runtimeSeries = JFreeChartUtils.toMinMaxTimeSeries(runtimeSet, "Runtime");
        final TimeSeries avgSeries = JFreeChartUtils.createMovingAverageTimeSeries(runtimeSeries,
                                                                                   MovingAverageConfiguration.createPercentageConfig(5));

        final IntMinMaxValueSet errorSet = new IntMinMaxValueSet(1);
        errorSet.addOrUpdateValue(10_000L, 0);
        errorSet.addOrUpdateValue(11_000L, 2);
        final TimeSeries errorSeries = JFreeChartUtils.toStandardTimeSeries(errorSet, "Errors/s");

        final XYIntervalSeries histogramSeries = new XYIntervalSeries("Distribution");
        histogramSeries.add(5.0, 0.0, 10.0, 150.0, 100.0, 200.0);

        final CombinedRangeXYPlot outerPlot = new CombinedRangeXYPlot();
        outerPlot.getRangeAxis().setVisible(false);

        final CombinedDomainXYPlot leftPlot = JFreeChartUtils.createCombinedPlot(10_000L, 12_000L);
        final XYPlot runtimePlot = JFreeChartUtils.createLinePlot(runtimeSeries, avgSeries, null, "Runtime [ms]", true, ChartScale.LINEAR,
                                                                  -1);
        final XYPlot errorPlot = JFreeChartUtils.createBarPlot(new TimeSeriesCollection(errorSeries), null, "Errors",
                                                               JFreeChartUtils.COLOR_ERROR);
        leftPlot.add(runtimePlot, 3);
        leftPlot.add(errorPlot, 1);
        outerPlot.add(leftPlot, 15);

        final CombinedDomainXYPlot rightPlot = new CombinedDomainXYPlot();
        rightPlot.getDomainAxis().setVisible(false);
        final XYPlot histogramPlot = JFreeChartUtils.createHistogramPlot(histogramSeries, new Range(0.0, 300.0), ChartScale.LINEAR, -1);
        rightPlot.add(histogramPlot, 3);
        rightPlot.add(JFreeChartUtils.createSpacerPlot(), 1);
        outerPlot.add(rightPlot, 1);

        final JFreeChart chart = JFreeChartUtils.createChart("All Transactions", outerPlot);
        return new CombinedChartFixture(chart, runtimePlot, errorPlot, histogramPlot);
    }

    private static final class CombinedChartFixture
    {
        private final JFreeChart chart;
        private final XYPlot runtimePlot;
        private final XYPlot errorPlot;
        private final XYPlot histogramPlot;

        private CombinedChartFixture(final JFreeChart chart, final XYPlot runtimePlot, final XYPlot errorPlot,
                                     final XYPlot histogramPlot)
        {
            this.chart = chart;
            this.runtimePlot = runtimePlot;
            this.errorPlot = errorPlot;
            this.histogramPlot = histogramPlot;
        }
    }

    /**
     * Helper method to get a "Second" object for the given second number.
     */
    private Second getSecond(final int second)
    {
        return new Second(new Date(second * 1000L));
    }

    /**
     * Helper method to get a "Minute" object for the given minute number.
     */
    private Minute getMinute(final int minute)
    {
        return new Minute(new Date(minute * 60L * 1000L));
    }

    /**
     * Provides simple moving average configurations.
     */
    @SuppressWarnings("unused")
    private Object[] provideMovingAverageConfigs()
    {
        return new Object[]
            {
                MovingAverageConfiguration.createPercentageConfig(25), MovingAverageConfiguration.createTimeConfig(3)
            };
    }

    /**
     * Provides moving average configurations that reach or exceed the max possible values (i.e. percentages of "100%"
     * or higher, or times that match or exceed the total time range of the source series). This method assumes a total
     * source series time range of 3600s and should be used in tests accordingly.
     */
    @SuppressWarnings("unused")
    private Object[] provideMovingAverageConfigsWithMaxOrHigherValues()
    {
        return new Object[]
            {
                // percentage averages set to 100% or more
                MovingAverageConfiguration.createPercentageConfig(100),                 // at the limit
                MovingAverageConfiguration.createPercentageConfig(101),                 // above the limit
                MovingAverageConfiguration.createPercentageConfig(Integer.MAX_VALUE),   // max value
                // time averages set to 3600s or more
                MovingAverageConfiguration.createTimeConfig(3600),              // at the limit
                MovingAverageConfiguration.createTimeConfig(3601),              // above the limit
                MovingAverageConfiguration.createTimeConfig(Integer.MAX_VALUE)          // max value
            };
    }
}
