# Official Spotify playlist adapter

Default: **unconfigured**, with no browser or networking, no app ID, and no access
to Spotify accounts. The code consumes only the documented playlist metadata
API, and does not stream, route, mix, or capture Spotify audio. Spotify playlist
metadata is separate from the local library, local queue and downloaded music.

- Use a single product registration approved for this exact read-only app, name,
  branding and distribution. A personal registration is limited to five
  allowlisted users, not a public integration or a replacement client. The release
  owner must verify those conditions, the privacy notice and attribution asset
  before injecting `SpotifyLibraryRegistration` in an authorized build. Do not
  pass an ID, password, secret, key, or token through chat, source control, logs
  or an environment variable that turns on a public build. In-app playback needs
  a separate explicitly authorized path, never inferred from a playlist grant.
- Set the dashboard redirect to `http://127.0.0.1:8888/callback`, with any
  permitted example port. The app binds an ephemeral IPv4 loopback port before
  opening the system browser, using Spotify's PKCE loopback-port exception.
  Authorization codes and tokens stay in memory. Disconnect removes the
  session and cancels in-flight work; users can also revoke access in Spotify's
  own Apps settings. Restart requires a new grant.
- This scope asks for `playlist-read-private` plus `playlist-read-collaborative`.
  It verifies `/v1/me`'s immutable `account_id` (no e-mail/profile scope),
  reads `/v1/me/playlists`, and requests `/v1/playlists/{id}/items` only for a
  user-opened playlist in the current account. No saves/likes scope, write
  access, searching, file handling, playback or unofficial endpoints.
- The Personal API does not provide folder hierarchy, and playlist rows may
  include Spotify editorial playlists without readable contents. Keep raw
  item positions, including duplicates, unavailable and Spotify-local file
  placeholders. No metadata "match" claims playable or changes local files.
- Pagination uses bounded pages and validated cursor offsets, never following
  arbitrary URLs or HTTP redirects. Partial/truncated/blocked reads aren't
  deletions. Spotify doesn't pin a playlist revision in its item-page response:
  a complete read reports a complete page sequence, not an atomic promise
  against concurrent playlist modifications.
- Present only official artwork unaltered, with official Spotify attribution
  and track or playlist links. No art blurring/cropping, overlays, rehosting or
  cross-provider album art replacement for Spotify results.

`python check_official.py` uses .NET 8 and an isolated fake transport with no
browser, listener, package download or Spotify call. It does not validate a
real account, consent, live playback, Windows host behavior, or release rights.

References: [policy](https://developer.spotify.com/policy),
[branding](https://developer.spotify.com/documentation/design),
[PKCE](https://developer.spotify.com/personal/documentation/web-api/concepts/authorization-code-pkce-flow),
[redirect registration](https://developer.spotify.com/personal/documentation/web-api/concepts/redirect_uri),
[Personal app limits](https://developer.spotify.com/personal/documentation/web-api/concepts/apps),
[permissions](https://developer.spotify.com/personal/documentation/web-api/concepts/scopes),
[profile identity](https://developer.spotify.com/personal/documentation/web-api/reference/get-current-users-profile),
[playlists](https://developer.spotify.com/personal/documentation/web-api/reference/get-a-list-of-current-users-playlists),
[playlist items](https://developer.spotify.com/personal/documentation/web-api/reference/get-playlists-items),
[quota handling](https://developer.spotify.com/personal/documentation/web-api/concepts/rate-limits-personal).
