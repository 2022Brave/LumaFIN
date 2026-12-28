package com.lumafin.app.car

import com.luma.shared.carlink.ObdSnapshot

/** Distinguish Bluetooth handshake, fresh scanner status and usable PIDs.
 * A healthy transport does not imply any sensor or mileage is available. */
internal data class CarLinkHealth(val freshReply:Boolean,val scannerConnected:Boolean,val supportedCount:Int,
    val freshCount:Int,val speedFresh:Boolean,val fuelRateFresh:Boolean){
    companion object{
        fun inspect(connected:Boolean,obd:ObdSnapshot?,receivedAt:Long,now:Long,roundTripMs:Long):CarLinkHealth{
            val age=(now-receivedAt).coerceAtLeast(0)
            val fresh=connected&&obd!=null&&age<=5000&&roundTripMs in 0..3000
            val scanner=fresh&&obd?.connected==true
            if(!scanner||obd==null)return CarLinkHealth(fresh,false,0,0,false,false)
            val extra=age+roundTripMs
            fun available(pid:Int)=obd.value(pid,extra,if(pid in setOf(0x0D,0x5E,0x0C))5000 else 30000)!=null
            return CarLinkHealth(true,true,obd.supported.size,obd.supported.count(::available),available(0x0D),available(0x5E))
        }
    }
}
