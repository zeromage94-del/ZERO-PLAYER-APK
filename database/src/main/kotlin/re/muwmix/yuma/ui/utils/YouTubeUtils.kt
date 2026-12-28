/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.utils

enum class YTThumbQuality(
    val value: String,
) {
    MAXRES("maxresdefault"),
    HQ("hqdefault"),
    MQ("mqdefault"),
    DEFAULT("default"),
}

fun buildYTThumbnailUrl(
    videoId: String,
    quality: YTThumbQuality = YTThumbQuality.MAXRES,
): String = "https://i.ytimg.com/vi/$videoId/${quality.value}.jpg"

private val youTubeVideoId = Regex("[A-Za-z0-9_-]{11}")

/**
 * Esta capa ou, quando a música foi guardada sem nenhuma, a que o YouTube tem para o vídeo [songId]. Uma faixa que
 * trocou o FLAC pelo Opus era gravada sem capa, e o player mostrava a logo do app no lugar.
 * Continua null quando [songId] não é do YouTube (arquivo do aparelho, `spotify:…`).
 */
fun String?.orYouTubeCover(songId: String): String? =
    this?.takeIf(String::isNotBlank) ?: songId.takeIf(youTubeVideoId::matches)?.let { buildYTThumbnailUrl(it) }

private val wHPathRegex = Regex("w\\d+-h\\d+")
private val wHParamRegex = Regex("=w(\\d+)-h(\\d+)")
private val sParamRegex = Regex("=s(\\d+)")
private val brokenSAppendRegex = Regex("-s\\d+")

fun String.resize(
    width: Int? = null,
    height: Int? = null,
    smartCrop: Boolean = true,
): String {
    if (width == null && height == null) return this

    val isGoogleCdn = contains("googleusercontent.com") || contains("ggpht.com")
    val isYtimg = contains("i.ytimg.com")

    if (isGoogleCdn) {
        val w = width ?: height!!
        val h = height ?: width!!

        wHParamRegex.find(this)?.let {
            val cropFlag = if (smartCrop) "p" else "c"
            return "${split("=w")[0]}=w$w-h$h-$cropFlag-l90-rj"
        }

        if (wHPathRegex.containsMatchIn(this)) {
            return replace(wHPathRegex, "w$w-h$h")
        }

        sParamRegex.find(this)?.let { match ->
            val before = substring(0, match.range.first)
            val after = substring(match.range.last + 1)
            return "$before=s${maxOf(w, h)}${after.replace(brokenSAppendRegex, "")}"
        }

        return this
    }

    if (isYtimg) {
        return this
    }

    return this
}
