package com.lumafin.app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.ReceiptBatchCounts

/** One finite, interruptible response per gesture. Compose's frame clock honors
 * the Android animator duration scale (including disabled animations). */
internal object FinMotion {
    const val QUICK = 110
    const val CHANGE = PrecisionMotion.SELECTION_MS
    const val PANEL = 260
    const val CHART = PrecisionMotion.CHART_MS
    fun <T> change(): TweenSpec<T> = tween(CHANGE,easing=LumaEase)
    fun <T> panel(): TweenSpec<T> = tween(PANEL,easing=LumaEase)
    fun <T> chart(): TweenSpec<T> = tween(CHART,easing=LumaEase)
    val ExitEase = CubicBezierEasing(.4f,0f,1f,1f)
    val DigitEase = CubicBezierEasing(.18f,.85f,.27f,1f)
    fun press(): SpringSpec<Float> = spring(dampingRatio=.83f,stiffness=720f)
    fun <T> exit(): TweenSpec<T> = tween(QUICK,easing=ExitEase)
    fun <T> enterPage():TweenSpec<T> = tween(PrecisionMotion.PAGE_ENTER_MS,easing=LumaEase)
    fun <T> exitPage():TweenSpec<T> = tween(PrecisionMotion.PAGE_EXIT_MS,easing=ExitEase)
    fun <T> chart(index:Int):TweenSpec<T> = tween(CHART,delayMillis=PrecisionMotion.stagger(index),easing=LumaEase)
    fun <T> digit():TweenSpec<T> = tween(PrecisionMotion.DIGIT_MS,easing=DigitEase)
    fun <T> settle():SpringSpec<T> = spring(dampingRatio=1f,stiffness=500f)
    fun <T> placement():SpringSpec<T> = spring(dampingRatio=.9f,stiffness=560f)
}

internal fun Modifier.finPress(enabled:Boolean=true,role:Role=Role.Button,onClick:()->Unit):Modifier =
    composed {
        val activity=LocalContext.current as? MainActivity
        val interaction=remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(if(pressed && enabled) .965f else 1f,FinMotion.press(),label="Touch response")
        this.clickable(interactionSource=interaction,indication=LocalIndication.current,enabled=enabled,role=role,onClick={activity?.feedback();onClick()})
            .graphicsLayer { scaleX=scale;scaleY=scale }
    }

@Composable internal fun FinPill(label:String,active:Boolean,onClick:()->Unit,modifier:Modifier=Modifier){
    val fill by animateColorAsState(if(active) lime else raised,FinMotion.change(),label="Pill fill")
    val ink by animateColorAsState(if(active) heroInk else ivory,FinMotion.change(),label="Pill ink")
    Box(modifier.heightIn(min=48.dp).clip(RoundedCornerShape(50))
        .background(fill).finPress(role=Role.RadioButton,onClick=onClick).semantics { selected=active }
        .padding(horizontal=14.dp,vertical=8.dp),contentAlignment=Alignment.Center){
        Text(label,style=MaterialTheme.typography.labelLarge,color=ink)
    }
}

@Composable internal fun FinAction(
    onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    colors:ButtonColors=ButtonDefaults.buttonColors(),
    content:@Composable RowScope.()->Unit
){
    val activity=LocalContext.current as? MainActivity
    val source=remember{MutableInteractionSource()}
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed&&enabled).955f else 1f,FinMotion.press(),label="Action press")
    Button(onClick={activity?.feedback();onClick()},modifier=modifier.heightIn(min=48.dp).graphicsLayer{scaleX=scale;scaleY=scale},
        enabled=enabled,interactionSource=source,shape=RoundedCornerShape(18.dp),colors=colors,content=content)
}

@Composable internal fun FinChevron(expanded:Boolean){
    val rotation by animateFloatAsState(if(expanded) 180f else 0f,FinMotion.change(),label="Disclosure")
    FinGlyph(Glyph.CHEVRON,muted,Modifier.size(20.dp).graphicsLayer { rotationZ=rotation })
}

