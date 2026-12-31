import copy
import json
import tempfile
import threading
import unittest
import uuid
from contextlib import closing
import os
from unittest.mock import patch
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from datetime import timedelta
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from server import Store, make_server, today, validate
from backup import copy_database, clear_live_presence
from auth import AccountAuth
from governance import AdmissionError


def event(kind='active', day=None, **fields):
    result = dict(id=str(uuid.uuid4()), day=str(day or today()), kind=kind, version='1.0', android=34,
                  brand='Test', model='TV', channel='debug', environment='emulator')
    if kind == 'playback':
        result.update(attempts=1, failures=0, firstFrames=1, firstFrameMs=1000, playingMs=9000, bufferMs=1000)
    if kind == 'crash':
        result.update(exception='java.lang.IllegalStateException', fingerprint='a'*64)
    if kind == 'playback_error':
        result.update(occurredAt=int(__import__('datetime').datetime.combine(day or today(),__import__('datetime').time(12),__import__('datetime').timezone.utc).timestamp()*1000),
            playbackId=str(uuid.uuid4()),code=2004,category='network',exception='java.io.IOException',
            frames=['androidx.media3.exoplayer.ExoPlayerImpl#prepare:123'],httpStatus=403,elapsedMs=1500,state=1,playWhenReady=True,firstFrame=False)
    result.update(fields)
    return result


def heartbeat(install, **fields):
    result=dict(schema=1,install=install,version='1.0-beta',android=34,brand='Test',model='TV',channel='beta',environment='emulator')
    result.update(fields)
    return result


