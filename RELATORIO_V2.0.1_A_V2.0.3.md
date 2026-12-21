# Relatório do Zero Player: v2.0.1 a v2.0.3

Período: 11 e 12 de dezembro de 2026. Versão atual: **v2.0.4** (versionCode 33), commit `0629d8de` na `main`. As seções 1 a 5 descrevem a v2.0.3; a v2.0.4 trouxe só a correção da seção 6.

Este relatório separa o que foi confirmado em teste, o que deu errado e o que nunca foi testado.

## Resumo

- As cinco fases da auditoria foram concluídas e quatro versões foram publicadas.
- Os quatro APKs da v2.0.3 têm a assinatura oficial. No emulador, atualizar da 1.4.9, da 2.0.0 e da 2.0.2 manteve a biblioteca e a fila.
- **Erro crítico corrigido:** no celular, a 2.0.2 fechou duas vezes com músicas do Spotify. A 2.0.3 tinha o mesmo erro, e a 2.0.4 corrige. Detalhes na seção 6.
- **Outra pendência:** baixar uma playlist com o APK oficial da v2.0.3 não foi confirmado. O YouTube bloqueou o último teste.
- A 2.0.3 e a 2.0.4 não foram testadas em celular físico; os logs recebidos são da 2.0.2. Qobuz, OpenAI e USB DAC também não foram testados com conta ou aparelho real.

## 1. O que foi feito

### Fases da auditoria (publicadas na v2.0.1)

As fases 1 a 4 já estavam commitadas quando a Fase 5 começou. O conteúdo delas abaixo vem dos commits; nem todo item foi testado em aparelho (veja a seção 4).

| Fase | Commit | Conteúdo |
|---|---|---|
| 1 | `bde3c642` | Rotas de integrações, banco v41 com índices e backup antes de atualizar, fila salva em JSON, permissão de microfone removida |
| 2 | `3131a16c` | Downloads em `Music/ZeroPlayer` sem escolher pasta, três formatos sempre visíveis, vários App Secrets do Qobuz, limite de pedidos |
| 3 | `dbf2026b` | FLAC decodificado por FFmpeg, saída 24-bit, volume do USB DAC, remoção do Stage |
| 4 | `c36eb179` | IA somente OpenAI com chave no Keystore, espera do Spotify no erro 429, busca sem acento, `targetSdk 35`, remoção de 8 módulos sem uso |
| 5 | `f1a104be` | Build completo, inspeção do APK e correção do Áudio Puro, que reduzia FLAC 24-bit para 16-bit |

### Versões publicadas

| Versão | Commit | Motivo |
|---|---|---|
| [v2.0.1](https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/tag/v2.0.1) | `35e9cd77` | Fases 1 a 5 |
| [v2.0.2](https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/tag/v2.0.2) | `5e6f563c` | Assinatura dos APKs FOSS |
| [v2.0.3](https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/tag/v2.0.3) | `8df48786` | Fila, banco, notificações e workflow de testes |
| [v2.0.4](https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/tag/v2.0.4) | `0629d8de` | Fechamento do app com músicas do Spotify |

### Correções da v2.0.3

| Problema | Causa | Correção | Commit |
|---|---|---|---|
| Fila perdida ao atualizar | O R8 renomeou as classes dentro do `queue.bin` antigo | Novo leitor que reconhece a fila pela estrutura | `ce9a5cf2` |
| Migração do banco falhava | O índice `index_playlist_browseId` não faz parte do esquema do Room | O índice é removido antes da validação e recriado depois | `cf7e6ac8` |
| Notificações demais no lote | O Media3 publicava uma a cada mudança de estado | No máximo uma por segundo | `19ffb954` |
| `unit_tests.yml` quebrado | Citava três módulos removidos | Módulos retirados do workflow | `721d2abb` |

## 2. O que deu certo

### Testes automáticos e builds

| Verificação | Resultado |
|---|---|
| Build completo da Fase 5 (20 Debug e 20 Release com R8) | `BUILD SUCCESSFUL` em 2h53 |
| Testes unitários antes da v2.0.3 | 909 testes, 0 falhas, 21 pulados |
| Portão do projeto antes do push da v2.0.3 | `BUILD SUCCESSFUL` |
| Workflows de release e lint da v2.0.3 | Passaram |
| Migração do Room em teste instrumentado (Fase 5) | 2 de 2 |

### Testes no emulador

| Teste | Versão testada | Resultado |
|---|---|---|
| GMS 1.4.9, 2.0.0 e 2.0.2 para a 2.0.3 | APK oficial | 100 músicas, playlist e fila mantidas, sem reparo do banco |
| FOSS arm64 2.0.2 para a 2.0.3 | APK oficial | 100 músicas, playlist e fila mantidas |
| FOSS arm64 e universal, instalação limpa | APK oficial 2.0.2 | Instalam e abrem |
| FLAC 24/96 | APK oficial 2.0.1 | Saída em float a 96 kHz |
| Velocidade 0,5x no meio da faixa | Build local Debug | Muda para 16-bit e volta para float |
| Lote de 100 músicas do YouTube Music | Build local Release da 2.0.3 | 100 de 100 em três rodadas; 99 e 98 em outras duas |
| Queda e retorno da rede durante o lote | Build local Release da 2.0.3 | Downloads retomados (98 de 100) |
| Cancelar pela notificação, com o app em segundo plano | Build local Release da 2.0.3 | Fila de download esvaziada e notificação removida |

