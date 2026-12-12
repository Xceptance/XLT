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

import java.awt.geom.Rectangle2D;

import org.jfree.chart.axis.LogarithmicAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.ui.RectangleEdge;
import org.jfree.data.xy.XYIntervalSeries;

/**
 * Compact per-bucket sample frequency tracker used to reconstruct true vertical sample density and accurate pooled
 * moving percentiles in modern charts without storing every raw sample.
 * <p>
 * Keeps exact `(value, count)` pairs for up to {@value #EXACT_CAPACITY} distinct values and automatically promotes to a
 * fixed {@value #BIN_COUNT}-bin sub-octave log-linear histogram for denser buckets so {@link #merge} remains
 * associative in fixed memory.
 */
final class SampleCountHistogram
{
    static final int EXACT_CAPACITY = 8;

    private static final int SUB_SHIFT = 4;

    private static final int SUB_COUNT = 1 << SUB_SHIFT;

    private static final int MAX_OCTAVE = 26;

    static final int BIN_COUNT = 32 + MAX_OCTAVE * SUB_COUNT;

    private static final double MIN_LOG_VALUE = 1.0e-8;

    private static final double[] BIN_LOW = new double[BIN_COUNT];

    private static final double[] BIN_HIGH = new double[BIN_COUNT];

    static
    {
        for (int b = 0; b < BIN_COUNT; b++)
        {
            if (b < 32)
            {
                BIN_LOW[b] = b;
                BIN_HIGH[b] = b + 1.0;
            }
            else
            {
                final int octave = (b - 16) >> SUB_SHIFT;
                final int sub = (b - 16) & (SUB_COUNT - 1);
                BIN_LOW[b] = (double) ((16L + sub) << octave);
                BIN_HIGH[b] = (double) ((17L + sub) << octave);
            }
        }
    }

    private int exactSize;

    private int[] exactValues = new int[EXACT_CAPACITY];

    private int[] exactCounts = new int[EXACT_CAPACITY];

    private int[] binCounts;

    static int encodeBin(final int value)
    {
        if (value <= 0)
        {
            return 0;
        }
        if (value < 32)
        {
            return value;
        }

        final int octave = 27 - Integer.numberOfLeadingZeros(value);
        if (octave > MAX_OCTAVE)
        {
            return BIN_COUNT - 1;
        }

        final int sub = (value >>> octave) & (SUB_COUNT - 1);
        return 16 + (octave << SUB_SHIFT) + sub;
    }

    void add(final int value, final int count)
    {
        if (count <= 0)
        {
            return;
        }

        if (binCounts != null)
        {
            binCounts[encodeBin(value)] += count;
            return;
        }

        int pos = 0;
        while (pos < exactSize)
        {
            if (exactValues[pos] == value)
            {
                exactCounts[pos] += count;
                return;
            }
            if (exactValues[pos] > value)
            {
                break;
            }
            pos++;
        }

        if (exactSize < EXACT_CAPACITY)
        {
            for (int i = exactSize; i > pos; i--)
            {
                exactValues[i] = exactValues[i - 1];
                exactCounts[i] = exactCounts[i - 1];
            }
            exactValues[pos] = value;
            exactCounts[pos] = count;
            exactSize++;
        }
        else
        {
            promoteToBins();
            binCounts[encodeBin(value)] += count;
        }
    }

    void merge(final SampleCountHistogram other)
    {
        if (other == null)
        {
            return;
        }

        if (other.binCounts != null)
        {
            if (binCounts == null)
            {
                promoteToBins();
            }
            for (int i = 0; i < BIN_COUNT; i++)
            {
                binCounts[i] += other.binCounts[i];
            }
        }
        else
        {
            for (int i = 0; i < other.exactSize; i++)
            {
                add(other.exactValues[i], other.exactCounts[i]);
            }
        }
    }

    private void promoteToBins()
    {
        final int[] bins = new int[BIN_COUNT];
        for (int i = 0; i < exactSize; i++)
        {
            bins[encodeBin(exactValues[i])] += exactCounts[i];
        }
        binCounts = bins;
        exactValues = null;
        exactCounts = null;
        exactSize = 0;
    }

