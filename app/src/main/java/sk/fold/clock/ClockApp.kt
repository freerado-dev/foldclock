package sk.fold.clock

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min
import kotlin.random.Random

private val NightRed = Color(0xFFB3261E)
private val Sk = Locale("sk", "SK")

data class Palette(val main: Color, val dim: Color, val accent: Color, val night: Boolean)
val LocalPalette = staticCompositionLocalOf { Palette(Color.White, Color.Gray, Color.Cyan, false) }
val LocalInDream = staticCompositionLocalOf { false }
val LocalSettings = staticCompositionLocalOf { Settings() }

@Composable
fun ClockApp(posture: Posture, inDream: Boolean, setBrightness: (Float) -> Unit) {
    val ctx = LocalContext.current
    var settings by remember { mutableStateOf(Settings.load(ctx)) }
    fun update(s: Settings) { settings = s; s.save(ctx) }

    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(1000L - System.currentTimeMillis() % 1000L)
        }
    }
    val night = when (settings.night) {
        NightMode.On -> true
        NightMode.Off -> false
        NightMode.Auto -> now.hour >= 22 || now.hour < 6
    }
    LaunchedEffect(night) { setBrightness(if (night) 0.01f else -1f) }

    val accent by animateColorAsState(if (night) NightRed else Accents[settings.accent], tween(800), label = "a")
    val main by animateColorAsState(if (night) NightRed.copy(alpha = 0.8f) else Color.White, tween(800), label = "m")
    val dim = main.copy(alpha = if (night) 0.5f else 0.55f)

    // ochrana pred vypálením: každú minútu jemný posun
    val density = LocalDensity.current
    val shift = remember(now.minute) {
        with(density) { IntOffset(Random.nextInt(-8, 9).dp.roundToPx(), Random.nextInt(-8, 9).dp.roundToPx()) }
    }

    var showMenu by remember { mutableStateOf(false) }
    var showLooks by remember { mutableStateOf(false) }
    var gen by remember { mutableIntStateOf(0) }
    key(gen) {
    LaunchedEffect(showMenu, settings) { if (showMenu) { delay(8000); showMenu = false } }

    val pager = rememberPagerState(initialPage = settings.page) { Settings.PAGES }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != settings.page) update(settings.copy(page = pager.settledPage))
    }
    val onWidgets = pager.currentPage == 0

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    CompositionLocalProvider(
        LocalPalette provides Palette(main, dim, accent, night),
        LocalInDream provides inDream,
        LocalSettings provides settings,
        LocalNow provides now,
    ) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .graphicsLayer { rotationZ = if (settings.flip) 180f else 0f }
            .clickable(remember { MutableInteractionSource() }, null) { showMenu = !showMenu },
    ) {
        Box(Modifier.fillMaxSize().offset { shift }.padding(horizontal = 24.dp, vertical = 16.dp)) {
            if (posture.tabletop) {
                // pootvorený Fold ako stojan: hodiny hore, info dole
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(posture.hingeFraction).fillMaxWidth()) {
                        ClockPager(pager, now, settings, main, accent, Modifier.fillMaxSize())
                    }
                    Box(Modifier.weight(1f - posture.hingeFraction).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        InfoPanel(now, main, dim, accent, big = true)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    ClockPager(pager, now, settings, main, accent, Modifier.weight(1f).fillMaxWidth())
                    AnimatedVisibility(!onWidgets) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            InfoPanel(now, main, dim, accent, big = !landscape)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
        PageDots(pager.currentPage, Settings.PAGES, dim, Modifier.align(Alignment.TopCenter).padding(top = 12.dp), visible = showMenu)
        if (settings.battery) ChargingBadge(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 20.dp))
        AnimatedVisibility(showMenu, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            SettingsBar(settings, ::update, onLooks = { showMenu = false; showLooks = true })
        }
        if (showLooks) LooksGallery(
            onPick = { look ->
                look.apply(ctx)
                update(Settings.load(ctx))
                showLooks = false
                gen++
            },
            onClose = { showLooks = false },
        )
    }
    }
    }
}

@Composable
private fun ChargingBadge(modifier: Modifier) {
    val b = rememberBattery()
    if (!b.second) return
    val pal = LocalPalette.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.BatteryChargingFull, null, tint = pal.accent, modifier = Modifier.size(18.dp))
        Text("${b.first} %", color = pal.dim, fontSize = 14.sp)
    }
}

