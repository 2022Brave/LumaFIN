package com.lumafin.app

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize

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
internal fun glassSupport(context:Context,accelerated:Boolean,enabled:Boolean=true):GlassSupport{
    val power=context.getSystemService(PowerManager::class.java)
    return when{
        !enabled->GlassSupport.DISABLED
        Build.VERSION.SDK_INT<33->GlassSupport.OLD_ANDROID
        !accelerated->GlassSupport.SOFTWARE
        power?.isPowerSaveMode==true->GlassSupport.POWER_SAVER
        Build.VERSION.SDK_INT>=29&&runCatching{(power?.currentThermalStatus?:0)>=PowerManager.THERMAL_STATUS_SEVERE}.getOrDefault(false)->GlassSupport.THERMAL
        else->GlassSupport.READY
    }
}
internal enum class GlassRegion{CARD,TEST_PANE}
@Composable internal fun HeroBackdrop(modifier:Modifier){
    val context=LocalContext.current
    val view=LocalView.current
    var size by remember{mutableStateOf(IntSize.Zero)}
    val world=remember{mutableStateOf(IntSize.Zero)}
    val origin=remember{mutableStateOf(Offset.Zero)}
    val eligible=glassSupport(context,view.isHardwareAccelerated,GlassPreferences.enabled(context))==GlassSupport.READY
    val effect=remember(size,eligible){
        if(eligible&&Build.VERSION.SDK_INT>=33&&size.width>0&&size.height>0)runCatching{refraction(size,GlassRegion.CARD)}.getOrNull() else null
    }
    // Same window-aligned ambient world as the root. Text and charts remain siblings.
    Box(modifier.onSizeChanged{size=it}.onGloballyPositioned{coords->
        world.value=coords.findRootCoordinates().size
        origin.value=coords.positionInRoot()
    }.then(if(effect!=null)Modifier.graphicsLayer{renderEffect=effect} else Modifier)
        .ambientWorld(background,lime,cyan,world,origin,surface.copy(alpha=.52f)))
}

/** A rounded region in the input layer; the reference scene has content on both
 * sides of its edge. The effect never samples other windows or financial text. */
@RequiresApi(33)
internal fun refraction(size:IntSize,region:GlassRegion):RenderEffect{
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
            float2 q = clamp(p - uv * bend * edge * edge,float2(0.5),max(extent-float2(0.5),float2(0.5)));
            return mix(layer.eval(p),layer.eval(q),half(1.0-smoothstep(-1.0,0.0,boundary)));
        }
    """.trimIndent())
    val scale=if(region==GlassRegion.CARD)1f else .68f
    val short=minOf(size.width,size.height).toFloat()
    shader.setFloatUniform("extent",size.width.toFloat(),size.height.toFloat())
    shader.setFloatUniform("paneHalf",size.width*.5f*scale,size.height*.5f*scale)
    shader.setFloatUniform("radius",short*.08f)
    shader.setFloatUniform("bend",short*.07f)
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"layer").asComposeRenderEffect()
}
