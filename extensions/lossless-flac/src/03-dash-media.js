// ── 03-dash-media.js ──
  // ── Media Probing, MPEG-DASH fMP4 FLAC Normalization & Hook Shapers ─────────

  function resolveRelativeUrl(baseUrl, rel) {
    var s = decodeXmlEntities(String(rel || '').trim());
    if (!s) return '';
    if (/^https?:\/\//i.test(s)) return s;
    var base = String(baseUrl || '').trim();
    if (!base) return s;
    var qIdx = base.indexOf('?');
    var cleanBase = qIdx >= 0 ? base.substring(0, qIdx) : base;
    if (s.charAt(0) === '/') {
      var mOrigin = /^(https?:\/\/[^\/]+)/i.exec(cleanBase);
      return mOrigin ? mOrigin[1] + s : s;
    }
    var slash = cleanBase.lastIndexOf('/');
    var dir = slash > 8 ? cleanBase.substring(0, slash + 1) : cleanBase + '/';
    return dir + s;
  }

  function xmlAttr(tagText, attrName) {
    var re = new RegExp('\\b' + attrName + '\\s*=\\s*"([^"]*)"', 'i');
    var m = re.exec(tagText);
    if (m) return m[1];
    var reSingle = new RegExp("\\b" + attrName + "\\s*=\\s*'([^']*)'", 'i');
    var m2 = reSingle.exec(tagText);
    return m2 ? m2[1] : '';
  }

  function escapeXmlAttr(s) {
    return String(s || '')
      .replace(/&/g, '&amp;')
      .replace(/"/g, '&quot;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;');
  }

  /**
   * Normalizes a Tidal / HiFi MPEG-DASH `.mpd` XML document so Myspoti's `DashLive.parse`
   * always receives a single FLAC `<Representation>` with absolute `https://` `initialization`
   * and `media` attributes on `<SegmentTemplate>` (since `<BaseURL>` alone is rejected by Myspoti).
   */
  function normalizeDashFlacMpd(rawXml, manifestOriginUrl, wantHiRes) {
    var xml = String(rawXml || '').trim();
    if (!xml || xml.indexOf('<MPD') < 0) return null;

    var docBaseMatch = /<BaseURL[^>]*>([^<]+)<\/BaseURL>/i.exec(xml);
    var docBase = docBaseMatch ? resolveRelativeUrl(manifestOriginUrl, docBaseMatch[1]) : manifestOriginUrl;

    // Collect <Representation ...>...</Representation> or self-closing <Representation .../>
    var repRegex = /<Representation\b([^>]*?)(?:\/>|>([\s\S]*?)<\/Representation>)/gi;
    var reps = [];
    var m;
    while ((m = repRegex.exec(xml)) !== null) {
      var attrs = m[1] || '';
      var inner = m[2] || '';
      var codecs = xmlAttr(attrs, 'codecs').toLowerCase();
      var mime = xmlAttr(attrs, 'mimeType').toLowerCase();
      var bw = parseInt(xmlAttr(attrs, 'bandwidth') || '0', 10) || 0;
      var sr = parseInt(xmlAttr(attrs, 'audioSamplingRate') || '0', 10) || 0;
      var isFlac = codecs ? codecs === 'flac' : mime === 'audio/flac' || mime === 'audio/x-flac';
      reps.push({
        full: m[0],
        attrs: attrs,
        inner: inner,
        isFlac: isFlac,
        bandwidth: bw,
        sampleRate: sr
      });
    }

    var chosen = null;
    var flacReps = reps.filter(function (r) { return r.isFlac; });
    if (flacReps.length > 0) {
      flacReps.sort(function (a, b) {
        if (!wantHiRes) {
          var aCd = a.sampleRate > 0 && a.sampleRate <= 48000 ? 1 : 0;
          var bCd = b.sampleRate > 0 && b.sampleRate <= 48000 ? 1 : 0;
          if (aCd !== bCd) return bCd - aCd;
        }
        return (b.bandwidth - a.bandwidth) || (b.sampleRate - a.sampleRate);
      });
      chosen = flacReps[0];
    } else if (reps.length === 1 && !xmlAttr(reps[0].attrs, 'codecs') &&
        /<AdaptationSet\b[^>]*(?:\bcodecs=["']flac["']|\bmimeType=["']audio\/(?:x-)?flac["'])/i.test(xml)) {
      chosen = reps[0];
    } else {
      return null;
    }

    // Remove unselected <Representation> blocks when an adaptive MPD had multiple codecs
    if (reps.length > 1) {
      for (var i = 0; i < reps.length; i++) {
        if (reps[i] !== chosen) {
          xml = xml.replace(reps[i].full, '');
        }
      }
    }

    var repBaseMatch = /<BaseURL[^>]*>([^<]+)<\/BaseURL>/i.exec(chosen.inner || '');
    var effectiveBase = repBaseMatch ? resolveRelativeUrl(docBase, repBaseMatch[1]) : docBase;

    // Rewrite <SegmentTemplate ...> so initialization and media are absolute https URLs
    var hasValidTemplate = false;
    xml = xml.replace(/<SegmentTemplate\b([^>]*)>/gi, function (whole, stAttrs) {
      var initVal = xmlAttr(stAttrs, 'initialization');
      var mediaVal = xmlAttr(stAttrs, 'media');
      if (!initVal || !mediaVal) return whole;
      var absInit = resolveRelativeUrl(effectiveBase, initVal);
      var absMedia = resolveRelativeUrl(effectiveBase, mediaVal);
      if (!/^https?:\/\//i.test(absInit) || !/^https?:\/\//i.test(absMedia)) return whole;
      hasValidTemplate = true;
      var updated = stAttrs
        .replace(/\binitialization\s*=\s*(?:"[^"]*"|'[^']*')/i, 'initialization="' + escapeXmlAttr(absInit) + '"')
        .replace(/\bmedia\s*=\s*(?:"[^"]*"|'[^']*')/i, 'media="' + escapeXmlAttr(absMedia) + '"');
      return '<SegmentTemplate' + updated + '>';
    });

    if (!hasValidTemplate || xml.indexOf('<SegmentTimeline') < 0) return null;

    // Strip <BaseURL> elements now that SegmentTemplate holds full URLs
    xml = xml.replace(/<BaseURL[^>]*>[\s\S]*?<\/BaseURL>\s*/gi, '');

    // Bandwidth is not bit depth. Do not borrow values from other representations.
    return {
      manifestBase64: myspoti.util.base64Encode(xml),
      sampleRate: chosen.sampleRate || undefined,
      urlSample: (/initialization="([^"]+)"/i.exec(xml) || [])[1] || ''
    };
  }

  /**
   * Extracts remaining lifetime (ms) from signed CDN URLs (`token=1774196362~...`, `expires=`, `exp=`).
   */
  function urlRemainingMs(rawUrl) {
    if (!rawUrl) return null;
    var s = decodeXmlEntities(String(rawUrl));
    var candidates = [
      /[?&](?:expires|exp|e|wsTime)=(\d{10,13})/i.exec(s),
      /[?&]token=(\d{10})~/i.exec(s),
      /(?:^|[~;])exp=(\d{10,13})(?:\D|$)/i.exec(s)
    ];
    var remaining = null;
    for (var i = 0; i < candidates.length; i++) {
      if (candidates[i]) {
        var n = parseInt(candidates[i][1], 10);
        if (n > 1000000000 && n < 100000000000) n *= 1000;
        var diff = n - Date.now();
        if (remaining === null || diff < remaining) remaining = diff;
      }
    }
    return remaining;
  }

  // Exact byte-accurate STREAMINFO verification from base64-encoded prefix bytes.
  function flacStreamInfoBytes(bytes) {
    if (!bytes || bytes.length < 42) return null;
    if (bytes[0] !== 0x66 || bytes[1] !== 0x4c || bytes[2] !== 0x61 || bytes[3] !== 0x43) return null; // "fLaC"
    var blockType = bytes[4] & 0x7f;
    if (blockType !== 0 || bytes[5] !== 0 || bytes[6] !== 0 || bytes[7] !== 34) return null;
    var minBlock = (bytes[8] << 8) | bytes[9];
    var maxBlock = (bytes[10] << 8) | bytes[11];
    if (minBlock < 16 || maxBlock < minBlock) return null;
    var hz = (bytes[18] << 12) | (bytes[19] << 4) | (bytes[20] >> 4);
    var bits = (((bytes[20] & 1) << 4) | (bytes[21] >> 4)) + 1;
    if (hz < 8000 || hz > 768000 || bits < 8 || bits > 32) return null;
    return { format: 'flac', sampleRate: hz, bitDepth: bits };
  }

  // Legacy UTF-8 transport fallback for older hosts that do not send bodyBase64.
  function flacStreamInfo(body) {
    if (body.length < 22 || body.substring(0, 4) !== 'fLaC' ||
        (body.charCodeAt(4) !== 0 && body.charCodeAt(4) !== 128 && body.charCodeAt(4) !== 0xfffd) ||
        body.charCodeAt(5) !== 0 || body.charCodeAt(6) !== 0 || body.charCodeAt(7) !== 34) return null;
    var info = { format: 'flac' };
    // Preserve legacy UTF-8 transport when byte boundaries were lost. Reject even a
    // damaged prefix if it could not represent 42 bytes. Never infer its bit depth.
    var damaged = /[^\x00-\xff]/.test(body);
    if (damaged || body.length !== 42) {
      var possible = 0;
      for (var i = 0; i < body.length; i++) {
        var c = body.charCodeAt(i);
        possible += c < 128 ? 1 : c < 2048 ? 2 : 3;
      }
      if (possible < 42) return null;
      if (damaged || body.length < 42) return info;
    }
    var minBlock = (body.charCodeAt(8) << 8) | body.charCodeAt(9);
    var maxBlock = (body.charCodeAt(10) << 8) | body.charCodeAt(11);
    if (minBlock < 16 || maxBlock < minBlock) return null;
    var hz = (body.charCodeAt(18) << 12) | (body.charCodeAt(19) << 4) | (body.charCodeAt(20) >> 4);
    var bits = (((body.charCodeAt(20) & 1) << 4) | (body.charCodeAt(21) >> 4)) + 1;
    if (!hz || bits < 4) return null;
    if (hz >= 8000 && hz <= 768000 && bits >= 8 && bits <= 32) {
      info.sampleRate = hz;
      info.bitDepth = bits;
    }
    return info;
  }

  /**
   * Probes the first 42 bytes of a direct stream URL (`Range: bytes=0-41`) to confirm real audio,
   * extract total byte size from `Content-Range`, and detect format (`flac`, `mp3`, `m4a`, `webm`).
   */
  function probeAudioStream(url, extraHeaders, timeoutMs, knownMigrationTarget) {
    if (!url || !/^https?:\/\//i.test(url)) return null;
    var lease = urlRemainingMs(url);
    if (lease !== null && lease <= 5000) { noteLookupSignal('expired-link'); return null; }
    var h = { 'Range': 'bytes=0-41' };
    if (extraHeaders) {
      for (var k in extraHeaders) {
        if (Object.prototype.hasOwnProperty.call(extraHeaders, k)) h[k] = extraHeaders[k];
      }
    }
    var r = httpGet(url, h, timeoutMs || 4500, 42, 3);
    var canonicalUrl = (r.finalUrl && r.finalUrl !== url) ? r.finalUrl : '';
    if (!canonicalUrl && r.status === 308 && knownMigrationTarget && headerValue(r.headers, 'location') === knownMigrationTarget) {
      if (!hasTime(2200)) return null;
      r = httpGet(knownMigrationTarget, h, timeoutMs || 4500, 42, 3);
      canonicalUrl = (r.finalUrl && r.finalUrl !== url) ? r.finalUrl : knownMigrationTarget;
    }
    if (r.status !== 200 && r.status !== 206) return null;
    var ct = headerValue(r.headers, 'content-type').toLowerCase();
    if (ct.indexOf('text/html') >= 0 || ct.indexOf('application/json') >= 0 || ct.indexOf('text/plain') >= 0) return null;

    var totalBytes = 0;
    var cr = headerValue(r.headers, 'content-range');
    if (r.status === 206 && cr && !/^bytes 0-\d+\/(?:\d+|\*)$/i.test(cr)) return null;
    var crMatch = /\/(\d+)\s*$/.exec(cr);
    if (crMatch) {
      totalBytes = parseInt(crMatch[1], 10) || 0;
    } else if (r.status === 200) {
      totalBytes = parseInt(headerValue(r.headers, 'content-length') || '0', 10) || 0;
    }
    if (totalBytes > 0 && totalBytes < 24576) return null;

    var rawBytes = r.bodyBase64 ? base64ToBytes(r.bodyBase64) : null;
    var body = r.text || '';
    var isFlacPrefix = rawBytes && rawBytes.length >= 4
      ? (rawBytes[0] === 0x66 && rawBytes[1] === 0x4c && rawBytes[2] === 0x61 && rawBytes[3] === 0x43)
      : body.indexOf('fLaC') === 0;
    if (isFlacPrefix) {
      var info = rawBytes ? flacStreamInfoBytes(rawBytes) : flacStreamInfo(body);
      if (!info) return null;
      info.totalBytes = totalBytes;
      info.canonicalUrl = canonicalUrl;
      return info;
    }
    var hasId3 = rawBytes && rawBytes.length >= 3
      ? (rawBytes[0] === 0x49 && rawBytes[1] === 0x44 && rawBytes[2] === 0x33)
      : body.indexOf('ID3') === 0;
    var hasMpegSync = rawBytes && rawBytes.length >= 2 && rawBytes[0] === 0xff && (rawBytes[1] & 0xe0) === 0xe0;
    if (hasId3 || hasMpegSync || ct.indexOf('mpeg') >= 0 || ct.indexOf('mp3') >= 0) {
      return { format: 'mp3', totalBytes: totalBytes, canonicalUrl: canonicalUrl };
    }
    var hasFtyp = rawBytes && rawBytes.length >= 8
      ? (rawBytes[4] === 0x66 && rawBytes[5] === 0x74 && rawBytes[6] === 0x79 && rawBytes[7] === 0x70)
      : (body.length >= 8 && body.substring(4, 8) === 'ftyp');
    if (hasFtyp) {
      var textProbe = rawBytes ? bytesToAscii(rawBytes) : body;
      if (textProbe.indexOf('dfLa') >= 0 || textProbe.indexOf('fLaC') >= 0) {
        return { format: 'flac', totalBytes: totalBytes, canonicalUrl: canonicalUrl };
      }
      return { format: 'm4a', totalBytes: totalBytes, canonicalUrl: canonicalUrl };
    }
    if (ct.indexOf('mp4') >= 0 || ct.indexOf('m4a') >= 0 || ct.indexOf('aac') >= 0) {
      return { format: 'm4a', totalBytes: totalBytes, canonicalUrl: canonicalUrl };
    }
    var hasOgg = rawBytes && rawBytes.length >= 4
      ? (rawBytes[0] === 0x4f && rawBytes[1] === 0x67 && rawBytes[2] === 0x67 && rawBytes[3] === 0x53)
      : body.indexOf('OggS') === 0;
    var hasEbml = rawBytes && rawBytes.length >= 4 &&
      rawBytes[0] === 0x1a && rawBytes[1] === 0x45 && rawBytes[2] === 0xdf && rawBytes[3] === 0xa3;
    if (hasOgg || hasEbml || ct.indexOf('webm') >= 0 || ct.indexOf('opus') >= 0 || ct.indexOf('ogg') >= 0) {
      return { format: 'webm', totalBytes: totalBytes, canonicalUrl: canonicalUrl };
    }
    return null;
  }

  function bytesToAscii(bytes) {
    var s = '';
    for (var i = 0; i < bytes.length; i++) {
      var c = bytes[i];
      s += (c >= 32 && c <= 126) ? String.fromCharCode(c) : ' ';
    }
    return s;
  }

  var FORBIDDEN_MEDIA_HEADERS = {
    'host': 1, 'content-length': 1, 'connection': 1, 'cookie': 1, 'set-cookie': 1,
    'transfer-encoding': 1, 'proxy-authorization': 1, 'upgrade': 1, 'x-forwarded-for': 1
  };

  function sanitizeMediaHeaders(headers) {
    if (!headers) return undefined;
    var clean = {};
    var count = 0;
    for (var k in headers) {
      if (!Object.prototype.hasOwnProperty.call(headers, k)) continue;
      if (FORBIDDEN_MEDIA_HEADERS[String(k).toLowerCase()]) continue;
      if (headers[k] != null && String(headers[k]).indexOf('\n') < 0) {
        clean[k] = String(headers[k]).substring(0, 1900);
        count++;
      }
    }
    return count > 0 ? clean : undefined;
  }

  function qualityTierRank(media) {
    if (!media) return 0;
    if (media.format === 'flac' || media.format === 'dash-flac') {
      return (media.bitDepth && media.bitDepth > 16) || (media.sampleRate && media.sampleRate > 48000) ? 3 : 2;
    }
    return 1;
  }

  function describeMediaSource(media) {
    var parts = [media.provider || 'Source'];
    if (media.format === 'flac' || media.format === 'dash-flac') {
      parts.push('FLAC');
      if (media.bitDepth) parts.push(media.bitDepth + '-bit');
      if (media.sampleRate) {
        var khz = media.sampleRate % 1000 === 0 ? String(media.sampleRate / 1000) : (media.sampleRate / 1000).toFixed(1);
        parts.push(khz + 'kHz');
      }
    } else if (media.format === 'm4a') {
      parts.push(media.kbps ? ('AAC ' + media.kbps + 'k') : 'AAC');
    } else if (media.format === 'mp3') {
      parts.push(media.kbps ? ('MP3 ' + media.kbps + 'k') : 'MP3');
    } else if (media.format === 'webm') {
      parts.push(media.kbps ? ('Opus ' + media.kbps + 'k') : 'Opus');
    }
    return parts.join(' · ').substring(0, 80);
  }

  function toStreamSource(media, track) {
    if (!media) return null;
    var durMs = Math.round(Number(media.durationMs || (track && track.durationMs) || 0));
    var out = {
      durationMs: durMs > 0 ? durMs : undefined,
      source: describeMediaSource(media)
    };
    var cleanHeaders = sanitizeMediaHeaders(media.headers);
    if (cleanHeaders) out.headers = cleanHeaders;

    if (media.format === 'dash-flac') {
      if (!hostHas('audio.manifest') || !media.manifest) return null;
      out.manifest = media.manifest;
      out.mimeType = 'audio/flac';
    } else {
      if (!media.url) return null;
      out.url = media.url;
      out.mimeType = media.format === 'm4a'
        ? 'audio/mp4'
        : media.format === 'mp3'
          ? 'audio/mpeg'
          : media.format === 'webm'
            ? 'audio/webm'
            : 'audio/flac';
    }

    if (hostHas('audio.quality')) {
      out.codec = media.format === 'm4a'
        ? 'aac'
        : media.format === 'mp3'
          ? 'mp3'
          : media.format === 'webm'
            ? 'opus'
            : 'flac';
      if (out.codec === 'flac' && media.bitDepth >= 8 && media.bitDepth <= 32) out.bitDepth = media.bitDepth;
      if (media.sampleRate >= 8000 && media.sampleRate <= 768000) out.sampleRate = media.sampleRate;
    }

    // An unknown lifetime can use a conservative default; an expired one cannot.
    var rem = urlRemainingMs(media.url || media.urlSample || '');
    if (rem !== null && rem <= 5000) return null;
    if (hostHas('audio.expires')) {
      var guard = rem === null ? 0 : Math.min(30000, Math.max(5000, Math.ceil(rem * 2 / 3)));
      out.expiresInMs = rem === null ? STREAM_CACHE_MS : Math.min(rem - guard, 600000);
    }
    return out;
  }

  function toDownloadFile(media) {
    if (!media) return null;
    if (media.format !== 'flac' && media.format !== 'dash-flac' && media.format !== 'm4a' && media.format !== 'mp3') {
      return null;
    }
    var f = {
      format: media.format,
      provider: (media.provider || 'Source').substring(0, 40),
      isrcMatched: !!media.isrcMatched
    };
    if (media.format === 'dash-flac') {
      if (!media.manifest) return null;
      f.manifest = media.manifest;
    } else {
      if (!media.url) return null;
      f.url = media.url;
    }
    var cleanHeaders = sanitizeMediaHeaders(media.headers);
    if (cleanHeaders) f.headers = cleanHeaders;
    if ((media.format === 'flac' || media.format === 'dash-flac') && media.bitDepth >= 8 && media.bitDepth <= 32) {
      f.bitDepth = media.bitDepth;
    }
    if (media.sampleRate >= 8000 && media.sampleRate <= 768000) {
      f.sampleRate = media.sampleRate;
    }
    if (media.sizeHint && media.sizeHint > 0) {
      f.sizeHint = Math.round(media.sizeHint);
    }
    return f;
  }
