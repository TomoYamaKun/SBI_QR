package com.sbiqr.papa

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Button
import androidx.fragment.app.Fragment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*
import java.util.concurrent.TimeUnit

/**
 * SBI QR
 * Version: v1.00-07
 *
 * QR受信・表示画面。サーバーと通信し、QRコードデータを取得する。
 */
class QRFragment : Fragment() {

    private lateinit var qrImageView: ImageView
    private lateinit var statusTextView: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var deleteButton: Button // 新規追加: 削除ボタン

    // ネットワーク通信用のスコープ
    private val coroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // Retrofitサービスインスタンス
    private lateinit var apiService: QrApiService

    // 状態管理
    // C2対応: 最後に正常に処理が完了したファイルのタイムスタンプを保持する。
    // ネットワークエラーで中断した場合、この値が更新されないため、再試行時にこの時点から処理を再開できる。
    private var lastReceivedTimestamp: Long = 0L 
    
    // C2対応: 現在の処理状態を追跡する列挙型
    enum class ProcessingState {
        IDLE, // 待機中
        FETCHING_METADATA, // メタデータ取得中
        FETCHING_IMAGE, // 画像データ取得中
        DECODING, // 画像デコード中
        DELETING // サーバーからファイルを削除中
    }
    private var currentState: ProcessingState = ProcessingState.IDLE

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
        deleteButton = view.findViewById(R.id.button_delete_qr) // 新規追加: 削除ボタン

        // 削除ボタンのリスナーを設定
        deleteButton.setOnClickListener {
            // 削除処理を非同期で実行
            coroutineScope.launch {
                // 削除処理は、最後に正常に処理が完了したファイルに対して行う
                deleteQrFile(lastReceivedTimestamp)
            }
        }

        // サーバー設定のロード
        val baseUrl = MainApplication.config.baseUrl
        val username = MainApplication.config.username
        val password = MainApplication.config.password
        val authToken = MainApplication.config.authToken

        if (MainApplication.config.isConfigured && authToken.isNotEmpty()) {
            // Retrofitサービスの初期化
            apiService = Retrofit.Builder()
                .baseUrl(baseUrl)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(QrApiService::class.java)

            // サーバー設定が完了している場合、ポーリングを開始する
            startQrPolling(username, password, authToken)
        } else {
            // 設定が未完了の場合
            statusTextView.text = "設定が必要です。設定画面からサーバー情報を入力してください。"
            progressBar.visibility = View.GONE
            deleteButton.isEnabled = false
        }

