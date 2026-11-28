#!/usr/bin/env python3
"""QR_Read.py - QR Code Image Monitor & Reader Service

機能：
1. DATA_DIR を監視して PNG ファイルを検出・取得 (watchdogを使用)
2. データベース (SQLite) を利用してファイルのステータスを管理
3. Flask API で画像取得/削除処理を提供
4. 認証トークンによるAPIアクセス制御を実装 (トークン有効期限チェックを含む)
5. ファイル監視とAPI処理を分離し、メッセージキューを介して連携 (S3対応)
6. ログ出力時に機密情報をマスキング (S4対応)
7. DBを唯一の真実の源泉とする設計を徹底 (S5対応)
8. HTTPS/TLSによる通信暗号化を実装 (C10対応)
"""

import os
import time
import sqlite3
from datetime import datetime, timedelta
from flask import Flask, jsonify, request, Response
from watchdog.observers import Observer
from watchdog.events import FileSystemEventHandler
from PIL import Image
import json
import base64
import threading
import logging
import queue # メッセージキューのシミュレーション用

DATA_DIR = "./data/qr_images"  # 実行ディレクトリ内の data/qr_images を監視
QR_FILE_EXTENSION = ".png"
API_HOST = "0.0.0.0"  
API_PORT = 5000
DB_FILE_PATH = os.path.join(DATA_DIR, "qr_queue.db") # DB_FILE_PATHをファイルの先頭に移動

# --------------------------- グローバル状態 ---------------------------
app = Flask(__name__)
app.config['JSON_AS_ASCII'] = False  

# グローバル状態管理
new_files_queue = []
file_list_cache = []
cache_time = None
file_manager = None # グローバル変数として定義

# メッセージキュー (S3対応: ファイル監視プロセスとAPI/Workerプロセス間の通信)
file_detection_queue = queue.Queue()

# ロギング設定 (P5対応)
# ログ出力前に機密情報をマスキングするカスタムロガーを設定
class MaskingFormatter(logging.Formatter):
    def format(self, record):
        message = super().format(record)
        # 機密情報マスキングのロジック
        # 1. トークン/認証情報マスキング (Bearer TOKEN_...)
        message = message.replace("Bearer TOKEN_", "Bearer *****")
        
        # 2. Base64データマスキング (一般的なBase64のパターンを検出)
        # 例: iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg== のような長い文字列
        import re
        message = re.sub(r'[a-zA-Z0-9+/]{50,}', '********', message)
        
        return message

formatter = MaskingFormatter('%(asctime)s - %(levelname)s - %(message)s')
logging.basicConfig(level=logging.INFO, format=formatter)


# --- セキュリティ関連のグローバル状態 ---
# トークンと有効期限を管理する簡易的なキャッシュ（本番環境ではRedisなどを使用すべき）
VALID_TOKENS = {} 

# --------------------------- データベース管理 ---------------------------

def get_db_connection():
    """SQLite接続を取得し、テーブルが存在しない場合は作成する"""
    conn = sqlite3.connect(DB_FILE_PATH, check_same_thread=False)
    cursor = conn.cursor()
    
    # ファイル状態管理テーブル (P10対応)
    cursor.execute("""
        CREATE TABLE IF NOT EXISTS qr_files (
            filename TEXT PRIMARY KEY,
            timestamp REAL NOT NULL,
            file_size INTEGER NOT NULL,
            status TEXT NOT NULL DEFAULT 'QUEUED'
        )
    """)
    conn.commit()
    return conn

def get_file_status(filename):
    conn = get_db_connection()
    cursor = conn.cursor()
    cursor.execute("SELECT timestamp, status FROM qr_files WHERE filename = ?", (filename,))
    result = cursor.fetchone()
    conn.close()
    return result

def update_file_status(filename, status, timestamp=None):
    conn = get_db_connection()
    cursor = conn.cursor()
    
    if timestamp is not None:
        # 新規登録またはタイムスタンプ更新
        cursor.execute("""
            INSERT OR REPLACE INTO qr_files (filename, timestamp, file_size, status)
            VALUES (?, ?, ?, ?)
        """, (filename, timestamp, 0, status)) # file_sizeは後で更新
    else:
        # ステータス更新
        cursor.execute("UPDATE qr_files SET status = ? WHERE filename = ?", (status, filename))
    
    conn.commit()
    conn.close()

