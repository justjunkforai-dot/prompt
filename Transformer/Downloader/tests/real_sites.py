"""Tries the engine on real websites and prints what happened. Needs the internet; never fails a build,
because sites change, go down, or refuse data-centre computers that they'd let a phone through.

PACKAGES=folder python3 real_sites.py [link…]"""
import json
import os
import sys
import tempfile
import time

import fakehost

WORK = tempfile.mkdtemp()
os.environ.update(TRANSFORMER_CACHE=WORK, TRANSFORMER_DATA=WORK)
fakehost.install(os.environ['PACKAGES'])
import grab  # noqa: E402

explain, reasons = grab.explain, []
grab.explain = lambda e: (reasons.append(str(e)), explain(e))[1]

LINKS = sys.argv[1:] or '''
https://www.w3.org/WAI/ER/tests/xhtml/testfiles/resources/pdf/dummy.pdf
https://archive.org/details/BigBuckBunny_124
https://commons.wikimedia.org/wiki/File:Big_Buck_Bunny_4K.webm
https://commons.wikimedia.org/wiki/Category:Featured_pictures_on_Wikimedia_Commons
https://vimeo.com/1084537
https://www.youtube.com/watch?v=aqz-KE-bpKQ
https://www.youtube.com/@NASA
https://www.dailymotion.com/video/x5kesuj
https://soundcloud.com/ethmusic/lostin-powers-she-so-heavy
https://www.ted.com/talks/sir_ken_robinson_do_schools_kill_creativity
https://bsky.app/profile/nasa.gov
https://www.instagram.com/nasa/
https://www.instagram.com/p/CrDPM7zuFBb/
https://www.tiktok.com/@nasa
https://x.com/NASA
https://x.com/NASAWebb/status/1546621080298835970
https://www.reddit.com/r/EarthPorn/
https://www.flickr.com/photos/nasacommons/
https://www.pinterest.com/nasa/
https://www.nasa.gov/images/
https://imgur.com/gallery/puppies-GPeOJLT
'''.split()


def ask(name, **arg):
    return json.loads(grab.call(name, json.dumps(arg)))


good = 0
for link in LINKS:
    started, line = time.time(), ''
    try:
        found = ask('look', url=link)
        if 'error' in found:
            line = 'LOOK FAILED  ' + found['error'].replace('\n', ' ')[:260]
        else:
            choices = found['choices']
            line = '%s “%s” %d: %s' % (found['mode'], found['title'][:50], len(choices), ', '.join(c['label'][:24] for c in choices[:7]))
            videos = [c for c in choices if c['kind'] == 'video']
            pick = next((c for c in choices if c['id'] == 'avatar'), None) or (videos[-1] if found['mode'] == 'one' and videos else choices[0])
            got = ask('fetch', token=found['token'], ids=[pick['id']], folder=tempfile.mkdtemp(dir=WORK), count=2, single=pick.get('single', False))
            if 'error' in got:
                line += '\n      FETCH FAILED (%s) %s' % (pick['label'], got['error'].replace('\n', ' ')[:260])
            else:
                files = [f['video'] for f in got.get('files', [])] or [os.path.join(got['folder'], f) for f in os.listdir(got['folder'])]
                line += '\n      GOT ' + ', '.join('%s (%.1f MB)' % (os.path.basename(f), os.path.getsize(f) / 1e6) for f in files[:3])
                good += bool(files)
    except Exception as e:
        line = 'CRASHED %r' % e
    for reason in dict.fromkeys(reasons):
        line += '\n      because: ' + reason.replace('\n', ' ')[:300]
    reasons.clear()
    print('SITE %s [%.0fs]\n      %s' % (link, time.time() - started, line), flush=True)
print('SITES %d of %d worked from here' % (good, len(LINKS)))
