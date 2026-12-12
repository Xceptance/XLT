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

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.Date;
import java.util.List;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.LogarithmicAxis;
import org.jfree.chart.axis.TickType;
import org.jfree.chart.axis.ValueTick;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.ui.RectangleEdge;
import org.jfree.data.time.Second;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.xy.XYIntervalSeries;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

import com.xceptance.xlt.api.report.MovingAverageConfiguration;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartScale;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartValueDisplay;

/**
 * Verifies piecewise linear + log-compressed coordinate mapping, non-overlapping tick generation, auto-split trigger
 * thresholds, and rendering of {@link ModernSplitRangeAxis} and {@link ModernSplitXYPlot}.
 */
public class ModernSplitRangeAxisTest
{
    @After
    public void resetChartSettings()
    {
        JFreeChartUtils.resetModernDefaults();
    }

    @Test
    public void testPiecewiseLinearAndLogCoordinateMappingAndRoundTrip()
    {
        final ModernSplitRangeAxis axis = new ModernSplitRangeAxis("Runtime [ms]", 250.0, 2500.0);
        final Rectangle2D area = new Rectangle2D.Double(60.0, 10.0, 760.0, 150.0);
        final ModernSplitRangeAxis.SplitLayout layout = axis.computeLayout(area);

        // Lower segment [0, 250] is strictly linear
        final double y0 = axis.valueToJava2D(0.0, area, RectangleEdge.LEFT);
        final double y125 = axis.valueToJava2D(125.0, area, RectangleEdge.LEFT);
        final double y250 = axis.valueToJava2D(250.0, area, RectangleEdge.LEFT);
        Assert.assertEquals(layout.yBottom, y0, 1.0e-6);
        Assert.assertEquals(layout.yTearBottom, y250, 1.0e-6);
        Assert.assertEquals((y0 + y250) * 0.5, y125, 1.0e-6);

        // Tear gap strictly separates splitValue from any outlier immediately above it
        final double yJustAbove = axis.valueToJava2D(250.001, area, RectangleEdge.LEFT);
        Assert.assertTrue("Values above splitValue must jump cleanly across the paper tear",
                          (y250 - yJustAbove) >= layout.tearPx);

        // Upper segment (250, 2500] is strictly logarithmic (geometric midpoint maps to pixel midpoint)
        final double geoMid = Math.sqrt(250.0 * 2500.0);
        final double yGeoMid = axis.valueToJava2D(geoMid, area, RectangleEdge.LEFT);
        final double yTop = axis.valueToJava2D(2500.0, area, RectangleEdge.LEFT);
        Assert.assertEquals(layout.yTop, yTop, 1.0e-6);
        Assert.assertEquals((layout.upperUsableBottom + layout.yTop) * 0.5, yGeoMid, 1.0e-6);

        // Round-trip inverse mapping in both segments
        for (final double v : new double[]
            {
                0.0, 42.5, 180.0, 250.0, 310.0, 900.0, 2500.0
            })
        {
            final double py = axis.valueToJava2D(v, area, RectangleEdge.LEFT);
            final double back = axis.java2DToValue(py, area, RectangleEdge.LEFT);
            Assert.assertEquals("Round-trip failed for " + v, v, back, 0.05);
        }

        Assert.assertEquals("Split Y \u00B7 log > 250 ms", axis.formatBadgeLabel());
    }

