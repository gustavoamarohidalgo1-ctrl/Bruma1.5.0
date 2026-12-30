"""El ejemplo del recorrido debe funcionar sin red externa ni herramientas multimedia."""
from http.client import HTTPConnection
from threading import Thread
from unittest import TestCase, main
from unittest.mock import patch
import subprocess

from sonda_local import fixture_ready

from servir_ejemplo import Example, PORT, ROOT, ThreadingHTTPServer


class FixtureProbe(TestCase):
    @patch("sonda_local.time.sleep")
    def test_checks_status_and_content_before_browser_start(self, pause):
        valid = 'HTTP/1.0 200 OK\n\n<title>Pruebas de Bruma</title><a id="another">'
        responses = iter([valid.replace("200","404"), "HTTP/1.0 200 OK\n\nOtra página", valid])

        def adb(*args):
            if args[1]=='getprop':
                return 'ranchu'
            self.assertIn('10.0.2.2 18766', args[1])
            return next(responses)

        self.assertEqual(fixture_ready(adb),3)
        self.assertEqual(pause.call_count,2)

    @patch("sonda_local.time.sleep")
    def test_unreachable_fixture_and_real_device_are_rejected(self, pause):
        def offline(*args):
            if args[1]=='getprop':
                return 'ranchu'
            raise subprocess.CalledProcessError(1, "nc")
        with self.assertRaisesRegex(RuntimeError,"/start"):
            fixture_ready(offline)
        self.assertEqual(pause.call_count,5)
        with self.assertRaises(ValueError):
            fixture_ready(lambda *args: "real")


class LocalExampleChecks(TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(('127.0.0.1', 0), Example)
        cls.thread = Thread(target=cls.server.serve_forever, kwargs={'poll_interval': .02})
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=2)

    def request(self, path, method='GET', **headers):
        client = HTTPConnection(*self.server.server_address, timeout=4)
        try:
            headers.setdefault('Host', f'127.0.0.1:{PORT}')
            client.request(method, path, headers=headers)
            response = client.getresponse()
            return response.status, response.headers, response.read()
        finally:
            client.close()

    def test_local_text_tracks_and_manual_loading(self):
        status, headers, page = self.request('/')
        self.assertEqual(200, status)
        self.assertEqual('no-store', headers['Cache-Control'])
        self.assertNotIn(b'autoplay', page)
        self.assertIn(b'poster="portada.jpg"', page)
        self.assertIn(b"img-src 'self'", page)
        image_status, image_headers, image = self.request('/portada.jpg')
        self.assertEqual((200, 'image/jpeg'), (image_status, image_headers.get_content_type()))
        self.assertTrue(image.startswith(b'\xff\xd8') and image.endswith(b'\xff\xd9'))
        self.assertEqual(2, page.count(b'<track '))
        for lang in ['es', 'en']:
            self.assertIn(f'srclang="{lang}" src="{lang}.vtt"'.encode(), page)
            code, head, text = self.request('/' + lang + '.vtt')
            self.assertEqual(200, code)
            self.assertEqual('text/vtt', head.get_content_type())
            self.assertTrue(text.startswith(b'WEBVTT'))
            self.assertEqual(7, text.decode('utf-8').count('-->'))
            self.assertIn(b'00:00:36.000', text)

    def test_local_reading_is_static_and_links_back_to_movie(self):
        code, head, page = self.request('/lectura')
        self.assertEqual((200, 'text/html', 'no-store'), (code, head.get_content_type(), head['Cache-Control']))
        self.assertIn(b'href="/lectura"', self.request('/')[2])
        self.assertIn(b'<h1>La otra orilla</h1>', page)
        content = page.split(b'<article>')[1].split(b'</article>')[0]
        self.assertEqual(3, content.count(b'<h2>'))
        self.assertIn(b'href="/"', content)
        for tag in (b'<script', b'<video', b'<audio', b'<iframe', b'://'):
            self.assertNotIn(tag, page)

    def test_only_public_sample_files(self):
        self.assertEqual(400, self.request('/', Host='invalid.test')[0])
        for path in ['/index.html', '/otro', '/..', '/listado/']:
            with self.subTest(path=path):
                self.assertEqual(404, self.request(path)[0])

    def test_movie_headers_and_partial_playback(self):
        movie = ROOT / 'lago.mp4'
        size = movie.stat().st_size
        status, headers, data = self.request('/lago.mp4', method='HEAD')
        self.assertEqual((200, str(size), b''), (status, headers['Content-Length'], data))
        self.assertEqual('video/mp4', headers.get_content_type())
        status, headers, part = self.request('/lago.mp4', Range='bytes=0-47')
        self.assertEqual(206, status)
        self.assertEqual(f'bytes 0-47/{size}', headers['Content-Range'])
        self.assertEqual(movie.read_bytes()[:48], part)
        self.assertEqual(416, self.request('/lago.mp4', Range=f'bytes={size}-')[0])


if __name__ == '__main__':
    main()
