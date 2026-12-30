package com.noxproject.noxvault.receiver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.noxproject.noxvault.R
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.util.Packages

/**
 * Auto-lock for newly installed apps (opt-in). Posts "Lock <app>?" with a Lock action.
 * Registered dynamically by AppLockService, because Android 8+ does not deliver PACKAGE_ADDED to manifest receivers.
 */
class PackageAddedReceiver : BroadcastReceiver() {

    companion object {
        private const val CHANNEL = "alerts"
        const val ACTION_LOCK = "com.noxproject.noxvault.LOCK_PKG"
        private const val EXTRA_PKG = "pkg"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_PACKAGE_ADDED -> handleAdded(ctx, intent)
            ACTION_LOCK -> handleLock(ctx, intent)
        }
    }

    private fun handleAdded(ctx: Context, intent: Intent) {
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg == ctx.packageName) return
        val prefs = SecurePrefs.get(ctx)
        if (!prefs.autoLockNew || !prefs.onboardingDone) return
        if (ctx.packageManager.getLaunchIntentForPackage(pkg) == null) return
        if (prefs.isLocked(pkg)) return

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Alerts", NotificationManager.IMPORTANCE_DEFAULT))

        val label = Packages.label(ctx, pkg)
        val lock = PendingIntent.getBroadcast(
            ctx, pkg.hashCode(),
            Intent(ctx, PackageAddedReceiver::class.java).setAction(ACTION_LOCK).putExtra(EXTRA_PKG, pkg),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_service)
            .setContentTitle("Lock $label?")
            .setContentText("A new app was installed.")
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "Lock", lock)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(pkg.hashCode(), n)
        } catch (_: SecurityException) { }
    }

    private fun handleLock(ctx: Context, intent: Intent) {
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: return
        SecurePrefs.get(ctx).setLocked(pkg, true)
        NotificationManagerCompat.from(ctx).cancel(pkg.hashCode())
    }
}
