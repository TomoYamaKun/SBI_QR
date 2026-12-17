/**
 * SBI QR
 * Folder: ui/qr
 * File: QrFragment.kt
 * Version: v1.00-17
 *
 * QR画像を表示し、受信ループ制御と処理済み通知（ACK）操作を連携する画面。
 * QR画面が表示されている間のみ受信動作を行い、バックグラウンド常駐は行わない。
 * 通信イベントは CommunicationLogger、未処理QRは QrQueueManager で扱う。
 */
package com.sbiqr.papa.ui.qr

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.sbiqr.papa.MainActivity
import com.sbiqr.papa.R
import com.sbiqr.papa.logstorage.CommunicationLogger
import com.sbiqr.papa.logstorage.QrQueueManager
import com.sbiqr.papa.model.ApiResult
import com.sbiqr.papa.model.ConnectionState
import com.sbiqr.papa.model.QrData
import com.sbiqr.papa.network.ApiClient
import com.sbiqr.papa.network.AuthManager
import com.sbiqr.papa.network.ConnectionManager
import com.sbiqr.papa.receiver.QrReceiver
import com.sbiqr.papa.storage.SettingsRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class QrFragment : Fragment(R.layout.fragment_qr) {

    private lateinit var stateText: TextView
    private lateinit var qrInfoText: TextView
    private lateinit var qrImageView: ImageView
    private lateinit var processedButton: Button
    private lateinit var reconnectButton: Button
    private lateinit var settingsShortcutButton: Button

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var qrQueueManager: QrQueueManager
    private val apiClient = ApiClient()
    private val authManager = AuthManager(apiClient)
    private val connectionManager = ConnectionManager()
    private val qrReceiver = QrReceiver(apiClient, authManager)

    private val isLoopRunning = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private var workerThread: Thread? = null

    @Volatile
    private var currentQr: QrData? = null

    @Volatile
    private var isAckSending: Boolean = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val qrStorageDir = File(requireContext().filesDir, "qr_queue")
        settingsRepository = SettingsRepository(requireContext())
        qrQueueManager = QrQueueManager(qrStorageDir)

        stateText = view.findViewById(R.id.text_qr_connection_state)
        qrInfoText = view.findViewById(R.id.text_qr_info)
        qrImageView = view.findViewById(R.id.image_qr_code)
        processedButton = view.findViewById(R.id.button_qr_processed)
        reconnectButton = view.findViewById(R.id.button_qr_reconnect)
        settingsShortcutButton = view.findViewById(R.id.button_qr_open_settings)

        processedButton.setOnClickListener {
            handleProcessedClicked()
        }

        reconnectButton.setOnClickListener {
            connectionManager.clearManualDisconnect()
            connectionManager.updateState(ConnectionState.CONNECTING)
            renderState(ConnectionState.CONNECTING, "再接続を開始します")
            CommunicationLogger.logInfo(requireContext(), "手動再接続を実行")
            startReceiveLoopIfNeeded()
        }

        settingsShortcutButton.setOnClickListener {
            (activity as? MainActivity)?.switchToSettings()
        }

        renderQr(null)
        renderState(connectionManager.currentState(), "待機中")
    }

    override fun onResume() {
        super.onResume()
        stopRequested.set(false)
        connectionManager.clearManualDisconnect()
        startReceiveLoopIfNeeded()
    }

    override fun onPause() {
        stopReceiveLoop()
        super.onPause()
    }

    override fun onDestroyView() {
        stopReceiveLoop()
        super.onDestroyView()
    }

    private fun startReceiveLoopIfNeeded() {
        if (!isAdded) return
        if (isLoopRunning.get()) return

        val settings = try {
            settingsRepository.load()
        } catch (_: Exception) {
            renderState(ConnectionState.ERROR, "設定読み込みに失敗しました")
            return
        }

        if (settings.host.isBlank() || settings.username.isBlank() || settings.password.isBlank()) {
            renderState(ConnectionState.DISCONNECTED, "接続設定が未完了です（設定画面を確認してください）")
            return
        }

        isLoopRunning.set(true)
        stopRequested.set(false)

        val qrStorageDir = File(requireContext().filesDir, "qr_queue")

        workerThread = Thread {
            try {
                while (!stopRequested.get() && !Thread.currentThread().isInterrupted) {
                    if (isAckSending) {
                        sleepQuietly(300L)
                        continue
                    }

                    if (!authManager.isAuthenticated()) {
                        postState(ConnectionState.AUTHENTICATING, "認証中...")
                        when (val loginRes = authManager.login(settings)) {
                            is ApiResult.Success -> {
                                postState(ConnectionState.CONNECTED, "認証完了")
                                postCommInfo("サーバー認証成功 (${settings.buildBaseUrl()})")
                            }
                            is ApiResult.Error -> {
                                val nextState = connectionManager.recordFailure()
                                val delayMs = connectionManager.nextReconnectDelayMs()
                                postState(nextState, "認証失敗: ${loginRes.message}")
                                postCommError("サーバー認証失敗: ${loginRes.message}")
                                sleepQuietly(delayMs)
                                continue
                            }
                        }
                    }

                    if (currentQr != null) {
                        sleepQuietly(500L)
                        continue
                    }

                    postState(ConnectionState.RECEIVING, "QR受信待機中...")
                    when (val pollRes = qrReceiver.fetchNextQr(settings, qrStorageDir)) {
                        is ApiResult.Success -> {
                            connectionManager.updateState(ConnectionState.CONNECTED)
                            val received = pollRes.data
                            if (received != null) {
                                currentQr = received
                                postCommInfo("QR受信完了: id=${received.qrId}")
                                postQr(received)
                                postState(ConnectionState.CONNECTED, "QR表示中")
                            } else {
                                postState(ConnectionState.CONNECTED, "受信待ち（新規QRなし）")
                            }
                        }
                        is ApiResult.Error -> {
                            val code = pollRes.code
                            if (code == 401 || code == 403) {
                                authManager.clearToken()
                            }
                            val nextState = connectionManager.recordFailure()
                            val delayMs = connectionManager.nextReconnectDelayMs()
                            postState(nextState, pollRes.message)
                            postCommError("QR受信エラー: ${pollRes.message}")
                            sleepQuietly(delayMs)
                        }
                    }
                }
            } finally {
                isLoopRunning.set(false)
            }
        }.apply {
            name = "SbiQrReceiverThread"
            isDaemon = true
            start()
        }
    }

    private fun stopReceiveLoop() {
        stopRequested.set(true)
        workerThread?.interrupt()
        workerThread = null
        isLoopRunning.set(false)
    }

    private fun handleProcessedClicked() {
        val targetQr = currentQr ?: return
        if (isAckSending) return

        val settings = try {
            settingsRepository.load()
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "設定読み込みに失敗しました", Toast.LENGTH_SHORT).show()
            return
        }

        isAckSending = true
        processedButton.isEnabled = false
        renderState(connectionManager.currentState(), "処理済み通知（ACK）送信中...")

        Thread {
            val result = qrReceiver.notifyProcessed(settings, targetQr)
            runOnUi {
                isAckSending = false
                when (result) {
                    is ApiResult.Success -> {
                        if (result.data) {
                            qrQueueManager.deleteAfterAck(targetQr.imageFilePath, true)
                            currentQr = null
                            renderQr(null)
                            renderState(ConnectionState.CONNECTED, "処理済み通知完了（次のQRを待機中）")
                            CommunicationLogger.logInfo(requireContext(), "QR処理済みACK完了: id=${targetQr.qrId}")
                            Toast.makeText(requireContext(), "処理済み通知を送信しました", Toast.LENGTH_SHORT).show()
                        } else {
                            processedButton.isEnabled = true
                            renderState(ConnectionState.ERROR, "ACK確認に失敗しました（画像保持中）")
                            CommunicationLogger.logError(requireContext(), "QR ACK確認失敗: id=${targetQr.qrId}")
                            Toast.makeText(requireContext(), "ACK確認に失敗しました", Toast.LENGTH_SHORT).show()
                        }
                    }
                    is ApiResult.Error -> {
                        processedButton.isEnabled = true
                        renderState(ConnectionState.ERROR, "ACK送信失敗: ${result.message}")
                        CommunicationLogger.logError(requireContext(), "QR ACK送信失敗: ${result.message}")
                        Toast.makeText(requireContext(), "ACK送信に失敗しました: ${result.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }.apply {
            name = "SbiQrAckThread"
            isDaemon = true
            start()
        }
    }

    private fun renderQr(qr: QrData?) {
        if (!isAdded) return
        if (qr == null) {
            qrImageView.setImageDrawable(null)
            qrInfoText.text = "現在表示中のQRはありません"
            processedButton.isEnabled = false
            return
        }

        val bitmap = BitmapFactory.decodeByteArray(qr.imageBytes, 0, qr.imageBytes.size)
        if (bitmap != null) {
            qrImageView.setImageBitmap(bitmap)
        } else {
            val file = File(qr.imageFilePath)
            if (file.exists()) {
                qrImageView.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
            } else {
                qrImageView.setImageDrawable(null)
            }
        }

        val sdf = SimpleDateFormat("HH:mm:ss", Locale.JAPAN)
        val timeText = sdf.format(Date(qr.receivedAt))
        qrInfoText.text = "QR ID: ${qr.qrId} / 受信時刻: $timeText"
        processedButton.isEnabled = !isAckSending
    }

    private fun renderState(state: ConnectionState, detail: String) {
        if (!isAdded) return
        val label = when (state) {
            ConnectionState.DISCONNECTED -> "未接続"
            ConnectionState.CONNECTING -> "接続中"
            ConnectionState.AUTHENTICATING -> "認証中"
            ConnectionState.CONNECTED -> "接続済み"
            ConnectionState.RECEIVING -> "受信中"
            ConnectionState.RECONNECTING -> "再接続中"
            ConnectionState.ERROR -> "エラー"
        }
        stateText.text = "状態: $label — $detail"
    }

    private fun postState(state: ConnectionState, detail: String) {
        runOnUi { renderState(state, detail) }
    }

    private fun postQr(qr: QrData?) {
        runOnUi { renderQr(qr) }
    }

    private fun postCommInfo(message: String) {
        runOnUi {
            if (isAdded) {
                CommunicationLogger.logInfo(requireContext(), message)
            }
        }
    }

    private fun postCommError(message: String) {
        runOnUi {
            if (isAdded) {
                CommunicationLogger.logError(requireContext(), message)
            }
        }
    }

    private fun runOnUi(block: () -> Unit) {
        val act = activity ?: return
        if (act.isFinishing || act.isDestroyed) return
        act.runOnUiThread {
            if (isAdded && view != null) {
                block()
            }
        }
    }

    private fun sleepQuietly(millis: Long) {
        try {
            Thread.sleep(millis)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
