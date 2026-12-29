package com.lumafin.app.ledger

import java.util.Locale

enum class CategoryOrigin { UNSPECIFIED, RULE, LEARNED, USER, PREFERENCE }
data class MerchantPreference(val merchant:String,val currency:String,val category:String?) {
    init {
        require(merchant==MerchantLearning.merchantKey(merchant)&&MerchantLearning.canRemember(merchant))
        require(java.util.Currency.getInstance(currency).defaultFractionDigits>=0)
        require(category==null || category in Ledger.quickCategories)
    }
}
data class CategorySuggestion(val category:String,val origin:CategoryOrigin)

/** Local, explainable categorization. Only explicit corrections teach; never infer payment type. */
object MerchantLearning {
    fun merchantKey(party:String)=party.trim().lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
    fun generic(party:String):Boolean {
        val p=merchantKey(party)
        return p.isBlank() || p.startsWith("alert from ") || p in setOf("shared receipt","unknown merchant","unknown","upi","payment","cash")
    }
    fun canRemember(party:String):Boolean = !generic(party)&&party.length in 2..120&&party.any(Char::isLetter)&&
        !Regex("(?i)@|https?://|\\d{6,}|\\b(?:account|card number|otp|pin)\\b").containsMatchIn(party)
    fun preference(s:Snapshot,e:Evidence):MerchantPreference? =
        s.merchantPreferences.firstOrNull{it.currency==e.currency&&it.merchant==merchantKey(e.party)}
    fun setPreference(s:Snapshot,party:String,currency:String,category:String?):Result {
        val next=MerchantPreference(merchantKey(party),currency,category)
        val others=s.merchantPreferences.filterNot{it.currency==currency&&it.merchant==next.merchant}
        require(others.size<1000){"Merchant preference limit reached"}
        return Result(s.copy(merchantPreferences=(others+next).sortedWith(compareBy({it.merchant},{it.currency}))),
            Outcome.ADDED,if(category==null)"Merchant will always need a category choice" else "Saved merchant preference for future uncategorized purchases")
    }
    fun removePreference(s:Snapshot,p:MerchantPreference):Result {
        return Result(s.copy(merchantPreferences=s.merchantPreferences.filterNot{it.merchant==p.merchant&&it.currency==p.currency}),Outcome.ADDED,"Merchant preference removed; past logs unchanged")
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
        val p=merchantKey(e.party)
        preference(s,e)?.let{pref->return pref.category?.let{CategorySuggestion(it,CategoryOrigin.PREFERENCE)}}
        val choices=s.entries.mapNotNull{entry->
            entry.canonical.takeIf{it.kind.expense&&it.status==Status.SETTLED&&it.currency==e.currency&&merchantKey(it.party)==p&&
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
