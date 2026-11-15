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
package com.xceptance.xlt.report.diffreport;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Tests for {@link DiffReportGeneratorConfiguration} and {@link DiffReportGeneratorMain}.
 */
public class DiffReportGeneratorTest
{
    @Test
    public void testCreateDiffReportWithSummaryTimeSeries() throws Throwable
    {
        final String oldXml = """
            <testreport>
              <general><duration>10</duration></general>
              <configuration>
                <projectName>Demo</projectName>
                <loadProfile/>
                <comments/>
                <properties/>
              </configuration>
              <summary>
                <transactions>
                  <name>Transactions</name>
                  <count>100</count>
                </transactions>
                <requests>
                  <name>Requests</name>
                  <count>500</count>
                </requests>
                <timeSeries>
                  <requests>
                    <time>1000,2000</time>
                    <count>5,10</count>
                  </requests>
                </timeSeries>
              </summary>
            </testreport>
            """;

        final String newXml = """
            <testreport>
              <general><duration>10</duration></general>
              <configuration>
                <projectName>Demo</projectName>
                <loadProfile/>
                <comments/>
                <properties/>
              </configuration>
              <summary>
                <transactions>
                  <name>Transactions</name>
                  <count>120</count>
                </transactions>
                <requests>
                  <name>Requests</name>
                  <count>600</count>
                </requests>
                <timeSeries>
                  <requests>
                    <time>1000,2000</time>
                    <count>8,12</count>
                  </requests>
                </timeSeries>
              </summary>
            </testreport>
            """;

        final DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
        final Document oldDoc = builder.parse(new ByteArrayInputStream(oldXml.getBytes(StandardCharsets.UTF_8)));
        final Document newDoc = builder.parse(new ByteArrayInputStream(newXml.getBytes(StandardCharsets.UTF_8)));

        final DiffReportGeneratorConfiguration config = new DiffReportGeneratorConfiguration();
        final DiffReportGeneratorMain main = new DiffReportGeneratorMain();
        final Method createDiffReport = DiffReportGeneratorMain.class.getDeclaredMethod(
            "createDiffReport", Document.class, String.class, Document.class, String.class, List.class, List.class);
        createDiffReport.setAccessible(true);

        final Document diffDoc;
        try
        {
            diffDoc = (Document) createDiffReport.invoke(
                main, oldDoc, "old-run", newDoc, "new-run",
                config.getDiffElementSpecifications(), config.getCopyElementSpecifications());
        }
        catch (final InvocationTargetException e)
        {
            throw e.getTargetException();
        }

        assertNotNull(diffDoc);
        final NodeList txNodes = diffDoc.getElementsByTagName("transactions");
        assertEquals(1, txNodes.getLength());
        final Element txEl = (Element) txNodes.item(0);
        assertEquals("Transactions", txEl.getElementsByTagName("name").item(0).getTextContent());

        final NodeList reqNodes = diffDoc.getElementsByTagName("requests");
        assertEquals(1, reqNodes.getLength());
        final Element reqEl = (Element) reqNodes.item(0);
        assertEquals("Requests", reqEl.getElementsByTagName("name").item(0).getTextContent());
    }
}
