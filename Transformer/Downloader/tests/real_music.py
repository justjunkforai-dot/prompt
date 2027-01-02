"""Tries the music engine on the real services and prints what happened. Never fails a build: sites
refuse data-centre computers that they'd let a phone through.

PACKAGES=folder python3 real_music.py"""
import json
import os
import subprocess
import tempfile
import time
from unittest import mock

import fakehost

WORK = tempfile.mkdtemp()
os.environ.update(TRANSFORMER_CACHE=WORK, TRANSFORMER_DATA=WORK)
fakehost.install(os.environ['PACKAGES'])
import grab  # noqa: E402
import music  # noqa: E402

good = tried = 0


def ask(name, **arg):
    global good, tried
    started = time.time()
    got = json.loads(grab.call('music-' + name, json.dumps(arg)))
    tried += 1
    good += 'error' not in got
    print('MUSIC %-8s %s [%.1fs]%s' % (name, json.dumps({k: v for k, v in arg.items() if k != 'folder'}, ensure_ascii=False)[:150], time.time() - started,
                                      '  FAILED ' + got['error'][:300].replace('\n', ' ') if 'error' in got else ''), flush=True)
    return got


def brief(i):
    return '%s:%s “%s” %s [%s] %s%s' % (i['kind'], i['source'], i['title'][:40], i.get('artist', '-')[:30], i.get('duration', '-'), i.get('detail', '')[:40], '' if i.get('art') else ' NO ART')


def show(page, n=3):
    if page.get('title'):
        print('      page “%s” · %s · %s · about %d characters' % (page['title'][:60], page.get('artist', ''), page.get('detail', '')[:80], len(page.get('about') or '')))
    for s in page.get('shelves') or []:
        print('      [%s] %d%s' % (s['title'], len(s['items']), ' + more' if s.get('more') else ''))
        for i in s['items'][:n]:
            print('         ' + brief(i))
    return [i for s in page.get('shelves') or [] for i in s['items']]


def play(name, item, **arg):
    got = ask(name, item=item, folder=tempfile.mkdtemp(dir=WORK), **arg)
    if 'error' not in got:
        source = got.get('file') or got.get('url')
        streams = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_name,bit_rate,width,height:format=duration:format_tags=title,artist,album', '-of', 'csv=p=0', source],
                                 capture_output=True, text=True, timeout=60)
        print('      %s · %s · %s MB · %s %s' % (got.get('format'), os.path.basename(source.split('?')[0])[-60:], round(os.path.getsize(source) / 1e6, 1) if got.get('file') else '-',
                                                   streams.stdout.replace('\n', ' | ')[:200], streams.stderr[:200]))
    return got


def puzzle():
    """YouTube's real player, taken apart once and then from what was kept."""
    from yt_dlp.extractor.youtube.jsc.provider import JsChallengeRequest, JsChallengeType, NChallengeInput
    for turn in ('for the first time', 'again'):
        started = time.time()
        with music.ytdl({}) as y:
            ie = y.get_info_extractor('Youtube')
            ie.initialize()
            config = ie._download_ytcfg('tv_downgraded', 'dQw4w9WgXcQ')
            player = ie._construct_player_url(player_id=ie._extract_player_info(ie._extract_player_url(config, raw=True)), variant=ie._DEFAULT_PLAYER_JS_VARIANT_BY_STS_SUFFIX['001'], client='tv_downgraded', video_id='dQw4w9WgXcQ')
            stamp = ie._extract_signature_timestamp('dQw4w9WgXcQ', player)
            found = time.time()
            answers = [(a.type, dict(a.output.results)) for _, a in ie._jsc_director.bulk_solve([JsChallengeRequest(JsChallengeType.N, NChallengeInput(player, ['ZdZIqFPQK-Ty8wId']), 'dQw4w9WgXcQ')])]
            print('MUSIC player   %s: %.1fs to find it, %.1fs to solve it · %s · %s' % (turn, found - started, time.time() - found, stamp, answers), flush=True)


try:
    puzzle()
except Exception as e:
    print('MUSIC player   FAILED', repr(e)[:400])


def door(key, name, number):
    """One song through the quick way, as a visitor with a number or without."""
    started = time.time()
    try:
        with mock.patch.object(music, 'visitor_number', lambda: number):
            f = music.choose(music.look_up({'source': 'youtube', 'kind': 'song', 'id': key}, {}, 'quick'), 'original')
        said = music.label(f)
    except Exception as e:
        said = 'FAILED ' + str(e)[:160]
    print('MUSIC door     %s %-28s [%.1fs] %s' % (key, name, time.time() - started, said), flush=True)


