# Personal Windows Spotify pilot
This is a controlled test, not a public Spotify client or proof of audible playback.

Spotify Personal currently includes the browser Web Playback SDK for Premium users; a native embedded WebView2 host is **not** in Spotify's browser support list. Test the real Windows runtime rather than assume support. A capability pass does not prove authorization, device readiness, actual audio delivery, or FLAC. No Spotify sessions are copied, no runtime protections altered, and no alternative provider is substituted.

## 1. Confirm the application's Personal registration and permitted use
The registration owner verifies the exact identity/name, visual branding, private independent use and required permissions with Spotify. Entitlement, Personals's allowlist and Spotify's name/replacement rules are separate from the presence of a Client ID. Up to five allowed users; each listener signs into their own approved account on Spotify's page. Enable Web API and Web Playback SDK products in the dashboard if available and permitted. Register exactly `http://127.0.0.1:8888/callback`. The OAuth host uses the documented PKCE dynamic loopback port with an exact literal IPv4 address and path. Do not supply a client secret. No app or server credential was included in the repository.

## 2. Build a payload-free private pilot on Windows
Generate a trial-only P-256 signing key outside the repository, and protect it. CI needs the *public* file only. For compile/smoke only, the test runner can generate both temporary files without any real ID. Use the same public key at build time whose private counterpart signs actual tickets.

```sh
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out /private/spotify-trial-signing.pem
openssl pkey -in /private/spotify-trial-signing.pem -pubout -out /private/spotify-trial-public.pem
```

On Windows x64 using the project SDK and build tools:
```powershell
dotnet publish .\Spotless.Windows\Spotless.Windows.csproj -c Release -p:Platform=x64 -r win-x64 --self-contained true -p:SpotlessSpotifyTicketBuild=true -p:SpotlessSpotifySdkTrial=true '-p:SpotlessSpotifyTicketVerifierFile=C:\private\spotify-trial-public.pem'
```

The artifact contains no Spotify ID, logo, signed ticket, token or private key. Local environment variables, arbitrary IDs and unsigned files cannot enable it. Normal production builds do not accept tickets and do not include the SDK page. The trial uses a separate `%LOCALAPPDATA%\Spotless\Windows-PersonalTrial` library profile; it does not modify a normal Spotless install's library. An offline capability-only artifact uses just `-p:SpotlessSpotifyRuntimeProbe=true`.

## 3. A separately authorized private ticket
No ticket is needed for the protected media capability check. Only the product owner who confirms permitted use should generate a ticket with the private key and supplied identifier. Leave off `--sdk-approved` if only the playlist use is approved.

```sh
python tools/sign_personal_spotify_ticket.py --signing-key /private/spotify-trial-signing.pem --registration-file /private/approved-app-id.txt --attribution /private/ApprovedAttribution.png --private-use-cleared --sdk-approved --out /private/registration.signed
```

Delivered directly to the intended Windows user, not via GitHub/CI: signed `registration.signed` and the approved unmodified Spotify `ApprovedAttribution.png`. Place both under the current user's `%LOCALAPPDATA%\Spotless\PersonalSpotify\` folder and launch a fresh process. The ticket binds the app ID, Personal tier, read-only playlist approval, independent SDK test approval, expiration (at most seven days), and attribution SHA-256. Signing is proof of the release owner's approval, not a grant from Spotify. The signed ticket does not contain a password, Client Secret, session token or API key. Spotify's own allowlist still governs account consent.

## 4. Test on the Windows laptop
1. Normal launch: in Library → Spotify, click **Connect Spotify**. Sign in in the system browser yourself; verify the returned playlist list/read-only detail. The app reads only private and collaborative playlist metadata. No Saved Tracks, search or audio scope was granted by this sign-in.
2. Close Spotless. From the publish folder run `Spotless.Windows.exe --spotify-runtime-check`. Click **Check this runtime**. Record the runtime version, secure-origin and encrypted media capabilities. No CDN, account or license request is made by the capability page.
3. An approved SDK ticket reveals **Start private Spotify SDK test**. Sign in yourself via the system browser and grant the distinct Spotify streaming/device-control trial scopes. No credentials are entered into the WebView2 page. The playback window uses a dedicated app-private WebView2 folder and InPrivate mode, never the desktop browser's existing cookies or cache, and disables arbitrary new windows, downloads and navigation.
4. Click **Enable embedded audio** in the actual embedded page. Wait for the SDK device's readiness. Paste a Spotify track link, load its original Spotify credits and cover, then press **Play here**. This explicitly moves playback to this single SDK device only when needed. It sends no playback to an external or fallback player.
5. Confirm audible music only after the exact track/SDK device are verified in the Web API and SDK playhead advances. Report the actual listening result rather than SDK connection or transport acknowledgment. If authorization, product access, protected-media initialization, or autoplay fails, show that state and stop; no audio claim, no spoofing. For comparison, the same official SDK may be tested using a supported desktop browser, not treated as integrated playback.

A personal product still has applicable [Spotify developer rules](https://developer.spotify.com/policy), [branding constraints](https://developer.spotify.com/documentation/design), and [credit/metadata requirements](https://developer.spotify.com/personal/documentation/web-playback-sdk). Current docs indicate [Personal platform/tool availability](https://developer.spotify.com/personal/documentation), [loopback registration](https://developer.spotify.com/personal/documentation/web-api/concepts/redirect_uri) and [Web Playback SDK runtime/error details](https://developer.spotify.com/personal/documentation/web-playback-sdk/reference).
