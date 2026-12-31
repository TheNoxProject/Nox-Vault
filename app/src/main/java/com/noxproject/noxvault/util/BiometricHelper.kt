package com.noxproject.noxvault.util

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import javax.crypto.Cipher

object BiometricHelper {

    /** True while a system prompt is on screen, so activities don't tear themselves down underneath it. */
    @Volatile var busy: Boolean = false
        private set

    /** Clears a stuck flag (e.g. the prompt was dismissed without a callback). */
    fun reset() { busy = false }

    fun canUseFingerprint(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    fun canUseStrongFingerprint(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /** Photo Vault: STRONG biometric tied to a Keystore cipher. Cancel returns to the vault PIN field. */
    fun promptCrypto(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String,
        subtitle: String?,
        onSuccess: (Cipher) -> Unit,
        onRejected: () -> Unit,
        onClosed: () -> Unit
    ) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setNegativeButtonText("Use PIN")
            .setConfirmationRequired(false)
            .build()
        busy = true
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    busy = false
                    val c = result.cryptoObject?.cipher
                    if (c != null) onSuccess(c) else onClosed()
                }

                override fun onAuthenticationFailed() {
                    onRejected()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    busy = false
                    onClosed()
                }
            }
        )
        try {
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        } catch (e: Exception) {
            busy = false
            onClosed()
        }
    }

    fun canUseDeviceCredential(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) ==
            BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Default unlock: BIOMETRIC_WEAK only. There is deliberately NO "use phone PIN" button here;
     * the negative button just cancels back to the app's own PIN pad.
     */
    fun promptFingerprint(
        activity: FragmentActivity,
        title: String,
        subtitle: String?,
        onSuccess: () -> Unit,
        onRejected: () -> Unit,
        onClosed: () -> Unit
    ) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(BIOMETRIC_WEAK)
            .setNegativeButtonText("Cancel")
            .setConfirmationRequired(false)
            .build()
        show(activity, info, onSuccess, onRejected, onClosed)
    }

    /** Hidden emergency path (10-tap): the phone's own PIN / pattern / password. */
    fun promptDeviceCredential(
        activity: FragmentActivity,
        title: String,
        onSuccess: () -> Unit,
        onClosed: () -> Unit
    ) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        show(activity, info, onSuccess, {}, onClosed)
    }

    private fun show(
        activity: FragmentActivity,
        info: BiometricPrompt.PromptInfo,
        onSuccess: () -> Unit,
        onRejected: () -> Unit,
        onClosed: () -> Unit
    ) {
        busy = true
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    busy = false
                    onSuccess()
                }

                override fun onAuthenticationFailed() {
                    onRejected()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    busy = false
                    onClosed()
                }
            }
        )
        try {
            prompt.authenticate(info)
        } catch (e: Exception) {
            busy = false
            onClosed()
        }
    }
}
