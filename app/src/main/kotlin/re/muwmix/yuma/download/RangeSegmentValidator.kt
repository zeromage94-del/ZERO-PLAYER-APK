package re.muwmix.yuma.download

import java.net.HttpURLConnection

/**
 * Regras do download paralelo por HTTP Range. Cada segmento é gravado na sua posição do arquivo,
 * então só vale uma resposta `206 Partial Content` cujo `Content-Range` comece exatamente no byte
 * pedido, não passe do fim do segmento e informe o mesmo tamanho total. Um `200 OK` (servidor que
 * ignora Range) entrega o arquivo desde o byte 0 e corromperia o FLAC se fosse gravado no meio.
 */
object RangeSegmentValidator {
    private val CONTENT_RANGE = Regex("""^\s*bytes\s+(\d+)-(\d+)/(\d+|\*)\s*$""", RegexOption.IGNORE_CASE)

    fun isValidPartialSegment(
        code: Int,
        contentRange: String?,
        expectedStart: Long,
        expectedEnd: Long,
        expectedTotal: Long,
    ): Boolean {
        if (code != HttpURLConnection.HTTP_PARTIAL) return false
        val match = CONTENT_RANGE.matchEntire(contentRange ?: return false) ?: return false
        val start = match.groupValues[1].toLongOrNull() ?: return false
        val end = match.groupValues[2].toLongOrNull() ?: return false
        val total = match.groupValues[3].toLongOrNull() ?: return false // "*" = total desconhecido
        return start == expectedStart && end in start..expectedEnd && total == expectedTotal
    }

    /**
     * O `206` pedido com `Range: bytes=[have]-` continua mesmo o parcial de [have] bytes? Precisa
     * começar no byte seguinte e, quando os dois lados informam, ser um arquivo do mesmo tamanho.
     */
    fun continuesPartial(
        contentRange: String?,
        have: Long,
        expectedTotal: Long?,
    ): Boolean {
        val match = CONTENT_RANGE.matchEntire(contentRange ?: return false) ?: return false
        if (match.groupValues[1].toLongOrNull() != have) return false
        val total = match.groupValues[3].toLongOrNull() ?: return true
        return expectedTotal == null || total == expectedTotal
    }
}
