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
PREFETCH_WINDOW_CHUNKS = 6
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
            url = self.resolved_url
            try:
                for _redir in range(6):
                    parts = urllib.parse.urlsplit(url)
                    scheme = parts.scheme.lower()
                    netloc = parts.netloc
                    path = parts.path or "/"
                    if parts.query:
                        path += "?" + parts.query

                    req_headers = dict(self.headers)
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
                        if 400 <= code <= 499 and code not in (408, 429):
                            raise ValueError(f"Gagal mengunduh RAR (HTTP {code})")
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
        raise RuntimeError(f"Gagal mengunduh potongan RAR: {last_err}")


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

        self._pool = concurrent.futures.ThreadPoolExecutor(max_workers=PREFETCH_WORKERS)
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
        for idx in range(cur_idx, min(total_chunks, cur_idx + PREFETCH_WINDOW_CHUNKS)):
            if idx not in self._futures:
                rel_s, rel_e = self._chunk_bounds[idx]
                abs_s = self.remote_start + rel_s
                abs_e = self.remote_start + rel_e - 1
                self._futures[idx] = self._pool.submit(self._fetch_chunk, abs_s, abs_e)

    def _fetch_chunk(self, abs_s: int, abs_e: int) -> bytes:
        data = self.http.fetch_range(abs_s, abs_e)
        self.on_downloaded(len(data))
        return data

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
        self.last_touch = time.time()
        self.active_streams = 0
        self._cluster_scanner = MkvClusterScanner()
        self._proc = None
        self._http = KeepAliveRangeClient(remote_url, headers, lambda: self.cancelled)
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

    def get_progress(self, from_cluster: int | None = None) -> dict:
        self.touch()
        with self.lock:
            written = self.written_bytes
            total = max(self.total_bytes, self.written_bytes)
            downloaded = self.downloaded_bytes
            completed = self.completed
            phase = self.phase
            err = (self.error or "") if not self.cancelled else "Dibatalkan"
            if written >= 64 and not self.cancelled:
                self._cluster_scanner.scan_up_to(self.out_path, written)
            cluster_count = len(self._cluster_scanner.clusters)
            new_clusters = None
            if from_cluster is not None:
                start_idx = max(0, min(from_cluster, cluster_count))
                new_clusters = self._cluster_scanner.clusters[start_idx:]
        res = {
            "sessionId": self.session_id,
            "writtenBytes": written,
            "totalBytes": total,
            "downloadedBytes": downloaded,
            "completed": completed,
            "phase": phase,
            "error": err,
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
            if self.data_offset <= 0 or self.compressed_size <= 0:
                raise ValueError("Metadata offset RAR tidak lengkap untuk streaming di PC Relay")
            prefix = b""
            suffix = b""
            remote_start = 0
            remote_len = self.data_offset + self.compressed_size
            match_any = False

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
            lib.archive_read_support_format_rar(a)
            lib.archive_read_support_format_rar5(a)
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
            if self.data_offset <= 0 or self.compressed_size <= 0:
                raise ValueError("Metadata offset RAR tidak lengkap untuk diunduh di PC Relay")
            end_byte = self.data_offset + self.compressed_size - 1
            with open(self.rar_path, "wb") as f:
                self._download_parallel_keepalive(0, end_byte, f, 0)

        if self.cancelled:
            return

        target_name = _norm_entry(self.entry_name)
        if self.cli_extractor_name == "UnRAR":
            cmd = [self.cli_extractor_path, "p", "-inul", str(self.rar_path)]
            if not used_mini:
                cmd.append(target_name)
        elif self.cli_extractor_name == "7-Zip":
            cmd = [self.cli_extractor_path, "e", "-so", "-bd", str(self.rar_path)]
            if not used_mini:
                cmd.append(target_name)
        else:
            cmd = [self.cli_extractor_path, "-xOf", str(self.rar_path)]
            if not used_mini:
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


# ---------------------------------------------------------------------------
# Manager & HTTP/UDP Server
# ---------------------------------------------------------------------------

def _find_portable_exe_in_roots(roots: list[str], folder_keyword: str, exe_names: tuple[str, ...]) -> str | None:
    """Pencarian cepat (dangkal, <15ms) untuk build portabel seperti Downloads/mpv-v0.42.0-.../mpv.exe."""
    kw = folder_keyword.lower()
    seen_roots = set()
    for root in roots:
        if not root:
            continue
        norm_root = os.path.normcase(os.path.abspath(root))
        if norm_root in seen_roots or not os.path.isdir(root):
            continue
        seen_roots.add(norm_root)
        # Cek langsung di root
        for exe in exe_names:
            direct = os.path.join(root, exe)
            if os.path.isfile(direct):
                return direct
        # Cek folder anak yang mengandung kata kunci (mis. mpv-v0.42.0-x86_64...)
        try:
            with os.scandir(root) as entries:
                matched_dirs = []
                for ent in entries:
                    if ent.is_dir(follow_symlinks=False) and kw in ent.name.lower():
                        matched_dirs.append(ent.path)
            # Urutkan descending agar versi terbaru (mis. v0.42 vs v0.38) dipilih lebih dulu
            matched_dirs.sort(reverse=True)
            for d in matched_dirs:
                for sub in ("", "bin", "mpv"):
                    base = os.path.join(d, sub) if sub else d
                    for exe in exe_names:
                        cand = os.path.join(base, exe)
                        if os.path.isfile(cand):
                            return cand
        except OSError:
            continue
    return None


def _find_windows_registry_exe(exe_name: str) -> str | None:
    if os.name != "nt":
        return None
    try:
        import winreg
    except Exception:
        return None
    # 1. App Paths
    for hive in (winreg.HKEY_CURRENT_USER, winreg.HKEY_LOCAL_MACHINE):
        for subkey in (
            rf"SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\{exe_name}",
            rf"SOFTWARE\Classes\Applications\{exe_name}\shell\open\command",
        ):
            try:
                with winreg.OpenKey(hive, subkey) as k:
                    val, _ = winreg.QueryValueEx(k, "")
                    if not val:
                        continue
                    text = str(val).strip()
                    if text.startswith('"'):
                        path_part = text.split('"', 2)[1]
                    else:
                        path_part = text.split(" ", 1)[0]
                    if path_part and os.path.isfile(path_part):
                        return path_part
            except OSError:
                continue
    return None


def detect_cast_players(mpv_override: str = "", vlc_override: str = "") -> dict[str, str]:
    """Mendeteksi pemutar video desktop yang terpasang di PC (mpv, vlc) + browser selalu tersedia."""
    found: dict[str, str] = {}
    home = os.path.expanduser("~")
    local_app_data = os.environ.get("LOCALAPPDATA", "")
    prog_files = os.environ.get("PROGRAMFILES", r"C:\Program Files")
    prog_files_x86 = os.environ.get("PROGRAMFILES(X86)", r"C:\Program Files (x86)")

    mpv_env = (mpv_override or os.environ.get("SUZU_MPV_PATH", "")).strip().strip('"')
    mpv_candidates = [
        mpv_env if mpv_env else None,
        shutil.which("mpv"),
        shutil.which("mpv.exe"),
        _find_windows_registry_exe("mpv.exe"),
        os.path.join(prog_files, "mpv", "mpv.exe"),
        os.path.join(prog_files_x86, "mpv", "mpv.exe"),
        os.path.join(local_app_data, "Programs", "mpv", "mpv.exe") if local_app_data else None,
        os.path.join(local_app_data, "Microsoft", "WinGet", "Links", "mpv.exe") if local_app_data else None,
        os.path.join(home, "scoop", "shims", "mpv.exe"),
        os.path.join(home, "scoop", "apps", "mpv", "current", "mpv.exe"),
        os.path.join(home, "mpv", "mpv.exe"),
        r"C:\ProgramData\chocolatey\bin\mpv.exe",
        "/usr/bin/mpv",
        "/usr/local/bin/mpv",
        "/opt/homebrew/bin/mpv",
    ]
    for p in mpv_candidates:
        if p and os.path.isfile(p):
            found["mpv"] = p
            break
    if "mpv" not in found:
        portable_roots = [
            os.path.join(home, "Downloads"),
            os.path.join(home, "Desktop"),
            os.path.join(home, "Documents"),
            home,
            prog_files,
            prog_files_x86,
            os.path.join(local_app_data, "Programs") if local_app_data else "",
            r"C:\\",
            r"D:\\",
        ]
        portable_mpv = _find_portable_exe_in_roots(portable_roots, "mpv", ("mpv.exe", "mpv"))
        if portable_mpv:
            found["mpv"] = portable_mpv

    vlc_env = (vlc_override or os.environ.get("SUZU_VLC_PATH", "")).strip().strip('"')
    vlc_candidates = [
        vlc_env if vlc_env else None,
        shutil.which("vlc"),
        shutil.which("vlc.exe"),
        _find_windows_registry_exe("vlc.exe"),
        os.path.join(prog_files, "VideoLAN", "VLC", "vlc.exe"),
        os.path.join(prog_files_x86, "VideoLAN", "VLC", "vlc.exe"),
        os.path.join(local_app_data, "Programs", "VideoLAN", "VLC", "vlc.exe") if local_app_data else None,
        "/Applications/VLC.app/Contents/MacOS/VLC",
        "/usr/bin/vlc",
        "/usr/local/bin/vlc",
    ]
    for p in vlc_candidates:
        if p and os.path.isfile(p):
            found["vlc"] = p
            break
    if "vlc" not in found:
        portable_vlc = _find_portable_exe_in_roots(
            [os.path.join(home, "Downloads"), os.path.join(home, "Desktop"), prog_files, prog_files_x86],
            "vlc",
            ("vlc.exe", "vlc"),
        )
        if portable_vlc:
            found["vlc"] = portable_vlc

    found["browser"] = "webbrowser"
    return found


def pick_ephemeral_localhost_port() -> int:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        s.bind(("127.0.0.1", 0))
        return int(s.getsockname()[1])
    finally:
        s.close()


CAST_WEB_PLAYER_HTML = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>Suzu Cast Player</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body { width: 100%; height: 100%; background: #07090d; color: #f3f5f9; font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif; overflow: hidden; }
  #wrap { position: relative; width: 100%; height: 100%; display: flex; align-items: center; justify-content: center; background: #000; }
  video { width: 100%; height: 100%; object-fit: contain; background: #000; }
  #topBar {
    position: fixed; top: 0; left: 0; right: 0; padding: 12px 18px;
    background: linear-gradient(180deg, rgba(0,0,0,0.88), rgba(0,0,0,0));
    display: flex; align-items: center; justify-content: space-between; gap: 12px;
    transition: opacity .25s ease; z-index: 10;
  }
  #titleWrap { display: flex; flex-direction: column; min-width: 0; flex: 1; }
  #title { font-size: 16px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  #sub { font-size: 12px; color: #94a3b8; margin-top: 2px; }
  #navControls { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
  .navBtn {
    padding: 6px 12px; border-radius: 999px; border: 1px solid rgba(255,255,255,0.22);
    background: rgba(15,23,42,0.78); color: #f8fafc; font-size: 13px; font-weight: 600;
    cursor: pointer; backdrop-filter: blur(6px);
  }
  .navBtn:hover:not(:disabled) { background: rgba(99,102,241,0.55); border-color: rgba(129,140,248,0.85); }
  .navBtn:disabled { opacity: 0.35; cursor: not-allowed; }
  #badge { font-size: 12px; padding: 4px 10px; border-radius: 999px; background: rgba(99,102,241,0.28); border: 1px solid rgba(129,140,248,0.55); color: #c7d2fe; }
  #overlay {
    position: fixed; inset: 0; display: none; flex-direction: column; align-items: center; justify-content: center;
    background: rgba(7,9,13,0.78); backdrop-filter: blur(8px); z-index: 20; gap: 14px; text-align: center; padding: 24px;
  }
  #overlay.show { display: flex; }
  #overlayBtn {
    padding: 12px 24px; border-radius: 999px; border: none; background: #6366f1; color: #fff;
    font-size: 15px; font-weight: 600; cursor: pointer;
  }
  #overlayMsg { color: #cbd5e1; font-size: 14px; max-width: 480px; }
