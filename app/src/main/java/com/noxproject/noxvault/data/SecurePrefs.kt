package com.noxproject.noxvault.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.noxproject.noxvault.util.Disguise
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore

/**
 * All settings and secrets. Backed by EncryptedSharedPreferences (AES-256, Keystore master key).
 * PIN / recovery key / security answer are stored only as salted hashes.
 */
class SecurePrefs private constructor(private val app: Context) {

    companion object {
        private const val FILE = "nox_secure_prefs"
        private const val MASTER_ALIAS = "_androidx_security_master_key_"
        private const val RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val MAX_LOG = 100

        @Volatile private var instance: SecurePrefs? = null

        fun get(ctx: Context): SecurePrefs =
            instance ?: synchronized(this) {
                instance ?: SecurePrefs(ctx.applicationContext).also { instance = it }
            }

        /** Normalises "abcd-efgh-ijkl" style input. */
        fun normalizeKey(input: String): String =
            input.uppercase().filter { it.isLetterOrDigit() }

        fun formatKey(raw12: String): String = raw12.chunked(4).joinToString("-")
    }

    private val sp: SharedPreferences = open()

    private fun open(): SharedPreferences {
        fun create(): SharedPreferences {
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            return EncryptedSharedPreferences.create(
                app, FILE, key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
        return try {
            create()
        } catch (first: Exception) {
            // A transient Keystore hiccup must not erase the PIN: try once more before starting clean.
            try { Thread.sleep(400); return create() } catch (_: Exception) { }
            // Keystore / file out of sync (e.g. after a restore): start clean instead of crash-looping.
            app.deleteSharedPreferences(FILE)
            try {
                KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(MASTER_ALIAS) }
            } catch (_: Exception) { }
            create()
        }
    }

    // ---------------------------------------------------------------- onboarding

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit().putBoolean("onboarding_done", v).apply()

    var onboardingStep: Int
        get() = sp.getInt("onboarding_step", 0)
        set(v) = sp.edit().putInt("onboarding_step", v).apply()

    // ---------------------------------------------------------------- PIN

    val hasPin: Boolean get() = sp.getString("pin_hash", null) != null

    val pinLength: Int get() = sp.getInt("pin_len", 4).coerceIn(4, 6)

    fun setPin(pin: String) {
        sp.edit().putString("pin_hash", Crypto.hash(pin)).putInt("pin_len", pin.length).apply()
    }

    fun verifyPin(pin: String): Boolean = Crypto.verify(pin, sp.getString("pin_hash", null))

    // ---------------------------------------------------------------- recovery

    /** Generates a new 12-character key, stores only its hash, returns "XXXX-XXXX-XXXX" (show once). */
    fun generateRecoveryKey(): String {
        val raw = buildString {
            repeat(12) { append(RECOVERY_ALPHABET[Crypto.randomInt(RECOVERY_ALPHABET.length)]) }
        }
        sp.edit().putString("recovery_hash", Crypto.hash(raw)).apply()
        return formatKey(raw)
    }

    val hasRecoveryKey: Boolean get() = sp.getString("recovery_hash", null) != null

    fun verifyRecoveryKey(input: String): Boolean =
        Crypto.verify(normalizeKey(input), sp.getString("recovery_hash", null))

    val securityQuestion: String? get() = sp.getString("sec_question", null)

    private fun normalizeAnswer(a: String) = a.trim().lowercase().replace(Regex("\\s+"), " ")

    fun setSecurityQuestion(question: String, answer: String) {
        sp.edit()
            .putString("sec_question", question.trim())
            .putString("sec_answer_hash", Crypto.hash(normalizeAnswer(answer)))
            .apply()
    }

    fun clearSecurityQuestion() {
        sp.edit().remove("sec_question").remove("sec_answer_hash").apply()
    }

    fun verifySecurityAnswer(answer: String): Boolean =
        Crypto.verify(normalizeAnswer(answer), sp.getString("sec_answer_hash", null))

    // ---------------------------------------------------------------- brute-force limiter

    /**
     * Cooldown measured on the monotonic clock, so changing the phone's date can't skip it. After a reboot the
     * monotonic clock restarts, so the wall clock is used then, but a date moved backwards never shortens it.
     */
    fun lockoutRemainingMs(): Long {
        val dur = sp.getLong("lockout_dur", 0L)
        if (dur <= 0L) return 0L
        val setElapsed = sp.getLong("lockout_set_elapsed", 0L)
        val setWall = sp.getLong("lockout_set_wall", 0L)
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val passed = if (nowElapsed >= setElapsed) nowElapsed - setElapsed
        else if (nowWall >= setWall) nowWall - setWall else 0L
        return (dur - passed).coerceIn(0L, 300_000L)
    }

    /** 5 consecutive failures -> 30 s cooldown (doubles on repeated rounds, capped at 5 min). */
    fun registerFailure() {
        var fails = sp.getInt("fails", 0) + 1
        var rounds = sp.getInt("rounds", 0)
        val ed = sp.edit()
        if (fails >= 5) {
            rounds += 1
            val dur = minOf(30_000L shl (rounds - 1).coerceAtMost(4), 300_000L)
            ed.putLong("lockout_dur", dur)
                .putLong("lockout_set_elapsed", android.os.SystemClock.elapsedRealtime())
                .putLong("lockout_set_wall", System.currentTimeMillis())
            fails = 0
        }
        ed.putInt("fails", fails).putInt("rounds", rounds).apply()
    }

    fun registerSuccess() {
        sp.edit().putInt("fails", 0).putInt("rounds", 0).putLong("lockout_dur", 0L).apply()
    }

    fun attemptsLeft(): Int = (5 - sp.getInt("fails", 0)).coerceIn(0, 5)

    // ---------------------------------------------------------------- locked packages (in-memory cache)

    @Volatile private var lockedCache: Set<String> =
        sp.getStringSet("locked_pkgs", emptySet())?.toSet() ?: emptySet()

    fun lockedPackages(): Set<String> = lockedCache

    fun isLocked(pkg: String) = pkg in lockedCache

    @Synchronized
    fun setLocked(pkg: String, locked: Boolean) {
        val next = if (locked) lockedCache + pkg else lockedCache - pkg
        lockedCache = next
        sp.edit().putStringSet("locked_pkgs", HashSet(next)).apply()
    }

    // ---------------------------------------------------------------- behaviour & toggles

    var relockRule: RelockRule
        get() = try {
            RelockRule.valueOf(sp.getString("relock", RelockRule.IMMEDIATE.name)!!)
        } catch (e: Exception) { RelockRule.IMMEDIATE }
        set(v) = sp.edit().putString("relock", v.name).apply()

    var disguise: Disguise
        get() = try {
            Disguise.valueOf(sp.getString("disguise", Disguise.NOX.name)!!)
        } catch (e: Exception) { Disguise.NOX }
        set(v) = sp.edit().putString("disguise", v.name).apply()

    var fakeCrash: Boolean
        get() = sp.getBoolean("fake_crash", false)
        set(v) = sp.edit().putBoolean("fake_crash", v).apply()

    var fingerprintEnabled: Boolean
        get() = sp.getBoolean("fingerprint", true)
        set(v) = sp.edit().putBoolean("fingerprint", v).apply()

    /** Hidden 10-tap -> phone lock (DEVICE_CREDENTIAL) fallback. Default ON. */
    var deviceLockFallback: Boolean
        get() = sp.getBoolean("device_fallback", true)
        set(v) = sp.edit().putBoolean("device_fallback", v).apply()

    var autoLockNew: Boolean
        get() = sp.getBoolean("auto_lock_new", false)
        set(v) = sp.edit().putBoolean("auto_lock_new", v).apply()

    var protectionEnabled: Boolean
        get() = sp.getBoolean("protection", true)
        set(v) = sp.edit().putBoolean("protection", v).apply()

    /** True after the app PIN was reset without the vault open: the vault still needs the old PIN or fingerprint. */
    var vaultPinStale: Boolean
        get() = sp.getBoolean("vault_pin_stale", false)
        set(v) = sp.edit().putBoolean("vault_pin_stale", v).apply()

    /** How long recycle-bin items are kept: 1, 2, 5 or 7 days. */
    var binDays: Int
        get() = sp.getInt("bin_days", 7).let { if (it in listOf(1, 2, 5, 7)) it else 7 }
        set(v) = sp.edit().putInt("bin_days", v).apply()

    var accent: Int
        get() = sp.getInt("accent", 0).coerceIn(0, 3)
        set(v) = sp.edit().putInt("accent", v).apply()

    // ---------------------------------------------------------------- intruder log

    @Synchronized
    fun logIntruder(kind: IntruderKind, target: String) {
        val arr = readLog()
        arr.put(JSONObject().put("t", System.currentTimeMillis()).put("a", target).put("k", kind.name))
        val trimmed = JSONArray()
        val start = maxOf(0, arr.length() - MAX_LOG)
        for (i in start until arr.length()) trimmed.put(arr.get(i))
        sp.edit().putString("intruder_log", trimmed.toString()).apply()
    }

    private fun readLog(): JSONArray = try {
        JSONArray(sp.getString("intruder_log", "[]"))
    } catch (e: Exception) { JSONArray() }

    /** Newest first. */
    fun intruderLog(): List<IntruderEntry> {
        val arr = readLog()
        val out = ArrayList<IntruderEntry>()
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.optJSONObject(i) ?: continue
            val kind = try { IntruderKind.valueOf(o.optString("k")) } catch (e: Exception) { continue }
            out.add(IntruderEntry(o.optLong("t"), o.optString("a"), kind))
        }
        return out
    }

    fun unseenIntruderCount(): Int {
        val seen = sp.getLong("log_seen", 0L)
        return intruderLog().count { it.time > seen }
    }

    fun markIntruderLogSeen() {
        sp.edit().putLong("log_seen", System.currentTimeMillis()).apply()
    }

    fun clearIntruderLog() {
        sp.edit().remove("intruder_log").apply()
    }
}
