# ZERO PLAYER (Android): status e pendências

Atualizado em 02/01/2027. Branch `main`, versão 2.0.94 (versionCode 123).
O que mudou em cada versão está em `RELEASE_NOTES.md`. A seção 4 guarda o histórico até a 1.4.8.

## 0. Evolução recente: versões 2.0.58 a 2.0.68 (versionCode 87–97)

Resumo consolidado (detalhes completos por versão em `RELEASE_NOTES.md`):

- **2.0.58–2.0.60:** correção do matching Spotify (`- Main Mix` / `Club Mix` / `Extended Mix`), Modo Motorista com voz para playlists/álbuns/rádio/download FLAC + Modo Noturno OLED automático (19h–06h) + raiz otimizada para Android Auto, Auto-EQ calibrado para fones Bluetooth (Huawei FreeClip 2, Galaxy Buds, AirPods, Sony XM4/XM5, JBL, etc.), speaker e USB-C, ReplayGain real entre FLAC local e YouTube, backup completo em 1 clique, verificação de FLAC truncado e gravação de letras LRC no `.flac`.
- **2.0.61–2.0.63 (desempenho extremo em RAM/GPU/120 Hz):** BotGuard WebView sob demanda com auto-liberação (corte de ~800 MB GPU no boot), leitor nativo de capas FLAC em Kotlin puro (`FlacMetadataWriter`), Coil `RGB_565` com cap de 36 MB, pool HTTP unificado (`SharedHttpClient`), efeitos AudioFlinger legados sob demanda, `Haze` estritamente sob demanda com qualidade `0.25x`, `yumaClickable`/`glassStroke` zero-recomposição e `drawWithCache` em letras/sombras.
- **2.0.64–2.0.66 (estabilidade, offline instantâneo e fim do crash):** fim de re-downloads FLAC repetidos em playlists + selo `FLAC Offline` unificado; abertura instantânea de `Downloads` e `Arquivos locais` (`QobuzDownloadLibrary` em consulta única + cache de cabeçalho FLAC + `LocalSongScanner` incremental) com contagem unificada entre pastas; correção definitiva do fechamento sozinho `Player is accessed on the wrong thread` no `StreamPrefetcher` e vazamento de `MediaController`.
- **2.0.67 (faxina geral + correção do Modo Carro):**
  - Removidos recursos sem uso real e código morto no app Android: sincronização LAN com PC (pasta `desktop/` preservada), streaming/download **MP3 320 kbps**, 6 servidores comunitários mortos (`Jumo`, `Qobuz-DL`, `Instable`, `Monokenny`, `TrypT`, `Squid`), **Melhor parte (⚡)**, **Despertador musical**, **Karaokê DSP + LiteRT/OpenCL**, **SponsorBlock**, **Filtro de conteúdo IA**, **Recap/Estatísticas**, `IntegrationScreen`, `ExternalDownloader`, `ThemeCreator`, `IconScreen`, `SpeedDial`, 24 chaves de preferência e >1.100 strings órfãs.
  - Modo Carro corrigido: `CarVoiceWakeListener` com `RECORD_AUDIO` e `<queries>` (`RecognitionService`/`RECOGNIZE_SPEECH`) para `"Sentra"` + Google Voz, gestos unificados na capa/título e aceno sem toque (`TYPE_PROXIMITY` + sombra em `TYPE_LIGHT` para Galaxy S21–S25+).
- **2.0.68 (Modo Carro sem podcasts, streaming leve e sem engasgos):**
  - `CarVoiceMusicFilter` bloqueia podcasts, episódios com data no artista, programas em alfabetos não-latinos em buscas latinas, comentários/reações e edições `slowed` não solicitadas, priorizando downloads offline FLAC e playlists salvas.
  - Streaming leve do YouTube (~128 kbps) no Modo Carro ativo por padrão (faixas baixadas continuam 100% offline FLAC), pausa de letras em segundo plano no Modo Carro, janelas maiores no wake-word e debounce de 750 ms nos widgets Glance.
  - Verificação local da `v2.0.68`: **1.485 testes unitários passando (0 falhas)**, `:app:lintGmsMobileUniversalDebug` limpo e `:app:assembleGmsMobileUniversalRelease` (53,94 MB) compilado; Release `v2.0.68` publicada no GitHub Releases com os 4 APKs assinados.

## 0.18 Versão 2.0.94 (versionCode 123): fonte do Overclock em todos os temas, cenas vivas e ícones animados (02/01/2027)

- **Fonte:** Chakra Petch em títulos, botões, chips, abas e selos de todos os temas (`TitleFontFamily`, `AppTypography`). Nomes de música, textos, letras e números que mudam seguem na Google Sans, com `tabular()` onde o estilo virou Chakra. A fonte escolhida pelo usuário continua valendo em tudo.
- **Cenas vivas** (`designsystem/…/ui/motion`, `app/…/ui/skin`): fundo próprio por tema, que acorda com a música e dorme na pausa; luz na borda da capa no ZERO; marca de "tocando agora", carregando, puxar para atualizar e telas vazias ou com erro por tema. Chave nova "Cenas vivas" (`LiveScenesKey`, ligada por padrão).
- **Toque e transição:** troca de tema em círculo (`ThemeReveal`), gestos em próxima, anterior, aleatório e repetir, anel ao começar a tocar, ícones da barra inferior, seta de download que vira visto (`DownloadGlyph`), nome da música que entra deslizando.
- **Movimento reduzido:** o app passou a seguir o "Remover animações" do Android; "Desativar animações" para também as cenas e troca o encolher do toque por escurecer.
- **Busca nos ajustes:** hífen ignorado, então "wifi" acha "Wi-Fi".
- **Sem mudança:** reprodução, downloads, FLAC, banco, chaves de preferência existentes e nomes dos temas. Nenhuma biblioteca nova.
- **Verificação local:** **1.943 testes unitários (0 falhas, 26 pulados)**: `:spotifycore` 95, `:core:innertube` 37, `:flaccore` 179, `:database` 34, `:designsystem` 38, `:app` 1.560. `:app:lintGmsMobileUniversalDebug` com 0 erros e 381 avisos. `:app:assembleGmsMobileUniversalRelease` com R8: 43,11 MB.
- **Conferido no emulador (Android 15, app debug, em português):** os cinco temas no Início e no player; troca de tema; ZERO claro, escuro e preto puro; letra em 200%; "Cenas vivas" desligada, "Desativar animações" ligada e animador do Android em 0, com comparação de quadros; download real de um FLAC 24-bit e de 16 músicas do YouTube Music. Nenhuma queda registrada.
- **Conferido no emulador (versão R8, instalação nova):** apresentação, reprodução e download em Opus pelo YouTube Music, letra sincronizada, fila, timer e troca entre os cinco temas, sem queda.
- **Desempenho no emulador, 2.0.93 contra 2.0.94:** Início tocando, medições alternadas: 428 e 427 quadros em 7 s contra 427 e 426, tempo mediano por quadro de 22 e 22 ms contra 22 e 16 ms, no máximo 1 quadro atrasado. Na pausa, zero quadros nas duas. Na rolagem, mediana de 23 contra 24 ms.
- **Não testado / Limitações conhecidas:**
  - Nada foi conferido em celular físico, TV, tablet, Android Auto nem com o TalkBack. O custo de bateria e GPU das cenas vivas em aparelho real não foi medido.
  - No player, o botão de baixar não mostra o andamento do download, como antes: só vira visto no fim.
  - A fila e a tela de letras receberam só a fonte e as peças compartilhadas, sem animação própria.
  - A página de comparação de propostas prevista no plano não foi feita; as decisões estão em `docs/redesign/design-system.md`.

## 0.17 Versão 2.0.93 (versionCode 122): faixas travadas, retorno ao FLAC, busca nos ajustes, backup semanal e APK menor (02/01/2027)

- **Faixas travadas e FLAC que virava Opus:** a sessão do Monochrome vencia, o app abria a verificação do site, mas a busca desistia em 15 s, caía para o YouTube Music e repetia a espera na mesma faixa (31 s medidos no S25+).
  - `CommunityLosslessSource` renova a sessão em escopo próprio, espera no máximo 6 s ao tocar e descansa 5 min depois de uma renovação recusada; sem resposta de nenhum servidor, lança `UNANSWERED` em vez de gravar "não existe".
  - `FlacFallbackUpgrade` troca a faixa atual para FLAC, no mesmo ponto, quando a sessão é renovada depois.
  - `MusicServicePlayback` mantém o YouTube Music ao saltar de posição numa faixa que já começou nele. `QbdlxQobuzSource` trata falha passageira como `RETRY_LATER`.
- **Novidades:** busca nos ajustes (`SettingsSearch`), backup automático semanal da biblioteca e das configurações numa pasta do usuário, sem contas (`AutoBackup`, desligado por padrão), bloco de tocar/pausar nas Configurações rápidas (`PlaybackTileService`).
- **Mais leve:** dicionário de japonês do kuromoji fora do APK e baixado na primeira letra que precisa dele, com SHA-256 conferido (`JapaneseDictionary`); fim das buscas repetidas na Biblioteca; anéis da Conta e cartão Sobre a cerca de 30 quadros por segundo; capas de lista no tamanho da linha; código e arquivos mortos removidos.
- **Leitura e acessibilidade:** papéis de botão, chave e opção para o TalkBack; porcentagem do download ao lado do anel; "Nenhuma música" em listas vazias; contraste dos créditos em Sobre.
- **Verificação local:** **1.933 testes unitários (0 falhas, 26 pulados)**: `:spotifycore` 95, `:core:innertube` 37, `:flaccore` 179, `:database` 34, `:designsystem` 32, `:app` 1.556. `:app:lintGmsMobileUniversalDebug` com 0 erros e 381 avisos. `:app:assembleGmsMobileUniversalRelease` com R8: 43,09 MB (o APK universal da 2.0.92 tem 56,81 MB).
- **Conferido no Galaxy S25+ (app debug):** com a sessão vencida, a faixa ficou pronta em 7,8 s (antes, 31 s) e as seguintes em cerca de 1 s, sem nova verificação; salto em faixa Opus sem nova busca de FLAC; busca nos ajustes; backup gravado, com banco íntegro e sem dados de conta; bloco tocando e pausando; dicionário baixado e letra japonesa romanizada; contraste em Sobre.
- **Conferido no Galaxy S25+ (versão R8, instalada à parte como Canary):** abertura, apresentação, reprodução pelo YouTube Music, letra japonesa com o dicionário baixado, bloco das Configurações rápidas e busca nos ajustes, sem queda.
- **Não testado / Limitações conhecidas:**
  - A volta automática para FLAC com a sessão renovada só tem testes unitários: a verificação do site exige o toque do usuário. Downloads FLAC e a porcentagem do download também não foram conferidos no aparelho.
  - Na 2.0.93 publicada, a busca nos ajustes acha "wi-fi", mas não "wifi"; corrigido no código para a próxima versão.
  - Sem testes de TalkBack por voz, Android Auto, TV, DAC USB e fone Bluetooth nesta versão.
  - O dicionário de japonês precisa de internet na primeira vez e não é baixado no modo de economia de dados.
  - Um resultado da busca abre a tela do ajuste, sem rolar até a opção.

