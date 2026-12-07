# Auditoria Zero Player (APK) — dezembro/2026

Branch: `claude/jolly-tesla-vg3esf`. Nada existente foi removido; nenhum motor foi recriado.

## Como foi testado (e o que não foi)

- Não há Android SDK neste ambiente: o APK é compilado pelo GitHub Actions ("Build rápido (APK de teste)").
- As partes em Kotlin puro (sem Android) rodam como testes JVM: `FlacMetadataWriterTest`, `StreamCacheConsistencyTest`, `DownloadCopyPlannerTest` (16 testes, todos passando). Os FLAC gerados nos testes foram conferidos com `ffprobe`, decodificação completa pelo `ffmpeg` e `mutagen`.
- **Nada foi testado em aparelho.** Os fluxos de tela (diálogo de cópia, botão na playlist) e a correção do Daily Mix só foram compilados, não executados.

## Matriz

| Área | Estado encontrado | O que foi feito | Verificado |
|---|---|---|---|
| Download FLAC (`FlacDownloadWorker`) | Gravava o arquivo sem tags nem capa; aceitava download truncado; salvava MP4/MP3 com extensão `.flac` | `FlacMetadataWriter` grava Vorbis Comment + capa sem tocar no áudio; confere `Content-Length`; identifica o contêiner real e nunca chama de FLAC o que não é; arquivo antigo só é apagado depois que o novo está pronto | Testes JVM + ffmpeg/mutagen; worker só compilado |
| Áudio corrompido (Daily Mix / faixas do histórico) | Hipótese: bytes de streaming de um itag e formato fixado de outro itag eram emendados no mesmo cache | `pinnedStreamFormat` confere o tamanho gravado no cache e descarta só o parcial de streaming inconsistente (nunca o download); o tamanho do cache tem prioridade sobre o formato salvo | Regra pura testada; **não reproduzido em aparelho** |
| Copiar playlist para Downloads | Não existia | Menu da playlist e barra da tela da playlist; playlist inteira ou músicas escolhidas; cópia independente (nome, capa, ordem); ignora só faixas íntegras (bytes no cache, não só o registro); baixa de novo registros "concluídos" incompletos; duplicadas, locais, indisponíveis e erros contados à parte; pausar/retomar/cancelar; abrir a cópia | Planejador testado; UI compilada no CI (build de teste ok), não usada em aparelho |
| Motor Qobuz (`flaccore`/qbdlx), Monochrome, decifrador de assinatura do YouTube | Usa tokens de terceiros embutidos e chaves extraídas de apps | **Não alterado** (ver abaixo) | — |

## O que foi recusado e por quê

As regras do próprio pedido proíbem extração de chaves, uso de credenciais alheias e remoção de proteções de conteúdo. Por isso **não** foram "consertados" nem melhorados:

- o conjunto de `user_auth_token` de outras contas e a assinatura com `app_id/app_secret` extraídos do app Qobuz;
- os relays de proxy TIDAL (Monochrome);
- a deobfuscação de assinatura de vídeo do YouTube.

Esses módulos continuam no projeto como estavam (não foram removidos, pois o pedido também proíbe remover funcionalidades). O trabalho foi feito no que está em volta: tags, integridade do arquivo, cache, interface.

## Pendente

- Metadados gravados em downloads do YouTube/Spotify feitos pelo ExoPlayer (ficam no cache, não em arquivo; os metadados estão no banco).
- Recuperação em lote de metadados no APK, refinamento visual, auditoria de código morto e medições de desempenho em aparelho.

## Segunda rodada — motores autorizados

O usuário autorizou melhorar os motores de download. O limite da primeira rodada continua: o pool de tokens Qobuz de terceiros, os relays Monochrome, as credenciais de cliente embutidas e a deobfuscação de assinatura do YouTube **não** foram tocados nem melhorados — a autorização do usuário não cobre contas/chaves que não são dele nem proteção de conteúdo. O trabalho é só sobre a transferência de bytes já autorizados.

- `DownloadManager.minRetryCount`: 2 → 5. Uma conexão instável em um FLAC grande é retentada mais vezes antes de o download ser marcado como falho.
- `FlacDownloadWorker`: queda de conexão / timeout (`IOException`) agora resulta em `Result.retry()` com o backoff do WorkManager, até 5 tentativas, em vez de falhar o download no primeiro tropeço de rede. (A verificação de `Content-Length` e de integridade da primeira rodada continua.)

Testado: as partes puras em Kotlin seguem passando no harness JVM; o worker (depende de Android) só compila no CI. **Não** testado em aparelho.

## Terceira rodada — versão 1.4.4 (vídeos 152132/152133/152134)

Ponto de restauração: tag `restauracao-antes-1.4.4` (commit 6239a8cf). Nenhum dado do usuário (biblioteca, banco, playlists, logins) é apagado ou migrado nesta versão.

### Diagnóstico dos vídeos (gravados na 1.4.2)