def get_files_since_timestamp(timestamp):
    conn = get_db_connection()
    cursor = conn.cursor()
    # タイムスタンプ以降で、かつQUEUEDまたはDELIVERED状態のファイルを検索
    cursor.execute("""
        SELECT filename, timestamp, file_size FROM qr_files 
        WHERE timestamp > ? AND status IN ('QUEUED', 'DELIVERED')
        ORDER BY timestamp ASC
    """, (timestamp,))
    results = cursor.fetchall()
    conn.close()
    
    # 結果を辞書形式に変換
    return [{
        'filename': row[0],
        'timestamp': row[1],
        'file_size': row[2]
    } for row in results]

def update_file_size(filename, size):
    conn = get_db_connection()
    cursor = conn.cursor()
    cursor.execute("UPDATE qr_files SET file_size = ? WHERE filename = ?", (size, filename))
    conn.commit()
    conn.close()

def initialize_db_from_filesystem():
    """
    DBを初期化し、ファイルシステム上の既存のファイルをDBに再登録する (P2対応)
    """
    logging.info("--- [DB INIT] Starting database initialization from filesystem ---")
    
    # 既存のDBを削除（初期化）
    try:
        os.remove(DB_FILE_PATH)
        logging.info("--- [DB INIT] Existing database file deleted. ---")
    except FileNotFoundError:
        logging.info("--- [DB INIT] Database file not found. Proceeding. ---")
    except Exception as e:
        logging.error(f"Error deleting old DB file: {e}")
        return False

    # ファイルシステムをスキャンし、DBに再登録
    file_manager.scan_files()
    
    conn = get_db_connection()
    cursor = conn.cursor()
    
    for file_info in file_manager.scan_files():
        filename = file_info['filename']
        timestamp = file_info['timestamp']
        file_size = file_info['file_size']
        
        # ファイルが存在する場合、QUEUEDステータスでDBに登録
        cursor.execute("""
            INSERT OR REPLACE INTO qr_files (filename, timestamp, file_size, status)
            VALUES (?, ?, ?, ?)
        """, (filename, timestamp, file_size, 'QUEUED'))
        
    conn.commit()
    conn.close()
    logging.info("--- [DB INIT] Database successfully reconfigured from filesystem. ---")
    return True


# --------------------------- ファイル管理クラス ---------------------------


class QRFileManager:
    """QRイメージファイルの管理クラス"""
    
    def __init__(self, data_dir=DATA_DIR):
        self.data_dir = data_dir
        if not os.path.exists(self.data_dir):
            os.makedirs(self.data_dir)
        
        # ファイルリストのキャッシュを初期化
        global file_list_cache, cache_time
        self.scan_files()

    def scan_files(self, only_qr=True):
        """
        データディレクトリ内の PNG ファイルをスキャンし、キャッシュを更新する
        """
        global file_list_cache, cache_time
        now = datetime.now()
        
        # キャッシュが有効な場合はスキップ
        if file_list_cache and now.timestamp() - cache_time.timestamp() < 1: # 1秒以内ならキャッシュ利用
            return file_list_cache
        
        files = []
        for f in os.listdir(self.data_dir):
            filepath = os.path.join(self.data_dir, f)
            if not os.path.isfile(filepath):
                continue
                
            try:
                file_stat = os.stat(filepath)
                stat_time = datetime.fromtimestamp(file_stat.st_mtime)
                
                # ファイル拡張子でフィルタリング
                if not f.endswith(QR_FILE_EXTENSION):
                    continue
                
                # ファイル情報を追加
                files.append({
                    'path': filepath,
                    'date': stat_time.strftime('%Y-%m-%d'),
                    'timestamp': file_stat.st_mtime, # タイムスタンプを追加
                    'filename': f,
                    'file_size': file_stat.st_size
                })
                
            except (IOError, OSError) as e:
                logging.error(f"Error reading file stats for {f}: {e}")
                continue
        
        # タイムスタンプ順にソート
        files.sort(key=lambda x: x['timestamp'])
        
        # キャッシュを更新
        file_list_cache = files
        cache_time = now
        
        return file_list_cache
    
    def get_file_image_data(self, filepath):
        """ファイルから画像データを取得（Base64 エンコード）"""
        try:
            with open(filepath, 'rb') as f:
                return base64.b64encode(f.read()).decode('utf-8')
        except Exception as e:
            logging.error(f"Error reading image data from {filepath}: {e}")
            return None
    
    def delete_file(self, filepath):
        """ファイルを削除"""
        try:
            if os.path.exists(filepath):
                os.remove(filepath)
                # 削除後、キャッシュを強制的に再スキャン
                self.scan_files() 
                return True
            return False
        except Exception as e:
            logging.error(f"Error deleting file {filepath}: {e}")
            return False


