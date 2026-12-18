"""RAR streaming, Keep-Alive HTTP range, and progressive MKV cluster engine for Suzu PC Relay."""

import argparse
import base64
import concurrent.futures
import ctypes
import http.client
import http.server
import json
import os
import re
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
MIN_PREFETCH_WORKERS = 1
MAX_PREFETCH_WORKERS = 8
PREFETCH_WINDOW_CHUNKS = 8
FIRST_CHUNK_SIZE = 512 * 1024        # 512 KB pertama agar start video super instan
CHUNK_SIZE = 2 * 1024 * 1024         # 2 MB per chunk paralel (4 worker × Keep-Alive)
RING_CAPACITY = 256 * 1024           # 256 KB backward-seek ring buffer di RAM
IDLE_SESSION_TTL_SEC = 1800          # Auto-hapus cache PC setelah 30 menit idle (hanya saat tidak ada stream aktif)
DESKTOP_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)



# ---------------------------------------------------------------------------
# Native libarchive Loader (Windows 11 archiveint.dll / Linux / macOS)
# ---------------------------------------------------------------------------

READ_CB_TYPE = ctypes.CFUNCTYPE(ctypes.c_ssize_t, ctypes.c_void_p, ctypes.c_void_p, ctypes.POINTER(ctypes.c_void_p))
SEEK_CB_TYPE = ctypes.CFUNCTYPE(ctypes.c_int64, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_int64, ctypes.c_int)
SKIP_CB_TYPE = ctypes.CFUNCTYPE(ctypes.c_int64, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_int64)


class NativeLibArchive:
    def __init__(self, dll_path: str):
        lib = ctypes.CDLL(dll_path)
        required = (
            "archive_read_new",
            "archive_read_support_format_rar",
            "archive_read_support_format_rar5",
            "archive_read_set_read_callback",
            "archive_read_set_seek_callback",
            "archive_read_set_skip_callback",
            "archive_read_set_callback_data",
            "archive_read_open1",
            "archive_read_next_header",
            "archive_read_data_block",
            "archive_read_data_skip",
            "archive_read_free",
            "archive_entry_pathname_utf8",
        )
        for sym in required:
            if not hasattr(lib, sym):
                raise RuntimeError(f"Symbol {sym} missing in {dll_path}")

        lib.archive_read_new.restype = ctypes.c_void_p
        lib.archive_read_support_format_rar.argtypes = [ctypes.c_void_p]
        lib.archive_read_support_format_rar5.argtypes = [ctypes.c_void_p]
        lib.archive_read_set_read_callback.argtypes = [ctypes.c_void_p, READ_CB_TYPE]
        lib.archive_read_set_seek_callback.argtypes = [ctypes.c_void_p, SEEK_CB_TYPE]
        lib.archive_read_set_skip_callback.argtypes = [ctypes.c_void_p, SKIP_CB_TYPE]
        lib.archive_read_set_callback_data.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
        lib.archive_read_open1.argtypes = [ctypes.c_void_p]
        lib.archive_read_next_header.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_void_p)]
        lib.archive_read_data_block.argtypes = [
            ctypes.c_void_p,
            ctypes.POINTER(ctypes.c_void_p),
            ctypes.POINTER(ctypes.c_size_t),
            ctypes.POINTER(ctypes.c_int64),
        ]
        lib.archive_read_data_skip.argtypes = [ctypes.c_void_p]
        lib.archive_read_free.argtypes = [ctypes.c_void_p]
        lib.archive_entry_pathname_utf8.argtypes = [ctypes.c_void_p]
        lib.archive_entry_pathname_utf8.restype = ctypes.c_char_p
        if hasattr(lib, "archive_entry_pathname"):
            lib.archive_entry_pathname.argtypes = [ctypes.c_void_p]
            lib.archive_entry_pathname.restype = ctypes.c_char_p
        if hasattr(lib, "archive_entry_size"):
            lib.archive_entry_size.argtypes = [ctypes.c_void_p]
            lib.archive_entry_size.restype = ctypes.c_int64
        if hasattr(lib, "archive_entry_filetype"):
            lib.archive_entry_filetype.argtypes = [ctypes.c_void_p]
            lib.archive_entry_filetype.restype = ctypes.c_uint
        for opt_fmt in (
            "archive_read_support_format_7zip",
            "archive_read_support_format_zip",
            "archive_read_support_format_all",
            "archive_read_support_filter_all",
        ):
            if hasattr(lib, opt_fmt):
                getattr(lib, opt_fmt).argtypes = [ctypes.c_void_p]
        if hasattr(lib, "archive_read_add_passphrase"):
            lib.archive_read_add_passphrase.argtypes = [ctypes.c_void_p, ctypes.c_char_p]
            lib.archive_read_add_passphrase.restype = ctypes.c_int
        if hasattr(lib, "archive_error_string"):
            lib.archive_error_string.argtypes = [ctypes.c_void_p]
            lib.archive_error_string.restype = ctypes.c_char_p
        if hasattr(lib, "archive_version_string"):
            lib.archive_version_string.restype = ctypes.c_char_p
            ver = lib.archive_version_string()
            self.version = ver.decode("utf-8", errors="ignore") if ver else "libarchive"
        else:
            self.version = "libarchive"

        self.lib = lib
        self.path = dll_path

    def enable_formats(self, archive_ptr, password: str = ""):
        lib = self.lib
        lib.archive_read_support_format_rar(archive_ptr)
        lib.archive_read_support_format_rar5(archive_ptr)
        if hasattr(lib, "archive_read_support_format_7zip"):
            lib.archive_read_support_format_7zip(archive_ptr)
        if hasattr(lib, "archive_read_support_format_zip"):
            lib.archive_read_support_format_zip(archive_ptr)
        if hasattr(lib, "archive_read_support_filter_all"):
            lib.archive_read_support_filter_all(archive_ptr)
        if password and hasattr(lib, "archive_read_add_passphrase"):
            lib.archive_read_add_passphrase(archive_ptr, password.encode("utf-8"))


def load_native_libarchive():
    candidates = [
        r"C:\Windows\System32\archiveint.dll",
        "libarchive.so.13",
        "libarchive.so",
        "libarchive.dylib",
    ]
    for p in candidates:
        try:
            if os.path.isabs(p) and not os.path.isfile(p):
                continue
            return NativeLibArchive(p)
        except Exception:
            continue
    return None


def detect_cli_extractor():
    """Fallback CLI extractor bila native libarchive tidak tersedia."""
    candidates = [
        ("UnRAR", [
            shutil.which("unrar"),
            shutil.which("UnRAR"),
            r"C:\Program Files\WinRAR\UnRAR.exe",
            r"C:\Program Files (x86)\WinRAR\UnRAR.exe",
        ]),
        ("7-Zip", [
            shutil.which("7z"),
            shutil.which("7zz"),
            r"C:\Program Files\7-Zip\7z.exe",
            r"C:\Program Files (x86)\7-Zip\7z.exe",
        ]),
    ]
    for name, paths in candidates:
        for p in paths:
            if p and os.path.isfile(p):
                return name, p
    tar_path = shutil.which("tar")
    if tar_path:
        return "bsdtar", tar_path
    return None, None


def build_rar5_header(body: bytes) -> bytes:
    sz = bytes([len(body)])
    crc = struct.pack("<I", zlib.crc32(sz + body) & 0xFFFFFFFF)
    return crc + sz + body


