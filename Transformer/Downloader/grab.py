"""Finds and downloads whatever a link leads to.

Runs inside the app on the built-in Python. The app calls `call(name, json)` and gets JSON back.
`_transformer` is the app's own module: progress(slot, fraction, text), cancelled(slot), js(code),
aes_cbc(data, key, iv), ffmpeg(arguments). Slot 0 is looking, slot 1 is everything else, so a new
link can be looked up while something is downloading. Music has slots of its own, see music.py.

A link is tried as, in order: a plain file, somebody's profile, a site yt-dlp or gallery-dl knows,
a page yt-dlp can find a player on, and finally any page with pictures or files on it.
"""
import collections
import concurrent.futures
import errno
import html
import html.parser
import json
import logging
import mimetypes
import os
import re
import shutil
import sys
import threading
import time
import traceback
import urllib.parse

import _transformer

ANDROID = getattr(_transformer, 'platform', '') == 'android'
AGENT = os.environ.get('TRANSFORMER_AGENT') or ('Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 '
                                                '(KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1')
LIMIT = 300  # items offered from one album or playlist
AT_ONCE = 4  # files fetched at the same time. Browsers do six.
FIRST_LOOK = 60  # items listed from something endless, like a profile; the rest comes with "everything"
# Posts here mix pictures and videos, which only gallery-dl fetches together.
MIXED = ('instagram.com', 'twitter.com', 'x.com', 'reddit.com', 'bsky.app', 'tumblr.com', 'pinterest.', 'facebook.com', 'weibo.com', 'vsco.co')
MEDIA = 'mp4 m4v mov webm mkv avi mp3 m4a aac ogg opus wav flac'.split()
PICTURES = 'jpg jpeg png gif webp avif heic bmp svg tiff'.split()
FILES = ('pdf zip rar 7z tar gz tgz xz bz2 dmg iso exe msi apk ipa deb rpm pkg epub mobi azw3 doc docx xls xlsx ppt pptx '
         'csv json txt rtf odt ods odp ttf otf srt vtt torrent psd ai stl obj usdz').split()


_here = threading.local()


class host:
    """The app, as seen from whichever call this thread belongs to. Helper threads only exist in downloads."""
    js, aes_cbc, ffmpeg = _transformer.js, _transformer.aes_cbc, _transformer.ffmpeg

    @staticmethod
    def progress(fraction, text):
        _transformer.progress(getattr(_here, 'slot', 1), float(fraction), text)

    @staticmethod
    def cancelled():
        return _transformer.cancelled(getattr(_here, 'slot', 1))


class Problem(Exception):
    """Something worth telling the user. `browser` suggests opening the page to sign in or play it."""

    def __init__(self, message, browser=False):
        super().__init__(message)
        self.browser = browser


class Full(Problem):
    """No room for another byte, so there's no point in going on."""

    def __init__(self):
        super().__init__('Stopped: there’s no storage left for this download.')


class Cancelled(BaseException):
    pass  # BaseException: libraries that swallow every Exception must not swallow this one


# MARK: Bridge

_found = {}  # what the last looks turned up: token -> (look arguments, {choice id: how to get it})


def call(name, argument):
    musical = name.startswith('music-')
    if musical:
        import music
        _here.slot = music.CALLS[name][0]
    else:
        _here.slot = 0 if name == 'look' else 1
    if name == 'fetch':
        fetch_all.last = None
    if os.environ.get('TRANSFORMER_DEBUG'):
        import faulthandler
        print('CHECKED call', name, argument[:120], file=sys.__stderr__, flush=True)
        faulthandler.dump_traceback_later(45, repeat=True, file=sys.__stderr__)
    try:
        argument = json.loads(argument)
        if musical:
            result = music.call(name, argument)
        else:
            result = {'look': look, 'fetch': fetch, 'update': update, 'versions': versions, 'selftest': selftest}[name](argument)
    except Cancelled:
        result = {'cancelled': True, **(getattr(fetch_all, 'last', None) or {})}
    except Problem as e:
        result = {'error': str(e), 'browser': e.browser}
    except Exception as e:
        result = explain(e)
    finally:
        if os.environ.get('TRANSFORMER_DEBUG'):
            faulthandler.cancel_dump_traceback_later()
    return json.dumps(result, ensure_ascii=False, default=str)


def check():
    if host.cancelled():
        raise Cancelled


def explain(e):
    text = re.sub(r'\x1b\[[0-9;]*m', '', str(e)).strip()
    text = re.sub(r'^ERROR:\s*', '', text)
    text = re.sub(r'^\[[^\]]+\]\s*(\S+:\s*)?', '', text)
    text = re.split(r'[;.]\s*(?:please report|Confirm you are on|See  ?https|Use --|Also see|To pass|Set )', text)[0].strip()
    low = text.lower()
    has = lambda *words: any(w in low for w in words)
    if has('no space left', 'disk quota'):
        return {'error': str(Full()), 'browser': False}
    if has('drm'):
        return {'error': 'This is copy-protected (DRM), so it can’t be downloaded.', 'browser': False}
    if has('sign in', 'log in', 'login', 'logged', 'cookies', 'private', 'members', 'subscri', 'not a bot', 'impersonat', 'your age', 'age-restricted', 'age restricted', 'age verif', 'forbidden', '403', '401', 'authoriz', 'captcha', 'cloudflare'):
        return {'error': 'This site only shows it to signed-in people, or wants to check you’re human. Open it in the browser here, sign in, then tap Download.\n\n(%s)' % text[:200], 'browser': True}
    if has('not available in your country', 'geo'):
        return {'error': 'This isn’t available in your country.', 'browser': False}
    if has('404', 'not found', 'removed', 'does not exist', 'no longer available', 'unavailable', 'unable to resolve handle'):
        return {'error': 'Nothing is there any more. The link may be wrong, or it was deleted.', 'browser': True}
    if has('timed out', 'timeout', 'name resolution', 'failed to resolve', 'getaddrinfo', 'unreachable', 'connection', 'nodename'):
        return {'error': 'The site didn’t answer. Check your internet connection and try again.', 'browser': False}
    if isinstance(e, BaseException):
        print(''.join(traceback.format_exception(e)), file=sys.stderr)
    return {'error': 'This link didn’t work: %s' % (text[:300] or 'unknown reason'), 'browser': True}


# MARK: Looking

def clean(text):
    """The first link in whatever was pasted."""
    text = text.strip()
    m = re.search(r'https?://[^\s<>"“”]+', text, re.I)
    if m:
        return m[0].rstrip(').,;\'')
    m = re.search(r'(?:[\w-]+\.)+[a-z]{2,}(?:[/?#][^\s<>"]*)?', text, re.I)
    if m:
        return 'https://' + m[0]
    raise Problem('That doesn’t look like a link.')


def look(arg):
    """arg: url, cookies (file, optional), agent (optional), media (links seen by the browser, optional)"""
    url = arg['url'] = clean(arg['url'])
    plan = {}
    result = None
    if arg.get('media'):
        result = from_browser(arg, plan)
    if not result:
        result = profile(arg, plan)  # known from the address alone
    if not result:
        # Sites with their own support don't need their page loaded first.
        special = ytdl_site(url) or any(m in site_name(url) for m in MIXED)
        kind = {'type': 'page', 'lazy': True} if special else probe(arg)
        if kind['type'] == 'file':
            plan['file'] = ('file', url, {}, kind['name'])
            result = {'title': kind['name'], 'mode': 'one', 'choices': [
                {'id': 'file', 'label': kind['name'], 'kind': kind_of(kind['name']), 'size': kind['size'], 'detail': kind['mime']}]}
        else:
            result = from_sites(arg, plan, kind)
    token = '%x' % time.time_ns()
    while len(_found) > 4:
        _found.pop(next(iter(_found)))
    _found[token] = (arg, plan)
    result.update(token=token, url=url, site=site_name(url))
    return result


