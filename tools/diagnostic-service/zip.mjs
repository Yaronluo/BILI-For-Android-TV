import { inflateRawSync } from 'node:zlib';
import { createHash } from 'node:crypto';

// Read central-directory metadata only; never extract user-controlled paths to disk.
export function entries(buffer) {
  let end = -1;
  for (let i = buffer.length - 22; i >= Math.max(0, buffer.length - 65557); i--) {
    if (buffer.readUInt32LE(i) === 0x06054b50 && i + 22 + buffer.readUInt16LE(i + 20) === buffer.length) { end = i; break; }
  }
  if (end < 0 || buffer.readUInt16LE(end + 4) || buffer.readUInt16LE(end + 6)) throw Error('Invalid ZIP');
  const count = buffer.readUInt16LE(end + 10);
  let offset = buffer.readUInt32LE(end + 16);
  const centralEnd = offset + buffer.readUInt32LE(end + 12);
  if (count < 1 || count > 2048 || centralEnd > end) throw Error('Invalid ZIP directory');
  const result = [];
  let total = 0;
  for (let n = 0; n < count; n++) {
    if (offset + 46 > centralEnd || buffer.readUInt32LE(offset) !== 0x02014b50) throw Error('Invalid ZIP entry');
    const flags = buffer.readUInt16LE(offset + 8), method = buffer.readUInt16LE(offset + 10);
    const size = buffer.readUInt32LE(offset + 24), compressed = buffer.readUInt32LE(offset + 20);
    const nameLength = buffer.readUInt16LE(offset + 28);
    const next = offset + 46 + nameLength + buffer.readUInt16LE(offset + 30) + buffer.readUInt16LE(offset + 32);
    if (next > centralEnd || flags & 1 || ![0, 8].includes(method)) throw Error('Unsupported ZIP');
    const name = buffer.subarray(offset + 46, offset + 46 + nameLength).toString('utf8');
    if (!/^(summary\.txt|manifest\.txt|logs\/[A-Za-z0-9_.-]+|evidence\/[A-Za-z0-9_.-]+)$/.test(name) || result.some(entry => entry.name === name)) throw Error('Unexpected or duplicate report entry');
    const local = buffer.readUInt32LE(offset + 42);
    if (local + 30 > buffer.length || buffer.readUInt32LE(local) !== 0x04034b50) throw Error('Invalid ZIP local entry');
    const start = local + 30 + buffer.readUInt16LE(local + 26) + buffer.readUInt16LE(local + 28);
    if (start + compressed > buffer.readUInt32LE(end + 16)) throw Error('Invalid ZIP data range');
    total += size;
    if (total > 64 * 1024 * 1024) throw Error('Expanded report exceeds 64 MiB');
    result.push({ name, size, compressed, method, start });
    offset = next;
  }
  if (offset !== centralEnd || result.filter(e => e.name === 'summary.txt').length !== 1) throw Error('Missing report summary');
  return result;
}

export function readEntry(buffer, entry, max = 1024 * 1024) {
  if (entry.size > max) return `[${entry.name}: ${entry.size} bytes; download ZIP to read full evidence]`;
  return readBytes(buffer, entry, max).toString('utf8');
}

function readBytes(buffer, entry, max = 64 * 1024 * 1024) {
  if (entry.size > max) throw Error('Entry too large');
  const input = buffer.subarray(entry.start, entry.start + entry.compressed);
  const decoded = entry.method === 8 ? inflateRawSync(input, { maxOutputLength: max }) : input;
  if (decoded.length !== entry.size) throw Error('Invalid ZIP entry length');
  return decoded;
}

export function preview(buffer) {
  const files = entries(buffer);
  const summary = readEntry(buffer, files.find(e => e.name === 'summary.txt'), 65536);
  const version = /^BILI DIAGNOSTIC REPORT v([12])\r?\n/.exec(summary)?.[1];
  if (!version) throw Error('Invalid BILI report');
  let manifest = null;
  if (version === '2') {
    const entry = files.find(e => e.name === 'manifest.txt');
    if (!entry) throw Error('Missing report manifest');
    manifest = readBytes(buffer, entry, 65536).toString('utf8');
    const records = manifest.split('\n').filter(line => line.startsWith('entry=')).map(line => {
      const match = /^entry=([^ ]+) bytes=(\d+)(?: lines=\d+)? sha256=([a-f0-9]{64})(?: .*)?$/.exec(line);
      if (!match) throw Error('Invalid manifest record');
      return { name: match[1], bytes: Number(match[2]), hash: match[3] };
    });
    if (records.length !== files.length - 1 || new Set(records.map(r => r.name)).size !== records.length) throw Error('Incomplete manifest');
    for (const record of records) {
      const file = files.find(e => e.name === record.name && e.name !== 'manifest.txt');
      if (!file || file.size !== record.bytes || createHash('sha256').update(readBytes(buffer, file)).digest('hex') !== record.hash) throw Error('Report integrity mismatch');
    }
  }
  const logs = files.filter(e => e.name.endsWith('.log')).slice(-4)
    .map(e => ({ name: e.name, text: readEntry(buffer, e).slice(-256 * 1024) }));
  const evidence = files.filter(e => e.name.startsWith('evidence/') && e.name.endsWith('.txt')).slice(-8)
    .map(e => ({ name: e.name, text: readEntry(buffer, e).slice(-128 * 1024) }));
  return { summary, logs, evidence, manifest, manifestVerified: version === '2', files: files.map(({ name, size }) => ({ name, size })) };
}
