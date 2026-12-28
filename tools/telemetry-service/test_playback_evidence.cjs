const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');

test('playback details render HTTP groups, build search and honest recovery labels for new and legacy data', () => {
  class Element {
    constructor(tag, text = '') { this.tag = tag; this.text = text; this.children = []; this.dataset = {}; this.value = ''; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren() { this.children = []; }
    setAttribute() {}
    querySelectorAll() { return []; }
    get textContent() { return [this.text, ...this.children.map(n => n.textContent)].join(' '); }
    set textContent(value) { this.text = value; }
  }
  const nodes = new Map();
  const $ = id => { if (!nodes.has(id)) nodes.set(id, new Element('div')); return nodes.get(id); };
  const row = {event: 'one', code: 2004, category: 'network', http_status: 403, exception: 'java.io.IOException',
    fingerprint: 'a', version: '1.30.2', brand: 'fixture', model: 'TV', frames: [], elapsed_ms: 200, state: 1,
    android:34, occurred_at:'2026-10-20T00:00:00Z', received_at:'2026-10-20T00:00:01Z',
    playback_id:'fixture-instance', environment:'physical', play_when_ready:true, evidence:{}};
  const context = { $, el: (tag, text) => new Element(tag, text), fmt: String, timeLabel: String,
    errorTitle: r => String(r.code), errorHint: () => 'hint', errorWorkflow: () => new Element('div'),
    selectedErrorFingerprint: '', errorCategories: {network:'网络'}, stateLabels: {}, environmentNames: {},
    data: { summary: {playbackErrorCount: 2, playbackErrorInstalls: 1}, playbackErrors: [row,
      {...row, event:'two', fingerprint:'b', http_status:503, evidence:{build:'verified-build',previousState:3,
        renderer:'audio',video:'hevc',audio:'aac',timeout:3,recovery:'resumed',live:false}}],
      playbackErrorGroups:[{...row,count:1,installs:1,httpStatus:403,fingerprintVersion:1},
        {...row,fingerprint:'b',count:1,installs:1,httpStatus:503,fingerprintVersion:2}] } };
  const script = readFileSync(join(__dirname, 'app.js'), 'utf8');
  vm.runInNewContext(script.slice(script.indexOf('function renderPlaybackErrors()'), script.indexOf('function renderReceiving()')), context);
  context.renderPlaybackErrors();
  assert.match($('playback-error-groups').textContent, /HTTP 403/);
  assert.match($('playback-error-groups').textContent, /HTTP 503/);
  assert.match($('playback-error-groups').textContent, /旧归类/);
  assert.match($('playback-errors').textContent, /verified-build/);
  assert.doesNotMatch($('playback-errors').textContent, /undefined/);
  assert.match($('playback-errors').textContent, /不代表最终播放失败/);
  assert.match($('playback-errors').textContent, /继续播放至少1秒/);
  $('error-search').value = 'verified-build';
  context.renderPlaybackErrors();
  assert.equal($('playback-errors').children.length, 1);
});
