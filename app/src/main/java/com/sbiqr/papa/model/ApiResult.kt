/**
 * SBI QR
 * ApiResult.kt
 * Version: v1.00-10
 *
 * 通信および処理結果の共通シールドクラスを定義する。
 * 成功時のデータと、失敗時のエラーメッセージおよびコードを表現する。
 */
package com.sbiqr.papa.model

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(
        val message: String,
        val code: Int? = null
    ) : ApiResult<Nothing>()
}
