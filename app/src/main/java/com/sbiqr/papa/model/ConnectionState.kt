/**
 * SBI QR
 * ConnectionState.kt
 * Version: v1.00-12
 *
 * サーバー接続状態の共通列挙型を定義する。
 * 未接続・接続中・認証中・接続済み・受信中・再接続中・エラーを管理する。
 */
package com.sbiqr.papa.model

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    AUTHENTICATING,
    CONNECTED,
    RECEIVING,
    RECONNECTING,
    ERROR
}
