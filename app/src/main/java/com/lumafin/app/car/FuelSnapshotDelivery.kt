package com.lumafin.app.car

import com.luma.shared.carlink.FuelBatch

/** A connection-scoped delivery state. The receiver replaces its encrypted
 * per-peer snapshot atomically; only a positive reply confirms persistence. */
internal class FuelSnapshotDelivery {
    private var desired:FuelBatch?=null
    private var acknowledged:FuelBatch?=null
    private var retryAt=0L

    val confirmed:FuelBatch? get()=desired?.takeIf{it==acknowledged}

    fun refresh(batch:FuelBatch?) {
        require(batch==null||batch.valid())
        if(batch==null){
            // A failed secure-store read must never become an empty upload.
            desired=null;acknowledged=null;retryAt=0
        } else if(batch!=desired) {
            desired=batch;retryAt=0
        }
    }

    fun pending(now:Long):FuelBatch? =
        desired?.takeIf{it!=acknowledged&&now>=retryAt}

    fun reply(sent:FuelBatch,saved:Boolean,now:Long) {
        if(sent!=desired)return
        if(saved){acknowledged=sent;retryAt=0}
        else {acknowledged=null;retryAt=now+10000L}
    }
}

/** Session-only proof of requests/replies, independent of sensor readings or money. */
data class FuelDeliveryEvidence(val attempts:Long=0,val accepted:Long=0,val rejected:Long=0,val readFailures:Long=0){
    val unanswered:Long get()=attempts-accepted-rejected
    fun attempt()=copy(attempts=attempts+1)
    fun reply(saved:Boolean)=if(unanswered<=0)this else if(saved)copy(accepted=accepted+1) else copy(rejected=rejected+1)
    fun failedRead()=copy(readFailures=readFailures+1)
}
