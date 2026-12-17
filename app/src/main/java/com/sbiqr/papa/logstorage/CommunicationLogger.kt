/**
 * SBI QR
 * Folder: logstorage
 * File: CommunicationLogger.kt
 * Version: v1.00-20
 *
 * サーバー通信の送受信・認証・ACK結果を LogStorage の COMMUNICATION カテゴリおよびデバッグログへ記録する。
 * 画面への直接表示は行わず、パスワードや認証トークンなどの秘密情報は記録しない。
 */
package com.sbiqr.papa.logstorage

import android.content.Context
import com.sbiqr.papa.model.LogEntry
import com.sbiqr.papa.storage.LogStorage
import com.sbiqr.papa.util.LogUtil

object CommunicationLogger {

    fun logInfo(context: Context, message: String) {
        val safeMessage = sanitize(message)
        LogStorage.append(
            context.applicationContext,
            LogEntry(
                timestamp = System.currentTimeMillis(),
                level = "INFO",
                category = LogStorage.CATEGORY_COMMUNICATION,
                message = safeMessage
            )
        )
        LogUtil.debugInfo(context, safeMessage)
    }

    fun logError(context: Context, message: String) {
        val safeMessage = sanitize(message)
        LogStorage.append(
            context.applicationContext,
            LogEntry(
                timestamp = System.currentTimeMillis(),
                level = "ERROR",
                category = LogStorage.CATEGORY_COMMUNICATION,
                message = safeMessage
            )
        )
        LogUtil.debugError(context, safeMessage)
    }

    private fun sanitize(message: String): String {
        return message
            .replace(
                Regex("""(?i)(password|token|authorization|bearer)\s*[:=]\s*\S+"""),
                "$1=***"
            )
    }
}
