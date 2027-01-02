# Notas das versões do Zero Player

Uma seção `## X.Y.Z` por versão, a mais nova primeiro. A Release usa a seção da versão do
`app/build.gradle.kts` como "Novidades desta versão" e as seguintes como "Da versão X.Y.Z".

## 2.0.94
- **O app ganhou vida, e a letra do Overclock agora está em todos os temas:**
  - Títulos, botões, chips e abas usam a mesma letra em todos os temas. Nomes de música, textos e letras continuam como estavam. Se você escolheu outra fonte nos ajustes, ela continua valendo.
  - **Fundos que acordam com a música e dormem na pausa:** uma luz dourada corre pelo Z no ZERO, estrelas piscam e uma cadente passa na Constelação, um pulso desce pela faixa no Overclock, o mostrador esquenta como válvula no Receiver e a coroa respira no Eclipse.
  - **Trocar de tema** abre o novo em círculo, a partir do ponto que você tocou. Na tela de temas, o escolhido aparece em movimento.
- **Botões e ícones que respondem:**
  - Próxima e anterior vão para o lado, aleatório cruza as setas, repetir gira e o botão tocar solta um anel quando a música começa.
  - Em álbuns e playlists, a seta de baixar cai na bandeja enquanto baixa. No fim ela vira um visto desenhado, também no player.
  - Cada aba de baixo chega do seu jeito, e o nome da música entra deslizando quando a faixa muda.
- **Cada tema com seu desenho:** a marca de "tocando agora", o carregando, o puxar para atualizar e as telas vazias ou com erro mudam conforme o tema.
- **Você escolhe quanto se mexe:** em Gráficos e desempenho há a chave nova **Cenas vivas**. "Desativar animações" continua desligando tudo, e o app agora também segue o "Remover animações" do Android.
- **Busca nos ajustes:** "wifi" sem hífen agora encontra "Wi-Fi".

## 2.0.93
- **Faixas que não ficam mais travadas, e FLAC que volta sozinho depois da verificação:**
  - Ao abrir o app depois de um tempo parado, a música podia ficar cerca de 30 segundos sem tocar e voltar em Opus com "FLAC indisponível". Agora ela espera poucos segundos pela verificação do Monochrome e começa a tocar.
  - Se você concluir a verificação depois, a resposta é aproveitada e a música atual volta para FLAC sozinha, no mesmo ponto.
  - Pular para outro ponto de uma música que já toca em Opus não para mais para procurar o FLAC de novo.
  - Uma falha passageira do servidor não marca mais a música como "não existe em FLAC".
- **Novidades:**
  - **Busca nos ajustes:** digite "wi-fi", "letra" ou "equalizador" e vá direto para a tela certa.
  - **Backup automático semanal:** escolha uma pasta e o app guarda nela a biblioteca e as configurações toda semana, com as 4 últimas cópias. Vem desligado e não inclui as contas.
  - **Botão de tocar e pausar nas Configurações rápidas** do Android: adicione o bloco "Zero Player" ao painel.
- **Mais leve:**
  - O app baixa 13 MB a menos: o dicionário de letras em japonês saiu da instalação e só é baixado na primeira letra que precisar dele.
  - As telas Conta e Sobre se redesenham menos da metade das vezes quando paradas, e as capas ocupam menos memória.
- **Mais fácil de ler e de usar:**
  - A porcentagem do download aparece ao lado do círculo, em tamanho legível.
  - Listas vazias dizem "Nenhuma música", e o texto de créditos em Sobre tem mais contraste.
  - O leitor de tela anuncia botões, chaves ligadas ou desligadas e a opção escolhida nas listas.

## 2.0.92
- **Segurança, privacidade e atualizações mais confiáveis:**
  - Cookies de conta do YouTube/Google não são mais enviados para extratores externos; segredos de logs (`X-API-Key`, assinaturas, cookies e PO tokens) agora são mascarados automaticamente.
  - Proxy rotativo isolado exclusivamente para chamadas sem autenticação; login por e-mail/senha no Qobuz migrado para `POST` com corpo de formulário.
  - Atualizador in-app corrigido para respeitar o canal Canary (`forceRefresh`), usar o link direto da release, aceitar ZIPs `gms` e `foss` e rejeitar caminhos inválidos.
- **Áudio Puro, Bluetooth A2DP, DSP, C++ e Modo Carro:**
  - Pipeline Bluetooth A2DP otimizado: FLACs 16-bit agora decodificam nativamente em 16-bit (sem promoção desnecessária para float), conexões A2DP 16-bit (AAC/SBC) recebem PCM 16-bit com dither TPDF limpo em vez de truncamento do AudioFlinger, o reamostrador hi-fi alinha-se à taxa real negociada pelo codec Bluetooth (evitando dupla reamostragem 44,1 → 48 → 44,1 kHz) e o diagnóstico do Audio Lab exibe a taxa real negociada do Bluetooth.
  - Desligar ou ligar **Áudio Puro** e atualizar curvas personalizadas agora reaplica imediatamente o perfil EQ do fone/carro Bluetooth conectado sem precisar reconectar; o botão **Áudio Puro** do Audio Lab chama o mesmo fluxo unificado de `MusicService.setPureSound(true)`.
  - Equalizador permanece conectado entre trocas de faixa e reconfigurações; estatísticas e histórico de reprodução são preservados nas transições Crossfade e Automix; `ByteOrder.nativeOrder()` garantido defensivamente nos processadores DSP 16-bit.
  - Análise harmônica em C++ corrigida para sustenidos ASCII (`C#`, `D#`, `F#`, `G#`, `A#`), smoothing seguro em buffers curtos do Crossmix, `PrecisionSink` com timestamp real ao finalizar faixa e `SincResampler` dimensionado pelos taps.
  - **Áudio Puro** protege e restaura corretamente velocidade, tom, Automix e Pular Silêncio; fones Bluetooth não são mais confundidos com carros no Modo Carro e a wake-word respeita frases normais.
- **Desempenho 120 Hz/LTPO, Banco de Dados Room v43 e Widgets:**
  - Migração Room `v42 → v43` com 10 novos índices em colunas quentes, correção de produto cartesiano em artistas por tempo ouvido, paginação corrigida com artistas bloqueados, `incrementPlayCount` atômico e auditoria offline com projeção leve.
  - Loops de animação em letras, Audio Lab, Modo Carro, skins e fundo parallax alinhados ao ciclo de vida (`repeatOnLifecycle`) e ~30 fps, sem travar telas LTPO em 120 Hz nem regravar a fila pausada a cada 30 s.
  - Cache de widgets instalados e consultas Glance sequenciais em IO evitam estouro do buffer Binder (`BadParcelableException` / `DeadObjectException` em aparelhos Samsung One UI) e eliminam StrictMode na inicialização (`CarModeScreen`) e no Modo Carro (`CarSettings`); seekbar corrigida contra duplo-seek no toque simples.
- **Padronização de textos, temas e acessibilidade:**
  - Terminologia unificada para **"Áudio Puro"** (PT-BR) / **"Pure Audio"** (EN) e **"Modo Carro"** / **"Car Mode"** em todo o app; corrigidos textos com `100%%` literal, referências obsoletas a Telegram/Palco e suporte real a fontes `.otf` personalizadas.
  - Tela de Downloads integrada aos fundos de todos os temas e Modo Claro; widget ZERO com variante clara/escura; descrições de TalkBack aprimoradas nos controles de transporte, timer e Modo Carro; remoção de código morto (`News`) e limpeza do repositório.

## 2.0.91
- **"Som puro" só muda quando você muda:** conectar um fone ou carro Bluetooth conhecido não liga mais o equalizador nem desliga o "Som puro".
  - O equalizador do menu do player agora conta como efeito: ligar um desliga o outro.
  - Plugar um DAC USB não apaga mais os ajustes do Áudio Lab, e "Restaurar" devolve o equalizador e os efeitos.
  - O "Caminho do sinal" também mostra os efeitos do Android que estiverem ativos.
- **Sem internet, nada de carregar para sempre:** "Humor e gêneros" e os álbuns salvos sem músicas mostram um aviso com "Tentar novamente".
- **Menos trabalho em segundo plano:** a fila não é mais regravada inteira a cada 10 segundos, o Histórico é organizado fora da tela principal, as capas dos widgets não se acumulam mais no aparelho, e o tema Constelação para de se mover sem música tocando.
- **Mais fácil de ler e de usar:** botões maiores, textos com mais contraste, nomes para o leitor de tela e capa do player sempre visível, mesmo com fonte grande.
- **Idiomas:** o Android passa a oferecer só os 11 idiomas com boa parte dos textos traduzida.
- **Atualização menor:** quem usa o APK universal passa a receber o da arquitetura do próprio celular.

## 2.0.90
- **Títulos fáceis de distinguir das músicas, em todos os temas:** o título de cada seção, como "Músicas mais ouvidas", agora é maior, em negrito e com mais espaço acima. Os nomes de músicas, álbuns, artistas e playlists têm peso normal, e só o que está tocando fica em negrito.
- **Configurações:** o nome de cada grupo agora se destaca das opções que vêm abaixo dele.
- **Histórico:** ao rolar a lista, as músicas não passam mais por trás do título do dia.

## 2.0.89
- **Verificação de atualizações corrigida:** o app podia dizer "Você está na versão mais recente" e mostrar uma versão antiga, mesmo com uma nova publicada. Isso acontecia quando o GitHub recusava a consulta por excesso de pedidos na mesma rede.
  - Nesse caso, o app agora confere a última versão por outro endereço do GitHub, que não tem esse limite, e o botão "Atualizar" funciona normalmente. As notas da versão podem não aparecer nessa hora.
  - Sem conexão, a tela avisa que não conseguiu verificar, em vez de dizer que está tudo atualizado.

## 2.0.88
- **Quatro temas novos, em Configurações > Aparência > Temas e cores:**
  - **Constelação:** céu estrelado no app inteiro, com o Z da abertura desenhado em estrelas e a barra de tempo em forma de constelação.
  - **Overclock:** visual gamer em vermelho, com cantos cortados, fonte própria nos títulos, parte da capa em pontos de LED e barra de tempo em segmentos.
  - **Receiver:** aparelho de som de vidro preto, com um mostrador no player que aponta a qualidade confirmada da faixa.
  - **Eclipse:** preto total, capa redonda com um anel que acompanha a música e destaque na cor da capa.
  - Cada tema muda também a abertura, o mini-player, a barra de navegação e os widgets. Os quatro são sempre escuros, e a troca vale na hora. Escolher um tema desliga o tema dinâmico.
- **Tema ZERO, que continua o padrão, com mais profundidade:** luz suave no alto da tela, Z gravado no fundo do Início e barra de tempo com degradê e brilho.
- **O som não muda:** os temas só alteram o visual. O "Som puro" e os efeitos ficam como você deixou.

## 2.0.87
- **Filtro estrito de alta qualidade (256–320 kbps reais) no Monochrome e no fallback antes do YouTube:**
  - Bloqueado o aceite de streams **Ogg/Opus** e de qualquer áudio abaixo de **256 kbps declarados / 240 kbps reais** (`tamanho / duração`) tanto na resolução do Monochrome (`q=high`) quanto na validação final de disco (`FlacFinalizer`). Áudio Opus/baixa taxa volta a ser exclusivo do fallback final do YouTube Music.
  - Quando a primeira fonte interna do Monochrome devolve Ogg Opus ou bitrate baixo em `q=high`, o motor agora rejeita o grant e rotaciona automaticamente entre as fontes restantes (`&failed={rid}` e `&only=newapi|fallback|fallback2`) buscando **MP3 320 kbps** ou **AAC/M4A ≥ 256 kbps** reais antes de cair para o YouTube Music.
  - Pedidos explícitos em **320 kbps** que caem para o YouTube Music não marcam mais a faixa como indisponível em FLAC (preservando futuros downloads lossless), e arquivos `.ogg` antigos da v2.0.86 continuam podendo ser apagados ou substituídos automaticamente ao promover a faixa para FLAC.

## 2.0.86
- **Motor Monochrome v2 (`api.jukebox.work`) muito mais resiliente e fiel ao cliente oficial:**
  - Retries curtos com backoff em `429`/`502–504` na busca (`/catalog/search`) e no `/v2/play`, eliminando o cooldown punitivo de 3 minutos em oscilações momentâneas durante filas grandes.
  - Fallback automático em até 3 faixas equivalentes (mesmo ISRC ou mesma duração ±3 s) quando o primeiro ID retorna `404` ou não possui stream lossless.
  - Rotação explícita entre as 3 fontes internas (`only=newapi`, `fallback`, `fallback2`) + espera `LOSSLESS_RETRY` (3 s) quando o servidor responde lossy transitório, telemetria assíncrona `/v2/report/{rid}`, cache de grants válidos (`exp`/20 min com invalidação imediata em 401/403), renovação proativa de sessão com margem de 30 min e teste de saúde focado diretamente no `api.jukebox.work`.
- **Alta qualidade 320 kbps (`q=high` no Monochrome + MP3 320 no Qobuz) e fallback inteligente antes do YouTube:**
  - Reativada a opção **Alta qualidade (320 kbps)** no seletor de download de faixas, álbuns e playlists (entregando MP3 320 kbps pelo Qobuz/Custom ou MP3 320 / AAC High via `api.jukebox.work/v2/play?q=high` no Monochrome).
  - Quando uma música pedida em FLAC não existe em lossless em nenhuma fonte, o motor agora tenta automaticamente **320 kbps / AAC High** antes de recorrer ao YouTube Music, com suporte completo a `.mp3`, `.m4a` e `.ogg` na deduplicação, finalização e reprodução offline Local-First.
- **Servidores Custom compatíveis com `qobuz-rest-api` (padrão self-hosted do SpotiFLAC / Mornye):**
  - Detecção automática de `/search?type=tracks` + `/download-url/{id}?quality=hi96|hi24|flac|mp3` com aproveitamento de `file_size`, além do campo opcional de chave `X-API-Key` nas configurações do Monochrome/Servidor próprio (e suporte inline `url|apiKey`), protegido contra exportação em backups sem criptografia e testado no verificador de servidores.

## 2.0.85
- **Player em tela cheia e LTPO/120 Hz mais estáveis (`AmbientBackdrop`):**
  - Removido `.preferredFrameRate(FrameRateCategory.Normal)` redundante sobre o relógio de 33 ms do fundo ambiente, eliminando a alternância contínua de votos de taxa de quadros (`-3.0` ↔ `NaN` ~60×/s) no `ViewRootImpl`/`SurfaceFlinger` enquanto o player ou as letras ficam abertos.
- **Fila de downloads e upgrade para FLAC mais precisos (`QobuzQueueUiModel`):**
  - O contador `"X pelo YouTube"` na barra de `"Baixando agora"` agora considera apenas fallbacks do lote atual (ignorando histórico antigo do WorkManager e faixas em upgrade/já promovidas para FLAC).
  - Falhas antigas no WorkManager deixam de aparecer em `failedCount`/`failedItems` assim que a faixa volta para a fila ou conclui com sucesso.
