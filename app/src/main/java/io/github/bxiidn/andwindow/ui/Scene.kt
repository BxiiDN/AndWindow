package io.github.bxiidn.andwindow.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * The view from the window tells how the machine is doing: night while it is off, dawn that rises
 * with a download or a boot, full day once Windows runs. The curtains open with the light.
 *
 * @param light 0 is midnight, 1 is noon.
 * @param openness how far the curtains are drawn.
 */
@Composable
fun WindowScene(light: Float, openness: Float, moving: Boolean, modifier: Modifier = Modifier) {
    val day by animateFloatAsState(light, tween(1600, easing = FastOutSlowInEasing), label = "light")
    val open by animateFloatAsState(openness, tween(1400, easing = FastOutSlowInEasing), label = "curtain")
    val drift = if (moving) {
        rememberInfiniteTransition(label = "sky").animateFloat(
            0f, 1f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart), label = "drift",
        ).value
    } else 0.18f
    val stars = remember { Random(7).let { r -> List(46) { Triple(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat()) } } }
    Canvas(modifier) { room(day, open, drift, stars) }
}

private val SkyTop = listOf(Color(0xFF0A1540), Color(0xFF35417F), Color(0xFF3E9CCB))
private val SkyLow = listOf(Color(0xFF26407A), Color(0xFFFF9A6B), Color(0xFFCDEFF0))
private val HillFar = listOf(Color(0xFF203463), Color(0xFFB0657A), Color(0xFF86BFC4))
private val HillMid = listOf(Color(0xFF152A50), Color(0xFF7A4A6C), Color(0xFF4F9E8E))
private val HillNear = listOf(Color(0xFF0D1E3B), Color(0xFF46355A), Color(0xFF2C7A66))
private val Water = listOf(Color(0xFF1A2F63), Color(0xFFE58A72), Color(0xFF8AD3DF))
private val WallLit = listOf(Room.Wall, Color(0xFF173C40), Color(0xFF1C4A50))

private fun List<Color>.at(t: Float) = if (t < .5f) lerp(this[0], this[1], t * 2) else lerp(this[1], this[2], t * 2 - 1)

