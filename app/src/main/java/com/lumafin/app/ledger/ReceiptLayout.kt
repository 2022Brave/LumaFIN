package com.lumafin.app.ledger

/** Reconstruct reading rows from OCR geometry, without manufacturing tokens.
 * Keep the original OCR reading order as a separate evidence pass. */
internal object ReceiptLayout {
    data class Line(val text:String,val left:Int,val top:Int,val bottom:Int)
    fun readingRows(lines:List<Line>):String {
        val sorted=lines.filter{it.text.isNotBlank()&&it.bottom>it.top}.sortedWith(compareBy({it.top},{it.left}))
        val rows=mutableListOf<MutableList<Line>>()
        for(line in sorted){
            val row=rows.lastOrNull()
            val anchor=row?.firstOrNull()
            val height=line.bottom-line.top
            val same=anchor!=null&&kotlin.math.abs((line.top+line.bottom)-(anchor.top+anchor.bottom))<=minOf(height,anchor.bottom-anchor.top)
            if(same)row!!.add(line) else rows.add(mutableListOf(line))
        }
        return rows.joinToString("\n"){row->row.sortedBy{it.left}.joinToString(" "){it.text.trim()}}
    }
}
