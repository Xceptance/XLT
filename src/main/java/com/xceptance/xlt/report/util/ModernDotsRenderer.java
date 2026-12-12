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
import java.util.Arrays;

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

    /**
     * Crisp slate tone used for isolated/outlier points ({@code slate-600}, translucent).
     */
    static final Color DOT_COLOR = new Color(71, 85, 105, 212);

    private static final Color LEGEND_DOT_COLOR = new Color(71, 85, 105, 225);

    // Smooth 5-level palette from crowded/overplotted clusters (airy slate-400) to isolated single points
    // (crisp slate-600) so dense bands stay light without forming a heavy wall while lone outliers stay legible
    // even against the pale yellow log lane.
    private static final int CROWDING_LEVELS = 5;

    private static final Color[] CROWDING_COLORS = buildCrowdingColors();

    private static final double[] CROWDING_SIZES = buildCrowdingSizes();

    private static final double CROWDED_DIST_PX = 1.5;

    private static final double ISOLATED_DIST_PX = 8.5;

    private static final double MIN_LOG_VALUE = 1.0e-8;

    private final String legendLabel;

    ModernDotsRenderer(final String legendLabel)
    {
        this.legendLabel = legendLabel;
        setSeriesPaint(0, DOT_COLOR);
    }

    private static Color[] buildCrowdingColors()
    {
        // Level 0 (densely packed): airy slate-400 (152, 166, 186, alpha 108) -> never saturates into a dark wall
        // Level 4 (isolated point): crisp slate-600 (71, 85, 105, alpha 212) -> clear lone outlier pinpoint
        final Color[] colors = new Color[CROWDING_LEVELS];
        for (int i = 0; i < CROWDING_LEVELS; i++)
        {
            final double t = i / (double) (CROWDING_LEVELS - 1);
            final int r = (int) Math.round(152 + t * (71 - 152));
            final int g = (int) Math.round(166 + t * (85 - 166));
            final int b = (int) Math.round(186 + t * (105 - 186));
            final int a = (int) Math.round(108 + t * (212 - 108));
            colors[i] = new Color(r, g, b, a);
        }
        return colors;
    }

    private static double[] buildCrowdingSizes()
    {
        final double[] sizes = new double[CROWDING_LEVELS];
        for (int i = 0; i < CROWDING_LEVELS; i++)
        {
            final double t = i / (double) (CROWDING_LEVELS - 1);
            sizes[i] = 1.18 + t * (1.75 - 1.18);
        }
        return sizes;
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
        final double rawCx = domainAxis.valueToJava2D(x, dataArea, domainEdge);
        if (!Double.isFinite(rawCx) || rawCx < dataArea.getMinX() - 2.0 || rawCx > dataArea.getMaxX() + 2.0)
        {
            return;
        }
        final double cx = Math.clamp(rawCx, dataArea.getMinX(), dataArea.getMaxX());

        final double exactMin = (dataset instanceof IntervalXYDataset intervalDs) ? intervalDs.getStartYValue(series, item) : Double.NaN;
        final double exactMax = (dataset instanceof IntervalXYDataset intervalDs) ? intervalDs.getEndYValue(series, item) : Double.NaN;
        final double[] yValues;
        if (Double.isFinite(exactMin) && Double.isFinite(exactMax) && Math.abs(exactMax - exactMin) <= 1.0e-9)
        {
            yValues = new double[]
                {
                    exactMax
                };
        }
        else if (dataset instanceof MinMaxTimeSeriesCollection mmDs)
        {
            yValues = mmDs.getDisplayValues(series, item);
        }
        else
        {
            final double y = dataset.getYValue(series, item);
            yValues = Double.isFinite(y) ? new double[]
                {
                    y
                } : new double[0];
        }

        if (yValues.length == 0 && !Double.isFinite(exactMin) && !Double.isFinite(exactMax))
        {
            return;
        }

        final boolean logAxis = rangeAxis instanceof LogarithmicAxis;
        final double minY = dataArea.getMinY();
        final double maxY = dataArea.getMaxY();

        // Map all distinct bucket points (clamped to [exactMin, exactMax] so quantization never bleeds outside true extremes)
        final double[] cys = new double[yValues.length + 2];
        int count = 0;
        double cyMinFromValues = Double.POSITIVE_INFINITY;
        double cyMaxFromValues = Double.NEGATIVE_INFINITY;

        for (double rawY : yValues)
        {
            if (!Double.isFinite(rawY))
            {
                continue;
            }
            if (Double.isFinite(exactMin) && rawY < exactMin)
            {
                rawY = exactMin;
            }
            if (Double.isFinite(exactMax) && rawY > exactMax)
            {
                rawY = exactMax;
            }
            final double cy = mapY(rawY, logAxis, rangeAxis, dataArea, rangeEdge);
            if (Double.isFinite(cy) && cy >= minY && cy <= maxY)
            {
                cys[count++] = cy;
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

        if (Double.isFinite(exactMax))
        {
            final double cyExactMax = mapY(exactMax, logAxis, rangeAxis, dataArea, rangeEdge);
            if (Double.isFinite(cyExactMax) && cyExactMax >= minY && cyExactMax <= maxY &&
                (count == 0 || Math.abs(cyExactMax - cyMinFromValues) > 0.85))
            {
                cys[count++] = cyExactMax;
                if (cyExactMax < cyMinFromValues)
                {
                    cyMinFromValues = cyExactMax;
                }
                if (cyExactMax > cyMaxFromValues)
                {
                    cyMaxFromValues = cyExactMax;
                }
            }
        }

        if (Double.isFinite(exactMin) && (!Double.isFinite(exactMax) || Math.abs(exactMin - exactMax) > 1.0e-9))
        {
            final double cyExactMin = mapY(exactMin, logAxis, rangeAxis, dataArea, rangeEdge);
            if (Double.isFinite(cyExactMin) && cyExactMin >= minY && cyExactMin <= maxY &&
                (count == 0 || Math.abs(cyExactMin - cyMaxFromValues) > 0.85))
            {
                cys[count++] = cyExactMin;
            }
        }

        if (count == 0)
        {
            return;
        }
        if (count > 1)
        {
            Arrays.sort(cys, 0, count);
            int unique = 1;
            for (int i = 1; i < count; i++)
            {
                if (Math.abs(cys[i] - cys[unique - 1]) > 1.0e-6)
                {
                    cys[unique++] = cys[i];
                }
            }
            count = unique;
        }

        final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        final Object prevStrokeCtrl = g2.getRenderingHint(RenderingHints.KEY_STROKE_CONTROL);
        try
        {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            final Ellipse2D.Double dot = new Ellipse2D.Double();
            int lastLevel = -1;
            for (int i = 0; i < count; i++)
            {
                final double cy = cys[i];
                double nearestDist = Double.POSITIVE_INFINITY;
                if (i > 0)
                {
                    nearestDist = Math.min(nearestDist, cy - cys[i - 1]);
                }
                if (i + 1 < count)
                {
                    nearestDist = Math.min(nearestDist, cys[i + 1] - cy);
                }

                final int level;
                if (!Double.isFinite(nearestDist) || nearestDist >= ISOLATED_DIST_PX)
                {
                    level = CROWDING_LEVELS - 1;
                }
                else if (nearestDist <= CROWDED_DIST_PX)
                {
                    level = 0;
                }
                else
                {
                    final double t = (nearestDist - CROWDED_DIST_PX) / (ISOLATED_DIST_PX - CROWDED_DIST_PX);
                    level = Math.clamp((int) Math.round(t * (CROWDING_LEVELS - 1)), 0, CROWDING_LEVELS - 1);
                }

                if (level != lastLevel)
                {
                    g2.setPaint(CROWDING_COLORS[level]);
                    lastLevel = level;
                }
                final double size = CROWDING_SIZES[level];
                final double half = size * 0.5;
                dot.setFrame(cx - half, cy - half, size, size);
                g2.fill(dot);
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

    private static double mapY(final double rawY, final boolean logAxis, final ValueAxis rangeAxis, final Rectangle2D dataArea,
                               final RectangleEdge rangeEdge)
    {
        final double clamped = (logAxis && rawY < MIN_LOG_VALUE) ? MIN_LOG_VALUE : rawY;
        return rangeAxis.valueToJava2D(clamped, dataArea, rangeEdge);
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
        return JFreeChartUtils.clampRangeForLogarithmicAxis(DatasetUtils.findRangeBounds(dataset, true), getPlot(), dataset);
    }
}
