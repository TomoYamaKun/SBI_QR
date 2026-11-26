package com.sbiqr.papa

import android.app.Application
import android.content.Context
import android.content.SharedPreferences

/**
 * SBI QR
 * Version: v1.00-02
 *
 * アプリ全体の初期化を行うApplicationクラス。
 * 設定管理のシングルトンとして機能する。
 */
class MainApplication : Application() {

    companion object {
        // 設定を保持するためのシングルトンインスタンス
        lateinit var sharedPreferences: SharedPreferences
        // 設定情報を保持するデータクラス
        data class ServerConfig(
            var baseUrl: String = "http://127.0.0.1:5000",
            var username: String = "",
            var password: String = "",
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
        val savedPassword = prefs.getString("server_password", null)
        val isConfigured = prefs.getBoolean("is_configured", false)

        if (savedBaseUrl != null) {
            config.baseUrl = savedBaseUrl
            config.username = savedUsername ?: ""
            config.password = savedPassword ?: ""
            config.isConfigured = isConfigured
        }
    }

    /**
     * 新しい設定を保存する
     */
    fun saveConfig(baseUrl: String, username: String, password: String) {
        val prefs = sharedPreferences
        prefs.edit().apply {
            putString("server_base_url", baseUrl)
            putString("server_username", username)
            putString("server_password", password)
            putBoolean("is_configured", true)
            apply()
        }
        // メモリ上の設定も更新
        config.baseUrl = baseUrl
        config.username = username
        config.password = password
        config.isConfigured = true
    }
}
