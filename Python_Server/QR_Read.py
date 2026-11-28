# -*- coding: utf-8 -*-
"""
QR_Read.py - QR Code Image Monitor & Reader Service

機能：
1. DATA_DIR を監視して PNG ファイルを検出・取得
2. 日付順にファイルリストを管理
3. Flask API で画像取得/削除処理を提供
4. スケジューリングされた自動化と連動可能

実行方法：
    python QR_Read.py
    # または:
    python -m flask run --host=0.0.0.0 --port=5000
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


# --------------------------- 設定 ---------------------------
DATA_DIR = "/var/data/qr_images"  
QR_FILE_EXTENSION = ".png"
API_HOST = "0.0.0.0"  
API_PORT = 5000

# --------------------------- アプリケーション起動 ---------------------------
app = Flask(__name__)
app.config['JSON_AS_ASCII'] = False  

# --------------------------- ファイル管理クラス ---------------------------


class QRFileManager:
    """QRイメージファイルの管理クラス"""
    
    def __init__(self, data_dir=DATA_DIR):
        self.data_dir = data_dir
        if not os.path.exists(self.data_dir):
            os.makedirs(self.data_dir)
        
        # 日付順にソートされたファイルリスト（キャッシュ）
        self.file_list_cache = {} 
        self.cache_time = None
    
    def scan_files(self, only_qr=True):
        """
        データディレクトリ内の PNG ファイルをスキャン
        
        Args:
            only_qr (bool): QR 画像のみを検出するかどうか
        
        Returns:
            list: [path, date, filename, file_size] 形式のリスト
        """
        now = datetime.now()
        if self.file_list_cache and now == self.cache_time:
            return self.file_list_cache.copy()
        
        files = []
        for f in os.listdir(self.data_dir):
            filepath = os.path.join(self.data_dir, f)
            try:
                file_stat = os.stat(filepath)
                stat_time = datetime.fromtimestamp(file_stat.st_mtime)
                
                # ファイル拡張子でフィルタリング
                if not f.endswith(QR_FILE_EXTENSION):
                    continue
                
                # 日付順にソート（昇順）
                files.append({
                    'path': filepath,
                    'date': stat_time.strftime('%Y-%m-%d'),
                    'filename': f,
                    'file_size': file_stat.st_size
                })
                
            except (IOError, OSError):
                continue
        
        if not files:
            return self.file_list_cache.copy()
        
        # 日付順にソート
        files.sort(key=lambda x: x['date'])
        
        # キャッシュする
        self.file_list_cache = files
        self.cache_time = now
        
        return self.file_list_cache
    
    def get_latest_files(self, limit=10):
        """最新の N 件を取得"""
        if not self.file_list_cache:
            self.scan_files()
        
        return [f for f in self.file_list_cache if f is not None][-limit:]
    
    def get_file_image_data(self, filepath):
        """ファイルから画像データを取得（Base64 エンコード）"""
        try:
            with open(filepath, 'rb') as f:
                return base64.b64encode(f.read()).decode('utf-8')
        except Exception as e:
            return None
    
    def delete_file(self, filepath):
        """ファイルを削除"""
        try:
            if os.path.exists(filepath):
                os.remove(filepath)
                self.scan_files()
                return True
            return False
        except Exception as e:
            return False


# --------------------------- 画像取得ロジック クラス ---------------------------


class ImageProcessor:
    """画像処理ロジック（QR 解析・デコード含む）"""

    def __init__(self):
        self.processed_files = []

    def scan_and_process(self, file_list, manager):
        """
        スキャンされたファイルを処理し、最新ファイルを取得
        
        Args:
            file_list (list): ファイル情報リスト
            manager (QRFileManager): 管理クラス
            
        Returns:
            dict: {filename: {'path', 'image_data', 'metadata'}} 形式の辞書
        """
        processed_files = []
        
        for f in file_list:
            if not f:
                continue
            
            filepath = f['path']
            
            try:
                # ファイルが存在する場合のみ処理
                if os.path.exists(filepath):
                    image_data = manager.get_file_image_data(filepath)
                    
                    if image_data:
                        processed_files.append({
                            'filename': f['filename'],
                            'filepath': filepath,
                            'image_b64': image_data,
                            'date': f['date'],
                            'size': f['file_size']
                        })
                        
            except Exception as e:
                print(f"Error processing file {f.get('filename', '?')}: {e}")

        return processed_files


# --------------------------- Flask アプリケーション定義 ---------------------------


@app.route('/api/qr/files', methods=['GET'])
def list_qr_files():
    """
    QR ファイル一覧を取得
    GET /api/qr/files
    
    レスポンンス：
    [
      {
        "filename": "20250415_qrcode.png",
        "date": "2025-04-15",
        "size": 1024,
        "path": "/var/data/qr_images/20250415_qrcode.png"
      }
    ]
    """
    manager = QRFileManager(DATA_DIR)
    files = manager.scan_files()
    
    return jsonify(files)


@app.route('/api/qr/file/<filename>', methods=['GET'])
def get_qr_file(filename):
    """
    特定の QR ファイルを取得
    GET /api/qr/file/20250415_qrcode.png
    
    レスポンンス：
    {
      "success": true,
      "filename": "...",
      "image_base64": "iVBORw...",
      "metadata": {...}
    }
    """
    manager = QRFileManager(DATA_DIR)
    
    try:
        # ファイル情報を検索
        file_list = manager.scan_files()
        
        file_info = next((f for f in file_list if f['filename'] == filename), None)
        
        if not file_info:
            return jsonify({'success': False, 'error': 'File not found'})
        
        # 画像データを取得
        image_data = manager.get_file_image_data(file_info['path'])
        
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
    
    レスポンンス：
    { "success": true, "deleted": "filename", "message": "File deleted" }
    """
    manager = QRFileManager(DATA_DIR)
    
    try:
        file_list = manager.scan_files()
        
        file_info = next((f for f in file_list if f['filename'] == filename), None)
        
        if not file_info or not os.path.exists(file_info['path']):
            return jsonify({'success': False, 'error': 'File not found'})
        
        manager.delete_file(file_info['path'])
        
        result = {
            'success': True,
            'deleted': filename,
            'message': f'File deleted: {filename}'
        }
        
        return jsonify(result)
    
    except Exception as e:
        
        print(f"Error deleting file: {e}")