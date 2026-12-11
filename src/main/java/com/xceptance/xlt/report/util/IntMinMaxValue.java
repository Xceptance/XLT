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

/**
 * A {@link IntMinMaxValue} stores the minimum/maximum/sum/count of all the sample values added, but can also reproduce a
 * rough approximation of the distinct values added.
 */
public class IntMinMaxValue
{
    private long accumulatedValue;

    private int maximum = Integer.MIN_VALUE;

    private int minimum = Integer.MAX_VALUE;

    private int valueCount;

    /**
     * Holds an approximation of the distinct values added to this min-max value.
     */
    private final IntLowPrecisionValueSet valueSet = new IntLowPrecisionValueSet();

    /**
     * Lazily allocated exact/binned sample count distribution used by modern density and percentile rendering; stays
     * {@code null} while all added samples are identical.
     */
    private SampleCountHistogram histogram;

    /**
     * Constructor.
     * 
     * @param value
     *            the first value to add
     */
    public IntMinMaxValue(final int value)
    {
        valueSet.addValue(value);

        accumulatedValue = value;
        maximum = value;
        minimum = value;
        valueCount = 1;
    }

    /**
     * Returns the sum of the values added to this min-max value.
     * 
     * @return the accumulated value
     */
    public long getAccumulatedValue()
    {
        return accumulatedValue;
    }

    /**
     * Returns the average of the values added to this min-max value.
     * 
     * @return the average value
     */
    public int getAverageValue()
    {
        return (int) (accumulatedValue / valueCount);
    }

    /**
     * Returns the maximum of the values added to this min-max value.
     * 
     * @return the maximum value
     */
    public int getMaximumValue()
    {
        return maximum == Integer.MIN_VALUE ? 0 : maximum;
    }

    /**
     * Returns the minimum of the values added to this min-max value.
     * 
     * @return the minimum value
     */
    public int getMinimumValue()
    {
        return minimum == Integer.MAX_VALUE ? 0 : minimum;
    }

    /**
     * Returns the average of the values added to this min-max value.
     * 
     * @return the average value
     */
    public int getValue()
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
        if (minimum == maximum)
        {
            return new double[]
                {
                    minimum
                };
        }
        if (histogram != null)
        {
            final double[] exact = histogram.getExactValues();
            if (exact != null)
            {
                return exact;
            }
        }
        return refineQuantizedExtremes(valueSet.getValues(), minimum, maximum);
    }

    static double[] refineQuantizedExtremes(final double[] approx, final double exactMin, final double exactMax)
    {
        if (!Double.isFinite(exactMin) || !Double.isFinite(exactMax))
        {
            return approx != null ? approx : new double[0];
        }
        if (Math.abs(exactMax - exactMin) <= 1.0e-9)
        {
            return new double[]
                {
                    exactMax
                };
        }
        if (approx == null || approx.length <= 1)
        {
            return new double[]
                {
                    exactMin, exactMax
                };
        }

        final double[] refined = approx.clone();
        if (refined[0] < exactMin)
        {
            refined[0] = exactMin;
        }
        if (refined[refined.length - 1] <= exactMax)
        {
            refined[refined.length - 1] = exactMax;
        }
        for (int i = 1; i < refined.length - 1; i++)
        {
            if (refined[i] < exactMin)
            {
                refined[i] = exactMin;
            }
            else if (refined[i] > exactMax)
            {
                refined[i] = exactMax;
            }
        }
        return refined;
    }

    /**
     * Returns the number of values added to this min-max value.
     * 
     * @return the value count
     */
    public int getValueCount()
    {
        return valueCount;
    }

    /**
     * Merges the data of the given min-max value into this min-max value.
     * 
     * @param item
     *            the other value
     */
    IntMinMaxValue merge(final IntMinMaxValue item)
    {
        if (item != null)
        {
            if (histogram != null || item.histogram != null || minimum != item.minimum)
            {
                if (histogram == null)
                {
                    histogram = new SampleCountHistogram();
                    histogram.add(minimum, valueCount);
                }

                if (item.histogram != null)
                {
                    histogram.merge(item.histogram);
                }
                else
                {
                    histogram.add(item.minimum, item.valueCount);
                }
            }

            maximum = Math.max(maximum, item.maximum);
            minimum = Math.min(minimum, item.minimum);
    
            accumulatedValue += item.accumulatedValue;
            valueCount += item.valueCount;
    
            valueSet.merge(item.valueSet);
        }
            
        return this;
    }

    /**
     * Returns the lazily allocated sample count histogram, or {@code null} when all samples equal {@link #getMinimumValue()}.
     */
    SampleCountHistogram getHistogram()
    {
        return histogram;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String toString()
    {
        return "" + getValue() + "/" + getAccumulatedValue() + "/" + getMinimumValue() + "/" + getMaximumValue() + "/" + getValueCount();
    }

    /**
     * Adds the given sample value to this min-max value.
     * 
     * @param sample
     *            the sample to add
     */
    public void updateValue(final int sample)
    {
        if (histogram != null)
        {
            histogram.add(sample, 1);
        }
        else if (sample != minimum)
        {
            histogram = new SampleCountHistogram();
            histogram.add(minimum, valueCount);
            histogram.add(sample, 1);
        }

        valueSet.addValue(sample);

        maximum = Math.max(maximum, sample);
        minimum = Math.min(minimum, sample);

        accumulatedValue += sample;
        valueCount++;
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
        final IntMinMaxValue other = (IntMinMaxValue) obj;
        if (accumulatedValue != other.accumulatedValue)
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
        if (maximum != other.maximum)
        {
            return false;
        }
        if (minimum != other.minimum)
        {
            return false;
        }
        if (valueCount != other.valueCount)
        {
            return false;
        }
        return true;
    }
}
