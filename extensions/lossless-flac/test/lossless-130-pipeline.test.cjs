const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');

const mainJs = fs.readFileSync(path.join(__dirname, '../main.js'), 'utf8');
const flacPrefixRaw = fs.readFileSync(path.join(__dirname, '../../../base/app/src/androidTest/assets/tone16.flac')).subarray(0, 42);

function loadHelpers(settings = {}, features = ['results', 'audio.quality', 'http.bodyBase64', 'http.maxRedirects']) {
  const marker = mainJs.indexOf('  // ── Hook: `audio-source`');
  assert.ok(marker > 0);
  const store = new Map();
  const calls = [];
  const ctx = {
    Math, Date, JSON, Object, Array, String, Number, Boolean, RegExp, Error,
    encodeURIComponent, decodeURIComponent, parseInt, parseFloat, isNaN,
    Buffer,
    myspoti: {
      features,
      provide() {}, on() {}, log() {}, notify() {},
      settings: { get: k => settings[k] },
      storage: { get: k => store.get(k), set: (k, v) => store.set(k, v), remove: k => store.delete(k) },
      util: { base64Encode: s => Buffer.from(s).toString('base64'), base64Decode: s => Buffer.from(s, 'base64').toString('utf8') },
      http: { request: req => { calls.push(req); return { status: 0, ok: false, headers: {}, body: '' }; } },
    },
  };
  const snippet = mainJs.slice(0, marker) +
    '\nreturn { scoreCandidate, normalizeTrackInput, normalizeMatchText, artistSimilarity, differentScripts, buildTrackSearchQueries, markTransientCooldown, markCooldown, getCooldownMap, clearCooldown, withBudget, probeAudioStream, resolveNeteaseSource, resolveMonochromeTracksSource };\n})();';
  const api = vm.runInNewContext(snippet, ctx);
  return { api, store, calls, ctx };
}

test('match_length_tolerance_sec governs non-ISRC duration checks instead of hidden 4-8s cap', () => {
  const track = { title: 'Test Song', artist: 'Test Artist', durationMs: 200000 };
  const h10 = loadHelpers({ strict_match: true, match_length_tolerance_sec: '10' });
  assert.ok(h10.api.scoreCandidate(h10.api.normalizeTrackInput(track), { title: 'Test Song', artist: 'Test Artist', durationSec: 209 }) > 0);
  assert.ok(h10.api.scoreCandidate(h10.api.normalizeTrackInput(track), { title: 'Test Song', artist: 'Test Artist', durationSec: 212 }) < 0);

  const h15 = loadHelpers({ strict_match: true, match_length_tolerance_sec: '15' });
  assert.ok(h15.api.scoreCandidate(h15.api.normalizeTrackInput(track), { title: 'Test Song', artist: 'Test Artist', durationSec: 213 }) > 0);
});

test('NFD accents fold, slash bands match, secondary billed artist matches, and Greek/Hebrew/Arabic/Thai trigger differentScripts', () => {
  const { api } = loadHelpers();
  assert.equal(api.normalizeMatchText('Cafe\u0301'), 'cafe');
  assert.ok(api.differentScripts('Hello', 'Μουσική'));
  assert.ok(api.differentScripts('Hello', 'שלום'));
  assert.ok(api.differentScripts('Hello', 'موسيقى'));
  assert.ok(api.differentScripts('Hello', 'เพลง'));

  const acdc = api.normalizeTrackInput({ title: 'Back in Black', artist: 'AC/DC', durationMs: 255000 });
  assert.ok(api.artistSimilarity(acdc, 'AC/DC') >= 0.9);
  assert.ok(api.artistSimilarity(acdc, 'AC DC') >= 0.9);

  const collab = api.normalizeTrackInput({ title: 'Duet', artist: 'Artist One', artists: ['Artist One', 'Artist Two'], durationMs: 200000 });
  assert.ok(api.artistSimilarity(collab, 'Artist Two') > 0);

  const qs = api.buildTrackSearchQueries(collab);
  assert.ok(qs.length >= 2);
});

test('aheadMode skips persistent cooldowns and foreground uses progressive backoff cleared on success', () => {
  const { api } = loadHelpers();
  api.withBudget(9000, true, () => {
    api.markCooldown('mono_v210:test', 300000, 'HTTP 503');
    api.markTransientCooldown('mono_v210:test', 'HTTP 0');
  });
  assert.equal(Object.keys(api.getCooldownMap()).length, 0);

  api.withBudget(9000, false, () => {
    api.markTransientCooldown('mono_v210:test', 'HTTP 0');
    const c1 = api.getCooldownMap()['mono_v210:test'];
    assert.equal(c1.strikes, 1);
    const d1 = c1.until - Date.now();
    assert.ok(d1 > 5000 && d1 <= 16000);

    api.markTransientCooldown('mono_v210:test', 'HTTP 0');
    assert.equal(api.getCooldownMap()['mono_v210:test'].strikes, 2);

    api.clearCooldown('mono_v210:test');
    assert.equal(api.getCooldownMap()['mono_v210:test'], undefined);
  });
});