## 0.16 Versão 2.0.92 (versionCode 121): auditoria completa de segurança, áudio/DSP, 120 Hz/Room v43 e polimento Áudio Puro (31/12/2026)

- **Lote 1 — Segurança, Rede, Downloads e Updater (`0b79751d`):** cookies removidos de extratores externos; redação ampliada em `LogSanitizer`; `RotatingProxyClient` restrito a chamadas não autenticadas + `configureProxy` atômico; Qobuz login por `POST FormBody`; `FlacStreamRegistry` distinguindo `DISABLED` vs `UNANSWERED`; `DownloadUtil` no `Main`; Updater corrigido para Canary/`foss`+`gms`/proteção contra path traversal; hardening de WebViews (`MonochromeWebCheckActivity`, `PoTokenExtractionActivity`) e `OpenRouterCredentialStore`; limites anti-OOM/overflow em `FlacRangeDownloader`/`FlacMetadataWriter`; propagação correta de `CancellationException`.
- **Lote 2 — Áudio, DSP, C++ e Modo Carro (`a7491c37`):** `EqualizerService` preservado entre reconfigurações; `audio_analysis.cpp` emitindo sustenidos ASCII compatíveis com JNI; clamp de smoothing no `CrossmixTransitionAudioProcessor`; `transferPlaybackStatsListener` nos handoffs Crossfade/Crossmix; classificação correta de carro vs fone BT (`CarConnection`); proteção completa de velocidade/tom/Automix/`SkipSilenceKey` no Áudio Puro; `PrecisionSink` com PTS real e `SincResampler` dimensionado pelos taps; thread safety em `PlaybackHistoryStore`/`AudioLabStore`; otimizações em `SpatialAudioProcessor`, `dj_filter.cpp` e `usb_pass.cpp`; melhorias de voz/proximidade no Modo Carro.
- **Lote 3 — Compose 120 Hz/LTPO, Room v43, Widgets IPC e HTTP (`0d7a9765`):** Room `v42 → v43` com 10 índices novos (`43.json` + `HotQueriesRegressionTest`), fim do produto cartesiano em `allArtistsByPlayTime()`, paginação correta em `mostPlayedSongs`/`mostPlayedArtists`, `incrementPlayCount` atômico e projeção leve em `OfflineConsistencyAuditor`; `repeatOnLifecycle` + ~30 fps em letras, Audio Lab, Modo Carro, skins e parallax; zero alocações por frame em `AudioSignalPathOverlay`, `AboutIdentityCard`, `SineWaveLine` e `EclipseCorona`; fix de duplo-seek na seekbar; cache de widgets instalados e `WidgetCoverCache.peek()` sem I/O na Main Thread; loop de fila ativo apenas em reprodução; timeouts explícitos no `SpotifyGqlExecutor` e `SharedHttpClient` lazy no `AiTextService`.
- **Lote 4 — Textos "Áudio Puro", i18n, UI/A11y e Higiene (`9b80ac73`, `f92d4614`):** padronização global para **"Áudio Puro"** / **"Pure Audio"** e **"Modo Carro"** / **"Car Mode"**; correção de `100%%` (`formatted="false"`), typos EN/PT-BR/ES/DE e remoção de referências obsoletas a Telegram/Palco; suporte a fontes `.otf`; `DownloadLibraryScreen` transparente aos temas/Modo Claro; widget ZERO claro/escuro; acessibilidade TalkBack nos controles de transporte, timer e Modo Carro; remoção do recurso morto `News`, limpeza de arquivos obsoletos da raiz e templates `.github/`; `localeFilters` alinhado aos 11 idiomas de `locales_config.xml`.
- **Auditoria em aparelho real (Galaxy S25+ `SM_S936B`, Android 17 / API 37) + Correções Bluetooth A2DP e Runtime:**
  - **Bluetooth A2DP (`AudioOut_75` / `HUAWEI FreeClip 2`, AAC 44,1 kHz / 16-bit):** `SoftwareDecoderSink` passa a respeitar `AudioDecoderPolicy.shouldRequestFloat(sourceFormat)` (FLACs 16-bit decodificam nativamente em 16-bit sem promoção desnecessária para float); `MusicService` observa `BluetoothCodecWatcher` e alimenta `AudioOutputs.updateBluetoothCodec(rate, bits)` para que conexões A2DP 16-bit (AAC/SBC) recebam PCM 16-bit com **dither TPDF** limpo via `PrecisionSink` (em vez de truncamento sem dither do AudioFlinger) e o reamostrador hi-fi (`fixedRateFor`) alinhe-se à taxa real negociada (`44,1 kHz`), eliminando dupla reamostragem `44,1 → 48 → 44,1 kHz`; `AudioRouteDiagnostics` exibe a taxa negociada real do codec Bluetooth; `MusicService` reage imediatamente a `PureSoundKey` e `CarEqCustomCurvesJsonKey` para aplicar/remover Auto-EQ sem reconectar; `AudioLabStore.applyCarProfile` compara igualdade completa do perfil; botão **Áudio Puro** do `AudioLabScreen` chama `MusicService.setPureSound(true)`; `ByteOrder.nativeOrder()` defensivo nos 4 processadores DSP 16-bit.
  - **Correções de runtime capturadas ao vivo no S25+:** `MusicServiceWidgetUpdater` serializa `GlanceAppWidgetManager.getGlanceIds()` em `Dispatchers.IO` com `runCatching`, eliminando o estouro do buffer Binder (`BadParcelableException` / `DeadObjectException`) observado com 8 consultas paralelas em One UI; `CarModeScreen` (`CarConnectionReceiver.setEnabled`) e `CarSettings`/`MusicServiceAudioFocusRoute` (`BluetoothAdapter.bondedDevices`) movidos para `Dispatchers.IO`, zerando as violações de `StrictMode` no cold start e no Modo Carro.
- **Verificação real no Galaxy S25+ (`RXCY1051PYJ`) + CI local:**
  - **Testes unitários:** **1.916 passando (`0` falhas, `26` pulados)** em 7 módulos (`:spotifycore` 95, `:core:innertube` 37, `:flaccore` 174, `:core:audio-dsp` 6, `:database` 34, `:designsystem` 32, `:app` 1.538 total / 1.515 pass + 23 skipped).
  - **Lint e Builds:** 4 ABIs nativas CMake compiladas, `:app:lintGmsMobileUniversalDebug` com **0 erros e 390 avisos** (`-33` vs baseline de 423), `:app:assembleGmsMobileUniversalDebug` (94,26 MB) e `:app:assembleGmsMobileUniversalRelease` (54,07 MB, R8 + `lintVital`, `SHA-256: 11CAE46FEA61918ACCBAD36A8B3AFFC341B861092835A74C9A94F430584061D2`) aprovados.
  - **ADB no Galaxy S25+ (`com.zeromage.zeroplayer.debug` v2.0.92):** migração Room `v42 → v43` validada no `song.db` (`PRAGMA user_version = 43`, 34 índices ativos); cold start limpo em **`1.106 ms`**; rolagem 120 Hz com `50th = 5 ms`, `90th = 7 ms`, GPU `50th = 1 ms / 90th = 2 ms / 99th = 7 ms`, `Janky frames = 4,31%` (24/557); reprodução real via YouTube Opus (`c2.android.opus.decoder`, 48 kHz, `0` underruns), Full Player (`Áudio Puro`), Downloads, Audio Lab, Audio Pass e Modo Carro navegados com **`0` crashes**, **`0` erros de Binder/widget** e **`0` violações StrictMode** em `CarMode`/`CarSettings`. (Área de Backup/Restore intocada conforme solicitação explícita.)
- **Não testado / Limitações conhecidas:** o `HUAWEI FreeClip 2` desconectou (`state=Disconnected`) às 16:34 durante o diagnóstico, então o comportamento pós-correção em áudio Bluetooth A2DP foi validado por 5 novos testes unitários + diagnóstico real capturado da sessão `AudioOut_75` (aguardando reconexão física do fone para audição A/B pelo usuário); o APK Release local foi assinado com a chave debug padrão (sem `app/keystore/release.keystore` local — a assinatura de produção e a matriz completa rodam no GitHub Actions `release.yml`); subprojeto `desktop/` permanece inalterado.

## 0.15 Versão 2.0.83 (versionCode 112): indicador offline no Full Player e proteção anti-falso-positivo no CI (28/12/2026)

