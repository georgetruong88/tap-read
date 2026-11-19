package com.tapread

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** In-app ring log + crash capture, shown under Settings → Diagnostics. */
object AppLog {
    private const val MAX = 200
    private val lines = ArrayDeque<String>()
    val text = MutableStateFlow("")
    /** Full text of the crash that ended the previous run, until dismissed. */
    val lastCrash = MutableStateFlow<String?>(null)
    private var crashFile: File? = null
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun init(context: Context) {
        crashFile = File(context.filesDir, "crash.txt")
        crashFile?.takeIf { it.exists() }?.let { f ->
            val t = f.readText()
            lastCrash.value = t
            add("LAST CRASH: " + t.take(1500))
            f.delete()
        }
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                crashFile?.writeText("${Date()} thread=${t.name}\n$sw")
            }
            prev?.uncaughtException(t, e)
        }
    }

    @Synchronized
    fun add(msg: String) {
        Log.i("TapRead", msg)
        lines.addLast("${fmt.format(Date())} $msg")
        while (lines.size > MAX) lines.removeFirst()
        text.value = lines.joinToString("\n")
    }

    fun e(msg: String, t: Throwable?) = add("$msg: ${t?.javaClass?.simpleName}: ${t?.message}")
}
