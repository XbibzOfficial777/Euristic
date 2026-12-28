package com.app.euristic.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * PackageInstaller session result. Declared exported=false; only the
 * system (via our PendingIntent) delivers here.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val _ = runCatching { context.startActivity(confirm) }
                } else {
                    UpdateManager.get(context)
                        .onInstallResult(success = false, aborted = false)
                }
            }
            PackageInstaller.STATUS_SUCCESS ->
                UpdateManager.get(context).onInstallResult(success = true, aborted = false)
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                UpdateManager.get(context).onInstallResult(success = false, aborted = true)
            else ->
                UpdateManager.get(context).onInstallResult(success = false, aborted = false)
        }
    }
}
