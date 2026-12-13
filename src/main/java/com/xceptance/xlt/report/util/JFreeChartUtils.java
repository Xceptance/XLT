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

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.Rectangle2D.Double;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.FileImageOutputStream;

import org.apache.commons.lang3.StringUtils;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.LegendItem;
import org.jfree.chart.LegendItemCollection;
import org.jfree.chart.axis.AxisLocation;
import org.jfree.chart.axis.DateAxis;
import org.jfree.chart.axis.LogarithmicAxis;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.ValueAxis;
import org.jfree.chart.block.RectangleConstraint;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.CombinedRangeXYPlot;
import org.jfree.chart.plot.DatasetRenderingOrder;
import org.jfree.chart.plot.Marker;
import org.jfree.chart.plot.Plot;
import org.jfree.chart.plot.ValueMarker;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.StandardXYBarPainter;
import org.jfree.chart.renderer.xy.XYBarRenderer;
import org.jfree.chart.renderer.xy.XYItemRenderer;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.chart.title.Title;
import org.jfree.chart.ui.Size2D;
import org.jfree.data.Range;
import org.jfree.data.time.FixedMillisecond;
import org.jfree.data.time.RegularTimePeriod;
import org.jfree.data.time.Second;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.time.TimeSeriesDataItem;
import org.jfree.data.xy.XYDataset;
import org.jfree.data.xy.XYIntervalDataItem;
import org.jfree.data.xy.XYIntervalSeries;
import org.jfree.data.xy.XYIntervalSeriesCollection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.luciad.imageio.webp.WebPWriteParam;
import com.xceptance.common.io.FileUtils;
import com.xceptance.common.util.ParseUtils;
import com.xceptance.xlt.api.report.MovingAverageConfiguration;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartCappingInfo;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartCappingInfo.ChartCappingMode;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartScale;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.ChartValueDisplay;

/**
 * The JFreeChartUtils class simplifies generating charts via the JFreeChart library.
 */
public final class JFreeChartUtils
{
    /**
     * chart color sets
     */
    public static class ColorSet
    {
        /**
         * blue, ...
         */
        public static final ColorSet AVERAGES = new ColorSet(COLOR_MOVING_AVERAGE, COLOR_MEDIAN, COLOR_MEAN,
                                                             COLOR_MOVING_AVERAGE_ADDITIONAL_1, COLOR_MOVING_AVERAGE_ADDITIONAL_2,
                                                             COLOR_MOVING_AVERAGE_ADDITIONAL_3, COLOR_MOVING_AVERAGE_ADDITIONAL_4,
                                                             COLOR_MOVING_AVERAGE_ADDITIONAL_5);

        /**
         * blue, gray, magenta, green, red
         */
        public static final ColorSet A = new ColorSet(Color.BLUE, MoreColors.GRAY.getColor(), Color.MAGENTA, MoreColors.GREEN.getColor(),
                                                      Color.RED);

        /**
         * black, light green, brown, steel blue, light gray
         */
        public static final ColorSet B = new ColorSet(Color.BLACK, MoreColors.LIGHT_GREEN.getColor(), MoreColors.BROWN.getColor(),
                                                      MoreColors.STEEL_BLUE.getColor(), MoreColors.LIGHT_GRAY.getColor());

        /**
         * orange, cyan, pink, lilac, yellow
         */
        public static final ColorSet C = new ColorSet(MoreColors.ORANGE.getColor(), Color.CYAN, Color.PINK, MoreColors.LILAC.getColor(),
                                                      Color.YELLOW);

        private final List<Color> colors = new ArrayList<Color>(5);

        public ColorSet(final Color... colors)
        {
            final int count = colors.length;
            for (int i = 0; i < count; i++)
            {
                this.colors.add(colors[i]);
            }
        }

        /**
         * get the color from specified index
         *
         * @param index
         *            index of color in color set
         * @return the color from specified index
         * @throws IndexOutOfBoundsException
         *             if the index is out of range (index < 0 || index >= size())
         */
        public Color get(final int index) throws IndexOutOfBoundsException
        {
            return colors.get(index);
        }

        /**
         * get all colors from this set
         *
         * @return
         */
        public List<Color> getColors()
        {
            return Collections.unmodifiableList(colors);
        }

        /**
         * how many colors are in this set
         *
         * @return size of color set
         */
        public int size()
        {
            return colors.size();
        }
    }

    /**
     * self defined colors
     */
    public enum MoreColors
    {
        BROWN(0xB97A57),
        GRAY(0xAAAAAA),
        GREEN(0x00AA00),
        LIGHT_GRAY(0x757575),
        LIGHT_GREEN(0xB5E61D),
        LILAC(0xC8BFE7),
        ORANGE(0xFF9900),
        STEEL_BLUE(0x7092BE);

        private final Color color;

        private MoreColors(final int color)
        {
            this.color = new Color(color);
        }

        public Color getColor()
        {
            return color;
        }
    }

    /**
     * The capping color in the charts (dark red).
     */
    public static final Color COLOR_CAP = new Color(0xAA0000);

    /**
     * The color of error bars in the charts (red).
     */
    public static final Color COLOR_ERROR = Color.RED;

    /**
     * The color of event bars in the charts (orange).
     */
    public static final Color COLOR_EVENT = new Color(0xFFA500);

    /**
     * The color of histogram bars in the charts (gray-green).
     */
    public static final Color COLOR_HISTOGRAM = new Color(0x82C17D);

    /**
     * The color of a standard value line in the charts (gray).
     */
    public static final Color COLOR_LINE = new Color(0xAAAAAA);

    /**
     * The color of a dimmed value line in the charts (light gray).
     */
    public static final Color COLOR_LINE_DIMMED = new Color(0xDDDDDD);

    /**
     * The color of a mean line in the charts (dark magenta).
     */
    public static final Color COLOR_MEAN = new Color(0xCD3333);

    /**
     * The color of a median line in the charts (dark gray).
     */
    public static final Color COLOR_MEDIAN = Color.DARK_GRAY;

    /**
     * The color of a moving average line in the charts (dark blue).
     */
    public static final Color COLOR_MOVING_AVERAGE = new Color(0x1C1CBF);

    /**
     * The color of an additional moving average line in the charts (light green).
     */
    public static final Color COLOR_MOVING_AVERAGE_ADDITIONAL_1 = new Color(0xB2DF8B);

    /**
     * The color of an additional moving average line in the charts (light orange).
     */
    public static final Color COLOR_MOVING_AVERAGE_ADDITIONAL_2 = new Color(0xFDBF6D);

    /**
     * The color of an additional moving average line in the charts (light purple).
     */
    public static final Color COLOR_MOVING_AVERAGE_ADDITIONAL_3 = new Color(0xCAB2D7);

    /**
     * The color of an additional moving average line in the charts (light blue).
     */
    public static final Color COLOR_MOVING_AVERAGE_ADDITIONAL_4 = new Color(0xA6CDE3);

    /**
     * The color of an additional moving average line in the charts (light pink).
     */
    public static final Color COLOR_MOVING_AVERAGE_ADDITIONAL_5 = new Color(0xF6A9A9);

    /**
     * The default classic chart theme.
     */
    private static final XltChartTheme DEFAULT_CHART_THEME = new XltChartTheme(false);

    /**
     * The modern clean chart theme.
     */
    private static final XltChartTheme MODERN_CHART_THEME = new XltChartTheme(true);

    /**
     * The subtle gray text color used for the modern XLT chart watermark (Slate 400 {@code #94A3B8}).
     */
    private static final Color MODERN_BRAND_COLOR = new Color(0x94A3B8);

    /**
     * The short brand label rendered as the modern XLT chart watermark.
     */
    private static final String MODERN_BRAND_TEXT = "XLT";

    /**
     * Royal blue curve color used for the moving average line in modern charts ({@code #1D4ED8}).
     */
    private static final Color MODERN_COLOR_MOVING_AVERAGE = new Color(0x1D4ED8);

    /**
     * Violet curve color used for the primary moving runtime percentile line in modern charts ({@code #7C3AED}).
     */
    public static final Color MODERN_COLOR_PERCENTILE = new Color(0x7C3AED);

    /**
     * Rose/magenta curve color used for the highest moving runtime percentile line (e.g. P99) when multiple percentile
     * curves are configured ({@code #DB2777}).
     */
    public static final Color MODERN_COLOR_PERCENTILE_HIGH = new Color(0xDB2777);

    /**
     * Teal curve color used for lower moving runtime percentile lines (e.g. P90) when three or more percentile curves
     * are configured ({@code #0D9488}).
     */
    public static final Color MODERN_COLOR_PERCENTILE_LOW = new Color(0x0D9488);

    private static final Color[] MODERN_COLOR_PERCENTILE_EXTRA =
        {
            new Color(0x059669), // emerald
            new Color(0x0284C7), // sky
            new Color(0x4F46E5), // indigo
            new Color(0xA21CAF)  // fuchsia
        };

    private static final Color MODERN_CURVE_HALO = new Color(255, 255, 255, 135);

    /**
     * Delicate crimson-brown stroke color used for moving error rate overlays in modern charts ({@code #7F1D1D}).
     */
    public static final Color MODERN_COLOR_ERROR_AVG = new Color(0x7F1D1D);

    /**
     * Deep amber-brown stroke color used for cumulative total event overlays in modern charts ({@code #92400E}).
     */
    public static final Color MODERN_COLOR_EVENT_TOTAL = new Color(0x92400E);

    private static final Color MODERN_ERR_AVG_HALO = new Color(255, 255, 255, 158);

    private static final Color MODERN_ZERO_ERR_BG = new Color(0xECFDF5);

    private static final Color MODERN_ZERO_ERR_BORDER = new Color(0xA7F3D0);

    private static final Color MODERN_ZERO_ERR_TEXT = new Color(0x047857);

    private static final Color MODERN_SPLIT_BADGE_BG = new Color(0xFFFBEB);

    private static final Color MODERN_SPLIT_BADGE_BORDER = new Color(245, 158, 11, 155);

    private static final Color MODERN_SPLIT_BADGE_TEXT = new Color(0xB45309);

    /**
     * Default outlier compression ratio ({@code globalMax / splitValue}) above which modern linear runtime charts
     * automatically activate a split linear + log-compressed outlier lane axis.
     */
    public static final double DEFAULT_MODERN_OUTLIER_SPLIT_RATIO = 2.5;

    /**
     * Active outlier compression ratio for automatic split-axis activation ({@code <= 0} disables automatic splitting).
     */
    private static volatile double modernOutlierSplitRatio = DEFAULT_MODERN_OUTLIER_SPLIT_RATIO;

    private static final int MIN_SPLIT_TOTAL_SAMPLES = 10;

    private static final int MIN_SPLIT_POPULATED_BUCKETS = 5;

    private static final double MIN_SPLIT_GLOBAL_MAX = 20.0;

    private static final double MAX_SPLIT_UPPER_TAIL_SHARE = 0.15;

    private static final double[] SPLIT_NICE_MULTIPLIERS =
        {
            1.0, 1.2, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0
        };

    private static final Pattern MOVING_AVG_SUFFIX_PATTERN = Pattern.compile("\\(([^)]+)\\)\\s*$");

    /**
     * Default primary moving percentile curve rendered on modern runtime charts ({@code 95.0} = P95).
     */
    public static final double DEFAULT_MODERN_RUNTIME_PERCENTILE = 95.0;

    /**
     * Default moving percentile curves rendered on modern runtime charts ({@code [95.0, 99.0]} = P95 &amp; P99).
     */
    public static final double[] DEFAULT_MODERN_RUNTIME_PERCENTILES =
        {
            95.0, 99.0
        };

    /**
     * Sorted moving percentile curves rendered on modern runtime charts (values in {@code (0, 100)}, empty if disabled).
     */
    private static volatile double[] modernRuntimePercentiles = DEFAULT_MODERN_RUNTIME_PERCENTILES.clone();

    /**
     * Default display mode for individual sample values in modern charts ({@link ChartValueDisplay#DOTS}).
     */
    public static final ChartValueDisplay DEFAULT_MODERN_CHART_VALUE_DISPLAY = ChartValueDisplay.DOTS;

    /**
     * Active display mode for individual sample values in modern charts ({@link ChartValueDisplay#DOTS} or
     * {@link ChartValueDisplay#DENSITY}).
     */
    private static volatile ChartValueDisplay modernChartValueDisplay = DEFAULT_MODERN_CHART_VALUE_DISPLAY;

    /**
     * Whether charts should be styled using the modern theme ({@code false} keeps the classic theme).
     */
    private static volatile boolean modernChartStyle = false;

    /**
     * The default title of time axes.
     */
    private static final String DEFAULT_DATE_AXIS_TITLE = "Time";

    /**
     * The default title of value axes.
     */
    private static final String DEFAULT_VALUE_AXIS_TITLE = "Values";

    /**
     * The shape of a line in the chart's legend.
     */
    private static final Double LEGEND_LINE_SHAPE = new Rectangle2D.Double(-7.0, 0.0, 14.0, 1.0);

    /**
     * The logger.
     */
    private static final Logger log = LoggerFactory.getLogger(JFreeChartUtils.class);

    /**
     * Maps a long value to its corresponding {@link Second} object.
     */
    private static final Map<Long, Second> secondsCache = new HashMap<Long, Second>();

    /**
     * The watermark color.
     */
    private static final Color WATERMARK_COLOR = new Color(0xABABAB);

    /**
     * The watermark text.
     */
    private static final String WATERMARK_TEXT = "Xceptance LoadTest";

    /**
     * Default pixel scale factor applied when rendering charts in modern mode (2x HiDPI).
     */
    public static final double DEFAULT_MODERN_CHART_SCALE_FACTOR = 2.0;

    /**
     * Pixel scale factor applied when rendering charts in modern mode (default: 2.0, must be >= 1.0).
     */
    private static volatile double modernChartScaleFactor = DEFAULT_MODERN_CHART_SCALE_FACTOR;

    /**
     * Default WebP compression factor (0 = fastest compression, 1 = highest compression).
     */
    public static final float DEFAULT_WEBP_COMPRESSION_FACTOR = 0.5f;

    /**
     * The compression factor, to use when creating WebP images, where 0 is fastest compression and 1 is highest
     * compression (default: 0.5).
     */
    private static volatile float webpCompressionFactor = DEFAULT_WEBP_COMPRESSION_FACTOR;

    /**
     * Hard maximum pixel dimension (width or height) supported by the WebP format specification.
     */
    static final int MAX_WEBP_DIMENSION = 16_383;

    /**
     * The replacement value for negative/0 values when making a series fit for logarithmic axes.
     */
    static final double MIN_VALUE_FOR_LOGARITHMIC_AXES = 0.00000001;

    static boolean isLogarithmicRangeAxis(final XYPlot plot, final XYDataset dataset)
    {
        if (plot == null)
        {
            return false;
        }
        if (dataset != null)
        {
            final int idx = plot.indexOf(dataset);
            if (idx >= 0)
            {
                return plot.getRangeAxisForDataset(idx) instanceof LogarithmicAxis;
            }
        }
        return plot.getRangeAxis() instanceof LogarithmicAxis;
    }

    static Range clampRangeForLogarithmicAxis(final Range range, final XYPlot plot, final XYDataset dataset)
    {
        if (range != null && range.getLowerBound() <= 0.0 && isLogarithmicRangeAxis(plot, dataset))
        {
            return new Range(MIN_VALUE_FOR_LOGARITHMIC_AXES, Math.max(MIN_VALUE_FOR_LOGARITHMIC_AXES, range.getUpperBound()));
        }
        return range;
    }

    /**
     * Creates a new line plot and adds it to the given chart.
     *
     * @param chart
     *            the chart to modify
     * @param rangeAxisTitle
     *            the title shown at the plot's range axis
     * @param dataset
     *            the data to show
     * @see #createCombinedPlotChart(String, long, long)
     */
    public static void addLinePlotToCombinedPlotChart(final JFreeChart chart, final String rangeAxisTitle, final XYDataset dataset)
    {
        final CombinedDomainXYPlot combinedPlot = ((CombinedDomainXYPlot) chart.getPlot());

        // choose a color set
        final int subPlotCount = combinedPlot.getSubplots().size();
        final int decider = subPlotCount % 3;
        final ColorSet colorSet = decider == 0 ? ColorSet.A : decider == 1 ? ColorSet.B : ColorSet.C;

        // create and add plot
        final XYPlot plot = createLinePlot(dataset, null, rangeAxisTitle, colorSet);
        combinedPlot.add(plot, 1);
    }

    /**
     * Caps a plot at the given value on the range axis and draws a cap marker. Optionally, a cap item can be added to
     * the legend.
     *
     * @param plot
     *            the plot to cap
     * @param cappingValue
     *            the value to cap the plot at (must be greater than 0 to take effect)
     * @param addLegendItem
     *            whether to add a legend item for the cap
     */
    public static void capPlot(final XYPlot plot, final int cappingValue, final boolean addLegendItem)
    {
        // cap the plot if necessary
        if (cappingValue > 0)
        {
            // cap the plot
            plot.getRangeAxis().setUpperBound(cappingValue);

            // draw a cap marker
            final Marker capMarker = new ValueMarker(cappingValue);
            capMarker.setAlpha(1.0f);
            capMarker.setPaint(COLOR_CAP);
            capMarker.setStroke(new BasicStroke(4.0f));
            plot.addRangeMarker(capMarker);

            // add a cap legend item
            if (addLegendItem)
            {
                final LegendItemCollection legendItems = plot.getLegendItems();

                final LegendItem capLegendItem = new LegendItem("Cap", COLOR_CAP);
                capLegendItem.setShape(new Rectangle2D.Double(-7.0, 0.0, 14.0, 2.0));
                legendItems.add(capLegendItem);

                plot.setFixedLegendItems(legendItems);
            }
        }
    }

    /**
     * Creates an average chart with the moving average, the median, the mean, and (optional) additional moving
     * averages, but not the actual values.
     *
     * @param seriesName
     *            the name of the series
     * @param chartTitle
     *            the title of the chart
     * @param yAxisTitle
     *            the title of the range axis
     * @param valueSeries
     *            the value series
     * @param averageValueSeries
     *            the average value series
     * @param median
     *            the median of the values in the value series
     * @param mean
     *            the mean of the values in the value series
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @param additionalAverageValueSeriesList
     *            list of additional average value series to add to the chart
     */
    public static JFreeChart createAverageLineChart(final String seriesName, final String chartTitle, final String yAxisTitle,
                                                    final TimeSeries valueSeries, final TimeSeries averageValueSeries, final double median,
                                                    final double mean, final long startTime, final long endTime,
                                                    final List<TimeSeries> additionalAverageValueSeriesList)
    {
        if (modernChartStyle)
        {
            return createModernAverageLineChart(seriesName, chartTitle, yAxisTitle, valueSeries, averageValueSeries, median, mean,
                                                startTime, endTime, additionalAverageValueSeriesList);
        }

        final TimeSeries medianSeries = new TimeSeries(seriesName + " Median");
        final TimeSeries meanSeries = new TimeSeries(seriesName + " Mean");

        final TimeSeriesCollection seriesCollection = new TimeSeriesCollection();
        seriesCollection.addSeries(averageValueSeries);
        seriesCollection.addSeries(medianSeries);
        seriesCollection.addSeries(meanSeries);

        // only add graphs for median / mean if there are some values
        final int count = valueSeries.getItemCount();
        if (count > 1)
        {
            final TimeSeriesDataItem firstItem = valueSeries.getDataItem(0);
            final TimeSeriesDataItem lastItem = valueSeries.getDataItem(count - 1);

            medianSeries.add(firstItem.getPeriod(), median);
            medianSeries.add(lastItem.getPeriod(), median);

            meanSeries.add(firstItem.getPeriod(), mean);
            meanSeries.add(lastItem.getPeriod(), mean);
        }

        // add additional averages if there are any
        if (additionalAverageValueSeriesList != null)
        {
            // don't add more than the allowed maximum of additional averages
            final int maxAdditionalAveragesCount = Math.min(additionalAverageValueSeriesList.size(),
                                                            XltConstants.REPORT_CHART_MAX_ADDITIONAL_AVERAGES);
            for (int i = 0; i < maxAdditionalAveragesCount; i++)
            {
                seriesCollection.addSeries(additionalAverageValueSeriesList.get(i));
            }
        }

        // create and customize the chart
        final JFreeChart chart = createLineChart(chartTitle, yAxisTitle, seriesCollection, startTime, endTime, ColorSet.AVERAGES);

        final NumberAxis axis = (NumberAxis) chart.getXYPlot().getRangeAxis();
        axis.setAutoRangeIncludesZero(false);
        axis.setStandardTickUnits(NumberAxis.createStandardTickUnits());

        return chart;
    }

    private static final Color[] MODERN_ADDITIONAL_AVERAGE_COLORS =
        {
            new Color(0x10B981), // emerald-500
            new Color(0xF59E0B), // amber-500
            new Color(0x8B5CF6), // violet-500
            new Color(0x06B6D4), // cyan-500
            new Color(0xF43F5E)  // rose-500
        };

    private static final Color MODERN_AVG_MEAN_COLOR = new Color(0x0284C7); // sky-600

    private static final Color MODERN_AVG_MEAN_TEXT_COLOR = new Color(0x0369A1); // sky-700

    private static final Color MODERN_AVG_MEDIAN_COLOR = new Color(0x475569); // slate-600

