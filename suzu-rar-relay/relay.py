#!/usr/bin/env python3
"""
SuzuDownloader PC/Laptop RAR Companion Relay Server (Zero external dependencies - Python 3 stdlib)

Fitur v2 (True On-the-Fly Streaming + Persistent Keep-Alive):
- Auto-Discovery UDP (port 48765): HP Android otomatis menemukan PC di Wi-Fi lokal tanpa ketik IP.
- True On-the-Fly Streaming via native libarchive (Windows 11 archiveint.dll / Linux libarchive.so):
  dekompresi langsung berjalan sejak potongan pertama (~512 KB -> 2-4 detik langsung putar pada
  mode Instant-Start MKV, tanpa menunggu 100% unduhan selesai dan tanpa file .rar sementara!).
- Persistent HTTP/HTTPS Keep-Alive Connection Pool (4 worker paralel × 2 MB sliding window):
  memakai ulang koneksi TCP+TLS ke Google Drive tanpa mengulang ratusan TLS handshake.
- Virtual Mini-RAR4/RAR5 Slicing untuk arsip non-solid: episode ke-N hanya mengunduh byte episode ke-N.
- Fallback otomatis ke UnRAR.exe / 7z.exe bila libarchive tidak tersedia di sistem.
"""

import argparse
import base64
import concurrent.futures
import ctypes
import hmac
import http.client
import http.server
import json
import os
import re
import secrets
import shutil
import socket
import socketserver
import ssl
import struct
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import webbrowser
import zlib
from pathlib import Path

DISCOVERY_UDP_PORT = 48765
DEFAULT_HTTP_PORT = 8765
DISCOVERY_MAGIC = b"SUZU_RAR_RELAY_DISCOVER_V1"
PREFETCH_WORKERS = 4
PREFETCH_WINDOW_CHUNKS = 6
FIRST_CHUNK_SIZE = 512 * 1024        # 512 KB pertama agar start video super instan
CHUNK_SIZE = 2 * 1024 * 1024         # 2 MB per chunk paralel (4 worker × Keep-Alive)
RING_CAPACITY = 256 * 1024           # 256 KB backward-seek ring buffer di RAM
IDLE_SESSION_TTL_SEC = 1800          # Auto-hapus cache PC setelah 30 menit idle (hanya saat tidak ada stream aktif)
DESKTOP_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)


_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

from cast_manager import (
    CAST_WEB_PLAYER_HTML,
    CastManager,
    proxy_cast_stream,
)
from dashboard import DASHBOARD_HTML
from pc_transfer import (
    PcFileTransferManager,
    default_pc_save_dir,
)
from rar_engine import (
    RelaySession,
    detect_cli_extractor,
    list_remote_archive_entries,
    load_native_libarchive,
    parse_range,
)

