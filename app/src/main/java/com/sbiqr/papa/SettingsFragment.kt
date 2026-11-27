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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Base64

/**
 * SBI QR
 * Version: v1.00-04
 *
 * サーバー接続設定画面。認証機能を追加。
 */
class SettingsFragment : Fragment() {

    private lateinit var baseUrlInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var authTokenInput: EditText // トークン表示用（実際には非表示推奨）
    private lateinit var saveButton: Button
    private lateinit var connectButton: Button // 新規追加: 接続ボタン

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
        authTokenInput = view.findViewById(R.id.edit_auth_token) // トークン表示用
        saveButton = view.findViewById(R.id.button_save_settings)
        connectButton = view.findViewById(R.id.button_connect) // 新規追加: 接続ボタン

        // 現在の設定をロードして表示
        loadCurrentSettings()

        // ボタンのリスナーを設定
        saveButton.setOnClickListener {
            saveSettings()
        }
        
        connectButton.setOnClickListener {
            attemptConnection()
        }

        return view
    }

    private fun loadCurrentSettings() {
        // MainApplicationのシングルトンから現在の設定を読み込む
        baseUrlInput.setText(config.baseUrl)
        usernameInput.setText(config.username)
        // パスワードはハッシュ値として表示されるが、セキュリティのためマスク表示を推奨
        passwordInput.setText(config.passwordHash) 
        authTokenInput.setText(config.authToken) 
    }

    private fun saveSettings() {
        val baseUrl = baseUrlInput.text.toString().trim()
        val username = usernameInput.text.toString().trim()
        val passwordHash = passwordInput.text.toString().trim()
        val authToken = authTokenInput.text.toString().trim()

        if (baseUrl.isEmpty() || username.isEmpty() || passwordHash.isEmpty()) {
            Toast.makeText(context, "全ての項目を入力してください。", Toast.LENGTH_SHORT).show()
            return
        }

        // 設定を保存し、アプリケーション全体の設定を更新
        MainApplication.config.saveConfig(baseUrl, username, passwordHash, authToken)

        Toast.makeText(context, "設定を保存しました。", Toast.LENGTH_SHORT).show()
    }

    /**
     * サーバーにログインを試み、認証トークンを取得する
     */
    private fun attemptConnection() {
        val baseUrl = baseUrlInput.text.toString().trim()
        val username = usernameInput.text.toString().trim()
        val password = passwordInput.text.toString().trim()

        if (baseUrl.isEmpty() || username.isEmpty() || password.isEmpty()) {
            Toast.makeText(context, "全ての項目を入力してください。", Toast.LENGTH_SHORT).show()
            return
        }

        // 非同期でログインを試みる
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // ログインAPIを呼び出す
                val token = QrApiService.login(baseUrl, username, password)

                if (token != null) {
                    // 認証成功: トークンを保存し、UIを更新
                    MainApplication.config.saveConfig(baseUrl, username, password, token)
                    
                    // UIスレッドに戻ってToastを表示
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "ログイン成功！セッション開始。", Toast.LENGTH_LONG).show()
                        authTokenInput.setText(token) // トークンを表示
                    }
                } else {
                    // 認証失敗
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "ログイン失敗: 認証情報が正しくありません。", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                // ネットワークエラーなど
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "接続エラー: サーバーに到達できません。", Toast.LENGTH_LONG).show()
                    e.printStackTrace()
                }
            }
        }
    }
}
