"""Bounded admission and auditable issue management; no raw IPs or request bodies."""
import hashlib
import json
import threading
import time
from datetime import datetime, timezone

STATES = ('pending', 'investigating', 'verifying', 'resolved', 'closed')
CATEGORIES = ('crash', 'playback', 'login', 'network', 'focus', 'performance', 'other')
PRIORITIES = ('low', 'normal', 'high', 'urgent')


class AdmissionError(ValueError):
    def __init__(self, reason, retry=60, status=429):
        self.reason, self.retry, self.status = reason, retry, status
        super().__init__(reason)


class WindowGuard:
    def __init__(self, maximum=20000):
        self.maximum, self.values, self.lock = maximum, {}, threading.Lock()

    def allow(self, key, limit, seconds=60):
        now = time.monotonic()
        with self.lock:
            start, count = self.values.get(key, (now, 0))
            if now - start >= seconds:
                start, count = now, 0
            if key not in self.values and len(self.values) >= self.maximum:
                self.values = {k: v for k, v in self.values.items() if now-v[0] < 60}
                if len(self.values) >= self.maximum:
                    return False
            self.values[key] = (start, count+1)
            return count < limit


def initialize(db):
    db.executescript('''
        CREATE TABLE IF NOT EXISTS admission (day TEXT,identity TEXT,channel TEXT,kind TEXT,count INTEGER,
            PRIMARY KEY(day,identity,channel,kind));
        CREATE TABLE IF NOT EXISTS reception (minute TEXT,channel TEXT,reason TEXT,count INTEGER,
            PRIMARY KEY(minute,channel,reason));
        CREATE TABLE IF NOT EXISTS issues (key TEXT PRIMARY KEY,channel TEXT,status TEXT,category TEXT,
            priority TEXT,note TEXT,fix_version TEXT,updated TEXT,revision INTEGER DEFAULT 0);
        CREATE TABLE IF NOT EXISTS issue_history (issue TEXT,at TEXT,actor TEXT,change TEXT);
        CREATE INDEX IF NOT EXISTS issue_history_key ON issue_history(issue,at);
        CREATE TABLE IF NOT EXISTS exclusions (identity TEXT,channel TEXT,event TEXT,reason TEXT,excluded INTEGER,
            PRIMARY KEY(identity,channel));
        CREATE TABLE IF NOT EXISTS error_counts (day TEXT,id TEXT,version TEXT,android INTEGER,brand TEXT,model TEXT,
            channel TEXT,environment TEXT,fingerprint TEXT,code INTEGER,category TEXT,exception TEXT,
            count INTEGER,last_seen TEXT,PRIMARY KEY(day,id,version,android,brand,model,channel,environment,fingerprint));
        CREATE TABLE IF NOT EXISTS error_resumed_counts (day TEXT,id TEXT,version TEXT,android INTEGER,brand TEXT,model TEXT,
            channel TEXT,environment TEXT,fingerprint TEXT,code INTEGER,category TEXT,exception TEXT,
            count INTEGER,last_seen TEXT,PRIMARY KEY(day,id,version,android,brand,model,channel,environment,fingerprint));
    ''')


def reception(db, channel, reason, count=1):
    minute = datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M')
    db.execute('INSERT INTO reception VALUES (?,?,?,?) ON CONFLICT DO UPDATE SET count=count+excluded.count',
               (minute, channel, reason, count))


def quota(db, identity, channel, kind, count=1):
    day = datetime.now(timezone.utc).date().isoformat()
    limit = {'crash': 100, 'playback_error': 1000}.get(kind, 5000)
    if channel in ('beta', 'debug'):
        limit *= 2
    used = db.execute('SELECT count FROM admission WHERE day=? AND identity=? AND channel=? AND kind=?',
                      (day, identity, channel, kind)).fetchone()
    if used and used[0]+count > limit:
        raise AdmissionError('device_daily_quota', 3600)
    db.execute('INSERT INTO admission VALUES (?,?,?,?,?) ON CONFLICT DO UPDATE SET count=count+excluded.count',
               (day, identity, channel, kind, count))


def issue(db, key, channel, category='playback'):
    db.execute('INSERT OR IGNORE INTO issues VALUES (?,?,?,?,?,?,?,?,0)',
               (key, channel, 'pending', category, 'normal', '', '', datetime.now(timezone.utc).isoformat()))
    row = dict(db.execute('SELECT * FROM issues WHERE key=?', (key,)).fetchone())
    row['history'] = [dict(r) for r in db.execute('SELECT at,actor,change FROM issue_history WHERE issue=? ORDER BY rowid DESC LIMIT 30', (key,))]
    return row


def update_issue(db, body, actor):
    if not isinstance(body, dict) or set(body) != {'key', 'revision', 'status', 'category', 'priority', 'note', 'fix_version'}:
        raise ValueError('invalid issue fields')
    if body['status'] not in STATES or body['category'] not in CATEGORIES or body['priority'] not in PRIORITIES:
        raise ValueError('invalid issue state')
    if any(not isinstance(body[k], str) or len(body[k]) > limit for k, limit in [('key', 100), ('note', 2000), ('fix_version', 80)]):
        raise ValueError('invalid issue text')
    old = db.execute('SELECT * FROM issues WHERE key=?', (body['key'],)).fetchone()
    if not old:
        raise ValueError('unknown issue')
    if type(body['revision']) is not int or body['revision'] != old['revision']:
        raise AdmissionError('记录已更新，请刷新后重试', 0, 409)
    if body['status'] == 'closed' and not body['note'].strip():
        raise ValueError('关闭问题时请填写原因')
    change = {k: {'from': old[k], 'to': body[k]} for k in ('status', 'category', 'priority', 'note', 'fix_version') if body[k] != old[k]}
    if not change:
        return issue(db, body['key'], old['channel'])
    at = datetime.now(timezone.utc).isoformat()
    db.execute('UPDATE issues SET status=?,category=?,priority=?,note=?,fix_version=?,updated=?,revision=revision+1 WHERE key=?',
               tuple(body[k] for k in ('status', 'category', 'priority', 'note', 'fix_version')) + (at, body['key']))
    db.execute('INSERT INTO issue_history VALUES (?,?,?,?)', (body['key'], at, actor, json.dumps(change, ensure_ascii=False)))
    db.execute('DELETE FROM issue_history WHERE issue=? AND rowid NOT IN (SELECT rowid FROM issue_history WHERE issue=? ORDER BY rowid DESC LIMIT 30)',(body['key'],body['key']))
    return issue(db, body['key'], old['channel'])


def version_at_least(current, fixed):
    import re
    def numbers(value):
        match = re.fullmatch(r'(\d+(?:\.\d+)*)(?:-(?:beta|debug|benchmark))?', value)
        return tuple(map(int, match[1].split('.'))) if match else None
    a, b = numbers(current), numbers(fixed)
    if a is None or b is None:
        return False
    width = max(len(a), len(b))
    return a+(0,)*(width-len(a)) >= b+(0,)*(width-len(b))
