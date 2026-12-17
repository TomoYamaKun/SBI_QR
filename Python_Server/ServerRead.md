Android（Kotlin）クライアント要求仕様
​後日の Kotlin 開発でそのまま設計・実装に使えるように整理した要求仕様です。
​接続・通信管理
​サーバのベース URL（例: http://<サーバIP>:5000）を設定画面または SettingsFragment から保存・変更できること。
​端末ごとに一意な client_id（UUID 等）を生成・保持し、起動時または接続開始時に POST /api/client/connect を送信すること。
​接続中は定期ポーリング（例: 1〜2秒間隔）で GET /api/events/poll?client_id=...&device_name=... を呼び出し、新規 .png イベントを取得すること。
​平文 HTTP（http://）を利用するローカル/LAN環境向けに、ネットワークセキュリティ設定（usesCleartextTraffic または network_security_config.xml）を許可すること。
​PNGファイル受信・整合性検証
​events 配列の各要素（event_id、filename、sha256、file_size、detected_at、qr_payloads、download_url、base64_url）を順次処理すること。
​GET {download_url}（または GET {base64_url}）で .png データを取得し、アプリ専用ストレージ（filesDir または cacheDir）に保存すること。
​受信データの SHA-256 を計算し、サーバから通知された sha256 と一致するか検証すること（書き込み途中・破損データの除外）。
​保存完了後、POST /api/events/ack に client_id と event_id を送信して処理済みを通知すること。
​画面表示・既存ログ連携
​受信した .png 画像を UI に表示し、qr_payloads（サーバ側デコード結果）があればあわせて表示できること。
​通信状態・受信ファイル名・SHA-256検証結果・エラー内容を LogUtil 経由で記録し、CommunicationLogFragment / DebugLogFragment から確認できること。
​権限・ライフサイクル制御
​AndroidManifest.xml に android.permission.INTERNET（必要に応じて ACCESS_NETWORK_STATE）を追加すること。
​画面破棄時やバックグラウンド移行時にポーリングタスクをキャンセル・停止し、二重起動やメモリリークを防ぐこと。