def from_sites(arg, plan, page):
    url, errors = arg['url'], []
    known = ytdl_site(url)
    mixed = any(m in site_name(url) for m in MIXED)
    if mixed:
        host.progress(0, 'Looking for pictures and videos…')
        try:
            result = from_gallery(arg, plan)
            if result:
                return result
        except Cancelled:
            raise
        except Exception as e:
            errors.append(e)
    host.progress(0, 'Looking for videos…')
    if known:
        try:
            result = from_ytdl(arg, plan)
            if result:
                return result
        except Cancelled:
            raise
        except Exception as e:
            errors.append(e)
    check()
    if not mixed:
        host.progress(0, 'Looking for pictures…')
        try:
            result = from_gallery(arg, plan)
            if result:
                return result
        except Cancelled:
            raise
        except Exception as e:
            errors.append(e)
        check()
    if not known:
        host.progress(0, 'Looking for a player…')
        try:
            result = from_ytdl(arg, plan)
            if result:
                return result
        except Cancelled:
            raise
        except Exception as e:
            if 'unsupported url' not in str(e).lower():
                errors.append(e)
    check()
    host.progress(0, 'Searching the page…')
    if page.get('lazy'):
        page = probe(arg)
    result = None if known and errors or page['type'] == 'file' else from_page(arg, plan, page)
    if result and not errors:
        return result
    # A failed sign-in is the more useful message, whichever library ran into it.
    errors.sort(key=lambda e: not (e.browser if isinstance(e, Problem) else explain(e)['browser']))
    # On a known site a failed video matters more than stray pictures on its page.
    if errors:
        problem = {'error': str(errors[0]), 'browser': errors[0].browser} if isinstance(errors[0], Problem) else explain(errors[0])
        if result:
            result['warning'] = problem['error']
            return result
        raise Problem(problem['error'], problem['browser'])
    raise Problem('No video, picture or file was found on this page. If it only appears after signing in or pressing play, open it in the browser here.', True)


def site_name(url):
    return re.sub(r'^(www|m|mobile)\.', '', urllib.parse.urlsplit(url).hostname or '')


def kind_of(name):
    ext = name.rsplit('.', 1)[-1].lower()
    if ext in PICTURES:
        return 'picture'
    if ext in MEDIA:
        return 'audio' if ext in 'mp3 m4a aac ogg opus wav flac'.split() else 'video'
    return 'file'


# MARK: Plain files

def session(arg):
    import requests
    s = requests.Session()
    s.headers.update({'User-Agent': arg.get('agent') or AGENT, 'Accept-Language': 'en-US,en;q=0.9'})
    if arg.get('cookies'):
        import http.cookiejar
        jar = http.cookiejar.MozillaCookieJar(arg['cookies'])
        jar.load(ignore_discard=True, ignore_expires=True)
        s.cookies.update(jar)
    return s


def file_name(response, url):
    """The name the server gives, or the end of the address, with an extension that fits the content."""
    name = ''
    disposition = response.headers.get('Content-Disposition', '')
    m = re.search(r"filename\*\s*=\s*([\w-]*)'[^']*'([^;]+)", disposition, re.I)
    if m:
        name = urllib.parse.unquote(m[2].strip('" '), m[1] or 'utf-8', 'replace')
    else:
        m = re.search(r'filename\s*=\s*("([^"]+)"|([^;]+))', disposition, re.I)
        if m:
            name = (m[2] or m[3]).strip()
            try:
                name = name.encode('latin-1').decode('utf-8')  # headers arrive as latin-1
            except UnicodeError:
                pass
    if not name:
        name = urllib.parse.unquote(urllib.parse.urlsplit(response.url or url).path.rstrip('/').rsplit('/', 1)[-1])
    name = safe(name) or site_name(url)
    mime = response.headers.get('Content-Type', '').split(';')[0].strip().lower()
    if not re.search(r'\.[A-Za-z0-9]{1,8}$', name):
        name += {'image/jpeg': '.jpg', 'audio/mpeg': '.mp3', 'image/webp': '.webp', 'video/mp4': '.mp4', 'audio/mp4': '.m4a'}.get(mime) or mimetypes.guess_extension(mime) or ''
    return name


def safe(name):
    name = re.sub(r'[\x00-\x1f/\\:*?"<>|]+', ' ', html.unescape(str(name or '')))
    name = re.sub(r'\s+', ' ', name).strip(' .')
    base, dot, ext = name.rpartition('.')
    if dot and len(ext) <= 8 and ' ' not in ext:
        return base[:120].rstrip() + '.' + ext
    return name[:120].rstrip()


def probe(arg):
    url = arg['url']
    host.progress(0, 'Opening %s…' % site_name(url))
    try:
        with session(arg).get(url, stream=True, timeout=20, headers={'Accept': 'text/html,application/xhtml+xml,*/*;q=0.8'}) as r:
            mime = r.headers.get('Content-Type', '').split(';')[0].strip().lower()
            path = urllib.parse.urlsplit(r.url).path.lower()
            playlist = 'mpegurl' in mime or 'dash+xml' in mime or path.endswith(('.m3u8', '.mpd'))
            is_file = r.ok and not playlist and (
                'attachment' in r.headers.get('Content-Disposition', '').lower()
                or mime and mime not in ('text/html', 'application/xhtml+xml'))
            if is_file:
                size = int(r.headers.get('Content-Length') or 0)
                return {'type': 'file', 'name': file_name(r, url), 'mime': mime, 'size': size}
            body = b''
            if not playlist:
                for chunk in r.iter_content(65536):
                    body += chunk
                    check()
                    if len(body) > 8 << 20:
                        break
            return {'type': 'page', 'body': body, 'encoding': r.encoding if 'charset' in r.headers.get('Content-Type', '') else 'utf-8',
                    'url': r.url, 'status': r.status_code}
    except Cancelled:
        raise
    except Exception as e:  # yt-dlp or gallery-dl may still get through
        return {'type': 'page', 'body': b'', 'encoding': 'utf-8', 'url': url, 'status': 0, 'error': e}


# MARK: yt-dlp

class _Quiet:
    def debug(self, message):
        pass

    info = warning = error = debug


def ytdl(arg, **options):
    import yt_dlp
    import yt_dlp.aes
    import yt_dlp.downloader.fragment
    # Encrypted streams (ordinary AES, not DRM) would take hours to unlock in pure Python.
    yt_dlp.aes.aes_cbc_decrypt_bytes = yt_dlp.downloader.fragment.aes_cbc_decrypt_bytes = lambda data, key, iv: host.aes_cbc(bytes(data), bytes(key), bytes(iv))
    apple_javascript()
    settings = {
        'quiet': True, 'no_warnings': True, 'noprogress': True, 'logger': _Quiet(), 'color': 'never',
        'cachedir': os.path.join(os.environ.get('TRANSFORMER_CACHE', '/tmp'), 'yt-dlp'),
        'noplaylist': True, 'extract_flat': 'in_playlist', 'playlistend': LIMIT, 'lazy_playlist': False,
        'format': 'bv*+ba/b', 'ignore_no_formats_error': False, 'js_runtimes': {},
        'socket_timeout': 20, 'retries': 5, 'fragment_retries': 10, 'extractor_retries': 2, 'concurrent_fragment_downloads': 4,
        'fixup': 'never', 'hls_prefer_native': True, 'updatetime': False, 'check_formats': None,
    }
    if arg.get('cookies'):
        settings['cookiefile'] = arg['cookies']
        if arg.get('agent'):
            settings['http_headers'] = {'User-Agent': arg['agent']}
    settings.update(options)
    return yt_dlp.YoutubeDL(settings)


def apple_javascript():
    """Lets yt-dlp use the phone's own JavaScript engine where it would otherwise want Deno or Node."""
    with _javascript_lock:  # a song can be prepared while something else downloads
        if not getattr(apple_javascript, 'done', False):
            register_javascript()
            remember_player()
            apple_javascript.done = True


_javascript_lock = threading.Lock()