NUMBER = music.visitor_number()
print('       the number:', str(NUMBER)[:6], len(NUMBER or ''))
for key in ('dQw4w9WgXcQ', '4D7u5KF7SP8', '5NV6Rdv1a3I', 'fJ9rUzIMcZQ', '4NRXx6U8ABQ', 'kJQP7kiw5Fk'):
    door(key, 'with a number', NUMBER)
    door(key, 'without', None)
for step in ask('checkup').get('steps') or []:
    print('      ', step)
print('      suggestions:', ask('suggest', text='daft pu').get('words'))
show(ask('home', country='US'), 2)
everything = show(ask('search', text='daft punk get lucky'))
for what in ('songs', 'videos', 'albums', 'artists', 'playlists'):
    found = show(ask('search', text='daft punk', filter=what), 2)
    if found and what in ('albums', 'artists', 'playlists'):
        page = ask('open', item=found[0])
        show(page, 2)
        more = next((s['more'] for s in page.get('shelves') or [] if s.get('more') and s['more']['kind'] == 'releases'), None)
        if more:
            show(ask('open', item=more), 2)
one = next((i for i in everything if i['kind'] == 'song'), None)
print('      a song to try:', one)
if one:
    show({'shelves': [music.shelf('next', ask('next', item=one).get('items') or [])]})
    lists = ask('related', items=[one, {'kind': 'artist', 'source': 'youtube', 'id': 'UCRr1xG_2WIDs18a6cIiCxeA', 'title': 'Daft Punk'},
                                  {'kind': 'song', 'source': 'match', 'id': 'x', 'title': 'Blinding Lights', 'artist': 'The Weeknd', 'duration': 200}]).get('lists') or []
    print('      related:', [(len(l), l and brief(l[0])) for l in lists])
    lists = ask('releases', items=[{'kind': 'artist', 'source': 'youtube', 'id': 'the weeknd', 'title': 'The Weeknd'}, {'kind': 'artist', 'source': 'youtube', 'id': 'x', 'title': 'Taylor Swift'}]).get('lists') or []
    print('      releases:', [brief(i) for l in lists for i in l])
    who = {'kind': 'artist', 'source': 'youtube', 'id': 'the weeknd', 'title': 'The Weeknd'}
    known = (ask('arrivals', items=[who]).get('lists') or [{}])[0].get('known') or []
    lists = ask('arrivals', items=[{**who, 'known': known}, {**who, 'known': known[1:]}]).get('lists') or []
    print('      arrivals: %d releases known, new songs %s' % (len(known), [len(l['songs']) for l in lists]))
    found = ask('starters', country='IN').get('items') or []
    print('      starters: %d, %s, without a picture %d' % (len(found), [i['title'] for i in found][:14], sum(not i.get('art') for i in found)))
    words = ask('lyrics', item=one)
    print('      lyrics: timed %s, %d lines, from %s: %s' % (words.get('timed'), len(words.get('lines') or []), words.get('from'), (words.get('lines') or [])[:2]))
    play('prepare', one)
    play('watch', one)
cloud = show(ask('search', text='chill mix', filter='soundcloud'))
if cloud:
    short = next((i for i in cloud if 60 < i.get('duration', 0) < 400), cloud[0])
    play('prepare', short)
    play('prepare', short, quality='small')
    for how in ('original', 'mp3', 'm4a'):
        play('keep', short, format=how)
    show({'shelves': [music.shelf('next', ask('next', item=short).get('items') or [])]})
radio = show(ask('search', text='jazz', filter='stations'))
if radio:
    play('prepare', radio[0])
listed = show(ask('link', url='https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M'))
show(ask('link', url='https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa'))
if listed:
    found = ask('match', items=listed[:12]).get('found') or []
    print('      matched: %d of %d for sure' % (sum(f['sure'] for f in found), len(found)))
    for name, f in list(zip(listed, found))[:12]:
        print('         %s — %s [%s] → %s' % (name['title'][:40], name.get('artist', '')[:30], 'sure' if f['sure'] else 'NOT SURE', brief(f['items'][0]) if f['items'] else 'nothing'))
for url in ('https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb', 'https://music.apple.com/us/album/random-access-memories/617154241', 'https://www.deezer.com/en/playlist/3155776842'):
    show(ask('link', url=url))
for url in ('https://music.youtube.com/watch?v=5NV6Rdv1a3I', 'https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI', 'https://soundcloud.com/ethmusic/lostin-powers-she-so-heavy',
            'https://soundcloud.com/ethmusic', 'https://amandapalmer.bandcamp.com/album/theatre-is-evil', 'https://archive.org/details/gd1977-05-08.shure57.stevenson.29303.flac16'):
    found = show(ask('link', url=url))
    if found and 'youtu' not in url:
        play('prepare', found[0])
print('MUSICS %d of %d worked from here' % (good, tried))