test('GDStudio br=999 Hi-Res FLAC passes floor check while 30s VIP preview is rejected', () => {
  const makeNeteaseRig = (sizeBytes) => {
    const { api, ctx } = loadHelpers({ netease_enabled: true });
    ctx.myspoti.http.request = req => {
      if (req.url.includes('music.163.com')) {
        return {
          status: 200, ok: true, headers: {},
          body: JSON.stringify({
            code: 200,
            result: {
              songCount: 1,
              songs: [{ id: 42, name: 'HiRes Track', ar: [{ name: 'Artist' }], al: { name: 'Album' }, dt: 200000 }],
            },
          }),
        };
      }
      if (req.url.includes('gdstudio.xyz')) {
        return {
          status: 200, ok: true, headers: {},
          body: JSON.stringify({ url: 'https://m8.music.126.net/track.flac', br: 999, size: sizeBytes }),
        };
      }
      return {
        status: 206, ok: true,
        headers: { 'content-type': 'audio/flac', 'content-range': `bytes 0-41/${sizeBytes}` },
        body: '',
        bodyBase64: flacPrefixRaw.toString('base64'),
      };
    };
    return api;
  };

  const track = { id: 'sp1', title: 'HiRes Track', artist: 'Artist', durationMs: 200000, requireFlac: true };
  // ~70 MB 24-bit/96kHz FLAC for 200s (~2800 kbps): previously rejected by estSec with br=999!
  const hiRes = makeNeteaseRig(70 * 1024 * 1024);
  const okRes = hiRes.withBudget(15000, false, () => hiRes.resolveNeteaseSource(hiRes.normalizeTrackInput(track), 'HI_RES_LOSSLESS', false));
  assert.ok(okRes);
  assert.equal(okRes.format, 'flac');
  assert.ok(okRes.kbps > 2500);

  // ~750 KB 30s VIP clip for 200s song: still rejected by 200 kbps floor!
  const vip = makeNeteaseRig(750 * 1024);
  const vipRes = vip.withBudget(15000, false, () => vip.resolveNeteaseSource(vip.normalizeTrackInput(track), 'HI_RES_LOSSLESS', false));
  assert.equal(vipRes, null);
});

test('probeAudioStream forwards maxRedirects=3, captures finalUrl, and recognizes dfLa MP4-FLAC', () => {
  const { api, ctx } = loadHelpers();
  let seenReq = null;
  ctx.myspoti.http.request = req => {
    seenReq = req;
    const dfla = Buffer.concat([Buffer.from([0, 0, 0, 24]), Buffer.from('ftypdash'), Buffer.from('dfLa'), Buffer.alloc(26)]);
    return {
      status: 206, ok: true,
      finalUrl: 'https://cdn.monochrome.st/final/track.mp4',
      headers: { 'content-type': 'audio/mp4', 'content-range': 'bytes 0-41/15000000' },
      body: '',
      bodyBase64: dfla.toString('base64'),
    };
  };
  const info = api.withBudget(10000, false, () => api.probeAudioStream('https://apiv2.monochrome.st/default/track/1'));
  assert.equal(seenReq.maxRedirects, 3);
  assert.equal(info.format, 'flac');
  assert.equal(info.canonicalUrl, 'https://cdn.monochrome.st/final/track.mp4');
});

test('parallel racing runs in standard requireFlac mode when parallelFlac=true', () => {
  const hooks = {};
  const raced = [];
  const settings = { audio_priority: 'netease,tidal' };
  vm.runInNewContext(mainJs, {
    Math, Date, JSON, Object, Array, String, Number, Boolean, RegExp, Error,
    encodeURIComponent, decodeURIComponent, parseInt, parseFloat, isNaN,
    myspoti: {
      features: ['results', 'audio.quality', 'sources.race'],
      provide: (n, f) => { hooks[n] = f; },
      on() {}, log() {}, notify() {},
      settings: { get: k => settings[k] },
      storage: { get: () => undefined, set() {}, remove() {} },
      http: { request: () => ({ status: 0, ok: false, headers: {}, body: '' }) },
      sources: {
        race: (_hook, _query, lanes) => {
          raced.push(lanes);
          return { url: 'https://apiv2.monochrome.st/default/track/9', codec: 'flac', mimeType: 'audio/flac', _raceProvider: 'tidal' };
        },
      },
    },
  });
  const out = hooks['audio-source']({ id: 'x', title: 'Song', artist: 'Artist', durationMs: 200000, requireFlac: true, patientFlac: false, parallelFlac: true });
  assert.equal(out.codec, 'flac');
  assert.deepEqual(JSON.parse(JSON.stringify(raced)), [['netease', 'tidal']]);
});
