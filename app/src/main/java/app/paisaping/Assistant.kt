package app.paisaping

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

sealed interface Command {
    data class Add(val payment: Payment) : Command
    data class Total(val period: Period, val party: String?) : Command
    data object MoneyIn : Command
    data object Last : Command
    data object TooBig : Command
    data object Unknown : Command
}

enum class Period(val spoken: String) {
    TODAY("today"), YESTERDAY("yesterday"), WEEK("in the last 7 days"), MONTH("this month");

    /** Start (inclusive) and end (exclusive) in epoch millis. */
    fun range(today: LocalDate, zone: ZoneId): LongRange {
        val (from, until) = when (this) {
            TODAY -> today to today.plusDays(1)
            YESTERDAY -> today.minusDays(1) to today
            WEEK -> today.minusDays(6) to today.plusDays(1)
            MONTH -> today.withDayOfMonth(1) to today.plusDays(1)
        }
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        return ms(from) until ms(until)
    }
}

/** Understands spoken or typed questions, and words the replies and announcements. */
object Assistant {
    private val question = Regex("^(?:how|what|who|when|did|show|tell|total|which|where|is|are|do)\\b|\\?$")
    private val credit = Regex("\\b(?:received?|got|credited|incoming|came)\\b")
    private val add = Regex("\\b(?:add|paid|pay|spent|spend|sent|gave|record|note|bought)\\b")
    private val number = Regex("(?:₹|rs\\.?|inr)?\\s*(\\d[\\d,]*(?:\\.\\d{1,2})?)")
    private val party = Regex("\\b(?:to|from|for|on|at)\\s+(?!today|yesterday|this|the last|last|me\\b)(.+?)(?=\\s+(?:today|yesterday|this|in the|last|for|on|at)\\b|[?.!]|$)")

    fun understand(spoken: String): Command {
        val s = wordsToDigits(spoken.trim().lowercase())
        val who = party.find(s)?.groupValues?.get(1)?.trim()
            ?.takeUnless { it.isEmpty() || it.first().isDigit() || it.first() == '₹' }
        if (credit.containsMatchIn(s)) return Command.MoneyIn
        if (!question.containsMatchIn(s) && add.containsMatchIn(s)) {
            val paise = number.find(s)?.let { PaymentParser.toPaise(it.groupValues[1]) }
            if (paise != null && paise > 0) {
                if (paise > LIMIT_PAISE) return Command.TooBig
                return Command.Add(Payment(paise, true, who?.replaceFirstChar { it.uppercase() }))
            }
        }
        if (Regex("\\b(?:last|latest|recent) (?:payment|transaction|one)\\b").containsMatchIn(s)) return Command.Last
        val period = when {
            "yesterday" in s -> Period.YESTERDAY
            "week" in s || "7 days" in s -> Period.WEEK
            "month" in s -> Period.MONTH
            else -> Period.TODAY
        }
        val isTotal = Regex("\\b(?:how much|how many|total|spent|spend|spending|paid|payments?|transactions?)\\b")
        return if (isTotal.containsMatchIn(s)) Command.Total(period, who) else Command.Unknown
    }

    fun answer(c: Command, all: List<Payment>, now: Instant, zone: ZoneId): String = when (c) {
        is Command.Add -> c.payment.run {
            "Added ${spokenRupees(paise)}" + (party?.let { " for $it" } ?: "") + "."
        }
        Command.MoneyIn -> "I only track payments you make, not money you receive."
        Command.TooBig -> "I only track payments of 500 rupees or less."
        Command.Last -> all.maxByOrNull { it.time }?.let { "Last time, " + announce(it).replaceFirstChar { c -> c.lowercase() } }
            ?: "There are no payments yet."
        is Command.Total -> {
            val range = c.period.range(now.atZone(zone).toLocalDate(), zone)
            val hits = all.filter {
                it.time in range && it.isDebit &&
                    (c.party == null || it.party?.contains(c.party, ignoreCase = true) == true)
            }
            val who = c.party?.let { " to $it" } ?: ""
            if (hits.isEmpty()) "You have paid nothing$who ${c.period.spoken}, in payments up to 500 rupees."
            else "You paid ${spokenRupees(hits.sumOf { it.paise })}$who ${c.period.spoken}, in ${count(hits.size)}."
        }
        Command.Unknown ->
            "Try: how much did I spend today, what was my last payment, or, I paid 40 rupees for tea."
    }

    fun announce(p: Payment): String =
        "You paid ${spokenRupees(p.paise)}" + (p.party?.let { " to $it" } ?: "") + "."

    fun count(n: Int) = if (n == 1) "1 payment" else "$n payments"

    private val units = ("zero one two three four five six seven eight nine ten eleven twelve thirteen " +
        "fourteen fifteen sixteen seventeen eighteen nineteen").split(" ")
    private val tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(" ")

    /** "one hundred and twenty five rupees" to "125 rupees". Lone words such as "one" stay as they are. */
    private fun wordsToDigits(s: String): String {
        val word = (units + tens + "hundred").joinToString("|")
        return Regex("\\b(?:a )?(?:$word)(?:[ -](?:and )?(?:$word))*(?= (?:rupees?|rs)\\b)").replace(s) { m ->
            var total = 0
            for (w in m.value.split(" ", "-")) when (w) {
                in units -> total += units.indexOf(w)
                in tens -> total += (tens.indexOf(w) + 2) * 10
                "hundred" -> total = maxOf(total, 1) * 100
            }
            total.toString()
        }
    }
}
