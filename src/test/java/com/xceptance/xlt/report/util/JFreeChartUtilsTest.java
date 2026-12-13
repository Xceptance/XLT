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
import java.awt.Graphics2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.Date;
import java.util.List;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.LegendItem;
import org.jfree.chart.LegendItemCollection;
import org.jfree.chart.axis.DateAxis;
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
import org.jfree.data.xy.XYIntervalDataItem;
import org.jfree.data.xy.XYIntervalSeries;
import org.jfree.data.xy.XYIntervalSeriesCollection;
import org.junit.After;
import org.junit.Assert;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.xceptance.xlt.api.engine.RequestData;
import com.xceptance.xlt.api.report.MovingAverageConfiguration;
import com.xceptance.xlt.api.report.PostProcessedDataContainer;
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
        JFreeChartUtils.resetModernDefaults();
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

    /**
     * Verifies that negative-valued CustomValue and External charts preserve their negative Y-axis range instead of
     * being wiped out to [0.0, 1.0], that CustomValue side histograms directly inside CombinedRangeXYPlot suppress
     * gridlines and show a left spine, and that genuinely all-zero series still anchor cleanly to [0.0, 1.0].
     */
    @Test
    public void testNegativeCustomValueAndExternalChartsPreserveNegativeRangeAndSideHistogramStyling()
    {
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);

        final DoubleMinMaxValueSet negSet = new DoubleMinMaxValueSet(64);
        final FixedSizeHistogramDoubleValueSet negHist = new FixedSizeHistogramDoubleValueSet(64);
        for (int i = 0; i < 10; i++)
        {
            final double v = -85.0 + i * 8.0;
            negSet.addOrUpdateValue(100_000L + i * 1000L, v);
            negHist.addValue(v);
        }
        final TimeSeries negSeries = JFreeChartUtils.toMinMaxTimeSeries(negSet, "Delta");
        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(20);
        final TimeSeries negAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(negSeries, maConfig);

        final XYPlot linePlot = JFreeChartUtils.createLinePlot(negSeries, negAvg, JFreeChartUtils.createTimeAxis(100_000L, 110_000L),
                                                               "Delta [ms]", true, ChartScale.LINEAR, -1);
        final XYPlot sideHistPlot = JFreeChartUtils.createHistogramPlot(negHist.toSeries("Distribution"),
                                                                        linePlot.getRangeAxis().getRange(), ChartScale.LINEAR, -1);

        final CombinedRangeXYPlot combined = new CombinedRangeXYPlot(linePlot.getRangeAxis());
        combined.add(linePlot, 15);
        combined.add(sideHistPlot, 1);

        final JFreeChart customValueChart = JFreeChartUtils.createChart("Negative Custom Value", combined);
        JFreeChartUtils.renderChart(customValueChart, 700, 300);

        Assert.assertTrue("Negative CustomValue lower bound must encompass -85.0, was " + combined.getRangeAxis().getLowerBound(),
                          combined.getRangeAxis().getLowerBound() <= -85.0);
        Assert.assertTrue("Negative CustomValue upper bound must not be forced to 1.0, was " + combined.getRangeAxis().getUpperBound(),
                          combined.getRangeAxis().getUpperBound() <= 0.01);
        Assert.assertFalse("CustomValue side histogram must hide domain gridlines", sideHistPlot.isDomainGridlinesVisible());
        Assert.assertFalse("CustomValue side histogram must hide range gridlines", sideHistPlot.isRangeGridlinesVisible());
        Assert.assertTrue("CustomValue side histogram must draw vertical zero-baseline spine", sideHistPlot.isDomainZeroBaselineVisible());

        // Small negative External metric [-1e-4, -1e-5] via createBasicLineChart + setAxisTimeSeriesCollection
        final JFreeChart extChart = JFreeChartUtils.createBasicLineChart("External Metric", "Time", 100_000L, 105_000L);
        final TimeSeries smallNeg = new TimeSeries("Offset");
        smallNeg.add(getSecond(100), -1.0e-4);
        smallNeg.add(getSecond(105), -1.0e-5);
        final TimeSeriesConfiguration cfg = new TimeSeriesConfiguration(smallNeg);
        JFreeChartUtils.setAxisTimeSeriesCollection(extChart, 0, "Clock Offset [s]", List.of(cfg));
        JFreeChartUtils.renderChart(extChart, 700, 300);
        final Range extRange = extChart.getXYPlot().getRangeAxis().getRange();
        Assert.assertTrue("Small negative External series must not be wiped to [0, 1], was " + extRange,
                          extRange.getLowerBound() < 0.0 && extRange.getUpperBound() <= 0.01);

        // Truly all-zero series still anchors cleanly to [0.0, 1.0]
        final TimeSeries allZero = new TimeSeries("Zero");
        allZero.add(getSecond(100), 0.0);
        allZero.add(getSecond(105), 0.0);
        final JFreeChart zeroChart = JFreeChartUtils.createLineChart("Zero", "Count", allZero, 100_000L, 105_000L, false, maConfig, false);
        JFreeChartUtils.renderChart(zeroChart, 700, 300);
        Assert.assertEquals(0.0, zeroChart.getXYPlot().getRangeAxis().getLowerBound(), 1.0e-6);
        Assert.assertEquals(1.0, zeroChart.getXYPlot().getRangeAxis().getUpperBound(), 1.0e-6);
    }

    /**
     * Verifies that logarithmic charts render cleanly without throwing RuntimeException on 0 or negative samples,
     * moving averages, percentiles, and duplicate-count histogram bins across classic, modern DOTS, and modern DENSITY
     * modes without mutating shared input TimeSeries.
     */
    @Test
    public void testLogarithmicScaleHandlesZeroAndNegativeSeriesAcrossAllModesWithoutMutatingInputs()
    {
        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createTimeConfig(2);
        final IntMinMaxValueSet zeroStartSet = new IntMinMaxValueSet(32);
        zeroStartSet.addOrUpdateValue(100_000L, 0);
        zeroStartSet.addOrUpdateValue(101_000L, 0);
        zeroStartSet.addOrUpdateValue(102_000L, 0);
        zeroStartSet.addOrUpdateValue(103_000L, 120);
        zeroStartSet.addOrUpdateValue(104_000L, 250);

        final TimeSeries sharedSeries = JFreeChartUtils.toMinMaxTimeSeries(zeroStartSet, "Runtime");
        final TimeSeries sharedMa = JFreeChartUtils.createMovingAverageTimeSeries(sharedSeries, maConfig);
        Assert.assertEquals(0.0, sharedSeries.getValue(0).doubleValue(), 0.0);
        Assert.assertEquals(0.0, sharedMa.getValue(0).doubleValue(), 0.0);

        // 1) Classic mode
        JFreeChartUtils.setModernChartStyle(false);
        final XYPlot classicLog = JFreeChartUtils.createLinePlot(sharedSeries, sharedMa, maConfig,
                                                                 JFreeChartUtils.createTimeAxis(100_000L, 105_000L), "Runtime [ms]", true,
                                                                 true, ChartScale.LOGARITHMIC, -1);
        Assert.assertEquals(600, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Classic Log", classicLog), 600, 250).getWidth());

        // 2) Modern DOTS mode
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);
        JFreeChartUtils.setModernChartValueDisplay(ChartValueDisplay.DOTS);
        final XYPlot dotsLog = JFreeChartUtils.createLinePlot(sharedSeries, sharedMa, maConfig,
                                                              JFreeChartUtils.createTimeAxis(100_000L, 105_000L), "Runtime [ms]", true,
                                                              true, ChartScale.LOGARITHMIC, -1);
        Assert.assertEquals(600, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Modern Dots Log", dotsLog), 600, 250).getWidth());

        // 3) Modern DENSITY mode
        JFreeChartUtils.setModernChartValueDisplay(ChartValueDisplay.DENSITY);
        final XYPlot densityLog = JFreeChartUtils.createLinePlot(sharedSeries, sharedMa, maConfig,
                                                                 JFreeChartUtils.createTimeAxis(100_000L, 105_000L), "Runtime [ms]", true,
                                                                 true, ChartScale.LOGARITHMIC, -1);
        Assert.assertEquals(600,
                            JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Modern Density Log", densityLog), 600, 250)
                                           .getWidth());

        // Shared TimeSeries must remain completely unmutated for concurrent linear / JSON tasks
        Assert.assertEquals(0.0, sharedSeries.getValue(0).doubleValue(), 0.0);
        Assert.assertEquals(0.0, sharedMa.getValue(0).doubleValue(), 0.0);

        // 4) Negative custom value series on LogarithmicAxis must not crash
        JFreeChartUtils.setModernChartValueDisplay(ChartValueDisplay.DOTS);
        final DoubleMinMaxValueSet negSet = new DoubleMinMaxValueSet(16);
        negSet.addOrUpdateValue(100_000L, -50.0);
        negSet.addOrUpdateValue(101_000L, 0.0);
        final TimeSeries negTs = JFreeChartUtils.toMinMaxTimeSeries(negSet, "Neg");
        final TimeSeries negMa = JFreeChartUtils.createChartMovingAverageTimeSeries(negTs, maConfig);
        final XYPlot negLogPlot = JFreeChartUtils.createLinePlot(negTs, negMa, maConfig,
                                                                 JFreeChartUtils.createTimeAxis(100_000L, 102_000L), "Custom", true, false,
                                                                 ChartScale.LOGARITHMIC, -1);
        Assert.assertEquals(600, JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Neg Log", negLogPlot), 600, 250).getWidth());

        // 5) XYIntervalSeries with duplicate X counts and <= 0 Y bounds preserves all bins and true yHigh
        final XYIntervalSeries hist = new XYIntervalSeries("Distribution");
        hist.add(2.0, 0.0, 2.0, -5.0, -10.0, -5.0);
        hist.add(2.0, 0.0, 2.0, 25.0, 0.0, 25.0);
        hist.add(5.0, 0.0, 5.0, 50.0, 25.0, 50.0);
        JFreeChartUtils.adjustSeriesForLogarithmicAxes(hist);
        Assert.assertEquals("Duplicate-count histogram bins must not be lost", 3, hist.getItemCount());

        boolean sawZeroToTwentyFiveBin = false;
        for (int i = 0; i < hist.getItemCount(); i++)
        {
            final XYIntervalDataItem item = (XYIntervalDataItem) hist.getDataItem(i);
            Assert.assertTrue(item.getYLowValue() > 0.0);
            Assert.assertTrue(item.getYValue() > 0.0);
            Assert.assertTrue(item.getYHighValue() > 0.0);
            if (Math.abs(item.getYHighValue() - 25.0) < 1.0e-6)
            {
                sawZeroToTwentyFiveBin = true;
                Assert.assertEquals(25.0, item.getYValue(), 1.0e-6);
                Assert.assertEquals(JFreeChartUtils.MIN_VALUE_FOR_LOGARITHMIC_AXES, item.getYLowValue(), 1.0e-12);
            }
        }
        Assert.assertTrue("The [0, 25] bin must preserve yHigh=25.0 instead of collapsing to yLow", sawZeroToTwentyFiveBin);
    }

    /**
     * Verifies that ModernDotsRenderer emits a single uncrowded dot for a 1-sample quantized bucket (515 ms, which
     * IntLowPrecisionValueSet quantizes to 512 ms) and never leaks quantized dots below exactMin across a split-axis tear.
     */
    @Test
    public void testModernDotsRendererSingleQuantizedSampleHasNoTwinDotAndNoCrossTearBleed()
    {
        // 1) 1-sample 515 ms bucket (IntLowPrecisionValueSet quantizes 515 -> 512)
        final TimeSeries singleTs = new TimeSeries("Runtime");
        singleTs.add(new IntMinMaxTimeSeriesDataItem(getSecond(10), new IntMinMaxValue(515)));
        final MinMaxTimeSeriesCollection singleDs = new MinMaxTimeSeriesCollection(singleTs);
        final ModernDotsRenderer renderer = new ModernDotsRenderer("Runtime");
        final NumberAxis linearAxis = new NumberAxis("Runtime [ms]");
        linearAxis.setRange(500.0, 530.0); // 30 ms over 300 px = 10 px/ms -> 512 vs 515 would be 30 px apart!
        final XYPlot linearPlot = new XYPlot(singleDs, JFreeChartUtils.createTimeAxis(0L, 20_000L), linearAxis, renderer);

        final Rectangle2D area = new Rectangle2D.Double(0.0, 0.0, 400.0, 300.0);
        final BufferedImage singleImg = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = singleImg.createGraphics();
        try
        {
            g2.scale(2.0, 2.0);
            renderer.drawItem(g2, renderer.initialise(g2, area, linearPlot, singleDs, null), area, null, linearPlot,
                              linearPlot.getDomainAxis(), linearAxis, singleDs, 0, 0, null, 0);
        }
        finally
        {
            g2.dispose();
        }

        int minDrawnY = Integer.MAX_VALUE;
        int maxDrawnY = Integer.MIN_VALUE;
        int peakAlpha = 0;
        int peakRed = 255;
        for (int y = 0; y < 600; y++)
        {
            for (int x = 0; x < 800; x++)
            {
                final int argb = singleImg.getRGB(x, y);
                final int a = (argb >>> 24) & 0xFF;
                if (a > 0)
                {
                    minDrawnY = Math.min(minDrawnY, y);
                    maxDrawnY = Math.max(maxDrawnY, y);
                    if (a > peakAlpha)
                    {
                        peakAlpha = a;
                        peakRed = (argb >>> 16) & 0xFF;
                    }
                }
            }
        }
        Assert.assertTrue("Single 515 ms dot must be drawn", peakAlpha > 0);
        Assert.assertTrue("Single 515 ms dot must not emit a quantized 512 ms twin 60 px away (span was " + (maxDrawnY - minDrawnY) + ")",
                          (maxDrawnY - minDrawnY) <= 6);
        Assert.assertTrue("Lone 515 ms dot must use isolated slate-600 alpha/color rather than self-crowded faint slate-400, peak=" + peakAlpha + ", r=" + peakRed,
                          peakAlpha >= 200 && peakRed < 90);

        // 2) >8 distinct values all >= 310 ms (with 14,500 ms forcing scale=64 so 310 quantizes to 256 < splitValue=300)
        final IntMinMaxValue highBucket = new IntMinMaxValue(310);
        for (int k = 1; k <= 8; k++)
        {
            highBucket.updateValue(310 + k * 5);
        }
        highBucket.updateValue(14_500);
        final TimeSeries splitTs = new TimeSeries("Runtime");
        splitTs.add(new IntMinMaxTimeSeriesDataItem(getSecond(10), highBucket));
        final MinMaxTimeSeriesCollection splitDs = new MinMaxTimeSeriesCollection(splitTs);
        final ModernSplitRangeAxis splitAxis = new ModernSplitRangeAxis("Runtime [ms]", 300.0, 16_000.0);
        final ModernSplitRangeAxis.SplitLayout layout = splitAxis.computeLayout(area);
        final XYPlot splitPlot = new XYPlot(splitDs, JFreeChartUtils.createTimeAxis(0L, 20_000L), splitAxis, renderer);

        final BufferedImage splitImg = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D sg2 = splitImg.createGraphics();
        try
        {
            renderer.drawItem(sg2, renderer.initialise(sg2, area, splitPlot, splitDs, null), area, null, splitPlot,
                              splitPlot.getDomainAxis(), splitAxis, splitDs, 0, 0, null, 0);
        }
        finally
        {
            sg2.dispose();
        }

        int drawnAboveTear = 0;
        final int upperCeilingY = (int) Math.floor(layout.upperUsableBottom);
        for (int y = 0; y < upperCeilingY; y++)
        {
            for (int x = 0; x < 400; x++)
            {
                if ((splitImg.getRGB(x, y) >>> 24) > 0)
                {
                    drawnAboveTear++;
                }
            }
        }
        Assert.assertTrue("Bucket with exactMin=310..14500 must actually draw dots above tear", drawnAboveTear > 0);

        final int forbiddenBelowTearY = (int) Math.ceil(layout.yTearBottom);
        for (int y = forbiddenBelowTearY; y < 300; y++)
        {
            for (int x = 0; x < 400; x++)
            {
                Assert.assertEquals("Bucket with exactMin=310 > splitValue=300 must never bleed quantized 256 dot below tear at y=" + y,
                                    0, (splitImg.getRGB(x, y) >>> 24));
            }
        }

        // 3) refineQuantizedExtremes must strictly anchor/clamp even when FP drift pushes approx[last] > exactMax
        final double[] drifted = IntMinMaxValue.refineQuantizedExtremes(new double[]
            {
                9.5, 10.5, 12.25
            }, 10.0, 12.0);
        Assert.assertEquals(10.0, drifted[0], 0.0);
        Assert.assertEquals(10.5, drifted[1], 0.0);
        Assert.assertEquals(12.0, drifted[2], 0.0);
    }

    /**
     * Verifies that constant flat runtime series (10 ms, 496 ms, 511 ms, 4095 ms) clamp pooled sub-octave histogram
     * interpolation to exact window bounds, producing exact quantiles and zero false outliers.
     */
    @Test
    public void testConstantFlatSeriesQuantilesClampedWithoutFalseOutliers()
    {
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartValueDisplay(ChartValueDisplay.DENSITY);
        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(10);

        for (final int constantMs : new int[]
            {
                10, 496, 511, 4095
            })
        {
            final IntMinMaxValueSet flatSet = new IntMinMaxValueSet(64);
            for (int i = 0; i < 30; i++)
            {
                final long t = 100_000L + i * 1000L;
                for (int k = 0; k < 12; k++)
                {
                    flatSet.addOrUpdateValue(t, constantMs);
                }
            }
            final TimeSeries series = JFreeChartUtils.toMinMaxTimeSeries(flatSet, "Runtime");
            final TimeSeries ma = JFreeChartUtils.createChartMovingAverageTimeSeries(series, maConfig);
            final XYPlot plot = JFreeChartUtils.createLinePlot(series, ma, maConfig,
                                                               JFreeChartUtils.createTimeAxis(100_000L, 130_000L), "Runtime [ms]", true,
                                                               true, ChartScale.LINEAR, -1);

            final TimeSeries p95 = ((TimeSeriesCollection) plot.getDataset(1)).getSeries(0);
            final TimeSeries p99 = ((TimeSeriesCollection) plot.getDataset(2)).getSeries(0);
            final ModernOutliersRenderer outliers = (ModernOutliersRenderer) plot.getRenderer(3);

            for (int i = 0; i < series.getItemCount(); i++)
            {
                Assert.assertEquals("P95 on constant " + constantMs + " ms series must equal exact value",
                                    constantMs, p95.getValue(i).doubleValue(), 1.0e-6);
                Assert.assertEquals("P99 on constant " + constantMs + " ms series must equal exact value",
                                    constantMs, p99.getValue(i).doubleValue(), 1.0e-6);
                Assert.assertFalse("Constant " + constantMs + " ms series must never trigger false low outlier at bucket " + i,
                                   constantMs < outliers.getLowerThresholds()[i]);
                Assert.assertFalse("Constant " + constantMs + " ms series must never trigger false high outlier at bucket " + i,
                                   constantMs > outliers.getUpperThresholds()[i]);
            }
        }

        // Narrow non-constant distribution inside a single coarse bin ([496, 512)): {496, 497, 498, 499}
        // Pre-interpolation bin clamping must keep P25 < P75 (no 0-height collapse to 499) and avoid false low outliers.
        final IntMinMaxValueSet narrowLowSet = new IntMinMaxValueSet(64);
        for (int i = 0; i < 30; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 3; k++)
            {
                narrowLowSet.addOrUpdateValue(t, 496);
                narrowLowSet.addOrUpdateValue(t, 497);
                narrowLowSet.addOrUpdateValue(t, 498);
                narrowLowSet.addOrUpdateValue(t, 499);
            }
        }
        final TimeSeries narrowSeries = JFreeChartUtils.toMinMaxTimeSeries(narrowLowSet, "Runtime");
        final TimeSeries narrowMa = JFreeChartUtils.createChartMovingAverageTimeSeries(narrowSeries, maConfig);
        final XYPlot narrowPlot = JFreeChartUtils.createLinePlot(narrowSeries, narrowMa, maConfig,
                                                                 JFreeChartUtils.createTimeAxis(100_000L, 130_000L), "Runtime [ms]", true,
                                                                 true, ChartScale.LINEAR, -1);
        final ModernOutliersRenderer narrowOutliers = (ModernOutliersRenderer) narrowPlot.getRenderer(3);
        final TimeSeries narrowP95 = ((TimeSeriesCollection) narrowPlot.getDataset(1)).getSeries(0);
        for (int i = 0; i < narrowSeries.getItemCount(); i++)
        {
            Assert.assertTrue("P25 for {496..499} must lie strictly below 498, was " + narrowOutliers.getLowerThresholds()[i],
                              narrowOutliers.getLowerThresholds()[i] >= 496.0 && narrowOutliers.getLowerThresholds()[i] <= 497.5);
            Assert.assertTrue("P95 for {496..499} must stay inside [498, 499], was " + narrowP95.getValue(i).doubleValue(),
                              narrowP95.getValue(i).doubleValue() >= 498.0 && narrowP95.getValue(i).doubleValue() <= 499.0);
        }
    }

    /**
     * Verifies X-axis multi-second bucket timestamp alignment (getFirstSecond() when scale >= 2), TimerData.getEndTime()
     * tracking in PostProcessedDataContainer, sub-second (< 100 ms) DateAxis span and Bucket 0 preservation, 0-count
     * histogram bar outline suppression, ModernErrorRateAxis "Total" label, and WebP 16,383 px hard dimension cap.
     */
    @Test
    public void testBucketTimestampAlignmentEndTimeSubSecondRunAndVisualPolish()
    {
        // 1) Multi-second bucket alignment (scale >= 2): odd start second ...003 + 500 ms aligns firstSecond to ...002s
        final IntMinMaxValueSet intSet = new IntMinMaxValueSet(4);
        intSet.addOrUpdateValue(1_700_000_003_500L, 100);
        intSet.addOrUpdateValue(1_700_000_015_500L, 200);
        Assert.assertEquals(2, intSet.getScale());
        Assert.assertEquals(1_700_000_002_000L, intSet.getFirstSecond());
        Assert.assertEquals(1_700_000_003_500L, intSet.getMinimumTime());

        final TimeSeries intMinMaxTs = JFreeChartUtils.toMinMaxTimeSeries(intSet, "Runtime");
        final TimeSeries intStdTs = JFreeChartUtils.toStandardTimeSeries(intSet, "Count");
        Assert.assertEquals(1_700_000_002_000L, intMinMaxTs.getTimePeriod(0).getFirstMillisecond());
        Assert.assertEquals(1_700_000_014_000L, intMinMaxTs.getTimePeriod(1).getFirstMillisecond());
        Assert.assertEquals(1_700_000_002_000L, intStdTs.getTimePeriod(0).getFirstMillisecond());
        Assert.assertEquals(1_700_000_014_000L, intStdTs.getTimePeriod(1).getFirstMillisecond());

        final DoubleMinMaxValueSet dblSet = new DoubleMinMaxValueSet(4);
        dblSet.addOrUpdateValue(1_700_000_003_500L, 1.5);
        dblSet.addOrUpdateValue(1_700_000_015_500L, 2.5);
        Assert.assertEquals(2, dblSet.getScale());
        final TimeSeries dblTs = JFreeChartUtils.toMinMaxTimeSeries(dblSet, "Custom");
        Assert.assertEquals(1_700_000_002_000L, dblTs.getTimePeriod(0).getFirstMillisecond());
        Assert.assertEquals(1_700_000_014_000L, dblTs.getTimePeriod(1).getFirstMillisecond());

        // 2) PostProcessedDataContainer tracks TimerData.getEndTime() for trailing slow requests
        final PostProcessedDataContainer container = new PostProcessedDataContainer(4, 1);
        final RequestData slowReq = new RequestData("SlowReq");
        slowReq.setTime(10_000L);
        slowReq.setRunTime(5_500);
        container.add(slowReq);
        Assert.assertEquals(10_000L, container.getMinimumTime());
        Assert.assertEquals(15_500L, container.getMaximumTime());

        // 3) Sub-second (30 ms) run floors DateAxis minimumDate to second boundary and guarantees >= 1s visible margin
        final DateAxis shortAxis = JFreeChartUtils.createTimeAxis(1_700_000_000_450L, 1_700_000_000_480L);
        Assert.assertEquals(1_700_000_000_000L, shortAxis.getMinimumDate().getTime());
        Assert.assertTrue("Sub-second DateAxis must provide >= 1s span",
                          shortAxis.getMaximumDate().getTime() >= 1_700_000_001_480L);

        // 4) Zero-count bins in HistogramValueSet must not paint blue outlines on empty bins (while non-empty bins DO paint)
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);
        final XYIntervalSeries mixedBins = new XYIntervalSeries("Histogram");
        mixedBins.add(0.0, 0.0, 50.0, 0.0, 0.0, 0.0);
        mixedBins.add(50.0, 50.0, 100.0, 5.0, 0.0, 5.0);
        final XYIntervalSeriesCollection mixedHistDs = new XYIntervalSeriesCollection();
        mixedHistDs.addSeries(mixedBins);
        final XYPlot mixedHistPlot = JFreeChartUtils.createBarPlot(mixedHistDs, new NumberAxis("Runtime"), "Count",
                                                                   JFreeChartUtils.COLOR_HISTOGRAM);
        new XltChartTheme(true).apply(JFreeChartUtils.createChart("Hist", mixedHistPlot));
        final ModernThinBarRenderer thinBar = (ModernThinBarRenderer) mixedHistPlot.getRenderer(0);
        Assert.assertTrue(thinBar.isDrawBarOutline());

        final Rectangle2D barArea = new Rectangle2D.Double(10.0, 10.0, 200.0, 100.0);
        mixedHistPlot.getDomainAxis().setRange(0.0, 100.0);
        mixedHistPlot.getRangeAxis().setRange(0.0, 10.0);
        final BufferedImage barCanvas = new BufferedImage(220, 120, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D bg2 = barCanvas.createGraphics();
        try
        {
            final var bState = thinBar.initialise(bg2, barArea, mixedHistPlot, mixedHistDs, null);
            thinBar.drawItem(bg2, bState, barArea, null, mixedHistPlot, mixedHistPlot.getDomainAxis(), mixedHistPlot.getRangeAxis(),
                             mixedHistDs, 0, 0, null, 0);
            thinBar.drawItem(bg2, bState, barArea, null, mixedHistPlot, mixedHistPlot.getDomainAxis(), mixedHistPlot.getRangeAxis(),
                             mixedHistDs, 0, 1, null, 0);
        }
        finally
        {
            bg2.dispose();
        }
        // Left half [10..105] corresponds to empty bin [0, 50): must have zero painted pixels
        for (int y = 0; y < 120; y++)
        {
            for (int x = 10; x < 105; x++)
            {
                Assert.assertEquals("Empty (count == 0) histogram bin must not draw outline over baseline at x=" + x + ",y=" + y,
                                    0, (barCanvas.getRGB(x, y) >>> 24));
            }
        }
        // Right half [115..205] corresponds to non-empty bin [50, 100) with count=5: must actually draw pixels
        int filledBarPixels = 0;
        for (int y = 0; y < 120; y++)
        {
            for (int x = 115; x < 205; x++)
            {
                if ((barCanvas.getRGB(x, y) >>> 24) > 0)
                {
                    filledBarPixels++;
                }
            }
        }
        Assert.assertTrue("Non-empty histogram bin must draw bar pixels in the same harness", filledBarPixels > 100);

        // 4b) adjustSeriesForLogarithmicAxes(XYIntervalSeries) safely clamps synthetic NaN values without throwing
        final XYIntervalSeries nanSeries = new XYIntervalSeries("NaNTest");
        nanSeries.add(1.0, 0.0, 2.0, Double.NaN, Double.NaN, 10.0);
        JFreeChartUtils.adjustSeriesForLogarithmicAxes(nanSeries);
        Assert.assertEquals(1, nanSeries.getItemCount());
        Assert.assertTrue(nanSeries.getYLowValue(0) > 0.0 && nanSeries.getYHighValue(0) >= nanSeries.getYLowValue(0));

        // 5) Error overview strip cumulative right-hand axis displays "Total" label
        final ValueSet errVs = new ValueSet();
        errVs.addOrUpdateValue(101_000L, 3);
        final TimeSeries errTs = JFreeChartUtils.toAccumulatedBarTimeSeries(errVs, 600, 100_000L, 110_000L, "Errors");
        final XYPlot errPlot = JFreeChartUtils.createBarPlot(new TimeSeriesCollection(errTs),
                                                             JFreeChartUtils.createTimeAxis(100_000L, 110_000L), "Errors/s",
                                                             JFreeChartUtils.COLOR_ERROR);
        JFreeChartUtils.addCumulativeErrorTotalOverlay(errPlot, errVs, 600, 100_000L, 110_000L, true);
        Assert.assertEquals("Total", errPlot.getRangeAxis(1).getLabel());

        // 6) Oversized chart dimensions exceeding WebP's 16,383 px hard limit scale down proportionally
        JFreeChartUtils.setModernChartScaleFactor(2.0);
        final BufferedImage cappedWebp = JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Tall", errPlot), 500, 9_000);
        Assert.assertEquals(JFreeChartUtils.MAX_WEBP_DIMENSION, cappedWebp.getHeight());
        Assert.assertTrue(cappedWebp.getWidth() <= JFreeChartUtils.MAX_WEBP_DIMENSION && cappedWebp.getWidth() > 500);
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

    @Test
    public void testModernChartEdgeCases_PlainAutoSplitNullRendererZeroNegZeroAndNaNMovingAvg()
    {
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);
        JFreeChartUtils.setModernChartValueDisplay(ChartValueDisplay.DOTS);
        JFreeChartUtils.setModernOutlierSplitRatio(4.0);

        // 1. Plain TimeSeries auto-split must populate pooledBins and respect bimodal 15% tail guard
        final TimeSeries plainBimodal = new TimeSeries("PlainBimodal");
        final long baseMs = 1_700_000_000_000L;
        for (int i = 0; i < 60; i++)
        {
            // 20% extreme values (bimodal): must NOT activate split axis once pooledBins is populated
            final double val = (i % 5 == 0) ? 10_000.0 : 50.0;
            plainBimodal.add(new Second(new Date(baseMs + i * 1000L)), val);
        }
        final TimeSeries plainMa = JFreeChartUtils.createMovingAverageTimeSeries(plainBimodal,
                                                                                 MovingAverageConfiguration.createPercentageConfig(5));
        final XYPlot bimodalPlot = JFreeChartUtils.createLinePlot(plainBimodal, plainMa,
                                                                  MovingAverageConfiguration.createPercentageConfig(5),
                                                                  JFreeChartUtils.createTimeAxis(baseMs, baseMs + 60_000L),
                                                                  "Runtime [ms]", true, true, ChartScale.LINEAR, -1);
        Assert.assertFalse("Plain TimeSeries with 20% tail must NOT activate split axis",
                           bimodalPlot.getRangeAxis() instanceof ModernSplitRangeAxis);

        // 2. XltChartTheme(true) on XYPlot with null renderer(0) must not throw NPE when drawing
        final XYPlot nullRenderer0Plot = new XYPlot(null, new org.jfree.chart.axis.DateAxis(), new NumberAxis("Y"), null);
        nullRenderer0Plot.setDataset(1, new TimeSeriesCollection(plainBimodal));
        nullRenderer0Plot.setRenderer(1, new ModernDotsRenderer("Dots"));
        final JFreeChart nullR0Chart = JFreeChartUtils.createChart("Null Renderer 0", nullRenderer0Plot);
        Assert.assertNotNull(JFreeChartUtils.renderChart(nullR0Chart, 400, 200));

        // 3. DoubleMinMaxValue exact ordering with 0.0 followed by -0.0 must not overflow exactSize
        final DoubleMinMaxValue dmm = new DoubleMinMaxValue(0.0);
        dmm.updateValue(-0.0);
        dmm.updateValue(-0.0);
        dmm.updateValue(1.5);
        Assert.assertTrue("0.0 / -0.0 must stay in exact mode without overflowing exactSize", dmm.getDisplayValues().length <= 4);

        // 4. SampleCountHistogram.countAbove must not count exact integer bin b == threshold as above
        final long[] bins = new long[SampleCountHistogram.BIN_COUNT];
        bins[10] = 100L; // exact 10ms samples
        Assert.assertEquals(0L, SampleCountHistogram.countAbove(bins, 10.0));
        Assert.assertEquals(100L, SampleCountHistogram.countAbove(bins, 9.0));

        // 5. createCenteredMovingAverageTimeSeries must skip NaN instead of poisoning remaining points
        final TimeSeries withNan = new TimeSeries("WithNaN");
        withNan.add(new Second(new Date(baseMs)), 10.0);
        withNan.add(new Second(new Date(baseMs + 1000L)), java.lang.Double.NaN);
        withNan.add(new Second(new Date(baseMs + 2000L)), 30.0);
        withNan.add(new Second(new Date(baseMs + 3000L)), 40.0);
        final TimeSeries centeredMa = JFreeChartUtils.createCenteredMovingAverageTimeSeries(withNan,
                                                                                            MovingAverageConfiguration.createTimeConfig(2));
        for (int i = 0; i < centeredMa.getItemCount(); i++)
        {
            Assert.assertTrue("Centered MA must stay finite at index " + i,
                              java.lang.Double.isFinite(centeredMa.getValue(i).doubleValue()));
        }
    }

    @Test
    public void testCombinedMemoryAndGcChart_TwoPanelsAndOptionalFullGcAxis()
    {
        final long baseMs = 1_700_000_000_000L;
        final long endMs = baseMs + 60_000L;

        final TimeSeries usedHeap = new TimeSeries("Used Heap");
        final TimeSeries totalHeap = new TimeSeries("Total Heap");
        final TimeSeries minorGc = new TimeSeries("Minor GC time");
        final TimeSeries zeroFullGc = new TimeSeries("Full GC time");
        final TimeSeries spikeFullGc = new TimeSeries("Full GC time");

        for (int i = 0; i < 60; i++)
        {
            final Second sec = new Second(new Date(baseMs + i * 1000L));
            usedHeap.add(sec, 2000 + (i % 10) * 100);
            totalHeap.add(sec, 4096);
            minorGc.add(sec, 40 + (i % 5) * 10);
            zeroFullGc.add(sec, 0);
            spikeFullGc.add(sec, (i == 25 || i == 45) ? 3500 : 0);
        }

        final TimeSeriesCollection memoryCollection = new TimeSeriesCollection();
        memoryCollection.addSeries(usedHeap);
        memoryCollection.addSeries(totalHeap);

        for (final boolean modern : new boolean[] { true, false })
        {
            JFreeChartUtils.setModernChartStyle(modern);
            JFreeChartUtils.setModernChartScaleFactor(1.0);

            // Case 1: Zero Full GCs -> 2 subplots (weights 2 & 1), no secondary right axis
            final JFreeChart zeroChart = JFreeChartUtils.createCombinedMemoryAndGcChart("Agent -- Memory Usage and Garbage Collection Time",
                                                                                        memoryCollection, minorGc, zeroFullGc, baseMs, endMs);
            final CombinedDomainXYPlot zeroCombined = (CombinedDomainXYPlot) zeroChart.getPlot();
            Assert.assertEquals(2, zeroCombined.getSubplots().size());
            final XYPlot zeroMemPlot = zeroCombined.getSubplots().get(0);
            final XYPlot zeroGcPlot = zeroCombined.getSubplots().get(1);
            Assert.assertEquals(2, zeroMemPlot.getWeight());
            Assert.assertEquals(1, zeroGcPlot.getWeight());
            Assert.assertNull("Secondary Full GC axis must be omitted when no Full GCs occurred", zeroGcPlot.getRangeAxis(1));
            Assert.assertEquals("Full GC time (none)", zeroGcPlot.getDataset(1).getSeriesKey(0));
            Assert.assertNotNull(JFreeChartUtils.renderChart(zeroChart, 900, 580));

            // Case 2: Full GC spikes -> 2 subplots, secondary right axis with positive Full GC points only
            final JFreeChart spikeChart = JFreeChartUtils.createCombinedMemoryAndGcChart("Agent -- Memory Usage and Garbage Collection Time",
                                                                                         memoryCollection, minorGc, spikeFullGc, baseMs, endMs);
            final CombinedDomainXYPlot spikeCombined = (CombinedDomainXYPlot) spikeChart.getPlot();
            Assert.assertEquals(2, spikeCombined.getSubplots().size());
            final XYPlot spikeGcPlot = spikeCombined.getSubplots().get(1);
            Assert.assertNotNull("Secondary Full GC axis must exist when Full GCs occurred", spikeGcPlot.getRangeAxis(1));
            Assert.assertEquals("Full GC Time [ms]", spikeGcPlot.getRangeAxis(1).getLabel());
            Assert.assertEquals(2, spikeGcPlot.getDataset(1).getItemCount(0));
            Assert.assertEquals("Full GC time", spikeGcPlot.getDataset(1).getSeriesKey(0));
            Assert.assertNotNull(JFreeChartUtils.renderChart(spikeChart, 900, 580));
        }
    }

    @Test
    public void testCumulativeEventTotalOverlayAndRightAxisCompanion()
    {
        final long baseMs = 1_700_000_000_000L;
        final long endMs = baseMs + 60_000L;

        final ValueSet eventCounts = new ValueSet();
        eventCounts.addOrUpdateValue(baseMs + 5_000L, 3);
        eventCounts.addOrUpdateValue(baseMs + 20_000L, 7);
        eventCounts.addOrUpdateValue(baseMs + 45_000L, 5);

        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);

        final TimeSeries series = JFreeChartUtils.toAccumulatedBarTimeSeries(eventCounts, 900, baseMs, endMs, "Events");
        final JFreeChart chart = JFreeChartUtils.createBarChart("Events", new TimeSeriesCollection(series), String.valueOf(series.getKey()),
                                                                JFreeChartUtils.COLOR_EVENT, baseMs, endMs);
        final XYPlot plot = (XYPlot) chart.getPlot();
        final long total = JFreeChartUtils.addCumulativeEventTotalOverlay(plot, eventCounts, 900, baseMs, endMs, true);
        Assert.assertEquals(15L, total);
        Assert.assertNotNull(plot.getRangeAxis(1));
        Assert.assertTrue(plot.getRangeAxis(1).isVisible());
        Assert.assertEquals("Total Events (15)", plot.getDataset(1).getSeriesKey(0));
        Assert.assertNotNull(JFreeChartUtils.renderChart(chart, 900, 400));

        // Companion right-hand axis plot for combined transaction charts
        final XYPlot rightPlot = JFreeChartUtils.createEventTotalRightAxisPlot(total);
        Assert.assertNotNull(rightPlot);
        Assert.assertNotNull(JFreeChartUtils.createEventTotalRightAxisPlot(0L));
    }

    @Test
    public void testArrivalRateAndConcurrentUsersChart_DualAxisAndEmptySafe()
    {
        final long baseMs = 1_700_000_000_000L;
        final long endMs = baseMs + 60_000L;

        final TimeSeries usersAvg = new TimeSeries("Concurrent Users Average (5%)");
        final TimeSeries arrivalAvg = new TimeSeries("Arrival Rate Average (5%)");
        for (int i = 0; i < 60; i++)
        {
            final Second sec = new Second(new Date(baseMs + i * 1000L));
            usersAvg.add(sec, i < 10 ? i * 5.0 : 50.0);
            arrivalAvg.add(sec, i < 40 ? 6000.0 : 4200.0);
        }

        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);

        final JFreeChart chart = JFreeChartUtils.createArrivalRateAndConcurrentUsersChart("TBrowse", usersAvg, arrivalAvg, baseMs, endMs);
        final XYPlot plot = (XYPlot) chart.getPlot();
        Assert.assertEquals("Concurrent Users", plot.getRangeAxis(0).getLabel());
        Assert.assertEquals("Arrival Rate [1/h]", plot.getRangeAxis(1).getLabel());
        Assert.assertEquals(2, plot.getDatasetCount());
        Assert.assertEquals(2, plot.getLegendItems().getItemCount());
        Assert.assertEquals("Concurrent Users Average (5%)", plot.getLegendItems().get(0).getLabel());
        Assert.assertEquals("Arrival Rate Average (5%)", plot.getLegendItems().get(1).getLabel());
        Assert.assertNotNull(JFreeChartUtils.renderChart(chart, 900, 400));

        // Empty series must anchor cleanly to [0, 1] without throwing
        final JFreeChart emptyChart = JFreeChartUtils.createArrivalRateAndConcurrentUsersChart("TEmpty",
                                                                                               new TimeSeries("Concurrent Users Average (5%)"),
                                                                                               new TimeSeries("Arrival Rate Average (5%)"),
                                                                                               baseMs, endMs);
        Assert.assertNotNull(JFreeChartUtils.renderChart(emptyChart, 900, 400));
    }

    @Test
    public void testModernAverageLineChart_DashedReferencesSortedLegendAndEmptySafe()
    {
        final long baseMs = 1_700_000_000_000L;
        final long endMs = baseMs + 600_000L;

        final TimeSeries values = new TimeSeries("Runtime");
        final TimeSeries avg5 = new TimeSeries("Runtime Average (5%)");
        final TimeSeries avg2 = new TimeSeries("Runtime Average (2%)");
        final TimeSeries avg10 = new TimeSeries("Runtime Average (10%)");
        for (int i = 0; i < 60; i++)
        {
            final Second sec = new Second(new Date(baseMs + i * 10_000L));
            final double v = 142.0 + Math.sin(i * 0.4) * 12.0;
            values.add(sec, v);
            avg5.add(sec, 142.0 + Math.sin(i * 0.4) * 5.0);
            avg2.add(sec, 142.0 + Math.sin(i * 0.4) * 9.0);
            avg10.add(sec, 142.0 + Math.sin(i * 0.4) * 2.5);
        }

        // Unit extraction and value formatting helpers
        Assert.assertEquals("ms", JFreeChartUtils.extractBracketUnit("Runtime [ms]"));
        Assert.assertEquals("MB", JFreeChartUtils.extractBracketUnit("Memory [MB]"));
        Assert.assertEquals("", JFreeChartUtils.extractBracketUnit("Count"));
        Assert.assertEquals("142 ms", JFreeChartUtils.formatReferenceBadgeValue(142.4, "ms"));
        Assert.assertEquals("1,250 ms", JFreeChartUtils.formatReferenceBadgeValue(1250.0, "ms"));
        Assert.assertEquals("14.5 ms", JFreeChartUtils.formatReferenceBadgeValue(14.5, "ms"));
        Assert.assertEquals("0.42", JFreeChartUtils.formatReferenceBadgeValue(0.42, ""));

        // Modern mode: sorted legend (2%, 5%, 10%, Mean, Median), dashed reference strokes, and clean render
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);

        final JFreeChart modernChart = JFreeChartUtils.createAverageLineChart("Runtime", "AccountFlyout_XHR_US", "Runtime [ms]", values,
                                                                              avg5, 100.0, 142.3, baseMs, endMs, List.of(avg2, avg10));
        final XYPlot modernPlot = (XYPlot) modernChart.getPlot();
        Assert.assertTrue("Modern averages chart should use ModernAverageReferencePlot",
                          modernPlot instanceof JFreeChartUtils.ModernAverageReferencePlot);
        Assert.assertEquals(3, modernPlot.getDatasetCount());
        Assert.assertTrue("Primary average renderer should be ModernHaloLineRenderer",
                          modernPlot.getRenderer(0) instanceof ModernHaloLineRenderer);

        final org.jfree.chart.LegendItemCollection legend = modernPlot.getLegendItems();
        Assert.assertEquals(5, legend.getItemCount());
        Assert.assertEquals("Runtime Average (2%)", legend.get(0).getLabel());
        Assert.assertEquals("Runtime Average (5%)", legend.get(1).getLabel());
        Assert.assertEquals("Runtime Average (10%)", legend.get(2).getLabel());
        Assert.assertEquals("Runtime Mean", legend.get(3).getLabel());
        Assert.assertEquals("Runtime Median", legend.get(4).getLabel());
        Assert.assertNotNull("Mean legend stroke must be dashed", ((java.awt.BasicStroke) legend.get(3).getLineStroke()).getDashArray());
        Assert.assertNotNull("Median legend stroke must be dashed", ((java.awt.BasicStroke) legend.get(4).getLineStroke()).getDashArray());
        Assert.assertNotNull(JFreeChartUtils.renderChart(modernChart, 900, 400));

        // Close Mean & Median collision avoidance render check
        final JFreeChart closeChart = JFreeChartUtils.createAverageLineChart("Runtime", "CloseRefs", "Runtime [ms]", values, avg5, 141.0,
                                                                             142.0, baseMs, endMs, List.of(avg2, avg10));
        Assert.assertNotNull(JFreeChartUtils.renderChart(closeChart, 900, 400));

        // Empty series safety check
        final JFreeChart emptyModern = JFreeChartUtils.createAverageLineChart("Runtime", "Empty", "Runtime [ms]", new TimeSeries("Runtime"),
                                                                              new TimeSeries("Runtime Average (5%)"), 0.0, 0.0, baseMs,
                                                                              endMs, null);
        Assert.assertNotNull(JFreeChartUtils.renderChart(emptyModern, 900, 400));

        // Classic mode remains unchanged (single dataset, classic ordering)
        JFreeChartUtils.setModernChartStyle(false);
        final JFreeChart classicChart = JFreeChartUtils.createAverageLineChart("Runtime", "Classic", "Runtime [ms]", values, avg5, 100.0,
                                                                               142.3, baseMs, endMs, List.of(avg2, avg10));
        final XYPlot classicPlot = (XYPlot) classicChart.getPlot();
        Assert.assertFalse(classicPlot instanceof JFreeChartUtils.ModernAverageReferencePlot);
        Assert.assertEquals(1, classicPlot.getDatasetCount());
        Assert.assertEquals("Runtime Average (5%)", classicPlot.getDataset(0).getSeriesKey(0));
        Assert.assertEquals("Runtime Median", classicPlot.getDataset(0).getSeriesKey(1));
        Assert.assertEquals("Runtime Mean", classicPlot.getDataset(0).getSeriesKey(2));
        Assert.assertNotNull(JFreeChartUtils.renderChart(classicChart, 900, 300));
    }

    @Test
    public void testResponseSizeChart_MarginalHistogramAutoUnitsAndClassicFallback()
    {
        final long baseMs = 1_700_000_000_000L;
        final long endMs = baseMs + 60_000L;
        final MovingAverageConfiguration maCfg = MovingAverageConfiguration.createPercentageConfig(5);

        // Unit selection thresholds
        Assert.assertEquals("Response Size [B]", JFreeChartUtils.selectByteScale(0).axisTitle);
        Assert.assertEquals("Response Size [B]", JFreeChartUtils.selectByteScale(3_650).axisTitle);
        Assert.assertEquals("Response Size [B]", JFreeChartUtils.selectByteScale(10_239).axisTitle);
        Assert.assertEquals("Response Size [KB]", JFreeChartUtils.selectByteScale(10_240).axisTitle);
        Assert.assertEquals("Response Size [KB]", JFreeChartUtils.selectByteScale(250_000).axisTitle);
        Assert.assertEquals("Response Size [MB]", JFreeChartUtils.selectByteScale(1_048_576).axisTitle);
        Assert.assertEquals("Response Size [GB]", JFreeChartUtils.selectByteScale(1_073_741_824L).axisTitle);

        // Build multi-modal byte series (1,150 B / 2,410 B / 3,650 B)
        final IntMinMaxValueSet smallSet = new IntMinMaxValueSet(100);
        final FixedSizeHistogramValueSet smallHist = new FixedSizeHistogramValueSet(100);
        final int[] modes =
            {
                1150, 1150, 1150, 2410, 2410, 3650
            };
        for (int i = 0; i < 60; i++)
        {
            final int sz = modes[i % modes.length];
            smallSet.addOrUpdateValue(baseMs + i * 1000L, sz);
            smallHist.addValue(sz);
        }
        final TimeSeries smallSeries = JFreeChartUtils.toMinMaxTimeSeries(smallSet, "Response Size");
        final XYIntervalSeries smallHistSeries = smallHist.toSeries("Distribution");

        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartScaleFactor(1.0);

        final JFreeChart smallChart = JFreeChartUtils.createResponseSizeChart("AccountFlyout_XHR_US", smallSeries, smallHistSeries, baseMs,
                                                                              endMs, maCfg);
        Assert.assertTrue("Modern response size chart should use CombinedRangeXYPlot",
                          smallChart.getPlot() instanceof CombinedRangeXYPlot);
        final CombinedRangeXYPlot smallCombined = (CombinedRangeXYPlot) smallChart.getPlot();
        Assert.assertEquals("Response Size [B]", smallCombined.getRangeAxis().getLabel());
        Assert.assertEquals(2, smallCombined.getSubplots().size());
        Assert.assertNotNull(JFreeChartUtils.renderChart(smallChart, 900, 400));

        // KB-scaled payload (~250 KB)
        final IntMinMaxValueSet kbSet = new IntMinMaxValueSet(100);
        final FixedSizeHistogramValueSet kbHist = new FixedSizeHistogramValueSet(100);
        for (int i = 0; i < 60; i++)
        {
            final int sz = (i % 2 == 0) ? 120_000 : 260_000;
            kbSet.addOrUpdateValue(baseMs + i * 1000L, sz);
            kbHist.addValue(sz);
        }
        final JFreeChart kbChart = JFreeChartUtils.createResponseSizeChart("CatalogHTML",
                                                                           JFreeChartUtils.toMinMaxTimeSeries(kbSet, "Response Size"),
                                                                           kbHist.toSeries("Distribution"), baseMs, endMs, maCfg);
        final CombinedRangeXYPlot kbCombined = (CombinedRangeXYPlot) kbChart.getPlot();
        Assert.assertEquals("Response Size [KB]", kbCombined.getRangeAxis().getLabel());
        Assert.assertTrue("KB axis upper bound should be scaled (~260 KB, not ~260,000 B)",
                          kbCombined.getRangeAxis().getUpperBound() < 400.0);
        Assert.assertNotNull(JFreeChartUtils.renderChart(kbChart, 900, 400));

        // MB-scaled payload (~2.4 MB)
        final IntMinMaxValueSet mbSet = new IntMinMaxValueSet(100);
        final FixedSizeHistogramValueSet mbHist = new FixedSizeHistogramValueSet(100);
        for (int i = 0; i < 30; i++)
        {
            final int sz = 2_400_000 + (i % 3) * 100_000;
            mbSet.addOrUpdateValue(baseMs + i * 2000L, sz);
            mbHist.addValue(sz);
        }
        final JFreeChart mbChart = JFreeChartUtils.createResponseSizeChart("LargeAsset",
                                                                           JFreeChartUtils.toMinMaxTimeSeries(mbSet, "Response Size"),
                                                                           mbHist.toSeries("Distribution"), baseMs, endMs, maCfg);
        final CombinedRangeXYPlot mbCombined = (CombinedRangeXYPlot) mbChart.getPlot();
        Assert.assertEquals("Response Size [MB]", mbCombined.getRangeAxis().getLabel());
        Assert.assertTrue("MB axis upper bound should be scaled (< 5 MB)", mbCombined.getRangeAxis().getUpperBound() < 5.0);
        Assert.assertNotNull(JFreeChartUtils.renderChart(mbChart, 900, 400));

        // Empty series safety
        final JFreeChart emptyChart = JFreeChartUtils.createResponseSizeChart("EmptyReq", new TimeSeries("Response Size"), null, baseMs,
                                                                              endMs, maCfg);
        Assert.assertNotNull(JFreeChartUtils.renderChart(emptyChart, 900, 400));

        // Classic fallback remains single XYPlot with "Bytes" label
        JFreeChartUtils.setModernChartStyle(false);
        final JFreeChart classicChart = JFreeChartUtils.createResponseSizeChart("ClassicReq", smallSeries, smallHistSeries, baseMs, endMs,
                                                                                maCfg);
        Assert.assertFalse(classicChart.getPlot() instanceof CombinedRangeXYPlot);
        Assert.assertEquals("Bytes", classicChart.getXYPlot().getRangeAxis().getLabel());
        Assert.assertNotNull(JFreeChartUtils.renderChart(classicChart, 900, 300));
    }

    @Test
    public void testCenteredMovingAverage_SmoothsEdgeSpikesWithoutRampLag()
    {
        final long baseMs = 1_700_000_000_000L;
        final TimeSeries noisyFlat = new TimeSeries("Runtime");
        final int n = 200;
        for (int i = 0; i < n; i++)
        {
            // Flat 140 ms signal with extreme single-point spikes at the exact start and end boundaries
            final int val = (i == 0) ? 400 : (i == n - 1) ? 40 : 140;
            noisyFlat.add(new IntMinMaxTimeSeriesDataItem(new Second(new Date(baseMs + i * 5_000L)), new IntMinMaxValue(val)));
        }

        final TimeSeries ma5 = JFreeChartUtils.createCenteredMovingAverageTimeSeries(noisyFlat,
                                                                                     MovingAverageConfiguration.createPercentageConfig(10));
        Assert.assertEquals(n, ma5.getItemCount());

        // Start & end must NOT snap to the single-point boundary spikes (400 / 40)
        final double startVal = ma5.getValue(0).doubleValue();
        final double endVal = ma5.getValue(n - 1).doubleValue();
        Assert.assertTrue("Start edge should smooth away single-point 400 spike, was " + startVal, startVal < 220.0 && startVal > 120.0);
        Assert.assertTrue("End edge should smooth away single-point 40 drop, was " + endVal, endVal > 100.0 && endVal < 160.0);

        // Step near edge must stay clamped to [min, max] (no undershoot below 100)
        final TimeSeries stepSeries = new TimeSeries("Step");
        for (int i = 0; i < 40; i++)
        {
            final int val = i < 3 ? 100 : 500;
            stepSeries.add(new IntMinMaxTimeSeriesDataItem(new Second(new Date(baseMs + i * 1_000L)), new IntMinMaxValue(val)));
        }
        final TimeSeries stepMa = JFreeChartUtils.createCenteredMovingAverageTimeSeries(stepSeries,
                                                                                        MovingAverageConfiguration.createTimeConfig(10));
        for (int i = 0; i < stepMa.getItemCount(); i++)
        {
            final double v = stepMa.getValue(i).doubleValue();
            Assert.assertTrue("Step MA must never undershoot window min 100, was " + v + " at " + i, v >= 100.0 - 1e-6);
            Assert.assertTrue("Step MA must never overshoot window max 500, was " + v + " at " + i, v <= 500.0 + 1e-6);
        }
    }
}
