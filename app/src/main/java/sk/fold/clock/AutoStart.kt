package sk.fold.clock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Automatické spustenie Fold Clock:
 *  1. na nabíjačke a postavený na šírku (aj zložený, vonkajší displej),
 *  2. pootvorený v nastavenom uhle (napr. 30–45°) a položený na stole, aj bez nabíjačky.
 * Na spustenie z pozadia potrebuje povolenie „Zobrazenie nad aplikáciami“.
 */
class AutoStartService : Service(), SensorEventListener {
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private var settings = Settings()

    // nabíjanie
    private var charging = false
    private var launchedThisCharge = false
    private var landscapeSince = 0L

    // pánt
    private var hingeAngle = -1f
    private var hingeArmed = true // po spustení čaká, kým telefón opustí rozsah
    private var hingeSince = 0L
    private var lastG = FloatArray(3)
    private var still = false

    private var accOn = false

    private val powerRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> { charging = true; launchedThisCharge = false }
                Intent.ACTION_POWER_DISCONNECTED -> { charging = false; launchedThisCharge = false }
            }
            updateAcc()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings.load(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("auto", "Auto štart", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "auto")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Fold Clock je pripravený")
            .setContentText("Spustí sa sám, keď telefón položíš ako stolové hodiny")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        registerReceiver(powerRx, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
        })
        charging = isCharging(this)
        if (Build.VERSION.SDK_INT >= 30) sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        updateAcc()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        settings = Settings.load(this)
        if (!settings.autoStart && !settings.autoHinge) { stopSelf(); return START_NOT_STICKY }
        updateAcc()
        return START_STICKY
    }

    private fun hingeInRange() = hingeAngle >= 0 && hingeAngle in settings.hingeMin..settings.hingeMax

    /** akcelerometer beží len vtedy, keď je naň dôvod (šetrí batériu) */
    private fun updateAcc() {
        val want = (settings.autoStart && charging && !launchedThisCharge) ||
            (settings.autoHinge && hingeArmed && hingeInRange())
        if (want == accOn) return
        accOn = want
        val acc = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        if (want) sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI)
        else sensors.unregisterListener(this, acc)
        landscapeSince = 0L; hingeSince = 0L
    }

    override fun onSensorChanged(e: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        if (Build.VERSION.SDK_INT >= 30 && e.sensor.type == Sensor.TYPE_HINGE_ANGLE) {
            hingeAngle = e.values[0]
            HingeState.angle = hingeAngle
            if (!hingeInRange()) { hingeArmed = true; hingeSince = 0L }
            updateAcc()
            return
        }
        if (e.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
        // pokoj: zmena gravitácie medzi vzorkami je malá a dĺžka ≈ 9,8 (nikto s ním nehýbe)
        val d = abs(x - lastG[0]) + abs(y - lastG[1]) + abs(z - lastG[2])
        val mag = sqrt(x * x + y * y + z * z)
        still = d < 1.2f && abs(mag - 9.81f) < 1.5f
        lastG = floatArrayOf(x, y, z)

        // 1) nabíjačka + na šírku
        if (settings.autoStart && charging && !launchedThisCharge) {
            val landscape = abs(x) > 7f && abs(y) < 4f && abs(z) < 6f
            if (!landscape) landscapeSince = 0L
            else if (landscapeSince == 0L) landscapeSince = now
            else if (now - landscapeSince > 2500) { launchedThisCharge = true; launch(fromCharger = true) }
        }

        // 2) pootvorený v rozsahu a položený na stole (časť gravitácie ide cez displej)
        if (settings.autoHinge && hingeArmed && hingeInRange()) {
            val lying = abs(z) > 4f
            if (!(lying && still)) hingeSince = 0L
            else if (hingeSince == 0L) hingeSince = now
            else if (now - hingeSince >= 3000) { hingeArmed = false; launch(fromCharger = false) }
        }
        updateAcc()
    }

    private fun launch(fromCharger: Boolean) {
        if (MainActivity.visible) return
        if (!fromCharger && !power.isInteractive) return // v noci pri zhasnutom displeji nebudí
        runCatching {
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_AUTO, fromCharger))
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onDestroy() {
        runCatching { unregisterReceiver(powerRx) }
        sensors.unregisterListener(this)
        super.onDestroy()
    }

    companion object {
        fun isCharging(ctx: Context): Boolean {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
            return i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        }

        fun sync(ctx: Context) {
            val i = Intent(ctx, AutoStartService::class.java)
            val s = Settings.load(ctx)
            if (s.autoStart || s.autoHinge) runCatching { ctx.startForegroundService(i) }
            else ctx.stopService(i)
        }
    }
}

object HingeState { @Volatile var angle = -1f }

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) AutoStartService.sync(c)
    }
}
