package com.noxproject.noxvault.ui

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.noxproject.noxvault.BuildConfig
import com.noxproject.noxvault.R
import com.noxproject.noxvault.data.IntruderKind
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.data.vault.VaultStore
import com.noxproject.noxvault.ui.theme.NoxColors
import com.noxproject.noxvault.util.BiometricHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Counts taps inside a time window (used for the hidden 10-taps-in-5-seconds trigger). */
class TapCounter(private val needed: Int = 10, private val windowMs: Long = 5_000) {
    private val times = ArrayDeque<Long>()

    /** Returns true when the secret trigger has just been completed. */
    fun tap(): Boolean {
        val now = SystemClock.elapsedRealtime()
        times.addLast(now)
        while (times.isNotEmpty() && now - times.first() > windowMs) times.removeFirst()
        if (times.size >= needed) {
            times.clear()
            return true
        }
        return false
    }
}

/**
 * The app's lock screen: PIN pad + fingerprint, "Forgot PIN?" sheet (recovery key / security question)
 * and the hidden 10-tap device-lock fallback. Used for Nox Vault itself and for locked apps.
 */
@Composable
fun PinLockScreen(
    prefs: SecurePrefs,
    activity: FragmentActivity,
    subtitle: String?,
    targetName: String,
    onUnlocked: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val pinLen = remember { prefs.pinLength }

    var entered by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var remaining by remember { mutableLongStateOf(prefs.lockoutRemainingMs()) }
    var showForgot by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var fpFailures by remember { mutableIntStateOf(0) }
    val headerTaps = remember { TapCounter() }

    val fingerprintOk = remember { prefs.fingerprintEnabled && BiometricHelper.canUseFingerprint(activity) }

    fun startFingerprint() {
        if (!fingerprintOk || prefs.lockoutRemainingMs() > 0) return
        BiometricHelper.promptFingerprint(
            activity = activity,
            title = "Unlock",
            subtitle = subtitle,
            onSuccess = {
                prefs.registerSuccess()
                onUnlocked()
            },
            onRejected = {
                fpFailures++
                if (fpFailures % 3 == 0) prefs.logIntruder(IntruderKind.FINGERPRINT, targetName)
            },
            onClosed = { }
        )
    }

    fun startEmergency() {
        if (!prefs.deviceLockFallback) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (!BiometricHelper.canUseDeviceCredential(activity)) {
            Toast.makeText(context, "Phone lock is not available.", Toast.LENGTH_SHORT).show()
            return
        }
        prefs.logIntruder(IntruderKind.FALLBACK_OPENED, targetName)
        BiometricHelper.promptDeviceCredential(
            activity = activity,
            title = "Verify it's you",
            onSuccess = {
                showForgot = false
                resetting = true
            },
            onClosed = { }
        )
    }

    // Live countdown while locked out.
    LaunchedEffect(remaining > 0) {
        while (remaining > 0) {
            delay(250)
            remaining = prefs.lockoutRemainingMs()
        }
        if (message?.startsWith("Too many") == true) message = null
    }

    // Offer fingerprint straight away.
    LaunchedEffect(Unit) { startFingerprint() }

    fun submit(pin: String) {
        if (busy) return
        if (prefs.lockoutRemainingMs() > 0) {
            entered = ""
            remaining = prefs.lockoutRemainingMs()
            return
        }
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.Default) { prefs.verifyPin(pin) }
            busy = false
            entered = ""
            if (ok) {
                prefs.registerSuccess()
                onUnlocked()
            } else {
                prefs.registerFailure()
                prefs.logIntruder(IntruderKind.PIN, targetName)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                remaining = prefs.lockoutRemainingMs()
                message = if (remaining > 0) "Too many attempts." else "Wrong PIN. ${prefs.attemptsLeft()} attempts left."
            }
        }
    }

    fun press(digit: String) {
        if (remaining > 0 || busy) return
        if (entered.length >= pinLen) return
        entered += digit
        message = null
        if (entered.length == pinLen) submit(entered)
    }

    if (resetting) {
        ResetPinScreen(prefs, targetName, onDone = onUnlocked)
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.weight(1f))

            // Header icon: also the hidden trigger (10 taps in 5 s).
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(44.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { if (headerTaps.tap()) startEmergency() }
            )
            Spacer(Modifier.height(16.dp))
            Text("Enter PIN", color = NoxColors.Text, fontSize = 20.sp)
            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = NoxColors.Slate, fontSize = 14.sp)
            }
            Spacer(Modifier.height(24.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(pinLen) { i ->
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(if (i < entered.length) MaterialTheme.colorScheme.primary else NoxColors.Elevated)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            val text = when {
                remaining > 0 -> "Try again in ${(remaining + 999) / 1000} s"
                else -> message ?: ""
            }
            Text(
                text,
                color = NoxColors.Danger,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.height(20.dp)
            )
            Spacer(Modifier.height(16.dp))

            Keypad(
                enabled = remaining <= 0,
                showFingerprint = fingerprintOk,
                onDigit = ::press,
                onBackspace = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
                onFingerprint = ::startFingerprint
            )

            Spacer(Modifier.height(20.dp))
            Text(
                "Forgot PIN?",
                color = NoxColors.Slate,
                fontSize = 13.sp,
                modifier = Modifier
                    .clickable { showForgot = true }
                    .padding(12.dp)
            )
            Spacer(Modifier.weight(1f))
        }

        if (showForgot) {
            ForgotPanel(
                prefs = prefs,
                targetName = targetName,
                onClose = { showForgot = false },
                onVerified = {
                    showForgot = false
                    resetting = true
                },
                onSecretTrigger = ::startEmergency
            )
        }
    }
}

