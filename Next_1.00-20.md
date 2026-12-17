================================================================================
SBI QR ハンドオーバー・プロンプト（継続・再現用設計書）
基準バージョン: v1.00-20（2026-12-17 時点の実績ベース）
================================================================================

【0. 自己点検・率直な現状評価（自己否定メモ）】
・起動・画面切替・設定保存・メニュー上下配置とオフセット（例: top/bottom 40dp）・
  INTERNET権限付与後のDNS解決試行・通信ログ画面への記録までは到達した。
・一方で、以下は未検証または暫定であり、盲信すべきではない：
  1) 実在するWindows Pythonサーバーとの実通信（TLS証明書検証、ログイン応答JSON、
     ロングポーリング応答JSON、処理済みACK応答JSON）は未確認。
  2) `QrFragment` が `onResume()` ごとに `AuthManager` / `ConnectionManager` /
     `QrReceiver` をローカル保持しており、タブ切替（`onPause`/`onDestroyView`）を
     跨いだ状態保持や、未処理QRキューの起動時復元（`QrQueueManager.listPendingQrFiles()`）
     は画面表示・手動操作と十分に結合しきっていない。
  3) `LogStorage.append` 側の実装と `CommunicationLogger` の引数/カテゴリ整合は
     最新化したが、複数スレッド同時書き込み時の順序や `LogUtil` との二重記録
     （通信ログ＋デバッグログ両方に入る仕様の妥当性）は運用しながら見直す必要がある。
  4) バージョン表記がファイルや指示により `v1.00-04`〜`v1.00-20` と混在している箇所が
     あるため、継続時は「ソースを提示するたびにカウントアップ（v1.00-21, v1.00-22...）」
     と「ファイルヘッダーに Folder / File / Version を明記」を徹底する。

--------------------------------------------------------------------------------
【1. 開発環境・コーディングルール】
・開発環境: AndroidIDE、Kotlin（Java 17 ターゲット）、XMLレイアウト＋ findViewById
・対象OS/SDK: Android 15 / API 35、MinSdk 29、JDK 17、AGP 8.12.0、Kotlin 1.9.24
・パッケージ基準: com.sbiqr.papa（サブパッケージ: ui.qr, ui.settings, ui.logs,
  network, receiver, storage, logstorage, model, util）
・出力ルール:
  - ソースを出すときは省略・truncated なしの完全なファイル全文をテキストボックスで提示。
  - ソースを出すたびにバージョン番号を +1 カウントアップする（v1.00-21〜）。
  - ファイル先頭コメントに Folder / File / Version / 仕様概要を必ず記載。
  - 既存機能の削除は原則行わない（明示指示がない限り機能を削らない）。
  - パスワード・認証トークン等の秘密情報はログ出力しない（サニタイズ必須）。
  - UI（Fragment）に直接HTTP通信を書かない（network / receiver 層へ分離）。

--------------------------------------------------------------------------------
【2. 完成仕様（v1.00-20 時点の到達仕様）】
1) 画面構成（activity_main.xml / MainActivity.kt）
   - 4タブ切替: QR（`qr`）、設定（`settings`）、通信ログ（`communication`）、デバッグログ（`debug`）。
   - メニュー配置設定（`display_settings` SharedPreferences）: 上部（`top`）/ 下部（`bottom`）切替と
     オフセット（0〜100dp）を即時反映。
   - システムバー（ステータスバー・ナビゲーションバー）との重なり防止（WindowInsets対応）。
   - 起動時ログ記録（`startup_debug.txt` / Logcat / `LogStorage`）。

2) サーバー接続設定・画面レイアウト設定（SettingsFragment.kt / fragment_settings.xml）
   - 接続設定: ホスト名（DDNS/IP、スキームやパス不可）、HTTPSポート（1〜65535、既定7605）、
     ユーザー名、パスワード（表示切替チェックボックス付き）。
   - 検証後に `SettingsRepository` へ保存。接続テストボタンはAPI未確定のため準備中案内。
   - 画面レイアウト設定: メニュー配置（上部/下部）と上下オフセット（0〜100dp）を保存・反映。

