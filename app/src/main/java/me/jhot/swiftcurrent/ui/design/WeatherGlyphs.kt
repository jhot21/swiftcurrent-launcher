package me.jhot.swiftcurrent.ui.design

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import me.jhot.swiftcurrent.weather.Condition
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The weather marks we draw. Fewer than [Condition]s on purpose: a glyph has to read at the agenda's date-line
 * size, where drizzle and rain, or sleet and snow, cannot be told apart anyway.
 */
enum class WeatherGlyph {
    CLEAR_DAY,
    CLEAR_NIGHT,
    PARTLY_CLOUDY_DAY,
    PARTLY_CLOUDY_NIGHT,
    CLOUDY,
    FOG,
    SMOKE,
    RAIN,
    SHOWERS,
    THUNDERSTORM,
    SNOW,
    BLIZZARD,
    WIND,
    HOT,
    COLD,
}

/** No `else`: a new [Condition] fails the build here until someone decides what it looks like. */
fun Condition.glyph(): WeatherGlyph = when (this) {
    Condition.CLEAR_DAY -> WeatherGlyph.CLEAR_DAY
    Condition.CLEAR_NIGHT -> WeatherGlyph.CLEAR_NIGHT
    Condition.PARTLY_CLOUDY_DAY -> WeatherGlyph.PARTLY_CLOUDY_DAY
    Condition.PARTLY_CLOUDY_NIGHT -> WeatherGlyph.PARTLY_CLOUDY_NIGHT
    Condition.CLOUDY -> WeatherGlyph.CLOUDY
    Condition.FOG -> WeatherGlyph.FOG
    Condition.HAZE, Condition.SMOKE, Condition.DUST -> WeatherGlyph.SMOKE
    Condition.DRIZZLE, Condition.RAIN -> WeatherGlyph.RAIN
    Condition.SHOWERS -> WeatherGlyph.SHOWERS
    Condition.THUNDERSTORM, Condition.HAIL -> WeatherGlyph.THUNDERSTORM
    Condition.SNOW, Condition.SLEET, Condition.FREEZING_RAIN -> WeatherGlyph.SNOW
    Condition.BLIZZARD, Condition.BLOWING_SNOW -> WeatherGlyph.BLIZZARD
    Condition.WIND, Condition.TORNADO -> WeatherGlyph.WIND
    Condition.HOT -> WeatherGlyph.HOT
    Condition.COLD -> WeatherGlyph.COLD
}

/**
 * One weather glyph in the largest centred square of the box, [color] stroked [width] wide. Every stroke stays a
 * full stroke away from the box edge, so nothing is clipped however thick the line is. The geometry is the same
 * at every size; only [width] changes.
 */
fun Modifier.weatherGlyph(glyph: WeatherGlyph, color: Color, width: Dp): Modifier = drawWithCache {
    val stroke = width.toPx()
    val side = minOf(size.width, size.height) - 2 * stroke
    val drawing = Drawing()
    if (side > 0f) {
        val frame = Frame((size.width - side) / 2f, (size.height - side) / 2f, side)
        drawing.draw(glyph, frame, stroke)
    }
    val style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    onDrawBehind {
        // The sun or moon of a partly cloudy glyph is drawn first and cut away where the cloud (plus a gap) is.
        val mask = drawing.mask
        if (mask != null) {
            clipPath(mask, ClipOp.Difference) { drawPath(drawing.back, color, style = style) }
        } else {
            drawPath(drawing.back, color, style = style)
        }
        drawPath(drawing.front, color, style = style)
    }
}

/** The square a glyph is drawn in: [x] and [y] map 0..1 onto it, so a recipe never mentions pixels. */
private class Frame(val x0: Float, val y0: Float, val a: Float) {
    fun x(u: Float) = x0 + a * u
    fun y(v: Float) = y0 + a * v
    fun len(u: Float) = a * u
    fun at(u: Float, v: Float) = Offset(x(u), y(v))
}

/** [back] is cut away inside [mask]; [front] is always drawn whole. */
private class Drawing {
    val back = Path()
    val front = Path()
    var mask: Path? = null

