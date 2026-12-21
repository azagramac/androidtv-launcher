#!/usr/bin/env python3
"""Automated A/B 60 FPS ADB benchmark for Android TV Launcher (dev.azagra.tvlauncher).

Zero external dependencies (Python 3 stdlib + adb). Measures:
  - ART Dexopt status (verifies `speed-profile`) & active display refresh rate
  - Cold-start time (`onCreate` -> `onWindowFocusChanged`) via `TvLauncherDiag`
  - Clean `dumpsys gfxinfo framestats` across a deterministic Home + Apps D-Pad burst:
      Total frames, Janky %, Missed Vsync, Slow bitmap uploads,
      Total P50/P90/P95/P99, GPU P50/P90/P95/P99, and GPU texture memory (MB)
  - Supports saving JSON (`--out`) and side-by-side A/B comparison (`--compare base.json curr.json`).

Examples:
    python3 tools/bench.py --serial 10.10.1.141:5555 --compile --out bench-b18.json
    python3 tools/bench.py --serial 10.10.1.141:5555 --series 3 --out bench-b19.json
    python3 tools/bench.py --compare bench-b18.json bench-b19.json
"""

from __future__ import annotations

import argparse
import json
import os
import re
import statistics
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

PACKAGE = "dev.azagra.tvlauncher"
BUDGET_MS = 16.67


def adb(serial: str, *args: str, timeout: int = 30) -> str:
    cmd = ["adb", "-s", serial, *args]
    res = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    if res.returncode != 0:
        raise RuntimeError(f"ADB command failed ({res.returncode}): {' '.join(cmd)}\n{res.stderr.strip()}")
    return res.stdout


def parse_gfxinfo(raw: str) -> dict:
    def grab_int(pattern: str) -> int:
        m = re.search(pattern, raw)
        return int(m.group(1)) if m else -1

    def grab_float(pattern: str) -> float:
        m = re.search(pattern, raw)
        return float(m.group(1)) if m else -1.0

    janky_m = re.search(r"Janky frames:\s+(\d+)\s+\(([0-9.]+)%\)", raw)
    janky_count = int(janky_m.group(1)) if janky_m else -1
    janky_pct = float(janky_m.group(2)) if janky_m else -1.0

    gpu_mem_m = re.search(r"Total GPU memory usage:\s+\d+\s+bytes,\s+([0-9.]+)\s+MB", raw)
    gpu_mem_mb = float(gpu_mem_m.group(1)) if gpu_mem_m else -1.0

    return {
        "total_frames": grab_int(r"Total frames rendered:\s+(\d+)"),
        "janky_frames": janky_count,
        "janky_pct": janky_pct,
        "missed_vsync": grab_int(r"Number Missed Vsync:\s+(\d+)"),
        "slow_ui_thread": grab_int(r"Number Slow UI thread:\s+(\d+)"),
        "slow_bitmap_uploads": grab_int(r"Number Slow bitmap uploads:\s+(\d+)"),
        "slow_issue_draw": grab_int(r"Number Slow issue draw commands:\s+(\d+)"),
        "p50_ms": grab_int(r"50th percentile:\s+(\d+)ms"),
        "p90_ms": grab_int(r"90th percentile:\s+(\d+)ms"),
        "p95_ms": grab_int(r"95th percentile:\s+(\d+)ms"),
        "p99_ms": grab_int(r"99th percentile:\s+(\d+)ms"),
        "gpu_p50_ms": grab_int(r"50th gpu percentile:\s+(\d+)ms"),
        "gpu_p90_ms": grab_int(r"90th gpu percentile:\s+(\d+)ms"),
        "gpu_p95_ms": grab_int(r"95th gpu percentile:\s+(\d+)ms"),
        "gpu_p99_ms": grab_int(r"99th gpu percentile:\s+(\d+)ms"),
        "gpu_mem_mb": gpu_mem_mb,
    }


