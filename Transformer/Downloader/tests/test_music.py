"""PACKAGES=folder with yt_dlp, ytmusicapi… python3 test_music.py"""
import functools
import http.server
import json
import os
import shutil
import subprocess
import tempfile
import threading
import time
import unittest
from unittest import mock

import fakehost

WORK = tempfile.mkdtemp()
os.environ.update(TRANSFORMER_CACHE=WORK + '/cache', TRANSFORMER_DATA=WORK)
os.makedirs(WORK + '/cache')
os.makedirs(WORK + '/site')
fakehost.install(os.environ['PACKAGES'])
import grab  # noqa: E402
import music  # noqa: E402

asked_early = []
music.head_start.want = asked_early.append  # nothing here goes to YouTube by itself

SITE = WORK + '/site/'


def make(name, *codec):
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'lavfi', '-i', 'sine=440:duration=3:sample_rate=48000', '-ac', '2', *codec, SITE + name], check=True)


def setUpModule():
    make('song.webm', '-c:a', 'libopus', '-b:a', '128k')
    make('song.m4a', '-c:a', 'aac', '-b:a', '128k', '-movflags', 'frag_keyframe+empty_moov+default_base_moof')
    make('song.mp3', '-c:a', 'libmp3lame', '-b:a', '128k')
    make('song.wav', '-c:a', 'pcm_s16le')
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'lavfi', '-i', 'testsrc=size=300x300', '-frames:v', '1', SITE + 'cover.jpg'], check=True)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'lavfi', '-i', 'testsrc=size=640x360:duration=2', '-f', 'lavfi', '-i', 'sine=duration=2', '-c:v', 'libx264', '-c:a', 'aac', SITE + 'clip.mp4'], check=True)
    global server, base
    quiet = type('Quiet', (http.server.SimpleHTTPRequestHandler,), {'log_message': lambda *a: None, 'copyfile': lambda self, a, b: self.wfile.write(a.read())})
    http.server.ThreadingHTTPServer.handle_error = lambda *a: None
    server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), functools.partial(quiet, directory=SITE))
    base = 'http://127.0.0.1:%d/' % server.server_port
    threading.Thread(target=server.serve_forever, daemon=True).start()


def tearDownModule():
    server.shutdown()


def call(name, **arg):
    return json.loads(grab.call('music-' + name, json.dumps(arg)))


def folder():
    return tempfile.mkdtemp(dir=WORK)


def streams(path):
    out = subprocess.run(['ffprobe', '-v', 'error', '-show_streams', '-show_format', '-of', 'json', path], capture_output=True, text=True, check=True)
    return json.loads(out.stdout)


def packets(path):
    """A fingerprint of the compressed sound itself: the same before and after means nothing was re-encoded."""
    return subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-map', '0:a:0', '-c', 'copy', '-f', 'streamhash', '-'], capture_output=True, text=True, check=True).stdout


def item(name, **more):
    return {'kind': 'song', 'source': 'link', 'id': base + name, 'url': base + name, 'title': 'Song / One', 'artist': 'Some Body', 'album': 'The Album', 'art': base + 'cover.jpg', **more}


