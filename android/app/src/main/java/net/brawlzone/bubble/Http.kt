package net.brawlzone.bubble

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The one place the site's address and the request shape live.
 *
 * Two callers now read from it, and a second copy of "which host, which user
 * agent, how long to wait" is a copy that will eventually disagree with the
 * first — which here would mean one of them quietly talking to a stale origin.
 *
 * Hand-rolled rather than adding an HTTP library. The app is 2.8 MB and this
 * is two GETs and a bitmap; OkHttp would be a larger addition than everything
 * it is used for.
 */
object Http {

    const val SITE = "https://brawlzone.net"

    /** A site path ("/fankit/icon/…", as some answers give pictures) made a full address; anything else as it is. */
    fun full(url: String): String = if (url.startsWith("/") && !url.startsWith("//")) SITE + url else url

    fun open(address: String, readTimeoutMs: Int = 10_000): InputStream {
        // 2.7: the upgrade plan sent its Fan Kit pictures as paths, and URL() cannot open a path, so they never drew.
        val url = full(address)
        // Test build, film mode only (Film.kt): made-up players, no network.
        Film.answer(url)?.let { return it.inputStream() }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = readTimeoutMs
            setRequestProperty("User-Agent", "BrawlZoneBubble")
        }.inputStream
    }

    fun text(url: String): String = open(url).use { it.readBytes().decodeToString() }

    /** A status and a body: what failed matters when a lookup fails (1.41). */
    data class Reply(val code: Int, val body: String?)

    /**
     * GET that tells "the server said no" (404 and friends, with the body)
     * from "could not ask" (no network, timeout: code -1). The account check
     * needs the difference: only a real 404 means the tag does not exist.
     */
    fun get(url: String): Reply = runCatching {
        Film.answer(url)?.let { return@runCatching Reply(200, it.decodeToString()) }
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "BrawlZoneBubble")
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        Reply(code, stream?.use { it.readBytes().decodeToString() })
    }.getOrElse { Reply(-1, null) }

    /** POST a JSON body (1.42, friend invites); the same status rules as get(). */
    fun postJson(url: String, json: String): Reply = runCatching {
        // Film mode: nothing made up reaches the site.
        if (Film.on) return@runCatching Reply(200, Film.answer(url)?.decodeToString() ?: "{}")
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("User-Agent", "BrawlZoneBubble")
            setRequestProperty("Content-Type", "application/json")
        }
        c.outputStream.use { it.write(json.toByteArray()) }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        Reply(code, stream?.use { it.readBytes().decodeToString() })
    }.getOrElse { Reply(-1, null) }

    /** A drawn share card can take several seconds on the server (1.40). */
    fun bytes(url: String): ByteArray = open(url, readTimeoutMs = 30_000).use { it.readBytes() }
}