- **Logs de depuração muito mais úteis (`DebugSettings` / `LogcatLineParser`):**
  - Filtragem de ruído contínuo do framework Android/OEM (`setRequestedFrameRate`, `setFrameRateCategory`, `AidlBufferPool`, `CCodecConfig`, `ImeTracker`) na leitura do logcat (janela ampliada para 1500 linhas), impedindo que logs reais do app sejam expulsos do visualizador.
  - Filtros **Downloads** e **Provedores** atualizados para incluir `CommunityLossless`, `Monochrome`, `Flac*`, `Qobuz`, `AggregatorRateLimiter`, `WM-*`, `Unison` e `YouLyPlus`.
- **Higiene AGSL no cabeçalho da Conta (`AvatarBackdropGlow`):**
  - Proteção explícita `safeRes = max(resolution, float2(1.0))` antes das divisões e amostragens de textura no shader da tela de Conta.

## 2.0.84
- **Motor de downloads FLAC e YouTube muito mais rápido (com YouTube sempre como última opção):**
  - **Monochrome migrado para a API oficial atual (`api.jukebox.work`):** busca em `/catalog/search` com suporte aos novos IDs `x:...`, liberação de streams via `/v2/play/{trackId}?q=lossless&s=...` com rotação automática entre até 3 fontes (`failed={rid}`) e renovação automática de sessão em 401, eliminando os loops de redirecionamento `308`/`502` dos hosts aposentados (`monochrome.st`) e recuperando faixas que antes falhavam.
  - **Fim dos travamentos e gargalos de velocidade:** todas as chamadas HTTP do motor comunitário agora respeitam cancelamento imediato de coroutines (timeouts reduzidos para `6s/12s/15s`), adicionada política dedicada no `AggregatorRateLimiter` para Monochrome/Custom (removendo o limite oculto de 1 faixa a cada 8 segundos e circuit breaker de 30 min), aumento da concorrência dos downloads FLAC (3–4 faixas simultâneas, `FLAC_DOWNLOAD_THREADS = 10`, `WORK_MANAGER_CONCURRENCY = 6`), espaçamento reduzido no `QobuzRequestGate` (`150–300 ms`), início sem bloqueio pela fila de notificação e skip do `HEAD` extra quando o probe `206` já confirma o tamanho total.
  - **YouTube sempre como último recurso e mais ágil:** falhas transitórias das fontes lossless (`UNANSWERED`/`RETRY_LATER`) agora reagendam tentativas lossless antes de recorrer ao YouTube Music; no motor do YouTube, removida a repetição 6× da escada de 17 clientes e ajustados os timeouts de download (`12s/20s`).
- **Widget da tela inicial rápido e sincronizado com a música:**
  - Debounce reduzido de `750 ms` para `40 ms` (e atualização imediata `0 ms` ao tocar nos botões do widget), remoção do bloqueio de até `4 s` esperando capa com atualização em duas fases (título, artista, estado e barra vão primeiro; capa entra em paralelo com pré-aquecimento da faixa seguinte/anterior e extração de cor em memória em passo único), envio paralelo aos widgets Glance e reação instantânea ao `playWhenReady`.
  - Barra de progresso sincronizada a cada `3 s` (antes `15 s`) e sempre visível desde o início da faixa sem salto de layout.
- **Atualização direta pelo app restaurada:**
  - O Zero Player volta a baixar e instalar atualizações diretamente dentro do app via `PackageInstaller` (`AppUpdateInstaller`, `AppUpdateInstallReceiver`, `REQUEST_INSTALL_PACKAGES` e diálogo de progresso com cancelamento imediato da conexão), sem precisar abrir link externo no navegador.
- **Correções gerais nos logs:**
  - `YouTubeLyricsProvider` ignora IDs do Spotify/locais sem bater na API do YouTube; `LyricsHelper` coalesçe buscas por faixa independentemente de `duration == 0` inicial (eliminando chamadas duplicadas em sequência); `YtmSync` tolera vídeos removidos/privados na paginação completa de curtidas; `AvatarBackdropGlow` padronizado em AGSL puro (`float2`/`float3`/`float4`) para evitar erros de compilação no driver Adreno Vulkan.

## 2.0.83
- **Player em tela cheia — indicação clara de faixa baixada/offline:**
  - O botão de download na barra inferior do player (`PlayerBottomBar`) agora identifica em tempo real quando a música atual já está tocando offline ou já consta no catálogo baixado (FLAC, MP3 ou YouTube por ID), trocando para o ícone de offline com destaque na cor do tema e rótulo `"Baixada"` / `"Downloaded"`. O toque continua abrindo o menu para gerenciar, fazer upgrade para FLAC ou apagar o download.
- **Confiabilidade do monitoramento diário no CI:**
  - O `Daily Service Check` (`YouTubeServiceCheck`) agora diferencia bloqueios `LOGIN_REQUIRED` / anti-bot em IPs de datacenter do GitHub Actions de falhas reais dos clientes de fallback (`ANDROID_VR`, `ANDROID`, `IOS`), evitando alertas vermelhos falsos enquanto continua falhando imediatamente diante de quebras reais de reprodução.

## 2.0.82
- **Mais fluidez em 120 Hz e menor consumo de GPU/RAM:**
  - Sombra da barra de navegação flutuante migrada de `Paint.setShadowLayer`/`drawPath` por frame para sombra nativa acelerada por hardware (`Modifier.shadow`), eliminando alocações offscreen de `BlurMaskFilter` que causavam picos de `Slow issue draw commands` durante a rolagem.
  - Fator de escala do blur ao vivo (`HazeQualityFraction`) ajustado para `0.18x` em telas QHD+ (mesmo aspecto visual sob blur de 24 dp, com ~48% menos pixels/FBOs na GPU) e remoção de observadores redundantes em `PlayerSheetBackdrop`.
  - Limite explícito de buffer nativo no ExoPlayer (`16 MB` no deck principal e `8 MB` no crossfade), evitando picos desnecessários de `Native Heap` ao tocar FLAC Hi-Res 24-bit/192 kHz sem afetar a folga de reprodução.
- **Polimento visual no widget 4×2, na tela de Downloads e na barra inferior:**
  - **`PlaybackCommandWidget` (4×2):** capa ampliada dinamicamente para `78 dp` e título em até 2 linhas quando a altura do widget é ≥ 200 dp (como no grid 4×2 da One UI), eliminando o espaço vazio no meio do cartão.
  - **Tela de Downloads:** o chip de filtro `MP3` só aparece quando existem arquivos MP3 baixados (permitindo que `Todos`, `FLAC`, `Hi-Res 24-bit` e `YouTube` caibam inteiros sem corte); a barra de armazenamento agora mostra a proporção direta entre `FLAC` (dourado ZERO) e `YouTube`, alinhada à legenda logo abaixo.
  - **`DockScrim`:** gradiente inferior fechado em opacidade 100% atrás da barra de navegação, eliminando qualquer texto da lista vazando por baixo da doca.

## 2.0.81
- **Menos bloqueios e avisos do Google Play Protect:**
  - Removida completamente a permissão `REQUEST_INSTALL_PACKAGES` e todo o código interno de instalação de APK (`AppUpdateInstaller`, `AppUpdateInstallReceiver` e o resquício de `ACTION_MANAGE_UNKNOWN_APP_SOURCES` no onboarding). Agora o botão de atualização abre o link oficial do GitHub Releases no navegador ou gerenciador externo (como o Obtainium), eliminando a principal heurística de “dropper” do Play Protect.
  - Segurança de rede endurecida (`network_security_config.xml`): HTTPS obrigatório globalmente em toda a rede (`cleartextTrafficPermitted="false"`), mantendo HTTP liberado apenas em loopback local (`localhost` e `127.0.0.1`) e zerando o aviso de segurança `InsecureBaseConfiguration`.
  - Tela de verificação do Monochrome (`MonochromeWebCheckActivity`) migrada do tema translúcido oculto dos recentes para o tema opaco padrão do app (`Theme.ArchiveTune`), com fundo escuro sólido e barras de sistema legíveis.
- **Todos os 8 widgets redesenhados na identidade visual ZERO:**
  - `MusicWidget`, `NowPlayingCardWidget`, `PlaybackDeckWidget`, `PlaybackCommandWidget`, `PlaybackCapsuleWidget`, `AlbumArtWidget`, `PlaybackSpotlightWidget` e `ListeningInsightsWidget` agora usam diretamente a paleta grafite/obsidiana e dourado ZERO (`ZeroPalette`), moldura com borda fina de 1 dp, raios padronizados (`ZeroRadius`) e tingimento sutil da capa com contraste garantido.
  - Botão Play/Pause alinhado ao player e ao Modo Carro (creme quente ao tocar e círculo grafite ao pausar), barra de progresso fina (4 dp) em dourado ZERO e **selo real de qualidade de áudio** (`FLAC 24-bit` em dourado, `FLAC 16-bit`, `Opus`, `AAC`) sincronizado ao vivo pelo `MusicService`.

## 2.0.80
- **Abertura muito mais rápida e sem engasgos na thread principal:**
  - Pré-carregamento paralelo em segundo plano do banco de dados, decodificador FLAC (FFmpeg), filtro DJ nativo (`yuma_analysis`) e preferências iniciais — eliminando 100% dos bloqueios de disco do app na abertura e reduzindo a criação do player de 292 ms para 33 ms no teste real.
  - Remoção de verificação redundante de cache em disco na thread principal durante o pré-carregamento de faixas (`StreamPrefetcher`).
  - Consolidação de 15 coletores independentes de preferências na raiz da interface em um único fluxo reativo.
- **Fim da tempestade de GC em bibliotecas grandes e menor uso de memória:**
  - A auditoria de consistência offline (`OfflineConsistencyAuditor`) agora usa índice por assinatura em O(N + M) no lugar do loop aninhado O(N × M), acabando com rajadas de até 16 GCs seguidos (~750 MB alocados em 13 s) ao voltar para o app.
  - Reciclagem imediata do bitmap temporário ao salvar miniaturas de capas embutidas, liberação mais rápida do WebView do BotGuard (45 s) e telemetria de desempenho executada apenas sob demanda nas builds de lançamento.
- **Áudio, animações 120 Hz e widgets corrigidos:**
  - **Audio Offload corrigido no Media3 1.10.1:** substituída a reflection antiga que falhava silenciosamente pela API oficial `TrackSelectionParameters.AudioOffloadPreferences`.
  - **Animações mais fluidas em 120 Hz / LTPO:** camada `CoverMorphLayer` sem decodificação duplicada quando recolhida e com forma cacheada sem salto de medição no 1º frame, votação estável de taxa de atualização em `HighFrameRateWhile` / `AmbientBackdrop`, e gesto de arrastar faixa (`SwipeToSongBox`) sem autoboxing nem relayout por frame.
  - **Widgets Glance e estabilidade:** chamada correta a `super.onUpdate` nos receivers de reprodução, proteção contra consultas SAF sem permissão persistida, redução dos ícones vetoriais de `1024dp` para `24dp`/`108dp`, correção de strings de formatação (`100%`) e 73 avisos de Android Lint eliminados.

## 2.0.79
- **YouTube Music (reprodução e downloads) restaurado:**
  - Atualizados os clientes de fallback do YouTube (`ANDROID 20.10.38`, `ANDROID_VR 1.65.10`, `IOS 20.10.4` e `IPADOS 20.10.3`) que tinham parado de entregar áudio direto após mudanças do YouTube (SABR/bloqueios), com limite de recuperação ampliado para 5 tentativas em caso de 403.
  - Verificação antibot do YouTube não é mais confundida com "sessão expirada" nem dispara pedido falso de login; eliminadas tentativas duplicadas no `VISIONOS` e envios de login após reset de contexto.
  - Trocas de proxy nas configurações passam a valer na hora para reprodução, downloads e capas (sem precisar reiniciar o app).
- **Downloads em FLAC (Qobuz e Monochrome):**
  - **Pausar e retomar fila de verdade:** os arquivos temporários `.part` agora usam nome fixo por música em vez do ID aleatório do WorkManager, retomando do ponto onde parou sem recomeçar do zero nem deixar sobras no disco.
  - **Matching no Monochrome corrigido:** a busca não desperdiça mais a primeira tentativa pesquisando ISRC (que o servidor não indexa) e testa até 3 variações de artista/título; adicionada proteção contra trava de 90 s quando a verificação do Monochrome é disparada em segundo plano.
  - Respeito ao formato explicitamente pedido (`formatId`), reconhecimento do login Qobuz por e-mail/senha no download de playlists do Spotify, alinhamento do padrão `EnableLosslessKey`, e fallback YouTube → FLAC agora também cobre a fonte comunitária preservando o ISRC.
- **Capas, Spotify e Letras:**
  - **Embutimento de capas em FLAC mais confiável:** fallback automático `maxresdefault` → `hqdefault`, tentativa da capa da música caso a do provedor falhe, redimensionamento de URLs `=s…`, conversão de capas WebP para JPEG e envio de `User-Agent` padrão.
  - Carregamento de capas no Coil ligado ao `SharedHttpClient` (respeitando DoH e Proxy) e correção do recorte inteligente (`smartCrop`) em thumbnails do Google CDN.
  - Atualizados 13 hashes GraphQL do Spotify para o bundle atual do Web Player e removido o espelho fora do ar `lyricsplus.prjktla.workers.dev` no YouLyPlus.

## 2.0.78
- **Modo Carro com visual novo:**
  - Mesmas cores e botões do player, em pé, deitado e na tela de playlists. Todas as funções continuam.
  - Os botões de baixo agora têm nome: Voz, Playlists, Aleatório e EQ.
  - Aparecem o formato real do áudio, o tempo tocado e a duração da música.
  - A dica dos gestos some da capa depois de alguns segundos.
- **Capas:** músicas em Opus que apareciam com a logo do Zero Player agora mostram a capa. As que já estavam no aparelho se corrigem sozinhas ao abrir o app.
- **Downloads em FLAC:**
  - Quando a fonte só oferece AAC, o app procura a música em outra fonte. O arquivo só é aceito se for FLAC de verdade.
  - Quando um link é recusado, o app pede um link novo em vez de desistir.
  - Remixes com o nome escrito de outro jeito passam a ser encontrados.
- **Reprodução:** a música escolhida continua tocando quando o YouTube não envia a fila.

## 2.0.77
- **Downloads:**
  - **A fila não fica mais presa:** depois de "Forçar parada" ou de o Android fechar o app, os downloads do YouTube Music que ficavam em "Na fila" voltam a andar quando você abre o app.
  - **Tamanho estimado mais próximo do real:** o cálculo usa a duração das músicas. Com 10 ou mais FLACs no aparelho, usa também a média dos seus arquivos.
  - **Só o que foi baixado conta como baixado:** abrir "Mais opções" não marca mais como baixadas as músicas que estavam apenas no cache.
  - **Aviso sem repetição:** "músicas na fila de download" aparece uma vez por pedido, e não a cada vez que você volta à playlist.
  - **Playlist concluída:** depois de reabrir o app, o painel mostra as músicas já baixadas como prontas, em vez de "Na fila".
