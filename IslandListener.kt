package com.islandx

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.*
import java.util.concurrent.Executors

fun limitBitmap(b: Bitmap, max: Int): Bitmap {
    val m = maxOf(b.width, b.height)
    if (m <= max) return b
    val s = max.toFloat() / m
    return runCatching {
        val src = if (Build.VERSION.SDK_INT >= 26 && b.config == Bitmap.Config.HARDWARE)
            (b.copy(Bitmap.Config.ARGB_8888, false) ?: b) else b
        Bitmap.createScaledBitmap(src, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
    }.getOrDefault(b)
}

fun drawableToBitmap(d: Drawable, max: Int = 256): Bitmap {
    if (d is BitmapDrawable) { val b = d.bitmap; if (b != null) return limitBitmap(b, max) }
    val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else max
    val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else max
    val s = minOf(1f, max.toFloat() / maxOf(w, h))
    val bw = (w * s).toInt().coerceAtLeast(1)
    val bh = (h * s).toInt().coerceAtLeast(1)
    val out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    d.setBounds(0, 0, bw, bh)
    d.draw(Canvas(out))
    return out
}

class IslandListener : NotificationListenerService() {
    private var msm: MediaSessionManager? = null
    private var ctrl: MediaController? = null
    private var recKey: String? = null
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = push()
        override fun onPlaybackStateChanged(state: PlaybackState?) = push()
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { bind(it) }

    override fun onListenerConnected() {
        Prefs.load(this)
        msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val cn = ComponentName(this, IslandListener::class.java)
        runCatching {
            msm?.addOnActiveSessionsChangedListener(sessionsListener, cn)
            bind(msm?.getActiveSessions(cn))
        }
        runCatching { activeNotifications?.forEach { if (isRecorder(it)) { IslandBus.rec = true; recKey = it.key } } }
    }

    override fun onListenerDisconnected() {
        ctrl?.unregisterCallback(cb)
        IslandBus.media = null
    }

    private fun bind(list: List<MediaController>?) {
        ctrl?.unregisterCallback(cb)
        ctrl = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        ctrl?.registerCallback(cb)
        push()
    }

    private fun push() {
        val c = ctrl ?: run { IslandBus.media = null; return }
        val md = c.metadata ?: run { IslandBus.media = null; return }
        val st = c.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown"
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        if (Prefs.karaoke && title != "Unknown") Lyrics.load(title, artist)
        IslandBus.media = MediaInfo(
            title = title, artist = artist, playing = playing,
            art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART),
            position = st?.position ?: 0L,
            duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION),
            stamp = st?.lastPositionUpdateTime ?: 0L,
            next = { c.transportControls.skipToNext() },
            prev = { c.transportControls.skipToPrevious() },
            toggle = { if (playing) c.transportControls.pause() else c.transportControls.play() }
        )
    }

    private fun isRecorder(s: StatusBarNotification): Boolean {
        if (!s.isOngoing) return false
        val k = (s.packageName + " " + (s.notification.channelId ?: "")).lowercase()
        return k.contains("screenrecord") || k.contains("screen_record") || (k.contains("record") && k.contains("screen"))
    }

    // ---------- pictures ----------
    private fun avatar(n: Notification): Bitmap? = runCatching {
        n.getLargeIcon()?.loadDrawable(this)?.let { drawableToBitmap(it, 160) }
    }.getOrNull()

    private fun appIcon(pkg: String): Bitmap? = runCatching {
        drawableToBitmap(packageManager.getApplicationIcon(pkg), 96)
    }.getOrNull()

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** Buttons of the notification that don't need typing (Mark as read, Archive, Answer...). */
    private fun quickActions(n: Notification): List<Pair<String, PendingIntent>> =
        n.actions?.filter { it.remoteInputs == null && it.actionIntent != null && !it.title.isNullOrBlank() }
            ?.take(2)?.map { it.title.toString() to it.actionIntent } ?: emptyList()

    @Suppress("DEPRECATION")
    private fun picture(x: Bundle): Bitmap? = runCatching {
        var b: Bitmap? = null
        val raw = x.get("android.picture")
        if (raw is Bitmap) b = raw
        if (b == null) {
            val ic = x.get("android.pictureIcon")
            if (ic is Icon) b = ic.loadDrawable(this)?.let { drawableToBitmap(it, 640) }
        }
        if (b == null) b = messageImage(x)
        b?.let { limitBitmap(it, 640) }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun messageImage(x: Bundle): Bitmap? {
        val arr = x.getParcelableArray("android.messages") ?: return null
        val last = arr.lastOrNull() as? Bundle ?: return null
        val type = last.getString("type") ?: return null
        if (!type.startsWith("image")) return null
        val uri = last.getParcelable<Uri>("uri") ?: return null
        return contentResolver.openInputStream(uri)?.use { s ->
            val o = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeStream(s, null, o)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!Prefs.enabled || sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        val x = n.extras ?: return
        val title = x.getCharSequence("android.title")?.toString() ?: ""
        val text = x.getCharSequence("android.text")?.toString() ?: ""
        val big = x.getCharSequence("android.bigText")?.toString()
        val pkg = sbn.packageName

        if (isRecorder(sbn)) { IslandBus.rec = true; recKey = sbn.key; return }

        if (n.category == Notification.CATEGORY_CALL) {
            if (title.isEmpty()) return
            val acts = n.actions?.take(2)?.mapNotNull { a ->
                a.actionIntent?.let { (a.title?.toString() ?: "") to it }
            } ?: emptyList()
            io.execute {
                val av = avatar(n)
                ui.post { IslandBus.post(IslandEvent.Call(title, n.contentIntent, acts, avatar = av)) }
            }
            return
        }

        val max = x.getInt("android.progressMax", 0)
        val indet = x.getBoolean("android.progressIndeterminate", false)
        // live activities: downloads / uploads, and ongoing navigation (Maps, Waze...), ride or delivery trackers
        if (max > 0 || indet || n.category == Notification.CATEGORY_NAVIGATION) {
            if (Prefs.isOn(Act.Progress)) {
                val prog = x.getInt("android.progress", 0)
                io.execute {
                    val label = appLabel(pkg)
                    val icon = avatar(n) ?: appIcon(pkg)
                    ui.post { IslandBus.progress = ProgressInfo(sbn.key, label, title.ifBlank { label }, prog, max, indet, big?.takeIf { it.isNotBlank() } ?: text, icon) }
                }
            }
            return
        }

        if (title.isEmpty()) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || sbn.isOngoing ||
            n.category == Notification.CATEGORY_TRANSPORT || n.category == Notification.CATEGORY_PROGRESS) return

        io.execute {
            runCatching {
                val ev = IslandEvent.Notif(appLabel(pkg), title, big?.takeIf { it.isNotBlank() } ?: text, pkg,
                    n.contentIntent, avatar(n), picture(x), appIcon(pkg), quickActions(n))
                ui.post { IslandBus.post(ev) }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (IslandBus.progress?.key == sbn.key) IslandBus.progress = null
        if (sbn.key == recKey) { IslandBus.rec = false; recKey = null }
    }
}
