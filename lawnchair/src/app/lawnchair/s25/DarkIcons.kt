package app.lawnchair.s25

import kotlin.math.abs

// Colors here are 0xAARRGGBB, and every measure of them runs from 0 to 1.
// This runs over every pixel of every app's icon when the theme changes. Functions that take a function are inline, and get it
// as a lambda, because one that is passed around as a value makes an object of every number it is called with.
private fun red(c: Int) = (c shr 16 and 255) / 255f
private fun green(c: Int) = (c shr 8 and 255) / 255f
private fun blue(c: Int) = (c and 255) / 255f
private fun light(c: Int) = red(c) * .299f + green(c) * .587f + blue(c) * .114f
private fun color(c: Int) = maxOf(red(c), green(c), blue(c)) - minOf(red(c), green(c), blue(c))
private fun apart(a: Int, b: Int) = maxOf(abs((a shr 16 and 255) - (b shr 16 and 255)), abs((a shr 8 and 255) - (b shr 8 and 255)), abs((a and 255) - (b and 255))) / 255f
private fun argb(a: Float, r: Float, g: Float, b: Float): Int {
    fun byte(v: Float) = (v.coerceIn(0f, 1f) * 255 + .5f).toInt()
    return byte(a) shl 24 or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
}
private fun mix(from: Int, to: Int, t: Float) =
    argb(1f, red(from) + (red(to) - red(from)) * t, green(from) + (green(to) - green(from)) * t, blue(from) + (blue(to) - blue(from)) * t)

/** At least [least] light, by mixing in white. */
private fun lift(c: Int, least: Float) = light(c).let { if (it < least) mix(c, -1, (least - it) / (1 - it)) else c }

private inline fun IntArray.share(of: (Int) -> Boolean, among: (Int) -> Boolean): Float {
    var all = 0
    var some = 0
    for (i in indices) if (among(i)) { all++; if (of(i)) some++ }
    return if (all == 0) 0f else some / all.toFloat()
}

private inline fun IntArray.mean(part: (Int) -> Float): Double {
    var sum = 0.0
    for (c in this) sum += part(c)
    return sum / size
}

/** Calls [visit] for the pixels above, below and beside [i]. */
private inline fun around(i: Int, size: Int, visit: (Int) -> Unit) {
    if (i % size > 0) visit(i - 1)
    if (i % size < size - 1) visit(i + 1)
    if (i >= size) visit(i - size)
    if (i < size * (size - 1)) visit(i + size)
}

/**
 * The drawing of an icon, lifted off its background to sit on the dark plate; null for a picture, which stays as it is.
 *
 * Android apps bring no dark icon, so this does what iOS does for apps without one. The plate goes dark in every icon. A
 * white or black drawing on a color takes that color, a colored one keeps its own, and what would be too dark to see
 * gets lighter. [flat] is the whole icon and [back] its background layer, if it has one.
 */
fun darkDrawing(flat: IntArray, back: IntArray?, size: Int): IntArray? {
    val ground = ground(flat, back, size) ?: return null
    val out = cutOut(flat, ground, size)
    fun alpha(i: Int) = (out[i] ushr 24) / 255f
    fun plain(i: Int) = color(out[i]) < .2f
    fun drawn(i: Int) = alpha(i) > .5f
    if (out.none { it ushr 24 > 128 }) return null

    val groundLight = ground.mean { light(it) }
    val groundColor = ground.mean { color(it) }
    if (groundLight < .25) return out // was readable on dark already
    if (groundLight < .9 && groundColor < .1) return null // on gray: a photo or a rendering, which has no color to take

    if (groundLight > .7 && groundColor < .15) {
        val black = flat.share({ light(flat[it]) < .4f && color(flat[it]) < .2f }, { drawn(it) })
        val grays = flat.share({ light(flat[it]) in .25f.. .75f && color(flat[it]) < .15f }, { drawn(it) })
        if (grays > .6f) return null // a black and white photo
        // White inside a colored drawing belongs to it. Inside a black one it is a hole.
        val holes = black > .15f
        if (!holes) keepInside(out, flat, size)
        for (i in out.indices) out[i] = out[i] and (255 shl 24) or (readable(out[i], turn = holes) and 0xFFFFFF)
        return out
    }

    val white = flat.share({ light(out[it]) > .75f && plain(it) }, { drawn(it) })
    val black = flat.share({ light(out[it]) < .35f && plain(it) }, { drawn(it) })
    if (white <= .6f && black <= .6f) keepInside(out, flat, size)
    for (i in out.indices) {
        val c = out[i]
        val plainness = ((.3f - color(c)) / .15f).coerceIn(0f, 1f)
        val brand = lift(ground[i], .55f - .25f * color(ground[i]))
        val next = when {
            white > .6f -> mix(c, brand, plainness * ((light(c) - .6f) / .2f).coerceIn(0f, 1f))
            black > .6f -> mix(c, brand, plainness * ((.5f - light(c)) / .2f).coerceIn(0f, 1f))
            // Black at half strength or less is a shadow.
            alpha(i) < .5f -> c
            else -> readable(c, turn = false)
        }
        out[i] = c and (255 shl 24) or (next and 0xFFFFFF)
    }
    return out
}

