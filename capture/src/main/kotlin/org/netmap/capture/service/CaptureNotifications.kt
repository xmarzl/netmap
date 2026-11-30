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
    const val CHANNEL_NEW_CONNECTIONS = "new_connections"
    const val CHANNEL_LIMIT = "limit"
    const val ID_RUNNING = 1
    const val ID_STOPPED = 2
    const val ID_MOBILE_LIMIT_80 = 4001
    const val ID_MOBILE_LIMIT_100 = 4002
    const val ID_WEEKLY_REPORT = 4003
    private const val GROUP_NEW_CONNECTION = "new_connection"
    private const val ID_NEW_CONNECTION_SUMMARY = 3000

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
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_NEW_CONNECTIONS, ctx.getString(R.string.channel_new_connections), NotificationManager.IMPORTANCE_LOW).apply {
                description = ctx.getString(R.string.channel_new_connections_desc)
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_LIMIT, ctx.getString(R.string.channel_limit), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = ctx.getString(R.string.channel_limit_desc)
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

    /** Benachrichtigung über eine neue Verbindung (App + Ziel noch nie gesehen). */
    fun newConnection(ctx: Context, app: AppInfo, target: String, kind: org.netmap.core.model.RuleKind, blocked: Boolean) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        val id = 2000 + (target.hashCode() and 0xFFFF)
        val n = NotificationCompat.Builder(ctx, CHANNEL_NEW_CONNECTIONS)
            .setSmallIcon(R.drawable.ic_stat_netmap)
            .setContentTitle(ctx.getString(R.string.notif_new_connection_title, app.label))
            .setContentText(
                if (blocked) ctx.getString(R.string.notif_new_connection_blocked, target)
                else ctx.getString(R.string.notif_new_connection_text, target),
            )
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx))
            .setGroup(GROUP_NEW_CONNECTION)
            .addAction(0, ctx.getString(R.string.notif_action_block), ruleActionPending(ctx, id, target, kind, allow = false))
            .addAction(0, ctx.getString(R.string.notif_action_allow), ruleActionPending(ctx, id, target, kind, allow = true))
            .build()
        notify(ctx, id, n)
    }

    /** Sammelmeldung für weitere neue Verbindungen innerhalb der Drosselung. */
    fun newConnectionSummary(ctx: Context, count: Int) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(ctx, CHANNEL_NEW_CONNECTIONS)
            .setSmallIcon(R.drawable.ic_stat_netmap)
            .setContentTitle(ctx.getString(R.string.notif_new_connection_summary, count))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx))
            .setGroup(GROUP_NEW_CONNECTION)
            .setGroupSummary(true)
            .build()
        notify(ctx, ID_NEW_CONNECTION_SUMMARY, n)
    }

    /** Warnung: Mobilfunk-Verbrauch hat [percent] % des Monats-Limits erreicht. */
    fun mobileLimit(ctx: Context, id: Int, percent: Int, usedMb: Int, limitMb: Int) {
        val n = NotificationCompat.Builder(ctx, CHANNEL_LIMIT)
            .setSmallIcon(R.drawable.ic_stat_netmap)
            .setContentTitle(ctx.getString(R.string.notif_mobile_limit_title, percent))
            .setContentText(ctx.getString(R.string.notif_mobile_limit_text, usedMb, limitMb))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx))
            .build()
        notify(ctx, id, n)
    }

    /** Wöchentlicher Bericht: Verbindungen, neue Server, Tracker-Verbindungen, Mobilfunk-MB. */
    fun weeklyReport(ctx: Context, connections: Int, newServers: Int, trackers: Int, mobileMb: Int) {
        val n = NotificationCompat.Builder(ctx, CHANNEL_LIMIT)
            .setSmallIcon(R.drawable.ic_stat_netmap)
            .setContentTitle(ctx.getString(R.string.notif_weekly_report_title))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(
                        ctx.getString(
                            R.string.notif_weekly_report_text,
                            connections, newServers, trackers, mobileMb,
                        ),
                    ),
            )
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx))
            .build()
        notify(ctx, ID_WEEKLY_REPORT, n)
    }

    private fun ruleActionPending(
        ctx: Context,
        id: Int,
        target: String,
        kind: org.netmap.core.model.RuleKind,
        allow: Boolean,
    ): PendingIntent? {
        val i = Intent(ctx, RuleActionReceiver::class.java)
            .setAction(if (allow) RuleActionReceiver.ACTION_ALLOW else RuleActionReceiver.ACTION_BLOCK)
            .putExtra(RuleActionReceiver.EXTRA_TARGET, target)
            .putExtra(RuleActionReceiver.EXTRA_KIND, kind.name)
            .putExtra(RuleActionReceiver.EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            ctx,
            id * 2 + (if (allow) 1 else 0),
            i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun notify(ctx: Context, id: Int, n: Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            // Benachrichtigungen nicht erlaubt (Android 13+ ohne Zustimmung)
        }
    }
}
