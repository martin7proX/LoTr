package cz.lotr.app

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ScrollView
import android.widget.TextView
import java.io.BufferedReader
import java.io.InputStreamReader

class LogActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var textView: TextView
    private lateinit var scroll: ScrollView
    private var process: Process? = null
    private var reader: BufferedReader? = null
    private val lines = mutableListOf<String>()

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
                textView.text = lines.joinToString("\n")
                scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        scroll = ScrollView(this)
        textView = TextView(this).apply {
            setTextIsSelectable(true)
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        scroll.addView(textView)
        setContentView(scroll)

        try {
            process = Runtime.getRuntime().exec(arrayOf("logcat", "-s", "LoTr"))
            reader = BufferedReader(InputStreamReader(process!!.inputStream))
        } catch (e: Exception) {
            textView.text = "Nelze spustit logcat: ${e.message}"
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
