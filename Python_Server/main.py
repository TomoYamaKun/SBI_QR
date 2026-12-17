#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""mai.py - Flask アプリケーション起動スクリプト（メイン関数）"""

import sys
import os

# 必要なパッケージのインポート
try:
    from flask import Flask, request
except ImportError as e:
    print(f"依存関係エラー: {e}")
    sys.exit(1)

# Flask アップロード設定をオーバーライドする関数
def setup_app():
    """Flask アプリケーションの設定"""
    app = Flask(__name__)
    
    # 必須のコンフィギュレーションを設定
    app.config['SECRET_KEY'] = 'your_secret_key'
    app.config['DEBUG'] = os.getenv('DEBUG', False)
    app.config['TESTING'] = os.getenv('TESTING', False)
    
    # エラーハンドリングの設定
    @app.errorhandler(404)
    def page_not_found(error):
        return {'error': 'ページが見つかりませんでした'}, 404
    
    @app.errorhandler(500)
    def internal_error(error):
        return {'error': '内部サーバーエラーが発生しました'}, 500
    
    return app

def initialize_app():
    """アプリケーションの初期化処理"""
    try:
        print("Flask アプリケーションの初期化を開始します...")
        app = setup_app()
        
        # デバッグモードの場合はログを出力
        if getattr(app, 'debug_mode', False):
            import logging
            logging.basicConfig(level=logging.DEBUG)
        
        return app
    except Exception as e:
        print(f"初期化エラー: {e}")
        sys.exit(1)

def main():
    """メイン実行関数"""
    try:
        # アプリケーションを初期化
        app = initialize_app()
        
        # Flask のアプリケーション設定を実行するコード
        # ここに flask.py の独自の処理を追加してください
        
        if __name__ == '__main__':
            print("Flask サーバーの起動を開始します...")
            
            # 開発環境用ポート設定
            port = int(os.getenv('PORT', 5000))
            
            # プロセス管理用オプション
            from flask import Flask, render_template
            
            @app.route('/')
            def index():
                return {'message': 'Hello, World!'}
            
            # サーバー起動
            app.run(host='0.0.0.0', port=port)
            
    except KeyboardInterrupt:
        print("\nFlask サーバーが中断されました")
        sys.exit(0)
    except Exception as e:
        print(f"実行エラー: {e}")
        import traceback
        traceback.print_exc()
        sys.exit(1)

if __name__ == '__main__':
    main()
