import json
import sqlite3
import tempfile
import threading
import unittest
from pathlib import Path
from http.client import HTTPConnection
from auth import AccountAuth
from server import Store, make_server


class AuthTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.auth=AccountAuth(Path(self.temp.name)/'auth.sqlite3')
        self.password='Only a synthetic test password!'
        self.auth.set_password('test-admin',self.password)

    def tearDown(self):
        self.temp.cleanup()

    def test_hash_session_expiry_logout_and_password_reset(self):
        self.assertEqual(self.auth.login('test-admin','wrong')[0],'invalid')
        self.assertEqual(self.auth.login('someone',self.password)[0],'invalid')
        result,token=self.auth.login('test-admin',self.password)
        self.assertEqual(result,'ok')
        self.assertEqual(self.auth.user(token),'test-admin')
        raw=Path(self.auth.path).read_bytes()
        self.assertNotIn(self.password.encode(),raw)
        self.assertNotIn(token.encode(),raw)
        self.auth.logout(token)
        self.assertIsNone(self.auth.user(token))
        _,token=self.auth.login('test-admin',self.password)
        with self.auth.connect() as db:
            db.execute('UPDATE sessions SET expires=0')
        self.assertIsNone(self.auth.user(token))
        _,token=self.auth.login('test-admin',self.password)
        self.auth.set_password('test-admin','Another test password!')
        self.assertIsNone(self.auth.user(token))

    def test_login_throttle_and_password_validation(self):
        with self.assertRaises(ValueError):
            self.auth.set_password('test-admin','short')
        for _ in range(10):
            self.assertEqual(self.auth.login('test-admin','wrong')[0],'invalid')
        self.assertEqual(self.auth.login('test-admin',self.password)[0],'limited')

    def test_private_password_login_cookie_restore_and_old_key_rejected(self):
        store=Store(Path(self.temp.name)/'telemetry.sqlite3',b'test salt')
        private=make_server(('127.0.0.1',0),store,'old-secret',True,self.auth)
        public=make_server(('127.0.0.1',0),store,'old-secret')
        for server in (private,public):
            threading.Thread(target=server.serve_forever,daemon=True).start()
        def request(server,method,path,body=None,headers=None):
            c=HTTPConnection('127.0.0.1',server.server_port,timeout=5)
            c.request(method,path,body,headers or {})
            r=c.getresponse(); result=(r.status,r.read(),dict(r.getheaders())); c.close()
            return result
        try:
            body=json.dumps(dict(username='test-admin',password=self.password))
            headers={'Content-Type':'application/json'}
            self.assertEqual(request(public,'POST','/auth/login',body,headers)[0],404)
            self.assertEqual(request(private,'GET','/api/report',headers={'Authorization':'Bearer old-secret'})[0],401)
            bad=json.dumps(dict(username='test-admin',password='wrong'))
            self.assertEqual(request(private,'POST','/auth/login',bad,headers)[0],401)
            status,raw,response_headers=request(private,'POST','/auth/login',body,headers)
            self.assertEqual(status,200)
            cookie=response_headers['Set-Cookie']
            self.assertIn('HttpOnly',cookie)
            self.assertIn('SameSite=Strict',cookie)
            headers={'Cookie':cookie.split(';')[0]}
            self.assertEqual(json.loads(request(private,'GET','/auth/session',headers=headers)[1])['username'],'test-admin')
            self.assertEqual(request(private,'GET','/api/report',headers=headers)[0],200)
            self.assertEqual(request(public,'GET','/api/report',headers=headers)[0],404)
            self.assertEqual(request(private,'POST','/auth/logout',headers=headers)[0],200)
            self.assertEqual(request(private,'GET','/api/report',headers=headers)[0],401)
        finally:
            for server in (private,public):
                server.shutdown(); server.server_close()
