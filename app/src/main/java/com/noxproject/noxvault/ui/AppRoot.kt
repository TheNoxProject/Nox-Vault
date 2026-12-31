package com.noxproject.noxvault.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.noxproject.noxvault.MainActivity
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.ui.vault.VaultRoot

enum class Page { HOME, VAULT, SETTINGS, PERMISSIONS, SECURITY, DISGUISE, BEHAVIOR, APPEARANCE, INTRUDER, ABOUT }

/** Tiny navigation host: Home, Settings and its sub-pages. */
@Composable
fun AppRoot(activity: MainActivity, prefs: SecurePrefs, onAccentChanged: (Int) -> Unit) {
    var page by remember { mutableStateOf(Page.HOME) }

    BackHandler(enabled = page != Page.HOME && page != Page.VAULT) {
        page = if (page == Page.SETTINGS) Page.HOME else Page.SETTINGS
    }

    when (page) {
        Page.HOME -> HomeScreen(
            activity = activity,
            prefs = prefs,
            onOpenSettings = { page = Page.SETTINGS },
            onOpenIntruderLog = { page = Page.INTRUDER },
            onOpenVault = { page = Page.VAULT }
        )

        Page.VAULT -> VaultRoot(activity = activity, prefs = prefs, onExit = { page = Page.HOME })

        else -> SettingsScreen(
            activity = activity,
            prefs = prefs,
            page = page,
            onNavigate = { page = it },
            onAccentChanged = onAccentChanged
        )
    }
}
