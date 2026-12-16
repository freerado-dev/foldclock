package sk.fold.clock

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

/** Téma = dva panely (ľavý + pravý widget) alebo celoobrazovkové hodiny, s vlastnou farbou. */
data class Theme(
    val name: String,
    val left: Widget = Widget.Clock,
    val right: Widget = Widget.Weather,
    val clock: ClockStyle? = null,
    val accent: Int = 0,
)

object ThemeStore {
    val defaults = listOf(
        Theme("Prehľad", Widget.Clock, Widget.Weather, accent = 0),
        Theme("Plánovač", Widget.Analog, Widget.Calendar, accent = 1),
        Theme("Môj deň", Widget.Day, Widget.Events, accent = 3),
        Theme("Hudba", Widget.Clock, Widget.Media, accent = 2),
        Theme("Galéria", Widget.Photos, Widget.Clock, accent = 4),
        Theme("Nabíjanie", Widget.Analog, Widget.Battery, accent = 2),
        Theme("Výrazné", clock = ClockStyle.Bold, accent = 0),
        Theme("Elegantné", clock = ClockStyle.Serif, accent = 1),
        Theme("Neón", clock = ClockStyle.Neon, accent = 3),
        Theme("Ručičky", clock = ClockStyle.Analog, accent = 0),
    )

    fun load(ctx: Context): List<Theme> {
        val raw = Settings.prefs(ctx).getString("themes", null) ?: return defaults
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Theme(
                    name = o.optString("name", "Téma ${i + 1}"),
                    left = enumOr(o.optString("left"), Widget.Clock),
                    right = enumOr(o.optString("right"), Widget.Weather),
                    clock = o.optString("clock").takeIf { it.isNotEmpty() }?.let { n -> ClockStyle.entries.firstOrNull { it.name == n } },
                    accent = o.optInt("accent", 0),
                )
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: defaults
    }

    fun save(ctx: Context, list: List<Theme>) {
        val a = JSONArray()
        list.forEach { t ->
            a.put(JSONObject().put("name", t.name).put("left", t.left.name).put("right", t.right.name)
                .put("clock", t.clock?.name ?: "").put("accent", t.accent))
        }
        Settings.prefs(ctx).edit().putString("themes", a.toString()).apply()
    }

    fun newTheme(existing: List<Theme>): Theme {
        var n = existing.size + 1
        while (existing.any { it.name == "Téma $n" }) n++
        return Theme("Téma $n", Widget.Clock, Widget.Calendar, accent = n % Accents.size)
    }

    private fun enumOr(name: String, def: Widget) = Widget.entries.firstOrNull { it.name == name } ?: def
}

/** Náhľad témy v malom (živý). */
@Composable
fun ThemePreview(t: Theme, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    val themed = if (pal.night) pal else pal.copy(accent = Accents[t.accent.coerceIn(0, Accents.size - 1)])
    CompositionLocalProvider(LocalPalette provides themed) {
        Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp)).padding(10.dp)) {
            if (t.clock != null) FullClock(t.clock, LocalNow.current, LocalSettings.current, themed.main, themed.accent)
            else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight()) { WidgetContent(t.left) }
                Box(Modifier.weight(1f).fillMaxHeight()) { WidgetContent(t.right) }
            }
            // zachytí dotyky, aby sa náhľad neovládal
            Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null) {})
        }
    }
}

@Composable
fun ThemesGallery(themes: List<Theme>, current: Int, onPick: (Int) -> Unit, onNew: () -> Unit, onClose: () -> Unit) {
    Overlay("Všetky témy", onClose) {
        LazyVerticalGrid(GridCells.Adaptive(260.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(themes) { i, t ->
                Column(Modifier.clip(RoundedCornerShape(20.dp)).clickable { onPick(i) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                        ThemePreview(t, Modifier.fillMaxSize())
                        Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null) { onPick(i) })
                    }
                    Text(
                        t.name + if (i == current) " ·  aktuálna" else "",
                        color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 4.dp),
                    )
                }
            }
            item {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(20.dp)).clickable(onClick = onNew),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Add, null, tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("Nová téma", color = Color.White, fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeEditor(
    theme: Theme, canDelete: Boolean,
    onChange: (Theme) -> Unit, onNew: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit,
) {
    Overlay("Upraviť tému", onClose) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ThemePreview(theme, Modifier.fillMaxWidth(0.7f).aspectRatio(16f / 9f).align(Alignment.CenterHorizontally))
            Text(theme.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))

            Section("Typ")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Dva panely", theme.clock == null) { onChange(theme.copy(clock = null)) }
                Pill("Celé hodiny", theme.clock != null) { if (theme.clock == null) onChange(theme.copy(clock = ClockStyle.Bold)) }
            }
            if (theme.clock == null) {
                Section("Ľavý panel")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Widget.entries.forEach { w -> Pill(w.label, theme.left == w) { onChange(theme.copy(left = w)) } }
                }
                Section("Pravý panel")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Widget.entries.forEach { w -> Pill(w.label, theme.right == w) { onChange(theme.copy(right = w)) } }
                }
            } else {
                Section("Štýl hodín")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClockStyle.entries.forEach { c -> Pill(c.label, theme.clock == c) { onChange(theme.copy(clock = c)) } }
                }
            }
            Section("Farba")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Accents.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(c)
                            .then(if (i == theme.accent) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                            .clickable { onChange(theme.copy(accent = i)) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("+ Nová téma", false, onNew)
                Pill("Duplikovať", false, onDuplicate)
                if (canDelete) Pill("Zmazať", false, onDelete)
                Pill("Hotovo", true, onClose)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(text.uppercase(), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Overlay(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xF20A0C10))
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(
                Icons.Rounded.Close, "Zavrieť", tint = Color.White,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose).padding(8.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}
