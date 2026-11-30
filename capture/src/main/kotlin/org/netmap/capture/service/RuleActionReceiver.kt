package org.netmap.capture.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.netmap.capture.R
import org.netmap.core.data.netMapEnvironment
import org.netmap.core.model.Rule
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleKind

/**
 * Aktionen „Sperren“/„Erlauben“ einer Neue-Verbindung-Benachrichtigung.
 * Legt eine DOMAIN- (oder IP-)Regel an und entfernt die Benachrichtigung. Nicht exportiert.
 */
class RuleActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val target = intent.getStringExtra(EXTRA_TARGET) ?: return
        val kind = runCatching { RuleKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: "") }.getOrDefault(RuleKind.IP)
        val action = if (intent.action == ACTION_ALLOW) RuleAction.ALLOW else RuleAction.BLOCK
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val appContext = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching {
                    appContext.netMapEnvironment.rules.add(
                        Rule(
                            kind = kind,
                            target = target,
                            action = action,
                            createdAt = System.currentTimeMillis(),
                            note = appContext.getString(R.string.rule_note_notification),
                        ),
                    )
                }
                NotificationManagerCompat.from(appContext).cancel(id)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_BLOCK = "org.netmap.action.RULE_BLOCK"
        const val ACTION_ALLOW = "org.netmap.action.RULE_ALLOW"
        const val EXTRA_TARGET = "org.netmap.extra.RULE_TARGET"
        const val EXTRA_KIND = "org.netmap.extra.RULE_KIND"
        const val EXTRA_ID = "org.netmap.extra.RULE_NOTIF_ID"
    }
}
