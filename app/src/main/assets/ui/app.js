let state = {
  schedulerRunning: false,
  settings: {},
  proxyGroups: [],
  accounts: [],
  shifts: [],
  logs: []
};

let selId = null;
let activeTab = 'auto';
let logFilter = 'ALL'; // 'ALL' | 'SELECTED'
let pinRunningTop = false;
try { pinRunningTop = localStorage.getItem('vlm_pin_running_top') === '1'; } catch {}
let dragAccountId = null;
let activeRowDrag = false;
let activeAuditResize = false;
let auditBoxHeight = 220;
let auditExpandAll = false;
try {
  const hSaved = Number(localStorage.getItem('vlm_audit_box_h_v1'));
  if (Number.isFinite(hSaved) && hSaved >= 100 && hSaved <= 900) auditBoxHeight = Math.round(hSaved);
  auditExpandAll = localStorage.getItem('vlm_audit_expand_v1') === '1';
} catch {}

// Anti-click-swallow & SSE render throttling
let pointerDownActive = false;
let lastPointerUpAt = 0;
let sseRenderTimer = null;
let sseRenderPending = false;
let lastRenderAt = 0;
let lastProxyEditSig = '';

function isUiClickProtected() {
  return pointerDownActive || activeRowDrag || activeAuditResize || (Date.now() - lastPointerUpAt < 320);
}

function flushPendingSseRender() {
  if (!sseRenderPending) return;
  if (isUiClickProtected()) {
    if (!sseRenderTimer) {
      sseRenderTimer = setTimeout(() => { sseRenderTimer = null; flushPendingSseRender(); }, 180);
    }
    return;
  }
  sseRenderPending = false;
  lastRenderAt = Date.now();
  renderAll();
}

function scheduleSseRender() {
  sseRenderPending = true;
  if (isUiClickProtected()) {
    if (!sseRenderTimer) {
      sseRenderTimer = setTimeout(() => { sseRenderTimer = null; flushPendingSseRender(); }, 200);
    }
    return;
  }
  const wait = Math.max(0, 450 - (Date.now() - lastRenderAt));
  if (wait <= 10) {
    flushPendingSseRender();
  } else if (!sseRenderTimer) {
    sseRenderTimer = setTimeout(() => { sseRenderTimer = null; flushPendingSseRender(); }, wait);
  }
}

document.addEventListener('pointerdown', () => { pointerDownActive = true; }, true);
const onPointerRelease = () => {
  if (!pointerDownActive) return;
  pointerDownActive = false;
  lastPointerUpAt = Date.now();
  if (sseRenderPending && !sseRenderTimer) {
    sseRenderTimer = setTimeout(() => { sseRenderTimer = null; flushPendingSseRender(); }, 340);
  }
};
document.addEventListener('pointerup', onPointerRelease, true);
document.addEventListener('pointercancel', onPointerRelease, true);
window.addEventListener('blur', () => { pointerDownActive = false; });

// Draft state preserves unsaved user edits across SSE refreshes and tab switches
let draftAcc = null;
let dirtyAcc = false;
let dirtyTgd = false;
let draftSettings = null;
let dirtySettings = false;
let lastServerTgdByAcc = new Map();
let autoSaveTimer = null;

const TABS_ROW1 = [
  ['basic', 'Cơ bản'],
  ['auto', 'Tự động'],
  ['mail', 'Dồn Thư & Lọc'],
  ['tower', 'Leo Tháp & Boss'],
  ['acc', 'Tài khoản & IP']
];
const TABS_ROW2 = [
  ['summary', 'Thông tin tổng'],
  ['logs', 'Nhật ký'],
  ['android', 'Cài đặt Android']
];

async function api(url, method = 'GET', body = null) {
  const opts = { method, headers: {} };
  if (body !== null) {
    opts.headers['Content-Type'] = 'application/json';
    opts.body = JSON.stringify(body);
  }
  const res = await fetch(url, opts);
  const data = await res.json().catch(() => ({}));
  if (!res.ok || data.ok === false) {
    throw new Error(data.error || `HTTP ${res.status}`);
  }
  return data;
}

function fmtNum(n) {
  const num = Number(n || 0);
  if (!num) return '0';
  if (num >= 1e9) return (num / 1e9).toFixed(2) + 'B';
  if (num >= 1e6) return (num / 1e6).toFixed(2) + 'M';
  if (num >= 1e3) return (num / 1e3).toFixed(1) + 'K';
  return String(Math.round(num));
}

function esc(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function toast(msg) {
  const el = document.getElementById('toast');
  if (!el) return;
  el.textContent = msg;
  el.style.display = 'block';
  clearTimeout(toast._t);
  toast._t = setTimeout(() => { el.style.display = 'none'; }, 2600);
}

function normDnl(s) {
  return String(s || '')
    .trim()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[đĐ]/g, 'd')
    .toLowerCase()
    .replace(/\s+/g, ' ');
}

function cloneJson(obj, fallback = {}) {
  try { return JSON.parse(JSON.stringify(obj ?? fallback)); } catch { return { ...fallback }; }
}

function getSelectedAccount() {
  const list = state.accounts || [];
  if (list.length === 0) return null;
  let found = selId ? list.find((a) => a.id === selId) : null;
  if (!found) {
    found = list[0];
    selId = found.id;
  }
  return found;
}

function resetDraftForAccount(acc) {
  if (!acc) {
    draftAcc = null;
    dirtyAcc = false;
    dirtyTgd = false;
    return;
  }
  draftAcc = {
    id: acc.id,
    username: acc.username || '',
    password: '••••••',
    charName: acc.charName || '',
    role: acc.role || 'CLONE',
    proxyGroupId: acc.proxyGroupId || 'direct',
    shiftGroup: acc.shiftGroup || 0,
    mainAccountId: acc.mainAccountId || '',
    keepRunningAfterDaily: Boolean(acc.keepRunningAfterDaily),
    autoConfig: cloneJson(acc.autoConfig, {}),
    transferConfig: cloneJson(acc.transferConfig, {})
  };
  dirtyAcc = false;
  dirtyTgd = false;
}

function resetDraftSettings() {
  draftSettings = cloneJson(state.settings, {});
  dirtySettings = false;
}

function ensureDrafts() {
  const acc = getSelectedAccount();
  if (!acc) {
    draftAcc = null;
  } else if (!draftAcc || draftAcc.id !== acc.id) {
    resetDraftForAccount(acc);
  }
  if (!draftSettings) {
    resetDraftSettings();
  }
}

const EVENT_EXCHANGE_OPTIONS = [
  { label: 'Đại Hồng Bao', title: 'Mở ra KNB không khóa' },
  { label: 'Hồng Bao', title: 'Tiểu Hồng Bao (Bạc / KNB)' },
  { label: 'Tiên Thảo Lộ', title: 'Bùa x2 kinh nghiệm luyện công' },
  { label: 'Tiên Thảo Lộ Đặc Biệt', title: 'Bùa x2.5 kinh nghiệm cao cấp' },
  { label: 'Quế Hoa Tửu', title: 'Rượu tăng may mắn / thuộc tính' }
];

function collectCheckedDnlList() {
  const checked = Array.from(document.querySelectorAll('.dnlCat:checked')).map((el) => String(el.value || '').trim()).filter(Boolean);
  const seen = new Set();
  const out = [];
  for (const label of checked) {
    const rawKey = normDnl(label);
    const key = rawKey === 'tieu hong bao' ? 'hong bao' : rawKey;
    if (!key || seen.has(key)) continue;
    seen.add(key);
    out.push(rawKey === 'tieu hong bao' ? 'Hồng Bao' : label);
  }
  return out;
}

const SECT_ABBR_VN = {
  shaolin: { abbr: 'TL', label: 'Thiếu Lâm', style: 'melee' },
  'thieu lam': { abbr: 'TL', label: 'Thiếu Lâm', style: 'melee' },
  tianwang: { abbr: 'TV', label: 'Thiên Vương', style: 'melee' },
  'thien vuong': { abbr: 'TV', label: 'Thiên Vương', style: 'melee' },
  tangmen: { abbr: 'ĐM', label: 'Đường Môn', style: 'ranged' },
  'duong mon': { abbr: 'ĐM', label: 'Đường Môn', style: 'ranged' },
  wudu: { abbr: 'NĐ', label: 'Ngũ Độc', style: 'ranged' },
  'ngu doc': { abbr: 'NĐ', label: 'Ngũ Độc', style: 'ranged' },
  emei: { abbr: 'NM', label: 'Nga Mi', style: 'ranged' },
  'nga mi': { abbr: 'NM', label: 'Nga Mi', style: 'ranged' },
  'nga my': { abbr: 'NM', label: 'Nga Mi', style: 'ranged' },
  cuiyan: { abbr: 'TY', label: 'Thúy Yên', style: 'ranged' },
  'thuy yen': { abbr: 'TY', label: 'Thúy Yên', style: 'ranged' },
  gaibang: { abbr: 'CB', label: 'Cái Bang', style: 'ranged' },
  'cai bang': { abbr: 'CB', label: 'Cái Bang', style: 'ranged' },
  tianren: { abbr: 'TN', label: 'Thiên Nhẫn', style: 'melee' },
  'thien nhan': { abbr: 'TN', label: 'Thiên Nhẫn', style: 'melee' },
  wudang: { abbr: 'VĐ', label: 'Võ Đang', style: 'ranged' },
  'vo dang': { abbr: 'VĐ', label: 'Võ Đang', style: 'ranged' },
  kunlun: { abbr: 'CL', label: 'Côn Lôn', style: 'ranged' },
  'con lon': { abbr: 'CL', label: 'Côn Lôn', style: 'ranged' },
  'con luan': { abbr: 'CL', label: 'Côn Lôn', style: 'ranged' },
  huashan: { abbr: 'HS', label: 'Hoa Sơn', style: 'melee' },
  'hoa son': { abbr: 'HS', label: 'Hoa Sơn', style: 'melee' }
};

function formatVnSectBadge(acc, rt = {}) {
  const tel = rt.telemetry || {};
  const rawShort = String(rt.sectShort || acc?.sectShort || tel.sectShort || '').trim();
  const rawName = String(rt.sectName || acc?.sectName || tel.sectName || '').trim();
  const rawSkill = String(rt.mainSkill || acc?.mainSkill || tel.mainSkill || '').trim();
  const foldS = (x) => normDnl(x).replace(/[^a-z0-9\s]/g, ' ').replace(/\s+/g, ' ').trim();
  const meta = SECT_ABBR_VN[foldS(rawName)] || SECT_ABBR_VN[foldS(rawShort.split('-')[0] || '')] || null;
  let badge = rawShort;
  if (meta) {
    const skPart = rawShort.includes('-') ? rawShort.split('-').slice(1).join('-').trim() : '';
    badge = skPart ? `${meta.abbr}-${skPart}` : meta.abbr;
  }
  const fullSect = meta ? meta.label : rawName;
  let style = String(tel.towerCombatStyle || '').trim();
  if (!style) {
    const fSk = foldS(rawSkill);
    if (fSk.includes('dat ma') || fSk.includes('hoanh tao') || fSk.includes('van long') || fSk.includes('nhan kiem') || fSk.includes('truy ') || fSk.includes('pha thien')) {
      style = 'melee';
    } else if (fSk.includes('vo tuong') || fSk.includes('thien ngoai') || fSk.includes('thien dia') || (meta && meta.style === 'ranged')) {
      style = 'ranged';
    } else if (meta) {
      style = meta.style;
    }
  }
  return { badge, sectName: fullSect, mainSkill: rawSkill, style };
}

function statusMeta(st, rt = null) {
  if (st === 'RUNNING') return { dot: 'g', cls: 'st-g', label: 'ngầm · đang chạy' };
  if (st === 'PAUSED_VISIBLE') return { dot: 'p', cls: 'st-p', label: 'đang mở game' };
  if (st === 'TRANSFERRING') return { dot: 'b', cls: 'st-b', label: 'đang dồn Thư' };
  if (st === 'STARTING' || st === 'LOGGING_IN') return { dot: 'r', cls: 'st-r', label: 'đang vào game…' };
  if (st === 'ERROR') return { dot: 'r', cls: 'st-r', label: 'lỗi' };
  if (rt && rt.error) return { dot: 'r', cls: 'st-r', label: 'lỗi' };
  if (rt && rt.manualPaused) return { dot: 'y', cls: 'st-y', label: '⏸ dừng tay' };
  return { dot: '', cls: '', label: 'tạm dừng' };
}

function buildActivitySummary(acc) {
  const rt = acc.runtime || {};
  const tel = rt.telemetry || {};
  const vnDate = state.queueSummary?.vnDate || '';
  const isDoneToday = Boolean(vnDate && acc.dailyProgress?.farmDoneDate === vnDate);
  const isTowerDone = Boolean(vnDate && acc.dailyProgress?.towerDoneDate === vnDate);
  const wantsTower = Boolean(acc.autoConfig?.thapNeDon || (acc.autoConfig?.afterDailyEnabled && acc.autoConfig?.thap && !acc.autoConfig?.afterDailyFarm));

  const tags = [];
  if (rt.status === 'STOPPED' && rt.manualPaused) tags.push(`<span class="badge-mini warn" title="Đã bấm Dừng thủ công — không tự đăng nhập lại cho tới khi bấm Chạy / Chạy tất cả">⏸ Dừng tay</span>`);
  if (isDoneToday) tags.push(`<span class="badge-mini ok">✓ Xong ngày</span>`);
  if (rt.status === 'RUNNING' && tel.blackScreenOn === true) {
    tags.push(`<span class="badge-mini info" title="Đang bật màn hình đen + giảm lowFx">🌑</span>`);
  }
  const liveFpm = (typeof rt.towerLiveFpm === 'number' && rt.towerLiveFpm >= 0) ? rt.towerLiveFpm : Number(acc.dailyProgress?.towerSpeedFpm || 0);
  const floorNum = (typeof rt.towerLatestFloor === 'number' && rt.towerLatestFloor >= 0) ? rt.towerLatestFloor : Number(acc.dailyProgress?.towerFloorToday || 0);
  if (isTowerDone) {
    tags.push(`<span class="badge-mini ok">Tháp 1000</span>`);
  } else if (wantsTower || floorNum > 0) {
    tags.push(`<span class="badge-mini info">Tháp ${floorNum}/1000${liveFpm > 0 ? ` (${liveFpm}t/p)` : ''}</span>`);
  }
  if (acc.autoConfig?.theGiaoDich) {
    tags.push(`<span class="badge-mini warn" title="Đang bật Tự mua Thẻ Giao Dịch (đồng bộ in-game)">Thẻ GD</span>`);
  }

  const parts = [];
  if (rt.actionStatus || rt.phase) parts.push(rt.actionStatus || rt.phase);
  if (tel.daTauQuest) parts.push(`DT:${tel.daTauQuest}`);
  const pbVal = tel.pbSummary || (typeof tel.pbDone === 'boolean' ? (tel.pbDone ? 'Xong' : 'Chưa') : '');
  if (pbVal) parts.push(`PB:${pbVal}`);
  if (tel.knbSummary) parts.push(`KNB:${tel.knbSummary}`);
  if (tel.daiHongBao) parts.push(`ĐHB:${tel.daiHongBao}`);
  if (acc.autoConfig?.tbk && tel.tbkSummary) parts.push(`TBK:${tel.tbkSummary}`);
  if (acc.autoConfig?.st && tel.stSummary) parts.push(`ST:${tel.stSummary}`);
  if (acc.autoConfig?.lienDau && tel.lienDauSummary) parts.push(`LĐ:${tel.lienDauSummary}`);
  if (acc.autoConfig?.wb && tel.wbSummary) parts.push(`BT:${tel.wbSummary}`);
  if (tel.bossHoangKim) parts.push(`HK:${tel.bossHoangKim}`);

  const plainText = parts.join(' · ') || (rt.error ? `Lỗi: ${rt.error}` : '—');
  return {
    html: `${tags.join('')}${esc(plainText)}`,
    title: parts.join(' | ') || plainText
  };
}

