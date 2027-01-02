# ZERO PLAYER: auditoria da interface e Design System

Base do estudo: commit `e2302ada`, versão 2.0.73. Os desenhos das telas estão em `proposta.html`, na mesma pasta.

**Aprovado pelo dono do app em 27/12/2026, com as recomendações D1 a D8 da seção g.**

Caminhos sem prefixo partem de `app/src/main/kotlin/re/muwmix/yuma/`. O prefixo `ds:` indica `designsystem/src/main/kotlin/re/muwmix/yuma/`.

**Origem dos números.** Contrastes, larguras de texto e pesos de fonte foram calculados nesta tarefa a partir das cores e dos arquivos reais. As contagens de uso vieram de busca no código. O que não foi medido está escrito como estimativa.

## Resumo

1. A identidade preto e dourado já existe em `ds:ui/theme/ZeroTheme.kt` e já é o tema padrão. O problema é que as telas passam por cima dela: 255 usos de branco ou preto fixos, 60 cores escritas em hexadecimal, 101 tamanhos de fonte soltos e 156 raios soltos.
2. Por isso o trabalho começa por tokens e componentes. As telas vêm depois e ficam menores, porque trocam código próprio por peça pronta.
3. O dourado passa a ter quatro usos permitidos: o que está tocando, o que está selecionado, a ação principal da tela e o áudio sem perdas. Fora disso, a cor vem das capas.
4. Oito cabeçalhos de coleção viram um. Sete painéis de vazio ou erro viram um. Três versões do selo de qualidade viram uma regra.
5. Duas falhas atuais afetam o desenho e precisam de decisão rápida: a fonte das letras é da Apple e não tem licença para Android, e a barra inferior translúcida cai para 1,97:1 de contraste sobre capa clara.

---

# a) Auditoria da interface atual

## a.1 Por tela

### Início

Arquivos: `ui/screens/home/`, `ui/screens/spotifyhome/`.

| | |
|---|---|
| Fica | Troca entre YouTube Music e Spotify; escolhas rápidas em três formatos; adaptação de largura em 600 e 840 dp (`HomeLayoutConfig.kt`); grade rápida do Spotify. |
| Atrapalha | As duas casas têm cabeçalhos, espaçamentos e estados próprios. Muitas seções com o mesmo peso, sem dizer onde começar. "Continuar ouvindo" fica abaixo da descoberta. |

**Não pode perder:** escolhas rápidas, continuar ouvindo, favoritos esquecidos, "parecidos com", playlists da conta YouTube, playlists da comunidade, chips de humor, botão aleatório; do lado Spotify: feito para você, porque você ouve, tocadas recentemente, mais ouvidas, artistas, lançamentos, descobrir, suas playlists; aviso "Spotify não conectado"; puxar para atualizar.

### Player em tela cheia

Arquivos: `ui/player/player_0/`, `ui/player/host/`.

| | |
|---|---|
| Fica | Capa grande, troca de faixa por gesto, letras em linha, caminho do sinal, fundo ligado à capa. |
| Atrapalha | Em paisagem o layout continua em coluna e a capa fica com a altura que sobra (`PlayerLayout.kt`). Selo com cores fixas (`PlayerSeekBar.kt:269-332`). Voltar fecha a camada errada (UI-03). Botões de 40 dp na barra (`buttons/PlayerToolbar.kt`). |

**Não pode perder** (`player_0/sett/SettingsMenuContent.kt`, `CustomizationMenuContent.kt`): curtir, não gostei, letras, fila, aleatório, repetir, compartilhar, automix, timer de sono com fade, abrir álbum, artista e origem da fila, rádio, adicionar à playlist, baixar em FLAC e do YouTube, versão Qobuz, versão YouTube, detalhes da faixa, equalizador, velocidade e tom, modo carro, caminho do sinal, capa imersiva, letras em linha, quatro estilos de fundo.

### Mini-player

Arquivos: `ui/player/player_0/MiniPlayerContentInternal.kt`, `buttons/MiniPlayerButtons.kt`, `ui/player/host/PlayerDockGeometry.kt`.

| | |
|---|---|
| Fica | Altura de 64 dp, arrastar para abrir, arrastar para dispensar com desfazer, cálculo do encaixe com a barra. |
| Atrapalha | Não mostra formato. Some em Configurações, o que contradiz "persistente" (`MiniPlayerRoutes.hides`). |

**Não pode perder:** anterior, tocar, próxima, progresso, abrir, dispensar com desfazer.

### Fila

Arquivos: `ui/player/queue_0/`, `ui/player/player_0/QueueSheetHeader.kt`.

Fica: arrastar, remover, desfazer. Atrapalha: ações do cabeçalho com 40 dp e só ícone.

**Não pode perder:** automix, limpar, embaralhar, salvar como playlist, arrastar, remover, não gostei, desfazer.

### Biblioteca

Arquivos: `ui/screens/library/`.

| | |
|---|---|
| Fica | Filtros em chips, grade ou lista, playlists inteligentes, atalhos offline. |
| Atrapalha | Atalhos, mixes, inteligentes e playlists disputam o topo. Botões de 32 dp colados (`LibraryPlaylistsSections.kt`, `LibraryAlbumsControls.kt`, UI-11). |

**Não pode perder:** filtros Músicas, Artistas, Álbuns, Playlists, Spotify e Biblioteca; curtidas; baixadas; cache; arquivos do aparelho; top mixes; playlists inteligentes; playlist por IA; descobrir não ouvidas; tags; histórico; ordenar; grade ou lista; criar playlist.

### Busca

Arquivos: `ui/screens/search/`, `ui/scaffold/ScaffoldSearchBarHost.kt`, `ScaffoldSearchResults.kt`.

| | |
|---|---|
| Fica | Histórico, sugestões, filtros por tipo, explorar por humor e gênero. |
| Atrapalha | Não é unificada: um botão alterna entre "local" e "online" (`ScaffoldSearchBarHost.kt:155`). O Spotify só entra por link colado (`ScaffoldSearchResults.kt:52`). Pode ficar presa no esqueleto (UI-08). |

**Não pode perder:** histórico com remoção, sugestões, filtros (tudo, músicas, vídeos, álbuns, artistas, playlists, da comunidade, em destaque), ordenação, enfileirar resultados, colar link, humor e gênero, estatísticas.

O módulo `spotifycore` já tem `Spotify.search` (`Spotify.kt:187`). O bloco do Spotify na busca não exige API nova.

### Downloads

Arquivos: `ui/screens/downloads/`, `viewmodels/DownloadLibraryState.kt`.

| | |
|---|---|
| Fica | É a tela mais completa do app. Fila com velocidade e tempo restante, filtros por formato, recuperação pelo YouTube quando o FLAC falha. |
| Atrapalha | Só se chega pela Biblioteca. "Baixadas" e "em andamento" ficam em abas separadas. O selo diz "MP3 320" para todo MP3 (`download/QobuzDownloadLibrary.kt`, função `qobuzBadge`). |

**Não pode perder:** abas baixadas e em andamento; filtros Todos, FLAC, Hi-Res 24-bit, MP3 e YouTube; busca; ordenar; agrupar por faixa ou álbum; progresso, velocidade e tempo; aguardando Wi-Fi ou carregador; pausar; cancelar uma ou todas; tentar de novo; baixar do YouTube na falha; atualizar para FLAC; limpar órfãos; duplicados; exportar; compartilhar; detalhes do arquivo; ir ao álbum ou artista; espaço usado; seleção múltipla.

### Playlists, álbuns e artistas

Arquivos: `ui/screens/playlist/`, `ui/screens/album/`, `ui/screens/artist/`, `ui/screens/library/SpotifyLikedHeaderHero.kt`.

