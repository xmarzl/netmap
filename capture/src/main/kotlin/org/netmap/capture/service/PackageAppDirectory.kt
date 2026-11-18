package org.netmap.capture.service

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import org.netmap.capture.R
import org.netmap.core.data.AppDirectory
import org.netmap.core.model.AppInfo
import java.util.concurrent.ConcurrentHashMap

/** UID → App über den PackageManager (braucht QUERY_ALL_PACKAGES). */
class PackageAppDirectory(context: Context) : AppDirectory {
    private val ctx = context.applicationContext
    private val pm: PackageManager = ctx.packageManager
    private val cache = ConcurrentHashMap<Int, AppInfo>()

    override fun resolve(uid: Int): AppInfo {
        cache[uid]?.let { return it }
        val info = lookup(uid)
        // Fehlschläge nicht merken: die App kann später installiert werden
        if (!info.packageName.startsWith("uid:") && info.packageName != AppInfo.UNKNOWN_PACKAGE) cache[uid] = info
        return info
    }

    private fun lookup(uid: Int): AppInfo {
        if (uid < 0) return AppInfo(uid, AppInfo.UNKNOWN_PACKAGE, ctx.getString(R.string.app_unknown), true)
        when (uid % 100_000) {
            0 -> return AppInfo(uid, "android.uid.root", ctx.getString(R.string.app_root), true)
            1000 -> return AppInfo(uid, "android", ctx.getString(R.string.app_android_system), true)
            1051 -> return AppInfo(uid, "android.uid.dns", ctx.getString(R.string.app_dns), true)
            1073 -> return AppInfo(uid, "android.uid.networkstack", ctx.getString(R.string.app_network_stack), true)
            2000 -> return AppInfo(uid, "com.android.shell", ctx.getString(R.string.app_shell), true)
        }
        val pkgs = runCatching { pm.getPackagesForUid(uid) }.getOrNull()
        if (pkgs.isNullOrEmpty()) return AppInfo(uid, "uid:$uid", ctx.getString(R.string.app_system_uid, uid), true)
        val pkg = pkgs.sorted().first()
        val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        val label = ai?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: pkg
        val isSystem = ai != null && (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        return AppInfo(uid, pkg, if (pkgs.size > 1) "$label (+${pkgs.size - 1})" else label, isSystem)
    }

    override fun label(packageName: String): String? =
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString() }.getOrNull()

    override fun icon(packageName: String): Drawable? = runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
}
