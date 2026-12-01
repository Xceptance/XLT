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
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;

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
import org.jfree.data.xy.IntervalXYDataset;
import org.jfree.data.xy.XYDataset;

/**
 * Renders crisp, antialiased circular scatter dots for all recorded bucket values in modern charts, replacing blurry 2D
 * density overlays while remaining sharp at HiDPI scales and compatible with {@link ModernSplitRangeAxis} and
 * {@link LogarithmicAxis}.
 */
final class ModernDotsRenderer extends AbstractXYItemRenderer
{
    private static final long serialVersionUID = 1L;

    static final Color DOT_COLOR = new Color(100, 116, 139, 128);

    private static final Color UPPER_SPLIT_DOT_COLOR = new Color(51, 65, 85, 188);

    private static final Color LEGEND_DOT_COLOR = new Color(71, 85, 105, 225);

    private static final double CORE_DOT_SIZE = 1.7;

    private static final double UPPER_SPLIT_DOT_SIZE = 2.05;

    private static final double MIN_LOG_VALUE = 1.0e-8;

    private final String legendLabel;

    ModernDotsRenderer(final String legendLabel)
    {
        this.legendLabel = legendLabel;
        setSeriesPaint(0, DOT_COLOR);
    }

    @Override
    public void drawItem(final Graphics2D g2, final XYItemRendererState state, final Rectangle2D dataArea, final PlotRenderingInfo info,
                         final XYPlot plot, final ValueAxis domainAxis, final ValueAxis rangeAxis, final XYDataset dataset,
                         final int series, final int item, final CrosshairState crosshairState, final int pass)
    {
        if (pass != 0 || !getItemVisible(series, item))
        {
            return;
        }

        final double x = dataset.getXValue(series, item);
        if (!Double.isFinite(x))
        {
            return;
        }

        final RectangleEdge domainEdge = plot.getDomainAxisEdge();
        final RectangleEdge rangeEdge = plot.getRangeAxisEdge();
        final double cx = domainAxis.valueToJava2D(x, dataArea, domainEdge);
        if (!Double.isFinite(cx) || cx < dataArea.getMinX() || cx > dataArea.getMaxX())
        {
            return;
        }

        final double[] yValues;
        if (dataset instanceof MinMaxTimeSeriesCollection mmDs)
        {
            yValues = mmDs.getValues(series, item);
        }
        else
        {
            final double y = dataset.getYValue(series, item);
            yValues = Double.isFinite(y) ? new double[]
                {
                    y
                } : new double[0];
        }

        final double exactMin = (dataset instanceof IntervalXYDataset intervalDs) ? intervalDs.getStartYValue(series, item) : Double.NaN;
        final double exactMax = (dataset instanceof IntervalXYDataset intervalDs) ? intervalDs.getEndYValue(series, item) : Double.NaN;
        if (yValues.length == 0 && !Double.isFinite(exactMin) && !Double.isFinite(exactMax))
        {
            return;
        }

        final boolean logAxis = rangeAxis instanceof LogarithmicAxis;
        final ModernSplitRangeAxis splitAxis = (rangeAxis instanceof ModernSplitRangeAxis sa) ? sa : null;
        final double minY = dataArea.getMinY();
        final double maxY = dataArea.getMaxY();

        final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        final Object prevStrokeCtrl = g2.getRenderingHint(RenderingHints.KEY_STROKE_CONTROL);
        try
        {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            double cyMinFromValues = Double.POSITIVE_INFINITY;
            double cyMaxFromValues = Double.NEGATIVE_INFINITY;
            boolean drewAny = false;

            for (final double rawY : yValues)
            {
                if (!Double.isFinite(rawY))
                {
                    continue;
                }
                final double cy = drawDot(g2, cx, rawY, logAxis, splitAxis, rangeAxis, dataArea, rangeEdge, minY, maxY);
                if (Double.isFinite(cy))
                {
                    drewAny = true;
                    if (cy < cyMinFromValues)
                    {
                        cyMinFromValues = cy;
                    }
                    if (cy > cyMaxFromValues)
                    {
                        cyMaxFromValues = cy;
                    }
                }
            }

            // Ensure exact bucket max and min are never lost to IntLowPrecisionValueSet quantization on high-range buckets
            if (Double.isFinite(exactMax))
            {
                final double cyExactMax = mapY(exactMax, logAxis, rangeAxis, dataArea, rangeEdge);
                if (Double.isFinite(cyExactMax) && cyExactMax >= minY && cyExactMax <= maxY &&
                    (!drewAny || Math.abs(cyExactMax - cyMinFromValues) > 0.85))
                {
                    fillDot(g2, cx, cyExactMax, exactMax, splitAxis);
                    if (cyExactMax < cyMinFromValues)
                    {
                        cyMinFromValues = cyExactMax;
                    }
                    if (cyExactMax > cyMaxFromValues)
                    {
                        cyMaxFromValues = cyExactMax;
                    }
                    drewAny = true;
                }
            }

            if (Double.isFinite(exactMin) && (!Double.isFinite(exactMax) || Math.abs(exactMin - exactMax) > 1.0e-9))
            {
                final double cyExactMin = mapY(exactMin, logAxis, rangeAxis, dataArea, rangeEdge);
                if (Double.isFinite(cyExactMin) && cyExactMin >= minY && cyExactMin <= maxY &&
                    (!drewAny || Math.abs(cyExactMin - cyMaxFromValues) > 0.85))
                {
                    fillDot(g2, cx, cyExactMin, exactMin, splitAxis);
                }
            }
        }
        finally
        {
            if (prevAa != null)
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
            }
            if (prevStrokeCtrl != null)
            {
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, prevStrokeCtrl);
            }
        }
    }

    private double drawDot(final Graphics2D g2, final double cx, final double rawY, final boolean logAxis,
                           final ModernSplitRangeAxis splitAxis, final ValueAxis rangeAxis, final Rectangle2D dataArea,
                           final RectangleEdge rangeEdge, final double minY, final double maxY)
    {
        final double cy = mapY(rawY, logAxis, rangeAxis, dataArea, rangeEdge);
        if (!Double.isFinite(cy) || cy < minY || cy > maxY)
        {
            return Double.NaN;
        }
        fillDot(g2, cx, cy, rawY, splitAxis);
        return cy;
    }

    private static double mapY(final double rawY, final boolean logAxis, final ValueAxis rangeAxis, final Rectangle2D dataArea,
                               final RectangleEdge rangeEdge)
    {
        final double clamped = (logAxis && rawY < MIN_LOG_VALUE) ? MIN_LOG_VALUE : rawY;
        return rangeAxis.valueToJava2D(clamped, dataArea, rangeEdge);
    }

    private void fillDot(final Graphics2D g2, final double cx, final double cy, final double rawY, final ModernSplitRangeAxis splitAxis)
    {
        final boolean upperSplit = splitAxis != null && rawY > splitAxis.getSplitValue();
        final double size = upperSplit ? UPPER_SPLIT_DOT_SIZE : CORE_DOT_SIZE;
        final double half = size * 0.5;
        g2.setPaint(upperSplit ? UPPER_SPLIT_DOT_COLOR : getSeriesPaint(0));
        g2.fill(new Ellipse2D.Double(cx - half, cy - half, size, size));
    }

    @Override
    public LegendItem getLegendItem(final int datasetIndex, final int series)
    {
        if (!isSeriesVisibleInLegend(series))
        {
            return null;
        }

        final XYPlot plot = getPlot();
        String label = legendLabel;
        if ((label == null || label.isEmpty()) && plot != null)
        {
            final XYDataset ds = plot.getDataset(datasetIndex);
            if (ds != null && series < ds.getSeriesCount() && ds.getSeriesKey(series) != null)
            {
                label = ds.getSeriesKey(series).toString();
            }
        }
        if (label == null || label.isEmpty())
        {
            label = "Values";
        }

        final Shape circle = new Ellipse2D.Double(-2.5, -2.5, 5.0, 5.0);
        final LegendItem item = new LegendItem(label, null, null, null, circle, LEGEND_DOT_COLOR);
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
