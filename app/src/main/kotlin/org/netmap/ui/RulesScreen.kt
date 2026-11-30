package org.netmap.ui

import org.netmap.R
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.netmap.core.model.DaysMask
import org.netmap.core.model.ListMode
import org.netmap.core.model.NetType
import org.netmap.core.model.Rule
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleKind
import org.netmap.core.ui.AppIcon
import org.netmap.core.ui.countryFlag
import java.util.concurrent.TimeUnit

@Composable
fun RulesScreen(vm: RulesViewModel) {
    val context = LocalContext.current
    val listMode by vm.listMode.collectAsStateWithLifecycle()
    val rules by vm.rules.collectAsStateWithLifecycle()
    val apps by vm.apps.collectAsStateWithLifecycle()
    val importMessage by vm.importMessage.collectAsStateWithLifecycle()

    var search by rememberSaveable { mutableStateOf("") }
    var editorRule by remember { mutableStateOf<Rule?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteId by remember { mutableStateOf<Long?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.import(it, context) }
    }
    LaunchedEffect(importMessage) {
        val msg = importMessage ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
        vm.clearImportMessage()
    }

    val needsUsageAccess = rules.any { it.foregroundOnly || it.backgroundOnly }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "mode") {
            ModeSection(listMode, vm::setListMode)
        }
        if (needsUsageAccess && !hasUsageAccess(context)) {
            item(key = "usage") { UsageAccessCard(context) }
        }
        item(key = "import") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("text/*")) }) {
                    Text(stringResource(R.string.rules_import))
                }
                OutlinedButton(onClick = { vm.deleteImported() }) {
                    Text(stringResource(R.string.rules_delete_imported))
                }
            }
        }
        item(key = "apps-header") {
            SectionTitle(stringResource(R.string.rules_section_apps))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.rules_search_apps)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Filled.Clear, null) }
                },
            )
        }
        val blockedApps = rules.filter { it.kind == RuleKind.APP && it.action == RuleAction.BLOCK }.mapTo(HashSet()) { it.target }
        val allowedApps = rules.filter { it.kind == RuleKind.APP && it.action == RuleAction.ALLOW }.mapTo(HashSet()) { it.target }
        val filteredApps = apps.filter { search.isBlank() || it.label.contains(search, true) || it.packageName.contains(search, true) }
        items(filteredApps, key = { "app:${it.packageName}" }) { appEntry ->
            val blocked = appEntry.packageName in blockedApps
            val allowed = appEntry.packageName in allowedApps
            val checked = if (listMode == ListMode.ALLOWLIST) allowed else blocked
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(appEntry.packageName, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    appEntry.label,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(if (listMode == ListMode.ALLOWLIST) R.string.rules_switch_allow else R.string.rules_switch_block),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Switch(checked = checked, onCheckedChange = { on -> vm.setAppRule(appEntry.packageName, if (listMode == ListMode.ALLOWLIST) on else if (on) false else null) })
            }
        }
        item(key = "rules-header") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(stringResource(R.string.rules_section_rules))
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { editorRule = null; showEditor = true }) {
                    Icon(Icons.Filled.Add, stringResource(R.string.rules_new))
                }
            }
        }
        if (rules.isEmpty()) {
            item(key = "rules-empty") {
                Text(stringResource(R.string.rules_empty), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(rules, key = { "rule:${it.id}" }) { rule ->
            RuleRow(
                rule,
                apps,
                onToggle = { vm.setEnabled(rule.id, !rule.enabled) },
                onEdit = { editorRule = rule; showEditor = true },
                onDelete = { deleteId = rule.id },
            )
        }
    }

    if (showEditor) {
        RuleEditorDialog(
            initial = editorRule,
            apps = apps,
            countries = vm.countries,
            onSave = {
                vm.save(it)
                showEditor = false
            },
            onDismiss = { showEditor = false },
        )
    }
    deleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(stringResource(R.string.rules_delete_title)) },
            text = { Text(stringResource(R.string.rules_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = { vm.delete(id); deleteId = null }) { Text(stringResource(R.string.rules_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteId = null }) { Text(stringResource(R.string.rules_cancel)) }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun ModeSection(mode: ListMode, onSet: (ListMode) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        ModeOption(
            selected = mode == ListMode.BLOCKLIST,
            title = stringResource(R.string.rules_mode_blocklist),
            desc = stringResource(R.string.rules_mode_blocklist_desc),
        ) { onSet(ListMode.BLOCKLIST) }
        ModeOption(
            selected = mode == ListMode.ALLOWLIST,
            title = stringResource(R.string.rules_mode_allowlist),
            desc = stringResource(R.string.rules_mode_allowlist_desc),
        ) { onSet(ListMode.ALLOWLIST) }
    }
}

@Composable
private fun ModeOption(selected: Boolean, title: String, desc: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun UsageAccessCard(context: Context) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.rules_usage_access), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.rules_usage_access_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { openUsageAccess(context) }) {
                Text(stringResource(R.string.rules_open_usage_access))
            }
        }
    }
}