    @Test
    public void testRefreshTicksProducesCleanNonOverlappingLowerAndUpperTicks()
    {
        final ModernSplitRangeAxis axis = new ModernSplitRangeAxis("Runtime [ms]", 400.0, 40000.0);
        final BufferedImage scratch = new BufferedImage(800, 250, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = scratch.createGraphics();
        try
        {
            for (final double height : new double[]
                {
                    120.0, 150.0, 230.0
                })
            {
                final Rectangle2D area = new Rectangle2D.Double(60.0, 10.0, 720.0, height);
                final List<ValueTick> ticks = axis.refreshTicksVertical(g2, area, RectangleEdge.LEFT);
                Assert.assertTrue("Should emit ticks", ticks.size() >= 4);
                Assert.assertEquals(0.0, ticks.get(0).getValue(), 1.0e-6);
                Assert.assertEquals(40000.0, ticks.get(ticks.size() - 1).getValue(), 1.0e-6);

                boolean sawSplit = false;
                double prevUpperMajorY = Double.NaN;
                double prevUpperAnyY = Double.NaN;
                int upperMinorCount = 0;
                for (final ValueTick t : ticks)
                {
                    if (Math.abs(t.getValue() - 400.0) < 1.0e-6)
                    {
                        sawSplit = true;
                    }
                    if (t.getValue() > 400.0)
                    {
                        final double y = axis.valueToJava2D(t.getValue(), area, RectangleEdge.LEFT);
                        if (Double.isFinite(prevUpperAnyY))
                        {
                            Assert.assertTrue("Upper gridlines must maintain clean vertical spacing at height " + height,
                                              Math.abs(prevUpperAnyY - y) >= ModernSplitRangeAxis.MIN_UPPER_MINOR_GAP_PX - 0.1);
                        }
                        prevUpperAnyY = y;

                        if (t.getTickType() == TickType.MINOR)
                        {
                            Assert.assertEquals("Upper minor sublines must not emit text labels", "", t.getText());
                            upperMinorCount++;
                        }
                        else
                        {
                            if (Double.isFinite(prevUpperMajorY))
                            {
                                Assert.assertTrue("Upper major ticks must not collide vertically at height " + height,
                                                  Math.abs(prevUpperMajorY - y) >= 13.0);
                            }
                            prevUpperMajorY = y;
                        }
                    }
                }
                Assert.assertTrue("Lower zone should terminate cleanly at splitValue", sawSplit);
                Assert.assertTrue("Upper log zone should emit minor sublines for readability at height " + height, upperMinorCount >= 1);
            }

            // Narrower log span (e.g. 1,200..8,000) should fill wide gaps with both major (e.g. 4,000) and minor sublines
            final ModernSplitRangeAxis narrowAxis = new ModernSplitRangeAxis("Runtime [ms]", 1200.0, 8000.0);
            final Rectangle2D area230 = new Rectangle2D.Double(60.0, 10.0, 720.0, 230.0);
            final List<ValueTick> narrowTicks = narrowAxis.refreshTicksVertical(g2, area230, RectangleEdge.LEFT);
            final long upperMajors = narrowTicks.stream().filter(t -> t.getValue() > 1200.0 && t.getTickType() == TickType.MAJOR).count();
            final long upperMinors = narrowTicks.stream().filter(t -> t.getValue() > 1200.0 && t.getTickType() == TickType.MINOR).count();
            Assert.assertTrue("Expected at least 3 upper major ticks on 1,200..8,000 (got " + upperMajors + ")", upperMajors >= 3);
            Assert.assertTrue("Expected multiple minor sublines on 1,200..8,000 (got " + upperMinors + ")", upperMinors >= 2);
        }
        finally
        {
            g2.dispose();
        }
    }

    @Test
    public void testAutoSplitTriggersOnExtremeOutliersAndStaysLinearOtherwise()
    {
        JFreeChartUtils.setModernChartStyle(true);
        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(5);

        // 1) Series compressed by a single 2,900 ms outlier (core ~120-180 ms) -> auto-splits
        final IntMinMaxValueSet outlierSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 80; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 10; k++)
            {
                outlierSet.addOrUpdateValue(t, 120 + (k % 5) * 15);
            }
            if (i == 40)
            {
                outlierSet.addOrUpdateValue(t, 2905);
            }
        }
        final TimeSeries outlierSeries = JFreeChartUtils.toMinMaxTimeSeries(outlierSet, "Runtime");
        final TimeSeries outlierAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(outlierSeries, maConfig);
        final XYPlot splitPlot = JFreeChartUtils.createLinePlot(outlierSeries, outlierAvg, maConfig,
                                                                JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                                true, ChartScale.LINEAR, -1);

        Assert.assertTrue("Compressed modern linear runtime plot should activate ModernSplitXYPlot",
                          splitPlot instanceof ModernSplitXYPlot);
        Assert.assertTrue("Compressed modern linear runtime plot should activate ModernSplitRangeAxis",
                          splitPlot.getRangeAxis() instanceof ModernSplitRangeAxis);

