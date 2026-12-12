#!/usr/bin/env python3
"""Disposable loopback fixture for native profile upgrade; no real user data."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit
from http.client import HTTPConnection
from threading import Thread
import sys
import unittest

SESSION = 'shiva_upgrade_session=synthetic-v1'


class Fixture(BaseHTTPRequestHandler):
    def reply(self, status, body='', headers=()):
        data = body.encode('utf-8')
        self.send_response(status)
        self.send_header('Content-Type', 'text/html; charset=utf-8')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(len(data)))
        for key, value in headers:
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        target = urlsplit(self.path)
        active = SESSION in [part.strip() for part in self.headers.get('Cookie', '').split(';')]
        if target.path == '/seed-session' and not target.query:
            print('SESSION SEEDED', flush=True)
            self.reply(303, headers=(('Location', '/alpha.html'),
                ('Set-Cookie', SESSION + '; Max-Age=86400; Path=/; HttpOnly; SameSite=Lax')))
            return
        if target.path not in ('/alpha.html', '/beta.html') or target.query not in ('', 'check=1', 'check=2'):
            self.reply(404)
            return
        alpha = target.path == '/alpha.html'
        name = 'Alpha' if alpha else 'Beta'
        body = f'<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><title>SHIVA Upgrade {name}</title><h1>{name} fixture content</h1>'
        body += '<p>Upgrade fixture session active</p>' if active else '<p>Upgrade fixture session missing</p>'
        if target.query and active:
            marker = target.query[-1]
            body += f'<p>Upgrade fixture session check {marker}</p>'
            print('SESSION CHECK PASS ' + name + ' ' + marker, flush=True)
        if alpha:
            if active:
                next_marker = 2 if target.query == 'check=1' else 1
                body += f'<a href="/alpha.html?check={next_marker}">Verify persisted session</a><p></p>'
            else:
                body += '<a href="/seed-session">Establish fixture session</a><p></p>'
            body += '<a href="/beta.html" target="_blank" rel="noopener">Open beta in new tab</a>'
        self.reply(200, body)


class FixtureTest(unittest.TestCase):
    def test_persistent_session_requires_original_cookie(self):
        with ThreadingHTTPServer(('127.0.0.1', 0), Fixture) as server:
            thread = Thread(target=server.serve_forever, daemon=True)
            thread.start()
            connection = HTTPConnection('127.0.0.1', server.server_port, timeout=5)

            def get(path, cookie=None):
                connection.request('GET', path, headers={'Cookie': cookie} if cookie else {})
                response = connection.getresponse()
                return response.status, dict(response.getheaders()), response.read().decode()

            try:
                status, headers, body = get('/alpha.html')
                self.assertEqual(status, 200)
                self.assertIn('Establish fixture session', body)
                self.assertEqual(headers['Cache-Control'], 'no-store')
                self.assertNotIn('Set-Cookie', headers)
                status, headers, _ = get('/seed-session')
                self.assertEqual(status, 303)
                self.assertEqual(headers['Location'], '/alpha.html')
                self.assertIn('Max-Age=86400', headers['Set-Cookie'])
                self.assertIn('HttpOnly', headers['Set-Cookie'])
                for path, marker in (('/alpha.html?check=1', '1'), ('/alpha.html?check=2', '2')):
                    _, headers, body = get(path, SESSION)
                    self.assertIn('Upgrade fixture session check ' + marker, body)
                    self.assertNotIn('Set-Cookie', headers)
                    self.assertNotIn('Establish fixture session', body)
                    _, headers, body = get(path)
                    self.assertIn('Upgrade fixture session missing', body)
                    self.assertNotIn('Upgrade fixture session check ', body)
                    self.assertNotIn('Set-Cookie', headers)
                _, _, body = get('/beta.html', SESSION)
                self.assertIn('Upgrade fixture session active', body)
                _, _, body = get('/beta.html', SESSION + '-invalid')
                self.assertIn('Upgrade fixture session missing', body)
            finally:
                connection.close()
                server.shutdown()
                thread.join(timeout=5)


if __name__ == '__main__':
    if sys.argv[1:] == ['--self-test']:
        unittest.main(argv=[sys.argv[0]])
    elif not sys.argv[1:]:
        with ThreadingHTTPServer(('127.0.0.1', 18080), Fixture) as server:
            server.serve_forever()
    else:
        raise SystemExit('Expected no arguments or --self-test')
