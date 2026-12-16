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
import android.os.SystemClock
import kotlin.math.abs

/**
 * Sleduje nabíjanie. Keď je telefón na nabíjačke a postavený na šírku (aj zložený, vonkajší displej),
 * spustí Fold Clock. Na spustenie z pozadia potrebuje povolenie „Zobrazenie nad aplikáciami“.
 */
class AutoStartService : Service(), SensorEventListener {
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private var listening = false
    private var launchedThisCharge = false
    private var landscapeSince = 0L

    private val power = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> { launchedThisCharge = false; listen(true) }
                Intent.ACTION_POWER_DISCONNECTED -> { launchedThisCharge = false; listen(false) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("auto", "Auto štart", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "auto")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Fold Clock čaká na nabíjačku")
            .setContentText("Polož telefón na šírku a pripoj nabíjačku")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        registerReceiver(power, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
        })
        listen(isCharging(this))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.load(this).autoStart) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        landscapeSince = 0L
        val acc = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        if (on) sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_NORMAL)
        else sensors.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (launchedThisCharge) return
        val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
        // na šírku a postavený: gravitácia ide hlavne po osi X
        val landscape = abs(x) > 7f && abs(y) < 4f && abs(z) < 6f
        val now = SystemClock.elapsedRealtime()
        if (!landscape) { landscapeSince = 0L; return }
        if (landscapeSince == 0L) { landscapeSince = now; return }
        if (now - landscapeSince > 2500) {
            launchedThisCharge = true
            listen(false)
            runCatching {
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_AUTO, true))
            }
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onDestroy() {
        runCatching { unregisterReceiver(power) }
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
            if (Settings.load(ctx).autoStart) runCatching { ctx.startForegroundService(i) }
            else ctx.stopService(i)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) AutoStartService.sync(c)
    }
}
