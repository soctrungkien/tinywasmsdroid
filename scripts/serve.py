#!/usr/bin/env python3
"""Serve dist/ locally for testing TinyWasmDroid.

    python scripts/serve.py [port] [folder]

Defaults: port 8080, folder dist beside this script. Binds to 127.0.0.1 only,
because browsers hand out storage and service workers on localhost.
"""
import functools
import http.server
import os
import socketserver
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

TYPES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".webmanifest": "application/manifest+json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".png": "image/png",
    ".wasm": "application/wasm",
    ".pack": "application/octet-stream",
    ".txt": "text/plain; charset=utf-8",
    ".gz": "application/gzip",
}


class Handler(http.server.SimpleHTTPRequestHandler):
    def guess_type(self, path):
        ext = os.path.splitext(path)[1].lower()
        return TYPES.get(ext) or super().guess_type(path)

    def end_headers(self):
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        # Local development should always see the latest build.
        self.send_header("Cache-Control", "no-store")
        super().end_headers()


class Server(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8080
    folder = sys.argv[2] if len(sys.argv) > 2 else os.path.join(ROOT, "dist")
    if not os.path.isdir(folder):
        sys.exit(f"Folder not found: {folder}. Run scripts/build-web.sh first.")
    handler = functools.partial(Handler, directory=folder)
    with Server(("127.0.0.1", port), handler) as httpd:
        print(f"TinyWasmDroid: http://localhost:{port}/  (Ctrl+C to stop)")
        try:
            httpd.serve_forever()
        except KeyboardInterrupt:
            print()


if __name__ == "__main__":
    main()