| | |
|---|---|
| Fica | Cor da capa no topo, tocar e aleatório em destaque, seleção múltipla. |
| Atrapalha | Oito implementações de cabeçalho com ordem de botões diferente. A barra inferior some nessas telas (`ui/scaffold/ScaffoldAppState.kt:155`). Coleção já baixada em FLAC ainda mostra "Baixar" (UI-07). |

**Não pode perder:** tocar, aleatório, rádio, curtir, baixar, editar, trocar capa, apagar, buscar dentro, ordenar, reordenar, copiar para playlist, seguir artista, ouvintes por mês, tags.

### Letras

Arquivos: `ui/component/lyrics/`, `ui/player/lyrics_0/`.

Fica: sincronia por palavra, tocar no verso para pular, tradução, romanização. Atrapalha: usa a fonte SF Pro Display (ver b.2) e ignora a fonte escolhida no app.

**Não pode perder:** escolher e ordenar provedores, editar, buscar, traduzir com IA opcional, romanizar, ajustar sincronia por música e por saída de áudio, compartilhar como imagem, controles do player, tamanho, espaçamento, desfoque de linhas.

### Configurações e integrações

Arquivos: `ui/screens/settings/`, `ui/screens/audiolab/`.

| | |
|---|---|
| Fica | Agrupamento por assunto, busca de credencial, teste de conexão do Qobuz. |
| Atrapalha | O Monochrome está em Laboratório de Áudio > Qualidade, longe da Central de Serviços, e a fonte comunitária vem desligada de fábrica (`EnableCommunityLosslessKey`, padrão `false`). O Qobuz conectado por e-mail aparece como não configurado (UI-02). |

**Não pode perder:** contas YouTube, Spotify e Qobuz; validar; importar playlist por link; Gemini e OpenRouter com chave própria; servidores da comunidade, região, servidor próprio e teste de saúde; sessão Monochrome (ativar, horas restantes, renovar); ordem das fontes; qualidade de streaming e de download; pasta; todas as seções de `SettingsDataBuilders.kt`.

**TIDAL.** Busquei em `strings.xml`, `strings.xml` pt-BR e em todo o Kotlin de `app` e `designsystem`: nenhuma ocorrência. A proposta também não traz nenhuma.

## a.2 O que existe de tema e o destino de cada opção

Nenhuma opção some sem estar na lista de decisões (seção g). "Manter" quer dizer que a chave salva continua valendo.

| Opção hoje | Arquivo | Destino |
|---|---|---|
| Tema ZERO (padrão) | `ds:ui/theme/ZeroTheme.kt` | Manter. Recebe os tokens da seção b. |
| Cor dinâmica | `AppearanceThemeSection.kt`, `ui/DynamicThemeColor.kt` | Manter como opção, desligada. Troca só o papel "ouro"; superfícies continuam grafite. |
| Paleta de cores | `PalettePickerScreen.kt` | Manter como opção, com a mesma limitação acima. |
| Tema aleatório ao abrir | `AppearanceThemeSection.kt` | Manter, dentro de Paleta. **Decisão D7.** |
| Claro, escuro, automático | `AppearanceThemeSection.kt` | Manter. Escuro continua padrão. |
| Preto puro | `ds:ui/theme/Theme.kt` | Manter. Base vira `#000000`; os quatro grafites não mudam. |
| Fonte: padrão, sistema, própria | `ds:ui/theme/CustomFontLoader.kt` | Manter as três. A padrão muda (D1). |
| Tela de abertura e forma | `AppearanceThemeSection.kt` | Manter. |
| Blur da barra e raio | `GraphicsSettings.kt` | Manter. Vira o único blur ao vivo da tela. |
| Desligar blur (`DisableBlurKey`) | 17 arquivos | Manter. Com ele ligado, a doca fica opaca em `#18181A`. |
| Fundo da Home: sem, tonal, malha | `GraphicsSettings.kt` | Manter. Padrão sugerido passa de "tonal" para "sem". **D6.** |
| Fundo aleatório, paralaxe, força, brilho | `GraphicsSettings.kt` | Manter, só visíveis com o fundo ligado. |
| Taxa de atualização alta | `GraphicsSettings.kt` | Manter. |
| Desligar animações | `GraphicsSettings.kt` | Manter. Segue também o ajuste do Android. |
| Desligar animação da capa | `GraphicsSettings.kt` | Manter. |
| Cartão de carga da GPU | `GraphicsSettings.kt` | Manter, em Depuração. |
| Player: padrão, gradiente, desfoque, imersivo | `CustomizationMenuContent.kt` | Manter os quatro. "Gradiente" é o do desenho. |
| Brilho da capa, fundo vivo, letras em linha, info de codec | `CustomizationMenuContent.kt` | Manter. O selo de qualidade fica sempre; a opção passa a mostrar só o detalhe em kHz e kbps. |
| Escolhas rápidas: destaque, cartão, lista | `AppearanceMiscSection.kt` | Manter os três. |
| Aba inicial, chip inicial, chips na Home, tags | `AppearanceMiscSection.kt` | Manter. Aba inicial ganha "Downloads" se D2 for aceita. |
| Arrastar música para enfileirar, letreiro, orientação | `AppearanceMiscSection.kt` | Manter. |
| Recortar capa em quadrado | `CropThumbnailToSquareKey` | Manter. |
| Tamanho e espaço das letras, desfoque de linhas | `LyricsStyleState.kt` | Manter. |
| `PlayerDesignStyleKey` V1 a V9 | só em `ui/system/PlayerSystemBars.kt` | Removida na limpeza final (**D7**). |
| `PlayerBackgroundStyleKey` | só em `LyricsStyleState.kt` | Removida na limpeza final (**D7**). |
| `UseSystemFontKey` | `YumaApp.kt` | Migração antiga. Removida na limpeza final (**D7**). |

## a.3 Desvios medidos no código

| Desvio em `ui/` do app | Usos | Arquivos |
|---|---:|---:|
| `Color.White` ou `Color.Black` | 255 | 79 |
| `Color(0x…)` | 60 | 23 |
| `fontSize = N.sp`, com 17 tamanhos distintos | 101 | 35 |
| `RoundedCornerShape(N.dp)`, com 16 raios distintos | 156 | 77 |
| `HorizontalDivider` em listas, que o YDS proíbe | 18 | 11 |

Parte dos brancos é legítima, por ficar sobre capa. Cada fatia de tela decide caso a caso.

---

# b) Tokens

Todos os tokens moram no módulo `designsystem`. Tela nenhuma escreve hexadecimal, `N.sp` ou raio solto.

## b.1 Cores, tema escuro (padrão)

### Superfícies

| Token | Hex | Papel | Slot do Material 3 |
|---|---|---|---|
| `base` | `#050505` | Fundo do app, barra de status | `background`, `surface`, `surfaceContainerLowest` |
| `grafite1` | `#0F0F10` | Grupos de linhas, faixa de seção | `surfaceContainerLow` |
| `grafite2` | `#18181A` | Cartões, mini-player, barra inferior | `surfaceContainer` |
| `grafite3` | `#212123` | Folhas, diálogos, menus | `surfaceContainerHigh` |
| `grafite4` | `#2C2C2F` | Campo de busca, botão secundário, linha pressionada | `surfaceContainerHighest`, `surfaceVariant` |

Os degraus atuais em luminosidade percebida (L*) são 1,4 / 4,0 / 6,4 / 9,8 / 14,2. Os propostos são 1,4 / 4,3 / 8,3 / 12,8 / 18,1. A folha se separa melhor do fundo sem precisar de sombra nem de fio.

### Contornos

