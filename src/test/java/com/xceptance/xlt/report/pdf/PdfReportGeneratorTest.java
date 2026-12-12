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
package com.xceptance.xlt.report.pdf;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.commons.io.FileUtils;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xceptance.xlt.report.ReportGeneratorConfiguration;
import com.xceptance.xlt.report.ReportGeneratorConfigurationTestBase;
import com.xceptance.xlt.report.modern.ModernReportGenerator;

/**
 * Tests the {@link PdfReportGenerator} and its configuration.
 */
public class PdfReportGeneratorTest extends ReportGeneratorConfigurationTestBase
{
    private File sampleXmlFile;

    private File styleSheetFile;

    @Before
    @Override
    public void setup() throws java.io.IOException
    {
        super.setup();

        // Resolve sample XML report from test classpath resources
        try
        {
            sampleXmlFile = new File(getClass().getResource("/testreport.xml").toURI());
        }
        catch (URISyntaxException e)
        {
            Assert.fail("Cannot find required testreport.xml");
        }

        // Locate the main PDF generation XSLT stylesheet
        styleSheetFile = new File("config/xsl/loadreport/pdf.xsl");
    }

    /**
     * Verifies that PDF report is generated correctly from an XML report and handles WebP charts.
     */
    @Test
    public void testGeneratePdfReport() throws Exception
    {
        // Ensure required input fixtures exist
        Assert.assertTrue("Sample XML file must exist", sampleXmlFile.exists());
        Assert.assertTrue("Stylesheet file must exist", styleSheetFile.exists());

        // Prepare target folder with necessary assets (css)
        final File targetDir = tempFolder.newFolder("report-output");
        final File cssDir = new File(targetDir, "css");
        cssDir.mkdirs();
        FileUtils.copyFileToDirectory(new File("config/testreport/css/pdf.css"), cssDir);
        FileUtils.copyFileToDirectory(new File("config/testreport/css/default.css"), cssDir);

        // Generate a synthetic WebP chart image to verify on-the-fly WebP transcoding & embedding
        final File txChartDir = new File(targetDir, "charts/transactions");
        txChartDir.mkdirs();
        final BufferedImage img = new BufferedImage(800, 450, BufferedImage.TYPE_INT_RGB);
        final Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 800, 450);
        g.setColor(Color.BLUE);
        g.drawString("Transaction Overview Chart", 50, 50);
        g.dispose();
        ImageIO.write(img, "webp", new File(txChartDir, "All Transactions.webp"));

        // Define expected output PDF file location
        final File outputPdfFile = new File(targetDir, PdfReportGenerator.DEFAULT_PDF_FILENAME);

        // Configure parameters passed to the XSL transformation
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", Boolean.FALSE);
        parameters.put("pdfReportPresent", Boolean.TRUE);

        // Execute report generation pipeline (XML -> XHTML -> PDF)
        PdfReportGenerator.generatePdfReport(sampleXmlFile, targetDir, styleSheetFile, outputPdfFile, parameters);

        // Verify that the PDF file was generated and is non-empty
        Assert.assertTrue("Output PDF file should exist", outputPdfFile.exists());
        Assert.assertTrue("Output PDF file size should be > 0", outputPdfFile.length() > 0);

        // Verify PDF Magic Bytes (%PDF-)
        final byte[] header = new byte[5];
        try (final FileInputStream fis = new FileInputStream(outputPdfFile))
        {
            int read = fis.read(header);
            Assert.assertEquals(5, read);
            Assert.assertEquals("%PDF-", new String(header));
        }

