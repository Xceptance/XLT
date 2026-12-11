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
import java.awt.Font;
import java.text.FieldPosition;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.Locale;

import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.NumberTickUnit;

/**
 * Secondary right-hand cumulative error-total axis displaying compact {@code 0} and exact total-error ticks without
 * being overwritten by standard theme defaults.
 */
final class ModernErrorRateAxis extends NumberAxis
{
    private static final long serialVersionUID = 1L;

    static final double HEADROOM_FACTOR = 1.15;

    ModernErrorRateAxis(final double totalCount, final Color paint, final Font font)
    {
        super("Total");
        final double clampedTop = Math.max(1.0, Math.rint(totalCount));
        setRange(0.0, clampedTop * HEADROOM_FACTOR);
        setAutoRangeIncludesZero(true);
        setTickUnit(new NumberTickUnit(clampedTop));
        setNumberFormatOverride(new NumberFormat()
        {
            private static final long serialVersionUID = 1L;

            @Override
            public StringBuffer format(final double number, final StringBuffer toAppendTo, final FieldPosition pos)
            {
                return toAppendTo.append(formatTotalCount(Math.round(number)));
            }

            @Override
            public StringBuffer format(final long number, final StringBuffer toAppendTo, final FieldPosition pos)
            {
                return toAppendTo.append(formatTotalCount(number));
            }

            @Override
            public Number parse(final String source, final ParsePosition parsePosition)
            {
                return null;
            }
        });
        setLabelFont(font.deriveFont(10.5f));
        setLabelPaint(paint);
        setTickLabelPaint(paint);
        setTickLabelFont(font);
        setAxisLinePaint(new Color(0x94A3B8));
        setTickMarkPaint(new Color(0x94A3B8));
    }

    static String formatTotalCount(final long count)
    {
        if (count >= 1_000_000L)
        {
            return String.format(Locale.US, "%.1fM", count / 1_000_000.0);
        }
        return NumberFormat.getIntegerInstance(Locale.US).format(count);
    }
}
