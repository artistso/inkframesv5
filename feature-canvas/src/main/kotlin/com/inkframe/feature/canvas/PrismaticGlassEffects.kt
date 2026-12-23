package com.inkframe.feature.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as UiBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure geometry & math for Glass Horizon's golden-ratio seashell spirals and prismatic fluid-mesh waves.
 */
internal object GoldenSpiralMath {
    const val PHI: Double = 1.618033988749895

    /**
     * Computes the `(dxDp, dyDp)` offset of the [index]-th child along a logarithmic
     * golden-ratio seashell spiral `r(θ) = r0 · φ^(k · θ / (π/2))` unfurling from the parent puck.
     *
     * Mirrors the nautilus / seashell growth law while keeping every feature puck legible,
     * non-overlapping (minimum center-to-center spacing), and cleanly inside workspace edges.
     */
    fun spiralOffset(
        index: Int,
        count: Int,
        startAngleDeg: Float,
        clockwise: Boolean = true,
        baseRadiusDp: Float = 72f,
        spiralScale: Float = 1f,
        spiralRotationDeg: Float = 0f,
    ): Pair<Dp, Dp> {
        val n = count.coerceAtLeast(1)
        val idx = index.coerceIn(0, n - 1)
        val dir = if (clockwise) 1.0 else -1.0
        val theta = idx * 0.64 * dir
        val startRad = Math.toRadians((startAngleDeg + spiralRotationDeg).toDouble())
        val angle = startRad + theta
        val growth = PHI.pow((idx * 0.24).coerceAtMost(1.85))
        val radius = ((baseRadiusDp * growth).toFloat().coerceIn(68f, 206f) * spiralScale.coerceIn(0.65f, 1.55f))
        return (cos(angle) * radius).toFloat().dp to (sin(angle) * radius).toFloat().dp
    }

    /**
     * Evaluates the animated `(dxDp, dyDp)` position of the [index]-th child at unfurl
     * [progress] (`0..1`) so each feature puck winds outward *along* the golden-ratio
     * seashell spiral curve (revolving in angle as radius grows) rather than sliding in a
     * straight radial line. At `progress == 1f`, matches [spiralOffset] exactly.
     */
    fun spiralUnfurlOffset(
        index: Int,
        count: Int,
        progress: Float,
        startAngleDeg: Float,
        clockwise: Boolean = true,
        baseRadiusDp: Float = 72f,
        spiralScale: Float = 1f,
        spiralRotationDeg: Float = 0f,
    ): Pair<Dp, Dp> {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.001f) return 0.dp to 0.dp
        val n = count.coerceAtLeast(1)
        val idx = index.coerceIn(0, n - 1)
        val dir = if (clockwise) 1.0 else -1.0
        val virtualIdx = idx * p.toDouble()
        // Add an initial curl sweep during unfurl so even slot 0 winds gracefully into place.
        val entryCurl = (1.0 - p) * (-0.55 * dir)
        val startRad = Math.toRadians((startAngleDeg + spiralRotationDeg).toDouble())
        val angle = startRad + virtualIdx * 0.64 * dir + entryCurl
        val growth = PHI.pow((virtualIdx * 0.24).coerceAtMost(1.85))
        val fullRadius = (baseRadiusDp * growth).coerceIn(68.0, 206.0) * spiralScale.coerceIn(0.65f, 1.55f)
        val radius = fullRadius * p.toDouble().pow(0.68)
        return (cos(angle) * radius).toFloat().dp to (sin(angle) * radius).toFloat().dp
    }

    /**
     * Evaluates a smooth point on the continuous golden-ratio spiral curve at parameter `t in 0..1`
     * spanning from the parent puck center out to the outermost child puck.
     */
    fun spiralSplinePoint(
        t: Float,
        count: Int,
        startAngleDeg: Float,
        clockwise: Boolean = true,
        baseRadiusDp: Float = 72f,
        spiralScale: Float = 1f,
        spiralRotationDeg: Float = 0f,
    ): Pair<Float, Float> {
        val n = count.coerceAtLeast(1)
        val clampedT = t.coerceIn(0f, 1f)
        val virtualIndex = clampedT * (n - 1).coerceAtLeast(1)
        val dir = if (clockwise) 1.0 else -1.0
        val startRad = Math.toRadians((startAngleDeg + spiralRotationDeg).toDouble())
        val angle = startRad + virtualIndex * 0.64 * dir
        val growth = PHI.pow((virtualIndex * 0.24).coerceAtMost(1.85))
        val targetRadius = (baseRadiusDp * growth).coerceIn(68.0, 206.0) * spiralScale.coerceIn(0.65f, 1.55f)
        // Ease smoothly out from parent center (0) into the first shell turn.
        val radius = targetRadius * clampedT.toDouble().pow(0.55)
        return (cos(angle) * radius).toFloat() to (sin(angle) * radius).toFloat()
    }

    /**
     * Evaluates one vertex on a fluid-mesh wave ring at [angleRad] and normalized progress [progress]
     * (`0..1`), combining two traveling harmonic wave lobes for a liquid chromatic dispersion edge.
     */
    fun fluidMeshRadius(baseRadius: Float, angleRad: Float, progress: Float, phaseOffset: Float = 0f): Float {
        val envelope = sin(progress.coerceIn(0f, 1f) * PI).toFloat()
        val waveA = sin(angleRad * 5f + progress * 6.5f + phaseOffset) * 0.085f
        val waveB = cos(angleRad * 3f - progress * 4.2f - phaseOffset * 0.7f) * 0.055f
        return baseRadius * (1f + (waveA + waveB) * envelope)
    }
}