function renderTableAndSummary() {
  if (activeRowDrag) return;
  const accounts = state.accounts || [];
  const vnDate = state.queueSummary?.vnDate || '';
  const listWrap = document.getElementById('listWrap');
  const prevScroll = listWrap ? listWrap.scrollTop : 0;

  getSelectedAccount();
  const savedIdxMap = new Map(accounts.map((a, i) => [a.id, i]));
  const isOnlineStatus = (st) => ['RUNNING', 'LOGGING_IN', 'STARTING', 'TRANSFERRING', 'PAUSED_VISIBLE'].includes(st);
  const displayAccounts = pinRunningTop
    ? [...accounts].sort((a, b) => {
        const oa = isOnlineStatus(a.runtime?.status) ? 0 : 1;
        const ob = isOnlineStatus(b.runtime?.status) ? 0 : 1;
        if (oa !== ob) return oa - ob;
        return (savedIdxMap.get(a.id) ?? 0) - (savedIdxMap.get(b.id) ?? 0);
      })
    : accounts;

  const pxMap = new Map((state.proxyGroups || []).map((g) => [g.id, g]));
  const tbody = document.getElementById('accountsTbody');
  if (accounts.length === 0) {
    tbody.innerHTML = `<tr><td colspan="10" style="text-align:center;color:#777;padding:18px;">Chưa có tài khoản nào — bấm <b>＋ Thêm</b> hoặc <b>📋 Nhập nhiều</b> để thêm dàn acc.</td></tr>`;
  } else {
    tbody.innerHTML = displayAccounts.map((acc) => {
      const rt = acc.runtime || {};
      const st = statusMeta(rt.status, rt);
      const px = pxMap.get(acc.proxyGroupId || 'direct');
      const ipName = px?.name || acc.proxyGroupId || 'direct';
      const slotTag = rt.slotIndex ? ` (:slot${rt.slotIndex})` : '';
      const savedIdx = savedIdxMap.get(acc.id) ?? 0;
      const actInfo = buildActivitySummary(acc);
      const rowCls = [
        'row',
        acc.id === selId ? 'sel' : '',
        (rt.status === 'STOPPED' || !rt.status) && !rt.error ? 'off' : '',
        rt.status === 'PAUSED_VISIBLE' ? 'vis' : '',
        rt.status === 'ERROR' || rt.error ? 'err' : ''
      ].filter(Boolean).join(' ');
      const displayName = acc.charName || acc.username;
      const subUser = acc.charName ? ` <span style="color:#666">(${esc(acc.username)})</span>` : '';
      const sectMetaVn = formatVnSectBadge(acc, rt);
      const sectShort = sectMetaVn.badge;
      const sectFullTitle = [sectMetaVn.sectName, sectMetaVn.mainSkill].filter(Boolean).join(' · ');
      const sectBadge = sectShort
        ? `<span class="tag-sect" title="${esc(sectFullTitle || sectShort)}">${esc(sectShort)}</span>`
        : '';
      const keepPin = acc.keepRunningAfterDaily ? ' 📌' : '';
      const transferTarget = acc.transferConfig?.targetMainCharName ? ` · Dồn→${acc.transferConfig.targetMainCharName}` : '';

      const knbTodayRow = acc.stats?.dailyDate === vnDate ? (Number(acc.stats?.knbSentToday) || 0) : 0;
      const itemsTodayRow = acc.stats?.dailyDate === vnDate ? (Number(acc.stats?.itemsSentToday) || 0) : 0;
      return `<tr class="${rowCls}" data-acc-id="${esc(acc.id)}">
        <td class="c"><input type="checkbox" data-act="toggle-enabled" data-id="${esc(acc.id)}" ${acc.enabled ? 'checked' : ''} title="Bật/tắt chạy tự động" /></td>
        <td><span class="drag-grip" title="Kéo thả để sắp xếp thứ tự">⋮⋮</span>${savedIdx + 1}</td>
        <td class="col-name" title="${esc(acc.username)}${sectFullTitle ? ` · ${esc(sectFullTitle)}` : ''}${transferTarget}">${acc.role === 'MAIN' ? '<span class="tag-main">MAIN</span>' : ''}<span class="dot ${st.dot}"></span><span class="acc-char-link" title="Chạm đúp vào tên nhân vật để mở xem game thực tế">${esc(displayName)}</span>${sectBadge}${subUser}</td>
        <td title="${esc(ipName)}">${esc(ipName)}${slotTag}${keepPin}</td>
        <td class="${rt.error ? 'st-r' : st.cls}" title="${esc(rt.error || st.label)}">${rt.error ? `lỗi: ${esc(rt.error)}` : esc(st.label)}</td>
        <td class="n">${fmtNum(rt.knb)}</td>
        <td class="n">${rt.gold ? `${fmtNum(rt.gold)}v` : '0'}</td>
        <td title="${esc(actInfo.title)}">${actInfo.html}</td>
        <td class="n" title="Hôm nay: ${fmtNum(knbTodayRow)} KNB (+${itemsTodayRow} đồ) · Tổng tích lũy: ${fmtNum(acc.stats?.totalKnbSent || 0)} KNB (${acc.stats?.totalItemsSent || 0} đồ · ${acc.stats?.totalTransfers || 0} lần)">${knbTodayRow > 0 ? fmtNum(knbTodayRow) : '–'}</td>
        <td class="n">${rt.heapMb ? `${rt.heapMb} MB` : '–'}</td>
      </tr>`;
    }).join('');
  }
  if (listWrap) listWrap.scrollTop = prevScroll;

  const selAcc = getSelectedAccount();
  const selRt = selAcc?.runtime || {};
  const selOnline = ['RUNNING', 'LOGGING_IN', 'STARTING', 'TRANSFERRING', 'PAUSED_VISIBLE'].includes(selRt.status);
  const bStart = document.getElementById('btnRowStart');
  const bStop = document.getElementById('btnRowStop');
  const bTr = document.getElementById('btnRowTransfer');
  if (bStart) bStart.disabled = !selAcc || selOnline;
  if (bStop) bStop.disabled = !selAcc || !selOnline;
  if (bTr) bTr.disabled = !selAcc;

  // Update 1-line Status Bar
  const playing = accounts.filter((a) => ['RUNNING', 'TRANSFERRING'].includes(a.runtime?.status));
  const loggingIn = accounts.filter((a) => ['STARTING', 'LOGGING_IN'].includes(a.runtime?.status));
  const totalHeap = accounts.reduce((s, a) => s + (Number(a.runtime?.heapMb) || 0), 0);
  const totalKnbSent = accounts.reduce((s, a) => s + (Number(a.stats?.totalKnbSent) || 0), 0);
  const sys = state.system || {};
  const qSum = state.queueSummary || {};
  const knbToday = Number(qSum.knbSentToday || 0);
  const itemsToday = Number(qSum.itemsSentToday || 0);
  const bossInfo = qSum.bossHk || {};
  const ramTxt = sys.appPssMb > 0
    ? `App ${sys.appPssMb} MB (Máy ${sys.ramPercent || '?'}% · ${sys.workerProcessCount || 0} nhân)`
    : (sys.totalRamGb ? `${sys.usedRamGb}/${sys.totalRamGb} GB (${sys.ramPercent}%)` : `Heap: ${totalHeap.toFixed(0)} MB`);
  const phaseTxt = qSum.phase === 'TOWER'
    ? `Pha 2 Tháp: <b>${qSum.towerDoneCount || 0}/${qSum.towerTotalCount || 0}</b>`
    : `Pha 1 Ngày: <b>${qSum.dailyDoneCount ?? qSum.farmDoneCount ?? 0}/${qSum.dailyTotalCount ?? qSum.totalEnabled ?? accounts.length}</b>`;
  const scaleTag = qSum.smartScaleActive ? ' · <b>[8↔16]</b>' : '';
  const keepAllTag = qSum.schedulerMode === 'KEEP_ALL_RUNNING' ? ' · <b style="color:#0a8a2a">[Giữ chạy tất cả]</b>' : '';
  const bossTotalToday = Number(bossInfo.bossHkTotalKillsToday ?? bossInfo.totalKillsToday ?? 0);
  const bossTxt = (bossInfo.active && !bossInfo.completedEarly)
    ? `<b class="st-r">Boss HK ${esc(bossInfo.label)}: ${bossInfo.doneCount || 0}/${bossInfo.totalEnabled || 0} (còn ${bossInfo.minutesRemaining ?? '?'}p)</b>`
    : (bossInfo.nextLabel ? `Boss HK: <b>${bossTotalToday}</b> · Kế <b>${esc(bossInfo.nextLabel)}</b> (${bossInfo.minutesUntilNext ?? '?'}p)` : `Boss HK: <b>${bossTotalToday}</b>`);

  const leftEl = document.getElementById('statusBarLeft');
  const rightEl = document.getElementById('statusBarRight');
  if (leftEl) {
    const loginSuffix = loggingIn.length > 0 ? ` <span class="note">(+${loggingIn.length} chờ login)</span>` : '';
    leftEl.innerHTML = `${state.schedulerRunning ? '<b class="st-g">● Đang chạy</b>' : '○ Chờ'} · Đang cày: <b>${playing.length}/${accounts.length}</b>${loginSuffix}${scaleTag}${keepAllTag} · ${phaseTxt} · RAM: <b>${ramTxt}</b>`;
  }
  if (rightEl) {
    rightEl.innerHTML = `Hôm nay: <b>${fmtNum(knbToday)} KNB</b> (+${itemsToday} đồ) · Tổng: ${fmtNum(totalKnbSent)} · ${bossTxt}`;
  }
}

function captureActiveTabIntoDraft() {
  const body = document.getElementById('tabBody');
  if (!body) return;
  if (draftAcc) {
    const ac = draftAcc.autoConfig || (draftAcc.autoConfig = {});
    const tc = draftAcc.transferConfig || (draftAcc.transferConfig = {});
    if (activeTab === 'basic') {
      const kEl = document.getElementById('bKeepRunning');
      if (kEl) draftAcc.keepRunningAfterDaily = Boolean(kEl.checked);
    } else if (activeTab === 'auto') {
      const ck = (id, key) => {
        const el = document.getElementById(id);
        if (el) ac[key] = Boolean(el.checked);
      };
      ck('aOn', 'on');
      ck('aGd', 'theGiaoDich');
      ck('aDt', 'dt');
      ck('aLdtMua', 'ldtMua');
      ck('aPd', 'pd');
      ck('aSt', 'st');
      ck('aPb', 'pb');
      ck('aWb', 'wb');
      ck('aTbk', 'tbk');
      ck('aLienDau', 'lienDau');
      ck('aTbkTinVat', 'tbkTinVat');
      ck('aBangLbdt', 'bangLbdt');
      ck('aBangPd', 'bangPd');
      ck('aQua', 'qua');
      ck('aKhan', 'khan');
      ck('aTtl', 'ttl');
      ck('aTt2', 'tt2');
      ck('aDungDhb', 'dungDaiHongBao');
      ck('aAutoGamePrefs', 'autoApplyGamePrefs');
      ck('aSellJunk', 'autoSellJunk');
      ck('aEvXmasCheckin', 'evChristmasCheckIn');
      ck('aEvXmasEscort', 'evChristmasEscort');
      ck('aEvXmasBoss', 'evChristmasBoss');
      ck('aEvXmasTree', 'evChristmasTree');
      ck('aEvXmasTreeHonor', 'evChristmasTreeHonor');
      ck('aEvSeasonal', 'evSeasonalExchange');
      const slotEl = document.getElementById('aCharSlot');
      if (slotEl) ac.characterSlot = Math.max(0, Math.min(2, Number(slotEl.value || 0)));
      if (document.getElementById('aTreoMayBlack')) ac.treoMayToiManHinh = document.getElementById('aTreoMayBlack').checked;
      const stMaxEl = document.getElementById('aStMax');
      if (stMaxEl) ac.stUseMax = Math.max(0, Number(stMaxEl.value || 0));
      const ldMuaEl = document.getElementById('aLienDauMua');
      if (ldMuaEl) ac.lienDauMua = Math.max(0, Math.min(20, Math.floor(Number(ldMuaEl.value || 0))));
      const knbEl = document.getElementById('aKnbMua');
      if (knbEl) ac.knbMua = Math.max(0, Math.min(1000, Number(knbEl.value || 0)));
      const afterEl = document.getElementById('aAfterAction');
      if (afterEl) {
        const av = afterEl.value;
        ac.afterDailyEnabled = av !== 'OFF';
        ac.afterDailyFarm = av === 'FARM';
        ac.thap = av === 'TOWER';
      }
      const mapEl = document.getElementById('aFarmMap');
      if (mapEl) ac.farmMap = mapEl.value;
      if (document.querySelectorAll('.dnlCat').length > 0) {
        ac.doiNguyenLieu = collectCheckedDnlList();
      }
    } else if (activeTab === 'mail') {
      const el = (id) => document.getElementById(id);
      if (el('tEnabled')) tc.enabled = Boolean(el('tEnabled').checked);
      if (el('tAfterDaily')) tc.transferAfterDaily = Boolean(el('tAfterDaily').checked);
      if (el('tMainName')) tc.targetMainCharName = el('tMainName').value.trim();
      if (el('tInterval')) tc.intervalMinutes = Math.max(10, Number(el('tInterval').value || 60));
      if (el('tKeepKnb')) tc.keepKnb = Math.max(0, Number(el('tKeepKnb').value || 0));
      if (el('tThresholdKnb')) tc.sendKnbThreshold = Math.max(0, Number(el('tThresholdKnb').value || 0));
      const catBoxes = document.querySelectorAll('.tCat');
      if (catBoxes.length > 0) {
        tc.categories = Array.from(catBoxes).filter((c) => c.checked).map((c) => c.value);
      }
    } else if (activeTab === 'tower') {
      const tOnly = document.getElementById('aThapOnly');
      const tMode = document.getElementById('aThapMode');
      const tStyle = document.getElementById('aThapStyle');
      const tSpeed = document.getElementById('aThapSpeed');
      const tHet = document.getElementById('aThapHet');
      if (tOnly) ac.thapNeDon = Boolean(tOnly.checked);
      if (tMode) ac.thapAfterMode = ['AUTO', 'NORMAL', 'ORBIT', 'CORNER'].includes(tMode.value) ? tMode.value : 'AUTO';
      if (tStyle) ac.thapNeDonStyle = tStyle.value;
      if (tSpeed) ac.thapOrbitSpeed = tSpeed.value;
      if (tHet) {
        ac.onlyTowerHetAction = tHet.value;
        ac.afterTowerHetAction = tHet.value;
      }
      if (draftSettings) {
        const bOn = document.getElementById('setBossHkOn');
        const bMode = document.getElementById('setBossHkMode');
        const bPrep = document.getElementById('setBossHkPrep');
        const bMax = document.getElementById('setBossHkMaxFight');
        const bBurst = document.getElementById('setBossHkBurstTabs');
        if (bOn) draftSettings.bossHkSchedulerEnabled = Boolean(bOn.checked);
        if (bMode) draftSettings.bossHkMode = bMode.value;
        if (bPrep) draftSettings.bossHkPrepMinutes = Number(bPrep.value || 3);
        if (bMax) draftSettings.bossHkMaxFightMinutes = bMax.value === '' ? 0 : Number(bMax.value);
        if (bBurst) draftSettings.bossHkBurstMaxTabs = Number(bBurst.value || 8);
      }
    } else if (activeTab === 'acc') {
      const fU = document.getElementById('fUser');
      const fP = document.getElementById('fPass');
      const fR = document.getElementById('fRole');
      const fC = document.getElementById('fChar');
      const fPx = document.getElementById('fProxy');
      const fSh = document.getElementById('fShift');
      const fMn = document.getElementById('fMainId');
      const fKp = document.getElementById('fKeepRunning');
      const fSv = document.getElementById('fServer');
      if (fU) draftAcc.username = fU.value.trim();
      if (fP) draftAcc.password = fP.value;
      if (fR) draftAcc.role = fR.value;
      if (fC) draftAcc.charName = fC.value.trim();
      if (fPx) draftAcc.proxyGroupId = fPx.value;
      if (fSh) draftAcc.shiftGroup = Number(fSh.value || 0);
      if (fMn) draftAcc.mainAccountId = fMn.value;
      if (fKp) draftAcc.keepRunningAfterDaily = Boolean(fKp.checked);
      if (fSv) ac.preferredServer = String(fSv.value || '').trim();
    }
  }
  if (activeTab === 'android' && draftSettings) {
    const val = (id) => document.getElementById(id)?.value;
    const chk = (id) => document.getElementById(id)?.checked;
    if (document.getElementById('setUrl')) draftSettings.gameUrl = String(val('setUrl') || '').trim();
    if (document.getElementById('setFps')) draftSettings.fpsHeadlessMs = Number(val('setFps') || 150);
    if (document.getElementById('setStagger')) draftSettings.staggerLoginMs = Number(val('setStagger') || 5000);
    if (document.getElementById('setReload')) draftSettings.softReloadMinutes = Number(val('setReload') || 60);
    if (document.getElementById('setShiftMin')) draftSettings.shiftDurationMinutes = Number(val('setShiftMin') || 90);
    if (document.getElementById('setMaxTabs')) draftSettings.maxConcurrentTabs = Number(val('setMaxTabs') || 4);
    if (document.getElementById('setMaxPerIp')) draftSettings.maxAccountsPerIp = Number(val('setMaxPerIp') || 8);
    if (document.getElementById('setSchedulerMode')) draftSettings.schedulerMode = val('setSchedulerMode');
    if (document.getElementById('setMaxAccMin')) draftSettings.maxMinutesPerAccount = Number(val('setMaxAccMin') || 120);
    if (document.getElementById('setLowRam')) draftSettings.lowRamMode = Boolean(chk('setLowRam'));
    if (document.getElementById('setBlockAssets')) draftSettings.blockHeavyAssets = Boolean(chk('setBlockAssets'));
    if (document.getElementById('setLightCanvas')) draftSettings.disableCanvasRender = Boolean(chk('setLightCanvas'));
    if (document.getElementById('setShiftOn')) draftSettings.shiftRotationEnabled = Boolean(chk('setShiftOn'));
    if (document.getElementById('setShiftEarly')) draftSettings.autoSwitchWhenDailyDone = Boolean(chk('setShiftEarly'));
    if (document.getElementById('setMainYield')) draftSettings.mainYieldSlotWhenDone = Boolean(chk('setMainYield'));
    if (document.getElementById('setSmartScale8to16')) draftSettings.smartScale8to16 = Boolean(chk('setSmartScale8to16'));
  }
}

function renderTabButtons() {
  const r1 = document.getElementById('tabRow1');
  const r2 = document.getElementById('tabRow2');
  const mkBtn = ([id, label]) => `<button class="${id === activeTab ? 'on' : ''}" data-tab="${id}">${label}</button>`;
  if (r1 && !r1.children.length) r1.innerHTML = TABS_ROW1.map(mkBtn).join('');
  if (r2 && !r2.children.length) r2.innerHTML = TABS_ROW2.map(mkBtn).join('');
  [r1, r2].forEach((row) => {
    if (!row) return;
    row.querySelectorAll('button[data-tab]').forEach((btn) => {
      btn.classList.toggle('on', btn.dataset.tab === activeTab);
    });
  });
}

