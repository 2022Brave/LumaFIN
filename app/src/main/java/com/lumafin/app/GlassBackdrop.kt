package com.lumafin.app

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

internal object GlassPreferences{
    private fun prefs(context:Context)=context.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    fun enabled(context:Context)=prefs(context).getBoolean("hero_refraction",true)
    fun set(context:Context,enabled:Boolean){prefs(context).edit().putBoolean("hero_refraction",enabled).apply()}
}
internal enum class GlassSupport(val label:String){
    READY("Available"),OLD_ANDROID("Android 13+ required"),SOFTWARE("Hardware acceleration unavailable"),
    POWER_SAVER("Battery saver active"),THERMAL("Device thermal restriction"),DISABLED("Disabled in appearance settings"),
    PREPARING("Preparing renderer"),FAILED("Shader creation failed")
}
internal fun glassSupport(context:Context,accelerated:Boolean,enabled:Boolean=true,observed:RenderPowerState?=null):GlassSupport{
    val power=if(observed==null)context.getSystemService(PowerManager::class.java)else null
    val saver=observed?.saver?: (power?.isPowerSaveMode==true)
    val thermal=observed?.severeThermal?: (Build.VERSION.SDK_INT>=29&&runCatching{(power?.currentThermalStatus?:0)>=PowerManager.THERMAL_STATUS_SEVERE}.getOrDefault(false))
    return when{
        !enabled->GlassSupport.DISABLED
        Build.VERSION.SDK_INT<33->GlassSupport.OLD_ANDROID
        !accelerated->GlassSupport.SOFTWARE
        saver->GlassSupport.POWER_SAVER
        thermal->GlassSupport.THERMAL
        else->GlassSupport.READY
    }
}
internal enum class GlassRegion{CARD,TEST_PANE}

/** A shared viewport-aligned app-owned underlay, recorded once and sampled
 * by focal hero and navigation dock. No financial or other-window pixels. */
internal class AmbientScene(val layer:GraphicsLayer){
    val size=mutableStateOf(IntSize.Zero)
    val origin=mutableStateOf(Offset.Zero)
}
internal val LocalAmbientScene=staticCompositionLocalOf<AmbientScene?>{null}
internal val LocalGlassSupport=compositionLocalOf{GlassSupport.DISABLED}

@Composable internal fun Modifier.glassPanel(shape:RoundedCornerShape):Modifier{
    val translucent=LocalGlassSupport.current==GlassSupport.READY
    val fill=if(translucent)surface.copy(alpha=.79f)else surface
    val baseEdge=outline
    val modifier=this.clip(shape).background(fill)
    val primary=lime;val secondary=cyan
    val edge=remember(translucent,primary,secondary,baseEdge){
        if(translucent)Brush.linearGradient(listOf(primary.copy(alpha=.24f),baseEdge.copy(alpha=.58f),secondary.copy(alpha=.16f)))else null
    }
    return if(edge!=null)modifier.border(1.dp,edge,shape)else modifier.border(1.dp,baseEdge,shape)
}

/** Record only the app-owned visual underlay (not transactions or any other
 * user data) into a native graphics layer. Both visible source and consumers
 * draw the same recorded layer, rather than regenerating a card background.
 * Disabled/power-restricted modes do not allocate an offscreen draw. */
@Composable internal fun SceneBackdrop(scene:AmbientScene,modifier:Modifier){
    val enabled=LocalGlassSupport.current==GlassSupport.READY
    Box(modifier.onGloballyPositioned{coords->
        scene.size.value=coords.size;scene.origin.value=coords.positionInRoot()
    }.then(if(enabled)Modifier.drawWithContent{
        scene.layer.record{this@drawWithContent.drawContent()}
        drawLayer(scene.layer)
    }else Modifier).ambientWorld(background,lime,cyan))
}

