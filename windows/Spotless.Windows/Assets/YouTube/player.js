"use strict";
// The official API creates the iframe and owns its entire surface. No native
// transport, autoplay, masking, audio extraction, or forwarding of share URLs.
(() => {
  const videoId = location.hash.slice(1);
  const notify = value => window.chrome?.webview?.postMessage(value);
  if (location.origin !== "https://spotless.windows" || !/^[a-zA-Z0-9_-]{11}$/.test(videoId)) {
    notify("error:2");
    return;
  }

  let finished = false;
  let player;
  const timeout = setTimeout(() => fail("timeout"), 20000);
  function fail(reason) {
    if (finished) return;
    finished = true;
    clearTimeout(timeout);
    // Delete the media frame synchronously: even a stalled native dispatcher
    // must not turn a minimized window into an invisible audio source.
    try { player?.destroy(); } catch { /* the frame may already be gone */ }
    document.getElementById("player")?.remove();
    notify(reason);
  }
  function checkVisibility() {
    if (document.hidden) fail("hidden");
    else if (innerWidth < 200 || innerHeight < 200) fail("small");
  }
  window.addEventListener("resize", checkVisibility);
  document.addEventListener("visibilitychange", checkVisibility);
  window.addEventListener("pagehide", () => fail("hidden"));
  checkVisibility();
  if (finished) return;
  window.onYouTubeIframeAPIReady = () => {
    checkVisibility();
    if (finished || player) return;
    try {
      player = new YT.Player("player", {
        width: "100%", height: "100%", videoId,
        playerVars: { autoplay: 0, controls: 1, playsinline: 1, origin: location.origin },
        events: {
          onReady: () => {
            if (finished) return;
            clearTimeout(timeout);
            notify("ready");
          },
          onStateChange: event => {
            checkVisibility();
            if (finished) return;
            const state = ["ended", "playing", "paused", "buffering"][event.data];
            if (state) notify(state);
          },
          onError: event => {
            if (finished) return;
            clearTimeout(timeout);
            notify([2, 5, 100, 101, 150, 153].includes(event.data) ? "error:" + event.data : "error");
          }
        }
      });
    } catch { fail("error"); }
  };
  const api = document.createElement("script");
  api.src = "https://www.youtube.com/iframe_api";
  api.onerror = () => fail("timeout");
  document.head.appendChild(api);
})();
