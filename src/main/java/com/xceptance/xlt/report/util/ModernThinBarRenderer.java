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

import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;

import org.jfree.chart.axis.LogarithmicAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.CrosshairState;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.StandardXYBarPainter;
import org.jfree.chart.renderer.xy.XYBarRenderer;
import org.jfree.chart.renderer.xy.XYItemRendererState;
import org.jfree.chart.ui.RectangleEdge;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.xy.IntervalXYDataset;
import org.jfree.data.xy.XYDataset;

/**
 * Renders time-series bars (errors, events, response codes) in modern charts as crisp 1-physical-pixel hairlines
 * snapped to device pixel columns so adjacent multi-second buckets stay visually separate instead of merging into a solid
 * wall. Interval histogram datasets still delegate to standard {@link XYBarRenderer} rendering.
 */
final class ModernThinBarRenderer extends XYBarRenderer
{
    private static final long serialVersionUID = 1L;

    private final double logicalBarWidth;

    ModernThinBarRenderer()
    {
        this(0.0);
    }

    ModernThinBarRenderer(final double logicalBarWidth)
    {
        this.logicalBarWidth = Math.max(0.0, logicalBarWidth);
        setBarPainter(new StandardXYBarPainter());
        setShadowVisible(false);
    }

    @Override
    public void drawItem(final Graphics2D g2, final XYItemRendererState state, final Rectangle2D dataArea, final PlotRenderingInfo info,
                         final XYPlot plot, final ValueAxis domainAxis, final ValueAxis rangeAxis, final XYDataset dataset,
                         final int series, final int item, final CrosshairState crosshairState, final int pass)
    {
        if (!(dataset instanceof TimeSeriesCollection))
        {
            if (getUseYInterval() && dataset instanceof IntervalXYDataset intervalDs)
            {
                final double xSpan = Math.abs(intervalDs.getEndXValue(series, item) - intervalDs.getStartXValue(series, item));
                final double ySpan = Math.abs(intervalDs.getEndYValue(series, item) - intervalDs.getStartYValue(series, item));
                if (!Double.isFinite(xSpan) || !Double.isFinite(ySpan) || xSpan <= 0.0 || ySpan <= 0.0)
                {
                    return;
                }
            }
            else
            {
                final double val = dataset.getYValue(series, item);
                if (!Double.isFinite(val) || Math.abs(val - getBase()) <= 0.0)
                {
                    return;
                }
            }
            super.drawItem(g2, state, dataArea, info, plot, domainAxis, rangeAxis, dataset, series, item, crosshairState, pass);
            return;
        }

        if (!getItemVisible(series, item))
        {
            return;
        }

        final double y = dataset.getYValue(series, item);
        final boolean isLogAxis = rangeAxis instanceof LogarithmicAxis;
        final double baseVal = isLogAxis
                               ? Math.max(JFreeChartUtils.MIN_VALUE_FOR_LOGARITHMIC_AXES, rangeAxis.getLowerBound())
                               : getBase();
        if (!Double.isFinite(y) || y == baseVal || (isLogAxis && y <= 0.0))
        {
            return;
        }

        final double x = dataset.getXValue(series, item);
        final RectangleEdge domainEdge = plot.getDomainAxisEdge();
        final RectangleEdge rangeEdge = plot.getRangeAxisEdge();

        final double cx = domainAxis.valueToJava2D(x, dataArea, domainEdge);
        final double y0 = rangeAxis.valueToJava2D(baseVal, dataArea, rangeEdge);
        final double y1 = rangeAxis.valueToJava2D(y, dataArea, rangeEdge);
        if (!Double.isFinite(cx) || !Double.isFinite(y0) || !Double.isFinite(y1))
        {
            return;
        }

        if (cx < dataArea.getMinX() - 2.0 || cx > dataArea.getMaxX() + 2.0)
        {
            return;
        }

        final double scaleX = Math.max(1.0, Math.abs(g2.getTransform().getScaleX()));
        final double scaleY = Math.max(1.0, Math.abs(g2.getTransform().getScaleY()));
        final double barW = logicalBarWidth > 0.0
                            ? Math.max(1.0 / scaleX, Math.round(logicalBarWidth * scaleX) / scaleX)
                            : (1.0 / scaleX);
        final double minBarH = 1.0 / scaleY;
        final double minBarX = Math.ceil(dataArea.getMinX() * scaleX) / scaleX;
        final double maxBarX = Math.max(minBarX, (Math.floor(dataArea.getMaxX() * scaleX) / scaleX) - barW);
        final double rawX = logicalBarWidth > 0.0 ? (cx - barW / 2.0) : cx;
        final double snappedX = Math.clamp(Math.round(rawX * scaleX) / scaleX, minBarX, maxBarX);

        final double top = Math.max(dataArea.getMinY(), Math.min(y0, y1));
        final double bottom = Math.min(dataArea.getMaxY(), Math.max(y0, y1));
        if (bottom <= dataArea.getMinY() || top >= dataArea.getMaxY())
        {
            return;
        }

        final double height = Math.max(minBarH, bottom - top);
        g2.setPaint(getItemPaint(series, item));
        g2.fill(new Rectangle2D.Double(snappedX, top, barW, height));
    }
}
