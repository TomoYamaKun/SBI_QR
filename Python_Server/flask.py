from flask import Flask, request, jsonify, send_from_directory
from datetime import datetime
import os
import qrcode
from PIL import Image

app = Flask(__name__)
app.config['SECRET_KEY'] = 'your-secret-key-change-me'

# 設定ファイル
CONFIG_FILE = "config.json"
USERS_FILE = "users.json"
QR_DATA_FILE = "qr_data.json"

# 画像ディレクトリ（存在しない場合は作成）
QUOTES_DIR = "quotes"

def ensure_dir(path):
    """ディレクトリが存在する場合は作成"""
    if not os.path.exists(path):
        os.makedirs(path)
        return True
    return False

def load_config():
    """設定ファイルから読み込む"""
    global USERS_FILE, QR_DATA_FILE
    with open(CONFIG_FILE, 'r') as f:
        config = json.load(f)
    users_file = config.get('users_file', USERS_FILE)
    qr_data_file = config.get('qr_data_file', QR_DATA_FILE)
    return users_file, qr_data_file

def save_config():
    """設定ファイルに保存"""
    global USERS_FILE, QR_DATA_FILE
    with open(CONFIG_FILE, 'w') as f:
        json.dump({
            'users_file': USERS_FILE,
            'qr_data_file': QR_DATA_FILE
        }, f)

class Login:
    def __init__(self, auth_type='session'):
        self.auth_type = auth_type
    
    def check_login(self):
        """ログイン状態を確認"""
        try:
            token = request.cookies.get('auth_token')
            if not token or token != "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDAyfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c":
                return False, None
            else:
                user_info = json.load(open(f'{USERS_FILE}.{self.auth_type}', 'r'))
                if self.auth_type == 'session':
                    session = request.session.get('user')
                else:
                    session = request.headers.get('X-User-Token', "")
                return True, user_info
        except Exception as e:
            return False, f"Error: {str(e)}"

class QRHandler:
    def __init__(self):
        self.config_file = CONFIG_FILE
        self.users_file = USERS_FILE
        self.qr_data_file = QR_DATA_FILE
    
    @staticmethod
    def generate_qr_code(content):
        """QR コードを生成"""
        qr = qrcode.QRCode(version=1, box_size=5)
        qr.add_data(content)
        qr.make()
        img = qr.make_image(fill_color='black', back_color='white')
        img.save("qr.png", 'PNG')
        return "qr.png"
    
    def check_qr_file_exists(self):
        """QR コードファイルが存在するか確認"""
        if os.path.exists("qr.png"):
            return True
        else:
            return False
    
    def delete_qr_file(self, force=False):
        """QR コードファイルを削除（強制）"""
        try:
            if not force and not self.check_qr_file_exists():
                return False
            os.remove("qr.png")
            return True
        except OSError:
            return False

@app.route('/login', methods=['POST'])
def login():
    """ログイン処理"""
    data = request.get_json() or {}
    username = data.get('username', '').strip()
    password = data.get('password', '').strip()
    
    user_info = {
        'user': username,
        'pass': hash(password) if password else None,
        'email': data.get('email', '')
    }
    
    try:
        # ファイルが存在しない場合、作成
        ensure_dir(os.path.dirname(USERS_FILE))
        
        with open(USERS_FILE, 'w') as f:
            json.dump(user_info, f)
        
        if user_info['pass'] == hash(password):
            return jsonify({
                "status": "success",
                "message": "ログイン成功"
            }), 201
        else:
            return jsonify({
                "status": "error",
                "message": "パスワードエラー"
            }), 403
    except Exception as e:
        return jsonify({
            "status": "error",
            "message": f"ログイン処理エラー: {str(e)}"
        }), 500

@app.route('/qr/send', methods=['POST'])
def send_qr():
    """QR コード送信処理"""
    data = request.get_json() or {}
    
    try:
        content = data.get('content', '')
        
        if not content:
            return jsonify({
                "status": "error",
                "message": "内容が必要です"
            }), 400
        
        # QR コード生成と保存
        qr_image = generate_qr_code(content)
        
        result_file = os.path.join(QUOTES_DIR, 'qr.png')
        ensure_dir(os.path.dirname(result_file))
        qr_image.save(result_file)
        
        return jsonify({
            "status": "success",
            "message": "QR コード生成成功",
            "file": result_file,
            "time": datetime.now().isoformat()
        })
    except Exception as e:
        return jsonify({
            "status": "error",
            "message": f"QR 生成エラー: {str(e)}"
        }), 500

@app.route('/qr/delete', methods=['DELETE'])
def delete_qr():
    """QR コード削除処理"""
    
    try:
        qr_file = os.path.join(QUOTES_DIR, 'qr.png')
        
        # Non.png の存在チェック
        non_png_exists = os.path.exists(os.path.join(QUOTES_DIR, 'Non.png'))
        
        if non_png_exists:
            return jsonify({
                "status": "error",
                "message": "非公式ファイル（Non.png）の削除は行いません"
            }), 403
        
        # QR コードが存在するかチェック
        qr_exists = os.path.exists(qr_file)
        
        if not qr_exists:
            return jsonify({
                "status": "error",
                "message": "QR コードファイルが見つかりません"
            }), 404
        
        # 削除処理
        if delete_qr_file(force=True):
            return jsonify({
                "status": "success",
                "message": "QR コード削除成功"
            })
        else:
            return jsonify({
                "status": "error",
                "message": "QR コード削除失敗（強制モード以外）"
            }), 500
    
    except Exception as e:
        return jsonify({
            "status": "error",
            "message": f"QR 削除処理エラー: {str(e)}"
        }), 500

@app.route('/qr/check', methods=['GET'])
def check_qr():
    """QR コード状態確認"""
    
    try:
        qr_exists = os.path.exists(os.path.join(QUOTES_DIR, 'qr.png'))
        
        if not qr_exists:
            return jsonify({
                "status": "error",
                "message": "QR コードファイルが存在しません"
            })