class Playing(unittest.TestCase):
    def test_opus_is_rewrapped_untouched(self):
        got = call('prepare', item=item('song.webm'), quality='original', folder=folder())
        self.assertTrue(got['file'].endswith('.caf'), got)
        self.assertEqual(packets(got['file']), packets(SITE + 'song.webm'))
        self.assertIn('Opus', got['format'])

    def test_playable_sound_streams(self):
        for name in ('song.mp3', 'song.m4a'):
            got = call('prepare', item=item(name), quality='original', folder=folder())
            self.assertEqual(got.get('url'), base + name, got)
        got = call('prepare', item=item('song.m4a'), quality='original', folder=folder(), whole=True)
        self.assertEqual(packets(got['file']), packets(SITE + 'song.m4a'))

    def test_songs_in_pieces_belong_to_their_own_slot(self):
        """Pieces are fetched by helper threads. They once listened to the link downloads' cancel button."""
        self.addCleanup(fakehost.state['cancelled'].clear)
        make('pieces.m3u8', '-c:a', 'aac', '-b:a', '128k', '-hls_time', '0.5', '-hls_list_size', '0')
        fakehost.state['cancelled'] = {1}
        fakehost.slots.clear()
        got = call('keep', item=item('pieces.m3u8'), format='original', folder=folder())
        self.assertNotIn('cancelled', got)
        self.assertNotIn('error', got)
        self.assertTrue(os.path.getsize(got['file']))
        self.assertEqual(fakehost.slots, {music.CALLS['music-keep'][0]})
        fakehost.state['cancelled'] = {music.CALLS['music-keep'][0]}
        self.assertTrue(call('keep', item=item('pieces.m3u8'), format='original', folder=folder()).get('cancelled'))

    def test_radio(self):
        got = call('prepare', item={'kind': 'station', 'source': 'radio', 'id': 'x', 'url': 'http://radio/x', 'title': 'R', 'detail': 'Here · MP3 128 kbps'}, folder=folder())
        self.assertEqual((got['url'], got['live'], got['format']), ('http://radio/x', True, 'MP3 128 kbps'))

    def test_video(self):
        got = call('watch', item=item('clip.mp4', kind='video'))
        self.assertEqual(got.get('url'), base + 'clip.mp4', got)

    def test_own_files(self):
        got = call('local', path=SITE + 'song.webm', codec='opus', folder=folder())
        self.assertEqual(packets(got['file']), packets(SITE + 'song.webm'))

    def test_trouble_is_told(self):
        got = call('prepare', item=item('missing.mp3'), folder=folder())
        self.assertIn('error', got)

    def test_choice(self):
        yt = {'formats': [
            {'format_id': '139', 'ext': 'm4a', 'acodec': 'mp4a.40.5', 'vcodec': 'none', 'abr': 48, 'protocol': 'https', 'url': 'a'},
            {'format_id': '249', 'ext': 'webm', 'acodec': 'opus', 'vcodec': 'none', 'abr': 50, 'protocol': 'https', 'url': 'b'},
            {'format_id': '140', 'ext': 'm4a', 'acodec': 'mp4a.40.2', 'vcodec': 'none', 'abr': 129.5, 'protocol': 'https', 'url': 'c'},
            {'format_id': '251-drc', 'ext': 'webm', 'acodec': 'opus', 'vcodec': 'none', 'abr': 131, 'protocol': 'https', 'url': 'd', 'language_preference': -1},
            {'format_id': '251', 'ext': 'webm', 'acodec': 'opus', 'vcodec': 'none', 'abr': 131, 'protocol': 'https', 'url': 'e', 'language_preference': 10},
            {'format_id': '140-0', 'ext': 'm4a', 'acodec': 'mp4a.40.2', 'vcodec': 'none', 'abr': 129.5, 'protocol': 'https', 'url': 'f', 'language_preference': 10}]}
        yt['formats'][-1], yt['formats'][-2] = yt['formats'][-2], yt['formats'][-1]
        pick = lambda q: music.choose(yt, q)['format_id']
        self.assertEqual((pick('original'), pick('quick'), pick('aac')), ('251', '140-0', '140-0'))
        self.assertEqual(music.label(yt['formats'][-1]), 'Opus · 131 kbps')
        with self.assertRaises(grab.Problem):
            music.choose({'formats': [{'format_id': 'x', 'acodec': 'mp4a', 'vcodec': 'none', 'has_drm': True, 'url': 'x'}]}, 'original')


class Visiting(unittest.TestCase):
    """All slots are one and the same visitor."""

    def setUp(self):
        self.folder = tempfile.mkdtemp()
        self.before = os.environ.get('TRANSFORMER_CACHE')
        os.environ['TRANSFORMER_CACHE'] = self.folder
        music._visitor.clear()
        self.asked = 0

    def tearDown(self):
        music._visitor.clear()
        if self.before is None:
            del os.environ['TRANSFORMER_CACHE']
        else:
            os.environ['TRANSFORMER_CACHE'] = self.before
        shutil.rmtree(self.folder, ignore_errors=True)

    def ask(self):
        self.asked += 1
        time.sleep(0.05)
        return 'visitor %d' % self.asked

    def test_asked_once(self):
        got = []
        all = [threading.Thread(target=lambda: got.append(music.visitor(self.ask))) for _ in range(8)]
        for t in all:
            t.start()
        for t in all:
            t.join()
        self.assertEqual((got, self.asked), (['visitor 1'] * 8, 1))
        music._visitor.clear()  # the app was started again
        self.assertEqual((music.visitor(self.ask), self.asked), ('visitor 1', 1))

    def test_a_new_one_when_it_is_old_or_was_refused(self):
        music.visitor(self.ask)
        music.stranger()
        self.assertEqual(music.visitor(self.ask), 'visitor 2')
        music._visitor.clear()
        with open(os.path.join(self.folder, 'visitor.json'), 'w') as f:
            json.dump({'id': 'old', 'date': time.time() - 90000}, f)
        self.assertEqual(music.visitor(self.ask), 'visitor 3')
        music._visitor.clear()
        with open(os.path.join(self.folder, 'visitor.json'), 'w') as f:
            f.write('{"id": ')
        self.assertEqual(music.visitor(self.ask), 'visitor 4')

    def test_without_an_answer_it_asks_again(self):
        self.assertEqual(music.visitor(lambda: None), '')
        self.assertEqual(music.visitor(self.ask), 'visitor 1')


