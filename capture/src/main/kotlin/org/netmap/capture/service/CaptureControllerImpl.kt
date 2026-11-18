package org.netmap.capture.service

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.netmap.core.data.CaptureController
import org.netmap.core.model.CaptureState
import org.netmap.core.model.CaptureStats

/** Steuert [CaptureVpnService]. Lebt so lange wie der App-Prozess. */
class CaptureControllerImpl(context: Context) : CaptureController {
    private val ctx = context.applicationContext

    internal val mutableState = MutableStateFlow<CaptureState>(CaptureState.Stopped)
    internal val mutableStats = MutableStateFlow(CaptureStats())
    override val state: StateFlow<CaptureState> = mutableState.asStateFlow()
    override val stats: StateFlow<CaptureStats> = mutableStats.asStateFlow()

    /** Prozessweiter Scope für Recorder und Abbau (überlebt einzelne Dienst-Instanzen). */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun consentIntent(): Intent? = VpnService.prepare(ctx)

    override fun start() {
        ContextCompat.startForegroundService(ctx, Intent(ctx, CaptureVpnService::class.java).setAction(CaptureVpnService.ACTION_START))
    }

    override fun stop() {
        if (state.value is CaptureState.Stopped) return
        runCatching {
            ctx.startService(Intent(ctx, CaptureVpnService::class.java).setAction(CaptureVpnService.ACTION_STOP))
        }
    }

    override fun restartIfRunning() {
        if (state.value.isRunning) {
            runCatching {
                ctx.startService(Intent(ctx, CaptureVpnService::class.java).setAction(CaptureVpnService.ACTION_RESTART))
            }
        }
    }
}