    fun draw(glyph: WeatherGlyph, f: Frame, stroke: Float) {
        when (glyph) {
            WeatherGlyph.CLEAR_DAY -> front.sun(f, 0.5f, 0.5f, 0.21f)
            WeatherGlyph.CLEAR_NIGHT -> front.moon(f, 0.5f, 0.5f, 0.34f)
            WeatherGlyph.PARTLY_CLOUDY_DAY -> {
                back.sun(f, 0.34f, 0.34f, 0.17f, skip = setOf(0, 1, 2))
                cloudInFront(f, stroke, 0.28f, 0.48f, 0.70f)
            }
            WeatherGlyph.PARTLY_CLOUDY_NIGHT -> {
                back.moon(f, 0.32f, 0.33f, 0.21f)
                cloudInFront(f, stroke, 0.28f, 0.48f, 0.70f)
            }
            WeatherGlyph.CLOUDY -> front.cloud(f, 0.04f, 0.24f, 0.92f)
            WeatherGlyph.FOG -> {
                front.cloud(f, 0.14f, 0.06f, 0.72f)
                front.line(f, 0.10f, 0.64f, 0.90f, 0.64f)
                front.line(f, 0.24f, 0.80f, 0.90f, 0.80f)
            }
            WeatherGlyph.SMOKE -> {
                // Staggered, so they read as rising smoke and not as a bracket.
                front.wisp(f, 0.26f, 0.92f, 0.22f, 0.07f, 3, flip = false)
                front.wisp(f, 0.50f, 0.84f, 0.08f, 0.07f, 3, flip = true)
                front.wisp(f, 0.74f, 0.92f, 0.30f, 0.07f, 3, flip = false)
            }
            WeatherGlyph.RAIN -> {
                front.cloud(f, 0.06f, 0.08f, 0.88f)
                listOf(0.30f, 0.50f, 0.70f).forEach { front.streak(f, it, 0.70f, 0.92f) }
            }
            WeatherGlyph.SHOWERS -> {
                back.sun(f, 0.32f, 0.30f, 0.15f, skip = setOf(0, 1, 2))
                cloudInFront(f, stroke, 0.26f, 0.34f, 0.68f)
                listOf(0.46f, 0.70f).forEach { front.streak(f, it, 0.84f, 0.99f) }
            }
            WeatherGlyph.THUNDERSTORM -> {
                front.cloud(f, 0.06f, 0.04f, 0.88f)
                front.moveTo(f.x(0.58f), f.y(0.58f))
                front.lineTo(f.x(0.38f), f.y(0.79f))
                front.lineTo(f.x(0.56f), f.y(0.79f))
                front.lineTo(f.x(0.40f), f.y(0.99f))
            }
            WeatherGlyph.SNOW -> {
                front.cloud(f, 0.06f, 0.08f, 0.88f)
                front.flake(f, 0.32f, 0.82f, 0.11f)
                front.flake(f, 0.68f, 0.82f, 0.11f)
            }
            WeatherGlyph.BLIZZARD -> {
                front.cloud(f, 0.06f, 0.06f, 0.88f)
                front.flake(f, 0.26f, 0.80f, 0.08f)
                front.line(f, 0.46f, 0.70f, 0.92f, 0.70f)
                front.line(f, 0.46f, 0.88f, 0.76f, 0.88f)
            }
            WeatherGlyph.WIND -> {
                front.windLine(f, 0.08f, 0.62f, 0.30f, 0.10f, curlUp = true)
                front.windLine(f, 0.08f, 0.84f, 0.52f, 0.12f, curlUp = true)
                front.windLine(f, 0.08f, 0.50f, 0.74f, 0.09f, curlUp = false)
            }
            WeatherGlyph.HOT -> front.thermometer(f, 0.40f)
            WeatherGlyph.COLD -> front.flake(f, 0.5f, 0.5f, 0.42f, ticks = true)
        }
    }

    /** The cloud outline in [front], and the same cloud, a stroke wider, as the hole [back] is cut around. */
    private fun cloudInFront(f: Frame, stroke: Float, left: Float, top: Float, width: Float) {
        front.cloud(f, left, top, width)
        mask = Path().apply { cloud(f, left, top, width, pad = stroke * 1.2f) }
    }
}

private class Disc(val c: Offset, val r: Float) {
    val rect get() = Rect(c, r)

    /** Degrees clockwise from 3 o'clock (screen y points down), 0 until 360. */
    fun angleTo(p: Offset): Float = (atan2(p.y - c.y, p.x - c.x) * 180f / PI.toFloat() + 360f) % 360f

