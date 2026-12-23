package net.brawlzone.bubble

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Reading the map's name off the plate without a text-recognition library.
 *
 * The plate's lines are white letters in the game's display font, which is
 * Lilita One (OFL). The app draws every Ranked map's name in that font, and
 * the line on screen is compared with each drawing as a shape: the white
 * pixels cut to their bounding box, stretched to a fixed grid, correlated.
 * Measured margins are under MIN_SCORE below.
 *
 * The game translates map names: each map is drawn in every language the game
 * writes in this font. In the others the map stays empty (the plate's colour
 * says its mode, and the player's own tap teaches the plate).
 */
object DraftText {
    private const val GH = 24
    private const val GW = 192

    /** A line of text as a shape: unit-length, zero-mean, plus its width over height. */
    class Shape(val v: FloatArray, val aspect: Float)

    /**
     * The plate's white text in [r], or null when there is none worth reading.
     * Soft, not on/off: at capture size a letter's stroke is two or three
     * pixels, and its edge pixels carry half the shape.
     */
    fun mask(frame: DraftCore.Image, r: DraftCore.Rect): Shape? = read(frame, r) { p -> min((p shr 16) and 0xFF, min((p shr 8) and 0xFF, p and 0xFF)) }

    /** The same on a blue row, where a player's name can be white, yellow, orange or pink: whatever is red enough is text. */
    fun light(frame: DraftCore.Image, r: DraftCore.Rect): Shape? = read(frame, r) { p -> (p shr 16) and 0xFF }

    private inline fun read(frame: DraftCore.Image, r: DraftCore.Rect, bright: (Int) -> Int): Shape? {
        val x0 = r.left.coerceIn(0, frame.width)
        val x1 = r.right.coerceIn(x0, frame.width)
        val y0 = r.top.coerceIn(0, frame.height)
        val y1 = r.bottom.coerceIn(y0, frame.height)
        val w = x1 - x0
        val h = y1 - y0
        if (w < 8 || h < 4) return null
        val ink = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val p = frame.pixels[(y0 + y) * frame.width + x0 + x]
            val m = bright(p)
            ink[y * w + x] = ((m - INK_FROM) / (INK_TO - INK_FROM)).coerceIn(0f, 1f)
        }
        return shape(ink, w, h, minPixels = h * 3)
    }

    private const val INK_FROM = 140f
    private const val INK_TO = 220f

    /** A drawn name: [ink] is how much of each pixel the letters cover, 0-1. */
    fun drawn(ink: FloatArray, w: Int, h: Int): Shape? = shape(ink, w, h, minPixels = 10)

    fun shape(ink: FloatArray, w: Int, h: Int, minPixels: Int): Shape? {
        var l = w
        var t = h
        var r = -1
        var b = -1
        var n = 0
        for (y in 0 until h) for (x in 0 until w) if (ink[y * w + x] > 0.5f) {
            n++
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            if (y > b) b = y
        }
        if (n < minPixels || r < l || b < t) return null
        val bw = r - l + 1
        val bh = b - t + 1
        if (bh < 3) return null
        // Area average onto the grid: robust at any source size.
        val g = FloatArray(GH * GW)
        for (gy in 0 until GH) for (gx in 0 until GW) {
            val sx0 = l + gx * bw / GW
            val sx1 = max(sx0 + 1, l + (gx + 1) * bw / GW)
            val sy0 = t + gy * bh / GH
            val sy1 = max(sy0 + 1, t + (gy + 1) * bh / GH)
            var sum = 0f
            var all = 0
            for (y in sy0 until min(sy1, h)) for (x in sx0 until min(sx1, w)) {
                all++
                sum += ink[y * w + x]
            }
            g[gy * GW + gx] = if (all == 0) 0f else sum / all
        }
        // A slight blur (a row up and down, two cells across): a stroke a pixel
        // off between the screen and the drawing still overlaps.
        val v = blur(g)
        var mean = 0f
        for (x in v) mean += x
        mean /= v.size
        var norm = 0f
        for (i in v.indices) {
            v[i] -= mean
            norm += v[i] * v[i]
        }
        norm = sqrt(norm)
        if (norm < 1e-6f) return null
        for (i in v.indices) v[i] /= norm
        return Shape(v, bw.toFloat() / bh)
    }

    private fun blur(g: FloatArray): FloatArray {
        val across = FloatArray(g.size)
        for (y in 0 until GH) for (x in 0 until GW) {
            var s = 0f
            for (d in -2..2) s += g[y * GW + (x + d).coerceIn(0, GW - 1)]
            across[y * GW + x] = s / 5
        }
        val out = FloatArray(g.size)
        for (y in 0 until GH) for (x in 0 until GW) {
            var s = 0f
            for (d in -1..1) s += across[(y + d).coerceIn(0, GH - 1) * GW + x]
            out[y * GW + x] = s / 3
        }
        return out
    }

    /**
     * Correlation of the two shapes, scaled down by how far their widths
     * disagree (gently: at capture size a line's height is 15 pixels give or
     * take one).
     */
    fun score(a: Shape, b: Shape): Float {
        var s = 0f
        for (i in a.v.indices) s += a.v[i] * b.v[i]
        return s * sqrt(min(a.aspect, b.aspect) / max(a.aspect, b.aspect))
    }

    class Match(val name: String?, val best: Float, val margin: Float)

    /**
     * A name only when it is clearly the one. Measured on captures 640-713
     * pixels tall, against all 25 Ranked names at once: right ones 0.76-0.94,
     * every wrong one at least 0.35 below the right one.
     */
    const val MIN_SCORE = 0.70f
    const val MIN_MARGIN = 0.25f

    /** [of]: what a name stands for. Two names of one map (another language's) are not rivals. */
    fun best(line: Shape, names: Map<String, Shape>, of: (String) -> String = { it }): Match {
        val scored = names.map { (name, shape) -> name to score(line, shape) }
        val top = scored.maxByOrNull { it.second }
        val bestName = top?.first
        val best = top?.second ?: -2f
        val second = scored.filter { bestName != null && of(it.first) != of(bestName) }.maxOfOrNull { it.second } ?: -2f
        if (bestName == null) return Match(null, 0f, 0f)
        val margin = if (second < -1f) best else best - second
        return Match(if (best >= MIN_SCORE && margin >= MIN_MARGIN) bestName else null, best, margin)
    }
}