        final ModernSplitRangeAxis splitAxis = (ModernSplitRangeAxis) splitPlot.getRangeAxis();
        Assert.assertTrue("Split boundary should stay comfortably above core and well below outlier",
                          splitAxis.getSplitValue() >= 200.0 && splitAxis.getSplitValue() <= 400.0);
        Assert.assertTrue("Upper bound should cover max outlier with headroom", splitAxis.getUpperMax() >= 2905.0);

        // Paired histogram plot mirrors split axis
        final XYIntervalSeries rawHist = new XYIntervalSeries("Distribution");
        rawHist.add(50.0, 0.0, 50.0, 150.0, 120.0, 180.0);
        final XYPlot histPlot = JFreeChartUtils.createHistogramPlot(rawHist, splitAxis, outlierSeries, ChartScale.LINEAR, -1);
        Assert.assertTrue(histPlot instanceof ModernSplitXYPlot);
        Assert.assertTrue(histPlot.getRangeAxis() instanceof ModernSplitRangeAxis);
        Assert.assertEquals(splitAxis.getSplitValue(), ((ModernSplitRangeAxis) histPlot.getRangeAxis()).getSplitValue(), 1.0e-6);

        // Renders cleanly with split badge
        final BufferedImage rendered = JFreeChartUtils.renderChart(JFreeChartUtils.createChart("Outlier Test", splitPlot), 900, 300);
        Assert.assertEquals(1800, rendered.getWidth());

        // 2) Explicit LOGARITHMIC scale does not auto-split
        final XYPlot logPlot = JFreeChartUtils.createLinePlot(outlierSeries, outlierAvg, maConfig,
                                                              JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                              true, ChartScale.LOGARITHMIC, -1);
        Assert.assertTrue(logPlot.getRangeAxis() instanceof LogarithmicAxis);

        // 3) Explicit capping does not auto-split
        final XYPlot cappedPlot = JFreeChartUtils.createLinePlot(outlierSeries, outlierAvg, maConfig,
                                                                 JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                                 true, ChartScale.LINEAR, 500);
        Assert.assertFalse(cappedPlot.getRangeAxis() instanceof ModernSplitRangeAxis);
        Assert.assertEquals(500.0, cappedPlot.getRangeAxis().getUpperBound(), 1.0e-6);

        // 4) Disabling split ratio keeps normal linear axis
        JFreeChartUtils.setModernOutlierSplitRatio(0.0);
        final XYPlot disabledPlot = JFreeChartUtils.createLinePlot(outlierSeries, outlierAvg, maConfig,
                                                                   JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                                   true, ChartScale.LINEAR, -1);
        Assert.assertFalse(disabledPlot.getRangeAxis() instanceof ModernSplitRangeAxis);
        JFreeChartUtils.setModernOutlierSplitRatio(JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO);

        // 5) Classic mode never auto-splits
        JFreeChartUtils.setModernChartStyle(false);
        final XYPlot classicPlot = JFreeChartUtils.createLinePlot(outlierSeries, outlierAvg, maConfig,
                                                                  JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                                  true, ChartScale.LINEAR, -1);
        Assert.assertFalse(classicPlot.getRangeAxis() instanceof ModernSplitRangeAxis);

