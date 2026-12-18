"""PC Companion Cast Manager (mpv / VLC / built-in Web Player) and HTTP stream proxy."""

import base64
import http.client
import http.server
import ctypes
import json
import os
import re
import shutil
import socket
import ssl
import subprocess
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import webbrowser

from rar_engine import DESKTOP_UA, parse_range, sanitize_headers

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
  video::cue {
    color: #fff;
    background: rgba(0, 0, 0, 0.68);
    text-shadow: 0 2px 4px rgba(0, 0, 0, 0.95);
    font-size: 1.05em;
  }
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
  let activeSubDelaySec = 0;
  let appliedSubDelaySec = 0;

  function applyCueDelayDelta(deltaSec) {
    if (!deltaSec || Math.abs(deltaSec) < 0.001) return;
    const tracks = video.textTracks;
    if (!tracks) return;
    for (let i = 0; i < tracks.length; i++) {
      const cues = tracks[i].cues;
      if (!cues) continue;
      for (let j = 0; j < cues.length; j++) {
        try {
          cues[j].startTime = Math.max(0, cues[j].startTime + deltaSec);
          cues[j].endTime = Math.max(cues[j].startTime + 0.05, cues[j].endTime + deltaSec);
        } catch (e) {}
      }
    }
  }

  function clearBrowserSubtitles() {
    const oldTracks = video.querySelectorAll('track');
    oldTracks.forEach((t) => t.remove());
    appliedSubDelaySec = 0;
  }

  function attachBrowserSubtitle(vttUrl, label, delayMs) {
    clearBrowserSubtitles();
    activeSubDelaySec = (typeof delayMs === 'number' && Number.isFinite(delayMs)) ? (delayMs / 1000.0) : 0;
    if (!vttUrl) return;
    const tr = document.createElement('track');
    tr.kind = 'subtitles';
    tr.label = label || 'External Subtitle';
    tr.srclang = 'id';
    tr.src = vttUrl + (vttUrl.includes('?') ? '&' : '?') + '_t=' + Date.now();
    tr.default = true;
    tr.addEventListener('load', () => {
      if (tr.track) tr.track.mode = 'showing';
      if (Math.abs(activeSubDelaySec) >= 0.001) {
        applyCueDelayDelta(activeSubDelaySec);
        appliedSubDelaySec = activeSubDelaySec;
      }
    });
    video.appendChild(tr);
    if (tr.track) tr.track.mode = 'showing';
  }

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
    clearBrowserSubtitles();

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
    if (ep.extSubVttUrl) {
      attachBrowserSubtitle(ep.extSubVttUrl, ep.extSubLabel, ep.subDelayMs || 0);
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
    if (act === 'sub_track') {
      const off = (val === 'no' || val === 'off' || val === 'none' || val === '-1' || val === '0' || val === 0);
      const tracks = video.textTracks;
      if (tracks) {
        for (let i = 0; i < tracks.length; i++) {
          tracks[i].mode = off ? 'disabled' : 'showing';
        }
      }
      return;
    }
    if (act === 'sub_delay' && typeof val === 'number') {
      const targetSec = Math.max(-30, Math.min(30, val));
      const delta = targetSec - appliedSubDelaySec;
      activeSubDelaySec = targetSec;
      applyCueDelayDelta(delta);
      appliedSubDelaySec = targetSec;
      return;
    }
    if (act === 'add_ext_sub' && cmd.payload) {
      const p = cmd.payload;
      if (typeof p.index === 'number' && playlist[p.index]) {
        playlist[p.index].extSubVttUrl = p.vttUrl;
        playlist[p.index].extSubLabel = p.label;
        playlist[p.index].subDelayMs = p.delayMs || 0;
      }
      if (p.index === undefined || p.index === currentIndex) {
        attachBrowserSubtitle(p.vttUrl, p.label, p.delayMs || 0);
      }
      return;
    }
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


def _ass_time_to_vtt(ts: str) -> str:
    """Konversi timestamp ASS `H:MM:SS.cc` ke WebVTT `HH:MM:SS.mmm`."""
    parts = ts.strip().split(":")
    if len(parts) != 3:
        return "00:00:00.000"
    h = int(parts[0]) if parts[0].isdigit() else 0
    m = int(parts[1]) if parts[1].isdigit() else 0
    sec_parts = parts[2].split(".")
    s = int(sec_parts[0]) if sec_parts[0].isdigit() else 0
    cs = sec_parts[1] if len(sec_parts) > 1 else "00"
    ms = int((cs + "000")[:3]) if cs.isdigit() else 0
    return f"{h:02d}:{m:02d}:{s:02d}.{ms:03d}"


def subtitle_text_to_webvtt(content: str, filename: str = "") -> str:
    """Konversi subtitle teks (.srt / .ass / .ssa / .vtt) ke WebVTT bersih untuk Browser Cast."""
    cleaned = (content or "").lstrip("\ufeff").replace("\r\n", "\n").replace("\r", "\n").strip()
    if not cleaned:
        return "WEBVTT\n\n"
    lower_name = (filename or "").lower()
    if cleaned.upper().startswith("WEBVTT"):
        return cleaned + "\n"

    is_ass = (
        lower_name.endswith(".ass")
        or lower_name.endswith(".ssa")
        or "[Script Info]" in cleaned[:512]
        or "\nDialogue:" in cleaned[:4096]
    )
    if is_ass:
        cues: list[tuple[str, str, str]] = []
        for line in cleaned.split("\n"):
            if not line.startswith("Dialogue:"):
                continue
            payload = line[len("Dialogue:"):].strip()
            fields = payload.split(",", 9)
            if len(fields) < 10:
                continue
            start_vtt = _ass_time_to_vtt(fields[1])
            end_vtt = _ass_time_to_vtt(fields[2])
            raw_text = fields[9]
            txt = re.sub(r"\{[^}]*\}", "", raw_text)
            txt = txt.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").strip()
            if txt:
                cues.append((start_vtt, end_vtt, txt))
        out = ["WEBVTT", ""]
        for s_ts, e_ts, txt in cues:
            out.append(f"{s_ts} --> {e_ts}")
            out.append(txt)
            out.append("")
        return "\n".join(out)

    # Default: SRT -> WebVTT (ganti koma milidetik pada baris cue timing)
    ts_pattern = re.compile(r"(\d{1,2}:\d{2}:\d{2}),(\d{1,3})(\s*-->\s*)(\d{1,2}:\d{2}:\d{2}),(\d{1,3})")
    converted = ts_pattern.sub(r"\1.\2\3\4.\5", cleaned)
    return "WEBVTT\n\n" + converted + "\n"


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
        self._mpv_attached_ext_sub_indices: set[int] = set()
        self._prebuffered_indices: set[int] = set()
        self._relay_manager = None
        self._sub_dir = os.path.join(tempfile.gettempdir(), "suzu_cast_subs")
        os.makedirs(self._sub_dir, exist_ok=True)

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

    def _persist_external_sub_file(self, cast_id: str, idx: int, ext_sub: dict | None) -> dict | None:
        if not isinstance(ext_sub, dict):
            return None
        content = str(ext_sub.get("content") or "")
        if not content.strip():
            return None
        filename = str(ext_sub.get("filename") or f"sub_{idx}.srt").strip()
        ext = "srt"
        low = filename.lower()
        for cand in ("vtt", "ass", "ssa", "srt"):
            if low.endswith("." + cand):
                ext = cand
                break
        safe_path = os.path.join(self._sub_dir, f"{cast_id}_{idx}.{ext}")
        try:
            with open(safe_path, "w", encoding="utf-8", newline="\n") as f:
                f.write(content.lstrip("\ufeff").replace("\r\n", "\n").replace("\r", "\n"))
        except Exception as exc:
            print(f"[Cast] Gagal menyimpan subtitle eksternal: {exc}")
            return None
        vtt_text = subtitle_text_to_webvtt(content, filename)
        vtt_url = f"http://127.0.0.1:{self.http_port}/api/cast/item/{cast_id}/{idx}/extsub.vtt"
        return {
            "path": safe_path,
            "label": filename,
            "vtt_text": vtt_text,
            "vtt_url": vtt_url,
        }

    def get_external_sub_vtt(self, cast_id: str, index: int) -> str | None:
        item = self.get_playlist_item(cast_id, index)
        if not item:
            return None
        ext_sub = item.get("ext_sub")
        if isinstance(ext_sub, dict):
            return ext_sub.get("vtt_text")
        return None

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
        item_ext_sub = self._persist_external_sub_file(cast_id, idx, raw_item.get("externalSub"))
        item_sub_delay_ms = max(-30000, min(30000, int(raw_item.get("subtitleDelayMs") or 0)))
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
            "ext_sub": item_ext_sub,
            "sub_delay_ms": item_sub_delay_ms,
            "streamUrl": stream_url,
        }

    def start_cast(self, payload: dict, relay_manager: "RelayManager") -> dict:
        self._ensure_poller()
        self._relay_manager = relay_manager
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
            self._mpv_attached_ext_sub_indices = set()
            self._prebuffered_indices = set()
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
                    if active_item.get("ext_sub") or active_item.get("sub_delay_ms"):
                        threading.Thread(
                            target=self._delayed_mpv_apply_ext_sub,
                            args=(cast_id, initial_index),
                            daemon=True,
                        ).start()
                else:
                    active_ext_path = (active_item.get("ext_sub") or {}).get("path") if not is_multi else None
                    self._launch_mpv(
                        target_url=primary_url,
                        title=active_item["title"],
                        start_sec=position_sec,
                        fullscreen=fullscreen,
                        is_playlist=is_multi,
                        playlist_start=initial_index,
                        sub_file=active_ext_path,
                        sub_delay_ms=int(active_item.get("sub_delay_ms") or 0),
                    )
                    if active_ext_path:
                        self._mpv_attached_ext_sub_indices.add(initial_index)
                    elif is_multi and (active_item.get("ext_sub") or active_item.get("sub_delay_ms")):
                        threading.Thread(
                            target=self._delayed_mpv_apply_ext_sub,
                            args=(cast_id, initial_index),
                            daemon=True,
                        ).start()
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
                    vlc_sub_path = (active_item.get("ext_sub") or {}).get("path") if not is_multi else None
                    self._launch_vlc(
                        primary_url,
                        active_item["title"],
                        position_sec,
                        fullscreen,
                        is_multi,
                        initial_index,
                        sub_file=vlc_sub_path,
                    )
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

    def _delayed_mpv_apply_ext_sub(self, expected_cast_id: str, item_index: int):
        for _ in range(30):
            time.sleep(0.18)
            if self.cast_id != expected_cast_id or not self.active or self.player != "mpv":
                return
            dur_r = self._mpv_ipc_command(["get_property", "duration"])
            if dur_r and isinstance(dur_r.get("data"), (int, float)) and dur_r["data"] > 0:
                self._apply_mpv_item_subtitle_now(expected_cast_id, item_index)
                return

    def _apply_mpv_item_subtitle_now(self, expected_cast_id: str, item_index: int):
        item = self.get_playlist_item(expected_cast_id, item_index)
        if not item:
            return
        ext_sub = item.get("ext_sub")
        delay_ms = int(item.get("sub_delay_ms") or 0)
        if isinstance(ext_sub, dict) and ext_sub.get("path"):
            self._mpv_ipc_command(["sub-add", ext_sub["path"], "select", ext_sub.get("label") or "External Subtitle"])
            with self.lock:
                self._mpv_attached_ext_sub_indices.add(item_index)
        if delay_ms != 0:
            self._mpv_ipc_command(["set_property", "sub-delay", round(delay_ms / 1000.0, 3)])

    def attach_external_subtitle(self, filename: str, content: str, index: int | None = None, delay_ms: int | None = None) -> dict:
        with self.lock:
            if not self.active or not self.cast_id:
                return {"ok": False, "error": "Tidak ada sesi Cast aktif"}
            cid = self.cast_id
            idx = self.current_index if index is None else max(0, min(len(self.playlist_items) - 1, int(index)))
            item = self.playlist_items[idx] if 0 <= idx < len(self.playlist_items) else None
            player = self.player
        if not item:
            return {"ok": False, "error": "Item playlist Cast tidak ditemukan"}
        ext_sub = self._persist_external_sub_file(cid, idx, {"filename": filename, "content": content})
        if not ext_sub:
            return {"ok": False, "error": "Isi subtitle kosong atau gagal disimpan"}
        with self.lock:
            item["ext_sub"] = ext_sub
            if delay_ms is not None:
                item["sub_delay_ms"] = max(-30000, min(30000, int(delay_ms)))
            eff_delay_ms = int(item.get("sub_delay_ms") or 0)
            is_current = (idx == self.current_index)
        if player == "mpv" and is_current:
            self._mpv_ipc_command(["sub-add", ext_sub["path"], "select", ext_sub["label"]])
            if eff_delay_ms != 0:
                self._mpv_ipc_command(["set_property", "sub-delay", round(eff_delay_ms / 1000.0, 3)])
            with self.lock:
                self._mpv_attached_ext_sub_indices.add(idx)
        elif player == "browser":
            self._enqueue_browser_command(
                "add_ext_sub",
                payload={
                    "index": idx,
                    "vttUrl": ext_sub["vtt_url"],
                    "label": ext_sub["label"],
                    "delayMs": eff_delay_ms,
                },
            )
        return {"ok": True, **self.get_status()}

    def _launch_mpv(
        self,
        target_url: str,
        title: str,
        start_sec: float,
        fullscreen: bool,
        is_playlist: bool = False,
        playlist_start: int = 0,
        sub_file: str | None = None,
        sub_delay_ms: int = 0,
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
            "--force-seekable=yes",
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
        if sub_file and os.path.isfile(sub_file):
            cmd.append(f"--sub-file={sub_file}")
        if sub_delay_ms != 0:
            cmd.append(f"--sub-delay={sub_delay_ms / 1000.0:.3f}")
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
        sub_file: str | None = None,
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
        if sub_file and os.path.isfile(sub_file):
            cmd.append(f"--sub-file={sub_file}")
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

    def _build_browser_items(self, items: list[dict]) -> list[dict]:
        out = []
        for it in items:
            ext_sub = it.get("ext_sub") if isinstance(it.get("ext_sub"), dict) else None
            entry = {"title": it["title"], "streamUrl": it["streamUrl"], "isHls": it["isHls"]}
            if ext_sub and ext_sub.get("vtt_url"):
                entry["extSubVttUrl"] = ext_sub["vtt_url"]
                entry["extSubLabel"] = ext_sub.get("label") or "External Subtitle"
            if it.get("sub_delay_ms"):
                entry["subDelayMs"] = int(it["sub_delay_ms"])
            out.append(entry)
        return out

    def _launch_browser(self, cast_id: str, items: list[dict], initial_index: int, start_sec: float):
        browser_items = self._build_browser_items(items)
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
                    "items": self._build_browser_items(self.playlist_items),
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
                import msvcrt
                from ctypes import wintypes

                kernel32 = ctypes.windll.kernel32
                try:
                    kernel32.WaitNamedPipeW(pipe_path, 350)
                except Exception:
                    pass
                for attempt in range(3):
                    try:
                        with open(pipe_path, "r+b", buffering=0) as f:
                            f.write(payload)
                            handle = msvcrt.get_osfhandle(f.fileno())
                            deadline = time.time() + 0.6
                            raw_buf = bytearray()
                            avail = wintypes.DWORD(0)
                            while time.time() < deadline:
                                ok = kernel32.PeekNamedPipe(
                                    wintypes.HANDLE(handle),
                                    None,
                                    0,
                                    None,
                                    ctypes.byref(avail),
                                    None,
                                )
                                if not ok:
                                    break
                                if avail.value <= 0:
                                    time.sleep(0.015)
                                    continue
                                data = os.read(f.fileno(), min(4096, avail.value))
                                if not data:
                                    break
                                raw_buf.extend(data)
                                while b"\n" in raw_buf:
                                    line, _, rest = raw_buf.partition(b"\n")
                                    raw_buf = bytearray(rest)
                                    line_s = line.strip()
                                    if not line_s:
                                        continue
                                    try:
                                        resp = json.loads(line_s.decode("utf-8", errors="ignore"))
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

    def _maybe_prebuffer_next_episode(self):
        """
        Pre-buffer otomatis episode berikutnya (idx + 1) di PC Relay saat Cast berlangsung:
        - Terpicu bila episode saat ini sudah selesai terunduh di PC, ATAU pemutaran mencapai >= 65%
          (atau sisa <= 120 detik), sehingga perpindahan episode di mpv/VLC/Browser nyaris instan!
        """
        rm = self._relay_manager
        if rm is None:
            return
        with self.lock:
            if not self.active or not self.cast_id or not self.playlist_items:
                return
            cur_idx = self.current_index
            nxt_idx = cur_idx + 1
            if nxt_idx >= len(self.playlist_items) or nxt_idx in self._prebuffered_indices:
                return
            cur_item = self.playlist_items[cur_idx]
            nxt_item = self.playlist_items[nxt_idx]
            if not nxt_item.get("rar_meta") or nxt_item.get("relay_sid"):
                self._prebuffered_indices.add(nxt_idx)
                return
            cur_sid = cur_item.get("relay_sid")
            pos_sec = self.position_sec
            dur_sec = self.duration_sec
            cast_id = self.cast_id

        cur_rar_done = False
        if cur_sid:
            sess = rm.get_session(cur_sid)
            if sess and sess.completed:
                cur_rar_done = True
        near_end = dur_sec > 30.0 and ((pos_sec / dur_sec) >= 0.65 or (dur_sec - pos_sec) <= 120.0)
        if not (cur_rar_done or near_end):
            return

        with self.lock:
            if nxt_idx in self._prebuffered_indices or self.cast_id != cast_id:
                return
            self._prebuffered_indices.add(nxt_idx)
            rar_meta = dict(nxt_item["rar_meta"])
            nxt_title = nxt_item.get("title") or f"Episode {nxt_idx + 1}"

        def _prewarm():
            try:
                sess = rm.create_or_get_session(rar_meta)
                with self.lock:
                    if self.cast_id == cast_id and nxt_idx < len(self.playlist_items):
                        self.playlist_items[nxt_idx]["relay_sid"] = sess.session_id
                print(f"[Cast] Pre-buffer otomatis episode berikutnya siap: {nxt_title}")
            except Exception as exc:
                print(f"[Cast] Pre-buffer episode berikutnya dilewati ({nxt_title}): {exc}")

        threading.Thread(target=_prewarm, name=f"cast-prebuf-{nxt_idx}", daemon=True).start()

    def _poll_loop(self):
        while True:
            time.sleep(0.65)
            if not self.active:
                continue
            self._maybe_prebuffer_next_episode()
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
                            prev_idx = self.current_index
                            self.current_index = p_idx
                            self.title = self.playlist_items[p_idx]["title"]
                            if p_idx != prev_idx and p_idx not in self._mpv_attached_ext_sub_indices:
                                ep_item = self.playlist_items[p_idx]
                                if ep_item.get("ext_sub") or ep_item.get("sub_delay_ms"):
                                    threading.Thread(
                                        target=self._delayed_mpv_apply_ext_sub,
                                        args=(self.cast_id, p_idx),
                                        daemon=True,
                                    ).start()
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
            elif player == "browser":
                with self.lock:
                    if (
                        self.active
                        and self.player == "browser"
                        and self._browser_last_seen > 0.0
                        and (time.time() - self._browser_last_seen) > 8.0
                    ):
                        self.active = False
                        self.ended = True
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
        with self.lock:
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
            elif act == "sub_delay" and value is not None:
                try:
                    delay_sec = max(-30.0, min(30.0, float(value)))
                    self._mpv_ipc_command(["set_property", "sub-delay", round(delay_sec, 3)])
                    if 0 <= self.current_index < len(self.playlist_items):
                        self.playlist_items[self.current_index]["sub_delay_ms"] = int(round(delay_sec * 1000.0))
                except (TypeError, ValueError):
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
            elif act == "sub_delay" and value is not None:
                try:
                    delay_sec = max(-30.0, min(30.0, float(value)))
                    self._vlc_http_request("subdelay", {"val": f"{delay_sec:.2f}"})
                    if 0 <= self.current_index < len(self.playlist_items):
                        self.playlist_items[self.current_index]["sub_delay_ms"] = int(round(delay_sec * 1000.0))
                except (TypeError, ValueError):
                    pass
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