</style>
</head>
<body>
<div id="wrap">
  <video id="v" controls autoplay playsinline></video>
</div>
<div id="topBar">
  <div id="titleWrap">
    <div id="title">Suzu Cast</div>
    <div id="sub"></div>
  </div>
  <div id="navControls">
    <button id="prevBtn" class="navBtn" style="display:none;">⏮ Prev</button>
    <button id="nextBtn" class="navBtn" style="display:none;">Next ⏭</button>
    <div id="badge">Connected</div>
  </div>
</div>
<div id="overlay">
  <div id="overlayMsg">Menunggu video dari SuzuDownloader…</div>
  <button id="overlayBtn" style="display:none;">Klik untuk Mulai &amp; Aktifkan Suara</button>
</div>
<script>
(function() {
  const video = document.getElementById('v');
  const titleEl = document.getElementById('title');
  const subEl = document.getElementById('sub');
  const badgeEl = document.getElementById('badge');
  const prevBtn = document.getElementById('prevBtn');
  const nextBtn = document.getElementById('nextBtn');
  const overlay = document.getElementById('overlay');
  const overlayMsg = document.getElementById('overlayMsg');
  const overlayBtn = document.getElementById('overlayBtn');
  let hls = null;
  let lastCmdSeq = 0;
  let currentCastId = null;
  let playlist = [];
  let currentIndex = 0;
  let hideTimer = null;

  function showTopBarTemp() {
    document.getElementById('topBar').style.opacity = '1';
    clearTimeout(hideTimer);
    hideTimer = setTimeout(() => {
      if (!video.paused) document.getElementById('topBar').style.opacity = '0';
    }, 3200);
  }
  document.addEventListener('mousemove', showTopBarTemp);
  video.addEventListener('pause', () => { document.getElementById('topBar').style.opacity = '1'; });
  video.addEventListener('play', showTopBarTemp);

  function updateNavButtons() {
    if (playlist.length > 1) {
      prevBtn.style.display = 'inline-block';
      nextBtn.style.display = 'inline-block';
      prevBtn.disabled = currentIndex <= 0;
      nextBtn.disabled = currentIndex >= playlist.length - 1;
      subEl.textContent = 'Episode ' + (currentIndex + 1) + ' / ' + playlist.length;
    } else {
      prevBtn.style.display = 'none';
      nextBtn.style.display = 'none';
      subEl.textContent = '';
    }
  }

  prevBtn.addEventListener('click', () => { if (currentIndex > 0) playIndex(currentIndex - 1, 0); });
  nextBtn.addEventListener('click', () => { if (currentIndex < playlist.length - 1) playIndex(currentIndex + 1, 0); });
  video.addEventListener('ended', () => {
    if (currentIndex < playlist.length - 1) {
      playIndex(currentIndex + 1, 0);
    }
  });

  overlayBtn.addEventListener('click', () => {
    video.muted = false;
    video.play().then(() => { overlay.classList.remove('show'); }).catch(() => {});
  });

  function ensureHlsScript(cb) {
    if (window.Hls) { cb(true); return; }
    const s = document.createElement('script');
    s.src = 'https://cdn.jsdelivr.net/npm/hls.js@1/dist/hls.min.js';
    s.onload = () => cb(!!window.Hls);
    s.onerror = () => cb(false);
    document.head.appendChild(s);
  }

  function tryPlay(startSec) {
    if (startSec && startSec > 0.5) {
      const seekOnce = () => {
        try { video.currentTime = startSec; } catch (e) {}
        video.removeEventListener('loadedmetadata', seekOnce);
      };
      if (video.readyState >= 1) {
        try { video.currentTime = startSec; } catch (e) {}
      } else {
        video.addEventListener('loadedmetadata', seekOnce);
      }
    }
    const p = video.play();
    if (p && p.catch) {
      p.catch(() => {
        overlayMsg.textContent = 'Browser membutuhkan 1 klik untuk mulai memutar dengan suara.';
        overlayBtn.style.display = 'inline-block';
        overlay.classList.add('show');
      });
    }
  }

  function playIndex(idx, startSec) {
    if (!playlist.length) return;
    const safeIdx = Math.max(0, Math.min(playlist.length - 1, idx));
    currentIndex = safeIdx;
    const ep = playlist[safeIdx];
    titleEl.textContent = ep.title || 'Suzu Cast';
    badgeEl.textContent = 'Suzu Cast • Browser';
    updateNavButtons();
    overlay.classList.remove('show');
    overlayBtn.style.display = 'none';
    if (hls) { try { hls.destroy(); } catch (e) {} hls = null; }

    const url = ep.streamUrl;
    const isHls = !!ep.isHls || url.toLowerCase().includes('.m3u8');
    if (isHls && !video.canPlayType('application/vnd.apple.mpegurl')) {
      ensureHlsScript((ok) => {
        if (ok && window.Hls.isSupported()) {
          hls = new window.Hls({ enableWorker: true });
          hls.loadSource(url);
          hls.attachMedia(video);
          hls.on(window.Hls.Events.MANIFEST_PARSED, () => tryPlay(startSec || 0));
        } else {
          video.src = url;
          tryPlay(startSec || 0);
        }
      });
    } else {
      video.src = url;
      tryPlay(startSec || 0);
    }
    showTopBarTemp();
    pushState();
  }

  function loadMedia(item) {
    if (!item) return;
    currentCastId = item.castId || currentCastId;
    if (Array.isArray(item.items) && item.items.length > 0) {
      playlist = item.items;
      playIndex(item.initialIndex || 0, item.positionSec || 0);
    } else if (item.streamUrl) {
      playlist = [{ title: item.title || 'Suzu Cast', streamUrl: item.streamUrl, isHls: !!item.isHls }];
      playIndex(0, item.positionSec || 0);
    }
  }

  function applyCommand(cmd) {
    if (!cmd) return;
    const act = cmd.action;
    const val = cmd.value;
    if (act === 'load') { loadMedia(cmd.payload); return; }
    if (act === 'next') { if (currentIndex < playlist.length - 1) playIndex(currentIndex + 1, 0); return; }
    if (act === 'prev') { if (currentIndex > 0) playIndex(currentIndex - 1, 0); return; }
    if (act === 'jump' && typeof val === 'number') { playIndex(val, 0); return; }
    if (act === 'play') { tryPlay(0); return; }
    if (act === 'pause') { video.pause(); return; }
    if (act === 'toggle') { if (video.paused) tryPlay(0); else video.pause(); return; }
    if (act === 'seek' && typeof val === 'number') { try { video.currentTime = Math.max(0, val); } catch (e) {} return; }
    if (act === 'seek_delta' && typeof val === 'number') { try { video.currentTime = Math.max(0, (video.currentTime || 0) + val); } catch (e) {} return; }
    if (act === 'speed' && typeof val === 'number') { try { video.playbackRate = Math.max(0.25, Math.min(4.0, val)); } catch (e) {} return; }
    if (act === 'volume' && typeof val === 'number') { video.volume = Math.max(0, Math.min(1, val / 100)); video.muted = false; return; }
    if (act === 'mute') { video.muted = (typeof val === 'boolean') ? val : !video.muted; return; }
    if (act === 'fullscreen') {
      if (!document.fullscreenElement) {
        (document.documentElement.requestFullscreen || video.requestFullscreen || (() => {})).call(document.documentElement);
      } else {
        document.exitFullscreen && document.exitFullscreen();
      }
      return;
    }
    if (act === 'stop') {
      video.pause();
      if (hls) { try { hls.destroy(); } catch (e) {} hls = null; }
      video.removeAttribute('src');
      video.load();
      overlayMsg.textContent = 'Cast dihentikan dari HP.';
      overlayBtn.style.display = 'none';
      overlay.classList.add('show');
    }
  }

  async function poll() {
    try {
      const r = await fetch('/api/cast/browser/poll?since=' + lastCmdSeq, { cache: 'no-store' });
      if (r.ok) {
        const data = await r.json();
        if (data.initial && data.initial.castId && data.initial.castId !== currentCastId) {
          loadMedia(data.initial);
        }
        if (Array.isArray(data.commands)) {
          for (const c of data.commands) {
            if (c.seq > lastCmdSeq) {
              lastCmdSeq = c.seq;
              applyCommand(c);
            }
          }
        }
      }
    } catch (e) {}
  }

  async function pushState() {
    try {
      const curEp = playlist[currentIndex];
      await fetch('/api/cast/browser/state', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          castId: currentCastId,
          currentIndex: currentIndex,
          title: curEp ? curEp.title : titleEl.textContent,
          positionSec: Number.isFinite(video.currentTime) ? video.currentTime : 0,
          durationSec: Number.isFinite(video.duration) ? video.duration : 0,
          paused: video.paused,
          speed: Number.isFinite(video.playbackRate) ? video.playbackRate : 1.0,
          volume: Math.round((video.volume || 1) * 100),
          muted: video.muted,
          ended: video.ended,
        }),
      });
    } catch (e) {}
  }

  setInterval(poll, 450);
  setInterval(pushState, 650);
  poll();
})();
</script>
</body>
</html>
"""


class CastManager:
    """Mengelola sesi Cast ke pemutar PC (mpv, VLC, atau Browser) serta proxy stream ber-header/HLS."""

    def __init__(self, http_port: int, mpv_path: str = "", vlc_path: str = ""):
        self.http_port = http_port
        self.mpv_override = mpv_path
        self.vlc_override = vlc_path
        self.lock = threading.Lock()
        self.ipc_lock = threading.Lock()
        self._players_checked_at = 0.0
        self.players = detect_cast_players(mpv_override=mpv_path, vlc_override=vlc_path)
        self._players_checked_at = time.time()

        self.active = False
        self.cast_id: str | None = None
        self.player: str = ""
        self.title: str = ""
        self.source_url: str = ""
        self.source_headers: dict[str, str] = {}
        self.is_hls: bool = False
        self.mime_type: str = "video/mp4"
        self.local_stream_url: str = ""

        self.position_sec: float = 0.0
        self.duration_sec: float = 0.0
        self.paused: bool = False
        self.speed: float = 1.0
        self.volume: int = 100
        self.muted: bool = False
        self.ended: bool = False
        self.error: str | None = None
        self.sub_tracks: list[dict] = []
        self.audio_tracks: list[dict] = []

        # Backend handles
        self._proc: subprocess.Popen | None = None
        self._mpv_pipe_path: str | None = None
        self._mpv_req_id: int = 1
        self._mpv_start_cleared: bool = True
        self._vlc_port: int = 0
        self._vlc_password: str = ""

        # Playlist state (mendukung Prev/Next & Auto-Next langsung di mpv / VLC / Browser!)
        self.playlist_items: list[dict] = []
        self.current_index: int = 0
        self._playlists: dict[str, list[dict]] = {}

        # Browser sync state
        self._browser_cmd_seq: int = 0
        self._browser_cmds: list[dict] = []
        self._browser_last_seen: float = 0.0

        # Keep recent proxy targets alive briefly while switching episodes
        self._proxy_targets: dict[str, dict] = {}
        self._poller_started = False

    def available_player_names(self) -> list[str]:
        now = time.time()
        if now - self._players_checked_at > 15.0:
            self.players = detect_cast_players(mpv_override=self.mpv_override, vlc_override=self.vlc_override)
            self._players_checked_at = now
        ordered = []
        for name in ("mpv", "vlc", "browser"):
            if name in self.players:
                ordered.append(name)
        return ordered

    def resolve_player(self, requested: str) -> str:
        avail = self.available_player_names()
        req = (requested or "auto").strip().lower()
        if req in ("mpv", "vlc", "browser") and req in avail:
            return req
        # Mode AUTO: prioritaskan mpv -> vlc -> browser
        for cand in ("mpv", "vlc", "browser"):
            if cand in avail:
                return cand
        return "browser"

    def get_proxy_target(self, cast_id: str) -> dict | None:
        with self.lock:
            return self._proxy_targets.get(cast_id)

    def get_playlist(self, cast_id: str) -> list[dict] | None:
        with self.lock:
            return self._playlists.get(cast_id)

    def get_playlist_item(self, cast_id: str, index: int) -> dict | None:
        with self.lock:
            pl = self._playlists.get(cast_id)
            if not pl or index < 0 or index >= len(pl):
                return None
            return pl[index]

    def build_m3u_playlist(self, cast_id: str) -> str | None:
        pl = self.get_playlist(cast_id)
        if not pl:
            return None
        lines = ["#EXTM3U"]
        for it in pl:
            safe_title = str(it.get("title") or "Video").replace("\r", " ").replace("\n", " ")
            lines.append(f"#EXTINF:-1,{safe_title}")
            lines.append(it["streamUrl"])
        return "\n".join(lines) + "\n"

    def _ensure_poller(self):
        if self._poller_started:
            return
        self._poller_started = True
        threading.Thread(target=self._poll_loop, daemon=True).start()

    def _normalize_item(self, raw_item: dict, cast_id: str, idx: int) -> dict:
        item_url = str(raw_item.get("url") or "").strip()
        item_title = str(raw_item.get("title") or f"Episode {idx + 1}").strip() or f"Episode {idx + 1}"
        item_headers = raw_item.get("headers") if isinstance(raw_item.get("headers"), dict) else {}
        item_is_hls = bool(raw_item.get("isHls", False)) or (".m3u8" in item_url.lower())
        item_mime = str(raw_item.get("mimeType") or "video/mp4").strip()
        item_relay_sid = str(raw_item.get("relaySessionId") or "").strip()
        item_slice_offset = max(0, int(raw_item.get("sliceOffset") or 0))
        item_slice_length = max(0, int(raw_item.get("sliceLength") or 0))
        item_rar_meta = raw_item.get("rarMeta") if isinstance(raw_item.get("rarMeta"), dict) else None
        safe_seg = urllib.parse.quote(item_title.replace("/", "_").replace("\\", "_"), safe=".-_")
        stream_url = f"http://127.0.0.1:{self.http_port}/api/cast/item/{cast_id}/{idx}/{safe_seg}"
        return {
            "index": idx,
            "title": item_title,
            "url": item_url,
            "headers": {str(k): str(v) for k, v in item_headers.items() if k and v is not None},
            "isHls": item_is_hls,
            "mime_type": item_mime,
            "relay_sid": item_relay_sid,
            "slice_offset": item_slice_offset,
            "slice_length": item_slice_length,
            "rar_meta": item_rar_meta,
            "streamUrl": stream_url,
        }

    def start_cast(self, payload: dict, relay_manager: "RelayManager") -> dict:
        self._ensure_poller()
        raw_items = payload.get("items")
        position_sec = max(0.0, float(payload.get("positionSec") or 0.0))
        requested_player = str(payload.get("player") or "auto").strip().lower()
        fullscreen = bool(payload.get("fullscreen", False))
        initial_index = max(0, int(payload.get("initialIndex") or 0))

        cast_id = uuid.uuid4().hex[:14]
        items: list[dict] = []
        if isinstance(raw_items, list) and len(raw_items) > 0:
            for i, raw_it in enumerate(raw_items):
                if isinstance(raw_it, dict):
                    items.append(self._normalize_item(raw_it, cast_id, i))
        else:
            raw_url = str(payload.get("url") or "").strip()
            relay_sid = str(payload.get("relaySessionId") or "").strip()
            if not raw_url and not relay_sid:
                return {"ok": False, "error": "URL atau relaySessionId wajib diisi"}
            items.append(self._normalize_item(payload, cast_id, 0))

        if not items:
            return {"ok": False, "error": "Daftar media Cast kosong"}

        initial_index = min(initial_index, len(items) - 1)
        active_item = items[initial_index]
        target_player = self.resolve_player(requested_player)
        is_multi = len(items) > 1

        with self.lock:
            self._playlists[cast_id] = items
            if len(self._playlists) > 6:
                oldest_pl = next(iter(self._playlists))
                if oldest_pl != cast_id:
                    self._playlists.pop(oldest_pl, None)
            # Pertahankan juga entri proxy_targets untuk kompatibilitas endpoint /api/cast/proxy/<cast_id>
            self._proxy_targets[cast_id] = {
                "url": active_item["url"],
                "headers": active_item["headers"],
                "is_hls": active_item["isHls"],
                "mime_type": active_item["mime_type"],
                "slice_offset": active_item["slice_offset"],
                "slice_length": active_item["slice_length"],
            }
            if len(self._proxy_targets) > 8:
                oldest = next(iter(self._proxy_targets))
                if oldest != cast_id:
                    self._proxy_targets.pop(oldest, None)

        playlist_m3u_url = f"http://127.0.0.1:{self.http_port}/api/cast/playlist/{cast_id}.m3u"
        primary_url = playlist_m3u_url if is_multi else active_item["streamUrl"]

        can_reuse_mpv = (
            target_player == "mpv"
            and self.active
            and self.player == "mpv"
            and self._proc is not None
            and self._proc.poll() is None
            and self._mpv_pipe_path is not None
        )
        can_reuse_vlc = (
            target_player == "vlc"
            and self.active
            and self.player == "vlc"
            and self._proc is not None
            and self._proc.poll() is None
            and self._vlc_port > 0
        )

        if not (can_reuse_mpv or can_reuse_vlc or (target_player == "browser" and self.player == "browser")):
            self._stop_backend_only()

        with self.lock:
            self.active = True
            self.cast_id = cast_id
            self.player = target_player
            self.playlist_items = items
            self.current_index = initial_index
            self.title = active_item["title"]
            self.source_url = active_item["url"]
            self.source_headers = active_item["headers"]
            self.is_hls = active_item["isHls"]
            self.mime_type = active_item["mime_type"]
            self.local_stream_url = active_item["streamUrl"]
            self.position_sec = position_sec
            self.duration_sec = 0.0
            self.paused = False
            self.speed = 1.0
            self.ended = False
            self.error = None
            self.sub_tracks = []
            self.audio_tracks = []
            self._mpv_start_cleared = position_sec <= 1.0

        try:
            if target_player == "mpv":
                if can_reuse_mpv:
                    start_prop = str(int(position_sec)) if position_sec > 1.0 else "none"
                    self._mpv_ipc_command(["set_property", "start", start_prop])
                    if is_multi:
                        self._mpv_ipc_command(["set_property", "playlist-start", str(initial_index)])
                        self._mpv_ipc_command(["loadlist", playlist_m3u_url, "replace"])
                        if initial_index > 0:
                            threading.Thread(
                                target=self._delayed_mpv_jump,
                                args=(cast_id, initial_index, len(items)),
                                daemon=True,
                            ).start()
                    else:
                        self._mpv_ipc_command(["loadfile", primary_url, "replace"])
                        self._mpv_ipc_command(["set_property", "force-media-title", active_item["title"]])
                    self._mpv_ipc_command(["set_property", "pause", False])
                else:
                    self._launch_mpv(
                        target_url=primary_url,
                        title=active_item["title"],
                        start_sec=position_sec,
                        fullscreen=fullscreen,
                        is_playlist=is_multi,
                        playlist_start=initial_index,
                    )
            elif target_player == "vlc":
                if can_reuse_vlc:
                    self._vlc_http_request("pl_empty")
                    self._vlc_http_request("in_play", {"input": primary_url})
                    if initial_index > 0 or position_sec > 1.0:
                        threading.Thread(
                            target=self._delayed_vlc_init,
                            args=(cast_id, initial_index, position_sec),
                            daemon=True,
                        ).start()
                else:
                    self._launch_vlc(primary_url, active_item["title"], position_sec, fullscreen, is_multi, initial_index)
                    if is_multi and (initial_index > 0 or position_sec > 1.0):
                        threading.Thread(
                            target=self._delayed_vlc_init,
                            args=(cast_id, initial_index, position_sec),
                            daemon=True,
                        ).start()
            else:
                self._launch_browser(cast_id, items, initial_index, position_sec)
        except Exception as exc:
            with self.lock:
                self.error = str(exc)
                self.active = False
            return {"ok": False, "error": str(exc)}

        print(f"[Cast] Memutar '{active_item['title']}' ({initial_index + 1}/{len(items)}) via {target_player}")
        return {"ok": True, **self.get_status()}

    def _delayed_mpv_jump(self, expected_cast_id: str, target_index: int, expected_count: int):
        for _ in range(20):
            time.sleep(0.1)
            if self.cast_id != expected_cast_id or not self.active or self.player != "mpv":
                return
            cnt_r = self._mpv_ipc_command(["get_property", "playlist-count"])
            if cnt_r and isinstance(cnt_r.get("data"), int) and cnt_r["data"] >= expected_count:
                pos_r = self._mpv_ipc_command(["get_property", "playlist-pos"])
                if not pos_r or pos_r.get("data") != target_index:
                    self._mpv_ipc_command(["set_property", "playlist-pos", target_index])
                return

    def _delayed_vlc_init(self, expected_cast_id: str, target_index: int, target_sec: float):
        time.sleep(1.3)
        if self.cast_id != expected_cast_id or not self.active or self.player != "vlc":
            return
        if target_index > 0:
            self._vlc_jump_to_index(target_index)
            if target_sec > 1.0:
                time.sleep(0.9)
        if target_sec > 1.0 and self.cast_id == expected_cast_id and self.active:
            self._vlc_http_request("seek", {"val": str(int(target_sec))})

    def _vlc_fetch_playlist_leaf_ids(self) -> list[str]:
        if self._vlc_port <= 0:
            return []
        token = base64.b64encode(f":{self._vlc_password}".encode("utf-8")).decode("ascii")
        conn = http.client.HTTPConnection("127.0.0.1", self._vlc_port, timeout=1.5)
        try:
            conn.request("GET", "/requests/playlist.json", headers={"Authorization": f"Basic {token}"})
            resp = conn.getresponse()
            body = resp.read()
            if resp.status != 200 or not body:
                return []
            tree = json.loads(body.decode("utf-8", errors="ignore"))
            leaves: list[str] = []

            def walk(node):
                if not isinstance(node, dict):
                    return
                if node.get("type") == "leaf" and node.get("id") is not None:
                    uri = str(node.get("uri") or "")
                    if "/api/cast/item/" in uri:
                        leaves.append(str(node["id"]))
                for ch in node.get("children") or []:
                    walk(ch)

            walk(tree)
            return leaves
        except Exception:
            return []
        finally:
            try:
                conn.close()
            except Exception:
                pass

    def _vlc_jump_to_index(self, idx: int) -> bool:
        leaves = self._vlc_fetch_playlist_leaf_ids()
        if 0 <= idx < len(leaves):
            self._vlc_http_request("pl_play", {"id": leaves[idx]})
            return True
        return False

    def _launch_mpv(
        self,
        target_url: str,
        title: str,
        start_sec: float,
        fullscreen: bool,
        is_playlist: bool = False,
        playlist_start: int = 0,
    ):
        mpv_bin = self.players.get("mpv")
        if not mpv_bin:
            raise RuntimeError("mpv tidak ditemukan di PC")
        if os.name == "nt":
            pipe_path = rf"\\.\pipe\suzu_cast_mpv_{os.getpid()}_{uuid.uuid4().hex[:8]}"
        else:
            pipe_path = os.path.join(tempfile.gettempdir(), f"suzu_cast_mpv_{os.getpid()}_{uuid.uuid4().hex[:8]}.sock")
        cmd = [
            mpv_bin,
            f"--input-ipc-server={pipe_path}",
            "--force-window=yes",
            "--keep-open=yes",
            "--ytdl=no",
            "--cache=yes",
            "--demuxer-max-bytes=384MiB",
            "--demuxer-max-back-bytes=128MiB",
            "--network-timeout=90",
            "--stream-lavf-o=reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_on_http_error=5xx,reconnect_delay_max=5",
            f"--volume={self.volume}",
        ]
        if is_playlist:
            cmd.append("--title=${media-title} - Suzu Cast")
            cmd.append(f"--playlist-start={playlist_start}")
            cmd.append(f"--playlist={target_url}")
        else:
            cmd.append(f"--force-media-title={title}")
            cmd.append(f"--title={title} - Suzu Cast")
        if start_sec > 1.0:
            cmd.append(f"--start={int(start_sec)}")
        if fullscreen:
            cmd.append("--fs")
        if not is_playlist:
            cmd.append(target_url)
        self._mpv_pipe_path = pipe_path
        creationflags = 0x00000008 if os.name == "nt" else 0  # DETACHED_PROCESS
        self._proc = subprocess.Popen(
            cmd,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            creationflags=creationflags,
        )

    def _launch_vlc(
        self,
        url: str,
        title: str,
        start_sec: float,
        fullscreen: bool,
        is_playlist: bool = False,
        playlist_start: int = 0,
    ):
        vlc_bin = self.players.get("vlc")
        if not vlc_bin:
            raise RuntimeError("VLC tidak ditemukan di PC")
        port = pick_ephemeral_localhost_port()
        password = uuid.uuid4().hex[:12]
        cmd = [
            vlc_bin,
            "--extraintf=http",
            "--http-host=127.0.0.1",
            f"--http-port={port}",
            f"--http-password={password}",
        ]
        if not is_playlist:
            cmd.append(f"--meta-title={title}")
        if fullscreen:
            cmd.append("--fullscreen")
        cmd.append(url)
        # Untuk file tunggal gunakan opsi per-item (:start-time); untuk playlist ditangani _delayed_vlc_init
        if not is_playlist and start_sec > 1.0:
            cmd.append(f":start-time={int(start_sec)}")
        self._vlc_port = port
        self._vlc_password = password
        self._proc = subprocess.Popen(
            cmd,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )

    def _launch_browser(self, cast_id: str, items: list[dict], initial_index: int, start_sec: float):
        browser_items = [
            {"title": it["title"], "streamUrl": it["streamUrl"], "isHls": it["isHls"]}
            for it in items
        ]
        self._enqueue_browser_command(
            "load",
            payload={
                "castId": cast_id,
                "items": browser_items,
                "initialIndex": initial_index,
                "positionSec": start_sec,
            },
        )
        # Hanya buka tab baru jika belum ada tab browser yang aktif dalam 4 detik terakhir
        if time.time() - self._browser_last_seen > 4.0:
            webbrowser.open(f"http://127.0.0.1:{self.http_port}/cast")

    def _enqueue_browser_command(self, action: str, value=None, payload=None):
        with self.lock:
            self._browser_cmd_seq += 1
            entry = {"seq": self._browser_cmd_seq, "action": action}
            if value is not None:
                entry["value"] = value
            if payload is not None:
                entry["payload"] = payload
            self._browser_cmds.append(entry)
            if len(self._browser_cmds) > 30:
                self._browser_cmds = self._browser_cmds[-30:]

    def poll_browser(self, since_seq: int) -> dict:
        with self.lock:
            self._browser_last_seen = time.time()
            cmds = [c for c in self._browser_cmds if c["seq"] > since_seq]
            initial = None
            if self.active and self.player == "browser" and self.playlist_items:
                initial = {
                    "castId": self.cast_id,
                    "items": [
                        {"title": it["title"], "streamUrl": it["streamUrl"], "isHls": it["isHls"]}
                        for it in self.playlist_items
                    ],
                    "initialIndex": self.current_index,
                    "positionSec": self.position_sec,
                }
            return {"commands": cmds, "initial": initial}

    def update_browser_state(self, state: dict):
        with self.lock:
            self._browser_last_seen = time.time()
            if not self.active or self.player != "browser":
                return
            if "currentIndex" in state:
                try:
                    idx = int(state["currentIndex"])
                    if 0 <= idx < len(self.playlist_items):
                        self.current_index = idx
                        self.title = self.playlist_items[idx]["title"]
                except Exception:
                    pass
            if "positionSec" in state:
                try:
                    self.position_sec = max(0.0, float(state["positionSec"]))
                except Exception:
                    pass
            if "durationSec" in state:
                try:
                    self.duration_sec = max(0.0, float(state["durationSec"]))
                except Exception:
                    pass
            if "paused" in state:
                self.paused = bool(state["paused"])
            if "speed" in state:
                try:
                    self.speed = max(0.25, min(4.0, float(state["speed"])))
                except Exception:
                    pass
            if "volume" in state:
                try:
                    self.volume = max(0, min(100, int(state["volume"])))
                except Exception:
                    pass
            if "muted" in state:
                self.muted = bool(state["muted"])
            if "ended" in state:
                self.ended = bool(state["ended"])

    def _mpv_ipc_command(self, command: list):
        pipe_path = self._mpv_pipe_path
        if not pipe_path:
            return None
        with self.ipc_lock:
            self._mpv_req_id += 1
            req_id = self._mpv_req_id
            payload = (json.dumps({"command": command, "request_id": req_id}) + "\n").encode("utf-8")
            if os.name == "nt":
                try:
                    ctypes.windll.kernel32.WaitNamedPipeW(pipe_path, 350)
                except Exception:
                    pass
                for attempt in range(3):
                    try:
                        with open(pipe_path, "r+b", buffering=0) as f:
                            f.write(payload)
                            deadline = time.time() + 0.6
                            buf = b""
                            while time.time() < deadline:
                                chunk = f.readline()
                                if not chunk:
                                    break
                                buf = chunk.strip()
                                if not buf:
                                    continue
                                try:
                                    resp = json.loads(buf.decode("utf-8", errors="ignore"))
                                    if resp.get("request_id") == req_id:
                                        return resp
                                except Exception:
                                    continue
                        return None
                    except OSError:
                        if attempt < 2:
                            time.sleep(0.08)
                        continue
                return None
            else:
                sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
                sock.settimeout(0.6)
                try:
                    sock.connect(pipe_path)
                    sock.sendall(payload)
                    f = sock.makefile("rb")
                    deadline = time.time() + 0.6
                    while time.time() < deadline:
                        line = f.readline()
                        if not line:
                            break
                        try:
                            resp = json.loads(line.decode("utf-8", errors="ignore"))
                            if resp.get("request_id") == req_id:
                                return resp
                        except Exception:
                            continue
                except Exception:
                    return None
                finally:
                    try:
                        sock.close()
                    except Exception:
                        pass
                return None

    def _vlc_http_request(self, command: str | None = None, params: dict | None = None) -> dict | None:
        if self._vlc_port <= 0:
            return None
        qs_parts = []
        if command:
            qs_parts.append("command=" + urllib.parse.quote(command))
        if params:
            for k, v in params.items():
                qs_parts.append(f"{urllib.parse.quote(str(k))}={urllib.parse.quote(str(v))}")
        path = "/requests/status.json" + (("?" + "&".join(qs_parts)) if qs_parts else "")
        token = base64.b64encode(f":{self._vlc_password}".encode("utf-8")).decode("ascii")
        conn = http.client.HTTPConnection("127.0.0.1", self._vlc_port, timeout=1.2)
        try:
            conn.request("GET", path, headers={"Authorization": f"Basic {token}"})
            resp = conn.getresponse()
            body = resp.read()
            if resp.status == 200 and body:
                return json.loads(body.decode("utf-8", errors="ignore"))
        except Exception:
            return None
        finally:
            try:
                conn.close()
            except Exception:
                pass
        return None

    def _poll_loop(self):
        while True:
            time.sleep(0.65)
            if not self.active:
                continue
            player = self.player
            if player == "mpv":
                proc = self._proc
                if proc is not None and proc.poll() is not None:
                    rc = proc.returncode
                    if rc not in (0, None):
                        print(f"[Cast] {player} berhenti dengan kode {rc}")
                    with self.lock:
                        self.active = False
                        self.ended = True
                    continue
                pos_r = self._mpv_ipc_command(["get_property", "time-pos"])
                dur_r = self._mpv_ipc_command(["get_property", "duration"])
                pause_r = self._mpv_ipc_command(["get_property", "pause"])
                vol_r = self._mpv_ipc_command(["get_property", "volume"])
                mute_r = self._mpv_ipc_command(["get_property", "mute"])
                eof_r = self._mpv_ipc_command(["get_property", "eof-reached"])
                pl_pos_r = self._mpv_ipc_command(["get_property", "playlist-pos"])
                speed_r = self._mpv_ipc_command(["get_property", "speed"])
                tracks_r = self._mpv_ipc_command(["get_property", "track-list"])
                # Begitu episode awal sudah mulai memutar, bersihkan properti global 'start'
                # agar tombol Next (>|) / Auto-Next di mpv selalu mulai dari 00:00!
                if not self._mpv_start_cleared and pos_r and isinstance(pos_r.get("data"), (int, float)):
                    self._mpv_ipc_command(["set_property", "start", "none"])
                    self._mpv_start_cleared = True
                parsed_subs, parsed_audios = self._parse_mpv_track_list(
                    tracks_r.get("data") if tracks_r else None
                )
                with self.lock:
                    if not self.active or self.player != "mpv":
                        continue
                    if pl_pos_r and isinstance(pl_pos_r.get("data"), int):
                        p_idx = pl_pos_r["data"]
                        if 0 <= p_idx < len(self.playlist_items):
                            self.current_index = p_idx
                            self.title = self.playlist_items[p_idx]["title"]
                    if pos_r and isinstance(pos_r.get("data"), (int, float)):
                        self.position_sec = max(0.0, float(pos_r["data"]))
                    if dur_r and isinstance(dur_r.get("data"), (int, float)):
                        self.duration_sec = max(0.0, float(dur_r["data"]))
                    if pause_r and isinstance(pause_r.get("data"), bool):
                        self.paused = pause_r["data"]
                    if speed_r and isinstance(speed_r.get("data"), (int, float)):
                        self.speed = max(0.25, min(4.0, float(speed_r["data"])))
                    if tracks_r and isinstance(tracks_r.get("data"), list):
                        self.sub_tracks = parsed_subs
                        self.audio_tracks = parsed_audios
                    if vol_r and isinstance(vol_r.get("data"), (int, float)):
                        self.volume = max(0, min(100, int(round(vol_r["data"]))))
                    if mute_r and isinstance(mute_r.get("data"), bool):
                        self.muted = mute_r["data"]
                    if eof_r and isinstance(eof_r.get("data"), bool):
                        self.ended = eof_r["data"]
            elif player == "vlc":
                proc = self._proc
                if proc is not None and proc.poll() is not None:
                    rc = proc.returncode
                    if rc not in (0, None):
                        print(f"[Cast] {player} berhenti dengan kode {rc}")
                    with self.lock:
                        self.active = False
                        self.ended = True
                    continue
                st = self._vlc_http_request()
                if st:
                    with self.lock:
                        if not self.active or self.player != "vlc":
                            continue
                        if isinstance(st.get("time"), (int, float)):
                            self.position_sec = max(0.0, float(st["time"]))
                        if isinstance(st.get("length"), (int, float)):
                            self.duration_sec = max(0.0, float(st["length"]))
                        vlc_state = str(st.get("state") or "")
                        self.paused = vlc_state == "paused"
                        self.ended = vlc_state == "stopped" and self.position_sec > 0
                        if isinstance(st.get("rate"), (int, float)):
                            self.speed = max(0.25, min(4.0, float(st["rate"])))
                        if isinstance(st.get("volume"), (int, float)):
                            raw_vol = max(0.0, float(st["volume"]))
                            self.volume = max(0, min(100, int(round(raw_vol * 100.0 / 256.0))))
                            self.muted = raw_vol <= 0.5
                        if len(self.playlist_items) > 1:
                            meta = (st.get("information") or {}).get("category", {}).get("meta") or {}
                            meta_fn = str(meta.get("filename") or "")
                            meta_title = str(meta.get("title") or "")
                            matched_idx = None
                            m_idx = re.search(r"/api/cast/item/[^/]+/(\d+)/", meta_fn)
                            if m_idx:
                                cand_i = int(m_idx.group(1))
                                if 0 <= cand_i < len(self.playlist_items):
                                    matched_idx = cand_i
                            elif meta_title:
                                for pi, pit in enumerate(self.playlist_items):
                                    if pit["title"] == meta_title:
                                        matched_idx = pi
                                        break
                            if matched_idx is not None:
                                self.current_index = matched_idx
                                self.title = self.playlist_items[matched_idx]["title"]

    def send_command(self, action: str, value=None) -> dict:
        act = (action or "").strip().lower()
        if act == "stop":
            return self.stop_cast()
        if not self.active:
            return {"ok": False, "error": "Tidak ada sesi Cast aktif"}

        player = self.player
        if player == "mpv":
            if act == "play":
                self._mpv_ipc_command(["set_property", "pause", False])
                self.paused = False
            elif act == "pause":
                self._mpv_ipc_command(["set_property", "pause", True])
                self.paused = True
            elif act == "toggle":
                self._mpv_ipc_command(["cycle", "pause"])
                self.paused = not self.paused
            elif act == "seek" and value is not None:
                target = max(0.0, float(value))
                self._mpv_ipc_command(["seek", target, "absolute"])
                self.position_sec = target
            elif act == "seek_delta" and value is not None:
                delta = float(value)
                self._mpv_ipc_command(["seek", delta, "relative"])
                self.position_sec = max(0.0, self.position_sec + delta)
            elif act == "volume" and value is not None:
                vol = max(0, min(100, int(round(float(value)))))
                self._mpv_ipc_command(["set_property", "volume", vol])
                self._mpv_ipc_command(["set_property", "mute", False])
                self.volume = vol
                self.muted = False
            elif act == "mute":
                target_mute = bool(value) if isinstance(value, bool) else (not self.muted)
                self._mpv_ipc_command(["set_property", "mute", target_mute])
                self.muted = target_mute
            elif act == "fullscreen":
                self._mpv_ipc_command(["cycle", "fullscreen"])
            elif act == "next":
                self._mpv_ipc_command(["set_property", "start", "none"])
                self._mpv_start_cleared = True
                self._mpv_ipc_command(["playlist-next", "weak"])
                if self.current_index + 1 < len(self.playlist_items):
                    self.current_index += 1
                    self.title = self.playlist_items[self.current_index]["title"]
                    self.position_sec = 0.0
            elif act == "prev":
                self._mpv_ipc_command(["set_property", "start", "none"])
                self._mpv_start_cleared = True
                self._mpv_ipc_command(["playlist-prev", "weak"])
                if self.current_index > 0:
                    self.current_index -= 1
                    self.title = self.playlist_items[self.current_index]["title"]
                    self.position_sec = 0.0
            elif act == "jump" and value is not None:
                idx = max(0, min(len(self.playlist_items) - 1, int(value)))
                self._mpv_ipc_command(["set_property", "start", "none"])
                self._mpv_start_cleared = True
                self._mpv_ipc_command(["set_property", "playlist-pos", idx])
                if 0 <= idx < len(self.playlist_items):
                    self.current_index = idx
                    self.title = self.playlist_items[idx]["title"]
            elif act == "speed" and value is not None:
                spd = max(0.25, min(4.0, float(value)))
                self._mpv_ipc_command(["set_property", "speed", spd])
                self.speed = spd
            elif act == "sub_track" and value is not None:
                raw_sid = str(value).strip()
                if raw_sid.lower() in ("no", "off", "none", "-1", "0"):
                    self._mpv_ipc_command(["set_property", "sid", "no"])
                    self.sub_tracks = [{**t, "selected": False} for t in self.sub_tracks]
                else:
                    try:
                        sid_int = int(raw_sid)
                        self._mpv_ipc_command(["set_property", "sid", sid_int])
                        self.sub_tracks = [{**t, "selected": t["id"] == str(sid_int)} for t in self.sub_tracks]
                    except ValueError:
                        pass
            elif act == "audio_track" and value is not None:
                raw_aid = str(value).strip()
                try:
                    aid_int = int(raw_aid)
                    self._mpv_ipc_command(["set_property", "aid", aid_int])
                    self.audio_tracks = [{**t, "selected": t["id"] == str(aid_int)} for t in self.audio_tracks]
                except ValueError:
                    pass
        elif player == "vlc":
            if act == "play":
                self._vlc_http_request("pl_forceresume")
                self.paused = False
            elif act == "pause":
                self._vlc_http_request("pl_forcepause")
                self.paused = True
            elif act == "toggle":
                self._vlc_http_request("pl_pause")
                self.paused = not self.paused
            elif act == "seek" and value is not None:
                target = max(0.0, float(value))
                self._vlc_http_request("seek", {"val": str(int(target))})
                self.position_sec = target
            elif act == "seek_delta" and value is not None:
                delta = int(round(float(value)))
                sign = "+" if delta >= 0 else ""
                self._vlc_http_request("seek", {"val": f"{sign}{delta}"})
                self.position_sec = max(0.0, self.position_sec + delta)
            elif act == "volume" and value is not None:
                vol = max(0, min(100, int(round(float(value)))))
                vlc_vol = int(round(vol * 256.0 / 100.0))
                self._vlc_http_request("volume", {"val": str(vlc_vol)})
                self.volume = vol
                self.muted = vol == 0
            elif act == "mute":
                target_mute = bool(value) if isinstance(value, bool) else (not self.muted)
                vlc_vol = 0 if target_mute else int(round(max(20, self.volume) * 256.0 / 100.0))
                self._vlc_http_request("volume", {"val": str(vlc_vol)})
                self.muted = target_mute
            elif act == "fullscreen":
                self._vlc_http_request("fullscreen")
            elif act == "next":
                self._vlc_http_request("pl_next")
                if self.current_index + 1 < len(self.playlist_items):
                    self.current_index += 1
                    self.title = self.playlist_items[self.current_index]["title"]
            elif act == "prev":
                self._vlc_http_request("pl_previous")
                if self.current_index > 0:
                    self.current_index -= 1
                    self.title = self.playlist_items[self.current_index]["title"]
            elif act == "jump" and value is not None:
                idx = max(0, min(len(self.playlist_items) - 1, int(value)))
                if self._vlc_jump_to_index(idx):
                    self.current_index = idx
                    self.title = self.playlist_items[idx]["title"]
            elif act == "speed" and value is not None:
                spd = max(0.25, min(4.0, float(value)))
                self._vlc_http_request("rate", {"val": f"{spd:.2f}"})
                self.speed = spd
            elif act == "sub_track" and value is not None:
                raw_sid = str(value).strip()
                vlc_sid = -1 if raw_sid.lower() in ("no", "off", "none", "-1", "0") else int(raw_sid)
                self._vlc_http_request("subtitle_track", {"val": str(vlc_sid)})
            elif act == "audio_track" and value is not None:
                self._vlc_http_request("audio_track", {"val": str(int(str(value).strip()))})
        else:
            self._enqueue_browser_command(act, value=value)
            if act == "play":
                self.paused = False
            elif act == "pause":
                self.paused = True
            elif act == "toggle":
                self.paused = not self.paused
            elif act == "seek" and value is not None:
                self.position_sec = max(0.0, float(value))
            elif act == "seek_delta" and value is not None:
                self.position_sec = max(0.0, self.position_sec + float(value))
            elif act == "volume" and value is not None:
                self.volume = max(0, min(100, int(round(float(value)))))
                self.muted = False
            elif act == "mute":
                self.muted = bool(value) if isinstance(value, bool) else (not self.muted)
            elif act == "next" and self.current_index + 1 < len(self.playlist_items):
                self.current_index += 1
                self.title = self.playlist_items[self.current_index]["title"]
                self.position_sec = 0.0
            elif act == "prev" and self.current_index > 0:
                self.current_index -= 1
                self.title = self.playlist_items[self.current_index]["title"]
                self.position_sec = 0.0
            elif act == "jump" and value is not None:
                idx = max(0, min(len(self.playlist_items) - 1, int(value)))
                self.current_index = idx
                self.title = self.playlist_items[idx]["title"]
                self.position_sec = 0.0
            elif act == "speed" and value is not None:
                self.speed = max(0.25, min(4.0, float(value)))

        return {"ok": True, **self.get_status()}

    def _stop_backend_only(self):
        if self.player == "mpv" and self._mpv_pipe_path:
            try:
                self._mpv_ipc_command(["quit"])
            except Exception:
                pass
        elif self.player == "browser":
            self._enqueue_browser_command("stop")

        proc = self._proc
        self._proc = None
        if proc is not None:
            try:
                if proc.poll() is None:
                    proc.terminate()
                    try:
                        proc.wait(timeout=1.5)
                    except Exception:
                        proc.kill()
            except Exception:
                pass
        self._mpv_pipe_path = None
        self._vlc_port = 0
        self._vlc_password = ""

    def stop_cast(self) -> dict:
        with self.lock:
            final_pos = self.position_sec
            final_dur = self.duration_sec
            final_idx = self.current_index
            final_total = len(self.playlist_items)
            final_title = self.title
            final_cast_id = self.cast_id or ""
        self._stop_backend_only()
        with self.lock:
            self.active = False
            self.ended = False
            self.paused = False
            self.speed = 1.0
            self.sub_tracks = []
            self.audio_tracks = []
        return {
            "ok": True,
            "active": False,
            "castId": final_cast_id,
            "title": final_title,
            "currentIndex": final_idx,
            "totalItems": final_total,
            "positionSec": round(final_pos, 2),
            "durationSec": round(final_dur, 2),
        }

    @staticmethod
    def _parse_mpv_track_list(track_list) -> tuple[list[dict], list[dict]]:
        if not isinstance(track_list, list):
            return [], []
        subs: list[dict] = []
        audios: list[dict] = []
        for tr in track_list:
            if not isinstance(tr, dict):
                continue
            ttype = tr.get("type")
            tid = tr.get("id")
            if tid is None or ttype not in ("sub", "audio"):
                continue
            lang = str(tr.get("lang") or "").strip()
            t_title = str(tr.get("title") or "").strip()
            codec = str(tr.get("codec") or "").strip()
            parts = []
            if t_title:
                parts.append(t_title)
            if lang and lang.lower() not in t_title.lower():
                parts.append(lang.upper())
            if not parts and codec:
                parts.append(codec.upper())
            label = " • ".join(parts) if parts else f"Track {tid}"
            entry = {
                "id": str(tid),
                "label": label,
                "lang": lang,
                "selected": bool(tr.get("selected")),
            }
            if ttype == "sub":
                subs.append(entry)
            else:
                audios.append(entry)
        return subs, audios

    def get_status(self) -> dict:
        with self.lock:
            return {
                "active": self.active,
                "castId": self.cast_id or "",
                "player": self.player,
                "availablePlayers": self.available_player_names(),
                "title": self.title,
                "currentIndex": self.current_index,
                "totalItems": len(self.playlist_items),
                "positionSec": round(self.position_sec, 2),
                "durationSec": round(self.duration_sec, 2),
                "paused": self.paused,
                "speed": round(self.speed, 2),
                "volume": self.volume,
                "muted": self.muted,
                "ended": self.ended,
                "subTracks": list(self.sub_tracks),
                "audioTracks": list(self.audio_tracks),
                "error": self.error,
            }


def rewrite_hls_manifest(manifest_text: str, base_url: str, cast_id: str, item_index: int | None = None) -> str:
    """Menulis ulang seluruh URI di playlist HLS (.m3u8) agar melewati proxy header/cookie relay.py."""
    def to_proxy(raw_uri: str) -> str:
        abs_url = urllib.parse.urljoin(base_url, raw_uri.strip())
        if item_index is not None:
            return f"/api/cast/item/{cast_id}/{item_index}/sub?u=" + urllib.parse.quote(abs_url, safe="")
        return f"/api/cast/proxy/{cast_id}/sub?u=" + urllib.parse.quote(abs_url, safe="")

    out_lines = []
    for line in manifest_text.splitlines():
        stripped = line.strip()
        if not stripped:
            out_lines.append(line)
            continue
        if stripped.startswith("#"):
            # Tulis ulang atribut URI="..." (mis. #EXT-X-KEY, #EXT-X-MAP, #EXT-X-MEDIA)
            rewritten = re.sub(
                r'URI="([^"]+)"',
                lambda m: f'URI="{to_proxy(m.group(1))}"',
                line,
            )
            out_lines.append(rewritten)
        else:
            out_lines.append(to_proxy(stripped))
    return "\n".join(out_lines) + "\n"


def _parse_content_range_bounds(content_range: str | None):
    """Mem-parse header 'Content-Range: bytes start-end/total' menjadi (start, end, total)."""
    if not content_range:
        return None
    m = re.match(r"bytes\s+(\d+)-(\d+)/(\d+|\*)", content_range.strip(), re.IGNORECASE)
    if not m:
        return None
    start = int(m.group(1))
    end = int(m.group(2))
    total = int(m.group(3)) if m.group(3).isdigit() else None
    return start, end, total


def proxy_cast_stream(
    handler: http.server.BaseHTTPRequestHandler,
    target_url: str,
    headers: dict,
    cast_id: str,
    is_hls_hint: bool,
    head_only: bool = False,
    slice_offset: int = 0,
    slice_length: int = 0,
    mime_type_hint: str = "video/mp4",
    item_index: int | None = None,
):
    """Mem-proxy stream HTTP/HTTPS/LAN dengan penerusan Range + header/cookie, rewrite HLS, direct ZIP/RAR slice, dan auto-resume upstream."""
    base_req_headers = {"User-Agent": DESKTOP_UA}
    for k, v in (headers or {}).items():
        lk = k.lower()
        if lk in ("host", "connection", "content-length", "accept-encoding", "range"):
            continue
        base_req_headers[k] = v

    range_hdr = handler.headers.get("Range")
    ctx = ssl._create_unverified_context()

    # Jalur khusus Direct Byte-Slice untuk Remote ZIP / RAR Store (-m0):
    # PC mengunduh langsung rentang byte episode dari URL sumber (Google Drive/Pixeldrain/dll) tanpa lewat HP!
    if slice_length > 0:
        parsed_slice = parse_range(range_hdr, slice_length) if range_hdr else None
        if range_hdr and parsed_slice is None:
            handler.send_response(416)
            handler.send_header("Content-Range", f"bytes */{slice_length}")
            handler.send_header("Content-Length", "0")
            handler.send_header("Connection", "close")
            handler.end_headers()
            return
        rel_start = parsed_slice[0] if parsed_slice else 0
        rel_end = parsed_slice[1] if parsed_slice else (slice_length - 1)
        out_len = rel_end - rel_start + 1
        abs_start = slice_offset + rel_start
        abs_end = slice_offset + rel_end

        handler.send_response(206 if parsed_slice else 200)
        handler.send_header("Content-Type", mime_type_hint or "video/mp4")
        handler.send_header("Accept-Ranges", "bytes")
        handler.send_header("Content-Length", str(out_len))
        if parsed_slice:
            handler.send_header("Content-Range", f"bytes {rel_start}-{rel_end}/{slice_length}")
        handler.send_header("Access-Control-Allow-Origin", "*")
        handler.send_header("Connection", "close")
        handler.end_headers()
        if head_only:
            return

        bytes_sent = 0
        retry = 0
        cur_url = target_url
        while bytes_sent < out_len and retry < 8:
            req_start = abs_start + bytes_sent
            req_hdrs = dict(base_req_headers)
            req_hdrs["Range"] = f"bytes={req_start}-{abs_end}"
            try:
                req = urllib.request.Request(cur_url, headers=req_hdrs, method="GET")
                with urllib.request.urlopen(req, timeout=60, context=ctx) as resp:
                    cur_url = resp.geturl() or cur_url
                    st = getattr(resp, "status", 200)
                    if st != 206 and not (st == 200 and req_start == 0):
                        retry += 1
                        time.sleep(min(0.3 * retry, 2.0))
                        continue
                    progressed = False
                    since_flush = 0
                    while bytes_sent < out_len:
                        rem = out_len - bytes_sent
                        chunk = resp.read(min(65536, rem))
                        if not chunk:
                            break
                        handler.wfile.write(chunk)
                        n = len(chunk)
                        bytes_sent += n
                        since_flush += n
                        progressed = True
                        if since_flush >= 262144:
                            handler.wfile.flush()
                            since_flush = 0
                    handler.wfile.flush()
                    if progressed:
                        retry = 0
                    else:
                        retry += 1
                        time.sleep(min(0.3 * retry, 2.0))
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                return
            except Exception as exc:
                retry += 1
                print(f"[CastSlice] Retry #{retry} di offset {bytes_sent}/{out_len}: {exc}")
                time.sleep(min(0.35 * retry, 2.5))
        return

    def build_request(range_override: str | None, method: str = "GET"):
        hdrs = dict(base_req_headers)
        if range_override and not is_hls_hint:
            hdrs["Range"] = range_override
        return urllib.request.Request(target_url, headers=hdrs, method=method)

    headers_sent = False
    bytes_sent = 0
    stream_start = 0
    expected_len: int | None = None
    supports_ranges = False
    resolved_url = target_url

    try:
        req = build_request(range_hdr, method="HEAD" if head_only else "GET")
        with urllib.request.urlopen(req, timeout=60, context=ctx) as resp:
            status = getattr(resp, "status", 200)
            resolved_url = resp.geturl() or target_url
            ctype = resp.headers.get("Content-Type") or "application/octet-stream"
            is_manifest = (
                not head_only
                and (
                    "mpegurl" in ctype.lower()
                    or resolved_url.split("?", 1)[0].lower().endswith(".m3u8")
                    or (is_hls_hint and "text" in ctype.lower())
                )
            )
            if is_manifest:
                raw_bytes = resp.read()
                text = raw_bytes.decode("utf-8", errors="replace")
                if "#EXTM3U" in text:
                    rewritten = rewrite_hls_manifest(text, resolved_url, cast_id, item_index=item_index).encode("utf-8")
                    handler.send_response(200)
                    handler.send_header("Content-Type", "application/vnd.apple.mpegurl; charset=utf-8")
                    handler.send_header("Content-Length", str(len(rewritten)))
                    handler.send_header("Access-Control-Allow-Origin", "*")
                    handler.send_header("Connection", "close")
                    handler.end_headers()
                    handler.wfile.write(rewritten)
                    return

            cr_bounds = _parse_content_range_bounds(resp.headers.get("Content-Range"))
            cl_hdr = resp.headers.get("Content-Length")
            if cr_bounds:
                stream_start = cr_bounds[0]
                expected_len = cr_bounds[1] - cr_bounds[0] + 1
                supports_ranges = True
            elif cl_hdr and cl_hdr.isdigit():
                expected_len = int(cl_hdr)
                supports_ranges = "bytes" in (resp.headers.get("Accept-Ranges") or "").lower() or status == 206
            else:
                supports_ranges = "bytes" in (resp.headers.get("Accept-Ranges") or "").lower()

            handler.send_response(status)
            handler.send_header("Content-Type", ctype)
            for passthrough in ("Content-Length", "Content-Range", "Accept-Ranges"):
                val = resp.headers.get(passthrough)
                if val:
                    handler.send_header(passthrough, val)
            if not resp.headers.get("Accept-Ranges"):
                handler.send_header("Accept-Ranges", "bytes")
            handler.send_header("Access-Control-Allow-Origin", "*")
            handler.send_header("Connection", "close")
            handler.end_headers()
            headers_sent = True

            if head_only:
                return

            since_flush = 0
            try:
                while True:
                    chunk = resp.read(65536)
                    if not chunk:
                        break
                    handler.wfile.write(chunk)
                    n = len(chunk)
                    bytes_sent += n
                    since_flush += n
                    if since_flush >= 262144:
                        handler.wfile.flush()
                        since_flush = 0
                handler.wfile.flush()
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                return
            except Exception as read_err:
                if not supports_ranges or expected_len is None or bytes_sent >= expected_len:
                    raise read_err
                print(f"[CastProxy] Upstream terputus di byte {bytes_sent}/{expected_len} ({read_err}), auto-resume...")

        # Jika upstream menutup koneksi lebih awal sebelum expected_len selesai, lanjutkan otomatis via Range!
        resume_attempt = 0
        while (
            headers_sent
            and supports_ranges
            and expected_len is not None
            and bytes_sent < expected_len
            and resume_attempt < 8
        ):
            resume_attempt += 1
            next_start = stream_start + bytes_sent
            next_end = stream_start + expected_len - 1
            time.sleep(min(0.25 * resume_attempt, 2.0))
            try:
                resume_hdrs = dict(base_req_headers)
                resume_hdrs["Range"] = f"bytes={next_start}-{next_end}"
                resume_req = urllib.request.Request(resolved_url, headers=resume_hdrs, method="GET")
                with urllib.request.urlopen(resume_req, timeout=60, context=ctx) as r_resp:
                    r_status = getattr(r_resp, "status", 200)
                    if r_status != 206:
                        break
                    progressed = False
                    since_flush = 0
                    while bytes_sent < expected_len:
                        rem = expected_len - bytes_sent
                        chunk = r_resp.read(min(65536, rem))
                        if not chunk:
                            break
                        handler.wfile.write(chunk)
                        n = len(chunk)
                        bytes_sent += n
                        since_flush += n
                        progressed = True
                        if since_flush >= 262144:
                            handler.wfile.flush()
                            since_flush = 0
                    handler.wfile.flush()
                    if progressed:
                        resume_attempt = 0
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                return
            except Exception as res_err:
                print(f"[CastProxy] Retry resume #{resume_attempt} gagal di byte {bytes_sent}/{expected_len}: {res_err}")
                continue
    except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
        pass
    except urllib.error.HTTPError as he:
        if not headers_sent:
            try:
                handler.send_response(he.code)
                handler.send_header("Content-Length", "0")
                handler.send_header("Connection", "close")
                handler.end_headers()
            except Exception:
                pass
    except Exception as exc:
        if not headers_sent:
            try:
                err = json.dumps({"error": str(exc)}).encode("utf-8")
                handler.send_response(502)
                handler.send_header("Content-Type", "application/json")
                handler.send_header("Content-Length", str(len(err)))
                handler.send_header("Connection", "close")
                handler.end_headers()
                handler.wfile.write(err)
            except Exception:
                pass


class RelayManager:
    def __init__(self, cache_dir: Path, http_port: int, mpv_path: str = "", vlc_path: str = ""):
        self.cache_dir = cache_dir
        self.http_port = http_port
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

    def create_or_get_session(self, payload: dict) -> RelaySession:
        token = str(payload.get("token") or uuid.uuid4().hex[:16])
        with self.lock:
            existing = self.sessions.get(token)
            if existing and not existing.cancelled and existing.error is None:
                existing.touch()
                return existing
            if existing:
                existing.cancel()
                self.sessions.pop(token, None)

            if len(self.sessions) >= 3:
                idle_keys = [k for k, s in self.sessions.items() if s.active_streams <= 0]
                pool = idle_keys if idle_keys else list(self.sessions.keys())
                oldest_key = min(pool, key=lambda k: self.sessions[k].last_touch)
                self.sessions.pop(oldest_key).cancel()

            sess = RelaySession(
                session_id=token,
                remote_url=str(payload.get("remoteUrl") or ""),
                headers=payload.get("headers") or {},
                entry_name=str(payload.get("entryName") or ""),
                expected_size=int(payload.get("expectedSize") or 0),
                header_offset=int(payload.get("headerOffset") or 0),
                data_offset=int(payload.get("dataOffset") or 0),
                compressed_size=int(payload.get("compressedSize") or 0),
                is_solid=bool(payload.get("isSolid", False)),
                cache_dir=self.cache_dir,
                native_libarchive=self.native_la,
                cli_extractor_name=self.cli_extractor_name or "",
                cli_extractor_path=self.cli_extractor_path or "",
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
                    if sess.is_idle(now, IDLE_SESSION_TTL_SEC):
                        stale.append(self.sessions.pop(sid))
            for sess in stale:
                print(f"[Relay] Auto-cleanup idle session: {sess.entry_name}")
                sess.cancel()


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

        def _send_json(self, code: int, obj: dict):
            data = json.dumps(obj).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Connection", "close")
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
                        "version": 3,
                        "host": manager.host_name,
                        "port": manager.http_port,
                        "extractor": manager.extractor_label,
                        "freeMb": manager.free_space_mb(),
                        "activeSessions": len(manager.sessions),
                        "castSupported": True,
                        "availablePlayers": manager.cast.available_player_names(),
                        "castActive": manager.cast.active,
                    },
                )
                return

            if path == "/cast":
                html = CAST_WEB_PLAYER_HTML.encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(html)))
                self.send_header("Cache-Control", "no-store")
                self.send_header("Connection", "close")
                self.end_headers()
                self.wfile.write(html)
                return

            if path == "/api/cast/status":
                self._send_json(200, manager.cast.get_status())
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
                if item.get("relay_sid"):
                    sess = manager.get_session(item["relay_sid"])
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
            length = int(self.headers.get("Content-Length") or "0")
            raw = self.rfile.read(length) if length > 0 else b"{}"
            try:
                payload = json.loads(raw.decode("utf-8"))
            except Exception:
                self._send_json(400, {"error": "Payload JSON tidak valid"})
                return

            if path == "/api/session":
                if not payload.get("remoteUrl"):
                    self._send_json(400, {"error": "remoteUrl wajib diisi"})
                    return
                sess = manager.create_or_get_session(payload)
                self._send_json(200, sess.get_progress())
                return

            if path == "/api/cast/start":
                res = manager.cast.start_cast(payload, manager)
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/cast/command":
                res = manager.cast.send_command(payload.get("action"), payload.get("value"))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/cast/browser/state":
                manager.cast.update_browser_state(payload)
                self._send_json(200, {"ok": True})
                return

            self._send_json(404, {"error": "Not Found"})

        def do_DELETE(self):
            path = self.path.split("?", 1)[0]
            if path == "/api/cast":
                self._send_json(200, manager.cast.stop_cast())
                return
            if path.startswith("/api/session/"):
                sid = path[len("/api/session/"):].strip("/")
                manager.delete_session(sid)
                self._send_json(200, {"ok": True})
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
                        "version": 3,
                        "host": manager.host_name,
                        "port": manager.http_port,
                        "extractor": manager.extractor_label,
                        "freeMb": manager.free_space_mb(),
                        "castSupported": True,
                        "availablePlayers": manager.cast.available_player_names(),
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
    parser = argparse.ArgumentParser(description="SuzuDownloader PC/Laptop RAR Companion Relay v2")
    parser.add_argument("--port", type=int, default=DEFAULT_HTTP_PORT, help="Port HTTP Relay (default: 8765)")
    parser.add_argument("--cache-dir", type=str, default="", help="Folder cache sementara")
    parser.add_argument("--mpv-path", type=str, default="", help="Path manual ke mpv.exe (opsional)")
    parser.add_argument("--vlc-path", type=str, default="", help="Path manual ke vlc.exe (opsional)")
    args = parser.parse_args()

    cache_dir = Path(args.cache_dir) if args.cache_dir else Path(tempfile.gettempdir()) / "suzu_rar_relay_cache"
    manager = RelayManager(
        cache_dir=cache_dir,
        http_port=args.port,
        mpv_path=args.mpv_path,
        vlc_path=args.vlc_path,
    )

    print(f"[Relay] Engine aktif: {manager.extractor_label}")
    for p_name in manager.cast.available_player_names():
        print(f"[Relay] Cast Player: {p_name} -> {manager.cast.players.get(p_name)}")
    threading.Thread(target=run_udp_discovery_responder, args=(manager,), daemon=True).start()
    threading.Thread(target=manager.cleanup_idle_loop, daemon=True).start()

    lan_ips = get_local_lan_ips()
    ip_hint = ", ".join(f"{ip}:{args.port}" for ip in lan_ips) if lan_ips else f"0.0.0.0:{args.port}"
    print(f"[Relay] Suzu RAR Relay v2 aktif di http://{ip_hint} (Host: {manager.host_name})")
    print(f"[Relay] Cache sementara: {cache_dir} (tersedia ~{manager.free_space_mb()} MB)")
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
