package com.chargeguard

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

val Bg = Color(0xFF0A0A0B); val Charcoal = Color(0xFF17181A); val CardC = Color(0xFF1F2023); val Muted = Color(0xFF8A8D93)
const val NA = "Not available"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "sample", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SampleWorker>(15, TimeUnit.MINUTES).build())
        setContent { App() }
    }
}

/** Reads real battery data every [ms] while the screen is visible, and records charging sessions. */
fun batteryFlow(c: Context, ms: Long): Flow<Reading?> = flow<Reading?> {
    while (true) {
        val r = readBattery(c)
        History.sample(c, r)
        emit(r)
        delay(ms)
    }
}.flowOn(Dispatchers.IO)

fun dur(ms: Long): String { val m = ms / 60000; return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }
fun tempStr(t: Float?, f: Boolean) = if (t == null) NA else if (f) "%.1f °F".format(t * 9 / 5 + 32) else "%.1f °C".format(t)
fun powerStr(w: Float?, mw: Boolean) = if (w == null) NA else if (mw) "%.0f mW".format(w * 1000) else "%.1f W".format(w)

@Composable
fun CGTheme(accent: Color, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = androidx.compose.material3.darkColorScheme(
        primary = accent, background = Bg, surface = Charcoal,
        onBackground = Color(0xFFEDEDED), onSurface = Color(0xFFEDEDED)),
    content = content)