- **Full Player (`PlayerBottomBar` + `DownloadedTracks`):** adicionado lookup `O(1)` `hasYoutubeId(id)` em `DownloadedTracks`; `PlayerBottomBar` agora verifica `SignalOrigin.OFFLINE`, `hasYoutubeId` e `findBestByTitleAndArtist` via `LocalDownloadedTracks` + `derivedStateOf` (sem I/O em disco), destacando o botão com ícone `R.drawable.offline`, rótulo `"Baixada"` / `"Downloaded"` (`player_downloaded`) e cor `PlayerColors.accent` quando a música atual já está disponível offline.
- **Resiliência do `Daily Service Check` (`YouTubeServiceCheck`):** `fallbackClientsDeliverPlayableAudio()` separa bloqueios `LOGIN_REQUIRED` / anti-bot em IPs de datacenter (`FallbackClientResult.SignInBlocked` -> `assumeTrue` se todos os clientes receberem pedido de login) de quebras reais (`UNPLAYABLE`, sem URL de áudio, HTTP de erro -> continuam falhando imediatamente).
- **Validação local:** **1.521 testes unitários** (`1.484` em `:app` + `37` em `:core:innertube`, incluindo `PlayerBottomBarStateTest`, `YouTubeServiceCheckPolicyTest` e check ao vivo `ZP_SERVICE_CHECK=true` com `5/5` buscas/áudios + `ANDROID_VR`/`ANDROID`/`IOS` `HTTP 206`, `0` falhas), `:app:lintGmsMobileUniversalDebug` sem avisos novos nos arquivos alterados e `:app:assembleGmsMobileUniversalRelease` (R8 + `lintVital`) aprovado.
- **Não testado / Limitações conhecidas:** a matriz completa de 4 APKs assinados roda no GitHub Actions (`release.yml`); subprojeto `desktop/` segue inalterado.

## 0.14 Versão 2.0.82 (versionCode 111): GPU/Haze 120 Hz, teto de buffer FLAC, widget 4×2 e polimento em Downloads/Dock (28/12/2026)

- **GPU, Haze e 120 Hz:** `NavigationShapeShadow` migrado de `Paint.setShadowLayer` + `drawPath` por frame para sombra acelerada por hardware (`Modifier.shadow`), eliminando `BlurMaskFilter` offscreen; `SettingsDimensions.HazeQualityFraction` otimizado de `0.25f` para `0.18f` (~48% menos pixels/FBOs em QHD+); `PlayerSheetBackdrop` usa `LocalBlurDisabled.current` sem assinaturas redundantes de DataStore.
- **Memória nativa (FLAC Hi-Res):** `PlaybackConstants` e `PlayerEngineHolder` passam a configurar `targetBufferBytes` explícito (`16 MB` principal / `8 MB` crossfade) com `setPrioritizeTimeOverSizeThresholds(false)`, mantendo >20 s de folga em 24-bit Hi-Res sem inflar `Native Heap`.
- **Widget 4×2, Downloads e Dock:** `PlaybackCommandWidget` adapta a capa (`78 dp`) e libera 2 linhas no título quando `height >= 200 dp` (ex.: `267 × 221 dp` da One UI); `DownloadLibraryHeader`/`DownloadList`/`DownloadedSummary` rastreiam `mp3Count`, ocultam o chip `MP3` quando zerado (evitando corte do chip `YouTube`) e exibem `UsageBar` proporcional em dourado ZERO (`FLAC` vs `YouTube`); `DockScrim` fecha em opacidade `1.0f` atrás da barra inferior sem vazamento de texto.
- **Verificação real no Galaxy S25+ (`SM-S936B`, Android 17 / API 37) + CI local:** **1.501 testes unitários** (`:app` + `:designsystem`, `0` falhas), `:app:lintGmsMobileUniversalDebug` sem avisos novos, `2/2` testes instrumentados no S25+ (`DeviceHardeningAndWidgetRenderTest`, incluindo `PlaybackCommandWidget` em `268 × 222 dp`), teste ao vivo no S25+ (`50th/90th/95th = 5 ms`, GPU `1 ms`, `Graphics = 9,09 MB`, `Native Heap = 18,5 MB`, 0 erros do app) e `:app:assembleGmsMobileUniversalRelease` (R8 + `lintVital`) aprovado.
- **Não testado / Limitações conhecidas:** a matriz completa de 20 variantes roda no GitHub Actions (`release.yml`); subprojeto `desktop/` segue inalterado.

## 0.13 Versão 2.0.81 (versionCode 110): endurecimento contra Play Protect e redesign ZERO nos 8 widgets (28/12/2026)

- **Endurecimento contra heurísticas do Google Play Protect:** removidos `REQUEST_INSTALL_PACKAGES`, `AppUpdateInstaller`, `AppUpdateInstallReceiver`, rota `app_update` do `FileProvider` e os resquícios de `canRequestPackageInstalls()` / `ACTION_MANAGE_UNKNOWN_APP_SOURCES` no onboarding (`UpdateScreen` delega o download da Release oficial ao navegador/Obtainium; `<queries>` inclui categoria `BROWSABLE` para links `https`); `network_security_config.xml` passa para `<base-config cleartextTrafficPermitted="false">` com HTTP restrito a `localhost`/`127.0.0.1` (zerando `InsecureBaseConfiguration`); `MonochromeWebCheckActivity` troca `Theme.Translucent.NoTitleBar` + `excludeFromRecents="true"` por `@style/Theme.ArchiveTune` com fundo opaco `#0E0E12`; `PRIVACY.md` atualizado.
- **Redesign dos 8 widgets Glance na identidade ZERO:** substituída a paleta vermelha legada (`ArchiveTuneWidgetColors`) por `ZeroWidgetColors` (`ZeroPalette.Dark`/`Light`) + `ZeroWidgetTheme`, novo `WidgetSurface` com borda fina de 1 dp, `WidgetDimens` alinhado a `ZeroRadius`, `widgetColorsFrom` em obsidiana ZERO com tingimento sutil da capa (contraste validado nas 1.331 cores RGB em `WidgetColorsTest`), botão Play/Pause em creme quente/grafite, barra de progresso fina (4 dp) em dourado ZERO e selo real de qualidade de áudio (`WidgetQualityBadge` via `MusicService` → `MusicServiceWidgetUpdater` → `MusicWidgetKeys.QUALITY_LABEL`/`QUALITY_TIER`).
- **Verificação real no Galaxy S25+ (`SM-S936B`, Android 17 / API 37) + CI local:** **1.479 testes unitários** (`0` falhas), `:app:lintGmsMobileUniversalDebug` limpo (`0` erros, `InsecureBaseConfiguration` zerado), teste instrumentado `DeviceHardeningAndWidgetRenderTest` validado no S25+ (composição, inflação e renderização real dos 8 widgets em 11 estados + `NetworkSecurityPolicy` + permissões), comandos de widget (`WIDGET_PLAY_PAUSE`, `WIDGET_SKIP_NEXT`, `WIDGET_SKIP_PREV`) e playback HTTPS testados no aparelho, além de `:app:assembleGmsMobileUniversalRelease` (R8 + `lintVital`) aprovado.
- **Não testado / Limitações conhecidas:** a matriz completa de 20 variantes roda no GitHub Actions (`release.yml`); subprojeto `desktop/` segue inalterado.

## 0.12 Versão 2.0.80 (versionCode 109): cold start, auditoria offline O(N+M), 120 Hz, Audio Offload e Lint (28/12/2026)

- **Cold start e Main Thread (0 violações de StrictMode do app):** `DjFilterAudioProcessor` carrega `yuma_analysis` em `Dispatchers.IO` (lazy/preloaded), `FfmpegFlac.isUsable()` sincronizado e pré-aquecido em IO, `musicDatabase.get()` e `SharedPreferences` (`_settings`/`yuma_prefs`) aquecidos em corrotinas IO paralelas em `App.onCreate()`, `AppearanceStateHolder` lê preferências iniciais fora da Main Thread, `StreamPrefetcher.prefetchMedia()` remove check síncrono redundante de `LazyCache`/`SimpleCache` na Main Thread, e `YumaApp` consolida 15 coletores DataStore em um único `YumaRootPreferences`.
- **Memória, tempestade de GC e background:** `OfflineConsistencyPlanner.findOrphanedDownloads()` indexa assinaturas via `HashSet<LibraryCheck.TrackSignature>` ($O(N + M)$ no lugar de $O(N \times M)$ com `Normalizer`/Regex), `LibraryCheck.sameTrack` elimina cálculo duplicado de `normalizedKey(a)`, `DownloadedTrackCatalog.RECONCILE_MIN_INTERVAL_MS` sobe para 5 min, `EmbeddedCoverFetcher.saveThumbnail` recicla o `Bitmap` em `finally`, `PerformanceTelemetry` inicia sob demanda em builds Release (evitando `OnFrameMetricsAvailableListener` e `getProcessMemoryInfo()` contínuos) e `BotGuardTokenGenerator` libera o WebView após 45 s ocioso.
- **Áudio, animações 120 Hz e widgets:** `ExoPlayer.setOffloadEnabled` e `PlayerEngineHolder.updateAudioOffload` migrados da reflection quebrada para `TrackSelectionParameters.AudioOffloadPreferences` do Media3 1.10.1; `BasePlaybackWidgetReceiver.onUpdate` delega corretamente a `super.onUpdate(...)` sem `goAsync()` duplicado; `SafDirectoryManager.findAlbumDirectory` verifica `hasPersistedPermission`; `CoverMorphLayer` só decodifica capa completa acima de `0.001f` (com placeholder `copyInMemory`), mantém medição estável e `MorphShapeCache`; `HighFrameRateWhile` usa camada `fillMaxSize` acima do limiar ARR e `AmbientBackdrop` vota `FrameRateCategory.Normal`; `SwipeToSongBox` e `PlayerSheetMotionState` eliminam 10 autoboxings e relayout `Modifier.width` por frame; `compose_compiler_config.conf` expandido e `coverDrawable` não usado removido de `@Immutable PlayerUiState`.
- **Lint e compatibilidade (464 → 391, -73 avisos, 16 categorias zeradas):** corrigidos `StringFormatInvalid` (`downloads_clean_orphans_clean`), `MissingSuperCall`, `AutoboxingStateValueProperty` (10), `ConfigurationScreenWidthHeight` (7 → `LocalWindowInfo.current.containerSize`), `LocalContextGetResourceValueCall`/`LocalContextResourcesRead` (3), `SwitchIntDef` (5), `InlinedApi` (13), `DefaultLocale` (4), `BinaryOperationInTimber` (8), `StringFormatInTimber` (7), `UnusedQuantity` (3 em `values-ja`), `VectorRaster` (4: `small_icon`/`app_icon_small` `1024dp → 24dp`, `about_splash` `1024dp → 108dp`, remoção de `about_appbar`), `ModifierFactoryExtensionFunction` (`LazyListItemAnimation`), `StaticFieldLeak` e `RestrictedApi`.
- **Verificação real no Galaxy S25+ (`SM-S936B`, Android 17 / API 37) + CI local:** **1.479/1.479 testes unitários** (`:app` + `:core:audio-dsp`) aprovados, `:app:lintGmsMobileUniversalDebug` limpo (`-73` avisos, 0 novos), `:app:assembleGmsMobileUniversalDebug` e `:app:assembleGmsMobileUniversalRelease` (R8 + `lintVital`) aprovados. No S25+ debug (cold start + teste de reprodução de 5 a 9 faixas com skip rápido): `PLAYER_CREATED` caiu de `292 ms` para `30–33 ms`, `CONTROLLER_CONNECTED` de `711 ms` para `396–524 ms`, StrictMode do app na abertura e no playback caiu para `0`, `OffloadFail = 0`, `GC = 0` e `ChoreoSkips = 0` durante a reprodução.
- **Não testado / Limitações conhecidas:** a tela do aparelho bloqueou durante o teste automatizado de rolagem de UI (portanto os gestos interativos em tela acesa não foram re-medidos via `gfxinfo` pós-mudança; a validação real no S25+ cobriu cold start, playback de 9+5 faixas, YouTube fast path `128–176 ms`, FLAC local-first e StrictMode/meminfo); a matriz completa das 20 variantes roda no GitHub Actions (`release.yml`); subprojeto `desktop/` segue inalterado.

