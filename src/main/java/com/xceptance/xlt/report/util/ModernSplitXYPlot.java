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
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;

import org.jfree.chart.axis.TickType;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.axis.ValueTick;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYItemRenderer;
import org.jfree.data.xy.XYDataset;

/**
 * {@link XYPlot} companion to {@link ModernSplitRangeAxis} that renders:
 * <ul>
 * <li>a subtle warm-tinted surface wash and dashed horizontal gridlines in the upper log-compressed outlier lane,</li>
 * <li>an organic torn-paper horizontal break cleanly separating the linear lower canvas from the upper lane, and</li>
 * <li>a compact {@code ↑ log} micro-tag inside the upper lane on main runtime plots.</li>
 * </ul>
 */
final class ModernSplitXYPlot extends XYPlot
{
    private static final long serialVersionUID = 1L;

    private static final Color UPPER_ZONE_TINT = new Color(254, 243, 199, 64);

    private static final Color UPPER_GRIDLINE_COLOR = new Color(217, 119, 6, 86);

    private static final Stroke UPPER_GRIDLINE_STROKE = new BasicStroke(0.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0f,
                                                                        new float[]
                                                                            {
                                                                                3.5f, 3.0f
                                                                            },
                                                                        0.0f);

    private static final Color UPPER_MINOR_GRIDLINE_COLOR = new Color(217, 119, 6, 38);

    private static final Stroke UPPER_MINOR_GRIDLINE_STROKE = new BasicStroke(0.55f);

    // Clean white torn-paper gap with a soft neutral drop-shadow beneath the upper lip and delicate edges so the break
    // stays unmistakably clear against the yellow log lane without reading as a dark slate row of scatter dots.
    private static final Color TEAR_RECESS_TOP = new Color(0xF6F7F9);

    private static final Color TEAR_RECESS_BOTTOM = Color.WHITE;

    private static final Color TEAR_LIP_SHADOW_OUTER = new Color(15, 23, 42, 14);

    private static final Color TEAR_LIP_SHADOW_INNER = new Color(15, 23, 42, 22);

    private static final Color TEAR_TOP_EDGE_COLOR = new Color(180, 142, 92, 135);

    private static final Color TEAR_BOT_EDGE_COLOR = new Color(148, 163, 184, 155);