| Token | Hex | Papel | Slot |
|---|---|---|---|
| `linha` | `#2F2E2C` | Separação decorativa. Nunca é a única pista de um controle. | `outlineVariant` |
| `contorno` | `#7D786E` | Borda de campo, chave desligada, opção não escolhida | `outline` |

### Texto e destaque, com contraste calculado (WCAG 2.2)

O mínimo é 4,5:1 para texto e 3:1 para ícone, borda de controle e texto a partir de 24 sp (ou 19 sp em negrito).

| Token | Hex | base | grafite1 | grafite2 | grafite3 | grafite4 |
|---|---|---:|---:|---:|---:|---:|
| `texto` | `#F2F0E8` | 17,86 | 16,79 | 15,54 | 14,09 | 12,20 |
| `texto2` (secundário) | `#B9B4AA` | 9,87 | 9,28 | 8,59 | 7,79 | 6,74 |
| `texto3` (terciário) | `#9A958B` | 6,84 | 6,43 | 5,95 | 5,39 | 4,67 |
| `desativado` | `#5E5B55` | 3,01 | 2,83 | 2,62 | 2,38 | 2,06 |
| `ouro` | `#D9BC74` | 11,06 | 10,40 | 9,62 | 8,72 | 7,55 |
| `ouroClaro` | `#EED9A3` | 14,64 | 13,77 | 12,74 | 11,55 | 10,00 |
| `erro` | `#F4A09A` | 10,04 | 9,43 | 8,73 | 7,92 | 6,86 |
| `aviso` | `#F2AC6C` | 10,57 | 9,94 | 9,20 | 8,34 | 7,22 |
| `sucesso` | `#93CFA1` | 11,34 | 10,66 | 9,86 | 8,94 | 7,74 |
| `contorno` | `#7D786E` | 4,64 | 4,36 | 4,04 | 3,66 | 3,17 |
| `linha` | `#2F2E2C` | 1,50 | 1,41 | 1,31 | 1,18 | 1,03 |

`desativado` fica abaixo de 4,5:1 de propósito: a WCAG isenta controle inativo. Regra: texto desativado nunca carrega informação que a pessoa precise ler. O motivo vem ao lado, em `texto2`.

### Pares sobre fundo tingido

| Texto | Fundo | Contraste |
|---|---|---:|
| `sobreOuro` `#1C1504` | `ouro` | 9,84 |
| `sobreOuro` | `ouroClaro` (pressionado) | 13,03 |
| `ouroClaro` | `ouroTinta` `#2B2413` | 11,06 |
| `texto` | `ouroTinta` | 13,49 |
| `erro` | `erroFundo` `#3A1614` | 7,93 |
| `aviso` | `avisoFundo` `#38230F` | 7,70 |
| `sucesso` | `sucessoFundo` `#14291A` | 8,58 |

`ouroFundo` `#8F7538` (4,63:1 sobre a base) serve só para trilho e borda, nunca para texto.

### O que muda no dourado

O atual é `#D4AF37`, mais amarelo e saturado. O proposto é `#D9BC74`, mais próximo de latão claro, e ainda ganha contraste sobre a base (de 9,69 para 11,06).

**Uso permitido do dourado:**

1. O que está tocando: título da faixa, anel de progresso, barra de tempo.
2. O que está selecionado: aba, chip, opção, curtida.
3. A ação principal da tela. Só um botão cheio por tela. No player, tocar e pausar usam branco suave, para o dourado ficar só na barra de tempo.
4. Áudio sem perdas acima de 16-bit, no selo.

Título de seção, ícone comum, divisória e enfeite não usam dourado.

**Aviso é laranja, não amarelo**, para não se confundir com o dourado. Erro, aviso e sucesso sempre levam ícone e texto: cor sozinha não informa.

### Preto puro

A base vira `#000000`; os grafites ficam. Sobre preto puro: `texto` 18,40, `texto2` 10,17, `texto3` 7,05, `ouro` 11,40, `contorno` 4,78.

### Tema claro

O claro continua existindo. Quatro valores mudam para cumprir 4,5:1 em todas as superfícies: hoje o dourado do claro (`#8A6A10`) dá 4,29 em `#F0ECE3` e 3,84 em `#E4E0D7`.

| Token | Hex | base `#FBF8F1` | `#F6F2EA` | `#F0ECE3` | `#EAE6DD` | `#E4E0D7` |
|---|---|---:|---:|---:|---:|---:|
| `texto` | `#1C1B18` | 16,24 | 15,42 | 14,61 | 13,83 | 13,07 |
| `texto2` | `#4B473F` | 8,71 | 8,28 | 7,84 | 7,42 | 7,02 |
| `texto3` | `#666157` | 5,80 | 5,51 | 5,22 | 4,94 | 4,67 |
| `ouro` | `#7A5D0C` | 5,83 | 5,53 | 5,24 | 4,96 | 4,69 |
| `ouroClaro` (pressionado) | `#5E4707` | 8,32 | 7,90 | 7,48 | 7,08 | 6,70 |
| `erro` | `#B3261E` | 6,16 | 5,85 | 5,54 | 5,25 | 4,96 |
| `aviso` | `#8A4B00` | 6,41 | 6,09 | 5,77 | 5,46 | 5,16 |
| `sucesso` | `#1F6B35` | 6,16 | 5,85 | 5,54 | 5,25 | 4,96 |
| `contorno` | `#7C776D` | 4,20 | 3,99 | 3,78 | 3,57 | 3,38 |

Branco sobre `ouro` claro: 6,18. `ouroClaro` sobre `#F6E3A8`: 6,92.

### Cor que vem da capa

- Só aparece em dois lugares: fundo do player e topo de álbum, playlist e artista.
- Entra como tinta sobre a base, com no máximo 20% na área que tem texto. No pior caso, uma capa toda branca, isso dá `#373737`: `texto` 10,43, `texto2` 5,77, `ouro` 6,46.
- `texto3` não é usado em texto pequeno sobre tinta de capa: nesse pior caso cai para 3,99. A exceção são os versos já cantados, a 22 sp em negrito, que pedem 3:1.
- Sai da paleta que `ds:ui/theme/ColorRoles.kt` já calcula. Não há extração nova.

## b.2 Tipografia

### Duas famílias: Chakra Petch nos títulos, Google Sans no resto

Desde a 2.0.94 a fonte do Overclock vale em todos os temas. Código: `TitleFontFamily` e `AppFontFamily`, em `ds:ui/theme/Type.kt`.

| Onde | Família |
|---|---|
| Títulos de tela, de seção e de janela; título grande do player | Chakra Petch 700 |
| Botões, chips, abas, barra inferior (`labelLarge`, `labelMedium`) | Chakra Petch 700 |
| Nome de música em listas, artista, textos, letras, `labelSmall` | Google Sans 400 e 700 |
| Número que muda na tela: tempo, porcentagem, velocidade, ganho do equalizador | Google Sans com `tnum`, por `TextStyle.tabular()` |

**Por que os números ficam de fora:** os algarismos da Chakra Petch têm larguras de 382 a 652 unidades e a fonte não traz `tnum`. Um tempo correndo nela tremeria.

**Escritas:** a Chakra Petch tem latim, vietnamita e tailandês. Cirílico, hebraico, hindi, árabe, japonês e coreano caem na fonte do sistema. Quem escolheu a fonte do sistema ou uma própria nos ajustes continua com ela em tudo.

### Google Sans, pesos 400 e 700

| Arquivo | Pesos | Licença | Peso no repositório | Situação |
|---|---|---|---:|---|
| `poppins.ttf` (fonte do app hoje) | só 400 | OFL 1.1 | 154 KB | Negrito é simulado pelo Android. Sem cirílico. Existe duplicada em `app` e `designsystem`. |
| `sfprodisplaybold.ttf` (letras hoje) | 700 | Apple, contrato do iOS | 425 KB | **Não pode ir em um APK Android.** Existe duplicada. |
| `google_sans_regular.ttf` | 400 | OFL 1.1 | 1927 KB | Sem uso no código. |
| `google_sans_bold.ttf` | 700 | OFL 1.1 | 1929 KB | Sem uso no código. |

