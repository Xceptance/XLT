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

import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.plot.CrosshairState;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.StandardXYBarPainter;
import org.jfree.chart.renderer.xy.XYBarRenderer;
import org.jfree.chart.renderer.xy.XYItemRendererState;
import org.jfree.data.xy.IntervalXYDataset;
import org.jfree.data.xy.XYDataset;

/**
 * Renders the modern marginal {@code Dist. (√)} histogram bars, suppressing bar outlines on sub-pixel bars (&lt; 1.2 px)
 * so rare outlier bins do not paint dark outlines along the baseline.
 */
final class ModernHistogramBarRenderer extends XYBarRenderer
{
    private static final long serialVersionUID = 1L;

    ModernHistogramBarRenderer()
    {
        setBarPainter(new StandardXYBarPainter());
        setShadowVisible(false);
        setUseYInterval(true);
    }

    @Override
    public void drawItem(final Graphics2D g2, final XYItemRendererState state, final Rectangle2D dataArea, final PlotRenderingInfo info,
                         final XYPlot plot, final ValueAxis domainAxis, final ValueAxis rangeAxis, final XYDataset dataset,
                         final int series, final int item, final CrosshairState crosshairState, final int pass)
    {
        if (!getItemVisible(series, item))
        {
            return;
        }

        if (dataset instanceof IntervalXYDataset intervalDs)
        {
            final double x0 = intervalDs.getStartXValue(series, item);
            final double x1 = intervalDs.getEndXValue(series, item);
            if (!Double.isFinite(x0) || !Double.isFinite(x1) || Math.abs(x1 - x0) <= 0.0)
            {
                return;
            }
            final double px0 = domainAxis.valueToJava2D(x0, dataArea, plot.getDomainAxisEdge());
            final double px1 = domainAxis.valueToJava2D(x1, dataArea, plot.getDomainAxisEdge());
            final double barLenPx = Math.abs(px1 - px0);

            if (barLenPx < 1.2)
            {
                final double y0 = intervalDs.getStartYValue(series, item);
                final double y1 = intervalDs.getEndYValue(series, item);
                final double py0 = rangeAxis.valueToJava2D(y0, dataArea, plot.getRangeAxisEdge());
                final double py1 = rangeAxis.valueToJava2D(y1, dataArea, plot.getRangeAxisEdge());
                if (Double.isFinite(px0) && Double.isFinite(px1) && Double.isFinite(py0) && Double.isFinite(py1))
                {
                    final double left = Math.min(px0, px1);
                    final double top = Math.min(py0, py1);
                    final double h = Math.max(0.8, Math.abs(py1 - py0));
                    g2.setPaint(getItemPaint(series, item));
                    g2.fill(new Rectangle2D.Double(left, top, Math.max(0.8, barLenPx), h));
                }
                return;
            }
        }

        super.drawItem(g2, state, dataArea, info, plot, domainAxis, rangeAxis, dataset, series, item, crosshairState, pass);
    }
}
