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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import com.xceptance.common.util.AbstractConfiguration;
import com.xceptance.xlt.common.XltConstants;
import com.xceptance.xlt.engine.XltExecutionContext;
import com.xceptance.xlt.report.ReportGeneratorConfiguration.UiMode;
import com.xceptance.xlt.report.modern.ModernComparisonReportGenerator;
import com.xceptance.xlt.report.util.ElementSpecification;
import com.xceptance.xlt.report.util.ReportUtils;

/**
 *
 */
public class DiffReportGeneratorConfiguration extends AbstractConfiguration
{
    private static final String PROP_PREFIX = XltConstants.XLT_PACKAGE_PATH + ".diffreportgenerator.";

    private static final String PROP_REPORTS_ROOT_DIR = PROP_PREFIX + "reports";

    public static final String PROP_UI_MODE = PROP_PREFIX + "ui";

    public static final String PROP_LINK_TO_REPORTS = PROP_PREFIX + "linkToReports";

    public static final String PROP_THRESHOLDS_RUNTIME_RELATIVE_PERCENTAGE = PROP_PREFIX + "thresholds.runtime.relativePercentage";

    public static final String PROP_THRESHOLDS_RUNTIME_MIN_ABS_MS = PROP_PREFIX + "thresholds.runtime.minAbsMs";

    public static final String PROP_THRESHOLDS_RUNTIME_FORCE_ABS_MS = PROP_PREFIX + "thresholds.runtime.forceAbsMs";

    public static final String PROP_THRESHOLDS_ERRORS_RELATIVE_PERCENTAGE = PROP_PREFIX + "thresholds.errors.relativePercentage";

    public static final String PROP_THRESHOLDS_ERRORS_MIN_ABS = PROP_PREFIX + "thresholds.errors.minAbs";

    private static final String PROP_TRANSFORMATIONS_PREFIX = PROP_PREFIX + "transformations.";

    private static final String PROP_TRANSFORMATIONS_STYLE_SHEET_FILE_SUFFIX = ".styleSheetFileName";

    private static final String PROP_TRANSFORMATIONS_OUTPUT_FILE_SUFFIX = ".outputFileName";

    private final File configDirectory;

    private final File homeDirectory;

    private final File reportsRootDirectory;

    private final List<String> styleSheetFileNames;

    private final List<String> outputFileNames;

    private final UiMode uiMode;

    private final boolean linkToReports;

    private final ModernComparisonReportGenerator.ComparisonThresholds comparisonThresholds;

    public DiffReportGeneratorConfiguration() throws IOException
    {
        this(XltExecutionContext.getCurrent().getXltHomeDir(), XltExecutionContext.getCurrent().getXltConfigDir(), null);
    }

