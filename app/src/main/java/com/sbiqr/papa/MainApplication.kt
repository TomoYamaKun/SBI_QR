package com.sbiqr.papa

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * SBI QR
 * Version: v1.00-06
 *
 * アプリ全体の初期化を行うApplicationクラス。
 * 設定管理と認証状態のシングルトンとして機能する。
 */
class MainApplication : Application() {

    companion object {
        lateinit var sharedPreferences: SharedPreferences
        // 設定情報を保持するデータクラス
        data class ServerConfig(
            var baseUrl: String = "http://127.0.0.1:5000",
            var username: String = "",
            var passwordHash: String = "", // パスワードはハッシュ値で保存
            var authToken: String = "", // 認証トークン
            var tokenExpiryTime: Long = 0L, // 新規追加: トークンの有効期限 (UNIXタイムスタンプ)
            var isConfigured: Boolean = false
        )
        var config: ServerConfig = ServerConfig()
    }

    override fun onCreate() {
        super.onCreate()

        // クラッシュ記録機能を登録
        CrashHandler.install(this)

        // 設定の初期化
        sharedPreferences = getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        
        // 設定をロード
        loadConfig()
    }

    /**
     * SharedPreferencesから設定をロードする
     */
    fun loadConfig() {
        val prefs = sharedPreferences
        
        // 既存の設定があればロード
        val savedBaseUrl = prefs.getString("server_base_url", null)
        val savedUsername = prefs.getString("server_username", null)
        val savedPasswordHash = prefs.getString("server_password_hash", null)
        val savedAuthToken = prefs.getString("server_auth_token", null)
        val savedTokenExpiryTime = prefs.getLong("server_token_expiry_time", 0L) // 新規追加
        val isConfigured = prefs.getBoolean("is_configured", false)

        if (savedBaseUrl != null) {
            config.baseUrl = savedBaseUrl
            config.username = savedUsername ?: ""
            config.passwordHash = savedPasswordHash ?: ""
            config.authToken = savedAuthToken ?: ""
            config.tokenExpiryTime = savedTokenExpiryTime // 新規追加
            config.isConfigured = isConfigured
        }
    }

    /**
     * 新しい設定を保存する
     */
    fun saveConfig(baseUrl: String, username: String, passwordHash: String, authToken: String, tokenExpiryTime: Long) {
        val prefs = sharedPreferences
        prefs.edit().apply {
            putString("server_base_url", baseUrl)
            putString("server_username", username)
            putString("server_password_hash", passwordHash)
            putString("server_auth_token", authToken)
            putString("server_token_expiry_time", tokenExpiryTime.toString()) // 新規追加
            putBoolean("is_configured", true)
            apply()
        }
        // メモリ上の設定も更新
        config.baseUrl = baseUrl
        config.username = username
        config.passwordHash = passwordHash
        config.authToken = authToken
        config.tokenExpiryTime = tokenExpiryTime // 新規追加
        config.isConfigured = true
    }
}
