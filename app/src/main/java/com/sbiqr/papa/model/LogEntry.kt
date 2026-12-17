/**
 * SBI QR
 * LogEntry.kt
 * Version: v1.00-12
 *
 * 通信ログおよびデバッグログの共通レコードモデルを定義する。
 * 発生日時・ログレベル・カテゴリ・メッセージを保持する。
 */
package com.sbiqr.papa.model

data class LogEntry(
    val timestamp: Long,
    val level: String,
    val category: String,
    val message: String
)
