package re.muwmix.yuma.playback.resolvers

import re.muwmix.yuma.constants.PlaybackSource

internal fun shouldBypassFlac(
    lowData: Boolean,
    metered: Boolean,
    carLightweightStreaming: Boolean = false,
): Boolean = (lowData && metered) || carLightweightStreaming

internal fun effectiveSource(
    source: PlaybackSource,
    shouldBypassFlac: Boolean,
): PlaybackSource = if (shouldBypassFlac) PlaybackSource.YT_MUSIC else source

internal fun updateActualPlaybackSources(
    current: Map<String, PlaybackSource>,
    mediaId: String,
    source: PlaybackSource,
    currentPlayingId: String?,
): Map<String, PlaybackSource> {
    if (mediaId.isBlank()) return current
    val updated = LinkedHashMap<String, PlaybackSource>(current)
    updated.remove(mediaId)
    updated[mediaId] = source
    while (updated.size > 32) {
        val oldest = updated.keys.firstOrNull { it != currentPlayingId } ?: break
        updated.remove(oldest)
    }
    return updated
}
