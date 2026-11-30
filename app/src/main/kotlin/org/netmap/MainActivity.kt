package org.netmap

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import org.netmap.capture.service.CaptureNotifications
import org.netmap.core.ui.LocalAppDirectory
import org.netmap.core.ui.NetMapTheme
import org.netmap.ui.NetMapRoot

class MainActivity : ComponentActivity() {
    private val env get() = (application as NetMapApplication).env

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            env.capture.start()
        } else {
            Toast.makeText(this, R.string.vpn_consent_denied, Toast.LENGTH_LONG).show()
        }
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            NetMapTheme {
                CompositionLocalProvider(LocalAppDirectory provides env.apps) {
                    NetMapRoot(env, onStartCapture = ::requestStart, onStopCapture = { env.capture.stop() })
                }
            }
        }
        handleIntent(intent)
        // Wochenbericht prüfen, falls der Dienst nicht läuft (sonst erledigt der Dienst das)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching { org.netmap.capture.service.UsageReports.maybeWeeklyReport(this@MainActivity, env.events, env.settings) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra(CaptureNotifications.EXTRA_START_CAPTURE, false) == true) {
            i.removeExtra(CaptureNotifications.EXTRA_START_CAPTURE)
            requestStart()
        }
    }

    /** Fragt bei Bedarf nach Benachrichtigungen und VPN-Zustimmung und startet dann die Aufzeichnung. */
    fun requestStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val consent = env.capture.consentIntent()
        if (consent != null) {
            runCatching { vpnConsent.launch(consent) }.onFailure {
                Toast.makeText(this, R.string.vpn_consent_denied, Toast.LENGTH_LONG).show()
            }
        } else {
            env.capture.start()
        }
    }
}