/** One active prismatic fluid-mesh tap ripple in root window coordinates. */
internal data class PrismaticRipple(
    val id: Long,
    val center: Offset,
    val startNanos: Long,
    val maxRadiusPx: Float,
    val durationMs: Long = 520L,
)

/**
 * Shared state hosting zero-latency prismatic fluid-mesh ripples across all controls.
 *
 * Triggering happens on `PointerEventPass.Initial` (0 ms delay, never consumes the gesture)
 * and renders in a single lightweight Compose Canvas pass so animations stay silky at 60–120 Hz.
 */
internal class PrismaticRippleController(var enabled: Boolean = true) {
    val ripples = mutableStateListOf<PrismaticRipple>()
    private var nextId = 1L

    fun emit(rootCenter: Offset, maxRadiusPx: Float = 210f, durationMs: Long = 520L) {
        if (!enabled) return
        val now = System.nanoTime()
        if (ripples.size >= 14) ripples.removeAt(0)
        ripples.add(
            PrismaticRipple(
                id = nextId++,
                center = rootCenter,
                startNanos = now,
                maxRadiusPx = maxRadiusPx,
                durationMs = durationMs,
            ),
        )
    }

    fun pruneExpired(nowNanos: Long) {
        ripples.removeAll { r ->
            val elapsedMs = (nowNanos - r.startNanos) / 1_000_000f
            elapsedMs >= r.durationMs
        }
    }
}

private val RIPPLE_COLORS = arrayOf(
    Color(0xFF4DF3FF),
    Color(0xFFFF5CA8),
    Color(0xFFFFD166),
)
private val RIPPLE_SCALES = floatArrayOf(1.045f, 1.000f, 0.955f)
private val RIPPLE_PHASES = floatArrayOf(0.0f, 0.9f, 1.8f)

@Composable
internal fun rememberPrismaticRippleController(): PrismaticRippleController {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled = remember(context) {
        val powerSave = runCatching {
            val pm = context.getSystemService(android.os.PowerManager::class.java)
            pm?.isPowerSaveMode == true
        }.getOrDefault(false)
        val reducedMotion = runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
        !(powerSave || reducedMotion)
    }
    return remember { PrismaticRippleController(enabled = enabled) }.also { controller ->
        controller.enabled = enabled
    }
}

/**
 * Zero-latency prismatic tap modifier: listens on `PointerEventPass.Initial` without consuming
 * the pointer event so clicks, drags, and long-presses work with zero added latency while a
 * fluid-mesh chromatic wave spreads immediately from the exact contact point.
 */
internal fun Modifier.prismaticTapFeedback(
    controller: PrismaticRippleController,
    maxRadiusDp: Dp = 115.dp,
): Modifier = composed {
    var rootOrigin by remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { coords ->
            rootOrigin = coords.positionInRoot()
        }
        .pointerInput(controller, maxRadiusDp) {
            val radiusPx = maxRadiusDp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                controller.emit(rootOrigin + down.position, maxRadiusPx = radiusPx)
            }
        }
}

