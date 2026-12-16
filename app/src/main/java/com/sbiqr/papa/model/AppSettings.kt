package com.sbiqr.papa.model

/**
 * SBI QR
 * Version: v1.00-03
 *
 * 設定画面と受信部で共有する接続設定。
 * passwordはメモリ上でのみ扱い、永続化はSecureStorageに委譲する。
 */
data class AppSettings(
    val host: String = "",
    val port: Int = 7605,
    val username: String = "",
    val password: String = ""
) {
    /** HTTPS固定。画面側でURLを個別に組み立てないための共通値。 */
    val baseUrl: String
        get() = "https://$host:$port"
}