        return view
    }

    /**
     * サーバーへのポーリングを開始する
     */
    private fun startQrPolling(username: String, password: String, authToken: String) {
        statusTextView.text = "サーバーに接続中..."
        progressBar.visibility = View.VISIBLE

        // 5秒ごとにポーリングを実行する
        coroutineScope.launch {
            while (isActive) {
                try {
                    // C2対応: 最後に正常に処理が完了したタイムスタンプから未受信ファイルをチェックする
                    val newFiles = fetchNewQrFiles(username, password, authToken, lastReceivedTimestamp)

                    if (newFiles.isNotEmpty()) {
                        // 新しいファイルが見つかった場合、最初のファイルを処理する
                        val firstFile = newFiles.first()
                        
                        // C2対応: 処理開始前に状態を更新
                        updateUiState(ProcessingState.FETCHING_METADATA)
                        statusTextView.text = "新しいQRコードを検出しました: ${firstFile.filename}"
                        
                        // 2. 画像データを取得
                        val imageData = fetchQrImageData(firstFile.filename, username, password, authToken)

                        if (imageData != null) {
                            // C2対応: 処理状態を更新
                            updateUiState(ProcessingState.DECODING)
                            statusTextView.text = "QRコードをデコード中..."
                            
                            // 3. 画像をImageViewに表示
                            displayQrImage(imageData)
                            
                            // 4. 処理完了後、サーバーからファイルを削除する
                            updateUiState(ProcessingState.DELETING)
                            deleteQrFile(firstFile.filename, username, password, authToken)
                            
                            // 5. タイムスタンプを更新 (正常に処理が完了したことを記録)
                            lastReceivedTimestamp = firstFile.timestamp.toLong()
                            updateUiState(ProcessingState.IDLE)
                            statusTextView.text = "QRコードを受信し、処理を完了しました。"
                        } else {
                            // 画像取得失敗時は状態をIDLEに戻し、次のポーリングを待つ
                            updateUiState(ProcessingState.IDLE)
                            statusTextView.text = "画像の取得に失敗しました。再試行します。"
                        }
                    } else {
                        updateUiState(ProcessingState.IDLE)
                        statusTextView.text = "QRコードの更新はありません。"
                    }
                } catch (e: Exception) {
                    // C2対応: ネットワークエラーやその他の例外が発生した場合、状態を保持し、次のポーリングで同じファイルから再試行する
                    e.printStackTrace()
                    statusTextView.text = "サーバー接続エラー: ${e.localizedMessage}. 再試行します..."
                    // currentStateはエラー状態を保持し続けるため、次のループで同じファイルから再試行される
                } finally {
                    // 5초待機してから次のポーリングを実行
                    delay(5000) 
                }
            }
        }
    }

    /**
     * サーバーに未受信QRコードのメタデータ一覧を問い合わせる
     * @param lastTimestamp 最後に正常に受信したファイルのタイムスタンプ
     */
    private suspend fun fetchNewQrFiles(username: String, password: String, authToken: String, lastTimestamp: Long): List<QrFileMetadata> = withContext(Dispatchers.IO) {
        // C2対応: ネットワークエラー時のリトライロジックを実装
        val maxRetries = 3
        var attempt = 0
        while (attempt < maxRetries) {
            try {
                // 認証情報とタイムスタンプを渡してAPIを呼び出す
                return@withContext apiService.getNewQrFiles(username, password, authToken, lastTimestamp)
            } catch (e: Exception) {
                e.printStackTrace()
                attempt++
                if (attempt < maxRetries) {
                    // 指数バックオフをシミュレート (2^attempt * 100ms)
                    val delayTime = (1 shl attempt) * 100L
                    delay(delayTime)
                } else {
                    throw e // 最大リトライ回数を超えたら例外を投げる
                }
            }
        }
        return@withContext emptyList()
    }

    /**
     * 特定のQRコードの画像データを取得する
     */
    private suspend fun fetchQrImageData(filename: String, username: String, password: String, authToken: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            // 認証情報を含めてAPIを呼び出す
            val response = apiService.getQrFile(filename, username, password, authToken)
            
            if (response.success && response.image_base64 != null) {
                // Base64文字列をバイト配列にデコード
                return@withContext java.util.Base64.getDecoder().decode(response.image_base64)
            } else {
                return@withContext null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext null
        }
    }

    /**
     * 取得したバイト配列をImageViewに表示する
     */
    private fun displayQrImage(imageData: ByteArray) {
        val bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.size)
        qrImageView.setImageBitmap(bitmap)
    }

    /**
     * サーバーからファイルを削除する
     */
    private suspend fun deleteQrFile(filename: String, username: String, password: String, authToken: String) = withContext(Dispatchers.IO) {
        try {
            // 認証情報を含めてAPIを呼び出す
            apiService.deleteQrFile(filename, username, password, authToken)
        } catch (e: Exception) {
            e.printStackTrace()
        }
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
    val timestamp: Long, // タイムスタンプを追加
    val size: Int,
    val path: String
)

/**
 * QRコード画像データレスポンスのデータクラス
 */
data class QrFileResponse(
    val success: Boolean,
    val filename: String,
    val image_base64: String?,
    val metadata: Map<String, Any>?
)

/**
 * サーバーAPIとの通信を定義するインターフェース (Retrofitで使用)
 */
interface QrApiService {
    @POST("api/login")
    suspend fun login(
        @Query("username") username: String, 
        @Query("password") password: String
    ): String? // トークン文字列を直接返す

    @GET("api/qr/new_files")
    suspend fun getNewQrFiles(
        @Query("username") username: String, 
        @Query("password") password: String, 
        @Header("Authorization") authToken: String,
        @Query("last_timestamp") lastTimestamp: Long // 最後に受信したタイムスタンプを渡す
    ): List<QrFileMetadata>

    @GET("api/qr/file/{filename}")
    suspend fun getQrFile(
        @Path("filename") filename: String, 
        @Query("username") username: String, 
        @Query("password") password: String, 
        @Header("Authorization") authToken: String
    ): QrFileResponse

    @DELETE("api/qr/file/{filename}")
    suspend fun deleteQrFile(
        @Path("filename") filename: String, 
        @Query("username") username: String, 
        @Query("password") password: String, 
        @Header("Authorization") authToken: String
    )
}