/**
 * Full-screen additive prismatic fluid-mesh ripple overlay. Draws nothing and stops ticking
 * when [controller.ripples] is empty, so idle GPU/CPU cost is zero.
 */
@Composable
internal fun PrismaticFluidMeshOverlay(
    controller: PrismaticRippleController,
    modifier: Modifier = Modifier,
) {
    var frameNanos by remember { mutableLongStateOf(0L) }
    val wavePath = remember { Path() }
    val hasActive = controller.ripples.isNotEmpty()

    LaunchedEffect(hasActive) {
        while (controller.ripples.isNotEmpty()) {
            withFrameNanos { now ->
                frameNanos = now
                controller.pruneExpired(now)
            }
        }
    }

    if (!hasActive) return

    Canvas(modifier = modifier) {
        // Read frameNanos to invalidate on each display vsync while ripples are active.
        val now = if (frameNanos != 0L) frameNanos else System.nanoTime()
        for (i in controller.ripples.indices) {
            val ripple = controller.ripples[i]
            val rawT = ((now - ripple.startNanos) / 1_000_000f) / ripple.durationMs.toFloat()
            if (rawT in 0f..1f) {
                drawPrismaticFluidWave(ripple.center, ripple.maxRadiusPx, rawT, wavePath)
            }
        }
    }
}