function formatShortVnHm(tsMs) {
  if (!tsMs || tsMs <= 0) return '';
  const d = new Date(Number(tsMs) + 7 * 3600_000);
  const hh = String(d.getUTCHours()).padStart(2, '0');
  const mm = String(d.getUTCMinutes()).padStart(2, '0');
  const dd = `${d.getUTCDate()}/${d.getUTCMonth() + 1}`;
  return `${hh}:${mm} (${dd})`;
}

function buildSmartTgdAlertHtml(acc) {
  const ac = acc.autoConfig || {};
  if (!ac.theGiaoDich) return '';
  const rt = acc.runtime || {};
  const tel = rt.telemetry || {};
  const dp = acc.dailyProgress || {};
  const now = Date.now();
  const tgdUntilMs = Number(tel.tgdUntilMs || dp.tgdUntilMs || 0);
  let stateCode = String(tel.smartTgdState || dp.tgdSmartState || '');
  let noteText = String(tel.smartTgdNote || dp.tgdSmartNote || '');

  if (tgdUntilMs > now + 120_000) {
    stateCode = 'ACTIVE';
    if (!noteText) noteText = `Thẻ GD đang còn hiệu lực tới ${formatShortVnHm(tgdUntilMs)} (chu kỳ 12h→12h, miễn phí tái sử dụng trước 12:00).`;
  } else if (!stateCode || stateCode === 'DISABLED') {
    const vnNow = new Date(now + 7 * 3600_000);
    if (vnNow.getUTCHours() < 12) {
      stateCode = 'WAIT_NOON';
      noteText = 'Chưa tới 12:00 trưa — đang giữ không mua Thẻ GD / chưa đổi KNB ngày để dồn sang 12:00 dùng chung 2 ngày (tiết kiệm 200 KNB khóa).';
    }
  }

  if (!stateCode || stateCode === 'DISABLED') return '';
  const boxStyles = {
    WAIT_NOON: { bg: '#fffbeb', bd: '#e3c168', fg: '#8c5a00', title: '⏳ Thẻ GD Thông Minh: Chờ mốc 12:00 (Tạm hoãn mua/đổi KNB)' },
    HOLD_NEXT_CYCLE: { bg: '#eef6ff', bd: '#8cb6e0', fg: '#0b5cad', title: '🛡️ Thẻ GD Thông Minh: Đã giữ KNB sau 12:00 sang lượt mới (Tiết kiệm 200 KNB khóa)' },
    WAIT_KNBK: { bg: '#fff2f2', bd: '#e0a09a', fg: '#9b1c1c', title: '⚠️ Thẻ GD Thông Minh: Thiếu 200 KNB khóa (Tạm hoãn đổi KNB)' },
    BUY_NOW: { bg: '#fff9e6', bd: '#d4b145', fg: '#7c5800', title: '🛒 Thẻ GD Thông Minh: Chuẩn bị mua Thẻ GD chu kỳ 12h mới' },
    ACTIVE: { bg: '#edf9f0', bd: '#9dd8ad', fg: '#0a7a26', title: '✅ Thẻ GD Thông Minh: Đang hiệu lực' }
  };
  const sty = boxStyles[stateCode] || boxStyles.ACTIVE;
  return `
    <div style="margin-top:8px;padding:6px 9px;border:1px solid ${sty.bd};background:${sty.bg};color:${sty.fg};border-radius:3px;">
      <div style="font-weight:700;margin-bottom:2px;">${sty.title}</div>
      <div style="font-size:11px;line-height:1.45;">${esc(noteText)}</div>
    </div>
  `;
}

function renderBasicTab(body, acc) {
  if (!acc) {
    body.innerHTML = `<div class="note" style="padding:14px;">Chưa có tài khoản nào. Hãy bấm <b>＋ Thêm</b> hoặc <b>📋 Nhập nhiều</b> để bắt đầu.</div>`;
    return;
  }
  const rt = acc.runtime || {};
  const tel = rt.telemetry || {};
  const px = (state.proxyGroups || []).find((g) => g.id === (acc.proxyGroupId || 'direct'));
  const st = statusMeta(rt.status, rt);
  const dnlArr = Array.isArray(draftAcc?.autoConfig?.doiNguyenLieu) ? draftAcc.autoConfig.doiNguyenLieu : [];
  const dhbOn = dnlArr.some((x) => normDnl(x).includes('dai hong bao'));

  body.innerHTML = `
    <fieldset><legend>Đang chọn: ${esc(acc.charName || acc.username)} (${esc(acc.username)})</legend>
      <div class="grid-3">
        <div>Nhân vật: <b>${esc(acc.charName || 'Chưa quét')}</b>${tel.level ? ` (Cấp ${tel.level})` : ''}</div>
        <div>Vai trò: <b>${esc(acc.role)}</b></div>
        <div>Nhóm mạng: <b>${esc(px?.name || 'IP Gốc')}</b>${rt.slotIndex ? ` (:slot${rt.slotIndex})` : ''}</div>
        <div>Kim Nguyên Bảo: <b>${fmtNum(rt.knb)}</b></div>
        <div>Ngân lượng: <b>${rt.gold ? `${fmtNum(rt.gold)} vạn` : '0'}</b></div>
        <div>Trạng thái: <b class="${st.cls}">${esc(st.label)}</b></div>
      </div>
      <div class="form-row" style="margin-top:8px;">
        <label class="ck" style="margin-right:12px;"><input type="checkbox" id="bKeepRunning" ${draftAcc?.keepRunningAfterDaily ? 'checked' : ''} /> 📌 Giữ chạy tiếp sau khi xong hết hoạt động ngày (không tự out nhường slot)</label>
      </div>
      <div class="form-row" style="margin-top:6px;">
        ${acc.role === 'MAIN' ? `<button type="button" class="sm primary" data-basic-act="scan-name">🔍 Quét nhanh tên NV Chính</button>` : ''}
        <button type="button" class="sm" data-basic-act="claim-mains">📬 Nick Chính Nhận Hết Thư</button>
        <button type="button" class="sm" data-basic-act="apply-preset-clones">⚙ Lưu Auto &amp; Thư vào toàn bộ Clone</button>
        <button type="button" class="sm danger" data-basic-act="del-acc">✕ Xóa tài khoản này</button>
      </div>
    </fieldset>
    <fieldset><legend>Tình trạng hoạt động hôm nay</legend>
      <div class="grid-3">
        <div>Phó Bản: <b>${esc(tel.pbSummary || (tel.pbDone ? 'Xong' : 'Chưa quét'))}</b></div>
        <div>Dã Tẩu: <b>${esc(tel.daTauQuest || 'Chưa quét')}</b></div>
        <div>Thiên Bảo Khố: <b>${esc(tel.tbkSummary || (acc.autoConfig?.tbk ? 'Chờ' : 'Tắt'))}</b></div>
        <div>Đại Hồng Bao: <b>${esc(tel.daiHongBao || (dhbOn ? 'Chờ' : 'Tắt'))}${Number(tel.dhbInBag || 0) > 0 ? ` (túi: ${tel.dhbInBag})` : ''}</b></div>
        <div>Mua KNB ngày: <b>${esc(tel.knbSummary || '0/0')}</b></div>
        <div>Tự mua Thẻ GD Thông Minh: <b class="${draftAcc?.autoConfig?.theGiaoDich ? 'st-g' : ''}">${draftAcc?.autoConfig?.theGiaoDich ? 'Đang bật (chu kỳ 12h→12h · đồng bộ game)' : 'Đang tắt'}</b></div>
        <div>Liên Đấu: <b>${esc(tel.lienDauSummary || (acc.autoConfig?.lienDau ? 'Chờ' : 'Tắt'))}</b></div>
        <div>Sát Thủ: <b>${esc(tel.stSummary || (acc.autoConfig?.st ? 'Chờ' : 'Tắt'))}</b></div>
        <div>Leo Tháp: <b>${acc.dailyProgress?.towerFloorToday || 0}/1000 tầng</b></div>
      </div>
      ${buildSmartTgdAlertHtml(acc)}
    </fieldset>
  `;
}

function renderAutoTab(body, acc) {
  if (!acc || !draftAcc) {
    body.innerHTML = `<div class="note" style="padding:14px;">Chọn hoặc thêm tài khoản để cấu hình Auto.</div>`;
    return;
  }
  const ac = draftAcc.autoConfig || {};
  const dnlArr = Array.isArray(ac.doiNguyenLieu) ? ac.doiNguyenLieu : [];
  const dnlKeys = new Set(dnlArr.map((x) => {
    const k = normDnl(x);
    return k === 'tieu hong bao' ? 'hong bao' : k;
  }).filter((k) => k && k !== '*' && k !== '__all_others__'));
  const liveRecipes = Array.isArray(acc.runtime?.telemetry?.eventRecipes) ? acc.runtime.telemetry.eventRecipes : [];
  const evOptions = [...EVENT_EXCHANGE_OPTIONS];
  const evSeenOpt = new Set(evOptions.map((o) => normDnl(o.label)));
  for (const lr of liveRecipes) {
    const lbl = String(lr?.label || lr?.key || '').trim();
    const fk = normDnl(lbl);
    if (!lbl || !fk || evSeenOpt.has(fk)) continue;
    evSeenOpt.add(fk);
    evOptions.push({ label: lbl, title: `Mục sự kiện (${lr.cur || 0}/${lr.max || '?'})` });
  }
  const evCheckboxesHtml = evOptions.map((opt) => {
    const k = normDnl(opt.label);
    const liveInfo = liveRecipes.find((lr) => normDnl(lr.label) === k);
    const quotaTag = liveInfo ? ` <span style="color:#666">(${liveInfo.cur}/${liveInfo.max})</span>` : '';
    return `<label class="ck" title="${esc(opt.title)}"><input type="checkbox" class="dnlCat" value="${esc(opt.label)}" ${dnlKeys.has(k) ? 'checked' : ''} /> ${esc(opt.label)}${quotaTag}</label>`;
  }).join('');
  const afterActionVal = !ac.afterDailyEnabled ? 'OFF' : (ac.thap && !ac.afterDailyFarm ? 'TOWER' : 'FARM');

  body.innerHTML = `
    <div class="grid-2">
      <fieldset><legend>Hoạt động ngày · ${esc(acc.charName || acc.username)}</legend>
        <label class="ck"><input type="checkbox" id="aOn" ${ac.on ? 'checked' : ''} /> Bật AutoPilot cho tài khoản này</label>
        <label class="ck" style="color:#0b5cad;font-weight:600;" title="Chu kỳ 12h hôm trước → 12h hôm sau (tiết kiệm 200 KNB khóa mỗi 2 ngày, đồng bộ 2 chiều với game)"><input type="checkbox" id="aGd" ${ac.theGiaoDich ? 'checked' : ''} /> 🧠 Tự mua Thẻ Giao Dịch Thông Minh (12h→12h · đồng bộ game)</label>
        <label class="ck"><input type="checkbox" id="aDt" ${ac.dt ? 'checked' : ''} /> Dã Tẩu</label>
        <label class="ck"><input type="checkbox" id="aLdtMua" ${ac.ldtMua ? 'checked' : ''} /> Tự mua Lệnh bài Dã Tẩu (KNB khóa)</label>
        <label class="ck"><input type="checkbox" id="aPd" ${ac.pd ? 'checked' : ''} /> Tự mở bình Phúc Duyên &amp; Rương lấy LB</label>
        <div class="form-row">
          <label class="ck" style="margin:0"><input type="checkbox" id="aSt" ${ac.st ? 'checked' : ''} /> Boss Sát Thủ</label>
          <span class="note" style="margin:0 0 0 8px;">Tối đa LB/ngày:</span>
          <input type="number" id="aStMax" min="0" value="${ac.stUseMax || 0}" style="width:62px" title="0 = không giới hạn" />
        </div>
        <label class="ck"><input type="checkbox" id="aPb" ${ac.pb ? 'checked' : ''} /> Phó Bản hằng ngày</label>
        <label class="ck"><input type="checkbox" id="aWb" ${ac.wb ? 'checked' : ''} /> 🐉 Boss Tuần (đạt S/hết lượt nhận rương)</label>
        <label class="ck"><input type="checkbox" id="aTbk" ${ac.tbk ? 'checked' : ''} /> Thủ Bảo Khố</label>
        <div class="form-row">
          <label class="ck" style="margin:0"><input type="checkbox" id="aLienDau" ${ac.lienDau ? 'checked' : ''} /> 🏆 Liên Đấu</label>
          <span class="note" style="margin:0 0 0 8px;">Mua thêm lượt:</span>
          <input type="number" id="aLienDauMua" min="0" max="20" value="${ac.lienDauMua || 0}" style="width:58px" />
        </div>
        <div style="border-top:1px dashed #ddd;margin-top:6px;padding-top:5px;">
          <div style="font-weight:600;margin-bottom:2px;">Cửa hàng Bang Hội:</div>
          <label class="ck"><input type="checkbox" id="aTbkTinVat" ${ac.tbkTinVat ? 'checked' : ''} /> 🏛️ Bang: Tín vật Thiên Bảo Khố</label>
          <label class="ck"><input type="checkbox" id="aBangLbdt" ${ac.bangLbdt ? 'checked' : ''} /> 🏛️ Bang: Lệnh bài Dã Tẩu</label>
          <label class="ck"><input type="checkbox" id="aBangPd" ${ac.bangPd ? 'checked' : ''} /> 🏛️ Bang: Gói 10 Phúc Duyên</label>
        </div>
      </fieldset>

      <fieldset><legend>Bùa, Sự kiện, Mua KNB &amp; Chế độ chạy ngầm</legend>
        <label class="ck"><input type="checkbox" id="aQua" ${ac.qua ? 'checked' : ''} /> Nhận quà Điểm danh / Cấp</label>
        <label class="ck"><input type="checkbox" id="aKhan" ${ac.khan ? 'checked' : ''} /> Khấn tượng / Phúc lợi ngày</label>
        <label class="ck"><input type="checkbox" id="aTtl" ${ac.ttl ? 'checked' : ''} /> Dùng Tiên Thảo Lộ (trong túi)</label>
        <label class="ck"><input type="checkbox" id="aTt2" ${ac.tt2 ? 'checked' : ''} /> Dùng Tiên Thảo Lộ Đặc Biệt</label>
        <div class="form-row"><span class="lbl">Mua KNB mỗi ngày:</span><input type="number" id="aKnbMua" min="0" max="1000" value="${ac.knbMua || 0}" style="width:85px" /></div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <div style="font-weight:600;margin-bottom:3px;">🎄 Sự kiện Giáng Sinh 2026 (11 ngày) &amp; ĐSTK:</div>
          <div class="form-row"><span class="lbl">Ô nhân vật (0–2):</span>
            <select id="aCharSlot" style="width:90px">
              <option value="0" ${(ac.characterSlot || 0) === 0 ? 'selected' : ''}>Ô 1 (Slot 0)</option>
              <option value="1" ${ac.characterSlot === 1 ? 'selected' : ''}>Ô 2 (Slot 1)</option>
              <option value="2" ${ac.characterSlot === 2 ? 'selected' : ''}>Ô 3 (Slot 2)</option>
            </select>
          </div>
          <label class="ck"><input type="checkbox" id="aEvXmasCheckin" ${ac.evChristmasCheckIn !== false ? 'checked' : ''} /> 🎄 Điểm danh &amp; mốc 3/7/11 ngày</label>
          <label class="ck"><input type="checkbox" id="aEvXmasEscort" ${ac.evChristmasEscort !== false ? 'checked' : ''} /> 🛷 Hộ tống nhận Chuông (3/ngày, tối đa 33)</label>
          <label class="ck"><input type="checkbox" id="aEvXmasBoss" ${ac.evChristmasBoss !== false ? 'checked' : ''} /> ⛄ Boss Tuyết Ma (12h &amp; 20h VN)</label>
          <label class="ck"><input type="checkbox" id="aEvXmasTree" ${ac.evChristmasTree !== false ? 'checked' : ''} /> 🎁 Nhận quà mốc Cây Thông</label>
          <label class="ck"><input type="checkbox" id="aEvXmasTreeHonor" ${ac.evChristmasTreeHonor !== false ? 'checked' : ''} /> 🏅 Nhận Tâm Nghĩa Hiệp (Vinh Dự + tự nhận Thư)</label>
          <label class="ck"><input type="checkbox" id="aEvSeasonal" ${ac.evSeasonalExchange ? 'checked' : ''} /> 🔔 Đổi quà Chuông Vàng ngày</label>
        </div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <div style="font-weight:600;margin-bottom:3px;">Đổi nguyên liệu thừa (Sự kiện — tích chọn các món muốn đổi):</div>
          <div class="grid-2" style="gap:2px 10px;">
            ${evCheckboxesHtml}
          </div>
          <div class="note" id="aDnlOrderHint"></div>
        </div>
        <label class="ck"><input type="checkbox" id="aDungDhb" ${ac.dungDaiHongBao !== false ? 'checked' : ''} /> 🧧 Tự động mở sạch Đại Hồng Bao trong rương lấy KNB</label>
        <label class="ck"><input type="checkbox" id="aTreoMayBlack" ${ac.treoMayToiManHinh !== false ? 'checked' : ''} /> 🌑 Treo máy tối màn hình + giảm lowFx khi chạy ẩn</label>
        <label class="ck"><input type="checkbox" id="aAutoGamePrefs" ${ac.autoApplyGamePrefs !== false ? 'checked' : ''} /> ⚙️ Tự áp dụng thiết lập nhẹ chuẩn (ẩn skill, đồng đội, lowFx)</label>
        <label class="ck"><input type="checkbox" id="aSellJunk" ${ac.autoSellJunk !== false ? 'checked' : ''} /> 🗑️ Tự động bán đồ rác (nút game mỗi 10p)</label>
        <div class="form-row"><span class="lbl">Sau xong HĐ ngày:</span>
          <select id="aAfterAction">
            <option value="FARM" ${afterActionVal === 'FARM' ? 'selected' : ''}>Luyện công (chọn map)</option>
            <option value="TOWER" ${afterActionVal === 'TOWER' ? 'selected' : ''}>🗼 Leo Tháp 1000 tầng</option>
            <option value="OFF" ${afterActionVal === 'OFF' ? 'selected' : ''}>Tắt (dừng / nhường slot)</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Map Luyện công:</span>
          <select id="aFarmMap">
            <option value="Mạc Bắc Thảo Nguyên" ${ac.farmMap === 'Mạc Bắc Thảo Nguyên' ? 'selected' : ''}>Mạc Bắc Thảo Nguyên</option>
            <option value="Vi sơn đảo" ${ac.farmMap === 'Vi sơn đảo' ? 'selected' : ''}>Vi sơn đảo</option>
          </select>
        </div>
      </fieldset>
    </div>
  `;

  const updateDnlHint = () => {
    const order = collectCheckedDnlList();
    const hEl = document.getElementById('aDnlOrderHint');
    if (hEl) hEl.textContent = order.length ? `Đã chọn đổi (${order.length} món): ${order.join(' · ')}` : 'Đang tắt đổi nguyên liệu thừa';
  };
  document.querySelectorAll('.dnlCat').forEach((el) => el.addEventListener('change', updateDnlHint));
  updateDnlHint();
}

