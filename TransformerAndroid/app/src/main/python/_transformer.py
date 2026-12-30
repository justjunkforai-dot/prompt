"""The app, as grab.py and music.py see it. On the iPhone this module is written in C."""
from java import jarray, jclass

_host = jclass('com.transformer.anyformat.core.Host')
_text = jclass('java.lang.String')

platform = 'android'


def progress(slot, fraction, text):
    _host.progress(slot, fraction, text)


def cancelled(slot):
    return _host.cancelled(slot)


def aes_cbc(data, key, iv):
    return bytes(_host.aesCbc(data, key, iv))


def js(code):
    return _host.js(code)


def ffmpeg(arguments):
    return _host.ffmpeg(jarray(_text)(arguments))
