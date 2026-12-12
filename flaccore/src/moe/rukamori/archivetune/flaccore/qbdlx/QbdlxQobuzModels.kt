package moe.rukamori.archivetune.flaccore.qbdlx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Ported from Stash (GPL-3.0)
 * Original source: com.stash.data.download.lossless.qbdlx.QbdlxQobuzModels.kt
 */

// ── catalog/search ─────────────────────────────────────────────────────
@Serializable
data class QbdlxSearchResponse(val tracks: QbdlxTrackList = QbdlxTrackList())

@Serializable
data class QbdlxTrackList(val items: List<QbdlxTrack> = emptyList())

@Serializable
data class QbdlxTrack(
    val id: Long = 0,
    val title: String = "",
    /** "Live", "Remix", "Acoustic", "Remastered 2011"... — o Qobuz põe a versão fora do título. */
    val version: String? = null,
    val isrc: String? = null,
    val duration: Int = 0,                        // seconds
    val streamable: Boolean = true,
    val performer: QbdlxPerformer? = null,
    @SerialName("maximum_bit_depth") val maximumBitDepth: Int = 0,
    @SerialName("maximum_sampling_rate") val maximumSamplingRate: Float = 0f,  // kHz
    val album: QbdlxAlbum? = null,
    @SerialName("track_number") val trackNumber: Int? = null,
    @SerialName("media_number") val mediaNumber: Int? = null,
)

@Serializable data class QbdlxPerformer(val name: String = "")
@Serializable
data class QbdlxAlbum(
    val image: QbdlxImage? = null,
    val title: String? = null,
    @SerialName("release_date_original") val releaseDate: String? = null,
    val genre: QbdlxGenre? = null,
)
@Serializable data class QbdlxGenre(val name: String? = null)
@Serializable data class QbdlxImage(val large: String? = null, val small: String? = null, val thumbnail: String? = null)

// ── track/getFileUrl ───────────────────────────────────────────────────
@Serializable
data class QbdlxFileUrl(
    val url: String? = null,
    @SerialName("format_id") val formatId: Int = 0,
    @SerialName("bit_depth") val bitDepth: Int = 0,
    @SerialName("sampling_rate") val samplingRate: Float = 0f, // kHz
    val sample: Boolean = false,
    val restrictions: List<QbdlxRestriction> = emptyList(),
)

@Serializable data class QbdlxRestriction(val code: String = "")

// ── user/get (validação da conta do próprio usuário) ───────────────────
@Serializable
data class QbdlxUser(
    val id: Long = 0,
    @SerialName("display_name") val displayName: String? = null,
    val login: String? = null,
    @SerialName("country_code") val countryCode: String? = null,
    val credential: QbdlxCredential? = null,
)

@Serializable
data class QbdlxCredential(
    val label: String? = null,
    val parameters: QbdlxCredentialParameters? = null,
)

@Serializable
data class QbdlxCredentialParameters(
    @SerialName("short_label") val shortLabel: String? = null,
    @SerialName("lossy_streaming") val lossyStreaming: Boolean? = null,
    @SerialName("lossless_streaming") val losslessStreaming: Boolean? = null,
    @SerialName("hires_streaming") val hiresStreaming: Boolean? = null,
    @SerialName("hires_purchases_streaming") val hiresPurchasesStreaming: Boolean? = null,
)

/** Resumo verificado da conta: o que a assinatura realmente permite. */
data class QbdlxAccountInfo(
    val name: String,
    val country: String?,
    val plan: String?,
    val lossless: Boolean,
    val hiRes: Boolean,
)
