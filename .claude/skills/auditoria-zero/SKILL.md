---
name: auditoria-zero
description: Executa uma fase especifica (FASE 1 a FASE 5) da auditoria completa 100% do Zero Player com testes, build e commit isolado.
disable-model-invocation: true
---

# Skill — Correcao por Fases do Zero Player

Fase solicitada pelo usuario: **$ARGUMENTS**

## Preparo obrigatorio antes de editar qualquer arquivo
1. Verifique o estado Git (`git status`, `git branch --show-current`, `git log -n 5 --oneline`).
   - Se for **FASE 1**, crie e mude para a branch `fix/auditoria-completa-v2` (ou use-a se ja existir).
   - Se for **FASE 2, 3, 4 ou 5**, confirme que esta na branch `fix/auditoria-completa-v2` com as fases anteriores ja commitadas.
2. Leia integralmente `AUDITORIA_COMPLETA_100_ZERO_PLAYER.md` na raiz do repositorio.
3. Execute **EXCLUSIVAMENTE A FASE SOLICITADA** (`$ARGUMENTS`). **NAO inicie a proxima fase** e **NAO faca `git push`**.

---

## Regras especificas por fase

### FASE 1
- Escopo: `P0-1`, `P0-7`, `P1-17`, `P1-18`, `P0-3`, `P0-10`, `P0-4`.
- Antes de remover `RECORD_AUDIO`, faca grep global para confirmar se `android.media.audiofx.Visualizer` e usado e documente.
- Crie/atualize testes unitarios para migracoes Room (`v37->41` e `v39->41` com FTS4) e persistencia JSON da fila (`queue_v2.json` + fallback seguro de `queue.bin` corrompido).
- Rode o portao rapido ate ficar 100% verde: `./gradlew :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug` (no Windows/PowerShell: `$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat ...`). NAO rode `testDebugUnitTest`/`assembleDebug` da raiz nas Fases 1 a 4: o `assembleDebug` compila 20 variantes e estoura memoria no KSP, e o `testDebugUnitTest` da raiz nao roda os testes do `:app`. Build Release completo fica so na FASE 5.
- Faca 1 commit limpo: `fix(phase1): fix integrations routes, room fts4 migration, json queue, manifest and permissions`.

### FASE 2
- Escopo: `P0-2`, `P0-5`, `P0-6`, `P0-9`, `P1-1`, `P1-6`, `P1-7`, `P1-15`, `P1-19`, `P2-10`, `P2-17`.
- O seletor de download de playlist deve exibir **SEMPRE** as 3 opcoes funcionais (**FLAC Qobuz**, **MP3 320 Qobuz** e **YouTube Music Opus/AAC**), tanto para playlists do Spotify quanto do YouTube Music.
- Gravacao padrao no Android 10-15+ deve funcionar sem SAF via `MediaStore` (`Music/ZeroPlayer/...`), mantendo leitura legada de `Music/YumaPlayer`.
- Em `tryParallelRangeDownload`, exigir estritamente `HTTP 206` + `Content-Range` em segmentos `idx > 0` (nunca aceitar `HTTP 200` no modo paralelo). Downloads em lote devem respeitar o `AggregatorRateLimiter` (`bypassRateLimit = false`).
- Crie testes unitarios para: 3 opcoes sempre visiveis no seletor, parsing/rotacao de multiplos Qobuz App Secrets, validacao `HTTP 206` e `SafDirectoryManager`.
- Rode o portao rapido ate ficar 100% verde: `./gradlew :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug` (no Windows/PowerShell: `$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat ...`). NAO rode `testDebugUnitTest`/`assembleDebug` da raiz nas Fases 1 a 4: o `assembleDebug` compila 20 variantes e estoura memoria no KSP, e o `testDebugUnitTest` da raiz nao roda os testes do `:app`. Build Release completo fica so na FASE 5.
- Faca 1 commit limpo: `fix(phase2): restore downloads, saf/mediastore, youtube opus and unified playlist flac conversion`.