## 0.11 Versão 2.0.79 (versionCode 108): clientes YouTube, retomada FLAC, Monochrome e capas (28/12/2026)

- **YouTube (playback e download Opus/AAC):** atualizados `ANDROID` (`20.10.38`), `ANDROID_VR_NO_AUTH` (`1.65.10`), `IOS` (`20.10.4`) e `IPADOS` (`20.10.3`), além de `requestOrigin`/`requestReferer` do `WEB_EMBEDDED_PLAYER`; `PlaybackClientSelector` promove os clientes saudáveis e evita repetir `VISIONOS` em `resolveMetadataClient`; `PlaybackFallbackLadderResolver` avalia `isBotDetection` antes de `isLoginRecovery` (sem falsos positivos em `YtmSessionHealth`) e não repete `VISIONOS` após falha no fast-path; `PlaybackMetadataFetcher` corrige `setLogin = false` após invalidar sessão; `PlaybackStreamRecoveryTracker` amplia `MAX_REFUSED_STREAM_RETRIES` para 5; `PlayerEngineHolder` e `DownloadUtil` passam a usar `ProxySelector` dinâmico; `ARCHIVETUNE_EXTRACTOR` só é acionado se `EXTRACTOR_BEARER` existir; `CipherBootstrap` padronizado em `QUICKJS` e removidos `println` de debug do Rhino.
- **Downloads FLAC (Qobuz, Monochrome e retomada):** `FlacDownloadWorker` gera nome determinístico por `songId` para `.part`/`.part.meta` (permitindo retomada real após `FlacQueueState.pauseQueue`/`resumeQueue` sem vazar arquivos órfãos) e respeita `KEY_FORMAT_ID`; `CommunityLosslessSource` ignora ISRC na busca `/search/tracks` do Monochrome e testa até 3 termos textuais; `MonochromeWebCheckImpl` + `MonochromeWebCheckActivity` impedem trava de 90 s por Background Activity Launch via checagem de foreground + watchdog de abertura (3 s); `FlacConfigImpl` alinha o default de `EnableLosslessKey` com o restante do app; `SpotifyPlaylistDownload` reconhece conta Qobuz logada por e-mail/senha; `MemoryPlaybackUrlPolicy` envia `User-Agent` de navegador também em `community:`; `DownloadUtil.tryFallbackToQobuz` cobre fonte comunitária e repassa o ISRC.
- **Capas, Spotify e Letras:** `FlacRangeDownloader.fetchCover` ganha fallback `maxresdefault` → `hqdefault`, fallback entre `streamUrl.coverArtUrl` e `song.thumbnailUrl`, redimensionamento de URLs `=s…`, conversão WebP → JPEG e `User-Agent`; `YouTubeUtils.resize` corrige precedência de `wHParamRegex` antes de `wHPathRegex`; `AppImageLoaderFactory` liga `OkHttpNetworkFetcherFactory` ao `SharedHttpClient` com `ProxySelector` dinâmico; `SpotifyHashProvider` atualiza 13 hashes GraphQL para `web-player_2026-12-28`; `YouLyPlus` remove o espelho morto `lyricsplus.prjktla.workers.dev` (HTTP 404).
- **Verificação:** 12 módulos unitários aprovados (**1.836 testes, 0 falhas, 26 pulados**), `:app:assembleGmsMobileUniversalDebug` e `:app:assembleGmsMobileUniversalRelease` (R8 + `lintVital`) aprovados, `release_notes.py 2.0.79` validado e live checks (`ZP_SERVICE_CHECK=true`) aprovados (`YouTubeServiceCheck`: 5/5 `VISIONOS` + `ANDROID_VR@1.65.10`, `ANDROID@20.10.38` e `IOS@20.10.4` todos `HTTP 206`; `SpotifyServiceCheck` verde).
- **Não testado / Limitações conhecidas:** nada desta versão foi conferido em aparelho físico/emulador; a matriz completa da Fase 5 (`assembleDebug`/`assembleRelease` de todas as 20 variantes) não foi rodada localmente (fica a cargo do workflow `.github/workflows/release.yml` no GitHub Actions); `SpotifyTrackIsrcApi` segue sem chamada no `:app` porque o REST `/v1/tracks?ids=` retorna HTTP 429 com token WebPlayer; `editPlaylistAttributes` não existe mais nos bundles do Spotify; subprojeto `desktop/` permanece inalterado (ainda referencia `tidalsync` removido).

## 0.10 Versão 2.0.78 (versionCode 107): capas do Opus, fontes de FLAC e Modo Carro (28/12/2026)

- **Capas:** ao trocar FLAC por Opus, a música era gravada sem capa e o player mostrava a logo do app. `orYouTubeCover` usa a capa do vídeo quando não há nenhuma, e `SongDao.fillMissingYouTubeCovers()` conserta na abertura as músicas já gravadas. Conferido no emulador com duas músicas deixadas sem capa de propósito.
- **Fonte só com AAC:** `CommunityLosslessSource` pede outra fonte em `/v2/play` quando o espelho entrega `audio/mp4`, e continua conferindo o cabeçalho `fLaC`. AAC nunca é gravado como FLAC.
- **Link recusado:** 403 no `HEAD` não encerra mais o download, porque o `GET` decide. 401 ou 403 de origem `community:` pede um link novo até o limite de tentativas.
- **Remixes:** `QobuzCandidateMatcher` aceita o nome do remix com hífen ou entre parênteses e continua recusando remix de outra pessoa.
- **Fila do YouTube:** sem o painel da fila, `YouTubeQueue.knownSongsStatus()` mantém a música escolhida (erro "Watch next playlist panel unavailable" nos logs do aparelho).
- **Modo Carro:** o visual fica em `CarModeContent.kt`; a lógica de voz, noite, EQ e playlists continua em `CarModeScreen.kt`.
- **Verificação:** portão padrão local aprovado (1.815 testes, 0 falhas, 25 pulados) e APK Release universal compilado com R8. O build completo da Fase 5 não foi rodado.
- **Não testado:** a rota `/v2/play` com uma sessão real do Monochrome (no emulador ela responde 401 `SESSION_REQUIRED`), e por isso os downloads que falharam nos logs não foram repetidos. No Modo Carro, segurar a capa para curtir e a busca por voz não foram acionados na tela nova. Nada desta versão foi conferido no aparelho.
- **Fora do catálogo de FLAC nos logs:** Stay with Me (PATIØN), ACID (DnB), Hit or Miss (BOYO), Four Seasons (Digitalism), Nois Vai Pra Praia e Flower In A Hurricane continuam em Opus.

## 0.9 Versão 2.0.77 (versionCode 106): fila de downloads, estimativa e erros sem internet (27/12/2026)

- **Fila presa:** o `DownloadManager` nasce pausado e só o serviço o solta. `DownloadUtil.resumeWaitingDownloads()` roda no `MainActivity.onStart()` e retoma o que ficou em `STATE_QUEUED`. Downloads pausados pela pessoa (`STATE_STOPPED`) não mudam. No emulador, 3 músicas presas na 2.0.76 depois de `am force-stop` terminaram em 8 s com a correção.
- **Estimativa do FLAC:** `PlaylistDownloadProgressCalculator.estimatePlaylistBytes` usa a duração somada e, com 10 ou mais FLACs no aparelho, a média de bytes por segundo deles (`FlacSizeAverage.kt`). A atualização das playlists mantidas offline continua com a estimativa conservadora.
- **Marca de baixada:** `CachePlaylistViewModel` não grava mais `dateDownload` em música só em cache. Na 2.0.76, abrir "Mais opções" uma vez no emulador marcou 40 músicas. As marcas erradas já gravadas saem pela verificação de downloads (`OfflineConsistencyAuditor`).
- **Reprodução sem rede:** `PlaybackFallbackLadderResolver` para na primeira falha de conexão quando não há rede ativa. Antes, tentava todos os clientes por cerca de 30 s e podia terminar em pedido de login. `PlaybackErrorInfo` reconhece falha de rede e tempo esgotado pela causa.
- **Playlists:** o aviso da fila aparece uma vez por pedido (`claimAnnouncement`), e um pedido lido do disco sem registro no WorkManager é decidido pelo arquivo.
- **Biblioteca sem conta:** "Adicionar à biblioteca" grava só no aparelho. Com conta, continua curtindo a música no YouTube Music, como antes.
- **Verificação:** portão padrão local aprovado (1.805 testes, 0 falhas, 25 pulados) e APK Release universal compilado com R8. O build completo da Fase 5 não foi rodado.
- **Não testado:** nada desta versão foi conferido no aparelho; as telas foram vistas no emulador, sem áudio e sem conta do YouTube Music. O painel de playlist reaberta, o aviso único da fila, a média dos FLACs da pessoa e o erro ao carregar uma playlist do Spotify não foram vistos na tela.

