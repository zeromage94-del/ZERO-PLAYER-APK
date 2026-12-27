package re.muwmix.yuma.core.common.math

fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction
