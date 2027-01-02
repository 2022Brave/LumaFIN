package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RecentActivityScopeTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val today=LocalDate.of(2027,1,1)
    private val start=LocalDate.of(2026,12,7)
    private fun row(id:String,day:LocalDate,status:Status=Status.SETTLED,
                    kind:Kind=Kind.PURCHASE,currency:String="INR",trip:String=""):Entry {
        val e=Evidence(Source.MANUAL,id,kind,50000,currency=currency,party="Example",
            epochMillis=day.atStartOfDay(zone).toInstant().toEpochMilli(),status=status,trip=trip)
        return Entry(id,e,listOf(e))
    }

    @Test fun selectedSalaryCycleIsInclusiveButFutureActivityIsNotShownOnHome(){
        val s=Snapshot(entries=listOf(row("old",start.minusDays(1)),row("start",start),
            row("today",today,Status.PENDING),row("future",today.plusDays(1))))
        val range=ReportPeriods.salary(today,7)
        assertEquals(listOf("today","start"),Insights.recentHistory(s,"INR",null,range,today,zone).map{it.id})
        assertEquals(listOf("future","today","start"),Insights.filteredHistory(s,"",HistoryFilter.ALL,range,zone).map{it.id})
        assertTrue(Insights.recentHistory(s,"INR",null,DateRange(today.plusDays(1),today.plusDays(2)),today,zone).isEmpty())
    }

    @Test fun allTimeRecentActivityIncludesPendingAndFailedWithoutSettledRecords(){
        val s=Snapshot(entries=listOf(row("pending",today,Status.PENDING),row("failed",today.minusDays(1),Status.FAILED),
            row("future",today.plusDays(1),Status.PENDING)))
        assertEquals(listOf("pending","failed"),Insights.recentHistory(s,"INR",null,null,today,zone).map{it.id})
        assertEquals(0L,Ledger.totals(s,"INR").net)
    }

    @Test fun dashboardActivityRespectsCurrencyAndTrip(){
        val s=Snapshot(entries=listOf(row("match",today,trip="Road"),row("other",today,trip="Home"),
            row("usd",today,currency="USD",trip="Road")))
        assertEquals(listOf("match"),Insights.recentHistory(s,"INR","Road",null,today,zone).map{it.id})
    }

    @Test fun visibleLedgerStatusDistinguishesSpendingFromMoneyMovement(){
        fun status(kind:Kind,state:Status=Status.SETTLED)=Insights.ledgerStatus(row("sample",today,state,kind).canonical)
        assertEquals("Pending · excluded",status(Kind.PURCHASE,Status.PENDING))
        assertEquals("Failed · excluded",status(Kind.PURCHASE,Status.FAILED))
        assertEquals("Settled expense",status(Kind.PURCHASE))
        assertEquals("Not spending",status(Kind.CARD_SETTLEMENT))
        assertEquals("Not spending",status(Kind.WALLET_TOPUP))
        assertEquals("Not spending",status(Kind.TRANSFER))
        assertEquals("Adjustment",status(Kind.REFUND))
        assertEquals("Income",status(Kind.INCOME))
        assertEquals("Unknown purpose",status(Kind.UNKNOWN))
    }
}