## 0.8 Versão 2.0.76 (versionCode 105): correções do teste completo por adb (27/12/2026)

- **Buscar:** `SearchDiscoveryViewModel` mantém na tela a página salva e guarda a nova para a próxima abertura. Antes, os itens trocavam de lugar cerca de 1,4 s depois de aparecer.
- **Player:** Voltar em Baixar e no Timer fecha o painel (`FullPlayerOptionsMenu`).
- **Atualizações:** a tela consulta sempre o GitHub (`forceRefresh = true`), sem usar a resposta guardada por 6 horas.
- **Bitrate:** `Format.displayBitrate` usa a média quando o pico informado pelo YouTube passa do dobro dela. Registros antigos no banco não são corrigidos.
- **Alinhamento:** `alignMenuHeader()` nos cabeçalhos dos menus, `ActionsEndPadding` em `YumaCollapsingScaffold` e `YumaSwitch` como interruptor único.
- **Medido no S25+ (APK Release com R8, antes dos consertos de Buscar, bitrate e botões do topo):** primeira tela em 138 a 158 ms segundo o Android, Biblioteca em 217 ms, Downloads em 175 ms, playlist em 433 ms, artista em cerca de 440 ms, quadros lentos na rolagem entre 0,24% e 0,97%, 585 MB PSS.
- **Verificação:** portão padrão local aprovado (1.803 testes, 0 falhas, 25 pulados) e APK Release universal compilado com R8. O build completo da Fase 5 não foi rodado.
- **Não testado:** no aparelho, só a tela Início foi conferida por foto; as outras telas e a reprodução foram conferidas no emulador, sem áudio. O cabeçalho do menu de álbum não foi visto na tela.

## 0.7 Versão 2.0.75 (versionCode 104): desempenho e polimento visual (27/12/2026)

- **Dados salvos:** as notas de versão do GitHub e as páginas do Spotify saíram do DataStore (`CachedTextsMigration`) e ficam em arquivos no `cacheDir` (`TextFileCache`, `PageCache`, `ReleasesCache`). No aparelho de teste o arquivo de ajustes foi de 748 KB para 3,9 KB, com os outros 53 ajustes preservados. Artista, playlist online, playlist e álbum do Spotify abrem com a última página salva.
- **Rede:** `VisibleViewCounts` pede as reproduções só das músicas paradas na tela. O Início do Spotify salvo há menos de 15 minutos não é buscado de novo, a não ser que o feed principal tenha falhado.
- **Capas:** cache em memória de 36, 64 ou 112 MB conforme a RAM do aparelho, e miniatura em disco da capa gravada nos arquivos.
- **Medido no S25+ (APK Release com R8, comparado com a 2.0.74 publicada):** abertura de ~1,7 s para ~1,05 s; artista já visitado de 1.785 para 425 ms; Início do Spotify já salvo de 3.187 para 150 ms; Downloads de 284 para 183 ms. A Biblioteca ficou igual (189 e 217 ms). As duas versões usaram dados próprios.
- **Verificação:** portão padrão local aprovado (1.795 testes, 0 falhas) e APK Release universal compilado com R8. O build completo da Fase 5 não foi rodado.
- **Não medido:** abertura do player, campo de busca e uso de memória em relação à 2.0.74 (585 MB PSS depois de percorrer as telas).

## 0.6 Versão 2.0.74 (versionCode 103): redesign completo e proteção contra perda de dados (27/12/2026)

- **Redesign:** telas principais refeitas, e cores, fonte e componentes novos no app inteiro, conforme `docs/redesign/design-system.md` e `docs/redesign/proposta.html`. Removidos `PlayerDesignStyleKey`, `PlayerBackgroundStyleKey` e `UseSystemFontKey`, que nenhuma tela oferecia mais.
- **Perda de dados (Lote 1):** sincronizações incompletas do YouTube Music e do Spotify não apagam nada; músicas locais só saem da biblioteca com prova de que o arquivo não existe; a cópia antiga só é apagada quando é a mesma gravação; a marca de baixado e a pasta escolhida são preservadas.
- **Fontes de FLAC:** Monochrome ligado de fábrica, na ordem Qobuz e depois Monochrome, com estado real na Central de serviços.
- **Verificação:** portão padrão local aprovado e APK Release com R8 testado no emulador. O build completo da Fase 5 ficou parcial: 5 das 20 variantes (gms mobile, Debug e Release), sem erro. As variantes de TV e foss não foram compiladas localmente.
- **Não testado:** login do Qobuz por e-mail, TalkBack e tela dividida.

## 0.5 Versão 2.0.73 (versionCode 102): auditoria completa de estabilidade P0–P3 e módulos (26/12/2026)

- **Áudio / DSP / C++ (P0):** Bass-Swap do `CrossmixTransitionAudioProcessor` corrigido + snapshot `@Volatile` dos buffers DSP; `FindMixOutTime`/`SampleEnvelope`/`dj_filter` sem UB/underflow/strict-aliasing; desconexão imediata no `usb_pass.cpp`; `PcmSampler` com PCM 24/32-bit/float e limites anti-OOM; `SpatialAudioProcessor` invalidando estado em troca de canais surround + correção ILD; `CrossmixDirector` com `coroutineScope`.
- **Banco, Sync, Playback e Infra (P0–P2):** `SchemaTools` seguro sem corrupção de FKs no SQLite ≥ 3.26 e fim de `delete(artist)` em cascata em `MusicDatabase.update(album)`; `GlobalDialogsHost` sem loop infinito de update; `YtmSync` preservando locais; `BotGuardTokenGenerator` seguro na Main Thread + `requestId`; `StreamErrorRouter`, `StreamPrefetcher`, `PlaybackStreamFetcher`, `BackupRestoreViewModel`, `CarVoiceWakeListener`, `MonochromeWebCheckActivity`, `LoginViewModel`, `AiTextService`, `FlacMetadataWriter`, `:core:innertube`, `:designsystem`, `:flaccore`, `:spotifycore`, `:moriextractor`, `:morideobfuscator` e `desktop/LibraryPlayer` corrigidos.
- **Higiene e testes:** limpeza de 171 entradas órfãs de SponsorBlock em `baseline-prof.txt`, limpeza de `.github/pull_request_template.md`, +8 suítes novas e 4 atualizadas; portão Gradle completo aprovado (1.619 testes nos 12 módulos com suítes, 0 falhas; APK Debug + CMake 4 ABIs; Lint; APK Release R8/minify).

## 0.4 Versão 2.0.72 (versionCode 101): letras palavra-por-palavra e correções S25+ / Android 17 (26/12/2026)

- **Letras:** prioridade real para palavra por palavra (`LyricsHelper`), upgrade 1× em segundo plano de letras `REMOTE` por linha para palavra por palavra (`LyricsDelegate`), `FlacLyricsSidecar` consultando `YouLyPlus` → `Unison` → `LrcLib` com conversão `.lrc` limpa, e `PlainLyricsView` com aviso *"Letra sem sincronização"* e opacidade suavizada.
- **S25+ / Android 17 (via ADB):** uniforms AGSL `half4` em `AmbientBackdrop`/`AvatarBackdropGlow` (+ loop LTPO `delay(33ms)`), caches `BlurEffectCache`/`LyricsBlurEffectCache` limitados e limpos em `onTrimMemory`, remoção de DiskReads da Main Thread em `CrossfadeTrackAnalysisProbe`/`QueuePersistenceStore`, `PerformanceTelemetry` usando `activity.display`, auditoria de órfãos paralela (8 workers), `100%` corrigido no Snackbar e botão de fallback sem truncamento.

## 0.3 Versão 2.0.71 (versionCode 100): hotfix offline e Downloads (26/12/2026)

- Reprodução offline imediata para faixas baixadas no `downloadCache` do YouTube mesmo com fonte em FLAC, pré-aquecimento do `LocalAudioIndex` em Downloads, dispensa de varredura síncrona de pasta para FLAC 24-bit+ e ReplayGain condicional à normalização ativa.
- Cabeçalho de Downloads sem truncamento exibindo contagem e tamanho por formato (`FLAC: N (tamanho) · YouTube: N (tamanho)`) e feedback visual com spinner (*"Verificando…"*) no botão **Limpar órfãos**.

## 0.2 Versão 2.0.70 (versionCode 99): evolução em 4 fases (26/12/2026)

- **Downloads (FLAC + YouTube):** busca de letras LrcLib paralela fora do `diskWriteSemaphore`, cancelamento imediato de `Call` OkHttp, remoção de `Referer` indevido em FLAC, preservação de `.part` em interrupções transitórias, paridade Wi-Fi/carregador no `DownloadManager` do ExoPlayer, notificações clicáveis consolidadas, coalescing para playlists grandes, correção A7 (cache seletivo do YouTube) e limpeza de código morto `MP3_320`.
- **120 Hz / LTPO e gestos:** `CoverMorphLayer` em `graphicsLayer` (zero `Slow bitmap uploads`), `ContainerTransform` sincronizado com `NavigationTransitions`, `MutatorMutex` no player sheet, arrasto 1:1 com `VelocityTracker`, economia LTPO em `AmbientBackdrop`/`PlayingIndicator`/`HeroCarousel`, e suporte completo a `LocalAnimationsDisabled` (incluindo `SplashOverlay`).
- **QoL, Áudio, Backup, Conta, Modo Carro, U2/U3:** fila FLAC expansível (pausar/retomar/cancelar faixa), fallback 1 toque por item falho, menu `⋮` completo em faixas FLAC, espaço FLAC vs YouTube + limpar órfãos, pill+háptica na seekbar, retorno imediato ao Pure Audio 24-bit, fade PCM do Sleep Timer no USB Exclusivo, Backup O1, rollback atômico de login, fallback de notificação no Modo Carro (Android 17), TalkBack U2 e i18n U3.
- **Modularização, testes e Lint:** `FlacDownloadWorker` modularizado em 4 classes (`FlacRangeDownloader`, `FlacFinalizer`, `FlacNotificationPresenter`, `FlacQueueStateInspector`), 1.552 testes multi-módulo passando (0 falhas), `baseline-prof.txt` atualizado e redução de Android Lint de **162 → 2 erros**.

