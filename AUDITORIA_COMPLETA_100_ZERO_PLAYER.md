# AUDITORIA COMPLETA 100% — ZERO PLAYER (`v2.0.0` / `versionCode 29`)

- **Aplicativo:** Zero Player (`applicationId`: `com.zeromage.zeroplayer`, namespace interno: `moe.rukamori.archivetune`)
- **Commit auditado:** `HEAD 7df2ea9` (repositório `https://github.com/zeromage94-del/ZERO-PLAYER-APK`)
- **Escopo:** Auditoria consolidada **100%** (Lote 1 + Lote 2 + Manifest + Banco Room + Pipeline Audiófilo/DAC + Downloads Qobuz/YouTube + Spotify/YouTube Playlists + UI/Shaders + IA OpenAI + Código Morto)
- **Missão do Produto (Invariantes Obrigatórias):**
  1. **Downloads reais em FLAC** via conta/token Qobuz do próprio usuário (nunca contornando DRM/autenticação).
  2. **Conversão de playlists do Spotify e do YouTube Music para FLAC (via Qobuz)** e MP3 320 kbps, **mantendo sempre visível e funcional a opção de download pelo YouTube Music em Opus/AAC**.
  3. **Player audiófilo de alta fidelidade para FLAC** (decodificação FLAC 24-bit/Hi-Res nativa, USB DAC / Bit-Perfect / Direct USB, Áudio Puro sem alterar amostras nem aplicar normalização ou dithering destrutivo quando desligado).
  4. **App enxuto:** remoção definitiva de integrações mortas (MusicParty/Together, Discord, Last.fm, ListenBrainz, Tidal, Shazam, Canvas, Addons, Stage, AOD) e manutenção **exclusiva da IA OpenAI** (tradução de letras + criação de mixes/remixes inteligentes de playlists).

---

## 1. SUMÁRIO EXECUTIVO & HISTÓRICO DE REGRESSÕES GIT

### 1.1 Regressões Confirmadas no Histórico Git
| Commit | O que quebrou | Impacto |
| :--- | :--- | :--- |
| `d966fd7` | Reescreveu `IntegrationScreen.kt` com rotas inexistentes (`settings/ai` e `settings/service_hub`); subiu `WORK_MANAGER_CONCURRENCY` de 4→6; introduziu `tryParallelRangeDownload` (4×6 = 24 conexões simultâneas) aceitando `HTTP 200` em segmentos parciais. | **Crash imediato** na aba Integrações; tempestade de conexões/banimento Qobuz; **corrupção silenciosa de FLAC**. |
| `b3d4d72` | Removeu 28.024 linhas e 8 módulos do `settings.gradle.kts`, mas deixou pastas mortas no Git, chaves em `PreferenceKeys.kt`, `StageAudioProcessor`, permissão `RECORD_AUDIO` + `FOREGROUND_SERVICE_MICROPHONE`, `unison.betterlyrics.org` e textos de Discord/Last.fm/ListenBrainz. | Bloat de código morto, permissões invasivas órfãs, atraso de 15s em tradução e inconsistências de UI. |
| `cabda99` | Adicionou `FlacFailureReason` (`STORAGE_UNAVAILABLE`) deixando `detail = null` e omitindo `FlacFailureReason` em `finalizeDownloadedFile`. | Erros de download opacos e difíceis de diagnosticar. |
| `bd10af2` | Ocultou `PlaylistDownloadFormat.YOUTUBE` no `PlaylistDownloadFormatDialog` quando `canDownloadQobuz == true` (`YouTube só sem Qobuz`). | Usuário com Qobuz ativo perdeu a capacidade de baixar playlists pelo YouTube Music (Opus/AAC). |

### 1.2 Mapa Quantitativo de Achados Consolidados (Lote 1 + Lote 2)
- **P0 — Críticos / Bloqueadores (10 achados):** `P0-1` a `P0-10` (crashes imediatos, perda/corrupção do banco Room v39→40, corrupção de FLAC, destruição de áudio 24-bit→16-bit, race condition de INSERT antes de worker, `queue.bin` quebrado por R8, risco de banimento Qobuz, vulnerabilidade `DebugActivity exported=true`).
- **P1 — Severos / Core do Produto (19 achados):** `P1-1` a `P1-19` (YouTube Opus ocultado, playlists YouTube sem conversão FLAC, prefetch vazando GBs no `downloadCache`, crash `SincResampler` Mono↔Estéreo, crash `HARDWARE` bitmap e `RuntimeShader` no perfil, shader `AdrenoVK` + 30 recomposições/s, `USB_DAC` exibido como alto-falante, DAC volume rejeitando `minDb > -40`, `SpotifyLoginSheet` apagando cookies do YouTube, entidades Room lançando coroutines sem handler, `Song.format` sempre `null`, OpenAI API quebrada em `o1/o3/gpt-5*`).
- **P2 — Médios / Estabilidade & Qualidade (21 achados):** `P2-1` a `P2-21`.
- **P3 — Polimento / Higiene Arquitetural (5 achados):** `P3-1` a `P3-5`.
- **Total consolidado:** **55 achados técnicos verificados com arquivo, linha, causa raiz e correção exata** + **Inventário 100% de Código Morto**.

---

## 2. ACHADOS P0 — CRÍTICOS / BLOQUEADORES (CORRIGIR PRIMEIRO)

### [P0-1] Crash imediato ao tocar em IA ou Central de Serviços na aba Integrações *(Lote 1)*
- **Arquivos/Linhas:** `app/.../ui/screens/settings/IntegrationScreen.kt:62, 71` vs `NavigationSettingsRoutes.kt:115, 124`.
- **Causa raiz:** `IntegrationScreen` navega para `"settings/ai"` e `"settings/service_hub"`, mas o NavGraph registra `"settings/ai_integration"` e `"settings/services"`. Lança `IllegalArgumentException: Navigation destination that matches request cannot be found`.
- **Correção exata:**
  1. Criar constantes únicas (ex. `SettingsRoutes.AI_INTEGRATION = "settings/ai_integration"` e `SettingsRoutes.SERVICES = "settings/services"`) e usar em ambos os arquivos.
  2. Auditar todas as chamadas `navController.navigate(...)` do app inteiro (`AccountSettings.kt:155-158`, `AudioLabScreen.kt:161-162, 456, 479, 580, 598, 615`) garantindo 100% de correspondência com o NavGraph (em especial `"settings/spotify/transfer"`, `"settings/hidden_playlists"`, `"account"`).

### [P0-2] Downloads FLAC falhando (`STORAGE_UNAVAILABLE`), tempestade de notificações e corrupção silenciosa de FLAC *(Lote 1)*
- **Arquivos/Linhas:**
  - `AudioQualitySourcesScreen.kt:80`, `PlayerSettings.kt:162`
  - `SafDirectoryManager.kt:64-73, 80`
  - `FlacDownloadWorker.kt:65, 124, 189, 195, 207, 220, 241, 387, 403, 424, 430, 553`
  - `App.kt` (`WORK_MANAGER_CONCURRENCY`)
- **Causa raiz:**
  1. `DownloadLocationUriKey` é salvo **antes** de `takePersistableUriPermission` confirmar sucesso.
  2. `SafDirectoryManager` não limpa URI revogada quando `canWrite() == false`, usa `DocumentFile.fromTreeUri` em URI de subpasta no cache, e é instanciado por worker gerando corrida entre múltiplos workers no SAF.
  3. Fallback local (`FlacDownloadWorker.kt:195`) escreve via `File(DIRECTORY_MUSIC/YumaPlayer)` direto sem Scoped Storage / `MediaStore` (falha com `EACCES` no Android 10–15+) e sem validar `mkdirs()`.
  4. `setForeground(ForegroundInfo(title.hashCode(), ...))` é chamado **antes** de validar storage, sem fail-fast, disparando até 231 updates/s que estouram o rate limit do `NotificationManager` (`5.0/s`). Além disso, `detail = null` na linha 189 e `finalizeDownloadedFile:387,424,430` retornam `Result.failure()` sem `FlacFailureReason`.
  5. `tryParallelRangeDownload` (`FlacDownloadWorker.kt:553`) aceita `HTTP_OK (200)` para segmentos `idx > 0`, gravando o início do arquivo no meio do FLAC → **corrupção silenciosa**. Com 6 workers × 4 segmentos = 24 conexões simultâneas.
  6. `database().update(...)` nas linhas 207, 220, 241, 403 atualiza 0 linhas quando a faixa transitória ainda não existe no Room.
- **Correção exata:**
  1. Só persistir `DownloadLocationUriKey` **após** `takePersistableUriPermission(...)` + validação `DocumentFile.fromTreeUri(context, uri)?.canWrite() == true`. Se `canWrite() == false`, invalidar URI e notificar usuário.
  2. Tornar `SafDirectoryManager` `@Singleton` com `Mutex` por árvore/pasta e usar `DocumentFile.fromSingleUri`/referência correta no cache (nunca `fromTreeUri` em subpasta).
  3. Implementar escrita via **`MediaStore.Audio.Media.EXTERNAL_CONTENT_URI`** (`RELATIVE_PATH = Environment.DIRECTORY_MUSIC + "/ZeroPlayer/..."`, `IS_PENDING = 1` → gravar → `IS_PENDING = 0`) no Android 10+ (API 29+) quando não houver SAF configurado; manter `File` apenas para API <= 28 com checagem de `mkdirs()`.
  4. Validar storage **antes** de chamar `setForeground(...)`, usar **ID de notificação agregado fixo** (ex. `FLAC_DOWNLOAD_NOTIFICATION_ID`) com throttle mínimo de `>= 500 ms` por atualização, e preencher sempre `FlacFailureReason` + `detail` em todas as saídas de falha.
  5. Reduzir `WORK_MANAGER_CONCURRENCY` de `6` para `3..4`, e em `tryParallelRangeDownload`: **EXIGIR rigorosamente `HTTP 206 Partial Content`** e validar `Content-Range` correspondente para todo segmento `idx > 0` (em `HTTP 200`, abortar modo paralelo e baixar linearmente em conexão única); limitar a no máximo 2 segmentos ou desativar range paralelo para evitar 24 conexões simultâneas no Qobuz.
  6. Garantir `upsert` do `SongEntity` (em vez de `update` em linha inexistente) ao marcar `dateDownload`.

### [P0-3] Persistência da fila quebrada pelo R8 (`InvalidClassException: zv6` em `queue.bin`) *(Lote 1 + confirmado no Lote 2 em `database/.../MediaMetadata.kt`)*
- **Arquivos/Linhas:** `app/proguard-rules.pro:105-109`, `database/src/main/kotlin/moe/rukamori/archivetune/models/MediaMetadata.kt:20-59`, persistência de `PersistQueue` (`queue.bin`).
- **Causa raiz:** `proguard-rules.pro` mantém `PersistQueue`, mas não mantém `moe.rukamori.archivetune.models.MediaMetadata**` (que implementa `java.io.Serializable` no módulo `:database`). Em build Release (R8), `MediaMetadata` é ofuscada para `zv6`, quebrando a desserialização entre compilações.
- **Correção exata:**
  1. Substituir `ObjectInputStream`/`ObjectOutputStream` (`queue.bin`) por JSON versionado (`queue_v2.json` via `kotlinx.serialization`, escrita atômica `.tmp` + `renameTo`).
  2. Na inicialização, se `queue_v2.json` não existir, tentar ler `queue.bin` legado dentro de `runCatching` (e apagá-lo se corrompido/incompatível).
  3. Adicionar regra defensiva em `app/proguard-rules.pro`: `-keep class moe.rukamori.archivetune.models.MediaMetadata** { *; }`.

