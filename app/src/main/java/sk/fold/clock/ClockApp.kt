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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlinx.coroutines.launch
import androidx.compose.foundation.combinedClickable
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min
import kotlin.random.Random

private val NightRed = Color(0xFFB3261E)
private val NightBright = Color(0xFFFF6B5E)
private val Sk = Locale("sk", "SK")

data class Palette(val main: Color, val dim: Color, val accent: Color, val night: Boolean)
val LocalPalette = staticCompositionLocalOf { Palette(Color.White, Color.Gray, Color.Cyan, false) }
val LocalInDream = staticCompositionLocalOf { false }
val LocalSettings = staticCompositionLocalOf { Settings() }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ClockApp(
    posture: Posture, inDream: Boolean, setBrightness: (Float) -> Unit,
    keepScreenOn: (Boolean) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(Settings.load(ctx)) }
    fun update(s: Settings) { settings = s; s.save(ctx) }
    var themes by remember { mutableStateOf(ThemeStore.load(ctx)) }
    fun setThemes(l: List<Theme>) { themes = l; ThemeStore.save(ctx, l) }

    var showMenu by remember { mutableStateOf(false) }
    // úspora batérie: bez sekúnd a mimo nastavení sa prekresľuje len raz za minútu
    val fast = settings.seconds || showMenu
    val now by produceState(LocalDateTime.now().withNano(0).let { if (fast) it else it.withSecond(0) }, fast) {
        while (true) {
            val t = LocalDateTime.now().withNano(0)
            value = if (fast) t else t.withSecond(0)
            val ms = System.currentTimeMillis()
            delay(if (fast) 1000L - ms % 1000L else 60_000L - ms % 60_000L + 20L)
        }
    }
    // počas posúvania jasu sa nočný režim na chvíľu ukáže ako náhľad
    var nightPreview by remember { mutableStateOf(false) }
    LaunchedEffect(nightPreview, settings.nightLevel) { if (nightPreview) { delay(4000); nightPreview = false } }
    val night = nightPreview || when (settings.night) {
        NightMode.On -> true
        NightMode.Off -> false
        NightMode.Auto -> settings.isNight(now.hour)
    }
    val lvl = settings.nightLevel
    // v noci po minúte bez dotyku zhasnúť: obrazovka čierna a systém displej vypne.
    // Po zapnutí obrazovky (alebo dotyku) sa hodiny hneď ukážu nad zámkou.
    var touch by remember { mutableIntStateOf(0) }
    var sleeping by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) touch++
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(touch, night, settings.nightOff) {
        sleeping = false
        if (night && settings.nightOff && !inDream) { delay(60_000); sleeping = true }
    }
    LaunchedEffect(sleeping) { keepScreenOn(!sleeping) }
    LaunchedEffect(night, lvl, sleeping) {
        setBrightness(if (sleeping) 0f else if (night) 0.01f + lvl * lvl * 0.6f else -1f)
    }
    val nightMain = lerp(NightRed, NightBright, lvl)

    val pager = rememberPagerState(initialPage = settings.page.coerceIn(0, themes.size - 1)) { themes.size }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != settings.page) update(settings.copy(page = pager.settledPage))
    }
    val theme = themes.getOrElse(pager.currentPage) { themes.first() }

    val accent by animateColorAsState(if (night) nightMain else Accents[theme.accent.coerceIn(0, Accents.size - 1)], tween(600), label = "a")
    val main by animateColorAsState(if (night) nightMain.copy(alpha = 0.75f + 0.25f * lvl) else Color.White, tween(800), label = "m")
    val dim = main.copy(alpha = if (night) 0.6f + 0.2f * lvl else 0.55f)

    // ochrana pred vypálením: každú minútu jemný posun
    val density = LocalDensity.current
    val shift = remember(now.minute) {
        with(density) { IntOffset(Random.nextInt(-8, 9).dp.roundToPx(), Random.nextInt(-8, 9).dp.roundToPx()) }
    }

    var editing by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    LaunchedEffect(showMenu, settings) { if (showMenu) { delay(if (settings.autoHinge) 20000 else 10000); showMenu = false } }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val onPanels = theme.clock == null

    fun updateTheme(i: Int, t: Theme) {
        if (i in themes.indices) setThemes(themes.toMutableList().also { it[i] = t })
    }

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
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) { awaitPointerEvent(PointerEventPass.Initial); touch++ }
                }
            }
            .combinedClickable(
                remember { MutableInteractionSource() }, null,
                onLongClick = { if (!inDream) { showMenu = false; editing = true } },
            ) { if (showMenu) showMenu = false },
    ) {
        val themePager = @Composable { m: Modifier ->
            HorizontalPager(pager, m, key = { it }) { page ->
                val t = themes.getOrNull(page) ?: return@HorizontalPager
                ThemePage(t, now, settings) { updateTheme(page, it) }
            }
        }
        Box(Modifier.fillMaxSize().offset { shift }.padding(horizontal = 24.dp, vertical = 16.dp)) {
            if (posture.tabletop) {
                // pootvorený Fold ako stojan: téma hore, info dole
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(posture.hingeFraction).fillMaxWidth()) { themePager(Modifier.fillMaxSize()) }
                    Box(Modifier.weight(1f - posture.hingeFraction).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        InfoPanel(now, main, dim, accent, big = true)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    themePager(Modifier.weight(1f).fillMaxWidth())
                    AnimatedVisibility(!onPanels) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            InfoPanel(now, main, dim, accent, big = !landscape)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
        PageDots(pager.currentPage, themes.size, dim, Modifier.align(Alignment.TopCenter).padding(top = 12.dp), visible = showMenu)
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (settings.battery) ChargingBadge(Modifier.padding(end = 6.dp))
            // nastavenia: ikonka v štýle a farbe hodín
            Icon(
                Icons.Rounded.Settings, "Nastavenia",
                tint = if (showMenu) accent else accent.copy(alpha = if (night) 0.6f else 0.75f),
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable { showMenu = !showMenu }
                    .padding(10.dp),
            )
        }
        AnimatedVisibility(showMenu, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            SettingsBar(
                settings, { if (it.nightLevel != settings.nightLevel) nightPreview = true; update(it) }, theme.name,
                onEdit = { showMenu = false; editing = true },
                onAll = { showMenu = false; showAll = true },
            )
        }
        if (editing) {
            val i = pager.currentPage.coerceIn(0, themes.size - 1)
            ThemeEditor(
                theme = themes[i],
                canDelete = themes.size > 1,
                onChange = { updateTheme(i, it) },
                onNew = {
                    val l = themes.toMutableList().also { it.add(i + 1, ThemeStore.newTheme(themes)) }
                    setThemes(l); scope.launch { pager.scrollToPage(i + 1) }
                },
                onDuplicate = {
                    val l = themes.toMutableList().also { it.add(i + 1, themes[i].copy(name = themes[i].name + " 2")) }
                    setThemes(l); scope.launch { pager.scrollToPage(i + 1) }
                },
                onDelete = {
                    val l = themes.toMutableList().also { it.removeAt(i) }
                    setThemes(l); scope.launch { pager.scrollToPage((i - 1).coerceAtLeast(0)) }
                },
                onClose = { editing = false },
            )
        }
        if (showAll) ThemesGallery(
            themes = themes,
            current = pager.currentPage,
            onPick = { i -> showAll = false; scope.launch { pager.scrollToPage(i) } },
            onNew = {
                val l = themes + ThemeStore.newTheme(themes)
                setThemes(l); showAll = false
                scope.launch { pager.scrollToPage(l.size - 1); editing = true }
            },
            onClose = { showAll = false },
        )
        if (sleeping) Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) {})
    }
    }
}

