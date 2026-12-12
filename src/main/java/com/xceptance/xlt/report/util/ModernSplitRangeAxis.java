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
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.jfree.chart.axis.AxisState;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.NumberTick;
import org.jfree.chart.axis.TickType;
import org.jfree.chart.axis.ValueTick;
import org.jfree.chart.text.TextUtils;
import org.jfree.chart.ui.RectangleEdge;
import org.jfree.chart.ui.TextAnchor;

/**
 * Piecewise range axis for modern runtime charts when extreme outliers would otherwise compress the core distribution:
 * <ul>
 * <li>Lower segment ({@code [0, splitValue]}): linear scale occupying the main body of the plot so trends, percentiles,
 * and density keep faithful proportions.</li>
 * <li>Middle break zone: reserved gap rendered as a torn-paper break across the plot and axis spine.</li>
 * <li>Upper segment ({@code (splitValue, upperMax]}): log-compressed outlier lane that separates spikes even across
 * multiple orders of magnitude without distorting the core below.</li>
 * </ul>
 */
final class ModernSplitRangeAxis extends NumberAxis
{
    private static final long serialVersionUID = 1L;

    static final Color UPPER_ACCENT_COLOR = new Color(0xB45309);

    static final Color UPPER_AXIS_SPINE_COLOR = new Color(217, 119, 6, 195);

    private static final Color UPPER_MINOR_TICK_COLOR = new Color(217, 119, 6, 130);

    private static final Stroke UPPER_MINOR_TICK_STROKE = new BasicStroke(0.75f);

    private static final double TEAR_FRACTION = 0.068;

    private static final double MIN_TEAR_PX = 9.0;

    private static final double MAX_TEAR_PX = 12.0;

    private static final double UPPER_FRACTION = 0.27;

    private static final double MIN_UPPER_PX = 26.0;

    private static final double MAX_UPPER_FRACTION = 0.34;

    private static final double UPPER_BOTTOM_CUSHION_PX = 3.5;

    static final double LOWER_TOP_CUSHION_PX = 2.2;

    private static final double MIN_UPPER_TICK_GAP_PX = 13.5;

    static final double MIN_UPPER_MINOR_GAP_PX = 5.0;

    private static final double MIN_UPPER_MINOR_EDGE_PX = 3.5;

    private static final double[] NICE_STEPS =
        {
            1.0, 2.0, 2.5, 5.0
        };

    private static final double[] UPPER_TIER_2 =
        {
            2.0, 5.0
        };

    private static final double[] UPPER_TIER_3A =
        {
            3.0, 4.0
        };

    private static final double[] UPPER_TIER_3B =
        {
            1.5, 6.0, 8.0
        };

    private static final double[] UPPER_MINOR_TIER_3 =
        {
            3.0, 4.0, 6.0, 7.0, 8.0, 9.0
        };

    private static final double[] UPPER_MINOR_NARROW_EXTRA =
        {
            1.5, 2.5, 1.2
        };

    private final double splitValue;

    private final double upperMax;

    private final double logUpperSpan;

    private final String unitSuffix;

    /**
     * Vertical pixel layout of the split axis for a given {@code dataArea}.
     */
    static final class SplitLayout
    {
        final double yTop;

        final double yTearTop;

        final double yTearBottom;

        final double yBottom;

        final double lowerPx;

        final double tearPx;

        final double upperPx;

        final double upperUsableBottom;

        final double upperUsableHeight;

        private SplitLayout(final double yTop, final double yTearTop, final double yTearBottom, final double yBottom, final double lowerPx,
                            final double tearPx, final double upperPx, final double upperUsableBottom, final double upperUsableHeight)
        {
            this.yTop = yTop;
            this.yTearTop = yTearTop;
            this.yTearBottom = yTearBottom;
            this.yBottom = yBottom;
            this.lowerPx = lowerPx;
            this.tearPx = tearPx;
            this.upperPx = upperPx;
            this.upperUsableBottom = upperUsableBottom;
            this.upperUsableHeight = upperUsableHeight;
        }
    }

