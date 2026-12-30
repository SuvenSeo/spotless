# Extensions: a guide for users

Spotless plays Spotify on its own. Extensions add what it does not do itself. Each one is a small
script that runs in a sandbox and only does what it asked for when you installed it.

For extension authors, see [API.md](API.md). The store's trust tiers (Verified, Community,
Unreviewed), the checks a repository runs before listing a package (`myspoti-ext gate`) and how to
report a security problem are in [SECURITY.md](SECURITY.md). Reference extensions and what a
bigger one would still need are in [SAMPLES.md](SAMPLES.md).

## What kinds there are

| Kind | What it does | Where you see it |
|---|---|---|
| **Audio source** | Gives the audio of the songs you play, from a source of its own (its quality, often lossless). Your playback mode controls fallback. | Settings, Playback: the source order and the extension's quality |
| **Download source** | Lets you download songs, albums, playlists and Liked Songs to play with no connection. Spotless keeps the files encrypted on your phone. | The download button on songs and lists; Settings, Downloads |
| **Lyrics** | Lyrics from other catalogues when Spotify has none, or word by word. | The lyrics screen |
| **Other** | Home or search shelves, player buttons, tools that use your Spotify account. | Where the extension says, after you install it |

Spotless does not host a music catalog. Extensions have their own providers and permissions. Use only sources you trust and recordings you have permission to play or download.

## Installing one

1. Open **Settings, Extensions**.
2. Either:
   - **From a repository**: on the **Store** tab, add the repository address the extension's
     author gives you (it ends in `index.json`), then pick the extension in the list. A repository
     keeps its extensions up to date.
   - **From a package**: install the `.zip` file you were given, or paste its address.
3. Read what the extension will do. Every action it asks for is listed with its author's reason,
   and the critical ones are marked. Its page shows pictures of it at work when its author added
   some, so a new look is seen before it is installed. You install it on your own responsibility,
   and only install from people you trust.
4. Some extensions need a sign-in or a setting of their own: their page opens after the install.

An update that asks for more than before waits for your OK and shows only what changes.

## The order of the sources

Check **Settings → Playback** for your source order and FLAC controls. Some controls may be hidden in the simplified settings view.

| Mode | When a matching FLAC cannot be played |
|---|---|
| Normal source order | Playback can continue with another enabled source, including Spotify. |
| Prefer playable FLAC | A confirmed miss allows Spotify. A temporary failure or unverified result can leave the song waiting for a retry. |
| FLAC only | No automatic Spotify fallback. Optional **Skip unavailable tracks** is off by default and applies to the queue, not a manual song pick. |

A different provider may not have the exact recording, mix or regional rights. A FLAC label describes a format, not a guarantee that the master matches or that all hardware outputs are lossless. Open the player’s quality details to check the selected source and output.

Spotify streaming quality is not a data cap on extensions. Review each extension’s data controls before using mobile data.

## When something does not work

| You see | What it usually means | What to try |
|---|---|---|
| No matching stream | The source did not confirm a matching playable recording | Check the version and your playback mode. Try another authorized source if you want to change it. |
| Unreachable or unverified stream | The lookup did not establish availability | Retry later. This does not prove the recording is missing. |
| "Not answering for now", a source named on a failed download | The extension's server is down, slow or limits you | Try again later; the app sets a source aside for a while after repeated timeouts. |
| An extension that cannot sign in or connect | An expired session, a service outage or a connection problem | Check service availability and sign in again from the extension’s page if needed. |
| "No matching recording found" on downloads | The download source found no file of the right length for that song | Try another quality, or another download source. |
| Downloads stop when the app is closed | The phone's battery saver stops the app | Settings, Battery: let Spotless run in the background. |

Report a problem to the extension's author first: Spotless cannot change what a source answers.
For Spotless itself, **Export a diagnostic report** in Settings writes one with personal details
masked, to attach to your report.

## Android Auto

Android Auto lists only apps installed from the Play Store, unless you allow others: in the
Android Auto settings on the phone, tap **Version** about ten times to unlock the developer
settings, then turn on **Unknown sources**. Spotless then shows in the car's app list.

## Android TV

On a TV, Spotless opens a short version for the remote: your Library, Liked Songs, Search and the
player. Install the `armeabi-v7a` APK on most TV boxes (the `arm64-v8a` one on recent ones), and
sign in once with the remote. Extensions, downloads and settings stay on the phone version.
