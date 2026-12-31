"""Runs grab.py and music.py for the Windows app, as a program of its own.

The app (core/Snake.kt) writes one line of JSON for everything it wants, and reads one for everything that happens:
    app    {"call": 7, "name": "look", "argument": "{…}", "slot": 0}    {"stop": 0}    {"reply": 3, "result": "…"} or {"reply": 3, "error": "…"}
    here   {"ready": "3.13.17", "updated": false}    {"answer": 7, "result": "{…}"} or {"answer": 7, "error": "…"}
           {"progress": 0, "part": 0.5, "text": "…"}    {"ask": 3, "what": "js", "code": "…"} or {"ask": 3, "what": "ffmpeg", "arguments": […]}
Every call has a thread of its own. When the app is gone, its end of the line closes, and this ends, too.
"""
import json
import os
import sys
import threading
import traceback
import types

HERE = os.path.dirname(os.path.abspath(__file__))
SLOTS = 16


def own_line():
    """Takes stdin and stdout for itself: whatever a library prints or reads must not get in between."""
    reading, writing = os.fdopen(os.dup(0), 'rb', 1 << 20), os.fdopen(os.dup(1), 'wb', 0)
    nothing = os.open(os.devnull, os.O_RDWR)
    os.dup2(nothing, 0)
    os.dup2(2, 1)
    return reading, writing


def long_paths():
    """Lets this program use paths of more than 260 letters, whatever the computer's settings say. Go's programs do the same."""
    if os.name == 'nt':
        import ctypes
        block = ctypes.windll.ntdll.RtlGetCurrentPeb
        block.restype = ctypes.c_void_p
        ctypes.c_ubyte.from_address(block() + 3).value |= 0x80


def alone(event, arguments):
    """Nothing here starts other programs, as on phones. Libraries cope with that; a console window that flashes up would be worse."""
    if event in ('subprocess.Popen', 'os.system', 'os.startfile', 'os.posix_spawn', 'os.spawn', 'os.exec', 'os.fork'):
        raise OSError(45, 'This app does not start other programs.')


class App:
    """What grab.py knows as `_transformer`."""

    def __init__(self, writing):
        self.writing, self.lock = writing, threading.Lock()
        self.stops, self.asked, self.count = [False] * SLOTS, {}, 0

    def send(self, **message):
        line = json.dumps(message).encode() + b'\n'
        with self.lock:
            self.writing.write(line)

    def progress(self, slot, fraction, text):
        self.send(progress=slot, part=fraction, text=text)

    def cancelled(self, slot):
        return self.stops[slot % SLOTS]

    def ask(self, **question):
        answer = [threading.Event(), {}]
        with self.lock:
            self.count += 1
            number = self.count
            self.asked[number] = answer
        self.send(ask=number, **question)
        answer[0].wait()
        if 'error' in answer[1]:
            raise RuntimeError(answer[1]['error'])
        return answer[1]['result']

    def js(self, code):
        try:
            from py_mini_racer import MiniRacer
            with MiniRacer() as engine:
                # The answer is the value of the last thing said.
                return engine.eval("var __out = []; var console = { log: (...a) => { __out.push(a.join(' ')) } }; console.info = console.warn = console.error = console.debug = () => {};\n"
                                   + code + "\n;__out.join('\\n')", timeout_sec=60, max_memory=1 << 29)
        except Exception as problem:
            # A mistake in the script itself comes again in the app's own engine, with its own words.
            print('The quick JavaScript did not work:', problem, file=sys.stderr, flush=True)
        return self.ask(what='js', code=code)

    def ffmpeg(self, arguments):
        return int(self.ask(what='ffmpeg', arguments=list(arguments)))

    def aes_cbc(self, data, key, iv):
        from Cryptodome.Cipher import AES
        return AES.new(key, AES.MODE_CBC, iv).decrypt(data)


def together():
    """gallery-dl gets to know its hundreds of sites one after the other, while it looks for the right one. Two links at once would trip over each other there, so they go on together."""
    from gallery_dl import extractor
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

    extractor._list_classes = classes


def load(updates):
    """grab.py with the newest packages there are. A broken update must not take the downloader with it."""
    if updates and os.path.isdir(updates):
        known = set(sys.modules)
        sys.path.insert(0, updates)
        try:
            import grab
            import gallery_dl
            import yt_dlp
            return grab, True
        except Exception:
            traceback.print_exc()
            sys.path.remove(updates)
            for name in set(sys.modules) - known:
                del sys.modules[name]
    import grab
    return grab, False


def main():
    reading, writing = own_line()
    app = App(writing)
    module = types.ModuleType('_transformer')
    # The sound and video formats of the Windows app are those of the Android app.
    module.__dict__.update(platform='android', progress=app.progress, cancelled=app.cancelled, js=app.js, ffmpeg=app.ffmpeg, aes_cbc=app.aes_cbc)
    sys.modules['_transformer'] = module
    sys.path[:0] = [os.path.join(HERE, 'packages.zip'), os.path.join(HERE, 'packages')]
    # curl_cffi can't open the list of certificates below a folder with letters from another language, like a user's name. From here on, the path has none.
    os.chdir(HERE)
    os.environ['SSL_CERT_FILE'] = os.path.join('packages', 'certifi', 'cacert.pem')
    try:
        long_paths()
    except Exception:
        traceback.print_exc()
    sys.addaudithook(alone)
    # Page scripts and big pages nest deeply.
    threading.stack_size(16 << 20)
    engine, loaded = [], threading.Event()

    def begin():
        try:
            grab, updated = load(os.environ.get('TRANSFORMER_UPDATES'))
            try:
                together()
            except Exception:
                traceback.print_exc()
            engine.append(grab)
            app.send(ready=sys.version.split()[0], updated=updated)
        except BaseException:
            engine.append(traceback.format_exc())
            print(engine[0], file=sys.stderr, flush=True)
        loaded.set()

    def answer(number, name, argument, slot):
        try:
            # The very first start can take long: a virus scanner looks at every file.
            while not loaded.wait(0.1):
                if app.stops[slot]:
                    return app.send(answer=number, result='{"cancelled": true}')
            if isinstance(engine[0], str):
                return app.send(answer=number, error=engine[0][-1500:])
            app.send(answer=number, result=engine[0].call(name, argument))
        except BaseException:
            app.send(answer=number, error=traceback.format_exc()[-1500:])

    threading.Thread(target=begin, daemon=True).start()
    for line in reading:
        message = json.loads(line)
        if 'call' in message:
            slot = message['slot'] % SLOTS
            app.stops[slot] = False
            threading.Thread(target=answer, args=(message['call'], message['name'], message['argument'], slot), daemon=True).start()
        elif 'stop' in message:
            app.stops[message['stop'] % SLOTS] = True
        elif 'reply' in message:
            event, box = app.asked.pop(message['reply'])
            box.update(message)
            event.set()
    os._exit(0)


main()