@Composable
private fun ClockPager(
    pager: androidx.compose.foundation.pager.PagerState,
    now: LocalDateTime, s: Settings, main: Color, accent: Color, modifier: Modifier,
) {
    HorizontalPager(pager, modifier) { page ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (page == 0) WidgetsPage() else FullClock(ClockStyle.entries[page - 1], now, s, main, accent)
        }
    }
}

@Composable
fun FullClock(style: ClockStyle, now: LocalDateTime, s: Settings, main: Color, accent: Color) {
    when (style) {
        ClockStyle.Bold -> DigitalClock(now, s, main, accent, FontWeight.Black)
        ClockStyle.Thin -> DigitalClock(now, s, main, accent, FontWeight.Thin)
        ClockStyle.Stack -> StackClock(now, s, main, accent)
        ClockStyle.Analog -> AnalogClock(now, s, main, accent)
        ClockStyle.Serif -> DigitalClock(now, s, main, accent, FontWeight.Normal, FontFamily.Serif, blink = false)
        ClockStyle.Neon -> DigitalClock(now, s, accent, accent, FontWeight.Light, FontFamily.Cursive, glow = true, blink = false)
    }
}

fun hourText(now: LocalDateTime, s: Settings): String =
    if (s.use24h) "%02d".format(now.hour) else ((now.hour + 11) % 12 + 1).toString()

private fun fitSize(w: Dp, h: Dp, chars: Float, lines: Int = 1): TextUnit {
    val byW = w.value / (chars * 0.62f)
    val byH = h.value / (lines * 1.05f)
    return min(byW, byH).sp
}

@Composable
fun DigitalClock(
    now: LocalDateTime, s: Settings, main: Color, accent: Color, weight: FontWeight,
    family: FontFamily = FontFamily.Default, glow: Boolean = false, blink: Boolean = true,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val h = hourText(now, s)
        val m = "%02d".format(now.minute)
        val chars = h.length + 2.6f + if (s.seconds) 0f else 0f
        val size = fitSize(maxWidth, maxHeight * if (s.seconds) 0.8f else 1f, chars)
        val style = TextStyle(
            fontSize = size, fontWeight = weight, fontFamily = family, fontFeatureSettings = "tnum", lineHeight = size,
            shadow = if (glow) Shadow(accent, Offset.Zero, 48f) else null,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(h, style = style, color = main)
                Text(":", style = style, color = accent.copy(alpha = if (!blink || now.second % 2 == 0) 1f else 0.35f))
                Text(m, style = style, color = accent)
                if (!s.use24h) Text(if (now.hour < 12) " AM" else " PM", style = style.copy(fontSize = size * 0.18f), color = main)
            }
            if (s.seconds) Text("%02d".format(now.second), style = style.copy(fontSize = size * 0.2f), color = main.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun StackClock(now: LocalDateTime, s: Settings, main: Color, accent: Color) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val size = fitSize(maxWidth, maxHeight, 2f, lines = 2)
        val style = TextStyle(fontSize = size, fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum", lineHeight = size * 0.95f, textAlign = TextAlign.Center)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((-8).dp)) {
            Text(hourText(now, s).padStart(2, '0'), style = style, color = main)
            Text("%02d".format(now.minute), style = style, color = accent)
        }
    }
}

@Composable
fun AnalogClock(now: LocalDateTime, s: Settings, main: Color, accent: Color) {
    Canvas(Modifier.fillMaxSize().padding(8.dp)) {
        val r = min(size.width, size.height) / 2f
        val c = center
        for (i in 0 until 60) {
            val major = i % 5 == 0
            rotate(i * 6f, c) {
                drawLine(
                    if (major) main else main.copy(alpha = 0.3f),
                    Offset(c.x, c.y - r), Offset(c.x, c.y - r + if (major) r * 0.1f else r * 0.04f),
                    strokeWidth = if (major) r * 0.025f else r * 0.01f, cap = StrokeCap.Round,
                )
            }
        }
        val sec = now.second + if (s.seconds) 0f else 0f
        val minA = (now.minute + sec / 60f) * 6f
        val hourA = (now.hour % 12 + now.minute / 60f) * 30f
        rotate(hourA, c) { drawLine(main, c, Offset(c.x, c.y - r * 0.5f), strokeWidth = r * 0.06f, cap = StrokeCap.Round) }
        rotate(minA, c) { drawLine(accent, c, Offset(c.x, c.y - r * 0.78f), strokeWidth = r * 0.04f, cap = StrokeCap.Round) }
        if (s.seconds) rotate(now.second * 6f, c) {
            drawLine(accent.copy(alpha = 0.7f), Offset(c.x, c.y + r * 0.12f), Offset(c.x, c.y - r * 0.85f), strokeWidth = r * 0.012f, cap = StrokeCap.Round)
        }
        drawCircle(main, r * 0.045f, c)
        drawCircle(Color.Black, r * 0.02f, c)
    }
}

