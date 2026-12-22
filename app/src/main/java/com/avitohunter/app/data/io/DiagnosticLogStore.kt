package com.avitohunter.app.data.io

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.avitohunter.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Потокобезопасный кольцевой журнал диагностики парсера и мониторинга (до 400 строк).
 * Сохраняется во внутреннем файле `files/logs/avitohunter_diagnostic.txt` для удобной
 * отправки через FileProvider или копирования в буфер обмена.
 */
object DiagnosticLogStore {

    private const val MAX_ENTRIES = 400
    private const val LOG_DIR = "logs"
    private const val LOG_FILE_NAME = "avitohunter_diagnostic.txt"

    private val lock = Any()
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
    private val entries = ArrayDeque<String>(MAX_ENTRIES)

    @Volatile
    private var logFile: File? = null

    private val _logLinesFlow = MutableStateFlow<List<String>>(emptyList())
    val logLinesFlow: StateFlow<List<String>> = _logLinesFlow.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            val dir = File(context.applicationContext.filesDir, LOG_DIR)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, LOG_FILE_NAME)
            logFile = file
            if (entries.isEmpty() && file.exists()) {
                runCatching {
                    val savedLines = file.readLines(Charsets.UTF_8).takeLast(MAX_ENTRIES)
                    savedLines.forEach { entries.addLast(it) }
                    _logLinesFlow.value = entries.toList()
                }
            }
        }
    }

    fun log(tag: String, message: String) {
        val ts = Instant.now().atZone(ZoneId.systemDefault()).format(timeFormatter)
        val cleanMsg = message.replace('\n', ' ').replace('\r', ' ').trim()
        val line = "[$ts][$tag] $cleanMsg"
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(line)
            val snapshot = entries.toList()
            _logLinesFlow.value = snapshot
            persistLocked(snapshot)
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            _logLinesFlow.value = emptyList()
            runCatching { logFile?.writeText("", Charsets.UTF_8) }
        }
    }

    fun buildReportText(headerLines: List<String> = emptyList()): String {
        val snapshot = synchronized(lock) { entries.toList() }
        return buildString {
            appendLine("=== AvitoHunter Diagnostic Log ===")
            appendLine("App: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            headerLines.forEach { appendLine(it) }
            appendLine("--- Events (${snapshot.size}) ---")
            if (snapshot.isEmpty()) {
                appendLine("(лог пуст)")
            } else {
                snapshot.forEach { appendLine(it) }
            }
        }
    }

    fun writeAndGetShareUri(context: Context, headerLines: List<String> = emptyList()): Uri? {
        return runCatching {
            val dir = File(context.applicationContext.filesDir, LOG_DIR)
            if (!dir.exists()) dir.mkdirs()
            val exportFile = File(dir, "avitohunter_diagnostic_export.txt")
            exportFile.writeText(buildReportText(headerLines), Charsets.UTF_8)
            FileProvider.getUriForFile(
                context.applicationContext,
                "${context.packageName}.fileprovider",
                exportFile
            )
        }.getOrNull()
    }

    private fun persistLocked(snapshot: List<String>) {
        val file = logFile ?: return
        runCatching {
            file.writeText(snapshot.joinToString("\n"), Charsets.UTF_8)
        }
    }
}
