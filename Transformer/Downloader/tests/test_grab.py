"""PACKAGES=folder with yt_dlp, gallery_dl… python3 test_grab.py"""
import http.server
import json
import os
import re
import shutil
import subprocess
import tempfile
import threading
import time
import unittest

import fakehost

PACKAGES = os.environ['PACKAGES']
WORK = tempfile.mkdtemp()
os.environ.update(TRANSFORMER_CACHE=WORK + '/cache', TRANSFORMER_DATA=WORK)
os.makedirs(WORK + '/cache')
fakehost.install(PACKAGES)
import grab  # noqa: E402

SITE = WORK + '/site'
os.makedirs(SITE)
BLOB = os.urandom(700_000)
PNG = bytes.fromhex('89504e470d0a1a0a0000000d4948445200000001000000010806000000' '1f15c4890000000d49444154789c6360f8cfc0000003010100' 'c9fe92ef0000000049454e44ae426082')


class Site(http.server.BaseHTTPRequestHandler):
    drops = 2
    busy = most = 0  # how many slow pictures are on their way, and how many there were at once
    lock = threading.Lock()

    def log_message(self, *a):
        pass

    def send(self, body, mime, status=200, **headers):
        self.send_response(status)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(body)))
        for k, v in headers.items():
            self.send_header(k.replace('_', '-'), v)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = self.path.split('?')[0]
        page = lambda body: self.send(('<html><head><meta charset="utf-8"><title>Test page</title></head><body>%s</body></html>' % body).encode(), 'text/html')
        if path == '/report':
            self.send(BLOB, 'application/pdf', Content_Disposition="attachment; filename=\"x.pdf\"; filename*=UTF-8''Caf%C3%A9%20r%C3%A9sum%C3%A9.pdf")
        elif path == '/flaky.zip':
            start = int(re.match(r'bytes=(\d+)-', self.headers.get('Range', 'bytes=0-'))[1])
            self.send_response(206 if start else 200)
            self.send_header('Content-Type', 'application/zip')
            self.send_header('Content-Length', str(len(BLOB) - start))
            self.end_headers()
            if Site.drops:
                Site.drops -= 1
                self.wfile.write(BLOB[start:start + 200_000])
                self.close_connection = True
                self.connection.close()
            else:
                self.wfile.write(BLOB[start:])
        elif path == '/slow.bin':
            self.send_response(200)
            self.send_header('Content-Type', 'application/octet-stream')
            self.send_header('Content-Length', '900000000')
            self.end_headers()
            try:
                while True:
                    self.wfile.write(BLOB)
            except OSError:
                pass
        elif path == '/private':
            self.send(b'Please log in', 'text/html', 403)
        elif path == '/gallery':
            page('<img src="/tiny.png" width="16" height="16"><img src="/s.png" srcset="/s.png 320w, /large.png 1600w" alt="Sunset over hills">'
                 '<img src="data:image/gif;base64,AAAA" data-src="/lazy.png"><a href="files/Manual%20v2.pdf">Manual</a><a href="/about">About</a>')
        elif path == '/player':
            page('<video controls><source src="/clip.mp4" type="video/mp4"></video>')
        elif path == '/scripted':
            page(r'<script>window.config = {"file":"http:\/\/%s\/hls\/master.m3u8"}</script>' % self.headers['Host'])
        elif path == '/album':
            page(''.join('<img src="/slow/%d.png">' % i for i in range(12)) + '<a href="/gone.pdf">Gone</a>')
        elif path.startswith('/slow/'):
            with Site.lock:
                Site.busy += 1
                Site.most = max(Site.most, Site.busy)
            time.sleep(0.05)
            with Site.lock:
                Site.busy -= 1
            self.send(PNG, 'image/png')
        elif path == '/empty':
            page('<p>Nothing here</p>')
        elif path.endswith('.png'):
            self.send(PNG, 'image/png')
        elif path.startswith('/files/'):
            self.send(BLOB[:5000], 'application/pdf')
        elif os.path.isfile(SITE + path):
            mime = {'m3u8': 'application/vnd.apple.mpegurl', 'ts': 'video/mp2t', 'mp4': 'video/mp4', 'key': 'application/octet-stream', 'mp3': 'audio/mpeg'}[path.rsplit('.', 1)[-1]]
            with open(SITE + path, 'rb') as f:
                self.send(f.read(), mime)
        else:
            Site.missing = path
            self.send(b'gone', 'text/html', 404)


