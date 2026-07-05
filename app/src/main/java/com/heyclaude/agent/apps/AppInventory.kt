package com.heyclaude.agent.apps

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process

data class InstalledApp(val label: String, val packageName: String)

sealed interface OpenAppResult {
    data class Opened(val packageName: String) : OpenAppResult
    data class AppNotFound(val query: String) : OpenAppResult
}

/** Lists installed (launchable) apps, detects recently-running apps, and opens apps by package. */
class AppInventory(context: Context) {

    private val appContext = context.applicationContext
    private val pm: PackageManager = appContext.packageManager

    /** All launchable apps installed on the device (requires QUERY_ALL_PACKAGES). */
    fun launchableApps(): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                InstalledApp(info.loadLabel(pm).toString(), pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** Whether the user has granted Usage Access (needed to read recently-running apps). */
    fun hasUsageAccess(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), appContext.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Apps used in the last [windowMs] (i.e. currently/recently running), most-recent first.
     * Empty if Usage Access isn't granted. [nowMs] should be System.currentTimeMillis().
     */
    fun recentApps(nowMs: Long, windowMs: Long = 10 * 60_000L, limit: Int = 12): List<InstalledApp> {
        if (!hasUsageAccess()) return emptyList()
        val usm = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, nowMs - windowMs, nowMs)
            ?: return emptyList()
        return stats
            .filter { it.lastTimeUsed >= nowMs - windowMs && it.totalTimeInForeground > 0 }
            .sortedByDescending { it.lastTimeUsed }
            .distinctBy { it.packageName }
            .take(limit)
            .map { InstalledApp(labelFor(it.packageName), it.packageName) }
    }

    fun openApp(packageName: String): OpenAppResult {
        val launch = pm.getLaunchIntentForPackage(packageName)
            ?: return OpenAppResult.AppNotFound(packageName)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(launch)
        return OpenAppResult.Opened(packageName)
    }

    private fun labelFor(pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }
}