def build_rar4_header(body: bytes) -> bytes:
    crc16 = zlib.crc32(body) & 0xFFFF
    return struct.pack("<H", crc16) + body


MINI_RAR5_MAIN = b"Rar!\x1a\x07\x01\x00" + build_rar5_header(b"\x01\x00\x00")
MINI_RAR5_END = build_rar5_header(b"\x05\x00\x00")

MINI_RAR4_MAIN = b"Rar!\x1a\x07\x00" + build_rar4_header(b"\x73\x00\x00\x0d\x00\x00\x00\x00\x00\x00\x00")
MINI_RAR4_END = build_rar4_header(b"\x7b\x00\x40\x07\x00")


def classify_html_error(html_snippet: str, final_url: str = "") -> str:
    low = html_snippet.lower()
    url_low = final_url.lower()
    if (
        "quota exceeded" in low
        or "too many users have viewed or downloaded" in low
        or "can't view or download this file at this time" in low
        or "can&#39;t view or download this file at this time" in low
        or "kuota unduhan" in low
    ):
        return "Kuota unduhan Google Drive habis (Quota exceeded). Coba gunakan mirror lain atau tunggu hingga 24 jam."
    if "accounts.google.com" in url_low or "you need access" in low or "request access" in low:
        return "Berkas Google Drive bersifat privat atau memerlukan login."
    if "/sorry/" in url_low or "unusual traffic" in low or "automated queries" in low:
        return "Server Google Drive membatasi permintaan sementara (rate limit). Coba lagi beberapa saat."
    return "Tautan RAR kedaluwarsa atau server mengembalikan halaman HTML"


def sanitize_headers(raw_headers: dict) -> dict:
    clean = {}
    has_ua = False
    if isinstance(raw_headers, dict):
        for k, v in raw_headers.items():
            if not k or v is None:
                continue
            kl = str(k).lower()
            if kl in ("range", "accept-encoding", "host", "connection", "content-length"):
                continue
            if kl == "user-agent":
                has_ua = True
            clean[str(k)] = str(v)
    if not has_ua:
        clean["User-Agent"] = DESKTOP_UA
    clean["Accept-Encoding"] = "identity"
    clean["Connection"] = "keep-alive"
    return clean


# ---------------------------------------------------------------------------
# Persistent HTTP/HTTPS Keep-Alive Pool (Zero repeated TLS handshakes!)
# ---------------------------------------------------------------------------

class KeepAliveRangeClient:
    """Thread-local HTTP/HTTPS Keep-Alive pool dengan follow redirect otomatis."""

    def __init__(self, initial_url: str, headers: dict, is_cancelled_fn):
        self.resolved_url = initial_url
        self.headers = sanitize_headers(headers)
        self.is_cancelled = is_cancelled_fn
        self._ssl_ctx = ssl.create_default_context()
        self._local = threading.local()
        self._all_conns = set()
        self._conns_lock = threading.Lock()
        self._url_lock = threading.Lock()
        self._throttle_lock = threading.Lock()
        self.throttle_events = 0
        self.last_throttle_at = 0.0

    def update_url(self, new_url: str, new_headers: dict | None = None):
        """Memperbarui tautan upstream (mis. link Google Drive yang kedaluwarsa) tanpa buang cache."""
        with self._url_lock:
            if new_url and new_url.strip():
                self.resolved_url = new_url.strip()
            if isinstance(new_headers, dict) and new_headers:
                self.headers = sanitize_headers(new_headers)
        self.close_all()

    def probe_total_size(self) -> int:
        """Mengetahui ukuran total berkas upstream via HTTP Range 0-0 (Content-Range)."""
        with self._url_lock:
            url = self.resolved_url
            base_headers = dict(self.headers)
        for _redir in range(6):
            parts = urllib.parse.urlsplit(url)
            scheme = parts.scheme.lower()
            netloc = parts.netloc
            path = parts.path or "/"
            if parts.query:
                path += "?" + parts.query
            req_headers = dict(base_headers)
            req_headers["Range"] = "bytes=0-0"
            conn = self._get_conn(scheme, netloc)
            try:
                conn.request("GET", path, headers=req_headers)
                resp = conn.getresponse()
            except Exception:
                self._drop_conn(scheme, netloc)
                conn = self._get_conn(scheme, netloc)
                conn.request("GET", path, headers=req_headers)
                resp = conn.getresponse()
            code = resp.status
            if code in (301, 302, 303, 307, 308):
                loc = resp.getheader("Location")
                resp.read()
                if not loc:
                    break
                url = urllib.parse.urljoin(url, loc)
                with self._url_lock:
                    self.resolved_url = url
                continue
            cr = resp.getheader("Content-Range") or ""
            cl = resp.getheader("Content-Length") or ""
            resp.read(4096)
            if "/" in cr:
                total_str = cr.rsplit("/", 1)[1].strip()
                if total_str.isdigit():
                    return int(total_str)
            if code == 200 and cl.isdigit():
                return int(cl)
            break
        return 0

    def _get_conn(self, scheme: str, netloc: str):
        key = (scheme, netloc)
        conns = getattr(self._local, "conns", None)
        if conns is None:
            conns = {}
            self._local.conns = conns
        conn = conns.get(key)
        if conn is not None:
            return conn
        parsed = urllib.parse.urlsplit(f"{scheme}://{netloc}")
        host = parsed.hostname
        port = parsed.port or (443 if scheme == "https" else 80)
        if scheme == "https":
            conn = http.client.HTTPSConnection(host, port, timeout=30, context=self._ssl_ctx)
        else:
            conn = http.client.HTTPConnection(host, port, timeout=30)
        conns[key] = conn
        with self._conns_lock:
            self._all_conns.add(conn)
        return conn

    def _drop_conn(self, scheme: str, netloc: str):
        conns = getattr(self._local, "conns", None)
        if conns:
            conn = conns.pop((scheme, netloc), None)
            if conn:
                with self._conns_lock:
                    self._all_conns.discard(conn)
                try:
                    conn.close()
                except Exception:
                    pass

    def close_all(self):
        with self._conns_lock:
            conns = list(self._all_conns)
            self._all_conns.clear()
        for c in conns:
            try:
                c.close()
            except Exception:
                pass

    def fetch_range(self, start: int, end_inclusive: int) -> bytes:
        last_err = None
        for attempt in range(1, 5):
            if self.is_cancelled():
                raise RuntimeError("Dibatalkan")
            with self._url_lock:
                url = self.resolved_url
                cur_headers = dict(self.headers)
            try:
                for _redir in range(6):
                    parts = urllib.parse.urlsplit(url)
                    scheme = parts.scheme.lower()
                    netloc = parts.netloc
                    path = parts.path or "/"
                    if parts.query:
                        path += "?" + parts.query

                    req_headers = dict(cur_headers)
                    req_headers["Range"] = f"bytes={start}-{end_inclusive}"
                    conn = self._get_conn(scheme, netloc)
                    try:
                        conn.request("GET", path, headers=req_headers)
                        resp = conn.getresponse()
                    except Exception:
                        # Socket idle/closed by server -> reconnect cleanly once
                        self._drop_conn(scheme, netloc)
                        conn = self._get_conn(scheme, netloc)
                        conn.request("GET", path, headers=req_headers)
                        resp = conn.getresponse()

                    code = resp.status
                    if code in (301, 302, 303, 307, 308):
                        loc = resp.getheader("Location")
                        resp.read()  # drain redirect body to keep socket reusable
                        if not loc:
                            raise RuntimeError(f"Redirect tanpa Location (HTTP {code})")
                        url = urllib.parse.urljoin(url, loc)
                        with self._url_lock:
                            self.resolved_url = url
                        continue

                    ct = (resp.getheader("Content-Type") or "").lower()
                    if "text/html" in ct or "application/xhtml" in ct:
                        snippet = resp.read(16384).decode("utf-8", errors="ignore")
                        self._drop_conn(scheme, netloc)
                        raise ValueError(classify_html_error(snippet, url))

                    if start > 0 and code == 200:
                        self._drop_conn(scheme, netloc)
                        raise ValueError("Server mengabaikan HTTP Range (HTTP 200)")
                    if code not in (200, 206):
                        resp.read(4096)
                        if code in (429, 503):
                            with self._throttle_lock:
                                self.throttle_events += 1
                                self.last_throttle_at = time.time()
                        if 400 <= code <= 499 and code not in (408, 429):
                            raise ValueError(f"Gagal mengunduh arsip (HTTP {code})")
                        raise RuntimeError(f"HTTP {code}")

                    data = resp.read()
                    if not data:
                        self._drop_conn(scheme, netloc)
                        raise RuntimeError("Respons kosong")
                    return data
            except ValueError:
                raise
            except Exception as exc:
                last_err = exc
                parts = urllib.parse.urlsplit(url)
                self._drop_conn(parts.scheme.lower(), parts.netloc)
            time.sleep(0.3 * attempt)
        raise RuntimeError(f"Gagal mengunduh potongan arsip: {last_err}")


class MultiPartRangeClient:
    """Menggabungkan daftar URL arsip split (.part1.rar, .part2.rar, ...) menjadi satu stream virtual seekable."""

    def __init__(self, part_urls: list[str], headers: dict, is_cancelled_fn):
        self.part_urls = [u.strip() for u in part_urls if u and u.strip()]
        self.clients = [KeepAliveRangeClient(u, headers, is_cancelled_fn) for u in self.part_urls]
        self._segments: list[tuple[int, int, KeepAliveRangeClient]] = []
        self._total_size = 0
        self._init_lock = threading.Lock()
        self._initialized = False

    @property
    def throttle_events(self) -> int:
        return sum(c.throttle_events for c in self.clients)

    def _ensure_segments(self):
        if self._initialized:
            return
        with self._init_lock:
            if self._initialized:
                return
            offset = 0
            segs: list[tuple[int, int, KeepAliveRangeClient]] = []
            for idx, cli in enumerate(self.clients):
                sz = cli.probe_total_size()
                if sz <= 0:
                    raise ValueError(f"Gagal membaca ukuran part {idx + 1} pada arsip multi-part")
                segs.append((offset, offset + sz, cli))
                offset += sz
            self._segments = segs
            self._total_size = offset
            self._initialized = True

    def probe_total_size(self) -> int:
        self._ensure_segments()
        return self._total_size

    def update_url(self, new_url: str, new_headers: dict | None = None):
        if self.clients:
            self.clients[0].update_url(new_url, new_headers)

    def fetch_range(self, start: int, end_inclusive: int) -> bytes:
        self._ensure_segments()
        if start < 0 or end_inclusive < start or start >= self._total_size:
            return b""
        end_clamped = min(end_inclusive, self._total_size - 1)
        out = bytearray()
        cur = start
        for seg_start, seg_end, cli in self._segments:
            if cur >= seg_end:
                continue
            if seg_start > end_clamped:
                break
            local_s = cur - seg_start
            local_e = min(end_clamped, seg_end - 1) - seg_start
            chunk = cli.fetch_range(local_s, local_e)
            out.extend(chunk)
            cur = seg_start + local_e + 1
            if cur > end_clamped:
                break
        return bytes(out)

    def close_all(self):
        for cli in self.clients:
            cli.close_all()


# ---------------------------------------------------------------------------
# Virtual Streaming Source with Multi-Thread Sliding-Window Prefetch
# ---------------------------------------------------------------------------

