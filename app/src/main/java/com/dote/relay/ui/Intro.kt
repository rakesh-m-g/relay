package com.dote.relay.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

// The logo's colours: Relay green and black, on the app's black background.
private val Green = Color(0xFF1ED760)
private val IntroBlack = Color(0xFF000000)

/** A springy ease that overshoots a little and settles. */
private val Overshoot = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

private const val DURATION_MS = 2100

/** The intro plays once per launch of the app, not every time Home is shown. */
object IntroState {
    var shown = false
}

/**
 * The entry animation, built from the logo's own shapes on a 108-unit grid (the same geometry as
 * the launcher icon): the green circle pops in, the play button spins into place, the curved line
 * draws itself, then sound waves ripple out of the circle and it pulses twice like a beat. The name
 * rises letter by letter, and everything eases away into the app. A tap skips it.
 *
 * Every moving value is read inside draw or layer lambdas, so it repaints without recomposing and
 * stays smooth while the app loads underneath.
 */
@Composable
fun Intro(onDone: () -> Unit) {
    val context = LocalContext.current
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // People who turn animations off in system settings go straight in.
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (scale > 0f) t.animateTo(1f, tween(DURATION_MS, easing = LinearEasing))
        onDone()
    }
    /** Progress through the stretch of the timeline from [a] to [b], eased. */
    fun phase(a: Float, b: Float, easing: Easing = FastOutSlowInEasing): Float =
        easing.transform(((t.value - a) / (b - a)).coerceIn(0f, 1f))

    val density = LocalDensity.current
    Box(
        Modifier
            .fillMaxSize()
            .background(IntroBlack)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone)
            .graphicsLayer {
                // The exit: a gentle zoom and fade into the app behind.
                val out = phase(0.86f, 1f)
                alpha = 1f - out
                scaleX = 1f + 0.08f * out
                scaleY = 1f + 0.08f * out
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Wider than the logo, so the sound waves can travel past the circle's edge.
            Canvas(Modifier.size(width = 260.dp, height = 170.dp)) {
                val u = 150.dp.toPx() / 108f
                // The logo's 108-unit box, centred in the canvas.
                val origin = Offset(center.x - 54f * u, center.y - 54f * u)
                fun o(x: Float, y: Float) = Offset(origin.x + x * u, origin.y + y * u)
                val mid = o(54f, 54f)

                // A ring that expands from the circle on each beat.
                for (i in 0..1) {
                    val p = phase(0.6f + i * 0.13f, 0.88f + i * 0.08f, LinearOutSlowInEasing)
                    if (p > 0f && p < 1f) {
                        drawCircle(Green.copy(alpha = 0.5f * (1f - p)), radius = (51f + 30f * p) * u, center = mid, style = Stroke(width = 2.5f * u * (1f - p) + 0.5f))
                    }
                }

                // 1. The circle pops in, then pulses twice like a beat.
                val pop = phase(0f, 0.28f, Overshoot)
                val beat = phase(0.6f, 0.84f, LinearEasing)
                val pulse = 1f + 0.045f * sin(beat * 2f * PI.toFloat() * 2f).coerceAtLeast(0f)
                if (pop > 0f) {
                    scale(pop * pulse, pivot = mid) {
                        drawCircle(Green, radius = 51f * u, center = mid)

                        // 2. The play button spins and grows into place.
                        val play = phase(0.2f, 0.45f, Overshoot)
                        if (play > 0f) {
                            val centroid = o(54.3f, 54f)
                            rotate(-90f * (1f - play), pivot = centroid) {
                                scale(play, pivot = centroid) {
                                    val tri = Path().apply {
                                        moveTo(o(41.3f, 30.4f).x, o(41.3f, 30.4f).y)
                                        lineTo(o(80.2f, 54f).x, o(80.2f, 54f).y)
                                        lineTo(o(41.3f, 77.6f).x, o(41.3f, 77.6f).y)
                                        close()
                                    }
                                    drawPath(tri, Color.Black)
                                }
                            }
                        }

                        // 3. The curved line draws itself from top to bottom.
                        val line = phase(0.4f, 0.58f)
                        if (line > 0f) {
                            val arc = Path().apply {
                                moveTo(o(19.4f, 36.3f).x, o(19.4f, 36.3f).y)
                                quadraticTo(o(12.6f, 54.5f).x, o(12.6f, 54.5f).y, o(19.4f, 72.6f).x, o(19.4f, 72.6f).y)
                            }
                            val drawn = Path()
                            PathMeasure().apply { setPath(arc, false) }.let { it.getSegment(0f, it.length * line, drawn, true) }
                            drawPath(drawn, Color.Black, style = Stroke(width = 3.8f * u, cap = StrokeCap.Round))
                        }
                    }
                }

                // 4. Sound waves ripple out from the curved line, past the edge of the circle.
                for (i in 0..2) {
                    val p = phase(0.56f + i * 0.07f, 0.86f + i * 0.04f, LinearOutSlowInEasing)
                    if (p <= 0f || p >= 1f) continue
                    val shift = -(10f + 18f * p) * u * (1f + i * 0.35f)
                    val grow = 1f + 0.35f * p
                    translate(left = shift) {
                        scale(grow, pivot = o(19.4f, 54.5f)) {
                            val wave = Path().apply {
                                moveTo(o(19.4f, 36.3f).x, o(19.4f, 36.3f).y)
                                quadraticTo(o(12.6f, 54.5f).x, o(12.6f, 54.5f).y, o(19.4f, 72.6f).x, o(19.4f, 72.6f).y)
                            }
                            drawPath(wave, Green.copy(alpha = 0.9f * (1f - p)), style = Stroke(width = 3.8f * u * (1f - 0.5f * p), cap = StrokeCap.Round))
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            // 5. The name rises in letter by letter.
            Row(horizontalArrangement = Arrangement.Center) {
                "Relay".forEachIndexed { i, letter ->
                    Text(
                        letter.toString(),
                        color = Color.White,
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                        modifier = Modifier.graphicsLayer {
                            val p = phase(0.5f + i * 0.05f, 0.68f + i * 0.05f)
                            alpha = p
                            translationY = (1f - p) * with(density) { 22.dp.toPx() }
                        },
                    )
                }
            }
            Text(
                "Music and movies from your Telegram",
                color = Green,
                fontSize = 14.sp,
                modifier = Modifier.graphicsLayer {
                    val p = phase(0.7f, 0.84f)
                    alpha = p
                    translationY = (1f - p) * with(density) { 10.dp.toPx() }
                },
            )
        }
    }
}
