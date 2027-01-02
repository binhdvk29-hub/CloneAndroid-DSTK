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
let hkmpFilterMode = 'all'; // 'all' | 'craftable'
let hkmpFilterFaction = '';
let hkmpSelectedTarget = '';
let hkmpBusy = false;

const HKMP_FACTION_SETS = [
  { faction: 'Thiếu Lâm phái', sets: [{ grp: 1, name: 'Mộng Long' }, { grp: 2, name: 'Phục Ma' }, { grp: 3, name: 'Tứ Không' }] },
  { faction: 'Thiên Vương Bang', sets: [{ grp: 4, name: 'Hám Thiên' }, { grp: 5, name: 'Kế Nghiệp' }, { grp: 6, name: 'Ngự Long' }] },
  { faction: 'Nga My phái', sets: [{ grp: 7, name: 'Vô Gian' }, { grp: 8, name: 'Vô Ma' }, { grp: 9, name: 'Vô Trần' }] },
  { faction: 'Thúy Yên môn', sets: [{ grp: 10, name: 'Tê Hoàng' }, { grp: 11, name: 'Bích Hải' }] },
  { faction: 'Ngũ Độc Giáo', sets: [{ grp: 12, name: 'U Lung' }, { grp: 13, name: 'Minh Ảo' }, { grp: 14, name: 'Chú Phược' }] },
  { faction: 'Đường Môn', sets: [{ grp: 15, name: 'Băng Hàn' }, { grp: 16, name: 'Thiên Quang' }, { grp: 17, name: 'Sâm Hoang' }, { grp: 18, name: 'Địa Phách' }] },
  { faction: 'Cái Bang', sets: [{ grp: 19, name: 'Đồng Cừu' }, { grp: 20, name: 'Địch Khái' }] },
  { faction: 'Thiên Nhẫn Giáo', sets: [{ grp: 21, name: 'Ma Sát' }, { grp: 22, name: 'Ma Hoàng' }, { grp: 23, name: 'Ma Thị' }] },
  { faction: 'Võ Đang phái', sets: [{ grp: 24, name: 'Lăng Nhạc' }, { grp: 25, name: 'Cập Phong' }] },
  { faction: 'Côn Lôn phái', sets: [{ grp: 26, name: 'Sương Tinh' }, { grp: 27, name: 'Lôi Khung' }, { grp: 28, name: 'Vụ Ảo' }] }
];

function renderHkmpTargetOptionsHtml() {
  return ['<option value="">-- Chọn Phái hoặc Tên Bộ --</option>']
    .concat(HKMP_FACTION_SETS.map((f) => {
      const fVal = `faction:${f.faction}`;
      const fShort = f.faction.replace(/\s+(phái|Bang|Giáo|môn)$/i, '');
      const opts = [`<option value="${esc(fVal)}" ${hkmpSelectedTarget === fVal ? 'selected' : ''}>★ Cả phái ${esc(fShort)} (${f.sets.length} bộ)</option>`]
        .concat(f.sets.map((s) => {
          const sVal = `grp:${s.grp}`;
          return `<option value="${esc(sVal)}" ${hkmpSelectedTarget === sVal ? 'selected' : ''}>• Bộ ${esc(s.name)}</option>`;
        }));
      return `<optgroup label="${esc(f.faction)}">${opts.join('')}</optgroup>`;
    })).join('');
}
try {
  const _params = new URLSearchParams(window.location.search || '');
  const _inspectAcc = (_params.get('inspectAcc') || '').trim();
  const _compact = _params.get('compactSettings') === '1';
  if (_compact && document.body) {
    document.body.classList.add('compact-settings');
  } else if (_compact) {
    document.addEventListener('DOMContentLoaded', () => document.body && document.body.classList.add('compact-settings'));
  }
  if (_inspectAcc) {
    selId = _inspectAcc;
    activeTab = 'auto';
  }
} catch {}
let logFilter = 'SELECTED'; // 'SELECTED' | 'ALL'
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
let lastScrollAt = 0;
let lastTbodyHtml = '';
let sseRenderTimer = null;
let sseRenderPending = false;
let lastRenderAt = 0;
let lastProxyEditSig = '';

const EV_GH_CUTOVER_MS = 1798736400000; // 2027-01-01T00:00:00+07:00
const EV_GH_OPEN_MS = 1798765200000;    // 2027-01-01T08:00:00+07:00
const EV_GH_GATE_END_MS = 1798822800000; // 2027-01-02T00:00:00+07:00
let lastCutoverActive = Date.now() >= EV_GH_CUTOVER_MS;

function isGhCutoverActive() {
  return true;
}

function renderEvSeedGateBanner() {
  const el = document.getElementById('evSeedGateBanner');
  if (el) el.style.display = 'none';
}

if (typeof setInterval === 'function') {
  setInterval(() => {
    const cur = isGhCutoverActive();
    if (cur !== lastCutoverActive) {
      lastCutoverActive = cur;
      renderAll();
    } else if (cur && Date.now() < EV_GH_GATE_END_MS) {
      renderEvSeedGateBanner();
    }
  }, 15000);
}

function isUiClickProtected() {
  return pointerDownActive || activeRowDrag || activeAuditResize || (Date.now() - lastPointerUpAt < 320) || (Date.now() - lastScrollAt < 450);
}

function flushPendingSseRender() {
  if (!sseRenderPending) return;
  if (document.hidden) return;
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
  if (document.hidden) return;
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
document.addEventListener('visibilitychange', () => {
  if (!document.hidden && sseRenderPending) flushPendingSseRender();
});
(function bindScrollTrackers() {
  const attach = () => {
    const onAnyScroll = () => { lastScrollAt = Date.now(); };
    ['listWrap', 'tabBody'].forEach((id) => {
      const el = document.getElementById(id);
      if (el) el.addEventListener('scroll', onAnyScroll, { passive: true });
    });
  };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', attach);
  else attach();
})();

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
  ['vuotai', '⛩️ Vượt Ải'],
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

const DSTK_FARM_MAPS = [
  { zone: 0, alt: 0, name: 'Dược Vương Cốc (Cấp 1–10)' },
  { zone: 1, alt: 0, name: 'Hoa Sơn (Cấp 10–20)' },
  { zone: 1, alt: 1, name: 'Nhạn Đãng sơn (Cấp 10–20)' },
  { zone: 2, alt: 0, name: 'Kiếm Các Tây Bắc (Cấp 20–30)' },
  { zone: 2, alt: 1, name: 'Tần Lăng (Cấp 20–30)' },
  { zone: 2, alt: 2, name: 'Kiếm Các Tây Nam (Cấp 20–30)' },
  { zone: 2, alt: 3, name: 'Vũ Lăng sơn (Cấp 20–30)' },
  { zone: 2, alt: 4, name: 'Kiếm Các Trung Nguyên (Cấp 20–30)' },
  { zone: 2, alt: 5, name: 'La Tiêu sơn (Cấp 20–30)' },
  { zone: 3, alt: 0, name: 'Thục Cương sơn (Cấp 30–40)' },
  { zone: 3, alt: 1, name: 'Phục Ngưu Sơn Đông (Cấp 30–40)' },
  { zone: 3, alt: 2, name: 'Vũ Di sơn (Cấp 30–40)' },
  { zone: 3, alt: 3, name: 'Miêu Lĩnh (Cấp 30–40)' },
  { zone: 3, alt: 4, name: 'Tuyết Báo động tầng 1 (Cấp 30–40)' },
  { zone: 4, alt: 0, name: 'Thanh Thành sơn (Cấp 40–50)' },
  { zone: 4, alt: 1, name: 'Phục Ngưu Sơn Tây (Cấp 40–50)' },
  { zone: 4, alt: 2, name: 'Hoàng Hà Nguyên Đầu (Cấp 40–50)' },
  { zone: 4, alt: 3, name: 'Điểm Thương sơn (Cấp 40–50)' },
  { zone: 5, alt: 0, name: 'Thiên Tâm động (Cấp 50–60)' },
  { zone: 6, alt: 0, name: 'Hoành Sơn Phái (Cấp 60–70)' },
  { zone: 6, alt: 1, name: 'Thanh Loa đảo (Cấp 60–70)' },
  { zone: 6, alt: 2, name: 'Vi sơn đảo (Cấp 60–70)' },
  { zone: 6, alt: 3, name: 'Mạc Bắc Thảo Nguyên (Cấp 60–70)' },
  { zone: 7, alt: 0, name: 'Lâm Du Quan (Cấp 70–80)' },
  { zone: 7, alt: 1, name: 'Sa mạc địa biểu (Cấp 70–80)' },
  { zone: 8, alt: 0, name: 'Chân núi Trường Bạch (Cấp 80–90)' },
  { zone: 8, alt: 1, name: 'Lão Hổ động (Cấp 80–90)' },
  { zone: 9, alt: 0, name: 'Sa Mạc 1 (Cấp 90–100)' },
  { zone: 10, alt: 0, name: 'Sa Mạc 2 (Cấp 100–110)' },
  { zone: 11, alt: 0, name: 'Tiến Cúc động (Cấp 110–120)' },
  { zone: 12, alt: 0, name: 'Khoả Lang động (Cấp 120–130)' },
  { zone: 13, alt: 0, name: 'Sa Mạc 3 (Cấp 130–140)' },
  { zone: 14, alt: 0, name: 'Trường Bạch sơn Nam (Cấp 140–150)' },
  { zone: 15, alt: 0, name: 'Trường Bạch sơn Bắc (Cấp 150–160)' },
  { zone: 16, alt: 0, name: 'Phong Lăng độ (Cấp 160–170)' },
  { zone: 17, alt: 0, name: 'Mạc Cao Quật (Cấp 170–180)' },
  { zone: 18, alt: 0, name: 'Băng Hà động (Cấp 180–190)' },
  { zone: 19, alt: 0, name: 'Dương Trung động (Cấp 190–200)' },
  { zone: 20, alt: 0, name: 'Bến đò Thanh Loan (Cấp 140–160)' }
];

const DSTK_ATTACK_SKILLS = [
  { name: 'Đại Lực Kim Cang Chưởng', label: '150 · Thiếu Lâm · Đại Lực Kim Cang Chưởng (Cận)' },
  { name: 'Vi Đà Hiến Xử', label: '150 · Thiếu Lâm · Vi Đà Hiến Xử (Xa)' },
  { name: 'Tam Giới Quy Thiền', label: '150 · Thiếu Lâm · Tam Giới Quy Thiền (Xa)' },
  { name: 'Hào Hùng Trảm', label: '150 · Thiên Vương · Hào Hùng Trảm (Cận)' },
  { name: 'Tung Hoành Bát Hoang', label: '150 · Thiên Vương · Tung Hoành Bát Hoang (Cận)' },
  { name: 'Bá Vương Tạm Kim', label: '150 · Thiên Vương · Bá Vương Tạm Kim (Cận)' },
  { name: 'Vô Ảnh Xuyên', label: '150 · Đường Môn · Vô Ảnh Xuyên (Xa)' },
  { name: 'Thiết Liên Tứ Sát', label: '150 · Đường Môn · Thiết Liên Tứ Sát (Xa)' },
  { name: 'Càn Khôn Nhất Trịch', label: '150 · Đường Môn · Càn Khôn Nhất Trịch (Xa)' },
  { name: 'Hình Tiêu Cốt Lập', label: '150 · Ngũ Độc · Hình Tiêu Cốt Lập (Xa)' },
  { name: 'U Hồn Phệ Ảnh', label: '150 · Ngũ Độc · U Hồn Phệ Ảnh (Xa)' },
  { name: 'Băng Vũ Lạc Tinh', label: '150 · Nga Mi · Băng Vũ Lạc Tinh (Cận)' },
  { name: 'Kiếm Hoa Vãn Tinh', label: '150 · Nga Mi · Kiếm Hoa Vãn Tinh (Xa)' },
  { name: 'Ngọc Tuyền Tâm Kinh', label: '150 · Nga Mi · Ngọc Tuyền Tâm Kinh (Xa)' },
  { name: 'Băng Tước Hoạt Kỳ', label: '150 · Thúy Yên · Băng Tước Hoạt Kỳ (Xa)' },
  { name: 'Thủy Anh Man Tú', label: '150 · Thúy Yên · Thủy Anh Man Tú (Xa)' },
  { name: 'Thời Thặng Lục Long', label: '150 · Cái Bang · Thời Thặng Lục Long (Xa)' },
  { name: 'Bổng Huýnh Lược Địa', label: '150 · Cái Bang · Bổng Huýnh Lược Địa (Xa)' },
  { name: 'Giang Hải Nộ Lan', label: '150 · Thiên Nhẫn · Giang Hải Nộ Lan (Cận)' },
  { name: 'Tật Hỏa Liệu Nguyên', label: '150 · Thiên Nhẫn · Tật Hỏa Liệu Nguyên (Xa)' },
  { name: 'Tạo Hóa Thái Thanh', label: '150 · Võ Đang · Tạo Hóa Thái Thanh (Xa)' },
  { name: 'Kiếm Thùy Tinh Hà', label: '150 · Võ Đang · Kiếm Thùy Tinh Hà (Xa)' },
  { name: 'Cửu Thiên Cương Phong', label: '150 · Côn Lôn · Cửu Thiên Cương Phong (Xa)' },
  { name: 'Thiên Lôi Chấn Nhạc', label: '150 · Côn Lôn · Thiên Lôi Chấn Nhạc (Xa)' },
  { name: 'Đạt Ma Độ Giang', label: '90 · Thiếu Lâm · Đạt Ma Độ Giang (Cận)' },
  { name: 'Hoành Tảo Thiên Quân', label: '90 · Thiếu Lâm · Hoành Tảo Thiên Quân (Cận)' },
  { name: 'Vô Tướng Trảm', label: '90 · Thiếu Lâm · Vô Tướng Trảm (Xa)' },
  { name: 'Truy Tinh Trục Nguyệt', label: '90 · Thiên Vương · Truy Tinh Trục Nguyệt (Cận)' },
  { name: 'Truy Phong Quyết', label: '90 · Thiên Vương · Truy Phong Quyết (Cận)' },
  { name: 'Phá Thiên Trảm', label: '90 · Thiên Vương · Phá Thiên Trảm (Cận)' },
  { name: 'Bạo Vũ Lê Hoa', label: '90 · Đường Môn · Bạo Vũ Lê Hoa (Xa)' },
  { name: 'Nhiếp Hồn Nguyệt Ảnh', label: '90 · Đường Môn · Nhiếp Hồn Nguyệt Ảnh (Xa)' },
  { name: 'Cửu Cung Phi Tinh', label: '90 · Đường Môn · Cửu Cung Phi Tinh (Xa)' },
  { name: 'Âm Phong Thực Cốt', label: '90 · Ngũ Độc · Âm Phong Thực Cốt (Xa)' },
  { name: 'Huyền Âm Trảm', label: '90 · Ngũ Độc · Huyền Âm Trảm (Xa)' },
  { name: 'Tam Nga Tề Tuyết', label: '90 · Nga Mi · Tam Nga Tề Tuyết (Xa)' },
  { name: 'Phong Sương Toái Ảnh', label: '90 · Nga Mi · Phong Sương Toái Ảnh (Xa)' },
  { name: 'Băng Tung Vô Ảnh', label: '90 · Thúy Yên · Băng Tung Vô Ảnh (Xa)' },
  { name: 'Băng Tâm Tiên Tử', label: '90 · Thúy Yên · Băng Tâm Tiên Tử (Xa)' },
  { name: 'Phi Long Tại Thiên', label: '90 · Cái Bang · Phi Long Tại Thiên (Xa)' },
  { name: 'Thiên Hạ Vô Cẩu', label: '90 · Cái Bang · Thiên Hạ Vô Cẩu (Xa)' },
  { name: 'Vân Long Kích', label: '90 · Thiên Nhẫn · Vân Long Kích (Cận)' },
  { name: 'Thiên Ngoại Lưu Tinh', label: '90 · Thiên Nhẫn · Thiên Ngoại Lưu Tinh (Xa)' },
  { name: 'Nhân Kiếm Hợp Nhất', label: '90 · Võ Đang · Nhân Kiếm Hợp Nhất (Cận)' },
  { name: 'Thiên Địa Vô Cực', label: '90 · Võ Đang · Thiên Địa Vô Cực (Xa)' },
  { name: 'Ngạo Tuyết Tiêu Phong', label: '90 · Côn Lôn · Ngạo Tuyết Tiêu Phong (Xa)' },
  { name: 'Lôi động Cửu Thiên', label: '90 · Côn Lôn · Lôi động Cửu Thiên (Xa)' }
];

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
  'con luan': { abbr: 'CL', label: 'Côn Lôn', style: 'ranged' }
};

function abbrSkillName(name) {
  const clean = String(name || '').trim();
  if (!clean) return '';
  const words = clean.split(/[\s\-_/·]+/).filter(Boolean);
  if (!words.length) return '';
  if (words.length === 1) return words[0].slice(0, 4).toUpperCase();
  return words.map((w) => {
    const ch = w[0] || '';
    if (ch === 'đ' || ch === 'Đ') return 'Đ';
    return ch.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toUpperCase();
  }).join('');
}

const BOGUS_CHAR_NAMES_VN = new Set([
  'vo lam idle', 'thieu lam phai', 'thieu lam', 'thien vuong bang', 'thien vuong',
  'duong mon', 'ngu doc giao', 'ngu doc', 'nga mi phai', 'nga mi',
  'thuy yen mon', 'thuy yen', 'cai bang', 'thien nhan giao', 'thien nhan',
  'vo dang phai', 'vo dang', 'con lon phai', 'con lon'
]);

function isBogusSectCharName(raw) {
  const f = normDnl(raw).replace(/[^a-z0-9\s]/g, ' ').replace(/\s+/g, ' ').trim();
  return !f || BOGUS_CHAR_NAMES_VN.has(f);
}

