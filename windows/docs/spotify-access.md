# Spotify library sync: scope and launch gate

Spotless keeps its own Windows UI. When the product has approved access, its **Connect Spotify** action opens a system browser on Spotify's consent screen. The listener signs in there, not in Spotless. The user does not enter a developer key, run a separate player or perform device pairing to sync the library.

## Never confuse library access with playback

A valid library token verifies only the permissions the listener actually granted. It does not grant Windows streaming, guarantee Premium quality, unlock restricted catalogue content or confer permission for a public replacement experience. Do not show Play on a Spotify-only track, route it to unrelated local audio, or mark Spotify playback as verified unless a distinct supported, approved engine has confirmed it. Local files and Spotify rows are separate.

## Source of truth

- Use Spotify's documented Authorization Code + PKCE flow and first-party authorization page. State must be unique per attempt and checked; the callback listens only on loopback. Do not include a product client secret in a desktop installer, reuse credentials from another app or read a browser profile.
- Product-approved OAuth registration, permitted dispatch and requested scopes are separate from user consent. Require an authorized product configuration before making any live calls. The shipping/default config is closed while those approvals are absent.
- Read the account's visible playlists via the [current-user playlists endpoint](https://developer.spotify.com/personal/documentation/web-api/reference/get-a-list-of-current-users-playlists), then visible entries via the [playlist items endpoint](https://developer.spotify.com/personal/documentation/web-api/reference/get-playlists-items). Allow for limited current account access, removed/unavailable entries, duplicates and unauthorised or unavailable editorial items. List metadata may be present when detail is unavailable.
- The [playlist model](https://developer.spotify.com/personal/documentation/web-api/concepts/playlists) does not return the user's folder hierarchy. Never say Spotless mirrors folders. Product UI may present account-scoped local pins without suggesting they changed Spotify.
- Treat Spotify artwork, attribution, original aspect ratio and linkback per [Spotify's Design Guidelines](https://developer.spotify.com/documentation/design). Tint only surrounding UI; do not modify Spotify art or use external artwork under its attribution.
- Keep account metadata and credentials separate from the local music database. Disconnect clears the Spotify state, cancels in-flight work, and invalidates late responses. Cached information is never shown to a different or disconnected account.

## Visible behavior

1. **Disconnected**: Spotify library is empty and local music works as before. With no approved product integration, explain why Connect is unavailable rather than launching a placeholder.
2. **Connecting / syncing**: Show the operation, allow cancellation, then show titles only after consent and successful data validation.
3. **Partial / restricted**: Keep confirmed rows; distinguish an unavailable playlist, disconnected device, rate limited account and incomplete data. Do not turn a failed page into a deletion. Refetch individual collections deliberately.
4. **Disconnect / account change**: Clear that account's rows, selected collection, transient titles and authorization state. No background access remains. Restart is a fresh identity boundary unless secure product-owned sign-in persistence is later independently approved and verified.

## Before shipping

- Pass local fixture tests for paging, protected identities, rate limits, cancellation, inactive routes and disabled default.
- Pass Windows UI tests for displayed sync, browsing, retry and signout. Fixture UI evidence is not a production Spotify login.
- Obtain a product-owned registration and [Spotify's applicable approval and branding clearance](https://developer.spotify.com/policy). The application owner, not each listener, handles that approval. The release requested by Suven additionally requires normal end-user account sign-in and independently verified integrated playback; playlist sync alone is not enough. No public Windows installer while these conditions are unmet.

MySpotify's visible playlist sync was used as a product reference only. This design does not copy its private web interfaces, sign-in sessions, or audio handling.
