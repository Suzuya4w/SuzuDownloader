"""PC file transfer & direct-to-PC download manager for Suzu PC Companion Relay.

Supports three flows (zero external dependencies, Python 3 stdlib only):
1. Save buffered RAR relay session directly from PC temp cache to permanent PC save directory.
2. Direct PC-to-Internet remote downloads (HTTP/HTTPS files + HLS .m3u8 playlists) with custom headers.
3. Streaming binary file uploads from Android over local Wi-Fi (chunked, constant RAM).
"""

from __future__ import annotations

import concurrent.futures
import os
import re
import shutil
import ssl
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

DEFAULT_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)
STREAM_CHUNK_BYTES = 256 * 1024
MAX_HISTORY_TASKS = 40
ILLEGAL_FILENAME_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]+')


def default_pc_save_dir() -> Path:
    return Path.home() / "Downloads" / "SuzuDownloader"


def sanitize_filename(raw_name: str, fallback: str = "suzu_media.mp4") -> str:
    base = str(raw_name or "").replace("\\", "/").split("/")[-1].strip()
    base = ILLEGAL_FILENAME_RE.sub("_", base).strip(" .")
    if not base or base in (".", ".."):
        base = fallback
    if len(base) > 160:
        stem, dot, ext = base.rpartition(".")
        if dot and len(ext) <= 10:
            base = f"{stem[:148]}.{ext}"
        else:
            base = base[:160]
    return base


def allocate_unique_path(directory: Path, filename: str) -> Path:
    directory.mkdir(parents=True, exist_ok=True)
    clean = sanitize_filename(filename)
    candidate = directory / clean
    if not candidate.exists():
        return candidate
    stem = candidate.stem
    suffix = candidate.suffix
    for idx in range(1, 1000):
        alt = directory / f"{stem} ({idx}){suffix}"
        if not alt.exists():
            return alt
    return directory / f"{stem}_{uuid.uuid4().hex[:6]}{suffix}"


def _parse_content_disposition_filename(header_val: str | None) -> str | None:
    if not header_val:
        return None
    m_star = re.search(r"filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;]+)", header_val)
    if m_star:
        decoded = urllib.parse.unquote(m_star.group(1).strip().strip('"'))
        if decoded:
            return sanitize_filename(decoded)
    m_plain = re.search(r'filename\s*=\s*"([^"]+)"|filename\s*=\s*([^;\s]+)', header_val)
    if m_plain:
        raw = (m_plain.group(1) or m_plain.group(2) or "").strip()
        if raw:
            return sanitize_filename(raw)
    return None


def _guess_ext_from_content_type(content_type: str | None) -> str:
    ct = (content_type or "").split(";", 1)[0].strip().lower()
    mapping = {
        "video/mp4": ".mp4",
        "video/x-matroska": ".mkv",
        "video/webm": ".webm",
        "video/quicktime": ".mov",
        "audio/mpeg": ".mp3",
        "audio/mp4": ".m4a",
        "audio/aac": ".aac",
        "audio/ogg": ".ogg",
        "audio/flac": ".flac",
        "image/jpeg": ".jpg",
        "image/png": ".png",
        "image/webp": ".webp",
        "image/gif": ".gif",
        "application/zip": ".zip",
        "application/vnd.rar": ".rar",
        "application/x-rar-compressed": ".rar",
        "application/x-7z-compressed": ".7z",
    }
    return mapping.get(ct, "")


def _clean_outbound_headers(raw_headers: dict | None) -> dict[str, str]:
    blocked = {
        "host",
        "connection",
        "content-length",
        "accept-encoding",
        "range",
        "if-range",
    }
    out: dict[str, str] = {}
    if isinstance(raw_headers, dict):
        for k, v in raw_headers.items():
            ks = str(k).strip()
            vs = str(v).strip()
            if ks and vs and ks.lower() not in blocked:
                out[ks] = vs
    if not any(k.lower() == "user-agent" for k in out):
        out["User-Agent"] = DEFAULT_UA
    return out