def setUpModule():
    global server, HOST
    ff = lambda *a: subprocess.run([fakehost.FFMPEG, '-y', *a], check=True, stdin=subprocess.DEVNULL, capture_output=True)
    ff('-filter_complex', 'testsrc=s=640x360:d=4:r=25[v];sine=d=4[a]', '-map', '[v]', '-map', '[a]', '-c:v', 'mpeg4', '-pix_fmt', 'yuv420p', '-c:a', 'aac', SITE + '/clip.mp4')
    os.makedirs(SITE + '/hls')
    # Two qualities, sound kept apart, everything AES-encrypted: how many real sites do it.
    key = bytes(range(16))
    with open(SITE + '/hls/secret.key', 'wb') as f:
        f.write(key)
    with open(WORK + '/keyinfo', 'w') as f:
        f.write('secret.key\n%s\n' % (SITE + '/hls/secret.key'))
    for name, size in (('low', '320:180'), ('high', '640:360')):
        ff('-i', SITE + '/clip.mp4', '-an', '-vf', 'scale=' + size, '-c:v', 'mpeg2video', '-g', '25', '-f', 'hls', '-hls_time', '1', '-hls_playlist_type', 'vod',
           '-hls_key_info_file', WORK + '/keyinfo', SITE + '/hls/%s.m3u8' % name)
    ff('-i', SITE + '/clip.mp4', '-vn', '-c:a', 'aac', '-f', 'hls', '-hls_time', '1', '-hls_playlist_type', 'vod', '-hls_key_info_file', WORK + '/keyinfo', SITE + '/hls/sound.m3u8')
    with open(SITE + '/hls/master.m3u8', 'w') as f:
        f.write('#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="en",DEFAULT=YES,URI="sound.m3u8"\n'
                '#EXT-X-STREAM-INF:BANDWIDTH=300000,RESOLUTION=320x180,CODECS="avc1.42c00d,mp4a.40.2",AUDIO="a"\nlow.m3u8\n'
                '#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,CODECS="avc1.42c01e,mp4a.40.2",AUDIO="a"\nhigh.m3u8\n')
    server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Site)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    HOST = 'http://127.0.0.1:%d' % server.server_port


