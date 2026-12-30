package com.noxproject.noxvault.util

import android.content.Context
import android.content.Intent
import android.view.inputmethod.InputMethodManager

data class AppEntry(val pkg: String, val label: String)

object Packages {
    const val SETTINGS_PKG = "com.android.settings"

    /** Phone / emergency call stack and system UI: never covered, so a locked phone can always call for help. */
    private val ALWAYS_SAFE = setOf(
        "android",
        "com.android.systemui",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.samsung.android.incallui"
    )

    @Suppress("DEPRECATION")
    fun homeLaunchers(ctx: Context): Set<String> {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet()
    }

    fun keyboards(ctx: Context): Set<String> = try {
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.enabledInputMethodList.map { it.packageName }.toSet()
    } catch (e: Exception) { emptySet() }

    /** Packages that must never be covered by the lock screen. */
    fun neverLock(ctx: Context): Set<String> =
        ALWAYS_SAFE + ctx.packageName + homeLaunchers(ctx) + keyboards(ctx)

    /** Packages whose appearance in the foreground is not "the user went to another app". */
    fun transient(ctx: Context): Set<String> =
        setOf("android", "com.android.systemui", ctx.packageName) + keyboards(ctx)

    fun label(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    @Suppress("DEPRECATION")
    fun launchableApps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val skip = neverLock(ctx)
        return pm.queryIntentActivities(i, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it !in skip }
            .map { AppEntry(it, label(ctx, it)) }
            .sortedBy { it.label.lowercase() }
    }
}
