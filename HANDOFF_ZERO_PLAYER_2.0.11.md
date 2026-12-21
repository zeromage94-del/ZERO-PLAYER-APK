# Zero Player: passagem de trabalho completa (até a 2.0.11)

Escrito em 14/12/2026 para outro agente de código continuar o projeto sem acesso à conversa anterior.

**Se houver conflito, este documento vale mais que os relatórios antigos do repositório** (lista na seção 13). Vários deles ainda dizem que a IA usa OpenAI ou que o app está na 2.0.4. O código vale mais que este documento.

## Resumo

| Item | Situação |
|---|---|
| Versão publicada | 2.0.11 (`versionCode` 40), de 13/12/2026 |
| Branch | `main`, commit `6c291f04`. Nada pendente de commit no código |
| Repositório | `zeromage94-del/ZERO-PLAYER-APK` no GitHub, **público** |
| Último portão de testes | 1109 testes, 0 falhas, 23 pulados |
| Testado em aparelho | Galaxy S25+, com Android 17 e contas reais de YouTube Music, Spotify e Qobuz |
| Falha grave conhecida | Nenhuma na 2.0.11 |
| Maior risco | O YouTube e o Spotify mudam sem aviso. As falhas graves da 2.0.7 vieram disso |
| O que falta | Seções 7 (defeitos e limites), 8 (não testado) e 12 (próximos passos) |

## 1. Regras obrigatórias

Estão em `CLAUDE.md`, na raiz. Leia o arquivo antes de editar qualquer coisa.

- **Missão:** downloads reais em FLAC com o token Qobuz do próprio usuário; conversão de playlists do Spotify e do YouTube Music para FLAC; player de 24 bits em Áudio Puro, sem alterar o som quando os efeitos estão desligados.
- **Opção YouTube Music (Opus/AAC):** tem de continuar sempre visível e funcionando no download.
- **IA:** somente os modelos gratuitos do OpenRouter.
- **Escopo:** faça só o que foi pedido. Sem refatoração, proteção ou mudança extra. Na dúvida, pergunte antes.
- **Honestidade:** nunca simule teste, build ou resultado. Só declare aprovado o que rodou de verdade.
- **Git:** nunca rode `git push`, `git reset --hard` ou force-push sem autorização explícita. Cada publicação precisa de um novo "sim"; a autorização da 2.0.11 já foi usada.
- **Integrações removidas:** nunca reintroduza Discord, Last.fm, ListenBrainz, Tidal, Shazam, Canvas, MusicTogether/Party, Addons, Stage ou AOD.
- **Exclusão de código:** antes de apagar arquivo, classe ou chave, procure referências em todo o projeto (Hilt, XML, ProGuard, rotas). Nunca apague `desktop/` sem autorização.
- **Portão de qualidade:** seção 10, antes de cada commit.

Combinados com o dono, além do `CLAUDE.md`:

- **Aparelho do dono:** nunca desinstale o app `com.zeromage.zeroplayer` nem limpe os dados dele. Instale só por cima (`adb install -r`) e só um APK com a assinatura oficial.
- **Arquivos de música:** nunca apague nada do celular sem um "sim" específico. O botão "Apagar todas as músicas baixadas" é do dono; não confirme por conta própria.
- **Configurações do celular:** não mude Wi-Fi, volume ou outra opção sem pedir.
- **Contas:** não faça nada que altere as contas de YouTube ou Spotify (curtir, inscrever, apagar).
- **Segredos:** não digite, mostre nem grave senhas, tokens, cookies ou chaves.
- **Teste de verdade:** o dono pediu testes no aparelho e no app final com contas logadas, não só em app de teste vazio.
- **Commits:** em inglês, formato `tipo(escopo): descrição`. Nunca use `git add -A` na raiz, porque há documentos do dono sem commit.
- **Licença:** mantenha os cabeçalhos GPL-3.0, inclusive os créditos a `MuwMx/YumaPlayer`.

## 2. Como ler as comprovações