def register_javascript():
    try:
        from yt_dlp.extractor.youtube.jsc._builtin.ejs import EJSBaseJCP
        from yt_dlp.extractor.youtube.jsc.provider import register_preference, register_provider
        from yt_dlp.extractor.youtube.pot._provider import BuiltinIEContentProvider

        @register_provider
        class JavaScriptCoreJCP(EJSBaseJCP, BuiltinIEContentProvider):
            PROVIDER_NAME = 'javascriptcore'
            JS_RUNTIME_NAME = 'javascriptcore'
            # Taking YouTube's player apart is most of the work, and the same for every song until there's a new player.
            _ENABLE_PREPROCESSED_PLAYER_CACHE = True

            def is_available(self, /):
                return self._available

            def _real_bulk_solve(self, /, requests):
                answers = []
                try:
                    answers = list(super()._real_bulk_solve(requests))
                except Cancelled:
                    raise
                except Exception:
                    pass
                if not answers or any(a.error for a in answers):  # perhaps what was kept is no good
                    forget_players(self.ie.cache, 0)
                    answers = list(super()._real_bulk_solve(requests))
                forget_players(self.ie.cache, 3)
                yield from answers

            def _run_js_runtime(self, stdin, /):
                return host.js(stdin)

        @register_preference(JavaScriptCoreJCP)
        def preference(provider, requests):
            return 2000
    except Exception:
        traceback.print_exc()  # YouTube then offers fewer formats; everything else still works


def forget_players(cache, most):
    """Every player that was taken apart is a file of megabytes: only the newest stay."""
    folder = os.path.dirname(cache._get_cache_fn('challenge-solver', 'x', 'json'))
    try:
        files = sorted((f for f in os.scandir(folder) if f.name.startswith('player')), key=lambda f: f.stat().st_mtime, reverse=True)
        for f in files[most:]:
            os.remove(f.path)
    except OSError:
        pass


def remember_player():
    """YouTube's player is a program of megabytes, the same one for every video and for days. yt-dlp gets it, and asks where it is, for each
    video again. Here it's kept: in memory while the app runs, and what's needed from it also for the next time."""
    try:
        from yt_dlp.extractor.youtube import YoutubeIE
        begin, config, stamp = YoutubeIE.__init__, YoutubeIE._download_ytcfg, YoutubeIE._extract_signature_timestamp
        codes = {}

        def __init__(self, *args, **options):
            begin(self, *args, **options)
            while len(codes) > 2:
                codes.pop(next(iter(codes)), None)
            self._code_cache = codes

        def _download_ytcfg(self, client, video_id):
            # Only for clients that take nothing from it but the address of the player.
            if not self._get_default_ytcfg(client).get('DISCARD_FETCHED_CONFIG'):
                return config(self, client, video_id)
            kept = self.cache.load('transformer', 'player-' + client) or {}
            if kept.get('url') and 0 <= time.time() - kept.get('date', 0) < 6 * 3600:
                return {'PLAYER_JS_URL': kept['url']}
            found = config(self, client, video_id)
            address = self._extract_player_url(found, raw=True)
            if address:
                self.cache.store('transformer', 'player-' + client, {'url': address, 'date': time.time()})
            return found

        def _extract_signature_timestamp(self, video_id, player_url, ytcfg=None, fatal=False):
            if not player_url or (ytcfg or {}).get('STS'):
                return stamp(self, video_id, player_url, ytcfg, fatal)
            name = 'stamp-' + self._player_js_cache_key(player_url)
            kept = self.cache.load('transformer', name)
            if not kept:
                kept = stamp(self, video_id, player_url, ytcfg, fatal)
                if kept:
                    self.cache.store('transformer', name, kept)
            return kept

        YoutubeIE.__init__, YoutubeIE._download_ytcfg, YoutubeIE._extract_signature_timestamp = __init__, _download_ytcfg, _extract_signature_timestamp
    except Exception:
        traceback.print_exc()  # only slower


def account(arg, url):
    """Who somebody is signed in as. YouTube sends phones another page than the one yt-dlp reads, so there it isn't told that this is one."""
    host_name = (urllib.parse.urlsplit(url).hostname or '').lower()
    youtube = host_name == 'youtu.be' or host_name.endswith(('youtube.com', 'youtube-nocookie.com'))
    return {k: arg[k] for k in (('cookies',) if youtube else ('cookies', 'agent')) if arg.get(k)}


def ytdl_site(url):
    from yt_dlp.extractor import gen_extractor_classes
    return any(ie.IE_NAME != 'generic' and ie.suitable(url) for ie in gen_extractor_classes())


def from_ytdl(arg, plan, url=None, headers=None):
    options = {'http_headers': headers} if headers else {}
    for attempt in (1, 2):
        try:
            with ytdl(account(arg, url or arg['url']), **options) as y:
                info = y.sanitize_info(y.extract_info(url or arg['url'], download=False))
            break
        except Exception as e:
            # Pages sometimes arrive in a form that can't be read, and are fine a moment later.
            if attempt == 2 or 'unable to extract' not in str(e).lower():
                raise
        check()
        time.sleep(1)
    check()
    entries = info.get('entries')
    if entries is not None:
        entries = [e for e in entries if e]
        if len(entries) == 1 and entries[0].get('formats'):
            info = entries[0]
        else:
            return playlist(info, entries, plan)
    return qualities(info, plan)


def picture_of(info):
    thumbs = [t.get('url') for t in info.get('thumbnails') or [] if str(t.get('url', '')).startswith('http')]
    return info.get('thumbnail') or (thumbs[-1] if thumbs else None)


def playlist(info, entries, plan):
    choices = []
    for i, e in enumerate(entries[:LIMIT]):
        key = 'v%d' % i
        if e.get('formats'):
            plan[key] = ('ytdl', e, None)
        elif e.get('url') or e.get('webpage_url'):
            plan[key] = ('ytdl-link', e.get('url') or e['webpage_url'], None)
        else:
            continue
        choices.append({'id': key, 'label': e.get('title') or 'Video %d' % (i + 1), 'kind': 'video', 'thumbnail': picture_of(e),
                        'detail': clock(e.get('duration')), 'size': 0})
    if not choices:
        return None
    return {'title': info.get('title') or 'Playlist', 'mode': 'many', 'choices': choices, 'thumbnail': choices[0].get('thumbnail')}


def clock(seconds):
    if not seconds:
        return ''
    seconds = int(seconds)
    h, m, s = seconds // 3600, seconds // 60 % 60, seconds % 60
    return '%d:%02d:%02d' % (h, m, s) if h else '%d:%02d' % (m, s)


def rank(codec):
    """How well iPhones like a video codec: 3 plays everywhere, 1 needs converting."""
    codec = (codec or '').lower()
    if codec.startswith(('avc', 'h264', 'hvc', 'hev', 'h265')):
        return 3
    if codec.startswith('av01'):
        return 2
    return 1 if codec.startswith(('vp', 'theora')) else 2


def size_of(f, duration):
    return f.get('filesize') or f.get('filesize_approx') or (int((f.get('tbr') or 0) * 125 * duration) if duration else 0)


def split_formats(info):
    formats = [f for f in info.get('formats') or [] if f.get('url') and not f.get('has_drm') and f.get('protocol') != 'mhtml' and f.get('ext') != 'mhtml']
    videos = [f for f in formats if f.get('vcodec') != 'none']
    sounds = [f for f in formats if f.get('vcodec') == 'none' and f.get('acodec') != 'none']
    return videos, sounds


def best_sound(sounds):
    """The original language first, then what plays in an mp4, then quality."""
    return max(sounds, default=None, key=lambda f: (
        f.get('language_preference') or -1, f.get('ext') in ('m4a', 'aac') or str(f.get('acodec')).startswith('mp4a'),
        f.get('quality') or 0, f.get('abr') or f.get('tbr') or 0))


def shape(f):
    """The number people know a quality by: the short side, so a tall 1080×1920 clip is 1080p."""
    w, h = f.get('width') or 0, f.get('height') or 0
    return min(w, h) if w and h else h