function renderMailTab(body, acc) {
  if (!acc || !draftAcc) {
    body.innerHTML = `<div class="note" style="padding:14px;">Chọn hoặc thêm tài khoản để cấu hình dồn Thư.</div>`;
    return;
  }
  const tc = draftAcc.transferConfig || {};
  const cats = new Set(Array.isArray(tc.categories) && tc.categories.length > 0 ? tc.categories : ['dophotim']);
  body.innerHTML = `
    <fieldset><legend>${acc.role === 'MAIN' ? 'Nhận &amp; Chuyển tiếp Thư · ' : 'Cấu hình dồn Thư về Nick Chính · '}${esc(acc.charName || acc.username)}</legend>
      <div class="grid-2">
        <div>
          <label class="ck"><input type="checkbox" id="tEnabled" ${tc.enabled ? 'checked' : ''} /> ${acc.role === 'MAIN' ? 'Tự động thu Thư &amp; gửi tiếp KNB/đồ đi' : 'Tự dồn KNB &amp; vật phẩm qua Thư về Main'}</label>
          <label class="ck"><input type="checkbox" id="tAfterDaily" ${tc.transferAfterDaily !== false ? 'checked' : ''} /> Dồn ngay khi xong HĐ ngày (trước khi Đổi ca / Out)</label>
          <div class="form-row"><span class="lbl">Tên NV nhận thư:</span><input type="text" id="tMainName" value="${esc(tc.targetMainCharName || '')}" placeholder="${acc.role === 'MAIN' ? 'Trống = chỉ nhận thư từ Clone' : 'Trống = tự lấy Nick Chính'}" style="width:170px" /></div>
          <div class="form-row"><span class="lbl">Chu kỳ kiểm tra (phút):</span><input type="number" id="tInterval" min="10" value="${tc.intervalMinutes || 60}" style="width:85px" /></div>
          <div class="form-row"><span class="lbl">KNB giữ lại:</span><input type="number" id="tKeepKnb" min="0" value="${tc.keepKnb ?? 0}" style="width:85px" /> <span class="note" style="margin:0">Ngưỡng gửi:</span> <input type="number" id="tThresholdKnb" min="0" value="${tc.sendKnbThreshold ?? 1000}" style="width:85px" /></div>
          <div class="form-row" style="margin-top:8px;">
            <button type="button" class="sm" data-mail-act="claim-all">📬 Nick Chính Nhận Hết Thư Ngay</button>
          </div>
        </div>
        <div>
          <div style="font-weight:600;margin-bottom:4px;">Vật phẩm gửi kèm Thư (mặc định: chỉ Đồ phổ + KNB không khóa):</div>
          <div class="grid-2" style="gap:2px 10px;">
            <label class="ck"><input type="checkbox" class="tCat" value="dophotim" ${cats.has('dophotim') ? 'checked' : ''} /> <b>Đồ phổ các loại</b></label>
            <label class="ck"><input type="checkbox" class="tCat" value="vlmt" ${cats.has('vlmt') ? 'checked' : ''} /> Võ Lâm Mật Tịch</label>
            <label class="ck"><input type="checkbox" class="tCat" value="ttk" ${cats.has('ttk') ? 'checked' : ''} /> Tẩy Tủy Kinh</label>
            <label class="ck"><input type="checkbox" class="tCat" value="rngua" ${cats.has('rngua') ? 'checked' : ''} /> Rương Ngựa</label>
            <label class="ck"><input type="checkbox" class="tCat" value="hkmp" ${cats.has('hkmp') ? 'checked' : ''} /> Phôi / Đồ HKMP</label>
            <label class="ck"><input type="checkbox" class="tCat" value="hk" ${cats.has('hk') ? 'checked' : ''} /> Đồ Hoàng Kim</label>
            <label class="ck"><input type="checkbox" class="tCat" value="bk" ${cats.has('bk') ? 'checked' : ''} /> Đồ Bạch Kim</label>
            <label class="ck"><input type="checkbox" class="tCat" value="htbt" ${cats.has('htbt') ? 'checked' : ''} /> Huyền Tinh / Bảo Thạch</label>
          </div>
          <div class="note">Mặc định chỉ gửi KNB không khóa &amp; Đồ phổ qua Hòm Thư nội bộ (an toàn 0% bị cướp).</div>
        </div>
      </div>
    </fieldset>
  `;
}

function renderTowerTab(body, acc) {
  if (!draftSettings) resetDraftSettings();
  const ac = draftAcc?.autoConfig || {};
  const s = draftSettings || state.settings || {};
  const onlyOn = Boolean(ac.thapNeDon);
  const rawMode = String(ac.thapAfterMode || 'AUTO').toUpperCase().trim();
  const modeVal = ['AUTO', 'NORMAL', 'ORBIT', 'CORNER'].includes(rawMode) ? rawMode : 'AUTO';
  const styleVal = ac.thapNeDonStyle || 'AUTO';
  const speedVal = ac.thapOrbitSpeed || 'FAST';
  const sectMeta = acc ? formatVnSectBadge(acc, acc.runtime || {}) : { badge: '', sectName: '', mainSkill: '', style: '' };
  const recModeText = sectMeta.style === 'ranged'
    ? '🌀 Né quái (phái/chiêu đánh xa)'
    : (sectMeta.style === 'melee' ? '⚔️ Đánh bình thường (phái/chiêu đánh gần)' : '🤖 Tự động theo chiêu/phái khi vào game');
  const sectInfoText = sectMeta.sectName
    ? `${sectMeta.sectName}${sectMeta.mainSkill ? ` · ${sectMeta.mainSkill}` : ''}${sectMeta.badge ? ` (${sectMeta.badge})` : ''}`
    : (sectMeta.badge || 'Chưa quét phái');

  body.innerHTML = `
    <div class="grid-2">
      <fieldset><legend>Leo Tháp 1000 tầng · ${esc(acc ? (acc.charName || acc.username) : 'Chưa chọn')}</legend>
        <label class="ck"><input type="checkbox" id="aThapOnly" ${onlyOn ? 'checked' : ''} /> 🗼 Chỉ Leo Tháp (bỏ qua mọi hoạt động ngày khác)</label>
        <div class="note" style="margin:2px 0 6px;color:#0b5cad;">💡 <b>${esc(sectInfoText)}</b> → Khuyên dùng: <b>${recModeText}</b></div>
        <div class="form-row"><span class="lbl">Kiểu đánh Leo Tháp:</span>
          <select id="aThapMode">
            <option value="AUTO" ${modeVal === 'AUTO' ? 'selected' : ''}>🤖 Tự chọn theo phái (Khuyên dùng${sectMeta.style === 'ranged' ? ': Né quái' : (sectMeta.style === 'melee' ? ': Đánh thường' : '')})</option>
            <option value="NORMAL" ${modeVal === 'NORMAL' ? 'selected' : ''}>⚔️ Đánh bình thường${sectMeta.style === 'melee' ? ' (Khuyên dùng)' : ''}</option>
            <option value="ORBIT" ${modeVal === 'ORBIT' ? 'selected' : ''}>🌀 Né quái (Chạy vòng tròn)${sectMeta.style === 'ranged' ? ' (Khuyên dùng)' : ''}</option>
            <option value="CORNER" ${modeVal === 'CORNER' ? 'selected' : ''}>📐 Ôm góc (Chạy sát góc đánh ra)</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Tầm đánh né vòng:</span>
          <select id="aThapStyle">
            <option value="AUTO" ${styleVal === 'AUTO' ? 'selected' : ''}>Tự nhận diện theo chiêu / phái</option>
            <option value="RANGED" ${styleVal === 'RANGED' ? 'selected' : ''}>Đánh xa (vòng rộng)</option>
            <option value="MELEE" ${styleVal === 'MELEE' ? 'selected' : ''}>Đánh gần (vòng sát)</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Tốc độ di chuyển né:</span>
          <select id="aThapSpeed">
            <option value="NORMAL" ${speedVal === 'NORMAL' ? 'selected' : ''}>Vừa</option>
            <option value="FAST" ${speedVal === 'FAST' ? 'selected' : ''}>⚡ Nhanh (Khuyên dùng)</option>
            <option value="TURBO" ${speedVal === 'TURBO' ? 'selected' : ''}>🚀 Siêu nhanh</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Hết 1000 tầng Tháp:</span>
          <select id="aThapHet">
            <option value="FARM" ${ac.onlyTowerHetAction !== 'SAT_THU' ? 'selected' : ''}>Luyện công - Chọn map</option>
            <option value="SAT_THU" ${ac.onlyTowerHetAction === 'SAT_THU' ? 'selected' : ''}>Đánh Boss ST → Luyện công</option>
          </select>
        </div>
        <div class="note" id="aTowerHint"></div>
      </fieldset>

      <fieldset><legend>Boss Hoàng Kim toàn cục (12:00 · 15:30 · 19:30 · 22:00)</legend>
        <label class="ck"><input type="checkbox" id="setBossHkOn" ${s.bossHkSchedulerEnabled !== false ? 'checked' : ''} /> Tự động ưu tiên Boss Hoàng Kim (chuyển Luyện công tổ đội)</label>
        <div class="form-row"><span class="lbl">Chiến thuật Boss:</span>
          <select id="setBossHkMode">
            <option value="AUTO" ${s.bossHkMode === 'AUTO' || !s.bossHkMode ? 'selected' : ''}>Tự động (1 IP: Tiếp sức / Đa IP: Bung full)</option>
            <option value="RELAY_WAVE" ${s.bossHkMode === 'RELAY_WAVE' ? 'selected' : ''}>Phương án A: Tiếp sức 2 đợt (1 IP)</option>
            <option value="ALL_GROUPS_BURST" ${s.bossHkMode === 'ALL_GROUPS_BURST' ? 'selected' : ''}>Phương án B: Bung song song mọi nhóm IP</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Vào chờ trước (phút):</span><input type="number" id="setBossHkPrep" min="1" max="10" value="${s.bossHkPrepMinutes ?? 3}" style="width:62px" />
          <span class="note" style="margin:0 0 0 6px;">Giới hạn đánh (0=chờ chết):</span><input type="number" id="setBossHkMaxFight" min="0" max="30" value="${s.bossHkMaxFightMinutes ?? 0}" style="width:62px" />
        </div>
        <div class="form-row"><span class="lbl">Số tab tối đa đa Proxy:</span><input type="number" id="setBossHkBurstTabs" min="2" max="16" value="${s.bossHkBurstMaxTabs ?? 8}" style="width:62px" /></div>
      </fieldset>
    </div>
  `;

  const syncHint = () => {
    const m = document.getElementById('aThapMode')?.value || 'AUTO';
    const sp = document.getElementById('aThapSpeed')?.value || 'FAST';
    const styleEl = document.getElementById('aThapStyle');
    const speedEl = document.getElementById('aThapSpeed');
    const usesMove = (m === 'ORBIT' || m === 'CORNER' || m === 'AUTO');
    if (styleEl) styleEl.disabled = !usesMove;
    if (speedEl) speedEl.disabled = !usesMove;
    const h = document.getElementById('aTowerHint');
    if (h) {
      if (m === 'AUTO') h.textContent = `Đang chọn Tự động theo phái (${recModeText}).`;
      else if (m === 'CORNER') h.textContent = `Đang chọn Ôm góc an toàn (tốc độ ${sp}) — đứng góc tránh bị quái quây và luôn bật Auto.`;
      else if (m === 'ORBIT') h.textContent = `Đang chọn Né quái (tốc độ ${sp}) — chạy vòng tròn tránh góc/cạnh và luôn bật Auto.`;
      else h.textContent = 'Đang chọn Đánh bình thường trong Tháp (tối đa tiết kiệm CPU/RAM).';
    }
  };
  document.getElementById('aThapOnly')?.addEventListener('change', syncHint);
  document.getElementById('aThapMode')?.addEventListener('change', syncHint);
  document.getElementById('aThapSpeed')?.addEventListener('change', syncHint);
  syncHint();
}

function renderAccIpTab(body, acc) {
  const proxies = state.proxyGroups || [];
  const mains = (state.accounts || []).filter((a) => a.role === 'MAIN');
  const d = draftAcc || {};
  const proxyOpts = proxies.map((g) => `<option value="${esc(g.id)}" ${(d.proxyGroupId || 'direct') === g.id ? 'selected' : ''}>${esc(g.name)}</option>`).join('');
  const mainOpts = [`<option value="">-- Tự động lấy Nick Chính --</option>`]
    .concat(mains.map((m) => `<option value="${esc(m.id)}" ${d.mainAccountId === m.id ? 'selected' : ''}>${esc(m.charName || m.username)}</option>`)).join('');
  const shifts = state.shifts || [];

  body.innerHTML = `
    <div class="grid-2">
      <fieldset><legend>Thông tin Tài khoản · ${esc(acc ? (acc.charName || acc.username) : 'Chưa chọn')}</legend>
        ${acc ? `
          <div class="grid-2" style="gap:4px 10px;">
            <div class="form-row"><span class="lbl" style="min-width:85px">Tài khoản:</span><input type="text" id="fUser" value="${esc(d.username || '')}" style="flex:1" /></div>
            <div class="form-row"><span class="lbl" style="min-width:85px">Mật khẩu:</span><input type="password" id="fPass" value="${esc(d.password || '••••••')}" style="flex:1" /></div>
            <div class="form-row"><span class="lbl" style="min-width:85px">Tên NV:</span><input type="text" id="fChar" value="${esc(d.charName || '')}" style="flex:1" /></div>
            <div class="form-row"><span class="lbl" style="min-width:85px">Vai trò:</span><select id="fRole" style="flex:1"><option value="CLONE" ${d.role !== 'MAIN' ? 'selected' : ''}>CLONE</option><option value="MAIN" ${d.role === 'MAIN' ? 'selected' : ''}>MAIN</option></select></div>
            <div class="form-row"><span class="lbl" style="min-width:85px">Nhóm IP:</span><select id="fProxy" style="flex:1">${proxyOpts}</select></div>
            <div class="form-row"><span class="lbl" style="min-width:85px">Ca cố định:</span><input type="number" id="fShift" min="0" value="${d.shiftGroup || 0}" style="flex:1" /></div>
          </div>
          <div class="form-row"><span class="lbl" style="min-width:85px">Nick Chính:</span><select id="fMainId" style="flex:1">${mainOpts}</select></div>
          <div class="form-row"><span class="lbl" style="min-width:85px">Máy chủ:</span>
            <select id="fServer" style="flex:1">
              <option value="" ${!d.autoConfig?.preferredServer ? 'selected' : ''}>Tự động (theo game)</option>
              <option value="Bạch Kim" ${d.autoConfig?.preferredServer === 'Bạch Kim' ? 'selected' : ''}>Bạch Kim</option>
              <option value="Đồ Xanh" ${d.autoConfig?.preferredServer === 'Đồ Xanh' ? 'selected' : ''}>Đồ Xanh</option>
            </select>
          </div>
          <label class="ck"><input type="checkbox" id="fKeepRunning" ${d.keepRunningAfterDaily ? 'checked' : ''} /> 📌 Giữ chạy sau khi hết hoạt động ngày (không tự out)</label>
          <div class="form-row" style="margin-top:6px;">
            <button type="button" class="sm" data-acc-act="move-up">▲ Đẩy lên</button>
            <button type="button" class="sm" data-acc-act="move-down">▼ Đẩy xuống</button>
            <button type="button" class="sm" data-acc-act="new-acc">＋ Tạo TK mới</button>
            <button type="button" class="sm danger" data-acc-act="del-acc">✕ Xóa TK này</button>
          </div>
        ` : `<div class="note">Chưa chọn tài khoản.</div>`}
      </fieldset>

      <fieldset><legend>Nhóm IP / Proxy &amp; Sắp xếp danh sách (≤ ${state.settings?.maxAccountsPerIp || 8} acc / IP)</legend>
        <div class="form-row" style="margin-bottom:6px;">
          <label class="ck" style="margin:0 10px 0 0;"><input type="checkbox" id="chkPinRunningTop" ${pinRunningTop ? 'checked' : ''} /> 📌 Ghim đang chạy lên đầu</label>
          <select id="selQuickSort">
            <option value="">↕ Sắp xếp nhanh...</option>
            <option value="role_keep">Main → 📌 Giữ chạy → Clone</option>
            <option value="username">Tên tài khoản (A → Z)</option>
            <option value="proxy">Theo Nhóm IP / Proxy</option>
          </select>
        </div>
        <div class="ip-list" id="accIpShiftList">
          ${shifts.map((sh) => `
            <div class="ip-row ${sh.onlineCount >= sh.cap ? 'full' : ''}">
              <div>
                <b>${esc(sh.groupName)}</b> ${sh.proxyUrl ? `<span class="note">(${esc(sh.proxyUrl)})</span>` : ''}
                <div class="note" style="margin:0;">Online: <b>${sh.onlineCount}/${sh.cap}</b> · Gán: ${sh.totalAccounts} acc</div>
              </div>
              ${sh.needsRotation && sh.totalShifts > 1 ? `<button type="button" class="sm" data-rotate="${esc(sh.groupId)}">🔄 Đổi ca (${sh.currentShiftIdx + 1}/${sh.totalShifts})</button>` : ''}
            </div>
          `).join('')}
        </div>
        <div class="form-row" style="margin-top:7px;">
          <button type="button" class="sm" data-acc-act="open-proxy">🌐 Mở Quản lý Proxy HTTP/SOCKS5</button>
        </div>
      </fieldset>
    </div>
  `;
}

