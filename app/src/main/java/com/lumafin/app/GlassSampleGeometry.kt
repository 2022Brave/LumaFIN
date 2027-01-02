package com.lumafin.app

import kotlin.math.ceil

/** Bounded overscan for an ambient-layer lens. The pane and sampled input
 * have different extents; the shader can read just outside the pane edge. */
internal data class GlassSampleGeometry(val width:Int,val height:Int,val padding:Int){
    val inputWidth get()=width+2*padding
    val inputHeight get()=height+2*padding
    companion object{
        fun forPane(width:Int,height:Int):GlassSampleGeometry? {
            if(width<=0||height<=0||width>8192||height>8192)return null
            val short=minOf(width,height)
            // Match the maximum AGSL displacement (7% on each axis), with
            // room for filtering. If the bounded buffer cannot fit, use flat.
            val padding=ceil(short*.07).toInt()+2
            if(width+2*padding>8192||height+2*padding>8192||
                (width+2L*padding)*(height+2L*padding)>8_388_608L)return null
            return GlassSampleGeometry(width,height,padding)
        }
    }
}