@Composable
private fun RuleRow(rule: Rule, apps: List<InstallApp>, onToggle: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(kindIcon(rule.kind), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActionChip(rule.action)
                Spacer(Modifier.width(8.dp))
                Text(
                    targetLabel(rule, apps),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                conditionsLabel(rule),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            rule.note?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = rule.enabled, onCheckedChange = { onToggle() })
        IconButton(onClick = onDelete) { Icon(Icons.Filled.Clear, stringResource(R.string.rules_delete)) }
    }
}

@Composable
private fun ActionChip(action: RuleAction) {
    val (color, text) = when (action) {
        RuleAction.BLOCK -> MaterialTheme.colorScheme.error to stringResource(R.string.rules_chip_blocked)
        RuleAction.ALLOW -> Color(0xFF2E7D32) to stringResource(R.string.rules_chip_allowed)
    }
    Text(
        text,
        Modifier
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

private fun kindIcon(kind: RuleKind) = when (kind) {
    RuleKind.APP -> Icons.Filled.Android
    RuleKind.IP -> Icons.Filled.Dns
    RuleKind.COUNTRY -> Icons.Filled.Flag
    RuleKind.DOMAIN -> Icons.Filled.Language
}

@Composable
private fun targetLabel(rule: Rule, apps: List<InstallApp>): String = when (rule.kind) {
    RuleKind.APP -> apps.firstOrNull { it.packageName == rule.target }?.label ?: rule.target
    else -> rule.target
}

@Composable
private fun conditionsLabel(rule: Rule): String {
    val parts = mutableListOf<String>()
    when (rule.netType) {
        NetType.WIFI -> parts.add(stringResource(R.string.rules_cond_wifi))
        NetType.MOBILE -> parts.add(stringResource(R.string.rules_cond_mobile))
        NetType.ANY -> Unit
    }
    if (rule.foregroundOnly) parts.add(stringResource(R.string.rules_cond_foreground))
    if (rule.backgroundOnly) parts.add(stringResource(R.string.rules_cond_background))
    if (rule.scheduleStartMin != null && rule.scheduleEndMin != null) {
        parts.add(formatMinutes(rule.scheduleStartMin!!) + "–" + formatMinutes(rule.scheduleEndMin!!) + " " + daysLabel(rule.daysMask))
    }
    rule.expiresAt?.let { parts.add(stringResource(R.string.rules_cond_expires, formatExpires(it))) }
    return parts.joinToString(" · ")
}

@Composable
private fun daysLabel(mask: Int): String {
    if (mask == DaysMask.ALL_DAYS || mask == 0) return ""
    if (mask == (DaysMask.MONDAY or DaysMask.TUESDAY or DaysMask.WEDNESDAY or DaysMask.THURSDAY or DaysMask.FRIDAY)) {
        return stringResource(R.string.rules_days_weekdays)
    }
    val names = listOf(
        DaysMask.MONDAY to stringResource(R.string.rules_day_mon),
        DaysMask.TUESDAY to stringResource(R.string.rules_day_tue),
        DaysMask.WEDNESDAY to stringResource(R.string.rules_day_wed),
        DaysMask.THURSDAY to stringResource(R.string.rules_day_thu),
        DaysMask.FRIDAY to stringResource(R.string.rules_day_fri),
        DaysMask.SATURDAY to stringResource(R.string.rules_day_sat),
        DaysMask.SUNDAY to stringResource(R.string.rules_day_sun),
    ).filter { (bit, _) -> mask and bit != 0 }.map { (_, name) -> name }
    return names.joinToString(",")
}

private fun formatMinutes(min: Int): String =
    String.format(java.util.Locale.ROOT, "%02d:%02d", min / 60, min % 60)

@Composable
private fun formatExpires(at: Long): String =
    org.netmap.core.ui.formatDateTime(at) + " (" + stringResource(R.string.rules_in_hours, TimeUnit.MILLISECONDS.toHours(at - System.currentTimeMillis()).coerceAtLeast(0)) + ")"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleEditorDialog(
    initial: Rule?,
    apps: List<InstallApp>,
    countries: List<CountryOption>,
    onSave: (Rule) -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by remember { mutableStateOf(initial?.kind ?: RuleKind.APP) }
    var action by remember { mutableStateOf(initial?.action ?: RuleAction.BLOCK) }
    var netType by remember { mutableStateOf(initial?.netType ?: NetType.ANY) }
    var foregroundOnly by remember { mutableStateOf(initial?.foregroundOnly ?: false) }
    var backgroundOnly by remember { mutableStateOf(initial?.backgroundOnly ?: false) }
    var scheduleOn by remember { mutableStateOf(initial?.scheduleStartMin != null) }
    var startMin by remember { mutableStateOf(initial?.scheduleStartMin ?: 22 * 60) }
    var endMin by remember { mutableStateOf(initial?.scheduleEndMin ?: 6 * 60) }
    var days by remember { mutableStateOf(initial?.daysMask ?: DaysMask.ALL_DAYS) }
    var expiryChoice by remember { mutableStateOf<ExpiryChoice?>(null) }
    var note by remember { mutableStateOf(initial?.note.orEmpty().let { if (it == "Import") "" else it }) }
    var target by remember { mutableStateOf(initial?.target.orEmpty()) }
    var selectedApp by remember {
        mutableStateOf(
            initial?.takeIf { it.kind == RuleKind.APP }
                ?.let { apps.firstOrNull { a -> a.packageName == it.target } ?: InstallApp(it.target, it.target) },
        )
    }
    var selectedCountry by remember {
        mutableStateOf(
            initial?.takeIf { it.kind == RuleKind.COUNTRY }
                ?.let { countries.firstOrNull { c -> c.code == it.target } ?: CountryOption(it.target, it.target) },
        )
    }
    var showAppPicker by remember { mutableStateOf(false) }
    var showCountryPicker by remember { mutableStateOf(false) }
    var showTimeFrom by remember { mutableStateOf(false) }
    var showTimeTo by remember { mutableStateOf(false) }

    fun visibilityIs(fg: Boolean, bg: Boolean) = foregroundOnly == fg && backgroundOnly == bg

    val targetError = when (kind) {
        RuleKind.APP -> selectedApp == null
        RuleKind.COUNTRY -> selectedCountry == null
        RuleKind.IP -> !isIpValid(target)
        RuleKind.DOMAIN -> !target.contains('.')
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                stringResource(if (initial == null) R.string.rules_new else R.string.rules_edit),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.padding(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RuleKind.entries.forEach { k ->
                    FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(kindLabel(k)) })
                }
            }
            when (kind) {
                RuleKind.APP -> Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { showAppPicker = true }) {
                        Text(selectedApp?.label ?: stringResource(R.string.rules_pick_app))
                    }
                }
                RuleKind.COUNTRY -> Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { showCountryPicker = true }) {
                        Text(
                            (selectedCountry?.let { countryFlag(it.code) + " " + it.name } ?: "")
                                .ifEmpty { stringResource(R.string.rules_pick_country) },
                        )
                    }
                }
                RuleKind.IP -> OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text(stringResource(R.string.kind_ip)) },
                    singleLine = true,
                    isError = target.isNotEmpty() && !isIpValid(target),
                    supportingText = if (target.isNotEmpty() && !isIpValid(target)) {
                        { Text(stringResource(R.string.rules_err_ip)) }
                    } else {
                        null
                    },
                )
                RuleKind.DOMAIN -> OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text(stringResource(R.string.kind_domain)) },
                    singleLine = true,
                    isError = target.isNotEmpty() && !target.contains('.'),
                    supportingText = if (target.isNotEmpty() && !target.contains('.')) {
                        { Text(stringResource(R.string.rules_err_domain)) }
                    } else {
                        null
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = action == RuleAction.BLOCK,
                    onClick = { action = RuleAction.BLOCK },
                    label = { Text(stringResource(R.string.rules_chip_blocked)) },
                )
                FilterChip(
                    selected = action == RuleAction.ALLOW,
                    onClick = { action = RuleAction.ALLOW },
                    label = { Text(stringResource(R.string.rules_chip_allowed)) },
                )
            }
            Spacer(Modifier.padding(4.dp))
            Text(stringResource(R.string.rules_net), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NetType.entries.forEach { n ->
                    FilterChip(selected = netType == n, onClick = { netType = n }, label = { Text(netLabel(n)) })
                }
            }
            Text(stringResource(R.string.rules_visibility), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = visibilityIs(false, false), onClick = { foregroundOnly = false; backgroundOnly = false }, label = { Text(stringResource(R.string.rules_vis_always)) })
                FilterChip(selected = visibilityIs(true, false), onClick = { foregroundOnly = true; backgroundOnly = false }, label = { Text(stringResource(R.string.rules_vis_foreground)) })
                FilterChip(selected = visibilityIs(false, true), onClick = { foregroundOnly = false; backgroundOnly = true }, label = { Text(stringResource(R.string.rules_vis_background)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.rules_schedule), Modifier.weight(1f))
                Switch(checked = scheduleOn, onCheckedChange = { scheduleOn = it })
            }
            if (scheduleOn) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showTimeFrom = true }) { Text(formatMinutes(startMin)) }
                    Text("–")
                    OutlinedButton(onClick = { showTimeTo = true }) { Text(formatMinutes(endMin)) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayChips(days) { days = it }
                }
            }
            Text(stringResource(R.string.rules_expiry), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = expiryChoice == null, onClick = { expiryChoice = null }, label = { Text(stringResource(R.string.rules_expiry_none)) })
                ExpiryChoice.entries.forEach { e ->
                    FilterChip(selected = expiryChoice == e, onClick = { expiryChoice = e }, label = { Text(expiryLabel(e)) })
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.rules_note)) },
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.rules_cancel)) }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = !targetError,
                    onClick = {
                        val now = System.currentTimeMillis()
                        val t = when (kind) {
                            RuleKind.APP -> selectedApp!!.packageName
                            RuleKind.COUNTRY -> selectedCountry!!.code
                            else -> target.trim().trimEnd('.').lowercase()
                        }
                        onSave(
                            Rule(
                                id = initial?.id ?: 0,
                                kind = kind,
                                target = t,
                                action = action,
                                netType = netType,
                                foregroundOnly = foregroundOnly,
                                backgroundOnly = backgroundOnly,
                                scheduleStartMin = if (scheduleOn) startMin else null,
                                scheduleEndMin = if (scheduleOn) endMin else null,
                                daysMask = days,
                                enabled = initial?.enabled ?: true,
                                expiresAt = expiryChoice?.let { now + it.millis },
                                createdAt = initial?.createdAt ?: now,
                                note = note.ifBlank { null },
                            ),
                        )
                    },
                ) { Text(stringResource(R.string.rules_save)) }
            }
        }
    }

    if (showAppPicker) {
        PickerDialog(stringResource(R.string.rules_pick_app), onDismiss = { showAppPicker = false }) { query ->
            apps.filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }
                .forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            selectedApp = a
                            target = a.packageName
                            showAppPicker = false
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(a.packageName, size = 28.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
        }
    }
    if (showCountryPicker) {
        PickerDialog(stringResource(R.string.rules_pick_country), onDismiss = { showCountryPicker = false }) { query ->
            countries.filter { query.isBlank() || it.name.contains(query, true) || it.code.contains(query, true) }
                .forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            selectedCountry = c
                            target = c.code
                            showCountryPicker = false
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(countryFlag(c.code))
                        Spacer(Modifier.width(8.dp))
                        Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
        }
    }
    if (showTimeFrom || showTimeTo) {
        val isFrom = showTimeFrom
        val state = rememberTimePickerState(
            initialHour = (if (isFrom) startMin else endMin) / 60,
            initialMinute = (if (isFrom) startMin else endMin) % 60,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimeFrom = false; showTimeTo = false },
            title = { Text(stringResource(if (isFrom) R.string.rules_from else R.string.rules_to)) },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    if (isFrom) startMin = state.hour * 60 + state.minute else endMin = state.hour * 60 + state.minute
                    showTimeFrom = false
                    showTimeTo = false
                }) { Text(stringResource(R.string.rules_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimeFrom = false; showTimeTo = false }) { Text(stringResource(R.string.rules_cancel)) }
            },
        )
    }
}