function formatVnSectBadge(acc, rt = {}) {
  const tel = rt.telemetry || {};
  const rawShort = String(rt.sectShort || acc?.sectShort || tel.sectShort || '').trim();
  const rawName = String(rt.sectName || acc?.sectName || tel.sectName || '').trim();
  const rawSkill = String(rt.mainSkill || acc?.mainSkill || tel.mainSkill || acc?.autoConfig?.mainSkillName || '').trim();
  const foldS = (x) => normDnl(x).replace(/[^a-z0-9\s]/g, ' ').replace(/\s+/g, ' ').trim();
  const fSect = foldS(rawName);
  const fSectBase = fSect.replace(/\s+(phai|giao|bang|mon)$/, '').trim();
  const meta = SECT_ABBR_VN[fSect] || SECT_ABBR_VN[fSectBase] || SECT_ABBR_VN[foldS(rawShort.split('-')[0] || '')] || null;
  const skillAbbr = abbrSkillName(rawSkill);
  let badge = rawShort;
  if (meta) {
    const oldSkPart = rawShort.includes('-') ? rawShort.split('-').slice(1).join('-').trim() : '';
    const finalSk = skillAbbr || oldSkPart;
    badge = finalSk ? `${meta.abbr}-${finalSk}` : meta.abbr;
  } else if (skillAbbr) {
    badge = skillAbbr;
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
  if (st === 'RUNNING') return { dot: 'g', cls: 'st-g', label: 'Ẩn', fullLabel: 'Chạy ngầm · đang hoạt động' };
  if (st === 'PAUSED_VISIBLE') return { dot: 'p', cls: 'st-p', label: 'Xem', fullLabel: 'Đang mở game' };
  if (st === 'TRANSFERRING') return { dot: 'b', cls: 'st-b', label: 'Thư', fullLabel: 'Đang dồn Thư' };
  if (st === 'STARTING' || st === 'LOGGING_IN') return { dot: 'r', cls: 'st-r', label: 'Vào…', fullLabel: 'Đang vào game…' };
  if (st === 'ERROR') return { dot: 'r', cls: 'st-r', label: 'Lỗi', fullLabel: 'Lỗi' };
  if (rt && rt.error) return { dot: 'r', cls: 'st-r', label: 'Lỗi', fullLabel: `Lỗi: ${rt.error}` };
  if (rt && rt.manualPaused) return { dot: 'y', cls: 'st-y', label: '⏸ Tay', fullLabel: 'Dừng thủ công — bấm Chạy để tiếp tục' };
  return { dot: '', cls: '', label: 'Dừng', fullLabel: 'Tạm dừng' };
}

function formatShortAction(rawAction, rt = {}, tel = {}) {
  const raw = String(rawAction || '').trim();
  const low = raw.toLowerCase();
  const upper = raw.toUpperCase();
  if (!raw) {
    if (tel.inVuotAi) return Number(tel.vuotAiStage) > 0 ? `VA ${tel.vuotAiStage}/29` : 'VA · Chờ';
    if (tel.inWorldBossArena) return 'HK';
    if (tel.inTower) return 'LT';
    if (rt.error) {
      const err = String(rt.error).trim();
      return `Lỗi: ${err.length > 26 ? `${err.slice(0, 25)}…` : err}`;
    }
    return '—';
  }
  if (upper === 'OFFLINE') return '—';
  if (upper === 'QUEUED') return 'Chờ ca';
  if (upper === 'LAUNCHING_TAB' || upper === 'NAVIGATING') return 'Tải…';
  if (upper === 'VISIBLE_INSPECT') return 'Xem';
  if (low.includes('tranh phiên')) return 'Tranh phiên';
  if (low.includes('đang tải tài nguyên') || low.includes('tải tài nguyên') || low.includes('thử tải lại') || low.includes('lỗi tải game') || low.includes('bỏ qua file kẹt')) return 'Tải…';
  if (low.includes('đang tự đăng nhập') || low.includes('đăng nhập lại') || low.includes('vào nhân vật') || low.includes('chờ tải lại phiên') || low.includes('phiên kết thúc') || low.includes('chờ thử lại đăng nhập') || low.includes('máy chủ bận')) return 'ĐN…';
  if (low.includes('khóa giao dịch') || low.includes('chờ máy chủ xác nhận') || low.includes('chờ mở khóa lưu')) return 'Chờ GD';
  if (low.includes('boss hoàng kim') || low.includes('thế giới') || tel.inWorldBossArena) return 'HK';
  if (low.includes('vượt ải') || tel.inVuotAi) {
    const st = Number(tel.vuotAiStage) || (raw.match(/(\d+)\s*\/\s*29/) ? Number(RegExp.$1) : 0);
    return st > 0 ? `VA ${st}/29` : 'VA · Chờ';
  }
  if (low.includes('đợi 8h gieo cây')) {
    return low.includes('rút khỏi tháp') ? '⏳ Rời LT · Gieo cây' : '⏳ Chờ 8h Gieo cây';
  }
  if (low.includes('hộp đông sơn')) {
    const hm = raw.match(/#(\d+)/);
    return hm ? `🪙 Hộp ĐS #${hm[1]}` : '🪙 Hộp ĐS';
  }
  if (low.includes('hái quả') || low.includes('linh thạch') || low.includes('giang hồ lệnh') || low.includes('nâng cấp cây')) {
    if (low.includes('nâng cấp')) return '🌳 EV · Nâng cây';
    if (low.includes('giang hồ lệnh') || low.includes('nhiệm vụ')) return '🌳 EV · NV';
    return '🌳 EV · Hái Quả';
  }
  if (low.includes('trùm hoàng kim')) {
    const gm = raw.match(/(\d+\/\d+)/);
    return gm ? `👑 Trùm HK ${gm[1]}` : '👑 Trùm HK';
  }
  if (low.includes('đổi') && low.includes('bộ hkc')) {
    const bm = raw.match(/(\d+)\s*bộ/i);
    return bm ? `👑 Đổi ${bm[1]} bộ HKC` : '👑 Đổi HKC';
  }
  if (low.includes('về biện kinh') || low.includes('ở biện kinh') || low.includes('rời biện kinh')) {
    if (low.includes('rời biện kinh')) {
      if (low.includes('leo tháp')) return 'BK → LT';
      if (low.includes('dã tẩu')) return 'BK → DT';
      if (low.includes('luyện công')) return 'BK → LC';
    }
    if (low.includes('đổi bộ hkc')) return '🏙️ BK · Đổi HKC';
    if (low.includes('hộp đông sơn')) return '🏙️ BK · Hộp ĐS';
    if (low.includes('bán đồ')) return '🏙️ BK · Bán đồ';
    if (low.includes('thư') || low.includes('hkmp')) return '🏙️ BK · Thư/HKMP';
    if (low.includes('buff')) return '🏙️ BK · Buff';
    if (low.includes('mở thưởng')) return '🏙️ BK · Quà';
    return '🏙️ Biện Kinh';
  }
  if (low.includes('đo bãi')) {
    const bm = raw.match(/Đo bãi\s*(\d+\/\d+)\s*\((Map\s*\d+)/i);
    return bm ? `Đo ${bm[1]} (${bm[2]})` : 'Đo bãi';
  }
  if (low.includes('nghỉ kẹt tháp')) {
    const mm = raw.match(/(\d+p)/i);
    if (low.includes('sát thủ')) return `ST (Nghỉ LT${mm ? ` ${mm[1]}` : ''})`;
    return `Nghỉ LT${mm ? ` (${mm[1]})` : ''}`;
  }
  if (low.includes('rút khỏi tháp') || low.includes('rời tháp')) {
    if (low.includes('sát thủ')) return 'Rời LT → ST';
    if (low.includes('boss tuần')) return 'Rời LT → BT';
    if (low.includes('dã tẩu')) return 'Rời LT → DT';
    if (low.includes('knb')) return 'Rời LT → KNB';
    const mm = raw.match(/(\d+p)/i);
    return mm ? `Rời LT (${mm[1]})` : 'Rời LT';
  }
  if (low.includes('chuyển luyện công')) return 'LC';
  if (low.includes('luyện công') || low.includes('chọn map') || low.includes('quanh điểm')) {
    const mapColon = raw.match(/:\s*([^)·]+)/);
    if (mapColon && mapColon[1]) return `LC · ${mapColon[1].trim()}`;
    const mapParen = raw.match(/\(([^)]+)\)/);
    if (mapParen && mapParen[1]) {
      const inside = mapParen[1].trim();
      if (!/tự đổi|bãi tối ưu/i.test(inside)) return `LC · ${inside}`;
      const mz = inside.match(/Map\s*\d+/i);
      if (mz) return `LC · ${mz[0]}`;
    }
    return 'LC';
  }
  if ((low.includes('leo tháp') || low.includes('trong tháp') || (low.includes('tháp') && !low.includes('nghỉ kẹt') && !low.includes('nghỉ tháp') && !low.includes('đủ '))) && !low.includes('luyện công')) return 'LT';
  if (low.includes('boss tuần')) {
    if (low.includes('rương')) return 'BT · Rương';
    const bm = raw.match(/(\d+\/\d+)/);
    return bm ? `BT ${bm[1]}` : 'BT';
  }
  if (low.includes('phó bản')) return 'PB';
  if (low.includes('phong lăng độ') || low.includes('lên thuyền') || low.includes('đi thuyền')) {
    const lm = raw.match(/còn\s*(\d+)/i);
    return lm ? `PLD (${lm[1]})` : 'PLD';
  }
  if (low.includes('sát thủ')) {
    const lb = raw.match(/(?:lệnh bài|lb)[:\s]*(\d+)/i);
    return lb ? `ST (LB:${lb[1]})` : 'ST';
  }
  if (low.includes('chờ giờ dã tẩu')) {
    const tm = raw.match(/(\d{1,2}:\d{2})/);
    return tm ? `Chờ DT ${tm[1]}` : 'Chờ DT';
  }
  if (low.includes('lbdt') || low.includes('lệnh bài dã tẩu') || low.includes('lb hoàn thành')) {
    if (low.includes('mua')) return 'Mua LBDT';
    if (low.includes('dùng') || low.includes('chưa dùng')) return low.includes('chưa') ? 'Chờ LBDT' : 'Dùng LBDT';
    return 'LBDT';
  }
  if (low.includes('dã tẩu')) {
    const qm = raw.match(/(\d+\/\d+)/);
    return qm ? `DT ${qm[1]}` : 'DT';
  }
  if (low.includes('knb') && low.includes('đổi')) {
    const km = raw.match(/\+?\d+\s*KNB/i);
    return km ? `KNB (${km[0]})` : 'KNB';
  }
  if ((low.includes('nhận') && low.includes('thư')) || low.includes('dồn thư')) return 'Thư';
  if (low.includes('ở thành') || low.includes('rời thành')) {
    if (low.includes('sát thủ')) return 'Thành → ST';
    if (low.includes('bãi')) return 'Thành → LC';
    return 'Thành';
  }
  if (low.includes('điểm danh') || low.includes('mốc cấp') || low.includes('hồng bao') || low.includes('phúc duyên') || low.includes('thành tựu') || low.includes('phần thưởng')) return 'Quà';
  if (low.includes('sẵn sàng')) return 'Sẵn sàng';
  if (tel.inTower) return 'LT';
  if (raw.length > 26) return `${raw.slice(0, 25)}…`;
  return raw;
}

function isPairDone(val) {
  const m = String(val || '').match(/(\d+)\s*\/\s*(\d+)/);
  return Boolean(m && Number(m[2]) > 0 && Number(m[1]) >= Number(m[2]));
}

function buildActivitySummary(acc) {
  const rt = acc.runtime || {};
  const tel = rt.telemetry || {};
  const vnDate = state.queueSummary?.vnDate || '';
  const isDoneToday = Boolean(vnDate && acc.dailyProgress?.farmDoneDate === vnDate);
  const wantsTower = Boolean(acc.autoConfig?.thapNeDon || acc.autoConfig?.afterDailyMode === 'tower' || (acc.autoConfig?.afterDailyEnabled && acc.autoConfig?.thap && !acc.autoConfig?.afterDailyFarm));

  const tags = [];
  if (rt.proxyDead) tags.push(`<span class="badge-mini err">🚫 Proxy</span>`);
  if (rt.stallAlert) tags.push(`<span class="badge-mini warn">⏳ Gỡ kẹt</span>`);
  if (rt.status === 'STOPPED' && rt.manualPaused) tags.push(`<span class="badge-mini warn">⏸ Tay</span>`);
  if (isDoneToday) tags.push(`<span class="badge-mini ok ok-dot">✓</span>`);
  const expH = Number(rt.expPerHour || tel.expPerHour || 0);
  if (rt.status === 'RUNNING' && expH > 0) {
    const expTxt = expH >= 1e6 ? `${(expH / 1e6).toFixed(1)}M/h` : (expH >= 1e3 ? `${(expH / 1e3).toFixed(1)}K/h` : `${expH}/h`);
    tags.push(`<span class="badge-mini ok">⚡${expTxt}</span>`);
  }
  if (rt.status === 'RUNNING' && tel.blackScreenOn === true) {
    tags.push(`<span class="badge-mini info">🌑</span>`);
  }
  const liveFpm = (typeof rt.towerLiveFpm === 'number' && rt.towerLiveFpm >= 0) ? rt.towerLiveFpm : Number(acc.dailyProgress?.towerSpeedFpm || 0);
  const absFloor = Math.max(
    Number(rt.towerAbsFloor || 0),
    Number(acc.dailyProgress?.towerAbsFloor || 0),
    Number(tel.towerBest || 0),
    Number(tel.towerFloor || 0)
  );
  const todayFloor = (typeof rt.towerLatestFloor === 'number' && rt.towerLatestFloor >= 0)
    ? rt.towerLatestFloor
    : Number(acc.dailyProgress?.towerFloorToday || 0);
  const startFloor = Number(acc.dailyProgress?.towerStartFloorToday ?? rt.towerStartFloorToday ?? -1);
  if (wantsTower || absFloor > 0 || todayFloor > 0) {
    tags.push(`<span class="badge-mini info">🗼${absFloor}${todayFloor > 0 ? `(+${todayFloor})` : ''}</span>`);
  }

  const rawAct = String(rt.actionStatus || rt.phase || '').trim();
  const shortAct = formatShortAction(rawAct, rt, tel);
  const tipLines = [];
  if (rawAct) tipLines.push(`Đang chạy: ${rawAct}`);
  if (rt.error) tipLines.push(`Lỗi: ${rt.error}`);
  if (rt.stallAlert) tipLines.push(`Cảnh báo: ${rt.stallAlert}`);

  const progressLines = [];
  if (isDoneToday) progressLines.push('✓ Đã xong hoạt động ngày');
  if (tel.daTauQuest) progressLines.push(`${isPairDone(tel.daTauQuest) ? '✓' : '•'} DT: ${tel.daTauQuest}`);
  const pbVal = tel.pbSummary || (typeof tel.pbDone === 'boolean' ? (tel.pbDone ? 'Xong' : 'Chưa') : '');
  if (pbVal) progressLines.push(`${/xong/i.test(pbVal) ? '✓' : '•'} PB: ${pbVal}`);
  if (tel.knbSummary) progressLines.push(`${isPairDone(tel.knbSummary) ? '✓' : '•'} KNB: ${tel.knbSummary}`);
  if (tel.daiHongBao) progressLines.push(`• ĐHB: ${tel.daiHongBao}`);
  if (acc.autoConfig?.doAssassinBoat && tel.stSummary) progressLines.push(`• ST: ${tel.stSummary}`);
  if (acc.autoConfig?.wb && tel.wbSummary) progressLines.push(`• BT: ${tel.wbSummary}`);
  if (tel.bossHoangKim) progressLines.push(`• HK: ${tel.bossHoangKim}`);
  if (absFloor > 0 || todayFloor > 0) {
    const tLim = Math.max(0, Math.floor(Number(acc.autoConfig?.towerDailyLimit ?? 2000) || 0));
    const limTxt = tLim > 0 ? `/${tLim}` : '';
    progressLines.push(`• Tháp: Tầng ${absFloor}${todayFloor > 0 ? ` (+${todayFloor}${limTxt} hôm nay)` : ''}${startFloor >= 0 ? ` · mốc ${startFloor}` : ''}${liveFpm > 0 ? ` · ${liveFpm} t/p` : ''}`);
  }
  if (rt.horseSummary && rt.horseSummary.total > 0) {
    progressLines.push(`• Mã Trường: 🐎 ${rt.horseSummary.owned}/${rt.horseSummary.total} (+${rt.horseSummary.hpPct}% HP · +${rt.horseSummary.xpPct}% EXP)`);
  }
  if (expH > 0) progressLines.push(`• EXP/h: ${expH.toLocaleString('vi-VN')}`);
  if (progressLines.length > 0) {
    if (tipLines.length > 0) tipLines.push('— Tiến độ hôm nay —');
    tipLines.push(...progressLines);
  }
  const tipText = tipLines.join('\n') || shortAct;
  return {
    html: `${tags.join('')}${esc(shortAct)}`,
    title: tipText
  };
}

function renderTableAndSummary() {
  if (activeRowDrag) return;
  const accounts = state.accounts || [];
  const vnDate = state.queueSummary?.vnDate || '';
  const listWrap = document.getElementById('listWrap');
  const prevScrollTop = listWrap ? listWrap.scrollTop : 0;
  const prevScrollLeft = listWrap ? listWrap.scrollLeft : 0;

  getSelectedAccount();
  const savedIdxMap = new Map(accounts.map((a, i) => [a.id, i]));
  const isOnlineStatus = (st) => ['RUNNING', 'LOGGING_IN', 'STARTING', 'TRANSFERRING', 'PAUSED_VISIBLE'].includes(st);
  const getAccLvl = (a) => Number(a.runtime?.telemetry?.level || a.runtime?.lvl || a.runtime?.level || a.dailyProgress?.lastLevel || 0);
  const hasAnyLvl = accounts.some((a) => getAccLvl(a) > 0);
  const displayAccounts = [...accounts].sort((a, b) => {
    if (pinRunningTop) {
      const oa = isOnlineStatus(a.runtime?.status) ? 0 : 1;
      const ob = isOnlineStatus(b.runtime?.status) ? 0 : 1;
      if (oa !== ob) return oa - ob;
    }
    if (hasAnyLvl) {
      const la = getAccLvl(a);
      const lb = getAccLvl(b);
      if (lb !== la) return lb - la;
    }
    return (savedIdxMap.get(a.id) ?? 0) - (savedIdxMap.get(b.id) ?? 0);
  });

  const pxMap = new Map((state.proxyGroups || []).map((g) => [g.id, g]));
  const tbody = document.getElementById('accountsTbody');
  let nextRowsHtml = '';
  if (accounts.length === 0) {
    nextRowsHtml = `<tr><td colspan="10" style="text-align:center;color:#777;padding:18px;">Chưa có tài khoản nào — bấm <b>＋ Thêm</b> hoặc <b>📋 Nhập nhiều</b> để thêm dàn acc.</td></tr>`;
  } else {
    nextRowsHtml = displayAccounts.map((acc) => {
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
      const displayName = (acc.charName && !isBogusSectCharName(acc.charName)) ? acc.charName : acc.username;
      const lvNum = Number(rt.telemetry?.level || rt.level || rt.cap || 0);
      const lvBadge = lvNum > 0
        ? ` <span class="tag-lv" style="background:#eef4ff;color:#1d4ed8;border:1px solid #bfdbfe;border-radius:3px;padding:0 4px;font-size:10px;font-weight:600;margin-left:2px;">Lv.${lvNum}</span>`
        : '';
      const sectMetaVn = formatVnSectBadge(acc, rt);
      const sectShort = sectMetaVn.badge;
      const sectFullTitle = [sectMetaVn.sectName, sectMetaVn.mainSkill].filter(Boolean).join(' - ');
      const sectParen = sectShort ? ` <span class="tag-sect">(${esc(sectShort)})</span>` : '';
      const keepPin = acc.keepRunningAfterDaily ? ' 📌' : '';
      const transferTarget = acc.transferConfig?.targetMainCharName ? `Dồn → ${acc.transferConfig.targetMainCharName}` : '';
      const nameTip = [`Tài khoản: ${acc.username}`, sectFullTitle ? `Phái/Chiêu: ${sectFullTitle}` : '', transferTarget, 'Chạm đúp vào tên để mở xem game'].filter(Boolean).join('\n');

      const knbTodayRow = acc.stats?.dailyDate === vnDate ? (Number(acc.stats?.knbSentToday) || 0) : 0;
      const itemsTodayRow = acc.stats?.dailyDate === vnDate ? (Number(acc.stats?.itemsSentToday) || 0) : 0;
      const isCaptain = (state.proxyGroups || []).some((g) => g.captainAccountId && g.captainAccountId === acc.id);
      const captainBadge = isCaptain ? '<span class="tag-sect" title="Đội trưởng nhóm Proxy (Trung gian nhận thư)">👑 ĐT</span>' : '';
      const stTip = rt.error ? `Lỗi: ${rt.error}` : st.fullLabel;
      return `<tr class="${rowCls}" data-acc-id="${esc(acc.id)}">
        <td class="c"><input type="checkbox" data-act="toggle-enabled" data-id="${esc(acc.id)}" ${acc.enabled ? 'checked' : ''} title="Bật/tắt chạy tự động" /></td>
        <td><span class="drag-grip" title="Kéo thả để sắp xếp thứ tự">⋮⋮</span>${savedIdx + 1}</td>
        <td class="col-name" data-tip="${esc(nameTip)}">${acc.role === 'MAIN' ? '<span class="tag-main">MAIN</span>' : ''}${captainBadge}<span class="dot ${st.dot}"></span><span class="acc-char-link">${esc(displayName)}</span>${sectParen}${lvBadge}</td>
        <td title="${esc(ipName)}">${esc(ipName)}${slotTag}${keepPin}</td>
        <td class="${rt.error ? 'st-r' : st.cls}" data-tip="${esc(stTip)}">${rt.error ? 'Lỗi' : esc(st.label)} <button type="button" class="sm" data-act="reload-acc" data-id="${esc(acc.id)}" title="Reload nhân vật này" style="padding:1px 4px;margin-left:3px;font-size:10px;line-height:1.1;">🔄</button></td>
        <td class="n">${fmtNum(rt.knb)}</td>
        <td class="n">${rt.gold ? `${fmtNum(rt.gold)}v` : '0'}</td>
        <td data-tip="${esc(actInfo.title)}">${actInfo.html}</td>
        <td class="n" title="Hôm nay: ${fmtNum(knbTodayRow)} KNB (+${itemsTodayRow} đồ) · Tổng tích lũy: ${fmtNum(acc.stats?.totalKnbSent || 0)} KNB (${acc.stats?.totalItemsSent || 0} đồ · ${acc.stats?.totalTransfers || 0} lần)">${knbTodayRow > 0 ? fmtNum(knbTodayRow) : '–'}</td>
        <td class="n">${rt.heapMb ? `${rt.heapMb} MB` : '–'}</td>
      </tr>`;
    }).join('');
  }
  if (nextRowsHtml !== lastTbodyHtml) {
    lastTbodyHtml = nextRowsHtml;
    tbody.innerHTML = nextRowsHtml;
  }
  if (listWrap) {
    listWrap.scrollTop = prevScrollTop;
    listWrap.scrollLeft = prevScrollLeft;
  }

  const selAcc = getSelectedAccount();
  const selRt = selAcc?.runtime || {};
  const selOnline = ['RUNNING', 'LOGGING_IN', 'STARTING', 'TRANSFERRING', 'PAUSED_VISIBLE'].includes(selRt.status);
  const bStart = document.getElementById('btnRowStart');
  const bReload = document.getElementById('btnRowReload');
  const bStop = document.getElementById('btnRowStop');
  const bTr = document.getElementById('btnRowTransfer');
  if (bStart) bStart.disabled = !selAcc || selOnline;
  if (bReload) bReload.disabled = !selAcc;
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
  const scaleTag = qSum.smartScaleActive ? ' · <b>[4↔8]</b>' : '';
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
  renderEvSeedGateBanner();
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
      ac.enabled = Boolean(ac.on);
      ck('aQua', 'doDailyGifts'); ac.qua = ac.doDailyGifts;
      ck('aDt', 'doQuestHelper'); ac.dt = ac.doQuestHelper;
      ck('aDtSched', 'daTauScheduleEnabled');
      const dtSchedTimeEl = document.getElementById('aDtSchedTime');
      if (dtSchedTimeEl) {
        const tv = String(dtSchedTimeEl.value || '08:00').trim();
        ac.daTauScheduleTime = /^([01]\d|2[0-3]):([0-5]\d)$/.test(tv) ? tv : '08:00';
      }
      if (ac.daTauScheduleEnabled) {
        ac.doQuestHelper = false;
        ac.dt = false;
      }
      ck('aUseLdt', 'autoUseLdt');
      ck('aLdtMua', 'autoBuyLdt'); ac.ldtMua = ac.autoBuyLdt;
      ck('aFinishStuckDt', 'autoFinishStuckDt');
      ck('aSt', 'doAssassinBoat'); ac.st = ac.doAssassinBoat;
      const satLimEl = document.getElementById('aSatDailyLimit');
      if (satLimEl) ac.satDailyLimit = Number(satLimEl.value) === 40 ? 40 : 20;
      ck('aPb', 'doDungeon'); ac.pb = ac.doDungeon;
      ck('aWb', 'doWeeklyBoss'); ac.wb = ac.doWeeklyBoss;
      ck('aWbHk', 'doWorldBossHk');
      ck('aFieldGb', 'doFieldGoldBoss');
      ck('aDungDhb', 'autoRewards'); ac.dungDaiHongBao = ac.autoRewards;
      ck('aClaimMail', 'autoClaimMail');
      ck('aTtl', 'autoUseTt'); ac.ttl = ac.autoUseTt;
      ck('aTtlMua', 'autoBuyTt'); ac.ttlMua = ac.autoBuyTt;
      ck('aTt2', 'autoUseTtsp'); ac.tt2 = ac.autoUseTtsp;
      ck('aTt2Mua', 'autoBuyTtsp'); ac.tt2Mua = ac.autoBuyTtsp;
      ck('aQht', 'autoUseQht'); ac.qht = ac.autoUseQht;
      ck('aQhtMua', 'autoBuyQht'); ac.qhtMua = ac.autoBuyQht;
      ac.autoSellTown = false; ac.autoSellJunk = false;
      ck('aEnsureCombat', 'ensureAutoCombat');
      const autoCloseCk = document.getElementById('aAutoCloseIdle');
      const autoCloseSecEl = document.getElementById('aAutoCloseIdleSec');
      if (autoCloseCk && autoCloseSecEl) {
        const secVal = Math.max(0, Math.min(3600, Math.floor(Number(autoCloseSecEl.value) || 0)));
        ac.autoCloseIdleSec = autoCloseCk.checked ? (secVal > 0 ? secVal : 300) : 0;
      }
      ck('aAntiLag', 'antiLagCorner');
      ck('aEvDongSon', 'evDongSonEnabled');
      const dsMaxEl = document.getElementById('aEvDongSonMaxBoxes');
      if (dsMaxEl) ac.evDongSonMaxBoxes = Math.max(1, Math.min(8, Number(dsMaxEl.value) || 8));
      ck('aTkcEnabled', 'tkcEnabled');
      ck('aTkcAutoEnter', 'tkcAutoEnter');
      ck('aTkcAutoBuy', 'tkcAutoBuy');
      ck('aTkcStopWeek', 'tkcStopAfterWeekGoal');
      const tkcMaxEl = document.getElementById('aTkcMaxTickets');
      if (tkcMaxEl) ac.tkcMaxTicketsPerDay = Math.max(1, Math.min(10, Math.floor(Number(tkcMaxEl.value) || 1)));
      const tkcKnbEl = document.getElementById('aTkcMinKnbKeep');
      if (tkcKnbEl) ac.tkcMinKnbKeep = Math.max(0, Math.min(1000000, Math.floor(Number(tkcKnbEl.value) ?? 500)));
      ck('aEvGhHarvest', 'evGhHarvestEnabled');
      ck('aEvGhAutoPlant', 'evGhAutoPlant');
      const ghModeEl = document.getElementById('aEvGhHarvestMode');
      if (ghModeEl) ac.evGhHarvestMode = ghModeEl.value === 'knb' ? 'knb' : 'free';
      ck('aEvGhWaitFull', 'evGhFreeWaitFull');
      ck('aEvGhFallbackFree', 'evGhKnbFallbackFree');
      ck('aEvGhTasks', 'evGhAutoTasks');
      ck('aAutoSellMarketShards', 'autoSellMarketShards');
      ck('aEvGhUpgrade', 'evGhAutoUpgrade');
      ck('aEvGhUpgradeRare', 'evGhUpgradeUseRare');
      const ghTierEls = document.querySelectorAll('.aEvGhTierCk');
      if (ghTierEls.length > 0) {
        ac.evGhKnbTiers = Array.from(ghTierEls).filter((el) => el.checked).map((el) => Number(el.value)).filter((n) => n > 0);
      }
      const ghShardEl = document.getElementById('aEvGhShard');
      if (ghShardEl) ac.evGhKnbShard = String(ghShardEl.value || '').trim();
      const slotEl = document.getElementById('aCharSlot');
      if (slotEl) ac.characterSlot = Math.max(0, Math.min(2, Number(slotEl.value || 0)));
      const useLdtQtyEl = document.getElementById('aUseLdtQty');
      if (useLdtQtyEl) ac.useQtyLdt = Math.max(0, Math.min(100, Math.floor(Number(useLdtQtyEl.value || 0))));
      const ldtQtyEl = document.getElementById('aLdtQty');
      if (ldtQtyEl) ac.buyQtyLdt = Math.max(0, Math.min(100, Math.floor(Number(ldtQtyEl.value || 0))));
      const knbEl = document.getElementById('aKnbMua');
      if (knbEl) { ac.autoBuyKnbQty = Math.max(0, Math.min(1000, Math.floor(Number(knbEl.value || 0)))); ac.knbMua = ac.autoBuyKnbQty; }
      const qTt = document.getElementById('aQtyTt'); if (qTt) ac.buyQtyTt = Math.max(1, Math.min(100, Math.floor(Number(qTt.value || 1))));
      const qTt2 = document.getElementById('aQtyTt2'); if (qTt2) ac.buyQtyTtsp = Math.max(1, Math.min(100, Math.floor(Number(qTt2.value || 1))));
      const qQht = document.getElementById('aQtyQht'); if (qQht) ac.buyQtyQht = Math.max(1, Math.min(100, Math.floor(Number(qQht.value || 1))));
      const prioEl = document.getElementById('aTgtPrio'); if (prioEl) ac.targetPriority = prioEl.value || 'near';
      const lagSecEl = document.getElementById('aAntiLagSec'); if (lagSecEl) ac.antiLagDelaySec = Math.max(5, Math.min(120, Math.floor(Number(lagSecEl.value || 12))));
      const afterEl = document.getElementById('aAfterAction');
      if (afterEl) {
        ac.afterDailyMode = afterEl.value === 'TOWER' ? 'tower' : 'farm';
        ac.afterDailyEnabled = true;
        ac.afterDailyFarm = ac.afterDailyMode === 'farm';
        ac.thap = ac.afterDailyMode === 'tower';
      }
      const fmEl = document.getElementById('aFarmMap');
      if (fmEl) {
        if (fmEl.value === '__SMART__') {
          ac.farmSmartMap = true;
          ac.farmAutoByLevel = false;
          ac.farmMap = '__SMART__';
        } else if (fmEl.value === '__AUTO__') {
          ac.farmSmartMap = false;
          ac.farmAutoByLevel = true;
          ac.farmMap = '__AUTO__';
        } else if (fmEl.value.includes(':')) {
          ac.farmSmartMap = false;
          ac.farmAutoByLevel = false;
          const [z, a] = fmEl.value.split(':').map((n) => Math.max(0, Number(n) || 0));
          ac.farmZone = z;
          ac.farmAlt = a;
          const foundMap = DSTK_FARM_MAPS.find((m) => m.zone === z && m.alt === a);
          if (foundMap) ac.farmMap = foundMap.name;
        }
      }
      const fbEl = document.getElementById('aFarmBenchmark');
      if (fbEl) ac.farmBenchmark = Boolean(fbEl.checked);
    } else if (activeTab === 'mail') {
      const el = (id) => document.getElementById(id);
      if (el('tAutoClaimMail')) ac.autoClaimMail = Boolean(el('tAutoClaimMail').checked);
      if (el('tEnabled')) tc.enabled = Boolean(el('tEnabled').checked);
      if (el('tRouteMode')) tc.routeMode = el('tRouteMode').value === 'PROXY_CAPTAIN' ? 'PROXY_CAPTAIN' : 'DIRECT_MAIN';
      if (el('tCaptainAutoForward')) tc.captainAutoForward = Boolean(el('tCaptainAutoForward').checked);
      if (el('tHumanize')) tc.humanizeTransfer = Boolean(el('tHumanize').checked);
      if (el('tAfterDaily')) tc.transferAfterDaily = Boolean(el('tAfterDaily').checked);
      if (el('tMainName')) tc.targetMainCharName = el('tMainName').value.trim();
      if (el('tInterval')) tc.intervalMinutes = Math.max(10, Number(el('tInterval').value || 60));
      if (el('tKeepKnb')) tc.keepKnb = Math.max(0, Number(el('tKeepKnb').value || 0));
      if (el('tThresholdKnb')) tc.sendKnbThreshold = Math.max(0, Number(el('tThresholdKnb').value || 0));
      const catBoxes = document.querySelectorAll('.tCat');
      if (catBoxes.length > 0) {
        tc.categories = Array.from(catBoxes).filter((c) => c.checked).map((c) => c.value);
      }
      const exGoldOnEl = document.getElementById('aAutoExchangeGoldSets');
      if (exGoldOnEl) ac.autoExchangeGoldSets = Boolean(exGoldOnEl.checked);
      const exGoldEls = document.querySelectorAll('.aExchangeGoldSet');
      if (exGoldEls.length > 0) {
        ac.exchangeGoldSets = Array.from(exGoldEls).filter((c) => c.checked).map((c) => c.value);
      }
      ac.sellSharedGoldSets = [];
      if (!draftSettings) resetDraftSettings();
      if (draftSettings) {
        const gOn = el('setGoldRebalOn');
        const gsOn = el('setGoldSetShareOn');
        const hOn = el('setHorseShareOn');
        const hOpen = el('setHorseAutoOpen');
        const hSell = el('setHorseAutoSell');
        const gMin = el('setGoldMinKeep');
        const gTop = el('setGoldTargetTopup');
        const gDon = el('setGoldDonorReserve');
        if (gOn) draftSettings.goldRebalanceEnabled = Boolean(gOn.checked);
        if (gsOn) draftSettings.goldSetShareEnabled = Boolean(gsOn.checked);
        if (hOn) draftSettings.horseShareEnabled = Boolean(hOn.checked);
        if (hOpen) draftSettings.horseAutoOpenChests = Boolean(hOpen.checked);
        if (hSell) draftSettings.horseAutoSellExcess = Boolean(hSell.checked);
        if (gMin) draftSettings.goldMinKeepVan = Math.max(1000, Math.min(500000, Math.floor(Number(gMin.value) || 12000)));
        if (gTop) draftSettings.goldTargetTopupVan = Math.max((draftSettings.goldMinKeepVan || 12000) + 1000, Math.min(1000000, Math.floor(Number(gTop.value) || 18000)));
        if (gDon) draftSettings.goldDonorReserveVan = Math.max(5000, Math.min(2000000, Math.floor(Number(gDon.value) || 25000)));
        const mMinEl = document.getElementById('setMarketSellShardMinPrice');
        if (mMinEl) draftSettings.marketSellShardMinPrice = Math.max(1, Math.min(50000000, Math.floor(Number(mMinEl.value) || 2000)));
        const mExEls = document.querySelectorAll('.mktExGrp');
        if (mExEls.length > 0) {
          draftSettings.marketSellShardExcludeGrps = Array.from(mExEls).filter((el) => el.checked).map((el) => Number(el.value)).filter((n) => n >= 1 && n <= 28);
        }
        dirtySettings = true;
      }
    } else if (activeTab === 'tower') {
      const modeEl = document.getElementById('aTowerKiteMode');
      const skillEl = document.getElementById('aMainSkill');
      if (modeEl) ac.towerKiteMode = ['auto', 'melee', 'ranged', 'corner', 'off'].includes(modeEl.value) ? modeEl.value : 'auto';
      if (skillEl) ac.mainSkillName = String(skillEl.value || '').trim();
      const tasEl = document.getElementById('aTowerAntiStuck');
      const tcdEl = document.getElementById('aTowerStuckCooldown');
      const tLimEl = document.getElementById('aTowerDailyLimit');
      const tAfterEl = document.getElementById('aTowerAfterLimit');
      const tEaseEl = document.getElementById('aAutoTowerEase');
      if (tasEl) ac.towerAntiStuck = Boolean(tasEl.checked);
      if (tcdEl) ac.towerStuckCooldownMin = Math.max(2, Math.min(180, Math.floor(Number(tcdEl.value) || 10)));
      if (tLimEl) ac.towerDailyLimit = Math.max(0, Math.min(50000, Math.floor(Number(tLimEl.value) || 0)));
      if (tAfterEl) ac.towerAfterLimitMode = tAfterEl.value === 'keep' ? 'keep' : 'farm';
      if (tEaseEl) ac.autoTowerEase = Boolean(tEaseEl.checked);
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
        if (bBurst) draftSettings.bossHkBurstMaxTabs = Number(bBurst.value || 4);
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
            if (fU) draftAcc.username = fU.value.trim();
      if (fP) draftAcc.password = fP.value;
      if (fR) draftAcc.role = fR.value;
      if (fC) draftAcc.charName = fC.value.trim();
      if (fPx) draftAcc.proxyGroupId = fPx.value;
      if (fSh) draftAcc.shiftGroup = Number(fSh.value || 0);
      if (fMn) draftAcc.mainAccountId = fMn.value;
      if (fKp) draftAcc.keepRunningAfterDaily = Boolean(fKp.checked);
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
    if (document.getElementById('setMaxPerIp')) draftSettings.maxAccountsPerIp = Number(val('setMaxPerIp') || 4);
    if (document.getElementById('setSchedulerMode')) draftSettings.schedulerMode = val('setSchedulerMode');
    if (document.getElementById('setMaxAccMin')) draftSettings.maxMinutesPerAccount = Number(val('setMaxAccMin') || 120);
    if (document.getElementById('setLowRam')) draftSettings.lowRamMode = Boolean(chk('setLowRam'));
    if (document.getElementById('setHumanMode')) draftSettings.humanMode = Boolean(chk('setHumanMode'));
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

function renderBasicTab(body, acc) {
  if (!acc) {
    body.innerHTML = `<div class="note" style="padding:14px;">Chưa có tài khoản nào. Hãy bấm <b>＋ Thêm</b> hoặc <b>📋 Nhập nhiều</b> để bắt đầu.</div>`;
    return;
  }
  const rt = acc.runtime || {};
  const tel = rt.telemetry || {};
  const px = (state.proxyGroups || []).find((g) => g.id === (acc.proxyGroupId || 'direct'));
  const st = statusMeta(rt.status, rt);
  const acBasic = draftAcc?.autoConfig || {};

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
        <div>Hồng Bao / Thành tựu: <b>${acBasic.autoRewards !== false ? 'Tự động' : 'Tắt'}</b></div>
        <div>Đổi KNB ngày: <b>${esc(tel.knbSummary || String(acBasic.autoBuyKnbQty ?? acBasic.knbMua ?? 0))}</b></div>
        <div>Sát Thủ &amp; Phong Lăng Độ: <b>${esc(tel.stSummary || (acBasic.doAssassinBoat !== false ? 'Bật' : 'Tắt'))}</b></div>
        <div>Boss Hoàng Kim: <b>${acBasic.doWorldBossHk !== false ? '12h &amp; 22h' : 'Tắt'}</b></div>
        <div>Leo Tháp: <b>Tầng ${Math.max(Number(acc.runtime?.towerAbsFloor || 0), Number(acc.dailyProgress?.towerAbsFloor || 0))}</b> <span class="note">(Hôm nay: <b>+${(typeof acc.runtime?.towerLatestFloor === 'number' && acc.runtime.towerLatestFloor >= 0) ? acc.runtime.towerLatestFloor : (acc.dailyProgress?.towerFloorToday || 0)} tầng</b>)</span></div>
      </div>
    </fieldset>
  `;
}

function renderAutoTab(body, acc) {
  if (!acc || !draftAcc) {
    body.innerHTML = `<div class="note" style="padding:14px;">Chọn hoặc thêm tài khoản để cấu hình Auto.</div>`;
    return;
  }
  const ac = draftAcc.autoConfig || {};
  const afterMode = ac.afterDailyMode === 'tower' || ac.thap ? 'TOWER' : 'FARM';
  const curZone = Number(ac.farmZone ?? 0) || 0;
  const curAlt = Number(ac.farmAlt ?? 0) || 0;
  const isSmartMap = Boolean(ac.farmSmartMap) || ac.farmMap === '__SMART__';
  const isAutoLv = !isSmartMap && (ac.farmAutoByLevel !== false || ac.farmMap === '__AUTO__');
  const mapOptsHtml = [
    `<option value="__SMART__" ${isSmartMap ? 'selected' : ''}>🧠 Chọn map thông minh (nhảy sớm từ Lv.x7)</option>`,
    `<option value="__AUTO__" ${isAutoLv ? 'selected' : ''}>⚡ Tự đổi theo cấp (trong game)</option>`,
    ...DSTK_FARM_MAPS.map((m) => {
      const val = `${m.zone}:${m.alt}`;
      const sel = (!isSmartMap && !isAutoLv && m.zone === curZone && m.alt === curAlt) ? 'selected' : '';
      return `<option value="${val}" ${sel}>${esc(m.name)}</option>`;
    })
  ].join('');

  const idleCloseSec = Number.isFinite(Number(ac.autoCloseIdleSec)) ? Math.max(0, Math.min(3600, Math.floor(Number(ac.autoCloseIdleSec)))) : 300;
  body.innerHTML = `
    <div class="grid-2">
      <fieldset><legend>Hoạt động ngày (volamidle.vn) · ${esc(acc.charName || acc.username)}</legend>
        <label class="ck"><input type="checkbox" id="aOn" ${ac.on !== false ? 'checked' : ''} /> Bật AutoPilot cho tài khoản này</label>
        <label class="ck"><input type="checkbox" id="aEnsureCombat" ${ac.ensureAutoCombat !== false ? 'checked' : ''} /> ⚔️ Luôn giữ bật Tự động đánh (#ctrlBtn)</label>
        <div class="form-row">
          <label class="ck" style="margin:0"><input type="checkbox" id="aAutoCloseIdle" ${idleCloseSec > 0 ? 'checked' : ''} /> 🪟 Tự tắt cửa sổ ingame khi rảnh:</label>
          <input type="number" id="aAutoCloseIdleSec" min="0" max="3600" value="${idleCloseSec}" style="width:62px" />
          <span class="note" style="margin:0">giây (0 = tắt)</span>
        </div>
        <label class="ck"><input type="checkbox" id="aQua" ${ac.doDailyGifts !== false ? 'checked' : ''} /> Điểm danh, Mốc cấp &amp; Rương Phúc Duyên</label>
        <label class="ck"><input type="checkbox" id="aDt" ${(!ac.daTauScheduleEnabled && ac.doQuestHelper !== false) ? 'checked' : ''} /> Dã Tẩu</label>
        <div class="form-row">
          <label class="ck" style="margin:0"><input type="checkbox" id="aDtSched" ${ac.daTauScheduleEnabled ? 'checked' : ''} /> ⏰ Hẹn giờ làm Dã Tẩu:</label>
          <input type="time" id="aDtSchedTime" value="${esc(ac.daTauScheduleTime || '08:00')}" style="width:92px" />
          <span class="note" style="margin:0">(giờ VN)</span>
        </div>
        <label class="ck" style="margin-left:14px;"><input type="checkbox" id="aFinishStuckDt" ${ac.autoFinishStuckDt ? 'checked' : ''} /> ⏱️ Kẹt Dã Tẩu &gt;30p tự mua &amp; dùng LB Hoàn Thành</label>
        <div class="form-row">
          <label class="ck" style="margin:0"><input type="checkbox" id="aUseLdt" ${ac.autoUseLdt !== false ? 'checked' : ''} /> Dùng LBDT:</label>
          <input type="number" id="aUseLdtQty" min="0" max="100" value="${ac.useQtyLdt ?? 0}" style="width:48px" title="0 = Dùng tối đa (100 LĐT / 140 lượt)" />
          <label class="ck" style="margin:0 0 0 6px;"><input type="checkbox" id="aLdtMua" ${ac.autoBuyLdt ? 'checked' : ''} /> Mua KTC:</label>
          <input type="number" id="aLdtQty" min="0" max="100" value="${ac.buyQtyLdt ?? 1}" style="width:48px" title="0 = Mua full tối đa (100 cái)" />
          <span class="note" style="margin:0">(0=Max)</span>
        </div>
        <label class="ck"><input type="checkbox" id="aSt" ${ac.doAssassinBoat !== false ? 'checked' : ''} /> Sát Thủ &amp; Thuyền Phong Lăng Độ</label>
        <div class="form-row" style="margin-left:14px;">
          <span class="lbl">Giới hạn Sát Thủ:</span>
          <select id="aSatDailyLimit" style="width:195px">
            <option value="20" ${Number(ac.satDailyLimit) !== 40 ? 'selected' : ''}>20 lượt/ngày (100% phần thưởng)</option>
            <option value="40" ${Number(ac.satDailyLimit) === 40 ? 'selected' : ''}>40 lượt/ngày (21–40 thưởng 50%)</option>
          </select>
        </div>
        <label class="ck"><input type="checkbox" id="aPb" ${ac.doDungeon !== false ? 'checked' : ''} /> Phó Bản hằng ngày</label>
        <label class="ck"><input type="checkbox" id="aWb" ${ac.doWeeklyBoss ? 'checked' : ''} /> 🐉 Boss Tuần</label>
        <label class="ck"><input type="checkbox" id="aWbHk" ${ac.doWorldBossHk !== false ? 'checked' : ''} /> ⚔️ Boss Hoàng Kim Thế Giới (12:00 &amp; 22:00)</label>
        <label class="ck"><input type="checkbox" id="aFieldGb" ${ac.doFieldGoldBoss !== false ? 'checked' : ''} /> 👑 Ưu tiên săn Trùm Hoàng Kim (5/5 · đánh bãi trước khi leo Tháp)</label>
        <label class="ck"><input type="checkbox" id="aDungDhb" ${ac.autoRewards !== false ? 'checked' : ''} /> 🧧 Tự mở Hồng Bao / Đại Hồng Bao &amp; nhận Thành tựu</label>
        <label class="ck"><input type="checkbox" id="aClaimMail" ${ac.autoClaimMail !== false ? 'checked' : ''} /> 📬 Tự động nhận thư (quà hoạt động &amp; thư gửi đến)</label>
        <div class="form-row"><span class="lbl">Đổi KNB ngày (Bạc):</span><input type="number" id="aKnbMua" min="0" max="1000" value="${ac.autoBuyKnbQty ?? ac.knbMua ?? 0}" style="width:85px" /> <span class="note" style="margin:0">(0 = tắt)</span></div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <label class="ck" style="margin:0"><input type="checkbox" id="aAutoSellMarketShards" ${ac.autoSellMarketShards ? 'checked' : ''} /> 💰 Tự động bán mảnh HKMP ngoài danh sách ngoại trừ nếu Chợ có đơn mua</label>
        </div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <div style="font-weight:600;margin-bottom:3px;">Buff KTC &amp; Tự mua (SL mỗi lần):</div>
          <div class="form-row"><label class="ck" style="margin:0;min-width:145px;"><input type="checkbox" id="aTtl" ${ac.autoUseTt !== false ? 'checked' : ''} /> Tiên Thảo Lộ</label><label class="ck" style="margin:0"><input type="checkbox" id="aTtlMua" ${ac.autoBuyTt ? 'checked' : ''} /> Mua KTC:</label><input type="number" id="aQtyTt" min="1" max="100" value="${ac.buyQtyTt || 1}" style="width:52px" /></div>
          <div class="form-row"><label class="ck" style="margin:0;min-width:145px;"><input type="checkbox" id="aTt2" ${ac.autoUseTtsp !== false ? 'checked' : ''} /> TTL Đặc Biệt</label><label class="ck" style="margin:0"><input type="checkbox" id="aTt2Mua" ${ac.autoBuyTtsp ? 'checked' : ''} /> Mua KTC:</label><input type="number" id="aQtyTt2" min="1" max="100" value="${ac.buyQtyTtsp || 1}" style="width:52px" /></div>
          <div class="form-row"><label class="ck" style="margin:0;min-width:145px;"><input type="checkbox" id="aQht" ${ac.autoUseQht ? 'checked' : ''} /> Quế Hoa Tửu</label><label class="ck" style="margin:0"><input type="checkbox" id="aQhtMua" ${ac.autoBuyQht ? 'checked' : ''} /> Mua KTC:</label><input type="number" id="aQtyQht" min="1" max="100" value="${ac.buyQtyQht || 1}" style="width:52px" /></div>
        </div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <label class="ck" style="margin:0"><input type="checkbox" id="aAutoSellMarketShards" ${ac.autoSellMarketShards ? 'checked' : ''} /> 💰 Tự động bán mảnh HKMP ngoài danh sách ngoại trừ nếu Chợ có đơn mua</label>
        </div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <div style="font-weight:600;margin-bottom:3px;">💰 Tàng Kim Cốc (bãi luyện công vé Kim):</div>
          <label class="ck"><input type="checkbox" id="aTkcEnabled" ${ac.tkcEnabled ? 'checked' : ''} /> Bật tự động Tàng Kim Cốc</label>
          <label class="ck" style="margin-left:14px;"><input type="checkbox" id="aTkcAutoEnter" ${ac.tkcAutoEnter !== false ? 'checked' : ''} /> Tự vào lại hang khi rảnh Luyện công (bật autoMap)</label>
          <label class="ck" style="margin-left:14px;"><input type="checkbox" id="aTkcAutoBuy" ${ac.tkcAutoBuy ? 'checked' : ''} /> Tự mua vé Kim khi hết giờ (tốn KNB)</label>
          <div class="form-row" style="margin-left:14px;">
            <span class="lbl">Mua tối đa/ngày:</span>
            <input type="number" id="aTkcMaxTickets" min="1" max="10" value="${ac.tkcMaxTicketsPerDay ?? 1}" style="width:52px" />
            <span class="note" style="margin:0">vé · Giữ KNB ≥</span>
            <input type="number" id="aTkcMinKnbKeep" min="0" max="1000000" value="${ac.tkcMinKnbKeep ?? 500}" style="width:72px" />
          </div>
          <label class="ck" style="margin-left:14px;"><input type="checkbox" id="aTkcStopWeek" ${ac.tkcStopAfterWeekGoal ? 'checked' : ''} /> Dừng tự mua vé khi đã nhận Mốc tuần (1 mảnh HKMP)</label>
        </div>
      </fieldset>

      <fieldset><legend>${isGhCutoverActive() ? '🌳 Sự kiện: Hái Quả Hoàng Kim' : 'Sự kiện Giáng Sinh 2026'}, Chiến đấu &amp; Luyện công</legend>
        <div class="form-row"><span class="lbl">Ô nhân vật (0–2):</span>
          <select id="aCharSlot" style="width:110px">
            <option value="0" ${(ac.characterSlot || 0) === 0 ? 'selected' : ''}>Ô 1 (Slot 0)</option>
            <option value="1" ${ac.characterSlot === 1 ? 'selected' : ''}>Ô 2 (Slot 1)</option>
            <option value="2" ${ac.characterSlot === 2 ? 'selected' : ''}>Ô 3 (Slot 2)</option>
          </select>
        </div>
        ${isGhCutoverActive() ? (() => {
          const gh = acc.runtime?.telemetry?.ghSummary || null;
          const meta = state.latestGhMeta || {};
          const specials = (gh && Array.isArray(gh.specials) && gh.specials.length > 0) ? gh.specials : (Array.isArray(meta.specials) ? meta.specials : []);
          const shards = (gh && Array.isArray(gh.choicesShards) && gh.choicesShards.length > 0) ? gh.choicesShards : (Array.isArray(meta.choicesShards) ? meta.choicesShards : []);
          const tickedTiers = new Set(Array.isArray(ac.evGhKnbTiers) ? ac.evGhKnbTiers.map(Number) : []);
          const ghMode = ac.evGhHarvestMode === 'knb' ? 'knb' : 'free';
          const statusLine = gh && gh.hasTree
            ? `Cây cấp <b>${gh.treeLevel}</b> · Chín <b>${gh.cycles}/${gh.maxCycles}</b> đợt · NV: <b>${gh.tasksClaimed}/${gh.tasksPerDay}</b>`
            : (gh ? `Trạng thái: <b>${esc(gh.phase || 'chờ')}</b> (chưa gieo cây)` : 'Sẽ tự đồng bộ trạng thái EV khi acc vào game.');
          return `
            <div class="note" style="margin:2px 0 6px;padding:4px 6px;background:#fffbeb;border:1px solid #fde68a;border-radius:3px;">🌳 ${statusLine}</div>
            <label class="ck"><input type="checkbox" id="aEvGhAutoPlant" ${ac.evGhAutoPlant ? 'checked' : ''} /> 🌱 Tự động gieo cây Hoàng Kim (khi chưa có cây)</label>
            <label class="ck"><input type="checkbox" id="aEvGhHarvest" ${ac.evGhHarvestEnabled ? 'checked' : ''} /> 🍎 Tự động hái quả</label>
            <div class="form-row" style="margin-left:14px;">
              <span class="lbl">Chế độ hái:</span>
              <select id="aEvGhHarvestMode" style="width:180px">
                <option value="free" ${ghMode === 'free' ? 'selected' : ''}>Hái Thường (Miễn phí)</option>
                <option value="knb" ${ghMode === 'knb' ? 'selected' : ''}>Thu hoạch đặc biệt (KNB)</option>
              </select>
            </div>
            <label class="ck" style="margin-left:14px;"><input type="checkbox" id="aEvGhWaitFull" ${ac.evGhFreeWaitFull ? 'checked' : ''} /> Chờ đủ tối đa đợt mới hái (khi dùng Hái Thường)</label>
            <div style="margin:4px 0 4px 14px;padding:5px;border:1px dashed #d9d9d9;border-radius:3px;">
              <div style="font-weight:600;margin-bottom:3px;font-size:11px;">Mốc KNB thu hoạch đặc biệt (mỗi mốc 1 lần/ngày):</div>
              <div style="display:flex;flex-wrap:wrap;gap:6px;margin-bottom:4px;">
                ${specials.length > 0 ? specials.map((t) => `<label class="ck" style="margin:0;font-size:11px;"><input type="checkbox" class="aEvGhTierCk" value="${t.kim}" ${tickedTiers.has(Number(t.kim)) ? 'checked' : ''} /> ${fmtNum(t.kim)} KNB <span class="note" style="margin:0">(${t.shard}% mảnh)</span></label>`).join('') : '<span class="note" style="margin:0;">Đang chờ server trả danh sách mốc KNB...</span>'}
              </div>
              <div class="form-row" style="margin:2px 0;">
                <span class="lbl" style="min-width:95px;">Món HKMP trúng:</span>
                <select id="aEvGhShard" style="flex:1;min-width:140px;">
                  <option value="">-- Chọn món HKMP --</option>
                  ${shards.map((nm) => `<option value="${esc(nm)}" ${ac.evGhKnbShard === nm ? 'selected' : ''}>${esc(nm)}</option>`).join('')}
                  ${(ac.evGhKnbShard && !shards.includes(ac.evGhKnbShard)) ? `<option value="${esc(ac.evGhKnbShard)}" selected>${esc(ac.evGhKnbShard)}</option>` : ''}
                </select>
              </div>
              <label class="ck" style="margin:2px 0 0;"><input type="checkbox" id="aEvGhFallbackFree" ${ac.evGhKnbFallbackFree !== false ? 'checked' : ''} /> Tự chuyển Hái Free khi hết mốc KNB đã tích</label>
            </div>
            <label class="ck"><input type="checkbox" id="aEvGhTasks" ${ac.evGhAutoTasks ? 'checked' : ''} /> 📜 Tự nhận Nhiệm vụ ngày (Giang Hồ Lệnh)</label>
            <label class="ck"><input type="checkbox" id="aEvGhUpgrade" ${ac.evGhAutoUpgrade ? 'checked' : ''} /> 🌱 Tự nâng cấp cây khi đủ Quả &amp; Linh Thạch</label>
            <label class="ck" style="margin-left:14px;"><input type="checkbox" id="aEvGhUpgradeRare" ${ac.evGhUpgradeUseRare ? 'checked' : ''} /> Cho phép dùng Tử Tinh / Huyết Long thay Hoàng Kim khi thiếu</label>
            <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <label class="ck" style="margin:0"><input type="checkbox" id="aAutoSellMarketShards" ${ac.autoSellMarketShards ? 'checked' : ''} /> 💰 Tự động bán mảnh HKMP ngoài danh sách ngoại trừ nếu Chợ có đơn mua</label>
        </div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
              <div style="font-weight:600;margin-bottom:3px;">🪙 Sự kiện: Hộp Đông Sơn <span class="note" style="margin:0">(Đang có: <b>${acc.runtime?.telemetry?.tokens ?? '—'}</b> xu · Đã mở: <b>${acc.runtime?.telemetry?.dongSonOpened ?? 0}/${acc.runtime?.telemetry?.dongSonTotal ?? 8}</b>)</span></div>
              <label class="ck"><input type="checkbox" id="aEvDongSon" ${ac.evDongSonEnabled ? 'checked' : ''} /> Tự mở Hộp Đông Sơn hằng ngày</label>
              <div class="form-row" style="margin-left:14px;">
                <span class="lbl">Số hộp tối đa/ngày:</span>
                <select id="aEvDongSonMaxBoxes" style="width:205px">
                  <option value="8" ${Number(ac.evDongSonMaxBoxes || 8) === 8 ? 'selected' : ''}>8 hộp (1.425 xu · Ô 8 ≥ 100 KNB)</option>
                  <option value="7" ${Number(ac.evDongSonMaxBoxes) === 7 ? 'selected' : ''}>7 hộp (Tổng 1.025 xu)</option>
                  <option value="6" ${Number(ac.evDongSonMaxBoxes) === 6 ? 'selected' : ''}>6 hộp (Tổng 625 xu)</option>
                  <option value="5" ${Number(ac.evDongSonMaxBoxes) === 5 ? 'selected' : ''}>5 hộp (Tổng 325 xu)</option>
                  <option value="4" ${Number(ac.evDongSonMaxBoxes) === 4 ? 'selected' : ''}>4 hộp (Tổng 175 xu)</option>
                  <option value="3" ${Number(ac.evDongSonMaxBoxes) === 3 ? 'selected' : ''}>3 hộp (Tổng 95 xu)</option>
                  <option value="2" ${Number(ac.evDongSonMaxBoxes) === 2 ? 'selected' : ''}>2 hộp (Tổng 45 xu)</option>
                  <option value="1" ${Number(ac.evDongSonMaxBoxes) === 1 ? 'selected' : ''}>1 hộp (10 xu)</option>
                </select>
              </div>
            </div>
          `;
        })() : ''}
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <label class="ck" style="margin:0"><input type="checkbox" id="aAutoSellMarketShards" ${ac.autoSellMarketShards ? 'checked' : ''} /> 💰 Tự động bán mảnh HKMP ngoài danh sách ngoại trừ nếu Chợ có đơn mua</label>
        </div>
        <div style="border-top:1px dashed #ddd;margin:6px 0 4px;padding-top:5px;">
          <div class="form-row">
            <label class="ck" style="margin:0"><input type="checkbox" id="aAntiLag" ${ac.antiLagCorner !== false ? 'checked' : ''} /> Chống kẹt góc lag sau:</label>
            <input type="number" id="aAntiLagSec" min="5" max="120" value="${ac.antiLagDelaySec || 12}" style="width:52px" /> giây
          </div>
          <div class="form-row"><span class="lbl">Ưu tiên mục tiêu:</span>
            <select id="aTgtPrio">
              <option value="near" ${(ac.targetPriority || 'near') === 'near' ? 'selected' : ''}>Gần nhất</option>
              <option value="quest" ${ac.targetPriority === 'quest' ? 'selected' : ''}>Quái nhiệm vụ</option>
              <option value="boss" ${ac.targetPriority === 'boss' ? 'selected' : ''}>Boss 3 cấp</option>
            </select>
          </div>
          <div class="form-row"><span class="lbl">Sau xong HĐ ngày:</span>
            <select id="aAfterAction">
              <option value="FARM" ${afterMode === 'FARM' ? 'selected' : ''}>Luyện công</option>
              <option value="TOWER" ${afterMode === 'TOWER' ? 'selected' : ''}>🗼 Leo Tháp</option>
            </select>
          </div>
          <div class="form-row"><span class="lbl">Map Luyện công (39):</span>
            <select id="aFarmMap" style="flex:1">${mapOptsHtml}</select>
          </div>
          <label class="ck"><input type="checkbox" id="aFarmBenchmark" ${ac.farmBenchmark ? 'checked' : ''} /> 📊 Auto-Benchmark bãi (đo 3p/bãi, tự chốt bãi EXP/h cao nhất)</label>
        </div>
      </fieldset>
    </div>
  `;
  const aDtEl = document.getElementById('aDt');
  const aDtSchedEl = document.getElementById('aDtSched');
  if (aDtEl && aDtSchedEl) {
    aDtEl.addEventListener('change', () => { if (aDtEl.checked) aDtSchedEl.checked = false; });
    aDtSchedEl.addEventListener('change', () => { if (aDtSchedEl.checked) aDtEl.checked = false; });
  }
  const aAutoCloseCk = document.getElementById('aAutoCloseIdle');
  const aAutoCloseSec = document.getElementById('aAutoCloseIdleSec');
  if (aAutoCloseCk && aAutoCloseSec) {
    aAutoCloseCk.addEventListener('change', () => {
      if (aAutoCloseCk.checked && (Number(aAutoCloseSec.value) || 0) <= 0) aAutoCloseSec.value = '300';
      else if (!aAutoCloseCk.checked) aAutoCloseSec.value = '0';
    });
    aAutoCloseSec.addEventListener('input', () => {
      aAutoCloseCk.checked = (Number(aAutoCloseSec.value) || 0) > 0;
    });
  }
}

function renderMailTab(body, acc) {
  if (!draftSettings) resetDraftSettings();
  const s = draftSettings || state.settings || {};
  if (!acc || !draftAcc) {
    body.innerHTML = `<div class="note" style="padding:14px;">Chọn hoặc thêm tài khoản để cấu hình dồn Thư.</div>`;
    return;
  }
  const tc = draftAcc.transferConfig || {};
  const ac = draftAcc.autoConfig || {};
  const cats = new Set(Array.isArray(tc.categories) && tc.categories.length > 0 ? tc.categories : ['knb']);
  body.innerHTML = `
    <fieldset><legend>${acc.role === 'MAIN' ? 'Nhận & Chuyển tiếp Thư · ' : 'Cấu hình dồn Thư về Nick Chính · '}${esc(acc.charName || acc.username)}</legend>
      <div class="grid-2">
        <div>
          <label class="ck"><input type="checkbox" id="tAutoClaimMail" ${ac.autoClaimMail !== false ? 'checked' : ''} /> <b>📬 Tự động nhận thư</b> (quà hoạt động &amp; thư gửi đến)</label>
          <label class="ck"><input type="checkbox" id="tEnabled" ${tc.enabled !== false ? 'checked' : ''} /> ${acc.role === 'MAIN' ? 'Tự động thu Thư' : 'Tự dồn KNB &amp; vật phẩm qua Thư'}</label>
          <label class="ck"><input type="checkbox" id="tAfterDaily" ${tc.transferAfterDaily !== false ? 'checked' : ''} /> Dồn ngay khi xong HĐ ngày (trước khi Đổi ca / Out)</label>
          <div class="form-row"><span class="lbl">Định tuyến:</span><select id="tRouteMode" style="width:210px"><option value="DIRECT_MAIN" ${tc.routeMode !== 'PROXY_CAPTAIN' ? 'selected' : ''}>Gửi thẳng về Nick Chính (Main)</option><option value="PROXY_CAPTAIN" ${tc.routeMode === 'PROXY_CAPTAIN' ? 'selected' : ''}>Qua Đội trưởng nhóm Proxy (Trung gian)</option></select></div>
          <label class="ck"><input type="checkbox" id="tCaptainAutoForward" ${tc.captainAutoForward ? 'checked' : ''} /> 👑 Đội trưởng tự chuyển tiếp về Main (mặc định tắt — tự bấm Dồn Thư)</label>
          <label class="ck"><input type="checkbox" id="tHumanize" ${tc.humanizeTransfer !== false ? 'checked' : ''} /> 🧑 Giao dịch tự nhiên (ghi chú đời thường, giữ lẻ KNB, giãn cách 3–8p)</label>
          <div class="form-row"><span class="lbl">Tên NV nhận thư:</span><input type="text" id="tMainName" value="${esc(tc.targetMainCharName || '')}" placeholder="${acc.role === 'MAIN' ? 'Trống = chỉ nhận thư từ Clone' : 'Trống = tự lấy Đội trưởng / Main'}" style="width:170px" /></div>
          <div class="form-row"><span class="lbl">Chu kỳ kiểm tra (phút):</span><input type="number" id="tInterval" min="10" value="${tc.intervalMinutes || 60}" style="width:85px" /></div>
          <div class="form-row"><span class="lbl">KNB giữ lại:</span><input type="number" id="tKeepKnb" min="0" value="${tc.keepKnb ?? 0}" style="width:85px" /> <span class="note" style="margin:0">Ngưỡng gửi:</span> <input type="number" id="tThresholdKnb" min="0" value="${tc.sendKnbThreshold ?? 1000}" style="width:85px" /></div>
          <div class="form-row" style="margin-top:8px;">
            <button type="button" class="sm" data-mail-act="claim-all">📬 Nick Chính Nhận Hết Thư Ngay</button>
          </div>
        </div>
        <div>
          <div style="font-weight:600;margin-bottom:4px;">Tài nguyên gửi kèm Thư (Server-Truth volamidle.vn):</div>
          <label class="ck"><input type="checkbox" class="tCat" value="knb" ${cats.has('knb') ? 'checked' : ''} /> <b>KNB không khóa</b> (trên ngưỡng gửi)</label>
          <label class="ck"><input type="checkbox" class="tCat" value="gold" ${cats.has('gold') || cats.has('bac') ? 'checked' : ''} /> Bạc (từ 100.000 trở lên)</label>
          <label class="ck"><input type="checkbox" class="tCat" value="items" ${cats.has('items') || cats.has('dophotim') ? 'checked' : ''} /> Trang bị &amp; vật phẩm không khóa trong rương</label>
          <div class="note" style="margin-top:6px;">Dùng API Hòm Thư trực tiếp (<code>/api/mail/send</code> &amp; <code>/api/mail/&lt;id&gt;/claim</code>), tự bỏ qua đồ khóa &amp; Hồng Bao.</div>
        </div>
      </div>
    </fieldset>
    <fieldset style="margin-top:8px;"><legend>💰 Tự động luân chuyển tiền Vạn toàn dàn (mua KNB &amp; máu)</legend>
      <label class="ck"><input type="checkbox" id="setGoldRebalOn" ${s.goldRebalanceEnabled ? 'checked' : ''} /> Bật tự luân chuyển tiền Vạn giữa các acc đang chạy (qua Thư)</label>
      <div class="grid-2" style="margin-top:4px;">
        <div>
          <div class="form-row"><span class="lbl">Tối thiểu cần giữ (vạn):</span><input type="number" id="setGoldMinKeep" min="1000" max="500000" step="500" value="${s.goldMinKeepVan ?? 12000}" style="width:88px" /> <span class="note" style="margin:0">(KN: 12.000)</span></div>
          <div class="form-row"><span class="lbl">Bơm lên mục tiêu (vạn):</span><input type="number" id="setGoldTargetTopup" min="2000" max="1000000" step="500" value="${s.goldTargetTopupVan ?? 18000}" style="width:88px" /> <span class="note" style="margin:0">(KN: 18.000)</span></div>
        </div>
        <div>
          <div class="form-row"><span class="lbl">Acc bơm giữ lại (vạn):</span><input type="number" id="setGoldDonorReserve" min="5000" max="2000000" step="500" value="${s.goldDonorReserveVan ?? 25000}" style="width:88px" /> <span class="note" style="margin:0">(KN: 25.000)</span></div>
          <div class="note" style="margin-top:4px;">KN = mốc khuyến nghị (10.000 vạn mua đủ 1.000 KNB + 2.000 vạn mua máu). Giãn cách gửi 1h/acc, nhận 4h/acc.</div>
        </div>
      </div>
    </fieldset>
    <fieldset style="margin-top:8px;"><legend>🐎 Luân chuyển ngựa thiếu Mã Trường (+HP% &amp; +EXP% vĩnh viễn)</legend>
      <label class="ck"><input type="checkbox" id="setHorseShareOn" ${s.horseShareEnabled ? 'checked' : ''} /> Bật tự luân chuyển ngựa dư cho acc còn thiếu (qua Thư)</label>
      <label class="ck"><input type="checkbox" id="setHorseAutoOpen" ${s.horseAutoOpenChests ? 'checked' : ''} /> 🎁 Tự mở hết Rương Ngựa trước khi chia</label>
      <label class="ck"><input type="checkbox" id="setHorseAutoSell" ${s.horseAutoSellExcess ? 'checked' : ''} /> 🪙 Tự bán ngựa dư khi TẤT CẢ acc đang bật đều đã có loài đó (chỉ bán khi 100% acc online)</label>
      <div class="form-row" style="margin-top:6px;">
        <button type="button" class="sm" id="btnRunHorseShare">🐎 Chia ngựa ngay</button>
      </div>
      <div class="note" style="margin-top:4px;">Chỉ gửi/bán ngựa dư không khóa, không phải Thần Mã trong túi đồ. Không bao giờ rút loài duy nhất trong Mã Trường; acc nhận sẽ tự cất ngựa mới vào Mã Trường qua Server-Truth.</div>
    </fieldset>
    <fieldset style="margin-top:8px;"><legend>👑 Mảnh HKMP (Kho acc Main &amp; Gom từ acc phụ)</legend>
      <div class="form-row" style="gap:6px;flex-wrap:wrap;margin-bottom:6px;">
        <button type="button" class="sm" id="btnScanHkmpShards">🔍 Quét mảnh HKMP</button>
        <button type="button" class="sm" id="btnSendHkmpShards" style="font-weight:600;">📦 Đóng gói &amp; Gửi hết về Main</button>
        <button type="button" class="sm" id="btnSendHkmpByFaction" style="font-weight:600;">🔀 Luân chuyển theo phái</button>
        <button type="button" class="sm" id="btnUnpackMainHkmp">📂 Nhận thư &amp; mở gói</button>
      </div>
      <div class="form-row" style="gap:6px;flex-wrap:wrap;margin-bottom:6px;align-items:center;">
        <span class="lbl" style="min-width:auto;font-weight:600;">Dồn theo Phái / Bộ:</span>
        <select id="hkmpTargetSelect" style="min-width:190px;max-width:270px;">${renderHkmpTargetOptionsHtml()}</select>
        <button type="button" class="sm" id="btnSendHkmpTarget" style="font-weight:600;">🎯 Quét &amp; Dồn về Main</button>
      </div>
      <div id="hkmpShardBox">${renderHkmpShardBoxHtml(state.hkmpShards)}</div>
    </fieldset>
    ${(() => {
      const exGrpSet = new Set(Array.isArray(s.marketSellShardExcludeGrps) ? s.marketSellShardExcludeGrps.map(Number) : []);
      const minShardPrice = Math.max(1, Number(s.marketSellShardMinPrice) || 2000);
      return `
      <fieldset style="margin-top:8px;"><legend>💰 Tự bán mảnh HKMP theo đơn Chợ (dùng chung 6 acc)</legend>
        <div class="form-row" style="gap:6px;flex-wrap:wrap;align-items:center;">
          <span class="lbl" style="min-width:auto;">Giá tối thiểu / 1 mảnh:</span>
          <input type="number" id="setMarketSellShardMinPrice" min="1" max="50000000" value="${minShardPrice}" style="width:92px" />
          <span class="note" style="margin:0">KNB (chỉ bán đơn có KNB/mảnh ≥ mức này)</span>
          <button type="button" class="sm" id="btnScanSellMarketShards">💰 Quét &amp; Bán ngay</button>
        </div>
        <div style="margin:6px 0 4px;display:flex;gap:8px;align-items:center;flex-wrap:wrap;">
          <span style="font-weight:600;font-size:12px;">Danh sách bộ HKMP NGOẠI TRỪ (tích = KHÔNG BÁN trên cả 6 acc):</span>
          <button type="button" class="sm" id="btnMktExAll">Chọn hết</button>
          <button type="button" class="sm" id="btnMktExNone">Bỏ hết</button>
        </div>
        <div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(160px,1fr));gap:3px 8px;max-height:170px;overflow-y:auto;border:1px solid #e2e8f0;border-radius:4px;padding:6px;background:#fafbfd;">
          ${HKMP_FACTION_SETS.map((f) => f.sets.map((st) => `
            <label class="ck" style="margin:0;font-size:12px;"><input type="checkbox" class="mktExGrp" value="${st.grp}" ${exGrpSet.has(st.grp) ? 'checked' : ''} /> ${esc(st.name)} <span style="color:#64748b;font-size:11px;">(${esc(f.faction.replace(/\s+(phái|Bang|Giáo|môn)$/i, ''))})</span></label>
          `).join('')).join('')}
        </div>
        <div class="note" style="margin-top:4px;">Bật/tắt riêng từng acc tại tab <b>Auto</b>. Ngoại trừ đang Vượt Ải hoặc Boss HK theo giờ, acc đủ mảnh sẽ tự về Biện Kinh đóng gói bán ngay lập tức.</div>
      </fieldset>`;
    })()}
    ${(() => {
      const exOn = ac.autoExchangeGoldSets !== false;
      const exList = new Set(Array.isArray(ac.exchangeGoldSets) ? ac.exchangeGoldSets : ['kim_phong', 'thien_hoang', 'dinh_quoc']);
      const sellList = new Set(Array.isArray(ac.sellSharedGoldSets) ? ac.sellSharedGoldSets : []);
      const exOpts = [
        ['kim_phong', 'Kim Phong (20K)'],
        ['thien_hoang', 'Thiên Hoàng (30K)'],
        ['dinh_quoc', 'Định Quốc (30K)'],
        ['dong_sat', 'Động Sát (35K)'],
        ['hiep_cot', 'Hiệp Cốt (40K)'],
        ['nhu_tinh', 'Nhu Tình (40K)'],
        ['an_bang', 'An Bang (50K)']
      ];
      return `
      <fieldset style="margin-top:8px;"><legend>🟡 Bộ Hoàng Kim chung (HKC): Thu Hồi Sứ lấy KNB</legend>
        <label class="ck"><input type="checkbox" id="aAutoExchangeGoldSets" ${exOn ? 'checked' : ''} /> <b>Tự gom &amp; đổi đủ bộ tại Hoàng Kim Thu Hồi Sứ lấy KNB qua Thư</b> (tối đa 10 bộ/ngày; đủ 10/10 vẫn giữ 1 bộ phôi cho hôm sau)</label>
        <div style="display:flex;flex-wrap:wrap;gap:6px 14px;margin:4px 0 6px 20px;">
          ${exOpts.map(([id, lbl]) => `<label class="ck" style="margin:0;"><input type="checkbox" class="aExchangeGoldSet" value="${id}" ${exList.has(id) ? 'checked' : ''} /> ${lbl}</label>`).join('')}
        </div>
        <div class="form-row" style="margin-bottom:6px;gap:6px;flex-wrap:wrap;">
          <button type="button" class="sm" id="btnExchangeGoldSetsNow">⚡ Đổi bộ HKC ngay</button>
          <button type="button" class="sm" id="btnRunGoldSetShare">🔄 Ghép bộ HKC 6 acc ngay</button>
          <span class="note" style="margin:0;">Kim tự gửi qua Thư · bỏ qua đồ khóa, đã cường hóa (+1 trở lên) và đồ Giftcode/GM. (Đã gỡ tự bán HKC lấy Bạc).</span>
        </div>
        <label class="ck" style="margin:2px 0 6px;"><input type="checkbox" id="setGoldSetShareOn" ${s.goldSetShareEnabled ? 'checked' : ''} /> 🤝 Tự ghép bộ HKC thiếu liên tài khoản qua Thư rồi đổi Kim (tối đa 10 bộ/acc/ngày)</label>
      </fieldset>`;
    })()}
  `;
  bindHkmpShardEvents();
  const gsBtn = document.getElementById('btnRunGoldSetShare');
  if (gsBtn) {
    gsBtn.onclick = async () => {
      gsBtn.disabled = true;
      try {
        const r = await api('/api/gold-set-share/run', 'POST');
        if (r && (r.sent > 0 || r.exchanged > 0)) {
          toast(`🟡 [Ghép HKC] Gửi ${r.sent || 0} món · Đổi ${r.exchanged || 0} bộ (+${r.kim || 0} KNB qua Thư)!`);
        } else {
          toast('Chưa có bộ HKC nào ghép đủ từ các acc đang online.');
        }
      } catch (e) {
        alert(e.message);
      } finally {
        gsBtn.disabled = false;
      }
    };
  }
  const exGoldBtn = document.getElementById('btnExchangeGoldSetsNow');
  if (exGoldBtn) {
    exGoldBtn.onclick = async () => {
      exGoldBtn.disabled = true;
      try {
        const r = await api(`/api/accounts/${encodeURIComponent(acc.id)}/exchange-gold-sets`, 'POST');
        if (r && r.exchanged > 0) {
          toast(`👑 Đã đổi ${r.exchanged} bộ (${(r.sets || []).join(', ')}) → +${r.kim} KNB qua Thư (${r.used}/${r.daily})`);
        } else if (r && r.capped) {
          toast(`Đã đạt giới hạn hôm nay (${r.used}/${r.daily} bộ). Đang giữ phôi cho ngày mai.`);
        } else if (r && r.errors && r.errors.length) {
          toast(`⚠️ ${r.errors.join(' | ')}`);
        } else {
          toast(`Chưa đủ bộ hợp lệ để đổi (${r?.used ?? 0}/${r?.daily ?? 10} bộ hôm nay).`);
        }
      } catch (e) {
        alert(e.message);
      } finally {
        exGoldBtn.disabled = false;
      }
    };
  }
  const hBtn = document.getElementById('btnRunHorseShare');
  if (hBtn) {
    hBtn.onclick = async () => {
      hBtn.disabled = true;
      try {
        const r = await api('/api/horse-share/run', 'POST');
        const parts = [];
        if (r.opened > 0) parts.push(`mở ${r.opened} rương`);
        if (r.sent > 0) parts.push(`gửi ${r.sent} con`);
        if (r.sold > 0) parts.push(`bán ${r.sold} con dư`);
        toast(parts.length ? `🐎 Hoàn tất: ${parts.join(', ')}!` : 'Không có rương ngựa/ngựa dư phù hợp để xử lý.');
      } catch (e) {
        alert(e.message);
      } finally {
        hBtn.disabled = false;
      }
    };
  }
}

function renderHkmpShardBoxHtml(report) {
  if (!report || !report.ok) {
    return '<div class="note">Nhấn <b>🔍 Quét mảnh HKMP</b> hoặc chọn <b>Phái / Tên Bộ</b> rồi nhấn <b>🎯 Quét &amp; Dồn về Main</b>. Tất cả chế độ đều tự gộp gói sẵn + gói mới thành <b>tối đa 10 vật phẩm / 1 thư</b> (chuẩn server, ưu tiên mảnh gần đủ ghép trước), tự mở gói khóa để gói lại, rồi Main tự nhận &amp; mở gói vào kho mảnh.</div>';
  }
  const t = report.totals || {};
  const mainAcc = report.mainAccount || null;
  const mainName = mainAcc ? (mainAcc.charName || mainAcc.username || 'Main') : 'Main';
  const mainOnline = Boolean(mainAcc && mainAcc.online);
  const scanTime = report.scannedAt ? new Date(report.scannedAt).toLocaleTimeString('vi-VN') : '';
  const allMain = Array.isArray(report.mainShards) ? report.mainShards : [];
  const allClone = Array.isArray(report.cloneShards) ? report.cloneShards : [];
  const accList = Array.isArray(report.accounts) ? report.accounts : [];

  const factionsSet = new Set();
  for (const x of allMain) if (x.faction) factionsSet.add(x.faction);
  for (const x of allClone) if (x.faction) factionsSet.add(x.faction);
  const factions = Array.from(factionsSet).sort((a, b) => a.localeCompare(b, 'vi'));

  const filterRow = (item, isClone) => {
    if (hkmpFilterFaction && String(item.faction || '') !== hkmpFilterFaction) return false;
    if (hkmpFilterMode === 'craftable') {
      return isClone ? Boolean(item.combinedCraftable) : Boolean(item.craftable || item.combinedCraftable);
    }
    return true;
  };
  const mainRows = allMain.filter((x) => filterRow(x, false));
  const cloneRows = allClone.filter((x) => filterRow(x, true));

  const offlineAccs = accList.filter((a) => !a.online).map((a) => a.charName || a.username);
  const refusedAccs = accList.filter((a) => a.online && a.packRefused).map((a) => `${a.charName || a.username}: ${a.packRefused}`);

  const facOpts = ['<option value="">Tất cả môn phái</option>']
    .concat(factions.map((f) => `<option value="${esc(f)}" ${hkmpFilterFaction === f ? 'selected' : ''}>${esc(f)}</option>`))
    .join('');

  const mainTableHtml = mainRows.length > 0
    ? `<table style="width:100%;border-collapse:collapse;font-size:11px;margin-top:4px;">
        <thead><tr style="text-align:left;border-bottom:1px solid #d5dbe3;">
          <th style="padding:3px;">Tên món</th>
          <th style="padding:3px;">Phái</th>
          <th style="padding:3px;text-align:right;">Main có</th>
        </tr></thead>
        <tbody>${mainRows.map((x) => {
          const badge = x.craftable
            ? ` <span style="color:#0a7d32;font-weight:700;">✅${x.craftableSets > 1 ? ` ×${x.craftableSets}` : ''}</span>`
            : (x.combinedCraftable ? ` <span style="color:#b45309;font-weight:600;">(gom đủ)</span>` : '');
          const cloneTag = x.cloneCount > 0 ? ` <span style="color:#2563eb;font-size:10px;">+${x.cloneCount}p</span>` : '';
          const packTag = x.packedCount > 0 ? ` <span style="color:#7c3aed;font-size:10px;">(${x.packedCount}g)</span>` : '';
          return `<tr style="border-bottom:1px solid #eef1f5;">
            <td style="padding:3px;${x.craftable ? 'font-weight:600;' : ''}">${esc(x.name)}${badge}</td>
            <td style="padding:3px;color:#555;">${esc(x.faction || '-')}</td>
            <td style="padding:3px;text-align:right;white-space:nowrap;"><b>${x.totalCount}</b>/${x.cost || '?'}${packTag}${cloneTag}</td>
          </tr>`;
        }).join('')}</tbody>
      </table>`
    : `<div class="note" style="margin-top:4px;">${mainOnline ? 'Không có mảnh HKMP nào phù hợp bộ lọc trong kho acc Main.' : '⚠️ Acc Main hiện đang Offline — bật chạy Main để đọc kho mảnh chính xác.'}</div>`;

  const cloneTableHtml = cloneRows.length > 0
    ? `<table style="width:100%;border-collapse:collapse;font-size:11px;margin-top:4px;">
        <thead><tr style="text-align:left;border-bottom:1px solid #d5dbe3;">
          <th style="padding:3px;">Món (Phái)</th>
          <th style="padding:3px;text-align:right;">Phụ</th>
          <th style="padding:3px;">Acc</th>
          <th style="padding:3px;text-align:right;">Gom</th>
        </tr></thead>
        <tbody>${cloneRows.map((x) => {
          const detail = (x.holders || []).map((h) => `${esc(h.charName || h.username)}:${h.totalCount}${h.packedCount > 0 ? `(${h.packedCount}g)` : ''}${h.packRefused ? '⛔' : ''}`).join(', ');
          const sauGom = `${x.combinedTotal}/${x.cost || '?'}${x.combinedCraftable ? ' ✅' : ''}`;
          return `<tr style="border-bottom:1px solid #eef1f5;">
            <td style="padding:3px;">${esc(x.name)} <span style="color:#666;font-size:10px;">(${esc(x.faction || '-')})</span></td>
            <td style="padding:3px;text-align:right;"><b>${x.cloneTotal}</b></td>
            <td style="padding:3px;font-size:10px;color:#444;">${detail}</td>
            <td style="padding:3px;text-align:right;white-space:nowrap;${x.combinedCraftable ? 'color:#0a7d32;font-weight:700;' : ''}">${sauGom}</td>
          </tr>`;
        }).join('')}</tbody>
      </table>`
    : '<div class="note" style="margin-top:4px;">✅ Các acc phụ online hiện không có mảnh HKMP chờ gom.</div>';

  const fRoutes = Array.isArray(report.factionRoutes) ? report.factionRoutes : [];
  const routeLine = fRoutes.length
    ? fRoutes.map((r) => `${r.faction} → ${r.targetName} (Lv.${r.targetLevel || 0})`).join(' · ') + ' · Phái khác → Main'
    : '';
  const bagPacksLine = accList
    .filter((a) => a.online && ((Number(a.packedPacksCount) || 0) > 0 || (Number(a.packedTotal) || 0) > 0))
    .map((a) => `${a.charName || a.username}: ${a.packedPacksCount || 0} gói (${a.packedTotal || 0} mảnh${a.packedLockedCount > 0 ? `, 🔒 ${a.packedLockedCount} khóa` : ''})`)
    .join(' · ');
  return `
    <div style="font-size:11px;padding:6px;background:#f4f7fb;border:1px solid #d8e0ec;border-radius:4px;margin-bottom:6px;">
      <div><b>Lúc ${esc(scanTime)}</b> · ON: <b>${t.onlineCount || 0}/${t.totalCount || 0}</b> · Main (<b>${esc(mainName)}</b>): ${mainOnline ? '<span style="color:#0a7d32;">ON</span>' : '<span style="color:#b91c1c;">OFF</span>'} · Kho Main: <b>${t.mainShardsTotal || 0}</b> mảnh (${t.mainUniqueCount || 0} món, <b style="color:#0a7d32;">${t.mainCraftableCount || 0} đủ</b>) · Phụ: <b>${t.cloneShardsTotal || 0}</b> mảnh</div>
      ${bagPacksLine ? `<div style="color:#6d28d9;margin-top:2px;">🎒 Gói sẵn trong rương: ${esc(bagPacksLine)}</div>` : ''}
      ${routeLine ? `<div style="color:#1e40af;margin-top:2px;">🔀 Tuyến theo phái: ${esc(routeLine)}</div>` : ''}
      ${offlineAccs.length ? `<div style="color:#b45309;margin-top:2px;">⚠️ OFF: ${esc(offlineAccs.join(', '))}</div>` : ''}
      ${refusedAccs.length ? `<div style="color:#b91c1c;margin-top:2px;">⛔ Server từ chối: ${esc(refusedAccs.join(' | '))}</div>` : ''}
    </div>
    <div class="form-row" style="gap:6px;flex-wrap:wrap;margin-bottom:6px;">
      <select id="hkmpFilterMode" style="flex:1;min-width:110px;">
        <option value="all" ${hkmpFilterMode === 'all' ? 'selected' : ''}>Tất cả món</option>
        <option value="craftable" ${hkmpFilterMode === 'craftable' ? 'selected' : ''}>✅ Đủ ghép</option>
      </select>
      <select id="hkmpFilterFaction" style="flex:1;min-width:130px;">${facOpts}</select>
    </div>
    <div style="font-weight:600;font-size:11px;margin-top:4px;">👑 Kho mảnh Main (${esc(mainName)}) — ${mainRows.length}/${allMain.length} món</div>
    <div style="max-height:220px;overflow:auto;border:1px solid #e2e8f0;border-radius:4px;padding:2px 4px;background:#fff;">${mainTableHtml}</div>
    <div style="font-weight:600;font-size:11px;margin-top:8px;">📦 Mảnh trên acc phụ — ${cloneRows.length}/${allClone.length} món</div>
    <div style="max-height:180px;overflow:auto;border:1px solid #e2e8f0;border-radius:4px;padding:2px 4px;background:#fff;">${cloneTableHtml}</div>
  `;
}

function refreshHkmpShardBox() {
  const box = document.getElementById('hkmpShardBox');
  if (!box) return;
  box.innerHTML = renderHkmpShardBoxHtml(state.hkmpShards);
  const fMode = document.getElementById('hkmpFilterMode');
  const fFac = document.getElementById('hkmpFilterFaction');
  if (fMode) fMode.onchange = () => { hkmpFilterMode = fMode.value || 'all'; refreshHkmpShardBox(); };
  if (fFac) fFac.onchange = () => { hkmpFilterFaction = fFac.value || ''; refreshHkmpShardBox(); };
}

function bindHkmpShardEvents() {
  const fMode = document.getElementById('hkmpFilterMode');
  const fFac = document.getElementById('hkmpFilterFaction');
  if (fMode) fMode.onchange = () => { hkmpFilterMode = fMode.value || 'all'; refreshHkmpShardBox(); };
  if (fFac) fFac.onchange = () => { hkmpFilterFaction = fFac.value || ''; refreshHkmpShardBox(); };

  const scanBtn = document.getElementById('btnScanHkmpShards');
  const sendBtn = document.getElementById('btnSendHkmpShards');
  const factionBtn = document.getElementById('btnSendHkmpByFaction');
  const targetSel = document.getElementById('hkmpTargetSelect');
  const targetBtn = document.getElementById('btnSendHkmpTarget');
  const unpackBtn = document.getElementById('btnUnpackMainHkmp');
  const setBusy = (busy) => {
    hkmpBusy = busy;
    if (scanBtn) scanBtn.disabled = busy;
    if (sendBtn) sendBtn.disabled = busy;
    if (factionBtn) factionBtn.disabled = busy;
    if (targetSel) targetSel.disabled = busy;
    if (targetBtn) targetBtn.disabled = busy;
    if (unpackBtn) unpackBtn.disabled = busy;
  };
  setBusy(hkmpBusy);
  if (targetSel) {
    targetSel.onchange = () => {
      hkmpSelectedTarget = targetSel.value || '';
    };
  }

  const mktExAllBtn = document.getElementById('btnMktExAll');
  const mktExNoneBtn = document.getElementById('btnMktExNone');
  const mktSellBtn = document.getElementById('btnScanSellMarketShards');
  if (mktExAllBtn) mktExAllBtn.onclick = () => {
    document.querySelectorAll('.mktExGrp').forEach((el) => { el.checked = true; });
    collectConfigForm();
  };
  if (mktExNoneBtn) mktExNoneBtn.onclick = () => {
    document.querySelectorAll('.mktExGrp').forEach((el) => { el.checked = false; });
    collectConfigForm();
  };
  if (mktSellBtn) {
    mktSellBtn.onclick = async () => {
      mktSellBtn.disabled = true;
      const oldTxt = mktSellBtn.textContent;
      mktSellBtn.textContent = 'Đang quét...';
      try {
        collectConfigForm();
        if (dirtySettings && draftSettings) {
          await api('/api/settings', 'POST', draftSettings);
          dirtySettings = false;
        }
        const r = await api('/api/market-sell-shards/scan', 'POST');
        if (r.sold > 0) {
          toast(`💰 Đã bán ${r.sold} đơn mảnh HKMP (+${(r.earnedNet || 0).toLocaleString('vi-VN')} KNB sau phí 3%)`);
        } else {
          toast(`🛒 Quét ${r.ordersFound || 0} đơn (${r.validOrders || 0} đơn đạt giá/ngoại trừ) — chưa có acc khớp bán.`);
        }
      } catch (e) {
        toast(`Lỗi quét bán mảnh: ${e.message}`);
      } finally {
        mktSellBtn.textContent = oldTxt;
        mktSellBtn.disabled = false;
      }
    };
  }

  if (scanBtn) {
    scanBtn.onclick = async () => {
      setBusy(true);
      const oldTxt = scanBtn.textContent;
      scanBtn.textContent = 'Đang quét...';
      try {
        const r = await api('/api/hkmp-shards/scan', 'POST');
        state.hkmpShards = r;
        refreshHkmpShardBox();
        const t = r.totals || {};
        toast(`👑 Đã quét: Main có ${t.mainShardsTotal || 0} mảnh (${t.mainCraftableCount || 0} đủ ghép), phụ có ${t.cloneShardsTotal || 0} mảnh.`);
      } catch (e) {
        alert(e.message);
      } finally {
        scanBtn.textContent = oldTxt;
        setBusy(false);
      }
    };
  }
  const runSendMode = async (btn, mode, busyLabel, donePrefix, filter = null) => {
    setBusy(true);
    const oldTxt = btn.textContent;
    btn.textContent = busyLabel;
    try {
      const payload = { mode };
      if (filter && (filter.faction || (Array.isArray(filter.grps) && filter.grps.length > 0))) {
        payload.filterFaction = filter.faction || '';
        payload.filterGrps = filter.grps || [];
        payload.filterLabel = filter.label || '';
      }
      const r = await api('/api/hkmp-shards/send', 'POST', payload);
      if (r.report) state.hkmpShards = r.report;
      refreshHkmpShardBox();
      const skipList = Array.isArray(r.skipped) ? r.skipped : [];
      const skipNote = skipList.length ? ` (bỏ qua ${skipList.length}: ${skipList.map((s) => `${s.username}:${s.reason}`).join(', ')})` : '';
      if (r.sentPacks > 0 || r.unpackedPacks > 0) {
        toast(`${donePrefix}: ${r.sentMails || 0} thư · ${r.sentPacks} gói (${r.sentShards} mảnh); tự mở ${r.unpackedPacks} gói (+${r.unpackedShards} mảnh)${skipNote}!`);
      } else if (skipList.length > 0) {
        toast(`⚠️ Không gửi được mảnh HKMP${skipNote}.`);
      } else {
        toast(`Không có mảnh HKMP nào cần chuyển${filter?.label ? ` (${filter.label})` : (mode === 'BY_FACTION' ? ' theo phái' : ' về Main')}.`);
      }
    } catch (e) {
      alert(e.message);
    } finally {
      btn.textContent = oldTxt;
      setBusy(false);
    }
  };
  if (sendBtn) {
    sendBtn.onclick = () => runSendMode(sendBtn, 'TO_MAIN', 'Đang đóng gói & gửi...', '👑 Gom về Main xong');
  }
  if (factionBtn) {
    factionBtn.onclick = () => runSendMode(factionBtn, 'BY_FACTION', 'Đang luân chuyển...', '🔀 Luân chuyển theo phái xong');
  }
  if (targetBtn) {
    targetBtn.onclick = () => {
      const val = (targetSel ? targetSel.value : hkmpSelectedTarget) || '';
      hkmpSelectedTarget = val;
      if (!val) {
        toast('⚠️ Vui lòng chọn Phái hoặc Tên Bộ HKMP cần dồn!');
        return;
      }
      let filter = null;
      if (val.startsWith('faction:')) {
        const fac = val.slice('faction:'.length).trim();
        filter = { faction: fac, grps: [], label: `Phái ${fac}` };
      } else if (val.startsWith('grp:')) {
        const grp = Number(val.slice('grp:'.length));
        let setLabel = `Bộ #${grp}`;
        for (const f of HKMP_FACTION_SETS) {
          const hit = f.sets.find((s) => s.grp === grp);
          if (hit) { setLabel = `Bộ ${hit.name} (${f.faction.replace(/\s+(phái|Bang|Giáo|môn)$/i, '')})`; break; }
        }
        filter = { faction: '', grps: [grp], label: setLabel };
      }
      if (!filter) return;
      runSendMode(targetBtn, 'TO_MAIN', 'Đang quét & dồn...', `🎯 Dồn ${filter.label} xong`, filter);
    };
  }
  if (unpackBtn) {
    unpackBtn.onclick = async () => {
      setBusy(true);
      const oldTxt = unpackBtn.textContent;
      unpackBtn.textContent = 'Đang mở gói...';
      try {
        const r = await api('/api/hkmp-shards/unpack', 'POST');
        if (r.report) state.hkmpShards = r.report;
        refreshHkmpShardBox();
        toast(r.unpackedPacks > 0 || r.claimed > 0
          ? `📂 Main đã nhận ${r.claimed || 0} thư & mở ${r.unpackedPacks || 0} gói (+${r.unpackedShards || 0} mảnh)!`
          : 'Không có thư / gói mảnh HKMP mới trên acc Main.');
      } catch (e) {
        alert(e.message);
      } finally {
        unpackBtn.textContent = oldTxt;
        setBusy(false);
      }
    };
  }
}

