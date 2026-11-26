#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""QR_Read.py - QR Code Image Monitor & Reader Service

機能：
1. DATA_DIR を監視して PNG ファイルを検出・取得 (watchdogを使用)
2. 日付順にファイルリストを管理
3. Flask API で画像取得/削除処理を提供
4. 新しいファイルが作成された際に、クライアントに通知可能なエンドポイントを提供
"""

import os
import time
import hashlib
from datetime import datetime
import re
from io import BytesIO
from flask import Flask, jsonify, request
from watchdog.observers import Observer
from watchdog.events import FileSystemEventHandler
from PIL import Image
import json
import base64
import threading

# --------------------------- 設定 ---------------------------
# config.py の設定を参考に、ここでは絶対パスを使用することを推奨します。
# 既存のコードに合わせて、ここでは相対パスまたは固定パスを使用します。
DATA_DIR = "./data/qr_images"  # 実行ディレクトリ内の data/qr_images を監視
QR_FILE_EXTENSION = ".png"
API_HOST = "0.0.0.0"  
API_PORT = 5000

# --------------------------- アプリケーション起動 ---------------------------
app = Flask(__name__)
app.config['JSON_AS_ASCII'] = False  

# グローバル状態管理
# 新しく作成されたファイルのリストを保持するキュー
new_files_queue = []
# ファイルリストのキャッシュ
file_list_cache = []
# ファイルリストの最終更新時刻
cache_time = None
# ファイル管理クラスのインスタンス
file_manager = None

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
        
        Args:
            only_qr (bool): QR 画像のみを検出するかどうか
        
        Returns:
            list: [path, date, filename, file_size] 形式のリスト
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
                    'filename': f,
                    'file_size': file_stat.st_size
                })
                
            except (IOError, OSError) as e:
                print(f"Error reading file stats for {f}: {e}")
                continue
        
        # 日付順にソート
        files.sort(key=lambda x: x['date'])
        
        # キャッシュを更新
        file_list_cache = files
        cache_time = now
        
        return file_list_cache
    
    def get_latest_files(self, limit=10):
        """最新の N 件を取得"""
        self.scan_files()
        return [f for f in file_list_cache if f is not None][-limit:]
    
    def get_file_image_data(self, filepath):
        """ファイルから画像データを取得（Base64 エンコード）"""
        try:
            with open(filepath, 'rb') as f:
                return base64.b64encode(f.read()).decode('utf-8')
        except Exception as e:
            print(f"Error reading image data from {filepath}: {e}")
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
            print(f"Error deleting file {filepath}: {e}")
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
            print(f"--- [EVENT] New QR file detected: {event.src_path} ---")
            
            # ファイルが完全に書き込まれるのを待つ（重要）
            time.sleep(0.5) 
            
            # ファイル情報を取得し、キューに追加
            try:
                # ファイルマネージャーを使って情報を取得
                self.manager.scan_files()
                
                # 新しいファイルがリストに含まれているか確認
                current_files = {f['filename'] for f in self.manager.scan_files()}
                
                # 既にキューに入っているか、または既にスキャン済みリストにあるかチェック
                if event.src_path.split('/')[-1] not in self.last_scanned_files and event.src_path.split('/')[-1] in current_files:
                    
                    # 新しいファイルとしてキューに追加
                    new_files_queue.append(event.src_path.split('/')[-1])
                    print(f"--- [QUEUE] Added new file to queue: {event.src_path.split('/')[-1]} ---")
                    
            except Exception as e:
                print(f"Error during file creation handling: {e}")

    def on_moved(self, event):
        """ファイルが移動されたときに呼び出される（念のため）"""
        if not event.is_directory and event.dest_path.endswith(QR_FILE_EXTENSION):
            print(f"--- [EVENT] QR file moved to: {event.dest_path} ---")
            # 移動後のファイルに対して on_created と同様の処理を行う
            self.on_created(type('MockEvent', (object,), {'is_directory': False, 'src_path': event.dest_path})())


# --------------------------- Flask アプリケーション定義 ---------------------------

def start_observer():
    """ファイル監視をバックグラウンドスレッドで開始する"""
    global file_manager
    file_manager = QRFileManager()
    
    event_handler = QRFileHandler(file_manager)
    observer = Observer()
    observer.schedule(event_handler, DATA_DIR, recursive=False)
    observer.start()
    print(f"--- [SYSTEM] File Watcher started on directory: {DATA_DIR} ---")
    return observer

@app.before_first_request
def initialize_system():
    """アプリケーション起動前にシステムを初期化する"""
    global observer
    observer = start_observer()


@app.route('/api/qr/files', methods=['GET'])
def list_qr_files():
    """
    QR ファイル一覧を取得 (全ファイル)
    GET /api/qr/files
    """
    file_manager.scan_files() # 最新の状態を取得
    files = file_manager.scan_files()
    
    return jsonify(files)


@app.route('/api/qr/new_files', methods=['GET'])
def list_new_qr_files():
    """
    新しく作成されたQRファイルの一覧を取得 (クライアント通知用)
    GET /api/qr/new_files
    """
    global new_files_queue
    
    if not new_files_queue:
        return jsonify({"new_files": []})
    
    # キューからファイル名を取り出し、リストをクリアする
    # これにより、クライアントが取得した時点でキューから削除される（一度きりの通知）
    files_to_send = new_files_queue[:]
    new_files_queue.clear()
    
    # ファイル情報（メタデータ）を付与して返す
    file_metadata = []
    for filename in files_to_send:
        # ファイルマネージャーを使ってメタデータを取得
        file_manager.scan_files()
        file_info = next((f for f in file_manager.scan_files() if f['filename'] == filename), None)
        
        if file_info:
            file_metadata.append({
                "filename": file_info['filename'],
                "date": file_info['date'],
                "size": file_info['file_size'],
                "path": file_info['path']
            })
            
    return jsonify({"new_files": file_metadata})


@app.route('/api/qr/file/<filename>', methods=['GET'])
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
            return jsonify({'success': False, 'error': 'File not found'})
        
        # 画像データを取得
        image_data = file_manager.get_file_image_data(file_info['path'])
        
        if not image_data:
            return jsonify({'success': False, 'error': 'Could not read image'})
        
        result = {
            'success': True,
            'filename': file_info['filename'],
            'image_base64': image_data,
            'metadata': file_info
        }
        
        return jsonify(result)
    
    except Exception as e:
        print(f"Error getting file: {e}")
        return jsonify({'success': False, 'error': str(e)})


@app.route('/api/qr/file/<filename>', methods=['DELETE'])
def delete_qr_file(filename):
    """
    特定の QR ファイルを削除
    DELETE /api/qr/file/20250415_qrcode.png
    """
    file_manager.scan_files()
    
    try:
        file_list = file_manager.scan_files()
        
        file_info = next((f for f in file_list if f['filename'] == filename), None)
        
        if not file_info or not os.path.exists(file_info['path']):
            return jsonify({'success': False, 'error': 'File not found'})
        
        file_manager.delete_file(file_info['path'])
        
        result = {
            'success': True,
            'deleted': filename,
            'message': f'File deleted: {filename}'
        }
        
        return jsonify(result)
    
    except Exception as e:
        print(f"Error deleting file: {e}")
        return jsonify({'success': False, 'error': str(e)})

# --------------------------- サーバー実行 ---------------------------

if __name__ == '__main__':
    # 監視スレッドが起動する前に、初期スキャンを実行
    file_manager = QRFileManager()
    
    # サーバー起動
    print(f"--- [SYSTEM] Starting QR Read Server on http://{API_HOST}:{API_PORT} ---")
    # 監視スレッドは before_first_request で起動されるため、ここでは通常のFlask実行を行う
    app.run(host=API_HOST, port=API_PORT, debug=False)
