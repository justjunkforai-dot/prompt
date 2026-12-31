#!/usr/bin/env python3
"""Prints the useful part of the app's newest crash reports from this Mac."""
import glob
import json
import os
import subprocess

for path in sorted(glob.glob(os.path.expanduser('~/Library/Logs/DiagnosticReports/Transformer*.ips')), key=os.path.getmtime)[-2:]:
    head, _, body = open(path, encoding='utf-8', errors='replace').read().partition('\n')
    report = json.loads(body)
    print('CRASH', os.path.basename(path), report.get('osVersion', {}).get('train'), report.get('cpuType'))
    print('  exception', report.get('exception'))
    print('  termination', json.dumps(report.get('termination'))[:1500])
    print('  note', json.dumps(report.get('asi'))[:1500])
    images = report.get('usedImages', [])
    def name(image, frame):
        if 'symbol' in frame or not image.get('path'):
            return frame.get('symbol', hex(frame.get('imageOffset', 0)))
        place = hex(frame.get('imageOffset', 0))
        try:
            told = subprocess.run(['atos', '-o', image['path'], '-arch', image.get('arch', 'arm64'), '-offset', place], capture_output=True, text=True, timeout=20).stdout.strip()
        except (OSError, subprocess.SubprocessError):
            told = ''
        return told or place
    for thread in report.get('threads', []):
        if thread.get('triggered'):
            print('   queue', thread.get('queue'), 'thread', thread.get('name'))
            for frame in thread.get('frames', [])[:28]:
                image = images[frame['imageIndex']] if 0 <= frame.get('imageIndex', -1) < len(images) else {}
                print('   ', image.get('name', '?'), name(image, frame)[:300], frame.get('sourceFile', ''), frame.get('sourceLine', ''))
