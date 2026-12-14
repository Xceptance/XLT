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
package com.xceptance.xlt.report.query;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import com.sun.management.ThreadMXBean;
import com.xceptance.xlt.report.query.QueryModels.DashboardQuerySpec;
import com.xceptance.xlt.report.query.QueryModels.DashboardResponse;
import com.xceptance.xlt.report.query.QueryModels.ForensicRecord;
import com.xceptance.xlt.report.query.QueryModels.GroupedSeries;
import com.xceptance.xlt.report.query.QueryModels.InspectQuerySpec;
import com.xceptance.xlt.report.query.QueryModels.InspectResponse;
import com.xceptance.xlt.report.query.QueryModels.SummaryRow;
import com.xceptance.xlt.report.query.QueryModels.SummaryTableQuerySpec;
import com.xceptance.xlt.report.query.QueryModels.SummaryTableResponse;
import com.xceptance.xlt.report.query.QueryModels.TimeSeriesQuerySpec;
import com.xceptance.xlt.report.query.QueryModels.TimeSeriesResponse;
import com.xceptance.xlt.report.server.TelemetryExplorerMain;
import com.xceptance.xlt.report.storage.TelemetryStore;

/**
 * Reproducible read-only benchmark harness comparing {@link ColumnarQueryEngine} I/O and decompression
 * performance across real {@code telemetry-store/} datasets.
 * <p>
 * Uses strictly public APIs of {@link TelemetryStore}, {@link ColumnarQueryEngine}, {@link TelemetryExplorerMain},
 * and {@link QueryModels} so identical compiled bytecode runs unmodified against both baseline and optimized classes.
 */
public final class TelemetryExplorerIoBenchmark
{
    private static final ThreadMXBean THREAD_MX = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final Path PROC_SELF_IO = Path.of("/proc/self/io");

    private static volatile long blackhole;

    private TelemetryExplorerIoBenchmark()
    {
    }

    private record ProcIoSnapshot(long rchar, long syscr)
    {
    }

    private record IterationOutcome(long checksum, int chunksScanned)
    {
    }

    @FunctionalInterface
    private interface WorkloadStep
    {
        IterationOutcome run() throws Exception;
    }

