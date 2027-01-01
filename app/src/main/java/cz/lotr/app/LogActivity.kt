package cz.lotr.app

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.BufferedReader
import java.io.InputStreamReader

class LogActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var textView: TextView
    private lateinit var scroll: ScrollView
    private lateinit var filterInput: EditText
    private var process: Process? = null
    private var reader: BufferedReader? = null
    private val lines = mutableListOf<String>()
    private var filter: String = ""

    private val readerRunnable = object : Runnable {
        override fun run() {
            val r = reader
            if (r != null) {
                try {
                    var line: String?
                    var count = 0
                    while (count < 50 && r.ready()) {
                        line = r.readLine() ?: break
                        lines.add(line)
                        count++
                    }
                } catch (_: Exception) {}
                if (lines.size > 500) {
                    lines.subList(0, lines.size - 500).clear()
                }
                updateText()
            }
            handler.postDelayed(this, 500)
        }
    }

    private fun matchesFilter(line: String, pattern: String): Boolean {
        if (pattern.isEmpty()) return true
        val parts = pattern.split("*")
        var pos = 0
        for (part in parts) {
            if (part.isEmpty()) continue
            val idx = line.indexOf(part, pos, ignoreCase = true)
            if (idx < 0) return false
            pos = idx + part.length
        }
        return true
    }

    private fun updateText() {
        val filtered = if (filter.isEmpty()) lines else lines.filter { matchesFilter(it, filter) }
        textView.text = filtered.joinToString("\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        filterInput = EditText(this).apply {
            hint = "Filtr (napr. GPS*fronta, *BTS*)..."
            setSingleLine()
            isFocusable = true
            isFocusableInTouchMode = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    filter = s?.toString() ?: ""
                    updateText()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        scroll = ScrollView(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
        }
        textView = TextView(this).apply {
            setTextIsSelectable(true)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            isFocusable = false
            isFocusableInTouchMode = false
        }
        scroll.addView(textView)

        layout.addView(filterInput)
        layout.addView(scroll)
        setContentView(layout)

        filterInput.requestFocus()

        try {
            process = Runtime.getRuntime().exec(arrayOf("logcat", "-s", "LoTr"))
            reader = BufferedReader(InputStreamReader(process!!.inputStream))
        } catch (e: Exception) {
            textView.text = "Nelze spustit logcat: ${e.message}\n\n" +
                "Zkuste jednorazove:\n" +
                "adb shell pm grant cz.lotr.app android.permission.READ_LOGS"
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(readerRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(readerRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        reader?.close()
        process?.destroy()
    }
}