| Termo | Significado |
|---|---|
| **S25** | Visto funcionando no aparelho real |
| **Teste automático** | Coberto por teste unitário, não visto no aparelho |
| **Só código** | Implementado e compilado, sem teste próprio |
| **Não testado** | Ninguém confirmou |

## 3. O projeto

| Item | Valor |
|---|---|
| Pacote | `com.zeromage.zeroplayer` (Canary usa `.canary`; Debug usa `.debug`) |
| Namespace do código | `moe.rukamori.archivetune` |
| Linguagem e UI | Kotlin 2.4.0, Jetpack Compose 1.12.0-beta02 |
| Bibliotecas | Media3 1.10.1, Hilt 2.60, Room 2.8.4, Ktor 3.5.1, Navigation 2.9.8, Coil 3.5.0, WorkManager |
| Build | Gradle 9.6.1, AGP 9.2.1, Java 21 |
| SDK | `minSdk 26`, `targetSdk 35`, `compileSdk 37` |
| Variantes | `gms`/`foss` × `mobile`/`tv` × `universal`/`arm64`/`armeabi`/`x86`/`x86_64` |
| Banco | Room `song.db`, versão 42 |

**Módulos ativos:** `:app`, `:designsystem`, `:database`, `:core`, `:core:innertube`, `:core:audio-dsp`, `:lyrics:lrclib`, `:lyrics:unison`, `:lyrics:youlyplus`, `:spotifycore`, `:flaccore`, `:moriextractor`, `:morideobfuscator`, `:morideobfuscator-quickjs`, `:cipher-api`. A pasta `desktop/` existe, mas não foi trabalhada nestas versões.

### Onde fica cada coisa

`A/` significa `app/src/main/kotlin/moe/rukamori/archivetune/`.

| Assunto | Arquivos principais |
|---|---|
| Serviço de reprodução | `A/playback/MusicService.kt`, `A/playback/PlayerConnection.kt` |
| Áudio de 24 bits | `A/playback/audio/PrecisionSink.kt`, `A/playback/audio/PureSound.kt` |
| Áudio do YouTube (caminho rápido VISIONOS e clientes alternativos) | `A/utils/resolver/fetcher/VisionOsFastPathResolver.kt`, `A/utils/resolver/fetcher/PlaybackFallbackLadderResolver.kt`, `A/playback/recovery/StreamErrorRouter.kt` |
| Uso do arquivo baixado | `A/playback/resolvers/LocalFirstResolver.kt`, `A/playback/resolvers/LocalAudioIndex.kt` |
| Fila salva | `A/playback/queue/PersistedQueueJson.kt`, `A/playback/queue/LegacyQueueReader.kt` |
| Downloads do YouTube Music | `A/download/ExoDownloadService.kt`, `A/download/DownloadUtil.kt` |
| Downloads do Qobuz | `A/download/FlacDownloadWorker.kt`, `A/download/FlacDownloader.kt`, módulo `flaccore/` |
| Pastas e busca de arquivos | `A/download/DownloadStorage.kt`, `A/download/LibraryCheck.kt` |
| Limpeza de downloads (2.0.11) | `A/download/DownloadCleanup.kt`, `A/ui/screens/settings/storage/DownloadCleanupSection.kt` |
| Etiquetas | `A/download/FlacMetadataWriter.kt`, `A/download/Mp3TagWriter.kt` |
| Download de playlists | `A/download/PlaylistDownloadCoordinator.kt`, `A/ui/screens/playlist/download/` |
| Tela Downloads | `A/ui/screens/downloads/DownloadLibraryScreen.kt`, `A/viewmodels/DownloadLibraryViewModel.kt` |
| Escolha da gravação no Qobuz | `flaccore/src/moe/rukamori/archivetune/flaccore/qobuz/QobuzCandidateMatcher.kt` |
| Escolha da gravação para o Spotify | `spotifycore/src/com/muwmx/yuma/spotify/matching/SpotifySearchScorer.kt`, `A/spotify/` |
| IA | `A/ai/AiTextService.kt`, `A/ai/OpenRouterCredentialStore.kt` |
| Links e rotas | `A/ui/navigation/MainIntentRouter.kt`, `A/ui/navigation/OpenRoute.kt`, `A/ui/navigation/SettingsRoutes.kt` |
| Backup | `A/storage/BackupRestoreViewModel.kt` |
| Banco e migrações | `database/src/main/kotlin/moe/rukamori/archivetune/db/MusicDatabase.kt` |
| Log do app | `A/utils/GlobalLog.kt` |
| Publicação | `.github/workflows/release.yml` |

