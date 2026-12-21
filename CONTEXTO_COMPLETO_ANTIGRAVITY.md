# Contexto completo do Zero Player para agentes de código

Documento escrito para ser lido por outro agente de IA (Google Antigravity) antes de mexer no projeto. Ele descreve todas as alterações entre a v2.0.0 (`7df2ea93`) e a v2.0.4 (`0629d8de`): o que mudou, o que foi removido, o que melhorou, o que deu errado e o que não foi testado.

Estado em 12/12/2026: `main` em `0629d8de`, versão `2.0.4` (versionCode 33), publicada no GitHub. Não há código pendente de commit. Este documento e `RELATORIO_V2.0.1_A_V2.0.3.md` estão só neste PC, fora do Git.

## Resumo: o que mudou por último e o que falta

### Alterações da v2.0.4

| Alteração | Arquivo | Commit |
|---|---|---|
| O app não grava mais uma música do Spotify como correspondência dela mesma, e apaga os registros defeituosos ao abrir | `database/src/main/kotlin/moe/rukamori/archivetune/db/MusicDatabase.kt` | `cb4f2854` |
| Um ID provisório nunca é devolvido como resultado da busca | `app/src/main/kotlin/moe/rukamori/archivetune/spotify/SpotifyPlaceholders.kt` | `cb4f2854` |
| 3 testes do banco e 1 do app | `SpotifyMatchPlaceholderTest.kt` (novo), `SpotifyPlaceholdersTest.kt` | `cb4f2854` |
| Versão 2.0.4 (33) e notas da publicação | `app/build.gradle.kts`, `.github/workflows/release.yml` | `122c8914` |

Isso corrige o fechamento do app visto no celular. Causa e testes estão na seção 14.

### O que falta, por prioridade

1. **Confirmar a 2.0.4 no celular** que enviou os logs: atualizar, abrir o app e tocar músicas do Spotify.
2. **Testar o Qobuz com conta real**, incluindo se a música baixada toca pelo arquivo FLAC, e não pelo YouTube (seção 8, item 1).
3. **Repetir um download do YouTube Music** com uma playlist pequena. O último lote foi bloqueado pelo YouTube (seção 8, item 2).
4. **Testar o que exige conta ou aparelho:** USB DAC, OpenAI e login do Spotify (seção 9).
5. **Investigar, se voltarem:** erro de leitura no cache de áudio (seção 14), erro 403 e falhas isoladas em lotes (seção 8).
6. **Opcional:** limpar os restos da seção 4.5, só com pedido do dono.

## Como ler este documento

As palavras abaixo indicam o quanto cada afirmação foi comprovada.

| Marca | Significado |
|---|---|
| **APK oficial** | Testado no emulador com o APK publicado no GitHub |
| **Build local** | Testado no emulador com APK compilado neste PC |
| **Teste unitário** | Há teste automático para o item; não houve teste em aparelho |
| **Só código** | O commit da fase declara a correção; nenhum teste específico foi identificado |

Dois avisos:

- As fases 1 a 4 foram feitas antes da sessão que escreveu este documento. A descrição delas vem dos commits e do diff, não de uma nova auditoria item por item.
- Todos os testes em aparelho foram em emulador Android 15 (API 35, x86_64). Do celular físico, há apenas os logs da 2.0.2 descritos na seção 14.

## 1. Regras obrigatórias

As regras completas estão em `CLAUDE.md`, na raiz. Elas valem para qualquer agente.

1. Faça só o que foi pedido. Não refatore nem crie mudanças extras. Em dúvida, pergunte.
2. Nunca simule testes, builds ou resultados.
3. Nunca rode `git push`, `git reset --hard` ou force-push sem autorização explícita do dono do projeto.
4. Nunca reintroduza Discord, Last.fm, ListenBrainz, Tidal, Shazam, Canvas, MusicTogether/Party, Addons, Stage ou AOD.
5. A opção YouTube Music (Opus/AAC) deve ficar sempre visível e funcional no seletor de download.
6. A IA é exclusivamente OpenAI.
7. Com os efeitos desligados (Áudio Puro), o áudio original não pode ser alterado.
8. Antes de apagar um arquivo ou uma chave, confira referências em Hilt, XML, ProGuard e rotas. Nunca apague `desktop/` sem autorização.

**Um push na `main` que altere `app/build.gradle.kts` dispara a publicação de uma versão** quando o `versionName` ainda não tem tag. Trate esse push como publicação.

## 2. O projeto

| Item | Valor |
|---|---|
| Pacote do app | `com.zeromage.zeroplayer` (Debug usa o sufixo `.debug`) |
| Namespace do código | `moe.rukamori.archivetune` |
| Linguagem e UI | Kotlin 2.4.0, Jetpack Compose |
| Principais bibliotecas | Media3 1.10.1, Hilt 2.60, Room 2.8.4, Ktor 3.5.1, OkHttp 5.4.0 |
| SDK | `minSdk 26`, `targetSdk 35`, `compileSdk 37`, Java 21 |
| Variantes | `gms`/`foss` × `mobile`/`tv` × `universal`/`arm64`/`armeabi`/`x86`/`x86_64` |
| Banco | Room `song.db`, versão 42 |

Módulos ativos, em `settings.gradle.kts`: `:app`, `:designsystem`, `:database`, `:core`, `:core:innertube`, `:core:audio-dsp`, `:lyrics:lrclib`, `:lyrics:unison`, `:lyrics:youlyplus`, `:spotifycore`, `:flaccore`, `:moriextractor`, `:morideobfuscator`, `:morideobfuscator-quickjs`, `:cipher-api`.

Nos caminhos abaixo, `A/` significa `app/src/main/kotlin/moe/rukamori/archivetune/`.

### Onde fica cada coisa

| Assunto | Arquivos principais |
|---|---|
| Serviço de reprodução | `A/playback/MusicService.kt`, `A/playback/service/` |
| Áudio 24-bit | `A/playback/audio/PrecisionSink.kt`, `A/playback/audio/PureSound.kt`, `A/playback/engine/SoftwareFlacDecoding.kt` |
| USB DAC | `A/playback/audio/pass/` |
| Fila salva | `A/playback/queue/PersistedQueueFile.kt`, `PersistedQueueJson.kt`, `LegacyQueueReader.kt` |
| Downloads do YouTube Music | `A/download/ExoDownloadService.kt`, `A/download/DownloadUtil.kt` |
| Downloads do Qobuz | `A/download/FlacDownloadWorker.kt`, `A/download/FlacDownloader.kt`, `A/download/DownloadStorage.kt`, módulo `flaccore/` |
| Download de playlists | `A/download/PlaylistDownloadCoordinator.kt`, `A/ui/screens/playlist/download/` |
| Banco | `database/src/main/kotlin/moe/rukamori/archivetune/db/MusicDatabase.kt` |
| Spotify | módulo `spotifycore/`, `A/spotify/` |
| IA | `A/ai/AiTextService.kt`, `A/ai/OpenAiCredentialStore.kt` |
| Rotas de configurações | `A/ui/navigation/SettingsRoutes.kt` |
| Publicação | `.github/workflows/release.yml` |

## 3. O que melhorou

### 3.1 Áudio

- **FLAC por FFmpeg dentro do app** (`nextlib-media3ext 1.10.1-0.13.0`). Não depende mais do decodificador do fabricante.
- **Áudio Puro em 24-bit por padrão** (`DefaultHiResOutput = true`). Antes, FLAC 24-bit era reduzido para 16-bit.
- **Retorno automático a 16-bit quando necessário.** Equalizador, efeitos, transições e pular silêncio exigem PCM 16-bit, porque o Media3 ignora processadores de áudio em float. `PureSound.hiResAllowed()` decide isso.
- **Velocidade e tom** são tratados no `PrecisionSink`. Com velocidade diferente de 1x, a saída vira 16-bit; ao voltar para 1x, volta a float.
- **`PrecisionSink`**: não quebra na troca entre mono e estéreo, só consome o buffer quando ele foi aceito e não aplica mais `tanh`.
- **USB DAC**: aceita volume mínimo de −36 dB, prioriza a saída de fone e converte mono para estéreo.
- **Normalização** respeita a preferência; os efeitos ficam fora até o estado do Audio Lab carregar.
- **Pré-carregamento** grava no cache do player, e não mais no cache permanente de downloads.
- **Índice em memória dos arquivos locais** (`LocalAudioIndex.kt`) evita varrer a pasta a cada troca de música.

### 3.2 Downloads

- **Três formatos sempre visíveis**: FLAC (Qobuz), MP3 320 (Qobuz) e YouTube Music (Opus/AAC), para playlists do Spotify e do YouTube Music e para álbuns.
- **Gravação em `Music/ZeroPlayer`** por MediaStore no Android 10 ou mais novo, sem escolher pasta. `Music/YumaPlayer` continua só para leitura.
- **Download paralelo seguro**: cada segmento exige `HTTP 206` e `Content-Range` exato. Uma resposta `200` volta ao modo linear. Antes, isso podia corromper o FLAC.
- **Qobuz**: aceita vários App Secrets com rotação, respeita `Retry-After` e passa pelo limitador de pedidos. O WorkManager usa 4 tarefas simultâneas.
- **Notificação do YouTube Music** limitada a uma atualização por segundo (v2.0.3).
- **Falhas com motivo**, nova tentativa que mantém o formato, exportação M3U e exportação de arquivos com notificação.

### 3.3 Banco e fila

- **Migrações até a v42** com cópia de segurança antes de atualizar (`song.db.pre-upgrade.bak`).
- **Busca sem acento** (FTS4 com `unicode61`) e busca por nome do artista.
- **Índices novos** em `song(isrc, liked, inLibrary)` e `event(timestamp)`.
- **Fila em JSON** (`queue_v2.json`), com gravação atômica.
- **Fila antiga recuperada** ao atualizar da 2.0.0 ou anterior (v2.0.3).

### 3.4 Spotify e IA

- **Spotify**: espera global pelo `Retry-After`, limite de pedidos simultâneos, pedidos repetidos unificados e detecção de mudança na playlist por `snapshotId`. Links `/track/` abrem no app.
- **Login do Spotify** não apaga mais os cookies do YouTube.
- **Músicas do Spotify sem correspondência** não fecham mais o app (v2.0.4).
- **IA**: chave cifrada no Android Keystore (AES-GCM), botão para remover a chave, `max_completion_tokens` nos modelos novos e tradução em JSON por ID de linha.

### 3.5 Interface, segurança e build

- Rotas de Integrações corrigidas com constantes em `SettingsRoutes.kt`.
- Shaders com alternativa quando a GPU falha, avatar sem bitmap de hardware e capas decodificadas com limite de tamanho.
- `DebugActivity` não é mais exportada. Há `network_security_config.xml` no lugar de `usesCleartextTraffic="true"`.
- `targetSdk` passou de 37 para 35. Os `abiFilters` ficam só nos flavors.
- Textos fixos movidos para recursos em inglês e português do Brasil.

## 4. O que foi removido

### 4.1 Módulos apagados

`addons/`, `canvas/`, `lastfm/`, `lyrics/betterlyrics/`, `lyrics/kugou/`, `lyrics/simpmusic/`, `shazamkit/` e `tidalsync/`. A lista completa de arquivos está no apêndice B.

### 4.2 Código apagado

| Arquivo | Motivo |
|---|---|
| `StageAudioProcessor.kt`, `StageModels.kt`, `StageNative.kt` | Recurso Stage removido |
| `CommunityPage.kt` | Página de comunidade sem uso |
| `ProfileAvatarBadge.kt`, `ProfileIdentityCard.kt` | Sem uso na tela de conta |
| `ui/screens/stats/route/StatsScreen.kt` | Duplicado |
| `ToolbarOverflowMenu.kt` (designsystem) | Sem uso |
| 11 arquivos de `core/innertube` | Duplicados |
| `AiTextServiceOpenRouterTest.kt` | Testava um provedor de IA removido |
| `assets/yuma_logo.png`, `assets/yuma_readme.png` | Marca antiga |

### 4.3 Permissões e manifesto

- Removidos: `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE` e a biblioteca `org.apache.http.legacy`.
- Adicionados: `WRITE_EXTERNAL_STORAGE` só até o Android 9 (`maxSdkVersion=28`), `android.hardware.usb.host` opcional e links `/track/` do Spotify.

### 4.4 Preferências

Foram removidas 85 chaves de `PreferenceKeys.kt`, dos grupos AOD, Canvas, Together, ListenBrainz, Last.fm, Discord, Addons, letras (KuGou, BetterLyrics, SimpMusic) e IA de outros provedores. A chave `ai_api_key`, em texto puro, deu lugar a `openai_api_key_enc`. A lista está no apêndice C.

### 4.5 Restos conhecidos

| Onde | Situação |
|---|---|
| `A/storage/BackupRestoreViewModel.kt`, `ACCOUNT_PREF_KEYS` | Cita chaves de Last.fm, ListenBrainz e Discord. **Não apague sem analisar:** a lista trata dados de conta no backup e pode proteger credenciais antigas |
| `lyrics/settings.gradle.kts` | Ainda inclui `:kugou`, `:simpmusic` e `:betterlyrics`. O build da raiz usa `settings.gradle.kts` da raiz, não este |
| `release.yml`, `build.yml`, `build_fast.yml`, `build_pull_request.yml`, `lint.yml` | Passam segredos sem uso (`LASTFM_*`, `CANVAS_BEARER_TOKEN`; dois deles também `TOGETHER_BEARER_TOKEN`) |
| Modelos de issue e pull request, `README.md`, `CONTRIBUTING.md`, `PRIVACY.md` | Têm menções ao nome antigo ou a recursos removidos; não foram revisados |
| Comentários em `spotifycore/` | Citam conversão para TIDAL; não há código TIDAL ativo |
| Cabeçalhos `github.com/MuwMx/YumaPlayer` | São créditos GPL-3.0. **Mantenha** |

`STATUS_E_PENDENCIAS.md` e `AUDITORIA_ZERO_PLAYER.md` são anteriores a este trabalho. Para o estado atual, use este documento.

## 5. Correções feitas depois da auditoria

### 5.1 Áudio Puro reduzia FLAC 24-bit para 16-bit (`f1a104be`, v2.0.1)

- **Causa:** a saída de alta resolução vinha desligada, e ligar o Áudio Puro não a ativava.
- **Correção:** ativa por padrão e no Áudio Puro. Quem desligou a opção manualmente continua com ela desligada.
- **Erro no caminho:** a primeira versão quebrou o controle de velocidade. O `DefaultAudioSink` em float devolve 1x ao player. Por isso o `PrecisionSink` guarda `tempo`, `skipSilence`, `reapplyTempo` e `inFlight`.
- **Comprovação:** APK oficial 2.0.1 com FLAC 24/96 em float a 96 kHz. A velocidade 0,5x foi testada em build local.

### 5.2 APKs FOSS com assinatura errada (`6d930fa0`, v2.0.2)

- **Causa:** o `release.yml` assinava o APK, mas publicava o arquivo original quando a variante era FOSS.
- **Correção:** todas as variantes publicam o `*-signed.apk`.
- **Comprovação:** os quatro APKs da 2.0.2, da 2.0.3 e da 2.0.4 têm o certificado `4e83b409777b890781a3794e578bf20199ee32046753edfba60eb0199ffec970`.

### 5.3 Fila perdida ao atualizar (`ce9a5cf2`, v2.0.3)

- **Causa:** até a 2.0.0, a fila era gravada com serialização Java. O R8 renomeava classes e campos de forma diferente em cada build, e o `ObjectInputStream` não encontrava as classes.
- **Correção:** `LegacyQueueReader.kt` lê o arquivo pela estrutura, sem carregar classes. O R8 nomeia os campos na ordem em que foram declarados, então ordenar pelo nome recupera a ordem original. Os tipos precisam bater exatamente, ou a leitura é recusada.
- **Comprovação:** arquivos reais da 1.4.9 e da 2.0.0 em `app/src/test/resources/legacy-queue/`, e atualização com o APK oficial.
- **Limite:** a 2.0.1 e a 2.0.2 apagavam o arquivo antigo. Quem passou por elas não recupera a fila.

### 5.4 Migração do banco falhava (`cf7e6ac8`, v2.0.3)

- **Causa:** `DatabaseCallback.onOpen` cria `index_playlist_browseId` fora do esquema do Room. Na atualização, o Room encontrava um índice inesperado e recusava a migração. Só o reparo automático evitava perda de dados.
- **Correção:** `MIGRATION_41_42` remove o índice, e o `onOpen` o recria.
- **Comprovação:** teste unitário a partir das versões 38, 39, 40 e 41, e atualização com o APK oficial.

### 5.5 Notificações demais em downloads em lote (`19ffb954`, v2.0.3)

- **Causa:** o `DownloadService` do Media3 publica a notificação a cada mudança de estado de cada download. O Android descarta o que passa de 5 por segundo.
- **Correção:** `ExoDownloadService` usa `FOREGROUND_NOTIFICATION_ID_NONE` e mostra a própria notificação, com `UpdateThrottle`.
- **Comprovação:** num lote de 100 músicas, de 193 para 47 atualizações, e o pico caiu de 17 para 1 por segundo.

### 5.6 Workflow de testes (`721d2abb`, v2.0.3)

`unit_tests.yml` citava `:addons`, `:canvas` e `:tidalsync`. Os módulos foram retirados. As mesmas tarefas passaram neste PC; o workflow não rodou no GitHub.

### 5.7 App fechava com músicas do Spotify (`cb4f2854`, v2.0.4)

- **Causa:** uma música com ID provisório `spotify:<id>` era gravada como correspondência dela mesma, e a reprodução entrava em recursão infinita. O erro existia desde a v1.4.5.
- **Correção:** o banco não grava mais esse registro, apaga os que existem ao abrir, e a busca não devolve IDs provisórios.
- **Comprovação:** APK oficial. A 2.0.3 fechou com o registro defeituoso; depois de atualizar para a 2.0.4, a mesma música tocou. Detalhes na seção 14.

## 6. Itens da auditoria

