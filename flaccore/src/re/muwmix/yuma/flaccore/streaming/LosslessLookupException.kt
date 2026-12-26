package re.muwmix.yuma.flaccore.streaming

import java.io.IOException

/**
 * Consulta de download que terminou sem uma resposta confiável sobre a faixa.
 *
 * Um `null` no caminho de download significa "a fonte respondeu e a faixa não está no catálogo".
 * Limite de requisições, erro do servidor, sessão vencida ou fonte desligada não dizem nada sobre o
 * catálogo: tratá-los como faixa ausente mandava a playlist inteira para o YouTube Music e marcava
 * as faixas como "sem lossless" por dias.
 */
class LosslessLookupException(
    val kind: Kind,
    message: String,
) : IOException(message) {
    enum class Kind {
        /** Problema passageiro (429, 5xx, rede): vale repetir a consulta mais tarde. */
        RETRY_LATER,

        /** A fonte não respondeu, e repetir em seguida não ajuda (sessão vencida, servidor em pausa). */
        UNANSWERED,

        /** Fonte desligada ou sem conta: não participou da busca. */
        DISABLED,
    }
}
