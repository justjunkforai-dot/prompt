"""Speaks the language of TransformerWeb.exe (native/web/main.cpp) with a Chromium that has no window, so that everything above it can be tried out without Windows.

    engine.py version | browse FOLDER | paper FOLDER        CHROMIUM=/path/to/chrome
Pages "inside the app's window" can't be seen, but they do everything else.
"""
import base64
import fcntl
import json
import mimetypes
import os
import re
import subprocess
import sys
import threading
import urllib.parse

DOCUMENT = 'https://document.transformer/'
CHROMIUM = os.environ.get('CHROMIUM', 'chromium')
MEDIA = re.compile(r'\.(m3u8|mpd|mp4|m4v|webm|mov|mp3|m4a)(\?|#|$)|mpegurl|dash\+xml', re.I)
lock = threading.Lock()


def say(**message):
    # In UTF-8 as it is, like the real one: an app that reads it any other way has to notice.
    line = json.dumps(message, ensure_ascii=False).encode() + b'\n'
    with lock:
        while line:
            line = line[os.write(1, line):]


class Chromium:
    def __init__(self, kind, folder):
        here, there = os.pipe(), os.pipe()  # to it, from it
        more = ['--host-resolver-rules=MAP * ~NOTFOUND', '--proxy-server=127.0.0.1:9', '--proxy-bypass-list=<-loopback>'] if kind == 'paper' else ['--autoplay-policy=no-user-gesture-required']

        # Chromium reads from 3 and writes to 4.
        ends = [fcntl.fcntl(end, fcntl.F_DUPFD, 10) for end in (here[0], there[1])]
        self.process = subprocess.Popen(['bash', '-c', 'exec "$@" 3<&%d 4>&%d' % tuple(ends), '-', CHROMIUM, '--headless', '--no-sandbox', '--disable-gpu', '--hide-scrollbars', '--remote-debugging-pipe', '--no-first-run', '--no-default-browser-check',
                                         '--user-data-dir=' + folder, *more], pass_fds=ends, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for end in (here[0], there[1], *ends):
            os.close(end)
        self.out, self.back, self.number, self.waiting, self.heard, self.mine = here[1], os.fdopen(there[0], 'rb', 0), 0, {}, {}, threading.Lock()
        threading.Thread(target=self.listen, daemon=True).start()

    def listen(self):
        rest = b''
        while True:
            part = os.read(self.back.fileno(), 1 << 20)
            if not part:
                break
            rest += part
            *whole, rest = rest.split(b'\0')
            for line in whole:
                message = json.loads(line)
                if 'id' in message:
                    self.waiting.pop(message['id'])(message.get('result'), message.get('error'))
                elif message.get('sessionId') in self.heard:
                    self.heard[message['sessionId']](message['method'], message['params'])
        for view in list(views.values()):
            say(event='gone', view=view.number, all=True)
        os._exit(4)

    def send(self, method, session=None, then=None, **params):
        with self.mine:
            self.number += 1
            self.waiting[self.number] = then or (lambda result, error: None)
            os.write(self.out, json.dumps({'id': self.number, 'method': method, 'params': params, **({'sessionId': session} if session else {})}).encode() + b'\0')

    def ask(self, method, session=None, **params):
        done, box = threading.Event(), []
        self.send(method, session, lambda *answer: (box.extend(answer), done.set()), **params)
        done.wait(60)
        if box[1]:
            raise RuntimeError(box[1]['message'])
        return box[0]


class View:
    def __init__(self, message):
        self.number, self.folder, self.address, self.title, self.failed, self.main, self.shown = message['view'], message.get('folder'), 'about:blank', '', None, None, False
        self.target = engine.ask('Target.createTarget', url='about:blank')['targetId']
        self.session = engine.ask('Target.attachToTarget', targetId=self.target, flatten=True)['sessionId']
        engine.heard[self.session] = lambda *what: threading.Thread(target=self.hear, args=what).start() if what[0] == 'Fetch.requestPaused' else self.hear(*what)
        self.main = self.ask('Page.getFrameTree')['frameTree']['frame']['id']
        self.place(message)
        if message.get('clear'):
            self.ask('Emulation.setDefaultBackgroundColorOverride', color=dict(r=0, g=0, b=0, a=0))
        for name in 'Page', 'Network', 'Runtime':
            self.ask(name + '.enable')
        if kind == 'paper':
            self.ask('Emulation.setScriptExecutionDisabled', value=True)
            self.ask('Fetch.enable', patterns=[{'urlPattern': '*'}])

    def place(self, m):
        self.scale = m.get('scale', getattr(self, 'scale', 1))
        self.ask('Emulation.setDeviceMetricsOverride', width=max(1, round(m['w'] / self.scale)), height=max(1, round(m['h'] / self.scale)), deviceScaleFactor=self.scale, mobile=False)

    def ask(self, method, **params):
        return engine.ask(method, self.session, **params)

    def tell(self):
        def told(history, error):
            if history:
                at, all = history['currentIndex'], history['entries']
                # The first one is the empty page from the beginning.
                first = 1 if all[0]['url'] == 'about:blank' else 0
                say(event='page', view=self.number, address=all[at]['url'], title=all[at]['title'], back=at > first, forward=at < len(all) - 1)
        engine.send('Page.getNavigationHistory', self.session, told)

    def hear(self, what, more):
        if what == 'Fetch.requestPaused':
            address = more['request']['url']
            data = self.file(address)
            if more['resourceType'] == 'Document' and not address.startswith((DOCUMENT, 'data:')):
                # Nobody leads a document somewhere else.
                return engine.send('Fetch.failRequest', self.session, requestId=more['requestId'], errorReason='Aborted')
            if address.startswith('data:'):
                return engine.send('Fetch.continueRequest', self.session, requestId=more['requestId'])
            type = mimetypes.guess_type(address.split('?')[0])[0] or 'application/octet-stream'
            engine.send('Fetch.fulfillRequest', self.session, requestId=more['requestId'], responseCode=403 if data is None else 200, responseHeaders=[{'name': 'Content-Type', 'value': type}], body=base64.b64encode(data or b'').decode())
        elif what == 'Network.requestWillBeSent' and more['type'] == 'Document' and more['frameId'] == self.main:
            self.failed, self.request = None, more['requestId']
            say(event='start', view=self.number, address=more['request']['url'])
        elif what == 'Network.responseReceived':
            answer = more['response']
            if kind == 'browse' and answer['url'].startswith('http') and (MEDIA.search(answer['url'] + ' ' + answer['mimeType']) or answer['mimeType'].startswith(('video/', 'audio/'))):
                say(event='media', view=self.number, address=answer['url'], type=answer['mimeType'])
            if more['requestId'] == getattr(self, 'request', None):
                self.status = answer['status']
        elif what == 'Network.loadingFailed' and more['requestId'] == getattr(self, 'request', None):
            self.failed = {'net::ERR_NAME_NOT_RESOLVED': 13, 'net::ERR_CONNECTION_REFUSED': 12, 'net::ERR_TIMED_OUT': 7, 'net::ERR_INTERNET_DISCONNECTED': 11}.get(more['errorText'], 14 if 'ABORTED' in more['errorText'] else 5 if 'CERT' in more['errorText'] else 16)
        elif what == 'Page.frameNavigated' and 'parentId' not in more['frame']:
            if more['frame']['url'] != 'about:blank':
                say(event='shown', view=self.number)
            self.tell()
        elif what == 'Page.navigatedWithinDocument':
            self.tell()
        elif what == 'Page.domContentEventFired':
            say(event='loaded', view=self.number)
        elif what == 'Page.frameStoppedLoading' and more['frameId'] == self.main:
            self.tell()
            bad = self.failed or (0 if self.folder is None or getattr(self, 'status', 200) == 200 else 9)
            say(event='finish', view=self.number, ok=not bad, problem=bad or 0, status=getattr(self, 'status', 0))

    def file(self, address):
        if not self.folder or not address.startswith(DOCUMENT):
            return None
        path = os.path.realpath(os.path.join(self.folder, urllib.parse.unquote(re.split('[?#]', address[len(DOCUMENT):])[0])))
        return open(path, 'rb').read() if path.startswith(os.path.realpath(self.folder) + os.sep) and os.path.isfile(path) else None

    def do(self, what, m):
        if what == 'go':
            if not m['address'].startswith(DOCUMENT if kind == 'paper' else ('http://', 'https://', 'data:', 'about:blank')):
                return say(event='refused', view=self.number, address=m['address'])
            engine.send('Page.navigate', self.session, url=m['address'])
        elif what in ('back', 'forward'):
            history = self.ask('Page.getNavigationHistory')
            at = history['currentIndex'] + (1 if what == 'forward' else -1)
            if 0 <= at < len(history['entries']):
                engine.send('Page.navigateToHistoryEntry', self.session, entryId=history['entries'][at]['id'])
        elif what == 'place':
            self.place(m)
        elif what == 'reload':
            engine.send('Page.reload', self.session)
        elif what == 'stop':
            engine.send('Page.stopLoading', self.session)
        elif what == 'run':
            answer = self.ask('Runtime.evaluate', expression=m['code'], returnByValue=True)['result']
            return answer.get('value')
        elif what == 'picture':
            return self.ask('Page.captureScreenshot', format=m['kind'], optimizeForSpeed=True, **({'quality': 92} if m['kind'] == 'jpeg' else {}))['data']
        elif what == 'print':
            edge = m['margin']
            data = self.ask('Page.printToPDF', paperWidth=m['w'], paperHeight=m['h'], marginTop=edge, marginBottom=edge, marginLeft=edge, marginRight=edge, printBackground=True)['data']
            open(m['target'], 'wb').write(base64.b64decode(data))
            return True
        elif what == 'cookies':
            return [{'name': c['name'], 'value': c['value'], 'domain': c['domain'], 'path': c['path'], 'expires': 0 if c['session'] else c['expires'], 'secure': c['secure']} for c in self.ask('Network.getAllCookies')['cookies']]
        elif what == 'forget':
            self.ask('Network.clearBrowserCookies')
            return True
        elif what == 'close':
            views.pop(self.number)
            engine.send('Target.closeTarget', targetId=self.target)
            say(event='closed', view=self.number)


def obey(m):
    if m['do'] == 'open':
        views[m['view']] = View(m)
        say(event='ready', view=m['view'])
    elif m.get('view') not in views:
        if 'id' in m:
            say(answer=m['id'], error='The page is gone.')
    else:
        try:
            result = views[m['view']].do(m['do'], m)
            if 'id' in m:
                say(answer=m['id'], result=result)
        except Exception as problem:
            if 'id' in m:
                say(answer=m['id'], error=str(problem))


if not os.path.exists(CHROMIUM):
    say(event='missing')
    sys.exit(3)
if sys.argv[1] == 'version':
    say(event='hello', version=subprocess.run([CHROMIUM, '--version'], capture_output=True, text=True).stdout.split()[-1])
    sys.exit(0)
kind, views = sys.argv[1], {}
engine = Chromium(kind, sys.argv[2])
say(event='hello', version=engine.ask('Browser.getVersion')['product'].split('/')[1])
for line in sys.stdin:
    obey(json.loads(line))
engine.send('Browser.close')
try:
    engine.process.wait(5)
except subprocess.TimeoutExpired:
    engine.process.kill()
os._exit(0)