### [P0-4] Fluxo de permissões ausente/quebrado na inicialização (Android 10–15+) *(Lote 1)*
- **Arquivos/Linhas:** `PermissionsPage`, `OnboardingRepository.kt:39`, `SettingsScreen.kt:80-90`.
- **Causa raiz:** `PermissionsPage` só roda quando `OnboardingCompletedKey == false`, permite pular tudo, não encaminha recusa permanente para `ACTION_APPLICATION_DETAILS_SETTINGS`, ainda solicita `RECORD_AUDIO` (para o Shazam deletado), não integra escolha de pasta SAF/MediaStore e `SettingsScreen` não reavalia permissões em `ON_RESUME`.
- **Correção exata:**
  1. Remover `RECORD_AUDIO` do `OnboardingRepository` e do fluxo de permissões.
  2. Garantir checklist claro de permissões reais do app: `POST_NOTIFICATIONS` (API 33+), `READ_MEDIA_AUDIO` (API 33+) / `READ_EXTERNAL_STORAGE` (API <= 32), `BLUETOOTH_CONNECT` (API 31+, opcional para codec Bluetooth), além de escolha opcional de pasta SAF (com MediaStore como padrão funcional imediato).
  3. Tratar negação permanente (`!shouldShowRequestPermissionRationale`) abrindo `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`.
  4. Observar `Lifecycle.Event.ON_RESUME` em `SettingsScreen` e no diálogo de permissões para atualizar o estado imediatamente ao voltar das Configurações do Android.

### [P0-5] Risco severo de banimento na conta Qobuz por bypass total de rate limit *(Lote 1)*
- **Arquivos/Linhas:** `FlacDownloadWorker.kt`, `QbdlxStreamResolver.kt`, `QbdlxQobuzSource.kt`.
- **Causa raiz:** `FlacDownloadWorker` e `StreamPrefetcher` resolvem URLs via `QbdlxQobuzSource.resolveImmediate(..., bypassRateLimit = true)`, ignorando 100% o `AggregatorRateLimiter` em downloads de playlists de 300+ faixas (disparando rajadas de requisições ao Qobuz).
- **Correção exata:**
  1. Criar/expor `resolveForDownload(..., bypassRateLimit = false)` (e usar `bypassRateLimit = false` também em `StreamPrefetcher`).
  2. Reservar `bypassRateLimit = true` exclusivamente para clique interativo imediato do usuário tocando uma faixa.
  3. Respeitar `Retry-After` e aplicar backoff exponencial com jitter em respostas HTTP 429/503 do Qobuz.

### [P0-6] Corrupção de múltiplos Qobuz App Secrets + falha na rotação de secrets *(Lote 1)*
- **Arquivos/Linhas:** `PlayerLosslessSection.kt:66`, `QbdlxApiClient.kt:157`, campo `var appId` sem `@Volatile`.
- **Causa raiz:** `filterNot(Char::isWhitespace)` funde múltiplos secrets separados por espaço/quebra de linha em uma string única inválida; `body.take(120)` trunca mensagens de erro podendo cortar `"request_sig"` e impedir a rotação para o próximo secret; `appId` mutável sem `@Volatile` tem visibilidade insegura entre threads.
- **Correção exata:**
  1. Separar secrets por `,` / `\n` / `;` / espaço (`split(Regex("[\\s,;]+")).map(String::trim).filter(String::isNotEmpty)`), armazenando com separador explícito `,`.
  2. Não truncar o corpo antes de checar `"request_sig"` / `"invalid signature"` (usar `body.take(1024)` apenas para log, checando o corpo completo ou >= 512 chars para decisão de rotação).
  3. Marcar `appId` e estado de secret ativo com `@Volatile` ou `AtomicReference`.

### [P0-7] Migração Room `v39 → v40` sobrescrita por `UniversalMigration` + `SchemaTools` incompatível com FTS4 (`song_fts`) → Perda/Corrupção de Banco *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `database/src/main/kotlin/moe/rukamori/archivetune/db/MusicDatabase.kt:288-303, 379-482, 661-682`.
- **Causa raiz:**
  1. Em `MusicDatabase.kt:289-292`, `universalMigrations` gera `UniversalMigration(from, 40)` filtrando apenas `it !in 33..35 && it != 38` — **NÃO exclui `39`**!
  2. Em `MusicDatabase.kt:295-303`, `*universalMigrations` é passado **DEPOIS** de `MIGRATION_39_40`. No `MigrationContainer` do Room, a segunda migração com o mesmo `(39, 40)` **sobrescreve** a primeira → **`MIGRATION_39_40` NUNCA É EXECUTADA**!
  3. Quando `UniversalMigration(39, 40)` (ou de qualquer versão `< 40`) roda `SchemaTools.reconcileDatabase`, `IGNORED_TABLES` (linha 379) não ignora as shadow tables do FTS4 (`song_fts_content`, `song_fts_segments`, `song_fts_segdir`, `song_fts_docsize`, `song_fts_stat`). `SchemaTools` cria `CREATE VIRTUAL TABLE song_fts` (que cria automaticamente as shadow tables) e logo depois tenta criar `song_fts_segments` novamente → `SQLiteException: table song_fts_segments already exists` → ativa `fallbackToDestructiveMigration()` → **apaga playlists, histórico, curtidas e matches do usuário!**
  4. Mesmo quando não crasha, `SchemaTools` nunca executa `INSERT INTO song_fts(song_fts) VALUES('rebuild')`, deixando a busca FTS vazia.
- **Correção exata:**
  1. Atualizar filtro na linha 290 para `.filter { it !in 33..35 && it != 38 && it != 39 }` (e idealmente adicionar `MIGRATION_36_37`, `MIGRATION_37_38` explícitas).
  2. Em `SchemaTools`:
     - Ignorar shadow tables FTS (`table.name.startsWith("song_fts_")` ou detectar qualquer tabela cujo `sql` comece com `CREATE VIRTUAL TABLE` e ignorar `<name>_content`, `<name>_segments`, `<name>_segdir`, `<name>_docsize`, `<name>_stat`).
     - Para tabelas virtuais (`sql.contains("VIRTUAL TABLE", ignoreCase = true)`), fazer `DROP TABLE IF EXISTS <name>` + `db.execSQL(table.sql!!)` + após criar triggers, executar `db.execSQL("INSERT INTO \`song_fts\`(\`song_fts\`) VALUES('rebuild')")`.
  3. Remover `fallbackToDestructiveMigration()` em produção ou só acioná-lo após backup de emergência do arquivo `song.db`, e atualizar `PlaylistSourceMigrationTest.kt` para testar v37→40 e v39→40.

### [P0-8] Pipeline audiófilo capado: `PrecisionSink` rebaixa 100% dos FLACs 24-bit/32-bit para 16-bit + Bit-Perfect/Direct USB quebrados na Samsung por falta de decoder FLAC nativo *(NOVO — Lote 2)*
- **Arquivos/Linhas:**
  - `app/.../playback/audio/PrecisionSink.kt:79-97, 119`
  - `app/.../playback/engine/PlayerEngineHolder.kt:234, 268-334`
  - `app/.../playback/audio/pass/AudioPass.kt:110-128`
  - `app/.../ui/screens/audiolab/AudioPassScreen.kt:152`
- **Causa raiz:**
  1. Em `PrecisionSink.kt:81-91`:
     ```kotlin
     val hiRes = workable && Util.isEncodingHighResolutionPcm(encoding)
     val reworked = nextResampler != null || hiRes
     val nextEncoding = when {
         !reworked -> encoding
         else -> C.ENCODING_PCM_16BIT
     }
     ```
     `configuredAllowed` (`outputs.floatAllowed`) é lido na linha 75 mas **nunca usado**! Todo áudio 24-bit/32-bit FLAC cai em `reworked = true` e é forçado para **`C.ENCODING_PCM_16BIT`** (incluindo antes de `outputs.prepareMixer(...)` no modo `SONG_RATE` com USB DAC!). Assim, o toggle **"Saída Hi-Res / 32-bit" (`HiResOutputKey`)** é 100% placebo.
  2. Em `PlayerEngineHolder.kt:268-334`, `buildAudioRenderers` sobrescreve o factory e adiciona **apenas `MediaCodecAudioRenderer`** (nunca chama `super` nem inclui decoder FLAC nativo).
  3. Em dispositivos **Samsung**, `AudioPass.wantsFloat` (linha 112) retorna `false` (`!isSamsungVendorFloatQuirk()`). Logo o MediaCodec decodifica FLAC 24-bit como 16-bit integer PCM, e `AudioPass.skipFor` (linha 128) encontra `format.pcmEncoding == ENCODING_PCM_16BIT && bits > 16` → retorna **`Skip.Decoded16`**, **impedindo Bit-Perfect, Direct USB e Exclusive USB para TODO FLAC 24-bit em aparelhos Samsung!**
- **Correção exata:**
  1. **Integrar decoder FLAC software/nativo** (`androidx.media3:media3-decoder-flac` / `LibflacAudioRenderer` ou FFmpeg FLAC renderer) registrado **ANTES** de `MediaCodecAudioRenderer` em `PlayerEngineHolder.buildAudioRenderers(...)` (com `extensionRendererMode = EXTENSION_RENDERER_MODE_PREFER` para `audio/flac`). O decoder libFLAC entrega `ENCODING_PCM_24BIT` / `ENCODING_PCM_32BIT` bit-exato em 100% dos dispositivos (inclusive Samsung), eliminando `Skip.Decoded16` e imune ao bug `c2.sec.*`!
  2. **Corrigir `PrecisionSink.kt` e `DefaultAudioSink`:**
     - Como `PrecisionSink.getFormatSupport` já retorna `SINK_FORMAT_SUPPORTED_WITH_TRANSCODING` para `ENCODING_PCM_FLOAT`, `MediaCodecAudioRenderer` já **não** pede `KEY_PCM_ENCODING=FLOAT` aos decoders Samsung.
     - Ligar `outputs.floatAllowed` de verdade à preferência `HiResOutputKey` (corrigindo também [P2-11] do Lote 1).
     - Quando **não há resampling** e o áudio é `ENCODING_PCM_24BIT` ou `ENCODING_PCM_32BIT`:
       - Se o `delegate` (`DefaultAudioSink` / Android 12+ USB DAC / Wired Hi-Res) suportar `encoding` diretamente (ou `outputs.passthrough` em `SONG_RATE`), **passar 24-bit/32-bit sem rebaixar para 16-bit!**
       - Se `outputs.floatAllowed == true` e `DefaultAudioSink` for construído com `.setEnableFloatOutput(true)` (quando os `AudioProcessor`s ativos suportarem float ou em Áudio Puro sem DSP 16-bit), enviar `ENCODING_PCM_FLOAT` (24-bit exato na mantissa IEEE-754) em vez de truncar para 16-bit.
       - Só ditherar para `ENCODING_PCM_16BIT` quando realmente for necessário (saída 16-bit ou DSP que só opere em 16-bit).