def measure_cold_start(serial: str) -> int | None:
    adb(serial, "logcat", "-c")
    adb(serial, "shell", "am", "force-stop", PACKAGE)
    time.sleep(1.5)
    logs = adb(serial, "logcat", "-d", "-v", "epoch", "-s", "TvLauncherDiag:I")
    t_create = None
    t_focus = None
    for line in logs.splitlines():
        m = re.match(r"\s*(\d+\.\d+)\s+", line)
        if not m:
            continue
        ts = float(m.group(1))
        if "[LIFECYCLE] onCreate" in line and t_create is None:
            t_create = ts
        elif "[LIFECYCLE] onWindowFocusChanged | hasFocus=true" in line and t_create is not None:
            t_focus = ts
            break
    if t_create is not None and t_focus is not None:
        return round((t_focus - t_create) * 1000)
    return None


def run_dpad_burst(serial: str) -> dict:
    adb(serial, "shell", "dumpsys", "gfxinfo", PACKAGE, "reset")
    burst = (
        "input keyevent KEYCODE_HOME; sleep 0.5; "
        "for i in 1 2 3 4 5 6; do input keyevent KEYCODE_DPAD_RIGHT; sleep 0.12; done; "
        "for i in 1 2 3 4 5 6; do input keyevent KEYCODE_DPAD_LEFT; sleep 0.12; done; "
        "input keyevent KEYCODE_DPAD_UP; sleep 0.2; "
        "for i in 1 2 3; do input keyevent KEYCODE_DPAD_RIGHT; sleep 0.15; done; "
        "for i in 1 2 3; do input keyevent KEYCODE_DPAD_LEFT; sleep 0.15; done; "
        "input keyevent KEYCODE_DPAD_UP; sleep 0.2; "
        "input keyevent KEYCODE_DPAD_RIGHT; sleep 0.2; "
        "input keyevent KEYCODE_DPAD_CENTER; sleep 0.5; "
        "for i in 1 2 3 4; do input keyevent KEYCODE_DPAD_RIGHT; sleep 0.12; done; "
        "for i in 1 2 3; do input keyevent KEYCODE_DPAD_DOWN; sleep 0.12; done; "
        "for i in 1 2 3 4; do input keyevent KEYCODE_DPAD_LEFT; sleep 0.12; done; "
        "for i in 1 2 3; do input keyevent KEYCODE_DPAD_UP; sleep 0.12; done; "
        "input keyevent KEYCODE_HOME; sleep 0.3"
    )
    adb(serial, "shell", burst, timeout=40)
    raw = adb(serial, "shell", "dumpsys", "gfxinfo", PACKAGE, "framestats")
    return parse_gfxinfo(raw)


def aggregate_runs(runs: list[dict]) -> dict:
    keys = [
        "total_frames", "janky_pct", "missed_vsync", "slow_bitmap_uploads",
        "p50_ms", "p90_ms", "p95_ms", "p99_ms",
        "gpu_p50_ms", "gpu_p90_ms", "gpu_p95_ms", "gpu_p99_ms", "gpu_mem_mb",
    ]
    out = {}
    for k in keys:
        vals = [r[k] for r in runs if r[k] >= 0]
        if not vals:
            out[k] = -1
        else:
            med = statistics.median(vals)
            out[k] = round(med, 2) if isinstance(med, float) else med
    return out


def print_summary(result: dict) -> None:
    s = result["summary"]
    gpu_ok = "✅" if 0 <= s["gpu_p99_ms"] <= BUDGET_MS else "⚠️"
    print(f"\n=== Android TV Launcher Benchmark ({result['serial']}) ===")
    print(f"Dexopt: {result['dexopt']} | Cold start: {result['cold_start_ms']} ms | Series: {len(result['runs'])}")
    print(f"Frames: {s['total_frames']} | Janky: {s['janky_pct']}% | Missed Vsync: {s['missed_vsync']} | Slow uploads: {s['slow_bitmap_uploads']}")
    print(f"Total (ms): P50={s['p50_ms']}  P90={s['p90_ms']}  P95={s['p95_ms']}  P99={s['p99_ms']}")
    print(f"GPU   (ms): P50={s['gpu_p50_ms']}  P90={s['gpu_p90_ms']}  P95={s['gpu_p95_ms']}  P99={s['gpu_p99_ms']}  {gpu_ok} (budget {BUDGET_MS} ms)")
    print(f"GPU Mem:    {s['gpu_mem_mb']} MB\n")


