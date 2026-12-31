// ── 09-hooks-ui.js ──
  // ── Multi-Source Audio & Download Coordinator + Myspoti Hooks & Control Page ─

  var DEFAULT_AUDIO_ORDER = 'netease,tidal,qobuz,deezer,qobuz_backup,jiosaavn,qqmusic,amazon,youtube';

  var AUDIO_DISPATCH = {
    'netease': resolveNeteaseSource,
    'tidal': resolveTidalSource,
    'qobuz': resolveQobuzSource,
    'qobuz_backup': resolveQobuzBackupSource,
    'deezer': resolveDeezerSource,
    'jiosaavn': resolveJioSaavnSource,
    'qqmusic': resolveQqMusicSource,
    'amazon': resolveAmazonSource,
    'youtube': resolveYoutubeSource
  };

  // One synchronous resolver per JS scope. Race children have isolated scopes.
  // Only emit fixed labels and numeric HTTP status codes; no URLs, headers, bodies or tokens.
  var lookupSignals = null;
  function noteLookupSignal(signal) {
    if (lookupSignals && lookupSignals.length < 12 && lookupSignals.indexOf(signal) < 0) lookupSignals.push(signal);
  }
  function inspectLane(callback) {
    var previous = lookupSignals;
    var signals = lookupSignals = [];
    try { return { media: callback(), signals: signals, errored: false }; }
    catch (_) { return { media: null, signals: signals, errored: true }; }
    finally { lookupSignals = previous; }
  }
  function playableFlacLane(code) {
    return Object.prototype.hasOwnProperty.call(AUDIO_DISPATCH, code) &&
      code !== 'jiosaavn' && code !== 'youtube';
  }
  // The app supplies a local counter, not a Spotify ID. Race children inherit it.
  // A versioned fixed-shape event is separate from normal logs and is never a playback verdict.
  function traceLane(input, code, start, status, signals) {
    var id = String((input && input.diagnosticAttempt) || '');
    if (!/^[1-9][0-9]{0,11}$/.test(id)) return;
    var flags = (status ? [status] : []).concat(signals || []).filter(function (signal, index, all) {
      return /^[a-z0-9-]{1,40}$/.test(signal) && all.indexOf(signal) === index;
    }).slice(0, 16);
    log('trace-v1 ' + id + ' ' + code + ' ' + Math.max(0, Math.min(99999, Date.now() - start)) +
      ' ' + (flags.join('+') || 'unclassified'));
  }

  function laneMiss(evidence) {
    if (evidence.errored) return 'provider-error';
    if (!evidence.signals.length) return 'no-request-or-unreported';
    return evidence.signals.filter(function (s) { return s !== 'http-response'; }).join('+') || 'response-unusable';
  }

  function safeNotify(msg) {
    try {
      myspoti.notify(String(msg).substring(0, 190));
    } catch (e) {}
  }

  // Disabled and never-configured sources are not failed catalog requests. Keep any
  // configured route eligible, including one currently offline or cooling down.
  function configuredLane(code) {
    if (settingBool('pool_enabled', false)) return true;
    if (code === 'qobuz') return !!settingStr('qobuz_user_token', '') || !!settingStr('qobuz_instances', '');
    if (code === 'deezer' || code === 'amazon') return !!settingStr(code + '_instances', '');
    if (code === 'tidal' && !settingBool('monochrome_enabled', true)) {
      return !!settingStr('tidal_instances', '') || !!settingStr('tidal_token', '') ||
        !!myspoti.storage.get('tidal.session');
    }
    return true;
  }

  function effectiveAudioOrder() {
    var list = settingList('audio_priority', DEFAULT_AUDIO_ORDER);
    // A custom priority list is authoritative, including providers the user omitted.
    return list.map(function (x) { return String(x).toLowerCase(); }).filter(function (code) {
      return Object.prototype.hasOwnProperty.call(AUDIO_DISPATCH, code) &&
        settingBool(code + '_enabled', code !== 'qobuz_backup') && configuredLane(code);
    });
  }

  function recordResolvedTrackInfo(track, media) {
    if (!track || !track.uri || !media) return;
    try {
      var book = myspoti.storage.get('cache.trackinfo');
      if (!book || typeof book !== 'object') book = {};
      var keys = Object.keys(book);
      if (keys.length > 40) {
        for (var i = 0; i < keys.length - 30; i++) delete book[keys[i]];
      }
      book[track.uri] = {
        evidenceVersion: EXT_VERSION,
        provider: media.provider || 'Lossless FLAC',
        matchedTrack: media.matchedTrack || '',
        format: String(media.format || '').toUpperCase(),
        bitDepth: media.bitDepth || 0,
        sampleRate: media.sampleRate || 0,
        kbps: media.kbps || 0,
        isrcMatched: !!media.isrcMatched,
        isrc: track.requestedIsrc || '',
        at: Date.now()
      };
      myspoti.storage.set('cache.trackinfo', book);
    } catch (e) {}
  }

  // The existing adapters mostly collapse unavailable / blocked / missing to null: do not
  // mistake that ambiguity for a proved catalog no-match. Explicit negatives can be counted
  // only when every eligible lookup completed with that evidence.
  function audioMiss(evidence) {
    if (!hostHas('results')) return null;
    if (evidence.budget) return { outcome: 'network', detail: 'Timeout: the audio lookup budget ran out.' };
    if (evidence.errors) return { outcome: 'network', detail: 'Provider error: an audio source did not complete.' };
    if (!evidence.skipped && evidence.misses > 0 && evidence.misses === evidence.attempted) return { outcome: 'not-found' };
    var signals = evidence.signals || [];
    // Only stable categories cross into diagnostics, never a provider's text or URL.
    var reason = !evidence.attempted ? 'no eligible source was ready.' :
      signals.indexOf('rate-limited') >= 0 ? 'a source asked to wait.' :
      signals.indexOf('http-401') >= 0 || signals.indexOf('http-403') >= 0 ? 'a source refused access.' :
      signals.indexOf('app-data-saver') >= 0 ? 'data saver blocked the lookup.' :
      signals.some(function (s) { return s.indexOf('timeout') >= 0; }) ? 'a source timed out.' :
      signals.indexOf('expired-link') >= 0 ? 'the source link expired.' :
      signals.indexOf('media-probe-failed') >= 0 ? 'the media check failed.' :
      signals.indexOf('lossy-only') >= 0 ? 'a candidate was not FLAC.' :
      signals.indexOf('catalog-no-verified-match') >= 0 ? 'the recording could not be matched.' :
      'the audio lookup did not return a playable result.';
    return { outcome: 'network', detail: 'Unverified: ' + reason };
  }

  function supportedAudioFormat(format) {
    return format === 'flac' || format === 'dash-flac' || format === 'm4a' || format === 'mp3' || format === 'webm';
  }

  function resolveAudioCandidates(rawTrack, wantTier, forDownload, maxCount, skipCode, traceOut, evidence, requireFlac, diagnosticInput) {
    var track = normalizeTrackInput(rawTrack);
    if (!track.title) return [];

    var order = effectiveAudioOrder();
    // Prioritize the repaired lookup in the shipped order, not over the user's custom order.
    if (track.patientFlac && order.indexOf('tidal') >= 0 &&
        settingStr('audio_priority', DEFAULT_AUDIO_ORDER) === DEFAULT_AUDIO_ORDER) {
      order = ['tidal'].concat(order.filter(function (code) { return code !== 'tidal'; }));
    }
    if (requireFlac) order = order.filter(function (code, i, all) {
      return playableFlacLane(code) && all.indexOf(code) === i;
    });
    var wantLossless = wantTier !== 'HIGH' && wantTier !== 'small';
    var results = [];
    var fallbackLossy = [];

    for (var i = 0; i < order.length; i++) {
      if (!hasTime(1500)) {
        if (evidence) evidence.budget = true;
        if (traceOut) traceOut.push('budget');
        break;
      }
      var code = order[i];
      var fn = AUDIO_DISPATCH[code];
      if (!fn) continue;
      if (skipCode && code === skipCode) {
        if (evidence) evidence.skipped = true;
        if (traceOut) traceOut.push(code + ':skip-retry');
        continue;
      }
      // In prefetch (`ahead`) mode, skip heavy multi-hop fallbacks if budget is tight
      if (aheadMode && !hasTime(2800) && (code === 'youtube' || code === 'amazon')) {
        if (evidence) evidence.budget = true;
        continue;
      }

      if (evidence) evidence.attempted++;
      var tStart = Date.now();
      var inspected = inspectLane(function () { return fn(track, wantTier, forDownload); });
      var media = inspected.media;
      if (evidence) {
        if (inspected.errored) evidence.errors++;
        evidence.signals = (evidence.signals || []).concat(inspected.signals);
      }
      var dt = Date.now() - tStart;
      traceLane(diagnosticInput, code, tStart, inspected.errored ? 'provider-error' :
        !media ? '' : media.outcome === 'not-found' ? 'empty-catalog' :
        media.format === 'flac' || media.format === 'dash-flac' ? 'descriptor' :
        supportedAudioFormat(media.format) ? 'lossy-only' : 'unknown-format', inspected.signals);
      if (evidence && (!hasTime(1) || inspected.signals.indexOf('budget-exhausted') >= 0)) evidence.budget = true;
      if (media && media.outcome === 'not-found') {
        if (evidence) evidence.misses++;
        if (traceOut) traceOut.push(code + ':no-match');
        continue;
      }

      if (!media) {
        if (traceOut) traceOut.push(code + ':' + laneMiss(inspected) + '(' + dt + 'ms)');
        continue;
      }

      // An unknown format used to fall into the stream serializer's FLAC branch.
      if (evidence && !supportedAudioFormat(media.format)) {
        evidence.errors++;
        if (traceOut) traceOut.push(code + ':unknown-format');
        continue;
      }
      media._code = code;
      var isLossless = media.format === 'flac' || media.format === 'dash-flac';
      if (wantLossless && !isLossless) {
        if (traceOut) traceOut.push(code + ':lossy');
        fallbackLossy.push(media);
        continue;
      }
      if (!wantLossless && isLossless && forDownload) {
        fallbackLossy.push(media);
        continue;
      }

      if (traceOut) traceOut.push(code + ':ok(' + dt + 'ms)');
      results.push(media);
      if (results.length >= (maxCount || 1)) break;
    }

    var combined = results.concat(fallbackLossy);
    combined.sort(function (a, b) {
      if (wantLossless) return qualityTierRank(b) - qualityTierRank(a);
      return qualityTierRank(a) - qualityTierRank(b);
    });
    return combined.slice(0, maxCount || 5);
  }

  function parallelFlacSource(input, track, lane) {
    return withBudget(20000, false, function () {
      var tier = settingStr('preferred_quality', 'HI_RES_LOSSLESS');
      if (tier === 'HIGH') tier = 'LOSSLESS';
      track.patientFlac = true;
      var t0 = Date.now();
      var inspected = inspectLane(function () { return AUDIO_DISPATCH[lane](track, tier, false); });
      var media = inspected.media;
      var nativeFlac = media && (media.format === 'flac' || media.format === 'dash-flac');
      var stream = nativeFlac ? toStreamSource(media, track) : null;
      log('parallel FLAC ' + lane + ': ' + (stream ? 'verified descriptor' :
        (!media ? laneMiss(inspected) : media.outcome === 'not-found' ? 'no match' : 'no verified FLAC')) +
        ' (' + (Date.now() - t0) + 'ms)');
      traceLane(input, lane, t0, stream ? 'descriptor' : inspected.errored ? 'provider-error' :
        !media ? '' : media.outcome === 'not-found' ? 'empty-catalog' :
        nativeFlac ? 'no-verified-stream' : 'lossy-only', inspected.signals);
      if (!stream) return null;
      stream._raceProvider = lane;
      stream._raceInfo = { provider: media.provider, matchedTrack: media.matchedTrack, format: media.format,
        bitDepth: media.bitDepth, sampleRate: media.sampleRate, kbps: media.kbps, isrcMatched: !!media.isrcMatched };
      return stream;
    });
  }

  // ── Hook: `audio-source` (15s host limit -> 13.2s / 9.5s ahead budget) ──────

  myspoti.provide('audio-source', function (input) {
    if (!settingBool('enable_audio_stream', true)) {
      return hostHas('results') ? { outcome: 'network', detail: 'Unverified: audio streaming is disabled in the extension.' } : null;
    }
    var isAhead = !!(input && input.ahead);
    var isRetry = !isAhead && !!(input && input.again === true);
    var requireFlac = !!(input && input.requireFlac === true);
    var patient = requireFlac && !isAhead && input.patientFlac === true;
    return withBudget(isAhead ? BUDGET.ahead : (patient ? BUDGET.patientAudio : BUDGET.audio), isAhead, function () {
      var t0 = Date.now();
      var track = normalizeTrackInput(input);
      if (!track.title) return hostHas('results') ? { outcome: 'network', detail: 'Unverified: missing track title.' } : null;

      track.patientFlac = patient;
      var wantTier = settingStr('preferred_quality', 'HI_RES_LOSSLESS');
      if (requireFlac && wantTier === 'HIGH') wantTier = 'LOSSLESS';
      var trackKey = track.id || track.uri || (track.artist + '::' + track.title);
      // A previous AAC prefetch is not eligible for a subsequent FLAC-only request.
      var cacheKey = trackKey + '::' + wantTier + '::' + requireFlac + '::' + track.requestedIsrc +
        '::' + settingBool('strict_match', true) + '::' + effectiveAudioOrder().join(',');

      if (isAhead) {
        var cached = memStreamCache[cacheKey];
        if (cached && cached.until > Date.now()) {
          // Returning a cached descriptor must not renew the original URL's lease.
          var reply = {};
          Object.keys(cached.stream).forEach(function (k) { reply[k] = cached.stream[k]; });
          if (reply.expiresInMs != null) reply.expiresInMs = Math.max(0, cached.expires - Date.now());
          return reply;
        }
      } else {
        delete memStreamCache[cacheKey];
      }

      var parallel = requireFlac && !isAhead && !isRetry && input.parallelFlac === true && hostHas('sources.race');
      if (parallel) {
        var order = effectiveAudioOrder().filter(function (code, index, list) {
          // These two only provide lossy audio. Never race them for a strict FLAC request.
          return playableFlacLane(code) && list.indexOf(code) === index;
        });
        var lane = input.source;
        if (lane) return order.indexOf(lane) >= 0 ? parallelFlacSource(input, track, lane) : null;
        var asked = [];
        for (var pos = 0; pos < order.length && hasTime(1700); pos += 4) {
          var group = order.slice(pos, pos + 4);
          asked = asked.concat(group);
          var hit = myspoti.sources.race('audio-source', input, group);
          if (hit && group.indexOf(hit._raceProvider) >= 0 &&
              (hit.codec === 'flac' || (!hit.codec && (hit.mimeType === 'audio/flac' || hit.mimeType === 'audio/x-flac')))) {
            recentStreamPick[trackKey] = { code: hit._raceProvider, at: Date.now() };
            appendDiag('audio', 'Parallel FLAC: ' + hit._raceProvider + ' (' + (Date.now() - t0) + 'ms)');
            recordResolvedTrackInfo(track, hit._raceInfo || { provider: hit._raceProvider, format: 'flac' });
            delete hit._raceInfo;
            delete hit._raceProvider;
            return hit;
          }
        }
        // A race that has no winner can include unavailable or cancelled lanes. It cannot
        // establish catalog absence and must not silently trigger lossy fallback.
        traceLane(input, 'lookup', t0, !order.length ? 'no-eligible-source' :
          asked.length < order.length ? 'budget-exhausted' : 'no-verified-stream', []);
        var detail = 'Unverified: parallel FLAC lookup did not find a playable stream. Tried: ' + (asked.join(', ') || 'none') + '.';
        appendDiag('audio-miss', track.title + ' [' + detail + ']');
        return hostHas('results') ? { outcome: 'network', detail: detail } : null;
      }

      // The host marks a transport-open retry explicitly. A replay, a duplicate resolve or a
      // foreground request on an older host is not proof that the last provider failed.
      var skipCode = '';
      if (isRetry) {
        var prev = recentStreamPick[trackKey];
        if (prev && (Date.now() - prev.at) < 25000) {
          skipCode = prev.code || '';
        }
      }

      var trace = [];
      var evidence = { budget: false, errors: 0, skipped: false, misses: 0, attempted: 0 };
      var candidates = resolveAudioCandidates(track, wantTier, false, 1, skipCode, trace, evidence, requireFlac, input);
      var media = candidates[0];
      var elapsed = Date.now() - t0;
      var label = (track.artist ? (track.artist + ' - ') : '') + track.title;

      if (!media) {
        var missSummary = label + ' [' + (trace.length ? trace.join(', ') : 'no eligible sources') + ']';
        if (!isAhead) appendDiag('audio-miss', missSummary);
        log('audio-miss (' + elapsed + 'ms): ' + missSummary);
        return audioMiss(evidence);
      }

      if (requireFlac && media.format !== 'flac' && media.format !== 'dash-flac') {
        // Some adapters had no definitive answer, so a lossy hit alone does not prove no FLAC.
        appendDiag('audio-miss', label + ' [lossy only so far; FLAC unverified]');
        return audioMiss(evidence);
      }

      var stream = toStreamSource(media, track);
      if (!stream) {
        evidence.errors++;
        return audioMiss(evidence);
      }

      if (isAhead) {
        var expires = Date.now() + (stream.expiresInMs == null ? 60000 : stream.expiresInMs);
        memStreamCache[cacheKey] = {
          stream: stream,
          expires: expires,
          until: Math.min(Date.now() + 60000, expires)
        };
      } else {
        recentStreamPick[trackKey] = {
          code: media._code || '',
          at: Date.now()
        };
      }

      if (!isAhead) recordResolvedTrackInfo(track, media);
      var matchNote = media.matchedTrack ? (' «' + media.matchedTrack + '»') : '';
      var hitSummary = label + ' -> ' + describeMediaSource(media) + matchNote + ' (' + elapsed + 'ms)';
      appendDiag(isAhead ? 'prefetch' : 'audio', hitSummary);
      log((isAhead ? 'prefetch' : 'audio') + ': ' + hitSummary);
      return stream;
    });
  });

  // ── Hook: `download-source` (30s host limit -> 26.5s budget) ────────────────

  myspoti.provide('download-source', function (input) {
    return withBudget(BUDGET.download, false, function () {
      var t0 = Date.now();
      var track = normalizeTrackInput(input);
      if (!track.title) return [];
      var reqQual = String((input && input.quality) || 'hi-res').toLowerCase();
      var wantTier = reqQual === 'small' ? 'HIGH' : (reqQual === 'cd' ? 'LOSSLESS' : 'HI_RES_LOSSLESS');

      var trace = [];
      var evidence = { budget: false, errors: 0, skipped: false, misses: 0, attempted: 0 };
      var candidates = resolveAudioCandidates(track, wantTier, true, 1, '', trace, evidence);
      var files = [];
      for (var i = 0; i < candidates.length; i++) {
        var df = toDownloadFile(candidates[i]);
        if (df) files.push(df);
      }

      var elapsed = Date.now() - t0;
      var label = (track.artist ? (track.artist + ' - ') : '') + track.title;

      if (files.length) {
        recordResolvedTrackInfo(track, candidates[0]);
        var dlHit = label + ' (' + reqQual + ') -> ' + files[0].provider + ' [' + files[0].format + '] (' + elapsed + 'ms)';
        appendDiag('download', dlHit);
        log('download: ' + dlHit);
        return files;
      }

      var dlMiss = label + ' (' + reqQual + ') [' + (trace.length ? trace.join(', ') : 'nessuna fonte') + ']';
      appendDiag('dl-miss', dlMiss);
      log('download-miss (' + elapsed + 'ms): ' + dlMiss);
      return audioMiss(evidence) || [];
    });
  });

  // ── Hook: `trackinfo` & `tap` (Song Details Sheet Block — Audio only) ───────

  myspoti.provide('trackinfo', function (input) {
    if (!settingBool('show_trackinfo', true)) return [];
    return withBudget(BUDGET.trackinfo, false, function () {
      var track = normalizeTrackInput(input);
      var book = myspoti.storage.get('cache.trackinfo') || {};
      var info = track.uri ? book[track.uri] : null;
      if (info && (info.evidenceVersion !== EXT_VERSION || (track.isrc && track.isrc !== info.isrc))) info = null;

      var blocks = [];
      if (info) {
        var qParts = [info.format];
        if (info.bitDepth) qParts.push(info.bitDepth + '-bit');
        if (info.sampleRate) {
          qParts.push((info.sampleRate % 1000 === 0 ? (info.sampleRate / 1000) : (info.sampleRate / 1000).toFixed(1)) + ' kHz');
        } else if (info.kbps) {
          qParts.push(info.kbps + ' kbps');
        }
        if (info.isrcMatched) qParts.push('ISRC match');
        blocks.push({
          type: 'card',
          title: 'Last lookup: ' + info.provider,
          subtitle: qParts.join(' · ') + (info.matchedTrack ? ('\n' + info.matchedTrack) : '')
        });
      } else {
        blocks.push({
          type: 'text',
          style: 'caption',
          text: 'Priorita audio Lossless FLAC: ' + effectiveAudioOrder().slice(0, 6).join(' -> ')
        });
      }

      if (track.isrc) {
        blocks.push({
          type: 'text',
          style: 'caption',
          text: 'ISRC traccia: ' + track.isrc
        });
      }

      return [{
        type: 'section',
        title: 'Lossless FLAC',
        blocks: blocks
      }];
    });
  });

  myspoti.provide('tap', function (ev) {
    if (ev && ev.action === 'losslessflac.refresh') {
      try { myspoti.ui.refresh('trackinfo'); } catch (e) {}
    }
  });

  // ── Hook: `status` (Instant, non-blocking health summary) ───────────────────

  function computeSummaryState() {
    var tidalSess = myspoti.storage.get('tidal.session');
    var manualTidal = !!settingStr('tidal_token', '');
    var hasQobuzCreds = !!settingStr('qobuz_user_token', '');
    var neteaseOn = settingBool('netease_enabled', true);
    var monoOn = settingBool('tidal_enabled', true) && settingBool('monochrome_enabled', true);
    var poolAcc = myspoti.storage.get('pool.accounts');
    var poolDisc = myspoti.storage.get('pool.discovery');
    var poolStatus = getSanitizedPoolStatus();

    var pCounts = (poolAcc && poolAcc.data) ? {
      tidal: (poolAcc.data.tidal || []).length,
      qobuz: (poolAcc.data.qobuz || []).length,
      deezer: (poolAcc.data.deezer || []).length,
      apple: (poolAcc.data.apple || []).length,
      amazon: (poolAcc.data.amazon || []).length
    } : { tidal: 0, qobuz: 0, deezer: 0, apple: 0, amazon: 0 };

    var dCounts = (poolDisc && poolDisc.data) ? {
      tidal: (poolDisc.data.tidal || []).length,
      qobuz: (poolDisc.data.qobuz || []).length,
      deezer: (poolDisc.data.deezer || []).length
    } : { tidal: 0, qobuz: 0, deezer: 0 };

    var parts = [];
    if (neteaseOn) parts.push('NetEase FLAC');
    if (tidalSess && tidalSess.accessToken) parts.push('Tidal OAuth');
    else if (manualTidal) parts.push('Tidal Token');
    else if (monoOn && !isCooledDown('mono_v210:' + stripSlash(settingStr('monochrome_url', 'https://tracks.monochrome.st')).toLowerCase())) {
      parts.push('Monochrome');
    }
    if (hasQobuzCreds) parts.push('Qobuz Direct');
    if (pCounts.tidal + pCounts.qobuz + pCounts.deezer > 0) {
      parts.push('Pool (' + (pCounts.tidal + pCounts.qobuz + pCounts.deezer) + ' acc)');
    }
    if (settingBool('jiosaavn_enabled', true)) parts.push('JioSaavn 320k');
    if (settingBool('qqmusic_enabled', true)) parts.push('QQ Music');
    if (settingBool('youtube_enabled', true)) parts.push('YT Music');

    return {
      zeroConfigFlac: neteaseOn || monoOn,
      tidalConnected: !!(tidalSess && tidalSess.accessToken) || manualTidal,
      tidalUsername: (tidalSess && (tidalSess.username || tidalSess.countryCode)) || (manualTidal ? 'Token manuale' : ''),
      tidalExpires: (tidalSess && tidalSess.expiresAt) ? new Date(tidalSess.expiresAt).toISOString().substring(0, 16).replace('T', ' ') : '',
      qobuzConnected: hasQobuzCreds,
      poolBase: poolBaseUrl(),
      poolHasKey: !!poolReadKey(),
      poolStatus: poolStatus,
      poolAccounts: pCounts,
      poolDiscovery: dCounts,
      cooldownCount: Object.keys(getCooldownMap()).length,
      detail: (parts.join(' · ') || 'Fonti audio Lossless FLAC').substring(0, 118),
      logs: myspoti.storage.get('diag.recent') || []
    };
  }

  myspoti.provide('status', function () {
    var st = computeSummaryState();
    return {
      // This host-wide flag gates downloads too. The audio hook enforces its own setting.
      live: true,
      detail: settingBool('enable_audio_stream', true) ? 'Configured: ' + st.detail : 'Downloads only; streaming disabled'
    };
  });

  // ── Events: `auth` (Tidal OAuth2 PKCE) & `setting` (Buttons) ────────────────

  myspoti.on('auth', function (ev) {
    withBudget(BUDGET.page, false, function () {
      if (!ev) return;
      if (ev.error) {
        appendDiag('tidal', 'Login Tidal annullato: ' + ev.error);
        try { myspoti.page.post({ ok: false, message: 'Login Tidal non completato: ' + ev.error, state: computeSummaryState() }); } catch (e) {}
        return;
      }
      if (ev.url) {
        var out = exchangeTidalCallbackUrl(ev.url);
        if (out.ok) safeNotify('Lossless FLAC: Account Tidal collegato!');
        try { myspoti.page.post({ ok: out.ok, message: out.message, state: computeSummaryState() }); } catch (e) {}
      }
    });
  });

  myspoti.on('setting', function (ev) {
    if (!ev) return;
    // A previously warmed response must not survive a change of source or matching policy.
    if (!ev.pressed) {
      memStreamCache = {};
      memCatalogCache = {};
      recentStreamPick = {};
      return;
    }
    withBudget(BUDGET.page, false, function () {
      if (ev.key === 'btn_clear_cache') {
        clearAllCachesAndCooldowns();
        safeNotify('Lossless FLAC: cache e cooldown azzerati.');
      } else if (ev.key === 'btn_sync_pool') {
        if (!poolBaseUrl() || (poolRequiresKey(poolBaseUrl()) && !poolReadKey())) {
          getSanitizedPoolStatus();
          safeNotify('Lossless FLAC: nessun Cloud Pool configurato (opzionale). Le fonti FLAC integrate sono gia attive!');
          return;
        }
        var acc = getPoolAccounts(true);
        var disc = getPoolDiscovery(true);
        var totalAcc = (acc.tidal || []).length + (acc.qobuz || []).length + (acc.deezer || []).length;
        var totalInst = (disc.tidal || []).length + (disc.qobuz || []).length + (disc.deezer || []).length;
        appendDiag('pool', 'Sync completato: ' + totalAcc + ' account, ' + totalInst + ' istanze');
        safeNotify('Lossless FLAC Pool: ' + totalAcc + ' account, ' + totalInst + ' istanze.');
      }
    });
  });

  // ── Control Center WebView Page (`page` + `message`, CSP-clean inline UI) ───

  myspoti.provide('page', function () {
    var st = computeSummaryState();
    var logsHtml = st.logs.length
      ? st.logs.map(function (l) {
          return '<div class="log-row"><span class="ts">' + escHtml(l.at) + '</span> <span class="tag">' + escHtml(l.kind) + '</span> ' + escHtml(l.msg) + '</div>';
        }).join('')
      : '<div class="muted">Nessuna chiamata audio registrata finora. Se premi Play su un brano e qui non compare nulla, sposta Lossless FLAC SOPRA Spotify in Impostazioni -&gt; Sorgenti audio.</div>';

    var html =
      '<!doctype html><html lang="it"><head><meta charset="utf-8">' +
      '<meta name="viewport" content="width=device-width,initial-scale=1">' +
      '<style>' +
      'body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;background:#0d0e11;color:#eceef2;margin:0;padding:14px 16px 32px;font-size:14px;line-height:1.45}' +
      'h1{font-size:18px;margin:0 0 4px;color:#fff;font-weight:700}' +
      '.sub{color:#9aa0ac;font-size:12px;margin-bottom:14px}' +
      'h2{font-size:11px;text-transform:uppercase;letter-spacing:.08em;color:#8e96a4;margin:18px 0 8px}' +
      '.card{background:#16181d;border:1px solid #252932;border-radius:12px;padding:13px 14px;margin-bottom:10px}' +
      '.card.tip{border-color:#2f5d3e;background:#121c16}' +
      '.row{display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap}' +
      '.badge{font-size:11px;padding:3px 8px;border-radius:999px;font-weight:600}' +
      '.ok{background:rgba(29,185,84,.16);color:#4be382}' +
      '.warn{background:rgba(240,179,90,.16);color:#f3b861}' +
      'p{margin:6px 0 0;color:#a5acb8;font-size:13px}' +
      '.btns{display:flex;gap:8px;flex-wrap:wrap;margin-top:10px}' +
      'button{background:#1db954;color:#06130a;font-weight:700;border:0;border-radius:8px;padding:9px 13px;font-size:13px;cursor:pointer}' +
      'button.sec{background:#262a34;color:#e6e9ef;font-weight:600}' +
      'input,textarea{width:100%;box-sizing:border-box;background:#0f1115;color:#eef0f4;border:1px solid #2d323e;border-radius:8px;padding:9px 10px;font-size:13px;margin-top:8px}' +
      '#banner{margin:10px 0;padding:10px 12px;border-radius:10px;background:#1b2430;color:#9ecbff;font-size:13px;display:none;white-space:pre-wrap}' +
      '.grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px;margin-top:8px}' +
      '.stat{background:#101217;border-radius:8px;padding:8px 10px;font-size:12px;color:#b8beca}' +
      '.stat b{display:block;color:#fff;font-size:14px}' +
      '.log-box{max-height:220px;overflow-y:auto;background:#101217;border-radius:8px;padding:8px 10px;font-family:monospace;font-size:11px}' +
      '.log-row{padding:3px 0;border-bottom:1px solid #1c2029;word-break:break-word}' +
      '.ts{color:#6f7785}.tag{color:#4be382;font-weight:700}.muted{color:#777f8e;font-size:12px}' +
      'details{margin-top:10px;color:#9aa0ac;font-size:12px}summary{cursor:pointer;color:#cbd1dc}' +
      '</style></head><body>' +
      '<h1>Lossless FLAC v' + EXT_VERSION + '</h1>' +
      '<div class="sub">Streaming audio e download offline FLAC Hi-Res 24-bit, CD 16-bit, AAC 320k e MP3.</div>' +
      '<div id="banner"></div>' +

      '<div class="card tip">' +
      '<div class="row"><b>Passo fondamentale in Myspoti</b><span class="badge ok">Controlla 1 volta</span></div>' +
      '<p>Vai in <b>Impostazioni &rarr; Sorgenti audio</b> e verifica che <b>Lossless FLAC</b> sia al <b>1&deg; posto SOPRA &ldquo;Spotify&rdquo;</b> (usa la freccia <b>&uarr;</b>). Se &egrave; sotto Spotify (<i>&ldquo;Non interpellato: Spotify &egrave; sopra&rdquo;</i>), Myspoti non chiama mai l&rsquo;estensione!</p>' +
      '</div>' +

      '<h2>Fonti Audio Zero-Config Attive</h2>' +
      '<div class="card">' +
      '<div class="row"><b>Streaming &amp; Download Lossless</b>' +
      '<span class="badge ok">' + (st.zeroConfigFlac ? 'FLAC 24-bit/16-bit Attivo' : 'Fonti Standard Attive') + '</span></div>' +
      '<p>Zero-config FLAC sources: <b>NetEase Lossless / Hi-Res (FLAC)</b> and <b>Tidal / Monochrome</b>. Optional credentials unlock Qobuz, Tidal OAuth, Deezer, Amazon, QQ Music, or a Cloud Pool. <b>JioSaavn</b> and <b>YouTube Music</b> are lossy-only and skipped in FLAC mode.</p>' +
      '</div>' +

      '<h2>1. Test Rapido Stream Audio / Download</h2>' +
      '<div class="card">' +
      '<p>Prova subito la risoluzione reale di un brano (mostra fonte, formato FLAC/AAC, dimensione e tempo di risposta):</p>' +
      '<input id="probeArtist" value="Måneskin" placeholder="Artista (es. Måneskin)">' +
      '<input id="probeTitle" value="ZITTI E BUONI" placeholder="Titolo (es. ZITTI E BUONI)">' +
      '<input id="probeIsrc" value="" placeholder="ISRC opzionale">' +
      '<div class="btns"><button id="btnProbeAudio">Testa Audio / Download</button></div>' +
      '</div>' +

      '<h2>2. Account Tidal Personale (Opzionale · OAuth2 PKCE)</h2>' +
      '<div class="card">' +
      '<div class="row"><b>Tidal Hi-Res / Lossless</b>' +
      '<span id="tidalBadge" class="badge ' + (st.tidalConnected ? 'ok' : 'warn') + '">' +
      (st.tidalConnected ? ('Collegato · ' + escHtml(st.tidalUsername)) : 'Opzionale (FLAC integrato attivo)') + '</span></div>' +
      '<p>Opzionale: collega il tuo abbonamento Tidal HiFi/Max tramite login ufficiale OAuth2 PKCE.</p>' +
      '<div class="btns">' +
      '<button id="btnTidalLogin">Accedi con Tidal (PKCE)</button>' +
      '<button id="btnTidalLogout" class="sec">Disconnetti</button></div>' +
      '<details><summary>Il reindirizzamento non si &egrave; chiuso da solo?</summary>' +
      '<textarea id="cbUrl" rows="2" placeholder="https://tidal.com/android/login/auth?code=..."></textarea>' +
      '<div class="btns"><button id="btnManualCb" class="sec">Usa URL di callback</button></div></details>' +
      '</div>' +

      '<h2>3. Cloud Pool &amp; Manutenzione Cache</h2>' +
      '<div class="card">' +
      '<div class="row"><b>' + escHtml(st.poolBase || 'Cloud Pool non configurato') + '</b>' +
      '<span id="poolBadge" class="badge ' + (st.poolHasKey ? 'ok' : 'warn') + '">' +
      (st.poolHasKey ? 'Chiave v2 impostata' : 'Opzionale (non richiesto)') + '</span></div>' +
      '<div class="grid" id="poolGrid">' +
      '<div class="stat"><b>' + (st.poolAccounts.tidal + st.poolAccounts.qobuz + st.poolAccounts.deezer) + '</b>Account Pool (T:' + st.poolAccounts.tidal + ' Q:' + st.poolAccounts.qobuz + ' D:' + st.poolAccounts.deezer + ')</div>' +
      '<div class="stat"><b>' + (st.poolDiscovery.tidal + st.poolDiscovery.qobuz + st.poolDiscovery.deezer) + '</b>Istanze Scoperte (T:' + st.poolDiscovery.tidal + ' Q:' + st.poolDiscovery.qobuz + ' D:' + st.poolDiscovery.deezer + ')</div>' +
      '</div>' +
      '<div class="btns"><button id="btnSyncPool" class="sec">Sincronizza Cloud Pool</button>' +
      '<button id="btnClear" class="sec">Azzera Cache e Cooldown (' + st.cooldownCount + ')</button></div>' +
      '</div>' +

      '<h2>4. Registro Diagnostico Chiamate Audio</h2>' +
      '<div class="card"><div class="log-box" id="logBox">' + logsHtml + '</div></div>' +

      '<script>' +
      'function sendMsg(o){if(window.myspotiPage&&window.myspotiPage.send){window.myspotiPage.send(o)}else if(window.MyspotiPage&&window.MyspotiPage.postMessage){window.MyspotiPage.postMessage(JSON.stringify(o))}}' +
      'function showBanner(t){var b=document.getElementById("banner");b.style.display="block";b.textContent=t}' +
      'function esc(s){return String(s||"").replace(/&/g,"&amp;").replace(/</g,"&lt;").replace(/>/g,"&gt;")}' +
      'function onReply(o){if(!o)return;if(o.message)showBanner(o.message);var st=o.state;if(!st)return;' +
      'var tb=document.getElementById("tidalBadge");tb.textContent=st.tidalConnected?("Collegato · "+st.tidalUsername):"Opzionale (FLAC integrato attivo)";tb.className="badge "+(st.tidalConnected?"ok":"warn");' +
      'var pg=document.getElementById("poolGrid");pg.innerHTML="<div class=\\"stat\\"><b>"+(st.poolAccounts.tidal+st.poolAccounts.qobuz+st.poolAccounts.deezer)+"</b>Account Pool (T:"+st.poolAccounts.tidal+" Q:"+st.poolAccounts.qobuz+" D:"+st.poolAccounts.deezer+")</div><div class=\\"stat\\"><b>"+(st.poolDiscovery.tidal+st.poolDiscovery.qobuz+st.poolDiscovery.deezer)+"</b>Istanze Scoperte (T:"+st.poolDiscovery.tidal+" Q:"+st.poolDiscovery.qobuz+" D:"+st.poolDiscovery.deezer+")</div>";' +
      'document.getElementById("btnClear").textContent="Azzera Cache e Cooldown ("+st.cooldownCount+")";' +
      'if(st.logs&&st.logs.length){document.getElementById("logBox").innerHTML=st.logs.map(function(l){return "<div class=\\"log-row\\"><span class=\\"ts\\">"+esc(l.at)+"</span> <span class=\\"tag\\">"+esc(l.kind)+"</span> "+esc(l.msg)+"</div>"}).join("")}}' +
      'if(window.myspotiPage&&window.myspotiPage.onMessage){window.myspotiPage.onMessage(onReply)}' +
      'window.addEventListener("message",function(e){var d=e.data;if(typeof d==="string"){try{d=JSON.parse(d)}catch(x){}}onReply(d)});' +
      'document.getElementById("btnTidalLogin").onclick=function(){showBanner("Apertura finestra OAuth2 PKCE Tidal...");sendMsg({cmd:"tidal.login"})};' +
      'document.getElementById("btnTidalLogout").onclick=function(){sendMsg({cmd:"tidal.logout"})};' +
      'document.getElementById("btnManualCb").onclick=function(){sendMsg({cmd:"tidal.callback",url:document.getElementById("cbUrl").value})};' +
      'document.getElementById("btnSyncPool").onclick=function(){showBanner("Controllo Cloud Pool...");sendMsg({cmd:"pool.sync"})};' +
      'document.getElementById("btnClear").onclick=function(){sendMsg({cmd:"cache.clear"})};' +
      'document.getElementById("btnProbeAudio").onclick=function(){showBanner("Risoluzione stream FLAC/AAC in corso...");sendMsg({cmd:"probe.audio",artist:document.getElementById("probeArtist").value,title:document.getElementById("probeTitle").value,isrc:document.getElementById("probeIsrc").value})};' +
      '</script></body></html>';

    return {
      title: 'Lossless FLAC',
      html: html
    };
  });

  myspoti.provide('message', function (msg) {
    return withBudget(BUDGET.page, false, function () {
      var data = msg || {};
      var cmd = String(data.cmd || '');
      var message = 'Operazione completata.';

      if (cmd === 'tidal.login') {
        var started = startTidalPkceLogin();
        message = started.ok ? 'Completa il login Tidal nella schermata aperta.' : 'Impossibile aprire il login Tidal.';
      } else if (cmd === 'tidal.logout') {
        logoutTidalSession();
        message = 'Account Tidal scollegato.';
      } else if (cmd === 'tidal.callback') {
        var ex = exchangeTidalCallbackUrl(data.url || '');
        message = ex.message;
      } else if (cmd === 'pool.sync') {
        if (!poolBaseUrl() || (poolRequiresKey(poolBaseUrl()) && !poolReadKey())) {
          getSanitizedPoolStatus();
          message = 'Nessun Cloud Pool configurato (opzionale). Le fonti integrate NetEase FLAC Hi-Res/CD, JioSaavn 320k, QQ Music e YouTube Music sono gia attive!';
          appendDiag('pool', 'Cloud Pool opzionale non configurato');
        } else {
          var acc = getPoolAccounts(true);
          var disc = getPoolDiscovery(true);
          var pStat = getSanitizedPoolStatus();
          var accSum = (acc.tidal || []).length + (acc.qobuz || []).length + (acc.deezer || []).length + (acc.apple || []).length + (acc.amazon || []).length;
          var instSum = (disc.tidal || []).length + (disc.qobuz || []).length + (disc.deezer || []).length;
          message = 'Sync completato · Account Pool: ' + accSum + ' · Istanze trovate: ' + instSum +
            (pStat && pStat.error ? (' (' + pStat.error + ')') : '');
          appendDiag('pool', message);
        }
      } else if (cmd === 'cache.clear') {
        clearAllCachesAndCooldowns();
        message = 'Cache e cooldown azzerati.';
      } else if (cmd === 'probe.audio') {
        var t0 = Date.now();
        var pTrack = {
          uri: 'spotify:track:probe',
          id: 'probe',
          artist: String(data.artist || 'Måneskin'),
          artists: [String(data.artist || 'Måneskin')],
          title: String(data.title || 'ZITTI E BUONI'),
          album: '',
          durationMs: 0,
          isrc: String(data.isrc || '').trim() || undefined
        };
        var trace = [];
        var found = resolveAudioCandidates(pTrack, settingStr('preferred_quality', 'HI_RES_LOSSLESS'), false, 1, '', trace);
        var dt = Date.now() - t0;
        if (found.length) {
          var m0 = found[0];
          var mb = m0.sizeHint ? (' · ' + (m0.sizeHint / 1048576).toFixed(1) + ' MB') : '';
          var mTrk = m0.matchedTrack ? (' · «' + m0.matchedTrack + '»') : '';
          message = 'Stream OK (' + dt + 'ms): ' + describeMediaSource(m0) + mb + mTrk;
          appendDiag('probe', pTrack.artist + ' - ' + pTrack.title + ' -> ' + describeMediaSource(m0) + mb + mTrk + ' (' + dt + 'ms)');
        } else {
          message = 'Nessuna fonte ha restituito uno stream (' + dt + 'ms) [' + trace.join(', ') + ']';
          appendDiag('probe-miss', pTrack.artist + ' - ' + pTrack.title + ' [' + trace.join(', ') + ']');
        }
      }

      return {
        ok: true,
        message: message,
        state: computeSummaryState()
      };
    });
  });

})();
