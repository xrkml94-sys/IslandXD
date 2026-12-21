package com.islandx

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import kotlin.reflect.KProperty

/** Every island activity / alert that can be toggled. alert = "System Alerts" group (not reorderable). */
enum class Act(val key: String, val title: String, val alert: Boolean, val defaultOn: Boolean) {
    Calls("calls", "Phone Calls", false, true),
    Media("media", "Media Player", false, true),
    Progress("progress", "Live Progress & Activities", false, true),
    ScreenRec("screenrec", "Screen Recording Indicator", false, true),
    Timers("timers", "Timers", false, true),
    Notifs("notifs", "Incoming Notifications", false, true),
    Flashlight("flashlight", "Flashlight Indicator", false, true),
    Charging("charging", "Persistent Charging", false, true),
    Alarms("alarms", "Upcoming Alarms", false, false),
    Fps("fps", "FPS Counter", false, false),
    Ram("ram", "RAM Usage", false, false),
    Steps("steps", "Step Counter", false, false),
    Weather("weather", "Weather & Temperature", false, true),
    Wifi("wifi", "Wi-Fi & Network Speed", false, false),
    Bluetooth("bt", "Bluetooth Connecting", true, true),
    ChargeAlert("chargealert", "Charging Indicator", true, true),
    Ring("ring", "Ring Modes", true, true),
    Airplane("airplane", "Airplane Mode", true, true),
    Clipboard("clipboard", "Clipboard", true, true),
    Lock("lock", "Lock Screen Indicator", true, true)
}

/** All settings. Observable by Compose, persisted in SharedPreferences. */
object Prefs {
    private lateinit var sp: android.content.SharedPreferences
    private var loaded = false
    private val store = mutableStateMapOf<String, Any>()

    class P<T : Any>(private val key: String, private val def: T) {
        @Suppress("UNCHECKED_CAST")
        operator fun getValue(r: Any?, p: KProperty<*>): T = (Prefs.store[key] as? T) ?: def
        operator fun setValue(r: Any?, p: KProperty<*>, v: T) { Prefs.store[key] = v }
    }

    var enabled by P("enabled", false)

    // ---- look
    var design by P("design", 0)            // 0 Material 3, 1 Droidbubble, 2 Glass
    var shape by P("shape", 1)              // element shape: see Shapes.names (media art / buttons)
    var islandStyle by P("islandStyle", 0)  // 0 Classic (floating pill), 1 Shelf (attached to the top edge)
    var font by P("font", 0)                // 0 Clean Sans, 1 Serif, 2 Mono, 3 Handwriting
    var color by P("color", 0xFF000000.toInt())
    var accent by P("accent", 0xFF7C4DFF.toInt())
    var bgAlpha by P("bgAlpha", 1f)
    var glow by P("glow", true)
    var outline by P("outline", false)
    var bubble by P("bubble", true)
    var liquid by P("liquid", true)
    var dual by P("dual", true)
    var notifHistory by P("notifHistory", true)       // keep a history of notifications, shown as a stack when the island is tapped
    var splitBubbles by P("splitBubbles", true)   // two activities on the idle island -> two separate bubbles
    var alwaysPill by P("alwaysPill", true)

    // ---- animation curves (bounce 0..1, snap = spring stiffness)
    var exBounce by P("exBounce", 0.25f)
    var exSnap by P("exSnap", 450f)
    var apBounce by P("apBounce", 0.2f)
    var apSnap by P("apSnap", 500f)
    var spBounce by P("spBounce", 0.15f)
    var spSnap by P("spSnap", 600f)
    var animSpeed by P("animSpeed", 1f)

    // ---- dimensions
    var width by P("width", 120f)
    var height by P("height", 34f)
    var topOffset by P("top", 8f)
    var corner by P("corner", 24f)
    var expW by P("expW", 340f)
    var expH by P("expH", 200f)

    // ---- behaviour
    var hideLock by P("hideLock", false)
    var showLandscape by P("showLandscape", true)
    var swipeSwap by P("swipeSwap", true)
    var haptics by P("haptics", true)
    var autoDismiss by P("autoDismiss", true)
    var maxLines by P("maxLines", 2f)
    var peekSec by P("peekSec", 4f)
    var expandSec by P("expandSec", 12f)
    var dismissOnPause by P("dismissOnPause", false)
    var city by P("city", "")
    var chargeLimit by P("chargeLimit", 0f)
    var repo by P("repo", "")
    var token by P("token", "")

    // ---- media player
    var ctrlAlign by P("ctrlAlign", 1)      // 0 left, 1 center, 2 right
    var layer by P("layer", "cover,slider,controls")
    var mediaArt by P("mediaArt", true)
    var mediaProgress by P("mediaProgress", true)
    var ambientWave by P("ambientWave", true)
    var wavyScrub by P("wavyScrub", true)
    var vinyl by P("vinyl", false)
    var karaoke by P("karaoke", true)
    var blurBg by P("blurBg", false)
    var fullCover by P("fullCover", true)
    var albumEq by P("albumEq", true)
    var artCorner by P("artCorner", 12f)
    var ctrlSize by P("ctrlSize", 1f)
    var lyricSize by P("lyricSize", 1f)

    // ---- internal
    var order by P("order", "")
    var stepBase by P("stepBase", 0)
    var stepDay by P("stepDay", "")
    var lat by P("lat", 999f)
    var lon by P("lon", 999f)

    fun load(c: Context) {
        if (loaded) return
        sp = c.applicationContext.getSharedPreferences("islandx3", 0)
        loaded = true
        sp.all.forEach { (k, v) -> if (v != null) store[k] = v }
    }

    fun save() {
        if (!loaded) return
        val e = sp.edit()
        for ((k, v) in store.toMap()) when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Float -> e.putFloat(k, v)
            is String -> e.putString(k, v)
        }
        e.apply()
    }

    fun isOn(a: Act): Boolean = (store["on_${a.key}"] as? Boolean) ?: a.defaultOn
    fun setOn(a: Act, v: Boolean) { store["on_${a.key}"] = v }

    fun ordered(): List<Act> {
        val byKey = Act.values().associateBy { it.key }
        val l = order.split(",").mapNotNull { byKey[it] }.filter { !it.alert }.distinct().toMutableList()
        Act.values().filter { !it.alert && it !in l }.forEach { l.add(it) }
        return l
    }

    fun move(from: Int, to: Int) {
        val l = ordered().toMutableList()
        if (from !in l.indices || to !in l.indices) return
        l.add(to, l.removeAt(from))
        order = l.joinToString(",") { it.key }
    }

    fun layerList(): List<String> {
        val all = listOf("slider", "cover", "controls")
        val l = layer.split(",").filter { it in all }.distinct().toMutableList()
        all.forEach { if (it !in l) l.add(it) }
        return l
    }

    fun moveLayer(i: Int, d: Int) {
        val l = layerList().toMutableList()
        val j = i + d
        if (i !in l.indices || j !in l.indices) return
        val t = l[i]; l[i] = l[j]; l[j] = t
        layer = l.joinToString(",")
    }

    fun resetCurves() {
        exBounce = 0.25f; exSnap = 450f; apBounce = 0.2f; apSnap = 500f; spBounce = 0.15f; spSnap = 600f; animSpeed = 1f
    }

    fun reset() {
        val keep = setOf("enabled", "stepBase", "stepDay", "lat", "lon", "city", "repo")
        store.keys.toList().filter { it !in keep }.forEach { store.remove(it) }
    }
}
