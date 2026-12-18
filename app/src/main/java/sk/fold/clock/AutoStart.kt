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
    private val wake by lazy { power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "foldclock:hinge").apply { setReferenceCounted(false) } }
    private var settings = Settings()

    // nabíjanie
    private var charging = false
    private var launchedThisCharge = false
    private var landscapeSince = 0L

    // pánt
    private val hinge by lazy { HingeWatcher(this) { onHinge() } }
    private var hingeArmed = true // po spustení čaká, kým telefón opustí rozsah
    private var hingeSince = 0L
    private var lastG = FloatArray(3)
    private var still = false

    private var accOn = false
    private var inRangeSince = 0L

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
        hinge.start()
        getSystemService(android.hardware.display.DisplayManager::class.java)
            .registerDisplayListener(displayListener, android.os.Handler(mainLooper))
        updateAcc()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        settings = Settings.load(this)
        if (!settings.autoStart && !settings.autoHinge) { stopSelf(); return START_NOT_STICKY }
        updateAcc()
        return START_STICKY
    }

    /**
     * V rozsahu: presný/hrubý senzor pántu, alebo — keď hrubý senzor ešte hlási 0° —
     * už svieti veľký vnútorný displej, teda je Fold mierne pootvorený (cca od 20–30°).
     */
    private fun hingeInRange(): Boolean {
        if (hinge.inRange(settings.hingeMin, settings.hingeMax)) return true
        return hinge.coarse && hinge.angle in 0f..1f && Device.innerDisplayOn(this)
    }

    private val displayListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) { onHinge() }
    }

    private fun onHinge() {
        HingeState.angle = hinge.angle
        if (!hingeInRange()) { hingeArmed = true; hingeSince = 0L }
        updateAcc()
    }

    /** akcelerometer beží len vtedy, keď je naň dôvod (šetrí batériu) */
    private fun updateAcc() {
        val now = SystemClock.elapsedRealtime()
        val hingeWant = settings.autoHinge && hingeArmed && hingeInRange()
        if (hingeWant && inRangeSince == 0L) inRangeSince = now
        if (!hingeWant) inRangeSince = 0L
        // úspora: keď hodiny bežia, nič nesledujeme; v rozsahu sledujeme najviac 30 s
        val want = !MainActivity.visible && (
            (settings.autoStart && charging && !launchedThisCharge) ||
                (hingeWant && now - inRangeSince < 30_000))
        if (want == accOn) return
        accOn = want
        val acc = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        if (want) {
            // krátky wakelock, aby senzory bežali aj pri zhasnutej obrazovke
            runCatching { wake.acquire(8_000) }
            sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_NORMAL, 500_000)
        } else {
            sensors.unregisterListener(this, acc)
            runCatching { if (wake.isHeld) wake.release() }
        }
        landscapeSince = 0L; hingeSince = 0L
    }

    override fun onSensorChanged(e: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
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
        val locked = Device.locked(this)
        // pri pootvorení len z plochy (launcher) alebo zo zamknutej obrazovky, nie cez inú appku
        if (!fromCharger && settings.onlyHome && !locked && !Device.homeInFront(this)) return
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_AUTO, fromCharger)
            .putExtra(MainActivity.EXTRA_HINGE, !fromCharger)
        if (locked) {
            // zamknutý / zhasnutý displej: spustenie cez celoobrazovkové upozornenie (ako budík)
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("launch", "Spustenie hodín", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null); enableVibration(false)
            })
            val pi = PendingIntent.getActivity(this, 2, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = Notification.Builder(this, "launch")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Fold Clock")
                .setContentText("Stolové hodiny")
                .setCategory(Notification.CATEGORY_ALARM)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setTimeoutAfter(10_000)
                .build()
            runCatching { nm.notify(LAUNCH_NOTIF, n) }
        }
        runCatching { startActivity(i) }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onDestroy() {
        runCatching { unregisterReceiver(powerRx) }
        sensors.unregisterListener(this)
        hinge.stop()
        runCatching { getSystemService(android.hardware.display.DisplayManager::class.java).unregisterDisplayListener(displayListener) }
        runCatching { if (wake.isHeld) wake.release() }
        super.onDestroy()
    }

    companion object {
        const val LAUNCH_NOTIF = 2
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
