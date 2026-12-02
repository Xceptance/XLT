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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.Properties;

import org.junit.Test;
import org.junit.runner.RunWith;

import com.xceptance.xlt.api.util.XltException;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartValueDisplay;

import junitparams.JUnitParamsRunner;
import junitparams.Parameters;
import util.JUnitParamsUtils;

@RunWith(JUnitParamsRunner.class)
public class ReportGeneratorConfiguration_ChartValueDisplay_Test extends ReportGeneratorConfigurationTestBase
{
    @Test
    public void readDefault_isDots()
    {
        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertEquals(ChartValueDisplay.DOTS, config.getChartValueDisplay());
    }

    @Test
    @Parameters(method = "provideValidValueDisplayParameters")
    public void readChartValueDisplay_validValues(final String propertyValue, final ChartValueDisplay expectedMode)
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_VALUE_DISPLAY, propertyValue);

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertEquals(expectedMode, config.getChartValueDisplay());
    }

    @Test
    public void readChartValueDisplay_commandLineOverride() throws IOException
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_VALUE_DISPLAY, "dots");

        final Properties densityProps = new Properties();
        densityProps.setProperty(ReportGeneratorConfiguration.PROP_CHARTS_VALUE_DISPLAY, "density");
        final ReportGeneratorConfiguration densityConfig = new ReportGeneratorConfiguration(homeDir, configDir, null, null, densityProps);
        assertEquals(ChartValueDisplay.DENSITY, densityConfig.getChartValueDisplay());

        final Properties dotsProps = new Properties();
        dotsProps.setProperty(ReportGeneratorConfiguration.PROP_CHARTS_VALUE_DISPLAY, "DOTS");
        final ReportGeneratorConfiguration dotsConfig = new ReportGeneratorConfiguration(homeDir, configDir, null, null, dotsProps);
        assertEquals(ChartValueDisplay.DOTS, dotsConfig.getChartValueDisplay());
    }

    @Test
    @Parameters(method = "provideInvalidValueDisplayParameters")
    public void readChartValueDisplay_invalidValues(final String invalidValue)
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_VALUE_DISPLAY, invalidValue);

        final XltException ex = assertThrows(XltException.class, this::readReportGeneratorProperties);
        assertTrue(ex.getMessage().startsWith("Failed to parse chart value display mode"));
    }

    @SuppressWarnings("unused")
    private Object[] provideValidValueDisplayParameters()
    {
        return new Object[]
            {
                JUnitParamsUtils.wrapParams("dots", ChartValueDisplay.DOTS),
                JUnitParamsUtils.wrapParams("DOTS", ChartValueDisplay.DOTS),
                JUnitParamsUtils.wrapParams("  dots  ", ChartValueDisplay.DOTS),
                JUnitParamsUtils.wrapParams("density", ChartValueDisplay.DENSITY),
                JUnitParamsUtils.wrapParams("DENSITY", ChartValueDisplay.DENSITY),
                JUnitParamsUtils.wrapParams("  Density ", ChartValueDisplay.DENSITY),
                JUnitParamsUtils.wrapParams("", ChartValueDisplay.DOTS)
            };
    }

    @SuppressWarnings("unused")
    private Object[] provideInvalidValueDisplayParameters()
    {
        return new Object[]
            {
                JUnitParamsUtils.wrapParams("heatmap"),
                JUnitParamsUtils.wrapParams("true"),
                JUnitParamsUtils.wrapParams("false"),
                JUnitParamsUtils.wrapParams("scatter")
            };
    }
}
