package org.netmap

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.netmap.core.model.CaptureMode
import org.netmap.core.model.CaptureState

/**
 * Startet das echte VPN auf dem Gerät, lässt die Shell (andere UID) eine Domain auflösen
 * und prüft, dass NetMap die DNS-Antwort gesehen hat.
 * Die VPN-Zustimmung wird per appops erteilt (kein Dialog nötig).
 */
@RunWith(AndroidJUnit4::class)
class VpnStartTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val env get() = (ctx.applicationContext as NetMapApplication).env

    private fun shell(cmd: String): String {
        val pfd: ParcelFileDescriptor = inst.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
    }

    private fun waitUntil(timeoutMs: Long, what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(200)
        }
        throw AssertionError("Timeout: $what")
    }

    @Before
    fun grantVpn() {
        shell("appops set ${ctx.packageName} ACTIVATE_VPN allow")
        env.settings.update { it.copy(captureMode = CaptureMode.DNS, onboardingDone = true) }
    }

    @After
    fun stop() {
        inst.runOnMainSync { env.capture.stop() }
    }

    @Test
    fun vpnStartsCapturesDnsAndStops() {
        assertNull("VPN-Zustimmung fehlt", env.capture.consentIntent())
        inst.runOnMainSync { env.capture.start() }
        waitUntil(15_000, "Running") { env.capture.state.value is CaptureState.Running }

        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        waitUntil(10_000, "VPN-Netz") {
            @Suppress("DEPRECATION")
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        }

        // Shell-UID läuft durch das VPN, die App selbst ist ausgenommen.
        // Neues VPN-Netz = leerer DNS-Cache; existierende Namen, sonst gibt es keine Adresse
        for (host in listOf("example.com", "wikipedia.org", "kernel.org")) shell("ping -c 1 -W 2 $host")
        waitUntil(15_000, "DNS-Antwort erfasst") { env.capture.stats.value.dnsAnswers > 0 }
        assertTrue(env.capture.stats.value.packetsFromApps > 0)

        inst.runOnMainSync { env.capture.stop() }
        waitUntil(10_000, "Stopped") { env.capture.state.value is CaptureState.Stopped }
    }
}
