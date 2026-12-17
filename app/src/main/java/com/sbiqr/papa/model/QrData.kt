/**
 * SBI QR
 * QrData.kt
 * Version: v1.00-10
 *
 * 受信したQR画像データの共通モデルを定義する。
 * QR識別子・受信時刻・画像データ・保存先・処理済み状態を保持する。
 */
package com.sbiqr.papa.model

data class QrData(
    val qrId: String,
    val receivedAt: Long,
    val imageBytes: ByteArray,
    val imageFilePath: String,
    val processed: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as QrData

        if (qrId != other.qrId) return false
        if (receivedAt != other.receivedAt) return false
        if (!imageBytes.contentEquals(other.imageBytes)) return false
        if (imageFilePath != other.imageFilePath) return false
        if (processed != other.processed) return false

        return true
    }

    override fun hashCode(): Int {
        var result = qrId.hashCode()
        result = 31 * result + receivedAt.hashCode()
        result = 31 * result + imageBytes.contentHashCode()
        result = 31 * result + imageFilePath.hashCode()
        result = 31 * result + processed.hashCode()
        return result
    }
}