- **Música sem internet:** o player avisa "Sem conexão de rede" em poucos segundos e começa a tocar sozinho quando a rede volta. Antes, ficava em "Carregando…" e podia pedir login sem motivo.
- **Sem conta do YouTube Music:** "Adicionar à biblioteca" funciona e guarda a música na biblioteca do aparelho. Antes, dava erro.
- **Textos corrigidos:**
  - "Limpar todos os downloads" agora é "Limpar downloads do YouTube Music", que é o que o botão faz. Os arquivos em FLAC e MP3 ficam.
  - As telas do Spotify e a transferência de playlists mostram os erros em português.
  - Avisos de FLAC falam da fonte de FLAC, e não só do Qobuz, porque o Monochrome também é usado.
- **Visual:** "Remover download" aparece em vermelho em todos os menus. Em Configurações, "Privacidade" e "Configurações experimentais" têm o mesmo nome das páginas que abrem.

## 2.0.76
- **Correções:**
  - **Buscar não troca mais de lugar:** gêneros e músicas sugeridas ficam parados na tela. A lista nova aparece na próxima abertura do app.
  - **Voltar no player:** em Baixar e no Timer, o botão Voltar fecha o painel em vez de abrir o menu geral.
  - **Verificação de atualizações:** a tela consulta sempre a versão mais nova. Antes, podia dizer que o app estava atualizado por até 6 horas depois de um lançamento.
  - **Qualidade real:** músicas do YouTube Music que apareciam com um número exagerado, como "AAC 640", mostram o valor certo. Vale para o que for tocado ou baixado a partir desta versão.
  - **Tela Conta:** mostra que as playlists do Spotify estão carregando, em vez de dizer que não encontrou nenhuma.
- **Visual alinhado:**
  - Histórico, Lançamentos, Conta, Armazenamento, Configurações, Sobre e os cabeçalhos dos menus seguem as mesmas margens.
  - Os botões do topo e os "Mais opções" das listas ficam na mesma coluna.
  - "Remover download" usa a lixeira em todos os menus, e todos os interruptores têm o mesmo desenho.
  - As descrições longas dos ajustes aparecem inteiras.

## 2.0.75
- **App mais rápido:**
  - **Abertura mais curta:** a tela inicial é montada antes de a animação começar e já aparece com a foto da conta.
  - **Páginas abrem na hora:** artistas, playlists online e páginas do Spotify que você já visitou aparecem com a última versão salva e se atualizam sozinhas.
  - **Início do Spotify estável:** as seções não trocam mais de lugar enquanto você olha a tela.
  - **Menos consultas à internet:** ao abrir uma playlist, o app busca as reproduções só das músicas que estão na tela, e não da lista inteira.
  - **Arquivo de ajustes enxuto:** cópias de páginas saíram do arquivo que o app lê ao abrir. Seus logins e ajustes não mudam.
- **Capas:**
  - As capas dos arquivos baixados aparecem mais rápido nas listas.
  - Ao abrir um artista ou álbum, a capa pequena já carregada aparece até a grande chegar.
- **Animações:**
  - Ao trocar de aba, uma tela sai antes de a outra entrar, sem textos sobrepostos.
  - Os ícones da barra passam do contorno para o preenchido com um movimento curto.
  - Os blocos de carregamento ficaram discretos e não piscam mais em branco.
- **Visual:**
  - Mais de 120 ícones redesenhados em um só estilo.
  - As listas somem suavemente atrás da barra e do mini-player.
  - O topo do Histórico ficou mais compacto.

## 2.0.74
- **Visual novo em todas as telas:** fundo preto, superfícies em grafite e dourado só para o que está tocando, o que está selecionado, a ação principal e o áudio sem perdas. Uma única fonte no app inteiro e ícones mais simples.
  - **Barra com quatro abas:** Início, Buscar, Biblioteca e Downloads, com mini-player novo.
  - **Início:** YouTube Music e Spotify na mesma tela, com troca no topo e atalhos para o que você ouviu há pouco.
  - **Buscar:** uma busca só para a sua biblioteca, o YouTube Music e o Spotify. Se uma fonte falha, as outras continuam aparecendo.
  - **Player:** mostra o formato real do áudio que está tocando. Com o celular deitado ou em tablet, a capa fica de um lado e os controles do outro; a fila e as letras abrem no lugar da capa.
  - **Fila e letras:** fila com total de músicas e tempo, e confirmação antes de limpar. Letras em tela limpa, com todos os controles.
  - **Álbum, playlist e artista:** páginas refeitas. Álbuns e playlists usam o mesmo cabeçalho, com as ações no mesmo lugar.
- **Downloads e fontes de FLAC mais claros:**
  - **Escolha de formato sempre visível:** FLAC e YouTube Music (Opus/AAC) aparecem juntos, com o tamanho estimado. Sem fonte de FLAC, o app explica o que falta e abre a tela certa.
  - **Central de serviços:** um cartão para cada serviço (YouTube Music, Spotify, Qobuz e Monochrome), com o estado real e o próximo passo. O Monochrome vem ligado de fábrica.
  - **Tela de Downloads:** espaço usado, espaço livre e filtros por formato, inclusive Hi-Res 24-bit.
- **Proteção contra perda de músicas, playlists e downloads:**
  - A sincronização do YouTube Music e do Spotify não apaga mais playlists, curtidas ou músicas quando a lista chega incompleta.
  - Músicas locais não somem mais da biblioteca quando o app fica sem permissão ou o cartão SD está fora.
  - Ao baixar uma versão melhor em FLAC, a cópia antiga só é apagada quando é a mesma gravação. Antes, a versão de estúdio podia apagar a ao vivo.
  - A marca de "baixado" e a pasta escolhida não se perdem mais quando a pasta fica indisponível por um momento.
- **Outras correções:**
  - Depois de apagar um FLAC, o menu não diz mais que ele continua baixado.
  - Telas abertas pelo menu do player não ficam mais escondidas atrás dele.
  - O ícone da conta voltou a aparecer no tema claro.
  - Tocar uma playlist ou álbum do Spotify pelo Início coloca todas as faixas na fila, e não só as 100 primeiras.

## 2.0.73
- **Áudio Hi-Res, Crossmix DJ, Espacial e DAC USB mais sólidos:**
  - **Crossmix DJ com Bass-Swap real e thread-safe:** corrigida a falha que impedia o filtro Butterworth 4ª ordem (24 dB/oct) de ativar durante transições DJ, eliminada corrida de alocação dos buffers DSP na thread de áudio e canceladas corretamente as tarefas de análise/letra ao trocar de faixa.
  - **Áudio Espacial e motor nativo C++ blindados:** troca dinâmica de canais surround (ex.: 5.1 → 4.0) sem crash, correção do efeito de sombra acústica (ILD) no modo Speakers, proteção contra leituras fora dos limites em `FindMixOutTime` / `SampleEnvelope` / `dj_filter`, e desconexão imediata do DAC USB sem travar por 1 segundo.
  - **Decodificação 24/32-bit correta no `PcmSampler`:** suporte explícito a PCM 16-bit, 24-bit packed, 32-bit e float com validação de taxa/canais/duração contra OOM no scanner de biblioteca.
- **Estabilidade de reprodução, banco de dados e sincronização:**
  - **Banco de dados protegido contra perda de dados:** reparo de schema do Room agora reconstrói tabelas sem corromper chaves estrangeiras das tabelas filhas, e a atualização de álbuns não apaga mais artistas em cascata na biblioteca.
  - **Sync YouTube Music e Spotify mais confiáveis:** arquivos locais preservados durante a sincronização em segundo plano, proteção contra `JsonNull` e cabeçalhos JSON corretos nas chamadas do Spotify, e cooldown do Spotify aplicado apenas após sincronização bem-sucedida.
  - **Recuperação de erros de stream e prefetch sem interferência:** revalidação da faixa ativa após recuperação de cache, espera segura pela limpeza de arquivos locais ausentes, remoção de prioridade global na pool `Dispatchers.IO` e isolamento de cancelamentos entre prefetch e reprodução ativa.
- **Atualizações, Backup, Login, Modo Carro e IA:**
  - **Verificador automático de atualizações restaurado:** eliminado o loop infinito que impedia a checagem automática de novas versões na inicialização; instalação de APK movida para fora da Main Thread e suporte completo ao link de download do canal Canary.
  - **Backup/M3U, Login e Monochrome:** snapshot SQLite consistente após `checkpoint()`, toasts na Main Thread, suporte a BOM UTF-8 em M3U, cancelamento de login do YouTube sem corromper `VisitorData`, e preservação da verificação WebView do Monochrome ao girar a tela.
  - **Modo Carro e IA:** limite de erros com backoff exponencial no wake-word (sem empilhamento de `SpeechRecognizer`), timeout seguro no `CarConnectionReceiver`, proteção contra respostas HTML/proxy no serviço de IA e limite de metadados em arquivos FLAC malformados.

## 2.0.72
- **Letras padronizadas em palavra por palavra e texto puro mais claro:**
  - **Prioridade real a palavra por palavra:** o `LyricsHelper` não interrompe mais cedo quando o provedor #1 devolve apenas frase inteira, consultando também o `Unison` na janela curta para preferir sincronização palavra por palavra sempre que disponível.
  - **Upgrade automático das faixas baixadas:** músicas com letra salva apenas por frase inteira (inclusive downloads FLAC antigos vindos do LrcLib) agora tentam upgrade automático em segundo plano (1× por faixa) para palavra por palavra, preservando edições manuais e mantendo a letra atual se não houver versão melhor.
  - **Novos downloads FLAC já com palavra por palavra:** o `FlacLyricsSidecar` tenta `YouLyPlus` e `Unison` antes do `LrcLib`, salvando a letra palavra por palavra no Room e gravando `.lrc` limpo ao lado do arquivo.
  - **Fim do efeito "texto todo selecionado/lido":** letras sem sincronização agora exibem o aviso discreto *"Letra sem sincronização"* no topo e usam opacidade suavizada para se distinguir das linhas ativas/lidas.
- **Correções de GPU Vulkan, RAM nativa, `StrictMode` e Downloads (Android 17 / Galaxy S25+):**
  - **Shaders AGSL & Blur Vulkan:** uniforms de cor corrigidos para `half4` canônico em `AmbientBackdrop` e `AvatarBackdropGlow` (que também passa a usar `repeatOnLifecycle(RESUMED)` + `delay(33ms)` economizando bateria em telas LTPO), além de quantização em degraus de 2 px no blur de letras (`LyricsBlurEffectCache`, máximo 16 pipelines GPU).
  - **Limpeza de RAM nativa em `onTrimMemory`:** liberação automática de `BlurEffectCache` (agora limitado a 24 entradas) e `LyricsBlurEffectCache` quando o app entra em segundo plano ou sob pressão de memória.
  - **Zero `StrictMode` DiskRead na troca de faixa e no boot:** `registerCacheListenersForMediaItem` movido para `Dispatchers.IO`, `QueuePersistenceStore` com `filesDir` preguiçoso fora da Main Thread e `PerformanceTelemetry` lendo taxa de atualização pelo `display` da `Activity`.
  - **`Limpar órfãos` até 6× mais rápido + polimento visual:** verificação paralela limitada (8 workers) dos cabeçalhos FLAC em `OfflineConsistencyAuditor`, correção do literal `100%` no Snackbar e botão *"Tentar baixar X faixas fallback em FLAC"* sem truncamento.

## 2.0.71
- **Reprodução offline instantânea (0 ms de rede):**
  - Faixas explicitamente baixadas no cache offline do YouTube Music (incluindo faixas de fallback) agora tocam direto do disco mesmo com a fonte principal configurada em FLAC, sem aguardar tentativas online no Qobuz/Monochrome/Comunidade.
  - Pré-aquecimento imediato do `LocalAudioIndex` ao tocar pela tela de Downloads, dispensa da varredura síncrona de pasta para arquivos FLAC 24-bit+ e leitura de ReplayGain apenas quando a normalização de volume está ativada.
- **Tela de Downloads mais clara e responsiva:**
  - Cabeçalho reorganizado com **Limpar órfãos** ao lado do total de músicas e breakdown completo em largura total (`FLAC: N (tamanho) · YouTube: N (tamanho)`), sem truncar e deixando claro o total de cada fonte.
  - Botão **Limpar órfãos** agora exibe indicador de progresso (*"Verificando…"*), evita reiniciar em toques repetidos e informa claramente o resultado ao terminar.

## 2.0.70
- **Motor de downloads (FLAC + YouTube Music) mais rápido, seguro e inteligente:**
  - **Letras em paralelo fora do disco:** a busca ao LrcLib agora roda em paralelo ao download do áudio (sem travar `diskWriteSemaphore` nem fazer requisição duplicada para faixas sem letra).
  - **Cancelamento instantâneo e menos bloqueios CDN:** cancelamento imediato do socket OkHttp ao interromper downloads, remoção do header `Referer` do YouTube nas requisições FLAC, preservação de `.part` em interrupções temporárias de rede e separação de erros pós-salvamento para evitar fallback desnecessário.
  - **Paridade de restrições no YouTube Music:** "Baixar só no Wi-Fi" e "Baixar só carregando" agora valem também para o `DownloadManager` do ExoPlayer, com aviso visível na tela de Downloads quando a fila aguarda Wi-Fi ou carregador.
  - **Notificações clicáveis e sem duplicação:** tocar em qualquer notificação de progresso, resumo ou erro abre diretamente a tela de Downloads; resumo consolidado de lote com ação "Tentar falhas".
  - **Lotes grandes (100–500 faixas) e cache do YouTube (A7):** coalescing de atualizações do catálogo/índice local, consultas `WorkQuery` filtradas por estado, propagação de erros HTTP terminais (`401`/`403`/`404`/`410`) e invalidação seletiva do cache de stream do YouTube apenas para a faixa afetada.
- **Fluidez 120 Hz / LTPO, transições e gestos:**
  - **`CoverMorphLayer` sem queda de FPS:** medição estável com animação 100% em `graphicsLayer` e cache de gradientes (`drawWithCache`), eliminando realocação de textura `Offscreen` a cada quadro.
  - **Transições e gestos 1:1:** sincronização entre `ContainerTransform` e `NavigationTransitions` (com cache limitado e `Path` reutilizado), serialização de animações do player com `MutatorMutex`, arrasto 1:1 com `VelocityTracker` no mini-player e no Modo Carro, e respeito completo a "Remover animações" do sistema (incluindo `SplashOverlay` e saída de letras no modo imersivo).
  - **Economia de bateria em telas LTPO:** `AmbientBackdrop`, `PlayingIndicator`, `HeroCarousel` e animações da seekbar agora pausam de verdade quando pausados, invisíveis ou fora de `RESUMED`.
