package com.lumafin.app.ledger

/** Small opt-in, user-trained nearest-neighbour classifier. Uses only merchant
 * tokens and explicit category corrections in the same currency. Never infers
 * amount, direction, identity, kind, duplicate identity, or auto-posts evidence. */
data class LocalCategoryHint(val category:String,val examples:Int)
object LocalCategoryModel {
    private val stop=setOf("and","the","for","shop","store","services","service","india","ltd","limited","pvt","private","payment","online","upi")
    private fun tokens(party:String):Set<String> =
        Regex("[\\p{L}]{3,}").findAll(MerchantLearning.merchantKey(party)).map{it.value}.filter{it !in stop}.take(16).toSet()
    fun suggest(s:Snapshot,e:Evidence):LocalCategoryHint? {
        if(e.status!=Status.SETTLED||(!e.kind.expense&&!(e.kind==Kind.UNKNOWN&&e.payment.outgoing))||
            e.category!="Other"||!MerchantLearning.learnable(e.party)||MerchantLearning.hasTeaching(s,e))return null
        val query=tokens(e.party)
        if(query.size<2)return null
        val examples=s.entries.asSequence().map{it.canonical}.filter{
            it.kind.expense&&it.status==Status.SETTLED&&it.currency==e.currency&&
            (it.categoryOrigin==CategoryOrigin.USER||it.categoryOrigin==CategoryOrigin.UNSPECIFIED&&it.source==Source.MANUAL)&&
            it.category in Ledger.quickCategories&&MerchantLearning.learnable(it.party)
        }.take(4000).groupBy{MerchantLearning.merchantKey(it.party)}
        val matches=examples.values.mapNotNull{rows->
            val category=rows.map{it.category}.distinct().singleOrNull()?:return@mapNotNull null
            val sample=tokens(rows.first().party)
            val common=query.intersect(sample).size
            val similarity=common.toDouble()/(query+sample).size.coerceAtLeast(1)
            category.takeIf{common>=2&&similarity>=.5}
        }
        val category=matches.distinct().singleOrNull()?:return null
        return if(matches.size>=2)LocalCategoryHint(category,matches.size) else null
    }
}
