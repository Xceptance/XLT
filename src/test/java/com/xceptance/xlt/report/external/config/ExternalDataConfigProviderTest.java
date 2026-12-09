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
package com.xceptance.xlt.report.external.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.xceptance.xlt.api.report.ReportCreator;
import com.xceptance.xlt.report.external.ExternalReportGenerator;

/**
 * Unit tests for {@link ExternalDataConfigProvider} verifying Jakarta JAXB unmarshalling and schema validation of
 * {@code externaldataconfig.xml}.
 */
public class ExternalDataConfigProviderTest
{
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testGetConfig_ParsesValidExternalDataConfigXml() throws Exception
    {
        final File resultsDir = tempFolder.newFolder("results");
        final File configDir = new File(resultsDir, "config");
        assertTrue(configDir.mkdirs());

        final String xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <config>
                <files>
                    <file source="external/metrics.csv" encoding="UTF-8"
                        parserClass="com.xceptance.xlt.api.report.external.SimpleCsvParser">
                        <headline>Server Metrics</headline>
                        <description>Synthetic metrics</description>
                        <charts>
                            <chart title="CPU" yAxisTitle="CPU [%]">
                                <seriesCollection>
                                    <series valueName="1" title="CPU Usage" color="#2563EB"/>
                                </seriesCollection>
                            </chart>
                        </charts>
                        <tables>
                            <table title="CPU Summary" type="minmaxavg">
                                <rows>
                                    <row valueName="1" title="CPU Usage" unit="%"/>
                                </rows>
                            </table>
                        </tables>
                        <properties>
                            <property key="parser.dateFormat.pattern" value="yyyy-MM-dd HH:mm:ss"/>
                            <property key="parser.csv.separator" value=","/>
                        </properties>
                    </file>
                </files>
            </config>
            """;

        Files.writeString(new File(configDir, "externaldataconfig.xml").toPath(), xml, StandardCharsets.UTF_8);

        final Config config = ExternalDataConfigProvider.getConfig(resultsDir.getAbsolutePath());
        assertNotNull(config);
        assertEquals(1, config.getFiles().size());

        final DataFileConfig fileCfg = config.getFiles().get(0);
        assertEquals("external/metrics.csv", fileCfg.getFileName());
        assertEquals("Server Metrics", fileCfg.getHeadline());
        assertEquals("com.xceptance.xlt.api.report.external.SimpleCsvParser", fileCfg.getParserClassName());
        assertEquals(1, fileCfg.getCharts().size());
        assertEquals("CPU", fileCfg.getCharts().get(0).getTitle());
        assertEquals(1, fileCfg.getTables().size());
        assertEquals("CPU Summary", fileCfg.getTables().get(0).getTitle());
        assertEquals(2, fileCfg.getProperties().size());

        // Also verify ExternalReportGenerator parses external CSV data and builds report fragments without errors
        final File externalDir = new File(resultsDir, "external");
        assertTrue(externalDir.mkdirs());
        Files.writeString(new File(externalDir, "metrics.csv").toPath(),
                          "2026-06-01 10:00:00,42.5\n2026-06-01 10:01:00,48.0\n",
                          StandardCharsets.UTF_8);

        final File chartsDir = tempFolder.newFolder("external-charts");
        final long startMs = Instant.parse("2026-06-01T10:00:00Z").toEpochMilli();
        final long endMs = Instant.parse("2026-06-01T10:05:00Z").toEpochMilli();

        final ExternalReportGenerator gen = new ExternalReportGenerator();
        gen.init(startMs, endMs, resultsDir.getAbsolutePath(), chartsDir, false);
        gen.parse();

        final List<ReportCreator> creators = gen.getReportCreators();
        assertEquals(1, creators.size());
        assertNotNull(creators.get(0).createReportFragment());
    }

    @Test
    public void testGetConfig_ReturnsEmptyConfigWhenFileAbsent() throws Exception
    {
        final File resultsDir = tempFolder.newFolder("results-empty");
        final Config config = ExternalDataConfigProvider.getConfig(resultsDir.getAbsolutePath());
        assertNotNull(config);
        assertTrue(config.getFiles().isEmpty());
    }
}
