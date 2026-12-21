package com.islandx

import android.app.PendingIntent
import android.graphics.Bitmap
import androidx.compose.runtime.*

/** Short-lived alerts: the island "peeks" then collapses. */
sealed class IslandEvent {
    data class Notif(val app: String, val title: String, val text: String, val pkg: String,
                     val intent: PendingIntent?, val avatar: Bitmap? = null, val picture: Bitmap? = null,
                     val appIcon: Bitmap? = null, val actions: List<Pair<String, PendingIntent>> = emptyList(),
                     val id: Long = System.nanoTime(), val time: Long = System.currentTimeMillis()) : IslandEvent()
    data class Call(val who: String, val intent: PendingIntent?,
                    val actions: List<Pair<String, PendingIntent>> = emptyList(),
                    val answer: (() -> Unit)? = null, val decline: (() -> Unit)? = null,
                    val avatar: Bitmap? = null, val id: Long = System.nanoTime()) : IslandEvent()
    data class Charging(val level: Int, val plugged: Boolean, val watts: Float = 0f, val id: Long = System.nanoTime()) : IslandEvent()
    data class Bluetooth(val name: String, val connected: Boolean, val battery: Int = -1, val id: Long = System.nanoTime()) : IslandEvent()
    data class Ring(val mode: Int, val id: Long = System.nanoTime()) : IslandEvent()
    data class Airplane(val on: Boolean, val id: Long = System.nanoTime()) : IslandEvent()
    data class Clip(val text: String, val id: Long = System.nanoTime()) : IslandEvent()
}

data class MediaInfo(
    val title: String, val artist: String, val playing: Boolean, val art: Bitmap?,
    val position: Long, val duration: Long, val stamp: Long,
    val next: (() -> Unit)?, val prev: (() -> Unit)?, val toggle: (() -> Unit)?
)
data class ProgressInfo(val key: String, val app: String, val title: String, val value: Int, val max: Int, val indeterminate: Boolean,
                        val text: String = "", val icon: Bitmap? = null)
data class ChargeInfo(val level: Int, val plugged: Boolean, val full: Boolean, val watts: Float = 0f, val minLeft: Int = -1)
data class Weather(val temp: Int, val code: Int)
data class TimerInfo(val totalSec: Int, val startedAt: Long)

/** Shared state between producers (listeners / monitors) and the overlay UI. */
object IslandBus {
    var event by mutableStateOf<IslandEvent?>(null)
    var media by mutableStateOf<MediaInfo?>(null)
    var timer by mutableStateOf<TimerInfo?>(null)
    var progress by mutableStateOf<ProgressInfo?>(null)
    var charge by mutableStateOf<ChargeInfo?>(null)
    var torch by mutableStateOf(false)
    var rec by mutableStateOf(false)
    var recApi by mutableStateOf(false)
    var inCall by mutableStateOf<Long?>(null)
    var locked by mutableStateOf(false)
    var alarmAt by mutableStateOf<Long?>(null)
    var ramPct by mutableIntStateOf(0)
    var down by mutableLongStateOf(0L)
    var up by mutableLongStateOf(0L)
    var steps by mutableIntStateOf(0)
    var weather by mutableStateOf<Weather?>(null)
    var fps by mutableIntStateOf(0)

    /** Notification history (newest first). Tap the island to browse it; kept in memory until cleared or the app restarts. */
    val history = mutableStateListOf<IslandEvent.Notif>()
    private const val HISTORY_MAX = 25

    fun addHistory(n: IslandEvent.Notif) {
        if (n.pkg.isBlank()) return                       // internal alerts (e.g. "Timer finished") are not notifications
        history.removeAll { it.pkg == n.pkg && it.title == n.title && it.text == n.text }   // re-posted duplicate
        history.add(0, n.copy(picture = null))           // photos are big: the history keeps text + avatar only
        while (history.size > HISTORY_MAX) history.removeAt(history.lastIndex)
    }

    fun post(e0: IslandEvent, force: Boolean = false) {
        var e = e0
        if (e is IslandEvent.Call) {
            val cur = event
            if (cur is IslandEvent.Call) {   // merge the notification (name, avatar) with the phone-state event (answer / decline)
                e = e.copy(
                    who = if (e.who == "Incoming call") cur.who else e.who,
                    answer = e.answer ?: cur.answer, decline = e.decline ?: cur.decline,
                    avatar = e.avatar ?: cur.avatar)
            }
        }
        val act = when (e) {
            is IslandEvent.Notif -> Act.Notifs
            is IslandEvent.Call -> Act.Calls
            is IslandEvent.Charging -> Act.ChargeAlert
            is IslandEvent.Bluetooth -> Act.Bluetooth
            is IslandEvent.Ring -> Act.Ring
            is IslandEvent.Airplane -> Act.Airplane
            is IslandEvent.Clip -> Act.Clipboard
        }
        if (e is IslandEvent.Notif && Prefs.notifHistory && (force || Prefs.isOn(act))) addHistory(e)
        if (force || Prefs.isOn(act)) event = e
    }
}
