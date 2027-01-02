/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

/**
 * Busca cada item uma vez enquanto a tela existir. Gravar o resultado faz o banco avisar de novo: sem esta memória,
 * um artista que também não tem foto no YouTube era buscado e gravado sem parar. Quem falhou pode tentar de novo.
 */
internal class FetchOnce {
    private val fetched = HashSet<String>()

    suspend fun <T> each(
        items: List<T>,
        id: (T) -> String,
        fetch: suspend (T) -> Result<*>,
    ) {
        items.forEach { item ->
            if (id(item) !in fetched && fetch(item).isSuccess) fetched += id(item)
        }
    }
}
