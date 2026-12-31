"""BILI telemetry. Public listener ONLY ingests; admin listener is private-network only."""
import csv
import hashlib
import hmac
import io
import ipaddress
import json
import os
import re
import secrets
import shutil
import sqlite3
import threading
import time
from contextlib import closing, contextmanager
from datetime import date, datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from http.client import HTTPConnection, HTTPException
from http.cookies import SimpleCookie
from auth import AccountAuth
from backup import clear_live_presence
from pathlib import Path
from urllib.parse import parse_qs, urlsplit, urlencode
from release_versions import ReleaseVersions, version_key
from http567 import validate as validate_http567
from governance import AdmissionError, WindowGuard, initialize, reception, quota, issue, update_issue, version_at_least

UTC = timezone.utc
MAX_BODY = 65536
CHANNELS = ('production', 'beta', 'debug', 'unknown')
ENVIRONMENTS = ('physical', 'emulator', 'unknown')
ONLINE_WINDOW_SECONDS = 120
INSTALL_RECYCLE_RATIO = 0.9
INSTALL_RECYCLE_BATCH = 20000
ERROR_CATEGORIES = ('network', 'source', 'decoder', 'audio', 'drm', 'other')
TECH_CLASS = r'(?:java|javax|android|androidx|kotlin|kotlinx|okhttp3|okio|com\.bili\.tv)\.[A-Za-z0-9_.$]{1,130}'