@Composable internal fun HeroBackdrop(modifier:Modifier,cornerDp:Int=26){
    val scene=LocalAmbientScene.current
    val support=LocalGlassSupport.current
    val eligible=support==GlassSupport.READY&&scene!=null
    var size by remember{mutableStateOf(IntSize.Zero)}
    var visible by remember{mutableStateOf(false)}
    val origin=remember{mutableStateOf(Offset.Zero)}
    val corner=with(LocalDensity.current){cornerDp.dp.toPx()}
    val geometry=remember(size){GlassSampleGeometry.forPane(size.width,size.height)}
    val effect=remember(geometry,eligible,visible,corner){
        if(eligible&&visible&&Build.VERSION.SDK_INT>=33&&geometry!=null)
            runCatching{refraction(IntSize(geometry.inputWidth,geometry.inputHeight),GlassRegion.CARD,corner,size)}.getOrNull() else null
    }
    if(eligible&&scene!=null){
        Box(modifier.onSizeChanged{size=it}.onGloballyPositioned{coords->
            origin.value=coords.positionInRoot()
            val bounds=coords.boundsInWindow()
            visible=coords.isAttached&&bounds.width>0f&&bounds.height>0f
        }.clipToBounds().background(surface)){
            if(effect!=null&&geometry!=null){
                val inputWidth=with(LocalDensity.current){geometry.inputWidth.toDp()}
                val inputHeight=with(LocalDensity.current){geometry.inputHeight.toDp()}
                // The child is larger than the pane and centered; clip only
                // the final output, not the source pixels used at its edge.
                Canvas(Modifier.align(Alignment.Center).requiredSize(inputWidth,inputHeight).graphicsLayer{renderEffect=effect}){
                    val pad=geometry.padding.toFloat()
                    val offset=origin.value-scene.origin.value-Offset(pad,pad)
                    if(scene.size.value.width>0&&scene.size.value.height>0&&offset.x.isFinite()&&offset.y.isFinite()){
                        drawRect(background)
                        clipRect { translate(-offset.x,-offset.y){drawLayer(scene.layer)} }
                    }
                }
                Box(Modifier.matchParentSize().background(surface.copy(alpha=.44f)))
            }
        }
    }else{
        Box(modifier.background(surface))
    }
}

/** A rounded region in the input layer; the reference scene has content on both
 * sides of its edge. The effect never samples other windows or financial text. */
@RequiresApi(33)
internal fun refraction(size:IntSize,region:GlassRegion,cornerPx:Float?=null,paneSize:IntSize?=null):RenderEffect{
    val shader=RuntimeShader("""
        uniform shader layer;
        uniform float2 extent;
        uniform float2 paneHalf;
        uniform float radius;
        uniform float bend;
        half4 main(float2 p) {
            float2 center = extent * 0.5;
            float2 uv = (p - center) / max(paneHalf, float2(1.0));
            float2 d = abs(p-center) - (paneHalf - float2(radius));
            float boundary = length(max(d,float2(0.0))) + min(max(d.x,d.y),0.0) - radius;
            if (boundary >= 0.0) return layer.eval(p);
            float edge = smoothstep(-min(paneHalf.x,paneHalf.y)*0.4,0.0,boundary);
            float2 q = clamp(p + uv * bend * edge * edge,float2(0.5),max(extent-float2(0.5),float2(0.5)));
            return mix(layer.eval(p),layer.eval(q),half(1.0-smoothstep(-1.0,0.0,boundary)));
        }
    """.trimIndent())
    val scale=if(region==GlassRegion.CARD)1f else .68f
    val pane=paneSize?:size
    val short=(minOf(pane.width,pane.height)*scale).toFloat()
    shader.setFloatUniform("extent",size.width.toFloat(),size.height.toFloat())
    shader.setFloatUniform("paneHalf",pane.width*.5f*scale,pane.height*.5f*scale)
    shader.setFloatUniform("radius",cornerPx?.coerceIn(0f,short*.5f)?:short*.08f)
    shader.setFloatUniform("bend",short*.07f)
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"layer").asComposeRenderEffect()
}
