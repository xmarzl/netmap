package org.netmap.core.data

import android.content.Intent
import kotlinx.coroutines.flow.StateFlow
import org.netmap.core.model.CaptureState
import org.netmap.core.model.CaptureStats

/** Steuert den VPN-Dienst. Implementierung in :capture. */
interface CaptureController {
    val state: StateFlow<CaptureState>
    val stats: StateFlow<CaptureStats>

    /** Intent für den System-Dialog „VPN zulassen“, oder null, wenn die Zustimmung schon vorliegt. */
    fun consentIntent(): Intent?

    fun start()
    fun stop()

    /** Übernimmt geänderte Einstellungen (Modus, DNS) durch Neustart, falls die Erfassung läuft. */
    fun restartIfRunning()
}
