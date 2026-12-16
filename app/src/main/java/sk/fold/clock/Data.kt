package sk.fold.clock

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

fun Context.has(perm: String) = ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

// ---------- Počasie (Open-Meteo, bez kľúča) ----------

data class HourFc(val hour: Int, val temp: Int, val code: Int)
data class Weather(
    val temp: Int, val code: Int, val isDay: Boolean, val max: Int, val min: Int,
    val hours: List<HourFc>, val place: String?, val fetched: Long,
)

object WeatherRepo {
    @Volatile var cached: Weather? = null

    suspend fun get(ctx: Context): Weather? = withContext(Dispatchers.IO) {
        cached?.let { if (System.currentTimeMillis() - it.fetched < 30 * 60_000) return@withContext it }
        if (!ctx.has(Manifest.permission.ACCESS_COARSE_LOCATION)) return@withContext cached
        val loc = location(ctx) ?: return@withContext cached
        runCatching { fetch(ctx, loc) }.getOrNull()?.also { cached = it } ?: cached
    }

    @SuppressLint("MissingPermission")
    private suspend fun location(ctx: Context): Location? {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val last = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 6 * 3600_000) return last
        if (Build.VERSION.SDK_INT >= 30) {
            val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
                .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
            if (provider != null) {
                val fresh = withTimeoutOrNull(15_000) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        runCatching {
                            lm.getCurrentLocation(provider, null, ctx.mainExecutor) { cont.resume(it) }
                        }.onFailure { cont.resume(null) }
                    }
                }
                if (fresh != null) return fresh
            }
        }
        return last
    }

    private fun fetch(ctx: Context, loc: Location): Weather {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f".format(Locale.US, loc.latitude, loc.longitude) +
            "&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code" +
            "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=2"
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 10_000; con.readTimeout = 10_000
        val json = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
        val cur = json.getJSONObject("current")
        val curTime = cur.getString("time").take(13) // "2026-12-16T12"
        val hourly = json.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val ht = hourly.getJSONArray("temperature_2m")
        val hc = hourly.getJSONArray("weather_code")
        var start = 0
        for (i in 0 until times.length()) if (times.getString(i).take(13) == curTime) { start = i; break }
        val hours = listOf(3, 6, 9).mapNotNull { d ->
            val i = start + d
            if (i < times.length()) HourFc(times.getString(i).substring(11, 13).toInt(), ht.getDouble(i).roundToInt(), hc.getInt(i)) else null
        }
        val daily = json.getJSONObject("daily")
        val place = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(ctx, Locale("sk", "SK")).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
                ?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
        }.getOrNull()
        return Weather(
            temp = cur.getDouble("temperature_2m").roundToInt(),
            code = cur.getInt("weather_code"),
            isDay = cur.optInt("is_day", 1) == 1,
            max = daily.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(),
            min = daily.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(),
            hours = hours, place = place, fetched = System.currentTimeMillis(),
        )
    }
}

fun weatherText(code: Int) = when (code) {
    0 -> "Jasno"
    1, 2 -> "Polojasno"
    3 -> "Zamračené"
    45, 48 -> "Hmla"
    in 51..57 -> "Mrholenie"
    in 61..67 -> "Dážď"
    in 71..77 -> "Sneženie"
    in 80..82 -> "Prehánky"
    85, 86 -> "Snehové prehánky"
    in 95..99 -> "Búrka"
    else -> ""
}

// ---------- Udalosti z kalendára ----------

data class Ev(val title: String, val begin: Long, val allDay: Boolean)

suspend fun loadEvents(ctx: Context): List<Ev> = withContext(Dispatchers.IO) {
    if (!ctx.has(Manifest.permission.READ_CALENDAR)) return@withContext emptyList()
    val now = System.currentTimeMillis()
    val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(b, now)
    ContentUris.appendId(b, now + 7L * 24 * 3600_000)
    val out = mutableListOf<Ev>()
    runCatching {
        ctx.contentResolver.query(
            b.build(),
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.END),
            null, null, CalendarContract.Instances.BEGIN + " ASC",
        )?.use { c ->
            while (c.moveToNext() && out.size < 5) {
                val end = c.getLong(3)
                if (end < now) continue
                out += Ev(c.getString(0) ?: "(bez názvu)", c.getLong(1), c.getInt(2) == 1)
            }
        }
    }
    out
}

// ---------- Hudba (aktívne prehrávanie) ----------

class MediaListener : NotificationListenerService()

fun mediaAccess(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

data class Track(val title: String, val artist: String, val art: Bitmap?, val playing: Boolean, val controller: MediaController)

fun currentTrack(ctx: Context): Track? {
    if (!mediaAccess(ctx)) return null
    val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return null
    val list = runCatching { msm.getActiveSessions(ComponentName(ctx, MediaListener::class.java)) }.getOrNull() ?: return null
    val c = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull() ?: return null
    val md = c.metadata ?: return null
    return Track(
        title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
        artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
        art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART),
        playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
        controller = c,
    )
}

// ---------- Fotky ----------

object Photos {
    fun list(ctx: Context): List<Uri> = (Settings.prefs(ctx).getString("photos", "") ?: "")
        .split('\n').filter { it.isNotBlank() }.map(Uri::parse)

    fun set(ctx: Context, uris: List<Uri>) {
        uris.forEach { runCatching { ctx.contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        Settings.prefs(ctx).edit().putString("photos", uris.joinToString("\n")).apply()
    }

    suspend fun decode(ctx: Context, uri: Uri, maxSide: Int = 1400): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1
            while (o.outWidth / (s * 2) >= maxSide || o.outHeight / (s * 2) >= maxSide) s *= 2
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
            }
        }.getOrNull()
    }
}
