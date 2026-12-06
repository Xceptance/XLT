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
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.junit.Test;

import com.xceptance.xlt.common.XltPropertyNames;
import com.xceptance.xlt.report.providers.TestReportConfigurationReport;
import com.xceptance.xlt.report.providers.TestReportConfigurationReportProvider;

/**
 * Tests configuration parsing and report-fragment serialization for stack-trace frame highlighting rules.
 */
public class ReportGeneratorConfiguration_StackTraceHighlight_Test extends ReportGeneratorConfigurationTestBase
{
    @Test
    public void defaultsWhenUnset()
    {
        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertEquals(ReportGeneratorConfiguration.DEFAULT_STACKTRACES_HIGHLIGHT_INCLUDE, config.getStackTraceHighlightInclude());
        assertEquals(ReportGeneratorConfiguration.DEFAULT_STACKTRACES_HIGHLIGHT_EXCLUDE, config.getStackTraceHighlightExclude());
    }

    @Test
    public void parsesSeparatorsTrimsAndDeduplicatesPreservingOrder()
    {
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_INCLUDE,
                             " com.example.app , org.acme.shop;com.example.app\tnet.custom.util  ");
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_EXCLUDE,
                             "java, org.json ; java\tcom.xceptance.xlt.api.actions.Abstract*");

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertEquals(List.of("com.example.app", "org.acme.shop", "net.custom.util"), config.getStackTraceHighlightInclude());
        assertEquals(List.of("java", "org.json", "com.xceptance.xlt.api.actions.Abstract*"), config.getStackTraceHighlightExclude());
    }

    @Test
    public void explicitEmptyValueClearsDefaults()
    {
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_INCLUDE, "");
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_EXCLUDE, "   ");

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        assertTrue(config.getStackTraceHighlightInclude().isEmpty());
        assertTrue(config.getStackTraceHighlightExclude().isEmpty());
    }

    @Test
    public void commandLineOverridesPropertyFile() throws IOException
    {
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_INCLUDE, "com.file.pkg");
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_EXCLUDE, "org.file.pkg");

        final Properties cmdLineProps = new Properties();
        cmdLineProps.setProperty(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_INCLUDE, "com.cli.one, com.cli.two");
        cmdLineProps.setProperty(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_EXCLUDE, "");

        final ReportGeneratorConfiguration config = new ReportGeneratorConfiguration(homeDir, configDir, null, null, cmdLineProps);
        assertEquals(List.of("com.cli.one", "com.cli.two"), config.getStackTraceHighlightInclude());
        assertTrue(config.getStackTraceHighlightExclude().isEmpty());
    }

    @Test
    public void testReportConfigurationProviderPopulatesMutableArrayLists()
    {
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_INCLUDE, "com.xceptance.loadtest");
        appendPropertyToFile(XltPropertyNames.ReportGenerator.Errors.STACKTRACES_HIGHLIGHT_EXCLUDE, "org.json, com.xceptance.loadtest.api");

        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        final TestReportConfigurationReportProvider provider = new TestReportConfigurationReportProvider();
        provider.setConfiguration(config);

        final TestReportConfigurationReport fragment = (TestReportConfigurationReport) provider.createReportFragment();
        assertTrue(fragment.stackTraceHighlightInclude instanceof ArrayList);
        assertTrue(fragment.stackTraceHighlightExclude instanceof ArrayList);
        assertEquals(List.of("com.xceptance.loadtest"), fragment.stackTraceHighlightInclude);
        assertEquals(List.of("org.json", "com.xceptance.loadtest.api"), fragment.stackTraceHighlightExclude);
    }
}
