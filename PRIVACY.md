# Zero Player Privacy Notice

Last updated: 2026-12-15

## Scope

This notice covers the Android **Zero Player** app in this repository (`zeromage94-del/ZERO-PLAYER-APK`). It explains what the app stores on your device, what it can send to external services when you use specific features, and what Android permissions it requests.

This notice is based on the current source code and build configuration. It does not replace the privacy terms of YouTube or YouTube Music, Spotify, Qobuz, OpenRouter, GitHub, or the active lyrics providers (LRCLIB, Unison, YouLyPlus).

## Privacy Summary

- Most core app data is stored locally on your device.
- Zero Player does not harvest, sell, or broker your personal data.
- Zero Player does not silently send your data to unrelated third-party services.
- Optional network features send only the data needed to provide those features.
- If data leaves your device, it is because you used a specific online feature or integration that requires that transfer.
- Android cloud backup and device-transfer rules explicitly exclude app tokens, DataStore preferences, SharedPreferences, streaming/download caches, and queue files (`app/src/main/res/xml/backup_rules.xml`).
- The app also includes a user-triggered manual backup export feature.
- The current Android build configuration does not include mobile advertising SDKs, third-party analytics SDKs, or automatic crash-reporting SDKs.
- The current Android manifest does not request microphone (`RECORD_AUDIO`), location, contacts, camera, calendar, SMS, or call log permissions.

## Data the App May Store on Your Device

The app stores data locally to provide playback, library, search, lyrics, offline downloads, and customization features.

| Category | Examples visible in the codebase | Why it is stored |
| --- | --- | --- |
| Library and playback data | Song, artist, album, playlist, like state, download state, total play time, audio format metadata, offline FLAC/MP3 index | Library management, playback, downloads, and Recap statistics |
| Search and lyrics data | Search queries, cached discovery feeds, cached lyrics, synced translations, and romanization maps | Search history, offline search/Recap, offline lyrics, and phonetic displays |
| Listening history data | Playback event records with song ID, timestamp, and play time | Listening stats, Recap, and history-related features |
| App settings | Language, country, UI settings, Pure Audio / Hi-Res / DSP settings, proxy settings, cache settings, history pause toggles | Personalization and feature configuration |
| Optional account and session data | YouTube account name, email, channel handle, visitor data, data sync ID, cookie, PO token values | Signed-in YouTube and YouTube Music functionality |
| Optional third-party integration data | Spotify session/OAuth credentials, Qobuz user auth token and credentials, optional OpenRouter Free API key (`sk-or-*`) encrypted in Android Keystore (AES-256-GCM) | External integrations you explicitly choose to enable |
| Cached files | Streaming cache, download cache, resolved stream URLs, and album artwork | Faster playback, offline use, and feature performance |

## Data the App May Send Off Your Device

Zero Player does not silently forward your data to unrelated services. It only contacts external services when you use online features, and the exact payload depends on the feature you use and how you configure it.

| Service or feature | Data that may be sent | When it happens |
| --- | --- | --- |
| YouTube or YouTube Music | Search terms, media playback requests, library or playlist requests, and signed-in session values such as visitor data, sync identifiers, cookies, or token values | When you browse, stream, download Opus/AAC, sync, or sign in |
| Qobuz / Lossless Downloads | Track metadata search queries, playback/download stream requests, and user-provided Qobuz credentials/tokens | When lossless FLAC / MP3 320 streaming or downloading is active |
| Spotify | Library sync requests, playlist/track matching queries, and OAuth/session tokens | When Spotify catalog browsing or playlist sync/conversion is used |
| Lyrics providers (LRCLIB, Unison, YouLyPlus) | Song title, artist name, duration, and album metadata | When lyrics lookup or synchronization is requested |
| OpenRouter Free (optional AI) | Lyrics lines or track metadata and your OpenRouter API key (`sk-or-*`) over HTTPS | Only when you configure an OpenRouter Free key and trigger AI lyrics translation/assistant features |
| Local LAN Sync (optional) | Library/sync payload over your local private network | Only when you explicitly start LAN Sync with another device on your local network |
| GitHub releases | Update-check requests and cached release metadata | When the app checks for new versions |

## Android Permissions

The app declares the following Android permissions in `app/src/main/AndroidManifest.xml`:

