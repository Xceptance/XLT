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
package com.xceptance.xlt.report;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.Properties;

import org.junit.Test;
import org.junit.runner.RunWith;

import com.xceptance.xlt.api.util.XltException;
import com.xceptance.xlt.report.util.JFreeChartUtils;

import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import util.JUnitParamsUtils;

@RunWith(JUnitParamsRunner.class)
public class ReportGeneratorConfiguration_ChartRuntimePercentile_Test extends ReportGeneratorConfigurationTestBase
{
    @Test
    public void readChartRuntimePercentile_default()
    {
        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertArrayEquals(JFreeChartUtils.DEFAULT_MODERN_RUNTIME_PERCENTILES, config.getChartRuntimePercentiles(), 0.0);
        assertEquals(JFreeChartUtils.DEFAULT_MODERN_RUNTIME_PERCENTILE, config.getChartRuntimePercentile(), 0.0);
    }

    @Test
    @Parameters(method = "provideValidRuntimePercentileParameters")
    public void readChartRuntimePercentile_validValues(final String propertyValue, final double expectedPercentile)
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_RUNTIME_PERCENTILE, propertyValue);

        final double percentile = readReportGeneratorProperties().getChartRuntimePercentile();
        assertEquals(expectedPercentile, percentile, 0.0);
    }

    @Test
    @Parameters(method = "provideMultiRuntimePercentileParameters")
    public void readChartRuntimePercentiles_multipleValues(final String propertyValue, final double[] expectedPercentiles)
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_RUNTIME_PERCENTILE, propertyValue);

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertArrayEquals(expectedPercentiles, config.getChartRuntimePercentiles(), 0.0);
    }

    @Test
    public void readChartRuntimePercentile_commandLineOverride() throws IOException
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_RUNTIME_PERCENTILE, "95");

        final Properties cmdLineProps = new Properties();
        cmdLineProps.setProperty(ReportGeneratorConfiguration.PROP_CHARTS_RUNTIME_PERCENTILE, "90, 95, 99");

        final ReportGeneratorConfiguration config = new ReportGeneratorConfiguration(homeDir, configDir, null, null, cmdLineProps);
        assertArrayEquals(new double[]
            {
                90.0, 95.0, 99.0
            }, config.getChartRuntimePercentiles(), 0.0);
        assertEquals(90.0, config.getChartRuntimePercentile(), 0.0);
    }

    @Test
    @Parameters(method = "provideInvalidRuntimePercentileParameters")
    public void readChartRuntimePercentile_invalidValues(final String invalidValue)
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_RUNTIME_PERCENTILE, invalidValue);

        final XltException ex = assertThrows(XltException.class, this::readReportGeneratorProperties);
        assertTrue(ex.getMessage().startsWith("Failed to parse chart runtime percentile: "));
    }

    @SuppressWarnings("unused")
    private Object[] provideValidRuntimePercentileParameters()
    {
        return new Object[]
            {
                JUnitParamsUtils.wrapParams("90", 90.0),
                JUnitParamsUtils.wrapParams("95", 95.0),
                JUnitParamsUtils.wrapParams("99", 99.0),
                JUnitParamsUtils.wrapParams("99.9", 99.9),
                JUnitParamsUtils.wrapParams("P99", 99.0),
                JUnitParamsUtils.wrapParams("p95", 95.0),
                JUnitParamsUtils.wrapParams("0", 0.0),
                JUnitParamsUtils.wrapParams("", 0.0),
                JUnitParamsUtils.wrapParams("off", 0.0),
                JUnitParamsUtils.wrapParams("none", 0.0)
            };
    }

    @SuppressWarnings("unused")
    private Object[] provideMultiRuntimePercentileParameters()
    {
        return new Object[]
            {
                JUnitParamsUtils.wrapParams("95, 99", new double[]
                    {
                        95.0, 99.0
                    }),
                JUnitParamsUtils.wrapParams("90, 95, 99", new double[]
                    {
                        90.0, 95.0, 99.0
                    }),
                JUnitParamsUtils.wrapParams("P99, p90, 95, 95", new double[]
                    {
                        90.0, 95.0, 99.0
                    }),
                JUnitParamsUtils.wrapParams("50 95 99.5", new double[]
                    {
                        50.0, 95.0, 99.5
                    }),
                JUnitParamsUtils.wrapParams("off", new double[0])
            };
    }

    @SuppressWarnings("unused")
    private Object[] provideInvalidRuntimePercentileParameters()
    {
        return new Object[]
            {
                JUnitParamsUtils.wrapParams("-1"),
                JUnitParamsUtils.wrapParams("-0"),
                JUnitParamsUtils.wrapParams("100"),
                JUnitParamsUtils.wrapParams("105"),
                JUnitParamsUtils.wrapParams("0, 95"),
                JUnitParamsUtils.wrapParams("95, 100"),
                JUnitParamsUtils.wrapParams("abc"),
                JUnitParamsUtils.wrapParams("p"),
                JUnitParamsUtils.wrapParams("NaN"),
                JUnitParamsUtils.wrapParams("Infinity")
            };
    }
}