function renderTowerTab(body, acc) {
  if (!draftSettings) resetDraftSettings();
  const ac = draftAcc?.autoConfig || {};
  const s = draftSettings || state.settings || {};
  const kiteVal = ['auto', 'melee', 'ranged', 'corner', 'off'].includes(ac.towerKiteMode) ? ac.towerKiteMode : 'auto';
  const curSkill = String(ac.mainSkillName || '');
  const skillOptsHtml = ['<option value="">-- Tự động (theo phái / mặc định) --</option>']
    .concat(DSTK_ATTACK_SKILLS.map((sk) => `<option value="${esc(sk.name)}" ${sk.name.toLowerCase() === curSkill.toLowerCase() ? 'selected' : ''}>${esc(sk.label)}</option>`)).join('');

  body.innerHTML = `
    <div class="grid-2">
      <fieldset><legend>Leo Tháp vô tận &amp; Thả diều · ${esc(acc ? (acc.charName || acc.username) : 'Chưa chọn')}</legend>
        <div class="form-row"><span class="lbl">Kiểu đánh Leo Tháp:</span>
          <select id="aTowerKiteMode">
            <option value="auto" ${kiteVal === 'auto' ? 'selected' : ''}>🤖 Tự nhận diện theo Chiêu đánh chính</option>
            <option value="melee" ${kiteVal === 'melee' ? 'selected' : ''}>⚔️ Cận chiến (MELEE)</option>
            <option value="ranged" ${kiteVal === 'ranged' ? 'selected' : ''}>🌀 Thả diều tầm xa (RANGED)</option>
            <option value="corner" ${kiteVal === 'corner' ? 'selected' : ''}>📐 Ôm góc (CORNER)</option>
            <option value="off" ${kiteVal === 'off' ? 'selected' : ''}>Tắt né đòn</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Chiêu đánh chính (47):</span>
          <select id="aMainSkill" style="flex:1">${skillOptsHtml}</select>
        </div>
        <div class="form-row" style="margin-top:6px;">
          <label class="ck" style="margin:0"><input type="checkbox" id="aTowerAntiStuck" ${ac.towerAntiStuck !== false ? 'checked' : ''} /> 🛡️ Chống kẹt Tháp (chết 3 lần / 8p) → ra ngoài:</label>
          <input type="number" id="aTowerStuckCooldown" min="2" max="180" value="${ac.towerStuckCooldownMin ?? 10}" style="width:52px" /> phút
        </div>
        <div class="form-row" style="margin-top:6px;">
          <span class="lbl">Giới hạn tầng / ngày:</span>
          <input type="number" id="aTowerDailyLimit" min="0" max="50000" step="50" value="${ac.towerDailyLimit ?? 500}" style="width:72px" />
          <span class="note" style="margin:0">(0 = không giới hạn · mặc định 500)</span>
        </div>
        <div class="form-row">
          <span class="lbl">Đủ tầng ngày thì:</span>
          <select id="aTowerAfterLimit">
            <option value="farm" ${ac.towerAfterLimitMode !== 'keep' ? 'selected' : ''}>⚔️ Chuyển sang Luyện công (Map)</option>
            <option value="keep" ${ac.towerAfterLimitMode === 'keep' ? 'selected' : ''}>🗼 Tiếp tục Leo Tháp</option>
          </select>
        </div>
        <div class="form-row" style="margin-top:6px;">
          <label class="ck" style="margin:0"><input type="checkbox" id="aAutoTowerEase" ${ac.autoTowerEase ? 'checked' : ''} /> 🎫 Tự mua &amp; dùng Lệnh Bài Hồi Tháp (50 KNB · 500 tầng dễ/ngày)</label>
        </div>
        <div class="note" style="margin-top:6px;">Tháp trên <code>volamidle.vn</code> là vô tận; khi chọn <b>Sau xong HĐ ngày = Leo Tháp</b> ở tab Auto, nhân vật sẽ tự leo &amp; thả diều theo chiêu đã chọn.</div>
      </fieldset>

      <fieldset><legend>Boss Hoàng Kim toàn cục (12:00 · 22:00 giờ VN)</legend>
        <label class="ck"><input type="checkbox" id="setBossHkOn" ${s.bossHkSchedulerEnabled !== false ? 'checked' : ''} /> Tự động ưu tiên Boss Hoàng Kim (12:00 &amp; 22:00)</label>
        <div class="form-row"><span class="lbl">Chiến thuật Boss:</span>
          <select id="setBossHkMode">
            <option value="AUTO" ${s.bossHkMode === 'AUTO' || !s.bossHkMode ? 'selected' : ''}>Tự động (1 IP: Tiếp sức / Đa IP: Bung full)</option>
            <option value="RELAY_WAVE" ${s.bossHkMode === 'RELAY_WAVE' ? 'selected' : ''}>Phương án A: Tiếp sức 2 đợt (1 IP)</option>
            <option value="ALL_GROUPS_BURST" ${s.bossHkMode === 'ALL_GROUPS_BURST' ? 'selected' : ''}>Phương án B: Bung toàn bộ cụm Proxy/VPN</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Chuẩn bị trước (phút):</span><input type="number" id="setBossHkPrep" min="1" max="10" value="${s.bossHkPrepMinutes ?? 3}" style="width:65px" /> <span class="note" style="margin:0">Đánh tối đa (0 = hết Boss):</span> <input type="number" id="setBossHkMaxFight" min="0" max="30" value="${s.bossHkMaxFightMinutes ?? 0}" style="width:65px" /></div>
        <div class="form-row"><span class="lbl">Giới hạn tab Bung full:</span><input type="number" id="setBossHkBurstTabs" min="4" max="128" value="${s.bossHkBurstMaxTabs ?? 8}" style="width:75px" /></div>
        <div class="note">Mỗi ngày 2 khung giờ Boss Hoàng Kim: <b>12:00</b> và <b>22:00</b> (giờ Việt Nam).</div>
      </fieldset>
    </div>
  `;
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
          <label class="ck"><input type="checkbox" id="fKeepRunning" ${d.keepRunningAfterDaily ? 'checked' : ''} /> 📌 Giữ chạy sau khi hết hoạt động ngày (không tự out)</label>
          <div class="form-row" style="margin-top:6px;">
            <button type="button" class="sm" data-acc-act="move-up">▲ Đẩy lên</button>
            <button type="button" class="sm" data-acc-act="move-down">▼ Đẩy xuống</button>
            <button type="button" class="sm" data-acc-act="new-acc">＋ Tạo TK mới</button>
            <button type="button" class="sm danger" data-acc-act="del-acc">✕ Xóa TK này</button>
          </div>
        ` : `<div class="note">Chưa chọn tài khoản.</div>`}
      </fieldset>

      <fieldset><legend>Nhóm IP / Proxy &amp; Sắp xếp danh sách (≤ ${state.settings?.maxAccountsPerIp || 4} acc / IP)</legend>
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
          <button type="button" class="sm" id="btnImportProxySync">📥 Nhập file đồng bộ Proxy từ PC</button>
          <input type="file" id="inpImportProxySync" accept=".json,application/json" style="display:none" />
        </div>
      </fieldset>
    </div>
  `;
  const impBtn = document.getElementById('btnImportProxySync');
  const impInp = document.getElementById('inpImportProxySync');
  if (impBtn && impInp) {
    impBtn.onclick = () => {
      impInp.value = '';
      impInp.click();
    };
    impInp.onchange = () => {
      const file = impInp.files && impInp.files[0];
      if (!file) return;
      const reader = new FileReader();
      reader.onload = async () => {
        try {
          const parsed = JSON.parse(String(reader.result || '{}'));
          const r = await api('/api/sync/import-proxy-mapping', 'POST', parsed);
          dirtyAcc = false;
          const lines = Array.isArray(r.details) ? r.details.join('\n') : '';
          toast(`Đã đồng bộ ${r.proxyGroupCount || 0} nhóm Proxy & ${r.updatedAccounts || 0} tài khoản!`);
          alert(`Đã đồng bộ thành công!\n• Nhóm Proxy: ${r.proxyGroupCount || 0}\n• Tài khoản đã gán: ${r.updatedAccounts || 0}${lines ? '\n\n' + lines : ''}`);
          if (typeof fetchState === 'function') await fetchState(true);
        } catch (e) {
          alert(`Lỗi nhập file đồng bộ Proxy: ${e.message || e}`);
        }
      };
      reader.readAsText(file, 'utf-8');
    };
  }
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
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Tốp Lv</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Tốp Boss</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Tốp Tháp</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Ghi chú / Nghẽn</th>
            </tr>
          </thead>
          <tbody>
            ${(() => {
              const lvRanked = [...auditRows]
                .map((x) => ({ id: x.id, lv: Number(x.runtime?.telemetry?.level || x.runtime?.lvl || 0) }))
                .filter((x) => x.lv > 0)
                .sort((x, y) => y.lv - x.lv);
              const lvRankMap = new Map(lvRanked.map((x, idx) => [x.id, { rank: idx + 1, lv: x.lv, total: lvRanked.length }]));
              return auditRows.map((a) => {
                const am = a.auditMetrics || {};
                const pinPrefix = a.keepRunningAfterDaily ? '📌 ' : '';
                const lr = lvRankMap.get(a.id);
                const lt = lr ? `${pinPrefix}#${lr.rank} (Lv.${lr.lv})` : '—';
                const bt = a.bossSpeedEval?.label || (a.dailyProgress?.bossAvgSec ? `${pinPrefix}~${a.dailyProgress.bossAvgSec}s` : '—');
                const tt = a.towerSpeedEval?.label || (a.dailyProgress?.towerSpeedFpm ? `${pinPrefix}${a.dailyProgress.towerSpeedFpm}t/p` : '—');
                const sectTag = a.sectShort ? `<span class="tag-sect">${esc(a.sectShort)}</span>` : '';
                return `<tr>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;"><b>${esc(a.charName || a.username)}</b>${sectTag}</td>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;"><b>${fmtNum(am.knbSentToday || 0)}</b> <span class="note">/ ${fmtNum(a.stats?.totalKnbSent || 0)}</span></td>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;">${am.runMinutesToday || 0}p</td>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;font-weight:600;color:${(am.knbPerHour || 0) > 0 ? 'var(--green)' : 'var(--muted)'};">${am.knbPerHour ? fmtNum(am.knbPerHour) : '0'}</td>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;">${esc(lt)}</td>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;">${esc(bt)}</td>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;">${esc(tt)}</td>
                  <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;">${esc(am.bottleneck || 'Ổn định')}</td>
                </tr>`;
              }).join('');
            })()}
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

  const ldg = qSum.knbLedger || { byAccount: {}, totals: {} };
  const ldgT = ldg.totals || {};
  const ldgByAcc = ldg.byAccount || {};
  const ldgRows = auditRows.map((a) => {
    const r = ldgByAcc[a.id] || {};
    const ktc = Number(r.ktcBought) || Number(a.runtime?.telemetry?.knbBoughtToday) || 0;
    const ktcColor = ktc >= 1000 ? 'var(--green)' : (ktc > 0 ? '#b45309' : '#b91c1c');
    const wbDmg = Number(r.wbDamage) || Number(a.runtime?.telemetry?.wbDamage) || 0;
    const wbSlots = Array.isArray(r.wbHit1mSlots) ? r.wbHit1mSlots.length : 0;
    const wbTxt = wbSlots > 0 ? `<b style="color:var(--green);">✓ ${wbSlots}× (+${wbSlots * 50}K)</b>` : (wbDmg > 0 ? `<span style="color:#b45309;">${Math.round(wbDmg / 1000).toLocaleString('vi-VN')}K</span>` : '—');
    const lootTxt = ((Number(r.vaFunneledVac) || 0) + (Number(r.vaFunneledTtch) || 0)) > 0
      ? `${Number(r.vaFunneledVac) || 0}R / ${Number(r.vaFunneledTtch) || 0}H`
      : '—';
    return `<tr>
      <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;"><b>${esc(a.charName || a.username)}</b></td>
      <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;color:${ktcColor};font-weight:600;">${ktc}/1000</td>
      <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;">${Number(r.goldSetCount) ? `${r.goldSetCount} bộ (+${fmtNum(r.goldSetKim || 0)}K)` : '—'}</td>
      <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;">${wbTxt}</td>
      <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;">${(Number(r.vaPaidSpent) || 0) + (Number(r.vaChestsOpened) || 0) * 25 > 0 ? `-${fmtNum((Number(r.vaPaidSpent) || 0) + (Number(r.vaChestsOpened) || 0) * 25)}K` : '—'}</td>
      <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;">${Number(r.mailSentKnb) > 0 ? fmtNum(r.mailSentKnb) : '—'}</td>
      <td style="padding:3px 6px;border-bottom:1px solid #f0f0f0;text-align:right;">${lootTxt}</td>
    </tr>`;
  }).join('');
  const knbLedgerHtml = `
    <fieldset><legend>💹 Sổ Cái KNB &amp; Boss Thế Giới 1M Hôm Nay (${esc(ldg.vnDate || qSum.vnDate || '')})</legend>
      <div class="grid-3" style="margin-bottom:6px;">
        <div>Mua KTC (Bạc→KNB): <b class="st-g">+${fmtNum(ldgT.ktcBought || 0)} KNB</b></div>
        <div>Thu hồi bộ HKC: <b class="st-g">+${fmtNum(ldgT.goldSetKim || 0)} KNB</b> (${ldgT.goldSetCount || 0} bộ)</div>
        <div>Boss TG mốc 1M: <b class="st-g">+${fmtNum(ldgT.wbKimEst || 0)} KNB</b> (${ldgT.wbHit1mCount || 0} lượt)</div>
        <div>Chi VA (lượt + chìa): <b style="color:#b91c1c;">-${fmtNum((ldgT.vaPaidSpent || 0) + (ldgT.vaChestsOpened || 0) * 25)} KNB</b></div>
        <div>Lãi ròng ước tính: <b style="color:${(ldgT.netKnbEst || 0) >= 0 ? 'var(--green)' : '#b91c1c'};">${(ldgT.netKnbEst || 0) >= 0 ? '+' : ''}${fmtNum(ldgT.netKnbEst || 0)} KNB</b></div>
        <div>VA đã gom về Main: <b>${ldgT.vaFunneledVac || 0} Rương · ${ldgT.vaFunneledTtch || 0} Hồn</b></div>
      </div>
      <div style="overflow:auto;max-height:160px;border:1px solid #e5e7eb;">
        <table style="width:100%;border-collapse:collapse;font-size:11px;">
          <thead>
            <tr style="background:#f5f7fa;text-align:left;">
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;">Nhân vật</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">KTC /1000</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">Thu hồi HKC</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">Boss TG 1M</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">Chi VA</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">Dồn Thư</th>
              <th style="padding:3px 6px;border-bottom:1px solid #d9d9d9;text-align:right;">Rương/Hồn</th>
            </tr>
          </thead>
          <tbody>${ldgRows}</tbody>
        </table>
      </div>
    </fieldset>`;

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
    ${knbLedgerHtml}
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
  const selName = String(selAcc?.charName || selAcc?.username || '').trim().toLowerCase();
  const rows = (state.logs || []).filter((l) => {
    if (logFilter !== 'SELECTED' || !selAcc) return true;
    if (l.accountId === selAcc.id) return true;
    return Boolean(selName) && String(l.tag || '').toLowerCase().includes(selName);
  });
  box.innerHTML = rows.map((l) => {
    const t = new Date(l.at).toLocaleTimeString('vi-VN', { hour12: false });
    const cls = l.level === 'success' ? 'log-success' : l.level === 'warn' ? 'log-warn' : l.level === 'error' ? 'log-error' : '';
    return `<div class="log-line ${cls}"><span class="log-time">[${t}]</span><span class="log-tag">[${esc(l.tag)}]</span>${esc(l.message)}</div>`;
  }).join('');
  if (nearBottom) box.scrollTop = box.scrollHeight;
}