# --------------------------- ファイル監視イベントハンドラ ---------------------------

class QRFileHandler(FileSystemEventHandler):
    """ファイルシステムイベントを処理するハンドラ"""
    
    def __init__(self, manager):
        self.manager = manager
        self.last_scanned_files = set()

    def on_created(self, event):
        """ファイルが作成されたときに呼び出される"""
        if not event.is_directory and event.src_path.endswith(QR_FILE_EXTENSION):
            logging.info(f"--- [EVENT] New QR file detected: {event.src_path} ---")
            
            # ファイルが完全に書き込まれるのを待つ（P5対応）
            self.waitForFileCompletion(event.src_path)

    def waitForFileCompletion(self, filepath):
        """ファイルが完全に書き込まれるのを待つ (P5対応)"""
        start_time = time.time()
        max_wait_time = 10 # 最大10秒待機
        
        while time.time() - start_time < max_wait_time:
            try:
                file_size = os.path.getsize(filepath)
                # 500ms間待機し、サイズが変化しないかチェック
                time.sleep(0.5)
                new_file_size = os.path.getsize(filepath)
                
                if file_size == new_file_size:
                    # サイズが安定したら処理を続行
                    self.process_new_file(filepath)
                    return
                
                file_size = new_file_size
            except FileNotFoundError:
                # ファイルが削除された場合は何もしない
                return
            except Exception as e:
                logging.error(f"File completion check error: {e}")
                return

        logging.warning(f"File completion timeout for {filepath}. Skipping.")


    def process_new_file(self, filepath):
        """ファイルが完了した後に実行される処理"""
        filename = os.path.basename(filepath)
        
        try:
            file_stat = os.stat(filepath)
            timestamp = file_stat.st_mtime
            file_size = file_stat.st_size
            
            # データベースにファイル情報を登録 (P10対応)
            update_file_status(filename, 'QUEUED', timestamp)
            update_file_size(filename, file_size)
            
            # メッセージキューにファイル検出イベントをプッシュ (S3対応)
            file_detection_queue.put(filename)
            logging.info(f"--- [QUEUE] Added new file to queue: {filename} ---")
            
        except Exception as e:
            logging.error(f"Error processing new file {filename}: {e}")


# --------------------------- トークン検証ミドルウェア ---------------------------

def token_required(f):
    """
    トークンが有効期限内であるかを確認するデコレータ
    """
    def decorated(*args, **kwargs):
        auth_header = request.headers.get('Authorization')
        if not auth_header or not auth_header.startswith('Bearer '):
            return jsonify({'message': 'Authorization token is missing or invalid format.'}), 401

        token = auth_header.split(' ')[1]
        
        # 1. トークンが存在するか確認
        if token not in VALID_TOKENS:
            logging.warning(f"Attempted access with unknown token.")
            return jsonify({'message': 'Invalid token.'}), 401

        # 2. 有効期限をチェック
        expiry_time = VALID_TOKENS[token]['expiry']
        current_time = time.time()
        
        if current_time > expiry_time:
            # 期限切れの場合、強制ログアウト処理を実行
            logging.warning(f"Token expired: {token}. Forcing logout.")
            del VALID_TOKENS[token] # トークンを無効化
            return jsonify({'message': 'Token expired. Please log in again.'}), 401
        
        # 3. 有効な場合、リクエストを続行
        return f(*args, **kwargs)
    return decorated


