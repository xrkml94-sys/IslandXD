package com.islandx

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.KeyguardManager
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import kotlin.math.roundToInt

/** Watches the system (battery, torch, alarms, calls, RAM, network, steps, weather...) and feeds IslandBus. Runs while the island is on screen. */
class Monitors(private val ctx: Context) {
    companion object {
        @Volatile var instance: Monitors? = null
        fun toggleTorch() { instance?.flip() }
        fun endCall() { instance?.hang() }

        /** Looks a city up (Open-Meteo geocoding) and stores it for the weather activity. done() runs on the main thread. */
        fun searchCity(name: String, done: (String?) -> Unit) {
            val main = Handler(Looper.getMainLooper())
            Thread {
                var nm: String? = null
                var la = 999f
                var lo = 999f
                runCatching {
                    val u = URL("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(name, "UTF-8"))
                    val c = u.openConnection() as HttpURLConnection
                    c.connectTimeout = 8000; c.readTimeout = 8000
                    val arr = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("results")
                    if (arr != null && arr.length() > 0) {
                        val o = arr.getJSONObject(0)
                        nm = o.getString("name"); la = o.getDouble("latitude").toFloat(); lo = o.getDouble("longitude").toFloat()
                    }
                }
                val r = nm
                main.post {
                    if (r != null) { Prefs.city = r; Prefs.lat = la; Prefs.lon = lo; Prefs.save(); instance?.refresh() }
                    done(r)
                }
            }.start()
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val actm = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val kg = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val tel = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
    private var torchId: String? = null
    private var lastRx = -1L
    private var lastTx = -1L
    private var running = false
    private var limitAlerted = false
    private var recCb: Any? = null

    private fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    // ---------- torch ----------
    private val torchCb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torchId = cameraId; IslandBus.torch = enabled }
    }
    fun flip() { val id = torchId ?: return; runCatching { cm.setTorchMode(id, !IslandBus.torch) } }

    // ---------- calls ----------
    private fun answer() { runCatching { tel.acceptRingingCall() } }
    fun hang() { runCatching { tel.endCall() } }

    // ---------- broadcasts ----------
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    battery()
                    // wait a moment so the charging current has settled, then show the real charging speed
                    h.postDelayed({
                        battery()
                        val ch = IslandBus.charge
                        IslandBus.post(IslandEvent.Charging(ch?.level ?: 0, true, ch?.watts ?: 0f))
                    }, 1200)
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    battery()
                    IslandBus.post(IslandEvent.Charging(IslandBus.charge?.level ?: 0, false))
                }
                Intent.ACTION_BATTERY_CHANGED -> battery()
                AudioManager.RINGER_MODE_CHANGED_ACTION -> IslandBus.post(IslandEvent.Ring(audio.ringerMode))
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> IslandBus.post(IslandEvent.Airplane(i.getBooleanExtra("state", false)))
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                        i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    val name = runCatching { d?.name }.getOrNull() ?: "Bluetooth device"
                    val on = i.action == BluetoothDevice.ACTION_ACL_CONNECTED
                    IslandBus.post(IslandEvent.Bluetooth(name, on))
                    if (on) h.postDelayed({
                        // headset battery (hidden API; silently skipped when the phone does not allow it)
                        val b = runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(d) as Int }.getOrDefault(-1)
                        if (b in 0..100) IslandBus.post(IslandEvent.Bluetooth(name, true, b))
                    }, 1800)
                }
                AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> alarm()
                TelephonyManager.ACTION_PHONE_STATE_CHANGED -> when (i.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                    TelephonyManager.EXTRA_STATE_RINGING ->
                        IslandBus.post(IslandEvent.Call("Incoming call", null, emptyList(), answer = { answer() }, decline = { hang() }))
                    TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                        if (IslandBus.event is IslandEvent.Call) IslandBus.event = null
                        if (IslandBus.inCall == null) IslandBus.inCall = System.currentTimeMillis()
                    }
                    TelephonyManager.EXTRA_STATE_IDLE -> {
                        IslandBus.inCall = null
                        if (IslandBus.event is IslandEvent.Call) IslandBus.event = null
                    }
                }
            }
        }
    }

    private fun battery() {
        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
        val plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val full = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_FULL
        var w = 0f
        var mins = -1
        if (plugged) {
            val cur = kotlin.math.abs(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
            val mA = if (cur > 20000) cur / 1000f else cur.toFloat()      // most phones report microamps
            w = mA * (b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f) / 1000f
            val ms = if (Build.VERSION.SDK_INT >= 28) bm.computeChargeTimeRemaining() else -1L
            if (ms > 0) mins = (ms / 60000).toInt()
        }
        IslandBus.charge = ChargeInfo(lvl, plugged, full, w, mins)
        val limit = Prefs.chargeLimit.toInt()
        if (limit > 0 && plugged && lvl >= limit) {
            if (!limitAlerted) {
                limitAlerted = true
                IslandBus.post(IslandEvent.Notif("Battery", "Charge limit reached", "$lvl% - unplug to protect the battery", "", null), true)
            }
        } else limitAlerted = false
    }

    private fun alarm() { IslandBus.alarmAt = runCatching { am.nextAlarmClock?.triggerTime }.getOrNull() }

    // ---------- clipboard ----------
    private val clipL = ClipboardManager.OnPrimaryClipChangedListener {
        runCatching {
            val t = clip.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
            if (!t.isNullOrBlank()) IslandBus.post(IslandEvent.Clip(t.trim().take(80)))
        }
    }

    // ---------- steps ----------
    private val stepL = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val total = e.values[0].toInt()
            val day = LocalDate.now().toString()
            if (Prefs.stepDay != day || total < Prefs.stepBase) { Prefs.stepDay = day; Prefs.stepBase = total; Prefs.save() }
            IslandBus.steps = total - Prefs.stepBase
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }
    private fun startSteps() {
        if (!granted("android.permission.ACTIVITY_RECOGNITION")) return
        sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { sm.registerListener(stepL, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    // ---------- 1-second poll ----------
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            IslandBus.locked = runCatching { kg.isKeyguardLocked }.getOrDefault(false)
            if (IslandBus.charge?.plugged == true) battery()   // live charging speed
            if (Prefs.isOn(Act.Ram)) {
                val mi = ActivityManager.MemoryInfo(); actm.getMemoryInfo(mi)
                if (mi.totalMem > 0) IslandBus.ramPct = ((mi.totalMem - mi.availMem) * 100 / mi.totalMem).toInt()
            }
            if (Prefs.isOn(Act.Wifi)) {
                val r = TrafficStats.getTotalRxBytes(); val t = TrafficStats.getTotalTxBytes()
                if (lastRx >= 0 && r >= 0) { IslandBus.down = (r - lastRx).coerceAtLeast(0); IslandBus.up = (t - lastTx).coerceAtLeast(0) }
                lastRx = r; lastTx = t
            }
            if (Prefs.isOn(Act.Alarms)) alarm()
            h.postDelayed(this, 1000)
        }
    }

    // ---------- weather (Open-Meteo, no API key) ----------
    private val weatherTask = object : Runnable {
        override fun run() {
            if (!running) return
            if (Prefs.isOn(Act.Weather)) fetchWeather()
            h.removeCallbacks(this); h.postDelayed(this, 15 * 60 * 1000L)
        }
    }
    private fun fetchWeather() {
        var lat = Prefs.lat; var lon = Prefs.lon
        if (Prefs.city.isBlank() && granted("android.permission.ACCESS_COARSE_LOCATION")) runCatching {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val loc = lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
            if (loc != null) { lat = loc.latitude.toFloat(); lon = loc.longitude.toFloat(); Prefs.lat = lat; Prefs.lon = lon; Prefs.save() }
        }
        if (lat > 900f) return
        Thread {
            runCatching {
                val u = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code")
                val c = u.openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val j = JSONObject(c.inputStream.bufferedReader().readText()).getJSONObject("current")
                val t = j.getDouble("temperature_2m").roundToInt(); val code = j.getInt("weather_code")
                h.post { IslandBus.weather = Weather(t, code) }
            }
        }.start()
    }

    // ---------- lifecycle ----------
    fun start() {
        if (running) return
        running = true; instance = this
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED); addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED); addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(ctx, rx, f, ContextCompat.RECEIVER_EXPORTED)
        battery(); alarm()
        runCatching { cm.registerTorchCallback(torchCb, h) }
        runCatching { clip.addPrimaryClipChangedListener(clipL) }
        startSteps()
        startScreenRecordWatch()
        h.post(tick); h.post(weatherTask)
    }

    /** Android 15+: system tells us when our window is being screen-recorded (needs DETECT_SCREEN_RECORDING). */
    private fun startScreenRecordWatch() {
        if (Build.VERSION.SDK_INT < 35) return
        runCatching {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE)
            val cons = java.util.function.Consumer<Int> { st -> IslandBus.recApi = (st == 1) }
            recCb = cons
            wm.javaClass.getMethod("addScreenRecordingCallback", java.util.concurrent.Executor::class.java,
                java.util.function.Consumer::class.java).invoke(wm, ctx.mainExecutor, cons)
        }
    }

    private fun stopScreenRecordWatch() {
        val cons = recCb ?: return
        runCatching {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE)
            wm.javaClass.getMethod("removeScreenRecordingCallback", java.util.function.Consumer::class.java).invoke(wm, cons)
        }
        recCb = null
    }

    /** Call after the user grants a runtime permission. */
    fun refresh() { startSteps(); h.post(weatherTask) }

    fun stop() {
        running = false
        if (instance === this) instance = null
        stopScreenRecordWatch()
        runCatching { ctx.unregisterReceiver(rx) }
        runCatching { cm.unregisterTorchCallback(torchCb) }
        runCatching { clip.removePrimaryClipChangedListener(clipL) }
        runCatching { sm.unregisterListener(stepL) }
        h.removeCallbacksAndMessages(null)
    }
}
