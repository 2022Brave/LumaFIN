package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class SmsAmountRolesTest {
    private val at=Instant.parse("2026-12-31T18:00:00Z").toEpochMilli()
    private val sender="AD-HDFCBK-S"
    private fun assess(raw:String,id:String="synthetic-sms")=BankSms.assess(sender,raw,id,at,setOf(sender))
    private fun signals(raw:String,assessment:AlertAssessment=assess(raw))=
        SmsIntelligence.observations(sender,raw,"synthetic-sms",at,assessment)

    @Test fun suffixCurrencyInLabelledBalanceIsNotThePaymentAmount(){
        val raw="INR 1,234.50 debited from A/c XX1234. Avbl Bal: 12,345.67 INR"
        val event=requireNotNull(assess(raw).evidence)
        assertEquals(123450L,event.minor)
        assertEquals(Kind.UNKNOWN,event.kind)
        assertEquals("••••1234",event.account)
        val balance=signals(raw).accounts.single{it.valueType==ReportedValue.BALANCE}
        assertEquals(1234567L,balance.minor)
        assertEquals("1234",balance.account.suffix)
    }

    @Test fun suffixCreditLimitIsNotSpendingAndPreservesKnownCardIdentity(){
        val raw="INR 500 spent on HDFC credit card ending 1234 at Example Shop. Available credit limit 20,000 INR."
        val event=requireNotNull(assess(raw).evidence)
        assertEquals(50000L,event.minor)
        assertEquals(Kind.PURCHASE,event.kind)
        assertEquals("1234",event.payment.cardSuffix)
        assertEquals("Example Shop",event.party)
        assertEquals(2000000L,signals(raw).accounts.single{it.valueType==ReportedValue.AVAILABLE_LIMIT}.minor)
    }

    @Test fun actualBalanceDebitIsNotStrippedOrMistakenForRemainingBalance(){
        val raw="Balance INR 500 was debited from A/c XX1234. Avl bal 2,000 INR."
        assertEquals(50000L,requireNotNull(assess(raw).evidence).minor)
        assertEquals(200000L,signals(raw).accounts.single{it.valueType==ReportedValue.BALANCE}.minor)
        val only="Balance 500 INR was debited from A/c XX1234"
        assertEquals(50000L,requireNotNull(assess(only).evidence).minor)
        assertTrue(signals(only).accounts.none{it.valueType==ReportedValue.BALANCE})
    }

    @Test fun twoSeparateEqualCardPurchasesDoNotCollapseToOne(){
        val one="INR 500 spent on HDFC credit card ending 1234 at Example Shop"
        val two="INR 500 spent on HDFC credit card ending 1234 at Other Shop"
        for(separator in listOf("; ",". ","\n"," and ")){
            val raw=one+separator+two
            val assessed=assess(raw)
            assertEquals(AlertReason.AMOUNT_UNCLEAR,assessed.reason)
            assertNull(assessed.evidence)
            assertNotNull(signals(raw,assessed).unresolved)
        }
        // Even repeated merchant/amount does not establish one unique event.
        assertEquals(AlertReason.AMOUNT_UNCLEAR,assess(one+"; "+one).reason)
    }

    @Test fun sameValueLabelAndSingleEventCanStillBeRecognized(){
        val raw="UPI payment successful INR 500\nAmount paid: ₹500\nMerchant: Example Cafe\nUPI Ref: 123456789012"
        val event=requireNotNull(assess(raw).evidence)
        assertEquals(Kind.PURCHASE,event.kind)
        assertEquals(50000L,event.minor)
        assertEquals("upi:123456789012",event.reference)
    }

    @Test fun notificationWithTwoIndependentPaymentsKeepsReviewMarkerNotRawContent(){
        val raw="Rs. 500 spent on credit card at Example Shop; Rs. 500 spent on credit card at Other Shop"
        val pkg="com.phonepe.app"
        val result=PaymentNotification.assess(pkg,"",raw,"synthetic",at,setOf(pkg))
        assertNull(result.event)
        assertNotNull(result.unresolved)
        assertEquals("PHONEPE",result.unresolved!!.issuer)
    }

    @Test fun conflictingExplicitCardIssuerOrCardKindCannotAutoClassifyPurchase(){
        val base="INR 500 spent on HDFC credit card ending 1234 at Example Shop"
        assertEquals(AlertReason.IDENTITY_CONFLICT,assess(base+". SBI credit card ending 1234").reason)
        assertEquals(AlertReason.IDENTITY_CONFLICT,assess(base+". Debit card ending 1234").reason)
        assertNotNull(assess(base+". HDFC Bank credit card ending 1234").evidence)
    }

    @Test fun explicitlyOutgoingOwnerPaymentWithMerchantIsRecognizedButOtherRecipientIsNotPurchase(){
        val raw="Your UPI payment of INR 500 to Example Cafe was successful\nMerchant: Example Cafe"
        val event=requireNotNull(assess(raw).evidence)
        assertEquals(Kind.PURCHASE,event.kind)
        assertTrue(event.payment.outgoing)
        val unknown=requireNotNull(assess(raw.substringBefore("\n")).evidence)
        assertEquals(Kind.UNKNOWN,unknown.kind)
        assertNull(assess(raw.replace("was successful","failed")).evidence?.takeIf{it.status==Status.SETTLED})
    }

    @Test fun repeatedInboxScansDoNotPostAmbiguousDigests(){
        val raw="INR 500 spent on credit card at Example Shop; INR 500 spent on credit card at Other Shop"
        val result=assess(raw)
        val signal=signals(raw,result)
        val first=SmsFinancialBook.capture(Snapshot(),listOf(signal),emptySet())
        val repeat=SmsFinancialBook.capture(first,listOf(signal),emptySet())
        assertEquals(first,repeat)
        assertTrue(first.entries.isEmpty())
        assertEquals(1,first.unreadPayments.size)
        assertEquals(0L,Ledger.totals(first,"INR").net)
    }
}
