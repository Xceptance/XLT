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
 * Renders a smooth, noise-floored 2D sample density field ({@code Time x Value}) using bilinear interpolation so the
 * core distribution is legible without overplotting or creating an artificial band beneath higher percentiles.
 * On runtime plots, also draws a subtle lower minimum-floor envelope.
 */
final class ModernDensityRenderer extends AbstractXYItemRenderer
{
    private static final long serialVersionUID = 1L;

    private static final int MAX_NX = 95;

    private static final int NY = 84;

    private static final int DENSITY_RGB = 0x2563EB;

    private static final double MAX_DENSITY_ALPHA = 0.38;

    private static final double MIN_LOG_VALUE = 1.0e-8;

    private static final Color FLOOR_LINE_COLOR = new Color(100, 116, 139, 71);

    private static final Stroke FLOOR_LINE_STROKE = new BasicStroke(0.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final Color LEGEND_FILL = new Color(37, 99, 235, 90);

    private static final Color LEGEND_OUTLINE = new Color(37, 99, 235, 155);

    private static final Stroke LEGEND_STROKE = new BasicStroke(0.8f);

    private final boolean runtimeMode;

    private static final class State extends XYItemRendererState
    {
        private boolean rendered;

        private State(final PlotRenderingInfo info)
        {
            super(info);
        }
    }

    ModernDensityRenderer(final boolean runtimeMode)
    {
        this.runtimeMode = runtimeMode;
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
        final double dataMinX = dataArea.getMinX();
        final double dataW = dataArea.getWidth();

        final int nx = computeColumnCount(ts, domainAxis);
        final float[][] colCounts = new float[nx][NY];
        final long[] colTotals = new long[nx];

        for (int i = 0; i < itemCount; i++)
        {
            final TimeSeriesDataItem dataItem = ts.getDataItem(i);
            final double xVal = dataItem.getPeriod().getMiddleMillisecond();
            final double xJ2D = domainAxis.valueToJava2D(xVal, dataArea, domainEdge);
            if (!Double.isFinite(xJ2D))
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

        final BufferedImage img = new BufferedImage(nx, NY, BufferedImage.TYPE_INT_ARGB);
        boolean hasAnyDensityPixel = false;
        for (int tx = 0; tx < nx; tx++)
        {
            final long colTot = colTotals[tx];
            if (colTot <= 0L)
            {
                continue;
            }

            final double relFloor = runtimeMode ? Math.max(0.006, 0.85 / colTot) : 0.01;
            final float[] counts = colCounts[tx];
            for (int yIdx = 0; yIdx < NY; yIdx++)
            {
                final double wMid = 0.56;
                final double wUp = yIdx > 0 ? 0.22 : 0.0;
                final double wDn = yIdx < NY - 1 ? 0.22 : 0.0;
                final double sm = (wMid * counts[yIdx] +
                                   (yIdx > 0 ? wUp * counts[yIdx - 1] : 0.0) +
                                   (yIdx < NY - 1 ? wDn * counts[yIdx + 1] : 0.0)) / (wMid + wUp + wDn);

                final double relEff = Math.max(0.0, (sm / colTot) - relFloor);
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

        final Shape prevClip = g2.getClip();
        final Object prevInterp = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        final Composite prevComposite = g2.getComposite();
        final Stroke prevStroke = g2.getStroke();
        try
        {
            g2.clip(dataArea);

            if (hasAnyDensityPixel)
            {
                g2.setComposite(AlphaComposite.SrcOver);
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.drawImage(img, (int) Math.floor(dataMinX), (int) Math.floor(dataArea.getMinY()),
                             (int) Math.ceil(dataW), (int) Math.ceil(dataArea.getHeight()), null);
            }

            if (runtimeMode && itemCount >= 2 && dataset instanceof MinMaxTimeSeriesCollection mmDataset)
            {
                drawFloorEnvelope(g2, dataArea, domainAxis, rangeAxis, domainEdge, rangeEdge, mmDataset, series, itemCount);
            }
        }
        finally
        {
            g2.setClip(prevClip);
            g2.setComposite(prevComposite);
            g2.setStroke(prevStroke);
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

    private static void drawFloorEnvelope(final Graphics2D g2, final Rectangle2D dataArea, final ValueAxis domainAxis,
                                          final ValueAxis rangeAxis, final RectangleEdge domainEdge, final RectangleEdge rangeEdge,
                                          final MinMaxTimeSeriesCollection dataset, final int series, final int itemCount)
    {
        final double[] mins = new double[itemCount];
        for (int i = 0; i < itemCount; i++)
        {
            mins[i] = dataset.getStartYValue(series, i);
        }

        final double[] minRaw = new double[itemCount];
        for (int k = 0; k < itemCount; k++)
        {
            double loMin = Double.POSITIVE_INFINITY;
            for (int rLim = 6; rLim <= 28; rLim += 11)
            {
                final int loIdx = Math.max(0, k - rLim);
                final int hiIdx = Math.min(itemCount - 1, k + rLim);
                for (int d = loIdx; d <= hiIdx; d++)
                {
                    if (Double.isFinite(mins[d]) && mins[d] < loMin)
                    {
                        loMin = mins[d];
                    }
                }
                if (loMin < Double.POSITIVE_INFINITY)
                {
                    break;
                }
            }
            minRaw[k] = loMin < Double.POSITIVE_INFINITY ? loMin : 0.0;
        }

        final boolean logAxis = rangeAxis instanceof LogarithmicAxis;
        final Path2D path = new Path2D.Double();
        boolean started = false;

        for (int m = 0; m < itemCount; m++)
        {
            double sum = 0.0;
            int cnt = 0;
            for (int d = Math.max(0, m - 2); d <= Math.min(itemCount - 1, m + 2); d++)
            {
                sum += minRaw[d];
                cnt++;
            }
            double smoothed = sum / Math.max(1, cnt);
            double env = Double.isFinite(mins[m]) ? Math.min(smoothed, mins[m]) : smoothed;
            if (logAxis && env < MIN_LOG_VALUE)
            {
                env = MIN_LOG_VALUE;
            }

            final double x = domainAxis.valueToJava2D(dataset.getXValue(series, m), dataArea, domainEdge);
            final double y = rangeAxis.valueToJava2D(env, dataArea, rangeEdge);
            if (!Double.isFinite(x) || !Double.isFinite(y))
            {
                continue;
            }

            if (!started)
            {
                path.moveTo(x, y);
                started = true;
            }
            else
            {
                path.lineTo(x, y);
            }
        }

        if (started)
        {
            g2.setPaint(FLOOR_LINE_COLOR);
            g2.setStroke(FLOOR_LINE_STROKE);
            g2.draw(path);
        }
    }

    @Override
    public LegendItem getLegendItem(final int datasetIndex, final int series)
    {
        if (!isSeriesVisibleInLegend(series))
        {
            return null;
        }

        final LegendItem item = new LegendItem("Density", null, null, null,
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
        final Range range = DatasetUtils.findRangeBounds(dataset, true);
        if (range != null && getPlot() != null && getPlot().getRangeAxis() instanceof LogarithmicAxis && range.getLowerBound() <= 0.0)
        {
            return new Range(MIN_LOG_VALUE, Math.max(MIN_LOG_VALUE, range.getUpperBound()));
        }
        return range;
    }
}
