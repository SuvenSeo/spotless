// No Spotify account or configuration. Do not construct an SDK player or invoke any method.
(() => {
  'use strict';
  let callback=false, loaded=false, finished=false;
  const timer=setTimeout(()=>finish('timeout'), 20000);
  function finish(outcome) {
    if (finished) return;
    finished=true;
    clearTimeout(timer);
    const constructorFound=typeof window.Spotify?.Player==='function';
    const prototype=window.Spotify?.Player?.prototype;
    function exposed(name) {
      let p=prototype;
      for (let i=0;i<8 && p && p!==Object.prototype;i++,p=Object.getPrototypeOf(p)) {
        const property=Object.getOwnPropertyDescriptor(p,name);
        if (property) return typeof property.value==='function';
      }
      return false;
    }
    const methods=['connect','disconnect','getCurrentState','addListener','activateElement'].every(exposed);
    const status=outcome || (constructorFound && methods ? 'ready' : 'partial');
    window.chrome.webview.postMessage({kind:'sdk-load',status,secure:window.isSecureContext,
      loaded,callback,constructorFound,methods});
  }
  function ready() { if (loaded && callback) setTimeout(()=>finish(null),250); }
  window.onSpotifyWebPlaybackSDKReady=()=>{callback=true;ready();};
  document.addEventListener('securitypolicyviolation',e=>{
    if(e.effectiveDirective==='script-src-elem' || e.effectiveDirective==='script-src') finish('policy-blocked');
  });
  const script=document.createElement('script');
  script.onload=()=>{loaded=true;ready();};
  script.onerror=()=>finish('script-error');
  script.referrerPolicy='no-referrer';
  script.src='https://sdk.scdn.co/spotify-player.js';
  document.head.append(script);
})();
