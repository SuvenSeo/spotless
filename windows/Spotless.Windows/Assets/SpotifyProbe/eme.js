(() => {
  'use strict';
  const run = document.getElementById('run');
  const status = document.getElementById('result');
  async function available(keySystem, contentType) {
    if (!window.isSecureContext || typeof navigator.requestMediaKeySystemAccess !== 'function') return false;
    try {
      const result = await Promise.race([
        navigator.requestMediaKeySystemAccess(keySystem, [{
          initDataTypes: ['cenc'],
          audioCapabilities: [{ contentType }],
          distinctiveIdentifier: 'not-allowed',
          persistentState: 'not-allowed',
          sessionTypes: ['temporary']
        }]).then(() => true).catch(() => false),
        new Promise(resolve => setTimeout(() => resolve(false), 3000))
      ]);
      return result;
    } catch { return false; }
  }
  run.addEventListener('click', async () => {
    run.disabled = true;
    status.textContent = 'Checking…';
    const contentType = 'audio/mp4; codecs="mp4a.40.2"';
    const [widevine, playready] = await Promise.all([
      available('com.widevine.alpha', contentType), available('com.microsoft.playready', contentType)
    ]);
    const secure = window.isSecureContext;
    status.textContent = 'Secure origin: ' + (secure ? 'yes' : 'no') +
      ' · Widevine AAC: ' + (widevine ? 'available' : 'not available') +
      ' · PlayReady AAC: ' + (playready ? 'available' : 'not available') +
      '. These are capability results, not Spotify playback.';
    window.chrome?.webview?.postMessage({ kind:'eme-result', secure, widevine, playready });
    run.disabled = false;
  });
})();
