package app.paisaping

/** Turns the text of a payment notification, bank SMS or bank email into a [Payment]. */
object PaymentParser {
    private const val I = "(?i)"
    private val currency = Regex("$I(?:₹|\\b(?:rs|inr)\\b\\.?|\\brs\\.?(?=\\d)|\\binr(?=\\d))\\s*")
    private val amount = Regex("₹(\\d[\\d,]*(?:\\.\\d{1,2})?)")
    private val balance = Regex("$I(?:bal(?:ance)?|limit|lmt)\\b[^₹.]{0,20}$")

    /** The message is not about a completed payment. */
    private val notDone = Regex(
        "$I\\b(?:otp|one[- ]time password|failed|declined|unsuccessful|pending|not (?:be )?(?:processed|completed)" +
            "|request(?:ed|s|ing)?\\s+(?:money|₹|for ₹|payment|of ₹|from)|has requested|collect request" +
            "|will be|would be|to be (?:paid|debited)|is due|due (?:on|date|by)|overdue|reminder)"
    )
    private val promo = Regex(
        "$I\\b(?:get|win|earn|save|flat|up ?to|upto|offer|cashback|reward|voucher|coupon|loan|discount|pay now)\\b"
    )
    private val toYou = Regex("$I\\b(?:paid|sent|transferred)\\b[^.]{0,12}\\b(?:to )?you\\b")
    private val verb = Regex(
        "$I\\b(?:(debited|paid|sent|spent|withdrawn|transferred|purchase)|(received|credited|deposited|refund(?:ed)?))\\b"
    )
    private val weakDebit = Regex("$I\\bpayment (?:of|to)\\b|\\bpayment successful\\b")
    private val ref = Regex("(?<![\\dXx*])\\d{12}(?!\\d)")
    private val vpa = Regex("[\\w.\\-]+@[A-Za-z]\\w*")

    fun parse(raw: String): Payment? {
        val text = raw.replace(currency, "₹").replace(Regex("[ \\t\\u00A0]+"), " ").trim()
        if (notDone.containsMatchIn(text)) return null
        val sentences = text.split(Regex("(?<=[.!?])\\s+|\\n+"))
        // Prefer one sentence holding both amount and verb, so a trailing ad can't confuse things.
        for (s in sentences) if (!promo.containsMatchIn(s)) read(s, text)?.let { return it }
        // Titles often hold the verb and the body the amount ("Money received" / "₹50 from Raju").
        return if (promo.containsMatchIn(text)) null else read(text.replace("\n", " "), text)
    }

    private fun read(s: String, whole: String): Payment? {
        val m = amount.findAll(s).firstOrNull { !balance.containsMatchIn(s.substring(0, it.range.first)) }
            ?: return null
        val debit = isDebit(s) ?: return null
        val paise = toPaise(m.groupValues[1]) ?: return null
        if (paise <= 0) return null
        return Payment(paise, debit, party(s, debit) ?: ownLine(whole, debit), ref.find(whole)?.value)
    }

    private fun isDebit(s: String): Boolean? {
        if (toYou.containsMatchIn(s)) return false
        // First verb wins: "debited from your a/c and credited to Raju" is money out.
        verb.find(s)?.let { return it.groupValues[1].isNotEmpty() }
        return if (weakDebit.containsMatchIn(s)) true else null
    }

    fun toPaise(s: String): Long? =
        s.replace(",", "").toBigDecimalOrNull()?.movePointRight(2)?.toLong()

    private const val NAME = "((?:VPA )?[\\p{L}\\d@][^,;:\\n₹]*?)"
    private const val END =
        "(?=\\s+(?:on|via|using|ref|from|to|upi|has|is|was|with|by|through|towards|dated|successful(?:ly)?|credited|at)\\b|\\s*[,;:(\\n₹]|\\.(?:\\s|$)|\\s+-|\\s*!|\\s*$)"
    private val paidTo = Regex("$I\\b(?:to|at|towards)\\s+$NAME$END")
    private val gotFrom = Regex("$I\\b(?:from|by)\\s+$NAME$END")
    private val otherCredited = Regex("$I;\\s*([^;₹]+?)\\s+credited\\b")
    private val sender = Regex("$I^\\s*(.+?)\\s+(?:has\\s+)?(?:paid|sent|transferred)\\b")
    private val ownAccount =
        Regex("$I^(?:your?|my|the|a|an|a/c|ac|acct|account|card|bank|upi|you)\\b|\\b(?:a/c|acct|account)\\b|bank\\b.*[x*]+\\d")

    private fun party(s: String, debit: Boolean): String? {
        val found = if (debit) {
            paidTo.findAll(s).map { it.groupValues[1] } + otherCredited.findAll(s).map { it.groupValues[1] }
        } else {
            val payer = if (toYou.containsMatchIn(s)) sender.find(s)?.groupValues?.get(1) else null
            sequenceOf(payer).filterNotNull() + gotFrom.findAll(s).map { it.groupValues[1] }
        }
        return found.map { clean(it) }.firstOrNull { it.length >= 2 && !ownAccount.containsMatchIn(it) }
    }

    /** Some banks put the name on a line of its own: "To CHAI POINT". */
    private fun ownLine(whole: String, debit: Boolean): String? {
        val prefix = if (debit) "to " else "from "
        return whole.lines().firstOrNull { it.trim().startsWith(prefix, ignoreCase = true) }?.let { party(it.trim(), debit) }
    }

    private fun clean(name: String): String {
        val n = name.replace(Regex("$I^VPA\\s+"), "").trim()
        val withoutVpa = n.replace(vpa, "").trim()
        val best = withoutVpa.ifEmpty { n.substringBefore('@') }.take(40).trim()
        val shouting = best.any { it.isLetter() } && best == best.uppercase()
        return if (shouting) best.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        else best
    }
}