/** The background color at every pixel, or null when there is no plain one: the icon is a picture. */
private fun ground(flat: IntArray, back: IntArray?, size: Int): IntArray? {
    val edge = IntArray(4 * size) { i -> val at = i / 4; when (i % 4) { 0 -> at; 1 -> size * (size - 1) + at; 2 -> size * at; else -> size * at + size - 1 } }
    if (back != null && edge.count { apart(flat[it], back[it]) < .05f } > edge.size * .6f) {
        fun drawn(i: Int) = apart(flat[i], back[i]) > .1f
        val covers = flat.share({ drawn(it) }, { true })
        if (covers > .02f) { // some apps put the whole icon in the background
            if (smooth(back, size) || plane(back, IntArray(back.size) { it }, size, .9f) != null) return back
            // A lively background still works behind a plain white sign.
            if (covers < .75f && flat.share({ light(flat[it]) > .75f && color(flat[it]) < .15f }, { drawn(it) }) > .6f) return back
            return plane(flat, edge, size, .9f)
        }
    }
    return plane(flat, edge, size, .75f)
}

/** Without edges: a color or a gradient of any kind. */
private fun smooth(pixels: IntArray, size: Int) = pixels.share({ i ->
    (i % size == size - 1 || apart(pixels[i], pixels[i + 1]) < .04f) && (i >= size * (size - 1) || apart(pixels[i], pixels[i + size]) < .04f)
}, { true }) > .98f

/** One color, or an even gradient, that at least [share] of the pixels [at] agree with. */
private fun plane(pixels: IntArray, at: IntArray, size: Int, share: Float): IntArray? {
    fun IntArray.fits() = at.count { apart(pixels[it], this[it]) < .08f } >= at.size * share
    val one = argb(1f, middle(pixels, at) { red(it) }, middle(pixels, at) { green(it) }, middle(pixels, at) { blue(it) })
    IntArray(pixels.size) { one }.let { if (it.fits()) return it }

    val r = Slope(pixels, at, size) { red(it) }
    val g = Slope(pixels, at, size) { green(it) }
    val b = Slope(pixels, at, size) { blue(it) }
    return IntArray(pixels.size) { argb(1f, r.at(it), g.at(it), b.at(it)) }.takeIf { it.fits() }
}

private inline fun middle(pixels: IntArray, at: IntArray, part: (Int) -> Float) = FloatArray(at.size) { part(pixels[at[it]]) }.apply { sort() }[at.size / 2]

/** The even gradient closest to one part of the color of the pixels it is made from. */
private class Slope(private val size: Int, private val mean: Float, private val x: Float, private val y: Float) {
    fun at(i: Int) = mean + x * (i % size - (size - 1) / 2f) + y * (i / size - (size - 1) / 2f)
}

private inline fun Slope(pixels: IntArray, at: IntArray, size: Int, part: (Int) -> Float): Slope {
    val mid = (size - 1) / 2f
    var sum = 0.0
    var spread = 0.0
    var x = 0.0
    var y = 0.0
    for (i in at) {
        val value = part(pixels[i])
        sum += value
        spread += (i % size - mid) * (i % size - mid)
        x += (i % size - mid) * value
        y += (i / size - mid) * value
    }
    return Slope(size, (sum / at.size).toFloat(), (x / spread).toFloat(), (y / spread).toFloat())
}

/**
 * The drawing with soft edges, as if it had never had this [ground]. A pixel on an edge is part drawing, part background:
 * the drawing's color is found next to it, and how much of that color it holds is how opaque it becomes.
 */
