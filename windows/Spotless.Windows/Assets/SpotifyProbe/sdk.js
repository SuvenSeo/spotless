(() => {
  'use strict';
  const bridge = window.chrome?.webview;
  const enable = document.getElementById('enable');
  const prepare = document.getElementById('prepare');
  const play = document.getElementById('play');
  const hear = document.getElementById('hear');
  const track = document.getElementById('track');
  const status = document.getElementById('status');
  const details = document.getElementById('trackDetails');
  const cover = document.getElementById('cover');
  const brand = document.getElementById('brand');
  let player = null, device = null, pending = null, observing = false, displayedTrack = null;
  const send = msg => bridge?.postMessage(msg);
  const clear = () => {
    observing = false;
    pending = null;
    device = null;
    displayedTrack = null;
    details.hidden = true;
    prepare.disabled = true;
    play.disabled = true;
    hear.disabled = true;
  };
  let tick = null;
  window.addEventListener('pagehide', () => {
    clear();
    if (tick) clearInterval(tick);
    player?.disconnect();
  });
  const labels = {
    initialization_error:'This embedded browser could not initialize protected Spotify playback.',
    account_error:'The signed-in account could not use Premium SDK playback.',
    authentication_error:'Spotify did not accept the playback grant.',
    playback_error:'The SDK accepted the player but could not play the track.',
    autoplay_failed:'This browser requires another click on Enable embedded audio.',
    not_ready:'The embedded Spotify Connect device is not ready.',
    sdk_not_loaded:'The official SDK did not load on this secure origin.'
  };
  function fail(kind) {
    status.textContent = labels[kind] || 'The Spotify player could not continue.';
    hear.disabled = true;
    send({kind, device});
    clear();
    if (kind === 'autoplay_failed') enable.disabled = false;
  }
  function trackUri(value) {
    const raw = value.trim();
    if (/^spotify:track:[A-Za-z0-9]{22}$/.test(raw)) return raw;
    try {
      const link = new URL(raw);
      if (link.protocol === 'https:' && link.host === 'open.spotify.com' && !link.username && !link.password &&
          /^\/track\/[A-Za-z0-9]{22}$/.test(link.pathname)) return 'spotify:track:' + link.pathname.slice(7);
    } catch {}
    return null;
  }
  function observe(state) {
    if (!observing || !state || !device) return;
    const uri = state.track_window?.current_track?.uri;
    if (typeof uri !== 'string' || typeof state.paused !== 'boolean' ||
        !Number.isInteger(state.position) || !Number.isInteger(state.duration)) return;
    send({kind:'sdk-state', device, uri, paused:state.paused, position:state.position, duration:state.duration});
  }
  const loadTimeout = setTimeout(() => { if (!player) fail('sdk_not_loaded'); }, 12000);
  window.onSpotifyWebPlaybackSDKReady = () => {
    clearTimeout(loadTimeout);
    player = new Spotify.Player({
      name: 'Personal Windows SDK playback test',
      getOAuthToken: cb => { pending = cb; send({kind:'token-request'}); }
    });
    player.addListener('ready', args => {
      const v=args?.device_id;
      if (typeof v !== 'string' || !/^[A-Za-z0-9_-]{1,192}$/.test(v)) return;
      device=v;
      status.textContent='Embedded device connected. Paste a track link and click Play here.';
      prepare.disabled=false;
      send({kind:'ready', device:v});
    });
    player.addListener('not_ready', () => fail('not_ready'));
    for (const event of ['initialization_error','authentication_error','account_error','playback_error','autoplay_failed'])
      player.addListener(event, () => fail(event));
    player.addListener('player_state_changed', observe);
    enable.disabled=false;
    status.textContent='The official player loaded. Click to enable audio in this window.';
  };
  // Calls made synchronously from a genuine in-page user gesture, not by bypassing autoplay.
  enable.addEventListener('click', () => {
    if (!player) return;
    enable.disabled=true;
    status.textContent='Connecting the embedded Spotify device…';
    player.activateElement().then(() => player.connect()).then(ok => {
      if (!ok) fail('not_ready');
    }).catch(() => fail('initialization_error'));
  });
  prepare.addEventListener('click', () => {
    const uri=trackUri(track.value);
    if (!device || !uri) { status.textContent='Paste a Spotify track link.'; return; }
    prepare.disabled=true;
    details.hidden=true;
    status.textContent='Loading song information from Spotify…';
    send({kind:'prepare-track',device,uri});
  });
  play.addEventListener('click', () => {
    if(!device||!displayedTrack||details.hidden||!cover.complete||cover.naturalWidth<1||
        !brand.complete||brand.naturalWidth<1)return;
    observing=false;
    hear.disabled=true;
    play.disabled=true;
    status.textContent='Starting the track on this device…';
    send({kind:'play-explicit',device,uri:displayedTrack});
  });
  hear.addEventListener('click', () => send({kind:'heard-it'}));
  bridge?.addEventListener('message', event => {
    const msg=event.data;
    if (!msg || typeof msg !== 'object') return;
    if (msg.kind==='token' && typeof msg.access==='string' && pending) {
      const cb=pending;
      pending=null;
      cb(msg.access);
      return;
    }
    if (msg.kind==='track-display' && msg.song && typeof msg.song.Uri==='string') {
      displayedTrack=msg.song.Uri;
      document.getElementById('title').textContent=msg.song.Title;
      document.getElementById('artist').textContent=msg.song.Artist;
      document.getElementById('openTrack').href=msg.song.Link;
      play.disabled=true;
      const ready=() => {
        details.hidden=false;
        play.disabled=!(cover.complete&&cover.naturalWidth>0&&brand.complete&&brand.naturalWidth>0);
        status.textContent=play.disabled?'Waiting for the cover and Spotify mark.':'This is the exact track. Click Play here to send it to the embedded device.';
      };
      cover.onload=ready;
      cover.onerror=() => { status.textContent='The official cover did not load; playback is disabled for this test.'; };
      brand.onload=ready;
      brand.onerror=() => { play.disabled=true; status.textContent='The Spotify attribution asset is missing.'; };
      cover.src=msg.song.Artwork;
      ready();
    }
    if (msg.kind==='command-accepted') {
      observing=true;
      status.textContent='Command accepted. Checking the exact track and playback progress…';
      if (tick) clearInterval(tick);
      tick=setInterval(() => {
        if (observing) player?.getCurrentState().then(observe).catch(() => {});
      },650);
    }
    if (msg.kind==='confirm-audio') {
      hear.disabled=false;
      status.textContent='Spotify reports this exact track advancing here. Click I hear this track only if audio is audible.';
    }
    if (msg.kind==='heard-confirmed') {
      observing=false;
      hear.disabled=true;
      play.disabled=true;
      status.textContent='Integrated audio verified for this session. The stream format was not measured.';
    }
    if (msg.kind==='trial-incomplete') {
      observing=false;
      prepare.disabled=!device;
      play.disabled=true;
      status.textContent='We could not confirm this track playing in this window. No alternate source was started.';
    }
  });
})();
