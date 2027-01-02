package com.lumafin.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal data class FinancePalette(val name:String,val accent:Color,val secondary:Color,val base:Color,val card:Color)
internal val FinancePalettes = listOf(
    FinancePalette("Luma Lime",Color(0xFFC0FF15),Color(0xFF7CE0B6),Color(0xFF08110F),Color(0xFF13231D)),
    FinancePalette("Midnight Emerald",Color(0xFF70ECC0),Color(0xFFB8DA91),Color(0xFF07100D),Color(0xFF11241C)),
    FinancePalette("Cyber Abyss",Color(0xFF65DCF8),Color(0xFFB6A7F9),Color(0xFF090E16),Color(0xFF141E2B)),
    FinancePalette("Solar Flare",Color(0xFFFFCD82),Color(0xFFFFA9A0),Color(0xFF140D09),Color(0xFF2A1D14)),
    FinancePalette("Neon Requiem",Color(0xFFCBB0FF),Color(0xFF8DD9FF),Color(0xFF100C18),Color(0xFF20182D)),
    FinancePalette("Chrome Storm",Color(0xFFE2E6EC),Color(0xFF8BCDED),Color(0xFF0C0E10),Color(0xFF1D2125)),
    FinancePalette("Luma Cobalt",Color(0xFF98AFFF),Color(0xFF73E1FF),Color(0xFF080D1B),Color(0xFF182034)),
    FinancePalette("Copper Ember",Color(0xFFFF965B),Color(0xFFFFC777),Color(0xFF120E0D),Color(0xFF241A16))
)
internal var activeFinancePalette by mutableStateOf(FinancePalettes.first())
internal val background get() = activeFinancePalette.base
internal val surface get() = activeFinancePalette.card
internal val raised get() = androidx.compose.ui.graphics.lerp(surface,Color.White,.045f)
internal val outline get() = androidx.compose.ui.graphics.lerp(surface,Color.White,.14f)
internal val lime get() = activeFinancePalette.accent
internal val muted = Color(0xFFBFC9C7)
internal val cyan get() = activeFinancePalette.secondary
internal val ivory = Color(0xFFF3F5F4)
internal val warm = Color(0xFFFFCB9B)
internal val heroInk = Color(0xFF111717)

internal fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = FontFamily.SansSerif, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight,
        fontFeatureSettings = "tnum")

internal val FinanceTypography = Typography(
    displayLarge = type(48, 54, FontWeight.Bold),
    displayMedium = type(42, 48, FontWeight.SemiBold),
    displaySmall = type(34, 40, FontWeight.Bold),
    headlineLarge = type(30, 36, FontWeight.Bold),
    headlineMedium = type(26, 32, FontWeight.Bold),
    headlineSmall = type(23, 29, FontWeight.Bold),
    titleLarge = type(19, 25, FontWeight.SemiBold),
    titleMedium = type(16, 22, FontWeight.SemiBold),
    titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 24, FontWeight.Medium),
    bodyMedium = type(14, 21, FontWeight.Medium),
    bodySmall = type(13, 19, FontWeight.Medium),
    labelLarge = type(14, 20, FontWeight.SemiBold),
    labelMedium = type(12, 17, FontWeight.Medium),
    labelSmall = type(11, 15, FontWeight.Medium)
)

