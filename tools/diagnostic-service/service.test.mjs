import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, rm, readdir, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { once } from 'node:events';
import { createService } from './server.mjs';
import { entries, preview } from './zip.mjs';
import { createHash } from 'node:crypto';
import { randomUUID } from 'node:crypto';
import { reportStore } from './store.mjs';

function zip(name, text) {
  return zipMany([[name, text]]);
}
function zipMany(files) {
  const locals = [], centrals = [];
  let offset = 0;
  for (const [name, text] of files) {
  const data = Buffer.from(text), filename = Buffer.from(name);
  const local = Buffer.alloc(30); local.writeUInt32LE(0x04034b50); local.writeUInt16LE(20, 4);
  local.writeUInt32LE(data.length, 18); local.writeUInt32LE(data.length, 22); local.writeUInt16LE(filename.length, 26);
  const central = Buffer.alloc(46); central.writeUInt32LE(0x02014b50); central.writeUInt16LE(20, 6);
  central.writeUInt32LE(data.length, 20); central.writeUInt32LE(data.length, 24); central.writeUInt16LE(filename.length, 28);
    central.writeUInt32LE(offset, 42);
    locals.push(local, filename, data); centrals.push(central, filename);
    offset += local.length + filename.length + data.length;
  }
  const end = Buffer.alloc(22); end.writeUInt32LE(0x06054b50); end.writeUInt16LE(files.length, 8); end.writeUInt16LE(files.length, 10);
  end.writeUInt32LE(Buffer.concat(centrals).length, 12); end.writeUInt32LE(offset, 16);
  return Buffer.concat([...locals, ...centrals, end]);
}

test('v2 manifest verifies actual bytes and rejects tampering, duplicate names and missing evidence', () => {
  const files = [['summary.txt', 'BILI DIAGNOSTIC REPORT v2\ndevice=Test TV'], ['logs/test.log', 'safe diagnostics\n']];
  const manifest = 'BILI archive manifest v2\n' + files.map(([name, text]) =>
    `entry=${name} bytes=${Buffer.byteLength(text)} sha256=${createHash('sha256').update(text).digest('hex')}\n`).join('');
  const valid = [...files, ['manifest.txt', manifest]];
  assert.equal(preview(zipMany(valid)).manifestVerified, true);
  assert.throws(() => preview(zipMany([files[0], ['logs/test.log', 'fake diagnostics\n'], valid[2]])), /integrity/);
  assert.throws(() => preview(zipMany([files[0], valid[2]])), /manifest/);
  assert.throws(() => entries(zipMany([files[0], files[0]])), /duplicate/);
});

test('upload, authenticated inspection, exact download, privacy and invalid upload cleanup', async () => {
  const directory = await mkdtemp(path.join(tmpdir(), 'bili-service-'));
  const adminToken = 'test-admin-only-'.repeat(4);
  const server = await createService({ directory, adminToken, uploadLimit: 8192 });
  server.listen(0, '127.0.0.1'); await once(server, 'listening');
  const base = `http://127.0.0.1:${server.address().port}`;
  const headers = { Authorization: `Bearer ${adminToken}` };
  try {
    assert.equal((await fetch(`${base}/api/reports`)).status, 401);
    const body = zip('summary.txt', 'BILI DIAGNOSTIC REPORT v1\ndevice=Test TV\nproblem=手动反馈');
    const response = await fetch(`${base}/api/reports`, { method: 'POST', headers: { 'Content-Type': 'application/zip' }, body });
    assert.equal(response.status, 201); assert.equal(response.headers.get('Retry-After'),'600'); const { id } = await response.json();
    assert.match(id, /^[a-f0-9-]{36}$/);
    assert.equal((await fetch(`${base}/api/reports/${id}/file`)).status, 401);
    const report = await (await fetch(`${base}/api/reports/${id}`, { headers })).json();
    assert.match(report.summary, /Test TV/);
    assert.equal(report.metadata.submissionLabel, '手动上传');
    assert.deepEqual(Buffer.from(await (await fetch(`${base}/api/reports/${id}/file`, { headers })).arrayBuffer()), body);
    assert.equal((await (await fetch(`${base}/api/reports`, { headers })).json()).length, 1);
    assert.equal((await fetch(`${base}/api/reports`, { method: 'POST', headers: { 'Content-Type': 'application/zip' }, body: Buffer.alloc(9000) })).status, 413);
    assert.equal((await fetch(`${base}/api/reports`, { method: 'POST', headers: { 'Content-Type': 'application/zip' }, body: Buffer.alloc(100) })).status, 429);
    assert.equal((await readdir(directory)).filter(name => name.endsWith('.partial')).length, 0);
    assert.throws(() => entries(zip('../secret.txt', 'x')));
  } finally { server.close(); await once(server, 'close'); await rm(directory, { recursive: true, force: true }); }
});

