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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.Properties;

import org.junit.Test;

public class ReportGeneratorConfiguration_ChartModernRequestHistogram_Test extends ReportGeneratorConfigurationTestBase
{
    @Test
    public void defaultModernMode_disablesExtraRequestHistogram()
    {
        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertTrue(config.shouldChartsGenerated());
        assertFalse(config.requestHistogramChartsEnabled());
    }

    @Test
    public void modernMode_explicitTrue_enablesExtraRequestHistogram()
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_MODERN_REQUEST_HISTOGRAM_ENABLED, "true");

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertTrue(config.requestHistogramChartsEnabled());
    }

    @Test
    public void modernMode_commandLineOverride_enablesExtraRequestHistogram() throws IOException
    {
        final Properties cliProps = new Properties();
        cliProps.setProperty(ReportGeneratorConfiguration.PROP_CHARTS_MODERN_REQUEST_HISTOGRAM_ENABLED, "true");

        final ReportGeneratorConfiguration config = new ReportGeneratorConfiguration(homeDir, configDir, null, null, cliProps);
        assertTrue(config.requestHistogramChartsEnabled());

        config.disableChartsGeneration();
        assertFalse(config.requestHistogramChartsEnabled());
    }

    @Test
    public void classicMode_alwaysEnablesRequestHistogramEvenWhenModernPropertyFalse()
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_UI_MODE, "classic");
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_MODERN_REQUEST_HISTOGRAM_ENABLED, "false");

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertTrue(config.requestHistogramChartsEnabled());

        config.disableChartsGeneration();
        assertFalse(config.requestHistogramChartsEnabled());
    }
}