## 0.1 Versão 2.0.69 (versionCode 98): auditoria de 25/12/2026

Relatório completo, com causas, testes e pendências: `AUDITORIA_E_EVOLUCAO_ZERO_PLAYER.md`.

- 30 defeitos corrigidos em downloads, selos de áudio, backup, login, fluidez e interface. Seis eram graves.
- Portão oficial: 1.532 testes, 0 falhas. Release com R8 testada no emulador: abertura, reprodução, download do YouTube Music e FLAC local.
- No Galaxy S25+ foram testados abertura, busca, reprodução, tela apagada e a correção do HTTP 401 após sair do login.
- Falta testar em aparelho: download em FLAC, playlist grande, backup de ida e volta, DAC USB, Bluetooth e Android Auto.

## 1. Auditoria de 22/12/2026

### Erros corrigidos
- Play no fim da fila recomeça com um toque, no player, no widget e na reprodução automática por Bluetooth.
- Widget: cada toque recoloca o serviço em primeiro plano, e o aviso não fica preso quando a fila está vazia.
- IA: resposta vazia passa para o próximo modelo em vez de virar erro.
- Telas com WebView (login do YouTube e do Spotify, PoToken): a queda do renderizador fecha só a tela, não o app.
- PoToken: um motor morto é recriado no pedido seguinte.
- Análise de faixas: registro corrompido no banco é refeito.
- Android 8 e 9: a romanização por ICU, que exige Android 10, é pulada em vez de derrubar o app.
- Android 8 a 11: consultas com mais de 999 IDs são divididas ou filtradas em memória (sincronização, playlists, histórico, busca e álbuns baixados).
- Traduções: formatos inválidos em hindi, hebraico e urdu causavam erro ao montar o texto. Plurais em português e francês corrigidos.
- Sair da tela no meio de um carregamento não é mais registrado como erro (playlist local, lançamentos e validação de backup).

### Desempenho
- `compose_compiler_config.conf` apontava para pacotes antigos. Os modelos do YouTube e do Spotify voltaram a ser estáveis para o Compose. Ao mudar esse arquivo, recompile com `--rerun`: a compilação incremental não refaz as telas já compiladas.
- O WebView do PoToken é liberado quando o app vai para segundo plano, e o cache de análises guarda no máximo 100 faixas.
- Menus de seleção, álbum e playlist acompanham o estado real dos downloads.
- `app/src/main/baseline-prof.txt` vem do uso real num aparelho, e não mais de uma lista escrita à mão. O cabeçalho do arquivo mostra como gerar de novo.
- 501 recursos sem uso removidos (textos em todos os idiomas e 71 arquivos de imagem).

### Teste em aparelho com Android 17 (Galaxy, API 37, versão debug)
- Regra rígida de áudio em segundo plano ligada (`cmd audio set-hardening enable`, a mesma exigida de quem usa targetSdk 37): tocar, pausar, voltar e pular faixa com o app em segundo plano, sem nenhum bloqueio.
- Ações do widget enviadas por ADB com o app morto: tocar, próxima e pausar respondem, sem queda. Falta o toque no widget de verdade, na tela inicial.
- Letras com tradução, fila, busca, biblioteca, playlist, notificação e troca natural de faixa: certos. As telas de login do YouTube e do Spotify abrem (sem entrar na conta).
- Fluidez na versão debug (quadros lentos): busca 1,55%, playlist 4,36%, primeira abertura das abas 9,59%. A versão release instalada (2.0.41, antes destas correções) tinha 2,73%.
- Erro achado e corrigido: na busca, as músicas embaixo do cartão de um artista mostravam a duração no lugar do nome dele.
- Com YouTube Music, Spotify e Qobuz conectados:
  - FLAC do Qobuz baixado com o app em segundo plano: 70,7 MB em 15 s, 24-bit/96 kHz. No PC, o arquivo decodifica inteiro sem erro e tem capa, ISRC e etiquetas.
  - Opus/AAC do YouTube Music: a opção aparece junto de FLAC e MP3, e o download funciona em segundo plano.
  - Curtidas e playlists do Spotify aparecem, e as curtidas tocam em FLAC 16-bit/44,1 kHz.
- Erro achado e corrigido: no alto-falante, o "Caminho do sinal" dizia 96 kHz sem conversão, mas o Android converte para a taxa do sistema (48 kHz neste aparelho).
- Texto "1 músicas" no diálogo de download corrigido.
- `targetSdk` 37 (versão 2.0.42):
  - `ACCESS_LOCAL_NETWORK` declarada e pedida na sincronização com o PC e no proxy da rede local. O pedido e a recusa da sincronização funcionam no aparelho; o proxy não foi testado nele.
  - Erro achado e corrigido: com o app fechado, o play pelo widget ficava mudo uns 5 s depois. O app e a Media3 iniciavam o serviço de novo, e o Android retirava a permissão "em uso" dada pelo toque. `MusicService` agora ignora esse início repetido. Com `set-hardening enable`, tocar, pular, pausar e voltar ficam sem corte.

### Versão 2.0.43 (versionCode 72)
- Erros achados e corrigidos: Top mixes mostrava um mix só, atualizar repetia o mesmo mix no dia, e a playlist com IA estourava o tempo com o OpenRouter Free.
- Conferido no aparelho (versão debug, chave do Gemini): 5 mixes, atualizar troca os mixes, playlist de 10 músicas criada em 14 s.
- Não testado no aparelho: a versão corrigida só com a chave do OpenRouter, e os mixes locais com a IA fora do ar (só em teste unitário).

### Versão 2.0.44 (versionCode 73)
- Novo: streaming só pelo YouTube Music com FLAC só para download, ajuste da letra por saída de áudio, fade no timer de sono, troca de clipe pela música, busca de AutoEQ, escolha da versão no Qobuz, "Descobrir", despertador e karaokê. As ideias vieram do MuSicX e do Square (os dois GPL-3.0); a origem está no KDoc dos arquivos portados.
- Conferido no aparelho (Galaxy S25+, API 37, versão debug):
  - Despertador tocou no minuto certo com o app morto e a tela bloqueada, pelo canal de alarme. "Parar" no aviso pausa, e o de uma vez só se desliga.
  - Karaokê: a gravação da entrada e da saída mostra que só a voz sai. Os dois modelos processam 2 s de música em 0,2 a 0,3 s. Avançar, pular faixa, trocar de modelo e ligar o Som puro funcionam.
  - Timer de sono: o volume cai de 0 a -29 dB nos últimos 30 s, e depois pausa.
  - Qobuz: a versão escolhida vale na hora e continua depois de reabrir o app. Voltar ao automático também foi feito.
  - Karaokê também no build minificado (R8), numa instalação canary separada e já removida.
  - AutoEQ: 8.850 medições, e a curva do Sony WH-1000XM5 foi aplicada. "Descobrir" montou a fila em cerca de 10 s.
- Erros achados no aparelho e corrigidos antes do commit:
  - Desligar o karaokê derrubava o app no driver Adreno (`clReleaseContext`). Agora há um contexto de GPU único, que nunca é solto; os modelos e buffers são.
  - Ligar e desligar rápido carregava o modelo mais de uma vez e a memória passava de 3 GB.
  - A troca de clipe não reconhecia " - Official Video" sem parênteses e só olhava os 5 primeiros resultados da busca.
- Memória (versão debug): cerca de 550 MB sem karaokê, 1,4 GB com o modelo da placa gráfica e 840 MB com o leve. Ao desligar, volta para perto de 700 MB.

### Versão 2.0.48 (versionCode 77)
- Novo: motor de download comunitário (`CommunityLosslessSource`, `CommunityStreamResolver`, `CommunityBackendHealthChecker`) portado do MuSicX e Echo `lossless-extension`, convivendo com a conta própria do Qobuz na ordem arrastável de prioridade (com teste ao vivo de servidores).
- Corrigido: reconhecimento de músicas já baixadas (MP3 320 cross-folder, tags MediaStore + SAF + prefixo numérico `01 - `, qualidade da fonte indexada por faixa além de `songId`, lotes YouTube consultando o catálogo local e menus individuais consultando o disco).
- Desempenho/logs: leitura de corrente de bateria em µA corrigida no `PerfTelemetry`, shader AGSL de `AvatarBackdropGlow` convertido para `float` puro, preload do `HeroCarousel` limitado em pixels, cache em disco do `base.js` no QuickJS sem `println`, cooldown de 10 min no REST `recently-played` 429, validação de YouTube ID nas legendas e filtro de posição em widgets sem barra de progresso.

### Versão 2.0.47 (versionCode 76)
- Erro corrigido: o escopo do `MusicService` usava um `Job()` comum, e a falha de uma única tarefa cancelava todas as outras sem crash e sem log. O serviço seguia vivo, mas o widget parava, a fila ficava só com a música tocada e o karaokê não carregava. Agora usa `SupervisorJob`, com teste em `ServiceScopeTest`.
- Visto no Galaxy S25+ com a 2.0.46. A correção foi testada na versão debug com uma playlist do Spotify de 61 músicas (avançar 3 vezes).
- Não identificado: qual tarefa falhou primeiro (o logcat já tinha sido sobrescrito).

### Versão 2.0.46 (versionCode 75)
- Só a correção do painel da playlist, que ficava em "Na fila" depois de "Limpar todos os downloads" (detalhes na seção da 2.0.45).

