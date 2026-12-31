package com.noxproject.noxvault.ui.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.noxproject.noxvault.data.IntruderKind
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.data.vault.FingerprintKey
import com.noxproject.noxvault.data.vault.KeystoreLostException
import com.noxproject.noxvault.data.vault.VaultStore
import com.noxproject.noxvault.ui.GhostButton
import com.noxproject.noxvault.ui.PinField
import com.noxproject.noxvault.ui.PrimaryButton
import com.noxproject.noxvault.ui.theme.NoxColors
import com.noxproject.noxvault.util.BiometricHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val VAULT_TARGET = "Photo Vault"

/** Links a fingerprint to the (open) vault: one STRONG biometric prompt that wraps the vault key. */
fun enableVaultFingerprint(activity: FragmentActivity, vault: VaultStore, onDone: (Boolean) -> Unit) {
    if (!BiometricHelper.canUseStrongFingerprint(activity)) {
        onDone(false)
        return
    }
    val cipher = try { FingerprintKey.newEncryptCipher() } catch (e: Exception) {
        onDone(false)
        return
    }
    BiometricHelper.promptCrypto(
        activity = activity,
        cipher = cipher,
        title = "Link fingerprint to Photo Vault",
        subtitle = null,
        onSuccess = { c ->
            try {
                vault.storeFingerprintWrap(c)
                onDone(true)
            } catch (e: Exception) {
                vault.removeFingerprint()
                onDone(false)
            }
        },
        onRejected = { },
        onClosed = {
            FingerprintKey.delete()
            onDone(false)
        }
    )
}

/**
 * PIN or fingerprint prompt for the vault. Deliberately has NO "Forgot PIN?" link and NO hidden taps:
 * the recovery key, security question and phone-lock fallback can never open the vault.
 * Wrong attempts share the app-wide limiter and are written to the intruder log.
 */
@Composable
fun VaultAuthPanel(
    activity: FragmentActivity,
    prefs: SecurePrefs,
    vault: VaultStore,
    title: String,
    subtitle: String,
    onAuthenticated: (key: ByteArray, usedPin: String?) -> Unit,
    onCancel: (() -> Unit)?
) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var remaining by remember { mutableLongStateOf(prefs.lockoutRemainingMs()) }
    var busy by remember { mutableStateOf(false) }
    var fpFails by remember { mutableIntStateOf(0) }
    val fpLinked = remember { vault.fingerprintLinked() && BiometricHelper.canUseStrongFingerprint(activity) }

    LaunchedEffect(remaining > 0) {
        while (remaining > 0) {
            delay(250)
            remaining = prefs.lockoutRemainingMs()
        }
    }

    fun startFingerprint() {
        if (!fpLinked || remaining > 0) return
        val cipher = vault.fingerprintDecryptCipher()
        if (cipher == null) {
            error = "Your fingerprints changed, so fingerprint unlock for the vault is off. Use your PIN, then turn it on again in vault settings."
            return
        }
        BiometricHelper.promptCrypto(
            activity = activity,
            cipher = cipher,
            title = "Unlock Photo Vault",
            subtitle = null,
            onSuccess = { c ->
                val key = vault.unwrapFingerprint(c)
                if (key != null) {
                    prefs.registerSuccess()
                    onAuthenticated(key, null)
                } else error = "Fingerprint unlock failed. Use your PIN."
            },
            onRejected = {
                fpFails++
                if (fpFails % 3 == 0) prefs.logIntruder(IntruderKind.FINGERPRINT, VAULT_TARGET)
            },
            onClosed = { }
        )
    }

    LaunchedEffect(Unit) { startFingerprint() }

    fun submit() {
        if (busy || pin.length < 4) return
        if (prefs.lockoutRemainingMs() > 0) {
            remaining = prefs.lockoutRemainingMs()
            return
        }
        val entered = pin
        busy = true
        scope.launch {
            var lost = false
            val key = withContext(Dispatchers.Default) {
                try { vault.unwrapWithPin(entered) } catch (e: KeystoreLostException) { lost = true; null }
            }
            when {
                lost -> {
                    busy = false
                    error = "The vault key is missing on this phone (it may have been reset). Restore your backup after creating a new vault."
                }

                key != null -> {
                    prefs.registerSuccess()
                    busy = false
                    pin = ""
                    onAuthenticated(key, entered)
                }

                else -> {
                    // The new app PIN after a reset is not a vault PIN until it is linked: say so, don't count it.
                    val isNewPin = prefs.vaultPinStale && withContext(Dispatchers.Default) { prefs.verifyPin(entered) }
                    busy = false
                    pin = ""
                    if (isNewPin) {
                        error = "Your PIN was reset. The vault opens only with your old PIN or your fingerprint."
                    } else {
                        prefs.registerFailure()
                        prefs.logIntruder(IntruderKind.PIN, VAULT_TARGET)
                        remaining = prefs.lockoutRemainingMs()
                        error = if (remaining > 0) "Too many attempts." else "Wrong PIN. ${prefs.attemptsLeft()} attempts left."
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = NoxColors.Text, fontSize = 22.sp)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, color = NoxColors.Slate, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp)
        Spacer(Modifier.height(24.dp))
        PinField("PIN", pin) { pin = it; error = null }
        Spacer(Modifier.height(10.dp))
        val status = if (remaining > 0) "Try again in ${(remaining + 999) / 1000} s" else error
        if (status != null) {
            Text(status, color = NoxColors.Danger, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
        }
        PrimaryButton("Unlock", enabled = pin.length >= 4 && !busy && remaining <= 0) { submit() }
        if (fpLinked) GhostButton("Use fingerprint") { startFingerprint() }
        if (onCancel != null) GhostButton("Cancel") { onCancel() }
    }
}
