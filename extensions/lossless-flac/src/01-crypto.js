// ── 01-crypto.js ──
  // ── Binary, Base64, UTF-8, PKCE, DES-ECB (JioSaavn) & AES-256-GCM (Pool v2) ─

  var B64_STD = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';

  function base64ToBytes(b64) {
    var clean = String(b64 || '').replace(/[\r\n\s]/g, '').replace(/-/g, '+').replace(/_/g, '/');
    while (clean.length % 4 !== 0) clean += '=';
    var out = [];
    for (var i = 0; i < clean.length; i += 4) {
      var c0 = B64_STD.indexOf(clean.charAt(i));
      var c1 = B64_STD.indexOf(clean.charAt(i + 1));
      var c2 = clean.charAt(i + 2) === '=' ? -1 : B64_STD.indexOf(clean.charAt(i + 2));
      var c3 = clean.charAt(i + 3) === '=' ? -1 : B64_STD.indexOf(clean.charAt(i + 3));
      if (c0 < 0 || c1 < 0) break;
      var n = (c0 << 18) | (c1 << 12) | ((c2 < 0 ? 0 : c2) << 6) | (c3 < 0 ? 0 : c3);
      out.push((n >> 16) & 255);
      if (c2 >= 0) out.push((n >> 8) & 255);
      if (c3 >= 0) out.push(n & 255);
    }
    return out;
  }

  function bytesToBase64(bytes) {
    var out = '';
    for (var i = 0; i < bytes.length; i += 3) {
      var b0 = bytes[i] & 255;
      var has1 = i + 1 < bytes.length;
      var has2 = i + 2 < bytes.length;
      var b1 = has1 ? (bytes[i + 1] & 255) : 0;
      var b2 = has2 ? (bytes[i + 2] & 255) : 0;
      var n = (b0 << 16) | (b1 << 8) | b2;
      out += B64_STD.charAt((n >> 18) & 63);
      out += B64_STD.charAt((n >> 12) & 63);
      out += has1 ? B64_STD.charAt((n >> 6) & 63) : '=';
      out += has2 ? B64_STD.charAt(n & 63) : '=';
    }
    return out;
  }

  function hexToBytes(hex) {
    var s = String(hex || '').replace(/[^0-9a-fA-F]/g, '');
    var out = [];
    for (var i = 0; i + 1 < s.length; i += 2) {
      out.push(parseInt(s.substring(i, i + 2), 16) & 255);
    }
    return out;
  }

  function b64urlFromHex(hex) {
    return bytesToBase64(hexToBytes(hex))
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '');
  }

  function randomHex(byteCount) {
    if (typeof myspoti !== 'undefined' && myspoti.util && typeof myspoti.util.randomHex === 'function' &&
        byteCount >= 1 && byteCount <= 256 && Math.floor(byteCount) === byteCount) {
      return myspoti.util.randomHex(byteCount);
    }
    var s = '';
    for (var i = 0; i < byteCount; i++) {
      var b = Math.floor(Math.random() * 256);
      s += (b < 16 ? '0' : '') + b.toString(16);
    }
    return s;
  }

  function bytesToUtf8(bytes) {
    var out = '';
    var i = 0;
    while (i < bytes.length) {
      var b0 = bytes[i++] & 255;
      if (b0 < 0x80) {
        out += String.fromCharCode(b0);
      } else if ((b0 & 0xe0) === 0xc0 && i < bytes.length) {
        var b1 = bytes[i++] & 255;
        out += String.fromCharCode(((b0 & 0x1f) << 6) | (b1 & 0x3f));
      } else if ((b0 & 0xf0) === 0xe0 && i + 1 < bytes.length) {
        var c1 = bytes[i++] & 255;
        var c2 = bytes[i++] & 255;
        out += String.fromCharCode(((b0 & 0x0f) << 12) | ((c1 & 0x3f) << 6) | (c2 & 0x3f));
      } else if ((b0 & 0xf8) === 0xf0 && i + 2 < bytes.length) {
        var d1 = bytes[i++] & 255;
        var d2 = bytes[i++] & 255;
        var d3 = bytes[i++] & 255;
        var cp = (((b0 & 0x07) << 18) | ((d1 & 0x3f) << 12) | ((d2 & 0x3f) << 6) | (d3 & 0x3f)) - 0x10000;
        out += String.fromCharCode(0xd800 + ((cp >> 10) & 0x3ff), 0xdc00 + (cp & 0x3ff));
      }
    }
    return out;
  }

  function pkcePair() {
    var verifier = b64urlFromHex(randomHex(32));
    var challenge = b64urlFromHex(myspoti.util.sha256(verifier));
    return { verifier: verifier, challenge: challenge };
  }

  // ── Pure-JS DES-ECB Decryptor for JioSaavn (`SaavnService.kt`, key "38346591")

  var DES_IP = [
    58,50,42,34,26,18,10,2, 60,52,44,36,28,20,12,4,
    62,54,46,38,30,22,14,6, 64,56,48,40,32,24,16,8,
    57,49,41,33,25,17,9,1,  59,51,43,35,27,19,11,3,
    61,53,45,37,29,21,13,5, 63,55,47,39,31,23,15,7
  ];
  var DES_FP = [
    40,8,48,16,56,24,64,32, 39,7,47,15,55,23,63,31,
    38,6,46,14,54,22,62,30, 37,5,45,13,53,21,61,29,
    36,4,44,12,52,20,60,28, 35,3,43,11,51,19,59,27,
    34,2,42,10,50,18,58,26, 33,1,41,9,49,17,57,25
  ];
  var DES_E = [
    32,1,2,3,4,5,     4,5,6,7,8,9,
    8,9,10,11,12,13,  12,13,14,15,16,17,
    16,17,18,19,20,21,20,21,22,23,24,25,
    24,25,26,27,28,29,28,29,30,31,32,1
  ];
  var DES_P = [
    16,7,20,21,29,12,28,17, 1,15,23,26,5,18,31,10,
    2,8,24,14,32,27,3,9,    19,13,30,6,22,11,4,25
  ];
  var DES_PC1 = [
    57,49,41,33,25,17,9,  1,58,50,42,34,26,18,
    10,2,59,51,43,35,27,  19,11,3,60,52,44,36,
    63,55,47,39,31,23,15, 7,62,54,46,38,30,22,
    14,6,61,53,45,37,29,  21,13,5,28,20,12,4
  ];
  var DES_PC2 = [
    14,17,11,24,1,5,   3,28,15,6,21,10,
    23,19,12,4,26,8,   16,7,27,20,13,2,
    41,52,31,37,47,55, 30,40,51,45,33,48,
    44,49,39,56,34,53, 46,42,50,36,29,32
  ];
  var DES_SHIFTS = [1,1,2,2,2,2,2,2,1,2,2,2,2,2,2,1];
  var DES_SBOX = [
    [14,4,13,1,2,15,11,8,3,10,6,12,5,9,0,7, 0,15,7,4,14,2,13,1,10,6,12,11,9,5,3,8, 4,1,14,8,13,6,2,11,15,12,9,7,3,10,5,0, 15,12,8,2,4,9,1,7,5,11,3,14,10,0,6,13],
    [15,1,8,14,6,11,3,4,9,7,2,13,12,0,5,10, 3,13,4,7,15,2,8,14,12,0,1,10,6,9,11,5, 0,14,7,11,10,4,13,1,5,8,12,6,9,3,2,15, 13,8,10,1,3,15,4,2,11,6,7,12,0,5,14,9],
    [10,0,9,14,6,3,15,5,1,13,12,7,11,4,2,8, 13,7,0,9,3,4,6,10,2,8,5,14,12,11,15,1, 13,6,4,9,8,15,3,0,11,1,2,12,5,10,14,7, 1,10,13,0,6,9,8,7,4,15,14,3,11,5,2,12],
    [7,13,14,3,0,6,9,10,1,2,8,5,11,12,4,15, 13,8,11,5,6,15,0,3,4,7,2,12,1,10,14,9, 10,6,9,0,12,11,7,13,15,1,3,14,5,2,8,4, 3,15,0,6,10,1,13,8,9,4,5,11,12,7,2,14],
    [2,12,4,1,7,10,11,6,8,5,3,15,13,0,14,9, 14,11,2,12,4,7,13,1,5,0,15,10,3,9,8,6, 4,2,1,11,10,13,7,8,15,9,12,5,6,3,0,14, 11,8,12,7,1,14,2,13,6,15,0,9,10,4,5,3],
    [12,1,10,15,9,2,6,8,0,13,3,4,14,7,5,11, 10,15,4,2,7,12,9,5,6,1,13,14,0,11,3,8, 9,14,15,5,2,8,12,3,7,0,4,10,1,13,11,6, 4,3,2,12,9,5,15,10,11,14,1,7,6,0,8,13],
    [4,11,2,14,15,0,8,13,3,12,9,7,5,10,6,1, 13,0,11,7,4,9,1,10,14,3,5,12,2,15,8,6, 1,4,11,13,12,3,7,14,10,15,6,8,0,5,9,2, 6,11,13,8,1,4,10,7,9,5,0,15,14,2,3,12],
    [13,2,8,4,6,15,11,1,10,9,3,14,5,0,12,7, 1,15,13,8,10,3,7,4,12,5,6,11,0,14,9,2, 7,11,4,1,9,12,14,2,0,6,10,13,15,3,5,8, 2,1,14,7,4,10,8,13,15,12,9,0,3,5,6,11]
  ];

  function desBytesToBits(bytes, offset, len) {
    var bits = [];
    for (var i = 0; i < len; i++) {
      var b = bytes[offset + i] & 255;
      for (var bit = 7; bit >= 0; bit--) bits.push((b >> bit) & 1);
    }
    return bits;
  }

  function desBitsToBytes(bits) {
    var out = [];
    for (var i = 0; i < bits.length; i += 8) {
      var b = 0;
      for (var j = 0; j < 8; j++) b = (b << 1) | (bits[i + j] & 1);
      out.push(b);
    }
    return out;
  }

  function desPermute(bits, table) {
    var out = new Array(table.length);
    for (var i = 0; i < table.length; i++) out[i] = bits[table[i] - 1];
    return out;
  }

  function desRotLeft28(arr, n) {
    return arr.slice(n).concat(arr.slice(0, n));
  }

  function desSubkeys(asciiKey8) {
    var keyBytes = [];
    for (var i = 0; i < 8; i++) keyBytes.push(asciiKey8.charCodeAt(i) & 255);
    var k56 = desPermute(desBytesToBits(keyBytes, 0, 8), DES_PC1);
    var c = k56.slice(0, 28);
    var d = k56.slice(28, 56);
    var subkeys = [];
    for (var r = 0; r < 16; r++) {
      c = desRotLeft28(c, DES_SHIFTS[r]);
      d = desRotLeft28(d, DES_SHIFTS[r]);
      subkeys.push(desPermute(c.concat(d), DES_PC2));
    }
    return subkeys;
  }

  var SAAVN_SUBKEYS = null;

  function desDecryptBlock(blockBits, subkeys) {
    var perm = desPermute(blockBits, DES_IP);
    var l = perm.slice(0, 32);
    var r = perm.slice(32, 64);
    for (var round = 15; round >= 0; round--) {
      var expR = desPermute(r, DES_E);
      var k = subkeys[round];
      var sOut = [];
      for (var s = 0; s < 8; s++) {
        var off = s * 6;
        var b0 = expR[off] ^ k[off];
        var b1 = expR[off + 1] ^ k[off + 1];
        var b2 = expR[off + 2] ^ k[off + 2];
        var b3 = expR[off + 3] ^ k[off + 3];
        var b4 = expR[off + 4] ^ k[off + 4];
        var b5 = expR[off + 5] ^ k[off + 5];
        var row = (b0 << 1) | b5;
        var col = (b1 << 3) | (b2 << 2) | (b3 << 1) | b4;
        var val = DES_SBOX[s][row * 16 + col];
        sOut.push((val >> 3) & 1, (val >> 2) & 1, (val >> 1) & 1, val & 1);
      }
      var f = desPermute(sOut, DES_P);
      var nextR = new Array(32);
      for (var x = 0; x < 32; x++) nextR[x] = l[x] ^ f[x];
      l = r;
      r = nextR;
    }
    return desPermute(r.concat(l), DES_FP);
  }

  function saavnDecryptUrl(encryptedBase64) {
    if (!encryptedBase64) return '';
    var cipher = base64ToBytes(encryptedBase64);
    if (!cipher.length || cipher.length % 8 !== 0) return '';
    if (!SAAVN_SUBKEYS) SAAVN_SUBKEYS = desSubkeys('38346591');
    var plainBytes = [];
    for (var off = 0; off < cipher.length; off += 8) {
      var blk = desDecryptBlock(desBytesToBits(cipher, off, 8), SAAVN_SUBKEYS);
      var dec = desBitsToBytes(blk);
      for (var j = 0; j < 8; j++) plainBytes.push(dec[j]);
    }
    var pad = plainBytes[plainBytes.length - 1];
    if (pad >= 1 && pad <= 8) {
      var validPad = true;
      for (var p = 1; p <= pad; p++) {
        if (plainBytes[plainBytes.length - p] !== pad) {
          validPad = false;
          break;
        }
      }
      if (validPad) plainBytes.length -= pad;
    }
    return bytesToUtf8(plainBytes).trim();
  }

  // ── Pure-JS AES-256-GCM Decryptor for Cloud Pool v2 ────────────────────────

  var AES_SBOX = null;
  var AES_RCON = [0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1b, 0x36];

  function initAesTables() {
    if (AES_SBOX) return;
    AES_SBOX = new Array(256);
    var p = 1, q = 1;
    function rotl8(x, shift) { return ((x << shift) | (x >>> (8 - shift))) & 255; }
    do {
      p = p ^ (p << 1) ^ ((p & 0x80) ? 0x11b : 0);
      p &= 255;
      q ^= q << 1;
      q ^= q << 2;
      q ^= q << 4;
      q ^= (q & 0x80) ? 0x09 : 0;
      q &= 255;
      var xformed = q ^ rotl8(q, 1) ^ rotl8(q, 2) ^ rotl8(q, 3) ^ rotl8(q, 4);
      AES_SBOX[p] = (xformed ^ 0x63) & 255;
    } while (p !== 1);
    AES_SBOX[0] = 0x63;
  }

  function aesExpandKey256(key32) {
    initAesTables();
    var w = new Array(240);
    for (var i = 0; i < 32; i++) w[i] = key32[i] & 255;
    var rconIdx = 1;
    var temp = [0, 0, 0, 0];
    for (var pos = 32; pos < 240; pos += 4) {
      temp[0] = w[pos - 4];
      temp[1] = w[pos - 3];
      temp[2] = w[pos - 2];
      temp[3] = w[pos - 1];
      if (pos % 32 === 0) {
        var t = temp[0];
        temp[0] = AES_SBOX[temp[1]] ^ AES_RCON[rconIdx++];
        temp[1] = AES_SBOX[temp[2]];
        temp[2] = AES_SBOX[temp[3]];
        temp[3] = AES_SBOX[t];
      } else if (pos % 32 === 16) {
        temp[0] = AES_SBOX[temp[0]];
        temp[1] = AES_SBOX[temp[1]];
        temp[2] = AES_SBOX[temp[2]];
        temp[3] = AES_SBOX[temp[3]];
      }
      w[pos] = w[pos - 32] ^ temp[0];
      w[pos + 1] = w[pos - 31] ^ temp[1];
      w[pos + 2] = w[pos - 30] ^ temp[2];
      w[pos + 3] = w[pos - 29] ^ temp[3];
    }
    return w;
  }

  function aesXtime(a) {
    return ((a << 1) ^ ((a & 0x80) ? 0x1b : 0)) & 255;
  }

  function aesEncryptBlock(block16, roundKeys) {
    var s = new Array(16);
    for (var i = 0; i < 16; i++) s[i] = block16[i] ^ roundKeys[i];
    for (var round = 1; round <= 14; round++) {
      var t = new Array(16);
      for (var j = 0; j < 16; j++) t[j] = AES_SBOX[s[j]];
      // ShiftRows
      s[0] = t[0];  s[1] = t[5];  s[2] = t[10]; s[3] = t[15];
      s[4] = t[4];  s[5] = t[9];  s[6] = t[14]; s[7] = t[3];
      s[8] = t[8];  s[9] = t[13]; s[10] = t[2]; s[11] = t[7];
      s[12] = t[12];s[13] = t[1]; s[14] = t[6]; s[15] = t[11];
      // MixColumns (except final round)
      if (round < 14) {
        for (var c = 0; c < 16; c += 4) {
          var a0 = s[c], a1 = s[c + 1], a2 = s[c + 2], a3 = s[c + 3];
          var all = a0 ^ a1 ^ a2 ^ a3;
          s[c]     ^= all ^ aesXtime(a0 ^ a1);
          s[c + 1] ^= all ^ aesXtime(a1 ^ a2);
          s[c + 2] ^= all ^ aesXtime(a2 ^ a3);
          s[c + 3] ^= all ^ aesXtime(a3 ^ a0);
        }
      }
      var rkOff = round * 16;
      for (var k = 0; k < 16; k++) s[k] ^= roundKeys[rkOff + k];
    }
    return s;
  }

  function gf128Mul(x, y) {
    var z = [0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0];
    var v = y.slice(0, 16);
    for (var i = 0; i < 16; i++) {
      var xb = x[i];
      for (var bit = 7; bit >= 0; bit--) {
        if ((xb >> bit) & 1) {
          for (var j = 0; j < 16; j++) z[j] ^= v[j];
        }
        var lsb = v[15] & 1;
        for (var k = 15; k > 0; k--) v[k] = ((v[k] >>> 1) | ((v[k - 1] & 1) << 7)) & 255;
        v[0] = (v[0] >>> 1) & 255;
        if (lsb) v[0] ^= 0xe1;
      }
    }
    return z;
  }

  function gcmInc32(counter) {
    var c = counter.slice(0, 16);
    for (var i = 15; i >= 12; i--) {
      c[i] = (c[i] + 1) & 255;
      if (c[i] !== 0) break;
    }
    return c;
  }

  function aes256GcmDecrypt(key32, iv12, cipherWithTag) {
    if (!iv12 || iv12.length !== 12 || !cipherWithTag || cipherWithTag.length < 16) return null;
    var ctLen = cipherWithTag.length - 16;
    var ct = cipherWithTag.slice(0, ctLen);
    var tag = cipherWithTag.slice(ctLen);
    var rk = aesExpandKey256(key32);
    var h = aesEncryptBlock([0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0], rk);
    var j0 = iv12.concat([0, 0, 0, 1]);

    // GHASH(H, {}, C)
    var y = [0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0];
    for (var off = 0; off < ctLen; off += 16) {
      for (var b = 0; b < 16 && off + b < ctLen; b++) y[b] ^= ct[off + b];
      y = gf128Mul(y, h);
    }
    var bitLen = ctLen * 8;
    var lenBlk = [0,0,0,0,0,0,0,0, 0,0,0,0, (bitLen >>> 24) & 255, (bitLen >>> 16) & 255, (bitLen >>> 8) & 255, bitLen & 255];
    for (var lb = 0; lb < 16; lb++) y[lb] ^= lenBlk[lb];
    y = gf128Mul(y, h);

    var sJ0 = aesEncryptBlock(j0, rk);
    var diff = 0;
    for (var tIdx = 0; tIdx < 16; tIdx++) {
      diff |= (sJ0[tIdx] ^ y[tIdx]) ^ tag[tIdx];
    }
    if (diff !== 0) return null;

    var plain = new Array(ctLen);
    var cb = j0;
    for (var pOff = 0; pOff < ctLen; pOff += 16) {
      cb = gcmInc32(cb);
      var ks = aesEncryptBlock(cb, rk);
      for (var pIdx = 0; pIdx < 16 && pOff + pIdx < ctLen; pIdx++) {
        plain[pOff + pIdx] = ct[pOff + pIdx] ^ ks[pIdx];
      }
    }
    return plain;
  }

  /**
   * Decrypts Cloud Pool `enc:1:<iv_b64>:<ciphertext_tag_b64>` using `SHA-256(kdfPrefix + readKey)`
   * or returns raw text if unencrypted.
   */
  function poolDecryptBody(bodyText, readKey) {
    var trimmed = String(bodyText || '').trim();
    if (trimmed.indexOf('enc:1:') !== 0) return trimmed;
    if (!readKey) return null;
    var rest = trimmed.substring(6);
    var sep = rest.indexOf(':');
    if (sep <= 0) return null;
    var iv = base64ToBytes(rest.substring(0, sep));
    var ctTag = base64ToBytes(rest.substring(sep + 1));
    var key32 = hexToBytes(myspoti.util.sha256('pool-client:' + readKey));
    var plain = aes256GcmDecrypt(key32, iv, ctTag);
    return plain ? bytesToUtf8(plain) : null;
  }