## 4. O que foi feito, versão por versão

A lista completa sai com `git log --format='%h %ad %s' --date=short`. As mensagens desde a 2.0.4 explicam causa e correção.

### Antes da 2.0.0 (até 08/12/2026)

As publicações de 1.3.0 a 1.9.0 estão no GitHub. O commit da 1.9.1 existe, mas ela não aparece entre as versões publicadas. Destaques:

- **1.4.4:** downloads pelo Qobuz com vários App Secrets em rotação. O app passou a recusar gravações diferentes da pedida (ao vivo, remix, acústica, karaokê).
- **1.6.0 e 1.7.0:** modo Áudio Puro, cache de letras da IA, sincronização por Wi-Fi local, verificação de integridade e perfis de áudio por aparelho.
- **1.8.0:** motivos de falha nos downloads, segredos ocultos no log, prévia de duplicatas e marca Zeromage.
- **1.9.0:** busca FTS4, playlists inteligentes, AutoEQ, editor de informações da música e diagnóstico da saída de áudio.
- **1.9.1:** download FLAC em partes paralelas e correção do login do Google.

### 2.0.0 (08/12/2026, `8876f2e1`)

Remoção de módulos sem uso e correções na retrospectiva.

### 2.0.1 (11/12/2026): auditoria em 5 fases

| Fase | Commit | Resultado |
|---|---|---|
| 1 | `bde3c642` | Rotas de Integrações, migração do banco, fila em JSON, permissões e manifesto |
| 2 | `3131a16c` | Downloads do Qobuz e do YouTube refeitos, gravação em `Music/ZeroPlayer`, três formatos sempre visíveis |
| 3 | `dbf2026b` | FLAC de 24 bits por FFmpeg dentro do app, `PrecisionSink`, USB DAC e Áudio Puro |
| 4 | `c36eb179` | IA com chave cifrada, proteção dos shaders, espera do Spotify no erro 429, limpeza de código morto |
| 5 | `f1a104be` | Áudio Puro não reduz mais FLAC de 24 para 16 bits |

A descrição de cada item está em `AUDITORIA_COMPLETA_100_ZERO_PLAYER.md`.

### 2.0.2 a 2.0.4 (11 e 12/12/2026)

- **2.0.2 (`6d930fa0`):** os APKs FOSS eram publicados com a assinatura errada.
- **2.0.3:**
  - `ce9a5cf2`: recupera a fila gravada pela 2.0.0 ou anterior.
  - `cf7e6ac8`: a migração do banco para a versão 42 falhava.
  - `19ffb954`: a notificação de download atualiza no máximo uma vez por segundo.
  - `721d2abb`: módulos apagados saíram do workflow de testes.
- **2.0.4 (`cb4f2854`):** o app fechava com músicas do Spotify gravadas como correspondência de si mesmas.

### 2.0.5 (12/12/2026, `04484995`)

- `2cbe6aab`: músicas do Spotify já baixadas tocam do arquivo, mesmo sem internet.
- `1180f839`: dois formatos de áudio não se misturam mais no mesmo cache.
- `917d7755`: downloads do YouTube tentam outro caminho no erro 403 e fazem pausas.
- `201bd068`: abertura, backup e restauração seguros do `song.db`.
- `4bc1a190`: o login do Spotify não apaga mais a sessão do YouTube.
- `bd215012`: músicas do Qobuz tocam pela tela Downloads.
- `f9347ff2` e `f8d9d5b9`: cancelar encerra todas as filas e mantém o que já foi baixado.
- `0aa4099f`: sem sessão do Spotify, o app volta ao Início padrão.
- `36025ae3`: segredos sem uso no CI e módulos de letras apagados foram removidos.

