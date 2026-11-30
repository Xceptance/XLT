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
 * Renders crisp, needle-free extreme dots in modern charts:
 * <ul>
 * <li>On runtime plots: draws a slate circle for buckets whose exact maximum exceeds the active moving percentile
 * threshold, and for buckets whose exact minimum drops below Tukey's lower fence (genuine fast outliers without false
 * bottom stubble).</li>
 * <li>On non-runtime plots (e.g. Concurrent Users, Requests/s, Bytes/s): draws slate min and max boundary dots without
 * vertical stems.</li>
 * </ul>
 */
final class ModernOutliersRenderer extends AbstractXYItemRenderer
{
    private static final long serialVersionUID = 1L;

    static final Color OUTLIER_DOT_COLOR = new Color(51, 65, 85, 176);

    private static final Color UPPER_OUTLIER_DOT_COLOR = new Color(30, 41, 59, 196);

    private static final Color NON_RUNTIME_DOT_COLOR = new Color(51, 65, 85, 152);

    private static final Color LEGEND_DOT_COLOR = new Color(51, 65, 85, 225);

    private static final double MIN_LOG_VALUE = 1.0e-8;

    private final boolean runtimeMode;

    private final double[] upperThresholds;

    private final double[] lowerThresholds;

    private final String legendLabel;

    ModernOutliersRenderer(final boolean runtimeMode, final double[] upperThresholds, final double[] lowerThresholds,
                           final String legendLabel)
    {
        this.runtimeMode = runtimeMode;
        this.upperThresholds = upperThresholds;
        this.lowerThresholds = lowerThresholds;
        this.legendLabel = legendLabel;
        setSeriesPaint(0, runtimeMode ? OUTLIER_DOT_COLOR : NON_RUNTIME_DOT_COLOR);
    }

    double[] getUpperThresholds()
    {
        return upperThresholds;
    }

    double[] getLowerThresholds()
    {
        return lowerThresholds;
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
        final double yMax = (dataset instanceof IntervalXYDataset intervalDs) ? intervalDs.getEndYValue(series, item)
                                                                             : dataset.getYValue(series, item);
        if (!Double.isFinite(x) || !Double.isFinite(yMax))
        {
            return;
        }

        final double yMin = (dataset instanceof IntervalXYDataset intervalDs) ? intervalDs.getStartYValue(series, item) : Double.NaN;

        final boolean drawMax;
        final boolean drawMin;
        if (runtimeMode)
        {
            drawMax = upperThresholds != null && item < upperThresholds.length && yMax > upperThresholds[item];
            drawMin = lowerThresholds != null && item < lowerThresholds.length && Double.isFinite(yMin) && yMin < lowerThresholds[item];
            if (!drawMax && !drawMin)
            {
                return;
            }
        }
        else
        {
            drawMax = true;
            drawMin = Double.isFinite(yMin);
        }

        final RectangleEdge domainEdge = plot.getDomainAxisEdge();
        final RectangleEdge rangeEdge = plot.getRangeAxisEdge();
        final boolean logAxis = rangeAxis instanceof LogarithmicAxis;

        final double cx = domainAxis.valueToJava2D(x, dataArea, domainEdge);
        if (!Double.isFinite(cx) || cx < dataArea.getMinX() || cx > dataArea.getMaxX())
        {
            return;
        }

        final double dotSize = runtimeMode ? 2.25 : 2.0;
        final double half = dotSize / 2.0;
        final ModernSplitRangeAxis splitAxis = (rangeAxis instanceof ModernSplitRangeAxis sa) ? sa : null;

        final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        final Object prevStrokeCtrl = g2.getRenderingHint(RenderingHints.KEY_STROKE_CONTROL);
        try
        {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.setPaint(getItemPaint(series, item));

            double cyMax = Double.NaN;
            if (drawMax)
            {
                final double clampedMax = (logAxis && yMax < MIN_LOG_VALUE) ? MIN_LOG_VALUE : yMax;
                cyMax = rangeAxis.valueToJava2D(clampedMax, dataArea, rangeEdge);
                if (Double.isFinite(cyMax) && cyMax >= dataArea.getMinY() && cyMax <= dataArea.getMaxY())
                {
                    if (runtimeMode && splitAxis != null && yMax > splitAxis.getSplitValue())
                    {
                        final double upperSize = 2.35;
                        final double upperHalf = upperSize / 2.0;
                        g2.setPaint(UPPER_OUTLIER_DOT_COLOR);
                        g2.fill(new Ellipse2D.Double(cx - upperHalf, cyMax - upperHalf, upperSize, upperSize));
                        g2.setPaint(getItemPaint(series, item));
                    }
                    else
                    {
                        g2.fill(new Ellipse2D.Double(cx - half, cyMax - half, dotSize, dotSize));
                    }
                }
            }

            if (drawMin)
            {
                final double clampedMin = (logAxis && yMin < MIN_LOG_VALUE) ? MIN_LOG_VALUE : yMin;
                final double cyMin = rangeAxis.valueToJava2D(clampedMin, dataArea, rangeEdge);
                if (Double.isFinite(cyMin) && cyMin >= dataArea.getMinY() && cyMin <= dataArea.getMaxY() &&
                    (!drawMax || !Double.isFinite(cyMax) || Math.abs(cyMin - cyMax) > 1.0))
                {
                    g2.fill(new Ellipse2D.Double(cx - half, cyMin - half, dotSize, dotSize));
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

    @Override
    public LegendItem getLegendItem(final int datasetIndex, final int series)
    {
        if (!isSeriesVisibleInLegend(series))
        {
            return null;
        }

        final Shape circle = new Ellipse2D.Double(-2.5, -2.5, 5.0, 5.0);
        final LegendItem item = new LegendItem(legendLabel, null, null, null, circle, LEGEND_DOT_COLOR);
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
