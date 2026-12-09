package net.brawlzone.bubble

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Film mode (2026-12-09), test build only: the site's answers come from a
 * file of made-up players instead of the network, so the app can be filmed on
 * an emulator without a real player's tag or data (the footage run on the
 * app-footage branch pushes the file). Without the file nothing changes.
 * While it is on, posts (reactions, pushes, invites) go nowhere. Release
 * builds never read it: BUILD_TYPE is a constant, so R8 drops the lot.
 *
 * `files/film.json` in the app's own storage (the run puts it there as root):
 *   {"routes": [{"path": "/api/bubble/me", "q": {"tag": "X"}, "body": {...}}]}
 * The first route whose path matches and whose `q` the request's query
 * contains answers, with `body` (JSON or text) or `bytes` (base64, a picture).
 * Everything else (pictures, public data) still comes from the site.
 */
internal object Film {
    @Volatile private var routes: JSONArray? = null

    fun init(context: Context) {
        if (BuildConfig.BUILD_TYPE != "qa" || routes != null) return
        val file = File(context.filesDir, "film.json")
        if (!file.exists()) return
        routes = runCatching { JSONObject(file.readText()).optJSONArray("routes") }.getOrNull()
    }

    val on: Boolean get() = routes != null

    fun answer(url: String): ByteArray? {
        val list = routes ?: return null
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        if (uri.host != "brawlzone.net") return null
        val path = uri.path ?: return null
        for (i in 0 until list.length()) {
            val route = list.optJSONObject(i) ?: continue
            if (route.optString("path") != path) continue
            val q = route.optJSONObject("q")
            if (q != null && q.keys().asSequence().any { uri.getQueryParameter(it) != q.optString(it) }) continue
            route.optString("bytes").takeIf { it.isNotEmpty() }?.let { return Base64.decode(it, Base64.DEFAULT) }
            val body = route.opt("body") ?: continue
            return body.toString().toByteArray()
        }
        return null
    }
}
