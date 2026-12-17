#!/usr/bin/env python3
"""Best-effort Linux runner metrics; never read command lines, environments or build logs."""
import argparse
import datetime
import json
import os
from pathlib import Path
import shutil
import signal
import threading
import time


def read(path):
    try:
        return Path(path).read_text(errors="replace")
    except OSError:
        return ""


def values(text, allow):
    result = {}
    for line in text.splitlines():
        fields = line.replace(":", " ", 1).split()
        if len(fields) >= 2 and fields[0] in allow and fields[1].isdigit():
            result[fields[0]] = int(fields[1])
    return result


def cgroup_metrics():
    # cgroup v2, including nested runner containers. Report only known numeric fields.
    root = Path("/sys/fs/cgroup")
    group = root
    for line in read("/proc/self/cgroup").splitlines():
        if line.startswith("0::/"):
            candidate = root / line[4:]
            if (candidate / "memory.events").is_file():
                group = candidate
            break
    result = values(read(group / "memory.events"), {"low", "high", "max", "oom", "oom_kill", "oom_group_kill"})
    for name in ("memory.current", "memory.max", "memory.peak"):
        value = read(group / name).strip()
        if value.isdigit():
            result[name] = int(value)
        elif value == "max":
            result[name] = None
    return result


def sample(phase, state, start):
    # Aggregate only JVM resident sizes. Do not read /proc/*/cmdline or environ.
    count = rss = 0
    for proc in Path("/proc").glob("[0-9]*"):
        if read(proc / "comm").strip() == "java":
            info = values(read(proc / "status"), {"VmRSS"})
            if "VmRSS" in info:
                count += 1
                rss += info["VmRSS"]
    return {
        "utc": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
        "phase": phase,
        "state": state,
        "elapsed_seconds": round(time.monotonic() - start, 2),
        "cpu_count": os.cpu_count(),
        "load_average": list(os.getloadavg()),
        "memory_kib": values(read("/proc/meminfo"), {"MemTotal", "MemAvailable", "SwapTotal", "SwapFree"}),
        "workspace_free_bytes": shutil.disk_usage(".").free,
        "java_process_count": count,
        "java_rss_kib": rss,
        "cgroup_v2": cgroup_metrics(),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--phase", choices=("preflight", "signed-build"), required=True)
    parser.add_argument("--once", action="store_true")
    parser.add_argument("--interval", type=int, default=30)
    args = parser.parse_args()
    if args.interval < 1:
        parser.error("interval must be positive")
    stop = threading.Event()
    for sig in (signal.SIGTERM, signal.SIGINT):
        signal.signal(sig, lambda *_: stop.set())
    start = time.monotonic()
    parent = os.getppid()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("a", encoding="utf-8", buffering=1) as output:
        def emit(state):
            line = json.dumps(sample(args.phase, state, start), separators=(",", ":"))
            output.write(line + "\n")
            print("[Release resources] " + line, flush=True)
        emit("snapshot" if args.once else "start")
        if not args.once:
            while not stop.wait(args.interval) and os.getppid() == parent:
                emit("periodic")
            emit("stop")


if __name__ == "__main__":
    main()
