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
package com.xceptance.xlt.report.modern;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

/**
 * Executes the zero-dependency Node.js behavioral suite ({@code src/test/js/modern-report-ui.test.mjs}) during Maven /
 * JUnit test runs so client-side modern single-run and comparison UI regressions are caught automatically.
 */
public class ModernUiJavaScriptTest
{
    @Test
    public void testModernReportUiJavaScriptSuite() throws Exception
    {
        final File repoRoot = new File(".").getCanonicalFile();
        final File testScript = new File(repoRoot, "src/test/js/modern-report-ui.test.mjs");
        Assert.assertTrue("Expected JS test suite to exist: " + testScript, testScript.isFile());

        Assume.assumeTrue("Node.js runtime not available on PATH; skipping JS behavioral suite", isNodeAvailable(repoRoot));

        final ProcessBuilder pb = new ProcessBuilder("node", "--test", testScript.getAbsolutePath());
        pb.directory(repoRoot);
        pb.redirectErrorStream(true);

        final Process proc = pb.start();
        final String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        final boolean finished = proc.waitFor(60, TimeUnit.SECONDS);
        if (!finished)
        {
            proc.destroyForcibly();
            Assert.fail("Node JS test suite timed out. Output:\n" + output);
        }

        Assert.assertEquals("Node JS test suite failed:\n" + output, 0, proc.exitValue());
    }

    private static boolean isNodeAvailable(final File workDir)
    {
        try
        {
            final Process proc = new ProcessBuilder("node", "--version").directory(workDir).start();
            return proc.waitFor(10, TimeUnit.SECONDS) && proc.exitValue() == 0;
        }
        catch (final IOException | InterruptedException e)
        {
            return false;
        }
    }
}