def compare_files(base_path: str, curr_path: str) -> None:
    base = json.loads(Path(base_path).read_text(encoding="utf-8"))
    curr = json.loads(Path(curr_path).read_text(encoding="utf-8"))
    bs, cs = base["summary"], curr["summary"]
    rows = [
        ("Janky frames (%)", "janky_pct", "%", True),
        ("Missed Vsync", "missed_vsync", "", True),
        ("Slow bitmap uploads", "slow_bitmap_uploads", "", True),
        ("Total P50", "p50_ms", " ms", True),
        ("Total P90", "p90_ms", " ms", True),
        ("Total P99", "p99_ms", " ms", True),
        ("GPU P50", "gpu_p50_ms", " ms", True),
        ("GPU P90", "gpu_p90_ms", " ms", True),
        ("GPU P99", "gpu_p99_ms", " ms", True),
        ("Total frames", "total_frames", "", False),
    ]
    print(f"\n| Metric | {Path(base_path).name} | {Path(curr_path).name} | Delta |")
    print("| --- | ---: | ---: | ---: |")
    for label, key, unit, lower_is_better in rows:
        bv, cv = bs.get(key, -1), cs.get(key, -1)
        delta = round(cv - bv, 2)
        sign = "+" if delta > 0 else ""
        good = (delta <= 0) if lower_is_better else (delta >= 0)
        mark = "✅" if delta != 0 and good else ("🔴" if delta != 0 else "➖")
        print(f"| {label} | {bv}{unit} | {cv}{unit} | {sign}{delta}{unit} {mark} |")
    print()


def main() -> int:
    parser = argparse.ArgumentParser(description="A/B 60 FPS ADB benchmark for Android TV Launcher.")
    parser.add_argument("--serial", default=os.environ.get("ADB_SERIAL", ""), help="ADB serial (e.g. 10.10.1.141:5555)")
    parser.add_argument("--series", type=int, default=1, help="Number of D-Pad burst runs (median reported)")
    parser.add_argument("--settle", type=float, default=4.0, help="Seconds to sleep between bursts so frames/IO settle")
    parser.add_argument("--compile", action="store_true", help="Run `cmd package compile -m speed-profile -f` first")
    parser.add_argument("--out", help="Write JSON results to this file")
    parser.add_argument("--compare", nargs=2, metavar=("BASE_JSON", "CURR_JSON"), help="Compare two saved benchmark JSONs")
    args = parser.parse_args()

    if args.compare:
        compare_files(args.compare[0], args.compare[1])
        return 0

    if not args.serial:
        print("Error: provide --serial <IP:5555> or set ADB_SERIAL.", file=sys.stderr)
        return 2

    if args.compile:
        print(f"Compiling {PACKAGE} with speed-profile...")
        adb(args.serial, "shell", "cmd", "package", "compile", "-m", "speed-profile", "-f", PACKAGE)

    pkg_dump = adb(args.serial, "shell", f"dumpsys package {PACKAGE} | grep -A 4 'Dexopt state'")
    dexopt_m = re.search(r"status=([a-z-]+)", pkg_dump)
    dexopt = dexopt_m.group(1) if dexopt_m else "unknown"

    cold_ms = measure_cold_start(args.serial)
    if args.settle > 0:
        time.sleep(args.settle)
    runs = []
    for idx in range(args.series):
        if idx > 0 and args.settle > 0:
            time.sleep(args.settle)
        print(f"Running D-Pad burst {idx + 1}/{args.series}...")
        runs.append(run_dpad_burst(args.serial))

    result = {
        "timestamp": datetime.now(timezone.utc).isoformat(),
        "package": PACKAGE,
        "serial": args.serial,
        "dexopt": dexopt,
        "cold_start_ms": cold_ms,
        "runs": runs,
        "summary": aggregate_runs(runs),
    }
    print_summary(result)

    if args.out:
        Path(args.out).write_text(json.dumps(result, indent=2), encoding="utf-8")
        print(f"Saved benchmark JSON to {args.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
