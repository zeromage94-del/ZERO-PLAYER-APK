package re.muwmix.yuma.home.effects

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalAnimationsDisabled
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@Composable
fun MeshBackground(
    modifier: Modifier = Modifier,
    parallaxEnabled: Boolean = true,
    parallaxSensitivity: Float = 0.6f,
    brightness: Float = 1f,
    isVisible: Boolean = true,
) {
    val disableAnimations = LocalAnimationsDisabled.current
    val context = LocalContext.current
    val parallaxState = rememberParallaxState(
        enableParallax = parallaxEnabled && !disableAnimations,
        sensitivity = parallaxSensitivity,
        isVisible = isVisible,
        context = context
    )
    val time = rememberAnimatedTime(
        speedMultiplier = if (disableAnimations) 0f else 1f,
        isVisible = isVisible,
        label = "MeshBackground",
    )

    val animatedPrimaryColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.primary,
        animationSpec = tween(1000, easing = FastOutSlowInEasing),
        label = "meshPrimaryColor",
    )
    val animatedSecondaryColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.secondary,
        animationSpec = tween(1000, easing = FastOutSlowInEasing),
        label = "meshSecondaryColor",
    )
    val animatedTertiaryColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.tertiary,
        animationSpec = tween(1000, easing = FastOutSlowInEasing),
        label = "meshTertiaryColor",
    )
    val alphaScale = brightness.coerceIn(0.1f, 2f)

    // Generate mesh grid - random offsets and Z amplitudes per node
    val meshNodes = remember { generateMeshGrid() }

    // Reused on every frame: the projected x, y of each node and one path per colour.
    val projected = remember { FloatArray(meshNodes.size * 2) }
    val cellPaths = remember { List(MESH_COLORS) { Path() } }
    // The two triangles of a cell share this edge, so it is blended twice.
    val diagonalPaths = remember { List(MESH_COLORS) { Path() } }
    // Smoothed tilt integrated at the 30fps background draw tick (no 120Hz Animatable spring).
    val smoothedTilt = remember { FloatArray(2) }

    Spacer(
        modifier = modifier.fillMaxSize().drawWithCache {
            val stroke = Stroke(width = 2.dp.toPx())
            val brushes = listOf(animatedPrimaryColor, animatedSecondaryColor, animatedTertiaryColor)
                .map { meshBrush(it, alphaScale) }

            onDrawBehind {
                // Map accumulated time to [0, PI] with a 20 000 ms period and smooth reverse.
                val t = (time.value % 40000f).let { raw ->
                    if (raw < 20000f) raw * PI.toFloat() / 20000f          // forward
                    else (40000f - raw) * PI.toFloat() / 20000f            // reverse
                }
                // The clock alone asks for frames; tilt is smoothed here without driving 120Hz redraws.
                val (targetX, targetY) = Snapshot.withoutReadObservation {
                    parallaxState.tiltX.value to parallaxState.tiltY.value
                }
                smoothedTilt[0] += (targetX - smoothedTilt[0]) * 0.18f
                smoothedTilt[1] += (targetY - smoothedTilt[1]) * 0.18f
                projectMesh(meshNodes, t, size, smoothedTilt[0], smoothedTilt[1], projected)
                buildMeshPaths(projected, cellPaths, diagonalPaths)

                for (color in 0 until MESH_COLORS) {
                    drawPath(cellPaths[color], brushes[color], style = stroke)
                    drawPath(diagonalPaths[color], brushes[color], style = stroke)
                }
            }
        },
    )
}

private const val MESH_SIZE = 12
private const val MESH_COLORS = 3
private const val CAMERA_Z = 1.6f
private const val GRID_SCALE_X = 3.8f
private const val GRID_SCALE_Y = 2.8f
private const val SCREEN_SCALE = 0.48f
private val GridTiltSin = sin(Math.toRadians(10.0)).toFloat()
private val GridTiltCos = cos(Math.toRadians(10.0)).toFloat()

/** Lines get stronger away from the centre: 0.14 in the middle, 0.19 in the corners of the grid. */
private fun meshBrush(
    color: Color,
    alphaScale: Float,
): Brush =
    object : ShaderBrush() {
        override fun createShader(size: Size): Shader =
            RadialGradientShader(
                center = Offset.Zero,
                radius = 1f,
                colors = listOf(
                    color.copy(alpha = (0.14f * alphaScale).coerceIn(0f, 1f)),
                    color.copy(alpha = (0.19f * alphaScale).coerceIn(0f, 1f)),
                ),
            ).apply {
                // The unit circle covers the resting grid, which is wider and taller than the screen.
                setLocalMatrix(
                    android.graphics.Matrix().apply {
                        setScale(
                            size.width * SCREEN_SCALE * GRID_SCALE_X * 0.5f * sqrt(2f),
                            size.height * SCREEN_SCALE * GRID_SCALE_Y * 0.5f * sqrt(2f),
                        )
                        postTranslate(size.width * 0.5f, size.height * 0.5f)
                    },
                )
            }
    }