def qualities(info, plan):
    videos, sounds = split_formats(info)
    duration, sound = info.get('duration'), best_sound(sounds)
    if not videos and not sounds:
        if any(f.get('has_drm') for f in info.get('formats') or []):
            raise Problem('This is copy-protected (DRM), so it can’t be downloaded.')
        return None
    best = {}
    for f in videos:
        # One pick per size: the friendliest codec, then having sound already, then quality.
        score = (rank(f.get('vcodec')), f.get('protocol') in ('http', 'https'), f.get('tbr') or 0)
        if shape(f) not in best or score > best[shape(f)][0]:
            best[shape(f)] = (score, f)
    choices = []
    for size in sorted(best, reverse=True):
        f = best[size][1]
        extra = sound if f.get('acodec') == 'none' else None
        key = 'q%d' % size
        plan[key] = ('ytdl', info, (f['format_id'], extra and extra['format_id']))
        notes = [] if rank(f.get('vcodec')) > 1 else ['convert it to MP4 to save it to Photos']
        if (f.get('fps') or 0) > 31:
            notes.insert(0, '%d fps' % round(f['fps']))
        if not sounds and f.get('acodec') == 'none':
            notes.append('no sound')
        choices.append({'id': key, 'label': '%dp' % size if size else 'Video', 'kind': 'video', 'detail': ' · '.join(notes),
                        'size': size_of(f, duration) + (size_of(extra, duration) if extra else 0), 'friendly': rank(f.get('vcodec')) == 3})
    if choices:
        friendly = [c for c in choices if c['friendly']]
        (friendly or choices)[0]['recommended'] = True
    if sound or videos:
        source = sound or min((f for f in videos if f.get('acodec') != 'none'), default=None, key=lambda f: f.get('tbr') or 0)
        if source:
            plan['sound'] = ('ytdl', info, (None, source['format_id']))
            choices.append({'id': 'sound', 'label': 'Sound only', 'kind': 'audio', 'detail': '', 'size': size_of(source, duration), 'recommended': not videos})
    return {'title': info.get('title') or 'Video', 'mode': 'one', 'choices': choices, 'thumbnail': picture_of(info),
            'detail': ' · '.join(filter(None, [info.get('uploader') or info.get('channel'), clock(duration)]))}


# MARK: gallery-dl

def together(extractor):
    """gallery-dl gets to know its hundreds of sites one after the other, while it looks for the right one. Two links at once would trip over each other there, so they go on together."""
    with _together_lock:
        if getattr(extractor, 'is_together', False):
            return
        extractor.is_together = True
        lock = threading.Lock()

        def classes():
            at = 0
            while True:
                if at >= len(extractor._cache):
                    with lock:
                        while at >= len(extractor._cache):
                            module = next(extractor._module_iter, None)
                            if module is None:
                                return
                            extractor.add_module(module)
                yield extractor._cache[at]
                at += 1

        # Only while it still works like this. After an update it may do it another way.
        if all(hasattr(extractor, name) for name in ('_cache', '_module_iter', 'add_module', '_list_classes')):
            extractor._list_classes = classes


_together_lock = threading.Lock()


def gallery(arg):
    """gallery-dl, set up for this request."""
    from gallery_dl import config, extractor
    from gallery_dl.extractor import common
    together(extractor)
    cache = os.environ.get('TRANSFORMER_CACHE', '/tmp')
    config.clear()
    config.set((), 'input', False)
    config.set(('cache',), 'file', os.path.join(cache, 'gallery-dl.sqlite3'))
    config.set(('extractor',), 'timeout', 20)
    config.set(('extractor',), 'retries', 2)
    config.set(('extractor',), 'videos', True)
    if arg.get('cookies'):
        config.set(('extractor',), 'cookies', arg['cookies'])
        if arg.get('agent'):
            config.set(('extractor',), 'user-agent', arg['agent'])

    def sleep(self, seconds, reason):
        """Sites like Instagram block accounts that ask too fast, so gallery-dl waits; the wait stays cancellable."""
        if seconds > 30 and not arg.get('cookies'):  # refused, and waiting minutes rarely helps a stranger
            from gallery_dl import exception
            raise exception.AuthorizationError('login required')
        until = time.monotonic() + seconds
        while time.monotonic() < until:
            check()
            if seconds > 2:
                host.progress(-1, 'Waiting a few seconds so %s doesn’t block you…' % self.category.capitalize())
            time.sleep(min(0.2, max(0, until - time.monotonic())))

    common.Extractor.sleep = sleep
    return extractor


def walk(found, visit):
    """Runs a gallery-dl extractor, calling visit(url, info, extractor) for every file until it returns False."""
    from gallery_dl import exception, extractor, job

    class Walker(job.Job):
        def handle_url(self, url, info):
            check()
            if visit(url, dict(info), self.extractor) is False:
                walker.stopped = True
                raise exception.StopExtraction()

        def handle_directory(self, info):
            pass

        def handle_queue(self, url, info):  # an album of albums, a post that links to a post
            check()
            child = info.get('_extractor')
            child = child.from_url(url) if child else extractor.find(url)
            if child and not walker.stopped:
                status = Walker(child, self).run()
                walker.status = walker.status or status

    walker = Walker(found)
    walker.stopped = False
    walker.status = 0
    del _log.lines[:]
    status = walker.run()
    return 0 if walker.stopped else status or walker.status


class _Log(logging.Handler):
    """gallery-dl reports problems to its log rather than raising them."""

    lines = []

    def emit(self, record):
        self.lines.append(record.getMessage())


_log = _Log(logging.WARNING)
logging.getLogger().addHandler(_log)
SIGN_IN = 'This site only shows it to signed-in people. Open it in the browser here, sign in, then tap Download.'


def gallery_problem():
    text = next((line for line in reversed(_log.lines) if 'Error' in line or 'login' in line.lower()), _log.lines[-1] if _log.lines else '')
    if 'NotFound' in text or '404' in text:
        return Problem('Nothing is there any more. The link may be wrong, or it was deleted.', True)
    if not text or any(w in text.lower() for w in ('login', 'auth', 'cookies', 'private', '401', '403', '429', 'redirect', 'challenge', 'denied')):
        return Problem(SIGN_IN + ('\n\n(%s)' % text[:200] if text else ''), True)
    result = explain(text)
    return Problem(result['error'], result['browser'])


def words(info):
    """The text that goes with a post."""
    return next((str(info[k]).strip() for k in ('description', 'content', 'caption', 'title', 'text') if isinstance(info.get(k), str) and info[k].strip()), '')


def who_of(info):
    """Whose post it is, for file names."""
    for k in ('username', 'author', 'user', 'uploader', 'owner'):
        v = info.get(k)
        if isinstance(v, dict):
            v = v.get('name') or v.get('username') or v.get('handle') or v.get('unique_id') or v.get('uniqueId')
        if isinstance(v, str) and v.strip():
            return safe(v)[:40]
    return ''


def file_label(info, n):
    name = safe('%s.%s' % (info.get('filename') or 'picture %d' % n, info.get('extension') or 'jpg'))
    date = info.get('date') or info.get('post_date')
    day = date.strftime('%Y-%m-%d ') if hasattr(date, 'strftime') and getattr(date, 'year', 0) > 1990 else ''
    return day + name


def from_gallery(arg, plan):
    found = gallery(arg).find(arg['url'])
    if not found or found.category in ('generic', 'directlink', 'recursive', 'noop', 'ytdl'):
        return None
    items = []

    def visit(url, info, extractor):
        items.append((url, info, extractor))
        if len(items) % 10 == 0:
            host.progress(0, 'Found %d…' % len(items))
        return len(items) < FIRST_LOOK

    status = walk(found, visit)
    if not items:
        if status:
            raise gallery_problem()
        return None
    choices, title = [], ''
    for i, (url, info, ex) in enumerate(items):
        key, name = 'g%d' % i, file_label(info, i + 1)
        title = title or next((str(info[k]) for k in ('title', 'gallery_title', 'album', 'content', 'description') if isinstance(info.get(k), str) and info[k].strip()), '')
        plan[key] = ('gallery', url, info, ex, arg['url'], safe('%s %s' % (who_of(info), name)))
        kind = 'video' if url.startswith('ytdl:') else kind_of(name)
        thumb = url if kind == 'picture' else info.get('display_url') or info.get('thumbnail') or info.get('preview')
        choices.append({'id': key, 'label': name, 'kind': kind, 'detail': '%s × %s' % (info['width'], info['height']) if info.get('width') and info.get('height') else '',
                        'thumbnail': thumb if isinstance(thumb, str) and thumb.startswith('http') else None, 'size': 0})
    result = {'title': safe(title.splitlines()[0] if title else '') or '%s from %s' % ('Pictures' if len(items) > 1 else 'Picture', site_name(arg['url'])),
              'mode': 'many', 'choices': choices, 'thumbnail': next((c['thumbnail'] for c in choices if c['thumbnail']), None)}
    if len(items) >= FIRST_LOOK:  # there's more where that came from
        plan['all'] = ('gallery-all', arg['url'])
        result['everything'] = 'all'
    return result


