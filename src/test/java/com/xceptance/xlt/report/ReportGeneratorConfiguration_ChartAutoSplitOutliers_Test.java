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
import static org.junit.Assert.assertFalse;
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
public class ReportGeneratorConfiguration_ChartAutoSplitOutliers_Test extends ReportGeneratorConfigurationTestBase
{
    @Test
    public void readDefaults_autoSplitEnabledAndHeight400()
    {
        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertTrue(config.isChartAutoSplitOutliersEnabled());
        assertEquals(JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO, config.getChartAutoSplitOutliersRatio(), 0.0);
        assertEquals(400, config.getChartHeight());
    }

    @Test
    @Parameters(method = "provideValidAutoSplitParameters")
    public void readChartAutoSplitOutliers_validValues(final String propertyValue, final double expectedRatio)
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_AUTO_SPLIT_OUTLIERS, propertyValue);

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertEquals(expectedRatio, config.getChartAutoSplitOutliersRatio(), 0.0);
        assertEquals(expectedRatio > 0.0, config.isChartAutoSplitOutliersEnabled());
    }

    @Test
    public void readChartAutoSplitOutliers_commandLineOverride() throws IOException
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_AUTO_SPLIT_OUTLIERS, "true");

        final Properties disableProps = new Properties();
        disableProps.setProperty(ReportGeneratorConfiguration.PROP_CHARTS_AUTO_SPLIT_OUTLIERS, "false");
        final ReportGeneratorConfiguration disabledConfig = new ReportGeneratorConfiguration(homeDir, configDir, null, null, disableProps);
        assertFalse(disabledConfig.isChartAutoSplitOutliersEnabled());
        assertEquals(0.0, disabledConfig.getChartAutoSplitOutliersRatio(), 0.0);

        final Properties customProps = new Properties();
        customProps.setProperty(ReportGeneratorConfiguration.PROP_CHARTS_AUTO_SPLIT_OUTLIERS, "3.5");
        final ReportGeneratorConfiguration customConfig = new ReportGeneratorConfiguration(homeDir, configDir, null, null, customProps);
        assertTrue(customConfig.isChartAutoSplitOutliersEnabled());
        assertEquals(3.5, customConfig.getChartAutoSplitOutliersRatio(), 0.0);
    }

    @Test
    @Parameters(method = "provideInvalidAutoSplitParameters")
    public void readChartAutoSplitOutliers_invalidValues(final String invalidValue)
    {
        appendPropertyToFile(ReportGeneratorConfiguration.PROP_CHARTS_AUTO_SPLIT_OUTLIERS, invalidValue);

        final XltException ex = assertThrows(XltException.class, this::readReportGeneratorProperties);
        assertTrue(ex.getMessage().startsWith("Failed to parse chart auto-split outliers setting: "));
    }

    @SuppressWarnings("unused")
    private Object[] provideValidAutoSplitParameters()
    {
        return new Object[]
            {
                JUnitParamsUtils.wrapParams("true", JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO),
                JUnitParamsUtils.wrapParams("TRUE", JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO),
                JUnitParamsUtils.wrapParams("on", JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO),
                JUnitParamsUtils.wrapParams("auto", JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO),
                JUnitParamsUtils.wrapParams("yes", JFreeChartUtils.DEFAULT_MODERN_OUTLIER_SPLIT_RATIO),
                JUnitParamsUtils.wrapParams("2.0", 2.0),
                JUnitParamsUtils.wrapParams("3.5", 3.5),
                JUnitParamsUtils.wrapParams("false", 0.0),
                JUnitParamsUtils.wrapParams("off", 0.0),
                JUnitParamsUtils.wrapParams("none", 0.0),
                JUnitParamsUtils.wrapParams("no", 0.0),
                JUnitParamsUtils.wrapParams("0", 0.0),
                JUnitParamsUtils.wrapParams("", 0.0)
            };
    }

    @SuppressWarnings("unused")
    private Object[] provideInvalidAutoSplitParameters()
    {
        return new Object[]
            {
                JUnitParamsUtils.wrapParams("-1"),
                JUnitParamsUtils.wrapParams("-0"),
                JUnitParamsUtils.wrapParams("0.5"),
                JUnitParamsUtils.wrapParams("1"),
                JUnitParamsUtils.wrapParams("1.0"),
                JUnitParamsUtils.wrapParams("abc"),
                JUnitParamsUtils.wrapParams("NaN"),
                JUnitParamsUtils.wrapParams("Infinity")
            };
    }
}
