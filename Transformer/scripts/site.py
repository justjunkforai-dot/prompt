"""The little website the tests visit. A name that begins with "slow-" is the same file after a wait."""
import functools
import http.server
import os
import sys
import time


class Site(http.server.SimpleHTTPRequestHandler):
    def translate_path(self, path):
        folder, name = os.path.split(super().translate_path(path))
        if name.startswith('slow-'):
            time.sleep(3)
            name = name[5:]
        return os.path.join(folder, name)


http.server.ThreadingHTTPServer(('127.0.0.1', 8765), functools.partial(Site, directory=sys.argv[1])).serve_forever()
