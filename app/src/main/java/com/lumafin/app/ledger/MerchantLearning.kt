package com.lumafin.app.ledger

import java.util.Locale
import java.text.Normalizer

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
    // Never merge different businesses by fuzzy spelling, UPI handles, order
    // IDs, or prefixes. Only normalize typography for learned category hints;
    // exact persisted preference keys and transaction matching stay unchanged.
    private val processorNames=setOf("paytm","paytm payments bank","phonepe","phonepe payments","google pay","gpay",
        "bhim","cred","cred pay","amazon pay","upi payment","razorpay","cashfree","cashfree payments","billdesk")
    private fun validAlias(party:String)=canRemember(party)&&merchantKey(party) !in processorNames
    fun learnable(party:String)=alias(party)!=null
    internal fun alias(party:String):String?{
        if(!validAlias(party))return null
        val normalized=Normalizer.normalize(party,Normalizer.Form.NFKC)
            .replace(Regex("[‐‑‒–—−]"),"-").replace('’','\'').replace('‘','\'')
        val result=merchantKey(normalized)
        return result.takeIf{validAlias(it)}
    }
    /** Do not use approximate matching when the user has already taught this alias,
     * including an explicit always-ask preference or conflicting choices. */
    fun hasTeaching(s:Snapshot,e:Evidence):Boolean {
        val normalized=alias(e.party)?:return true
        return s.merchantPreferences.any{it.currency==e.currency&&alias(it.merchant)==normalized}||
            s.entries.any{val prior=it.canonical;prior.kind.expense&&prior.status==Status.SETTLED&&prior.currency==e.currency&&alias(prior.party)==normalized&&
                (prior.categoryOrigin==CategoryOrigin.USER||prior.source==Source.MANUAL&&prior.categoryOrigin==CategoryOrigin.UNSPECIFIED)}
    }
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
        "Chai" to "\\b(?:chai|tea stall|tea shop|tea house)\\b",
        "Coffee" to "\\b(?:coffee|espresso|cafe|café)\\b",
        "Parking" to "\\b(?:parking|car park)\\b",
        "Fuel" to "\\b(?:petrol pump|fuel station|filling station|diesel pump|fuel outlet|petrol bunk)\\b",
        "Tolls" to "\\b(?:toll plaza|toll gate)\\b",
        "Groceries" to "\\b(?:supermarket|grocery|groceries|dmart|d-mart|bigbasket|kirana)\\b",
        "Health" to "\\b(?:pharmacy|chemist shop|medical store|diagnostic centre|diagnostic center|dental clinic|eye clinic)\\b",
        "Transport" to "\\b(?:taxi|cab service|metro rail|bus service)\\b",
        "Stay" to "\\b(?:hotel|guest house)\\b",
        "Food" to "\\b(?:restaurant|dhaba|canteen|bakery|sweet shop|mithai)\\b"
    ).map{(c,p)->c to Regex(p)}
    fun suggest(s:Snapshot,e:Evidence):CategorySuggestion? {
        if(e.status!=Status.SETTLED || (!e.kind.expense && !(e.kind==Kind.UNKNOWN&&e.payment.outgoing)))return null
        val p=alias(e.party)?:return null
        preference(s,e)?.let{pref->return pref.category?.let{CategorySuggestion(it,CategoryOrigin.PREFERENCE)}}
        val aliases=s.merchantPreferences.filter{it.currency==e.currency&&alias(it.merchant)==p}
        if(aliases.isNotEmpty()){
            val categories=aliases.map{it.category}.distinct()
            return categories.singleOrNull()?.let{CategorySuggestion(it,CategoryOrigin.PREFERENCE)}
        }
        val choices=s.entries.mapNotNull{entry->
            entry.canonical.takeIf{it.kind.expense&&it.status==Status.SETTLED&&it.currency==e.currency&&alias(it.party)==p&&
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

    /** Group once per ledger rather than scanning the complete history for
     * every uncategorized transaction during a bulk review. */
    fun bulkUncategorized(s:Snapshot):Map<String,Evidence>{
        val history=s.entries.groupBy{alias(it.canonical.party) to it.canonical.currency}
        val preferences=s.merchantPreferences.groupBy{alias(it.merchant) to it.currency}
        val cached=mutableMapOf<Pair<String,String>,CategorySuggestion?>()
        val result=mutableMapOf<String,Evidence>()
        for(entry in s.entries){
            val e=entry.canonical
            if(entry.revisions.isNotEmpty()||!Ledger.needsSorting(e))continue
            val normalized=alias(e.party)?:continue
            val group=normalized to e.currency
            val exact=merchantKey(e.party) to e.currency
            if(exact !in cached){
                val scope=s.copy(entries=history[group].orEmpty(),merchantPreferences=preferences[group].orEmpty())
                cached[exact]=suggest(scope,e)
            }
            val suggestion=cached[exact]?:continue
            result[entry.id]=e.copy(category=suggestion.category,categoryOrigin=suggestion.origin)
        }
        return result
    }

    /** Explicit preference or consistent user corrections outrank an automatic
     * receipt category hint for a new purchase only. Never change an entered
     * purchase, fee/toll, or fuel receipt with measured volume. */
    fun applyIncoming(s:Snapshot,e:Evidence):Evidence{
        if(e.category=="Other")return apply(s,e)
        if(e.kind!=Kind.PURCHASE||e.status!=Status.SETTLED||e.source !in setOf(Source.SMS,Source.NOTIFICATION,Source.RECEIPT,Source.SHARED_TEXT)||
            e.categoryOrigin !in setOf(CategoryOrigin.UNSPECIFIED,CategoryOrigin.RULE)||e.fuelPurchasedMillilitres!=null)return e
        val suggestion=suggest(s,e)?.takeIf{it.origin in setOf(CategoryOrigin.PREFERENCE,CategoryOrigin.LEARNED)}
        if(suggestion!=null)return e.copy(category=suggestion.category,categoryOrigin=suggestion.origin)
        // An explicit always-ask preference or conflicting settled user
        // corrections also block the parser's automatic category hint.
        if(alias(e.party)!=null && hasTeaching(s,e))
            return e.copy(category="Other",categoryOrigin=CategoryOrigin.UNSPECIFIED)
        return e
    }
}