class SlidingWindowVirtualSource:
    """
    Menyajikan aliran byte seekable ke native libarchive:
    - Untuk non-solid RAR4/RAR5: [prefix_bytes] + [remote slice headerOffset..dataEnd] + [suffix_bytes]
      sehingga episode ke-N langsung terdekompresi dari potongan pertama tanpa unduh episode 1..N-1.
    - 4 worker paralel Keep-Alive mengisi jendela 6 chunk (maks ~12 MB RAM) di depan pembacaan libarchive.
    - Ring-buffer mundur 256 KB di RAM untuk backward-seek pendek libarchive.
    """

    def __init__(
        self,
        http_client: KeepAliveRangeClient,
        remote_start: int,
        remote_length: int,
        prefix_bytes: bytes,
        suffix_bytes: bytes,
        is_cancelled_fn,
        on_downloaded_fn,
    ):
        self.http = http_client
        self.remote_start = remote_start
        self.remote_length = remote_length
        self.prefix = prefix_bytes
        self.suffix = suffix_bytes
        self.prefix_len = len(prefix_bytes)
        self.remote_end_virtual = self.prefix_len + remote_length
        self.total_length = self.remote_end_virtual + len(suffix_bytes)
        self.is_cancelled = is_cancelled_fn
        self.on_downloaded = on_downloaded_fn

        self.pos = 0
        self.ring = bytearray(RING_CAPACITY)
        self.ring_end = 0
        self.fatal_error = None

        self.target_workers = PREFETCH_WORKERS
        self._last_throttle_seen = getattr(http_client, "throttle_events", 0)
        self._clean_fast_chunks = 0
        self._adapt_lock = threading.Lock()
        self._pool = concurrent.futures.ThreadPoolExecutor(max_workers=MAX_PREFETCH_WORKERS)
        self._futures: dict[int, concurrent.futures.Future] = {}
        self._chunk_bounds: list[tuple[int, int]] = []
        self._build_chunk_map()
        self._cur_chunk_idx = -1
        self._cur_chunk_data = None

    def _build_chunk_map(self):
        """Chunk 0 kecil (512 KB) agar start instan, lalu 2 MB per chunk paralel."""
        offset = 0
        while offset < self.remote_length:
            sz = FIRST_CHUNK_SIZE if offset == 0 else CHUNK_SIZE
            end = min(self.remote_length, offset + sz)
            self._chunk_bounds.append((offset, end))
            offset = end

    def _chunk_index_for_rel(self, rel: int) -> int:
        if rel < FIRST_CHUNK_SIZE:
            return 0
        return 1 + (rel - FIRST_CHUNK_SIZE) // CHUNK_SIZE

    def _record_ring(self, data: bytes, start_voff: int):
        ln = len(data)
        if ln <= 0:
            return
        if start_voff != self.ring_end:
            self.ring_end = start_voff
        if ln >= RING_CAPACITY:
            self.ring[:] = data[-RING_CAPACITY:]
            self.ring_end = start_voff + ln
            return
        idx = start_voff % RING_CAPACITY
        first_part = min(ln, RING_CAPACITY - idx)
        self.ring[idx:idx + first_part] = data[:first_part]
        if first_part < ln:
            self.ring[0:ln - first_part] = data[first_part:]
        self.ring_end = start_voff + ln

    def _read_ring(self, vpos: int, max_len: int) -> bytes | None:
        ring_start = max(0, self.ring_end - RING_CAPACITY)
        if self.ring_end <= 0 or vpos < ring_start or vpos >= self.ring_end:
            return None
        avail = min(max_len, self.ring_end - vpos)
        idx = vpos % RING_CAPACITY
        first_part = min(avail, RING_CAPACITY - idx)
        if first_part == avail:
            return bytes(self.ring[idx:idx + avail])
        return bytes(self.ring[idx:]) + bytes(self.ring[:avail - first_part])

    def _schedule_window(self, cur_idx: int):
        for k in list(self._futures.keys()):
            if k < cur_idx:
                fut = self._futures.pop(k)
                fut.cancel()
        total_chunks = len(self._chunk_bounds)
        with self._adapt_lock:
            window_sz = max(2, min(PREFETCH_WINDOW_CHUNKS, self.target_workers + 2))
        for idx in range(cur_idx, min(total_chunks, cur_idx + window_sz)):
            if idx not in self._futures:
                rel_s, rel_e = self._chunk_bounds[idx]
                abs_s = self.remote_start + rel_s
                abs_e = self.remote_start + rel_e - 1
                self._futures[idx] = self._pool.submit(self._fetch_chunk, abs_s, abs_e)

    def _fetch_chunk(self, abs_s: int, abs_e: int) -> bytes:
        t0 = time.time()
        data = self.http.fetch_range(abs_s, abs_e)
        dt = max(0.01, time.time() - t0)
        self.on_downloaded(len(data))
        self._adapt_concurrency(len(data), dt)
        return data

    def _adapt_concurrency(self, n_bytes: int, elapsed_sec: float):
        cur_throttles = getattr(self.http, "throttle_events", 0)
        with self._adapt_lock:
            if cur_throttles > self._last_throttle_seen:
                self._last_throttle_seen = cur_throttles
                self._clean_fast_chunks = 0
                new_w = max(MIN_PREFETCH_WORKERS, self.target_workers // 2)
                if new_w != self.target_workers:
                    self.target_workers = new_w
                    print(f"[Relay] Adaptive workers diturunkan ke {new_w} (throttle upstream terdeteksi)")
                return
            mbps = (n_bytes / (1024 * 1024)) / elapsed_sec
            if mbps >= 6.0 and n_bytes >= 512 * 1024:
                self._clean_fast_chunks += 1
                if self._clean_fast_chunks >= 4 and self.target_workers < MAX_PREFETCH_WORKERS:
                    self.target_workers += 1
                    self._clean_fast_chunks = 0
            else:
                self._clean_fast_chunks = 0

    def seek(self, offset: int, whence: int) -> int:
        if self.is_cancelled():
            return -1
        if whence == 0:
            tgt = offset
        elif whence == 1:
            tgt = self.pos + offset
        elif whence == 2:
            tgt = self.total_length + offset
        else:
            return -1
        if tgt < 0 or tgt > self.total_length:
            return -1
        self.pos = tgt
        return tgt

    def read(self, max_len: int = 65536) -> bytes:
        if self.is_cancelled() or self.fatal_error is not None:
            return b""
        if self.pos >= self.total_length:
            return b""

        # Gabungkan pembacaan lintas batas prefix -> remote -> suffix hingga penuh max_len
        # agar libarchive RAR5 tidak menerima potongan header < 64 byte yang memicu CRC mismatch.
        parts = []
        remaining = max_len
        while remaining > 0 and self.pos < self.total_length and not self.is_cancelled() and self.fatal_error is None:
            part = self._read_segment(remaining)
            if not part:
                break
            parts.append(part)
            remaining -= len(part)
        if not parts:
            return b""
        return parts[0] if len(parts) == 1 else b"".join(parts)

    def _read_segment(self, max_len: int) -> bytes:
        # 1. Layani dari ring buffer bila backward-seek kecil
        from_ring = self._read_ring(self.pos, max_len)
        if from_ring:
            self.pos += len(from_ring)
            return from_ring

        # 2. Prefix sintetik (RAR5/RAR4 main header)
        if self.pos < self.prefix_len:
            end = min(self.prefix_len, self.pos + max_len)
            out = self.prefix[self.pos:end]
            self._record_ring(out, self.pos)
            self.pos = end
            return out

        # 3. Suffix sintetik (ENDARC)
        if self.pos >= self.remote_end_virtual:
            soff = self.pos - self.remote_end_virtual
            end = min(len(self.suffix), soff + max_len)
            out = self.suffix[soff:end]
            self._record_ring(out, self.pos)
            self.pos += len(out)
            return out

        # 4. Data episode dari sliding-window prefetcher paralel (Keep-Alive)
        rel = self.pos - self.prefix_len
        cur_idx = self._chunk_index_for_rel(rel)
        self._schedule_window(cur_idx)

        if self._cur_chunk_idx == cur_idx and self._cur_chunk_data is not None:
            chunk = self._cur_chunk_data
        else:
            fut = self._futures.get(cur_idx)
            if fut is None:
                return b""
            try:
                chunk = fut.result()
            except Exception as exc:
                self.fatal_error = str(exc) or "Gagal mengunduh potongan RAR"
                return b""
            self._futures.pop(cur_idx, None)
            self._cur_chunk_idx = cur_idx
            self._cur_chunk_data = chunk

        rel_s, _ = self._chunk_bounds[cur_idx]
        in_off = rel - rel_s
        if in_off < 0 or in_off >= len(chunk):
            self._cur_chunk_idx = -1
            self._cur_chunk_data = None
            return b""
        take = min(max_len, len(chunk) - in_off)
        out = chunk[in_off:in_off + take]
        self._record_ring(out, self.pos)
        self.pos += take
        if in_off + take >= len(chunk):
            self._cur_chunk_idx = -1
            self._cur_chunk_data = None
        return out

    def close(self):
        for fut in list(self._futures.values()):
            fut.cancel()
        self._futures.clear()
        if self.is_cancelled():
            self.http.close_all()
        self._pool.shutdown(wait=False, cancel_futures=True)


# ---------------------------------------------------------------------------
# Relay Session
# ---------------------------------------------------------------------------

def _norm_entry(path: str) -> str:
    return path.replace("\\", "/").lstrip("/")


class MkvClusterScanner:
    """
    Pemindai EBML inkremental ultra-ringan untuk file Matroska (.mkv/.webm) yang sedang
    ditulis ke disk. Mencatat pasangan (time_ms, byte_offset) setiap Cluster secara
    struktural (melewati Attachments/Tracks/video payload tanpa memindai isi byte media)
    sehingga pemutar Android dapat melakukan progressive seek sebelum buffering 100%.
    """

    ID_EBML = 0x1A45DFA3
    ID_SEGMENT = 0x18538067
    ID_INFO = 0x1549A966
    ID_TIMECODE_SCALE = 0x2AD7B1
    ID_CLUSTER = 0x1F43B675
    ID_TIMECODE = 0xE7

    def __init__(self):
        self.not_mkv = False
        self.stopped = False
        self.in_segment = False
        self.next_offset = 0
        self.timecode_scale_ns = 1_000_000
        self.clusters: list[list[int]] = []  # [[time_ms, byte_offset], ...]

    @staticmethod
    def _read_vint_id(buf: bytes, pos: int) -> tuple[int, int] | None:
        if pos >= len(buf):
            return None
        b0 = buf[pos]
        if b0 == 0:
            return None
        mask = 0x80
        length = 1
        while length <= 4 and (b0 & mask) == 0:
            mask >>= 1
            length += 1
        if length > 4 or pos + length > len(buf):
            return None
        val = 0
        for i in range(length):
            val = (val << 8) | buf[pos + i]
        return val, pos + length

    @staticmethod
    def _read_vint_size(buf: bytes, pos: int) -> tuple[int, int] | None:
        if pos >= len(buf):
            return None
        b0 = buf[pos]
        if b0 == 0:
            return None
        mask = 0x80
        length = 1
        while length <= 8 and (b0 & mask) == 0:
            mask >>= 1
            length += 1
        if length > 8 or pos + length > len(buf):
            return None
        val = b0 & (mask - 1)
        for i in range(1, length):
            val = (val << 8) | buf[pos + i]
        unknown_val = (1 << (7 * length)) - 1
        if val == unknown_val:
            return -1, pos + length
        return val, pos + length

    @staticmethod
    def _read_uint(buf: bytes, pos: int, size: int) -> int | None:
        if size < 0 or size > 8 or pos + size > len(buf):
            return None
        val = 0
        for i in range(size):
            val = (val << 8) | buf[pos + i]
        return val

    def _parse_info_children(self, data: bytes):
        pos = 0
        ln = len(data)
        while pos < ln:
            id_res = self._read_vint_id(data, pos)
            if not id_res:
                break
            eid, p1 = id_res
            sz_res = self._read_vint_size(data, p1)
            if not sz_res:
                break
            esz, p2 = sz_res
            if esz < 0 or p2 + esz > ln:
                break
            if eid == self.ID_TIMECODE_SCALE and 1 <= esz <= 8:
                scale = self._read_uint(data, p2, esz)
                if scale and scale > 0:
                    self.timecode_scale_ns = scale
            pos = p2 + esz

    def _extract_cluster_timecode(self, data: bytes) -> int | None:
        pos = 0
        ln = len(data)
        # Timecode (0xE7) hampir selalu elemen anak ke-1..ke-4 dalam Cluster
        for _ in range(8):
            if pos >= ln:
                break
            id_res = self._read_vint_id(data, pos)
            if not id_res:
                break
            eid, p1 = id_res
            sz_res = self._read_vint_size(data, p1)
            if not sz_res:
                break
            esz, p2 = sz_res
            if eid == self.ID_TIMECODE:
                if 0 <= esz <= 8 and p2 + esz <= ln:
                    return self._read_uint(data, p2, esz)
                return None
            if esz < 0 or p2 + esz > ln:
                break
            pos = p2 + esz
        return None

    def scan_up_to(self, file_path: Path, available_bytes: int):
        if self.not_mkv or self.stopped or available_bytes < 16 or not file_path.exists():
            return
        try:
            with open(file_path, "rb") as f:
                if not self.in_segment:
                    if available_bytes < 64:
                        return
                    f.seek(0)
                    head = f.read(min(128, available_bytes))
                    id_res = self._read_vint_id(head, 0)
                    if not id_res or id_res[0] != self.ID_EBML:
                        self.not_mkv = True
                        return
                    sz_res = self._read_vint_size(head, id_res[1])
                    if not sz_res or sz_res[0] < 0:
                        self.not_mkv = True
                        return
                    seg_off = sz_res[1] + sz_res[0]
                    if seg_off + 12 > available_bytes:
                        return
                    f.seek(seg_off)
                    seg_head = f.read(16)
                    sid_res = self._read_vint_id(seg_head, 0)
                    if not sid_res or sid_res[0] != self.ID_SEGMENT:
                        self.not_mkv = True
                        return
                    ssz_res = self._read_vint_size(seg_head, sid_res[1])
                    if not ssz_res:
                        self.not_mkv = True
                        return
                    self.next_offset = seg_off + ssz_res[1]
                    self.in_segment = True

                # Walk top-level elements inside Segment up to available_bytes
                steps = 0
                while self.next_offset + 12 <= available_bytes and steps < 4096:
                    steps += 1
                    f.seek(self.next_offset)
                    hdr = f.read(min(128, available_bytes - self.next_offset))
                    if len(hdr) < 4:
                        break
                    id_res = self._read_vint_id(hdr, 0)
                    if not id_res:
                        self.stopped = True
                        break
                    eid, p1 = id_res
                    sz_res = self._read_vint_size(hdr, p1)
                    if not sz_res:
                        break
                    esz, p2 = sz_res
                    data_start = self.next_offset + p2

                    if eid == self.ID_INFO:
                        if esz < 0:
                            self.stopped = True
                            break
                        if data_start + esz > available_bytes:
                            break
                        if esz <= 65536:
                            f.seek(data_start)
                            self._parse_info_children(f.read(esz))
                        self.next_offset = data_start + esz
                        continue

                    if eid == self.ID_CLUSTER:
                        max_probe = min(96, esz) if esz >= 0 else 96
                        avail_in_cluster = available_bytes - data_start
                        if avail_in_cluster < 4:
                            break
                        probe_len = min(max_probe, avail_in_cluster)
                        if p2 + probe_len <= len(hdr):
                            probe = hdr[p2:p2 + probe_len]
                        else:
                            f.seek(data_start)
                            probe = f.read(probe_len)
                        tc = self._extract_cluster_timecode(probe)
                        if tc is None and avail_in_cluster < max_probe:
                            # Tunggu lebih banyak byte Cluster sebelum menyerah mencari Timecode
                            break
                        if tc is not None:
                            time_ms = (tc * self.timecode_scale_ns) // 1_000_000
                            if not self.clusters or self.next_offset > self.clusters[-1][1]:
                                self.clusters.append([int(time_ms), int(self.next_offset)])
                        if esz < 0:
                            # Unknown cluster size: hentikan walk struktural, pertahankan cluster yg sudah terindeks
                            self.stopped = True
                            break
                        self.next_offset = data_start + esz
                        continue

                    if esz < 0:
                        self.stopped = True
                        break
                    self.next_offset = data_start + esz
        except Exception:
            pass


class RelaySession:
    def __init__(
        self,
        session_id: str,
        remote_url: str,
        headers: dict,
        entry_name: str,
        expected_size: int,
        header_offset: int,
        data_offset: int,
        compressed_size: int,
        is_solid: bool,
        cache_dir: Path,
        native_libarchive: NativeLibArchive | None,
        cli_extractor_name: str,
        cli_extractor_path: str,
        password: str = "",
        part_urls: list[str] | None = None,
    ):
        self.session_id = session_id
        self.remote_url = remote_url
        self.headers = headers
        self.entry_name = entry_name
        self.expected_size = max(0, int(expected_size or 0))
        self.header_offset = max(0, int(header_offset or 0))
        self.data_offset = max(0, int(data_offset or 0))
        self.compressed_size = max(0, int(compressed_size or 0))
        self.is_solid = bool(is_solid)
        self.cache_dir = cache_dir
        self.native_la = native_libarchive
        self.cli_extractor_name = cli_extractor_name
        self.cli_extractor_path = cli_extractor_path
        self.password = str(password or "")
        self.part_urls = [u.strip() for u in (part_urls or []) if isinstance(u, str) and u.strip()]

        self.rar_path = cache_dir / f"{session_id}.rar"
        self.out_path = cache_dir / f"{session_id}.tmp"

        self.lock = threading.Lock()
        self.cond = threading.Condition(self.lock)
        self.written_bytes = 0
        self.downloaded_bytes = 0
        self.total_bytes = self.expected_size
        self.completed = False
        self.cancelled = False
        self.error = None
        self.phase = "starting"
        self.started_at = time.time()
        self.last_touch = time.time()
        self.active_streams = 0
        self._active_vsrc: SlidingWindowVirtualSource | None = None
        self._cluster_scanner = MkvClusterScanner()
        self._proc = None
        if len(self.part_urls) >= 2:
            self._http = MultiPartRangeClient(self.part_urls, headers, lambda: self.cancelled)
        else:
            effective_url = self.part_urls[0] if len(self.part_urls) == 1 else remote_url
            self._http = KeepAliveRangeClient(effective_url, headers, lambda: self.cancelled)
        self._thread = threading.Thread(target=self._run, name=f"relay-{session_id[:6]}", daemon=True)

    def start(self):
        self._thread.start()

    def touch(self):
        self.last_touch = time.time()

    def begin_stream(self):
        with self.lock:
            self.active_streams += 1
            self.last_touch = time.time()

    def end_stream(self):
        with self.lock:
            self.active_streams = max(0, self.active_streams - 1)
            self.last_touch = time.time()

    def is_idle(self, now: float, ttl_sec: float) -> bool:
        with self.lock:
            if self.active_streams > 0:
                return False
            return (now - self.last_touch) > ttl_sec

    def cancel(self):
        with self.cond:
            self.cancelled = True
            self.error = "Dibatalkan"
            proc = self._proc
            self.cond.notify_all()
        self._http.close_all()
        if proc is not None:
            try:
                proc.terminate()
            except Exception:
                pass
        self.cleanup_files()

    def cleanup_files(self):
        for p in (self.rar_path, self.out_path):
            try:
                if p.exists():
                    p.unlink()
            except Exception:
                pass

    def refresh_upstream_url(self, new_url: str, new_headers: dict | None = None) -> bool:
        """Memperbarui tautan upstream saat link expired (403/410) tanpa ganti sessionId."""
        clean_url = (new_url or "").strip()
        if not clean_url:
            return False
        with self.cond:
            if self.cancelled:
                return False
            self.remote_url = clean_url
            if isinstance(new_headers, dict) and new_headers:
                self.headers = new_headers
            self._http.update_url(clean_url, new_headers)
            need_restart = (self.error is not None and not self.completed)
            if need_restart:
                self.error = None
                self.phase = "starting"
                self.written_bytes = 0
                self.downloaded_bytes = 0
                self.started_at = time.time()
                self._cluster_scanner = MkvClusterScanner()
                self.cond.notify_all()
        if need_restart:
            self._thread = threading.Thread(target=self._run, name=f"relay-{self.session_id[:6]}-r", daemon=True)
            self._thread.start()
        return True

    def get_progress(self, from_cluster: int | None = None) -> dict:
        self.touch()
        with self.lock:
            written = self.written_bytes
            total = max(self.total_bytes, self.written_bytes)
            downloaded = self.downloaded_bytes
            completed = self.completed
            phase = self.phase
            err = (self.error or "") if not self.cancelled else "Dibatalkan"
            elapsed = max(0.25, time.time() - self.started_at)
            speed_mbps = round((downloaded / (1024 * 1024)) / elapsed, 2) if downloaded > 0 else 0.0
            active_workers = self._active_vsrc.target_workers if self._active_vsrc is not None else PREFETCH_WORKERS
            if written >= 64 and not self.cancelled:
                self._cluster_scanner.scan_up_to(self.out_path, written)
            cluster_count = len(self._cluster_scanner.clusters)
            new_clusters = None
            if from_cluster is not None:
                start_idx = max(0, min(from_cluster, cluster_count))
                new_clusters = self._cluster_scanner.clusters[start_idx:]
        res = {
            "sessionId": self.session_id,
            "entryName": self.entry_name,
            "writtenBytes": written,
            "totalBytes": total,
            "downloadedBytes": downloaded,
            "completed": completed,
            "phase": phase,
            "error": err,
            "speedMbps": speed_mbps,
            "activeWorkers": active_workers,
            "activeStreams": self.active_streams,
            "clusterIndexSupported": not self._cluster_scanner.not_mkv,
            "clusterCount": cluster_count,
        }
        if new_clusters is not None:
            res["clusters"] = new_clusters
        return res

    def wait_for_bytes(self, target_offset: int) -> int:
        with self.cond:
            while not self.cancelled:
                if self.written_bytes > target_offset:
                    return self.written_bytes - 1
                if self.completed:
                    return self.written_bytes - 1
                if self.error is not None:
                    return -1
                self.cond.wait(timeout=0.15)
            return -1

    def _add_downloaded(self, n: int):
        with self.lock:
            self.downloaded_bytes += n

    def _run(self):
        t0 = time.time()
        try:
            self.cache_dir.mkdir(parents=True, exist_ok=True)
            can_slice_mini = (
                not self.is_solid
                and not self.password
                and len(self.part_urls) < 2
                and self.header_offset > 0
                and self.data_offset > self.header_offset
                and self.compressed_size > 0
            )
            with self.lock:
                self.phase = "streaming"

            sig = self._http.fetch_range(0, 7)
            is_rar5 = sig.startswith(b"Rar!\x1a\x07\x01\x00")
            is_rar4 = sig.startswith(b"Rar!\x1a\x07\x00")

            if self.native_la is not None:
                self._run_live_libarchive_stream(can_slice_mini, is_rar5, is_rar4, t0)
            else:
                self._run_cli_fallback(can_slice_mini, is_rar5, is_rar4, t0)

            if self.cancelled:
                return

            final_size = self.out_path.stat().st_size if self.out_path.exists() else self.written_bytes
            elapsed = max(0.01, time.time() - t0)
            mb = final_size / (1024 * 1024)
            with self.cond:
                self.written_bytes = max(self.written_bytes, final_size)
                self.total_bytes = max(self.total_bytes, self.written_bytes)
                self.completed = True
                self.phase = "completed"
                self.cond.notify_all()
            print(f"[Relay] Selesai {mb:.1f} MB dalam {elapsed:.1f} dtk ({mb / elapsed:.1f} MB/s): {self.entry_name}")

        except Exception as exc:
            if not self.cancelled:
                with self.cond:
                    self.error = str(exc) or "Error pada PC Relay"
                    self.phase = "error"
                    self.cond.notify_all()
                print(f"[Relay] Error ({self.entry_name}): {exc}")
        finally:
            self._http.close_all()
            try:
                if self.rar_path.exists():
                    self.rar_path.unlink()
            except Exception:
                pass
            if self.cancelled:
                self.cleanup_files()

    def _run_live_libarchive_stream(self, can_slice_mini: bool, is_rar5: bool, is_rar4: bool, t0: float):
        """True on-the-fly streaming: dekompresi dimulai sejak 512 KB pertama tiba!"""
        if can_slice_mini and (is_rar5 or is_rar4):
            prefix = MINI_RAR5_MAIN if is_rar5 else MINI_RAR4_MAIN
            suffix = MINI_RAR5_END if is_rar5 else MINI_RAR4_END
            remote_start = self.header_offset
            remote_len = (self.data_offset + self.compressed_size) - self.header_offset
            match_any = True
        else:
            prefix = b""
            suffix = b""
            remote_start = 0
            if self.data_offset > 0 and self.compressed_size > 0 and len(self.part_urls) < 2:
                remote_len = self.data_offset + self.compressed_size
            else:
                probed = self._http.probe_total_size()
                if probed <= 0:
                    raise ValueError("Metadata ukuran arsip tidak tersedia untuk streaming di PC Relay")
                remote_len = probed
            match_any = not bool(self.entry_name.strip())

        print(
            f"[Relay] Live Streaming ({remote_len / (1024*1024):.1f} MB, {PREFETCH_WORKERS}x Keep-Alive + {self.native_la.version}): "
            f"{self.entry_name}"
        )

        vsrc = SlidingWindowVirtualSource(
            http_client=self._http,
            remote_start=remote_start,
            remote_length=remote_len,
            prefix_bytes=prefix,
            suffix_bytes=suffix,
            is_cancelled_fn=lambda: self.cancelled,
            on_downloaded_fn=self._add_downloaded,
        )
        self._active_vsrc = vsrc

        lib = self.native_la.lib
        io_buf = ctypes.create_string_buffer(65536)
        io_buf_addr = ctypes.addressof(io_buf)

        def on_read(_a, _cd, buff_ptr):
            if self.cancelled:
                return -1
            data = vsrc.read(65536)
            if vsrc.fatal_error is not None:
                return -1
            if not data:
                buff_ptr[0] = 0
                return 0
            n = len(data)
            ctypes.memmove(io_buf_addr, data, n)
            buff_ptr[0] = io_buf_addr
            return n

        def on_seek(_a, _cd, offset, whence):
            return vsrc.seek(offset, whence)

        def on_skip(_a, _cd, request):
            cur = vsrc.pos
            nxt = vsrc.seek(request, 1)
            return 0 if nxt < cur else (nxt - cur)

        rcb = READ_CB_TYPE(on_read)
        scb = SEEK_CB_TYPE(on_seek)
        kcb = SKIP_CB_TYPE(on_skip)
        a = lib.archive_read_new()
        if not a:
            vsrc.close()
            raise RuntimeError("Gagal inisialisasi libarchive")

        target_norm = _norm_entry(self.entry_name)
        first_logged = False
        try:
            self.native_la.enable_formats(a, password=self.password)
            lib.archive_read_set_read_callback(a, rcb)
            lib.archive_read_set_seek_callback(a, scb)
            lib.archive_read_set_skip_callback(a, kcb)
            lib.archive_read_set_callback_data(a, None)

            if lib.archive_read_open1(a) != 0:
                if vsrc.fatal_error:
                    raise ValueError(vsrc.fatal_error)
                err = lib.archive_error_string(a) if hasattr(lib, "archive_error_string") else None
                raise RuntimeError(f"Gagal membuka arsip RAR: {err.decode(errors='ignore') if err else 'ARCHIVE_ERROR'}")

            entry = ctypes.c_void_p()
            found = False
            while lib.archive_read_next_header(a, ctypes.byref(entry)) == 0:
                if self.cancelled:
                    return
                raw_name = lib.archive_entry_pathname_utf8(entry)
                if not raw_name and hasattr(lib, "archive_entry_pathname"):
                    raw_name = lib.archive_entry_pathname(entry)
                cur_name = _norm_entry(raw_name.decode("utf-8", errors="ignore")) if raw_name else ""

                if match_any or cur_name == target_norm:
                    found = True
                    bptr = ctypes.c_void_p()
                    bsz = ctypes.c_size_t()
                    boff = ctypes.c_int64()
                    written = 0
                    with open(self.out_path, "wb") as out_f:
                        while not self.cancelled:
                            rc = lib.archive_read_data_block(
                                a, ctypes.byref(bptr), ctypes.byref(bsz), ctypes.byref(boff)
                            )
                            if rc == 1:  # ARCHIVE_EOF
                                break
                            if rc != 0:
                                if vsrc.fatal_error:
                                    raise ValueError(vsrc.fatal_error)
                                err = lib.archive_error_string(a) if hasattr(lib, "archive_error_string") else None
                                raise RuntimeError(
                                    f"Gagal mendekode RAR: {err.decode(errors='ignore') if err else f'rc={rc}'}"
                                )
                            if boff.value > written:
                                gap = boff.value - written
                                out_f.write(b"\x00" * gap)
                                written = boff.value
                            if bsz.value > 0 and bptr.value:
                                out_f.write(ctypes.string_at(bptr.value, bsz.value))
                                out_f.flush()
                                written += bsz.value
                            with self.cond:
                                self.written_bytes = written
                                self.cond.notify_all()
                            if not first_logged and written >= 2 * 1024 * 1024:
                                first_logged = True
                                print(f"[Relay] Stream siap mulai dalam {time.time() - t0:.1f} dtk ({self.entry_name})")
                    break

                if lib.archive_read_data_skip(a) != 0:
                    if vsrc.fatal_error:
                        raise ValueError(vsrc.fatal_error)
                    raise RuntimeError("Gagal melewati entry RAR sebelumnya")

            if not found and not self.cancelled:
                if vsrc.fatal_error:
                    raise ValueError(vsrc.fatal_error)
                raise RuntimeError("Berkas video tidak ditemukan di dalam RAR")
        finally:
            self._active_vsrc = None
            lib.archive_read_free(a)
            vsrc.close()

    def _run_cli_fallback(self, can_slice_mini: bool, is_rar5: bool, is_rar4: bool, t0: float):
        """Fallback menggunakan UnRAR/7-Zip + pool Keep-Alive bila libarchive tidak tersedia."""
        if not self.cli_extractor_path:
            raise RuntimeError("libarchive / UnRAR / 7-Zip tidak ditemukan di PC")

        used_mini = False
        if can_slice_mini and (is_rar5 or is_rar4):
            mini_main = MINI_RAR5_MAIN if is_rar5 else MINI_RAR4_MAIN
            mini_end = MINI_RAR5_END if is_rar5 else MINI_RAR4_END
            slice_start = self.header_offset
            slice_end = self.data_offset + self.compressed_size - 1
            used_mini = True
            with open(self.rar_path, "wb") as f:
                f.write(mini_main)
                self._download_parallel_keepalive(slice_start, slice_end, f, len(mini_main))
                f.seek(len(mini_main) + (slice_end - slice_start + 1))
                f.write(mini_end)
        else:
            if self.data_offset > 0 and self.compressed_size > 0 and len(self.part_urls) < 2:
                end_byte = self.data_offset + self.compressed_size - 1
            else:
                probed = self._http.probe_total_size()
                if probed <= 0:
                    raise ValueError("Metadata ukuran arsip tidak tersedia untuk diunduh di PC Relay")
                end_byte = probed - 1
            with open(self.rar_path, "wb") as f:
                self._download_parallel_keepalive(0, end_byte, f, 0)

        if self.cancelled:
            return

        target_name = _norm_entry(self.entry_name)
        if self.cli_extractor_name == "UnRAR":
            cmd = [self.cli_extractor_path, "p", "-inul"]
            if self.password:
                cmd.append(f"-p{self.password}")
            cmd.append(str(self.rar_path))
            if not used_mini and target_name:
                cmd.append(target_name)
        elif self.cli_extractor_name == "7-Zip":
            cmd = [self.cli_extractor_path, "e", "-so", "-bd"]
            if self.password:
                cmd.append(f"-p{self.password}")
            cmd.append(str(self.rar_path))
            if not used_mini and target_name:
                cmd.append(target_name)
        else:
            cmd = [self.cli_extractor_path, "-xOf", str(self.rar_path)]
            if not used_mini and target_name:
                cmd.append(target_name)

        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, bufsize=256 * 1024)
        with self.lock:
            self._proc = proc
        written = 0
        try:
            with open(self.out_path, "wb") as out_f:
                while not self.cancelled:
                    chunk = proc.stdout.read(256 * 1024)
                    if not chunk:
                        break
                    out_f.write(chunk)
                    out_f.flush()
                    written += len(chunk)
                    with self.cond:
                        self.written_bytes = written
                        self.cond.notify_all()
        finally:
            if proc.stdout:
                try:
                    proc.stdout.close()
                except Exception:
                    pass
            stderr_txt = ""
            if proc.stderr:
                try:
                    stderr_txt = proc.stderr.read().decode("utf-8", errors="ignore").strip()
                    proc.stderr.close()
                except Exception:
                    pass
            rc = proc.wait()
            with self.lock:
                self._proc = None

        if not self.cancelled and rc != 0 and written == 0:
            raise RuntimeError(f"Ekstraksi {self.cli_extractor_name} gagal (code {rc}): {stderr_txt[:160]}")

    def _download_parallel_keepalive(self, remote_start: int, remote_end_inclusive: int, dest_file, dest_base_offset: int):
        chunks = []
        pos = remote_start
        while pos <= remote_end_inclusive:
            c_end = min(remote_end_inclusive, pos + CHUNK_SIZE - 1)
            chunks.append((pos, c_end))
            pos = c_end + 1
        write_lock = threading.Lock()
        first_error = []

        def worker(cs: int, ce: int):
            if self.cancelled or first_error:
                return
            data = self._http.fetch_range(cs, ce)
            if self.cancelled:
                return
            rel = (cs - remote_start) + dest_base_offset
            with write_lock:
                dest_file.seek(rel)
                dest_file.write(data)
            self._add_downloaded(len(data))

        with concurrent.futures.ThreadPoolExecutor(max_workers=PREFETCH_WORKERS) as pool:
            futs = [pool.submit(worker, cs, ce) for cs, ce in chunks]
            for fut in concurrent.futures.as_completed(futs):
                try:
                    fut.result()
                except Exception as exc:
                    first_error.append(exc)
                    break
        if first_error:
            raise first_error[0]



