package re.muwmix.yuma.constants

enum class FlacQuality(val streamQuality: Int) {
    MP3_320(5),
    CD(6),
    HI_RES(7),
    MAX(27);

    val isLossy: Boolean get() = this == MP3_320

    companion object {
        /** Qualidades sem perdas válidas para downloads FLAC. */
        val losslessEntries: List<FlacQuality> = listOf(CD, HI_RES, MAX)
    }
}
