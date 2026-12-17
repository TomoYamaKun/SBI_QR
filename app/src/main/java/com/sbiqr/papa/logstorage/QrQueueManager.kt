/**
 * SBI QR
 * Folder: logstorage
 * File: QrQueueManager.kt
 * Version: v1.00-17
 *
 * ローカルに保存された未処理QR画像ファイルを管理する。
 * サーバーからACKが確認されるまでローカルQR画像は削除しない。
 */
package com.sbiqr.papa.logstorage

import java.io.File

class QrQueueManager(
    private val storageDir: File
) {

    init {
        if (!storageDir.exists()) {
            storageDir.mkdirs()
        }
    }

    fun listPendingQrFiles(): List<File> {
        if (!storageDir.exists()) return emptyList()
        return storageDir.listFiles { file ->
            file.isFile && file.name.startsWith("qr_") && file.name.endsWith(".png")
        }?.sortedBy { it.lastModified() } ?: emptyList()
    }

    fun deleteAfterAck(filePath: String, ackConfirmed: Boolean): Boolean {
        if (!ackConfirmed) return false
        val file = File(filePath)
        if (!file.exists()) return true
        return file.delete()
    }
}