@Composable
private fun Keypad(
    enabled: Boolean,
    showFingerprint: Boolean,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onFingerprint: () -> Unit
) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                row.forEach { d -> KeyButton(label = d, enabled = enabled, onClick = { onDigit(d) }) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            if (showFingerprint) {
                KeyButton(enabled = enabled, onClick = onFingerprint, content = {
                    Icon(
                        painterResource(R.drawable.ic_fingerprint),
                        contentDescription = "Use fingerprint",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                })
            } else {
                Spacer(Modifier.size(72.dp))
            }
            KeyButton(label = "0", enabled = enabled, onClick = { onDigit("0") })
            KeyButton(label = "⌫", enabled = true, onClick = onBackspace)
        }
    }
}

@Composable
private fun KeyButton(
    label: String? = null,
    enabled: Boolean,
    onClick: () -> Unit,
    content: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(NoxColors.Card)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (content != null) content()
        else Text(label.orEmpty(), color = if (enabled) NoxColors.Text else NoxColors.Slate, fontSize = 26.sp)
    }
}

/** Bottom sheet drawn inside the same window (so FLAG_SECURE covers it). */
@Composable
private fun ForgotPanel(
    prefs: SecurePrefs,
    targetName: String,
    onClose: () -> Unit,
    onVerified: () -> Unit,
    onSecretTrigger: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val hasQuestion = remember { prefs.securityQuestion != null }
    var useQuestion by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var remaining by remember { mutableLongStateOf(prefs.lockoutRemainingMs()) }
    var busy by remember { mutableStateOf(false) }
    val versionTaps = remember { TapCounter() }

    LaunchedEffect(remaining > 0) {
        while (remaining > 0) {
            delay(250)
            remaining = prefs.lockoutRemainingMs()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xCC000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(NoxColors.Elevated)
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Reset PIN", color = NoxColors.Text, fontSize = 18.sp)

            if (hasQuestion) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeChip("Recovery key", !useQuestion) { useQuestion = false; input = ""; error = null }
                    ModeChip("Security question", useQuestion) { useQuestion = true; input = ""; error = null }
                }
            }

            if (useQuestion) {
                Text(prefs.securityQuestion.orEmpty(), color = NoxColors.Text, fontSize = 14.sp)
                NoxTextField(
                    label = "Your answer",
                    value = input,
                    onValueChange = { input = it; error = null }
                )
            } else {
                Text(
                    "Enter the 12-character recovery key you saved during setup.",
                    color = NoxColors.Slate, fontSize = 13.sp
                )
                NoxTextField(
                    label = "XXXX-XXXX-XXXX",
                    value = input,
                    onValueChange = { v ->
                        val clean = SecurePrefs.normalizeKey(v).take(12)
                        input = SecurePrefs.formatKey(clean)
                        error = null
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                )
            }

            val status = when {
                remaining > 0 -> "Too many attempts. Try again in ${(remaining + 999) / 1000} s"
                else -> error
            }
            if (status != null) Text(status, color = NoxColors.Danger, fontSize = 13.sp)

            PrimaryButton(
                text = "Verify",
                enabled = input.isNotBlank() && remaining <= 0 && !busy
            ) {
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        if (useQuestion) prefs.verifySecurityAnswer(input) else prefs.verifyRecoveryKey(input)
                    }
                    busy = false
                    if (ok) {
                        prefs.registerSuccess()
                        onVerified()
                    } else {
                        prefs.registerFailure()
                        prefs.logIntruder(IntruderKind.RECOVERY, targetName)
                        remaining = prefs.lockoutRemainingMs()
                        error = if (useQuestion) "That answer doesn't match." else "That key doesn't match."
                    }
                }
            }

            // Version label: the second hidden trigger (10 taps in 5 s).
            Text(
                "Nox Vault v${BuildConfig.VERSION_NAME}",
                color = Color(0xFF3A3A3A),
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { if (versionTaps.tap()) onSecretTrigger() }
                    .padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.primary else NoxColors.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text, color = if (selected) Color.Black else NoxColors.Text, fontSize = 13.sp)
    }
}

/** Shown after recovery verification or the device-lock fallback succeeded. */
@Composable
private fun ResetPinScreen(prefs: SecurePrefs, targetName: String, onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("Set a new PIN", color = NoxColors.Text, fontSize = 20.sp)
            Spacer(Modifier.height(6.dp))
            Text("Your locked apps stay locked.", color = NoxColors.Slate, fontSize = 13.sp)
            Spacer(Modifier.height(20.dp))
            PinSetupForm(buttonText = "Save new PIN") { pin ->
                prefs.setPin(pin)
                // The Photo Vault keeps its old PIN wrap; recovery can never open it.
                if (VaultStore.get(ctx).isSetUp()) prefs.vaultPinStale = true
                prefs.registerSuccess()
                prefs.logIntruder(IntruderKind.PIN_RESET, targetName)
                onDone()
            }
        }
    }
}
