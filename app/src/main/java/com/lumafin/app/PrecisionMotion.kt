package com.lumafin.app

/** Motion math is independent of rendering and ledger state. */
internal object PrecisionMotion {
    const val PAGE_ENTER_MS=280
    const val PAGE_EXIT_MS=180
    const val SELECTION_MS=180
    const val CHART_MS=360
    const val DIGIT_MS=255
    const val MAX_STAGGER_MS=96
    fun stagger(index:Int,step:Int=18):Int=(index.coerceIn(0,24)*step.coerceIn(0,MAX_STAGGER_MS)).coerceAtMost(MAX_STAGGER_MS)
    fun direction(from:Int,to:Int)=if(to>=from)1 else -1

    data class BackTransform(val offsetFraction:Float,val scale:Float,val alpha:Float)
    fun backTransform(progress:Float,edge:Int):BackTransform{
        val p=if(progress.isFinite())progress.coerceIn(0f,1f) else 0f
        return BackTransform((if(edge<0)-1 else 1)*.16f*p,1f-.035f*p,1f-.12f*p)
    }
    /** Only compare compatible rendered formats; never parse or interpolate ledger amounts. */
    fun digitDirection(from:String,to:String):Int{
        val before=amountPattern(from)?:return 0
        if(before!=amountPattern(to))return 0
        val a=from.filter{it in '0'..'9'}
        val b=to.filter{it in '0'..'9'}
        val sign=if(from.any{it=='-'||it=='−'}||from.startsWith("(")&&from.endsWith(")"))-1 else 1
        return a.compareTo(b).coerceIn(-1,1)*-sign
    }
    fun normalized(values:List<Double>):List<Float>{
        if(values.isEmpty()||values.any{!it.isFinite()})return emptyList()
        val low=values.minOrNull()?:return emptyList()
        val high=values.maxOrNull()?:return emptyList()
        val span=high-low
        if(span==0.0||!span.isFinite())return List(values.size){.5f}
        return values.map{((it-low)/span).toFloat().coerceIn(0f,1f)}
    }
}