private fun DrawScope.room(day: Float, open: Float, drift: Float, stars: List<Triple<Float, Float, Float>>) {
    val w = size.width
    val h = size.height
    // Wider than the scene: in landscape the lit wall runs on behind the controls.
    drawRect(Brush.verticalGradient(listOf(WallLit.at(day), Room.Wall)), Offset(-w, 0f), Size(w * 4, h))

    val winW = minOf(w * .8f, h * .92f)
    val winH = h * .80f
    val frame = Rect(Offset((w - winW) / 2, h * .10f), Size(winW, winH))
    val t = winW * .030f
    val glass = Rect(frame.left + t, frame.top + t, frame.right - t, frame.bottom - t)
    fun arch(r: Rect) = Path().apply {
        val radius = CornerRadius(r.width / 2, minOf(r.width / 2, r.height * .55f))
        addRoundRect(RoundRect(r, topLeft = radius, topRight = radius, bottomLeft = CornerRadius.Zero, bottomRight = CornerRadius.Zero))
    }

    // Light spilling onto the wall around the frame.
    drawCircle(
        Brush.radialGradient(listOf(SkyLow.at(day).copy(alpha = .10f + .26f * day), Color.Transparent), frame.center, winW * .85f),
        winW * .85f, frame.center,
    )

    clipPath(arch(glass)) {
        drawRect(Brush.verticalGradient(listOf(SkyTop.at(day), SkyLow.at(day)), glass.top, glass.top + glass.height * .68f), glass.topLeft, glass.size)
        val night = (1f - day * 2.2f).coerceIn(0f, 1f)
        if (night > 0) for ((x, y, s) in stars) {
            drawCircle(Color.White.copy(alpha = night * .55f * s.coerceAtMost(1f)), winW * .0032f * s, Offset(glass.left + x * glass.width, glass.top + y * glass.height * .55f))
        }
        val horizon = glass.top + glass.height * .66f
        moon(Offset(glass.left + glass.width * .70f, glass.top + glass.height * (.26f + day * .5f)), winW * .062f, night, SkyTop.at(day))
        sun(Offset(glass.left + glass.width * (.30f + .06f * day), horizon + glass.height * .12f - day * glass.height * .50f), winW * .085f, day)
        if (day > .3f) {
            val a = ((day - .3f) / .5f).coerceIn(0f, 1f)
            cloud(glass.left + ((.10f + drift) % 1.3f - .15f) * glass.width, glass.top + glass.height * .22f, winW * .20f, a)
            cloud(glass.left + ((.62f + drift * .7f) % 1.3f - .15f) * glass.width, glass.top + glass.height * .36f, winW * .15f, a * .85f)
        }
        hills(glass, horizon, .13f, .9f, HillFar.at(day), 1.3f)
        hills(glass, horizon, .08f, 1.5f, HillMid.at(day), 4.1f)
        drawRect(Brush.verticalGradient(listOf(Water.at(day), lerp(Water.at(day), HillMid.at(day), .55f)), horizon, glass.bottom), Offset(glass.left, horizon), Size(glass.width, glass.bottom - horizon))
        // Light on the water, below the sun or the moon.
        val gx = glass.left + glass.width * (if (night > .5f) .70f else .30f + .06f * day)
        for (i in 0 until 6) {
            val y = horizon + glass.height * (.022f + i * .026f)
            val half = winW * (.030f + .012f * i) * (1f + .25f * sin((drift * 60 + i) * PI.toFloat()))
            drawLine((if (night > .5f) Room.Cream else Room.Sun).copy(alpha = .55f - i * .07f), Offset(gx - half, y), Offset(gx + half, y), winW * .007f, StrokeCap.Round)
        }
        shore(glass, HillNear.at(day))
        curtain(glass, open, day, leftSide = true)
        curtain(glass, open, day, leftSide = false)
        // A pane catches the light at an angle.
        rotate(24f, glass.center) {
            drawRect(Color.White.copy(alpha = .04f + .05f * day), Offset(glass.center.x - winW * .26f, glass.top - winH), Size(winW * .10f, winH * 3))
        }
    }

    // Frame: one light edge, one shadow edge, a mullion and a transom.
    val wood = lerp(Color(0xFFBFA98A), Color(0xFFFFF3DC), .25f + .75f * day)
    val shade = lerp(Color(0xFF6E6253), Color(0xFFD9BE93), day)
    drawPath(arch(Rect(frame.left + t / 2, frame.top + t / 2, frame.right - t / 2, frame.bottom)), wood, style = Stroke(t))
    drawPath(arch(Rect(frame.left + t * 1.1f, frame.top + t * 1.1f, frame.right - t * 1.1f, frame.bottom)), shade, style = Stroke(t * .22f))
    val bar = t * .55f
    val transom = glass.top + glass.height * .40f
    drawRect(wood, Offset(frame.center.x - bar / 2, glass.top), Size(bar, glass.height))
    drawRect(shade, Offset(frame.center.x + bar * .28f, glass.top), Size(bar * .22f, glass.height))
    drawRect(wood, Offset(glass.left, transom), Size(glass.width, bar))
    drawRect(shade, Offset(glass.left, transom + bar * .78f), Size(glass.width, bar * .22f))

    // Sill, with a plant that has seen every boot.
    val sillY = frame.bottom - t * .4f
    val over = winW * .06f
    drawRoundRect(wood, Offset(frame.left - over, sillY), Size(winW + 2 * over, t * 1.5f), CornerRadius(t * .3f))
    drawRect(shade, Offset(frame.left - over + t * .2f, sillY + t * 1.15f), Size(winW + 2 * over - t * .4f, t * .35f))
    plant(Offset(frame.left + winW * .13f, sillY), winW * .105f, day)
}

private fun DrawScope.sun(c: Offset, r: Float, day: Float) {
    if (day <= .02f) return
    val a = (day * 4).coerceIn(0f, 1f)
    drawCircle(Brush.radialGradient(listOf(Room.Sun.copy(alpha = .55f * a), Color.Transparent), c, r * 3.4f), r * 3.4f, c)
    drawCircle(lerp(Color(0xFFFF8A5C), Color(0xFFFFE6A3), day).copy(alpha = a), r, c)
}

private fun DrawScope.moon(c: Offset, r: Float, alpha: Float, sky: Color) {
    if (alpha <= 0) return
    drawCircle(Brush.radialGradient(listOf(Room.Cream.copy(alpha = .22f * alpha), Color.Transparent), c, r * 3f), r * 3f, c)
    drawCircle(Room.Cream.copy(alpha = alpha), r, c)
    drawCircle(sky.copy(alpha = alpha), r * .86f, Offset(c.x - r * .42f, c.y - r * .22f))
}

private fun DrawScope.cloud(x: Float, y: Float, s: Float, alpha: Float) {
    val c = Color.White.copy(alpha = .92f * alpha)
    val p = Path().apply {
        addOval(Rect(Offset(x + s * .30f, y), s * .20f))
        addOval(Rect(Offset(x + s * .58f, y - s * .07f), s * .27f))
        addOval(Rect(Offset(x + s * .84f, y + s * .03f), s * .16f))
        addRoundRect(RoundRect(Rect(x + s * .10f, y, x + s, y + s * .20f), CornerRadius(s * .10f)))
    }
    drawPath(p, c)
}