### [P0-9] Race condition no download de playlists Spotify: `database.transaction` fire-and-forget antes do Worker + paralelismo ilimitado *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `app/.../ui/screens/playlist/spotify/SpotifyPlaylistDownload.kt:97-170`, `database/.../db/MusicDatabase.kt:129-135`.
- **Causa raiz:**
  1. `MusicDatabase.transaction { ... }` enfileira o bloco em `transactionExecutor.execute { ... }` e **retorna imediatamente sem esperar o commit**!
  2. `SpotifyPlaylistDownload.kt` chama `database.transaction { insert(metadata) }` nas linhas **129, 141 e 160** e na linha seguinte já chama `getSongByIdBlocking(metadata.id)` (linha 130), `FlacDownloader.downloadFlac(...)` (linha 142) ou `DownloadService.sendAddDownload(...)` (linha 166)! O worker/consulta roda **antes** da linha existir no SQLite → perde ISRC/metadados e `update(dateDownload)` atualiza 0 linhas!
  3. Linha 98 faz `unique.map { track -> async { ... } }.awaitAll()` **sem `Semaphore`**: em playlists de 300–1000 músicas, dispara 300–1000 coroutines simultâneas competindo no mesmo `safManager` (não thread-safe), no Room e na API do YouTube.
- **Correção exata:**
  1. Trocar `database.transaction { insert(metadata) }` por `database.withTransaction { insert(metadata) }` (ou inserir em lotes com `withTransaction` **antes** de disparar `FlacDownloader`/`DownloadService`).
  2. Limitar concorrência de preparação/matching com `Semaphore(if (directQobuz) 8 else 4)`.
  3. No caminho `hasHealthyLocalFile`, fazer insert + update de `dateDownload` atomicamente dentro do mesmo `database.withTransaction`.

### [P0-10] `AndroidManifest.xml`: `DebugActivity` exposta em Release, permissões órfãs (`RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE`) e Storage/FGS incompatíveis com Android 10–15+ *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `app/src/main/AndroidManifest.xml` (`AndroidManifest_FULL.txt:8, 10-12, 16, 44, 177-190, 293-297`).
- **Causa raiz:**
  1. Linha 295: `DebugActivity` tem `android:exported="true"` **sem permissão** em build de Release — qualquer app externo pode abri-la.
  2. Linha 16: `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />` — 100% órfão (nenhum serviço declara `microphone`, bloqueio em auditorias/Play Protect). Linha 8: `RECORD_AUDIO` — órfão do Shazam removido (confirmar via grep se não há `android.media.audiofx.Visualizer` em uso; se não houver, remover).
  3. Storage: sem `MediaStore` no API 29+ (ver [P0-2]) e sem `WRITE_EXTERNAL_STORAGE` com `android:maxSdkVersion="28"` para Android 9.
  4. Linhas 177–190: `SystemForegroundService` e `ExoDownloadService` usam `foregroundServiceType="dataSync"`. Com `targetSdk >= 35` (atualmente 37!), o Android impõe limite rígido de 6h/24h e exige tratamento de `onTimeout()` + cuidados contra `ForegroundServiceStartNotAllowedException`.
- **Correção exata:**
  1. Alterar `DebugActivity` para `android:exported="false"`.
  2. Remover `FOREGROUND_SERVICE_MICROPHONE`; validar via grep e remover `RECORD_AUDIO` se nenhum `android.media.audiofx.Visualizer` estiver em uso.
  3. Adicionar `<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="28" />` e `<uses-feature android:name="android.hardware.usb.host" android:required="false" />`.
  4. Implementar `onTimeout(startId: Int, fgsType: Int)` em `ExoDownloadService` (e baixar `targetSdk` de `37` para `35` estável — ver [P2-7]).

---

## 3. ACHADOS P1 — SEVEROS / NÚCLEO DO PRODUTO

### [P1-1] Opção de download pelo YouTube Music (Opus/AAC) ocultada quando Qobuz está ativo *(Lote 1 + comprovado no Lote 2)*
- **Arquivos/Linhas:** `app/.../ui/screens/playlist/spotify/SpotifyPlaylistDownloadUi.kt:56-60, 104-138` (introduzido no commit `bd10af2`).
- **Causa raiz:** `if (canDownloadQobuz) { ... FLAC + MP3 ... } else { ... YouTube ... }` esconde o card `PlaylistDownloadFormat.YOUTUBE` sempre que há licença Qobuz ativa, e `safeInitial` força `FLAC` sobrescrevendo `YOUTUBE`.
- **Correção exata:**
  1. Mostrar **SEMPRE** as 3 opções no `PlaylistDownloadFormatDialog`:
     - **FLAC (Qobuz Lossless)** (`enabled = canDownloadQobuz`)
     - **MP3 320 kbps (Qobuz)** (`enabled = canDownloadQobuz`)
     - **YouTube Music (Opus/AAC)** (`enabled = true`, **sempre visível e selecionável**, com ou sem Qobuz).
  2. Preservar `initialFormat` quando for `YOUTUBE`, só trocando para `YOUTUBE` automaticamente quando `!canDownloadQobuz && initialFormat != PlaylistDownloadFormat.YOUTUBE`.

### [P1-2] IA não restrita à OpenAI + API Key em texto plano + impossível limpar chave + textos legados *(Lote 1 + confirmado em `LyricsTranslationUseCase.kt`)*
- **Arquivos/Linhas:** `AiIntegrationSettings.kt`, `AiTextService.kt`, `ApiKeyDialog`, `app/.../lyrics/language/LyricsTranslationUseCase.kt:37-61`, `strings.xml:752, 1819, 1915`, `values-pt-rBR/strings.xml:627, 1493, 1589`.
- **Causa raiz:** Ainda expõe 6 provedores (Gemini, Claude, OpenRouter com headers `YumaPlayer`, Custom), salva a chave OpenAI em texto plano no DataStore, `ApiKeyDialog` tem `canSave = field.text.isNotBlank()` (impossível apagar a chave), e strings de descrição de integrações ainda listam `Discord, Last.fm, Libre.fm, ListenBrainz`.
- **Correção exata:**
  1. Restringir `AiIntegrationSettings`, `AiTextService` e `LyricsTranslationUseCase` exclusivamente à **OpenAI** (endpoint `https://api.openai.com/v1`, removendo seletores de Gemini/Claude/OpenRouter/Custom).
  2. Armazenar a API Key OpenAI cifrada via **Android Keystore (`KeyGenParameterSpec` AES-256-GCM)** com migração transparente de chaves já salvas no DataStore (e limpar a chave em texto plano após migrar).
  3. Permitir remover/limpar a API Key no `ApiKeyDialog` (botão "Limpar chave" ou aceitar salvar vazio resetando status).
  4. Atualizar todas as strings (EN + PT-BR) removendo menções a Discord, Last.fm, Libre.fm, ListenBrainz, Tidal, Shazam.

### [P1-3] Spotify HTTP 429 (Rajadas paralelas, `Retry-After` ignorado e sem cooldown global) *(Lote 1)*
- **Arquivos/Linhas:** `SpotifyHomeViewModel.kt:120-125`, `SpotifyGqlExecutor.kt:148-183`.
- **Causa raiz:** `SpotifyHomeViewModel` dispara 5 requisições paralelas (3 REST simultâneas) ignorando TTL do cache; `SpotifyGqlExecutor` descarta o header `Retry-After`, não possui cooldown global compartilhado, não deduplica chamadas in-flight, não limita concorrência com `Semaphore` e não tem teto no backoff de 429.
- **Correção exata:**
  1. Respeitar TTL do cache na Home do Spotify e serializar/limitar via `Semaphore(2)`.
  2. Implementar cooldown global compartilhado (`AtomicLong` `retryAfterEpochMs`) lendo header `Retry-After` (segundos ou HTTP-date) com teto máximo (ex.: 60s), deduplicação in-flight por chave de requisição e jitter no retry.

### [P1-4] `FLAC_PLAYBACK` retornando `NULL` em streaming lossless *(Lote 1)*
- **Arquivos/Linhas:** `FlacPlaybackResolver.kt`, `FlacCoreLosslessStreamResolver.kt`, `TrackQuery.kt`, `QobuzCandidateMatcher.kt`, `QbdlxStreamResolver.kt` (`parseEtspMs`), `FlacLogger.kt`.
- **Causa raiz:** `FlacPlaybackResolver` faz duplo hop DB/Main e só olha `currentMediaItem` + `next`; `FlacCoreLosslessStreamResolver` ignora `albumName` e envia `duration = -1` como `-1000L`; `TrackQuery`/`QobuzCandidateMatcher` não removem sufixos `- Topic`, `VEVO`, `Official Video`, `Official Audio` nem normalizam acentos (Unicode `NFD`); `parseEtspMs` descarta URLs válidas sem query param `etsp=`; `FlacLogger` usa `java.util.logging.Logger` invisível no logcat.
- **Correção exata:**
  1. Resolver metadados diretamente do cache/DB sem hop na Main thread (ver também [P2-9]) e incluir `albumName` + tratar `duration <= 0` como `null` (nunca `-1000L`).
  2. Normalizar queries/candidatos removendo `- Topic`, `VEVO`, `(Official Video/Audio/Lyric Video)`, `[HD/4K]` e aplicando `Normalizer.Form.NFD` (strip diacríticos).
  3. Em `parseEtspMs`: se `etsp=` estiver ausente, aplicar TTL conservador padrão (ex. 10 min) em vez de descartar URL válida.
  4. Trocar `java.util.logging.Logger` por `Timber` em `FlacLogger`.

### [P1-5] `AudioNormalization` ativa mesmo desligada + `AudioLabStore` aplicando DSP antes de `observePureSound()` *(Lote 1 + confirmado em `MusicServicePrefetch.kt:68`)*
- **Arquivos/Linhas:** `PlaybackFormatPersist.kt:165`, `app/.../playback/engine/MusicServicePrefetch.kt:68`, `MusicServicePlayback.kt:175`, `AudioLabStore.kt`.
- **Causa raiz:** Passam `normalizeAudio = true` incondicionalmente, populando `audioNormalizationFactorCache` e alterando ganho mesmo com `AudioNormalizationKey == false`; `AudioLabStore.init` aplica DSP antes de observar o modo Áudio Puro.
- **Correção exata:**
  1. Passar a preferência real `isAudioNormalizationEnabled` em todos os 3 pontos (retornando `1.0f` e não gravando fator atenuado quando desligado).
  2. Em `AudioLabStore`, inicializar com DSP em bypass até carregar o estado real de `PureSound` / preferências do DataStore.