test('existing and new automatic reports are searchable by source, cause, and version', async () => {
  const directory = await mkdtemp(path.join(tmpdir(), 'bili-report-source-'));
  const adminToken = 'source-test-'.repeat(5);
  const oldId = randomUUID();
  const summary = 'BILI DIAGNOSTIC REPORT v1\napp=1.30.4(156)\nproblem=自动提交 stall\n';
  let store = await reportStore(directory, adminToken, 1024 ** 3, 14);
  store.add(oldId, 'existing', 'production', 1024, 'app=1.30.4(156)');
  store.manage([oldId], { status: 'verifying', note: 'existing note' });
  store.db.prepare("UPDATE reports SET metadata=json_remove(metadata,'$.autoReason') WHERE id=?").run(oldId);
  store.close();
  await writeFile(path.join(directory, oldId + '.zip'), zip('summary.txt', summary));

  const server = await createService({ directory, adminToken });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  const url = `http://127.0.0.1:${server.address().port}/api/reports`;
  const headers = { Authorization: `Bearer ${adminToken}` };
  const search = async (query) => (await fetch(url + '?' + new URLSearchParams({ search: query }), { headers })).json();
  try {
    for (const query of ['stall', '缓冲无进展', '自动上传', '1.30.4(156)']) {
      const [existing] = await search(query);
      assert.equal(existing.id, oldId);
      assert.equal(existing.submissionLabel, '自动上传 · 缓冲无进展');
      assert.equal(existing.status, 'verifying');
      assert.equal(existing.note, 'existing note');
      assert.equal(existing.revision, 1);
    }
    const response = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/zip' },
      body: zip('summary.txt', summary.replace('stall', 'http-567')),
    });
    assert.equal(response.status, 201);
    const { id } = await response.json();
    const [newReport] = await search('HTTP 567');
    assert.equal(newReport.id, id);
    assert.equal(newReport.autoReason, 'http-567');
    assert.equal(newReport.submissionLabel, '自动上传 · HTTP 567');
    const managed = await fetch(url + '/' + oldId + '/manage', {
      method: 'POST',
      headers: { ...headers, 'Content-Type': 'application/json' },
      body: JSON.stringify({ status: 'resolved', deleteAttachment: true, revision: 1 }),
    });
    assert.equal(managed.status, 200);
    const [archived] = await search('stall');
    assert.equal(archived.id, oldId);
    assert.equal(archived.available, false);
    assert.equal(archived.submissionLabel, '自动上传 · 缓冲无进展');
    assert.deepEqual(await search('missing reason'), []);
  } finally {
    server.close();
    await once(server, 'close');
    await rm(directory, { recursive: true, force: true });
  }
});

test('reject weak admin credentials', async () => {
  await assert.rejects(createService({ directory: '.', adminToken: 'weak' }));
});

