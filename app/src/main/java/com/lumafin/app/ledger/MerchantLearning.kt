package com.lumafin.app.ledger

import java.util.Locale

enum class CategoryOrigin { UNSPECIFIED, RULE, LEARNED, USER }
data class CategorySuggestion(val category:String,val origin:CategoryOrigin)

/** Local, explainable categorization. Only explicit corrections teach; never infer payment type. */
object MerchantLearning {
    private fun merchant(party:String)=party.trim().lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
    fun generic(party:String):Boolean {
        val p=merchant(party)
        return p.isBlank() || p.startsWith("alert from ") || p in setOf("shared receipt","unknown merchant","unknown","upi","payment","cash")
    }
    private val rules=listOf(
        "Chai" to "\\b(?:chai|tea stall|tea shop)\\b",
        "Coffee" to "\\b(?:coffee|espresso|cafe|café)\\b",
        "Parking" to "\\b(?:parking|car park)\\b",
        "Fuel" to "\\b(?:petrol pump|fuel station|filling station|diesel pump)\\b",
        "Tolls" to "\\b(?:toll plaza)\\b",
        "Groceries" to "\\b(?:supermarket|grocery|groceries)\\b",
        "Health" to "\\b(?:pharmacy|chemist shop)\\b",
        "Transport" to "\\b(?:taxi|cab service)\\b",
        "Stay" to "\\b(?:hotel|guest house)\\b",
        "Food" to "\\b(?:restaurant|dhaba|canteen|bakery)\\b"
    ).map{(c,p)->c to Regex(p)}
    fun suggest(s:Snapshot,e:Evidence):CategorySuggestion? {
        if(e.status!=Status.SETTLED || (!e.kind.expense && !(e.kind==Kind.UNKNOWN&&e.payment.outgoing)) || generic(e.party))return null
        val p=merchant(e.party)
        val choices=s.entries.mapNotNull{entry->
            entry.canonical.takeIf{it.kind.expense&&it.status==Status.SETTLED&&it.currency==e.currency&&merchant(it.party)==p&&
                (it.categoryOrigin==CategoryOrigin.USER || it.categoryOrigin==CategoryOrigin.UNSPECIFIED&&it.source==Source.MANUAL)
            }?.category
        }.distinct()
        if(choices.isNotEmpty())return choices.singleOrNull()?.takeIf{it.isNotBlank()&&it!="Other"}?.let{CategorySuggestion(it,CategoryOrigin.LEARNED)}
        return rules.filter{it.second.containsMatchIn(p)}.map{it.first}.distinct().singleOrNull()?.let{CategorySuggestion(it,CategoryOrigin.RULE)}
    }
    fun apply(s:Snapshot,e:Evidence):Evidence {
        if(!e.kind.expense || e.category!="Other" || e.categoryOrigin==CategoryOrigin.USER)return e
        val suggestion=suggest(s,e)?:return e
        return e.copy(category=suggestion.category,categoryOrigin=suggestion.origin)
    }
}
