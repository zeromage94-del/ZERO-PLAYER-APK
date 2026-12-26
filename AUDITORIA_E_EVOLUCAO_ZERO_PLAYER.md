# Zero Player: auditoria, correções e evolução

Data: 25/12/2026. Trabalho feito na branch `auditoria/2.0.69` e publicado como versão 2.0.69 (versionCode 98).

Regra usada neste relatório: só aparece como testado o que foi executado de verdade. Cada resultado diz onde foi obtido: teste unitário, emulador ou celular.

## 1. Resumo executivo

O app compilava e passava em todos os testes, mas tinha defeitos reais que os testes não cobriam. Foram registrados 36 itens: 30 corrigidos, 1 corrigido em parte, 4 identificados e não corrigidos e 1 que não era defeito.

Os seis mais graves (P1):

1. **Download retomado podia juntar pedaços de dois arquivos diferentes (D1).** O FLAC resultante ficava corrompido.
2. **Falha passageira do servidor era lida como "a música não existe em FLAC" (D15).** Uma playlist grande podia cair em massa para o YouTube, e as faixas ficavam marcadas como indisponíveis por 7 dias.
3. **Interrupções do Android contavam como falhas de download (D3).** Isso rebaixava a qualidade para 16 bits ou trocava a fonte sem motivo.
4. **A música era marcada como baixada antes de baixar (D11).** A playlist podia mostrar "tudo baixado" sem os arquivos.
5. **O backup "sem conta" levava credenciais junto (S3):** token do Qobuz, App Secret, e-mail e sessão do Monochrome.
6. **Abrir o login do YouTube e sair sem entrar quebrava o app (L1).** Home, Explorar e fila automática passavam a responder HTTP 401, mesmo depois de reiniciar. Só o teste no celular revelou este.

Os seis estão corrigidos. D11 não tem teste próprio. Em aparelho, só L1 foi confirmado.

## 2. Estado inicial

- Árvore limpa, sem alterações pendentes.
- Portão oficial no ponto de partida: `BUILD SUCCESSFUL in 58s`, 0 falhas.
- 15 módulos Gradle, banco Room v42, `minSdk 26`, `targetSdk 37`, JDK 21.

## 3. Versão e commit analisados

- Versão 2.0.68 (versionCode 97), commit `15d62df4`, branch `main`.
- As correções saem na versão 2.0.69 (versionCode 98).

## 4. Quantidade de problemas

| Área | Itens | Corrigidos | Em parte | Não corrigidos | Não era defeito |
|---|---|---|---|---|---|
| Downloads (D1 a D16) | 16 | 15 | 0 | 0 | 1 |
| Áudio e selos (A1 a A7, sem A3) | 6 | 5 | 0 | 1 | 0 |
| Segurança, backup e login (S1 a S7, L1) | 8 | 8 | 0 | 0 | 0 |
| Interface (U1 a U4) | 4 | 1 | 1 | 2 | 0 |
| Fluidez (F1) | 1 | 1 | 0 | 0 | 0 |
| Outros (O1) | 1 | 0 | 0 | 1 | 0 |

A3 não entrou na conta: era uma suspeita que não foi verificada à parte.

## 5. Classificação

- **P0 (impede o uso):** nenhum encontrado.
- **P1 (grave):** D1, D3, D11, D15, S3, L1.
- **P2 (importante):** D2, D4, D5, D6, D7, D9, D10, D16, A1, A4, A5, S1, S4, S5, S7, U1, F1.
- **P3 (menor):** D8, D12, D13, A2, A6, A7, S2, S6, U2, U3, U4, O1.

## 6. Causa-raiz, correção e prova

