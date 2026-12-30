#!/usr/bin/env python3
"""Sirve un ejemplo local y silencioso. Solo seis archivos públicos, sin registros."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re

PORT = 18769
ROOT = Path(__file__).resolve().parent / 'ejemplo'
FILES = {
    '/': ('index.html', 'text/html; charset=utf-8'),
    '/lectura': ('lectura.html', 'text/html; charset=utf-8'),
    '/portada.jpg': ('portada.jpg', 'image/jpeg'),
    '/lago.mp4': ('lago.mp4', 'video/mp4'),
    '/es.vtt': ('es.vtt', 'text/vtt; charset=utf-8'),
    '/en.vtt': ('en.vtt', 'text/vtt; charset=utf-8'),
}


class Example(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        if self.headers.get('Host') not in {f'127.0.0.1:{PORT}', f'localhost:{PORT}'}:
            self.send_error(400)
            return
        if self.path not in FILES:
            self.send_error(404)
            return
        name, kind = FILES[self.path]
        body = (ROOT / name).read_bytes()
        offset = None
        if kind == 'video/mp4' and 'Range' in self.headers:
            match = re.fullmatch(r'bytes=(\d{1,12})-(\d{0,12})', self.headers['Range'])
            if match:
                start = int(match[1])
                end = min(int(match[2] or len(body) - 1), len(body) - 1)
            if not match or start > end:
                self.send_response(416)
                self.send_header('Content-Range', f'bytes */{len(body)}')
                self.end_headers()
                return
            offset = f'bytes {start}-{end}/{len(body)}'
            body = body[start:end + 1]
        self.send_response(206 if offset else 200)
        if kind == 'video/mp4':
            self.send_header('Accept-Ranges', 'bytes')
        if offset:
            self.send_header('Content-Range', offset)
        self.send_header('Content-Type', kind)
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        if self.command == 'GET':
            try:
                self.wfile.write(body)
            except ConnectionError:
                pass


if __name__ == '__main__':
    with ThreadingHTTPServer(('127.0.0.1', PORT), Example) as server:
        print(f'Ejemplo sin audio en http://127.0.0.1:{PORT}/ · Ctrl+C para terminar', flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
