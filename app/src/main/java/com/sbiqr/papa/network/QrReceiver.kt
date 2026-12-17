/**
 * SBI QR
 * QrReceiver.kt
 * Version: v1.00-13
 *
 * QR取得（ロングポーリング）と処理済み通知（ACK確認後に削除許可）を担当する受信部。
 * 画面処理やバックグラウンド常駐は行わない。
 */
package com.sbiqr.papa.receiver

import android.util.Base64
import com.sbiqr.papa.model.ApiResult
import com.sbiqr.papa.model.AppSettings
import com.sbiqr.papa.model.QrData
import com.sbiqr.papa.network.ApiClient
import com.sbiqr.papa.network.ApiService
import com.sbiqr.papa.network.AuthManager
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class QrReceiver(
    private val apiClient: ApiClient = ApiClient(),
    private val authManager: AuthManager = AuthManager(apiClient)
) {

    fun fetchNextQr(
        settings: AppSettings,
        storageDir: File,
        timeoutSec: Int = ApiService.LONG_POLL_TIMEOUT_SEC
    ): ApiResult<QrData?> {
        val token = authManager.currentToken()
        if (token.isNullOrBlank()) {
            return ApiResult.Error("未認証のためQRを取得できません")
        }

        val url = "${ApiService.buildUrl(settings, ApiService.PATH_QR_NEXT)}?timeout=$timeoutSec"
        val readTimeout = (timeoutSec + 10) * 1_000

        return when (val res = apiClient.getJson(url, token, readTimeout)) {
            is ApiResult.Success -> {
                val json = res.data
                val hasQr = json.optBoolean("has_qr", json.has("qr_id") && !json.optString("qr_id").isNullOrBlank())
                if (!hasQr) {
                    return ApiResult.Success(null)
                }

                val qrId = json.optString("qr_id", "").trim()
                val base64Image = json.optString("image_base64", "")
                if (qrId.isEmpty() || base64Image.isEmpty()) {
                    return ApiResult.Error("QR応答データが不正です")
                }

                val imageBytes = try {
                    Base64.decode(base64Image, Base64.DEFAULT)
                } catch (e: IllegalArgumentException) {
                    return ApiResult.Error("QR画像のデコードに失敗しました")
                }

                if (!storageDir.exists()) {
                    storageDir.mkdirs()
                }

                val tempFile = File(storageDir, "qr_${qrId}.tmp")
                val finalFile = File(storageDir, "qr_${qrId}.png")

                try {
                    FileOutputStream(tempFile).use { fos ->
                        fos.write(imageBytes)
                        fos.flush()
                        fos.fd.sync()
                    }
                    if (finalFile.exists()) {
                        finalFile.delete()
                    }
                    if (!tempFile.renameTo(finalFile)) {
                        tempFile.copyTo(finalFile, overwrite = true)
                        tempFile.delete()
                    }
                } catch (e: Exception) {
                    tempFile.delete()
                    return ApiResult.Error("QR画像保存に失敗しました: ${e.message ?: e.javaClass.simpleName}")
                }

                val receivedAt = System.currentTimeMillis()
                ApiResult.Success(
                    QrData(
                        qrId = qrId,
                        receivedAt = receivedAt,
                        imageBytes = imageBytes,
                        imageFilePath = finalFile.absolutePath,
                        processed = false
                    )
                )
            }
            is ApiResult.Error -> ApiResult.Error(res.message, res.code)
        }
    }

    fun notifyProcessed(settings: AppSettings, qr: QrData): ApiResult<Boolean> {
        val token = authManager.currentToken()
        if (token.isNullOrBlank()) {
            return ApiResult.Error("未認証のため処理済み通知を送信できません")
        }

        val url = ApiService.buildQrProcessedUrl(settings, qr.qrId)
        val body = JSONObject().apply {
            put("qr_id", qr.qrId)
        }

        return when (val res = apiClient.postJson(url, body, token)) {
            is ApiResult.Success -> {
                val acked = res.data.optBoolean("success", true) && res.data.optBoolean("processed", true)
                if (acked) {
                    val file = File(qr.imageFilePath)
                    if (file.exists()) {
                        file.delete()
                    }
                    ApiResult.Success(true)
                } else {
                    ApiResult.Error("ACKが正常確認できませんでした")
                }
            }
            is ApiResult.Error -> ApiResult.Error(res.message, res.code)
        }
    }
}