    public static void main(final String[] args) throws Exception
    {
        if (args.length >= 3 && "--prepare-store".equals(args[0]))
        {
            prepareStore(new File(args[1]), new File(args[2]));
            return;
        }

        if (args.length < 5 || args.length > 6)
        {
            System.err.println(
                "Usage:\n"
                + "  TelemetryExplorerIoBenchmark --prepare-store <rawResultsDir> <targetStoreDir>\n"
                + "  TelemetryExplorerIoBenchmark <label> <storeDir> <windowFraction> <warmupIters> <measureIters> [checksumOutFile]");
            System.exit(1);
        }

        if (THREAD_MX.isThreadAllocatedMemorySupported() && !THREAD_MX.isThreadAllocatedMemoryEnabled())
        {
            THREAD_MX.setThreadAllocatedMemoryEnabled(true);
        }

        final String label = args[0];
        final File storeDir = new File(args[1]);
        final double windowFraction = Math.max(0.01, Math.min(1.0, Double.parseDouble(args[2])));
        final int warmupIters = Integer.parseInt(args[3]);
        final int measureIters = Integer.parseInt(args[4]);
        final Path checksumOut = args.length == 6 ? Path.of(args[5]) : null;

        try (final TelemetryStore storage = TelemetryStore.loadFromDirectory(storeDir))
        {
            final long globalMin = storage.getMinTime();
            final long globalMax = storage.getMaxTime();
            final long span = Math.max(1L, globalMax - globalMin);
            final long winStart = (windowFraction >= 0.9999) ? globalMin : (globalMin + Math.round(span * 0.30));
            final long winEnd = (windowFraction >= 0.9999)
                ? globalMax
                : Math.min(globalMax, winStart + Math.round(span * windowFraction));

            System.out.printf(Locale.ROOT,
                              "=== Benchmark [%s] | store=%s | totalRows=%,d | chunks=%d | winFrac=%.2f ===%n",
                              label, storeDir.getAbsolutePath(), storage.getTotalRowCount(),
                              storage.getCatalog().getChunkCount(), windowFraction);

            final Map<String, String> checksums = new LinkedHashMap<>();

            // W1: Startup index preload
            runWorkload(
                label,
                "W1_StartupIndexPreload",
                warmupIters,
                measureIters,
                checksums,
                () -> {
                    final ColumnarQueryEngine engine = new ColumnarQueryEngine(storage, null, true, false);
                    final long sum = mix(mix(0x9E3779B97F4A7C15L, engine.getStorage().getTotalRowCount()),
                                         engine.getStorage().getCatalog().getChunkCount());
                    return new IterationOutcome(sum, engine.getStorage().getCatalog().getChunkCount());
                }
            );

            // W2: Fresh engine first-query selective filtering before lazy hint learning
            final DashboardQuerySpec failedSpec = new DashboardQuerySpec(
                "R", globalMin, globalMax, 0,
                null, null, null, null, null, null, null,
                null, null, Boolean.TRUE, null, "NONE", "TIMER"
            );
            final DashboardQuerySpec postSpec = new DashboardQuerySpec(
                "R", globalMin, globalMax, 0,
                null, null, null, null, null, List.of("POST"), null,
                null, null, Boolean.FALSE, null, "NONE", "TIMER"
            );
            runWorkloadWithSetup(
                label,
                "W2_FirstQuery_SelectiveFilter",
                warmupIters,
                measureIters,
                checksums,
                () -> new ColumnarQueryEngine(storage, null, true, false),
                engine -> {
                    final DashboardResponse r1 = engine.queryDashboard(failedSpec);
                    final DashboardResponse r2 = engine.queryDashboard(postSpec);
                    long h = checksumDashboard(r1);
                    h = mix(h, checksumDashboard(r2));
                    final int scanned = r1.timeSeries().chunksScanned() + r2.timeSeries().chunksScanned();
                    return new IterationOutcome(h, scanned);
                }
            );

            // Shared warm engine for W3..W6
            final ColumnarQueryEngine warmEngine = new ColumnarQueryEngine(storage, null, true, false);

            // W3: Broad dashboard scan over window
            final DashboardQuerySpec broadDashSpec = new DashboardQuerySpec(
                "R", winStart, winEnd, 0,
                null, null, null, null, null, null, null,
                null, null, Boolean.FALSE, null, "NONE", "TIMER"
            );
            runWorkload(
                label,
                "W3_Dashboard_Broad",
                warmupIters,
                measureIters,
                checksums,
                () -> {
                    final DashboardResponse r = warmEngine.queryDashboard(broadDashSpec);
                    return new IterationOutcome(checksumDashboard(r), r.timeSeries().chunksScanned());
                }
            );

            // W4: Time-series grouped by Used IP
            final TimeSeriesQuerySpec tsIpSpec = new TimeSeriesQuerySpec(
                "R", winStart, winEnd, 0,
                null, null, null, null, null, null, null,
                null, null, Boolean.FALSE, null, "USED_IP"
            );
            runWorkload(
                label,
                "W4_TimeSeries_GroupByIp",
                warmupIters,
                measureIters,
                checksums,
                () -> {
                    final TimeSeriesResponse r = warmEngine.queryTimeSeries(tsIpSpec);
                    return new IterationOutcome(checksumTimeSeries(r), r.chunksScanned());
                }
            );

            // W5: Summary table grouped by Content-Type
            final SummaryTableQuerySpec sumCtSpec = new SummaryTableQuerySpec(
                "R", winStart, winEnd,
                null, null, null, null, null, null, null,
                null, null, Boolean.FALSE, null, "CONTENT_TYPE"
            );
            runWorkload(
                label,
                "W5_Summary_GroupByContentType",
                warmupIters,
                measureIters,
                checksums,
                () -> {
                    final SummaryTableResponse r = warmEngine.querySummaryTable(sumCtSpec);
                    return new IterationOutcome(checksumSummary(r), r.chunksScanned());
                }
            );

            // W6: Top-100 slowest requests inspect
            final InspectQuerySpec inspectSpec = new InspectQuerySpec(
                "SLOWEST_REQUESTS", 100, globalMin, globalMax,
                null, null, null, null, null, null, null,
                null, null, Boolean.FALSE, null
            );
            runWorkload(
                label,
                "W6_Inspect_Slowest100",
                warmupIters,
                measureIters,
                checksums,
                () -> {
                    final InspectResponse r = warmEngine.inspectOutliers(inspectSpec);
                    return new IterationOutcome(checksumInspect(r), r.chunksScanned());
                }
            );

            if (checksumOut != null)
            {
                final StringBuilder sb = new StringBuilder();
                for (final Map.Entry<String, String> entry : checksums.entrySet())
                {
                    sb.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
                }
                Files.writeString(checksumOut, sb.toString(), StandardCharsets.UTF_8);
            }
        }
    }