class RelayManager:
    def __init__(
        self,
        cache_dir: Path,
        http_port: int,
        mpv_path: str = "",
        vlc_path: str = "",
        auth_pin: str = "",
        min_free_mb: int = 512,
        idle_ttl_sec: int = IDLE_SESSION_TTL_SEC,
        save_dir: Path | None = None,
    ):
        self.cache_dir = cache_dir
        self.http_port = http_port
        self.auth_pin = str(auth_pin or "").strip()
        self.min_free_mb = max(64, int(min_free_mb or 512))
        self.idle_ttl_sec = max(120, int(idle_ttl_sec or IDLE_SESSION_TTL_SEC))
        self.host_name = socket.gethostname()
        self.native_la = load_native_libarchive()
        self.cli_extractor_name, self.cli_extractor_path = detect_cli_extractor()
        if self.native_la is not None:
            self.extractor_label = f"{self.native_la.version} (Live)"
        elif self.cli_extractor_name:
            self.extractor_label = self.cli_extractor_name
        else:
            self.extractor_label = "none"
        self.sessions: dict[str, RelaySession] = {}
        self.lock = threading.Lock()
        self.cast = CastManager(http_port=http_port, mpv_path=mpv_path, vlc_path=vlc_path)
        self.transfers = PcFileTransferManager(save_dir=save_dir, min_free_mb=self.min_free_mb)
        self._cleanup_stale_dir()

    def _cleanup_stale_dir(self):
        self.cache_dir.mkdir(parents=True, exist_ok=True)
        for item in self.cache_dir.iterdir():
            try:
                if item.is_file():
                    item.unlink()
            except Exception:
                pass

    def free_space_mb(self) -> int:
        try:
            usage = shutil.disk_usage(self.cache_dir)
            return int(usage.free // (1024 * 1024))
        except Exception:
            return -1

    def cache_used_mb(self) -> float:
        total = 0
        try:
            for item in self.cache_dir.iterdir():
                if item.is_file():
                    total += item.stat().st_size
        except Exception:
            pass
        return round(total / (1024 * 1024), 1)

    def verify_pin(self, candidate: str) -> bool:
        if not self.auth_pin:
            return True
        if not candidate:
            return False
        return hmac.compare_digest(self.auth_pin, candidate.strip())

    def _ensure_disk_headroom_locked(self, expected_size_bytes: int):
        """Disk Space Guard: bersihkan sesi idle jika ruang disk menipis, atau tolak secara aman."""
        needed_mb = self.min_free_mb + max(0, int(expected_size_bytes // (1024 * 1024)))
        free_mb = self.free_space_mb()
        if free_mb < 0 or free_mb >= needed_mb:
            return
        # Coba bebaskan sesi idle dari yang paling lama
        idle_keys = sorted(
            [k for k, s in self.sessions.items() if s.active_streams <= 0],
            key=lambda k: self.sessions[k].last_touch,
        )
        for k in idle_keys:
            self.sessions.pop(k).cancel()
            free_mb = self.free_space_mb()
            if free_mb >= needed_mb:
                return
        if free_mb >= 0 and free_mb < self.min_free_mb:
            raise OSError(
                f"Ruang disk cache PC tersisa {free_mb} MB (di bawah batas aman {self.min_free_mb} MB). "
                "Bersihkan cache di /dashboard atau kosongkan penyimpanan sementara."
            )

    def clear_cache(self, force_all: bool = False) -> dict:
        removed = 0
        with self.lock:
            for sid in list(self.sessions.keys()):
                sess = self.sessions[sid]
                if force_all or sess.active_streams <= 0:
                    self.sessions.pop(sid).cancel()
                    removed += 1
        # Bersihkan juga file yatim yang tidak terdaftar
        active_files = set()
        with self.lock:
            for sess in self.sessions.values():
                active_files.add(sess.out_path.name)
                active_files.add(sess.rar_path.name)
        try:
            for item in self.cache_dir.iterdir():
                if item.is_file() and item.name not in active_files:
                    item.unlink(missing_ok=True)
        except Exception:
            pass
        return {"ok": True, "removedSessions": removed, "freeMb": self.free_space_mb(), "cacheUsedMb": self.cache_used_mb()}

    def get_dashboard_snapshot(self) -> dict:
        with self.lock:
            sessions_list = [s.get_progress() for s in self.sessions.values()]
        return {
            "host": self.host_name,
            "port": self.http_port,
            "lanIps": get_local_lan_ips(),
            "extractor": self.extractor_label,
            "authRequired": bool(self.auth_pin),
            "freeMb": self.free_space_mb(),
            "cacheUsedMb": self.cache_used_mb(),
            "minFreeMb": self.min_free_mb,
            "idleTtlSec": self.idle_ttl_sec,
            "availablePlayers": self.cast.available_player_names(),
            "cast": self.cast.get_status(),
            "sessions": sessions_list,
            "saveDir": str(self.transfers.save_dir),
            "transfers": self.transfers.list_tasks(),
        }

    def create_or_get_session(self, payload: dict) -> RelaySession:
        token = str(payload.get("token") or uuid.uuid4().hex[:16])
        expected_size = int(payload.get("expectedSize") or 0)
        with self.lock:
            existing = self.sessions.get(token)
            if existing and not existing.cancelled and existing.error is None:
                existing.touch()
                return existing
            if existing:
                existing.cancel()
                self.sessions.pop(token, None)

            if len(self.sessions) >= 4:
                completed_idle = [
                    k for k, s in self.sessions.items()
                    if s.active_streams <= 0 and (s.completed or s.cancelled or s.error is not None)
                ]
                idle_keys = [k for k, s in self.sessions.items() if s.active_streams <= 0]
                pool = completed_idle or idle_keys or list(self.sessions.keys())
                oldest_key = min(pool, key=lambda k: self.sessions[k].last_touch)
                self.sessions.pop(oldest_key).cancel()

            self._ensure_disk_headroom_locked(expected_size)

            part_urls = payload.get("partUrls")
            if not isinstance(part_urls, list):
                part_urls = None

            sess = RelaySession(
                session_id=token,
                remote_url=str(payload.get("remoteUrl") or ""),
                headers=payload.get("headers") or {},
                entry_name=str(payload.get("entryName") or ""),
                expected_size=expected_size,
                header_offset=int(payload.get("headerOffset") or 0),
                data_offset=int(payload.get("dataOffset") or 0),
                compressed_size=int(payload.get("compressedSize") or 0),
                is_solid=bool(payload.get("isSolid", False)),
                cache_dir=self.cache_dir,
                native_libarchive=self.native_la,
                cli_extractor_name=self.cli_extractor_name or "",
                cli_extractor_path=self.cli_extractor_path or "",
                password=str(payload.get("password") or ""),
                part_urls=part_urls,
            )
            self.sessions[token] = sess
            sess.start()
            return sess

    def get_session(self, session_id: str):
        with self.lock:
            s = self.sessions.get(session_id)
            if s:
                s.touch()
            return s

    def delete_session(self, session_id: str):
        with self.lock:
            s = self.sessions.pop(session_id, None)
        if s:
            s.cancel()

    def cleanup_idle_loop(self):
        while True:
            time.sleep(30)
            now = time.time()
            stale = []
            with self.lock:
                for sid, sess in list(self.sessions.items()):
                    if sess.is_idle(now, self.idle_ttl_sec):
                        stale.append(self.sessions.pop(sid))
            for sess in stale:
                print(f"[Relay] Auto-cleanup idle session: {sess.entry_name}")
                sess.cancel()



def make_handler(manager: RelayManager):
    class RelayHttpHandler(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def setup(self):
            try:
                self.connection.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                self.connection.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
            except Exception:
                pass
            super().setup()

        def log_message(self, fmt, *args):
            pass

        def _is_loopback_client(self) -> bool:
            ip = (self.client_address[0] if self.client_address else "").strip()
            return ip in ("127.0.0.1", "::1", "::ffff:127.0.0.1")

        def _require_auth(self) -> bool:
            if not manager.auth_pin or self._is_loopback_client():
                return True
            hdr_pin = (self.headers.get("X-Suzu-Pin") or "").strip()
            if not hdr_pin:
                auth_hdr = (self.headers.get("Authorization") or "").strip()
                if auth_hdr.lower().startswith("bearer "):
                    hdr_pin = auth_hdr[7:].strip()
            if not hdr_pin:
                qs = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
                hdr_pin = (qs.get("pin", [""])[0] or "").strip()
            if manager.verify_pin(hdr_pin):
                return True
            self._send_json(401, {"ok": False, "error": "PIN LAN tidak valid atau belum diisi", "authRequired": True}, keep_alive=False)
            return False

        def _send_json(self, code: int, obj: dict, keep_alive: bool = True):
            data = json.dumps(obj).encode("utf-8")
            client_conn = (self.headers.get("Connection") or "").lower()
            use_ka = keep_alive and ("close" not in client_conn)
            self.close_connection = not use_ka
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Connection", "keep-alive" if use_ka else "close")
            if use_ka:
                self.send_header("Keep-Alive", "timeout=15, max=200")
            self.end_headers()
            self.wfile.write(data)

        def _serve_relay_session(
            self,
            sess: RelaySession,
            head_only: bool = False,
            content_type: str = "application/octet-stream",
            progressive_cast: bool = False,
        ):
            total_size = max(sess.total_bytes, sess.written_bytes, sess.expected_size)
            self.close_connection = True
            # Saat Cast ke mpv/VLC/Browser dan ekstraksi RAR masih berjalan (belum completed),
            # kirim Accept-Ranges: none + 200 OK agar FFmpeg/mpv tidak macet menunggu Cues MKV
            # di akhir file (byte 240+ MB) sebelum frame pertama muncul!
            allow_ranges = (not progressive_cast) or sess.completed

            if head_only:
                self.send_response(200)
                self.send_header("Content-Type", content_type or "application/octet-stream")
                self.send_header("Accept-Ranges", "bytes" if allow_ranges else "none")
                self.send_header("Content-Length", str(max(0, total_size)))
                self.send_header("Access-Control-Allow-Origin", "*")
                self.send_header("Connection", "close")
                self.end_headers()
                return

            if total_size <= 0:
                self._send_json(416, {"error": "Ukuran kosong"})
                return

            range_hdr = self.headers.get("Range") if allow_ranges else None
            parsed = parse_range(range_hdr, total_size) if range_hdr else None
            if range_hdr and parsed is None:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{total_size}")
                self.send_header("Content-Length", "0")
                self.send_header("Connection", "close")
                self.end_headers()
                return
            start = parsed[0] if parsed else 0
            end = parsed[1] if parsed else total_size - 1
            content_len = end - start + 1

            self.send_response(206 if parsed else 200)
            self.send_header("Content-Type", content_type or "application/octet-stream")
            self.send_header("Accept-Ranges", "bytes" if allow_ranges else "none")
            self.send_header("Content-Length", str(content_len))
            if parsed:
                self.send_header("Content-Range", f"bytes {start}-{end}/{total_size}")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Connection", "close")
            self.end_headers()

            pos = start
            f_handle = None
            sess.begin_stream()
            last_touch_t = time.time()
            try:
                while pos <= end and not sess.cancelled:
                    avail_until = sess.wait_for_bytes(pos)
                    if avail_until < pos:
                        break
                    if f_handle is None:
                        if not sess.out_path.exists():
                            break
                        f_handle = open(sess.out_path, "rb")
                    f_handle.seek(pos)
                    rem = min(end, avail_until) - pos + 1
                    since_flush = 0
                    while rem > 0 and not sess.cancelled:
                        data = f_handle.read(min(65536, rem))
                        if not data:
                            break
                        self.wfile.write(data)
                        n = len(data)
                        pos += n
                        rem -= n
                        since_flush += n
                        if since_flush >= 262144:
                            self.wfile.flush()
                            since_flush = 0
                        now_t = time.time()
                        if now_t - last_touch_t >= 2.0:
                            sess.touch()
                            last_touch_t = now_t
                    self.wfile.flush()
                    sess.touch()
                    last_touch_t = time.time()
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, OSError):
                pass
            finally:
                sess.end_stream()
                if f_handle:
                    try:
                        f_handle.close()
                    except Exception:
                        pass

        def _parse_cast_item_path(self, path: str):
            """Parse '/api/cast/item/<cid>/<idx>[/<tail>]' -> (cid, idx, tail) atau None."""
            rest = path[len("/api/cast/item/"):]
            parts = rest.split("/", 2)
            if len(parts) < 2:
                return None
            cid = parts[0].strip()
            try:
                idx = int(parts[1].strip())
            except Exception:
                return None
            tail = parts[2] if len(parts) > 2 else ""
            return cid, idx, tail

        def do_HEAD(self):
            path = self.path.split("?", 1)[0]
            self.close_connection = True
            if not self._require_auth():
                return
            if path.startswith("/api/stream/"):
                sid = path[len("/api/stream/"):].strip("/")
                sess = manager.get_session(sid)
                if not sess:
                    self.send_response(404)
                    self.send_header("Content-Length", "0")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    return
                self._serve_relay_session(sess, head_only=True)
                return
            if path.startswith("/api/cast/playlist/"):
                cid = path[len("/api/cast/playlist/"):].strip("/")
                if cid.endswith(".m3u"):
                    cid = cid[:-4]
                m3u = manager.cast.build_m3u_playlist(cid)
                if not m3u:
                    self.send_response(404)
                    self.send_header("Content-Length", "0")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    return
                data = m3u.encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "audio/x-mpegurl; charset=utf-8")
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Connection", "close")
                self.end_headers()
                return
            if path.startswith("/api/cast/item/"):
                parsed_item = self._parse_cast_item_path(path)
                if not parsed_item:
                    self.send_response(404)
                    self.send_header("Content-Length", "0")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    return
                cid, idx, tail = parsed_item
                item = manager.cast.get_playlist_item(cid, idx)
                if not item:
                    self.send_response(404)
                    self.send_header("Content-Length", "0")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    return
                if item.get("relay_sid"):
                    sess = manager.get_session(item["relay_sid"])
                    if sess and not sess.cancelled and sess.error is None:
                        self._serve_relay_session(
                            sess,
                            head_only=True,
                            content_type=item.get("mime_type") or "video/mp4",
                            progressive_cast=True,
                        )
                        return
                if item.get("rar_meta"):
                    expected_sz = max(0, int(item["rar_meta"].get("expectedSize") or 0))
                    self.send_response(200)
                    self.send_header("Content-Type", item.get("mime_type") or "video/mp4")
                    self.send_header("Accept-Ranges", "none")
                    if expected_sz > 0:
                        self.send_header("Content-Length", str(expected_sz))
                    self.send_header("Access-Control-Allow-Origin", "*")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    return
                if item.get("url"):
                    proxy_cast_stream(
                        self,
                        target_url=item["url"],
                        headers=item["headers"],
                        cast_id=cid,
                        is_hls_hint=item["isHls"],
                        head_only=True,
                        slice_offset=int(item.get("slice_offset") or 0),
                        slice_length=int(item.get("slice_length") or 0),
                        mime_type_hint=str(item.get("mime_type") or "video/mp4"),
                        item_index=idx,
                    )
                    return
                self.send_response(404)
                self.send_header("Content-Length", "0")
                self.send_header("Connection", "close")
                self.end_headers()
                return
            if path.startswith("/api/cast/proxy/"):
                rest = path[len("/api/cast/proxy/"):]
                cid = rest.split("/", 1)[0].strip()
                target = manager.cast.get_proxy_target(cid)
                if not target:
                    self.send_response(404)
                    self.send_header("Content-Length", "0")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    return
                proxy_cast_stream(
                    self,
                    target_url=target["url"],
                    headers=target["headers"],
                    cast_id=cid,
                    is_hls_hint=target["is_hls"],
                    head_only=True,
                    slice_offset=int(target.get("slice_offset") or 0),
                    slice_length=int(target.get("slice_length") or 0),
                    mime_type_hint=str(target.get("mime_type") or "video/mp4"),
                )
                return
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.send_header("Connection", "close")
            self.end_headers()

        def do_GET(self):
            path = self.path.split("?", 1)[0]
            if path == "/health":
                self._send_json(
                    200,
                    {
                        "ok": True,
                        "app": "suzu-rar-relay",
                        "version": 4,
                        "host": manager.host_name,
                        "port": manager.http_port,
                        "extractor": manager.extractor_label,
                        "freeMb": manager.free_space_mb(),
                        "cacheUsedMb": manager.cache_used_mb(),
                        "activeSessions": len(manager.sessions),
                        "castSupported": True,
                        "pcTransferSupported": True,
                        "saveDir": str(manager.transfers.save_dir),
                        "availablePlayers": manager.cast.available_player_names(),
                        "castActive": manager.cast.active,
                        "authRequired": bool(manager.auth_pin),
                        "dashboardUrl": f"http://127.0.0.1:{manager.http_port}/dashboard",
                    },
                )
                return

            if path in ("/", "/dashboard"):
                html = DASHBOARD_HTML.encode("utf-8")
                self.close_connection = True
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(html)))
                self.send_header("Cache-Control", "no-store")
                self.send_header("Connection", "close")
                self.end_headers()
                self.wfile.write(html)
                return

            if path == "/api/dashboard/status":
                if not self._require_auth():
                    return
                self._send_json(200, manager.get_dashboard_snapshot())
                return

            if path == "/cast":
                html = CAST_WEB_PLAYER_HTML.encode("utf-8")
                self.close_connection = True
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(html)))
                self.send_header("Cache-Control", "no-store")
                self.send_header("Connection", "close")
                self.end_headers()
                self.wfile.write(html)
                return

            if not self._require_auth():
                return

            if path == "/api/cast/status":
                self._send_json(200, manager.cast.get_status())
                return

            if path == "/api/pc/transfers":
                self._send_json(
                    200,
                    {
                        "ok": True,
                        "saveDir": str(manager.transfers.save_dir),
                        "freeMb": manager.transfers.free_space_mb(),
                        "transfers": manager.transfers.list_tasks(),
                    },
                )
                return

            if path.startswith("/api/pc/transfers/"):
                tid = path[len("/api/pc/transfers/"):].strip("/")
                task = manager.transfers.get_task(tid)
                if not task:
                    self._send_json(404, {"ok": False, "error": "Task transfer tidak ditemukan"})
                    return
                self._send_json(200, {"ok": True, "task": task, "saveDir": str(manager.transfers.save_dir)})
                return

            if path == "/api/cast/browser/poll":
                qs = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
                since_raw = qs.get("since", ["0"])[0]
                try:
                    since_seq = int(since_raw)
                except Exception:
                    since_seq = 0
                self._send_json(200, manager.cast.poll_browser(since_seq))
                return

            if path.startswith("/api/cast/playlist/"):
                cid = path[len("/api/cast/playlist/"):].strip("/")
                if cid.endswith(".m3u"):
                    cid = cid[:-4]
                m3u = manager.cast.build_m3u_playlist(cid)
                if not m3u:
                    self._send_json(404, {"error": "Playlist cast tidak ditemukan"})
                    return
                data = m3u.encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "audio/x-mpegurl; charset=utf-8")
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Cache-Control", "no-store")
                self.send_header("Connection", "close")
                self.end_headers()
                self.wfile.write(data)
                return

            if path.startswith("/api/cast/item/"):
                parsed_item = self._parse_cast_item_path(path)
                if not parsed_item:
                    self._send_json(404, {"error": "Item cast tidak valid"})
                    return
                cid, idx, tail = parsed_item
                item = manager.cast.get_playlist_item(cid, idx)
                if not item:
                    self._send_json(404, {"error": "Item cast tidak ditemukan"})
                    return
                if tail == "extsub.vtt":
                    vtt_text = manager.cast.get_external_sub_vtt(cid, idx)
                    if not vtt_text:
                        self._send_json(404, {"error": "Subtitle eksternal tidak ditemukan"})
                        return
                    data = vtt_text.encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Type", "text/vtt; charset=utf-8")
                    self.send_header("Content-Length", str(len(data)))
                    self.send_header("Cache-Control", "no-store")
                    self.send_header("Access-Control-Allow-Origin", "*")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    self.wfile.write(data)
                    return
                if tail == "sub":
                    qs = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
                    sub_url = qs.get("u", [""])[0]
                    if not sub_url:
                        self._send_json(400, {"error": "Parameter u wajib diisi"})
                        return
                    proxy_cast_stream(
                        self,
                        target_url=sub_url,
                        headers=item["headers"],
                        cast_id=cid,
                        is_hls_hint=sub_url.split("?", 1)[0].lower().endswith(".m3u8"),
                        item_index=idx,
                    )
                    return
                with manager.cast.lock:
                    existing_sid = item.get("relay_sid")
                if existing_sid:
                    sess = manager.get_session(existing_sid)
                    if sess and not sess.cancelled and sess.error is None:
                        self._serve_relay_session(
                            sess,
                            head_only=False,
                            content_type=item.get("mime_type") or "video/mp4",
                            progressive_cast=True,
                        )
                        return
                if item.get("rar_meta"):
                    try:
                        sess = manager.create_or_get_session(item["rar_meta"])
                        with manager.cast.lock:
                            item["relay_sid"] = sess.session_id
                        self._serve_relay_session(
                            sess,
                            head_only=False,
                            content_type=item.get("mime_type") or "video/mp4",
                            progressive_cast=True,
                        )
                        return
                    except Exception as exc:
                        self._send_json(502, {"error": f"Gagal memulai sesi RAR episode: {exc}"})
                        return
                if item.get("url"):
                    proxy_cast_stream(
                        self,
                        target_url=item["url"],
                        headers=item["headers"],
                        cast_id=cid,
                        is_hls_hint=item["isHls"],
                        slice_offset=int(item.get("slice_offset") or 0),
                        slice_length=int(item.get("slice_length") or 0),
                        mime_type_hint=str(item.get("mime_type") or "video/mp4"),
                        item_index=idx,
                    )
                    return
                self._send_json(404, {"error": "Sumber media item kosong"})
                return

            if path.startswith("/api/cast/proxy/"):
                rest = path[len("/api/cast/proxy/"):]
                parts = rest.split("/", 1)
                cid = parts[0].strip()
                target = manager.cast.get_proxy_target(cid)
                if not target:
                    self._send_json(404, {"error": "Target cast tidak ditemukan"})
                    return
                if len(parts) > 1 and parts[1] == "sub":
                    qs = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
                    sub_url = qs.get("u", [""])[0]
                    if not sub_url:
                        self._send_json(400, {"error": "Parameter u wajib diisi"})
                        return
                    proxy_cast_stream(
                        self,
                        target_url=sub_url,
                        headers=target["headers"],
                        cast_id=cid,
                        is_hls_hint=sub_url.split("?", 1)[0].lower().endswith(".m3u8"),
                    )
                else:
                    proxy_cast_stream(
                        self,
                        target_url=target["url"],
                        headers=target["headers"],
                        cast_id=cid,
                        is_hls_hint=target["is_hls"],
                        slice_offset=int(target.get("slice_offset") or 0),
                        slice_length=int(target.get("slice_length") or 0),
                        mime_type_hint=str(target.get("mime_type") or "video/mp4"),
                    )
                return

            if path.startswith("/api/progress/"):
                sid = path[len("/api/progress/"):].strip("/")
                sess = manager.get_session(sid)
                if not sess:
                    self._send_json(404, {"error": "Sesi tidak ditemukan"})
                    return
                qs = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
                from_cluster_raw = qs.get("fromCluster", [None])[0]
                from_cluster = None
                if from_cluster_raw is not None:
                    try:
                        from_cluster = max(0, int(from_cluster_raw))
                    except Exception:
                        from_cluster = 0
                self._send_json(200, sess.get_progress(from_cluster=from_cluster))
                return

            if path.startswith("/api/stream/"):
                sid = path[len("/api/stream/"):].strip("/")
                sess = manager.get_session(sid)
                if not sess:
                    self._send_json(404, {"error": "Sesi tidak ditemukan"})
                    return
                self._serve_relay_session(sess, head_only=False)
                return

            self._send_json(404, {"error": "Not Found"})

        def do_POST(self):
            path = self.path.split("?", 1)[0]
            if not self._require_auth():
                return
            length = int(self.headers.get("Content-Length") or "0")

            # Streaming binary upload dari HP Android -> PC (dibaca bertahap, tanpa meload ke RAM)
            if path == "/api/pc/upload":
                qs = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
                q_name = qs.get("filename", [""])[0]
                hdr_name = self.headers.get("X-Suzu-Filename") or ""
                if hdr_name:
                    hdr_name = urllib.parse.unquote(hdr_name)
                target_name = hdr_name or q_name or "suzu_upload.bin"
                sender_ip = (self.client_address[0] if self.client_address else "Android")
                try:
                    res = manager.transfers.receive_uploaded_file(
                        rfile=self.rfile,
                        content_length=length,
                        filename=target_name,
                        sender_label=f"HP ({sender_ip})",
                    )
                    self._send_json(200 if res.get("ok") else 400, res)
                except OSError as exc:
                    self._send_json(507, {"ok": False, "error": str(exc)})
                except Exception as exc:
                    self._send_json(500, {"ok": False, "error": str(exc)})
                return

            raw = self.rfile.read(length) if length > 0 else b"{}"
            try:
                payload = json.loads(raw.decode("utf-8"))
            except Exception:
                self._send_json(400, {"error": "Payload JSON tidak valid"})
                return

            if path == "/api/pc/download":
                try:
                    res = manager.transfers.start_remote_download(
                        url=str(payload.get("url") or ""),
                        filename=str(payload.get("filename") or ""),
                        headers=payload.get("headers") if isinstance(payload.get("headers"), dict) else None,
                        is_hls=bool(payload.get("isHls", False)),
                    )
                    self._send_json(200 if res.get("ok") else 400, res)
                except OSError as exc:
                    self._send_json(507, {"ok": False, "error": str(exc)})
                except Exception as exc:
                    self._send_json(400, {"ok": False, "error": str(exc)})
                return

            if path == "/api/pc/open-folder":
                if not self._is_loopback_client():
                    self._send_json(403, {"ok": False, "error": "Hanya tersedia dari Dashboard lokal PC"})
                    return
                ok, info = manager.transfers.open_save_folder()
                self._send_json(200 if ok else 500, {"ok": ok, "saveDir": info})
                return

            if path.startswith("/api/session/") and path.endswith("/save-to-pc"):
                sid = path[len("/api/session/"):-len("/save-to-pc")].strip("/")
                sess = manager.get_session(sid)
                if not sess:
                    self._send_json(404, {"ok": False, "error": "Sesi RAR tidak ditemukan di PC"})
                    return
                try:
                    res = manager.transfers.save_relay_session(
                        session=sess,
                        requested_filename=str(payload.get("filename") or ""),
                    )
                    self._send_json(200 if res.get("ok") else 400, res)
                except OSError as exc:
                    self._send_json(507, {"ok": False, "error": str(exc)})
                except Exception as exc:
                    self._send_json(400, {"ok": False, "error": str(exc)})
                return

            if path == "/api/session":
                if not payload.get("remoteUrl") and not payload.get("partUrls"):
                    self._send_json(400, {"error": "remoteUrl atau partUrls wajib diisi"})
                    return
                try:
                    sess = manager.create_or_get_session(payload)
                    self._send_json(200, sess.get_progress())
                except OSError as exc:
                    self._send_json(507, {"error": str(exc)})
                except Exception as exc:
                    self._send_json(400, {"error": str(exc)})
                return

            if path.startswith("/api/session/") and path.endswith("/refresh-url"):
                sid = path[len("/api/session/"):-len("/refresh-url")].strip("/")
                sess = manager.get_session(sid)
                if not sess:
                    self._send_json(404, {"error": "Sesi tidak ditemukan"})
                    return
                ok = sess.refresh_upstream_url(
                    str(payload.get("remoteUrl") or ""),
                    payload.get("headers") if isinstance(payload.get("headers"), dict) else None,
                )
                self._send_json(200 if ok else 400, {"ok": ok, **sess.get_progress()})
                return

            if path == "/api/archive/list":
                try:
                    entries = list_remote_archive_entries(
                        native_la=manager.native_la,
                        remote_url=str(payload.get("remoteUrl") or ""),
                        headers=payload.get("headers") if isinstance(payload.get("headers"), dict) else {},
                        password=str(payload.get("password") or ""),
                        part_urls=payload.get("partUrls") if isinstance(payload.get("partUrls"), list) else None,
                    )
                    self._send_json(200, {"ok": True, "entries": entries})
                except Exception as exc:
                    self._send_json(400, {"ok": False, "error": str(exc)})
                return

            if path == "/api/dashboard/clear-cache":
                res = manager.clear_cache(force_all=bool(payload.get("forceAll", False)))
                self._send_json(200, res)
                return

            if path == "/api/cast/start":
                res = manager.cast.start_cast(payload, manager)
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/cast/command":
                res = manager.cast.send_command(payload.get("action"), payload.get("value"))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/cast/subtitle":
                res = manager.cast.attach_external_subtitle(
                    filename=str(payload.get("filename") or "external.srt"),
                    content=str(payload.get("content") or ""),
                    index=payload.get("index"),
                    delay_ms=payload.get("delayMs"),
                )
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/cast/browser/state":
                manager.cast.update_browser_state(payload)
                self._send_json(200, {"ok": True})
                return

            self._send_json(404, {"error": "Not Found"})

        def do_DELETE(self):
            path = self.path.split("?", 1)[0]
            if not self._require_auth():
                return
            if path == "/api/cast":
                self._send_json(200, manager.cast.stop_cast())
                return
            if path.startswith("/api/session/"):
                sid = path[len("/api/session/"):].strip("/")
                manager.delete_session(sid)
                self._send_json(200, {"ok": True})
                return
            if path.startswith("/api/pc/transfers/"):
                tid = path[len("/api/pc/transfers/"):].strip("/")
                ok = manager.transfers.cancel_or_remove_task(tid)
                self._send_json(200 if ok else 404, {"ok": ok})
                return
            self._send_json(404, {"error": "Not Found"})

    return RelayHttpHandler


