package com.noxproject.noxvault.data

enum class RelockRule(val graceMs: Long, val title: String, val subtitle: String) {
    IMMEDIATE(0, "Immediately", "Locks again the moment you leave the app"),
    SCREEN_OFF(0, "After screen off", "Stays unlocked until the screen turns off"),
    GRACE_30(30_000, "After 30 seconds", "Grace period after you leave the app"),
    GRACE_60(60_000, "After 1 minute", "Grace period after you leave the app"),
    GRACE_300(300_000, "After 5 minutes", "Grace period after you leave the app")
}

enum class IntruderKind(val text: String) {
    PIN("wrong PIN"),
    FINGERPRINT("fingerprint not recognised"),
    RECOVERY("wrong recovery answer"),
    FALLBACK_OPENED("device-lock fallback opened"),
    PIN_RESET("PIN was reset")
}

data class IntruderEntry(val time: Long, val target: String, val kind: IntruderKind)
