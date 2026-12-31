package com.noxproject.noxvault.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.fragment.app.FragmentActivity
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.service.AppLockService
import com.noxproject.noxvault.ui.theme.NoxColors
import com.noxproject.noxvault.util.AppEntry
import com.noxproject.noxvault.util.HealthCheck
import com.noxproject.noxvault.util.HealthIssue
import com.noxproject.noxvault.util.IssueFix
import com.noxproject.noxvault.util.Packages
import com.noxproject.noxvault.util.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    activity: FragmentActivity,
    prefs: SecurePrefs,
    onOpenSettings: () -> Unit,
    onOpenIntruderLog: () -> Unit,
    onOpenVault: () -> Unit
) {
    val ctx: Context = activity
    val locked = remember { mutableStateMapOf<String, Boolean>().apply { prefs.lockedPackages().forEach { put(it, true) } } }
    var query by remember { mutableStateOf("") }
    val tick = rememberResumeTick()

    val apps by produceState<List<AppEntry>>(emptyList()) {
        value = withContext(Dispatchers.IO) { Packages.launchableApps(ctx) }
    }

    fun setLocked(pkg: String, on: Boolean) {
        prefs.setLocked(pkg, on)
        if (on) locked[pkg] = true else locked.remove(pkg)
    }

    val shown = remember(apps, query) {
        apps.filter { it.pkg != Packages.SETTINGS_PKG && it.label.contains(query.trim(), ignoreCase = true) }
    }

    @Suppress("UNUSED_VARIABLE") val reread = tick
    val unseen = prefs.unseenIntruderCount()

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Nox Vault", color = NoxColors.Text, fontSize = 26.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = NoxColors.Text)
                }
            }
        }
        item { HealthCard(activity, prefs, lockedCount = locked.size, refreshKey = tick) }

        if (unseen > 0) {
            item {
                Spacer(Modifier.height(10.dp))
                NoxCard(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpenIntruderLog)) {
                    Text("$unseen new security event${if (unseen == 1) "" else "s"}", color = NoxColors.Warn, fontSize = 15.sp)
                    Text("Tap to see failed unlock attempts.", color = NoxColors.Slate, fontSize = 12.sp)
                }
            }
        }

        item {
            Spacer(Modifier.height(10.dp))
            NoxCard(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpenVault)) {
                Text("Photo Vault", color = NoxColors.Text, fontSize = 17.sp)
                Text(
                    "Encrypted photos and videos. Opens only with your PIN or fingerprint.",
                    color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp
                )
            }
        }

        item {
            Spacer(Modifier.height(10.dp))
            NoxCard {
                ToggleRow(
                    title = "Lock Android Settings",
                    subtitle = "Stops Force Stop and Uninstall from being used on Nox Vault. Keep your PIN safe.",
                    checked = locked[Packages.SETTINGS_PKG] == true,
                    onChange = { setLocked(Packages.SETTINGS_PKG, it) }
                )
            }
        }

        item {
            SectionLabel("Apps")
            NoxTextField("Search apps", query, { query = it })
            Spacer(Modifier.height(8.dp))
        }

        items(shown, key = { it.pkg }) { app ->
            AppRow(app, checked = locked[app.pkg] == true) { setLocked(app.pkg, it) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun AppRow(app: AppEntry, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(app.pkg)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            ToggleRow(title = app.label, checked = checked, onChange = onChange)
        }
    }
}

@Composable
private fun AppIcon(pkg: String) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            try {
                ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
            } catch (e: Exception) { null }
        }
    }
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))) {
        bmp?.let { Image(it, contentDescription = null, modifier = Modifier.size(40.dp)) }
    }
}

@Composable
private fun HealthCard(activity: FragmentActivity, prefs: SecurePrefs, lockedCount: Int, refreshKey: Int) {
    var issues by remember { mutableStateOf(HealthCheck.evaluate(activity, prefs)) }
    var running by remember { mutableStateOf(AppLockService.running) }

    // Re-check on resume and every couple of seconds (service state can change on its own).
    LaunchedEffect(refreshKey) {
        while (true) {
            issues = HealthCheck.evaluate(activity, prefs)
            running = AppLockService.running
            delay(2000)
        }
    }

    val critical = issues.filter { it.critical }
    NoxCard {
        if (critical.isEmpty()) {
            Text("Protection active", color = NoxColors.Sage, fontSize = 17.sp)
            Text(
                if (lockedCount == 0) "No apps are locked yet. Switch some on below."
                else "$lockedCount app${if (lockedCount == 1) "" else "s"} locked.",
                color = NoxColors.Slate, fontSize = 13.sp
            )
        } else {
            Text("Protection needs attention", color = NoxColors.Warn, fontSize = 17.sp)
        }
        issues.forEach { issue -> IssueRow(issue) { fix(activity, prefs, issue) } }
        if (!running && prefs.protectionEnabled && critical.isEmpty()) {
            Text("Starting the lock service…", color = NoxColors.Slate, fontSize = 12.sp)
        }
    }
}

@Composable
private fun IssueRow(issue: HealthIssue, onFix: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(issue.title, color = if (issue.critical) NoxColors.Warn else NoxColors.Text, fontSize = 14.sp)
            Text(issue.detail, color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp)
        }
        GhostButton("Fix", onClick = onFix)
    }
}

private fun fix(activity: FragmentActivity, prefs: SecurePrefs, issue: HealthIssue) {
    when (issue.fix) {
        IssueFix.ENABLE_PROTECTION -> {
            prefs.protectionEnabled = true
            AppLockService.start(activity)
        }
        IssueFix.USAGE_ACCESS -> Permissions.launch(activity, Permissions.usageIntent(activity))
        IssueFix.OVERLAY -> Permissions.launch(activity, Permissions.overlayIntent(activity))
        IssueFix.START_SERVICE -> AppLockService.start(activity)
        IssueFix.BATTERY -> Permissions.launch(activity, Permissions.batteryIntent(activity))
        IssueFix.NOTIFICATIONS -> Permissions.launch(activity, Permissions.notificationSettingsIntent(activity))
    }
}
