const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

function buildFlacHeader({ sampleRate = 96000, channels = 2, bitDepth = 24, totalSamples = 1000000 } = {}) {
  const buf = Buffer.alloc(42, 0);
  buf.write('fLaC', 0, 'ascii');
  buf[4] = 0x80; // last=1, type=0 (STREAMINFO)
  buf[5] = 0; buf[6] = 0; buf[7] = 34; // length = 34 bytes
  // Bytes 8..11: min/max block size (4096)
  buf[8] = 0x10; buf[9] = 0x00;
  buf[10] = 0x10; buf[11] = 0x00;
  // Bytes 18..25: 20-bit sampleRate, 3-bit channels-1, 5-bit bitDepth-1, 36-bit totalSamples
  buf[18] = (sampleRate >> 12) & 0xff;
  buf[19] = (sampleRate >> 4) & 0xff;
  buf[20] = ((sampleRate & 0x0f) << 4) | ((channels - 1) << 1) | (((bitDepth - 1) >> 4) & 1);
  buf[21] = (((bitDepth - 1) & 0x0f) << 4) | Math.floor(totalSamples / 0x100000000);
  buf[22] = (totalSamples >>> 24) & 0xff;
  buf[23] = (totalSamples >>> 16) & 0xff;
  buf[24] = (totalSamples >>> 8) & 0xff;
  buf[25] = totalSamples & 0xff;
  return buf;
}

function loadHelpers(customRandom) {
  const mainJs = fs.readFileSync(path.resolve(__dirname, '..', 'main.js'), 'utf8');
  const marker = mainJs.lastIndexOf('})();');
  assert.ok(marker > 0, 'expected closing IIFE marker in main.js');
  const instrumented =
    mainJs.slice(0, marker) +
    '\n  globalThis.__testExports = { randomHex, normalizeMatchText, flacStreamInfoBytes };\n' +
    mainJs.slice(marker);
  const sandbox = {
    myspoti: {
      features: customRandom ? ['http.bodyBase64', 'util.randomHex'] : [],
      provide: () => {},
      on: () => {},
      notify: () => {},
      util: { randomHex: customRandom },
      http: { request: () => ({ status: 0, ok: false, headers: {}, body: '' }) },
      log: () => {},
      settings: { get: () => undefined },
      storage: { get: () => null, set: () => {}, remove: () => {} },
    },
  };
  sandbox.globalThis = sandbox;
  vm.runInNewContext(instrumented, sandbox, { filename: 'main.js' });
  return sandbox.__testExports;
}

test('randomHex delegates to myspoti.util.randomHex when present', () => {
  const called = [];
  const { randomHex } = loadHelpers((n) => {
    called.push(n);
    return 'ab'.repeat(n);
  });
  assert.equal(randomHex(8), 'ab'.repeat(8));
  assert.deepEqual(called, [8]);
});

test('normalizeMatchText preserves Latin Extended, Greek, Hebrew, Arabic, and Thai scripts', () => {
  const { normalizeMatchText } = loadHelpers();
  assert.equal(normalizeMatchText('Café Résumé'), 'cafe resume');
  assert.equal(normalizeMatchText('Straße Ø'), 'strasse o');
  assert.match(normalizeMatchText('Μουσική'), /μουσικη/i);
  assert.match(normalizeMatchText('שלום'), /שלום/);
  assert.match(normalizeMatchText('موسيقى'), /موسيقى/);
  assert.match(normalizeMatchText('เพลง'), /เพลง/);
});

test('flacStreamInfoBytes parses raw high-bit bytes without UTF-8 loss', () => {
  const { flacStreamInfoBytes } = loadHelpers();
  const buf = buildFlacHeader({ sampleRate: 96000, channels: 2, bitDepth: 24, totalSamples: 1000000 });
  const info = flacStreamInfoBytes(Array.from(buf));
  assert.deepEqual(
    { format: info.format, sampleRate: info.sampleRate, bitDepth: info.bitDepth },
    { format: 'flac', sampleRate: 96000, bitDepth: 24 },
  );
});

test('audio-source parses bodyBase64 prefix with high bytes > 0x7F intact', () => {
  const mainJs = fs.readFileSync(path.resolve(__dirname, '..', 'main.js'), 'utf8');
  const header = buildFlacHeader({ sampleRate: 96000, channels: 2, bitDepth: 24, totalSamples: 19200000 });
  const hooks = {};
  const settings = { audio_priority: 'tidal', netease_enabled: false, pool_enabled: false, monochrome_url: 'https://fixture.example.org' };
  vm.runInNewContext(mainJs, {
    myspoti: {
      features: ['results', 'audio.quality', 'sources.race', 'http.bodyBase64'],
      provide: (k, f) => { hooks[k] = f; },
      on() {},
      notify() {},
      log() {},
      settings: { get: (k) => settings[k] },
      storage: { get: () => undefined, set() {} },
      http: {
        request: (r) => {
          if (new URL(r.url).pathname === '/search/tracks') {
            return {
              status: 200,
              ok: true,
              headers: {},
              body: JSON.stringify({
                tracks: [{ trackId: '42', title: 'HiRes Fixture', artistNames: ['Tester'], duration: 200000, isrc: 'USXX10000042' }],
              }),
            };
          }
          // Intentionally corrupt UTF-8 body so only bodyBase64 yields the true 96kHz/24-bit header.
          return {
            status: 200,
            ok: true,
            headers: { 'content-type': 'audio/flac', 'content-length': '25000000' },
            body: 'corrupted-utf8',
            bodyBase64: header.toString('base64'),
          };
        },
      },
    },
  });
  const res = hooks['audio-source']({
    id: 'fixture-b64',
    title: 'HiRes Fixture',
    artist: 'Tester',
    durationMs: 200000,
    isrc: 'USXX10000042',
    requireFlac: true,
    patientFlac: true,
  });
  assert.equal(res.codec, 'flac');
  assert.equal(res.sampleRate, 96000);
  assert.equal(res.bitDepth, 24);
});
