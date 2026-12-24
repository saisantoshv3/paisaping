package app.paisaping

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Message wording here is modelled on common formats, not captured from live accounts. */
class CoreTest {
    private fun check(text: String, paise: Long, debit: Boolean, party: String?) {
        val p = PaymentParser.parse(text)
        assertEquals(text, Triple(paise, debit, party), p?.let { Triple(it.paise, it.isDebit, it.party) })
    }

    @Test fun moneyOut() {
        check("Sent Rs.20.00\nFrom HDFC Bank A/C x1234\nTo CHAI POINT\nOn 12/12/26\nRef 634512345678", 20_00, true, "Chai Point")
        check("Dear Customer, Rs.50.00 has been debited from account 1234 to VPA chai@ybl CHAI POINT on 12-12-26. Your UPI transaction reference number is 634512345678.", 50_00, true, "Chai Point")
        check("ICICI Bank Acct XX123 debited for Rs 40.00 on 01-Jan-27; RAJU KUMAR credited. UPI:634512345678.", 40_00, true, "Raju Kumar")
        check("Payment successful\n₹35 paid to Ravi Stores", 35_00, true, "Ravi Stores")
        check("Rs. 120.50 spent on HDFC Bank Card x4321 at SWIGGY on 2026-12-24. Avl Lmt: Rs. 50,000", 120_50, true, "Swiggy")
        check("Avl Bal Rs 9,000. INR 99 debited from A/c XX12 to netflix@upi", 99_00, true, "netflix")
        check("Paid ₹50 to Raju\nYou won a cashback reward of ₹5", 50_00, true, "Raju")
    }

    @Test fun moneyIn() {
        check("Raju paid you ₹200\nPaid via Google Pay", 200_00, false, "Raju")
        check("Money received\n₹50 from Raju", 50_00, false, "Raju")
        check("Rs.75 credited to your A/c XX12 from SITA DEVI on 24-12-26", 75_00, false, "Sita Devi")
    }

    @Test fun amounts() {
        assertEquals(1_250_00L, PaymentParser.parse("₹1,250 paid to Shop")!!.paise)
        assertEquals("634512345678", PaymentParser.parse("₹12 paid to Shop. UPI Ref 634512345678")!!.ref)
    }

    @Test fun ignoresEverythingElse() {
        listOf(
            "123456 is your OTP for payment of Rs 200 to Amazon",
            "Payment of ₹50 to Raju failed",
            "Raju has requested ₹100 from you",
            "Rs 199 will be debited on 28-12-26 for Netflix mandate",
            "Get ₹100 cashback when you pay your bill",
            "Your bill of ₹450 is due on 5 Jan",
            "Your balance is ₹300",
            "Flat ₹150 off! Order now",
            "Good morning",
        ).forEach { assertNull(it, PaymentParser.parse(it)) }
    }

    @Test fun readsOnlyTrustedSenders() {
        val gmail = "com.google.android.gm"
        val sms = "com.google.android.apps.messaging"
        assertEquals("x", Sources.textToParse(gmail, "HDFC Bank InstaAlerts", "x", emptySet()))
        assertEquals("x", Sources.textToParse(sms, "VM-HDFCBK-S", "x", emptySet()))
        assertNull(Sources.textToParse(sms, "Raju", "I paid Rs 200", emptySet()))
        assertNull(Sources.textToParse("com.whatsapp", "Raju", "I paid Rs 200", emptySet()))
        assertEquals("a\nb", Sources.textToParse("com.mybank", "a", "b", setOf("com.mybank")))
    }

    @Test fun countsOnePaymentOnce() {
        val gpay = Payment(20_00, true, time = 1_000_000, sources = setOf("gpay"))
        val again = Payment(20_00, true, time = 1_060_000)
        assertEquals(gpay, Dedup.match(again, "gmail", listOf(gpay)))
        assertNull("same app twice is two payments", Dedup.match(again, "gpay", listOf(gpay)))
        assertNull(Dedup.match(again.copy(time = 1_000_000 + Dedup.WINDOW_MS + 1), "gmail", listOf(gpay)))
        assertNull(Dedup.match(again.copy(ref = "2"), "gmail", listOf(gpay.copy(ref = "1"))))
        assertNull(Dedup.match(again.copy(paise = 21_00), "gmail", listOf(gpay)))
    }

    @Test fun understandsCommands() {
        assertEquals(Command.Total(Period.TODAY, null), Assistant.understand("How much did I spend today"))
        assertEquals(Command.Total(Period.WEEK, "raju"), Assistant.understand("how much did I pay to Raju this week?"))
        assertEquals(Command.MoneyIn, Assistant.understand("how much did I receive yesterday"))
        assertEquals(Command.Total(Period.MONTH, null), Assistant.understand("total spent this month"))
        assertEquals(Command.Last, Assistant.understand("what was my last payment"))
        assertEquals(Command.Add(Payment(40_00, true, "Tea")), Assistant.understand("I paid 40 rupees for tea"))
        assertEquals(Command.Add(Payment(125_00, true, "Bus")), Assistant.understand("spent one hundred and twenty five rupees on bus"))
        assertEquals(Command.MoneyIn, Assistant.understand("received ₹100 from Sita"))
        assertEquals(Command.TooBig, Assistant.understand("I paid 900 rupees to Raju"))
        assertEquals(Command.Unknown, Assistant.understand("play some music"))
    }

    @Test fun answersInWords() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = Instant.parse("2026-12-24T12:00:00Z")
        val t = now.toEpochMilli()
        val all = listOf(
            Payment(20_00, true, "Raju", time = t),
            Payment(49_50, true, "Tea", time = t - 1000),
            Payment(100_00, true, "Bus", time = t - 86_400_000),
        )
        fun ask(q: String) = Assistant.answer(Assistant.understand(q), all, now, zone)
        assertEquals("You paid 69 rupees 50 paise today, in 2 payments.", ask("how much did I spend today"))
        assertEquals("You paid 100 rupees yesterday, in 1 payment.", ask("how much did I spend yesterday"))
        assertEquals("Added 40 rupees for Tea.", ask("I paid 40 rupees for tea"))
        assertEquals("Last time, you paid 20 rupees to Raju.", ask("last payment"))
        assertEquals("I only track payments you make, not money you receive.", ask("how much did I receive today"))
        assertEquals("You paid 35 rupees to Ravi Stores.", Assistant.announce(Payment(35_00, true, "Ravi Stores")))
    }
}
