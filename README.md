<div align="center">

<img src="assets/zero_player_icon.png" width="240" height="240" alt="Zero Player Icon" style="border-radius: 28px; box-shadow: 0 8px 24px rgba(0,0,0,0.3);" />

  <h1>Zero Player</h1>

  <p><em>Mantido por <strong>Zeromage94</strong> • Baseado no <a href="https://github.com/MuwMx/YumaPlayer">YumaPlayer</a> de MuwMx e projetos open-source GPL-3.0.</em></p>

  <p>
    <strong>A hybrid audiophile music client for Android focused on real 24-bit Hi-Res FLAC playback, lossless downloads, and dual YouTube Music + Spotify catalog integration.</strong><br>
    <em>Current release: <strong>v2.0.93</strong> (<code>versionCode 122</code>) • Qobuz &amp; Community FLAC Downloads + YouTube Music (Opus/AAC) + Spotify Playlist Conversion + 24-bit Pure Audio + Car Mode + Gemini / OpenRouter Free AI.</em>
  </p>

  <p>
    <a href="#-showcase">Showcase</a> •
    <a href="#-key-features">Features</a> •
    <a href="#-architecture--modules">Architecture</a> •
    <a href="#-building-from-source">Build</a> •
    <a href="#-contributing">Contributing</a> •
    <a href="#-acknowledgments-open-source-credits">Credits</a>
  </p>

  <div>
    <a href="https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases">
      <img src="https://img.shields.io/github/v/release/zeromage94-del/ZERO-PLAYER-APK?style=for-the-badge&color=6366f1&labelColor=1e1e2e&logo=github" alt="Latest Release" />
    </a>
    <img src="https://img.shields.io/badge/License-GPLv3-6366f1?style=for-the-badge&logo=gnu&logoColor=white&labelColor=1e1e2e" alt="License: GPLv3" />
    <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=1e1e2e" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Audio-24--bit%20Hi--Res%20FLAC-10B981?style=for-the-badge&logo=audiomack&logoColor=white&labelColor=1e1e2e" alt="24-bit Hi-Res FLAC" />
  </div>

</div>

---

## 🌟 About Zero Player

**Zero Player** is an open-source Android music player focused on audiophile-grade local and streaming playback, real lossless FLAC downloads via user-provided Qobuz credentials, and unified browsing across **YouTube Music** and **Spotify** catalogs.