# MARK: Profiles

SECTIONS = {
    'avatar': 'Profile picture', 'background': 'Banner', 'posts': 'Posts', 'photos': 'Photos', 'reels': 'Reels', 'stories': 'Stories',
    'highlights': 'Highlights', 'highlights-covers': 'Highlight covers', 'tagged': 'Tagged posts', 'media': 'Photos and videos',
    'timeline': 'Timeline', 'albums': 'Albums', 'gallery': 'Gallery', 'video': 'Videos', 'reposts': 'Reposts', 'likes': 'Likes',
    'videos': 'Videos', 'shorts': 'Shorts', 'streams': 'Live streams', 'favorite': 'Favourites', 'collection': 'Collection', 'scraps': 'Scraps',
    'artworks': 'Artworks',
}


def profile(arg, plan):
    """A person's page: offers its parts without loading anything yet."""
    url = arg['url']
    m = re.match(r'https?://(?:www\.|m\.)?youtube\.com/(@[^/?#]+|(?:channel|c|user)/[^/?#]+)/?(?:featured/?)?(?:[?#]|$)', url, re.I)
    if m:
        base = 'https://www.youtube.com/' + m[1]
        parts = [('avatar', 'channel-art'), ('background', 'channel-art'), ('videos', 'ytdl-all'), ('shorts', 'ytdl-all'), ('streams', 'ytdl-all')]
        rows = [(name, (how, base + '/' + name if how == 'ytdl-all' else base, name)) for name, how in parts]
        who = m[1].rsplit('/', 1)[-1]
    elif re.match(r'https?://(?:[\w-]+\.)*(?:youtube(?:-nocookie)?\.com|youtu\.be)(?:[:/?#]|$)', url, re.I):
        return None  # a video or a playlist. gallery-dl doesn't know YouTube, but would load all of its hundreds of sites to find that out
    else:
        from gallery_dl import config
        from gallery_dl.extractor.common import Dispatch
        found = gallery(arg).find(url)
        if not isinstance(found, Dispatch):
            return None
        config.set(('extractor',), 'include', 'all')
        parts = [(message[2]['_extractor'].subcategory, message[1]) for message in found]
        config.unset(('extractor',), 'include')
        rows = [(name, link) for name, link in parts if name in SECTIONS]
        rows.sort(key=lambda row: list(SECTIONS).index(row[0]))
        who = next((g for g in found.groups if g), '') if getattr(found, 'groups', None) else ''
        who = who or urllib.parse.urlsplit(url).path.strip('/').split('/')[-1]
        rows = [(name, ('gallery-all', link, safe(who.lstrip('@')))) for name, link in rows]
    choices = []
    for name, how in rows:
        plan[name] = how
        choices.append({'id': name, 'label': SECTIONS[name], 'kind': 'picture' if name in ('avatar', 'background', 'highlights-covers') else 'profile', 'size': 0,
                        'detail': '', 'single': name in ('avatar', 'background'), 'url': how[1]})
    if not choices:
        return None
    return {'title': '@' + who.lstrip('@'), 'who': safe(who.lstrip('@')), 'mode': 'profile', 'choices': choices, 'thumbnail': None,
            'signIn': site_name(url) in ('instagram.com', 'facebook.com', 'x.com', 'twitter.com') and not arg.get('cookies')}


class History:
    """Remembers what was saved from profiles, for "only what's new"."""

    def __init__(self):
        import sqlite3
        self.db = sqlite3.connect(os.path.join(os.environ.get('TRANSFORMER_DATA', '/tmp'), 'downloads.sqlite3'), timeout=10)
        self.db.execute('CREATE TABLE IF NOT EXISTS saved (key TEXT PRIMARY KEY, time INTEGER)')

    def close(self):
        self.db.close()

    def has(self, key):
        return self.db.execute('SELECT 1 FROM saved WHERE key = ?', (key,)).fetchone() is not None

    def add(self, key):
        with self.db:
            self.db.execute('INSERT OR REPLACE INTO saved VALUES (?, ?)', (key, int(time.time())))


def key_of(url, info, extractor):
    from gallery_dl import formatter
    try:
        return '%s:%s' % (extractor.category, formatter.parse(extractor.archive_fmt).format_map(info))
    except Exception:
        return url.split('?')[0]


def fetch_all(source, how, arg):
    """Saves a whole section straight into its folder, so stopping halfway keeps what's there."""
    folder, count = arg['folder'], arg.get('count') or 0
    # Whoever threw the whole folder away and asks again wants everything back.
    only_new = arg.get('onlyNew', True) and os.path.isdir(folder) and bool(os.listdir(folder))
    os.makedirs(folder, exist_ok=True)
    history, meter = History(), Meter(0, 1)
    tally = {'saved': 0, 'skipped': 0, 'failed': 0, 'reason': '', 'full': False}
    captions, speeds = {}, {}

    def progress(done, total, speed=0):
        check()
        now = time.monotonic()
        speeds[threading.get_ident()] = speed if done < total or not total else 0
        if now - meter.last > 0.2:
            meter.last = now
            speed = sum(list(speeds.values()))
            position = '%d of %d' % (tally['saved'] + 1, count) if count else '%d saved' % tally['saved']
            host.progress(tally['saved'] / count if count else -1, position + (' · %.1f MB/s' % (speed / 1e6) if speed else ''))

    progress.parts = 1
    progress.part = 0
    workshops = os.path.join(folder, '.downloading')
    shutil.rmtree(workshops, ignore_errors=True)
    pool, pending, started = helpers(), collections.deque(), 0  # pending: what's on its way, the oldest first, as (job, key, target, workshop)

    def keep(result, key, target, workshop):
        """result() returns the finished file. Only ever called here, and not by a helper: the history belongs to this thread."""
        try:
            made = result()
            ext = made['video'].rsplit('.', 1)[-1]
            target = target if target.lower().endswith('.' + ext.lower()) else re.sub(r'\.\w{1,8}$', '', target) + '.' + ext
            os.replace(made['video'], target)
            history.add(key)
            tally['saved'] += 1
        except Cancelled:
            raise
        except Exception as e:
            tally['failed'] += 1
            told = str(e) if isinstance(e, Problem) else explain(e)['error']
            tally['full'] = tally['full'] or told == str(Full())
            tally['reason'] = told if tally['full'] else tally['reason'] or told
        finally:
            shutil.rmtree(workshop, ignore_errors=True)

    def settle(left=0):
        while len(pending) > left:
            job, *rest = pending.popleft()
            keep(job.result, *rest)

    def save(key, name, work, alone=False):
        """work(temporary folder) returns the finished file. [alone]: not while others are on their way."""
        nonlocal started
        target = os.path.join(folder, name)
        if alone or any(key == k or target == t for _, k, t, _ in pending):
            settle()
        if only_new and history.has(key) or os.path.exists(target):
            tally['skipped'] += 1
        else:
            workshop = os.path.join(workshops, str(started))
            started += 1
            os.makedirs(workshop)
            if alone:
                keep(lambda: work(workshop), key, target, workshop)
            else:
                pending.append((pool.submit(work, workshop), key, target, workshop))
        # Some wait in line, so that a long one doesn't hold up the others. But never more than are still wanted.
        while pending and (pending[0][0].done() or len(pending) > 2 * AT_ONCE or count and tally['saved'] + tally['skipped'] + len(pending) >= count):
            settle(len(pending) - 1)
        if tally['full'] or tally['failed'] >= 8 and not tally['saved']:
            return False  # nothing works: the site is refusing us
        return not count or tally['saved'] + tally['skipped'] < count  # "newest 25" means those 25, saved before or not

    try:
        if how[0] == 'gallery-all':
            found = gallery(source).find(how[1])

            def visit(url, info, extractor):
                name = file_label(info, tally['saved'] + 1)
                text = words(info)
                if arg.get('captions') and text:
                    captions.setdefault(text, []).append(name)
                return save(key_of(url, info, extractor), name, lambda workshop: get(source, ('gallery', url, info, extractor, how[1]), workshop, progress)[0], alone=not is_light(('gallery', url)))

            status = walk(found, visit)
            settle()
            if status and not tally['saved'] and not tally['skipped']:
                raise Problem(tally['reason'], True) if tally['reason'] else gallery_problem()
        else:
            with ytdl(source, playlistend=count or None) as y:
                listing = y.sanitize_info(y.extract_info(how[1], download=False))
            for e in listing.get('entries') or []:
                link = e and (e.get('url') or e.get('webpage_url'))
                if not link:
                    continue
                name = safe('%s [%s]' % (safe(e.get('title')) or 'Video', e.get('id'))) + '.mp4'
                if not save('%s:%s' % (e.get('ie_key') or 'video', e.get('id') or link), name, lambda workshop: get(source, ('ytdl-link', link, None), workshop, progress)[0], alone=True):
                    break
    finally:
        pool.shutdown(cancel_futures=True)
        for job, *rest in pending:  # stopped in the middle: what has arrived is kept
            if not job.cancelled() and not job.exception():
                keep(job.result, *rest)
        history.close()
        shutil.rmtree(workshops, ignore_errors=True)
        if captions and tally['saved']:
            with open(os.path.join(folder, 'Captions.txt'), 'a', encoding='utf-8') as f:
                for text, names in captions.items():
                    f.write('%s\n%s\n\n———\n\n' % (', '.join(names), text))
        del tally['full']
        fetch_all.last = dict(tally)
    return dict(tally, folder=folder)