private fun cutOut(flat: IntArray, ground: IntArray, size: Int) = IntArray(flat.size) { i ->
    val c = flat[i]
    val g = ground[i]
    val far = apart(c, g)
    if (far < .05f) return@IntArray 0
    var full = c
    var most = far
    var least = far
    for (y in maxOf(0, i / size - 2)..minOf(size - 1, i / size + 2)) for (x in maxOf(0, i % size - 2)..minOf(size - 1, i % size + 2)) {
        val other = flat[y * size + x]
        val distance = apart(other, ground[y * size + x])
        if (distance > most) { most = distance; full = other }
        if (distance < least) least = distance
    }
    val shade = unmix(c, g)
    if (most - far < .15f) {
        // No edge here. A darker tone of the background is mostly shadow, and one hardly different from it is
        // unevenness: both come in gently, or they would leave specks.
        val darker = red(c) <= red(g) + .02f && green(c) <= green(g) + .02f && blue(c) <= blue(g) + .02f
        if (darker && color(g) >= .15f) return@IntArray fade(c, far, .05f, .3f)
        if (darker && color(c) < .08f) return@IntArray fade(c, far, .15f, .15f)
        return@IntArray fade(c, far, .1f, .15f)
    }
    if (least > .1f) return@IntArray c // between two colors of the drawing
    val r = red(full) - red(g)
    val gr = green(full) - green(g)
    val b = blue(full) - blue(g)
    val part = (((red(c) - red(g)) * r + (green(c) - green(g)) * gr + (blue(c) - blue(g)) * b) / (r * r + gr * gr + b * b)).coerceIn(0f, 1f)
    if (apart(mix(g, full, part), c) < .06f) (part * 255).toInt() shl 24 or (full and 0xFFFFFF) else shade
}

/** Fades [c] in as its distance from the background, [far], grows from [from] by [over]. */
private fun fade(c: Int, far: Float, from: Float, over: Float) = (((far - from) / over).coerceIn(0f, 1f) * 255).toInt() shl 24 or (c and 0xFFFFFF)

/** The least opaque color that gives [c] when laid over [ground]. */
private fun unmix(c: Int, ground: Int): Int {
    fun part(v: Float, g: Float) = if (v > g) (v - g) / (1 - g) else if (v < g) (g - v) / g else 0f
    val a = maxOf(part(red(c), red(ground)), part(green(c), green(ground)), part(blue(c), blue(ground)))
    if (a == 0f) return 0
    fun full(v: Float, g: Float) = (v - g) / a + g
    return argb(a, full(red(c), red(ground)), full(green(c), green(ground)), full(blue(c), blue(ground)))
}

/** Takes back what [cutOut] did to everything the background does not reach from the edge, but for a soft rim. */
private fun keepInside(out: IntArray, flat: IntArray, size: Int) {
    val outside = BooleanArray(out.size)
    val open = IntArray(out.size * 4 + size * 4)
    var count = 0
    for (i in 0 until size) for (at in intArrayOf(i, size * (size - 1) + i, size * i, size * i + size - 1)) open[count++] = at
    while (count > 0) {
        val i = open[--count]
        if (outside[i] || out[i] ushr 24 > 40) continue
        outside[i] = true
        around(i, size) { if (!outside[it]) open[count++] = it }
    }
    repeat(2) {
        val rim = outside.copyOf()
        for (i in out.indices) if (rim[i]) around(i, size) { outside[it] = true }
    }
    // The holes in small letters are no part of the drawing.
    val seen = outside.copyOf()
    for (start in out.indices) if (!seen[start] && out[start] ushr 24 <= 40) {
        var end = 0
        count = 0
        open[count++] = start
        seen[start] = true
        while (end < count) around(open[end++], size) { if (!seen[it] && out[it] ushr 24 <= 40) { seen[it] = true; open[count++] = it } }
        if (count < out.size / 1000) for (k in 0 until count) { outside[open[k]] = true; around(open[k], size) { outside[it] = true } }
    }
    for (i in out.indices) if (!outside[i]) out[i] = flat[i]
}

/** Dark colors made lighter. With [turn], black becomes white and dark gray light gray. */
private fun readable(c: Int, turn: Boolean): Int {
    val lifted = lift(c, .42f - .14f * color(c)) // strong colors show up on dark by themselves
    if (!turn || light(c) >= .5f) return lifted
    return mix(lifted, c xor 0xFFFFFF, (1 - color(c) / .2f).coerceIn(0f, 1f))
}
