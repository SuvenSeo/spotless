# Windows music sources preview

This is a separate standalone Windows target. It does not install over the
Spotify companion or reuse that companion's profile, enrollment or queue.
Don't publish it or call a source ready based on a fixture or a successful
browser/player handoff.

| Source | Plays | Needed |
| --- | --- | --- |
| Local | Original supported audio files | A folder or files you own |
| Navidrome | Original bytes from your server | Trusted HTTPS server, or localhost; a Navidrome player key |
| Jamendo | Full independent tracks permitted by the Jamendo API | Active Jamendo read API client ID; track/license links stay visible |
| YouTube | Official visible player with YouTube's own controls | Only a direct video link and consent. Not audio-only or lossless |
| Spotify Soloist | Separate official Spotify Connect output | Separate personal test; never bundled in this build |

Remote source playlists do not rewrite the local library, history or queue.
Navidrome stages a bounded original file into a temporary lease for WinRT
seeking. The file is removed on replacement or close. Jamendo keeps an
authenticated response in bounded memory for playback and does not export it
as an offline download. Network access is user-initiated. Set up each source
with its own credentials and don't paste keys into issues or chat.

The build job runs native code and offline provider contracts but cannot prove
live credentials, rights/availability of a particular song, playback through
a physical speaker, or regional eligibility. Before distribution, verify
one full song to the end, early/late seek, next while buffering, a controlled
disconnect/reconnect, and source/window switches. Verify Spotify separately
with a paired Windows device and the account owner's approval. Review YouTube's
remote maintainability requirement before shipping an installed embed.