3) QR受信・表示・ACK制御（QrFragment.kt / fragment_qr.xml / QrReceiver.kt）
   - QRタブが表示されている間（`onResume`〜`onPause`）のみ受信ループを動かし、
     バックグラウンド常駐は行わない。
   - 未認証時はログインを実行し、トークン取得後にロングポーリング（`/api/qr/next`）でQRを取得。
   - QR画像は一時ファイル（`.tmp`）へ書き込み `fd.sync()` 後にリネーム保存（`qr_<id>.png`）。
   - 「処理済み（ACK送信）」押下時、サーバーからACK成功が確認できた場合のみローカルQR画像を
     削除する（ACK失敗・未確認時は画像を保持）。
   - QR画面には生ログを直接表示しない。通信イベントは `CommunicationLogger` 経由でログへ記録。

4) ログ保存・表示（LogStorage.kt / CommunicationLogger.kt / BaseLogFragment.kt / CommunicationLogFragment.kt）
   - 当日分（`Asia/Tokyo` 基準 `yyyyMMdd`）のみ保持し、過去日ファイルは自動削除。
   - 通信ログ画面では「更新」「コピー」「クリア」が動作。

--------------------------------------------------------------------------------
【3. ファイル一覧と各ファイル仕様（設計書）】
※実プロジェクト内の配置に合わせてパッケージ・フォルダ名を一致させること。

・app/src/main/AndroidManifest.xml
  - `android.permission.INTERNET` を宣言。`.MainApplication` と `.MainActivity`（LAUNCHER）を定義。

・com.sbiqr.papa / MainApplication.kt
  - `Application` 継承。`onCreate` で `CrashHandler.install(this)` を登録。

・com.sbiqr.papa / MainActivity.kt
  - 画面遷移（QR / 設定 / 通信 / ログ）、WindowInsets適用、メニュー上下配置・dpオフセット反映、
    状態保存（`onSaveInstanceState`）、起動デバッグログ出力を担当。

・com.sbiqr.papa.model / AppSettings.kt
  - `host: String`, `port: Int = 7605`, `username: String`, `password: String`。
  - `buildBaseUrl()` で `"https://${host.trim()}:$port"` を返す。

・com.sbiqr.papa.model / QrData.kt
  - `qrId: String`, `receivedAt: Long`, `imageBytes: ByteArray`, `imageFilePath: String`,
    `processed: Boolean`。配列比較を含む `equals` / `hashCode` を実装。

・com.sbiqr.papa.model / ConnectionState.kt
  - `DISCONNECTED`, `CONNECTING`, `AUTHENTICATING`, `CONNECTED`, `RECEIVING`,
    `RECONNECTING`, `ERROR` の7状態を定義。

・com.sbiqr.papa.model / LogEntry.kt
  - `timestamp: Long`, `level: String`, `category: String`, `message: String`。

・com.sbiqr.papa.model / ApiResult.kt
  - `Success<T>(val data: T)` と `Error(val message: String, val code: Int? = null)`。

・com.sbiqr.papa.network / ApiService.kt
  - エンドポイント定数（`/api/login`, `/api/logout`, `/api/qr/next`, `/api/{qrId}/processed` 等）、
    タイムアウト定数、URL組み立てヘルパーを提供。

・com.sbiqr.papa.network / ApiClient.kt
  - `https://` のみ許可する `postJson` / `getJson` を `HttpsURLConnection` で実装。
    HTTP 200..299 を成功とし、それ以外はステータスコード付き `ApiResult.Error` を返す。

・com.sbiqr.papa.network / AuthManager.kt
  - `login(settings)` でユーザー名・パスワードを送信してトークンを保持、`logout(settings)` で破棄。
    `clearToken()` で認証リセット。

・com.sbiqr.papa.network / ConnectionManager.kt
  - 接続状態と連続失敗回数を管理。5回連続失敗で `ERROR` 遷移し、再接続間隔（30秒等）を算出。

・com.sbiqr.papa.receiver / QrReceiver.kt
  - `fetchNextQr(settings, storageDir, timeoutSec)` でロングポーリング取得・Base64デコード・
    アトミック保存・`QrData` 生成。
  - `notifyProcessed(settings, qr)` で処理済み通知を送信し、ACK確認後にローカルファイルを削除。

・com.sbiqr.papa.logstorage / CommunicationLogger.kt
  - `logInfo(context, message)` / `logError(context, message)`。
    機密情報パターンをマスクし、`LogStorage.append(..., CATEGORY_COMMUNICATION, ...)` と
    `LogUtil` へ記録。

