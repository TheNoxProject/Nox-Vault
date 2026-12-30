package com.noxproject.noxvault.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

enum class Disguise(
    val alias: String,
    val label: String,
    val notifTitle: String,
    val notifText: String,
    val swatch: Long
) {
    NOX("alias.Nox", "Nox Vault", "Device Service", "System service running", 0xFF24282F),
    HOME("alias.Home", "Home", "Home", "Background sync ready", 0xFF3B4A5A),
    SYSTEM_SETTINGS("alias.SystemSettings", "System Settings", "System Settings", "System service running", 0xFF3A3D42),
    SIM_SETTINGS("alias.SimSettings", "SIM Settings", "SIM Settings", "SIM services active", 0xFF3E5244),
    MY_DEVICE("alias.MyDevice", "My Device", "My Device", "Background sync ready", 0xFF4A4338)
}

object DisguiseManager {
    private const val NAMESPACE = "com.noxproject.noxvault"

    private fun component(ctx: Context, d: Disguise) =
        ComponentName(ctx.packageName, "$NAMESPACE.${d.alias}")

    /**
     * Enables the chosen launcher alias first, then disables the other four,
     * so there is never a moment without a launcher icon.
     */
    fun apply(ctx: Context, chosen: Disguise) {
        val pm = ctx.packageManager
        pm.setComponentEnabledSetting(
            component(ctx, chosen),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        for (d in Disguise.entries) {
            if (d == chosen) continue
            pm.setComponentEnabledSetting(
                component(ctx, d),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