def channel_art(source, url, part, folder, meter):
    with ytdl(source, playlistend=1) as y:
        info = y.sanitize_info(y.extract_info(url, download=False))
    thumbs = info.get('thumbnails') or []
    square = lambda t: t.get('width') and t.get('width') == t.get('height')
    wanted = [t for t in thumbs if ('avatar' in str(t.get('id')) or square(t)) == (part == 'avatar') and t.get('url')]
    if not wanted:
        raise Problem('This channel has no %s.' % SECTIONS[part].lower())
    best = max(wanted, key=lambda t: ('uncropped' in str(t.get('id')), t.get('width') or 0))
    return get_file(session(source), best['url'], {}, safe('%s %s.jpg' % (info.get('channel') or info.get('title') or 'Channel', SECTIONS[part].lower())), folder, meter)


# MARK: Any other page

class _Page(html.parser.HTMLParser):
    def __init__(self, base):
        super().__init__(convert_charrefs=True)
        self.base, self.title, self.in_title = base, '', False
        self.found = {}  # link -> (label, priority)
        self.anchor, self.words = None, ''  # the link we're inside, and its text

    def add(self, link, label='', priority=1):
        link = (link or '').strip()
        if not link or link.startswith(('data:', 'blob:', 'javascript:', 'mailto:', '#')):
            return
        link = urllib.parse.urldefrag(urllib.parse.urljoin(self.base, link))[0]
        if link.startswith('http') and priority > self.found.get(link, ('', 0))[1]:
            self.found[link] = (label, priority)

    def handle_starttag(self, tag, attributes):
        a = {k: v or '' for k, v in attributes}
        if tag == 'base' and a.get('href'):
            self.base = urllib.parse.urljoin(self.base, a['href'])
        elif tag == 'title':
            self.in_title = True
        elif tag == 'meta':
            name = (a.get('property') or a.get('name') or '').lower()
            if name in ('og:video', 'og:video:url', 'og:video:secure_url', 'og:audio', 'twitter:player:stream'):
                if re.search(r'\.(%s)$' % '|'.join([*MEDIA, 'm3u8', 'mpd']), urllib.parse.urlsplit(a.get('content', '')).path, re.I):  # often just another web page
                    self.add(a['content'], '', 5)
            elif name in ('og:image', 'og:image:url', 'og:image:secure_url', 'twitter:image'):
                self.add(a.get('content'), '', 4)
            elif name == 'og:title' and a.get('content'):
                self.title = a['content']
        elif tag in ('video', 'audio', 'source', 'embed'):
            self.add(a.get('src') or a.get('data-src'), a.get('title', ''), 5)
            if a.get('srcset'):
                self.add(self.largest(a['srcset']), '', 3)
        elif tag == 'img':
            small = any(re.fullmatch(r'\d+', a.get(k, '')) and int(a[k]) < 90 for k in ('width', 'height'))
            if not small:
                best = self.largest(a.get('srcset') or a.get('data-srcset') or '') or a.get('data-original') or a.get('data-src') or a.get('data-lazy-src') or a.get('src')
                self.add(best, a.get('alt', ''), 2)
        elif tag == 'a' and a.get('href'):
            ext = urllib.parse.urlsplit(a['href']).path.rsplit('.', 1)[-1].lower()
            if ext in MEDIA or ext in FILES or ext in PICTURES or 'download' in a:
                self.add(a['href'], a.get('download') or a.get('title', ''), 4 if ext in MEDIA else 3)
                self.anchor, self.words = urllib.parse.urldefrag(urllib.parse.urljoin(self.base, a['href'].strip()))[0], ''

    @staticmethod
    def largest(srcset):
        best = (0, None)
        for part in re.split(r',\s+', srcset):
            bits = part.strip().split()
            if bits:
                size = float(re.sub(r'[^\d.]', '', bits[1]) or 1) if len(bits) > 1 else 1
                best = max(best, (size, bits[0]), key=lambda x: x[0])
        return best[1]

    def handle_data(self, data):
        if self.in_title and not self.title:
            self.title = data.strip()
        if self.anchor:
            self.words += data

    def handle_endtag(self, tag):
        if tag == 'title':
            self.in_title = False
        elif tag == 'a' and self.anchor:
            label, priority = self.found.get(self.anchor, ('', 0))
            words = ' '.join(self.words.split())
            if priority and not label and 2 < len(words) <= 90:
                self.found[self.anchor] = (words, priority)
            self.anchor = None


def from_page(arg, plan, page):
    text = page['body'].decode(page['encoding'] or 'utf-8', 'replace')
    if not text.strip():
        if page.get('error'):
            raise page['error']
        return None
    parser = _Page(page['url'])
    parser.feed(text)
    # Players often keep their links inside scripts.
    for link in re.findall(r'https?:(?:\\?/){2}[^"\'\s<>\\]+(?:\\?/[^"\'\s<>\\]*)*\.(?:mp4|m4v|webm|mov|mp3|m4a|m3u8)(?:\?[^"\'\s<>\\]*)?', text):
        parser.add(html.unescape(link.replace('\\/', '/')), '', 4)
    choices = []
    for i, (link, (label, priority)) in enumerate(sorted(parser.found.items(), key=lambda x: -x[1][1])[:LIMIT]):
        path = urllib.parse.unquote(urllib.parse.urlsplit(link).path)
        name = safe(path.rsplit('/', 1)[-1]) or 'file'
        key = 'p%d' % i
        if path.lower().endswith(('.m3u8', '.mpd')):
            plan[key] = ('ytdl-link', link, {'Referer': page['url']})
            kind = 'video'
        else:
            plan[key] = ('file', link, {'Referer': page['url']}, None)
            kind = kind_of(name) if '.' in name else 'picture' if priority in (2, 4) else 'file'
        choices.append({'id': key, 'label': safe(label) or name, 'kind': kind, 'detail': name.rsplit('.', 1)[-1].upper() if '.' in name else '',
                        'thumbnail': link if kind == 'picture' else None, 'size': 0})
    if not choices:
        return None
    order = {'video': 0, 'audio': 1, 'file': 2, 'picture': 3}
    choices.sort(key=lambda c: order[c['kind']])
    return {'title': safe(parser.title) or site_name(arg['url']), 'mode': 'many', 'choices': choices,
            'thumbnail': next((c['thumbnail'] for c in choices if c['thumbnail']), None)}


