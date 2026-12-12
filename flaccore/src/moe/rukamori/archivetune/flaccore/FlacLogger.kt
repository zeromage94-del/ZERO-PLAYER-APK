package moe.rukamori.archivetune.flaccore

import java.util.logging.Level
import java.util.logging.Logger

class FlacLogger(private val tag: String) {
    /** Destino plugável dos logs do flaccore (o app liga ao Timber); null = java.util.logging. */
    fun interface Sink {
        fun log(
            level: Level,
            tag: String,
            message: String,
        )
    }

    private val logger = Logger.getLogger(tag)

    fun d(message: String) = log(Level.FINE, message)

    fun i(message: String) = log(Level.INFO, message)

    fun w(message: String) = log(Level.WARNING, message)

    fun e(message: String) = log(Level.SEVERE, message)

    private fun log(
        level: Level,
        message: String,
    ) {
        val currentSink = sink
        if (currentSink != null) {
            currentSink.log(level, tag, message)
        } else {
            logger.log(level, message)
        }
    }

    companion object {
        @Volatile
        var sink: Sink? = null
    }
}