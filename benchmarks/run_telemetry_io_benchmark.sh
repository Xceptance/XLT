#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${REPO_DIR}"

BASELINE_CLASSES="/tmp/xlt-bench-baseline-classes"
OPTIMIZED_CLASSES="${REPO_DIR}/target/classes"
HARNESS_CLASSES="/tmp/xlt-bench-harness"

ARIAT_RAW="/home/rschwietzke/projects/loadtest/test-results/xlt-result-ariat-lt-2025-315-20251119-165727"
ARIAT_STORE="/tmp/bench-telemetry-store-ariat"
BBW_STORE="/home/rschwietzke/projects/loadtest/bbw/results/xlt-result-bbw-bbw-2025-wah-2-281-20250717-070800/telemetry-store"

SETUP_ONLY=false
if [ "${1:-}" = "--setup-only" ]; then
    SETUP_ONLY=true
fi

cleanup()
{
    rm -rf "${HARNESS_CLASSES}" \
           /tmp/xlt-bench-results-*.txt \
           /tmp/xlt-bench-checksum-*.txt
}
trap cleanup EXIT

ensure_baseline_classes()
{
    if [ -d "${BASELINE_CLASSES}/com/xceptance/xlt/report/query" ]; then
        return 0
    fi
    echo "Baseline snapshot missing at ${BASELINE_CLASSES}; building from git feat/chunkdb-explorer-ui..."
    local tmp_src
    tmp_src="$(mktemp -d /tmp/xlt-bench-baseline-src-XXXXXX)"
    git archive feat/chunkdb-explorer-ui | tar -x -C "${tmp_src}"
    (
        cd "${tmp_src}"
        ln -sfn "${REPO_DIR}/lib" lib
        mvn -q test-compile
    )
    rm -rf "${BASELINE_CLASSES}"
    cp -a "${tmp_src}/target/classes" "${BASELINE_CLASSES}"
    rm -rf "${tmp_src}"
}

compile_harness()
{
    rm -rf "${HARNESS_CLASSES}"
    mkdir -p "${HARNESS_CLASSES}"
    # Compile against baseline classes to verify binary compatibility with both classpaths
    javac --release 21 -cp "${BASELINE_CLASSES}:lib/*" -d "${HARNESS_CLASSES}" \
        "${SCRIPT_DIR}/TelemetryExplorerIoBenchmark.java"
}

run_java_bench()
{
    local classes_dir="$1"
    shift
    java -Xms2g -Xmx2g -XX:+AlwaysPreTouch \
        -cp "${HARNESS_CLASSES}:${classes_dir}:lib/*" \
        -Dcom.xceptance.xlt.home="${REPO_DIR}" \
        -Dlog4j2.configurationFile="${REPO_DIR}/config/reportgenerator.properties" \
        com.xceptance.xlt.report.query.TelemetryExplorerIoBenchmark "$@"
}

prepare_ariat_store()
{
    if [ ! -d "${ARIAT_RAW}" ]; then
        echo "WARNING: Raw ariat results directory not found: ${ARIAT_RAW}"
        return 0
    fi
    if [ ! -f "${ARIAT_STORE}/chunks.bin" ] || [ ! -f "${ARIAT_STORE}/dictionaries.bin" ]; then
        run_java_bench "${OPTIMIZED_CLASSES}" --prepare-store "${ARIAT_RAW}" "${ARIAT_STORE}"
    else
        echo "ariat TelemetryStore already prepared at ${ARIAT_STORE}"
    fi
}

warm_page_cache()
{
    local store_dir="$1"
    if [ -f "${store_dir}/dictionaries.bin" ]; then
        cat "${store_dir}/dictionaries.bin" > /dev/null
    fi
    if [ -f "${store_dir}/chunks.bin" ]; then
        cat "${store_dir}/chunks.bin" > /dev/null
    fi
}

