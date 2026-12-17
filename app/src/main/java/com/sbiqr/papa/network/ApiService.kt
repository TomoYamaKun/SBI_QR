/**
 * SBI QR
 * ApiService.kt
 * Version: v1.00-13
 *
 * サーバー通信APIのエンドポイント仕様・リクエスト/レスポンス定義を集約する。
 * 画面側でURLやJSONを直接組み立てないための共通定義。
 */
package com.sbiqr.papa.network

import com.sbiqr.papa.model.AppSettings

object ApiService {
    const val PATH_LOGIN = "/api/login"
    const val PATH_LOGOUT = "/api/logout"
    const val PATH_QR_NEXT = "/api/qr/next"
    const val PATH_QR_PROCESSED_PREFIX = "/api/qr/"
    const val PATH_QR_PROCESSED_SUFFIX = "/processed"
    const val PATH_STATUS = "/api/status"

    const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
    const val DEFAULT_READ_TIMEOUT_MS = 35_000
    const val LONG_POLL_TIMEOUT_SEC = 25

    fun buildUrl(settings: AppSettings, path: String): String {
        val baseUrl = settings.buildBaseUrl().trimEnd('/')
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        return "$baseUrl$normalizedPath"
    }

    fun buildQrProcessedUrl(settings: AppSettings, qrId: String): String {
        return buildUrl(settings, "$PATH_QR_PROCESSED_PREFIX$qrId$PATH_QR_PROCESSED_SUFFIX")
    }
}
