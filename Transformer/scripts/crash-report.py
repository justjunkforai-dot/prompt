#!/usr/bin/env python3
"""Prints the useful part of the app's newest crash reports from this Mac."""
import glob
import json
import os

for path in sorted(glob.glob(os.path.expanduser('~/Library/Logs/DiagnosticReports/Transformer*.ips')), key=os.path.getmtime)[-2:]:
    head, _, body = open(path, encoding='utf-8', errors='replace').read().partition('\n')
    report = json.loads(body)
    print('CRASH', os.path.basename(path), report.get('osVersion', {}).get('train'), report.get('cpuType'))
    print('  exception', report.get('exception'))
    print('  termination', json.dumps(report.get('termination'))[:1500])
    print('  note', json.dumps(report.get('asi'))[:1500])
    images = report.get('usedImages', [])
    for thread in report.get('threads', []):
        if thread.get('triggered'):
            for frame in thread.get('frames', [])[:28]:
                image = images[frame['imageIndex']].get('name', '?') if frame.get('imageIndex', -1) < len(images) else '?'
                print('   ', image, frame.get('symbol', hex(frame.get('imageOffset', 0))), frame.get('sourceFile', ''), frame.get('sourceLine', ''))