def list_remote_archive_entries(
    native_la: NativeLibArchive | None,
    remote_url: str,
    headers: dict | None = None,
    password: str = "",
    part_urls: list[str] | None = None,
) -> list[dict]:
    """
    Memindai daftar berkas di dalam arsip jarak jauh (RAR/RAR5 berpassword -p/-hp, 7z, ZIP,
    atau multi-part .part1.rar + .part2.rar) secara on-the-fly melalui native libarchive.
    """
    if native_la is None:
        raise RuntimeError("Native libarchive dibutuhkan untuk memindai isi arsip berpassword / 7z / multi-part")
    clean_parts = [u.strip() for u in (part_urls or []) if isinstance(u, str) and u.strip()]
    cancelled = False
    if len(clean_parts) >= 2:
        http_cli = MultiPartRangeClient(clean_parts, headers or {}, lambda: cancelled)
    else:
        url = clean_parts[0] if len(clean_parts) == 1 else (remote_url or "").strip()
        if not url:
            raise ValueError("remoteUrl atau partUrls wajib diisi")
        http_cli = KeepAliveRangeClient(url, headers or {}, lambda: cancelled)

    total_len = http_cli.probe_total_size()
    if total_len <= 0:
        http_cli.close_all()
        raise ValueError("Gagal mengetahui ukuran berkas arsip upstream")

    vsrc = SlidingWindowVirtualSource(
        http_client=http_cli,
        remote_start=0,
        remote_length=total_len,
        prefix_bytes=b"",
        suffix_bytes=b"",
        is_cancelled_fn=lambda: cancelled,
        on_downloaded_fn=lambda _n: None,
    )
    lib = native_la.lib
    io_buf = ctypes.create_string_buffer(65536)
    io_buf_addr = ctypes.addressof(io_buf)

    def on_read(_a, _cd, buff_ptr):
        data = vsrc.read(65536)
        if vsrc.fatal_error is not None:
            return -1
        if not data:
            buff_ptr[0] = 0
            return 0
        n = len(data)
        ctypes.memmove(io_buf_addr, data, n)
        buff_ptr[0] = io_buf_addr
        return n

    def on_seek(_a, _cd, offset, whence):
        return vsrc.seek(offset, whence)

    def on_skip(_a, _cd, request):
        cur = vsrc.pos
        nxt = vsrc.seek(request, 1)
        return 0 if nxt < cur else (nxt - cur)

    rcb = READ_CB_TYPE(on_read)
    scb = SEEK_CB_TYPE(on_seek)
    kcb = SKIP_CB_TYPE(on_skip)
    a = lib.archive_read_new()
    if not a:
        vsrc.close()
        http_cli.close_all()
        raise RuntimeError("Gagal inisialisasi libarchive")

    entries: list[dict] = []
    try:
        native_la.enable_formats(a, password=password or "")
        lib.archive_read_set_read_callback(a, rcb)
        lib.archive_read_set_seek_callback(a, scb)
        lib.archive_read_set_skip_callback(a, kcb)
        lib.archive_read_set_callback_data(a, None)
        if lib.archive_read_open1(a) != 0:
            if vsrc.fatal_error:
                raise ValueError(vsrc.fatal_error)
            err = lib.archive_error_string(a) if hasattr(lib, "archive_error_string") else None
            raise RuntimeError(f"Gagal membuka arsip (cek password?): {err.decode(errors='ignore') if err else 'ARCHIVE_ERROR'}")

        ent = ctypes.c_void_p()
        while lib.archive_read_next_header(a, ctypes.byref(ent)) == 0:
            raw_name = lib.archive_entry_pathname_utf8(ent)
            if not raw_name and hasattr(lib, "archive_entry_pathname"):
                raw_name = lib.archive_entry_pathname(ent)
            name = _norm_entry(raw_name.decode("utf-8", errors="ignore")) if raw_name else ""
            sz = int(lib.archive_entry_size(ent)) if hasattr(lib, "archive_entry_size") else 0
            ftype = int(lib.archive_entry_filetype(ent)) if hasattr(lib, "archive_entry_filetype") else 0
            is_dir = name.endswith("/") or ((ftype & 0o170000) == 0o040000)
            if name and not is_dir:
                entries.append({
                    "entryName": name,
                    "displayName": name.rsplit("/", 1)[-1],
                    "size": max(0, sz),
                })
            lib.archive_read_data_skip(a)
    finally:
        cancelled = True
        lib.archive_read_free(a)
        vsrc.close()
        http_cli.close_all()
    return entries


def parse_range(range_header: str, total_size: int):
    if not range_header or not range_header.lower().startswith("bytes="):
        return None
    spec = range_header.split("=", 1)[1].split(",", 1)[0].strip()
    if "-" not in spec:
        return None
    s_str, e_str = spec.split("-", 1)
    s_str = s_str.strip()
    e_str = e_str.strip()
    if not s_str:
        suffix = int(e_str)
        start = max(0, total_size - suffix)
        return start, total_size - 1
    start = int(s_str)
    end = int(e_str) if e_str else total_size - 1
    end = min(end, total_size - 1)
    if start < 0 or start >= total_size or end < start:
        return None
    return start, end