        // Verify the transcoded WebP chart image was actually embedded in the PDF
        Assert.assertTrue("Expected at least 1 embedded PDImageXObject from WebP chart", countEmbeddedImages(outputPdfFile) >= 1);
    }

    /**
     * Verifies that PDF report is generated correctly when rating, summary, and evaluation are present.
     */
    @Test
    public void testGeneratePdfReportWithRating() throws Exception
    {
        // Set up isolated output directory and copy required CSS stylesheets
        final File targetDir = tempFolder.newFolder("report-output-rating");
        final File cssDir = new File(targetDir, "css");
        cssDir.mkdirs();
        FileUtils.copyFileToDirectory(new File("config/testreport/css/pdf.css"), cssDir);
        FileUtils.copyFileToDirectory(new File("config/testreport/css/default.css"), cssDir);

        // Read sample xml and inject rating elements into configuration
        String xmlContent = FileUtils.readFileToString(sampleXmlFile, StandardCharsets.UTF_8);
        final String ratingXml = """
            <rating>
                <score>A</score>
                <summary>Excellent performance achieved.</summary>
                <evaluation>&lt;div class="markdown"&gt;&lt;h3&gt;Key Findings&lt;/h3&gt;&lt;p&gt;No SLA breaches observed.&lt;/p&gt;&lt;/div&gt;</evaluation>
            </rating>
            """;
        xmlContent = xmlContent.replace("</configuration>", ratingXml + "</configuration>");

        // Write modified XML to target directory
        final File ratingXmlFile = new File(targetDir, "testreport.xml");
        FileUtils.writeStringToFile(ratingXmlFile, xmlContent, StandardCharsets.UTF_8);

        // Set up parameters and output file
        final File outputPdfFile = new File(targetDir, "load-report.pdf");
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", Boolean.FALSE);
        parameters.put("pdfReportPresent", Boolean.TRUE);

        // Generate PDF report with rating included
        PdfReportGenerator.generatePdfReport(ratingXmlFile, targetDir, styleSheetFile, outputPdfFile, parameters);

        // Verify PDF report generation succeeded
        Assert.assertTrue("Output PDF file should exist", outputPdfFile.exists());
        Assert.assertTrue("Output PDF file size should be > 0", outputPdfFile.length() > 0);
    }

    /**
     * Verifies that PDF report is generated correctly when scorecard evaluation is present.
     */
    @Test
    public void testGeneratePdfReportWithScorecard() throws Exception
    {
        // Set up isolated output directory and copy required CSS stylesheets
        final File targetDir = tempFolder.newFolder("report-output-scorecard");
        final File cssDir = new File(targetDir, "css");
        cssDir.mkdirs();
        FileUtils.copyFileToDirectory(new File("config/testreport/css/pdf.css"), cssDir);
        FileUtils.copyFileToDirectory(new File("config/testreport/css/default.css"), cssDir);

        // Copy sample testreport.xml to target directory
        final File testXmlFile = new File(targetDir, "testreport.xml");
        FileUtils.copyFile(sampleXmlFile, testXmlFile);

        // Create a synthetic valid scorecard.xml defining verdict, points, groups, and ratings
        final String scorecardXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <scorecard>
                <outcome testFailed="false" points="95" totalPoints="100" pointsPercentage="95">
                    <rating>A</rating>
                    <groups>
                        <group ref-id="performance" points="95" totalPoints="100">
                            <result>Passed</result>
                            <message>All checks passed</message>
                        </group>
                    </groups>
                </outcome>
                <configuration version="2">
                    <ratings>
                        <rating id="A" name="A">
                            <description>Excellent</description>
                        </rating>
                    </ratings>
                        <groups>
                            <group id="performance" name="Performance"/>
                        </groups>
                </configuration>
            </scorecard>
            """;
        final File scorecardXmlFile = new File(targetDir, "scorecard.xml");
        FileUtils.writeStringToFile(scorecardXmlFile, scorecardXml, StandardCharsets.UTF_8);

        // Configure parameters to enable scorecard and point to scorecard XML URI
        final File outputPdfFile = new File(targetDir, "load-report.pdf");
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", Boolean.TRUE);
        parameters.put("scorecardXmlUrl", scorecardXmlFile.toURI().toString());
        parameters.put("pdfReportPresent", Boolean.TRUE);

        // Generate PDF report and verify it renders successfully with scorecard
        PdfReportGenerator.generatePdfReport(testXmlFile, targetDir, styleSheetFile, outputPdfFile, parameters);
        Assert.assertTrue("Output PDF file should exist", outputPdfFile.exists());
        Assert.assertTrue("Output PDF file size should be > 0", outputPdfFile.length() > 0);
    }

    /**
     * Verifies that PDF report is generated correctly when scorecard evaluation contains an error.
     */
    @Test
    public void testGeneratePdfReportWithBrokenScorecard() throws Exception
    {
        // Set up isolated output directory and copy required CSS stylesheets
        final File targetDir = tempFolder.newFolder("report-output-broken-scorecard");
        final File cssDir = new File(targetDir, "css");
        cssDir.mkdirs();
        FileUtils.copyFileToDirectory(new File("config/testreport/css/pdf.css"), cssDir);
        FileUtils.copyFileToDirectory(new File("config/testreport/css/default.css"), cssDir);

        // Copy sample testreport.xml to target directory
        final File testXmlFile = new File(targetDir, "testreport.xml");
        FileUtils.copyFile(sampleXmlFile, testXmlFile);

        // Create a scorecard XML simulating an evaluation error with message and log
        final String brokenScorecardXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <scorecard>
                <outcome testFailed="false">
                    <error>
                        <message>Failed to evaluate Groovy configuration: No such property: metrics</message>
                        <log>ValidationException: Failed to evaluate Groovy configuration</log>
                    </error>
                </outcome>
            </scorecard>
            """;
        final File scorecardXmlFile = new File(targetDir, "scorecard.xml");
        FileUtils.writeStringToFile(scorecardXmlFile, brokenScorecardXml, StandardCharsets.UTF_8);

        // Configure parameters pointing to broken scorecard
        final File outputPdfFile = new File(targetDir, "load-report.pdf");
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", Boolean.TRUE);
        parameters.put("scorecardXmlUrl", scorecardXmlFile.toURI().toString());
        parameters.put("pdfReportPresent", Boolean.TRUE);

        // Verify PDF report generation succeeds and handles scorecard error section gracefully
        PdfReportGenerator.generatePdfReport(testXmlFile, targetDir, styleSheetFile, outputPdfFile, parameters);
        Assert.assertTrue("Output PDF file should exist", outputPdfFile.exists());
        Assert.assertTrue("Output PDF file size should be > 0", outputPdfFile.length() > 0);
    }

    /**
     * Tests that the configuration default for PDF report is false.
     */
    @Test
    public void testConfigurationDefault()
    {
        // Read initial configuration from empty test property file
        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        Assert.assertFalse("PDF report should be disabled by default", config.isPdfReportEnabled());

        // Verify programmatic update via setter
        config.setPdfReportEnabled(true);
        Assert.assertTrue("PDF report should be enabled after setter call", config.isPdfReportEnabled());
    }

    /**
     * Tests that the configuration loads property from file.
     */
    @Test
    public void testConfigurationPropertyFromFile()
    {
        // Verify default configuration before appending property
        final ReportGeneratorConfiguration config = readReportGeneratorProperties();
        Assert.assertFalse("Initial PDF report enabled should be false", config.isPdfReportEnabled());

        // Append property setting to the test reportgenerator.properties file
        appendPropertyToFile("com.xceptance.xlt.reportgenerator.pdf.enabled", "true");

        // Reload configuration and verify that property is picked up
        final ReportGeneratorConfiguration loadedConfig = readReportGeneratorProperties();
        Assert.assertTrue("PDF report should be enabled when configured in properties", loadedConfig.isPdfReportEnabled());
    }

    /**
     * Verifies that PDF generation succeeds and applies {@code pdf.css} via fallback resolution relative to
     * {@code styleSheetFile} even when {@code outputDir/css/pdf.css} does not exist (as in modern UI mode), and handles
     * 2x HiDPI WebP chart images.
     */
    @Test
    public void testGeneratePdfReportWithoutOutputDirCssUsesFallbackCss() throws Exception
    {
        final File targetDir = tempFolder.newFolder("report-output-modern-no-css");

        // Provide a 2x HiDPI (1800x800) WebP chart to mirror modern chart output
        final File txChartDir = new File(targetDir, "charts/transactions");
        Assert.assertTrue(txChartDir.mkdirs());
        final BufferedImage img = new BufferedImage(1800, 800, BufferedImage.TYPE_INT_RGB);
        final Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 1800, 800);
        g.setColor(Color.BLUE);
        g.drawString("Transactions HiDPI Chart", 80, 80);
        g.dispose();
        ImageIO.write(img, "webp", new File(txChartDir, "All Transactions.webp"));

        final File outputPdfFile = new File(targetDir, PdfReportGenerator.DEFAULT_PDF_FILENAME);
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", Boolean.FALSE);
        parameters.put("pdfReportPresent", Boolean.TRUE);

        PdfReportGenerator.generatePdfReport(sampleXmlFile, targetDir, styleSheetFile, outputPdfFile, parameters);

        Assert.assertTrue("Output PDF file should exist", outputPdfFile.exists());
        Assert.assertTrue("Output PDF file size should be > 0", outputPdfFile.length() > 0);
        Assert.assertFalse("Fallback resolution should not copy css/pdf.css into outputDir",
                           new File(targetDir, "css/pdf.css").exists());

        try (final PDDocument doc = PDDocument.load(outputPdfFile))
        {
            Assert.assertTrue("Generated PDF should have at least one page", doc.getNumberOfPages() > 0);
            final PDRectangle mediaBox = doc.getPage(0).getMediaBox();
            Assert.assertTrue("Fallback pdf.css @page A4 landscape should yield width > height",
                              mediaBox.getWidth() > mediaBox.getHeight());
        }
    }

    /**
     * Verifies that an explicit external {@code pdf.css} file (including paths containing spaces) is applied even when
     * {@code outputDir/css/pdf.css} is absent.
     */
    @Test
    public void testGeneratePdfReportWithExplicitExternalPdfCss() throws Exception
    {
        final File targetDir = tempFolder.newFolder("report-output-external-css");
        final File externalInstallDir = tempFolder.newFolder("custom xlt install dir");
        final File externalCssFile = new File(externalInstallDir, "pdf.css");
        Files.writeString(externalCssFile.toPath(), "@page { size: A4 portrait; margin: 10mm; }\nbody { font-size: 9pt; }\n",
                          StandardCharsets.UTF_8);

        final File outputPdfFile = new File(targetDir, PdfReportGenerator.DEFAULT_PDF_FILENAME);
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", Boolean.FALSE);
        parameters.put("pdfReportPresent", Boolean.TRUE);

        PdfReportGenerator.generatePdfReport(sampleXmlFile, targetDir, styleSheetFile, externalCssFile, outputPdfFile, parameters);

        Assert.assertTrue("Output PDF file should exist", outputPdfFile.exists());
        try (final PDDocument doc = PDDocument.load(outputPdfFile))
        {
            Assert.assertTrue("Generated PDF should have at least one page", doc.getNumberOfPages() > 0);
            final PDRectangle mediaBox = doc.getPage(0).getMediaBox();
            Assert.assertTrue("Explicit external pdf.css @page A4 portrait should yield height > width",
                              mediaBox.getHeight() > mediaBox.getWidth());
        }
    }

    /**
     * Verifies {@code pdfReportGenerated} propagation in {@link ModernReportGenerator} when PDF generation is expected,
     * when {@code load-report.pdf} already exists on disk, and across {@code updateScorecardBundles}.
     */
    @Test
    public void testModernReportGeneratorPdfFlagAndScorecardPreservation() throws Exception
    {
        final File reportDir = tempFolder.newFolder("modern-pdf-meta");
        final File xmlFile = new File(reportDir, "testreport.xml");
        final String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testreport>
              <configuration>
                <projectName>PDF Flag Test</projectName>
              </configuration>
              <general>
                <startTime>2026-09-24 08:26:38 CEST</startTime>
                <endTime>2026-09-24 09:41:38 CEST</endTime>
                <duration>4500</duration>
              </general>
              <summary/>
              <transactions/>
              <actions/>
              <requests/>
              <errors/>
              <events/>
              <agents/>
            </testreport>
            """;
        Files.writeString(xmlFile.toPath(), xml, StandardCharsets.UTF_8);

        final ModernReportGenerator generator = new ModernReportGenerator();
        final ObjectMapper mapper = new ObjectMapper();

        // 1. Neither expected nor present on disk -> false
        generator.generateReportBundles(xmlFile, reportDir, null);
        Assert.assertEquals(Boolean.FALSE, readJsGlobalMap(new File(reportDir, "js/report-meta.js"), mapper).get("pdfReportGenerated"));

        // 2. Expected via pdf.enabled / -pdf before PDF file exists -> true
        generator.generateReportBundles(xmlFile, reportDir, null, true);
        Assert.assertEquals(Boolean.TRUE, readJsGlobalMap(new File(reportDir, "js/report-meta.js"), mapper).get("pdfReportGenerated"));

        // 3. Present on disk during standalone regeneration (3-arg overload) -> true
        Files.writeString(new File(reportDir, PdfReportGenerator.DEFAULT_PDF_FILENAME).toPath(), "%PDF-1.4\n", StandardCharsets.UTF_8);
        generator.generateReportBundles(xmlFile, reportDir, null);
        Assert.assertEquals(Boolean.TRUE, readJsGlobalMap(new File(reportDir, "js/report-meta.js"), mapper).get("pdfReportGenerated"));

        // 4. Scorecard update preserves pdfReportGenerated == true
        final File scorecardXml = new File(reportDir, "scorecard.xml");
        Files.writeString(scorecardXml.toPath(), """
            <?xml version="1.0" encoding="UTF-8"?>
            <scorecard>
              <outcome testFailed="false" points="10" totalPoints="10" pointsPercentage="100">
                <rating>A</rating>
              </outcome>
            </scorecard>
            """, StandardCharsets.UTF_8);
        generator.updateScorecardBundles(scorecardXml, reportDir, null, true);
        Assert.assertEquals(Boolean.TRUE, readJsGlobalMap(new File(reportDir, "js/report-meta.js"), mapper).get("pdfReportGenerated"));
    }

    @Test
    public void testGeneratePdfReport_EmbedsRobotoForUnicodeAndHonorsChartsDisabled() throws Exception
    {
        final File targetDir = tempFolder.newFolder("report-output-unicode-nocharts");
        String xmlContent = FileUtils.readFileToString(sampleXmlFile, StandardCharsets.UTF_8);
        final String commentXml = "<comments><string>Latency target \u2264 250 ms \u2014 steady run</string></comments>";
        xmlContent = xmlContent.replace("</configuration>", commentXml + "</configuration>");
        final File customXml = new File(targetDir, "testreport.xml");
        FileUtils.writeStringToFile(customXml, xmlContent, StandardCharsets.UTF_8);

        final File outputPdfFile = new File(targetDir, PdfReportGenerator.DEFAULT_PDF_FILENAME);
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", Boolean.FALSE);
        parameters.put("pdfReportPresent", Boolean.TRUE);
        parameters.put("chartsEnabled", Boolean.FALSE);

        PdfReportGenerator.generatePdfReport(customXml, targetDir, styleSheetFile, outputPdfFile, parameters);
        Assert.assertTrue("PDF must be generated without chart files when chartsEnabled=false", outputPdfFile.isFile());

        try (PDDocument doc = PDDocument.load(outputPdfFile))
        {
            final String text = new PDFTextStripper().getText(doc);
            Assert.assertTrue("Expected Unicode \u2264 and \u2014 in extracted PDF text, got:\n" + text,
                              text.contains("Latency target \u2264 250 ms \u2014 steady run"));
            Assert.assertFalse("Expected no WinAnsi '#' substitution in PDF text",
                               text.contains("Latency target # 250 ms"));
            Assert.assertEquals("Expected zero embedded images when chartsEnabled=false", 0, countEmbeddedImages(doc));
        }
    }

    @Test
    public void testGeneratePdfReport_PlainCommentAndHtml5MarkdownAndStringChartsFalse() throws Exception
    {
        final File targetDir = tempFolder.newFolder("report-output-html5-comments");
        final File txChartDir = new File(targetDir, "charts/transactions");
        final File agentChartDir = new File(targetDir, "charts/agents/All Agents");
        txChartDir.mkdirs();
        agentChartDir.mkdirs();
        final BufferedImage img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(img, "webp", new File(txChartDir, "All Transactions.webp"));
        ImageIO.write(img, "webp", new File(agentChartDir, "CpuUsage.webp"));

        String xmlContent = FileUtils.readFileToString(sampleXmlFile, StandardCharsets.UTF_8);
        final String commentXml = "<comments>"
                                  + "<string>Checkout &amp; Cart baseline \u2014 target &lt; 500ms</string>"
                                  + "<string>&lt;p&gt;First&lt;br&gt;Second&amp;nbsp;line&lt;hr&gt;&lt;/p&gt;</string>"
                                  + "</comments>";
        xmlContent = xmlContent.replace("</configuration>", commentXml + "</configuration>");
        final File customXml = new File(targetDir, "testreport.xml");
        FileUtils.writeStringToFile(customXml, xmlContent, StandardCharsets.UTF_8);

        final File outputPdfFile = new File(targetDir, PdfReportGenerator.DEFAULT_PDF_FILENAME);
        final Map<String, Object> parameters = new HashMap<>();
        parameters.put("productName", "XLT");
        parameters.put("productVersion", "10.0.0");
        parameters.put("productUrl", "https://www.xceptance.com");
        parameters.put("scorecardPresent", "false");
        parameters.put("pdfReportPresent", "true");
        parameters.put("chartsEnabled", "false");
        parameters.put("agentChartsEnabled", "true");

        PdfReportGenerator.generatePdfReport(customXml, targetDir, styleSheetFile, outputPdfFile, parameters);
        Assert.assertTrue("PDF must succeed with raw &, <, <br>, <hr>, &nbsp; in comments", outputPdfFile.length() > 0);

        try (PDDocument doc = PDDocument.load(outputPdfFile))
        {
            final String text = new PDFTextStripper().getText(doc);
            Assert.assertTrue("Plain comment must survive rendering", text.contains("Checkout & Cart baseline"));
            Assert.assertEquals("String 'false' for chartsEnabled must suppress all charts including Agent Summary",
                                0, countEmbeddedImages(doc));
        }
    }

    @Test
    public void testGeneratePdfReport_FailureLeavesNoZeroByteDestinationFile() throws Exception
    {
        final File targetDir = tempFolder.newFolder("report-output-failure");
        final File missingXml = new File(targetDir, "missing.xml");
        final File brokenXsl = new File(targetDir, "broken.xsl");
        Files.writeString(missingXml.toPath(), "<testreport/>", StandardCharsets.UTF_8);
        Files.writeString(brokenXsl.toPath(),
                          "<xsl:stylesheet version='1.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>"
                                              + "<xsl:template match='/'><xsl:message terminate='yes'>fail</xsl:message></xsl:template>"
                                              + "</xsl:stylesheet>",
                          StandardCharsets.UTF_8);
        final File outputPdfFile = new File(targetDir, PdfReportGenerator.DEFAULT_PDF_FILENAME);

        try
        {
            PdfReportGenerator.generatePdfReport(missingXml, targetDir, brokenXsl, outputPdfFile, Map.of());
            Assert.fail("Expected PDF rendering failure on minimal non-HTML root");
        }
        catch (final Exception expected)
        {
            Assert.assertFalse("Failed PDF generation must not leave a 0-byte destination file", outputPdfFile.exists());
        }
    }

    private static int countEmbeddedImages(final File pdfFile) throws Exception
    {
        try (PDDocument doc = PDDocument.load(pdfFile))
        {
            return countEmbeddedImages(doc);
        }
    }

    private static int countEmbeddedImages(final PDDocument doc) throws Exception
    {
        int count = 0;
        for (final PDPage page : doc.getPages())
        {
            final PDResources resources = page.getResources();
            if (resources != null)
            {
                for (final COSName name : resources.getXObjectNames())
                {
                    if (resources.getXObject(name) instanceof PDImageXObject)
                    {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static Map<?, ?> readJsGlobalMap(final File jsFile, final ObjectMapper mapper) throws Exception
    {
        final String content = Files.readString(jsFile.toPath(), StandardCharsets.UTF_8);
        final int eqIdx = content.indexOf('=');
        String json = content.substring(eqIdx + 1).trim();
        if (json.endsWith(";"))
        {
            json = json.substring(0, json.length() - 1);
        }
        return mapper.readValue(json, Map.class);
    }
}