function renderSummaryTab(body) {
  if (activeAuditResize) return;
  const accounts = state.accounts || [];
  const mains = accounts.filter((a) => a.role === 'MAIN');
  const playingCount = accounts.filter((a) => ['RUNNING', 'TRANSFERRING'].includes(a.runtime?.status)).length;
  const loginQueueCount = accounts.filter((a) => ['STARTING', 'LOGGING_IN'].includes(a.runtime?.status)).length;
  const totalHeap = accounts.reduce((s, a) => s + (Number(a.runtime?.heapMb) || 0), 0);
  const totalKnbSent = accounts.reduce((s, a) => s + (Number(a.stats?.totalKnbSent) || 0), 0);
  const totalItemsSent = accounts.reduce((s, a) => s + (Number(a.stats?.totalItemsSent) || 0), 0);
  const sys = state.system || {};
  const qSum = state.queueSummary || {};
  const bossInfo = qSum.bossHk || {};
  const knbToday = Number(qSum.knbSentToday || 0);
  const itemsToday = Number(qSum.itemsSentToday || 0);
  const bossHourly = Number(bossInfo.totalKillsToday || 0);
  const bossLbst = Number(bossInfo.lbstKillsToday || 0);
  const bossTotal = Number(bossInfo.bossHkTotalKillsToday ?? (bossHourly + bossLbst));
  const misses = Array.isArray(bossInfo.missesToday) ? bossInfo.missesToday : [];

  const scrollIds = ['missBossWrap', 'dailyQueueWrap', 'bossQueueWrap', 'auditTableWrap', 'rareLootWrap'];
  const savedScrolls = new Map();
  const bodyScrollTop = body.scrollTop;
  const bodyScrollLeft = body.scrollLeft;
  for (const sid of scrollIds) {
    const el = document.getElementById(sid);
    if (el) savedScrolls.set(sid, { top: el.scrollTop, left: el.scrollLeft });
  }

  const missHtml = misses.length > 0
    ? `<div id="missBossWrap" style="max-height:95px;overflow:auto;border:1px solid #e2c5c5;background:#fff8f8;padding:4px 7px;margin-top:6px;">
        <div style="font-weight:700;color:#9b1c1c;margin-bottom:3px;">⚠️ Cảnh báo tài khoản lỡ Boss HK hôm nay (${misses.length} lượt):</div>
        ${misses.map((m) => `<div style="font-size:11px;line-height:1.45;">• <b>${esc(m.charName || m.username)}</b> [${esc(m.slotLabel)}]: <span style="color:#b42318">${esc(m.reason)}</span></div>`).join('')}
      </div>`
    : `<div class="note" style="margin-top:6px;color:#15803d;">✅ Hôm nay chưa có tài khoản nào bị lỡ khung giờ Boss HK.</div>`;

  const qp = state.queuePreview || {};
  const dailyQ = Array.isArray(qp.dailyQueue) ? qp.dailyQueue : [];
  const bossQ = Array.isArray(qp.bossQueue) ? qp.bossQueue : [];
  const groupTagLabel = (item) => {
    if (item.groupTag === 'MAIN_MAIL') return '<span class="badge-mini info">Nhận Thư</span>';
    if (item.groupTag === 'PINNED' || item.keepRunning) return '<span class="badge-mini warn">📌 Ghim</span>';
    if (item.groupTag === 'KEEP_ALL') return '<span class="badge-mini ok">🔄 Giữ chạy</span>';
    if (item.groupTag === 'TOWER') {
      const tLbl = item.towerTier?.label ? ` · ${esc(item.towerTier.label)}` : '';
      return `<span class="badge-mini ok">Tháp${tLbl}</span>`;
    }
    return '<span class="badge-mini">Farm Ngày</span>';
  };
  const dailyQueueHtml = dailyQ.length > 0
    ? dailyQ.slice(0, 24).map((q, idx) => `<div style="font-size:11px;line-height:1.5;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;"><b>#${idx + 1}</b> ${esc(q.charName || q.username)}${q.sectShort ? ` <span class="tag-sect">${esc(q.sectShort)}</span>` : ''} ${groupTagLabel(q)}</div>`).join('')
    : '<div class="note">Chưa có tài khoản chờ trong hàng chờ Ngày / Leo Tháp.</div>';
  const bossQueueHtml = bossQ.length > 0
    ? bossQ.slice(0, 24).map((q, idx) => {
        const bBadge = q.keepRunning
          ? '<span class="badge-mini warn">📌 Ghim (Không phân tốp)</span>'
          : (q.bossTier?.label ? `<span class="badge-mini info">${esc(q.bossTier.label)}</span>` : '<span class="badge-mini">Chưa đo Boss</span>');
        return `<div style="font-size:11px;line-height:1.5;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;"><b>#${idx + 1}</b> ${esc(q.charName || q.username)} ${bBadge}</div>`;
      }).join('')
    : '<div class="note">Tất cả tài khoản đang chạy hoặc đã ăn xong khung Boss hiện tại.</div>';

  const auditRows = [...accounts].sort((a, b) => {
    const ka = Number(a.auditMetrics?.knbPerHour || 0);
    const kb = Number(b.auditMetrics?.knbPerHour || 0);
    if (kb !== ka) return kb - ka;
    return Number(b.auditMetrics?.knbSentToday || 0) - Number(a.auditMetrics?.knbSentToday || 0);
  });
  const auditBoxStyle = auditExpandAll ? 'max-height:none;' : `height:${auditBoxHeight}px;`;
  const auditHtml = auditRows.length > 0
    ? `<div id="auditTableWrap" class="audit-wrap" style="${auditBoxStyle}">
        <table style="width:max-content;min-width:100%;table-layout:auto;border-collapse:collapse;font-size:11px;">
          <thead>
            <tr style="background:#f3f5f8;position:sticky;top:0;z-index:2;">
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Nhân vật</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">KNB hôm nay / Tổng</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">Treo</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">KNB/giờ</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Tốp Boss</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Tốp Tháp</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Ghi chú / Nghẽn</th>
            </tr>
          </thead>
          <tbody>
            ${auditRows.map((a) => {
              const am = a.auditMetrics || {};
              const bt = a.bossSpeedEval?.label || (a.keepRunningAfterDaily ? '📌 Ghim (Không phân tốp)' : (a.dailyProgress?.bossAvgSec ? `~${a.dailyProgress.bossAvgSec}s` : '—'));
              const tt = a.towerSpeedEval?.label || (a.keepRunningAfterDaily ? '📌 Ghim (Không phân tốp)' : (a.dailyProgress?.towerSpeedFpm ? `${a.dailyProgress.towerSpeedFpm}t/p` : '—'));
              const sectTag = a.sectShort ? `<span class="tag-sect">${esc(a.sectShort)}</span>` : '';
              return `<tr>
                <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;"><b>${esc(a.charName || a.username)}</b>${sectTag}</td>
                <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;"><b>${fmtNum(am.knbSentToday || 0)}</b> <span class="note">/ ${fmtNum(a.stats?.totalKnbSent || 0)}</span></td>
                <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;">${am.runMinutesToday || 0}p</td>
                <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;font-weight:600;color:${(am.knbPerHour || 0) > 0 ? 'var(--green)' : 'var(--muted)'};">${am.knbPerHour ? fmtNum(am.knbPerHour) : '0'}</td>
                <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;">${esc(bt)}</td>
                <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;">${esc(tt)}</td>
                <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;">${esc(am.bottleneck || 'Ổn định')}</td>
              </tr>`;
            }).join('')}
          </tbody>
        </table>
      </div>
      ${auditExpandAll ? '' : '<div id="auditResizer" class="audit-resizer" title="Kéo lên / xuống để chỉnh chiều cao Sổ Kiểm Toán (nhấp đúp để mặc định)"></div>'}`
    : '<div class="note">Chưa có tài khoản để kiểm toán.</div>';

  const lootList = (Array.isArray(state.rareLootHistory) ? state.rareLootHistory : []).filter((it) => it && it.kind !== 'Trang Bị Hoàng Kim');
  const lootKindIcon = (k) => (k === 'Đồ Phổ' ? '📜' : (k === 'Đồ HKMP' ? '👑' : (k === 'Nhẫn +Kỹ năng' ? '💍' : '🎁')));
  const lootHtml = lootList.length > 0
    ? `<div id="rareLootWrap" style="max-height:110px;overflow:auto;border:1px solid #dce6f2;background:#f8fbff;padding:4px 7px;">
        ${lootList.slice(0, 40).map((it) => `<div style="font-size:11px;line-height:1.45;"><span class="note" style="margin:0 5px 0 0;">[${esc(formatShortVnHm(it.at))}]</span><b>${esc(it.charName || it.username)}</b>: <span style="color:#0b5cad;font-weight:600;">${lootKindIcon(it.kind)} ${esc(it.kind)} — ${esc(it.itemName)}</span>${it.source ? ` <span class="badge-mini info">Nguồn: ${esc(it.source)}</span>` : ''}</div>`).join('')}
      </div>`
    : '<div class="note">Chưa ghi nhận chiến lợi phẩm hiếm (Đồ Phổ / Nhẫn +Kỹ năng / Đồ HKMP) nào.</div>';

  body.innerHTML = `
    <fieldset><legend>Thống kê chuẩn 1 ngày (${esc(qSum.vnDate || 'Hôm nay')}) · Toàn phiên</legend>
      <div class="grid-3">
        <div>Tổng tài khoản: <b>${accounts.length}</b> (${mains.length} Chính / ${accounts.length - mains.length} Clone)</div>
        <div>Đang cày (Online thật): <b class="st-g">${playingCount} tab</b>${loginQueueCount > 0 ? ` <span class="note">(+${loginQueueCount} chờ login)</span>` : ''}</div>
        <div>RAM Điện Thoại: <b>${sys.appPssMb > 0 ? `App ${sys.appPssMb} MB (Máy ${sys.ramPercent || '?'}%)` : (sys.totalRamGb ? `${sys.usedRamGb} / ${sys.totalRamGb} GB (${sys.ramPercent}%)` : '—')}</b></div>
        <div>Engine chạy nền: <b>${esc(sys.activeEngine || 'webview')}</b> (${sys.workerProcessCount || 0} nhân · Heap: ${totalHeap.toFixed(0)} MB)</div>
        <div>KNB dồn 1 ngày: <b class="st-g">${fmtNum(knbToday)} KNB</b> (+${itemsToday} đồ) <span class="note">(Tổng: ${fmtNum(totalKnbSent)}, +${totalItemsSent} đồ)</span></div>
        <div>Boss HK ăn được trong ngày: <b>${bossTotal} lượt</b> <span class="note">(Giờ: ${bossHourly} + LBST: ${bossLbst})</span>${bossInfo.nextLabel ? ` · Kế: ${esc(bossInfo.nextLabel)}` : ''}</div>
      </div>
      ${missHtml}
      <div class="form-row" style="margin-top:8px;">
        <button type="button" class="sm" data-sum-act="reset-daily">🔄 Reset Hàng Chờ Ngày</button>
        <button type="button" class="sm" data-sum-act="reset-stats">🗑 Reset thống kê KNB đã dồn</button>
        <button type="button" class="sm" data-sum-act="clear-rare-loot">🧹 Xóa log đồ hiếm</button>
        <button type="button" class="sm" data-sum-act="preset-clones">⚙ Lưu cấu hình đang mở vào toàn bộ Clone</button>
        <button type="button" class="sm" data-sum-act="claim-mains">📬 Nick Chính Nhận Hết Thư</button>
      </div>
    </fieldset>
    <div class="grid-2">
      <fieldset><legend>Dự kiến thứ tự Log Ngày / Tháp (Nhanh trước · Ghim giữ nguyên)</legend>
        <div id="dailyQueueWrap" style="max-height:130px;overflow:auto;">${dailyQueueHtml}</div>
      </fieldset>
      <fieldset><legend>Dự kiến thứ tự Log Boss HK (Nhanh trước · Chậm sau)</legend>
        <div id="bossQueueWrap" style="max-height:130px;overflow:auto;">${bossQueueHtml}</div>
      </fieldset>
    </div>
    <fieldset><legend>📊 Sổ Kiểm Toán Nông Dân (${auditRows.length} acc) <button type="button" class="sm" data-sum-act="toggle-audit-expand" style="margin-left:6px;padding:1px 6px;">${auditExpandAll ? '⇕ Thu gọn' : '⇕ Xem hết'}</button></legend>
      ${auditHtml}
    </fieldset>
    <fieldset><legend>🎁 Chiến Lợi Phẩm Hiếm Gần Đây (${lootList.length})</legend>
      ${lootHtml}
    </fieldset>
  `;

  body.scrollTop = bodyScrollTop;
  body.scrollLeft = bodyScrollLeft;
  for (const [sid, pos] of savedScrolls.entries()) {
    const el = document.getElementById(sid);
    if (el) {
      el.scrollTop = pos.top;
      el.scrollLeft = pos.left;
    }
  }
}

function renderLogs() {
  const box = document.getElementById('logsBox');
  if (!box) return;
  const nearBottom = box.scrollHeight - box.scrollTop - box.clientHeight < 60;
  const selAcc = getSelectedAccount();
  const rows = (state.logs || []).filter((l) => {
    if (logFilter !== 'SELECTED' || !selAcc) return true;
    return l.accountId === selAcc.id || String(l.tag || '').toLowerCase().includes(String(selAcc.charName || selAcc.username || '').toLowerCase());
  });
  box.innerHTML = rows.map((l) => {
    const t = new Date(l.at).toLocaleTimeString('vi-VN', { hour12: false });
    const cls = l.level === 'success' ? 'log-success' : l.level === 'warn' ? 'log-warn' : l.level === 'error' ? 'log-error' : '';
    return `<div class="log-line ${cls}"><span class="log-time">[${t}]</span><span class="log-tag">[${esc(l.tag)}]</span>${esc(l.message)}</div>`;
  }).join('');
  if (nearBottom) box.scrollTop = box.scrollHeight;
}

function renderLogsTab(body) {
  body.innerHTML = `
    <fieldset><legend>Nhật ký Hoạt động &amp; Dồn tài nguyên trực tiếp</legend>
      <div class="form-row" style="margin:0 0 6px;">
        <button type="button" class="sm ${logFilter === 'ALL' ? 'primary' : ''}" data-log-act="filter-all">Tất cả hệ thống</button>
        <button type="button" class="sm ${logFilter === 'SELECTED' ? 'primary' : ''}" data-log-act="filter-sel">Chỉ tài khoản đang chọn</button>
        <button type="button" class="sm" data-log-act="clear-ui">Xóa hiển thị</button>
      </div>
      <div class="logs-box" id="logsBox"></div>
    </fieldset>
  `;
  renderLogs();
}

