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

/**
 * A {@link DoubleMinMaxValue} stores the minimum/maximum/sum/count of all the sample values added, but can also
 * reproduce a rough approximation of the distinct values added.
 * 
 * @see IntMinMaxValue
 * @author Hartmut Arlt (Xceptance Software Technologies GmbH)
 */
public class DoubleMinMaxValue
{
    private double accumulatedValue;

    private double maximum;

    private double minimum;

    private int valueCount;

    /**
     * Holds an approximation of the distinct values added to this min-max value.
     */
    private final DoubleLowPrecisionValueSet valueSet = new DoubleLowPrecisionValueSet();

    private int exactSize;

    private double[] exactValues;

    private int[] exactCounts;

    /**
     * Constructor.
     * 
     * @param value
     *            the first value to add
     */
    public DoubleMinMaxValue(final double value)
    {
        this.accumulatedValue = value;
        this.maximum = value;
        this.minimum = value;
        this.valueCount = 1;

        valueSet.addValue(value);
    }

    private DoubleMinMaxValue(final double minimum, final double maximum, final double accumulatedValue, final int valueCount,
                              final double[] scaledDisplayValues)
    {
        this.minimum = minimum;
        this.maximum = maximum;
        this.accumulatedValue = accumulatedValue;
        this.valueCount = valueCount;

        if (scaledDisplayValues != null && scaledDisplayValues.length > 0)
        {
            for (final double v : scaledDisplayValues)
            {
                valueSet.addValue(v);
            }
            if (Double.compare(minimum, maximum) != 0)
            {
                this.exactValues = scaledDisplayValues;
                this.exactSize = scaledDisplayValues.length;
            }
        }
    }

    /**
     * Creates a scaled {@link DoubleMinMaxValue} from an {@link IntMinMaxValue} by dividing all values by the given
     * positive divisor while preserving exact display dot positions and bucket average.
     */
    static DoubleMinMaxValue scaledFrom(final IntMinMaxValue src, final double divisor)
    {
        final double[] srcDisplay = src.getDisplayValues();
        final double[] scaledDisplay = new double[srcDisplay.length];
        for (int i = 0; i < srcDisplay.length; i++)
        {
            scaledDisplay[i] = srcDisplay[i] / divisor;
        }
        return new DoubleMinMaxValue(src.getMinimumValue() / divisor, src.getMaximumValue() / divisor,
                                     src.getAccumulatedValue() / divisor, src.getValueCount(), scaledDisplay);
    }

    /**
     * @return the accumulatedValue
     */
    public double getAccumulatedValue()
    {
        return accumulatedValue;
    }

    /**
     * @return the average value
     */
    public double getAverageValue()
    {
        return accumulatedValue / valueCount;
    }

    /**
     * @return the maximum
     */
    public double getMaximumValue()
    {
        return maximum;
    }

    /**
     * @return the minimum
     */
    public double getMinimumValue()
    {
        return minimum;
    }

    /**
     * @return the average value
     */
    public double getValue()
    {
        return getAverageValue();
    }

    /**
     * Returns an approximation of the distinct values added to this min-max value.
     * 
     * @return the values
     */
    public double[] getValues()
    {
        return valueSet.getValues();
    }

    /**
     * Returns exact distinct sample values when available (constant or &lt;= {@link SampleCountHistogram#EXACT_CAPACITY}
     * distinct samples), falling back to quantized values clamped and anchored to {@code [minimum, maximum]}.
     */
    double[] getDisplayValues()
    {
        if (valueCount <= 0)
        {
            return new double[0];
        }
        if (exactSize == 0 || Double.compare(minimum, maximum) == 0)
        {
            return new double[]
                {
                    minimum
                };
        }
        if (exactSize > 0)
        {
            final double[] exact = new double[exactSize];
            System.arraycopy(exactValues, 0, exact, 0, exactSize);
            return exact;
        }
        return IntMinMaxValue.refineQuantizedExtremes(valueSet.getValues(), minimum, maximum);
    }

    /**
     * @return the valueCount
     */
    public int getValueCount()
    {
        return valueCount;
    }

    /**
     * @param item
     */
    DoubleMinMaxValue merge(final DoubleMinMaxValue item)
    {
        if (item != null)
        {
            mergeExactDistribution(item);

            maximum = Math.max(maximum, item.maximum);
            minimum = Math.min(minimum, item.minimum);
            accumulatedValue += item.accumulatedValue;
            valueCount += item.valueCount;

            valueSet.merge(item.valueSet);
        }

        return this;
    }

    /**
     */
    @Override
    public String toString()
    {
        return "" + getValue() + "/" + getAccumulatedValue() + "/" + getMinimumValue() + "/" + getMaximumValue() + "/" + getValueCount();
    }

    /**
     * @param sample
     */
    public void updateValue(final double sample)
    {
        addExactSample(sample, 1);

        if (sample > maximum)
        {
            maximum = sample;
        }
        else if (sample < minimum)
        {
            minimum = sample;
        }

        accumulatedValue += sample;
        valueCount++;

        valueSet.addValue(sample);
    }

