package re.muwmix.yuma.download

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Falhas reais de cada download FLAC, por id de trabalho do WorkManager.
 *
 * O `runAttemptCount` do WorkManager também sobe quando o sistema interrompe o trabalho (Wi-Fi que
 * caiu, app encerrado, limite de tempo em segundo plano). Usado como contador de falhas, bastavam
 * duas quedas de Wi-Fi para a fila inteira passar a pedir FLAC 16-bit, e cinco para desistir do
 * lossless na primeira resposta ruim, sem o servidor ter falhado uma única vez.
 */
internal class DownloadAttemptLedger(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** [total]: todas as falhas; [transfer]: só as do servidor de arquivos, depois de achar a faixa. */
    data class Failures(val total: Int = 0, val transfer: Int = 0)

    fun failuresOf(workId: String): Failures = parse(prefs.getString(workId, null))?.first ?: Failures()

    fun record(workId: String, inTransfer: Boolean): Failures =
        synchronized(LOCK) {
            val before = failuresOf(workId)
            val after = Failures(before.total + 1, before.transfer + if (inTransfer) 1 else 0)
            prefs.edit {
                putString(workId, "${after.total},${after.transfer},${clock()}")
                staleIds().forEach { if (it != workId) remove(it) }
            }
            after
        }

    fun clear(workId: String) {
        if (prefs.contains(workId)) prefs.edit { remove(workId) }
    }

    /** Trabalhos cancelados nunca chegam a [clear]: os registros deles saem pela idade. */
    private fun staleIds(): List<String> {
        val all = prefs.all
        if (all.size < PRUNE_FROM_SIZE) return emptyList()
        val oldest = clock() - MAX_AGE_MS
        return all.filter { (_, value) -> (parse(value as? String)?.second ?: 0L) < oldest }.keys.toList()
    }

    private fun parse(raw: String?): Pair<Failures, Long>? {
        val parts = raw?.split(',')?.takeIf { it.size == 3 } ?: return null
        val total = parts[0].toIntOrNull() ?: return null
        val transfer = parts[1].toIntOrNull() ?: return null
        return Failures(total, transfer) to (parts[2].toLongOrNull() ?: return null)
    }

    companion object {
        private const val PREFS_NAME = "flac_download_attempts"
        private const val PRUNE_FROM_SIZE = 200
        private const val MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L
        private val LOCK = Any()

        fun of(context: Context) =
            DownloadAttemptLedger(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    }
}
