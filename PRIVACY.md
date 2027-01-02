# Zero Player Privacy Notice

Last updated: 2027-01-02 (v2.0.94)

## Scope

This notice covers the Android **Zero Player** app in this repository (`zeromage94-del/ZERO-PLAYER-APK`). It explains what the app stores on your device, what it can send to external services when you use specific features, and what Android permissions it requests.

This notice is based on the current source code and build configuration (`v2.0.94`, `versionCode 123`). It does not replace the privacy terms of YouTube or YouTube Music, Spotify, Qobuz, Monochrome, Google Translate, Google Gemini, OpenRouter, GitHub, or the active lyrics providers (LRCLIB, Unison, YouLyPlus).

## Privacy Summary

- Most core app data is stored locally on your device.
- Zero Player does not harvest, sell, or broker your personal data.
- Zero Player does not silently send your data to unrelated third-party services.
- Optional network features send only the data needed to provide those features.
- If data leaves your device, it is because you used a specific online feature or integration that requires that transfer.
- Android cloud backup and device-transfer rules explicitly exclude app tokens, DataStore preferences, SharedPreferences, streaming/download caches, and queue files (`app/src/main/res/xml/backup_rules.xml`).
- The app also includes a user-triggered manual backup export feature.
- The current Android build configuration does not include mobile advertising SDKs, third-party analytics SDKs, or automatic crash-reporting SDKs.
- The current Android manifest does not request location, contacts, camera, calendar, SMS, or call log permissions. Microphone permission (`RECORD_AUDIO`) is declared strictly for optional hands-free Car Mode voice commands (`"Sentra"` wake-word), using Android's `SpeechRecognizer` (preferring on-device recognition when available); audio is never recorded or uploaded to Zero Player servers.

## Data the App May Store on Your Device

The app stores data locally to provide playback, library, search, lyrics, offline downloads, and customization features.

| Category | Examples visible in the codebase | Why it is stored |
| --- | --- | --- |
| Library and playback data | Song, artist, album, playlist, like state, download state, total play time, audio format metadata, offline FLAC/local audio index | Library management, playback, and offline downloads |
| Search and lyrics data | Search queries, cached discovery feeds, cached lyrics, synced translations, and romanization maps | Search history, offline search, offline lyrics, and phonetic displays |
| Listening history data | Playback event records with song ID, timestamp, and play time | Recently played, personalized shelves, and playback history |
| App settings | Language, country, UI settings, Pure Audio / Hi-Res / DSP / Auto-EQ / Car Mode settings, proxy settings, cache settings, history pause toggles | Personalization and feature configuration |
| Optional account and session data | YouTube account name, email, channel handle, visitor data, data sync ID, cookie, PO token values | Signed-in YouTube and YouTube Music functionality |
| Optional third-party integration data | Spotify session/OAuth credentials, Qobuz user auth token and credentials, optional Gemini / OpenRouter Free API keys encrypted in Android Keystore (AES-256-GCM) | External integrations you explicitly choose to enable |
| Cached files | Streaming cache, download cache, resolved stream URLs, and album artwork | Faster playback, offline use, and feature performance |

## Data the App May Send Off Your Device

Zero Player does not silently forward your data to unrelated services. It only contacts external services when you use online features, and the exact payload depends on the feature you use and how you configure it.

| Service or feature | Data that may be sent | When it happens |
| --- | --- | --- |
| YouTube or YouTube Music | Search terms, media playback requests, library or playlist requests, and signed-in session values such as visitor data, sync identifiers, cookies, or token values | When you browse, stream, download Opus/AAC, sync, or sign in |
| Qobuz / Community Lossless (Monochrome) | Track metadata search queries, playback/download stream requests, optional Monochrome session verification (`api.jukebox.work` / `/v2/report` stream-issue reports), and user-provided Qobuz credentials/tokens or configured relay URLs | When lossless FLAC streaming or downloading is active |
| Spotify | Library sync requests, playlist/track matching queries, and OAuth/session tokens | When Spotify catalog browsing or playlist sync/conversion is used |
| Lyrics providers (LRCLIB, Unison, YouLyPlus) | Song title, artist name, duration, and album metadata | When lyrics lookup or synchronization is requested |
| Google Translate (standard lyrics translation) | Lyrics text and target language code | When standard (non-AI) lyrics translation is requested |
| Google Gemini / OpenRouter Free (optional AI) | Lyrics lines or track metadata and your user-provided API key over HTTPS | Only when you configure a Gemini or OpenRouter Free key and trigger AI lyrics translation or playlist/mix features |
| AutoEQ (bundled offline catalog) | No network requests required for built-in profiles (8,850+ headphone measurements bundled locally; optional user `.txt` import stays on device) | Only when you explicitly apply or import an AutoEQ profile |
| Android Speech Recognition (optional Car Mode) | Voice command audio processed by Android's `SpeechRecognizer` (on-device when available, or your configured system speech service) | Only while Car Mode hands-free voice listening or Google Voice is explicitly active |
| Japanese dictionary (Maven Central, `repo1.maven.org`) | A plain file download; no account, lyric or track data is sent | The first time Japanese lyrics are romanized (never in low data mode) |
| GitHub releases | Update-check requests and cached release metadata | When the app checks for new versions |

## Android Permissions

The app declares the following Android permissions in `app/src/main/AndroidManifest.xml`:

