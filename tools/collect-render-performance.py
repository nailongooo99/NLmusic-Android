#!/usr/bin/env python3
"""Collect one repeatable adb gfxinfo sample without changing app data."""
import argparse
from datetime import datetime
from pathlib import Path
import re
import shutil
import subprocess
import time


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--label', default='render')
    parser.add_argument('--seconds', type=float, default=15)
    parser.add_argument('--serial', help='Optional adb device serial')
    parser.add_argument('--package', default='com.apple.android.music')
    parser.add_argument('--output', type=Path, default=Path('performance-results'))
    args = parser.parse_args()
    if args.seconds <= 0:
        parser.error('--seconds must be positive')
    adb = shutil.which('adb')
    if not adb:
        parser.error('adb is not on PATH')
    cmd = [adb] + (['-s', args.serial] if args.serial else [])
    subprocess.run(cmd + ['get-state'], check=True)
    if not subprocess.check_output(cmd + ['shell', 'pidof', args.package], text=True).strip():
        parser.error('Open the app before collecting frame statistics')
    input('Prepare the test scene; press Enter, then perform the same interaction until capture ends. ')
    subprocess.run(cmd + ['shell', 'dumpsys', 'gfxinfo', args.package, 'reset'], check=True, stdout=subprocess.DEVNULL)
    print(f'Collecting {args.seconds:g} seconds of interaction...', flush=True)
    time.sleep(args.seconds)
    data = subprocess.check_output(cmd + ['shell', 'dumpsys', 'gfxinfo', args.package, 'framestats'], text=True, errors='replace')
    args.output.mkdir(parents=True, exist_ok=True)
    label = re.sub(r'[^a-zA-Z0-9_.-]', '_', args.label).strip('.') or 'render'
    out = args.output / f'{label}-{datetime.now():%Y%m%d-%H%M%S-%f}.txt'
    out.write_text(data, encoding='utf-8')
    for line in data.splitlines():
        if re.match(r'\s*(Total frames rendered|Janky frames|(?:50|90|95|99)th percentile):', line):
            print(line.strip())
    print(f'Raw frame statistics: {out}')


if __name__ == '__main__':
    main()
