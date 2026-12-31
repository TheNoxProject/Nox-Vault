package com.noxproject.noxvault.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.noxproject.noxvault.MainActivity
import com.noxproject.noxvault.Session
import com.noxproject.noxvault.data.SecurePrefs
import com.noxproject.noxvault.ui.vault.VaultRoot

enum class Page { HOME, VAULT, SETTINGS, PERMISSIONS, SECURITY, DISGUISE, BEHAVIOR, APPEARANCE, INTRUDER, ABOUT }

/** Navigation host: two bottom tabs (App Lock, Vault) plus Settings and its sub-pages. */
@Composable
fun AppRoot(activity: MainActivity, prefs: SecurePrefs, onAccentChanged: (Int) -> Unit) {
    var page by remember { mutableStateOf(Page.HOME) }

    BackHandler(enabled = page != Page.HOME && page != Page.VAULT) {
        page = if (page == Page.SETTINGS) Page.HOME else Page.SETTINGS
    }

    val tabsVisible = (page == Page.HOME || page == Page.VAULT) && !Session.immersive

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).let { if (tabsVisible) it.consumeWindowInsets(WindowInsets.navigationBars) else it }) {
            when (page) {
                Page.HOME -> HomeScreen(
                    activity = activity,
                    prefs = prefs,
                    onOpenSettings = { page = Page.SETTINGS },
                    onOpenIntruderLog = { page = Page.INTRUDER }
                )

                Page.VAULT -> VaultRoot(
                    activity = activity,
                    prefs = prefs,
                    onExit = { page = Page.HOME },
                    onOpenSettings = { page = Page.SETTINGS }
                )

                else -> SettingsScreen(
                    activity = activity,
                    prefs = prefs,
                    page = page,
                    onNavigate = { page = it },
                    onAccentChanged = onAccentChanged
                )
            }
        }
        if (tabsVisible) {
            NoxTabBar(
                selected = if (page == Page.VAULT) Tab.VAULT else Tab.LOCK,
                onSelect = { t -> page = if (t == Tab.VAULT) Page.VAULT else Page.HOME }
            )
        }
    }
}
