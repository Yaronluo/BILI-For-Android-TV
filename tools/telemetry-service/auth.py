"""Single-admin password authentication. CLI never accepts passwords as arguments."""
import argparse
import hashlib
import hmac
import json
import os
import secrets
import sqlite3
import sys
import threading
import time
from pathlib import Path
from contextlib import contextmanager


class AccountAuth:
    def __init__(self, path):
        self.path = str(path)
        self.lock = threading.Lock()
        self.attempts = []
        self.slots = threading.BoundedSemaphore(2)
        with self.connect() as db:
            db.executescript('''CREATE TABLE IF NOT EXISTS account
                (id INTEGER PRIMARY KEY CHECK(id=1), username TEXT, salt BLOB, digest BLOB);
                CREATE TABLE IF NOT EXISTS sessions (digest TEXT PRIMARY KEY, expires REAL);''')
        os.chmod(self.path,0o600)

    @contextmanager
    def connect(self):
        db = sqlite3.connect(self.path,timeout=10)
        try:
            with db:
                yield db
        finally:
            db.close()

    def set_password(self, username, password):
        if not username or len(username) > 64 or len(password) < 8 or len(password) > 256:
            raise ValueError('用户名不能为空，密码需为8至256个字符')
        salt = secrets.token_bytes(16)
        digest = hashlib.scrypt(password.encode(), salt=salt, n=16384, r=8, p=1, dklen=32)
        with self.connect() as db:
            db.execute('INSERT OR REPLACE INTO account VALUES (1,?,?,?)', (username,salt,digest))
            db.execute('DELETE FROM sessions')

    def login(self, username, password):
        with self.lock:
            self.attempts = [t for t in self.attempts if t > time.time()-60]
            if len(self.attempts) >= 10:
                return 'limited', None
            self.attempts.append(time.time())
        if not self.slots.acquire(blocking=False):
            return 'limited', None
        try:
            with self.connect() as db:
                row = db.execute('SELECT username,salt,digest FROM account WHERE id=1').fetchone()
                if not row:
                    return 'unconfigured', None
                actual = hashlib.scrypt(password.encode(), salt=row[1], n=16384, r=8, p=1, dklen=32)
                if not hmac.compare_digest(username.encode(),row[0].encode()) or not hmac.compare_digest(actual,row[2]):
                    return 'invalid', None
                token = secrets.token_urlsafe(32)
                db.execute('DELETE FROM sessions WHERE expires<?',(time.time(),))
                db.execute('INSERT INTO sessions VALUES (?,?)',(self.digest(token),time.time()+8*3600))
                return 'ok', token
        finally:
            self.slots.release()

    @staticmethod
    def digest(token):
        return hashlib.sha256(token.encode()).hexdigest()

    def user(self, token):
        if not token or len(token) > 128:
            return None
        with self.connect() as db:
            row = db.execute('SELECT a.username FROM sessions s CROSS JOIN account a WHERE s.digest=? AND s.expires>?',
                             (self.digest(token),time.time())).fetchone()
            return row[0] if row else None

    def logout(self, token):
        with self.connect() as db:
            db.execute('DELETE FROM sessions WHERE digest=?',(self.digest(token),))


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--database', required=True)
    parser.add_argument('--username', required=True)
    parser.add_argument('--password-stdin', action='store_true', required=True)
    args = parser.parse_args()
    password = json.load(sys.stdin)['password']
    AccountAuth(Path(args.database)).set_password(args.username,password)
    print('管理员密码已设置，旧登录会话已失效。')
