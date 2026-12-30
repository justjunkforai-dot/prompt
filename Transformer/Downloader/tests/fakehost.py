"""Stands in for the app's `_transformer` module so the engine can run on any computer."""
import os
import subprocess
import sys
import types

FFMPEG = os.environ.get('FFMPEG', 'ffmpeg')
log, state = [], {'cancel_after': None, 'cancelled': set()}  # the second one: slots that were told to stop
slots = set()  # who reported progress


def progress(slot, fraction, text):
    log.append((fraction, text))
    slots.add(slot)


def cancelled(slot):
    if slot in state['cancelled']:
        return True
    after = state['cancel_after']
    return after is not None and any(after in t for _, t in log)


def js(code):
    r = subprocess.run(['node', '-'], input=code, capture_output=True, text=True)
    if r.returncode:
        raise RuntimeError(r.stderr[-500:])
    return r.stdout


def aes_cbc(data, key, iv):
    p = subprocess.run(['openssl', 'enc', '-d', '-aes-%d-cbc' % (len(key) * 8), '-nopad', '-K', key.hex(), '-iv', iv.hex()], input=data, capture_output=True)
    return p.stdout


def ffmpeg(arguments):
    return subprocess.run([FFMPEG, '-y', *arguments], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode


def install(packages):
    module = types.ModuleType('_transformer')
    module.__dict__.update(progress=progress, cancelled=cancelled, js=js, aes_cbc=aes_cbc, ffmpeg=ffmpeg)
    sys.modules['_transformer'] = module
    sys.path[:0] = [packages, os.path.dirname(os.path.dirname(os.path.abspath(__file__)))]
    # iPhones can't start other programs. Libraries must cope with that.
    real = subprocess.Popen.__init__

    def popen(self, args, *more, **options):
        chain = [f for f in callers() if f != subprocess.__file__]
        if chain and chain[0] != __file__ and any('/yt_dlp/' in f or '/gallery_dl/' in f for f in chain):
            raise OSError(45, 'ios does not support processes.')
        real(self, args, *more, **options)

    subprocess.Popen.__init__ = popen


def callers():
    f = sys._getframe(2)  # skips popen() itself
    while f:
        yield f.f_code.co_filename
        f = f.f_back
