package dev.arceas.cocauto

import android.util.Log

/** Tiny shared state between the service, the engine and the UI. */
object Bus {
    @Volatile var running = false
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun log(s: String) {
        lines.addLast(s)
        while (lines.size > 80) lines.removeFirst()
        Log.i("CoCAuto", s)
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")
}
