package org.netmap.core.data

import android.graphics.drawable.Drawable
import org.netmap.core.model.AppInfo

/** UID → App (Paketname, Name, Icon). Implementierung in :capture über den PackageManager. */
interface AppDirectory {
    fun resolve(uid: Int): AppInfo
    fun label(packageName: String): String?
    fun icon(packageName: String): Drawable?
}