A descrição completa de cada item, com causa e arquivos, está em `AUDITORIA_COMPLETA_100_ZERO_PLAYER.md`. As linhas citadas lá são da v2.0.0 e mudaram.

### Fase 1 (`bde3c642`)

| Item | Assunto | Comprovação |
|---|---|---|
| P0-1 | Fechamento do app em Integrações | Build local |
| P0-3 | Fila quebrada pelo R8 | APK oficial |
| P0-4 | Fluxo de permissões | Só código |
| P0-7 | Migração do Room e FTS4 | APK oficial |
| P0-10 | `DebugActivity` e permissões sem uso | APK inspecionado (build local) |
| P1-17 | Corrotinas sem supervisão nas entidades | Só código |
| P1-18 | `Song.format` nulo e índices ausentes | Índices: teste unitário; o resto: só código |

### Fase 2 (`3131a16c`)

| Item | Assunto | Comprovação |
|---|---|---|
| P0-2 | Falhas, notificações e corrupção no download FLAC | Validação de `206` e pasta: teste unitário; download real: não testado |
| P0-5 | Limite de pedidos no Qobuz | Teste unitário |
| P0-6 | Vários App Secrets do Qobuz | Teste unitário |
| P0-9 | Ordem de gravação no download de playlists do Spotify | Só código |
| P1-1 | Opção do YouTube Music sempre visível | Build local e teste unitário |
| P1-6 | FLAC para playlists e álbuns do YouTube Music | Seletor em build local; download em FLAC: não testado |
| P1-7 | Nova tentativa, etiquetas e M3U | Só código |
| P1-15 | Playlists longas e confirmação ao remover | Lote de 100 em build local; o resto: só código |
| P1-19 | Tela de Downloads | Só código |
| P2-10 | Cursor de downloads aberto | Só código |
| P2-17 | Cancelamento e itens já na fila | Só código |

### Fase 3 (`dbf2026b`)

| Item | Assunto | Comprovação |
|---|---|---|
| P0-8 | FLAC 24-bit reduzido e falta de decodificador | APK oficial para 24/96; USB DAC: não testado |
| P1-5 | Normalização ativa quando desligada | Só código |
| P1-9 | Pré-carregamento no cache permanente | Só código |
| P1-10 | `PrecisionSink` em mono e estéreo | Teste unitário e build local |
| P1-13 | USB DAC identificado como alto-falante | Não testado com DAC |
| P1-14 | Volume e descritores do USB DAC | Volume: teste unitário; DAC real: não testado |
| P2-9 | Troca para a thread principal no resolvedor FLAC | Só código |
| P2-11 | Saída float e início em primeiro plano | Float: APK oficial; início: só código |
| P2-12 | Índice local de FLAC | Só código |
| P2-13 | Bitrate mostrado errado | Só código |
| P3-1 | Remoção do Stage | Busca no código sem referências |
| P3-4 | Ordem aleatória entre decks e DACs distintos | Só código |

### Fase 4 (`c36eb179`)

| Item | Assunto | Comprovação |
|---|---|---|
| P1-2 | IA só OpenAI e chave cifrada | Tela aberta em build local; chamada real: não testada |
| P1-3 | Erro 429 do Spotify | Teste unitário |
| P1-4 | FLAC não encontrado no Qobuz | Comparação de nomes: teste unitário; Qobuz real: não testado |
| P1-8 | Modelos novos da OpenAI | Teste unitário |
| P1-11 | Avatar e brilho do perfil | Tela aberta em build local |
| P1-12 | Shader e recomposições no fundo do player | Só código |
| P1-16 | Login do Spotify apagava cookies do YouTube | Só código |
| P2-1 | Tela de armazenamento em branco | Só código |
| P2-2 | Cache do `SpotifyMapper` entre threads | Só código |
| P2-3 | Download de playlist preso em "identificando" | Só código |
| P2-4 | Registro de erro falso ao abrir | Só código |
| P2-5 | Shaders sem proteção | Só código |
| P2-6 | Capas grandes em memória | Só código |
| P2-7 | Limpeza do Gradle | Builds aprovados |
| P2-8 | Pastas e marca antigas | Só código; restos na seção 4.5 |
| P2-14 | Tradução chamava um serviço removido | Só código |
| P2-15 | Romanização | Teste unitário |
| P2-16 | AutoEQ lido na thread principal | Só código |
| P2-18 | Mudança em playlist do Spotify com o mesmo total | Teste unitário |
| P2-19 | Descurtir em todas as fontes | Teste unitário |
| P2-20 | Textos fixos e espaço livre | Só código |
| P2-21 | FLAC com ID3 no cache e manifesto | FLAC com ID3: teste unitário; o resto: só código |
| P3-2 | Código sem uso na conta | Arquivos apagados |
| P3-3 | Tela de Downloads e miniaturas | Miniaturas: teste unitário; o resto: só código |
| P3-5 | Busca sem acento e por artista | Teste unitário |

P2-9 a P2-13 e P2-17 ficaram nas fases 2 e 3. A seção 8 da auditoria lista ideias futuras que não faziam parte das fases.

## 7. Resultados dos testes

| Verificação | Resultado |
|---|---|
| Build completo na Fase 5 (20 Debug e 20 Release com R8) | Aprovado em 2h53 |
| Testes unitários antes da v2.0.3 | 909 testes, 0 falhas, 21 pulados |
| Migração instrumentada do Room | 2 de 2 |
| Atualização oficial GMS 1.4.9, 2.0.0 e 2.0.2 para 2.0.3 | 100 músicas, playlist e fila mantidas |
| Atualização oficial FOSS arm64 2.0.2 para 2.0.3 | 100 músicas, playlist e fila mantidas |
| Lote do YouTube Music em build local da 2.0.3 | 100 de 100 em três rodadas; 99 e 98 em outras duas |
| Lote com queda e retorno da rede | 98 de 100 |
| Cancelar pela notificação | Aprovado |
| Lote com o APK oficial da 2.0.3 | **Bloqueado pelo YouTube** (seção 8) |
| Portão da v2.0.4 | `BUILD SUCCESSFUL`: 809 testes nos três módulos do portão, 0 falhas, 21 pulados |
| Atualização oficial GMS universal 2.0.3 para 2.0.4, com o registro defeituoso | Não fechou; a música tocou |
| Workflows de release e lint da v2.0.4 | Passaram |
| Quatro APKs oficiais da v2.0.4 | Assinatura, versão, alinhamento e SHA-256 conferidos |

Dos 21 testes pulados, 20 são de `DjFilter` e `ShelfResponse` e 1 é de `SkipSilence`, conforme a contagem da Fase 5.

### APKs da v2.0.4

| APK | SHA-256 |
|---|---|
| `app-gms-mobile-arm64-release.apk` | `5ca80512ed1841ca037994e4ce8cd7f0958cc5a2e3c23950d8e35a1e0ec9da18` |
| `app-gms-mobile-universal-release.apk` | `c5865b2614f84fea96b978b08261058c18314e6435a4e144d10b2d80a3362b5e` |
| `app-foss-mobile-arm64-release.apk` | `fef86ed69ffe2a803c5941a488fe17ba30e0712b80b0af8b80d60279e3a9a153` |
| `app-foss-mobile-universal-release.apk` | `42298a1c024ae6f7f4e26b18c63f14fed04002f2320928e02604ca7d3c119fb1` |

## 8. Problemas em aberto

O fechamento com músicas do Spotify foi corrigido na v2.0.4 e saiu desta lista.

1. **FLAC baixado pode não ser usado.** Hipótese pela leitura do código, não testada: uma música do Spotify baixada do Qobuz sem correspondência no YouTube pode tocar pelo YouTube, e não pelo arquivo. Sem internet, pode não tocar. Detalhes no fim da parte sobre o fechamento, na seção 14.
2. **Bloqueio do YouTube.** No último lote, com o APK oficial da 2.0.3, nenhuma música terminou e 18 falharam. Erro: `YouTube playback bot detection blocked all stream clients`. Causa provável: cerca de dez lotes da mesma playlist na mesma noite, sem login. **Não repita lotes grandes em sequência.**
3. **Erro 403.** Numa rodada anterior, 21 downloads falharam, e o registro mostrava `Response code: 403`. Não se repetiu em três tentativas. A causa não foi confirmada.
4. **Falhas isoladas.** Vários lotes terminaram com 1 ou 2 falhas, inclusive na 2.0.2. A causa não foi investigada.
5. **Volta ao 24-bit.** Ao desligar um efeito no meio da faixa, a saída só volta a 24-bit na faixa seguinte.
6. **Erro de leitura no cache de áudio.** Apareceu uma vez nos logs da 2.0.2. A causa não foi confirmada (seção 14).
7. **FOSS arm64 2.0.0 e 2.0.1.** Precisam de backup e reinstalação, porque usam chaves de teste que não existem mais. Não há correção por código.

## 9. O que não foi testado

