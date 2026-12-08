package moe.rukamori.archivetune.db

/**
 * Converte uma consulta livre do usuário em expressão SQLite FTS4 MATCH segura por prefixo.
 * Exemplo: "tame impala - loser (2025)" -> "tame* impala* loser* 2025*"
 */
object FtsQuerySanitizer {
    private val TOKEN_SPLIT = Regex("""[^\p{L}\p{N}]+""")
    private val FTS_OPERATORS = setOf("AND", "OR", "NOT", "NEAR")

    fun toFtsPrefixQuery(raw: String): String? {
        val tokens = TOKEN_SPLIT
            .split(raw.trim())
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.uppercase() !in FTS_OPERATORS }
            .take(8)
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "$it*" }
    }
}
