/**
 * SBI QR
 * ApiClient.kt
 * Version: v1.00-13
 *
 * HTTPS通信を実行するクライアントクラス。
 * 証明書検証は無効化せず、HTTPSのみを許可する。
 */
package com.sbiqr.papa.network

import com.sbiqr.papa.model.ApiResult
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection

class ApiClient(
    private val connectTimeoutMs: Int = ApiService.DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = ApiService.DEFAULT_READ_TIMEOUT_MS
) {

    fun postJson(
        urlString: String,
        jsonBody: JSONObject,
        bearerToken: String? = null
    ): ApiResult<JSONObject> {
        if (!urlString.startsWith("https://", ignoreCase = true)) {
            return ApiResult.Error("HTTPS以外は使用できません")
        }

        var connection: HttpsURLConnection? = null
        return try {
            val url = URL(urlString)
            val rawConn = url.openConnection()
            if (rawConn !is HttpsURLConnection) {
                return ApiResult.Error("HTTPS接続を確立できません")
            }
            connection = rawConn
            connection.requestMethod = "POST"
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            }

            OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(jsonBody.toString())
                writer.flush()
            }

            val code = connection.responseCode
            val bodyText = readStream(connection, code)
            if (code in 200..299) {
                val parsed = if (bodyText.isBlank()) JSONObject() else JSONObject(bodyText)
                ApiResult.Success(parsed)
            } else {
                ApiResult.Error("HTTPエラー: $code", code)
            }
        } catch (e: Exception) {
            ApiResult.Error("通信エラー: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    fun getJson(
        urlString: String,
        bearerToken: String? = null,
        customReadTimeoutMs: Int? = null
    ): ApiResult<JSONObject> {
        if (!urlString.startsWith("https://", ignoreCase = true)) {
            return ApiResult.Error("HTTPS以外は使用できません")
        }

        var connection: HttpsURLConnection? = null
        return try {
            val url = URL(urlString)
            val rawConn = url.openConnection()
            if (rawConn !is HttpsURLConnection) {
                return ApiResult.Error("HTTPS接続を確立できません")
            }
            connection = rawConn
            connection.requestMethod = "GET"
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = customReadTimeoutMs ?: readTimeoutMs
            connection.setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            }

            val code = connection.responseCode
            val bodyText = readStream(connection, code)
            if (code in 200..299) {
                val parsed = if (bodyText.isBlank()) JSONObject() else JSONObject(bodyText)
                ApiResult.Success(parsed)
            } else {
                ApiResult.Error("HTTPエラー: $code", code)
            }
        } catch (e: Exception) {
            ApiResult.Error("通信エラー: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    private fun readStream(connection: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        if (stream == null) return ""
        BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
            val sb = StringBuilder()
            var line: String? = reader.readLine()
            while (line != null) {
                sb.append(line)
                line = reader.readLine()
            }
            return sb.toString()
        }
    }
}
