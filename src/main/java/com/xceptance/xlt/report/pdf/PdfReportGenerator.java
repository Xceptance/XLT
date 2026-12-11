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

import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;

import javax.imageio.ImageIO;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.openhtmltopdf.extend.FSStream;
import com.openhtmltopdf.extend.FSStreamFactory;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.xceptance.common.util.ParameterCheckUtils;
import com.xceptance.xlt.common.XltConstants;

/**
 * Generates a PDF summary report from the load test XML report using OpenHTMLtoPDF.
 *
 * @author Xceptance Software Technologies GmbH
 */
public class PdfReportGenerator
{
    private static final Logger LOG = LoggerFactory.getLogger(PdfReportGenerator.class);

    /**
     * Default output PDF file name.
     */
    public static final String DEFAULT_PDF_FILENAME = "load-report.pdf";

    private static final String ROBOTO_REGULAR_RESOURCE = "/com/xceptance/xlt/report/util/Roboto-Regular.ttf";

    private static final String ROBOTO_MEDIUM_RESOURCE = "/com/xceptance/xlt/report/util/Roboto-Medium.ttf";

    /**
     * Generates a PDF report from the given XML input using the specified XSL stylesheet.
     *
     * @param inputXmlFile
     *            the XML report file (e.g., loadreport.xml)
     * @param outputDir
     *            the report output directory
     * @param styleSheetFile
     *            the XSL stylesheet file (e.g., pdf.xsl)
     * @param outputPdfFile
     *            the output PDF file (e.g., load-report.pdf)
     * @param parameters
     *            parameters to pass to the XSL transformation
     * @throws Exception
     *             if transformation or PDF rendering fails
     */
    public static void generatePdfReport(final File inputXmlFile, final File outputDir, final File styleSheetFile,
                                         final File outputPdfFile, final Map<String, Object> parameters) throws Exception
    {
        generatePdfReport(inputXmlFile, outputDir, styleSheetFile, resolveDefaultPdfCssFile(styleSheetFile), outputPdfFile, parameters);
    }

    /**
     * Generates a PDF report from the given XML input using the specified XSL stylesheet and optional fallback PDF CSS
     * file.
     *
     * @param inputXmlFile
     *            the XML report file (e.g., loadreport.xml)
     * @param outputDir
     *            the report output directory
     * @param styleSheetFile
     *            the XSL stylesheet file (e.g., pdf.xsl)
     * @param pdfCssFile
     *            optional fallback {@code pdf.css} file to use when {@code <outputDir>/css/pdf.css} is absent
     * @param outputPdfFile
     *            the output PDF file (e.g., load-report.pdf)
     * @param parameters
     *            parameters to pass to the XSL transformation
     * @throws Exception
     *             if transformation or PDF rendering fails
     */
    public static void generatePdfReport(final File inputXmlFile, final File outputDir, final File styleSheetFile,
                                         final File pdfCssFile, final File outputPdfFile,
                                         final Map<String, Object> parameters) throws Exception
    {
        ParameterCheckUtils.isReadableFile(inputXmlFile, "inputXmlFile");
        ParameterCheckUtils.isReadableFile(styleSheetFile, "styleSheetFile");
        ParameterCheckUtils.isNotNull(outputDir, "outputDir");
        ParameterCheckUtils.isNotNull(outputPdfFile, "outputPdfFile");

        final File fallbackPdfCssFile = (pdfCssFile != null) ? pdfCssFile : resolveDefaultPdfCssFile(styleSheetFile);
        if (outputPdfFile.getParentFile() != null)
        {
            outputPdfFile.getParentFile().mkdirs();
        }

        // 1. Transform XML to XHTML
        final TransformerFactory factory = TransformerFactory.newInstance();
        final Transformer transformer = factory.newTransformer(new StreamSource(styleSheetFile));

        if (parameters != null)
        {
            for (final Entry<String, Object> entry : parameters.entrySet())
            {
                transformer.setParameter(entry.getKey(), entry.getValue());
            }
        }

        final StringWriter htmlWriter = new StringWriter();
        transformer.transform(new StreamSource(inputXmlFile), new StreamResult(htmlWriter));
        final String htmlContent = htmlWriter.toString();

        // Base URI for resolving relative paths (CSS, images)
        final String baseUri = outputDir.toURI().toString();

        // 2. Render HTML to PDF via OpenHTMLtoPDF
        try (final OutputStream os = new BufferedOutputStream(new FileOutputStream(outputPdfFile)))
        {
            final PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            registerBundledFonts(builder);
            builder.useProtocolsStreamImplementation(new WebpConvertingStreamFactory(fallbackPdfCssFile), "file", "http", "https");
            builder.withHtmlContent(htmlContent, baseUri);
            builder.toStream(os);
            builder.run();
        }

        LOG.info("PDF report generated successfully: {}", outputPdfFile.getAbsolutePath());
    }

