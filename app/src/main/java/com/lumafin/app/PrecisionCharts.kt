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
@Composable internal fun PrecisionTrendLine(values:List<Double>,reveal:State<Float>,color:Color,modifier:Modifier){
    val normalized=remember(values){PrecisionMotion.normalized(values)}
    Spacer(modifier.drawWithCache{
        val margin=4.dp.toPx().coerceAtMost(size.height/2f)
        val points=normalized.mapIndexed{i,v->Offset(size.width*i/(normalized.size-1).coerceAtLeast(1),
            margin+(size.height-2*margin).coerceAtLeast(0f)*(1f-v))}
        val line=Path().apply{points.forEachIndexed{i,p->if(i==0)moveTo(p.x,p.y)else lineTo(p.x,p.y)}}
        val area=Path().apply{
            if(points.isNotEmpty()){
                moveTo(points.first().x,size.height)
                points.forEach{lineTo(it.x,it.y)}
                lineTo(points.last().x,size.height);close()
            }
        }
        val brush=Brush.verticalGradient(listOf(color.copy(alpha=.23f),Color.Transparent))
        val stroke=Stroke(width=2.5.dp.toPx(),cap=StrokeCap.Round)
        onDrawBehind{
            if(points.size>=2){
                val fraction=reveal.value.coerceIn(0f,1f)
                clipRect(right=size.width*fraction){
                    drawPath(area,brush);drawPath(line,color,style=stroke)
                    if(fraction>=.99f)drawCircle(color,3.5.dp.toPx(),points.last())
                }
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