const dailyReportCache = new Map();
let dailyReportData = null;
let dailyReportLoading = false;
let dailyReportScopeKey = '';
let dailyReportReqSeq = 0;

function getActiveDailyReportScope() {
  const selAcc = getSelectedAccount();
  if (logFilter === 'SELECTED' && selAcc && selAcc.id) return selAcc.id;
  return 'ALL';
}

function formatKnbBreakdown(items) {
  if (!Array.isArray(items) || !items.length) return 'không có';
  return items.slice(0, 6).map((it) => `${esc(it.source)}: ${fmtNum(it.amount)}`).join(' · ');
}

function formatBossSlots(slots) {
  if (!slots || typeof slots !== 'object') return 'chưa có';
  const order = ['12h', '20h', '22h'];
  const keys = [...order.filter((k) => slots[k]), ...Object.keys(slots).filter((k) => !order.includes(k))];
  if (!keys.length) return 'chưa có';
  return keys.map((k) => `${esc(k)}: ${slots[k].rank > 0 ? `Top ${slots[k].rank}` : 'đã tham gia'}`).join('; ');
}

function renderDailyReportBoxHtml() {
  const wantScope = getActiveDailyReportScope();
  const selAcc = getSelectedAccount();
  const cached = dailyReportCache.get(wantScope);
  const data = (dailyReportData && dailyReportData.scope === wantScope)
    ? dailyReportData
    : (cached ? cached.data : null);
  if (dailyReportLoading && dailyReportScopeKey === wantScope && !data) {
    return '<div class="note" style="margin:2px 0;">⏳ Đang tải thống kê chuẩn từ server...</div>';
  }
  const agg = data && data.aggregate;
  if (!agg || !agg.onlineCount) {
    if (logFilter === 'SELECTED' && selAcc) {
      return `<div class="note" style="margin:2px 0;">Tài khoản <b>${esc(selAcc.charName || selAcc.username)}</b> đang offline hoặc chưa vào game. Bấm <b>Làm mới từ server</b> khi acc online.</div>`;
    }
    return '<div class="note" style="margin:2px 0;">Chưa có dữ liệu (tài khoản đang offline hoặc chưa vào game). Bấm <b>Làm mới từ server</b> khi acc online.</div>';
  }
  const isSingle = data.scope !== 'ALL';
  const shardTxt = (Array.isArray(agg.shards?.items) && agg.shards.items.length)
    ? agg.shards.items.map((it) => `${esc(it.name)}${it.count > 1 ? ` ×${it.count}` : ''} (${esc(it.note || 'Khác')})`).join(', ')
    : 'chưa có';
  const wbHtml = (Array.isArray(agg.worldBoss) && agg.worldBoss.length)
    ? (isSingle
      ? formatBossSlots(agg.worldBoss[0].slots)
      : agg.worldBoss.map((b) => `<b>${esc(b.charName)}</b> (${formatBossSlots(b.slots)})`).join(' | '))
    : '12h: -; 22h: -';
  const towerTxt = isSingle
    ? `<b>${fmtNum(agg.tower?.today || 0)}/${fmtNum(agg.tower?.limit || 500)}</b> tầng · Kỷ lục: <b>${fmtNum(agg.tower?.best || 0)}</b>`
    : `Tổng <b>+${fmtNum(agg.tower?.today || 0)}</b> tầng (${agg.onlineCount} acc) · Kỷ lục cao nhất: <b>${fmtNum(agg.tower?.best || 0)}</b>`;
  const vaR = agg.vaRuns;
  const vaRunsTxt = vaR
    ? `Free <b>${fmtNum(vaR.free)}/${fmtNum(vaR.freeLimit)}</b> · KNB <b>${fmtNum(vaR.paid)}/${fmtNum(vaR.paidLimit)}</b>`
    : '<span class="note" style="margin:0;">chưa có dữ liệu</span>';
  return `
    <div style="display:grid;gap:3px;font-size:12px;line-height:1.4;">
      <div>💸 KNB sử dụng: <b class="st-r">${fmtNum(agg.knbSpent?.total || 0)}</b> <span class="note" style="margin:0;">(${formatKnbBreakdown(agg.knbSpent?.items)})</span></div>
      <div>💰 KNB kiếm được: <b class="st-g">${fmtNum(agg.knbEarned?.total || 0)}</b> <span class="note" style="margin:0;">(${formatKnbBreakdown(agg.knbEarned?.items)})</span></div>
      <div>🗼 Số tầng Tháp đã leo / kỷ lục: ${towerTxt}</div>
      <div>⛩️ Vượt Ải hôm nay: ${vaRunsTxt}</div>
      <div>🧩 Mảnh HKMP kiếm được: <b>${fmtNum(agg.shards?.total || 0)} mảnh</b> <span class="note" style="margin:0;">— ${shardTxt}</span></div>
      <div>🐉 Boss HK đã ăn: ${wbHtml}</div>
    </div>
  `;
}

