/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

private const val MaxReportedTraceChars = 16_000

fun reportException(throwable: Throwable) {
    // Erros do Ktor trazem a URL com `?key=...` na mensagem: nunca vão para o logcat sem passar pelo filtro.
    System.err.println(LogSanitizer.sanitize(throwable.stackTraceToString(), maxLength = MaxReportedTraceChars))
}

@Suppress("DEPRECATION")
fun setAppLocale(
    context: Context,
    locale: Locale,
) {
    val config = Configuration(context.resources.configuration)
    config.setLocale(locale)
    context.resources.updateConfiguration(config, context.resources.displayMetrics)
}