### 2.0.6 (13/12/2026, `ed39ffbc`)

- `54aa2969` e `bc898ecc`: IA trocada de OpenAI para OpenRouter Free, com limite de 60 segundos por tentativa.
- `40cd7d3c`: música já baixada é reconhecida em playlists de outras pessoas, no Spotify e na busca.
- `291b7903`: FLAC e MP3 320 com etiquetas completas.
- `811d5904`: partes diferentes de uma música, como "Pts. I-V" e "Pts. VI-IX", não se confundem mais.
- `39f4e89e`, `bf805399` e `7e93b306`: troca de formato, cancelamento e painel da playlist.
- `f8c3bdb7`: tela Downloads refeita e gravação em `Music/ZeroPlayer` quando a pasta escolhida falha.
- `aeda3639` e `3e609d32`: playlists longas mais rápidas e telas fluidas durante downloads.
- `92a32a6c` e `861a651e`: taxa de quadros alta e estável no player.
- `17c36e90`: widgets refeitos, sem atualização a cada segundo.
- `130cdf8e`: troca para fone Bluetooth sem reiniciar o áudio.
- `27881f75`: menos pedidos de letras com erro.
- `ed86b32e`: os registros de desempenho funcionam na versão publicada.
- `1b344516`, `fa41ef24` e `75308072`: transições, barra de navegação e tempo da música pausada.

### 2.0.7 (13/12/2026, `331cade3`)

- `4e10859d`: **segurança.** O backup sem dados de conta ainda levava o token e o segredo do Qobuz, a chave da IA e as contas do YouTube. Backups feitos antes da 2.0.7 podem conter esses dados e não devem ser compartilhados.
- `5ec8ccbc` e `8c8c49bc`: cada download que falha mostra o motivo.
- `42a2fb45`, `d14bd633`, `a38bf8a8` e `8e506d2d`: textos e ícones legíveis no tema claro e sobre capas brancas.
- `9293e01c`, `0cc4992b` e `3a9958c8`: títulos longos e a borda da retrospectiva não animam mais sem parar.
- `37445009`: o player fecha por completo ao abrir álbum ou artista.
- `cf41cf51`: um widget recém-adicionado mostra a música atual.
- `fb350269`: "Pausar histórico de pesquisa" passou a funcionar.
- `e74c351c` e `5076f621`: atualização no canal Canary e textos das configurações.

### 2.0.8 (13/12/2026, `aa5fcd1d`): correção das falhas graves

A 2.0.7 foi descrita pelo dono como "totalmente quebrada". As causas foram reproduzidas no aparelho dele.

- `83181f2f`: o Spotify passou a recusar (429) a API antiga, e o app congelava todas as chamadas por 48 a 60 segundos. As esperas agora são separadas.
- `e8f78018`: o YouTube recusa alguns identificadores de visitante, e nada tocava (403). O app agora pede outro.
- `8fec4c14` e `d541762a`: links do Spotify tocavam karaokê ou cover, ou não achavam a música. A busca começa sem a conta e aceita versões remasterizadas.
- `befbe1a6`: uma sincronização com falha podia apagar playlists e curtidas locais.
- `b7aaa7c8`: o Início recarrega depois do login no YouTube.

### 2.0.9 (13/12/2026, `e3d3fb83`)