/** NumberFlow-inspired native digit movement. Only the current exact value is
 * exposed to accessibility. Separators stay stationary for compatible amounts;
 * width/format changes fall back to a whole-value transition. No interpolated money. */
@Composable internal fun FinAmount(value:String,style:TextStyle,color:Color=ivory,modifier:Modifier=Modifier,rolling:Boolean=false){
    if(!rolling){
        AnimatedContent(targetState=value,modifier=modifier.clearAndSetSemantics{contentDescription=value},transitionSpec={
            (fadeIn(tween(FinMotion.CHANGE,easing=FinMotion.DigitEase))+slideInVertically(tween(FinMotion.CHANGE,easing=FinMotion.DigitEase)){it/5}) togetherWith
                (fadeOut(FinMotion.exit())+slideOutVertically(FinMotion.exit()){-it/5})
        },label="Exact amount"){text->Text(text,style=style,color=color,maxLines=2)}
        return
    }
    val pattern=amountPattern(value)
    val previous=remember{LastDisplayedAmount(value)}
    val direction=remember(value){PrecisionMotion.digitDirection(previous.value,value)}
    SideEffect{previous.value=value}
    BoxWithConstraints(modifier.clearAndSetSemantics { contentDescription=value }){
        val measurer=rememberTextMeasurer()
        val widthPx=with(LocalDensity.current){maxWidth.toPx()}
        val digitWidth=remember(style,measurer){('0'..'9').maxOf{measurer.measure(AnnotatedString(it.toString()),style=style,softWrap=false).size.width}}
        val measured=remember(value,style,measurer,digitWidth){
            value.sumOf{c->if(c in '0'..'9')digitWidth else measurer.measure(AnnotatedString(c.toString()),style=style,softWrap=false).size.width}
        }
        val slotWidth=with(LocalDensity.current){digitWidth.toDp()}
        // Fixed-width digit columns preserve alignment across carries; separators never roll.
        val digits=rolling && pattern!=null && measured+value.length*2 < widthPx
        AnimatedContent(targetState=value,contentKey={if(digits) amountPattern(it)?:it else it},transitionSpec={
            (fadeIn(tween(FinMotion.CHANGE,easing=FinMotion.DigitEase))+slideInVertically(tween(FinMotion.CHANGE,easing=FinMotion.DigitEase)){it/4}) togetherWith
                (fadeOut(FinMotion.exit())+slideOutVertically(FinMotion.exit()){ -it/4 })
        },label="Exact amount") { text ->
            if(digits && amountPattern(text)==pattern){
                Row(verticalAlignment=Alignment.CenterVertically){
                    text.forEachIndexed { index,c ->
                        key(index){
                            if(c in '0'..'9'){
                                Box(Modifier.width(slotWidth).clipToBounds(),contentAlignment=Alignment.Center){
                                    AnimatedContent(targetState=c,transitionSpec={
                                        val travel=if(direction!=0)direction else if(targetState>initialState)1 else -1
                                        ((fadeIn(FinMotion.change())+slideInVertically(FinMotion.digit()){travel*it}) togetherWith
                                            (fadeOut(FinMotion.exit())+slideOutVertically(FinMotion.exitPage()){-travel*it}))
                                            .using(SizeTransform(clip=true){_,_->snap()})
                                    },label="Digit $index"){digit->Text(digit.toString(),style=style,color=color,softWrap=false,maxLines=1)}
                                }
                            }else Text(c.toString(),style=style,color=color,softWrap=false,maxLines=1)
                        }
                    }
                }
            }else Text(text,style=style,color=color,maxLines=2)
        }
    }
}
private class LastDisplayedAmount(var value:String)
internal fun amountPattern(value:String):String? =
    value.takeIf{it.length in 1..16&&it.any{c->c in '0'..'9'}&&it.none{c->c.isLetter()||c=='\n'}}
        ?.map{if(it in '0'..'9') '0' else it}?.joinToString("")