def from_browser(arg, plan):
    """Links the page itself loaded while it was open in the app's browser."""
    headers, streams, choices = {'Referer': arg['url']}, [], []
    for link in dict.fromkeys(arg['media']):
        path = urllib.parse.urlsplit(link).path.lower()
        if path.endswith(('.m3u8', '.mpd')):
            streams.append(link)
        elif path.rsplit('.', 1)[-1] in MEDIA:
            key = 'b%d' % len(choices)
            plan[key] = ('file', link, headers, None)
            name = safe(urllib.parse.unquote(path.rsplit('/', 1)[-1]))
            choices.append({'id': key, 'label': name, 'kind': kind_of(name), 'detail': 'Playing on the page', 'size': 0})
    # Known sites give better results from their page than from a captured stream.
    if ytdl_site(arg['url']):
        try:
            result = from_ytdl(arg, plan)
            if result:
                return result
        except Cancelled:
            raise
        except Exception:
            pass
    for link in streams:  # the first is normally the master list with every quality
        try:
            result = from_ytdl(arg, plan, link, dict(headers, **{'User-Agent': arg.get('agent') or AGENT}))
            if result:
                result['title'] = safe(arg.get('title')) or result['title']
                return result
        except Cancelled:
            raise
        except Exception:
            continue
    return {'title': safe(arg.get('title')) or site_name(arg['url']), 'mode': 'many', 'choices': choices} if choices else None


# MARK: Fetching

def fetch(arg):
    """arg: token, ids, folder; for whole sections also count (0 = everything), onlyNew, captions."""
    if arg['token'] not in _found:
        raise Problem('This link was looked up too long ago. Look it up again.')
    source, plan = _found[arg['token']]
    files, failed = [], []
    ids = [i for i in arg['ids'] if i in plan]
    if len(ids) == 1 and plan[ids[0]][0] in ('gallery-all', 'ytdl-all') and not arg.get('single'):
        return fetch_all(source, plan[ids[0]], arg)
    got = {}

    def work(n, meter):
        check()
        folder = os.path.join(arg['folder'], str(n))
        os.makedirs(folder, exist_ok=True)
        try:
            got[n] = get(source, plan[ids[n]], folder, meter)
        except Cancelled:
            raise
        except Exception as e:
            got[n] = {'error': str(e), 'browser': e.browser} if isinstance(e, Problem) else explain(e)

    light = [n for n, key in enumerate(ids) if is_light(plan[key])]
    if len(light) > 1:  # an album
        if any(plan[ids[n]][0] == 'file' for n in light):
            # One for all of them: opening a connection takes longer than a small picture.
            source = {**source, 'session': session(source)}
        crowd = Crowd(len(light), len(ids))
        with helpers() as pool:
            for job in [pool.submit(work, n, crowd.meter(i)) for i, n in enumerate(light)]:
                job.result()
    for n in range(len(ids)):
        if n not in got:
            work(n, Meter(len(got), len(ids)))
    for n in range(len(ids)):
        if isinstance(got[n], list):
            files += got[n]
        elif len(ids) == 1:
            raise Problem(got[n]['error'], got[n]['browser'])
        else:
            failed.append(got[n]['error'])
    if not files:
        raise Problem(failed[0] if failed else 'Nothing was downloaded.')
    return {'files': files, 'failed': len(failed), 'reason': failed[0] if failed else ''}


def is_light(how):
    """Whether it's an ordinary file. Several of those can arrive at the same time; what yt-dlp fetches uses several connections by itself."""
    return how[0] == 'file' or how[0] == 'gallery' and not how[1].startswith('ytdl:')


def helpers():
    """Threads for what can arrive side by side. They belong to the same call as this one."""
    return concurrent.futures.ThreadPoolExecutor(AT_ONCE, initializer=setattr, initargs=(_here, 'slot', getattr(_here, 'slot', 1)))


class Crowd:
    """The progress of several files that arrive side by side. [count]: how many there are altogether."""

    def __init__(self, size, count):
        self.count, self.last = count, 0
        self.bytes, self.parts, self.speeds = [0] * size, [0] * size, [0] * size

    def meter(self, n):
        def told(done, total, speed=0):
            check()
            part = min(1, done / total) if total else 0
            self.bytes[n], self.parts[n], self.speeds[n] = done, part, speed if part < 1 else 0
            now = time.monotonic()
            if now - self.last < 0.2:
                return
            self.last = now
            arrived = sum(self.parts)
            text = '%d of %d · %.1f MB' % (min(int(arrived) + 1, self.count), self.count, sum(self.bytes) / 1e6)
            host.progress(arrived / self.count, text + (' · %.1f MB/s' % (sum(self.speeds) / 1e6) if any(self.speeds) else ''))
        return told


class Meter:
    def __init__(self, index, count):
        self.index, self.count, self.last, self.parts = index, count, 0, 1
        self.part = 0

    def __call__(self, done, total, speed=0):
        check()
        now = time.monotonic()
        if now - self.last < 0.2:
            return
        self.last = now
        inside = (self.part + min(1, done / total)) / self.parts if total else 0
        text = '%.1f MB' % (done / 1e6) + (' of %.1f MB' % (total / 1e6) if total else '')
        if speed:
            text += ' · %.1f MB/s' % (speed / 1e6)
        if self.count > 1:
            text = '%d of %d · %s' % (self.index + 1, self.count, text)
        host.progress((self.index + inside) / self.count, text)


def get(source, how, folder, meter):
    kind = how[0]
    if kind == 'file':
        _, url, headers, name = how
        return [get_file(source.get('session') or session(source), url, headers, name, folder, meter)]
    if kind == 'channel-art':
        return [channel_art(source, how[1], how[2], folder, meter)]
    if kind == 'gallery-all':  # a section with one thing in it, like a profile picture
        items = []
        status = walk(gallery(source).find(how[1]), lambda *item: items.append(item) or False)
        if not items:
            raise gallery_problem() if status else Problem('There’s nothing here.')
        url, info, extractor = items[0]
        name = safe('%s %s.%s' % (how[2] if len(how) > 2 else who_of(info), SECTIONS.get(extractor.subcategory, '').lower(), info.get('extension') or 'jpg'))
        how, kind = ('gallery', url, info, extractor, how[1], name), 'gallery'
    if kind == 'gallery':
        _, url, info, extractor, page, *given = how
        if url.startswith('ytdl:'):
            return get(source, ('ytdl-link', url[5:], None), folder, meter)
        headers = dict(info.get('_http_headers') or {})
        headers.setdefault('Referer', page)
        name, error = given[0] if given else file_label(info, 1), None
        for link in [url, *(info.get('_fallback') or ())]:
            try:
                return [get_file(extractor.session, link, headers, name, folder, meter)]
            except Cancelled:
                raise
            except Exception as e:
                error = e
        raise error
    if kind == 'ytdl-link':
        _, url, headers = how
        with ytdl(source, **({'http_headers': headers} if headers else {})) as y:
            info = y.sanitize_info(y.extract_info(url, download=False))
        if info.get('entries'):
            info = next(e for e in info['entries'] if e)
        plan = {}
        result = qualities(info, plan)
        if not result:
            raise Problem('Nothing to download was found.')
        pick = next((c['id'] for c in result['choices'] if c.get('recommended')), result['choices'][0]['id'])
        return get_formats(source, info, plan[pick][2], folder, meter)
    _, info, formats = how
    if formats is None:
        plan = {}
        result = qualities(info, plan)
        if not result:
            raise Problem('Nothing to download was found.')
        formats = plan[next((c['id'] for c in result['choices'] if c.get('recommended')), result['choices'][0]['id'])][2]
    return get_formats(source, info, formats, folder, meter)