### [P1-6] Playlists, Álbuns e Músicas do YouTube Music sem opção de conversão/download em FLAC (Qobuz) *(Lote 1 + comprovado no Lote 2 em `OnlinePlaylistActions.kt:238-286`)*
- **Arquivos/Linhas:** `PlaylistDownloadCoordinator.kt`, `app/.../ui/screens/playlist/online/OnlinePlaylistActions.kt:238-286`, `YouTubePlaylistMenu`, `YouTubeSongMenu`, `AlbumScreen`.
- **Causa raiz:** `PlaylistDownloadCoordinator` só aceita `SpotifyTrack`; `OnlinePlaylistActions.onDownload` e menus do YouTube só chamam `sendAddMissingDownloads` (`ExoDownloadService` Opus/AAC).
- **Correção exata:**
  1. Generalizar o modelo de entrada de `PlaylistDownloadCoordinator` para um `DownloadTrackSeed(id, title, artists, album, durationSec, isrc, spotifyId, youtubeId, thumbnailUrl)` com adaptadores para `SpotifyTrack`, `SongItem` (YouTube) e `Song` (Room).
  2. Em `OnlinePlaylistScreen`, `LocalPlaylistScreen`, `AlbumScreen` e menus de música/playlist do YouTube: abrir o mesmo `PlaylistDownloadFormatDialog` unificado (**FLAC Qobuz / MP3 320 Qobuz / YouTube Opus**) com painel de progresso ao vivo e suporte a retomada/cancelamento.

### [P1-7] Bugs no ciclo de vida de downloads FLAC (Retry perde formato, UI presa em `SUCCEEDED`, tags/MediaScanner ausentes, `.flac.flac`, M3U) *(Lote 1)*
- **Arquivos/Linhas:** `FlacRetryReceiver.kt`, `FlacDownloadWorker.kt`, `SpotifyPlaylistScreen.kt`, `PlaylistM3uExporter.kt`.
- **Causa raiz:** `FlacRetryReceiver` esquece `KEY_FORMAT_ID` (retenta MP3 320 como FLAC); UI fica presa em `WorkInfo.State.SUCCEEDED` se o arquivo for apagado externamente; `FlacDownloadWorker` omite tags `ALBUMARTIST`, `TRACKNUMBER`, `DISCNUMBER`, não chama `MediaScannerConnection.scanFile` (arquivo não aparece na galeria de mídia/outros players), e no SAF `createFile("audio/flac", "$baseName.flac")` pode gerar `$baseName.flac.flac` (Android adiciona extensão automaticamente baseada no MIME); `PlaylistM3uExporter` só suporta Spotify + `Music/YumaPlayer`.
- **Correção exata:**
  1. Persistir e repassar `KEY_FORMAT_ID` no `FlacRetryReceiver`.
  2. Verificar existência real do arquivo local ao reconstruir status offline (não confiar cegamente em `WorkInfo.SUCCEEDED` antigo).
  3. Gravar `ALBUMARTIST`, `TRACKNUMBER`, `DISCNUMBER` no `FlacMetadataWriter`, acionar `MediaScannerConnection.scanFile` após escrita local (e usar `MediaStore` no API 29+), passar apenas `baseName` sem extensão duplicada ao `safAlbumDir.createFile(mime, baseName)` verificando o nome resultante.
  4. Estender `PlaylistM3uExporter` para playlists YouTube/Locais + pasta `ZeroPlayer`/SAF.

### [P1-8] API OpenAI incompatível com modelos recentes (`o1/o3/o4/gpt-5*`) + lista poluída + tradução rígida *(Lote 1)*
- **Arquivos/Linhas:** `AiTextService.kt:200`, `fetchOpenAiModels`, `AiLyricsTranslator.kt`.
- **Causa raiz:** Envia `max_tokens` e `temperature` (causa HTTP 400 em modelos reasoning/GPT-5 que exigem `max_completion_tokens` e rejeitam `temperature != 1`); `fetchOpenAiModels` exibe modelos não-chat (`whisper`, `tts`, `dall-e`, `embedding`, `moderation`, `realtime`, `audio`, `transcribe`); `AiLyricsTranslator` aborta toda a tradução se a contagem de linhas divergir por 1 linha.
- **Correção exata:**
  1. Para modelos `o1*`, `o3*`, `o4*`, `gpt-5*`, enviar `max_completion_tokens` e omitir `temperature` (ou usar Responses API / fallback automático em HTTP 400).
  2. Filtrar `fetchOpenAiModels` mantendo apenas modelos de chat/texto (excluindo `whisper`, `tts`, `dall-e`, `embedding`, `moderation`, `babbage`, `davinci`, `sora`, `realtime`, `audio`, `transcribe`, `image`).
  3. Em `AiLyricsTranslator`, usar saída estruturada por ID (`JSON` com `[{"id": 0, "text": "..."}]` ou `response_format: json_object`) fazendo merge parcial resiliente por ID sem abortar se 1 linha faltar.

### [P1-9] `StreamPrefetcher` grava FLACs temporários de 30–100 MB no `downloadCache` PERMANENTE (sem LRU) *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `app/.../playback/engine/StreamPrefetcher.kt:194, 199-203, 247, 264` + `MusicServicePrefetch.kt:25`.
- **Causa raiz:**
  1. Linha 247: `val cache = cacheSpec.downloadCache`! O prefetcher escreve arquivos temporários de pré-carregamento (`stream_v2_FLAC_<id>`, `stream_v2_YT_MUSIC_<id>`) dentro do **`downloadCache` permanente** (que não tem `LeastRecentlyUsedCacheEvictor`) em vez do **`playerCache`**! Cada música FLAC ouvida enche permanentemente 30–100 MB de espaço fantasma no aparelho.
  2. Linha 194: chama `losslessStreamResolver.resolve(...)` com `bypassRateLimit = true` durante prefetch automático em background (risco de rate-limit/ban Qobuz).
  3. Linhas 199–202: envia `Referer: https://music.youtube.com/` para CDNs do Qobuz (`qobuz`/`qbdlx`) e ainda lista provedores deletados (`squid`, `kennyy`, `arcod`).
  4. Linha 264: `catch (_: Throwable) {}` engole até `Error`/`OOM` silenciosamente.
- **Correção exata:**
  1. Passar `playerCache` em `PrefetchCacheSpec` e gravar todo prefetch exclusivamente no **`playerCache`** (com eviction LRU configurada pelo usuário), jamais no `downloadCache`.
  2. Usar `resolveForDownload` / `bypassRateLimit = false` no prefetch Qobuz.
  3. Remover `Referer: https://music.youtube.com/` de requisições Qobuz e limpar os nomes de provedores deletados.
  4. Trocar `catch (_: Throwable)` por `catch (e: Exception) { Timber.tag(TAG).d(e, "Prefetch skipped: %s", mediaId) }`.

### [P1-10] `PrecisionSink`: crash `ArrayIndexOutOfBoundsException` em Mono↔Estéreo + violação do contrato `handleBuffer` + soft-clipper `tanh` distorcendo áudio audiófilo *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `app/.../playback/audio/PrecisionSink.kt:85, 129-140, 200-209`.
- **Causa raiz:**
  1. Linha 85: `resampler?.takeIf { r -> r.inRate == format.sampleRate && r.outRate == it }` **não verifica `r.channels == format.channelCount`**! Trocar de faixa Estéreo (2ch) para Mono (1ch) no mesmo sample rate lança **`ArrayIndexOutOfBoundsException`** em `SincResampler.append()` (`input[1]`); Mono → Estéreo deixa o canal direito mudo!
  2. Linha 134: `buffer.position(buffer.limit())` é chamado **antes** de `super.handleBuffer(reworked, ...)` retornar `true` (violando o contrato do `AudioSink`, podendo causar descarte/glitches quando o buffer do `AudioTrack` está cheio).
  3. Linhas 204–208: `ditherTo16` aplica `tanh` em toda amostra com `|sample| > 0.98f` (`-0.17 dBFS`), introduzindo **distorção harmônica não-linear** em músicas masterizadas normalmente até `0 dBFS`!
- **Correção exata:**
  1. Expor `val channels: Int` em `SincResampler` e exigir `r.inRate == format.sampleRate && r.outRate == it && r.channels == format.channelCount` em `PrecisionSink.kt:85`.
  2. Só chamar `buffer.position(buffer.limit())` quando `done == true` (idêntico a `PassSink.kt:79`).
  3. Em `ditherTo16`, remover o compress/tanh abaixo de `1.0f`: deixar a faixa `[-1.0f, 1.0f]` 100% linear (`sample.coerceIn(-1f, 1f)` ou aplicar proteção apenas para overshoots `> 1.0f` vindos de resampling/DSP).

### [P1-11] Crash `HARDWARE` Bitmap em `ProfileHeroAvatar` + `RuntimeShader` sem child shader vinculado em `AvatarBackdropGlow` + callback de cor não conectado *(NOVO — Lote 2)*
- **Arquivos/Linhas:**
  - `app/.../ui/screens/settings/account/header/ProfileHeroAvatar.kt:38-54`
  - `app/.../ui/screens/settings/account/header/AvatarBackdropGlow.kt:242, 277`
  - `app/.../ui/screens/settings/account/AccountSettingsContent.kt:80-89`
- **Causa raiz:**
  1. `ProfileHeroAvatar` passa `model = avatarUrl` sem `.allowHardware(false)`. No Android 8+, Coil decodifica para `Bitmap.Config.HARDWARE`; chamar `bitmap.scale(192, 192)` ou `bitmap.getPixels(...)` em hardware bitmap lança **`IllegalStateException` / crash** na tela de Conta quando o usuário tem avatar!
  2. Em `AvatarBackdropGlow.kt:242`, `RuntimeShader(AVATAR_WARP_SHADER)` não tem `runCatching` e na linha 277, quando `avatarBitmap == null`, **nunca chama `shader.setInputShader("avatarTex", ...)`** — deixar `uniform shader` não vinculado falha no Skia/AGSL Android 13+.
  3. `AccountSettingsContent.kt:80-89` esquece de repassar `onAvatarPixelsReady = actions.onAvatarPixelsReady` para `ProfileHeroHeader`.
- **Correção exata:**
  1. Construir `ImageRequest.Builder(context).data(avatarUrl).allowHardware(false).build()` em `ProfileHeroAvatar` (e checar `bitmap.config != Bitmap.Config.HARDWARE`).
  2. Envolver criação e desenho do `RuntimeShader` em `runCatching` caindo para `FallbackBackdropGlow`; vincular um `BitmapShader` 1×1 transparente quando `avatarBitmap == null` (ou separar em dois shaders: com e sem `avatarTex`). Cachear o `ShaderBrush` fora do bloco `Canvas`.
  3. Passar `onAvatarPixelsReady = actions.onAvatarPixelsReady` em `AccountSettingsContent.kt:80-89`.

### [P1-12] Causa raiz de `AdrenoVK-0: Shader compilation failed for shaderType: 4` + 30 recomposições/s em `AmbientBackdrop.kt` *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `app/.../ui/player/ambient/AmbientBackdrop.kt:33-35, 59-98, 113-147`.
- **Causa raiz:**
  1. **Singleton global mutável (`sharedAmbientShader`):** `RuntimeShader` não é thread-safe para compartilhamento entre múltiplos `RenderNode`s (MiniPlayer + FullPlayer + Lyrics); mutar uniforms na UI thread enquanto a `RenderThread` desenha gera race condition no Vulkan/Skia.
  2. **Shader AGSL frágil no driver Adreno Vulkan (`shaderType: 4` = fragment shader):**
     - `fragCoord / resolution` sem guarda contra `resolution == 0` gera `NaN`/`Inf` no primeiro frame;
     - `sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453` estoura `fp16` (`65504`) quando o compilador AdrenoVK aplica `RelaxedPrecision` (`half`), além de `uv - 0.5` implícito e `half4(half3(col), 1.0)` sem `clamp(col, 0.0, 1.0)`.
     - Falta `runCatching` na criação do `RuntimeShader` (também em `AgslShader.kt` e `RecapEffects.kt:106`).
  3. **Bug severo de performance (`AmbientBackdrop.kt:59`):** `val step by remember { derivedStateOf { floor(currentTime() * StepsPerSecond) } }` é lido na **fase de Composição**, causando **30 recomposições completas por segundo** (recriando `Modifier.drawWithCache` e `ShaderBrush` 30×/s!). No fallback pré-API 33 (linha 84), aloca 3 `Brush.radialGradient` por frame.
