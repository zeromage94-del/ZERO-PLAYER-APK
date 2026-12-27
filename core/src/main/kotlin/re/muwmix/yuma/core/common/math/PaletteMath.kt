package re.muwmix.yuma.core.common.math

const val FALLBACK_COLOR_ARGB = 0xFF1DB954.toInt()

const val MIN_VISIBLE_RGB_SUM = 36
const val MIN_VISIBLE_PIXEL_ALPHA = 28
const val ACCURATE_CUTOFF_CHROMA = 3.5
const val ACCURATE_REPRESENTATIVE_PIXEL_CHROMA_THRESHOLD = 6.0
const val ACCURATE_CHROMA_ABOVE_WEIGHT = 0.14
const val ACCURATE_CHROMA_BELOW_WEIGHT = 0.04
const val ACCURATE_FIDELITY_HUE_WINDOW = 52.0
const val ACCURATE_FIDELITY_CHROMA_WINDOW = 18.0
const val ACCURATE_FIDELITY_TONE_WINDOW = 18.0
const val ACCURATE_FIDELITY_HUE_WEIGHT = 28.0
const val ACCURATE_FIDELITY_CHROMA_WEIGHT = 14.0
const val ACCURATE_FIDELITY_TONE_WEIGHT = 6.0
const val ACCURATE_EXCESS_CHROMA_PENALTY_START = 8.0
const val ACCURATE_EXCESS_CHROMA_PENALTY_WEIGHT = 0.38
const val ACCURATE_LOCAL_REFINEMENT_HUE_WINDOW = 18.0
const val ACCURATE_LOCAL_REFINEMENT_BLEND_RATIO = 0.72f
const val ACCURATE_REPRESENTATIVE_BLEND_RATIO = 0.42f
const val MIN_REPRESENTATIVE_PIXEL_RATIO = 0.04
const val MIN_REFINEMENT_PIXEL_RATIO = 0.08

fun blendArgb(firstArgb: Int, secondArgb: Int, ratio: Float): Int {
    val clampedRatio = ratio.coerceIn(0f, 1f)
    val inverseRatio = 1f - clampedRatio
    val alpha = java.lang.Math.round(((firstArgb ushr 24) and 0xFF) * inverseRatio + ((secondArgb ushr 24) and 0xFF) * clampedRatio).coerceIn(0, 255)
    val red = java.lang.Math.round(((firstArgb ushr 16) and 0xFF) * inverseRatio + ((secondArgb ushr 16) and 0xFF) * clampedRatio).coerceIn(0, 255)
    val green = java.lang.Math.round(((firstArgb ushr 8) and 0xFF) * inverseRatio + ((secondArgb ushr 8) and 0xFF) * clampedRatio).coerceIn(0, 255)
    val blue = java.lang.Math.round((firstArgb and 0xFF) * inverseRatio + (secondArgb and 0xFF) * clampedRatio).coerceIn(0, 255)
    return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}

fun averageColorArgb(pixels: IntArray, fallbackArgb: Int = FALLBACK_COLOR_ARGB): Int {
    if (pixels.isEmpty()) return fallbackArgb
    var r = 0L
    var g = 0L
    var b = 0L
    for (argb in pixels) {
        r += (argb ushr 16) and 0xFF
        g += (argb ushr 8) and 0xFF
        b += argb and 0xFF
    }
    val size = pixels.size.toLong()
    return (0xFF shl 24) or ((r / size).toInt() shl 16) or ((g / size).toInt() shl 8) or (b / size).toInt()
}

fun lerpDouble(start: Double, stop: Double, fraction: Double): Double =
    start + ((stop - start) * fraction.coerceIn(0.0, 1.0))

fun packArgb(alpha: Int, red: Int, green: Int, blue: Int): Int =
    (alpha shl 24) or (red shl 16) or (green shl 8) or blue

fun sanitizeDegreesInt(degrees: Int): Int {
    val mod = degrees % 360
    return if (mod < 0) mod + 360 else mod
}

fun differenceDegrees(a: Double, b: Double): Double =
    180.0 - kotlin.math.abs(kotlin.math.abs(a - b) - 180.0)

