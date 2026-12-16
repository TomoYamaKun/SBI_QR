package com.sbiqr.papa.storage

import android.content.Context
import com.sbiqr.papa.model.AppSettings

/**
 * SBI QR
 * Version: v1.00-03
 *
 * 一般設定はSharedPreferences、パスワードはSecureStorageに分けて保存する。
 */
class SettingsRepository(context: Context) {

    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val secureStorage = SecureStorage(context)

    @Synchronized
    fun load(): AppSettings {
        return AppSettings(
            host = preferences.getString(KEY_HOST, "") ?: "",
            port = preferences.getInt(KEY_PORT, DEFAULT_PORT),
            username = preferences.getString(KEY_USERNAME, "") ?: "",
            password = secureStorage.readPassword()
        )
    }

    @Synchronized
    fun save(settings: AppSettings) {
        // 先に秘密情報を暗号化保存し、その後に一般設定を保存する。
        secureStorage.savePassword(settings.password)
        val saved = preferences.edit()
            .putString(KEY_HOST, settings.host)
            .putInt(KEY_PORT, settings.port)
            .putString(KEY_USERNAME, settings.username)
            .commit()
        check(saved) { "設定の保存に失敗しました。" }
    }

    companion object {
        const val DEFAULT_PORT = 7605
        private const val PREFS_NAME = "sbi_qr_settings"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_USERNAME = "username"
    }
}