def error_category(code):
    return {2:'network',3:'source',4:'decoder',5:'audio',6:'drm'}.get(code // 1000,'other')


def channel_install_limit():
    return max(1000, int(os.environ.get('BILI_CHANNEL_INSTALLS', '100000')))


def install_grace_days():
    return max(1, int(os.environ.get('BILI_INSTALL_GRACE_DAYS', '30')))


def legacy_channel(channel, version=''):
    if channel in CHANNELS:
        return channel
    value = str(version or '').lower()
    if value.endswith('-beta'):
        return 'beta'
    if value.endswith(('-debug', '-benchmark')):
        return 'debug'
    if re.fullmatch(r'\d+(?:\.\d+)+', value):
        return 'production'
    return 'unknown'


def validate_heartbeat(body):
    fields = {'schema','install','channel','environment','version','android','brand','model'}
    if not isinstance(body,dict) or set(body) != fields or type(body['schema']) is not int or body['schema'] != 1:
        raise ValueError('invalid heartbeat')
    if not re.fullmatch(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}',text(body['install'],36)):
        raise ValueError('invalid install')
    if body['channel'] not in ('production','beta','debug') or body['environment'] not in ENVIRONMENTS:
        raise ValueError('invalid dimensions')
    for key in ('version','brand','model'):
        text(body[key])
    integer(body['android'],100)
    return body


def today():
    return datetime.now(UTC).date()


def integer(value, upper):
    if type(value) is not int or not 0 <= value <= upper:
        raise ValueError('invalid counter')
    return value


def text(value, limit=80):
    if not isinstance(value, str) or not 1 <= len(value) <= limit or any(ord(c) < 32 for c in value):
        raise ValueError('invalid text')
    return value


def playback_fingerprint(e):
    # Versioned grouping preserves legacy counts/workflow keys rather than inventing
    # HTTP splits for old counters whose retained samples are incomplete.
    dispatch = {'android.os.Handler', 'android.os.Looper', 'android.os.HandlerThread',
                'java.lang.Thread', 'java.util.concurrent.ThreadPoolExecutor',
                'java.util.concurrent.ThreadPoolExecutor$Worker'}
    methods = list(dict.fromkeys(f.rsplit(':', 1)[0] for f in e['frames']
        if f.split('#', 1)[0] not in dispatch))[:3]
    signature = json.dumps([2, e['code'], e['httpStatus'], e['exception'],
        e.get('evidence', {}).get('timeout', 0), methods], separators=(',', ':'))
    return hashlib.sha256(signature.encode()).hexdigest()


def validate_evidence(e):
    keys = {'build', 'previousState', 'renderer', 'video', 'audio', 'timeout', 'live', 'recovery'}
    if not isinstance(e, dict) or not keys <= set(e) or set(e) - keys - {'http567'}:
        raise ValueError('invalid playback evidence fields')
    if not isinstance(e['build'], str) or not re.fullmatch(r'[0-9a-f]{40}-[0-9a-f]{16}', e['build']):
        raise ValueError('invalid build')
    integer(e['previousState'], 4)
    integer(e['timeout'], 4)
    if e['renderer'] not in ('unknown', 'audio', 'video') or e['video'] not in ('unknown', 'avc', 'hevc', 'av1'):
        raise ValueError('invalid renderer or video')
    if e['audio'] not in ('unknown', 'aac', 'eac3', 'ac3', 'flac', 'opus'):
        raise ValueError('invalid audio')
    if type(e['live']) is not bool or e['recovery'] not in ('resumed', 'unconfirmed'):
        raise ValueError('invalid recovery')
    if 'http567' in e:
        validate_http567(e['http567'])


def validate(body, now=None):
    now = now or today()
    if not isinstance(body, dict) or set(body) != {'schema', 'install', 'events'} or body['schema'] != 1:
        raise ValueError('invalid envelope')
    install = text(body['install'], 36)
    if not re.fullmatch(r'[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}', install):
        raise ValueError('invalid install')
    events = body['events']
    if not isinstance(events, list) or not 1 <= len(events) <= 32:
        raise ValueError('invalid batch')
    normalized = []
    for e in events:
        common = {'id', 'day', 'kind', 'version', 'android', 'brand', 'model', 'channel'}
        if not isinstance(e, dict):
            raise ValueError('invalid event')
        kind = e.get('kind')
        extra = {'attempts', 'failures', 'firstFrames', 'firstFrameMs', 'playingMs', 'bufferMs'} if kind == 'playback' else {'exception', 'fingerprint'} if kind == 'crash' else {
            'occurredAt','playbackId','code','category','exception','frames','httpStatus','elapsedMs','state','playWhenReady','firstFrame'} if kind == 'playback_error' else set()
        optional = {'environment'} | ({'evidence'} if kind == 'playback_error' else set())
        if kind not in ('active', 'playback', 'crash', 'playback_error') or not (common | extra) <= set(e) or set(e) - (common | extra | optional):
            raise ValueError('invalid fields')
        if not re.fullmatch(r'[0-9a-f-]{36}', text(e['id'], 36)):
            raise ValueError('invalid event id')
        day = date.fromisoformat(e['day'])
        if not now - timedelta(days=7) <= day <= now + timedelta(days=1):
            raise ValueError('expired or future event')
        for k in ('version', 'brand', 'model'):
            text(e[k])
        integer(e['android'], 100)
        if e['channel'] not in CHANNELS + ('test',):
            raise ValueError('invalid channel')
        if e.get('environment', 'unknown') not in ENVIRONMENTS:
            raise ValueError('invalid environment')
        if e['channel'] == 'test' and 'environment' in e:
            raise ValueError('legacy channel with new environment')
        if kind == 'playback':
            for k in ('attempts', 'failures', 'firstFrames'):
                integer(e[k], 1)
            for k in ('firstFrameMs', 'playingMs', 'bufferMs'):
                integer(e[k], 7 * 86400000)
            if e['failures'] > e['attempts'] or e['firstFrames'] > e['attempts']:
                raise ValueError('invalid playback totals')
        elif kind == 'playback_error':
            if 'evidence' in e: validate_evidence(e['evidence'])
            if 'http567' in e.get('evidence', {}) and e['httpStatus'] != 567:
                raise ValueError('HTTP567 evidence on unrelated error')
            code = integer(e['code'],1_000_000)
            if e['category'] != error_category(code):
                raise ValueError('invalid category')
            if not re.fullmatch(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}', text(e['playbackId'],36)):
                raise ValueError('invalid playback id')
            occurred = integer(e['occurredAt'], 4_102_444_800_000)
            if datetime.fromtimestamp(occurred / 1000, UTC).date() != day:
                raise ValueError('invalid error time')
            if e['exception'] != 'unknown' and not re.fullmatch(TECH_CLASS,text(e['exception'],160)):
                raise ValueError('invalid exception')
            if not isinstance(e['frames'],list) or len(e['frames']) > 6 or any(
                    not isinstance(frame,str) or len(frame)>240 or not re.fullmatch(TECH_CLASS+r'#[A-Za-z0-9_$<>]{1,80}:(?:-1|[0-9]{1,7})',frame)
                    for frame in e['frames']):
                raise ValueError('invalid technical frames')
            status = integer(e['httpStatus'],599)
            if status and status < 100:
                raise ValueError('invalid http status')
            integer(e['elapsedMs'],7*86400000)
            integer(e['state'],4)
            if type(e['playWhenReady']) is not bool or type(e['firstFrame']) is not bool:
                raise ValueError('invalid playback state')
        elif kind == 'crash':
            if not re.fullmatch(r'[A-Za-z0-9_.$]{1,160}', text(e['exception'], 160)):
                raise ValueError('invalid exception')
            if not re.fullmatch(r'[0-9a-f]{64}', text(e['fingerprint'])):
                raise ValueError('invalid fingerprint')
        normalized.append(dict(e, channel=legacy_channel(e['channel'], e['version']), environment=e.get('environment', 'unknown')))
    return install, normalized


class Store:
    def __init__(self, path, salt, releases=None):
        self.path, self.salt = str(path), salt
        self.releases = releases or ReleaseVersions()
        self.guard = WindowGuard()
        self.rejected_counts, self.rejected_lock, self.rejected_flushed = {}, threading.Lock(), 0
        with self.connect() as db:
            db.executescript('''
                PRAGMA journal_mode=WAL;
                CREATE TABLE IF NOT EXISTS installs (id TEXT PRIMARY KEY, first_day TEXT NOT NULL, channel TEXT NOT NULL);
                CREATE TABLE IF NOT EXISTS receipts (id TEXT NOT NULL, event TEXT NOT NULL, day TEXT NOT NULL, PRIMARY KEY(id,event));
                CREATE TABLE IF NOT EXISTS daily (
                    day TEXT, id TEXT, version TEXT, android INTEGER, brand TEXT, model TEXT, channel TEXT,
                    attempts INTEGER DEFAULT 0, failures INTEGER DEFAULT 0, firstFrames INTEGER DEFAULT 0,
                    firstFrameMs INTEGER DEFAULT 0, playingMs INTEGER DEFAULT 0, bufferMs INTEGER DEFAULT 0,
                    PRIMARY KEY(day,id,version,android,brand,model,channel));
                CREATE INDEX IF NOT EXISTS daily_install ON daily(id,day);
                CREATE TABLE IF NOT EXISTS crashes (day TEXT, id TEXT, version TEXT, android INTEGER, brand TEXT,
                    model TEXT, channel TEXT, exception TEXT, fingerprint TEXT, count INTEGER,
                    PRIMARY KEY(day,id,version,android,brand,model,channel,exception,fingerprint));
                CREATE TABLE IF NOT EXISTS history (day TEXT, channel TEXT, active INTEGER, new INTEGER,
                    attempts INTEGER, failures INTEGER, firstFrames INTEGER, firstFrameMs INTEGER,
                    playingMs INTEGER, bufferMs INTEGER, PRIMARY KEY(day,channel));
            ''')
            columns = {r[1] for r in db.execute('PRAGMA table_info(receipts)')}
            for name, kind in [('received_at', 'TEXT'), ('kind', 'TEXT'), ('version', 'TEXT'),
                               ('android', 'INTEGER'), ('brand', 'TEXT'), ('model', 'TEXT'), ('channel', 'TEXT')]:
                if name not in columns:
                    db.execute(f'ALTER TABLE receipts ADD COLUMN {name} {kind}')
            db.execute('CREATE INDEX IF NOT EXISTS receipt_time ON receipts(received_at)')
            db.execute('CREATE INDEX IF NOT EXISTS receipt_channel ON receipts(channel)')
            self.migrate_dimensions(db)
            db.execute('''CREATE TABLE IF NOT EXISTS presence (
                id TEXT PRIMARY KEY,last_seen REAL NOT NULL,channel TEXT,environment TEXT,
                version TEXT,android INTEGER,brand TEXT,model TEXT)''')
            db.execute('CREATE INDEX IF NOT EXISTS presence_time ON presence(last_seen)')
            db.execute('''CREATE TABLE IF NOT EXISTS playback_errors (
                event TEXT,id TEXT,day TEXT,version TEXT,android INTEGER,brand TEXT,model TEXT,channel TEXT,environment TEXT,
                occurred_at TEXT,received_at TEXT,playback_id TEXT,code INTEGER,category TEXT,exception TEXT,
                frames TEXT,http_status INTEGER,elapsed_ms INTEGER,state INTEGER,play_when_ready INTEGER,first_frame INTEGER,
                fingerprint TEXT,PRIMARY KEY(id,event))''')
            db.execute('CREATE INDEX IF NOT EXISTS playback_error_time ON playback_errors(day,channel,environment)')
            db.execute('CREATE INDEX IF NOT EXISTS playback_error_sample_cap ON playback_errors(id,channel,day,fingerprint)')
            # Keep the original positional INSERT contract intact for a code rollback.
            db.execute('''CREATE TABLE IF NOT EXISTS playback_error_evidence (
                id TEXT,event TEXT,evidence TEXT NOT NULL,PRIMARY KEY(id,event))''')
            db.execute('''CREATE TABLE IF NOT EXISTS error_group_metadata (
                fingerprint TEXT PRIMARY KEY,http_status INTEGER,version INTEGER)''')
            db.execute('PRAGMA user_version=4')
            initialize(db)
            # Existing samples seed counters exactly once. Old counts are never reset.
            db.execute('''INSERT OR IGNORE INTO error_counts
                SELECT day,id,version,android,brand,model,channel,environment,fingerprint,code,category,exception,count(*),max(occurred_at)
                FROM playback_errors GROUP BY day,id,version,android,brand,model,channel,environment,fingerprint''')
            db.execute('''INSERT OR IGNORE INTO error_resumed_counts
                SELECT p.day,p.id,p.version,p.android,p.brand,p.model,p.channel,p.environment,p.fingerprint,p.code,p.category,p.exception,count(*),max(p.occurred_at)
                FROM playback_errors p JOIN playback_error_evidence e ON e.id=p.id AND e.event=p.event
                WHERE e.evidence LIKE '%"recovery": "resumed"%' OR e.evidence LIKE '%"recovery":"resumed"%'
                GROUP BY p.day,p.id,p.version,p.android,p.brand,p.model,p.channel,p.environment,p.fingerprint''')
            # Clean up untouched auto-created pending issues that only ever had recovered transient samples.
            db.execute('''DELETE FROM issues
                WHERE status='pending' AND note='' AND fix_version='' AND category='playback'
                  AND key NOT LIKE '%:crash:%'
                  AND NOT EXISTS (SELECT 1 FROM issue_history h WHERE h.issue=issues.key)
                  AND EXISTS (SELECT 1 FROM error_resumed_counts r WHERE r.channel || ':' || r.fingerprint = issues.key)
                  AND NOT EXISTS (
                      SELECT 1 FROM error_counts c
                      LEFT JOIN error_resumed_counts r
                        ON r.day=c.day AND r.id=c.id AND r.version=c.version AND r.android=c.android
                       AND r.brand=c.brand AND r.model=c.model AND r.channel=c.channel
                       AND r.environment=c.environment AND r.fingerprint=c.fingerprint
                      WHERE c.channel || ':' || c.fingerprint = issues.key
                        AND c.count > coalesce(r.count, 0)
                  )''')

    def migrate_dimensions(self, db):
        db.execute('BEGIN IMMEDIATE')
        db.create_function('legacy_channel', 2, legacy_channel)
        old = 'environment' not in {r[1] for r in db.execute('PRAGMA table_info(daily)')}
        if old:
            db.execute('''CREATE TABLE daily_next (
                day TEXT,id TEXT,version TEXT,android INTEGER,brand TEXT,model TEXT,channel TEXT,environment TEXT,
                attempts INTEGER DEFAULT 0,failures INTEGER DEFAULT 0,firstFrames INTEGER DEFAULT 0,
                firstFrameMs INTEGER DEFAULT 0,playingMs INTEGER DEFAULT 0,bufferMs INTEGER DEFAULT 0,
                PRIMARY KEY(day,id,version,android,brand,model,channel,environment))''')
            db.execute('''INSERT INTO daily_next SELECT day,id,version,android,brand,model,
                legacy_channel(channel,version),'unknown',sum(attempts),sum(failures),sum(firstFrames),
                sum(firstFrameMs),sum(playingMs),sum(bufferMs) FROM daily
                GROUP BY day,id,version,android,brand,model,legacy_channel(channel,version)''')
            db.execute('''CREATE TABLE crashes_next (
                day TEXT,id TEXT,version TEXT,android INTEGER,brand TEXT,model TEXT,channel TEXT,environment TEXT,
                exception TEXT,fingerprint TEXT,count INTEGER,
                PRIMARY KEY(day,id,version,android,brand,model,channel,environment,exception,fingerprint))''')
            db.execute('''INSERT INTO crashes_next SELECT day,id,version,android,brand,model,
                legacy_channel(channel,version),'unknown',exception,fingerprint,sum(count) FROM crashes
                GROUP BY day,id,version,android,brand,model,legacy_channel(channel,version),exception,fingerprint''')
            db.execute('''CREATE TABLE history_next (day TEXT,channel TEXT,environment TEXT,active INTEGER,new INTEGER,
                attempts INTEGER,failures INTEGER,firstFrames INTEGER,firstFrameMs INTEGER,playingMs INTEGER,bufferMs INTEGER,
                PRIMARY KEY(day,channel,environment))''')
            db.execute('''INSERT INTO history_next SELECT day,legacy_channel(channel,''),'unknown',
                sum(active),sum(new),sum(attempts),sum(failures),sum(firstFrames),sum(firstFrameMs),sum(playingMs),sum(bufferMs)
                FROM history GROUP BY day,legacy_channel(channel,'')''')
            for name in ('daily', 'crashes', 'history'):
                db.execute(f'DROP TABLE {name}')
                db.execute(f'ALTER TABLE {name}_next RENAME TO {name}')
            db.execute("ALTER TABLE receipts ADD COLUMN environment TEXT DEFAULT 'unknown'")
            db.execute('UPDATE receipts SET channel=legacy_channel(channel,version) WHERE channel IS NOT NULL')
        db.execute('CREATE INDEX IF NOT EXISTS daily_install ON daily(id,day)')
        columns = {r[1] for r in db.execute('PRAGMA table_info(install_dimensions)')}
        if not columns:
            # Seed the per-dimension index once, from retained detail and the legacy install
            # list. Later starts must not re-add rows that recycling already released.
            db.execute('''CREATE TABLE IF NOT EXISTS install_dimensions (
                id TEXT,channel TEXT,environment TEXT,first_day TEXT,last_day TEXT,
                PRIMARY KEY(id,channel,environment))''')
            db.execute('''INSERT OR IGNORE INTO install_dimensions(id,channel,environment,first_day,last_day)
                SELECT id,channel,environment,min(day),max(day) FROM daily GROUP BY id,channel,environment''')
            db.execute('''INSERT OR IGNORE INTO install_dimensions(id,channel,environment,first_day,last_day)
                SELECT i.id,legacy_channel(i.channel,''),'unknown',i.first_day,i.first_day
                FROM installs i WHERE NOT EXISTS(SELECT 1 FROM install_dimensions d WHERE d.id=i.id)''')
        elif 'last_day' not in columns:
            db.execute('ALTER TABLE install_dimensions ADD COLUMN last_day TEXT')
            db.execute('''UPDATE install_dimensions SET last_day=coalesce((SELECT max(d.day) FROM daily d
                WHERE d.id=install_dimensions.id AND d.channel=install_dimensions.channel
                AND d.environment=install_dimensions.environment),first_day)''')
        db.execute('CREATE INDEX IF NOT EXISTS install_dimensions_recent ON install_dimensions(channel,last_day)')
        db.execute('PRAGMA user_version=2')

    @contextmanager
    def connect(self):
        db = sqlite3.connect(self.path, timeout=15)
        db.row_factory = sqlite3.Row
        db.execute('PRAGMA max_page_count='+str(max(256, int(os.environ.get('BILI_DATABASE_BYTES',str(256*1024**2)))//4096)))
        try:
            with db:
                yield db
        finally:
            db.close()

    def rejected(self, channel, reason, flush=False):
        with self.rejected_lock:
            if reason:
                key=(channel if channel in CHANNELS else 'unknown',reason)
                self.rejected_counts[key]=self.rejected_counts.get(key,0)+1
            if not flush and time.monotonic()-self.rejected_flushed<1:
                return
            pending,self.rejected_counts=self.rejected_counts,{}
            self.rejected_flushed=time.monotonic()
        try:
            with self.connect() as db:
                for (c,r),count in pending.items(): reception(db,c,r,count)
        except sqlite3.Error:
            pass  # Admission must still fail safely if the metrics database is full.

    def ingest(self, body):
        install, events = validate(body)
        if shutil.disk_usage(Path(self.path).parent).free < 128*1024**2:
            raise AdmissionError('capacity',3600,507)
        identity = hmac.new(self.salt, install.encode(), hashlib.sha256).hexdigest()
        with self.connect() as db:
            db.execute('BEGIN IMMEDIATE')
            channel_sizes={c:db.execute('SELECT count(*) FROM receipts WHERE channel=?',(c,)).fetchone()[0] for c in {e['channel'] for e in events}}
            for e in sorted(events, key=lambda x: x['day']):
                if db.execute('SELECT 1 FROM receipts WHERE id=? AND event=?', (identity,e['id'])).fetchone():
                    reception(db,e['channel'],'duplicate')
                    continue
                quota(db,identity,e['channel'],e['kind'])
                if not db.execute('SELECT 1 FROM install_dimensions WHERE id=? AND channel=?',(identity,e['channel'])).fetchone() and db.execute('SELECT count(*) FROM install_dimensions WHERE channel=?',(e['channel'],)).fetchone()[0]>=channel_install_limit():
                    raise AdmissionError('channel_capacity',3600,507)
                dimensions = db.execute('SELECT count(*) FROM daily WHERE id=? AND channel=? AND day=?',
                                        (identity,e['channel'],e['day'])).fetchone()[0]
                known = db.execute('SELECT 1 FROM daily WHERE id=? AND channel=? AND day=? AND version=? AND android=? AND brand=? AND model=? AND environment=?',
                    (identity,e['channel'],e['day'],e['version'],e['android'],e['brand'],e['model'],e['environment'])).fetchone()
                if dimensions >= 8 and not known:
                    raise AdmissionError('dimension_quota',3600)
                # Per-channel row budgets prevent test channels exhausting production storage.
                if channel_sizes[e['channel']] >= int(os.environ.get('BILI_CHANNEL_RECEIPTS','200000')):
                    raise AdmissionError('channel_capacity',3600,507)
                if e['kind'] == 'active' and db.execute('SELECT 1 FROM receipts WHERE id=? AND channel=? AND day=? AND kind=? AND version=? AND environment=?',
                    (identity,e['channel'],e['day'],'active',e['version'],e['environment'])).fetchone():
                    reception(db,e['channel'],'duplicate')
                    continue
                inserted = db.execute('''INSERT OR IGNORE INTO receipts
                    (id,event,day,received_at,kind,version,android,brand,model,channel,environment) VALUES (?,?,?,?,?,?,?,?,?,?,?)''',
                    (identity, e['id'], e['day'], datetime.now(UTC).isoformat(), e['kind'], e['version'],
                     e['android'], e['brand'], e['model'], e['channel'], e['environment'])).rowcount
                if not inserted:
                    continue
                channel_sizes[e['channel']]+=1
                reception(db,e['channel'],'accepted')
                db.execute('INSERT INTO installs VALUES (?,?,?) ON CONFLICT(id) DO UPDATE SET first_day=min(first_day,excluded.first_day)',
                           (identity, e['day'], e['channel']))
                db.execute('''INSERT INTO install_dimensions VALUES (?,?,?,?,?) ON CONFLICT DO UPDATE
                    SET first_day=min(first_day,excluded.first_day),
                        last_day=max(coalesce(last_day,excluded.last_day),excluded.last_day)''',
                    (identity,e['channel'],e['environment'],e['day'],e['day']))
                dims = (e['day'], identity, e['version'], e['android'], e['brand'], e['model'], e['channel'], e['environment'])
                db.execute('INSERT OR IGNORE INTO daily(day,id,version,android,brand,model,channel,environment) VALUES (?,?,?,?,?,?,?,?)', dims)
                if e['kind'] == 'playback':
                    counts = tuple(e[k] for k in ('attempts', 'failures', 'firstFrames', 'firstFrameMs', 'playingMs', 'bufferMs'))
                    db.execute('''UPDATE daily SET attempts=attempts+?,failures=failures+?,firstFrames=firstFrames+?,
                        firstFrameMs=firstFrameMs+?,playingMs=playingMs+?,bufferMs=bufferMs+?
                        WHERE day=? AND id=? AND version=? AND android=? AND brand=? AND model=? AND channel=? AND environment=?''', counts + dims)
                if e['kind'] == 'crash':
                    db.execute('INSERT INTO crashes VALUES (?,?,?,?,?,?,?,?,?,?,1) ON CONFLICT DO UPDATE SET count=count+1',
                               dims + (e['exception'], e['fingerprint']))
                    key=e['channel']+':crash:'+e['fingerprint']
                    case=issue(db,key,e['channel'],'crash')
                    if case['status']=='resolved' and case['fix_version'] and version_at_least(e['version'],case['fix_version']):
                        db.execute("UPDATE issues SET status='pending',updated=?,revision=revision+1 WHERE key=?",(datetime.now(UTC).isoformat(),key))
                        db.execute('INSERT INTO issue_history VALUES (?,?,?,?)',(key,datetime.now(UTC).isoformat(),'system','疑似复发：修复版本或更新版本再次上报'))
                if e['kind'] == 'playback_error':
                    fingerprint = playback_fingerprint(e)
                    db.execute('INSERT OR IGNORE INTO error_group_metadata VALUES (?,?,2)', (fingerprint,e['httpStatus']))
                    occurred = datetime.fromtimestamp(e['occurredAt']/1000,UTC).isoformat()
                    evidence = dict(e.get('evidence', {}))
                    is_resumed = evidence.get('recovery') == 'resumed'
                    db.execute('''INSERT INTO error_counts VALUES (?,?,?,?,?,?,?,?,?,?,?,?,1,?)
                        ON CONFLICT DO UPDATE SET count=count+1,last_seen=max(last_seen,excluded.last_seen)''',
                        dims+(fingerprint,e['code'],e['category'],e['exception'],occurred))
                    if is_resumed:
                        db.execute('''INSERT INTO error_resumed_counts VALUES (?,?,?,?,?,?,?,?,?,?,?,?,1,?)
                            ON CONFLICT DO UPDATE SET count=count+1,last_seen=max(last_seen,excluded.last_seen)''',
                            dims+(fingerprint,e['code'],e['category'],e['exception'],occurred))
                    else:
                        key=e['channel']+':'+fingerprint
                        case=issue(db,key,e['channel'])
                        if case['status']=='resolved' and case['fix_version'] and version_at_least(e['version'],case['fix_version']):
                            db.execute("UPDATE issues SET status='pending',updated=?,revision=revision+1 WHERE key=?",(datetime.now(UTC).isoformat(),key))
                            db.execute('INSERT INTO issue_history VALUES (?,?,?,?)',(key,datetime.now(UTC).isoformat(),'system','疑似复发：修复版本或更新版本再次上报'))
                    if 'http567' in evidence:
                        used = sum('http567' in json.loads(r[0]) for r in db.execute('''SELECT e.evidence
                            FROM playback_error_evidence e JOIN playback_errors p ON p.id=e.id AND p.event=e.event
                            WHERE p.id=? AND p.channel=? AND p.day=?''', (identity, e['channel'], e['day'])))
                        if used >= 3:
                            evidence.pop('http567')
                    if 'http567' not in evidence:
                        if is_resumed:
                            resumed_samples = db.execute('''SELECT count(*) FROM playback_errors p
                                JOIN playback_error_evidence ev ON ev.id=p.id AND ev.event=p.event
                                WHERE p.id=? AND p.channel=? AND p.day=? AND p.fingerprint=?
                                AND (ev.evidence LIKE '%"recovery": "resumed"%' OR ev.evidence LIKE '%"recovery":"resumed"%')''',
                                (identity,e['channel'],e['day'],fingerprint)).fetchone()[0]
                            if resumed_samples >= 2:
                                continue
                        else:
                            effective_samples = db.execute('''SELECT count(*) FROM playback_errors p
                                LEFT JOIN playback_error_evidence ev ON ev.id=p.id AND ev.event=p.event
                                WHERE p.id=? AND p.channel=? AND p.day=? AND p.fingerprint=?
                                AND (ev.evidence IS NULL OR (ev.evidence NOT LIKE '%"recovery": "resumed"%' AND ev.evidence NOT LIKE '%"recovery":"resumed"%'))''',
                                (identity,e['channel'],e['day'],fingerprint)).fetchone()[0]
                            if effective_samples >= 5:
                                continue
                    db.execute('''INSERT INTO playback_errors VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)''',
                        (e['id'],identity,e['day'],e['version'],e['android'],e['brand'],e['model'],e['channel'],e['environment'],
                         datetime.fromtimestamp(e['occurredAt']/1000,UTC).isoformat(),datetime.now(UTC).isoformat(),
                         e['playbackId'],e['code'],e['category'],e['exception'],json.dumps(e['frames']),e['httpStatus'],
                         e['elapsedMs'],e['state'],int(e['playWhenReady']),int(e['firstFrame']),fingerprint))
                    if evidence:
                        db.execute('INSERT INTO playback_error_evidence VALUES (?,?,?)',
                            (identity,e['id'],json.dumps(evidence)))

    def heartbeat(self, body, now=None):
        body = validate_heartbeat(body)
        now = time.time() if now is None else now
        identity = hmac.new(self.salt,body['install'].encode(),hashlib.sha256).hexdigest()
        with self.connect() as db:
            if db.execute('SELECT count(*) FROM presence WHERE channel=?',(body['channel'],)).fetchone()[0]>=10000 and not db.execute('SELECT 1 FROM presence WHERE id=?',(identity,)).fetchone():
                raise AdmissionError('channel_capacity',60,507)
            existing=db.execute('SELECT last_seen FROM presence WHERE id=?',(identity,)).fetchone()
            if existing and 0 <= now-existing[0] < 55:
                return
            db.execute('DELETE FROM presence WHERE last_seen<=? OR last_seen>?',(now-ONLINE_WINDOW_SECONDS,now))
            db.execute('''INSERT OR REPLACE INTO presence VALUES (?,?,?,?,?,?,?,?)''',
                (identity,now,body['channel'],body['environment'],body['version'],body['android'],body['brand'],body['model']))

    def versions(self):
        with self.connect() as db:
            rows = db.execute('SELECT channel,version FROM daily UNION SELECT channel,version FROM presence UNION SELECT channel,version FROM receipts WHERE version IS NOT NULL').fetchall()
        options = {c: sorted({r['version'] for r in rows if r['channel'] == c},
                             key=lambda v: (version_key(v), v), reverse=True) for c in CHANNELS}
        if self.releases.production and self.releases.production not in options['production']:
            options['production'].insert(0, self.releases.production)
        latest = {c: next((v for v in options[c] if version_key(v)), '') for c in CHANNELS}
        # Published releases are authoritative; untrusted or future event versions cannot replace them.
        latest['production'] = self.releases.production
        return options, latest

    def version_query(self, query, latest=None):
        result = dict(query)
        if query.get('version', [''])[0] == 'latest':
            latest = latest or self.versions()[1]
            result['version'] = [latest.get(query.get('channel', ['production'])[0]) or '__latest_unavailable__']
        return result

    def online(self, query, now=None):
        query = self.version_query(query)
        now = time.time() if now is None else now
        channel = query.get('channel',['production'])[0]
        environment = query.get('environment',[''])[0]
        if channel not in CHANNELS or environment and environment not in ENVIRONMENTS:
            raise ValueError('invalid dimensions')
        where, args = "channel=? AND (channel || ':' || id) NOT IN (SELECT channel || ':' || identity FROM exclusions WHERE excluded=1)", [channel]
        for key in ('environment','version','android','brand','model'):
            value=query.get(key,[''])[0]
            if value:
                where += f' AND {key}=?'
                args.append(value)
        with self.connect() as db:
            db.execute('DELETE FROM presence WHERE last_seen<=? OR last_seen>?',(now-ONLINE_WINDOW_SECONDS,now))
            count=db.execute(f'SELECT count(*) FROM presence WHERE {where}',args).fetchone()[0]
        return dict(online=count,asOf=datetime.fromtimestamp(now,UTC).isoformat(),windowSeconds=ONLINE_WINDOW_SECONDS,heartbeatSeconds=60)

    def maintain(self):
        cutoff = (today() - timedelta(days=90)).isoformat()
        with self.connect() as db:
            now=time.time()
            db.execute('DELETE FROM presence WHERE last_seen<=? OR last_seen>?',(now-ONLINE_WINDOW_SECONDS,now))
            # Archive scalar counts before removing linkable daily records. Keep install first-seen for cumulative/new counts.
            db.execute('''INSERT OR REPLACE INTO history SELECT d.day,d.channel,d.environment,count(DISTINCT d.id),
                count(DISTINCT CASE WHEN i.first_day=d.day THEN d.id END),sum(attempts),sum(failures),sum(firstFrames),
                sum(firstFrameMs),sum(playingMs),sum(bufferMs) FROM daily d JOIN installs i ON d.id=i.id
                WHERE d.day<? GROUP BY d.day,d.channel,d.environment''', (cutoff,))
            for table in ('daily', 'crashes', 'receipts', 'playback_errors'):
                db.execute(f'DELETE FROM {table} WHERE day<?', (cutoff,))
            db.execute('DELETE FROM error_counts WHERE day<?',(cutoff,))
            db.execute('DELETE FROM error_resumed_counts WHERE day<?',(cutoff,))
            db.execute('''DELETE FROM playback_error_evidence WHERE NOT EXISTS (
                SELECT 1 FROM playback_errors p WHERE p.id=playback_error_evidence.id AND p.event=playback_error_evidence.event)''')
            db.execute('DELETE FROM error_group_metadata WHERE fingerprint NOT IN (SELECT fingerprint FROM error_counts)')
            db.execute('DELETE FROM admission WHERE day<?',((today()-timedelta(days=2)).isoformat(),))
            db.execute('DELETE FROM reception WHERE minute<?',((datetime.now(UTC)-timedelta(days=7)).isoformat()[:16],))
            db.execute('UPDATE receipts SET received_at=NULL WHERE received_at<?',((datetime.now(UTC)-timedelta(days=7)).isoformat(),))
            db.execute('DELETE FROM history WHERE day<?', ((today() - timedelta(days=400)).isoformat(),))
            self.recycle_installs(db)
            db.execute('PRAGMA incremental_vacuum')

    def recycle_installs(self, db):
        """Release per-device index rows for devices that stopped reporting.

        A channel index fills up with whatever identifiers it is sent, so without this a
        burst of one-off identifiers would permanently reject new devices with 507. Only
        channels already near their limit are touched, and only rows whose last report is
        older than the grace window, oldest first. Cumulative first-seen dates in
        `installs` are never removed, so a returning device is still not counted as new.
        """
        target = int(channel_install_limit() * INSTALL_RECYCLE_RATIO)
        cutoff = (today() - timedelta(days=install_grace_days())).isoformat()
        for channel, total in db.execute('SELECT channel,count(*) FROM install_dimensions GROUP BY channel').fetchall():
            if total <= target:
                continue
            db.execute('''DELETE FROM install_dimensions WHERE rowid IN (SELECT rowid FROM install_dimensions
                WHERE channel=? AND coalesce(last_day,first_day)<? ORDER BY coalesce(last_day,first_day),rowid LIMIT ?)''',
                (channel, cutoff, min(total - target, INSTALL_RECYCLE_BATCH)))

    def report(self, query):
        requested_version = query.get('version', [''])[0]
        version_options, latest_versions = self.versions()
        query = self.version_query(query, latest_versions)
        self.rejected('unknown',None,True)
        end = date.fromisoformat(query.get('end', [today().isoformat()])[0])
        start = date.fromisoformat(query.get('start', [(end - timedelta(days=29)).isoformat()])[0])
        if end < start or (end - start).days > 89 or start < today() - timedelta(days=89) or end > today():
            raise ValueError('请选择最近90天内、开始不晚于结束的日期')
        channel = query.get('channel', ['production'])[0]
        if channel not in CHANNELS:
            raise ValueError('invalid channel')
        where, args = "channel=? AND (channel || ':' || id) NOT IN (SELECT channel || ':' || identity FROM exclusions WHERE excluded=1)", [channel]
        environment = query.get('environment', [''])[0]
        if environment and environment not in ENVIRONMENTS:
            raise ValueError('invalid environment')
        for key in ('version', 'brand', 'model', 'android', 'environment'):
            value = query.get(key, [''])[0]
            if value:
                where += f' AND {key}=?'
                args.append(value)
        with self.connect() as db:
            def rows(sql, params=()):
                return [dict(r) for r in db.execute(sql, params)]
            scoped = f'FROM daily WHERE {where}'
            def active(days):
                return db.execute(f'SELECT count(DISTINCT id) {scoped} AND day BETWEEN ? AND ?', args + [(end - timedelta(days=days-1)).isoformat(), end.isoformat()]).fetchone()[0]
            summary = rows(f'''SELECT coalesce(sum(attempts),0) attempts,coalesce(sum(failures),0) failures,
                coalesce(sum(firstFrames),0) firstFrames,coalesce(sum(firstFrameMs),0) firstFrameMs,
                coalesce(sum(playingMs),0) playingMs,coalesce(sum(bufferMs),0) bufferMs {scoped} AND day BETWEEN ? AND ?''', args + [start.isoformat(), end.isoformat()])[0]
            summary.update(dau=active(1), wau=active(7), mau=active(30),
                           total=db.execute(f'SELECT count(DISTINCT id) {scoped}', args).fetchone()[0]
                           if any(query.get(k, [''])[0] for k in ('version', 'brand', 'model', 'android')) else
                           db.execute("SELECT count(DISTINCT id) FROM install_dimensions WHERE channel=? AND (channel || ':' || id) NOT IN (SELECT channel || ':' || identity FROM exclusions WHERE excluded=1)" +
                               (' AND environment=?' if environment else ''), [channel] + ([environment] if environment else [])).fetchone()[0])
            period_args = args + [str(start), str(end)]
            summary['periodActive'] = db.execute(f'SELECT count(DISTINCT id) {scoped} AND day BETWEEN ? AND ?', period_args).fetchone()[0]
            summary['crashCount'] = db.execute(f'SELECT coalesce(sum(count),0) FROM crashes WHERE {where} AND day BETWEEN ? AND ?', period_args).fetchone()[0]
            span = (end - start).days + 1
            previous_start = start - timedelta(days=span)
            summary['hasComparison'] = previous_start >= today() - timedelta(days=89)
            summary['previousActive'] = db.execute(f'SELECT count(DISTINCT id) {scoped} AND day BETWEEN ? AND ?',
                args + [str(previous_start), str(start - timedelta(days=1))]).fetchone()[0] if summary['hasComparison'] else None
            trend = rows(f'''SELECT day,count(DISTINCT id) active,count(DISTINCT CASE WHEN day=(SELECT first_day FROM installs i WHERE i.id=daily.id) THEN id END) new,
                sum(attempts) attempts,sum(failures) failures {scoped} AND day BETWEEN ? AND ? GROUP BY day ORDER BY day''', args + [start.isoformat(), end.isoformat()])
            groups = {}
            for key in ('version', 'android', 'brand', 'model'):
                groups[key] = rows(f'SELECT {key} name,count(DISTINCT id) count {scoped} AND day BETWEEN ? AND ? GROUP BY {key} ORDER BY count DESC LIMIT 50', args + [start.isoformat(), end.isoformat()])
            crashes = rows(f'''SELECT exception,fingerprint,version,brand,model,sum(count) count,count(DISTINCT id) installs
                FROM crashes WHERE {where} AND day BETWEEN ? AND ? GROUP BY exception,fingerprint,version,brand,model ORDER BY count DESC LIMIT 50''', args + [start.isoformat(), end.isoformat()])
            error_where = f'FROM playback_errors WHERE {where} AND day BETWEEN ? AND ?'
            effective_cte = f'''WITH scoped_errors AS (SELECT * FROM error_counts WHERE {where} AND day BETWEEN ? AND ?),
                scoped_resumed AS (SELECT * FROM error_resumed_counts WHERE {where} AND day BETWEEN ? AND ?),
                effective AS (
                    SELECT c.id,c.version,c.fingerprint,c.code,c.category,c.exception,c.last_seen,
                        max(0, c.count - coalesce(r.count, 0)) effective_count,
                        coalesce(r.count, 0) resumed_count
                    FROM scoped_errors c
                    LEFT JOIN scoped_resumed r
                        ON r.day=c.day AND r.id=c.id AND r.version=c.version AND r.android=c.android
                        AND r.brand=c.brand AND r.model=c.model AND r.channel=c.channel
                        AND r.environment=c.environment AND r.fingerprint=c.fingerprint
                )'''
            error_totals = rows(f'''{effective_cte}
                SELECT coalesce(sum(effective_count),0) count,
                    count(DISTINCT CASE WHEN effective_count>0 THEN id END) installs,
                    coalesce(sum(resumed_count),0) recovered
                FROM effective''', period_args + period_args)[0]
            summary.update(playbackErrorCount=error_totals['count'],playbackErrorInstalls=error_totals['installs'],
                           playbackRecoveredCount=error_totals['recovered'])
            playback_errors = rows(f'''SELECT event,occurred_at,received_at,playback_id,code,category,exception,frames,
                http_status,elapsed_ms,state,play_when_ready,first_frame,fingerprint,version,android,brand,model,environment,
                coalesce((SELECT evidence FROM playback_error_evidence e WHERE e.id=playback_errors.id AND e.event=playback_errors.event),'{{}}') evidence
                {error_where}
                ORDER BY CASE WHEN coalesce((SELECT evidence FROM playback_error_evidence e WHERE e.id=playback_errors.id AND e.event=playback_errors.event),'{{}}') LIKE '%"recovery": "resumed"%'
                    OR coalesce((SELECT evidence FROM playback_error_evidence e WHERE e.id=playback_errors.id AND e.event=playback_errors.event),'{{}}') LIKE '%"recovery":"resumed"%'
                    THEN 1 ELSE 0 END ASC,
                    occurred_at DESC,received_at DESC,event DESC LIMIT 100''',period_args)
            for error in playback_errors:
                error['frames'] = json.loads(error['frames'])
                error['evidence'] = json.loads(error['evidence'])
            # Query sampled diagnostics independently of the most recent 100 ordinary errors.
            diagnostic_scope = f'''WITH samples AS (SELECT *,
                (SELECT evidence FROM playback_error_evidence e WHERE e.id=playback_errors.id AND e.event=playback_errors.event) evidence
                {error_where} AND http_status=567), diagnostics AS (
                SELECT * FROM samples WHERE json_type(evidence,'$.http567')='object')'''
            http567_summary = rows(diagnostic_scope + ' SELECT count(*) samples,count(DISTINCT id) installs FROM diagnostics', period_args)[0]
            http567_groups = rows(diagnostic_scope + ''' SELECT
                json_extract(evidence,'$.http567.failure.cdn') cdn,
                json_extract(evidence,'$.http567.failure.track') track,
                json_extract(evidence,'$.http567.failure.phase') phase,
                json_extract(evidence,'$.http567.failure.protocol') protocol,
                json_extract(evidence,'$.http567.failure.range') range_request,
                json_extract(evidence,'$.http567.outcome') outcome,
                count(*) samples,count(DISTINCT id) installs FROM diagnostics
                GROUP BY cdn,track,phase,protocol,range_request,outcome ORDER BY samples DESC LIMIT 30''', period_args)
            http567_samples = rows(diagnostic_scope + ''' SELECT event,occurred_at,version,brand,model,
                json_extract(evidence,'$.http567') diagnostic FROM diagnostics
                ORDER BY occurred_at DESC,received_at DESC,event DESC LIMIT 50''', period_args)
            for sample in http567_samples:
                sample['diagnostic'] = json.loads(sample['diagnostic'])
            error_groups = rows(f'''{effective_cte}
                SELECT code,category,exception,fingerprint,
                    sum(effective_count) count,
                    count(DISTINCT CASE WHEN effective_count>0 THEN id END) installs,
                    sum(resumed_count) resumedCount,
                    max(last_seen) last_seen
                FROM effective
                GROUP BY code,category,exception,fingerprint
                ORDER BY installs DESC,count DESC,resumedCount DESC,last_seen DESC LIMIT 30''',period_args + period_args)
            version_daily = {r['version']: r for r in rows(f'''SELECT version, count(DISTINCT id) devices,
                coalesce(sum(attempts),0) attempts, coalesce(sum(failures),0) failures,
                coalesce(sum(firstFrames),0) firstFrames, coalesce(sum(firstFrameMs),0) firstFrameMs,
                coalesce(sum(playingMs),0) playingMs, coalesce(sum(bufferMs),0) bufferMs
                {scoped} AND day BETWEEN ? AND ? GROUP BY version''', period_args)}
            version_errors = {r['version']: r for r in rows(f'''{effective_cte}
                SELECT version,
                    coalesce(sum(effective_count),0) effectiveErrors,
                    count(DISTINCT CASE WHEN effective_count>0 THEN id END) errorInstalls,
                    coalesce(sum(resumed_count),0) resumedErrors
                FROM effective GROUP BY version''', period_args + period_args)}
            version_quality = []
            for ver in sorted(set(version_daily) | set(version_errors),
                              key=lambda v: (version_key(v), version_daily.get(v, {}).get('devices', 0), v),
                              reverse=True)[:30]:
                d = version_daily.get(ver, {})
                er = version_errors.get(ver, {})
                version_quality.append(dict(
                    version=ver,
                    devices=d.get('devices', 0),
                    attempts=d.get('attempts', 0),
                    failures=d.get('failures', 0),
                    firstFrames=d.get('firstFrames', 0),
                    firstFrameMs=d.get('firstFrameMs', 0),
                    playingMs=d.get('playingMs', 0),
                    bufferMs=d.get('bufferMs', 0),
                    effectiveErrors=er.get('effectiveErrors', 0),
                    errorInstalls=er.get('errorInstalls', 0),
                    resumedErrors=er.get('resumedErrors', 0),
                ))
            for group in error_groups:
                meta = db.execute('SELECT http_status,version FROM error_group_metadata WHERE fingerprint=?', (group['fingerprint'],)).fetchone()
                group['httpStatus'] = meta[0] if meta else 0
                group['fingerprintVersion'] = meta[1] if meta else 1
                if group['count'] > 0:
                    group['issue']=issue(db,channel+':'+group['fingerprint'],channel)
                else:
                    existing_issue = db.execute('SELECT * FROM issues WHERE key=?', (channel+':'+group['fingerprint'],)).fetchone()
                    if existing_issue:
                        row = dict(existing_issue)
                        row['history'] = [dict(r) for r in db.execute('SELECT at,actor,change FROM issue_history WHERE issue=? ORDER BY rowid DESC LIMIT 30', (row['key'],))]
                        group['issue'] = row
                    else:
                        group['issue'] = None
            for group in crashes:
                group['issue']=issue(db,channel+':crash:'+group['fingerprint'],channel,'crash')
            # Cohorts match filters at first day; return activity is deliberately independent of later app version.
            retention = []
            for offset in (1, 7):
                cohort = f'''SELECT DISTINCT d.id,i.first_day FROM daily d JOIN installs i ON i.id=d.id
                    WHERE d.day=i.first_day AND d.channel=? AND (d.channel || ':' || d.id) NOT IN
                    (SELECT channel || ':' || identity FROM exclusions WHERE excluded=1) {''.join(' AND d.'+k+'=?' for k in ('version','brand','model','android','environment') if query.get(k,[''])[0])} AND d.day BETWEEN ? AND ?'''
                mature_end = min(end, today() - timedelta(days=offset)).isoformat()
                result = rows(f'''WITH cohort AS ({cohort}) SELECT count(*) eligible,
                    coalesce(sum(EXISTS(SELECT 1 FROM daily r WHERE r.id=cohort.id AND r.day=date(cohort.first_day,'+{offset} days'))),0) returned FROM cohort''', args + [start.isoformat(), mature_end])[0]
                retention.append(dict(days=offset, **result))
            options = {key: [r[0] for r in db.execute(f"SELECT DISTINCT {key} FROM daily WHERE channel=? AND (channel || ':' || id) NOT IN (SELECT channel || ':' || identity FROM exclusions WHERE excluded=1) AND day BETWEEN ? AND ? ORDER BY {key} LIMIT 200",
                (channel, str(start), str(end)))] for key in ('version','android','brand','model')}
            options['version'] = version_options[channel]
            channel_counts = {}
            for c in CHANNELS:
                badge_query = dict(query, channel=[c])
                if requested_version == 'latest':
                    badge_query['version'] = [latest_versions[c] or '__latest_unavailable__']
                badge_where = "channel=? AND (channel || ':' || id) NOT IN (SELECT channel || ':' || identity FROM exclusions WHERE excluded=1)"
                badge_args = [c]
                for key in ('version', 'brand', 'model', 'android', 'environment'):
                    if badge_query.get(key, [''])[0]:
                        badge_where += f' AND {key}=?'
                        badge_args.append(badge_query[key][0])
                if any(badge_query.get(k, [''])[0] for k in ('version', 'brand', 'model', 'android')):
                    channel_counts[c] = db.execute(f'SELECT count(DISTINCT id) FROM daily WHERE {badge_where}', badge_args).fetchone()[0]
                else:
                    channel_counts[c] = db.execute("SELECT count(DISTINCT id) FROM install_dimensions WHERE channel=? AND (channel || ':' || id) NOT IN (SELECT channel || ':' || identity FROM exclusions WHERE excluded=1)" +
                        (' AND environment=?' if environment else ''), [c] + ([environment] if environment else [])).fetchone()[0]
            recent = rows(f'''SELECT id private_identity,event,channel,received_at,day,kind,version,android,brand,model,environment FROM receipts
                WHERE {where} AND day BETWEEN ? AND ? AND received_at IS NOT NULL ORDER BY received_at DESC LIMIT 50''', period_args)
            for receipt in recent:
                receipt['device_key']=hashlib.sha256((receipt['channel']+receipt.pop('private_identity')).encode()).hexdigest()[:16]
            last_received = db.execute(f'SELECT max(received_at) FROM receipts WHERE {where}', args).fetchone()[0]
            hourly = rows(f'''SELECT substr(received_at,1,13) hour,count(*) count FROM receipts WHERE {where}
                AND received_at>=? GROUP BY hour ORDER BY hour''', args + [(datetime.now(UTC)-timedelta(hours=24)).isoformat()])
            backups = sorted((Path(self.path).parent/'backups').glob('*.sqlite3'))
            backup = datetime.fromtimestamp(backups[-1].stat().st_mtime, UTC).isoformat() if backups else None
            return dict(start=str(start), end=str(end), channel=channel, environment=environment, summary=summary, trend=trend, groups=groups, crashes=crashes,
                playbackErrors=playback_errors,playbackErrorGroups=error_groups,versionQuality=version_quality,
                http567Summary=http567_summary,http567Groups=http567_groups,http567Samples=http567_samples,
                retention=retention, options=options, recent=recent, hourly=hourly,
                meta=dict(serverTime=datetime.now(UTC).isoformat(), lastReceived=last_received, channelCounts=channel_counts,
                          lastBackup=backup, detailDays=90, summaryDays=400,
                          latestVersion=latest_versions[channel], latestVersions=latest_versions,
                          version=query.get('version', [''])[0], versionMode='latest' if requested_version == 'latest' else 'manual'),
                        governance=dict(reception=rows("SELECT channel,reason,sum(count) count FROM reception WHERE channel IN (?,'unknown') AND minute>=? GROUP BY channel,reason",
                            (channel,(datetime.now(UTC)-timedelta(hours=24)).isoformat()[:16])),
                            exclusions=rows('SELECT event,reason FROM exclusions WHERE channel=? AND excluded=1 LIMIT 100',(channel,))))


class LimitedServer(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 32
    def handle_error(self, request, client_address):
        print('Request failed; no request content recorded', flush=True)

    def __init__(self, address, handler):
        self.slots = threading.BoundedSemaphore(24)
        super().__init__(address, handler)

    def process_request(self, request, client_address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except Exception:
            self.slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.slots.release()


def handler(store, admin_token, admin=False, auth=None):
    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(10)

        def log_message(self, *args):
            pass  # Never persist request IP, headers or body.

        def session_token(self):
            try:
                cookies = SimpleCookie(self.headers.get('Cookie', ''))
                return cookies['bili_session'].value if 'bili_session' in cookies else ''
            except Exception:
                return ''

        def source_key(self):
            address=self.client_address[0]
            # Tunnel identity is trusted only behind the explicitly configured loopback listener.
            if os.environ.get('BILI_TRUST_TUNNEL')=='1' and ipaddress.ip_address(address).is_loopback:
                try: address=str(ipaddress.ip_address(self.headers.get('CF-Connecting-IP','')))
                except ValueError: pass
            return hmac.new(store.salt,address.encode(),hashlib.sha256).hexdigest()

        def authorized(self):
            if auth:
                return auth.user(self.session_token()) is not None
            return hmac.compare_digest(self.headers.get('Authorization', '').encode(), ('Bearer ' + admin_token).encode())

        def auth_reply(self, status, data, cookie=None):
            raw = json.dumps(data,ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header('Content-Type','application/json; charset=utf-8')
            self.send_header('Content-Length',str(len(raw)))
            self.send_header('Cache-Control','no-store')
            if cookie:
                self.send_header('Set-Cookie',cookie)
            self.end_headers()
            self.wfile.write(raw)

        def reply(self, status, data, mime='application/json; charset=utf-8'):
            raw = data if isinstance(data, bytes) else json.dumps(data, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header('Content-Type', mime)
            self.send_header('Content-Length', str(len(raw)))
            self.send_header('Cache-Control', 'no-store')
            if status in (429,503,507):
                self.send_header('Retry-After',str(data.get('retryAfter',60) if isinstance(data,dict) else 60))
            self.send_header('X-Content-Type-Options', 'nosniff')
            self.send_header('Content-Security-Policy', "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'")
            self.end_headers()
            self.wfile.write(raw)

        def do_POST(self):
            if admin and self.path in ('/api/issues','/api/exclusions'):
                if not self.authorized():
                    return self.reply(401,{'error':'请先登录控制台'})
                if not self.server.guard.allow('mutate:'+self.session_token(),60):
                    return self.reply(429,{'error':'操作过于频繁'})
                try:
                    length=int(self.headers.get('Content-Length','0'))
                    if self.headers.get('Transfer-Encoding') or self.headers.get_content_type()!='application/json' or not 0<length<=16384:
                        raise ValueError('invalid request')
                    body=json.loads(self.rfile.read(length))
                    with store.connect() as db:
                        db.execute('BEGIN IMMEDIATE')
                        if self.path=='/api/issues':
                            result=update_issue(db,body,auth.user(self.session_token()) if auth else 'admin')
                        else:
                            if not isinstance(body,dict) or set(body)!={'event','excluded','reason'} or type(body['excluded']) is not bool or not isinstance(body['reason'],str) or not 1<=len(body['reason'])<=500:
                                raise ValueError('请填写排除或恢复原因')
                            row=db.execute('SELECT id,channel FROM receipts WHERE event=?',(text(body['event'],36),)).fetchone()
                            if not row:
                                row=db.execute('SELECT identity,channel FROM exclusions WHERE event=?',(body['event'],)).fetchone()
                            if not row: raise ValueError('record not found')
                            db.execute('INSERT INTO exclusions VALUES (?,?,?,?,?) ON CONFLICT DO UPDATE SET event=excluded.event,reason=excluded.reason,excluded=excluded.excluded',
                                (row[0],row[1],body['event'],body['reason'],int(body['excluded'])))
                            db.execute('INSERT INTO issue_history VALUES (?,?,?,?)',('exclusion:'+body['event'],datetime.now(UTC).isoformat(),auth.user(self.session_token()) if auth else 'admin',json.dumps(body,ensure_ascii=False)))
                            result={'ok':True}
                    return self.reply(200,result)
                except AdmissionError as error:
                    return self.reply(error.status,{'error':str(error),'retryAfter':error.retry})
                except (ValueError,TypeError,KeyError,UnicodeDecodeError):
                    return self.reply(400,{'error':'操作无效，请检查字段和关闭原因'})
            if admin and re.fullmatch(r'/api/diagnostics/reports/(?:batch|[a-f0-9-]{36}/manage)',self.path):
                if not self.authorized(): return self.reply(401,{'error':'请先登录控制台'})
                try:
                    length=int(self.headers.get('Content-Length','0'))
                    if self.headers.get('Transfer-Encoding') or self.headers.get_content_type()!='application/json' or not 0<length<=32768:
                        raise ValueError('invalid request')
                    return self.diagnostic_report(self.path.removeprefix('/api/diagnostics'),'POST',self.rfile.read(length))
                except (ValueError,TypeError):
                    return self.reply(400,{'error':'invalid request'})
            if admin and auth and self.path in ('/auth/login','/auth/logout'):
                if self.path == '/auth/logout':
                    auth.logout(self.session_token())
                    return self.auth_reply(200,{'ok':True},'bili_session=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0')
                try:
                    length = int(self.headers.get('Content-Length','0'))
                    if self.headers.get('Transfer-Encoding') or not 0 < length <= 4096 or self.headers.get_content_type() != 'application/json':
                        return self.auth_reply(400,{'error':'登录请求无效'})
                    body = json.loads(self.rfile.read(length))
                    if not isinstance(body,dict) or set(body) != {'username','password'} or not all(isinstance(v,str) for v in body.values()) or not 1<=len(body['username'])<=64 or not 1<=len(body['password'])<=256:
                        return self.auth_reply(400,{'error':'请输入账号和密码'})
                    result,token = auth.login(body['username'],body['password'])
                    if result != 'ok':
                        return self.auth_reply(429 if result=='limited' else 503 if result=='unconfigured' else 401,
                            {'error':{'limited':'尝试过于频繁，请一分钟后重试','unconfigured':'请先在本机终端设置管理员密码','invalid':'账号或密码错误'}[result]})
                    return self.auth_reply(200,{'username':body['username']},f'bili_session={token}; HttpOnly; SameSite=Strict; Path=/; Max-Age=28800')
                except (ValueError,TypeError,UnicodeDecodeError):
                    return self.auth_reply(400,{'error':'登录请求无效'})
            if admin and re.fullmatch(r'/api/diagnostics/reports/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}/file', self.path):
                # A native browser attachment download can submit a form body;
                # no credential in a URL, browser storage, or a new session cookie.
                try:
                    length = int(self.headers.get('Content-Length', '0'))
                    if self.headers.get('Transfer-Encoding') or not 0 < length <= 1024 or self.headers.get_content_type() != 'application/x-www-form-urlencoded':
                        return self.reply(400, {'error': 'invalid download request'})
                    form = parse_qs(self.rfile.read(length).decode(), strict_parsing=True)
                    supplied = form.get('credential', [])
                    if auth:
                        accepted = self.authorized()
                    else:
                        accepted = set(form)=={'credential'} and len(supplied)==1 and hmac.compare_digest(supplied[0].encode(),admin_token.encode())
                    if not accepted:
                        return self.reply(401, {'error': '请先登录控制台'})
                    return self.diagnostic_report(self.path.removeprefix('/api/diagnostics'))
                except (ValueError, UnicodeDecodeError):
                    return self.reply(400, {'error': 'invalid download request'})
            if not admin and self.path == '/api/reports' and os.environ.get('BILI_DIAGNOSTIC_HOST'):
                return self.upload_report()
            heartbeat_request = self.path == '/v1/heartbeat'
            if admin or self.path not in ('/v1/events','/v1/heartbeat'):
                return self.reply(404, {'error': 'not found'})
            reported_channel='unknown'
            try:
                if self.headers.get('Transfer-Encoding') or self.headers.get_content_type() != 'application/json':
                    store.rejected('unknown','invalid')
                    return self.reply(415, {'error': 'application/json required'})
                length = int(self.headers.get('Content-Length', '0'))
                if not 0 < length <= (4096 if heartbeat_request else MAX_BODY):
                    store.rejected('unknown','invalid')
                    return self.reply(413, {'error': 'invalid body size'})
                source=self.source_key()
                if not self.server.guard.allow(('source',source,heartbeat_request),1200 if heartbeat_request else 120):
                    raise AdmissionError('source_rate')
                # Global cap bounds ingestion load without persisting IP addresses.
                with self.server.rate_lock:
                    minute = int(time.time() // 60)
                    if heartbeat_request:
                        if self.server.heartbeat_minute != minute:
                            self.server.heartbeat_minute, self.server.heartbeat_received = minute,0
                        self.server.heartbeat_received += 1
                        if self.server.heartbeat_received > 6000:
                            store.rejected('unknown','global_rate')
                            return self.reply(429,{'error':'rate limited'})
                    else:
                        if self.server.minute != minute:
                            self.server.minute, self.server.received = minute, 0
                        self.server.received += 1
                        if self.server.received > 600:
                            store.rejected('unknown','global_rate')
                            return self.reply(429, {'error': 'rate limited'})
                body = json.loads(self.rfile.read(length))
                normalized=validate_heartbeat(body) if heartbeat_request else validate(body)
                reported_channel=body['channel'] if heartbeat_request else body['events'][0]['channel']
                install=body['install']
                if not self.server.guard.allow(('install',hashlib.sha256(install.encode()).hexdigest(),heartbeat_request),4 if heartbeat_request else 20):
                    raise AdmissionError('device_rate')
                if heartbeat_request:
                    store.heartbeat(body)
                else:
                    store.ingest(body)
                self.reply(200, {'accepted': True, 'playbackEvidence': 2, 'http567Evidence': 1})
            except AdmissionError as error:
                store.rejected(reported_channel,error.reason)
                self.reply(error.status,{'error':error.reason,'retryAfter':error.retry})
            except (ValueError, TypeError, KeyError, UnicodeDecodeError, RecursionError, OverflowError):
                store.rejected('unknown','invalid')
                self.reply(400, {'error': 'invalid report'})
            except sqlite3.Error:
                store.rejected('unknown','capacity')
                self.reply(503, {'error': 'try later'})

        def upload_report(self):
            # Only relay a bounded ZIP to the fixed private service, never admin requests,
            # credentials, proxy headers or client-selected destinations. Stream in chunks.
            self.close_connection = True
            if self.headers.get('Transfer-Encoding') or self.headers.get('Content-Type') != 'application/zip':
                return self.reply(415, {'error': 'ZIP required'})
            try:
                length = int(self.headers.get('Content-Length', '0'))
            except ValueError:
                length = 0
            if not 22 <= length <= 64 * 1024 ** 2:
                return self.reply(413, {'error': 'invalid body size'})
            source=self.source_key()
            if not self.server.guard.allow(('upload',source),30):
                return self.reply(429,{'error':'提交过于频繁','retryAfter':600})
            if not self.server.upload_slots.acquire(blocking=False):
                return self.reply(429, {'error': 'try later'})
            upstream = HTTPConnection(os.environ['BILI_DIAGNOSTIC_HOST'],
                                      int(os.environ.get('BILI_DIAGNOSTIC_PORT', '8787')), timeout=120)
            try:
                upstream.putrequest('POST', '/api/reports')
                upstream.putheader('Content-Type', 'application/zip')
                upstream.putheader('Content-Length', str(length))
                directory=os.environ.get('CREDENTIALS_DIRECTORY')
                if directory:
                    upstream.putheader('X-Bili-Relay',(Path(directory)/'diagnostics-admin').read_text().strip())
                    upstream.putheader('X-Bili-Source',source)
                    identity=self.headers.get('X-Bili-Install','')
                    if re.fullmatch(r'[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}',identity):
                        upstream.putheader('X-Bili-Install',identity)
                    channel=self.headers.get('X-Bili-Channel','unknown')
                    upstream.putheader('X-Bili-Channel',channel if channel in CHANNELS else 'unknown')
                upstream.endheaders()
                deadline, remaining = time.monotonic() + 120, length
                while remaining:
                    budget = deadline - time.monotonic()
                    if budget <= 0:
                        raise TimeoutError()
                    self.connection.settimeout(min(15, budget))
                    upstream.sock.settimeout(min(15, budget))
                    chunk = self.rfile.read(min(65536, remaining))
                    if not chunk:
                        raise ConnectionError('incomplete upload')
                    upstream.send(chunk)
                    remaining -= len(chunk)
                response = upstream.getresponse()
                raw = response.read(4097)
                if len(raw) > 4096:
                    raise ValueError('invalid upstream response')
                submitted_channel=self.headers.get('X-Bili-Channel','unknown')
                store.rejected(submitted_channel,'report_accepted' if response.status==201 else 'report_rate' if response.status==429 else 'report_capacity' if response.status==507 else 'report_invalid')
                self.reply(response.status, json.loads(raw))
            except (OSError, ValueError, HTTPException):
                self.reply(503, {'error': 'upload unavailable; local report retained'})
            finally:
                upstream.close()
                self.server.upload_slots.release()

        def do_GET(self):
            url = urlsplit(self.path)
            if url.path == '/health':
                return self.reply(200, {'ok': True})
            if not admin:
                return self.reply(404, {'error': 'not found'})
            if url.path == '/auth/session' and auth:
                user = auth.user(self.session_token())
                return self.auth_reply(200 if user else 401,{'username':user} if user else {'error':'请先登录控制台'})
            assets = {'/': ('index.html', 'text/html; charset=utf-8'), '/app.js': ('app.js', 'text/javascript; charset=utf-8'), '/style.css': ('style.css', 'text/css; charset=utf-8'), '/console.css': ('console.css','text/css; charset=utf-8')}
            assets['/report-format.js'] = ('report-format.js', 'text/javascript; charset=utf-8')
            assets['/http567.js'] = ('http567.js', 'text/javascript; charset=utf-8')
            assets['/management.js'] = ('management.js', 'text/javascript; charset=utf-8')
            if url.path in assets:
                name, mime = assets[url.path]
                return self.reply(200, Path(__file__).with_name(name).read_bytes(), mime)
            if not self.authorized():
                return self.reply(401, {'error': '请先登录控制台'})
            if not self.server.guard.allow(('query',self.session_token()),120):
                return self.reply(429,{'error':'查询过于频繁，请稍后重试'})
            if url.path == '/api/online':
                try:
                    return self.reply(200,store.online(parse_qs(url.query)))
                except (ValueError,TypeError):
                    return self.reply(400,{'error':'渠道或设备筛选无效'})
            if url.path == '/api/versions':
                options, latest = store.versions()
                return self.reply(200, dict(options=options, latest=latest))
            if url.path=='/api/issues':
                with store.connect() as db:
                    keys=[r[0] for r in db.execute('SELECT key FROM issues ORDER BY updated DESC LIMIT 200')]
                    return self.reply(200,[issue(db,key,'unknown') for key in keys])
            if re.fullmatch(r'/api/diagnostics/reports(?:/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}(?:/(?:file|content))?)?', url.path):
                parameters = parse_qs(url.query)
                if parameters.get('version', [''])[0] == 'latest' and not parameters.get('channel', [''])[0]:
                    parameters.pop('version')
                    parameters['latestVersions'] = [json.dumps(store.versions()[1])]
                else:
                    parameters = store.version_query(parameters)
                return self.diagnostic_report(url.path.removeprefix('/api/diagnostics')+('?' + urlencode(parameters, doseq=True) if parameters else ''))
            if url.path=='/api/diagnostics/storage':
                return self.diagnostic_report('/storage')
            if url.path not in ('/api/report', '/api/export.csv'):
                return self.reply(404, {'error': 'not found'})
            try:
                report = store.report(parse_qs(url.query))
            except (ValueError, TypeError):
                return self.reply(400, {'error': '日期或筛选条件无效（可查询最近90天）'})
            if url.path.endswith('.csv'):
                out = io.StringIO()
                writer = csv.DictWriter(out, fieldnames=['day', 'active', 'new', 'attempts', 'failures'])
                writer.writeheader()
                writer.writerows(report['trend'])
                return self.reply(200, ('\ufeff' + out.getvalue()).encode(), 'text/csv; charset=utf-8')
            self.reply(200, report)

        def diagnostic_report(self, path, method='GET', body=None):
            # The browser authenticates once with the console credential. The service
            # credential stays in systemd's private credential directory, never in JS.
            directory = os.environ.get('CREDENTIALS_DIRECTORY')
            if not directory or not os.environ.get('BILI_DIAGNOSTIC_HOST'):
                return self.reply(503, {'error': '问题报告服务尚未连接'})
            if not self.server.diagnostic_slots.acquire(blocking=False):
                return self.reply(429, {'error': '报告读取繁忙，请稍后重试'})
            upstream = HTTPConnection(os.environ['BILI_DIAGNOSTIC_HOST'],
                                      int(os.environ.get('BILI_DIAGNOSTIC_PORT', '8787')), timeout=30)
            started = False
            try:
                token = (Path(directory) / 'diagnostics-admin').read_text().strip()
                browser_content = path.endswith('/content')
                upstream_path = path.removesuffix('/content') + '/file' if browser_content else path
                upstream.request(method, '/api' + upstream_path, body=body,headers={'Authorization': 'Bearer ' + token,'Content-Type':'application/json','X-Bili-Actor':auth.user(self.session_token()) if auth else 'admin'})
                response = upstream.getresponse()
                if response.status != 200:
                    raw=response.read(4096)
                    try: error=json.loads(raw)
                    except ValueError: error={'error':'问题报告服务暂不可用'}
                    return self.reply(response.status if response.status in (400,404,409,429,507) else 503,error)
                download = path.endswith('/file') or browser_content
                if not download:
                    raw = response.read(16 * 1024 ** 2 + 1)
                    if len(raw) > 16 * 1024 ** 2:
                        raise ValueError('response too large')
                    return self.reply(200, json.loads(raw))
                length = int(response.getheader('Content-Length', '0'))
                if not 22 <= length <= 64 * 1024 ** 2:
                    raise ValueError('invalid archive size')
                self.connection.settimeout(120)
                started = True
                self.send_response(200)
                self.send_header('Content-Type', 'application/octet-stream' if browser_content else 'application/zip')
                self.send_header('Content-Length', str(length))
                if not browser_content:
                    self.send_header('Content-Disposition', f'attachment; filename="bili-report-{path.split("/")[2]}.zip"')
                self.send_header('Cache-Control', 'no-store')
                self.send_header('X-Content-Type-Options', 'nosniff')
                self.end_headers()
                remaining = length
                while remaining:
                    chunk = response.read(min(65536, remaining))
                    if not chunk:
                        self.close_connection = True
                        return
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
            except (OSError, ValueError, HTTPException):
                if started:
                    # Download headers may already have been sent. Close an interrupted
                    # stream rather than append a JSON error to a ZIP response.
                    self.close_connection = True
                else:
                    self.reply(503, {'error': '问题报告服务暂不可用'})
            finally:
                upstream.close()
                self.server.diagnostic_slots.release()
    return Handler


def make_server(address, store, token, admin=False, auth=None):
    server = LimitedServer(address, handler(store, token, admin, auth))
    server.minute, server.received, server.rate_lock = 0, 0, threading.Lock()
    server.heartbeat_minute, server.heartbeat_received = 0,0
    server.upload_slots = threading.BoundedSemaphore(2)
    server.diagnostic_slots = threading.BoundedSemaphore(4)
    server.guard = WindowGuard()
    return server


def main():
    directory = Path(os.environ.get('BILI_DATA', './data'))
    directory.mkdir(mode=0o700, parents=True, exist_ok=True)
    def secret(name):
        path = directory / name
        if not path.exists():
            fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
            with os.fdopen(fd, 'w') as f:
                f.write(secrets.token_hex(32))
        return path.read_text().strip()
    token = secret('admin-token')
    releases = ReleaseVersions(directory / 'latest-release.json')
    releases.refresh()
    def refresh_releases():
        while True:
            time.sleep(300)
            releases.refresh()
    threading.Thread(target=refresh_releases, daemon=True).start()
    store = Store(directory / 'telemetry.sqlite3', secret('identity-salt').encode(), releases)
    store.maintain()
    def maintenance():
        while True:
            try:
                store.maintain()
                backups = directory / 'backups'
                backups.mkdir(exist_ok=True)
                target = backups / f'{today()}.sqlite3'
                with store.connect() as source, closing(sqlite3.connect(target)) as destination:
                    source.backup(destination)
                    clear_live_presence(destination)
                for old in backups.glob('*.sqlite3'):
                    if old.stem < (today() - timedelta(days=7)).isoformat():
                        old.unlink()
                remaining=sorted(backups.glob('*.sqlite3'),key=lambda p:p.name)
                budget=int(os.environ.get('BILI_BACKUP_BYTES',str(512*1024**2)))
                while len(remaining)>1 and sum(p.stat().st_size for p in remaining)>budget:
                    remaining.pop(0).unlink()
            except (OSError, sqlite3.Error):
                print('Maintenance failed; inspect disk and backup permissions', flush=True)
            time.sleep(3600)
    threading.Thread(target=maintenance, daemon=True).start()
    public = make_server(('127.0.0.1', int(os.environ.get('BILI_PUBLIC_PORT', '8080'))), store, token)
    private = make_server((os.environ.get('BILI_ADMIN_HOST', '127.0.0.1'), int(os.environ.get('BILI_ADMIN_PORT', '8081'))), store, token, True,
                          AccountAuth(directory / 'admin-auth.sqlite3'))
    threading.Thread(target=private.serve_forever, daemon=True).start()
    print('Telemetry ready; public ingest and separate private admin listener', flush=True)
    public.serve_forever()


if __name__ == '__main__':
    main()