- **Qualidade de vida (QoL), Áudio, Backup, Conta e Modo Carro:**
  - **Tela de Downloads evoluída:** fila FLAC expansível com progresso/velocidade/ETA, Pausar/Retomar fila (preservando `.part`) e cancelar faixa individual; ações individuais em falhas (*Tentar novamente*, *Baixar pelo YouTube Music* em 1 toque e *Dispensar*); menu `⋮` completo nas faixas FLAC (incluindo detalhes técnicos e compartilhar); resumo de espaço **FLAC vs YouTube** + *Limpar órfãos*.
  - **Player e Áudio:** pill flutuante de tempo + háptica ao arrastar a seekbar, retorno imediato ao **Pure Audio 24-bit** ao desligar efeitos preservando a posição da música, e fade gradual do **Sleep Timer** no modo **USB Exclusivo** via ganho PCM (mantendo caminho 100% bit-clean fora do fade).
  - **Backup (O1), Login e Modo Carro (Android 17):** opção "Conta" no backup exibida apenas quando há dados reais de conta, rollback atômico de sessão em caso de falha parcial no login, e notificação interativa de fallback no Modo Carro caso o Android 17 bloqueie autoplay silencioso em segundo plano.
- **Acessibilidade (TalkBack), i18n e Higiene Técnica:**
  - Descrições localizadas em todos os botões de ícone pendentes, alvos mínimos de toque de `48.dp`, extração de strings PT-BR hardcoded para `strings.xml` (EN/PT-BR), modularização do `FlacDownloadWorker`, atualização do `baseline-prof.txt`, +22 novos testes automatizados e redução de 162 para 2 erros no Android Lint.

## 2.0.69
- **Downloads em FLAC mais confiáveis:**
  - Um download retomado só continua se for o mesmo arquivo, da mesma fonte e na mesma qualidade. Antes, podia juntar pedaços de dois arquivos e gerar um FLAC corrompido.
  - Servidor fora do ar, lento ou com limite de pedidos não é mais tratado como "a música não existe em FLAC". O app espera e tenta de novo, em vez de cair direto para o YouTube e marcar a faixa como indisponível por 7 dias.
  - Interrupções do Android não contam mais como falha, então não rebaixam a qualidade para 16 bits nem trocam a fonte sem motivo.
  - Com o armazenamento cheio, o download para com um aviso próprio, em vez de baixar tudo várias vezes.
  - O arquivo só recebe o nome final quando está completo, e uma troca interrompida devolve o arquivo antigo.
- **Playlists:** "Tentar de novo" mantém ISRC, número da faixa e opções originais. Cancelar para a fila inteira, e a playlist só aparece como baixada quando os arquivos existem.
- **Login do YouTube:** abrir a tela de login e sair sem entrar não deixa mais a Home, o Explorar e a fila automática com erro 401. Quem já estava com o problema volta ao normal ao atualizar. O botão de entrar de novo, no erro do player, abre a tela certa.
- **Backup e privacidade:** o backup "sem conta" não leva mais credenciais (token do Qobuz, App Secret, e-mail e sessão do Monochrome). Um backup danificado ou de versão mais nova é recusado sem tocar nos seus dados. A troca direta de aparelho não copia mais os ajustes nem os logins do app.
- **Selos de áudio verdadeiros:** "bit-perfect" só aparece se o app não alterou o som, a taxa de saída só é informada quando é conhecida, e um MP3 offline mostra a taxa real em vez de sempre 320 kbps.
- **Fluidez:** corrigido um acúmulo no cache de shaders do Android que fazia o sistema copiar 2 MB a cada quadro por alguns segundos.
- **Acessibilidade:** 51 botões de ícone agora são lidos pelo TalkBack.
- **Estabilidade:** a queda da página de verificação do Monochrome fecha só aquela tela, e não o app com a música.

## 2.0.68
- **Modo Carro — apenas música na busca por voz (fim de podcasts, comentários e outros idiomas):**
  - Novo `CarVoiceMusicFilter` integrado ao `MediaLibrarySearchController`: restringe o `searchSummary` às prateleiras musicais (descartando *"Episódios"*, *"Podcasts"* e *"Vídeos"*) e bloqueia episódios com data no campo de artista, podcasts em alfabetos não-latinos (árabe, hindi/devanagari, cirílico, CJK) em buscas latinas, programas de *"história da música"*/comentários/entrevistas/reações, compilações de fãs e edições `slowed + reverb` não solicitadas.
  - Reconhecimento aprimorado das **músicas e playlists já baixadas**: limpeza de sufixos (`Official Video`, `Remastered`, `HD`) ao cruzar resultados do YouTube com sua biblioteca local/FLAC, limiar ajustado para priorizar downloads offline sem gastar internet, e detecção automática de playlists salvas mesmo quando ditas sem a palavra *"playlist"* (ex.: `"Sentra, tocar Tudão"`).
- **Modo Carro — streaming econômico do YouTube + fim dos engasgos:**
  - **Streaming leve no Modo Carro (ativo por padrão em `Configurações → Modo Carro`):** músicas já baixadas continuam tocando **100% offline em FLAC/local**, enquanto faixas online pulam a resolução FLAC (eliminando esperas de 7–8s e alto consumo de dados) e tocam direto no streaming leve do YouTube (~128 kbps), sem pré-download agressivo em rede móvel.
  - **Fim da tempestade de letras e micro-engasgos no Modo Carro:** pausados o `LyricsPreloadManager` e a busca automática de letras enquanto o Modo Carro está aberto (além de retorno imediato no `LyricsHelper` quando o provedor primário já devolve letra sincronizada), janelas mais longas no `CarVoiceWakeListener` para reduzir reinícios no Bluetooth, coleta preguiçosa da gaveta de playlists e debounce ampliado (`750 ms`) nos widgets Glance.

## 2.0.67
- **Modo Carro — ativação por voz `"Sentra"` + Google Voz e gestos corrigidos:**
  - **Palavra de ativação `"Sentra"` funcionando de verdade:** restaurado o `CarVoiceWakeListener` com permissão `RECORD_AUDIO` e `<queries>` de `RecognitionService`/`RECOGNIZE_SPEECH` (essenciais no Android 11–17 / Galaxy S25+), usando reconhecedor on-device (SODA) quando disponível com fallback automático para o padrão do sistema e pausa limpa do microfone antes de abrir o Google Voz.
  - **Fluxo duplo inteligente:** falar **`"Sentra"`** (sozinho) vibra e abre o **Google Voz** imediatamente para dizer a música ou playlist; falar direto **`"Sentra, tocar <música>"`** ou **`"Sentra, tocar playlist <nome>"`** (inclusive `"minha playlist ..."`, `"curtidas"`/`"favoritas"` ou mesmo com música de fundo antes de `"Sentra"`) executa e toca na hora.
  - **Gestos corrigidos no Modo Carro:** unificado o gesto da capa gigante (toque = Google Voz, deslizar horizontal com feedback visual = próxima/anterior sem conflito de toque, segurar = curtir) + deslize na área do título/artista; e o aceno sem toque (`CarProximityVoiceTrigger`) agora combina sensor de proximidade IR/ToF + detector de sombra no sensor de luz ambiente (`TYPE_LIGHT`), funcionando também em aparelhos com proximidade virtual (como Samsung Galaxy S21–S25+).
- **Limpeza de conexões quebradas, desempenho de letras/bateria e remoção de recursos sem utilidade:**
  - **Streaming limpo (FLAC + YouTube):** removida a opção quebrada de streaming/download MP3 320 kbps e 6 servidores comunitários mortos (`Jumo`, `Qobuz-DL`, `Instable`, `Monokenny`, `TrypT`, `Squid`), mantendo FLAC via Qobuz/Comunidade e YouTube Music como fallback, com cache negativo de 3 min para evitar tempestades de tentativas e tratamento correto de respostas HTTP 200 não-FLAC.
  - **Fim de loops de rede e dreno de bateria em 120 Hz:** pausado o relógio de letras em 120 FPS quando pausado/sem letra, adicionado cooldown de 10 min no `VISIONOS` após falha, priorizado provedor primário em `LyricsHelper` com circuit-breaker HTTP 400 em legendas do YouTube e validação de IDs + cooldown no `Unison`.
  - **App muito mais enxuto e leve:** removida a sincronização LAN com PC no app Android, além de recursos sem uso real e código morto — **Melhor parte (ícone de raio ⚡)**, **Despertador musical**, **Karaokê DSP + bibliotecas nativas LiteRT/OpenCL**, **SponsorBlock**, **Filtro de conteúdo IA**, **Recap/Estatísticas**, **IntegrationScreen**, **Downloader externo**, **ThemeCreator**, **IconScreen**, **SpeedDial**, 24 chaves de preferência e mais de 1.100 strings/plurals órfãs (preservando Modo Carro, AudioLab, FLAC/Qobuz/Comunidade, Spotify, YouTube Music e IA Gemini/OpenRouter).

## 2.0.66
- **Correção definitiva do fechamento sozinho (`Player is accessed on the wrong thread`):**
  - `StreamPrefetcher.prefetchAround()` agora retorna à thread principal (`Dispatchers.Main.immediate`) antes de consultar `delegate.isPlaying` e acionar `prefetchMedia()` após resolver placeholders do Spotify em `Dispatchers.IO`, além de cancelar corretamente a resolução pendente ao pular faixas.
  - Proteção em profundidade contra acessos ao `ExoPlayer` fora da main thread em `MusicService` (`isPlayerPlayingThreadSafe`, `setActualPlaybackSource`) e `CrossfadeTrackAnalysisProbe` (`kickOffTrackAnalysis`).
- **Estabilidade do streaming 320 kbps / FLAC via Qobuz e Comunidade (YouTube só no fallback final):**
  - **Zero corrupção de cache na troca FLAC ↔ MP3 320 kbps:** `buildResolvedFlacDataSpec` e `StreamPrefetcher` agora purgam automaticamente os bytes antigos do `playerCache` e do `contentLengthCache` quando o codec da faixa muda entre lossless e lossy.
  - **Prioridade real da fonte primária:** o cache em memória do YouTube não intercepta mais faixas quando o streaming Qobuz/Comunidade está ativo (só é reaproveitado no fallback final se a faixa não existir no catálogo).
  - **Lookahead Spotify + codecs lossy completos:** `SpotifyPlaceholderLookahead` pré-aquece direto pelo Qobuz/Comunidade sem disparar buscas antecipadas no YouTube Music, e streams 320 kbps em `m4a`/`aac`/`ogg` de servidores Relay customizados recebem MIME, bitrate e selo ao vivo corretos (`MP3 320`, `AAC 320`, `OGG 320`).
- **Polimento geral:** corrigido vazamento de `MediaController` no `ServiceSessionHolder`, incluídos `MIME_TYPE`/`DISPLAY_NAME` na consulta única de `QobuzDownloadLibrary` (evitando ocultar arquivos locais sem `FormatEntity`) e silenciados os avisos do SLF4J no boot.

## 2.0.65
- **Downloads / Pasta Offline com abertura instantânea (fim da lentidão em todo acesso):**
  - `QobuzDownloadLibrary` reescrita com consulta única em lote no MediaStore, cache persistente de cabeçalho FLAC por `(uri|tamanho|mtime)`, escrita em lote assíncrono de `FormatEntity` fora do `mapLatest` (eliminando reinícios em loop) e `SharedFlow` quente (`replay = 1`) para reabertura instantânea.
  - `DownloadedTracks` agora respeita intervalo mínimo na reconciliação (sem limpar o cache a cada abertura de tela), troca `DocumentFile.listFiles()` por cursor direto via `DocumentsContract`, `OfflineConsistencyAuditor` valida IDs em lote O(1) e `DownloadRepository` remove o atraso inicial de 350 ms.
- **Arquivos locais rápidos + contagem alinhada com Downloads:**
  - `LocalSongScanner` agora faz varredura **incremental** (pula I/O de disco, cabeçalho, capa, letras e gravações no Room para faixas inalteradas) e lê `STREAMINFO`, letras e capa FLAC em passagem única Kotlin puro (`FlacMetadataWriter.readScanMetadata`) sem `MediaMetadataRetriever`; `LocalSongsViewModel` evita varredura automática no frame 0 e move filtro/ordenação (`Collator`) para `Dispatchers.Default`.
  - Contagem unificada entre **Downloads** e **Arquivos locais**: suporte a todos os formatos locais (`flac`, `mp3`, `m4a`, `aac`, `opus`, `ogg`, `wav`, `alac`), inclusão de faixas com duração ainda `0` no MediaStore (recuperada do cabeçalho FLAC), alinhamento de todas as pastas de download (excluindo `_Revisar (Zero Player)`) e correção em `withoutQobuzCopies()` para evitar contagem duplicada de cópias YouTube + FLAC.
- **Streaming em MP3 320 kbps pelas contas da Comunidade / Qobuz (YouTube como fallback final):**
  - Nova opção **MP3 320 kbps** exclusiva para **qualidade de streaming** em *Configurações → Player e áudio → Qualidade e fontes de áudio* (mantendo downloads FLAC sempre lossless e o download YouTube Opus/AAC intacto).
  - Roteamento automático para os servidores comunitários com 320 kbps nativo (`Jumo`, `Qobuz-DL`, `Instable`, `Monokenny`, `TrypT`, `Squid`, `Relay/Custom` e `Qobuz Direto`), pulando o Monochrome (exclusivo FLAC), com timeouts rápidos e cooldown imediato de espelhos fora do ar.
  - Faixas do Spotify resolvem diretamente via metadados/ISRC no Qobuz/Comunidade (com pré-carregamento direto no `StreamPrefetcher`) deixando o **YouTube Music estritamente como fallback final**, com cache validado por codec e selo ao vivo **`MP3 320`**.
- **Polimento geral:** eliminação de 4 instâncias soltas de `OkHttpClient` (unificadas no `SharedHttpClient`) e avaliação das Playlists Inteligentes movida para `Dispatchers.Default`.

## 2.0.64
- **Fim definitivo de downloads FLAC repetidos em playlists já baixadas:**
  - **Qualidade real lida do cabeçalho FLAC (`STREAMINFO`) + `Manter FLAC 16-bit` ligado por padrão:** `FlacDownloadWorker` agora grava a profundidade/taxa reais do `.flac` baixado em `ExistingDownloadLookup` (incluindo servidores comunitários/Monochrome que não informam `bitsPerSample` na API) e nunca sobrescreve um FLAC íntegro às cegas quando o servidor não declara resolução superior.
  - **Deduplicação completa por identidade da faixa, índice Local-First e mixes:** corrigida a regex de `"remix"` em `LibraryCheck` (para que `- Main Mix`, `- Original Club Mix` e `- Extended Mix` casem com `(Main Mix)` / `(Original Club Mix)`), `FlacDownloader.hasHealthyLocalFile` consulta `InFlightDownloads` e `LocalAudioIndex` em O(1), `DownloadedTracks` aceita variações de edição Deluxe e tolerância de 8s, e `SpotifyPlaylistDownload` deduplica por identidade normalizada entre IDs Spotify/YouTube.
  - **Zero repetição de faixas em fallback YouTube:** faixas ausentes no catálogo lossless e já baixadas via fallback no YouTube Music são reconhecidas e puladas em novos cliques em "Baixar playlist" (mantendo o botão dedicado **"Promover fallbacks → FLAC"** em Downloads para tentar upgrade quando desejar).