    private static void registerBundledFonts(final PdfRendererBuilder builder)
    {
        if (PdfReportGenerator.class.getResource(ROBOTO_REGULAR_RESOURCE) != null)
        {
            builder.useFont(() -> PdfReportGenerator.class.getResourceAsStream(ROBOTO_REGULAR_RESOURCE), "Roboto", 400,
                            PdfRendererBuilder.FontStyle.NORMAL, true);
            builder.useFont(() -> PdfReportGenerator.class.getResourceAsStream(ROBOTO_REGULAR_RESOURCE), "Roboto", 400,
                            PdfRendererBuilder.FontStyle.ITALIC, true);
        }
        if (PdfReportGenerator.class.getResource(ROBOTO_MEDIUM_RESOURCE) != null)
        {
            builder.useFont(() -> PdfReportGenerator.class.getResourceAsStream(ROBOTO_MEDIUM_RESOURCE), "Roboto", 500,
                            PdfRendererBuilder.FontStyle.NORMAL, true);
            builder.useFont(() -> PdfReportGenerator.class.getResourceAsStream(ROBOTO_MEDIUM_RESOURCE), "Roboto", 600,
                            PdfRendererBuilder.FontStyle.NORMAL, true);
            builder.useFont(() -> PdfReportGenerator.class.getResourceAsStream(ROBOTO_MEDIUM_RESOURCE), "Roboto", 700,
                            PdfRendererBuilder.FontStyle.NORMAL, true);
            builder.useFont(() -> PdfReportGenerator.class.getResourceAsStream(ROBOTO_MEDIUM_RESOURCE), "Roboto", 700,
                            PdfRendererBuilder.FontStyle.ITALIC, true);
        }
    }

    /**
     * Resolves {@code pdf.css} relative to {@code styleSheetFile} (first checking a sibling {@code pdf.css}, then
     * {@code <configDir>/testreport/css/pdf.css}) so PDF rendering remains independent of HTML UI templates.
     *
     * @param styleSheetFile
     *            the PDF XSL stylesheet file (typically {@code <configDir>/xsl/loadreport/pdf.xsl})
     * @return the resolved {@code pdf.css} file if present, or {@code null} otherwise
     */
    private static File resolveDefaultPdfCssFile(final File styleSheetFile)
    {
        if (styleSheetFile == null)
        {
            return null;
        }

        final File xslDir = styleSheetFile.getAbsoluteFile().getParentFile();
        if (xslDir == null)
        {
            return null;
        }

        final File siblingCss = new File(xslDir, "pdf.css");
        if (siblingCss.isFile())
        {
            return siblingCss;
        }

        final File xslRoot = xslDir.getParentFile();
        final File configDir = (xslRoot != null) ? xslRoot.getParentFile() : null;
        if (configDir != null)
        {
            final File defaultCss = new File(new File(new File(configDir, XltConstants.REPORT_RESOURCES_PATH), "css"), "pdf.css");
            if (defaultCss.isFile())
            {
                return defaultCss;
            }
        }

        return null;
    }

    /**
     * An {@link FSStreamFactory} that intercepts .webp image requests and transcodes them to PNG on the fly,
     * allowing OpenHTMLtoPDF to render WebP charts cleanly, and resolves {@code css/pdf.css} via a configured
     * fallback file when absent from {@code outputDir}.
     */
    private static class WebpConvertingStreamFactory implements FSStreamFactory
    {
        private final File fallbackPdfCssFile;

        WebpConvertingStreamFactory(final File fallbackPdfCssFile)
        {
            this.fallbackPdfCssFile = fallbackPdfCssFile;
        }

        private static boolean isPdfCssUri(final String uri)
        {
            if (uri == null)
            {
                return false;
            }
            final String lower = uri.toLowerCase(Locale.ROOT);
            return lower.endsWith("/css/pdf.css") || lower.equals("css/pdf.css");
        }

        private InputStream openLocalOrFallbackCss(final File file, final String uri) throws IOException
        {
            if (file.exists())
            {
                return new FileInputStream(file);
            }
            if (isPdfCssUri(uri))
            {
                if (fallbackPdfCssFile != null && fallbackPdfCssFile.isFile())
                {
                    return new FileInputStream(fallbackPdfCssFile);
                }
                LOG.warn("PDF stylesheet not found at '{}' or fallback '{}'; PDF will render unstyled.", uri, fallbackPdfCssFile);
            }
            return null;
        }

        @Override
        public FSStream getUrl(final String uri)
        {
            return new FSStream()
            {
                private byte[] data = null;
                private boolean loaded = false;

                private synchronized void loadData()
                {
                    if (loaded)
                    {
                        return;
                    }
                    loaded = true;

                    if (uri == null)
                    {
                        return;
                    }

                    try
                    {
                        final InputStream in;
                        final URI parsedUri = URI.create(uri);
                        if ("file".equalsIgnoreCase(parsedUri.getScheme()))
                        {
                            in = openLocalOrFallbackCss(new File(parsedUri), uri);
                        }
                        else if (parsedUri.getScheme() != null)
                        {
                            in = parsedUri.toURL().openStream();
                        }
                        else
                        {
                            in = openLocalOrFallbackCss(new File(uri), uri);
                        }

                        if (in == null)
                        {
                            return;
                        }

                        try (in)
                        {
                            if (uri.toLowerCase(Locale.ROOT).endsWith(".webp"))
                            {
                                final BufferedImage image = ImageIO.read(in);
                                if (image != null)
                                {
                                    final ByteArrayOutputStream baos = new ByteArrayOutputStream();
                                    ImageIO.write(image, "PNG", baos);
                                    data = baos.toByteArray();
                                    return;
                                }
                            }
                            data = in.readAllBytes();
                        }
                    }
                    catch (final Exception e)
                    {
                        LOG.debug("Could not read resource at URI: " + uri, e);
                    }
                }

                @Override
                public InputStream getStream()
                {
                    loadData();
                    return data != null ? new ByteArrayInputStream(data) : null;
                }

                @Override
                public Reader getReader()
                {
                    final InputStream in = getStream();
                    return in != null ? new InputStreamReader(in, StandardCharsets.UTF_8) : null;
                }
            };
        }
    }
}
