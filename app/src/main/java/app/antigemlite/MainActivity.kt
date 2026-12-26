package app.antigemlite

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private val names = arrayOf("Gemini", "Groq", "OpenRouter")
    private val urls = arrayOf(
        "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
        "https://api.groq.com/openai/v1/chat/completions",
        "https://openrouter.ai/api/v1/chat/completions")
    private val models = arrayOf("gemini-flash-latest", "openai/gpt-oss-20b", "openrouter/free")

    private val prefs by lazy { getSharedPreferences("s", MODE_PRIVATE) }
    private val store by lazy { File(filesDir, "chats.json") }
    private lateinit var chats: JSONArray
    private var chat = JSONArray()
    @Volatile private var busy = false

    private lateinit var messages: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var send: Button
    private lateinit var term: TextView
    private lateinit var termScroll: ScrollView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        chats = runCatching { JSONArray(store.readText()) }.getOrDefault(JSONArray())

        chatScroll = ScrollView(this)
        messages = column()
        chatScroll.addView(messages)
        val input = field("Message")
        send = button("Send") {
            if (busy) busy = false
            else if (input.text.isNotBlank() && ask(input.text.toString())) input.setText("")
        }
        val chatPage = column().apply {
            addView(chatScroll, fill())
            addView(row().apply { addView(input, LinearLayout.LayoutParams(0, -2, 1f)); addView(send) })
        }

        term = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 13f; setTextColor(Color.GREEN); setTextIsSelectable(true) }
        termScroll = ScrollView(this).apply { addView(term) }
        val cmd = field("$ command").apply { typeface = Typeface.MONOSPACE }
        val run = button("Run") {
            val c = cmd.text.toString()
            print("$ $c\n"); cmd.setText("")
            Thread { Native.shellWrite(c) }.start()
        }
        val termPage = column().apply {
            visibility = View.GONE
            addView(termScroll, fill())
            addView(row().apply { addView(cmd, LinearLayout.LayoutParams(0, -2, 1f)); addView(run) })
        }

        fun show(terminal: Boolean) {
            chatPage.visibility = if (terminal) View.GONE else View.VISIBLE
            termPage.visibility = if (terminal) View.VISIBLE else View.GONE
        }
        val bar = row().apply {
            listOf<Pair<String, () -> Unit>>(
                "Chat" to { show(false) },
                "Term" to { show(true) },
                "New" to { if (!busy) { show(false); chat = JSONArray(); draw() } },
                "History" to { if (!busy) { show(false); history() } },
                "Keys" to { settings() },
            ).forEach { (t, f) -> addView(button(t, f), LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        setContentView(column().apply {
            setBackgroundColor(Color.rgb(14, 15, 19))
            addView(bar); addView(chatPage, fill()); addView(termPage, fill())
        })
        startShell()
    }

    private fun startShell() = Thread {
        Native.shellStart(filesDir.path)
        while (true) {
            val b = Native.shellRead()
            if (b.isEmpty()) break
            val s = String(b)
            runOnUiThread { print(s) }
        }
        runOnUiThread { print("[shell closed, reopen the app]\n") }
    }.start()

    private fun print(s: String) {
        term.text = (term.text.toString() + s).takeLast(20000)
        termScroll.post { termScroll.fullScroll(View.FOCUS_DOWN) }
    }

    /** Returns false if no API key is set yet. */
    private fun ask(q: String): Boolean {
        val p = prefs.getInt("p", 0)
        val key = prefs.getString("k$p", "")!!
        if (key.isEmpty()) { settings(); return false }
        if (chat.length() == 0) chats.put(chat)
        chat.put(JSONObject().put("role", "user").put("content", q))
        val context = JSONArray()
        for (i in maxOf(0, chat.length() - 20) until chat.length()) context.put(chat.get(i))
        val body = JSONObject().put("model", prefs.getString("m$p", models[p]))
            .put("messages", context).put("stream", true).toString()
        draw()
        val reply = bubble("assistant", "…")
        val out = StringBuffer()
        val pending = java.util.concurrent.atomic.AtomicBoolean()
        busy = true; send.text = "Stop"
        Thread {
            val err = Native.chat(urls[p], key, body) { t ->
                out.append(t)
                if (pending.compareAndSet(false, true)) reply.postDelayed({
                    pending.set(false); reply.text = out.toString(); down()
                }, 80)
                busy
            }
            runOnUiThread {
                busy = false; send.text = "Send"
                if (out.isNotEmpty()) {
                    chat.put(JSONObject().put("role", "assistant").put("content", out.toString()))
                }
                save()
                reply.postDelayed({
                    reply.text = if (err.isEmpty()) out.toString() else "$out\n⚠ $err"; down()
                }, 100)
            }
        }.start()
        return true
    }

    private fun save() = store.writeText(chats.toString())
    private fun down() = chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }

    private fun draw() {
        messages.removeAllViews()
        for (i in 0 until chat.length()) chat.getJSONObject(i).let { bubble(it.getString("role"), it.getString("content")) }
        down()
    }

    private fun bubble(role: String, s: String) = TextView(this).also {
        it.text = s; it.textSize = 16f; it.setTextIsSelectable(true)
        it.setTextColor(Color.WHITE); it.setPadding(28, 20, 28, 20)
        if (role == "user") it.setBackgroundColor(Color.rgb(38, 42, 56))
        messages.addView(it)
    }

    private fun history() {
        val titles = Array(chats.length()) { chats.getJSONArray(it).getJSONObject(0).getString("content").take(40) }
        AlertDialog.Builder(this).setTitle("History")
            .setItems(titles) { _, i -> chat = chats.getJSONArray(i); draw() }.show()
    }

    private fun settings() {
        var p = prefs.getInt("p", 0)
        val key = field("API key")
        val model = field("Model")
        fun load() { key.setText(prefs.getString("k$p", "")); model.setText(prefs.getString("m$p", models[p])) }
        val group = RadioGroup(this)
        names.forEachIndexed { i, n -> group.addView(RadioButton(this).apply { text = n; id = i + 1 }) }
        group.check(p + 1); load()
        group.setOnCheckedChangeListener { _, id -> p = id - 1; load() }
        val box = column().apply { setPadding(40, 20, 40, 0); addView(group); addView(key); addView(model) }
        AlertDialog.Builder(this).setTitle("Provider").setView(box).setPositiveButton("Save") { _, _ ->
            prefs.edit().putInt("p", p).putString("k$p", key.text.toString().trim())
                .putString("m$p", model.text.toString().trim()).apply()
        }.show()
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this)
    private fun fill() = LinearLayout.LayoutParams(-1, 0, 1f)
    private fun field(h: String) = EditText(this).apply { hint = h; maxLines = 4 }
    private fun button(t: String, f: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 13f; minWidth = 0; minimumWidth = 0
        setOnClickListener { f() }
    }
}
