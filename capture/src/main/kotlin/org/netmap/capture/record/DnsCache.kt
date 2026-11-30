package org.netmap.capture.record

import java.net.InetAddress

/** IP → zuletzt aufgelöste Domain. Begrenzte LRU-Tabelle, thread-sicher (Recorder und RulePolicy). */
class DnsCache(private val maxEntries: Int = 20_000) {
    private val map = object : LinkedHashMap<String, String>(1024, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > maxEntries
    }

    @Synchronized
    fun put(ip: InetAddress, domain: String) {
        map[ip.hostAddress ?: return] = domain
    }

    @Synchronized
    fun get(ip: InetAddress): String? = map[ip.hostAddress]

    val size: Int
        @Synchronized get() = map.size
}