/** Jedna téma: buď dva nezávislé panely, alebo celoobrazovkové hodiny. */
@Composable
fun ThemePage(t: Theme, now: LocalDateTime, s: Settings, onChange: (Theme) -> Unit) {
    val pal = LocalPalette.current
    // vlastná farba témy (v nočnom režime ostáva červená)
    val themed = if (pal.night) pal else pal.copy(accent = Accents[t.accent.coerceIn(0, Accents.size - 1)])
    CompositionLocalProvider(LocalPalette provides themed) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (t.clock != null) FullClock(t.clock, now, s, themed.main, themed.accent)
            else WidgetsPage(t.left, t.right, onLeft = { onChange(t.copy(left = it)) }, onRight = { onChange(t.copy(right = it)) })
        }
    }
}

/** Batéria vedľa ikonky nastavení: vždy ikonka s výplňou a percentá, pri nabíjaní blesk. */
@Composable
private fun ChargingBadge(modifier: Modifier) {
    val (level, charging) = rememberBattery()
    val pal = LocalPalette.current
    val low = level <= 15 && !charging
    val fill = if (low) Color(0xFFFF5A4E) else pal.accent
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("$level %", color = if (low) fill else pal.dim, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(6.dp))
        Canvas(Modifier.size(width = 26.dp, height = 13.dp)) {
            val stroke = 1.6.dp.toPx()
            val nub = 2.5.dp.toPx()
            val bodyW = size.width - nub
            val r = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
            drawRoundRect(pal.dim, size = androidx.compose.ui.geometry.Size(bodyW, size.height), cornerRadius = r,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            drawRoundRect(pal.dim, topLeft = Offset(bodyW + 0.5f, size.height * 0.3f),
                size = androidx.compose.ui.geometry.Size(nub - 0.5f, size.height * 0.4f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
            val inset = stroke * 1.6f
            val w = (bodyW - inset * 2) * level.coerceIn(0, 100) / 100f
            drawRoundRect(fill, topLeft = Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(w, size.height - inset * 2), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
        }
        if (charging) Icon(Icons.Rounded.Bolt, null, tint = pal.accent, modifier = Modifier.size(16.dp))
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
                Text(":", style = style, color = accent)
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
private fun SettingsBar(s: Settings, onChange: (Settings) -> Unit, themeName: String, onEdit: () -> Unit, onAll: () -> Unit) {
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
            "Téma: $themeName · do strán = iná téma · hore/dole v paneli = iný widget · podrž = upraviť",
            color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, textAlign = TextAlign.Center,
        )
        if (!LocalInDream.current) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Upraviť tému", true, onEdit)
            Pill("Všetky témy", true, onAll)
        }
        if (s.night != NightMode.Off) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.widthIn(max = 420.dp)) {
            Text("Jas v noci", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Spacer(Modifier.width(12.dp))
            Slider(
                value = s.nightLevel, onValueChange = { onChange(s.copy(nightLevel = it)) },
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = NightBright, activeTrackColor = NightBright, inactiveTrackColor = Color.White.copy(alpha = 0.2f)),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Nočný: ${s.night.label}", s.night != NightMode.Off) {
                onChange(s.copy(night = NightMode.entries[(s.night.ordinal + 1) % NightMode.entries.size]))
            }
            Pill(if (s.use24h) "24 h" else "12 h", true) { onChange(s.copy(use24h = !s.use24h)) }
            Pill("Sekundy", s.seconds) { onChange(s.copy(seconds = !s.seconds)) }
        }
        if (s.night == NightMode.Auto) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Noc od", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Pill("−", false) { onChange(s.copy(nightStart = (s.nightStart + 23) % 24)) }
            Text("${s.nightStart}:00", color = Color.White, fontSize = 15.sp)
            Pill("+", false) { onChange(s.copy(nightStart = (s.nightStart + 1) % 24)) }
            Spacer(Modifier.width(8.dp))
            Text("do", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Pill("−", false) { onChange(s.copy(nightEnd = (s.nightEnd + 23) % 24)) }
            Text("${s.nightEnd}:00", color = Color.White, fontSize = 15.sp)
            Pill("+", false) { onChange(s.copy(nightEnd = (s.nightEnd + 1) % 24)) }
        }
        if (s.night != NightMode.Off && !LocalInDream.current)
            Pill("Zhasnúť displej v noci (po 1 min bez dotyku)", s.nightOff) { onChange(s.copy(nightOff = !s.nightOff)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Otočiť 180°", s.flip) { onChange(s.copy(flip = !s.flip)) }
            Pill("Batéria", s.battery) { onChange(s.copy(battery = !s.battery)) }
        }
        if (!LocalInDream.current) AutoStartPill(s, onChange)
    }
}

@Composable
fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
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

private fun askAutoPermissions(ctx: Context, notif: androidx.activity.result.ActivityResultLauncher<String>) {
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

@Composable
private fun AutoStartPill(s: Settings, onChange: (Settings) -> Unit) {
    val ctx = LocalContext.current
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Auto štart na nabíjačke", s.autoStart) {
            val next = s.copy(autoStart = !s.autoStart)
            onChange(next)
            if (next.autoStart) askAutoPermissions(ctx, notif)
            AutoStartService.sync(ctx)
        }
        Pill("Auto štart pri pootvorení", s.autoHinge) {
            val next = s.copy(autoHinge = !s.autoHinge)
            onChange(next)
            if (next.autoHinge) askAutoPermissions(ctx, notif)
            AutoStartService.sync(ctx)
        }
    }
    if (s.autoHinge) {
        HingeRange(s, onChange)
        LaunchExtras(s, onChange)
    }
}

/** Rozsah uhla pántu + živý aktuálny uhol, aby sa dal nastaviť presne. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HingeRange(s: Settings, onChange: (Settings) -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val watcher = remember { HingeWatcher(ctx) { tick++ } }
    DisposableEffect(Unit) { watcher.start(); onDispose { watcher.stop() } }
    var showDiag by remember { mutableStateOf(false) }
    val angle = if (tick >= 0) watcher.angle else -1f
    var range by remember(s.hingeMin, s.hingeMax) { mutableStateOf(s.hingeMin..s.hingeMax) }
    Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (angle >= 0 && watcher.coarse) "Teraz: " + (if (angle in 1f..179f) "pootvorený" else if (angle < 1f) "zatvorený" else "otvorený")
            else "Uhol otvorenia: ${range.start.toInt()}–${range.endInclusive.toInt()}°  ·  teraz: " +
                (if (angle >= 0) "${angle.toInt()}°" else "senzor nenájdený"),
            color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp,
        )
        if (watcher.coarse) Text(
            "Samsung appkám neposkytuje presný uhol, len „pootvorený“. Hodiny sa spustia pri akomkoľvek pootvorení, keď telefón 3 s leží na stole.",
            color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, textAlign = TextAlign.Center,
        ) else RangeSlider(
            value = range, valueRange = 5f..120f,
            onValueChange = { range = it },
            onValueChangeFinished = { onChange(s.copy(hingeMin = range.start, hingeMax = range.endInclusive)); AutoStartService.sync(ctx) },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.2f)),
        )
        Pill(if (showDiag) "Skryť diagnostiku" else "Diagnostika senzorov", false) { showDiag = !showDiag }
        if (showDiag) {
            if (watcher.entries.isEmpty()) Text("Žiadny senzor pántu sa nenašiel", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            watcher.entries.forEach { e ->
                Text(
                    "${e.sensor.name} (${e.sensor.stringType}): " +
                        (if (e.value >= 0) "%.1f°".format(e.value) else "–") +
                        (if (e.fine) " · presný" else "") + " · videné: " + e.seen.sorted().take(12).joinToString(","),
                    color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Len z plochy + povolenia pre spúšťanie zo zamknutej obrazovky. */
@Composable
private fun LaunchExtras(s: Settings, onChange: (Settings) -> Unit) {
    val ctx = LocalContext.current
    val now = LocalNow.current
    val usage = remember(now.second / 2) { Device.usageAccess(ctx) }
    val fullScreen = remember(now.second / 2) { Device.fullScreenAllowed(ctx) }
    fun open(action: String, withPkg: Boolean) = runCatching {
        val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (withPkg) i.data = android.net.Uri.parse("package:" + ctx.packageName)
        ctx.startActivity(i)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Len z plochy", s.onlyHome) { onChange(s.copy(onlyHome = !s.onlyHome)) }
        if (s.onlyHome && !usage) Pill("Povoliť: rozpoznať plochu", false) {
            open(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS, false)
        }
        if (!fullScreen) Pill("Povoliť: na zamknutej obrazovke", false) {
            open("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", true)
        }
    }
}
