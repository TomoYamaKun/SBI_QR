#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""server.py - SBI QR 統合サーバ（Flask API + PNG監視 + クライアント配信）"""

import base64
import hashlib
import json
import logging
import os
import sys
import threading
import time
import uuid
from dataclasses import dataclass, asdict
from datetime import datetime
from pathlib import Path
from typing import Dict, List, Optional, Set

import qrcode
from flask import Flask, jsonify, request, send_from_directory
from PIL import Image

try:
    from watchdog.events import FileSystemEventHandler
    from watchdog.observers import Observer
except Exception:
    FileSystemEventHandler = object  # type: ignore
    Observer = None

try:
    import cv2  # type: ignore
except Exception:
    cv2 = None

try:
    from pyzbar.pyzbar import decode as decode_qr  # type: ignore
except Exception:
    decode_qr = None


# --------------------------- 設定 ---------------------------
CONFIG_FILE = os.getenv("SBI_QR_CONFIG_FILE", "config.json")
USERS_FILE = os.getenv("SBI_QR_USERS_FILE", "users.json")
QR_DATA_FILE = os.getenv("SBI_QR_DATA_FILE", "qr_data.json")
QUOTES_DIR = os.getenv("SBI_QR_QUOTES_DIR", "quotes")
WATCH_DIR = Path(
    os.getenv("SBI_QR_WATCH_DIR")
    or os.getenv("SBI_QR_DATA_DIR")
    or QUOTES_DIR
).resolve()

HOST = os.getenv("SBI_QR_HOST", "0.0.0.0")
PORT = int(os.getenv("PORT", os.getenv("SBI_QR_PORT", "5000")))
POLL_INTERVAL_SEC = float(os.getenv("SBI_QR_POLL_INTERVAL", "1.0"))
CLIENT_TIMEOUT_SEC = float(os.getenv("SBI_QR_CLIENT_TIMEOUT", "30.0"))

WATCH_DIR.mkdir(parents=True, exist_ok=True)
Path(QUOTES_DIR).mkdir(parents=True, exist_ok=True)


def ensure_dir(path: str) -> bool:
    """ディレクトリが存在しない場合は作成"""
    if not path:
        return False
    if not os.path.exists(path):
        os.makedirs(path, exist_ok=True)
        return True
    return False


def load_config() -> tuple[str, str]:
    """設定ファイルから読み込む"""
    global USERS_FILE, QR_DATA_FILE
    if os.path.exists(CONFIG_FILE):
        with open(CONFIG_FILE, "r", encoding="utf-8") as f:
            config = json.load(f)
        USERS_FILE = config.get("users_file", USERS_FILE)
        QR_DATA_FILE = config.get("qr_data_file", QR_DATA_FILE)
    return USERS_FILE, QR_DATA_FILE


def save_config() -> None:
    """設定ファイルに保存"""
    ensure_dir(os.path.dirname(CONFIG_FILE))
    with open(CONFIG_FILE, "w", encoding="utf-8") as f:
        json.dump(
            {
                "users_file": USERS_FILE,
                "qr_data_file": QR_DATA_FILE,
            },
            f,
            ensure_ascii=False,
            indent=2,
        )


def compute_sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def is_file_stable(path: Path, wait_sec: float = 0.25) -> bool:
    try:
        s1 = path.stat().st_size
        time.sleep(wait_sec)
        s2 = path.stat().st_size
        return s1 > 0 and s1 == s2
    except OSError:
        return False


def decode_qr_payloads(path: Path) -> List[str]:
    payloads: List[str] = []
    if cv2 is not None and decode_qr is not None:
        try:
            img = cv2.imread(str(path))
            if img is not None:
                for obj in decode_qr(img):
                    text = obj.data.decode("utf-8", errors="replace")
                    if text not in payloads:
                        payloads.append(text)
        except Exception:
            pass
    elif cv2 is not None:
        try:
            img = cv2.imread(str(path))
            if img is not None:
                detector = cv2.QRCodeDetector()
                data, _, _ = detector.detectAndDecode(img)
                if data:
                    payloads.append(data)
        except Exception:
            pass
    return payloads


@dataclass
class QrEvent:
    event_id: str
    filename: str
    file_path: str
    sha256: str
    file_size: int
    detected_at: str
    qr_payloads: List[str]
    download_url: str
    base64_url: str


