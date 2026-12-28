package com.lumafin.app.ledger

import java.util.Locale

/** Learn from the latest manual decisions, never silently infer a payment type.
 * Conflicting category choices disable the rule. No financial data leaves the device. */
object MerchantLearning {
    private fun merchant(party: String) = party.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    fun generic(party: String): Boolean {
        val p = merchant(party)
        return p.isBlank() || p.startsWith("alert from ") || p in setOf("shared receipt","unknown merchant")
    }
    fun apply(s: Snapshot, e: Evidence): Evidence {
        if (!e.kind.expense || e.category != "Other" || generic(e.party)) return e
        val choices = s.entries.mapNotNull { entry ->
            entry.canonical.takeIf { it.source == Source.MANUAL && it.kind.expense && it.status == Status.SETTLED &&
                it.currency == e.currency && merchant(it.party) == merchant(e.party) }?.category
        }.distinct()
        val category = choices.singleOrNull()?.takeUnless { it == "Other" || it.isBlank() } ?: return e
        return e.copy(category = category)
    }
}
