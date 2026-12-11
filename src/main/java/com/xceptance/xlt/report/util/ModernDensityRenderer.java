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

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import org.jfree.chart.LegendItem;
import org.jfree.chart.axis.LogarithmicAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.CrosshairState;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.AbstractXYItemRenderer;
import org.jfree.chart.renderer.xy.XYItemRendererState;
import org.jfree.chart.ui.RectangleEdge;
import org.jfree.data.Range;
import org.jfree.data.general.DatasetUtils;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.time.TimeSeriesDataItem;
import org.jfree.data.xy.XYDataset;

/**
 * Adaptive modern core-distribution renderer:
 * <ul>
 * <li>For high-volume series: renders a smooth, noise-floored 2D sample density field ({@code Time x Value}) with
 * separable Y/X smoothing and bilinear interpolation.</li>
 * <li>For lower-volume series where a 2D heatmap would break into sparse haze: renders a crisp translucent
 * interquartile ({@code P25–P75}) ribbon with clean upper/lower hairline borders.</li>
 * </ul>
 */
final class ModernDensityRenderer extends AbstractXYItemRenderer
{
    private static final long serialVersionUID = 1L;

    static final String LEGEND_LABEL_DENSITY = "Density";

    static final String LEGEND_LABEL_IQR = "P25\u2013P75";

    private static final int MAX_NX = 95;

    private static final int NY = 84;

    private static final int DENSITY_RGB = 0x2563EB;

    private static final double MAX_DENSITY_ALPHA = 0.38;

    private static final double MIN_LOG_VALUE = 1.0e-8;

    private static final Color BAND_FILL_COLOR = new Color(37, 99, 235, 46);

    private static final Color BAND_EDGE_COLOR = new Color(37, 99, 235, 92);

