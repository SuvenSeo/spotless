# Offline Spotify playlist QA

Run from `windows`: `dotnet run --project tests/spotify/Spotless.SpotifyChecks.csproj -c Release`.

The suite compiles the production Spotify metadata adapter alongside the native
app's session and local library types. Its in-process HTTP handler never opens a
socket and fails on routes outside the authorized playlist surface. The fake
browser only constructs test callback strings and never launches a process. It
does not need an app registration, account, network, or access token. Disconnect
and cancellation races are driven with explicit handshakes, not sleeps.

Fixtures follow the [Personal playlist index](https://developer.spotify.com/personal/documentation/web-api/reference/get-a-list-of-current-users-playlists),
[playlist items](https://developer.spotify.com/personal/documentation/web-api/reference/get-playlists-items),
[December corrections](https://developer.spotify.com/personal/documentation/web-api/references/changes/december-2026),
and [quota and rate limits](https://developer.spotify.com/personal/documentation/web-api/concepts/rate-limits-personal).
No media, playlists, or IDs in the fixtures come from a real user. No fixture or
test source needs to be included in the installed app.

An offline pass does not establish live Spotify approval, browser return on a
physical machine, account eligibility, catalog availability, or playback.
Installed QA should additionally verify the unconfigured state, interactive
consent, index/detail/error labels, and clearing the visible playlist on
disconnect. A real-account run has a separate consent and configuration gate.
