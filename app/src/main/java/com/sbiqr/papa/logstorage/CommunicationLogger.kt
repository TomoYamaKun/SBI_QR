/**
 * SBI QR
 * Folder: logstorage
 * File: CommunicationLogger.kt
 * Version: v1.00-16
 *
 * サーバー通信の送受信・認証・ACK結果を通信ログおよびデバッグログへ記録する。
 * パスワードや認証トークンなどの秘密情報は記録しない。
 */
package com.sbiqr.papa.logstorage

import android.content.Context
import com.sbiqr.papa.util.LogUtil
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CommunicationLogger {

    private const val CATEGORY_COMM = "COMM"
    private const val COMM_LOG_FILE = "communication_log.txt"

    fun logInfo(context: Context, message: String) {
        val safeMessage = sanitize(message)
        appendFileLog(context.applicationContext, "INFO", safeMessage)
        LogUtil.debugInfo(context, "[$CATEGORY_COMM] $safeMessage")
    }

    fun logError(context: Context, message: String) {
        val safeMessage = sanitize(message)
        appendFileLog(context.applicationContext, "ERROR", safeMessage)
        LogUtil.debugError(context, "[$CATEGORY_COMM] $safeMessage")
    }

    private fun appendFileLog(context: Context, level: String, message: String) {
        try {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.JAPAN)
            val line = "${sdf.format(Date())} [$level] [$CATEGORY_COMM] $message\n"
            val file = File(context.filesDir, COMM_LOG_FILE)
            file.appendText(line, Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    private fun sanitize(message: String): String {
        return message
            .replace(
                Regex("""(?i)(password|token|authorization|bearer)\s*[:=]\s*\S+"""),
                "$1=***"
            )
    }
}