async function fetchDailyReport(force = false) {
  const scope = getActiveDailyReportScope();
  const cached = dailyReportCache.get(scope);
  if (!force && cached && (Date.now() - cached.fetchedAt) < 60000) {
    dailyReportData = cached.data;
    dailyReportScopeKey = scope;
    dailyReportLoading = false;
    const boxCached = document.getElementById('dailyReportBox');
    if (boxCached) boxCached.innerHTML = renderDailyReportBoxHtml();
    return;
  }
  if (dailyReportLoading && dailyReportScopeKey === scope && !force) return;
  const seq = ++dailyReportReqSeq;
  dailyReportLoading = true;
  dailyReportScopeKey = scope;
  dailyReportData = cached ? cached.data : null;
  const box = document.getElementById('dailyReportBox');
  if (box) box.innerHTML = renderDailyReportBoxHtml();
  try {
    const qs = new URLSearchParams({ accountId: scope });
    if (force) qs.set('force', '1');
    const res = await api('/api/daily-report?' + qs.toString(), 'GET');
    if (seq !== dailyReportReqSeq) return;
    dailyReportCache.set(scope, { data: res, fetchedAt: Date.now() });
    dailyReportData = res;
  } catch (e) {
    if (seq !== dailyReportReqSeq) return;
    dailyReportData = null;
  } finally {
    if (seq === dailyReportReqSeq) {
      dailyReportLoading = false;
      const boxNow = document.getElementById('dailyReportBox');
      if (boxNow) boxNow.innerHTML = renderDailyReportBoxHtml();
    }
  }
}