class Early(unittest.TestCase):
    """The song that will most likely be touched is read before it is."""

    def setUp(self):
        self.start, self.reads, self.hold, self.works = music.HeadStart(), [], threading.Event(), True
        self.start.pause, self.start.FIRST = 0.05, 1
        self.hold.set()

        def read(arg, item):
            self.reads.append(item['id'])
            self.hold.wait(5)
            if not self.works:
                raise grab.Problem('no')
            return {'id': item['id']}, {}

        for what in (mock.patch.object(music, 'read', read), mock.patch.object(music, 'head_start', self.start)):
            what.start()
            self.addCleanup(what.stop)

    def song(self, key):
        return {'kind': 'song', 'source': 'youtube', 'id': key}

    def settle(self):
        until = time.time() + 5
        while self.start.worker and time.time() < until:
            time.sleep(0.01)
        self.assertIsNone(self.start.worker)

    def test_it_is_there_at_once_and_only_one_time(self):
        self.start.want([{'kind': 'artist', 'source': 'youtube', 'id': 'UC1'}, {'kind': 'song', 'source': 'link', 'id': 'https://x'}, self.song('a'), self.song('b')])
        self.settle()
        self.assertEqual(self.reads, ['a'])
        self.assertEqual(music.extract({}, self.song('a')), ({'id': 'a'}, {}))
        self.assertEqual(self.reads, ['a'])
        music.extract({}, self.song('a'))
        self.assertEqual(self.reads, ['a', 'a'], 'when it did not play, it is read anew')

    def test_the_first_three_while_it_is_quick(self):
        self.start.FIRST = 3
        with mock.patch.object(music, 'ways', music.Ways()):
            self.start.want([self.song(key) for key in 'abcd'])
            self.settle()
            self.assertEqual(self.reads, ['a', 'b', 'c'])
            music.ways.refuse('quick')
            self.start.want([self.song(key) for key in 'efg'])
            self.settle()
            self.assertEqual(self.reads, ['a', 'b', 'c', 'e'])

    def test_it_borrows_the_account(self):
        file = os.path.join(folder(), 'cookies-3.txt')
        with open(file, 'w') as f:
            f.write('x')
        self.start.borrow({'cookies': file, 'agent': 'phone'})
        self.assertEqual(os.path.basename(self.start.signed['cookies']), 'cookies-15.txt')
        self.assertTrue(os.path.exists(self.start.signed['cookies']))
        self.start.borrow({})
        self.assertEqual(self.start.signed, {})

    def test_whoever_wants_it_sooner_waits_for_the_same_one(self):
        self.hold.clear()
        self.start.want([self.song('a')])
        while not self.reads:
            time.sleep(0.01)
        got = []
        other = threading.Thread(target=lambda: got.append(music.extract({}, self.song('a'))))
        other.start()
        time.sleep(0.1)
        self.assertEqual(got, [])
        self.hold.set()
        other.join(5)
        self.assertEqual((got, self.reads), ([({'id': 'a'}, {})], ['a']))

    def test_only_the_last_of_many_pages(self):
        for key in 'abcd':
            self.start.want([self.song(key)])
        self.settle()
        self.assertEqual(self.reads, ['d'])
        self.start.want([self.song('d')])
        self.settle()
        self.assertEqual(self.reads, ['d'], 'that one is known')
        self.start.known[music.address(self.song('d'))] = (time.time() - 5000, {'id': 'd'}, {})
        music.extract({}, self.song('d'))
        self.assertEqual(self.reads, ['d', 'd'], 'its addresses may have run out')

    def test_what_does_not_work_is_left_alone(self):
        self.works = False
        for key in 'abc':
            self.start.want([self.song(key)])
            self.settle()
        self.assertEqual(self.reads, ['a', 'b'], 'the site does not want this now')
        with self.assertRaises(grab.Problem):
            music.extract({}, self.song('a'))

    def test_never_too_many(self):
        self.start.pause = 0
        for n in range(music.HeadStart.MOST + 5):
            self.start.want([self.song(str(n))])
            self.settle()
        self.assertEqual((len(self.reads), len(self.start.known)), (music.HeadStart.MOST, 8))

    def test_which_pages_ask_for_it(self):
        asked_early.clear()
        page = {'shelves': [{'title': '', 'items': [self.song('a')]}]}
        with mock.patch.object(self.start, 'want', asked_early.append), mock.patch.object(music, 'search', lambda arg: page), mock.patch.object(music, 'open_item', lambda arg: page), mock.patch.object(music, 'home', lambda arg: page):
            call('search', text='x')
            call('open', item={'kind': 'album', 'source': 'youtube', 'id': 'x'})
            call('open', item={'kind': 'artist', 'source': 'youtube', 'id': 'x'})
            call('home')
        self.assertEqual(asked_early, [[self.song('a')], [self.song('a')], []])