private fun DrawScope.hills(g: Rect, base: Float, height: Float, waves: Float, color: Color, phase: Float) {
    val p = Path().apply {
        moveTo(g.left, base)
        for (i in 0..40) {
            val f = i / 40f
            val y = (.62f + .38f * sin(f * waves * 2 * PI.toFloat() + phase)) * (.75f + .25f * sin(f * 9f + phase * 2))
            lineTo(g.left + f * g.width, base - y * height * g.height)
        }
        lineTo(g.right, base + 1f)
        lineTo(g.left, base + 1f)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.shore(g: Rect, color: Color) {
    val p = Path().apply {
        moveTo(g.left, g.bottom)
        lineTo(g.left, g.bottom - g.height * .15f)
        cubicTo(g.left + g.width * .30f, g.bottom - g.height * .16f, g.left + g.width * .45f, g.bottom - g.height * .02f, g.right, g.bottom - g.height * .07f)
        lineTo(g.right, g.bottom)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.curtain(g: Rect, open: Float, day: Float, leftSide: Boolean) {
    val width = g.width * (.50f - .36f * open)
    val base = lerp(Color(0xFFA9442F), Room.Coral, .25f + .75f * day)
    val dark = lerp(Color(0xFF7C2D20), Color(0xFFD9512F), day)
    val dir = if (leftSide) 1f else -1f
    val edge = if (leftSide) g.left else g.right
    val gather = open * width * .35f // the lower part is tied back
    fun x(f: Float) = edge + dir * f
    val p = Path().apply {
        moveTo(x(0f), g.top)
        lineTo(x(width * 1.08f), g.top)
        cubicTo(x(width * 1.05f), g.top + g.height * .35f, x(width - gather * .3f), g.top + g.height * .55f, x(width - gather), g.top + g.height * .68f)
        cubicTo(x(width - gather * .6f), g.top + g.height * .82f, x(width * .9f), g.top + g.height * .92f, x(width * .92f), g.bottom)
        lineTo(x(0f), g.bottom)
        close()
    }
    drawPath(p, base)
    clipPath(p) {
        val folds = 4
        for (i in 0 until folds) {
            val f = width * (i + .62f) / folds
            val fold = Path().apply {
                moveTo(x(f), g.top)
                cubicTo(x(f), g.top + g.height * .4f, x(f - gather * .8f * i / folds), g.top + g.height * .6f, x(f - gather * i / folds), g.top + g.height * .68f)
                lineTo(x(f * .96f), g.bottom)
                lineTo(x(f * .96f + width * .085f), g.bottom)
                lineTo(x(f - gather * i / folds + width * .05f), g.top + g.height * .68f)
                cubicTo(x(f + width * .07f - gather * .8f * i / folds), g.top + g.height * .55f, x(f + width * .10f), g.top + g.height * .3f, x(f + width * .10f), g.top)
                close()
            }
            drawPath(fold, dark)
        }
    }
}

private fun DrawScope.plant(foot: Offset, s: Float, day: Float) {
    val leaf = lerp(Color(0xFF23584F), Room.Leaf, day)
    val leafDark = lerp(Color(0xFF194239), Color(0xFF469468), day)
    val stem = Offset(foot.x, foot.y - s * .75f)
    for ((angle, len, color) in listOf(Triple(-48f, 1.05f, leafDark), Triple(44f, 1.0f, leafDark), Triple(-20f, 1.35f, leaf), Triple(18f, 1.25f, leaf), Triple(0f, 1.0f, leafDark))) {
        rotate(angle, stem) {
            drawPath(Path().apply {
                moveTo(stem.x, stem.y)
                cubicTo(stem.x - s * .30f, stem.y - s * len * .45f, stem.x - s * .12f, stem.y - s * len * .9f, stem.x, stem.y - s * len)
                cubicTo(stem.x + s * .12f, stem.y - s * len * .9f, stem.x + s * .30f, stem.y - s * len * .45f, stem.x, stem.y)
            }, color)
        }
    }
    val pot = Path().apply {
        moveTo(foot.x - s * .42f, foot.y - s * .72f); lineTo(foot.x + s * .42f, foot.y - s * .72f)
        lineTo(foot.x + s * .30f, foot.y); lineTo(foot.x - s * .30f, foot.y); close()
    }
    drawPath(pot, lerp(Color(0xFF9C7A3A), Room.Sun, .3f + .7f * day))
    clipPath(pot) {
        drawRect(Color.Black.copy(alpha = .14f), Offset(foot.x + s * .08f, foot.y - s), Size(s, s))
        drawRect(Color.Black.copy(alpha = .12f), Offset(foot.x - s, foot.y - s * .60f), Size(s * 2, s * .06f))
    }
}
