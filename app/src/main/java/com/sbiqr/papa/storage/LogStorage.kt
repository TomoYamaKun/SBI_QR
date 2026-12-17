package com.sbiqr.papa.storage

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.sbiqr.papa.model.LogEntry
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * SBI QR
 * Version: v1.00-04
 *
 * 通信ログとデバッグログを別ファイルで管理する。
 * ファイル操作は専用Executorで実行し、UIスレッドをブロックしない。
 * 保存期間はAsia/Tokyo基準の当日分のみ。
 */
object LogStorage {

    const val CATEGORY_COMMUNICATION = "COMMUNICATION"
    const val CATEGORY_DEBUG = "DEBUG"

    private const val FILE_PREFIX_COMMUNICATION = "communication_"
    private const val FILE_PREFIX_DEBUG = "debug_"
    private const val FILE_SUFFIX = ".log"

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun todayKey(timestamp: Long = System.currentTimeMillis()): String {
        val format = SimpleDateFormat("yyyyMMdd", Locale.US)
        format.timeZone = TimeZone.getTimeZone("Asia/Tokyo")
        return format.format(Date(timestamp))
    }

    private fun logDirectory(context: Context): File {
        return File(context.applicationContext.filesDir, "logs")
    }

    private fun fileFor(context: Context, category: String, dateKey: String): File {
        val prefix = if (category == CATEGORY_COMMUNICATION) {
            FILE_PREFIX_COMMUNICATION
        } else {
            FILE_PREFIX_DEBUG
        }
        return File(logDirectory(context), "$prefix$dateKey$FILE_SUFFIX")
    }

    /** Enqueue one entry for disk storage. Newline and tab characters are normalized. */
    fun append(context: Context, entry: LogEntry) {
        val appContext = context.applicationContext
        ioExecutor.execute {
            try {
                cleanupOldFilesNow(appContext)
                val directory = logDirectory(appContext)
                if (!directory.exists() && !directory.mkdirs()) return@execute
                val file = fileFor(appContext, entry.category, todayKey(entry.timestamp))
                val safeMessage = entry.message
                    .replace('\r', ' ')
                    .replace('\n', ' ')
                    .replace('\t', ' ')
                val line = "${entry.timestamp}\t${entry.level}\t${entry.category}\t$safeMessage\n"
                file.appendText(line, Charsets.UTF_8)
            } catch (_: Exception) {
                // ログ保存失敗でアプリ本体の処理を停止させない。
            }
        }
    }

    /** Read today's entries. Callback is always delivered on the main thread. */
    fun readToday(context: Context, category: String, callback: (List<LogEntry>) -> Unit) {
        val appContext = context.applicationContext
        ioExecutor.execute {
            val entries = try {
                cleanupOldFilesNow(appContext)
                val file = fileFor(appContext, category, todayKey())
                if (!file.exists()) emptyList() else {
                    file.readLines(Charsets.UTF_8)
                        .asSequence()
                        .mapNotNull { parseLine(it) }
                        .toList()
                        .asReversed()
                }
            } catch (_: Exception) {
                emptyList()
            }
            mainHandler.post { callback(entries) }
        }
    }

    /** Clear only today's file for the selected category. */
    fun clearToday(context: Context, category: String, callback: (() -> Unit)? = null) {
        val appContext = context.applicationContext
        ioExecutor.execute {
            try {
                val file = fileFor(appContext, category, todayKey())
                if (file.exists()) file.delete()
            } catch (_: Exception) {
                // 画面側にクラッシュを伝播させない。
            }
            if (callback != null) mainHandler.post { callback() }
        }
    }

    /** Remove log files whose Tokyo date is not today. */
    fun cleanupOldFiles(context: Context) {
        val appContext = context.applicationContext
        ioExecutor.execute { cleanupOldFilesNow(appContext) }
    }

    private fun cleanupOldFilesNow(context: Context) {
        val directory = logDirectory(context)
        if (!directory.exists()) return
        val today = todayKey()
        directory.listFiles()?.forEach { file ->
            val name = file.name
            val isManagedLog = (name.startsWith(FILE_PREFIX_COMMUNICATION) ||
                name.startsWith(FILE_PREFIX_DEBUG)) && name.endsWith(FILE_SUFFIX)
            if (isManagedLog) {
                val datePart = name.substringAfterLast('_').removeSuffix(FILE_SUFFIX)
                if (datePart != today) file.delete()
            }
        }
    }

    private fun parseLine(line: String): LogEntry? {
        val parts = line.split('\t', limit = 4)
        if (parts.size != 4) return null
        val timestamp = parts[0].toLongOrNull() ?: return null
        return LogEntry(
            timestamp = timestamp,
            level = parts[1],
            category = parts[2],
            message = parts[3]
        )
    }
}
