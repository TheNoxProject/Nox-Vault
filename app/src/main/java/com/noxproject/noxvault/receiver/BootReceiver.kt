package com.noxproject.noxvault.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.service.AppLockService

/** Restarts protection after a reboot or an app update, if the user had it enabled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = SecurePrefs.get(context)
        if (prefs.onboardingDone && prefs.protectionEnabled) AppLockService.start(context)
    }
}
