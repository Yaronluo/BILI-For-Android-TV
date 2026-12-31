const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');

test('playback details filter recovered records by default and render accurate timeout and legacy labels', () => {
  class Element {
    constructor(tag, text = '') { this.tag = tag; this.text = text; this.children = []; this.dataset = {}; this.value = ''; this.checked = false; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren() { this.children = []; }
    setAttribute() {}
    querySelectorAll() { return []; }
    get textContent() { return [this.text, ...this.children.map(n => n.textContent)].join(' '); }
    set textContent(value) { this.text = value; }
  }
  const nodes = new Map();
  const $ = id => { if (!nodes.has(id)) nodes.set(id, new Element('div')); return nodes.get(id); };
  const legacyRow = {event: 'one', code: 2004, category: 'network', http_status: 403, exception: 'java.io.IOException',
    fingerprint: 'a', version: '1.30.2', brand: 'fixture', model: 'TV', frames: [], elapsed_ms: 200, state: 1,
    android:34, occurred_at:'2026-10-20T00:00:00Z', received_at:'2026-10-20T00:00:01Z',
    playback_id:'fixture-instance', environment:'physical', play_when_ready:true, evidence:{}};
  const terminalRow = {...legacyRow, event:'two', fingerprint:'c', http_status:504, occurred_at:'2026-10-20T00:02:00Z',
    evidence:{build:'terminal-build',previousState:2,renderer:'unknown',video:'avc',audio:'aac',timeout:0,recovery:'unconfirmed',live:false}};
  const recoveredRow = {...legacyRow, event:'three', fingerprint:'b', http_status:503, occurred_at:'2026-10-20T00:01:00Z',
    evidence:{build:'verified-build',previousState:3,renderer:'audio',video:'hevc',audio:'aac',timeout:3,recovery:'resumed',live:false}};
  const context = { $, el: (tag, text) => new Element(tag, text), fmt: String, timeLabel: String,
    errorTitle: r => String(r.code), errorHint: () => 'hint', errorWorkflow: () => new Element('div'),
    selectedErrorFingerprint: '', errorCategories: {network:'网络'}, stateLabels: {}, environmentNames: {},
    data: { summary: {playbackErrorCount: 2, playbackErrorInstalls: 1, playbackRecoveredCount: 1},
      playbackErrors: [legacyRow, terminalRow, recoveredRow],
      playbackErrorGroups:[
        {...legacyRow,count:1,installs:5,resumedCount:0,httpStatus:403,fingerprintVersion:1,issue:{status:'pending'}},
        {...terminalRow,count:120,installs:1,resumedCount:0,httpStatus:504,fingerprintVersion:2,issue:{status:'pending'}},
        {...recoveredRow,count:0,installs:0,resumedCount:1,httpStatus:503,fingerprintVersion:2,issue:null}] } };
  const script = readFileSync(join(__dirname, 'app.js'), 'utf8');
  vm.runInNewContext(script.slice(script.indexOf('function renderPlaybackErrors()'), script.indexOf('function renderHttp567()')), context);

  // Default view hides recovered records and pure-recovered groups, sorted by installs DESC.
  context.renderPlaybackErrors();
  assert.match($('playback-error-count').textContent, /有效错误 2 条/);
  assert.match($('playback-error-count').textContent, /另有 1 条已自动恢复记录已过滤/);
  assert.match($('playback-error-groups').children[0].textContent, /HTTP 403/);
  assert.match($('playback-error-groups').children[1].textContent, /HTTP 504/);
  assert.match($('playback-error-groups').children[1].textContent, /单设备集中/);
  assert.doesNotMatch($('playback-error-groups').textContent, /HTTP 503/);
  assert.match($('playback-error-groups').textContent, /旧归类/);
  assert.equal($('playback-errors').children.length, 2);
  assert.match($('playback-errors').textContent, /无（非超时）/);
  assert.match($('playback-errors').textContent, /旧版未提供（无法区分是否自动恢复）/);
  assert.match($('playback-errors').textContent, /终态播放失败/);
  assert.doesNotMatch($('playback-errors').textContent, /verified-build/);
  assert.doesNotMatch($('playback-errors').textContent, /undefined/);

  // Switching sort to count puts high-count single-device group first.
  $('error-sort').value = 'count';
  context.renderPlaybackErrors();
  assert.match($('playback-error-groups').children[0].textContent, /HTTP 504/);
  $('error-sort').value = 'installs';

  // Enabling the toggle shows recovered records and groups with clear labels.
  $('error-include-recovered').checked = true;
  context.renderPlaybackErrors();
  assert.match($('playback-error-groups').textContent, /HTTP 503/);
  assert.match($('playback-error-groups').textContent, /仅自动恢复 1 次/);
  assert.equal($('playback-errors').children.length, 3);
  assert.match($('playback-errors').textContent, /verified-build/);
  assert.match($('playback-errors').textContent, /解绑表面/);
  assert.match($('playback-errors').textContent, /已自动恢复/);

  $('error-search').value = 'verified-build';
  context.renderPlaybackErrors();
  assert.equal($('playback-errors').children.length, 1);
});