class Tests(unittest.TestCase):
    def test_error_grouping_separates_http_and_ignores_dispatch_tail(self):
        for status in (403,503,567): self.ingest([event('playback_error',httpStatus=status)])
        groups=self.store.report(self.query)['playbackErrorGroups']
        self.assertEqual({g['httpStatus'] for g in groups},{403,503,567})
        for tail in ('android.os.Looper#loop:1','android.os.Looper#loopOnce:44'):
            self.ingest([event('playback_error',code=1004,category='other',httpStatus=0,
                frames=['androidx.media3.exoplayer.ExoPlayerImpl#prepare:123',tail])])
        groups=self.store.report(self.query)['playbackErrorGroups']
        self.assertEqual([g['count'] for g in groups if g['code']==1004],[2])

    def test_evidence_allowlist_upgrade_and_restart(self):
        evidence=dict(build='a'*40+'-'+'b'*16,previousState=3,renderer='audio',video='hevc',audio='aac',timeout=3,live=False,recovery='resumed')
        self.ingest([event('playback_error',evidence=evidence)])
        restored=Store(self.store.path,b'test salt')
        report=restored.report(self.query)
        self.assertEqual(report['playbackErrors'][0]['evidence'], evidence)
        self.assertEqual(report['summary']['playbackErrorCount'], 0)
        self.assertEqual(report['summary']['playbackErrorInstalls'], 0)
        self.assertEqual(report['summary']['playbackRecoveredCount'], 1)
        self.assertEqual(report['playbackErrorGroups'][0]['count'], 0)
        self.assertEqual(report['playbackErrorGroups'][0]['resumedCount'], 1)
        self.assertIsNone(report['playbackErrorGroups'][0]['issue'])
        with restored.connect() as db:
            self.assertEqual(len(db.execute('PRAGMA table_info(playback_errors)').fetchall()),22)
        for invalid in (dict(evidence,url='secret'),dict(evidence,build='secret'),dict(evidence,video='secret'),
                dict(evidence,recovery='failed'),dict(evidence,previousState=True),dict(evidence,live=1)):
            with self.assertRaises(ValueError): self.ingest([event('playback_error',evidence=invalid)])

    def test_resumed_errors_never_trigger_recurrence_or_crowd_out_terminal_samples(self):
        from governance import update_issue
        base_evidence=dict(build='a'*40+'-'+'b'*16,previousState=2,renderer='unknown',video='avc',audio='aac',timeout=0,live=False)
        resumed=dict(base_evidence,recovery='resumed')
        terminal=dict(base_evidence,recovery='unconfirmed')
        # Seed a real terminal error and mark its issue resolved in 1.1.
        self.ingest([event('playback_error',version='1.0',evidence=terminal)])
        case=self.store.report(self.query)['playbackErrorGroups'][0]['issue']
        body={k:case[k] for k in ('key','revision','status','category','priority','note','fix_version')}
        body.update(status='resolved',fix_version='1.1',note='已修复')
        with self.store.connect() as db:
            update_issue(db,body,'test-admin')
        # Repeated resumed events on 1.1+ must NOT reopen the resolved issue or inflate effective counts.
        self.ingest([event('playback_error',version='1.2',evidence=resumed) for _ in range(10)])
        after_resumed=self.store.report(self.query)
        self.assertEqual(after_resumed['summary']['playbackErrorCount'],1)
        self.assertEqual(after_resumed['summary']['playbackRecoveredCount'],10)
        self.assertEqual(after_resumed['playbackErrorGroups'][0]['issue']['status'],'resolved')
        # Resumed samples are capped separately and cannot crowd out up to 5 terminal samples.
        self.ingest([event('playback_error',version='1.2',evidence=terminal) for _ in range(4)])
        after_terminal=self.store.report(self.query)
        self.assertEqual(after_terminal['summary']['playbackErrorCount'],5)
        self.assertEqual(after_terminal['summary']['playbackRecoveredCount'],10)
        self.assertEqual(after_terminal['playbackErrorGroups'][0]['issue']['status'],'pending')
        self.assertTrue(any('疑似复发' in h['change'] for h in after_terminal['playbackErrorGroups'][0]['issue']['history']))
        terminal_samples=[e for e in after_terminal['playbackErrors'] if e['evidence'].get('recovery')!='resumed']
        resumed_samples=[e for e in after_terminal['playbackErrors'] if e['evidence'].get('recovery')=='resumed']
        self.assertEqual(len(terminal_samples),5)
        self.assertEqual(len(resumed_samples),2)
        # Rebuilding error_resumed_counts from legacy DB preserves resumed exclusion.
        with self.store.connect() as db:
            db.execute('DELETE FROM error_resumed_counts')
        reopened=Store(self.store.path,b'test salt')
        self.assertEqual(reopened.report(self.query)['summary']['playbackRecoveredCount'],2)

    def test_version_quality_install_priority_index_and_pure_resumed_issue_cleanup(self):
        base_evidence=dict(build='a'*40+'-'+'b'*16,previousState=2,renderer='unknown',video='avc',audio='aac',timeout=0,live=False)
        resumed=dict(base_evidence,recovery='resumed')
        terminal=dict(base_evidence,recovery='unconfirmed')
        # Single noisy device emits 20 HTTP 503 errors on 1.30.6; two devices emit 1 HTTP 403 each on 1.30.7.
        noisy_device=str(uuid.uuid4())
        self.ingest([event('playback',version='1.30.6',attempts=1,failures=1)] +
                    [event('playback_error',version='1.30.6',httpStatus=503,evidence=terminal) for _ in range(20)], noisy_device)
        for _ in range(2):
            dev=str(uuid.uuid4())
            self.ingest([event('playback',version='1.30.7',attempts=1,failures=0),
                         event('playback_error',version='1.30.7',httpStatus=403,evidence=terminal),
                         event('playback_error',version='1.30.7',httpStatus=504,evidence=resumed)], dev)
        # Simulate legacy auto-created untouched pending issue for pure-resumed 504 + touched issue with note.
        report_before=self.store.report(self.query)
        fp504=next(g['fingerprint'] for g in report_before['playbackErrorGroups'] if g['httpStatus']==504)
        with self.store.connect() as db:
            db.execute("INSERT OR REPLACE INTO issues VALUES (?,?, 'pending','playback','normal','','','2026-12-30T00:00:00+00:00',0)",
                       ('debug:'+fp504,'debug'))
        reopened=Store(self.store.path,b'test salt')
        report=reopened.report(self.query)
        # Error groups prioritize installs DESC so 2-device 403 ranks above 1-device 503.
        self.assertEqual(report['playbackErrorGroups'][0]['httpStatus'],403)
        self.assertEqual(report['playbackErrorGroups'][0]['installs'],2)
        self.assertEqual(report['playbackErrorGroups'][1]['httpStatus'],503)
        self.assertEqual(report['playbackErrorGroups'][1]['installs'],1)
        # Untouched pure-resumed pending issue was cleaned up on startup.
        self.assertIsNone(next(g['issue'] for g in report['playbackErrorGroups'] if g['httpStatus']==504))
        # Version quality table is sorted newest-first and aggregates both daily and effective/resumed errors.
        vq=report['versionQuality']
        self.assertEqual([r['version'] for r in vq],['1.30.7','1.30.6'])
        self.assertEqual(vq[0]['devices'],2)
        self.assertEqual(vq[0]['effectiveErrors'],2)
        self.assertEqual(vq[0]['resumedErrors'],2)
        self.assertEqual(vq[1]['effectiveErrors'],20)
        self.assertEqual(vq[1]['failures'],1)
        # Verify sample-cap index exists.
        with reopened.connect() as db:
            indexes={r[1] for r in db.execute('PRAGMA index_list(playback_errors)')}
            self.assertIn('playback_error_sample_cap', indexes)

    def test_legacy_fingerprints_counts_and_issue_notes_are_preserved(self):
        self.ingest([event('playback_error')])
        original=self.store.report(self.query)['playbackErrorGroups'][0]['fingerprint']
        legacy='f'*64
        with self.store.connect() as db:
            db.execute('UPDATE playback_errors SET fingerprint=?',(legacy,))
            db.execute('UPDATE error_counts SET fingerprint=?',(legacy,))
            db.execute('DELETE FROM error_group_metadata')
            db.execute('DROP TABLE playback_error_evidence')
            db.execute('UPDATE issues SET key=?,note=? WHERE key=?', ('debug:'+legacy,'keep original investigation','debug:'+original))
        restored=Store(self.store.path,b'test salt')
        self.assertEqual(restored.report(self.query)['summary']['playbackErrorCount'],1)
        self.assertEqual(restored.report(self.query)['playbackErrorGroups'][0]['fingerprintVersion'],1)
        self.assertEqual(restored.report(self.query)['playbackErrorGroups'][0]['issue']['note'],'keep original investigation')
        self.store=restored
        self.ingest([event('playback_error')])
        report=restored.report(self.query)
        self.assertEqual(report['summary']['playbackErrorCount'],2)
        self.assertEqual({g['fingerprint'] for g in report['playbackErrorGroups']},{legacy,original})
        self.assertTrue(any(e['evidence']=={} for e in report['playbackErrors']))

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.store = Store(Path(self.temp.name)/'test.sqlite3', b'test salt')
        self.install = str(uuid.uuid4())
        self.query = {'channel': ['debug']}

    def tearDown(self):
        self.temp.cleanup()

    def ingest(self, events, install=None):
        self.store.ingest(dict(schema=1, install=install or self.install, events=events))

    def test_playback_error_evidence_dedup_filters_and_no_playback_double_count(self):
        e=event('playback_error')
        self.ingest([e]); self.ingest([e])
        self.ingest([event('playback_error',frames=['androidx.media3.exoplayer.ExoPlayerImpl#prepare:999'])],str(uuid.uuid4()))
        report=self.store.report(self.query)
        self.assertEqual(report['summary']['playbackErrorCount'],2)
        self.assertEqual(report['summary']['playbackErrorInstalls'],2)
        self.assertEqual(report['summary']['attempts'],0)
        self.assertEqual(report['summary']['failures'],0)
        self.assertEqual(report['playbackErrorGroups'][0]['count'],2)
        self.assertEqual(report['playbackErrorGroups'][0]['installs'],2)
        evidence=report['playbackErrors'][0]
        self.assertEqual(evidence['http_status'],403)
        self.assertEqual(len(evidence['frames']),1)
        self.assertNotIn('id',evidence)
        self.assertNotIn(self.install,json.dumps(report))
        self.assertEqual(self.store.report(dict(channel=['beta']))['playbackErrors'],[])
        self.assertEqual(self.store.report(dict(channel=['debug'],environment=['physical']))['playbackErrors'],[])
        self.assertEqual(self.store.report(dict(channel=['debug'],version=['missing']))['playbackErrors'],[])
        self.assertEqual(self.store.report(dict(channel=['debug'],end=[str(today()-timedelta(days=1))]))['playbackErrors'],[])

    def test_playback_error_strict_allowlist_rejects_messages_urls_and_invalid_time(self):
        for fields in (dict(message='secret'),dict(url='secret'),dict(category='decoder'),dict(httpStatus=99),
                dict(frames=['https://example.test/secret']),dict(frames=['private.user.Name#method:1']),
                dict(frames=['java.io.IOException#read:1']*7),dict(firstFrame=1),dict(occurredAt=0),dict(playbackId='private')):
            with self.assertRaises(ValueError): self.ingest([event('playback_error',**fields)])
        with self.store.connect() as db:
            self.assertEqual(db.execute('select count(*) from receipts').fetchone()[0],0)

    def test_playback_error_bounds_retention_and_additive_upgrade(self):
        events=[event('playback_error') for _ in range(105)]
        for i in range(0,len(events),32): self.ingest(events[i:i+32])
        restored=Store(self.store.path,b'test salt')
        report=restored.report(self.query)
        self.assertEqual(len(report['playbackErrors']),5)
        self.assertEqual(report['summary']['playbackErrorCount'],105)
        with restored.connect() as db:
            db.execute('update playback_errors set day=?',(str(today()-timedelta(days=91)),))
        restored.maintain()
        with restored.connect() as db:
            self.assertEqual(db.execute('select count(*) from playback_errors').fetchone()[0],0)

    def test_online_server_clock_expiry_refresh_and_restart(self):
        body=heartbeat(self.install)
        self.store.heartbeat(body,now=1000)
        self.store.heartbeat(body,now=1059)
        restored=Store(self.store.path,b'test salt')
        self.assertEqual(restored.online(dict(channel=['beta']),now=1178)['online'],1)
        self.assertEqual(restored.online(dict(channel=['beta']),now=1179)['online'],0)
        with restored.connect() as db:
            self.assertEqual(db.execute('select count(*) from presence').fetchone()[0],0)

    def test_online_filters_are_independent_of_history_and_one_install_is_one_device(self):
        self.store.heartbeat(heartbeat(self.install),now=1000)
        self.store.heartbeat(heartbeat(str(uuid.uuid4()),environment='physical'),now=1000)
        self.store.heartbeat(heartbeat(str(uuid.uuid4()),channel='debug'),now=1000)
        self.assertEqual(self.store.online(dict(channel=['beta'],start=['not-a-date'],end=['1900-01-01']),now=1000)['online'],2)
        self.assertEqual(self.store.online(dict(channel=['beta'],environment=['emulator']),now=1000)['online'],1)
        self.assertEqual(self.store.online(dict(channel=['beta'],model=['missing']),now=1000)['online'],0)
        self.store.heartbeat(heartbeat(self.install,environment='physical'),now=1060)
        self.assertEqual(self.store.online(dict(channel=['beta'],environment=['emulator']),now=1060)['online'],0)
        self.assertEqual(self.store.online(dict(channel=['beta']),now=1060)['online'],2)
        with self.store.connect() as db:
            for table in ('daily','receipts','crashes','installs','install_dimensions'):
                self.assertEqual(db.execute(f'select count(*) from {table}').fetchone()[0],0)
            self.assertNotEqual(db.execute('select id from presence limit 1').fetchone()[0],self.install)

    def test_heartbeat_rejects_extra_content_and_does_not_survive_routine_backup(self):
        for fields in (dict(timestamp=1000),dict(cookie='secret'),dict(channel='test'),dict(environment='imaginary')):
            with self.assertRaises(ValueError):
                self.store.heartbeat(heartbeat(self.install,**fields))
        self.store.heartbeat(heartbeat(self.install),now=1000)
        import sqlite3
        snapshot=Path(self.temp.name)/'routine.sqlite3'
        copy_database(self.store.path,snapshot)
        with closing(sqlite3.connect(snapshot)) as db:
            clear_live_presence(db)
            self.assertEqual(db.execute('select count(*) from presence').fetchone()[0],0)
        self.assertEqual(self.store.online(dict(channel=['beta']),now=1001)['online'],1)

    def test_public_heartbeat_private_online_and_separate_rate_buckets(self):
        public=make_server(('127.0.0.1',0),self.store,'secret')
        private=make_server(('127.0.0.1',0),self.store,'secret',True)
        for server in (public,private):
            threading.Thread(target=server.serve_forever,daemon=True).start()
        public_url='http://127.0.0.1:'+str(public.server_port)
        private_url='http://127.0.0.1:'+str(private.server_port)
        try:
            req=Request(public_url+'/v1/heartbeat',data=json.dumps(heartbeat(self.install)).encode(),headers={'Content-Type':'application/json'})
            self.assertTrue(json.load(urlopen(req))['accepted'])
            req=Request(private_url+'/api/online?channel=beta',headers={'Authorization':'Bearer secret'})
            self.assertEqual(json.load(urlopen(req))['online'],1)
            for url,code in ((public_url+'/api/online',404),(private_url+'/api/online',401)):
                with self.assertRaises(HTTPError) as error:
                    urlopen(url)
                self.assertEqual(error.exception.code,code)
            public.heartbeat_minute=int(__import__('time').time()//60);public.heartbeat_received=6000
            req=Request(public_url+'/v1/heartbeat',data=json.dumps(heartbeat(self.install)).encode(),headers={'Content-Type':'application/json'})
            with self.assertRaises(HTTPError) as error:
                urlopen(req)
            self.assertEqual(error.exception.code,429)
            req=Request(public_url+'/v1/events',data=json.dumps(dict(schema=1,install=self.install,events=[event()])).encode(),headers={'Content-Type':'application/json'})
            self.assertTrue(json.load(urlopen(req))['accepted'])
        finally:
            for server in (public,private):
                server.shutdown();server.server_close()

    def test_deduplication_and_dimensions_do_not_double_count_active(self):
        e = event('playback')
        self.ingest([e])
        self.ingest([e])
        self.ingest([event(version='2.0')])
        report = self.store.report(self.query)
        self.assertEqual(report['summary']['dau'], 1)
        self.assertEqual(report['summary']['attempts'], 1)
        self.assertEqual(report['summary']['total'], 1)
        self.assertEqual(report['trend'][0]['new'], 1)
        with self.store.connect() as db:
            self.assertNotEqual(db.execute('select id from installs').fetchone()[0], self.install)

    def test_retention_maturity_and_version_upgrade(self):
        self.ingest([event(day=today()-timedelta(days=7)), event(version='2.0')])
        self.ingest([event()], str(uuid.uuid4())) # not mature
        report = self.store.report(self.query)
        self.assertEqual(report['retention'][1], dict(days=7, eligible=1, returned=1))
        filtered = self.store.report(dict(channel=['debug'], version=['1.0']))
        self.assertEqual(filtered['retention'][1]['returned'], 1)

    def test_channels_and_filters(self):
        self.ingest([event(), event('crash')])
        self.ingest([event(channel='production')], str(uuid.uuid4()))
        self.assertEqual(self.store.report({})['summary']['dau'], 1)
        self.assertEqual(self.store.report(self.query)['crashes'][0]['count'], 1)
        self.assertEqual(self.store.report(dict(channel=['debug'], brand=['Other']))['summary']['dau'], 0)

    def test_channel_badges_are_total_installs_not_today_or_filter_results(self):
        self.ingest([event(day=today()-timedelta(days=1))])
        unfiltered=self.store.report(dict(channel=['debug']))
        self.assertEqual(unfiltered['summary']['dau'],0)
        self.assertEqual(unfiltered['meta']['channelCounts']['debug'],1)
        self.assertEqual(unfiltered['meta']['channelCounts']['production'],0)
        filtered=self.store.report(dict(channel=['debug'],brand=['Missing']))
        self.assertEqual(filtered['summary']['dau'],0)
        self.assertEqual(filtered['meta']['channelCounts']['debug'],0)

    def test_receiving_metadata_filters_and_duplicates(self):
        first = event()
        self.ingest([first, event('playback')])
        self.ingest([first])
        self.ingest([event(channel='production')], str(uuid.uuid4()))
        report = self.store.report(self.query)
        self.assertEqual(len(report['recent']), 2)
        self.assertEqual(sum(r['count'] for r in report['hourly']), 2)
        self.assertEqual(report['meta']['channelCounts']['production'], 1)
        self.assertEqual(report['meta']['channelCounts']['debug'], 1)
        self.assertIsNotNone(report['meta']['lastReceived'])
        self.assertEqual(report['options']['version'], ['1.0'])
        self.assertEqual(report['summary']['periodActive'], 1)
        self.assertEqual(report['summary']['previousActive'], 0)
        self.assertFalse(any('id' in row for row in report['recent']))
        filtered = self.store.report(dict(channel=['debug'],version=['missing']))
        self.assertEqual(filtered['recent'], [])
        self.assertIsNone(filtered['meta']['lastReceived'])

    def test_legacy_receipts_migrate_without_inventing_timestamps(self):
        import sqlite3
        path = Path(self.temp.name)/'legacy.sqlite3'
        with closing(sqlite3.connect(path)) as db, db:
            db.execute('CREATE TABLE receipts(id TEXT,event TEXT,day TEXT,PRIMARY KEY(id,event))')
            db.execute('INSERT INTO receipts VALUES (?,?,?)', ('legacy','old',str(today())))
        store = Store(path,b'salt')
        self.assertEqual(store.report(self.query)['recent'], [])
        self.assertIsNone(store.report(self.query)['meta']['lastReceived'])
        with store.connect() as db:
            self.assertEqual(db.execute('select count(*) from receipts').fetchone()[0], 1)
        store.ingest(dict(schema=1,install=self.install,events=[event()]))
        self.assertEqual(len(store.report(self.query)['recent']), 1)

    def test_comparison_does_not_treat_unretained_history_as_zero(self):
        self.ingest([event()])
        report = self.store.report(dict(channel=['debug'],start=[str(today()-timedelta(days=89))]))
        self.assertFalse(report['summary']['hasComparison'])
        self.assertIsNone(report['summary']['previousActive'])

    def test_build_channel_and_runtime_are_independent_for_all_queries(self):
        self.ingest([event(channel='beta'),event('playback',channel='beta'),event('crash',channel='beta')])
        self.ingest([event(channel='beta',environment='physical')],str(uuid.uuid4()))
        self.ingest([event(channel='debug',environment='physical')],str(uuid.uuid4()))
        report=self.store.report(dict(channel=['beta'],environment=['emulator']))
        self.assertEqual(report['summary']['periodActive'],1)
        self.assertEqual(report['summary']['total'],1)
        self.assertEqual(report['summary']['attempts'],1)
        self.assertEqual(report['summary']['crashCount'],1)
        self.assertEqual(report['meta']['channelCounts'],dict(production=0,beta=1,debug=0,unknown=0))
        self.assertTrue(all(r['environment']=='emulator' for r in report['recent']))
        physical=self.store.report(dict(channel=['beta'],environment=['physical']))
        self.assertEqual(physical['summary']['crashCount'],0)
        self.assertEqual(physical['meta']['channelCounts']['debug'],1)
        scoped=self.store.report(dict(channel=['beta'],environment=['emulator'],model=['missing']))
        self.assertEqual(scoped['summary']['periodActive'],0)
        self.assertEqual(scoped['summary']['total'],0)
        self.assertEqual(self.store.report(dict(channel=['beta']))['summary']['total'],2)
        with self.assertRaises(ValueError):
            self.store.report(dict(environment=['invented']))

    def test_legacy_requests_keep_unknown_environment_and_never_add_another_install(self):
        legacy=event(channel='test',version='1.30.1-beta'); legacy.pop('environment')
        self.ingest([legacy]); self.ingest([legacy])
        unknown=self.store.report(dict(channel=['beta'],environment=['unknown']))
        self.assertEqual(unknown['summary']['dau'],1)
        self.assertEqual(unknown['summary']['attempts'],0)
        self.assertEqual(self.store.report(dict(channel=['beta'],environment=['physical']))['summary']['total'],0)
        self.ingest([event(channel='beta',version='1.30.1-beta')])
        self.assertEqual(self.store.report(dict(channel=['beta']))['summary']['total'],1)
        self.assertEqual(self.store.report(dict(channel=['beta'],environment=['emulator']))['summary']['total'],1)
        for invalid in [event(environment='invented'),event(channel='test')]:
            with self.assertRaises(ValueError):
                validate(dict(schema=1,install=self.install,events=[invalid]))

    def test_v1_database_migration_preserves_totals_receipts_and_is_idempotent(self):
        import sqlite3, hashlib, hmac
        path=Path(self.temp.name)/'dimensions-v1.sqlite3'
        identity=hmac.new(b'salt',self.install.encode(),hashlib.sha256).hexdigest()
        old_event=str(uuid.uuid4()); day=str(today()-timedelta(days=1))
        with closing(sqlite3.connect(path)) as db, db:
            db.execute('CREATE TABLE installs(id TEXT PRIMARY KEY,first_day TEXT,channel TEXT)')
            db.execute('INSERT INTO installs VALUES (?,?,?)',(identity,day,'test'))
            db.execute('CREATE TABLE receipts(id TEXT,event TEXT,day TEXT,PRIMARY KEY(id,event))')
            db.execute('INSERT INTO receipts VALUES (?,?,?)',(identity,old_event,day))
            db.execute('''CREATE TABLE daily(day TEXT,id TEXT,version TEXT,android INTEGER,brand TEXT,model TEXT,channel TEXT,
                attempts INTEGER,failures INTEGER,firstFrames INTEGER,firstFrameMs INTEGER,playingMs INTEGER,bufferMs INTEGER,
                PRIMARY KEY(day,id,version,android,brand,model,channel))''')
            for channel,count in [('test',1),('beta',2)]:
                db.execute('INSERT INTO daily VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)',(day,identity,'1.30.1-beta',34,'Google','TV',channel,count,0,count,1000*count,9000*count,1000*count))
            db.execute('''CREATE TABLE history(day TEXT,channel TEXT,active INTEGER,new INTEGER,attempts INTEGER,failures INTEGER,
                firstFrames INTEGER,firstFrameMs INTEGER,playingMs INTEGER,bufferMs INTEGER,PRIMARY KEY(day,channel))''')
            db.execute("INSERT INTO history VALUES ('2025-01-01','test',7,5,10,1,9,9000,90000,10000)")
        for _ in range(2):
            store=Store(path,b'salt')
            report=store.report(dict(channel=['beta'],environment=['unknown']))
            self.assertEqual(report['summary']['attempts'],3)
            self.assertEqual(report['summary']['total'],1)
            self.assertEqual(report['summary']['periodActive'],1)
            retry=event(id=old_event,day=today()-timedelta(days=1),channel='test',version='1.30.1-beta');retry.pop('environment')
            store.ingest(dict(schema=1,install=self.install,events=[retry]))
            with store.connect() as db:
                self.assertEqual(db.execute('select count(*) from receipts').fetchone()[0],1)
                self.assertEqual(db.execute('select channel,environment from daily').fetchone()[:],('beta','unknown'))
                self.assertEqual(db.execute('select active,new,attempts,channel,environment from history').fetchone()[:],(7,5,10,'unknown','unknown'))

    def test_strict_payload_rejects_secrets_unknown_fields_and_bad_totals(self):
        body = dict(schema=1, install=self.install, events=[event()])
        for key in ('cookie', 'url', 'stack', 'uid'):
            bad = copy.deepcopy(body)
            bad['events'][0][key] = 'private'
            with self.assertRaises(ValueError):
                validate(bad)
        for bad in [event(day=today()-timedelta(days=8)), event('playback', attempts=0, failures=1), event('playback', playingMs=-1)]:
            with self.assertRaises(ValueError):
                validate(dict(schema=1, install=self.install, events=[bad]))

    def test_archive_and_expiry(self):
        self.ingest([event()])
        old = str(today()-timedelta(days=100))
        with self.store.connect() as db:
            db.execute('update daily set day=?', (old,))
            db.execute('update receipts set day=?', (old,))
            db.execute('update installs set first_day=?', (old,))
        self.store.maintain()
        self.store.maintain()
        with self.store.connect() as db:
            self.assertEqual(db.execute('select count(*) from daily').fetchone()[0], 0)
            self.assertEqual(db.execute('select active,new from history').fetchone()[:], (1,1))
            self.assertEqual(db.execute('select count(*) from installs').fetchone()[0], 1)

    def test_recycling_releases_only_stale_index_rows_and_keeps_first_seen_dates(self):
        stale, fresh = str(uuid.uuid4()), str(uuid.uuid4())
        old = str(today()-timedelta(days=60))
        with patch('server.channel_install_limit', lambda: 3):
            self.ingest([event()], stale)
            self.ingest([event()], fresh)
            with self.store.connect() as db:
                db.execute('update install_dimensions set first_day=?,last_day=?', (old,old))
                db.execute('update installs set first_day=?', (old,))
            self.ingest([event('playback')], fresh)   # reports again today
            with self.store.connect() as db:
                self.assertEqual(db.execute('select count(*) from install_dimensions where last_day=?',(str(today()),)).fetchone()[0], 1)
            self.store.maintain()
            with self.store.connect() as db:      # 2 of 3: below the recycle mark, nothing released
                self.assertEqual(db.execute('select count(*) from install_dimensions').fetchone()[0], 2)
            self.ingest([event()], str(uuid.uuid4()))
            self.store.maintain()
            with self.store.connect() as db:
                self.assertEqual(db.execute('select count(*) from install_dimensions').fetchone()[0], 2)
                self.assertEqual(db.execute('select count(*) from install_dimensions where last_day=?',(str(today()),)).fetchone()[0], 2)
                self.assertEqual(db.execute('select count(*) from installs').fetchone()[0], 3)
                self.assertEqual(db.execute('select count(*) from installs where first_day=?',(old,)).fetchone()[0], 2)
            self.assertEqual(self.store.report(self.query)['summary']['total'], 2)
            self.ingest([event('playback')], stale)   # recycled device returns: counted again, not new
            report = self.store.report(self.query)
            self.assertEqual(report['summary']['total'], 3)
            self.assertEqual(report['trend'][0]['new'], 1)

    def test_full_channel_accepts_new_devices_again_after_recycling(self):
        with patch('server.channel_install_limit', lambda: 3):
            for _ in range(3):
                self.ingest([event()], str(uuid.uuid4()))
            with self.assertRaises(AdmissionError) as caught:
                self.ingest([event()], str(uuid.uuid4()))
            self.assertEqual((caught.exception.reason, caught.exception.status), ('channel_capacity', 507))
            self.store.maintain()
            with self.assertRaises(AdmissionError):   # full and nothing stale yet: still rejecting
                self.ingest([event()], str(uuid.uuid4()))
            with self.store.connect() as db:
                db.execute('update install_dimensions set first_day=?,last_day=?',
                           (str(today()-timedelta(days=60)),)*2)
            self.store.maintain()
            self.ingest([event()], str(uuid.uuid4()))  # room again without restarting anything
            self.assertEqual(self.store.report(self.query)['summary']['total'], 3)

    def test_backup_restore_to_new_file_preserves_counts_and_dedup(self):
        e = event('playback')
        self.ingest([e])
        snapshot = Path(self.temp.name)/'snapshot.sqlite3'
        restored_path = Path(self.temp.name)/'restored.sqlite3'
        copy_database(self.store.path, snapshot)
        copy_database(snapshot, restored_path)
        restored = Store(restored_path, b'test salt')
        restored.ingest(dict(schema=1,install=self.install,events=[e]))
        self.assertEqual(restored.report(self.query)['summary']['attempts'],1)
        with self.assertRaises(FileExistsError):
            copy_database(snapshot, restored_path)

    def test_manual_upload_proxy_streams_zip_without_forwarding_credentials(self):
        received = []
        class Upstream(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass
            def do_POST(self):
                received.append((self.path, self.headers.get('Authorization'),
                                 self.rfile.read(int(self.headers['Content-Length']))))
                raw = b'{"id":"12345678-1234-1234-1234-123456789abc"}'
                self.send_response(201)
                self.send_header('Content-Length', str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)
        upstream = ThreadingHTTPServer(('127.0.0.1', 0), Upstream)
        public = make_server(('127.0.0.1', 0), self.store, 'secret')
        for s in (upstream, public):
            threading.Thread(target=s.serve_forever, daemon=True).start()
        base = 'http://127.0.0.1:' + str(public.server_port)
        try:
            with patch.dict(os.environ, BILI_DIAGNOSTIC_HOST='127.0.0.1',
                            BILI_DIAGNOSTIC_PORT=str(upstream.server_port)):
                body = b'ZIP test payload' * 10000
                request = Request(base+'/api/reports', data=body,
                                  headers={'Content-Type':'application/zip', 'Authorization':'private'})
                self.assertEqual(urlopen(request).status, 201)
                self.assertEqual(received, [('/api/reports', None, body)])
                for target, data, mime, status in [('/api/reports', b'x', 'application/zip', 413),
                        ('/api/reports', body, 'text/plain', 415),
                        ('/api/reports/arbitrary', body, 'application/zip', 404)]:
                    with self.assertRaises(HTTPError) as error:
                        urlopen(Request(base+target, data=data, headers={'Content-Type':mime}))
                    self.assertEqual(error.exception.code, status)
                with self.assertRaises(HTTPError) as error:
                    urlopen(base+'/api/reports')
                self.assertEqual(error.exception.code, 404)
                self.assertEqual(len(received), 1)
        finally:
            for s in (public, upstream):
                s.shutdown()
                s.server_close()

    def test_console_unifies_report_auth_and_streams_exact_zip_only_on_private_listener(self):
        archive = b'PK' + b'synthetic archive' * 20000
        report_id = str(uuid.uuid4())
        seen = []
        class Upstream(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass
            def do_GET(self):
                seen.append((self.path, self.headers.get('Authorization')))
                if self.path == '/api/reports':
                    raw = json.dumps([dict(id=report_id, bytes=len(archive), created='2026-10-17T00:00:00Z')]).encode()
                elif self.path == '/api/reports/'+report_id:
                    raw = b'{"summary":"synthetic"}'
                elif self.path == '/api/reports/'+report_id+'/file':
                    raw = archive
                else:
                    self.send_response(404)
                    self.end_headers()
                    return
                self.send_response(200)
                self.send_header('Content-Length', str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)
        upstream = ThreadingHTTPServer(('127.0.0.1',0), Upstream)
        servers = [make_server(('127.0.0.1',0),self.store,'console-secret',admin) for admin in (False,True)]
        for s in [upstream]+servers:
            threading.Thread(target=s.serve_forever,daemon=True).start()
        public, private = ['http://127.0.0.1:'+str(s.server_port) for s in servers]
        credential_dir = Path(self.temp.name)/'credentials'
        credential_dir.mkdir()
        (credential_dir/'diagnostics-admin').write_text('diagnostic-private-secret')
        headers = {'Authorization':'Bearer console-secret'}
        try:
            with patch.dict(os.environ, CREDENTIALS_DIRECTORY=str(credential_dir),
                            BILI_DIAGNOSTIC_HOST='127.0.0.1', BILI_DIAGNOSTIC_PORT=str(upstream.server_port)):
                root = '/api/diagnostics/reports'
                for suffix in ('', '/'+report_id, '/'+report_id+'/file', '/'+report_id+'/content'):
                    with self.assertRaises(HTTPError) as error:
                        urlopen(Request(public+root+suffix,headers=headers))
                    self.assertEqual(error.exception.code,404)
                for auth in ({}, {'Authorization':'Bearer wrong'}):
                    with self.assertRaises(HTTPError) as error:
                        urlopen(Request(private+root,headers=auth))
                    self.assertEqual(error.exception.code,401)
                self.assertEqual(seen, [])
                self.assertEqual(json.load(urlopen(Request(private+root,headers=headers)))[0]['id'], report_id)
                self.assertEqual(json.load(urlopen(Request(private+root+'/'+report_id,headers=headers)))['summary'],'synthetic')
                response = urlopen(Request(private+root+'/'+report_id+'/file',headers=headers))
                self.assertEqual(response.read(),archive)
                self.assertIn(report_id,response.headers['Content-Disposition'])
                response = urlopen(Request(private+root+'/'+report_id+'/content',headers=headers))
                self.assertEqual(response.read(),archive)
                self.assertEqual(response.headers['Content-Type'],'application/octet-stream')
                self.assertIsNone(response.headers.get('Content-Disposition'))
                download_path = root+'/'+report_id+'/file'
                for host, body, status in [(public,b'credential=console-secret',404),
                                            (private,b'credential=wrong',401)]:
                    with self.assertRaises(HTTPError) as error:
                        urlopen(Request(host+download_path,data=body,headers={'Content-Type':'application/x-www-form-urlencoded'}))
                    self.assertEqual(error.exception.code,status)
                response = urlopen(Request(private+download_path,data=b'credential=console-secret',
                                           headers={'Content-Type':'application/x-www-form-urlencoded'}))
                self.assertEqual(response.read(),archive)
                self.assertTrue(all(auth=='Bearer diagnostic-private-secret' for _,auth in seen))
                account = AccountAuth(Path(self.temp.name)/'console-auth.sqlite3')
                account.set_password('test-admin','Synthetic password only!')
                secured = make_server(('127.0.0.1',0),self.store,'retired-secret',True,account)
                threading.Thread(target=secured.serve_forever,daemon=True).start()
                try:
                    base = 'http://127.0.0.1:'+str(secured.server_port)
                    login = urlopen(Request(base+'/auth/login',
                        data=json.dumps(dict(username='test-admin',password='Synthetic password only!')).encode(),
                        headers={'Content-Type':'application/json'}))
                    cookie = login.headers['Set-Cookie'].split(';')[0]
                    self.assertEqual(urlopen(Request(base+download_path,headers={'Cookie':cookie})).read(),archive)
                    content_path = root+'/'+report_id+'/content'
                    self.assertEqual(urlopen(Request(base+content_path,headers={'Cookie':cookie})).read(),archive)
                    with self.assertRaises(HTTPError) as error:
                        urlopen(base+content_path)
                    self.assertEqual(error.exception.code,401)
                    with self.assertRaises(HTTPError) as error:
                        urlopen(Request(base+download_path,headers={'Authorization':'Bearer retired-secret'}))
                    self.assertEqual(error.exception.code,401)
                finally:
                    secured.shutdown(); secured.server_close()
                with self.assertRaises(HTTPError) as error:
                    urlopen(Request(private+root+'/'+str(uuid.uuid4()),headers=headers))
                self.assertEqual(error.exception.code,404)
                with patch.dict(os.environ, CREDENTIALS_DIRECTORY=str(credential_dir/'missing')):
                    with self.assertRaises(HTTPError) as error:
                        urlopen(Request(private+root,headers=headers))
                    self.assertEqual(error.exception.code,503)
        finally:
            for s in servers+[upstream]:
                s.shutdown()
                s.server_close()

    def test_public_has_no_admin_routes_and_private_requires_token(self):
        servers = [make_server(('127.0.0.1',0),self.store,'secret',admin) for admin in (False,True)]
        for server in servers:
            threading.Thread(target=server.serve_forever,daemon=True).start()
        public, private = ['http://127.0.0.1:'+str(s.server_port) for s in servers]
        try:
            for path in ('/', '/api/report', '/api/export.csv', '/admin', '/report-format.js'):
                with self.assertRaises(HTTPError) as error:
                    urlopen(public+path)
                self.assertEqual(error.exception.code,404)
            self.assertIn(b'parseSummary',urlopen(private+'/report-format.js').read())
            with self.assertRaises(HTTPError) as error:
                urlopen(private+'/api/report')
            self.assertEqual(error.exception.code,401)
            body = json.dumps(dict(schema=1,install=self.install,events=[event(),event('playback_error')])).encode()
            request = Request(public+'/v1/events', data=body, headers={'Content-Type':'application/json'})
            result=json.load(urlopen(request))
            self.assertTrue(result['accepted'])
            self.assertEqual(result['playbackEvidence'],2)
            request = Request(private+'/api/report?channel=debug',headers={'Authorization':'Bearer secret'})
            report=json.load(urlopen(request))
            self.assertEqual(report['summary']['dau'],1)
            self.assertEqual(report['summary']['playbackErrorCount'],1)
            request = Request(private+'/api/export.csv?channel=debug',headers={'Authorization':'Bearer secret'})
            self.assertIn(b'active,new,attempts,failures',urlopen(request).read())
        finally:
            for server in servers:
                server.shutdown()
                server.server_close()


if __name__ == '__main__':
    unittest.main()
