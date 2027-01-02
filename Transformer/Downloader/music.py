"""Music: finds songs anywhere, and gets them ready to play or keep.

Called through grab.call with names starting "music-". Everything on screen is an "item":
kind (song, video, station, artist, album, playlist, mood), source, id, title, and what else is known.
Sources: youtube, soundcloud, radio, link (any address yt-dlp understands) and match (known by name only,
from an imported playlist; it is looked up when it's played).

Sound is never re-encoded unless somebody asks for another format: the best version a site has is
passed on as it is.

The first song of what was found or opened is read ahead, so that it begins at once: see HeadStart.
"""
import base64
import collections
import concurrent.futures
import html
import json
import os
import re
import shutil
import struct
import threading
import time
import types
import unicodedata
import urllib.parse

import grab
from grab import Cancelled, Problem, check, host

# What iPhones play straight from the internet. Anything else (Opus, mostly) is fetched first and rewrapped.
# Android plays Opus as it comes, so there everything starts at once in its original quality.
NATIVE = ('mp4a', 'aac', 'mp3', 'alac', 'flac', 'pcm')
NATIVE_FILES = ('m4a', 'mp3', 'mp4', 'aac', 'flac', 'wav', 'aiff', 'aif', 'caf')
if grab.ANDROID:
    NATIVE = ('mp4a', 'aac', 'mp3', 'flac', 'pcm', 'opus', 'vorbis')
    NATIVE_FILES = ('m4a', 'mp3', 'mp4', 'aac', 'flac', 'wav', 'webm', 'opus', 'ogg', 'oga', 'mka', 'mkv')
LONGEST = 500  # songs shown from one playlist


# MARK: Items

def seconds(text):
    if isinstance(text, (int, float)):
        return int(text)
    parts = re.findall(r'\d+', text or '')
    return sum(int(p) * 60 ** i for i, p in enumerate(reversed(parts))) if ':' in (text or '') else None


def names(people):
    if isinstance(people, str):
        return people
    if isinstance(people, dict):
        people = [people]
    return ', '.join(p['name'] for p in people or [] if p.get('name') and p['name'].strip() not in ('', '•', '&', ','))


def first_id(people):
    people = [people] if isinstance(people, dict) else people
    return next((p['id'] for p in people if isinstance(p, dict) and p.get('id')), None) if isinstance(people, list) else None


def art_of(t):
    pictures = t.get('thumbnails') or t.get('thumbnail') or []
    if isinstance(pictures, str):
        return pictures
    if isinstance(pictures, dict):
        pictures = pictures.get('thumbnails') or [pictures]
    pictures = [p for p in pictures if p and p.get('url')]
    return max(pictures, key=lambda p: p.get('width') or 0)['url'] if pictures else None


# YouTube has a still picture of everything it plays, for songs that come without a cover.
STILL = 'https://i.ytimg.com/vi/%s/mqdefault.jpg'


def readable(text):
    """Names in letters from mathematics: no font has accents for them, so those become normal letters."""
    if not isinstance(text, str) or not re.search('[\U0001D400-\U0001D7FF][\u0300-\u036F]', text):
        return text
    return unicodedata.normalize('NFC', re.sub('[\U0001D400-\U0001D7FF]', lambda m: unicodedata.normalize('NFKC', m[0]), text))


def tidy(item):
    return {k: readable(v) if k in ('title', 'artist', 'album') else v for k, v in item.items() if v not in (None, '', [], 0, False)}


def song(t):
    """A song or video, as ytmusicapi describes it."""
    if not t.get('videoId') or t.get('isAvailable') is False:
        return None
    album = t.get('album')
    album = {'name': album} if isinstance(album, str) else album or {}
    video = (t.get('resultType') == 'video' or t.get('videoType') in ('MUSIC_VIDEO_TYPE_OMV', 'MUSIC_VIDEO_TYPE_UGC', 'MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC')
             or not album.get('name') and bool(t.get('views')))
    twin = t.get('counterpart') or {}
    return tidy({
        'kind': 'video' if video else 'song', 'source': 'youtube', 'id': t['videoId'], 'title': t.get('title') or 'Untitled',
        'artist': names(t.get('artists') or t.get('artist') or t.get('author')), 'artistId': first_id(t.get('artists') or t.get('author')),
        'album': album.get('name'), 'albumId': album.get('id'), 'art': art_of(t) or STILL % t['videoId'], 'explicit': t.get('isExplicit'),
        'duration': t.get('duration_seconds') or seconds(t.get('duration') or t.get('length')),
        'detail': '%s views' % t['views'].replace(' views', '') if isinstance(t.get('views'), str) and video else None,
        'twin': twin.get('videoId')})


def thing(t):
    """Whatever it is: search results and shelves mix everything."""
    if not isinstance(t, dict):
        return None
    kind, browse = t.get('resultType'), t.get('browseId') or ''
    if kind in ('podcast', 'episode', 'profile', 'station') or t.get('podcast'):
        return None
    if kind in (None, 'song', 'video') and t.get('videoId'):
        return song(t)
    if kind == 'album' or not kind and (browse.startswith('MPRE') or t.get('audioPlaylistId')):
        about = [t.get('type') if t.get('type') != 'Album' else None, names(t.get('artists')), str(t.get('year') or '')]
        return browse and tidy({'kind': 'album', 'source': 'youtube', 'id': browse, 'title': t.get('title'), 'art': art_of(t),
                                'artist': names(t.get('artists')), 'artistId': first_id(t.get('artists')), 'explicit': t.get('isExplicit'),
                                'detail': ' · '.join(filter(None, about))}) or None
    if kind == 'artist' or not kind and browse.startswith('UC'):
        who = t.get('artist') or t.get('title') or names(t.get('artists'))
        key = browse or first_id(t.get('artists'))
        fans = t.get('subscribers')
        return tidy({'kind': 'artist', 'source': 'youtube', 'id': key, 'title': who, 'art': art_of(t),
                     'detail': '%s subscribers' % fans if fans and 'subscri' not in str(fans) and 'audience' not in str(fans) else fans}) if key and who else None
    key = t.get('playlistId') or browse.removeprefix('VL')
    if not key or not t.get('title'):
        return None
    count = t.get('itemCount') or t.get('count')
    about = t.get('description') if isinstance(t.get('description'), str) else None
    return tidy({'kind': 'playlist', 'source': 'youtube', 'id': key.removeprefix('VL'), 'title': t['title'], 'art': art_of(t),
                 'detail': about or ' · '.join(filter(None, [names(t.get('author')), '%s songs' % count if count else None]))})


def things(found):
    seen, out = set(), []
    for t in found or []:
        item = thing(t)
        if item and (item['kind'], item['id']) not in seen:
            seen.add((item['kind'], item['id']))
            out.append(item)
    return out


def once(items):
    """Everything once, where it came first. The apps tell songs apart by where they're from and their id, so the same one twice gets in its own way."""
    found = {}
    for i in items:
        found.setdefault((i.get('source'), i.get('id')), i)
    return list(found.values())


def shelf(title, items, **more):
    return {'title': title or '', 'items': once(items), **more}


def flat(e, source=None, page=None):
    """An entry from one of yt-dlp's lists. `page` is where it was found, for entries without an address of their own."""
    url, part = e.get('webpage_url') or e.get('original_url') or (None if e.get('formats') else e.get('url')), None
    if not url and page and e.get('id'):
        url, part, source = page, str(e['id']), None
    if not url:
        return None
    key = str(e.get('id') or url)
    if 'youtu' in url and re.fullmatch(r'[\w-]{11}', key):
        source = 'youtube'
    elif 'soundcloud.com' in url:
        source = 'soundcloud'
    return tidy({'kind': 'video' if source == 'youtube' else 'song', 'source': source or 'link', 'id': key if source else '%s#%s' % (url, part) if part else url, 'part': part, 'title': e.get('track') or e.get('title') or grab.site_name(url),
                 'artist': e.get('artist') or e.get('uploader') or e.get('channel') or e.get('creator'), 'album': e.get('album'),
                 'artistId': e.get('channel_id') if source == 'youtube' else None,
                 'art': grab.picture_of(e), 'duration': int(e.get('duration') or 0), 'url': url})


# MARK: YouTube Music

_clients = {}
_starting = threading.Lock()
_visiting = threading.Lock()
_visitor = {}


def visitor(ask):
    """YouTube gives every visitor a number. It's on its front page, which is large, so one call gets it for all of them, and it's kept for a day."""
    file = os.path.join(os.environ.get('TRANSFORMER_CACHE', '/tmp'), 'visitor.json')
    while not _visiting.acquire(timeout=0.1):
        check()
    try:
        known = dict(_visitor)
        if not known:
            try:
                with open(file, encoding='utf-8') as f:
                    known = dict(json.load(f))
            except (OSError, ValueError, TypeError):
                pass
        if not (known.get('id') and 0 <= time.time() - known.get('date', 0) < 86400):
            known = {'id': ask() or '', 'date': time.time()}
            if known['id']:
                try:
                    with open(file + '.new', 'w', encoding='utf-8') as f:
                        json.dump(known, f)
                    os.replace(file + '.new', file)
                except OSError:
                    pass
        _visitor.update(known)
        return known['id']
    finally:
        _visiting.release()


def stranger():
    """YouTube didn't like something, perhaps the number. The next call gets a new one."""
    _visitor.clear()
    _clients.clear()
    try:
        os.remove(os.path.join(os.environ.get('TRANSFORMER_CACHE', '/tmp'), 'visitor.json'))
    except OSError:
        pass