    fun pointAt(deg: Float) = Offset(c.x + r * cos(deg * PI.toFloat() / 180f), c.y + r * sin(deg * PI.toFloat() / 180f))

    fun contains(p: Offset) = (p - c).getDistance() < r
}

/** Clockwise degrees from one angle to the next. */
private fun sweep(from: Float, to: Float) = (to - from + 360f) % 360f

/** The two points where two circles cross; the circles must overlap without one containing the other. */
private fun crossings(a: Disc, b: Disc): Pair<Offset, Offset> {
    val d = (b.c - a.c).getDistance()
    val along = (a.r * a.r - b.r * b.r + d * d) / (2f * d)
    val h = sqrt(max(0f, a.r * a.r - along * along))
    val ux = (b.c.x - a.c.x) / d
    val uy = (b.c.y - a.c.y) / d
    val mx = a.c.x + ux * along
    val my = a.c.y + uy * along
    return Offset(mx - uy * h, my + ux * h) to Offset(mx + uy * h, my - ux * h)
}

private fun upperCrossing(a: Disc, b: Disc): Offset = crossings(a, b).let { (p, q) -> if (p.y < q.y) p else q }

/**
 * A circle with [rays] strokes round it, [from] to [to] times the radius out, counted clockwise from 3 o'clock.
 * A sun that sits behind a cloud [skip]s the rays the cloud would leave half-hidden.
 */
private fun Path.sun(
    f: Frame,
    cx: Float,
    cy: Float,
    r: Float,
    rays: Int = 8,
    from: Float = 1.5f,
    to: Float = 2.0f,
    skip: Set<Int> = emptySet(),
) {
    val c = f.at(cx, cy)
    val radius = f.len(r)
    addOval(Rect(c, radius))
    for (i in 0 until rays) {
        if (i in skip) continue
        val a = 2f * PI.toFloat() * i / rays
        moveTo(c.x + cos(a) * radius * from, c.y + sin(a) * radius * from)
        lineTo(c.x + cos(a) * radius * to, c.y + sin(a) * radius * to)
    }
}

/** A crescent: a circle with a bite out of its upper right. */
private fun Path.moon(f: Frame, cx: Float, cy: Float, r: Float) {
    val o = Disc(f.at(cx, cy), f.len(r))
    val cut = Disc(Offset(o.c.x + o.r * 0.55f, o.c.y - o.r * 0.42f), o.r * 0.82f)
    var (start, end) = crossings(o, cut)
    var from = o.angleTo(start)
    var sw = sweep(from, o.angleTo(end))
    // Keep the arc of the outer circle that lies outside the bite.
    if (cut.contains(o.pointAt(from + sw / 2f))) {
        start = end.also { end = start }
        from = o.angleTo(start)
        sw = sweep(from, o.angleTo(end))
    }
    moveTo(start.x, start.y)
    arcTo(o.rect, from, sw, false)
    // Back along the bite, the way that stays inside the outer circle.
    val back = cut.angleTo(end)
    var sw2 = sweep(back, cut.angleTo(start))
    if (!o.contains(cut.pointAt(back + sw2 / 2f))) sw2 -= 360f
    arcTo(cut.rect, back, sw2, false)
    close()
}

/**
 * A cloud: a flat bottom under three overlapping circles, one outline. [left], [top] and [width] place it in
 * the frame (its height follows from the width); [pad] grows it by that many pixels all round.
 */
private fun Path.cloud(f: Frame, left: Float, top: Float, width: Float, pad: Float = 0f) {
    val k = f.len(width)
    val ox = f.x(left)
    val oy = f.y(top)
    fun disc(u: Float, v: Float, r: Float) = Disc(Offset(ox + k * u, oy + k * v), k * r + pad)
    val l = disc(0.167f, 0.405f, 0.167f)
    val m = disc(0.476f, 0.262f, 0.262f)
    val r = disc(0.810f, 0.381f, 0.190f)
    val p1 = upperCrossing(l, m)
    val p2 = upperCrossing(m, r)
    moveTo(l.c.x, l.c.y + l.r)
    arcTo(l.rect, 90f, sweep(90f, l.angleTo(p1)), false)
    arcTo(m.rect, m.angleTo(p1), sweep(m.angleTo(p1), m.angleTo(p2)), false)
    arcTo(r.rect, r.angleTo(p2), sweep(r.angleTo(p2), 90f), false)
    close()
}

