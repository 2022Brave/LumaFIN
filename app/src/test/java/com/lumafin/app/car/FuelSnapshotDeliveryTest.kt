package com.lumafin.app.car

import com.luma.shared.carlink.*
import org.junit.Assert.*
import org.junit.Test

class FuelSnapshotDeliveryTest {
    private val first=FuelBatch(1,listOf(FuelPayment("a",1760000000000L,50000,45000)))
    private val changed=FuelBatch(1,listOf(FuelPayment("a",1760000000000L,50000,40000)))
    @Test fun onlyPositiveReplyConfirmsAndReconnectResends(){
        val delivery=FuelSnapshotDelivery()
        delivery.refresh(first)
        assertEquals(first,delivery.pending(1000))
        assertNull(delivery.confirmed)
        delivery.reply(first,true,1000)
        assertEquals(first,delivery.confirmed)
        delivery.refresh(first)
        assertNull(delivery.pending(11000))
        val reconnect=FuelSnapshotDelivery()
        reconnect.refresh(first)
        assertEquals(first,reconnect.pending(11000))
    }
    @Test fun rejectionBacksOffWithoutBlockingNewSnapshot(){
        val delivery=FuelSnapshotDelivery()
        delivery.refresh(first)
        delivery.reply(first,false,1000)
        delivery.refresh(first)
        assertNull(delivery.pending(10999))
        assertEquals(first,delivery.pending(11000))
        delivery.refresh(changed)
        assertEquals(changed,delivery.pending(2000))
        delivery.reply(first,true,2000)
        assertNull(delivery.confirmed)
        delivery.reply(changed,true,2000)
        assertEquals(changed,delivery.confirmed)
    }
    @Test fun sessionEvidenceDistinguishesInterruptedAndNegativeRequests(){
        val idle=FuelDeliveryEvidence()
        assertEquals(idle,idle.reply(true))
        val report=idle.attempt().reply(false).attempt().attempt().reply(true).failedRead()
        assertEquals(3L,report.attempts)
        assertEquals(1L,report.rejected)
        assertEquals(1L,report.accepted)
        assertEquals(1L,report.unanswered)
        assertEquals(1L,report.readFailures)
    }
    @Test fun failedReadIsNotAnEmptySnapshot(){
        val delivery=FuelSnapshotDelivery()
        delivery.refresh(first)
        delivery.reply(first,true,1000)
        delivery.refresh(null)
        assertNull(delivery.pending(2000))
        assertNull(delivery.confirmed)
        val empty=FuelBatch(0,emptyList())
        delivery.refresh(empty)
        assertEquals(empty,delivery.pending(2000))
    }
}
