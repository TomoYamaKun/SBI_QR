/**
 * SBI QR
 * AuthManager.kt
 * Version: v1.00-13
 *
 * サーバー認証（ログイン・ログアウト・トークン保持）を管理する。
 * パスワードや認証トークンはログ出力しない。
 */
package com.sbiqr.papa.network

import com.sbiqr.papa.model.ApiResult
import com.sbiqr.papa.model.AppSettings
import org.json.JSONObject

class AuthManager(
    private val apiClient: ApiClient = ApiClient()
) {
    @Volatile
    private var authToken: String? = null

    fun currentToken(): String? = authToken

    fun isAuthenticated(): Boolean = !authToken.isNullOrBlank()

    fun clearToken() {
        authToken = null
    }

    fun login(settings: AppSettings): ApiResult<String> {
        if (settings.host.isBlank() || settings.username.isBlank() || settings.password.isBlank()) {
            return ApiResult.Error("接続先または認証情報が未入力です")
        }

        val payload = JSONObject().apply {
            put("username", settings.username)
            put("password", settings.password)
        }

        val url = ApiService.buildUrl(settings, ApiService.PATH_LOGIN)
        return when (val res = apiClient.postJson(url, payload)) {
            is ApiResult.Success -> {
                val success = res.data.optBoolean("success", true)
                val token = res.data.optString("token", "")
                if (!success || token.isBlank()) {
                    authToken = null
                    ApiResult.Error("認証トークンを取得できませんでした")
                } else {
                    authToken = token
                    ApiResult.Success(token)
                }
            }
            is ApiResult.Error -> {
                authToken = null
                ApiResult.Error(res.message, res.code)
            }
        }
    }

    fun logout(settings: AppSettings): ApiResult<Unit> {
        val token = authToken
        clearToken()
        if (token.isNullOrBlank() || settings.host.isBlank()) {
            return ApiResult.Success(Unit)
        }
        val url = ApiService.buildUrl(settings, ApiService.PATH_LOGOUT)
        return when (val res = apiClient.postJson(url, JSONObject(), token)) {
            is ApiResult.Success -> ApiResult.Success(Unit)
            is ApiResult.Error -> ApiResult.Error(res.message, res.code)
        }
    }
}
