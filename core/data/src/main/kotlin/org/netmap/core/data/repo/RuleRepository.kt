package org.netmap.core.data.repo

import kotlinx.coroutines.flow.Flow
import org.netmap.core.data.db.RuleDao
import org.netmap.core.model.Rule
import org.netmap.core.model.RuleAction
import org.netmap.core.model.RuleKind

/** Sperr-Regeln: Lesen und Ändern. Kurformen für komplette App-Sperren. */
class RuleRepository(private val dao: RuleDao) {

    val rules: Flow<List<Rule>> = dao.all()

    suspend fun add(rule: Rule): Long = dao.insert(rule)

    /** Viele Regeln auf einmal (Listen-Import). */
    suspend fun addAll(rules: List<Rule>) = dao.insertAll(rules)

    /** Alle importierten Regeln (DOMAIN + BLOCK, Notiz „Import“) löschen. */
    suspend fun deleteImported(): Int = dao.deleteImported()

    suspend fun update(rule: Rule) = dao.update(rule)

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)

    /** Abgelaufene Regeln entfernen. */
    suspend fun deleteExpired(now: Long = System.currentTimeMillis()): Int = dao.deleteExpired(now)

    /** Komplettsperre einer App: BLOCK, netType ANY, ohne Zeitplan. */
    suspend fun blockApp(packageName: String): Long = add(
        Rule(
            kind = RuleKind.APP,
            target = packageName,
            action = RuleAction.BLOCK,
            createdAt = System.currentTimeMillis(),
        ),
    )

    /** Kompletterlaubnis einer App: ALLOW, netType ANY, ohne Zeitplan. */
    suspend fun allowApp(packageName: String): Long = add(
        Rule(
            kind = RuleKind.APP,
            target = packageName,
            action = RuleAction.ALLOW,
            createdAt = System.currentTimeMillis(),
        ),
    )

    companion object {
        fun of(db: org.netmap.core.data.db.NetMapDatabase) = RuleRepository(db.rules())
    }
}