As licenças foram lidas do campo de licença gravado em cada arquivo. O release usa `isShrinkResources = true` (`app/build.gradle.kts:169`), que deve descartar a Google Sans enquanto ninguém a usa. Não medi o APK.

**Custo no APK.** Os dois arquivos completos somam 3,9 MB, cerca de 1,5 MB comprimidos. Saem Poppins (154 KB) e SF Pro (425 KB). A etapa 2 usa os arquivos completos: eles trazem kerning (`GPOS`) e algarismos de largura fixa (`tnum`), e não exigem ferramenta de recorte. Recortar para as escritas usadas reduz o peso e pode ser feito depois, trocando só os dois arquivos.

**Outras escritas.** A Google Sans completa tem todos os caracteres das traduções do app em latim, cirílico, vietnamita, hindi, hebraico, tâmil, malaiala e tailandês. Árabe, urdu, japonês, coreano e chinês caem na fonte do sistema, como antes. `AppFontCoverageTest` confere isso em cada peso.

**Largura.** Em uma frase de teste em português, a Google Sans ocupa 13% menos que a Poppins no peso 400. Títulos de faixa cortam menos.

**No `proposta.html`** a fonte embutida é a mesma Google Sans, licença OFL 1.1, recortada para português: 11,4 KB por peso.

**Alternativa sem custo:** fonte do sistema (Roboto na maioria dos aparelhos). Perde a identidade igual entre marcas.

### Escala

Todos os tamanhos em `sp`, então seguem o ajuste de fonte do Android.

| Token | Tamanho/linha | Peso | Papel | Slot |
|---|---|---|---|---|
| `verso` | 28/36 | 700 | Verso atual da letra | próprio |
| `tela` | 26/32 | 700 | Título de tela raiz | `headlineMedium` |
| `capa` | 24/30 | 700 | Nome de álbum, playlist, artista | `headlineSmall` |
| `secao` | 22/28 | 700 | Título de seção | `Typography.sectionTitle` |
| `grupo` | 18/24 | 700 | Título de grupo em Configurações e em folhas | `Typography.groupTitle` |
| `folha` | 20/26 | 700 | Título de diálogo, folha e estado vazio | `titleLarge` |
| `faixaPlayer` | 22/28 | 700 | Nome da faixa no player; versos fora do atual | próprio |
| `nome` | 16/24 | 400 | Nome de música, álbum, artista e playlist; opção em Configurações. 700 só no que está tocando | `bodyLarge.boldIf(isActive)` |
| `cartao` | 16/22 | 700 | Título de cartão com conteúdo dentro | `titleMedium` |
| `texto` | 16/24 | 400 | Descrição, diálogo | `bodyLarge` |
| `apoio` | 14/20 | 400 | Artista, metadados | `bodyMedium` |
| `botao` | 14/20 | 700 | Botões, chips | `labelLarge` |
| `selo` | 12/16 | 700 | Selo de qualidade, rótulo da barra | `labelMedium` |

Regras: 12 sp é o menor tamanho permitido; número que muda (tempo, velocidade) usa algarismos de largura fixa (`tnum`); nada em caixa alta; no máximo duas linhas em título de linha e uma em apoio.

**Título e nome nunca têm o mesmo peso.** O título de seção é maior e em negrito, com o espaço maior acima dele, e o nome embaixo tem peso normal. A diferença não usa cor, porque o destaque marca o que está tocando. A Google Sans do app só tem os pesos 400 e 700: pedir 600 (`SemiBold`) sai igual ao negrito.

## b.3 Espaço, forma e elevação

**Espaço** (múltiplos de 4 dp): 4, 8, 12, 16, 24, 32, 48. Margem lateral de 16 dp; 24 dp a partir de 600 dp de largura. Entre seções, 24 dp. Dentro de uma linha, 12 dp.

| Raio | Uso |
|---:|---|
| 6 dp | Capa em linha, selo |
| 12 dp | Capa em cartão, cartão, campo |
| 16 dp | Capa do player, grupo de linhas, mini-player |
| 24 dp | Cantos de cima de folhas e diálogos |
| total | Botões, chips, barra inferior |

Dezesseis raios viram cinco.

**Elevação** é a troca de grafite, não a sombra. Só dois elementos têm sombra: a doca e a capa do player. Sombra em lista custa quadro.

## b.4 Transparência e blur

| Onde | Regra |
|---|---|
| Doca (mini-player e barra) | Único blur ao vivo da tela. Cor `grafite2` a 88%, raio 24. |
| Cabeçalho de coleção | Degradê simples até a base. Sem blur. |
| Fundo do player | Imagem da capa desfocada uma vez e guardada (`utils/FastBlurTransformation.kt`), sob véu da base. |
| Folhas e diálogos | Opacos em `grafite3`, com véu preto a 60% atrás. |
| Listas, cartões, linhas | Sempre opacos. |

**Por que 88%.** Medi o pior caso, com capa branca passando por trás. Hoje, com tinta a 55%, o ícone inativo fica em 1,97:1 e o ativo em 1,94:1. A 88% ficam em 6,04 e 6,77. A transparência continua visível e o rótulo continua legível.

Com "Desligar blur", em Android 11 ou anterior, em economia de bateria e em pouca memória, a doca é opaca. A tela tem que ficar boa assim: opaco é o caso base, não a exceção.

## b.5 Ícones

- Traço de 2 dp, pontas redondas, grade de 24 dp. Cheio só quando ativo.
- Reaproveitar os desenhos de `app/src/main/res/drawable`. Não entra biblioteca nova.
- Todo ícone sozinho tem nome para o TalkBack. Ícone com rótulo visível usa descrição nula.
- Marcas de serviço: letra em círculo de grafite, sem logotipo.

## b.6 Movimento

| Token | Duração | Curva | Uso |
|---|---:|---|---|
| `toque` | 100 ms | linear | Linha ou botão pressionado |
| `rapido` | 150 ms | `0.2, 0, 0, 1` | Chip, selo, troca de ícone |
| `padrao` | 250 ms | `0.2, 0, 0, 1` | Troca de aba, folha pequena |
| `amplo` | 350 ms | `0.2, 0, 0, 1` | Abrir coleção, mini-player para player |
| `arrasto` | mola sem quique, rigidez baixa | | Tudo que segue o dedo |

Código: `ds:ui/theme/ZeroMotion.kt`. Duas molas completam a tabela: `glide()`, sem quique, para o que desliza de um lugar a outro, e `arrive()`, que passa um pouco do ponto e volta, para ícone que chega.

**Anima ao toque:** transformação do mini-player em player, capa e título ao trocar de faixa, anel de progresso, entrada de folha, verso atual, ícone da aba que abre, próxima, anterior, aleatório e repetir, botão tocar ao começar a música, seta de baixar que vira visto, troca de tema em círculo a partir do toque.

**Não anima:** itens de lista ao rolar, texto corrido, cor de fundo da lista.

### Cenas vivas

O que se mexe sozinho. Código: `ds:ui/motion/` e `ui/skin/`.

| Tema | Fundo | Player | Tocando agora | Carregando |
|---|---|---|---|---|
| ZERO | Luz dourada corre pelo Z riscado | Luz dá a volta na borda da capa | Barras | Z que se acende |
| Constelação | Estrelas piscam, uma cadente passa, o céu anda devagar com a lista | Estrelas e cadente | Três estrelas | Z em estrelas |
| Overclock | Pulso desce pela faixa vermelha | Lâminas cruzam a tela na troca de faixa; capa em LEDs | Colunas de LED | Blocos em sequência |
| Receiver | A luz do mostrador esquenta ao tocar e esfria na pausa | A mesma luz | Ponteiro no compasso | Ponteiro |
| Eclipse | A coroa respira e tem um clarão quando a música começa | Coroa com o tempo da música | Anel que pulsa | Anel com cauda |

