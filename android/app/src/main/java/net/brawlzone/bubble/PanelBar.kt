package net.brawlzone.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import org.json.JSONObject

/**
 * The panel's one header (2.0).
 *
 * The panel is ~340 dp tall with the phone on its side, and until 1.53 two
 * rows said the same thing: the app's (the bubble's icon, "BrawlZone", close)
 * and the page's (the same icon, the player, Ask, more). This is both: it is
 * the part to drag the panel by, and the page fills in the words ([say]) and
 * answers its taps. With no page (offline, nothing saved) it is still the
 * handle and the close button.
 *
 * It wears the app's colours ([Skins]), like the page under it.
 */
@SuppressLint("ViewConstructor")
internal class PanelBar(
    context: Context,
    private val onCard: () -> Unit,
    onAsk: () -> Unit,
    onMore: () -> Unit,
    onClose: () -> Unit,
) : FrameLayout(context) {
    private val face = ImageView(context)
    private val name = TextView(context)
    private val line = TextView(context)
    private val ask = button(R.drawable.ic_ask, 7, onAsk)
    private val more = button(R.drawable.ic_more, 6, onMore)
    private val close = button(R.drawable.ic_close, 7, onClose)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private var light = 0
    private var middle = 0
    private var ground = 0

    init {
        setWillNotDraw(false)
        addView(
            View(context).apply { background = Ui.rounded(context, 0x66FFFFFF, 2, 0) },
            LayoutParams(px(36), px(4), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = px(4) },
        )
        val display = if (AppLang.byCode(AppLang.current(context))?.latin == false) null else runCatching { ResourcesCompat.getFont(context, R.font.lilita_one) }.getOrNull()
        name.apply {
            text = "BrawlZone"
            textSize = 15f
            setTextColor(BattleUi.INK)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = display ?: android.graphics.Typeface.DEFAULT_BOLD
            setShadowLayer(1f, 0f, px(1).toFloat(), 0xCC050A1F.toInt())
            includeFontPadding = false
        }
        line.apply {
            textSize = 11f
            setTextColor(Ui.MUTED)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(0, px(2), 0, 0)
            visibility = View.GONE
        }
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(px(9), 0, px(6), 0)
            addView(name)
            addView(line)
        }
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(px(12), px(10), px(8), px(4))
            addView(face, LinearLayout.LayoutParams(px(30), px(30)))
            addView(words, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            for (b in listOf(ask, more, close)) addView(b, LinearLayout.LayoutParams(px(32), px(32)).apply { marginStart = px(6) })
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, px(HEIGHT)))
        // Nothing to open before the page has said who is playing.
        ask.visibility = View.GONE
        more.visibility = View.GONE
    }

    private fun px(dp: Int) = Ui.px(context, dp)

    private fun button(icon: Int, inset: Int, onTap: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        val p = Ui.px(context, inset)
        setPadding(p, p, p, p)
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
    }

    /** The face of the bubble that opened it, and the colours chosen in the app. [skin] is [Skins.wrap]'s context. */
    fun dress(skin: Context) {
        // The app's language, not the phone's: the page under it turns around with that one.
        layoutDirection = skin.resources.configuration.layoutDirection
        face.background = BubbleLook.badge(context)
        val icon = Face.bitmap(context)
        val ring = px(if (icon != null) 2 else 6)
        if (icon != null) face.setImageDrawable(RoundedBitmapDrawableFactory.create(resources, icon).apply { isCircular = true })
        else face.setImageResource(R.drawable.bubble_glyph)
        face.scaleType = if (icon != null) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        face.setPadding(ring, ring, ring, ring)
        light = skin.getColor(R.color.screen_top)
        middle = Skins.middle(skin)
        ground = skin.getColor(R.color.background)
        fun tile(a: Int, b: Int) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(a, b)).apply {
            cornerRadius = px(10).toFloat()
            setStroke(px(2), Ui.OUTLINE)
        }
        // Violet like the page's: never read as one of the tabs.
        ask.background = tile(0xFFC9A8FF.toInt(), 0xFF7A4CFF.toInt())
        for (b in listOf(more, close)) b.background = tile(skin.getColor(R.color.surface_3), skin.getColor(R.color.surface))
        shade(width)
        invalidate()
    }

    /**
     * What the page says the bar should read: the player's name, the line
     * under it in coloured pieces, and whether a page of its own is open over
     * the tabs (then only close is left).
     */
    fun say(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        o.optString("name").take(60).takeIf { it.isNotEmpty() }?.let { name.text = it }
        val text = SpannableStringBuilder()
        val parts = o.optJSONArray("line")
        for (i in 0 until (parts?.length() ?: 0)) {
            val part = parts?.optJSONArray(i) ?: continue
            if (text.isNotEmpty()) text.append("  ·  ")
            val from = text.length
            text.append(part.optString(0).take(40))
            val color = when (part.optString(1)) {
                "win" -> WIN
                "loss" -> LOSS
                "strong" -> BattleUi.INK
                "gold" -> Ui.GOLD
                else -> null
            }
            if (color != null) text.setSpan(ForegroundColorSpan(color), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        line.text = text
        line.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        val tabs = !o.optBoolean("over")
        ask.visibility = if (tabs) View.VISIBLE else View.GONE
        more.visibility = if (tabs) View.VISIBLE else View.GONE
        o.optJSONObject("labels")?.let { l ->
            ask.contentDescription = l.optString("ask")
            more.contentDescription = l.optString("more")
            close.contentDescription = l.optString("close")
        }
    }

    /** A tap on the bar itself, off its buttons: the player's drawer in the page. */
    override fun performClick(): Boolean {
        super.performClick()
        onCard()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shade(w)
    }

    /**
     * The panel's light: an ellipse from the bar's top edge, 1.2 widths across
     * and 55% of the page below plus this bar down. The page draws the same one
     * (html[data-hd] .bz-screen), so no line shows where the bar ends.
     */
    private fun shade(w: Int) {
        if (w <= 0 || ground == 0) return
        val page = (((parent as? View)?.height ?: 0) - px(HEIGHT)).coerceAtLeast(0)
        val ry = page * 0.55f + px(HEIGHT)
        paint.shader = RadialGradient(0f, 0f, ry, intArrayOf(light, middle, ground), floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(w * 1.2f / ry, 1f); postTranslate(w / 2f, 0f) })
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (paint.shader != null) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    companion object {
        const val HEIGHT = 48
        private const val WIN = 0xFF4BE08A.toInt()
        private const val LOSS = 0xFFFF6B7A.toInt()
    }
}