def catalogue(arg):
    """One client per kind of call: it isn't made to be shared between threads."""
    key = (getattr(grab._here, 'slot', 1), arg.get('country') or '')
    with _starting:
        client = _clients.get(key)
        if client is None:
            import ytmusicapi.ytmusic
            from ytmusicapi.constants import SUPPORTED_LOCATIONS
            from ytmusicapi.helpers import get_visitor_id
            # It would change the language settings of the whole app, which the other engines rely on.
            ytmusicapi.ytmusic.locale = types.SimpleNamespace(setlocale=lambda *a: None, LC_ALL=0, Error=ValueError)
            ytmusicapi.ytmusic.get_visitor_id = lambda get: {'X-Goog-Visitor-Id': visitor(lambda: get_visitor_id(get)['X-Goog-Visitor-Id'])}
            s = grab.session({})
            s.headers.clear()
            ask = s.request

            def request(*args, **options):
                check()
                options.setdefault('timeout', 15)
                answer = ask(*args, **options)
                if answer.status_code in (400, 401, 403):
                    stranger()
                return answer

            s.request = request
            client = ytmusicapi.ytmusic.YTMusic(requests_session=s, location=key[1] if key[1] in SUPPORTED_LOCATIONS else '')
            _clients[key] = client
        return client


class _Attentive(grab._Quiet):
    """yt-dlp reports every request it makes, which is a good moment to notice that nobody is waiting any more."""

    def __init__(self):
        self.slot = getattr(grab._here, 'slot', 1)

    def debug(self, message):
        grab._here.slot = self.slot  # songs that come in pieces are fetched by helper threads, which don't know whose they are
        check()

    info = warning = error = debug


def ytdl(arg, **options):
    return grab.ytdl(arg, **{'logger': _Attentive(), 'socket_timeout': 15, **options})


def cloud(arg, path, limit=50, **query):
    """Songs from SoundCloud's own lists, which say more than yt-dlp passes on."""
    with ytdl(arg) as y:
        ie = y.get_info_extractor('SoundcloudSearch')
        ie.initialize()
        found = ie._call_api(ie._API_V2_BASE + path, 'music', headers=ie._HEADERS, query={**query, 'limit': limit})
        found = found.get('collection') or [] if isinstance(found, dict) else found
        rows = [{**ie._extract_info_dict(t, extract_flat=True), 'url': t.get('permalink_url') or t.get('uri')} for t in found if t and t.get('title')]
    return [i for i in map(flat, rows) if i]


def filled(arg, items):
    """SoundCloud lists often hold nothing but numbers; this asks for the rest."""
    bare = [i['id'] for i in items if i['source'] == 'soundcloud' and not (i.get('artist') and i.get('art'))]
    known = {}
    for n in range(0, len(bare), 50):
        try:
            known.update((i['id'], i) for i in cloud(arg, 'tracks', ids=','.join(bare[n:n + 50])))
        except Cancelled:
            raise
        except Exception:
            break
    return [known.get(i['id'], i) for i in items]


def listed(arg, address, limit=50):
    """What yt-dlp finds at an address or search, without opening every entry."""
    with ytdl(arg, playlistend=limit, noplaylist=False) as y:
        info = y.extract_info(address, download=False, process=False)
        entries = info.get('entries')
        if entries is None:
            info = y.sanitize_info(y.extract_info(address, download=False))
            return info, [info]
        found = []
        for e in entries:
            check()
            if e:
                found.append(e)
            if len(found) >= limit:
                break
    return info, found


# MARK: Finding

def suggest(arg):
    text = arg['text'].strip()
    return {'words': [w for w in catalogue(arg).get_search_suggestions(text) if isinstance(w, str)][:10] if text else []}


FILTERS = {'songs': 'Songs', 'videos': 'Videos', 'albums': 'Albums', 'artists': 'Artists', 'playlists': 'Playlists'}


def search(arg):
    """arg: text, filter (all, songs, videos, albums, artists, playlists, soundcloud, stations)"""
    text, what = arg['text'].strip(), arg.get('filter') or 'all'
    if re.match(r'https?://', text) or re.match(r'[\w.-]+\.(com|net|org|be|fm|io|link)/\S+$', text):
        return link({**arg, 'url': text})
    if what == 'stations':
        return {'shelves': [shelf('', stations(name=text))]}
    if what == 'soundcloud':
        _, found = listed(arg, 'scsearch30:' + text, 30)
        return {'shelves': [shelf('', [i for i in map(flat, found) if i])]}
    try:
        yt = catalogue(arg)
        if what != 'all':
            return {'shelves': [shelf('', things(yt.search(text, filter=what, limit=40)))]}
        shelves = {}
        # The mix often has no songs in it, only videos, so they are asked for as well.
        for found, name in side_by_side(lambda: (yt.search(text), None), lambda: (yt.search(text, filter='songs', limit=20)[:8], 'Songs')):
            for t in found:
                item = thing(t)
                shelves.setdefault(name or t.get('category') or FILTERS.get((item or t).get('kind', '') + 's', 'More'), []).append(item)
        shelves = {name: list({i['id']: i for i in items if i}.values()) for name, items in shelves.items()}
        shelves = {name: items for name, items in shelves.items() if items}
        order = ['Top result', 'Songs', 'Artists', 'Albums', 'Videos']
        return {'shelves': [shelf(name, shelves[name]) for name in sorted(shelves, key=lambda n: order.index(n) if n in order else 9)]}
    except Cancelled:
        raise
    except Exception:
        if what not in ('all', 'songs', 'videos'):
            raise
        # YouTube Music changed something, or isn't offered in this country. Ordinary YouTube has the same songs.
        _, found = listed(arg, 'ytsearch30:' + text, 30)
        return {'shelves': [shelf('', [i for i in map(flat, found) if i])]}


RADIO = ('all.api.radio-browser.info', 'de1.api.radio-browser.info', 'de2.api.radio-browser.info', 'fi1.api.radio-browser.info')


def stations(limit=40, **query):
    query = {k: v for k, v in query.items() if v}
    query.update(limit=limit, hidebroken='true', order='clickcount', reverse='true')
    s, error, found = grab.session({}), None, None
    for server in RADIO:
        check()
        try:
            r = s.get('https://%s/json/stations/search' % server, params=query, timeout=10, headers={'User-Agent': 'Transformer/1.0'})
            r.raise_for_status()
            found = r.json()
            break
        except Exception as e:
            error = e
    if found is None:
        raise error
    out, seen = [], set()
    for t in found:
        url = t.get('url_resolved') or t.get('url')
        if not url or url in seen or not t.get('name', '').strip():
            continue
        seen.add(url)
        about = [t.get('country') or '', ', '.join((t.get('tags') or '').split(',')[:2]), '%s %s kbps' % (t.get('codec') or '', t['bitrate']) if t.get('bitrate') else '']
        out.append(tidy({'kind': 'station', 'source': 'radio', 'id': t.get('stationuuid') or url, 'title': t['name'].strip(), 'artist': 'Live radio', 'url': url,
                         'art': t.get('favicon') if str(t.get('favicon')).startswith('http') else None, 'detail': ' · '.join(p.strip() for p in about if p.strip())}))
    return out


def side_by_side(*parts):
    """Runs several at the same time and gives back what each returned."""
    slot = getattr(grab._here, 'slot', 1)

    def run(part):
        grab._here.slot = slot
        return part()

    with concurrent.futures.ThreadPoolExecutor(min(6, len(parts) or 1)) as pool:
        return [job.result() for job in [pool.submit(run, p) for p in parts]]


def home(arg):
    """The front page: each part on its own, so that one that fails doesn't take the rest with it."""
    country = arg.get('country') or 'ZZ'
    yt, errors = catalogue(arg), []

    def feed():
        return [shelf(s.get('title'), things(s.get('contents'))) for s in yt.get_home(limit=5)]

    def charts():
        try:
            found = yt.get_charts(country)
        except Cancelled:
            raise
        except Exception:
            found = yt.get_charts('ZZ')
        people = things(found.get('artists'))
        records = [i for i in people if i['kind'] == 'album']  # some countries get a chart of albums there
        return [shelf('Charts', things((found.get('videos') or []) + (found.get('genres') or []))), shelf('Top albums', records) if records else shelf('Top artists', people)]

    def fresh():
        found = yt.get_explore()
        moods = [{'kind': 'mood', 'source': 'youtube', 'id': m['params'], 'title': m['title']} for m in found.get('moods_and_genres') or [] if m.get('params')]
        return [shelf('Trending', things((found.get('trending') or {}).get('items'))), shelf('New albums', things(found.get('new_releases'))),
                shelf('New videos', things(found.get('new_videos'))), shelf('Moods and genres', moods)]

    def radio():
        return [shelf('Live radio', stations(limit=20, countrycode=country if country != 'ZZ' else ''))]

    def carefully(part):
        def run():
            try:
                return part()
            except Cancelled:
                raise
            except Exception as e:
                errors.append(e)
                return []
        return run

    yt.base_headers  # worked out once, before the parts share it
    feed, charts, fresh, radio = side_by_side(*map(carefully, (feed, charts, fresh, radio)))
    check()
    shelves = [s for s in fresh[:1] + feed[:2] + charts + fresh[1:3] + feed[2:] + radio + fresh[3:] if len(s['items']) > 1]
    if not shelves:
        raise errors[0] if errors else Problem('Nothing came back. Try again in a moment.')
    return {'shelves': shelves}


def front(arg):
    """It's the first thing the app asks for. What the first song needs is loaded right after it."""
    page = home(arg)
    head_start.want([])
    return page


# MARK: Opening

def opened(arg):
    """Whoever opens an album or a list will most likely play it from the beginning."""
    page = open_item(arg)
    return first_song(page) if arg['item']['kind'] in ('album', 'playlist') else page


