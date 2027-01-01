package com.noxproject.noxvault

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** UI session state for Nox Vault itself (self-lock). */
object Session {
    /** True only while the user has authenticated in this visit. Reset whenever the app leaves the screen. */
    var unlocked by mutableStateOf(false)

    /** True while a full-screen viewer is showing, so the bottom tabs hide. */
    var immersive by mutableStateOf(false)

    private var externalUntil = 0L

    /** Called right before opening a system settings screen, so returning from it doesn't force a re-login. */
    fun markExternalLaunch() {
        externalUntil = SystemClock.elapsedRealtime() + 90_000
    }

    fun shouldKeepUnlockedOnStop(): Boolean = SystemClock.elapsedRealtime() < externalUntil

    /** True if an "external trip" was started and its allowance has run out. */
    fun externalExpired(): Boolean = externalUntil != 0L && SystemClock.elapsedRealtime() > externalUntil

    fun clearExternalMark() {
        externalUntil = 0L
    }
}
