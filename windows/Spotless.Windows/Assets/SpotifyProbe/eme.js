(() => {
  'use strict';
  const run = document.getElementById('run');
  const status = document.getElementById('result');
  const contentType = 'audio/mp4; codecs="mp4a.40.2"';
  const secure = window.isSecureContext === true;
  const eme = typeof navigator.requestMediaKeySystemAccess === 'function';
  // No session, license, media, SDK, profile access, or account. A positive result
  // means this temporary AAC configuration was accepted, NOT that a track plays.
  async function available(keySystem) {
    if (!secure) return 'insecure';
    if (!eme) return 'unavailable';
    let timer;
    try {
      return await Promise.race([
        navigator.requestMediaKeySystemAccess(keySystem, [{
          initDataTypes: ['cenc'], audioCapabilities: [{ contentType }],
          distinctiveIdentifier: 'not-allowed', persistentState: 'not-allowed',
          sessionTypes: ['temporary']
        }]).then(result => result?.keySystem === keySystem ? 'accepted' : 'error'),
        new Promise(resolve => { timer = setTimeout(() => resolve('timeout'), 12000); })
      ]);
    } catch (e) {
      return e?.name === 'NotSupportedError' ? 'not-supported' :
        ['NotAllowedError','SecurityError'].includes(e?.name) ? 'denied' : 'error';
    } finally { clearTimeout(timer); }
  }
  run.addEventListener('click', async () => {
    if (run.disabled) return;
    run.disabled = true;
    status.textContent = 'Checking temporary AAC capability…';
    const aac = Boolean(document.createElement('audio').canPlayType(contentType));
    const [widevineStatus, playreadyStatus, clearKey] = await Promise.all([
      available('com.widevine.alpha'), available('com.microsoft.playready'), available('org.w3.clearkey')
    ]);
    status.textContent = 'Secure origin: ' + (secure ? 'yes' : 'no') +
      ' · AAC: ' + (aac ? 'recognized' : 'not recognized') +
      ' · Clear Key: ' + clearKey + ' · Widevine: ' + widevineStatus + ' · PlayReady: ' + playreadyStatus +
      '. Capability only, not Spotify playback.';
    window.chrome?.webview?.postMessage({kind:'eme-result', secure, eme, aac, clearKey, widevineStatus,
      playreadyStatus, widevine:widevineStatus==='accepted', playready:playreadyStatus==='accepted'});
    run.disabled = false;
  });
})();
