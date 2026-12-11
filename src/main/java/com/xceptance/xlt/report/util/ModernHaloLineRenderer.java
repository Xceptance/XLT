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
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Rectangle2D;

import org.jfree.chart.axis.LogarithmicAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYItemRendererState;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.chart.ui.RectangleEdge;
import org.jfree.data.Range;
import org.jfree.data.xy.XYDataset;

/**
 * Renders a delicate moving average line with a subtle background halo so thin strokes remain readable over dense
 * error hairlines.
 */
final class ModernHaloLineRenderer extends XYLineAndShapeRenderer
{
    private static final long serialVersionUID = 1L;

    private final Color strokePaint;

    private final int strokeAlpha;

    private final Color haloPaint;

    private final Stroke haloStroke;

    ModernHaloLineRenderer(final Color lineColor, final float lineWidth, final Color haloColor, final float haloWidth)
    {
        this(lineColor, lineColor.getAlpha(), lineWidth, haloColor, haloWidth);
    }

    ModernHaloLineRenderer(final Color lineColor, final int strokeAlpha, final float lineWidth, final Color haloColor, final float haloWidth)
    {
        super(true, false);
        setDrawSeriesLineAsPath(true);
        setLegendLine(new Rectangle2D.Double(-6.0, -0.5, 12.0, 1.0));
        setSeriesPaint(0, lineColor);
        setSeriesStroke(0, new BasicStroke(lineWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        this.strokeAlpha = Math.clamp(strokeAlpha, 0, 255);
        this.strokePaint = (this.strokeAlpha == lineColor.getAlpha())
                                                                      ? lineColor
                                                                      : new Color(lineColor.getRed(), lineColor.getGreen(),
                                                                                  lineColor.getBlue(), this.strokeAlpha);
        this.haloPaint = haloColor;
        this.haloStroke = new BasicStroke(haloWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    @Override
    protected void drawPrimaryLineAsPath(final XYItemRendererState state, final Graphics2D g2, final XYPlot plot, final XYDataset dataset,
                                         final int pass, final int series, final int item, final ValueAxis domainAxis,
                                         final ValueAxis rangeAxis, final Rectangle2D dataArea)
    {
        final RectangleEdge xAxisLocation = plot.getDomainAxisEdge();
        final RectangleEdge yAxisLocation = plot.getRangeAxisEdge();

        final double x1 = dataset.getXValue(series, item);
        double y1 = dataset.getYValue(series, item);
        if (rangeAxis instanceof LogarithmicAxis && Double.isFinite(y1) && y1 < JFreeChartUtils.MIN_VALUE_FOR_LOGARITHMIC_AXES)
        {
            y1 = JFreeChartUtils.MIN_VALUE_FOR_LOGARITHMIC_AXES;
        }

        final double transX1 = domainAxis.valueToJava2D(x1, dataArea, xAxisLocation);
        final double transY1 = rangeAxis.valueToJava2D(y1, dataArea, yAxisLocation);

        final State s = (State) state;
        if (Double.isFinite(transX1) && Double.isFinite(transY1))
        {
            final PlotOrientation orientation = plot.getOrientation();
            final float px = (orientation == PlotOrientation.HORIZONTAL) ? (float) transY1 : (float) transX1;
            final float py = (orientation == PlotOrientation.HORIZONTAL) ? (float) transX1 : (float) transY1;

            if (s.isLastPointGood())
            {
                boolean handledCross = false;
                if (orientation == PlotOrientation.VERTICAL && rangeAxis instanceof ModernSplitRangeAxis splitAxis && item > 0)
                {
                    final double splitVal = splitAxis.getSplitValue();
                    final double x0 = dataset.getXValue(series, item - 1);
                    final double y0 = dataset.getYValue(series, item - 1);
                    if (Double.isFinite(x0) && Double.isFinite(y0)
                        && ((y0 <= splitVal && y1 > splitVal) || (y0 > splitVal && y1 <= splitVal)))
                    {
                        final double t = Math.clamp((splitVal - y0) / (y1 - y0), 0.0, 1.0);
                        final float xCross = (float) domainAxis.valueToJava2D(x0 + t * (x1 - x0), dataArea, xAxisLocation);
                        final ModernSplitRangeAxis.SplitLayout layout = splitAxis.computeLayout(dataArea);
                        if (y0 <= splitVal)
                        {
                            s.seriesPath.lineTo(xCross, (float) layout.yTearBottom);
                            s.seriesPath.moveTo(xCross, (float) layout.upperUsableBottom);
                        }
                        else
                        {
                            s.seriesPath.lineTo(xCross, (float) layout.upperUsableBottom);
                            s.seriesPath.moveTo(xCross, (float) layout.yTearBottom);
                        }
                        s.seriesPath.lineTo(px, py);
                        handledCross = true;
                    }
                }
                if (!handledCross)
                {
                    s.seriesPath.lineTo(px, py);
                }
            }
            else
            {
                s.seriesPath.moveTo(px, py);
            }
            s.setLastPointGood(true);
        }
        else
        {
            s.setLastPointGood(false);
        }

        if (item == s.getLastItemIndex())
        {
            drawFirstPassShape(g2, pass, series, item, s.seriesPath);
        }
    }

    @Override
    protected void drawFirstPassShape(final Graphics2D g2, final int pass, final int series, final int item, final Shape shape)
    {
        g2.setPaint(haloPaint);
        g2.setStroke(haloStroke);
        g2.draw(shape);
        Paint paint = strokePaint;
        if (series > 0)
        {
            final Paint itemPaint = getItemPaint(series, item);
            if (itemPaint instanceof Color c && c.getAlpha() != strokeAlpha)
            {
                paint = new Color(c.getRed(), c.getGreen(), c.getBlue(), strokeAlpha);
            }
            else if (itemPaint != null)
            {
                paint = itemPaint;
            }
        }
        g2.setPaint(paint);
        g2.setStroke(getItemStroke(series, item));
        g2.draw(shape);
    }

    @Override
    public Range findRangeBounds(final XYDataset dataset)
    {
        return JFreeChartUtils.clampRangeForLogarithmicAxis(super.findRangeBounds(dataset), getPlot(), dataset);
    }
}
