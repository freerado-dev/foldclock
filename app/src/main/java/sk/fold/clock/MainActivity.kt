package sk.fold.clock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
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
        @Volatile var visible = false
    }

    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    private var autoLaunched = false
    private val unplug = object : BroadcastReceiver() {
        // spustené automaticky pri nabíjaní: po odpojení sa samo zavrie
        override fun onReceive(c: Context, i: Intent) { if (autoLaunched) finish() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        autoLaunched = intent.getBooleanExtra(EXTRA_AUTO, false)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(unplug) }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoLaunched = intent.getBooleanExtra(EXTRA_AUTO, false)
        registerReceiver(unplug, IntentFilter(Intent.ACTION_POWER_DISCONNECTED))
        AutoStartService.sync(this)
        setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val posture = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this).map { it.toPosture() }
        setContent {
            val p by posture.collectAsState(initial = Posture())
            ClockApp(
                posture = p,
                inDream = false,
                setBrightness = { b ->
                    window.attributes = window.attributes.apply { screenBrightness = b }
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
