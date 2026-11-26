package com.sbiqr.papa

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import kotlinx.coroutines.*
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * SBI QR
 * Version: v1.00-02
 *
 * QR受信・表示画面。サーバーと通信し、QRコードデータを取得する。
 */
class QRFragment : Fragment() {

    private lateinit var qrImageView: ImageView
    private lateinit var statusTextView: TextView
    private lateinit var progressBar: ProgressBar

    // ネットワーク通信用のスコープ
    private val coroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        // R.layout.fragment_qr が存在することを前提とします
        val view = inflater.inflate(R.layout.fragment_qr, container, false)

        // UI要素の初期化 (レイアウトファイルにこれらのIDが存在すると仮定)
        qrImageView = view.findViewById(R.id.image_qr)
        statusTextView = view.findViewById(R.id.text_status)
        progressBar = view.findViewById(R.id.progress_bar)

        // サーバー設定のロード
        val baseUrl = MainApplication.config.baseUrl
        val username = MainApplication.config.username
        val password = MainApplication.config.password

        if (MainApplication.config.isConfigured) {
            // サーバー設定が完了している場合、ポーリングを開始する
            startQrPolling(baseUrl, username, password)
        } else {
            // 設定が未完了の場合
            statusTextView.text = "設定が必要です。設定画面からサーバー情報を入力してください。"
            progressBar.visibility = View.GONE
        }

        return view
    }

    /**
     * サーバーへのポーリングを開始する
     */
    private fun startQrPolling(baseUrl: String, username: String, password: String) {
        statusTextView.text = "サーバーに接続中..."
        progressBar.visibility = View.VISIBLE

        // 5秒ごとにポーリングを実行する
        coroutineScope.launch {
            while (isActive) {
                try {
                    // 1. 新しいファイルがあるかチェック
                    val newFiles = fetchNewQrFiles(baseUrl, username, password)

                    if (newFiles.isNotEmpty()) {
                        // 新しいファイルが見つかった場合、最初のファイルを処理する
                        val firstFile = newFiles.first()
                        statusTextView.text = "新しいQRコードを検出しました: ${firstFile.filename}"
                        
                        // 2. 画像データを取得
                        val imageData = fetchQrImageData(baseUrl, firstFile.filename, username, password)

                        if (imageData != null) {
                            // 3. 画像をImageViewに表示
                            displayQrImage(imageData)
                            
                            // 4. 処理完了後、サーバーからファイルを削除する
                            deleteQrFile(baseUrl, firstFile.filename, username, password)
                            statusTextView.text = "QRコードを受信し、処理を完了しました。"
                        } else {
                            statusTextView.text = "画像の取得に失敗しました。"
                        }
                    } else {
                        statusTextView.text = "QRコードの更新はありません。"
                    }
                } catch (e: Exception) {
                    statusTextView.text = "サーバー接続エラー: ${e.localizedMessage}"
                    e.printStackTrace()
                } finally {
                    // 5초待機してから次のポーリングを実行
                    delay(5000) 
                }
            }
        }
    }

    /**
     * サーバーに新しいQRコードのメタデータ一覧を問い合わせる
     */
    private suspend fun fetchNewQrFiles(baseUrl: String, username: String, password: String): List<QrFileMetadata> = withContext(Dispatchers.IO) {
        // 実際には認証ヘッダーを付与する必要がありますが、ここでは簡略化します
        val url = "$baseUrl/api/qr/new_files"
        
        // ネットワークリクエストのシミュレーション
        // 実際の開発では Retrofit を使用します
        try {
            // 実際のネットワーク呼び出しをここに記述
            // val response = apiService.getNewQrFiles(url, username, password)
            
            // --- シミュレーション ---
            delay(500) // ネットワーク遅延をシミュレート
            // サーバーが新しいファイルを提供していると仮定
            if (System.currentTimeMillis() % 10 == 0L) {
                 return@withContext listOf(
                    QrFileMetadata("test_qr_${System.currentTimeMillis()}.png", "2024-01-01", 1024, "/path/to/file.png")
                )
            }
            return@withContext emptyList()
            // --------------------
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext emptyList()
        }
    }

    /**
     * 特定のQRコードの画像データを取得する
     */
    private suspend fun fetchQrImageData(baseUrl: String, filename: String, username: String, password: String): ByteArray? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/api/qr/file/$filename"
        
        try {
            // 実際のネットワーク呼び出しをここに記述
            // val response = apiService.getQrFile(url, username, password)
            
            // --- シミュレーション ---
            delay(500) // ネットワーク遅延をシミュレート
            // Base64文字列を模擬的に返す
            val base64Image = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            return@withContext java.util.Base64.getDecoder().decode(base64Image)
            // --------------------
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext null
        }
    }

    /**
     * 取得したバイト配列をImageViewに表示する
     */
    private fun displayQrImage(imageData: ByteArray) {
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(imageData, 0, imageData.size)
        qrImageView.setImageBitmap(bitmap)
    }

    /**
     * サーバーからファイルを削除する
     */
    private suspend fun deleteQrFile(baseUrl: String, filename: String, username: String, password: String) = withContext(Dispatchers.IO) {
        val url = "$baseUrl/api/qr/file/$filename"
        
        // 実際のネットワーク呼び出しをここに記述
        // apiService.deleteQrFile(url, username, password)
        
        // --- シミュレーション ---
        delay(300)
        println("Successfully deleted file $filename from server.")
        // --------------------
    }

    override fun onDestroy() {
        super.onDestroy()
        // コルーチンをキャンセルしてメモリリークを防ぐ
        coroutineScope.cancel()
    }
}

/**
 * QRコードのメタデータを保持するためのデータクラス
 */
data class QrFileMetadata(
    val filename: String,
    val date: String,
    val size: Int,
    val path: String
)
