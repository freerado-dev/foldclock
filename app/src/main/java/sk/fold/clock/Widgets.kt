package sk.fold.clock

import android.Manifest
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.min

private val Sk = Locale("sk", "SK")

enum class Widget(val label: String) {
    Clock("Hodiny"), Analog("Ručičky"), Calendar("Kalendár"), Weather("Počasie"),
    Events("Udalosti"), Media("Hudba"), Photos("Fotky"), Day("Deň"), Battery("Batéria"),
}

/** Dva nezávislé panely vedľa seba (na výšku pod sebou), každý sa prepína potiahnutím hore/dole. */
@Composable
fun WidgetsPage(left: Widget, right: Widget, onLeft: (Widget) -> Unit, onRight: (Widget) -> Unit) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (landscape) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        WidgetStack(left, onLeft, Modifier.weight(1f).fillMaxHeight())
        WidgetStack(right, onRight, Modifier.weight(1f).fillMaxHeight())
    } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WidgetStack(left, onLeft, Modifier.weight(1f).fillMaxWidth())
        WidgetStack(right, onRight, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun WidgetStack(current: Widget, onChange: (Widget) -> Unit, modifier: Modifier) {
    val count = Widget.entries.size
    val state = rememberPagerState(initialPage = current.ordinal) { count }
    LaunchedEffect(state.settledPage) { if (state.settledPage != current.ordinal) onChange(Widget.entries[state.settledPage]) }
    LaunchedEffect(current) { if (state.settledPage != current.ordinal) state.scrollToPage(current.ordinal) }
    var showDots by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress) {
        if (state.isScrollInProgress) showDots = true else { delay(1500); showDots = false }
    }
    val pal = LocalPalette.current
    Box(modifier) {
        VerticalPager(state, Modifier.fillMaxSize()) { page ->
            Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
                WidgetContent(Widget.entries[page])
            }
        }
        if (showDots) Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            repeat(count) { i ->
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (i == state.currentPage) pal.main else pal.main.copy(alpha = 0.25f)))
            }
        }
    }
}

@Composable
fun WidgetContent(w: Widget) {
    val pal = LocalPalette.current
    when (w) {
        Widget.Clock -> ClockWidget()
        Widget.Analog -> AnalogClock(LocalNow.current, LocalSettings.current, pal.main, pal.accent)
        Widget.Calendar -> CalendarWidget()
        Widget.Weather -> WeatherWidget()
        Widget.Events -> EventsWidget()
        Widget.Media -> MediaWidget()
        Widget.Photos -> PhotosWidget()
        Widget.Day -> DayWidget()
        Widget.Battery -> BatteryWidget()
    }
}

// ---------- Veľký dátum ----------

@Composable
private fun DayWidget() {
    val now = LocalNow.current
    val pal = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = min(maxHeight.value * 0.55f, maxWidth.value * 0.5f)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(now.format(DateTimeFormatter.ofPattern("EEEE", Sk)).replaceFirstChar { it.uppercase() }, color = pal.accent, fontSize = (big * 0.16f).sp, fontWeight = FontWeight.SemiBold)
            Text("${now.dayOfMonth}", color = pal.main, fontSize = big.sp, lineHeight = big.sp, fontWeight = FontWeight.Light)
            Text(now.format(DateTimeFormatter.ofPattern("LLLL yyyy", Sk)).replaceFirstChar { it.uppercase() }, color = pal.dim, fontSize = (big * 0.14f).sp)
        }
    }
}

// ---------- Batéria ----------

