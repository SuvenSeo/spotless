# Spotify metadata domain checks

From the `windows` directory, using the pinned .NET 8 SDK:

```text
dotnet run --project tests-spotify-domain/Spotless.SpotifyDomainChecks.csproj -c Release
```

No network, OAuth, real account, Windows dependencies, music or third-party
NuGet packages. A fake read-only source verifies scoped account state, raw
playlist positions, duplicate/unavailable items, expected cursor progress,
the difference between incomplete and verified empty lists, and same-account
last-known-good state after temporary failures. Failure cases include
permission revocation, a different account arriving late, canceled refresh,
delayed playlist results after sign-out, and a blocked cancellation callback.
These tests do not assert availability of Spotify integrations, authorization,
Spotify playback, or actual execution in the Windows UI.
