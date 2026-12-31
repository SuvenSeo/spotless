// ── 02-matching.js ──
  // ── Metadata Matching Gate (Core-Title Token Overlap, Edition/Live & Duration) ─

  var TITLE_STOPWORDS = {
    'il': 1, 'lo': 1, 'la': 1, 'i': 1, 'gli': 1, 'le': 1, 'l': 1,
    'un': 1, 'uno': 1, 'una': 1,
    'di': 1, 'del': 1, 'dello': 1, 'della': 1, 'dei': 1, 'degli': 1, 'delle': 1, 'd': 1,
    'a': 1, 'ad': 1, 'al': 1, 'allo': 1, 'alla': 1, 'ai': 1, 'agli': 1, 'alle': 1,
    'da': 1, 'dal': 1, 'dallo': 1, 'dalla': 1, 'dai': 1, 'dagli': 1, 'dalle': 1,
    'in': 1, 'nel': 1, 'nello': 1, 'nella': 1, 'nei': 1, 'negli': 1, 'nelle': 1,
    'su': 1, 'sul': 1, 'sullo': 1, 'sulla': 1, 'sui': 1, 'sugli': 1, 'sulle': 1,
    'con': 1, 'per': 1, 'tra': 1, 'fra': 1, 'e': 1, 'ed': 1, 'o': 1, 'che': 1,
    'non': 1, 'come': 1, 'canzone': 1, 'song': 1,
    'the': 1, 'an': 1, 'of': 1, 'to': 1, 'on': 1, 'at': 1, 'by': 1, 'for': 1,
    'with': 1, 'from': 1, 'and': 1, 'or': 1,
    'el': 1, 'los': 1, 'las': 1, 'de': 1, 'por': 1, 'para': 1, 'y': 1,
    'les': 1, 'du': 1, 'des': 1, 'au': 1, 'aux': 1, 'et': 1
  };

  var TRIBUTE_ARTIST_RE = /\b(?:karaoke|tribute|tributo|cover\s+band|originally\s+performed|made\s+famous\s+by|in\s+the\s+style\s+of|8[\s-]*bit|lullaby|sunfly|ameritz|party\s+tyme|hit\s+crew|piano\s+tribute)\b|伴奏/i;

  var DASH_QUALIFIER_RE = /\b(?:live|dal\s+vivo|in\s+concerto|concerto|unplugged|mtv\s+unplugged|san\s*siro|sansiro|modena\s+park|circo\s+massimo|campovolo|arena\s+di\s+verona|wembley|buenos\s+aires|knebworth|budokan|tour|remaster(?:ed)?|deluxe|bonus|explicit|clean|version|versione|edit|mix|remix|rmx|acoustic|acustica|acustico|naked|stripped|instrumental|strumentale|karaoke|demo|tales|mono|stereo|cover|reprise|ost|soundtrack|from\s+|dal\s+film|sanremo|eurovision|session|recorded\s+at|live\s*kom|19\d\d|20\d\d)\b|现场|演唱会|音乐会|不插电|伴奏/i;

  var PAREN_KEEP_PART_RE = /^(?:pt\.?s?\.?|part(?:e|s)?|act|vol\.?|no\.?|chapter|cap\.?)\s*(?:[0-9]+|[ivx]+)(?:\s*[-–]\s*[0-9ivx]+)?$/i;

  var QUAL_LIVE_RE = /\b(?:live|dal\s+vivo|in\s+concerto|concerto|unplugged|live\s*kom|san\s*siro|sansiro|modena\s+park|circo\s+massimo|campovolo|arena\s+di\s+verona|wembley|buenos\s+aires|knebworth|budokan|live\s+at|live\s+in|live\s+from|recorded\s+live|on\s+stage)\b|现场|演唱会|音乐会|不插电|ライヴ|ライブ/i;

  var ALBUM_LIVE_RE = /(?:\(|\b)(?:live\b(?!\s+(?:forever|your\b|it\b|my\b|a\b|for\b|life\b|fast\b|and\s+let\b))|dal\s+vivo\b|in\s+concerto\b|unplugged\b|live\s*kom\b|modena\s+park\b|san\s*siro\b|sansiro\b|circo\s+massimo\b|campovolo\b|pavarotti\s*(?:&|and)\s*friends\b|alive\s+(?:1997|2007)\b)|现场|演唱会|音乐会|不插电/i;

  var QUAL_UNPLUGGED_RE = /\bunplugged\b|不插电/i;
  var QUAL_ACOUSTIC_RE = /\b(?:acoustic|acustica|acustico|naked|stripped|piano\s+version|guitar\s+version|solo\s+piano)\b/i;
  var QUAL_REMIX_RE = /\b(?:remix(?:es)?|rmx|club\s+mix|extended\s+mix|dj\s+mix|dub\s+mix|vip\s+mix|mashup|bootleg|rework)\b/i;
  var QUAL_KARAOKE_RE = /\b(?:karaoke|backing\s+track|originally\s+performed|made\s+famous\s+by|tribute|tributo|cover\s+version|8[\s-]*bit|lullaby)\b|伴奏|卡拉ok/i;
  var QUAL_INSTRUMENTAL_RE = /\b(?:instrumental|strumentale|orchestral\s+version)\b|纯音乐|伴奏/i;
  var QUAL_ALTERED_RE = /\b(?:sped\s*up|slowed|nightcore|8d|reverb|demo\s+version|\bdemo\b|\btales\b)\b/i;

  function foldAccents(s) {
    return String(s || '')
      .replace(/[àáâãäåāăą]/g, 'a')
      .replace(/[æ]/g, 'ae')
      .replace(/[çćč]/g, 'c')
      .replace(/[ďđ]/g, 'd')
      .replace(/[èéêëēĕėęě]/g, 'e')
      .replace(/[ìíîïĩīĭį]/g, 'i')
      .replace(/[ñńň]/g, 'n')
      .replace(/[òóôõöøōŏő]/g, 'o')
      .replace(/[œ]/g, 'oe')
      .replace(/[ř]/g, 'r')
      .replace(/[śšş]/g, 's')
      .replace(/[ß]/g, 'ss')
      .replace(/[ťț]/g, 't')
      .replace(/[ùúûüũūŭůű]/g, 'u')
      .replace(/[ýÿ]/g, 'y')
      .replace(/[źżž]/g, 'z');
  }

  // A catalog hint learned while searching must not verify itself as the requested ID.
  function normalizedIsrc(value) {
    var code = String(value || '').replace(/[\s-]+/g, '').toUpperCase();
    return /^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$/.test(code) ? code : '';
  }

  function matchesRequestedIsrc(track, candidate) {
    return !!track.requestedIsrc && track.requestedIsrc === normalizedIsrc(candidate);
  }

  function normalizeTrackInput(track) {
    var t = track || {};
    var artists = Array.isArray(t.artists) && t.artists.length
      ? t.artists.map(function (a) { return String(a || '').trim(); }).filter(Boolean)
      : (t.artist ? [String(t.artist).trim()] : []);
    var primary = artists[0] || String(t.artist || '').trim();
    return {
      uri: String(t.uri || ''),
      id: String(t.id || (t.uri ? String(t.uri).split(':').pop() : '') || ''),
      title: String(t.title || '').trim(),
      artist: primary,
      artists: artists,
      artistsJoined: artists.join(', ') || primary,
      album: String(t.album || '').trim(),
      durationMs: Math.max(0, Number(t.durationMs || 0)),
      durationSec: t.durationMs ? Math.round(Number(t.durationMs) / 1000) : 0,
      isrc: normalizedIsrc(t.isrc),
      requestedIsrc: normalizedIsrc(t.isrc),
      ahead: !!t.ahead,
      requireFlac: t.requireFlac === true,
      patientFlac: t.patientFlac === true
    };
  }

  function stripFeaturing(s) {
    return String(s || '')
      .replace(/\s*[\(\[\{]\s*(?:feat\.?|ft\.?|featuring|with)\s+[^\)\]\}]*[\)\]\}]\s*/gi, ' ')
      .replace(/\s+(?:feat\.?|ft\.?|featuring)\s+.+$/i, '')
      .trim();
  }

  function normalizeMatchText(s) {
    var lower = stripFeaturing(s).toLowerCase();
    if (typeof lower.normalize === 'function') {
      lower = lower.normalize('NFD').replace(/[\u0300-\u036f]/g, '');
    }
    lower = foldAccents(lower);
    // Rhino-compatible ranges: keep script vowel signs and viramas;
    // do not transliterate or strip an entire title down to its Latin suffix.
    if (typeof lower.normalize === 'function') lower = lower.normalize('NFC');
    return lower
      .replace(/[\(\[\{]\s*(?:remaster(?:ed)?|deluxe|bonus|explicit|clean|album\s+version|single\s+version|radio\s+edit|original\s+master|official[^)\]\}]*)[^\)\]\}]*[\)\]\}]?/gi, ' ')
      .replace(/\bpts\.?(?=\s*[0-9ivx])/g, 'parts ')
      .replace(/\bpt\.?(?=\s*[0-9ivx])/g, 'part ')
      .replace(/[\u0964\u0965]/g, ' ')
      .replace(/[\u200c\u200d]/g, '')
      .replace(/[^\w\u00c0-\u024f\u0300-\u036f\u0370-\u03ff\u0400-\u04ff\u0590-\u05ff\u0600-\u06ff\u0900-\u0dff\u0e00-\u0e7f\u3040-\u30ff\u4e00-\u9fff\uac00-\ud7af]+/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
  }

  /**
   * Separates a song's core title from edition/live/remaster qualifiers in `rawTitle` & `rawAlbum`.
   * Prevents subtitle tags like `"Live Kom 015"` or `"Live"` from ever being treated as the song title.
   */
  function classifyEdition(rawTitle, rawAlbum, aliases) {
    var raw = stripFeaturing(String(rawTitle || '').trim());
    var quals = [];

    // 1. Extract non-leading parenthetical / bracketed blocks: `Song (Live)`, `Song [2020 Remaster]`
    // Keep leading `(I Can't Get No) Satisfaction` and part numbers `(Pt. 1)` in core title.
    var withoutParens = '';
    var idx = 0;
    var bracketRe = /[\(\[\{（【]([^)\]\}）】]{1,120})[\)\]\}）】]/g;
    var m;
    while ((m = bracketRe.exec(raw)) !== null) {
      var before = raw.substring(idx, m.index);
      var inside = String(m[1] || '').trim();
      var hasCoreBefore = (withoutParens + before).trim().length > 0;
      if (!hasCoreBefore || PAREN_KEEP_PART_RE.test(inside)) {
        withoutParens += before + ' ' + inside + ' ';
      } else {
        withoutParens += before + ' ';
        quals.push(inside);
      }
      idx = m.index + m[0].length;
    }
    withoutParens += raw.substring(idx);

    // 2. Split on spaced dash ` - ` / ` – ` / ` — `: if RHS is an edition/live/remaster qualifier, move to quals
    var dashParts = withoutParens.split(/\s+(?:[-–—])\s+/);
    var coreParts = [dashParts[0] || ''];
    for (var d = 1; d < dashParts.length; d++) {
      var seg = String(dashParts[d] || '').trim();
      if (!seg) continue;
      if (PAREN_KEEP_PART_RE.test(seg)) {
        coreParts.push(seg);
      } else if (DASH_QUALIFIER_RE.test(seg)) {
        quals.push(seg);
      } else {
        coreParts.push(seg);
      }
    }

    var coreDisplay = coreParts.join(' ').replace(/\s+/g, ' ').trim();
    if (!coreDisplay) coreDisplay = withoutParens.replace(/\s+/g, ' ').trim() || raw;

    // 3. Catch bare trailing `... Live` / `... Dal Vivo` without parentheses/dash (e.g. `Sally Live`)
    // without misclassifying songs titled `Live Forever` or `Live It Up`
    var bareTrail = /^(.*\S)\s+(live|dal\s+vivo|unplugged|acoustic|instrumental|karaoke|remix|cover|reprise)$/i.exec(coreDisplay);
    if (bareTrail && bareTrail[1].trim().length >= 2 && !/^(?:i|we|to|gonna|wanna|don't\s+wanna)$/i.test(bareTrail[1].trim())) {
      coreDisplay = bareTrail[1].trim();
      quals.push(bareTrail[2]);
    }

    var coreNorm = normalizeMatchText(coreDisplay);
    // Catalog subtitles can carry a version that is missing from the display title.
    // Only consume known version labels, never arbitrary translated title text.
    (aliases || []).forEach(function (alias) {
      if (QUAL_REMIX_RE.test(alias) || QUAL_ALTERED_RE.test(alias) || QUAL_KARAOKE_RE.test(alias) ||
          QUAL_INSTRUMENTAL_RE.test(alias) || QUAL_ACOUSTIC_RE.test(alias) || QUAL_LIVE_RE.test(alias) ||
          /\b(?:cover|reprise|radio edit|male version|female version)\b/i.test(alias)) quals.push(alias);
    });
    var qualStr = foldAccents(quals.join(' | ').toLowerCase());
    var albumStr = foldAccents(String(rawAlbum || '').toLowerCase());
    var albumNorm = normalizeMatchText(rawAlbum || '');
    var checkAlbum = !!(albumStr && albumNorm !== coreNorm);

    var isUnplugged = !!(QUAL_UNPLUGGED_RE.test(qualStr) || (checkAlbum && QUAL_UNPLUGGED_RE.test(albumStr)));
    var isLive = !!(isUnplugged || QUAL_LIVE_RE.test(qualStr) || (checkAlbum && ALBUM_LIVE_RE.test(albumStr)));
    var isAcoustic = !!(QUAL_ACOUSTIC_RE.test(qualStr) || (checkAlbum && QUAL_ACOUSTIC_RE.test(albumStr)));
    var isRemix = QUAL_REMIX_RE.test(qualStr) || (checkAlbum && QUAL_REMIX_RE.test(albumStr));
    var remixName = quals.filter(function (q) { return QUAL_REMIX_RE.test(q); })[0] || '';
    var version = qualStr.match(/\b(cover|reprise|radio\s+(?:edit|version|mix)|male|female|instrumental|sped\s+up|slowed|nightcore|acapella|a\s+cappella|extended\s+version|demo)\b/i);
    var film = qualStr.match(/(?:^|\|\s*)from\s+(?:the\s+(?:motion\s+picture|film|movie|original\s+soundtrack)\s+)?([^|]+)/i);
    var language = qualStr.match(/\b(tamil|hindi|malayalam|telugu|kannada|sinhala|english)(?:\s+version)?\b/i);
    var isKaraoke = !!(QUAL_KARAOKE_RE.test(qualStr) || (checkAlbum && QUAL_KARAOKE_RE.test(albumStr)));
    var isInstrumental = !!(QUAL_INSTRUMENTAL_RE.test(qualStr) || (checkAlbum && QUAL_INSTRUMENTAL_RE.test(albumStr)));
    var isAltered = QUAL_ALTERED_RE.test(qualStr) ||
      (checkAlbum && /\b(?:sped\s*up|slowed|nightcore|reverb|demo\s+version)\b/i.test(albumStr));

    return {
      coreDisplay: coreDisplay,
      coreNorm: coreNorm,
      qualStr: qualStr,
      live: isLive,
      unplugged: isUnplugged,
      acoustic: isAcoustic,
      remix: isRemix,
      mixName: normalizeMatchText(remixName.replace(/\b(?:remix|rmx|mix|extended|club|dub|vip)\b/ig, ' ')),
      version: version ? normalizeMatchText(version[1]) : '',
      film: film ? normalizeMatchText(film[1]) : '',
      language: language ? language[1] : '',
      clean: /\bclean\b/.test(qualStr),
      explicit: /\bexplicit\b/.test(qualStr),
      karaoke: isKaraoke,
      instrumental: isInstrumental,
      altered: isAltered
    };
  }

  function editionsCompatible(expEd, candEd) {
    if (expEd.karaoke !== candEd.karaoke) return false;
    if (expEd.instrumental !== candEd.instrumental) return false;
    if (expEd.remix !== candEd.remix) return false;
    if (expEd.mixName && candEd.mixName && expEd.mixName !== candEd.mixName) {
      var mA = ' ' + expEd.mixName + ' ';
      var mB = ' ' + candEd.mixName + ' ';
      if (mA.indexOf(mB) < 0 && mB.indexOf(mA) < 0) return false;
    }
    if (expEd.version !== candEd.version) return false;
    if ((expEd.clean && candEd.explicit) || (expEd.explicit && candEd.clean)) return false;
    if (expEd.language && candEd.language && expEd.language !== candEd.language) return false;
    if (expEd.film && candEd.film && expEd.film !== candEd.film) return false;
    if (expEd.altered !== candEd.altered) return false;

    // Unplugged recordings may be tagged either `(Live)` or `(Acoustic)` or `(Unplugged)` across catalogs
    if (expEd.unplugged) {
      return candEd.live || candEd.acoustic || candEd.unplugged;
    }
    if (candEd.unplugged && !expEd.live && !expEd.acoustic) {
      return false;
    }
    if (expEd.live !== candEd.live) return false;
    if (expEd.acoustic !== candEd.acoustic) return false;
    return true;
  }

  function jaroWinkler(s1, s2) {
    if (s1 === s2) return 1.0;
    if (!s1 || !s2) return 0.0;
    var len1 = s1.length;
    var len2 = s2.length;
    if (len1 > 200) { s1 = s1.substring(0, 200); len1 = 200; }
    if (len2 > 200) { s2 = s2.substring(0, 200); len2 = 200; }

    var matchDist = Math.max(0, Math.floor(Math.max(len1, len2) / 2) - 1);
    var s1Matches = new Array(len1);
    var s2Matches = new Array(len2);
    var matches = 0;

    for (var i = 0; i < len1; i++) {
      var start = Math.max(0, i - matchDist);
      var end = Math.min(i + matchDist + 1, len2);
      for (var j = start; j < end; j++) {
        if (s2Matches[j]) continue;
        if (s1.charAt(i) !== s2.charAt(j)) continue;
        s1Matches[i] = true;
        s2Matches[j] = true;
        matches++;
        break;
      }
    }
    if (matches === 0) return 0.0;

    var k = 0;
    var transpositions = 0;
    for (var m = 0; m < len1; m++) {
      if (!s1Matches[m]) continue;
      while (!s2Matches[k]) k++;
      if (s1.charAt(m) !== s2.charAt(k)) transpositions++;
      k++;
    }

    var jaro = ((matches / len1) + (matches / len2) + ((matches - transpositions / 2) / matches)) / 3.0;
    var prefix = 0;
    var maxPrefix = Math.min(4, Math.min(len1, len2));
    while (prefix < maxPrefix && s1.charAt(prefix) === s2.charAt(prefix)) prefix++;
    return jaro + prefix * 0.1 * (1.0 - jaro);
  }

  function extractNumberTokens(tokens) {
    var nums = [];
    for (var i = 0; i < tokens.length; i++) {
      var w = tokens[i];
      if (/^\d+$/.test(w) || /^(?:ii|iii|iv|vi|vii|viii|ix)$/.test(w)) {
        nums.push(w);
      }
    }
    return nums.join(',');
  }

  function tokensFuzzyEqual(w1, w2) {
    if (w1 === w2) return true;
    if (w1.length < 4 || w2.length < 4) return false;
    if (Math.abs(w1.length - w2.length) > 2) return false;
    return jaroWinkler(w1, w2) >= 0.91;
  }

  function countTokenMatches(listA, listB) {
    var usedB = new Array(listB.length);
    var hits = 0;
    for (var i = 0; i < listA.length; i++) {
      for (var j = 0; j < listB.length; j++) {
        if (usedB[j]) continue;
        if (tokensFuzzyEqual(listA[i], listB[j])) {
          usedB[j] = true;
          hits++;
          break;
        }
      }
    }
    return hits;
  }

  function hasCjkChars(s) {
    return /[\u3040-\u30ff\u4e00-\u9fff\uac00-\ud7af]/.test(s);
  }

  /**
   * Computes similarity strictly between core song titles (`expCore` vs `candCore`),
   * requiring content-word overlap so shared prefixes (`"La canzone del sole"` vs `"La canzone della terra"`,
   * `"Come nelle favole"` vs `"Come vorrei"`) never produce false positives.
   */
  function coreTitleSimilarity(expCore, candCore) {
    if (!expCore || !candCore) return 0.0;
    if (expCore === candCore) return 1.0;
    if (expCore.replace(/\s+/g, '') === candCore.replace(/\s+/g, '')) return 0.96;

    // CJK unspaced title fallback
    if (hasCjkChars(expCore) || hasCjkChars(candCore)) {
      if (expCore.indexOf(candCore) >= 0 || candCore.indexOf(expCore) >= 0) {
        var ratio = Math.min(expCore.length, candCore.length) / Math.max(expCore.length, candCore.length);
        return ratio >= 0.75 ? (0.85 + 0.15 * ratio) : 0.0;
      }
      return jaroWinkler(expCore, candCore);
    }

    var tokA = expCore.split(' ').filter(Boolean);
    var tokB = candCore.split(' ').filter(Boolean);
    if (!tokA.length || !tokB.length) return 0.0;

    // Explicit number / Roman numeral mismatch guard (`Pt. 1` vs `Pt. 2`, `Song 2` vs `Song 3`)
    var numA = extractNumberTokens(tokA);
    var numB = extractNumberTokens(tokB);
    if (numA && numB && numA !== numB) return 0.0;

    var sigA = tokA.filter(function (w) { return !TITLE_STOPWORDS[w]; });
    var sigB = tokB.filter(function (w) { return !TITLE_STOPWORDS[w]; });
    if (!sigA.length) sigA = tokA;
    if (!sigB.length) sigB = tokB;

    var sigHits = countTokenMatches(sigA, sigB);
    if (sigHits === 0) return 0.0;

    var sigDice = (2 * sigHits) / (sigA.length + sigB.length);
    var allHits = countTokenMatches(tokA, tokB);
    var allDice = (2 * allHits) / (tokA.length + tokB.length);

    // If either core title has only 1 significant word (e.g. "Sally", "Un senso", "Come vorrei"),
    // that key word must match on both sides without unrelated extra content words.
    if ((sigA.length === 1 || sigB.length === 1) && sigDice < 0.99) {
      return 0.0;
    }
    if (sigDice < 0.72 || allDice < 0.68) {
      return 0.0;
    }

    var jw = jaroWinkler(expCore, candCore);
    return sigDice * 0.65 + jw * 0.35;
  }

  function splitArtistNames(raw) {
    var text = String(raw || '').trim();
    if (!text) return [];
    var parts = text
      .split(/\s*(?:,|;|&|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\bx\b)\s*/i)
      .map(function (s) { return s.trim(); })
      .filter(Boolean);
    var out = [];
    for (var i = 0; i < parts.length; i++) {
      var p = parts[i];
      var normWhole = normalizeMatchText(p);
      // Preserve short slash bands like AC/DC and K/DA as whole normalized names too.
      if (p.indexOf('/') >= 0) {
        if (normWhole) out.push(normWhole);
        p.split(/\s*\/\s*/).forEach(function (sub) {
          var ns = normalizeMatchText(sub);
          if (ns && ns !== normWhole) out.push(ns);
        });
      } else if (normWhole) {
        out.push(normWhole);
      }
    }
    return out;
  }

  function artistSimilarity(track, candArtist) {
    var strict = settingBool('strict_match', true);
    var rawCand = String(candArtist || '').trim();
    if (!track.artist) return 0.80;
    if (!rawCand) return strict ? 0.0 : 0.60;

    // Reject karaoke / tribute / cover bands unless explicitly searching for that artist
    if (TRIBUTE_ARTIST_RE.test(rawCand) && !TRIBUTE_ARTIST_RE.test(track.artistsJoined || track.artist)) {
      return 0.0;
    }

    var expList = [];
    if (track.artists && track.artists.length) {
      for (var ei = 0; ei < track.artists.length; ei++) {
        splitArtistNames(track.artists[ei]).forEach(function (a) {
          if (expList.indexOf(a) < 0) expList.push(a);
        });
      }
    } else {
      expList = splitArtistNames(track.artist);
    }
    var candList = splitArtistNames(rawCand);
    if (!expList.length || !candList.length) return 0.0;

    function scorePair(exp, ca) {
      if (ca === exp) return 1.0;
      if (ca.length >= 5 && exp.length >= 5) {
        var paddedCa = ' ' + ca + ' ';
        var paddedExp = ' ' + exp + ' ';
        if (paddedCa.indexOf(paddedExp) >= 0 || paddedExp.indexOf(paddedCa) >= 0) {
          return 0.94;
        }
      }
      var jw = jaroWinkler(exp, ca);
      return jw >= 0.90 ? jw : 0;
    }

    var primaryExp = expList[0];
    var bestPrimary = 0;
    for (var i = 0; i < candList.length; i++) {
      var ps = scorePair(primaryExp, candList[i]);
      if (ps > bestPrimary) bestPrimary = ps;
      if (bestPrimary === 1.0) break;
    }

    // Allow secondary billed artist match (e.g. collaborator listed first on another catalog) with a small penalty.
    if (bestPrimary < (strict ? 0.85 : 0.72) && expList.length > 1) {
      var secondaryBest = 0;
      for (var se = 1; se < expList.length; se++) {
        for (var sc = 0; sc < candList.length; sc++) {
          var ss = scorePair(expList[se], candList[sc]);
          if (ss > secondaryBest) secondaryBest = ss;
        }
      }
      if (secondaryBest >= 0.90) bestPrimary = secondaryBest - 0.12;
    }

    if (bestPrimary < (strict ? 0.85 : 0.72)) return 0.0;

    // Penalize unrequested extra collaborators so solo recordings always outrank duet versions.
    if (candList.length > expList.length) {
      var extraCount = 0;
      for (var c = 0; c < candList.length; c++) {
        var matchedAny = false;
        for (var e = 0; e < expList.length; e++) {
          if (candList[c] === expList[e] || jaroWinkler(candList[c], expList[e]) >= 0.90) {
            matchedAny = true;
            break;
          }
        }
        if (!matchedAny) extraCount++;
      }
      if (extraCount > 0) {
        bestPrimary = Math.max(0.78, bestPrimary - 0.12 * Math.min(extraCount, 2));
      }
    }

    return bestPrimary;
  }

  /**
   * Builds smart primary & fallback search queries for a track so tour/remaster suffixes
   * (e.g. `"Un senso - Live Kom 015"`, `"Certe notti - 2020 Remaster"`) never pollute search results
   * with unrelated tracks from the same album.
   */
  function buildTrackSearchQueries(track) {
    var ed = classifyEdition(track.title, track.album);
    var core = ed.coreDisplay || track.title || '';
    var artist = String(track.artist || '').replace(/['’`´]/g, ' ').replace(/\s+/g, ' ').trim();
    var firstArtist = artist.split(/\s*(?:,|;|&|\bfeat\.?\b|\bft\.?\b)\s*/i)[0].trim();
    var cleanCore = core.replace(/['’`´]/g, ' ').replace(/\s+/g, ' ').trim();

    var queries = [];
    function addQ(q) {
      var s = String(q || '').replace(/\s+/g, ' ').trim();
      if (!s) return;
      for (var i = 0; i < queries.length; i++) {
        if (queries[i].toLowerCase() === s.toLowerCase()) return;
      }
      queries.push(s);
    }

    if (ed.remix) {
      addQ((track.title + ' ' + artist).trim());
      addQ((artist + ' ' + cleanCore).trim());
      addQ((cleanCore + ' ' + firstArtist).trim());
    } else if (ed.live) {
      addQ((cleanCore + ' Live ' + artist).trim());
      addQ((cleanCore + ' ' + artist).trim());
      addQ((cleanCore + ' ' + firstArtist).trim());
    } else if (ed.acoustic) {
      addQ((cleanCore + ' Acoustic ' + artist).trim());
      addQ((cleanCore + ' ' + artist).trim());
      addQ((cleanCore + ' ' + firstArtist).trim());
    } else {
      addQ((cleanCore + ' ' + artist).trim());
      addQ((artist + ' ' + cleanCore).trim());
      addQ((cleanCore + ' ' + firstArtist).trim());
    }
    return queries;
  }

  function matchLengthToleranceSec(strict, isLive) {
    if (isLive) return strict ? 22 : 30;
    var raw = parseInt(settingStr('match_length_tolerance_sec', '10'), 10);
    var configured = isNaN(raw) ? 10 : Math.max(2, Math.min(30, raw));
    return strict ? configured : Math.max(configured, 18);
  }

  /**
   * Scores a candidate `{ title, artist, album, durationSec, isrc }` against `track`.
   * Returns `<= 0` when rejected by core-title overlap, live/studio edition gate, artist gate, or duration gate.
   */
  function differentScripts(a, b) {
    var nonLatin = /[\u0370-\u03ff\u0400-\u04ff\u0590-\u05ff\u0600-\u06ff\u0900-\u0dff\u0e00-\u0e7f\u3040-\u30ff\u4e00-\u9fff\uac00-\ud7af]/;
    return !!a && !!b && nonLatin.test(a) !== nonLatin.test(b);
  }

  function scoreCandidate(track, cand, forDownload) {
    function reject(reason) {
      if (typeof noteLookupSignal === 'function') noteLookupSignal('match-' + reason);
      return -1;
    }
    if (!cand) return reject('metadata');
    var strict = settingBool('strict_match', true);
    var candDurSec = Number(cand.durationSec || (cand.durationMs ? cand.durationMs / 1000 : 0) || 0);
    var expDurSec = track.durationSec;

    var expEd = classifyEdition(track.title, track.album);
    var aliases = Array.isArray(cand.aliases) ? cand.aliases : [];
    var candEd = classifyEdition(cand.title || '', cand.album || '', aliases);
    // Accept a supplied exact alternate-script title, never a guess based on runtime alone.
    var aliasHit = aliases.some(function (alias) {
      return differentScripts(expEd.coreNorm, candEd.coreNorm) &&
        normalizeMatchText(alias) === expEd.coreNorm;
    });

    // Duration gate: Myspoti OfflineDownloader enforces [-5s, +15s] on downloads;
    // configurable tolerance (default 10s) on studio streams, 22s/30s on live recordings.
    var maxTol = matchLengthToleranceSec(strict, expEd.live);
    if (expDurSec > 0 && candDurSec > 0) {
      var diff = candDurSec - expDurSec;
      if (forDownload) {
        if (diff < -4.8 || diff > 14.5) return reject('duration');
      } else if (Math.abs(diff) > (expEd.live ? maxTol : Math.max(maxTol, strict ? 10 : 18))) {
        return reject('duration');
      }
    }

    // Exact ISRC match gets highest confidence (still verify edition compatibility against karaoke/live swaps)
    if (strict && track.requestedIsrc && normalizedIsrc(cand.isrc) && !matchesRequestedIsrc(track, cand.isrc)) return reject('isrc');
    if (matchesRequestedIsrc(track, cand.isrc)) {
      if (strict && !editionsCompatible(expEd, candEd)) return reject('edition');
      // An ID is strong evidence, not permission to overlook obvious contradictions.
      // An exact ISRC can still bridge different writing systems for the same recording.
      if (strict && expEd.coreNorm && candEd.coreNorm && !differentScripts(expEd.coreNorm, candEd.coreNorm) &&
          coreTitleSimilarity(expEd.coreNorm, candEd.coreNorm) < 0.72) return reject('title');
      if (strict && TRIBUTE_ARTIST_RE.test(cand.artist || '') && !TRIBUTE_ARTIST_RE.test(track.artistsJoined || track.artist)) return reject('artist');
      if (strict && track.artist && cand.artist && !differentScripts(track.artist, cand.artist) &&
          artistSimilarity(track, cand.artist) <= 0) return reject('artist');
      if (candEd.karaoke && !expEd.karaoke) return reject('edition');
      return 1.5;
    }

    if (!candEd.coreNorm || !expEd.coreNorm) return reject('metadata');

    if (strict && !editionsCompatible(expEd, candEd)) {
      return reject('edition');
    }

    var aSim = artistSimilarity(track, cand.artist || '');
    if (aSim <= 0) return reject('artist');

    if (aliasHit && (!track.artist || !expDurSec || !candDurSec || Math.abs(expDurSec - candDurSec) > Math.max(3, Math.min(6, maxTol)))) return reject('duration');
    // Without ISRC, honor the configured track length tolerance instead of a hidden 4-8s cap.
    if (strict && !expEd.live && expDurSec > 0 && candDurSec > 0 &&
        Math.abs(expDurSec - candDurSec) > maxTol) return reject('duration');
    var tSim = aliasHit ? 1.0 : coreTitleSimilarity(expEd.coreNorm, candEd.coreNorm);
    var minTitle = strict ? 0.82 : 0.72;
    if (tSim < minTitle) return reject('title');

    var durBonus = 0;
    if (expDurSec > 0 && candDurSec > 0) {
      var absDiff = Math.abs(candDurSec - expDurSec);
      if (absDiff <= 2) durBonus = 0.14;
      else if (absDiff <= 4) durBonus = 0.08;
      else if (absDiff <= 7) durBonus = 0.02;
      else durBonus = -0.06;
    }

    return tSim * 0.62 + aSim * 0.38 + durBonus;
  }

  function pickBestCandidate(track, list, mapper, forDownload) {
    if (!Array.isArray(list) || !list.length) return null;
    var bestItem = null;
    var bestScore = 0;
    for (var i = 0; i < list.length; i++) {
      var raw = list[i];
      var mapped = mapper ? mapper(raw) : raw;
      if (!mapped) continue;
      var sc = scoreCandidate(track, mapped, forDownload);
      if (sc > bestScore) {
        bestScore = sc;
        bestItem = mapped;
        bestItem._score = sc;
        if (sc >= 1.48) break;
      }
    }
    return bestItem;
  }

  // Optional Songlink / Odesli cross-catalog resolver (`api.song.link`, requires key since 2026)
  function resolveSonglinkLinks(track) {
    var apiKey = settingStr('songlink_key', '');
    if (!apiKey || !track.id || !hasTime(2500)) return null;
    var cacheKey = 'sl:' + track.id;
    if (memCatalogCache[cacheKey]) return memCatalogCache[cacheKey];
    var url = 'https://api.song.link/v1-alpha.1/links?url=' + enc('spotify:track:' + track.id) +
      '&userCountry=' + enc(settingStr('tidal_country', 'IT') || 'IT') +
      '&key=' + enc(apiKey);
    var r = httpGet(url, null, 2800);
    if (!r.ok || !r.json || !r.json.linksByPlatform) return null;
    var links = r.json.linksByPlatform;
    var out = {};
    if (links.tidal && links.tidal.entityUniqueId) {
      var tm = /(\d+)$/.exec(links.tidal.entityUniqueId);
      if (tm) out.tidalId = tm[1];
    }
    if (links.qobuz && links.qobuz.entityUniqueId) {
      var qm = /(\d+)$/.exec(links.qobuz.entityUniqueId);
      if (qm) out.qobuzId = qm[1];
    }
    if (links.deezer && links.deezer.entityUniqueId) {
      var dm = /(\d+)$/.exec(links.deezer.entityUniqueId);
      if (dm) out.deezerId = dm[1];
    }
    if (links.youtubeMusic && links.youtubeMusic.entityUniqueId) {
      var ym = /([A-Za-z0-9_-]{11})$/.exec(links.youtubeMusic.entityUniqueId);
      if (ym) out.videoId = ym[1];
    }
    if (links.appleMusic && links.appleMusic.entityUniqueId) {
      var am = /(\d+)$/.exec(links.appleMusic.entityUniqueId);
      if (am) out.appleId = am[1];
    }
    memCatalogCache[cacheKey] = out;
    return out;
  }
