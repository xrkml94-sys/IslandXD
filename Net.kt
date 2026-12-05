package com.islandx

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LyricLine(val ms: Long, val text: String)

/** Synced lyrics from LRCLIB (needs internet). */
object Lyrics {
    var lines by mutableStateOf<List<LyricLine>>(emptyList())
    private var key = ""
    private val main = Handler(Looper.getMainLooper())
    private val re = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?](.*)")

    fun load(title: String, artist: String) {
        val k = "$title|$artist"
        if (k == key) return
        key = k; lines = emptyList()
        Thread {
            var parsed: List<LyricLine> = emptyList()
            runCatching {
                val q = "https://lrclib.net/api/get?track_name=" + URLEncoder.encode(title, "UTF-8") +
                    "&artist_name=" + URLEncoder.encode(artist, "UTF-8")
                val c = URL(q).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("User-Agent", "IslandX/1.0")
                if (c.responseCode == 200) {
                    val lrc = JSONObject(c.inputStream.bufferedReader().readText()).optString("syncedLyrics", "")
                    parsed = parse(lrc)
                }
            }
            main.post { if (key == k) lines = parsed }
        }.start()
    }

    private fun parse(s: String): List<LyricLine> = s.lines().mapNotNull { line ->
        val m = re.find(line) ?: return@mapNotNull null
        val text = m.groupValues[4].trim()
        if (text.isEmpty()) return@mapNotNull null
        val f = m.groupValues[3]
        val frac = if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong()
        LyricLine(m.groupValues[1].toLong() * 60000 + m.groupValues[2].toLong() * 1000 + frac, text)
    }.sortedBy { it.ms }

    fun current(posMs: Long): String {
        var cur = ""
        for (x in lines) { if (x.ms <= posMs) cur = x.text else break }
        return cur
    }
}

/** Checks the latest GitHub release of owner/name, downloads its .apk and opens the installer. */
object Updater {
    var status by mutableStateOf("")
    var url by mutableStateOf("")
    var latest by mutableStateOf("")
    var available by mutableStateOf(false)
    var busy by mutableStateOf(false)
    private var assetApi = ""
    private var assetUrl = ""
    private val main = Handler(Looper.getMainLooper())

    /** GET with manual redirects; the token is only sent to the original host (never to the file CDN). */
    private fun open(u: String, auth: Boolean, accept: String?): HttpURLConnection {
        var cur = URL(u)
        var withAuth = auth
        for (i in 0 until 6) {
            val c = cur.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 10000; c.readTimeout = 20000
            c.setRequestProperty("User-Agent", "IslandXD")
            if (accept != null) c.setRequestProperty("Accept", accept)
            val tok = Prefs.token.trim()
            if (withAuth && tok.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $tok")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: return c
                val next = URL(cur, loc)
                if (next.host != cur.host) withAuth = false
                c.disconnect(); cur = next
            } else return c
        }
        throw IOException("Too many redirects")
    }

    fun installedName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"

    fun check(ctx: Context) {
        val repo = Prefs.repo.trim()
        if (!Regex("[\\w.-]+/[\\w.-]+").matches(repo)) { status = "Enter the repo as owner/name, e.g. xrkml94-sys/IslandXD"; return }
        if (busy) return
        busy = true; status = "Checking…"; url = ""; available = false
        val installed = installedName(ctx)
        Thread {
            var msg: String
            var tag = ""
            var link = ""
            var aApi = ""
            var aUrl = ""
            try {
                val c = open("https://api.github.com/repos/$repo/releases/latest", true, "application/vnd.github+json")
                when (c.responseCode) {
                    200 -> {
                        val j = JSONObject(c.inputStream.bufferedReader().readText())
                        tag = j.optString("tag_name")
                        link = j.optString("html_url")
                        val assets = j.optJSONArray("assets")
                        if (assets != null) for (i in 0 until assets.length()) {
                            val a = assets.getJSONObject(i)
                            if (a.optString("name").endsWith(".apk")) { aApi = a.optString("url"); aUrl = a.optString("browser_download_url"); break }
                        }
                        msg = if (aApi.isEmpty()) "Release $tag has no APK yet (the build may still be running)"
                        else if (tag.removePrefix("v") == installed.removePrefix("v")) "You are up to date ($installed)"
                        else "Update available: $tag (installed $installed)"
                    }
                    404 -> msg = "Not found. Private repo? Add a token below. Or there is no release yet."
                    401, 403 -> msg = "GitHub refused (wrong token or rate limit)"
                    else -> msg = "GitHub returned " + c.responseCode
                }
            } catch (e: Exception) {
                msg = "No connection"
            }
            val isNew = aApi.isNotEmpty() && tag.removePrefix("v") != installed.removePrefix("v")
            main.post {
                busy = false; status = msg; url = link; latest = tag
                assetApi = aApi; assetUrl = aUrl; available = isNew
            }
        }.start()
    }

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        if (busy) return
        if (!app.packageManager.canRequestPackageInstalls()) {
            status = "Allow \"Install unknown apps\" for IslandXD, then tap again"
            app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        busy = true; status = "Downloading…"
        Thread {
            var err: String? = null
            val dir = File(app.cacheDir, "update")
            dir.mkdirs()
            val f = File(dir, "IslandXD.apk")
            try {
                val useApi = Prefs.token.isNotBlank() && assetApi.isNotEmpty()
                val c = if (useApi) open(assetApi, true, "application/octet-stream") else open(assetUrl.ifEmpty { assetApi }, false, null)
                if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
                val total = c.contentLengthLong
                c.inputStream.use { ins ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(32768)
                        var done = 0L
                        var lastP = -1
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val p = (done * 100 / total).toInt()
                                if (p != lastP) { lastP = p; main.post { status = "Downloading $p%" } }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: "download failed"
            }
            main.post {
                busy = false
                if (err != null) status = "Failed: $err"
                else { status = "Opening the installer…"; launchInstaller(app, f) }
            }
        }.start()
    }

    private fun launchInstaller(ctx: Context, f: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { status = "Can't open the installer: " + it.message }
    }
}