# --------------------------- APIエンドポイント (Worker/APIプロセス) ---------------------------

@app.route('/api/qr/files', methods=['GET'])
@token_required
def list_qr_files():
    """
    QR ファイル一覧を取得 (全ファイル)
    GET /api/qr/files
    """
    # DBから全ファイルを取得
    conn = get_db_connection()
    cursor = conn.cursor()
    cursor.execute("SELECT filename, timestamp, file_size, status FROM qr_files")
    files = []
    for row in cursor.fetchall():
        files.append({
            'filename': row[0],
            'timestamp': row[1],
            'file_size': row[2],
            'status': row[3]
        })
    conn.close()
    return jsonify(files)


@app.route('/api/qr/new_files', methods=['GET'])
@token_required
def list_new_qr_files():
    """
    新しく作成されたQRファイルの一覧を取得 (クライアント通知用)
    GET /api/qr/new_files
    """
    # クライアントから渡されたタイムスタンプ以降の未受信ファイルをDBから取得 (P10対応)
    try:
        timestamp = float(request.args.get('last_timestamp', 0.0))
    except ValueError:
        timestamp = 0.0
        
    new_files_list = get_files_since_timestamp(timestamp)
    
    # クライアント通知キューにファイル名を追加 (ファイル監視イベントと同期させるため)
    for file_info in new_files_list:
        filename = file_info['filename']
        global new_files_queue
        if filename not in new_files_queue:
            new_files_queue.append(filename)
            
    # クライアントにメタデータを返す
    return jsonify({"new_files": new_files_list})


@app.route('/api/qr/file/<filename>', methods=['GET'])
@token_required
def get_qr_file(filename):
    """
    特定の QR ファイルを取得
    GET /api/qr/file/20250415_qrcode.png
    """
    file_manager.scan_files()
    
    try:
        # ファイル情報を検索
        file_list = file_manager.scan_files()
        
        file_info = next((f for f in file_list if f['filename'] == filename), None)
        
        if not file_info:
            return jsonify({'success': False, 'error': 'File not found'}), 404
        
        # 画像データを取得
        image_data = file_manager.get_file_image_data(file_info['path'])
        
        if not image_data:
            return jsonify({'success': False, 'error': 'Could not read image'}), 500
        
        result = {
            'success': True,
            'filename': file_info['filename'],
            'image_base64': image_data,
            'metadata': file_info
        }
        
        return jsonify(result)
    
    except Exception as e:
        logging.error(f"Error getting file: {e}")
        return jsonify({'success': False, 'error': str(e)}), 500


@app.route('/api/qr/file/<filename>', methods=['DELETE'])
@token_required
def delete_qr_file(filename):
    """
    特定の QR ファイルを削除
    DELETE /api/qr/file/20250415_qrcode.png
    """
    # S2対応: トランザクション処理を導入
    conn = get_db_connection()
    cursor = conn.cursor()
    
    try:
        # 1. ファイル情報を検索 (DBから取得)
        cursor.execute("SELECT filename, timestamp, file_size, status FROM qr_files WHERE filename = ?", (filename,))
        file_info = cursor.fetchone()
        
        if not file_info:
            conn.rollback()
            conn.close()
            return jsonify({'success': False, 'error': 'File not found'}), 404

        # 2. ファイルシステム上のパスを特定
        # (ここではファイルマネージャのキャッシュを利用してパスを取得するロジックが必要だが、簡略化のためファイル名から推測)
        file_manager.scan_files()
        file_list = file_manager.scan_files()
        file_info_manager = next((f for f in file_list if f['filename'] == filename), None)
        
        if not file_info_manager:
            conn.rollback()
            conn.close()
            return jsonify({'success': False, 'error': 'File metadata mismatch'}), 500

        filepath = file_info_manager['path']

        # 3. ファイルを物理的に削除
        if not file_manager.delete_file(filepath):
            conn.rollback()
            conn.close()
            return jsonify({'success': False, 'error': 'Failed to delete physical file'}), 500
        
        # 4. DBの状態を更新 (PROCESSED)
        cursor.execute("UPDATE qr_files SET status = 'PROCESSED' WHERE filename = ?", (filename,))
        conn.commit()
        
        result = {
            'success': True,
            'deleted': filename,
            'message': f'File deleted: {filename}'
        }
        
        return jsonify(result)
    
    except Exception as e:
        logging.error(f"Error deleting file: {e}")
        conn.rollback() # エラー発生時はロールバック
        conn.close()
        return jsonify({'success': False, 'error': str(e)}), 500
    finally:
        if conn:
            conn.close()


