package com.sbiqr.papa

import retrofit2.http.*

/**
 * サーバーAPIとの通信を定義するインターフェース (Retrofitで使用)
 * 認証とセッション管理のためのエンドポイントを定義する。
 */
interface QrApiService {
    
    /**
     * ログインエンドポイント。認証情報を受け取り、トークンを返す。
     * @return 認証トークン文字列 (成功時) または null (失敗時)
     */
    @POST("api/login")
    suspend fun login(
        @Query("username") username: String, 
        @Query("password") password: String
    ): String? // トークン文字列を直接返す

    /**
     * 新しいQRコードのメタデータ一覧を取得する。
     * トークンをヘッダーで渡すことで、セッション認証を行う。
     */
    @GET("api/qr/new_files")
    suspend fun getNewQrFiles(
        @Query("username") username: String, 
        @Query("password") password: String, 
        @Header("Authorization") authToken: String
    ): List<QrFileMetadata>

    /**
     * 特定のQRコードの画像データを取得する。
     * トークンをヘッダーで渡すことで、セッション認証を行う。
     */
    @GET("api/qr/file/{filename}")
    suspend fun getQrFile(
        @Path("filename") filename: String, 
        @Query("username") username: String, 
        @Query("password") password: String, 
        @Header("Authorization") authToken: String
    ): QrFileResponse

    /**
     * 特定のQRコードファイルを削除する。
     * トークンをヘッダーで渡すことで、セッション認証を行う。
     */
    @DELETE("api/qr/file/{filename}")
    suspend fun deleteQrFile(
        @Path("filename") filename: String, 
        @Query("username") username: String, 
        @Query("password") password: String, 
        @Header("Authorization") authToken: String
    )
}
