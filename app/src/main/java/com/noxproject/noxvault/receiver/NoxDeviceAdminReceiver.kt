package com.noxproject.noxvault.receiver

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Optional, strictly opt-in. Declares no policies (no lock / wipe / password control);
 * while active it only prevents the app from being uninstalled until it is disabled inside Nox Vault.
 */
class NoxDeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        fun component(ctx: Context) = ComponentName(ctx, NoxDeviceAdminReceiver::class.java)

        fun isActive(ctx: Context): Boolean {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            return dpm.isAdminActive(component(ctx))
        }

        fun enableIntent(ctx: Context): Intent =
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(ctx))
                .putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Optional: prevents this service from being uninstalled until you turn this off inside the app."
                )

        fun disable(ctx: Context) {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            try {
                dpm.removeActiveAdmin(component(ctx))
            } catch (_: Exception) { }
        }
    }
}
