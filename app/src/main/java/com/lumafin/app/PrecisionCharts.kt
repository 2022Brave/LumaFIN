package com.lumafin.app

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp

/** Geometry and brushes are rebuilt only for size/data/color changes.
 * Animation progress is observed in the draw phase, not layout/composition. */
@Composable internal fun PrecisionTrendLine(buckets:List<com.lumafin.app.ledger.TrendBucket>,reveal:State<Float>,color:Color,modifier:Modifier){
    val data=remember(buckets){CumulativePlot.points(buckets)}
    Spacer(modifier.drawWithCache{
        val margin=4.dp.toPx().coerceAtMost(size.height/2f)
        val totalDays=data.lastOrNull()?.elapsedDays?.coerceAtLeast(1L)?:1L
        val totalMinor=data.lastOrNull()?.minor?.coerceAtLeast(1L)?:1L
        val chartHeight=(size.height-2*margin).coerceAtLeast(0f)
        val points=data.map { p -> Offset(
            (size.width-2*margin).coerceAtLeast(0f)*(p.elapsedDays.toDouble()/totalDays).toFloat()+margin,
            margin+chartHeight*(1f-(p.minor.toDouble()/totalMinor).toFloat())) }
        val line=Path().apply{
            points.forEachIndexed{i,p->
                if(i==0)moveTo(p.x,p.y)
                else { lineTo(p.x,points[i-1].y);lineTo(p.x,p.y) }
            }
        }
        val stroke=Stroke(width=2.dp.toPx(),cap=StrokeCap.Round)
        onDrawBehind{
            if(points.size>=2){
                drawLine(color.copy(alpha=.22f),Offset(margin,size.height-margin),Offset(size.width-margin,size.height-margin),1.dp.toPx())
                // Full data is present immediately. The only animation changes
                // emphasis on that same path, not its geometry or money.
                drawPath(line,color.copy(alpha=.57f),style=stroke)
                clipRect(right=size.width*reveal.value.coerceIn(0f,1f)){
                    drawPath(line,color,style=stroke)
                }
                drawCircle(color,3.dp.toPx(),points.last())
            }
        }
    })
}
@Composable internal fun PrecisionBar(fraction:State<Float>,tint:State<Color>,modifier:Modifier){
    Spacer(modifier.drawBehind{
        val h=size.height*fraction.value.coerceIn(0f,1f)
        if(h>0f)drawRoundRect(tint.value,topLeft=Offset(0f,size.height-h),
            size=Size(size.width,h),cornerRadius=CornerRadius(minOf(7.dp.toPx(),size.width/2,h/2)))
    })
}