Regras:

1. O fundo acorda com a música e dorme na pausa. Pausado, a tela não pede quadro nenhum.
2. Cada volta tem um descanso depois, e anda a cerca de 30 quadros por segundo (`rememberSceneLap`).
3. Para quando a tela rola, fica coberta ou vai para segundo plano.
4. Os valores são lidos só no desenho, numa camada própria. Nenhum quadro recompõe a tela.
5. Nada finge medir o som. O ponteiro do "tocando agora" é um metrônomo; o do player aponta a qualidade real do arquivo.
6. No preto puro o calor que acende com a música (ZERO) e o degradê do céu (Constelação) não são desenhados. A luz fraca do topo do ZERO continua, como antes.
7. Para o leitor de tela, as cenas não existem.

**Dois interruptores,** em Gráficos e desempenho: "Cenas vivas" desliga só o que se mexe sozinho; "Desativar animações" desliga tudo.

**Só `translação`, `escala` e `opacidade`** em `graphicsLayer`. Nada que recalcule layout a cada quadro.

**Com animações desligadas** (opção do app ou do Android): tudo troca na hora, o esqueleto fica parado, a letra pula para o verso, a troca de capa vira corte seco. O arrasto continua, porque segue o dedo. O toque escurece o botão na hora, sem encolher.

---

# c) Componentes

Alvo de toque mínimo: 48 × 48 dp, mesmo quando o desenho é menor. Todos têm foco visível: contorno de 2 dp em `ouroClaro`.

## c.1 Cabeçalho de coleção: `ZeroCollectionHeader`

- **Função:** abrir álbum, playlist, curtidas, mix, cache e artista com o mesmo esqueleto.
- **Anatomia:** capa quadrada de 208 dp (foto larga no artista), nome, autoria, uma linha de metadados com selo, três ações: Tocar (cheio), Aleatório (secundário), Baixar (redondo). O resto vai para "Mais opções".
- **Estados:** carregando (esqueleto do mesmo tamanho); vazio (sem ações de tocar); baixando (anel no botão); baixado (marca de concluído, toque abre remover ou refazer); recolhido (só nome na barra de topo).
- **Toque:** Tocar e Aleatório com 48 dp de altura; Baixar 48 × 48.
- **Substitui oito:** `ui/screens/album/AlbumHeroHeader.kt`, `ui/screens/album/SpotifyAlbumHeader.kt`, `ui/screens/library/SpotifyLikedHeaderHero.kt`, `ui/screens/playlist/LocalPlaylistHeroSection.kt`, `OnlinePlaylistHeroSection.kt`, `auto/AutoPlaylistHeader.kt` e os cabeçalhos internos de `TopPlaylistScreen.kt` e `CachePlaylistScreen.kt`. O artista (`ui/screens/artist/ArtistHeroSection.kt`) usa a variante com foto.
- **Ponto de partida:** `ui/component/YumaImmersiveArtworkHeader.kt`, que quatro dessas telas já usam.
- **Ações por tipo:** o componente recebe a lista de ações. Rádio, seguir, editar, trocar capa e apagar continuam existindo, na ordem fixa: tocar, aleatório, baixar, curtir ou seguir, resto no menu.

## c.2 Linha de faixa: `ZeroTrackRow`

- **Função:** uma música em qualquer lista.
- **Anatomia:** capa 48 dp (ou número, em álbum), título em `linha`, segunda linha com selo e artista em `apoio`, botão "Mais opções".
- **Estados:** normal; pressionada (`grafite4`); tocando (título em `ouro` e marca do tema em movimento); selecionada (fundo `ouroTinta` e marca); indisponível (texto `desativado` com o motivo em `texto2`); arrastando (`grafite3`).
- **Toque:** linha com 64 dp no mínimo; menu 48 × 48.
- **Substitui:** evolui `ui/component/YumaTrackRow.kt` (menu hoje com 36 dp) e absorve `ui/player/queue_0/QueueItem.kt`, `ui/screens/library/SpotifyLikedTrackList.kt`, `ui/screens/search/OnlineSearchItemRow.kt`.

## c.3 Linha de download: `ZeroDownloadRow`

- **Função:** uma faixa em qualquer etapa do download.
- **Anatomia:** capa, título, segunda linha com selo e situação, ação à direita.
- **Estados e texto:** baixando ("6,2 MB/s · 11 s", anel com cancelar); na fila ("Na fila"); esperando ("Esperando Wi-Fi" ou "Esperando carregador"); pausada ("Pausada", ação Continuar); falhou ("Sem versão FLAC", ação "Usar YouTube" e, no menu, "Tentar FLAC de novo"); pronta (tamanho do arquivo, menu).
- **Selo durante a fila:** só o formato pedido, sem profundidade. A profundidade aparece quando o arquivo existe.
- **Toque:** 64 dp; ação 48 × 48.
- **Substitui:** `ui/screens/downloads/DownloadEntryRow.kt`, `DownloadChildEntryRow.kt` e a linha interna de `QobuzDownloadSection.kt`.

## c.4 Selo de qualidade: `ZeroQualityBadge`

- **Função:** dizer o formato real. Regra completa na seção d.
- **Anatomia:** texto em `selo`, altura 20 dp, raio 6 dp, 6 dp de margem interna.
- **Estados:** sem perdas acima de 16-bit; sem perdas; com perdas; ausente.
- **Toque:** na lista não é tocável. No player o selo tem área de 48 dp e abre o caminho do sinal.
- **Substitui:** `ItemFlacBadge` em `ui/component/items/ItemBadges.kt:263`, `CodecBadge` e `youtubeBadge` em `ui/screens/downloads/QobuzDownloadSection.kt:842-880`, o selo de `ui/player/player_0/PlayerSeekBar.kt:269-332`.

## c.5 Mini-player: `ZeroMiniPlayer`

- **Função:** controle da música em qualquer tela, sempre no mesmo lugar.
- **Anatomia:** 64 dp de altura; capa 44 dp; título e, abaixo, selo com artista; tocar com anel de progresso; próxima.
- **Estados:** tocando; pausado; carregando ("Carregando…", anel parado); falhou ("Não tocou. Tentar de novo"); sem música (não aparece); dispensado (aviso com Desfazer).
- **Anterior:** aparece a partir de 400 dp de largura, junto de tocar e próxima. Abaixo disso sobram 130 dp de texto com os três botões, e o selo sozinho ocupa 81. Por isso, em telefone estreito, Anterior fica no player aberto e na notificação. O arrastar para o lado não pode assumir a função, porque hoje dispensa o player (`MiniPlayerDismissGestureHandler.kt`). **Decisão D8.**
- **Toque:** cada botão 48 × 48; o resto abre o player.
- **Substitui:** `ui/player/player_0/MiniPlayerContentInternal.kt`, `buttons/MiniPlayerButtons.kt`.

## c.6 Barra inferior: `ZeroBottomBar`

- **Função:** trocar entre as áreas principais.
- **Anatomia:** quatro abas com ícone e rótulo sempre visível: Início, Buscar, Biblioteca, Downloads. Altura de 60 dp.
- **Estados:** ativa (`ouro`, ícone cheio); inativa (`texto2`); com atividade (ponto `ouro` em Downloads quando há fila). Tocar na aba ativa volta ao topo. Toque duplo em Buscar abre o campo já pronto para digitar, como hoje.
- **Toque:** largura inteira da aba, 60 dp de altura.
- **Substitui:** `ds:ui/component/FloatingNavigationToolbar.kt`, `NavigationTabItem.kt`. Acima de 600 dp continua o trilho (`ui/scaffold/ScaffoldNavigationRail.kt`) com as mesmas quatro abas.