class Finding_a_way(unittest.TestCase):
    """The quick way to YouTube comes first, and a way that was refused isn't asked by every song again."""
    SONG = {'kind': 'song', 'source': 'youtube', 'id': 'a', 'title': 'A'}

    def setUp(self):
        self.ways, self.tried, self.no = music.Ways(), [], {}
        self.cookies = os.path.join(tempfile.mkdtemp(), 'cookies.txt')
        self.sign_in('LOGIN_INFO', 'SAPISID')

        def look_up(item, who, way=''):
            self.tried.append(way)
            self.assertEqual(bool(who), way in ('member', 'account'))
            self.assertNotIn('agent', who, 'YouTube sends phones another page')
            if way in self.no:
                raise Exception(self.no[way])
            return {'id': item['id'], 'way': way}

        for what in (mock.patch.object(music, 'look_up', look_up), mock.patch.object(music, 'ways', self.ways), mock.patch.object(music, 'stranger', lambda: None)):
            what.start()
            self.addCleanup(what.stop)

    def sign_in(self, *names):
        with open(self.cookies, 'w') as f:
            f.write('# Netscape HTTP Cookie File\n' + ''.join('.youtube.com\tTRUE\t/\tTRUE\t\t%s\tx\n' % n for n in names))

    def read(self, signed=False):
        self.tried.clear()
        return music.read({'cookies': self.cookies, 'agent': 'phone'} if signed else {}, self.SONG)[0]['way']

    def test_quick_first(self):
        self.assertEqual((self.read(), self.tried), ('quick', ['quick']))
        self.assertEqual((self.read(True), self.tried), ('quick', ['quick']), 'the account is for when it is needed')

    def test_a_refusal_is_remembered(self):
        self.no['quick'] = 'Sign in to confirm you’re not a bot'
        self.assertEqual((self.read(True), self.tried), ('member', ['quick', 'member']))
        self.assertEqual((self.read(True), self.tried), ('member', ['member']))
        self.ways.refused['quick'] -= music.Ways.REST
        self.no.clear()
        self.assertEqual((self.read(True), self.tried), ('quick', ['quick']), 'after a while it is asked again')

    def test_one_song_that_is_gone_says_nothing_about_the_way(self):
        self.no = {'quick': 'Video unavailable'}
        self.assertEqual((self.read(), self.tried), ('full', ['quick', 'full']))
        self.assertEqual(self.ways.refused, {})

    def test_visitors_are_no_members(self):
        self.sign_in('VISITOR_INFO1_LIVE')
        self.no = {'quick': 'not a bot'}
        self.assertEqual((self.read(True), self.tried), ('account', ['quick', 'account']))

    def test_all_say_no(self):
        self.no = {'quick': 'not a bot', 'member': 'This is private', 'account': 'This is private', 'full': 'not a bot'}
        with self.assertRaisesRegex(Exception, 'private'):
            self.read(True)

    def test_what_stopped_comes_another_way(self):
        self.read()
        with mock.patch.object(music, 'choose', lambda info, quality: {'url': 'https://x/' + info['way'], 'protocol': 'https', 'ext': 'm4a', 'acodec': 'mp4a', 'vcodec': 'none'}):
            self.assertEqual(call('prepare', item=self.SONG, folder='/nowhere')['url'], 'https://x/quick')
            self.assertEqual(call('prepare', item=self.SONG, folder='/nowhere', again=True)['url'], 'https://x/full')

    def test_first_sound_at_once(self):
        sounds = {'original': {'url': 'https://x/opus', 'protocol': 'https', 'ext': 'webm', 'acodec': 'opus', 'vcodec': 'none', 'format_id': '251'},
                  'quick': {'url': 'https://x/aac', 'protocol': 'https', 'ext': 'm4a', 'acodec': 'mp4a', 'vcodec': 'none'}}
        with mock.patch.object(music, 'choose', lambda info, quality: sounds[quality]), mock.patch.object(music, 'fetch', lambda *a: '/song.webm'), mock.patch.object(music, 'playable', lambda *a: '/song.caf'), mock.patch.object(music, 'streamable', lambda f: f['ext'] == 'm4a'):
            self.assertEqual(call('prepare', item=self.SONG, folder='/nowhere', now=True)['url'], 'https://x/aac')
            self.assertEqual(call('ahead', item=self.SONG, folder='/nowhere')['file'], '/song.caf', 'there is time for the original')

    def test_checkup(self):
        self.no = {'quick': 'refused at https://secret/address'}
        good = {'url': 'https://x', 'protocol': 'https', 'ext': 'm4a', 'acodec': 'mp4a', 'vcodec': 'none', 'abr': 128}
        answer = mock.MagicMock()
        answer.__enter__.return_value.iter_content.return_value = iter([b'x'])
        with mock.patch.object(music, 'choose', lambda *a: good), mock.patch.object(grab, 'session', lambda arg: mock.Mock(get=lambda *a, **k: answer)):
            got = call('checkup')
        self.assertEqual([s['way'] for s in got['steps']], ['quick', 'full'])
        self.assertEqual(got['steps'][0]['error'], 'refused at …')
        self.assertIn('goes on', got['steps'][1])
        self.assertFalse(got['signed'])


class Keeping(unittest.TestCase):
    def keep(self, name, how, **more):
        got = call('keep', item=item(name, **more), format=how, folder=folder())
        self.assertNotIn('error', got)
        found = streams(got['file'])
        tags = {k.lower(): v for s in [found['format'], *found['streams']] for k, v in (s.get('tags') or {}).items()}
        return got, found, tags

    def test_original(self):
        for name, ext in (('song.webm', 'opus'), ('song.m4a', 'm4a'), ('song.mp3', 'mp3')):
            got, found, tags = self.keep(name, 'original')
            self.assertTrue(got['file'].endswith('Some Body - Song - One.' + ext) or got['file'].endswith('.' + ext), got)
            self.assertEqual(packets(got['file']), packets(SITE + name), name)
            self.assertEqual((tags['title'], tags['artist'], tags['album']), ('Song / One', 'Some Body', 'The Album'))
            self.assertTrue(any(s['codec_type'] == 'video' for s in found['streams']), name + ' has no cover')

    def test_wav_stays_wav(self):
        got, found, _ = self.keep('song.wav', 'original')
        self.assertEqual(open(got['file'], 'rb').read(), open(SITE + 'song.wav', 'rb').read())

    def test_mp3(self):
        got, found, tags = self.keep('song.webm', 'mp3')
        self.assertTrue(got['file'].endswith('.mp3'))
        sound = next(s for s in found['streams'] if s['codec_type'] == 'audio')
        self.assertEqual((sound['codec_name'], int(sound['bit_rate'])), ('mp3', 320000))
        self.assertEqual(got['format'], 'MP3 · 320 kbps')
        self.assertEqual(packets(self.keep('song.mp3', 'mp3')[0]['file']), packets(SITE + 'song.mp3'))

    def test_m4a(self):
        self.assertTrue(self.keep('song.webm', 'm4a')[0]['file'].endswith('.m4a'))

    def test_mp4(self):
        got, found, _ = self.keep('clip.mp4', 'mp4', kind='video')
        self.assertEqual(sorted(s['codec_type'] for s in found['streams'])[:2], ['audio', 'video'])
        self.assertIn('error', call('keep', item=item('song.mp3'), format='mp4', folder=folder()))

    def test_without_cover(self):
        got, found, tags = self.keep('song.m4a', 'original', art=base + 'nothing.jpg')
        self.assertEqual(tags['title'], 'Song / One')

    def test_numbered(self):
        got = call('keep', item=item('song.mp3', number=3), format='original', numbered=True, folder=folder())
        self.assertTrue(os.path.basename(got['file']).startswith('03 Song'), got)


