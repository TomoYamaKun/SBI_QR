/**
 * SBI QR
 * AppSettings.kt
 * Version: v1.00-10
 *
 * アプリ接続設定データの共通モデルを定義する。
 * ホスト名・ポート・認証情報を保持し、HTTPSベースURLを組み立てる。
 */
package com.sbiqr.papa.model

data class AppSettings(
    val host: String = "",
    val port: Int = 7605,
    val username: String = "",
    val password: String = ""
) {
    fun buildBaseUrl(): String {
        val trimmedHost = host.trim()
        return "https://$trimmedHost:$port"
    }
}