- **Correção exata:**
  1. Remover `sharedAmbientShader` global e criar via `remember { runCatching { if (Build.VERSION.SDK_INT >= 33) createAgslShader(AmbientShaderSource) else null }.getOrNull() }`.
  2. Ler `currentTime()` **exclusivamente dentro de `onDrawBehind`** (0 recomposições/s!) e retornar cedo se `size.width < 1f || size.height < 1f`.
  3. Endurecer `AmbientShaderSource`:
     - `float2 safeRes = max(resolution, float2(1.0, 1.0)); float2 uv = fragCoord / safeRes;`
     - `float2 c = uv - float2(0.5, 0.5);`
     - Substituir o dither `43758.5453` por `float grain = fract(dot(fragCoord, float2(0.7548776662, 0.5698402909)));`
     - Fazer `col = clamp(col, float3(0.0), float3(1.0));` antes de `return half4(half3(col), 1.0);`.
  4. Cachear os 3 `Brush.radialGradient` do fallback em `drawWithCache` (recriando apenas quando `colors` ou `size` mudar).

### [P1-13] `AudioLabScreen`: USB DAC sempre identificado como alto-falante (`USB_DAC` vs `"USB"`) + perfil por dispositivo só roda com a tela aberta *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `app/.../ui/screens/audiolab/AudioLabScreen.kt:116-125, 178-227, 308`.
- **Causa raiz:**
  1. Na linha 183–184: `when (signalPath.output.deviceKind.name.uppercase()) { "USB" -> AudioOutputs.Kind.USB ... }`, mas o enum (linha 308) se chama **`OutputDeviceKind.USB_DAC`**! Como `"USB_DAC" != "USB"`, **todo USB DAC cai no `else -> AudioOutputs.Kind.PHONE`**, exibindo o DAC como alto-falante e forçando `bitPerfect = false` (linha 204)! Além disso, passa `bluetoothState = BluetoothCodecWatcher.State.None` hardcoded (linha 220).
  2. Nas linhas 116–125, o `LaunchedEffect` que aplica `DeviceAudioProfileMode.PURE_AUDIO` só existe dentro da tela `AudioLabScreen` (e nem tem `isPlaying` como key)! Quando o usuário pluga o USB DAC no dia a dia fora dessa tela, o perfil por dispositivo **não funciona**.
- **Correção exata:**
  1. Mapear diretamente pelo tipo do enum `AudioSignalPathState.OutputDeviceKind` (nunca por `.name.uppercase()`): `USB_DAC -> Kind.USB`, `BLUETOOTH -> Kind.BLUETOOTH`, `WIRED -> Kind.WIRED`, `SPEAKER -> Kind.PHONE` — e consumir `AudioOutputs.devices` / `mixer` / `BluetoothCodecWatcher` reais em vez de `fakeDevice`/`fakeMixer`.
  2. Mover a observação de `DeviceAudioProfilesKey` + troca de rota de saída para o `MusicService` (reagindo a `audioOutputs.devices`), para funcionar com a tela fechada ou no player principal.

### [P1-14] Bugs críticos na pilha USB DAC / Bit-Perfect (`UsbDacVolume`, `UsbAudioDescriptors`, `AudioOutputs`, `AudioPass`, `PassRouterSink`) *(NOVO — Lote 2)*
- **Arquivos/Linhas:**
  - `app/.../playback/audio/pass/UsbDacVolume.kt:95`
  - `app/.../playback/audio/pass/UsbAudioDescriptors.kt:160, 171`
  - `app/.../playback/audio/AudioOutputs.kt:218`
  - `app/.../playback/audio/pass/AudioPass.kt:67, 75`
  - `app/.../playback/audio/pass/PassRouterSink.kt:132-135`
  - `app/.../playback/audio/pass/PassNative.kt:13`
- **Causa raiz:**
  1. `UsbDacVolume.kt:95`: `if (minDb >= maxDb || minDb > StartDb) return null` (com `StartDb = -40`) **rejeita DACs USB-C populares** (Apple Dongle, CX31993, ALC5686, vários FiiO/Moondrop) cujo piso de volume hardware é `-36 dB` ou `-32 dB`, quebrando o modo `Direct USB`!
  2. `UsbAudioDescriptors.kt:160`: `volumeUnit` retorna `found.singleOrNull()` — em DACs com 2 saídas (ex.: 3.5mm + 4.4mm balanceada), `found.size == 2` → retorna `null` e quebra controle de volume hardware.
  3. `UsbAudioDescriptors.kt:171`: `plans()` exige `it.channels == channels` — faixas **Mono (1ch)** falham em 99% dos DACs USB (que só aceitam 2 canais).
  4. `AudioOutputs.kt:218`: `UsbMixer.apply` exige `it.format.encoding == encoding` exato para `MIXER_BEHAVIOR_BIT_PERFECT` (rejeitando container 24/32-bit para áudio 16-bit, diferentemente de `MixerPass.pick` que aceita `>= sourceBits`).
  5. `AudioPass.kt:67, 75`: `volumeWork = Executors.newSingleThreadExecutor(...)` **nunca é encerrado** em `release()` (thread leak).
  6. `PassRouterSink.kt:132-135`: `finishRetiring()` chama `old.playToEndOfStream()` repetidamente em cada `handleBuffer()` enquanto `!old.isEnded`.
  7. `PassNative.kt:13`: carrega `System.loadLibrary("yumapass")` — é obrigatório validar se a biblioteca nativa `libyumapass.so` realmente está sendo compilada e empacotada no APK para todas as ABIs; caso não esteja, `Direct USB` e `Exclusive USB/DAC` sempre falham.
- **Correção exata:**
  1. Em `UsbDacVolume.kt:95`: trocar por `if (minDb >= maxDb) return null` e inicializar volume seguro em `minOf(original, maxOf(minDb, StartDb.toDouble()) * 256)`.
  2. Em `UsbAudioDescriptors.kt:160`: priorizar terminal Headphone (`0x0302`) e usar `firstOrNull()` em vez de `singleOrNull()`.
  3. Suportar upmix lossless `Mono → Stereo` (duplicando amostra L=R em `PassPcm`) quando DAC só expõe 2 canais.
  4. Em `AudioOutputs.kt:218`: selecionar menor `bitDepth >= sourceBits` para `MIXER_BEHAVIOR_BIT_PERFECT` (alinhado com `MixerPass.pick`).
  5. Chamar `volumeWork.shutdownNow()` e liberar `active` em `AudioPass.release()`.
  6. Guardar flag `retiringDrained` em `PassRouterSink` para chamar `old.playToEndOfStream()` apenas uma vez.
  7. Conferir CMake/jniLibs de `libyumapass.so` no build; se ausente, compilar ou desabilitar explicitamente na UI os modos nativos com aviso claro.

### [P1-15] Playlists Online do YouTube: baixam só a 1ª página, removem tudo com 1 toque sem confirmação, e `PlaylistDownloadCopyManager` entra em redownload infinito *(NOVO — Lote 2)*
- **Arquivos/Linhas:**
  - `app/.../ui/screens/playlist/online/OnlinePlaylistActions.kt:238-286`
  - `app/.../ui/screens/playlist/online/OnlinePlaylistEffects.kt:19-40`
  - `app/.../playlistcopy/PlaylistDownloadCopyManager.kt:153-205, 229`
  - `app/.../playlistcopy/DownloadCopyPlanner.kt:99-103`
- **Causa raiz:**
  1. Em `OnlinePlaylistScreen`, se o usuário clicar em Baixar antes de rolar até o fim da lista, `songs` só contém a 1ª página (~100 músicas), ignorando o restante da playlist (`hasContinuation`).
  2. `OnlinePlaylistActions.kt:241-244`: se `downloadState == Completed`, um único toque chama `sendRemoveDownloads` **sem diálogo de confirmação**, apagando centenas de downloads acidentalmente.
  3. `PlaylistDownloadCopyManager.kt:153-163` + `DownloadCopyPlanner.kt:99-103`: quando `Download.contentLength == C.LENGTH_UNSET (-1L)` (muito comum em downloads Media3), `classify()` sempre retorna `COMPLETED_BROKEN`, causando **redownload infinito** de faixas íntegras! E `cancel()` (linha 229) escreve em `_state.value` fora de `synchronized(lock)`.
- **Correção exata:**
  1. Ao baixar playlist do YouTube Music, carregar todas as continuações pendentes (`YouTube.playlist(browseId).completed()`) em background antes de enfileirar (com feedback "Carregando playlist completa...").
  2. Exibir `DownloadRemovalConfirmationDialog` antes de remover downloads de uma playlist completa.
  3. Em `recordStateOf`, resolver `length` também via `ContentMetadata.getContentLength(downloadCache.getContentMetadata(songId))` ou `download.bytesDownloaded` quando `state == STATE_COMPLETED && download.bytesDownloaded > 0`, e proteger `_state.value` em `cancel()` dentro de `synchronized(lock)`. Integrar seleção de formato (FLAC / MP3 320 / YouTube Opus) em `PlaylistDownloadCopyManager`.

### [P1-16] `SpotifyLoginSheet` apaga cookies do YouTube Music / Google ao fechar *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `app/.../ui/screens/settings/account/SpotifyLoginSheet.kt:120-124`.
- **Causa raiz:** No `DisposableEffect.onDispose`, chama `CookieManager.getInstance().removeAllCookies { flush() }`. Como o `CookieManager` do WebView Android é **global por processo**, isso apaga todos os cookies do YouTube/Google (`login`, `PoTokenExtractionActivity`) sempre que o sheet do Spotify é fechado!
- **Correção exata:** Remover `removeAllCookies` global (ou expirar seletivamente apenas cookies dos domínios `spotify.com`, `accounts.spotify.com`, `open.spotify.com` se necessário — e sem destruir o login do YouTube).

### [P1-17] Entidades Room (`AlbumEntity`, `ArtistEntity`, `PlaylistEntity`) lançam `CoroutineScope` não supervisionado com risco de crash fatal offline *(NOVO — Lote 2)*
- **Arquivos/Linhas:** `database/.../db/entities/AlbumEntity.kt:46-52`, `ArtistEntity.kt:45-54`, `PlaylistEntity.kt:67-73`.
- **Causa raiz:** `CoroutineScope(Dispatchers.IO).launch { ...; this.cancel() }` não possui `CoroutineExceptionHandler` nem `runCatching`. Qualquer exceção de rede em `YouTube.getChannelId(id)`, `YouTube.subscribeChannel(...)` ou `YouTube.likePlaylist(...)` vira exceção não capturada e **crasha o aplicativo inteiro**!
- **Correção exata:** Remover chamadas de rede/coroutines de dentro das data classes `@Entity` (delegando ao `SyncUtils` / repositório com `SupervisorJob` + `runCatching`) ou, como mitigação mínima imediata, envolver o corpo em `runCatching { ... }.onFailure { ... }` com `SupervisorJob()`.

