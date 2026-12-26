package re.muwmix.yuma.download

import java.io.File

/**
 * Estado persistido de um download paralelo em múltiplos segmentos HTTP Range (`.<id>.part.meta`).
 *
 * Permite retomar um FLAC Hi-Res exatamente dos offsets gravados em cada segmento após queda de Wi-Fi
 * ou reinício do WorkManager, sem descartar dezenas/centenas de MB já gravados.
 */
internal class ParallelRangeState(
    val fingerprint: String,
    val totalBytes: Long,
    val segmentCount: Int,
    val written: LongArray,
) {
    init {
        require(totalBytes > 0L) { "totalBytes must be positive" }
        require(segmentCount > 0) { "segmentCount must be positive" }
        require(written.size == segmentCount) { "written size must equal segmentCount" }
    }

    fun totalWritten(): Long {
        var sum = 0L
        for (w in written) sum += w
        return sum
    }

    fun isComplete(): Boolean {
        for (idx in 0 until segmentCount) {
            if (written[idx] < segmentTotal(idx, totalBytes, segmentCount)) return false
        }
        return true
    }

    fun serialize(): String =
        buildString {
            append("v=").append(FORMAT_VERSION).append('\n')
            append("fp=").append(fingerprint.replace('\n', ' ').replace('\r', ' ')).append('\n')
            append("total=").append(totalBytes).append('\n')
            append("segments=").append(segmentCount).append('\n')
            append("written=").append(written.joinToString(",")).append('\n')
        }

    fun save(metaFile: File) {
        val content = serialize()
        val parent = metaFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val staging = File(parent, "${metaFile.name}.tmp")
        runCatching {
            staging.writeText(content)
            if (!staging.renameTo(metaFile)) {
                metaFile.writeText(content)
                staging.delete()
            }
        }.onFailure {
            runCatching { staging.delete() }
            runCatching { metaFile.writeText(content) }
        }
    }

    companion object {
        private const val FORMAT_VERSION = 1

        fun metaFileFor(tmpFile: File): File = File(tmpFile.parentFile, "${tmpFile.name}.meta")

        fun deleteTempAndMeta(tmpFile: File) {
            runCatching { metaFileFor(tmpFile).delete() }
            runCatching { LinearResume.sourceFileFor(tmpFile).delete() }
            runCatching { tmpFile.delete() }
        }

        fun fingerprintFor(
            songId: String,
            qualityTag: String,
            bitsPerSample: Int?,
            sampleRateHz: Int?,
            origin: String = "",
        ): String = "$songId|$qualityTag|${bitsPerSample ?: 0}|${sampleRateHz ?: 0}" + if (origin.isEmpty()) "" else "|$origin"

        fun chunkSizeFor(totalBytes: Long, segmentCount: Int): Long =
            (totalBytes + segmentCount - 1L) / segmentCount

        fun segmentStart(idx: Int, totalBytes: Long, segmentCount: Int): Long =
            idx * chunkSizeFor(totalBytes, segmentCount)

        fun segmentEnd(idx: Int, totalBytes: Long, segmentCount: Int): Long {
            val start = segmentStart(idx, totalBytes, segmentCount)
            if (start >= totalBytes) return totalBytes - 1L
            return minOf(totalBytes - 1L, start + chunkSizeFor(totalBytes, segmentCount) - 1L)
        }

        fun segmentTotal(idx: Int, totalBytes: Long, segmentCount: Int): Long {
            val start = segmentStart(idx, totalBytes, segmentCount)
            if (start >= totalBytes) return 0L
            return segmentEnd(idx, totalBytes, segmentCount) - start + 1L
        }

        fun parse(text: String): ParallelRangeState? {
            var version = -1
            var fp: String? = null
            var total = -1L
            var segments = -1
            var writtenRaw: String? = null
            for (line in text.lineSequence()) {
                val sep = line.indexOf('=')
                if (sep <= 0) continue
                val key = line.substring(0, sep)
                val value = line.substring(sep + 1)
                when (key) {
                    "v" -> version = value.toIntOrNull() ?: return null
                    "fp" -> fp = value
                    "total" -> total = value.toLongOrNull() ?: return null
                    "segments" -> segments = value.toIntOrNull() ?: return null
                    "written" -> writtenRaw = value
                }
            }
            if (version != FORMAT_VERSION || fp.isNullOrBlank() || total <= 0L || segments <= 0 || writtenRaw.isNullOrBlank()) {
                return null
            }
            val parts = writtenRaw.split(',')
            if (parts.size != segments) return null
            val written = LongArray(segments)
            for (idx in 0 until segments) {
                val w = parts[idx].toLongOrNull() ?: return null
                val maxForSeg = segmentTotal(idx, total, segments)
                if (w < 0L || w > maxForSeg) return null
                written[idx] = w
            }
            return ParallelRangeState(
                fingerprint = fp,
                totalBytes = total,
                segmentCount = segments,
                written = written,
            )
        }

        fun loadValid(
            metaFile: File,
            tmpFile: File,
            expectedFingerprint: String,
            expectedTotalBytes: Long,
            expectedSegmentCount: Int,
        ): ParallelRangeState? {
            if (!metaFile.exists() || !tmpFile.exists()) return null
            if (tmpFile.length() != expectedTotalBytes) return null
            val parsed = runCatching { parse(metaFile.readText()) }.getOrNull() ?: return null
            if (parsed.fingerprint != expectedFingerprint) return null
            if (parsed.totalBytes != expectedTotalBytes) return null
            if (parsed.segmentCount != expectedSegmentCount) return null
            return parsed
        }
    }
}