- **Selo `"FLAC Offline"` consistente em Downloads, Pasta Offline, Tocando Agora e Modo Carro:**
  - `LocalSongScanner` e `QobuzDownloadLibrary` agora gravam `LOCAL_FILE_PLAYBACK_URL` (e o formato scoped `FLAC`) para todos os arquivos locais/baixados; `MusicServicePlayback` marca arquivos `content://`/`file://` corretamente; `PlayerConnection` reconhece faixas locais/offline mesmo com o streaming em YouTube Music ou sem registro prévio no banco; e os cartões em **Downloads** (`FLAC 24-bit · Offline` / `FLAC 16-bit · Offline`), **Arquivos Locais (Offline)** e listas passam a exibir o selo **`FLAC Offline`** em todas as faixas FLAC.
- **Fallback à prova de falhas + blindagem contra crashes aleatórios:**
  - Exceções inesperadas de stream, container corrompido ou `InvalidFlacException` durante downloads FLAC agora acionam o fallback automático para o YouTube Music (com segunda busca por título normalizado quando o título do Spotify tem sufixos longos).
  - Removido o attach/detach dinâmico de `Modifier.hazeSource` sobre `SharedTransitionLayout` (`ScaffoldBody`) e durante o fechamento animado do `AudioSignalPathOverlay` (`UnifiedPlayerSheetV2`, mantendo a economia de ~18 MB de GPU sem risco de crash de `RenderNode` no Android 16/17).
  - `FlacMetadataWriter` agora pula blocos irrelevantes em streaming (evitando alocações multi-MB/OOM em capas grandes), `MusicServiceAudioEffects` sincroniza acesso aos efeitos nativos do AudioFlinger e `DownloadLibraryViewModel` protege índices de fila em remoções concorrentes.

## 2.0.63
- **Otimização máxima de GPU, RenderTargets e fluidez de renderização (120 Hz):**
  - **Camadas `Haze` estritamente sob demanda e -43% de custo de blur na GPU:** `UnifiedPlayerSheetV2` só ativa `Modifier.hazeSource(overlayHazeState)` quando o painel `AudioSignalPathOverlay` está realmente aberto; `ScaffoldBody` libera a camada `hazeSource` do `NavHost` enquanto o Player cheio ou Letras cobrem a tela; `HazeQualityFraction` calibrado para `0.25x` (visual idêntico sob blur de 24 dp, cortando ~43% de pixels e tamanho de RenderTarget na GPU) e downscale mais agressivo no `HeroDownscaledBlur`.
  - **Zero recomposições no toque e zero bordas/gradientes desperdiçados em listas:** `Modifier.yumaClickable` e `Modifier.yumaCombinedClickable` adiam a leitura da escala de clique para dentro do `graphicsLayer {}` (sem recompor o card inteiro ao tocar); `Modifier.glassStroke` faz curto-circuito imediato quando `strokeWidth <= 0.dp` (evitando centenas de `BorderModifier` + `Brush` invisíveis em cards e faixas); e `PseudoGlassSpecularBrush` compartilhado como constante única.
  - **Desenho zero-alocação em Letras e barra flutuante:** `Modifier.smoothFadingEdge` (usado na tela de Letras), `Modifier.navigationShapeShadow` e `Modifier.transparentIconShadow` convertidos para `drawWithCache` (zero alocação de `Brush`/`Path`/`Array` por frame), e `Modifier.horizontalFadingEdge` só ativa `CompositingStrategy.Offscreen` quando há overflow horizontal real.

## 2.0.62
- **Otimização profunda de GPU/RAM, cadeia de áudio pura, letras sincronizadas e SQLite:**
  - **Corte de ~800 MB de memória GPU no boot:** removido o último gatilho residual de `BotGuardTokenGenerator.preWarm()` na emissão inicial do DataStore (`AppAsyncInitializer`) que ainda subia o `Chrome_InProcGpu` logo após abrir o app, e configurado o WebView headless do BotGuard em camada software (`LAYER_TYPE_SOFTWARE`, sem cache em disco) para uso estritamente sob demanda.
  - **Caminho de áudio mais limpo no AudioFlinger:** efeitos nativos legados (`Equalizer`, `BassBoost`, `Virtualizer`, `LoudnessEnhancer`) agora só são instanciados sob demanda quando realmente ativados (ou ao abrir o diálogo legado), liberando automaticamente os 4 efeitos HAL ociosos quando desligados ou quando o DSP 64-bit do AudioLab / Som Puro está ativo (`0 Effect Chains`).
  - **Letras sincronizadas com zero recomposições de blur e menos carga na GPU:** `YumaKaraokeView` agora aplica blur via `RenderEffect` em cache direto no `graphicsLayer` (sem recompor linhas durante transições), evita reavaliar todas as linhas a cada tick quando não há backing vocals, e o `YumaLyricsClock` limita karaokê palavra-a-palavra a 60 fps e letras linha-a-linha a 25 Hz (mantendo scroll/escala suaves a 120 Hz).
  - **Unificação final de pools de rede e banco mais rápido:** `PlayerEngineHolder` (`mediaOkHttpClient` e `extractorMediaOkHttpClient`) unificados no `SharedHttpClient`, `HomePremiumBackground` convertido para `drawWithCache` (zero alocação de shaders por frame) e cache de prepared statements do SQLite (`song.db`) elevado de 25 para 100 (`MAX_SQL_CACHE_SIZE`).

## 2.0.61
- **Redução massiva de RAM, threads e consumo de bateria (sem recursos novos — 100% desempenho):**
  - **BotGuard WebView sob demanda + auto-liberação:** removido o pré-carregamento incondicional do WebView Chromium no boot (economizando ~150–180 MB de Native/GL RAM e ~15 threads ao abrir o app ou ouvir FLACs offline) e adicionada liberação automática após 2 min ocioso preservando os tokens em cache.
  - **Leitor nativo de capas FLAC em Kotlin puro (`FlacMetadataWriter.readPictureBytes`):** o `EmbeddedCoverFetcher` agora lê o bloco `PICTURE` direto do cabeçalho do `.flac` sem instanciar `MediaMetadataRetriever`/Stagefright nativo para cada faixa na tela, eliminando os picos em série de `NativeAlloc GC` ao rolar listas de FLACs.
  - **Cache de imagens e paleta otimizados:** `MEMORY_CACHE_MAX_BYTES` ajustado para 36 MB com `RGB_565` para capas opacas (metade da RAM por capa) e `PlayerPaletteExtractor` reutilizando o cache de disco da capa sem duplicar bitmaps na memória.
  - **Pools HTTP e SQLite enxutos:** clientes `OkHttpClient` unificados via `SharedHttpClient.newBuilder()` (com `Dispatcher` equilibrado e `ConnectionPool` de 1 min), Room ajustado para 1 thread de escrita + 2 de leitura (alinhado ao SQLite WAL) e `PRAGMA cache_size`/`mmap_size` aplicados diretamente na abertura de cada conexão.
- **Correção na busca por voz:** `"Sentra, tocar playlist <nome>"` agora reconhece também álbuns exatos salvos na biblioteca (ex.: `Work`) antes de cair em playlists genéricas do YouTube.

## 2.0.60
- **Qualidade de vida — Backup completo em 1 clique + EQ personalizado por saída:** novo atalho **"Backup completo em 1 clique"** em `Backup e restauração` exportando tudo de uma vez (configurações, curvas de EQ, perfis Bluetooth, servidores da comunidade, playlists e versões manuais do Spotify); agora o auto-EQ também cobre **Alto-falante do celular** e **Fone cabeado/USB-C**, e permite salvar seu ajuste fino atual do AudioLab com 1 toque para qualquer dispositivo conectado (`Configurações > Modo Carro`).
- **Modo Motorista — Noite automático (19h–06h) + raiz otimizada para Android Auto/volante:** o Modo Noturno agora alterna entre `Noite Auto` (reduz automaticamente o brilho real da tela e aplica filtro OLED entre 19h e 06h, restaurando ao sair), `Noite ON` e `Noite OFF`; e a árvore raiz do `MediaLibraryService` (Android Auto / multimídia) passa a destacar nas 4 primeiras abas: **Downloads FLAC**, **Tocadas recentemente**, **Playlists** e **Início**.
- **Motor de Download — Integridade profunda, resumo de lote clicável e letras LRC embutidas no 1º download:** o `Verificar biblioteca` agora detecta arquivos `.flac` **truncados/incompletos** comparando duração real × tamanho em disco e oferece botão **"Rebaixar corrompidos em FLAC"** em 1 toque; o resumo final de lotes detalha **`Hi-Res 24-bit` · `CD 16-bit` · `YouTube` · `falhas`** com botão direto **"Tentar falhas"**; e novos downloads FLAC já buscam letra sincronizada no LrcLib para gravar a tag `LYRICS` dentro do arquivo na primeira gravação.

## 2.0.59
- **Modo Motorista turbinado:** comandos de voz para **playlists** (`"Sentra, tocar playlist Tudao"`, `"tocar playlist downloads"`), **álbuns**, **rádio** (`"Sentra, rádio dessa música"`) e **baixar a faixa atual em FLAC** (`"Sentra, baixar essa música"`, respeitando fila Wi-Fi se ativada); **gestos na capa gigante** (toque = voz, deslizar = próxima/anterior com vibração tátil, segurar = curtir); **gaveta rápida de playlists** com botões gigantes; **selo de fonte/qualidade** (`FLAC Offline` / `YouTube`) e **Modo Noturno OLED** para dirigir à noite sem ofuscar.
- **Equalização automática para fones Bluetooth (incluindo Huawei FreeClip 2):** novas assinaturas calibradas de 10 bandas com pré-amp seguro para **Huawei FreeClip 2** (Punchy Equilibrado open-ear e Voz & Podcast), Huawei FreeBuds Pro, Samsung Galaxy Buds2/Buds3 Pro, Apple AirPods Pro/Max, Sony WF/WH-1000XM4·XM5, JBL Tune/Live/Tour, Anker Soundcore e Open-Ear genérico — disponíveis tanto na detecção automática por Bluetooth (e vinculação manual por aparelho pareado em `Configurações > Modo Carro`) quanto offline em `AudioLab > Buscar meu fone`.
- **ReplayGain real entre FLAC local e YouTube + pré-carregamento Spotify:** o reprodutor agora lê `REPLAYGAIN_TRACK_GAIN` direto do cabeçalho dos arquivos `.flac` e alinha à referência `-14 LUFS` do YouTube (acabando com saltos de volume ao alternar entre músicas baixadas e streaming), e o `StreamPrefetcher` agora pré-resolve o próximo placeholder Spotify em segundo plano para eliminar engasgos/buffering na troca de faixas.
- **Motor de download FLAC evoluído:** distribuição **round-robin entre os 5 nós Monochrome** com **paralelismo adaptativo 2×** (recuo automático para 1 em caso de 429/erro), incorporação da tag `LYRICS` (Vorbis Comment) dentro dos novos `.flac` quando houver letra no banco, e botão **"Atualizar para FLAC"** em `Downloads` agora disponível para todas as faixas baixadas apenas no YouTube Music (sem cópia FLAC local).

## 2.0.58
- Correção definitiva do erro `"No YouTube match for spotify:..."` em faixas com sufixo de mix/versão no Spotify (como `Work - Main Mix` na playlist `Work`): o normalizador de títulos (`TrackMatcher`) agora trata sufixos com hífen do Spotify (`- Main Mix`, `- Original Mix`, `- Club Mix`, `- Extended Mix`, `- Radio Edit`) de forma simétrica aos parênteses do YouTube Music (`(Main Mix)`), mantendo intacta a proteção contra covers, karaokê e versões incompatíveis, e adiciona busca de fallback em vídeos com título limpo.

## 2.0.57
- Busca por voz com motor principal do YouTube Music + preferência FLAC: o reconhecimento de voz do Modo Carro agora usa o modelo `WEB_SEARCH` do Google (muito mais preciso para nomes de músicas e artistas em inglês e português) e consulta a busca principal do YouTube Music (`searchSummary` / Principal Resultado) para trazer sempre a versão mais famosa/referência (ex.: `"Stronger"`), cruzando automaticamente com seus downloads para tocar a versão FLAC local quando você já a tiver baixada.
- Corrigido o erro `"No YouTube match for spotify:..."` ao tocar faixas de playlists do Spotify (como remixes e versões `Main Mix` / `Club Mix` / `Extended Mix`): agora o app garante o registro dos metadados da fila antes de resolver o placeholder, amplia a busca no YouTube Music (título sem sufixo de mix + filtro de vídeos) e, se ainda assim não houver correspondência no YouTube, faz fallback direto para reprodução Lossless via Monochrome/Qobuz em vez de exibir erro.

## 2.0.56
- Modo Carro sem engasgos na música: removido o loop contínuo do `SpeechRecognizer` do Google (que pedia `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` a cada poucos segundos e pausava/engasgava a reprodução). Agora o Modo Carro oferece **Aceno sem toque** (passe a mão na frente do topo da tela pelo sensor de proximidade para abrir automaticamente a tela de voz do Google com vibração tátil, fechando sozinha após 5 s de silêncio e retomando a música caso você não diga nada) + **toque em qualquer ponto da capa gigante** + `"Ok Google, tocar [música] no Zero Player"`.
- Autoplay do carro corrigido: agora reconhece também o carro pelo nome Bluetooth (`MY-CAR`, `Nissan`, `Sentra`, `Bose`, `JBL`...) além da classe Bluetooth, inicia a reprodução automaticamente ao conectar ou abrir o Modo Carro (quando `Tocar ao conectar no carro` está ligado) e restaura tudo ao desconectar.
- Metadados e capa HD corrigidos na busca por voz: faixas encontradas nos downloads FLAC agora são enriquecidas com o registro completo do banco (capa HD, artistas, álbum, duração e curtida) com fallback para a capa do MediaStore, e a tela do Modo Carro usa fallback de capa/título do player ativo.
- Reconhecimento fonético aprimorado para `"Sentra"` em português (`centra`, `centro`, `senta`, `sintra`).

## 2.0.55
- Comando de voz inteligente no Modo Carro (downloads + YouTube): suporte à palavra de ativação configurável (padrão `"Sentra"`, ex.: `"Sentra, tocar Creep do Radiohead"`, `"Sentra, colocar na fila Tree Among Shrubs"`, `"Sentra, tocar X no YouTube"`, `"Sentra, próxima"`, `"pausar"`, `"curtir"`), escuta mãos livres opcional ativável com 1 toque no Modo Carro, feedback visual na tela e busca multi-palavra que prioriza seus downloads FLAC locais antes de recorrer ao YouTube Music (também corrigido o bug em que faixas offline vindas da busca por voz não traziam URI/metadados tocáveis).
- Reconhecimento automático do carro conectado + assinaturas acústicas (EQ 10 bandas): perfis calibrados de fábrica para **Nissan Sentra · Bose Premium**, Bose Automotivo, JBL, Harman Kardon, Beats/Fender e Cabine OEM. Ao conectar no Bluetooth do carro, o app aplica automaticamente a curva do carro e restaura seu EQ anterior (fone/flat) ao desconectar, com chip rápido `EQ · Sentra Bose` no Modo Carro para alternar com 1 toque.
- Sincronização automática de `Biblioteca > Arquivos locais`: ao concluir downloads/lotes FLAC, o scanner local atualiza automaticamente em segundo plano para manter a contagem alinhada aos arquivos reais no disco.

