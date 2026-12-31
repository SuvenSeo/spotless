// ── 05-audio-tidal.js ──
  // ── Source 1: TIDAL (`TidalAccountManager.kt` + `TidalAudioProvider.kt`) ────

  var TIDAL_PUBLIC_TOKEN = '49YxDN9a2aFV6RTG';
  // Tidal's own apps' credentials are not shipped here: the user brings a client id and secret of
  // their own (Settings), and the account path stays off until they do. Everything else — the
  // keyless sources and instances — works without them.
  // Read when used, never cached at load: settings change while the app runs.
  function tidalClientId() { return settingStr('tidal_client_id', ''); }
  function tidalClientSecret() { return settingStr('tidal_client_secret', ''); }
  function tidalHasClient() { return !!(tidalClientId() && tidalClientSecret()); }
  var TIDAL_PKCE_REDIRECT_URI = 'https://tidal.com/android/login/auth';
  var TIDAL_AUTH_ENDPOINT = 'https://login.tidal.com/authorize';
  var TIDAL_TOKEN_ENDPOINT = 'https://auth.tidal.com/v1/oauth2/token';
  var TIDAL_API_BASE = 'https://api.tidal.com/v1';

  function startTidalPkceLogin() {
    if (!tidalHasClient()) return { ok: false, message: 'Set a Tidal client id and secret in this extension\'s settings first' };
    var pair = pkcePair();
    var uniqueKey = randomHex(8);
    var authUrl = TIDAL_AUTH_ENDPOINT +
      '?response_type=code' +
      '&redirect_uri=' + enc(TIDAL_PKCE_REDIRECT_URI) +
      '&client_id=' + enc(tidalClientId()) +
      '&lang=EN&appMode=android' +
      '&client_unique_key=' + enc(uniqueKey) +
      '&code_challenge=' + enc(pair.challenge) +
      '&code_challenge_method=S256' +
      '&restrict_signup=true';
    var authId = myspoti.auth.open({
      url: authUrl,
      callback: TIDAL_PKCE_REDIRECT_URI,
      hidden: false
    });
    myspoti.storage.set('tidal.pkce', {
      authId: authId,
      verifier: pair.verifier,
      uniqueKey: uniqueKey,
      at: Date.now()
    });
    appendDiag('tidal', 'Avviato login OAuth2 PKCE Tidal');
    return { ok: true, authId: authId, url: authUrl };
  }

  function exchangeTidalCallbackUrl(callbackUrl) {
    var pkce = myspoti.storage.get('tidal.pkce');
    if (!pkce || !pkce.verifier) return { ok: false, message: 'Sessione PKCE non trovata' };
    var codeMatch = /[?&]code=([^&#]+)/.exec(String(callbackUrl || ''));
    if (!codeMatch) return { ok: false, message: 'Nessun codice OAuth nell\'URL di ritorno' };
    var code = '';
    try { code = decodeURIComponent(codeMatch[1]); } catch (e) { code = codeMatch[1]; }

    var form = myspoti.query({
      code: code,
      client_id: tidalClientId(),
      client_secret: tidalClientSecret(),
      grant_type: 'authorization_code',
      redirect_uri: TIDAL_PKCE_REDIRECT_URI,
      scope: 'r_usr+w_usr+w_sub',
      code_verifier: pkce.verifier,
      client_unique_key: pkce.uniqueKey
    });
    var r = httpPost(TIDAL_TOKEN_ENDPOINT, form, {
      'Content-Type': 'application/x-www-form-urlencoded'
    }, 8000);
    if (!r.ok || !r.json || !r.json.access_token) {
      return { ok: false, message: 'Scambio token Tidal fallito (HTTP ' + r.status + ')' };
    }
    var user = r.json.user || {};
    var session = {
      accessToken: r.json.access_token,
      refreshToken: r.json.refresh_token || '',
      expiresAt: Date.now() + (Number(r.json.expires_in || 3600) * 1000),
      userId: user.userId || 0,
      username: user.username || user.email || '',
      countryCode: user.countryCode || settingStr('tidal_country', 'IT') || 'IT',
      flow: 'pkce'
    };
    myspoti.storage.set('tidal.session', session);
    myspoti.storage.remove('tidal.pkce');
    appendDiag('tidal', 'Account Tidal collegato (' + (session.username || session.countryCode) + ')');
    return { ok: true, message: 'Account Tidal collegato con successo', session: session };
  }

  function refreshTidalToken(refreshToken, flow) {
    if (!refreshToken || !hasTime(2500)) return null;
    if (isCooledDown('tidal.refresh')) return null;
    var isPkce = flow !== 'oauth';
    var form = myspoti.query({
      client_id: tidalClientId(),
      client_secret: tidalClientSecret(),
      refresh_token: refreshToken,
      grant_type: 'refresh_token',
      scope: 'r_usr+w_usr+w_sub'
    });
    var r = httpPost(TIDAL_TOKEN_ENDPOINT, form, {
      'Content-Type': 'application/x-www-form-urlencoded'
    }, 4500);
    if (!r.ok || !r.json || !r.json.access_token) {
      markCooldown('tidal.refresh', HARD_COOLDOWN_MS, 'HTTP ' + (r ? r.status : 0));
      return null;
    }
    clearCooldown('tidal.refresh');
    var user = r.json.user || {};
    return {
      accessToken: r.json.access_token,
      refreshToken: r.json.refresh_token || refreshToken,
      expiresAt: Date.now() + (Number(r.json.expires_in || 3600) * 1000),
      countryCode: user.countryCode || '',
      username: user.username || ''
    };
  }

  function getActiveUserTidalSession() {
    var manual = settingStr('tidal_token', '').replace(/^Bearer\s+/i, '').trim();
    if (manual) {
      return { accessToken: manual, countryCode: settingStr('tidal_country', 'IT') || 'IT', source: 'manual' };
    }
    var sess = myspoti.storage.get('tidal.session');
    if (!sess || !sess.accessToken) return null;
    if (sess.expiresAt && sess.expiresAt - Date.now() < 120000 && sess.refreshToken) {
      var renewed = refreshTidalToken(sess.refreshToken, sess.flow || 'pkce');
      if (renewed) {
        sess.accessToken = renewed.accessToken;
        sess.refreshToken = renewed.refreshToken;
        sess.expiresAt = renewed.expiresAt;
        if (renewed.countryCode) sess.countryCode = renewed.countryCode;
        myspoti.storage.set('tidal.session', sess);
      }
    }
    return sess;
  }

  function logoutTidalSession() {
    myspoti.storage.remove('tidal.session');
    myspoti.storage.remove('tidal.pkce');
    appendDiag('tidal', 'Sessione Tidal disconnessa');
  }

  function resolveTidalCatalogTrack(track, forDownload) {
    var cacheKey = 'tidal:' + (track.uri || track.id || (track.artist + '::' + track.title)) + ':' + track.requestedIsrc + (forDownload ? ':dl' : ':st');
    if (memCatalogCache[cacheKey]) return memCatalogCache[cacheKey];

    var country = settingStr('tidal_country', 'IT').toUpperCase() || 'IT';
    var userSess = getActiveUserTidalSession();
    if (userSess && userSess.countryCode) country = userSess.countryCode;

    // 1. Optional Songlink shortcut
    var sl = resolveSonglinkLinks(track);
    if (sl && sl.tidalId) {
      var slHit = { id: String(sl.tidalId), isrcMatched: false };
      memCatalogCache[cacheKey] = slHit;
      return slHit;
    }

    // 2. Direct Tidal public catalog search (supports artist+title & returns exact item.isrc)
    var queries = buildTrackSearchQueries(track);
    var q = queries[0] || (track.artist ? (track.artist + ' ' + track.title) : track.title).trim();
    var headers = { 'x-tidal-token': TIDAL_PUBLIC_TOKEN };
    if (userSess && userSess.accessToken) headers['Authorization'] = 'Bearer ' + userSess.accessToken;

    var searchUrl = TIDAL_API_BASE + '/search/tracks?query=' + enc(q) + '&limit=10&countryCode=' + enc(country);
    var r = httpGet(searchUrl, headers, 3200);
    if (!r.ok && headers['Authorization']) {
      r = httpGet(searchUrl, { 'x-tidal-token': TIDAL_PUBLIC_TOKEN }, 3000);
    }

    var items = r.ok && r.json && Array.isArray(r.json.items) ? r.json.items : [];
    var picked = pickBestCandidate(track, items, function (it) {
      if (!it || !it.id || it.allowStreaming === false) return null;
      var artName = '';
      if (Array.isArray(it.artists) && it.artists.length) {
        artName = it.artists.map(function (a) { return a && a.name; }).filter(Boolean).join(', ');
      } else if (it.artist && it.artist.name) {
        artName = it.artist.name;
      }
      var titleFull = String(it.title || '') + (it.version ? (' (' + it.version + ')') : '');
      return {
        id: String(it.id),
        title: titleFull,
        artist: artName,
        album: (it.album && it.album.title) ? String(it.album.title) : '',
        durationSec: Number(it.duration || 0),
        isrc: it.isrc ? String(it.isrc).toUpperCase() : '',
        audioQuality: it.audioQuality || '',
        tags: (it.mediaMetadata && Array.isArray(it.mediaMetadata.tags)) ? it.mediaMetadata.tags : []
      };
    }, forDownload);

    if (picked) {
      if (!track.isrc && picked.isrc) track.isrc = picked.isrc;
      var res = {
        id: picked.id,
        isrc: picked.isrc || track.isrc || '',
        isrcMatched: matchesRequestedIsrc(track, picked.isrc),
        tags: picked.tags
      };
      memCatalogCache[cacheKey] = res;
      return res;
    }
    return null;
  }

  function cleanTrackSearchQuery(artist, title) {
    var cleanT = String(title || '')
      .replace(/\s*[\(\[\{](?:feat|ft|featuring|with)\b[^\)\]\}]*[\)\]\}]/gi, '')
      .replace(/\s*-\s*(?:\d{4}\s*)?remaster(?:ed)?(?:\s*\d{4})?\b.*$/i, '')
      .replace(/['’`´]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
    var cleanA = String(artist || '').replace(/['’`´]/g, ' ').replace(/\s+/g, ' ').trim();
    return ((cleanA ? (cleanA + ' ') : '') + (cleanT || title || '')).trim();
  }

  function mapMonochromeItem(it) {
    if (!it || it.playable === false) return null;
    var tid = String(it.trackId || it.recordingId || it.id || '').trim();
    if (!tid) return null;
    var artistStr = '';
    if (Array.isArray(it.artistNames) && it.artistNames.length) {
      artistStr = it.artistNames.filter(Boolean).join(', ');
    } else if (Array.isArray(it.artists) && it.artists.length) {
      artistStr = it.artists.map(function (a) { return typeof a === 'string' ? a : (a && a.name); }).filter(Boolean).join(', ');
    } else if (it.artist) {
      artistStr = typeof it.artist === 'string' ? it.artist : String(it.artist.name || '');
    }
    var rawDur = Number(it.duration || 0);
    var durSec = rawDur > 1000 ? Math.round(rawDur / 1000) : Math.round(rawDur);
    var durMs = rawDur > 1000 ? Math.round(rawDur) : Math.round(rawDur * 1000);
    var alb = typeof it.album === 'string' ? it.album : (it.album && (it.album.title || it.album.name) ? String(it.album.title || it.album.name) : '');
    return {
      id: tid,
      title: String(it.title || ''),
      artist: artistStr,
      album: alb,
      durationSec: durSec,
      durationMs: durMs,
      isrc: it.isrc ? String(it.isrc).toUpperCase() : ''
    };
  }

  /**
   * Zero-config Lossless / Hi-Res FLAC resolver via Monochrome / HiFi Track Streamer v2.10
   * (`https://tracks.monochrome.st`). Uses a fast 2.2s search timeout and 5-minute cooldown
   * when the upstream host is unreachable so playback immediately falls over to healthy sources.
   */
  // The published default catalog moved. Keep custom endpoints untouched and never allow
  // arbitrary redirects or bypass a provider's denial. This host is already manifest-allowed.
  function monochromeCatalogBase(base) {
    return base.toLowerCase() === 'https://tracks.monochrome.st'
      ? 'https://apiv2.monochrome.st/default'
      : base;
  }

  // A bare empty array can be a malformed, blocked or partial response.
  // Require an explicit zero count and an empty, recognized result collection.
  function emptyMonochromeSearch(reply) {
    if (!reply || !reply.ok || reply.status !== 200 || !reply.json) return false;
    var data = reply.json;
    if (data.error || data.errors || data.success === false || data.hasMore || data.more || data.next ||
        (data.code != null && data.code !== 200) || (data.status != null && data.status !== 200)) return false;
    var emptyTracks = Array.isArray(data.tracks) && data.tracks.length === 0;
    var emptyItems = Array.isArray(data.items) && data.items.length === 0;
    return (emptyTracks || emptyItems) && (data.tracks === undefined || emptyTracks) &&
      (data.items === undefined || emptyItems) && (data.total === 0 || data.totalNumberOfItems === 0) &&
      (data.total === undefined || data.total === 0) &&
      (data.totalNumberOfItems === undefined || data.totalNumberOfItems === 0);
  }

  function resolveMonochromeTracksSource(track, wantTier, forDownload) {
    if (!settingBool('monochrome_enabled', true) || !hasTime(2400)) return null;
    var base = stripSlash(settingStr('monochrome_url', 'https://tracks.monochrome.st'));
    if (!base || !/^https:\/\//i.test(base)) return null;
    var coolKey = 'mono_v210:' + base.toLowerCase();
    if (isCooledDown(coolKey)) return null;

    var queries = buildTrackSearchQueries(track);
    var rawQuery = queries[0] || ((track.artist ? (track.artist + ' ') : '') + track.title).trim();
    if (!rawQuery) return null;

    var isrcCacheKey = 'isrc:' + (track.uri || track.id || (track.artist + '::' + track.title));
    if (!track.isrc && memCatalogCache[isrcCacheKey]) {
      track.isrc = memCatalogCache[isrcCacheKey];
    }

    var catalog = monochromeCatalogBase(base);
    var lookupMs = track.patientFlac && !forDownload ? 8500 : 2200;
    var monoUrl = catalog + '/search/tracks?q=' + enc(rawQuery) + '&limit=12';
    var monoResp = httpGet(monoUrl, { 'Accept': 'application/json' }, lookupMs);

    if (!monoResp || !monoResp.ok || !monoResp.json) {
      if (!monoResp || monoResp.status === 0 || monoResp.status >= 500 || monoResp.status === 429) {
        if (!aheadMode) {
          var retryWait = monoResp && monoResp.status === 429 ? Math.max(30000, monoResp.retryAfter || 60000) : 0;
          if (retryWait) markCooldown(coolKey, retryWait, 'HTTP 429');
          else markTransientCooldown(coolKey, 'HTTP ' + (monoResp ? monoResp.status : 0));
        }
      }
      return null;
    }

    var rawList = Array.isArray(monoResp.json.tracks)
      ? monoResp.json.tracks
      : (Array.isArray(monoResp.json.items) ? monoResp.json.items : []);
    var candidates = typeof rankTopCandidates === 'function'
      ? rankTopCandidates(track, rawList, mapMonochromeItem, forDownload, 2)
      : (function () { var p = pickBestCandidate(track, rawList, mapMonochromeItem, forDownload); return p ? [p] : []; })();

    var altResp = null;
    if (!candidates.length && queries[1] && hasTime(2600)) {
      altResp = httpGet(catalog + '/search/tracks?q=' + enc(queries[1]) + '&limit=12', { 'Accept': 'application/json' }, Math.min(lookupMs, 4000));
      if (altResp.ok && altResp.json) {
        var altList = Array.isArray(altResp.json.tracks) ? altResp.json.tracks :
          (Array.isArray(altResp.json.items) ? altResp.json.items : []);
        candidates = typeof rankTopCandidates === 'function'
          ? rankTopCandidates(track, altList, mapMonochromeItem, forDownload, 2)
          : (function () { var p = pickBestCandidate(track, altList, mapMonochromeItem, forDownload); return p ? [p] : []; })();
      }
    }
    if (!candidates.length && queries[2] && hasTime(2400)) {
      var altResp2 = httpGet(catalog + '/search/tracks?q=' + enc(queries[2]) + '&limit=12', { 'Accept': 'application/json' }, Math.min(lookupMs, 3500));
      if (altResp2.ok && altResp2.json) {
        var altList2 = Array.isArray(altResp2.json.tracks) ? altResp2.json.tracks :
          (Array.isArray(altResp2.json.items) ? altResp2.json.items : []);
        candidates = typeof rankTopCandidates === 'function'
          ? rankTopCandidates(track, altList2, mapMonochromeItem, forDownload, 2)
          : (function () { var p = pickBestCandidate(track, altList2, mapMonochromeItem, forDownload); return p ? [p] : []; })();
      }
    }

    if (!candidates.length) {
      if (emptyMonochromeSearch(monoResp) && (!queries[1] || emptyMonochromeSearch(altResp))) {
        return { outcome: 'not-found' };
      }
      noteLookupSignal('catalog-no-verified-match');
      return null;
    }

    for (var ci = 0; ci < candidates.length; ci++) {
      var picked = candidates[ci];
      if (!track.isrc && picked.isrc) {
        track.isrc = picked.isrc;
        memCatalogCache[isrcCacheKey] = picked.isrc;
      }

      var directRedirect = hostHas('http.maxRedirects');
      var streamUrl = (directRedirect && catalog !== base ? catalog : base) + '/track/' + enc(picked.id);
      if (!hasTime(1800)) return null;
      var probeWait = Math.min(4500, Math.max(2000, timeLeft() - 300));
      // On legacy hosts without http.maxRedirects, resolve only the exact migrated track route.
      // On newer hosts, probe the catalog URL directly and let BasicHttp follow safe HTTPS redirects.
      var migrationTarget = !directRedirect && catalog !== base ? catalog + '/track/' + enc(picked.id) : '';
      var probed = probeAudioStream(streamUrl, null, probeWait, migrationTarget);
      if (probed && probed.canonicalUrl) streamUrl = probed.canonicalUrl;
      if (!probed) {
        noteLookupSignal('media-probe-failed');
        continue;
      }

      clearCooldown(coolKey);
      var durSec = picked.durationSec || Math.round((track.durationMs || 0) / 1000) || 200;
      var kbps = (probed.totalBytes && durSec > 0) ? Math.round((probed.totalBytes * 8) / (durSec * 1000)) : 0;
      return {
        format: probed.format,
        url: streamUrl,
        bitDepth: probed.bitDepth,
        sampleRate: probed.sampleRate,
        kbps: kbps || undefined,
        sizeHint: probed.totalBytes || undefined,
        durationMs: picked.durationMs || track.durationMs || undefined,
        provider: 'Tidal / Monochrome',
        matchedTrack: picked.artist + ' - ' + picked.title,
        isrcMatched: matchesRequestedIsrc(track, picked.isrc)
      };
    }
    return null;
  }

  function parseTidalPlaybackPayload(data, providerLabel, wantHiRes, isrcMatched) {
    if (!data || typeof data !== 'object') return null;
    if (data.assetPresentation === 'PREVIEW' || data.trackPresentation === 'PREVIEW') return null;

    var mime = String(data.manifestMimeType || '').toLowerCase();
    var b64 = data.manifest || '';
    var bd = Number(data.bitDepth || 0);
    var sr = Number(data.sampleRate || 0);

    if (b64 && mime.indexOf('tidal.bts') >= 0) {
      var decodedStr = '';
      try { decodedStr = myspoti.util.base64Decode(b64); } catch (e) { decodedStr = ''; }
      if (!decodedStr) return null;
      var bts = null;
      try { bts = JSON.parse(decodedStr); } catch (e) { bts = null; }
      if (!bts || (bts.encryptionType && bts.encryptionType !== 'NONE')) return null;
      var directUrl = Array.isArray(bts.urls) && bts.urls[0] ? String(bts.urls[0]) : '';
      if (!directUrl) return null;
      var codecs = String(bts.codecs || bts.mimeType || '').toLowerCase().split(';')[0].trim();
      var isFlac = codecs === 'flac' || codecs === 'audio/flac' || codecs === 'audio/x-flac';
      if (!isFlac && !/^(aac|mp4a|audio\/(aac|mp4|m4a))([.;]|$)/.test(codecs)) return null;
      return {
        format: isFlac ? 'flac' : 'm4a',
        url: directUrl,
        bitDepth: isFlac ? (bd || undefined) : undefined,
        sampleRate: sr || undefined,
        provider: providerLabel,
        isrcMatched: !!isrcMatched
      };
    }

    if (b64 && (mime.indexOf('dash+xml') >= 0 || b64.length > 40)) {
      var rawXml = '';
      try { rawXml = myspoti.util.base64Decode(b64); } catch (e) { rawXml = ''; }
      if (rawXml && rawXml.indexOf('<MPD') >= 0) {
        var norm = normalizeDashFlacMpd(rawXml, '', wantHiRes);
        if (norm) {
          return {
            format: 'dash-flac',
            manifest: norm.manifestBase64,
            urlSample: norm.urlSample,
            bitDepth: bd || norm.bitDepth,
            sampleRate: sr || norm.sampleRate,
            provider: providerLabel,
            isrcMatched: !!isrcMatched
          };
        }
      }
    }
    return null;
  }

  function tidalQualityOrder(wantTier) {
    if (wantTier === 'HIGH' || wantTier === 'small') return ['HIGH', 'LOSSLESS'];
    if (wantTier === 'LOSSLESS' || wantTier === 'cd') return ['LOSSLESS', 'HIGH'];
    return ['HI_RES_LOSSLESS', 'LOSSLESS', 'HIGH'];
  }

  function resolveTidalWithBearer(tidalId, token, label, wantTier, isrcMatched) {
    if (!token || !hasTime(2000)) return null;
    var qualities = tidalQualityOrder(wantTier);
    var wantHiRes = qualities[0] === 'HI_RES_LOSSLESS';
    var authFailure = null;
    for (var i = 0; i < qualities.length; i++) {
      if (!hasTime(1600)) break;
      var q = qualities[i];
      var url = TIDAL_API_BASE + '/tracks/' + enc(tidalId) +
        '/playbackinfopostpaywall?audioquality=' + enc(q) +
        '&playbackmode=STREAM&assetpresentation=FULL';
      var r = httpGet(url, { 'Authorization': 'Bearer ' + token }, 3500);
      if (r.status === 401) return { authFailed: true, status: r.status };
      if (r.status === 403) {
        authFailure = { authFailed: true, status: r.status };
        // A 403 on HI_RES_LOSSLESS can be plan/track tier gating; degrade to LOSSLESS/HIGH once.
        if (q === 'HI_RES_LOSSLESS' && i < qualities.length - 1) continue;
        return authFailure;
      }
      if (!r.ok || !r.json) continue;
      var parsed = parseTidalPlaybackPayload(r.json, label, wantHiRes, isrcMatched);
      if (parsed) return parsed;
    }
    return authFailure;
  }

  function resolveTidalFromInstances(tidalId, track, wantTier, isrcMatched) {
    var userUrls = settingUrlList('tidal_instances');
    var discUrls = (!aheadMode && settingBool('pool_enabled', true)) ? (getPoolDiscovery(false).tidal || []) : [];
    var instances = orderHealthyUrls(userUrls.concat(discUrls), 'tidal_inst').slice(0, aheadMode ? 3 : 6);
    if (!instances.length || !hasTime(2200)) return null;

    var wantLossy = wantTier === 'HIGH' || wantTier === 'small';
    var wantHiRes = !wantLossy && wantTier !== 'LOSSLESS' && wantTier !== 'cd';
    var qualityParam = wantLossy ? 'HIGH' : (wantHiRes ? 'HI_RES_LOSSLESS' : 'LOSSLESS');

    // Race up to 4 instances at once on `/track/` (returns inline manifest JSON or MPD)
    var trackReqs = instances.slice(0, 4).map(function (base) {
      return {
        url: base + '/track/?id=' + enc(tidalId) + '&quality=' + enc(qualityParam),
        timeout: 3400
      };
    });
    var trackResps = httpBatch(trackReqs, 3600);
    for (var i = 0; i < trackResps.length; i++) {
      var base = instances[i];
      var r = trackResps[i];
      if (!r.ok || !r.json) {
        if (r.status === 401 || r.status === 403) markCooldown('tidal_inst:' + base.toLowerCase(), HARD_COOLDOWN_MS, 'HTTP ' + r.status);
        else if (r.status >= 429 || r.status === 0) markCooldown('tidal_inst:' + base.toLowerCase(), SOFT_COOLDOWN_MS, 'HTTP ' + r.status);
        continue;
      }
      var payload = (r.json.data && typeof r.json.data === 'object' && !Array.isArray(r.json.data)) ? r.json.data : r.json;
      var media = parseTidalPlaybackPayload(payload, 'Tidal HiFi', wantHiRes, isrcMatched);
      if (media) {
        clearCooldown('tidal_inst:' + base.toLowerCase());
        return media;
      }
    }

    // Try HiFi v2.7+ `/trackManifests/` for Hi-Res/CD MPEG-DASH `.mpd` URI
    if (!wantLossy && hasTime(2600)) {
      var fmtQuery = wantHiRes ? 'formats=FLAC_HIRES&formats=FLAC' : 'formats=FLAC';
      var mfReqs = instances.slice(0, 3).map(function (base) {
        return {
          url: base + '/trackManifests/?id=' + enc(tidalId) + '&' + fmtQuery +
            '&adaptive=false&manifestType=MPEG_DASH&uriScheme=HTTPS&usage=PLAYBACK',
          timeout: 3200
        };
      });
      var mfResps = httpBatch(mfReqs, 3400);
      for (var mIdx = 0; mIdx < mfResps.length; mIdx++) {
        var mf = mfResps[mIdx];
        if (!mf.ok || !mf.json || !hasTime(1600)) continue;
        var attrs = mf.json.data && mf.json.data.data && mf.json.data.data.attributes;
        if (!attrs || attrs.trackPresentation === 'PREVIEW' || !attrs.uri) continue;
        var mpdResp = httpGet(String(attrs.uri), { 'Accept': 'application/dash+xml, text/xml, */*' }, 2800);
        if (!mpdResp.ok || !mpdResp.text) continue;
        var normMpd = normalizeDashFlacMpd(mpdResp.text, String(attrs.uri), wantHiRes);
        if (normMpd) {
          clearCooldown('tidal_inst:' + instances[mIdx].toLowerCase());
          return {
            format: 'dash-flac',
            manifest: normMpd.manifestBase64,
            urlSample: normMpd.urlSample,
            bitDepth: normMpd.bitDepth,
            sampleRate: normMpd.sampleRate,
            provider: 'Tidal HiFi DASH',
            isrcMatched: !!isrcMatched
          };
        }
      }
    }
    return null;
  }

  function resolveTidalSource(track, wantTier, forDownload) {
    if (!settingBool('tidal_enabled', true) || !hasTime(2000)) return null;
    var userSess = getActiveUserTidalSession();
    var poolAccs = getPoolAccounts(false).tidal || [];
    var userInst = settingUrlList('tidal_instances').filter(function (u) {
      return !/tracks\.monochrome\.st/i.test(u);
    });
    var discInst = (!aheadMode && settingBool('pool_enabled', true)) ? (getPoolDiscovery(false).tidal || []) : [];
    var hasLegacyTidal = !!(userSess || poolAccs.length || userInst.length || discInst.length);

    if (hasLegacyTidal) {
      var cat = resolveTidalCatalogTrack(track, forDownload);
      if (cat && cat.id) {
        // 1. User Tidal Account (PKCE or manual Bearer)
        if (userSess && userSess.accessToken) {
          var resUser = resolveTidalWithBearer(cat.id, userSess.accessToken, 'Tidal Account', wantTier, cat.isrcMatched);
          if (resUser && resUser.authFailed && userSess.refreshToken) {
            var refreshed = refreshTidalToken(userSess.refreshToken, userSess.flow || 'pkce');
            if (refreshed) {
              userSess.accessToken = refreshed.accessToken;
              userSess.refreshToken = refreshed.refreshToken;
              userSess.expiresAt = refreshed.expiresAt;
              myspoti.storage.set('tidal.session', userSess);
              resUser = resolveTidalWithBearer(cat.id, userSess.accessToken, 'Tidal Account', wantTier, cat.isrcMatched);
            }
          }
          if (resUser && !resUser.authFailed) return resUser;
        }

        // 2. Cloud Pool Shared Tidal Accounts
        for (var p = 0; p < poolAccs.length && p < 3; p++) {
          if (!hasTime(1800)) break;
          var acc = poolAccs[p];
          if (isCooledDown('pool.tidal:' + acc.id)) continue;
          var resPool = resolveTidalWithBearer(cat.id, acc.token, 'Tidal Pool', wantTier, cat.isrcMatched);
          if (resPool && resPool.authFailed) {
            markCooldown('pool.tidal:' + acc.id, HARD_COOLDOWN_MS, 'HTTP ' + resPool.status);
            continue;
          }
          if (resPool) return resPool;
        }

        // 3. Custom Tidal HiFi v2.0 / v2.7 Instances (`/track/`, `/trackManifests/`)
        if (userInst.length || discInst.length) {
          var instRes = resolveTidalFromInstances(cat.id, track, wantTier, cat.isrcMatched);
          if (instRes) return instRes;
        }
      }
    }

    // 4. Built-in Zero-Config Monochrome / HiFi Track Streamer v2.10 (`tracks.monochrome.st`)
    var mono = resolveMonochromeTracksSource(track, wantTier, forDownload);
    // An inconclusive account or instance lookup is not disproved by an empty backup.
    var unknownLegacy = hasLegacyTidal || settingBool('pool_enabled', false);
    return unknownLegacy && mono && mono.outcome === 'not-found' ? null : mono;
  }
