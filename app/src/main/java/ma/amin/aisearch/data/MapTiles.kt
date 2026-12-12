package ma.amin.aisearch.data

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The map's only door to the internet, ported from Meter Proof's WebTileCache: a disk cache of map tiles and styles.
 * Only the two map providers below are reachable, and only once the person has allowed it; a tile seen or downloaded
 * once stays available offline. Nothing about the meters is ever sent: the requests name map tiles only.
 */
object MapTiles {
  private const val MAX_BYTES = 900L * 1024 * 1024
  private const val KEEP_BYTES = 750L * 1024 * 1024
  private var writes = 0

  /** Set only by the on-device tests, to see what the page asked for and how it was answered. */
  @Volatile var trace: ((String) -> Unit)? = null

  private fun prefs(c: Context) = c.getSharedPreferences("map", Context.MODE_PRIVATE)

  /** Null until the person has answered. */
  fun allowed(c: Context): Boolean? = prefs(c).let { if (it.contains("online")) it.getBoolean("online", false) else null }

  fun setAllowed(c: Context, value: Boolean) {
    prefs(c).edit().putBoolean("online", value).apply()
  }

  private fun provider(host: String?) = host == "tiles.openfreemap.org" || host == "server.arcgisonline.com"

  private fun dir(c: Context) = File(c.applicationContext.filesDir, "webtiles").apply { mkdirs() }

  /** The street tiles sit under a weekly version folder; the cache ignores it so stored areas survive an update. */
  private fun cacheKey(url: String): String {
    val stable = url.replace(Regex("/planet/\\d{8}_\\d{6}_[a-z]+/"), "/planet/v/")
    return MessageDigest.getInstance("SHA-1").digest(stable.toByteArray()).joinToString("") { "%02x".format(it) }
  }

  private fun response(mime: String, data: ByteArray, code: Int = 200) = WebResourceResponse(
    mime, null, code, if (code == 200) "OK" else "Not Found",
    mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store"), ByteArrayInputStream(data),
  )

  private fun missing() = response("text/plain", ByteArray(0), 404)

  /** Answers every https request of the map page: from the cache, from a map provider, or not at all. */
  fun get(c: Context, request: WebResourceRequest): WebResourceResponse? {
    val uri = request.url
    if (uri.scheme != "https" && uri.scheme != "http") return null
    if (uri.scheme != "https" || !provider(uri.host) || request.method != "GET") return missing()
    val answer = runCatching { load(c, uri.toString()) }.getOrElse { missing() }
    trace?.invoke("${answer.statusCode} ${uri.path}")
    return answer
  }

  private fun load(c: Context, url: String): WebResourceResponse {
    val key = cacheKey(url)
    val data = File(dir(c), "$key.bin")
    val type = File(dir(c), "$key.mime")
    fun cached() = if (data.exists() && type.exists()) {
      data.setLastModified(System.currentTimeMillis())
      response(type.readText(), data.readBytes())
    } else {
      null
    }
    // The tile index (no file extension) changes weekly: ask the provider first, keep the copy for offline use.
    val index = url == "https://tiles.openfreemap.org/planet"
    if (!index) cached()?.let { return it }
    if (allowed(c) != true) return cached() ?: missing()
    return runCatching { fetch(c, url, data, type) }.getOrNull() ?: cached() ?: missing()
  }

  private fun fetch(c: Context, url: String, data: File, type: File): WebResourceResponse? {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
      connection.connectTimeout = 8000
      connection.readTimeout = 20000
      connection.setRequestProperty("User-Agent", "AminAiSearch/1.0 (Android; offline map cache)")
      if (connection.responseCode != 200) return null
      val mime = (connection.contentType ?: "application/octet-stream").substringBefore(';')
      val bytes = connection.inputStream.use { it.readBytes() }
      if (bytes.isNotEmpty() && bytes.size < 8 * 1024 * 1024) {
        val temp = File.createTempFile("tile", ".tmp", dir(c))
        temp.writeBytes(bytes)
        type.writeText(mime)
        if (!temp.renameTo(data)) temp.delete()
        synchronized(this) { if (++writes % 200 == 0) trim(dir(c)) }
      }
      return response(mime, bytes)
    } finally {
      connection.disconnect()
    }
  }

  fun sizeBytes(c: Context): Long = (dir(c).listFiles() ?: emptyArray()).sumOf { it.length() }

  fun clear(c: Context) {
    (dir(c).listFiles() ?: emptyArray()).forEach { it.delete() }
  }

  private fun trim(folder: File) {
    val files = folder.listFiles() ?: return
    var total = files.sumOf { it.length() }
    if (total <= MAX_BYTES) return
    for (f in files.sortedBy { it.lastModified() }) {
      if (total <= KEEP_BYTES) break
      total -= f.length()
      f.delete()
    }
  }
}