    static void adjustConstantPool(final int value, final long countDelta, final long[] pooledBins)
    {
        if (countDelta != 0L)
        {
            pooledBins[encodeBin(value)] += countDelta;
        }
    }

    void adjustPool(final long[] pooledBins, final int sign)
    {
        if (sign == 0)
        {
            return;
        }
        if (binCounts != null)
        {
            for (int b = 0; b < BIN_COUNT; b++)
            {
                final int c = binCounts[b];
                if (c > 0)
                {
                    pooledBins[b] += (long) sign * c;
                }
            }
        }
        else
        {
            for (int i = 0; i < exactSize; i++)
            {
                pooledBins[encodeBin(exactValues[i])] += (long) sign * exactCounts[i];
            }
        }
    }

    double[] getExactValues()
    {
        if (binCounts != null || exactSize <= 0)
        {
            return null;
        }
        final double[] values = new double[exactSize];
        for (int i = 0; i < exactSize; i++)
        {
            values[i] = exactValues[i];
        }
        return values;
    }

    static double pickQuantileFromPool(final long[] pooledBins, final long totalCount, final double quantileFraction, final double fallback)
    {
        return pickQuantileFromPool(pooledBins, totalCount, quantileFraction, fallback, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
    }

    static double pickQuantileFromPool(final long[] pooledBins, final long totalCount, final double quantileFraction, final double fallback,
                                       final double minBound, final double maxBound)
    {
        if (totalCount <= 0L)
        {
            return fallback;
        }
        if (Double.isFinite(minBound) && Double.isFinite(maxBound) && minBound >= maxBound)
        {
            return minBound;
        }

        final double target = totalCount * quantileFraction;
        long acc = 0L;
        double raw = BIN_HIGH[BIN_COUNT - 1] - 1.0;
        for (int b = 0; b < BIN_COUNT; b++)
        {
            final long c = pooledBins[b];
            if (c == 0L)
            {
                continue;
            }
            if (acc + c >= target)
            {
                final double frac = Math.clamp((target - acc) / (double) c, 0.0, 1.0);
                double binLo = BIN_LOW[b];
                double binHi = Math.max(binLo, BIN_HIGH[b] - 1.0);
                if (Double.isFinite(minBound))
                {
                    binLo = Math.max(binLo, minBound);
                }
                if (Double.isFinite(maxBound))
                {
                    binHi = Math.min(binHi, maxBound);
                }
                raw = (binHi <= binLo) ? binLo : (binLo + frac * (binHi - binLo));
                break;
            }
            acc += c;
        }

        if (Double.isFinite(minBound) && raw < minBound)
        {
            raw = minBound;
        }
        if (Double.isFinite(maxBound) && raw > maxBound)
        {
            raw = maxBound;
        }
        return raw;
    }

    static void accumulateBucketIntoColumn(final IntMinMaxValue bucket, final ValueAxis rangeAxis, final Rectangle2D dataArea,
                                           final RectangleEdge edge, final float[] colCounts, final int ny)
    {
        final SampleCountHistogram hist = bucket.getHistogram();
        if (hist == null)
        {
            accumulateValue(bucket.getMinimumValue(), bucket.getValueCount(), rangeAxis, dataArea, edge, colCounts, ny);
            return;
        }

        if (hist.binCounts == null)
        {
            for (int i = 0; i < hist.exactSize; i++)
            {
                accumulateValue(hist.exactValues[i], hist.exactCounts[i], rangeAxis, dataArea, edge, colCounts, ny);
            }
            return;
        }

        final double hPx = dataArea.getHeight();
        if (hPx <= 0.0)
        {
            return;
        }

        final double yMinPx = dataArea.getMinY();
        final boolean logAxis = rangeAxis instanceof LogarithmicAxis;
        final double rangeLower = rangeAxis.getLowerBound();
        final double rangeUpper = (rangeAxis instanceof ModernSplitRangeAxis splitAxis) ? splitAxis.getSplitValue()
                                                                                        : rangeAxis.getUpperBound();

        for (int b = 0; b < BIN_COUNT; b++)
        {
            final int c = hist.binCounts[b];
            if (c <= 0)
            {
                continue;
            }

            final double lo = BIN_LOW[b];
            final double hi = Math.max(lo, BIN_HIGH[b] - 0.001);
            double vLo = lo;
            double vHi = hi;
            if (logAxis)
            {
                if (vLo < MIN_LOG_VALUE)
                {
                    vLo = MIN_LOG_VALUE;
                }
                if (vHi < MIN_LOG_VALUE)
                {
                    vHi = MIN_LOG_VALUE;
                }
            }

            if (vHi < rangeLower || vLo > rangeUpper)
            {
                continue;
            }

            final double fullSpan = Math.max(1.0e-6, vHi - vLo);
            vLo = Math.max(vLo, rangeLower);
            vHi = Math.min(vHi, rangeUpper);
            final double effectiveCount = c * Math.clamp((vHi - vLo) / fullSpan, 0.0, 1.0);
            if (effectiveCount <= 0.0)
            {
                continue;
            }

            final double pyLo = rangeAxis.valueToJava2D(vLo, dataArea, edge);
            final double pyHi = rangeAxis.valueToJava2D(vHi, dataArea, edge);
            if (!Double.isFinite(pyLo) || !Double.isFinite(pyHi))
            {
                continue;
            }

            final int tyTop = Math.clamp((int) Math.floor(((Math.min(pyLo, pyHi) - yMinPx) / hPx) * ny), 0, ny - 1);
            final int tyBot = Math.clamp((int) Math.floor(((Math.max(pyLo, pyHi) - yMinPx) / hPx) * ny), 0, ny - 1);
            final float weight = (float) (effectiveCount / (tyBot - tyTop + 1));
            for (int ty = tyTop; ty <= tyBot; ty++)
            {
                colCounts[ty] += weight;
            }
        }
    }

    static void accumulateValue(final double rawValue, final int count, final ValueAxis rangeAxis, final Rectangle2D dataArea,
                                final RectangleEdge edge, final float[] colCounts, final int ny)
    {
        if (count <= 0)
        {
            return;
        }

        final double hPx = dataArea.getHeight();
        if (hPx <= 0.0)
        {
            return;
        }

        final double v = (rangeAxis instanceof LogarithmicAxis && rawValue < MIN_LOG_VALUE) ? MIN_LOG_VALUE : rawValue;
        final double rangeUpper = (rangeAxis instanceof ModernSplitRangeAxis splitAxis) ? splitAxis.getSplitValue()
                                                                                        : rangeAxis.getUpperBound();
        if (v < rangeAxis.getLowerBound() || v > rangeUpper)
        {
            return;
        }

        final double py = rangeAxis.valueToJava2D(v, dataArea, edge);
        if (!Double.isFinite(py))
        {
            return;
        }

        final int ty = Math.clamp((int) Math.floor(((py - dataArea.getMinY()) / hPx) * ny), 0, ny - 1);
        colCounts[ty] += count;
    }

    /**
     * Counts samples in {@code pooledBins} whose bin midpoint exceeds {@code threshold}.
     */
    static long countAbove(final long[] pooledBins, final double threshold)
    {
        long above = 0L;
        for (int b = 0; b < BIN_COUNT; b++)
        {
            final long c = pooledBins[b];
            if (c <= 0L)
            {
                continue;
            }
            if (b < 32)
            {
                if ((double) b > threshold)
                {
                    above += c;
                }
            }
            else if (BIN_LOW[b] > threshold)
            {
                above += c;
            }
            else if (BIN_HIGH[b] > threshold)
            {
                final double frac = (BIN_HIGH[b] - threshold) / Math.max(1.0e-6, BIN_HIGH[b] - BIN_LOW[b]);
                above += Math.round(c * frac);
            }
        }
        return above;
    }

    /**
     * Projects a pooled global sample distribution onto crisp, non-straddling marginal histogram bins aligned with a
     * {@link ModernSplitRangeAxis}: linear bins over {@code [0, splitValue]} and log-uniform bins over
     * {@code [splitValue, upperMax]}.
     */
    static XYIntervalSeries buildSplitHistogramSeries(final String seriesKey, final long[] pooledBins, final double splitValue,
                                                      final double upperMax)
    {
        final XYIntervalSeries series = new XYIntervalSeries(seriesKey);
        final int lowerBins = 72;
        final int upperBins = 20;
        final double lowerStep = splitValue / lowerBins;
        final double logSpan = Math.log(upperMax / splitValue);

        final double[] lowerCounts = new double[lowerBins];
        final double[] upperCounts = new double[upperBins];

        for (int b = 0; b < BIN_COUNT; b++)
        {
            final long c = pooledBins[b];
            if (c <= 0L)
            {
                continue;
            }

            final double lo = BIN_LOW[b];
            final double hi = BIN_HIGH[b];
            final double span = Math.max(1.0e-6, hi - lo);

            // Lower linear portion [0, splitValue]
            if (lo < splitValue)
            {
                final double segLo = Math.max(0.0, lo);
                final double segHi = Math.min(splitValue, hi);
                if (segHi > segLo)
                {
                    final double segCount = c * ((segHi - segLo) / span);
                    final int first = Math.clamp((int) Math.floor(segLo / lowerStep), 0, lowerBins - 1);
                    final int last = Math.clamp((int) Math.floor(Math.max(segLo, segHi - 1.0e-6) / lowerStep), first, lowerBins - 1);
                    for (int idx = first; idx <= last; idx++)
                    {
                        final double binLo = idx * lowerStep;
                        final double binHi = (idx == lowerBins - 1) ? splitValue : (idx + 1) * lowerStep;
                        final double ov = Math.max(0.0, Math.min(segHi, binHi) - Math.max(segLo, binLo));
                        lowerCounts[idx] += segCount * (ov / (segHi - segLo));
                    }
                }
            }

            // Upper log-uniform portion (splitValue, upperMax]
            if (hi > splitValue)
            {
                final double segLo = Math.max(splitValue, lo);
                final double segHi = Math.min(upperMax, hi);
                if (segHi > segLo)
                {
                    final double segCount = c * ((segHi - segLo) / span);
                    final double fLo = Math.clamp(Math.log(segLo / splitValue) / logSpan, 0.0, 1.0);
                    final double fHi = Math.clamp(Math.log(segHi / splitValue) / logSpan, fLo, 1.0);
                    final int first = Math.clamp((int) Math.floor(fLo * upperBins), 0, upperBins - 1);
                    final int last = Math.clamp((int) Math.floor(Math.max(fLo, fHi - 1.0e-9) * upperBins), first, upperBins - 1);
                    final double share = segCount / (last - first + 1);
                    for (int idx = first; idx <= last; idx++)
                    {
                        upperCounts[idx] += share;
                    }
                }
            }
        }

        for (int i = 0; i < lowerBins; i++)
        {
            if (lowerCounts[i] > 0.0)
            {
                final double y0 = i * lowerStep;
                final double y1 = (i == lowerBins - 1) ? splitValue : (i + 1) * lowerStep;
                series.add(lowerCounts[i], 0.0, lowerCounts[i], (y0 + y1) * 0.5, y0, y1);
            }
        }
        // Small epsilon keeps upper bars strictly above splitValue so valueToJava2D maps both endpoints into the upper lane
        final double eps = Math.max(1.0e-4, splitValue * 1.0e-6);
        for (int i = 0; i < upperBins; i++)
        {
            if (upperCounts[i] > 0.0)
            {
                final double y0 = (i == 0) ? (splitValue + eps) : splitValue * Math.exp((i / (double) upperBins) * logSpan);
                final double y1 = (i == upperBins - 1) ? upperMax : splitValue * Math.exp(((i + 1) / (double) upperBins) * logSpan);
                series.add(upperCounts[i], 0.0, upperCounts[i], (y0 + y1) * 0.5, y0, y1);
            }
        }

        return series;
    }
}
