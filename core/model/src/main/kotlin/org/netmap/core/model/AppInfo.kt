package org.netmap.core.model

data class AppInfo(
    val uid: Int,
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
) {
    companion object {
        const val UNKNOWN_PACKAGE = "unknown"
    }
}
