package org.netmap.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import org.netmap.NetMapApplication
import org.netmap.R
import org.netmap.core.model.TodaySummary
import org.netmap.core.ui.countryFlag
import java.util.Calendar

/** Homescreen-Widget: Start/Stopp, Einträge heute, Top-3-Länder. */
class NetMapWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext as NetMapApplication
        app.env.appScope.launch {
            try {
                WidgetUpdater.push(context)
            } finally {
                pending.finish()
            }
        }
    }
}

object WidgetUpdater {
    suspend fun push(context: Context) {
        val ctx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(ctx) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, NetMapWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val env = (ctx as NetMapApplication).env
        val summary = runCatching { env.events.todaySummary(dayStart()) }.getOrNull()
        val running = env.capture.state.value.isRunning || env.settings.current.captureWanted
        val active = env.capture.stats.value.activeFlows

        mgr.updateAppWidget(ids, buildViews(ctx, summary, running, active))
    }

    fun buildViews(ctx: Context, summary: TodaySummary?, running: Boolean, activeFlows: Int = 0): RemoteViews =
        RemoteViews(ctx.packageName, R.layout.widget_netmap).apply {
            setTextViewText(R.id.widget_status, ctx.getString(if (running) R.string.widget_running else R.string.widget_stopped))
            setTextViewText(
                R.id.widget_count,
                ctx.resources.getQuantityString(R.plurals.widget_today, summary?.count ?: 0, summary?.count ?: 0),
            )
            setTextViewText(R.id.widget_active, ctx.getString(R.string.widget_active, activeFlows))
            val top = summary?.topCountries.orEmpty()
            setTextViewText(
                R.id.widget_countries,
                if (top.isEmpty()) "–" else top.joinToString("   ") { "${countryFlag(it.countryCode)} ${it.countryCode} ${it.count}" },
            )
            setTextViewText(R.id.widget_toggle, ctx.getString(if (running) R.string.action_stop else R.string.action_start))
            setOnClickPendingIntent(
                R.id.widget_toggle,
                PendingIntent.getActivity(
                    ctx, 20,
                    Intent(ctx, WidgetToggleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let { launch ->
                setOnClickPendingIntent(
                    R.id.widget_root,
                    PendingIntent.getActivity(ctx, 21, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
            }
        }

    private fun dayStart(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/**
 * Unsichtbare Activity für den Widget-Knopf. Activities dürfen aus dem Widget immer starten
 * und können den VPN-Zustimmungsdialog zeigen – ein Broadcast könnte das nicht.
 */
class WidgetToggleActivity : ComponentActivity() {
    private val env get() = (application as NetMapApplication).env

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) env.capture.start()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (env.capture.state.value.isRunning) {
            env.capture.stop()
            finish()
            return
        }
        val intent = env.capture.consentIntent()
        if (intent == null) {
            env.capture.start()
            finish()
        } else {
            runCatching { consent.launch(intent) }.onFailure { finish() }
        }
    }
}
