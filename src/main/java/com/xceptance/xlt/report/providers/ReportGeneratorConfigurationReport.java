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
package com.xceptance.xlt.report.providers;

import com.thoughtworks.xstream.annotations.XStreamAlias;
import com.xceptance.xlt.report.ReportGeneratorConfiguration;

import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Represents report generator configuration values that were used during report creation and should be shown in the
 * report.
 */
@XStreamAlias("reportGeneratorConfiguration")
public class ReportGeneratorConfigurationReport
{
    /**
     * The number of requests per bucket in the "Slowest Requests" report.
     */
    public int slowestRequestsPerBucket;

    /**
     * The total number of requests in the "Slowest Requests" report.
     */
    public int slowestRequestsTotal;

    /**
     * The minimum runtime of requests in the "Slowest Requests" report.
     */
    public int slowestRequestsMinRuntime;

    /**
     * The maximum runtime of requests in the "Slowest Requests" report.
     */
    public int slowestRequestsMaxRuntime;

    /**
     * Indicates if dynamic charts are enabled in the report.
     */
    public boolean dynamicChartsEnabled;

    /**
     * Indicates if standalone request runtime histogram charts are enabled in the report.
     */
    public boolean requestHistogramChartsEnabled;

    /**
     * The display label of the time zone used for report creation.
     */
    public String timeZoneLabel;

    /**
     * The offset of the time zone used for report creation compared to UTC (in milliseconds).
     */
    public int timeZoneOffset;

    /**
     * The target height for charts.
     */
    public int chartHeight;

    /**
     * The target width for charts.
     */
    public int chartWidth;

    ReportGeneratorConfigurationReport(ReportGeneratorConfiguration config)
    {
        this.slowestRequestsPerBucket = config.getSlowestRequestsPerBucket();
        this.slowestRequestsTotal = config.getSlowestRequestsTotal();
        this.slowestRequestsMinRuntime = config.getSlowestRequestsMinRuntime();
        this.slowestRequestsMaxRuntime = config.getSlowestRequestsMaxRuntime();
        this.dynamicChartsEnabled = config.dynamicChartsEnabled();
        this.requestHistogramChartsEnabled = config.requestHistogramChartsEnabled();

        final TimeZone tz = TimeZone.getDefault();
        timeZoneLabel = tz.getDisplayName(tz.inDaylightTime(new Date(config.getChartStartTime())), TimeZone.SHORT, Locale.US);
        timeZoneOffset = tz.getOffset(config.getChartStartTime());

        this.chartHeight = config.getChartHeight();
        this.chartWidth = config.getChartWidth();
    }
}
