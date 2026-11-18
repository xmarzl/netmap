package org.netmap.capture.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import org.netmap.core.data.netMapEnvironment

/** Startet die Erfassung nach Neustart oder App-Update, wenn der Nutzer das so eingestellt hat. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val s = context.netMapEnvironment.settings.current
        if (!s.captureWanted) return
        if (action == Intent.ACTION_BOOT_COMPLETED && !s.startOnBoot) return
        if (VpnService.prepare(context) != null) return
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CaptureVpnService::class.java).setAction(CaptureVpnService.ACTION_START),
            )
        }
    }
}