### [P1-18] `Song.format` sempre `null` para formatos `*_FLAC`/`*_YT_MUSIC` + Índices SQLite ausentes + Leaks em `MusicDatabase` *(NOVO — Lote 2)*
- **Arquivos/Linhas:**
  - `database/.../db/entities/Song.kt:40-44`
  - `database/.../db/entities/SongEntity.kt:21-28`, `Event.kt:20-35`
  - `database/.../db/SongDao.kt:489-520`
  - `database/.../db/MusicDatabase.kt:71-78, 334-349`
- **Causa raiz:**
  1. `Song.format` faz `@Relation(parentColumn = "id", entityColumn = "id")`, mas `FormatEntity` passou a ser gravado com IDs `${mediaId}_FLAC` e `${mediaId}_YT_MUSIC` (`StreamPrefetcher.kt:205, 237`), fazendo `song.format` retornar **`null` sempre**.
  2. `songByMetadata` faz 9 condições `OR` incluindo `isrc = :isrc`, mas `song` **não tem índice em `isrc`**, `liked`, `inLibrary` ou `isLocal` (full table scan constante). `event` **não tem índice em `timestamp`** (full table scan em Recap/Stats).
  3. `DatabaseCallback.onOpen` cria `Executors.newSingleThreadExecutor()` a cada `onOpen` sem `shutdown()` (thread leak).
  4. `MusicDatabase.blockedArtistIdsCache` / `blockedArtistNamesCache` criam `CoroutineScope(SupervisorJob() + Dispatchers.IO)` que nunca é cancelado em `close()`.
- **Correção exata:**
  1. Ao gravar `FormatEntity` para `${mediaId}_FLAC` / `${mediaId}_YT_MUSIC`, manter também o registro ativo em `id = mediaId` (ou consultar via método dedicado `formatForSource(mediaId, source)` atualizando consumidores de `song.format`).
  2. Adicionar índices em migração limpa (`v40 → v41`): `Index("isrc")`, `Index("liked")`, `Index("inLibrary")` em `song`, e `Index("timestamp")` em `event`.
  3. Guardar um `CoroutineScope` de instância em `MusicDatabase` e cancelá-lo em `close()`; chamar `executor.shutdown()` no `finally` de `DatabaseCallback.onOpen` (ou usar `Dispatchers.IO`).

### [P1-19] Tela de Downloads (`DownloadLibraryScreen` / `DownloadLibraryViewModel`): desconexão com FLAC/Qobuz, export cancelável ao sair e `CancellationException` engolida *(NOVO — Lote 2)*
- **Arquivos/Linhas:**
  - `app/.../ui/screens/downloads/DownloadLibraryScreen.kt:132-160`
  - `app/.../viewmodels/DownloadLibraryViewModel.kt:223-233`
  - `app/.../ui/screens/downloads/DownloadSectionList.kt:129-136`
- **Causa raiz:**
  1. `DownloadLibraryScreen.kt:132-160`: exportação usa `rememberCoroutineScope()` (se o usuário navegar para trás, a exportação é abortada no meio deixando arquivos corrompidos) e só lista `downloadUtil.completedDownloadIds.value` (Media3 YouTube), ignorando arquivos FLAC/MP3 baixados via Qobuz (`FlacDownloadWorker`).
  2. `DownloadLibraryViewModel.kt:223-233`: `runCatching(action)` engole `CancellationException` e dispara falso snackbar `R.string.download_action_failed` quando ações rápidas são substituídas.
  3. `DownloadSectionList.kt:129-136`: no retry em lote, o `.ifEmpty` passa todos os `songIds` da coleção (incluindo os já concluídos) em vez de apenas os falhos.
- **Correção exata:**
  1. Mover `DownloadExporter.export` para `Application`/`WorkManager` (ou `ViewModel` com notificação de progresso) e integrar visualização/gerenciamento/contagem de downloads FLAC/MP3 (Qobuz) na tela de Downloads junto aos downloads YouTube (com badge de codec: `FLAC 24-bit`, `FLAC 16-bit`, `MP3 320`, `OPUS`).
  2. Re-lançar `CancellationException` em `runAction`: `if (it is CancellationException) throw it`.
  3. Filtrar explicitamente apenas faixas em estado falho no retry em lote.

---

## 4. ACHADOS P2 — MÉDIOS (ESTABILIDADE, PERFORMANCE, UX E HIGIENE)

- **[P2-1] `StorageSettings.kt:115-117` *(Lote 1)*:** Tela em branco sem botão Voltar se `LocalPlayerConnection.current == null`. **Correção:** Renderizar scaffold com TopAppBar/Voltar e estado de carregamento/fallback usando `DownloadUtil` injetado via Hilt/CompositionLocal.
- **[P2-2] `SpotifyMapper.kt:23-32` *(Lote 1)*:** `LinkedHashMap(accessOrder = true)` acessado concorrentemente sem sincronização (`ConcurrentModificationException`). **Correção:** Substituir por `android.util.LruCache` ou sincronizar acessos.
- **[P2-3] `PlaylistDownloadCoordinator.kt:107-146` *(Lote 1)*:** Ausência de `catch (Exception)` congela estado em `IDENTIFYING`. **Correção:** Envolver corpo em `try/catch (CancellationException)` + `catch (e: Exception)` atualizando fase para `FAILED` e liberando estado.
- **[P2-4] `StreamUrlCache.kt:159-167` *(Lote 1)*:** `CLEAR_ALL_AUTH CALLED!` logado em `Timber.e` com stack trace artificial em todo boot. **Correção:** Rebaixar para `Timber.d` sem stack trace.
- **[P2-5] `AgslShader.kt`, `RecapEffects.kt:106`, `AvatarBackdropGlow.kt:242` *(Lote 1 + Lote 2)*:** `RuntimeShader` instanciado sem `runCatching` (falhas de compilação em GPUs Adreno/Mali derrubam a tela). **Correção:** Envolver toda compilação `RuntimeShader` em `runCatching` com fallback Canvas/Brush.
- **[P2-6] `CoilBitmapLoader.kt:45` *(Lote 1)*:** `BitmapFactory.decodeByteArray` sem `BitmapFactory.Options` / downsampling (`W/BitmapFactory: Null Options` e pico de RAM em capas 4K). **Correção:** Decodificar com `inJustDecodeBounds = true` → calcular `inSampleSize` (ex. max 1024px) → decodificar com `Options`.
- **[P2-7] `app/build.gradle.kts` *(Lote 1)*:** `abiFilters` usa `+=` em `defaultConfig` + flavors (infla APKs); `foundation-layout` duplicado (`1.11.4` e `1.12.0`); `org.json`/`mockk` hardcoded fora do catálogo; `annotationProcessor` + `ksp` duplicados; bloco `androidComponents` morto; Compose beta / Material3 alpha / `targetSdk 37` instável. **Correção:** Fixar `targetSdk = 35` (Android 15 estável), unificar dependências no `libs.versions.toml`, remover `annotationProcessor` redundante, limpar `abiFilters` por flavor com `clear()` + `add(...)`, e remover bloco `androidComponents` morto.
- **[P2-8] Split-brain de pastas & Branding residual *(Lote 1 + Lote 2)*:** Mistura de `Music/YumaPlayer`, `ZeroPlayer`, `ArchiveTune` e referências residuais `MuwMx/YumaPlayer` (`AboutAttributionRepository`, `AboutContributorsRepository`, `SponsorBlockRepository`, `Updater`, `AiContentFilterRepository`, `recap_strings.xml`, `settings.gradle.kts`, `SpotifyPlaylistDownloadUi.kt:445`). **Correção:** Padronizar pasta padrão em `Music/ZeroPlayer` (mantendo detecção de leitura legada em `Music/YumaPlayer` para não perder arquivos já baixados do usuário!) e atualizar strings/links de atribuição/Updater para o repositório `zeromage94-del/ZERO-PLAYER-APK`.
- **[P2-9] `FlacPlaybackResolver` com `withContext(Dispatchers.Main)` dentro de `runBlocking(Dispatchers.IO)` + 8 `AudioProcessor`s *(Lote 1)*:** Risco de ANR/deadlock no loader do ExoPlayer; `MusicService` anexa `StageAudioProcessor` deletado. **Correção:** Eliminar qualquer hop na Main thread dentro de `resolvePlaybackDataSpec` / `FlacPlaybackResolver` (ler metadados de snapshot thread-safe/DB) e remover `StageAudioProcessor` da cadeia.
- **[P2-10] `DownloadUtil.kt:460-470` *(Lote 1)*:** Vazamento de `DownloadCursor` sem `use`/`close`. **Correção:** Usar `.use { cursor -> ... }` (ou `try/finally { cursor.close() }`).
- **[P2-11] `audioOutputs.floatAllowed = false` fixo + `MusicServiceLifecycle.onCreate()` *(Lote 1)*:** `ensureStartedAsForeground()` chamado incondicionalmente em `onCreate()` causa `ForegroundServiceStartNotAllowedException` no Android 14+ quando o serviço é acordado em background (widget/MediaBrowser/Auto). **Correção:** Só promover para foreground ao iniciar reprodução ativa (`playWhenReady == true`) com `try/catch (ForegroundServiceStartNotAllowedException)` e ligar `audioOutputs.floatAllowed` ao `HiResOutputKey` (integrado com [P0-8]).
- **[P2-12] `Local-First` FLAC faz varredura SAF via IPC a cada troca de música *(Lote 1)*:** Prejudica gapless playback. **Correção:** Manter índice em memória/Room `songId → localContentUri` atualizado ao concluir download e invalidado apenas se `openFileDescriptor` falhar (sem varrer SAF a cada transição).
- **[P2-13] `StreamPrefetcher.kt:222` vs `FormatEntity.kt:46` *(NOVO — Lote 2)*:** Grava `flacResult.bitrateKbps` (ex. `1411`) no campo `bitrate` que `FormatEntity.formattedBitrate()` divide por `1000` → UI exibe **`"1 kbps"`** para FLAC CD! **Correção:** Gravar `bitrate = (flacResult.bitrateKbps ?: 0) * 1000` (em bps, consistente com YouTube formats).
- **[P2-14] `LyricsTranslationUseCase.kt` + `LyricsTranslator.kt` + `AiLyricsDiskCache.kt` *(NOVO — Lote 2)*:** `LyricsTranslator.kt:21` chama `https://unison.betterlyrics.org/translate` (BetterLyrics removido) com timeout de 15s antes do fallback Google, grava cache sem escrita atômica nem eviction, e `LyricsTranslationUseCase.kt:74` usa `lyrics.hashCode()` (32-bit com colisão); `AiLyricsDiskCache.kt:37` escreve em `$key.tmp` fixo (race condition entre coroutines). **Correção:** Remover dependência de `unison.betterlyrics.org`, usar SHA-256 + escrita atômica com `File.createTempFile` + eviction LRU também em `lyrics_translations/`.
- **[P2-15] `Romanizer.kt:189, 350, 398-409, 594` *(NOVO — Lote 2)*:** `katakanaToRomaji` usa `nextKatakana?.getOrNull(0)` em vez de `katakana.getOrNull(i + 1) ?: nextKatakana?.getOrNull(0)` para sokuon `ッ` interno (`カップ` vira `kapu`); typo Hangul `"ᆬㅎ"` usa U+314E em vez de U+1112 (`"ᆬᄒ"`); `romanizeLyricsWordWithLineContext` compartilha chave de cache sem o idioma da linha (colisão Japonês/Chinês). **Correção:** Corrigir sokuon interno, corrigir Jamo U+1112 e incluir o script/idioma detectado na chave do cache.
- **[P2-16] `AudioLabScreen.kt:350-377` *(NOVO — Lote 2)*:** `autoEqImportLauncher` lê o arquivo selecionado (`*/*`) inteiro em `String` na **Main thread** (ANR/OOM se o usuário escolher arquivo grande). **Correção:** Ler em `Dispatchers.IO` com limite máximo de 256 KB.
- **[P2-17] `SpotifyPlaylistDownload.kt:81, 119, 169` *(NOVO — Lote 2)*:** `WorkManager.getWorkInfosByTag(...).get()` bloqueia sem suportar cancelamento de coroutine; `AlreadyQueued` não verifica downloads YouTube pendentes no `DownloadManager`; 300 switches individuais para `Dispatchers.Main` em `onEvent`. **Correção:** Usar `.await()` cancelável, checar pendentes do `DownloadManager` para YouTube, e emitir eventos em `StateFlow` / throttle de UI.
- **[P2-18] `SpotifyCopySync.kt:122` *(NOVO — Lote 2)*:** Skip baseado apenas em `total == remoteSongCount` não detecta substituições 1-por-1 em playlists Spotify. **Correção:** Salvar e comparar também `snapshotId` (ou hash da lista) no snapshot local.
- **[P2-19] `SongEntity.kt:50-77` *(NOVO — Lote 2)*:** `localToggleLike(YTM)` quando `likedYtm && likedSpotify` desliga só YTM mantendo `liked = true` — o coração na UI continua aceso após o usuário tentar descurtir! **Correção:** Quando o usuário descurte explicitamente no player, limpar o estado de curtida efetivo (ou desmarcar a fonte ativa + atualizar indicador de fonte claramente).
- **[P2-20] Strings hardcoded em PT-BR + `availableDownloadBytes()` ignorando SAF/SD + título duplicado em `DownloadSortMenu` *(NOVO — Lote 2)*:** `SpotifyPlaylistControls.kt:46, 173`, `SpotifyPlaylistDownloadUi.kt` (inteiro), `AudioLabScreen.kt:308-428`, `SpotifyLoginSheet.kt:188`, `TokenEditorDialog.kt:123` possuem texto hardcoded em português; `DownloadSortMenu.kt:121` usa `R.string.sort_by_name` como título do modal; `availableDownloadBytes()` olha `Music/YumaPlayer` fixo ignorando pasta SAF/cartão SD. **Correção:** Mover todos os textos para `strings.xml` + `values-pt-rBR/strings.xml`, corrigir título de `DownloadSortMenu` para `R.string.sort_by`, e consultar `StatFs` via `ParcelFileDescriptor` / URI SAF quando configurado.
- **[P2-21] Validação FLAC ID3v2 + `PlaylistSongMapPreview` + `AndroidManifest` hardening *(NOVO — Lote 2)*:** `MusicServiceCacheSpec.kt:61` rejeita FLAC com header ID3v2; `PlaylistSongMapPreview.kt` declara coluna inexistente `idInPlaylist`; `AndroidManifest` tem `usesCleartextTraffic="true"` global, `<uses-library org.apache.http.legacy>`, deep link Spotify sem `/track/`, e `allowBackup="true"` sem excluir `queue.bin`/tokens sensíveis. **Correção:** Aceitar assinatura `fLaC` ou `ID3` (com verificação de frame `fLaC` após tag ID3), limpar `PlaylistSongMapPreview`, adicionar `/track/` nos intent-filters do Spotify, remover `org.apache.http.legacy`, configurar `networkSecurityConfig` e excluir chaves/cache/queue nas regras de `backup_rules.xml`/`data_extraction_rules.xml`.

