package sk.fold.clock

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build

/**
 * Samsung má viac senzorov pántu. Predvolený často hlási len 0 / 90 / 180°.
 * Sledujeme všetky kandidátske senzory a vyberieme ten, ktorý dáva plynulé hodnoty.
 */
class HingeWatcher(ctx: Context, private val onChange: () -> Unit) : SensorEventListener {
    class Entry(val sensor: Sensor) {
        var value = -1f
        var fine = false // videli sme hodnotu mimo 0/90/180 → presný senzor
        val seen = HashSet<Int>()
    }

    private val sm = ctx.getSystemService(SensorManager::class.java)
    val entries: List<Entry> = candidates(sm).map { Entry(it) }

    fun start() = entries.forEach { sm?.registerListener(this, it.sensor, SensorManager.SENSOR_DELAY_UI) }
    fun stop() = sm?.unregisterListener(this)

    /** najlepší senzor: presný, inak oficiálny senzor pántu */
    val best: Entry? get() = entries.firstOrNull { it.fine && it.value >= 0 }
        ?: entries.firstOrNull { isHingeType(it.sensor) && it.value >= 0 }
        ?: entries.firstOrNull { it.value >= 0 }

    val angle: Float get() = best?.value ?: -1f
    val coarse: Boolean get() = best?.fine == false

    /**
     * V rozsahu? Pri hrubom senzore (len 0/90/180) berieme „pootvorený“ (nie zatvorený a nie úplne otvorený)
     * ako v rozsahu, lebo presný uhol telefón nehlási.
     */
    fun inRange(min: Float, max: Float): Boolean {
        val b = best ?: return false
        if (b.value < 0) return false
        return if (b.fine) b.value in min..max else b.value > 1f && b.value < 179f
    }

    override fun onSensorChanged(e: SensorEvent) {
        val en = entries.firstOrNull { it.sensor == e.sensor } ?: return
        val v = e.values[0]
        en.value = v
        en.seen += v.toInt()
        val r = Math.round(v)
        if (r != 0 && r != 90 && r != 180 && v > 0f && v < 180f) en.fine = true
        onChange()
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    companion object {
        private val KEYWORDS = listOf("hinge", "angle", "fold", "hall", "posture", "flip")

        fun isHingeType(s: Sensor) = Build.VERSION.SDK_INT >= 30 && s.type == Sensor.TYPE_HINGE_ANGLE

        fun candidates(sm: SensorManager?): List<Sensor> {
            sm ?: return emptyList()
            val out = LinkedHashSet<Sensor>()
            if (Build.VERSION.SDK_INT >= 30) out += sm.getSensorList(Sensor.TYPE_HINGE_ANGLE)
            sm.getSensorList(Sensor.TYPE_ALL).filter { s ->
                val n = (s.name + " " + s.stringType).lowercase()
                KEYWORDS.any { it in n } && s.type != Sensor.TYPE_ACCELEROMETER && s.type != Sensor.TYPE_GYROSCOPE
            }.forEach { out += it }
            return out.toList()
        }
    }
}