def open_item(arg):
    """arg: item. Gives a page: title, detail, art, about, shelves."""
    item = arg['item']
    kind, key = item['kind'], item['id']
    if item['source'] == 'match':  # an album or artist that came from another app and wasn't looked up yet
        return open_item({**arg, 'item': find_match(arg, item)})
    if item['source'] != 'youtube':
        return link({**arg, 'url': item.get('url') or key})
    yt = catalogue(arg)
    if kind == 'mood':
        return {'title': item['title'], 'shelves': [s for s in (shelf(m.get('title'), things(m.get('contents'))) for m in yt.get_moods_genres(key)) if s['items']]}
    if kind == 'album':
        return album(yt, key)
    if kind == 'artist':
        return artist(arg, yt, item)
    if kind == 'releases':  # all of an artist's albums or singles
        return {'title': item['title'], 'shelves': [shelf('', things(yt.get_artist_albums(key, item['params'])))]}
    return playlist(arg, yt, item)


def album(yt, key):
    if not key.startswith('MPRE'):
        key = yt.get_album_browse_id(key)
    found = yt.get_album(key)
    art, songs = art_of(found), []
    for n, t in enumerate(found.get('tracks') or []):
        one = song({**t, 'videoType': None, 'views': None})
        if one:
            one.update(tidy({'kind': 'song', 'album': found['title'], 'albumId': key, 'art': art or one.get('art'), 'number': t.get('trackNumber') or n + 1,
                             'artist': one.get('artist') or names(found.get('artists')), 'artistId': one.get('artistId') or first_id(found.get('artists'))}))
            songs.append(one)
    songs = once(songs)
    about = [found.get('type'), str(found.get('year') or ''), '%d songs' % len(songs) if len(songs) != 1 else '1 song', found.get('duration')]
    shelves = [shelf('', songs)]
    others = things(found.get('other_versions'))
    if others:
        shelves.append(shelf('Other versions', others))
    return tidy({'title': found['title'], 'artist': names(found.get('artists')), 'artistId': first_id(found.get('artists')), 'art': art,
                 'detail': ' · '.join(filter(None, about)), 'about': found.get('description'), 'shelves': shelves, 'radio': found.get('audioPlaylistId')})


def artist(arg, yt, item):
    key = item['id']
    try:
        found = yt.get_artist(key)
    except Cancelled:
        raise
    except Exception:  # somebody who uploads to ordinary YouTube
        info, videos = listed(arg, 'https://www.youtube.com/channel/%s/videos' % key, 100)
        return tidy({'title': item['title'], 'art': item.get('art') or grab.picture_of(info), 'detail': 'YouTube channel', 'shelves': [shelf('Videos', [i for i in map(flat, videos) if i])]})
    shelves = []
    for part, title in (('songs', 'Songs'), ('albums', 'Albums'), ('singles', 'Singles and EPs'), ('videos', 'Videos'), ('related', 'Fans also like')):
        section = found.get(part) or {}
        items = things([{**t, 'resultType': 'artist'} if part == 'related' else {**t, 'resultType': 'video'} if part == 'videos' else t for t in section.get('results') or []])
        for i in items:
            if part in ('songs', 'videos', 'albums', 'singles') and not i.get('artist'):
                i['artist'] = found['name']
        if not items:
            continue
        more = None
        if section.get('browseId'):
            if part in ('songs', 'videos'):
                more = {'kind': 'playlist', 'source': 'youtube', 'id': section['browseId'].removeprefix('VL'), 'title': '%s · %s' % (found['name'], title)}
            elif section.get('params'):
                more = {'kind': 'releases', 'source': 'youtube', 'id': section['browseId'], 'params': section['params'], 'title': '%s · %s' % (found['name'], title)}
        shelves.append(shelf(title, items, **({'more': more} if more else {})))
    listeners = found.get('monthlyListeners')
    return tidy({'title': found['name'], 'art': art_of(found), 'about': found.get('description'), 'radio': found.get('radioId'), 'shelves': shelves,
                 'detail': '%s monthly listeners' % listeners.split()[0] if listeners else '%s subscribers' % found['subscribers'] if found.get('subscribers') else None})


def playlist(arg, yt, item):
    key, error = item['id'].removeprefix('VL'), None
    if key.startswith('OLAK'):
        try:
            return album(yt, key)
        except Cancelled:
            raise
        except Exception as e:
            error = e
    try:
        if key.startswith('RD') and not key.startswith('RDCL'):  # an endless mix
            found = yt.get_watch_playlist(playlistId=key, limit=50)
            songs = things(found.get('tracks'))
            page = {'title': item['title'], 'art': item.get('art'), 'detail': item.get('detail')}
        else:
            found = yt.get_playlist(key, limit=LONGEST)
            songs = things(found.get('tracks'))
            count = found.get('trackCount') or len(songs)
            about = [names(found.get('author')), '%s songs' % count, found.get('duration')]
            page = {'title': found.get('title'), 'art': art_of(found), 'detail': ' · '.join(filter(None, about)), 'about': found.get('description')}
        if songs:
            return tidy({**page, 'art': page.get('art') or item.get('art') or songs[0].get('art'), 'shelves': [shelf('', songs)], 'radio': key})
    except Cancelled:
        raise
    except Exception as e:
        error = e
    info, found = listed(arg, 'https://www.youtube.com/playlist?list=' + key, LONGEST)
    songs = [i for i in map(flat, found) if i]
    if not songs:
        raise error or Problem('This playlist is empty, or private.')
    return tidy({'title': info.get('title') or item.get('title'), 'art': item.get('art') or songs[0].get('art'), 'shelves': [shelf('', songs)]})


def link(arg):
    """Any address: a song, album, artist or playlist, from anywhere."""
    url = grab.clean(arg['url'])
    parts = urllib.parse.urlsplit(url)
    site, query, path = grab.site_name(url), urllib.parse.parse_qs(parts.query), parts.path.strip('/')
    page = lambda **item: open_item({**arg, 'item': {'source': 'youtube', 'title': '', **item}})
    if site == 'open.spotify.com' or site == 'spotify.link':
        return spotify(url)
    if site in ('music.apple.com', 'itunes.apple.com'):
        return apple(url)
    if site.endswith('deezer.com'):
        return deezer(url)
    if site in ('music.youtube.com', 'youtube.com', 'youtu.be'):
        mixed, video = (query.get('list') or [''])[0], (query.get('v') or [''])[0] or (path.split('/')[-1] if site == 'youtu.be' or path.startswith(('shorts/', 'live/')) else '')
        if mixed and not (video and mixed.startswith('RD')):
            return page(kind='playlist', id=mixed)
        if path.startswith('browse/MPRE'):
            return page(kind='album', id=path[7:])
        if path.startswith(('browse/UC', 'channel/UC')):
            return page(kind='artist', id=path.split('/')[1])
        if path.startswith('browse/VL'):
            return page(kind='playlist', id=path[9:])
        if video:
            try:
                found = things(catalogue(arg).get_watch_playlist(video, limit=1).get('tracks'))
                if found and found[0]['id'] == video:
                    return {'title': found[0]['title'], 'art': found[0].get('art'), 'shelves': [shelf('', found[:1])]}
            except Cancelled:
                raise
            except Exception:
                pass
    info, found = listed(arg, url, LONGEST)
    items = filled(arg, [i for i in (flat(e, page=url) for e in found) if i])
    for i in items:
        i.setdefault('artist', next((w for w in (info.get('artist'), info.get('creator'), info.get('uploader')) if w and '@' not in w), site))
        if '@' in i['artist']:  # some sites give the uploader's address as the name
            i['artist'] = site
        if not i.get('art') and grab.picture_of(info):
            i['art'] = grab.picture_of(info)
    items = once([tidy(i) for i in items])
    if not items:
        raise Problem('No music was found at this link.')
    return tidy({'title': info.get('title') or items[0]['title'], 'detail': '%d songs' % len(items) if len(items) > 1 else None, 'art': items[0].get('art'),
                 'artist': info.get('uploader') if len(items) > 1 else None, 'shelves': [shelf('', items)]})