class Reply:
    def __init__(self, data=None, text=''):
        self.data, self.text, self.ok, self.content, self.url = data, text, True, b'', ''

    def json(self):
        return self.data

    def raise_for_status(self):
        pass


class Finding(unittest.TestCase):
    def test_items(self):
        t = {'resultType': 'song', 'videoId': 'abc', 'title': 'T', 'artists': [{'name': 'A', 'id': 'UC1'}, {'name': 'B', 'id': None}], 'album': {'name': 'L', 'id': 'MPRE1'},
             'duration': '3:05', 'thumbnails': [{'url': 'small', 'width': 60}, {'url': 'big', 'width': 120}]}
        self.assertEqual(music.thing(t), {'kind': 'song', 'source': 'youtube', 'id': 'abc', 'title': 'T', 'artist': 'A, B', 'artistId': 'UC1', 'album': 'L', 'albumId': 'MPRE1', 'art': 'big', 'duration': 185})
        self.assertEqual(music.thing({'videoId': 'abc', 'title': 'T', 'thumbnail': None})['art'], 'https://i.ytimg.com/vi/abc/mqdefault.jpg')
        fancy = '\U0001D459\U0001D462\u031B\U0001D45C\u031B\U0001D45B\U0001D454 \u2122'
        self.assertEqual(music.tidy({'title': fancy})['title'], 'l\u01B0\u01A1ng \u2122')
        self.assertEqual(music.tidy({'title': '\U0001D459\U0001D462'})['title'], '\U0001D459\U0001D462', 'without accents they stay as they are')
        self.assertEqual(music.thing({'title': 'Al', 'browseId': 'MPRE2', 'year': '2020', 'type': 'Single'})['detail'], 'Single · 2020')
        self.assertEqual(music.thing({'title': 'Who', 'browseId': 'UCx', 'subscribers': '3M'})['kind'], 'artist')
        self.assertEqual(music.thing({'title': 'P', 'playlistId': 'VLPL1'})['id'], 'PL1')
        self.assertIsNone(music.thing({'resultType': 'podcast', 'title': 'x', 'browseId': 'MPSP'}))

    def test_search_shows_songs_first(self):
        class YT:
            def search(self, text, filter=None, limit=20):
                rows = [{'resultType': 'song', 'videoId': 's%d' % n, 'title': 'S'} for n in range(3)]
                return rows if filter else [{'category': 'Top result', 'resultType': 'artist', 'browseId': 'UC1', 'artist': 'A'}, {'category': 'Videos', 'resultType': 'video', 'videoId': 'v', 'title': 'V'}]
        with mock.patch.object(music, 'catalogue', lambda arg: YT()):
            self.assertEqual([s['title'] for s in call('search', text='x')['shelves']], ['Top result', 'Songs', 'Videos'])

    def test_search_falls_back(self):
        class YT:
            def search(self, *a, **k):
                raise KeyError('changed')
        rows = [{'url': 'https://www.youtube.com/watch?v=abcdefghijk', 'id': 'abcdefghijk', 'title': 'T', 'channel': 'C', 'duration': 12.0}]
        with mock.patch.object(music, 'catalogue', lambda arg: YT()), mock.patch.object(music, 'listed', lambda *a: ({}, rows)):
            found = call('search', text='x')['shelves'][0]['items'][0]
            self.assertEqual((found['source'], found['id'], found['artist']), ('youtube', 'abcdefghijk', 'C'))

    def test_spotify(self):
        entity = {'name': 'Mine', 'coverArt': {'sources': [{'url': 'art'}]}, 'trackList': [{'uri': 'spotify:track:1', 'title': 'T', 'subtitle': 'A,\xa0B', 'duration': 61000}]}
        page = '<script id="__NEXT_DATA__" type="application/json">%s</script>' % json.dumps({'props': {'pageProps': {'state': {'data': {'entity': entity}}}}})
        with mock.patch.object(grab, 'session', lambda arg: mock.Mock(get=lambda *a, **k: Reply(text=page))):
            got = call('link', url='https://open.spotify.com/playlist/abc?si=1')
        self.assertEqual(got['shelves'][0]['items'], [{'kind': 'song', 'source': 'match', 'id': 'spotify:track:1', 'title': 'T', 'artist': 'A, B', 'duration': 61}])

    def test_a_song_twice_in_a_list_comes_once(self):
        rows = [{'uri': 'spotify:track:%d' % n, 'title': 'T%d' % n, 'subtitle': 'A'} for n in (1, 2, 1, 3, 2)]
        page = '<script id="__NEXT_DATA__" type="application/json">%s</script>' % json.dumps({'props': {'pageProps': {'state': {'data': {'entity': {'name': 'Mine', 'trackList': rows}}}}}})
        with mock.patch.object(grab, 'session', lambda arg: mock.Mock(get=lambda *a, **k: Reply(text=page))):
            got = call('link', url='https://open.spotify.com/playlist/abc')
        self.assertEqual([i['title'] for i in got['shelves'][0]['items']], ['T1', 'T2', 'T3'])
        self.assertTrue(got['detail'].startswith('3 songs'), got['detail'])
        same = [{'source': 'youtube', 'id': 'a', 'title': 'First'}, {'source': 'soundcloud', 'id': 'a', 'title': 'Elsewhere'}, {'source': 'youtube', 'id': 'a', 'title': 'Again'}]
        self.assertEqual([i['title'] for i in music.shelf('', same)['items']], ['First', 'Elsewhere'])

    def test_match(self):
        rows = [{'resultType': 'song', 'videoId': '1', 'title': 'Hello (Live)', 'artists': [{'name': 'Adele'}], 'duration_seconds': 400},
                {'resultType': 'song', 'videoId': '2', 'title': 'Hello', 'artists': [{'name': 'Adele'}], 'duration_seconds': 296},
                {'resultType': 'song', 'videoId': '3', 'title': 'Hello', 'artists': [{'name': 'Karaoke'}], 'duration_seconds': 296}]
        with mock.patch.object(music, 'catalogue', lambda arg: mock.Mock(search=lambda *a, **k: rows)):
            self.assertEqual(music.find_match({}, {'title': 'Hello', 'artist': 'Adele', 'duration': 295})['id'], '2')

    def test_not_just_any_song_with_that_name(self):
        want = {'title': 'Hello', 'artist': 'Adele', 'duration': 295}
        sure = lambda name, who, seconds, **w: music.alike({'title': name, 'artist': who, 'duration': seconds}, {**want, **w}) >= 0.72
        self.assertTrue(sure('Hello', 'Adele', 296))
        self.assertTrue(sure('Adele - Hello (Official Music Video)', 'AdeleVEVO', 299))
        self.assertTrue(sure('Hello (feat. Nobody)', 'Adele, Nobody', 295))
        self.assertFalse(sure('Hello (Live at the NRJ Awards)', 'Adele', 300))
        self.assertFalse(sure('Hello', 'Lionel Richie', 249))
        self.assertFalse(sure('Hello (Karaoke Version)', 'Sing King, Adele', 295))
        self.assertFalse(sure('Hello Goodbye My Old Friend', 'Adele', 200))
        self.assertTrue(sure('Alive (Live)', 'Pearl Jam', 340, title='Alive - Live', artist='Pearl Jam', duration=341))
        self.assertTrue(sure('Song 2 - 2012 Remaster', 'Blur', 122, title='Song 2 - 2012 Remaster', artist='Blur', duration=121))
        self.assertTrue(sure('Song 2 (2012 Remaster)', 'Blur', 122, title='Song 2 - 2012 Remaster', artist='Blur', duration=121))
        self.assertTrue(sure('Song 2', 'Blur', 122, title='Song 2 - Remastered 2012', artist='Blur', duration=121))
        self.assertFalse(sure('Song 2', 'Blur', 122, title='Song 2 - Live', artist='Blur', duration=150))
        self.assertTrue(sure('तुम ही हो', 'Arijit Singh', 262, title='तुम ही हो', artist='Arijit Singh', duration=262))
        self.assertTrue(sure('Hello', 'Adele', 296, duration=None))

    def test_matches(self):
        rows = {'Hello Adele': [{'resultType': 'song', 'videoId': '2', 'title': 'Hello', 'artists': [{'name': 'Adele'}], 'duration_seconds': 296}],
                'Rare Nobody': [{'resultType': 'song', 'videoId': '9', 'title': 'Something else', 'artists': [{'name': 'Else'}], 'duration_seconds': 100}]}

        def search(text, filter=None, limit=0):
            if text.startswith('Broken'):
                raise KeyError('x')
            return rows.get(text, [])
        names = [{'kind': 'song', 'source': 'match', 'id': t, 'title': t, 'artist': a, 'duration': 295} for t, a in (('Hello', 'Adele'), ('Rare', 'Nobody'), ('Missing', 'X'), ('Broken', 'Y'))]
        with mock.patch.object(music, 'catalogue', lambda arg: mock.Mock(search=search)), mock.patch.object(music, 'listed', side_effect=Exception('offline')):
            got = call('match', items=names)['found']
            self.assertEqual([(f['sure'], [i['id'] for i in f['items']], f.get('failed', False)) for f in got], [(True, ['2'], False), (False, ['9'], False), (False, [], False), (False, [], True)])
            self.assertIn('error', call('match', items=names[3:]))

    def test_albums_and_artists_by_name(self):
        asked = []

        def search(text, filter=None, limit=0):
            asked.append((text, filter))
            return {'albums': [{'resultType': 'album', 'browseId': 'MPREb', 'title': '25 (Live)', 'artists': [{'name': 'Adele'}]}, {'resultType': 'album', 'browseId': 'MPREa', 'title': '25', 'artists': [{'name': 'Adele'}]}],
                    'artists': [{'resultType': 'artist', 'browseId': 'UCq', 'artist': 'Queen'}, {'resultType': 'artist', 'browseId': 'UCx', 'artist': 'Queens of the Stone Age'}]}[filter]
        names = [{'kind': 'album', 'source': 'match', 'id': 'a', 'title': '25', 'artist': 'Adele'}, {'kind': 'artist', 'source': 'match', 'id': 'b', 'title': 'Queen'}]
        with mock.patch.object(music, 'catalogue', lambda arg: mock.Mock(search=search)):
            got = call('match', items=names)['found']
        self.assertEqual([(f['sure'], f['items'][0]['id'], f['items'][0]['kind']) for f in got], [(True, 'MPREa', 'album'), (True, 'UCq', 'artist')])
        self.assertEqual(sorted(asked), [('25 Adele', 'albums'), ('Queen ', 'artists')])

    def test_apple(self):
        song = {'title': 'T', 'artistName': 'A, B & C', 'duration': 61500, 'contentDescriptor': {'kind': 'song', 'identifiers': {'storeAdamID': 7}},
                'tertiaryLinks': [{'title': 'L'}], 'artwork': {'dictionary': {'url': 'https://x/{w}x{h}{c}.{f}'}}}
        data = {'data': [{'data': {'sections': [{'items': [{'title': 'Mine', 'subtitle': 'me'}]}, {'items': [song, song]}]}}]}
        page = '<meta property="og:title" content="Tom &amp; Me on Apple Music"><meta property="og:image" content="big"><script type="application/json" id="serialized-server-data">%s</script>' % json.dumps(data)
        with mock.patch.object(grab, 'session', lambda arg: mock.Mock(get=lambda *a, **k: Reply(text=page))):
            got = call('link', url='https://music.apple.com/us/playlist/mine/pl.u-abc')
        self.assertEqual((got['title'], got['art'], got['shelves'][0]['items']), ('Tom & Me', 'big', [
            {'kind': 'song', 'source': 'match', 'id': 'apple:7', 'title': 'T', 'artist': 'A, B & C', 'album': 'L', 'art': 'https://x/600x600bb.jpg', 'duration': 61}]))
        plain = '<script type="application/ld+json">%s</script>' % json.dumps({'name': 'Old', 'track': [{'name': 'S', 'duration': 'PT3M5S', 'byArtist': [{'name': 'W'}]}]})
        with mock.patch.object(grab, 'session', lambda arg: mock.Mock(get=lambda *a, **k: Reply(text=plain))):
            got = call('link', url='https://music.apple.com/us/playlist/mine/pl.u-abc')
        self.assertEqual((got['title'], got['shelves'][0]['items'][0]['duration'], got['shelves'][0]['items'][0]['artist']), ('Old', 185, 'W'))
        with mock.patch.object(grab, 'session', lambda arg: mock.Mock(get=lambda *a, **k: Reply(text='nothing'))):
            self.assertIn('Transfer', call('link', url='https://music.apple.com/us/playlist/mine/pl.u-abc')['error'])

    def test_deezer(self):
        track = lambda n: {'id': n, 'title': 'T%d' % n, 'artist': {'name': 'A'}, 'album': {'title': 'L', 'cover_big': 'c'}, 'duration': 100}

        def get(url, params=None, **k):
            if url.endswith('/tracks'):
                return Reply({'data': [track(n) for n in range(150)][params['index']:params['index'] + params['limit']]})
            return Reply({'title': 'D', 'picture_big': 'p'})
        with mock.patch.object(grab, 'session', lambda arg: mock.Mock(get=get)):
            got = call('link', url='https://www.deezer.com/en/playlist/123')
        self.assertEqual((got['title'], len(got['shelves'][0]['items']), got['shelves'][0]['items'][0]['id']), ('D', 150, 'deezer:0'))

    def test_related(self):
        rows = {'a': [{'videoId': 'a', 'title': 'A'}, {'videoId': 'b', 'title': 'B'}], 'RDEM1': [{'videoId': 'c', 'title': 'C'}]}
        yt = mock.Mock(get_watch_playlist=lambda videoId=None, playlistId=None, **k: {'tracks': rows[videoId or playlistId]}, get_artist=lambda key: {'radioId': 'RDEM1'})
        with mock.patch.object(music, 'catalogue', lambda arg: yt):
            items = [{'kind': 'song', 'source': 'youtube', 'id': 'a', 'title': 'A'}, {'kind': 'artist', 'source': 'youtube', 'id': 'UC1', 'title': 'X'}, {'kind': 'song', 'source': 'youtube', 'id': 'gone', 'title': 'G'}]
            self.assertEqual([[i['id'] for i in l] for l in call('related', items=items)['lists']], [['b'], ['c'], []])
            self.assertIn('error', call('related', items=items[2:]))

    def test_releases(self):
        year = music.time.gmtime().tm_year
        page = lambda key: {'name': key, 'singles': {'results': [{'title': 'New ' + key, 'browseId': 'MPRE1' + key, 'year': str(year), 'type': 'Single'}, {'title': 'Old', 'browseId': 'MPRE2', 'year': '1999'}]}}
        with mock.patch.object(music, 'catalogue', lambda arg: mock.Mock(get_artist=page)):
            got = call('releases', items=[{'kind': 'artist', 'source': 'youtube', 'id': 'UCa', 'title': 'a'}, {'kind': 'artist', 'source': 'youtube', 'id': 'UCb', 'title': 'b'}])
        self.assertEqual([[i['title'] for i in l] for l in got['lists']], [['New UCa', 'New UCb'], [], []])

    def test_arrivals(self):
        year = music.time.gmtime().tm_year
        single = lambda key, title, when: {'title': title, 'browseId': 'MPRE' + key, 'year': str(when), 'type': 'Single'}
        page = lambda key: {'name': key, 'singles': {'results': [single('new', 'New', year), single('old', 'Old', 1999)]}, 'albums': {'results': [single('last', 'Last', year - 1)]}}
        record = lambda key: {'title': key, 'year': str(year), 'artists': [{'name': 'A', 'id': 'UCa'}], 'tracks': [{'videoId': key + str(n), 'title': 'Song %d' % n, 'isAvailable': True} for n in range(3)]}
        artist = lambda **more: {'kind': 'artist', 'source': 'youtube', 'id': 'UCa', 'title': 'A', **more}
        with mock.patch.object(music, 'catalogue', lambda arg: mock.Mock(get_artist=page, get_album=record)):
            first, nothing, new = call('arrivals', items=[artist(), artist(known=['MPREnew', 'MPRElast']), artist(known=['MPRElast'])])['lists']
        self.assertEqual((first['known'], len(first['songs'])), (['MPREnew', 'MPRElast'], 1))
        self.assertEqual(nothing, {'known': ['MPREnew', 'MPRElast'], 'songs': []})
        # In January last year's songs are still fresh, in autumn they aren't.
        for month, songs in ((1, 1), (10, 0)):
            with mock.patch.object(music, 'catalogue', lambda arg: mock.Mock(get_artist=lambda key: {'name': key, 'albums': page(key)['albums']}, get_album=record)), \
                    mock.patch.object(music.time, 'gmtime', lambda *a: time.struct_time((year, month, 2, 0, 0, 0, 0, 0, 0))):
                self.assertEqual(len(call('arrivals', items=[artist()])['lists'][0]['songs']), songs)
        self.assertEqual([(s['id'], s['kind'], s['artist'], s['album']) for s in new['songs']], [('MPREnew%d' % n, 'song', 'A', 'MPREnew') for n in range(3)])
        with mock.patch.object(music, 'catalogue', lambda arg: mock.Mock(get_artist=mock.Mock(side_effect=ValueError))):
            self.assertEqual(call('arrivals', items=[artist(known=[])])['lists'], [{'songs': []}])

    def test_lyrics(self):
        rows = [{'syncedLyrics': None, 'plainLyrics': 'x', 'duration': 200}, {'syncedLyrics': '[00:01.50] One\n[01:02.00]Two', 'duration': 201}, {'syncedLyrics': '[00:09.00] Wrong', 'duration': 90}]
        asked = []

        def get(url, params=None, **k):
            asked.append(params)
            return Reply(rows if url.endswith('search') else None)
        with mock.patch.object(grab, 'session', lambda arg: mock.Mock(headers={}, get=get)):
            got = call('lyrics', item={'kind': 'video', 'source': 'link', 'id': '1', 'title': 'Band - Tune (Official Video)', 'artist': 'BandVEVO', 'duration': 200})
        self.assertEqual(got['lines'], [{'time': 1.5, 'text': 'One'}, {'time': 62.0, 'text': 'Two'}])
        self.assertEqual(asked[-1], {'track_name': 'Tune', 'artist_name': 'Band'})

    def test_a_page_with_several_parts(self):
        parts = {'title': 'Show', 'entries': [{'id': 'a', 'title': 'A', 'formats': [{}]}, {'id': 'b', 'title': 'B', 'formats': [{}]}]}
        with mock.patch.object(music, 'listed', lambda *a: (parts, parts['entries'])):
            items = call('link', url='https://archive.org/details/show')['shelves'][0]['items']
        self.assertEqual([(i['id'], i['url'], i['part']) for i in items], [('https://archive.org/details/show#a', 'https://archive.org/details/show', 'a'), ('https://archive.org/details/show#b', 'https://archive.org/details/show', 'b')])

    def test_cleaning_titles(self):
        self.assertEqual(music.plain('Get Lucky (Official Audio) [4K] feat. Pharrell'), 'Get Lucky')
        self.assertEqual(music.plain('(Official Video)'), '(Official Video)')


if __name__ == '__main__':
    unittest.main()