    private static final Stroke TEAR_EDGE_STROKE = new BasicStroke(0.72f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final Stroke TEAR_SHADOW_OUTER_STROKE = new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final Stroke TEAR_SHADOW_INNER_STROKE = new BasicStroke(1.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final Color LOG_TAG_BG = new Color(255, 251, 235, 230);

    private static final Color LOG_TAG_BORDER = new Color(245, 158, 11, 130);

    private static final Color LOG_TAG_TEXT = new Color(0xB45309);

    private static final double TEAR_STEP_PX = 5.4;

    private final boolean sideHistogram;

    ModernSplitXYPlot(final XYDataset dataset, final ValueAxis domainAxis, final ModernSplitRangeAxis rangeAxis,
                      final XYItemRenderer renderer, final boolean sideHistogram)
    {
        super(dataset, domainAxis, rangeAxis, renderer);
        this.sideHistogram = sideHistogram;
    }

    @Override
    public void drawBackground(final Graphics2D g2, final Rectangle2D area)
    {
        super.drawBackground(g2, area);

        if (!(getRangeAxis() instanceof ModernSplitRangeAxis splitAxis) || area == null || area.getWidth() <= 0.0 ||
            area.getHeight() <= 0.0)
        {
            return;
        }

        final ModernSplitRangeAxis.SplitLayout layout = splitAxis.computeLayout(area);
        final double upperH = Math.max(0.0, Math.min(layout.yTearBottom, layout.yTearTop + 2.5) - area.getMinY());
        if (upperH > 0.0)
        {
            final Shape prevClip = g2.getClip();
            try
            {
                g2.clip(area);
                g2.setPaint(UPPER_ZONE_TINT);
                g2.fill(new Rectangle2D.Double(area.getMinX(), area.getMinY(), area.getWidth(), upperH));
            }
            finally
            {
                g2.setClip(prevClip);
            }
        }
    }

    @Override
    protected void drawRangeGridlines(final Graphics2D g2, final Rectangle2D area, final List<ValueTick> ticks)
    {
        if (!isRangeGridlinesVisible() || ticks == null || !(getRangeAxis() instanceof ModernSplitRangeAxis splitAxis))
        {
            super.drawRangeGridlines(g2, area, ticks);
            return;
        }

        final ValueAxis axis = getRangeAxis();
        final double splitVal = splitAxis.getSplitValue();
        final Stroke prevStroke = g2.getStroke();
        try
        {
            for (final ValueTick tick : ticks)
            {
                final double v = tick.getValue();
                final double y = axis.valueToJava2D(v, area, getRangeAxisEdge());
                if (!Double.isFinite(y) || y < area.getMinY() - 0.5 || y > area.getMaxY() + 0.5)
                {
                    continue;
                }

                final boolean isUpper = v > splitVal + 1.0e-6;
                if (isUpper && tick.getTickType() == TickType.MINOR)
                {
                    g2.setPaint(UPPER_MINOR_GRIDLINE_COLOR);
                    g2.setStroke(UPPER_MINOR_GRIDLINE_STROKE);
                }
                else
                {
                    g2.setPaint(isUpper ? UPPER_GRIDLINE_COLOR : getRangeGridlinePaint());
                    g2.setStroke(isUpper ? UPPER_GRIDLINE_STROKE : getRangeGridlineStroke());
                }
                g2.draw(new Line2D.Double(area.getMinX(), y, area.getMaxX(), y));
            }
        }
        finally
        {
            g2.setStroke(prevStroke);
        }
    }

    @Override
    public void drawAnnotations(final Graphics2D g2, final Rectangle2D dataArea, final PlotRenderingInfo info)
    {
        super.drawAnnotations(g2, dataArea, info);

        if (!(getRangeAxis() instanceof ModernSplitRangeAxis splitAxis) || dataArea == null || dataArea.getWidth() <= 0.0 ||
            dataArea.getHeight() <= 0.0)
        {
            return;
        }

        final ModernSplitRangeAxis.SplitLayout layout = splitAxis.computeLayout(dataArea);
        drawPaperTear(g2, dataArea, layout);

        if (!sideHistogram)
        {
            drawUpperLogTag(g2, dataArea, layout);
        }
    }

    private void drawPaperTear(final Graphics2D g2, final Rectangle2D dataArea, final ModernSplitRangeAxis.SplitLayout layout)
    {
        final double minX = dataArea.getMinX() - 0.5;
        final double maxX = dataArea.getMaxX() + 0.5;
        final double width = maxX - minX;
        if (width <= 1.0)
        {
            return;
        }

        final int steps = Math.max(4, (int) Math.ceil(width / TEAR_STEP_PX));
        final double dx = width / steps;
        final double phaseShift = sideHistogram ? 780.0 : 0.0;

        final double tearTopLim = layout.yTearTop - 0.8;
        final double tearBotLim = Math.max(tearTopLim + 3.0, layout.yTearBottom - ModernSplitRangeAxis.LOWER_TOP_CUSHION_PX);
        final double bandH = tearBotLim - tearTopLim;
        final double inset = Math.min(1.3, bandH * 0.16);
        final double topBase = tearTopLim + inset;
        final double botBase = tearBotLim - inset;
        final double minGap = Math.max(2.6, Math.min(bandH - 0.6, (botBase - topBase) * 0.62));

        final double[] xs = new double[steps + 1];
        final double[] topYs = new double[steps + 1];
        final double[] botYs = new double[steps + 1];

        for (int i = 0; i <= steps; i++)
        {
            final double x = (i == steps) ? maxX : minX + i * dx;
            final double gx = phaseShift + i * dx;

            // Gentle shared undulation + subtle paper-fiber teeth so top/bottom read as one softly torn sheet
            final double macro = 0.72 * Math.sin(gx * 0.044) + 0.42 * Math.cos(gx * 0.118 + 1.1);
            final double fiberTop = fiberNoise(i + (sideHistogram ? 193 : 0), 17) * 0.72;
            final double fiberBot = (0.55 * fiberTop) + (fiberNoise(i + (sideHistogram ? 193 : 0), 53) * 0.40);

            double ty = topBase + macro + fiberTop;
            double by = botBase + macro + fiberBot;

            final double tyMax = Math.max(tearTopLim, tearBotLim - minGap);
            ty = Math.clamp(ty, tearTopLim, tyMax);
            final double byMin = Math.min(ty + minGap, tearBotLim);
            by = Math.clamp(by, byMin, tearBotLim);

            xs[i] = x;
            topYs[i] = ty;
            botYs[i] = by;
        }

        final Path2D.Double topPath = new Path2D.Double();
        final Path2D.Double botPath = new Path2D.Double();
        final Path2D.Double shadowOuterPath = new Path2D.Double();
        final Path2D.Double shadowInnerPath = new Path2D.Double();
        final Path2D.Double channelPoly = new Path2D.Double();

        topPath.moveTo(xs[0], topYs[0]);
        botPath.moveTo(xs[0], botYs[0]);
        shadowOuterPath.moveTo(xs[0], topYs[0] + 1.45);
        shadowInnerPath.moveTo(xs[0], topYs[0] + 0.65);
        channelPoly.moveTo(xs[0], topYs[0]);

        for (int i = 1; i <= steps; i++)
        {
            topPath.lineTo(xs[i], topYs[i]);
            botPath.lineTo(xs[i], botYs[i]);
            shadowOuterPath.lineTo(xs[i], topYs[i] + 1.45);
            shadowInnerPath.lineTo(xs[i], topYs[i] + 0.65);
            channelPoly.lineTo(xs[i], topYs[i]);
        }
        for (int i = steps; i >= 0; i--)
        {
            channelPoly.lineTo(xs[i], botYs[i]);
        }
        channelPoly.closePath();

        final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        final Object prevStrokeCtrl = g2.getRenderingHint(RenderingHints.KEY_STROKE_CONTROL);
        final Shape prevClip = g2.getClip();
        final Stroke prevStroke = g2.getStroke();
        try
        {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            // Clean paper-white gap with whisper-warm top recess (masks gridlines / histogram spine across the tear)
            g2.setPaint(new GradientPaint(0.0f, (float) tearTopLim, TEAR_RECESS_TOP, 0.0f, (float) tearBotLim,
                                          TEAR_RECESS_BOTTOM));
            g2.fill(channelPoly);

            // Feather-soft layered warm shadow tucked directly beneath the upper paper lip
            g2.clip(channelPoly);
            g2.setPaint(TEAR_LIP_SHADOW_OUTER);
            g2.setStroke(TEAR_SHADOW_OUTER_STROKE);
            g2.draw(shadowOuterPath);

            g2.setPaint(TEAR_LIP_SHADOW_INNER);
            g2.setStroke(TEAR_SHADOW_INNER_STROKE);
            g2.draw(shadowInnerPath);

            // Whisper-delicate paper edges (warm upper lip matching log lane, cool-light lower lip matching linear canvas)
            g2.setClip(prevClip);
            g2.setStroke(TEAR_EDGE_STROKE);
            g2.setPaint(TEAR_TOP_EDGE_COLOR);
            g2.draw(topPath);
            g2.setPaint(TEAR_BOT_EDGE_COLOR);
            g2.draw(botPath);
        }
        finally
        {
            g2.setClip(prevClip);
            g2.setStroke(prevStroke);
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

    private void drawUpperLogTag(final Graphics2D g2, final Rectangle2D dataArea, final ModernSplitRangeAxis.SplitLayout layout)
    {
        if (layout.upperPx < 18.0 || dataArea.getWidth() < 80.0)
        {
            return;
        }

        final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        final Stroke prevStroke = g2.getStroke();
        final Font prevFont = g2.getFont();
        try
        {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final Font baseFont = getRangeAxis().getTickLabelFont();
            final Font tagFont = (baseFont != null ? baseFont : new Font("SansSerif", Font.PLAIN, 10)).deriveFont(Font.PLAIN, 8.8f);
            g2.setFont(tagFont);

            final String label = "log";
            final FontMetrics fm = g2.getFontMetrics();
            final int padX = 4;
            final int arrowW = 5;
            final int arrowGap = 2;
            final int bw = padX + arrowW + arrowGap + fm.stringWidth(label) + padX;
            final int bh = 12;
            final double bx = dataArea.getMaxX() - 5.0 - bw;
            final double by = layout.yTop + 3.0;
            final RoundRectangle2D pill = new RoundRectangle2D.Double(bx, by, bw, bh, 5.0, 5.0);

            g2.setPaint(LOG_TAG_BG);
            g2.fill(pill);
            g2.setPaint(LOG_TAG_BORDER);
            g2.setStroke(new BasicStroke(0.75f));
            g2.draw(pill);

            // Crisp vector up-arrow (avoids font-glyph fallback on bundled condensed fonts)
            final double ax = bx + padX + arrowW * 0.5;
            final double aTop = by + 3.0;
            final double aBot = by + bh - 3.0;
            final Path2D.Double arrow = new Path2D.Double();
            arrow.moveTo(ax, aBot);
            arrow.lineTo(ax, aTop);
            arrow.moveTo(ax - 2.1, aTop + 2.3);
            arrow.lineTo(ax, aTop);
            arrow.lineTo(ax + 2.1, aTop + 2.3);
            g2.setPaint(LOG_TAG_TEXT);
            g2.setStroke(new BasicStroke(0.95f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(arrow);

            final double ty = by + ((bh - fm.getHeight()) / 2.0) + fm.getAscent();
            g2.drawString(label, (float) (bx + padX + arrowW + arrowGap), (float) ty);
        }
        finally
        {
            g2.setFont(prevFont);
            g2.setStroke(prevStroke);
            if (prevAa != null)
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
            }
        }
    }

    /**
     * Deterministic zero-mean pseudo-random fiber height in {@code [-1, 1]} so paper tear contours look organic yet stay
     * 100% reproducible across chart renders.
     */
    private static double fiberNoise(final int index, final int salt)
    {
        int h = index * 0x27D4EB2D ^ (salt * 0x165667B1);
        h = (h ^ (h >>> 15)) * 0x85EBCA6B;
        h = (h ^ (h >>> 13)) * 0xC2B2AE35;
        h = h ^ (h >>> 16);
        return ((h & 0xFFFF) / 32767.5) - 1.0;
    }
}