def run_udp_discovery_responder(manager: RelayManager):
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        sock.bind(("0.0.0.0", DISCOVERY_UDP_PORT))
    except Exception as exc:
        print(f"[Relay] Peringatan: UDP auto-discovery gagal bind port {DISCOVERY_UDP_PORT}: {exc}")
        return
    print(f"[Relay] UDP Auto-Discovery aktif di port {DISCOVERY_UDP_PORT}")
    while True:
        try:
            data, addr = sock.recvfrom(1024)
            if data.strip() == DISCOVERY_MAGIC:
                reply = json.dumps(
                    {
                        "app": "suzu-rar-relay",
                        "version": 5,
                        "host": manager.host_name,
                        "port": manager.http_port,
                        "extractor": manager.extractor_label,
                        "freeMb": manager.free_space_mb(),
                        "castSupported": True,
                        "pcTransferSupported": True,
                        "availablePlayers": manager.cast.available_player_names(),
                        "authRequired": bool(manager.auth_pin),
                    }
                ).encode("utf-8")
                sock.sendto(reply, addr)
        except Exception:
            time.sleep(0.1)


def get_local_lan_ips() -> list[str]:
    ips = []
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        if ip:
            ips.append(ip)
    except Exception:
        pass
    return ips


class ThreadingHttpServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def handle_error(self, request, client_address):
        exc = sys.exc_info()[1]
        # Abaikan pemutusan koneksi normal oleh pemutar (mpv/VLC/ExoPlayer saat seek/ganti episode)
        if isinstance(exc, (ConnectionResetError, ConnectionAbortedError, BrokenPipeError, TimeoutError)):
            return
        super().handle_error(request, client_address)