        // 6) Well-behaved runtime series without extreme outliers stays standard linear in modern mode
        JFreeChartUtils.setModernChartStyle(true);
        final IntMinMaxValueSet normalSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 80; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 10; k++)
            {
                normalSet.addOrUpdateValue(t, 150 + (k % 6) * 25);
            }
        }
        final TimeSeries normalSeries = JFreeChartUtils.toMinMaxTimeSeries(normalSet, "Runtime");
        final TimeSeries normalAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(normalSeries, maConfig);
        final XYPlot normalPlot = JFreeChartUtils.createLinePlot(normalSeries, normalAvg, maConfig,
                                                                 JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                                 true, ChartScale.LINEAR, -1);
        Assert.assertFalse("Well-behaved series without severe outlier compression should stay standard linear",
                           normalPlot.getRangeAxis() instanceof ModernSplitRangeAxis);
    }

    @Test
    public void testAutoSplitSurvivesMultiDecadeTimeoutsAndSkipsBimodalDistributions()
    {
        JFreeChartUtils.setModernChartStyle(true);
        final MovingAverageConfiguration maConfig = MovingAverageConfiguration.createPercentageConfig(5);

        // 1) Multi-decade tail (core ~100 ms + spikes at 600 ms, 3,000 ms, and 30,000 ms timeout)
        final IntMinMaxValueSet timeoutSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 80; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 15; k++)
            {
                timeoutSet.addOrUpdateValue(t, 80 + (k % 5) * 12);
            }
            if (i == 20)
            {
                timeoutSet.addOrUpdateValue(t, 600);
            }
            if (i == 45)
            {
                timeoutSet.addOrUpdateValue(t, 3_000);
            }
            if (i == 65)
            {
                timeoutSet.addOrUpdateValue(t, 30_000);
            }
        }
        final TimeSeries timeoutSeries = JFreeChartUtils.toMinMaxTimeSeries(timeoutSet, "Runtime");
        final TimeSeries timeoutAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(timeoutSeries, maConfig);
        final XYPlot timeoutPlot = JFreeChartUtils.createLinePlot(timeoutSeries, timeoutAvg, maConfig,
                                                                  JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                                  true, ChartScale.LINEAR, -1);
        Assert.assertTrue("Multi-decade timeout tail should trigger split axis",
                          timeoutPlot.getRangeAxis() instanceof ModernSplitRangeAxis);
        final ModernSplitRangeAxis timeoutAxis = (ModernSplitRangeAxis) timeoutPlot.getRangeAxis();
        Assert.assertTrue("Split boundary should keep the 100 ms core expanded", timeoutAxis.getSplitValue() <= 300.0);
        Assert.assertTrue("Upper bound must cover the 30s timeout with headroom", timeoutAxis.getUpperMax() >= 30_000.0);
        final JFreeChart timeoutChart = JFreeChartUtils.createChart("Timeout Test", timeoutPlot);
        Assert.assertEquals(1800, JFreeChartUtils.renderChart(timeoutChart, 900, 300).getWidth());

        // 2) Genuinely bimodal 50/50 distribution (100 ms & 2,000 ms) must not split
        final IntMinMaxValueSet bimodalSet = new IntMinMaxValueSet(100);
        for (int i = 0; i < 80; i++)
        {
            final long t = 100_000L + i * 1000L;
            for (int k = 0; k < 10; k++)
            {
                bimodalSet.addOrUpdateValue(t, (k % 2 == 0) ? 100 : 2_000);
            }
        }
        final TimeSeries bimodalSeries = JFreeChartUtils.toMinMaxTimeSeries(bimodalSet, "Runtime");
        final TimeSeries bimodalAvg = JFreeChartUtils.createChartMovingAverageTimeSeries(bimodalSeries, maConfig);
        final XYPlot bimodalPlot = JFreeChartUtils.createLinePlot(bimodalSeries, bimodalAvg, maConfig,
                                                                  JFreeChartUtils.createTimeAxis(100_000L, 180_000L), "Runtime [ms]", true,
                                                                  true, ChartScale.LINEAR, -1);
        Assert.assertFalse("Bimodal 50/50 distribution should remain a single linear axis",
                           bimodalPlot.getRangeAxis() instanceof ModernSplitRangeAxis);
    }

    @Test
    public void testSmallSplitValueNeverEmitsRoundedHalfIntegerTickLabels()
    {
        final BufferedImage scratch = new BufferedImage(800, 250, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = scratch.createGraphics();
        try
        {
            for (final double splitVal : new double[]
                {
                    10.0, 15.0, 25.0
                })
            {
                final ModernSplitRangeAxis axis = new ModernSplitRangeAxis("Runtime [ms]", splitVal, splitVal * 10.0);
                for (final double height : new double[]
                    {
                        80.0, 120.0, 150.0, 230.0
                    })
                {
                    final Rectangle2D area = new Rectangle2D.Double(60.0, 10.0, 720.0, height);
                    final List<ValueTick> ticks = axis.refreshTicksVertical(g2, area, RectangleEdge.LEFT);
                    double prevLowerVal = Double.NaN;
                    double expectedStep = Double.NaN;
                    for (final ValueTick tick : ticks)
                    {
                        if (tick.getTickType() == TickType.MAJOR)
                        {
                            final double parsed = Double.parseDouble(tick.getText().replace(",", ""));
                            Assert.assertEquals("Major tick label must match exact tick value without half-integer rounding",
                                                tick.getValue(), parsed, 1.0e-6);
                        }
                        if (tick.getValue() <= splitVal + 1.0e-6)
                        {
                            Assert.assertEquals("Lower tick on integer splitValue must be an exact integer",
                                                Math.rint(tick.getValue()), tick.getValue(), 1.0e-6);
                            if (Double.isFinite(prevLowerVal))
                            {
                                final double step = tick.getValue() - prevLowerVal;
                                if (!Double.isFinite(expectedStep))
                                {
                                    expectedStep = step;
                                }
                                else
                                {
                                    Assert.assertEquals("Lower linear ticks must use uniform step", expectedStep, step, 1.0e-6);
                                }
                            }
                            prevLowerVal = tick.getValue();
                        }
                    }
                }
            }
        }
        finally
        {
            g2.dispose();
        }
    }

    @Test
    public void testCrossTearCurvesBreakCleanlyWithoutSlashingTearGap()
    {
        final ModernSplitRangeAxis axis = new ModernSplitRangeAxis("Runtime [ms]", 250.0, 2500.0);
        final Rectangle2D dataArea = new Rectangle2D.Double(0.0, 0.0, 600.0, 200.0);
        final ModernSplitRangeAxis.SplitLayout layout = axis.computeLayout(dataArea);

        // Two points separated by a wide horizontal gap crossing splitValue = 250 from 200 -> 1200
        final TimeSeries crossSeries = new TimeSeries("P99");
        crossSeries.add(new Second(new Date(10_000L)), 200.0);
        crossSeries.add(new Second(new Date(50_000L)), 1200.0);
        final TimeSeriesCollection ds = new TimeSeriesCollection(crossSeries);

        final ModernHaloLineRenderer haloRenderer = new ModernHaloLineRenderer(new Color(0xDB2777), 1.5f, Color.WHITE, 2.0f);
        final XYPlot plot = new XYPlot(ds, JFreeChartUtils.createTimeAxis(0L, 60_000L), axis, haloRenderer);

        final BufferedImage canvas = new BufferedImage(600, 200, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = canvas.createGraphics();
        try
        {
            final var state = haloRenderer.initialise(g2, dataArea, plot, ds, null);
            state.startSeriesPass(ds, 0, 0, 1, 0, 1);
            haloRenderer.drawItem(g2, state, dataArea, null, plot, plot.getDomainAxis(), axis, ds, 0, 0, null, 0);
            haloRenderer.drawItem(g2, state, dataArea, null, plot, plot.getDomainAxis(), axis, ds, 0, 1, null, 0);
        }
        finally
        {
            g2.dispose();
        }

        // Verify the line actually painted non-zero pixels in BOTH the upper and lower lanes (non-vacuous check)
        int haloUpperPixels = 0;
        int haloLowerPixels = 0;
        final int upperCeilingY = (int) Math.floor(layout.upperUsableBottom);
        final int lowerFloorY = (int) Math.ceil(layout.yTearBottom);
        for (int y = 0; y < 200; y++)
        {
            for (int x = 0; x < 600; x++)
            {
                if ((canvas.getRGB(x, y) >>> 24) > 0)
                {
                    if (y < upperCeilingY)
                    {
                        haloUpperPixels++;
                    }
                    else if (y > lowerFloorY)
                    {
                        haloLowerPixels++;
                    }
                }
            }
        }
        Assert.assertTrue("Cross-tear halo line must actually draw in upper lane", haloUpperPixels > 0);
        Assert.assertTrue("Cross-tear halo line must actually draw in lower lane", haloLowerPixels > 0);

        // Midpoint of the tear band (away from upperUsableBottom and yTearBottom stroke caps) must have zero line pixels
        final int tearMidY = (int) Math.round((layout.upperUsableBottom + layout.yTearBottom) * 0.5);
        for (int x = 0; x < 600; x++)
        {
            Assert.assertEquals("Cross-tear line must break across paper tear without diagonal chord at x=" + x,
                                0, (canvas.getRGB(x, tearMidY) >>> 24));
        }

        // Density mode IQR ribbon crossing splitValue also renders cleanly in BOTH lanes without crossing the tear midpoint
        // Include consecutive boundary points (p25=p75=250) to verify no 0-height tear-boundary hairline is painted outside excursions
        JFreeChartUtils.setModernChartStyle(true);
        JFreeChartUtils.setModernChartValueDisplay(ChartValueDisplay.DENSITY);
        final double[] p25 =
            {
                150.0, 180.0, 250.0, 250.0, 160.0
            };
        final double[] p75 =
            {
                200.0, 600.0, 250.0, 250.0, 210.0
            };
        final TimeSeries bandTs = new TimeSeries("Runtime");
        bandTs.add(new Second(new Date(10_000L)), 180.0);
        bandTs.add(new Second(new Date(20_000L)), 400.0);
        bandTs.add(new Second(new Date(30_000L)), 250.0);
        bandTs.add(new Second(new Date(40_000L)), 250.0);
        bandTs.add(new Second(new Date(50_000L)), 190.0);
        final TimeSeriesCollection bandDs = new TimeSeriesCollection(bandTs);
        final ModernDensityRenderer densityRenderer = new ModernDensityRenderer(true, false, p25, p75);
        final XYPlot bandPlot = new XYPlot(bandDs, JFreeChartUtils.createTimeAxis(0L, 60_000L), axis, densityRenderer);

        final BufferedImage bandCanvas = new BufferedImage(600, 200, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D bg2 = bandCanvas.createGraphics();
        try
        {
            final var bState = densityRenderer.initialise(bg2, dataArea, bandPlot, bandDs, null);
            bState.startSeriesPass(bandDs, 0, 0, 4, 0, 1);
            densityRenderer.drawItem(bg2, bState, dataArea, null, bandPlot, bandPlot.getDomainAxis(), axis, bandDs, 0, 0, null, 0);
        }
        finally
        {
            bg2.dispose();
        }
        int bandUpperPixels = 0;
        int bandLowerPixels = 0;
        for (int y = 0; y < 200; y++)
        {
            for (int x = 0; x < 600; x++)
            {
                if ((bandCanvas.getRGB(x, y) >>> 24) > 0)
                {
                    if (y < upperCeilingY)
                    {
                        bandUpperPixels++;
                    }
                    else if (y > lowerFloorY)
                    {
                        bandLowerPixels++;
                    }
                }
            }
        }
        Assert.assertTrue("Cross-tear IQR ribbon must actually draw in upper lane", bandUpperPixels > 0);
        Assert.assertTrue("Cross-tear IQR ribbon must actually draw in lower lane", bandLowerPixels > 0);
        for (int x = 0; x < 600; x++)
        {
            Assert.assertEquals("Cross-tear IQR ribbon must not paint across tear midpoint at x=" + x,
                                0, (bandCanvas.getRGB(x, tearMidY) >>> 24));
        }
    }

    @Test
    public void testSampleCountHistogramFullIntegerRangeAndInvertedSplitAxisRoundTrip()
    {
        // 1. SampleCountHistogram above 134,217,728 (up to Integer.MAX_VALUE) must not clamp to 134M
        final SampleCountHistogram hist = new SampleCountHistogram();
        for (int i = 0; i < 16; i++)
        {
            hist.add(1_000 + i * 100, 1);
        }
        hist.add(500_000_000, 100);
        hist.add(Integer.MAX_VALUE, 10);

        final long[] pooledBins = new long[SampleCountHistogram.BIN_COUNT];
        hist.adjustPool(pooledBins, 1);
        final long totalCount = 16L + 100L + 10L;
        final double p50 = SampleCountHistogram.pickQuantileFromPool(pooledBins, totalCount, 0.50, 0.0, 1_000.0, Integer.MAX_VALUE);
        final double p99 = SampleCountHistogram.pickQuantileFromPool(pooledBins, totalCount, 0.99, 0.0, 1_000.0, Integer.MAX_VALUE);
        Assert.assertTrue("Expected P50 near 500M (not clamped to 134M), got: " + p50, p50 > 450_000_000.0 && p50 < 560_000_000.0);
        Assert.assertTrue("Expected P99 near Integer.MAX_VALUE, got: " + p99, p99 > 1_900_000_000.0);

        // 2. Inverted ModernSplitRangeAxis round-trip + compact < 35 px lower-zone tick spacing
        final ModernSplitRangeAxis axis = new ModernSplitRangeAxis("Runtime [ms]", 400.0, 10000.0);
        axis.setInverted(true);
        final Rectangle2D area = new Rectangle2D.Double(60.0, 10.0, 700.0, 150.0);
        for (final double v : new double[]
            {
                0.0, 120.0, 400.0, 1500.0, 10000.0
            })
        {
            final double py = axis.valueToJava2D(v, area, RectangleEdge.LEFT);
            final double back = axis.java2DToValue(py, area, RectangleEdge.LEFT);
            Assert.assertEquals("Inverted round-trip failed for " + v, v, back, 0.25);
        }

        // 3. Single-item runtime series in DENSITY mode must paint visible IQR pixels instead of blank canvas
        final TimeSeries singleTs = new TimeSeries("SinglePoint");
        singleTs.add(new Second(new Date(1_700_000_000_000L)), 120.0);
        final TimeSeriesCollection singleDs = new TimeSeriesCollection(singleTs);
        final ModernSplitRangeAxis linAxis = new ModernSplitRangeAxis("Runtime [ms]", 300.0, 1200.0);
        final XYPlot singlePlot = new ModernSplitXYPlot(singleDs, new org.jfree.chart.axis.DateAxis(), linAxis, null, true);
        singlePlot.getDomainAxis().setRange(1_699_999_995_000.0, 1_700_000_005_000.0);
        final ModernDensityRenderer singleRenderer = new ModernDensityRenderer(true, false, new double[]
            {
                80.0
            }, new double[]
            {
                180.0
            });
        final BufferedImage singleImg = new BufferedImage(400, 160, BufferedImage.TYPE_INT_ARGB);
        final Rectangle2D singleArea = new Rectangle2D.Double(40.0, 10.0, 320.0, 130.0);
        final Graphics2D g2 = singleImg.createGraphics();
        try
        {
            final var st = singleRenderer.initialise(g2, singleArea, singlePlot, singleDs, null);
            st.startSeriesPass(singleDs, 0, 0, 0, 0, 1);
            singleRenderer.drawItem(g2, st, singleArea, null, singlePlot, singlePlot.getDomainAxis(), linAxis, singleDs, 0, 0, null, 0);
        }
        finally
        {
            g2.dispose();
        }
        int painted = 0;
        for (int y = 0; y < 160; y++)
        {
            for (int x = 0; x < 400; x++)
            {
                if ((singleImg.getRGB(x, y) >>> 24) > 0)
                {
                    painted++;
                }
            }
        }
        Assert.assertTrue("1-item DENSITY series must render visible IQR capsule pixels", painted > 0);

        // 4. Compact height drawPaperTear must not throw Math.clamp IllegalArgumentException,
        // and non-finite upperMax must not hang tick generation
        final ModernSplitRangeAxis infAxis = new ModernSplitRangeAxis("Runtime [ms]", 100.0, Double.POSITIVE_INFINITY);
        Assert.assertTrue(Double.isFinite(infAxis.getUpperMax()));
        final ModernSplitXYPlot compactPlot = new ModernSplitXYPlot(singleDs, new org.jfree.chart.axis.DateAxis(), linAxis, null, true);
        final BufferedImage tinyImg = new BufferedImage(120, 24, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D tinyG2 = tinyImg.createGraphics();
        try
        {
            compactPlot.draw(tinyG2, new Rectangle2D.Double(0, 0, 120, 24), null, null, null);
        }
        finally
        {
            tinyG2.dispose();
        }
    }
}
