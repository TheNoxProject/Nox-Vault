package com.noxproject.noxvault.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.noxproject.noxvault.LockActivity
import com.noxproject.noxvault.service.LockState

/**
 * Draws a pure-black, FLAG_SECURE full-screen cover over a locked app the instant it appears,
 * so its content never flashes. The real PIN / fingerprint screen is LockActivity, launched right
 * behind the cover. With the fake-crash decoy on, a plain "keeps stopping" dialog is shown first.
 *
 * All methods must be called on the main thread.
 */
class LockOverlayManager(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null

    var target: String? = null
        private set

    val isShowing: Boolean get() = root != null

    fun show(pkg: String, label: String, decoy: Boolean) {
        if (!Settings.canDrawOverlays(ctx)) return
        if (root != null) {
            if (target == pkg) return
            hide()
        }
        target = pkg

        val view = FrameLayout(ctx).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            wm.addView(view, params)
        } catch (e: Exception) {
            return
        }
        root = view

        if (decoy) {
            addDecoy(view, pkg, label)
        } else {
            launchLockActivity(pkg, label)
        }
    }

    fun hide() {
        val v = root ?: return
        root = null
        target = null
        try {
            wm.removeViewImmediate(v)
        } catch (_: Exception) { }
    }

    /** LockActivity is on screen and is itself black + secure: the cover is no longer needed. */
    fun onLockActivityResumed() {
        LockState.lockActivityVisible = true
        hide()
    }

    // ------------------------------------------------------------------ real lock screen

    private fun launchLockActivity(pkg: String, label: String) {
        val i = Intent(ctx, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(LockActivity.EXTRA_PKG, pkg)
            .putExtra(LockActivity.EXTRA_LABEL, label)
        try {
            ctx.startActivity(i)
        } catch (_: Exception) { }

        // If the system refuses to start the activity, let the user retry by tapping the cover.
        main.postDelayed({
            val r = root
            if (r != null && target == pkg && !LockState.lockActivityVisible) {
                r.removeAllViews()
                r.addView(TextView(ctx).apply {
                    text = "Tap to unlock"
                    setTextColor(0xFF6A6A6A.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(-1, -1))
                r.setOnClickListener { launchLockActivity(pkg, label) }
            }
        }, 1500)
    }

    // ------------------------------------------------------------------ fake crash decoy

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    private fun addDecoy(parent: FrameLayout, pkg: String, label: String) {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xFF2B2B2B.toInt())
                cornerRadius = dp(28).toFloat()
            }
            setPadding(dp(24), dp(24), dp(24), dp(12))
        }

        var titleTaps = 0
        var firstTapAt = 0L
        val title = TextView(ctx).apply {
            text = "$label keeps stopping"
            setTextColor(0xFFE6E6E6.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(0, 0, 0, dp(20))
            setOnClickListener {
                val now = System.currentTimeMillis()
                if (now - firstTapAt > 2000) { titleTaps = 0; firstTapAt = now }
                titleTaps++
                if (titleTaps >= 3) reveal(pkg, label)
            }
        }

        val ok = TextView(ctx).apply {
            text = "OK"
            setTextColor(0xFF8AB4F8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.END
            setPadding(dp(16), dp(12), dp(8), dp(12))
            setOnClickListener { goHome() }
            setOnLongClickListener { reveal(pkg, label); true }
        }

        card.addView(title)
        card.addView(ok, LinearLayout.LayoutParams(-1, -2))

        val width = minOf(ctx.resources.displayMetrics.widthPixels - dp(64), dp(320))
        parent.addView(card, FrameLayout.LayoutParams(width, -2, Gravity.CENTER))
    }

    private fun reveal(pkg: String, label: String) {
        val r = root ?: return
        r.removeAllViews()
        launchLockActivity(pkg, label)
    }

    private fun goHome() {
        val home = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(home)
        } catch (_: Exception) { }
        main.postDelayed({ hide() }, 250)
    }

}
