package com.sbiqr.papa.ui.settings

import android.os.Bundle
import android.text.InputType
import android.util.Patterns
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.sbiqr.papa.R
import com.sbiqr.papa.model.AppSettings
import com.sbiqr.papa.storage.SettingsRepository
import com.sbiqr.papa.util.LogUtil
import java.net.IDN

/**
 * SBI QR
 * Version: v1.00-04
 *
 * 接続設定の入力・検証・保存を担当する。HTTP通信は直接実行しない。
 */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var repository: SettingsRepository
    private lateinit var hostEdit: EditText
    private lateinit var portEdit: EditText
    private lateinit var usernameEdit: EditText
    private lateinit var passwordEdit: EditText
    private lateinit var showPasswordCheck: CheckBox
    private lateinit var statusText: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        repository = SettingsRepository(requireContext())
        hostEdit = view.findViewById(R.id.edit_host)
        portEdit = view.findViewById(R.id.edit_port)
        usernameEdit = view.findViewById(R.id.edit_username)
        passwordEdit = view.findViewById(R.id.edit_password)
        showPasswordCheck = view.findViewById(R.id.check_show_password)
        statusText = view.findViewById(R.id.text_settings_status)

        view.findViewById<Button>(R.id.button_save_settings).setOnClickListener {
            saveSettings()
        }
        view.findViewById<Button>(R.id.button_test_connection).setOnClickListener {
            showConnectionTestNotReady()
        }
        showPasswordCheck.setOnCheckedChangeListener { _, isChecked ->
            changePasswordVisibility(isChecked)
        }

        loadSettings()
    }

    private fun loadSettings() {
        try {
            val settings = repository.load()
            hostEdit.setText(settings.host)
            portEdit.setText(settings.port.toString())
            usernameEdit.setText(settings.username)
            passwordEdit.setText(settings.password)
            statusText.text = getString(R.string.settings_loaded)
            LogUtil.debugInfo(requireContext(), "設定読み込み成功")
        } catch (e: Exception) {
            // 例外メッセージに秘密情報が含まれる可能性があるため詳細は表示・記録しない。
            statusText.text = getString(R.string.settings_load_error)
            LogUtil.debugError(requireContext(), "設定読み込み失敗")
        }
    }

    private fun saveSettings() {
        clearInputErrors()
        val host = hostEdit.text.toString().trim()
        val portText = portEdit.text.toString().trim()
        val username = usernameEdit.text.toString().trim()
        val password = passwordEdit.text.toString()

        var valid = true
        if (!isValidHost(host)) {
            hostEdit.error = getString(R.string.error_host)
            valid = false
        }

        val port = portText.toIntOrNull()
        if (port == null || port !in 1..65535) {
            portEdit.error = getString(R.string.error_port)
            valid = false
        }

        if (username.isEmpty()) {
            usernameEdit.error = getString(R.string.error_username)
            valid = false
        }

        if (password.isEmpty()) {
            passwordEdit.error = getString(R.string.error_password)
            valid = false
        }

        if (!valid || port == null) {
            statusText.text = getString(R.string.settings_validation_error)
            return
        }

        try {
            repository.save(
                AppSettings(
                    host = host,
                    port = port,
                    username = username,
                    password = password
                )
            )
            statusText.text = getString(R.string.settings_saved)
            LogUtil.debugInfo(requireContext(), "設定保存成功")
            Toast.makeText(requireContext(), R.string.settings_saved, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            // パスワードや暗号化データを含む可能性があるため例外詳細は出力しない。
            statusText.text = getString(R.string.settings_save_error)
            LogUtil.debugError(requireContext(), "設定保存失敗")
        }
    }

    private fun isValidHost(host: String): Boolean {
        if (host.isBlank()) return false
        if (host.contains("://") || host.contains("/") || host.contains("\\") || host.contains("@")) {
            return false
        }
        if (host.any { it.isWhitespace() }) return false

        // IPv4アドレス、またはDNSホスト名を許可する。ポート番号は別欄で入力する。
        if (Patterns.IP_ADDRESS.matcher(host).matches()) return true
        return try {
            val asciiHost = IDN.toASCII(host)
            asciiHost.length <= 253 &&
                asciiHost.split('.').all { label ->
                    label.isNotEmpty() && label.length <= 63 &&
                        label.first().isLetterOrDigit() &&
                        label.last().isLetterOrDigit() &&
                        label.all { it.isLetterOrDigit() || it == '-' }
                }
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun changePasswordVisibility(show: Boolean) {
        val selection = passwordEdit.selectionStart.coerceAtLeast(0)
        passwordEdit.inputType = if (show) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        passwordEdit.setSelection(selection.coerceAtMost(passwordEdit.text.length))
    }

    private fun showConnectionTestNotReady() {
        // APIパス・認証応答・ステータス判定が未確定のため、実通信はまだ行わない。
        statusText.text = getString(R.string.connection_test_api_pending)
        Toast.makeText(requireContext(), R.string.connection_test_api_pending, Toast.LENGTH_LONG).show()
    }

    private fun clearInputErrors() {
        hostEdit.error = null
        portEdit.error = null
        usernameEdit.error = null
        passwordEdit.error = null
    }
}
