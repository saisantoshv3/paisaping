package app.paisaping

/** RBI's rule covers transactions of ₹500 or less, so exactly ₹500 counts. */
const val LIMIT_PAISE = 500_00L

data class Payment(
    val paise: Long,
    val isDebit: Boolean,
    val party: String? = null,
    val ref: String? = null,
    val time: Long = 0,
    val sources: Set<String> = emptySet(),
    val id: Long = 0,
)

fun rupees(paise: Long): String =
    if (paise % 100 == 0L) "₹%,d".format(paise / 100) else "₹%,d.%02d".format(paise / 100, paise % 100)

fun spokenRupees(paise: Long): String {
    val r = paise / 100
    val p = paise % 100
    val rs = "$r ${if (r == 1L) "rupee" else "rupees"}"
    return when {
        p == 0L -> rs
        r == 0L -> "$p paise"
        else -> "$rs $p paise"
    }
}