def get_file(s, url, headers, name, folder, meter):
    """Downloads one file, picking up where it stopped if the connection drops."""
    path, done, total, started, attempts = None, 0, 0, time.monotonic(), 0
    while True:
        try:
            ask = dict(headers, **({'Range': 'bytes=%d-' % done} if done else {}))
            with s.get(url, stream=True, timeout=30, headers=ask) as r:
                r.raise_for_status()
                if done and r.status_code != 206:
                    done = 0  # the server can't resume: start over
                if path is None:
                    if not headers.get('Range') and r.headers.get('Content-Type', '').startswith('text/html') and name and kind_of(name) != 'file':
                        raise Problem('The site sent a web page instead of the file.', True)
                    path = os.path.join(folder, safe(name or file_name(r, url)) or 'file')
                    total = int(r.headers.get('Content-Length') or 0) if not r.headers.get('Content-Encoding') else 0
                with open(path, 'ab' if done else 'wb') as f:
                    for chunk in r.iter_content(1 << 18):
                        f.write(chunk)
                        done += len(chunk)
                        meter(done, total, done / max(0.5, time.monotonic() - started))
            if total and done < total:
                raise ConnectionError('Connection lost')
            if not done:
                raise Problem('The site sent an empty file.')
            return {'video': path, 'name': os.path.basename(path)}
        except (Problem, Cancelled):
            raise
        except Exception as e:
            if getattr(e, 'errno', None) == errno.ENOSPC:
                raise Full
            attempts += 1
            status = getattr(getattr(e, 'response', None), 'status_code', None)
            if attempts > 5 or status and status < 500 and status != 429:
                raise
            for _ in range(attempts * 5):
                check()
                time.sleep(0.2)


def get_formats(source, info, formats, folder, meter):
    video, sound = formats
    wanted = [f for f in (video, sound) if f]
    meter.parts = len(wanted)
    paths = []
    # Looking already made yt-dlp choose formats; that choice must not linger, or it wins over ours.
    chosen = ('requested_formats', 'requested_downloads', 'requested_entries', 'url', 'manifest_url', 'format', 'format_id', 'format_note', 'protocol', 'fragments')
    info = {k: v for k, v in info.items() if k not in chosen}

    def hook(d):
        check()
        if d['status'] == 'downloading':
            meter(d.get('downloaded_bytes') or 0, d.get('total_bytes') or d.get('total_bytes_estimate') or 0, d.get('speed') or 0)

    for n, one in enumerate(wanted):
        meter.part = n
        options = {'format': one, 'outtmpl': {'default': os.path.join(folder.replace('%', '%%'), '%d.%%(ext)s' % n)}, 'progress_hooks': [hook], 'extract_flat': False}
        with ytdl(source, **options) as y:
            result = y.process_ie_result(json.loads(json.dumps(info)), download=True)
        done = [d.get('filepath') for d in result.get('requested_downloads') or []]
        path = done[0] if done and done[0] and os.path.exists(done[0]) else next(
            (os.path.join(folder, f) for f in sorted(os.listdir(folder)) if f.startswith('%d.' % n) and not f.endswith(('.part', '.ytdl'))), None)
        if not path or not os.path.getsize(path):
            raise Problem('The download came out empty.')
        paths.append(path)
    meter.part = len(wanted)
    host.progress(-1, 'Finishing…')
    name = safe(info.get('title')) or 'Video'
    path = finish(paths, bool(video), folder)
    if not os.path.basename(path).startswith('finished.'):  # the app only completes the names of those
        name += '.' + path.rsplit('.', 1)[-1]
    return [{'video': path, 'name': name}]


def finish(paths, has_video, folder):
    """Joins picture and sound, and turns streams into normal files. Nothing is re-encoded unless there's no other way."""
    out = os.path.join(folder, 'finished')
    if has_video:
        inputs = [x for p in paths for x in ('-i', p)]
        maps = ['-map', '0:v:0', '-map', '%d:a:0%s' % (len(paths) - 1, '' if len(paths) > 1 else '?')]
        for ext, extra in (('mp4', ['-movflags', '+faststart']), ('mkv', [])):
            for tag in (['-tag:v', 'hvc1'], []) if ext == 'mp4' else ([],):  # the tag iPhones want on HEVC; refused for other codecs
                if host.ffmpeg([*inputs, *maps, '-c', 'copy', *tag, *extra, '%s.%s' % (out, ext)]) == 0:
                    break
            else:
                continue
            break
        else:
            return paths[0]
    else:
        ext = paths[0].rsplit('.', 1)[-1].lower()
        if ext == 'mp3':
            return paths[0]
        for args in (['-c:a', 'copy'], ['-c:a', 'aac', '-b:a', '192k']):  # copying fails when the sound isn't AAC
            if host.ffmpeg(['-i', paths[0], '-map', '0:a:0', '-vn', *args, '-movflags', '+faststart', out + '.m4a']) == 0:
                ext = 'm4a'
                break
        else:
            return paths[0]
    for p in paths:
        os.remove(p)
    return '%s.%s' % (out, ext)


# MARK: Updating

ENGINES = ('yt-dlp', 'gallery-dl', 'ytmusicapi')


def versions(arg):
    import importlib.metadata as meta
    return {name: meta.version(name) for name in ENGINES}


def update(arg):
    """Sites change all the time, and so do yt-dlp and gallery-dl. arg: folder (loaded instead of the built-in ones at the next start)."""
    import hashlib
    import io
    import zipfile
    s = session({})
    have, wanted = versions({}), {}
    host.progress(0, 'Checking for updates…')

    def release(name, version=None):
        r = s.get('https://pypi.org/pypi/%s/%sjson' % (name, version + '/' if version else ''), timeout=20)
        r.raise_for_status()
        return r.json()

    for name in ENGINES:
        data = release(name)
        needs = re.search(r'>=\s*3\.(\d+)', data['info'].get('requires_python') or '')
        if data['info']['version'] != have.get(name) and (not needs or int(needs[1]) <= sys.version_info.minor):
            wanted[name] = data
            for requirement in data['info'].get('requires_dist') or []:
                m = re.match(r'yt-dlp-ejs\s*==\s*([\w.]+)', requirement)  # must match yt-dlp exactly
                if m:
                    wanted['yt-dlp-ejs'] = release('yt-dlp-ejs', m[1])
    if not wanted:
        return {'updated': False, 'versions': have}
    for n, (name, data) in enumerate(wanted.items()):
        check()
        host.progress(n / len(wanted), 'Updating %s…' % name)
        wheel = next(f for f in data['urls'] if f['filename'].endswith('none-any.whl'))
        content = s.get(wheel['url'], timeout=60).content
        if hashlib.sha256(content).hexdigest() != wheel['digests']['sha256']:
            raise Problem('The update arrived damaged. Try again.')
        with zipfile.ZipFile(io.BytesIO(content)) as z:
            root = os.path.realpath(arg['folder'])
            for member in z.namelist():
                if not os.path.realpath(os.path.join(root, member)).startswith(root + os.sep):
                    raise Problem('The update looks wrong, so it was not installed.')
            z.extractall(root)
    return {'updated': True, 'versions': {k: v['info']['version'] for k, v in wanted.items() if k in ENGINES}}


def selftest(arg):
    """Checks that everything the downloader leans on works on this device."""
    import sqlite3
    import ssl
    import gallery_dl
    import yt_dlp
    from yt_dlp.extractor.youtube.jsc._registry import _jsc_providers
    apple_javascript()
    key, iv, secret = bytes(range(16)), bytes(16), bytes.fromhex(arg['cipher'])
    return {
        'javascript': host.js('class A { static x = 20n }; console.log(JSON.stringify([1, 2].map(n => n * 2)), String(A.x + 1n))').strip(),
        'decrypted': host.aes_cbc(secret, key, iv).decode(),
        'solver': 'JavaScriptCore' in _jsc_providers.value,
        'sqlite': sqlite3.sqlite_version, 'ssl': ssl.OPENSSL_VERSION, 'python': sys.version.split()[0],
        'yt-dlp': yt_dlp.version.__version__, 'gallery-dl': gallery_dl.__version__,
        'sites': sum(1 for _ in yt_dlp.extractor.gen_extractor_classes()),
    }
