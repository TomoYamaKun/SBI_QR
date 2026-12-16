package com.sbiqr.papa.util

import android.content.Context
import com.sbiqr.papa.model.LogEntry
import com.sbiqr.papa.storage.LogStorage

/**
 * SBI QR
 * Version: v1.00-04
 *
 * アプリ内の各機能から利用するログ記録窓口。
 * 秘密情報を引数に渡さないこと。パスワード・トークンは記録禁止。
 */
object LogUtil {

    fun communication(context: Context, level: String, message: String) {
        write(context, LogStorage.CATEGORY_COMMUNICATION, level, message)
    }

    fun debug(context: Context, level: String, message: String) {
        write(context, LogStorage.CATEGORY_DEBUG, level, message)
    }

    fun communicationInfo(context: Context, message: String) =
        communication(context, "INFO", message)

    fun communicationWarning(context: Context, message: String) =
        communication(context, "WARN", message)

    fun communicationError(context: Context, message: String) =
        communication(context, "ERROR", message)

    fun debugInfo(context: Context, message: String) =
        debug(context, "INFO", message)

    fun debugWarning(context: Context, message: String) =
        debug(context, "WARN", message)

    fun debugError(context: Context, message: String) =
        debug(context, "ERROR", message)

    private fun write(context: Context, category: String, level: String, message: String) {
        LogStorage.append(
            context.applicationContext,
            LogEntry(
                timestamp = System.currentTimeMillis(),
                level = level,
                category = category,
                message = message
            )
        )
    }
}