### Versão 2.0.45 (versionCode 74)
- Novo: baixar todas as músicas de uma vez (artista, "ver tudo", histórico e estatísticas), "Melhor parte", versão do YouTube para faixa do Spotify, "Manter baixada", linhas do início pelo que se ouve no app e volume com a tela apagada. As ideias vieram do Meld e do Echo (os dois GPL-3.0); a origem está no KDoc dos arquivos portados.
- Erro corrigido: no karaokê a música parava e o botão de tocar ficava alternando sozinho. A fila de áudio esvaziava antes de o trecho seguinte ficar pronto.
- Conferido no Galaxy S25+ (versão debug):
  - Karaokê com os modelos "Melhor qualidade" (60 de 60 amostras tocando) e "Leve" (62 de 62), com troca de faixa e de modelo, sem parar.
  - "Melhor parte" pulou de 2:37 para 0:48, no começo do refrão.
  - "Manter baixada" com o app fechado e a tela apagada: 33 de 34 músicas baixadas pelo YouTube; a que não foi achada fica para a próxima passada. Em FLAC e em MP3, 3 de 3 cada.
  - Baixar tudo: "Top músicas" (5 de 5, sem "concluído" falso no botão do topo), "ver tudo" (95 de 95) e histórico em MP3 (19: 14 pelo Qobuz e 5 pelo YouTube, por não haver no Qobuz). Nas estatísticas só o diálogo foi aberto, com as 19 músicas.
  - Início: "Novidades de quem você ouve" (20 lançamentos, com data e artista; abre e toca) e "Porque você ouve" (20 artistas).
  - Volume com a tela apagada: segurar + avança, segurar - volta e o toque curto só muda o volume. As teclas foram simuladas pelo adb, com a tela bloqueada e o relógio na tela.
- Conferido no emulador: baixar as 5 "Top músicas" de um artista pelo YouTube, a linha "Porque você ouve" e a troca da versão do YouTube, com volta ao automático.
- Erros achados nos testes e corrigidos antes do commit:
  - "Manter baixada" punha as músicas do YouTube na fila, mas nada a soltava com o app fechado. A tarefa agora solta a fila e espera os downloads.
  - O botão do topo do artista mostrava "concluído" com só as 5 primeiras baixadas.
  - Um artista com dois IDs no Spotify tinha o tempo de escuta dividido.
- Erros achados nos testes do aparelho, depois do primeiro commit da versão, e corrigidos:
  - "Novidades de quem você ouve" nunca aparecia: na página do artista a data vem em partes (ano, mês, dia), e os singles e o último lançamento não eram lidos.
  - O painel da playlist mostrava "Erro" em música já baixada quando o Qobuz a guardava com outro nome de álbum.
  - Volume com a tela apagada só mudava o volume no Galaxy: com o relógio na tela, quem repassa a tecla é a interface do Android (`com.android.systemui`), que era tratada como outro app.
- Corrigido na 2.0.46: "Limpar todos os downloads" deixava o painel da playlist em "Na fila". A limpeza agora encerra os pedidos do YouTube Music e tira dos pedidos do Qobuz as faixas que tinham vindo do YouTube. Conferido no Galaxy S25+ com uma playlist de 61 músicas já baixada; limpar no meio da identificação e o caso do Qobuz só têm teste unitário.
- Não testado: volume com a tela apagada pelas teclas físicas e em aparelho de outra marca. O emulador cai ao abrir o app, com erro do próprio emulador (139).

## 2. Pendente (por prioridade)
1. Baixar uma playlist inteira no aparelho e enviar alterações para o YouTube Music e o Spotify (curtir, editar playlist): não testado para não mexer nas contas.
2. Com um aparelho Bluetooth ligado de verdade: reprodução automática por Bluetooth e modo carro com o app fechado.
3. Tela apagada por muito tempo e fim da fila sem internet (o fim da fila tem só teste unitário).
4. Modo carro e reprodução automática por Bluetooth com o app fechado, no Android 17: o serviço pode começar sem a permissão "em uso", e o Android recusa ou corta o som. Fazer o teste do item 2 também com `cmd audio set-hardening enable`; depois, desfazer com `clear-hardening`.

5. Ajuste da letra e troca de saída com fone Bluetooth e DAC USB ligados. O fade do timer de sono não age de forma gradual no modo USB exclusivo.
6. Validação em estrada do Modo Carro `v2.0.68` (palavra `"Sentra"`, filtro `CarVoiceMusicFilter`, streaming leve do YouTube e aceno por luz/proximidade no Galaxy S25+).

*(Itens antigos de Despertador e Karaokê foram encerrados com a remoção desses recursos na `v2.0.67`.)*

## 3. Regras que valem para qualquer agente
- Nunca contornar DRM ou burlar permissões de plataforma; manter FLAC real (Qobuz do usuário / fontes configuradas) e YouTube Music (Opus/AAC) sempre funcionais.
- Nunca converter MP3/AAC/Opus em FLAC e chamar de original. Nunca usar prévia de 30 s como download.
- Nunca mostrar ou gravar tokens, cookies, App ID/Secret ou chaves de IA em código, logs, commits ou tela.
- Nunca inventar resultado de teste. Nunca esconder erro com catch genérico.
- Preservar biblioteca, banco (Room v42), playlists, logins do usuário e a pasta `desktop/`.

## 4. Histórico até a 1.4.8

### Rodadas anteriores (já commitadas)
- TIDAL/Monochrome removidos. Lossless vem só da conta Qobuz do próprio usuário.
- Som puro por padrão. Central de serviços mostra o estado de YouTube Music, Spotify e Qobuz. Segredos ficam mascarados.
- FLAC real pelo Qobuz:
  - Vários App Secrets com rotação automática, com Mutex e índice persistido.
  - Teste real: 48/50 faixas em FLAC (16/44,1 até 24/96), conferidas no PC.
- Exportar downloads para uma pasta; importar playlist por link; Mix diário mais rápido.

### Nesta rodada (commit novo)
**"Tocando Agora" mostrando outra música (prioridade crítica)**
- Investigação no emulador com Spotify e Qobuz logados:
  - Tela, MediaSession e notificação ficaram iguais em 15 pulos rápidos (RapCaviar), em 16 pulos (Daily Mix 1) e depois de forçar o fechamento e reabrir o app.
  - Os 50 mapeamentos Spotify→YouTube no banco estão coerentes: nenhum título divergente e nenhum ID duplicado.
- Causa real encontrada: o *áudio* podia ser outra gravação.
  - O matcher do Qobuz apagava o texto entre parênteses antes de comparar. Assim "Música (Remix)", "(Live)", "(Acoustic)" etc. pontuavam igual à original.
  - A duração já tinha sido apertada na rodada anterior.
- Correção em `QobuzCandidateMatcher.versionMarkers` + campo `version` do Qobuz:
  - Recusa versão diferente: ao vivo, remix, acústica, instrumental/karaoke, sped up/slowed/nightcore, a cappella, demo.
  - Remaster e radio edit continuam aceitos.
  - 4 testes novos.
- Prova no log (`QbdlxSource: match '<pedido>' -> '<escolhido>'`): 14/14 faixas do Daily Mix com o título certo e duração a até 2 s.
- Não testado: crossfade ligado e Bluetooth/tela de bloqueio em aparelho real.

**Downloads**
- MP3 320 kbps pelo Qobuz (format_id 5), só o arquivo que o Qobuz entrega. Nunca prévia de 30 s, nunca conversão. 3 testes novos.
  - `FlacDownloader.downloadFlac(..., formatId = 5)` → worker usa `resolveFormat(song, 5)`.
  - Se já existir FLAC íntegro ou o mesmo MP3, não baixa de novo.
- `PlaylistDownloadCoordinator` (novo): o "baixar playlist" roda fora da tela.
  - Antes, sair da tela cancelava a identificação no meio.
  - Não roda duas vezes a mesma playlist e não enfileira o que já está na fila.
  - Tem `cancel()` (só tira os pendentes, nunca apaga o que já baixou).
  - Registra tempos (`PlaylistBench`): identificação, 1ª faixa na fila, ms/faixa e memória.
- `AdaptiveLimiter` (novo): as buscas da playlist começam com 4 simultâneas, sobem até 6 sem erros e caem para 2 com pausa maior em caso de falha. Antes eram 3 fixas com 400 ms. 3 testes.
  - Num build debug, o arquivo `files/bench_legacy_batch` liga o modo antigo, para medir antes × depois no mesmo APK.
- Cada pedido de download tem a tag `song:<id>`, e o worker publica velocidade/bytes (`speed`, `bytes`, `ext`): base para o painel de progresso.
- Uma playlist inteira não mostra mais 1 Toast por faixa.
- Log `DownloadBench` por arquivo: bytes, ms e MB/s.
- Segurança: a URL assinada do FLAC e o JSON bruto do `getFileUrl` saíram dos logs.

**Testes**
- flaccore: 67 testes, 0 falhas.
- app: 651 testes, 0 falhas (21 ignorados, como antes; +7 testes novos nesta rodada).
- APK release x86_64 (`assembleFossMobileX86_64Release`) compila com R8 e lintVital sem erros.

### Rodada atual (motor paralelo, ISRC direto, UI de playlist e auditoria offline)
- **Atalho Spotify → Qobuz por ISRC (`SpotifyPlaylistDownload.buildDirectQobuzMetadata`)**:
  - Para FLAC e MP3 320, consulta em lote (`database.getSpotifyMatches`) todos os casamentos já salvos (reutilizando `youtubeId` quando existe, sem duplicar na biblioteca) e usa `spotify:<id>` direto com `isrc`, título, artistas, álbum e duração para o restante — **zero buscas no YouTube Music**.
  - Pré-checagem em disco (`FlacDownloader.hasHealthyLocalFile`) pula faixas já baixadas íntegras antes de enfileirar Workers no WorkManager.
  - Benchmark JVM (preparação + deduplicação): 10 faixas = 0,08 ms; 30 = 0,31 ms; 50 = 0,30 ms; 100 = 0,47 ms; 200 = 0,67 ms; 300 = 0,85 ms.
