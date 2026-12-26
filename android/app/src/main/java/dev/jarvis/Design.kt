package dev.jarvis

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.*

val Ice = Color(0xff70e6ff)
val Mist = Color(0xffa6b6d1)
val Violet = Color(0xffac94ff)
val Ink = Color(0xff091327)
val Glass = RoundedCornerShape(24.dp)
val Night = darkColorScheme(
    primary = Ice, onPrimary = Color(0xff002d38), secondary = Violet,
    background = Color.Black, surface = Ink, onSurface = Color(0xffedf4ff),
    surfaceVariant = Color(0xff14203a), onSurfaceVariant = Mist
)

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()
        .background(Brush.linearGradient(listOf(Color(0xef101d35), Color(0xec090e1e))), Glass)
        .border(1.dp, Color(0x22a0d5ff), Glass).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun Orb(state: ActivityState, still: Boolean, sizeDp: Int, level: Float) {
    val tint by animateColorAsState(when (state) {
        ActivityState.Idle -> Ice
        ActivityState.Listening -> Color(0xff68ffdf)
        ActivityState.Thinking -> Violet
        ActivityState.Searching -> Color(0xff728fff)
        ActivityState.Speaking -> Color(0xff92f5ff)
        ActivityState.Executing -> Color(0xffffc076)
        ActivityState.Completed -> Color(0xff66e8be)
        ActivityState.Error -> Color(0xffff829b)
    }, label = "Activity")
    val active = state !in listOf(ActivityState.Error, ActivityState.Idle, ActivityState.Completed)
    val phase = if (!still && (sizeDp >= 145 || active) && state != ActivityState.Error) {
        rememberInfiniteTransition(label = "Orbit").animateFloat(
            0f, (2 * PI).toFloat(), infiniteRepeatable(tween(if (active) 2600 else 11000,
                easing = LinearEasing)), label = "Drift")
    } else null
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(sizeDp.dp)
            .semantics { contentDescription = "JARVIS • " + state.label }) {
            val p = phase?.value ?: 0f
            val strength = if (still) 0f else level
            val r = size.minDimension * (.324f + .011f * sin(p) + strength * .031f)
            drawCircle(Brush.radialGradient(listOf(tint.copy(.28f), Color.Transparent), center, r * 1.52f), r * 1.52f)
            drawCircle(Brush.radialGradient(listOf(Color(0xff010716), Color(0xff132249),
                tint.copy(.85f)), center, r * 1.11f), r)
            val shell = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, r)) }
            clipPath(shell) {
                translate(center.x, center.y) {
                    rotate(-22f, androidx.compose.ui.geometry.Offset.Zero) {
                        val beam = Brush.linearGradient(listOf(Violet, Color.White, tint),
                            androidx.compose.ui.geometry.Offset(-r, r), androidx.compose.ui.geometry.Offset(r, -r))
                        val wave = Path()
                        for (i in -9..9) {
                            val t = i / 9f
                            val y = r * ((.29f + strength * .1f) * sin(p + t * 2f) + .4f * t)
                            wave.reset()
                            wave.moveTo(-r, t * r * .68f)
                            wave.cubicTo(-r * .32f, y * 2.9f, r * .42f, -y * 2.6f, r, t * r * .45f)
                            drawPath(wave, beam, alpha = .9f - abs(t) * .73f,
                                style = Stroke(r * .012f))
                        }
                    }
                }
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(.38f), Color.Transparent),
                center + androidx.compose.ui.geometry.Offset(-r*.32f,-r*.53f), r*.39f), r)
            drawCircle(Brush.sweepGradient(listOf(tint, Violet, Color.Transparent, Color.White, tint)),
                r, style = Stroke(r * .015f))
            if (sizeDp >= 125 || state == ActivityState.Listening) for (i in -14..14) {
                val h = r * (.024f + abs(sin(i * .61f + p * 2)) * (.062f + strength * .12f)) * (1 - abs(i) / 16f)
                val x = center.x + i * r * .065f
                val y = center.y + r * 1.22f
                drawLine(tint.copy(.72f), androidx.compose.ui.geometry.Offset(x, y - h),
                    androidx.compose.ui.geometry.Offset(x, y + h), r * .024f, StrokeCap.Round)
            }
        }
    }
}
