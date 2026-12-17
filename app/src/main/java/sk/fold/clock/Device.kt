package sk.fold.clock

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.view.Display
import kotlin.math.max
import kotlin.math.min

object Device {
    /** Svieti veľký vnútorný displej (takmer štvorcový), nie úzky vonkajší? */
    fun innerDisplayOn(ctx: Context): Boolean {
        val d = ctx.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        if (d.state != Display.STATE_ON) return false
        val m = d.mode
        val w = m.physicalWidth.toFloat(); val h = m.physicalHeight.toFloat()
        if (w <= 0 || h <= 0) return false
        return min(w, h) / max(w, h) > 0.7f
    }

    fun locked(ctx: Context): Boolean {
        val km = ctx.getSystemService(KeyguardManager::class.java)
        val pm = ctx.getSystemService(PowerManager::class.java)
        return km?.isKeyguardLocked == true || pm?.isInteractive == false
    }

    fun usageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun fullScreenAllowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true

    private fun homePackages(ctx: Context): Set<String> =
        ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()

    /** Je navrchu plocha (launcher)? Bez prístupu k používaniu nevieme zistiť → povolíme. */
    fun homeInFront(ctx: Context): Boolean {
        if (!usageAccess(ctx)) return true
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return true
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(now - 6 * 3600_000L, now)
        val e = UsageEvents.Event()
        var last: String? = null
        val ignore = setOf(ctx.packageName, "com.android.systemui")
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.packageName !in ignore) last = e.packageName
        }
        last ?: return true
        return last in homePackages(ctx)
    }
}