    ModernSplitRangeAxis(final String label, final double splitValue, final double upperMax)
    {
        super(label);
        this.splitValue = (Double.isFinite(splitValue) && splitValue >= 1.0) ? splitValue : 1.0;
        this.upperMax = (Double.isFinite(upperMax) && upperMax > this.splitValue * 1.5) ? upperMax : (this.splitValue * 1.5);
        this.logUpperSpan = Math.log(this.upperMax / this.splitValue);
        this.unitSuffix = extractUnitSuffix(label);

        setAutoRange(false);
        setRange(0.0, this.upperMax);
        setStandardTickUnits(NumberAxis.createIntegerTickUnits());
    }

    double getSplitValue()
    {
        return splitValue;
    }

    double getUpperMax()
    {
        return upperMax;
    }

    /**
     * Creates an invisible mirror axis with identical split geometry for the paired right-hand marginal histogram plot.
     */
    ModernSplitRangeAxis createInvisibleMirror()
    {
        final ModernSplitRangeAxis mirror = new ModernSplitRangeAxis(null, splitValue, upperMax);
        mirror.setVisible(false);
        return mirror;
    }

    /**
     * Returns the compact top-right badge label describing the active split boundary and log compression.
     */
    String formatBadgeLabel()
    {
        final NumberFormat nf = NumberFormat.getIntegerInstance(Locale.US);
        final String threshold = nf.format(Math.round(splitValue));
        return unitSuffix.isEmpty() ? ("Split Y \u00B7 log > " + threshold) : ("Split Y \u00B7 log > " + threshold + " " + unitSuffix);
    }

    SplitLayout computeLayout(final Rectangle2D area)
    {
        final double yTop = area.getMinY();
        final double yBottom = area.getMaxY();
        final double h = Math.max(1.0, yBottom - yTop);

        final double tearPx = Math.min(h * 0.20, Math.clamp(h * TEAR_FRACTION, MIN_TEAR_PX, MAX_TEAR_PX));
        final double remaining = Math.max(1.0, h - tearPx);
        final double maxUpper = remaining * MAX_UPPER_FRACTION;
        final double upperPx = Math.min(maxUpper, Math.max(Math.min(MIN_UPPER_PX, maxUpper), remaining * UPPER_FRACTION));
        final double lowerPx = Math.max(1.0, remaining - upperPx);

        final double yTearBottom = yBottom - lowerPx;
        final double yTearTop = yTearBottom - tearPx;
        final double upperUsableBottom = Math.min(yTearTop, Math.max(yTop + 1.0, yTearTop - UPPER_BOTTOM_CUSHION_PX));
        final double upperUsableHeight = Math.max(1.0, upperUsableBottom - yTop);

        return new SplitLayout(yTop, yTearTop, yTearBottom, yBottom, lowerPx, tearPx, upperPx, upperUsableBottom, upperUsableHeight);
    }

    @Override
    protected void autoAdjustRange()
    {
        // Range bounds are fixed explicitly to [0, upperMax]
    }

    @Override
    public double valueToJava2D(final double value, final Rectangle2D area, final RectangleEdge edge)
    {
        if (!RectangleEdge.isLeftOrRight(edge))
        {
            return super.valueToJava2D(value, area, edge);
        }

        final SplitLayout layout = computeLayout(area);
        final double lower = getLowerBound();

        if (value <= splitValue)
        {
            final double span = Math.max(1.0e-9, splitValue - lower);
            final double frac = (value - lower) / span;
            if (isInverted())
            {
                return layout.yTop + frac * layout.lowerPx;
            }
            return layout.yBottom - frac * layout.lowerPx;
        }

        final double logFrac = Math.log(value / splitValue) / logUpperSpan;
        if (isInverted())
        {
            return layout.yBottom - (1.0 - logFrac) * layout.upperUsableHeight;
        }
        return layout.upperUsableBottom - logFrac * layout.upperUsableHeight;
    }