    private static final Stroke BAND_EDGE_STROKE = new BasicStroke(0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final Color LEGEND_FILL = new Color(37, 99, 235, 90);

    private static final Color LEGEND_OUTLINE = new Color(37, 99, 235, 155);

    private static final Stroke LEGEND_STROKE = new BasicStroke(0.8f);

    private final boolean runtimeMode;

    private final boolean highVolumeDensity;

    private final double[] p25;

    private final double[] p75;

    private static final class State extends XYItemRendererState
    {
        private boolean rendered;

        private State(final PlotRenderingInfo info)
        {
            super(info);
        }
    }

    ModernDensityRenderer(final boolean runtimeMode, final boolean highVolumeDensity, final double[] p25, final double[] p75)
    {
        this.runtimeMode = runtimeMode;
        this.highVolumeDensity = highVolumeDensity;
        this.p25 = p25;
        this.p75 = p75;
    }

    boolean isHighVolumeDensity()
    {
        return highVolumeDensity;
    }

    @Override
    public XYItemRendererState initialise(final Graphics2D g2, final Rectangle2D dataArea, final XYPlot plot, final XYDataset dataset,
                                          final PlotRenderingInfo info)
    {
        final State state = new State(info);
        state.setProcessVisibleItemsOnly(false);
        return state;
    }

    @Override
    public void drawItem(final Graphics2D g2, final XYItemRendererState state, final Rectangle2D dataArea, final PlotRenderingInfo info,
                         final XYPlot plot, final ValueAxis domainAxis, final ValueAxis rangeAxis, final XYDataset dataset,
                         final int series, final int item, final CrosshairState crosshairState, final int pass)
    {
        if (pass != 0 || series != 0 || !getItemVisible(series, item))
        {
            return;
        }
        if (!(dataset instanceof TimeSeriesCollection tsDataset) || !(state instanceof State densityState))
        {
            return;
        }
        if (densityState.rendered)
        {
            return;
        }
        densityState.rendered = true;

        final TimeSeries ts = tsDataset.getSeries(series);
        final int itemCount = ts.getItemCount();
        if (itemCount <= 0 || dataArea.getWidth() <= 0.0 || dataArea.getHeight() <= 0.0)
        {
            return;
        }

        final RectangleEdge domainEdge = plot.getDomainAxisEdge();
        final RectangleEdge rangeEdge = plot.getRangeAxisEdge();

        if (!highVolumeDensity)
        {
            drawInterquartileBand(g2, dataArea, domainAxis, rangeAxis, domainEdge, rangeEdge, tsDataset, series, itemCount);
            return;
        }

        drawDensityField(g2, dataArea, domainAxis, rangeAxis, domainEdge, rangeEdge, tsDataset, series, ts, itemCount);
    }

    private void drawInterquartileBand(final Graphics2D g2, final Rectangle2D dataArea, final ValueAxis domainAxis,
                                       final ValueAxis rangeAxis, final RectangleEdge domainEdge, final RectangleEdge rangeEdge,
                                       final TimeSeriesCollection tsDataset, final int series, final int itemCount)
    {
        if (p25 == null || p75 == null)
        {
            return;
        }

        final int count = Math.min(itemCount, Math.min(p25.length, p75.length));
        if (count < 1)
        {
            return;
        }

        final boolean logAxis = rangeAxis instanceof LogarithmicAxis;
        final ModernSplitRangeAxis splitAxis = (rangeAxis instanceof ModernSplitRangeAxis sa) ? sa : null;
        final double splitVal = (splitAxis != null) ? splitAxis.getSplitValue() : Double.POSITIVE_INFINITY;

        final double[] rawXs = new double[count];
        final double[] rawLos = new double[count];
        final double[] rawHis = new double[count];
        int rawValid = 0;
        boolean crossesSplit = false;

        for (int i = 0; i < count; i++)
        {
            double lo = Math.min(p25[i], p75[i]);
            double hi = Math.max(p25[i], p75[i]);
            if (!Double.isFinite(lo) || !Double.isFinite(hi))
            {
                continue;
            }
            if (logAxis)
            {
                if (lo < MIN_LOG_VALUE)
                {
                    lo = MIN_LOG_VALUE;
                }
                if (hi < MIN_LOG_VALUE)
                {
                    hi = MIN_LOG_VALUE;
                }
            }

            final double x = domainAxis.valueToJava2D(tsDataset.getXValue(series, i), dataArea, domainEdge);
            if (!Double.isFinite(x))
            {
                continue;
            }

            rawXs[rawValid] = x;
            rawLos[rawValid] = lo;
            rawHis[rawValid] = hi;
            if (splitAxis != null && hi > splitVal)
            {
                crossesSplit = true;
            }
            rawValid++;
        }

        if (rawValid < 1)
        {
            return;
        }

        if (rawValid == 1)
        {
            double yTop = rangeAxis.valueToJava2D(rawHis[0], dataArea, rangeEdge);
            double yBot = rangeAxis.valueToJava2D(rawLos[0], dataArea, rangeEdge);
            if (!Double.isFinite(yTop) || !Double.isFinite(yBot))
            {
                return;
            }
            if (Math.abs(yBot - yTop) < 1.5)
            {
                final double midY = 0.5 * (yTop + yBot);
                yTop = midY - 1.0;
                yBot = midY + 1.0;
            }
            final double x0 = Math.max(dataArea.getMinX(), rawXs[0] - 3.0);
            final double x1 = Math.min(dataArea.getMaxX(), rawXs[0] + 3.0);
            if (x1 > x0)
            {
                renderRibbonRun(g2, dataArea, new double[]
                    {
                        x0, x1
                    }, new double[]
                    {
                        yTop, yTop
                    }, new double[]
                    {
                        yBot, yBot
                    }, 0, 2);
            }
            return;
        }

        if (splitAxis != null && crossesSplit)
        {
            drawSplitInterquartileBand(g2, dataArea, splitAxis, rangeEdge, rawXs, rawLos, rawHis, rawValid);
            return;
        }

        final double[] xs = new double[rawValid];
        final double[] yTops = new double[rawValid];
        final double[] yBots = new double[rawValid];
        int valid = 0;

        for (int i = 0; i < rawValid; i++)
        {
            final double yTop = rangeAxis.valueToJava2D(rawHis[i], dataArea, rangeEdge);
            final double yBot = rangeAxis.valueToJava2D(rawLos[i], dataArea, rangeEdge);
            if (!Double.isFinite(yTop) || !Double.isFinite(yBot))
            {
                continue;
            }
            xs[valid] = rawXs[i];
            yTops[valid] = yTop;
            yBots[valid] = yBot;
            valid++;
        }

        if (valid < 2)
        {
            return;
        }

        final Rectangle2D clipArea;
        if (splitAxis != null)
        {
            final ModernSplitRangeAxis.SplitLayout layout = splitAxis.computeLayout(dataArea);
            clipArea = new Rectangle2D.Double(dataArea.getMinX(), layout.yTearBottom, dataArea.getWidth(),
                                              Math.max(0.0, dataArea.getMaxY() - layout.yTearBottom));
        }
        else
        {
            clipArea = dataArea;
        }
        renderRibbonRun(g2, clipArea, xs, yTops, yBots, 0, valid);
    }

    private void drawSplitInterquartileBand(final Graphics2D g2, final Rectangle2D dataArea, final ModernSplitRangeAxis splitAxis,
                                            final RectangleEdge rangeEdge, final double[] rawXs, final double[] rawLos,
                                            final double[] rawHis, final int rawValid)
    {
        final double splitVal = splitAxis.getSplitValue();
        final ModernSplitRangeAxis.SplitLayout layout = splitAxis.computeLayout(dataArea);
        final List<double[]> pts = new ArrayList<>(rawValid + 8);
        pts.add(new double[]
            {
                rawXs[0], rawLos[0], rawHis[0]
            });

        for (int i = 1; i < rawValid; i++)
        {
            final double x0 = rawXs[i - 1];
            final double lo0 = rawLos[i - 1];
            final double hi0 = rawHis[i - 1];
            final double x1 = rawXs[i];
            final double lo1 = rawLos[i];
            final double hi1 = rawHis[i];

            double tA = Double.NaN;
            double tB = Double.NaN;
            if ((hi0 < splitVal && hi1 > splitVal) || (hi0 > splitVal && hi1 < splitVal))
            {
                tA = Math.clamp((splitVal - hi0) / (hi1 - hi0), 0.0, 1.0);
            }
            if ((lo0 < splitVal && lo1 > splitVal) || (lo0 > splitVal && lo1 < splitVal))
            {
                tB = Math.clamp((splitVal - lo0) / (lo1 - lo0), 0.0, 1.0);
            }
            if (Double.isFinite(tA) && Double.isFinite(tB) && tB < tA)
            {
                final double tmp = tA;
                tA = tB;
                tB = tmp;
            }
            if (Double.isFinite(tA))
            {
                pts.add(new double[]
                    {
                        x0 + tA * (x1 - x0), lo0 + tA * (lo1 - lo0), hi0 + tA * (hi1 - hi0)
                    });
            }
            if (Double.isFinite(tB) && (!Double.isFinite(tA) || Math.abs(tB - tA) > 1.0e-6))
            {
                pts.add(new double[]
                    {
                        x0 + tB * (x1 - x0), lo0 + tB * (lo1 - lo0), hi0 + tB * (hi1 - hi0)
                    });
            }
            pts.add(new double[]
                {
                    x1, lo1, hi1
                });
        }

        final int m = pts.size();
        final double[] xs = new double[m];
        final double[] yTops = new double[m];
        final double[] yBots = new double[m];

        // 1) Lower linear zone runs (where lo <= splitVal and at least one vertex is strictly below splitVal)
        final Rectangle2D lowerClip = new Rectangle2D.Double(dataArea.getMinX(), layout.yTearBottom, dataArea.getWidth(),
                                                             Math.max(0.0, dataArea.getMaxY() - layout.yTearBottom));
        final double lowerSplitY = splitAxis.valueToJava2D(splitVal, dataArea, rangeEdge);
        int idx = 0;
        while (idx < m)
        {
            while (idx < m && pts.get(idx)[1] > splitVal + 1.0e-6)
            {
                idx++;
            }
            int runLen = 0;
            boolean anyBelow = false;
            while (idx < m && pts.get(idx)[1] <= splitVal + 1.0e-6)
            {
                final double[] p = pts.get(idx);
                if (p[1] < splitVal - 1.0e-6)
                {
                    anyBelow = true;
                }
                final double loClamped = Math.min(p[1], splitVal);
                final double hiClamped = Math.min(p[2], splitVal);
                xs[runLen] = p[0];
                yTops[runLen] = splitAxis.valueToJava2D(hiClamped, dataArea, rangeEdge);
                yBots[runLen] = splitAxis.valueToJava2D(loClamped, dataArea, rangeEdge);
                runLen++;
                idx++;
            }
            if (runLen >= 2 && anyBelow)
            {
                int s = 0;
                int e = runLen - 1;
                while (s + 1 < e && yBots[s] <= lowerSplitY + 0.01 && yBots[s + 1] <= lowerSplitY + 0.01)
                {
                    s++;
                }
                while (e - 1 > s && yBots[e] <= lowerSplitY + 0.01 && yBots[e - 1] <= lowerSplitY + 0.01)
                {
                    e--;
                }
                renderRibbonRun(g2, lowerClip, xs, yTops, yBots, s, e - s + 1);
            }
        }

        // 2) Upper log-compressed zone runs (where hi >= splitVal and at least one vertex strictly exceeds splitVal)
        final Rectangle2D upperClip = new Rectangle2D.Double(dataArea.getMinX(), layout.yTop, dataArea.getWidth(),
                                                             Math.max(0.0, layout.upperUsableBottom - layout.yTop));
        idx = 0;
        while (idx < m)
        {
            while (idx < m && pts.get(idx)[2] < splitVal - 1.0e-6)
            {
                idx++;
            }
            int runLen = 0;
            boolean anyAbove = false;
            while (idx < m && pts.get(idx)[2] >= splitVal - 1.0e-6)
            {
                final double[] p = pts.get(idx);
                if (p[2] > splitVal + 1.0e-6)
                {
                    anyAbove = true;
                }
                xs[runLen] = p[0];
                yTops[runLen] = (p[2] <= splitVal + 1.0e-6) ? layout.upperUsableBottom
                                                            : splitAxis.valueToJava2D(p[2], dataArea, rangeEdge);
                yBots[runLen] = (p[1] <= splitVal + 1.0e-6) ? layout.upperUsableBottom
                                                            : splitAxis.valueToJava2D(p[1], dataArea, rangeEdge);
                runLen++;
                idx++;
            }
            if (runLen >= 2 && anyAbove)
            {
                int s = 0;
                int e = runLen - 1;
                while (s + 1 < e && yTops[s] >= layout.upperUsableBottom - 0.01 && yTops[s + 1] >= layout.upperUsableBottom - 0.01)
                {
                    s++;
                }
                while (e - 1 > s && yTops[e] >= layout.upperUsableBottom - 0.01 && yTops[e - 1] >= layout.upperUsableBottom - 0.01)
                {
                    e--;
                }
                renderRibbonRun(g2, upperClip, xs, yTops, yBots, s, e - s + 1);
            }
        }
    }

    private static void renderRibbonRun(final Graphics2D g2, final Rectangle2D clipArea, final double[] xs, final double[] yTops,
                                        final double[] yBots, final int start, final int length)
    {
        if (length < 2 || clipArea.getWidth() <= 0.0 || clipArea.getHeight() <= 0.0)
        {
            return;
        }

        final Path2D.Double fillPath = new Path2D.Double();
        final Path2D.Double upperPath = new Path2D.Double();
        final Path2D.Double lowerPath = new Path2D.Double();

        fillPath.moveTo(xs[start], yTops[start]);
        upperPath.moveTo(xs[start], yTops[start]);
        lowerPath.moveTo(xs[start], yBots[start]);
        for (int i = start + 1; i < start + length; i++)
        {
            fillPath.lineTo(xs[i], yTops[i]);
            upperPath.lineTo(xs[i], yTops[i]);
            lowerPath.lineTo(xs[i], yBots[i]);
        }
        for (int i = start + length - 1; i >= start; i--)
        {
            fillPath.lineTo(xs[i], yBots[i]);
        }
        fillPath.closePath();

        final Shape prevClip = g2.getClip();
        final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        final Composite prevComposite = g2.getComposite();
        final Stroke prevStroke = g2.getStroke();
        try
        {
            g2.clip(clipArea);
            g2.setComposite(AlphaComposite.SrcOver);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g2.setPaint(BAND_FILL_COLOR);
            g2.fill(fillPath);

            g2.setPaint(BAND_EDGE_COLOR);
            g2.setStroke(BAND_EDGE_STROKE);
            g2.draw(upperPath);
            g2.draw(lowerPath);
        }
        finally
        {
            g2.setClip(prevClip);
            g2.setComposite(prevComposite);
            g2.setStroke(prevStroke);
            if (prevAa != null)
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
            }
        }
    }

