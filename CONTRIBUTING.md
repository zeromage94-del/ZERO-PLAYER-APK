# Contributing to Zero Player

Thanks for considering contributing to **Zero Player** (`zeromage94-del/ZERO-PLAYER-APK`, based on [YumaPlayer](https://github.com/MuwMx/YumaPlayer) under GPL-3.0)!

## 🐛 Bug Reports & Feature Requests
- Check existing [Issues](https://github.com/zeromage94-del/ZERO-PLAYER-APK/issues) before opening a new one to avoid duplicates.
- When reporting a playback, download, or metadata bug, please include your Android version, device model, app build variant (Debug / Release / Canary), and relevant Logcat output.

## 💻 Code Contributions
1. Fork the repository and create a branch from `main` (e.g., `feat/audio-profile` or `fix/scoped-storage-delete`).
2. Respect the project's core boundaries and architecture (**15 active Gradle modules** defined in `settings.gradle.kts`, Compose + UDF, Hilt DI, Room `v43`, current release `v2.0.94` / `versionCode 123`):
   - Preserve real **FLAC** downloads (Qobuz & Community Lossless) and always keep **YouTube Music (Opus/AAC)** visible and functional.
   - Keep **Pure Audio / 24-bit Hi-Res** faithful to the original source when DSP effects are off.
   - Keep AI features strictly on **Google Gemini** and **OpenRouter Free** with the user's own API key (never reintroduce removed integrations/features such as Discord, Last.fm, ListenBrainz, Tidal, Shazam, Canvas, Together, Addons, Stage, AOD, SponsorBlock, Alarm, Karaoke/LiteRT, Recap, Android LAN Sync, or MP3 320).
   - Preserve GPL-3.0 license headers and upstream credits (`MuwMx/YumaPlayer`, `ArchiveTune`, and `Zeromage94`).
3. Keep `README.md`, `PRIVACY.md`, and `docs/` in sync when your change affects architecture, permissions, or modules.
4. Run the official verification gate before opening a Pull Request (JDK 21, Android SDK 37):
   ```bash
   ./gradlew :spotifycore:test :core:innertube:test :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug
   ```
5. For Release / R8 changes, also verify a Release build (`./gradlew :app:assembleGmsMobileArm64Release -Pcanary=true`) and test on device.
6. Open a Pull Request with a clear explanation of what was changed, why, and how it was verified.