class PcTransferTask:
    def __init__(
        self,
        task_id: str,
        kind: str,
        filename: str,
        source_label: str = "",
        total_bytes: int = 0,
    ):
        self.task_id = task_id
        self.kind = kind  # "rar_save" | "remote_download" | "phone_upload"
        self.filename = filename
        self.source_label = source_label
        self.status = "running"  # "running" | "completed" | "failed" | "cancelled"
        self.downloaded_bytes = 0
        self.total_bytes = max(0, int(total_bytes or 0))
        self.speed_bps = 0
        self.saved_path = ""
        self.error: str | None = None
        self.created_at = time.time()
        self.updated_at = self.created_at
        self.cancel_event = threading.Event()
        self._last_speed_ts = self.created_at
        self._last_speed_bytes = 0

    def update_progress(self, downloaded: int, total: int | None = None):
        now = time.time()
        self.downloaded_bytes = max(0, int(downloaded))
        if total is not None and total > 0:
            self.total_bytes = int(total)
        dt = now - self._last_speed_ts
        if dt >= 0.4:
            delta = max(0, self.downloaded_bytes - self._last_speed_bytes)
            self.speed_bps = int(delta / dt)
            self._last_speed_ts = now
            self._last_speed_bytes = self.downloaded_bytes
        self.updated_at = now

    def mark_completed(self, saved_path: Path, final_size: int):
        self.saved_path = str(saved_path)
        self.filename = saved_path.name
        self.downloaded_bytes = max(0, int(final_size))
        if self.total_bytes <= 0:
            self.total_bytes = self.downloaded_bytes
        self.speed_bps = 0
        self.status = "completed"
        self.error = None
        self.updated_at = time.time()

    def mark_failed(self, msg: str):
        if self.cancel_event.is_set():
            self.status = "cancelled"
            self.error = "Dibatalkan"
        else:
            self.status = "failed"
            self.error = str(msg)
        self.speed_bps = 0
        self.updated_at = time.time()

    def to_dict(self) -> dict:
        pct = 0.0
        if self.status == "completed":
            pct = 100.0
        elif self.total_bytes > 0:
            pct = min(99.9, (self.downloaded_bytes * 100.0) / self.total_bytes)
        return {
            "taskId": self.task_id,
            "kind": self.kind,
            "filename": self.filename,
            "sourceLabel": self.source_label,
            "status": self.status,
            "downloadedBytes": self.downloaded_bytes,
            "totalBytes": self.total_bytes,
            "percent": round(pct, 1),
            "speedBps": self.speed_bps,
            "savedPath": self.saved_path,
            "error": self.error,
            "createdAt": self.created_at,
            "updatedAt": self.updated_at,
        }


