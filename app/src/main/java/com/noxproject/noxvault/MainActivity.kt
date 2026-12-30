package com.noxproject.noxvault

import android.app.ActivityManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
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
import com.noxproject.noxvault.service.AppLockService
import com.noxproject.noxvault.ui.AppRoot
import com.noxproject.noxvault.ui.OnboardingScreen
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

    override fun onResume() {
        super.onResume()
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
        if (!isChangingConfigurations && !BiometricHelper.busy && !Session.shouldKeepUnlockedOnStop()) {
            Session.unlocked = false
        }
    }

    @Composable
    private fun NoxApp() {
        var accent by remember { mutableIntStateOf(prefs.accent) }
        var onboarded by remember { mutableStateOf(prefs.onboardingDone) }

        NoxTheme(accentIndex = accent) {
            Surface(modifier = Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black) {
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