private fun DrawScope.drawPrismaticFluidWave(
    center: Offset,
    maxRadius: Float,
    t: Float,
    path: Path,
) {
    // Smooth cubic ease-out for instant responsive snap and fluid decay.
    val eased = 1f - (1f - t) * (1f - t) * (1f - t)
    val fade = (1f - t).coerceIn(0f, 1f)
    val baseRadius = (14.dp.toPx() + maxRadius * eased).coerceAtLeast(1f)

    // Subtle iridescent fluid wash inside the expanding mesh.
    drawCircle(
        brush = UiBrush.radialGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.62f to Color(0xFF4DF3FF).copy(alpha = 0.08f * fade),
                0.84f to Color(0xFFFF4DA6).copy(alpha = 0.14f * fade),
                1f to Color.Transparent,
            ),
            center = center,
            radius = baseRadius * 1.12f,
        ),
        radius = baseRadius * 1.12f,
        center = center,
    )

    // Three chromatically dispersed fluid-mesh rings (Cyan, Rose/Magenta, Gold/Violet)
    // slightly offset in radius & wave phase so light refracts like a prism.
    val segments = 40
    val haloWidth = (5.5f * fade + 1.5f).dp.toPx()
    val filamentWidth = (1.6f * fade + 0.6f).dp.toPx()
    val twoPi = 2f * PI.toFloat()
    for (c in RIPPLE_COLORS.indices) {
        val color = RIPPLE_COLORS[c]
        val rScale = baseRadius * RIPPLE_SCALES[c]
        val phase = RIPPLE_PHASES[c]
        path.reset()
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments.toFloat()) * twoPi
            val r = GoldenSpiralMath.fluidMeshRadius(rScale, angle, t, phase)
            val px = center.x + cos(angle) * r
            val py = center.y + sin(angle) * r
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()

        // Soft prismatic halo
        drawPath(
            path = path,
            color = color.copy(alpha = 0.24f * fade),
            style = Stroke(width = haloWidth, cap = StrokeCap.Round),
        )
        // Crisp refracted filament
        drawPath(
            path = path,
            color = color.copy(alpha = 0.72f * fade),
            style = Stroke(width = filamentWidth, cap = StrokeCap.Round),
        )
    }

    // Fine fluid-mesh radial caustic filaments connecting the inner core to the expanding ring.
    val spokes = 6
    val innerR = baseRadius * 0.42f
    for (s in 0 until spokes) {
        val angle = (s * (2f * PI.toFloat()) / spokes) + t * 0.9f
        val outerR = GoldenSpiralMath.fluidMeshRadius(baseRadius, angle, t, 0.4f)
        val p0 = Offset(center.x + cos(angle) * innerR, center.y + sin(angle) * innerR)
        val p1 = Offset(center.x + cos(angle) * outerR, center.y + sin(angle) * outerR)
        drawLine(
            brush = UiBrush.linearGradient(
                listOf(
                    Color(0xFF4DF3FF).copy(alpha = 0f),
                    Color(0xFFFFF0F3).copy(alpha = 0.34f * fade),
                    Color(0xFFFF5CA8).copy(alpha = 0.28f * fade),
                ),
                start = p0,
                end = p1,
            ),
            start = p0,
            end = p1,
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/**
 * Draws a flattened, concave frosted-glass optical puck surface (NOT a convex sphere!):
 * translucent frosted glass body you can see artwork right through, subtly recessed dark-glass
 * concave dish in the center, bright inner frosted rim catchlight, and delicate prismatic edge
 * dispersion when active or dragged.
 */
internal fun Modifier.concaveFrostedPuck(
    palette: BetaPalette,
    active: Boolean = false,
    accentColor: Color? = null,
): Modifier = this.drawBehind {
    val radius = minOf(size.width, size.height) * 0.5f
    val center = Offset(size.width * 0.5f, size.height * 0.5f)

    // 1. Subtle recessed ground shadow (flat disc, not puffy sphere shadow)
    drawCircle(
        brush = UiBrush.radialGradient(
            colorStops = arrayOf(
                0.70f to Color(0x440D0009),
                0.92f to Color(0x220D0009),
                1.00f to Color.Transparent,
            ),
            center = Offset(center.x, center.y + 3.dp.toPx()),
            radius = radius * 1.12f,
        ),
        radius = radius * 1.12f,
        center = Offset(center.x, center.y + 3.dp.toPx()),
    )

    // 2. See-through frosted glass base disc (intentionally low alpha so canvas shines through!)
    val baseFill = if (accentColor != null) {
        UiBrush.radialGradient(
            colorStops = arrayOf(
                0.00f to accentColor.copy(alpha = 0.68f),
                0.68f to accentColor.copy(alpha = 0.44f),
                1.00f to Color(0x5514000E),
            ),
            center = center,
            radius = radius,
        )
    } else if (active) {
        UiBrush.radialGradient(
            colorStops = arrayOf(
                0.00f to palette.accentDeep.copy(alpha = 0.42f),
                0.66f to palette.accent.copy(alpha = 0.34f),
                0.92f to palette.rose.copy(alpha = 0.42f),
                1.00f to palette.blush.copy(alpha = 0.50f),
            ),
            center = center,
            radius = radius,
        )
    } else {
        // Concave frosted glass: recessed translucent center, brighter frosted outer lip!
        UiBrush.radialGradient(
            colorStops = arrayOf(
                0.00f to Color(0x4214000E),
                0.56f to Color(0x2814000E),
                0.82f to palette.rose.copy(alpha = 0.20f),
                0.96f to palette.blush.copy(alpha = 0.34f),
                1.00f to palette.rim.copy(alpha = 0.42f),
            ),
            center = center,
            radius = radius,
        )
    }
    drawCircle(brush = baseFill, radius = radius, center = center)

    // 3. Concave inner-dish shading: top edge softly shaded (recessed lip), bottom inner rim catches light
    drawCircle(
        brush = UiBrush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color(0x380A0007),
                0.28f to Color.Transparent,
                0.72f to Color.Transparent,
                1.00f to Color(0x46FFF0F3),
            ),
            startY = 0f,
            endY = size.height,
        ),
        radius = radius - 1.5.dp.toPx(),
        center = center,
    )

    // 4. Prismatic chromatic refraction bevel ring (subtle cyan/rose/gold glass dispersion)
    val rimBrush = if (active) {
        UiBrush.sweepGradient(
            colors = listOf(
                Color(0xCC4DF3FF),
                Color(0xEEFFF0F3),
                Color(0xDDFF5CA8),
                Color(0xCCFFD166),
                Color(0xCC4DF3FF),
            ),
            center = center,
        )
    } else {
        UiBrush.sweepGradient(
            colors = listOf(
                Color(0x524DF3FF),
                palette.rim.copy(alpha = 0.72f),
                Color(0x52FF5CA8),
                palette.stroke.copy(alpha = 0.65f),
                Color(0x524DF3FF),
            ),
            center = center,
        )
    }
    drawCircle(
        brush = rimBrush,
        radius = radius - 0.8.dp.toPx(),
        center = center,
        style = Stroke(width = if (active) 1.8.dp.toPx() else 1.2.dp.toPx()),
    )

    // 5. Recessed inner dish contour ring (gives unmistakable concave tactile profile)
    drawCircle(
        color = Color(0x2EFFF0F3),
        radius = radius * 0.76f,
        center = center,
        style = Stroke(width = 0.75.dp.toPx()),
    )
}