    private static void prepareStore(final File rawResultsDir, final File targetStoreDir) throws Exception
    {
        final File chunksFile = new File(targetStoreDir, TelemetryStore.CHUNKS_FILE_NAME);
        final File dictFile = new File(targetStoreDir, TelemetryStore.DICTIONARIES_FILE_NAME);
        if (chunksFile.isFile() && dictFile.isFile())
        {
            System.out.println("Store already prepared at: " + targetStoreDir.getAbsolutePath());
            return;
        }
        if (!targetStoreDir.exists())
        {
            targetStoreDir.mkdirs();
        }
        final Properties cliProps = new Properties();
        cliProps.setProperty("com.xceptance.xlt.reportgenerator.telemetryStore.dir", targetStoreDir.getAbsolutePath());
        System.out.println("Preparing TelemetryStore from " + rawResultsDir.getAbsolutePath()
                           + " into " + targetStoreDir.getAbsolutePath() + " ...");
        final TelemetryExplorerMain.LoadedDataset ds =
            TelemetryExplorerMain.loadOrIngestDataset(rawResultsDir, null, cliProps, false);
        try (final TelemetryStore s = ds.storage())
        {
            System.out.printf(Locale.ROOT, "Prepared store: %,d rows across %d chunks.%n",
                              s.getTotalRowCount(), s.getCatalog().getChunkCount());
        }
    }

    private interface EngineStep
    {
        IterationOutcome run(ColumnarQueryEngine engine) throws Exception;
    }

    private interface EngineSupplier
    {
        ColumnarQueryEngine get();
    }

    private static void runWorkload(final String label,
                                    final String workloadName,
                                    final int warmupIters,
                                    final int measureIters,
                                    final Map<String, String> checksums,
                                    final WorkloadStep step) throws Exception
    {
        runWorkloadWithSetup(label, workloadName, warmupIters, measureIters, checksums, () -> null, ignored -> step.run());
    }

    private static void runWorkloadWithSetup(final String label,
                                             final String workloadName,
                                             final int warmupIters,
                                             final int measureIters,
                                             final Map<String, String> checksums,
                                             final EngineSupplier setup,
                                             final EngineStep step) throws Exception
    {
        for (int i = 0; i < warmupIters; i++)
        {
            final ColumnarQueryEngine engine = setup.get();
            final IterationOutcome out = step.run(engine);
            blackhole ^= out.checksum();
        }

        final double[] timesMs = new double[measureIters];
        final double[] allocMb = new double[measureIters];
        final long[] syscrs = new long[measureIters];
        final double[] rcharMb = new double[measureIters];
        long expectedChecksum = 0L;
        int lastChunks = 0;

        for (int i = 0; i < measureIters; i++)
        {
            final ColumnarQueryEngine engine = setup.get();

            final long allocBefore = totalAllocatedBytes();
            final ProcIoSnapshot ioBefore = readProcIo();
            final long t0 = System.nanoTime();

            final IterationOutcome out = step.run(engine);

            final long t1 = System.nanoTime();
            final ProcIoSnapshot ioAfter = readProcIo();
            final long allocAfter = totalAllocatedBytes();

            blackhole ^= out.checksum();
            if (i == 0)
            {
                expectedChecksum = out.checksum();
            }
            else if (out.checksum() != expectedChecksum)
            {
                throw new IllegalStateException(
                    "Non-deterministic checksum within " + workloadName + ": "
                    + Long.toHexString(expectedChecksum) + " vs " + Long.toHexString(out.checksum()));
            }

            lastChunks = out.chunksScanned();
            timesMs[i] = (t1 - t0) / 1_000_000.0;
            allocMb[i] = Math.max(0L, allocAfter - allocBefore) / (1024.0 * 1024.0);
            syscrs[i] = (ioBefore != null && ioAfter != null) ? Math.max(0L, ioAfter.syscr() - ioBefore.syscr()) : -1L;
            rcharMb[i] = (ioBefore != null && ioAfter != null)
                ? Math.max(0L, ioAfter.rchar() - ioBefore.rchar()) / (1024.0 * 1024.0)
                : -1.0;
        }

        Arrays.sort(timesMs);
        Arrays.sort(allocMb);
        Arrays.sort(syscrs);
        Arrays.sort(rcharMb);

        final double medianMs = percentileSorted(timesMs, 0.50);
        final double minMs = timesMs[0];
        final double p95Ms = percentileSorted(timesMs, 0.95);
        double sumMs = 0.0;
        for (final double t : timesMs)
        {
            sumMs += t;
        }
        final double meanMs = sumMs / measureIters;

        final double medAllocMb = percentileSorted(allocMb, 0.50);
        final long medSyscr = syscrs[measureIters / 2];
        final double medRcharMb = percentileSorted(rcharMb, 0.50);
        final String hex = String.format(Locale.ROOT, "0x%016x", expectedChecksum);
        checksums.put(workloadName, hex);

        System.out.printf(
            Locale.ROOT,
            "RESULT|%s|%s|median_ms=%.3f|mean_ms=%.3f|min_ms=%.3f|p95_ms=%.3f|alloc_mb=%.2f|syscr=%d|rchar_mb=%.2f|chunks=%d|checksum=%s%n",
            label, workloadName, medianMs, meanMs, minMs, p95Ms, medAllocMb, medSyscr, medRcharMb, lastChunks, hex
        );
    }

