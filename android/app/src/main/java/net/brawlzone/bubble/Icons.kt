package net.brawlzone.bubble

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView

/**
 * Icons instead of emojis (1.50, owner 2026-12-10: "emojis? i don't like
 * emojis as icons ... exchange all emojis for fankit if possible otherwise
 * use nice icons").
 *
 * The art is Supercell's Fan Kit (drawable-nodpi `fk_*` and the `pin_*` the
 * squad reacts with), plus a few plain shapes of ours where the kit has none
 * (a star, a lock, arrows).
 *
 * Text that still carries an emoji, in any of the app's languages, is drawn
 * with the matching picture in its place ([rich]); [dress] does it for a whole
 * screen, from the same walk that sets the game's typeface.
 */
internal object Icons {

    /** Emoji to picture. The longer forms (with the variation selector) are folded in [rich]. */
    private val ART: Map<String, Int> = mapOf(
        "🔥" to R.drawable.fk_fire,
        "🧊" to R.drawable.fk_frost,
        "⭐" to R.drawable.ic_star,
        "🏆" to R.drawable.ic_trophy,
        "👑" to R.drawable.fk_crown,
        "🎁" to R.drawable.fk_gift,
        "⚔" to R.drawable.ic_versus,
        "🧩" to R.drawable.fk_daily,
        "👀" to R.drawable.fk_eyes,
        "🔒" to R.drawable.ic_lock,
        "😈" to R.drawable.pin_angry,
        "⏳" to R.drawable.fk_clock,
        "⏰" to R.drawable.fk_clock,
        "⏱" to R.drawable.fk_clock,
        "🌙" to R.drawable.fk_clock,
        "🦉" to R.drawable.pin_clock,
        "📈" to R.drawable.fk_up,
        "📉" to R.drawable.pin_phew,
        "💥" to R.drawable.fk_boom,
        "🎯" to R.drawable.fk_aim,
        "🛡" to R.drawable.fk_tank,
        "📅" to R.drawable.fk_calendar,
        "📊" to R.drawable.fk_podium,
        "✅" to R.drawable.ic_done,
        "🎉" to R.drawable.pin_rocket,
        "🏅" to R.drawable.fk_supporter,
        "⚡" to R.drawable.pin_energy,
        "🤝" to R.drawable.pin_love,
        "🫠" to R.drawable.pin_phew,
        "😵" to R.drawable.pin_phew,
        "🌱" to R.drawable.pin_light,
        "✨" to R.drawable.pin_gem,
        "😂" to R.drawable.pin_lol,
        "😱" to R.drawable.pin_wow,
        "💀" to R.drawable.pin_dead,
        "👏" to R.drawable.pin_clap,
        "💎" to R.drawable.pin_gem,
        "🐐" to R.drawable.pin_goat,
        "🚀" to R.drawable.pin_rocket,
        "☕" to R.drawable.fk_clock,
    )

    /** The squad's reactions (Feed.REACTIONS) as the Fan Kit's pins. */
    private val PINS = mapOf(
        "fire" to R.drawable.pin_fire, "lol" to R.drawable.pin_lol, "crown" to R.drawable.pin_crown,
        "wow" to R.drawable.pin_wow, "dead" to R.drawable.pin_dead, "clap" to R.drawable.pin_clap,
        "gem" to R.drawable.pin_gem, "goat" to R.drawable.pin_goat, "rocket" to R.drawable.pin_rocket,
    )

    fun reaction(key: String): Int = PINS[key] ?: R.drawable.pin_like

    /** The picture of the first emoji in a text, for a notification's large icon. */
    fun first(text: String): Int? {
        if (!suspect(text)) return null
        for (i in text.indices) at(text, i)?.let { return it.first }
        return null
    }

    fun bitmap(context: Context, res: Int, dp: Int = 48): android.graphics.Bitmap? {
        val d = context.getDrawable(res) ?: return null
        val size = Ui.px(context, dp)
        val k = size.toFloat() / maxOf(d.intrinsicWidth, d.intrinsicHeight, 1)
        val w = (d.intrinsicWidth * k).toInt().coerceAtLeast(1)
        val h = (d.intrinsicHeight * k).toInt().coerceAtLeast(1)
        val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        d.setBounds((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2)
        d.draw(Canvas(out))
        return out
    }

    private const val SELECTOR = '️'

    /** Whether any character could start an emoji: cheap, and false for nearly every string. */
    private fun suspect(text: CharSequence): Boolean = text.any { it in '\uD83C'..'\uD83E' || it in '⌚'..'➿' || it == '⭐' }

    /** The glyph starting at [i], with its length, when there is a picture for it. */
    private fun at(text: CharSequence, i: Int): Pair<Int, Int>? {
        val len = if (Character.isHighSurrogate(text[i]) && i + 1 < text.length) 2 else 1
        val art = ART[text.subSequence(i, i + len).toString()] ?: return null
        val more = if (i + len < text.length && text[i + len] == SELECTOR) 1 else 0
        return art to len + more
    }

    /** [text] with each known emoji drawn as its picture, [size] pixels of text high. */
    fun rich(context: Context, text: CharSequence, size: Float): CharSequence {
        if (!suspect(text)) return text
        var out: SpannableStringBuilder? = null
        var i = 0
        while (i < text.length) {
            val hit = at(text, i)
            if (hit == null) {
                i++
                continue
            }
            val b = out ?: SpannableStringBuilder(text).also { out = it }
            // A text already dressed keeps its pictures.
            if (b.getSpans(i, i + hit.second, Inline::class.java).isEmpty()) {
                drawable(context, hit.first, size)?.let { b.setSpan(Inline(it), i, i + hit.second, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
            i += hit.second
        }
        return out ?: text
    }

    /** [text] without its emojis, for places that can only show letters (notifications, widgets). */
    fun plain(text: String): String {
        if (!suspect(text)) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val hit = at(text, i)
            if (hit == null) out.append(text[i++]) else i += hit.second
        }
        return out.toString().replace(Regex("[ \\u00A0]{2,}"), " ").lines().joinToString("\n") { it.trim() }.trim()
    }

    /** A picture and some words: "[icon] 12 kills". */
    fun line(context: Context, icon: Int, text: CharSequence, size: Float): CharSequence {
        val b = SpannableStringBuilder("  ").append(text)
        drawable(context, icon, size)?.let { b.setSpan(Inline(it), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        return b
    }

    private fun drawable(context: Context, res: Int, size: Float): Drawable? = context.getDrawable(res)?.mutate()?.apply {
        val h = (size * 1.22f).toInt()
        val w = if (intrinsicHeight > 0) h * intrinsicWidth / intrinsicHeight else h
        setBounds(0, 0, w, h)
    }

    /** Every text under [root] with its emojis as pictures. */
    fun dress(root: View) {
        if (root is ViewGroup) for (i in 0 until root.childCount) dress(root.getChildAt(i))
        if (root is TextView && root !is EditText) {
            val now = root.text ?: return
            val dressed = rich(root.context, now, root.textSize)
            if (dressed !== now) root.text = dressed
        }
    }

    /** Sits on the middle of the line, where ImageSpan only knows its foot. */
    private class Inline(drawable: Drawable) : ImageSpan(drawable) {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int = drawable.bounds.width()

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val fm = paint.fontMetrics
            val mid = y + (fm.ascent + fm.descent) / 2
            canvas.save()
            canvas.translate(x, mid - drawable.bounds.height() / 2f)
            drawable.draw(canvas)
            canvas.restore()
        }
    }
}