    @Override
    public double java2DToValue(final double java2DValue, final Rectangle2D area, final RectangleEdge edge)
    {
        if (!RectangleEdge.isLeftOrRight(edge))
        {
            return super.java2DToValue(java2DValue, area, edge);
        }

        final SplitLayout layout = computeLayout(area);
        final double lower = getLowerBound();

        if (isInverted())
        {
            if (java2DValue <= layout.yTop + layout.lowerPx)
            {
                final double frac = (java2DValue - layout.yTop) / layout.lowerPx;
                return lower + frac * (splitValue - lower);
            }
            if (java2DValue >= layout.yBottom - layout.upperUsableHeight)
            {
                final double logFrac = 1.0 - ((layout.yBottom - java2DValue) / layout.upperUsableHeight);
                return splitValue * Math.exp(logFrac * logUpperSpan);
            }
            return splitValue;
        }

        if (java2DValue >= layout.yTearBottom)
        {
            final double frac = (layout.yBottom - java2DValue) / layout.lowerPx;
            return lower + frac * (splitValue - lower);
        }
        if (java2DValue <= layout.upperUsableBottom)
        {
            final double logFrac = (layout.upperUsableBottom - java2DValue) / layout.upperUsableHeight;
            return splitValue * Math.exp(logFrac * logUpperSpan);
        }
        return splitValue;
    }