@Composable internal fun FinProgress(fraction:Float,tint:Color=lime,modifier:Modifier=Modifier){
    val animated by animateFloatAsState(fraction.coerceIn(0f,1f),FinMotion.chart(),label="Recorded progress")
    LinearProgressIndicator(progress={animated},modifier=modifier.fillMaxWidth().height(8.dp),color=tint,trackColor=raised)
}

internal enum class ReceiptPhase { IDLE, READING, SAVING, SAVED, LINKED, DUPLICATE, SORT, REVIEW, ERROR, BATCH_READING, BATCH_DONE }
internal data class ReceiptUi(val phase:ReceiptPhase=ReceiptPhase.IDLE,val detail:String="",val batch:ReceiptBatchCounts?=null,val total:Int=0){
    val busy:Boolean get()=phase==ReceiptPhase.READING||phase==ReceiptPhase.SAVING||phase==ReceiptPhase.BATCH_READING
}

@Composable internal fun FinStatus(title:String,detail:String,tint:Color=lime,busy:Boolean=false,glyph:Glyph=Glyph.CHECK){
    val animatedTint by animateColorAsState(tint,FinMotion.change(),label="Status color")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(raised)
        .border(1.dp,animatedTint.copy(alpha=.32f),RoundedCornerShape(18.dp))
        .semantics { liveRegion=LiveRegionMode.Polite }.padding(12.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(38.dp).background(animatedTint.copy(alpha=.12f),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
            if(busy) CircularProgressIndicator(Modifier.size(22.dp),color=animatedTint,strokeWidth=2.dp)
            else FinGlyph(glyph,animatedTint,Modifier.size(23.dp))
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(title,style=MaterialTheme.typography.titleMedium,color=animatedTint)
            Text(detail,style=MaterialTheme.typography.bodySmall,color=ivory)
        }
    }
}

@Composable internal fun ReceiptStatus(ui:ReceiptUi,retry:()->Unit,dismiss:()->Unit){
    if(ui.phase==ReceiptPhase.IDLE)return
    val (title,tint,glyph)=when(ui.phase){
        ReceiptPhase.READING->Triple("Reading receipt",cyan,Glyph.RECEIPT)
        ReceiptPhase.SAVING->Triple("Saving securely",cyan,Glyph.RECEIPT)
        ReceiptPhase.SAVED->Triple("Transaction recorded",lime,Glyph.CHECK)
        ReceiptPhase.LINKED->Triple("Matched existing payment",lime,Glyph.CHECK)
        ReceiptPhase.DUPLICATE->Triple("Already saved",cyan,Glyph.RECEIPT)
        ReceiptPhase.SORT->Triple("Payment captured · sort later",lime,Glyph.CHECK)
        ReceiptPhase.REVIEW->Triple("Receipt saved · check details",warm,Glyph.REVIEW)
        ReceiptPhase.ERROR->Triple("Receipt not logged",warm,Glyph.REVIEW)
        ReceiptPhase.BATCH_READING->Triple("Importing receipts",cyan,Glyph.RECEIPT)
        ReceiptPhase.BATCH_DONE->if((ui.batch?.failed?:0)>0||(ui.batch?.review?:0)>0)
            Triple("Batch finished · check results",warm,Glyph.REVIEW) else Triple("Batch finished",lime,Glyph.CHECK)
        ReceiptPhase.IDLE->return
    }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        FinStatus(title,ui.detail,tint,ui.busy,glyph)
        if(ui.phase==ReceiptPhase.BATCH_READING&&ui.total>0){
            FinProgress((ui.batch?.completed?:0).toFloat()/ui.total,cyan)
            Text("${ui.batch?.completed?:0} / ${ui.total} documents processed",color=muted,style=MaterialTheme.typography.labelMedium)
        }
        if(!ui.busy) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(ui.phase==ReceiptPhase.ERROR||(ui.batch?.failed?:0)>0) TextButton(onClick=retry){Text("Choose image or PDF")}
            TextButton(onClick=dismiss){Text("Dismiss")}
        }
    }
}
