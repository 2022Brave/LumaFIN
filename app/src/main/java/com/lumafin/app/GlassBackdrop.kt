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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize

internal object GlassPreferences{
    private fun prefs(context:Context)=context.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    fun enabled(context:Context)=prefs(context).getBoolean("hero_refraction",true)
    fun set(context:Context,enabled:Boolean){prefs(context).edit().putBoolean("hero_refraction",enabled).apply()}
}

@Composable internal fun HeroBackdrop(modifier:Modifier){
    val context=LocalContext.current
    val view=LocalView.current
    val power=context.getSystemService(PowerManager::class.java)
    var size by remember{mutableStateOf(IntSize.Zero)}
    val eligible=Build.VERSION.SDK_INT>=33 && view.isHardwareAccelerated && GlassPreferences.enabled(context)
        && power?.isPowerSaveMode!=true && (Build.VERSION.SDK_INT<29 || (power?.currentThermalStatus?:0)<PowerManager.THERMAL_STATUS_SEVERE)
    val effect=remember(size,eligible){
        if(eligible&&Build.VERSION.SDK_INT>=33&&size.width>0&&size.height>0)runCatching{refraction(size)}.getOrNull() else null
    }
    // Only the card's rendered ambient layer is sampled. Text and charts are siblings.
    Box(modifier.onSizeChanged{size=it}.then(if(effect!=null)Modifier.graphicsLayer{renderEffect=effect} else Modifier)
        .finHeroGradient(background,surface,lime,cyan))
}

@RequiresApi(33)
private fun refraction(size:IntSize):RenderEffect{
    val shader=RuntimeShader("""
        uniform shader layer;
        uniform float2 extent;
        uniform float bend;
        half4 main(float2 p) {
            float2 center = extent * 0.5;
            float2 uv = (p - center) / max(center, float2(1.0));
            float edge = smoothstep(0.65, 1.0, max(abs(uv.x), abs(uv.y)));
            float2 q = clamp(p - uv * bend * edge * edge, float2(0.5), max(extent - float2(0.5), float2(0.5)));
            half4 color = layer.eval(q);
            return color;
        }
    """.trimIndent())
    shader.setFloatUniform("extent",size.width.toFloat(),size.height.toFloat())
    shader.setFloatUniform("bend",minOf(size.width,size.height)*.055f)
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"layer").asComposeRenderEffect()
}
