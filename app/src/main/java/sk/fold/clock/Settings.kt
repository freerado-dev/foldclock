package sk.fold.clock

import android.content.Context
import androidx.compose.ui.graphics.Color

enum class ClockStyle(val label: String) { Bold("Výrazné"), Analog("Ručičky"), Thin("Tenké"), Stack("Stĺpec"), Serif("Elegantné"), Neon("Neón") }
enum class NightMode(val label: String) { Auto("Auto"), On("Zapnutý"), Off("Vypnutý") } // Auto sa už nepoužíva

val Accents = listOf(
    Color(0xFF7FD6FF), // ľadová modrá
    Color(0xFFFFB86B), // jantár
    Color(0xFF9BE59B), // mätová
    Color(0xFFFF8FB1), // ružová
    Color(0xFFFFFFFF), // biela
)

/** page 0 = widgety vedľa seba, 1.. = celoobrazovkové hodiny (ClockStyle) */
data class Settings(
    val page: Int = 0,
    val accent: Int = 0,
    val use24h: Boolean = true,
    val seconds: Boolean = false,
    val night: NightMode = NightMode.Auto,
    val autoStart: Boolean = false,
    val battery: Boolean = true,
    val flip: Boolean = false,
    /** jas nočného režimu 0..1 */
    val nightLevel: Float = 0.4f,
    /** spustiť pri pootvorení (senzor pántu) */
    val autoHinge: Boolean = false,
    val hingeMin: Float = 30f,
    val hingeMax: Float = 45f,
    /** pri pootvorení spúšťať len z plochy (launcher) alebo zo zamknutej obrazovky */
    val onlyHome: Boolean = true,
    /** hodiny noci pre automatický nočný režim */
    val nightStart: Int = 22,
    val nightEnd: Int = 7,
    /** v noci zhasnúť displej po minúte bez dotyku */
    val nightOff: Boolean = true,
) {
    fun isNight(hour: Int) = if (nightStart <= nightEnd) hour in nightStart until nightEnd
        else hour >= nightStart || hour < nightEnd

    fun save(ctx: Context) = prefs(ctx).edit()
        .putInt("page", page).putInt("accent", accent).putBoolean("24h", use24h)
        .putBoolean("sec", seconds).putString("night", night.name).putBoolean("auto", autoStart)
        .putBoolean("batt", battery).putBoolean("flip", flip)
        .putFloat("nlevel", nightLevel).putBoolean("ahinge", autoHinge)
        .putFloat("hmin", hingeMin).putFloat("hmax", hingeMax)
        .putBoolean("onlyhome", onlyHome).putInt("nstart", nightStart).putInt("nend", nightEnd)
        .putBoolean("noff", nightOff).apply()

    companion object {
        fun prefs(ctx: Context) = ctx.getSharedPreferences("clock", Context.MODE_PRIVATE)
        fun load(ctx: Context): Settings {
            val p = prefs(ctx)
            return Settings(
                page = p.getInt("page", 0).coerceAtLeast(0),
                accent = p.getInt("accent", 0).coerceIn(0, Accents.size - 1),
                use24h = p.getBoolean("24h", true),
                seconds = p.getBoolean("sec", false),
                // nočný režim je len zapnutý/vypnutý a drží, kým ho používateľ nezruší (staré „Auto“ = zapnutý)
                night = when (p.getString("night", "Off")) { "On", "Auto" -> NightMode.On; else -> NightMode.Off },
                autoStart = p.getBoolean("auto", false),
                battery = p.getBoolean("batt", true),
                flip = p.getBoolean("flip", false),
                nightLevel = p.getFloat("nlevel", 0.4f).coerceIn(0f, 1f),
                autoHinge = p.getBoolean("ahinge", false),
                hingeMin = p.getFloat("hmin", 30f),
                hingeMax = p.getFloat("hmax", 45f),
                onlyHome = p.getBoolean("onlyhome", true),
                nightStart = p.getInt("nstart", 22).coerceIn(0, 23),
                nightEnd = p.getInt("nend", 7).coerceIn(0, 23),
                nightOff = p.getBoolean("noff", true),
            )
        }
    }
}