| Permission | Why the app requests it |
| --- | --- |
| `INTERNET` | Connect to YouTube Music, Qobuz, Spotify, lyrics providers, OpenRouter Free (optional), LAN Sync, and update endpoints |
| `POST_NOTIFICATIONS` | Show playback controls and download progress notifications |
| `ACCESS_NETWORK_STATE` | Detect connectivity and adapt offline fallback/caching behavior |
| `READ_MEDIA_AUDIO` | Read local audio files on Android 13+ |
| `READ_EXTERNAL_STORAGE` (maxSdkVersion 32) / `WRITE_EXTERNAL_STORAGE` (maxSdkVersion 28) | Support local audio access and legacy download directories on older Android versions |
| `MODIFY_AUDIO_SETTINGS` | Configure audio routing, equalizer, and audio session settings |
| `BLUETOOTH` (maxSdkVersion 30), `BLUETOOTH_CONNECT` | Detect Bluetooth audio devices and handle playback controls/device profiles |
| `RECEIVE_BOOT_COMPLETED` | Restore scheduled/playback-related app state after device restart |
| `WAKE_LOCK` | Keep CPU awake during active audio playback (non-reference-counted, bounded timeout, released on pause/stop) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_DATA_SYNC` | Support background audio playback and active FLAC/YouTube download jobs |
| `VIBRATE` | Haptic feedback on supported UI interactions |

## Backups, Device Transfer, and Local Retention

Zero Player configures `app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml` to exclude sensitive preferences and transient caches from Android automatic backup:

- Excluded: `datastore/settings.preferences_pb`, all `sharedpref`, `queue.bin`, `queue_v2.json`, `./exoplayer`, `./download`, and `exoplayer_internal.db`.
- Manual backup export creates a user-managed archive only upon explicit user action.

Unless removed, app data remains on your device until:
- you clear app storage in system settings,
- you uninstall the application,
- you manually delete items from within the library, or
- you restore/overwrite state manually.

## Security Notes and Limitations

- **Network Security (`app/src/main/res/xml/network_security_config.xml`):** Cleartext HTTP is explicitly disabled (`cleartextTrafficPermitted="false"`) for all cloud domains used by the app (`openrouter.ai`, `qobuz.com`, `spotify.com`, `google.com`, `googleapis.com`, `youtube.com`, `lrclib.net`, `github.com`, `api.github.com`). Cleartext remains permitted only at the base config level to allow local-network LAN Sync on private IP addresses.
- **Credential Encryption:** Optional OpenRouter Free API keys are encrypted at rest with AES-256-GCM backed by Android Keystore.
- **Audio Capture:** The manifest allows playback capture under standard Android system rules (e.g., system equalizers, accessibility capture, or authorized screen recording).
- **Local Database:** The local Room library database is stored inside Android's protected app-internal sandbox directory.

## Project Contact

For questions or corrections, use the project repository and issue tracker:
- Repository: [https://github.com/zeromage94-del/ZERO-PLAYER-APK](https://github.com/zeromage94-del/ZERO-PLAYER-APK)
- Issues: [https://github.com/zeromage94-del/ZERO-PLAYER-APK/issues](https://github.com/zeromage94-del/ZERO-PLAYER-APK/issues)

## Technical Appendix

| Topic | What the code shows | Main files |
| --- | --- | --- |
| Permissions, network security, and backup exclusions | Manifest declares playback, storage, Bluetooth, and foreground service permissions (no `RECORD_AUDIO`). Cloud domains enforce HTTPS; backup rules exclude DataStore preferences, SharedPreferences, queue files, and caches. | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml`, `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml` |
| Local database contents | Current Room schema (version 42) stores songs, artists, albums, playlists, search history, lyrics, cached translations, Spotify matches, format metadata, and playback history. | `database/schemas/moe.rukamori.archivetune.db.InternalDatabase/42.json` |
| Settings and credentials stored locally | DataStore preferences and Android Keystore-backed credentials for optional OpenRouter Free, Qobuz, Spotify, and YouTube Music sessions. | `app/src/main/kotlin/moe/rukamori/archivetune/constants/PreferenceKeys.kt`, `app/src/main/kotlin/moe/rukamori/archivetune/ai/OpenRouterCredentialStore.kt` |
| Streaming and FLAC downloads | Media3 ExoPlayer with FFmpeg 24-bit software FLAC decoding, `PrecisionSink`, multi-source resolving (Qobuz FLAC/MP3 320 + YouTube Music Opus/AAC), and Scoped Storage / MediaStore downloads. | `app/src/main/kotlin/moe/rukamori/archivetune/playback/`, `app/src/main/kotlin/moe/rukamori/archivetune/download/`, `flaccore/` |
| Spotify Integration | Catalog browsing, library synchronization, and playlist conversion to FLAC or YouTube Music. | `spotifycore/`, `app/src/main/kotlin/moe/rukamori/archivetune/spotify/` |
| Manual backup export | Backs up local Room database and settings into a single user-managed archive on demand. | `app/src/main/kotlin/moe/rukamori/archivetune/viewmodels/BackupRestoreViewModel.kt` |
