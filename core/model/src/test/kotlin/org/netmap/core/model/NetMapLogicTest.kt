package org.netmap.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class NetMapLogicTest {
    private val classifier = PurposeClassifier.fromTsv(
        "# Kommentar\n\ndoubleclick.net\twerbung\ngoogle-analytics.com\tanalyse\nconnectivitycheck.gstatic.com\tupdate\n" +
            "gstatic.com\tcloud\nfacebook.net\ttracker\nunbekannt\tquatsch\n",
    )

    @Test fun classifierExactAndSubdomain() {
        assertEquals(Purpose.ADVERTISING, classifier.classify("doubleclick.net"))
        assertEquals(Purpose.ADVERTISING, classifier.classify("ad.doubleclick.net"))
        assertEquals(Purpose.TRACKER, classifier.classify("connect.facebook.net"))
    }

    @Test fun classifierLongestRuleWins() {
        assertEquals(Purpose.UPDATE, classifier.classify("connectivitycheck.gstatic.com"))
        assertEquals(Purpose.CLOUD, classifier.classify("www.gstatic.com"))
    }

    @Test fun classifierCaseAndDot() {
        assertEquals(Purpose.ANALYTICS, classifier.classify("WWW.Google-Analytics.COM."))
    }

    @Test fun classifierNoMatchOrEmpty() {
        assertEquals(Purpose.OTHER, classifier.classify(null))
        assertEquals(Purpose.OTHER, classifier.classify(""))
        assertEquals(Purpose.OTHER, classifier.classify("93.184.216.34"))
        assertEquals(Purpose.OTHER, classifier.classify("notdoubleclick.net"))
        assertEquals(Purpose.OTHER, PurposeClassifier.EMPTY.classify("doubleclick.net"))
    }

    @Test fun connectionKinds() {
        assertEquals(ConnectionKind.HTTPS, ConnectionKinds.of(Protocol.TCP, 443))
        assertEquals(ConnectionKind.QUIC, ConnectionKinds.of(Protocol.UDP, 443))
        assertEquals(ConnectionKind.HTTP, ConnectionKinds.of(Protocol.TCP, 80))
        assertEquals(ConnectionKind.DNS, ConnectionKinds.of(Protocol.UDP, 53))
        assertEquals(ConnectionKind.DNS_TLS, ConnectionKinds.of(Protocol.TCP, 853))
        assertEquals(ConnectionKind.PUSH, ConnectionKinds.of(Protocol.TCP, 5228))
        assertEquals(ConnectionKind.NTP, ConnectionKinds.of(Protocol.UDP, 123))
        assertEquals(ConnectionKind.MAIL, ConnectionKinds.of(Protocol.TCP, 993))
        assertEquals(ConnectionKind.TCP, ConnectionKinds.of(Protocol.TCP, 8443))
        assertEquals(ConnectionKind.UDP, ConnectionKinds.of(Protocol.UDP, 4000))
        assertEquals(ConnectionKind.DNS, ConnectionKinds.of(Protocol.DNS, 0))
    }

    @Test fun trackerScoreEdges() {
        assertEquals(0, TrackerScore.score(0, 0, 0, 0))
        assertEquals(100, TrackerScore.score(10, 1000, 10, 1000))
        assertEquals(0, TrackerScore.score(10, 1000, 0, 0))
        assertEquals(50, TrackerScore.score(10, 1000, 5, 500))
        assertEquals(25, TrackerScore.score(4, 0, 1, 0))
        assertEquals(100, TrackerScore.score(2, 100, 5, 900)) // begrenzt
    }

    @Test fun trackerScoreFromPurposeRows() {
        val rows = listOf(
            PurposeStat(Purpose.ADVERTISING, 3, 300),
            PurposeStat(Purpose.CLOUD, 7, 700),
            PurposeStat(null, 0, 0),
        )
        assertEquals(30, TrackerScore.of(rows))
        assertEquals(TrackerScore.Level.YELLOW, TrackerScore.level(30))
        assertEquals(TrackerScore.Level.GREEN, TrackerScore.level(24))
        assertEquals(TrackerScore.Level.RED, TrackerScore.level(50))
    }
}

class TimelineFillTest {
    @Test fun fillsEmptyBucketsAcrossTheWholeSpan() {
        val hour = 3_600_000L
        val now = 10 * hour + 1234
        val one = TimelineBucket(start = 10 * hour, count = 5, bytes = 100, screenOffCount = 1, backgroundCount = 2)
        val out = listOf(one).filledTo(5 * 60_000L, hour, now)
        assertEquals(13, out.size) // 60 min / 5 min + 1
        assertEquals(5, out.last().count)
        assertEquals(0, out.first().count)
        assertEquals(out.map { it.start }.sorted(), out.map { it.start })
    }

    @Test fun keepsDataAndHandlesEmptyInput() {
        val day = 86_400_000L
        val now = 20 * day + 5
        val out = emptyList<TimelineBucket>().filledTo(day, 7 * day, now)
        assertEquals(8, out.size)
        assertEquals(true, out.all { it.count == 0 })
        assertEquals(emptyList<TimelineBucket>(), emptyList<TimelineBucket>().filledTo(0, day, now))
    }
}
