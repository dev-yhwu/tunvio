<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="120" alt="Tunvio logo">

# Tunvio

### Your music. Your colour. No ads. No noise.

An open-source Android music player — a rebrand and rebuild of
[KatMusic](https://github.com/Arct-Development/KatMusic) by
[Arct Development](https://github.com/Arct-Development), developed by
**yhwu dev (Anmol)** under the GNU General Public License v3.0.

<p>
  <a href="https://github.com/dev-yhwu/tunvio/releases/latest"><strong>Download the latest release</strong></a>
  &nbsp;·&nbsp;
  <a href="https://tunviomusic.vercel.app">Website</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/dev-yhwu/tunvio/releases">All releases</a>
</p>

[![Latest release](https://img.shields.io/github/v/release/dev-yhwu/tunvio?display_name=tag)](https://github.com/dev-yhwu/tunvio/releases)
[![License: GPL-3.0](https://img.shields.io/github/license/dev-yhwu/tunvio)](LICENSE)

**Kotlin · Jetpack Compose · Material 3 · C++ · Oboe**

</div>

---

## What Tunvio is

Tunvio plays music from the YouTube Music catalogue with synced lyrics,
downloads for offline listening, a native audio engine with EQ, and a
library that follows you between devices through a Tunvio account.

It started from the KatMusic source code (GPL-3.0, credits preserved
below) and is being reshaped into its own app: new name, new package
(`app.tunvio`), a near-black base theme with artwork-derived colours,
and a first launch that goes straight into the music. A from-scratch
Tunvio is also in progress in a separate tree; this repository is the
shipping app until the new one earns the swap.

**Latest release: [v1.18.0](https://github.com/dev-yhwu/tunvio/releases/tag/v1.18.0)**
— first launch goes straight in, fresh installs default to the Glass
look, and five stream-resolution failure modes found by a playback hunt
are fixed. See the
[releases page](https://github.com/dev-yhwu/tunvio/releases) for the
newest version and its notes.

## How Tunvio differs from KatMusic

- **Anonymous-only playback.** The YouTube Music account connection was
  removed in v1.10.0 — Tunvio never asks for your Google/YouTube
  account. Playback, search and discovery work without signing in
  anywhere.
- **Tunvio accounts instead.** Sign up with a username, email and
  password, or continue as a guest (guest asks only for a name).
  Signing in restores your library, likes, playlists and listening
  history from Tunvio's own backend — no Google sign-in involved.
- **Tunvio look.** Near-black base theme, the eye-and-play logo, Glass
  as the default look for fresh installs, artwork colours that tint
  the player and the app while a song plays.
- **Our backend.** Listening stats, library and history sync run on
  Tunvio's own backend (Supabase + a small Node service at
  `tunvio-backend.vercel.app`); the website at
  `tunviomusic.vercel.app` reads the same live numbers.

Everything else below is inherited from the KatMusic base and kept
working: the audio engine is untouched, and no release ships with a
known crash, playback delay or security flaw.

## Features

- Browse and play songs, albums, artists, playlists and mixes, with
  background playback, media notifications, queue management, shuffle,
  repeat and autoplay.
- Line-synced and word-synced karaoke lyrics, with translation,
  romanisation, timing offset and shareable lyric cards.
- Downloads with a visible queue, progress, cancel and retry;
  Wi-Fi-only downloads that pause on mobile data and resume on Wi-Fi.
- Native audio engine (C++ / Oboe): parametric and graphic EQ,
  presets, AutoEQ headphone profiles, loudness processing, playback
  speed and sleep timer.
- Library: liked songs, playlists, listening history and statistics,
  local music from your device, smart playlists.
- Tunvio account or guest mode; sign-in restores library, likes,
  playlists and listening history from the server.
- Dynamic colours from the playing song's artwork; Glass or Classic
  look, switchable in Settings.
- Android Auto browsing and playback, Discord Rich Presence,
  home-screen widget, backup and restore of library and settings.

## Download and install

**Latest release:
[v1.18.0](https://github.com/dev-yhwu/tunvio/releases/tag/v1.18.0)**
([all releases](https://github.com/dev-yhwu/tunvio/releases))

1. Download `Tunvio-v1.18.0.apk` from the release page (ARM64,
   about 22 MB).
2. Open the downloaded file and approve installation when Android asks.
3. Launch Tunvio — no account needed. Sign up or continue as a guest
   from Settings whenever you want your library and history to sync.

The website at [tunviomusic.vercel.app](https://tunviomusic.vercel.app)
always points at the newest release. If an install fails with "App not
installed" over an older Tunvio build, uninstall Tunvio completely
first, then install the new APK — Android refuses a reinstall when an
existing build reports a higher version.

## Build from source

### Requirements

- JDK 17
- Android SDK with **platform 37**
- Android NDK
- CMake **3.22.1** (used by the native audio engine)

### Clone and build

```bash
git clone https://github.com/dev-yhwu/tunvio.git
cd tunvio

# Build a debug APK
./gradlew :app:assembleDebug

# Run local unit tests
./gradlew :app:testDebugUnitTest

# Build a signed release APK
./gradlew :app:assembleRelease
```

The debug APK is generated at:

<code>app/build/outputs/apk/debug/app-debug.apk</code>

### Release signing

Release builds require your own signing key and refuse a temporary
debug key, because an incorrectly signed update would not install over
the existing app.

For a local build, copy [.env.example](.env.example) to <code>.env</code>
and set the signing values:

```dotenv
RELEASE_STORE_FILE=path/to/release.keystore
RELEASE_STORE_PASSWORD=your_keystore_password
RELEASE_KEY_ALIAS=your_key_alias
RELEASE_KEY_PASSWORD=your_key_password
```

Keep <code>.env</code>, keystore files, passwords and API keys private.
**Never commit signing credentials or personal tokens.**

## Project structure

| Path | Purpose |
| --- | --- |
| <code>app/src/main/java/.../data/</code> | Catalogue, accounts, lyrics, downloads, library and settings data. |
| <code>app/src/main/java/.../playback/</code> | Player state, playback coordination and audio features. |
| <code>app/src/main/java/.../ui/</code> | Compose screens, components, player and theming. |
| <code>app/src/main/cpp/</code> | Native audio engine and DSP implementation. |
| <code>audio/</code> | Native audio support modules. |
| <code>shared/</code> | Kotlin Multiplatform module (shared Compose UI, models and queue logic) consumed by <code>:app</code>. |
| <code>desktop/</code> | Flutter desktop app from the upstream base (Windows, Linux, macOS) — not yet rebranded; Android is the focus. |
| <code>website/</code> | Upstream project website files (the live Tunvio site is a separate project). |
| <code>third_party/</code> | Third-party source and licence notices. |
| <code>tools/</code> | Build and development utilities. |

### Main technologies

- **Kotlin** and **Jetpack Compose** for the Android application.
- **Material 3** for the interface and theming.
- **Media3 / ExoPlayer** for media playback and media-session integration.
- **Hilt**, **StateFlow**, **DataStore** and **Room** for app state and persistence.
- **C++** and **Oboe** for native audio processing and output.

## Privacy and security

- Tunvio does not bundle an analytics or advertising-tracking SDK.
- No YouTube or Google account is needed or asked for. A Tunvio
  account (or guest name) is optional and only used for library,
  likes, playlists and listening-history sync on Tunvio's own backend.
- Account sessions and locally configured credentials are stored
  on-device; do not include them in bug reports or commits.
- Optional integrations such as Last.fm, Discord and AI recommendations
  are controlled by your settings. AI requests are sent to the endpoint
  you configure.

For security issues, please follow [SECURITY.md](SECURITY.md) rather than
posting sensitive details in a public issue.

## Contributing

Contributions, bug reports and thoughtful feature requests are welcome.

- Read the [contribution guide](CONTRIBUTING.md) before opening a pull request.
- For bugs, include reproduction steps, Android version, device details and relevant logs.
- For larger features, open an issue first so the approach can be discussed.
- Keep credentials, tokens, keystores and personal data out of commits.

Please also read the [Code of Conduct](CODE_OF_CONDUCT.md).

## Credits

Tunvio is built on KatMusic, and KatMusic builds on the work of many
open-source projects and services:

- **[KatMusic](https://github.com/Arct-Development/KatMusic)** by
  [Arct Development](https://github.com/Arct-Development) — the
  original app this repository derives from. All credit for the
  original work belongs to Arct Development and the KatMusic
  contributors; the original copyright and licence notices are
  preserved throughout the source tree.
- **[Mochy Music](https://github.com/InlitX/Mochy-Music)** by
  [InlitX](https://github.com/InlitX) — source and design inspiration
  for the Poster, Timeline and expressive Lyrics player styles.
  Original files and GPL-3.0 licence:
  [third_party/Mochy-Music](third_party/Mochy-Music/README.md).
- **[SimpMusic](https://github.com/maxrave-dev/SimpMusic)** — lyrics-provider and integration reference.
- **[RiMusic](https://github.com/fast4x/RiMusic)** — InnerTube and YouTube Music integration reference.
- **[Monochrome Music](https://github.com/monochrome-music/monochrome)** — FLAC and lossless-streaming reference.
- **[NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor)** — stream extraction.
- **[Coil](https://github.com/coil-kt/coil)** — image loading.
- **[Oboe](https://github.com/google/oboe)** — low-latency native audio.
- **AndroidX, Jetpack Compose, Material 3 and Media3** — application UI and media foundations.

Lyrics may be supplied by LRCLIB, Apple Music, YouTube Music and other
providers available in the app. Service names and trademarks belong to
their respective owners.

## License

Tunvio is licensed under the **GNU General Public License v3.0**. See
[LICENSE](LICENSE).

Third-party code remains subject to its own notices and licence terms.
In particular, Mochy Music's preserved source is covered by the GPL-3.0
licence included at
[third_party/Mochy-Music/LICENSE](third_party/Mochy-Music/LICENSE).

## Disclaimer

Tunvio is an independent, third-party project. It is not affiliated
with, endorsed by or officially connected to Google or YouTube. YouTube
and YouTube Music are trademarks of Google LLC.

---

<div align="center">

**Built by [yhwu dev](https://github.com/dev-yhwu)**

[Website](https://tunviomusic.vercel.app) · [Releases](https://github.com/dev-yhwu/tunvio/releases) · [Issues](https://github.com/dev-yhwu/tunvio/issues)

</div>