- `1ecc8770`: pular pelo fone ou pela notificação depois de um erro volta a tocar.
- `c4339dd8`: no erro 403, até três novas tentativas com outros clientes do YouTube.
- `ff50e55e`: o app fechava ao abrir o link de uma playlist sobre outra.
- `b6f424a9`: com Hi-Res escolhido, músicas que só existem em 16 bits eram baixadas de novo.
- `20de1858` e `133cb373`: "0 músicas" no Início, data do álbum e busca com espaço no fim.
- `93d9dc05`: o log guarda o motivo de uma falha de reprodução.
- `dd3f5670`: teste diário do YouTube e do Spotify no GitHub. Os ajustes seguintes são `18f27c2e`, `420882b9`, `80d5b8b9` e `ac0ba165`.
- `0f7c706d`: o portão passou a incluir os testes do Spotify, do YouTube e do FLAC.

### 2.0.10 (13/12/2026, `ecb115a6`)

- `afb1c295`: o app não reconhecia a pasta quando o nome do álbum vinha com outras maiúsculas. Com duas cópias na pasta, olhava só a primeira. Nos dois casos, baixava a música de novo.

### 2.0.11 (13/12/2026, `6c291f04`)

- `819124d3`: com cópias de 16 e 24 bits, o app toca a melhor.
- `9fbaadaf`: dois botões em Configurações > Armazenamento, "Excluir duplicatas inferiores" e "Apagar todas as músicas baixadas".

## 5. O que foi removido

- **Módulos:** `addons/`, `canvas/`, `lastfm/`, `shazamkit/`, `tidalsync/`, `lyrics/betterlyrics/`, `lyrics/kugou/` e `lyrics/simpmusic/`.
- **Recursos:** Discord, Last.fm, ListenBrainz, Tidal, Shazam, Canvas, Music Together, Addons, Stage, AOD, OpenAI e outros provedores de IA.
- **Permissões:** gravação de áudio e serviço de microfone.
- **Preferências:** 85 chaves ligadas a esses recursos.

**Citações que restam e por quê:**

| Onde | Situação |
|---|---|
| `A/storage/BackupRestoreViewModel.kt` | Cita chaves antigas para tirar credenciais do backup. Não apague sem analisar |
| `spotifycore/` | Só comentários citam Tidal. Não há código ativo |
| `.claude/skills/auditoria-zero/SKILL.md` e `.agents/` | Ainda citam OpenAI como regra. **Estão desatualizados**; vale o `CLAUDE.md` |
| `.github/workflows/release.yml` | Cita OpenAI nas notas de versões antigas, o que está correto |

## 6. O que foi testado

### Testes automáticos

| Versão | Testes | Falhas | Pulados |
|---|---|---|---|
| 2.0.6 | 956 | 0 | 21 |
| 2.0.7 | 964 | 0 | 21 |
| 2.0.8 | 1072 | 0 | 21 |
| 2.0.9 | 1094 | 0 | não anotado aqui |
| 2.0.10 | 1097 | 0 | 23 |
| 2.0.11 | 1109 | 0 | 23 |

Parte do aumento na 2.0.8 e na 2.0.9 vem de módulos que antes não entravam no portão. Os 21 pulados mais antigos são testes de áudio e automix.

### No S25, com contas reais

| Assunto | Versão | Resultado |
|---|---|---|
| Playlist de 313 músicas pelo YouTube | antes da 2.0.6 | 308 baixadas em menos de 2 minutos. Das 5 falhas, 2 exigiam login e 3 não foram encontradas |
| FLAC, MP3 320 e YouTube | 2.0.6 | Os três baixam. FLAC e MP3 saem com etiquetas |
| Música baixada em playlist alheia | 2.0.6 | Reconhecida e tocada do arquivo |
| Tradução de letras por IA | 2.0.6 | Funcionou em 9 segundos, com chave real do OpenRouter |
| Widgets | 2.0.7 | Os 8 funcionam, vistos num app temporário |
| Fone Bluetooth real | 2.0.7 | Som por 30 segundos sem falha, segundo a medição do Android |
| Início do Spotify | 2.0.8 | De cerca de 50 segundos para 3 a 4 |
| Playlist de outra pessoa | 2.0.8 | 19 de 19 músicas tocaram. Antes, 5 de 7 davam erro 403 |
| Links de músicas do Spotify | 2.0.8 | 11 de 11 tocaram a gravação certa |
| Links de playlists e álbuns um sobre o outro | 2.0.9 | 12 links sem fechar o app |
| Melhor cópia | 2.0.11 | A mesma música passou de 44,1 para 96 kHz |
| Excluir duplicatas inferiores | 2.0.11 | 372 arquivos (5 GB) apagados com autorização. Cada música manteve um FLAC |
| Versão final publicada | 2.0.11 | Instalada por cima, abre, toca e mostra os dois botões. Nenhum fechamento |

