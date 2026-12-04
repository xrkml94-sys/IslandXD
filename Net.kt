package com.islandx

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.provider.Settings
import java.io.File
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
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

/** Checks the latest GitHub release of owner/name, downloads its .apk and installs it in-app (PackageInstaller). */
object Updater {
    var status by mutableStateOf("")
    var url by mutableStateOf("")          // release page
    var apkUrl by mutableStateOf("")       // .apk asset of the latest release
    var tag by mutableStateOf("")
    var available by mutableStateOf(false)
    var progress by mutableStateOf(-1f)    // -1 = idle, 0..1 downloading, 2 = installing
    private val main = Handler(Looper.getMainLooper())

    private fun nums(v: String) = Regex("\\d+").findAll(v).map { it.value.toLongOrNull() ?: 0L }.toList()
    private fun newer(a: String, b: String): Boolean {
        val x = nums(a); val y = nums(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0L }; val q = y.getOrElse(i) { 0L }
            if (p != q) return p > q
        }
        return false
    }

    fun check(ctx: Context) {
        val repo = Prefs.repo.trim().removePrefix("https://github.com/").trim('/')
        if (!repo.contains("/")) { status = "Enter the repo as owner/name (e.g. xrkml94-sys/IslandXD)"; return }
        status = "Checking…"; url = ""; apkUrl = ""; available = false
        val installed = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"
        Thread {
            var msg: String
            var link = ""; var apk = ""; var t = ""; var avail = false
            try {
                val c = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.setRequestProperty("User-Agent", "IslandX")
                c.connectTimeout = 8000; c.readTimeout = 8000
                when (c.responseCode) {
                    200 -> {
                        val j = JSONObject(c.inputStream.bufferedReader().readText())
                        t = j.optString("tag_name", "?")
                        link = j.optString("html_url", "")
                        val assets = j.optJSONArray("assets")
                        if (assets != null) for (i in 0 until assets.length()) {
                            val a = assets.getJSONObject(i)
                            if (a.optString("name").endsWith(".apk", true)) { apk = a.optString("browser_download_url"); break }
                        }
                        avail = apk.isNotEmpty() && t != Prefs.installedTag && newer(t, installed)
                        msg = when {
                            apk.isEmpty() -> "Latest release $t has no .apk file attached"
                            avail -> "Update available: $t (installed $installed)"
                            else -> "You're up to date ($installed)"
                        }
                    }
                    404 -> msg = "No public release found (private repo, or no release yet)"
                    else -> msg = "GitHub returned " + c.responseCode
                }
            } catch (e: Exception) {
                msg = "No connection"
            }
            main.post { status = msg; url = link; apkUrl = apk; tag = t; available = avail }
        }.start()
    }

    /** Downloads the APK (with progress) then hands it to the system installer. */
    fun downloadAndInstall(ctx: Context) {
        val app = ctx.applicationContext
        if (apkUrl.isEmpty() || progress >= 0f) return
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            status = "Allow \"Install unknown apps\" for IslandX, then press Update again"
            app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val link = apkUrl; val newTag = tag
        progress = 0f; status = "Downloading $newTag…"
        Thread {
            var err: String? = null
            try {
                val f = File(app.cacheDir, "update.apk").also { it.delete() }
                val c = URL(link).openConnection() as HttpURLConnection
                c.setRequestProperty("User-Agent", "IslandX")
                c.connectTimeout = 15000; c.readTimeout = 20000
                if (c.responseCode != 200) error("HTTP " + c.responseCode)
                val total = c.contentLengthLong
                var done = 0L
                c.inputStream.use { ins -> f.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var last = 0L
                    while (true) {
                        val n = ins.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val now = System.currentTimeMillis()
                        if (total > 0 && now - last > 120) { last = now; main.post { progress = (done.toFloat() / total).coerceIn(0f, 1f) } }
                    }
                } }
                main.post { progress = 2f; status = "Installing $newTag…" }
                install(app, f)
                Prefs.installedTag = newTag; Prefs.save()
            } catch (e: Exception) {
                err = "Download failed: " + (e.message ?: e.javaClass.simpleName)
            }
            main.post { if (err != null) { status = err; progress = -1f } }
        }.start()
    }

    private fun install(ctx: Context, f: File) {
        val pi = ctx.packageManager.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        pi.openSession(id).use { s ->
            f.inputStream().use { ins -> s.openWrite("island.apk", 0, f.length()).use { out -> ins.copyTo(out); s.fsync(out) } }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pend = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java).setAction("com.islandx.INSTALL"), flags)
            s.commit(pend.intentSender)
        }
    }

    fun result(msg: String) { main.post { status = msg; progress = -1f } }
}

/** Receives the PackageInstaller result: shows the system "Install?" prompt, or reports a failure. */
class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val act = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                          else i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                act?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { c.startActivity(it) } }
                Updater.result("Confirm the install on the system prompt")
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.result("Updated")
            else -> Updater.result("Install failed: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown") +
                " (the APK must be signed with the same key as the installed app)")
        }
    }
}
