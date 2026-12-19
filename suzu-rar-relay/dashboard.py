"""Built-in lightweight Web Dashboard HTML for Suzu PC Companion Relay."""

DASHBOARD_HTML = """<!DOCTYPE html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Suzu PC Relay — Dashboard</title>
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; }
  :root {
    --bg: #0b0f19; --card: #131a2a; --border: #1e293b;
    --text: #f1f5f9; --muted: #94a3b8; --accent: #6366f1;
    --accent2: #22d3ee; --ok: #22c55e; --warn: #f59e0b; --err: #ef4444;
  }
  body {
    background: var(--bg); color: var(--text);
    font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif;
    padding: 24px; max-width: 1080px; margin: 0 auto; line-height: 1.5;
  }
  header {
    display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center;
    gap: 12px; margin-bottom: 22px; padding-bottom: 16px; border-bottom: 1px solid var(--border);
  }
  .title { font-size: 22px; font-weight: 700; letter-spacing: -0.02em; }
  .subtitle { color: var(--muted); font-size: 13px; margin-top: 2px; }
  .pill-row { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
  .pill {
    font-size: 12px; font-weight: 600; padding: 4px 10px; border-radius: 999px;
    background: rgba(99,102,241,0.16); color: #c7d2fe; border: 1px solid rgba(99,102,241,0.4);
  }
  .pill.ok { background: rgba(34,197,94,0.14); color: #86efac; border-color: rgba(34,197,94,0.4); }
  .pill.warn { background: rgba(245,158,11,0.14); color: #fde68a; border-color: rgba(245,158,11,0.4); }
  .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 14px; margin-bottom: 20px; }
  .card {
    background: var(--card); border: 1px solid var(--border); border-radius: 14px; padding: 16px;
  }
  .metric-label { font-size: 12px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.05em; }
  .metric-val { font-size: 24px; font-weight: 700; margin-top: 4px; }
  .metric-sub { font-size: 12px; color: var(--muted); margin-top: 4px; }
  .section-head {
    display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 12px;
  }
  .section-title { font-size: 15px; font-weight: 700; }
  .btn {
    padding: 7px 14px; border-radius: 10px; border: 1px solid var(--border);
    background: #1e293b; color: var(--text); font-size: 13px; font-weight: 600;
    cursor: pointer; transition: background .15s;
  }
  .btn:hover { background: #334155; }
  .btn.danger { background: rgba(239,68,68,0.16); border-color: rgba(239,68,68,0.45); color: #fca5a5; }
  .btn.danger:hover { background: rgba(239,68,68,0.3); }
  .session {
    border: 1px solid var(--border); border-radius: 12px; padding: 12px 14px;
    background: rgba(15,23,42,0.55); margin-bottom: 10px;
  }
  .session-top { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
  .session-name { font-weight: 600; font-size: 14px; word-break: break-all; }
  .bar-bg { height: 7px; border-radius: 999px; background: #1e293b; overflow: hidden; margin: 9px 0 6px; }
  .bar-fill { height: 100%; background: linear-gradient(90deg, var(--accent), var(--accent2)); transition: width .35s ease; }
  .session-meta { font-size: 12px; color: var(--muted); display: flex; flex-wrap: wrap; gap: 12px; }
  .empty { color: var(--muted); font-size: 13px; padding: 16px 0; text-align: center; }
</style>
</head>
<body>
<header>
  <div>
    <div class="title">Suzu PC Companion Relay</div>
    <div class="subtitle" id="hostLine">Memuat status server…</div>
  </div>
  <div class="pill-row">
    <span class="pill ok" id="enginePill">Engine: —</span>
    <span class="pill" id="pinPill">PIN: Nonaktif</span>
    <button class="btn danger" id="clearCacheBtn">Bersihkan Cache</button>
  </div>
</header>

<div class="grid">
  <div class="card">
    <div class="metric-label">Ruang Disk Tersedia</div>
    <div class="metric-val" id="freeMbVal">—</div>
    <div class="metric-sub" id="minFreeSub">Batas aman: —</div>
  </div>
  <div class="card">
    <div class="metric-label">Cache Digunakan</div>
    <div class="metric-val" id="cacheUsedVal">—</div>
    <div class="metric-sub" id="sessionCountSub">0 sesi aktif</div>
  </div>
  <div class="card">
    <div class="metric-label">Status PC Cast</div>
    <div class="metric-val" id="castStateVal">Idle</div>
    <div class="metric-sub" id="castPlayersSub">Player: —</div>
  </div>
</div>

<div class="card" style="margin-bottom:18px;" id="castCard" hidden>
  <div class="section-head">
    <div class="section-title">PC Cast Aktif</div>
    <button class="btn danger" id="stopCastBtn">Hentikan Cast</button>
  </div>
  <div class="session-name" id="castTitle">—</div>
  <div class="bar-bg"><div class="bar-fill" id="castBar" style="width:0%"></div></div>
  <div class="session-meta" id="castMeta">—</div>
</div>

<div class="card" style="margin-bottom:18px;">
  <div class="section-head">
    <div>
      <div class="section-title">Unduhan &amp; File Tersimpan di PC</div>
      <div class="subtitle" id="saveDirLine">Folder simpan: —</div>
    </div>
    <button class="btn" id="openSaveDirBtn">Buka Folder</button>
  </div>
  <div id="transfersWrap"><div class="empty">Belum ada file yang diunduh atau dikirim ke PC.</div></div>
</div>

<div class="card">
  <div class="section-head">
    <div class="section-title">Sesi Streaming Arsip (RAR / 7z / ZIP)</div>
    <span class="subtitle" id="refreshStamp">—</span>
  </div>
  <div id="sessionsWrap"><div class="empty">Belum ada sesi streaming aktif.</div></div>
</div>

<script>
(function() {
  const fmtMb = (b) => (b / (1024 * 1024)).toFixed(1) + ' MB';
  const fmtSec = (s) => {
    const n = Math.max(0, Math.floor(s || 0));
    const h = Math.floor(n / 3600), m = Math.floor((n % 3600) / 60), sc = n % 60;
    const p = (x) => String(x).padStart(2, '0');
    return h > 0 ? `${h}:${p(m)}:${p(sc)}` : `${p(m)}:${p(sc)}`;
  };
  const esc = (s) => String(s || '').replace(/[&<>"]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));

  async function refresh() {
    try {
      const r = await fetch('/api/dashboard/status', { cache: 'no-store' });
      if (!r.ok) return;
      const d = await r.json();
      document.getElementById('hostLine').textContent =
        `${d.host} • Port ${d.port} • LAN: ${(d.lanIps || []).join(', ') || '127.0.0.1'}`;
      document.getElementById('enginePill').textContent = `Engine: ${d.extractor}`;
      const pinEl = document.getElementById('pinPill');
      pinEl.textContent = d.authRequired ? 'PIN: Aktif (Terlindungi)' : 'PIN: Nonaktif';
      pinEl.className = 'pill ' + (d.authRequired ? 'warn' : '');

      document.getElementById('freeMbVal').textContent = d.freeMb >= 0 ? `${d.freeMb} MB` : 'N/A';
      document.getElementById('minFreeSub').textContent = `Batas aman: ${d.minFreeMb} MB • Idle TTL: ${d.idleTtlSec} dtk`;
      document.getElementById('cacheUsedVal').textContent = `${d.cacheUsedMb} MB`;
      document.getElementById('sessionCountSub').textContent = `${(d.sessions || []).length} sesi aktif`;

      const cast = d.cast || {};
      document.getElementById('castStateVal').textContent = cast.active ? (cast.paused ? 'Paused' : 'Playing') : 'Idle';
      document.getElementById('castPlayersSub').textContent = 'Player: ' + ((d.availablePlayers || []).join(', ') || 'browser');
      const castCard = document.getElementById('castCard');
      if (cast.active) {
        castCard.hidden = false;
        document.getElementById('castTitle').textContent = `${cast.title || 'Media'} (${(cast.currentIndex || 0) + 1}/${cast.totalItems || 1})`;
        const pct = cast.durationSec > 0 ? Math.min(100, (cast.positionSec / cast.durationSec) * 100) : 0;
        document.getElementById('castBar').style.width = pct.toFixed(1) + '%';
        document.getElementById('castMeta').textContent =
          `Player: ${cast.player} • ${fmtSec(cast.positionSec)} / ${fmtSec(cast.durationSec)} • Speed ${cast.speed || 1}x • Vol ${cast.volume || 100}%`;
      } else {
        castCard.hidden = true;
      }

      const saveDirEl = document.getElementById('saveDirLine');
      if (saveDirEl) {
        saveDirEl.textContent = 'Folder simpan: ' + (d.saveDir || '—');
      }
      const transfersWrap = document.getElementById('transfersWrap');
      const transfers = d.transfers || [];
      if (!transfers.length) {
        transfersWrap.innerHTML = '<div class="empty">Belum ada file yang diunduh atau dikirim ke PC.</div>';
      } else {
        const kindLabel = (k) => k === 'rar_save' ? 'RAR Save' : (k === 'phone_upload' ? 'Dari HP' : 'PC Download');
        transfersWrap.innerHTML = transfers.map((t) => {
          const pct = Math.max(0, Math.min(100, Number(t.percent || 0)));
          const stClass = t.status === 'completed' ? 'ok' : (t.status === 'failed' || t.status === 'cancelled' ? 'warn' : '');
          const stText = t.status === 'completed' ? 'Selesai' : (t.status === 'running' ? `${pct.toFixed(1)}%` : (t.error || t.status));
          const spd = t.speedBps > 0 ? `${(t.speedBps / (1024 * 1024)).toFixed(2)} MB/s` : '—';
          const sizePart = t.totalBytes > 0 ? `${fmtMb(t.downloadedBytes)} / ${fmtMb(t.totalBytes)}` : fmtMb(t.downloadedBytes);
          const actionLabel = t.status === 'running' ? 'Batal' : 'Hapus';
          return `<div class="session">
            <div class="session-top">
              <div class="session-name">${esc(t.filename || t.taskId)}</div>
              <div class="pill-row">
                <span class="pill">${esc(kindLabel(t.kind))}</span>
                <span class="pill ${stClass}">${esc(stText)}</span>
                <button class="btn danger" style="padding:4px 9px;font-size:11px;" onclick="window._suzuRemoveTransfer('${esc(t.taskId)}')">${actionLabel}</button>
              </div>
            </div>
            <div class="bar-bg"><div class="bar-fill" style="width:${pct.toFixed(1)}%"></div></div>
            <div class="session-meta">
              <span>${sizePart}</span>
              <span>Kecepatan: ${spd}</span>
              <span>Sumber: ${esc(t.sourceLabel || '—')}</span>
            </div>
          </div>`;
        }).join('');
      }

      const wrap = document.getElementById('sessionsWrap');
      const sessions = d.sessions || [];
      if (!sessions.length) {
        wrap.innerHTML = '<div class="empty">Belum ada sesi streaming aktif.</div>';
      } else {
        wrap.innerHTML = sessions.map((s) => {
          const pct = s.totalBytes > 0 ? Math.min(100, (s.writtenBytes / s.totalBytes) * 100) : (s.completed ? 100 : 0);
          const status = s.error ? `Error: ${s.error}` : (s.completed ? 'Selesai' : s.phase);
          return `<div class="session">
            <div class="session-top">
              <div class="session-name">${esc(s.entryName || s.sessionId)}</div>
              <div class="pill-row">
                <span class="pill ${s.error ? 'warn' : (s.completed ? 'ok' : '')}">${esc(status)}</span>
                ${!s.error ? `<button class="btn" style="padding:4px 10px;font-size:11px;" onclick="window._suzuSaveRar('${esc(s.sessionId)}', '${esc(s.entryName || '')}')">Simpan ke PC</button>` : ''}
              </div>
            </div>
            <div class="bar-bg"><div class="bar-fill" style="width:${pct.toFixed(1)}%"></div></div>
            <div class="session-meta">
              <span>${fmtMb(s.writtenBytes)} / ${fmtMb(s.totalBytes)} (${pct.toFixed(1)}%)</span>
              <span>Kecepatan: ${s.speedMbps || 0} MB/s</span>
              <span>Workers: ${s.activeWorkers || 4}</span>
              <span>Stream aktif: ${s.activeStreams || 0}</span>
              <span>MKV Clusters: ${s.clusterCount || 0}</span>
            </div>
          </div>`;
        }).join('');
      }
      document.getElementById('refreshStamp').textContent = 'Diperbarui ' + new Date().toLocaleTimeString();
    } catch (e) {}
  }

  window._suzuRemoveTransfer = async (tid) => {
    await fetch('/api/pc/transfers/' + encodeURIComponent(tid), { method: 'DELETE' });
    refresh();
  };
  window._suzuSaveRar = async (sid, name) => {
    await fetch('/api/session/' + encodeURIComponent(sid) + '/save-to-pc', {
      method: 'POST',
      headers: {'Content-Type':'application/json'},
      body: JSON.stringify({ filename: name || '' }),
    });
    refresh();
  };

  document.getElementById('openSaveDirBtn').addEventListener('click', async () => {
    await fetch('/api/pc/open-folder', { method: 'POST', headers: {'Content-Type':'application/json'}, body: '{}' });
  });
  document.getElementById('clearCacheBtn').addEventListener('click', async () => {
    await fetch('/api/dashboard/clear-cache', { method: 'POST', headers: {'Content-Type':'application/json'}, body: '{}' });
    refresh();
  });
  document.getElementById('stopCastBtn').addEventListener('click', async () => {
    await fetch('/api/cast', { method: 'DELETE' });
    refresh();
  });

  setInterval(refresh, 1500);
  refresh();
})();
</script>
</body>
</html>
"""