| Permission | Why the app requests it |
| --- | --- |
| `INTERNET` | Connect to YouTube Music, Qobuz / Community Lossless, Spotify, lyrics providers, Gemini / OpenRouter Free (optional), and GitHub Releases update endpoints |
| `REQUEST_INSTALL_PACKAGES` | Install user-confirmed Zero Player APK updates downloaded directly from GitHub Releases inside the app via `PackageInstaller` |
| `POST_NOTIFICATIONS` | Show playback controls and download progress notifications |
| `ACCESS_NETWORK_STATE` | Detect connectivity and adapt offline fallback/caching behavior |
| `ACCESS_LOCAL_NETWORK` | Support user-configured local-network proxy on Android 17+ |
| `READ_MEDIA_AUDIO` | Read local audio files on Android 13+ |
| `READ_EXTERNAL_STORAGE` (maxSdkVersion 32) / `WRITE_EXTERNAL_STORAGE` (maxSdkVersion 28) | Support local audio access and legacy download directories on older Android versions |
| `MODIFY_AUDIO_SETTINGS` | Configure audio routing, equalizer, and audio session settings |
| `BLUETOOTH` (maxSdkVersion 30), `BLUETOOTH_CONNECT` | Detect Bluetooth audio devices and handle playback controls, Auto-EQ, and Car Mode profiles |
| `RECORD_AUDIO` | Optional hands-free Car Mode voice wake-word (`"Sentra"`) via Android `SpeechRecognizer` (never recorded or uploaded to Zero Player servers) |
| `RECEIVE_BOOT_COMPLETED` | Restore scheduled/playback-related app state after device restart |
| `WAKE_LOCK` | Keep CPU awake during active audio playback (non-reference-counted, bounded timeout, released on pause/stop) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_DATA_SYNC` | Support background audio playback and active FLAC/YouTube download jobs |
| `VIBRATE` | Haptic feedback on supported UI and Car Mode interactions |

## Backups, Device Transfer, and Local Retention

Zero Player configures `app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml` to exclude sensitive preferences and transient caches from Android automatic backup:

- Excluded: `datastore/settings.preferences_pb`, all `sharedpref`, `queue.bin`, `queue_v2.json`, `./exoplayer`, `./download`, and `exoplayer_internal.db`.
- Manual backup export creates a user-managed archive only upon explicit user action.
- The optional weekly automatic backup is off by default. When you turn it on and choose a folder, it writes an unencrypted copy of your library and settings there, without accounts or tokens, and keeps the 4 latest copies.

Unless removed, app data remains on your device until:
- you clear app storage in system settings,
- you uninstall the application,
- you manually delete items from within the library, or
- you restore/overwrite state manually.

## Security Notes and Limitations

- **Network Security (`app/src/main/res/xml/network_security_config.xml`):** Cleartext HTTP is disabled globally (`<base-config cleartextTrafficPermitted="false">`) across all external connections. Cleartext is permitted exclusively for local loopback addresses (`localhost` and `127.0.0.1`).
- **Credential Encryption:** Optional Gemini and OpenRouter Free API keys are encrypted at rest with AES-256-GCM backed by Android Keystore.
- **Audio Capture:** The manifest allows playback capture under standard Android system rules (e.g., system equalizers, accessibility capture, or authorized screen recording).
- **Local Database:** The local Room library database is stored inside Android's protected app-internal sandbox directory.

## Project Contact

For questions or corrections, use the project repository and issue tracker:
- Repository: [https://github.com/zeromage94-del/ZERO-PLAYER-APK](https://github.com/zeromage94-del/ZERO-PLAYER-APK)
- Issues: [https://github.com/zeromage94-del/ZERO-PLAYER-APK/issues](https://github.com/zeromage94-del/ZERO-PLAYER-APK/issues)

## Technical Appendix

| Topic | What the code shows | Main files |
| --- | --- | --- |
| Permissions, network security, and backup exclusions | Manifest declares playback, storage, Bluetooth, foreground service, in-app update (`REQUEST_INSTALL_PACKAGES`), local-network proxy (`ACCESS_LOCAL_NETWORK`), and optional Car Mode voice (`RECORD_AUDIO`) permissions. Network security enforces HTTPS globally (loopback-only cleartext); backup rules exclude DataStore preferences, SharedPreferences, queue files, and caches. | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml`, `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml` |
| Local database contents | Current Room schema (version 43) stores songs, artists, albums, playlists, search history, lyrics, cached translations, Spotify matches, format metadata, and playback history. | `database/schemas/re.muwmix.yuma.db.InternalDatabase/43.json` |
| Settings and credentials stored locally | DataStore preferences and Android Keystore-backed credentials for optional Gemini, OpenRouter Free, Qobuz, Spotify, and YouTube Music sessions. | `app/src/main/kotlin/re/muwmix/yuma/constants/PreferenceKeys.kt`, `app/src/main/kotlin/re/muwmix/yuma/ai/OpenRouterCredentialStore.kt` |
| Streaming and FLAC downloads | Media3 ExoPlayer with FFmpeg 24-bit software FLAC decoding, `PrecisionSink`, multi-source resolving (Qobuz / Community Lossless FLAC + YouTube Music Opus/AAC), and Scoped Storage / MediaStore downloads. | `app/src/main/kotlin/re/muwmix/yuma/playback/`, `app/src/main/kotlin/re/muwmix/yuma/download/`, `flaccore/` |
| Spotify Integration | Catalog browsing, library synchronization, and playlist conversion to FLAC or YouTube Music. | `spotifycore/`, `app/src/main/kotlin/re/muwmix/yuma/spotify/` |
| Manual backup export | Backs up local Room database and settings into a single user-managed archive on demand. | `app/src/main/kotlin/re/muwmix/yuma/storage/BackupRestoreViewModel.kt` |
| Weekly automatic backup | Optional copy of the local Room database and settings in a user-chosen folder; account data is never included. | `app/src/main/kotlin/re/muwmix/yuma/storage/AutoBackup.kt` |