| Item | O que falta |
|---|---|
| Celular físico | Todos os fluxos na 2.0.3 e na 2.0.4 |
| Qobuz | Login, FLAC, MP3 320, rotação de App Secrets e erro 429 com conta real |
| Armazenamento | Gravação em `Music/ZeroPlayer`, pasta escolhida e cartão SD |
| OpenAI | Tradução e mixes com chave real |
| Spotify | Login e conversão de playlist com conta real; a resposta ao erro 429 apareceu nos logs da 2.0.2 |
| USB DAC | Volume, taxa de amostragem e saída direta |
| Pular silêncio e transições com FLAC 24-bit | Comportamento em aparelho |
| Android 8 a 11 | Retomada automática de downloads, refeita em `ExoDownloadService.updateRestartSchedule()` |
| GMS arm64 e os dois FOSS oficiais da 2.0.4 | Instalação; só assinatura, versão e alinhamento foram conferidos |
| APKs de TV, `armeabi`, `x86` e `x86_64` | Compilados, nunca abertos |
| `unit_tests.yml` | Execução no GitHub |

## 10. Cuidados ao alterar o código

- **Próxima versão do banco (43).** Remova `index_playlist_browseId` na migração que chegar à versão nova, como faz `MIGRATION_41_42`. Sem isso, o erro da seção 5.4 volta. Exporte o esquema e amplie `MusicDatabaseMigrationTest`.
- **`UniversalMigration`.** As versões 33 a 35 e 38 a 41 usam migrações explícitas. Uma migração universal nessas versões substituiria a cadeia sem aviso.
- **IDs provisórios do Spotify.** `spotify:<id>` nunca pode ser gravado como `youtubeId` em `spotify_match` nem devolvido por `SpotifyPlaceholders.resolve`. `resolvePlaybackDataSpec` chama a si mesma com o resultado.
- **Fila.** Não apague `LegacyQueueReader`, os arquivos `.ser` de teste nem a regra de `MediaMetadata` no ProGuard enquanto houver usuários na 2.0.0 ou anterior.
- **Atualização do Media3.** `ExoDownloadService` copia o valor de uma constante privada (`ACTION_RESTART`). `nextlib-media3ext` precisa ser da mesma versão do Media3.
- **Saída float.** O `DefaultAudioSink` ignora processadores de áudio em float. Um efeito novo precisa entrar em `HiResIncompatibleBlockers`, no `PureSound.kt`, ou não terá efeito.
- **R8.** Classes gravadas em disco pelo nome quebram entre versões. Prefira JSON com `kotlinx.serialization`.
- **Versões já publicadas.** Todo push de versão precisa de `versionCode` maior e `versionName` novo.

## 11. Como compilar e testar no Windows

Portão obrigatório antes de commitar, no PowerShell:

```powershell
$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug --max-workers=2 "-Dorg.gradle.jvmargs=-Xmx6g -XX:MaxMetaspaceSize=1g" "-Pkotlin.daemon.jvmargs=-Xmx6g"
```

- `assembleDebug` na raiz compila 20 variantes e ficou sem memória neste PC. O build completo só passou com `--max-workers=1 --no-parallel` e os mesmos limites de memória.
- `testDebugUnitTest` na raiz não roda os testes do `:app`, que só existem por variante.
- O Release local usa a chave de debug, porque a chave oficial fica só nos segredos do GitHub. Ele não instala por cima de um APK oficial.
- O emulador fechou sozinho (código 139) em várias execuções com `-no-window`. Com janela e `-gpu host`, funcionou.

## 12. Como uma versão é publicada

1. Aumentar `versionCode` e `versionName` em `app/build.gradle.kts`.
2. Escrever as notas em `.github/workflows/release.yml`, no bloco `ZERO_NOTES_EOF`, e renomear o título da versão anterior para "Da versão X".
3. Rodar o portão, commitar e, **com autorização do dono**, fazer o merge e o push na `main`.
4. O workflow compila `gms` e `foss` em `arm64` e `universal`, assina e publica. Da 2.0.1 à 2.0.4, levou de 12 a 16 minutos.
5. Baixar os APKs e conferir assinatura, versão e SHA-256.

## 13. Próximos passos sugeridos

1. Atualizar o celular para a 2.0.4, abrir o app e tocar músicas do Spotify. Se fechar de novo, enviar o novo registro.
2. Testar o Qobuz com conta real, conferindo o arquivo em `Music/ZeroPlayer`.
3. Baixar do Qobuz uma música do Spotify sem correspondência no YouTube, desligar a internet e tocar. Isso confirma ou descarta o item 1 da seção 8.
4. Depois de algumas horas sem testes, baixar uma playlist pequena do YouTube Music com a 2.0.4.
5. Testar FLAC 24-bit num USB DAC.
6. Testar login e conversão de playlist do Spotify.
7. Testar a tradução com chave real da OpenAI.
8. Se as falhas isoladas continuarem, investigar a causa no registro do `DownloadManager`.

## 14. Logs do celular (12/12/2026)

Quatro arquivos enviados pelo usuário: `Crashlog.txt`, `Crashlog1.txt`, `log.txt` e `log1.txt`.

| Item | Valor |
|---|---|
| Aparelho | Samsung Galaxy S25+ (SM-S936B), Android 17 (SDK 37) |
| Versão do app | 2.0.2 (versionCode 31), **não a 2.0.3** |
| APK | `app-gms-mobile-arm64-release.apk` oficial, identificado pelo `r8-map-id` `8e897a9a…` |
| Fechamentos | 01:20:24 e 01:29:21, com a mesma causa |
| Registro comum | 01:27:24 a 01:27:46, entre os dois fechamentos |

| Achado | Gravidade | Situação |
|---|---|---|
| O app fecha ao tocar ou preparar certas músicas do Spotify | **Crítica** | Corrigido na v2.0.4 |
| Erro de leitura no áudio em cache | Média | Aberto; causa não confirmada |
| Spotify respondeu erro 429 | Baixa | O app respeitou a espera |
| Erro de trava do SQLite | Baixa | Apareceu uma vez, sem efeito visível no registro |

### Fechamento por recursão infinita

- **Erro:** `java.lang.StackOverflowError: stack size 4107KB`. A mesma função aparece mais de 700 vezes seguidas nos dois arquivos.
- **Função:** `resolvePlaybackDataSpec`, em `app/src/main/kotlin/moe/rukamori/archivetune/playback/service/MusicServicePlayback.kt:61`. O bytecode do APK oficial da 2.0.2 confirma que é ela (`hx5.a`).

Como acontece:

1. No download de playlist do Spotify pelo Qobuz, uma música sem correspondência no YouTube recebe o ID provisório `spotify:<id>`. Isso ocorre em `buildDirectQobuzMetadata`, em `SpotifyPlaylistDownload.kt`.
2. `MusicDatabase.insert(mediaMetadata)` grava em `spotify_match` que o ID `<id>` corresponde a `spotify:<id>`. A música passa a apontar para ela mesma.
3. Ao tocar, `resolvePlaybackDataSpec` procura o ID do YouTube, recebe de volta `spotify:<id>` e chama a si mesma, sem fim.

O que está comprovado:

- A recursão: nos dois logs e no bytecode.
- A gravação da correspondência errada: um teste temporário no banco gravou `youtubeId=spotify:<id>`. O teste foi apagado depois.
- **Não comprovado:** que o usuário chegou ao erro por um download do Qobuz. Os logs não mostram a música nem a ação anterior.

Alcance:

- As duas partes do código existem da v1.4.5 à v2.0.3. Não é uma regressão desta série de versões.
- Atualizar para a 2.0.3 **não resolve**. A correspondência errada fica salva no banco.
- O app prepara as próximas músicas da fila (`SpotifyPlaceholderLookahead.kt`). Por isso, ele pode fechar antes de a música afetada começar.

Corrigido na **v2.0.4** (`cb4f2854`):

1. `MusicDatabase.insert` e `MusicDatabase.update` não gravam mais uma correspondência quando o ID da música começa com `spotify:`.
2. `DatabaseCallback.onOpen` apaga, ao abrir o banco, as correspondências defeituosas que já existem. Por isso, basta atualizar o app.
3. `SpotifyPlaceholders.resolve` nunca devolve outro ID provisório. A música é tratada como sem correspondência, e a recursão não acontece.

| Verificação | Resultado |
|---|---|
| Testes novos sem a correção | 3 falharam, como esperado |
| Portão do projeto com a correção | `BUILD SUCCESSFUL`: database 13, app 710 (21 pulados), flaccore 86, 0 falhas |
| APK oficial da 2.0.3, com o registro defeituoso | Fechou ao abrir o app, com o mesmo `StackOverflowError` |
| Build Debug corrigido, com o mesmo registro | Não fechou e tocou. As outras 424 correspondências do banco foram mantidas |
| Release local da 2.0.4, com o mesmo registro | Não fechou e tocou |
| **Atualização da 2.0.3 para a 2.0.4, as duas com APK oficial** | O registro foi trocado pelo ID certo do YouTube, e a música tocou, sem fechamentos |

O registro defeituoso foi colocado no banco manualmente. O caminho completo, com um download real do Qobuz, não foi testado. O celular que enviou os logs também não foi testado com a 2.0.4.

**A conferir com conta Qobuz:** pela leitura do código, uma música baixada com ID provisório pode tocar pelo YouTube, e não pelo arquivo FLAC baixado. `resolveFlacPlaybackDataSpec` procura o arquivo pelos dados do ID do YouTube, que podem ainda não estar no banco. Sem internet, ela pode não tocar. Isso não foi testado nem alterado.

