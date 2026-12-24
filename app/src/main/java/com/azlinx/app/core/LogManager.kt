package com.azlinx.app.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object LogManager {
    private const val MAX_LINES = 1500
    private val lines = CopyOnWriteArrayList<String>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun log(tag: String, message: String) {
        val entry = "[${timeFmt.format(Date())}] [$tag] $message"
        lines.add(entry)
        while (lines.size > MAX_LINES) {
            lines.removeAt(0)
        }
        listeners.forEach { it.invoke() }
    }

    fun getAllText(): String = lines.joinToString("\n")

    fun clear() {
        lines.clear()
        listeners.forEach { it.invoke() }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }
}