internal enum class Glyph { OVERVIEW, HISTORY, REVIEW, ADD, VEHICLE, CAPTURE, RECEIPT, UP, DOWN, TRANSFER, SEARCH, CHECK, CHEVRON, FUEL, FOOD, STAY, SHOP, SETTINGS }
@Composable internal fun FinGlyph(glyph: Glyph, color: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        val dx = (size.width - 24 * unit) / 2
        val dy = (size.height - 24 * unit) / 2
        fun p(x: Float, y: Float) = Offset(dx + x * unit, dy + y * unit)
        val stroke = 1.85f * unit
        fun path(vararg xy: Float) {
            val path = Path().apply {
                moveTo(p(xy[0],xy[1]).x,p(xy[0],xy[1]).y)
                var i = 2
                while (i < xy.size) { lineTo(p(xy[i],xy[i+1]).x,p(xy[i],xy[i+1]).y); i += 2 }
            }
            drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        fun line(x: Float, y: Float, x2: Float, y2: Float) = drawLine(color,p(x,y),p(x2,y2),stroke,StrokeCap.Round)
        fun dot(x: Float, y: Float, radius: Float = 1.3f) = drawCircle(color, radius * unit, p(x,y))
        fun rect(x: Float,y: Float,w: Float,h: Float,r: Float=2f) = drawRoundRect(color,p(x,y),Size(w*unit,h*unit),androidx.compose.ui.geometry.CornerRadius(r*unit),style=Stroke(stroke))
        when(glyph) {
            Glyph.OVERVIEW -> { rect(3f,3f,7f,7f); rect(14f,3f,7f,7f); rect(3f,14f,7f,7f); rect(14f,14f,7f,7f) }
            Glyph.HISTORY -> { rect(4f,3f,16f,18f); line(8f,8f,16f,8f); line(8f,12f,16f,12f); line(8f,16f,13f,16f) }
            Glyph.REVIEW -> { path(12f,3f,21f,8f,21f,16f,12f,21f,3f,16f,3f,8f,12f,3f); line(12f,8f,12f,13f); dot(12f,16.5f) }
            Glyph.ADD -> { line(5f,12f,19f,12f); line(12f,5f,12f,19f) }
            Glyph.VEHICLE -> { path(4f,10f,6f,5f,18f,5f,20f,10f); rect(3f,10f,18f,8f); line(5f,18f,5f,21f); line(19f,18f,19f,21f); dot(7f,14f); dot(17f,14f) }
            Glyph.CAPTURE -> { path(3f,9f,3f,4f,8f,4f); path(16f,4f,21f,4f,21f,9f); path(21f,15f,21f,20f,16f,20f); path(8f,20f,3f,20f,3f,15f); line(6f,12f,18f,12f) }
            Glyph.RECEIPT -> { path(5f,3f,19f,3f,19f,21f,15.5f,18f,12f,21f,8.5f,18f,5f,21f,5f,3f); line(9f,8f,15f,8f); line(9f,12f,15f,12f) }
            Glyph.UP -> { path(4f,18f,19f,5f,19f,14f); line(10f,5f,19f,5f) }
            Glyph.DOWN -> { path(4f,6f,19f,19f,19f,10f); line(10f,19f,19f,19f) }
            Glyph.TRANSFER -> { path(3f,8f,20f,8f,16f,4f); path(21f,16f,4f,16f,8f,20f) }
            Glyph.SEARCH -> { drawCircle(color, 6.4f*unit,p(10f,10f),style=Stroke(stroke)); line(15f,15f,20f,20f) }
            Glyph.CHECK -> path(4f,12f,9f,17f,20f,6f)
            Glyph.CHEVRON -> path(7f,10f,12f,15f,17f,10f)
            Glyph.FUEL -> { rect(4f,3f,11f,18f); rect(7f,6f,5f,5f,0.5f); path(15f,13f,18f,13f,18f,18f,21f,18f,21f,9f,18f,6f) }
            Glyph.FOOD -> { line(6f,3f,6f,21f); path(3f,3f,3f,10f,9f,10f,9f,3f); path(17f,3f,14f,7f,14f,13f,19f,13f,19f,21f); line(19f,3f,19f,13f) }
            Glyph.STAY -> { line(3f,5f,3f,20f); rect(3f,10f,18f,7f); line(21f,17f,21f,20f); rect(5f,7f,5f,3f,1f) }
            Glyph.SETTINGS -> { drawCircle(color,7.5f*unit,p(12f,12f),style=Stroke(stroke))
                drawCircle(color,2.8f*unit,p(12f,12f),style=Stroke(stroke))
                for(i in 0..7) { val a=i*Math.PI/4; val x=kotlin.math.cos(a).toFloat(); val y=kotlin.math.sin(a).toFloat()
                    line(12f+x*8f,12f+y*8f,12f+x*10.5f,12f+y*10.5f) } }
            Glyph.SHOP -> { rect(4f,8f,16f,13f); path(8f,10f,8f,4f,16f,4f,16f,10f) }
        }
    }
}