    private void drawDensityField(final Graphics2D g2, final Rectangle2D dataArea, final ValueAxis domainAxis,
                                  final ValueAxis rangeAxis, final RectangleEdge domainEdge, final RectangleEdge rangeEdge,
                                  final TimeSeriesCollection tsDataset, final int series, final TimeSeries ts, final int itemCount)
    {
        final double dataMinX = dataArea.getMinX();
        final double dataW = dataArea.getWidth();

        long totalSamples = 0L;
        for (int i = 0; i < itemCount; i++)
        {
            final TimeSeriesDataItem dataItem = ts.getDataItem(i);
            if (dataItem instanceof IntMinMaxTimeSeriesDataItem intItem)
            {
                totalSamples += intItem.getMinMaxValue().getValueCount();
            }
            else if (dataItem instanceof DoubleMinMaxTimeSeriesDataItem doubleItem)
            {
                totalSamples += doubleItem.getMinMaxValue().getValueCount();
            }
            else if (dataItem.getValue() != null)
            {
                totalSamples += 1L;
            }
        }

        final int bucketBound = computeColumnCount(ts, domainAxis);
        final int volumeBound = Math.clamp((int) (totalSamples / 200L), 24, MAX_NX);
        final int nx = Math.max(4, Math.min(bucketBound, volumeBound));
        final float[][] colCounts = new float[nx][NY];
        final long[] colTotals = new long[nx];

        for (int i = 0; i < itemCount; i++)
        {
            final TimeSeriesDataItem dataItem = ts.getDataItem(i);
            final double xVal = tsDataset.getXValue(series, i);
            final double xJ2D = domainAxis.valueToJava2D(xVal, dataArea, domainEdge);
            if (!Double.isFinite(xJ2D) || xJ2D < dataMinX || xJ2D > dataMinX + dataW)
            {
                continue;
            }

            final int tx = Math.clamp((int) Math.floor(((xJ2D - dataMinX) / dataW) * nx), 0, nx - 1);
            if (dataItem instanceof IntMinMaxTimeSeriesDataItem intItem)
            {
                final IntMinMaxValue mm = intItem.getMinMaxValue();
                SampleCountHistogram.accumulateBucketIntoColumn(mm, rangeAxis, dataArea, rangeEdge, colCounts[tx], NY);
                colTotals[tx] += mm.getValueCount();
            }
            else if (dataItem instanceof DoubleMinMaxTimeSeriesDataItem doubleItem)
            {
                final DoubleMinMaxValue mm = doubleItem.getMinMaxValue();
                DoubleMinMaxValue.accumulateBucketIntoColumn(mm, rangeAxis, dataArea, rangeEdge, colCounts[tx], NY);
                colTotals[tx] += mm.getValueCount();
            }
            else
            {
                final Number val = dataItem.getValue();
                if (val != null)
                {
                    SampleCountHistogram.accumulateValue(val.doubleValue(), 1, rangeAxis, dataArea, rangeEdge, colCounts[tx], NY);
                    colTotals[tx] += 1L;
                }
            }
        }

        // Pass 1: vertical [0.22, 0.56, 0.22] smoothing per populated column
        final double[][] relVert = new double[nx][NY];
        for (int tx = 0; tx < nx; tx++)
        {
            final long colTot = colTotals[tx];
            if (colTot <= 0L)
            {
                continue;
            }

            final float[] counts = colCounts[tx];
            for (int yIdx = 0; yIdx < NY; yIdx++)
            {
                final double wMid = 0.56;
                final double wUp = yIdx > 0 ? 0.22 : 0.0;
                final double wDn = yIdx < NY - 1 ? 0.22 : 0.0;
                final double sm = (wMid * counts[yIdx] +
                                   (yIdx > 0 ? wUp * counts[yIdx - 1] : 0.0) +
                                   (yIdx < NY - 1 ? wDn * counts[yIdx + 1] : 0.0)) / (wMid + wUp + wDn);
                relVert[tx][yIdx] = sm / colTot;
            }
        }

        // Pass 2: horizontal [0.22, 0.56, 0.22] smoothing across populated neighbors + noise-floor subtraction
        // Pre-seed 0-alpha texels with pure DENSITY_RGB (#2563EB, alpha 0) so bilinear upscaling never blends black (#000000) fringes
        final BufferedImage img = new BufferedImage(nx, NY, BufferedImage.TYPE_INT_ARGB);
        for (int tx = 0; tx < nx; tx++)
        {
            for (int yIdx = 0; yIdx < NY; yIdx++)
            {
                img.setRGB(tx, yIdx, DENSITY_RGB);
            }
        }
        boolean hasAnyDensityPixel = false;
        for (int tx = 0; tx < nx; tx++)
        {
            final long colTot = colTotals[tx];
            if (colTot <= 0L)
            {
                continue;
            }

            final double wMid = 0.56;
            final double wLeft = (tx > 0 && colTotals[tx - 1] > 0L) ? 0.22 : 0.0;
            final double wRight = (tx < nx - 1 && colTotals[tx + 1] > 0L) ? 0.22 : 0.0;
            final double wSum = wMid + wLeft + wRight;
            final double relFloor = runtimeMode ? Math.max(0.006, 0.85 / colTot) : 0.01;

            for (int yIdx = 0; yIdx < NY; yIdx++)
            {
                final double relSm = (wMid * relVert[tx][yIdx] +
                                      (wLeft > 0.0 ? wLeft * relVert[tx - 1][yIdx] : 0.0) +
                                      (wRight > 0.0 ? wRight * relVert[tx + 1][yIdx] : 0.0)) / wSum;
                final double relEff = Math.max(0.0, relSm - relFloor);
                if (relEff <= 0.0)
                {
                    continue;
                }

                final double norm = Math.min(1.0, Math.pow(relEff / 0.14, 0.85));
                final int alpha = Math.clamp((int) Math.round(norm * MAX_DENSITY_ALPHA * 255.0), 0, 255);
                if (alpha > 0)
                {
                    img.setRGB(tx, yIdx, (alpha << 24) | DENSITY_RGB);
                    hasAnyDensityPixel = true;
                }
            }
        }

        if (!hasAnyDensityPixel)
        {
            return;
        }

        final Shape prevClip = g2.getClip();
        final Object prevInterp = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        final Composite prevComposite = g2.getComposite();
        try
        {
            if (rangeAxis instanceof ModernSplitRangeAxis splitAxis)
            {
                final ModernSplitRangeAxis.SplitLayout layout = splitAxis.computeLayout(dataArea);
                g2.clip(new Rectangle2D.Double(dataArea.getMinX(), layout.yTearBottom, dataArea.getWidth(),
                                               Math.max(0.0, dataArea.getMaxY() - layout.yTearBottom)));
            }
            else
            {
                g2.clip(dataArea);
            }
            g2.setComposite(AlphaComposite.SrcOver);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(img, (int) Math.floor(dataMinX), (int) Math.floor(dataArea.getMinY()),
                         (int) Math.ceil(dataW), (int) Math.ceil(dataArea.getHeight()), null);
        }
        finally
        {
            g2.setClip(prevClip);
            g2.setComposite(prevComposite);
            if (prevInterp != null)
            {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, prevInterp);
            }
        }
    }

    private static int computeColumnCount(final TimeSeries ts, final ValueAxis domainAxis)
    {
        final int itemCount = ts.getItemCount();
        if (itemCount < 12)
        {
            return Math.max(4, itemCount * 2);
        }

        long minStepMs = Long.MAX_VALUE;
        for (int i = 1; i < itemCount; i++)
        {
            final long delta = ts.getTimePeriod(i).getFirstMillisecond() - ts.getTimePeriod(i - 1).getFirstMillisecond();
            if (delta > 0 && delta < minStepMs)
            {
                minStepMs = delta;
            }
        }
        if (minStepMs == Long.MAX_VALUE)
        {
            minStepMs = 1000L;
        }

        final double domainSpanMs = domainAxis.getUpperBound() - domainAxis.getLowerBound();
        if (domainSpanMs <= 0.0)
        {
            return MAX_NX;
        }

        final double estBuckets = domainSpanMs / Math.max(1.0, (double) minStepMs);
        return Math.clamp((int) Math.round(estBuckets / 12.0), 12, MAX_NX);
    }

    @Override
    public LegendItem getLegendItem(final int datasetIndex, final int series)
    {
        if (!isSeriesVisibleInLegend(series))
        {
            return null;
        }

        final String label = highVolumeDensity ? LEGEND_LABEL_DENSITY : LEGEND_LABEL_IQR;
        final LegendItem item = new LegendItem(label, null, null, null,
                                               new Rectangle2D.Double(-5.0, -4.0, 10.0, 8.0),
                                               LEGEND_FILL, LEGEND_STROKE, LEGEND_OUTLINE);
        final XYPlot plot = getPlot();
        if (plot != null)
        {
            item.setDataset(plot.getDataset(datasetIndex));
        }
        item.setDatasetIndex(datasetIndex);
        item.setSeriesIndex(series);
        return item;
    }

    @Override
    public Range findRangeBounds(final XYDataset dataset)
    {
        if (dataset == null)
        {
            return null;
        }
        return JFreeChartUtils.clampRangeForLogarithmicAxis(DatasetUtils.findRangeBounds(dataset, true), getPlot(), dataset);
    }
}