class ClientRegistry:
    """接続中Androidクライアントと未送信PNGイベントの管理"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._clients: Dict[str, dict] = {}
        self._events: List[QrEvent] = []
        self._delivered: Dict[str, Set[str]] = {}

    def register_or_heartbeat(self, client_id: str, device_name: str = "") -> dict:
        now = time.time()
        with self._lock:
            if client_id not in self._clients:
                self._clients[client_id] = {
                    "client_id": client_id,
                    "device_name": device_name,
                    "connected_at": now,
                    "last_seen": now,
                }
                self._delivered.setdefault(client_id, set())
            else:
                self._clients[client_id]["last_seen"] = now
                if device_name:
                    self._clients[client_id]["device_name"] = device_name
            return dict(self._clients[client_id])

    def active_clients(self) -> List[dict]:
        now = time.time()
        with self._lock:
            return [
                dict(info)
                for info in self._clients.values()
                if (now - info["last_seen"]) <= CLIENT_TIMEOUT_SEC
            ]

    def add_event(self, event: QrEvent) -> None:
        with self._lock:
            self._events.append(event)
            if len(self._events) > 200:
                self._events = self._events[-200:]

    def poll_events(self, client_id: str, device_name: str = "") -> List[dict]:
        now = time.time()
        with self._lock:
            self.register_or_heartbeat(client_id, device_name)
            seen = self._delivered.setdefault(client_id, set())
            pending: List[dict] = []
            for ev in self._events:
                if ev.event_id not in seen:
                    seen.add(ev.event_id)
                    item = asdict(ev)
                    item["server_time"] = now
                    pending.append(item)
            return pending

    def ack_event(self, client_id: str, event_id: str) -> None:
        with self._lock:
            self._delivered.setdefault(client_id, set()).add(event_id)


registry = ClientRegistry()


class Login:
    def __init__(self, auth_type: str = "session"):
        self.auth_type = auth_type

    def check_login(self):
        """ログイン状態を確認"""
        try:
            token = request.cookies.get("auth_token")
            expected = (
                "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9."
                "eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDAyfQ."
                "SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
            )
            if not token or token != expected:
                return False, None
            user_path = f"{USERS_FILE}.{self.auth_type}"
            if not os.path.exists(user_path):
                return False, "User auth file not found"
            with open(user_path, "r", encoding="utf-8") as f:
                user_info = json.load(f)
            return True, user_info
        except Exception as e:
            return False, f"Error: {str(e)}"


class QRHandler:
    """QRコード生成・ファイル操作・フォルダ監視管理"""

    def __init__(self, watch_dir: Path = WATCH_DIR):
        self.config_file = CONFIG_FILE
        self.users_file = USERS_FILE
        self.qr_data_file = QR_DATA_FILE
        self.watch_dir = watch_dir
        self.watch_dir.mkdir(parents=True, exist_ok=True)
        self._known_hashes: Dict[str, str] = {}
        self._lock = threading.Lock()

    @staticmethod
    def build_qr_image(content: str) -> Image.Image:
        qr = qrcode.QRCode(version=1, box_size=5, border=4)
        qr.add_data(content)
        qr.make(fit=True)
        return qr.make_image(fill_color="black", back_color="white").convert("RGB")

    def generate_qr_code(self, content: str, output_path: Optional[Path] = None) -> Path:
        target = output_path or (self.watch_dir / "qr.png")
        target.parent.mkdir(parents=True, exist_ok=True)
        img = self.build_qr_image(content)
        img.save(str(target), format="PNG")
        return target

    def scan_files(self) -> List[dict]:
        files: List[dict] = []
        for p in sorted(self.watch_dir.glob("*.png")):
            if not p.is_file():
                continue
            try:
                st = p.stat()
                dt = datetime.fromtimestamp(st.st_mtime)
                files.append(
                    {
                        "path": str(p),
                        "date": dt.strftime("%Y-%m-%d"),
                        "filename": p.name,
                        "size": st.st_size,
                        "file_size": st.st_size,
                    }
                )
            except OSError:
                continue
        files.sort(key=lambda x: x["date"])
        return files

    def get_file_base64(self, path: Path) -> Optional[str]:
        try:
            return base64.b64encode(path.read_bytes()).decode("utf-8")
        except OSError:
            return None

    def delete_file(self, path: Path, force: bool = False) -> bool:
        try:
            if not path.exists():
                return False
            if not force and not path.is_file():
                return False
            path.unlink()
            with self._lock:
                self._known_hashes.pop(path.name, None)
            return True
        except OSError:
            return False

    def seed_existing_files(self) -> None:
        with self._lock:
            for p in sorted(self.watch_dir.glob("*.png")):
                if p.is_file() and is_file_stable(p, wait_sec=0.05):
                    self._known_hashes[p.name] = compute_sha256(p)

    def process_png_if_changed(self, path: Path) -> Optional[QrEvent]:
        if not path.exists() or not path.is_file() or path.suffix.lower() != ".png":
            return None
        if not is_file_stable(path):
            return None

        digest = compute_sha256(path)
        with self._lock:
            if self._known_hashes.get(path.name) == digest:
                return None
            self._known_hashes[path.name] = digest

        size = path.stat().st_size
        payloads = decode_qr_payloads(path)
        event = QrEvent(
            event_id=str(uuid.uuid4()),
            filename=path.name,
            file_path=str(path),
            sha256=digest,
            file_size=size,
            detected_at=datetime.now().isoformat(),
            qr_payloads=payloads,
            download_url=f"/files/{path.name}",
            base64_url=f"/api/files/{path.name}/base64",
        )
        registry.add_event(event)
        return event


qr_handler = QRHandler(WATCH_DIR)


class PngWatchHandler(FileSystemEventHandler):
    def _handle_path(self, raw_path: str) -> None:
        p = Path(raw_path)
        if p.suffix.lower() == ".png":
            qr_handler.process_png_if_changed(p)

    def on_created(self, event):
        if not event.is_directory:
            self._handle_path(event.src_path)

    def on_modified(self, event):
        if not event.is_directory:
            self._handle_path(event.src_path)

    def on_moved(self, event):
        if not event.is_directory:
            self._handle_path(event.dest_path)


def watch_png_loop(stop_event: threading.Event) -> None:
    qr_handler.seed_existing_files()

    observer = None
    if Observer is not None:
        try:
            observer = Observer()
            observer.schedule(PngWatchHandler(), str(WATCH_DIR), recursive=False)
            observer.start()
        except Exception:
            observer = None

    try:
        while not stop_event.is_set():
            try:
                for p in sorted(WATCH_DIR.glob("*.png")):
                    qr_handler.process_png_if_changed(p)
            except Exception:
                pass
            stop_event.wait(POLL_INTERVAL_SEC)
    finally:
        if observer is not None:
            try:
                observer.stop()
                observer.join(timeout=2.0)
            except Exception:
                pass


def setup_app() -> Flask:
    """Flask アプリケーションの設定とルート登録"""
    load_config()
    app = Flask(__name__)
    app.config["JSON_AS_ASCII"] = False
    app.config["SECRET_KEY"] = os.getenv("SECRET_KEY", "your-secret-key-change-me")
    app.config["DEBUG"] = str(os.getenv("DEBUG", "false")).lower() in ("1", "true", "yes")
    app.config["TESTING"] = str(os.getenv("TESTING", "false")).lower() in ("1", "true", "yes")

    @app.errorhandler(404)
    def page_not_found(error):
        return jsonify({"error": "ページが見つかりませんでした"}), 404

    @app.errorhandler(500)
    def internal_error(error):
        return jsonify({"error": "内部サーバーエラーが発生しました"}), 500

    @app.get("/")
    def index():
        return jsonify(
            {
                "status": "ok",
                "service": "SBI QR Server",
                "watch_dir": str(WATCH_DIR),
                "active_clients": len(registry.active_clients()),
            }
        )

    @app.get("/health")
    def health():
        return jsonify(
            {
                "status": "ok",
                "watch_dir": str(WATCH_DIR),
                "active_clients": len(registry.active_clients()),
            }
        )

    @app.post("/login")
    def login():
        """ログイン処理"""
        data = request.get_json(silent=True) or {}
        username = str(data.get("username") or "").strip()
        password = str(data.get("password") or "").strip()

        if not username or not password:
            return jsonify({"status": "error", "message