| Problema | Gravidade | Correção | Teste | Resultado |
|---|---|---|---|---|
| **D1** Retomada linear continuava o `.part` sem conferir fonte, qualidade e tamanho | P1 | `LinearResume` grava a identidade do arquivo e confere o `Content-Range` | `LinearResumeTest` | Corrigido e testado |
| **D2** Erro passageiro no `HEAD` apagava dezenas de MB já baixados | P2 | O parcial é mantido quando a falha é transitória | Sem teste direto | Corrigido, mas não testado em dispositivo |
| **D3** `runAttemptCount` conta interrupções do sistema e era usado como contador de falhas | P1 | `DownloadAttemptLedger` conta só falhas reais | `DownloadAttemptLedgerTest` | Corrigido e testado |
| **D4** Servidor lento ou em pausa virava "fonte indisponível" por 7 dias | P2 | Separado de "não existe no catálogo" | `FlacStreamRegistryTest`, `QbdlxQobuzSourceTest`, `DownloadAttemptLedgerTest` | Corrigido e testado |
| **D5** Disco cheio repetia o download inteiro várias vezes | P2 | Falha imediata, com aviso próprio | `LinearResumeTest`, `DownloadFallbackPolicyTest` | Corrigido e testado |
| **D6** Cancelar a playlist deixava até 8 faixas na fila | P2 | A identificação para antes da lista ser lida | Sem teste direto | Corrigido, mas não testado em dispositivo |
| **D7** Parar um download apagava a notificação dos outros | P2 | A limpeza roda fora do trabalho cancelado | Sem teste direto | Corrigido, mas não testado em dispositivo |
| **D8** Limite de bateria fraca que não limitava nada | P3 | Código removido | Compilação | Corrigido, mas não testado em dispositivo |
| **D9** Arquivo era gravado direto no nome final | P2 | Grava com nome provisório e troca no fim | `FlacReplacementTest` | Corrigido e testado |
| **D10** Troca interrompida deixava o FLAC antigo renomeado para sempre | P2 | A troca é desfeita ou concluída depois | `FlacReplacementTest` | Corrigido e testado |
| **D11** A data de download era gravada antes de baixar, e a playlist aparecia como "tudo baixado" | P1 | A data só é gravada ao concluir | Sem teste direto | Corrigido, mas não testado em dispositivo |
| **D12** Constantes sem uso | P3 | Removidas | Compilação | Corrigido, mas não testado em dispositivo |
| **D13** Restos `.part.meta` nunca eram limpos | P3 | O auditor offline limpa | Sem teste direto | Corrigido, mas não testado em dispositivo |
| **D14** Suspeita de exclusão sem limpar o estado | n/d | Nenhuma | Leitura do código | Não reproduzido (não era defeito) |
| **D15** Erro 429, 5xx, token vencido ou servidor fora do ar eram lidos como "não existe" | P1 | `LosslessLookupException` separa "tente depois" de "não existe" | `QbdlxQobuzSourceTest`, `FlacStreamRegistryTest`, `CommunityLosslessSourceTest` | Corrigido e testado |
| **D16** "Tentar de novo" na playlist perdia ISRC, número da faixa e opção de fallback | P2 | `FlacDownloader.retryFailed` reaproveita o pedido original | `PlaylistRetryTest` | Corrigido e testado |
| **A1** O selo "bit-perfect" ignorava efeitos, normalização, reamostragem e volume do app | P2 | O selo só aparece se o app não alterou o som | `OutputSignalTruthTest` | Corrigido e testado |
| **A4** Em fio, USB e Bluetooth, a taxa de saída mostrada era só uma cópia da taxa da música | P2 | Sem confirmação do sistema, a tela não informa taxa | `OutputSignalTruthTest` | Corrigido e testado |
| **A2** Com o Áudio Lab desligado, a tela escondia a normalização, que continuava ativa | P3 | A normalização aparece sempre que está ativa | Sem teste direto | Corrigido, mas não testado em dispositivo |
| **A5** Faixas do Spotify perdiam a origem real, e montar o selo podia disparar busca no YouTube | P2 | Usa só o par já encontrado, sem rede | Sem teste direto | Corrigido, mas não testado em dispositivo |
| **A6** Todo MP3 offline aparecia como 320 kbps | P3 | Mostra a taxa medida pelo player | `OutputSignalTruthTest` | Corrigido e testado |
| **A7** Qualquer erro de conexão apaga o cache de stream do YouTube | P3 | Nenhuma: zona frágil, sem perda de dados | n/d | Identificado, mas não corrigido |
| **S1** Transferência entre aparelhos levava preferências que o `PRIVACY.md` diz excluir | P2 | Regras de extração corrigidas | Revisão do XML e compilação | Corrigido, mas não testado em dispositivo |
| **S2** A configuração de rede justificava HTTP sem criptografia por um recurso já removido (LAN Sync) | P3 | Justificativa corrigida. HTTP continua permitido para proxy e servidor próprio na rede local; serviços de nuvem seguem forçados a HTTPS | Compilação | Corrigido, mas não testado em dispositivo |
| **S3** Backup "sem conta" exportava credenciais | P1 | Chaves sensíveis são retiradas | `RestoredBackupTest` | Corrigido e testado |
| **S4, S5, S6** Restaurar backup inválido ou de versão mais nova podia danificar os dados | P2, P2, P3 | Validação antes de trocar o banco | `RestoredBackupTest`, `RestoredDatabaseTest` | Corrigido e testado |
| **S7** O botão "entrar de novo" no erro do player não abria o login | P2 | Usa a rota correta | Celular: a rota abriu o login. O erro do player não foi provocado | Corrigido e testado |
| **L1** Abrir o login do YouTube e sair sem entrar deixava o app com HTTP 401 | P1 | O ID da conta só é gravado ao concluir o login, e só é enviado junto com o cookie | `LoginViewModelTest`, `PlaybackAuthStateTest` e celular | Corrigido e testado |
| **U1** Queda do WebView do Monochrome fechava o app e a música | P2 | A queda fecha só a tela | Não provocado | Corrigido, mas não testado em dispositivo |
| **U2** 62 botões de ícone sem descrição para o TalkBack | P3 | 51 receberam descrição, 11 faltam | Celular: descrições lidas em parte das telas | Corrigido e testado (51); Identificado, mas não corrigido (11) |
| **U3** Textos em português fixos no código | P3 | Nenhuma | n/d | Identificado, mas não corrigido |
| **U4** A cor da conta na Home cria seu próprio carregador de imagens | P3 | Nenhuma: efeito desprezível | n/d | Identificado, mas não corrigido |
| **F1** Cache de shaders acima de 2 MB: o Android copiava tudo a cada quadro e nunca salvava | P2 | `ShaderCacheGuard` apaga o arquivo, ao abrir o app, quando ele está quase cheio | `ShaderCacheGuardTest` | Corrigido, mas não testado em dispositivo |
| **O1** A tela de backup oferece "Conta" sempre que existe arquivo de ajustes | P3 | Nenhuma | n/d | Identificado, mas não corrigido |

