package com.lumafin.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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

internal val background = Color(0xFF0B0D0D)
internal val surface = Color(0xFF171B19)
internal val raised = Color(0xFF212722)
internal val outline = Color(0xFF343E35)
internal val lime = Color(0xFFCBF77A)
internal val muted = Color(0xFFB0BCB2)
internal val cyan = Color(0xFF78DED5)
internal val ivory = Color(0xFFF2F5EC)
internal val warm = Color(0xFFFFCB9B)
internal val heroInk = Color(0xFF172214)

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = FontFamily.SansSerif, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

internal val FinanceTypography = Typography(
    displayLarge = type(48, 54, FontWeight.Bold),
    displayMedium = type(40, 46, FontWeight.Bold),
    displaySmall = type(34, 40, FontWeight.Bold),
    headlineLarge = type(30, 36, FontWeight.Bold),
    headlineMedium = type(26, 32, FontWeight.Bold),
    headlineSmall = type(23, 29, FontWeight.Bold),
    titleLarge = type(19, 25, FontWeight.SemiBold),
    titleMedium = type(16, 22, FontWeight.SemiBold),
    titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 24),
    bodyMedium = type(14, 21),
    bodySmall = type(13, 19),
    labelLarge = type(14, 20, FontWeight.SemiBold),
    labelMedium = type(12, 17, FontWeight.Medium),
    labelSmall = type(11, 15, FontWeight.Medium)
)

internal enum class Glyph { OVERVIEW, HISTORY, REVIEW, ADD, VEHICLE, CAPTURE, RECEIPT, UP, DOWN, TRANSFER, SEARCH, CHECK, CHEVRON, FUEL, FOOD, STAY, SHOP }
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
    val tint = if (newItem) heroInk else if (active) lime else muted
    Column(Modifier.fillMaxWidth().heightIn(min=64.dp).clip(RoundedCornerShape(18.dp))
        .clickable(role=Role.Tab,onClick=onClick).semantics { selected = active }.padding(vertical=6.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(width=42.dp,height=32.dp)
            .background(if(newItem) lime else if(active) Color(0xFF303D25) else Color.Transparent,
                if(newItem) CircleShape else RoundedCornerShape(12.dp)),
            contentAlignment=Alignment.Center) {
            FinGlyph(glyph,tint,Modifier.size(23.dp))
            if(badge>0) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(warm,CircleShape))
        }
        Text(label,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall,
            color=if(active) lime else if(newItem) ivory else muted)
    }
}
