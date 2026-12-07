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
| "Download failed", 0%, 0 B/s | Downloads falhando / aviso parado | FLAC: App Secret do Qobuz errado (assinatura recusada) e corrida na troca de secret; YouTube: aviso só atualizava em mudança de estado | `QbdlxApiClient.kt`, `QbdlxCredentialStore.kt`, `DownloadUtil.kt`, `GlobalDialogsHost.kt` | Rotação de secrets segura, Central mostra a assinatura, progresso real — confirmado com conta real (48/50 FLAC) |
| Configurações do Qobuz em inglês falando de "token pool" | Texto confuso; não existe pool embutido nesta build | Só o token colado pelo usuário é usado | `PlayerLosslessSection.kt` | Campos limpam espaços colados; validação real na Central de serviços |

### Mudanças novas
- **Central de serviços** (`settings/services`): estado real de YouTube Music, Spotify e Qobuz; botão que valida a conta Qobuz chamando `user/get` do próprio Qobuz e mostra nome, plano, país e qualidade liberada (Hi-Res, lossless ou só lossy). Nenhum token aparece.
- **Links do Spotify** (`utils/SpotifyLinks.kt`): links de playlist/álbum colados na busca, no aviso de link copiado ou compartilhados para o app abrem a tela certa. Corrigido o fechamento do app com link aberto a frio ("Navigation graph has not been set").

### Testes reais (emulador Android 15 x86_64, build fossMobile debug)
- Testes unitários do app: 641 executados, 0 falhas (21 ignorados). spotifycore, flaccore e canvas: passando. Zero-Music-PC: 162 passando.
- Reprodução real pelo YouTube Music ("Pumped Up Kicks", itag 140 AAC): AudioTrack em 44 100 Hz, 16 bits, estéreo, velocidade 1.0; medido 0,9997× tempo real em 20 s pelos frames do AudioFlinger, ou seja, **sem aceleração**. O emulador roda sem saída de som, então o chiado não foi avaliado de ouvido.
- Link `https://open.spotify.com/playlist/…?si=…` com o app fechado: abre a tela da playlist sem crash (mostra "Spotify não está conectado", esperado sem login).
- Central de serviços: abre em pt-BR com os três serviços e nenhum segredo visível.

### Testes reais com contas logadas (Spotify e Qobuz do usuário)
Contas entradas pelo próprio usuário no emulador; nenhum token, cookie ou secret foi lido, gravado ou mostrado por mim.

| Teste | Resultado medido |
|---|---|
| Validar conta Qobuz | Plano Studio, BR, Hi-Res até 24 bits (resposta do próprio Qobuz) |
| Assinatura Qobuz com 1 secret | Recusada (HTTP 400 `request_sig`): era o motivo de todo FLAC falhar |
| Assinatura com 3 secrets | Aceita: o app descartou 2 e achou o certo sozinho |
| Playlist Spotify (RapCaviar, 50 faixas) em Opus/YouTube | 50/50 baixadas, 142 MB, 0 falhas; arquivos Opus 48 kHz originais |
| Mesma playlist em FLAC (1ª rodada) | 34 ok, 16 falhas → bug de corrida na troca de secret (corrigido, com teste) |
| Mesma playlist em FLAC (após correção) | **48/50 FLAC**, 1,71 GB; as 34 já baixadas foram reconhecidas e puladas; rodada em 78 s |
| Faixas sem FLAC | "Pop It" e "WELCOME": sem correspondência confiável no Qobuz; nenhuma trocada por outra música |
| Conferência dos 48 arquivos (cabeçalho FLAC lido no PC) | 48/48 FLAC válidos: 24/48 kHz (22), 24/44,1 (12), 16/44,1 (7), 24/96 (4), 24/88,2 (3) |
| Duração FLAC × biblioteca | 45/45 comparadas dentro de 5% (maior diferença 1,7%) |
| Arquivo FLAC isolado (ffprobe) | FLAC 24 bits/44,1 kHz, 1487 kbps, tags e capa, decodifica sem erro |
| Reprodução FLAC | Qobuz serviu o stream; AudioTrack em PCM float 44,1 kHz; o mixer do emulador roda a 48 kHz (o Android reamostra: não é bit-perfect) |

### Bugs achados nesses testes e corrigidos
- Secret errado do Qobuz fazia todo FLAC falhar sem explicação → campo aceita vários secrets, rotação automática, Central mostra se a assinatura foi aceita e quantos secrets estão salvos (só a contagem).
- Corrida na rotação de secret com downloads simultâneos (16/50 falhas) → Mutex + "já foi trocado, tenta de novo"; secret bom lembrado entre reinícios. 4 testes novos.
- Qobuz aceitava outra versão da música (4:05 pedida, 4:52 baixada: diferença de 19% passava) → acima de 12% sem ISRC igual é recusada. 2 testes novos (caso real incluso).
- FLAC sem álbum ia para a pasta "untitled" → usa o álbum da biblioteca ou "Singles"; apagar acha também a pasta antiga.
- "Baixar playlist" ignorava a fonte FLAC → baixa em FLAC quando configurado.
- Aviso de download travado em "0 de 1 · 0%" → progresso real e lote que não reinicia entre faixas.
- Secret aparecia em texto aberto no diálogo de edição → mascarado.
- Rótulo "Máximo (256 kbps)" prometia mais do que o YouTube entrega sem Premium → corrigido.

### Velocidade e fluidez
- Busca das faixas de uma playlist: em paralelo (3 de cada vez) em vez de uma a cada 2,5 s.
- Mix diário com IA: 100 buscas em sequência → 8 em paralelo. Sem IA o mix já é local e instantâneo.
- Fluidez: no emulador (build debug, renderização por software) a mediana foi 53 ms/quadro, número que não representa um celular. Medição confiável precisa do APK release num aparelho real.
- Nenhum crash ou ANR do app registrado nas sessões de teste. O emulador fechou sozinho algumas vezes (falha do próprio emulador/SwiftShader, sem registro de erro do app).

### Ainda não testado
- Fluidez e áudio ouvido em aparelho real.
- YouTube Music logado (Premium 256 kbps).
- A pasta dos FLAC sem escolha do usuário continua "Music/YumaPlayer" para não quebrar downloads antigos.