## 2.0.54
- Failover automático entre os 5 nós espelhos do Monochrome (`apiv2.monochrome.st/default`, `tracks.monochrome.st`, `apiv2n2.monochrome.st`, `senl.monochrome.st` e `search-api.monochrome.st`): em caso de limite de taxa (HTTP 429), erro 5xx ou falha de rede em um nó, o motor aplica cooldown apenas no nó afetado e gira imediatamente para o próximo espelho reutilizando a mesma sessão `?s=`. O teste de servidores agora mostra quantos nós Monochrome estão ativos (ex.: `5/5 nós`).
- Notificações de download no Android 17: corrigida a notificação `Baixando` que podia ficar presa após o término de lotes em segundo plano com a tela bloqueada (`ForegroundServiceStartNotAllowedException`), com cancelamento garantido assim que a fila zera.

## 2.0.53
- Protocolo Monochrome Relay e failover multi-URL: o servidor customizado da Comunidade Lossless agora suporta protocolo Monochrome Relay (`X-Relay-Client: relay/2` com `X-Relay-Stream`) além de Qobuz-DL e Echo, aceitando múltiplas URLs separadas por vírgula ou quebra de linha com failover automático, e identifica claramente os backends comunitários legados no seletor.
- Sessão Monochrome mais transparente: o cartão `Comunidade Lossless` em `Qualidade e fontes de áudio` exibe o status da sessão ao vivo (ex.: `Sessão ativa (~Xh)` ou aviso para ativar), e downloads em lote de playlists agora verificam/renovam a sessão em primeiro plano antes de iniciar a fila.
- Selo visual `FLAC` nas listas: resultados da Busca, playlists do Spotify, álbuns e faixas recomendadas agora exibem o selo `FLAC` ao lado do ícone offline sempre que houver um arquivo FLAC local correspondente no aparelho.
- Armazenamento e biblioteca offline unificados: nova opção `"Manter FLAC 16-bit já baixado"` em `Configurações > Armazenamento` (para economizar dados/espaço sem rebaixar em 24-bit), limpeza cruzada entre pastas para cópias inferiores em `Verificar biblioteca` (incluindo arquivos sob Scoped Storage), e contagem de `Downloads > Baixadas` unificada com todos os arquivos FLAC/MP3 reais no disco.

## 2.0.52
- Reprodução Local-First em FLAC pela Busca (mesmo com "Streaming em FLAC" desligado): ao buscar uma música e tocar nela, o app agora aquece o catálogo offline na inicialização do serviço e casa músicas da busca mesmo sem duração/álbum ou com introdução de clipe, tocando o FLAC já baixado no aparelho em vez de fazer streaming do YouTube.
- Menu da Busca reconhece downloads FLAC/MP3: o menu ⋮ nos resultados de busca agora exibe "Remover download (FLAC)" quando a música já está baixada no celular, acompanha downloads FLAC em andamento e oferece "Baixar em FLAC" para atualizar faixas baixadas apenas no YouTube Music.
- Interface e Downloads: adicionada rolagem vertical nas telas de configuração de fontes (corrigindo o corte do botão "Testar servidores da comunidade") e corrigida a ordenação da lista `Downloads > Baixadas` para mostrar os FLACs mais recentes no topo sem ocultar faixas atualizadas do YouTube.

## 2.0.51
- Limpeza automática ao baixar/atualizar para FLAC: quando uma faixa é salva em FLAC (ou atualizada de 16-bit para Hi-Res 24-bit), o app agora remove automaticamente versões inferiores da mesma música — incluindo arquivos FLAC 16-bit em outras pastas/álbuns, arquivos MP3 antigos e a cópia do YouTube Music (também corrigido o mapeamento de IDs de playlists do Spotify para remover a cópia certa do YouTube, agora ligado por padrão).
- Reconhecimento de faixas já baixadas: o catálogo agora indexa tanto a tag `TITLE` quanto o nome do arquivo (evitando rebaixar faixas como `I Hope to Be Around` vs `I Hope to Be Around (Album V)`) e amplia a tolerância de duração de 3s para 6s entre Spotify, Monochrome e YouTube.

## 2.0.50
- Sessão Monochrome (FLAC sem conta) corrigida com o motor do YumaPlayer upstream: agora a verificação abre `https://monochrome.st/challenge` diretamente numa janela nativa dedicada (sem iframe em branco), com indicador de carregamento, leitura automática do campo `cf-turnstile-response`, disparo automático quando um download/reprodução precisar de sessão e renovação automática em caso de HTTP 401.
- Verificação real de cabeçalho FLAC (`Range: bytes=0-41`) no Monochrome: lê a profundidade de bits e taxa de amostragem reais (16-bit/44,1 kHz ou Hi-Res 24-bit/96+ kHz) e valida o arquivo antes de iniciar o download.

## 2.0.49
- FLAC sem conta (Monochrome): adicionada a opção "Sessão Monochrome (FLAC sem conta)" em Configurações > Player e áudio > Qualidade e fontes de áudio > Comunidade Lossless. Como o servidor público apiv2.monochrome.st exige uma sessão temporária (`?s=`) para liberar o download dos arquivos FLAC, o app agora abre a verificação oficial no WebView para você ativar a sessão em um toque e baixar em FLAC por várias horas sem precisar de conta Qobuz.
- Motor comunitário: atualizado o endpoint direto do Monochrome (`apiv2.monochrome.st/default`), limpeza automática de sessão expirada (HTTP 401), suporte a servidores customizados estilo Echo (`/search` + `/stream/{id}`), e diagnóstico de status real (JSON válido + sessão ativa, sem falsos positivos em páginas HTML ou APIs com erro 400/401).
- Diagnóstico de download: logs de fallback agora registram o código HTTP exato e a origem do stream para facilitar a depuração.

## 2.0.48
- Motor de download híbrido: agora você pode usar sua conta própria do Qobuz, os servidores da comunidade sem conta (portados do MuSicX e do Echo lossless-extension: Jumo, Monochrome, Qobuz-DL, Instable, Monokenny BR, TrypT HiFi, Squid e servidor customizado) ou ambos na ordem de prioridade que arrastar em Configurações > Player e áudio > Qualidade e fontes de áudio, com teste ao vivo de latência e status.
- Downloads já existentes: reconhecimento aprimorado entre playlists/IDs diferentes, MP3 320, pastas SAF, pastas planas, prefixos numéricos (01 - Título) e menus individuais.
- Desempenho e correções: corrigida a leitura de corrente/potência da bateria na telemetria, corrigido shader AGSL no Adreno/Vulkan, preload de capas no carrossel limitado para reduzir picos de GC/RAM, cache em disco do script do player no QuickJS (sem baixar 3 MB em todo cold start), menos chamadas 429/400 redundantes no Spotify e nas legendas do YouTube, e menos atualizações redundantes de widgets.

## 2.0.47
- Corrigida a falha em que, depois de um tempo de uso, o widget ficava em "Nenhuma faixa tocando", a fila ficava só com a música tocada e o karaokê não ligava, até fechar o app.

## 2.0.46
- Limpar todos os downloads: o painel da playlist não fica mais em "Na fila" depois da limpeza.

## 2.0.45
- Karaokê: corrigido o travamento em que a música parava e o botão de tocar e pausar ficava piscando sozinho.
- Baixar tudo de uma vez: botão na página do artista, nas "Top músicas", em "ver tudo", no histórico e nas estatísticas, com escolha de FLAC, MP3 320 ou YouTube Music.
- Melhor parte: o raio no player pula para o trecho mais repetido da música no YouTube ou, sem essa informação, para o refrão da letra. Só usa a internet quando você toca.
- Versão no YouTube: quando uma faixa do Spotify toca a gravação errada, escolha a certa no menu do player ou da faixa, ou cole um link. A escolha fica guardada.
- Manter baixada: numa playlist do Spotify, ligue para o app baixar sozinho as músicas novas que entrarem nela. Só no Wi-Fi, até 50 por vez, e nada é apagado.
- Início do Spotify: novidades de quem você ouve aqui no app e artistas parecidos, a partir do seu histórico, que não sai do celular.
- Volume com a tela apagada: segure volume + para a próxima música ou volume - para a anterior. Vem desligado; fica em Configurações > Player e áudio. Não age com som por Bluetooth.

## 2.0.44
- Letras: a busca prefere a versão sincronizada da música certa, para não cair mais em letra parada quando existe uma com tempo.
- Streaming: nova opção para usar o FLAC só nos downloads. O streaming passa a vir do YouTube Music, que começa mais rápido e gasta menos dados. Fica em Configurações > Player e áudio > Qualidade e fontes de áudio.
- Letras: o ajuste de tempo pode ser guardado para cada saída (alto-falante, fone Bluetooth, DAC USB), para compensar o atraso de cada uma.
- Timer de sono: o volume diminui aos poucos nos últimos 30 segundos, em vez de cortar. Dá para desligar.
- Clipes: os que vêm a seguir na fila tocam na gravação de estúdio, sem introdução nem cenas. Já vem ligado; para desligar, vá em Configurações > Conteúdo.
- Audio Lab: busca do AutoEQ pelo modelo do fone, sem precisar importar arquivo.
- Qobuz: no menu do player, escolha qual versão da faixa usar quando o app pegou a errada. A escolha fica guardada.
- Biblioteca: "Descobrir" traz só músicas que você nunca ouviu.
- Despertador com playlist, em Configurações > Despertador: acorda com a playlist que você escolher. Se não houver música em 30 segundos, toca o alarme padrão do celular.
- Karaokê: tira a voz da música no próprio celular. Fica no menu do player, desligado de fábrica. O modelo é baixado uma vez (15 ou 39 MB). Enquanto está ligado, o Áudio Puro e o Hi-Res ficam desligados, e o app usa bem mais memória e bateria.

## 2.0.43
- Top mixes: o app monta até 5 mixes mesmo para quem ouviu poucas músicas, usando também as curtidas e a biblioteca. Antes podia aparecer só o "Mix diário 1".
- Top mixes: tocar em atualizar traz outros mixes, mesmo sem IA. Se a IA devolver menos de 5, o app completa a lista.
- Criar playlist com IA: com o OpenRouter Free, quando o modelo maior demora, um mais rápido entra em paralelo, e o tempo de espera ficou maior. Antes o pedido podia terminar em "A IA gratuita demorou demais para responder".

## 2.0.42
- Busca: as músicas embaixo do cartão de um artista mostram o nome dele, e não mais a duração.
- Player, widget e Bluetooth: tocar no fim da fila recomeça com um toque só.
- Caminho do sinal: no alto-falante, o app mostra a conversão que o Android faz (por exemplo, 96 kHz para 48 kHz), em vez de dizer que não há conversão.
- Downloads: o resumo da playlist e da seleção usa o singular certo ("1 música").
- Android 17: o app passa a seguir as regras novas do sistema. Com o app fechado, o play pelo widget continua com som, sem ser cortado pelo Android.
- Rede local: no Android 17, a sincronização com o PC e o proxy na rede local pedem a permissão de dispositivos por perto, que o sistema passou a exigir.

## 2.0.41
- IA: o Gemini pode ser usado com a sua própria chave gratuita, ao lado do OpenRouter Free. Quando um modelo está lotado ou lento, o app tenta outro sozinho. A chave fica criptografada no aparelho.
- IA: crie uma playlist escrevendo o que quer ouvir, como "sertanejo animado para viagem, 2 horas". Na aba Biblioteca, toque em "Criar playlist com IA".
- Letras: a tradução aparece logo e a versão da IA entra por cima quando fica pronta. Em Configurações > Letras, a opção "Adiantar a tradução da próxima música" (desligada de fábrica) deixa a próxima da fila já traduzida.
- Modo carro: tela com botões grandes e pouco texto, que não apaga, com busca por voz. Abra pelo menu do player ou em Configurações > Modo carro.
- Modo carro: "Tocar ao conectar no carro" (desligado de fábrica) continua a última fila quando o carro conecta, mesmo com o app fechado. Novidade ainda em teste: se o seu carro não for reconhecido, marque-o na lista "Meu carro".

## 2.0.40
- Crossmix: músicas em streaming também têm o andamento (BPM) analisado, e não só as baixadas. A mescla é refeita com as batidas reais assim que a faixa termina de carregar.
- Compartilhar: letras e faixas usam o link da fonte certa (YouTube Music ou Spotify), e playlists e álbuns sem link próprio não oferecem mais um endereço quebrado.
- Audio Pass: Crossmix e Automix aparecem na lista do que impede o som bit-perfect. "Desligar estes" desliga a transição, e "Religar estes" traz de volta a mesma que estava ligada.
- Desempenho: o banco de dados começa a abrir fora da thread principal, e a abertura do app e o fim de um download leem menos o disco nela.

## 2.0.39
- Visual: a logo do Zero Player substitui o mascote anime em todo o app: aviso de atualização, listas vazias, card de retrospectiva, tela Gráficos, logs e capa das faixas sem imagem. O app também ficou menor.
- Crossmix e Crossfade: o modo de transição escolhido vale do mesmo jeito em todo o app, o ajuste de tempo aprendido não se perde mais ao fechar, e trocar de faixa não deixa mais equalizadores e players antigos na memória.
- DAC USB e modo exclusivo: mais segurança ao desconectar o DAC ou fechar a saída enquanto uma música toca.
- Downloads: a lista não perde mais mudanças feitas enquanto o app abre, e o serviço encerra corretamente ao atingir o limite de tempo do Android 15.
- Desempenho: fundo animado, letras, cabeçalho e abertura do player fazem menos trabalho por quadro, e o que não está visível para de animar.
- Compartilhar: faixas do Spotify usam o link do Spotify, e arquivos locais compartilham o nome em vez de um link quebrado.
- Estabilidade: sair de uma tela não é mais tratado como erro, e um erro repetido ao abrir não prende mais o app em um ciclo de reinícios.

## 2.0.38
- Biblioteca: quando uma playlist do Spotify tem cópia editável no app ("Pessoal"), as abas Playlists e Biblioteca mostram só a cópia, sem a versão sincronizada do Spotify ao lado.
- Biblioteca: no filtro "Spotify" da aba Playlists, as playlists que têm cópia no app voltam a aparecer.

## 2.0.37
- Biblioteca: uma playlist do Spotify que já tem cópia no app ("Pessoal") não aparece mais duas vezes. Vale para a aba Playlists e para a linha "Suas playlists" da aba Biblioteca; fica só a cópia do app.