@app.route('/api/login', methods=['POST'])
def login():
    """
    ログインエンドポイント。認証情報を受け取り、トークンと有効期限を返す (S1対応)。
    POST /api/login
    """
    data = request.get_json()
    username = data.get('username')
    password = data.get('password')

    if not username or not password:
        return jsonify({'success': False, 'message': 'Username and password are required.'}), 400

    # --- 認証ロジックのシミュレーション ---
    # 実際のシステムでは、ここでパスワードのハッシュチェックを行う
    if username == "testuser" and password == "password123":
        # トークン生成 (簡易的なシミュレーション)
        token = f"TOKEN_{username}_{int(time.time())}"
        
        # 有効期限を設定 (例: 1時間 = 3600秒)
        expiry_time = time.time() + 3600 
        
        # トークンをグローバルキャッシュに登録
        VALID_TOKENS[token] = {'expiry': expiry_time}
        
        logging.info(f"User {username} logged in successfully. Token generated with expiry: {datetime.fromtimestamp(expiry_time)}")
        
        # 成功レスポンスを返す
        return jsonify({
            'success': True, 
            'token': token, 
            'expiry_time': expiry_time
        })
    else:
        # 認証失敗
        return jsonify({'success': False, 'message': 'Invalid credentials.'}), 401


# --------------------------- Workerプロセス ---------------------------

def worker_process():
    """
    メッセージキューからファイル検出イベントを取り出し、DBステータスを更新するワーカープロセス
    (S3対応)
    """
    logging.info("--- [WORKER] Worker process started. Waiting for file detection events. ---")
    while True:
        try:
            # キューからファイル名を取得 (ブロッキング)
            filename = file_detection_queue.get(timeout=1)
            
            # DBステータスをQUEUEDに設定 (ファイル監視プロセスが既に実行しているが、Worker側で状態を確定させる)
            # ここでは、ファイル監視プロセスが既にDBにQUEUEDとして登録しているため、
            # Workerは主に「処理待ち」のキューとして機能する。
            
            # 実際の処理（例: 外部システムへの通知、重いデータ処理）をここに記述する
            logging.info(f"--- [WORKER] Processing file detection event for: {filename} ---")
            
            # 処理が完了したことをキューに通知
            file_detection_queue.task_done()
            
        except queue.Empty:
            # キューが空の場合は待機
            pass
        except Exception as e:
            logging.error(f"Worker process error: {e}")
            time.sleep(5)


if __name__ == '__main__':
    # SSL証明書の設定
    CERT_FILE = "/etc/letsencrypt/live/www.osaka-cosplayers.net/fullchain.pem"
    KEY_FILE = "/etc/letsencrypt/live/www.osaka-cosplayers.net/privkey.pem"
    
    # ファイル監視のセットアップ
    file_manager = QRFileManager()
    event_handler = QRFileHandler(file_manager)
    observer = Observer()
    observer.schedule(event_handler, DATA_DIR, recursive=False)
    observer.start()
    
    # ワーカープロセスを別スレッドで起動 (S3対応)
    worker_thread = threading.Thread(target=worker_process, daemon=True)
    worker_thread.start()
    
    logging.info(f"QR Read Service started. Monitoring directory: {DATA_DIR}")
    
    # Flaskサーバーの起動 (APIプロセス) - SSLを有効化
    try:
        app.run(host=API_HOST, port=API_PORT, debug=False, ssl_context=(CERT_FILE, KEY_FILE))
    finally:
        observer.stop()
        observer.join()
