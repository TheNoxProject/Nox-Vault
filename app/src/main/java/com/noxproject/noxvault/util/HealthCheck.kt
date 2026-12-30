package com.noxproject.noxvault.util

import android.content.Context
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.service.AppLockService

enum class IssueFix { ENABLE_PROTECTION, USAGE_ACCESS, OVERLAY, START_SERVICE, BATTERY, NOTIFICATIONS }

data class HealthIssue(val title: String, val detail: String, val fix: IssueFix, val critical: Boolean)

object HealthCheck {
    fun evaluate(ctx: Context, prefs: SecurePrefs): List<HealthIssue> {
        val out = ArrayList<HealthIssue>()
        if (!prefs.protectionEnabled) {
            out += HealthIssue("Protection is paused", "Locked apps are currently open to anyone.", IssueFix.ENABLE_PROTECTION, true)
        }
        if (!Permissions.hasUsageAccess(ctx)) {
            out += HealthIssue("Usage access is off", "Needed to see which app is open.", IssueFix.USAGE_ACCESS, true)
        }
        if (!Permissions.hasOverlay(ctx)) {
            out += HealthIssue("Display over other apps is off", "Needed to cover locked apps.", IssueFix.OVERLAY, true)
        }
        if (prefs.protectionEnabled && !AppLockService.running) {
            out += HealthIssue("Lock service is not running", "Your phone may have stopped it. Start it again.", IssueFix.START_SERVICE, true)
        }
        if (!Permissions.batteryUnrestricted(ctx)) {
            out += HealthIssue("Battery is restricted", "The phone may stop the service in the background.", IssueFix.BATTERY, false)
        }
        if (!Permissions.notificationsOn(ctx)) {
            out += HealthIssue("Notifications are off", "The service still runs, but prompts like \"Lock new app?\" are hidden.", IssueFix.NOTIFICATIONS, false)
        }
        return out
    }
}