## 2.0.36
- Spotify: o menu de uma faixa ganhou "Adicionar à playlist", fixar no Speed Dial, adicionar/remover da biblioteca, escolha do artista quando há vários, estado real do download com "Remover download", e o coração funciona mesmo sem o player aberto.
- Spotify: menus de álbum, playlist e artista agora têm Tocar, Aleatório, Tocar a seguir, Adicionar à fila, Salvar/Seguir no Spotify, Copiar link e Exportar .m3u8, como os do YouTube Music.
- Spotify: a tela do álbum atualiza ao puxar sem apagar a lista, tem busca, menu, selo de download e artistas clicáveis, e começa a tocar na hora (sem esperar resolver a primeira faixa).
- Spotify: Curtidas com ordenação (data, nome, artista, álbum), seleção múltipla, menu na barra superior e exportação .m3u8; ordenar, baixar e exportar usam todas as curtidas, não só as que já apareceram na tela.
- Biblioteca: a aba Playlists mostra as playlists do Spotify junto com as do app, com busca por nome e filtro Todas / No app / Spotify; as já copiadas para o app aparecem uma vez só. Na aba Biblioteca, as playlists do Spotify tocam pelo botão e abrem o menu ao segurar, e tocar de novo na aba volta ao topo.
- Biblioteca: o número de "Músicas curtidas" segue a mesma fonte da lista que o atalho abre.
- Home: o botão Aleatório também aparece na Home do Spotify (sorteia uma playlist da conta). Abrir álbum, playlist ou artista de qualquer fonte recolhe o player expandido.
- Downloads: a mesma faixa pedida ao mesmo tempo por duas playlists/álbuns é baixada uma vez só; MP3 320 reaproveita um FLAC ou MP3 que já existe em outro álbum; a mesma música não aparece duas vezes em Downloads (cópia do Qobuz e do YouTube, ou o mesmo arquivo visto por dois volumes).
- Desempenho: menos trabalho por quadro na rolagem (desfoque do cabeçalho só quando visível, camada extra só ao arrastar playlists, selos de codec sem consulta por item), animação de saída unificada e fila salva só quando muda, sem travar a thread principal ao fechar.
- Estabilidade: falhas em tarefas de fundo passam a ir para o log em vez de sumir, cancelamentos não são mais engolidos, e restaurar backup por arquivo mostra o erro em vez de fechar calado.

## 2.0.35
- Downloads: "Excluir duplicatas inferiores" também apaga as gravações ao vivo e acústicas das pastas do app ("(Live)", "Ao Vivo", "Acoustic", álbuns "Live at…", "MTV Unplugged", "Acústico"), para ficar só a música original. Músicas de estúdio com "Live" no nome, como "Live Forever", não entram. Tudo aparece na lista antes de apagar.
- Arquivos locais e Downloads: entre cópias da mesma música em pastas diferentes, fica uma só: a mais longa e, com a mesma duração, a de maior qualidade.

## 2.0.34
- Downloads: "Excluir duplicatas inferiores" deixa só uma cópia de cada faixa, mesmo quando as durações são diferentes: fica a mais longa (uma cópia cortada sai) e, com a mesma duração, a de maior qualidade.

## 2.0.33
- Downloads: "Excluir duplicatas inferiores" agora também acha a mesma faixa repetida entre a pasta atual (Music/ZeroPlayer) e a pasta das versões antigas (Download/Zeroplayer). Fica a cópia de maior qualidade; entre iguais, a da pasta atual. Faixas com duração diferente não são apagadas.

## 2.0.32
- Downloads: ao baixar músicas selecionadas, a escolha de formato diz "Baixar músicas selecionadas" e mostra só a quantidade, em vez de "Baixar playlist completa" com o nome repetido.

## 2.0.31
- Downloads: "Baixar" no menu de playlist da Biblioteca, no menu de álbum e na seleção de músicas agora abre a escolha de formato (FLAC Qobuz, MP3 320 ou YouTube Music), como a tela da playlist. Antes baixava direto o áudio do YouTube.
- Downloads: a barra de progresso não mostra mais o nome e o formato de um download anterior (ex.: "Baixando FLAC · Boléro" enquanto baixava uma playlist).

## 2.0.30
- Downloads: faixas baixadas em qualidade CD em versões anteriores não ficam mais presas em 16-bit; pedir de novo em Máxima/Hi-Res baixa a versão 24-bit quando o Qobuz tem.

## 2.0.29
- Busca: os resultados seguem a ordem do próprio YouTube, sem a personalização da conta, então a música buscada volta a aparecer em primeiro. As abas Músicas/Vídeos não misturam mais itens de outro tipo, e a ordenação por visualizações entende "350 mil" e "1,2 mi".
- Downloads: pedir MP3 de uma faixa que já existe em FLAC não apaga mais o FLAC. Ao trocar um FLAC por uma versão melhor, o antigo só sai depois que o novo está gravado.
- Downloads: apagar um FLAC não limpa mais o histórico e a lista de falhas; cancelar um download remove o arquivo temporário; baixar em qualidade CD não marca mais a faixa como "sem Hi-Res".
- Spotify: playlists grandes são lidas por inteiro (com nova tentativa nas páginas que falham) em vez de entrar pela metade na fila; Curtidas vazias param de carregar.
- Banco de dados: sempre faz um backup antes de recriar o banco.

## 2.0.28
- Downloads: a tela agora lista todas as músicas FLAC/MP3 do aparelho, não só as marcadas como baixadas, e mostra cada cópia em pastas diferentes.
- Downloads: botão "Excluir duplicatas inferiores" também nesta tela (mostra o que fica e o que sai antes de apagar).
- Desempenho: o app não pede mais um quadro a cada atualização da tela quando nada se mexe, e a barra de progresso do player e as barrinhas de "tocando" redesenham a ~30 fps em vez de 120. Menos CPU e bateria, mesma aparência.

## 2.0.27
- Letras: músicas de arquivos locais com letra marcada só por linha agora buscam a versão palavra por palavra (que acompanha a voz) e a usam quando existe; se não houver, a letra do arquivo continua. Uma nova varredura das pastas não volta mais para a letra só por linha.

## 2.0.26
- Google Cast removido: o app não tem mais transmissão para Chromecast/TV nem as bibliotecas do Cast, o que deixa o APK menor.
- Limpeza: 54 arquivos de código sem uso foram apagados (cerca de 8.700 linhas), sem mudança no que o app faz.

## 2.0.25
- Áudio sem perdas: FLAC e ALAC preferem os decodificadores do Android (AOSP) e só pedem saída float quando o arquivo é de fato maior que 16 bits; deve evitar som chiado/cortado em alguns Samsung. Amostras inválidas são limitadas e restos de buffer não se perdem mais na troca de faixa.
- Qobuz: novo login por e-mail e senha da sua conta (Qualidade de áudio > Qobuz > Conta Qobuz). O token colado continua funcionando e tem prioridade; o login só entra quando não há token colado válido.
- Google Cast de volta: transmita para Chromecast e TVs pelo menu do player; o Crossmix espera enquanto estiver transmitindo.
- Não gostei: marque uma música como "Não gostei" (sincroniza com o YouTube Music), ela é pulada na fila e aparece apagada, com opção de desfazer.
- Filtro de música feita por IA 2.0: listas abertas atualizadas (YouTube Music e Spotify), marcar artista como IA pelo player e pular automaticamente na fila.
- Fila e aleatório: listas longas são expandidas ao ligar o aleatório, sem repetir páginas; correções de sincronização de curtidas (YouTube Music e Spotify) e de recuperação de reprodução.
- Downloads: nova tentativa automática quando a resolução do link falha por instabilidade.
- Artista: novo cabeçalho em páginas e seção "Sobre" separada.
- Busca do Qobuz mais precisa (novo TrackMatcher) e mais traduções em 16 idiomas.
- Aviso: depois de atualizar, os widgets da tela inicial precisam ser adicionados de novo, e a posição da música tocando volta ao início uma vez.

## 2.0.24
- Atualização dentro do app: o botão de atualizar baixa o APK e chama o instalador do Android direto, sem abrir o navegador (o download pelo navegador travava no fim). O Android pede uma vez a permissão "Instalar apps desconhecidos".
- Notas de versão certas: as Releases mostravam "Novidades desta versão (2.0.14)" desde a 2.0.15; agora cada versão mostra as próprias novidades.
- Arquivos locais: novo botão "Excluir duplicatas inferiores", que procura a mesma música em todas as pastas do aparelho, mostra o que fica e o que sai e só apaga depois da confirmação.
- Letras: a letra sem tempos salva (que aparecia toda "lida") é trocada pela versão sincronizada quando existe, e a varredura local não troca mais uma letra sincronizada pela letra sem tempos embutida no arquivo.
- Downloads: busca no Qobuz entende "part." (feat. em português do YouTube Music); o botão "Tentar baixar faixas fallback em FLAC" não conta mais músicas que o Qobuz não tem; aviso quando todas as músicas de uma lista já estão baixadas.
- Início: a grade "Músicas mais ouvidas" não corta mais título nem duração e não deixa vãos; títulos de seção e da retrospectiva usam até 2 linhas; títulos longos de telas diminuem a fonte em vez de cortar.
- Android 17: o trecho de música da retrospectiva para quando o app sai da tela (o Android 17 silencia áudio tocado em segundo plano fora do serviço de música).

## 2.0.23
- Rolagem da Início mais suave: a imagem do cartão de retrospectiva não é mais decodificada na thread principal.
- Letras: a tradução do provedor em outro idioma não aparece mais no lugar da letra original.
- Menos notificações de download (no máximo uma atualização por segundo) e giro do vinil mais leve.
- Tocando na Início, o app usa cerca de metade do processador de antes.

## 2.0.22
- Letras: a tradução por IA de uma letra de outra versão da música também é buscada de novo.
- Downloads em blocos de 8 MB, limite maior de chamadas ao Qobuz e alternativas (uma conexão, FLAC 16 bits) quando o servidor recusa o arquivo.
- Widget toca com o app fechado e o mini player não redesenha mais a cada quadro.

## 2.0.21
- Downloads: um FLAC saudável que já existe é aceito quando o Qobuz não tem nada melhor, e a música é procurada em qualquer pasta indexada.
- Varredura local mais rápida (reaproveita capas já lidas) e tradução de letras por IA em lotes paralelos.
- Retrospectiva: toques rápidos não empilham mais vários trechos tocando.
- Aviso quando a tradução por IA caiu no tradutor padrão.
- Curtidas do YouTube Music sincronizam por completo e o Spotify espera o tempo pedido após o erro 429.

## 2.0.20
- Letras sincronizadas mais precisas (relógio por quadro, deslocamento `[offset:]` do LRC).
- Tradução mais rápida com troca automática para o tradutor padrão.
- Arquivos locais: varredura automática na instalação e recuperação depois de reinstalar.
- Playlists inteligentes reconhecem FLAC e Hi-Res; animações de Downloads mais suaves.

## 2.0.19
- Estabilidade e bateria (WakeLock), downloads pelo armazenamento do Android (Scoped Storage) e volta do 24 bits.
- Links abertos com o app fechado funcionam e as credenciais do Qobuz vêm do play.qobuz.com.

## 2.0.18
- Corrigido o fechamento do app no popup de download.
- Bibliotecas de interface atualizadas e 7 pontos de segurança reforçados.

## 2.0.17
- Corrigido o fechamento do app na Início.
- Barra de download leva à fila certa e o seletor de 3 formatos aparece em todos os downloads.

## 2.0.16
- Selos de qualidade revisados, letra LRC junto com o FLAC e botão para testar o Qobuz.
- Downloads de álbuns e Hi-Res, limpeza opcional de cópias do YouTube e sincronização só do que mudou na playlist.

## 2.0.15
- Filtros de Downloads fluidos em 120 Hz, retomada de downloads em paralelo e botão de trocar o fallback do YouTube por FLAC.
- Selo de qualidade e credenciais do Qobuz atualizadas.

## 2.0.14
- Menos bloqueios e avisos do Google Play Protect: removida a permissão `REQUEST_INSTALL_PACKAGES` (o botão de atualização agora abre a página oficial da Release no navegador e o onboarding não pede mais "Instalar apps desconhecidos") e adicionada a flag `neverForLocation` em `BLUETOOTH_SCAN`.

## 2.0.13
- Fluidez em 120 Hz: troca de abas em Downloads muito mais rápida (filtragem/ordenação fora da thread principal e páginas mantidas em memória), redução de quedas de quadro nas letras sincronizadas (desfoque pausado durante rolagem e quantizado) e congelamento do fundo animado durante o arrasto do Full Player.
- Letras sincronizadas mais legíveis: máscara de fade aplicada acima da barra de transporte inferior, impedindo que o texto desfocado vaze atrás do tempo da música e dos botões.
- Clareza na fila e nos downloads: selo `YT · Fallback` para identificar faixas baixadas pelo YouTube Music via fallback automático do Qobuz, resumo de fallback e aviso de "Aguardando nova tentativa…" / "Aguardando conexão…" na fila do Qobuz.
- Diálogo de download ajustado: mostra "Baixar álbum completo" ao baixar álbuns e estima o tamanho real conforme a qualidade FLAC escolhida (CD ~32 MB/faixa, Hi-Res ~85 MB/faixa, Max ~95 MB/faixa).
- Motor de gravação FLAC/MP3 otimizado: buffers de 512 KB para menos chamadas ao armazenamento do Android e preservação segura de downloads parciais lineares em quedas de rede para retomada por Range.

## 2.0.12
- Fallback automático entre fontes no download: quando uma música falha no Qobuz (não encontrada no catálogo ou indisponível), o app baixa automaticamente pelo YouTube Music — e se falhar no YouTube Music com o Qobuz configurado, tenta pelo Qobuz, com proteção contra loop e contagem unificada no painel de download.
- Downloads em lote do Qobuz mais confiáveis e rápidos: limite de espera ampliado para respeitar pausas de rate limit (180 s), segmentação paralela adaptativa para faixas grandes (até 4 segmentos em FLAC), download da capa em paralelo, buffers de escrita de 256 KB, busca com mais candidatos e cache de faixas ausentes sem penalizar a velocidade da fila.
- Melhor reconhecimento de remixes e versões no Qobuz (como "Título - Remix" e "Album/Radio Mix") vindos do Spotify.
- Downloads do YouTube Music mais rápidos e sem travamentos: mais conexões paralelas por host, interrupção imediata quando o YouTube exige login (sem tempestade de tentativas repetidas) e leitura correta de respostas `TVHTML5` sem título/autor.
- Estabilidade geral: bloqueio de IDs `spotify:` antes de chamadas ao YouTube, correção de crash nas letras (LrcLib sem duração e YouTube sem painel de fila), priorização dos clients saudáveis do YouTube, metadados de FLAC preservados para faixas do Spotify e eliminação de alertas falsos de serviço em segundo plano e geometria do player.

## 2.0.11
- Novo em Configurações > Armazenamento: "Excluir duplicatas inferiores". Quando uma música tem mais de uma cópia no mesmo álbum (FLAC repetido ou MP3 ao lado do FLAC), fica a melhor e as outras são apagadas. A lista aparece antes, e não dá para desfazer.
- Novo no mesmo lugar: "Apagar todas as músicas baixadas", que apaga os FLAC e MP3 de Music/ZeroPlayer e Music/YumaPlayer. As playlists ficam.
- Corrigido: com uma cópia de 16 bits e outra de 24 na mesma pasta, o app continuava tocando a de 16. Agora toca a melhor.
- Arquivos baixados antes de reinstalar o app só são apagados depois de uma confirmação do próprio Android.

## 2.0.10
- Corrigido: uma música já baixada era baixada de novo quando o nome do álbum vinha com outras maiúsculas ("Hurry up" e "Hurry Up").
- Corrigido: com duas cópias da música na pasta, o app olhava só a primeira e podia baixar de novo em Hi-Res a que já existia. As cópias já criadas não são apagadas.