### L1 em detalhe

A página do YouTube entrega um identificador (`DATASYNC_ID`) também para visitantes. O app gravava esse valor assim que a página abria e passava a mandá-lo em todos os pedidos. Sem o cookie de login, o YouTube responde 401.

O mesmo caminho afetava quem já tinha conta. O login do Spotify limpa os cookies do WebView. Depois disso, abrir "Adicionar conta" e voltar gravava o ID de visitante por cima do ID da conta ativa.

Quem já está com o valor errado gravado é recuperado sem fazer nada: o ID deixou de ser enviado quando não há cookie de login.

### F1 em detalhe

O defeito apareceu nos registros enviados pelo usuário (versão 2.0.68, Galaxy S25+): `ShaderCache::store: sizes 4 2156977 not allowed`. No celular, o aviso saiu 66 vezes em 2,5 segundos, uma vez por quadro.

O código do Android explica o motivo. O arquivo recusa itens de 2 MB ou mais, e a recusa acontece antes da parte que faria o sistema parar de tentar. A cada shader novo, ele volta a copiar os 2 MB em todo quadro, por cerca de 4 segundos. Antes, só uma atualização do app limpava esse arquivo.

A correção foi testada com arquivos montados no formato do Android. Falta confirmar em um arquivo real, o que exige alguns dias de uso.

### Outros avisos dos registros

| Aviso | Avaliação |
|---|---|
| `Spotify recently-played -> 429` | Limite do Spotify. O app desiste rápido e respeita a espera |
| `VISIONOS could not play (null_response)` | Uma fonte do YouTube falhou e o app passou para a próxima, como previsto |
| `perf_hint: Session ID too large` | Mensagem interna do Android |
| `AdrenoVK: Pipeline create failed` | Mensagem do driver de vídeo ao procurar um shader que ainda não está no cache |
| 21% a 24% dos quadros com atraso em alguns trechos | F1 contribui, mas não foi medido quanto. Vale comparar na 2.0.69 |

## 7. Arquivos modificados

Os principais, por área (lista completa em `git status`):

