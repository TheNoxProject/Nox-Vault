package com.noxproject.noxvault.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.noxproject.noxvault.MainActivity
import com.noxproject.noxvault.R
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.overlay.LockOverlayManager
import com.noxproject.noxvault.receiver.PackageAddedReceiver
import com.noxproject.noxvault.util.Packages
import com.noxproject.noxvault.util.Permissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight foreground service. Polls UsageStatsManager every 350 ms to see which app came to the
 * foreground, and completely suspends polling while the screen is off.
 */
class AppLockService : Service() {

    companion object {
        private const val CHANNEL_ID = "svc"
        private const val NOTIF_ID = 4101
        private const val POLL_MS = 350L
        const val ACTION_REFRESH = "com.noxproject.noxvault.REFRESH"

        @Volatile var running: Boolean = false
            private set

        /** Lets LockActivity tell the cover that the real lock screen is visible. */
        @Volatile var overlay: LockOverlayManager? = null
            private set

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, AppLockService::class.java))
            } catch (_: Exception) { }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, AppLockService::class.java))
        }

        /** Re-posts the notification after the disguise changed. */
        fun refreshNotification(ctx: Context) {
            if (!running) return
            try {
                ContextCompat.startForegroundService(
                    ctx, Intent(ctx, AppLockService::class.java).setAction(ACTION_REFRESH)
                )
            } catch (_: Exception) { }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Handler(Looper.getMainLooper())
    private val screenOn = MutableStateFlow(true)
    private var pollJob: Job? = null

    private lateinit var prefs: SecurePrefs
    private lateinit var usm: UsageStatsManager
    private lateinit var overlayMgr: LockOverlayManager

    private var neverLock: Set<String> = emptySet()
    private var transient: Set<String> = emptySet()
    private var current: String? = null
    private var lastReal: String? = null

    private var receiversRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_SCREEN_ON -> screenOn.value = true
            }
        }
    }
    private val packageReceiver = PackageAddedReceiver()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = SecurePrefs.get(this)
        usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        overlayMgr = LockOverlayManager(this)
        overlay = overlayMgr
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        running = true
        if (!receiversRegistered) registerReceivers()
        if (pollJob?.isActive != true) startPolling()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        pollJob?.cancel()
        scope.cancel()
        if (receiversRegistered) {
            try { unregisterReceiver(screenReceiver) } catch (_: Exception) { }
            try { unregisterReceiver(packageReceiver) } catch (_: Exception) { }
            receiversRegistered = false
        }
        main.post { overlayMgr.hide() }
        overlay = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notification

    private fun startInForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(CHANNEL_ID, "Background service", NotificationManager.IMPORTANCE_MIN).apply {
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(channel)
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    /** Title / text follow the active disguise, so it never says "App Locker". */
    private fun buildNotification(): Notification {
        val d = prefs.disguise
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_service)
            .setContentTitle(d.notifTitle)
            .setContentText(d.notifText)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .build()
    }

    // ------------------------------------------------------------------ receivers

    private fun registerReceivers() {
        val screen = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, screenReceiver, screen, ContextCompat.RECEIVER_NOT_EXPORTED)

        // PACKAGE_ADDED is not delivered to manifest receivers on Android 8+, so listen here.
        val pkg = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addDataScheme("package") }
        ContextCompat.registerReceiver(this, packageReceiver, pkg, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiversRegistered = true
    }

    private fun onScreenOff() {
        screenOn.value = false
        val rule = prefs.relockRule
        val last = lastReal
        current = null
        if (rule.graceMs > 0 && last != null) {
            LockState.onLeave(last, rule, System.currentTimeMillis())
        } else {
            LockState.clearAll()
        }
        main.post { overlayMgr.hide() }
    }

    // ------------------------------------------------------------------ polling

    private fun startPolling() {
        pollJob = scope.launch {
            neverLock = Packages.neverLock(applicationContext)
            transient = Packages.transient(applicationContext)
            var lastQuery = System.currentTimeMillis() - 2_000
            resolveForeground()?.let { onForeground(it) }

            while (isActive) {
                if (!screenOn.value) {
                    // Screen is off: the loop is fully suspended until the screen comes back.
                    screenOn.first { it }
                    lastQuery = System.currentTimeMillis() - 2_000
                    resolveForeground()?.let { onForeground(it) }
                }
                try {
                    if (Permissions.hasUsageAccess(applicationContext)) {
                        lastQuery = pollOnce(lastQuery)
                    }
                } catch (_: Exception) { }
                delay(POLL_MS)
            }
        }
    }

    /** Returns the timestamp to start the next query from. */
    private suspend fun pollOnce(from: Long): Long {
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        var latest: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (isResumed(e.eventType)) latest = e.packageName
        }
        if (latest != null && latest != current) onForeground(latest)
        return now - 200
    }

    @Suppress("DEPRECATION")
    private fun isResumed(type: Int) =
        type == UsageEvents.Event.ACTIVITY_RESUMED || type == UsageEvents.Event.MOVE_TO_FOREGROUND

    @Suppress("DEPRECATION")
    private fun isPaused(type: Int) =
        type == UsageEvents.Event.ACTIVITY_PAUSED || type == UsageEvents.Event.MOVE_TO_BACKGROUND

    /** Looks back a few minutes to find the app that is foreground right now (service start / wake). */
    private fun resolveForeground(): String? {
        if (!Permissions.hasUsageAccess(applicationContext)) return null
        val now = System.currentTimeMillis()
        return try {
            val events = usm.queryEvents(now - 10 * 60_000L, now)
            val e = UsageEvents.Event()
            val state = HashMap<String, Pair<Boolean, Long>>()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when {
                    isResumed(e.eventType) -> state[e.packageName] = true to e.timeStamp
                    isPaused(e.eventType) -> state[e.packageName] = false to e.timeStamp
                }
            }
            state.filter { it.value.first }.maxByOrNull { it.value.second }?.key
        } catch (_: Exception) { null }
    }

    // ------------------------------------------------------------------ decisions

    private suspend fun onForeground(pkg: String) {
        current = pkg
        val now = System.currentTimeMillis()
        val rule = prefs.relockRule

        if (pkg in transient) return

        val prev = lastReal
        if (prev != null && prev != pkg) LockState.onLeave(prev, rule, now)
        lastReal = pkg

        // Moved to a different app: the cover for the previous locked app is no longer needed.
        if (overlayMgr.target != null && overlayMgr.target != pkg) {
            withContext(Dispatchers.Main) { overlayMgr.hide() }
        }

        if (pkg in neverLock) return
        if (!prefs.isLocked(pkg)) return
        if (LockState.isUnlocked(pkg, rule, now)) return

        val label = Packages.label(applicationContext, pkg)
        val decoy = prefs.fakeCrash
        withContext(Dispatchers.Main) {
            LockState.lockActivityVisible = false
            overlayMgr.show(pkg, label, decoy)
        }
    }
}