The project builds upon the open-source foundations of **[YumaPlayer](https://github.com/MuwMx/YumaPlayer)** and **[ArchiveTune](https://github.com/rukamori/ArchiveTune)** (with inspiration from **Metrolist**, **Meld**, **Mochy Music**, **PixelPlayer**, **Stash**, and **QBDLX**), streamlined into a focused **15-module architecture** without bloatware, trackers, ads, or telemetry.

All credentials stay on your device, sensitive keys (such as optional Gemini and OpenRouter Free API keys) are protected with AES-256-GCM in Android Keystore, cloud endpoints enforce HTTPS via `network_security_config.xml`, and backup rules exclude tokens and preferences. Distributed under the **GNU General Public License v3.0 (GPL-3.0)**.

---

## 📸 Showcase

<div align="center">
  <table>
    <tr>
      <td width="33%" align="center">
        <img src="assets/screenshots/fullplayer.png" alt="Full Player" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Main Player (FLAC &amp; Glass)</b></sub>
      </td>
      <td width="33%" align="center">
        <img src="assets/screenshots/lyrics_screen.png" alt="Synced Lyrics" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Synced Lyrics &amp; Translation</b></sub>
      </td>
      <td width="33%" align="center">
        <img src="assets/screenshots/queue.png" alt="Queue Management" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Queue</b></sub>
      </td>
    </tr>
    <tr>
      <td width="33%" align="center">
        <img src="assets/screenshots/artist_screen.png" alt="Artist Header" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Immersive Artist Header</b></sub>
      </td>
      <td width="33%" align="center">
        <img src="assets/screenshots/artist_screen2.png" alt="Morphing Collapse" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Collapsing Header</b></sub>
      </td>
      <td width="33%" align="center">
        <img src="assets/screenshots/main_screen.png" alt="Home Screen" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Home &amp; Quick Picks</b></sub>
      </td>
    </tr>
    <tr>
      <td width="33%" align="center">
        <img src="assets/screenshots/spotify.png" alt="Spotify Screen" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Spotify Feed &amp; Playlists</b></sub>
      </td>
      <td width="33%" align="center">
        <img src="assets/screenshots/spotify_radio.png" alt="Spotify Radio" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Spotify Radio &amp; Mixes</b></sub>
      </td>
      <td width="33%" align="center">
        <img src="assets/screenshots/spotify_dailymix.png" alt="Spotify Daily" width="100%" style="border-radius: 16px;" /><br />
        <sub><b>Spotify Daily Mixes</b></sub>
      </td>
    </tr>
  </table>
</div>

---

## ✨ Key Features

### 🎛️ 24-bit Audiophile Audio Pipeline & Pure Audio
- **Pure Audio Mode (24-bit / Hi-Res):** Disables DSP blockers and preserves 24-bit/32-bit PCM fidelity end-to-end via software FFmpeg FLAC decoding (`nextlib-media3ext`) and `PrecisionSink` without altering the original signal.
- **Mid-Track Hi-Res Recovery:** Turning off 16-bit DSP effects or enabling Pure Audio mid-track cleanly restores 24-bit output preserving the exact playback position.
- **Audio Lab & Per-Device Auto-EQ:** 10-band custom EQ, offline **AutoEQ** database (8,850+ headphone measurements), calibrated Bluetooth/car/earbud/speaker/USB-C Auto-EQ profiles (e.g., Nissan Sentra Bose, Huawei FreeClip 2, Sony XM4/XM5, AirPods Pro/Max), ReplayGain alignment between local FLAC and YouTube, sinc resampling, and USB DAC / bit-perfect routing (Android 14+).
- **Dual-Deck Crossfade & Automix:** Smooth gapless and crossfade transitions with smart stall recovery and N+1 prefetching.

### ⬇️ Real Lossless FLAC Downloads & YouTube Music Offline
- **Unified Playlist Downloader:** Download playlists from Spotify or YouTube Music choosing between **FLAC (Qobuz / Community Lossless)** and **YouTube Music (Opus/AAC)**, with direct ISRC matching and automatic fallback.
- **Instant Offline Library & Local Files:** Single-query MediaStore catalog with persistent FLAC header caching, incremental local file scanning, and unified track counts across **Downloads** and **Local Files**.
- **Scoped Storage & SAF Support:** Saves directly to `Music/ZeroPlayer/` via MediaStore on Android 10+ (or user-selected SAF folder), reads legacy `Music/YumaPlayer/` libraries, embeds synced LRC lyrics and artwork into `.flac` tags, and uses `MediaStore.createDeleteRequest` for safe cleanup/quarantine.
- **Library Integrity & Cleanup:** Built-in FLAC header & truncation verification, duplicate detection, quarantine to `_Revisar (Zero Player)`, one-click full backup/restore, and offline database consistency auditing.

### 🚗 Car Mode & Hands-Free Voice
- **`"Sentra"` Wake-Word & Google Voice:** Optional hands-free `"Sentra"` listener (on-device SODA when available) that triggers Google Voice or plays songs/playlists directly (`"Sentra, tocar <música>"`, `"Sentra, tocar playlist <nome>"`).
- **Music-Only Voice Filter:** Dedicated `CarVoiceMusicFilter` blocks podcasts, commentary/reacts, non-Latin shows on Latin queries, and unsolicited edits while prioritizing downloaded offline FLAC tracks and saved playlists.
- **Lightweight Streaming & Smooth Controls:** Optional lightweight YouTube streaming (~128 kbps) in Car Mode for online tracks (keeping downloaded tracks 100% offline FLAC), unified cover swipe/tap/long-press gestures, touchless proximity/ambient-light wave trigger, automatic OLED Night Mode (19:00–06:00), and Android Auto `MediaLibraryService` support.

### 🔄 Dual Catalog (YouTube Music + Spotify)
- **YouTube Music:** Full catalog search, charts, mood & genre exploration, radio stations, and optional account sync.
- **Spotify Catalog:** Browse Spotify albums, Daily Mixes, Discover Weekly, and playlists with automatic matching to lossless FLAC or YouTube Music playback.
- **Offline Resilience:** Local Room database (`v43`), cached search discovery, and Jetpack Glance home screen widgets.

### 🎤 Synchronized Lyrics & Gemini / OpenRouter Free AI
- **3 Active Lyrics Providers:** Synchronized lyrics (LRC/TTML) pulled from **LRCLIB**, **Unison**, and **YouLyPlus**, cached locally in Room for offline use.
- **Optional Gemini & OpenRouter Free AI:** Translate synced lyrics and generate AI playlists/mixes on demand using **Google Gemini** or **OpenRouter Free** models with your own API key stored encrypted in Android Keystore.
- **Lyrics Card Sharing:** Export formatted lyrics cards as images.

---

## 🏛️ Architecture & Modules

Zero Player is organized into **15 active Gradle modules** (declared in `settings.gradle.kts`):

| Module | Responsibility |
| --- | --- |
| `:app` | Android application, Jetpack Compose UI, `MusicService`, playback/download orchestration, widgets |
| `:designsystem` | Shared design tokens, themes, and reusable UI primitives |
| `:database` | Room database (schema v42), DAOs, FTS4 search, entities, and migrations |
| `:core` | Core domain models, shared utilities, and NewPipeExtractor integration |
| `:core:innertube` | YouTube Music InnerTube API client and shared HTTP/auth infrastructure |
| `:core:audio-dsp` | Dual-deck crossfade/automix engine, DJ filter, and audio DSP helpers |
| `:lyrics:lrclib` | LRCLIB synchronized lyrics provider |
| `:lyrics:unison` | Unison lyrics provider |
| `:lyrics:youlyplus` | YouLyPlus word/line-synced lyrics provider |
| `:spotifycore` | Spotify catalog, GraphQL executor, rate-limit handling, and playlist parsing |
| `:flaccore` | Qobuz & Community lossless FLAC resolver and metadata handling |
| `:moriextractor` | Stream extraction backend helpers |
| `:morideobfuscator` | Signature deobfuscation core |
| `:morideobfuscator-quickjs` | QuickJS-based signature cipher engine |
| `:cipher-api` | Shared cipher abstraction API |

---

## 🛠️ Building from Source

*Prerequisites:* JDK 21, Android SDK (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`). Current release: `v2.0.69` (`versionCode = 98`).

```bash
git clone https://github.com/zeromage94-del/ZERO-PLAYER-APK.git
cd ZERO-PLAYER-APK

# Official unit test + debug verification gate
./gradlew :spotifycore:test :core:innertube:test :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug

# Release APK (arm64, R8 minify + resource shrinking)
./gradlew :app:assembleGmsMobileArm64Release

# Parallel Canary Release APK (installs alongside com.zeromage.zeroplayer as .canary)
./gradlew :app:assembleGmsMobileArm64Release -Pcanary=true
```

---

## ⚙️ Account Setup

Zero Player works out of the box for browsing and playback. Signing in is optional:

- **Qobuz / Community Lossless (FLAC):** Configure your Qobuz credentials or Community Lossless source in **Settings** → **Player & Audio** → **Audio Quality & Sources**.
- **YouTube Music:** Sign in via **Settings** → **Account** → **YouTube** to sync playlists, likes, and history.
- **Spotify:** Connect in **Settings** → **Account** → **Spotify** to browse personal playlists and convert them to FLAC or YouTube Music.
- **Gemini / OpenRouter Free (AI):** Optionally add your **Google Gemini** (`AIza*`/`AQ.*`) or **OpenRouter Free** (`sk-or-*`) key in **Settings** → **AI / Lyrics** (stored encrypted in Android Keystore).

---

## 💡 Contributing

Contributions, bug reports, and pull requests are welcome at [zeromage94-del/ZERO-PLAYER-APK](https://github.com/zeromage94-del/ZERO-PLAYER-APK).
Please read **[CONTRIBUTING.md](CONTRIBUTING.md)** and **[PRIVACY.md](PRIVACY.md)** before submitting changes.

---

## 🤝 Acknowledgments (Open-Source Credits)

Zero Player is built on top of and inspired by the open-source community (GPL-3.0):

- **[YumaPlayer](https://github.com/MuwMx/YumaPlayer)** (MuwMx) — direct upstream base for UI, playback, and architecture.
- **[ArchiveTune](https://github.com/rukamori/ArchiveTune)** (Rukamori) — core playback foundations, settings architecture, and InnerTube base.
- **[Meld](https://github.com/FrancescoGrazioso/Meld)** — inspiration for the Spotify hybrid integration.
- **[Mochy Music](https://github.com/realidkroo/Mochy-Music)** — visual styling and audio pipeline inspiration.
- **[Stash](https://github.com/rawnaldclark/Stash)** — inspiration for lossless FLAC streaming and download pipelines.
- **[Metrolist](https://github.com/mostafaalagamy/Metrolist)** — early playback and UI foundations.
- **[PixelPlayer](https://github.com/theovilardo/PixelPlayer)** — queue and gesture mechanics ideas.
- **[QBDLX](https://github.com/ImAiiR/QobuzDownloaderX)** — lossless Qobuz download concepts.
- **[LRCLIB](https://lrclib.net/)** — open synchronized lyrics database.

---

## ⚖️ License & Legal Disclaimer

### License
Zero Player is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)**.
Copyright notices and upstream credits are preserved in source files and git history; derivative works must be distributed under GPL-3.0.

### Disclaimer
Zero Player is an independent third-party client. It is **not affiliated with, endorsed by, or sponsored by Google LLC, YouTube Music, Spotify AB, Qobuz, or OpenRouter**. The application is provided for personal use only.