| Evidência no vídeo | Problema | Causa técnica | Arquivo responsável | Correção |
|---|---|---|---|---|
| Descrição de playlist do Spotify com `<a href=spotify:playlist:…>` na tela | HTML cru na interface | Descrição da API usada sem tratamento | `spotifycore/.../parser/SpotifyHomeParser.kt`, `SpotifyPlaylistParser.kt`, `api/SpotifyPlaylistQueryApi.kt` | Novo `SpotifyText.plain()` (remove tags, decodifica entidades), com teste |
| Cookie do YouTube (`__Secure-…`) legível nas configurações | Segredo exposto na tela | `previewSecureValue` mostrava o começo do cookie | `ui/screens/settings/account/AccountContract.kt` | Prévia mascarada: só tamanho e 4 últimos caracteres |
| Fonte "Monochrome" na qualidade de áudio | Proxy de TIDAL sem conta (contorna a restrição de acesso da plataforma) | Resolvedor Monochrome no registro de fontes lossless | `flaccore/.../monochrome/*`, `streaming/MonochromeStreamResolver.kt`, `di/AppModule.kt`, telas de Audio Lab | Removido por completo; ordem padrão só `qbdlx` (conta Qobuz do usuário) e addons |
| Aba/itens TIDAL | Código TIDAL problemático | Canvas do TIDAL com token embutido no build | `canvas/TidalCanvasProvider.kt`, `App.kt`, `app/build.gradle.kts` | Fonte TIDAL do Canvas e `CANVAS_TIDAL_TOKEN` removidos (o resto do TIDAL Android já saiu na 1.4.3) |
| Normalização ligada nas configurações | Som alterado por padrão | `AudioNormalizationKey` e `LowDataModeKey` liam `?: true` | `PureSound.kt`, `PassBlockers.kt`, `MusicService.kt`, `PlayerContract.kt`, `PlayerSettings.kt` e outros | Padrão `false` em todos os leitores; teste `PureSoundTest` atualizado |
| Textos em inglês ("Downloading", "Recently played", "Audio Quality & Sources") | App fora de pt-BR | Strings sem tradução na 1.4.2 | `values-pt-rBR/strings.xml` | Já traduzidos na 1.4.3; conferido: 0 strings faltando em pt-BR |
| Mini player cobrindo itens de lista e formulários | Sobreposição | Mini player fixo em telas de formulário | `ui/` (1.4.3) | Já corrigido na 1.4.3; conferido no emulador que fica acima da barra de navegação sem cobrir menus |
| "Dessincronia" letra/música | Só atraso até a próxima faixa começar | Não é dessincronia real do relógio de áudio | — | Nenhuma mudança (não reproduzido como bug) |
| Contagem de faixas mudando (69 → 63 → 31) | Contagem varia durante o carregamento paginado da playlist | Contador mostra o total parcial | — | Registrado como pendente (não reproduzido sem login Spotify) |
| "Download failed", 0%, 0 B/s | Downloads falhando | Não reproduzido: sem conta Qobuz/YouTube no ambiente de teste | — | **Pendente** — precisa de conta real para reproduzir |
| Configurações do Qobuz em inglês falando de "token pool" | Texto confuso; não existe pool embutido nesta build | Só o token colado pelo usuário é usado | `PlayerLosslessSection.kt` | Campos limpam espaços colados; validação real na Central de serviços |

### Mudanças novas
- **Central de serviços** (`settings/services`): estado real de YouTube Music, Spotify e Qobuz; botão que valida a conta Qobuz chamando `user/get` do próprio Qobuz e mostra nome, plano, país e qualidade liberada (Hi-Res, lossless ou só lossy). Nenhum token aparece.
- **Links do Spotify** (`utils/SpotifyLinks.kt`): links de playlist/álbum colados na busca, no aviso de link copiado ou compartilhados para o app abrem a tela certa. Corrigido o fechamento do app com link aberto a frio ("Navigation graph has not been set").

### Testes reais (emulador Android 15 x86_64, build fossMobile debug)
- Testes unitários do app: 641 executados, 0 falhas (21 ignorados). spotifycore, flaccore e canvas: passando. Zero-Music-PC: 162 passando.
- Reprodução real pelo YouTube Music ("Pumped Up Kicks", itag 140 AAC): AudioTrack em 44 100 Hz, 16 bits, estéreo, velocidade 1.0; medido 0,9997× tempo real em 20 s pelos frames do AudioFlinger, ou seja, **sem aceleração**. O emulador roda sem saída de som, então o chiado não foi avaliado de ouvido.
- Link `https://open.spotify.com/playlist/…?si=…` com o app fechado: abre a tela da playlist sem crash (mostra "Spotify não está conectado", esperado sem login).
- Central de serviços: abre em pt-BR com os três serviços e nenhum segredo visível.

### Não testado (sem credenciais no ambiente)
- Qobuz com conta real: download, qualidade verificada (formato, taxa, bits). O app só usa a conta do próprio usuário e nunca converte lossy para FLAC.
- Download de playlist do Spotify ponta a ponta e a causa do "Download failed".
- Não se promete bit-perfect: o Android pode reamostrar na saída do mixer.
- Observação: o seletor de formato registrou 640 000 bps para o itag 140 e o preferiu ao Opus 251; não alterado nesta versão.