### Notificações no lote de 100 músicas

| | v2.0.2 | v2.0.3 (build local) |
|---|---|---|
| Atualizações enviadas | 193 | 47 |
| Pico por segundo | 17 | 1 |
| Avisos de descarte do Android | 9 | 0 |

No APK oficial da v2.0.3, o pico também foi de 1 por segundo, sem descartes.

### APKs da v2.0.3

Os quatro usam o certificado `4e83b409777b890781a3794e578bf20199ee32046753edfba60eb0199ffec970`, o mesmo da 1.4.9.

| APK | SHA-256 |
|---|---|
| `app-gms-mobile-arm64-release.apk` | `92491be86f5beff4e8fd97879e1b32fec1818fc7c1833300a0be0e77c1326a8b` |
| `app-gms-mobile-universal-release.apk` | `b682d7b2e7c8ca0d450d454ebdc265e68d17c31b0774132d84c671edf2a07716` |
| `app-foss-mobile-arm64-release.apk` | `786c5950d3550ba801dc2d4834e8c5f4f66823f482da5c5a53cc153bebb108d0` |
| `app-foss-mobile-universal-release.apk` | `9b1fb141c83827127ca097049fb43ae0a54b59151ed4fd22100ed9717846ef2d` |

## 3. O que deu errado

### Ainda aberto

1. **O YouTube bloqueou o último lote.** No APK oficial da v2.0.3, nenhuma música terminou e 18 falharam. O erro registrado foi `YouTube playback bot detection blocked all stream clients`. A causa provável é o volume de testes: cerca de dez lotes da mesma playlist na mesma noite, sem login.
2. **Erro 403 sem causa confirmada.** Em uma rodada anterior, 21 downloads falharam, e o registro mostrava `Response code: 403`. Três repetições na mesma versão terminaram com 100 de 100. Pode ter sido o mesmo bloqueio, mas isso não foi confirmado.
3. **Falhas isoladas nos lotes.** Vários lotes terminaram com 1 ou 2 músicas com falha, inclusive na v2.0.2. A causa não foi investigada.

### Sem correção possível

1. **FOSS 2.0.0 e 2.0.1.** Esses APKs saíram com chave de teste ou sem assinatura. Quem instalou o FOSS arm64 precisa fazer backup, desinstalar e instalar a v2.0.3. Desinstalar apaga os dados do app.
2. **Fila antiga de quem passou pela 2.0.1 ou 2.0.2.** O app apagou o arquivo antigo nessas versões, então a fila não volta.

### Corrigido no caminho

| O que aconteceu | Como terminou |
|---|---|
| O primeiro build completo falhou após 51 minutos, por falta de memória | Passou com menos processos em paralelo e mais memória |
| A primeira correção do 24-bit quebrou o controle de velocidade | Corrigido antes do commit |
| A v2.0.1 foi publicada com os APKs FOSS defeituosos; o erro já existia na v2.0.0 e só foi visto depois da publicação | Corrigido na v2.0.2 |
| A v2.0.1 e a v2.0.2 saíram com perda da fila e falha na migração do banco; o reparo automático evitou perda da biblioteca no teste | Corrigido na v2.0.3 |

## 4. O que não foi testado

| Item | Situação |
|---|---|
| Celular físico | Testes só em emulador; há logs de um S25+ com a 2.0.2 (seção 6) |
| Qobuz: login e downloads em FLAC e MP3 320 | Sem conta nos testes |
| Gravação em `Music/ZeroPlayer` e em pasta escolhida | Não testada em aparelho |
| OpenAI: tradução e demais funções de IA | Sem chave; só a abertura da tela foi conferida |
| Spotify: login e conversão de playlist | Sem conta nos testes. A resposta ao erro 429 apareceu nos logs do celular |
| USB DAC | Sem aparelho |
| Pular silêncio e transições com saída 24-bit | Não testados em aparelho |
| Retomada automática de downloads no Android 8 a 11 | Código refeito na v2.0.3, sem teste |
| `unit_tests.yml` no GitHub | As mesmas tarefas passaram no PC; o workflow não rodou no GitHub |
| GMS arm64 oficial | Só assinatura, versão e alinhamento foram conferidos |
| FOSS universal da 2.0.3 | Só assinatura, versão e alinhamento foram conferidos; a 2.0.2 abriu no emulador |
| APKs de TV, armv7 e x86 | Compilados na Fase 5, nunca abertos |

**Limitação conhecida:** ao desligar um efeito no meio de uma faixa, a saída só volta para 24-bit na faixa seguinte.

## 5. Próximos testes, em ordem

Antes destes testes, atualize o celular para a 2.0.4 (seção 6).

1. Esperar algumas horas e baixar uma playlist pequena do YouTube Music no celular, com a v2.0.4.
2. Atualizar o celular por cima da versão atual e conferir biblioteca e fila.
3. Entrar no Qobuz, baixar uma faixa em FLAC e conferir se o arquivo aparece em `Music/ZeroPlayer`.
4. Tocar um FLAC 24-bit com o USB DAC e conferir a taxa mostrada no aparelho.
5. Entrar no Spotify e converter uma playlist curta.
6. Cadastrar a chave da OpenAI e traduzir uma letra.

## 6. Logs do celular (12/12/2026)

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
