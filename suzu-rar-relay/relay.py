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
import concurrent.futures
import ctypes
import http.client
import http.server
import json
import os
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
import urllib.parse
import uuid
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

class RelayManager:
    def __init__(self, cache_dir: Path, http_port: int):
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

        def do_GET(self):
            path = self.path.split("?", 1)[0]
            if path == "/health":
                self._send_json(
                    200,
                    {
                        "ok": True,
                        "app": "suzu-rar-relay",
                        "version": 2,
                        "host": manager.host_name,
                        "port": manager.http_port,
                        "extractor": manager.extractor_label,
                        "freeMb": manager.free_space_mb(),
                        "activeSessions": len(manager.sessions),
                    },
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
                total_size = max(sess.total_bytes, sess.written_bytes, sess.expected_size)
                if total_size <= 0:
                    self._send_json(416, {"error": "Ukuran kosong"})
                    return

                range_hdr = self.headers.get("Range")
                parsed = parse_range(range_hdr, total_size) if range_hdr else None
                start = parsed[0] if parsed else 0
                end = parsed[1] if parsed else total_size - 1
                content_len = end - start + 1

                self.send_response(206 if parsed else 200)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Accept-Ranges", "bytes")
                self.send_header("Content-Length", str(content_len))
                if parsed:
                    self.send_header("Content-Range", f"bytes {start}-{end}/{total_size}")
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
                return

            self._send_json(404, {"error": "Not Found"})

        def do_POST(self):
            path = self.path.split("?", 1)[0]
            if path != "/api/session":
                self._send_json(404, {"error": "Not Found"})
                return
            length = int(self.headers.get("Content-Length") or "0")
            raw = self.rfile.read(length) if length > 0 else b"{}"
            try:
                payload = json.loads(raw.decode("utf-8"))
            except Exception:
                self._send_json(400, {"error": "Payload JSON tidak valid"})
                return
            if not payload.get("remoteUrl"):
                self._send_json(400, {"error": "remoteUrl wajib diisi"})
                return
            sess = manager.create_or_get_session(payload)
            self._send_json(200, sess.get_progress())

        def do_DELETE(self):
            path = self.path.split("?", 1)[0]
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
                        "version": 2,
                        "host": manager.host_name,
                        "port": manager.http_port,
                        "extractor": manager.extractor_label,
                        "freeMb": manager.free_space_mb(),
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


def main():
    parser = argparse.ArgumentParser(description="SuzuDownloader PC/Laptop RAR Companion Relay v2")
    parser.add_argument("--port", type=int, default=DEFAULT_HTTP_PORT, help="Port HTTP Relay (default: 8765)")
    parser.add_argument("--cache-dir", type=str, default="", help="Folder cache sementara")
    args = parser.parse_args()

    cache_dir = Path(args.cache_dir) if args.cache_dir else Path(tempfile.gettempdir()) / "suzu_rar_relay_cache"
    manager = RelayManager(cache_dir=cache_dir, http_port=args.port)

    print(f"[Relay] Engine aktif: {manager.extractor_label}")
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
        for sid in list(manager.sessions.keys()):
            manager.delete_session(sid)


if __name__ == "__main__":
    main()