function renderAndroidTab(body) {
  if (!draftSettings) resetDraftSettings();
  const s = draftSettings || state.settings || {};
  const batOk = window.__androidNativeUi?.isIgnoringBatteryOpt ? window.__androidNativeUi.isIgnoringBatteryOpt() : false;
  const batText = batOk
    ? '✅ Đã cấp quyền bỏ tối ưu pin (chạy nền 24/7 ổn định).'
    : '⚠️ Nên cấp quyền bỏ tối ưu pin để Android không tắt app khi khóa màn hình.';

  body.innerHTML = `
    <div class="grid-2">
      <fieldset><legend>Tối ưu RAM, Pin &amp; WebView trên Android</legend>
        <label class="ck"><input type="checkbox" id="setLowRam" ${s.lowRamMode !== false ? 'checked' : ''} /> Chế độ Siêu tiết kiệm RAM Android (Multi-Profile)</label>
        <label class="ck"><input type="checkbox" id="setBlockAssets" ${s.blockHeavyAssets !== false ? 'checked' : ''} /> Chặn Ảnh, Âm thanh &amp; Font tiết kiệm RAM</label>
        <label class="ck"><input type="checkbox" id="setLightCanvas" ${s.disableCanvasRender !== false ? 'checked' : ''} /> Giảm hiệu ứng Canvas + Tắt GPU/CSS animation</label>
        <div class="form-row"><span class="lbl">Nhịp Render (ms):</span><input type="number" id="setFps" min="50" max="500" value="${s.fpsHeadlessMs || 150}" style="width:72px" /> <span class="note" style="margin:0">(130–160ms, tốc độ game 1.0x)</span></div>
        <div class="form-row"><span class="lbl">Link Game:</span><input type="text" id="setUrl" value="${esc(s.gameUrl || 'https://volamidle.vn/')}" style="flex:1;min-width:160px" /></div>
        <div class="form-row" style="margin-top:6px;padding-top:6px;border-top:1px dashed #ddd;">
          <span class="note" id="batteryStatusText" style="margin:0;flex:1">${esc(batText)}</span>
          <button type="button" class="sm primary" id="btnBatteryOpt">🔋 Cấp quyền chạy nền 24/7</button>
        </div>
      </fieldset>

      <fieldset><legend>Xoay ca, Hàng chờ &amp; Tiết kiệm slot</legend>
        <div class="form-row"><span class="lbl">Điều phối hàng chờ:</span>
          <select id="setSchedulerMode">
            <option value="DYNAMIC_QUEUE" ${s.schedulerMode === 'DYNAMIC_QUEUE' || !s.schedulerMode ? 'selected' : ''}>Cuốn chiếu từng acc xong là out</option>
            <option value="KEEP_ALL_RUNNING" ${s.schedulerMode === 'KEEP_ALL_RUNNING' ? 'selected' : ''}>Duy trì chạy tất cả các acc</option>
            <option value="FIXED_SHIFT" ${s.schedulerMode === 'FIXED_SHIFT' ? 'selected' : ''}>Xoay ca cứng theo phút</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Giới hạn IP / Tab / Trễ:</span><input type="number" id="setMaxPerIp" min="1" max="8" value="${s.maxAccountsPerIp ?? 8}" style="width:46px" title="Số tài khoản tối đa chạy cùng lúc trên 1 IP (1–8)" /> /IP · <input type="number" id="setMaxTabs" min="0" max="24" value="${s.maxConcurrentTabs ?? 4}" style="width:52px" title="Tổng tab tối đa trên điện thoại (4–8 mượt & tiết kiệm pin, tới 24 khi dùng nhiều Proxy)" /> tab · <input type="number" id="setStagger" min="1000" max="30000" value="${s.staggerLoginMs || 5000}" style="width:66px" /> ms</div>
        <div class="form-row"><span class="lbl">Ca (p) / Làm mới / Giới hạn:</span><input type="number" id="setShiftMin" min="10" max="720" value="${s.shiftDurationMinutes || 90}" style="width:56px" /> / <input type="number" id="setReload" min="30" max="1440" value="${s.softReloadMinutes || 60}" style="width:58px" /> / <input type="number" id="setMaxAccMin" min="15" max="720" value="${s.maxMinutesPerAccount || 120}" style="width:58px" /> p</div>
        <label class="ck"><input type="checkbox" id="setShiftOn" ${s.shiftRotationEnabled !== false ? 'checked' : ''} /> Bật tự Xoay ca khi vượt giới hạn acc / IP</label>
        <label class="ck"><input type="checkbox" id="setShiftEarly" ${s.autoSwitchWhenDailyDone !== false ? 'checked' : ''} /> Đổi ca sớm ngay khi xong hoạt động &amp; đã dồn Thư</label>
        <label class="ck"><input type="checkbox" id="setMainYield" ${s.mainYieldSlotWhenDone !== false ? 'checked' : ''} /> Tài khoản Main cũng tự out nhường slot khi xong</label>
        <label class="ck" style="color:#0b5cad;font-weight:600;"><input type="checkbox" id="setSmartScale8to16" ${s.smartScale8to16 ? 'checked' : ''} /> 🔄 Chế độ thông minh 8 &lt;-&gt; 16 (tự co tab khi xong ngày giảm RAM/CPU, mở full giờ Boss HK)</label>
      </fieldset>
    </div>
  `;
}

function renderActiveTab(forceFormRefresh = false) {
  ensureDrafts();
  renderTabButtons();
  const body = document.getElementById('tabBody');
  const acc = getSelectedAccount();

  if (activeTab === 'basic') {
    renderBasicTab(body, acc);
  } else if (activeTab === 'logs') {
    renderLogsTab(body);
  } else if (activeTab === 'summary') {
    renderSummaryTab(body);
  } else {
    if (!forceFormRefresh && body.dataset.renderedTab === activeTab && body.dataset.renderedAcc === (acc?.id || '')) {
      if (activeTab === 'acc') {
        const listEl = document.getElementById('accIpShiftList');
        if (listEl) {
          const shifts = state.shifts || [];
          listEl.innerHTML = shifts.map((sh) => `
            <div class="ip-row ${sh.onlineCount >= sh.cap ? 'full' : ''}">
              <div><b>${esc(sh.groupName)}</b><div class="note" style="margin:0;">Online: <b>${sh.onlineCount}/${sh.cap}</b> · Gán: ${sh.totalAccounts} acc</div></div>
              ${sh.needsRotation && sh.totalShifts > 1 ? `<button type="button" class="sm" data-rotate="${esc(sh.groupId)}">🔄 Đổi ca (${sh.currentShiftIdx + 1}/${sh.totalShifts})</button>` : ''}
            </div>
          `).join('');
        }
      }
      return;
    }
    if (activeTab === 'auto') renderAutoTab(body, acc);
    else if (activeTab === 'mail') renderMailTab(body, acc);
    else if (activeTab === 'tower') renderTowerTab(body, acc);
    else if (activeTab === 'acc') renderAccIpTab(body, acc);
    else if (activeTab === 'android') renderAndroidTab(body);
  }
  body.dataset.renderedTab = activeTab;
  body.dataset.renderedAcc = acc?.id || '';
}

function renderAll({ forceTab = false } = {}) {
  for (const a of (state.accounts || [])) {
    const srvTgd = Boolean(a.autoConfig?.theGiaoDich);
    const prevKnown = lastServerTgdByAcc.get(a.id);
    if (prevKnown !== srvTgd) {
      lastServerTgdByAcc.set(a.id, srvTgd);
      if (a.id === selId && draftAcc && draftAcc.id === a.id && !dirtyTgd) {
        draftAcc.autoConfig.theGiaoDich = srvTgd;
        const chk = document.getElementById('aGd');
        if (chk && chk.checked !== srvTgd) chk.checked = srvTgd;
      }
    }
  }
  renderTableAndSummary();
  renderActiveTab(forceTab);
}

// Track form edits inside #tabBody and auto-save immediately / debounced
document.getElementById('tabBody').addEventListener('input', (ev) => {
  const t = ev.target;
  if (!t) return;
  if (t.id === 'chkPinRunningTop' || t.id === 'selQuickSort') return;
  if (t.id === 'setUrl' || t.id?.startsWith('set')) {
    dirtySettings = true;
  } else {
    dirtyAcc = true;
  }
  if (t.type !== 'checkbox' && t.tagName !== 'SELECT') {
    scheduleAutoSave(false);
  }
});
document.getElementById('tabBody').addEventListener('change', async (ev) => {
  const t = ev.target;
  if (!t) return;
  if (t.id === 'chkPinRunningTop') {
    pinRunningTop = Boolean(t.checked);
    try { localStorage.setItem('vlm_pin_running_top', pinRunningTop ? '1' : '0'); } catch {}
    renderTableAndSummary();
    return;
  }
  if (t.id === 'selQuickSort') {
    const sortBy = t.value;
    if (!sortBy) return;
    try { await api('/api/accounts/reorder', 'POST', { sortBy }); toast('Đã sắp xếp danh sách'); } catch (e) { alert(e.message); }
    t.value = '';
    return;
  }
  if (t.id === 'aGd') dirtyTgd = true;
  if (t.id && (t.id === 'setUrl' || t.id.startsWith('set'))) dirtySettings = true;
  else dirtyAcc = true;
  scheduleAutoSave(true);
});
document.getElementById('tabBody').addEventListener('focusout', () => {
  if (autoSaveTimer) scheduleAutoSave(true);
});

// Click actions inside #tabBody
document.getElementById('tabBody').addEventListener('click', async (ev) => {
  const btn = ev.target.closest('button');
  if (!btn) return;
  const acc = getSelectedAccount();
  try {
    if (btn.id === 'btnBatteryOpt') {
      if (window.__androidNativeUi?.requestBatteryOptExemption) {
        window.__androidNativeUi.requestBatteryOptExemption();
      } else {
        alert('Hãy tắt Tối ưu hóa pin cho ứng dụng trong Cài đặt Android.');
      }
      return;
    }
    if (btn.dataset.rotate) {
      await api(`/api/proxies/${encodeURIComponent(btn.dataset.rotate)}/rotate`, 'POST');
      toast('Đã đổi ca cho nhóm IP');
      return;
    }
    if (btn.dataset.basicAct) {
      const act = btn.dataset.basicAct;
      if (act === 'scan-name' && acc) {
        const r = await api(`/api/accounts/${encodeURIComponent(acc.id)}/scan-name`, 'POST');
        toast(r.charName ? `Đã quét tên NV: ${r.charName}` : (r.blocked ? r.reason : 'Đang đăng nhập để quét tên NV...'));
      } else if (act === 'claim-mains') {
        await api('/api/mains/claim-all', 'POST');
        toast('Đã gửi lệnh nhận hết Thư trên Nick Chính');
      } else if (act === 'apply-preset-clones') {
        captureActiveTabIntoDraft();
        if (!draftAcc) return;
        const res = await api('/api/accounts/preset', 'POST', {
          scope: 'CLONE',
          autoConfig: { ...draftAcc.autoConfig, _forcePushTgd: true },
          transferConfig: draftAcc.transferConfig
        });
        toast(`Đã lưu preset vào ${res.updatedCount} Clone`);
      } else if (act === 'del-acc' && acc) {
        if (confirm(`Xóa tài khoản ${acc.username}?`)) {
          await api(`/api/accounts/${encodeURIComponent(acc.id)}`, 'DELETE');
          dirtyAcc = false;
          toast('Đã xóa tài khoản');
        }
      }
      return;
    }
    if (btn.dataset.mailAct === 'claim-all') {
      await api('/api/mains/claim-all', 'POST');
      toast('Đã gửi lệnh Nick Chính nhận hết Thư');
      return;
    }
    if (btn.dataset.accAct) {
      const act = btn.dataset.accAct;
      if (act === 'move-up' && acc) await api('/api/accounts/reorder', 'POST', { accountId: acc.id, direction: 'up' });
      else if (act === 'move-down' && acc) await api('/api/accounts/reorder', 'POST', { accountId: acc.id, direction: 'down' });
      else if (act === 'new-acc') openAddAccountModal();
      else if (act === 'del-acc' && acc && confirm(`Xóa tài khoản ${acc.username}?`)) {
        await api(`/api/accounts/${encodeURIComponent(acc.id)}`, 'DELETE');
        dirtyAcc = false;
      } else if (act === 'open-proxy') {
        renderProxyListEdit();
        document.getElementById('dlgProxy').showModal();
      }
      return;
    }
    if (btn.dataset.sumAct) {
      const act = btn.dataset.sumAct;
      if (act === 'reset-daily') {
        const res = await api('/api/system/reset-daily-queue', 'POST', {});
        toast(`Đã reset hàng chờ ngày cho ${res.resetCount} tài khoản`);
      } else if (act === 'reset-stats' && confirm('Đặt lại số liệu thống kê KNB/đồ đã dồn về 0?')) {
        await api('/api/system/reset-transfer-stats', 'POST');
        toast('Đã reset thống kê dồn Thư');
      } else if (act === 'clear-rare-loot') {
        await api('/api/system/clear-rare-loot', 'POST');
        toast('Đã xóa danh sách chiến lợi phẩm hiếm');
      } else if (act === 'toggle-audit-expand') {
        auditExpandAll = !auditExpandAll;
        try { localStorage.setItem('vlm_audit_expand_v1', auditExpandAll ? '1' : '0'); } catch {}
        renderSummaryTab(document.getElementById('tabBody'));
      } else if (act === 'preset-clones') {
        captureActiveTabIntoDraft();
        if (!draftAcc) return;
        const res = await api('/api/accounts/preset', 'POST', {
          scope: 'CLONE',
          autoConfig: { ...draftAcc.autoConfig, _forcePushTgd: true },
          transferConfig: draftAcc.transferConfig
        });
        toast(`Đã áp dụng vào ${res.updatedCount} Clone`);
      } else if (act === 'claim-mains') {
        await api('/api/mains/claim-all', 'POST');
        toast('Đã gửi lệnh nhận Thư');
      }
      return;
    }
    if (btn.dataset.logAct) {
      if (btn.dataset.logAct === 'filter-all') { logFilter = 'ALL'; renderLogsTab(document.getElementById('tabBody')); }
      else if (btn.dataset.logAct === 'filter-sel') { logFilter = 'SELECTED'; renderLogsTab(document.getElementById('tabBody')); }
      else if (btn.dataset.logAct === 'clear-ui') { state.logs = []; renderLogs(); }
    }
  } catch (err) {
    alert(err.message);
  }
});

// Switch tabs cleanly while keeping unsaved draft inputs in memory
document.getElementById('tabsWrap').addEventListener('click', (ev) => {
  const b = ev.target.closest('button[data-tab]');
  if (!b) return;
  const nextTab = b.dataset.tab;
  if (nextTab === activeTab) return;
  flushAutoSaveIfDirty();
  activeTab = nextTab;
  renderActiveTab(true);
});

async function openVisibleForRow(tr) {
  if (!tr) return;
  const id = tr.dataset.accId;
  const acc = (state.accounts || []).find((a) => a.id === id);
  try {
    toast(`Đang mở màn hình game cho [${acc?.charName || acc?.username || id}]...`);
    await api(`/api/accounts/${encodeURIComponent(id)}/visible`, 'POST');
  } catch (err) {
    alert(err.message);
  }
}

// Table row selection, enable checkbox toggle, drag reorder & double-click / double-tap -> InspectActivity!
let lastRowTapAt = 0;
let lastRowTapId = '';
document.getElementById('accountsTbody').addEventListener('click', async (ev) => {
  const chk = ev.target.closest('input[type="checkbox"][data-act="toggle-enabled"]');
  if (chk) {
    ev.stopPropagation();
    const id = chk.dataset.id;
    const enabled = chk.checked;
    chk.disabled = true;
    try {
      await api('/api/accounts', 'POST', { id, enabled });
      toast(enabled ? 'Đã bật tài khoản vào hàng chờ' : 'Đã tạm tắt tài khoản khỏi hàng chờ');
    } catch (err) {
      chk.checked = !enabled;
      alert(err.message);
    } finally {
      chk.disabled = false;
    }
    return;
  }
  const tr = ev.target.closest('tr[data-acc-id]');
  if (!tr) return;
  const nextId = tr.dataset.accId;
  const onNameLink = Boolean(ev.target.closest('.acc-char-link'));
  const now = Date.now();
  if (onNameLink && lastRowTapId === nextId && now - lastRowTapAt < 380) {
    lastRowTapId = '';
    lastRowTapAt = 0;
    openVisibleForRow(tr);
    return;
  }
  lastRowTapId = onNameLink ? nextId : '';
  lastRowTapAt = onNameLink ? now : 0;
  if (nextId !== selId) {
    flushAutoSaveIfDirty();
    selId = nextId;
    const acc = getSelectedAccount();
    resetDraftForAccount(acc);
    renderTableAndSummary();
    renderActiveTab(true);
  }
});

document.getElementById('accountsTbody').addEventListener('dblclick', (ev) => {
  if (!ev.target.closest('.acc-char-link')) return;
  const tr = ev.target.closest('tr[data-acc-id]');
  if (tr) openVisibleForRow(tr);
});