run_dataset_ab()
{
    local ds_name="$1"
    local store_dir="$2"
    local win_frac="$3"
    local warmup_iters="$4"
    local measure_iters="$5"

    if [ ! -f "${store_dir}/chunks.bin" ]; then
        echo "Skipping ${ds_name}: ${store_dir}/chunks.bin not found."
        return 0
    fi

    echo ""
    echo "================================================================================"
    echo "  DATASET: ${ds_name} (${store_dir}, windowFraction=${win_frac})"
    echo "================================================================================"

    if [ "${ds_name}" = "ariat" ]; then
        echo "Warming ${ds_name} store into OS page cache..."
        warm_page_cache "${store_dir}"
    fi

    local raw_log="/tmp/xlt-bench-results-${ds_name}.txt"
    local chk_base="/tmp/xlt-bench-checksum-${ds_name}-base.txt"
    local chk_opt="/tmp/xlt-bench-checksum-${ds_name}-opt.txt"
    : > "${raw_log}"

    # 3 interleaved ABBA forks:
    # Fork 1: Baseline -> Optimized
    # Fork 2: Optimized -> Baseline
    # Fork 3: Baseline -> Optimized
    local sequence=("base" "opt" "opt" "base" "base" "opt")
    local fork_idx=0
    for variant in "${sequence[@]}"; do
        fork_idx=$((fork_idx + 1))
        if [ "${variant}" = "base" ]; then
            echo "--- [${ds_name}] Fork ${fork_idx}/6: BASELINE ---"
            run_java_bench "${BASELINE_CLASSES}" "baseline" "${store_dir}" "${win_frac}" \
                "${warmup_iters}" "${measure_iters}" "${chk_base}" | tee -a "${raw_log}"
        else
            echo "--- [${ds_name}] Fork ${fork_idx}/6: OPTIMIZED ---"
            run_java_bench "${OPTIMIZED_CLASSES}" "optimized" "${store_dir}" "${win_frac}" \
                "${warmup_iters}" "${measure_iters}" "${chk_opt}" | tee -a "${raw_log}"
        fi
    done

    echo "--- [${ds_name}] Verifying semantic output checksums (Baseline vs Optimized) ---"
    if ! diff -u "${chk_base}" "${chk_opt}"; then
        echo "ERROR: Checksum mismatch between Baseline and Optimized on ${ds_name}!" >&2
        exit 1
    fi
    echo "Checksums MATCH 100% for ${ds_name}."

    echo ""
    echo "--- [${ds_name}] Summary Comparison (Mean of Fork Medians) ---"
    awk -F'|' '
    /^RESULT\|/ {
        variant = $2
        workload = $3
        for (i = 4; i <= NF; i++) {
            split($i, kv, "=")
            val[kv[1]] = kv[2]
        }
        key = variant SUBSEP workload
        n[key]++
        med_sum[key] += val["median_ms"]
        min_best[key] = (n[key] == 1 || val["min_ms"] < min_best[key]) ? val["min_ms"] : min_best[key]
        p95_sum[key] += val["p95_ms"]
        alloc_sum[key] += val["alloc_mb"]
        syscr_sum[key] += val["syscr"]
        rchar_sum[key] += val["rchar_mb"]
        chunks[key] = val["chunks"]
        if (!(workload in seen_w)) {
            order[++wcount] = workload
            seen_w[workload] = 1
        }
    }
    END {
        printf "%-30s | %10s | %10s | %9s | %10s | %10s | %11s | %11s\n",
            "Workload", "Base(ms)", "Opt(ms)", "Speedup", "AllocB(MB)", "AllocO(MB)", "SyscrB", "SyscrO"
        printf "%-30s-+-%10s-+-%10s-+-%9s-+-%10s-+-%10s-+-%11s-+-%11s\n",
            "------------------------------", "----------", "----------", "---------", "----------", "----------", "-----------", "-----------"
        for (w = 1; w <= wcount; w++) {
            wl = order[w]
            kb = "baseline" SUBSEP wl
            ko = "optimized" SUBSEP wl
            bm = med_sum[kb] / n[kb]
            om = med_sum[ko] / n[ko]
            spd = (om > 0) ? (bm / om) : 0
            ba = alloc_sum[kb] / n[kb]
            oa = alloc_sum[ko] / n[ko]
            bs = syscr_sum[kb] / n[kb]
            os = syscr_sum[ko] / n[ko]
            printf "%-30s | %10.2f | %10.2f | %8.2fx | %10.2f | %10.2f | %11.0f | %11.0f\n",
                wl, bm, om, spd, ba, oa, bs, os
        }
    }' "${raw_log}"
}

echo "=== Telemetry Explorer I/O A/B Benchmark ==="
ensure_baseline_classes
compile_harness
prepare_ariat_store

if [ "${SETUP_ONLY}" = true ]; then
    echo "=== Setup-only mode complete (harness compiled, ariat store ready). ==="
    exit 0
fi

run_dataset_ab "ariat" "${ARIAT_STORE}" "1.0" 3 7
run_dataset_ab "bbw" "${BBW_STORE}" "0.20" 2 5

echo ""
echo "=== Telemetry Explorer I/O A/B Benchmark Complete ==="
