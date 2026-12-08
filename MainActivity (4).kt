package com.islandx

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Dark purple Material You scheme used by the settings app (matches the video). */
private val IslandPurple = darkColorScheme(
    primary = Color(0xFFC9BDFF), onPrimary = Color(0xFF2A1F5C),
    primaryContainer = Color(0xFF4A4472), onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = Color(0xFFC9BDFF), secondaryContainer = Color(0xFF4A4472), onSecondaryContainer = Color(0xFFE6DEFF),
    tertiary = Color(0xFFF0B4DC),
    background = Color(0xFF12102A), onBackground = Color(0xFFE6E0F5),
    surface = Color(0xFF12102A), onSurface = Color(0xFFE6E0F5),
    surfaceVariant = Color(0xFF2B2650), onSurfaceVariant = Color(0xFFC4BCEE),
    outline = Color(0xFF8A82C2)
)

class MainActivity : ComponentActivity() {
    private var overlayOk by mutableStateOf(false)
    private var listenerOk by mutableStateOf(false)
    private var a11yOk by mutableStateOf(false)
    private var permsOk by mutableStateOf(false)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Prefs.load(this)
        setContent { MaterialTheme(IslandPurple) { Surface(Modifier.fillMaxSize(), color = IslandPurple.background) { App() } } }
    }

    override fun onResume() { super.onResume(); refresh(); ensureIsland() }

    /** Starts the fallback island when needed, or makes sure nothing is missing (also after an app update). */
    private fun ensureIsland() {
        if (!Prefs.enabled) return
        val i = Intent(this, IslandService::class.java)
        if (IslandAccessibilityService.connected) runCatching { stopService(i) }
        else if (android.provider.Settings.canDrawOverlays(this)) runCatching { startForegroundService(i) }
    }
    override fun onPause() { super.onPause(); Prefs.save() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh(); Monitors.instance?.refresh()
    }

    private fun wantedPerms(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 29) add("android.permission.ACTIVITY_RECOGNITION")
        if (Build.VERSION.SDK_INT >= 31) add("android.permission.BLUETOOTH_CONNECT")
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add("android.permission.READ_PHONE_STATE")
        add("android.permission.ANSWER_PHONE_CALLS")
    }

    private fun refresh() {
        overlayOk = android.provider.Settings.canDrawOverlays(this)
        listenerOk = android.provider.Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true
        a11yOk = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains(packageName) == true
        permsOk = wantedPerms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    // ------------------------------------------------------------------ UI

    @Composable private fun App() {
        var tab by remember { mutableIntStateOf(0) }
        var page by remember { mutableStateOf("main") }
        BackHandler(tab == 0 && page != "main") { page = "main" }
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    tab == 1 -> DevicePage()
                    tab == 2 -> UpdatesPage()
                    page == "dims" -> DimensionsPage { page = "main" }
                    page == "visuals" -> VisualsPage({ page = "main" }, { page = "media" })
                    page == "media" -> MediaPage { page = "visuals" }
                    page == "behaviour" -> BehaviourPage { page = "main" }
                    else -> Home { page = it }
                }
            }
            BottomPill(tab) { tab = it; page = "main" }
        }
    }

    @Composable private fun Home(go: (String) -> Unit) {
        val pending = listOf(!a11yOk, !listenerOk, !permsOk, !a11yOk && !overlayOk).count { it }
        Text("IslandXD", style = MaterialTheme.typography.headlineLarge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Required Setup", style = MaterialTheme.typography.titleLarge)
            Surface(shape = RoundedCornerShape(50), color = if (pending > 0) Color(0xFF4A2A2A) else Color(0xFF1F3A26)) {
                Text(if (pending > 0) "$pending Pending" else "All set ✓", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        if (!a11yOk) SetupRow("Status Bar Touch Override", "Draws the island above battery / Wi-Fi icons") {
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        if (!listenerOk) SetupRow("Notification access", "Needed for notifications, photos, calls, music") {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        if (!permsOk) SetupRow("Permissions", "Calls, Bluetooth, steps, location, notifications") {
            requestPermissions(wantedPerms().toTypedArray(), 7) }
        if (!a11yOk && !overlayOk) SetupRow("Overlay (fallback)", "Needed if you skip the first option") {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }

        Panel {
            Icon(Icons.Default.PowerSettingsNew, null); Spacer(Modifier.width(14.dp))
            Text("Enable Island", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(Prefs.enabled, { on ->
                if (on && !a11yOk && !overlayOk) {
                    Toast.makeText(this@MainActivity, "Grant Status Bar Touch Override (or Overlay) first", Toast.LENGTH_LONG).show()
                } else {
                    Prefs.enabled = on; Prefs.save()
                    if (on) ensureIsland() else runCatching { stopService(Intent(this@MainActivity, IslandService::class.java)) }
                }
            })
        }

        NavRow(Icons.Default.Straighten, "Island Dimensions") { go("dims") }
        NavRow(Icons.Default.Palette, "Visuals", "Design, font, effects, animation curves") { go("visuals") }
        NavRow(Icons.Default.MusicNote, "Media Player Customisation") { go("media") }
        NavRow(Icons.Default.Tune, "Behaviour") { go("behaviour") }

        SectionTitle("Island Activities")
        Prefs.ordered().forEach { a -> key(a.key) { ActRow(a, true) } }

        SectionTitle("System Alerts")
        Act.values().filter { it.alert }.forEach { a -> key(a.key) { ActRow(a, false) } }

        SectionTitle("Test")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ IslandBus.post(IslandEvent.Notif("IslandXD", "Test notification", "It works! Tap to open", packageName, null), true) }) { Text("Notification") }
            OutlinedButton({ IslandBus.post(IslandEvent.Notif("Photos", "Mia", "Sent a photo", packageName, null, null, demoPicture(), null), true) }) { Text("Photo") }
            OutlinedButton({ IslandBus.post(IslandEvent.Call("Mom", null, emptyList(), answer = {}, decline = {}), true) }) { Text("Call") }
            OutlinedButton({ IslandBus.post(IslandEvent.Charging(80, true), true) }) { Text("Charging") }
            OutlinedButton({ IslandBus.post(IslandEvent.Bluetooth("Headphones", true), true) }) { Text("Bluetooth") }
            OutlinedButton({ IslandBus.post(IslandEvent.Ring(1), true) }) { Text("Ring mode") }
            OutlinedButton({ IslandBus.post(IslandEvent.Airplane(true), true) }) { Text("Airplane") }
            OutlinedButton({ IslandBus.post(IslandEvent.Clip("Hello from IslandXD"), true) }) { Text("Clipboard") }
            OutlinedButton({ IslandBus.timer = TimerInfo(60, System.currentTimeMillis()) }) { Text("Timer 1m") }
        }
        Spacer(Modifier.height(16.dp))
    }

    private fun demoPicture(): Bitmap {
        val b = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, 480f, 270f, 0xFFFF7043.toInt(), 0xFF7C4DFF.toInt(), Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, 480f, 270f, p)
        return b
    }
}
