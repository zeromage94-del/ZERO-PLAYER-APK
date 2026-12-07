# ZERO PLAYER (Android): status e pendências

Atualizado em 07/12/2026. Branch `claude/auditoria-1.4.4`, PR #13 (ainda não mesclado).
Versão 1.4.4 (versionCode 16). O release sai sozinho quando o PR for mesclado na `main`, porque o push altera `app/build.gradle.kts`.

## 1. Feito e verificado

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
- app: 644 testes, 0 falhas (21 ignorados, como antes).
- APK release x86_64 compila.

## 2. Pendente (por prioridade)
1. **Benchmark real de playlists de 10/30/50/100/200/300 faixas, antes × depois.**
   - A instrumentação já existe (`PlaylistBench`, `DownloadBench`, modo legado por arquivo).
   - Falta rodar. O emulador local cai (exit 139, falha gráfica do próprio emulador) e tem só ~4 GB livres, então 300 faixas em FLAC não cabem. Use um celular real ou MP3 320.
2. **Tela da playlist:**
   - Diálogo "BAIXAR PLAYLIST COMPLETA" com escolha FLAC / MP3 320 / YouTube, salva em preferência. Hoje o formato é automático: FLAC se o Qobuz estiver configurado, senão YouTube.
   - O enum `PlaylistDownloadFormat` já existe.
3. **Painel de progresso da playlist:**
   - Mostrar: total, identificando, baixando, na fila, baixadas, erros, velocidade, tamanho, ETA, cancelar tudo/por faixa.
   - Dados: `PlaylistDownloadCoordinator.jobs` + `WorkManager.getWorkInfosByTagFlow(FlacDownloader.TAG)` filtrado por `song:<id>` (`SpotifyPlaylistDownload.qobuzStates`), e `DownloadUtil.downloads` para YouTube.
4. **Estados da playlist:** não baixada / processando / na fila / baixando / parcial / completa / falhou.
5. **Identificação mais rápida para FLAC/MP3:** ir do Spotify direto ao Qobuz por ISRC, sem a busca no YouTube. Isso exige decidir qual ID de música usar na biblioteca.
6. **Testes de interrupção:** queda de rede, fechar o app no meio, cancelar, retomar, tocar enquanto baixa.
7. **Auditoria do banco:** nunca marcar offline se o arquivo não existe (o worker FLAC já confere o arquivo; falta uma varredura geral).
8. **Fluidez e áudio em aparelho real;** YouTube Music Premium (256 kbps) não testado.
9. **Mesclar o PR #13 na `main`** para publicar o release (o CI assina com a chave do projeto).

## 3. Regras que valem para qualquer agente
- Nunca contornar DRM, autenticação ou restrições. Só a conta Qobuz do próprio usuário.
- Nunca converter MP3/AAC/Opus em FLAC e chamar de original. Nunca usar prévia de 30 s como download.
- Nunca mostrar ou gravar tokens, cookies, App ID/Secret em código, logs, commits ou tela.
- Nunca inventar resultado de teste. Nunca esconder erro com catch genérico.
- Preservar biblioteca, banco, playlists e logins do usuário.
