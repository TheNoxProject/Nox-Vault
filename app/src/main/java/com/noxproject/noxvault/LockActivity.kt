package com.noxproject.noxvault

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.service.AppLockService
import com.noxproject.noxvault.service.LockState
import com.noxproject.noxvault.ui.PinLockScreen
import com.noxproject.noxvault.ui.theme.NoxTheme
import com.noxproject.noxvault.util.BiometricHelper

/** The real PIN / fingerprint screen shown on top of a locked app. Pure black, FLAG_SECURE, not in Recents. */
class LockActivity : FragmentActivity() {

    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_LABEL = "label"
    }

    private lateinit var prefs: SecurePrefs
    private var pkg by mutableStateOf("")
    private var label by mutableStateOf("")
    private var finishedByUnlock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        prefs = SecurePrefs.get(this)
        readTarget(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })

        setContent {
            NoxTheme(accentIndex = prefs.accent) {
                Surface(modifier = Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black) {
                    key(pkg) {
                        PinLockScreen(
                            prefs = prefs,
                            activity = this@LockActivity,
                            subtitle = "$label is locked",
                            targetName = label,
                            onUnlocked = {
                                if (pkg.isNotEmpty()) LockState.unlock(pkg)
                                finishedByUnlock = true
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTarget(intent)
    }

    private fun readTarget(i: Intent?) {
        pkg = i?.getStringExtra(EXTRA_PKG).orEmpty()
        label = i?.getStringExtra(EXTRA_LABEL).orEmpty().ifEmpty { "This app" }
    }

    override fun onResume() {
        super.onResume()
        AppLockService.overlay?.onLockActivityResumed() ?: run { LockState.lockActivityVisible = true }
    }

    override fun onStop() {
        super.onStop()
        LockState.lockActivityVisible = false
        // Leaving this screen without unlocking (Home, Recents, screen off) simply ends it.
        if (!finishedByUnlock && !BiometricHelper.busy && !isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        BiometricHelper.reset()
        super.onDestroy()
    }

    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(home) } catch (_: Exception) { }
        finish()
    }
}