### FASE 3
- Escopo: `P0-8`, `P1-5`, `P1-9`, `P1-10`, `P1-13`, `P1-14`, `P2-9`, `P2-11`, `P2-12`, `P2-13`, `P3-1`, `P3-4`.
- **Decoder FLAC (`P0-8`):** NAO invente artefato Maven inexistente para `media3-decoder-flac`. Primeiro verifique se ja existe JNI/CMake ou decoder FFmpeg/FLAC no repo; caso contrario, integre uma extensao real pre-compilada compativel com a versao do Media3 do projeto (ex.: `org.jellyfin.media3:media3-ffmpeg-decoder` ou `nextlib-media3ext`, ou compile libFLAC via CMake) e valide compilando.
- Verifique se `libyumapass.so` (`PassNative`) realmente existe/compila no APK; se nao existir, documente com transparencia e trate o fallback na UI sem falso sucesso.
- Crie testes unitarios para `PrecisionSink` (24-bit/32-bit, Mono<->Estereo sem crash, sem `tanh` abaixo de `1.0f`) e `UsbDacVolume` (`minDb = -36 dB`).
- Rode o portao rapido ate ficar 100% verde: `./gradlew :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug` (no Windows/PowerShell: `$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat ...`). NAO rode `testDebugUnitTest`/`assembleDebug` da raiz nas Fases 1 a 4: o `assembleDebug` compila 20 variantes e estoura memoria no KSP, e o `testDebugUnitTest` da raiz nao roda os testes do `:app`. Build Release completo fica so na FASE 5.
- Faca 1 commit limpo: `fix(phase3): restore 24-bit flac playback, precision sink, usb dac pass and pure audio`.

### FASE 4
- Escopo: `P1-2`, `P1-3`, `P1-4`, `P1-8`, `P1-11`, `P1-12`, `P1-16`, `P2-1` a `P2-8`, `P2-14` a `P2-21`, `P3-2`, `P3-3`, `P3-5` e **toda a Secao 6 (Codigo Morto)**.
- Apague definitivamente as 8 pastas de modulos orfaos: `tidalsync/`, `lastfm/`, `shazamkit/`, `canvas/`, `addons/`, `lyrics/betterlyrics/`, `lyrics/kugou/`, `lyrics/simpmusic/` (NAO apagar `desktop/`).
- IA exclusivamente **OpenRouter Free**: Keystore AES-GCM com migracao/limpeza de chaves legadas (apenas chaves `sk-or-*` reaproveitadas), botao Remover credencial, teste real, selecao de modelos gratuitos no OpenRouter e traducao JSON resiliente por ID.
- Em `app/build.gradle.kts`: fixar `targetSdk = 35` mantendo `compileSdk` compativel com as versoes atuais do AndroidX/AGP, corrigir `abiFilters` e limpar duplicatas.
- Crie testes unitarios para payload/filtro OpenRouter Free e `SpotifyGqlExecutor` (`Retry-After` + cooldown global).
- Rode o grep de verificacao de referencias mortas da Secao 7 do Markdown e confirme zero sobras.
- Rode o portao rapido ate ficar 100% verde: `./gradlew :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug` (no Windows/PowerShell: `$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat ...`). NAO rode `testDebugUnitTest`/`assembleDebug` da raiz nas Fases 1 a 4: o `assembleDebug` compila 20 variantes e estoura memoria no KSP, e o `testDebugUnitTest` da raiz nao roda os testes do `:app`. Build Release completo fica so na FASE 5.
- Faca 1 commit limpo: `fix(phase4): openrouter-free ai, shaders, spotify 429, flac matcher, gradle cleanup and dead code removal`.

### FASE 5
- Rode `./gradlew testDebugUnitTest` e `./gradlew assembleDebug assembleRelease` (com R8/minify ativo).
- Inspecione o APK Release final (Manifest mesclado, `DebugActivity exported="false"`, ausencia de `FOREGROUND_SERVICE_MICROPHONE`, ABIs em `lib/`, presenca da lib FLAC e `libyumapass.so`).
- Calcule o **SHA-256 real** dos APKs gerados (`Get-FileHash -Algorithm SHA256` ou `sha256sum`).
- Se houver dispositivo/emulador via `adb`, instale e rode os testes reais do checklist da Fase 5 capturando logcat; se nao houver aparelho ou credenciais (Qobuz/OpenRouter/Spotify), declare honestamente em **Nao executados / Pendencias externas** (nunca simule).
- Entregue o Relatorio Final Completo com: arquivos modificados/removidos, compilacao, tabela de testes (**Aprovados / Reprovados / Nao executados / Pendencias externas**), caminho do APK, **SHA-256**, branch e hashes dos commits.