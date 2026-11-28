package org.netmap.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.netmap.core.model.ConnectionKind
import org.netmap.core.model.Purpose

/** Lesbares Etikett je Zweck, lokalisiert. */
@Composable
fun purposeLabel(purpose: Purpose): String = stringResource(
    when (purpose) {
        Purpose.ADVERTISING -> R.string.purpose_advertising
        Purpose.TRACKER -> R.string.purpose_tracker
        Purpose.ANALYTICS -> R.string.purpose_analytics
        Purpose.UPDATE -> R.string.purpose_update
        Purpose.CLOUD -> R.string.purpose_cloud
        Purpose.OTHER -> R.string.purpose_other
    },
)

/** Lesbares Etikett je Verbindungsart, lokalisiert. */
@Composable
fun connectionKindLabel(kind: ConnectionKind): String = stringResource(
    when (kind) {
        ConnectionKind.HTTPS -> R.string.kind_https
        ConnectionKind.QUIC -> R.string.kind_quic
        ConnectionKind.HTTP -> R.string.kind_http
        ConnectionKind.DNS -> R.string.kind_dns
        ConnectionKind.DNS_TLS -> R.string.kind_dns_tls
        ConnectionKind.PUSH -> R.string.kind_push
        ConnectionKind.NTP -> R.string.kind_ntp
        ConnectionKind.MAIL -> R.string.kind_mail
        ConnectionKind.TCP -> R.string.kind_tcp
        ConnectionKind.UDP -> R.string.kind_udp
        ConnectionKind.ICMP -> R.string.kind_icmp
    },
)

/** Kleiner Zweck-Chip in der Farbe aus [purposeColor]. */
@Composable
fun PurposeChip(purpose: Purpose, modifier: Modifier = Modifier) {
    val color = purposeColor(purpose)
    Text(
        purposeLabel(purpose),
        modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}