test('device cooldown, trusted relay, other devices and management history',async()=>{
  const directory=await mkdtemp(path.join(tmpdir(),'bili-admission-')),adminToken='quota-test-'.repeat(5);
  const server=await createService({directory,adminToken});server.listen(0,'127.0.0.1');await once(server,'listening');
  const base=`http://127.0.0.1:${server.address().port}`,headers={Authorization:`Bearer ${adminToken}`};
  const body=zip('summary.txt','BILI DIAGNOSTIC REPORT v1\napp=1.0-beta\ndevice=Test TV');
  const uploadHeaders=id=>({'Content-Type':'application/zip','X-Bili-Relay':adminToken,'X-Bili-Source':'a'.repeat(64),'X-Bili-Install':id,'X-Bili-Channel':'beta'});
  try{
    const device=randomUUID(),first=await fetch(base+'/api/reports',{method:'POST',headers:uploadHeaders(device),body});assert.equal(first.status,201);const {id}=await first.json();
    const limited=await fetch(base+'/api/reports',{method:'POST',headers:uploadHeaders(device),body});assert.equal(limited.status,429);assert.ok(Number(limited.headers.get('Retry-After'))>0);
    assert.equal((await fetch(base+'/api/reports',{method:'POST',headers:uploadHeaders(randomUUID()),body})).status,201);
    assert.equal((await fetch(base+'/api/reports',{method:'POST',headers:uploadHeaders(randomUUID()),body:Buffer.alloc(100)})).status,400);
    assert.equal((await readdir(directory)).filter(n=>n.endsWith('.partial')).length,0);
    assert.equal((await(await fetch(base+'/api/reports?channel=production',{headers})).json()).length,0);
    const manage=patch=>fetch(base+'/api/reports/'+id+'/manage',{method:'POST',headers:{...headers,'Content-Type':'application/json'},body:JSON.stringify(patch)});
    assert.equal((await manage({status:'closed'})).status,400);
    assert.equal((await manage({status:'investigating',note:'排查网络',revision:0})).status,200);
    assert.equal((await manage({status:'resolved',revision:0})).status,409);
    assert.equal((await manage({deleteAttachment:true})).status,409);
    const report=await(await fetch(base+'/api/reports/'+id,{headers})).json();assert.equal(report.metadata.device,'Test TV');assert.equal(report.history.length,1);
    assert.equal((await manage({status:'resolved',fix_version:'1.1',retained:false})).status,200);
    assert.equal((await manage({deleteAttachment:true})).status,200);
    assert.equal((await fetch(base+'/api/reports/'+id+'/file',{headers})).status,404);
    const retained=await(await fetch(base+'/api/reports/'+id,{headers})).json();assert.equal(retained.metadata.available,false);assert.equal(retained.metadata.note,'排查网络');
  }finally{server.close();await once(server,'close');await rm(directory,{recursive:true,force:true});}
});

test('persistent allowances, channel reserve and atomic batch validation',async()=>{
  const directory=await mkdtemp(path.join(tmpdir(),'bili-quota-')),secret='store-test-'.repeat(5);
  let store=await reportStore(directory,secret,10000,14);
  try{
    store.admit('device','beta',1000);store.close();store=await reportStore(directory,secret,10000,14);
    assert.throws(()=>store.admit('device','beta',1000),/频繁/);
    store.add(randomUUID(),'other','beta',2500,'device=Beta');
    assert.throws(()=>store.admit('third','beta',1),/配额/);
    store.admit('production-device','production',4000);
    const id=randomUUID();store.add(id,'production-device','production',4000,'device=Production');
    assert.throws(()=>store.manage([id,randomUUID()],{status:'resolved'}),/不存在/);
    assert.equal(store.get(id).status,'pending');assert.equal(store.get(id).revision,0);
    store.db.prepare('UPDATE attempts SET last=0,count=5 WHERE identity=?').run('device');
    assert.throws(()=>store.admit('device','beta',1),/次数/);
    assert.throws(()=>store.manage([id],{quotaOverride:true}),/独立设备标识/);
    const testId=randomUUID();store.add(testId,'raised','debug',100,'device=Test',true);
    store.db.prepare('INSERT INTO attempts VALUES (?,?,6,0)').run('raised',new Date().toISOString().slice(0,10));
    store.manage([testId],{quotaOverride:true});assert.equal(store.admit('raised','debug',1),60);
    assert.ok(Date.parse(store.get(testId).quotaUntil)>Date.now());
    store.db.prepare('UPDATE allowances SET expires=0').run();store.db.prepare("UPDATE attempts SET last=0 WHERE identity='raised'").run();
    assert.throws(()=>store.admit('raised','debug',1),/次数/);
  }finally{store.close();await rm(directory,{recursive:true,force:true});}
});
