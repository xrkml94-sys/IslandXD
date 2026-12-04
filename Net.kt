package com.islandx

import android.os.Handler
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

/** Checks the latest GitHub release of owner/name. */
object Updater {
    var status by mutableStateOf("")
    var url by mutableStateOf("")
    private val main = Handler(Looper.getMainLooper())

    fun check() {
        val repo = Prefs.repo.trim()
        if (!repo.contains("/")) { status = "Enter the repo as owner/name"; return }
        status = "Checking…"; url = ""
        Thread {
            var msg: String
            var link = ""
            try {
                val c = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.setRequestProperty("User-Agent", "IslandX")
                c.connectTimeout = 8000; c.readTimeout = 8000
                when (c.responseCode) {
                    200 -> {
                        val j = JSONObject(c.inputStream.bufferedReader().readText())
                        msg = "Latest release: " + j.optString("tag_name", "?")
                        link = j.optString("html_url", "")
                    }
                    404 -> msg = "No public release found (private repo, or no release yet)"
                    else -> msg = "GitHub returned " + c.responseCode
                }
            } catch (e: Exception) {
                msg = "No connection"
            }
            main.post { status = msg; url = link }
        }.start()
    }
}
