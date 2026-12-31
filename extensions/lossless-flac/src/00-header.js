// ── 00-header.js ──
// Lossless FLAC for Myspoti (API v1)
// Multi-source Hi-Res / CD FLAC & 320k audio streaming and offline download extension.
// Runs inside Myspoti's Rhino 1.8.1 sandbox (`myspoti` global, synchronous I/O, no DOM/Node).
(function () {
  'use strict';

  var EXT_VERSION = '1.3.0';
  var DEFAULT_UA = 'LosslessFLAC-Myspoti/' + EXT_VERSION + ' (Android; Myspoti Extension API/1)';
  var STREAM_CACHE_MS = 180000;

  var BUDGET = {
    audio: 13200,
    patientAudio: 23000,
    ahead: 9500,
    download: 26500,
    trackinfo: 2200,
    page: 7500
  };

  var deadlineAt = 0;
  var aheadMode = false;
  var memStreamCache = {};
  var memCatalogCache = {};
  var recentStreamPick = {};

  function withBudget(ms, isAhead, fn) {
    var prevDeadline = deadlineAt;
    var prevAhead = aheadMode;
    deadlineAt = Date.now() + ms;
    aheadMode = !!isAhead;
    try {
      return fn();
    } finally {
      deadlineAt = prevDeadline;
      aheadMode = prevAhead;
    }
  }

  function timeLeft() {
    return deadlineAt ? deadlineAt - Date.now() : 30000;
  }

  function hasTime(minMs) {
    return timeLeft() >= (minMs || 1200);
  }

  function hostHas(feature) {
    var f = myspoti && myspoti.features;
    return !!(f && f.indexOf && f.indexOf(feature) >= 0);
  }

  function log(msg) {
    try {
      myspoti.log('[Lossless FLAC] ' + msg);
    } catch (e) {}
  }

  function appendDiag(kind, summary) {
    try {
      var list = myspoti.storage.get('diag.recent');
      if (!Array.isArray(list)) list = [];
      list.unshift({
        at: new Date().toISOString().substring(11, 19),
        kind: String(kind || 'info'),
        msg: String(summary || '').substring(0, 180)
      });
      if (list.length > 24) list.length = 24;
      myspoti.storage.set('diag.recent', list);
    } catch (e) {}
  }

  // ── Settings helpers ────────────────────────────────────────────────────────

  function rawSetting(key) {
    try {
      return myspoti.settings.get(key);
    } catch (e) {
      return undefined;
    }
  }

  function settingStr(key, fallback) {
    var v = rawSetting(key);
    if (v === undefined || v === null) return fallback || '';
    var s = String(v).trim();
    return s === '' && fallback !== undefined ? fallback : s;
  }

  function settingBool(key, fallback) {
    var v = rawSetting(key);
    if (v === undefined || v === null || v === '') return !!fallback;
    if (typeof v === 'boolean') return v;
    var s = String(v).toLowerCase().trim();
    if (s === 'true' || s === '1' || s === 'yes') return true;
    if (s === 'false' || s === '0' || s === 'no') return false;
    return !!fallback;
  }

  function settingList(key, fallbackCsv) {
    var raw = settingStr(key, fallbackCsv || '');
    if (!raw) return [];
    var parts = raw.split(/[\s,;]+/);
    var out = [];
    var seen = {};
    for (var i = 0; i < parts.length; i++) {
      var item = parts[i].trim();
      if (!item) continue;
      var k = item.toLowerCase();
      if (!seen[k]) {
        seen[k] = true;
        out.push(item);
      }
    }
    return out;
  }

  function settingUrlList(key) {
    var raw = settingStr(key, '');
    if (!raw) return [];
    var parts = raw.split(/[\s,\n]+/);
    var out = [];
    var seen = {};
    for (var i = 0; i < parts.length; i++) {
      var u = stripSlash(parts[i].trim());
      if (!/^https:\/\//i.test(u)) continue;
      var k = u.toLowerCase();
      if (!seen[k]) {
        seen[k] = true;
        out.push(u);
      }
    }
    return out;
  }

  function stripSlash(u) {
    return String(u || '').replace(/\/+$/, '');
  }

  function enc(s) {
    return encodeURIComponent(String(s == null ? '' : s));
  }

  function escHtml(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  function decodeXmlEntities(s) {
    return String(s == null ? '' : s)
      .replace(/&amp;/g, '&')
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>')
      .replace(/&quot;/g, '"')
      .replace(/&apos;/g, "'")
      .replace(/&#(\d+);/g, function (_, dec) {
        var n = parseInt(dec, 10);
        return isNaN(n) ? _ : String.fromCharCode(n);
      })
      .replace(/&#x([0-9a-fA-F]+);/g, function (_, hex) {
        var n = parseInt(hex, 16);
        return isNaN(n) ? _ : String.fromCharCode(n);
      });
  }

  // ── Instance & Provider Health / Cooldown Book ─────────────────────────────
  // Soft cooldown: 60s (HTTP 429, transient timeout, 5xx)
  // Hard cooldown: 600s (HTTP 401/403, invalid instance, repeated failure)

  var SOFT_COOLDOWN_MS = 60000;
  var HARD_COOLDOWN_MS = 600000;

  function getCooldownMap() {
    var m = myspoti.storage.get('health.cooldowns');
    return m && typeof m === 'object' ? m : {};
  }

  function saveCooldownMap(m) {
    var now = Date.now();
    var cleaned = {};
    var keys = Object.keys(m);
    for (var i = 0; i < keys.length && i < 80; i++) {
      var k = keys[i];
      if (m[k] && m[k].until > now) cleaned[k] = m[k];
    }
    myspoti.storage.set('health.cooldowns', cleaned);
  }

  function isCooledDown(key) {
    var m = getCooldownMap();
    var entry = m[key];
    var active = !!(entry && entry.until > Date.now());
    if (active) noteLookupSignal('cooldown');
    return active;
  }

  function markCooldown(key, durationMs, reason) {
    if (aheadMode) return;
    var m = getCooldownMap();
    m[key] = {
      until: Date.now() + Math.max(15000, Math.min(durationMs || SOFT_COOLDOWN_MS, 900000)),
      reason: String(reason || 'cooldown').substring(0, 80)
    };
    saveCooldownMap(m);
  }

  function markTransientCooldown(key, reason) {
    if (aheadMode) return;
    var m = getCooldownMap();
    var prev = m[key];
    var strikes = (prev && prev.strikes ? prev.strikes : 0) + 1;
    var steps = [15000, 45000, 120000];
    var wait = steps[Math.min(strikes - 1, steps.length - 1)];
    m[key] = {
      until: Date.now() + wait,
      strikes: strikes,
      reason: String(reason || 'transient').substring(0, 80)
    };
    saveCooldownMap(m);
  }

  function clearCooldown(key) {
    var m = getCooldownMap();
    if (m[key]) {
      delete m[key];
      saveCooldownMap(m);
    }
  }

  function clearAllCachesAndCooldowns() {
    memStreamCache = {};
    memCatalogCache = {};
    recentStreamPick = {};
    myspoti.storage.remove('health.cooldowns');
    myspoti.storage.remove('cache.trackinfo');
    myspoti.storage.remove('pool.accounts');
    myspoti.storage.remove('pool.discovery');
    appendDiag('reset', 'Cache e cooldown azzerati');
  }

  // ── Safe HTTP Client with Budget Clamping & Parallel Batch Support ──────────

  function retryAfterMs(headers) {
    if (!headers) return 0;
    for (var k in headers) {
      if (Object.prototype.hasOwnProperty.call(headers, k) && String(k).toLowerCase() === 'retry-after') {
        var raw = String(headers[k] || '').trim();
        if (/^\d+(?:\.\d+)?$/.test(raw)) return Math.max(0, Math.round(Number(raw) * 1000));
        var at = Date.parse(raw);
        return isNaN(at) ? 0 : Math.max(0, at - Date.now());
      }
    }
    return 0;
  }

  function headerValue(headers, name) {
    if (!headers) return '';
    var target = String(name || '').toLowerCase();
    for (var k in headers) {
      if (Object.prototype.hasOwnProperty.call(headers, k) && String(k).toLowerCase() === target) {
        return String(headers[k] || '');
      }
    }
    return '';
  }

  function shapeHttpReply(r) {
    if (!r || r.error != null) {
      return {
        status: 0,
        ok: false,
        text: '',
        json: null,
        headers: {},
        finalUrl: '',
        error: r ? String(r.error) : 'request failed',
        retryAfter: 0
      };
    }
    var parsed = null;
    if (r.body && r.body.length < 4 * 1024 * 1024) {
      var trimmed = r.body.trim();
      if (trimmed.charAt(0) === '{' || trimmed.charAt(0) === '[') {
        try {
          parsed = JSON.parse(trimmed);
        } catch (e) {
          parsed = null;
        }
      }
    }
    return {
      status: r.status || 0,
      ok: !!r.ok,
      text: r.body || '',
      bodyBase64: r.bodyBase64 || '',
      finalUrl: r.finalUrl || '',
      json: parsed,
      headers: r.headers || {},
      error: null,
      retryAfter: retryAfterMs(r.headers)
    };
  }

  function clampTimeout(requestedMs) {
    var want = requestedMs || 5000;
    var left = timeLeft();
    if (left < 1100) return 0;
    var maxSafe = Math.max(800, left - 350);
    return Math.min(want, maxSafe);
  }

  function buildHeaders(custom) {
    var h = {
      'Accept': 'application/json, text/plain, */*',
      'User-Agent': DEFAULT_UA
    };
    if (custom) {
      for (var k in custom) {
        if (Object.prototype.hasOwnProperty.call(custom, k) && custom[k] !== undefined && custom[k] !== null) {
          h[k] = String(custom[k]);
        }
      }
    }
    return h;
  }

  function httpCall(method, url, body, headers, timeoutMs, prefixBytes, maxRedirects) {
    var wait = clampTimeout(timeoutMs || 5000);
    if (!wait) {
      noteLookupSignal('budget-exhausted');
      return { status: 0, ok: false, text: '', json: null, headers: {}, finalUrl: '', error: 'budget exhausted', retryAfter: 0 };
    }
    try {
      var req = {
        url: url,
        method: method || 'GET',
        headers: buildHeaders(headers),
        body: body === undefined || body === null ? undefined : body,
        timeout: wait,
        responsePrefixBytes: prefixBytes
      };
      if (maxRedirects > 0 && hostHas('http.maxRedirects')) {
        req.maxRedirects = Math.min(3, maxRedirects);
      }
      var resp = myspoti.http.request(req);
      var reply = shapeHttpReply(resp);
      if (lookupSignals) {
        var status = Number(reply.status);
        if (status === 401 || status === 403) noteLookupSignal('http-' + status);
        else if (status === 429) noteLookupSignal('rate-limited');
        else if (status === 408 || status === 504) noteLookupSignal('http-timeout');
        else if (status >= 500 && status <= 599) noteLookupSignal('upstream-' + status);
        else if (status === 404 || status === 410) noteLookupSignal('endpoint-' + status);
        else if (!status) noteLookupSignal('transport-error');
        else if (status >= 200 && status < 300) noteLookupSignal('http-response');
        else noteLookupSignal('other-http-response');
      }
      return reply;
    } catch (e) {
      var message = String(e && e.message ? e.message : e);
      noteLookupSignal(/the data saver is on/i.test(message) ? 'app-data-saver' :
        /not in this extension.s network hosts/i.test(message) ? 'host-policy-refusal' :
        /timeout|timed out/i.test(message) ? 'transport-timeout' : 'transport-error');
      return {
        status: 0,
        ok: false,
        text: '',
        json: null,
        headers: {},
        finalUrl: '',
        error: String(e && e.message ? e.message : e),
        retryAfter: 0
      };
    }
  }

  function httpGet(url, headers, timeoutMs, prefixBytes, maxRedirects) {
    return httpCall('GET', url, undefined, headers, timeoutMs, prefixBytes, maxRedirects);
  }

  function httpPost(url, body, headers, timeoutMs) {
    return httpCall('POST', url, body, headers, timeoutMs);
  }

  /**
   * Sends up to 4 requests concurrently using Myspoti's `http.all` (falls back to sequential).
   */
  function httpBatch(requests, timeoutMs) {
    if (!requests || !requests.length) return [];
    var wait = clampTimeout(timeoutMs || 4500);
    if (!wait) return requests.map(function () { return shapeHttpReply({ error: 'budget exhausted' }); });
    var out = [];
    for (var offset = 0; offset < requests.length; offset += 4) {
      if (!hasTime(1200)) {
        for (var rIdx = offset; rIdx < requests.length; rIdx++) {
          out.push(shapeHttpReply({ error: 'budget exhausted' }));
        }
        break;
      }
      var slice = requests.slice(offset, offset + 4);
      var shaped = slice.map(function (req) {
        return {
          url: req.url,
          method: req.method || 'GET',
          headers: buildHeaders(req.headers),
          body: req.body === undefined || req.body === null ? undefined : req.body,
          timeout: clampTimeout(req.timeout || wait) || 800
        };
      });
      if (hostHas('http.all') && myspoti.http && myspoti.http.all) {
        try {
          var batchResp = myspoti.http.all(shaped);
          for (var j = 0; j < batchResp.length; j++) {
            out.push(shapeHttpReply(batchResp[j]));
          }
          continue;
        } catch (e) {}
      }
      for (var k = 0; k < shaped.length; k++) {
        out.push(httpCall(shaped[k].method, shaped[k].url, shaped[k].body, shaped[k].headers, shaped[k].timeout));
      }
    }
    return out;
  }