private fun Path.line(f: Frame, x0: Float, y0: Float, x1: Float, y1: Float) {
    moveTo(f.x(x0), f.y(y0))
    lineTo(f.x(x1), f.y(y1))
}

/** A short slanted rain stroke from [y0] down to [y1] around [x]. */
private fun Path.streak(f: Frame, x: Float, y0: Float, y1: Float) = line(f, x + 0.035f, y0, x - 0.035f, y1)

/** A flake: three lines through the centre, and with [ticks] a small V on each arm. */
private fun Path.flake(f: Frame, cx: Float, cy: Float, r: Float, ticks: Boolean = false) {
    val c = f.at(cx, cy)
    val radius = f.len(r)
    for (i in 0 until 3) {
        val a = PI.toFloat() / 2f + PI.toFloat() * i / 3f
        moveTo(c.x - cos(a) * radius, c.y - sin(a) * radius)
        lineTo(c.x + cos(a) * radius, c.y + sin(a) * radius)
        if (!ticks) continue
        for (arm in listOf(a, a + PI.toFloat())) {
            val q = Offset(c.x + cos(arm) * radius * 0.62f, c.y + sin(arm) * radius * 0.62f)
            for (turn in listOf(-0.75f, 0.75f)) {
                moveTo(q.x, q.y)
                lineTo(q.x + cos(arm + turn) * radius * 0.3f, q.y + sin(arm + turn) * radius * 0.3f)
            }
        }
    }
}

/** A horizontal line from [x0] to [x1] at [y] that ends in a curl of radius [r], up or down. */
private fun Path.windLine(f: Frame, x0: Float, x1: Float, y: Float, r: Float, curlUp: Boolean) {
    moveTo(f.x(x0), f.y(y))
    lineTo(f.x(x1), f.y(y))
    val radius = f.len(r)
    if (curlUp) {
        arcTo(Rect(Offset(f.x(x1), f.y(y) - radius), radius), 90f, -270f, false)
    } else {
        arcTo(Rect(Offset(f.x(x1), f.y(y) + radius), radius), 270f, 270f, false)
    }
}

/** A thermometer with its mercury up, and three marks on its right: the stem outline runs into the bulb's. */
private fun Path.thermometer(f: Frame, cx: Float) {
    val half = 0.09f
    val bulb = Disc(f.at(cx, 0.77f), f.len(0.19f))
    val cap = Disc(f.at(cx, 0.17f), f.len(half))
    // Where the stem's sides meet the bulb.
    val reach = sqrt(bulb.r * bulb.r - f.len(half) * f.len(half))
    val left = Offset(f.x(cx - half), bulb.c.y - reach)
    val right = Offset(f.x(cx + half), bulb.c.y - reach)
    moveTo(left.x, cap.c.y)
    lineTo(left.x, left.y)
    val from = bulb.angleTo(left)
    // Round the bottom, anticlockwise, to the stem's right side.
    arcTo(bulb.rect, from, -sweep(bulb.angleTo(right), from), false)
    lineTo(right.x, cap.c.y)
    arcTo(cap.rect, 0f, -180f, false)
    close()
    line(f, cx, 0.36f, cx, 0.74f)
    line(f, cx + 0.19f, 0.20f, cx + 0.34f, 0.20f)
    line(f, cx + 0.19f, 0.34f, cx + 0.29f, 0.34f)
    line(f, cx + 0.19f, 0.48f, cx + 0.34f, 0.48f)
}

/** A vertical wavy line from [y0] up to [y1]; [flip] starts the first hump on the other side. */
private fun Path.wisp(f: Frame, x: Float, y0: Float, y1: Float, amp: Float, segments: Int, flip: Boolean) {
    moveTo(f.x(x), f.y(y0))
    val seg = (y1 - y0) / segments
    for (i in 0 until segments) {
        val sign = if ((i % 2 == 0) != flip) -1f else 1f
        quadraticTo(f.x(x + sign * 2f * amp), f.y(y0 + seg * (i + 0.5f)), f.x(x), f.y(y0 + seg * (i + 1)))
    }
}
