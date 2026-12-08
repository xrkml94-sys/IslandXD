package com.islandx

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Gaming mode: the island shrinks to a tiny droplet. Tap it to see battery temperature, battery level, CPU and FPS.
 * Toggle: press Volume Up twice quickly.
 */
object GameMode {
    var active by mutableStateOf(false)
    var temp by mutableFloatStateOf(0f)          // battery temperature, °C
    var battery by mutableIntStateOf(0)          // %
    var charging by mutableStateOf(false)
    var cpu by mutableIntStateOf(-1)             // % (estimate), -1 = not readable on this phone
    var fps by mutableIntStateOf(0)              // frame rate measured by the island window

    private const val WINDOW_MS = 500L
    private var lastUp = 0L

    fun toggle() { active = !active }

    /** Called for every volume-up press (accessibility key event or volume broadcast). */
    fun onVolumeUp() {
        val now = SystemClock.elapsedRealtime()
        if (lastUp != 0L && now - lastUp <= WINDOW_MS) { lastUp = 0L; toggle() } else lastUp = now
    }

    /** Hardware key from the accessibility service. Never consumed, so the volume still changes normally. */
    fun onKey(e: KeyEvent) {
        if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) onVolumeUp()
    }

    // ------------------------------------------------------------ sampling (only while gaming mode is on)

    /** Runs until cancelled. Samples quickly while the stats card is open, slowly (just for the droplet colour) otherwise. */
    suspend fun sampler(ctx: Context, cardOpen: () -> Boolean) {
        prevTotal = 0L; prevIdle = 0L
        var lastBat = 0L
        var lastCpu = 0L
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val open = cardOpen()
            if (lastBat == 0L || now - lastBat >= (if (open) 1000L else 5000L)) { readBattery(ctx); lastBat = now }
            if (open && now - lastCpu >= 1000L) {
                cpu = withContext(Dispatchers.IO) { readCpu() } ?: -1
                lastCpu = now
            }
            delay(250)
        }
    }

    private fun readBattery(ctx: Context) {
        runCatching {
            val i: Intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
            temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            if (lvl >= 0) battery = lvl * 100 / scale
            charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        }
    }

    private var prevTotal = 0L
    private var prevIdle = 0L

    /** Real load from /proc/stat when the phone allows it (old Android / some ROMs), otherwise an estimate from clock speeds. */
    private fun readCpu(): Int? = fromProcStat() ?: fromFrequency()

    private fun fromProcStat(): Int? = try {
        val line = File("/proc/stat").bufferedReader().use { it.readLine() }
        val p = line?.trim()?.split(Regex("\\s+"))
        if (p == null || p.size < 8 || p[0] != "cpu") null
        else {
            val v = p.drop(1).take(8).map { it.toLongOrNull() ?: 0L }
            val idle = v[3] + v[4]
            val total = v.sum()
            val dT = total - prevTotal
            val dI = idle - prevIdle
            val first = prevTotal == 0L
            prevTotal = total; prevIdle = idle
            if (first || dT <= 0) null else ((dT - dI) * 100 / dT).toInt().coerceIn(0, 100)
        }
    } catch (e: Throwable) { null }

    private fun readLong(path: String): Long? = try {
        File(path).bufferedReader().use { it.readLine() }?.trim()?.toLongOrNull()
    } catch (e: Throwable) { null }

    private fun fromFrequency(): Int? {
        var cur = 0L; var max = 0L; var n = 0
        for (i in 0 until Runtime.getRuntime().availableProcessors()) {
            val b = "/sys/devices/system/cpu/cpu$i/cpufreq/"
            val c = readLong(b + "scaling_cur_freq") ?: continue
            val m = readLong(b + "cpuinfo_max_freq") ?: readLong(b + "scaling_max_freq") ?: continue
            if (m > 0) { cur += c; max += m; n++ }
        }
        return if (n > 0 && max > 0) (cur * 100 / max).toInt().coerceIn(0, 100) else null
    }
}

/** Counts frames per second via Choreographer and writes the result to GameMode.fps. Must start/stop on the main thread. */
object FpsMeter : Choreographer.FrameCallback {
    private var frames = 0
    private var startNs = 0L
    private var running = false

    fun start() {
        if (running) return
        running = true; frames = 0; startNs = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        GameMode.fps = 0
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (startNs == 0L) startNs = frameTimeNanos
        frames++
        val dt = frameTimeNanos - startNs
        if (dt >= 1_000_000_000L) {
            GameMode.fps = (frames * 1_000_000_000L / dt).toInt()
            frames = 0; startNs = frameTimeNanos
        }
        Choreographer.getInstance().postFrameCallback(this)
    }
}
