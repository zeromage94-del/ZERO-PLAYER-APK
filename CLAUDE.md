# Zero Player — Regras Obrigatorias do Projeto

- **Missao do app:** downloads reais em FLAC via token Qobuz; conversao de playlists do Spotify e YouTube Music para FLAC (mantendo SEMPRE visivel e funcional a opcao YouTube Music Opus/AAC); player audiofilo 24-bit/Hi-Res em Audio Puro (sem alterar audio original quando efeitos estiverem desligados); IA exclusivamente Gemini e OpenRouter Free, com a chave do proprio usuario.
- **Escopo estrito:** execute APENAS o que foi pedido na fase atual. NAO faca refatoracoes, criacao de guardrails ou mudancas extras nao solicitadas. Em caso de duvida, pergunte antes de agir.
- **Honestidade absoluta:** NUNCA simule testes, builds ou resultados. So declare aprovado o que foi realmente executado no terminal/dispositivo.
- **Git seguro:** NUNCA rode `git push`, `git reset --hard` ou force-push sem autorizacao explicita.
- **Integracoes removidas:** NUNCA manter nem reintroduzir Discord, Last.fm, ListenBrainz, Tidal, Shazam, Canvas, MusicTogether/Party, Addons, Stage ou AOD.
- **Exclusao segura:** antes de apagar qualquer arquivo/classe/chave morta, valide referencias globais (Hilt/DI, XML, ProGuard, rotas). NUNCA apague `desktop/` sem autorizacao.
- **Portao de qualidade (Fases 1 a 4):** antes de commitar, rode a variante padrao `./gradlew :spotifycore:test :core:innertube:test :flaccore:test :database:testDebugUnitTest :app:testGmsMobileUniversalDebugUnitTest :app:assembleGmsMobileUniversalDebug`. O `assembleDebug` completo compila 20 variantes (gms/foss x mobile/tv x 5 ABIs) e estoura memoria no KSP; o `testDebugUnitTest` da raiz nao roda os testes do `:app` (que so existem por variante com flavor).
- **Portao da FASE 5:** build completo `./gradlew testDebugUnitTest assembleDebug assembleRelease` (Release com R8/minify).