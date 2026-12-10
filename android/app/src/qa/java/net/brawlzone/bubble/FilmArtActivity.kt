package net.brawlzone.bubble

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Test build only, WIP branch: writes the app's drawn art (each ring's layers,
 * the themes, the streak looks) as large pictures with clear backgrounds to
 * files/art, with how each layer moves, for the app film.
 */
class FilmArtActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread {
            runCatching { export() }.onFailure { Log.e("FilmArt", "failed", it); File(filesDir, "art").mkdirs(); File(filesDir, "art/failed.txt").writeText(it.stackTraceToString()) }
            File(filesDir, "art/done.txt").writeText("ok")
            runOnUiThread { finish() }
        }.start()
    }

    private fun save(dir: File, name: String, b: Bitmap) = File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun export() {
        val dir = File(filesDir, "art").apply { deleteRecursively(); mkdirs() }
        val side = 1040
        val badge = (side / 1.48f).toInt()
        val band = badge * 0.12f
        val meta = JSONObject().put("side", side).put("badge", badge)
        val rings = JSONObject()
        for (ring in Rings.ALL) {
            val view = Rings.view(this, ring, band) as ViewGroup
            view.measure(View.MeasureSpec.makeMeasureSpec(side, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(side, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, side, side)
            val layers = RingArt.of(ring.id)
            val list = JSONArray()
            for (i in 0 until view.childCount) {
                val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                view.getChildAt(i).draw(Canvas(b))
                save(dir, "ring-${ring.id}-$i", b)
                b.recycle()
                list.put(JSONObject().put("turn", layers?.get(i)?.turn ?: 0L).put("breath", layers?.get(i)?.breath ?: 0L))
            }
            rings.put(ring.id, JSONObject().put("name", getString(ring.name)).put("layers", list).put("colors", JSONArray(ring.colors.map { String.format("#%06X", it and 0xFFFFFF) })))
        }
        meta.put("rings", rings)
        val themes = JSONArray()
        for (t in BubbleLook.THEMES) {
            val b = Bitmap.createBitmap(badge, badge, Bitmap.Config.ARGB_8888)
            BubbleLook.badge(this, t).apply { setBounds(0, 0, badge, badge); setStroke((badge * 0.045f).toInt(), t.edge) }.draw(Canvas(b))
            save(dir, "theme-${t.id}", b)
            themes.put(JSONObject().put("id", t.id).put("name", getString(t.label)))
        }
        meta.put("themes", themes)
        val moods = JSONObject()
        for (m in StreakAura.Mood.values()) {
            val b = 460
            val art = StreakAura(this, getSystemService(WINDOW_SERVICE) as WindowManager, 0).art(m, b)
            for ((k, v) in art) save(dir, "aura-${m.name.lowercase()}-$k", v)
            moods.put(m.name.lowercase(), JSONObject().put("badge", b).put("side", art.getValue("0").width))
        }
        meta.put("moods", moods)
        File(dir, "art.json").writeText(meta.toString())
    }
}
