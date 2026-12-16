package com.sbiqr.papa.model

/**
 * SBI QR
 * Version: v1.00-04
 *
 * 通信ログ・デバッグログで共通利用するログデータ。
 */
data class LogEntry(
    val timestamp: Long,
    val level: String,
    val category: String,
    val message: String
)
