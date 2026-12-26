package re.muwmix.yuma.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.constants.AutoDownloadLyricsWithFlacKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.lrclib.LrcLib
import re.muwmix.yuma.utils.PreferenceStore
import timber.log.Timber
import java.io.File

/**
 * Busca e salva letras sincronizadas (`.lrc` + Room [LyricsEntity]) junto com downloads FLAC
 * para reprodução 100% offline. Best-effort: nunca atrasa nem falha o download de áudio.
 */
internal object FlacLyricsSidecar {
    private const val TAG = "FlacLyricsSidecar"
    private const val FETCH_TIMEOUT_MS = 8_000L
    private const val MIN_USEFUL_LENGTH = 20

    fun isUsefulLyrics(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        return text.length >= MIN_USEFUL_LENGTH && text != LyricsEntity.LYRICS_NOT_FOUND
    }

    /**
     * Grava `<baseName>.lrc` ao lado do FLAC quando o destino suporta arquivos de texto (FileFolder / SAF).
     * Em MediaStore (`MediaStore.Audio.Media`) o Android recusa `text/plain`; nesses casos o Room
     * [LyricsEntity] já garante letras sincronizadas 100% offline dentro do Zero Player.
     */
    fun writeSidecar(
        target: AlbumFolder,
        baseName: String,
        lyrics: String,
    ): Boolean {
        if (!isUsefulLyrics(lyrics) || baseName.isBlank()) return false
        return when (target) {
            is AlbumFolder.FileFolder -> {
                if (!target.writable) return false
                runCatching {
                    val file = File(target.dir, "$baseName.lrc")
                    if (!file.exists() || file.length() == 0L) {
                        file.writeText(lyrics, Charsets.UTF_8)
                    }
                    true
                }.getOrDefault(false)
            }

            is AlbumFolder.Saf -> {
                if (!target.writable) return false
                runCatching {
                    val wantedName = "$baseName.lrc"
                    val existing = target.dir.findFile(wantedName)
                    if (existing != null && existing.length() > 0L) return true
                    val saved =
                        target.write(baseName = baseName, ext = "lrc", mime = "text/plain") { out ->
                            out.write(lyrics.toByteArray(Charsets.UTF_8))
                        }
                    saved.bytes > 0L
                }.getOrDefault(false)
            }

            is AlbumFolder.MediaStoreFolder -> false
        }
    }

    /**
     * Busca a letra (Room primeiro, depois uma única requisição ao LrcLib) e persiste no Room.
     * Deve ser chamado fora do `diskWriteSemaphore` (em paralelo com o download de áudio) para
     * nunca bloquear o slot de escrita em disco com I/O de rede.
     */
    suspend fun fetchLyrics(
        database: MusicDatabase,
        songId: String,
        title: String,
        artist: String,
        durationSeconds: Int,
        enabled: Boolean = PreferenceStore.get(AutoDownloadLyricsWithFlacKey) ?: true,
        timeoutMs: Long = FETCH_TIMEOUT_MS,
    ): String? {
        if (!enabled || songId.isBlank() || title.isBlank()) return null
        return try {
            val existing = runCatching { database.getLyricsById(songId)?.lyrics }.getOrNull()
            if (isUsefulLyrics(existing)) {
                return existing!!.trim()
            }
            val fetched =
                withTimeoutOrNull(timeoutMs) {
                    LrcLib.getLyrics(
                        title = title,
                        artist = artist,
                        duration = durationSeconds.takeIf { it > 0 } ?: -1,
                    ).getOrNull()
                }
            if (!isUsefulLyrics(fetched)) return null
            val clean = fetched!!.trim()
            runCatching {
                database.query {
                    upsert(
                        LyricsEntity(
                            id = songId,
                            lyrics = clean,
                            source = LyricsEntity.Source.REMOTE.value,
                        ),
                    )
                }
            }
            Timber.tag(TAG).d("Letra offline obtida para '%s' (%d chars)", title, clean.length)
            clean
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).d("Letra offline indisponível para '%s': %s", title, e.message.orEmpty())
            null
        }
    }

    /**
     * Grava o sidecar `.lrc` diretamente a partir do texto já resolvido (sem I/O de rede).
     * Seguro para chamar dentro de `diskWriteSemaphore`.
     */
    fun saveResolvedSidecar(
        target: AlbumFolder,
        baseName: String,
        resolvedLyrics: String?,
        enabled: Boolean = PreferenceStore.get(AutoDownloadLyricsWithFlacKey) ?: true,
    ): Boolean {
        if (!enabled || !isUsefulLyrics(resolvedLyrics)) return false
        return writeSidecar(target, baseName, resolvedLyrics!!.trim())
    }

    suspend fun fetchAndSave(
        database: MusicDatabase,
        target: AlbumFolder,
        songId: String,
        title: String,
        artist: String,
        durationSeconds: Int,
        baseName: String,
        enabled: Boolean = PreferenceStore.get(AutoDownloadLyricsWithFlacKey) ?: true,
        resolvedLyrics: String? = null,
        alreadyAttempted: Boolean = false,
    ) {
        if (!enabled || songId.isBlank() || title.isBlank()) return
        if (isUsefulLyrics(resolvedLyrics)) {
            writeSidecar(target, baseName, resolvedLyrics!!.trim())
            return
        }
        if (alreadyAttempted) return
        val clean =
            fetchLyrics(
                database = database,
                songId = songId,
                title = title,
                artist = artist,
                durationSeconds = durationSeconds,
                enabled = enabled,
            ) ?: return
        writeSidecar(target, baseName, clean)
        Timber.tag(TAG).d("Letra offline salva para '%s' (%d chars)", title, clean.length)
    }
}