## c.7 Painel de estado: `ZeroStatePanel`

- **Função:** carregando, erro e vazio com a mesma cara.
- **Anatomia:** ícone num círculo de 80 dp (chapa cortada no Overclock), com uma cena do tema em volta, título em `secao`, uma frase em `apoio`, ação principal e, se houver, uma secundária.
- **Carregando:** se o conteúdo é uma lista, usa esqueleto com o formato das linhas; o painel só entra quando não se sabe o formato. O esqueleto aparece depois de 150 ms, para não piscar em carga rápida, e vira erro após o limite de tempo da rede.
- **Erro:** a cena fica parada, o ícone balança uma vez e o texto diz o que houve, o que ainda funciona e o que fazer. Nunca mostra código técnico sozinho.
- **Vazio:** diz como preencher.
- **Leitor de tela:** erro é anunciado ao surgir (`liveRegion`).
- **Substitui:** `ds:ui/component/YumaEmptyState.kt`, `EmptyPlaceholder.kt`, `LibraryEmptyState.kt`, `ui/screens/home/HomeScreenStatePane.kt`, os painéis de `ui/screens/spotifyhome/SpotifyHomePanels.kt`, `ui/screens/history/HistoryStateCard.kt`, `ui/screens/album/AlbumEmptyContent.kt`.

## c.8 Botão voltar: `ZeroBackButton`

- **Função:** voltar uma camada.
- **Anatomia:** seta de 24 dp sem fundo sobre base; com círculo `base` a 55% sobre foto ou capa.
- **Estados:** normal, pressionado, foco.
- **Leitor de tela:** "Voltar", obrigatório. Hoje não tem nome (UI-06).
- **Toque:** 48 × 48. Hoje tem 36.
- **Substitui:** `ui/component/YumaTopBarComponents.kt:39-61`.

## c.9 Folha de formato: `ZeroFormatSheet`

- **Função:** escolher o formato antes de baixar. A mesma para música, álbum, playlist e seleção.
- **Anatomia:** o que será baixado, espaço livre, duas opções sempre visíveis (FLAC e YouTube Music Opus/AAC) com tamanho estimado e fonte, nota sobre falhas, botão que repete a escolha ("Baixar em FLAC").
- **Estados:** FLAC disponível; FLAC sem fonte pronta (opção visível, com o motivo e o atalho "Ativar Monochrome" ou "Entrar no Qobuz"); parte já baixada ("5 de 9 já estão no aparelho"); espaço insuficiente (aviso).
- **YouTube Music nunca é escondido nem desativado por falta de FLAC.**
- **Rolagem:** o conteúdo rola e o botão fica preso embaixo. Resolve UI-04.
- **Toque:** cada opção com 72 dp de altura; o cartão inteiro escolhe.
- **Substitui:** `ui/screens/playlist/spotify/SpotifyPlaylistDownloadUi.kt:78-205`.

## c.10 Cartão de integração: `ZeroServiceCard`

- **Função:** estado real de um serviço e a próxima ação.
- **Anatomia:** letra do serviço, nome, para que serve, situação com ícone e texto, um botão.
- **Estados:** pronto ("Conectada por e-mail"); atenção ("Sessão termina em 20 min"); desconectado; testando; falhou, com o motivo.
- **Segurança:** nunca mostra token, cookie, App ID, App Secret ou chave. Só a situação.
- **Toque:** cartão com 72 dp no mínimo; botão com 48 dp de área.
- **Substitui:** as linhas de `ui/screens/settings/services/ServicesCenterScreen.kt` e os cartões de fonte de `ui/screens/audiolab/quality/AudioQualitySourcesScreen.kt`.

**Cartão do Monochrome**, no grupo "Fontes de FLAC":

| Situação | Texto | Botão |
|---|---|---|
| Sessão ativa | "Ativa por mais 5 h" | Renovar |
| Menos de 30 min | "Sessão termina em 20 min" (aviso) | Renovar |
| Sem sessão | "Precisa de uma verificação rápida" | Ativar |
| Desligado | "Desligado" | Ligar |
| Fora do ar | "Servidores sem resposta. Última tentativa às 21:32" | Testar |

Tocar no cartão abre `CommunityLosslessConfigSheet.kt`, com servidor, região, endereço próprio e teste de saúde. Nada disso é removido.

## c.11 Demais peças

| Peça | Regra | Substitui |
|---|---|---|
| Botão principal | `ouro` com `sobreOuro`, 48 dp, total. Um por tela. | estilos soltos |
| Botão secundário | `grafite4` com `texto`, 48 dp | estilos soltos |
| Botão de texto | `texto2`, 48 dp de área | estilos soltos |
| Chip | 36 dp de desenho, 48 dp de toque; ativo em `ouroTinta` com `ouroClaro` | `YumaChip`, chips da Biblioteca |
| Chave | ligada em `ouro`, desligada com borda `contorno` | `Switch` padrão |
| Folha | `grafite3`, canto 24, alça, fecha com Voltar | `YumaPopupSheet` (9 usos) e `ModalBottomSheet` (8 usos) |
| Diálogo | Só para confirmar perda de dado. O resto vira folha. | 19 `AlertDialog`, 27 `DefaultDialog` |
| Linha de menu | 56 dp, ícone e rótulo, ação destrutiva por último em `erro` | `NewMenuItem` (`ds:ui/component/NewMenuComponents.kt`) e `CompactMenuRow` (`sett/SettingsMenuComponents.kt`) |
| Cabeçalho de seção | `secao` e, à direita, "Ver todos" com 48 dp de área | `HomeSectionHeader.kt` e variações |

---

# d) Selo de qualidade

## Princípio

O selo descreve o arquivo ou o fluxo que **toca de verdade**. Não descreve a qualidade pedida nas Configurações, a prometida pelo catálogo nem a da saída de áudio.

## De onde vem o dado

| Lugar | Fonte | O que ela sabe |
|---|---|---|
| Player e mini-player | `AudioSignalPathState.source` (`playback/audio/AudioSignalPathState.kt`) | codec, bits, taxa de amostragem, bitrate, sem perdas |
| Lista de Downloads | codec e bits do arquivo (`download/QobuzDownloadLibrary.kt`) | codec e bits; bitrate não |
| Outras listas, faixa baixada | `DownloadedTrack.codec` (`download/DownloadedTracks.kt`) | só codec |
| Outras listas, faixa online | nada confirmado | sem selo |

## Regra, em ordem

| # | Condição | Lista e mini-player | Player |
|---:|---|---|---|
| 1 | Ainda não há formato confirmado | sem selo | espaço reservado, sem texto |
| 2 | FLAC, ALAC ou WAV com bits ≥ 24 | `FLAC 24-bit` | `FLAC 24-bit · 96 kHz` |
| 3 | FLAC, ALAC ou WAV com 16 bits | `FLAC 16-bit` | `FLAC 16-bit · 44,1 kHz` |
| 4 | FLAC, ALAC ou WAV sem bits conhecidos | `FLAC` | `FLAC`, com kHz se houver |
| 5 | MP3 com bitrate medido | `MP3 320` | `MP3 · 320 kbps` |
| 6 | AAC com bitrate medido | `AAC 256` | `AAC · 256 kbps` |
| 7 | Opus com bitrate medido | `Opus 160` | `Opus · 160 kbps` |
| 8 | Vorbis com bitrate medido | `OGG 320` | `OGG · 320 kbps` |
| 9 | Com perdas, sem bitrate medido | só `MP3`, `AAC`, `Opus`, `OGG` | igual |

