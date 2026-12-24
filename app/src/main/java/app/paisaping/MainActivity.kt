package app.paisaping

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var prefs: Prefs
    private lateinit var header: View
    private var payments: List<Payment> = emptyList()

    private val rows = object : BaseAdapter() {
        override fun getCount() = payments.size
        override fun getItem(i: Int) = payments[i]
        override fun getItemId(i: Int) = payments[i].id
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val v = old ?: layoutInflater.inflate(R.layout.row, parent, false)
            val p = payments[i]
            v.findViewById<TextView>(R.id.party).text =
                p.party ?: getString(R.string.paid)
            v.findViewById<TextView>(R.id.detail).text = "${whenText(p.time)} · ${sourceText(p.sources)}"
            v.findViewById<TextView>(R.id.amount).text = rupees(p.paise)
            return v
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.main)
        store = Store.get(this)
        prefs = Prefs(this)
        Speaker.get(this) // Start the speech engine early so the first reply isn't late.

        val list = findViewById<ListView>(R.id.list)
        header = layoutInflater.inflate(R.layout.header, list, false)
        list.addHeaderView(header, null, false)
        list.adapter = rows
        list.setOnItemClickListener { _, _, pos, _ -> confirmDelete(payments[pos - list.headerViewsCount]) }

        header.findViewById<View>(R.id.grant).setOnClickListener { openAccessSettings() }
        header.findViewById<View>(R.id.apps).setOnClickListener { chooseApps() }
        header.findViewById<Switch>(R.id.speak).apply {
            isChecked = prefs.speak
            setOnCheckedChangeListener { _, on ->
                prefs.speak = on
                if (on) say(getString(R.string.voice_sample))
            }
        }
        findViewById<View>(R.id.mic).setOnClickListener { listen() }
        findViewById<EditText>(R.id.ask).setOnEditorActionListener { v, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEND && v.text.isNotBlank()) {
                run(v.text.toString())
                v.text = ""
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
            }
            true
        }
    }

    override fun onStart() {
        super.onStart()
        store.onChange = { runOnUiThread(::refresh) }
    }

    /** Also runs on a quick return from Settings, when onStart is skipped. */
    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        store.onChange = null
        super.onStop()
    }

    private fun refresh() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val all = store.since(0).filter { it.isDebit }
        payments = all.take(500)
        rows.notifyDataSetChanged()

        fun spent(p: Period) = all.filter { it.isDebit && it.time in p.range(today, zone) }
        val day = spent(Period.TODAY)
        header.findViewById<TextView>(R.id.today).text = rupees(day.sumOf { it.paise })
        header.findViewById<TextView>(R.id.summary).text = getString(
            R.string.summary, Assistant.count(day.size), rupees(spent(Period.MONTH).sumOf { it.paise })
        )
        header.findViewById<View>(R.id.setup).visibility = if (hasAccess()) View.GONE else View.VISIBLE
        header.findViewById<View>(R.id.empty).visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
    }

    // --- Voice ---

    private fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.ask_hint))
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, LISTEN)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_recogniser, Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request != LISTEN || result != RESULT_OK) return
        data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(::run)
    }

    private fun run(heard: String) {
        val now = Instant.now()
        val command = Assistant.understand(heard)
        val answer = Assistant.answer(command, store.since(0).filter { it.isDebit }, now, ZoneId.systemDefault())
        if (command is Command.Add) {
            store.insert(command.payment.copy(time = now.toEpochMilli(), sources = setOf(Sources.MANUAL)))
        }
        findViewById<TextView>(R.id.reply).apply {
            visibility = View.VISIBLE
            text = getString(R.string.reply, heard, answer)
        }
        say(answer)
    }

    private fun say(text: String) {
        if (!Speaker.get(this).say(text)) Toast.makeText(this, R.string.no_voice, Toast.LENGTH_LONG).show()
    }

    // --- Settings ---

    private fun hasAccess(): Boolean =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
            .split(":").any { ComponentName.unflattenFromString(it)?.packageName == packageName }

    private fun openAccessSettings() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    private fun chooseApps() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { (pkg, _) -> pkg != packageName && pkg !in Sources.payApps && pkg !in Sources.inboxes }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        val chosen = prefs.extraApps.toMutableSet()
        AlertDialog.Builder(this)
            .setTitle(R.string.choose_apps)
            .setMultiChoiceItems(
                apps.map { it.second }.toTypedArray(), apps.map { it.first in chosen }.toBooleanArray()
            ) { _, i, on -> if (on) chosen += apps[i].first else chosen -= apps[i].first }
            .setPositiveButton(R.string.save) { _, _ -> prefs.extraApps = chosen }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(p: Payment) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_title, rupees(p.paise)))
            .setMessage(R.string.delete_message)
            .setPositiveButton(R.string.delete) { _, _ -> store.delete(p.id) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- Text ---

    private fun whenText(time: Long): String {
        val t = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
        val clock = t.format(DateTimeFormatter.ofPattern("h:mm a"))
        return when (t.toLocalDate()) {
            LocalDate.now() -> clock
            LocalDate.now().minusDays(1) -> "Yesterday, $clock"
            else -> t.format(DateTimeFormatter.ofPattern("d MMM")) + ", " + clock
        }
    }

    private fun sourceText(sources: Set<String>) = sources.joinToString(" + ") { pkg ->
        if (pkg == Sources.MANUAL) getString(R.string.added_by_you)
        else try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            getString(R.string.removed_app)
        }
    }

    private companion object { const val LISTEN = 1 }
}
