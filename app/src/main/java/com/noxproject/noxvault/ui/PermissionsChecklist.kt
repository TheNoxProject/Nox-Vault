package com.noxproject.noxvault.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.noxproject.noxvault.ui.theme.NoxColors
import com.noxproject.noxvault.util.Permissions

/** Step-by-step permission checklist. Re-checks every time the user comes back from system settings. */
@Composable
fun PermissionsChecklist() {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    @Suppress("UNUSED_VARIABLE") val reread = tick
    val usage = Permissions.hasUsageAccess(ctx)
    val overlay = Permissions.hasOverlay(ctx)
    val battery = Permissions.batteryUnrestricted(ctx)
    val notif = Permissions.notificationsOn(ctx)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PermRow("1. Usage access", "Lets Nox Vault see which app is open.", usage) {
            Permissions.launch(ctx, Permissions.usageIntent(ctx))
        }
        PermRow("2. Display over other apps", "Lets the black cover appear over locked apps.", overlay) {
            Permissions.launch(ctx, Permissions.overlayIntent(ctx))
        }
        PermRow("3. Battery: Unrestricted", "Stops the phone from killing the service. Choose \"Unrestricted\" or \"Don't optimise\".", battery) {
            Permissions.launch(ctx, Permissions.batteryIntent(ctx))
        }
        PermRow("4. Notifications", "Optional. Needed only for \"Lock new app?\" prompts.", notif) {
            if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else Permissions.launch(ctx, Permissions.notificationSettingsIntent(ctx))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "If a permission is greyed out: open App info, tap ⋮ (top right) and choose \"Allow restricted settings\". " +
                "On Xiaomi, Oppo, Vivo, Realme or Samsung phones also allow Autostart / \"Never sleeping\" for this app.",
            color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp
        )
        GhostButton("Open App info") { Permissions.launch(ctx, Permissions.appInfoIntent(ctx)) }
    }
}

@Composable
private fun PermRow(title: String, detail: String, granted: Boolean, onGrant: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = NoxColors.Text, fontSize = 15.sp)
            Text(detail, color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (granted) {
            Text("✓ On", color = NoxColors.Sage, fontSize = 13.sp)
        } else {
            GhostButton("Grant", onClick = onGrant)
        }
    }
}

/** Increments every time the screen returns to the foreground (e.g. back from system settings). */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}