O nome é sempre o do codec real: ALAC mostra `ALAC` e WAV mostra `WAV`. Hoje `FormatEntity.codecLabel()` chama ALAC de FLAC.

**Bitrate medido** é o que o decodificador informa durante a reprodução ou o que está no cabeçalho do arquivo. Tamanho dividido por duração não vale, porque inclui a capa. Perto de um valor padrão (até 3% de diferença), arredonda para ele; fora disso mostra o número medido.

**Nunca escrever:** "Hi-Res" no lugar dos bits; "320" sem medir; "Lossless" para fluxo com perdas; "bit-perfect" sem `output.isBitPerfect`.

## Quando a fonte cai

Pediu FLAC e tocou YouTube: o selo mostra o que toca (`Opus 160`) e o texto ao lado diz "FLAC indisponível". Tocar abre o caminho do sinal com o motivo.

## Som puro

"Som puro" é outro indicador, separado do selo, e só aparece no player. Ligado, tem prioridade: automix, transições, normalização, pular silêncio, velocidade, equalizador e efeitos aparecem desativados com o texto "Desligado pelo Som puro". Nenhum efeito automático, incluindo o equalizador de Bluetooth, liga ou desliga o Som puro.

## Aparência

| Grupo | Fundo | Texto | Borda | Contraste |
|---|---|---|---|---:|
| Sem perdas acima de 16-bit | `ouroTinta` | `ouroClaro` | nenhuma | 11,06 |
| Sem perdas | `grafite4` | `texto` | nenhuma | 12,20 |
| Com perdas | transparente | `texto2` | `contorno`, 1 dp | 9,87 na base |

O texto já diz tudo. A cor só reforça.

## Largura

Medida com Google Sans 700 a 12 sp, mais 6 dp de cada lado na lista e 8 dp no player.

| Texto | Texto, em dp | Selo, em dp |
|---|---:|---:|
| `FLAC 24-bit` | 69,1 | 81 |
| `FLAC 16-bit` | 67,4 | 79 |
| `Opus 160` | 54,1 | 66 |
| `AAC 256` | 49,6 | 62 |
| `MP3 320` | 49,5 | 62 |
| `FLAC` | 31,0 | 43 |
| `FLAC 16-bit · 44,1 kHz` (player) | 124,8 | 141 |
| `FLAC 24-bit · 192 kHz` (player) | 121,7 | 138 |

**Lista e mini-player:** até 84 dp, nunca corta. Quem corta com reticências é o artista. **Player:** até 144 dp. Com fonte do sistema a partir de 1,5×, o selo vai para a própria linha, abaixo do artista.

---

# e) Adaptação a telas

O corte é pela **janela disponível**, não pelo modelo do aparelho. Assim tela dividida e dobrável funcionam sem caso especial.

| Janela | Navegação | Listas | Player |
|---|---|---|---|
| Menos de 360 dp de largura | Barra com 4 abas; se algum rótulo não couber em 12 sp, todas ficam só com ícone nomeado | Capa 44 dp; metadado extra sai antes do selo | Capa com a largura menos 48 dp; fileira de baixo só com ícones nomeados |
| 360 a 599 dp | Barra com rótulos | Padrão deste documento | Padrão |
| Altura menor que 480 dp (paisagem) | Trilho à esquerda | Uma coluna | Duas colunas: capa à esquerda, controles à direita |
| 600 a 839 dp (dobrável aberto, tablet em pé) | Trilho | Grade de 3 ou 4 colunas; margem de 24 dp | Duas colunas; letras no lugar da capa |
| 840 dp ou mais | Trilho | Lista e detalhe lado a lado na Biblioteca | Três áreas: capa, controles, fila ou letras |

**Player em paisagem.** A capa usa a altura inteira menos 32 dp. Na coluna da direita: origem, título, linha do sinal, barra de tempo e controles. Letras e fila trocam o lugar da capa, sem cobrir os controles.

**Dobra.** Nenhum botão fica sobre a dobradiça. Com o aparelho meio aberto, a capa fica em cima e os controles embaixo.

**Fonte grande.**

| Ajuste do Android | O que muda |
|---|---|
| até 1,3× | Nada quebra. Linhas crescem em altura. |
| 1,5× | Selo ganha linha própria. "Aleatório" vira só ícone, com nome para leitor de tela. |
| 2,0× | Fileira de baixo do player vira duas. Barra inferior mostra só ícones, com nome. Título em até 3 linhas. |

Altura de linha nunca é fixa: sempre `heightIn(min = …)`.

**Áreas do sistema.** Barra de gestos, recorte da câmera e teclado sempre por `WindowInsets`. A lista termina depois da doca, com o espaço que `PlayerDockGeometry.reservedBottomSpace` já calcula.

---

# f) Plano de implementação

Cada fatia é um commit que compila, passa no portão do `CLAUDE.md` e pode ser revertido sozinho. O portão é:

```
./gradlew :spotifycore:test :core:innertube:test :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug
```

Fatias que mexem no módulo `designsystem` rodam também os testes dele. O portão acima não os inclui.

O projeto não tem teste de captura de tela nem módulo de benchmark. A conferência visual é no aparelho, com lista de telas, e a de desempenho usa `adb shell dumpsys gfxinfo` antes e depois.

## Antes de começar: correções que o desenho pressupõe

| Correção | Quem precisa dela |
|---|---|
| UI-02 (Qobuz conectado aparece como não configurado) | Fatias 10 e 15. Sem ela, o cartão e a folha de formato mostram estado falso. |
| UI-03 (Voltar age na camada errada) | Fatias 11 e 13 |
| UI-01 (ações do menu Spotify canceladas) | Fatia 6, que mexe no menu da linha |
| UI-07 (coleção em FLAC continua com "Baixar") | Fatia 9 |
| UI-08 (busca presa no esqueleto) | Fatia 17 |
| UI-05 (playlist da casa Spotify para na faixa 100) | Fatia 18 |

UI-04, UI-06 e UI-11 são resolvidos pelas próprias fatias 10, 5 e 5 a 16. UI-09, UI-10 e UI-12 são independentes do desenho.

## Fundação

