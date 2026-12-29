/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import android.util.Log
import java.util.Calendar

/**
 * Lê uma linha do logcat nos formatos `-v time` (`I/Tag( 123): msg`) e `-v threadtime` (`123 456 I Tag : msg`).
 * Alguns aparelhos com Android 15 ou mais novo ignoram o formato pedido, ou acrescentam ano, microssegundos, fuso e uid.
 */
internal object LogcatLineParser {
    private const val TIMESTAMP =
        """^(?:(\d{4})-)?(\d{2})-(\d{2}) (\d{2}):(\d{2}):(\d{2})\.(\d{3})\d*(?: [+-]\d{4})?\s+"""
    private val brief = Regex(TIMESTAMP + """([VDIWEFA])/(.*?)\(\s*\d+\):(?: (.*))?$""")
    private val threadTime = Regex(TIMESTAMP + """(?:\S+\s+)?\d+\s+\d+\s+([VDIWEFA])\s+(.*?)\s*:(?: (.*))?$""")

    fun parse(
        line: String,
        currentYear: Int,
    ): LogEntry? {
        val text = line.trimEnd()
        val values = (brief.matchEntire(text) ?: threadTime.matchEntire(text))?.groupValues ?: return null
        val time =
            Calendar.getInstance().apply {
                clear()
                set(
                    values[1].toIntOrNull() ?: currentYear,
                    values[2].toInt() - 1,
                    values[3].toInt(),
                    values[4].toInt(),
                    values[5].toInt(),
                    values[6].toInt(),
                )
                set(Calendar.MILLISECOND, values[7].toInt())
            }.timeInMillis
        val level =
            when (values[8]) {
                "V" -> Log.VERBOSE
                "D" -> Log.DEBUG
                "I" -> Log.INFO
                "W" -> Log.WARN
                else -> Log.ERROR
            }
        return LogEntry(time = time, level = level, tag = values[9].trim(), message = values[10])
    }

    /**
     * Ruído contínuo do framework Android/OEM (votos de taxa de quadros, bufferpool de codec,
     * IME/InputTransport) que só enche o visualizador de logs sem ajudar no diagnóstico do app.
     */
    fun isFrameworkNoise(entry: LogEntry): Boolean {
        if (entry.level >= Log.WARN) return false
        val tag = entry.tag.orEmpty()
        val msg = entry.message
        return when {
            tag == "View" && msg.startsWith("setRequestedFrameRate") -> true
            tag.startsWith("VRI[") &&
                (msg.startsWith("call setFrameRateCategory") || msg.startsWith("ViewPostIme")) -> true
            tag == "AidlBufferPool" || tag == "AidlBufferPoolAcc" -> true
            tag == "CCodecConfig" || tag == "ReflectedParamUpdater" -> true
            tag == "ImeTracker" || tag == "InputTransport" || tag == "InsetsSourceConsumer" -> true
            tag == "Kumiho-Kumiho" -> true
            else -> false
        }
    }
}

/**
 * Junta os registros do app, os do logcat e o histórico de desempenho, em ordem e sem repetição. As linhas
 * PerfTelemetry vêm só de [performance]: no GlobalLog elas somem quando ele enche, e no logcat apareceriam em dobro.
 */
internal fun mergeLogEntries(
    appLogs: List<LogEntry>,
    logcat: List<LogEntry>,
    performance: List<PerformanceSnapshot>,
    sinceMs: Long = 0L,
): List<LogEntry> {
    val seen = HashSet<String>()
    return ((appLogs + logcat).filter { it.tag != PerformanceTelemetry.TAG } + performance.map(PerformanceSnapshot::toLogEntry))
        .filter { it.time >= sinceMs }
        .sortedBy { it.time }
        .filter { seen.add("${it.time / 100}|${it.level}|${it.message.take(80)}") }
}

internal fun PerformanceSnapshot.toLogEntry() =
    LogEntry(time = timeMs, level = Log.INFO, tag = PerformanceTelemetry.TAG, message = formatLogLine())