## 2.0.9
- Corrigido: o app fechava sozinho ao abrir o link de uma playlist com outra playlist na tela.
- Corrigido: com a qualidade Hi-Res escolhida, músicas que só existem em 16 bits eram baixadas de novo a cada download da playlist. Depois de reinstalar o app, isso deixava cópias com "(1)" no nome. As cópias já criadas não são apagadas.
- Quando o YouTube recusa o áudio (HTTP 403), o app tenta por outros caminhos antes de desistir.
- Pular de música pelo fone ou pela notificação depois de um erro volta a tocar.
- A busca dentro das playlists não falha mais quando sobra um espaço no fim do texto.
- A tela de álbum do Spotify mostra a data no formato normal, e o Início não mostra mais "0 músicas".
- O log do app guarda o motivo quando uma música não toca.

## 2.0.8
- Corrigido: músicas que não tocavam e mostravam "Nenhum stream disponível" (HTTP 403). O YouTube recusava o identificador de visitante usado pelo app; agora o app troca por outro sozinho.
- Corrigido: o Início do Spotify e as playlists demoravam perto de um minuto para abrir quando o Spotify recusava uma consulta.
- Corrigido: links e playlists do Spotify tocavam karaokê ou cover no lugar da gravação original, ou não achavam a música. Versões "Remaster" também são encontradas. Pares errados já guardados são refeitos quando a música tocar de novo.
- Playlists e curtidas guardadas no aparelho não são mais apagadas quando a sincronização não consegue ler o Spotify.
- O Início é carregado de novo depois de entrar na conta do YouTube.
- Limite conhecido: a lista de faixas tocadas recentemente no Spotify pode não aparecer, porque o Spotify recusa essa consulta.

## 2.0.7
- Segurança: o backup feito com "Detalhes da conta" desligado ainda levava o token e o segredo do Qobuz, a chave do OpenRouter (cifrada) e as contas salvas do YouTube. Agora não leva mais. Não compartilhe arquivos de backup criados em versões anteriores.
- Restaurar um backup reabre o app sozinho, em vez de só fechar.
- Cada download que falha mostra o motivo. Falhas antigas, sem motivo guardado, avisam para tentar de novo.
- Tema claro: mini player, topo do Início e fila ficam legíveis sobre capas claras. A hora e os ícones do Android também.
- O player fecha por completo ao abrir um álbum ou artista, e os títulos longos só rolam com a música tocando.
- Um widget recém-adicionado mostra a música atual, e os widgets estreitos não cortam mais o título.
- Corrigido: "Pausar histórico de pesquisa" não pausava.
- Corrigido: no canal Canary, o botão "Baixar APK" dava erro. O aviso de permissão para instalar atualizações agora está em português.
- A sincronização por Wi-Fi mostra o erro na própria janela, e a verificação de integridade avisa que está em andamento.

## 2.0.6
- Música já baixada é reconhecida em playlists de outras pessoas, no Spotify e na busca. Ao tocar nela, o app usa o arquivo do aparelho em vez de baixar de novo pela internet.
- FLAC e MP3 320 saem com etiquetas completas: capa, álbum, número da faixa, data, gênero e ISRC. Arquivos baixados antes só ganham as etiquetas se forem baixados de novo.
- Corrigido: partes diferentes de uma música, como "(Pts. I-V)" e "(Pts. VI-IX)", eram tratadas como a mesma. Uma não baixava, e em FLAC uma podia apagar a outra.
- Se você trocar de FLAC para MP3 320, ou o contrário, no meio de uma playlist, vale a última escolha.
- Tela Downloads refeita: filtro por FLAC, MP3 e YouTube, tocar tudo, espaço ocupado, velocidade e botão para tentar de novo o que falhou.
- Se a pasta escolhida perder a permissão, o download vai para Music/ZeroPlayer em vez de falhar.
- Playlists longas do YouTube Music baixam mais rápido, e as telas travam menos durante os downloads.
- Player mais fluido ao abrir, fechar e arrastar.
- A IA agora usa só os modelos gratuitos do OpenRouter, no lugar da OpenAI. É preciso cadastrar a sua própria chave do OpenRouter nas configurações. A chave antiga da OpenAI é apagada.
- A tradução de letras por IA não fica mais girando sem fim: cada tentativa tem limite de tempo e o app avisa quando a IA não responde.
- Widgets redesenhados, que só atualizam quando algo muda e gastam menos bateria.
- A troca para o fone Bluetooth não reinicia mais o áudio à toa.
- Corrigido: com a música pausada, trocar de faixa pelo fone ou pela notificação mantinha na tela o tempo da música anterior.
- Corrigido: a barra de navegação sumia no Início depois de rolar as Configurações.
- Letras: menos pedidos com erro e menos espera quando um serviço não responde.

## 2.0.5
- Tocar numa música do Qobuz na tela Downloads agora reproduz o arquivo baixado, com a seção inteira na fila.
- Músicas do Spotify já baixadas em FLAC ou MP3 tocam do arquivo, mesmo sem internet.
- Cancelar na notificação do Qobuz encerra a fila inteira, e não só a faixa atual. "Cancelar tudo", em Downloads, encerra YouTube Music, Qobuz e playlists de uma vez.
- A aba "Em andamento" mostra também a fila do Qobuz.
- Cancelar uma playlist ou álbum em andamento mantém as músicas que já foram baixadas.
- Menos notificações: as falhas do Qobuz aparecem num aviso só, e o aviso do YouTube Music some quando os downloads terminam.
- Fechar o app pela lista de apps recentes para os downloads. Os pausados e os que falharam continuam na lista.
- Downloads do YouTube Music: quando o YouTube recusa um pedido (erro 403), o app tenta de outra forma e faz pausas em vez de insistir.
- Corrigida uma falha que podia misturar dois formatos de áudio na mesma música guardada em cache.
- Sem login no Spotify, ou com a sessão vencida, o app volta para a tela inicial padrão. O botão para trocar para o YouTube Music agora funciona.
- Abrir o login do Spotify não desconecta mais a conta do YouTube Music.
- Backup, restauração e abertura do banco de dados mais seguros.
- A tela de músicas do aparelho percebe quando você libera a permissão de áudio nas configurações do Android.

## 2.0.4
- Corrigido: o app fechava ao tocar ou preparar certas músicas do Spotify, às vezes logo ao abrir. O erro existia desde a 1.4.5. Basta atualizar: o app remove sozinho os registros defeituosos.

## 2.0.3
- A fila de reprodução é mantida ao atualizar da 2.0.0 ou de uma versão anterior. Quem já passou pela 2.0.1 ou 2.0.2 não recupera a fila antiga.
- Downloads de playlists grandes atualizam a notificação no máximo uma vez por segundo, e o Android não descarta mais atualizações.
- Atualização do banco de dados corrigida: a biblioteca migra direto, sem precisar do reparo automático.
- APKs app-foss-*: quem usa a 2.0.1 ou a 2.0.0 precisa fazer backup, desinstalar e instalar esta versão, porque a assinatura mudou na 2.0.2. Desinstalar apaga os dados do app.

## 2.0.2
- Corrigida a assinatura dos APKs app-foss-*: agora usam a chave oficial do projeto, igual aos app-gms-*. Na 2.0.1 e na 2.0.0, o app-foss-mobile-universal-release.apk não instalava.
- Se você usa o app-foss-mobile-arm64-release.apk de uma versão anterior, desinstale-o antes de instalar esta: a assinatura mudou. Desinstalar apaga os dados do app; faça um backup antes. Quem usa app-gms-* atualiza normalmente.

## 2.0.1
- Áudio Puro: FLAC 24-bit agora sai em 24-bit por padrão, sem ser reduzido para 16-bit. Com equalizador, efeitos, transições, pular silêncio ou mudança de velocidade ligados, o app usa 16-bit enquanto eles estiverem ativos.
- FLAC decodificado por FFmpeg dentro do próprio app, sem depender do decodificador do aparelho.
- A fila de reprodução é restaurada ao reabrir o app.
- Baixar playlist mostra sempre as três opções: FLAC (Qobuz), MP3 320 (Qobuz) e YouTube Music (Opus/AAC). As do Qobuz exigem a sua própria conta.
- Downloads do Qobuz são gravados em Music/ZeroPlayer no Android 10 ou mais novo, sem precisar escolher pasta.
- IA somente com OpenAI. A chave fica protegida no Android Keystore e pode ser removida nas configurações.
- Spotify: o app respeita o tempo de espera pedido pelo serviço quando há excesso de pedidos (erro 429).
- Busca local ignora acentos e também encontra pelo nome do artista.
- O app não pede mais permissão de microfone.
- Removidos módulos e integrações que não eram mais usados.
- Problema conhecido: em downloads de playlists grandes, o Android pode descartar parte das atualizações da notificação de progresso. Os downloads continuam normalmente.

## 1.4.4
- Som puro de verdade numa instalação nova: normalização de volume e economia de dados agora vêm desligadas por padrão (antes vinham ligadas, alterando o volume das faixas).
- Removido o Monochrome (proxy de TIDAL sem conta) e a fonte de Canvas do TIDAL. Lossless agora vem só da sua própria conta Qobuz.
- Nova Central de serviços (Configurações): mostra se YouTube Music, Spotify e Qobuz estão conectados e valida a conta Qobuz direto no Qobuz (plano, país e qualidade liberada). Nenhum token aparece na tela.
- Cookie do YouTube Music fica mascarado nas configurações (só o tamanho e os 4 últimos caracteres).
- Links do Spotify: colar ou compartilhar um link de playlist/álbum (open.spotify.com, com ou sem ?si=) abre a tela certa no app. Corrigido o fechamento do app ao abrir um link com o app fechado.
- Descrições de playlists do Spotify sem HTML cru (links e códigos como &amp; apareciam na tela).
- Campos do Qobuz removem espaços e quebras de linha coladas por engano.
- FLAC pelo Qobuz corrigido: o App Secret aceita vários valores separados por vírgula e o app acha sozinho o que funciona (antes, um secret errado fazia todo FLAC falhar). A Central de serviços mostra se a assinatura foi aceita. Testado com conta real: 48 de 50 faixas de uma playlist baixadas em FLAC de verdade (16/44,1 até 24/96), conferidas no PC.
- "Baixar playlist" baixa em FLAC quando a fonte FLAC e o Qobuz estão configurados; senão, no melhor formato do YouTube Music. Busca das faixas em paralelo (muito mais rápida) e sem baixar de novo o que já existe.
- Qobuz não troca mais a música por outra versão: duração muito diferente (ex.: 4:05 contra 4:52) é recusada.
- FLAC sem álbum conhecido não vai mais para a pasta "untitled".
- Aviso de download mostra o progresso real (antes travava em "0 de 1 · 0%").
- Exportar downloads para uma pasta (Downloads › ícone de pasta): copia os arquivos como foram baixados, sem conversão.
- Importar playlist por link (Central de serviços): cole um link do Spotify ou do YouTube Music.
- Mix diário mais rápido com IA configurada (validação em paralelo).
- Secrets e tokens ficam mascarados também durante a edição. Rótulo de qualidade máxima do YouTube honesto (~160 kbps; 256 kbps só com Premium).
- Qobuz não troca mais a música por remix, ao vivo, acústica, instrumental ou sped up (antes o texto entre parênteses era ignorado na comparação).
- "Baixar playlist" continua rodando ao sair da tela da playlist (antes a identificação parava no meio), não enfileira de novo o que já está na fila e busca as faixas com limite adaptativo (4 a 6 ao mesmo tempo, recua sozinho se o serviço reclamar).
- Baixar uma playlist inteira não mostra mais um aviso por faixa: o progresso fica na notificação.
- Base pronta para MP3 320 kbps do próprio Qobuz (sem conversão); a escolha de formato na tela ainda não foi ligada.
- O link assinado do FLAC não aparece mais nos logs.

## 1.4.3
- Som puro: novo interruptor em Configurações › Player, ligado por padrão. A música sai como a fonte envia, na qualidade máxima: sem equalizador, efeitos, normalização, pular silêncio, transições, mudança de velocidade ou economia de dados. Velocidade e tom voltam a 1x. Se você ligar algum efeito depois, o interruptor desliga sozinho para mostrar que o som deixou de ser puro.
- Mini player sai da frente nas telas de configuração, conta e login (onde cobria campos e botões) e volta ao sair delas.
- Botão "Baixar playlist" nas playlists do Spotify: coloca na fila de download as músicas encontradas no YouTube Music e avisa quantas não foram encontradas.
- App todo em português do Brasil, incluindo a retrospectiva e os widgets.
- Removidos: as funções TIDAL do Android (login, conversão e sincronização), o pedido de estrela, os links de doação e as notícias.

## 1.4.2
- Nova identidade ZERO como padrão: preto profundo, grafite e dourado. As suas escolhas de tema (dinâmico pela capa, paletas, claro, preto puro) continuam valendo, e a paleta "ZERO" fica em Aparência › Paleta de cores.
- Player com fundo vivo pelas cores da capa, como nos players de referência. Ele só anima com o player aberto e tocando, para ao pausar ou com as animações desativadas, e pode ser desligado em Aparência.
- Botão de play/pause com animação: o triângulo vira as duas barras, no player e no mini player.
- Áudio aberto de fora do app ("Abrir com" / compartilhar) mostra título, artista, duração e capa gravados no arquivo, em vez de só o nome do arquivo.
- Testado antes do release num emulador Android, com capturas das telas reais (onboarding, início, biblioteca, mini player e player).

## 1.4.1
- Notificação de download FLAC com barra de progresso, MB baixados, velocidade, quantas faixas faltam na fila e botão Cancelar.
- Downloads que falharam ficam agrupados numa notificação só, com o botão "Tentar de novo" para todos.
- Downloads retomam do ponto onde pararam quando a conexão cai (se o servidor permitir).
- Login TIDAL mais fácil: botões Colar e Copiar, o Client ID é limpo sozinho ao colar (mesmo colando um link inteiro) e erros de login agora explicam o que fazer.
- Botão Colar no login do Spotify.
- Abertura do app e rolagem mais rápidas com perfil de inicialização pré-compilado (Baseline Profile).

## 1.4.0
- Downloads mais resistentes: mais tentativas automáticas quando a rede falha, tanto no download comum quanto nos downloads FLAC em segundo plano, que agora voltam a tentar sozinhos em caso de erro de rede.
- Copiar playlist para Downloads: envia todas as faixas de uma playlist para a fila de download de uma vez.
- Telas mais fluidas em celulares com tela de alta taxa de atualização (90/120 Hz): o app sugere a taxa mais alta ao sistema de forma respeitosa com a bateria (o Android ainda reduz a taxa em conteúdo estático). O áudio não depende da taxa de tela.

Versões anteriores: procurar FLAC falso por espectro, downloads só no Wi-Fi / só carregando, ajuste de sincronia da letra por música, conferência de faixa já baixada antes de rebaixar, verificação de biblioteca, selo de origem no player, mixes diários sem IA, novo nome e ícone, conversão Spotify → TIDAL por ISRC.

Se você tinha instalado um APK de teste (debug), desinstale-o antes: a assinatura é diferente.