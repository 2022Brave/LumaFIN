package com.lumafin.app.storage

import com.lumafin.app.ledger.*

/** Validate a decoded portable snapshot before staging any original, or
 * writing a backup advertised as restorable. Never repair/delete records
 * silently. Older merged canonical rows need only retain their source key,
 * not an exact copy of the merged fields. */
object BackupValidation {
    internal fun exactInteger(value:Any):Long = when(value){
        is Int -> value.toLong()
        is Long -> value
        else -> throw IllegalArgumentException("Expected an exact integer in backup")
    }

    fun validate(s:Snapshot) {
        require(s.entries.map{it.id}.distinct().size==s.entries.size&&s.entries.all{it.id.isNotBlank()&&it.evidence.isNotEmpty()}){"Invalid transaction IDs"}
        val owners=mutableMapOf<String,String>()
        for(entry in s.entries){
            require(entry.evidence.any{it.key==entry.canonical.key}){"Canonical source is missing"}
            for(evidence in entry.evidence){
                val previous=owners.putIfAbsent(evidence.key,entry.id)
                require(previous==null||previous==entry.id){"One source belongs to multiple recorded transactions"}
            }
        }
        // A conflicting source ID can legitimately coexist in the review
        // queue; do not reject that review or remove legacy evidence.
        require(s.receipts.map{it.fingerprint}.distinct().size==s.receipts.size){"Duplicate receipt identity"}
        require(s.reviews.map{it.id}.distinct().size==s.reviews.size&&s.reviews.all{it.id.isNotBlank()}){"Duplicate review identity"}
        val pastIds=s.reviewHistory.map{it.original.id}.toSet()
        require(pastIds.size==s.reviewHistory.size&&s.reviews.none{it.id in pastIds}){"Invalid review decision history"}
        require(s.categoryBudgets.map{it.currency to it.category}.distinct().size==s.categoryBudgets.size)
        require(s.budgets.map{it.currency to it.trip}.distinct().size==s.budgets.size)
        require(s.vehicleTrips.map{it.id}.distinct().size==s.vehicleTrips.size){"Duplicate vehicle trip"}
        require(s.carTrips.all{it.valid()}&&s.carTrips.map{it.id}.distinct().size==s.carTrips.size)
        val entries=s.entries.associateBy{it.id}
        val linked=s.entries.filter{it.canonical.kind.adjustment&&it.canonical.status==Status.SETTLED}.groupBy{it.canonical.originalId}
        linked.forEach{(id,rows)->
            val original=requireNotNull(entries[id]?.canonical){"Missing original purchase"}
            require(original.kind.expense&&original.status==Status.SETTLED&&rows.all{it.canonical.currency==original.currency}){"Invalid linked return"}
            require(rows.fold(0L){sum,row->Math.addExact(sum,row.canonical.minor)}<=original.minor){"Returns exceed original purchase"}
        }
        // An authenticated archive can still contain impossible aggregate
        // values. A restored ledger must not overflow its financial totals.
        s.entries.map{it.canonical.currency}.distinct().forEach{Ledger.totals(s,it)}
    }
}
