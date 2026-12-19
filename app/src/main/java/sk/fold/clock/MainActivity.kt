package sk.fold.clock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_AUTO = "auto"
        const val EXTRA_HINGE = "hinge"
        @Volatile var visible = false
    }

    override fun onResume() { super.onResume(); visible = true; wakeRefresh() }
    override fun onPause() { visible = false; idle.removeCallbacks(goLow); super.onPause() }

    // úspora batérie: keď sa displeja nikto nedotýka, prepne na najnižšiu obnovovaciu frekvenciu
    private val idle = android.os.Handler(android.os.Looper.getMainLooper())
    private var low = false
    private val goLow = Runnable { setRefresh(lowest = true) }

    private fun setRefresh(lowest: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val d = display ?: return
        val cur = d.mode
        val modeId = if (lowest) d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .minByOrNull { it.refreshRate }?.modeId ?: 0 else 0
        window.attributes = window.attributes.apply {
            preferredDisplayModeId = modeId
            preferredRefreshRate = if (lowest) d.supportedModes.minOf { it.refreshRate } else 0f
        }
        low = lowest
    }

    private fun wakeRefresh() {
        if (low) setRefresh(lowest = false)
        idle.removeCallbacks(goLow)
        idle.postDelayed(goLow, 15_000)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) wakeRefresh()
        return super.dispatchTouchEvent(ev)
    }

    private var autoLaunched = false
    private val unplug = object : BroadcastReceiver() {
        // spustené automaticky pri nabíjaní: po odpojení sa samo zavrie
        override fun onReceive(c: Context, i: Intent) { if (autoLaunched) finish() }
    }

    // spustené pootvorením: zavrie sa po úplnom otvorení, zatvorení alebo otočení na výšku
    private var hingeLaunched = false
    private var launchedAt = 0L
    private var wasLandscape = false
    private val hinge by lazy { HingeWatcher(this) { onHinge() } }

    private fun graceOver() = android.os.SystemClock.elapsedRealtime() - launchedAt > 2000

    private fun setLaunch(i: Intent) {
        getSystemService(android.app.NotificationManager::class.java)?.cancel(AutoStartService.LAUNCH_NOTIF)
        autoLaunched = i.getBooleanExtra(EXTRA_AUTO, false)
        hingeLaunched = i.getBooleanExtra(EXTRA_HINGE, false)
        launchedAt = android.os.SystemClock.elapsedRealtime()
        wasLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (hingeLaunched) hinge.start() else hinge.stop()
    }

    private fun onHinge() {
        if (!hingeLaunched || !graceOver()) return
        val a = hinge.angle
        // zatvorený (0° a vnútorný displej zhasol) alebo úplne otvorený
        if ((a in 0f..1f && !Device.innerDisplayOn(this)) || a >= 179f) finish()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (hingeLaunched && graceOver() && wasLandscape && newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) finish()
        if (landscape) wasLandscape = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        setLaunch(intent)
    }

    override fun onDestroy() {
        hinge.stop()
        runCatching { unregisterReceiver(unplug) }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setLaunch(intent)
        registerReceiver(unplug, IntentFilter(Intent.ACTION_POWER_DISCONNECTED))
        AutoStartService.sync(this)
        setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val layout = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this)
        lifecycleScope.launch {
            layout.collect { info ->
                val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                if (hingeLaunched && graceOver() && f?.state == FoldingFeature.State.FLAT) finish()
            }
        }
        val posture = layout.map { it.toPosture() }
        setContent {
            val p by posture.collectAsState(initial = Posture())
            ClockApp(
                posture = p,
                inDream = false,
                setBrightness = { b ->
                    window.attributes = window.attributes.apply { screenBrightness = b }
                },
                keepScreenOn = { on ->
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                },
            )
        }
    }
}

/** hingeFraction: kde je ohyb (0..1 výšky okna), ak je zariadenie pootvorené ako stojan. */
data class Posture(val tabletop: Boolean = false, val hingeFraction: Float = 0.5f)

fun WindowLayoutInfo.toPosture(): Posture {
    val f = displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() ?: return Posture()
    val tabletop = f.state == FoldingFeature.State.HALF_OPENED &&
        f.orientation == FoldingFeature.Orientation.HORIZONTAL
    return Posture(tabletop, 0.5f)
}
