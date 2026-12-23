package com.reyt.vrboxcamera

import android.content.Context
import android.os.Build
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object StreamDiagnostics {
    private const val PREFS = "stream_diagnostics"
    @Synchronized fun log(context: Context, message: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val old = prefs.getString("log", "") ?: ""
        prefs.edit().putString("log", (old + "\n" + time + " " + message).takeLast(24000)).commit()
    }
    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        log(context, "Android " + Build.VERSION.RELEASE + " API " + Build.VERSION.SDK_INT)
    }
    fun report(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log", "")?.takeIf { it.isNotBlank() } ?: "Журнал пока пуст"
    fun error(context: Context, t: Throwable) {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        log(context, sw.toString())
    }
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try { log(context, "CRASH " + thread.name); error(context, error) } catch (_: Throwable) {}
            previous?.uncaughtException(thread, error)
        }
    }
}
