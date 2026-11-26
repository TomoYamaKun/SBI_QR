package com.sbiqr.papa

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.sbiqr.papa.MainApplication.config

/**
 * SBI QR
 * Version: v1.00-02
 *
 * サーバー接続設定画面。
 */
class SettingsFragment : Fragment() {

    private lateinit var baseUrlInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var saveButton: Button

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // R.layout.fragment_settings が存在することを前提とします
        val view = inflater.inflate(R.layout.fragment_settings, container, false)

        // UI要素の初期化 (レイアウトファイルにこれらのIDが存在すると仮定)
        baseUrlInput = view.findViewById(R.id.edit_server_url)
        usernameInput = view.findViewById(R.id.edit_username)
        passwordInput = view.findViewById(R.id.edit_password)
        saveButton = view.findViewById(R.id.button_save_settings)

        // 現在の設定をロードして表示
        loadCurrentSettings()

        // 保存ボタンのリスナーを設定
        saveButton.setOnClickListener {
            saveSettings()
        }

        return view
    }

    private fun loadCurrentSettings() {
        // MainApplicationのシングルトンから現在の設定を読み込む
        baseUrlInput.setText(config.baseUrl)
        usernameInput.setText(config.username)
        // パスワードはセキュリティのため表示しないが、設定値は保持する
        passwordInput.setText(config.password) 
    }

    private fun saveSettings() {
        val baseUrl = baseUrlInput.text.toString().trim()
        val username = usernameInput.text.toString().trim()
        val password = passwordInput.text.toString().trim()

        if (baseUrl.isEmpty() || username.isEmpty() || password.isEmpty()) {
            Toast.makeText(context, "全ての項目を入力してください。", Toast.LENGTH_SHORT).show()
            return
        }

        // 設定を保存し、アプリケーション全体の設定を更新
        MainApplication.config.saveConfig(baseUrl, username, password)

        Toast.makeText(context, "設定を保存しました。", Toast.LENGTH_SHORT).show()
        // 設定変更後、MainActivityやQRFragmentが再初期化される必要があるため、
        // 必要に応じてActivityの再起動を促す処理をここに追加することが考えられます。
    }
}