/** Projects every node once, writing x and y to [out]. */
private fun projectMesh(
    nodes: List<MeshNode>,
    t: Float,
    size: Size,
    tiltX: Float,
    tiltY: Float,
    out: FloatArray,
) {
    val width = size.width
    val height = size.height
    val unit = minOf(width, height)
    val pi = PI.toFloat()

    for (index in nodes.indices) {
        val node = nodes[index]
        // Unique frequencies and phases for each node - creates chaotic, non-repeating motion
        val xFreq  = 1.0f + node.baseX * 0.5f
        val yFreq  = 1.2f + node.baseY * 0.6f
        val zFreq  = 0.8f + (node.baseX + node.baseY) * 0.4f
        val xPhase = node.baseX * 2f * pi
        val yPhase = node.baseY * 3f * pi
        val zPhase = (node.baseX + node.baseY) * 1.5f * pi

        // Calculate position with sine/cosine for smooth looping
        val x = node.baseX + node.offsetX * sin(t * xFreq + xPhase)
        val y = node.baseY + node.offsetY * cos(t * yFreq + yPhase)
        val z = node.zAmplitude * sin(t * zFreq + zPhase)

        // Normalize coordinates
        val normalizedX = (x - 0.5f) * GRID_SCALE_X
        val normalizedY = (y - 0.5f) * GRID_SCALE_Y

        // Apply tilt rotation
        val rotatedY = normalizedY * GridTiltCos - z * GridTiltSin
        val rotatedZ = normalizedY * GridTiltSin + z * GridTiltCos

        // Parallax effect
        val parallaxStrength = node.baseDepth * unit * 0.1f

        // Perspective projection
        val perspective = CAMERA_Z / (CAMERA_Z - rotatedZ)

        // Convert to screen coordinates
        out[index * 2] = normalizedX * perspective * width * SCREEN_SCALE + width * 0.5f + tiltX * parallaxStrength
        out[index * 2 + 1] = rotatedY * perspective * height * SCREEN_SCALE + height * 0.5f + tiltY * parallaxStrength
    }
}

/** Two triangles per cell, grouped by the colour of the cell. */
private fun buildMeshPaths(
    points: FloatArray,
    cells: List<Path>,
    diagonals: List<Path>,
) {
    cells.forEach(Path::reset)
    diagonals.forEach(Path::reset)
    for (row in 0 until MESH_SIZE - 1) {
        for (col in 0 until MESH_SIZE - 1) {
            val p1 = (row * MESH_SIZE + col) * 2
            val p2 = p1 + 2
            val p3 = p1 + MESH_SIZE * 2
            val p4 = p3 + 2
            val color = (row + col) % MESH_COLORS
            with(cells[color]) {
                moveTo(points[p1], points[p1 + 1])
                lineTo(points[p2], points[p2 + 1])
                lineTo(points[p3], points[p3 + 1])
                close()
                moveTo(points[p2], points[p2 + 1])
                lineTo(points[p4], points[p4 + 1])
                lineTo(points[p3], points[p3 + 1])
                close()
            }
            with(diagonals[color]) {
                moveTo(points[p2], points[p2 + 1])
                lineTo(points[p3], points[p3 + 1])
            }
        }
    }
}

/**
 * Generate mesh grid with varying depth.
 * Random offsets and Z amplitudes create unique motion per node.
 */
private fun generateMeshGrid(): List<MeshNode> {
    val rows = MESH_SIZE
    val cols = MESH_SIZE
    val nodes = mutableListOf<MeshNode>()

    for (row in 0 until rows) {
        for (col in 0 until cols) {
            val baseX = col / (cols - 1f)
            val baseY = row / (rows - 1f)

            // Random offset for chaotic movement
            val offsetX    = (Random.nextFloat() - 0.5f) * 0.04f
            val offsetY    = (Random.nextFloat() - 0.5f) * 0.04f
            val zAmplitude = Random.nextFloat() * 0.15f

            // Calculate depth based on distance from center
            val centerDistX = (baseX - 0.5f) * 2f
            val centerDistY = (baseY - 0.5f) * 2f
            val baseDepth   = sqrt(centerDistX * centerDistX + centerDistY * centerDistY) / sqrt(2f)

            nodes.add(MeshNode(
                baseX      = baseX,
                baseY      = baseY,
                offsetX    = offsetX,
                offsetY    = offsetY,
                baseDepth  = baseDepth,
                zAmplitude = zAmplitude
            ))
        }
    }

    return nodes
}

private data class MeshNode(
    val baseX: Float,
    val baseY: Float,
    val offsetX: Float,
    val offsetY: Float,
    val baseDepth: Float, // For parallax effect
    val zAmplitude: Float // For wave animation
)