    /**
     * Creates a new diff report generator configuration for an explicit XLT home/config directory and optional override
     * properties.
     *
     * @param homeDir
     *            the XLT home directory
     * @param configDir
     *            the XLT configuration directory
     * @param overrideProperties
     *            optional properties overriding values loaded from {@code diffreportgenerator.properties}
     * @throws IOException
     *             if reading the configuration properties fails
     */
    public DiffReportGeneratorConfiguration(final File homeDir, final File configDir, final Properties overrideProperties)
        throws IOException
    {
        homeDirectory = homeDir;
        configDirectory = configDir;

        loadProperties(new File(configDirectory, XltConstants.DIFF_REPORT_PROPERTY_FILENAME));

        final String sysUi = System.getProperty(PROP_UI_MODE);
        if (sysUi != null)
        {
            final Properties p = new Properties();
            p.setProperty(PROP_UI_MODE, sysUi);
            addProperties(p);
        }
        final String sysLinkToReports = System.getProperty(PROP_LINK_TO_REPORTS);
        if (sysLinkToReports != null)
        {
            final Properties p = new Properties();
            p.setProperty(PROP_LINK_TO_REPORTS, sysLinkToReports);
            addProperties(p);
        }
        for (final String key : new String[] { PROP_THRESHOLDS_RUNTIME_RELATIVE_PERCENTAGE, PROP_THRESHOLDS_RUNTIME_MIN_ABS_MS,
                                               PROP_THRESHOLDS_RUNTIME_FORCE_ABS_MS, PROP_THRESHOLDS_ERRORS_RELATIVE_PERCENTAGE,
                                               PROP_THRESHOLDS_ERRORS_MIN_ABS })
        {
            final String sysVal = System.getProperty(key);
            if (sysVal != null)
            {
                final Properties p = new Properties();
                p.setProperty(key, sysVal);
                addProperties(p);
            }
        }
        if (overrideProperties != null)
        {
            addProperties(overrideProperties);
        }

        File reportsRootDir = getFileProperty(PROP_REPORTS_ROOT_DIR, new File(homeDirectory, XltConstants.REPORT_ROOT_DIR));
        if (!reportsRootDir.isAbsolute())
        {
            reportsRootDir = new File(homeDirectory, reportsRootDir.getPath());
        }

        reportsRootDirectory = reportsRootDir;

        uiMode = getEnumProperty(UiMode.class, PROP_UI_MODE, UiMode.MODERN);
        final String rawLinkToReports = getNonEmptyStringProperty(PROP_LINK_TO_REPORTS, null);
        linkToReports = rawLinkToReports != null
                        ? ModernComparisonReportGenerator.parseLinkToReportsOptionValue(rawLinkToReports)
                        : false;

        comparisonThresholds = new ModernComparisonReportGenerator.ComparisonThresholds(
            getDoubleProperty(PROP_THRESHOLDS_RUNTIME_RELATIVE_PERCENTAGE, ModernComparisonReportGenerator.ComparisonThresholds.DEFAULT_RUNTIME_RELATIVE_PERCENTAGE),
            getLongProperty(PROP_THRESHOLDS_RUNTIME_MIN_ABS_MS, ModernComparisonReportGenerator.ComparisonThresholds.DEFAULT_RUNTIME_MIN_ABS_MS),
            getLongProperty(PROP_THRESHOLDS_RUNTIME_FORCE_ABS_MS, ModernComparisonReportGenerator.ComparisonThresholds.DEFAULT_RUNTIME_FORCE_ABS_MS),
            getDoubleProperty(PROP_THRESHOLDS_ERRORS_RELATIVE_PERCENTAGE, ModernComparisonReportGenerator.ComparisonThresholds.DEFAULT_ERRORS_RELATIVE_PERCENTAGE),
            getIntProperty(PROP_THRESHOLDS_ERRORS_MIN_ABS, ModernComparisonReportGenerator.ComparisonThresholds.DEFAULT_ERRORS_MIN_ABS));

        // load the transformation configuration
        outputFileNames = new ArrayList<String>();
        styleSheetFileNames = new ArrayList<String>();

        readTransformations(outputFileNames, styleSheetFileNames);

    }

    /**
     * Returns the directory where the master controller's configuration is located.
     * 
     * @return the config directory
     */
    public File getConfigDirectory()
    {
        return configDirectory;
    }

    public List<ElementSpecification> getDiffElementSpecifications()
    {
        final List<ElementSpecification> specs = new ArrayList<ElementSpecification>();

        // HACK: read from configuration instead
        specs.add(new ElementSpecification("/testreport/transactions/transaction", "name"));
        specs.add(new ElementSpecification("/testreport/actions/action", "name"));
        specs.add(new ElementSpecification("/testreport/requests/request", "name"));
        specs.add(new ElementSpecification("/testreport/pageLoadTimings/pageLoadTiming", "name"));
        specs.add(new ElementSpecification("/testreport/customTimers/customTimer", "name"));
        specs.add(new ElementSpecification("/testreport/customValues/customValue", "name"));
        specs.add(new ElementSpecification("/testreport/webVitalsList/webVitals", "name"));

        specs.add(new ElementSpecification("/testreport/summary/transactions", "name"));
        specs.add(new ElementSpecification("/testreport/summary/actions", "name"));
        specs.add(new ElementSpecification("/testreport/summary/requests", "name"));
        specs.add(new ElementSpecification("/testreport/summary/pageLoadTimings", "name"));
        specs.add(new ElementSpecification("/testreport/summary/customTimers", "name"));
        specs.add(new ElementSpecification("/testreport/summary/customValues", "name"));
        specs.add(new ElementSpecification("/testreport/summary/webVitalsList", "name"));

        return specs;
    }

    public List<ElementSpecification> getCopyElementSpecifications()
    {
        final List<ElementSpecification> specs = new ArrayList<ElementSpecification>();

        // HACK: read from configuration instead
        specs.add(new ElementSpecification("/testreport/general", null));
        specs.add(new ElementSpecification("/testreport/configuration/loadProfile", null));
        specs.add(new ElementSpecification("/testreport/configuration/comments", null));
        specs.add(new ElementSpecification("/testreport/configuration/properties", null));
        specs.add(new ElementSpecification(ReportUtils.XPATH_PROJECT_NAME, null));

        return specs;
    }

    /**
     * Returns the master controller's home directory.
     * 
     * @return the home directory
     */
    public File getHomeDirectory()
    {
        return homeDirectory;
    }

    /**
     * Returns the root report directory
     * 
     * @return the root report directory
     */
    public File getReportsRootDirectory()
    {
        return reportsRootDirectory;
    }

    /**
     * Return a list of output files names
     * 
     * @return a list of files names
     */
    public List<String> getOutputFileNames()
    {
        return outputFileNames;
    }

    /**
     * Return a list of style sheets for rendering
     * 
     * @return a list of style sheet file names
     */
    public List<String> getStyleSheetFileNames()
    {
        return styleSheetFileNames;
    }

    /**
     * Returns the configured UI rendering mode ({@link UiMode#MODERN} by default).
     *
     * @return the configured UI mode
     */
    public UiMode getUiMode()
    {
        return uiMode;
    }

    /**
     * Returns whether the modern comparison report UI is enabled.
     *
     * @return {@code true} if {@link UiMode#MODERN} is configured, {@code false} for {@link UiMode#CLASSIC}
     */
    public boolean isModernUi()
    {
        return uiMode == UiMode.MODERN;
    }

    /**
     * Returns whether relative links to the individual single-run load test reports shall be generated in modern
     * difference reports ({@code false} by default).
     *
     * @return {@code true} if links to source reports are enabled, {@code false} otherwise
     */
    public boolean isLinkToReports()
    {
        return linkToReports;
    }

    /**
     * Returns the configured comparison thresholds for highlighting and classifying regressions/improvements in modern
     * difference reports.
     *
     * @return the configured comparison thresholds
     */
    public ModernComparisonReportGenerator.ComparisonThresholds getComparisonThresholds()
    {
        return comparisonThresholds;
    }

    /**
     * Reads the transformation configurations. The style sheet file names and output file names for each transformation
     * are added to the respective lists passed as parameters.
     * 
     * @param outputFileNames
     *            the list of output file names
     * @param styleSheetFileNames
     *            the list of style sheet file names
     */
    public void readTransformations(final List<String> outputFileNames, final List<String> styleSheetFileNames)
    {
        final Set<String> keys = getPropertyKeyFragment(PROP_TRANSFORMATIONS_PREFIX);
        for (final String key : keys)
        {
            final String propertyPrefix = PROP_TRANSFORMATIONS_PREFIX + key;

            final File outputFile = getFileProperty(propertyPrefix + PROP_TRANSFORMATIONS_OUTPUT_FILE_SUFFIX);
            final File styleSheetFile = getFileProperty(propertyPrefix + PROP_TRANSFORMATIONS_STYLE_SHEET_FILE_SUFFIX);

            outputFileNames.add(outputFile.getPath());
            styleSheetFileNames.add(styleSheetFile.getPath());
        }
    }
}
