package com.noxproject.noxvault.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.noxproject.noxvault.BuildConfig
import com.noxproject.noxvault.MainActivity
import com.noxproject.noxvault.data.IntruderEntry
import com.noxproject.noxvault.data.IntruderKind
import com.noxproject.noxvault.data.RelockRule
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.data.vault.VaultStore
import com.noxproject.noxvault.receiver.NoxDeviceAdminReceiver
import com.noxproject.noxvault.service.AppLockService
import com.noxproject.noxvault.ui.theme.NoxAccentNames
import com.noxproject.noxvault.ui.theme.NoxAccents
import com.noxproject.noxvault.ui.theme.NoxColors
import com.noxproject.noxvault.util.BiometricHelper
import com.noxproject.noxvault.util.Disguise
import com.noxproject.noxvault.util.DisguiseManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(
    activity: MainActivity,
    prefs: SecurePrefs,
    page: Page,
    onNavigate: (Page) -> Unit,
    onAccentChanged: (Int) -> Unit
) {
    val back = { onNavigate(if (page == Page.SETTINGS) Page.HOME else Page.SETTINGS) }
    val title = when (page) {
        Page.PERMISSIONS -> "Permissions"
        Page.SECURITY -> "Security & Recovery"
        Page.DISGUISE -> "Disguise & Decoy"
        Page.BEHAVIOR -> "Behavior & Relock"
        Page.APPEARANCE -> "Appearance"
        Page.INTRUDER -> "Intruder log"
        Page.ABOUT -> "About"
        else -> "Settings"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        PageHeader(title, back)
        when (page) {
            Page.PERMISSIONS -> NoxCard { PermissionsChecklist() }
            Page.SECURITY -> SecurityPage(activity, prefs)
            Page.DISGUISE -> DisguisePage(activity, prefs)
            Page.BEHAVIOR -> BehaviorPage(activity, prefs)
            Page.APPEARANCE -> AppearancePage(prefs, onAccentChanged)
            Page.INTRUDER -> IntruderPage(prefs)
            Page.ABOUT -> AboutPage()
            else -> SettingsMenu(prefs, onNavigate)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsMenu(prefs: SecurePrefs, go: (Page) -> Unit) {
    val unseen = prefs.unseenIntruderCount()
    NoxCard {
        ActionRow("Permissions", "Usage access, display over apps, battery") { go(Page.PERMISSIONS) }
        ActionRow("Security & Recovery", "PIN, fingerprint, recovery key, Device Admin") { go(Page.SECURITY) }
        ActionRow("Disguise & Decoy", "Launcher icon, fake crash screen") { go(Page.DISGUISE) }
        ActionRow("Behavior & Relock", "When apps lock again, new apps, protection") { go(Page.BEHAVIOR) }
        ActionRow("Appearance", "Accent colour") { go(Page.APPEARANCE) }
        ActionRow(
            "Intruder log", "Failed unlock attempts",
            trailing = if (unseen > 0) "$unseen new" else null
        ) { go(Page.INTRUDER) }
        ActionRow("About") { go(Page.ABOUT) }
    }
}

// ------------------------------------------------------------------------------------ security

private enum class SecuritySub { NONE, CHANGE_PIN, NEW_KEY, QUESTION }

@Composable
private fun SecurityPage(activity: FragmentActivity, prefs: SecurePrefs) {
    val scope = rememberCoroutineScope()
    var sub by remember { mutableStateOf(SecuritySub.NONE) }
    var fingerprint by remember { mutableStateOf(prefs.fingerprintEnabled) }
    var fallback by remember { mutableStateOf(prefs.deviceLockFallback) }
    var adminActive by remember { mutableStateOf(NoxDeviceAdminReceiver.isActive(activity)) }
    var newKey by remember { mutableStateOf<String?>(null) }
    var hasQuestion by remember { mutableStateOf(prefs.securityQuestion != null) }
    val tick = rememberResumeTick()
    LaunchedEffect(tick) { adminActive = NoxDeviceAdminReceiver.isActive(activity) }

    when (sub) {
        SecuritySub.CHANGE_PIN -> {
            NoxCard {
                Text("Change PIN", color = NoxColors.Text, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                PinGate(prefs) { oldPin ->
                    PinSetupForm("Save new PIN") { pin ->
                        prefs.setPin(pin)
                        // Keep the Photo Vault's PIN wrap in step (the old PIN is known right now).
                        scope.launch(Dispatchers.Default) { VaultStore.get(activity).onPinChanged(oldPin, pin, prefs) }
                        sub = SecuritySub.NONE
                    }
                }
            }
            GhostButton("Cancel") { sub = SecuritySub.NONE }
            return
        }

        SecuritySub.NEW_KEY -> {
            NoxCard {
                Text("New recovery key", color = NoxColors.Text, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                if (newKey == null) {
                    Text("This replaces your old key. The old one stops working.", color = NoxColors.Slate, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    PinGate(prefs) {
                        PrimaryButton("Generate new key") { newKey = prefs.generateRecoveryKey() }
                    }
                } else {
                    Text(
                        "Save this offline. Without internet, this is the only way to reset a forgotten PIN.",
                        color = NoxColors.Warn, fontSize = 13.sp, lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        newKey!!, color = NoxColors.Text, fontSize = 24.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth()
                    )
                    GhostButton("Copy") { copySensitive(activity, newKey!!) }
                    PrimaryButton("I saved it") { newKey = null; sub = SecuritySub.NONE }
                }
            }
            return
        }

        SecuritySub.QUESTION -> {
            var q by remember { mutableStateOf(prefs.securityQuestion.orEmpty()) }
            var a by remember { mutableStateOf("") }
            NoxCard {
                Text("Security question", color = NoxColors.Text, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                PinGate(prefs) {
                    NoxTextField("Question", q, { q = it })
                    Spacer(Modifier.height(8.dp))
                    NoxTextField("Answer", a, { a = it })
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton("Save", enabled = q.isNotBlank() && a.isNotBlank()) {
                        prefs.setSecurityQuestion(q, a)
                        hasQuestion = true
                        sub = SecuritySub.NONE
                    }
                    if (hasQuestion) {
                        GhostButton("Remove question") {
                            prefs.clearSecurityQuestion()
                            hasQuestion = false
                            sub = SecuritySub.NONE
                        }
                    }
                }
            }
            GhostButton("Cancel") { sub = SecuritySub.NONE }
            return
        }

        SecuritySub.NONE -> Unit
    }

    SectionLabel("Unlock")
    NoxCard {
        ActionRow("Change PIN", "4 to 6 digits") { sub = SecuritySub.CHANGE_PIN }
        ToggleRow(
            title = "Fingerprint unlock",
            subtitle = if (BiometricHelper.canUseFingerprint(activity)) "Uses the fingerprints saved on your phone."
            else "No fingerprint is set up on this phone.",
            checked = fingerprint,
            enabled = BiometricHelper.canUseFingerprint(activity),
            onChange = { fingerprint = it; prefs.fingerprintEnabled = it }
        )
    }

    SectionLabel("Recovery")
    NoxCard {
        ActionRow("Recovery key", "Create a new 12-character key") { sub = SecuritySub.NEW_KEY }
        ActionRow(
            "Security question",
            if (hasQuestion) "Set. Tap to change or remove." else "Optional second way to reset your PIN"
        ) { sub = SecuritySub.QUESTION }
        ToggleRow(
            title = "Emergency device-lock fallback",
            subtitle = "Lets your phone's own PIN, pattern or password reset the app PIN from the lock screen.",
            checked = fallback,
            onChange = { fallback = it; prefs.deviceLockFallback = it }
        )
    }

    SectionLabel("Device Admin")
    NoxCard {
        ToggleRow(
            title = "Block simple uninstall",
            subtitle = "Optional. Nox Vault works fully without it. It has no lock or wipe powers. " +
                "While on, the app can't be uninstalled until you switch it off here.",
            checked = adminActive,
            onChange = { on ->
                if (on) {
                    com.noxproject.noxvault.util.Permissions.launch(activity, NoxDeviceAdminReceiver.enableIntent(activity))
                } else {
                    NoxDeviceAdminReceiver.disable(activity)
                    adminActive = false
                }
            }
        )
    }

    SectionLabel("Good to know")
    Text(
        "If you ever get locked out of the phone itself, booting Android into Safe Mode turns off third-party services " +
            "and Device Admin. It is a last resort.",
        color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

/** Asks for the current PIN before showing sensitive controls. Shares the app-wide attempt limiter. */
@Composable
private fun PinGate(prefs: SecurePrefs, content: @Composable (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var verified by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    if (verified) {
        content(pin)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PinField("Current PIN", pin) { pin = it; error = null }
            if (error != null) Text(error!!, color = NoxColors.Danger, fontSize = 13.sp)
            PrimaryButton("Continue", enabled = pin.length >= 4) {
                val wait = prefs.lockoutRemainingMs()
                if (wait > 0) {
                    error = "Too many attempts. Try again in ${(wait + 999) / 1000} s."
                } else {
                    scope.launch {
                        val ok = withContext(Dispatchers.Default) { prefs.verifyPin(pin) }
                        if (ok) {
                            prefs.registerSuccess()
                            verified = true
                        } else {
                            prefs.registerFailure()
                            prefs.logIntruder(IntruderKind.PIN, "Settings")
                            pin = ""
                            error = "Wrong PIN."
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ disguise

@Composable
private fun DisguisePage(activity: MainActivity, prefs: SecurePrefs) {
    var current by remember { mutableStateOf(prefs.disguise) }
    var fakeCrash by remember { mutableStateOf(prefs.fakeCrash) }

    SectionLabel("Launcher icon")
    NoxCard {
        Disguise.entries.forEach { d ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        DisguiseManager.apply(activity, d)
                        prefs.disguise = d
                        current = d
                        AppLockService.refreshNotification(activity)
                        activity.updateTaskLabel()
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DisguiseIcon(d)
                Spacer(Modifier.width(14.dp))
                Text(d.label, color = NoxColors.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                if (d == current) Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 16.sp)
            }
        }
        Text(
            "Heads up: your launcher may close or refresh for a second when you switch.",
            color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp,
            modifier = Modifier.padding(top = 6.dp)
        )
    }

    SectionLabel("Fake crash decoy")
    NoxCard {
        ToggleRow(
            title = "Show \"App keeps stopping\" first",
            subtitle = "Locked apps show a plain crash dialog instead of the PIN pad. " +
                "Long-press OK, or tap the dialog title 3 times, to reveal the real lock screen.",
            checked = fakeCrash,
            onChange = { fakeCrash = it; prefs.fakeCrash = it }
        )
    }
}

// ------------------------------------------------------------------------------------ behavior

@Composable
private fun BehaviorPage(activity: FragmentActivity, prefs: SecurePrefs) {
    var rule by remember { mutableStateOf(prefs.relockRule) }
    var autoLock by remember { mutableStateOf(prefs.autoLockNew) }
    var protection by remember { mutableStateOf(prefs.protectionEnabled) }

    SectionLabel("Relock")
    NoxCard {
        RelockRule.entries.forEach { r ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { rule = r; prefs.relockRule = r }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(r.title, color = NoxColors.Text, fontSize = 15.sp)
                    Text(r.subtitle, color = NoxColors.Slate, fontSize = 12.sp)
                }
                if (r == rule) Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 16.sp)
            }
        }
    }

    SectionLabel("Protection")
    NoxCard {
        ToggleRow(
            title = "Protection on",
            subtitle = "Turn off to pause all app locking. It restarts after a reboot when on.",
            checked = protection,
            onChange = {
                protection = it
                prefs.protectionEnabled = it
                if (it) AppLockService.start(activity) else AppLockService.stop(activity)
            }
        )
        ToggleRow(
            title = "Ask to lock new apps",
            subtitle = "When an app is installed, a notification asks \"Lock <app>?\"",
            checked = autoLock,
            onChange = { autoLock = it; prefs.autoLockNew = it }
        )
    }
}

// ------------------------------------------------------------------------------------ appearance

@Composable
private fun AppearancePage(prefs: SecurePrefs, onAccentChanged: (Int) -> Unit) {
    var accent by remember { mutableStateOf(prefs.accent) }
    NoxCard {
        Text("Accent colour", color = NoxColors.Text, fontSize = 15.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            NoxAccents.forEachIndexed { i, c ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(if (i == accent) 2.dp else 0.dp, Color.White, CircleShape)
                            .clickable { accent = i; prefs.accent = i; onAccentChanged(i) }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(NoxAccentNames[i], color = NoxColors.Slate, fontSize = 10.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("The background is always pure black (#000000) to save power on AMOLED screens.", color = NoxColors.Slate, fontSize = 12.sp)
    }
}

// ------------------------------------------------------------------------------------ intruder log

private data class LogGroup(val target: String, val kind: IntruderKind, val count: Int, val lastTime: Long)

private fun group(entries: List<IntruderEntry>): List<LogGroup> {
    // entries are newest first; merge neighbours with the same app + kind within 10 minutes.
    val out = ArrayList<LogGroup>()
    for (e in entries) {
        val last = out.lastOrNull()
        if (last != null && last.target == e.target && last.kind == e.kind && last.lastTime - e.time < 10 * 60_000L) {
            out[out.lastIndex] = last.copy(count = last.count + 1)
        } else {
            out.add(LogGroup(e.target, e.kind, 1, e.time))
        }
    }
    return out
}

@Composable
private fun IntruderPage(prefs: SecurePrefs) {
    var entries by remember { mutableStateOf(prefs.intruderLog()) }
    LaunchedEffect(Unit) { prefs.markIntruderLogSeen() }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    NoxCard {
        if (entries.isEmpty()) {
            Text("Nothing here. No failed attempts have been recorded.", color = NoxColors.Slate, fontSize = 14.sp)
        } else {
            group(entries).forEach { g ->
                Column(Modifier.padding(vertical = 8.dp)) {
                    val what = if (g.count > 1) "${g.count} × ${g.kind.text}" else g.kind.text
                    Text("${g.target}: $what", color = NoxColors.Text, fontSize = 14.sp)
                    Text(fmt.format(Date(g.lastTime)), color = NoxColors.Slate, fontSize = 12.sp)
                }
            }
        }
    }
    Text(
        "Only app, time and type are saved. PINs you type are never stored, and no photos are taken. Latest 100 events are kept.",
        color = NoxColors.Slate, fontSize = 12.sp, lineHeight = 16.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
    )
    if (entries.isNotEmpty()) {
        GhostButton("Clear log") {
            prefs.clearIntruderLog()
            entries = emptyList()
        }
    }
}

// ------------------------------------------------------------------------------------ about

@Composable
private fun AboutPage() {
    NoxCard {
        Text("Nox Vault", color = NoxColors.Text, fontSize = 20.sp)
        Text("Version ${BuildConfig.VERSION_NAME} (beta)", color = NoxColors.Slate, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Text(
            "100% offline. This app declares no network permissions, has no analytics, ads or trackers, " +
                "and doesn't use an Accessibility Service.",
            color = NoxColors.Slate, fontSize = 13.sp, lineHeight = 18.sp
        )
    }
    Spacer(Modifier.height(36.dp))
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Developed by", color = NoxColors.Slate, fontSize = 11.sp)
        Text("Priyam Rai", color = Color.White, fontSize = 14.sp)
    }
}

/** Shows the real launcher icon of each disguise (adaptive icons are rendered through a bitmap). */
@Composable
private fun DisguiseIcon(d: Disguise) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val res = when (d) {
        Disguise.NOX -> com.noxproject.noxvault.R.mipmap.ic_nox
        Disguise.HOME -> com.noxproject.noxvault.R.mipmap.ic_home
        Disguise.SYSTEM_SETTINGS -> com.noxproject.noxvault.R.mipmap.ic_settings
        Disguise.SIM_SETTINGS -> com.noxproject.noxvault.R.mipmap.ic_sim
        Disguise.MY_DEVICE -> com.noxproject.noxvault.R.mipmap.ic_device
    }
    val bmp = remember(res) {
        try {
            androidx.core.content.ContextCompat.getDrawable(ctx, res)
                ?.let { it.toBitmap(144, 144).asImageBitmap() }
        } catch (e: Exception) { null }
    }
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(d.swatch))) {
        if (bmp != null) androidx.compose.foundation.Image(bmp, contentDescription = null, modifier = Modifier.size(44.dp))
    }
}