@Composable internal fun FinSection(title: String, subtitle: String? = null, glyph: Glyph? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (glyph != null) Box(Modifier.size(44.dp).background(raised,RoundedCornerShape(15.dp)),contentAlignment=Alignment.Center) { FinGlyph(glyph,lime) }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = ivory)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = muted)
        }
    }
}

@Composable internal fun FinChip(text: String, tint: Color = lime) {
    Text(text, color = tint, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(tint.copy(alpha = .11f), RoundedCornerShape(8.dp)).padding(horizontal=8.dp,vertical=5.dp))
}

@Composable internal fun FinNavItem(label: String, glyph: Glyph, active: Boolean, newItem: Boolean = false, badge: Int = 0, onClick: () -> Unit) {
    val tint by animateColorAsState(if (newItem) heroInk else if (active) lime else muted,FinMotion.change(),label="Navigation tint")
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .96f else 1f, FinMotion.press(),label="Navigation spring")
    val marker by animateColorAsState(if(newItem) lime else Color.Transparent,FinMotion.change(),label="Navigation marker")
    Column(Modifier.fillMaxWidth().heightIn(min=64.dp).clip(RoundedCornerShape(18.dp))
        .clickable(interactionSource=interaction,indication=null,role=Role.Tab,onClick=onClick).semantics { selected = active }.padding(vertical=6.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(width=if(newItem) 44.dp else 42.dp,height=if(newItem) 40.dp else 32.dp)
            .graphicsLayer { scaleX=scale; scaleY=scale }
            .background(marker,
                if(newItem) CircleShape else RoundedCornerShape(12.dp)),
            contentAlignment=Alignment.Center) {
            FinGlyph(glyph,tint,Modifier.size(23.dp))
            if(badge>0) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(warm,CircleShape))
        }
        Text(label,maxLines=2,style=MaterialTheme.typography.labelMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center,
            color=if(active) lime else if(newItem) ivory else muted)
    }
}

/** Continuous selection lens; actual controls remain stationary and accessible.
 * The lens never obscures amounts or samples financial text. */
@Composable internal fun Modifier.financeSelectionTrack(index:Int,count:Int):Modifier {
    val position=animateFloatAsState(index.coerceAtLeast(0).toFloat(),FinMotion.settle(),label="Selection position")
    val opacity=animateFloatAsState(if(index>=0)1f else 0f,FinMotion.change(),label="Selection visibility")
    val glass=LocalGlassSupport.current==GlassSupport.READY
    val base=surface
    val accent=lime
    return this.then(Modifier.drawBehind{
        if(count<1||opacity.value<=0f)return@drawBehind
        val width=size.width/count
        val selected=if(layoutDirection==androidx.compose.ui.unit.LayoutDirection.Ltr)position.value else count-1-position.value
        val inset=3.dp.toPx()
        val origin=Offset(selected*width+inset,inset)
        val extent=Size((width-inset*2).coerceAtLeast(0f),(size.height-inset*2).coerceAtLeast(0f))
        val corner=androidx.compose.ui.geometry.CornerRadius(14.dp.toPx())
        drawRoundRect(androidx.compose.ui.graphics.lerp(base,accent,if(glass).16f else .12f).copy(alpha=opacity.value),
            origin,extent,corner)
        if(glass)drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.14f*opacity.value),Color.Transparent),
            startY=inset,endY=(size.height-inset).coerceAtLeast(inset+1f)),origin,extent,corner,style=Stroke(0.9.dp.toPx()))
    })
}

@Composable internal fun FinanceSegments(labels:List<String>,selectedIndex:Int,onSelect:(Int)->Unit){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(surface)
        .padding(3.dp).financeSelectionTrack(selectedIndex,labels.size).selectableGroup()){
        labels.forEachIndexed{i,label->
            val selected=i==selectedIndex
            Box(Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(12.dp))
                .finPress(role=Role.Tab){onSelect(i)}.semantics{this.selected=selected}
                .padding(horizontal=4.dp,vertical=6.dp),contentAlignment=Alignment.Center){
                Text(label,color=if(selected)lime else ivory,style=MaterialTheme.typography.labelMedium,
                    textAlign=androidx.compose.ui.text.style.TextAlign.Center,maxLines=3)
            }
        }
    }
}
