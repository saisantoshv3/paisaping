package app.paisaping

/** One payment is often reported by GPay, the bank app and a bank email. Count it once. */
object Dedup {
    const val WINDOW_MS = 15 * 60_000L

    /** The recorded payment that [new], reported by [source], repeats; null if it is a new payment. */
    fun match(new: Payment, source: String, recent: List<Payment>): Payment? {
        val same = recent.filter { it.paise == new.paise && it.isDebit == new.isDebit }
        if (new.ref != null) same.firstOrNull { it.ref == new.ref }?.let { return it }
        return same.filter {
            // The same app reporting the same amount twice means two real payments.
            source !in it.sources &&
                kotlin.math.abs(it.time - new.time) <= WINDOW_MS &&
                (it.ref == null || new.ref == null)
        }.minByOrNull { it.time }
    }
}
