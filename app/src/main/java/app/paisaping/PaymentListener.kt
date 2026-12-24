package app.paisaping

import android.app.Notification
import android.content.ComponentName
import android.media.AudioManager
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.security.MessageDigest

/** Android runs this in the background once the user grants notification access. */
class PaymentListener : NotificationListenerService() {

    override fun onListenerConnected() {
        // Pick up payments that arrived while the phone was restarting.
        try {
            activeNotifications?.forEach(::handle)
        } catch (e: SecurityException) {
            Log.w("PaisaPing", "Notification access was withdrawn", e)
        }
    }

    override fun onListenerDisconnected() =
        requestRebind(ComponentName(this, PaymentListener::class.java))

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val time = n.`when`.takeIf { it in 1..System.currentTimeMillis() } ?: sbn.postTime

        // SMS apps bundle several messages into one notification; read each of them.
        @Suppress("DEPRECATION")
        val messages = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.filterIsInstance<Bundle>()
        if (!messages.isNullOrEmpty()) {
            for (m in messages) {
                val text = m.getCharSequence("text")?.toString() ?: continue
                process(sbn, title, text, m.getLong("time", time))
            }
            return
        }
        val short = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        process(sbn, title, if (big.length > short.length) big else short, time)
    }

    private fun process(sbn: StatusBarNotification, title: String, body: String, time: Long) {
        val prefs = Prefs(this)
        val text = Sources.textToParse(sbn.packageName, title, body, prefs.extraApps) ?: return
        val parsed = PaymentParser.parse(text) ?: return
        // This app is for the person paying: money received is not logged or spoken.
        if (!parsed.isDebit || parsed.paise > LIMIT_PAISE) return

        val now = System.currentTimeMillis()
        val store = Store.get(this)
        if (!store.firstSight(fingerprint("${sbn.key}|$time|$text"), now)) return

        val payment = parsed.copy(time = time)
        val isNew = store.record(payment, sbn.packageName)
        val fresh = now - time < 5 * 60_000
        if (isNew && fresh && prefs.speak && !isSilenced()) {
            Speaker.get(this).say(Assistant.announce(payment))
        }
    }

    /** Stay quiet when the phone is on silent, vibrate or Do Not Disturb. */
    private fun isSilenced(): Boolean =
        getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL ||
            currentInterruptionFilter > INTERRUPTION_FILTER_ALL

    private fun fingerprint(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