@Composable
fun App() {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val s by remember { ctx.settingsFlow() }.collectAsStateWithLifecycle(Settings())
    val r by remember(s.refreshSec) { batteryFlow(ctx, s.refreshSec * 1000L) }.collectAsStateWithLifecycle(null)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showCharge by rememberSaveable { mutableStateOf(false) }
    var sessions by remember { mutableStateOf(emptyList<Session>()) }
    val edit: ((MutablePreferences) -> Unit) -> Unit = { b -> scope.launch { ctx.ds.edit { b(it) } } }
    val accent = Color(s.accent)
    // Recomputed on every battery refresh, so it is current after returning from the system settings screens.
    val overlayOk = android.provider.Settings.canDrawOverlays(ctx)
    val fsiOk = Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    LaunchedEffect(r?.time, tab) { if (tab == 1) sessions = withContext(Dispatchers.IO) { History.load(ctx) } }
    LaunchedEffect(r?.charging) { if (s.autoCharge && r?.charging == true) showCharge = true }
    LaunchedEffect(s.bgService) { if (s.bgService) setService(ctx, true) }

    CGTheme(accent) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
                        when (tab) {
                            0 -> Dashboard(r, s) { showCharge = true }
                            1 -> HistoryScreen(sessions, s)
                            else -> SettingsScreen(s, edit, overlayOk, fsiOk) {
                                scope.launch { withContext(Dispatchers.IO) { History.clear(ctx) }; sessions = emptyList() }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().background(Charcoal)) {
                    listOf("Dashboard", "History", "Settings").forEachIndexed { i, t ->
                        TextButton(onClick = { tab = i }, modifier = Modifier.weight(1f)) {
                            Text(t, color = if (tab == i) accent else Muted,
                                fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
            if (showCharge) ChargeScreen(r, s, forceAwake = true) { showCharge = false }
        }
    }
}

@Composable
fun Logo(dia: Dp, accent: Color) {
    Canvas(Modifier.size(dia)) {
        val w = this.size.width; val h = this.size.height
        val shield = Path().apply {
            moveTo(w * .5f, 0f); lineTo(w * .92f, h * .14f); lineTo(w * .92f, h * .5f)
            cubicTo(w * .92f, h * .76f, w * .74f, h * .92f, w * .5f, h)
            cubicTo(w * .26f, h * .92f, w * .08f, h * .76f, w * .08f, h * .5f)
            lineTo(w * .08f, h * .14f); close()
        }
        drawPath(shield, accent.copy(alpha = .25f), style = Stroke(w * .14f))
        drawPath(shield, accent, style = Stroke(w * .06f, join = StrokeJoin.Round))
        drawRoundRect(accent, Offset(w * .34f, h * .3f), Size(w * .32f, h * .44f), CornerRadius(w * .04f), style = Stroke(w * .05f))
        drawRect(accent, Offset(w * .44f, h * .24f), Size(w * .12f, h * .06f))
        drawRect(accent, Offset(w * .39f, h * .5f), Size(w * .22f, h * .19f))
    }
}

@Composable
fun BatteryRing(pct: Int, charging: Boolean, accent: Color, anim: Boolean, sign: Boolean, dia: Dp) {
    val p by animateFloatAsState(pct / 100f, tween(900), label = "p")
    val pulse = if (charging && anim)
        rememberInfiniteTransition(label = "t").animateFloat(.2f, .55f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "g").value
    else .2f
    Box(Modifier.size(dia), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = dia.toPx() * 0.07f; val inset = sw * 1.5f
            val tl = Offset(inset, inset); val sz = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
            drawArc(color = Color(0xFF26272B), startAngle = 135f, sweepAngle = 270f, useCenter = false, topLeft = tl, size = sz, style = Stroke(sw, cap = StrokeCap.Round))
            drawArc(color = accent.copy(alpha = pulse), startAngle = 135f, sweepAngle = 270f * p, useCenter = false, topLeft = tl, size = sz, style = Stroke(sw * 2f, cap = StrokeCap.Round))
            drawArc(color = accent, startAngle = 135f, sweepAngle = 270f * p, useCenter = false, topLeft = tl, size = sz, style = Stroke(sw, cap = StrokeCap.Round))
        }
        Text("$pct" + if (sign) "%" else "", fontSize = (dia.value * 0.22f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Large vertical battery for the charging display. style: 0 pulsing glow, 1 flowing sweep, 2 no animation. */
@Composable
fun BigBattery(pct: Int, charging: Boolean, accent: Color, style: Int, animOn: Boolean, sign: Boolean, w: Dp) {
    val p by animateFloatAsState(pct / 100f, tween(900), label = "p")
    val live = charging && animOn && style != 2
    val phase = if (live)
        rememberInfiniteTransition(label = "ph").animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "f").value
    else 0f
    val pulse = if (live && style == 0)
        rememberInfiniteTransition(label = "pl").animateFloat(.15f, .55f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "g").value
    else .2f
    Box(Modifier.size(w, w * 1.7f), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val bw = this.size.width; val bh = this.size.height
            val term = bh * .05f
            val bodyW = bw * .86f; val left = (bw - bodyW) / 2f; val bodyH = bh - term
            val corner = CornerRadius(bw * .12f)
            val sw = 4.dp.toPx()
            drawRoundRect(color = accent.copy(alpha = pulse), topLeft = Offset(left, term), size = Size(bodyW, bodyH), cornerRadius = corner, style = Stroke(sw * 4))
            drawRoundRect(color = accent, topLeft = Offset(left, term), size = Size(bodyW, bodyH), cornerRadius = corner, style = Stroke(sw))
            drawRoundRect(color = accent, topLeft = Offset(bw * .38f, 0f), size = Size(bw * .24f, term * 1.4f), cornerRadius = CornerRadius(8f))
            val pad = 12.dp.toPx()
            val ix = left + pad; val iy = term + pad; val iw = bodyW - 2 * pad; val ih = bodyH - 2 * pad
            val fh = ih * p
            val top = iy + ih - fh
            drawRoundRect(color = accent.copy(alpha = .85f), topLeft = Offset(ix, top), size = Size(iw, fh), cornerRadius = CornerRadius(bw * .07f))
            if (live && style == 1 && fh > 0f) clipRect(ix, top, ix + iw, iy + ih) {
                val band = 28.dp.toPx()
                val y = iy + ih - (fh + band) * phase
                drawRect(color = Color.White.copy(alpha = .28f), topLeft = Offset(ix, y), size = Size(iw, band))
            }
        }
        Text("$pct" + if (sign) "%" else "", color = Color.White, fontSize = (w.value * 0.3f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Tile(label: String, value: String, m: Modifier) {
    Column(m.clip(RoundedCornerShape(14.dp)).background(CardC).padding(14.dp)) {
        Text(label, color = Muted, fontSize = 12.sp); Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Dashboard(r: Reading?, s: Settings, onCharge: () -> Unit) {
    val accent = Color(s.accent)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Logo(36.dp, accent); Spacer(Modifier.width(10.dp))
            Text("ChargeGuard", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        if (r == null) { Text("Reading battery…", color = Muted, modifier = Modifier.padding(40.dp)); return@Column }
        Spacer(Modifier.height(20.dp))
        BatteryRing(r.percent, r.charging, accent, s.chargeAnim, s.percentSign, 260.dp)
        Text(r.status, color = accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        val eta = when {
            r.charging -> "Time to full (estimate)" to (r.etaMs?.let { dur(it) } ?: NA)
            r.status == "Full" -> "Time to full" to "Fully charged"
            else -> "Time left (estimate)" to (r.remainMs?.let { dur(it) } ?: NA)
        }
        val tiles = listOf(
            "Temperature" to tempStr(r.tempC, s.fahrenheit),
            "Voltage" to (r.voltMv?.let { "$it mV" } ?: NA),
            "Current" to (r.currentMa?.let { "${abs(it)} mA" } ?: NA),
            "Charging power" to (if (r.charging) powerStr(r.powerW, s.milliwatts) else "Not charging"),
            "Health" to (r.health ?: NA),
            "Charging source" to (r.source ?: if (r.plugged) NA else "Not connected"),
            eta,
            "Charge cycles" to (r.cycles?.toString() ?: NA),
        )
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { Tile(it.first, it.second, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onCharge, colors = ButtonDefaults.buttonColors(containerColor = accent), modifier = Modifier.fillMaxWidth()) {
            Text("Open charging screen")
        }
    }
}

@Composable
fun HistoryScreen(list: List<Session>, s: Settings) {
    val f = remember { SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()) }
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Text("No charging sessions yet. Plug in your phone and ChargeGuard will record the session.", color = Muted, textAlign = TextAlign.Center)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Charging history", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        items(list.reversed()) { x ->
            val avg = if (x.pN > 0) (x.pSum / x.pN).toFloat() else null
            val mx = if (x.pN > 0) x.pMax else null
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardC).padding(14.dp)) {
                Text(f.format(Date(x.start)) + if (x.active) "  ·  In progress" else "", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text("${x.startPct}% → ${x.endPct}%   ·   ${dur(x.end - x.start)}", color = Muted)
                Text("Power: avg ${powerStr(avg, s.milliwatts)}, max ${powerStr(mx, s.milliwatts)}", color = Muted)
                Text("Temp: ${tempStr(x.startTemp, s.fahrenheit)} → ${tempStr(x.endTemp, s.fahrenheit)}, max ${tempStr(x.maxTemp, s.fahrenheit)}", color = Muted)
            }
        }
    }
}

@Composable
fun SwitchRow(l: String, v: Boolean, enabled: Boolean = true, on: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(l, Modifier.weight(1f), color = if (enabled) Color.Unspecified else Muted); Switch(v, on, enabled = enabled)
    }
}

@Composable
fun ChipRow(title: String, opts: List<String>, sel: Int, on: (Int) -> Unit) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(title, color = Muted, fontSize = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            opts.forEachIndexed { i, o -> FilterChip(selected = i == sel, onClick = { on(i) }, label = { Text(o) }) }
        }
    }
}

@Composable
fun Section(title: String) = Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(top = 22.dp, bottom = 4.dp))

@Composable
fun SettingsScreen(s: Settings, edit: ((MutablePreferences) -> Unit) -> Unit, overlayOk: Boolean, fsiOk: Boolean, onClear: () -> Unit) {
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val refresh = listOf(2, 5, 10, 30)
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun toggleService(v: Boolean) {
        edit { p -> p[K_SVC] = v; p[K_AD] = (p[K_AD] ?: false) && v }
        setService(ctx, v)
        if (v && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        ChipRow("Temperature unit", listOf("Celsius", "Fahrenheit"), if (s.fahrenheit) 1 else 0) { v -> edit { it[K_F] = v == 1 } }
        ChipRow("Charging power unit", listOf("Watts", "Milliwatts"), if (s.milliwatts) 1 else 0) { v -> edit { it[K_MW] = v == 1 } }
        SwitchRow("Show % sign on battery level", s.percentSign) { v -> edit { it[K_PS] = v } }
        ChipRow("Refresh every", refresh.map { "$it s" }, refresh.indexOf(s.refreshSec).coerceAtLeast(0)) { v -> edit { it[K_RF] = refresh[v] } }
        Text("Accent color", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(0xFFDC143CL, 0xFFFF3B3BL, 0xFFFF6A00L, 0xFF00E5FFL, 0xFF7C4DFFL, 0xFF2ECC71L).forEach { c ->
                Box(Modifier.size(36.dp).clip(CircleShape).background(Color(c))
                    .border(if (s.accent == c) 3.dp else 0.dp, Color.White, CircleShape)
                    .clickable { edit { it[K_AC] = c } })
            }
        }

        Section("Automatic charging display")
        SwitchRow("Run in background (needed for automatic display, notification and live widgets)", s.bgService) { toggleService(it) }
        SwitchRow("Show charging display when a charger is connected", s.autoDisplay, enabled = s.bgService) { v -> edit { it[K_AD] = v } }
        SwitchRow("Show over the lock screen (does not unlock the phone)", s.showOverLock) { v -> edit { it[K_SL] = v } }
        SwitchRow("Turn the screen on when charging starts", s.wakeScreen) { v -> edit { it[K_WK] = v } }
        SwitchRow("Keep the screen on while it is showing", s.keepAwake) { v -> edit { it[K_KA] = v } }
        Text("To open by itself, Android needs one of these:", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        Text("Display over other apps: " + if (overlayOk) "allowed" else "not allowed", color = Muted, fontSize = 13.sp)
        if (!overlayOk) OutlinedButton(onClick = {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { Text("Allow display over other apps") }
        Text("Full-screen notifications: " + if (fsiOk) "allowed" else "not allowed", color = Muted, fontSize = 13.sp)
        if (!fsiOk && Build.VERSION.SDK_INT >= 34) OutlinedButton(onClick = {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { Text("Allow full-screen notifications") }
        Text("With neither, you get a notification to tap instead. Some phones also need battery optimization turned off for ChargeGuard so the background service isn't stopped.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))

        Section("Charging screen")
        ChipRow("Background", listOf("Black", "Charcoal", "Crimson", "Grid"), s.chargeBg) { v -> edit { it[K_BG] = v } }
        ChipRow("Animation", listOf("Pulse glow", "Flow sweep", "Off"), s.animStyle) { v -> edit { it[K_AS] = v } }
        SwitchRow("Charging animation", s.chargeAnim) { v -> edit { it[K_CA] = v } }
        SwitchRow("Show temperature", s.showTemp) { v -> edit { it[K_ST] = v } }
        SwitchRow("Show voltage", s.showVolt) { v -> edit { it[K_SV] = v } }
        SwitchRow("Show current", s.showCurrent) { v -> edit { it[K_SC] = v } }
        SwitchRow("Show charging power", s.showPower) { v -> edit { it[K_SP] = v } }
        SwitchRow("Show time remaining", s.showEta) { v -> edit { it[K_SE] = v } }
        SwitchRow("Show charging source", s.showSource) { v -> edit { it[K_SO] = v } }
        SwitchRow("Also open it while ChargeGuard itself is open", s.autoCharge) { v -> edit { it[K_AU] = v } }

        Section("Notification")
        Text("The status notification is shown while background mode is on. Choose what it displays:", color = Muted, fontSize = 13.sp)
        SwitchRow("Temperature", s.notifTemp) { v -> edit { it[K_NT] = v } }
        SwitchRow("Voltage", s.notifVolt) { v -> edit { it[K_NV] = v } }
        SwitchRow("Charging power", s.notifPower) { v -> edit { it[K_NP] = v } }
        SwitchRow("Estimated time remaining", s.notifEta) { v -> edit { it[K_NE] = v } }

        Section("Widgets")
        Text("Touch and hold the home screen, choose Widgets, then ChargeGuard. You pick its readings and color when you add it; touch and hold the widget to change them later. Android doesn't allow widgets on the lock screen.", color = Muted, fontSize = 13.sp)

        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Clear charging history") }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Clear charging history?") },
        text = { Text("All recorded charging sessions will be deleted from this device.") },
        confirmButton = { TextButton(onClick = { onClear(); confirm = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}

@Composable
fun ChargeScreen(r: Reading?, s: Settings, forceAwake: Boolean = false, onClose: () -> Unit) {
    val view = LocalView.current
    val awake = s.keepAwake || forceAwake
    DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    BackHandler(onBack = onClose)
    val accent = Color(s.accent)
    val bg = when (s.chargeBg) { 1 -> Color(0xFF1B1C1F); 2 -> Color(0xFF2A0A10); else -> Color.Black }
    val gridMod = if (s.chargeBg == 3) Modifier.drawBehind {
        val step = 36.dp.toPx(); val c = accent.copy(alpha = .09f)
        var x = 0f; while (x < size.width) { drawLine(c, Offset(x, 0f), Offset(x, size.height)); x += step }
        var y = 0f; while (y < size.height) { drawLine(c, Offset(0f, y), Offset(size.width, y)); y += step }
    } else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().background(bg).then(gridMod).systemBarsPadding()) {
        val land = maxWidth > maxHeight
        val pairs = if (r == null) emptyList()
        else readingPairs(r, s, s.showTemp, s.showVolt, s.showCurrent, s.showPower, s.showEta, s.showSource)
        val battery: @Composable () -> Unit = {
            if (r == null) Text("Reading battery…", color = Muted) else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BigBattery(r.percent, r.charging, accent, s.animStyle, s.chargeAnim, s.percentSign, if (land) 110.dp else 170.dp)
                Spacer(Modifier.height(8.dp))
                Text(r.status, color = accent, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        val tiles: @Composable () -> Unit = {
            Column {
                pairs.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { Tile(it.first, it.second, Modifier.weight(1f)) }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        val close: @Composable () -> Unit = {
            Button(onClick = onClose, colors = ButtonDefaults.buttonColors(containerColor = accent)) { Text("Close") }
        }
        if (land) {
            Row(Modifier.fillMaxSize().padding(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(1f), Alignment.Center) { battery() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    tiles(); Spacer(Modifier.height(16.dp)); close()
                }
            }
        } else {
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 480.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    battery(); Spacer(Modifier.height(16.dp)); tiles(); Spacer(Modifier.height(16.dp)); close()
                }
            }
        }
    }
}
