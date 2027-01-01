#!/usr/bin/env python3
"""The other half of relay.c: prints its port, and starts the Chromium of this computer for whoever connects."""
import os, re, shutil, socket, subprocess, sys, threading
B = os.environ.get('CHROMIUM') or next(filter(None, map(shutil.which, ['chromium', 'google-chrome-stable', 'google-chrome', 'chromium-browser'])))
def here(p): return re.sub(r'^[A-Za-z]:', '', p).replace('\\', '/')
def serve(c):
    b = b''
    while not b.endswith(b'\0\0'): b += c.recv(1)
    a = [x.decode() for x in b[:-2].split(b'\0')]
    # a path of Wine's drive Z is one of this computer; and here its protection works
    a = [x.split('=', 1)[0] + '=' + here(x.split('=', 1)[1]) if x.startswith('--user-data-dir=') else x for x in a if x != '--no-sandbox']
    print('chrome.exe', ' '.join(a), file=sys.stderr, flush=True)
    r3, w3 = os.pipe(); r4, w4 = os.pipe()
    def low():
        x, y = os.dup(r3), os.dup(w4)
        x, y = (os.dup2(x, 13), os.dup2(y, 14)); os.dup2(x, 3); os.dup2(y, 4)
    p = subprocess.Popen([B] + a, preexec_fn=low, close_fds=True, pass_fds=(3, 4, r3, w4), stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    os.close(r3); os.close(w4)
    def back():
        while True:
            d = os.read(r4, 65536)
            if not d: break
            try: c.sendall(d)
            except OSError: break
        p.wait(); c.close()
    threading.Thread(target=back, daemon=True).start()
    rest = b''
    while True:
        d = c.recv(65536)
        if not d: break
        rest += d
        *m, rest = rest.split(b'\0')
        for x in m:
            if b'DOM.setFileInputFiles' in x: x = re.sub(rb'"[A-Za-z]:((?:[^"\\]|\\.)*)"', lambda k: b'"' + k[1].replace(b'\\\\', b'/') + b'"', x)
            os.write(w3, x + b'\0')
    os.close(w3)
s = socket.create_server(('127.0.0.1', 0)); print(s.getsockname()[1], flush=True)
while True: threading.Thread(target=serve, args=(s.accept()[0],), daemon=True).start()
