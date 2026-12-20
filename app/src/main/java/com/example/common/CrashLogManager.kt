package com.example.common

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CrashLogManager(private val context: Context) {

    private val crashDir: File
        get() = File(context.filesDir, "crash").apply { mkdirs() }

    fun installUncaughtHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { recordCrash(thread.name, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun recordCrash(threadName: String, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(crashDir, "crash_$timestamp.txt")
        val rawTrace = throwable.stackTraceToString()
        val sanitized = redactSensitiveData(
            "Time: ${Date()}\nThread: $threadName\n\n$rawTrace"
        )
        file.writeText(sanitized)
        trimOldLogs()
    }

    private fun trimOldLogs() {
        val files = crashDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (files.size > MAX_LOGS) {
            files.drop(MAX_LOGS).forEach { it.delete() }
        }
    }

    fun listLogs(): List<File> {
        return crashDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun buildExportPayload(): String {
        val files = listLogs()
        if (files.isEmpty()) return ""
        return files.joinToString("\n\n==============================\n\n") { file ->
            "=== ${file.name} ===\n" + redactSensitiveData(file.readText())
        }
    }

    companion object {
        private const val MAX_LOGS = 10

        fun redactSensitiveData(input: String): String {
            var output = input
            // Redact bearer tokens, api keys, basic auth credentials, and URL query strings
            output = output.replace(Regex("Bearer\\s+[A-Za-z0-9._-]+", RegexOption.IGNORE_CASE), "Bearer [REDACTED]")
            output = output.replace(Regex("(sk-|api[_-]?key[=:]\\s*)[A-Za-z0-9._-]+", RegexOption.IGNORE_CASE), "$1[REDACTED]")
            output = output.replace(Regex("(https?://)([^/@\\s]+)@", RegexOption.IGNORE_CASE), "$1[USER:PASS]@")
            output = output.replace(Regex("(https?://[^?\\s]+)\\?[^\\s]+"), "$1?[REDACTED_QUERY]")
            return output
        }
    }
}
