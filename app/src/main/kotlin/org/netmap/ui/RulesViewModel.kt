package org.netmap.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.netmap.AppEnvironment
import org.netmap.R
import org.netmap.core.data.repo.BlocklistParser
import org.netmap.core.model.ListMode
import org.netmap.core.model.Rule
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleKind

/** Eine installierte App mit Launcher-Icon für die App-Liste. */
data class InstallApp(val packageName: String, val label: String)

/** Ein Land für die Länder-Auswahl. */
data class CountryOption(val code: String, val name: String)

class RulesViewModel(private val env: AppEnvironment, app: Application) : ViewModel() {

    val listMode: StateFlow<ListMode> = env.settings.settings
        .map { it.listMode }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), env.settings.current.listMode)

    val rules: StateFlow<List<Rule>> = env.rules.rules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _apps = MutableStateFlow<List<InstallApp>>(emptyList())
    val apps: StateFlow<List<InstallApp>> = _apps.asStateFlow()

    /** Meldung nach dem Listen-Import („N Regeln importiert“ / Fehler), null = keine. */
    private val _importMessage = MutableStateFlow<String?>(null)
    val importMessage: StateFlow<String?> = _importMessage.asStateFlow()

    val countries: List<CountryOption> = Locale.getISOCountries()
        .map { cc -> CountryOption(cc, Locale(GERMAN, cc).displayCountry.ifBlank { cc }) }
        .sortedBy { it.name.lowercase() }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _apps.value = loadApps(app)
        }
    }

    fun setListMode(mode: ListMode) = env.settings.update { it.copy(listMode = mode) }

    /** Internet-Schalter einer App: true = erlaubt, false = gesperrt, null = keine Regel. */
    fun setAppRule(pkg: String, allow: Boolean?) {
        viewModelScope.launch {
            rules.value
                .filter { it.kind == RuleKind.APP && it.target == pkg }
                .forEach { env.rules.delete(it.id) }
            when (allow) {
                true -> env.rules.allowApp(pkg)
                false -> env.rules.blockApp(pkg)
                null -> Unit
            }
        }
    }

    fun save(rule: Rule) {
        viewModelScope.launch {
            if (rule.id == 0L) env.rules.add(rule) else env.rules.update(rule)
        }
    }

    fun delete(id: Long) = viewModelScope.launch { env.rules.delete(id) }

    fun setEnabled(id: Long, enabled: Boolean) = viewModelScope.launch { env.rules.setEnabled(id, enabled) }

    fun deleteImported() = viewModelScope.launch { env.rules.deleteImported() }

    /** Liste einlesen, Doppelte überspringen, in Blöcken zu 500 einfügen, Meldung setzen. */
    fun import(uri: Uri, context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = readText(context, uri)
            if (text == null) {
                _importMessage.value = context.getString(R.string.rules_import_failed)
                return@launch
            }
            val existing = rules.value
                .filter { it.kind == RuleKind.DOMAIN && it.action == RuleAction.BLOCK }
                .mapTo(HashSet()) { it.target }
            val parsed = BlocklistParser.parse(text)
                .filter { it.target !in existing }
                .map { it.copy(note = IMPORT_NOTE) }
            parsed.chunked(IMPORT_CHUNK).forEach { env.rules.addAll(it) }
            _importMessage.value = context.getString(R.string.rules_import_done, parsed.size)
        }
    }

    fun clearImportMessage() {
        _importMessage.value = null
    }

    /** UTF-8, hart bei 20 MB abgebrochen. */
    private fun readText(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_IMPORT_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toString("UTF-8")
        }
    }.getOrNull()

    /** Apps mit Launcher-Icon, ohne NetMap selbst. */
    private fun loadApps(app: Application): List<InstallApp> = runCatching {
        val pm = app.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .map { InstallApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != app.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())

    private companion object {
        const val IMPORT_NOTE = "Import"
        const val IMPORT_CHUNK = 500
        const val MAX_IMPORT_BYTES = 20 * 1024 * 1024
        const val GERMAN = "de"
    }
}
