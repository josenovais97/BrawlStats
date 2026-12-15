package net.brawlzone.bubble

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import net.brawlzone.bubble.Ui.grow

/**
 * A native ad drawn as one of the app's cards (2.1, Ads.placeCard): who it is
 * from, the picture or the video, a line about it and its button. Marked "Ad"
 * beside the name, and its button is the app's blue one, never the gold of the
 * app's own, so nobody takes it for part of Bubble. Google draws its own
 * AdChoices mark in the top right corner, which is kept clear.
 */
internal object NativeCard {

    private const val MEDIA_MIN = 120
    private const val MEDIA_MAX = 210

    fun view(activity: Activity, ad: NativeAd): NativeAdView {
        val view = NativeAdView(activity)
        val card = Ui.card(activity, 10)

        val headline = Ui.text(activity, ad.headline.orEmpty(), 16f, bold = true, lines = 2)
        view.headlineView = headline
        val from = ad.advertiser?.takeIf { it.isNotBlank() } ?: ad.store?.takeIf { it.isNotBlank() }
        card.addView(
            Ui.row(activity, 11).apply {
                setPaddingRelative(0, 0, Ui.px(activity, 22), 0)
                ad.icon?.drawable?.let { picture ->
                    val icon = Ui.image(activity, 46, 11).apply { setImageDrawable(picture) }
                    view.iconView = icon
                    addView(icon)
                }
                addView(
                    Ui.column(activity, 3).apply {
                        addView(headline)
                        addView(
                            Ui.row(activity, 7).apply {
                                addView(
                                    Ui.text(activity, activity.getString(R.string.ad_label), 11f, activity.getColor(R.color.brand_ink), bold = true, lines = 1).apply {
                                        background = Ui.rounded(activity, Ui.GOLD, 6, 0)
                                        setPadding(Ui.px(activity, 6), Ui.px(activity, 1), Ui.px(activity, 6), Ui.px(activity, 1))
                                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    },
                                )
                                if (from != null) {
                                    val name = Ui.text(activity, from, 12.5f, Ui.MUTED, lines = 1).grow()
                                    if (ad.advertiser?.isNotBlank() == true) view.advertiserView = name else view.storeView = name
                                    addView(name)
                                }
                            },
                        )
                    }.grow(),
                )
            },
        )

        ad.mediaContent?.let { content ->
            val media = MediaView(activity).apply {
                setImageScaleType(ImageView.ScaleType.FIT_CENTER)
                background = Ui.rounded(activity, Ui.TRACK, 12, 0)
                clipToOutline = true
            }
            // As tall as the picture wants at the card's width, between the two limits.
            val metrics = activity.resources.displayMetrics
            val wide = metrics.widthPixels / metrics.density - 68
            val ratio = content.aspectRatio.takeIf { it > 0.1f } ?: 1.91f
            val height = (wide / ratio).toInt().coerceIn(MEDIA_MIN, MEDIA_MAX)
            card.addView(media, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.px(activity, height)))
            view.mediaView = media
            media.mediaContent = content
        }

        ad.body?.takeIf { it.isNotBlank() }?.let { line ->
            val body = Ui.text(activity, line, 13.5f, Ui.MUTED, lines = 2)
            view.bodyView = body
            card.addView(body)
        }

        ad.callToAction?.takeIf { it.isNotBlank() }?.let { label ->
            // No tap listener of its own: the SDK takes the taps.
            val button = Ui.text(activity, label, 15f, 0xFFFFFFFF.toInt(), bold = true, lines = 1).apply {
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.btn_outline)
                minHeight = Ui.px(activity, 48)
                setPadding(Ui.px(activity, 12), Ui.px(activity, 8), Ui.px(activity, 12), Ui.px(activity, 10))
            }
            view.callToActionView = button
            card.addView(button, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        view.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.setNativeAd(ad)
        return view
    }
}