(function initRowPointerReorder() {
  const tbody = document.getElementById('accountsTbody');
  if (!tbody) return;
  let pending = null;
  let hoverTargetId = null;
  let dropAfter = false;

  const clearIndicators = () => {
    for (const r of tbody.querySelectorAll('tr.row')) {
      r.classList.remove('dragging', 'drop-above', 'drop-below');
    }
  };

  const finishDrag = async (commit) => {
    if (!pending) return;
    const p = pending;
    pending = null;
    const wasActive = activeRowDrag;
    activeRowDrag = false;
    dragAccountId = null;
    document.body.style.userSelect = '';
    clearIndicators();
    if (!wasActive || !commit || !hoverTargetId || hoverTargetId === p.srcId) {
      if (wasActive) renderTableAndSummary();
      return;
    }

    if (pinRunningTop) {
      pinRunningTop = false;
      try { localStorage.setItem('vlm_pin_running_top', '0'); } catch {}
      const chk = document.getElementById('chkPinRunningTop');
      if (chk) chk.checked = false;
      toast('Đã tắt "Ghim đang chạy lên đầu" để lưu thứ tự thủ công');
    }

    const ids = (state.accounts || []).map((a) => a.id);
    const fromIdx = ids.indexOf(p.srcId);
    let toIdx = ids.indexOf(hoverTargetId);
    if (fromIdx < 0 || toIdx < 0) {
      renderTableAndSummary();
      return;
    }
    if (dropAfter) toIdx += 1;
    ids.splice(fromIdx, 1);
    if (fromIdx < toIdx) toIdx -= 1;
    ids.splice(Math.max(0, Math.min(ids.length, toIdx)), 0, p.srcId);

    const byId = new Map((state.accounts || []).map((a) => [a.id, a]));
    state.accounts = ids.map((id) => byId.get(id)).filter(Boolean);
    renderTableAndSummary();
    try {
      await api('/api/accounts/reorder', 'POST', { orderedIds: ids });
    } catch (err) { alert(err.message); }
  };

  tbody.addEventListener('pointerdown', (ev) => {
    if (ev.target.closest('input, button, select, label, a')) return;
    const grip = ev.target.closest('.drag-grip');
    if (!grip && (ev.pointerType !== 'mouse' || ev.button !== 0)) return;
    const tr = ev.target.closest('tr[data-acc-id]');
    if (!tr) return;
    if (grip) ev.preventDefault();
    pending = {
      srcId: tr.dataset.accId,
      pointerId: ev.pointerId,
      startX: ev.clientX,
      startY: ev.clientY,
      fromGrip: Boolean(grip),
      tr
    };
    hoverTargetId = null;
    dropAfter = false;
  });

  window.addEventListener('pointermove', (ev) => {
    if (!pending || ev.pointerId !== pending.pointerId) return;
    const dx = ev.clientX - pending.startX;
    const dy = ev.clientY - pending.startY;
    if (!activeRowDrag) {
      const thresh = pending.fromGrip ? 3 : 7;
      if (Math.hypot(dx, dy) < thresh) return;
      if (!pending.fromGrip && Math.abs(dx) > Math.abs(dy) * 1.4) {
        pending = null;
        return;
      }
      activeRowDrag = true;
      dragAccountId = pending.srcId;
      document.body.style.userSelect = 'none';
      pending.tr.classList.add('dragging');
    }

    const rows = Array.from(tbody.querySelectorAll('tr[data-acc-id]'));
    let bestRow = null;
    let bestDist = Infinity;
    let after = false;
    for (const r of rows) {
      const rect = r.getBoundingClientRect();
      if (ev.clientY >= rect.top && ev.clientY <= rect.bottom) {
        bestRow = r;
        after = ev.clientY > (rect.top + rect.height / 2);
        bestDist = 0;
        break;
      }
      const dist = ev.clientY < rect.top ? (rect.top - ev.clientY) : (ev.clientY - rect.bottom);
      if (dist < bestDist) {
        bestDist = dist;
        bestRow = r;
        after = ev.clientY > rect.bottom;
      }
    }
    clearIndicators();
    pending.tr.classList.add('dragging');
    if (bestRow) {
      hoverTargetId = bestRow.dataset.accId;
      dropAfter = after;
      if (hoverTargetId !== pending.srcId) {
        bestRow.classList.add(after ? 'drop-below' : 'drop-above');
      }
    }
  });

  window.addEventListener('pointerup', (ev) => {
    if (pending && ev.pointerId === pending.pointerId) finishDrag(true);
  });
  window.addEventListener('pointercancel', (ev) => {
    if (pending && ev.pointerId === pending.pointerId) finishDrag(false);
  });
})();

// Kéo ngang chỉnh độ rộng cột + kéo lên/xuống chỉnh tỷ lệ bảng trên / dưới (lưu localStorage)
(function initLayoutResizers() {
  const COL_STORAGE_KEY = 'vlm_col_widths_v1';
  const SPLIT_STORAGE_KEY = 'vlm_split_top_ratio_v1';
  const DEFAULT_COL_WIDTHS = [28, 42, 195, 115, 105, 58, 74, 210, 74, 54];
  const table = document.getElementById('accountsTable');
  const colGroup = document.getElementById('accountsColGroup');
  const listWrap = document.getElementById('listWrap');
  const splitBar = document.getElementById('splitBar');
  const appEl = document.getElementById('app');

  let colWidths = [...DEFAULT_COL_WIDTHS];
  try {
    const savedCols = JSON.parse(localStorage.getItem(COL_STORAGE_KEY) || 'null');
    if (Array.isArray(savedCols) && savedCols.length === DEFAULT_COL_WIDTHS.length) {
      colWidths = savedCols.map((w, i) => Math.max(24, Math.min(800, Number(w) || DEFAULT_COL_WIDTHS[i])));
    }
  } catch {}

  function applyColWidths() {
    if (!colGroup || !table) return;
    const cols = colGroup.querySelectorAll('col');
    let total = 0;
    for (let i = 0; i < cols.length; i++) {
      const w = Math.max(24, Math.round(colWidths[i] || DEFAULT_COL_WIDTHS[i] || 72));
      cols[i].style.width = `${w}px`;
      total += w;
    }
    table.style.width = `${total}px`;
  }
  applyColWidths();

  if (colGroup && table) {
    let colDrag = null;
    table.querySelector('thead')?.addEventListener('pointerdown', (ev) => {
      const handle = ev.target.closest('.col-resizer');
      if (!handle) return;
      ev.preventDefault();
      ev.stopPropagation();
      const idx = Number(handle.dataset.colIdx);
      if (!Number.isInteger(idx) || idx < 0 || idx >= colWidths.length) return;
      const th = handle.closest('th');
      const startWidth = th ? Math.round(th.getBoundingClientRect().width) : colWidths[idx];
      colDrag = { idx, startX: ev.clientX, startWidth, handle, pointerId: ev.pointerId };
      handle.classList.add('active');
      document.body.style.cursor = 'col-resize';
      document.body.style.userSelect = 'none';
    });

    table.querySelector('thead')?.addEventListener('dblclick', (ev) => {
      const handle = ev.target.closest('.col-resizer');
      if (!handle) return;
      const idx = Number(handle.dataset.colIdx);
      if (!Number.isInteger(idx) || idx < 0 || idx >= colWidths.length) return;
      colWidths[idx] = DEFAULT_COL_WIDTHS[idx];
      applyColWidths();
      try { localStorage.setItem(COL_STORAGE_KEY, JSON.stringify(colWidths)); } catch {}
    });

    window.addEventListener('pointermove', (ev) => {
      if (!colDrag || ev.pointerId !== colDrag.pointerId) return;
      const nextW = Math.max(24, Math.min(800, Math.round(colDrag.startWidth + (ev.clientX - colDrag.startX))));
      colWidths[colDrag.idx] = nextW;
      applyColWidths();
    });

    const endColDrag = (ev) => {
      if (!colDrag || (ev && ev.pointerId !== colDrag.pointerId)) return;
      colDrag.handle?.classList.remove('active');
      colDrag = null;
      document.body.style.cursor = '';
      document.body.style.userSelect = '';
      try { localStorage.setItem(COL_STORAGE_KEY, JSON.stringify(colWidths)); } catch {}
    };
    window.addEventListener('pointerup', endColDrag);
    window.addEventListener('pointercancel', endColDrag);
  }

  let topRatio = 0.44;
  try {
    const savedRatio = Number(localStorage.getItem(SPLIT_STORAGE_KEY));
    if (Number.isFinite(savedRatio) && savedRatio >= 0.12 && savedRatio <= 0.86) {
      topRatio = savedRatio;
    }
  } catch {}

  function getAvailableSplitHeight() {
    if (!appEl) return 500;
    const appRect = appEl.getBoundingClientRect();
    const toolbarH = document.getElementById('toolbar')?.getBoundingClientRect().height || 0;
    const statusH = document.getElementById('statusBar')?.getBoundingClientRect().height || 0;
    const footerH = document.getElementById('footer')?.getBoundingClientRect().height || 0;
    const splitH = splitBar?.getBoundingClientRect().height || 9;
    return Math.max(200, Math.round(appRect.height - toolbarH - statusH - footerH - splitH - 32));
  }

  function applySplitHeight(pxHeight) {
    if (!listWrap) return;
    const avail = getAvailableSplitHeight();
    const minTop = 76;
    const maxTop = Math.max(minTop + 20, avail - 110);
    const targetPx = Math.max(minTop, Math.min(maxTop, Math.round(pxHeight ?? (avail * topRatio))));
    listWrap.style.height = `${targetPx}px`;
    topRatio = Math.max(0.12, Math.min(0.86, targetPx / Math.max(1, avail)));
  }
  applySplitHeight();
  window.addEventListener('resize', () => applySplitHeight());

  if (splitBar && listWrap) {
    let splitDrag = null;
    splitBar.addEventListener('pointerdown', (ev) => {
      ev.preventDefault();
      splitDrag = {
        pointerId: ev.pointerId,
        startY: ev.clientY,
        startH: listWrap.getBoundingClientRect().height
      };
      splitBar.classList.add('active');
      document.body.style.cursor = 'ns-resize';
      document.body.style.userSelect = 'none';
    });
    splitBar.addEventListener('dblclick', () => {
      topRatio = 0.44;
      applySplitHeight(getAvailableSplitHeight() * topRatio);
      try { localStorage.setItem(SPLIT_STORAGE_KEY, String(topRatio)); } catch {}
    });
    window.addEventListener('pointermove', (ev) => {
      if (!splitDrag || ev.pointerId !== splitDrag.pointerId) return;
      applySplitHeight(splitDrag.startH + (ev.clientY - splitDrag.startY));
    });
    const endSplitDrag = (ev) => {
      if (!splitDrag || (ev && ev.pointerId !== splitDrag.pointerId)) return;
      splitBar.classList.remove('active');
      splitDrag = null;
      document.body.style.cursor = '';
      document.body.style.userSelect = '';
      try { localStorage.setItem(SPLIT_STORAGE_KEY, String(topRatio.toFixed(4))); } catch {}
    };
    window.addEventListener('pointerup', endSplitDrag);
    window.addEventListener('pointercancel', endSplitDrag);
  }

  const tabBodyEl = document.getElementById('tabBody');
  if (tabBodyEl) {
    let auditDrag = null;
    tabBodyEl.addEventListener('pointerdown', (ev) => {
      const handle = ev.target.closest('#auditResizer');
      if (!handle) return;
      const wrap = document.getElementById('auditTableWrap');
      if (!wrap) return;
      ev.preventDefault();
      activeAuditResize = true;
      auditDrag = { pointerId: ev.pointerId, startY: ev.clientY, startH: wrap.getBoundingClientRect().height, handle };
      handle.classList.add('active');
      document.body.style.cursor = 'ns-resize';
      document.body.style.userSelect = 'none';
    });
    tabBodyEl.addEventListener('dblclick', (ev) => {
      if (!ev.target.closest('#auditResizer')) return;
      auditBoxHeight = 220;
      try { localStorage.setItem('vlm_audit_box_h_v1', '220'); } catch {}
      const wrap = document.getElementById('auditTableWrap');
      if (wrap) wrap.style.height = '220px';
    });
    window.addEventListener('pointermove', (ev) => {
      if (!auditDrag || ev.pointerId !== auditDrag.pointerId) return;
      const nextH = Math.max(100, Math.min(820, Math.round(auditDrag.startH + (ev.clientY - auditDrag.startY))));
      auditBoxHeight = nextH;
      const wrap = document.getElementById('auditTableWrap');
      if (wrap) wrap.style.height = `${nextH}px`;
    });
    const endAuditDrag = (ev) => {
      if (!auditDrag || (ev && ev.pointerId !== auditDrag.pointerId)) return;
      auditDrag.handle?.classList.remove('active');
      auditDrag = null;
      activeAuditResize = false;
      document.body.style.cursor = '';
      document.body.style.userSelect = '';
      try { localStorage.setItem('vlm_audit_box_h_v1', String(auditBoxHeight)); } catch {}
    };
    window.addEventListener('pointerup', endAuditDrag);
    window.addEventListener('pointercancel', endAuditDrag);
  }
})();

// Toolbar actions
document.getElementById('btnRowStart').onclick = async () => {
  const acc = getSelectedAccount();
  if (!acc) return;
  try {
    await api(`/api/accounts/${encodeURIComponent(acc.id)}/start`, 'POST');
    toast(`Đang khởi chạy [${acc.charName || acc.username}]...`);
  } catch (e) { alert(e.message); }
};
document.getElementById('btnRowStop').onclick = async () => {
  const acc = getSelectedAccount();
  if (!acc) return;
  try {
    await api(`/api/accounts/${encodeURIComponent(acc.id)}/stop`, 'POST');
    toast(`Đã dừng [${acc.charName || acc.username}] (sẽ không tự đăng nhập lại tới khi bấm Chạy tất cả)`);
  } catch (e) { alert(e.message); }
};
document.getElementById('btnRowTransfer').onclick = async () => {
  const acc = getSelectedAccount();
  if (!acc) return;
  try {
    const r = await api(`/api/accounts/${encodeURIComponent(acc.id)}/transfer`, 'POST');
    toast(r.note || 'Đã thực hiện lệnh dồn Thư');
  } catch (e) { alert(e.message); }
};

document.getElementById('btnStartAll').onclick = () =>
  api('/api/system/start-all', 'POST').then(() => toast('Đã bắt đầu chạy toàn bộ hàng chờ!')).catch((e) => alert(e.message));
document.getElementById('btnStopAll').onclick = () =>
  api('/api/system/stop-all', 'POST').then(() => toast('Đã dừng toàn bộ tab')).catch((e) => alert(e.message));
document.getElementById('btnClaimAll').onclick = () =>
  api('/api/mains/claim-all', 'POST').then(() => toast('Đã gửi lệnh Nick Chính nhận hết Thư')).catch((e) => alert(e.message));

document.getElementById('btnCompactPreset').onclick = async () => {
  if (!confirm('Áp dụng Preset Farm Gọn KNB (DT + Phó Bản + Mua 1000 KNB + Đổi/Mở Đại Hồng Bao + Boss HK + Dồn Thư) cho TẤT CẢ tài khoản?')) return;
  try {
    const res = await api('/api/accounts/apply-compact-preset', 'POST');
    dirtyAcc = false;
    toast(`Đã áp dụng Farm Gọn cho ${res.updatedCount} TK (${res.pushedRunningCount} đang chạy)`);
  } catch (e) { alert(e.message); }
};

document.getElementById('btnFreeRam').onclick = async () => {
  const btn = document.getElementById('btnFreeRam');
  const prev = btn.textContent;
  btn.disabled = true;
  btn.textContent = '⏳ Đang dọn...';
  try {
    const res = await api('/api/system/free-ram', 'POST');
    const sys = res.system || {};
    const appPss = sys.appPssMb > 0 ? ` · App ${sys.appPssMb} MB` : '';
    toast(`Đã dọn ${res.tabsCleaned || 0} nhân WebView${appPss} (${sys.ramPercent || '?'}% máy)`);
  } catch (e) { alert(e.message); } finally {
    btn.disabled = false;
    btn.textContent = prev;
  }
};

// Auto-save active tab changes + Footer Apply All
async function persistCurrentDraftNow({ silentToast = false } = {}) {
  if (autoSaveTimer) {
    clearTimeout(autoSaveTimer);
    autoSaveTimer = null;
  }
  captureActiveTabIntoDraft();
  const acc = getSelectedAccount();
  const shouldSaveSettings = Boolean(draftSettings && dirtySettings);
  const shouldSaveAcc = Boolean(activeTab !== 'android' && acc && draftAcc && dirtyAcc);
  if (!shouldSaveSettings && !shouldSaveAcc) return false;

  const settingsPayload = shouldSaveSettings ? cloneJson(draftSettings, {}) : null;
  const accPayload = shouldSaveAcc ? {
    id: acc.id,
    username: draftAcc.username,
    password: draftAcc.password,
    role: draftAcc.role,
    charName: draftAcc.charName,
    proxyGroupId: draftAcc.proxyGroupId,
    shiftGroup: draftAcc.shiftGroup,
    mainAccountId: draftAcc.mainAccountId,
    keepRunningAfterDaily: draftAcc.keepRunningAfterDaily,
    autoConfig: cloneJson(draftAcc.autoConfig, {}),
    transferConfig: cloneJson(draftAcc.transferConfig, {}),
    pushRunning: true
  } : null;

  if (shouldSaveSettings) dirtySettings = false;
  if (shouldSaveAcc) {
    dirtyAcc = false;
    dirtyTgd = false;
  }

  try {
    const savedMsg = [];
    if (settingsPayload) {
      await api('/api/settings', 'POST', settingsPayload);
      const badge = document.getElementById('buildBadge');
      if (badge && badge.dataset.baseText) {
        badge.textContent = `${badge.dataset.baseText} · ≤${settingsPayload.maxAccountsPerIp || 8}/IP`;
      }
      savedMsg.push('Cài đặt');
    }
    if (accPayload) {
      await api('/api/accounts', 'POST', accPayload);
      savedMsg.push(accPayload.charName || accPayload.username);
    }
    if (!silentToast && savedMsg.length) {
      toast(`✅ Đã tự lưu & áp dụng: ${savedMsg.join(' + ')}`);
    }
    return true;
  } catch (err) {
    toast(`⚠️ Lỗi tự lưu: ${err.message}`);
    return false;
  }
}

