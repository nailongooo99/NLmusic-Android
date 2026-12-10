#!/usr/bin/env python3
"""Compare a checked-out upstream tree against the reviewed snapshot; never execute its code."""
import argparse
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
def compare(upstream, manifest):
    current = {}
    prefixes = manifest["scope_prefixes"]
    exact = manifest["scope_exact"]
    for prefix in prefixes:
        base = upstream / prefix
        if base.is_dir():
            for f in sorted(base.rglob("*.kt")):
                if f.is_file() and not f.is_symlink() and upstream in f.resolve().parents:
                    current[f.relative_to(upstream).as_posix()] = hashlib.sha256(f.read_bytes()).hexdigest()
    for name in exact:
        f = upstream / name
        if f.is_file() and not f.is_symlink() and upstream in f.resolve().parents:
            current[name] = hashlib.sha256(f.read_bytes()).hexdigest()
    previous = manifest["upstream_sha256"]
    if not current:
        raise ValueError("No expected upstream sources found; check repository path")
    return {
        "added": sorted(current.keys() - previous.keys()),
        "removed": sorted(previous.keys() - current.keys()),
        "changed": sorted(k for k in previous.keys() & current.keys() if previous[k] != current[k]),
    }

def main():
    p = argparse.ArgumentParser()
    p.add_argument("upstream", type=Path)
    p.add_argument("--commit", default="unknown")
    p.add_argument("--output", type=Path, default=ROOT / "upstream-report.md")
    args = p.parse_args()
    m = json.loads((ROOT / "upstream/myMusic-baseline.json").read_text(encoding="utf-8"))
    diff = compare(args.upstream.resolve(), m)
    report = ["# myMusic upstream review", "", f"Baseline: `{m['baseline_commit']}`",
              f"Compared commit: `{args.commit}`", "",
              "Review only. No upstream code was executed, merged, enabled, or published.", ""]
    for kind, files in diff.items():
        report += [f"## {kind.title()} ({len(files)})", ""] + [f"- `{f}`" for f in files] + [""]
    args.output.write_text("\n".join(report), encoding="utf-8")
    print({k:len(v) for k,v in diff.items()})
if __name__ == "__main__":
    main()
