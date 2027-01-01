package com.lumafin.app.storage

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.lumafin.app.ledger.*
import java.io.OutputStream
import java.time.ZoneId
import java.time.LocalDate

object Reports {
    fun csv(snapshot: Snapshot, stream: OutputStream,range:DateRange?=null,zone:ZoneId=ZoneId.systemDefault(),asOf:LocalDate=LocalDate.now(zone)) {
        stream.bufferedWriter(Charsets.UTF_8).apply { ReportRows.scopedCsv(snapshot,this,range,zone,asOf); flush() }
    }

    fun pdf(snapshot: Snapshot, stream: OutputStream,range:DateRange?=null,zone:ZoneId=ZoneId.systemDefault(),asOf:LocalDate=LocalDate.now(zone)) {
        val observed=Ledger.observedThrough(snapshot,asOf,zone)
        val scoped=ReportRows.scoped(observed,range,zone)
        val document = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val width = 595; val height = 842
        var number = 0
        var page = document.startPage(PdfDocument.PageInfo.Builder(width,height,++number).create())
        var y = 0f
        fun text(value: String, x: Float, at: Float, size: Float = 12f, bold: Boolean = false, color: Int = Color.rgb(30,39,44), maxWidth:Float = 510f) {
            paint.color = color; paint.textSize = size
            paint.typeface = if(bold) Typeface.create("sans-serif",Typeface.BOLD) else Typeface.create("sans-serif",Typeface.NORMAL)
            val clean = value.replace(Regex("[\\r\\n\\t]"), " ")
            val count = paint.breakText(clean,true,maxWidth-12f,null)
            page.canvas.drawText(if(count < clean.length) clean.take(count) + "…" else clean,x,at,paint)
        }
        fun heading() {
            text("LumaFIN  /  Expense report",42f,49f,22f,true)
            text("Normalized ledger • page $number",42f,70f,10f)
            text(range?.let{"${it.start} through ${it.end} (${zone.id})"}?:"All recorded dates",42f,83f,9f)
            text("Recorded through $asOf · excludes future-dated entries",42f,96f,9f)
            y=116f
        }
        fun room(lines: Float) {
            if (y+lines>800f) {
                document.finishPage(page)
                page=document.startPage(PdfDocument.PageInfo.Builder(width,height,++number).create()); heading()
            }
        }
        try {
            heading()
            text("Confirmed totals (separate currencies)",42f,y,14f,true); y+=24f
            for(code in scoped.map { it.entry.canonical.currency }.distinct().sorted()) {
                room(50f)
                val t=Ledger.totals(observed,code,from=range?.start,through=range?.end,zone=zone)
                text("$code   Net: ${ReportRows.decimal(t.net,code)}   Purchases: ${ReportRows.decimal(t.gross,code)}",42f,y,12f,true)
                y+=17f
                text("Adjustments: ${ReportRows.decimal(t.adjustments,code)}   Income: ${ReportRows.decimal(t.income,code)}   Movement: ${ReportRows.decimal(t.movement,code)}",42f,y,10f)
                y+=25f
            }
            room(55f); text("Transactions",42f,y,15f,true); y+=19f
            text("Pending, failed, transfers and settlements are not spending.",42f,y,10f); y+=16f
            text("Linked returns affect the original purchase date, even when received later.",42f,y,10f); y+=24f
            if(scoped.isEmpty()) text("No recorded transactions.",42f,y)
            for(item in scoped) {
                val row=ReportRows.scopedValues(item)
                room(70f)
                text(row[1].ifBlank { row[2] },42f,y,12f,true,maxWidth=350f)
                text(row[5]+" "+row[6],401f,y,12f,true,maxWidth=150f)
                y+=16f
                text(row[0]+"  •  "+row[2]+"  •  "+row[3],42f,y,10f)
                y+=15f
                text(row[4]+if(row[7].isBlank()) "" else "  •  Trip: "+row[7],42f,y,10f)
                y+=16f
                text("Net expense: "+row[10]+" "+row[5]+(if(!item.inDateRange)" · linked return outside selected dates" else ""),42f,y,10f)
                y+=19f
            }
            document.finishPage(page)
            document.writeTo(stream)
        } finally { document.close() }
    }
}
