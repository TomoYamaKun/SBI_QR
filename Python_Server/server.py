#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SBI QR
Folder: server
File: server.py
Version: 1.00-20S

SBI QR 統合サーバ（HTTPS API + PNGフォルダ監視 + FIFO配信 + ACK管理）
Androidアプリ（v1.00-20 基準）の /api/login, /api/qr/next, /api/{qr_id}/processed に適合。
"""

from __future__ import annotations

import base64
import hashlib
import ipaddress
import json
import logging
import os
import secrets
import ssl
import subprocess
import sys
import threading
import time
import uuid
from collections import deque
from dataclasses import dataclass, asdict
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Deque, Dict, List, Optional, Tuple

from flask import Flask, jsonify, request, send_from_directory
from PIL import Image
import qrcode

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

try:
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import rsa
    from cryptography.x509.oid import NameOID
    HAS_CRYPTOGRAPHY = True
except Exception:
    HAS_CRYPTOGRAPHY = False


# --------------------------- 設定 ---------------------------
BASE_DIR = Path(__file__).resolve().parent
CONFIG_FILE = os.getenv("SBI_QR_CONFIG_FILE", str(BASE_DIR / "config.json"))
USERS_FILE = os.getenv("SBI_QR_USERS_FILE", str(BASE_DIR / "users.json"))
QR_DATA_FILE = os.getenv("SBI_QR_DATA_FILE", str(BASE_DIR / "qr_data.json"))
QUOTES_DIR = os.getenv("SBI_QR_QUOTES_DIR", str(BASE_DIR / "quotes"))
WATCH_DIR = Path(
    os.getenv("SBI_QR_WATCH_DIR")
    or os.getenv("SBI_QR_DATA_DIR")
    or QUOTES_DIR
).resolve()

TLS_DIR = Path(os.getenv("SBI_QR_TLS_DIR", str(BASE_DIR / "tls"))).resolve()
CERT_FILE = Path(os.getenv("SBI_QR_CERT_FILE", str(TLS_DIR / "server.crt"))).resolve()
KEY_FILE = Path(os.getenv("SBI_QR_KEY_FILE", str(TLS_DIR / "server.key"))).resolve()

HOST = os.getenv("SBI_QR_HOST", "0.0.0.0")
PORT = int(os.getenv("SBI_QR_PORT", os.getenv("PORT", "7605")))
USE_HTTPS = str(os.getenv("SBI_QR_HTTPS", "true")).lower() in ("1", "true", "yes", "on")

POLL_INTERVAL_SEC = float(os.getenv("SBI_QR_POLL_INTERVAL", "1.0"))
DEFAULT_LONG_POLL_SEC = int(os.getenv("SBI_QR_LONG_POLL_SEC", "25"))
CLIENT_TIMEOUT_SEC = float(os.getenv("SBI_QR_CLIENT_TIMEOUT", "30.0"))
TOKEN_TTL_SEC = int(os.getenv("SBI_QR_TOKEN_TTL_SEC", "86400"))

DEFAULT_USERNAME = os.getenv("SBI_QR_DEFAULT_USER", "admin")
DEFAULT_PASSWORD = os.getenv("SBI_QR_DEFAULT_PASSWORD", "admin123")

WATCH_DIR.mkdir(parents=True, exist_ok=True)
Path(QUOTES_DIR).mkdir(parents=True, exist_ok=True)
TLS_DIR.mkdir(parents=True, exist_ok=True)

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(message)s",
)
logger = logging.getLogger("sbi_qr_server")


def ensure_dir(path: str) -> bool:
    if not path:
        return False
    if not os.path.exists(path):
        os.makedirs(path, exist_ok=True)
        return True
    return False


def load_config() -> tuple[str, str]:
    global USERS_FILE, QR_DATA_FILE
    if os.path.exists(CONFIG_FILE):
        try:
            with open(CONFIG_FILE, "r", encoding="utf-8") as f:
                config = json.load(f)
            USERS_FILE = config.get("users_file", USERS_FILE)
            QR_DATA_FILE = config.get("qr_data_file", QR_DATA_FILE)
        except Exception as exc:
            logger.warning("設定ファイル読み込み失敗: %s", exc)
    return USERS_FILE, QR_DATA_FILE


def save_config() -> None:
    parent = os.path.dirname(CONFIG_FILE)
    if parent:
        ensure_dir(parent)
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


def _hash_password(password: str, salt: Optional[str] = None) -> str:
    actual_salt = salt or secrets.token_hex(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), actual_salt.encode("utf-8"), 100_000).hex()
    return f"{actual_salt}${digest}"


def _verify_password(password: str, stored_hash: str) -> bool:
    if "$" not in stored_hash:
        return secrets.compare_digest(password, stored_hash)
    salt, expected_hex = stored_hash.split("$", 1)
    actual_hex = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt.encode("utf-8"), 100_000).hex()
    return secrets.compare_digest(actual_hex, expected_hex)


class AuthStore:
    """ユーザー認証とBearerトークン管理"""

    def __init__(self, users_file: str) -> None:
        self.users_file = Path(users_file)
        self._lock = threading.Lock()
        self._tokens: Dict[str, dict] = {}
        self._ensure_users_file()

    def _ensure_users_file(self) -> None:
        if self.users_file.exists():
            return
        parent = self.users_file.parent
        if parent and str(parent) not in ("", "."):
            parent.mkdir(parents=True, exist_ok=True)
        default_doc = {
            "users": [
                {
                    "username": DEFAULT_USERNAME,
                    "password_hash": _hash_password(DEFAULT_PASSWORD),
                    "role": "operator",
                }
            ]
        }
        self.users_file.write_text(json.dumps(default_doc, ensure_ascii=False, indent=2), encoding="utf-8")
        logger.info("初期ユーザーファイルを生成しました: %s (user=%s)", self.users_file, DEFAULT_USERNAME)

    def authenticate(self, username: str, password: str) -> Optional[Tuple[str, float]]:
        with self._lock:
            self._ensure_users_file()
            try:
                raw = json.loads(self.users_file.read_text(encoding="utf-8"))
            except Exception as exc:
                logger.error("ユーザーファイル読み込みエラー: %s", exc)
                return None

            users = raw.get("users") if isinstance(raw, dict) else None
            if not isinstance(users, list):
                return None

            matched = None
            for u in users:
                if str(u.get("username") or "") == username:
                    matched = u
                    break

            if matched is None:
                return None

            stored_hash = str(matched.get("password_hash") or matched.get("password") or "")
            if not stored_hash or not _verify_password(password, stored_hash):
                return None

            now = time.time()
            expires_at = now + TOKEN_TTL_SEC
            token = secrets.token_urlsafe(32)
            self._tokens[token] = {
                "username": username,
                "created_at": now,
                "expires_at": expires_at,
            }
            return token, expires_at

    def validate_token(self, token: Optional[str]) -> Optional[dict]:
        if not token:
            return None
        with self._lock:
            info = self._tokens.get(token)
            if not info:
                return None
            if time.time() > info["expires_at"]:
                self._tokens.pop(token, None)
                return None
            return dict(info)

    def revoke_token(self, token: Optional[str]) -> bool:
        if not token:
            return False
        with self._lock:
            return self._tokens.pop(token, None) is not None


@dataclass
class QrEvent:
    qr_id: str
    filename: str
    file_path: str
    sha256: str
    file_size: int
    detected_at: str
    qr_payloads: List[str]
    download_url: str
    base64_url: str
    status: str = "pending"  # pending | leased | processed
    leased_to: Optional[str] = None
    leased_at: Optional[float] = None
    processed_at: Optional[str] = None


class ClientRegistry:
    """接続中クライアントとFIFO未処理QRキューの管理"""

    def __init__(self, state_file: Optional[Path] = None) -> None:
        self._lock = threading.Lock()
        self._condition = threading.Condition(self._lock)
        self._clients: Dict[str, dict] = {}
        self._events_by_id: Dict[str, QrEvent] = {}
        self._fifo_queue: Deque[str] = deque()
        self._state_file = state_file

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

    def add_event(self, event: QrEvent) -> bool:
        with self._condition:
            existing = self._events_by_id.get(event.qr_id)
            if existing is not None:
                if existing.sha256 == event.sha256 and existing.status != "processed":
                    return False
            self._events_by_id[event.qr_id] = event
            if event.qr_id not in self._fifo_queue:
                self._fifo_queue.append(event.qr_id)
            self._condition.notify_all()
            return True

    def _requeue_expired_leases_locked(self, now: float, lease_timeout_sec: float = 120.0) -> None:
        for qid in list(self._fifo_queue):
            ev = self._events_by_id.get(qid)
            if ev is None:
                continue
            if ev.status == "leased" and ev.leased_at is not None and (now - ev.leased_at) > lease_timeout_sec:
                ev.status = "pending"
                ev.leased_to = None
                ev.leased_at = None

    def _next_pending_event_locked(self) -> Optional[QrEvent]:
        for qid in self._fifo_queue:
            ev = self._events_by_id.get(qid)
            if ev is not None and ev.status == "pending":
                return ev
        return None

    def acquire_next_qr_long_poll(
        self,
        client_id: str,
        timeout_sec: int = DEFAULT_LONG_POLL_SEC,
        device_name: str = "",
    ) -> Optional[dict]:
        deadline = time.time() + max(1, min(timeout_sec, 60))
        with self._condition:
            while True:
                now = time.time()
                self.register_or_heartbeat(client_id, device_name)
                self._requeue_expired_leases_locked(now)

                ev = self._next_pending_event_locked()
                if ev is not None:
                    file_path = Path(ev.file_path)
                    if not file_path.exists() or not file_path.is_file():
                        ev.status = "processed"
                        ev.processed_at = datetime.now(timezone.utc).isoformat()
                        continue

                    try:
                        raw_bytes = file_path.read_bytes()
                    except OSError:
                        continue

                    ev.status = "leased"
                    ev.leased_to = client_id
                    ev.leased_at = now

                    payload = asdict(ev)
                    payload["image_base64"] = base64.b64encode(raw_bytes).decode("utf-8")
                    payload["server_time"] = now
                    return payload

                remaining = deadline - time.time()
                if remaining <= 0:
                    return None
                self._condition.wait(timeout=min(remaining, 1.0))

    def ack_processed(self, qr_id: str, client_id: str = "") -> Tuple[bool, str, Optional[QrEvent]]:
        with self._condition:
            ev = self._events_by_id.get(qr_id)
            if ev is None:
                return False, "指定された qr_id が見つかりません", None

            ev.status = "processed"
            ev.processed_at = datetime.now(timezone.utc).isoformat()
            ev.leased_to = client_id or ev.leased_to
            self._condition.notify_all()
            return True, "処理済み（ACK）を確定しました", ev

    def summary_counts(self) -> dict:
        with self._lock:
            pending = sum(1 for e in self._events_by_id.values() if e.status == "pending")
            leased = sum(1 for e in self._events_by_id.values() if e.status == "leased")
            processed = sum(1 for e in self._events_by_id.values() if e.status == "processed")
            return {
                "total": len(self._events_by_id),
                "pending": pending,
                "leased": leased,
                "processed": processed,
            }


registry = ClientRegistry(Path(QR_DATA_FILE))
auth_store = AuthStore(USERS_FILE)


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
        for p in sorted(self.watch_dir.glob("*.png"), key=lambda x: x.stat().st_mtime if x.exists() else 0):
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
        # ファイル名＋ハッシュ先頭8桁を安定IDとし、重複キュー投入を防ぐ
        qr_id = f"{path.stem}_{digest[:8]}"
        event = QrEvent(
            qr_id=qr_id,
            filename=path.name,
            file_path=str(path),
            sha256=digest,
            file_size=size,
            detected_at=datetime.now().isoformat(),
            qr_payloads=payloads,
            download_url=f"/files/{path.name}",
            base64_url=f"/api/files/{path.name}/base64",
            status="pending",
        )
        added = registry.add_event(event)
        if added:
            logger.info("新規QRキュー登録: qr_id=%s file=%s", qr_id, path.name)
        return event if added else None

    def scan_and_enqueue_all(self) -> None:
        try:
            png_files = sorted(
                [p for p in self.watch_dir.glob("*.png") if p.is_file()],
                key=lambda p: p.stat().st_mtime,
            )
            for p in png_files:
                self.process_png_if_changed(p)
        except Exception as exc:
            logger.warning("PNGスキャン中に例外発生: %s", exc)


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
    qr_handler.scan_and_enqueue_all()

    observer = None
    if Observer is not None:
        try:
            observer = Observer()
            observer.schedule(PngWatchHandler(), str(WATCH_DIR), recursive=False)
            observer.start()
        except Exception as exc:
            logger.warning("watchdog Observer 起動失敗（ポーリングへフォールバック）: %s", exc)
            observer = None

    try:
        while not stop_event.is_set():
            qr_handler.scan_and_enqueue_all()
            stop_event.wait(POLL_INTERVAL_SEC)
    finally:
        if observer is not None:
            try:
                observer.stop()
                observer.join(timeout=2.0)
            except Exception:
                pass


def _extract_bearer_token() -> Optional[str]:
    auth_header = request.headers.get("Authorization", "")
    if auth_header.lower().startswith("bearer "):
        token = auth_header[7:].strip()
        if token:
            return token
    cookie_token = request.cookies.get("auth_token")
    if cookie_token:
        return cookie_token.strip()
    return None


def _require_auth() -> Tuple[Optional[dict], Optional[tuple]]:
    token = _extract_bearer_token()
    info = auth_store.validate_token(token)
    if info is None:
        return None, (jsonify({"success": False, "error": "認証が無効または期限切れです"}), 401)
    return info, None


def ensure_self_signed_cert(cert_path: Path, key_path: Path) -> Tuple[Path, Path]:
    """証明書・秘密鍵が存在しない場合に自己署名証明書を生成する"""
    if cert_path.exists() and key_path.exists():
        return cert_path, key_path

    cert_path.parent.mkdir(parents=True, exist_ok=True)
    key_path.parent.mkdir(parents=True, exist_ok=True)

    if HAS_CRYPTOGRAPHY:
        key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        subject = issuer = x509.Name(
            [
                x509.NameAttribute(NameOID.COUNTRY_NAME, "JP"),
                x509.NameAttribute(NameOID.ORGANIZATION_NAME, "SBI QR Server"),
                x509.NameAttribute(NameOID.COMMON_NAME, "localhost"),
            ]
        )
        san_entries = [
            x509.DNSName("localhost"),
            x509.IPAddress(ipaddress.IPv4Address("127.0.0.1")),
        ]
        cert = (
            x509.CertificateBuilder()
            .subject_name(subject)
            .issuer_name(issuer)
            .public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(datetime.now(timezone.utc) - timedelta(days=1))
            .not_valid_after(datetime.now(timezone.utc) + timedelta(days=3650))
            .add_extension(x509.SubjectAlternativeName(san_entries), critical=False)
            .sign(key, hashes.SHA256())
        )
        key_path.write_bytes(
            key.private_bytes(
                encoding=serialization.Encoding.PEM,
                format=serialization.PrivateFormat.TraditionalOpenSSL,
                encryption_algorithm=serialization.NoEncryption(),
            )
        )
        cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
        logger.info("自己署名TLS証明書を生成しました: cert=%s key=%s", cert_path, key_path)
        return cert_path, key_path

    # cryptography 未導入時の openssl フォールバック
    try:
        subprocess.run(
            [
                "openssl",
                "req",
                "-x509",
                "-newkey",
                "rsa:2048",
                "-keyout",
                str(key_path),
                "-out",
                str(cert_path),
                "-days",
                "3650",
                "-nodes",
                "-subj",
                "/C=JP/O=SBI QR Server/CN=localhost",
            ],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        logger.info("OpenSSL で自己署名TLS証明書を生成しました: cert=%s key=%s", cert_path, key_path)
        return cert_path, key_path
    except Exception as exc:
        raise RuntimeError(
            f"TLS証明書を生成できませんでした（cryptography または openssl が必要です）: {exc}"
        ) from exc


def setup_app() -> Flask:
    """Flask アプリケーションの設定とルート登録"""
    load_config()
    auth_store.users_file = Path(USERS_FILE)
    auth_store._ensure_users_file()

    app = Flask(__name__)
    app.config["JSON_AS_ASCII"] = False
    app.config["SECRET_KEY"] = os.getenv("SECRET_KEY", "sbi-qr-server-secret-key")
    app.config["DEBUG"] = str(os.getenv("DEBUG", "false")).lower() in ("1", "true", "yes")
    app.config["TESTING"] = str(os.getenv("TESTING", "false")).lower() in ("1", "true", "yes")

    @app.errorhandler(404)
    def page_not_found(error):
        return jsonify({"success": False, "error": "ページが見つかりませんでした"}), 404

    @app.errorhandler(500)
    def internal_error(error):
        return jsonify({"success": False, "error": "内部サーバーエラーが発生しました"}), 500

    @app.get("/")
    @app.get("/health")
    def health():
        return jsonify(
            {
                "success": True,
                "status": "ok",
                "service": "SBI QR Server",
                "version": "1.00-20S",
                "watch_dir": str(WATCH_DIR),
                "active_clients": len(registry.active_clients()),
                "queue": registry.summary_counts(),
            }
        )

    @app.post("/api/login")
    def api_login():
        """Bearerトークン発行ログイン"""
        data = request.get_json(silent=True) or {}
        username = str(data.get("username") or "").strip()
        password = str(data.get("password") or "").strip()

        if not username or not password:
            return jsonify({"success": False, "error": "ユーザー名とパスワードは必須です"}), 400

        issued = auth_store.authenticate(username, password)
        if issued is None:
            logger.warning("認証失敗: username=%s", username)
            return jsonify({"success": False, "error": "ユーザー名またはパスワードが正しくありません"}), 401

        token, expires_at = issued
        logger.info("認証成功: username=%s", username)
        return jsonify(
            {
                "success": True,
                "token": token,
                "expires_at": int(expires_at),
            }
        )

    @app.post("/api/logout")
    def api_logout():
        """Bearerトークン失効"""
        info, err = _require_auth()
        if err is not None:
            return err
        token = _extract_bearer_token()
        auth_store.revoke_token(token)
        logger.info("ログアウト: username=%s", info.get("username") if info else "")
        return jsonify({"success": True})

    @app.get("/api/qr/next")
    def api_qr_next():
        """FIFO順で次の未処理QRをロングポーリング取得"""
        info, err = _require_auth()
        if err is not None:
            return err

        client_id = str(request.args.get("client_id") or info.get("username") or "android-client").strip()
        device_name = str(request.args.get("device_name") or "").strip()
        timeout_raw = request.args.get("timeout", str(DEFAULT_LONG_POLL_SEC))
        try:
            timeout_sec = int(float(timeout_raw))
        except ValueError:
            timeout_sec = DEFAULT_LONG_POLL_SEC

        qr_handler.scan_and_enqueue_all()
        item = registry.acquire_next_qr_long_poll(
            client_id=client_id,
            timeout_sec=timeout_sec,
            device_name=device_name,
        )
        if item is None:
            return jsonify(
                {
                    "success": True,
                    "has_qr": False,
                }
            )

        return jsonify(
            {
                "success": True,
                "has_qr": True,
                "qr_id": item["qr_id"],
                "filename": item["filename"],
                "sha256": item["sha256"],
                "file_size": item["file_size"],
                "detected_at": item["detected_at"],
                "qr_payloads": item["qr_payloads"],
                "image_base64": item["image_base64"],
                "server_time": item["server_time"],
            }
        )

    @app.post("/api/<qr_id>/processed")
    @app.post("/api/qr/<qr_id>/processed")
    def api_qr_processed(qr_id: str):
        """処理済み通知（ACK）を受理する"""
        info, err = _require_auth()
        if err is not None:
            return err

        body = request.get_json(silent=True) or {}
        target_qr_id = str(body.get("qr_id") or qr_id).strip()
        client_id = str(body.get("client_id") or info.get("username") or "android-client").strip()

        ok, message, ev = registry.ack_processed(target_qr_id, client_id)
        if not ok or ev is None:
            return jsonify({"success": False, "processed": False, "error": message}), 404

        logger.info("QR ACK受理: qr_id=%s file=%s client=%s", ev.qr_id, ev.filename, client_id)
        return jsonify(
            {
                "success": True,
                "processed": True,
                "qr_id": ev.qr_id,
                "processed_at": ev.processed_at,
            }
        )

    @app.get("/api/files/<filename>/base64")
    def api_file_base64(filename: str):
        _, err = _require_auth()
        if err is not None:
            return err
        safe_name = Path(filename).name
        target = WATCH_DIR / safe_name
        if not target.exists() or not target.is_file():
            return jsonify({"success": False, "error": "ファイルが見つかりません"}), 404
        b64 = qr_handler.get_file_base64(target)
        if b64 is None:
            return jsonify({"success": False, "error": "読み込みに失敗しました"}), 500
        return jsonify({"success": True, "filename": safe_name, "image_base64": b64})

    @app.get("/files/<filename>")
    def download_file(filename: str):
        _, err = _require_auth()
        if err is not None:
            return err
        safe_name = Path(filename).name
        return send_from_directory(str(WATCH_DIR), safe_name, as_attachment=False)

    return app


def main() -> None:
    stop_event = threading.Event()
    watcher_thread = threading.Thread(
        target=watch_png_loop,
        args=(stop_event,),
        name="PngWatcherThread",
        daemon=True,
    )
    watcher_thread.start()

    app = setup_app()
    ssl_context = None
    if USE_HTTPS:
        cert_path, key_path = ensure_self_signed_cert(CERT_FILE, KEY_FILE)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(certfile=str(cert_path), keyfile=str(key_path))
        ssl_context = ctx

    scheme = "https" if USE_HTTPS else "http"
    logger.info(
        "SBI QR Server 1.00-20S 起動: %s://%s:%d (watch_dir=%s)",
        scheme,
        HOST,
        PORT,
        WATCH_DIR,
    )

    try:
        app.run(
            host=HOST,
            port=PORT,
            ssl_context=ssl_context,
            threaded=True,
            use_reloader=False,
        )
    finally:
        stop_event.set()
        watcher_thread.join(timeout=3.0)


if __name__ == "__main__":
    main()