class Grab(unittest.TestCase):
    def setUp(self):
        fakehost.log.clear()
        fakehost.state['cancel_after'] = None

    def look(self, path, **more):
        return json.loads(grab.call('look', json.dumps(dict(url=path if '://' in path else HOST + path, **more))))

    def fetch(self, found, *ids, **more):
        folder = more.pop('folder', None) or tempfile.mkdtemp(dir=WORK)
        return json.loads(grab.call('fetch', json.dumps(dict(token=found['token'], ids=ids, folder=folder, **more))))

    def streams(self, path):
        return subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_name,width', '-of', 'csv=p=0', path], capture_output=True, text=True).stdout.split() if os.environ.get('FFPROBE') else None

    def test_plain_file_with_accents(self):
        found = self.look('/report')
        self.assertEqual((found['mode'], found['title'], found['choices'][0]['size']), ('one', 'Café résumé.pdf', len(BLOB)))
        got = self.fetch(found, 'file')['files'][0]
        self.assertEqual(os.path.basename(got['video']), 'Café résumé.pdf')
        with open(got['video'], 'rb') as f:
            self.assertEqual(f.read(), BLOB)

    def test_resumes_after_dropped_connection(self):
        got = self.fetch(self.look('/flaky.zip'), 'file')
        with open(got['files'][0]['video'], 'rb') as f:
            self.assertEqual(f.read(), BLOB)

    def test_encrypted_stream_with_separate_sound(self):
        for page in ('/hls/master.m3u8', '/scripted'):
            found = self.look(page)
            self.assertNotIn('error', found, page)
            if found['mode'] == 'one':
                self.assertEqual([c['label'] for c in found['choices']], ['360p', '180p', 'Sound only'], page)
                self.assertTrue(found['choices'][0]['recommended'])
            got = self.fetch(found, found['choices'][0]['id'])
            self.assertNotIn('error', got, page)
            path = got['files'][0]['video']
            self.assertTrue(path.endswith('.mp4'), path)
            if os.environ.get('FFPROBE'):
                self.assertEqual(len(self.streams(path)), 2, self.streams(path))
        sound = self.fetch(self.look('/hls/master.m3u8'), 'sound')['files'][0]['video']
        self.assertTrue(sound.endswith('.m4a'))

    def test_video_on_a_page(self):
        found = self.look('/player')
        self.assertNotIn('error', found)
        self.assertTrue(any(c['kind'] == 'video' for c in found['choices']))
        got = self.fetch(found, found['choices'][0]['id'])
        self.assertGreater(os.path.getsize(got['files'][0]['video']), 10_000)

    def test_sound_keeps_its_ending(self):
        """MP3s need no finishing. The app only adds an ending to the names of finished files."""
        folder = tempfile.mkdtemp(dir=WORK)
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'lavfi', '-i', 'sine=duration=1', '-c:a', 'libmp3lame', SITE + '/episode.mp3'], check=True)
        info = {'id': 'x', 'title': 'Episode 12', 'extractor': 'generic', 'extractor_key': 'Generic', 'webpage_url': HOST + '/episode.mp3',
                'formats': [{'format_id': 'a', 'url': HOST + '/episode.mp3', 'ext': 'mp3', 'vcodec': 'none', 'acodec': 'mp3', 'protocol': 'http'}]}
        got = grab.get_formats({}, info, (None, 'a'), folder, grab.Meter(0, 1))[0]
        self.assertEqual((got['name'], got['video'].rsplit('.', 1)[-1]), ('Episode 12.mp3', 'mp3'))

    def test_pictures_and_files_on_a_page(self):
        found = self.look('/gallery')
        labels = {c['label']: c['kind'] for c in found['choices']}
        self.assertEqual(labels, {'Sunset over hills': 'picture', 'lazy.png': 'picture', 'Manual': 'file'})
        got = self.fetch(found, *[c['id'] for c in found['choices']])
        self.assertEqual(sorted(os.path.basename(f['video']) for f in got['files']), ['Manual v2.pdf', 'large.png', 'lazy.png'])

    def test_albums_arrive_side_by_side(self):
        found = self.look('/album')
        Site.most = 0
        ids = [c['id'] for c in found['choices']]
        self.assertEqual(len(ids), 13)
        got = self.fetch(found, *ids)
        self.assertEqual((len(got['files']), got['failed']), (12, 1))
        self.assertIn('Nothing is there any more', got['reason'])
        names = {c['id']: c['label'] for c in found['choices']}
        self.assertEqual([os.path.basename(f['video']) for f in got['files']], [names[i] for i in ids if names[i] != 'Gone'], 'in the order they were asked for')
        self.assertTrue(1 < Site.most <= grab.AT_ONCE, Site.most)
        self.assertEqual(fakehost.slots, {0, 1})
        told = [f for f, text in fakehost.log if ' of 13 ' in text]
        self.assertTrue(told and told == sorted(told) and told[-1] <= 1, told)

    def test_cancelling_an_album(self):
        found = self.look('/album')
        fakehost.state['cancel_after'] = ' of 13 '
        began = time.monotonic()
        self.assertTrue(self.fetch(found, *[c['id'] for c in found['choices']]).get('cancelled'))
        self.assertLess(time.monotonic() - began, 2)

    def test_a_full_disk_ends_it(self):
        """Trying again makes no room."""
        class Answer:
            status_code, headers = 200, {'Content-Length': '10', 'Content-Type': 'image/png'}
            __enter__, __exit__, raise_for_status = lambda self: self, lambda self, *a: None, lambda self: None

            def iter_content(self, size):
                raise OSError(28, 'No space left on device')

        class Session:
            asked = 0

            def get(self, *a, **k):
                Session.asked += 1
                return Answer()

        with self.assertRaises(grab.Full):
            grab.get_file(Session(), HOST, {}, 'a.png', tempfile.mkdtemp(dir=WORK), grab.Meter(0, 1))
        self.assertEqual(Session.asked, 1)
        self.assertEqual(grab.explain(OSError(28, 'No space left on device')), {'error': str(grab.Full()), 'browser': False})

    def test_streams_seen_by_the_browser(self):
        found = self.look('/empty', media=[HOST + '/hls/master.m3u8', HOST + '/clip.mp4'], title='My clip')
        self.assertEqual((found['title'], found['choices'][0]['label']), ('My clip', '360p'))

    def test_problems_are_explained(self):
        self.assertIn('No video, picture or file', self.look('/empty')['error'])
        self.assertTrue(self.look('/private')['browser'])
        self.assertIn('doesn’t look like a link', self.look('hello there ://')['error'])
        self.assertIn('didn’t answer', self.look('http://127.0.0.1:9/x')['error'])

    def test_cancelling(self):
        found = self.look('/slow.bin')
        fakehost.state['cancel_after'] = 'MB'
        self.assertTrue(self.fetch(found, 'file').get('cancelled'))

    def test_everything_it_leans_on(self):
        cipher = subprocess.run(['openssl', 'enc', '-aes-128-cbc', '-K', bytes(range(16)).hex(), '-iv', '0' * 32], input=b'secret message', capture_output=True).stdout
        got = json.loads(grab.call('selftest', json.dumps({'cipher': cipher.hex()})))
        self.assertEqual((got['javascript'], got['decrypted'][:14], got['solver']), ('[2,4] 21', 'secret message', True), cipher.hex())
        self.assertGreater(got['sites'], 1500)

    def test_link_inside_pasted_text(self):
        self.assertEqual(grab.clean('Look at this! https://example.com/a?b=1, wow'), 'https://example.com/a?b=1')
        self.assertEqual(grab.clean('instagram.com/natgeo'), 'https://instagram.com/natgeo')

    def test_names_cannot_escape(self):
        self.assertEqual(grab.safe('../../etc/passwd'), 'etc passwd')
        self.assertLessEqual(len(grab.safe('x' * 500 + '.mp4')), 125)

    def test_profiles(self):
        for link, who, some in (('https://www.instagram.com/natgeo?igsh=abc', '@natgeo', {'avatar', 'posts', 'reels', 'stories', 'highlights', 'tagged'}),
                                ('https://x.com/nasa', '@nasa', {'avatar', 'background', 'media'}),
                                ('https://www.tiktok.com/@nasa', '@nasa', {'avatar', 'posts'}),
                                ('https://www.youtube.com/@nasa', '@nasa', {'avatar', 'videos', 'shorts'}),
                                ('https://bsky.app/profile/nasa.gov', '@nasa.gov', {'avatar', 'media'})):
            found = grab.profile({'url': link}, {})
            self.assertEqual((found['mode'], found['title']), ('profile', who))
            self.assertLessEqual(some, {c['id'] for c in found['choices']}, link)
        self.assertIsNone(grab.profile({'url': 'https://www.instagram.com/p/Cabc123/'}, {}))
        # Nobody has to wait until hundreds of other sites are loaded, only to hear that none of them is YouTube.
        find, grab.gallery = grab.gallery, None
        try:
            for link in ('https://www.youtube.com/watch?v=abc', 'https://youtu.be/abc', 'https://music.youtube.com/playlist?list=abc', 'https://youtube.com/shorts/abc'):
                self.assertIsNone(grab.profile({'url': link}, {}), link)
        finally:
            grab.gallery = find
        for link in ('https://www.youtube.com/watch?v=abc', 'https://youtu.be/abc', 'https://www.youtube.com/playlist?list=abc'):
            self.assertIsNone(grab.gallery({}).find(link), link)

    def test_saving_a_whole_section(self):
        """A made-up site with five posts, through gallery-dl's real machinery."""
        import datetime
        from gallery_dl import extractor
        from gallery_dl.extractor.message import Message

        class Fake(extractor.common.Extractor):
            category, subcategory, archive_fmt, pattern = 'fake', 'posts', '{id}', r'fake:(.*)'

            def items(self):
                for i in range(5):
                    info = {'id': i, 'filename': 'pic%d' % i, 'extension': 'png', 'date': datetime.datetime(2026, 1, i + 1), 'description': 'Post %d' % (i // 2)}
                    yield Message.Directory, '', info
                    yield Message.Url, HOST + ('/gone' if i == 3 else '/%d.png' % i), info

        extractor.add(Fake)
        folder = os.path.join(WORK, 'someone')
        token = 'section'
        grab._found[token] = ({'url': 'fake:x'}, {'posts': ('gallery-all', 'fake:x')})
        first = self.fetch({'token': token}, 'posts', folder=folder, count=2, captions=True)
        self.assertEqual((first['saved'], first['skipped']), (2, 0))
        rest = self.fetch({'token': token}, 'posts', folder=folder, count=0)
        self.assertEqual((rest['saved'], rest['skipped'], rest['failed']), (2, 2, 1))
        self.assertEqual(sorted(os.listdir(folder)), ['2026-01-01 pic0.png', '2026-01-02 pic1.png', '2026-01-03 pic2.png', '2026-01-05 pic4.png', 'Captions.txt'])
        os.remove(folder + '/2026-01-01 pic0.png')
        self.assertEqual(self.fetch({'token': token}, 'posts', folder=folder, count=0)['saved'], 0, 'deleted on purpose: only new ones')
        self.assertEqual(self.fetch({'token': token}, 'posts', folder=folder, count=0, onlyNew=False)['saved'], 1)
        shutil.rmtree(folder)
        self.assertEqual(self.fetch({'token': token}, 'posts', folder=folder, count=0)['saved'], 4, 'the whole folder was deleted: everything again')

    def test_a_long_section_arrives_side_by_side(self):
        from gallery_dl import extractor
        from gallery_dl.extractor.message import Message

        grab.gallery({})

        class Long(extractor.common.Extractor):
            category, subcategory, archive_fmt, pattern = 'long', 'posts', '{id}', r'long:(.*)'

            def items(self):
                for i in range(40):
                    yield Message.Url, HOST + ('/gone' if i % 10 == 3 else '/slow/%d.png' % i), {'id': i, 'filename': 'pic%02d' % i, 'extension': 'png'}

        extractor.add(Long)
        folder = os.path.join(WORK, 'long')
        grab._found['long'] = ({'url': 'long:x'}, {'posts': ('gallery-all', 'long:x')})
        Site.most = 0
        first = self.fetch({'token': 'long'}, 'posts', folder=folder, count=10)
        self.assertEqual((first['saved'], first['skipped'], first['failed']), (10, 0, 1))
        self.assertEqual(sorted(os.listdir(folder)), ['pic%02d.png' % i for i in range(11) if i != 3], 'the newest, and not one more')
        self.assertTrue(1 < Site.most <= grab.AT_ONCE, Site.most)
        rest = self.fetch({'token': 'long'}, 'posts', folder=folder, count=0)
        self.assertEqual((rest['saved'], rest['skipped'], rest['failed']), (26, 10, 4))
        self.assertNotIn('full', rest)
        shutil.rmtree(folder)

        def stop():
            while not os.path.isdir(folder) or len(os.listdir(folder)) < 6:
                time.sleep(0.005)
            fakehost.state['cancelled'].add(1)

        threading.Thread(target=stop, daemon=True).start()
        try:
            stopped = self.fetch({'token': 'long'}, 'posts', folder=folder, count=0)
        finally:
            fakehost.state['cancelled'].clear()
        self.assertTrue(stopped.get('cancelled'), stopped)
        self.assertEqual(len(os.listdir(folder)), stopped['saved'], 'what was there is kept, and nothing else')
        self.assertGreaterEqual(stopped['saved'], 5)

    @unittest.skipUnless(os.environ.get('ONLINE'), 'needs PyPI')
    def test_updating(self):
        folder = tempfile.mkdtemp(dir=WORK)
        grab.versions = lambda arg: {'yt-dlp': '2020.1.1', 'gallery-dl': '1.0'}
        got = json.loads(grab.call('update', json.dumps({'folder': folder})))
        self.assertTrue(got['updated'], got)
        self.assertLessEqual({'yt_dlp', 'yt_dlp_ejs', 'gallery_dl'}, set(os.listdir(folder)))


if __name__ == '__main__':
    unittest.main(verbosity=2)
