package com.noxproject.noxvault

import android.app.ActivityManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.data.vault.VaultStore
import com.noxproject.noxvault.service.AppLockService
import com.noxproject.noxvault.ui.AppRoot
import com.noxproject.noxvault.ui.OnboardingScreen
import com.noxproject.noxvault.ui.noxBackdrop
import com.noxproject.noxvault.ui.PinLockScreen
import com.noxproject.noxvault.ui.theme.NoxTheme
import com.noxproject.noxvault.util.BiometricHelper

class MainActivity : FragmentActivity() {

    private lateinit var prefs: SecurePrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        // Anti-leak: no screenshots, screen recording or Recents thumbnail.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        prefs = SecurePrefs.get(this)

        setContent { NoxApp() }
    }

    /** FLAG_SECURE stays on everywhere, except while the vault is open and the user switched the screenshot block off. */
    fun applyWindowSecurity() {
        val vault = VaultStore.get(this)
        if (vault.isOpen && !vault.screenshotBlock) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onPause() {
        // Never leave a window unprotected while the app is going to the background (Recents thumbnail).
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        // The "I'm just opening a picker/settings" allowance only covers that one trip away.
        Session.clearExternalMark()
        VaultStore.get(this).releaseHold()
        applyWindowSecurity()
        updateTaskLabel()
        // A leftover cover (e.g. decoy) must never sit on top of Nox Vault itself.
        AppLockService.overlay?.hide()
        if (prefs.onboardingDone && prefs.protectionEnabled) AppLockService.start(this)
    }

    /** Recents title follows the disguise, so it never reveals the real app name. */
    @Suppress("DEPRECATION")
    fun updateTaskLabel() {
        setTaskDescription(ActivityManager.TaskDescription(prefs.disguise.label))
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) BiometricHelper.reset()
        if (!isChangingConfigurations && !BiometricHelper.busy) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            VaultStore.get(this).onAppStopped(pm.isInteractive)
        }
        if (!isChangingConfigurations && !BiometricHelper.busy && !Session.shouldKeepUnlockedOnStop()) {
            Session.unlocked = false
        }
    }

    @Composable
    private fun NoxApp() {
        var accent by remember { mutableIntStateOf(prefs.accent) }
        var onboarded by remember { mutableStateOf(prefs.onboardingDone) }

        NoxTheme(accentIndex = accent) {
            Surface(
                modifier = Modifier.fillMaxSize().noxBackdrop(com.noxproject.noxvault.ui.theme.NoxAccents[accent.coerceIn(0, 3)]),
                color = androidx.compose.ui.graphics.Color.Transparent
            ) {
                when {
                    !onboarded -> OnboardingScreen(
                        activity = this@MainActivity,
                        prefs = prefs,
                        onFinished = {
                            Session.unlocked = true
                            onboarded = true
                        }
                    )

                    !Session.unlocked -> PinLockScreen(
                        prefs = prefs,
                        activity = this@MainActivity,
                        subtitle = null,
                        targetName = "Nox Vault",
                        onUnlocked = {
                            Session.clearExternalMark()
                            Session.unlocked = true
                        }
                    )

                    else -> AppRoot(
                        activity = this@MainActivity,
                        prefs = prefs,
                        onAccentChanged = { accent = it }
                    )
                }
            }
        }
    }
}
