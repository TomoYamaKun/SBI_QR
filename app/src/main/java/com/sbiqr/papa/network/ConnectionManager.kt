/**
 * SBI QR
 * ConnectionManager.kt
 * Version: v1.00-13
 *
 * サーバー接続状態と自動再接続ポリシー（5回連続失敗でエラー表示・30秒間隔継続）を管理する。
 */
package com.sbiqr.papa.network

import com.sbiqr.papa.model.ConnectionState

class ConnectionManager {

    companion object {
        const val ERROR_THRESHOLD = 5
        const val RECONNECT_INTERVAL_MS = 30_000L
    }

    @Volatile
    private var state: ConnectionState = ConnectionState.DISCONNECTED

    @Volatile
    private var consecutiveFailures: Int = 0

    @Volatile
    private var manualDisconnected: Boolean = false

    fun currentState(): ConnectionState = state

    fun failureCount(): Int = consecutiveFailures

    fun isManualDisconnected(): Boolean = manualDisconnected

    fun markManualDisconnect() {
        manualDisconnected = true
        consecutiveFailures = 0
        state = ConnectionState.DISCONNECTED
    }

    fun clearManualDisconnect() {
        manualDisconnected = false
    }

    fun updateState(newState: ConnectionState) {
        state = newState
        if (newState == ConnectionState.CONNECTED || newState == ConnectionState.RECEIVING) {
            consecutiveFailures = 0
        }
    }

    fun recordFailure(): ConnectionState {
        if (manualDisconnected) {
            state = ConnectionState.DISCONNECTED
            return state
        }
        consecutiveFailures += 1
        state = if (consecutiveFailures >= ERROR_THRESHOLD) {
            ConnectionState.ERROR
        } else {
            ConnectionState.RECONNECTING
        }
        return state
    }

    fun shouldAutoReconnect(): Boolean {
        return !manualDisconnected
    }

    fun nextReconnectDelayMs(): Long {
        return if (consecutiveFailures >= ERROR_THRESHOLD) {
            RECONNECT_INTERVAL_MS
        } else {
            2_000L
        }
    }
}