class PcFileTransferManager:
    def __init__(self, save_dir: Path | None = None, min_free_mb: int = 512):
        self.save_dir = save_dir or default_pc_save_dir()
        self.min_free_mb = max(64, int(min_free_mb or 512))
        self.lock = threading.Lock()
        self.tasks: dict[str, PcTransferTask] = {}
        self.executor = concurrent.futures.ThreadPoolExecutor(
            max_workers=3, thread_name_prefix="SuzuPcTransfer"
        )
        self.ssl_ctx = ssl.create_default_context()
        self.save_dir.mkdir(parents=True, exist_ok=True)

    def free_space_mb(self) -> int:
        try:
            self.save_dir.mkdir(parents=True, exist_ok=True)
            usage = shutil.disk_usage(self.save_dir)
            return int(usage.free // (1024 * 1024))
        except Exception:
            return -1

    def _check_disk_space(self, expected_bytes: int = 0):
        free_mb = self.free_space_mb()
        if free_mb < 0:
            return
        needed_mb = self.min_free_mb + max(0, int(expected_bytes // (1024 * 1024)))
        if free_mb < self.min_free_mb or (expected_bytes > 0 and free_mb < needed_mb):
            raise OSError(
                f"Ruang disk tujuan PC ({self.save_dir}) tersisa {free_mb} MB "
                f"(di bawah batas aman {self.min_free_mb} MB)."
            )

    def _register_task(self, task: PcTransferTask):
        with self.lock:
            self.tasks[task.task_id] = task
            if len(self.tasks) > MAX_HISTORY_TASKS:
                finished = sorted(
                    [t for t in self.tasks.values() if t.status != "running"],
                    key=lambda t: t.updated_at,
                )
                for stale in finished[: max(0, len(self.tasks) - MAX_HISTORY_TASKS)]:
                    self.tasks.pop(stale.task_id, None)

    def list_tasks(self) -> list[dict]:
        with self.lock:
            ordered = sorted(self.tasks.values(), key=lambda t: t.created_at, reverse=True)
            return [t.to_dict() for t in ordered]

    def get_task(self, task_id: str) -> dict | None:
        with self.lock:
            t = self.tasks.get(task_id)
            return t.to_dict() if t else None

    def cancel_or_remove_task(self, task_id: str) -> bool:
        with self.lock:
            t = self.tasks.get(task_id)
            if not t:
                return False
            if t.status == "running":
                t.cancel_event.set()
                t.status = "cancelled"
                t.error = "Dibatalkan"
                t.updated_at = time.time()
                return True
            self.tasks.pop(task_id, None)
            return True

    def open_save_folder(self) -> tuple[bool, str]:
        try:
            self.save_dir.mkdir(parents=True, exist_ok=True)
            if sys.platform.startswith("win"):
                os.startfile(str(self.save_dir))  # type: ignore[attr-defined]
            elif sys.platform == "darwin":
                subprocess.Popen(["open", str(self.save_dir)])
            else:
                subprocess.Popen(["xdg-open", str(self.save_dir)])
            return True, str(self.save_dir)
        except Exception as exc:
            return False, str(exc)

    # ------------------------------------------------------------------
    # 1. Simpan episode RAR yang sudah/sedang di-buffer di temp PC
    # ------------------------------------------------------------------
    def save_relay_session(self, session, requested_filename: str = "") -> dict:
        if session is None or session.cancelled:
            return {"ok": False, "error": "Sesi RAR tidak ditemukan atau sudah dibatalkan."}
        if session.error:
            return {"ok": False, "error": f"Sesi RAR bermasalah: {session.error}"}

        raw_name = (requested_filename or "").strip() or getattr(session, "entry_name", "") or f"rar_{session.session_id}.mkv"
        clean_name = sanitize_filename(raw_name, fallback=f"rar_{session.session_id}.mkv")
        expected = int(getattr(session, "expected_size", 0) or 0)
        self._check_disk_space(expected)

        # Jika sudah 100% selesai, langsung copy cepat secara sinkron agar HP langsung tahu path & sukses instan
        if session.completed and session.out_path.exists() and session.out_path.stat().st_size > 0:
            task = PcTransferTask(
                task_id=uuid.uuid4().hex[:12],
                kind="rar_save",
                filename=clean_name,
                source_label="RAR Temp Cache",
                total_bytes=session.out_path.stat().st_size,
            )
            self._register_task(task)
            dest = allocate_unique_path(self.save_dir, clean_name)
            tmp_part = self.save_dir / f".suzu_tmp_{task.task_id}.part"
            try:
                copied = 0
                with open(session.out_path, "rb") as src, open(tmp_part, "wb") as dst:
                    while True:
                        buf = src.read(STREAM_CHUNK_BYTES)
                        if not buf:
                            break
                        dst.write(buf)
                        copied += len(buf)
                        task.update_progress(copied, task.total_bytes)
                os.replace(tmp_part, dest)
                task.mark_completed(dest, dest.stat().st_size)
                return {"ok": True, "immediate": True, "task": task.to_dict(), "saveDir": str(self.save_dir)}
            except Exception as exc:
                tmp_part.unlink(missing_ok=True)
                task.mark_failed(str(exc))
                return {"ok": False, "error": str(exc), "task": task.to_dict()}

        # Jika sesi RAR masih proses buffering/dekompresi, pantau di background lalu otomatis salin saat 100%
        task = PcTransferTask(
            task_id=uuid.uuid4().hex[:12],
            kind="rar_save",
            filename=clean_name,
            source_label="RAR Live Buffer",
            total_bytes=expected,
        )
        self._register_task(task)
        self.executor.submit(self._run_deferred_rar_save, task, session, clean_name)
        return {"ok": True, "immediate": False, "task": task.to_dict(), "saveDir": str(self.save_dir)}

    def _run_deferred_rar_save(self, task: PcTransferTask, session, clean_name: str):
        tmp_part = self.save_dir / f".suzu_tmp_{task.task_id}.part"
        try:
            with session.cond:
                session.active_streams += 1
            try:
                while not task.cancel_event.is_set():
                    if session.cancelled:
                        raise RuntimeError("Sesi RAR dibatalkan sebelum selesai.")
                    if session.error:
                        raise RuntimeError(f"Sesi RAR gagal: {session.error}")
                    task.update_progress(session.written_bytes, session.expected_size)
                    if session.completed:
                        break
                    time.sleep(0.35)

                if task.cancel_event.is_set():
                    task.mark_failed("Dibatalkan")
                    return
                if not session.out_path.exists():
                    raise FileNotFoundError("File cache sementara RAR tidak ditemukan.")

                dest = allocate_unique_path(self.save_dir, clean_name)
                final_total = session.out_path.stat().st_size
                copied = 0
                with open(session.out_path, "rb") as src, open(tmp_part, "wb") as dst:
                    while not task.cancel_event.is_set():
                        buf = src.read(STREAM_CHUNK_BYTES)
                        if not buf:
                            break
                        dst.write(buf)
                        copied += len(buf)
                        task.update_progress(copied, final_total)
                if task.cancel_event.is_set():
                    tmp_part.unlink(missing_ok=True)
                    task.mark_failed("Dibatalkan")
                    return
                os.replace(tmp_part, dest)
                task.mark_completed(dest, dest.stat().st_size)
            finally:
                with session.cond:
                    session.active_streams = max(0, session.active_streams - 1)
                    session.last_touch = time.time()
        except Exception as exc:
            tmp_part.unlink(missing_ok=True)
            task.mark_failed(str(exc))

    # ------------------------------------------------------------------
    # 2. Download Langsung ke PC (PC-to-Internet dengan Headers/Cookies)
    # ------------------------------------------------------------------
    def start_remote_download(
        self,
        url: str,
        filename: str = "",
        headers: dict | None = None,
        is_hls: bool = False,
    ) -> dict:
        target_url = str(url or "").strip()
        parsed = urllib.parse.urlsplit(target_url)
        if parsed.scheme.lower() not in ("http", "https") or not parsed.netloc:
            return {"ok": False, "error": "URL harus berupa tautan http:// atau https:// yang valid."}

        self._check_disk_space(0)
        clean_headers = _clean_outbound_headers(headers)
        url_path_name = urllib.parse.unquote(parsed.path.rsplit("/", 1)[-1] or "")
        effective_hls = bool(is_hls) or parsed.path.lower().endswith(".m3u8") or ".m3u8" in target_url.lower()
        initial_name = sanitize_filename(
            filename or url_path_name or ("stream.mp4" if effective_hls else "download.bin"),
            fallback="stream.mp4" if effective_hls else "download.bin",
        )
        host_label = parsed.netloc

        task = PcTransferTask(
            task_id=uuid.uuid4().hex[:12],
            kind="remote_download",
            filename=initial_name,
            source_label=host_label,
        )
        self._register_task(task)
        if effective_hls:
            self.executor.submit(self._run_hls_download, task, target_url, initial_name, clean_headers)
        else:
            self.executor.submit(self._run_direct_download, task, target_url, initial_name, clean_headers)
        return {"ok": True, "task": task.to_dict(), "saveDir": str(self.save_dir)}

    def _run_direct_download(
        self,
        task: PcTransferTask,
        url: str,
        initial_name: str,
        headers: dict[str, str],
    ):
        tmp_part = self.save_dir / f".suzu_tmp_{task.task_id}.part"
        resolved_name = initial_name
        downloaded = 0
        total_bytes = 0
        max_attempts = 3

        try:
            for attempt in range(max_attempts):
                if task.cancel_event.is_set():
                    tmp_part.unlink(missing_ok=True)
                    task.mark_failed("Dibatalkan")
                    return

                req_headers = dict(headers)
                if downloaded > 0:
                    req_headers["Range"] = f"bytes={downloaded}-"
                req = urllib.request.Request(url, headers=req_headers, method="GET")

                try:
                    with urllib.request.urlopen(req, timeout=30, context=self.ssl_ctx) as resp:
                        status = getattr(resp, "status", 200)
                        if attempt == 0:
                            cd_name = _parse_content_disposition_filename(resp.headers.get("Content-Disposition"))
                            if cd_name and (not initial_name or initial_name.endswith(".bin") or "." not in initial_name):
                                resolved_name = cd_name
                            elif "." not in resolved_name:
                                ext = _guess_ext_from_content_type(resp.headers.get("Content-Type"))
                                if ext:
                                    resolved_name = f"{resolved_name}{ext}"
                            task.filename = resolved_name

                        cl_raw = resp.headers.get("Content-Length")
                        cl_val = int(cl_raw) if cl_raw and cl_raw.isdigit() else 0
                        if status == 206:
                            cr = resp.headers.get("Content-Range") or ""
                            if "/" in cr and cr.rsplit("/", 1)[-1].isdigit():
                                total_bytes = int(cr.rsplit("/", 1)[-1])
                            elif cl_val > 0:
                                total_bytes = downloaded + cl_val
                        else:
                            # Server tidak mendukung Range resume, mulai ulang dari 0
                            downloaded = 0
                            if cl_val > 0:
                                total_bytes = cl_val

                        if total_bytes > 0:
                            self._check_disk_space(max(0, total_bytes - downloaded))

                        mode = "ab" if (status == 206 and downloaded > 0 and tmp_part.exists()) else "wb"
                        with open(tmp_part, mode) as out_f:
                            while not task.cancel_event.is_set():
                                chunk = resp.read(STREAM_CHUNK_BYTES)
                                if not chunk:
                                    break
                                out_f.write(chunk)
                                downloaded += len(chunk)
                                task.update_progress(downloaded, total_bytes)

                        if task.cancel_event.is_set():
                            tmp_part.unlink(missing_ok=True)
                            task.mark_failed("Dibatalkan")
                            return
                        if total_bytes > 0 and downloaded < total_bytes:
                            raise IOError(f"Unduhan terputus di {downloaded}/{total_bytes} byte")
                        break
                except Exception:
                    if attempt + 1 >= max_attempts or task.cancel_event.is_set():
                        raise
                    time.sleep(1.5 * (attempt + 1))

            dest = allocate_unique_path(self.save_dir, resolved_name)
            os.replace(tmp_part, dest)
            task.mark_completed(dest, dest.stat().st_size)
        except Exception as exc:
            tmp_part.unlink(missing_ok=True)
            task.mark_failed(str(exc))

    def _fetch_text(self, url: str, headers: dict[str, str]) -> tuple[str, str]:
        req = urllib.request.Request(url, headers=headers, method="GET")
        with urllib.request.urlopen(req, timeout=25, context=self.ssl_ctx) as resp:
            final_url = resp.geturl() or url
            raw = resp.read(2 * 1024 * 1024)
            return final_url, raw.decode("utf-8", errors="replace")

    def _run_hls_download(
        self,
        task: PcTransferTask,
        manifest_url: str,
        initial_name: str,
        headers: dict[str, str],
    ):
        tmp_ts = self.save_dir / f".suzu_tmp_{task.task_id}.ts.part"
        tmp_mp4 = self.save_dir / f".suzu_tmp_{task.task_id}.mp4.part"
        try:
            active_url, body = self._fetch_text(manifest_url, headers)
            # Jika Master Playlist, pilih varian bandwidth tertinggi
            if "#EXT-X-STREAM-INF" in body:
                best_bw = -1
                best_uri = None
                pending_bw = 0
                for raw_line in body.splitlines():
                    line = raw_line.strip()
                    if not line:
                        continue
                    if line.startswith("#EXT-X-STREAM-INF"):
                        m = re.search(r"BANDWIDTH=(\d+)", line, re.IGNORECASE)
                        pending_bw = int(m.group(1)) if m else 0
                    elif not line.startswith("#"):
                        if pending_bw >= best_bw:
                            best_bw = pending_bw
                            best_uri = urllib.parse.urljoin(active_url, line)
                        pending_bw = 0
                if best_uri:
                    active_url, body = self._fetch_text(best_uri, headers)

            if "#EXT-X-KEY" in body and "METHOD=AES-128" in body.upper():
                raise RuntimeError(
                    "Stream HLS terenkripsi AES-128 saat ini belum didukung di PC Direct Download; unduh lewat HP atau gunakan ffmpeg."
                )

            segments: list[str] = []
            for raw_line in body.splitlines():
                line = raw_line.strip()
                if not line or line.startswith("#"):
                    continue
                segments.append(urllib.parse.urljoin(active_url, line))

            if not segments:
                raise RuntimeError("Playlist HLS tidak berisi segmen media.")

            downloaded = 0
            seg_total = len(segments)
            with open(tmp_ts, "wb") as out_f:
                for idx, seg_url in enumerate(segments):
                    if task.cancel_event.is_set():
                        tmp_ts.unlink(missing_ok=True)
                        task.mark_failed("Dibatalkan")
                        return
                    req = urllib.request.Request(seg_url, headers=headers, method="GET")
                    with urllib.request.urlopen(req, timeout=25, context=self.ssl_ctx) as resp:
                        while not task.cancel_event.is_set():
                            chunk = resp.read(STREAM_CHUNK_BYTES)
                            if not chunk:
                                break
                            out_f.write(chunk)
                            downloaded += len(chunk)
                    est_total = int((downloaded / max(1, idx + 1)) * seg_total)
                    task.update_progress(downloaded, max(downloaded, est_total))

            if task.cancel_event.is_set():
                tmp_ts.unlink(missing_ok=True)
                task.mark_failed("Dibatalkan")
                return

            stem = Path(initial_name).stem or f"hls_{task.task_id}"
            ffmpeg_bin = shutil.which("ffmpeg")
            if ffmpeg_bin:
                proc = subprocess.run(
                    [
                        ffmpeg_bin,
                        "-y",
                        "-i",
                        str(tmp_ts),
                        "-c",
                        "copy",
                        "-bsf:a",
                        "aac_adtstoasc",
                        str(tmp_mp4),
                    ],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                    timeout=180,
                )
                if proc.returncode == 0 and tmp_mp4.exists() and tmp_mp4.stat().st_size > 0:
                    tmp_ts.unlink(missing_ok=True)
                    dest = allocate_unique_path(self.save_dir, f"{stem}.mp4")
                    os.replace(tmp_mp4, dest)
                    task.mark_completed(dest, dest.stat().st_size)
                    return
                tmp_mp4.unlink(missing_ok=True)

            dest = allocate_unique_path(self.save_dir, f"{stem}.ts")
            os.replace(tmp_ts, dest)
            task.mark_completed(dest, dest.stat().st_size)
        except Exception as exc:
            tmp_ts.unlink(missing_ok=True)
            tmp_mp4.unlink(missing_ok=True)
            task.mark_failed(str(exc))

    # ------------------------------------------------------------------
    # 3. Terima Streaming File Upload dari HP Android ke PC
    # ------------------------------------------------------------------
    def receive_uploaded_file(
        self,
        rfile,
        content_length: int,
        filename: str,
        sender_label: str = "Android",
    ) -> dict:
        if content_length <= 0:
            return {"ok": False, "error": "Content-Length wajib > 0 untuk upload file."}

        clean_name = sanitize_filename(filename, fallback=f"suzu_upload_{uuid.uuid4().hex[:6]}.bin")
        self._check_disk_space(content_length)

        task = PcTransferTask(
            task_id=uuid.uuid4().hex[:12],
            kind="phone_upload",
            filename=clean_name,
            source_label=sender_label,
            total_bytes=content_length,
        )
        self._register_task(task)
        tmp_part = self.save_dir / f".suzu_tmp_{task.task_id}.part"
        try:
            remaining = content_length
            received = 0
            with open(tmp_part, "wb") as out_f:
                while remaining > 0 and not task.cancel_event.is_set():
                    chunk = rfile.read(min(STREAM_CHUNK_BYTES, remaining))
                    if not chunk:
                        break
                    out_f.write(chunk)
                    received += len(chunk)
                    remaining -= len(chunk)
                    task.update_progress(received, content_length)

            if task.cancel_event.is_set():
                tmp_part.unlink(missing_ok=True)
                task.mark_failed("Dibatalkan")
                return {"ok": False, "error": "Upload dibatalkan.", "task": task.to_dict()}

            if received != content_length:
                tmp_part.unlink(missing_ok=True)
                err = f"Upload tidak lengkap ({received}/{content_length} byte)."
                task.mark_failed(err)
                return {"ok": False, "error": err, "task": task.to_dict()}

            dest = allocate_unique_path(self.save_dir, clean_name)
            os.replace(tmp_part, dest)
            task.mark_completed(dest, dest.stat().st_size)
            return {"ok": True, "task": task.to_dict(), "saveDir": str(self.save_dir)}
        except Exception as exc:
            tmp_part.unlink(missing_ok=True)
            task.mark_failed(str(exc))
            return {"ok": False, "error": str(exc), "task": task.to_dict()}
