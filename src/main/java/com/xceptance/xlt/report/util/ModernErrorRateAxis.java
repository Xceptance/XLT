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

import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.NumberTickUnit;

/**
 * Secondary right-hand error-rate axis displaying compact {@code 0/m} and top-rate ticks without being overwritten by
 * standard theme defaults.
 */
final class ModernErrorRateAxis extends NumberAxis
{
    private static final long serialVersionUID = 1L;

    ModernErrorRateAxis(final double topTick, final Color paint, final Font font)
    {
        super(null);
        final double clampedTop = Math.max(1.0, topTick);
        setRange(0.0, clampedTop * 1.15);
        setAutoRangeIncludesZero(true);
        setTickUnit(new NumberTickUnit(clampedTop));
        setNumberFormatOverride(new NumberFormat()
        {
            private static final long serialVersionUID = 1L;

            @Override
            public StringBuffer format(final double number, final StringBuffer toAppendTo, final FieldPosition pos)
            {
                return toAppendTo.append(Math.round(number)).append("/m");
            }

            @Override
            public StringBuffer format(final long number, final StringBuffer toAppendTo, final FieldPosition pos)
            {
                return toAppendTo.append(number).append("/m");
            }

            @Override
            public Number parse(final String source, final ParsePosition parsePosition)
            {
                return null;
            }
        });
        setTickLabelPaint(paint);
        setTickLabelFont(font);
        setAxisLinePaint(new Color(0x94A3B8));
        setTickMarkPaint(new Color(0x94A3B8));
    }
}