def spotify(url):
    """The names in a public Spotify playlist or album. The songs themselves are found elsewhere, one by one, when they play."""
    s = grab.session({})
    if grab.site_name(url) == 'spotify.link':
        url = s.get(url, timeout=15).url
    m = re.search(r'/(playlist|album|track|artist)/(\w+)', url)
    if not m:
        raise Problem('That Spotify link isn’t a playlist, album or song.')
    r = s.get('https://open.spotify.com/embed/%s/%s' % m.groups(), timeout=15)
    r.raise_for_status()
    data = re.search(r'<script id="__NEXT_DATA__"[^>]*>(.*?)</script>', r.text, re.S)
    try:
        entity = json.loads(data[1])['props']['pageProps']['state']['data']['entity']
    except (TypeError, KeyError, ValueError):
        raise Problem('Spotify didn’t show this list. It has to be public: in Spotify, open it, tap •••, and choose “Make public”.')
    pictures = (entity.get('coverArt') or {}).get('sources') or (entity.get('visualIdentity') or {}).get('image') or []
    art = pictures[-1]['url'] if pictures else None
    rows, title = entity.get('trackList') or [], entity.get('name') or entity.get('title') or 'Spotify'
    if not rows and m[1] == 'track':
        rows = [{'uri': entity.get('uri'), 'title': title, 'subtitle': names(entity.get('artists')), 'duration': entity.get('duration')}]
    items = [tidy({'kind': 'song', 'source': 'match', 'id': t.get('uri') or '%s %s' % (t['title'], t.get('subtitle')), 'title': t['title'], 'art': art if m[1] != 'playlist' else None,
                   'artist': (t.get('subtitle') or '').replace('\xa0', ' '), 'duration': (t.get('duration') or 0) // 1000}) for t in rows if t.get('title')]
    return imported(title, art, items, 'Spotify')


def imported(title, art, items, place):
    if not items:
        raise Problem('There are no songs in this list.')
    items = once(items)
    return tidy({'title': title, 'art': art, 'detail': '%d songs · from %s' % (len(items), place), 'shelves': [shelf('', items)]})


def apple(url):
    """The names in a shared Apple Music playlist or album, as its page shows them."""
    r = grab.session({}).get(url, timeout=20)
    r.raise_for_status()
    r.encoding = 'utf-8'
    items, seen, title, art = [], set(), None, None

    def text(value):
        return value if isinstance(value, str) else ''

    def picture(value):
        value = value.get('dictionary') or value if isinstance(value, dict) else {}
        address = text(value.get('url'))
        return address.replace('{w}', '600').replace('{h}', '600').replace('{c}', 'bb').replace('{f}', 'jpg') if address.startswith('http') else None

    def walk(node):
        """Finds the songs wherever they are: Apple moves things around in its pages now and then."""
        if isinstance(node, list):
            for one in node:
                walk(one)
        elif isinstance(node, dict):
            who = text(node.get('artistName')) or names([{'name': l.get('title')} for l in node.get('subtitleLinks') or [] if isinstance(l, dict) and l.get('title')])
            about = node.get('contentDescriptor') or {}
            if text(node.get('title')) and who and node.get('duration') and about.get('kind', 'song') in ('song', 'musicVideo'):
                key = str((about.get('identifiers') or {}).get('storeAdamID') or node.get('id') or node['title'] + who)
                if key not in seen:
                    seen.add(key)
                    album = [l.get('title') for l in node.get('tertiaryLinks') or [] if isinstance(l, dict)]
                    items.append(tidy({'kind': 'song', 'source': 'match', 'id': 'apple:' + key, 'title': node['title'], 'artist': who, 'album': album[0] if album else None,
                                       'art': picture(node.get('artwork')), 'duration': int(node['duration'] / 1000)}))
                return
            for one in node.values():
                walk(one)

    for data in re.findall(r'<script[^>]*id="?serialized-server-data"?[^>]*>(.*?)</script>', r.text, re.S):
        try:
            walk(json.loads(data))
        except ValueError:
            pass
    for data in re.findall(r'<script[^>]*type="?application/ld\+json"?[^>]*>(.*?)</script>', r.text, re.S):
        try:
            about = json.loads(data)
        except ValueError:
            continue
        if not isinstance(about, dict):
            continue
        title = title or text(about.get('name'))
        if not items:
            for t in about.get('track') or about.get('tracks') or []:
                t = t.get('audio') or t
                who = names(t.get('byArtist') or about.get('byArtist') or [])
                m = re.match(r'PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?', text(t.get('duration')))
                if text(t.get('name')):
                    items.append(tidy({'kind': 'song', 'source': 'match', 'id': 'apple:' + (text(t.get('url')) or t['name'] + who), 'title': t['name'], 'artist': who,
                                       'duration': sum(int(n or 0) * f for n, f in zip(m.groups(), (3600, 60, 1))) if m else None}))
    meta = lambda name: next((html.unescape(m) for m in re.findall(r'<meta[^>]*property="?og:%s"?[^>]*content="([^"]*)"' % name, r.text)), None)
    art = meta('image')
    title = title or re.sub(r' (by .* )?(on|bei|en|sur) Apple.Music$', '', meta('title') or 'Apple Music')
    if not items:
        raise Problem('Apple didn’t show this list. In the Music app, open the playlist, tap ••• and Share, and paste that link. Or take everything over at once: Library → Transfer → Apple Music.')
    return imported(title, art, items, 'Apple Music')


def deezer(url):
    """Deezer tells everybody what's in a public list."""
    s = grab.session({})
    if not re.search(r'/(playlist|album|track)/\d+', url):
        url = s.get(url, timeout=15).url
    m = re.search(r'/(playlist|album|track)/(\d+)', url)
    if not m:
        raise Problem('That Deezer link isn’t a playlist, album or song.')

    def ask(address, **query):
        check()
        r = s.get('https://api.deezer.com/' + address, params=query, timeout=15).json()
        if r.get('error'):
            raise Problem('Deezer didn’t show this list. It has to be public.')
        return r

    about, rows = ask('/'.join(m.groups())), []
    if m[1] == 'track':
        rows = [about]
    while m[1] != 'track' and len(rows) < 5000:
        more = ask('/'.join(m.groups()) + '/tracks', index=len(rows), limit=500)['data']
        rows += more
        if len(more) < 100:
            break
    art = about.get('picture_big') or about.get('cover_big')
    return imported(about.get('title') or 'Deezer', art, [tidy({'kind': 'song', 'source': 'match', 'id': 'deezer:%s' % t['id'], 'title': t['title'], 'artist': (t.get('artist') or about.get('artist') or {}).get('name'),
                    'album': (t.get('album') or {}).get('title') or (about.get('title') if m[1] == 'album' else None), 'art': (t.get('album') or {}).get('cover_big') or art, 'duration': t.get('duration')}) for t in rows if t.get('title')], 'Deezer')


# MARK: What comes next

def plain(title):
    """A title without the "(Official Video)" kind of decoration."""
    short = re.sub(r'\s*[(\[][^)\]]*\b(official|video|audio|lyrics?|visuali[sz]er|remaster(ed)?|hd|4k|feat|ft|explicit)\b[^)\]]*[)\]]', '', title or '', flags=re.I)
    # Spotify and Apple write it after a dash: "Song 2 - 2012 Remaster".
    short = re.sub(r'\s+[-–]\s+[^-–]*\b(remaster(ed)?|radio edit|(single|album|original) (version|mix)|mono|stereo|bonus track|from ["“].*)(?!\w).*$', '', short, flags=re.I)
    return re.sub(r'\s+(feat|ft)\. .*$', '', short, flags=re.I).strip(' -|') or title


def close(a, b):
    """How alike two texts are, by the words they share."""
    a, b = ({w for w in re.findall(r'\w+', (t or '').lower())} for t in (a, b))
    return len(a & b) / max(1, min(len(a), len(b))) if a and b else 0


# Other recordings of a song. Only right when they were asked for.
OTHER = re.compile(r'\b(live|remix|karaoke|cover|instrumental|acoustic|sped up|slowed|nightcore|8d|tribute|demo|reprise|a cappella|lullaby)\b', re.I)


def alike(found, wanted):
    """How sure it is that a found song is the wanted one. 0 is not at all, 1 is no doubt."""
    a, b = plain(found['title']).lower(), plain(wanted['title']).lower()
    who = close(found.get('artist'), wanted.get('artist')) if wanted.get('artist') else 0.7
    if ' - ' in found['title'] and who < 0.5:  # "Artist - Title", as videos are named
        who, a = max(who, close(found['title'].split(' - ')[0], wanted.get('artist'))), a.split(' - ', 1)[1]
    title = 1 if re.findall(r'\w+', a) == re.findall(r'\w+', b) else 0.9 * close(a, b) * (0.6 + 0.4 * min(len(a), len(b)) / max(len(a), len(b), 1))
    # What's written in brackets, or after a dash, says which recording it is.
    kinds = [{w.lower() for w in OTHER.findall(t + ' ' + (n or ''))} for t, n in ((found['title'], found.get('album')), (wanted['title'], wanted.get('album')))]
    apart = abs(found['duration'] - wanted['duration']) if found.get('duration') and wanted.get('duration') else 6
    return max(0, title * 0.5 + who * 0.4 + 0.1 - 0.25 * len(kinds[0] ^ kinds[1]) - (0 if apart <= 4 else min(apart - 4, 60) / 100))


def candidates(arg, item):
    """What an imported name could stand for, best first, each with how sure it is."""
    wanted = '%s %s' % (item['title'], item.get('artist') or '')
    if item.get('kind') in ('album', 'artist'):
        found = [i for i in things(catalogue(arg).search(wanted, filter=item['kind'] + 's', limit=10)) if i['kind'] == item['kind']][:10]
        return sorted(((alike(i, item) - n / 200, i) for n, i in enumerate(found)), key=lambda p: -p[0])
    try:
        yt = catalogue(arg)
        found = things(yt.search(wanted, filter='songs', limit=10))[:10]
        if not any(alike(i, item) > 0.8 for i in found):
            # Shorter names find more, and some songs only exist as a video.
            short = '%s %s' % (plain(re.split(r' - ', item['title'])[0]), (item.get('artist') or '').split(',')[0])
            if short.strip().lower() != wanted.strip().lower():
                found += things(yt.search(short, filter='songs', limit=10))[:6]
            found += things(yt.search(wanted, filter='videos', limit=10))[:5]
    except Cancelled:
        raise
    except Exception:
        found = [i for i in map(flat, listed(arg, 'ytsearch8:' + wanted, 8)[1]) if i]
    found = list({i['id']: i for i in reversed(found) if i['kind'] in ('song', 'video')}.values())[::-1]
    return sorted(((alike(i, item) - n / 200 - (0.03 if i['kind'] == 'video' else 0), {**i, 'art': i.get('art') or item.get('art')}) for n, i in enumerate(found)), key=lambda p: -p[0])


def find_match(arg, item):
    """The song an imported name stands for: same title and artist, nearly the same length."""
    found = candidates(arg, item)
    if not found:
        raise Problem('“%s” wasn’t found anywhere.' % item['title'])
    return found[0][1]


def matches(arg):
    """arg: items known by name. For each the best song there is, whether that's surely it, and what else it could be."""
    catalogue(arg).base_headers
    errors = []

    def one(item):
        def run():
            try:
                found = candidates(arg, item)
            except Cancelled:
                raise
            except Exception as e:
                errors.append(e)
                return None
            return {'sure': bool(found) and found[0][0] >= 0.72, 'items': [i for _, i in found[:6]]}
        return run

    lists = side_by_side(*map(one, arg['items'][:24]))
    check()
    if errors and not any(lists):
        raise errors[0]
    return {'found': [l or {'sure': False, 'items': [], 'failed': True} for l in lists]}


def following(arg):
    """Songs that go well after this one."""
    item = arg['item']
    if item['source'] == 'soundcloud':
        found = cloud(arg, 'tracks/%s/related' % item['id'], 30)
    else:
        if item['source'] != 'youtube':
            item = find_match(arg, item)
        found = things(catalogue(arg).get_watch_playlist(videoId=item['id'], radio=True, limit=30).get('tracks'))
    return {'items': [i for i in found if i['id'] != item['id']][:40]}


# MARK: Suggestions
# Which songs belong together is known from what millions of people play after each other. What this person
# likes is known only on their phone: Taste.swift picks and orders what comes back from here.

def related(arg):
    """arg: items (songs or artists). For each, what people play along with it, best first."""
    yt, errors = catalogue(arg), []
    yt.base_headers

    def one(item):
        def run():
            try:
                if item['kind'] == 'artist':
                    radio = yt.get_artist(item['id']).get('radioId')
                    return things(yt.get_watch_playlist(playlistId=radio, limit=50).get('tracks')) if radio else []
                if item['source'] == 'soundcloud':
                    return cloud(arg, 'tracks/%s/related' % item['id'], 40)
                real = item if item['source'] == 'youtube' else find_match(arg, item)
                found = things(yt.get_watch_playlist(videoId=real['id'], radio=True, limit=50).get('tracks'))
                return [i for i in found if i['id'] != real['id']]
            except Cancelled:
                raise
            except Exception as e:
                errors.append(e)
                return []
        return run

    lists = side_by_side(*map(one, arg['items'][:24]))
    check()
    if errors and not any(lists):
        raise errors[0]
    return {'lists': lists}


def releases(arg):
    """arg: items (artists). The newest albums and singles of each; the sites only tell the year."""
    yt, year = catalogue(arg), time.gmtime().tm_year
    yt.base_headers

    def one(item):
        def run():
            try:
                key = item['id']
                if not key.startswith('UC'):  # known by name only
                    key = next(i['id'] for i in things(yt.search(item['title'], filter='artists')) if close(i['title'], item['title']) > 0.6)
                page = yt.get_artist(key)
            except Cancelled:
                raise
            except Exception:
                return []
            found = []
            for part in ('singles', 'albums'):
                new = [i for i in things((page.get(part) or {}).get('results')) if re.search(r'\b(%d|%d)\b' % (year, year - 1), i.get('detail', ''))]
                found += [{**i, 'artist': page['name'], 'artistId': key} for i in new[:2]]
            return sorted(found, key=lambda i: str(year) not in i['detail'])[:3]
        return run

    lists = side_by_side(*map(one, arg['items'][:16]))
    # One of each artist first, then their second…
    return {'lists': [[row[n] for row in lists if len(row) > n] for n in range(3)]}


def arrivals(arg):
    """arg: items (artists), each with the ids of the releases that are 'known', or without when nobody looked before.
    Gives for each artist the ids of all recent releases, and the songs of those that weren't known. An artist who's
    new here gives the latest release, so that there's something to start with."""
    yt, (year, month) = catalogue(arg), time.gmtime()[:2]
    yt.base_headers

    def one(item):
        def run():
            try:
                key, known = item['id'], item.get('known')
                if not key.startswith('UC'):  # known by name only
                    key = next(i['id'] for i in things(yt.search(item['title'], filter='artists')) if close(i['title'], item['title']) > 0.6)
                page = yt.get_artist(key)
                recent = [i for part in ('singles', 'albums') for i in things((page.get(part) or {}).get('results')) if re.search(r'\b(%d|%d)\b' % (year, year - 1), i.get('detail', ''))]
                new = [i for i in recent if i['id'] not in known][:4] if known is not None else sorted((i for i in recent if str(year) in i['detail'] or month < 7), key=lambda i: str(year) not in i['detail'])[:1]
                songs = []
                for release in new:
                    songs += [{**s, 'detail': None} for s in album(yt, release['id'])['shelves'][0]['items'][:40 if known is not None else 1]]
                return {'known': [i['id'] for i in recent], 'songs': list(map(tidy, songs))}
            except Cancelled:
                raise
            except Exception:
                return {'songs': []}  # without 'known', so that it's looked at again
        return run

    lists = side_by_side(*map(one, arg['items'][:24]))
    grab.check()
    return {'lists': lists}


KNOWN = ('The Weeknd', 'Taylor Swift', 'Drake', 'Billie Eilish', 'Bad Bunny', 'Arijit Singh', 'Kendrick Lamar', 'Dua Lipa', 'Ed Sheeran', 'Travis Scott', 'BTS', 'Rihanna',
         'Eminem', 'Coldplay', 'Daft Punk', 'SZA', 'A.R. Rahman', 'Arctic Monkeys', 'Adele', 'Metallica', 'Burna Boy', 'Lana Del Rey', 'Queen', 'Karol G', 'Hans Zimmer', 'Linkin Park')


def starters(arg):
    """Well-known artists to begin with: who's popular in this country, and all over the world."""
    yt = catalogue(arg)
    yt.base_headers
    here = []
    try:
        for i in things((yt.get_explore().get('trending') or {}).get('items')):
            name = (i.get('artist') or '').split(', ')[0]
            if name and name not in here and i.get('artistId'):
                here.append(name)
    except Cancelled:
        raise
    except Exception:
        pass

    def one(name):
        def run():
            try:
                return next((i for i in things(yt.search(name, filter='artists')) if close(i['title'], name) > 0.6), None)
            except Cancelled:
                raise
            except Exception:
                return None
        return run

    found = side_by_side(*map(one, dict.fromkeys(here[:10] + list(KNOWN))))
    return {'items': list({i['id']: i for i in found if i}.values())}


def lyrics(arg):
    """Timed lyrics when anybody has them, else plain ones."""
    item, best = arg['item'], None
    title, who, length = plain(item['title']), re.split(r', | & | x ', item.get('artist') or '')[0], item.get('duration') or 0
    if ' - ' in title and item['kind'] == 'video':  # "Artist - Title", as videos are named
        who, title = (p.strip() for p in title.split(' - ', 1))
    s = grab.session({})
    s.headers['User-Agent'] = 'Transformer/1.0'

    def ask(path, **query):
        check()
        try:
            r = s.get('https://lrclib.net/api/' + path, params=tidy(query), timeout=8)
            return r.json() if r.ok else None
        except Exception:
            return None

    found = ask('get', track_name=title, artist_name=who, album_name=item.get('album'), duration=length) if length and item.get('album') else None
    if not (found and found.get('syncedLyrics')):
        rows = [r for r in ask('search', track_name=title, artist_name=who) or [] if not length or abs((r.get('duration') or 0) - length) <= 4]
        rows = [found, *rows] if found else rows
        found = next((r for r in rows if r.get('syncedLyrics')), None) or next((r for r in rows if r.get('plainLyrics')), None)
    if found and found.get('syncedLyrics'):
        lines = [{'time': int(m[1]) * 60 + float(m[2]), 'text': m[3].strip()} for m in re.finditer(r'^\[(\d+):(\d+(?:\.\d+)?)\](.*)$', found['syncedLyrics'], re.M)]
        if lines:
            return {'lines': lines, 'timed': True, 'from': 'LRCLIB'}
    if found and found.get('plainLyrics'):
        best = {'lines': [{'text': t.strip()} for t in found['plainLyrics'].splitlines()], 'timed': False, 'from': 'LRCLIB'}
    if item['source'] == 'youtube':
        try:
            yt = catalogue(arg)
            page = yt.get_watch_playlist(item['id'], limit=1).get('lyrics')
            words = page and yt.get_lyrics(page, timestamps=True)
            if words and words['hasTimestamps']:
                return {'lines': [{'time': w.start_time / 1000, 'text': w.text} for w in words['lyrics']], 'timed': True, 'from': words.get('source') or 'YouTube Music'}
            if words and words['lyrics'] and not best:
                best = {'lines': [{'text': t.strip()} for t in words['lyrics'].splitlines()], 'timed': False, 'from': words.get('source') or 'YouTube Music'}
        except Cancelled:
            raise
        except Exception:
            pass
    return best or {'lines': [], 'timed': False}


# MARK: Playing

def address(item):
    if item['source'] == 'youtube':
        return 'https://www.youtube.com/watch?v=' + item['id']
    return item.get('url') or item['id']


class HeadStart:
    """Reading a song's page takes longer than everything else between a touch and the first sound. So the song that will most likely
    be touched is read while somebody still looks at the list. In the background, one at a time, and nobody hears about it when it fails."""
    SLOT = 15
    FIRST = 3  # songs of a page, while the quick way works. Otherwise one
    MOST = 80  # an hour, so that it doesn't look like a machine
    KEPT = 1200  # seconds. The addresses in it last for hours

    def __init__(self):
        self.lock = threading.Lock()
        self.wanted = self.reading = self.done = self.worker = None  # wanted: items. reading: its address, and done tells when that's over
        self.known = collections.OrderedDict()  # address: (when, info, who)
        self.begun = collections.deque(maxlen=self.MOST)
        self.failed = 0
        self.signed = {}
        self.pause = 0.4  # whoever is still typing or going from page to page doesn't look at this one

    def want(self, items):
        """The first songs of a page. Without one, everything that's needed for reading is at least loaded."""
        songs = [i for i in items if i.get('kind') in ('song', 'video') and i.get('source') == 'youtube']
        with self.lock:
            self.wanted = songs[:1 if ways.line()[0] != 'quick' else self.FIRST] or [{}]
            if self.worker is None:
                self.worker = threading.Thread(target=self.work, name='head start', daemon=True)
                self.worker.start()

    def borrow(self, who):
        """Whoever plays a song is signed in like this. The file is copied, because yt-dlp writes into it."""
        if not who.get('cookies'):
            self.signed = {}
            return
        try:
            target = os.path.join(os.path.dirname(who['cookies']), 'cookies-%d.txt' % self.SLOT)
            if self.reading is None:
                shutil.copyfile(who['cookies'], target)
            self.signed = {**who, 'cookies': target}
        except OSError:
            pass

    def work(self):
        grab._here.slot = self.SLOT
        last = None
        while True:
            with self.lock:
                items = self.wanted
                if not items:
                    self.wanted = self.worker = None
                    return
            if items is not last:
                time.sleep(self.pause)
            with self.lock:
                if items is not self.wanted:
                    continue
                last, item = items, items.pop(0)
                key = item and address(item)
                now = time.time()
                if key and (key in self.known and 0 <= now - self.known[key][0] < self.KEPT or self.failed > 1 and self.begun and 0 <= now - self.begun[-1] < 3600
                            or len(self.begun) == self.MOST and 0 <= now - self.begun[0] < 3600):
                    continue
                if key:
                    self.begun.append(now)
                    self.reading, self.done = key, threading.Event()
            found = None
            try:
                if key:
                    found = read(self.signed, item)
                else:
                    with ytdl({}) as y:
                        y.get_info_extractor('Youtube')
            except BaseException:  # also when the app stops everything
                pass
            if key:
                with self.lock:
                    self.failed = 0 if found else self.failed + 1
                    if found:
                        self.known[key] = (time.time(), *found)
                        while len(self.known) > 8:
                            self.known.popitem(last=False)
                    self.reading = None
                    self.done.set()

    def take(self, key):
        """What's known already, or nothing. Only once: when it doesn't play, it's read anew."""
        with self.lock:
            done = self.done if self.reading == key else None
        while done and not done.wait(0.05):
            check()
        with self.lock:
            when, *found = self.known.pop(key, (0,))
        return tuple(found) if found and 0 <= time.time() - when < self.KEPT else None


head_start = HeadStart()


def first_song(page):
    """Gives the page back, and has its first song read."""
    head_start.want([i for s in page.get('shelves') or [] for i in s['items']])
    return page


def extract(arg, item, anew=False):
    """Everything yt-dlp knows about one song."""
    return not anew and head_start.take(address(item)) or read(arg, item)


class Ways:
    """The ways to a song on YouTube, and which of them works here.

    quick: one small request, without the website and without its scripts. Takes as long as the site needs to answer.
    full: everything yt-dlp does by itself. The website and its scripts are megabytes, so this takes many times as long.
    member: one small request as somebody who's signed in. It needs the site's player, which is kept: see grab.remember_player.
    account: the full way as somebody who's signed in.

    A way that was refused goes to the end of the line for a while, so that the next songs don't wait for the same no."""
    REST = 900  # seconds

    def __init__(self):
        self.refused = {}  # way: when
        self.gave = collections.OrderedDict()  # song: the way its address came

    def line(self, cookies=False, member=False):
        """In the order to try them. Cookies alone, without an account, still help some people."""
        ways = ['quick', 'member', 'account', 'full'] if member else ['quick', 'account', 'full'] if cookies else ['quick', 'full']
        now = time.time()
        return sorted(ways, key=lambda way: 0 <= now - self.refused.get(way, -self.REST) < self.REST)  # the order stays among equals

    def refuse(self, way):
        self.refused[way] = time.time()

    def worked(self, way, key):
        self.refused.pop(way, None)
        self.gave.pop(key, None)
        self.gave[key] = (way, time.time())
        while len(self.gave) > 50:
            self.gave.popitem(last=False)

    def stopped(self, key):
        """The address that came this way played for a moment, or not at all. The next one has to come another way."""
        way, when = self.gave.pop(key, (None, 0))
        if way and 0 <= time.time() - when < 900:  # later it's only that addresses don't last
            self.refuse(way)


ways = Ways()

# One question to YouTube's player, asked the way yt-dlp asks it when there's no JavaScript around.
QUICK = {'player_client': ['visionos'], 'player_skip': ['webpage', 'configs', 'js', 'initial_data'], 'skip': ['hls', 'dash', 'translated_subs']}

MEMBER = {'player_client': ['tv_downgraded'], 'player_skip': ['webpage', 'initial_data'], 'skip': QUICK['skip']}


def look_up(item, who, way=''):
    options = {}
    if way == 'quick':
        number = visitor_number()
        known = {'visitor_data': [number]} if number else {}
        options = {'extractor_args': {'youtube': {**QUICK, **known}, 'youtubetab': {'skip': ['webpage'], **known}}, 'socket_timeout': 8, 'retries': 1, 'extractor_retries': 0}
    elif way == 'member':
        options = {'extractor_args': {'youtube': MEMBER, 'youtubetab': {'skip': ['webpage']}}, 'socket_timeout': 10, 'retries': 1, 'extractor_retries': 0}
    with ytdl(who, format='ba/b', extract_flat=False, **options) as y:
        info = y.sanitize_info(y.extract_info(address(item), download=False))
    if info.get('entries') is not None:
        parts = [e for e in info['entries'] if e]
        info = next((e for e in parts if str(e.get('id')) == item.get('part')), parts[0])
    return info


def visitor_number():
    """The number this phone has as a visitor. Songs are more likely to play with one. The first page of the day brings it, so it's nearly always here."""
    try:
        return catalogue({}).headers.get('X-Goog-Visitor-Id')
    except Cancelled:
        raise
    except Exception:
        return None


def read(arg, item):
    """An account is only used where there's no way without."""
    signed = grab.account(arg, address(item)) if arg.get('cookies') else {}
    if item['source'] == 'youtube':
        return read_youtube(signed, item)
    for attempt, who in enumerate([{}, signed] if signed else [{}, {}]):
        try:
            return look_up(item, who), who
        except Cancelled:
            raise
        except Exception as e:
            again = grab.explain(e)['browser'] if signed else 'unable to extract' in str(e).lower()
            if attempt or not again:
                raise
        check()


def read_youtube(signed, item):
    told = None
    for way in ways.line(bool(signed), is_member(signed)):
        who = signed if way in ('member', 'account') else {}
        try:
            info = look_up(item, who, way)
            ways.worked(way, item['id'])
            return info, who
        except Cancelled:
            raise
        except Exception as e:
            if 'not a bot' in str(e).lower() or '429' in str(e):
                ways.refuse(way)
                if way not in ('member', 'account'):
                    stranger()
            # What the account was told counts more: it's about the song, and not about who's asking.
            if told is None or way in ('member', 'account'):
                told = e
        check()
    raise told


def is_member(who):
    """Whether the cookies are those of somebody who's signed in to YouTube, and not only of a visitor."""
    try:
        with open(who['cookies'], encoding='utf-8') as f:
            names = {part[5] for part in (row.split('\t') for row in f) if len(part) > 6 and part[0].endswith('youtube.com')}
    except (KeyError, OSError, ValueError):
        return False
    return 'LOGIN_INFO' in names and bool(names & {'SAPISID', '__Secure-1PAPISID', '__Secure-3PAPISID'})


def checkup(arg):
    """Tries every way to one song and says how long each took, for whoever wonders why it's slow. arg: item"""
    import yt_dlp.version
    item = arg.get('item') or {}
    if item.get('source') != 'youtube':  # not one of the few that YouTube shows to everybody, whoever asks
        item = {'kind': 'video', 'source': 'youtube', 'id': 'fJ9rUzIMcZQ', 'title': 'Bohemian Rhapsody'}
    signed = grab.account(arg, address(item)) if arg.get('cookies') else {}
    member, steps = is_member(signed), []
    for way in Ways().line(bool(signed), member):
        host.progress(-1, 'Trying “%s”…' % way)
        start, step = time.monotonic(), {'way': way}
        try:
            f = choose(look_up(item, signed if way in ('member', 'account') else {}, way), 'quick')
            step.update(seconds=round(time.monotonic() - start, 1), format=label(f))
            # The beginning, and a piece from further in: some addresses stop working there.
            size = int(f.get('filesize') or 0)
            for name, at in (('begins', 0), ('goes on', 1_500_000)):
                if at and size and at + 65536 > size:
                    break
                begin = time.monotonic()
                with grab.session({}).get(f['url'], headers={**(f.get('http_headers') or {}), 'Range': 'bytes=%d-%d' % (at, at + 65535)}, timeout=10, stream=True) as r:
                    r.raise_for_status()
                    next(r.iter_content(65536), None)
                step[name] = round(time.monotonic() - begin, 1)
        except Cancelled:
            raise
        except Exception as e:
            step.setdefault('seconds', round(time.monotonic() - start, 1))
            # An address says who it was made for, and this may end up in a picture.
            step['error'] = re.sub(r'https?://\S+', '…', re.sub(r'\x1b\[[0-9;]*m', '', str(e))).removeprefix('ERROR: ')[:200]
        steps.append(step)
        check()
    return {'steps': steps, 'title': item.get('title'), 'signed': member, 'engine': yt_dlp.version.__version__}


def codec_of(f):
    codec = str(f.get('acodec') or '').lower()
    if codec in ('', 'none'):
        codec = {'mp3': 'mp3', 'm4a': 'mp4a', 'aac': 'aac', 'flac': 'flac', 'wav': 'pcm', 'aiff': 'pcm', 'opus': 'opus', 'ogg': 'vorbis', 'webm': 'opus'}.get(str(f.get('ext')).lower(), '')
    return codec.split('.')[0]


def label(f):
    codec, rate = codec_of(f), f.get('abr') or (f.get('tbr') if f.get('vcodec') in (None, 'none') else None)
    name = {'mp4a': 'AAC', 'aac': 'AAC', 'opus': 'Opus', 'vorbis': 'Vorbis', 'mp3': 'MP3', 'flac': 'FLAC', 'alac': 'ALAC', 'pcm': 'WAV'}.get(codec, codec.upper())
    lossless = codec in ('flac', 'alac', 'pcm')
    return ' · '.join(filter(None, [name, 'lossless' if lossless else '%d kbps' % round(rate) if rate else None]))


def streamable(f):
    """Whether the phone can play it straight from its address."""
    protocol = f.get('protocol') or ''
    return codec_of(f) in NATIVE and (protocol in ('http', 'https') and f.get('ext') in NATIVE_FILES or protocol.startswith('m3u8'))


def choose(info, quality):
    """The sound to use. original: the best there is. quick: the best that starts at once. small: little data."""
    videos, sounds = grab.split_formats(info)  # yt-dlp lists them from worst to best
    sounds = sounds or [f for f in videos if f.get('acodec') != 'none']
    if not sounds:
        if any(f.get('has_drm') for f in info.get('formats') or []):
            raise Problem('This song is copy-protected (DRM), so it can’t be played here.')
        raise Problem('This link has no sound.')
    top = max((f.get('language_preference') or -1) for f in sounds)
    sounds = [f for f in sounds if (f.get('language_preference') or -1) == top]
    if quality == 'small':
        ready = [f for f in sounds if streamable(f)] or sounds
        enough = [f for f in ready if (f.get('abr') or f.get('tbr') or 0) >= 45] or ready
        return min(enough, key=lambda f: f.get('abr') or f.get('tbr') or 999)
    if quality == 'quick':
        return next((f for f in reversed(sounds) if streamable(f)), sounds[-1])
    if quality == 'aac':
        return next((f for f in reversed(sounds) if codec_of(f) in ('mp4a', 'aac')), sounds[-1])
    best = sounds[-1]
    # Between equals, the one that starts at once.
    same = [f for f in sounds if codec_of(f) == codec_of(best) and abs((f.get('abr') or 0) - (best.get('abr') or 0)) < 1 and streamable(f)]
    return same[-1] if same and not streamable(best) else best


def facts(item, info):
    """What's worth adding to an item once its page was read."""
    live = bool(info.get('is_live'))
    return tidy({**item, 'title': item.get('title') or info.get('title'), 'artist': item.get('artist') or info.get('artist') or info.get('uploader'),
                 'art': item.get('art') or grab.picture_of(info), 'duration': 0 if live else item.get('duration') or int(info.get('duration') or 0)})


def prepare(arg):
    """Gets a song ready to play. arg: item, quality, folder (for what can't be played from its address),
    now (it has to start at once, even if it isn't the very best version), again (what it gave last time stopped playing), whole (fetch it even if it could be), tap (the equalizer is on, which can't reach into HLS streams)."""
    item = arg['item']
    if item['source'] == 'radio':
        return {'url': item['url'], 'headers': {}, 'live': True, 'item': item, 'format': (item.get('detail') or '').rsplit(' · ', 1)[-1]}
    if item['source'] == 'match':
        item = {**find_match(arg, item)}
    if arg.get('again') and item['source'] == 'youtube':
        ways.stopped(item['id'])
    head_start.borrow({k: arg[k] for k in ('cookies', 'agent') if arg.get(k)})
    info, who = extract(arg, item, arg.get('whole') or arg.get('again'))
    f = choose(info, arg.get('quality') or 'original')
    if arg.get('now') and not arg.get('whole') and not streamable(f):
        # Somebody is waiting for the first sound, and this one would have to be here from beginning to end before it plays.
        quick = choose(info, 'quick')
        f = quick if streamable(quick) else f
    result = {'item': facts(item, info), 'format': label(f), 'length': float(info.get('duration') or 0), 'live': bool(info.get('is_live'))}
    whole = arg.get('whole') or arg.get('tap') and str(f.get('protocol')).startswith('m3u8')
    if info.get('is_live') or streamable(f) and not whole:
        headers = {k: v for k, v in (f.get('http_headers') or {}).items() if k.lower() in ('user-agent', 'referer', 'origin')}
        return {**result, 'url': f['url'], 'headers': headers}
    path = fetch(who, info, f['format_id'], arg['folder'], 'song', Meter(1))
    return {**result, 'file': playable(path, codec_of(f))}


class Meter:
    """Progress over one or more parts."""

    def __init__(self, parts):
        self.parts, self.part, self.last = parts, 0, 0
        self.slot = getattr(grab._here, 'slot', 1)

    def __call__(self, d):
        grab._here.slot = self.slot  # as above
        check()
        if d.get('status') != 'downloading' or time.monotonic() - self.last < 0.2:
            return
        self.last = time.monotonic()
        done, total = d.get('downloaded_bytes') or 0, d.get('total_bytes') or d.get('total_bytes_estimate') or 0
        text = '%.1f MB' % (done / 1e6) + (' of %.1f MB' % (total / 1e6) if total else '')
        host.progress((self.part + (min(1, done / total) if total else 0)) / self.parts, text)


def fetch(who, info, format_id, folder, name, meter):
    """Downloads one format exactly as the site has it."""
    os.makedirs(folder, exist_ok=True)
    chosen = ('requested_formats', 'requested_downloads', 'requested_entries', 'url', 'manifest_url', 'format', 'format_id', 'format_note', 'protocol', 'fragments')
    info = {k: v for k, v in info.items() if k not in chosen}
    options = {'format': format_id, 'outtmpl': {'default': os.path.join(folder.replace('%', '%%'), name + '.%(ext)s')}, 'progress_hooks': [meter], 'extract_flat': False, 'overwrites': True}
    with ytdl(who, **options) as y:
        result = y.process_ie_result(json.loads(json.dumps(info)), download=True)
    meter.part += 1
    path = next((d['filepath'] for d in result.get('requested_downloads') or [] if d.get('filepath') and os.path.exists(d['filepath'])), None)
    if not path or not os.path.getsize(path):
        raise Problem('The song came out empty. Try again.')
    return path


def convert(source, target, *options):
    """True when FFmpeg managed it."""
    if host.ffmpeg(['-i', source, '-map', '0:a:0', '-vn', *options, target]) == 0 and os.path.exists(target) and os.path.getsize(target):
        return True
    if os.path.exists(target):
        os.remove(target)
    return False


def playable(path, codec=''):
    """The same sound in a wrapper iPhones understand. Opus goes into Apple's own container, bit for bit."""
    stem, ext = path.rsplit('.', 1)
    if ext.lower() in ('mp3', 'flac', 'wav', 'aiff', 'aif', 'caf') and not (grab.ANDROID and ext.lower() in ('aiff', 'aif', 'caf')):
        return path
    if grab.ANDROID and codec in NATIVE and ext.lower() in NATIVE_FILES:
        return path
    # Fragmented files, as YouTube sends them, make iPhones show twice the length; rewrapping cures that.
    tries = [(stem + '-1.caf', ['-c:a', 'copy'])] if codec == 'opus' else [(stem + '-1.m4a', ['-c:a', 'copy', '-movflags', '+faststart'])]
    tries.append((stem + '-1.flac', ['-c:a', 'flac']))  # other codecs are unpacked without loss
    for target, options in tries:
        if convert(path, target, *options):
            os.remove(path)
            return target
    return path


def local(arg):
    """Makes one of the user's own files playable. arg: path, folder, codec"""
    os.makedirs(arg['folder'], exist_ok=True)
    stem = os.path.join(arg['folder'], 'local')
    if arg.get('codec') == 'opus' and not grab.ANDROID and convert(arg['path'], stem + '.caf', '-c:a', 'copy'):
        return {'file': stem + '.caf'}
    if convert(arg['path'], stem + '.flac', '-c:a', 'flac'):
        return {'file': stem + '.flac'}
    raise Problem('There’s no sound in this file that can be played.')


def watch(arg):
    """The video of a song, as picture and sound addresses. arg: item, small"""
    item = with_video(arg)
    info, _ = extract(arg, item)
    videos, sounds = grab.split_formats(info)
    limit = 480 if arg.get('small') else 1080
    fits = [f for f in videos if grab.shape(f) <= limit] or videos
    direct = [f for f in fits if f.get('protocol') in ('http', 'https') and f.get('ext') in ('mp4', 'mov', 'm4v') and (grab.rank(f.get('vcodec')) == 3 or not f.get('vcodec'))]
    sound = next((f for f in reversed(sounds) if streamable(f) and f.get('protocol') in ('http', 'https')), None)
    streams = [f for f in fits if (f.get('protocol') or '').startswith('m3u8') and grab.rank(f.get('vcodec')) >= 2]
    best = lambda found: max(found, key=lambda f: (grab.shape(f), f.get('acodec') != 'none', f.get('tbr') or 0), default=None)
    apart, joined = best([f for f in direct if f.get('acodec') == 'none']), best([f for f in direct if f.get('acodec') != 'none'])
    headers = lambda f: {k: v for k, v in (f.get('http_headers') or {}).items() if k.lower() in ('user-agent', 'referer', 'origin')}
    result = {'item': facts(item, info), 'length': float(info.get('duration') or 0), 'live': bool(info.get('is_live'))}
    sharp = best(streams)  # the list of all its qualities lets the phone adapt; a single one would have its sound elsewhere
    if sharp and grab.shape(sharp) >= min(limit, 720) and grab.shape(sharp) >= grab.shape(joined or {}):
        return {**result, 'url': sharp.get('manifest_url') or sharp['url'], 'headers': headers(sharp), 'format': 'up to %dp' % grab.shape(sharp)}
    if apart and sound and grab.shape(apart) > (grab.shape(joined) if joined else 0):
        spare = joined or sharp  # in case the two can't be put together
        return tidy({**result, 'url': apart['url'], 'sound': sound['url'], 'headers': headers(apart), 'format': '%dp' % grab.shape(apart),
                     'spare': spare and (spare.get('manifest_url') if spare is sharp else None) or spare and spare['url']})
    if joined and grab.shape(joined) >= grab.shape(sharp or {}):
        return {**result, 'url': joined['url'], 'headers': headers(joined), 'format': '%dp' % grab.shape(joined)}
    if streams:
        return {**result, 'url': sharp.get('manifest_url') or sharp['url'], 'headers': headers(sharp), 'format': 'up to %dp' % grab.shape(sharp)}
    if joined:
        return {**result, 'url': joined['url'], 'headers': headers(joined), 'format': '%dp' % grab.shape(joined)}
    raise Problem('This has no video that can be played here. You can still download it as MP4.')


def with_video(arg):
    """The music video that belongs to a song."""
    item = arg['item']
    if item['source'] == 'match':
        item = find_match(arg, item)
    if item['source'] != 'youtube' or item['kind'] == 'video':
        return item
    twin = item.get('twin')
    if not twin:
        try:
            tracks = catalogue(arg).get_watch_playlist(item['id'], limit=1).get('tracks') or [{}]
            twin = (tracks[0].get('counterpart') or {}).get('videoId')
        except Cancelled:
            raise
        except Exception:
            pass
    if twin:
        return {**item, 'kind': 'video', 'id': twin, 'twin': item['id']}
    return item  # shows the cover as a still picture


# MARK: Keeping

def keep(arg):
    """Saves a song as a file with its name, artist and cover in it.

    arg: item, folder, format (original, mp3, m4a, mp4), height (mp4: 0 = best that plays everywhere, -1 = the largest there is)"""
    item, how, folder = arg['item'], arg.get('format') or 'original', arg['folder']
    if item['source'] == 'radio':
        raise Problem('Live radio can’t be saved.')
    if item['source'] == 'match':
        item = {**find_match(arg, item), 'number': item.get('number')}
    if how == 'mp4':
        item = with_video({**arg, 'item': item})
    host.progress(0, 'Finding “%s”…' % item['title'])
    info, who = extract(arg, item)
    if info.get('is_live'):
        raise Problem('This is live, so it can’t be saved.')
    item = facts(item, info)
    name = grab.safe(' - '.join(filter(None, [item.get('artist'), item['title']]))) or 'Song'
    if arg.get('numbered') and item.get('number'):
        name = '%02d %s' % (item['number'], grab.safe(item['title']))
    if how == 'mp4':
        path, shown = keep_video(arg, who, info, folder)
    else:
        f = choose(info, 'aac' if how == 'm4a' else 'original')
        raw, shown = fetch(who, info, f['format_id'], folder, 'raw', Meter(1)), label(f)
        host.progress(-1, 'Finishing…')
        path, changed = finish(raw, codec_of(f), how, item, folder)
        shown = changed or shown
    target = os.path.join(folder, name.replace('/', '-') + '.' + path.rsplit('.', 1)[-1])
    os.replace(path, target)
    return {'file': target, 'format': shown, 'item': item}


def cover(item, folder):
    """The cover as a JPEG or PNG file, or nothing."""
    if not item.get('art'):
        return None
    url = re.sub(r'=w\d+-h\d+', '=w800-h800', item['art'])
    url = url.replace('-large.', '-t500x500.') if 'sndcdn' in url else url
    for link in dict.fromkeys((url, item['art'])):
        try:
            r = grab.session({}).get(link, timeout=15)
            data = r.content if r.ok else b''
        except Exception:
            continue
        ext = 'jpg' if data[:2] == b'\xff\xd8' else 'png' if data[:4] == b'\x89PNG' else 'webp' if data[8:12] == b'WEBP' else None
        if not ext:
            continue
        path = os.path.join(folder, 'cover.' + ext)
        with open(path, 'wb') as f:
            f.write(data)
        if ext == 'webp':  # music players want JPEG
            better = os.path.join(folder, 'cover.jpg')
            if host.ffmpeg(['-i', path, '-frames:v', '1', '-q:v', '2', '-update', '1', better]) != 0:
                return None
            path = better
        return path
    return None


def tags(item):
    known = {'title': item['title'], 'artist': item.get('artist'), 'album': item.get('album'), 'album_artist': (item.get('artist') or '').split(', ')[0] if item.get('album') else None,
             'track': item.get('number')}
    return [x for k, v in known.items() if v for x in ('-metadata', '%s=%s' % (k, v))]


def finish(raw, codec, how, item, folder):
    """Wraps the sound up as a proper music file. Returns its path, and its format if it had to change."""
    picture, about = cover(item, folder), tags(item)
    kind = {'mp4a': 'm4a', 'aac': 'm4a', 'alac': 'm4a', 'mp3': 'mp3', 'flac': 'flac', 'opus': 'opus', 'vorbis': 'ogg'}.get(codec, raw.rsplit('.', 1)[-1].lower())
    changed, sound = None, ['-c:a', 'copy']
    if how == 'mp3' and kind != 'mp3':
        kind, sound, changed = 'mp3', ['-c:a', 'libmp3lame', '-b:a', '320k'], 'MP3 · 320 kbps'
    elif how == 'm4a' and kind != 'm4a':
        kind, sound, changed = 'm4a', ['-c:a', 'aac', '-b:a', '256k'], 'AAC · 256 kbps'
    target, pictured = os.path.join(folder, 'finished.' + kind), []
    if kind in ('opus', 'ogg'):
        if picture:
            about += ['-metadata', 'METADATA_BLOCK_PICTURE=' + picture_block(picture)]
        extra = []
    elif kind in ('mp3', 'm4a', 'flac'):
        extra = {'mp3': ['-id3v2_version', '3'], 'm4a': ['-movflags', '+faststart'], 'flac': []}[kind]
        if picture:
            pictured = ['-i', picture, '-map', '0:a:0', '-map', '1:v:0', '-c:v', 'copy', '-disposition:v:0', 'attached_pic']
    else:
        return raw, changed  # WAV and the like: the untouched original
    for inside in ([*pictured], ['-map', '0:a:0']) if pictured else (['-map', '0:a:0'],):
        if host.ffmpeg(['-i', raw, *inside, '-map_metadata', '-1', *sound, *about, *extra, target]) == 0 and os.path.getsize(target):
            os.remove(raw)
            return target, changed
    if how in ('mp3', 'm4a') and changed:
        raise Problem('This song couldn’t be turned into %s.' % how.upper())
    return raw, changed


def picture_block(path):
    """How Ogg files carry their cover: a FLAC picture block, as text."""
    with open(path, 'rb') as f:
        data = f.read()
    mime = b'image/png' if data[:4] == b'\x89PNG' else b'image/jpeg'
    return base64.b64encode(struct.pack('>II', 3, len(mime)) + mime + struct.pack('>IIIIII', 0, 0, 0, 0, 0, len(data)) + data).decode()


def keep_video(arg, who, info, folder):
    plan, height = {}, arg.get('height') or 0
    choices = [c for c in (grab.qualities(info, plan) or {'choices': []})['choices'] if c['kind'] == 'video']
    if not choices:
        raise Problem('There’s no video for this one. Save it as MP3 or in its original format instead.')
    if height > 0:
        choices = [c for c in choices if int(c['id'][1:]) <= height] or choices[-1:]
    pick = choices[0] if height < 0 else next((c for c in choices if c.get('friendly')), choices[0])
    ids = [i for i in plan[pick['id']][2] if i]
    meter = Meter(len(ids))
    paths = [fetch(who, info, one, folder, 'raw%d' % n, meter) for n, one in enumerate(ids)]
    host.progress(-1, 'Finishing…')
    return grab.finish(paths, True, folder), pick['label']


# MARK: Bridge

def trouble(e):
    """Why a song didn't work, for people."""
    told = grab.explain(e)
    if told['browser'] and ('signed-in' in told['error'] or 'human' in told['error']):
        why = told['error'].rsplit('\n\n', 1)[-1]
        return {'error': 'This site wants to check you’re human, or only plays this for signed-in people. Sign in once in the browser here, then try again.\n\n' + why, 'browser': True}
    # Signing in brings nothing back that's gone.
    return {'browser': False, 'error': told['error'].replace('This link didn’t work', 'This didn’t work').replace('The link may be wrong, or it was deleted.', 'It may have been deleted.')}


# name -> (slot, function). Calls in one slot wait for each other; a new one can cancel the last.
CALLS = {
    'music-search': (13, lambda arg: first_song(search(arg))), 'music-home': (14, front),  # whoever searches doesn't wait for the front page
    'music-open': (2, opened), 'music-link': (2, link),
    'music-prepare': (3, prepare), 'music-watch': (3, watch), 'music-local': (3, local),
    'music-keep': (4, keep),
    'music-next': (5, following), 'music-lyrics': (5, lyrics),
    'music-suggest': (6, suggest),
    'music-ahead': (7, prepare),  # the song after this one
    'music-stock': (10, prepare),  # songs for later
    'music-follow': (9, related),  # for the queue, which can't wait for the mixes
    'music-match': (11, matches),  # names from other services
    'music-arrivals': (12, arrivals),  # looks for new songs by itself
    'music-checkup': (12, checkup),
    'music-related': (8, related), 'music-releases': (8, releases), 'music-starters': (8, starters),
}


def call(name, arg):
    try:
        return CALLS[name][1](arg)
    except (Cancelled, Problem):
        raise
    except Exception as e:
        return trouble(e)
