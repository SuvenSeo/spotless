// ── 07-audio-other.js ──
  // ── Source 4: DEEZER (`DeezerInstances.kt`) ─────────────────────────────────

  function resolveDeezerCatalogTrack(track, forDownload) {
    var cacheKey = 'deezer:' + (track.uri || track.id || (track.artist + '::' + track.title)) + ':' + track.requestedIsrc + (forDownload ? ':dl' : ':st');
    if (memCatalogCache[cacheKey]) return memCatalogCache[cacheKey];

    // 1. Exact ISRC lookup on Deezer public API
    if (track.isrc && hasTime(1800)) {
      var rIsrc = httpGet('https://api.deezer.com/2.0/track/isrc:' + enc(track.isrc), null, 2800);
      if (rIsrc.ok && rIsrc.json && rIsrc.json.id && !rIsrc.json.error &&
          normalizedIsrc(rIsrc.json.isrc) === normalizedIsrc(track.isrc)) {
        var exact = {
          id: String(rIsrc.json.id),
          isrc: normalizedIsrc(rIsrc.json.isrc),
          isrcMatched: matchesRequestedIsrc(track, rIsrc.json.isrc)
        };
        memCatalogCache[cacheKey] = exact;
        return exact;
      }
    }

    // 2. Search fallback on Deezer public API
    if (!hasTime(1800)) return null;
    var queries = buildTrackSearchQueries(track);
    var q = queries[0] || ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    var rSearch = httpGet('https://api.deezer.com/search/track?q=' + enc(q) + '&limit=10', null, 2800);
    var list = rSearch.ok && rSearch.json && Array.isArray(rSearch.json.data) ? rSearch.json.data : [];
    var picked = pickBestCandidate(track, list, function (it) {
      if (!it || !it.id) return null;
      return {
        id: String(it.id),
        title: String(it.title || ''),
        artist: (it.artist && it.artist.name) ? String(it.artist.name) : '',
        album: (it.album && it.album.title) ? String(it.album.title) : '',
        durationSec: Number(it.duration || 0),
        isrc: it.isrc ? String(it.isrc).toUpperCase() : ''
      };
    }, forDownload);

    if (picked) {
      var res = {
        id: picked.id,
        isrc: picked.isrc || track.isrc || '',
        isrcMatched: matchesRequestedIsrc(track, picked.isrc)
      };
      memCatalogCache[cacheKey] = res;
      return res;
    }
    return null;
  }

  function resolveDeezerSource(track, wantTier, forDownload) {
    if (!settingBool('deezer_enabled', true) || !hasTime(2200)) return null;
    var userUrls = settingUrlList('deezer_instances');
    var discUrls = (!aheadMode && settingBool('pool_enabled', true)) ? (getPoolDiscovery(false).deezer || []) : [];
    var instances = orderHealthyUrls(userUrls.concat(discUrls), 'deezer_inst').slice(0, aheadMode ? 2 : 4);
    if (!instances.length) return null;

    var cat = resolveDeezerCatalogTrack(track, forDownload);
    if (!cat || (!cat.id && !cat.isrc)) return null;

    for (var i = 0; i < instances.length; i++) {
      if (!hasTime(2000)) break;
      var base = instances[i];
      var candidates = [];
      if (cat.isrc) candidates.push(base + '/stream/?isrc=' + enc(cat.isrc));
      if (cat.id) candidates.push(base + '/stream/' + enc(cat.id));

      for (var c = 0; c < candidates.length; c++) {
        if (!hasTime(1600)) break;
        var target = candidates[c];
        // First inspect with small Range request: instance may return direct audio bytes OR JSON `{ url }`
        var r = httpGet(target, { 'Range': 'bytes=0-511' }, 3400, 512, 3);
        if (!r.ok && r.status !== 206) continue;
        var ct = headerValue(r.headers, 'content-type').toLowerCase();

        if (ct.indexOf('application/json') >= 0 || (r.json && (r.json.url || (r.json.data && r.json.data.url)))) {
          var jObj = r.json;
          if (!jObj && r.text) {
            try { jObj = JSON.parse(r.text); } catch (e) { jObj = null; }
          }
          var indirectUrl = jObj && (jObj.url || jObj.stream_url || (jObj.data && jObj.data.url));
          if (indirectUrl && /^https?:\/\//i.test(indirectUrl)) {
            var probedIndirect = probeAudioStream(indirectUrl);
            if (probedIndirect) {
              clearCooldown('deezer_inst:' + base.toLowerCase());
              return {
                format: probedIndirect.format,
                url: probedIndirect.canonicalUrl || String(indirectUrl),
                bitDepth: probedIndirect.bitDepth,
                sampleRate: probedIndirect.sampleRate,
                provider: 'Deezer',
                isrcMatched: cat.isrcMatched
              };
            }
          }
          continue;
        }

        var rawBytes = r.bodyBase64 ? base64ToBytes(r.bodyBase64) : null;
        var body = r.text || '';
        var fmt = '';
        var streamInfo = rawBytes ? flacStreamInfoBytes(rawBytes) : flacStreamInfo(body);
        if (streamInfo) fmt = 'flac';
        else if ((rawBytes && rawBytes.length >= 3 && rawBytes[0] === 0x49 && rawBytes[1] === 0x44 && rawBytes[2] === 0x33) ||
          body.indexOf('ID3') === 0 || ct.indexOf('mpeg') >= 0 || ct.indexOf('mp3') >= 0) fmt = 'mp3';
        if (fmt) {
          clearCooldown('deezer_inst:' + base.toLowerCase());
          return {
            format: fmt,
            url: r.finalUrl || target,
            bitDepth: streamInfo ? streamInfo.bitDepth : undefined,
            sampleRate: streamInfo ? streamInfo.sampleRate : undefined,
            provider: 'Deezer',
            isrcMatched: cat.isrcMatched
          };
        }
      }
      markCooldown('deezer_inst:' + base.toLowerCase(), SOFT_COOLDOWN_MS, 'no playable stream');
    }
    return null;
  }

  // ── Source 5: JIOSAAVN (`SaavnService.kt` — DES-ECB 320 kbps AAC) ───────────

  var SAAVN_API = 'https://www.jiosaavn.com/api.php';

  function mapJioSaavnItem(it) {
    if (!it) return null;
    var more = it.more_info || {};
    if (more.rights && String(more.rights.code || '') === '1') return null;
    var encMedia = more.encrypted_media_url || it.encrypted_media_url || '';
    if (!encMedia) return null;
    var artistStr = '';
    if (more.artistMap && Array.isArray(more.artistMap.primary_artists) && more.artistMap.primary_artists.length) {
      artistStr = more.artistMap.primary_artists.map(function (a) { return decodeXmlEntities(a && a.name); }).filter(Boolean).join(', ');
    } else {
      artistStr = decodeXmlEntities(more.music || it.subtitle || '');
    }
    return {
      id: String(it.id || ''),
      title: decodeXmlEntities(it.title || it.song || ''),
      artist: artistStr,
      album: decodeXmlEntities(more.album || it.album || ''),
      durationSec: Number(more.duration || it.duration || 0),
      encryptedUrl: String(encMedia),
      has320: String(more['320kbps'] || '').toLowerCase() === 'true'
    };
  }

  function resolveJioSaavnSource(track, wantTier, forDownload) {
    if (!settingBool('jiosaavn_enabled', true) || !hasTime(2000)) return null;
    if (isCooledDown('provider:jiosaavn')) return null;

    var queries = buildTrackSearchQueries(track);
    var saavnHeaders = {
      'X-Forwarded-For': '49.36.0.1',
      'X-Real-IP': '49.36.0.1',
      'Accept-Language': 'en-IN,en;q=0.9'
    };

    var picked = null;
    for (var qi = 0; qi < queries.length && qi < 2; qi++) {
      if (!hasTime(1800)) break;
      var url = SAAVN_API + '?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&p=1&n=10&q=' + enc(queries[qi]);
      var r = httpGet(url, saavnHeaders, 3200);
      if (!r.ok || !r.json) {
        if (r.status >= 500 || r.status === 429) markCooldown('provider:jiosaavn', SOFT_COOLDOWN_MS, 'HTTP ' + r.status);
        break;
      }
      var results = Array.isArray(r.json.results) ? r.json.results : [];
      picked = pickBestCandidate(track, results, mapJioSaavnItem, forDownload);
      if (picked) break;
    }

    if (!picked || !picked.encryptedUrl) return null;

    var decrypted = saavnDecryptUrl(picked.encryptedUrl);
    if (!decrypted || !/^https?:\/\//i.test(decrypted)) return null;

    decrypted = decrypted.replace(/^http:\/\//i, 'https://');
    var wantHigh = wantTier !== 'LOW';
    var urlCandidates = [];
    if (wantHigh && picked.has320) {
      urlCandidates.push({ url: decrypted.replace(/_(?:96|160)\.mp4/i, '_320.mp4'), kbps: 320 });
    }
    var midUrl = /_96\.mp4/i.test(decrypted) ? decrypted.replace(/_96\.mp4/i, '_160.mp4') : decrypted;
    var midKbps = /_320\.mp4/i.test(midUrl) ? 320 : 160;
    if (!urlCandidates.length || urlCandidates[0].url !== midUrl) {
      urlCandidates.push({ url: midUrl, kbps: midKbps });
    }
    if (decrypted !== midUrl) {
      urlCandidates.push({ url: decrypted, kbps: 96 });
    }

    for (var ui = 0; ui < urlCandidates.length; ui++) {
      if (!hasTime(1500)) break;
      var cand = urlCandidates[ui];
      var saavnProbed = probeAudioStream(cand.url, null, 3200);
      if (saavnProbed && saavnProbed.format === 'm4a') {
        return {
          format: 'm4a',
          url: cand.url,
          kbps: cand.kbps,
          sizeHint: saavnProbed.totalBytes || undefined,
          provider: 'JioSaavn',
          matchedTrack: picked.artist + ' - ' + picked.title,
          isrcMatched: false
        };
      }
    }
    return null;
  }

  // ── Source 6: QQ MUSIC (`QqMusicApi.kt` + `QqMusicAudioProvider.kt`) ────────

  var QQ_MUSICU_URL = 'https://u.y.qq.com/cgi-bin/musicu.fcg';

  function qqGuid() {
    var g = myspoti.storage.get('qq.guid');
    if (!g) {
      g = String(Math.floor(1000000000 + Math.random() * 8999999999));
      myspoti.storage.set('qq.guid', g);
    }
    return String(g);
  }

  function qqComm() {
    var uin = settingStr('qqmusic_uin', '0').replace(/\D/g, '') || '0';
    var key = settingStr('qqmusic_key', '');
    var comm = {
      ct: 19,
      cv: 1859,
      uin: uin,
      format: 'json'
    };
    if (key) {
      comm.authst = key;
      comm.qq = uin;
    }
    return comm;
  }

  function resolveQqMusicSource(track, wantTier, forDownload) {
    if (!settingBool('qqmusic_enabled', true) || !hasTime(2400)) return null;
    if (isCooledDown('provider:qqmusic')) return null;

    var queries = buildTrackSearchQueries(track);
    var q = queries[0] || ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    var searchPayload = {
      comm: qqComm(),
      req: {
        module: 'music.search.SearchCgiService',
        method: 'DoSearchForQQMusicDesktop',
        param: {
          grp: 1,
          num_per_page: 10,
          page_num: 1,
          query: q,
          search_type: 0
        }
      }
    };
    var sr = httpPost(QQ_MUSICU_URL, searchPayload, {
      'Referer': 'https://y.qq.com/',
      'Origin': 'https://y.qq.com'
    }, 3200);
    if (!sr.ok || !sr.json || !sr.json.req || !sr.json.req.data || !sr.json.req.data.body) return null;

    var songList = (sr.json.req.data.body.song && Array.isArray(sr.json.req.data.body.song.list))
      ? sr.json.req.data.body.song.list : [];

    // Do not equate a missing payload, access gate or filtered response with absence.
    var qq = sr.json.req;
    var songPage = qq.data.body.song;
    if (sr.status === 200 && sr.json.code === 0 && qq.code === 0 && !sr.json.error && !qq.error &&
        qq.data.meta && qq.data.meta.sum === 0 && !qq.data.meta.hasMore && !qq.data.meta.next &&
        songPage && Array.isArray(songPage.list) && !songPage.list.length &&
        (songPage.total == null || songPage.total === 0) && !songPage.hasMore && !songPage.next) {
      return { outcome: 'not-found' };
    }
    var qqPick = function (it) {
      if (!it || !it.mid) return null;
      var singers = Array.isArray(it.singer)
        ? it.singer.map(function (s) { return s && s.name; }).filter(Boolean).join(', ')
        : '';
      var subTitle = it.subtitle ? (' (' + String(it.subtitle) + ')') : '';
      return {
        mid: String(it.mid),
        mediaMid: (it.file && it.file.media_mid) ? String(it.file.media_mid) : String(it.mid),
        title: String(it.title || it.name || '') + subTitle,
        artist: singers,
        album: (it.album && (it.album.title || it.album.name)) ? String(it.album.title || it.album.name) : '',
        durationSec: Number(it.interval || 0)
      };
    };
    var picked = pickBestCandidate(track, songList, qqPick, forDownload);
    if (!picked && queries[1] && hasTime(2600)) {
      searchPayload.req.param.query = queries[1];
      var srAlt = httpPost(QQ_MUSICU_URL, searchPayload, {
        'Referer': 'https://y.qq.com/',
        'Origin': 'https://y.qq.com'
      }, 3200);
      var altList = (srAlt.ok && srAlt.json && srAlt.json.req && srAlt.json.req.data &&
        srAlt.json.req.data.body && srAlt.json.req.data.body.song &&
        Array.isArray(srAlt.json.req.data.body.song.list)) ? srAlt.json.req.data.body.song.list : [];
      picked = pickBestCandidate(track, altList, qqPick, forDownload);
    }

    if (!picked || !hasTime(1800)) return null;

    var resId = picked.mediaMid || (picked.mid + picked.mid);
    var tiers = (wantTier === 'HIGH' || wantTier === 'small')
      ? [
          { prefix: 'M800', ext: '.mp3', format: 'mp3', kbps: 320 },
          { prefix: 'C400', ext: '.m4a', format: 'm4a', kbps: 192 },
          { prefix: 'M500', ext: '.mp3', format: 'mp3', kbps: 128 }
        ]
      : [
          { prefix: 'F000', ext: '.flac', format: 'flac' },
          { prefix: 'M800', ext: '.mp3', format: 'mp3', kbps: 320 },
          { prefix: 'C400', ext: '.m4a', format: 'm4a', kbps: 192 },
          { prefix: 'M500', ext: '.mp3', format: 'mp3', kbps: 128 }
        ];

    var uin = settingStr('qqmusic_uin', '0').replace(/\D/g, '') || '0';
    var filenames = tiers.map(function (t) { return t.prefix + resId + t.ext; });
    var songmids = tiers.map(function () { return picked.mid; });
    var songtypes = tiers.map(function () { return 0; });

    var vkeyPayload = {
      comm: qqComm(),
      req_0: {
        module: 'music.vkey.GetVkey',
        method: 'UrlGetVkey',
        param: {
          uin: uin,
          guid: qqGuid(),
          songmid: songmids,
          filename: filenames,
          songtype: songtypes,
          ctx: 0,
          loginflag: 1,
          platform: '20'
        }
      }
    };

    var vr = httpPost(QQ_MUSICU_URL, vkeyPayload, {
      'Referer': 'https://y.qq.com/',
      'Origin': 'https://y.qq.com'
    }, 3200);
    var vData = vr.ok && vr.json && vr.json.req_0 && vr.json.req_0.data;
    if (!vData || !Array.isArray(vData.midurlinfo)) return null;

    var sipList = Array.isArray(vData.sip) ? vData.sip : [];
    var hostBase = stripSlash(sipList[0] || 'https://isure.stream.qqmusic.qq.com').replace(/^http:\/\//i, 'https://');

    for (var i = 0; i < vData.midurlinfo.length && i < tiers.length; i++) {
      var info = vData.midurlinfo[i];
      var purl = info && info.purl ? String(info.purl) : '';
      if (!purl) continue;
      // Reject encrypted QMC containers (.mflac, .mgg) since Myspoti requires plain audio
      if (/\.(?:mflac|mgg|mmp4|mnac)/i.test(purl)) continue;
      var tier = tiers[i];
      var fullUrl = /^https?:\/\//i.test(purl) ? purl : (hostBase + '/' + purl.replace(/^\/+/, ''));
      var qqProbed = probeAudioStream(fullUrl, null, 3000);
      if (!qqProbed) continue;
      return {
        format: qqProbed.format,
        url: fullUrl,
        bitDepth: qqProbed.bitDepth,
        sampleRate: qqProbed.sampleRate,
        kbps: qqProbed.format === tier.format ? tier.kbps : undefined,
        sizeHint: qqProbed.totalBytes || undefined,
        provider: 'QQ Music',
        isrcMatched: false
      };
    }
    return null;
  }

  // ── Source 7: AMAZON MUSIC (`AmazonAudioProvider.kt` — Proxy Instances) ─────

  function resolveAmazonSource(track, wantTier, forDownload) {
    if (!settingBool('amazon_enabled', true) || !hasTime(2200)) return null;
    var userUrls = settingUrlList('amazon_instances');
    var poolAmz = (!aheadMode && settingBool('pool_enabled', true)) ? (getPoolAccounts(false).amazon || []) : [];

    var entries = userUrls.map(function (u) { return { baseUrl: u, bypassToken: '', turnstileJwt: '' }; });
    for (var p = 0; p < poolAmz.length; p++) {
      if (poolAmz[p] && poolAmz[p].baseUrl) entries.push(poolAmz[p]);
    }
    if (!entries.length) return null;

    var q = track.isrc || ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    var qual = (wantTier === 'HIGH' || wantTier === 'small') ? 'HIGH' : 'ULTRA_HD';

    for (var i = 0; i < entries.length && i < 3; i++) {
      if (!hasTime(2000)) break;
      var inst = entries[i];
      var base = stripSlash(inst.baseUrl);
      if (isCooledDown('amazon_inst:' + base.toLowerCase())) continue;

      var headers = {};
      if (inst.turnstileJwt && (!inst.expiresAt || inst.expiresAt > Date.now())) {
        headers['X-Turnstile-JWT'] = inst.turnstileJwt;
      }
      var tokenParam = inst.bypassToken ? ('&bypass_token=' + enc(inst.bypassToken)) : '';
      var endpoints = [
        base + '/api/v2/track/?q=' + enc(q) + '&intent=stream&quality=' + enc(qual) + tokenParam,
        base + '/api/track/?q=' + enc(q) + '&quality=' + enc(qual) + tokenParam
      ];

      for (var eIdx = 0; eIdx < endpoints.length; eIdx++) {
        if (!hasTime(1600)) break;
        var r = httpGet(endpoints[eIdx], headers, 3400);
        if (!r.ok || !r.json) continue;
        var d = r.json.data || r.json;
        // Skip CENC-encrypted streams (`decryption_key` non-empty) since Myspoti plays plain audio
        if (d.decryption_key || d.decryptionKey) continue;
        if (track.requestedIsrc && normalizedIsrc(d.isrc) && !matchesRequestedIsrc(track, d.isrc)) continue;
        if (!matchesRequestedIsrc(track, d.isrc) && (d.title || d.name)) {
          var metaOk = pickBestCandidate(track, [d], function (it) {
            return {
              title: it.title || it.name || '',
              artist: it.artist || it.artist_name || '',
              durationMs: (Number(it.duration_ms) || (Number(it.duration) ? Number(it.duration) * 1000 : 0)),
              isrc: it.isrc || ''
            };
          });
          if (!metaOk) continue;
        }
        var sUrl = d.stream_url || d.streamUrl || d.url || '';
        if (!sUrl || !/^https?:\/\//i.test(sUrl)) continue;
        var probed = probeAudioStream(sUrl);
        if (!probed) continue;
        clearCooldown('amazon_inst:' + base.toLowerCase());
        return {
          format: probed.format,
          url: String(sUrl),
          bitDepth: probed.format === 'flac' ? (probed.bitDepth || Number(d.bit_depth) || undefined) : undefined,
          sampleRate: probed.sampleRate || Number(d.sample_rate) || undefined,
          provider: 'Amazon Music',
          isrcMatched: matchesRequestedIsrc(track, d.isrc)
        };
      }
      markCooldown('amazon_inst:' + base.toLowerCase(), SOFT_COOLDOWN_MS, 'unavailable');
    }
    return null;
  }

  // ── Source 8: YOUTUBE MUSIC (`YTPlayerUtils.kt` InnerTube + Piped/Invidious) ─

  function parseYtDurationSec(txt) {
    var m = /(\d+):(\d{2})(?::(\d{2}))?/.exec(String(txt || ''));
    if (!m) return 0;
    if (m[3] !== undefined) return parseInt(m[1], 10) * 3600 + parseInt(m[2], 10) * 60 + parseInt(m[3], 10);
    return parseInt(m[1], 10) * 60 + parseInt(m[2], 10);
  }

  function extractYtSearchItems(node, out) {
    if (!node || typeof node !== 'object' || out.length >= 12) return;
    if (Array.isArray(node)) {
      for (var i = 0; i < node.length; i++) extractYtSearchItems(node[i], out);
      return;
    }
    var r = node.musicResponsiveListItemRenderer;
    if (r) {
      var vid = (r.playlistItemData && r.playlistItemData.videoId) || '';
      var cols = Array.isArray(r.flexColumns) ? r.flexColumns : [];
      var titleRuns = cols[0] && cols[0].musicResponsiveListItemFlexColumnRenderer &&
        cols[0].musicResponsiveListItemFlexColumnRenderer.text &&
        cols[0].musicResponsiveListItemFlexColumnRenderer.text.runs;
      var subRuns = cols[1] && cols[1].musicResponsiveListItemFlexColumnRenderer &&
        cols[1].musicResponsiveListItemFlexColumnRenderer.text &&
        cols[1].musicResponsiveListItemFlexColumnRenderer.text.runs;
      var title = Array.isArray(titleRuns) ? titleRuns.map(function (x) { return x && x.text; }).join('') : '';
      var artistParts = [];
      var albumStr = '';
      var durSec = 0;
      if (Array.isArray(subRuns)) {
        for (var s = 0; s < subRuns.length; s++) {
          var t = String((subRuns[s] && subRuns[s].text) || '').trim();
          if (!t || t === '•' || t === '·' || /^song$/i.test(t) || /^brano$/i.test(t) || /^video$/i.test(t)) continue;
          if (/^\d+:\d{2}(?::\d{2})?$/.test(t)) durSec = parseYtDurationSec(t);
          else if (!artistParts.length) artistParts.push(t);
          else if (!albumStr) albumStr = t;
        }
      }
      if (vid && title) {
        out.push({ id: String(vid), title: title, artist: artistParts.join(', '), album: albumStr, durationSec: durSec });
      }
      return;
    }
    for (var k in node) {
      if (Object.prototype.hasOwnProperty.call(node, k)) extractYtSearchItems(node[k], out);
    }
  }

  function resolveYoutubeVideoId(track, forDownload) {
    var cacheKey = 'ytvid:' + (track.uri || track.id || (track.artist + '::' + track.title)) + ':' + track.requestedIsrc + (forDownload ? ':dl' : ':st');
    if (memCatalogCache[cacheKey]) return memCatalogCache[cacheKey];
    if (!hasTime(1600)) return '';

    var sl = resolveSonglinkLinks(track);
    if (sl && sl.videoId) {
      memCatalogCache[cacheKey] = sl.videoId;
      return sl.videoId;
    }

    var queries = buildTrackSearchQueries(track);
    var q = queries[0] || ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    var body = {
      context: {
        client: {
          clientName: 'WEB_REMIX',
          clientVersion: '1.20260213.01.00',
          hl: 'it',
          gl: 'IT'
        }
      },
      query: q,
      // "EgWKAQIIAWoKEAkQBRAKEAMQBA==" = YouTube Music Songs filter chip
      params: 'EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D'
    };

    var r = httpPost('https://music.youtube.com/youtubei/v1/search?prettyPrint=false', body, {
      'Origin': 'https://music.youtube.com',
      'Referer': 'https://music.youtube.com/'
    }, 2800);
    if (!r.ok || !r.json) return '';

    var ytItems = [];
    extractYtSearchItems(r.json, ytItems);
    var picked = pickBestCandidate(track, ytItems, function (it) { return it; }, forDownload);
    if (picked && picked.id) {
      memCatalogCache[cacheKey] = picked.id;
      return picked.id;
    }
    // Never fall back to an unverified regex `videoId` if `pickBestCandidate` rejected all items!
    return '';
  }

  function resolveYoutubeInnerTubeStream(videoId, forDownload) {
    if (!videoId || !hasTime(2200) || isCooledDown('provider:yt_innertube')) return null;

    var ytHeaders = {
      'Content-Type': 'application/json',
      'Origin': 'https://music.youtube.com',
      'Referer': 'https://music.youtube.com/'
    };
      var reqs = [
      {
        url: 'https://music.youtube.com/youtubei/v1/player?prettyPrint=false',
        method: 'POST',
        headers: ytHeaders,
        timeout: 3200,
        body: JSON.stringify({
          videoId: videoId,
          context: {
            client: {
              clientName: 'ANDROID_VR',
              clientVersion: '1.65.10',
              osName: 'Android',
              osVersion: '12L',
              deviceMake: 'Oculus',
              deviceModel: 'Quest 3',
              androidSdkVersion: '32',
              gl: 'IT',
              hl: 'it'
            }
          }
        })
      },
      {
        url: 'https://music.youtube.com/youtubei/v1/player?prettyPrint=false',
        method: 'POST',
        headers: ytHeaders,
        timeout: 3200,
        body: JSON.stringify({
          videoId: videoId,
          context: {
            client: {
              clientName: 'IOS',
              clientVersion: '20.10.4',
              osName: 'iPhone',
              osVersion: '18.3.1.22D72',
              deviceMake: 'Apple',
              deviceModel: 'iPhone16,2',
              gl: 'IT',
              hl: 'it'
            }
          }
        })
      },
      {
        url: 'https://music.youtube.com/youtubei/v1/player?prettyPrint=false',
        method: 'POST',
        headers: ytHeaders,
        timeout: 3200,
        body: JSON.stringify({
          videoId: videoId,
          context: {
            client: {
              clientName: 'VISIONOS',
              clientVersion: '0.1',
              osName: 'visionOS',
              osVersion: '1.3.21O771',
              deviceMake: 'Apple',
              deviceModel: 'RealityDevice14,1',
              gl: 'IT',
              hl: 'it'
            }
          }
        })
      }
    ];

    var resps = httpBatch(reqs, 3400);
    var botBlocked = 0;
    for (var i = 0; i < resps.length; i++) {
      var r = resps[i];
      if (!r || !r.ok || !r.json) continue;
      var ps = r.json.playabilityStatus || {};
      if (ps.status === 'LOGIN_REQUIRED' || ps.status === 'UNPLAYABLE') {
        botBlocked++;
        continue;
      }
      var adaptive = (r.json.streamingData && Array.isArray(r.json.streamingData.adaptiveFormats))
        ? r.json.streamingData.adaptiveFormats : [];
      var audioFmts = adaptive.filter(function (f) {
        if (!f || !f.url) return false;
        var mt = String(f.mimeType || '').toLowerCase();
        if (mt.indexOf('audio/') !== 0) return false;
        if (forDownload && mt.indexOf('mp4') < 0 && mt.indexOf('m4a') < 0) return false;
        return true;
      });
      audioFmts.sort(function (a, b) {
        var aMp4 = String(a.mimeType || '').toLowerCase().indexOf('mp4') >= 0 ? 1 : 0;
        var bMp4 = String(b.mimeType || '').toLowerCase().indexOf('mp4') >= 0 ? 1 : 0;
        if (aMp4 !== bMp4) return bMp4 - aMp4;
        return Number(b.bitrate || 0) - Number(a.bitrate || 0);
      });
      if (audioFmts[0] && audioFmts[0].url && hasTime(1400)) {
        var chosen = audioFmts[0];
        var probed = probeAudioStream(String(chosen.url), null, 2800);
        if (probed && (probed.format === 'm4a' || (probed.format === 'webm' && !forDownload))) {
          clearCooldown('provider:yt_innertube');
          var isWebm = probed.format === 'webm' && !forDownload;
          return {
            format: isWebm ? 'webm' : 'm4a',
            url: String(chosen.url),
            sampleRate: parseInt(String(chosen.audioSampleRate || ''), 10) || undefined,
            kbps: Math.round(Number(chosen.bitrate || 128000) / 1000) || 128,
            sizeHint: parseInt(String(chosen.contentLength || probed.totalBytes || '0'), 10) || undefined,
            provider: 'YouTube Music',
            isrcMatched: false
          };
        }
      }
    }

    if (botBlocked === resps.length && resps.length > 0) {
      markCooldown('provider:yt_innertube', SOFT_COOLDOWN_MS, 'bot-gate');
    }
    return null;
  }

  function resolveYoutubeSource(track, wantTier, forDownload) {
    if (!settingBool('youtube_enabled', true) || !hasTime(2200)) return null;

    var videoId = resolveYoutubeVideoId(track, forDownload);
    if (!videoId) return null;

    // 1. Native InnerTube player clients (`ANDROID_VR` 1.65 + `IOS` + `VISIONOS`)
    var innerRes = resolveYoutubeInnerTubeStream(videoId, forDownload);
    if (innerRes) return innerRes;

    // 2. User-configured Piped / Invidious instances
    var instances = orderHealthyUrls(settingUrlList('piped_instances'), 'piped_inst').slice(0, 3);
    if (!instances.length) return null;

    for (var i = 0; i < instances.length; i++) {
      if (!hasTime(1800)) break;
      var base = instances[i];
      var r = httpGet(base + '/streams/' + enc(videoId), null, 3400);
      var streams = [];
      if (r.ok && r.json && Array.isArray(r.json.audioStreams)) {
        streams = r.json.audioStreams;
      } else if (hasTime(1600)) {
        var inv = httpGet(base + '/api/v1/videos/' + enc(videoId), null, 3400);
        if (inv.ok && inv.json && Array.isArray(inv.json.adaptiveFormats)) {
          streams = inv.json.adaptiveFormats;
        }
      }
      if (!streams.length) {
        markCooldown('piped_inst:' + base.toLowerCase(), SOFT_COOLDOWN_MS, 'no audioStreams');
        continue;
      }
      var m4aStreams = streams.filter(function (s) {
        var mt = String((s && (s.mimeType || s.type)) || '').toLowerCase();
        return s && s.url && (mt.indexOf('mp4') >= 0 || mt.indexOf('m4a') >= 0 || mt.indexOf('aac') >= 0);
      });
      m4aStreams.sort(function (a, b) {
        return Number(b.bitrate || 0) - Number(a.bitrate || 0);
      });
      if (m4aStreams[0] && m4aStreams[0].url) {
        var pStream = probeAudioStream(String(m4aStreams[0].url), null, 2800);
        if (!pStream || pStream.format !== 'm4a') continue;
        clearCooldown('piped_inst:' + base.toLowerCase());
        return {
          format: 'm4a',
          url: String(m4aStreams[0].url),
          kbps: Math.round(Number(m4aStreams[0].bitrate || 128000) / 1000) || 128,
          sizeHint: pStream.totalBytes || undefined,
          provider: 'YouTube / Piped',
          isrcMatched: false
        };
      }
    }
    return null;
  }

  // ── Source 9: NETEASE HI-RES / LOSSLESS FLAC (Zero-Config Primary FLAC) ─────

  var NETEASE_SEARCH_URL = 'https://music.163.com/api/cloudsearch/pc';
  var GDSTUDIO_API_URL = 'https://music-api.gdstudio.xyz/api.php';

  function mapNeteaseCloudItem(it) {
    if (!it || !it.id) return null;
    var artists = Array.isArray(it.ar)
      ? it.ar.map(function (a) { return a && a.name; }).filter(Boolean).join(', ')
      : (Array.isArray(it.artists)
        ? it.artists.map(function (a) { return typeof a === 'string' ? a : (a && a.name); }).filter(Boolean).join(', ')
        : '');
    var durMs = Math.max(0, Number(it.dt || it.duration || 0));
    var baseTitle = String(it.name || it.title || '');
    var aliases = (Array.isArray(it.alia) ? it.alia : []).concat(Array.isArray(it.tns) ? it.tns : [])
      .filter(function (v) { return typeof v === 'string' && v.length <= 160; }).slice(0, 8);
    return {
      id: String(it.id),
      title: baseTitle,
      aliases: aliases,
      artist: artists,
      album: (it.al && it.al.name) ? String(it.al.name) : String(it.album || ''),
      durationMs: durMs,
      durationSec: durMs > 0 ? Math.round(durMs / 1000) : 0,
      isrc: normalizedIsrc(it.isrc)
    };
  }

  function emptyNeteaseSearch(reply) {
    if (!reply || !reply.ok || reply.status !== 200 || !reply.json) return false;
    var data = reply.json;
    var result = data.result;
    // Do not turn auth failures, bad payloads, filtered candidates or an empty
    // list without an explicit success and zero count into catalog absence.
    return data.code === 200 && !data.error && !data.errors && data.success !== false &&
      (data.status === undefined || data.status === 200) && result && !result.error &&
      !result.hasMore && !result.more && !result.next && !data.more && !data.hasMore &&
      result.songCount === 0 && (result.songs === undefined ||
        (Array.isArray(result.songs) && result.songs.length === 0));
  }

  function rankTopCandidates(track, rawList, mapper, forDownload, limit) {
    if (!Array.isArray(rawList) || !rawList.length) return [];
    var scored = [];
    var seen = {};
    for (var i = 0; i < rawList.length; i++) {
      var mapped = mapper ? mapper(rawList[i]) : rawList[i];
      if (!mapped || !mapped.id || seen[mapped.id]) continue;
      var sc = scoreCandidate(track, mapped, forDownload);
      if (sc > 0) {
        seen[mapped.id] = 1;
        mapped._score = sc;
        scored.push(mapped);
      }
    }
    scored.sort(function (a, b) { return b._score - a._score; });
    return scored.slice(0, limit || 2);
  }

  function fetchGdStudioNeteaseUrl(songId, brCode) {
    var u = GDSTUDIO_API_URL + '?types=url&source=netease&id=' + enc(songId) + '&br=' + enc(brCode);
    var r = httpGet(u, { 'Accept': 'application/json' }, 3400);
    if ((!r.ok || !r.json) && (r.status === 0 || r.status >= 500) && hasTime(2600)) {
      r = httpGet(u, { 'Accept': 'application/json' }, 3400);
    }
    return r;
  }

  function resolveNeteaseSource(track, wantTier, forDownload) {
    if (!settingBool('netease_enabled', true) || !hasTime(2400)) return null;
    if (isCooledDown('provider:netease_gd')) return null;

    var queries = buildTrackSearchQueries(track);
    var primaryQ = queries[0] || ((track.title ? (track.title + ' ') : '') + (track.artist || '')).trim();
    if (!primaryQ) return null;

    var isrcCacheKey = 'isrc:' + (track.uri || track.id || (track.artist + '::' + track.title));
    if (!track.isrc && memCatalogCache[isrcCacheKey]) {
      track.isrc = memCatalogCache[isrcCacheKey];
    }

    var searchUrl = NETEASE_SEARCH_URL + '?s=' + enc(primaryQ) + '&type=1&limit=15&offset=0';
    var sr = null;
    if (forDownload && !track.isrc) {
      var dzUrl = 'https://api.deezer.com/search/track?q=' + enc(primaryQ) + '&limit=6';
      var batch = httpBatch([
        { url: searchUrl, headers: { 'Accept': 'application/json' }, timeout: 2800 },
        { url: dzUrl, headers: { 'Accept': 'application/json' }, timeout: 2400 }
      ], 3000);
      sr = batch[0];
      var dzResp = batch[1];
      if (dzResp && dzResp.ok && dzResp.json && Array.isArray(dzResp.json.data)) {
        var dzHit = pickBestCandidate(track, dzResp.json.data, function (d) {
          if (!d || !d.id) return null;
          return {
            id: String(d.id),
            title: String(d.title || ''),
            artist: (d.artist && d.artist.name) ? String(d.artist.name) : '',
            album: (d.album && d.album.title) ? String(d.album.title) : '',
            durationSec: Number(d.duration || 0),
            isrc: d.isrc ? String(d.isrc).toUpperCase() : ''
          };
        }, forDownload);
        if (dzHit && dzHit.isrc) {
          track.isrc = dzHit.isrc;
          memCatalogCache[isrcCacheKey] = dzHit.isrc;
        }
      }
    } else {
      // Real catalog replies can take 4+ seconds. Preserve the short prefetch/download
      // budgets; a foreground FLAC request explicitly opts in to waiting.
      sr = httpGet(searchUrl, { 'Accept': 'application/json' }, track.patientFlac && !forDownload ? 9500 : 4200);
    }

    var neteaseDenied = sr && (sr.status === 401 || sr.status === 403 || sr.status === 429);
    var rawSongs = (!neteaseDenied && sr && sr.ok && sr.json && sr.json.result && Array.isArray(sr.json.result.songs))
      ? sr.json.result.songs : [];
    var topCandidates = rankTopCandidates(track, rawSongs, mapNeteaseCloudItem, forDownload, 4);

    // Secondary query fallback (e.g. `<core> <artist>` when `<core> Live <artist>` only tagged live in album)
    var sr2 = null;
    if (!topCandidates.length && !neteaseDenied && queries[1] && hasTime(2600)) {
      sr2 = httpGet(NETEASE_SEARCH_URL + '?s=' + enc(queries[1]) + '&type=1&limit=15&offset=0', {
        'Accept': 'application/json'
      }, 3600);
      if (sr2.status !== 401 && sr2.status !== 403 && sr2.status !== 429) {
        var altSongs = (sr2.ok && sr2.json && sr2.json.result && Array.isArray(sr2.json.result.songs))
          ? sr2.json.result.songs : [];
        topCandidates = rankTopCandidates(track, altSongs, mapNeteaseCloudItem, forDownload, 4);
      }
    }

    // Fall back to GDStudio search only when NetEase transport failed or denied/rate-limited.
    if (!topCandidates.length && (!sr || !sr.ok) && hasTime(2400)) {
      var gdsSearch = httpGet(
        GDSTUDIO_API_URL + '?types=search&source=netease&name=' + enc(primaryQ) + '&count=12&pages=1',
        { 'Accept': 'application/json' },
        3600
      );
      if (gdsSearch.ok && Array.isArray(gdsSearch.json)) {
        topCandidates = rankTopCandidates(track, gdsSearch.json, mapNeteaseCloudItem, forDownload, 4);
      }
    }

    if (!topCandidates.length) {
      if (!neteaseDenied && emptyNeteaseSearch(sr) && (!queries[1] || emptyNeteaseSearch(sr2))) {
        return { outcome: 'not-found' };
      }
      if (sr && sr.ok && sr.json && sr.json.result && Array.isArray(sr.json.result.songs)) {
        noteLookupSignal('catalog-no-verified-match');
      }
      return null;
    }

    var wantLossy = wantTier === 'HIGH' || wantTier === 'small';
    var brParam = wantLossy ? '320' : '999';

    for (var cIdx = 0; cIdx < topCandidates.length; cIdx++) {
      if (!hasTime(1800)) break;
      var cand = topCandidates[cIdx];
      var ur = fetchGdStudioNeteaseUrl(cand.id, brParam);
      if (!ur || !ur.ok || !ur.json) {
        if (ur && (ur.status === 401 || ur.status === 403 || ur.status === 429)) {
          if (!aheadMode) {
            if (ur.status === 429) markCooldown('provider:netease_gd', Math.max(30000, ur.retryAfter || 60000), 'HTTP 429');
            else markTransientCooldown('provider:netease_gd', 'HTTP ' + ur.status);
          }
          break;
        }
        continue;
      }

      var streamUrl = String(ur.json.url || '').trim().replace(/^http:\/\//i, 'https://');
      if (!streamUrl || !/^https:\/\//i.test(streamUrl)) continue;

      var brKbps = Number(ur.json.br || 0);
      var byteSize = Number(ur.json.size || 0);

      // Guard against 30-second VIP trial clips.
      // GDStudio echoes `br: 999` (or `741`) as a tier sentinel for FLAC rather than the actual
      // average bitrate, so only run exact estSec upper-bound checks on lossy measured bitrates.
      var isFlacSentinel = brKbps === 999 || brKbps === 741 || brKbps > 400;
      if (byteSize > 0 && brKbps > 0 && !isFlacSentinel) {
        var estSec = (byteSize * 8) / (brKbps * 1000);
        if (track.durationSec >= 65 && estSec > 0 && estSec < 48) {
          continue;
        }
        if (track.durationSec > 0 && estSec > 0) {
          var dDiff = estSec - track.durationSec;
          if (forDownload) {
            if (dDiff < -5.2 || dDiff > 15.2) continue;
          } else if (Math.abs(dDiff) > 24) {
            continue;
          }
        }
      } else if (byteSize > 0 && track.durationSec >= 65) {
        // Lossless floor check (200 kbps): catches 30s VIP previews without dropping Hi-Res or quiet FLACs.
        var maxSecAtFloor = (byteSize * 8) / (200 * 1000);
        if (maxSecAtFloor < Math.max(48, track.durationSec - 15)) {
          continue;
        }
      }

      var probed = probeAudioStream(streamUrl, null, 3000);
      if (!probed) {
        noteLookupSignal('media-probe-failed');
        if (lookupSignals && lookupSignals.some(function (s) {
          return s === 'http-401' || s === 'http-403' || s === 'rate-limited';
        })) break;
        continue;
      }
      var fmt = probed.format;
      if (fmt !== 'flac' && fmt !== 'mp3' && fmt !== 'm4a') continue;
      // A lossy representation cannot win a FLAC-only request. Continue only within
      // the existing bounded, independently ranked list, never after an access denial.
      if (track.requireFlac && fmt !== 'flac') { noteLookupSignal('lossy-only'); continue; }

      clearCooldown('provider:netease_gd');
      var effBytes = byteSize || probed.totalBytes || 0;
      var effDurSec = cand.durationMs ? (cand.durationMs / 1000) : (track.durationSec || 0);
      var realKbps = (isFlacSentinel && effBytes > 0 && effDurSec > 0)
        ? Math.round((effBytes * 8) / (effDurSec * 1000))
        : (brKbps || undefined);
      return {
        format: fmt,
        url: probed.canonicalUrl || streamUrl,
        bitDepth: probed.bitDepth,
        sampleRate: probed.sampleRate,
        kbps: realKbps,
        sizeHint: effBytes || undefined,
        durationMs: cand.durationMs || track.durationMs || undefined,
        provider: 'NetEase',
        matchedTrack: cand.artist + ' - ' + cand.title + (cand.album ? (' [' + cand.album + ']') : ''),
        isrcMatched: matchesRequestedIsrc(track, cand.isrc)
      };
    }

    return null;
  }