- **Downloads (`app/.../download/`):** `FlacDownloadWorker`, `FlacDownloader`, `PlaylistDownloadCoordinator`, `DownloadFallbackPolicy`, `DownloadStorage`, `ParallelRangeState`, `RangeSegmentValidator`, `OfflineConsistencyAuditor`, `QobuzDownloadLibrary`, `DownloadUtil`. Novos: `DownloadAttemptLedger`, `LinearResume`.
- **Busca em FLAC (`flaccore`):** `FlacStreamRegistry`, `QbdlxStreamResolver`, `QbdlxQobuzSource`, `QbdlxCredentialStore`, `CommunityStreamResolver`, `CommunityLosslessSource`. Novo: `LosslessLookupException`.
- **Áudio:** `AudioSignalPathState`, `MusicService`, `ServiceConfigCollector`, `PlayerConnection`, `LocalFirstResolver`, `LocalAudioIndex`, `StreamPrefetcher`.
- **Backup e banco:** `BackupRestoreViewModel`, `FlacKvStoreImpl`, `MusicDatabase`. Novos: `RestoredBackup`, `RestoredDatabase`. O esquema do banco continua na versão 42.
- **Login e sessão:** `LoginViewModel`, `YouTubeLoginRepository`, `MusicServicePlayback`, `PlaybackAuthState` e os clientes do `core/innertube`.
- **Fluidez:** `App`. Novo: `ShaderCacheGuard`.
- **Interface:** 30 arquivos de tela receberam descrições de botões. `QobuzDownloadSection` também ganhou o aviso de disco cheio.
- **Testes novos:** `LinearResumeTest`, `DownloadAttemptLedgerTest`, `PlaylistRetryTest`, `OutputSignalTruthTest`, `RestoredBackupTest`, `RestoredDatabaseTest`, `LoginViewModelTest`, `PlaybackAuthStateTest`, `ShaderCacheGuardTest`.

A pasta `desktop/` não foi tocada.

## 8. Correções

Estão na tabela da seção 6, uma por linha.

## 9. Funcionalidades preservadas

Nenhuma função foi retirada. Continuam no código e compilando: FLAC local e Hi-Res, Áudio Puro, DAC USB, equalizador, crossfade, gapless e Automix, fila, letras, Android Auto, Bluetooth, widgets, downloads em FLAC, conversão de playlists do Spotify e do YouTube Music, **YouTube Music em Opus/AAC** e IA com Gemini e OpenRouter Free.

Nada do que foi removido antes voltou. A obtenção de credenciais do Qobuz e a verificação do Monochrome foram mantidas como estavam, sem ampliação.

## 10. Código morto removido

Cada item foi conferido por busca global antes de sair e pode ser recuperado pelo git:

- 9 textos do Modo Carro sem uso, em inglês e português;
- funções `LocalAlbumsGrid`, `LocalArtistsGrid` e `statToPeriod`;
- classes `ListeningSummary`, `SpotifySavedAlbum` e `SpotifyToken`;
- imagens `bookmark.xml`, `fast_forward.xml` e `integration.xml`;
- constantes de download sem uso e o limite de bateria que não limitava nada.

Mantidos, embora só os testes usem: `UpdateContract` e três funções auxiliares do crossfade.

## 11. Otimizações

- Retomada de download preserva o que já foi baixado (D2) e não repete download com disco cheio (D5).
- A tela de login não tenta mais concluir o login a cada meio segundo com cookies de visitante. No celular, o registro mostrou 23 tentativas inúteis em uma só visita à tela.
- Nenhum ganho de velocidade geral é afirmado: não houve medição comparando antes e depois.

## 12. Resultados dos testes

Portão oficial do projeto na versão 2.0.69, com todas as alterações:

| Módulo | Testes | Falhas | Ignorados |
|---|---|---|---|
| `:app` (GmsMobileUniversal) | 1.229 | 0 | 21 |
| `:flaccore` | 160 | 0 | 0 |
| `:spotifycore` | 90 | 0 | 1 |
| `:core:innertube` | 30 | 0 | 1 |
| `:database` | 23 | 0 | 0 |
| **Total** | **1.532** | **0** | **23** |

Uma versão intermediária de depuração também foi instalada no emulador por cima da 2.0.45, com sucesso.

## 13. Resultados dos builds

| Build | Resultado |
|---|---|
| Portão oficial: testes e APK de depuração (`gmsMobileUniversal`) | `BUILD SUCCESSFUL in 4m 16s` |
| Release com R8 (`:app:assembleGmsMobileUniversalRelease`) | `BUILD SUCCESSFUL in 4m 28s`, sem classes ausentes |
| Portão completo da Fase 5, com as 20 variantes | Não executado (veja a seção 15) |
| Lint completo no código alterado (`:app:lintGmsMobileUniversalDebug`, com 8 GB) | Concluído. Marca 162 itens como erro e 458 como aviso, mas não barra o build |