    @Override
    protected List<ValueTick> refreshTicksVertical(final Graphics2D g2, final Rectangle2D dataArea, final RectangleEdge edge)
    {
        final List<ValueTick> ticks = new ArrayList<>();
        final SplitLayout layout = computeLayout(dataArea);
        final NumberFormat nf = NumberFormat.getIntegerInstance(Locale.US);
        final DecimalFormat fracFormat = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US));
        final TextAnchor anchor = (edge == RectangleEdge.LEFT) ? TextAnchor.CENTER_RIGHT : TextAnchor.CENTER_LEFT;

        // 1) Lower linear zone ticks: evenly spaced from 0 up to splitValue inclusive
        final double lowerStep = chooseLowerTickStep(splitValue, layout.lowerPx);
        final int lowerIntervals = Math.max(1, (int) Math.round(splitValue / lowerStep));
        final boolean suppressSplitTickLabel = (layout.yTearBottom - layout.yTop) < MIN_UPPER_TICK_GAP_PX;
        for (int i = 0; i <= lowerIntervals; i++)
        {
            final double v = (i == lowerIntervals) ? splitValue : i * lowerStep;
            final String label = (i == lowerIntervals && suppressSplitTickLabel) ? "" : formatTickLabel(v, nf, fracFormat);
            ticks.add(new NumberTick(TickType.MAJOR, v, label, anchor, anchor, 0.0));
        }

        // 2) Upper log-compressed zone ticks: labeled major ticks plus unlabeled logarithmic minor sublines
        final List<Double> upperMajorValues = chooseUpperTickValues(layout, dataArea, edge);
        final List<Double> upperMinorValues = chooseUpperMinorTickValues(layout, dataArea, edge, upperMajorValues);

        final List<ValueTick> upperTicks = new ArrayList<>(upperMajorValues.size() + upperMinorValues.size());
        for (final double v : upperMajorValues)
        {
            upperTicks.add(new NumberTick(TickType.MAJOR, v, formatTickLabel(v, nf, fracFormat), anchor, anchor, 0.0));
        }
        for (final double v : upperMinorValues)
        {
            upperTicks.add(new NumberTick(TickType.MINOR, v, "", anchor, anchor, 0.0));
        }
        upperTicks.sort(Comparator.comparingDouble(ValueTick::getValue));
        ticks.addAll(upperTicks);

        return ticks;
    }

    private static String formatTickLabel(final double v, final NumberFormat intFormat, final DecimalFormat fracFormat)
    {
        return (Math.abs(v - Math.rint(v)) > 1.0e-6) ? fracFormat.format(v) : intFormat.format(Math.round(v));
    }

    private double chooseLowerTickStep(final double maxLinear, final double lowerPx)
    {
        final int maxIntervals = Math.max(1, (int) Math.floor(lowerPx / 17.5));
        if (maxIntervals <= 1)
        {
            return maxLinear;
        }
        final double minStep = maxLinear / maxIntervals;
        final double exponent = Math.floor(Math.log10(Math.max(1.0, minStep)));
        final double base = Math.pow(10.0, exponent);
        final boolean requireIntegerStep = maxLinear >= 2.0 && Math.abs(maxLinear - Math.rint(maxLinear)) < 1.0e-6;

        // Prefer a clean 1-2-2.5-5 step that evenly divides maxLinear (requiring integer steps for integer splitValue >= 2)
        for (int expOffset = 0; expOffset <= 1; expOffset++)
        {
            final double scale = base * Math.pow(10.0, expOffset);
            for (final double m : NICE_STEPS)
            {
                final double candidate = m * scale;
                if (candidate + 1.0e-9 < minStep || candidate > maxLinear + 1.0e-9)
                {
                    continue;
                }
                if (requireIntegerStep && Math.abs(candidate - Math.rint(candidate)) > 1.0e-6)
                {
                    continue;
                }
                final double ratio = maxLinear / candidate;
                if (Math.abs(ratio - Math.rint(ratio)) < 1.0e-6 && ratio >= 2.0 && ratio <= maxIntervals)
                {
                    return candidate;
                }
            }
        }

        // Fallback: largest clean integer divisor within maxIntervals
        for (int intervals = Math.min(maxIntervals, 5); intervals >= 2; intervals--)
        {
            final double step = maxLinear / intervals;
            if (Math.abs(step - Math.rint(step)) < 1.0e-6)
            {
                return step;
            }
        }
        return requireIntegerStep ? maxLinear : (maxLinear / 2.0);
    }

    private List<Double> chooseUpperTickValues(final SplitLayout layout, final Rectangle2D dataArea, final RectangleEdge edge)
    {
        final List<Double> chosen = new ArrayList<>();
        chosen.add(upperMax);

        final List<Double> chosenYs = new ArrayList<>();
        chosenYs.add(valueToJava2D(upperMax, dataArea, edge));

        // Guard against colliding with the splitValue tick below the tear or the tear lip itself
        final double maxAllowedY = Math.min(layout.yTearBottom - MIN_UPPER_TICK_GAP_PX, layout.yTearTop - 4.0);
        final double minAllowedY = layout.yTop + MIN_UPPER_TICK_GAP_PX;
        if (maxAllowedY <= minAllowedY)
        {
            return chosen;
        }

        final int minDecade = Math.max(0, (int) Math.floor(Math.log10(Math.max(1.0, splitValue))));
        final int maxDecade = Math.min(308, Math.max(minDecade, (int) Math.ceil(Math.log10(Math.max(1.0, upperMax)))));
        final double minVal = splitValue * 1.12;
        final double maxVal = upperMax * 0.90;

        // Tier 1: powers of 10 (100, 1000, 10000, ...)
        addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, new double[]
            {
                1.0
            }, minVal, maxVal), chosen, chosenYs, minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_TICK_GAP_PX, dataArea, edge);

        // Tier 2: 2x and 5x powers of 10
        addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, UPPER_TIER_2, minVal, maxVal), chosen, chosenYs,
                                    minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_TICK_GAP_PX, dataArea, edge);

        // Tier 3A: 3x and 4x powers of 10 (fills wide remaining gaps, e.g. 4,000 between 2,000 and 8,000)
        addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, UPPER_TIER_3A, minVal, maxVal), chosen, chosenYs,
                                    minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_TICK_GAP_PX, dataArea, edge);

        // Tier 3B: remaining clean steps if a wide gap still has room
        addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, UPPER_TIER_3B, minVal, maxVal), chosen, chosenYs,
                                    minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_TICK_GAP_PX, dataArea, edge);

        chosen.sort(Double::compare);
        return chosen;
    }

    private List<Double> chooseUpperMinorTickValues(final SplitLayout layout, final Rectangle2D dataArea, final RectangleEdge edge,
                                                    final List<Double> majorValues)
    {
        final List<Double> minors = new ArrayList<>();
        final double minAllowedY = layout.yTop + MIN_UPPER_MINOR_EDGE_PX;
        final double maxAllowedY = layout.yTearTop - Math.max(MIN_UPPER_MINOR_EDGE_PX, 4.2);
        if (maxAllowedY <= minAllowedY)
        {
            return minors;
        }

        final List<Double> occupiedYs = new ArrayList<>(majorValues.size() + 8);
        for (final double v : majorValues)
        {
            occupiedYs.add(valueToJava2D(v, dataArea, edge));
        }

        final int minDecade = Math.max(0, (int) Math.floor(Math.log10(Math.max(1.0, splitValue))));
        final int maxDecade = Math.min(308, Math.max(minDecade, (int) Math.ceil(Math.log10(Math.max(1.0, upperMax)))));
        final double minVal = splitValue * 1.04;
        final double maxVal = upperMax * 0.97;

        // Prioritize powers of 10, then 2x/5x, then standard log-paper subdivisions (3,4,6,7,8,9),
        // and finally half-steps (1.5, 2.5, 1.2) for narrow sub-decade upper lanes.
        addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, new double[]
            {
                1.0
            }, minVal, maxVal), minors, occupiedYs, minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_MINOR_GAP_PX, dataArea, edge);

        addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, UPPER_TIER_2, minVal, maxVal), minors, occupiedYs,
                                    minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_MINOR_GAP_PX, dataArea, edge);

        addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, UPPER_MINOR_TIER_3, minVal, maxVal), minors, occupiedYs,
                                    minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_MINOR_GAP_PX, dataArea, edge);

        if ((upperMax / splitValue) < 12.0)
        {
            addNonOverlappingCandidates(collectDecadeMultiples(minDecade, maxDecade, UPPER_MINOR_NARROW_EXTRA, minVal, maxVal), minors,
                                        occupiedYs, minAllowedY, maxAllowedY, layout.yTearTop, MIN_UPPER_MINOR_GAP_PX, dataArea, edge);
        }

        minors.sort(Double::compare);
        return minors;
    }

    private static List<Double> collectDecadeMultiples(final int minDecade, final int maxDecade, final double[] multipliers,
                                                       final double minVal, final double maxVal)
    {
        final List<Double> list = new ArrayList<>();
        for (int d = minDecade; d <= maxDecade; d++)
        {
            final double p = Math.pow(10.0, d);
            for (final double m : multipliers)
            {
                final double v = m * p;
                if (v > minVal && v < maxVal)
                {
                    list.add(v);
                }
            }
        }
        return list;
    }

    private void addNonOverlappingCandidates(final List<Double> candidates, final List<Double> chosen, final List<Double> occupiedYs,
                                             final double minAllowedY, final double maxAllowedY, final double bottomBoundY,
                                             final double minGapPx, final Rectangle2D dataArea, final RectangleEdge edge)
    {
        // Prefer candidates that sit farthest from already-occupied lines (and bottom tear lip), bisecting wide gaps first
        candidates.sort((a, b) -> Double.compare(nearestClearance(valueToJava2D(b, dataArea, edge), occupiedYs, bottomBoundY),
                                                 nearestClearance(valueToJava2D(a, dataArea, edge), occupiedYs, bottomBoundY)));
        for (final double v : candidates)
        {
            final double y = valueToJava2D(v, dataArea, edge);
            if (y < minAllowedY || y > maxAllowedY)
            {
                continue;
            }
            boolean clear = true;
            for (final double existingY : occupiedYs)
            {
                if (Math.abs(y - existingY) < minGapPx)
                {
                    clear = false;
                    break;
                }
            }
            if (clear)
            {
                chosen.add(v);
                occupiedYs.add(y);
            }
        }
    }

    private static double nearestClearance(final double y, final List<Double> occupiedYs, final double bottomBoundY)
    {
        double minDist = Math.abs(bottomBoundY - y);
        for (final double existingY : occupiedYs)
        {
            minDist = Math.min(minDist, Math.abs(y - existingY));
        }
        return minDist;
    }

    @Override
    protected void drawAxisLine(final Graphics2D g2, final double cursor, final Rectangle2D dataArea, final RectangleEdge edge)
    {
        if (!RectangleEdge.isLeftOrRight(edge))
        {
            super.drawAxisLine(g2, cursor, dataArea, edge);
            return;
        }

        final SplitLayout layout = computeLayout(dataArea);
        final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        final Stroke prevStroke = g2.getStroke();
        try
        {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Lower linear spine
            g2.setPaint(getAxisLinePaint());
            g2.setStroke(getAxisLineStroke());
            g2.draw(new Line2D.Double(cursor, layout.yBottom, cursor, layout.yTearBottom));

            // Upper log-compressed spine in matching amber-muted accent (clean open gap aligns with the paper tear)
            g2.setPaint(UPPER_AXIS_SPINE_COLOR);
            g2.draw(new Line2D.Double(cursor, Math.max(layout.yTop, layout.yTearTop - 0.8), cursor, layout.yTop));
        }
        finally
        {
            g2.setStroke(prevStroke);
            if (prevAa != null)
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
            }
        }
    }

    @Override
    protected AxisState drawTickMarksAndLabels(final Graphics2D g2, final double cursor, final Rectangle2D plotArea,
                                               final Rectangle2D dataArea, final RectangleEdge edge)
    {
        if (!RectangleEdge.isLeftOrRight(edge))
        {
            return super.drawTickMarksAndLabels(g2, cursor, plotArea, dataArea, edge);
        }

        final AxisState state = new AxisState(cursor);
        if (isAxisLineVisible())
        {
            drawAxisLine(g2, cursor, dataArea, edge);
        }

        @SuppressWarnings("unchecked")
        final List<ValueTick> ticks = refreshTicks(g2, state, dataArea, edge);
        state.setTicks(ticks);

        final Font baseFont = getTickLabelFont();
        final Font upperFont = baseFont.deriveFont(Font.PLAIN);
        final float ol = getTickMarkOutsideLength();
        final float il = getTickMarkInsideLength();
        final float minorOl = Math.max(1.6f, ol * 0.55f);

        for (final ValueTick tick : ticks)
        {
            final boolean isUpper = tick.getValue() > splitValue + 1.0e-6;
            final boolean isMinor = tick.getTickType() == TickType.MINOR;
            final float y = (float) valueToJava2D(tick.getValue(), dataArea, edge);

            if (isTickLabelsVisible() && !isMinor)
            {
                g2.setFont(isUpper ? upperFont : baseFont);
                g2.setPaint(isUpper ? UPPER_ACCENT_COLOR : getTickLabelPaint());
                final float[] anchorPoint = calculateAnchorPoint(tick, cursor, dataArea, edge);
                TextUtils.drawRotatedString(tick.getText(), g2, anchorPoint[0], anchorPoint[1], tick.getTextAnchor(), tick.getAngle(),
                                            tick.getRotationAnchor());
            }

            if (isTickMarksVisible())
            {
                if (isMinor)
                {
                    g2.setPaint(UPPER_MINOR_TICK_COLOR);
                    g2.setStroke(UPPER_MINOR_TICK_STROKE);
                    final Line2D mark = (edge == RectangleEdge.LEFT) ? new Line2D.Double(cursor - minorOl, y, cursor, y)
                                                                     : new Line2D.Double(cursor, y, cursor + minorOl, y);
                    g2.draw(mark);
                }
                else
                {
                    g2.setPaint(isUpper ? UPPER_AXIS_SPINE_COLOR : getTickMarkPaint());
                    g2.setStroke(getTickMarkStroke());
                    final Line2D mark = (edge == RectangleEdge.LEFT) ? new Line2D.Double(cursor - ol, y, cursor + il, y)
                                                                     : new Line2D.Double(cursor - il, y, cursor + ol, y);
                    g2.draw(mark);
                }
            }
        }

        double used = 0.0;
        if (isTickLabelsVisible())
        {
            used += findMaximumTickLabelWidth(ticks, g2, plotArea, isVerticalTickLabels());
            if (edge == RectangleEdge.LEFT)
            {
                state.cursorLeft(used);
            }
            else
            {
                state.cursorRight(used);
            }
        }

        return state;
    }

    private static String extractUnitSuffix(final String axisLabel)
    {
        if (axisLabel == null)
        {
            return "";
        }
        final int open = axisLabel.indexOf('[');
        final int close = axisLabel.indexOf(']', open + 1);
        if (open >= 0 && close > open + 1)
        {
            return axisLabel.substring(open + 1, close).trim();
        }
        return "";
    }
}
