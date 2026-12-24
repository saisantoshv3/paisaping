package app.paisaping

/** Which apps' notifications are read. Anything else is ignored before its text is looked at. */
object Sources {
    const val MANUAL = "manual"

    val payApps = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp", // BHIM
        "com.dreamplug.androidapp", // CRED
        "com.snapwork.hdfc",
        "com.sbi.lotusintouch", // YONO SBI
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.msf.kbank.mobile", // Kotak
    )

    /** These carry personal messages too, so the sender must also look like a bank. */
    val inboxes = setOf(
        "com.google.android.gm",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
    )

    private val bankSender = Regex(
        "(?i)\\bbank\\b|bank$|\\b(?:hdfc|icici|sbi|axis|kotak|paytm|phonepe)|^[A-Z]{2}-[A-Z0-9]{3,9}(?:-[A-Z])?$"
    )

    /** The text to parse, or null if this notification must be ignored. */
    fun textToParse(pkg: String, title: String, body: String, extraApps: Set<String>): String? = when {
        pkg in inboxes -> body.takeIf { bankSender.containsMatchIn(title.trim()) }
        pkg in payApps || pkg in extraApps -> "$title\n$body"
        else -> null
    }
}