### Release 2.0.69 no emulador

A release com R8, assinada com a chave de teste, foi instalada do zero no emulador (Android 15). Emulador não substitui teste em aparelho.

| Teste | Resultado |
|---|---|
| Abrir o app | 1,5 s |
| Tutorial inicial | Concluído. O link aberto durante o tutorial tocou no fim |
| Tocar do YouTube | A posição avançou e a fila automática montou 51 músicas |
| Abrir o login do YouTube e sair sem entrar | Nenhum erro 401 |
| Baixar do YouTube Music (Opus/AAC) | Concluído |
| Arquivos locais | 4 FLACs encontrados, reprodução funcionando |
| Falhas do app | Nenhuma |

O download em FLAC não foi testado, porque pede uma conta Qobuz. A atualização por cima da 2.0.68 oficial também não: a chave oficial só existe no GitHub.

## 14. Testes em dispositivos reais

Aparelho: Galaxy S25+ (`SM-S936B`), Android 17 (API 37), 12 GB de RAM. Foi usado o APK de depuração, instalado como app separado (`com.zeromage.zeroplayer.debug`). O app principal do usuário não foi alterado.

| Teste | Resultado |
|---|---|
| Abrir o app do zero | 1,2 s (versão de depuração) |
| Tutorial inicial, Home e busca | Funcionaram |
| Tocar uma música da busca | Som em 1,2 s |
| Tocar com a tela apagada por 25 s | A posição avançou o mesmo tempo que o relógio, sem falhas de áudio |
| Pausar e retomar por comando de mídia | Funcionou |
| Rolagem da Home | 916 quadros, 5% com atraso, metade em até 9 ms (versão de depuração) |
| Memória tocando com a tela apagada | 509 MB (versão de depuração) |
| Falhas do app | Nenhuma |

Confirmação de L1, com o dado ruim já gravado no aparelho:

| | Antes da correção | Depois da correção |
|---|---|---|
| Erros HTTP 401 ao abrir | 5 | 0 |
| Home carregada | 0 de 2 | 2 de 2 |
| Fila automática | Pedido recusado com 401, "próximo" não trocava de faixa | 51 músicas, "próximo" trocou nas duas tentativas |

O celular bloqueou durante o teste. Por isso, a tela do player, a fila, as letras e os ajustes não foram vistos.

**Não testado no celular:** download em FLAC, playlists de 100, 300 e 500 faixas, saída bit-perfect com DAC USB, Bluetooth, Android Auto, equalizador, crossfade, Modo Carro, IA, exportar e restaurar backup, e entrar em contas de verdade. Também não houve teste em aparelho de 6 GB ou com Android 10.

## 15. Pendências

1. Testar no celular o que está listado como não testado, começando por download em FLAC e playlist grande.
2. Fazer uma ida e volta completa de backup.
3. Descrever os 11 botões que faltam (U2): andamento e tom, idioma da tradução, expandir download, busca de downloads, cadeado da playlist e filtro da busca.
4. Mover para `strings.xml` os textos fixos (U3): `LibraryCheckSection`, `ShowMediaInfo`, `SmartPlaylistScreen` e avisos de download de playlist.
5. Tratar os 162 itens que o lint marca como erro. A maioria é leitura de texto pelo contexto em telas Compose. Os que poderiam causar falha foram conferidos e não têm efeito.
6. Rodar o portão completo da Fase 5 (`testDebugUnitTest assembleDebug assembleRelease`). As 20 variantes estouram a memória do KSP neste computador.

## 16. Riscos conhecidos

- **Serviços de terceiros:** Qobuz, servidores comunitários e YouTube mudam sem aviso. As correções fazem o app reagir melhor, mas não garantem disponibilidade.
- **Login que falha no meio:** a sessão nova fica em memória até o app reiniciar, mesmo que a tentativa não termine. Visto na leitura do código, não reproduzido.
- **Correções sem teste direto:** D2, D6, D7, D11, D13, A2, A5, S1 e U1 dependem de teste em aparelho. F1 tem teste, mas não foi visto agindo em um arquivo real.

## 17. Sugestões futuras

1. Teste automático com servidor local que simule 429, 5xx, queda no meio e troca de arquivo durante um download.
2. Medição de rolagem e abertura com Macrobenchmark em um aparelho de 6 GB.
3. Lint com 8 GB de memória como parte do portão, corrigindo os itens antigos aos poucos.
