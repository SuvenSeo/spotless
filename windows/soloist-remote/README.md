# Room Dial · personal local-control experiment

This is a **separate** .NET 8 Windows x64 test application. It has no project reference to the desktop music app, does not invoke or bundle any Spotify executable, and is not installed by the desktop installer. No public release or source-mixing approval is implied. A control acknowledgment is not a claim that audio started. Only the receiver renders audio, through Windows WASAPI. The local control API does not disclose a verified output codec, sample depth or bit-perfect status.

## Verification

From this directory on a Windows PC with .NET SDK 8:

```powershell
dotnet run --project Tests/Tests.csproj -c Release
dotnet run --project WindowTests/WindowTests.csproj -c Release
```

The first test also runs on Linux. Both use a temporary synthetic localhost WebSocket peer, **never a Spotify account**. The second instantiates the same WPF window as the standalone app, uses button automation peers, and renders two screenshots with synthetic art to `receipts/`. It checks that ordinary builds without an approved mark cannot activate a real connection. No website, third-party tokens or audio service are involved in these tests.

## Independent personal verification, once cleared

1. Check [the platform policy](https://developer.spotify.com/personal/documentation/policy), [developer terms](https://developer.spotify.com/personal/documentation/terms), [branding](https://developer.spotify.com/personal/documentation/design) and the approved identity, device and use of this specific personal companion. This is an independent status display and remote, not a second music library, a service bridge, or a Spotify replacement.
2. Follow Spotify’s [Windows x64 setup](https://developer.spotify.com/personal/documentation/soloist/tutorials/getting-started). Each owner needs Premium for their own Soloist API key, different from a Web API client ID. Enter that **only** in the user-controlled official client setup. Keep it out of code, shell history, screenshots and logs. Do not post it in chat or send it to the remote. A separate Spotify Connect login is required using Spotify on the same network.
3. Start the official receiver in Connect mode with its default data directory and `--ws 127.0.0.1:0`. Its unauthenticated, unencrypted socket has no browser-origin defenses; use only on a trusted local desktop and never expose it to the network. It can be used by other local processes, and loopback alone is not authentication. The controller does not manage this process or claim to verify the user's account. It reads only two runtime flags (`ws.addr` and `ws.port`) upon **Connect**. No key, cookies, cache or stored session is read.
4. For authorized personal evaluation only, supply an unmodified, approved full logo PNG for a white/light surface at build time. Without both an external approved logo and operator clearance, the ordinary app opens with live control disabled. Neither is supplied to CI. Do not redistribute the binary, the mark, or the Soloist archive.
   
   ```powershell
   dotnet build RoomDial/RoomDial.csproj -c Release -p:RoomDialPersonalUseCleared=true -p:RoomDialApprovedMark="C:\approved-assets\attribution.png"
   .\RoomDial\bin\Release\net8.0-windows\RoomDial.exe
   ```
5. Select **Connect**. If the device is inactive, explicitly make it active only if you want the audio to move to this PC. Start music in Spotify or paste your own Spotify link when the current player state allows it. The receiver’s advertised action set, active device and authenticated session govern every action. Unsupported content, missing attribution/metadata or missing essential artwork do not silently enable transport. Pausing first may be necessary before playing a different URI. This prototype does not silently press Play, activate a device, switch to a different player, or fetch media itself. Disconnect only stops control.
6. On a real authorized Windows setup, test a full song from start to end and confirm audible next-track transition, pause/resume, seek, repeated album/playlist changes, receiver exit and restart, loss of network and account replacement. Keep track names and account data private. A synthetic server does not test any of those audio outcomes. Review the [receiver build lifetime](https://developer.spotify.com/personal/documentation/soloist/reference/downloads-and-updates); each build expires 90 days after its build date.

## Security and data handling

This controller never launches a Spotify process, pairs a device on its own or accepts a secret. Explicit user actions send only documented [WebSocket commands](https://developer.spotify.com/personal/documentation/soloist/reference/websocket-api) to a numeric IPv4 loopback endpoint. No redirects, proxies or credentials. Playback metadata stays in memory. The desktop display may request the exact referenced cover from the Spotify image CDN over HTTPS, with size limits and no cookies, redirection or metadata forwarding. No durable account/library cache, logs, analytics or outbound player controls are part of this project. “Open Spotify” opens the current track’s validated public URL if the user clicks it. Independent of Spotify; not endorsed by Spotify.

The verification workflow is branch-scoped and read-only. It publishes no executable or private configuration.