function scheduleAutoSave(immediate = false) {
  if (autoSaveTimer) {
    clearTimeout(autoSaveTimer);
    autoSaveTimer = null;
  }
  if (immediate) {
    persistCurrentDraftNow().catch(() => {});
  } else {
    autoSaveTimer = setTimeout(() => {
      autoSaveTimer = null;
      persistCurrentDraftNow().catch(() => {});
    }, 450);
  }
}

function flushAutoSaveIfDirty() {
  if (autoSaveTimer || dirtySettings || dirtyAcc) {
    persistCurrentDraftNow({ silentToast: true }).catch(() => {});
  }
}

document.getElementById('btnApplyAll').onclick = async () => {
  if (autoSaveTimer) {
    clearTimeout(autoSaveTimer);
    autoSaveTimer = null;
  }
  captureActiveTabIntoDraft();
  const acc = getSelectedAccount();
  try {
    if (draftSettings && (activeTab === 'android' || activeTab === 'tower' || dirtySettings)) {
      await api('/api/settings', 'POST', draftSettings);
      dirtySettings = false;
    }
    if (!draftAcc) {
      toast('✅ Đã lưu Cài đặt hệ thống');
      return;
    }
    if (acc && dirtyAcc) {
      await api('/api/accounts', 'POST', {
        id: acc.id,
        username: draftAcc.username,
        password: draftAcc.password,
        role: draftAcc.role,
        charName: draftAcc.charName,
        proxyGroupId: draftAcc.proxyGroupId,
        shiftGroup: draftAcc.shiftGroup,
        mainAccountId: draftAcc.mainAccountId,
        keepRunningAfterDaily: draftAcc.keepRunningAfterDaily,
        autoConfig: draftAcc.autoConfig,
        transferConfig: draftAcc.transferConfig,
        pushRunning: false
      });
    }
    if (activeTab === 'mail') {
      await api('/api/accounts/preset', 'POST', { scope: 'ALL', transferConfig: draftAcc.transferConfig });
    }
    const res = await api('/api/accounts/apply-auto-all', 'POST', {
      autoConfig: { ...draftAcc.autoConfig, _forcePushTgd: true }
    });
    dirtyAcc = false;
    dirtyTgd = false;
    toast(`✅ Đã áp dụng cho TẤT CẢ ${res.updatedCount} tài khoản (${res.pushedRunningCount} đang chạy)!`);
  } catch (err) {
    alert(err.message);
  }
};

// Add Single Account Modal
function openAddAccountModal() {
  const pxSel = document.getElementById('newProxy');
  if (pxSel) {
    pxSel.innerHTML = (state.proxyGroups || []).map((g) => `<option value="${esc(g.id)}">${esc(g.name)}</option>`).join('');
  }
  document.getElementById('newUser').value = '';
  document.getElementById('newPass').value = '';
  document.getElementById('newChar').value = '';
  document.getElementById('newShift').value = '0';
  document.getElementById('newKeepRunning').checked = false;
  document.getElementById('dlgAddAcc').showModal();
}
document.getElementById('btnAddAcc').onclick = openAddAccountModal;
document.getElementById('btnSaveNewAcc').onclick = async () => {
  try {
    const username = document.getElementById('newUser').value.trim();
    const role = document.getElementById('newRole').value;
    const res = await api('/api/accounts', 'POST', {
      username,
      password: document.getElementById('newPass').value,
      role,
      charName: document.getElementById('newChar').value.trim(),
      proxyGroupId: document.getElementById('newProxy').value,
      shiftGroup: Number(document.getElementById('newShift').value || 0),
      keepRunningAfterDaily: Boolean(document.getElementById('newKeepRunning').checked)
    });
    document.getElementById('dlgAddAcc').close();
    if (res.account?.id) selId = res.account.id;
    toast(`Đã thêm tài khoản [${username}]`);
  } catch (err) {
    alert(err.message);
  }
};

// Bulk Import / Export
document.getElementById('btnBulkImport').onclick = () => {
  document.getElementById('bulkProxy').innerHTML = (state.proxyGroups || [])
    .map((g) => `<option value="${esc(g.id)}">${esc(g.name)}</option>`).join('');
  document.getElementById('dlgBulk').showModal();
};
document.getElementById('btnBulkPickFile').onclick = () => {
  const inp = document.getElementById('bulkFileInput');
  if (inp) { inp.value = ''; inp.click(); }
};
document.getElementById('bulkFileInput').onchange = async (ev) => {
  const file = ev.target?.files?.[0];
  if (!file) return;
  try { document.getElementById('bulkText').value = await file.text(); } catch (err) { alert(`Không đọc được file: ${err.message}`); }
};
document.getElementById('btnBulkLoadCurrent').onclick = async () => {
  try {
    const res = await api('/api/accounts/export');
    document.getElementById('bulkText').value = res.text || '';
  } catch (err) { alert(err.message); }
};
document.getElementById('btnBulkExportFile').onclick = async () => {
  try {
    const res = await api('/api/accounts/export');
    const filename = res.filename || 'volam-accounts.txt';
    const content = res.text || '';
    if (window.__androidNativeUi?.exportAccountsFile && window.__androidNativeUi.exportAccountsFile(filename, content)) return;
    const blob = new Blob([content], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    setTimeout(() => { try { document.body.removeChild(a); URL.revokeObjectURL(url); } catch {} }, 500);
  } catch (err) { alert(err.message); }
};
document.getElementById('btnRunBulk').onclick = async () => {
  try {
    const res = await api('/api/accounts/bulk', 'POST', {
      text: document.getElementById('bulkText').value,
      updateExisting: Boolean(document.getElementById('bulkUpdateExisting')?.checked),
      defaults: { role: document.getElementById('bulkRole').value, proxyGroupId: document.getElementById('bulkProxy').value }
    });
    document.getElementById('bulkText').value = '';
    document.getElementById('dlgBulk').close();
    const parts = [`Đã thêm ${res.addedCount || 0} TK`];
    if (res.updatedCount) parts.push(`cập nhật ${res.updatedCount}`);
    if (res.skipped?.length) parts.push(`bỏ qua trùng: ${res.skipped.join(', ')}`);
    toast(parts.join(' · '));
  } catch (err) { alert(err.message); }
};

// Proxy Manager (HTTP / SOCKS5 + Auto-Pool + Test IP on Android)
function renderProxyListEdit(force = false) {
  const groups = state.proxyGroups || [];
  const sig = JSON.stringify(groups.map((g) => [g.id, g.name, g.proxyUrl, g.maxOnline, g.autoPool, g.socksBridged]));
  if (!force && sig === lastProxyEditSig) return;
  lastProxyEditSig = sig;
  document.getElementById('proxyListEdit').innerHTML = groups.map((g) => {
    const desc = g.proxyUrl ? esc(g.proxyUrl) : 'Mạng WiFi / 4G trực tiếp của điện thoại';
    const badges = [];
    if (g.autoPool) badges.push('<span class="badge-mini ok">Auto-Pool</span>');
    if (g.socksBridged) badges.push('<span class="badge-mini info">SOCKS5 Bridge</span>');
    const errLine = g.lastError ? `<div class="note" style="color:#b71c1c;margin:2px 0 0;">⚠️ ${esc(g.lastError)}</div>` : '';
    return `
      <div class="ip-row" style="margin-bottom:4px;">
        <div><b>${esc(g.name)}</b> <span class="note">[${esc(g.id)}]</span> ${badges.join(' ')}<div class="note" style="margin:0;">${desc} — Max ${g.maxOnline}/IP</div>${errLine}</div>
        <div style="display:flex;gap:4px;">
          ${g.id !== 'direct' ? `<button type="button" class="sm" data-test-px="${esc(g.id)}">🧪 Test IP</button><button type="button" class="sm danger" data-del-px="${esc(g.id)}">Xóa</button>` : ''}
        </div>
      </div>
    `;
  }).join('');
}
document.getElementById('btnProxyMgr').onclick = () => { renderProxyListEdit(); document.getElementById('dlgProxy').showModal(); };
document.getElementById('btnAddProxy').onclick = async () => {
  try {
    await api('/api/proxies', 'POST', {
      name: document.getElementById('pxName').value.trim(),
      scheme: document.getElementById('pxScheme')?.value || 'socks5',
      rawProxy: document.getElementById('pxRaw').value.trim(),
      maxOnline: Number(document.getElementById('pxMax').value || 8),
      autoPool: Boolean(document.getElementById('pxAutoPool')?.checked ?? true)
    });
    document.getElementById('pxName').value = '';
    document.getElementById('pxRaw').value = '';
    renderProxyListEdit();
    toast('Đã thêm Proxy mới & bật cầu nối SOCKS5 nếu cần');
  } catch (err) { alert(err.message); }
};
document.getElementById('proxyListEdit').addEventListener('click', async (ev) => {
  const testId = ev.target?.dataset?.testPx;
  if (testId) {
    const btn = ev.target;
    const prevTxt = btn.textContent;
    btn.disabled = true;
    btn.textContent = '⏳...';
    try {
      const r = await api(`/api/proxies/${encodeURIComponent(testId)}/test`, 'POST');
      toast(`✅ ${r.protocol}: Exit IP ${r.exitIp}${r.colo ? ` (${r.colo})` : ''} · ${r.latencyMs}ms ${r.distinctFromHost ? '(khác IP Gốc)' : '(TRÙNG IP Gốc!)'}`);
    } catch (err) {
      alert(`Test Proxy thất bại: ${err.message}`);
    } finally {
      btn.disabled = false;
      btn.textContent = prevTxt;
    }
    return;
  }
  const delId = ev.target?.dataset?.delPx;
  if (!delId) return;
  try {
    await api(`/api/proxies/${encodeURIComponent(delId)}`, 'DELETE');
    renderProxyListEdit();
  } catch (err) { alert(err.message); }
});

// Update & Exit (Android GitHub APK / Hot JS Update)
async function refreshUpdateStatus(force = false) {
  try {
    const st = await api(`/api/system/update-status${force ? '?force=1' : ''}`);
    const badge = document.getElementById('buildBadge');
    if (badge) {
      badge.dataset.baseText = `Clone Android pages.dev ${st.currentReleaseTag || st.currentVersion || ''} · Multi-WebView`;
      badge.textContent = `${badge.dataset.baseText} · ≤${state.settings?.maxAccountsPerIp || 8}/IP`;
    }
    const btn = document.getElementById('btnUpdateApp');
    if (btn) {
      if (st.hasGithubUpdate) {
        btn.classList.add('success');
        btn.textContent = `🔄 Có bản mới (${st.githubTargetId})!`;
        btn.title = st.githubNotes || 'Bấm để cập nhật từ GitHub';
      } else if (st.githubError) {
        btn.classList.remove('success');
        btn.textContent = '⚠ Lỗi kiểm tra GitHub';
        btn.title = st.githubError;
      } else {
        btn.classList.remove('success');
        btn.textContent = '🔄 Cập nhật GitHub';
        btn.title = 'Kiểm tra và cập nhật phiên bản mới từ GitHub';
      }
    }
    return st;
  } catch { return null; }
}

document.getElementById('btnUpdateApp').onclick = async () => {
  const btn = document.getElementById('btnUpdateApp');
  if (btn) { btn.disabled = true; btn.textContent = '⏳ Đang kiểm tra GitHub...'; }
  try {
    const st = await refreshUpdateStatus(true);
    if (!st || !st.hasGithubUpdate) {
      if (st?.githubError) {
        alert(`Không kiểm tra được bản cập nhật từ GitHub (${st?.currentReleaseTag || st?.currentVersion || 'dev'}).\nLý do: ${st.githubError}`);
      } else {
        alert(`Đang chạy bản mới nhất (${st?.currentReleaseTag || st?.currentVersion || 'dev'}) từ GitHub (${st?.githubRepo || ''}).`);
      }
      return;
    }
    const kindDesc = st.githubSource === 'apk'
      ? `bản APK mới (${st.githubTargetId})`
      : `bản cập nhật JS nóng (${st.githubTargetId}: ${st.githubNotes || ''})`;
    if (!confirm(`Phát hiện ${kindDesc} từ GitHub.\nTải và cài đặt ngay?`)) return;
    const overlay = document.getElementById('updateOverlay');
    const msgEl = document.getElementById('updateOverlayMsg');
    if (overlay) {
      overlay.querySelector('div').textContent = `⬇ Đang tải ${st.githubTargetId} từ GitHub...`;
      if (msgEl) msgEl.textContent = 'Vui lòng chờ quá trình tải hoàn tất.';
      overlay.style.display = 'flex';
    }
    const res = await api('/api/system/apply-update', 'POST', {});
    if (overlay) overlay.style.display = 'none';
    alert(res.message || 'Cập nhật xong!');
  } catch (err) {
    const overlay = document.getElementById('updateOverlay');
    if (overlay) overlay.style.display = 'none';
    alert(err.message);
  } finally {
    if (btn) { btn.disabled = false; refreshUpdateStatus(false); }
  }
};

document.getElementById('btnExitApp').onclick = async () => {
  if (!confirm('Thoát hoàn toàn ứng dụng và đóng tất cả tiến trình WebView để giải phóng 100% RAM?')) return;
  try {
    await api('/api/system/exit-app', 'POST');
  } catch (err) { alert(err.message); }
};

// Live SSE Connection
let sseDisconnectedSince = 0;
function connectEvents() {
  try { if (window.__es) window.__es.close(); } catch {}
  const es = new EventSource('/api/events');
  window.__es = es;
  es.addEventListener('state', (ev) => {
    sseDisconnectedSince = 0;
    try {
      state = JSON.parse(ev.data);
      if (!dirtySettings) draftSettings = cloneJson(state.settings, {});
      scheduleSseRender();
    } catch {}
  });
  es.addEventListener('log', (ev) => {
    try {
      const entry = JSON.parse(ev.data);
      state.logs.push(entry);
      if (state.logs.length > 150) state.logs.shift();
      renderLogs();
    } catch {}
  });
  es.onerror = () => {
    es.close();
    if (!sseDisconnectedSince) sseDisconnectedSince = Date.now();
    const tag = String(document.activeElement?.tagName || '').toUpperCase();
    const isTyping = tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
    if (!isTyping && Date.now() - sseDisconnectedSince >= 45000) {
      location.reload();
      return;
    }
    setTimeout(connectEvents, 2500);
  };
}

let bootRetryTimer = null;
function bootInitialState() {
  api('/api/state').then((s) => {
    state = s;
    resetDraftSettings();
    renderAll({ forceTab: true });
    window.__vlmUiReady = true;
    try { sessionStorage.removeItem('vlm_boot_reload_cnt'); } catch {}
    connectEvents();
    refreshUpdateStatus(false);
    setInterval(() => refreshUpdateStatus(false), 900000);
  }).catch((err) => {
    console.error(err);
    const sb = document.getElementById('statusBarLeft');
    if (sb && !window.__vlmUiReady) sb.textContent = 'Đang kết nối lại dữ liệu…';
    if (!bootRetryTimer) {
      bootRetryTimer = setTimeout(() => { bootRetryTimer = null; bootInitialState(); }, 2500);
    }
  });
}
bootInitialState();

// Chế độ Treo máy tối màn hình toàn App
(function initSleepOverlay() {
  const overlay = document.getElementById('sleepScreenOverlay');
  const card = document.getElementById('sleepCard');
  const clockEl = document.getElementById('sleepClock');
  const statsEl = document.getElementById('sleepStats');
  const btnSleep = document.getElementById('btnSleepScreen');
  const btnWake = document.getElementById('btnWakeScreen');
  if (!overlay || !btnSleep) return;
  let timer = null;
  let lastTapAt = 0;

  function updateSleepView() {
    if (clockEl) clockEl.textContent = new Date().toLocaleTimeString('vi-VN', { hour12: false });
    if (statsEl && state) {
      const accs = state.accounts || [];
      const runningCount = accs.filter((a) => ['RUNNING', 'LOGGING_IN', 'STARTING', 'TRANSFERRING'].includes(a.runtime?.status)).length;
      const q = state.queueSummary || {};
      statsEl.innerHTML = `🌑 Đang treo nền: <b>${runningCount}/${accs.length}</b> tài khoản · Pha <b>${esc(q.phase || 'IDLE')}</b> · Đã xong ngày: <b>${q.farmDoneCount || 0}/${q.totalEnabled || 0}</b>`;
    }
    if (card) {
      const minMark = Math.floor(Date.now() / 60000);
      card.style.transform = `translate(${((minMark * 17) % 24) - 12}px, ${((minMark * 29) % 36) - 18}px)`;
    }
  }
  function setSleepMode(on) {
    overlay.classList.toggle('hidden', !on);
    try { window.__androidNativeUi?.setScreenDimMode(Boolean(on)); } catch {}
    if (on) {
      updateSleepView();
      if (timer) clearInterval(timer);
      timer = setInterval(updateSleepView, 1000);
    } else if (timer) {
      clearInterval(timer);
      timer = null;
    }
  }
  btnSleep.addEventListener('click', () => setSleepMode(true));
  if (btnWake) btnWake.addEventListener('click', (e) => { e.stopPropagation(); setSleepMode(false); });
  overlay.addEventListener('dblclick', () => setSleepMode(false));
  overlay.addEventListener('touchend', (e) => {
    if (e.target === btnWake) return;
    const now = Date.now();
    if (now - lastTapAt < 400) { setSleepMode(false); lastTapAt = 0; } else { lastTapAt = now; }
  });
  document.addEventListener('keydown', (e) => {
    if (!overlay.classList.contains('hidden') && (e.key === 'Escape' || e.key === ' ' || e.key === 'Enter')) {
      setSleepMode(false);
    }
  });
})();
