# Personal Windows playlist and Spotify handoff
The default pilot syncs read-only playlists and opens items in the official Spotify app. It is not an embedded Spotify player.

Opening an item tries its exact native Spotify URI first, then its official Spotify web page. Spotify handles sign-in, playback, plan restrictions, ads, and quality itself. The handoff does not start playback automatically, grant Premium, or claim a track actually played. Allowlisted listeners can use playlist sync with Free accounts under [Spotify's current Personal rules](https://developer.spotify.com/personal/documentation/web-api/tutorials/building-with-ai); the registration owner still needs Premium for the Web API to work.

## 1. Confirm the application's Personal registration and permitted use
The registration owner verifies the exact identity/name, visual branding, private independent use and required permissions with Spotify. Entitlement, the Personal allowlist and Spotify's name/replacement rules are separate from the presence of a Client ID. Add only the intended listeners in User Management; they sign into their own accounts on Spotify's page. Enable Web API in the dashboard. Register `http://127.0.0.1:8888/callback`. The OAuth host uses the documented PKCE dynamic loopback port with an exact literal IPv4 address and path. Do not supply a client secret. No app or server credential was included in the repository.

## 2. Build a payload-free private pilot on Windows
Generate a trial-only P-256 signing key outside the repository, and protect it. CI needs the *public* file only. For compile/smoke only, the test runner can generate both temporary files without any real ID. Use the same public key at build time whose private counterpart signs actual tickets.

```sh
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out /private/spotify-trial-signing.pem
openssl pkey -in /private/spotify-trial-signing.pem -pubout -out /private/spotify-trial-public.pem
```

On Windows x64 using the project SDK and build tools:
```powershell
dotnet publish .\Spotless.Windows\Spotless.Windows.csproj -c Release -p:Platform=x64 -r win-x64 --self-contained true -p:SpotlessSpotifyTicketBuild=true '-p:SpotlessSpotifyTicketVerifierFile=C:\private\spotify-trial-public.pem'
```

The artifact contains no Spotify ID, logo, signed ticket, token or private key. Local environment variables, arbitrary IDs and unsigned files cannot enable it. The default personal installer does not build or include the SDK or protected-media test. The trial uses a separate `%LOCALAPPDATA%\Spotless\Windows-PersonalTrial` library profile; it does not modify a normal Spotless install's library.

## 3. A separately authorized private ticket
Only the product owner who confirms permitted use should generate a ticket with the private key and supplied identifier. Leave off `--sdk-approved` for the playlist/handoff installer.

```sh
python tools/sign_personal_spotify_ticket.py --signing-key /private/spotify-trial-signing.pem --registration-file /private/approved-app-id.txt --attribution /private/ApprovedAttribution.png --private-use-cleared --out /private/registration.signed
```

Delivered directly to the intended Windows user, not via GitHub/CI: signed `registration.signed` and the approved unmodified Spotify `ApprovedAttribution.png`. Place both under the current user's `%LOCALAPPDATA%\Spotless\PersonalSpotify\` folder and launch a fresh process. The ticket binds the app ID, Personal tier, read-only playlist approval, independent SDK test approval, expiration (at most seven days), and attribution SHA-256. Signing is proof of the release owner's approval, not a grant from Spotify. The signed ticket does not contain a password, Client Secret, session token or API key. Spotify's own allowlist still governs account consent.

## 4. Test on the Windows laptop
1. Install and open the pilot. In Library → Spotify, click **Connect Spotify**. Sign in in the system browser yourself; verify the returned playlist list/read-only detail. The app reads only private and collaborative playlist metadata, with no Saved Tracks, search or audio scope.
2. Click **Open in Spotify** on a playlist or available track with Spotify for Windows installed. Confirm that Spotify opens the exact item. Then verify the official HTTPS fallback on a Windows profile without the Spotify native link handler. Play inside Spotify under your account's own plan; a successful handoff proves only the exact destination opened.
3. Check that an unavailable or local-file entry remains labeled and has no fake Play action. An editorial playlist that cannot expose its rows can still open in the official app. Disconnect clears Spotless's account view and tokens; it does not close or change playback in Spotify itself.

The embedded SDK proof remains separate, off by default, and is not required to ship this installer. It needs a separate opt-in build, ticket and Premium account. The official documentation lists supported browsers; it does not establish Windows WebView2 playback support.

A personal product still has applicable [Spotify developer rules](https://developer.spotify.com/policy), [branding constraints](https://developer.spotify.com/documentation/design), and [credit/metadata requirements](https://developer.spotify.com/personal/documentation/web-playback-sdk). Current docs indicate [Personal platform/tool availability](https://developer.spotify.com/personal/documentation), [loopback registration](https://developer.spotify.com/personal/documentation/web-api/concepts/redirect_uri) and [Web Playback SDK runtime/error details](https://developer.spotify.com/personal/documentation/web-playback-sdk/reference).
