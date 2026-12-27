/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Última lista de versões recebida do GitHub: centenas de KB, guardadas fora dos ajustes. */
internal class ReleasesCache(
    cacheDirectory: File,
) {
    constructor(context: Context) : this(context.cacheDir)

    private val files = TextFileCache(File(cacheDirectory, "releases"), maxFiles = 2)

    suspend fun read(isPreview: Boolean): String? =
        withContext(Dispatchers.IO) { files.read(nameOf(isPreview)) }

    suspend fun write(
        isPreview: Boolean,
        json: String,
    ): Boolean = withContext(Dispatchers.IO) { files.write(nameOf(isPreview), json) }

    private fun nameOf(isPreview: Boolean) = if (isPreview) "preview" else "stable"
}
