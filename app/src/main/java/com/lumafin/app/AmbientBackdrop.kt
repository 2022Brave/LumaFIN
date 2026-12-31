package com.lumafin.app

import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Both the root and hero draw the same immutable, window-aligned ambient world.
 * The card is a local sample of that world, never a screenshot or screen capture. */
internal fun Modifier.ambientWorld(base:Color,accent:Color,secondary:Color,
    worldSize:State<IntSize>?=null,origin:State<Offset>?=null,veil:Color?=null,sceneOrigin:State<Offset>?=null):Modifier=drawWithCache{
    val window=worldSize?.value?.takeIf{it.width>0&&it.height>0}
    val w=window?.width?.toFloat()?:size.width
    val h=window?.height?.toFloat()?:size.height
    val extent=Size(w.coerceAtLeast(1f),h.coerceAtLeast(1f))
    val radius=maxOf(extent.width,extent.height)
    val bloom=Brush.radialGradient(listOf(accent.copy(alpha=.115f),Color.Transparent),
        center=Offset(extent.width*.82f,extent.height*.12f),radius=radius*.48f)
    val second=Brush.radialGradient(listOf(secondary.copy(alpha=.085f),Color.Transparent),
        center=Offset(extent.width*.12f,extent.height*.62f),radius=radius*.55f)
    val lineWidth=1.dp.toPx()
    onDrawBehind{
        val offset=(origin?.value?.takeIf{it.x.isFinite()&&it.y.isFinite()}?:Offset.Zero) - (sceneOrigin?.value?:Offset.Zero)
        clipRect{
            translate(-offset.x,-offset.y){
                drawRect(base,size=extent);drawRect(bloom,size=extent);drawRect(second,size=extent)
                // Sparse, static contour lines make displacement observable without distracting from finance data.
                for(i in 0..4){
                    val y=extent.height*(.11f+i*.045f)
                    drawLine(accent.copy(alpha=.058f),Offset(0f,y+extent.width*.30f),
                        Offset(extent.width,y),lineWidth,StrokeCap.Round)
                }
            }
            veil?.let{drawRect(it)}
        }
    }
}
