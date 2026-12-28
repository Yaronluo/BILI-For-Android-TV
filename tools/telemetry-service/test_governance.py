import json
import tempfile
import unittest
import uuid
from pathlib import Path
from datetime import timedelta
from unittest.mock import patch
from server import Store,today,make_server
from governance import AdmissionError,update_issue,WindowGuard
from test_server import event,heartbeat


class GovernanceTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.store=Store(Path(self.temp.name)/'data.sqlite3',b'governance tests')
        self.install=str(uuid.uuid4())

    def tearDown(self): self.temp.cleanup()

    def send(self,events,install=None):
        self.store.ingest(dict(schema=1,install=install or self.install,events=events))

    def test_daily_quota_survives_restart_but_other_device_and_channel_work(self):
        self.send([event('crash')])
        with self.store.connect() as db:
            db.execute("UPDATE admission SET count=200 WHERE kind='crash'")
        store=Store(self.store.path,b'governance tests')
        with self.assertRaises(AdmissionError):store.ingest(dict(schema=1,install=self.install,events=[event('crash')]))
        self.send([event('crash')],str(uuid.uuid4()))
        self.send([event('crash',channel='production')])
        self.assertEqual(self.store.report({'channel':['production']})['summary']['crashCount'],1)

    def test_samples_bound_counts_dedup_and_recurrence(self):
        events=[event('playback_error') for _ in range(32)]
        self.send(events);self.send(events)
        report=self.store.report({'channel':['debug']})
        self.assertEqual(report['summary']['playbackErrorCount'],32)
        self.assertEqual(len(report['playbackErrors']),5)
        c=report['playbackErrorGroups'][0]['issue']
        body={k:c[k] for k in ('key','revision','status','category','priority','note','fix_version')}
        body.update(status='resolved',fix_version='1.1',note='已修复')
        with self.store.connect() as db:update_issue(db,body,'test-admin')
        self.send([event('playback_error',version='1.0')])
        self.assertEqual(self.store.report({'channel':['debug']})['playbackErrorGroups'][0]['issue']['status'],'resolved')
        self.send([event('playback_error',version='1.1-beta')])
        result=self.store.report({'channel':['debug']})['playbackErrorGroups'][0]['issue']
        self.assertEqual(result['status'],'pending')
        self.assertTrue(any('疑似复发' in h['change'] for h in result['history']))
        with self.store.connect() as db:
            with self.assertRaises(AdmissionError):update_issue(db,body,'stale-admin')

    def test_dimension_flood_rolls_back_and_channel_capacity_is_separate(self):
        for i in range(8):self.send([event(version=str(i))])
        with self.assertRaises(AdmissionError):self.send([event(version='flood')])
        with patch.dict('os.environ',BILI_CHANNEL_RECEIPTS='8'):
            with self.assertRaises(AdmissionError):self.send([event('playback')],str(uuid.uuid4()))
            self.send([event(channel='production')])
        report=self.store.report({'channel':['debug']})
        self.assertNotIn('flood',report['options']['version'])

    def test_exclusion_is_reversible_and_channel_scoped(self):
        self.send([event('playback')]);self.send([event('playback',channel='production')])
        with self.store.connect() as db:
            r=db.execute("SELECT id,event FROM receipts WHERE channel='debug'").fetchone()
            db.execute('INSERT INTO exclusions VALUES (?,?,?,?,1)',(r[0],'debug',r[1],'test exclusion'))
        self.assertEqual(self.store.report({'channel':['debug']})['summary']['attempts'],0)
        self.assertEqual(self.store.report({'channel':['production']})['summary']['attempts'],1)
        with self.store.connect() as db:db.execute('UPDATE exclusions SET excluded=0')
        self.assertEqual(self.store.report({'channel':['debug']})['summary']['attempts'],1)

    def test_heartbeat_does_not_rewrite_repeats_and_rate_map_is_bounded(self):
        self.store.heartbeat(heartbeat(self.install),1000)
        self.store.heartbeat(heartbeat(self.install),1001)
        with self.store.connect() as db:self.assertEqual(db.execute('SELECT last_seen FROM presence').fetchone()[0],1000)
        guard=WindowGuard(2)
        self.assertTrue(guard.allow('one',1));self.assertFalse(guard.allow('one',1))
        self.assertTrue(guard.allow('two',1));self.assertFalse(guard.allow('three',1))

    def test_management_http_is_private_authenticated_and_revision_checked(self):
        import threading
        from urllib.request import Request,urlopen
        from urllib.error import HTTPError
        self.send([event('playback_error')])
        case=self.store.report({'channel':['debug']})['playbackErrorGroups'][0]['issue']
        body={k:case[k] for k in ('key','revision','status','category','priority','note','fix_version')}
        body.update(status='investigating',note='HTTP acceptance')
        servers=[make_server(('127.0.0.1',0),self.store,'test-token',admin=admin) for admin in (False,True)]
        for s in servers:threading.Thread(target=s.serve_forever,daemon=True).start()
        def request(server,path,body=None,authorized=False):
            headers={'Content-Type':'application/json'}
            if authorized:headers['Authorization']='Bearer test-token'
            try:
                with urlopen(Request('http://127.0.0.1:'+str(server.server_port)+path,data=json.dumps(body).encode() if body is not None else None,headers=headers)) as r:
                    return r.status,json.load(r)
            except HTTPError as e:
                with e:return e.code,json.load(e)
        try:
            self.assertEqual(request(servers[0],'/api/issues')[0],404)
            self.assertEqual(request(servers[1],'/api/issues')[0],401)
            self.assertEqual(request(servers[0],'/api/issues',body)[0],404)
            self.assertEqual(request(servers[1],'/api/issues',body)[0],401)
            self.assertEqual(request(servers[1],'/api/issues',body,True)[0],200)
            self.assertEqual(request(servers[1],'/api/issues',body,True)[0],409)
            self.assertEqual(request(servers[0],'/v1/events',{})[0],400)
            report=self.store.report({'channel':['debug']})
            self.assertTrue(any(r['reason']=='invalid' and r['channel']=='unknown' for r in report['governance']['reception']))
        finally:
            for s in servers:s.shutdown();s.server_close()


if __name__=='__main__':unittest.main()