Os testes de cada versão foram feitos em builds de teste ou na versão publicada. Eles não foram todos repetidos nas versões seguintes.

### Publicação

Os 4 APKs da 2.0.11 (`gms` e `foss`, `arm64` e `universal`) têm a assinatura oficial. Os workflows de Release e Lint passaram.

### Teste diário no GitHub

Está agendado para 09h17 UTC (06h17 em Brasília), no `service_check.yml`. Confere a busca do YouTube e as consultas do Spotify.

- **Última execução vista:** manual, em 13/12/2026, aprovada. Ela rodou na branch de teste.
- **Agendamento ainda não comprovado:** em 14/12/2026, às 12h28 UTC, a execução das 09h17 não tinha aparecido. O workflow está ativo, e o GitHub costuma atrasar agendamentos; outro workflow agendado do repositório roda normalmente. Confira nos próximos dias.
- **Limite importante:** o YouTube pede login às máquinas do GitHub, então o teste **não confere se a música toca**. Um erro 403 como o da 2.0.7 não seria avisado. No computador do dono, o mesmo teste tocou 5 de 5 músicas.

## 7. Defeitos e limites conhecidos

### Defeitos vistos e não corrigidos

1. **"Remover todos os downloads do Qobuz" pode errar a marcação.** `QobuzDownloadLibrary.remove` chama `FlacDownloader.deleteFlac` e tira a marca de "baixada" sem conferir se o arquivo saiu. Para o Android, arquivos de uma instalação anterior do app não têm dono, e a exclusão direta é recusada. O `DownloadCleaner`, da 2.0.11, já trata esse caso com o aviso do sistema e serve de modelo. Visto no código, não reproduzido.
2. **Quarentena da verificação da biblioteca.** `LibraryScanner.quarantine` move arquivos com `renameTo`, que pode falhar pelo mesmo motivo. Não testado.
3. **Volta aos 24 bits.** Ao desligar um efeito no meio da faixa, a saída só volta a 24 bits na faixa seguinte. Vem de uma anotação da 2.0.4 e não foi conferido de novo.
4. **Erros de shader no S25.** O registro do sistema mostrava `AdrenoVK-0: Shader compilation failed` desde a primeira tela, antes da 2.0.6. A causa não foi achada, e não se sabe se afeta a fluidez.
5. **Link com a tela bloqueada.** Um link do Spotify enviado logo depois de abrir o app, com a tela bloqueada, falhou uma vez. Com a tela desbloqueada, funcionou.

### Limites

- **Melhor cópia:** a comparação não acontece para músicas já registradas numa pasta escolhida pelo usuário. Funciona na pasta padrão.
- **Botões de limpeza:** só mexem em `Music/ZeroPlayer` e `Music/YumaPlayer`. Uma pasta antiga, `Download/Zeroplayer`, não é tocada; no aparelho do dono ela tem 395 arquivos e 15 GB. As pastas de álbum vazias ficam.
- **Duplicatas com duração diferente ou desconhecida:** ficam de fora de propósito.
- **Spotify, faixas tocadas recentemente:** a lista pode não aparecer, porque o Spotify recusa a consulta. O painel "Tocadas recentemente" funciona.
- **Arquivos antigos:** só ganham etiquetas se forem baixados de novo.
- **Bloqueio do YouTube:** muitos lotes grandes em sequência provocam a verificação de robô. Não repita testes assim.
- **Músicas restritas:** algumas exigem login no YouTube e falham sem ele.
- **FOSS 2.0.0 e 2.0.1:** é preciso fazer backup, desinstalar e instalar de novo, porque a assinatura mudou.

