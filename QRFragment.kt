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
 * Version: v1.00-10
 *
 * QR受信・表示画面。UI表示とユーザー操作の受付に特化する。
 */
class QRFragment : Fragment() {

    private lateinit var qrImageView: ImageView
    private lateinit var statusTextView: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var deleteButton: Button // 新規追加: 削除ボタン

    // 責務分離のため、Repositoryを保持する
    private lateinit var qrRepository: QrRepository

    // 状態管理
    private var lastReceivedTimestamp: Long = 0L 
    
    // C5対応: UIの状態を管理する列挙型
    enum class UiState {
        IDLE, // 待機中
        LOADING, // データ取得中 (ポーリング中)
        PROCESSING, // デコード中/削除中 (アクティブな処理中)
        ERROR // エラー発生中
    }
    private var uiState: UiState = UiState.IDLE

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
                qrRepository.deleteQrFile(lastReceivedTimestamp)
            }
        }

        // サーバー設定のロード
        val baseUrl = MainApplication.config.baseUrl
        val username = MainApplication.config.username
        val password = MainApplication.config.password
        val authToken = MainApplication.config.authToken

        if (MainApplication.config.isConfigured && authToken.isNotEmpty()) {
            // Repositoryの初期化
            qrRepository = QrRepository(baseUrl, username, password, authToken)

            // サーバー設定が完了している場合、ポーリングを開始する
            startQrPolling()
        } else {
            // 設定が未完了の場合
            updateUiState(UiState.ERROR)
            statusTextView.text = "設定が必要です。設定画面からサーバー情報を入力してください。"
            progressBar.visibility = View.GONE
            deleteButton.isEnabled = false
        }

        return view
    }

    /**
     * サーバーへのポーリングを開始する
     */
    private fun startQrPolling() {
        // ポーリング処理はRepositoryに委譲する
        qrRepository.startPolling(
            lastTimestamp = lastReceivedTimestamp,
            onNewFileReceived = { metadata ->
                // 新しいファイルが検出された場合のコールバック
                updateUiState(ProcessingState.FETCHING_METADATA)
                statusTextView.text = "新しいQRコードを検出しました: ${metadata.filename}"
                
                // 画像データを取得
                qrRepository.fetchQrImageData(metadata.filename) { imageData ->
                    if (imageData != null) {
                        // 画像取得成功
                        updateUiState(ProcessingState.DECODING)
                        statusTextView.text = "QRコードをデコード中..."
                        
                        // 画像をImageViewに表示
                        displayQrImage(imageData)
                        
                        // 処理完了後、サーバーからファイルを削除する
                        updateUiState(ProcessingState.DELETING)
                        qrRepository.deleteQrFile(metadata.filename)
                        
                        // タイムスタンプを更新 (正常に処理が完了したことを記録)
                        lastReceivedTimestamp = metadata.timestamp.toLong()
                        updateUiState(ProcessingState.IDLE)
                        statusTextView.text = "QRコードを受信し、処理を完了しました。"
                    } else {
                        // 画像取得失敗時は状態をIDLEに戻し、次のポーリングを待つ
                        updateUiState(ProcessingState.IDLE)
                        statusTextView.text = "画像の取得に失敗しました。再試行します。"
                    }
                }
            },
            onPollingError = { e: Exception -> // eを明示的に型付けしてLinterエラーを回避
                // C2対応: ネットワークエラーやその他の例外が発生した場合、状態を保持し、次のポーリングで同じファイルから再試行する
                e.printStackTrace()
                updateUiState(ProcessingState.ERROR)
                statusTextView.text = "サーバー接続エラー: ${e.localizedMessage}. 再試行します..."
            }
        )
    }

    /**
     * 取得したバイト配列をImageViewに表示する
     */
    private fun displayQrImage(imageData: ByteArray) {
        val bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.size)
        qrImageView.setImageBitmap(bitmap)
    }

    override fun onDestroy() {
        super.onDestroy()
        // コルーチンをキャンセルしてメモリリークを防ぐ
        coroutineScope.cancel()
    }
}

/**
 * 責務分離のためのRepositoryパターン
 * ネットワーク通信、状態管理、ビジネスロジックをカプセル化する。
 */
class QrRepository(
    private val baseUrl: String,
    private val username: String,
    private val password: String,
    private val authToken: String
) {
    private val coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val apiService: QrApiService = Retrofit.Builder()
        .baseUrl(baseUrl)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(QrApiService::class.java)

    /**
     * ポーリング処理を開始する。
     * @param lastTimestamp 最後に正常に処理が完了したファイルのタイムスタンプ
     * @param onNewFileReceived 新しいファイルが検出されたときに呼び出されるコールバック
     * @param onPollingError ポーリング中にエラーが発生したときに呼び出されるコールバック
     */
    fun startPolling(
        lastTimestamp: Long,
        onNewFileReceived: (QrFileMetadata) -> Unit,
        onPollingError: (Exception) -> Unit
    ) {
        coroutineScope.launch {
            while (isActive) {
                try {
                    // 1. 未受信ファイルがあるかチェック
                    val newFiles = apiService.getNewQrFiles(username, password, authToken, lastTimestamp)

                    if (newFiles.isNotEmpty()) {
                        // 新しいファイルが見つかった場合、最初のファイルをコールバックで通知
                        val firstFile = newFiles.first()
                        onNewFileReceived(firstFile)
                    } else {
                        // ファイルがない場合は何もしない
                    }
                } catch (e: Exception) {
                    // ネットワークエラーやその他の例外が発生した場合、コールバックで通知
                    onPollingError(e)
                }
                // 5秒待機してから次のポーリングを実行
                kotlinx.coroutines.delay(5000) 
            }
        }
    }

    /**
     * 特定のQRコードの画像データを取得する
     */
    suspend fun fetchQrImageData(filename: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            // 認証情報を含めてAPIを呼び出す
            val response = apiService.getQrFile(filename, username, password, authToken)
            
            if (response.success && response.image_bytes != null) {
                // バイナリデータとして直接返す
                return@withContext response.image_bytes
            } else {
                return@withContext null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext null
        }
    }

    /**
     * サーバーからファイルを削除する
     */
    suspend fun deleteQrFile(filename: String) = withContext(Dispatchers.IO) {
        try {
            // 認証情報を含めてAPIを呼び出す
            apiService.deleteQrFile(filename, username, password, authToken)
        } catch (e: Exception) {
            e.printStackTrace()
        }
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
 * QRコード画像データレスポンスのデータクラス (C3対応: バイナリデータを受け取る)
 */
data class QrFileResponse(
    val success: Boolean,
    val filename: String,
    val image_bytes: ByteArray?, // Base64ではなくByteArrayとして受信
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
