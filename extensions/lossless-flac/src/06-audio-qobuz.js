// ── 06-audio-qobuz.js ──
  // ── Source 2: QOBUZ (`QobuzAudioProvider.kt`) & Source 3: QOBUZ BACKUP ──────

  var QOBUZ_API_BASE = 'https://www.qobuz.com/api.json/0.2';
  var QOBUZ_DEFAULT_APP_ID = '712109809';
  var QOBUZ_ALT_APP_ID = '798273057';
  var QOBUZ_DEFAULT_SECRET = '589be88e4538daea11f509d29e4a23b1';

  function qobuzFormatOrder(wantTier) {
    if (wantTier === 'HIGH' || wantTier === 'small') return [5, 6];
    if (wantTier === 'LOSSLESS' || wantTier === 'cd') return [6, 5];
    return [27, 7, 6, 5];
  }

  function resolveQobuzDirectWithCreds(track, cred, label, wantTier, forDownload) {
    if (!cred || !cred.appId || !cred.appSecret || !cred.token || !hasTime(2200)) return null;
    var q = track.isrc || ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    var headers = {
      'X-App-Id': cred.appId,
      'X-User-Auth-Token': cred.token
    };
    var searchResp = httpGet(QOBUZ_API_BASE + '/track/search?query=' + enc(q) + '&limit=8', headers, 3200);
    var items = searchResp.ok && searchResp.json && searchResp.json.tracks && Array.isArray(searchResp.json.tracks.items)
      ? searchResp.json.tracks.items : [];
    if (!items.length && track.isrc && hasTime(2000)) {
      var fallbackQ = ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
      var sr2 = httpGet(QOBUZ_API_BASE + '/track/search?query=' + enc(fallbackQ) + '&limit=8', headers, 3000);
      items = sr2.ok && sr2.json && sr2.json.tracks && Array.isArray(sr2.json.tracks.items) ? sr2.json.tracks.items : [];
    }

    var picked = pickBestCandidate(track, items, function (it) {
      if (!it || !it.id || it.streamable === false) return null;
      var performer = (it.performer && it.performer.name) || (it.album && it.album.artist && it.album.artist.name) || '';
      var titleFull = String(it.title || '') + (it.version ? (' (' + it.version + ')') : '');
      return {
        id: String(it.id),
        title: titleFull,
        artist: performer,
        album: (it.album && it.album.title) ? String(it.album.title) : '',
        durationSec: Number(it.duration || 0),
        isrc: it.isrc ? String(it.isrc).toUpperCase() : ''
      };
    }, forDownload);

    if (!picked) return null;
    var isrcMatched = matchesRequestedIsrc(track, picked.isrc);
    var formats = qobuzFormatOrder(wantTier);

    for (var i = 0; i < formats.length; i++) {
      if (!hasTime(1500)) break;
      var fmt = formats[i];
      var ts = Math.floor(Date.now() / 1000).toString();
      var sigRaw = 'trackgetFileUrlformat_id' + fmt + 'intentstreamtrack_id' + picked.id + ts + cred.appSecret;
      var sig = myspoti.util.md5(sigRaw);
      var fileUrl = QOBUZ_API_BASE + '/track/getFileUrl?request_ts=' + enc(ts) +
        '&request_sig=' + enc(sig) +
        '&track_id=' + enc(picked.id) +
        '&format_id=' + enc(fmt) +
        '&intent=stream';
      var fr = httpGet(fileUrl, headers, 3400);
      if (fr.status === 401 || fr.status === 403) return { authFailed: true, status: fr.status };
      if (!fr.ok || !fr.json || !fr.json.url) continue;
      if (fr.json.sample === true) continue;

      var mime = String(fr.json.mime_type || '').toLowerCase().split(';')[0].trim();
      var isMp3 = mime === 'audio/mpeg' || mime === 'audio/mp3';
      if (!isMp3 && mime !== 'audio/flac' && mime !== 'audio/x-flac') continue;
      var bitDepth = Number(fr.json.bit_depth) || undefined;
      var sampleRate = Number(fr.json.sampling_rate) || undefined;
      if (sampleRate && sampleRate < 1000) sampleRate = Math.round(sampleRate * 1000);
      return {
        format: isMp3 ? 'mp3' : 'flac',
        url: String(fr.json.url),
        bitDepth: isMp3 ? undefined : bitDepth,
        sampleRate: sampleRate,
        provider: label,
        isrcMatched: isrcMatched
      };
    }
    return null;
  }

  function resolveQobuzFromInstances(track, wantTier, forDownload) {
    var userUrls = settingUrlList('qobuz_instances');
    var discUrls = (!aheadMode && settingBool('pool_enabled', true)) ? (getPoolDiscovery(false).qobuz || []) : [];
    var instances = orderHealthyUrls(userUrls.concat(discUrls), 'qobuz_inst').slice(0, aheadMode ? 2 : 4);
    if (!instances.length || !hasTime(2400)) return null;

    var q = track.isrc || ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    var formats = qobuzFormatOrder(wantTier);

    for (var i = 0; i < instances.length; i++) {
      if (!hasTime(2200)) break;
      var base = instances[i];
      var sr = httpGet(base + '/api/get-music?q=' + enc(q) + '&offset=0', null, 3200);
      if (!sr.ok || !sr.json) {
        markCooldown('qobuz_inst:' + base.toLowerCase(), SOFT_COOLDOWN_MS, 'HTTP ' + sr.status);
        continue;
      }
      var tracksNode = (sr.json.data && sr.json.data.tracks) || sr.json.tracks || sr.json;
      var items = Array.isArray(tracksNode) ? tracksNode : (tracksNode && Array.isArray(tracksNode.items) ? tracksNode.items : []);
      var picked = pickBestCandidate(track, items, function (it) {
        if (!it || !it.id) return null;
        var perf = (it.performer && it.performer.name) || (it.artist && it.artist.name) || it.artist || '';
        return {
          id: String(it.id),
          title: String(it.title || '') + (it.version ? (' (' + it.version + ')') : ''),
          artist: String(perf),
          album: (it.album && it.album.title) ? String(it.album.title) : String(it.album || ''),
          durationSec: Number(it.duration || 0),
          isrc: it.isrc ? String(it.isrc).toUpperCase() : ''
        };
      }, forDownload);
      if (!picked) continue;

      for (var fIdx = 0; fIdx < formats.length; fIdx++) {
        if (!hasTime(1600)) break;
        var qual = formats[fIdx];
        var dr = httpGet(base + '/api/download-music?track_id=' + enc(picked.id) + '&quality=' + enc(qual), null, 3500);
        if (!dr.ok || !dr.json) continue;
        var streamObj = dr.json.data || dr.json;
        var sUrl = streamObj && (streamObj.url || streamObj.stream_url);
        if (!sUrl || streamObj.sample === true) continue;
        // A requested tier or a URL suffix is not evidence of the actual codec.
        var probed = probeAudioStream(String(sUrl));
        if (!probed) continue;
        clearCooldown('qobuz_inst:' + base.toLowerCase());
        return {
          format: probed.format,
          url: String(sUrl),
          bitDepth: probed.bitDepth,
          sampleRate: probed.sampleRate,
          provider: 'Qobuz Proxy',
          isrcMatched: matchesRequestedIsrc(track, picked.isrc)
        };
      }
    }
    return null;
  }

  function resolveQobuzSource(track, wantTier, forDownload) {
    if (!settingBool('qobuz_enabled', true) || !hasTime(2200)) return null;

    // 1. User Qobuz Direct Credentials (built-in App ID / Secret fallback when only User Token is set)
    var uToken = settingStr('qobuz_user_token', '');
    var uAppId = settingStr('qobuz_app_id', '') || QOBUZ_DEFAULT_APP_ID;
    var uSecret = settingStr('qobuz_app_secret', '') || QOBUZ_DEFAULT_SECRET;
    if (uToken) {
      var uRes = resolveQobuzDirectWithCreds(track, {
        appId: uAppId,
        appSecret: uSecret,
        token: uToken
      }, 'Qobuz Account', wantTier, forDownload);
      if ((!uRes || uRes.authFailed) && !settingStr('qobuz_app_id', '') && hasTime(2000)) {
        uRes = resolveQobuzDirectWithCreds(track, {
          appId: QOBUZ_ALT_APP_ID,
          appSecret: uSecret,
          token: uToken
        }, 'Qobuz Account', wantTier, forDownload);
      }
      if (uRes && !uRes.authFailed) return uRes;
    }

    // 2. Cloud Pool Qobuz Accounts
    var poolQ = getPoolAccounts(false).qobuz || [];
    for (var i = 0; i < poolQ.length && i < 3; i++) {
      if (!hasTime(2000)) break;
      var acc = poolQ[i];
      if (isCooledDown('pool.qobuz:' + acc.id)) continue;
      var pRes = resolveQobuzDirectWithCreds(track, acc, 'Qobuz Pool', wantTier, forDownload);
      if (pRes && pRes.authFailed) {
        markCooldown('pool.qobuz:' + acc.id, HARD_COOLDOWN_MS, 'HTTP ' + pRes.status);
        continue;
      }
      if (pRes) return pRes;
    }

    // 3. Qobuz Proxy Instances
    return resolveQobuzFromInstances(track, wantTier, forDownload);
  }

  // ── Source 3: QOBUZ BACKUP (`QobuzBackupProvider.kt` — `mls.kouzu.in`) ──────

  function resolveQobuzBackupSource(track, wantTier, forDownload) {
    if (!settingBool('qobuz_backup_enabled', false) || !hasTime(2400)) return null;
    var rawBase = settingStr('qobuz_backup_url', 'https://mls.kouzu.in');
    var base = stripSlash(rawBase.replace(/mlc-ytify\.kouzu\.in/i, 'mls.kouzu.in'));
    if (!base || isCooledDown('qobuz_backup:' + base.toLowerCase())) return null;

    var muzoHeaders = { 'x-request-source': 'muzo' };
    var q = ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    var sr = httpGet(base + '/api/search?q=' + enc(q) + '&limit=16', muzoHeaders, 3000);
    if (!sr.ok || !sr.json) {
      markCooldown('qobuz_backup:' + base.toLowerCase(), sr.status === 404 ? HARD_COOLDOWN_MS : SOFT_COOLDOWN_MS, 'HTTP ' + sr.status);
      return null;
    }

    var results = Array.isArray(sr.json) ? sr.json : (sr.json.results || sr.json.items || sr.json.data || []);
    var picked = pickBestCandidate(track, results, function (it) {
      if (!it) return null;
      var id = it.id || it.videoId || '';
      if (!id) return null;
      var artistStr = Array.isArray(it.artists)
        ? it.artists.map(function (a) { return typeof a === 'string' ? a : (a && a.name); }).filter(Boolean).join(', ')
        : String(it.artist || it.author || it.uploader || '');
      return {
        id: String(id),
        title: String(it.title || it.name || ''),
        artist: artistStr,
        durationSec: Number(it.duration || it.lengthSeconds || 0),
        isrc: it.isrc ? String(it.isrc).toUpperCase() : ''
      };
    }, forDownload);

    if (!picked || !hasTime(1800)) return null;

    var st = httpGet(base + '/api/stream?id=' + enc(picked.id), muzoHeaders, 3400);
    if (!st.ok || !st.json) return null;
    var streamUrl = st.json.flac || st.json.lossless || st.json.url || (st.json.data && st.json.data.url) || '';
    if (!streamUrl) return null;

    var probed = probeAudioStream(streamUrl);
    if (!probed) return null;
    clearCooldown('qobuz_backup:' + base.toLowerCase());
    return {
      format: probed.format,
      url: String(streamUrl),
      bitDepth: probed.bitDepth,
      sampleRate: probed.sampleRate,
      provider: 'Qobuz Backup',
      isrcMatched: matchesRequestedIsrc(track, picked.isrc)
    };
  }