## 8. O que não foi testado

| Item | O que falta |
|---|---|
| "Apagar todas as músicas baixadas" | Só o aviso foi aberto e cancelado. Usa a mesma forma de apagar do botão de duplicatas, que funcionou |
| Download de uma playlist real na 2.0.10 ou mais nova | Confirmar que não surgem novas cópias "(1)" |
| Pular depois de um erro de reprodução | Só teste automático |
| Troca de cliente do YouTube no erro 403 | Só teste automático. Nenhuma música falhou durante os testes |
| Motivo da falha no log do app | Só o texto tem teste automático |
| Início recarregando depois do login no YouTube | Só teste automático |
| USB DAC | Volume, taxa de amostragem e saída direta |
| Pasta escolhida pelo usuário e cartão SD | Gravação, fallback e limpeza em aparelho real |
| Sincronização por Wi-Fi | Com um computador de verdade |
| Atualização pelo próprio app | Concluir a instalação |
| Android 8 a 11 | Retomada automática de downloads e os botões de limpeza |
| APKs de TV, `armeabi`, `x86` e `x86_64` | Nunca abertos. O Release não publica esses |
| APKs FOSS da 2.0.11 | Assinatura conferida, instalação não |
| Teste diário agendado no GitHub | Nenhuma execução automática vista ainda |
| `desktop/` | Não trabalhado nestas versões |

## 9. Cuidados ao alterar o código

- **Banco, próxima versão (43):** a migração precisa remover `index_playlist_browseId`, como faz `MIGRATION_41_42`. Exporte o esquema e amplie `MusicDatabaseMigrationTest`.
- **`UniversalMigration`:** não use para as versões 33 a 35 nem 38 a 41. Elas têm migrações explícitas.
- **IDs provisórios do Spotify:** `spotify:<id>` nunca pode ser gravado como `youtubeId` em `spotify_match` nem devolvido por `SpotifyPlaceholders.resolve`. Isso causou o fechamento corrigido na 2.0.4.
- **Fila antiga:** não apague `LegacyQueueReader`, os arquivos `.ser` de teste nem a regra de `MediaMetadata` no ProGuard.
- **Media3:** `ExoDownloadService` copia o valor da constante privada `ACTION_RESTART`. `nextlib-media3ext` precisa ser da mesma versão do Media3.
- **Efeitos de áudio:** um efeito novo precisa entrar em `HiResIncompatibleBlockers`, em `PureSound.kt`. Sem isso, não funciona em 24 bits.
- **R8:** não grave em disco o nome de classes. Use JSON com `kotlinx.serialization`.
- **Log na versão publicada:** o R8 remove `Timber.v`, `Timber.d` e `Timber.i`. Só `w` e `e` chegam ao log do app.
- **Arquivos de outra instalação:** o Android não deixa o app apagar nem sobrescrever direto. Use `MediaStore.createDeleteRequest`.
- **Pastas e maiúsculas:** o armazenamento do Android ignora maiúsculas, então compare caminhos sem diferenciar.
- **Spotify:** `api.spotify.com` responde 429 ao token do site. Use as consultas GraphQL e mantenha as esperas separadas.
- **YouTube:** não fixe o identificador de visitante nem confie num único cliente.

## 10. Compilar e testar no Windows

