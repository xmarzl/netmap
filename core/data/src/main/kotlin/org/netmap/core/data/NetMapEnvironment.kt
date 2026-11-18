package org.netmap.core.data

import android.content.Context
import org.netmap.core.data.repo.EventRepository
import org.netmap.core.data.repo.FilterRepository
import org.netmap.core.data.repo.SettingsRepository
import org.netmap.core.model.GeoResolver

/**
 * Manuelle Dependency Injection: :app baut genau eine Instanz und stellt sie über die Application bereit.
 * Module sehen nur diese Interfaces, nie die Implementierungen anderer Module.
 */
interface NetMapEnvironment {
    val events: EventRepository
    val settings: SettingsRepository
    val filters: FilterRepository
    val apps: AppDirectory
    val geo: GeoResolver
    val capture: CaptureController
}

interface NetMapEnvironmentHolder {
    val environment: NetMapEnvironment
}

val Context.netMapEnvironment: NetMapEnvironment
    get() = (applicationContext as NetMapEnvironmentHolder).environment