・com.sbiqr.papa.logstorage / QrQueueManager.kt
  - 未処理QR（`qr_*.png`）の一覧取得と、ACK確認済み（`ackConfirmed == true`）時のみ削除する制御。
  - ※注意: 過去に `storage/QrQueueManager.kt` と重複して Redeclaration エラーが出た経緯があるため、
    同一クラス名は1箇所のみに置くこと。

・com.sbiqr.papa.storage / LogStorage.kt
  - 専用単一スレッド Executor と `Asia/Tokyo` 日付キーで通信/デバッグログファイルを管理。
    `append`, `readToday`, `clearToday`, `cleanupOldFiles` を提供。

・com.sbiqr.papa.ui.settings / SettingsFragment.kt & res/layout/fragment_settings.xml
  - 接続設定・パスワード表示切替・画面配置設定の入力検証と保存・反映。

・com.sbiqr.papa.ui.qr / QrFragment.kt & res/layout/fragment_qr.xml
  - 接続状態表示、QR画像表示、処理済み（ACK）ボタン、再接続ボタン、設定画面遷移ボタン。

・com.sbiqr.papa.ui.logs / BaseLogFragment.kt, CommunicationLogFragment.kt, DebugLogFragment.kt
  - ログ一覧表示・更新・クリップボードコピー・当日ログクリア。

--------------------------------------------------------------------------------
【4. 現時点のサーバーに期待している動作（サーバー仕様・Windows Python側）】
クライアント（v1.00-20）は既存のWindows Pythonサーバーを変更しない前提で、以下のHTTPS（ポート7605）
挙動を想定して実装されている。実サーバーとの結合時に差異があればクライアント側を調整する。

1) トランスポート・TLS
   - プロトコルは HTTPS のみ、デフォルトポートは `7605`。
   - Android標準の信頼ストアで検証可能な証明書（または実運用環境で受け入れられるTLS構成）を前提。

2) ログイン（POST /api/login）
   - リクエストJSON: `{"username": "<ユーザー名>", "password": "<パスワード>"}`
   - 期待レスポンスJSON例: `{"success": true, "token": "<認証トークン>"}`
     （`success` が省略または true かつ `token` が非空文字であることを期待。認証失敗時は HTTP 401/403
     または `{"success": false, ...}` を想定）

3) QRロングポーリング取得（GET /api/qr/next?timeout=25）
   - ヘッダー: `Authorization: Bearer <認証トークン>`
   - 新規QRがない場合: HTTP 200 で `{"has_qr": false}`（または `qr_id` 空）を返せばクライアントは
     待機ループを継続。
   - 新規QRがある場合（FIFO順で1件ずつ払い出し想定）:
     HTTP 200 で `{"has_qr": true, "qr_id": "<一意ID>", "image_base64": "<PNG等のBase64文字列>"}` を期待。

4) 処理済み通知 / ACK（POST /api/qr/{qr_id}/processed）
   - ヘッダー: `Authorization: Bearer <認証トークン>`
   - リクエストJSON: `{"qr_id": "<qr_id>"}`
   - 期待レスポンスJSON例: `{"success": true, "processed": true}`
     これをクライアントが確認した後にローカルQR画像を削除する。

5) ログアウト（POST /api/logout）
   - ヘッダー: `Authorization: Bearer <認証トークン>`、ボディ `{}`（任意利用）。

--------------------------------------------------------------------------------
【5. 次のチャット・別AIへの引き継ぎ指示文（そのままコピーして使用可）】
「SBI QR（パッケージ `com.sbiqr.papa`、AndroidIDE / Kotlin / Java 17）の開発を継続します。
上記ハンドオーバー設計書のルール・仕様・ファイル構成・サーバー期待動作を前提に、
次バージョン（v1.00-21〜）としてソースを提示してください。
ソースを出すたびにバージョン番号を1ずつ増やし、ファイルヘッダーに Folder / File / Version を記載し、
既存機能は削らず、完全なソース全文を省略なしで出力してください。
最初の作業として、[実サーバーAPI仕様のすり合わせ / QrQueueManagerとQrFragmentの未処理QR復元連携 /
ログ仕様（通信ログとデバッグログの分離整理）] のどれから進めるか確認しつつ、必要な修正ソースを提示してください。」
================================================================================
