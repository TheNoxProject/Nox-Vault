package com.noxproject.noxvault.service

import com.noxproject.noxvault.data.RelockRule

/** In-memory record of which apps are currently unlocked. Shared by the service and LockActivity (same process). */
object LockState {
    private val unlocked = HashSet<String>()
    private val leftAt = HashMap<String, Long>()

    @Volatile var lockActivityVisible: Boolean = false

    @Synchronized
    fun unlock(pkg: String) {
        unlocked.add(pkg)
        leftAt.remove(pkg)
    }

    @Synchronized
    fun isUnlocked(pkg: String, rule: RelockRule, now: Long): Boolean {
        if (pkg !in unlocked) return false
        val left = leftAt[pkg]
        if (rule.graceMs > 0 && left != null && now - left > rule.graceMs) {
            unlocked.remove(pkg)
            leftAt.remove(pkg)
            return false
        }
        leftAt.remove(pkg)
        return true
    }

    /** The user moved from [pkg] to a different app (or the screen turned off). */
    @Synchronized
    fun onLeave(pkg: String, rule: RelockRule, now: Long) {
        when {
            rule == RelockRule.IMMEDIATE -> unlocked.remove(pkg)
            rule.graceMs > 0 && pkg in unlocked -> leftAt[pkg] = now
        }
    }

    @Synchronized
    fun clearAll() {
        unlocked.clear()
        leftAt.clear()
    }
}
