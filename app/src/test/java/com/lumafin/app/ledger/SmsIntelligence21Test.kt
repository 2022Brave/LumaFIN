package com.lumafin.app.ledger

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class SmsIntelligence21Test {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val now=LocalDate.of(2026,12,30).atStartOfDay(zone).toInstant().toEpochMilli()
    private val sender="AD-HDFCBK-S"
    private fun assess(body:String,id:String="a",at:Long=now,from:String=sender)=BankSms.assess(from,body,id,at,setOf(from))
    private fun signals(body:String,id:String="a",at:Long=now,from:String=sender)=
        SmsIntelligence.observations(from,body,id,at,assess(body,id,at,from),zone)

    @Test fun labeledBalanceBeforeOrAfterPaymentAndReferencesRemainIndependent(){
        val amountLabels=listOf("INR 500","Rs. 500","₹500","₹५००","₹৫০০","₹૫૦૦")
        val balances=listOf("Available balance INR 4,500","Avl bal Rs. 4500","Current balance ₹4500")
        for(amount in amountLabels)for(balance in balances)for(before in listOf(true,false)){
            val payment="$amount debited from A/c XX1234 via UPI. UPI ref 123456789012"
            val body=if(before)"$balance. $payment" else "$payment. $balance"
            val parsed=assess(body).evidence
            assertNotNull(body,parsed)
            assertEquals(body,50000L,parsed!!.minor)
            assertEquals(Kind.UNKNOWN,parsed.kind)
            assertEquals("upi:123456789012",parsed.reference)
            assertEquals("••••1234",parsed.account)
            val observation=signals(body).accounts.single{it.valueType==ReportedValue.BALANCE}
            assertEquals(450000L,observation.minor!!)
            assertEquals("1234",observation.account.suffix)
        }
    }
    @Test fun explicitLocalLanguageActionsKeepAmbiguousTransfersOutsideSpending(){
        val debit=assess("₹५०० आपके खाते से काटे गए").evidence!!
        assertEquals(50000L,debit.minor)
        assertTrue(debit.payment.outgoing)
        assertEquals(Kind.UNKNOWN,debit.kind)
        assertEquals(0L,Ledger.totals(Ledger.captureAlerts(Snapshot(),listOf(debit)).snapshot,"INR").net)
        val credit=assess("₹८०० आपके खाते में जमा हुए").evidence!!
        assertEquals(80000L,credit.minor)
        assertFalse(credit.payment.outgoing)
        assertEquals(Kind.UNKNOWN,credit.kind)
        assertEquals(Status.FAILED,assess("₹५०० डेबिट नहीं").evidence!!.status)
        assertEquals(Status.PENDING,assess("भुगतान लंबित ₹५००").evidence!!.status)
        assertEquals(AlertReason.SENSITIVE,assess("ओटीपी १२३४५६ भुगतान सफल ₹५००").reason)
    }
    @Test fun knownHeaderVariantsDoNotAuthorizeUnknownOrPromo(){
        listOf("AD-HDFCBK-S","ADHDFCBKS","ADHDFCBK","HDFCBK-T","HDFCBK").forEach{
            assertTrue(it,BankSms.recognizedBankHeader(it));assertEquals("HDFCBK",BankSms.senderIdentity(it))
        }
        listOf("ADHDFCBKP","AD-HDFCBK-P","AD-HDFCBKX-S","IN9876543210").forEach{assertFalse(it,BankSms.recognizedBankHeader(it))}
        assertNull(assess("INR 500 debited",from="ADHDFCBKP").evidence)
        assertEquals(AlertReason.SUSPICIOUS,assess("INR 500 debited. Install https://example.invalid/update.apk").reason)
        assertEquals(SmsSignals(),signals("INR 500 debited. Install https://example.invalid/update.apk"))
    }
    @Test fun onlyExplicitMaskedIdentityAndReportedValuesCreateAccountObservations(){
        val balance="A/c XX1234 available balance INR 0"
        assertNull(assess(balance).evidence)
        val read=signals(balance)
        assertEquals(0L,read.accounts.single{it.valueType==ReportedValue.BALANCE}.minor!!)
        assertEquals("HDFCBK",read.accounts.first().account.issuer)
        val card=signals("INR 500 spent on your credit card XX1234 at CAFE. Available credit limit INR 10000")
        assertEquals(AccountType.CARD,card.accounts.first().account.type)
        assertEquals(1000000L,card.accounts.single{it.valueType==ReportedValue.AVAILABLE_LIMIT}.minor!!)
        assertTrue(signals("INR 500 debited from A/c 123456789012. Available balance INR 5000").accounts.isEmpty())
        assertTrue(signals("INR 500 debited from A/c XX1234 and card XX5678. Available balance INR 5000").accounts.isEmpty())
        val only=signals("INR 500 debited from A/c XX1234")
        assertEquals(ReportedValue.IDENTIFIED,only.accounts.single().valueType)
        assertNull(only.accounts.single().minor)
    }
    @Test fun accountNewestObservationAndBankIdentityNeverInventBalance(){
        val older=signals("A/c XX1234 available balance INR 1000","old",now-3600000L)
        val newer=signals("A/c XX1234 available balance INR 500","new",now)
        val other=signals("A/c XX1234 available balance INR 700","other",now,"VM-ICICIB-S")
        val s=SmsFinancialBook.capture(Snapshot(),listOf(newer,older,other),emptySet())
        val amounts=s.accountObservations.filter{it.valueType==ReportedValue.BALANCE}.associate{it.account.issuer to it.minor}
        assertEquals(mapOf("HDFCBK" to 50000L,"ICICIB" to 70000L),amounts)
        assertEquals(s,SmsFinancialBook.capture(s,listOf(older),emptySet()))
        assertEquals(Ledger.totals(Snapshot(),"INR"),Ledger.totals(s,"INR"))
    }
    @Test fun totalDueNotMinimumAndClosingReminderCannotChangeLedger(){
        val body="Credit card XX1234 statement generated. Total amount due INR 5000. Minimum amount due INR 500. Due date: 07/01/2027"
        assertNull(assess(body).evidence)
        val bill=signals(body).bills.single()
        assertEquals(500000L,bill.minor)
        assertEquals(LocalDate.of(2027,1,7),bill.due)
        assertEquals(BillType.CARD,bill.type)
        val snapshot=SmsFinancialBook.capture(Snapshot(),listOf(signals(body)),emptySet())
        val paid=SmsFinancialBook.setBillState(snapshot,bill.key,BillState.PAID).snapshot
        val replay=SmsFinancialBook.capture(paid,listOf(signals(body,"reminder",now+1000)),emptySet())
        assertEquals(BillState.PAID,replay.billObservations.single().state)
        assertEquals(Ledger.totals(Snapshot(),"INR"),Ledger.totals(replay,"INR"))
    }
    @Test fun billsNeedUnambiguousFullAmountAndDate(){
        val bad=listOf(
            "Credit card XX1234 minimum amount due INR 500. Due date: 07/01/2027",
            "Credit card XX1234 total amount due INR 500. Due date: 07/01",
            "Credit card XX1234 total amount due INR 500. Due date: 31/02/2027",
            "Credit card XX1234 total amount due INR 500. Amount due INR 600. Due date: 07/01/2027",
            "Offer: EMI due INR 500. Due date: 07/01/2027",
            "Payment received for credit card bill INR 500. Due date: 07/01/2027"
        )
        bad.forEach{assertTrue(it,signals(it).bills.isEmpty())}
        val utility=signals("Electricity bill INR 1000. Due date: 07 JAN 2027",from="VM-UTILTY-S")
        assertEquals(BillType.UTILITY,utility.bills.single().type)
        val emi=signals("Your EMI due INR 1500. Pay by 2027-01-07")
        assertEquals(BillType.EMI,emi.bills.single().type)
        val another=signals("Electricity bill INR 1000. Due date: 07 JAN 2027","another",from="VM-UTILTY-S")
        assertEquals(2,SmsFinancialBook.capture(Snapshot(),listOf(utility,another),emptySet()).billObservations.size)
    }
    @Test fun nextCycleNoticeIsNotASecondPayment(){
        val e=assess("Credit card bill paid INR 500. Next payment due INR 700") .evidence!!
        assertEquals(Kind.CARD_SETTLEMENT,e.kind)
        assertEquals(50000L,e.minor)
        val s=Ledger.captureAlerts(Snapshot(),listOf(e)).snapshot
        assertEquals(0L,Ledger.totals(s,"INR").net)
        assertEquals(50000L,Ledger.totals(s,"INR").movement)
    }
    @Test fun unreadQueueContainsNoBodyAndResolvedItemsDoNotReappear(){
        val bad=signals("INR 100 and INR 200 debited","r")
        assertNotNull(bad.unresolved)
        assertNotNull(signals("USD 100 debited","usd").unresolved)
        val s=SmsFinancialBook.capture(Snapshot(),listOf(bad),emptySet())
        val clean=SmsFinancialBook.capture(s,emptyList(),setOf("r"))
        assertTrue(clean.unreadPayments.isEmpty())
        val dismissed=SmsFinancialBook.dismissUnread(s,"r").snapshot
        val replay=SmsFinancialBook.capture(dismissed,listOf(bad),emptySet())
        assertTrue(replay.unreadPayments.single().dismissed)
        assertEquals(dismissed,SmsFinancialBook.capture(dismissed,emptyList(),setOf("r")))
    }
    @Test fun differentExplicitUpiReferencesCannotBeManuallyLinkedByAmount(){
        val a=assess("Credit card bill paid INR 500 via UPI. UPI ref 123456789012","a").evidence!!
        val b=assess("Credit card bill paid INR 500 via UPI. UPI ref 123456789013","b").evidence!!
        val s=Ledger.captureAlerts(Snapshot(),listOf(a,b)).snapshot
        assertEquals(1,s.entries.size)
        val attempt=Ledger.resolve(s,s.reviews.single().id,targetId=s.entries.single().id)
        assertEquals(Outcome.REVIEW,attempt.outcome)
        assertEquals(1,attempt.snapshot.entries.single().evidence.size)
        val separate=Ledger.resolve(s,s.reviews.single().id,keepSeparate=true).snapshot
        assertEquals(2,separate.entries.size)
        assertEquals(100000L,Ledger.totals(separate,"INR").movement)
    }
}