- **Pool de execução, OkHttp e cache de capa (`App.kt`, `FlacDownloadWorker.kt`, `FlacDownloader.kt`)**:
  - `App` implementa `Configuration.Provider` com pool de 4 threads dedicadas (`zero-wm-1..4`) para downloads simultâneos no WorkManager (com `WorkManagerInitializer` padrão removido do `AndroidManifest.xml`).
  - `FlacDownloadWorker` agora usa `OkHttpClient` compartilhado com `ConnectionPool(8, 2 min)` (reaproveitamento de TCP/TLS), cache LRU de capas (8 MB em memória), `AdaptiveLimiter(2..4)` contra 429/5xx, validação de tamanho mínimo em MP3 (`MIN_AUDIO_BYTES`) e cache de 2s na contagem da fila.
  - `FlacDownloader.deleteFlac` agora remove tanto `.flac` quanto `.mp3`; adicionado `cancelTrack`.
- **Tela da playlist (`SpotifyPlaylistScreen.kt`, `SpotifyPlaylistControls.kt`, `SpotifyPlaylistHeader.kt`, `SpotifyPlaylistDownloadUi.kt`, `PlaylistDownloadProgressState.kt`)**:
  - Botão destacado **"Baixar playlist completa"** + diálogo de seleção persistente (`PlaylistDownloadFormatKey`) entre **FLAC**, **MP3 320 kbps** (nativo Qobuz) e **YouTube Music**.
  - Painel de progresso ao vivo com todos os 7 estados (`Não baixada`, `Em processamento`, `Na fila`, `Baixando`, `Parcialmente baixada`, `Baixada completamente`, `Com falhas`), velocidade real, bytes transferidos, ETA, contadores detalhados, lista expansível com cancelamento individual, cancelar tudo e tentar erros novamente.
- **Auditoria offline (`OfflineConsistencyAuditor.kt`, `LibraryCheckSection.kt`) e `Tocando Agora` (`PlayerConnection.kt`)**:
  - Novo auditor `OfflineConsistencyAuditor` + opção "Auditar consistência offline" nas configurações: confere `dateDownload != null` contra YouTube/Media3, arquivos locais e FLAC/MP3 íntegros, limpando registros órfãos sem apagar nenhum arquivo.
  - `PlayerConnection.onMediaItemTransition` agora limpa `audioFormat.value = null` imediatamente na troca de faixa, evitando exibir o formato da música anterior durante o carregamento.

### Rodada de validação real no emulador `zp35` (playlist "Tudao" — 313 músicas, `6lUszg6R0pKgphRnQDKkUB`)
- **Seletor de formato:** ajustado para oferecer **YouTube Music apenas quando não há licença Qobuz configurada** (com Qobuz ativo, mostra apenas **FLAC** e **MP3 320 kbps**).
- **Bug real encontrado e corrigido no teste de 313 faixas:**
  - `CoroutineWorker` devolvia o `ListenableFuture` imediatamente, permitindo que o WorkManager disparasse até 200 workers simultâneos competindo por banda/notificações, e `PlaylistDownloadCoordinator.cancel` cancelava 308 works na thread principal.
  - Corrigido: `downloadLimiter.withPermit` (adaptativo 2..4) agora envolve toda a fase ativa do download (`setForeground` + resolução + transferência + gravação), `App` limita `setMaxSchedulerLimit(20)`, `SpotifyPlaylistScreen` conta como `Baixando` apenas os slots ativos (`active = true`), e `cancel()` roda em `Dispatchers.IO`.
- **Resultados reais medidos no `zp35` (após correção):**
  - Comparativo real `PlaylistBench` (mesma playlist de 313 músicas no `zp35`):
    - **Antes (`mode=legacy`, YouTube):** `identified_ms=5647` (18 ms/faixa), `first_queued_ms=412`, `not_found=3`, `heap=55 MB`.
    - **Depois (`mode=direct_qobuz`, ISRC direto):** `identified_ms=567` (2 ms/faixa — **10× mais rápido** mesmo com cache quente), `first_queued_ms=209`, `not_found=0`, `heap=56 MB`.
  - Diálogo com estimativa real de espaço (`~9,33 GB` FLAC / `~2,62 GB` MP3 320 para 313 faixas) e painel ao vivo (`12,3 MB/s`, `Média: 3,4 MB/s`, `74,6 MB / ~2,15 GB`, `Restante: ~2m 51s`, `Identificadas: 313/313`, `Baixando: 4`) validados no emulador.
  - Auditoria offline também limpa arquivos `.part` abandonados (> 1h) na pasta privada de cache.
  - Testes: `flaccore` 67/0 falhas, `app` 652/0 falhas (21 ignorados); APKs `fossMobileX86_64Debug` e `fossMobileX86_64Release` compilados com 0 warnings nos arquivos modificados.
  - `QbdlxSource`: correspondências exatas com **`conf=1,00`** via ISRC.
  - Painel de progresso ao vivo: `Baixando: 4` (máximo exato de 4 paralelos), **8,7 MB/s**, 17 MP3s concluídos em 25 s (141,8 MB) e **52 concluídos (431,4 MB)** em menos de 1 min, ETA real na tela.
  - Retomada + deduplicação (`PlaylistBench` 2ª execução): **830 ms (3 ms/faixa)**, `already_downloaded=55`, `already_queued=256`, `queued=2`, **0 duplicatas**.
  - `Tocando Agora` / `MediaSession` durante downloads: `state=PLAYING(3), speed=1.0, description=Lisztomania, Phoenix, Wolfgang Amadeus Phoenix` — 100% sincronizado.
  - Integridade do MP3 conferida no PC (`Lisztomania.mp3`): **MPEG-1 Layer III, 320 kbps, 44 100 Hz, 9 668 440 bytes (241,7 s = 4:01)**.

### Rodada v1.4.6 (fluidez, .part atômico, espaço livre e UX)
- **Painel de progresso fora da Main Thread (`SpotifyPlaylistScreen.kt`):** `combine` + `conflate` + `flowOn(Dispatchers.Default)` + `distinctUntilChanged()`.
  - Medição real `gfxinfo` durante estresse de scroll com 313 downloads ativos no `zp35`: **Janky frames 75,03% → 57,69%** (-17,3 pp), **50th percentile 65 ms → 48 ms** (-26%), **90th percentile 109 ms → 97 ms**.
- **`.part` oculto no destino + `renameTo` atômico (`FlacDownloadWorker.kt`, `OfflineConsistencyAuditor.kt`):** evita duplicar escrita em disco para MP3 e evita lotar `/data/cache` quando o destino tem mais espaço.
- **Memória (`App.kt`, `SpotifyPlaylistTrackRows.kt`):** `FlacDownloadWorker.clearCoverCache()` em `onTrimMemory` + miniaturas redimensionadas (`160×160`) nas linhas da playlist.
- **UX & Animações (`SpotifyPlaylistDownloadUi.kt`):** espaço livre (`StatFs`) + alerta automático de espaço insuficiente no diálogo **"Baixar playlist completa"**, barra de progresso suave com `animateFloatAsState` (350 ms) e botão **"Retomar"** em 1 toque.
- **Testes:** `flaccore` 67/0 falhas, `app` 652/0 falhas (21 ignorados).

### Rodada v1.4.7 (cache Qobuz, Local-First, persistência do painel, bateria adaptativa e .m3u8)
- **Cache LRU de busca Qobuz (`QbdlxQobuzSource.kt`):** até 1.024 correspondências por ISRC/metadados em memória (elimina buscas repetidas em retentativas e streaming).
- **Reprodução `Local-First` automática (`FlacPlaybackResolver.kt`, `FlacDownloader.kt`):** toca arquivos FLAC/MP3 locais íntegros em 0 ms (inclusive sem internet / modo avião).
- **Persistência do `PlaylistDownloadJob` em disco (`PlaylistDownloadCoordinator.kt`):** salva/restaura `playlist_download_jobs.json` ao reabrir o app.
- **Painel 100% isolado (`SpotifyPlaylistDownloadPanelHost`):** `gfxinfo` no `zp35` caiu de **75,03% (`v1.4.5`) → 57,69% (`v1.4.6`) → 46,90% (`v1.4.7`)** de janky frames durante scroll!
- **Perfil de bateria adaptativo (`FlacDownloadWorker.kt`):** reduz automaticamente para 2 slots quando bateria ≤ 20% fora da tomada.
- **Exportação `.m3u8` relativa (`PlaylistM3uExporter.kt`):** compatível com o Zero Music PC.
- **Testes:** `flaccore` 67/0 falhas, `app` 653/0 falhas (21 ignorados).

### Rodada v1.4.8 (pipeline rede×disco, selo Offline, blur adaptativo, Skeleton e teste caótico)
- **Pipeline desacoplado rede × disco (`FlacDownloadWorker.kt`):** libera o slot de rede (`downloadLimiter`) assim que o download termina e grava tags/capa FLAC em `diskWriteSemaphore(2)`.
- **Selo `FLAC Offline` / `MP3 320 Offline` (`FlacPlaybackResolver.kt`, `PlayerConnection.kt`):** grava `FormatEntity` real do arquivo local no hit `Local-First`.
- **Fluidez & UX (`SpotifyPlaylistScreen.kt`, `SpotifyPlaylistDownloadUi.kt`):** blur adaptativo (`disableBlur || lazyListState.isScrollInProgress`), Skeleton shimmer ao carregar playlists e lista expansível de erros com botão individual **"Tentar"**.
- **Teste caótico humano real no `zp35` (clique duplo + cancelar + reabrir + download + play + 5 pulos + exportar `.m3u8` + Back + Home + voltar + scroll rápido):**
  - `gfxinfo`: **Janky frames 75,03% (`v1.4.5`) → 57,69% (`v1.4.6`) → 46,90% (`v1.4.7`) → 32,59% (`v1.4.8`)** (-42,44 pp!), **50th: 44 ms**, **90th: 69 ms**, **99th: 150 ms**.
  - `playlist_download_jobs.json` (33 KB) persistido, `Tudao.m3u8` exportado, `MediaSession` sincronizado (`PLAYING`, `speed=1.0`), **0 crashes / 0 ANRs**.
  - Testes: `flaccore` 67/0 falhas, `app` 653/0 falhas (21 ignorados).
