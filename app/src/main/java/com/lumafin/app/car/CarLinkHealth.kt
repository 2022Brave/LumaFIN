package com.lumafin.app.car

import com.luma.shared.carlink.ObdSnapshot

/** Distinguish Bluetooth handshake, fresh scanner status and usable PIDs.
 * A healthy transport does not imply any sensor or mileage is available. */
internal data class CarLinkHealth(val freshReply:Boolean,val scannerConnected:Boolean,val supportedCount:Int,
    val freshCount:Int,val speedFresh:Boolean,val fuelRateFresh:Boolean,val freshPids:Set<Int> = emptySet()){
    companion object{
        fun inspect(connected:Boolean,obd:ObdSnapshot?,receivedAt:Long,now:Long,roundTripMs:Long):CarLinkHealth{
            val validTime=receivedAt in 1..now
            val age=if(validTime)now-receivedAt else Long.MAX_VALUE
            val fresh=connected&&obd?.valid()==true&&age<=5000&&roundTripMs in 0..3000
            val scanner=fresh&&obd?.connected==true
            if(!scanner||obd==null)return CarLinkHealth(fresh,false,0,0,false,false)
            val extra=age+roundTripMs
            fun available(pid:Int)=obd.value(pid,extra,if(pid in setOf(0x0D,0x5E,0x0C))5000 else 30000)!=null
            val pids=obd.supported.filter(::available).toSet()
            return CarLinkHealth(true,true,obd.supported.size,pids.size,0x0D in pids,0x5E in pids,pids)
        }
    }
}

/** Aggregate observations from the explicitly started session. Keep these after
 * disconnect so a parked field test can be reported without retaining PID values,
 * addresses, pairing codes, routes, or financial records. */
data class CarSessionEvidence(
    val freshReplies:Long=0,val scannerReplies:Long=0,val speedReplies:Long=0,val fuelRateReplies:Long=0,
    val directScannerReplies:Long=0,val relayScannerReplies:Long=0,val maxFreshPids:Int=0,val maxSupportedPids:Int=0,
    val delayedReplies:Long=0,val maxRoundTripMs:Long=0,val fuelAcknowledgements:Long=0,
    val supportedPids:Set<Int> = emptySet(),val freshPids:Set<Int> = emptySet(),
    val lastScannerConnected:Boolean?=null,val scannerLosses:Int=0,val scannerReturns:Int=0,
    val firstFreshAt:Long?=null,val lastFreshAt:Long?=null,val maxFreshGapMs:Long=0
){
    fun observe(obd:ObdSnapshot,receivedAt:Long,roundTripMs:Long,fuelAcknowledged:Boolean):CarSessionEvidence{
        val h=CarLinkHealth.inspect(true,obd,receivedAt,receivedAt,roundTripMs)
        return copy(
            freshReplies=freshReplies+if(h.freshReply)1 else 0,
            scannerReplies=scannerReplies+if(h.scannerConnected)1 else 0,
            speedReplies=speedReplies+if(h.speedFresh)1 else 0,
            fuelRateReplies=fuelRateReplies+if(h.fuelRateFresh)1 else 0,
            directScannerReplies=directScannerReplies+if(h.scannerConnected&&!obd.relayed)1 else 0,
            relayScannerReplies=relayScannerReplies+if(h.scannerConnected&&obd.relayed)1 else 0,
            maxFreshPids=maxOf(maxFreshPids,h.freshCount),maxSupportedPids=maxOf(maxSupportedPids,h.supportedCount),
            delayedReplies=delayedReplies+if(!h.freshReply)1 else 0,
            maxRoundTripMs=maxOf(maxRoundTripMs,roundTripMs.coerceAtLeast(0)),
            fuelAcknowledgements=fuelAcknowledgements+if(fuelAcknowledged)1 else 0,
            supportedPids=if(h.scannerConnected)supportedPids+obd.supported else supportedPids,
            freshPids=freshPids+h.freshPids,
            lastScannerConnected=if(h.freshReply)h.scannerConnected else lastScannerConnected,
            scannerLosses=scannerLosses+if(h.freshReply&&lastScannerConnected==true&&!h.scannerConnected)1 else 0,
            scannerReturns=scannerReturns+if(h.freshReply&&lastScannerConnected==false&&h.scannerConnected)1 else 0,
            firstFreshAt=if(h.freshReply)firstFreshAt?:receivedAt else firstFreshAt,
            lastFreshAt=if(h.freshReply)receivedAt else lastFreshAt,
            maxFreshGapMs=if(h.freshReply&&lastFreshAt!=null)maxOf(maxFreshGapMs,(receivedAt-lastFreshAt).coerceAtLeast(0)) else maxFreshGapMs
        )
    }
}