fun differenceDegrees(a: Float, b: Float): Float {
    val diffRaw = kotlin.math.abs(a - b)
    return kotlin.math.min(diffRaw, 360f - diffRaw)
}

fun isVisiblePixel(alpha: Int, red: Int, green: Int, blue: Int): Boolean =
    alpha >= MIN_VISIBLE_PIXEL_ALPHA && (red + green + blue) > MIN_VISIBLE_RGB_SUM

fun calculateRepresentativePixelWeight(chroma: Double, tone: Double): Double =
    1.0 + (((chroma - ACCURATE_REPRESENTATIVE_PIXEL_CHROMA_THRESHOLD) / 24.0).coerceAtLeast(0.0) * 0.42) + (tone / 100.0)

fun calculateRefinementPixelWeight(hueDistance: Double, chroma: Double): Double =
    1.0 + ((ACCURATE_LOCAL_REFINEMENT_HUE_WINDOW - hueDistance) / ACCURATE_LOCAL_REFINEMENT_HUE_WINDOW) + ((chroma - ACCURATE_CUTOFF_CHROMA) / 32.0).coerceAtLeast(0.0)

fun calculateRepresentativeFidelityScore(
    candidateHue: Double,
    candidateChroma: Double,
    candidateTone: Double,
    representativeHue: Double,
    representativeChroma: Double,
    representativeTone: Double,
): Double {
    val hueDistance = differenceDegrees(candidateHue, representativeHue)
    val chromaDistance = kotlin.math.abs(candidateChroma - representativeChroma)
    val toneDistance = kotlin.math.abs(candidateTone - representativeTone)

    val hueScore = ((ACCURATE_FIDELITY_HUE_WINDOW - hueDistance).coerceAtLeast(0.0) / ACCURATE_FIDELITY_HUE_WINDOW) * ACCURATE_FIDELITY_HUE_WEIGHT
    val chromaScore = ((ACCURATE_FIDELITY_CHROMA_WINDOW - chromaDistance).coerceAtLeast(0.0) / ACCURATE_FIDELITY_CHROMA_WINDOW) * ACCURATE_FIDELITY_CHROMA_WEIGHT
    val toneScore = ((ACCURATE_FIDELITY_TONE_WINDOW - toneDistance).coerceAtLeast(0.0) / ACCURATE_FIDELITY_TONE_WINDOW) * ACCURATE_FIDELITY_TONE_WEIGHT
    return hueScore + chromaScore + toneScore
}

fun calculateExcessChromaPenalty(
    candidateChroma: Double,
    representativeChroma: Double,
): Double {
    val excessChroma = candidateChroma - representativeChroma - ACCURATE_EXCESS_CHROMA_PENALTY_START
    return if (excessChroma <= 0.0) 0.0 else excessChroma * ACCURATE_EXCESS_CHROMA_PENALTY_WEIGHT
}

fun calculateHueExcitedProportions(
    huePopulation: IntArray,
    populationSum: Double,
): DoubleArray {
    val hueExcitedProportions = DoubleArray(360)
    for (hue in 0 until 360) {
        val proportion = huePopulation[hue] / populationSum
        for (neighbor in hue - 14..hue + 15) {
            val wrappedHue = sanitizeDegreesInt(neighbor)
            hueExcitedProportions[wrappedHue] += proportion
        }
    }
    return hueExcitedProportions
}

fun calculateMonetScore(
    excitedProportion: Double,
    weightProportion: Double,
    chroma: Double,
    effectiveTargetChroma: Double,
    fidelityScore: Double,
    excessChromaPenalty: Double,
): Double {
    val proportionScore = excitedProportion * 100.0 * weightProportion
    val chromaWeight = if (chroma < effectiveTargetChroma) ACCURATE_CHROMA_BELOW_WEIGHT else ACCURATE_CHROMA_ABOVE_WEIGHT
    val chromaScore = (chroma - effectiveTargetChroma) * chromaWeight
    return proportionScore + chromaScore + fidelityScore - excessChromaPenalty
}
