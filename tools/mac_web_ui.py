from __future__ import annotations

import io
import json
import subprocess
import sys
import threading
import time
from collections import deque
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any

from PIL import Image

from . import __version__
from .config import load_identity
from .controller import CarLinkController
from .uibc import ACTION_DOWN, ACTION_MOVE, ACTION_UP, KEY_CODE_BACK, KEY_CODE_MAIN

HTML_PAGE = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>OpenCarLink Mac — 哪吒S比例模拟与 ICCOA 接收端</title>
<style>
  :root {
    --bg: #0b0e0d; --surface: #141917; --raised: #1d2421; --border: #2c3631;
    --text: #eef3f0; --muted: #93a199; --green: #38d989; --amber: #eba947; --red: #ef6b63;
  }
  * { box-sizing: border-box; user-select: none; }
  body { margin: 0; background: var(--bg); color: var(--text); font-family: -apple-system, "PingFang SC", sans-serif; display: flex; flex-direction: column; height: 100vh; overflow: hidden; }
  header { display: flex; align-items: center; justify-content: space-between; padding: 10px 18px; background: var(--surface); border-bottom: 1px solid var(--border); gap: 12px; flex-wrap: wrap; }
  .brand { display: flex; align-items: center; gap: 10px; }
  .dot { width: 10px; height: 10px; border-radius: 50%; background: var(--muted); display: inline-block; }
  .controls { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
  button, select { background: var(--raised); color: var(--text); border: 1px solid var(--border); border-radius: 8px; padding: 7px 12px; font-size: 13px; font-weight: 500; cursor: pointer; }
  button:hover:not(:disabled), select:hover { border-color: #485850; background: #26302c; }
  button:disabled { opacity: 0.45; cursor: default; }
  button.primary { background: #186e49; border-color: #259966; color: #fff; }
  button.danger { background: #6b2623; border-color: #9e3a35; color: #fff; }
  .status-box { display: flex; align-items: center; gap: 8px; font-size: 13px; }
  main { flex: 1; display: flex; min-height: 0; }
  .stage { flex: 1; position: relative; display: flex; align-items: center; justify-content: center; background: #050706; overflow: hidden; padding: 12px; }
  .netas-card { position: relative; aspect-ratio: 1568 / 1200; height: 100%; max-width: 100%; max-height: 100%; background: #d8c8f0; border: 2px solid #38d989; border-radius: 24px; display: flex; flex-direction: column; justify-content: center; overflow: hidden; }
  .screen-wrap { position: relative; width: 100%; aspect-ratio: 2 / 1; flex-shrink: 0; display: flex; align-items: center; justify-content: center; }
  .seam-top, .seam-bot { position: absolute; left: 0; right: 0; height: 24px; pointer-events: none; z-index: 2; }
  .seam-top { top: 0; }
  .seam-bot { bottom: 0; }
  #screen { width: 100%; height: 100%; object-fit: fill; display: none; cursor: pointer; touch-action: none; border-radius: 0; }
  .media-card { flex: 1; min-width: 0; height: 100%; display: flex; align-items: center; gap: 18px; padding: 14px 20px; border-radius: 24px; background: rgba(255, 255, 255, 0.16); backdrop-filter: blur(20px); -webkit-backdrop-filter: blur(20px); border: 1px solid rgba(255, 255, 255, 0.24); color: #ffffff; box-sizing: border-box; }
  .pet-card { height: 100%; aspect-ratio: 1 / 1; flex-shrink: 0; border-radius: 24px; background: rgba(255, 255, 255, 0.16); backdrop-filter: blur(20px); -webkit-backdrop-filter: blur(20px); border: 1px solid rgba(255, 255, 255, 0.24); display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 6px; color: rgba(255,255,255,0.85); box-sizing: border-box; overflow: hidden; }
  .netas-card.night .media-card, .netas-card.night .pet-card { background: rgba(18, 22, 28, 0.52); border-color: rgba(255, 255, 255, 0.12); }
  @keyframes petBob { 0%, 100% { transform: translateY(0) scale(1); } 50% { transform: translateY(-6px) scale(1.04); } }
  .pet-anim { font-size: 64px; line-height: 1; animation: petBob 1.8s ease-in-out infinite; }
  .pet-label { font-size: 12px; opacity: 0.75; letter-spacing: 0.5px; }
  .album-art { height: 100%; aspect-ratio: 1 / 1; border-radius: 18px; background: linear-gradient(135deg, #1db954 0%, #191414 100%); box-shadow: 0 8px 24px rgba(0, 0, 0, 0.35); flex-shrink: 0; display: flex; align-items: center; justify-content: center; font-size: 42px; overflow: hidden; }
  .media-right { flex: 1; min-width: 0; height: 100%; display: flex; flex-direction: column; justify-content: space-between; padding: 4px 0; }
  .media-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; }
  .media-title { font-size: 24px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; text-shadow: 0 1px 6px rgba(0,0,0,0.35); }
  .media-artist { font-size: 14px; color: rgba(255,255,255,0.75); white-space: nowrap; }
  .media-lyric { font-size: 17px; color: rgba(255,255,255,0.92); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; text-shadow: 0 1px 4px rgba(0,0,0,0.35); }
  .media-progress-row { display: flex; align-items: center; gap: 10px; font-size: 12px; color: rgba(255,255,255,0.75); font-variant-numeric: tabular-nums; }
  .progress-track { flex: 1; height: 5px; border-radius: 999px; background: rgba(255,255,255,0.25); overflow: hidden; }
  .progress-fill { width: 42%; height: 100%; border-radius: 999px; background: #ffffff; }
  .media-controls { display: flex; align-items: center; gap: 18px; }
  .mc-btn { width: 42px; height: 42px; border-radius: 50%; border: none; background: rgba(255,255,255,0.16); color: #ffffff; font-size: 18px; display: inline-flex; align-items: center; justify-content: center; cursor: pointer; }
  .mc-btn.play { width: 48px; height: 48px; background: #ffffff; color: #12161c; font-size: 20px; }
  #screen { width: 100%; height: auto; max-height: 66%; object-fit: contain; display: none; cursor: pointer; touch-action: none; border-radius: 0; }
  .placeholder { text-align: center; color: var(--muted); max-width: 500px; padding: 24px; line-height: 1.6; }
  .placeholder h2 { color: var(--text); margin: 0 0 8px; font-size: 20px; }
  .pin-tag { display: inline-block; margin-top: 10px; padding: 4px 10px; border-radius: 6px; background: var(--raised); border: 1px solid var(--border); font-family: ui-monospace, monospace; font-size: 12px; color: var(--green); }
  aside { width: 370px; background: var(--surface); border-left: 1px solid var(--border); display: flex; flex-direction: column; }
  aside header { padding: 8px 12px; font-size: 12px; color: var(--muted); }
  #logs { flex: 1; margin: 0; padding: 10px 12px; overflow-y: auto; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 11.5px; line-height: 1.5; color: #c4d1ca; white-space: pre-wrap; user-select: text; }
</style>
</head>
<body>
<header>
  <div class="brand">
    <strong>OpenCarLink Mac</strong>
    <span style="font-size:12px;color:var(--muted)" id="resBadge">哪吒S画布测试</span>
  </div>
  <div class="controls">
    <select id="presetSelect" onchange="applyPreset()">
      <option value="1680,720,160">21:9 超宽分屏 (1680×720)</option>
      <option value="1568,1200,160">哪吒S实车互联窗口 1:1 (1568×1200)</option>
      <option value="1280,960,280">4:3 哪吒分屏窗口 (1280×960)</option>
      <option value="1152,1008,280">8:7 哪吒近方屏 (1152×1008)</option>
      <option value="800,1280,260">10:16 哪吒全竖屏 (800×1280)</option>
      <option value="960,1280,280">3:4 竖向窗口 (960×1280)</option>
      <option value="1280,800,280">16:10 宽比例 (1280×800)</option>
      <option value="1280,720,320">16:9 标准横屏 (1280×720)</option>
    </select>
    <button onclick="toggleTheme()">☀/🌙 日夜底色</button>
    <button onclick="cycleAlign()">↕ 贴顶/居中/贴底</button>
    <button id="btnConnect" class="primary" onclick="apiPost('/api/connect')">连接 / 重连</button>
    <button id="btnStop" class="danger" onclick="apiPost('/api/stop')" disabled>停止</button>
    <button onclick="sendKey('back')">← 返回</button>
    <button onclick="sendKey('home')">⌂ 车机主页</button>
    <button onclick="toggleFullscreen()">全屏</button>
  </div>
  <div class="status-box">
    <span id="dot" class="dot"></span>
    <span id="stateText">初始化中…</span>
  </div>
</header>
<main>
  <div class="stage" id="stage">
    <div class="netas-card" id="netasCard" onclick="if(event.target===this) sampleAmbientOnce()">
      <div id="topBar" style="width:100%;flex:1;position:relative;display:flex;align-items:center;justify-content:space-between;padding:24px 24px 16px;gap:16px;box-sizing:border-box;">
        <button id="toggleCardsBtn" onclick="event.stopPropagation();toggleTopCards()" style="position:absolute;top:6px;right:14px;background:transparent;border:none;color:rgba(255,255,255,0.65);font-size:13px;cursor:pointer;padding:4px 10px;z-index:5;">⇄ 双卡模式</button>
        <div id="topCardsWrap" style="width:100%;height:100%;display:flex;align-items:center;justify-content:space-between;gap:16px;">
        <div id="musicCard" style="flex:1.55;height:100%;max-height:210px;border-radius:24px;background:rgba(255,255,255,0.22);border:1px solid rgba(255,255,255,0.35);display:flex;align-items:center;padding:16px 20px;gap:18px;box-sizing:border-box;">
          <div style="width:110px;height:110px;border-radius:16px;background:rgba(255,255,255,0.18);display:flex;align-items:center;justify-content:center;flex-shrink:0;font-size:40px;">💿</div>
          <div style="flex:1;min-width:0;">
            <div style="font-size:13px;opacity:0.75;">● 手机播放源 · 03:30</div>
            <div id="mTitle" style="font-size:26px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:4px;">BIRDS OF A FEATHER</div>
            <div id="mArtist" style="font-size:16px;opacity:0.78;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:2px;">Billie Eilish · HIT ME HARD AND SOFT</div>
          </div>
          <div style="display:flex;align-items:center;gap:10px;flex-shrink:0;">
            <button class="mc-btn" onclick="event.stopPropagation();sendKey('prev')">⏮</button>
            <button class="mc-btn play" id="mPlayBtn" onclick="event.stopPropagation();toggleMockPlay()">⏸</button>
            <button class="mc-btn" onclick="event.stopPropagation();sendKey('next')">⏭</button>
          </div>
        </div>
        <div id="infoCapsule" style="flex:0.95;height:100%;max-height:210px;border-radius:24px;background:rgba(255,255,255,0.22);border:1px solid rgba(255,255,255,0.35);display:flex;align-items:center;justify-content:center;gap:22px;padding:0 20px;box-sizing:border-box;">
          <div style="white-space:nowrap;">
            <div id="cTime" style="font-size:32px;font-weight:700;line-height:1.1;">18:12</div>
            <div id="cSub" style="font-size:14px;opacity:0.75;margin-top:4px;">周日 · NETA S</div>
          </div>
          <div style="width:1px;height:56px;background:rgba(255,255,255,0.28);flex-shrink:0;"></div>
          <div style="white-space:nowrap;">
            <div id="cDate" style="font-size:28px;font-weight:700;line-height:1.1;">11月29日</div>
            <div style="font-size:14px;opacity:0.75;margin-top:4px;">农历十月二十</div>
          </div>
        </div>
        </div>
        <div id="pureClockWrap" style="width:100%;height:100%;max-height:210px;border-radius:24px;background:rgba(255,255,255,0.22);border:1px solid rgba(255,255,255,0.35);display:none;align-items:center;justify-content:center;gap:32px;padding:0 36px;box-sizing:border-box;">
          <div id="pTime" style="font-size:64px;font-weight:700;line-height:1;">18:12</div>
          <div style="width:1px;height:68px;background:rgba(255,255,255,0.28);flex-shrink:0;"></div>
          <div style="white-space:nowrap;">
            <div id="pDate" style="font-size:30px;font-weight:700;line-height:1.15;">11月29日 · 周日</div>
            <div style="font-size:16px;opacity:0.75;margin-top:6px;">农历十月二十 · NETA S</div>
          </div>
        </div>
      </div>
      <div class="screen-wrap">
        <div class="seam-top" id="seamTop"></div>
        <img id="screen" alt="CarLink Stream" draggable="false" />
        <div class="seam-bot" id="seamBot"></div>
      </div>
    </div>
    <div class="placeholder" id="placeholder">
      <h2 id="phTitle">选择画布比例并点击「连接 / 重连」</h2>
      <div id="phBody">切换顶部比例菜单会自动重新握手，实测三星车联在 4:3、近方屏、10:16 全竖屏下的真实排版与触控对齐</div>
      <div class="pin-tag" id="pinInfo">车机 ID 加载中…</div>
    </div>
  </div>
  <aside>
    <header><span>实时协议与分辨率诊断日志</span></header>
    <pre id="logs"></pre>
  </aside>
</main>
<script>
const screen = document.getElementById('screen');
const placeholder = document.getElementById('placeholder');
const logsEl = document.getElementById('logs');
const stateText = document.getElementById('stateText');
const resBadge = document.getElementById('resBadge');
const presetSelect = document.getElementById('presetSelect');
const dot = document.getElementById('dot');
const btnConnect = document.getElementById('btnConnect');
const btnStop = document.getElementById('btnStop');
let streaming = false;
let pointerDown = false;
let lastMove = 0;
let currentActualW = 1280;
let currentActualH = 960;
let syncedSelect = false;

async function apiPost(url, body = {}) {
  await fetch(url, { method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body) });
}
async function applyPreset() {
  const [w, h, dpi] = presetSelect.value.split(',').map(Number);
  await apiPost('/api/set_display', { width: w, height: h, dpi, reconnect: true });
}
function sendKey(key) { apiPost('/api/key', { key }); }
let topCardMode = 0; // 0: dual, 1: pure clock, 2: hidden
function toggleTopCards() {
  topCardMode = (topCardMode + 1) % 3;
  document.getElementById('topCardsWrap').style.display = topCardMode === 0 ? 'flex' : 'none';
  document.getElementById('pureClockWrap').style.display = topCardMode === 1 ? 'flex' : 'none';
  const labels = ['⇄ 双卡模式', '⇄ 纯净时钟', '⇄ 纯净壁纸'];
  document.getElementById('toggleCardsBtn').textContent = labels[topCardMode];
}
let mockPlaying = true;
function toggleMockPlay() {
  mockPlaying = !mockPlaying;
  document.getElementById('mPlayBtn').textContent = mockPlaying ? '⏸' : '▶';
  sendKey(mockPlaying ? 'play' : 'pause');
}
function tickClock() {
  const d = new Date();
  const pad = n => String(n).padStart(2, '0');
  const weeks = ['周日','周一','周二','周三','周四','周五','周六'];
  const timeStr = pad(d.getHours()) + ':' + pad(d.getMinutes());
  const dateStr = (d.getMonth() + 1) + '月' + d.getDate() + '日';
  const t = document.getElementById('cTime');
  if (t) t.textContent = timeStr;
  const s = document.getElementById('cSub');
  if (s) s.textContent = weeks[d.getDay()] + ' · NETA S';
  const dt = document.getElementById('cDate');
  if (dt) dt.textContent = dateStr;
  const pt = document.getElementById('pTime');
  if (pt) pt.textContent = timeStr;
  const pd = document.getElementById('pDate');
  if (pd) pd.textContent = dateStr + ' · ' + weeks[d.getDay()];
}
setInterval(tickClock, 1000);
tickClock();
function toggleFullscreen() {
  const el = document.getElementById('stage');
  if (!document.fullscreenElement) el.requestFullscreen(); else document.exitFullscreen();
}

function mapCoords(e) {
  const rect = screen.getBoundingClientRect();
  if (!rect.width || !rect.height) return null;
  const x = Math.max(0, Math.min(currentActualW - 1, Math.round((e.clientX - rect.left) / rect.width * currentActualW)));
  const y = Math.max(0, Math.min(currentActualH - 1, Math.round((e.clientY - rect.top) / rect.height * currentActualH)));
  return { x, y };
}
screen.addEventListener('pointerdown', (e) => {
  const pt = mapCoords(e); if (!pt) return;
  pointerDown = true; screen.setPointerCapture(e.pointerId);
  apiPost('/api/touch', { action: 0, ...pt });
});
screen.addEventListener('pointermove', (e) => {
  if (!pointerDown) return;
  const now = performance.now(); if (now - lastMove < 30) return; lastMove = now;
  const pt = mapCoords(e); if (pt) apiPost('/api/touch', { action: 2, ...pt });
});
function endTouch(e) {
  if (!pointerDown) return; pointerDown = false;
  const pt = mapCoords(e); if (pt) apiPost('/api/touch', { action: 1, ...pt });
}
screen.addEventListener('pointerup', endTouch);
screen.addEventListener('pointercancel', endTouch);

// Static ambient color sampler: samples ONCE on connect (no distracting changes while driving).
// Click the top/bottom ambient area if you manually change wallpaper to re-sample.
const _ambCanvas = document.createElement('canvas');
_ambCanvas.width = 64;
_ambCanvas.height = 32;
const _ambCtx = _ambCanvas.getContext('2d', { willReadFrequently: true });
let _ambientLocked = false;
function sampleRegion(data, x0, y0, x1, y1) {
  let r = 0, g = 0, b = 0, n = 0;
  for (let y = y0; y < y1; y++) {
    for (let x = x0; x < x1; x++) {
      const i = (y * 64 + x) * 4;
      r += data[i]; g += data[i + 1]; b += data[i + 2]; n++;
    }
  }
  return n ? [Math.round(r / n), Math.round(g / n), Math.round(b / n)] : [180, 165, 220];
}
function sampleAmbientOnce() {
  try {
    if (!screen.naturalWidth || screen.style.display === 'none') return false;
    _ambCtx.drawImage(screen, 0, 0, 64, 32);
    const d = _ambCtx.getImageData(0, 0, 64, 32).data;
    const topEdge = sampleRegion(d, 2, 0, 62, 2);
    const botEdge = sampleRegion(d, 2, 30, 62, 32);
    const topStr = `rgb(${topEdge.join(',')})`;
    const botStr = `rgb(${botEdge.join(',')})`;
    const card = document.getElementById('netasCard');
    card.style.background = `linear-gradient(180deg, ${topStr} 0%, ${topStr} 35%, ${botStr} 65%, ${botStr} 100%)`;
    document.getElementById('seamTop').style.background = `linear-gradient(180deg, ${topStr} 0%, rgba(${topEdge.join(',')},0) 100%)`;
    document.getElementById('seamBot').style.background = `linear-gradient(0deg, ${botStr} 0%, rgba(${botEdge.join(',')},0) 100%)`;
    _ambientLocked = true;
    return true;
  } catch (e) { return false; }
}
setInterval(() => {
  if (!_ambientLocked) sampleAmbientOnce();
}, 1000);

async function poll() {
  try {
    const res = await fetch('/api/status');
    const data = await res.json();
    stateText.textContent = data.state;
    currentActualW = data.actual_width || data.target_width;
    currentActualH = data.actual_height || data.target_height;
    resBadge.textContent = `目标 ${data.target_width}×${data.target_height} | 实出 ${currentActualW}×${currentActualH}`;
    if (!syncedSelect) {
      const key = `${data.target_width},${data.target_height},${data.target_dpi}`;
      for (const opt of presetSelect.options) {
        if (opt.value === key) { presetSelect.value = key; break; }
      }
      syncedSelect = true;
    }
    btnConnect.disabled = data.running;
    btnStop.disabled = !data.running;
    document.getElementById('pinInfo').textContent = `车机: ${data.short_name} | ID: ····${data.car_id.slice(-4)}`;
    dot.style.background = data.has_video ? 'var(--green)' : (data.running ? 'var(--amber)' : 'var(--muted)');
    if (data.has_video && !streaming) {
      streaming = true;
      screen.src = '/stream.mjpg?t=' + Date.now();
      screen.style.display = 'block';
      placeholder.style.display = 'none';
    } else if (!data.has_video && streaming) {
      streaming = false;
      screen.removeAttribute('src');
      screen.style.display = 'none';
      placeholder.style.display = 'block';
    }
    const text = data.logs.join('\\n');
    if (logsEl.textContent !== text) {
      logsEl.textContent = text;
      logsEl.scrollTop = logsEl.scrollHeight;
    }
  } catch (err) {}
  setTimeout(poll, 350);
}
const netasCard = document.getElementById('netasCard');
let alignIdx = 0;
function toggleTheme() {
  netasCard.classList.toggle('night');
}
function cycleAlign() {
  alignIdx = (alignIdx + 1) % 3;
  netasCard.classList.remove('align-center', 'align-bottom');
  if (alignIdx === 1) netasCard.classList.add('align-center');
  if (alignIdx === 2) netasCard.classList.add('align-bottom');
}
function updateFlipClock() {
  const now = new Date();
  const hh = String(now.getHours()).padStart(2, '0');
  const mm = String(now.getMinutes()).padStart(2, '0');
  const elH = document.getElementById('clkH');
  const elM = document.getElementById('clkM');
  if (elH) elH.textContent = hh;
  if (elM) elM.textContent = mm;
}
updateFlipClock();
setInterval(updateFlipClock, 5000);
poll();
</script>
</body>
</html>
"""


class MacWebApp:
    def __init__(self) -> None:
        self.identity = load_identity()
        self.logs: deque[str] = deque(maxlen=250)
        self.state = "等待连接"
        self._frame_cond = threading.Condition()
        self._latest_jpeg: bytes | None = None
        self._frame_seq = 0
        self.controller = CarLinkController(
            self.identity,
            self._on_log,
            self._on_state,
            self._on_video,
        )
        self.controller.set_display_spec(1568, 784, 160, 30)

    def _on_log(self, msg: str) -> None:
        line = f"{time.strftime('%H:%M:%S')}  {msg}"
        self.logs.append(line)
        print(f"[LOG] {line}", flush=True)

    def _on_state(self, value: str) -> None:
        self.state = value
        print(f"[STATE] {value}", flush=True)
        if value in {"已真实断开，可重新连接", "连接失败", "已停止", "需要拔插 USB"}:
            with self._frame_cond:
                self._latest_jpeg = None
                self._frame_cond.notify_all()

    def _on_video(self, image: Image.Image) -> None:
        buf = io.BytesIO()
        image.convert("RGB").save(buf, format="JPEG", quality=82)
        data = buf.getvalue()
        with self._frame_cond:
            self._latest_jpeg = data
            self._frame_seq += 1
            self._frame_cond.notify_all()

    def connect(self) -> None:
        if not self.controller.running:
            with self._frame_cond:
                self._latest_jpeg = None
            self.controller.start(full_payload=False)

    def stop(self) -> None:
        if self.controller.running:
            self.controller.stop()

    def set_display_and_reconnect(self, width: int, height: int, dpi: int, reconnect: bool = True) -> None:
        def _worker() -> None:
            if self.controller.running:
                self.controller.stop()
                deadline = time.monotonic() + 18.0
                while self.controller.running and time.monotonic() < deadline:
                    time.sleep(0.25)
            else:
                # Ensure any stale AOA state on USB is reset before re-negotiating
                from .usb_cycle import cycle_phone_port, wait_for_phone_mode

                cycle_phone_port("macos:18D1:2D01")
                wait_for_phone_mode(6.0, stable_seconds=1.2)
            self.controller.set_display_spec(width, height, dpi)
            self._on_log(f"已切换画布参数为 {self.controller.display_width}x{self.controller.display_height} (DPI {self.controller.display_dpi})")
            if reconnect:
                self.connect()

        threading.Thread(target=_worker, daemon=True).start()


def run_mac_web(port: int = 8765, auto_connect: bool = True, open_browser: bool = True) -> None:
    app = MacWebApp()

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt: str, *args: Any) -> None:
            return

        def _send_json(self, payload: dict[str, Any]) -> None:
            raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def do_GET(self) -> None:
            if self.path == "/" or self.path.startswith("/?"):
                raw = HTML_PAGE.encode("utf-8")
                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)
                return
            if self.path == "/api/status":
                self._send_json(
                    {
                        "version": __version__,
                        "state": app.state,
                        "running": app.controller.running,
                        "has_video": app._latest_jpeg is not None,
                        "target_width": app.controller.display_width,
                        "target_height": app.controller.display_height,
                        "target_dpi": app.controller.display_dpi,
                        "actual_width": app.controller.actual_width,
                        "actual_height": app.controller.actual_height,
                        "car_id": app.identity.car_id,
                        "short_name": app.identity.short_name,
                        "pin_code": app.identity.pin_code,
                        "logs": list(app.logs),
                    }
                )
                return
            if self.path.startswith("/stream.mjpg"):
                self.send_response(HTTPStatus.OK)
                self.send_header("Cache-Control", "no-store, private")
                self.send_header("Content-Type", "multipart/x-mixed-replace; boundary=frame")
                self.end_headers()
                seen = -1
                try:
                    while True:
                        with app._frame_cond:
                            app._frame_cond.wait_for(
                                lambda: app._frame_seq != seen or app._latest_jpeg is None,
                                timeout=1.0,
                            )
                            jpeg = app._latest_jpeg
                            seen = app._frame_seq
                        if jpeg is None:
                            break
                        header = (
                            b"--frame\r\nContent-Type: image/jpeg\r\nContent-Length: "
                            + str(len(jpeg)).encode("ascii")
                            + b"\r\n\r\n"
                        )
                        self.wfile.write(header + jpeg + b"\r\n")
                        self.wfile.flush()
                except (BrokenPipeError, ConnectionResetError):
                    pass
                return
            self.send_error(HTTPStatus.NOT_FOUND)

        def do_POST(self) -> None:
            length = int(self.headers.get("Content-Length", "0"))
            body = json.loads(self.rfile.read(length) or b"{}")
            if self.path == "/api/connect":
                app.connect()
                self._send_json({"ok": True})
                return
            if self.path == "/api/stop":
                app.stop()
                self._send_json({"ok": True})
                return
            if self.path == "/api/set_display":
                app.set_display_and_reconnect(
                    int(body.get("width", 1280)),
                    int(body.get("height", 960)),
                    int(body.get("dpi", 280)),
                    bool(body.get("reconnect", True)),
                )
                self._send_json({"ok": True})
                return
            if self.path == "/api/touch":
                action_map = {0: ACTION_DOWN, 1: ACTION_UP, 2: ACTION_MOVE}
                act = action_map.get(int(body.get("action", 0)), ACTION_DOWN)
                app.controller.send_touch(act, int(body.get("x", 0)), int(body.get("y", 0)))
                self._send_json({"ok": True})
                return
            if self.path == "/api/key":
                code = KEY_CODE_BACK if body.get("key") == "back" else KEY_CODE_MAIN
                app.controller.send_key(code)
                self._send_json({"ok": True})
                return
            self.send_error(HTTPStatus.NOT_FOUND)

    server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    url = f"http://127.0.0.1:{port}"
    print(f"[OpenCarLink Mac] Web 车机接收端已启动：{url}", flush=True)
    if open_browser and sys.platform == "darwin":
        subprocess.Popen(["open", url])
    if auto_connect:
        threading.Timer(0.6, app.connect).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        app.stop()
        server.server_close()