enum class ExpiryChoice(val millis: Long) {
    H1(TimeUnit.HOURS.toMillis(1)),
    H8(TimeUnit.HOURS.toMillis(8)),
    H24(TimeUnit.HOURS.toMillis(24)),
    D7(TimeUnit.DAYS.toMillis(7)),
}

@Composable
private fun expiryLabel(e: ExpiryChoice): String = stringResource(
    when (e) {
        ExpiryChoice.H1 -> R.string.rules_expiry_1h
        ExpiryChoice.H8 -> R.string.rules_expiry_8h
        ExpiryChoice.H24 -> R.string.rules_expiry_24h
        ExpiryChoice.D7 -> R.string.rules_expiry_7d
    },
)

@Composable
private fun kindLabel(k: RuleKind): String = stringResource(
    when (k) {
        RuleKind.APP -> R.string.kind_app
        RuleKind.IP -> R.string.kind_ip
        RuleKind.COUNTRY -> R.string.kind_country
        RuleKind.DOMAIN -> R.string.kind_domain
    },
)

@Composable
private fun netLabel(n: NetType): String = stringResource(
    when (n) {
        NetType.ANY -> R.string.rules_net_all
        NetType.WIFI -> R.string.rules_net_wifi
        NetType.MOBILE -> R.string.rules_net_mobile
    },
)