---

## 5. ACHADOS P3 — POLIMENTO & HIGIENE ARQUITETURAL *(NOVO — Lote 2)*

- **[P3-1] Isolamento de `AudioProcessor`s entre decks de Crossfade + Remoção total de `Stage`:** Conferir em `MusicService` se o deck secundário de crossfade cria instâncias próprias de `CustomEqualizerAudioProcessor`, `ReverbAudioProcessor`, `LoudnessAudioProcessor`, `SpatialAudioProcessor`, `EightDAudioProcessor` (nunca compartilhar biquads stateful entre dois ExoPlayers simultâneos); remover `StageAudioProcessor` e todos os campos `stage` de `PlayerEngineHolder`, `AudioLabViewModel`, `AudioLabScreen`, `PassBlockers`, `AudioLabState`.
- **[P3-2] Código morto na tela de Conta:** Remover `ProfileIdentityCard.kt`, `ProfileAvatarBadge.kt`, `UpdateBannerStrip` (em `AccountStatusSections.kt`) e o observer duplicado não consumido em `AccountSettingsViewModel.kt` (ou consolidar o estado da conta nele).
- **[P3-3] Polimento de UI na tela de Downloads e Thumbnails:** Em `DownloadEntryRow.kt:225`, ocultar botão Pause quando `entry.failed && entry.completedCount + entry.failedCount >= entry.totalCount`; corrigir cantos de segmento do item seguinte ao expandir coleção em `DownloadSectionList.kt:238`; em `YouTubeUtils.kt`, ter fallback de `maxresdefault.jpg` para `hqdefault.jpg`.
- **[P3-4] `ExoDeckController.kt:189` & `AudioOutputs.kt:163`:** Validar `outgoingPlayer.mediaItemCount == incomingPlayer.mediaItemCount` antes de `setShuffleOrder` no handoff de crossfade; não colapsar dispositivos USB/Bluetooth distintos com mesmo nome em `AudioOutputs.kt:163` (incluir `id` quando nomes forem vazios ou DACs diferentes).
- **[P3-5] Busca local FTS4 com `unicode61` + busca por artista:** Evoluir `SongFtsEntity` para `@Fts4(contentEntity = SongEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)` (accent-folding para português) e combinar busca FTS com nome de artistas.

---

## 6. MAPA COMPLETO 100% DE CÓDIGO MORTO & ARQUIVOS A REMOVER

### 6.1 Módulos Órfãos no Git (já fora do `settings.gradle.kts`, apagar diretórios completos)
1. `tidalsync/`
2. `lastfm/`
3. `shazamkit/`
4. `canvas/`
5. `addons/`
6. `lyrics/betterlyrics/`
7. `lyrics/kugou/`
8. `lyrics/simpmusic/`

### 6.2 Arquivos, Rotas, Chaves, Permissões e Recursos Órfãos no Código
- **Chaves em `PreferenceKeys.kt` (remover referências + definições):** `ListenBrainz*`, `LastFM*`, `Discord*`, `Together*`, `Aod*`, `Canvas*`, `AddonRepositoriesKey`, `EnableKugou*`, `EnableBetterLyrics*`, `EnableSimpMusic*`, chaves de provedores de IA não-OpenAI (`AiProviderKey` multi-provider, `AiCustomEndpointKey`, `AiCustomModelKey` se não usadas).
- **Código Kotlin morto:**
  - `CommunityPage.kt`
  - `StageAudioProcessor` + campos/métodos `stage` em `AudioLabState`, `AudioLabStore`, `AudioLabViewModel.kt`, `AudioLabScreen.kt`, `PassBlockers.kt`, `PlayerEngineHolder.kt`
  - Duplicatas: `StatsScreen.kt` duplicado e os **11 pares de arquivos duplicados** em `core/innertube/` (identificados no Lote 1)
  - `ProfileIdentityCard.kt`, `ProfileAvatarBadge.kt`, `UpdateBannerStrip` (se sem uso após grep)
  - Provedores deletados hardcoded: `"squid"`, `"kennyy"`, `"arcod"` em `StreamPrefetcher.kt:199` e `https://unison.betterlyrics.org/translate` em `LyricsTranslator.kt:21`
  - Bloco `androidComponents` morto em `app/build.gradle.kts`
- **Permissões/Manifest órfãos:**
  - `FOREGROUND_SERVICE_MICROPHONE` (100% morto)
  - `RECORD_AUDIO` (após confirmar via grep ausência de `android.media.audiofx.Visualizer`)
  - `<uses-library android:name="org.apache.http.legacy" android:required="false" />`
- **Assets & Strings legadas:**
  - `yuma_*.webp` não referenciados e `assets/yuma_*.png`
  - Strings de `Discord`, `Last.fm`, `Libre.fm`, `ListenBrainz`, `Tidal`, `Shazam`, `MusicTogether`, `Canvas`, `Addons`, `YumaPlayer`/`ArchiveTune` em `values/strings.xml`, `values-pt-rBR/strings.xml`, `recap_strings.xml`.

---

## 7. PLANO DE EXECUÇÃO ORDENADO (PROMPT PRONTO PARA O AGENTE LOCAL)

Execute as fases **estritamente nesta ordem**, fazendo commits pequenos e verificáveis por fase e rodando `./gradlew testDebugUnitTest` após cada fase:

### FASE 1 — Bloqueadores P0 de Crash, Banco, Segurança e Persistência
1. **[P0-1]** Corrigir rotas em `IntegrationScreen.kt` (`"settings/ai_integration"` e `"settings/services"`) via constantes compartilhadas e auditar 100% das chamadas `navController.navigate(...)` contra o NavGraph.
2. **[P0-7]** Corrigir `MusicDatabase.kt`: excluir `39` de `universalMigrations`, ensinar `SchemaTools` a ignorar shadow tables `song_fts_*` e executar `INSERT INTO song_fts(song_fts) VALUES('rebuild')`. Criar migração limpa `v40 → v41` adicionando índices `song(isrc)`, `song(liked)`, `song(inLibrary)` e `event(timestamp)` ([P1-18]). Corrigir leaks de `DatabaseCallback.onOpen`, `blockedArtist*Cache` e entidades [P1-17]. Atualizar `PlaylistSourceMigrationTest.kt`.
3. **[P0-3]** Migrar persistência de fila (`queue.bin`) para JSON versionado (`queue_v2.json` com `kotlinx.serialization`, escrita atômica) com fallback seguro e limpeza de `.bin` legado + `-keep class moe.rukamori.archivetune.models.MediaMetadata** { *; }` em `proguard-rules.pro`.
4. **[P0-10 & P0-4]** Endurecer `AndroidManifest.xml` (`DebugActivity exported="false"`, remover `FOREGROUND_SERVICE_MICROPHONE`, confirmar grep de `Visualizer` e remover `RECORD_AUDIO` + `OnboardingRepository.kt:39`, adicionar `WRITE_EXTERNAL_STORAGE maxSdkVersion="28"`, `uses-feature usb.host required="false"`, deep link Spotify `/track/`, remover `org.apache.http.legacy`, implementar `onTimeout` em `ExoDownloadService`). Corrigir fluxo de permissões + `ON_RESUME` em `SettingsScreen` + `ACTION_APPLICATION_DETAILS_SETTINGS`.