    private static final Color MODERN_AVG_MEDIAN_TEXT_COLOR = new Color(0x334155); // slate-700

    private static final BasicStroke MODERN_AVG_PRIMARY_STROKE = new BasicStroke(1.85f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final BasicStroke MODERN_AVG_SECONDARY_STROKE = new BasicStroke(1.15f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

    private static final BasicStroke MODERN_AVG_SECONDARY_LEGEND_STROKE = new BasicStroke(1.25f, BasicStroke.CAP_ROUND,
                                                                                          BasicStroke.JOIN_ROUND);

    private static final BasicStroke MODERN_AVG_MEAN_STROKE = new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0f,
                                                                              new float[] { 6.0f, 4.0f }, 0.0f);

    private static final BasicStroke MODERN_AVG_MEDIAN_STROKE = new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0f,
                                                                                new float[] { 3.0f, 3.0f }, 0.0f);

    private static final Line2D MODERN_AVG_LEGEND_LINE = new Line2D.Double(-9.0, 0.0, 9.0, 0.0);

    private static final Pattern MOVING_AVG_WINDOW_PATTERN = Pattern.compile("\\((\\d+(?:\\.\\d+)?)\\s*(%|ms|s|m|h)\\)\\s*$");

    private static final Pattern BRACKET_UNIT_PATTERN = Pattern.compile("\\[([^\\]]+)\\]");

    /**
     * Modern-style moving averages chart: highlights the primary common moving average on top with a subtle halo,
     * softens additional moving averages behind it, renders static Mean and Median benchmarks as dashed reference
     * lines with right-edge value pills, and orders the legend logically (moving averages ascending, then Mean/Median).
     */
    private static JFreeChart createModernAverageLineChart(final String seriesName, final String chartTitle, final String yAxisTitle,
                                                           final TimeSeries valueSeries, final TimeSeries averageValueSeries,
                                                           final double median, final double mean, final long startTime,
                                                           final long endTime, final List<TimeSeries> additionalAverageValueSeriesList)
    {
        final String meanLabel = seriesName + " Mean";
        final String medianLabel = seriesName + " Median";

        final TimeSeries meanSeries = new TimeSeries(meanLabel);
        final TimeSeries medianSeries = new TimeSeries(medianLabel);

        final int count = valueSeries != null ? valueSeries.getItemCount() : 0;
        final boolean hasSummaryRefs = count > 1;
        if (hasSummaryRefs)
        {
            final RegularTimePeriod refStart;
            final RegularTimePeriod refEnd;
            if (endTime > startTime)
            {
                refStart = new FixedMillisecond(startTime);
                refEnd = new FixedMillisecond(endTime);
            }
            else
            {
                refStart = valueSeries.getDataItem(0).getPeriod();
                refEnd = valueSeries.getDataItem(count - 1).getPeriod();
            }

            meanSeries.add(refStart, mean);
            meanSeries.add(refEnd, mean);

            medianSeries.add(refStart, median);
            medianSeries.add(refEnd, median);
        }

        final DateAxis timeAxis = createTimeAxis(startTime, endTime);
        final NumberAxis rangeAxis = createNumberAxis(yAxisTitle);
        rangeAxis.setAutoRangeIncludesZero(false);
        rangeAxis.setStandardTickUnits(NumberAxis.createStandardTickUnits());

        final String unit = extractBracketUnit(yAxisTitle);
        final ModernAverageReferencePlot plot = new ModernAverageReferencePlot(timeAxis, rangeAxis, hasSummaryRefs, mean, median, unit);
        plot.setDatasetRenderingOrder(DatasetRenderingOrder.REVERSE);

        int slot = 0;

        // Collect legend entries for moving averages so we can sort them logically (e.g. 2%, 5%, 10%)
        final List<AverageLegendEntry> movingAvgEntries = new ArrayList<>();

        // Layer 0 (front): Primary moving average with subtle white halo
        if (averageValueSeries != null)
        {
            final ModernHaloLineRenderer primaryRenderer = new ModernHaloLineRenderer(MODERN_COLOR_MOVING_AVERAGE, 255, 1.85f,
                                                                                      MODERN_CURVE_HALO, 2.8f);
            plot.setDataset(slot, new TimeSeriesCollection(averageValueSeries));
            plot.setRenderer(slot, primaryRenderer);
            slot++;

            final String key = averageValueSeries.getKey() != null ? averageValueSeries.getKey().toString() : seriesName + " Average";
            movingAvgEntries.add(new AverageLegendEntry(key, MODERN_COLOR_MOVING_AVERAGE, MODERN_AVG_PRIMARY_STROKE, 0));
        }

        // Layer 1 (middle): Additional moving averages, slightly thinner and softer so primary stands out
        if (additionalAverageValueSeriesList != null && !additionalAverageValueSeriesList.isEmpty())
        {
            final int maxAdditional = Math.min(additionalAverageValueSeriesList.size(), XltConstants.REPORT_CHART_MAX_ADDITIONAL_AVERAGES);
            final TimeSeriesCollection additionalCollection = new TimeSeriesCollection();
            final XYLineAndShapeRenderer additionalRenderer = new XYLineAndShapeRenderer(true, false);
            additionalRenderer.setLegendLine(MODERN_AVG_LEGEND_LINE);

            for (int i = 0; i < maxAdditional; i++)
            {
                final TimeSeries extraSeries = additionalAverageValueSeriesList.get(i);
                if (extraSeries == null)
                {
                    continue;
                }
                final int seriesIdx = additionalCollection.getSeriesCount();
                additionalCollection.addSeries(extraSeries);

                final Color baseColor = MODERN_ADDITIONAL_AVERAGE_COLORS[i % MODERN_ADDITIONAL_AVERAGE_COLORS.length];
                final Color softPlotColor = new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), 180);
                additionalRenderer.setSeriesPaint(seriesIdx, softPlotColor);
                additionalRenderer.setSeriesStroke(seriesIdx, MODERN_AVG_SECONDARY_STROKE);

                final String key = extraSeries.getKey() != null ? extraSeries.getKey().toString() : (seriesName + " Average " + (i + 1));
                movingAvgEntries.add(new AverageLegendEntry(key, baseColor, MODERN_AVG_SECONDARY_LEGEND_STROKE, i + 1));
            }