@Composable
private fun DayChips(mask: Int, onToggle: (Int) -> Unit) {
    val days = listOf(
        DaysMask.MONDAY to R.string.rules_day_mon,
        DaysMask.TUESDAY to R.string.rules_day_tue,
        DaysMask.WEDNESDAY to R.string.rules_day_wed,
        DaysMask.THURSDAY to R.string.rules_day_thu,
        DaysMask.FRIDAY to R.string.rules_day_fri,
        DaysMask.SATURDAY to R.string.rules_day_sat,
        DaysMask.SUNDAY to R.string.rules_day_sun,
    )
    days.forEach { (bit, res) ->
        FilterChip(
            selected = mask and bit != 0,
            onClick = { onToggle(mask xor bit) },
            label = { Text(stringResource(res)) },
        )
    }
}

/** Einfacher Dialog mit Suche für App- und Länder-Auswahl. */
@Composable
private fun PickerDialog(title: String, onDismiss: () -> Unit, content: @Composable (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.rules_search_apps)) },
            )
            LazyColumn(Modifier.fillMaxWidth()) {
                item { content(query) }
            }
        }
    }
}

private fun isIpValid(s: String): Boolean {
    val t = s.trim()
    if (t.isEmpty()) return false
    if (t.contains(':')) return t.all { it.isHexOrColon() }
    return t.split('.').size == 4 && t.split('.').all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it.isDigit() } && p.toInt() <= 255 }
}

private fun Char.isHexOrColon(): Boolean = isDigit() || this == ':' || this in 'a'..'f' || this in 'A'..'F'

private fun hasUsageAccess(ctx: Context): Boolean {
    val appOps = ctx.getSystemService(AppOpsManager::class.java) ?: return false
    val mode = appOps.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        ctx.packageName,
    )
    return mode == AppOpsManager.MODE_ALLOWED
}

private fun openUsageAccess(ctx: Context) = runCatching {
    ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
