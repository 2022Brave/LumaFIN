package com.lumafin.app.ledger

/** Small opt-in, user-trained nearest-neighbour classifier. Uses only merchant
 * tokens and explicit category corrections in the same currency. Never infers
 * amount, direction, identity, kind, duplicate identity, or auto-posts evidence. */
data class LocalCategoryHint(val category:String,val examples:Int)
object LocalCategoryModel {
    private val stop=setOf("and","the","for","shop","store","services","service","india","ltd","limited","pvt","private","payment","online","upi")
    private val words=Regex("[\\p{L}]{3,}")
    private fun tokens(party:String):Set<String> =
        words.findAll(party).map{it.value}.filter{it !in stop}.take(16).toSet()
    private fun related(query:Set<String>,sample:Set<String>):Boolean{
        val common=query.intersect(sample).size
        return common>=2&&common.toDouble()/(query+sample).size.coerceAtLeast(1)>=.5
    }
    fun suggest(s:Snapshot,e:Evidence):LocalCategoryHint? {
        if(e.status!=Status.SETTLED||(!e.kind.expense&&!(e.kind==Kind.UNKNOWN&&e.payment.outgoing))||
            e.category!="Other"||!MerchantLearning.learnable(e.party)||MerchantLearning.hasTeaching(s,e))return null
        val query=tokens(MerchantLearning.alias(e.party)?:return null)
        if(query.size<2)return null
        // Only matching merchant aliases are retained. Repeated rows from one
        // merchant are one example; conflicting corrections veto instead of
        // disappearing from the training set. Never silently truncate evidence.
        val examples=mutableMapOf<String,MutableSet<String>>()
        for(entry in s.entries){
            val row=entry.canonical
            if(!row.kind.expense||row.status!=Status.SETTLED||row.currency!=e.currency||
                !(row.categoryOrigin==CategoryOrigin.USER||row.categoryOrigin==CategoryOrigin.UNSPECIFIED&&row.source==Source.MANUAL))continue
            val alias=MerchantLearning.alias(row.party)?:continue
            if(!related(query,tokens(alias)))continue
            examples.getOrPut(alias){mutableSetOf()}.add(row.category)
            if(examples.size>4000)return null
        }
        if(examples.size<2||examples.values.any{it.size!=1})return null
        val category=examples.values.flatten().distinct().singleOrNull()?.takeIf{it in Ledger.quickCategories}?:return null
        // A similar merchant explicitly marked "always ask" or categorized
        // differently is negative evidence, never a signal to auto-post.
        if(s.merchantPreferences.any{p->p.currency==e.currency&&
                MerchantLearning.alias(p.merchant)?.let{related(query,tokens(it))}==true&&p.category!=category})return null
        return LocalCategoryHint(category,examples.size)
    }
}
