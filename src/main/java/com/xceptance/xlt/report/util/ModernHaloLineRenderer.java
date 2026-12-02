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
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Rectangle2D;

import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;

/**
 * Renders a delicate moving average line with a subtle background halo so thin strokes remain readable over dense
 * error hairlines.
 */
final class ModernHaloLineRenderer extends XYLineAndShapeRenderer
{
    private static final long serialVersionUID = 1L;

    private final Color strokePaint;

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
        this.strokePaint = (strokeAlpha == lineColor.getAlpha())
                                                                 ? lineColor
                                                                 : new Color(lineColor.getRed(), lineColor.getGreen(), lineColor.getBlue(),
                                                                             Math.clamp(strokeAlpha, 0, 255));
        this.haloPaint = haloColor;
        this.haloStroke = new BasicStroke(haloWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    @Override
    protected void drawFirstPassShape(final Graphics2D g2, final int pass, final int series, final int item, final Shape shape)
    {
        g2.setPaint(haloPaint);
        g2.setStroke(haloStroke);
        g2.draw(shape);
        g2.setPaint(strokePaint);
        g2.setStroke(getItemStroke(series, item));
        g2.draw(shape);
    }
}