            if (additionalCollection.getSeriesCount() > 0)
            {
                plot.setDataset(slot, additionalCollection);
                plot.setRenderer(slot, additionalRenderer);
                slot++;
            }
        }

        // Layer 2 (back): Subtle dashed Mean & Median static reference benchmarks
        final TimeSeriesCollection refCollection = new TimeSeriesCollection();
        refCollection.addSeries(meanSeries);
        refCollection.addSeries(medianSeries);

        final XYLineAndShapeRenderer refRenderer = new XYLineAndShapeRenderer(true, false);
        refRenderer.setLegendLine(MODERN_AVG_LEGEND_LINE);
        refRenderer.setSeriesPaint(0, new Color(MODERN_AVG_MEAN_COLOR.getRed(), MODERN_AVG_MEAN_COLOR.getGreen(),
                                                MODERN_AVG_MEAN_COLOR.getBlue(), 175));
        refRenderer.setSeriesStroke(0, MODERN_AVG_MEAN_STROKE);
        refRenderer.setSeriesPaint(1, new Color(MODERN_AVG_MEDIAN_COLOR.getRed(), MODERN_AVG_MEDIAN_COLOR.getGreen(),
                                                MODERN_AVG_MEDIAN_COLOR.getBlue(), 175));
        refRenderer.setSeriesStroke(1, MODERN_AVG_MEDIAN_STROKE);

        plot.setDataset(slot, refCollection);
        plot.setRenderer(slot, refRenderer);

        // Sort moving average legend items by window size (e.g. 2%, 5%, 10%, then time windows), followed by Mean & Median
        movingAvgEntries.sort(Comparator.comparingInt(AverageLegendEntry::sortGroup)
                                        .thenComparingDouble(AverageLegendEntry::sortValue)
                                        .thenComparingInt(AverageLegendEntry::originalOrder));

        final LegendItemCollection legendItems = new LegendItemCollection();
        for (final AverageLegendEntry entry : movingAvgEntries)
        {
            legendItems.add(createLineLegendItem(entry.label, entry.color, entry.stroke));
        }
        legendItems.add(createLineLegendItem(meanLabel, MODERN_AVG_MEAN_COLOR, MODERN_AVG_MEAN_STROKE));
        legendItems.add(createLineLegendItem(medianLabel, MODERN_AVG_MEDIAN_COLOR, MODERN_AVG_MEDIAN_STROKE));
        plot.setFixedLegendItems(legendItems);

        return createChart(chartTitle, plot);
    }

    private static LegendItem createLineLegendItem(final String label, final Color color, final BasicStroke stroke)
    {
        return new LegendItem(label, label, null, null, false, MODERN_AVG_LEGEND_LINE, false, color, false, color, stroke, true,
                              MODERN_AVG_LEGEND_LINE, stroke, color);
    }

    static String extractBracketUnit(final String axisTitle)
    {
        if (axisTitle == null || axisTitle.isBlank())
        {
            return "";
        }
        final Matcher matcher = BRACKET_UNIT_PATTERN.matcher(axisTitle);
        String unit = "";
        while (matcher.find())
        {
            unit = matcher.group(1).trim();
        }
        return unit;
    }

    static String formatReferenceBadgeValue(final double value, final String unit)
    {
        final double abs = Math.abs(value);
        final DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.US);
        final DecimalFormat fmt;
        if (abs >= 100.0 || abs == 0.0)
        {
            fmt = new DecimalFormat("#,##0", symbols);
        }
        else if (abs >= 10.0)
        {
            fmt = new DecimalFormat("#,##0.#", symbols);
        }
        else
        {
            fmt = new DecimalFormat("0.##", symbols);
        }
        final String formatted = fmt.format(abs == 0.0 ? 0.0 : value);
        return (unit != null && !unit.isEmpty()) ? (formatted + " " + unit) : formatted;
    }

    private static final class AverageLegendEntry
    {
        final String label;

        final Color color;

        final BasicStroke stroke;

        final int originalOrder;

        final int sortGroup;

        final double sortValue;

        AverageLegendEntry(final String label, final Color color, final BasicStroke stroke, final int originalOrder)
        {
            this.label = label;
            this.color = color;
            this.stroke = stroke;
            this.originalOrder = originalOrder;

            final Matcher m = label != null ? MOVING_AVG_WINDOW_PATTERN.matcher(label) : null;
            if (m != null && m.find())
            {
                final double v = java.lang.Double.parseDouble(m.group(1));
                final String unit = m.group(2);
                if ("%".equals(unit))
                {
                    this.sortGroup = 0;
                    this.sortValue = v;
                }
                else
                {
                    this.sortGroup = 1;
                    this.sortValue = switch (unit)
                    {
                        case "ms" -> v * 0.001;
                        case "s" -> v;
                        case "m" -> v * 60.0;
                        case "h" -> v * 3600.0;
                        default -> v;
                    };
                }
            }
            else
            {
                this.sortGroup = 2;
                this.sortValue = originalOrder;
            }
        }

        int sortGroup()
        {
            return sortGroup;
        }

        double sortValue()
        {
            return sortValue;
        }

        int originalOrder()
        {
            return originalOrder;
        }
    }

    /**
     * Modern {@link XYPlot} subclass for Moving Averages charts that paints compact right-edge value pills
     * ({@code Mean ...}, {@code Median ...}) aligned with the static reference lines, with collision avoidance
     * when Mean and Median are close together.
     */
    static final class ModernAverageReferencePlot extends XYPlot
    {
        private static final long serialVersionUID = 1L;

        private static final Color PILL_BG = new Color(255, 255, 255, 232);

        private final boolean showReferenceLabels;

        private final double meanValue;

        private final double medianValue;

        private final String unit;

        ModernAverageReferencePlot(final ValueAxis domainAxis, final ValueAxis rangeAxis, final boolean showReferenceLabels,
                                   final double meanValue, final double medianValue, final String unit)
        {
            super(null, domainAxis, rangeAxis, null);
            this.showReferenceLabels = showReferenceLabels;
            this.meanValue = meanValue;
            this.medianValue = medianValue;
            this.unit = unit != null ? unit : "";
        }

        @Override
        public void drawAnnotations(final Graphics2D g2, final Rectangle2D dataArea, final org.jfree.chart.plot.PlotRenderingInfo info)
        {
            super.drawAnnotations(g2, dataArea, info);
            if (!showReferenceLabels || dataArea == null || dataArea.getWidth() < 80.0 || dataArea.getHeight() < 36.0)
            {
                return;
            }
            final ValueAxis rangeAxis = getRangeAxis();
            if (rangeAxis == null)
            {
                return;
            }

            final boolean hasMean = java.lang.Double.isFinite(meanValue);
            final boolean hasMedian = java.lang.Double.isFinite(medianValue);
            if (!hasMean && !hasMedian)
            {
                return;
            }

            final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
            final Object prevTextAa = g2.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
            final java.awt.Stroke prevStroke = g2.getStroke();
            final Font prevFont = g2.getFont();
            try
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                final Font badgeFont = MODERN_CHART_THEME.getSmallFont().deriveFont(Font.BOLD, 9.5f);
                g2.setFont(badgeFont);
                final FontMetrics fm = g2.getFontMetrics();
                final double pillHeight = fm.getAscent() + fm.getDescent() + 4.0;
                final double halfH = pillHeight * 0.5;
                final double minCenterY = dataArea.getMinY() + halfH + 2.0;
                final double maxCenterY = dataArea.getMaxY() - halfH - 2.0;
                final double minGap = pillHeight + 3.0;

                final List<RefPill> pills = new ArrayList<>(2);
                if (hasMean)
                {
                    final double rawY = rangeAxis.valueToJava2D(meanValue, dataArea, getRangeAxisEdge());
                    pills.add(new RefPill("Mean " + formatReferenceBadgeValue(meanValue, unit), rawY, MODERN_AVG_MEAN_TEXT_COLOR,
                                          MODERN_AVG_MEAN_COLOR));
                }
                if (hasMedian)
                {
                    final double rawY = rangeAxis.valueToJava2D(medianValue, dataArea, getRangeAxisEdge());
                    pills.add(new RefPill("Median " + formatReferenceBadgeValue(medianValue, unit), rawY, MODERN_AVG_MEDIAN_TEXT_COLOR,
                                          MODERN_AVG_MEDIAN_COLOR));
                }

                // Clamp individual targets first, then resolve overlap between the two pills cleanly
                for (final RefPill p : pills)
                {
                    p.centerY = Math.max(minCenterY, Math.min(maxCenterY, p.rawY));
                }
                if (pills.size() == 2)
                {
                    pills.sort(Comparator.comparingDouble(p -> p.rawY));
                    final RefPill top = pills.get(0);
                    final RefPill bottom = pills.get(1);
                    if (bottom.centerY - top.centerY < minGap)
                    {
                        final double mid = (top.centerY + bottom.centerY) * 0.5;
                        top.centerY = mid - minGap * 0.5;
                        bottom.centerY = mid + minGap * 0.5;

                        if (top.centerY < minCenterY)
                        {
                            top.centerY = minCenterY;
                            bottom.centerY = Math.min(maxCenterY, top.centerY + minGap);
                        }
                        else if (bottom.centerY > maxCenterY)
                        {
                            bottom.centerY = maxCenterY;
                            top.centerY = Math.max(minCenterY, bottom.centerY - minGap);
                        }
                    }
                }

                final double padX = 5.5;
                final double rightX = dataArea.getMaxX() - 6.0;
                final BasicStroke borderStroke = new BasicStroke(0.8f);

                for (final RefPill p : pills)
                {
                    final int textW = fm.stringWidth(p.text);
                    final double pillW = textW + padX * 2.0;
                    final double pillX = rightX - pillW;
                    final double pillY = p.centerY - halfH;

                    final RoundRectangle2D pill = new RoundRectangle2D.Double(pillX, pillY, pillW, pillHeight, 6.0, 6.0);
                    g2.setPaint(PILL_BG);
                    g2.fill(pill);

                    g2.setPaint(new Color(p.borderColor.getRed(), p.borderColor.getGreen(), p.borderColor.getBlue(), 120));
                    g2.setStroke(borderStroke);
                    g2.draw(pill);

                    final float textX = (float) (pillX + padX);
                    final float textY = (float) (pillY + (pillHeight - fm.getHeight()) * 0.5 + fm.getAscent());
                    g2.setPaint(p.textColor);
                    g2.drawString(p.text, textX, textY);
                }
            }
            finally
            {
                g2.setFont(prevFont);
                g2.setStroke(prevStroke);
                if (prevAa != null)
                {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
                }
                if (prevTextAa != null)
                {
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, prevTextAa);
                }
            }
        }

        private static final class RefPill
        {
            final String text;

            final double rawY;

            final Color textColor;

            final Color borderColor;

            double centerY;

            RefPill(final String text, final double rawY, final Color textColor, final Color borderColor)
            {
                this.text = text;
                this.rawY = rawY;
                this.textColor = textColor;
                this.borderColor = borderColor;
                this.centerY = rawY;
            }
        }
    }

    /**
     * Creates a new bar chart.
     *
     * @param chartTitle
     *            the chart title
     * @param dataset
     *            the data to show
     * @param rangeAxisTitle
     *            the title of the range
     * @param barColor
     *            the bar color
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @return the chart
     */
    public static JFreeChart createBarChart(final String chartTitle, final XYDataset dataset, final String rangeAxisTitle,
                                            final Color barColor, final long startTime, final long endTime)
    {
        final DateAxis timeAxis = createTimeAxis(startTime, endTime);
        final XYPlot barPlot = createBarPlot(dataset, timeAxis, rangeAxisTitle, barColor);

        return createChart(chartTitle, barPlot);
    }

    /**
     * Creates a new bar chart.
     *
     * @param chartTitle
     *            the chart title
     * @param dataset
     *            the data to show
     * @param rangeAxisTitle
     *            the title of the range
     * @param barColor
     *            the bar color
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @param createLegend
     *            enable or disable the creation of a chart legend
     * @return the chart
     */
    public static JFreeChart createBarChart(final String chartTitle, final XYDataset dataset, final String rangeAxisTitle,
                                            final Color barColor, final long startTime, final long endTime, boolean createLegend,
                                            boolean createTimeAxis)
    {
        DateAxis timeAxis = new DateAxis();
        if (createTimeAxis)
        {
            timeAxis = createTimeAxis(startTime, endTime);
        }
        updateDateAxisMinMaxTime(timeAxis, startTime, endTime);

        NumberAxis rangeAxis = new NumberAxis();
        if (rangeAxisTitle != null)
        {
            rangeAxis = new NumberAxis(rangeAxisTitle);
        }
        rangeAxis.setStandardTickUnits(NumberAxis.createIntegerTickUnits());

        final XYPlot barPlot = createBarPlot(dataset, timeAxis, rangeAxis, barColor);

        return new JFreeChart(chartTitle, JFreeChart.DEFAULT_TITLE_FONT, barPlot, createLegend);
    }

    /**
     * Creates a new bar plot with standard settings applied (number axis set).
     *
     * @param dataset
     *            the data to show
     * @param domainAxis
     *            the domain axis (may be <code>null</code> if no axis is to be shown)
     * @param rangeAxis
     *            the range axis (may be <code>null</code> if no axis is to be shown)
     * @param barColor
     *            the bar color
     * @return the bar plot
     */
    public static XYPlot createBarPlot(final XYDataset dataset, final ValueAxis domainAxis, ValueAxis rangeAxis, final Color barColor)
    {
        return new XYPlot(dataset, domainAxis, rangeAxis, createBarRenderer(barColor));
    }

    /**
     * Creates a new bar plot with standard settings applied (number axis set).
     *
     * @param dataset
     *            the data to show
     * @param domainAxis
     *            the domain axis (may be <code>null</code> if no axis is to be shown)
     * @param rangeAxisTitle
     *            the title of the range axis
     * @param barColor
     *            the bar color
     * @return the bar plot
     */
    public static XYPlot createBarPlot(final XYDataset dataset, final ValueAxis domainAxis, final String rangeAxisTitle,
                                       final Color barColor)
    {
        return new XYPlot(dataset, domainAxis, createNumberAxis(rangeAxisTitle), createBarRenderer(barColor));
    }

    /**
     * Creates a new bar renderer with standard settings applied (no shadow).
     *
     * @param barColor
     *            the bar color
     * @return the bar renderer
     */
    public static XYBarRenderer createBarRenderer(final Color barColor)
    {
        return createImpulseBarRenderer(barColor, 0.0);
    }

    /**
     * Creates a bar renderer with an optional minimum logical bar width in modern mode (useful for sparse impulse
     * events such as Full GC pauses that would otherwise appear as sub-pixel hairlines on HiDPI charts).
     *
     * @param barColor
     *            the bar color
     * @param logicalBarWidth
     *            desired bar width in logical pixels ({@code <= 0} keeps the 1-physical-pixel hairline default)
     * @return the bar renderer
     */
    public static XYBarRenderer createImpulseBarRenderer(final Color barColor, final double logicalBarWidth)
    {
        final XYBarRenderer barRenderer = modernChartStyle ? new ModernThinBarRenderer(logicalBarWidth) : new XYBarRenderer();
        barRenderer.setBarPainter(new StandardXYBarPainter());
        barRenderer.setSeriesPaint(0, barColor);
        barRenderer.setShadowVisible(false);

        return barRenderer;
    }

    /**
     * Number axis with an explicit series-matched label and tick-label tint that survives {@link XltChartTheme}
     * application on dual-axis plots.
     */
    static final class TintedNumberAxis extends NumberAxis
    {
        private static final long serialVersionUID = 1L;

        private final Color modernPaint;

        private final Color classicPaint;

        TintedNumberAxis(final String label, final Color modernPaint, final Color classicPaint)
        {
            super(label);
            this.modernPaint = modernPaint;
            this.classicPaint = classicPaint;
            setStandardTickUnits(NumberAxis.createIntegerTickUnits());
        }

        Color getTintPaint(final boolean modern)
        {
            return modern ? modernPaint : classicPaint;
        }
    }

    /**
     * Creates a compact 2-panel combined chart for agent memory usage and garbage collection times:
     * <ul>
     * <li>Top panel (weight 2): heap usage series in MB</li>
     * <li>Bottom panel (weight 1): Minor GC time line on the left axis, plus Full GC pause time as impulse bars on a
     * color-coded secondary right axis only when Full GCs actually occurred</li>
     * </ul>
     *
     * @param chartTitle
     *            the chart title
     * @param memoryCollection
     *            the heap usage time series collection (MB)
     * @param minorGcSeries
     *            the minor GC pause time series (ms)
     * @param fullGcSeries
     *            the full GC pause time series (ms, peak per bucket)
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @return the combined chart
     */
    public static JFreeChart createCombinedMemoryAndGcChart(final String chartTitle, final XYDataset memoryCollection,
                                                            final TimeSeries minorGcSeries, final TimeSeries fullGcSeries,
                                                            final long startTime, final long endTime)
    {
        final CombinedDomainXYPlot combinedPlot = createCombinedPlot(startTime, endTime);

        // Top panel: Memory Usage [MB]
        final XYPlot memoryPlot = createLinePlot(memoryCollection, null, "Memory Usage [MB]", ColorSet.A);
        combinedPlot.add(memoryPlot, 2);

        // Extract non-zero Full GC pauses so healthy runs omit the empty secondary axis and baseline clutter
        final String fullGcKey = fullGcSeries != null ? String.valueOf(fullGcSeries.getKey()) : "Full GC time";
        final TimeSeries positiveFullGcSeries = new TimeSeries(fullGcKey);
        if (fullGcSeries != null)
        {
            for (int i = 0; i < fullGcSeries.getItemCount(); i++)
            {
                final TimeSeriesDataItem item = fullGcSeries.getDataItem(i);
                final Number val = item.getValue();
                if (val != null && val.doubleValue() > 0.0)
                {
                    positiveFullGcSeries.addOrUpdate(item.getPeriod(), val);
                }
            }
        }
        final boolean hasFullGc = !positiveFullGcSeries.isEmpty();

        // Bottom panel: Minor GC (left axis) + optional Full GC impulse bars (right axis when Full GCs occurred)
        final NumberAxis minorGcAxis = hasFullGc
                                       ? new TintedNumberAxis("Minor GC Time [ms]", new Color(0xB45309), new Color(0xB45309))
                                       : createNumberAxis("Minor GC Time [ms]");
        final XYPlot gcPlot = new XYPlot(new TimeSeriesCollection(minorGcSeries), null, minorGcAxis,
                                         createLineRenderer(MoreColors.ORANGE.getColor()));

        if (hasFullGc)
        {
            final NumberAxis fullGcAxis = new TintedNumberAxis("Full GC Time [ms]", new Color(0xDC2626), COLOR_ERROR);
            gcPlot.setRangeAxis(1, fullGcAxis);
            gcPlot.setRangeAxisLocation(1, AxisLocation.BOTTOM_OR_RIGHT);
            gcPlot.setDataset(1, new TimeSeriesCollection(positiveFullGcSeries));
            gcPlot.mapDatasetToRangeAxis(1, 1);
            gcPlot.setRenderer(1, createImpulseBarRenderer(COLOR_ERROR, 2.5));
            gcPlot.setDatasetRenderingOrder(DatasetRenderingOrder.FORWARD);
        }
        else
        {
            // Keep a calm legend indicator confirming Full GC was monitored and had zero pauses without adding an empty axis
            final TimeSeries emptyFullGcSeries = new TimeSeries(fullGcKey + " (none)");
            gcPlot.setDataset(1, new TimeSeriesCollection(emptyFullGcSeries));
            gcPlot.mapDatasetToRangeAxis(1, 0);
            gcPlot.setRenderer(1, createImpulseBarRenderer(MoreColors.LIGHT_GRAY.getColor(), 2.5));
        }

        combinedPlot.add(gcPlot, 1);

        return createChart(chartTitle, combinedPlot);
    }

    /**
     * Creates a single-panel dual-axis chart combining transaction {@code Concurrent Users} (left axis, royal-blue
     * moving average line) and {@code Arrival Rate [1/h]} (right axis, amber-orange moving average line with crisp
     * halo) so user-pool saturation and arrival-rate divergence are immediately visible together.
     *
     * @param chartTitle
     *            the chart title
     * @param concurrentUsersAvgSeries
     *            smoothed concurrent users time series
     * @param arrivalRateAvgSeries
     *            smoothed arrival rate time series ({@code [1/h]})
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @return the combined dual-axis chart
     */
    public static JFreeChart createArrivalRateAndConcurrentUsersChart(final String chartTitle, final TimeSeries concurrentUsersAvgSeries,
                                                                      final TimeSeries arrivalRateAvgSeries, final long startTime,
                                                                      final long endTime)
    {
        final Color usersColor = MODERN_COLOR_MOVING_AVERAGE;
        final Color arrivalLineColor = new Color(0xD97706);
        final Color arrivalAxisColor = new Color(0xB45309);

        final DateAxis timeAxis = createTimeAxis(startTime, endTime);

        final NumberAxis usersAxis = new TintedNumberAxis("Concurrent Users", usersColor, usersColor);
        usersAxis.setUpperMargin(0.12);
        if (!hasPositiveValues(concurrentUsersAvgSeries))
        {
            usersAxis.setRange(0.0, 1.0);
        }

        final NumberAxis arrivalAxis = new TintedNumberAxis("Arrival Rate [1/h]", arrivalAxisColor, arrivalAxisColor);
        arrivalAxis.setUpperMargin(0.12);
        if (!hasPositiveValues(arrivalRateAvgSeries))
        {
            arrivalAxis.setRange(0.0, 1.0);
        }

        final TimeSeriesCollection usersCollection = new TimeSeriesCollection(concurrentUsersAvgSeries);
        final TimeSeriesCollection arrivalCollection = new TimeSeriesCollection(arrivalRateAvgSeries);

        // Dataset 0: crisp Concurrent Users moving-average line on left axis
        final ModernHaloLineRenderer usersLineRenderer = new ModernHaloLineRenderer(usersColor, 1.5f, MODERN_CURVE_HALO, 2.6f);
        usersLineRenderer.setLegendLine(LEGEND_LINE_SHAPE);
        final XYPlot plot = new XYPlot(usersCollection, timeAxis, usersAxis, usersLineRenderer);

        // Dataset 1: crisp Arrival Rate moving-average line on color-matched right axis
        final ModernHaloLineRenderer arrivalLineRenderer = new ModernHaloLineRenderer(arrivalLineColor, 1.6f, MODERN_CURVE_HALO, 2.8f);
        arrivalLineRenderer.setLegendLine(LEGEND_LINE_SHAPE);
        plot.setRangeAxis(1, arrivalAxis);
        plot.setRangeAxisLocation(1, AxisLocation.BOTTOM_OR_RIGHT);
        plot.setDataset(1, arrivalCollection);
        plot.mapDatasetToRangeAxis(1, 1);
        plot.setRenderer(1, arrivalLineRenderer);

        plot.setDatasetRenderingOrder(DatasetRenderingOrder.FORWARD);

        return createChart(chartTitle, plot);
    }

    /**
     * Creates a basic line chart with only a time axis.
     *
     * @param chartTitle
     *            the chart title
     * @param timeAxisTitle
     *            the x-axis title
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @return the chart
     * @see #setAxisTimeSeriesCollection(JFreeChart, int, String, List)
     */
    public static JFreeChart createBasicLineChart(final String chartTitle, final String timeAxisTitle, final long startTime,
                                                  final long endTime)
    {
        final DateAxis timeAxis = createTimeAxis(timeAxisTitle, startTime, endTime);
        final XYLineAndShapeRenderer lineRenderer = createLineRenderer(ColorSet.A);

        final XYPlot plot = new XYPlot(null, timeAxis, null, lineRenderer);

        return createChart(chartTitle, plot);
    }

    /**
     * Creates chart with the given title set and the passed plot embedded.
     *
     * @param chartTitle
     *            the chart title
     * @param plot
     *            the plot
     * @return the chart
     */
    public static JFreeChart createChart(final String chartTitle, final Plot plot)
    {
        final JFreeChart jfreechart = new JFreeChart(chartTitle, plot);

        return jfreechart;
    }

    /**
     * Creates a combined plot with standard settings applied (time axis).
     *
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @return the combined plot
     */
    public static CombinedDomainXYPlot createCombinedPlot(final long startTime, final long endTime)
    {
        final CombinedDomainXYPlot combinedPlot = new CombinedDomainXYPlot(createTimeAxis(startTime, endTime));
        combinedPlot.setGap(16.0);

        return combinedPlot;
    }

    /**
     * Creates an empty combined plot chart. Plots can later be added to this chart and will be shown one below the
     * other.
     *
     * @param chartTitle
     *            the chart title
     * @param startTime
     *            chart start time
     * @param endTime
     *            chart end time
     * @return the chart
     * @see {@link JFreeChartUtils#addLinePlotToCombinedPlotChart(JFreeChart, String, XYDataset)}
     */
    public static JFreeChart createCombinedPlotChart(final String chartTitle, final long startTime, final long endTime)
    {
        return createChart(chartTitle, createCombinedPlot(startTime, endTime));
    }

    /**
     * Creates a histogram plot for the given histogram series. The plot won't have any visible axes and is meant to be
     * combined with other plots.
     * 
     * @param histogramSeries
     *            the histogram series
     * @param range
     *            the range to show on the range axis
     * @param chartScale
     *            the chart scale to be used
     * @param plotCappingValue
     *            the value at which to cap the plot
     * @return the plot
     */
    public static XYPlot createHistogramPlot(final XYIntervalSeries histogramSeries, final Range range, final ChartScale chartScale,
                                             final int plotCappingValue)
    {
        return createHistogramPlot(histogramSeries, range, null, null, chartScale, plotCappingValue);
    }

    /**
     * Creates a histogram plot synchronized with a primary plot's range axis (including {@link ModernSplitRangeAxis}
     * split linear + log-compressed geometry when active).
     *
     * @param histogramSeries
     *            the default histogram series
     * @param referenceRangeAxis
     *            the primary plot's range axis
     * @param sourceSeries
     *            the primary runtime time series used to build high-resolution split-aligned bins when split
     * @param chartScale
     *            the chart scale to be used
     * @param plotCappingValue
     *            the value at which to cap the plot
     * @return the plot
     */
    public static XYPlot createHistogramPlot(final XYIntervalSeries histogramSeries, final ValueAxis referenceRangeAxis,
                                             final TimeSeries sourceSeries, final ChartScale chartScale, final int plotCappingValue)
    {
        final Range range = referenceRangeAxis.getRange();
        return createHistogramPlot(histogramSeries, range, referenceRangeAxis, sourceSeries, chartScale, plotCappingValue);
    }

    private static XYPlot createHistogramPlot(final XYIntervalSeries histogramSeries, final Range range, final ValueAxis referenceRangeAxis,
                                              final TimeSeries sourceSeries, final ChartScale chartScale, final int plotCappingValue)
    {
        final boolean modern = modernChartStyle;
        final ModernSplitRangeAxis splitRef = (modern && referenceRangeAxis instanceof ModernSplitRangeAxis sa) ? sa : null;

        final XYIntervalSeries baseSeries;
        if (splitRef != null && sourceSeries != null)
        {
            final XYIntervalSeries splitSeries = buildSplitHistogramSeries(sourceSeries, splitRef,
                                                                           histogramSeries.getKey() != null
                                                                                                            ? histogramSeries.getKey()
                                                                                                                             .toString()
                                                                                                            : "Distribution");
            baseSeries = (splitSeries != null) ? splitSeries : histogramSeries;
        }
        else
        {
            baseSeries = histogramSeries;
        }

        final XYIntervalSeries effectiveSeries = modern ? toSqrtHistogramSeries(baseSeries) : baseSeries;

        // adjust the series if necessary
        if (chartScale == ChartScale.LOGARITHMIC && splitRef == null)
        {
            adjustSeriesForLogarithmicAxes(effectiveSeries);
        }

        // data set
        final XYIntervalSeriesCollection dataset = new XYIntervalSeriesCollection();
        dataset.addSeries(effectiveSeries);

        // domain axis
        final ValueAxis domainAxis = new NumberAxis();
        domainAxis.setVisible(false);

        // bar renderer
        final XYBarRenderer barRenderer = modern ? new ModernHistogramBarRenderer() : createBarRenderer(COLOR_HISTOGRAM);
        if (modern)
        {
            barRenderer.setSeriesPaint(0, COLOR_HISTOGRAM);
            barRenderer.setSeriesVisibleInLegend(0, false);
        }
        barRenderer.setUseYInterval(true);

        // range axis & plot
        final XYPlot histogramPlot;
        if (splitRef != null)
        {
            final ModernSplitRangeAxis mirrorAxis = splitRef.createInvisibleMirror();
            histogramPlot = new ModernSplitXYPlot(dataset, domainAxis, mirrorAxis, barRenderer, true);
        }
        else
        {
            final NumberAxis rangeAxis = (chartScale == ChartScale.LOGARITHMIC) ? new LogarithmicAxis(null) : new NumberAxis();
            rangeAxis.setVisible(false);
            rangeAxis.setRange(range);
            histogramPlot = new XYPlot(dataset, domainAxis, rangeAxis, barRenderer);
        }
        histogramPlot.setDomainGridlinesVisible(false);
        capPlot(histogramPlot, plotCappingValue, true);

        return histogramPlot;
    }

    private static XYIntervalSeries buildSplitHistogramSeries(final TimeSeries sourceSeries, final ModernSplitRangeAxis splitAxis,
                                                              final String seriesKey)
    {
        final int n = sourceSeries.getItemCount();
        if (n == 0)
        {
            return null;
        }

        final long[] pooledBins = new long[SampleCountHistogram.BIN_COUNT];
        long totalCount = 0L;
        for (int i = 0; i < n; i++)
        {
            final TimeSeriesDataItem item = sourceSeries.getDataItem(i);
            if (item instanceof IntMinMaxTimeSeriesDataItem)
            {
                totalCount += adjustPercentilePool(item, pooledBins, 1);
            }
            else if (item.getValue() != null && java.lang.Double.isFinite(item.getValue().doubleValue()))
            {
                totalCount += adjustPercentilePool(item, pooledBins, 1);
            }
        }
        if (totalCount <= 0L)
        {
            return null;
        }
        return SampleCountHistogram.buildSplitHistogramSeries(seriesKey, pooledBins, splitAxis.getSplitValue(), splitAxis.getUpperMax());
    }

    private static XYIntervalSeries toSqrtHistogramSeries(final XYIntervalSeries source)
    {
        final String rawKey = source.getKey() != null ? source.getKey().toString() : "Distribution";
        final String label = "Distribution".equals(rawKey) ? "Dist. (\u221A)" : rawKey + " (\u221A)";
        final XYIntervalSeries target = new XYIntervalSeries(label);
        for (int i = 0; i < source.getItemCount(); i++)
        {
            final XYIntervalDataItem item = (XYIntervalDataItem) source.getDataItem(i);
            final double rawX = item.getX() != null ? item.getX().doubleValue() : item.getXHighValue();
            final double x = Math.sqrt(Math.max(0.0, rawX));
            final double xLow = Math.sqrt(Math.max(0.0, item.getXLowValue()));
            final double xHigh = Math.sqrt(Math.max(0.0, item.getXHighValue()));
            target.add(x, xLow, xHigh, item.getYValue(), item.getYLowValue(), item.getYHighValue());
        }
        return target;
    }

    /**
     * Creates a chart from the passed time series and gives it the specified title.
     *
     * @param chartTitle
     *            the chart title
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param series
     *            the time series to show
     * @param startTime
     *            the start time of the x-axis
     * @param endTime
     *            the end time of the x-axis
     * @param includeMovingAverage
     *            whether or not an additional moving average time series should be included
     * @param movingAverageConfig
     *            the configuration for building the moving average
     * @return the chart
     */
    public static JFreeChart createLineChart(final String chartTitle, final String rangeAxisTitle, final TimeSeries series,
                                             final long startTime, final long endTime, final boolean includeMovingAverage,
                                             final MovingAverageConfiguration movingAverageConfig)
    {
        return createLineChart(chartTitle, rangeAxisTitle, series, startTime, endTime, includeMovingAverage, movingAverageConfig, true);
    }

    /**
     * Creates a chart from the passed time series and gives it the specified title.
     *
     * @param chartTitle
     *            the chart title
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param series
     *            the time series to show
     * @param startTime
     *            the start time of the x-axis
     * @param endTime
     *            the end time of the x-axis
     * @param includeMovingAverage
     *            whether or not an additional moving average time series should be included
     * @param movingAverageConfig
     *            the configuration for building the moving average
     * @param showDots
     *            whether to additionally visualize the values as dots
     * @return the chart
     */
    public static JFreeChart createLineChart(final String chartTitle, final String rangeAxisTitle, final TimeSeries series,
                                             final long startTime, final long endTime, final boolean includeMovingAverage,
                                             final MovingAverageConfiguration movingAverageConfig, final boolean showDots)
    {
        final TimeSeries movingAverageSeries = includeMovingAverage ? createChartMovingAverageTimeSeries(series, movingAverageConfig) : null;
        final DateAxis timeAxis = createTimeAxis(startTime, endTime);
        final XYPlot linePlot = createLinePlot(series, movingAverageSeries, movingAverageConfig, timeAxis, rangeAxisTitle, showDots,
                                               isRuntimeAxisTitle(rangeAxisTitle), ChartScale.LINEAR, -1);

        return createChart(chartTitle, linePlot);
    }

    static final class ByteScale
    {
        static final ByteScale BYTES = new ByteScale(1.0, "Response Size [B]", true);

        static final ByteScale KILOBYTES = new ByteScale(1024.0, "Response Size [KB]", false);

        static final ByteScale MEGABYTES = new ByteScale(1024.0 * 1024.0, "Response Size [MB]", false);

        static final ByteScale GIGABYTES = new ByteScale(1024.0 * 1024.0 * 1024.0, "Response Size [GB]", false);

        final double divisor;

        final String axisTitle;

        final boolean integerTicks;

        private ByteScale(final double divisor, final String axisTitle, final boolean integerTicks)
        {
            this.divisor = divisor;
            this.axisTitle = axisTitle;
            this.integerTicks = integerTicks;
        }
    }

    static ByteScale selectByteScale(final double maxBytes)
    {
        if (maxBytes >= 1024.0 * 1024.0 * 1024.0)
        {
            return ByteScale.GIGABYTES;
        }
        if (maxBytes >= 1024.0 * 1024.0)
        {
            return ByteScale.MEGABYTES;
        }
        if (maxBytes >= 10.0 * 1024.0)
        {
            return ByteScale.KILOBYTES;
        }
        return ByteScale.BYTES;
    }

    /**
     * Creates a request response size chart. In classic mode, renders the standard single-panel Bytes chart. In modern
     * mode, auto-scales byte units ({@code B / KB / MB / GB}) for readability and adds a right-hand marginal
     * distribution histogram synchronized to the same Y-axis so multi-modal payload sizes are immediately visible.
     */
    public static JFreeChart createResponseSizeChart(final String chartTitle, final TimeSeries responseSizeSeries,
                                                     final XYIntervalSeries histogramSeries, final long startTime, final long endTime,
                                                     final MovingAverageConfiguration movingAverageConfig)
    {
        if (!modernChartStyle)
        {
            return createLineChart(chartTitle, "Bytes", responseSizeSeries, startTime, endTime, true, movingAverageConfig);
        }

        final double maxBytes = findMaxByteValue(responseSizeSeries, histogramSeries);
        final ByteScale scale = selectByteScale(maxBytes);

        final TimeSeries scaledSeries = scale.divisor > 1.0 ? scaleTimeSeries(responseSizeSeries, scale.divisor) : responseSizeSeries;
        final TimeSeries movingAvgSeries = createChartMovingAverageTimeSeries(scaledSeries, movingAverageConfig);
        final XYIntervalSeries baseHist = histogramSeries != null ? histogramSeries : new XYIntervalSeries("Distribution");
        final XYIntervalSeries scaledHist = scale.divisor > 1.0 ? scaleHistogramSeries(baseHist, scale.divisor) : baseHist;

        final DateAxis timeAxis = createTimeAxis(startTime, endTime);
        final XYPlot mainPlot = createLinePlot(scaledSeries, movingAvgSeries, movingAverageConfig, timeAxis, scale.axisTitle, true, false,
                                               ChartScale.LINEAR, -1);
        final NumberAxis rangeAxis = (NumberAxis) mainPlot.getRangeAxis();
        rangeAxis.setStandardTickUnits(scale.integerTicks ? NumberAxis.createIntegerTickUnits() : NumberAxis.createStandardTickUnits());
        if (maxBytes <= 0.0)
        {
            rangeAxis.setRange(0.0, 1.0);
        }

        final XYPlot histogramPlot = createHistogramPlot(scaledHist, rangeAxis, scaledSeries, ChartScale.LINEAR, -1);

        final CombinedRangeXYPlot combinedPlot = new CombinedRangeXYPlot(rangeAxis);
        combinedPlot.setGap(4);
        combinedPlot.add(mainPlot, 15);
        combinedPlot.add(histogramPlot, 1);

        return createChart(chartTitle, combinedPlot);
    }

    private static double findMaxByteValue(final TimeSeries series, final XYIntervalSeries histogramSeries)
    {
        double max = 0.0;
        if (series != null)
        {
            for (int i = 0; i < series.getItemCount(); i++)
            {
                final TimeSeriesDataItem item = series.getDataItem(i);
                final double v;
                if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
                {
                    v = intItem.getMinMaxValue().getMaximumValue();
                }
                else if (item instanceof DoubleMinMaxTimeSeriesDataItem dblItem)
                {
                    v = dblItem.getMinMaxValue().getMaximumValue();
                }
                else
                {
                    final Number n = item.getValue();
                    v = n != null ? n.doubleValue() : 0.0;
                }
                if (java.lang.Double.isFinite(v) && v > max)
                {
                    max = v;
                }
            }
        }
        if (histogramSeries != null)
        {
            for (int i = 0; i < histogramSeries.getItemCount(); i++)
            {
                final double yHigh = histogramSeries.getYHighValue(i);
                if (java.lang.Double.isFinite(yHigh) && yHigh > max)
                {
                    max = yHigh;
                }
            }
        }
        return max;
    }

    private static TimeSeries scaleTimeSeries(final TimeSeries src, final double divisor)
    {
        if (src == null)
        {
            return null;
        }
        final TimeSeries scaled = new TimeSeries(src.getKey());
        for (int i = 0; i < src.getItemCount(); i++)
        {
            final TimeSeriesDataItem item = src.getDataItem(i);
            if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
            {
                scaled.add(new DoubleMinMaxTimeSeriesDataItem(item.getPeriod(),
                                                              DoubleMinMaxValue.scaledFrom(intItem.getMinMaxValue(), divisor)));
            }
            else if (item.getValue() != null)
            {
                scaled.add(item.getPeriod(), item.getValue().doubleValue() / divisor);
            }
        }
        return scaled;
    }

    private static XYIntervalSeries scaleHistogramSeries(final XYIntervalSeries src, final double divisor)
    {
        final XYIntervalSeries scaled = new XYIntervalSeries(src.getKey());
        for (int i = 0; i < src.getItemCount(); i++)
        {
            final double x = src.getX(i).doubleValue();
            final double xLow = src.getXLowValue(i);
            final double xHigh = src.getXHighValue(i);
            final double y = src.getYValue(i) / divisor;
            final double yLow = src.getYLowValue(i) / divisor;
            final double yHigh = src.getYHighValue(i) / divisor;
            scaled.add(x, xLow, xHigh, y, yLow, yHigh);
        }
        return scaled;
    }

    /**
     * Creates a chart from the passed time series collection and gives it the specified title. Any time series in the
     * collection is added to the chart. The chart legend will show the series names.
     *
     * @param chartTitle
     *            the chart title
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param timeSeries
     *            the time series to show
     * @param movingAverageTimeSeries
     *            the moving average time series
     * @param startTime
     *            the start time of the x-axis
     * @param endTime
     *            the end time of the x-axis
     * @param showDots
     *            whether to additionally visualize the values as dots
     * @param chartScale
     *            the chart scale to use
     * @param cappingValue
     *            the value at which to cap the chart
     * @return the chart
     */
    public static JFreeChart createLineChart(final String chartTitle, final String rangeAxisTitle, final TimeSeries timeSeries,
                                             final TimeSeries movingAverageTimeSeries, final long startTime, final long endTime,
                                             final boolean showDots, final ChartScale chartScale, final int cappingValue)
    {
        final DateAxis timeAxis = createTimeAxis(startTime, endTime);
        final XYPlot linePlot = createLinePlot(timeSeries, movingAverageTimeSeries, timeAxis, rangeAxisTitle, showDots, chartScale,
                                               cappingValue);

        return createChart(chartTitle, linePlot);
    }

    /**
     * Creates a line plot from the passed time series and average time series.
     *
     * @param series
     *            the series
     * @param movingAverageSeries
     *            the moving average series
     * @param domainAxis
     *            the domain axis (may be <code>null</code>)
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param showDots
     *            whether to additionally visualize the values as dots
     * @param chartScale
     *            the chart scale to use
     * @param cappingValue
     *            the value at which to cap the chart
     * @return the line plot
     */
    public static XYPlot createLinePlot(final TimeSeries series, final TimeSeries movingAverageSeries, final ValueAxis domainAxis,
                                        final String rangeAxisTitle, final boolean showDots, final ChartScale chartScale,
                                        final int cappingValue)
    {
        return createLinePlot(series, movingAverageSeries, inferMovingAverageConfig(movingAverageSeries), domainAxis, rangeAxisTitle,
                              showDots, isRuntimeAxisTitle(rangeAxisTitle), chartScale, cappingValue);
    }

    /**
     * Creates a line plot from the passed time series and average time series, allowing explicit control over the
     * moving-average window configuration and whether modern density/percentile/outlier rendering treats the series as a
     * runtime plot.
     *
     * @param series
     *            the series
     * @param movingAverageSeries
     *            the moving average series
     * @param movingAverageConfig
     *            moving window configuration (may be {@code null})
     * @param domainAxis
     *            the domain axis (may be {@code null})
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param showDots
     *            whether to visualize sample density / individual points
     * @param isRuntimePlot
     *            whether this plot tracks runtime values (enables configurable percentile curve and above-threshold
     *            outlier filtering in modern mode)
     * @param chartScale
     *            the chart scale to use
     * @param cappingValue
     *            the value at which to cap the chart
     * @return the line plot
     */
    public static XYPlot createLinePlot(final TimeSeries series, final TimeSeries movingAverageSeries,
                                        final MovingAverageConfiguration movingAverageConfig, final ValueAxis domainAxis,
                                        final String rangeAxisTitle, final boolean showDots, final boolean isRuntimePlot,
                                        final ChartScale chartScale, final int cappingValue)
    {
        final boolean modern = modernChartStyle;
        final boolean densityMode = modern && showDots && modernChartValueDisplay == ChartValueDisplay.DENSITY;
        final MovingAverageConfiguration effectiveMaConfig = (modern && showDots)
                                                                                    ? ((movingAverageConfig != null)
                                                                                                                     ? movingAverageConfig
                                                                                                                     : inferMovingAverageConfig(movingAverageSeries))
                                                                                    : null;
        final double[] activePcts = modernRuntimePercentiles;
        final MovingPercentileResult runtimePctResult = (modern && showDots && isRuntimePlot)
                                                                                                ? computeMovingPercentiles(series,
                                                                                                                           effectiveMaConfig,
                                                                                                                           activePcts,
                                                                                                                           densityMode)
                                                                                                : null;

        // Automatically activate split linear + log-compressed outlier axis when extreme outliers compress modern linear runtime plots
        final ModernSplitRangeAxis splitAxis = (modern && showDots && isRuntimePlot && chartScale == ChartScale.LINEAR &&
                                                cappingValue <= 0 && modernOutlierSplitRatio > 0.0)
                                                                                            ? computeAutoSplitAxis(series,
                                                                                                                   movingAverageSeries,
                                                                                                                   runtimePctResult,
                                                                                                                   rangeAxisTitle)
                                                                                            : null;

        // Build non-mutating adjusted copies for logarithmic axes so shared TimeSeries remain thread-safe across tasks
        final TimeSeries effectiveSeries = (chartScale == ChartScale.LOGARITHMIC) ? adjustSeriesForLogarithmicAxes(series) : series;
        final TimeSeries effectiveMovingAverageSeries = (chartScale == ChartScale.LOGARITHMIC && movingAverageSeries != null)
                                                        ? adjustSeriesForLogarithmicAxes(movingAverageSeries)
                                                        : movingAverageSeries;

        // response time axis & plot
        final XYPlot plot;
        if (splitAxis != null)
        {
            plot = new ModernSplitXYPlot(null, domainAxis, splitAxis, null, false);
        }
        else
        {
            final NumberAxis rangeAxis = chartScale == ChartScale.LOGARITHMIC ? new LogarithmicAxis(rangeAxisTitle)
                                                                              : new NumberAxis(rangeAxisTitle);
            rangeAxis.setStandardTickUnits(NumberAxis.createIntegerTickUnits());
            plot = new XYPlot(null, domainAxis, rangeAxis, null);
        }

        if (modern && showDots && densityMode)
        {
            int nextSlot = 0;

            // Moving Average (on top & first in legend when present)
            if (effectiveMovingAverageSeries != null)
            {
                final XYLineAndShapeRenderer movingAverageLineRenderer = createLineRenderer(COLOR_MOVING_AVERAGE);
                movingAverageLineRenderer.setSeriesStroke(0, new BasicStroke(1.15f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                plot.setRenderer(nextSlot, movingAverageLineRenderer);
                plot.setDataset(nextSlot, new TimeSeriesCollection(effectiveMovingAverageSeries));
                nextSlot++;
            }

            if (isRuntimePlot)
            {
                final MovingPercentileResult pctResult = runtimePctResult;

                // Configurable moving percentile curve(s) (e.g. P95, P99), or omitted if disabled
                if (pctResult != null && pctResult.percentileSeries.length > 0)
                {
                    final int pctCount = pctResult.percentileSeries.length;
                    for (int idx = 0; idx < pctCount; idx++)
                    {
                        final TimeSeries ps = (chartScale == ChartScale.LOGARITHMIC)
                                              ? adjustSeriesForLogarithmicAxes(pctResult.percentileSeries[idx])
                                              : pctResult.percentileSeries[idx];
                        final Color pctColor = resolveModernPercentileColor(idx, pctCount);
                        final float strokeWidth = (pctCount > 1 && idx == pctCount - 1) ? 0.95f : 1.05f;
                        final XYLineAndShapeRenderer pctRenderer = createLineRenderer(pctColor);
                        pctRenderer.setSeriesStroke(0, new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                        plot.setRenderer(nextSlot, pctRenderer);
                        plot.setDataset(nextSlot, new TimeSeriesCollection(ps));
                        nextSlot++;
                    }
                }
                else if (effectiveMovingAverageSeries != null)
                {
                    nextSlot = 2;
                }

                // Crisp, needle-free high (> highest percentile) and low (< P25) outliers (separate dataset instances so
                // XYPlot.getLegendItems resolves each slot's own renderer)
                final String outlierLabel = (activePcts.length > 0) ? "Outliers" : "Outliers (>P95)";
                plot.setRenderer(nextSlot, new ModernOutliersRenderer(true, pctResult.upperThresholds, pctResult.lowerThresholds,
                                                                      outlierLabel));
                plot.setDataset(nextSlot, new MinMaxTimeSeriesCollection(effectiveSeries));
                nextSlot++;

                // Adaptive core distribution: smooth 2D Density for high-volume series, crisp P25–P75 band otherwise
                plot.setRenderer(nextSlot, new ModernDensityRenderer(true, pctResult.highVolumeDensity, pctResult.p25, pctResult.p75));
                plot.setDataset(nextSlot, new MinMaxTimeSeriesCollection(effectiveSeries));
            }
            else
            {
                if (effectiveMovingAverageSeries != null)
                {
                    nextSlot = 2;
                }

                final MovingPercentileResult bandResult = computeMovingPercentiles(series, effectiveMaConfig, new double[0], true);

                // Needle-free Min/Max boundary dots
                plot.setRenderer(nextSlot, new ModernOutliersRenderer(false, null, null, "Min/Max"));
                plot.setDataset(nextSlot, new MinMaxTimeSeriesCollection(effectiveSeries));
                nextSlot++;

                // Adaptive core distribution: smooth 2D Density for high-volume series, crisp P25–P75 band otherwise
                plot.setRenderer(nextSlot,
                                 new ModernDensityRenderer(false, bandResult.highVolumeDensity, bandResult.p25, bandResult.p75));
                plot.setDataset(nextSlot, new MinMaxTimeSeriesCollection(effectiveSeries));
            }
        }
        else if (modern && showDots)
        {
            int nextSlot = 0;

            // Moving Average (on top with subtle halo so it stays crisp without overpowering the sample dots)
            if (effectiveMovingAverageSeries != null)
            {
                final XYLineAndShapeRenderer movingAverageLineRenderer = new ModernHaloLineRenderer(MODERN_COLOR_MOVING_AVERAGE, 210, 1.15f,
                                                                                                    MODERN_CURVE_HALO, 2.0f);
                plot.setRenderer(nextSlot, movingAverageLineRenderer);
                plot.setDataset(nextSlot, new TimeSeriesCollection(effectiveMovingAverageSeries));
                nextSlot++;
            }

            // Configurable moving percentile curve(s) (e.g. P95, P99) for runtime plots, or omitted if disabled
            if (isRuntimePlot && runtimePctResult != null && runtimePctResult.percentileSeries.length > 0)
            {
                final int pctCount = runtimePctResult.percentileSeries.length;
                for (int idx = 0; idx < pctCount; idx++)
                {
                    final TimeSeries ps = (chartScale == ChartScale.LOGARITHMIC)
                                          ? adjustSeriesForLogarithmicAxes(runtimePctResult.percentileSeries[idx])
                                          : runtimePctResult.percentileSeries[idx];
                    final Color pctColor = resolveModernPercentileColor(idx, pctCount);
                    final boolean isTopOfMultiple = pctCount > 1 && idx == pctCount - 1;
                    final int strokeAlpha = isTopOfMultiple ? 168 : 184;
                    final float strokeWidth = isTopOfMultiple ? 0.95f : 1.05f;
                    final float haloWidth = isTopOfMultiple ? 1.70f : 1.85f;
                    final XYLineAndShapeRenderer pctRenderer = new ModernHaloLineRenderer(pctColor, strokeAlpha, strokeWidth,
                                                                                          MODERN_CURVE_HALO, haloWidth);
                    plot.setRenderer(nextSlot, pctRenderer);
                    plot.setDataset(nextSlot, new TimeSeriesCollection(ps));
                    nextSlot++;
                }
            }

            // Crisp antialiased scatter dots for all recorded bucket values (drawn underneath the summary curves)
            final String dotsLabel = (effectiveSeries != null && effectiveSeries.getKey() != null) ? effectiveSeries.getKey().toString()
                                                                                                   : "Values";
            plot.setRenderer(nextSlot, new ModernDotsRenderer(dotsLabel));
            plot.setDataset(nextSlot, new MinMaxTimeSeriesCollection(effectiveSeries));
        }
        else
        {
            // moving average line renderer
            if (effectiveMovingAverageSeries != null)
            {
                final XYLineAndShapeRenderer movingAverageLineRenderer = createLineRenderer(COLOR_MOVING_AVERAGE);

                plot.setRenderer(0, movingAverageLineRenderer);
                plot.setDataset(0, new TimeSeriesCollection(effectiveMovingAverageSeries));
            }

            // dots renderer
            if (showDots)
            {
                final DotsRenderer dotsRenderer = new DotsRenderer();
                dotsRenderer.setSeriesPaint(0, COLOR_LINE);
                dotsRenderer.setDotWidth(2);
                dotsRenderer.setDotHeight(2);

                plot.setRenderer(1, dotsRenderer);
                plot.setDataset(1, new MinMaxTimeSeriesCollection(effectiveSeries));
            }

            // line renderer (place in primary slot 0 when no moving average exists in modern mode so zero baseline has a renderer)
            final Color lineColor = showDots ? COLOR_LINE_DIMMED : COLOR_LINE;
            final XYLineAndShapeRenderer lineRenderer = createLineRenderer(lineColor);
            lineRenderer.setSeriesVisibleInLegend(0, !showDots);

            final int lineSlot = (modern && effectiveMovingAverageSeries == null && !showDots) ? 0 : 2;
            plot.setRenderer(lineSlot, lineRenderer);
            plot.setDataset(lineSlot, new MinMaxTimeSeriesCollection(effectiveSeries));
        }

        // cap the plot if necessary
        capPlot(plot, cappingValue, false);

        return plot;
    }

    /**
     * Creates a chart from the passed time series collection and gives it the specified title. Any time series in the
     * collection is added to the chart. The chart legend will show the series names.
     *
     * @param chartTitle
     *            the chart title
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param collection
     *            the time series collection to show
     * @param startTime
     *            minimum time of the chart
     * @param endTime
     *            maximum time of the chart
     * @return the chart
     */
    public static JFreeChart createLineChart(final String chartTitle, final String rangeAxisTitle, final TimeSeriesCollection collection,
                                             final long startTime, final long endTime)
    {
        return createLineChart(chartTitle, rangeAxisTitle, collection, startTime, endTime, ColorSet.A);
    }

    /**
     * Creates a chart from the passed time series collection and gives it the specified title. Any time series in the
     * collection is added to the chart. The chart legend will show the series names.
     *
     * @param chartTitle
     *            the chart title
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param dataset
     *            the time series collection to show
     * @param startTime
     *            minimum time of the chart
     * @param endTime
     *            maximum time of the chart
     * @param colorSet
     *            the colors to use
     * @return the chart
     */
    public static JFreeChart createLineChart(final String chartTitle, final String rangeAxisTitle, final TimeSeriesCollection dataset,
                                             final long startTime, final long endTime, final ColorSet colorSet)
    {
        final DateAxis timeAxis = createTimeAxis(startTime, endTime);
        final XYPlot linePlot = createLinePlot(dataset, timeAxis, rangeAxisTitle, colorSet);

        return createChart(chartTitle, linePlot);
    }

    /**
     * Creates a line plot from the passed time series collection. Any time series in the collection is added to the
     * plot.
     *
     * @param dataset
     *            the time series collection to show
     * @param domainAxis
     *            the domain axis (may be <code>null</code>)
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param colorSet
     *            the colors to use
     * @return the chart
     */
    public static XYPlot createLinePlot(final XYDataset dataset, final ValueAxis domainAxis, final String rangeAxisTitle,
                                        final ColorSet colorSet)
    {
        return new XYPlot(dataset, domainAxis, createNumberAxis(rangeAxisTitle), createLineRenderer(colorSet));
    }

    /**
     * Creates a new line renderer with standard settings applied. The line renderer is capable of rendering min/max
     * values.
     *
     * @param colorSet
     *            the line colors (may be <code>null</code>)
     * @return the line renderer
     */
    public static XYLineAndShapeRenderer createLineRenderer(final ColorSet colorSet)
    {
        // line renderer
        final XYLineAndShapeRenderer renderer = new MinMaxRenderer(true, false);
        renderer.setLegendLine(LEGEND_LINE_SHAPE);

        // set the colors
        if (colorSet != null)
        {
            int index = 0;
            for (final Color color : colorSet.getColors())
            {
                renderer.setSeriesPaint(index++, color);
            }
        }

        return renderer;
    }

    /**
     * Creates a new line renderer with standard settings applied. The line renderer is capable of rendering min/max
     * values.
     *
     * @param color
     *            the line color
     * @return the line renderer
     */
    public static XYLineAndShapeRenderer createLineRenderer(final Color color)
    {
        return createLineRenderer(new ColorSet(color));
    }

    /**
     * Creates a "moving average" time series from the given time series.
     *
     * @param series
     *            the source series
     * @param movingAverageConfig
     *            the moving average configuration defining how the average should be calculated
     * @return the "moving average" time series
     */
    public static TimeSeries createMovingAverageTimeSeries(final TimeSeries series, final MovingAverageConfiguration movingAverageConfig)
    {
        final String resultSeriesName = series.getKey() + " Average (" + movingAverageConfig.getName() + ")";

        return switch (movingAverageConfig.getType())
        {
            case PERCENTAGE -> createMovingAverageTimeSeriesPercentage(series, movingAverageConfig.getValue(), resultSeriesName);
            case TIME -> createMovingAverageTimeSeriesTime(series, movingAverageConfig.getValue(), resultSeriesName);
        };
    }

    /**
     * Creates a moving average time series for chart rendering: symmetric sample-weighted centered moving average when
     * modern chart styling is active, or the classic trailing moving average otherwise.
     *
     * @param series
     *            the source series
     * @param movingAverageConfig
     *            the moving average configuration
     * @return the moving average time series
     */
    public static TimeSeries createChartMovingAverageTimeSeries(final TimeSeries series,
                                                                final MovingAverageConfiguration movingAverageConfig)
    {
        return modernChartStyle ? createCenteredMovingAverageTimeSeries(series, movingAverageConfig)
                                : createMovingAverageTimeSeries(series, movingAverageConfig);
    }

    /**
     * Creates a sample-count-weighted centered moving average time series with zero phase lag on ramps and smooth,
     * spike-free start/end edges. Uses a clamped {@code [t - H, t + H]} window throughout (never shrinking to a single
     * raw point at the edges) and applies a range-clamped weighted local linear fit in the boundary zones so linear
     * ramps remain unbiased while single-bucket edge noise is smoothed out.
     *
     * @param series
     *            the source series
     * @param movingAverageConfig
     *            the moving average configuration
     * @return the centered moving average time series
     */
    public static TimeSeries createCenteredMovingAverageTimeSeries(final TimeSeries series,
                                                                   final MovingAverageConfiguration movingAverageConfig)
    {
        final String resultSeriesName = series.getKey() + " Average (" + movingAverageConfig.getName() + ")";
        final TimeSeries result = new TimeSeries(resultSeriesName);

        final int n = series.getItemCount();
        if (n == 0)
        {
            return result;
        }
        if (n == 1)
        {
            result.add(series.getTimePeriod(0), series.getValue(0));
            return result;
        }

        final long[] times = new long[n];
        final double[] values = new double[n];
        final long[] weights = new long[n];
        boolean allNonNegative = true;

        for (int i = 0; i < n; i++)
        {
            final TimeSeriesDataItem item = series.getDataItem(i);
            times[i] = item.getPeriod().getFirstMillisecond();
            final double v = item.getValue() != null ? item.getValue().doubleValue() : 0.0;
            if (java.lang.Double.isFinite(v))
            {
                values[i] = v;
                weights[i] = extractSampleWeight(item);
                if (v < 0.0)
                {
                    allNonNegative = false;
                }
            }
            else
            {
                values[i] = 0.0;
                weights[i] = 0L;
            }
        }

        final long halfWindowMs = computeHalfWindowMs(times, movingAverageConfig);
        final long minT = times[0];
        final long maxT = times[n - 1];

        int left = 0;
        int right = -1;
        double weightedSum = 0.0;
        long weightSum = 0L;

        for (int i = 0; i < n; i++)
        {
            final long tLo = Math.max(minT, times[i] - halfWindowMs);
            final long tHi = Math.min(maxT, times[i] + halfWindowMs);

            while (right + 1 < n && times[right + 1] <= tHi)
            {
                right++;
                if (weights[right] > 0L)
                {
                    weightedSum += values[right] * weights[right];
                    weightSum += weights[right];
                }
            }

            while (left < right && times[left] < tLo)
            {
                if (weights[left] > 0L)
                {
                    weightedSum -= values[left] * weights[left];
                    weightSum -= weights[left];
                }
                left++;
            }

            double avg;
            if (weightSum > 0L)
            {
                final double yMean = weightedSum / weightSum;
                final boolean inBoundaryZone = halfWindowMs > 0L && (times[i] - minT < halfWindowMs || maxT - times[i] < halfWindowMs);
                if (inBoundaryZone && right > left)
                {
                    avg = evaluateWeightedLocalLinear(times, values, weights, left, right, minT, times[i], yMean);
                }
                else
                {
                    avg = yMean;
                }
            }
            else
            {
                avg = weights[i] > 0L ? values[i] : 0.0;
            }

            if (allNonNegative && avg < 0.0)
            {
                avg = 0.0;
            }
            result.add(series.getTimePeriod(i), avg);
        }

        return result;
    }

    /**
     * Evaluates a sample-count-weighted local linear fit over {@code [left, right]} at {@code targetTime}, using a
     * single Tukey-biweight robust reweighting step (when at least 5 finite points are present) so single-bucket edge
     * spikes cannot leverage the boundary slope while linear ramps remain unbiased. The result is clamped to the
     * window's finite {@code [min, max]} range.
     */
    private static double evaluateWeightedLocalLinear(final long[] times, final double[] values, final long[] weights, final int left,
                                                      final int right, final long minT, final long targetTime, final double fallbackMean)
    {
        double sumW = 0.0;
        double sumWX = 0.0;
        double sumWY = 0.0;
        double winMin = java.lang.Double.POSITIVE_INFINITY;
        double winMax = java.lang.Double.NEGATIVE_INFINITY;
        int finiteCount = 0;

        for (int k = left; k <= right; k++)
        {
            final long w = weights[k];
            if (w <= 0L)
            {
                continue;
            }
            final double x = (times[k] - minT) * 1.0e-3;
            final double y = values[k];
            sumW += w;
            sumWX += w * x;
            sumWY += w * y;
            finiteCount++;
            if (y < winMin)
            {
                winMin = y;
            }
            if (y > winMax)
            {
                winMax = y;
            }
        }

        if (sumW <= 0.0 || !java.lang.Double.isFinite(winMin))
        {
            return fallbackMean;
        }

        final double xMean = sumWX / sumW;
        final double yMean = sumWY / sumW;
        final double targetX = (targetTime - minT) * 1.0e-3;
        if (Math.abs(targetX - xMean) <= 1.0e-9)
        {
            return yMean;
        }

        double sxx = 0.0;
        double sxy = 0.0;
        for (int k = left; k <= right; k++)
        {
            final long w = weights[k];
            if (w <= 0L)
            {
                continue;
            }
            final double dx = (times[k] - minT) * 1.0e-3 - xMean;
            sxx += w * dx * dx;
            sxy += w * dx * (values[k] - yMean);
        }

        if (sxx <= 1.0e-12)
        {
            return yMean;
        }

        double slope = sxy / sxx;
        double est = yMean + slope * (targetX - xMean);

        // One-step Tukey biweight IRLS refinement suppresses high-leverage single-point spikes at the boundary
        if (finiteCount >= 5)
        {
            final double[] absRes = new double[finiteCount];
            int idx = 0;
            for (int k = left; k <= right; k++)
            {
                if (weights[k] > 0L)
                {
                    final double x = (times[k] - minT) * 1.0e-3;
                    absRes[idx++] = Math.abs(values[k] - (yMean + slope * (x - xMean)));
                }
            }
            Arrays.sort(absRes);
            final double mad = absRes[finiteCount / 2];
            final double scale = Math.max(1.4826 * mad, 0.02 * (winMax - winMin));
            if (scale > 1.0e-9)
            {
                final double cutoff = 4.685 * scale;
                double rSumW = 0.0;
                double rSumWX = 0.0;
                double rSumWY = 0.0;
                for (int k = left; k <= right; k++)
                {
                    final long w = weights[k];
                    if (w <= 0L)
                    {
                        continue;
                    }
                    final double x = (times[k] - minT) * 1.0e-3;
                    final double u = Math.abs(values[k] - (yMean + slope * (x - xMean))) / cutoff;
                    if (u < 1.0)
                    {
                        final double t = 1.0 - u * u;
                        final double rw = w * t * t;
                        rSumW += rw;
                        rSumWX += rw * x;
                        rSumWY += rw * values[k];
                    }
                }
                if (rSumW > 0.0)
                {
                    final double rxMean = rSumWX / rSumW;
                    final double ryMean = rSumWY / rSumW;
                    double rSxx = 0.0;
                    double rSxy = 0.0;
                    for (int k = left; k <= right; k++)
                    {
                        final long w = weights[k];
                        if (w <= 0L)
                        {
                            continue;
                        }
                        final double x = (times[k] - minT) * 1.0e-3;
                        final double u = Math.abs(values[k] - (yMean + slope * (x - xMean))) / cutoff;
                        if (u < 1.0)
                        {
                            final double t = 1.0 - u * u;
                            final double rw = w * t * t;
                            final double dx = x - rxMean;
                            rSxx += rw * dx * dx;
                            rSxy += rw * dx * (values[k] - ryMean);
                        }
                    }
                    if (rSxx > 1.0e-12)
                    {
                        est = ryMean + (rSxy / rSxx) * (targetX - rxMean);
                    }
                    else
                    {
                        est = ryMean;
                    }
                }
            }
        }

        return Math.max(winMin, Math.min(winMax, est));
    }

    private static long extractSampleWeight(final TimeSeriesDataItem item)
    {
        if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
        {
            return Math.max(1L, intItem.getMinMaxValue().getValueCount());
        }
        if (item instanceof DoubleMinMaxTimeSeriesDataItem doubleItem)
        {
            return Math.max(1L, doubleItem.getMinMaxValue().getValueCount());
        }
        return 1L;
    }

    private static long computeHalfWindowMs(final long[] times, final MovingAverageConfiguration config)
    {
        if (config == null || times.length < 2)
        {
            return 0L;
        }

        return switch (config.getType())
        {
            case TIME -> (Math.max(1L, config.getValue()) * 1000L) / 2L;
            case PERCENTAGE ->
            {
                final int pct = Math.clamp(config.getValue(), 1, 100);
                final long totalSpanMs = times[times.length - 1] - times[0];
                yield (totalSpanMs > 0L) ? Math.max(500L, Math.round(totalSpanMs * (pct / 100.0) / 2.0)) : 0L;
            }
        };
    }

    private static boolean isRuntimeAxisTitle(final String rangeAxisTitle)
    {
        return rangeAxisTitle != null && rangeAxisTitle.startsWith("Runtime");
    }

    private static MovingAverageConfiguration inferMovingAverageConfig(final TimeSeries movingAverageSeries)
    {
        if (movingAverageSeries != null && movingAverageSeries.getKey() != null)
        {
            final Matcher m = MOVING_AVG_SUFFIX_PATTERN.matcher(movingAverageSeries.getKey().toString());
            if (m.find())
            {
                final String token = m.group(1).trim();
                if (token.endsWith("%"))
                {
                    try
                    {
                        final int pct = Integer.parseInt(token.substring(0, token.length() - 1).trim());
                        return MovingAverageConfiguration.createPercentageConfig(Math.clamp(pct, 1, 100));
                    }
                    catch (final NumberFormatException ignored)
                    {
                    }
                }
                else
                {
                    try
                    {
                        final int seconds = ParseUtils.parseTimePeriod(token);
                        if (seconds > 0)
                        {
                            return MovingAverageConfiguration.createTimeConfig(seconds, token);
                        }
                    }
                    catch (final Exception ignored)
                    {
                    }
                }
            }
        }
        return MovingAverageConfiguration.createPercentageConfig(5);
    }

    static final long MIN_DENSITY_TOTAL_SAMPLES = 10_000L;

    static final double MIN_DENSITY_AVG_SAMPLES_PER_BUCKET = 15.0;

    static Color resolveModernPercentileColor(final int index, final int total)
    {
        if (total <= 1)
        {
            return MODERN_COLOR_PERCENTILE;
        }
        if (index == total - 1)
        {
            return MODERN_COLOR_PERCENTILE_HIGH;
        }
        if (index == total - 2)
        {
            return MODERN_COLOR_PERCENTILE;
        }
        if (index == total - 3)
        {
            return MODERN_COLOR_PERCENTILE_LOW;
        }
        return MODERN_COLOR_PERCENTILE_EXTRA[index % MODERN_COLOR_PERCENTILE_EXTRA.length];
    }

    private static final class MovingPercentileResult
    {
        private final TimeSeries[] percentileSeries;

        private final double highestPercentile;

        private final double[] coreP95;

        private final double[] upperThresholds;

        private final double[] lowerThresholds;

        private final double[] p25;

        private final double[] p75;

        private final boolean highVolumeDensity;

        private MovingPercentileResult(final TimeSeries[] percentileSeries, final double highestPercentile, final double[] coreP95,
                                       final double[] upperThresholds, final double[] lowerThresholds, final double[] p25,
                                       final double[] p75, final boolean highVolumeDensity)
        {
            this.percentileSeries = percentileSeries;
            this.highestPercentile = highestPercentile;
            this.coreP95 = coreP95;
            this.upperThresholds = upperThresholds;
            this.lowerThresholds = lowerThresholds;
            this.p25 = p25;
            this.p75 = p75;
            this.highVolumeDensity = highVolumeDensity;
        }
    }

    private static MovingPercentileResult computeMovingPercentiles(final TimeSeries series, final MovingAverageConfiguration config,
                                                                   final double[] configuredPercentiles,
                                                                   final boolean includeDensityDetails)
    {
        final int n = series.getItemCount();
        final double[] pcts = (configuredPercentiles != null) ? configuredPercentiles : new double[0];
        final int pctCount = pcts.length;
        final double highestPct = (pctCount > 0) ? pcts[pctCount - 1] : 0.0;
        final double[] coreP95 = new double[n];
        final double[] upperThresholds = new double[n];
        final double[] lowerThresholds = includeDensityDetails ? new double[n] : null;
        final double[] p25 = includeDensityDetails ? new double[n] : null;
        final double[] p75 = new double[n];
        if (lowerThresholds != null)
        {
            Arrays.fill(lowerThresholds, java.lang.Double.NEGATIVE_INFINITY);
        }

        final TimeSeries[] pctSeries = new TimeSeries[pctCount];
        int p95Index = -1;
        for (int j = 0; j < pctCount; j++)
        {
            final String pctLabel = "P" + ReportUtils.formatValue(pcts[j]) + " (" + config.getName() + ")";
            pctSeries[j] = new TimeSeries(pctLabel);
            if (Math.abs(pcts[j] - 95.0) < 1.0e-6)
            {
                p95Index = j;
            }
        }

        if (n == 0)
        {
            return new MovingPercentileResult(pctSeries, highestPct, coreP95, upperThresholds, lowerThresholds, p25, p75, false);
        }

        final long[] times = new long[n];
        final double[] bucketMin = new double[n];
        final double[] bucketMax = new double[n];
        long totalSamples = 0L;
        int populatedBuckets = 0;
        boolean hasDoubleMinMax = false;
        for (int i = 0; i < n; i++)
        {
            final TimeSeriesDataItem item = series.getDataItem(i);
            times[i] = item.getPeriod().getFirstMillisecond();
            extractBucketBounds(item, i, bucketMin, bucketMax);
            if (includeDensityDetails)
            {
                final long vc = extractSampleCount(item);
                if (vc > 0L)
                {
                    totalSamples += vc;
                    populatedBuckets++;
                }
            }
            if (item instanceof DoubleMinMaxTimeSeriesDataItem)
            {
                hasDoubleMinMax = true;
            }
        }

        final boolean highVolumeDensity = includeDensityDetails && populatedBuckets > 0 && totalSamples >= MIN_DENSITY_TOTAL_SAMPLES &&
                                          ((double) totalSamples / populatedBuckets) >= MIN_DENSITY_AVG_SAMPLES_PER_BUCKET;

        final long halfWindowMs = computeHalfWindowMs(times, config);
        final long minT = times[0];
        final long maxT = times[n - 1];

        if (hasDoubleMinMax)
        {
            computeDoubleSeriesBand(series, times, halfWindowMs, minT, maxT, p25, p75);
            Arrays.fill(upperThresholds, java.lang.Double.POSITIVE_INFINITY);
            return new MovingPercentileResult(new TimeSeries[0], 0.0, coreP95, upperThresholds, lowerThresholds, p25, p75,
                                              highVolumeDensity);
        }

        final long[] pooledBins = new long[SampleCountHistogram.BIN_COUNT];
        final int[] minDeque = new int[n];
        final int[] maxDeque = new int[n];
        int minHead = 0;
        int minTail = 0;
        int maxHead = 0;
        int maxTail = 0;
        long totalCount = 0L;
        int left = 0;
        int right = -1;

        for (int i = 0; i < n; i++)
        {
            final long tLo = Math.max(minT, times[i] - halfWindowMs);
            final long tHi = Math.min(maxT, times[i] + halfWindowMs);

            while (right + 1 < n && times[right + 1] <= tHi)
            {
                right++;
                totalCount += adjustPercentilePool(series.getDataItem(right), pooledBins, 1);
                if (java.lang.Double.isFinite(bucketMin[right]))
                {
                    while (minTail > minHead && bucketMin[minDeque[minTail - 1]] >= bucketMin[right])
                    {
                        minTail--;
                    }
                    minDeque[minTail++] = right;
                }
                if (java.lang.Double.isFinite(bucketMax[right]))
                {
                    while (maxTail > maxHead && bucketMax[maxDeque[maxTail - 1]] <= bucketMax[right])
                    {
                        maxTail--;
                    }
                    maxDeque[maxTail++] = right;
                }
            }

            while (left < right && times[left] < tLo)
            {
                totalCount += adjustPercentilePool(series.getDataItem(left), pooledBins, -1);
                left++;
            }
            while (minHead < minTail && minDeque[minHead] < left)
            {
                minHead++;
            }
            while (maxHead < maxTail && maxDeque[maxHead] < left)
            {
                maxHead++;
            }

            final double winMin = (minHead < minTail) ? bucketMin[minDeque[minHead]] : java.lang.Double.NEGATIVE_INFINITY;
            final double winMax = (maxHead < maxTail) ? bucketMax[maxDeque[maxHead]] : java.lang.Double.POSITIVE_INFINITY;

            final TimeSeriesDataItem item = series.getDataItem(i);
            final double fallback = extractBucketMax(item);
            final double fallbackMid = item.getValue() != null ? item.getValue().doubleValue() : fallback;
            final double q75 = SampleCountHistogram.pickQuantileFromPool(pooledBins, totalCount, 0.75, fallbackMid, winMin, winMax);

            double q95 = java.lang.Double.NaN;
            double highestVal = fallback;
            for (int j = 0; j < pctCount; j++)
            {
                final double val = SampleCountHistogram.pickQuantileFromPool(pooledBins, totalCount, pcts[j] / 100.0, fallback, winMin,
                                                                             winMax);
                pctSeries[j].add(item.getPeriod(), val);
                if (j == p95Index)
                {
                    q95 = val;
                }
                if (j == pctCount - 1)
                {
                    highestVal = val;
                }
            }
            if (!java.lang.Double.isFinite(q95))
            {
                q95 = SampleCountHistogram.pickQuantileFromPool(pooledBins, totalCount, 0.95, fallback, winMin, winMax);
            }
            if (pctCount == 0)
            {
                highestVal = q95;
            }

            if (includeDensityDetails)
            {
                final double q25 = SampleCountHistogram.pickQuantileFromPool(pooledBins, totalCount, 0.25, fallbackMid, winMin, winMax);
                p25[i] = q25;
                p75[i] = Math.max(q25, q75);
                lowerThresholds[i] = (totalCount <= 1L) ? java.lang.Double.NEGATIVE_INFINITY : q25;
            }
            else
            {
                p75[i] = q75;
            }
            coreP95[i] = q95;
            upperThresholds[i] = (totalCount <= 1L) ? fallback : highestVal;
        }

        return new MovingPercentileResult(pctSeries, highestPct, coreP95, upperThresholds, lowerThresholds, p25, p75, highVolumeDensity);
    }

    private static void extractBucketBounds(final TimeSeriesDataItem item, final int index, final double[] bucketMin,
                                            final double[] bucketMax)
    {
        if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
        {
            final IntMinMaxValue mm = intItem.getMinMaxValue();
            if (mm.getValueCount() > 0)
            {
                bucketMin[index] = mm.getMinimumValue();
                bucketMax[index] = mm.getMaximumValue();
                return;
            }
        }
        else if (item instanceof DoubleMinMaxTimeSeriesDataItem doubleItem)
        {
            final DoubleMinMaxValue mm = doubleItem.getMinMaxValue();
            if (mm.getValueCount() > 0)
            {
                bucketMin[index] = mm.getMinimumValue();
                bucketMax[index] = mm.getMaximumValue();
                return;
            }
        }
        else if (item.getValue() != null)
        {
            final double v = item.getValue().doubleValue();
            bucketMin[index] = v;
            bucketMax[index] = v;
            return;
        }
        bucketMin[index] = java.lang.Double.POSITIVE_INFINITY;
        bucketMax[index] = java.lang.Double.NEGATIVE_INFINITY;
    }

    private static long extractSampleCount(final TimeSeriesDataItem item)
    {
        if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
        {
            return intItem.getMinMaxValue().getValueCount();
        }
        if (item instanceof DoubleMinMaxTimeSeriesDataItem doubleItem)
        {
            return doubleItem.getMinMaxValue().getValueCount();
        }
        return item.getValue() != null ? 1L : 0L;
    }

    private static void computeDoubleSeriesBand(final TimeSeries series, final long[] times, final long halfWindowMs, final long minT,
                                                final long maxT, final double[] p25, final double[] p75)
    {
        final int n = times.length;
        // Pre-extract finite sample arrays once so the sliding-window loop avoids O(n * window) item/array cloning
        final double[][] bucketValues = new double[n][];
        for (int k = 0; k < n; k++)
        {
            final TimeSeriesDataItem item = series.getDataItem(k);
            if (item instanceof DoubleMinMaxTimeSeriesDataItem doubleItem)
            {
                final double[] raw = doubleItem.getMinMaxValue().getDisplayValues();
                int f = 0;
                for (final double v : raw)
                {
                    if (java.lang.Double.isFinite(v))
                    {
                        raw[f++] = v;
                    }
                }
                bucketValues[k] = (f == raw.length) ? raw : Arrays.copyOf(raw, f);
            }
            else if (item.getValue() != null && java.lang.Double.isFinite(item.getValue().doubleValue()))
            {
                bucketValues[k] = new double[]
                    {
                        item.getValue().doubleValue()
                    };
            }
            else
            {
                bucketValues[k] = new double[0];
            }
        }

        int left = 0;
        int right = -1;
        double[] scratch = new double[64];

        for (int i = 0; i < n; i++)
        {
            final long tLo = Math.max(minT, times[i] - halfWindowMs);
            final long tHi = Math.min(maxT, times[i] + halfWindowMs);

            while (right + 1 < n && times[right + 1] <= tHi)
            {
                right++;
            }
            while (left < right && times[left] < tLo)
            {
                left++;
            }

            int count = 0;
            for (int k = left; k <= right; k++)
            {
                final double[] vals = bucketValues[k];
                if (vals.length > 0)
                {
                    if (count + vals.length > scratch.length)
                    {
                        scratch = Arrays.copyOf(scratch, Math.max(scratch.length * 2, count + vals.length));
                    }
                    System.arraycopy(vals, 0, scratch, count, vals.length);
                    count += vals.length;
                }
            }

            if (count > 0)
            {
                Arrays.sort(scratch, 0, count);
                if (p25 != null)
                {
                    p25[i] = pickSortedQuantile(scratch, count, 0.25);
                }
                p75[i] = pickSortedQuantile(scratch, count, 0.75);
            }
            else
            {
                final Number v = series.getValue(i);
                final double fallback = v != null ? v.doubleValue() : 0.0;
                if (p25 != null)
                {
                    p25[i] = fallback;
                }
                p75[i] = fallback;
            }
        }
    }

    private static double pickSortedQuantile(final double[] sorted, final int count, final double fraction)
    {
        if (count == 1)
        {
            return sorted[0];
        }
        final double pos = Math.clamp(fraction * (count - 1), 0.0, count - 1);
        final int lo = (int) Math.floor(pos);
        final int hi = Math.min(count - 1, lo + 1);
        final double t = pos - lo;
        return sorted[lo] + t * (sorted[hi] - sorted[lo]);
    }

    private static long adjustPercentilePool(final TimeSeriesDataItem item, final long[] pooledBins, final int sign)
    {
        if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
        {
            final IntMinMaxValue mm = intItem.getMinMaxValue();
            final int vc = mm.getValueCount();
            if (mm.getHistogram() == null)
            {
                SampleCountHistogram.adjustConstantPool(mm.getMinimumValue(), (long) sign * vc, pooledBins);
            }
            else
            {
                mm.getHistogram().adjustPool(pooledBins, sign);
            }
            return (long) sign * vc;
        }

        final Number val = item.getValue();
        if (val != null)
        {
            SampleCountHistogram.adjustConstantPool((int) Math.round(val.doubleValue()), sign, pooledBins);
            return sign;
        }
        return 0L;
    }

    private static double extractBucketMax(final TimeSeriesDataItem item)
    {
        if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
        {
            return intItem.getMinMaxValue().getMaximumValue();
        }
        if (item instanceof DoubleMinMaxTimeSeriesDataItem doubleItem)
        {
            return doubleItem.getMinMaxValue().getMaximumValue();
        }
        return item.getValue() != null ? item.getValue().doubleValue() : 0.0;
    }

    /**
     * Creates a "moving average" time series from the given time series by averaging over a given percentage of data
     * points.
     * 
     * @param series
     *            the source series
     * @param percentage
     *            the percentage of data points for building the moving average
     * @param resultSeriesName
     *            the name of the result series
     * @return the "moving average" time series
     */
    private static TimeSeries createMovingAverageTimeSeriesPercentage(final TimeSeries series, final int percentage,
                                                                      final String resultSeriesName)
    {
        final TimeSeries result = new TimeSeries(resultSeriesName);

        if (!series.isEmpty())
        {
            // Convert percentage into absolute number of data points. Make sure percentage stays between 1% and 100%,
            // and the resulting number of samples is at least 1.
            final int samples = Math.max(1, series.getItemCount() * Math.clamp(percentage, 1, 100) / 100);

            // We use a custom implementation instead of the existing JFree method here, because the JFree version
            // doesn't insert points in the beginning of the average series when the number of previous points from
            // the source series is lower than the sample window size.
            double sum = 0.0;
            for (int i = 0; i < series.getItemCount(); i++)
            {
                sum += series.getValue(i).doubleValue();

                if (i < samples)
                {
                    // Add the average over all points so far to the result series
                    result.add(series.getTimePeriod(i), sum / (i + 1));
                }
                else
                {
                    // Remove the value that is outside the sample window from the sum and calculate the average
                    sum -= series.getValue(i - samples).doubleValue();
                    result.add(series.getTimePeriod(i), sum / samples);
                }
            }
        }

        return result;
    }

    /**
     * Creates a "moving average" time series from the given time series by averaging over a given time interval.
     *
     * @param series
     *            the source series
     * @param seconds
     *            the time interval in seconds for building the moving average
     * @param resultSeriesName
     *            the name of the result series
     * @return the "moving average" time series
     */
    private static TimeSeries createMovingAverageTimeSeriesTime(final TimeSeries series, final int seconds, final String resultSeriesName)
    {
        final TimeSeries result = new TimeSeries(resultSeriesName);

        if (!series.isEmpty())
        {
            // Get time interval size in milliseconds. Make sure resulting interval is at least 1 second long. Intervals
            // longer than the total series time don't need to be handled as they don't affect the calculations.
            final long intervalSizeInMilliseconds = Math.max(1, seconds) * 1000L;

            // Calculate averages using two pointer method. The start pointer will be increased along the way to mark
            // the first data point still within the current averaging time interval.
            int startPointer = 0;
            double sum = 0.0;

            for (int i = 0; i < series.getItemCount(); i++)
            {
                // Add current value to the sum
                sum += series.getValue(i).doubleValue();

                // Determine start time of the averaging time interval for the current point
                final RegularTimePeriod period = series.getTimePeriod(i);
                final long intervalStartTime = period.getFirstMillisecond() - intervalSizeInMilliseconds;

                // Remove all values outside the interval from the sum and increase the start pointer accordingly
                while (series.getTimePeriod(startPointer).getFirstMillisecond() <= intervalStartTime)
                {
                    sum -= series.getValue(startPointer).doubleValue();
                    startPointer++;
                }

                // Add the average for the current point to the result series
                result.add(period, sum / (i - startPointer + 1));
            }
        }

        return result;
    }

    /**
     * Creates a number axis with standard settings applied.
     *
     * @param axisTitle
     *            the axis title (in case of <code>null</code>, a default title will be set)
     * @return the axis
     */
    public static NumberAxis createNumberAxis(String axisTitle)
    {
        if (axisTitle == null)
        {
            axisTitle = DEFAULT_VALUE_AXIS_TITLE;
        }

        final NumberAxis numberAxis = new NumberAxis(axisTitle);
        numberAxis.setStandardTickUnits(NumberAxis.createIntegerTickUnits());

        return numberAxis;
    }

    /**
     * Creates a placeholder chart and stores it to the specified directory. Actually the placeholder chart is an empty
     * WebP file with the same dimensions as the regular charts.
     *
     * @param outputDir
     *            the directory to which to save the chart
     */
    public static void createPlaceholderChart(final File outputDir, final int width, final int height)
    {
        final File outputFile = new File(outputDir, XltConstants.REPORT_CHART_PLACEHOLDER_FILENAME);

        final BufferedImage bufferedImage = renderPlaceholderChart(width, height);

        // finally save the image
        saveImage(bufferedImage, outputFile);
    }

    /**
     * Renders a placeholder chart image using the active chart theme's background and bundled font.
     *
     * @param width
     *            the image width
     * @param height
     *            the image height
     * @return the rendered placeholder image
     */
    static BufferedImage renderPlaceholderChart(final int width, final int height)
    {
        final int safeWidth = Math.clamp(width, 1, MAX_WEBP_DIMENSION);
        final int safeHeight = Math.clamp(height, 1, MAX_WEBP_DIMENSION);

        // create the image with the correct dimensions
        final BufferedImage bufferedImage = new BufferedImage(safeWidth, safeHeight, BufferedImage.TYPE_INT_ARGB);

        final XltChartTheme theme = getActiveChartTheme();

        // set background matching active chart theme
        final Graphics2D graphics = bufferedImage.createGraphics();
        try
        {
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setBackground((Color) theme.getChartBackgroundPaint());
            graphics.clearRect(0, 0, safeWidth, safeHeight);

            // draw some info text using the bundled theme font
            final Font font = theme.getExtraLargeFont().deriveFont(32f);
            graphics.setFont(font);
            final FontMetrics fontMetrics = graphics.getFontMetrics();
            final int stringWidth = fontMetrics.stringWidth(XltConstants.REPORT_CHART_PLACEHOLDER_MESSAGE);
            final int stringHeight = fontMetrics.getAscent();
            graphics.setPaint(new Color(0xcccccc));
            graphics.drawString(XltConstants.REPORT_CHART_PLACEHOLDER_MESSAGE, (safeWidth - stringWidth) / 2,
                                safeHeight / 2 + stringHeight / 4);
        }
        finally
        {
            graphics.dispose();
        }

        return bufferedImage;
    }

    /**
     * Creates an invisible plot which can be used to fill up space in combined plots.
     *
     * @return the spacer plot
     */
    public static XYPlot createSpacerPlot()
    {
        final XYPlot spacerPlot = new XYPlot();

        spacerPlot.setForegroundAlpha(0);
        spacerPlot.setBackgroundAlpha(0);
        spacerPlot.setOutlineVisible(false);

        return spacerPlot;
    }

    /**
     * Creates a time axis with standard settings applied. This includes limiting the visible time range and appending
     * the time zone to the axis title.
     *
     * @param startTime
     *            the minimum time to show
     * @param endTime
     *            the maximum time to show
     * @return the axis
     */
    public static DateAxis createTimeAxis(final long startTime, final long endTime)
    {
        return createTimeAxis(DEFAULT_DATE_AXIS_TITLE, startTime, endTime);
    }

    /**
     * Creates a time axis with standard settings applied. This includes limiting the visible time range and appending
     * the time zone to the axis title.
     *
     * @param axisTitle
     *            the axis title (in case of <code>null</code>, a default title will be set)
     * @param startTime
     *            the minimum time to show
     * @param endTime
     *            the maximum time to show
     * @return the axis
     */
    public static DateAxis createTimeAxis(String axisTitle, final long startTime, final long endTime)
    {
        final Date startDate = new Date(startTime);

        // determine the time axis title
        final TimeZone tz = TimeZone.getDefault();

        if (StringUtils.isBlank(axisTitle))
        {
            axisTitle = DEFAULT_DATE_AXIS_TITLE;
        }

        axisTitle = axisTitle + " [" + tz.getDisplayName(tz.inDaylightTime(startDate), TimeZone.SHORT, Locale.US) + "]";

        // create the time axis
        final DateAxis timeAxis = new DateAxis(axisTitle);
        updateDateAxisMinMaxTime(timeAxis, startTime, endTime);

        return timeAxis;
    }

    private static void updateDateAxisMinMaxTime(final DateAxis timeAxis, final long startTime, final long endTime)
    {
        // set the visible time range
        if (startTime > 0 && endTime < Long.MAX_VALUE)
        {
            final long alignedStart = (startTime / 1000L) * 1000L;
            final long effectiveEnd = Math.max(alignedStart, endTime);
            // add 1% of the time range (at least 1 second) as right margin, so details drawn at the very edge
            // and sub-second / single-timestamp runs always have a valid visible span
            final long margin = Math.max(1000L, (effectiveEnd - alignedStart) / 100L);

            timeAxis.setMinimumDate(new Date(alignedStart));
            timeAxis.setMaximumDate(new Date(effectiveEnd + margin));
        }
    }

    /**
     * Computes the value at which the y-axis of a chart should been capped.
     *
     * @param cappingInfo
     *            the capping settings
     * @param averageValue
     *            the average value of the data set
     * @param maxValue
     *            the maximum value of the data set
     * @return the capping value, or -1 if the chart should not be capped
     */
    public static int getChartCappingValue(final ChartCappingInfo cappingInfo, final double averageValue, final int maxValue)
    {
        int effectiveCappingValue;

        // first calculate the capping value according to the capping method
        switch (cappingInfo.method)
        {
            case ABSOLUTE:
                effectiveCappingValue = (int) cappingInfo.parameter;
                break;
            case NFOLD_OF_AVERAGE:
                effectiveCappingValue = (int) (averageValue * cappingInfo.parameter);
                break;
            default:
                effectiveCappingValue = -1;
                break;
        }

        // now let the capping mode modify the capping value
        if (effectiveCappingValue >= maxValue && cappingInfo.mode == ChartCappingMode.SMART)
        {
            effectiveCappingValue = -1;
        }

        return effectiveCappingValue;
    }

    /**
     * Returns the {@link Second} object that corresponds to the given millisecond value. This method creates and caches
     * a new object only if it has not been requested so far and returns a cached object in any subsequent call.
     * Creating object is expensive.
     *
     * @param time
     *            the time in milliseconds
     * @return the corresponding {@link Second} object
     */
    public static synchronized Second getSecond(long time)
    {
        // rub out milliseconds -> we have seconds precision only
        time = time / 1000 * 1000;

        // lookup/create a Second for this time value
        Second second = secondsCache.get(time);
        if (second == null)
        {
            second = new Second(new Date(time));
            secondsCache.put(time, second);
        }

        return second;
    }

    /**
     * Saves the given chart in the WebP format to a file with the passed name in the specified directory.
     *
     * @param chart
     *            the chart
     * @param name
     *            the file name (excluding the .webp extension)
     * @param outputDir
     *            the target directory
     * @param chartWidth
     *            the chart width
     * @param chartHeight
     *            the chart height
     */
    public static void saveChart(final JFreeChart chart, final String name, final File outputDir, final int chartWidth,
                                 final int chartHeight)
    {
        final File outputFile = new File(outputDir, FileUtils.convertIllegalCharsInFileName(name) + ".webp");

        saveChart(chart, outputFile, chartWidth, chartHeight);
    }

    /**
     * Saves the given chart in the WebP format to a given file.
     *
     * @param chart
     *            the chart
     * @param outputFile
     *            the target file
     * @param chartWidth
     *            the chart width
     * @param chartHeight
     *            the chart height
     */
    public static void saveChart(final JFreeChart chart, final File outputFile, final int chartWidth, final int chartHeight)
    {
        final BufferedImage bufferedImage = renderChart(chart, chartWidth, chartHeight);

        // finally save the image
        saveImage(bufferedImage, outputFile);
    }

    /**
     * Applies the active chart theme (classic or modern), renders the chart to a buffered image, and stamps the
     * corresponding XLT branding overlay.
     *
     * @param chart
     *            the chart
     * @param chartWidth
     *            the chart width
     * @param chartHeight
     *            the chart height
     * @return the rendered chart image
     */
    static BufferedImage renderChart(final JFreeChart chart, final int chartWidth, final int chartHeight)
    {
        final boolean modern = modernChartStyle;
        final XltChartTheme theme = getActiveChartTheme(modern);

        // first of all apply the active XLT chart theme to the chart
        theme.apply(chart);

        // render and brand chart (HiDPI over logical chart dimensions when modern theme is active, capped to WebP 16,383 px hard limit)
        final int logicalWidth = Math.max(1, chartWidth);
        final int logicalHeight = Math.max(1, chartHeight);
        final double requestedScale = modern ? modernChartScaleFactor : 1.0;
        final double maxAllowedScale = Math.min((double) MAX_WEBP_DIMENSION / logicalWidth,
                                                (double) MAX_WEBP_DIMENSION / logicalHeight);
        final double effectiveScale = Math.min(requestedScale, maxAllowedScale);
        final int scaledWidth = (effectiveScale == 1.0)
                                ? logicalWidth
                                : Math.clamp((int) Math.round(logicalWidth * effectiveScale), 1, MAX_WEBP_DIMENSION);
        final int scaledHeight = (effectiveScale == 1.0)
                                 ? logicalHeight
                                 : Math.clamp((int) Math.round(logicalHeight * effectiveScale), 1, MAX_WEBP_DIMENSION);
        final boolean scaledRender = (scaledWidth != logicalWidth || scaledHeight != logicalHeight);
        final BufferedImage bufferedImage = !scaledRender
            ? chart.createBufferedImage(logicalWidth, logicalHeight)
            : chart.createBufferedImage(scaledWidth, scaledHeight, logicalWidth, logicalHeight, null);
        final Graphics2D g2d = bufferedImage.createGraphics();
        try
        {
            g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            if (scaledRender)
            {
                g2d.scale((double) scaledWidth / logicalWidth, (double) scaledHeight / logicalHeight);
            }

            if (modern)
            {
                g2d.setFont(theme.getExtraLargeFont().deriveFont(11f));
                g2d.setColor(MODERN_BRAND_COLOR);
                final FontMetrics fontMetrics = g2d.getFontMetrics();
                final int textWidth = fontMetrics.stringWidth(MODERN_BRAND_TEXT);
                final int textX = logicalWidth - 12 - textWidth;
                final int textY = 8 + ((18 - fontMetrics.getHeight()) / 2) + fontMetrics.getAscent();
                g2d.drawString(MODERN_BRAND_TEXT, textX, textY);

                int nextBadgeRightX = textX;
                if (hasZeroErrorsBadge(chart))
                {
                    nextBadgeRightX = drawZeroErrorsBadge(g2d, theme, nextBadgeRightX);
                }

                final ModernSplitRangeAxis splitAxis = findSplitRangeAxis(chart.getPlot());
                if (splitAxis != null)
                {
                    drawSplitAxisBadge(g2d, theme, splitAxis, nextBadgeRightX);
                }
            }
            else
            {
                // prepare classic watermark settings
                g2d.setFont(theme.getSmallFont());
                g2d.setColor(WATERMARK_COLOR);

                // insert classic watermark
                final FontMetrics fontMetrics = g2d.getFontMetrics();
                final int textWidth = (int) fontMetrics.getStringBounds(WATERMARK_TEXT, g2d).getWidth();
                final int x = logicalWidth - (1 + 8 + textWidth);
                final int y = 1 + 8 + fontMetrics.getAscent();
                g2d.drawString(WATERMARK_TEXT, x, y);
            }
        }
        finally
        {
            g2d.dispose();
        }

        return bufferedImage;
    }

    private static XltChartTheme getActiveChartTheme()
    {
        return getActiveChartTheme(modernChartStyle);
    }

    private static XltChartTheme getActiveChartTheme(final boolean modern)
    {
        return modern ? MODERN_CHART_THEME : DEFAULT_CHART_THEME;
    }

    /**
     * Enables or disables the modern chart theme for subsequent chart rendering calls.
     *
     * @param modern
     *            {@code true} to render charts with the modern theme, {@code false} for the classic theme
     */
    public static void setModernChartStyle(final boolean modern)
    {
        modernChartStyle = modern;
    }

    /**
     * Returns whether the modern chart theme is currently active.
     *
     * @return {@code true} if the modern chart theme is active, {@code false} for classic
     */
    public static boolean isModernChartStyle()
    {
        return modernChartStyle;
    }

    /**
     * Sets the HiDPI pixel scale factor to apply when rendering charts in modern mode.
     *
     * @param factor
     *            the scale factor (must be a finite number >= 1.0; default: 2.0)
     */
    public static void setModernChartScaleFactor(final double factor)
    {
        if (java.lang.Double.isFinite(factor) && factor >= 1.0)
        {
            modernChartScaleFactor = factor;
        }
        else
        {
            throw new IllegalArgumentException("The modern chart scale factor must be a finite number >= 1.0, but was: " + factor);
        }
    }

    /**
     * Returns the HiDPI pixel scale factor applied when rendering charts in modern mode.
     *
     * @return the modern chart scale factor (>= 1.0)
     */
    public static double getModernChartScaleFactor()
    {
        return modernChartScaleFactor;
    }

    /**
     * Sets a single moving percentile curve drawn on runtime charts in modern reporting mode.
     *
     * @param percentile
     *            percentile value in {@code (0, 100)}, or {@code 0.0} to hide all percentile curves
     */
    public static void setModernRuntimePercentile(final double percentile)
    {
        if (percentile == 0.0)
        {
            modernRuntimePercentiles = new double[0];
        }
        else if (java.lang.Double.isFinite(percentile) && percentile > 0.0 && percentile < 100.0)
        {
            modernRuntimePercentiles = new double[]
                {
                    percentile
                };
        }
        else
        {
            throw new IllegalArgumentException(
                                               "The modern runtime percentile must be in (0, 100) or 0 to disable, but was: " + percentile);
        }
    }

    /**
     * Sets the moving percentile curve(s) drawn on runtime charts in modern reporting mode. Values are validated,
     * deduplicated, and sorted ascending; passing {@code null} or an empty array hides all percentile curves.
     *
     * @param percentiles
     *            percentile values in {@code (0, 100)}
     */
    public static void setModernRuntimePercentiles(final double... percentiles)
    {
        if (percentiles == null || percentiles.length == 0)
        {
            modernRuntimePercentiles = new double[0];
            return;
        }
        final java.util.TreeSet<java.lang.Double> sorted = new java.util.TreeSet<>();
        for (final double p : percentiles)
        {
            if (!java.lang.Double.isFinite(p) || p <= 0.0 || p >= 100.0)
            {
                throw new IllegalArgumentException("Each modern runtime percentile must be in (0, 100), but was: " + p);
            }
            sorted.add(p);
        }
        final double[] validated = new double[sorted.size()];
        int idx = 0;
        for (final double p : sorted)
        {
            validated[idx++] = p;
        }
        modernRuntimePercentiles = validated;
    }

    /**
     * Sets how individual sample values are displayed in modern report charts.
     *
     * @param mode
     *            {@link ChartValueDisplay#DOTS} (default) or {@link ChartValueDisplay#DENSITY} ({@code null} resets to
     *            default)
     */
    public static void setModernChartValueDisplay(final ChartValueDisplay mode)
    {
        modernChartValueDisplay = (mode != null) ? mode : DEFAULT_MODERN_CHART_VALUE_DISPLAY;
    }

    /**
     * Returns the active display mode for individual sample values in modern report charts.
     *
     * @return {@link ChartValueDisplay#DOTS} or {@link ChartValueDisplay#DENSITY}
     */
    public static ChartValueDisplay getModernChartValueDisplay()
    {
        return modernChartValueDisplay;
    }

    /**
     * Sets the outlier compression ratio ({@code globalMax / splitValue}) above which modern linear runtime charts
     * automatically activate a split linear + log-compressed outlier lane axis.
     *
     * @param ratio
     *            compression ratio threshold ({@code > 1.0}), or {@code <= 0.0} to disable automatic split axes
     */
    public static void setModernOutlierSplitRatio(final double ratio)
    {
        if (ratio <= 0.0 || (java.lang.Double.isFinite(ratio) && ratio > 1.0))
        {
            modernOutlierSplitRatio = ratio;
        }
        else
        {
            throw new IllegalArgumentException(
                                               "The modern outlier split ratio must be > 1.0 or <= 0 to disable, but was: " + ratio);
        }
    }

    /**
     * Returns the active outlier compression ratio threshold for automatic split-axis activation.
     *
     * @return split ratio threshold ({@code <= 0.0} when disabled)
     */
    public static double getModernOutlierSplitRatio()
    {
        return modernOutlierSplitRatio;
    }

    /**
     * Returns the sorted moving runtime percentiles configured for modern mode (empty array when disabled).
     *
     * @return copy of configured percentiles
     */
    public static double[] getModernRuntimePercentiles()
    {
        return modernRuntimePercentiles.clone();
    }

    /**
     * Returns the primary (lowest) moving runtime percentile in modern mode ({@code 0.0} when disabled).
     *
     * @return the primary configured percentile
     */
    public static double getModernRuntimePercentile()
    {
        final double[] active = modernRuntimePercentiles;
        return active.length > 0 ? active[0] : 0.0;
    }

    /**
     * Resets all global chart styling and WebP compression settings back to their classic/default initial values.
     */
    public static void resetModernDefaults()
    {
        modernChartStyle = false;
        modernChartScaleFactor = DEFAULT_MODERN_CHART_SCALE_FACTOR;
        modernRuntimePercentiles = DEFAULT_MODERN_RUNTIME_PERCENTILES.clone();
        modernChartValueDisplay = DEFAULT_MODERN_CHART_VALUE_DISPLAY;
        modernOutlierSplitRatio = DEFAULT_MODERN_OUTLIER_SPLIT_RATIO;
        webpCompressionFactor = DEFAULT_WEBP_COMPRESSION_FACTOR;
    }

    /**
     * Builds a bar time series aligned to {@code [startTime, endTime]} in modern mode where each bucket holds the sum of
     * event/error counts rather than a 1-second peak, and names the series with the active bucket resolution (e.g.
     * {@code Errors/4s}). Falls back to {@link #toStandardTimeSeries} in classic mode.
     *
     * @param valueSet
     *            source per-second count value set
     * @param minMaxValueSetSize
     *            target resolution size
     * @param startTime
     *            chart start time in ms
     * @param endTime
     *            chart end time in ms
     * @param baseName
     *            series base name (e.g. {@code "Errors"} or {@code "Events"})
     * @return populated time series
     */
    public static TimeSeries toAccumulatedBarTimeSeries(final ValueSet valueSet, final int minMaxValueSetSize, final long startTime,
                                                        final long endTime, final String baseName)
    {
        if (!modernChartStyle)
        {
            return toStandardTimeSeries(valueSet.toMinMaxValueSet(minMaxValueSetSize), baseName + "/s");
        }

        final IntMinMaxValueSet alignedSet = valueSet.toMinMaxValueSet(minMaxValueSetSize, startTime, endTime);
        final int scale = Math.max(1, alignedSet.getScale());
        final String seriesName = scale > 1 ? (baseName + "/" + scale + "s") : (baseName + "/s");
        final TimeSeries timeSeries = new TimeSeries(seriesName);

        if (alignedSet.getValueCount() > 0L)
        {
            final IntMinMaxValue[] values = alignedSet.getValues();
            long time = alignedSet.getFirstSecond();

            for (int i = 0; i < values.length; i++)
            {
                final IntMinMaxValue value = values[i];
                if (value != null && value.getAccumulatedValue() > 0L)
                {
                    timeSeries.addOrUpdate(getSecond(time), value.getAccumulatedValue());
                }
                time += scale * 1000L;
            }
        }

        return timeSeries;
    }

    /**
     * Returns whether the given time series contains at least one item strictly greater than zero.
     *
     * @param series
     *            time series (may be {@code null})
     * @return {@code true} if at least one item has value &gt; 0
     */
    public static boolean hasPositiveValues(final TimeSeries series)
    {
        if (series == null)
        {
            return false;
        }
        for (int i = 0; i < series.getItemCount(); i++)
        {
            final Number v = series.getValue(i);
            if (v != null && v.doubleValue() > 0.0)
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Overlays a crisp cumulative {@code Total Errors} curve on a modern error bar plot, anchored to a secondary
     * right-hand scale ranging from {@code 0} to the exact total error count.
     *
     * @param errorPlot
     *            target error bar plot
     * @param errorValueSet
     *            raw per-second error count value set
     * @param minMaxValueSetSize
     *            bucket resolution size
     * @param startTime
     *            chart start time in ms
     * @param endTime
     *            chart end time in ms
     * @param showRightAxis
     *            whether to display the secondary right-hand axis directly on {@code errorPlot} ({@code false} when
     *            paired with {@link #createErrorTotalRightAxisPlot(long)} in combined histogram layouts)
     * @return the cumulative total number of errors overlaid, or {@code 0} if no overlay was added
     */
    public static long addCumulativeErrorTotalOverlay(final XYPlot errorPlot, final ValueSet errorValueSet, final int minMaxValueSetSize,
                                                      final long startTime, final long endTime, final boolean showRightAxis)
    {
        return addCumulativeTotalOverlay(errorPlot, errorValueSet, minMaxValueSetSize, startTime, endTime, showRightAxis, "Total Errors",
                                         MODERN_COLOR_ERROR_AVG);
    }

    /**
     * Overlays a crisp cumulative {@code Total Events} curve on a modern event bar plot, anchored to a secondary
     * right-hand scale ranging from {@code 0} to the exact total event count.
     *
     * @param eventPlot
     *            target event bar plot
     * @param eventValueSet
     *            raw per-second event count value set
     * @param minMaxValueSetSize
     *            bucket resolution size
     * @param startTime
     *            chart start time in ms
     * @param endTime
     *            chart end time in ms
     * @param showRightAxis
     *            whether to display the secondary right-hand axis directly on {@code eventPlot} ({@code false} when
     *            paired with {@link #createEventTotalRightAxisPlot(long)} in combined histogram layouts)
     * @return the cumulative total number of events overlaid, or {@code 0} if no overlay was added
     */
    public static long addCumulativeEventTotalOverlay(final XYPlot eventPlot, final ValueSet eventValueSet, final int minMaxValueSetSize,
                                                      final long startTime, final long endTime, final boolean showRightAxis)
    {
        return addCumulativeTotalOverlay(eventPlot, eventValueSet, minMaxValueSetSize, startTime, endTime, showRightAxis, "Total Events",
                                         MODERN_COLOR_EVENT_TOTAL);
    }

    private static long addCumulativeTotalOverlay(final XYPlot plot, final ValueSet countValueSet, final int minMaxValueSetSize,
                                                  final long startTime, final long endTime, final boolean showRightAxis,
                                                  final String labelPrefix, final Color lineColor)
    {
        if (!modernChartStyle || plot == null || countValueSet == null || countValueSet.getValueCount() == 0L || startTime <= 0L ||
            endTime < startTime || endTime == java.lang.Long.MAX_VALUE)
        {
            return 0L;
        }

        final IntMinMaxValueSet alignedSet = countValueSet.toMinMaxValueSet(minMaxValueSetSize, startTime, endTime);
        if (alignedSet.getValueCount() == 0L)
        {
            return 0L;
        }

        final IntMinMaxValue[] values = alignedSet.getValues();
        final int n = values.length;
        if (n == 0)
        {
            return 0L;
        }

        final int scale = Math.max(1, alignedSet.getScale());
        long total = 0L;
        for (int i = 0; i < n; i++)
        {
            if (values[i] != null && values[i].getAccumulatedValue() > 0L)
            {
                total += values[i].getAccumulatedValue();
            }
        }
        if (total <= 0L)
        {
            return 0L;
        }

        final String seriesLabel = labelPrefix + " (" + ModernErrorRateAxis.formatTotalCount(total) + ")";
        final TimeSeries cumulativeSeries = new TimeSeries(seriesLabel);
        long running = 0L;
        long time = alignedSet.getFirstSecond();
        for (int i = 0; i < n; i++)
        {
            if (values[i] != null && values[i].getAccumulatedValue() > 0L)
            {
                running += values[i].getAccumulatedValue();
            }
            cumulativeSeries.addOrUpdate(getSecond(time), running);
            time += scale * 1000L;
        }

        final ModernErrorRateAxis rightAxis = new ModernErrorRateAxis(total, lineColor,
                                                                      MODERN_CHART_THEME.getSmallFont().deriveFont(9.5f));
        if (!showRightAxis)
        {
            rightAxis.setVisible(false);
        }

        plot.setDataset(1, new TimeSeriesCollection(cumulativeSeries));
        plot.setRangeAxis(1, rightAxis);
        plot.mapDatasetToRangeAxis(1, 1);
        plot.setRenderer(1, new ModernHaloLineRenderer(lineColor, 1.15f, MODERN_ERR_AVG_HALO, 2.0f));
        plot.setDatasetRenderingOrder(DatasetRenderingOrder.FORWARD);
        return total;
    }

    /**
     * Creates a lightweight right-hand axis companion plot that sits in the side-histogram spacer slot directly beside
     * a combined chart's error subplot, displaying {@code 0} and the exact cumulative total error count aligned
     * vertically with {@link #addCumulativeErrorTotalOverlay}.
     *
     * @param totalErrors
     *            cumulative total error count ({@code > 0})
     * @return companion plot, or a blank spacer plot when {@code totalErrors <= 0} or modern style is inactive
     */
    public static XYPlot createErrorTotalRightAxisPlot(final long totalErrors)
    {
        if (!modernChartStyle || totalErrors <= 0L)
        {
            return createSpacerPlot();
        }
        return new ModernRightTotalAxisPlot(totalErrors, MODERN_COLOR_ERROR_AVG);
    }

    /**
     * Creates a lightweight right-hand axis companion plot that sits in the side-histogram spacer slot directly beside
     * a combined chart's event subplot, displaying {@code 0} and the exact cumulative total event count aligned
     * vertically with {@link #addCumulativeEventTotalOverlay}.
     *
     * @param totalEvents
     *            cumulative total event count ({@code > 0})
     * @return companion plot, or a blank spacer plot when {@code totalEvents <= 0} or modern style is inactive
     */
    public static XYPlot createEventTotalRightAxisPlot(final long totalEvents)
    {
        if (!modernChartStyle || totalEvents <= 0L)
        {
            return createSpacerPlot();
        }
        return new ModernRightTotalAxisPlot(totalEvents, MODERN_COLOR_EVENT_TOTAL);
    }

    /**
     * Renders a crisp right-hand {@code 0 .. total} cumulative total axis aligned flush with the marginal histogram's
     * left spine in combined timer charts without shrinking the main runtime plot width.
     */
    private static final class ModernRightTotalAxisPlot extends XYPlot
    {
        private static final long serialVersionUID = 1L;

        private static final Color SPINE_COLOR = new Color(0x94A3B8);

        private static final Color SUBLABEL_COLOR = new Color(0x64748B);

        private final long totalCount;

        private final Color accentColor;

        private ModernRightTotalAxisPlot(final long totalCount, final Color accentColor)
        {
            super();
            this.totalCount = totalCount;
            this.accentColor = accentColor;
            setBackgroundAlpha(0.0f);
            setOutlineVisible(false);
            setDomainGridlinesVisible(false);
            setRangeGridlinesVisible(false);
        }

        @Override
        public void drawAnnotations(final Graphics2D g2, final Rectangle2D dataArea, final org.jfree.chart.plot.PlotRenderingInfo info)
        {
            super.drawAnnotations(g2, dataArea, info);
            if (dataArea == null || dataArea.getWidth() < 12.0 || dataArea.getHeight() < 14.0)
            {
                return;
            }

            final double x = dataArea.getMinX() + 0.5;
            final double yTop = dataArea.getMinY();
            final double yBottom = dataArea.getMaxY() - 0.5;
            final double h = Math.max(1.0, yBottom - yTop);
            final double yTotal = yBottom - (1.0 / ModernErrorRateAxis.HEADROOM_FACTOR) * h;

            final Object prevAa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
            final Object prevTextAa = g2.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
            final java.awt.Stroke prevStroke = g2.getStroke();
            final Font prevFont = g2.getFont();
            try
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                // Vertical spine aligned flush with the marginal histogram's left spine directly above
                g2.setPaint(SPINE_COLOR);
                g2.setStroke(new BasicStroke(1.0f));
                g2.draw(new java.awt.geom.Line2D.Double(x, yTop, x, yBottom));

                // Outward-right ticks at 0 and exact total
                g2.draw(new java.awt.geom.Line2D.Double(x, yTotal, x + 3.0, yTotal));
                g2.draw(new java.awt.geom.Line2D.Double(x, yBottom, x + 3.0, yBottom));

                final Font valueFont = MODERN_CHART_THEME.getSmallFont().deriveFont(9.5f);
                g2.setFont(valueFont);
                final FontMetrics valFm = g2.getFontMetrics();
                final float labelX = (float) (x + 5.5);

                // Exact total label aligned with the cumulative curve endpoint
                String totalText = ModernErrorRateAxis.formatTotalCount(totalCount);
                final double availW = dataArea.getWidth() - 6.5;
                if (valFm.stringWidth(totalText) > availW && totalCount >= 10_000L)
                {
                    totalText = String.format(Locale.US, "%.1fk", totalCount / 1_000.0).replace(".0k", "k");
                    if (valFm.stringWidth(totalText) > availW)
                    {
                        totalText = Math.round(totalCount / 1_000.0) + "k";
                    }
                }
                final double totalBaseline = Math.max(yTop + valFm.getAscent(), yTotal + (valFm.getAscent() - valFm.getDescent()) * 0.5);
                g2.setPaint(accentColor);
                g2.drawString(totalText, labelX, (float) totalBaseline);

                // Subtle "total" caption tucked directly below the top number when vertical space allows
                if (h >= 34.0)
                {
                    final Font subFont = MODERN_CHART_THEME.getSmallFont().deriveFont(8.5f);
                    g2.setFont(subFont);
                    final FontMetrics subFm = g2.getFontMetrics();
                    final double subBaseline = totalBaseline + subFm.getAscent() + 2.0;
                    if (subBaseline + 2.0 < yBottom - valFm.getAscent())
                    {
                        g2.setPaint(SUBLABEL_COLOR);
                        g2.drawString("total", labelX, (float) subBaseline);
                    }
                }

                // Baseline "0" label kept cleanly inside dataArea when vertical clearance allows
                final double zeroBaseline = yBottom - 1.0;
                if (totalBaseline + 2.0 < zeroBaseline - valFm.getAscent())
                {
                    g2.setFont(valueFont);
                    g2.setPaint(accentColor);
                    g2.drawString("0", labelX, (float) zeroBaseline);
                }
            }
            finally
            {
                g2.setFont(prevFont);
                g2.setStroke(prevStroke);
                if (prevAa != null)
                {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
                }
                if (prevTextAa != null)
                {
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, prevTextAa);
                }
            }
        }
    }

    /**
     * Marks a modern chart to render a compact {@code 0 errors} badge next to the {@code XLT} watermark when empty error
     * subplots are collapsed.
     *
     * @param chart
     *            target chart
     */
    public static void markZeroErrorsBadge(final JFreeChart chart)
    {
        if (modernChartStyle && chart != null && !hasZeroErrorsBadge(chart))
        {
            chart.addSubtitle(new ZeroErrorsBadgeTitle());
        }
    }

    static boolean hasZeroErrorsBadge(final JFreeChart chart)
    {
        for (int i = 0; i < chart.getSubtitleCount(); i++)
        {
            if (chart.getSubtitle(i) instanceof ZeroErrorsBadgeTitle)
            {
                return true;
            }
        }
        return false;
    }

    private static int drawZeroErrorsBadge(final Graphics2D g2d, final XltChartTheme theme, final int rightAnchorX)
    {
        final Object prevAa = g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        try
        {
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.setFont(theme.getExtraLargeFont().deriveFont(10.5f));
            final FontMetrics fm = g2d.getFontMetrics();
            final String label = "0 errors";
            final int bw = fm.stringWidth(label) + 12;
            final int bh = 17;
            final int bx = rightAnchorX - 10 - bw;
            final int by = 6;
            final RoundRectangle2D pill = new RoundRectangle2D.Double(bx, by, bw, bh, 8.0, 8.0);

            g2d.setColor(MODERN_ZERO_ERR_BG);
            g2d.fill(pill);
            g2d.setColor(MODERN_ZERO_ERR_BORDER);
            g2d.setStroke(new BasicStroke(1.0f));
            g2d.draw(pill);

            g2d.setColor(MODERN_ZERO_ERR_TEXT);
            final int ty = by + ((bh - fm.getHeight()) / 2) + fm.getAscent();
            g2d.drawString(label, bx + 6, ty);
            return bx;
        }
        finally
        {
            if (prevAa != null)
            {
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
            }
        }
    }

    private static int drawSplitAxisBadge(final Graphics2D g2d, final XltChartTheme theme, final ModernSplitRangeAxis splitAxis,
                                          final int rightAnchorX)
    {
        final Object prevAa = g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        try
        {
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.setFont(theme.getExtraLargeFont().deriveFont(10.5f));
            final FontMetrics fm = g2d.getFontMetrics();
            final String label = splitAxis.formatBadgeLabel();
            final int iconW = 9;
            final int iconGap = 4;
            final int padX = 7;
            final int bw = padX + iconW + iconGap + fm.stringWidth(label) + padX;
            final int bh = 17;
            final int bx = rightAnchorX - 10 - bw;
            final int by = 6;
            final RoundRectangle2D pill = new RoundRectangle2D.Double(bx, by, bw, bh, 8.0, 8.0);

            g2d.setColor(MODERN_SPLIT_BADGE_BG);
            g2d.fill(pill);
            g2d.setColor(MODERN_SPLIT_BADGE_BORDER);
            g2d.setStroke(new BasicStroke(1.0f));
            g2d.draw(pill);

            // Miniature torn-wave break icon linking the header badge directly to the paper tear
            final double ix = bx + padX;
            final double midY = by + bh * 0.5;
            final Path2D.Double upperWave = new Path2D.Double();
            upperWave.moveTo(ix, midY - 1.5);
            upperWave.lineTo(ix + 2.5, midY - 3.2);
            upperWave.lineTo(ix + 5.0, midY - 1.2);
            upperWave.lineTo(ix + 7.5, midY - 2.9);
            upperWave.lineTo(ix + iconW, midY - 1.5);

            final Path2D.Double lowerWave = new Path2D.Double();
            lowerWave.moveTo(ix, midY + 2.1);
            lowerWave.lineTo(ix + 2.5, midY + 0.4);
            lowerWave.lineTo(ix + 5.0, midY + 2.4);
            lowerWave.lineTo(ix + 7.5, midY + 0.7);
            lowerWave.lineTo(ix + iconW, midY + 2.1);

            g2d.setColor(MODERN_SPLIT_BADGE_TEXT);
            g2d.setStroke(new BasicStroke(1.05f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2d.draw(upperWave);
            g2d.draw(lowerWave);

            final int ty = by + ((bh - fm.getHeight()) / 2) + fm.getAscent();
            g2d.drawString(label, bx + padX + iconW + iconGap, ty);
            return bx;
        }
        finally
        {
            if (prevAa != null)
            {
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, prevAa);
            }
        }
    }

    /**
     * Recursively locates the first visible {@link ModernSplitRangeAxis} inside a chart's plot hierarchy.
     */
    static ModernSplitRangeAxis findSplitRangeAxis(final Plot plot)
    {
        if (plot instanceof CombinedRangeXYPlot combinedRange)
        {
            for (final Object sub : combinedRange.getSubplots())
            {
                final ModernSplitRangeAxis found = findSplitRangeAxis((Plot) sub);
                if (found != null)
                {
                    return found;
                }
            }
        }
        else if (plot instanceof CombinedDomainXYPlot combinedDomain)
        {
            for (final Object sub : combinedDomain.getSubplots())
            {
                final ModernSplitRangeAxis found = findSplitRangeAxis((Plot) sub);
                if (found != null)
                {
                    return found;
                }
            }
        }
        else if (plot instanceof XYPlot xyPlot)
        {
            final ValueAxis axis = xyPlot.getRangeAxis();
            if (axis instanceof ModernSplitRangeAxis splitAxis && axis.isVisible())
            {
                return splitAxis;
            }
        }
        return null;
    }

    /**
     * Evaluates whether extreme outliers severely compress a modern linear runtime plot and, if so, builds a
     * {@link ModernSplitRangeAxis} placing all continuous curves and core density in the linear lower canvas and
     * log-compressing the outlier tail above the torn break.
     */
    private static ModernSplitRangeAxis computeAutoSplitAxis(final TimeSeries series, final TimeSeries movingAverageSeries,
                                                             final MovingPercentileResult pctResult, final String rangeAxisTitle)
    {
        final int n = series.getItemCount();
        if (n == 0 || pctResult == null)
        {
            return null;
        }

        final long[] pooledBins = new long[SampleCountHistogram.BIN_COUNT];
        long totalSamples = 0L;
        int populatedBuckets = 0;
        double globalMin = java.lang.Double.POSITIVE_INFINITY;
        double globalMax = 0.0;

        for (int i = 0; i < n; i++)
        {
            final TimeSeriesDataItem item = series.getDataItem(i);
            if (item instanceof DoubleMinMaxTimeSeriesDataItem)
            {
                return null;
            }
            final long vc = extractSampleCount(item);
            if (vc > 0L)
            {
                totalSamples += vc;
                populatedBuckets++;
            }
            if (item instanceof IntMinMaxTimeSeriesDataItem intItem)
            {
                adjustPercentilePool(item, pooledBins, 1);
                if (intItem.getMinMaxValue().getValueCount() > 0)
                {
                    globalMin = Math.min(globalMin, intItem.getMinMaxValue().getMinimumValue());
                }
            }
            else if (item.getValue() != null && java.lang.Double.isFinite(item.getValue().doubleValue()))
            {
                adjustPercentilePool(item, pooledBins, 1);
                globalMin = Math.min(globalMin, item.getValue().doubleValue());
            }
            final double bucketMax = extractBucketMax(item);
            if (java.lang.Double.isFinite(bucketMax) && bucketMax > globalMax)
            {
                globalMax = bucketMax;
            }
        }

        if (globalMin < 0.0 || totalSamples < MIN_SPLIT_TOTAL_SAMPLES || populatedBuckets < MIN_SPLIT_POPULATED_BUCKETS
            || globalMax < MIN_SPLIT_GLOBAL_MAX)
        {
            return null;
        }

        // Anchor core ceiling to the 92nd percentile of Avg, P75, and P95 so a single extreme outlier inflating one
        // 5% moving window does not defeat auto-splitting, while genuine sustained ramps/outages still keep linear scale.
        double coreCeiling = 0.0;
        coreCeiling = Math.max(coreCeiling, seriesQuantile(movingAverageSeries, 0.92));
        coreCeiling = Math.max(coreCeiling, arrayQuantile(pctResult.coreP95, 0.92));
        coreCeiling = Math.max(coreCeiling, arrayQuantile(pctResult.p75, 0.92));

        if (coreCeiling <= 0.0)
        {
            return null;
        }

        // Use the highest configured percentile (e.g. P99 when "95, 99" is active) as the upper ceiling anchor with
        // safety room, capped at 2.2x coreCeiling so heavy-tailed aggregates never squash Avg/P95. Use the 75th
        // percentile of the moving curve alongside the global quantile so a few isolated spikes in sparse windows do
        // not inflate the split threshold.
        final double highestPct = (pctResult.highestPercentile > 0.0) ? pctResult.highestPercentile : 99.0;
        final double globalCeiling = SampleCountHistogram.pickQuantileFromPool(pooledBins, totalSamples,
                                                                               Math.max(0.99, highestPct / 100.0), coreCeiling, globalMin,
                                                                               globalMax);
        final double highestCurveCeiling = arrayQuantile(pctResult.upperThresholds, 0.75);
        final double rawTailAnchor = Math.max(highestCurveCeiling, globalCeiling);
        final double tailAnchor = Math.min(rawTailAnchor, coreCeiling * 2.2);
        final double coreTarget = Math.max(coreCeiling * 1.35, tailAnchor * 1.15);
        final double splitValue = niceSplitRoundUp(Math.max(10.0, coreTarget));

        if (globalMax < splitValue * modernOutlierSplitRatio)
        {
            return null;
        }

        // Guard against splitting genuinely bimodal distributions with a large upper mass
        final long upperCount = SampleCountHistogram.countAbove(pooledBins, splitValue);
        if ((upperCount / (double) totalSamples) > MAX_SPLIT_UPPER_TAIL_SHARE)
        {
            return null;
        }

        final double upperMax = Math.max(splitValue * 2.0, niceSplitRoundUp(globalMax * 1.08));
        return new ModernSplitRangeAxis(rangeAxisTitle, splitValue, upperMax);
    }

    private static double seriesQuantile(final TimeSeries series, final double fraction)
    {
        if (series == null || series.getItemCount() == 0)
        {
            return 0.0;
        }
        final int n = series.getItemCount();
        final double[] vals = new double[n];
        int count = 0;
        for (int i = 0; i < n; i++)
        {
            final Number v = series.getValue(i);
            if (v != null && java.lang.Double.isFinite(v.doubleValue()))
            {
                vals[count++] = v.doubleValue();
            }
        }
        if (count == 0)
        {
            return 0.0;
        }
        Arrays.sort(vals, 0, count);
        return pickSortedQuantile(vals, count, fraction);
    }

    private static double arrayQuantile(final double[] source, final double fraction)
    {
        if (source == null || source.length == 0)
        {
            return 0.0;
        }
        final double[] vals = new double[source.length];
        int count = 0;
        for (final double v : source)
        {
            if (java.lang.Double.isFinite(v))
            {
                vals[count++] = v;
            }
        }
        if (count == 0)
        {
            return 0.0;
        }
        Arrays.sort(vals, 0, count);
        return pickSortedQuantile(vals, count, fraction);
    }

    private static double niceSplitRoundUp(final double value)
    {
        if (!java.lang.Double.isFinite(value) || value <= 0.0)
        {
            return 10.0;
        }
        final double exp = Math.floor(Math.log10(value));
        final double base = Math.pow(10.0, exp);
        final double norm = value / base;
        for (final double m : SPLIT_NICE_MULTIPLIERS)
        {
            if (norm <= m + 1.0e-9)
            {
                return m * base;
            }
        }
        return 10.0 * base;
    }

    private static final class ZeroErrorsBadgeTitle extends Title
    {
        private static final long serialVersionUID = 1L;

        @Override
        public Size2D arrange(final Graphics2D g2, final RectangleConstraint constraint)
        {
            return new Size2D(0.0, 0.0);
        }

        @Override
        public void draw(final Graphics2D g2, final Rectangle2D area)
        {
        }

        @Override
        public Object draw(final Graphics2D g2, final Rectangle2D area, final Object params)
        {
            return null;
        }
    }

    /**
     * Saves the given buffered image in the WebP format to a given file.
     *
     * @param bufferedImage
     *            the buffered image
     * @param outputFile
     *            the target file
     */
    private static void saveImage(final BufferedImage bufferedImage, final File outputFile)
    {
        final BufferedImage safeImage = clampImageToWebpLimit(bufferedImage);

        // Encode image as webp using default settings and save it as webp file
        final ImageWriter writer = ImageIO.getImageWritersByMIMEType("image/webp").next();
        try
        {
            // Set parameters for lossless webp files
            final WebPWriteParam writeParam = new WebPWriteParam(writer.getLocale());

            // Notify encoder to consider WebPWriteParams
            writeParam.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);

            // Set lossless compression
            writeParam.setCompressionType(writeParam.getCompressionTypes()[WebPWriteParam.LOSSLESS_COMPRESSION]);

            // Set quality of images
            writeParam.setCompressionQuality(webpCompressionFactor);

            // create parent directories if they don't exist
            final File parentDir = outputFile.getParentFile();
            if (parentDir != null)
            {
                Files.createDirectories(parentDir.toPath());
            }

            // save the image and delete any partial/0-byte file on failure
            boolean success = false;
            try (final FileImageOutputStream fios = new FileImageOutputStream(outputFile))
            {
                writer.setOutput(fios);
                writer.write(null, new IIOImage(safeImage, null, null), writeParam);
                success = true;
            }
            finally
            {
                if (!success)
                {
                    Files.deleteIfExists(outputFile.toPath());
                }
            }
        }
        catch (final IOException e)
        {
            log.error("Failed to save chart to file: " + outputFile, e);
        }
        finally
        {
            // clean up
            writer.dispose();
        }
    }

    private static BufferedImage clampImageToWebpLimit(final BufferedImage image)
    {
        final int w = image.getWidth();
        final int h = image.getHeight();
        if (w <= MAX_WEBP_DIMENSION && h <= MAX_WEBP_DIMENSION)
        {
            return image;
        }

        final double scale = Math.min((double) MAX_WEBP_DIMENSION / w, (double) MAX_WEBP_DIMENSION / h);
        final int targetW = Math.clamp((int) Math.floor(w * scale), 1, MAX_WEBP_DIMENSION);
        final int targetH = Math.clamp((int) Math.floor(h * scale), 1, MAX_WEBP_DIMENSION);
        final BufferedImage scaled = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = scaled.createGraphics();
        try
        {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(image, 0, 0, targetW, targetH, null);
        }
        finally
        {
            g2.dispose();
        }
        return scaled;
    }

    /**
     * Adds the given time series collection and axis title to the given chart.
     *
     * @param chart
     *            the chart to modify
     * @param rangeAxisTitle
     *            the name of the y-axis
     * @param seriesConfigurations
     *            the time series configurations to show
     */
    public static void setAxisTimeSeriesCollection(final JFreeChart chart, final int axisIndex, final String rangeAxisTitle,
                                                   final List<TimeSeriesConfiguration> seriesConfigurations)
    {
        final XYPlot plot = (XYPlot) chart.getPlot();
        final int dsCount = plot.getDatasetCount();

        // initialize renderer and series collection
        final XYItemRenderer renderer = createLineRenderer((ColorSet) null);
        final TimeSeriesCollection seriesCollection = new TimeSeriesCollection();

        // setup renderer and build series collection
        for (int index = 0; index < seriesConfigurations.size(); index++)
        {
            final TimeSeriesConfiguration seriesConfig = seriesConfigurations.get(index);

            // add series to collection
            seriesCollection.addSeries(seriesConfig.getTimeSeries());

            // update renderer (line style)
            final TimeSeriesConfiguration.Style style = seriesConfig.getStyle();
            if (style != TimeSeriesConfiguration.Style.LINE)
            {
                final float lineWidth = 0.5f;
                final float dash[] =
                    {
                        5.0f
                    };
                final float dot[] =
                    {
                        lineWidth
                    };

                BasicStroke stroke;
                switch (style)
                {
                    case DASH:
                    {
                        stroke = new BasicStroke(lineWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0f, dash, 0.0f);
                        break;
                    }
                    case DOT:
                    {
                        stroke = new BasicStroke(lineWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 2.0f, dot, 0.0f);
                        break;
                    }
                    default:
                    {
                        log.warn("unknown line style '" + style + "'. Use LINE style by default.");
                        stroke = new BasicStroke(lineWidth);
                    }
                }
                renderer.setSeriesStroke(index, stroke);
            }

            // define color
            final ColorSet colorSet = axisIndex < 1 ? ColorSet.A : ColorSet.B;
            final Color color = seriesConfig.getColor() != null ? seriesConfig.getColor()
                                                                : colorSet.get((index + colorSet.size()) % colorSet.size());

            // update renderer (color)
            renderer.setSeriesPaint(index, color);
        }

        // set y-Axis
        final NumberAxis yAxis = createNumberAxis(rangeAxisTitle != null ? rangeAxisTitle : DEFAULT_VALUE_AXIS_TITLE);

        // update plot
        plot.setDataset(dsCount, seriesCollection);
        plot.setRangeAxis(axisIndex == 1 ? 1 : 0, yAxis);
        plot.mapDatasetToRangeAxis(dsCount, axisIndex == 1 ? 1 : 0);
        plot.setRenderer(dsCount, renderer);
    }

    /**
     * Creates a new time series with the given name from the passed min-max value set. The data items in the time
     * series will be {@link DoubleMinMaxTimeSeriesDataItem} objects, so the minimum/maximum/count/accumulated value
     * properties of a {@link DoubleMinMaxValue} will still be available.
     *
     * @param valueSet
     *            the source min-max value set
     * @param timeSeriesName
     *            the name of the time series
     * @return the time series
     */
    public static TimeSeries toMinMaxTimeSeries(final DoubleMinMaxValueSet valueSet, final String timeSeriesName)
    {
        final TimeSeries timeSeries = new TimeSeries(timeSeriesName);

        if (valueSet.getValueCount() > 0)
        {
            final DoubleMinMaxValue[] values = valueSet.getValues();
            long time = valueSet.getFirstSecond();
            final long timeIncrement = valueSet.getScale() * 1000L;

            for (int i = 0; i < values.length; i++)
            {
                final DoubleMinMaxValue value = values[i];
                if (value != null)
                {
                    final Second second = getSecond(time);
                    timeSeries.add(new DoubleMinMaxTimeSeriesDataItem(second, value));
                }

                time += timeIncrement;
            }
        }

        return timeSeries;
    }

    /**
     * Creates a new time series with the given name from the passed min-max value set. The data items in the time
     * series will be {@link IntMinMaxTimeSeriesDataItem} objects, so the minimum/maximum/count/accumulated value
     * properties of a {@link IntMinMaxValue} will still be available.
     *
     * @param minMaxValueSet
     *            the source min-max value set
     * @param timeSeriesName
     *            the name of the time series
     * @return the time series
     */
    public static TimeSeries toMinMaxTimeSeries(final IntMinMaxValueSet minMaxValueSet, final String timeSeriesName)
    {
        final TimeSeries timeSeries = new TimeSeries(timeSeriesName);

        if (minMaxValueSet.getValueCount() > 0)
        {
            final IntMinMaxValue[] values = minMaxValueSet.getValues();
            long time = minMaxValueSet.getFirstSecond();
            final long timeIncrement = minMaxValueSet.getScale() * 1000L;

            for (int i = 0; i < values.length; i++)
            {
                final IntMinMaxValue value = values[i];

                if (value != null)
                {
                    final Second second = getSecond(time);

                    timeSeries.add(new IntMinMaxTimeSeriesDataItem(second, value));
                }

                time += timeIncrement;
            }
        }

        return timeSeries;
    }

    /**
     * Creates a new time series with the given name from the passed min-max value set. The data items in the time
     * series will get the maximum value from the corresponding value in the value set. This is especially useful for
     * bar charts.
     *
     * @param minMaxValueSet
     *            the source min-max value set
     * @param timeSeriesName
     *            the name of the time series
     * @return the time series
     */
    public static TimeSeries toStandardTimeSeries(final IntMinMaxValueSet minMaxValueSet, final String timeSeriesName)
    {
        final TimeSeries timeSeries = new TimeSeries(timeSeriesName);

        if (minMaxValueSet.getValueCount() > 0)
        {
            final IntMinMaxValue[] values = minMaxValueSet.getValues();
            long time = minMaxValueSet.getFirstSecond();
            final long timeIncrement = minMaxValueSet.getScale() * 1000L;

            for (int i = 0; i < values.length; i++)
            {
                final IntMinMaxValue value = values[i];

                if (value != null)
                {
                    final Second second = getSecond(time);

                    timeSeries.add(second, value.getMaximumValue());
                }

                time += timeIncrement;
            }
        }

        return timeSeries;
    }

    /**
     * Creates a time series with rate values calculated from the given count/total count values sets. This method
     * assumes that the count value set is always a sub set of the total count value set.
     *
     * @param countValueSet
     *            the count values
     * @param totalCountValueSet
     *            the total count values
     * @param minMaxValueSetSize
     *            the size to use for min-max value sets
     * @return the rate time series
     */
    public static TimeSeries calculateRateTimeSeries(final ValueSet countValueSet, final ValueSet totalCountValueSet,
                                                     final int minMaxValueSetSize, final String seriesName)
    {
        final TimeSeries rateTimeSeries = new TimeSeries(seriesName);

        // leave early if there are no total count values
        if (totalCountValueSet.getValueCount() == 0)
        {
            return rateTimeSeries;
        }

        // make the count value set the same size as the total count set by simply adding 0 values
        countValueSet.addOrUpdateValue(totalCountValueSet.getMinimumTime(), 0);
        countValueSet.addOrUpdateValue(totalCountValueSet.getMaximumTime(), 0);

        // get start time (values are equal for both input value sets)
        long time = totalCountValueSet.getMinimumTime();

        // calculate the rate time series
        final int[] counts = countValueSet.getValues();
        final int[] totalCounts = totalCountValueSet.getValues();

        for (int i = 0; i < counts.length; i++)
        {
            // create rate values only when there have been finished transactions
            if (totalCounts[i] > 0)
            {
                final double rate = 100.0 * counts[i] / totalCounts[i];
                rateTimeSeries.add(getSecond(time), rate);
            }

            time = time + 1000;
        }

        return rateTimeSeries;
    }

    /**
     * Returns a time series safe for logarithmic axes by replacing negative or 0 values with a very small positive
     * number on a fresh copy without mutating the input {@link TimeSeries} (which may be shared concurrently across
     * linear chart and JSON export tasks). Returns {@code timeSeries} unchanged when all items are already positive.
     *
     * @param timeSeries
     *            the time series
     * @return an adjusted copy if any item was {@code <= 0}, or {@code timeSeries} unchanged otherwise
     */
    public static TimeSeries adjustSeriesForLogarithmicAxes(final TimeSeries timeSeries)
    {
        if (timeSeries == null)
        {
            return null;
        }

        final int itemCount = timeSeries.getItemCount();
        boolean needsAdjustment = false;
        for (int i = 0; i < itemCount; i++)
        {
            final Number val = timeSeries.getValue(i);
            if (val != null && val.doubleValue() <= 0.0)
            {
                needsAdjustment = true;
                break;
            }
        }
        if (!needsAdjustment)
        {
            return timeSeries;
        }

        final TimeSeries adjusted = new TimeSeries(timeSeries.getKey());
        for (int i = 0; i < itemCount; i++)
        {
            final TimeSeriesDataItem dataItem = timeSeries.getDataItem(i);
            final Number val = dataItem.getValue();
            if (val != null && val.doubleValue() <= 0.0)
            {
                dataItem.setValue(MIN_VALUE_FOR_LOGARITHMIC_AXES);
            }
            adjusted.add(dataItem);
        }
        return adjusted;
    }

    /**
     * Sets the compression factor (0 -> fastest compression, 1 -> highest compression) to use when creating Webp
     * images.
     *
     * @param factor
     *            the compression factor (0 -> fastest compression, 1 -> highest compression)
     */
    public static void setWebpCompressionFactor(final float factor)
    {
        if (0 <= factor && factor <= 1)
        {
            webpCompressionFactor = factor;
        }
        else
        {
            throw new IllegalArgumentException("The Webp compression factor must be between 0...1");
        }
    }

    /**
     * Returns the compression factor to use when creating Webp images.
     *
     * @return the compression factor (0 -> fastest compression, 1 -> highest compression)
     */
    public static float getWebpCompressionFactor()
    {
        return webpCompressionFactor;
    }

    /**
     * Fixes the given interval series such that negative or 0 values are replaced with a very small positive number so
     * the interval series can be used together with logarithmic axes.
     *
     * @param intervalSeries
     *            the interval series
     */
    public static void adjustSeriesForLogarithmicAxes(final XYIntervalSeries intervalSeries)
    {
        if (intervalSeries == null || intervalSeries.getItemCount() == 0)
        {
            return;
        }

        final int itemCount = intervalSeries.getItemCount();
        boolean needsAdjustment = false;
        for (int i = 0; i < itemCount; i++)
        {
            final XYIntervalDataItem dataItem = (XYIntervalDataItem) intervalSeries.getDataItem(i);
            final double yLowVal = dataItem.getYLowValue();
            final double yVal = dataItem.getYValue();
            final double yHighVal = dataItem.getYHighValue();
            if (!java.lang.Double.isFinite(yLowVal) || yLowVal <= 0.0
                || !java.lang.Double.isFinite(yVal) || yVal <= 0.0
                || !java.lang.Double.isFinite(yHighVal) || yHighVal <= 0.0)
            {
                needsAdjustment = true;
                break;
            }
        }
        if (!needsAdjustment)
        {
            return;
        }

        final List<XYIntervalDataItem> snapshot = new ArrayList<>(itemCount);
        for (int i = 0; i < itemCount; i++)
        {
            snapshot.add((XYIntervalDataItem) intervalSeries.getDataItem(i));
        }

        intervalSeries.clear();
        for (final XYIntervalDataItem dataItem : snapshot)
        {
            final double x = dataItem.getX().doubleValue();
            final double xLow = dataItem.getXLowValue();
            final double xHigh = dataItem.getXHighValue();
            final double rawLow = dataItem.getYLowValue();
            final double rawMid = dataItem.getYValue();
            final double rawHigh = dataItem.getYHighValue();

            final double clampedLow = (!java.lang.Double.isFinite(rawLow) || rawLow <= 0.0) ? MIN_VALUE_FOR_LOGARITHMIC_AXES : rawLow;
            final double clampedHigh = (!java.lang.Double.isFinite(rawHigh) || rawHigh <= 0.0) ? MIN_VALUE_FOR_LOGARITHMIC_AXES : rawHigh;
            final double yLow = Math.min(clampedLow, clampedHigh);
            final double yHigh = Math.max(clampedLow, clampedHigh);
            final double y = (!java.lang.Double.isFinite(rawMid) || rawMid <= 0.0) ? yLow : Math.clamp(rawMid, yLow, yHigh);

            intervalSeries.add(x, xLow, xHigh, y, yLow, yHigh);
        }
    }

    /**
     * Private constructor to avoid object instantiation.
     */
    private JFreeChartUtils()
    {
    }
}