    private static double percentileSorted(final double[] sorted, final double p)
    {
        if (sorted.length == 1)
        {
            return sorted[0];
        }
        final int idx = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil(p * sorted.length) - 1));
        if (p == 0.50 && (sorted.length & 1) == 0)
        {
            return (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) * 0.5;
        }
        return sorted[idx];
    }

    private static long totalAllocatedBytes()
    {
        final long[] ids = THREAD_MX.getAllThreadIds();
        final long[] bytes = THREAD_MX.getThreadAllocatedBytes(ids);
        long sum = 0L;
        for (final long b : bytes)
        {
            if (b > 0)
            {
                sum += b;
            }
        }
        return sum;
    }

    private static ProcIoSnapshot readProcIo()
    {
        try
        {
            final List<String> lines = Files.readAllLines(PROC_SELF_IO, StandardCharsets.UTF_8);
            long rchar = -1L;
            long syscr = -1L;
            for (final String line : lines)
            {
                if (line.startsWith("rchar:"))
                {
                    rchar = Long.parseLong(line.substring(6).trim());
                }
                else if (line.startsWith("syscr:"))
                {
                    syscr = Long.parseLong(line.substring(6).trim());
                }
            }
            return new ProcIoSnapshot(rchar, syscr);
        }
        catch (final IOException | NumberFormatException e)
        {
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // Deterministic Checksums Over Semantic Query Outputs
    // -------------------------------------------------------------------------

    private static long mix(long h, final long v)
    {
        h ^= v;
        h *= 0x9E3779B97F4A7C15L;
        h ^= (h >>> 30);
        return h * 0xBF58476D1CE4E5B9L;
    }

    private static long mixDouble(final long h, final double d)
    {
        return mix(h, Double.doubleToLongBits(d == 0.0 ? 0.0 : d));
    }

    private static long mixStr(long h, final String s)
    {
        if (s == null)
        {
            return mix(h, -1L);
        }
        h = mix(h, s.length());
        for (int i = 0; i < s.length(); i++)
        {
            h = mix(h, s.charAt(i));
        }
        return h;
    }

    private static long checksumDashboard(final DashboardResponse r)
    {
        long h = checksumTimeSeries(r.timeSeries());
        return mix(h, checksumSummary(r.summaryTable()));
    }

    private static long checksumTimeSeries(final TimeSeriesResponse r)
    {
        long h = 0x517CC1B727220A95L;
        h = mixStr(h, r.recordType());
        h = mix(h, r.fromTime());
        h = mix(h, r.toTime());
        h = mix(h, r.bucketWidthMs());
        h = mix(h, r.bucketCount());
        h = mix(h, r.rowsMatched());
        for (final long v : r.timestamps()) h = mix(h, v);
        for (final int v : r.count()) h = mix(h, v);
        for (final int v : r.errors()) h = mix(h, v);
        for (final int v : r.min()) h = mix(h, v);
        for (final int v : r.max()) h = mix(h, v);
        for (final double v : r.mean()) h = mixDouble(h, v);
        for (final double v : r.p50()) h = mixDouble(h, v);
        for (final double v : r.p90()) h = mixDouble(h, v);
        for (final double v : r.p95()) h = mixDouble(h, v);
        for (final double v : r.p99()) h = mixDouble(h, v);
        for (final long v : r.bytesSent()) h = mix(h, v);
        for (final long v : r.bytesReceived()) h = mix(h, v);
        for (final double v : r.avgDns()) h = mixDouble(h, v);
        for (final double v : r.avgConnect()) h = mixDouble(h, v);
        for (final double v : r.avgSend()) h = mixDouble(h, v);
        for (final double v : r.avgServerBusy()) h = mixDouble(h, v);
        for (final double v : r.avgReceive()) h = mixDouble(h, v);
        for (final double v : r.avgTtfb()) h = mixDouble(h, v);
        if (r.series() != null)
        {
            h = mix(h, r.series().size());
            for (final GroupedSeries gs : r.series())
            {
                h = mixStr(h, gs.key());
                h = mix(h, gs.totalCount());
                h = mix(h, gs.totalErrors());
                for (final int v : gs.count()) h = mix(h, v);
                for (final int v : gs.errors()) h = mix(h, v);
                for (final double v : gs.mean()) h = mixDouble(h, v);
                for (final double v : gs.p50()) h = mixDouble(h, v);
                for (final double v : gs.p95()) h = mixDouble(h, v);
            }
        }
        return h;
    }

    private static long checksumSummary(final SummaryTableResponse r)
    {
        long h = 0x243F6A8885A308D3L;
        h = mixStr(h, r.groupBy());
        h = mixStr(h, r.recordType());
        h = mix(h, r.fromTime());
        h = mix(h, r.toTime());
        h = mix(h, r.totalRowsMatched());
        final List<SummaryRow> rows = r.rows();
        h = mix(h, rows != null ? rows.size() : 0);
        if (rows != null)
        {
            for (final SummaryRow row : rows)
            {
                h = checksumSummaryRow(h, row);
            }
        }
        if (r.overall() != null)
        {
            h = checksumSummaryRow(h, r.overall());
        }
        return h;
    }

    private static long checksumSummaryRow(long h, final SummaryRow row)
    {
        h = mixStr(h, row.key());
        h = mix(h, row.count());
        h = mix(h, row.errors());
        h = mix(h, row.min());
        h = mix(h, row.max());
        h = mixDouble(h, row.mean());
        h = mixDouble(h, row.p50());
        h = mixDouble(h, row.p90());
        h = mixDouble(h, row.p95());
        h = mixDouble(h, row.p99());
        h = mixDouble(h, row.p999());
        h = mix(h, row.bytesSent());
        h = mix(h, row.bytesReceived());
        h = mixDouble(h, row.avgDns());
        h = mixDouble(h, row.avgConnect());
        h = mixDouble(h, row.avgSend());
        h = mixDouble(h, row.avgServerBusy());
        h = mixDouble(h, row.avgReceive());
        h = mixDouble(h, row.avgTtfb());
        h = mixDouble(h, row.avgTtlb());
        h = mix(h, row.distinctUrls());
        h = mixStr(h, row.sampleUrl());
        return h;
    }

    private static long checksumInspect(final InspectResponse r)
    {
        long h = 0x13198A2E03707344L;
        h = mixStr(h, r.mode());
        h = mix(h, r.totalMatchingCount());
        final List<ForensicRecord> recs = r.records();
        h = mix(h, recs != null ? recs.size() : 0);
        if (recs != null)
        {
            for (final ForensicRecord rec : recs)
            {
                h = mix(h, rec.time());
                h = mixStr(h, rec.recordType());
                h = mixStr(h, rec.timerName());
                h = mixStr(h, rec.agent());
                h = mixStr(h, rec.scenario());
                h = mixStr(h, rec.userNumber());
                h = mix(h, rec.runTime());
                h = mix(h, rec.statusCode());
                h = mix(h, rec.failed() ? 1L : 0L);
                h = mixStr(h, rec.httpMethod());
                h = mixStr(h, rec.contentType());
                h = mixStr(h, rec.usedIp());
                h = mix(h, rec.bytesSent());
                h = mix(h, rec.bytesReceived());
                h = mix(h, rec.dnsTime());
                h = mix(h, rec.connectTime());
                h = mix(h, rec.sendTime());
                h = mix(h, rec.serverBusyTime());
                h = mix(h, rec.receiveTime());
                h = mix(h, rec.ttfb());
                h = mix(h, rec.ttlb());
                h = mixStr(h, rec.url());
                h = mix(h, rec.forensicExact() ? 1L : 0L);
                h = mixStr(h, rec.requestId());
                h = mixStr(h, rec.responseId());
                h = mixStr(h, rec.formData());
            }
        }
        return h;
    }
}