@Composable
private fun InfoPanel(now: LocalDateTime, main: Color, dim: Color, accent: Color, big: Boolean) {
    val ctx = LocalContext.current
    val battery = rememberBattery()
    val alarm = remember(now.minute) { nextAlarm(ctx) }
    val date = remember(now.toLocalDate()) {
        now.format(DateTimeFormatter.ofPattern("EEEE d. MMMM", Sk)).replaceFirstChar { it.uppercase() }
    }
    val fs = if (big) 26.sp else 18.sp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(date, color = main, fontSize = fs, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(if (big) 12.dp else 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            if (alarm != null) Chip(Icons.Rounded.Alarm, alarm, dim, fs * 0.8f)
            Chip(
                if (battery.second) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                "${battery.first} %", if (battery.second) accent else dim, fs * 0.8f,
            )
        }
    }
}

@Composable
private fun Chip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color, fs: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size((fs.value * 1.2f).dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = fs)
    }
}

private fun nextAlarm(ctx: Context): String? {
    val am = ctx.getSystemService(AlarmManager::class.java) ?: return null
    val t = am.nextAlarmClock?.triggerTime ?: return null
    val dt = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
    val today = LocalDateTime.now().toLocalDate()
    val time = dt.format(DateTimeFormatter.ofPattern("H:mm"))
    return when (dt.toLocalDate()) {
        today -> time
        today.plusDays(1) -> time
        else -> dt.format(DateTimeFormatter.ofPattern("EEE H:mm", Sk))
    }
}

@Composable
fun rememberBattery(): Pair<Int, Boolean> {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(0 to false) }
    DisposableEffect(Unit) {
        fun read(i: Intent?) {
            i ?: return
            val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
            state = (lvl * 100 / scale) to (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
        }
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = read(i) }
        read(ctx.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    return state
}

@Composable
private fun PageDots(current: Int, count: Int, color: Color, modifier: Modifier, visible: Boolean) {
    AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(count) { i ->
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (i == current) color else color.copy(alpha = 0.25f)))
            }
        }
    }
}

@Composable
private fun SettingsBar(s: Settings, onChange: (Settings) -> Unit, onLooks: () -> Unit) {
    Column(
        Modifier
            .padding(16.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xCC1A1D24))
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Potiahni do strany: " + if (s.page == 0) "widgety (hore/dole mení widget)" else ClockStyle.entries[s.page - 1].label,
            color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Accents.forEachIndexed { i, c ->
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(c)
                        .then(if (i == s.accent) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                        .clickable { onChange(s.copy(accent = i)) }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Nočný: ${s.night.label}", s.night != NightMode.Off) {
                onChange(s.copy(night = NightMode.entries[(s.night.ordinal + 1) % NightMode.entries.size]))
            }
            Pill(if (s.use24h) "24 h" else "12 h", true) { onChange(s.copy(use24h = !s.use24h)) }
            Pill("Sekundy", s.seconds) { onChange(s.copy(seconds = !s.seconds)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Vzhľady", true, onLooks)
            Pill("Otočiť 180°", s.flip) { onChange(s.copy(flip = !s.flip)) }
            Pill("Batéria pri nabíjaní", s.battery) { onChange(s.copy(battery = !s.battery)) }
        }
        if (!LocalInDream.current) AutoStartPill(s, onChange)
    }
}

@Composable
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (on) Color.Black else Color.White,
        fontSize = 14.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

val LocalNow = compositionLocalOf { LocalDateTime.now() }

@Composable
private fun AutoStartPill(s: Settings, onChange: (Settings) -> Unit) {
    val ctx = LocalContext.current
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Pill(if (s.autoStart) "Auto štart pri nabíjaní na šírku: zapnutý" else "Auto štart pri nabíjaní na šírku", s.autoStart) {
        val next = s.copy(autoStart = !s.autoStart)
        onChange(next)
        if (next.autoStart) {
            if (android.os.Build.VERSION.SDK_INT >= 33) notif.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            if (!android.provider.Settings.canDrawOverlays(ctx)) {
                runCatching {
                    ctx.startActivity(
                        Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
        AutoStartService.sync(ctx)
    }
}
