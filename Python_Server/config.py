"""
配置管理モジュール - すべてのシステム定数をここに一元化管理
"""
import os
from pathlib import Path
from datetime import timezone
from zoneinfo import ZoneInfo
import secrets

# =============================================================================
# 基本設定（環境変数優先、空の場合はデフォルト値を使用）
# =============================================================================

BASE_DIR = Path(__file__).parent.absolute()

# ファイルパス定義
DATA_DIR = BASE_DIR / "data"
CONFIG_FILE = BASE_DIR / "config.local.json"
LOG_FILE = BASE_DIR / "logs/server.log"
API_PORT = os.environ.get("FLASK_PORT", "5000")
QR_SERVER_PORT = int(os.environ.get("QR_SERVER_PORT", "7605"))

# ディレクトリ生成制御
DATA_DIR.mkdir(parents=True, exist_ok=True)
LOG_FILE.parent.mkdir(parents=True, exist_ok=True)

# 環境変数取得ヘルパー
def get_bool(env_name: str, default: bool = False) -> bool:
    """環境変数からブール値を取得 (False をデフォルトとして設定)"""
    value = os.environ.get(env_name) or ""
    return value.lower() in ("true", "1", "yes") if value else default

def get_int(env_name: str, default: int = 0) -> int:
    """環境変数から整数値を取得"""
    try:
        value = int(os.environ.get(env_name) or str(default))
        return value
    except ValueError:
        return default

# =============================================================================
# システム設定（デフォルト値）
# =============================================================================

CONFIG = {
    # フラックスポート (内部用)
    "FLASK_PORT": int(API_PORT),
    
    # QR サーバーポート (外部接続用)
    "QR_SERVER_PORT": QR_SERVER_PORT,
    
    # 認証設定
    "ALLOWED_USERS": [
        "admin", "guest"
    ],
    
    # ユーザーパスワード（Argon2id ハッシュ値、ローカルで変更可能）
    "USER_PASSWORDS": {
        "admin": secrets.token_hex(32),  # 実機は設定ファイルから読み取るべき
        "guest": secrets.token_hex(32),
    },
    
    # 認証設定 - ハッシュアルゴリズム
    "PASSWORD_HASHING_ALGORITHM": "argon2id",
    "PASSWORD_VERIFICATION_ITERATIONS": 4,
    "PASSWORD_VERIFICATION_TIME_COST": 5,
    "PASSWORD_VERIFICATION_MEMORY_COST": 65536,
    
    # セッション設定
    "SESSION_KEY_NAME": "session_id",
    "SESSION_MAX_AGE": 3600,  # 1 時間
    "SECRET_KEY": os.environ.get("SECRET_KEY") or secrets.token_hex(32),
    
    # ワークサーバー設定 - GUI 操作と Web API の分離を制御
    "GUI_WORKER_ENABLED": True,
    "WEB_API_WORKER_ENABLED": True,
    "GUI_WORKER_THREADS": int(os.environ.get("GUI_WORKER_THREADS", "2")),
    "WEB_API_WORKERS": int(os.environ.get("WEB_API_WORKERS", "3")),
    
    # データベース設定 - SQLite + WAL モード
    "DB_FILE_PATH": str(DATA_DIR / "qr_queue.db"),
    "DB_ENGINE": "sqlite",  # または 'postgresql'
    
    # QR 管理設定
    "QUEUE_STATE": {
        "QUEUED": "queued",           # 配信待ち
        "DELIVERED": "delivered",     # デリバー済み・ACK 待機中
        "PROCESSED": "processed",     # 処理済み確定
        "ERROR": "error"              # 処理エラー
    },
    
    "KEEP_UNCONFIRMED": True,       # ACK 確認まで保持（重要）
    "DELETE_AFTER_TIMEOUT": None,   # 30 分経過での自動削除は行わない
    
    # ワークフロー設定
    "MAX_RETRIES_PER_QR": 3,        # 同じ QR を再配信する回数の上限
    "RETRY_INTERVAL_MINUTES": 5,     # 再配信時の最小インターバル
    
    # ログ設定 - センシティブな情報をフィルタリング
    "LOG_LEVEL": os.environ.get("LOG_LEVEL", "INFO"),
    "LOG_SENSITIVE_DATA": False,    # パスワード・トークン・QR 解析はログしない
    
    # タイムゾーン設定 - JST（アジア/東京）
    "TIMEZONE": ZoneInfo("Asia/Tokyo"),
    
    # API リクエスト制限 - ブルートフォース対策
    "RATE_LIMIT_MAX_REQUESTS": 60,   # 1 秒あたりの最大リクエスト数
    "RATE_LIMIT_PERIOD": 1.0,        # 制限期間（秒）
}

# =============================================================================
# ハンマリングヘルパー
# =============================================================================

def get_db_engine():
    """SQLite + WAL モードでのエンジン取得"""
    import sqlite3 as sql
    
    db_path = CONFIG["DB_FILE_PATH"]
    
    conn = None
    try:
        conn = sql.connect(
            db_path,
            check_same_thread=False,
            isolation_level="EXCLUSIVE",  # トランザクション制御
        )
        
        cursor = conn.cursor()
        cursor.execute("PRAGMA journal_mode=WAL")
        result = cursor.fetchone()[0]
        if result != "WAL":
            print(f"Warning: Database not in WAL mode. {db_path} will be upgraded.")
        
        return conn
    
    except Exception as e:
        raise Exception(f"Failed to connect to database: {e}")

def ensure_db_connection():
    """データベース接続を保証"""
    return get_db_engine()

# =============================================================================
# 定数定義 - 外部から直接変更可能に
# =============================================================================

class Constants:
    """すべてのシステム定数をここで一元管理・変更可能にします"""
    
    # API URL パス (Flask のパス)
    API_LOGIN = "/api/login"
    API_LOGOUT = "/api/logout"
    API_NEXT_QR = "/api/qr/next"
    API_PROCESSED = "/api/qr/{qr_id}/processed"
    API_STATUS = "/api/status"
    
    # 内部設定（API に公開しない）
    INTERNAL = {
        "QUEUE_STATE": CONFIG["QUEUE_STATE"],
    }

# =============================================================================
# メタデータ（ファイルから読み込むためのヘルパー）
# =============================================================================

def load_config_from_env():
    """環境変数優先でコンフィグをロードします"""
    
    # 既存設定を取得
    import json
    
    config = {**CONFIG}
    
    # ローカル設定ファイルに存在するか確認
    if CONFIG_FILE.exists():
        try:
            with open(CONFIG_FILE, "r", encoding="utf-8") as f:
                local_config = json.load(f)
            
            # ローカル設定が上位優先して適用
            for key in local_config:
                if key in config:
                    config[key] = local_config[key]
        except Exception as e:
            print(f"Warning: Failed to load local config: {e}")
    
    return config

# =============================================================================
# タイムゾーンヘルパー - JST 基準で動作
# =============================================================================