Defina o SDK:

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
```

Portão obrigatório antes de cada commit:

```powershell
.\gradlew.bat :spotifycore:test :core:innertube:test :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug --max-workers=2 "-Dorg.gradle.jvmargs=-Xmx6g -XX:MaxMetaspaceSize=1g" "-Pkotlin.daemon.jvmargs=-Xmx6g"
```

- `assembleDebug` na raiz compila 20 variantes e estoura a memória.
- `testDebugUnitTest` na raiz não roda os testes do `:app`.
- O portão completo da Fase 5 é `.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease`. Levou 2h53 com memória limitada e uma tarefa por vez.
- O Release local usa a chave de debug e **não instala por cima** do app oficial.

## 11. Publicar e instalar

### Publicar uma versão

1. Aumente `versionCode` e `versionName` em `app/build.gradle.kts`. A próxima usa `versionCode` 41.
2. Escreva as notas em `.github/workflows/release.yml`, no bloco `ZERO_NOTES_EOF`, e mude o título da versão anterior para "Da versão X".
3. Rode o portão e faça o commit.
4. **Com autorização explícita do dono**, faça o push para a `main`. O push que altera `app/build.gradle.kts` dispara a publicação.
5. Baixe os 4 APKs e confira a versão e a assinatura. O SHA-256 do certificado oficial é `4e83b409777b890781a3794e578bf20199ee32046753edfba60eb0199ffec970`.

### Testar no aparelho antes de publicar

A chave oficial só existe nos segredos do GitHub. Para testar por cima do app do dono, peça autorização, envie o código à branch de teste `fix/spotify-429` e rode o `build.yml` nela. Nada é publicado como versão, mas o código fica visível, porque o repositório é público. A branch já tem histórico próprio: junte as mudanças com um commit de merge, sem force-push.

Depois, confira o certificado do APK baixado e instale por cima:

```powershell
adb install -r caminho\do\app.apk
```

### Branches

| Branch | Uso |
|---|---|
| `main` | Única linha ativa |
| `origin/fix/spotify-429` | Builds de teste assinados |
| `fix/auditoria-completa-v2`, `fix/foss-release-signing`, `fix/known-issues`, `fix/open-issues-v2.0.4`, `fix/spotify-self-match` | Locais, já incorporadas à `main` |
| `claude/*` e `feat/yumaplayer-rc4-integration` | Remotas e antigas |

## 12. Próximos passos sugeridos

São sugestões. Nenhuma foi pedida ainda, então confirme com o dono antes de começar.

1. Conferir se o teste diário rodou sozinho (seção 6).
2. Baixar uma playlist real na 2.0.11 e confirmar que não surgem cópias "(1)".
3. Corrigir o defeito 1 da seção 7, reaproveitando o `DownloadCleaner`.
4. Conferir a quarentena da biblioteca (defeito 2) com arquivos de uma instalação anterior.
5. Fazer o teste diário conferir também a reprodução. No GitHub o YouTube pede login; uma saída é rodá-lo no computador do dono.
6. Testar USB DAC, cartão SD e pasta escolhida pelo usuário.
7. Investigar os erros de shader do defeito 4, medindo antes se eles afetam a fluidez.
8. Atualizar os textos que ainda citam OpenAI em `.claude/skills/auditoria-zero/SKILL.md` e `.agents/`.

## 13. Outros documentos do repositório

| Arquivo | Para que serve |
|---|---|
| `CLAUDE.md` | Regras atuais. **Obrigatório** |
| `AUDITORIA_COMPLETA_100_ZERO_PLAYER.md` | Detalhe dos itens das 5 fases. As linhas citadas são da 2.0.0 |
| `CONTEXTO_COMPLETO_ANTIGRAVITY.md` | História até a 2.0.4, com as listas de arquivos apagados. Sem commit e desatualizado |
| `RELATORIO_V2.0.1_A_V2.0.3.md` | Relatório dessas versões. Sem commit |
| `AUDITORIA_ZERO_PLAYER.md`, `STATUS_E_PENDENCIAS.md`, `HANDOFF_PARA_OUTRO_AGENTE.txt` | Anteriores à 2.0.1. Só valor histórico |

## 14. Primeiros comandos do próximo agente

```powershell
git status
```

```powershell
git log -n 12 --oneline
```

```powershell
gh run list --workflow service_check.yml -L 5
```

O resultado esperado é a branch `main` no commit `6c291f04` ou mais novo, com apenas documentos sem commit na raiz. Se o teste diário tiver falhado, comece por ele: pode ser uma mudança no YouTube ou no Spotify.