@Composable
private fun BatteryWidget() {
    val pal = LocalPalette.current
    val (level, charging) = rememberBattery()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val d = min(maxWidth.value, maxHeight.value) * 0.8f
        androidx.compose.foundation.Canvas(Modifier.size(d.dp)) {
            val stroke = size.minDimension * 0.07f
            val inset = stroke / 2
            val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
            val tl = androidx.compose.ui.geometry.Offset(inset, inset)
            drawArc(pal.main.copy(alpha = 0.15f), 0f, 360f, false, tl, arcSize, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            drawArc(
                if (level <= 15 && !charging) Color(0xFFFF5A4E) else pal.accent, -90f, 360f * level / 100f, false, tl, arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(if (charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd, null, tint = pal.accent, modifier = Modifier.size((d * 0.14f).dp))
            Text("$level %", color = pal.main, fontSize = (d * 0.2f).sp, fontWeight = FontWeight.Bold)
            Text(if (charging) "Nabíja sa" else "Batéria", color = pal.dim, fontSize = (d * 0.07f).sp)
        }
    }
}

// ---------- Hodiny pod sebou ----------

@Composable
private fun ClockWidget() {
    val now = LocalNow.current
    val s = LocalSettings.current
    val pal = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = min(maxHeight.value * 0.36f, maxWidth.value * 0.42f).sp
        val small = (big.value * 0.17f).coerceAtLeast(12f).sp
        val style = TextStyle(fontSize = big, lineHeight = big * 0.92f, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
        Column(Modifier.fillMaxSize().padding(start = 8.dp), verticalArrangement = Arrangement.Center) {
            Text(now.format(DateTimeFormatter.ofPattern("EEEE", Sk)).uppercase(Sk), color = pal.accent, fontSize = small, fontWeight = FontWeight.SemiBold)
            Text(hourText(now, s).padStart(2, '0'), style = style, color = pal.main)
            Text("%02d".format(now.minute), style = style, color = pal.main)
            Text(
                now.format(DateTimeFormatter.ofPattern("d. MMMM", Sk)) + if (!s.use24h) (if (now.hour < 12) " · AM" else " · PM") else "",
                color = pal.dim, fontSize = small,
            )
        }
    }
}

// ---------- Mesačný kalendár ----------

@Composable
private fun CalendarWidget() {
    val pal = LocalPalette.current
    val today = LocalNow.current.toLocalDate()
    val first = today.withDayOfMonth(1)
    val offset = first.dayOfWeek.value - 1 // pondelok = 0
    val days = today.lengthOfMonth()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rows = (offset + days + 6) / 7
        val cell = min(maxWidth.value / 7f, maxHeight.value / (rows + 2.2f))
        val fs = (cell * 0.42f).sp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                today.month.getDisplayName(JTextStyle.FULL_STANDALONE, Sk).uppercase(Sk),
                color = pal.accent, fontSize = fs, fontWeight = FontWeight.Bold,
                modifier = Modifier.width((cell * 7).dp).padding(start = 4.dp, bottom = 4.dp),
            )
            Row {
                listOf("P", "U", "S", "Š", "P", "S", "N").forEach {
                    Text(it, color = pal.dim, fontSize = fs * 0.85f, textAlign = TextAlign.Center, modifier = Modifier.width(cell.dp))
                }
            }
            for (r in 0 until rows) Row {
                for (c in 0 until 7) {
                    val d = r * 7 + c - offset + 1
                    Box(Modifier.size(cell.dp), contentAlignment = Alignment.Center) {
                        if (d in 1..days) {
                            val isToday = d == today.dayOfMonth
                            Box(
                                Modifier.size((cell * 0.82f).dp).clip(CircleShape)
                                    .background(if (isToday) pal.accent else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$d", fontSize = fs,
                                    color = if (isToday) Color.Black else if (c >= 5) pal.dim else pal.main,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Počasie ----------

private fun weatherIcon(code: Int, day: Boolean): ImageVector = when (code) {
    0, 1 -> if (day) Icons.Rounded.WbSunny else Icons.Rounded.Bedtime
    2 -> Icons.Rounded.WbCloudy
    3, 45, 48 -> Icons.Rounded.Cloud
    in 51..67, in 80..82 -> Icons.Rounded.Umbrella
    in 71..77, 85, 86 -> Icons.Rounded.AcUnit
    in 95..99 -> Icons.Rounded.FlashOn
    else -> Icons.Rounded.Cloud
}

@Composable
private fun WeatherWidget() {
    val ctx = LocalContext.current
    val pal = LocalPalette.current
    var granted by remember { mutableStateOf(ctx.has(Manifest.permission.ACCESS_COARSE_LOCATION)) }
    var weather by remember { mutableStateOf(WeatherRepo.cached) }
    val tick = LocalNow.current.minute / 10
    LaunchedEffect(granted, tick) { if (granted) weather = WeatherRepo.get(ctx) }

    if (!granted) {
        PermissionAsk(Icons.Rounded.LocationOn, "Počasie potrebuje približnú polohu", Manifest.permission.ACCESS_COARSE_LOCATION) { granted = it }
        return
    }
    val w = weather ?: run { Hint(Icons.Rounded.Cloud, "Načítavam počasie…"); return }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val u = min(maxHeight.value / 7.5f, maxWidth.value / 9f)
        Column(Modifier.fillMaxSize().padding(start = 8.dp), verticalArrangement = Arrangement.Center) {
            Text((w.place ?: "Aktuálna poloha").uppercase(Sk), color = pal.accent, fontSize = (u * 0.5f).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${w.temp}°", color = pal.main, fontSize = (u * 2.2f).sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width((u * 0.4f).dp))
                Icon(weatherIcon(w.code, w.isDay), null, tint = pal.accent, modifier = Modifier.size((u * 1.6f).dp))
            }
            Text(weatherText(w.code), color = pal.main, fontSize = (u * 0.6f).sp)
            Text("Max ${w.max}° · Min ${w.min}°", color = pal.dim, fontSize = (u * 0.5f).sp)
            Spacer(Modifier.height((u * 0.5f).dp))
            Row(horizontalArrangement = Arrangement.spacedBy((u * 0.9f).dp)) {
                w.hours.forEach { h ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${h.hour}:00", color = pal.dim, fontSize = (u * 0.45f).sp)
                        Icon(weatherIcon(h.code, h.hour in 7..18), null, tint = pal.main, modifier = Modifier.size((u * 0.7f).dp))
                        Text("${h.temp}°", color = pal.main, fontSize = (u * 0.5f).sp)
                    }
                }
            }
        }
    }
}

// ---------- Udalosti ----------

@Composable
private fun EventsWidget() {
    val ctx = LocalContext.current
    val pal = LocalPalette.current
    var granted by remember { mutableStateOf(ctx.has(Manifest.permission.READ_CALENDAR)) }
    var events by remember { mutableStateOf<List<Ev>?>(null) }
    val tick = LocalNow.current.minute / 5
    LaunchedEffect(granted, tick) { if (granted) events = loadEvents(ctx) }
    if (!granted) {
        PermissionAsk(Icons.Rounded.Event, "Udalosti potrebujú prístup ku kalendáru", Manifest.permission.READ_CALENDAR) { granted = it }
        return
    }
    val list = events ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val u = min(maxHeight.value / 9f, maxWidth.value / 12f)
        Column(Modifier.fillMaxSize().padding(start = 8.dp), verticalArrangement = Arrangement.Center) {
            Text("NAJBLIŽŠIE UDALOSTI", color = pal.accent, fontSize = (u * 0.55f).sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height((u * 0.4f).dp))
            if (list.isEmpty()) {
                Text("Žiadne udalosti\nv najbližších 7 dňoch", color = pal.main, fontSize = (u * 1.0f).sp, lineHeight = (u * 1.2f).sp)
            } else list.forEach { e ->
                val dt = Instant.ofEpochMilli(e.begin).atZone(if (e.allDay) ZoneId.of("UTC") else ZoneId.systemDefault()).toLocalDateTime()
                val today = LocalDate.now()
                val day = when (dt.toLocalDate()) {
                    today -> "Dnes"
                    today.plusDays(1) -> "Zajtra"
                    else -> dt.format(DateTimeFormatter.ofPattern("EEE d.", Sk))
                }
                val time = if (e.allDay) "celý deň" else dt.format(DateTimeFormatter.ofPattern("H:mm"))
                Row(Modifier.padding(vertical = (u * 0.15f).dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height((u * 1.4f).dp).clip(RoundedCornerShape(2.dp)).background(pal.accent))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(e.title, color = pal.main, fontSize = (u * 0.7f).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$day · $time", color = pal.dim, fontSize = (u * 0.5f).sp)
                    }
                }
            }
        }
    }
}

// ---------- Hudba ----------

@Composable
private fun MediaWidget() {
    val ctx = LocalContext.current
    val pal = LocalPalette.current
    val now = LocalNow.current
    // vlastný pomalý ticker (hodiny tikajú len raz za minútu)
    var poll by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(if (playing) 3000 else 15000); poll++ } }
    val access = remember(poll) { mediaAccess(ctx) }
    if (!access) {
        if (LocalInDream.current) { Hint(Icons.Rounded.MusicNote, "Povoľ prístup v appke"); return }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.MusicNote, null, tint = pal.dim, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(8.dp))
            Text("Na ovládanie hudby povoľ\nprístup k upozorneniam", color = pal.dim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            SmallButton("Povoliť") {
                runCatching { ctx.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        return
    }
    val track = remember(poll, now) { currentTrack(ctx) }
    playing = track?.playing == true
    if (track == null) { Hint(Icons.Rounded.MusicNote, "Nič nehrá"); return }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val art = min(maxHeight.value * 0.45f, maxWidth.value * 0.5f)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            val bmp = track.art
            if (bmp != null) Image(
                bmp.asImageBitmap(), null, contentScale = ContentScale.Crop,
                colorFilter = if (pal.night) ColorFilter.tint(pal.main.copy(alpha = 0.6f), androidx.compose.ui.graphics.BlendMode.Modulate) else null,
                modifier = Modifier.size(art.dp).clip(RoundedCornerShape(16.dp)),
            ) else Icon(Icons.Rounded.MusicNote, null, tint = pal.dim, modifier = Modifier.size(art.dp))
            Spacer(Modifier.height(10.dp))
            Text(track.title, color = pal.main, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = pal.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                val tc = track.controller.transportControls
                IconBtn(Icons.Rounded.SkipPrevious, 36) { tc.skipToPrevious(); poll++ }
                IconBtn(if (track.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 48) { if (track.playing) tc.pause() else tc.play(); poll++ }
                IconBtn(Icons.Rounded.SkipNext, 36) { tc.skipToNext(); poll++ }
            }
        }
    }
}

// ---------- Fotky ----------

@Composable
private fun PhotosWidget() {
    val ctx = LocalContext.current
    val pal = LocalPalette.current
    var photos by remember { mutableStateOf(Photos.list(ctx)) }
    if (photos.isEmpty()) {
        if (LocalInDream.current) { Hint(Icons.Rounded.Photo, "Vyber fotky v appke"); return }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            if (uris.isNotEmpty()) { Photos.set(ctx, uris); photos = uris }
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Photo, null, tint = pal.dim, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(12.dp))
            SmallButton("Vybrať fotky") { pick.launch(arrayOf("image/*")) }
        }
        return
    }
    val now = LocalNow.current
    val uri = photos[((now.hour * 60 + now.minute) / 10) % photos.size] // nová fotka každých 10 min
    val bmp by produceState<android.graphics.Bitmap?>(null, uri) { value = Photos.decode(ctx, uri) }
    val b = bmp ?: return
    Image(
        b.asImageBitmap(), null, contentScale = ContentScale.Crop,
        alpha = if (pal.night) 0.35f else 1f,
        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp))
            .clickable(enabled = !LocalInDream.current) { Photos.set(ctx, emptyList()); photos = emptyList() },
    )
}

// ---------- pomocné ----------

@Composable
private fun PermissionAsk(icon: ImageVector, text: String, perm: String, onResult: (Boolean) -> Unit) {
    if (LocalInDream.current) { Hint(icon, "Povoľ v appke Fold Clock"); return }
    val pal = LocalPalette.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onResult(it) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = pal.dim, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(8.dp))
        Text(text, color = pal.dim, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        SmallButton("Povoliť") { launcher.launch(perm) }
    }
}

@Composable
private fun Hint(icon: ImageVector, text: String) {
    val pal = LocalPalette.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = pal.dim, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(8.dp))
        Text(text, color = pal.dim, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Text(
        text, color = Color.Black, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(pal.accent).clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

@Composable
private fun IconBtn(icon: ImageVector, size: Int, onClick: () -> Unit) {
    Icon(
        icon, null, tint = LocalPalette.current.main,
        modifier = Modifier.size(size.dp).clip(CircleShape).clickable(onClick = onClick),
    )
}