### FASE 2 — Downloads FLAC (Qobuz) + Playlists Spotify & YouTube Music (FLAC / MP3 320 / YouTube Opus)
5. **[P0-2 & P0-5 & P0-6]** Refatorar `SafDirectoryManager` (`@Singleton` + `Mutex` + validação real de `canWrite()` + persistir URI somente após `takePersistableUriPermission`), implementar gravação padrão via **`MediaStore`** em `Music/ZeroPlayer/...` no API 29+ (com leitura legada de `Music/YumaPlayer`), validar storage **antes** de `setForeground` com notificação única throttled (`>= 500 ms`), exigir `HTTP 206` em `tryParallelRangeDownload` (ou download linear seguro), baixar `WORK_MANAGER_CONCURRENCY` para `4`, separar `resolveForDownload(bypassRateLimit = false)` no Qobuz, e corrigir parsing/rotação de múltiplos Qobuz App Secrets + `@Volatile appId`.
6. **[P0-9 & P1-1 & P1-6 & P1-7 & P1-15 & P1-19]**
   - Trocar `database.transaction` por `database.withTransaction` em `SpotifyPlaylistDownload.kt` + `Semaphore(4..8)` + `.await()` + checagem de `AlreadyQueued` para YouTube.
   - **Restaurar opção YouTube Music (Opus/AAC)** no `PlaylistDownloadFormatDialog` (sempre visível ao lado de FLAC e MP3 320!).
   - Generalizar `PlaylistDownloadCoordinator` para aceitar também playlists/álbuns/faixas do **YouTube Music** (carregando todas as continuações via `.completed()` antes de baixar!), adicionar confirmação antes de remover downloads de playlist completa, corrigir `PlaylistDownloadCopyManager` para `contentLength == -1`, corrigir `FlacRetryReceiver` (`KEY_FORMAT_ID`), tags completas + `MediaScannerConnection` + evitar `.flac.flac` no SAF, mover `DownloadExporter` para fora do escopo da tela e integrar downloads FLAC/Qobuz na tela `DownloadLibraryScreen` + corrigir `CancellationException` em `DownloadLibraryViewModel`.

### FASE 3 — Player Audiófilo 24-bit/Hi-Res, USB DAC, Bit-Perfect e Áudio Puro
7. **[P0-8 & P1-10 & P1-13 & P1-14 & P1-5 & P1-9 & P2-11 & P2-12 & P2-13]**
   - Integrar decoder FLAC nativo (`LibflacAudioRenderer` / `media3-decoder-flac`) com prioridade antes de `MediaCodecAudioRenderer` em `PlayerEngineHolder.buildAudioRenderers` (eliminando `Skip.Decoded16` na Samsung e garantindo 24-bit/32-bit bit-exato).
   - Corrigir `PrecisionSink`: honrar `HiResOutputKey` / `outputs.floatAllowed` / 24-bit/32-bit PCM sem truncar para 16-bit, validar `r.channels == format.channelCount` no `SincResampler`, só avançar `buffer.position` quando `done == true`, e remover distorção `tanh` abaixo de `1.0f`.
   - Corrigir `UsbDacVolume` (`minDb > -40 dB`), `UsbAudioDescriptors` (`firstOrNull()` + Mono→Stereo para DACs 2ch), `AudioOutputs.UsbMixer` (`>= sourceBits`), `AudioPass.release()` (`volumeWork.shutdownNow()`), `PassRouterSink` (`retiringDrained`) e **verificar build da lib nativa `libyumapass.so` (`PassNative`)**.
   - Corrigir `AudioLabScreen` (`OutputDeviceKind.USB_DAC` + dados reais + mover perfil por dispositivo `PURE_AUDIO` para `MusicService` + mover import AutoEQ para `Dispatchers.IO`).
   - Desligar `AudioNormalization` completamente quando a preferência for `false` (nos 3 pontos + `AudioLabStore`).
   - Mover `StreamPrefetcher` do `downloadCache` para **`playerCache`**, usar `bypassRateLimit = false`, gravar `bitrate` em bps (`bitrateKbps * 1000`), e indexar `Local-First` FLAC sem varrer SAF a cada troca de música.
   - Garantir `Song.format` preenchido para o formato ativo e corrigir `ensureStartedAsForeground()` no Android 14+.

### FASE 4 — Shaders GPU, Conta, Spotify 429, IA OpenAI Exclusiva e Limpeza Geral
8. **[P1-11 & P1-12 & P1-16 & P2-5 & P2-6]** Corrigir `ProfileHeroAvatar` (`.allowHardware(false)`), `AvatarBackdropGlow` (`runCatching` + child shader vinculado), `AccountSettingsContent` (`onAvatarPixelsReady`), `AmbientBackdrop` (remover singleton, ler `time` só em `onDrawBehind`, proteger `resolution > 0`, remover `43758.5453`, `clamp(col)`), `RecapEffects` (`runCatching`), `CoilBitmapLoader` (`Options`/downsample), e corrigir `SpotifyLoginSheet` para não apagar cookies do YouTube.
9. **[P1-2 & P1-8 & P2-14 & P2-15]** Restringir IA 100% à **OpenAI** (Keystore AES-GCM, permitir limpar chave, `max_completion_tokens` em `o1/o3/o4/gpt-5*`, filtrar modelos chat-only, tradução JSON resiliente por ID, remover `unison.betterlyrics.org`, escrita atômica em `AiLyricsDiskCache`/`LyricsTranslator` e corrigir `Romanizer`).
10. **[P1-3 & P1-4 & P2-1..P2-4 & P2-7..P2-10 & P2-18..P2-21 & P3]** Corrigir Spotify 429 (`Retry-After` + cooldown global + `Semaphore`), `FLAC_PLAYBACK` (`albumName`, `duration`, normalização NFD/`- Topic`/`VEVO`, `parseEtspMs`, `Timber`, sem hop Main thread), `StorageSettings`, `SpotifyMapper` thread-safe, `DownloadCursor.use`, `build.gradle.kts` (`targetSdk 35`, deduplicação), strings i18n (EN + PT-BR), e **remover 100% do código morto da Seção 6**.

### FASE 5 — Validação, Compilação (Debug + Release R8), Testes e Entrega
Execute no terminal e registre a saída real no relatório final:
```bash
# 1. Conferir ausência de referências mortas/rotas quebradas
grep -rn "settings/ai\"\|settings/service_hub\|FOREGROUND_SERVICE_MICROPHONE\|unison.betterlyrics\|StageAudioProcessor\|squid\|kennyy\|arcod" app/src/

# 2. Conferir empacotamento da lib nativa libyumapass.so (se usada pelo AudioPass)
find . -name "*yumapass*" -o -name "CMakeLists.txt"

# 3. Testes unitários JVM (incluindo novos testes de regressão: Migration 39->40, PrecisionSink 24-bit + Mono<->Stereo, UsbDacVolume -36dB, PlaylistDownloadFormatDialog 3 opções, OpenAI payload o3/gpt-5, Queue JSON)
./gradlew testDebugUnitTest

# 4. Compilação Debug + Release (com R8/minify habilitado)
./gradlew assembleDebug assembleRelease

# 5. Validar APK Release + SHA-256 (inspecionar Manifest final mesclado e libs nativas)
sha256sum app/build/outputs/apk/release/*.apk
```
**Checklist obrigatório de validação no aparelho físico / emulador:**
1. Abrir **Configurações → Integrações → IA (OpenAI)** e **Central de Serviços (Qobuz)** → zero crash.
2. Instalar sobre versão anterior (v39) ou rodar teste instrumentado `PlaylistSourceMigrationTest` (v37→41 e v39→41) → zero perda de playlists/músicas e busca FTS funcionando.
3. Fechar e reabrir o app em build **Release (R8)** com fila tocando → fila restaurada 100% sem `InvalidClassException`.
4. Baixar playlist do **Spotify** e do **YouTube Music** testando os **3 formatos** (FLAC Qobuz, MP3 320 Qobuz e YouTube Opus/AAC) sem configurar SAF (via MediaStore `Music/ZeroPlayer`) e com SAF → integridade `fLaC` validada, tags corretas, 0 `STORAGE_UNAVAILABLE`, sem rate-limit de notificação e sem HTTP 429.
5. Reproduzir **FLAC 24-bit / 96 kHz** em Áudio Puro (interno + USB DAC) → conferir `AudioPipelineDiag` no logcat confirmando decodificação 24-bit (`LibflacAudioRenderer`), sem truncamento para 16-bit, sem `AudioNormalization` ativa quando desligada, e troca Mono ↔ Estéreo sem crash.
6. Testar `SpotifyLoginSheet` (abrir/fechar) → login do YouTube Music permanece intacto.
7. Abrir tela de Conta e Player com `AmbientBackdrop` → 0 erros `AdrenoVK-0: Shader compilation failed` no logcat e frame time fluido.
8. Testar IA OpenAI: traduzir letra + gerar mix/remix com chave OpenAI (incluindo modelo recente `gpt-4o`/`gpt-5*`).

---

## 8. MELHORIAS PRIORITÁRIAS PARA A EXPERIÊNCIA DEFINITIVA DO ZERO PLAYER

1. **Verificação Criptográfica/Integridade FLAC Pós-Download + Auto-Recuperação:** Validar cabeçalho `STREAMINFO` (MD5/sample rate/bit depth/total samples) após cada download FLAC; se incompleto/corrompido, retentar automaticamente antes de marcar como offline e exibir badge real na faixa (`24-bit · 96 kHz · FLAC`).
2. **Central Unificada de Conversão de Playlists (Spotify / YouTube Music → FLAC):** Permitir abrir qualquer playlist (Spotify ou YouTube Music), visualizar um pré-relatório rápido ("X já em FLAC, Y disponíveis no Qobuz, Z fallback YouTube Opus"), escolher fallback automático opcional para Opus nas faixas ausentes no Qobuz e gerar arquivo `.m3u8` portátil apontando para os FLACs baixados.
3. **Motor Audiófilo com Telemetria Real do Caminho de Sinal (Signal Path estilo Roon/UAPP):** Mostrar em tempo real no player cada estágio real (`Fonte: FLAC 24-bit 96 kHz` → `Decoder: libFLAC Nativo` → `DSP: Bypass / Áudio Puro` → `Saída: USB DAC Direct 24-bit 96 kHz Bit-Perfect` ou `Bluetooth LDAC 990 kbps`), com botão de 1 toque para alternar Áudio Puro e perfis automáticos por dispositivo rodando no `MusicService`.
4. **Cadeia DSP 32-bit Float End-to-End (quando EQ/AutoEQ estiver ligado):** Quando o usuário ligar EQ ou perfil AutoEQ para um fone específico, processar todos os filtros biquad em `float32`/`double` com preamp automático anti-clipping (sem alterar nada quando em Áudio Puro), eliminando degradação de 24-bit → 16-bit.
5. **IA OpenAI Focada em Valor Musical Real:**
   - **Tradução de Letras sincronizadas (LRC/TTML)** bilíngue linha-a-linha com cache persistente em disco + opção de contexto/explicação cultural da letra;
   - **Curadoria & Smart Mix/Remix OpenAI** gerando novas playlists/filas ordenadas por BPM, energia, humor e transição harmônica usando os metadados locais (`TrackAnalysisEntity` BPM/LUFS) + histórico do usuário, com download imediato do mix gerado em FLAC (Qobuz) ou Opus (YouTube).