def main():
    parser = argparse.ArgumentParser(description="SuzuDownloader PC/Laptop RAR Companion Relay v5")
    parser.add_argument("--port", type=int, default=DEFAULT_HTTP_PORT, help="Port HTTP Relay (default: 8765)")
    parser.add_argument("--cache-dir", type=str, default="", help="Folder cache sementara")
    parser.add_argument("--save-dir", type=str, default="", help="Folder simpan permanen PC (default: ~/Downloads/SuzuDownloader)")
    parser.add_argument("--mpv-path", type=str, default="", help="Path manual ke mpv.exe (opsional)")
    parser.add_argument("--vlc-path", type=str, default="", help="Path manual ke vlc.exe (opsional)")
    parser.add_argument("--pin", type=str, default="", help="PIN keamanan LAN 4-6 digit opsional (kosong = tanpa PIN)")
    parser.add_argument("--require-pin", action="store_true", help="Otomatis buat PIN keamanan LAN 6 digit saat start")
    parser.add_argument("--min-free-mb", type=int, default=512, help="Batas aman ruang disk minimum MB (default: 512)")
    parser.add_argument("--idle-ttl", type=int, default=IDLE_SESSION_TTL_SEC, help="Batas idle auto-cleanup sesi dalam detik")
    args = parser.parse_args()

    effective_pin = args.pin.strip()
    if not effective_pin and args.require_pin:
        effective_pin = f"{secrets.randbelow(900000) + 100000}"

    cache_dir = Path(args.cache_dir) if args.cache_dir else Path(tempfile.gettempdir()) / "suzu_rar_relay_cache"
    save_dir = Path(args.save_dir) if args.save_dir else default_pc_save_dir()
    manager = RelayManager(
        cache_dir=cache_dir,
        http_port=args.port,
        mpv_path=args.mpv_path,
        vlc_path=args.vlc_path,
        auth_pin=effective_pin,
        min_free_mb=args.min_free_mb,
        idle_ttl_sec=args.idle_ttl,
        save_dir=save_dir,
    )

    print(f"[Relay] Engine aktif: {manager.extractor_label}")
    for p_name in manager.cast.available_player_names():
        print(f"[Relay] Cast Player: {p_name} -> {manager.cast.players.get(p_name)}")
    threading.Thread(target=run_udp_discovery_responder, args=(manager,), daemon=True).start()
    threading.Thread(target=manager.cleanup_idle_loop, daemon=True).start()

    lan_ips = get_local_lan_ips()
    ip_hint = ", ".join(f"{ip}:{args.port}" for ip in lan_ips) if lan_ips else f"0.0.0.0:{args.port}"
    print(f"[Relay] Suzu RAR Relay v5 aktif di http://{ip_hint} (Host: {manager.host_name})")
    print(f"[Relay] Web Dashboard PC: http://127.0.0.1:{args.port}/dashboard")
    print(f"[Relay] Folder Simpan Permanen PC: {manager.transfers.save_dir}")
    if effective_pin:
        print(f"[Relay] KEAMANAN LAN AKTIF — PIN Pairing: {effective_pin}")
    print(f"[Relay] Cache sementara: {cache_dir} (tersedia ~{manager.free_space_mb()} MB, batas aman {manager.min_free_mb} MB)")
    print("[Relay] HP di Wi-Fi yang sama akan terhubung otomatis. Tekan Ctrl+C untuk berhenti.")

    server = ThreadingHttpServer(("0.0.0.0", args.port), make_handler(manager))
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n[Relay] Menghentikan server & membersihkan cache...")
    finally:
        server.server_close()
        manager.cast.stop_cast()
        for sid in list(manager.sessions.keys()):
            manager.delete_session(sid)


if __name__ == "__main__":
    main()
