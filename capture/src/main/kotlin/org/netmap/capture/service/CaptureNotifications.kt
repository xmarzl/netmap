package org.netmap.capture.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.netmap.capture.R
import org.netmap.core.model.AppInfo
import org.netmap.core.model.CaptureMode

object CaptureNotifications {
    const val CHANNEL_CAPTURE = "capture"
    const val CHANNEL_ALERTS = "alerts"
    const val ID_RUNNING = 1
    const val ID_STOPPED = 2

    /** Extra für die Start-Activity: Erfassung (nach Zustimmung) starten. */
    const val EXTRA_START_CAPTURE = "org.netmap.extra.START_CAPTURE"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_CAPTURE, ctx.getString(R.string.channel_capture), NotificationManager.IMPORTANCE_LOW).apply {
                description = ctx.getString(R.string.channel_capture_desc)
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, ctx.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = ctx.getString(R.string.channel_alerts_desc)
            },
        )
    }

    fun openAppIntent(ctx: Context, startCapture: Boolean = false): PendingIntent? {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return null
        launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        if (startCapture) launch.putExtra(EXTRA_START_CAPTURE, true)
        return PendingIntent.getActivity(
            ctx,
            if (startCapture) 11 else 10,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    fun running(ctx: Context, mode: CaptureMode, todayCount: Int?, activeFlows: Int): Notification {
        val stop = PendingIntent.getService(
            ctx,
            1,
            Intent(ctx, CaptureVpnService::class.java).setAction(CaptureVpnService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val modeText = ctx.getString(if (mode == CaptureMode.DNS) R.string.mode_dns_short else R.string.mode_full_short)
        val text = buildString {
            append(modeText)
            if (todayCount != null) append(" · ").append(ctx.resources.getQuantityString(R.plurals.today_entries, todayCount, todayCount))
            if (mode == CaptureMode.FULL) append(" · ").append(ctx.getString(R.string.active_flows, activeFlows))
        }
        return NotificationCompat.Builder(ctx, CHANNEL_CAPTURE)
            .setSmallIcon(R.drawable.ic_stat_netmap)
            .setContentTitle(ctx.getString(R.string.notif_running_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent(ctx))
            .addAction(0, ctx.getString(R.string.action_stop), stop)
            .build()
    }

    fun stopped(ctx: Context, revoked: Boolean) {
        val n = NotificationCompat.Builder(ctx, CHANNEL_CAPTURE)
            .setSmallIcon(R.drawable.ic_stat_netmap)
            .setContentTitle(ctx.getString(if (revoked) R.string.notif_revoked_title else R.string.notif_failed_title))
            .setContentText(ctx.getString(R.string.notif_revoked_text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, startCapture = true))
            .addAction(0, ctx.getString(R.string.action_restart), openAppIntent(ctx, startCapture = true))
            .build()
        notify(ctx, ID_STOPPED, n)
    }

    fun cancelStopped(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_STOPPED)

    fun newCountry(ctx: Context, app: AppInfo, countryName: String) {
        val n = NotificationCompat.Builder(ctx, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_netmap)
            .setContentTitle(ctx.getString(R.string.notif_new_country_title, app.label))
            .setContentText(ctx.getString(R.string.notif_new_country_text, app.label, countryName))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx))
            .setGroup("new_country")
            .build()
        notify(ctx, 1000 + (app.packageName.hashCode() and 0xFFFF), n)
    }

    private fun notify(ctx: Context, id: Int, n: Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            // Benachrichtigungen nicht erlaubt (Android 13+ ohne Zustimmung)
        }
    }
}