    private void addExactSample(final double sample, final int count)
    {
        if (count <= 0 || exactSize < 0)
        {
            return;
        }

        if (exactSize == 0)
        {
            if (Double.compare(sample, minimum) == 0)
            {
                return;
            }
            exactValues = new double[SampleCountHistogram.EXACT_CAPACITY];
            exactCounts = new int[SampleCountHistogram.EXACT_CAPACITY];
            if (Double.compare(minimum, sample) <= 0)
            {
                exactValues[0] = minimum;
                exactCounts[0] = valueCount;
                exactValues[1] = sample;
                exactCounts[1] = count;
            }
            else
            {
                exactValues[0] = sample;
                exactCounts[0] = count;
                exactValues[1] = minimum;
                exactCounts[1] = valueCount;
            }
            exactSize = 2;
            return;
        }

        int pos = 0;
        while (pos < exactSize)
        {
            final int cmp = Double.compare(exactValues[pos], sample);
            if (cmp == 0)
            {
                exactCounts[pos] += count;
                return;
            }
            if (cmp > 0)
            {
                break;
            }
            pos++;
        }

        if (exactSize < SampleCountHistogram.EXACT_CAPACITY)
        {
            for (int i = exactSize; i > pos; i--)
            {
                exactValues[i] = exactValues[i - 1];
                exactCounts[i] = exactCounts[i - 1];
            }
            exactValues[pos] = sample;
            exactCounts[pos] = count;
            exactSize++;
        }
        else
        {
            exactSize = -1;
            exactValues = null;
            exactCounts = null;
        }
    }

    private void mergeExactDistribution(final DoubleMinMaxValue other)
    {
        if (exactSize < 0)
        {
            return;
        }
        if (other.exactSize < 0)
        {
            exactSize = -1;
            exactValues = null;
            exactCounts = null;
            return;
        }
        if (other.exactSize == 0)
        {
            addExactSample(other.minimum, other.valueCount);
        }
        else
        {
            for (int i = 0; i < other.exactSize; i++)
            {
                addExactSample(other.exactValues[i], other.exactCounts[i]);
                if (exactSize < 0)
                {
                    break;
                }
            }
        }
    }

    static void accumulateBucketIntoColumn(final DoubleMinMaxValue bucket, final ValueAxis rangeAxis, final Rectangle2D dataArea,
                                           final RectangleEdge edge, final float[] colCounts, final int ny)
    {
        if (bucket.exactSize == 0)
        {
            SampleCountHistogram.accumulateValue(bucket.getMinimumValue(), bucket.getValueCount(), rangeAxis, dataArea, edge, colCounts,
                                                 ny);
        }
        else if (bucket.exactSize > 0)
        {
            for (int i = 0; i < bucket.exactSize; i++)
            {
                SampleCountHistogram.accumulateValue(bucket.exactValues[i], bucket.exactCounts[i], rangeAxis, dataArea, edge, colCounts, ny);
            }
        }
        else
        {
            final double[] vals = bucket.getDisplayValues();
            if (vals.length > 0)
            {
                final float perValWeight = (float) bucket.valueCount / vals.length;
                final double hPx = dataArea.getHeight();
                if (hPx <= 0.0)
                {
                    return;
                }
                final boolean logAxis = rangeAxis instanceof LogarithmicAxis;
                final double lower = rangeAxis.getLowerBound();
                final double upper = (rangeAxis instanceof ModernSplitRangeAxis splitAxis) ? splitAxis.getUpperMax()
                                                                                           : rangeAxis.getUpperBound();
                for (final double rawV : vals)
                {
                    final double v = (logAxis && rawV < 1.0e-8) ? 1.0e-8 : rawV;
                    if (v < lower || v > upper)
                    {
                        continue;
                    }
                    final double py = rangeAxis.valueToJava2D(v, dataArea, edge);
                    if (!Double.isFinite(py))
                    {
                        continue;
                    }
                    final int ty = Math.clamp((int) Math.floor(((py - dataArea.getMinY()) / hPx) * ny), 0, ny - 1);
                    colCounts[ty] += perValWeight;
                }
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int hashCode()
    {
        final int prime = 31;
        int result = 1;
        long temp;
        temp = Double.doubleToLongBits(accumulatedValue);
        result = prime * result + (int) (temp ^ (temp >>> 32));
        temp = Double.doubleToLongBits(maximum);
        result = prime * result + (int) (temp ^ (temp >>> 32));
        temp = Double.doubleToLongBits(minimum);
        result = prime * result + (int) (temp ^ (temp >>> 32));
        result = prime * result + valueCount;
        result = prime * result + ((valueSet == null) ? 0 : valueSet.hashCode());
        return result;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean equals(Object obj)
    {
        if (this == obj)
        {
            return true;
        }
        if (obj == null)
        {
            return false;
        }
        if (getClass() != obj.getClass())
        {
            return false;
        }
        DoubleMinMaxValue other = (DoubleMinMaxValue) obj;
        if (Double.doubleToLongBits(accumulatedValue) != Double.doubleToLongBits(other.accumulatedValue))
        {
            return false;
        }
        if (Double.doubleToLongBits(maximum) != Double.doubleToLongBits(other.maximum))
        {
            return false;
        }
        if (Double.doubleToLongBits(minimum) != Double.doubleToLongBits(other.minimum))
        {
            return false;
        }
        if (valueCount != other.valueCount)
        {
            return false;
        }
        if (valueSet == null)
        {
            if (other.valueSet != null)
            {
                return false;
            }
        }
        else if (!valueSet.equals(other.valueSet))
        {
            return false;
        }
        return true;
    }
}