| # | Fatia | Arquivos | Depende de | Risco | Como validar |
|---:|---|---|---|---|---|
| 1 | Cores, formas, espaço | `ds:ui/theme/ZeroTheme.kt`, `YumaTheme.kt`, `Theme.kt`, `ds:ui/settings/SettingsDimensions.kt`, novo `ds:ui/theme/ZeroTokens.kt` | D4 | Médio: muda o tom de todas as telas | Teste novo que recalcula cada contraste desta seção b; conferir claro, escuro e preto puro |
| 2 | Fonte única | `ds:ui/theme/Type.kt`, `res/font` dos dois módulos, `ui/component/MarkdownText.kt` | D1 | Médio: textos mudam de largura | Teste de cobertura de caracteres; pt-BR, russo, vietnamita e hindi no aparelho; tamanho do APK antes e depois |
| 3 | Regra do selo | novo `ZeroQualityBadge`, `ui/PlaybackStateHolder.kt`, `playback/PlayerConnection.kt`, `database/.../FormatEntity.kt`, `download/QobuzDownloadLibrary.kt`, `ui/component/items/ItemBadges.kt`, `QobuzDownloadSection.kt`, `DownloadLibraryFilterSort.kt` | 1 | Médio: o filtro 24-bit de Downloads lê o texto do selo | Teste com as 9 linhas da tabela d; filtros continuam achando os mesmos arquivos |
| 4 | Painel de estado e esqueleto | os sete arquivos de c.7 | 1 | Baixo | Modo avião, conta nova, biblioteca vazia; leitor de tela |
| 5 | Voltar, botões, chips, folhas, diálogos, menus | `ui/component/YumaTopBarComponents.kt`, `ds:ui/component/YumaPopupSheet.kt`, `NewMenuComponents.kt`, `sett/SettingsMenuComponents.kt` | 1, 2 | Médio: 46 diálogos; trocar em lotes | TalkBack em cada peça; alvos de 48 dp |
| 6 | Linha de faixa | `ui/component/YumaTrackRow.kt`, `QueueItem.kt`, `SpotifyLikedTrackList.kt`, `OnlineSearchItemRow.kt` | 3, 5, UI-01 | Alto: está em quase toda lista | Lista de 1.000 faixas sem piorar quadros lentos; seleção, arrastar e menu |
| 7 | Linha de download | `DownloadEntryRow.kt`, `DownloadChildEntryRow.kt`, `QobuzDownloadSection.kt` | 3, 5 | Médio | Baixar, pausar, falhar, recuperar pelo YouTube, sem Wi-Fi |
| 8 | Doca: mini-player e barra | `ds:ui/component/FloatingNavigationToolbar.kt`, `NavigationTabItem.kt`, `MiniPlayerContentInternal.kt`, `PlayerDockHost.kt`, `PlayerDockGeometry.kt`, `ScaffoldAppState.kt`, `ds:ui/screens/Screens.kt`, `ScaffoldNavigationRail.kt` | 3, D2, D3, D8 | Alto: navegação e gestos | Testes atuais de aba e de gesto; abrir, dispensar e desfazer; 4 abas em 320 dp e em 1,5× |
| 9 | Cabeçalho de coleção | c.1, em três commits: playlists que já usam `YumaImmersiveArtworkHeader`; álbuns e curtidas Spotify; artista | 5, 6, UI-07 | Alto: oito telas | Lista de ações de a.1 conferida tela por tela |
| 10 | Folha de formato | `SpotifyPlaylistDownloadUi.kt`, `AlbumMenu.kt`, `PlaylistMenu.kt`, `SelectionMediaMetadataMenu.kt` | 5, UI-02 | Médio | Paisagem em 360 dp de altura; sem Qobuz e sem Monochrome; YouTube sempre visível |

## Telas

| # | Fatia | Arquivos | Depende de | Risco | Como validar |
|---:|---|---|---|---|---|
| 11 | Player em pé | `ui/player/player_0/` | 3, 5, 8, UI-03 | Alto | Todas as ações de a.1; Som puro ligado e desligado; troca de faixa sem tranco |
| 12 | Player em paisagem, dobrável e tablet | `PlayerLayout.kt` | 11 | Médio | Girar com música tocando; tela dividida |
| 13 | Fila e letras | `ui/player/queue_0/`, `QueueSheetHeader.kt`, `ui/component/lyrics/`, `ui/player/lyrics_0/` | 6, 11, UI-03 | Médio | Arrastar em fila de 500; letra por palavra, traduzida e romanizada |
| 14 | Downloads | `ui/screens/downloads/` | 7, 8 | Médio | Lista de funções de a.1; 1.000 arquivos |
| 15 | Integrações e Configurações | `ServicesCenterScreen.kt`, `AudioQualitySourcesScreen.kt`, `CommunityLosslessConfigSheet.kt`, `SettingsDataBuilders.kt` | 5, UI-02, D5 | Médio: credenciais | Cada situação do Monochrome da tabela c.10; nenhum segredo em tela ou log |
| 16 | Biblioteca | `ui/screens/library/` | 6, 9 | Médio | Filtros, tags, ordenação, grade e lista |
| 17 | Busca unificada | `ui/screens/search/`, `ScaffoldSearchBarHost.kt`, `ScaffoldSearchResults.kt` | 4, 6, UI-08 | Alto: é função nova | Cada fonte falha sozinha sem derrubar as outras; sem Spotify conectado |
| 18 | Início | `ui/screens/home/`, `ui/screens/spotifyhome/` | 6, 9, UI-05, D6 | Médio | Conta nova, sem rede, com e sem Spotify |
| 19 | Limpeza e medida final | componentes sem uso, chaves de D7, `app/src/main/baseline-prof.txt` | todas, D7 | Baixo | Portão da Fase 5; busca global antes de apagar cada peça |

**Busca unificada, desenho técnico.** O bloco da Biblioteca vem do banco e aparece na hora. YouTube Music e Spotify rodam em paralelo, cada um com seu esqueleto, limite de tempo e erro. Um bloco que falha mostra uma linha com "Tentar de novo". O resultado não muda de lugar depois de aparecer.

**Entrega por etapas.** As fatias 1 a 5 já mudam a aparência do app inteiro e cabem em uma versão. As fatias 6 a 10 formam a segunda. As telas podem sair uma a uma.

---

# g) Decisões do dono do app

| # | Pergunta | Recomendação | Se a resposta for não |
|---|---|---|---|
| D1 | Trocar Poppins e SF Pro por Google Sans, que já está no repositório? | **Sim, e tirar a SF Pro Display logo**, mesmo antes do redesign: a licença dela é da Apple e não cobre APK Android. | Fonte do sistema em tudo, inclusive letras. Manter a SF Pro não é opção segura. |
| D2 | Downloads vira a quarta aba da barra? | **Sim.** Baixar em FLAC é a missão do app e hoje fica a dois passos. | Três abas, com atalho fixo no topo da Biblioteca e do Início. |
| D3 | Barra inferior visível também em playlist, álbum e artista? | **Sim.** É o que "navegação consistente" pede. Custa 60 dp de altura nessas telas. | Só o mini-player continua nelas. |
| D4 | Dourado mais suave, `#D9BC74` no lugar de `#D4AF37`? | **Sim.** Atende "dourado suave" e aumenta o contraste. | Fica o atual; todos os outros tokens servem. |
| D5 | Monochrome ligado de fábrica? Hoje vem desligado, e a ordem padrão é Qobuz, depois comunidade. | **Ligado, mantendo a ordem.** Quem tem Qobuz usa a própria conta; quem não tem cai direto no Monochrome. A ordem continua editável. | Continua desligado, com o botão "Ligar" no cartão e na folha de formato. |
| D6 | Fundo colorido do Início desligado por padrão? | **Sim.** Deixa o preto como base e poupa GPU. A opção continua em Gráficos. | Continua "tonal" por padrão. |
| D7 | Remover opções sem tela que as escolha (`PlayerDesignStyleKey` V1 a V9, `PlayerBackgroundStyleKey`, `UseSystemFontKey`) e o tema aleatório ao abrir? | **Remover as três primeiras** na fatia 19, após busca global. **Manter o tema aleatório**, que tem botão e pode ter quem use. | Nada é apagado. |
| D8 | Em telefone com menos de 400 dp de largura, tirar o botão Anterior do mini-player para caber o selo? | **Sim.** De 400 dp para cima os três botões ficam. | Os três botões ficam sempre e o selo sai do mini-player nesses telefones. |

## Decisões da 2.0.94

O dono do app autorizou o plano inteiro de uma vez, então vale a recomendação de cada ponto. A página de comparação prevista no plano não foi feita: ela só existia para essa escolha.

| # | Pergunta | Decisão |
|---|---|---|
| D9 | Até onde vai a fonte do Overclock? | Títulos, botões, chips, abas e selos curtos. Nomes de música, textos e letras ficam na Google Sans. |
| D10 | Quanto o app se mexe sozinho? | Cenas vivas ligadas de fábrica, com chave própria. Desligadas em aparelho com pouca memória, onde "Desativar animações" já vem ligado. |
| D11 | Cenas em todos os temas? | Sim, uma por tema e uma por tela. |
