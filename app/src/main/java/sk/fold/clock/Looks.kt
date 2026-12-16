package sk.fold.clock

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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

/** Hotový vzhľad: buď dva widgety vedľa seba, alebo celoobrazovkové hodiny. */
data class Look(val name: String, val note: String, val left: Widget? = null, val right: Widget? = null, val clock: ClockStyle? = null) {
    fun apply(ctx: Context) {
        val p = Settings.prefs(ctx).edit()
        if (clock != null) p.putInt("page", 1 + clock.ordinal)
        else p.putInt("page", 0).putInt("stack_left", left!!.ordinal).putInt("stack_right", right!!.ordinal)
        p.commit()
    }
}

val Looks = listOf(
    Look("Prehľad", "Hodiny a počasie", Widget.Clock, Widget.Weather),
    Look("Plánovač", "Ručičky a kalendár", Widget.Analog, Widget.Calendar),
    Look("Môj deň", "Dátum a udalosti", Widget.Day, Widget.Events),
    Look("Hudba", "Hodiny a prehrávač", Widget.Clock, Widget.Media),
    Look("Galéria", "Fotky a hodiny", Widget.Photos, Widget.Clock),
    Look("Nabíjanie", "Ručičky a batéria", Widget.Analog, Widget.Battery),
    Look("Výrazné", "Veľké číslice", clock = ClockStyle.Bold),
    Look("Elegantné", "Pätkové písmo", clock = ClockStyle.Serif),
    Look("Neón", "Žiariace hodiny", clock = ClockStyle.Neon),
    Look("Ručičky", "Klasický ciferník", clock = ClockStyle.Analog),
    Look("Tenké", "Jemné číslice", clock = ClockStyle.Thin),
    Look("Stĺpec", "Hodiny nad minútami", clock = ClockStyle.Stack),
)

@Composable
fun LooksGallery(onPick: (Look) -> Unit, onClose: () -> Unit) {
    val pal = LocalPalette.current
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xF20A0C10))
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Vzhľady", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(
                Icons.Rounded.Close, "Zavrieť", tint = Color.White,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClose).padding(8.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(GridCells.Adaptive(260.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(Looks) { look ->
                Column(Modifier.clip(RoundedCornerShape(20.dp)).clickable { onPick(look) }) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(20.dp))
                            .background(Color.Black).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                            .padding(10.dp),
                    ) {
                        LookPreview(look)
                        // zachytí dotyky, aby sa náhľad neovládal
                        Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null) { onPick(look) })
                    }
                    Text(look.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
                    Text(look.note, color = pal.dim, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun LookPreview(look: Look) {
    val pal = LocalPalette.current
    if (look.clock != null) {
        FullClock(look.clock, LocalNow.current, LocalSettings.current, pal.main, pal.accent)
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).fillMaxHeight()) { WidgetContent(look.left!!) }
        Box(Modifier.weight(1f).fillMaxHeight()) { WidgetContent(look.right!!) }
    }
}