### Erro de leitura no áudio em cache

- **Erro:** `IllegalStateException: No valid varint length mask found`, às 01:27:33, no leitor WebM do Media3.
- **Reação do app:** o `StreamErrorRouter` identificou cache corrompido ou incompleto (`fullyCached=false`), limpou o cache e tentou de novo.
- **Resultado da nova tentativa:** desconhecido. O erro não se repetiu nos 13 segundos seguintes, mas o registro também não mostra outro decodificador de áudio sendo aberto.
- **Hipótese, não confirmada:** partes de dois formatos do YouTube no mesmo cache. A chave `stream_v2_YT_MUSIC_<id>` não inclui o formato. Já existe uma proteção em `PlaybackFormatPersist.kt`, que pode não cobrir todos os casos.

### Outros registros

- **Spotify 429:** `me/player/recently-played` e `me/top/tracks` pediram 46 segundos de espera. O app desistiu na hora, como previsto. Isso mostra que havia uma sessão do Spotify ativa no celular.
- **SQLite:** `POSIX Error : 9 SQLite Error : 3850`, uma falha de trava de arquivo, às 01:27:27. O registro não mostra qual banco nem a causa.
- **`log1.txt`:** tem uma linha, o início do download do script do player do YouTube. O `log.txt` mostra que esse download terminou bem, 150 ms depois.
- **Mensagens da Samsung, Adreno e Kumiho:** são do sistema. Nenhuma está ligada aos fechamentos.

Os logs não mostram testes de Qobuz, FLAC 24-bit, USB DAC ou OpenAI.

## Apêndice A: commits

```text
bde3c642  11/12/2026 12:22  fix(phase1): fix integrations routes, room fts4 migration, json queue, manifest and permissions
3131a16c  11/12/2026 13:46  fix(phase2): restore downloads, saf/mediastore, youtube opus and unified playlist flac conversion
dbf2026b  11/12/2026 14:47  fix(phase3): restore 24-bit flac playback, precision sink, usb dac pass and pure audio
c36eb179  11/12/2026 16:08  fix(phase4): openai-only ai, shaders, spotify 429, flac matcher, gradle cleanup and dead code removal
f1a104be  11/12/2026 21:02  fix(phase5): keep 24-bit FLAC untruncated in pure audio by default
b5722892  11/12/2026 21:02  docs: add project rules, full audit and phase-by-phase audit skill
11a518bf  11/12/2026 21:03  chore(release): bump version to 2.0.1 (versionCode 30)
35e9cd77  11/12/2026 21:03  Merge fix/auditoria-completa-v2 into main (v2.0.1)
6d930fa0  11/12/2026 22:03  fix(release): publish the signed FOSS APKs and bump version to 2.0.2
5e6f563c  11/12/2026 22:08  Merge fix/foss-release-signing into main (v2.0.2)
cf7e6ac8  11/12/2026 23:30  fix(database): drop the runtime playlist index before upgrading to v42
ce9a5cf2  11/12/2026 23:30  fix(queue): restore queue.bin files saved by R8-obfuscated releases
19ffb954  11/12/2026 23:30  fix(download): limit the progress notification to one update per second
721d2abb  11/12/2026 23:30  ci: remove deleted modules from the unit test workflow
951782ec  11/12/2026 23:54  chore(release): bump version to 2.0.3 (versionCode 32)
8df48786  11/12/2026 23:54  Merge fix/known-issues into main (v2.0.3)
cb4f2854  12/12/2026 02:07  fix(spotify): stop the crash when a track is stored as its own match
122c8914  12/12/2026 02:09  chore(release): bump version to 2.0.4 (versionCode 33)
0629d8de  12/12/2026 02:25  Merge fix/spotify-self-match into main (v2.0.4)
```

## Apêndice B: arquivos apagados (100)

```text
addons/build.gradle.kts
addons/src/main/kotlin/moe/rukamori/archivetune/addons/AddonJsHostPolyfills.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/AddonJsPreprocessor.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/AddonManager.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/AddonModels.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/AddonResponseParser.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/AddonUrlDetector.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/BitChordHttpAddonClient.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/BitChordIndexLoader.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/QuickJsAddonRuntime.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/QuickJsHttpTransport.kt
addons/src/main/kotlin/moe/rukamori/archivetune/addons/SharedCalls.kt
addons/src/test/kotlin/moe/rukamori/archivetune/addons/AddonJsPreprocessorTest.kt
addons/src/test/kotlin/moe/rukamori/archivetune/addons/AddonManagerTest.kt
addons/src/test/kotlin/moe/rukamori/archivetune/addons/AddonResponseParserTest.kt
addons/src/test/kotlin/moe/rukamori/archivetune/addons/AddonUrlDetectorTest.kt
addons/src/test/kotlin/moe/rukamori/archivetune/addons/BitChordIndexLoaderTest.kt
addons/src/test/kotlin/moe/rukamori/archivetune/addons/SharedCallsTest.kt
app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/onboarding/pages/CommunityPage.kt
app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/header/ProfileAvatarBadge.kt
app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/header/ProfileIdentityCard.kt
app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/stats/route/StatsScreen.kt
app/src/test/kotlin/moe/rukamori/archivetune/ai/AiTextServiceOpenRouterTest.kt
assets/yuma_logo.png
assets/yuma_readme.png
canvas/build.gradle.kts
canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/AppleMusicProvider.kt
canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/AppleMusicWebToken.kt
canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/ArchiveTuneCanvas.kt
canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/CanvasSource.kt
canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/SpotifyCanvasProvider.kt
canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/models/CanvasArtworkIdentity.kt
canvas/src/main/kotlin/moe/rukamori/archivetune/canvas/models/CanvasArtworkModel.kt
canvas/src/test/kotlin/moe/rukamori/archivetune/canvas/CanvasArtworkIdentityTest.kt
canvas/src/test/kotlin/moe/rukamori/archivetune/canvas/CanvasFacadeContractTest.kt
canvas/src/test/kotlin/moe/rukamori/archivetune/canvas/CanvasSourceTest.kt
core/audio-dsp/src/main/kotlin/moe/rukamori/archivetune/audiodsp/StageAudioProcessor.kt
core/audio-dsp/src/main/kotlin/moe/rukamori/archivetune/audiodsp/StageModels.kt
core/audio-dsp/src/main/kotlin/moe/rukamori/archivetune/audiodsp/StageNative.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/AuthSessionStore.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/DislikeClient.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/InnerTubeAccount.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/InnerTubeBrowse.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/InnerTubeHttp.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/InnerTubeLibrary.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/InnerTubePlayback.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/LibraryFilter.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/MediaInfoResolver.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/PlaybackAuthState.kt
core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/PlayerFormatResolver.kt
designsystem/src/main/kotlin/moe/rukamori/archivetune/ui/component/ToolbarOverflowMenu.kt
lastfm/.gitignore
lastfm/build.gradle.kts
lastfm/src/main/kotlin/moe/rukamori/archivetune/lastfm/LastFM.kt
lastfm/src/main/kotlin/moe/rukamori/archivetune/lastfm/models/Authentication.kt
lyrics/betterlyrics/.gitignore
lyrics/betterlyrics/build.gradle.kts
lyrics/betterlyrics/src/main/kotlin/TestTTML.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/BetterLyrics.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/BetterLyricsClient.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/QRCParser.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/TTMLParser.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/TtmlModels.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/TtmlSpanHandler.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/TtmlTimeParser.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/TtmlXmlUtils.kt
lyrics/betterlyrics/src/main/kotlin/moe/rukamori/archivetune/betterlyrics/models/Track.kt
lyrics/kugou/.gitignore
lyrics/kugou/build.gradle.kts
lyrics/kugou/src/main/kotlin/moe/rukamori/archivetune/kugou/KuGou.kt
lyrics/kugou/src/main/kotlin/moe/rukamori/archivetune/kugou/models/DownloadLyricsResponse.kt
lyrics/kugou/src/main/kotlin/moe/rukamori/archivetune/kugou/models/Keyword.kt
lyrics/kugou/src/main/kotlin/moe/rukamori/archivetune/kugou/models/SearchLyricsResponse.kt
lyrics/kugou/src/main/kotlin/moe/rukamori/archivetune/kugou/models/SearchSongResponse.kt
lyrics/simpmusic/.gitignore
lyrics/simpmusic/build.gradle.kts
lyrics/simpmusic/src/main/kotlin/moe/rukamori/archivetune/simpmusic/SimpMusicLyrics.kt
lyrics/simpmusic/src/main/kotlin/moe/rukamori/archivetune/simpmusic/models/LyricsResponse.kt
shazamkit/build.gradle.kts
shazamkit/src/main/AndroidManifest.xml
shazamkit/src/main/kotlin/moe/rukamori/archivetune/shazamkit/Shazam.kt
shazamkit/src/main/kotlin/moe/rukamori/archivetune/shazamkit/ShazamSignatureGenerator.kt
shazamkit/src/main/kotlin/moe/rukamori/archivetune/shazamkit/models/ShazamModels.kt
tidalsync/build.gradle.kts
tidalsync/src/com/zeroplayer/tidalsync/Http.kt
tidalsync/src/com/zeroplayer/tidalsync/IsoDuration.kt
tidalsync/src/com/zeroplayer/tidalsync/LibraryDedup.kt
tidalsync/src/com/zeroplayer/tidalsync/LocalMatcher.kt
tidalsync/src/com/zeroplayer/tidalsync/LoginHelp.kt
tidalsync/src/com/zeroplayer/tidalsync/Models.kt
tidalsync/src/com/zeroplayer/tidalsync/OkHttpTransport.kt
tidalsync/src/com/zeroplayer/tidalsync/PlaylistConverter.kt
tidalsync/src/com/zeroplayer/tidalsync/TidalAuth.kt
tidalsync/src/com/zeroplayer/tidalsync/TidalCatalog.kt
tidalsync/src/com/zeroplayer/tidalsync/TrackMatcher.kt
tidalsync/test/com/zeroplayer/tidalsync/LibraryDedupTest.kt
tidalsync/test/com/zeroplayer/tidalsync/LocalMatcherTest.kt
tidalsync/test/com/zeroplayer/tidalsync/LoginHelpTest.kt
tidalsync/test/com/zeroplayer/tidalsync/TidalApiTest.kt
tidalsync/test/com/zeroplayer/tidalsync/TrackMatcherTest.kt
```