function renderLogsTab(body) {
  const selAcc = getSelectedAccount();
  const selLabel = selAcc ? (selAcc.charName || selAcc.username) : 'chưa chọn';
  const scopeLabel = logFilter === 'SELECTED' ? `Chỉ acc đang chọn: ${selLabel}` : 'Tổng hợp tất cả acc online';
  body.innerHTML = `
    <fieldset style="margin-bottom:6px;"><legend>📊 Thống kê ngày (Chuẩn server · ${esc(scopeLabel)})</legend>
      <div class="form-row" style="margin:0 0 4px;">
        <button type="button" class="sm ${logFilter === 'SELECTED' ? 'primary' : ''}" data-log-act="filter-sel">👤 Chỉ acc đang chọn (${esc(selLabel)})</button>
        <button type="button" class="sm ${logFilter === 'ALL' ? 'primary' : ''}" data-log-act="filter-all">👥 Tất cả acc</button>
        <button type="button" class="sm" data-log-act="refresh-report">🔄 Làm mới từ server</button>
      </div>
      <div class="note" style="margin:0 0 4px;">Nguồn: Lịch sử Kim, Lịch sử Thư, Thông Thiên Tháp &amp; Boss HK</div>
      <div id="dailyReportBox">${renderDailyReportBoxHtml()}</div>
    </fieldset>
    <fieldset><legend>Nhật ký Hoạt động &amp; Dồn tài nguyên trực tiếp</legend>
      <div class="form-row" style="margin:0 0 6px;">
        <span class="note" style="margin:0;">Đang lọc theo: <b>${esc(scopeLabel)}</b></span>
        <button type="button" class="sm" data-log-act="clear-ui">Xóa hiển thị</button>
      </div>
      <div class="logs-box" id="logsBox"></div>
    </fieldset>
  `;
  renderLogs();
  void fetchDailyReport(false);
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
        <label class="ck"><input type="checkbox" id="setHumanMode" ${s.humanMode ? 'checked' : ''} /> 🤖 Tôi không phải Robot <span class="note" style="margin:0">(giãn nhịp đăng nhập &amp; gửi Thư ngẫu nhiên tự nhiên hơn)</span></label>
        <label class="ck"><input type="checkbox" id="setBlockAssets" ${s.blockHeavyAssets !== false ? 'checked' : ''} /> Chặn Ảnh, Âm thanh &amp; Font tiết kiệm RAM</label>
        <label class="ck"><input type="checkbox" id="setLightCanvas" ${s.disableCanvasRender !== false ? 'checked' : ''} /> Giảm hiệu ứng Canvas + Tắt GPU/CSS animation</label>
        <div class="form-row"><span class="lbl">Nhịp Render (ms):</span><input type="number" id="setFps" min="50" max="500" value="${s.fpsHeadlessMs || 150}" style="width:72px" /> <span class="note" style="margin:0">(130–160ms, tốc độ game 1.0x)</span></div>
        <div class="form-row"><span class="lbl">Link Game:</span><input type="text" id="setUrl" value="${esc(s.gameUrl || 'https://volamidle.vn/')}" style="flex:1;min-width:160px" /></div>
        <div class="form-row" style="margin-top:6px;padding-top:6px;border-top:1px dashed #ddd;">
          <span class="note" id="batteryStatusText" style="margin:0;flex:1">${esc(batText)}</span>
          <button type="button" class="sm primary" id="btnBatteryOpt">🔋 Cấp quyền chạy nền 24/7</button>
        </div>
        <div class="form-row" style="margin-top:6px;padding-top:6px;border-top:1px dashed #ddd;gap:6px;">
          <button type="button" class="sm" id="btnViewCrashLog">📋 Xem Crash Log</button>
          <button type="button" class="sm" id="btnClearCrashLog">🧹 Xóa Crash Log</button>
        </div>
        <pre id="crashLogBox" style="display:none;max-height:160px;overflow:auto;background:#0f172a;color:#e2e8f0;padding:6px;border-radius:4px;font-size:10px;white-space:pre-wrap;margin-top:4px;"></pre>
      </fieldset>

      <fieldset><legend>Xoay ca, Hàng chờ &amp; Tiết kiệm slot</legend>
        <div class="form-row"><span class="lbl">Điều phối hàng chờ:</span>
          <select id="setSchedulerMode">
            <option value="DYNAMIC_QUEUE" ${s.schedulerMode === 'DYNAMIC_QUEUE' || !s.schedulerMode ? 'selected' : ''}>Cuốn chiếu từng acc xong là out</option>
            <option value="KEEP_ALL_RUNNING" ${s.schedulerMode === 'KEEP_ALL_RUNNING' ? 'selected' : ''}>Duy trì chạy tất cả các acc</option>
            <option value="FIXED_SHIFT" ${s.schedulerMode === 'FIXED_SHIFT' ? 'selected' : ''}>Xoay ca cứng theo phút</option>
          </select>
        </div>
        <div class="form-row"><span class="lbl">Giới hạn IP / Tab / Trễ:</span><input type="number" id="setMaxPerIp" min="1" max="4" value="${s.maxAccountsPerIp ?? 4}" style="width:46px" title="Số tài khoản tối đa chạy cùng lúc trên 1 IP (1–4)" /> /IP · <input type="number" id="setMaxTabs" min="0" max="24" value="${s.maxConcurrentTabs ?? 4}" style="width:52px" title="Tổng tab tối đa trên điện thoại (4–8 mượt & tiết kiệm pin, tới 24 khi dùng nhiều Proxy)" /> tab · <input type="number" id="setStagger" min="1000" max="30000" value="${s.staggerLoginMs || 5000}" style="width:66px" /> ms</div>
        <div class="form-row"><span class="lbl">Ca (p) / Làm mới / Giới hạn:</span><input type="number" id="setShiftMin" min="10" max="720" value="${s.shiftDurationMinutes || 90}" style="width:56px" /> / <input type="number" id="setReload" min="30" max="1440" value="${s.softReloadMinutes || 60}" style="width:58px" /> / <input type="number" id="setMaxAccMin" min="15" max="720" value="${s.maxMinutesPerAccount || 120}" style="width:58px" /> p</div>
        <label class="ck"><input type="checkbox" id="setShiftOn" ${s.shiftRotationEnabled !== false ? 'checked' : ''} /> Bật tự Xoay ca khi vượt giới hạn acc / IP</label>
        <label class="ck"><input type="checkbox" id="setShiftEarly" ${s.autoSwitchWhenDailyDone !== false ? 'checked' : ''} /> Đổi ca sớm ngay khi xong hoạt động &amp; đã dồn Thư</label>
        <label class="ck"><input type="checkbox" id="setMainYield" ${s.mainYieldSlotWhenDone !== false ? 'checked' : ''} /> Tài khoản Main cũng tự out nhường slot khi xong</label>
        <label class="ck" style="color:#0b5cad;font-weight:600;"><input type="checkbox" id="setSmartScale8to16" ${s.smartScale8to16 ? 'checked' : ''} /> 🔄 Chế độ thông minh 4 &lt;-&gt; 8 (tự co tab khi xong ngày giảm RAM/CPU, mở full giờ Boss HK)</label>
      </fieldset>
    </div>
  `;
}

function computeVuotAiViewData() {
  const s = state.settings || {};
  const vaCfg = s.vuotAi || {};
  const va = state.vuotAi || {};
  const accs = (state.accounts || []).filter((a) => a.enabled !== false);
  const pf = va.preflight || { ok: true, issues: [], warnings: [] };
  const snaps = va.snapshots || {};
  const hist = Array.isArray(state.vuotAiHistory) ? state.vuotAiHistory : [];
  const selectedMembers = new Set(Array.isArray(vaCfg.memberAccountIds) ? vaCfg.memberAccountIds : (va.memberIds || []));
  const leaderId = vaCfg.leaderAccountId || va.leaderId || (accs[0]?.id || '');

  const modeBadge = va.mode === 'reflect' || Number(va.stage) === 27
    ? ' <b style="color:#c62828;">[PHẢN DAME]</b>'
    : (va.mode === 'stun' || Number(va.stage) === 10 ? ' <b style="color:#d97706;">[CHOÁNG]</b>' : '');
  const phaseLabel = va.phase === 'active'
    ? `Đang chiến đấu · Ải <b>${Number(va.stage) || 0}/29</b>${modeBadge}`
    : (va.phase === 'lobby' ? `Đang chờ trong phòng <b>${esc(va.code || '—')}</b>` : 'Nghỉ / Chưa vào trận');
  const stepHtml = va.stepText
    ? `<div class="note" style="color:#0369a1;margin:4px 0 0;"><b>${esc(va.stepText)}</b></div>`
    : '';
  const codeHtml = va.code
    ? `<div style="margin-top:4px;font-size:12px;">🔐 Mật khẩu phòng (6 số): <b style="color:#b45309;letter-spacing:1px;">${esc(va.code)}</b> <button type="button" id="vaBtnCopyCode" class="sm" style="padding:1px 6px;">📋 Chép</button></div>`
    : '';
  const issuesHtml = (pf.issues || []).length
    ? `<div class="note" style="color:#b91c1c;margin:6px 0 0;">⚠️ Chưa đủ điều kiện: ${(pf.issues || []).map((x) => esc(x)).join(' · ')}</div>`
    : `<div class="note" style="color:#15803d;margin:6px 0 0;">✓ Sẵn sàng Vượt Ải (đã qua kiểm tra Boss HK / Vạn / Proxy / Khóa GD).</div>`;
  const warnHtml = (pf.warnings || []).length
    ? `<div class="note" style="color:#b45309;margin:4px 0 0;">ℹ️ ${(pf.warnings || []).map((x) => esc(x)).join(' · ')}</div>`
    : '';
  const errHtml = va.lastError
    ? `<div class="note" style="color:#b91c1c;margin:4px 0 0;">Lỗi gần nhất: ${esc(va.lastError)}</div>`
    : '';
  const readyBannerHtml = va.readyToStart && va.phase === 'lobby'
    ? `<div style="margin:6px 0 0;padding:6px 8px;border:1px solid #16a34a;border-radius:4px;background:#dcfce7;color:#14532d;font-weight:700;font-size:12px;">🔔 ĐỦ ${Number(va.readyCount) || 0}/${Number(va.expectedCount) || 0} ACC SẴN SÀNG TRONG PHÒNG #${esc(va.code || '')} — Bấm [⚔️ 2. Bắt đầu Vượt Ải] ngay!</div>`
    : '';
  const liveSummaryHtml = `<div style="font-size:12px;">Trạng thái: ${phaseLabel}</div>${readyBannerHtml}${stepHtml}${codeHtml}${issuesHtml}${warnHtml}${errHtml}`;

  const histRows = hist.length
    ? hist.map((h) => {
      const t = h.at ? new Date(h.at).toLocaleString('vi-VN', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit' }) : '';
      const badge = h.cleared29 ? '<b style="color:#15803d;">✓ 29/29</b>' : `Ải ${Number(h.stageReached) || 0}/29`;
      return `<div class="note" style="margin:2px 0;border-bottom:1px dashed #eee;padding-bottom:2px;">[${esc(t)}] ${badge} · ${h.pay ? '100 Kim' : 'Miễn phí'} · ${esc((h.members || []).join(', '))}${h.note ? ` · ${esc(h.note)}` : ''}</div>`;
    }).join('')
    : '<div class="note">Chưa có lịch sử Vượt Ải.</div>';

  const rowParts = accs.map((a) => {
    const rt = a.runtime || {};
    const tel = rt.telemetry || {};
    const sn = snaps[a.id] || {};
    const isInspect = rt.status === 'PAUSED_VISIBLE';
    const isOnline = rt.status === 'RUNNING' || isInspect;
    const statusBadge = isInspect
      ? '<b style="color:#2563eb;">👁 XEM</b>'
      : (isOnline ? '<b style="color:#15803d;">🟢 ON</b>' : '<b style="color:#999;">⚫ OFF</b>');
    const goldV = Number(rt.gold || 0);
    const knb = typeof sn.knb === 'number' ? sn.knb : Number(rt.knb || 0);
    const freeTxt = typeof sn.freeLeft === 'number' ? sn.freeLeft : '?';
    const paidTxt = typeof sn.paidLeft === 'number' ? sn.paidLeft : '?';
    const vaRunsObj = (sn.serverState && sn.serverState.runs) || tel.vaRuns || null;
    const vaRunsBadge = vaRunsObj
      ? `VA: Free ${Number(vaRunsObj.free) || 0}/${Number(vaRunsObj.freeLimit ?? 2) || 2} | KNB ${Number(vaRunsObj.paid) || 0}/${Number(vaRunsObj.paidLimit ?? 2) || 2}`
      : `MP:${freeTxt} Mua:${paidTxt}`;
    const vac = typeof sn.chests === 'number' ? sn.chests : (Number(tel.vuotAiChests) || 0);
    const vak = typeof sn.keys === 'number' ? sn.keys : (Number(tel.vuotAiKeys) || 0);
    const ttch = typeof sn.souls === 'number' ? sn.souls : (Number(tel.vuotAiSouls) || 0);
    const hpTxt = typeof sn.hpPct === 'number' ? `${sn.hpPct}%` : '?';
    const rawAct = String(rt.actionStatus || rt.phase || '').trim();
    const inRoom = Boolean(sn.inRoom || sn.roomJoined || sn.phase === 'lobby' || sn.serverInRoom);
    const inLobbyNow = va.phase === 'lobby' && Boolean(va.code);
    let locBadge = '';
    if (!isOnline) locBadge = '<span style="color:#999;">Ngoại tuyến</span>';
    else if (sn.isDead) locBadge = '<b style="color:#b91c1c;">💀 Đã gục</b>';
    else if (sn.inVuotAi && (Number(sn.stage) === 27 || sn.mode === 'reflect')) locBadge = `<b style="color:#c62828;">🛡 Ải 27 Phản dame</b>`;
    else if (sn.inVuotAi || sn.phase === 'active') locBadge = `<b style="color:#0f766e;">⚔️ Ải ${Number(sn.stage) || Number(va.stage) || 0}/29</b>`;
    else if (inRoom && (sn.inTower || sn.inDungeon)) locBadge = `<b style="color:#b45309;">🚪 Phòng #${esc(sn.code || va.code || '')} · ⚠️ Còn ở ${sn.inTower ? 'Tháp' : 'PB'}</b>`;
    else if (inRoom) locBadge = `<b style="color:#2563eb;">🚪 Phòng #${esc(sn.code || va.code || '')} ✓</b>`;
    else if (sn.ok === false && sn.error && sn.error !== 'offline') locBadge = `<b style="color:#b91c1c;">⚠️ Lỗi đọc tab (${esc(sn.error)})</b>`;
    else if (inLobbyNow && selectedMembers.has(a.id)) {
      const hint = sn.inTower ? ' · Đang ở Tháp'
        : (sn.inDungeon ? ' · Đang ở PB'
          : (sn.inTown ? ' · Biện Kinh'
            : (sn.mapName ? ` · ${esc(sn.mapName)}`
              : (rawAct ? ` · ${esc(rawAct.slice(0, 28))}` : ''))));
      locBadge = `<b style="color:#b91c1c;">❌ Chưa vào phòng</b><span style="color:#64748b;">${hint}</span>`;
    } else if (sn.inTower) locBadge = '<span style="color:#b45309;">⚠️ Đang ở Tháp</span>';
    else if (sn.inDungeon) locBadge = '<span style="color:#b45309;">⚠️ Đang ở PB/Boss</span>';
    else if (sn.inTown) locBadge = '<span style="color:#15803d;">📍 Biện Kinh</span>';
    else if (sn.mapName) locBadge = `<span>🗺 ${esc(sn.mapName)}</span>`;
    else if (rawAct) locBadge = `<span style="color:#475569;">${esc(rawAct.slice(0, 34))}</span>`;
    else locBadge = '<span style="color:#64748b;">⏳ Chờ làm mới</span>';
    const joinErrTxt = (sn.joinError && !inRoom) ? `⚠️ Lỗi vào phòng: ${sn.joinError}` : '';
    return {
      acc: a,
      badgeHtml: `${statusBadge} · ${locBadge}`,
      statsText: `❤️ ${hpTxt} · ${goldV.toLocaleString('vi-VN')}v · ${knb.toLocaleString('vi-VN')} KNB · ${vaRunsBadge} · Rương:${vac} Chìa:${vak} Hồn:${ttch}`,
      joinErrTxt
    };
  });

  const canBegin = Boolean(va.readyToStart && va.phase === 'lobby');
  const missingCnt = va.phase === 'lobby' ? Math.max(0, (Number(va.expectedCount) || 0) - (Number(va.readyCount) || 0)) : 0;
  const canRecall = Boolean(va.phase === 'lobby' && va.code && missingCnt > 0);
  return { vaCfg, va, accs, selectedMembers, leaderId, liveSummaryHtml, histRows, rowParts, canBegin, missingCnt, canRecall };
}

function bindVaCopyCode() {
  document.getElementById('vaBtnCopyCode')?.addEventListener('click', () => {
    const c = String((state.vuotAi || {}).code || '');
    if (c && navigator.clipboard) navigator.clipboard.writeText(c).then(() => toast(`Đã chép mã phòng: ${c}`)).catch(() => {});
  });
}

function patchVuotAiLiveOnly(body) {
  const data = computeVuotAiViewData();
  const curSig = data.accs.map((a) => a.id).join(',');
  if (body.dataset.vaAccSig !== curSig) {
    renderVuotAiTab(body);
    return;
  }
  const sumEl = document.getElementById('vaLiveStatusSummary');
  if (sumEl) {
    sumEl.innerHTML = data.liveSummaryHtml;
    bindVaCopyCode();
  }
  if (data.va.readyToStart && data.va.phase === 'lobby' && data.va.code && window.__vaLastNotifiedCode !== data.va.code) {
    window.__vaLastNotifiedCode = data.va.code;
    setTimeout(() => toast(`🔔 ĐỦ ${data.va.readyCount}/${data.va.expectedCount} ACC SẴN SÀNG phòng #${data.va.code} — Bấm Bắt đầu!`), 50);
  }
  const recallBtn = document.getElementById('vaBtnRecall');
  if (recallBtn) {
    recallBtn.disabled = !data.canRecall;
    recallBtn.textContent = `📢 Gọi lại acc chưa vào${data.canRecall ? ` (${data.missingCnt})` : ''}`;
    recallBtn.style.cssText = data.canRecall ? 'background:#fef3c7;border-color:#d97706;color:#92400e;font-weight:700;' : '';
  }
  const beginBtn = document.getElementById('vaBtnBegin');
  if (beginBtn) {
    beginBtn.disabled = !data.canBegin;
    beginBtn.className = `sm ${data.canBegin ? 'success' : ''}`;
    beginBtn.textContent = `⚔️ 2. Bắt đầu Vượt Ải${data.va.phase === 'lobby' ? ` (${Number(data.va.readyCount) || 0}/${Number(data.va.expectedCount) || 0})` : ''}`;
    beginBtn.style.cssText = data.canBegin ? 'font-weight:700;border-width:2px;' : '';
  }
  const codeInput = document.getElementById('vaRoomCodeInput');
  if (codeInput && document.activeElement !== codeInput && data.va.code) {
    codeInput.value = data.va.code;
  }
  for (const rp of data.rowParts) {
    const id = rp.acc.id;
    const badgeEl = body.querySelector(`[data-va-badge="${CSS.escape ? CSS.escape(id) : id}"]`);
    if (badgeEl) badgeEl.innerHTML = rp.badgeHtml;
    const statsEl = body.querySelector(`[data-va-stats="${CSS.escape ? CSS.escape(id) : id}"]`);
    if (statsEl) statsEl.textContent = rp.statsText;
    const errEl = body.querySelector(`[data-va-err="${CSS.escape ? CSS.escape(id) : id}"]`);
    if (errEl) {
      errEl.textContent = rp.joinErrTxt;
      errEl.style.display = rp.joinErrTxt ? 'block' : 'none';
    }
  }
  const histEl = document.getElementById('vaHistList');
  if (histEl) histEl.innerHTML = data.histRows;
}

function renderVuotAiTab(body) {
  const { vaCfg, va, accs, selectedMembers, leaderId, liveSummaryHtml, histRows, rowParts, canBegin, missingCnt, canRecall } = computeVuotAiViewData();
  body.dataset.vaAccSig = accs.map((a) => a.id).join(',');

  const memberRows = rowParts.map((rp) => {
    const a = rp.acc;
    const rt = a.runtime || {};
    const tel = rt.telemetry || {};
    const sn = (va.snapshots || {})[a.id] || {};
    const checked = selectedMembers.has(a.id) ? 'checked' : '';
    const label = a.charName || rt.charName || a.username;
    const sect = a.sectShort || rt.sectShort || '';
    const lvl = tel.level || sn.level || '';
    const mMode = (vaCfg.memberReflectSkillModes && typeof vaCfg.memberReflectSkillModes === 'object')
      ? String(vaCfg.memberReflectSkillModes[a.id] || '')
      : '';
    return `
      <div class="va-member-row" style="display:flex;flex-direction:column;gap:2px;padding:5px 6px;border:1px solid #e5e7eb;border-radius:4px;margin-bottom:4px;background:#fff;font-weight:normal;">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:6px;flex-wrap:wrap;">
          <label style="cursor:pointer;margin:0;"><input type="checkbox" class="va-member-chk" value="${esc(a.id)}" ${checked}> <b>${esc(label)}</b>${sect ? ` (${esc(sect)})` : ''}${lvl ? ` Lv.${esc(lvl)}` : ''}</label>
          <div style="display:flex;align-items:center;gap:6px;">
            <select class="va-member-reflect-skill" data-acc-id="${esc(a.id)}" title="Chiêu riêng Ải 27 cho nhân vật này" style="font-size:11px;padding:1px 4px;">
              <option value="" ${!['auto', '1x', '3x', '150x'].includes(mMode) ? 'selected' : ''}>Ải 27: Theo chung</option>
              <option value="auto" ${mMode === 'auto' ? 'selected' : ''}>Ải 27: Tự động</option>
              <option value="1x" ${mMode === '1x' ? 'selected' : ''}>Ải 27: Chiêu 1x</option>
              <option value="3x" ${mMode === '3x' ? 'selected' : ''}>Ải 27: Chiêu 3x</option>
              <option value="150x" ${mMode === '150x' ? 'selected' : ''}>Ải 27: Chiêu 150x</option>
            </select>
            <span data-va-badge="${esc(a.id)}" style="font-size:11px;white-space:nowrap;">${rp.badgeHtml}</span>
          </div>
        </div>
        <div data-va-stats="${esc(a.id)}" class="note" style="margin:0 0 0 20px;">${esc(rp.statsText)}</div>
        <div data-va-err="${esc(a.id)}" class="note" style="margin:0 0 0 20px;color:#b91c1c;display:${rp.joinErrTxt ? 'block' : 'none'};">${esc(rp.joinErrTxt)}</div>
      </div>
    `;
  }).join('') || '<div class="note">Chưa có tài khoản nào.</div>';

  if (va.readyToStart && va.phase === 'lobby' && va.code && window.__vaLastNotifiedCode !== va.code) {
    window.__vaLastNotifiedCode = va.code;
    setTimeout(() => toast(`🔔 ĐỦ ${va.readyCount}/${va.expectedCount} ACC SẴN SÀNG phòng #${va.code} — Bấm Bắt đầu!`), 50);
  }
  body.innerHTML = `
    <div id="vaLiveBox" class="group" style="margin-bottom:8px;">
      <div class="group-title">⛩️ Trạng thái & Điều khiển nhanh</div>
      <div id="vaLiveStatusSummary">${liveSummaryHtml}</div>
      <div class="row" style="flex-wrap:wrap;gap:6px;margin-top:8px;">
        <button type="button" id="vaBtnRefresh" class="sm">🔄 Làm mới</button>
        <button type="button" id="vaBtnPrepareFree" class="sm btn-primary">🚪 1. Tạo phòng & Gom đội</button>
        <button type="button" id="vaBtnRecall" class="sm" ${canRecall ? '' : 'disabled'} style="${canRecall ? 'background:#fef3c7;border-color:#d97706;color:#92400e;font-weight:700;' : ''}">📢 Gọi lại acc chưa vào${canRecall ? ` (${missingCnt})` : ''}</button>
        <button type="button" id="vaBtnBegin" class="sm ${canBegin ? 'success' : ''}" ${canBegin ? '' : 'disabled'} style="${canBegin ? 'font-weight:700;border-width:2px;' : ''}">⚔️ 2. Bắt đầu Vượt Ải${va.phase === 'lobby' ? ` (${Number(va.readyCount) || 0}/${Number(va.expectedCount) || 0})` : ''}</button>
        <button type="button" id="vaBtnLeave" class="sm btn-danger">■ Hủy/Rời</button>
        <button type="button" id="vaBtnClaim" class="sm">🎁 Nhận EXP</button>
        <button type="button" id="vaBtnOpenChest" class="sm">🗝️ Mở Rương (1)</button>
        <button type="button" id="vaBtnFunnelLoot" class="sm">🔓 Tách khóa &amp; Gom Rương/Hồn</button>
      </div>
      <div class="row" style="flex-wrap:wrap;gap:6px;margin-top:6px;align-items:center;">
        <input type="text" id="vaRoomCodeInput" inputmode="numeric" maxlength="6" placeholder="Nhập mã 6 số" value="${esc(va.code || '')}" style="width:110px;">
        <button type="button" id="vaBtnJoinCode" class="sm">🚪 Cả đội vào bằng mã</button>
      </div>
    </div>

    <div class="group" style="margin-bottom:8px;">
      <div class="group-title">👥 Đội hình Vượt Ải (tối đa 6 acc)</div>
      <div class="inline-fields" style="margin-bottom:6px;flex-wrap:wrap;gap:6px;">
        <label>Đội trưởng:
          <select id="vaLeaderSel">
            ${accs.map((a) => `<option value="${esc(a.id)}" ${a.id === leaderId ? 'selected' : ''}>${esc(a.charName || a.username)} (${esc(a.username)})</option>`).join('')}
          </select>
        </label>
        <button type="button" id="vaBtnSelectAll" class="sm">✓ Chọn hết (≤6)</button>
        <button type="button" id="vaBtnSelectOnline" class="sm">🟢 Chỉ acc ON</button>
        <button type="button" id="vaBtnSelectNone" class="sm">✕ Bỏ chọn</button>
      </div>
      <div style="max-height:240px;overflow:auto;">${memberRows}</div>
    </div>

    <div class="group" style="margin-bottom:8px;">
      <div class="group-title">⚙️ Tự động & Chống phản dame (Ải 27)</div>
      <div class="note" style="margin:0 0 6px;color:#0f766e;">🛡️ <b>Mặc định BẬT tự động:</b> Khi vào Ải 27, Auto tự phân tích phái/chiêu/hút máu từng acc — tắt Vô Hình Độc (Ngũ Độc), giãn nhịp đánh & đổi skill 1x khẩn cấp khi tụt máu. Tự khôi phục ở Ải 28+. Nga Mi &lt;120 tự đổi aura [282] (Ải 10) / [332].</div>
      <div class="inline-fields" style="flex-wrap:wrap;gap:8px;">
        <label><input type="checkbox" id="vaFollowLeader" ${vaCfg.followLeader !== false ? 'checked' : ''}> 👥 Tự bám theo Đội trưởng (gom quái &amp; giữ đội hình)</label>
        <label><input type="checkbox" id="vaAutoAntiReflect" ${vaCfg.autoAntiReflect !== false ? 'checked' : ''}> Tự chống phản dame Ải 27</label>
        <label>Chiêu Ải 27:
          <select id="vaReflectSkillMode">
            <option value="auto" ${!['1x', '3x', '150x'].includes(vaCfg.reflectSkillMode) ? 'selected' : ''}>Tự động</option>
            <option value="1x" ${vaCfg.reflectSkillMode === '1x' ? 'selected' : ''}>Chiêu 1x</option>
            <option value="3x" ${vaCfg.reflectSkillMode === '3x' ? 'selected' : ''}>Chiêu 3x</option>
            <option value="150x" ${vaCfg.reflectSkillMode === '150x' ? 'selected' : ''}>Chiêu 150x</option>
          </select>
        </label>
        <label>Bơm Cửu Chuyển &lt; <input type="number" id="vaPotHpPct" min="50" max="99" value="${Number(vaCfg.potHpPct) || 95}" style="width:52px;">%</label>
      </div>
      <div class="inline-fields" style="flex-wrap:wrap;gap:8px;margin-top:6px;">
        <label><input type="checkbox" id="vaEnabled" ${vaCfg.enabled ? 'checked' : ''}> Bật hẹn giờ chạy</label>
        <select id="vaSchedMode">
          <option value="TIME" ${vaCfg.scheduleMode !== 'MANUAL' ? 'selected' : ''}>Theo giờ VN</option>
          <option value="MANUAL" ${vaCfg.scheduleMode === 'MANUAL' ? 'selected' : ''}>Chỉ chạy tay</option>
        </select>
        <input type="text" id="vaSchedTime" value="${esc(vaCfg.scheduleTime || '21:00')}" placeholder="21:00" style="width:64px;">
      </div>
      <div class="inline-fields" style="flex-wrap:wrap;gap:8px;margin-top:6px;">
        <label>Lượt mua (100 Kim/ngày): <input type="number" id="vaPaidLimit" min="0" max="2" value="${Number(vaCfg.paidRunsLimit) || 0}" style="width:46px;"></label>
        <label><input type="checkbox" id="vaPaidReq29" ${vaCfg.paidRequireClear29 !== false ? 'checked' : ''}> Chỉ mua khi qua Ải 29</label>
        <label><input type="checkbox" id="vaAutoClaim" ${vaCfg.autoClaimXpAndMail !== false ? 'checked' : ''}> Tự nhận EXP</label>
        <label><input type="checkbox" id="vaAutoChest" ${vaCfg.autoOpenChests ? 'checked' : ''}> Tự mở rương</label>
        <label><input type="checkbox" id="vaAutoUnlockFunnel" ${vaCfg.autoUnlockAndFunnel !== false ? 'checked' : ''}> Tự tách khóa &amp; gom về Main</label>
        <label>Trần EXP rương/ngày: <input type="number" id="vaChestMaxExpPct" min="0" max="100" value="${Number.isFinite(Number(vaCfg.chestMaxExpPctPerDay)) ? Number(vaCfg.chestMaxExpPctPerDay) : 95}" style="width:52px;">%</label>
      </div>
      <div class="row" style="margin-top:8px;">
        <button type="button" id="vaBtnSave" class="sm btn-primary">💾 Lưu cài đặt Vượt Ải</button>
      </div>
    </div>

    <div class="group">
      <div class="group-title">📜 Lịch sử 30 lượt gần nhất</div>
      <div id="vaHistList" style="max-height:140px;overflow:auto;">${histRows}</div>
    </div>
  `;

  const reloadVa = async () => {
    const next = await api('/api/state');
    state = next;
    renderAll({ forceTab: true });
  };

  const saveVa = async ({ silent = false, skipReload = false } = {}) => {
    const members = [...body.querySelectorAll('.va-member-chk:checked')].map((el) => el.value).slice(0, 6);
    const memberReflectSkillModes = {};
    body.querySelectorAll('.va-member-reflect-skill').forEach((sel) => {
      const aid = String(sel.dataset.accId || '').trim();
      const val = String(sel.value || '').trim();
      if (aid && ['auto', '1x', '3x', '150x'].includes(val)) memberReflectSkillModes[aid] = val;
    });
    const payload = {
      enabled: Boolean(document.getElementById('vaEnabled')?.checked),
      scheduleMode: document.getElementById('vaSchedMode')?.value || 'TIME',
      scheduleTime: (document.getElementById('vaSchedTime')?.value || '21:00').trim(),
      leaderAccountId: document.getElementById('vaLeaderSel')?.value || '',
      memberAccountIds: members,
      paidRunsLimit: Number(document.getElementById('vaPaidLimit')?.value) || 0,
      paidRequireClear29: Boolean(document.getElementById('vaPaidReq29')?.checked),
      potHpPct: Number(document.getElementById('vaPotHpPct')?.value) || 95,
      followLeader: Boolean(document.getElementById('vaFollowLeader')?.checked),
      autoAntiReflect: Boolean(document.getElementById('vaAutoAntiReflect')?.checked),
      reflectSkillMode: ['auto', '1x', '3x', '150x'].includes(document.getElementById('vaReflectSkillMode')?.value) ? document.getElementById('vaReflectSkillMode').value : 'auto',
      memberReflectSkillModes,
      autoClaimXpAndMail: Boolean(document.getElementById('vaAutoClaim')?.checked),
      autoOpenChests: Boolean(document.getElementById('vaAutoChest')?.checked),
      autoUnlockAndFunnel: Boolean(document.getElementById('vaAutoUnlockFunnel')?.checked),
      chestMaxExpPctPerDay: Number(document.getElementById('vaChestMaxExpPct')?.value ?? 95)
    };
    state.settings = { ...(state.settings || {}), vuotAi: { ...((state.settings || {}).vuotAi || {}), ...payload } };
    await api('/api/settings', 'POST', { vuotAi: payload });
    if (!silent) toast('Đã lưu cài đặt Vượt Ải');
    if (!skipReload) await reloadVa();
  };

  bindVaCopyCode();
  body.querySelectorAll('.va-member-chk').forEach((chk) => {
    chk.addEventListener('change', () => {
      const checked = [...body.querySelectorAll('.va-member-chk:checked')];
      if (checked.length > 6) {
        chk.checked = false;
        toast('Tối đa 6 thành viên Vượt Ải', true);
        return;
      }
      saveVa({ silent: true, skipReload: true }).catch((e) => toast(e.message, true));
    });
  });
  body.querySelectorAll('.va-member-reflect-skill').forEach((sel) => {
    sel.addEventListener('change', () => {
      saveVa({ silent: true, skipReload: true }).catch((e) => toast(e.message, true));
    });
  });
  document.getElementById('vaLeaderSel')?.addEventListener('change', (ev) => {
    const lid = ev.target.value;
    if (lid) {
      const leaderChk = [...body.querySelectorAll('.va-member-chk')].find((el) => el.value === lid);
      if (leaderChk && !leaderChk.checked) {
        const checkedCnt = body.querySelectorAll('.va-member-chk:checked').length;
        if (checkedCnt < 6) leaderChk.checked = true;
      }
    }
    saveVa({ silent: true, skipReload: true }).catch((e) => toast(e.message, true));
  });
  document.getElementById('vaBtnSelectAll')?.addEventListener('click', () => {
    const chks = [...body.querySelectorAll('.va-member-chk')];
    chks.forEach((el, i) => { el.checked = i < 6; });
    saveVa({ silent: true, skipReload: true }).then(() => toast(`Đã chọn ${Math.min(6, chks.length)} acc vào nhóm VA`)).catch((e) => toast(e.message, true));
  });
  document.getElementById('vaBtnSelectOnline')?.addEventListener('click', () => {
    const onlineIds = new Set((state.accounts || [])
      .filter((a) => a.enabled !== false && (a.runtime?.status === 'RUNNING' || a.runtime?.status === 'PAUSED_VISIBLE'))
      .map((a) => a.id));
    let cnt = 0;
    body.querySelectorAll('.va-member-chk').forEach((el) => {
      if (onlineIds.has(el.value) && cnt < 6) { el.checked = true; cnt++; }
      else el.checked = false;
    });
    saveVa({ silent: true, skipReload: true }).then(() => toast(`Đã chọn ${cnt} acc đang ON`)).catch((e) => toast(e.message, true));
  });
  document.getElementById('vaBtnSelectNone')?.addEventListener('click', () => {
    body.querySelectorAll('.va-member-chk').forEach((el) => { el.checked = false; });
    saveVa({ silent: true, skipReload: true }).then(() => toast('Đã bỏ chọn tất cả')).catch((e) => toast(e.message, true));
  });
  const fmtVaFail = (arr) => (arr && arr.length) ? ` · Thiếu/Lỗi: ${arr.map((x) => `${x.name || x.id} (${x.error})`).join(', ')}` : '';
  document.getElementById('vaBtnJoinCode')?.addEventListener('click', async (ev) => {
    const btn = ev.currentTarget;
    const code = String(document.getElementById('vaRoomCodeInput')?.value || '').trim();
    if (!/^\d{6}$/.test(code)) return toast('Mã phòng phải gồm đúng 6 chữ số', true);
    const oldTxt = btn.textContent;
    btn.disabled = true; btn.textContent = '⏳ Đang vào phòng...';
    try {
      await saveVa({ silent: true, skipReload: true });
      const r = await api('/api/vuotai/join-code', 'POST', { code, pay: true });
      toast(`Đã vào phòng ${code}${r.pay ? ' (+100 Kim)' : ''}: ${r.joined || 0}/${r.total || 0} acc${fmtVaFail(r.failed)}`, Boolean(r.failed && r.failed.length));
    } catch (e) { toast(e.message, true); }
    finally { btn.disabled = false; btn.textContent = oldTxt; await reloadVa().catch(() => {}); }
  });

  document.getElementById('vaBtnSave')?.addEventListener('click', () => saveVa().catch((e) => toast(e.message, true)));
  document.getElementById('vaBtnRefresh')?.addEventListener('click', async () => {
    try { await api('/api/vuotai/refresh', 'POST', {}); toast('Đã làm mới trạng thái Vượt Ải'); await reloadVa(); }
    catch (e) { toast(e.message, true); }
  });
  document.getElementById('vaBtnPrepareFree')?.addEventListener('click', async (ev) => {
    const btn = ev.currentTarget;
    const oldTxt = btn.textContent;
    btn.disabled = true; btn.textContent = '⏳ Đang gom đội...';
    try { await saveVa({ silent: true, skipReload: true }); const r = await api('/api/vuotai/prepare', 'POST', { pay: true }); toast((r.readyToStart ? `🔔 Đủ ${r.readyCount}/${r.expectedCount} acc sẵn sàng — bấm Bắt đầu!` : `Đã mở phòng #${r.code}${r.pay ? ' (+100 Kim)' : ''} (${r.readyCount}/${r.expectedCount} acc đang vào...)`) + fmtVaFail(r.failed), Boolean(r.failed && r.failed.length)); }
    catch (e) { toast(e.message, true); }
    finally { btn.disabled = false; btn.textContent = oldTxt; await reloadVa().catch(() => {}); }
  });
  document.getElementById('vaBtnRecall')?.addEventListener('click', async () => {
    try {
      const r = await api('/api/vuotai/recall', 'POST', { pay: true });
      toast(`📢 Gọi lại #${r.code}: bỏ qua ${r.skipped || 0} acc trong phòng, gọi thêm ${r.recalled || 0} acc (${r.readyCount}/${r.expectedCount})${fmtVaFail(r.failed)}`, Boolean(r.failed && r.failed.length));
      await reloadVa();
    } catch (e) { toast(e.message, true); }
  });
  document.getElementById('vaBtnBegin')?.addEventListener('click', async () => {
    try { await api('/api/vuotai/begin', 'POST', {}); toast('⚔️ Đã bắt đầu Vượt Ải!'); await reloadVa(); }
    catch (e) { toast(e.message, true); }
  });
  document.getElementById('vaBtnLeave')?.addEventListener('click', async () => {
    try { await api('/api/vuotai/leave', 'POST', {}); toast('Đã rời/hủy phòng Vượt Ải'); await reloadVa(); }
    catch (e) { toast(e.message, true); }
  });
  document.getElementById('vaBtnClaim')?.addEventListener('click', async () => {
    try { await api('/api/vuotai/claim', 'POST', {}); toast('Đã nhận EXP Vượt Ải'); await reloadVa(); }
    catch (e) { toast(e.message, true); }
  });
  document.getElementById('vaBtnOpenChest')?.addEventListener('click', async () => {
    try {
      const r = await api('/api/vuotai/open-chests', 'POST', { count: 1 });
      toast(r.cappedCount > 0 ? `Đã mở ${r.opened || 0} rương (${r.cappedCount} acc dừng tại trần EXP ngày)` : `Đã mở ${r.opened || 0} Rương Vượt Ải`);
      await reloadVa();
    } catch (e) { toast(e.message, true); }
  });
  document.getElementById('vaBtnFunnelLoot')?.addEventListener('click', async () => {
    try {
      const r = await api('/api/vuot-ai/funnel-loot', 'POST', {});
      toast(`🔓 Tách khóa ${r.unlocked || 0} chồng · Gom về Main: ${r.sentVac || 0} Rương + ${r.sentTtch || 0} Hồn`);
      await reloadVa();
    } catch (e) { toast(e.message, true); }
  });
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
      if (activeTab === 'vuotai') {
        patchVuotAiLiveOnly(body);
        return;
      } else {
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
    }
    if (activeTab === 'auto') renderAutoTab(body, acc);
    else if (activeTab === 'mail') renderMailTab(body, acc);
    else if (activeTab === 'tower') renderTowerTab(body, acc);
    else if (activeTab === 'vuotai') renderVuotAiTab(body);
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
    if (btn.id === 'btnViewCrashLog') {
      const r = await api('/api/crash-log');
      const box = document.getElementById('crashLogBox');
      if (box) {
        box.style.display = 'block';
        box.textContent = (r && r.text) ? r.text : '(Chưa có lỗi crash nào được ghi nhận)';
      }
      return;
    }
    if (btn.id === 'btnClearCrashLog') {
      await api('/api/crash-log/clear', 'POST');
      const box = document.getElementById('crashLogBox');
      if (box) box.textContent = '(Đã xóa Crash Log)';
      toast('Đã xóa Crash Log');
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
      if (btn.dataset.logAct === 'filter-all') { logFilter = 'ALL'; dailyReportScopeKey = ''; renderLogsTab(document.getElementById('tabBody')); }
      else if (btn.dataset.logAct === 'filter-sel') { logFilter = 'SELECTED'; dailyReportScopeKey = ''; renderLogsTab(document.getElementById('tabBody')); }
      else if (btn.dataset.logAct === 'refresh-report') { void fetchDailyReport(true); }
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
  const relBtn = ev.target.closest('button[data-act="reload-acc"]');
  if (relBtn) {
    ev.stopPropagation();
    const id = relBtn.dataset.id;
    relBtn.disabled = true;
    try {
      await api(`/api/accounts/${encodeURIComponent(id)}/reload`, 'POST');
      toast('🔄 Đang tải lại nhân vật...');
    } catch (err) {
      alert(err.message);
    } finally {
      setTimeout(() => { relBtn.disabled = false; }, 1200);
    }
    return;
  }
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

window.__selectAccountFromNative = function (nextId) {
  if (!nextId || !Array.isArray(state.accounts)) return false;
  const acc = state.accounts.find((a) => a.id === nextId);
  if (!acc) return false;
  if (nextId !== selId) {
    flushAutoSaveIfDirty();
    selId = nextId;
    resetDraftForAccount(acc);
    renderTableAndSummary();
    renderActiveTab(true);
  }
  return true;
};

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
document.getElementById('btnRowReload')?.addEventListener('click', async () => {
  const acc = getSelectedAccount();
  if (!acc) return;
  try {
    await api(`/api/accounts/${encodeURIComponent(acc.id)}/reload`, 'POST');
    toast(`🔄 Đang tải lại [${acc.charName || acc.username}]`);
  } catch (e) { alert(e.message); }
});
document.getElementById('btnReloadApp')?.addEventListener('click', () => {
  window.location.reload();
});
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
document.getElementById('btnClearWebData')?.addEventListener('click', async () => {
  if (!confirm('Xóa cache & lịch sử WebView?\n(Giữ nguyên tài khoản & phiên đăng nhập)')) return;
  const btn = document.getElementById('btnClearWebData');
  const prev = btn.textContent;
  btn.disabled = true;
  btn.textContent = '⏳ Đang xóa...';
  try {
    const res = await api('/api/system/clear-web-data', 'POST');
    toast(`Đã xóa cache & lịch sử trên ${res.tabsCleared || 0} nhân WebView`);
  } catch (e) { alert(e.message); } finally {
    btn.disabled = false;
    btn.textContent = prev;
  }
});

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
  const sig = JSON.stringify([
    groups.map((g) => [g.id, g.name, g.proxyUrl, g.maxOnline, g.autoPool, g.captainAccountId, g.socksBridged]),
    (state.accounts || []).map((a) => [a.id, a.charName, a.username, a.proxyGroupId])
  ]);
  if (!force && sig === lastProxyEditSig) return;
  lastProxyEditSig = sig;
  document.getElementById('proxyListEdit').innerHTML = groups.map((g) => {
    const desc = g.proxyUrl ? esc(g.proxyUrl) : 'Mạng WiFi / 4G trực tiếp của điện thoại';
    const badges = [];
    if (g.autoPool) badges.push('<span class="badge-mini ok">Auto-Pool</span>');
    if (g.socksBridged) badges.push('<span class="badge-mini info">SOCKS5 Bridge</span>');
    const errLine = g.lastError ? `<div class="note" style="color:#b71c1c;margin:2px 0 0;">⚠️ ${esc(g.lastError)}</div>` : '';
    const allAccs = state.accounts || [];
    const sortedForCap = [...allAccs].sort((a, b) => ((a.proxyGroupId === g.id ? 0 : 1) - (b.proxyGroupId === g.id ? 0 : 1)));
    const capOpts = [`<option value="">-- Không chọn Đội trưởng --</option>`].concat(
      sortedForCap.map((a) => {
        const lbl = `${a.charName || a.username}${a.proxyGroupId === g.id ? ' (trong nhóm)' : ''}`;
        return `<option value="${esc(a.id)}" ${g.captainAccountId === a.id ? 'selected' : ''}>${esc(lbl)}</option>`;
      })
    ).join('');
    return `
      <div class="ip-row" style="margin-bottom:4px;">
        <div><b>${esc(g.name)}</b> <span class="note">[${esc(g.id)}]</span> ${badges.join(' ')}<div class="note" style="margin:0;">${desc} — Max ${g.maxOnline}/IP</div><div style="margin-top:3px;font-size:11px;">👑 Đội trưởng: <select data-px-captain="${esc(g.id)}" style="font-size:11px;max-width:200px;">${capOpts}</select></div>${errLine}</div>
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
      maxOnline: Number(document.getElementById('pxMax').value || 2),
      autoPool: Boolean(document.getElementById('pxAutoPool')?.checked ?? true)
    });
    document.getElementById('pxName').value = '';
    document.getElementById('pxRaw').value = '';
    renderProxyListEdit();
    toast('Đã thêm Proxy mới & bật cầu nối SOCKS5 nếu cần');
  } catch (err) { alert(err.message); }
};
document.getElementById('proxyListEdit').addEventListener('change', async (ev) => {
  const capGroupId = ev.target?.dataset?.pxCaptain;
  if (!capGroupId) return;
  try {
    const captainAccountId = String(ev.target.value || '').trim();
    const r = await api('/api/proxies', 'POST', { id: capGroupId, captainAccountId });
    if (r?.proxyGroup) {
      state.proxyGroups = (state.proxyGroups || []).map((x) => (x.id === capGroupId ? r.proxyGroup : x));
    }
    renderProxyListEdit(true);
    toast(captainAccountId ? 'Đã gán Đội trưởng nhóm Proxy' : 'Đã bỏ Đội trưởng nhóm Proxy');
  } catch (err) { alert(err.message); }
});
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

// Update & Exit (cô lập nút Cập Nhật trong index.html)
async function refreshUpdateStatus(force = false) {
  return window.__vlmRefreshUpdateStatus ? window.__vlmRefreshUpdateStatus(force) : null;
}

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

(function initCellPopover() {
  const tbody = document.getElementById('accountsTbody');
  const pop = document.getElementById('cellPopover');
  if (!tbody || !pop) return;
  let holdTimer = null;
  let startX = 0;
  let startY = 0;
  let activeEl = null;

  const hide = () => {
    if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
    activeEl = null;
    pop.classList.add('hidden');
  };

  const showAt = (el, x, y) => {
    const tip = el && el.getAttribute ? el.getAttribute('data-tip') : '';
    if (!tip) { hide(); return; }
    activeEl = el;
    pop.textContent = tip;
    pop.classList.remove('hidden');
    const vw = window.innerWidth || 1200;
    const vh = window.innerHeight || 800;
    const rect = pop.getBoundingClientRect ? pop.getBoundingClientRect() : { width: 220, height: 60 };
    const left = Math.max(8, Math.min(vw - rect.width - 8, x + 12));
    const top = (y + 16 + rect.height > vh - 8) ? Math.max(8, y - rect.height - 10) : Math.max(8, y + 14);
    pop.style.left = `${left}px`;
    pop.style.top = `${top}px`;
  };

  tbody.addEventListener('mouseover', (ev) => {
    const el = ev.target && ev.target.closest ? ev.target.closest('[data-tip]') : null;
    if (!el || ev.target.closest('button,input')) return;
    if (el === activeEl) return;
    showAt(el, ev.clientX || 0, ev.clientY || 0);
  });
  tbody.addEventListener('mouseout', (ev) => {
    const el = ev.target && ev.target.closest ? ev.target.closest('[data-tip]') : null;
    if (!el) return;
    const rel = ev.relatedTarget;
    if (rel && el.contains && el.contains(rel)) return;
    hide();
  });
  tbody.addEventListener('touchstart', (ev) => {
    if (!ev.touches || ev.touches.length !== 1) return;
    if (ev.target && ev.target.closest && ev.target.closest('button,input,.drag-grip')) return;
    const el = ev.target && ev.target.closest ? ev.target.closest('[data-tip]') : null;
    if (!el) { hide(); return; }
    const t = ev.touches[0];
    startX = t.clientX;
    startY = t.clientY;
    if (holdTimer) clearTimeout(holdTimer);
    holdTimer = setTimeout(() => { showAt(el, startX, startY); holdTimer = null; }, 350);
  }, { passive: true });
  tbody.addEventListener('touchmove', (ev) => {
    if (!ev.touches || !ev.touches[0]) return;
    if (Math.hypot(ev.touches[0].clientX - startX, ev.touches[0].clientY - startY) > 10) hide();
  }, { passive: true });
  tbody.addEventListener('touchend', () => { if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; } }, { passive: true });
  tbody.addEventListener('touchcancel', hide, { passive: true });
  document.addEventListener('touchstart', (ev) => {
    if (!pop.classList.contains('hidden') && (!ev.target || !tbody.contains(ev.target))) hide();
  }, { passive: true });
  window.addEventListener('scroll', hide, { passive: true });
  const listWrap = document.getElementById('listWrap');
  if (listWrap && listWrap.addEventListener) listWrap.addEventListener('scroll', hide, { passive: true });
})();
