package moe.rukamori.archivetune.flaccore.qbdlx

/**
 * O campo App Secret aceita vários secrets (o player web do Qobuz traz alguns e só um combina com
 * o App ID). Eles podem chegar separados por vírgula, ponto e vírgula, espaço ou quebra de linha;
 * ficam guardados sempre separados por vírgula, para nunca virarem uma string única inválida.
 */
object QobuzSecrets {
    private val SEPARATORS = Regex("[\\s,;]+")

    /** Lista de secrets candidatos, na ordem em que foram colados, sem vazios. */
    fun parse(raw: String?): List<String> =
        raw.orEmpty().split(SEPARATORS).map(String::trim).filter(String::isNotEmpty)

    /** Forma canônica para gravar: secrets separados por vírgula. */
    fun normalize(raw: String?): String = parse(raw).joinToString(",")
}