## Apêndice C: preferências removidas (85)

Nomes gravados no DataStore:

```text
archiveTuneCanvas
canvasSource
aodThumbnailShape
aodThumbnailSize
aodThumbnailShapeRotation
aodShowThumbnail
aodShowArtist
aodShowAlbum
aodShowProgress
aodShowTimeLabels
aodShowControls
aodShowExitButton
aodArtworkGlow
aodBackgroundStyle
aodAccentStyle
aodContentPosition
aodTextAlignment
aodControlStyle
aodControlSize
aodHorizontalPadding
aodVerticalSpacing
aodTitleMaxLines
aodAmbientIntensity
enableKugou
enableBetterLyrics
enableSimpMusicLyrics
together_display_name
together_client_id
together_default_port
together_allow_guests_add_tracks
together_allow_guests_control_playback
together_require_host_approval_to_join
together_last_join_link
together_welcome_shown
togetherOnlineServers
listenbrainz_enabled
listenbrainz_token
ai_provider
ai_custom_endpoint
ai_api_key
ai_custom_model
lastfmSession
lastfmUsername
lastfmProvider
lastfmCustomEndpoint
lastfmApiKeyOverride
lastfmSecretOverride
lastfmScrobblingEnable
lastfmUseNowPlaying
scrobbleDelayPercent
scrobbleMinSongDuration
scrobbleDelaySeconds
maxCanvasCacheSize
discordToken
discordRefreshToken
discordTokenExpiresAt
discordInfoDismissed
discordUsername
discordName
discordAvatarUrl
discordRPCEnable
discordActivityName
discordActivityDetails
discordActivityState
discordActivityButton1Label
discordActivityButton1UrlSource
discordActivityButton1CustomUrl
discordActivityButton2Label
discordActivityButton2UrlSource
discordActivityButton2CustomUrl
discordActivityButton1Enabled
discordActivityButton2Enabled
discordShowWhenPaused
discordActivityType
discordPresenceStatus
discordLargeImageType
discordLargeTextSource
discordLargeTextCustom
discordLargeImageCustomUrl
discordSmallImageType
discordSmallImageCustomUrl
discordActivityPlatform
together_online_endpoint_cache
together_online_endpoint_last_checked_at
addonRepositories
```

## Apêndice D: arquivos criados (45)

```text
+61  .claude/skills/auditoria-zero/SKILL.md
+518  AUDITORIA_COMPLETA_100_ZERO_PLAYER.md
+10  CLAUDE.md
+174  app/src/main/kotlin/moe/rukamori/archivetune/ai/OpenAiCredentialStore.kt
+27  app/src/main/kotlin/moe/rukamori/archivetune/app/init/YouTubeThumbnailFallbackInterceptor.kt
+180  app/src/main/kotlin/moe/rukamori/archivetune/download/DownloadExportManager.kt
+350  app/src/main/kotlin/moe/rukamori/archivetune/download/DownloadStorage.kt
+37  app/src/main/kotlin/moe/rukamori/archivetune/download/DownloadTrackSeed.kt
+41  app/src/main/kotlin/moe/rukamori/archivetune/download/PlaylistDownloadFormatOptions.kt
+93  app/src/main/kotlin/moe/rukamori/archivetune/download/QobuzDownloadLibrary.kt
+28  app/src/main/kotlin/moe/rukamori/archivetune/download/RangeSegmentValidator.kt
+15  app/src/main/kotlin/moe/rukamori/archivetune/download/UpdateThrottle.kt
+86  app/src/main/kotlin/moe/rukamori/archivetune/playback/engine/SoftwareFlacDecoding.kt
+283  app/src/main/kotlin/moe/rukamori/archivetune/playback/queue/LegacyQueueReader.kt
+108  app/src/main/kotlin/moe/rukamori/archivetune/playback/queue/PersistedQueueFile.kt
+240  app/src/main/kotlin/moe/rukamori/archivetune/playback/queue/PersistedQueueJson.kt
+61  app/src/main/kotlin/moe/rukamori/archivetune/playback/resolvers/LocalAudioIndex.kt
+45  app/src/main/kotlin/moe/rukamori/archivetune/ui/navigation/SettingsRoutes.kt
+146  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/downloads/QobuzDownloadSection.kt
+199  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/download/PlaylistDownloadLauncher.kt
+190  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/download/PlaylistDownloadPanelHost.kt
+34  app/src/main/kotlin/moe/rukamori/archivetune/ui/utils/PermissionSettings.kt
+21  app/src/main/res/xml/network_security_config.xml
+88  app/src/test/kotlin/moe/rukamori/archivetune/ai/OpenAiPayloadTest.kt
+26  app/src/test/kotlin/moe/rukamori/archivetune/app/init/YouTubeThumbnailFallbackTest.kt
+64  app/src/test/kotlin/moe/rukamori/archivetune/download/PlaylistDownloadFormatOptionsTest.kt
+43  app/src/test/kotlin/moe/rukamori/archivetune/download/RangeSegmentValidatorTest.kt
+27  app/src/test/kotlin/moe/rukamori/archivetune/download/UpdateThrottleTest.kt
+22  app/src/test/kotlin/moe/rukamori/archivetune/lyrics/language/RomanizerSokuonTest.kt
+40  app/src/test/kotlin/moe/rukamori/archivetune/playback/audio/PrecisionSinkMathTest.kt
+37  app/src/test/kotlin/moe/rukamori/archivetune/playback/audio/pass/UsbDacVolumeTest.kt
+247  app/src/test/kotlin/moe/rukamori/archivetune/playback/queue/PersistedQueueFileTest.kt
+-  app/src/test/resources/legacy-queue/queue-1.4.9.ser
+-  app/src/test/resources/legacy-queue/queue-2.0.0.ser
+1524  database/schemas/moe.rukamori.archivetune.db.InternalDatabase/41.json
+1524  database/schemas/moe.rukamori.archivetune.db.InternalDatabase/42.json
+39  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/EntityRemoteSync.kt
+235  database/src/test/kotlin/moe/rukamori/archivetune/db/MusicDatabaseMigrationTest.kt
+91  database/src/test/kotlin/moe/rukamori/archivetune/db/SpotifyMatchPlaceholderTest.kt
+47  database/src/test/kotlin/moe/rukamori/archivetune/db/entities/SongEntityLikeTest.kt
+17  flaccore/src/moe/rukamori/archivetune/flaccore/qbdlx/QobuzSecrets.kt
+137  flaccore/test/moe/rukamori/archivetune/flaccore/qbdlx/QobuzSecretsRotationTest.kt
+60  flaccore/test/moe/rukamori/archivetune/flaccore/qobuz/QobuzYouTubeNoiseTest.kt
+105  spotifycore/src/com/muwmx/yuma/spotify/net/SpotifyRateLimiter.kt
+128  spotifycore/test/moe/rukamori/archivetune/spotify/net/SpotifyRateLimiterTest.kt
```

## Apêndice E: arquivos modificados (233)

Linhas adicionadas e removidas em relação à v2.0.0:

```text
+28 -6  .github/workflows/release.yml
+2 -2  .github/workflows/unit_tests.yml
+0 -6  README.md
+9 -21  app/build.gradle.kts
+3 -0  app/proguard-rules.pro
+11 -8  app/src/main/AndroidManifest.xml
+18 -1  app/src/main/kotlin/moe/rukamori/archivetune/App.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/about/AboutAttributionRepository.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/about/AboutContributorsRepository.kt
+0 -6  app/src/main/kotlin/moe/rukamori/archivetune/about/AboutData.kt
+25 -38  app/src/main/kotlin/moe/rukamori/archivetune/ai/AiIntegrationSettingsViewModel.kt
+4 -3  app/src/main/kotlin/moe/rukamori/archivetune/ai/AiLyricsTranslator.kt
+24 -30  app/src/main/kotlin/moe/rukamori/archivetune/ai/AiModels.kt
+277 -420  app/src/main/kotlin/moe/rukamori/archivetune/ai/AiTextService.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/aicontentfilter/AiContentFilterRepository.kt
+1 -0  app/src/main/kotlin/moe/rukamori/archivetune/app/init/AppImageLoaderFactory.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/auth/LoginViewModel.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/auth/YouTubeLoginRepository.kt
+5 -169  app/src/main/kotlin/moe/rukamori/archivetune/constants/PreferenceKeys.kt
+1 -0  app/src/main/kotlin/moe/rukamori/archivetune/di/AppModule.kt
+50 -1  app/src/main/kotlin/moe/rukamori/archivetune/download/DownloadExporter.kt
+7 -6  app/src/main/kotlin/moe/rukamori/archivetune/download/DownloadUtil.kt
+142 -8  app/src/main/kotlin/moe/rukamori/archivetune/download/ExoDownloadService.kt
+141 -148  app/src/main/kotlin/moe/rukamori/archivetune/download/FlacDownloadWorker.kt
+64 -126  app/src/main/kotlin/moe/rukamori/archivetune/download/FlacDownloader.kt
+2 -0  app/src/main/kotlin/moe/rukamori/archivetune/download/FlacDownloaderEntryPoint.kt
+5 -0  app/src/main/kotlin/moe/rukamori/archivetune/download/FlacRetryReceiver.kt
+10 -19  app/src/main/kotlin/moe/rukamori/archivetune/download/OfflineConsistencyAuditor.kt
+38 -5  app/src/main/kotlin/moe/rukamori/archivetune/download/PlaylistDownloadCoordinator.kt
+1 -0  app/src/main/kotlin/moe/rukamori/archivetune/download/PlaylistDownloadProgressState.kt
+120 -27  app/src/main/kotlin/moe/rukamori/archivetune/download/PlaylistM3uExporter.kt
+125 -47  app/src/main/kotlin/moe/rukamori/archivetune/download/SafDirectoryManager.kt
+2 -21  app/src/main/kotlin/moe/rukamori/archivetune/library/RefreshLibraryTopMixesUseCase.kt
+13 -4  app/src/main/kotlin/moe/rukamori/archivetune/lossless/FlacCoreLosslessStreamResolver.kt
+10 -6  app/src/main/kotlin/moe/rukamori/archivetune/lyrics/language/AiLyricsDiskCache.kt
+12 -22  app/src/main/kotlin/moe/rukamori/archivetune/lyrics/language/LyricsTranslationUseCase.kt
+27 -57  app/src/main/kotlin/moe/rukamori/archivetune/lyrics/language/LyricsTranslator.kt
+23 -5  app/src/main/kotlin/moe/rukamori/archivetune/lyrics/language/Romanizer.kt
+0 -16  app/src/main/kotlin/moe/rukamori/archivetune/onboarding/OnboardingModels.kt
+0 -1  app/src/main/kotlin/moe/rukamori/archivetune/onboarding/OnboardingRepository.kt
+0 -7  app/src/main/kotlin/moe/rukamori/archivetune/onboarding/OnboardingUseCases.kt
+0 -6  app/src/main/kotlin/moe/rukamori/archivetune/onboarding/OnboardingViewModel.kt
+73 -11  app/src/main/kotlin/moe/rukamori/archivetune/playback/MusicService.kt
+0 -6  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/AudioFxService.kt
+1 -91  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/AudioLabStateCodec.kt
+7 -101  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/AudioLabStore.kt
+9 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/AudioOutputs.kt
+0 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/AudioSignalPathState.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/MusicServiceAudioMath.kt
+82 -21  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/PrecisionSink.kt
+22 -0  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/PureSound.kt
+2 -0  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/ServiceAudioPolicyHolder.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/SincResampler.kt
+31 -10  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/pass/AudioPass.kt
+1 -7  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/pass/PassBlockers.kt
+10 -2  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/pass/PassPcm.kt
+3 -0  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/pass/PassRouterSink.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/pass/PassSink.kt
+11 -5  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/pass/UsbAudioDescriptors.kt
+5 -2  app/src/main/kotlin/moe/rukamori/archivetune/playback/audio/pass/UsbDacVolume.kt
+7 -4  app/src/main/kotlin/moe/rukamori/archivetune/playback/engine/ExoDeckController.kt
+40 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/engine/MusicServiceCacheSpec.kt
+5 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/engine/MusicServicePrefetch.kt
+47 -11  app/src/main/kotlin/moe/rukamori/archivetune/playback/engine/PlayerEngineHolder.kt
+18 -8  app/src/main/kotlin/moe/rukamori/archivetune/playback/engine/StreamPrefetcher.kt
+3 -0  app/src/main/kotlin/moe/rukamori/archivetune/playback/queue/MusicServiceQueuePersistence.kt
+8 -3  app/src/main/kotlin/moe/rukamori/archivetune/playback/queue/QueuePersistenceStore.kt
+4 -12  app/src/main/kotlin/moe/rukamori/archivetune/playback/resolvers/FlacPlaybackResolver.kt
+6 -0  app/src/main/kotlin/moe/rukamori/archivetune/playback/resolvers/LosslessStreamResolver.kt
+5 -3  app/src/main/kotlin/moe/rukamori/archivetune/playback/resolvers/MemoryPlaybackUrlPolicy.kt
+10 -7  app/src/main/kotlin/moe/rukamori/archivetune/playback/resolvers/PlaybackFormatPersist.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/resolvers/PlaybackSpecSupport.kt
+3 -1  app/src/main/kotlin/moe/rukamori/archivetune/playback/service/MusicServiceLifecycle.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/playback/service/MusicServicePlayback.kt
+3 -15  app/src/main/kotlin/moe/rukamori/archivetune/playback/session/MediaLibraryPlaybackItemResolver.kt
+17 -4  app/src/main/kotlin/moe/rukamori/archivetune/playlistcopy/PlaylistDownloadCopyManager.kt
+22 -3  app/src/main/kotlin/moe/rukamori/archivetune/playlistcopy/SpotifyCopySnapshots.kt
+11 -4  app/src/main/kotlin/moe/rukamori/archivetune/playlistcopy/SpotifyCopySync.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/sponsorblock/SponsorBlockRepository.kt
+41 -7  app/src/main/kotlin/moe/rukamori/archivetune/spotify/SpotifyHomeViewModel.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/spotify/SpotifyPlaceholders.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/storage/BackupRestoreViewModel.kt
+35 -21  app/src/main/kotlin/moe/rukamori/archivetune/ui/menu/youtube/album/YouTubeAlbumMenuContent.kt
+20 -32  app/src/main/kotlin/moe/rukamori/archivetune/ui/menu/youtube/playlist/YouTubePlaylistDownloadSection.kt
+1 -0  app/src/main/kotlin/moe/rukamori/archivetune/ui/menu/youtube/playlist/YouTubePlaylistMenuContent.kt
+40 -2  app/src/main/kotlin/moe/rukamori/archivetune/ui/navigation/MainIntentRouter.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/navigation/NavigationBuilder.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/ui/navigation/NavigationHost.kt
+28 -28  app/src/main/kotlin/moe/rukamori/archivetune/ui/navigation/NavigationSettingsRoutes.kt
+5 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/player/ambient/AgslShader.kt
+31 -31  app/src/main/kotlin/moe/rukamori/archivetune/ui/player/ambient/AmbientBackdrop.kt
+4 -11  app/src/main/kotlin/moe/rukamori/archivetune/ui/player/lyrics_0/menu/LyricsMenuTranslate.kt
+0 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/player/player_0/AudioSignalPathOverlay.kt
+0 -19  app/src/main/kotlin/moe/rukamori/archivetune/ui/player/player_0/FullPlayerMotionState.kt
+9 -4  app/src/main/kotlin/moe/rukamori/archivetune/ui/scaffold/GlobalDialogsHost.kt
+2 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/scaffold/ScaffoldTopAppBar.kt
+2 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/account/AccountScreen.kt
+16 -17  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/album/AlbumEffects.kt
+36 -0  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/album/AlbumScreen.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/artist/ArtistScreen.kt
+0 -69  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/audiolab/AudioLabHubCards.kt
+96 -72  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/audiolab/AudioLabScreen.kt
+10 -5  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/audiolab/AudioPassScreen.kt
+9 -9  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/audiolab/quality/AudioQualitySourcesScreen.kt
+8 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/downloads/DownloadEntryRow.kt
+16 -35  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/downloads/DownloadLibraryScreen.kt
+49 -4  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/downloads/DownloadSectionList.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/downloads/DownloadSortMenu.kt
+2 -8  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/library/LibraryViewModels.kt
+27 -22  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/onboarding/OnboardingScreen.kt
+35 -0  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/OnlinePlaylistScreen.kt
+30 -158  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/SpotifyPlaylistScreen.kt
+32 -30  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/online/OnlinePlaylistActions.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/spotify/SpotifyPlaylistControls.kt
+178 -96  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/spotify/SpotifyPlaylistDownload.kt
+121 -81  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/playlist/spotify/SpotifyPlaylistDownloadUi.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/recap/RecapEffects.kt
+16 -15  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/SettingsDataBuilders.kt
+38 -4  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/SettingsScreen.kt
+4 -3  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/AccountSettings.kt
+1 -0  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/AccountSettingsContent.kt
+1 -36  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/AccountSettingsViewModel.kt
+2 -14  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/AccountUiState.kt
+25 -5  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/SpotifyLoginSheet.kt
+44 -26  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/header/AvatarBackdropGlow.kt
+23 -8  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/header/ProfileHeroAvatar.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/providers/TokenEditorDialog.kt
+0 -110  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/account/sections/AccountStatusSections.kt
+35 -106  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/integrations/AiIntegrationSettings.kt
+3 -2  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/integrations/IntegrationScreen.kt
+2 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/network/InternetSettings.kt
+3 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/player/PlayerLosslessSection.kt
+15 -17  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/player/PlayerSettings.kt
+4 -3  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/services/ServicesCenterScreen.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/services/ServicesCenterViewModel.kt
+20 -3  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/storage/StorageSettings.kt
+2 -1  app/src/main/kotlin/moe/rukamori/archivetune/ui/screens/settings/update/UpdateScreen.kt
+25 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/CoilBitmapLoader.kt
+3 -3  app/src/main/kotlin/moe/rukamori/archivetune/utils/GlobalLog.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/PlaybackAuthPreferences.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/PlaybackDataResolver.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/PlaybackErrorMapper.kt
+23 -2  app/src/main/kotlin/moe/rukamori/archivetune/utils/SpotifyLinks.kt
+2 -5  app/src/main/kotlin/moe/rukamori/archivetune/utils/StreamUrlCache.kt
+2 -2  app/src/main/kotlin/moe/rukamori/archivetune/utils/Updater.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/YTPlayerUtils.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/PlaybackAuthCoordinator.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/PlaybackClientSelector.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/PlaybackFormatSelector.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/PlaybackStreamFetcher.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/PlaybackStreamUrlDecipher.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/fetcher/PlaybackCandidateUrlResolver.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/fetcher/PlaybackFallbackLadderResolver.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/fetcher/PlaybackMetadataFetcher.kt
+1 -1  app/src/main/kotlin/moe/rukamori/archivetune/utils/resolver/fetcher/VisionOsFastPathResolver.kt
+0 -37  app/src/main/kotlin/moe/rukamori/archivetune/viewmodels/AudioLabViewModel.kt
+46 -4  app/src/main/kotlin/moe/rukamori/archivetune/viewmodels/DownloadLibraryViewModel.kt
+0 -54  app/src/main/res/values-ar/strings.xml
+0 -15  app/src/main/res/values-arz/strings.xml
+1 -199  app/src/main/res/values-de-rDE/strings.xml
+1 -310  app/src/main/res/values-es/strings.xml
+0 -12  app/src/main/res/values-et/strings.xml
+1 -292  app/src/main/res/values-fr/strings.xml
+0 -7  app/src/main/res/values-hi/strings.xml
+1 -336  app/src/main/res/values-in-rID/strings.xml
+1 -336  app/src/main/res/values-it/strings.xml
+1 -285  app/src/main/res/values-iw/strings.xml
+1 -293  app/src/main/res/values-ja/strings.xml
+1 -224  app/src/main/res/values-jv/strings.xml
+1 -292  app/src/main/res/values-ko/strings.xml
+0 -23  app/src/main/res/values-nl/strings.xml
+0 -24  app/src/main/res/values-pl/strings.xml
+57 -343  app/src/main/res/values-pt-rBR/strings.xml
+0 -23  app/src/main/res/values-ro/strings.xml
+1 -241  app/src/main/res/values-ru/strings.xml
+0 -20  app/src/main/res/values-sk/strings.xml
+0 -1  app/src/main/res/values-ta/strings.xml
+0 -64  app/src/main/res/values-tr/strings.xml
+1 -111  app/src/main/res/values-uk/strings.xml
+0 -84  app/src/main/res/values-ur/strings.xml
+1 -292  app/src/main/res/values-vi/strings.xml
+1 -107  app/src/main/res/values-zh-rCN/strings.xml
+1 -280  app/src/main/res/values-zh-rTW/strings.xml
+57 -344  app/src/main/res/values/strings.xml
+5 -2  app/src/main/res/xml/backup_rules.xml
+10 -4  app/src/main/res/xml/data_extraction_rules.xml
+87 -56  app/src/test/kotlin/moe/rukamori/archivetune/download/SafDirectoryManagerTest.kt
+56 -1  app/src/test/kotlin/moe/rukamori/archivetune/playback/AudioPipelineRecoveryTest.kt
+6 -8  app/src/test/kotlin/moe/rukamori/archivetune/playback/LosslessStreamResolverTest.kt
+27 -0  app/src/test/kotlin/moe/rukamori/archivetune/playback/PureSoundTest.kt
+18 -0  app/src/test/kotlin/moe/rukamori/archivetune/playback/SourceIsolatedValidatorTest.kt
+29 -4  app/src/test/kotlin/moe/rukamori/archivetune/playlistcopy/SpotifyCopySyncTest.kt
+11 -0  app/src/test/kotlin/moe/rukamori/archivetune/spotify/SpotifyPlaceholdersTest.kt
+4 -3  app/src/test/kotlin/moe/rukamori/archivetune/utils/GlobalLogSanitizerTest.kt
+10 -0  app/src/test/kotlin/moe/rukamori/archivetune/utils/SpotifyLinksTest.kt
+0 -2  core/audio-dsp/src/main/kotlin/moe/rukamori/archivetune/audiodsp/AudioFxParams.kt
+9 -18  core/audio-dsp/src/main/kotlin/moe/rukamori/archivetune/audiodsp/AudioLabModels.kt
+0 -2  core/audio-dsp/src/test/kotlin/moe/rukamori/archivetune/audiodsp/SpatialAudioProcessorTest.kt
+6 -0  core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/InnerTube.kt
+1 -0  core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/MusicBackend.kt
+1 -0  core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/PlaylistClient.kt
+1 -1  core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/YouTube.kt
+1 -1  core/innertube/src/main/kotlin/moe/rukamori/archivetune/innertube/pages/NewPipe.kt
+12 -0  database/build.gradle.kts
+136 -9  database/src/main/kotlin/moe/rukamori/archivetune/db/MusicDatabase.kt
+53 -2  database/src/main/kotlin/moe/rukamori/archivetune/db/SearchDao.kt
+5 -0  database/src/main/kotlin/moe/rukamori/archivetune/db/SongDao.kt
+1 -6  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/AlbumEntity.kt
+1 -6  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/ArtistEntity.kt
+1 -1  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/Event.kt
+1 -6  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/PlaylistEntity.kt
+0 -1  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/PlaylistSongMapPreview.kt
+23 -26  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/SongEntity.kt
+3 -1  database/src/main/kotlin/moe/rukamori/archivetune/db/entities/SongFtsEntity.kt
+0 -1  designsystem/src/main/kotlin/moe/rukamori/archivetune/constants/Dimensions.kt
+0 -27  designsystem/src/main/kotlin/moe/rukamori/archivetune/ui/component/FloatingNavigationToolbar.kt
+0 -2  designsystem/src/main/res/values/strings.xml
+30 -12  flaccore/src/moe/rukamori/archivetune/flaccore/FlacLogger.kt
+20 -0  flaccore/src/moe/rukamori/archivetune/flaccore/model/TrackQuery.kt
+43 -5  flaccore/src/moe/rukamori/archivetune/flaccore/qbdlx/QbdlxApiClient.kt
+1 -1  flaccore/src/moe/rukamori/archivetune/flaccore/qbdlx/QbdlxCredentialStore.kt
+20 -2  flaccore/src/moe/rukamori/archivetune/flaccore/qbdlx/QbdlxQobuzSource.kt
+8 -1  flaccore/src/moe/rukamori/archivetune/flaccore/qobuz/QobuzCandidateMatcher.kt
+24 -3  flaccore/src/moe/rukamori/archivetune/flaccore/ratelimit/AggregatorRateLimiter.kt
+4 -2  flaccore/src/moe/rukamori/archivetune/flaccore/streaming/FlacStreamRegistry.kt
+25 -13  flaccore/src/moe/rukamori/archivetune/flaccore/streaming/QbdlxStreamResolver.kt
+13 -0  flaccore/test/moe/rukamori/archivetune/flaccore/FlacLoggerTest.kt
+27 -1  flaccore/test/moe/rukamori/archivetune/flaccore/qbdlx/QbdlxQobuzSourceTest.kt
+13 -2  flaccore/test/moe/rukamori/archivetune/flaccore/streaming/QbdlxStreamResolverTest.kt
+6 -2  gradle/libs.versions.toml
+1 -1  settings.gradle.kts
+6 -4  spotifycore/src/com/muwmx/yuma/spotify/SpotifyMapper.kt
+79 -24  spotifycore/src/com/muwmx/yuma/spotify/net/SpotifyGqlExecutor.kt
```

Para ver o diff exato de um arquivo:

```text
git diff 7df2ea93 0629d8de -- <caminho>
```
