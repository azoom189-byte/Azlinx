package com.azlinx.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.azlinx.app.core.LogManager

class ConsoleActivity : AppCompatActivity() {

    private lateinit var tvConsoleOutput: TextView
    private lateinit var scrollConsole: ScrollView

    private val listener: () -> Unit = {
        runOnUiThread {
            refreshText()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_console)

        tvConsoleOutput = findViewById(R.id.tvConsoleOutput)
        scrollConsole = findViewById(R.id.scrollConsole)

        findViewById<Button>(R.id.btnCopyLogs).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Azlinx Logs", LogManager.getAllText()))
            Toast.makeText(this, "تم نسخ السجل كاملاً", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnClearLogs).setOnClickListener {
            LogManager.clear()
        }

        refreshText()
        LogManager.addListener(listener)
    }

    private fun refreshText() {
        val text = LogManager.getAllText()
        tvConsoleOutput.text = if (text.isEmpty()) "لا توجد سجلات بعد..." else text
        scrollConsole.post {
            scrollConsole.fullScroll(View.FOCUS_DOWN)
        }
    }

    override fun onDestroy() {
        LogManager.removeListener(listener)
        super.onDestroy()
    }
}
