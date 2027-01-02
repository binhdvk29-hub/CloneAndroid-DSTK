(function () {
  if (window.__vlmAuto && window.__vlmAuto.ver === '__VER__') {
    try { window.__vlmAuto.setCfg(__CFG__, __TOUCH__, __IMMEDIATE__); } catch (_) {}
    return;
  }
// Dữ liệu chuẩn trích xuất từ webgame https://volamidle.vn/ (v622)
(function (root, factory) {
  if (typeof module === 'object' && module.exports) {
    module.exports = factory();
  } else {
    root.VLM_GAME_DATA = factory();
  }
}(typeof self !== 'undefined' ? self : this, function () {
  const GAME_URL = 'https://volamidle.vn/';

  const FARM_MAP_AUTO_TOKEN = '__AUTO_LEVEL__';

  // Toàn bộ 39 Bản đồ Luyện công (zoneIndex, altIndex)
  const FARM_MAPS = [
    { zone: 0, alt: 0, name: 'Dược Vương Cốc', levelRange: 'Cấp 1–10', type: 'Chính' },
    { zone: 1, alt: 0, name: 'Hoa Sơn', levelRange: 'Cấp 10–20', type: 'Chính' },
    { zone: 1, alt: 1, name: 'Nhạn Đãng sơn', levelRange: 'Cấp 10–20', type: 'Phụ' },
    { zone: 2, alt: 0, name: 'Kiếm Các Tây Bắc', levelRange: 'Cấp 20–30', type: 'Chính' },
    { zone: 2, alt: 1, name: 'Tần Lăng', levelRange: 'Cấp 20–30', type: 'Phụ' },
    { zone: 2, alt: 2, name: 'Kiếm Các Tây Nam', levelRange: 'Cấp 20–30', type: 'Phụ' },
    { zone: 2, alt: 3, name: 'Vũ Lăng sơn', levelRange: 'Cấp 20–30', type: 'Phụ' },
    { zone: 2, alt: 4, name: 'Kiếm Các Trung Nguyên', levelRange: 'Cấp 20–30', type: 'Phụ' },
    { zone: 2, alt: 5, name: 'La Tiêu sơn', levelRange: 'Cấp 20–30', type: 'Phụ' },
    { zone: 3, alt: 0, name: 'Thục Cương sơn', levelRange: 'Cấp 30–40', type: 'Chính' },
    { zone: 3, alt: 1, name: 'Phục Ngưu Sơn Đông', levelRange: 'Cấp 30–40', type: 'Phụ' },
    { zone: 3, alt: 2, name: 'Vũ Di sơn', levelRange: 'Cấp 30–40', type: 'Phụ' },
    { zone: 3, alt: 3, name: 'Miêu Lĩnh', levelRange: 'Cấp 30–40', type: 'Phụ' },
    { zone: 3, alt: 4, name: 'Tuyết Báo động tầng 1', levelRange: 'Cấp 30–40', type: 'Phụ' },
    { zone: 4, alt: 0, name: 'Thanh Thành sơn', levelRange: 'Cấp 40–50', type: 'Chính' },
    { zone: 4, alt: 1, name: 'Phục Ngưu Sơn Tây', levelRange: 'Cấp 40–50', type: 'Phụ' },
    { zone: 4, alt: 2, name: 'Hoàng Hà Nguyên Đầu', levelRange: 'Cấp 40–50', type: 'Phụ' },
    { zone: 4, alt: 3, name: 'Điểm Thương sơn', levelRange: 'Cấp 40–50', type: 'Phụ' },
    { zone: 5, alt: 0, name: 'Thiên Tâm động', levelRange: 'Cấp 50–60', type: 'Chính' },
    { zone: 6, alt: 0, name: 'Hoành Sơn Phái', levelRange: 'Cấp 60–70', type: 'Chính' },
    { zone: 6, alt: 1, name: 'Thanh Loa đảo', levelRange: 'Cấp 60–70', type: 'Phụ' },
    { zone: 6, alt: 2, name: 'Vi sơn đảo', levelRange: 'Cấp 60–70', type: 'Phụ' },
    { zone: 6, alt: 3, name: 'Mạc Bắc Thảo Nguyên', levelRange: 'Cấp 60–70', type: 'Phụ' },
    { zone: 7, alt: 0, name: 'Lâm Du Quan', levelRange: 'Cấp 70–80', type: 'Chính' },
    { zone: 7, alt: 1, name: 'Sa mạc địa biểu', levelRange: 'Cấp 70–80', type: 'Phụ' },
    { zone: 8, alt: 0, name: 'Chân núi Trường Bạch', levelRange: 'Cấp 80–90', type: 'Chính' },
    { zone: 8, alt: 1, name: 'Lão Hổ động', levelRange: 'Cấp 80–90', type: 'Phụ' },
    { zone: 9, alt: 0, name: 'Sa Mạc 1', levelRange: 'Cấp 90–100', type: 'Chính' },
    { zone: 10, alt: 0, name: 'Sa Mạc 2', levelRange: 'Cấp 100–110', type: 'Chính' },
    { zone: 11, alt: 0, name: 'Tiến Cúc động', levelRange: 'Cấp 110–120', type: 'Chính' },
    { zone: 12, alt: 0, name: 'Khoả Lang động', levelRange: 'Cấp 120–130', type: 'Chính' },
    { zone: 13, alt: 0, name: 'Sa Mạc 3', levelRange: 'Cấp 130–140', type: 'Chính' },
    { zone: 14, alt: 0, name: 'Trường Bạch sơn Nam', levelRange: 'Cấp 140–150', type: 'Chính' },
    { zone: 15, alt: 0, name: 'Trường Bạch sơn Bắc', levelRange: 'Cấp 150–160', type: 'Chính' },
    { zone: 16, alt: 0, name: 'Phong Lăng độ', levelRange: 'Cấp 160–170', type: 'Chính' },
    { zone: 17, alt: 0, name: 'Mạc Cao Quật', levelRange: 'Cấp 170–180', type: 'Chính' },
    { zone: 18, alt: 0, name: 'Băng Hà động', levelRange: 'Cấp 180–190', type: 'Chính' },
    { zone: 19, alt: 0, name: 'Dương Trung động', levelRange: 'Cấp 190–200', type: 'Chính' },
    { zone: 20, alt: 0, name: 'Bến đò Thanh Loan', levelRange: 'Cấp 140–160', type: 'Chính' }
  ];

  // 10 Skill 120 (Hỗ trợ — không phải chiêu đánh chính)
  const SKILLS_120 = [
    { id: 709, sect: 'Thiếu Lâm', name: 'Đại Thừa Như Lai Chú', role: 'SUPPORT' },
    { id: 708, sect: 'Thiên Vương Bang', name: 'Đảo Hư Thiên', role: 'SUPPORT' },
    { id: 710, sect: 'Đường Môn', name: 'Mê Ảnh Tung', role: 'SUPPORT' },
    { id: 711, sect: 'Ngũ Độc', name: 'Hấp Tinh Yểm', role: 'SUPPORT' },
    { id: 712, sect: 'Nga Mi', name: 'Bế Nguyệt Phất Trần', role: 'SUPPORT' },
    { id: 713, sect: 'Thuý Yên', name: 'Ngự Tuyết Ẩn', role: 'SUPPORT' },
    { id: 714, sect: 'Cái Bang', name: 'Hỗn Thiên Khí Công', role: 'SUPPORT' },
    { id: 715, sect: 'Thiên Nhẫn', name: 'Ma Âm Phệ Phách', role: 'SUPPORT' },
    { id: 716, sect: 'Võ Đang', name: 'Xuất Ứ Bất Nhiễm', role: 'SUPPORT' },
    { id: 717, sect: 'Côn Lôn', name: 'Lưỡng Nghi Chân Khí', role: 'SUPPORT' }
  ];

  // 24 Skill 150 (Tấn công chủ động)
  const SKILLS_150 = [
    // Cận chiến (MELEE) - 6 chiêu
    { id: 1055, sect: 'Thiếu Lâm', name: 'Đại Lực Kim Cang Chưởng', range: 'MELEE' },
    { id: 1058, sect: 'Thiên Vương Bang', name: 'Hào Hùng Trảm', range: 'MELEE' },
    { id: 1059, sect: 'Thiên Vương Bang', name: 'Tung Hoành Bát Hoang', range: 'MELEE' },
    { id: 1060, sect: 'Thiên Vương Bang', name: 'Bá Vương Tạm Kim', range: 'MELEE' },
    { id: 1062, sect: 'Nga Mi', name: 'Băng Vũ Lạc Tinh', range: 'MELEE' },
    { id: 1075, sect: 'Thiên Nhẫn', name: 'Giang Hải Nộ Lan', range: 'MELEE' },
    // Đánh xa (RANGED) - 18 chiêu
    { id: 1056, sect: 'Thiếu Lâm', name: 'Vi Đà Hiến Xử', range: 'RANGED' },
    { id: 1057, sect: 'Thiếu Lâm', name: 'Tam Giới Quy Thiền', range: 'RANGED' },
    { id: 1069, sect: 'Đường Môn', name: 'Vô Ảnh Xuyên', range: 'RANGED' },
    { id: 1070, sect: 'Đường Môn', name: 'Thiết Liên Tứ Sát', range: 'RANGED' },
    { id: 1071, sect: 'Đường Môn', name: 'Càn Khôn Nhất Trịch', range: 'RANGED' },
    { id: 1066, sect: 'Ngũ Độc', name: 'Hình Tiêu Cốt Lập', range: 'RANGED' },
    { id: 1067, sect: 'Ngũ Độc', name: 'U Hồn Phệ Ảnh', range: 'RANGED' },
    { id: 1061, sect: 'Nga Mi', name: 'Kiếm Hoa Vãn Tinh', range: 'RANGED' },
    { id: 1114, sect: 'Nga Mi', name: 'Ngọc Tuyền Tâm Kinh', range: 'RANGED' },
    { id: 1063, sect: 'Thuý Yên', name: 'Băng Tước Hoạt Kỳ', range: 'RANGED' },
    { id: 1065, sect: 'Thuý Yên', name: 'Thủy Anh Man Tú', range: 'RANGED' },
    { id: 1073, sect: 'Cái Bang', name: 'Thời Thặng Lục Long', range: 'RANGED' },
    { id: 1074, sect: 'Cái Bang', name: 'Bổng Huýnh Lược Địa', range: 'RANGED' },
    { id: 1076, sect: 'Thiên Nhẫn', name: 'Tật Hỏa Liệu Nguyên', range: 'RANGED' },
    { id: 1078, sect: 'Võ Đang', name: 'Tạo Hóa Thái Thanh', range: 'RANGED' },
    { id: 1079, sect: 'Võ Đang', name: 'Kiếm Thùy Tinh Hà', range: 'RANGED' },
    { id: 1080, sect: 'Côn Lôn', name: 'Cửu Thiên Cương Phong', range: 'RANGED' },
    { id: 1081, sect: 'Côn Lôn', name: 'Thiên Lôi Chấn Nhạc', range: 'RANGED' }
  ];

  // 23 Skill 90 (Tấn công chủ động)
  const SKILLS_90 = [
    // Cận chiến (MELEE) - 7 chiêu
    { sect: 'Thiếu Lâm', name: 'Đạt Ma Độ Giang', range: 'MELEE' },
    { sect: 'Thiếu Lâm', name: 'Hoành Tảo Thiên Quân', range: 'MELEE' },
    { sect: 'Thiên Nhẫn', name: 'Vân Long Kích', range: 'MELEE' },
    { sect: 'Võ Đang', name: 'Nhân Kiếm Hợp Nhất', range: 'MELEE' },
    { sect: 'Thiên Vương Bang', name: 'Truy Tinh Trục Nguyệt', range: 'MELEE' },
    { sect: 'Thiên Vương Bang', name: 'Truy Phong Quyết', range: 'MELEE' },
    { sect: 'Thiên Vương Bang', name: 'Phá Thiên Trảm', range: 'MELEE' },
    // Đánh xa (RANGED) - 16 chiêu
    { sect: 'Thiếu Lâm', name: 'Vô Tướng Trảm', range: 'RANGED' },
    { sect: 'Thiên Nhẫn', name: 'Thiên Ngoại Lưu Tinh', range: 'RANGED' },
    { sect: 'Côn Lôn', name: 'Ngạo Tuyết Tiêu Phong', range: 'RANGED' },
    { sect: 'Côn Lôn', name: 'Lôi Động Cửu Thiên', range: 'RANGED' },
    { sect: 'Nga Mi', name: 'Tam Nga Tề Tuyết', range: 'RANGED' },
    { sect: 'Nga Mi', name: 'Phong Sương Toái Ảnh', range: 'RANGED' },
    { sect: 'Đường Môn', name: 'Bạo Vũ Lê Hoa', range: 'RANGED' },
    { sect: 'Đường Môn', name: 'Nhiếp Hồn Nguyệt Ảnh', range: 'RANGED' },
    { sect: 'Đường Môn', name: 'Cửu Cung Phi Tinh', range: 'RANGED' },
    { sect: 'Cái Bang', name: 'Phi Long Tại Thiên', range: 'RANGED' },
    { sect: 'Cái Bang', name: 'Thiên Hạ Vô Cẩu', range: 'RANGED' },
    { sect: 'Võ Đang', name: 'Thiên Địa Vô Cực', range: 'RANGED' },
    { sect: 'Thuý Yên', name: 'Băng Tung Vô Ảnh', range: 'RANGED' },
    { sect: 'Thuý Yên', name: 'Băng Tâm Tiên Tử', range: 'RANGED' },
    { sect: 'Ngũ Độc', name: 'Âm Phong Thực Cốt', range: 'RANGED' },
    { sect: 'Ngũ Độc', name: 'Huyền Âm Trảm', range: 'RANGED' }
  ];

  const ALL_ATTACK_SKILLS = [
    ...SKILLS_150.map(s => ({ ...s, tier: '150' })),
    ...SKILLS_90.map(s => ({ ...s, tier: '90' }))
  ];

  function resolveTrainingMapForLevel(level) {
    const lvl = Math.max(1, Math.floor(Number(level) || 1));
    const targetZone = Math.min(19, Math.max(0, Math.floor(lvl / 10)));
    return FARM_MAPS.find((m) => m.zone === targetZone && m.alt === 0) || FARM_MAPS[0];
  }

  function createDefaultAutopilotConfig() {
    return {
      enabled: false,
      stealthMode: true,
      autoCloseIdleSec: 300,
      doDailyGifts: true,     // Điểm danh + Mốc cấp + Mở rương Phúc Duyên
      doQuestHelper: true,    // Dã Tẩu / Sát Thủ
      daTauScheduleEnabled: false, // Hẹn giờ làm Dã Tẩu riêng (loại trừ với doQuestHelper)
      daTauScheduleTime: '08:00',  // Giờ VN (HH:MM) bắt đầu làm Dã Tẩu
      doDungeon: true,        // Phó bản (dg)
      doWeeklyBoss: true,     // Boss tuần (wb)
      afterDailyMode: 'farm', // 'farm' | 'tower'
      farmAutoByLevel: false, // Tự động chọn map luyện công chính theo cấp độ (cứ 10 cấp tăng 1 map 0..19)
      farmSmartMap: false,    // Chọn map thông minh: nhảy sớm lên map kế từ Lv.x7 (vẫn đủ EXP) + tự lùi nếu chết
      farmBenchmark: false,   // Auto-Benchmark bãi (đo 3p/bãi, tự chốt bãi EXP/h cao nhất)
      farmZone: 0,
      farmAlt: 0,
      mainSkillName: '',      // Chọn skill 90/150 để nhận diện MELEE / RANGED
      towerKiteMode: 'auto',  // 'auto' | 'melee' | 'ranged' | 'corner' | 'off'
      towerAntiStuck: true,   // Tự rút khỏi Tháp khi chết 3 lần hoặc 8p không qua tầng
      towerStuckCooldownMin: 10, // Thời gian nghỉ ngoài Tháp (phút) trước khi thử lại
      towerDailyLimit: 500,   // Giới hạn tầng leo / ngày (0 = không giới hạn · mặc định 500)
      towerAfterLimitMode: 'farm', // 'farm' | 'keep'
      autoTowerEase: false,   // Tự mua & dùng Lệnh Bài Hồi Tháp (50 KNB · 500 tầng dễ/ngày)
      autoSellMarketShards: false,
      _towerStartFloorToday: 0,
      _towerFloorDate: '',
      autoSellTown: false,    // Tự bấm #bSellTown khi hành trang gần đầy
      sellSharedGoldSets: [], // Danh sách Bộ HKC cho phép tự bán món thừa / bộ không đổi
      autoExchangeGoldSets: true, // Tự gom & đổi đủ bộ tại Hoàng Kim Thu Hồi Sứ lấy KNB qua Thư
      exchangeGoldSets: ['kim_phong', 'thien_hoang', 'dinh_quoc'], // Mặc định giữ & đổi 3 bộ thường
      autoRide: false,        // Tự lên/xuống ngựa khi cần
      ensureAutoCombat: true, // Đảm bảo #ctrlBtn luôn ở trạng thái Auto
      targetPriority: 'near', // 'near' | 'quest' | 'boss'
      antiLagCorner: true,    // Tự thoát góc lag / kẹt tường (ziczac 2 nhịp)
      antiLagDelaySec: 12,    // Số giây không có kill/EXP trước khi thoát góc lag
      autoUseTtsp: false,     // Tự dùng Tiên Thảo Lộ Đặc Biệt khi hết thời gian
      autoUseTt: false,       // Tự dùng Tiên Thảo Lộ khi hết thời gian
      autoUseQht: false,      // Tự dùng Quế Hoa Tửu khi hết thời gian
      autoBuyTtsp: false,     // Hết trong hành trang mới tự mua KTC (nếu game mở bán)
      autoBuyTt: false,       // Hết trong hành trang mới tự mua Tiên Thảo Lộ ở KTC
      autoBuyQht: false,      // Hết trong hành trang mới tự mua KTC (nếu game mở bán)
      buyQtyTtsp: 1,          // Số lượng mua mỗi lần tại KTC (1..100)
      buyQtyTt: 1,            // Số lượng mua mỗi lần tại KTC (1..100)
      buyQtyQht: 1,           // Số lượng mua mỗi lần tại KTC (1..100)
      evChristmasCheckIn: false, // EV Giáng Sinh: Tự điểm danh & nhận mốc 3/5/7 ngày
      evChristmasEscort: false,  // EV Giáng Sinh: Tự Hộ tống & nhận Chuông (3 chuyến/ngày)
      evChristmasBoss: false,    // EV Giáng Sinh: Tự tham chiến & nhận quà Boss Tuyết Ma (12h & 20h VN)
      evChristmasTree: false,    // EV Giáng Sinh: Tự nhận quà mốc Cây Thông đã mở (không tự góp Chuông)
      autoRewards: false,        // Tự mở Hồng Bao / Đại Hồng Bao & nhận Thành tựu (Phần thưởng)
      doAssassinBoat: true,      // Sau Dã Tẩu: ở lại chế độ Nhiệm vụ để đi hết Sát Thủ & Phong Lăng Độ
      autoUseLdt: true,          // Tự dùng Lệnh Bài Dã Tẩu khi hết lượt cơ bản
      useQtyLdt: 0,              // Số lượng LĐT dùng tối đa/ngày (0 = tối đa game 100 / 140 lượt)
      autoBuyLdt: false,         // Tự mua Lệnh Bài Dã Tẩu ở KTC
      buyQtyLdt: 1,              // Số lượng mua LĐT/ngày (0 = mua full tối đa 100)
      autoFinishStuckDt: false,  // Kẹt Dã Tẩu > 30p tự mua & dùng Lệnh Bài Hoàn Thành (dtht)
      autoBuyKnbQty: 0,          // Tự đổi KNB/ngày bằng Bạc (100k/KNB, 0 = tắt)
      doWorldBossHk: true,       // Ưu tiên Boss Hoàng Kim Thế Giới (12h & 20h)
      doFieldGoldBoss: true      // Ưu tiên săn Trùm Hoàng Kim trên bãi (5/5 trước khi leo Tháp)
    };
  }

  function createDefaultTab(index) {
    return {
      id: `tab_${index}`,
      index,
      label: `Tài khoản ${index + 1}`,
      username: '',
      password: '',
      characterSlot: 0, // 0, 1, 2 (tương ứng Ô nhân vật 1, 2, 3)
      ultraLight: false,
      muted: false,
      zoomPercent: 100,
      autopilot: createDefaultAutopilotConfig()
    };
  }

  return {
    GAME_URL,
    FARM_MAP_AUTO_TOKEN,
    FARM_MAPS,
    SKILLS_120,
    SKILLS_150,
    SKILLS_90,
    ALL_ATTACK_SKILLS,
    resolveTrainingMapForLevel,
    createDefaultAutopilotConfig,
    createDefaultTab
  };
}));

// AutoPilot v622 + Stealth Mode + Auto Login + Direct localStorage Telemetry
// Dành riêng cho https://volamidle.vn/ (bản v622 — không dùng #vlmAuto)
(function () {
  if (window.__VLM_PC_BRIDGE__) return;

  const STEALTH_STYLE_ID = '__vlm_stealth_ui_css';
  const VIEW_MODE_STYLE_ID = '__vlm_view_mode_css';
  const LAYOUT_FIX_STYLE_ID = '__vlm_base_layout_fix_css';

  const state = {
    config: {
      tabIndex: 0,
      username: '',
      password: '',
      characterSlot: 0,
      autoLogin: false,
      fpsLimit: 30,
      viewMode: 'normal',
      ultraLight: false,
      isHiddenTab: false,
      dprCap: 1,
      autopilot: {
        enabled: false,
        stealthMode: true,
        autoCloseIdleSec: 300,
        doDailyGifts: true,
        doQuestHelper: true,
        daTauScheduleEnabled: false,
        daTauScheduleTime: '08:00',
        doDungeon: true,
        doWeeklyBoss: true,
        afterDailyMode: 'farm',
        farmAutoByLevel: false,
        farmSmartMap: false,
        farmBenchmark: false,
        farmZone: 0,
        farmAlt: 0,
        mainSkillName: '',
        towerKiteMode: 'auto',
        towerAntiStuck: true,
        towerStuckCooldownMin: 10,
        towerDailyLimit: 500,
        towerAfterLimitMode: 'farm',
        autoTowerEase: false,
        autoSellMarketShards: false,
        _towerStartFloorToday: 0,
        _towerFloorDate: '',
        autoSellTown: false,
        sellSharedGoldSets: [],
        autoExchangeGoldSets: true,
        exchangeGoldSets: ['kim_phong', 'thien_hoang', 'dinh_quoc'],
        autoRide: false,
        ensureAutoCombat: true,
        targetPriority: 'near',
        antiLagCorner: true,
        antiLagDelaySec: 12,
        autoUseTtsp: false,
        autoUseTt: false,
        autoUseQht: false,
        autoBuyTtsp: false,
        autoBuyTt: false,
        autoBuyQht: false,
        buyQtyTtsp: 1,
        buyQtyTt: 1,
        buyQtyQht: 1,
        evDongSonEnabled: false,
        evDongSonMaxBoxes: 8,
        humanMode: false,
        evGhHarvestEnabled: false,
        evGhAutoPlant: false,
        evGhHarvestMode: 'free',
        evGhFreeWaitFull: false,
        evGhKnbTiers: [],
        evGhKnbShard: '',
        evGhKnbFallbackFree: true,
        evGhAutoTasks: false,
        evGhAutoUpgrade: false,
        evGhUpgradeUseRare: false,
        evGhGateUnlocked: false,
        tkcEnabled: false,
        tkcAutoEnter: true,
        tkcAutoBuy: false,
        tkcMaxTicketsPerDay: 1,
        tkcMinKnbKeep: 500,
        tkcStopAfterWeekGoal: false,
        autoRewards: false,
        doAssassinBoat: true,
        satDailyLimit: 20,
        autoUseLdt: true,
        useQtyLdt: 0,
        autoBuyLdt: false,
        buyQtyLdt: 1,
        autoFinishStuckDt: false,
        autoBuyKnbQty: 0,
        doWorldBossHk: true,
        doFieldGoldBoss: true,
        autoClaimMail: true
      }
    },
    // Trạng thái nội bộ
    busy: false,
    loopRunning: false,
    txBusy: false,
    txCooldownUntil: 0,
    exitingGame: false,
    buffBusy: false,
    ghBusy: false,
    ghNextCheckAt: 0,
    ghLastTaskScanAt: 0,
    dongSonNextCheckAt: 0,
    lastDongSonTripAt: 0,
    tkcNextCheckAt: 0,
    tkcSummary: null,
    ghTaskCooldown: {},
    ghServerOffsetMs: 0,
    ghHasTree: false,
    ghGateDoneLocal: false,
    ghSummary: null,
    vaRunsNextAt: 0,
    lastLdtAt: 0,
    lastLdtBuyAt: 0,
    lastLdtUseAt: 0,
    lastLdtBuyFailAt: 0,
    lastLdtErrLogAt: 0,
    dtTaskSig: '',
    dtTaskSince: 0,
    lastDtFinishAt: 0,
    lastKnbAt: 0,
    knbDoneDate: '',
    worldBossNextAt: 0,
    worldBossSchedNextAt: 0,
    worldBossNoticeCheckAt: 0,
    adHocWorldBoss: null,
    worldBossPrevMode: null,
    lastWbJoinTryAt: 0,
    lastRewardRetryClickAt: 0,
    headlessPendingRetries: 0,
    lastHeadlessPendingRetryAt: 0,
    lastTokenExchangeAt: 0,
    rewardsBusy: false,
    rewardsNextAt: 0,
    mailClaimBusy: false,
    mailClaimNextAt: Date.now() + 25000 + Math.floor(Math.random() * 45000),
    questExtraKey: '',
    questExtraSince: 0,
    questExtraGiveUpDay: '',
    antiLagRunning: false,
    antiLagStuckSince: 0,
    antiLagLastKills: null,
    antiLagLastXp: '',
    antiLagLastStage: '',
    antiLagPatternIdx: 0,
    lastBuffUseAt: { ttsp: 0, tt: 0, qht: 0 },
    lastBuffBuyAt: { ttsp: 0, tt: 0, qht: 0 },
    lastHumanAt: Date.now(),
    loadingLastCount: '',
    loadingStuckSince: 0,
    loadingRetryCount: 0,
    loadingLastRetryAt: 0,
    rewardBlockerSince: 0,
    rewardRetryClickAt: 0,
    rewardRetryClicks: 0,
    rewardBlockerWarn: '',
    emptyMapSince: 0,
    healthCacheAt: 0,
    healthCacheOk: true,
    inGameCleanSince: 0,
    lastCharGoAt: 0,
    lastLoginSubmitAt: 0,
    loginRetryAfter: 0,
    loginBackoffCount: 0,
    loginLastErrMsg: '',
    loginBlockedReason: '',
    lastDailyGiftAt: 0,
    lastDungeonCheckAt: 0,
    lastWeeklyBossCheckAt: 0,
    wbRetryWaitUntil: 0,
    wbFailCount: 0,
    inWeeklyBoss: false,
    autoLevelFallback: null,
    smartMapDeaths: [],
    smartMapFallbackUntil: 0,
    smartMapFallbackLvl: 0,
    smartMapLastDead: false,
    perfPrev: null,
    perfSamples: [],
    expPerHour: 0,
    goldPerMin: 0,
    towerStuckFloor: 0,
    towerStuckSince: 0,
    towerStuckDeaths: 0,
    towerMinEnemyHpPct: 101,
    towerNoDmgSince: 0,
    towerLastDead: false,
    towerStuckUntil: 0,
    towerStuckLvl: 0,
    towerStuckReason: '',
    gbUnknownSince: 0,
    farmBench: null,
    lastMapCheckAt: 0,
    lastLeaveTownAt: 0,
    lastTownTripAt: 0,
    lastTownFullTripAt: 0,
    townTrip: null,
    enteredTownAt: 0,
    lastModeSwitchAt: 0,
    lastSellAt: 0,
    lastGoldSetAt: 0,
    lastSellGoldSetsAt: 0,
    lastActionText: 'Sẵn sàng',
    lastError: ''
  };

  // ==================== FPS LIMITER (VSYNC LOCKED 30/60 FPS & SIÊU NHẸ) ====================
  if (!window.__pcStealthInstalled) {
    const nativeRAF = window.requestAnimationFrame.bind(window);
    const nativeCancelRAF = window.cancelAnimationFrame.bind(window);
    let lastDeliveredRafTs = -Infinity;
    let virtualRafId = -1;
    const pendingRafMap = new Map(); // virtualId (< 0) -> { type: 'timer'|'raf', handle }

    function getEffectiveFpsLimit() {
      if (state.antiLagRunning) return 30;
      if (state.inWeeklyBoss) return 30;
      if (state.config.ultraLight) return 1.5;
      if (state.config.isHiddenTab) return 12;
      return Number(state.config.fpsLimit) || 60;
    }

    window.requestAnimationFrame = function (cb) {
      const limit = getEffectiveFpsLimit();
      if (limit >= 58) {
        return nativeRAF(cb);
      }

      const minInterval = 1000 / limit;
      const vid = virtualRafId--;

      // Chế độ Siêu nhẹ (~1.5 FPS): dùng setTimeout để giảm tối đa số lần đánh thức JS
      if (limit <= 5) {
        const elapsed = performance.now() - (lastDeliveredRafTs > 0 ? lastDeliveredRafTs : 0);
        const waitMs = Math.max(16, minInterval - elapsed);
        const timer = setTimeout(() => {
          if (!pendingRafMap.has(vid)) return;
          const nativeId = nativeRAF((ts) => {
            pendingRafMap.delete(vid);
            lastDeliveredRafTs = ts;
            cb(ts);
          });
          pendingRafMap.set(vid, { type: 'raf', handle: nativeId });
        }, waitMs);
        pendingRafMap.set(vid, { type: 'timer', handle: timer });
        return vid;
      }

      // 30 FPS / 12 FPS tab ẩn: chia nhịp trực tiếp trên nativeRAF theo vsync (không dùng setTimeout gây giật nhịp)
      const pump = (ts) => {
        if (!pendingRafMap.has(vid)) return;
        if (ts - lastDeliveredRafTs >= minInterval - 2.0) {
          pendingRafMap.delete(vid);
          lastDeliveredRafTs = ts;
          cb(ts);
        } else {
          const nextId = nativeRAF(pump);
          pendingRafMap.set(vid, { type: 'raf', handle: nextId });
        }
      };
      const firstId = nativeRAF(pump);
      pendingRafMap.set(vid, { type: 'raf', handle: firstId });
      return vid;
    };

    window.cancelAnimationFrame = function (id) {
      const entry = pendingRafMap.get(id);
      if (entry) {
        pendingRafMap.delete(id);
        if (entry.type === 'timer') clearTimeout(entry.handle);
        else nativeCancelRAF(entry.handle);
        return;
      }
      nativeCancelRAF(id);
    };
  }

  // ==================== BASE LAYOUT FIX (HIỂN THỊ ĐỦ TAB TRONG MANAGER) ====================
  function ensureBaseLayoutFix() {
    let fixEl = document.getElementById(LAYOUT_FIX_STYLE_ID);
    if (!fixEl) {
      fixEl = document.createElement('style');
      fixEl.id = LAYOUT_FIX_STYLE_ID;
      fixEl.textContent = `
        body.u20 #panel {
          max-width: calc(100vw - 12px) !important;
          max-height: calc(100vh - 16px) !important;
          overflow: auto !important;
          box-sizing: border-box !important;
        }
        body.u20 #panel .tab,
        body.u2m #panel .tab {
          height: auto !important;
          min-height: 100%;
          overflow: visible !important;
        }
        body.u2m:not(.mob) #app {
          width: 100vw !important;
          max-width: 100vw !important;
        }
        body.u2m #panel {
          overflow: auto !important;
        }
        body.u2m #tabs button {
          font-size: 9px !important;
          text-overflow: ellipsis !important;
        }
        body #modal .mbox {
          max-width: calc(100vw - 16px) !important;
          max-height: calc(100vh - 16px) !important;
          overflow: auto !important;
        }
        @media (max-width: 780px) {
        }
        @media (max-height: 620px) {
          body.u20 #panel {
            top: 8px !important;
            max-height: calc(100vh - 16px) !important;
          }
        }
        @media (max-width: 540px) {
          body #panel .u2char,
          body #panel .u2forge,
          body #panel .u2quest {
            grid-template-columns: minmax(0, 1fr) !important;
          }
        }
      `;
      document.head.appendChild(fixEl);
    }
  }
  ensureBaseLayoutFix();

  // ==================== VIEW MODE CSS ====================
  function applyViewMode(mode) {
    let styleEl = document.getElementById(VIEW_MODE_STYLE_ID);
    if (!styleEl) {
      styleEl = document.createElement('style');
      styleEl.id = VIEW_MODE_STYLE_ID;
      document.head.appendChild(styleEl);
    }

    if (mode === 'compact') {
      styleEl.textContent = `
        #panel { max-height: 220px !important; }
      `;
    } else if (mode === 'hide-map') {
      styleEl.textContent = `
        canvas, .map-bg, #mapCanvas { opacity: 0.12 !important; }
        * { text-shadow: none !important; box-shadow: none !important; }
      `;
    } else if (mode === 'ultra-light') {
      styleEl.textContent = `
        canvas, .map-bg, #mapCanvas, video { visibility: hidden !important; opacity: 0 !important; }
        *, *::before, *::after {
          animation: none !important;
          transition: none !important;
          text-shadow: none !important;
          box-shadow: none !important;
          backdrop-filter: none !important;
          filter: none !important;
        }
      `;
    } else {
      styleEl.textContent = '';
    }
  }

  // ==================== HELPERS ====================
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  function isVisible(el) {
    if (!el) return false;
    if (el.hidden) return false;
    const cs = window.getComputedStyle(el);
    if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || Number(cs.opacity) === 0) {
      return false;
    }
    const rect = el.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  }

  function safeClick(el) {
    if (!el) return false;
    try {
      el.click();
      return true;
    } catch (_) {
      return false;
    }
  }

  function setInputValue(el, value) {
    if (!el) return;
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value')?.set;
    if (setter) {
      setter.call(el, value);
    } else {
      el.value = value;
    }
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  function setAction(text, silent = false) {
    if (!silent && state.lastActionText !== text && typeof window.__pcEmitHost === 'function') {
      try { window.__pcEmitHost('gameLog', String(text || '')); } catch (_) {}
    }
    state.lastActionText = text;
  }

  function log(msg) {
    if (typeof window.__pcEmitHost === 'function') {
      try { window.__pcEmitHost('gameLog', String(msg || '')); } catch (_) {}
    }
  }

  // ==================== STEALTH MODE & IDLE AUTO-CLOSE ====================
  function enableStealthCss() {
    if (!state.config.autopilot.stealthMode) return;
    if (document.getElementById(STEALTH_STYLE_ID)) return;
    const style = document.createElement('style');
    style.id = STEALTH_STYLE_ID;
    style.textContent = `
      #modal, #u20zl, #mswMenu {
        opacity: 0 !important;
        pointer-events: none !important;
        transition: none !important;
      }
    `;
    document.head.appendChild(style);
  }

  function disableStealthCss() {
    const el = document.getElementById(STEALTH_STYLE_ID);
    if (el) el.remove();
  }

  function closeAllOverlays() {
    const mClose = document.getElementById('mClose');
    const modal = document.getElementById('modal');
    if (modal && !modal.classList.contains('hidden') && isVisible(mClose)) {
      safeClick(mClose);
    } else if (modal && !modal.classList.contains('hidden')) {
      modal.classList.add('hidden');
    }

    const u20zl = document.getElementById('u20zl');
    if (u20zl && !u20zl.classList.contains('hidden')) {
      u20zl.classList.add('hidden');
    }

    const mswMenu = document.getElementById('mswMenu');
    if (mswMenu && !mswMenu.classList.contains('hidden')) {
      mswMenu.classList.add('hidden');
    }
  }

  async function withStealth(fn) {
    enableStealthCss();
    try {
      return await fn();
    } finally {
      closeAllOverlays();
      await sleep(80);
      disableStealthCss();
    }
  }

  // Theo dõi thao tác thật của người chơi (isTrusted !== false)
  ['pointerdown', 'keydown'].forEach((evt) => {
    window.addEventListener(
      evt,
      (e) => {
        if (e && e.isTrusted !== false) {
          state.lastHumanAt = Date.now();
        }
      },
      true
    );
  });

  function checkIdleAutoClose() {
    if (state.busy || state.exitingGame) return;
    const rawIdle = Number(state.config.autopilot.autoCloseIdleSec);
    const idleSec = Number.isFinite(rawIdle) ? Math.max(0, Math.min(3600, Math.floor(rawIdle))) : 300;
    if (idleSec <= 0) return;
    if (Date.now() - state.lastHumanAt < idleSec * 1000) return;

    // Đóng modal / menu đang mở (không tự bật full màn hình / thu gọn panel theo thời gian)
    const modal = document.getElementById('modal');
    if (modal && !modal.classList.contains('hidden')) {
      const mClose = document.getElementById('mClose');
      if (mClose) safeClick(mClose);
      else modal.classList.add('hidden');
    }

    const u20zl = document.getElementById('u20zl');
    if (u20zl && !u20zl.classList.contains('hidden')) {
      u20zl.classList.add('hidden');
    }

    const mswMenu = document.getElementById('mswMenu');
    if (mswMenu && !mswMenu.classList.contains('hidden')) {
      mswMenu.classList.add('hidden');
    }
  }

  function syncFullscreenMode(ultraOn, prevUltraOn) {
    const compactBtn = document.getElementById('compactBtn');
    if (!compactBtn || !isInGame() || state.exitingGame) return;
    const isCompact = document.body.classList.contains('compact');
    if (ultraOn) {
      if (!isCompact) {
        safeClick(compactBtn);
      }
      closeAllOverlays();
    } else if (prevUltraOn === true && isCompact) {
      safeClick(compactBtn);
    }
  }

  async function gracefulExitGame() {
    if (state.exitingGame) return { triggered: true, already: true };
    const csOut = document.getElementById('csOut');
    const onCharSelect = isVisible(csOut);
    if (!isInGame() && !onCharSelect) {
      return { triggered: false };
    }

    state.exitingGame = true;
    state.busy = true;
    const waitForEl = async (selector, timeoutMs = 1500) => {
      const endAt = Date.now() + timeoutMs;
      while (Date.now() < endAt) {
        const el = document.querySelector(selector);
        if (el && isVisible(el)) return el;
        await sleep(80);
      }
      return null;
    };

    try {
      setAction('Đang đồng bộ & thoát game...');
      if (onCharSelect) {
        safeClick(csOut);
      } else {
        const existingConfirm = document.getElementById('loY');
        if (!isVisible(existingConfirm)) {
          const modal = document.getElementById('modal');
          if (modal && !modal.classList.contains('hidden')) {
            const mClose = document.getElementById('mClose');
            if (mClose) safeClick(mClose);
            else modal.classList.add('hidden');
            await sleep(100);
          }

          let logoutBtn = document.getElementById('bLogout');
          if (!isVisible(logoutBtn)) {
            if (document.body.classList.contains('compact')) {
              const compactBtn = document.getElementById('compactBtn');
              if (compactBtn) {
                safeClick(compactBtn);
                await sleep(150);
              }
            }
            const u20Sys = document.querySelector('#u20menu button[data-u="more"]');
            const classicSys = document.querySelector('#tabs button[data-t="more"]');
            const sysBtn = isVisible(u20Sys) ? u20Sys : (isVisible(classicSys) ? classicSys : (u20Sys || classicSys));
            if (sysBtn) {
              safeClick(sysBtn);
              logoutBtn = await waitForEl('#bLogout', 1500);
            }
          }
          if (isVisible(logoutBtn)) {
            safeClick(logoutBtn);
          }
        }
      }

      const confirmBtn = await waitForEl('#loY', 1500);
      if (confirmBtn) {
        safeClick(confirmBtn);
        return { triggered: true, clickedConfirm: true };
      }
      state.exitingGame = false;
      state.busy = false;
      return { triggered: false, reason: 'confirm_not_found' };
    } catch (err) {
      state.exitingGame = false;
      state.busy = false;
      return { triggered: false, reason: String(err) };
    }
  }

  // ==================== ĐỌC TRẠNG THÁI TRỰC TIẾP TỪ LOCALSTORAGE + DOM ====================
  let cachedSaveKey = '';
  let cachedSaveRaw = null;
  let cachedSaveResult = null;

  function readSaveState() {
    try {
      const slotRaw = sessionStorage.getItem('jxidle_in') || localStorage.getItem('jxidle_slot') || '0';
      const slot = Number(slotRaw) || 0;
      const key = slot === 0 ? 'jxidle' : 'jxidle_' + (slot + 1);
      const raw = localStorage.getItem(key);
      if (!raw) return null;
      if (key === cachedSaveKey && raw === cachedSaveRaw && cachedSaveResult) {
        return cachedSaveResult;
      }
      const parsed = JSON.parse(raw);
      const save = typeof parsed.d === 'string' ? JSON.parse(parsed.d) : parsed;
      cachedSaveKey = key;
      cachedSaveRaw = raw;
      cachedSaveResult = { slot, key, save };
      return cachedSaveResult;
    } catch (_) {
      return null;
    }
  }

  const REWARD_BLOCKER_DEADLOCK_PATTERNS = [
    'Nhân vật đã thay đổi trong lúc nhận thưởng',
    'Tài khoản, nhân vật hoặc dữ liệu đã thay đổi',
    'Tài khoản đã đổi trong lúc nhận thưởng',
    'Save đã thay đổi ở nơi khác',
    'Nhân vật chưa có hồ sơ máy chủ'
  ];
  const REWARD_BLOCKER_ALL_PATTERNS = REWARD_BLOCKER_DEADLOCK_PATTERNS.concat([
    'Giao dịch chưa xác nhận',
    'Đang xác nhận lại giao dịch',
    'Save phần thưởng chưa đồng bộ',
    'chờ máy chủ xác nhận phần thưởng',
    'Phản hồi máy chủ không hợp lệ'
  ]);

  function findRewardBlocker() {
    const retryBtn = document.getElementById('localRewardRetry');
    if (retryBtn && isVisible(retryBtn)) {
      const ov = retryBtn.parentElement?.parentElement || retryBtn.parentElement || retryBtn;
      const text = ov?.textContent || '';
      const isDeadlock = REWARD_BLOCKER_DEADLOCK_PATTERNS.some((p) => text.includes(p));
      return { overlay: ov, retryBtn, text, isDeadlock, isStaleStopped: false };
    }
    if (document.body && document.body.children) {
      for (let i = document.body.children.length - 1; i >= 0; i--) {
        const ch = document.body.children[i];
        if (!ch || ch.tagName !== 'DIV' || !isVisible(ch)) continue;
        let zi = '';
        try { zi = (ch.style && ch.style.zIndex) || window.getComputedStyle(ch).zIndex || ''; } catch (_) {}
        if (String(zi) === '2147483647') {
          const text = ch.textContent || '';
          if (REWARD_BLOCKER_ALL_PATTERNS.some((p) => text.includes(p))) {
            const btn = ch.querySelector ? ch.querySelector('#localRewardRetry') : null;
            const isDeadlock = REWARD_BLOCKER_DEADLOCK_PATTERNS.some((p) => text.includes(p));
            return { overlay: ch, retryBtn: btn, text, isDeadlock, isStaleStopped: false };
          }
          if (/tab hoặc thiết bị khác|đã dừng đồng bộ/i.test(text)) {
            return { overlay: ch, retryBtn: null, text, isDeadlock: false, isStaleStopped: true };
          }
        }
      }
    }
    return null;
  }

  function isInGame() {
    if (findRewardBlocker()) return false;
    const sessionNotice = document.getElementById('sessionEndedNotice');
    if (sessionNotice && isVisible(sessionNotice)) return false;
    const eqNotice = document.getElementById('equipmentRecoveryNotice');
    if (eqNotice && isVisible(eqNotice)) return false;
    const app = document.getElementById('app');
    const loading = document.getElementById('appLoading');
    const gate = document.getElementById('accountGate');
    const csel = document.getElementById('csel');
    const tabLock = document.getElementById('tabLockBox');
    const heroName = document.getElementById('heroName');
    const loadingHidden = !loading || loading.hidden || !isVisible(loading);
    const gateHidden = !gate || !isVisible(gate);
    const cselHidden = !csel || !isVisible(csel);
    const tabLockHidden = !tabLock || !isVisible(tabLock);
    return Boolean(app && loadingHidden && gateHidden && cselHidden && tabLockHidden && heroName && heroName.textContent.trim().length > 0);
  }

  function readBuffState(save) {
    try {
      if (window.__VLM_GAME_BUFFS__ && typeof window.__VLM_GAME_BUFFS__.getState === 'function') {
        const live = window.__VLM_GAME_BUFFS__.getState();
        if (live) return live;
      }
    } catch (_) {}
    if (!save) return null;
    const now = Date.now();
    const buf = save.buf || {};
    const remSec = (k) => {
      const e = buf[k];
      return e && e.until > now ? Math.max(0, Math.round((e.until - now) / 1000)) : 0;
    };
    const countInv = (k) =>
      Array.isArray(save.inv)
        ? save.inv.reduce((acc, it) => acc + (it && it.ktc && it.ktc.k === k ? Number(it.ktc.c) || 0 : 0), 0)
        : 0;
    return {
      ttRem: remSec('tt'),
      tt2Rem: remSec('tt2'),
      luckRem: remSec('luck'),
      ttCount: countInv('tt'),
      ttspCount: countInv('ttsp'),
      qhtCount: countInv('qht')
    };
  }

  function readLiveGameState(save) {
    try {
      if (window.__VLM_GAME_STATE__ && typeof window.__VLM_GAME_STATE__.getLive === 'function') {
        const live = window.__VLM_GAME_STATE__.getLive();
        if (live) return live;
      }
    } catch (_) {}
    return {
      mode: save?.mode || 'farm',
      zone: null,
      alt: 0,
      town: false,
      inDg: save?.mode === 'dg',
      inTower: save?.mode === 'tower',
      dtToday: save?.dt?.today != null ? Number(save.dt.today) : null,
      dtLimit: 140
    };
  }

  function vnDay() {
    return new Date(Date.now() + 7 * 3600 * 1000).toISOString().slice(0, 10);
  }

  function buildWarnings(live) {
    const warns = [];
    if (state.rewardBlockerWarn) warns.push(state.rewardBlockerWarn);
    if (!live) return warns;
    if (live.lvl >= 200 && live.reborn < 10) warns.push('Cấp 200: nên Chuyển sinh');
    if (live.invMax > 0 && live.invCount >= live.invMax) warns.push('Hành trang đầy');
    if (live.pendingTx && !state.rewardBlockerWarn) warns.push('Giao dịch chờ xác nhận');
    if (state.loginBlockedReason) warns.push(state.loginBlockedReason);
    return warns;
  }

  function satUnderLimit(live, ap) {
    const cap = Number(ap && ap.satDailyLimit) === 40 ? 40 : 20;
    return (Number(live && live.satUsed) || 0) < cap;
  }

  // Còn việc trong chế độ Nhiệm vụ sau Dã Tẩu (Sát Thủ ≤ 20 hoặc 40 lệnh bài/ngày, thuyền Phong Lăng Độ)?
  function questExtrasPending(live, now) {
    if (!live || live.lvl < 20) return false;
    const day = vnDay();
    if (state.questExtraGiveUpDay === day) return false;
    const lbReady = live.lb > 0 && live.lbOk && satUnderLimit(live, state.config?.autopilot);
    const boatReady = live.boatLeft > 0;
    if (!lbReady && !boatReady) {
      state.questExtraKey = '';
      return false;
    }
    const key = `${live.lb}|${live.boatLeft}`;
    if (key !== state.questExtraKey || live.inSat || live.inDg) {
      state.questExtraKey = key;
      state.questExtraSince = now;
    } else if (now - state.questExtraSince > 5 * 60 * 1000) {
      state.questExtraGiveUpDay = day;
      return false;
    }
    return true;
  }

  function isUserBusyWithOverlay() {
    if (Date.now() - state.lastHumanAt < 4000) return true;
    const modal = document.getElementById('modal');
    return Boolean(modal && !modal.classList.contains('hidden'));
  }

  function readTelemetry() {
    const inGame = isInGame();
    const saveWrap = readSaveState();
    const s = saveWrap?.save || null;
    const live = readLiveGameState(s);
    const textOf = (id) => document.getElementById(id)?.textContent?.trim() || '';

    let phase = 'Đang tải...';
    if (inGame) phase = 'Trong game';
    else if (isVisible(document.getElementById('tabLockBox'))) phase = 'Khóa trùng tab';
    else if (isVisible(document.getElementById('csel'))) phase = 'Chọn nhân vật';
    else if (isVisible(document.getElementById('accountGate'))) phase = 'Cổng đăng nhập';
    else if (isVisible(document.getElementById('appLoading'))) {
      const cnt = document.querySelector('#appLoading [data-loading-count]')?.textContent?.trim() || '';
      phase = cnt ? `Đang tải (${cnt})` : 'Đang tải tài nguyên';
    }

    return {
      inGame,
      phase,
      charName: String((live && live.name) || (s && s.name) || '').trim(),
      heroName: textOf('heroName'),
      mainSkillName: String(state.config?.autopilot?.mainSkillName || '').trim(),
      level: s?.lvl ?? textOf('lv'),
      mode: live?.mode || s?.mode || 'farm',
      stage: textOf('stageLbl'),
      gold: textOf('gold'),
      knb: s?.knb ?? textOf('knbTop'),
      hp: textOf('hpTxt'),
      mp: textOf('mpTxt'),
      xp: textOf('xpTxt'),
      power: textOf('pwS'),
      dtToday: live?.dtToday ?? s?.dt?.today ?? null,
      dtLimit: live?.dtLimit ?? 140,
      kph: Math.round((Number(live?.kps) || 0) * 3600),
      warnings: buildWarnings(live),
      phucDuyen: s?.rw?.fd ?? null,
      wbTries: s?.rw?.wbTries ?? null,
      wbRank: s?.rw?.wbRank ?? null,
      wbClaimed: s?.rw?.wbClaimed ?? null,
      invCount: Array.isArray(s?.inv) ? s.inv.length : null,
      buffs: readBuffState(s),
      slot: saveWrap?.slot ?? state.config.characterSlot,
      autopilotEnabled: Boolean(state.config.autopilot.enabled),
      loginBlockedReason: state.loginBlockedReason,
      lastActionText: state.lastActionText,
      expPerHour: state.expPerHour || 0,
      goldPerMin: state.goldPerMin || 0,
      towerToday: typeof state.lastTowerToday === 'number' ? state.lastTowerToday : -1,
      towerStuckUntil: state.towerStuckUntil || 0,
      benchZone: state.farmBench && state.farmBench.phase === 'done' ? state.farmBench.winnerZone : null
    };
  }

  function isGameTxBusy() {
    try {
      if (typeof localRewardBusy !== 'undefined' && localRewardBusy) return true;
      if (typeof localRewardPending === 'function' && localRewardPending()) return true;
      if (window.localGameStorage && (window.localGameStorage.frozen || window.localGameStorage.pending > 0)) return true;
      if (typeof localEquipmentJobs !== 'undefined' && localEquipmentJobs && localEquipmentJobs.size > 0) return true;
      if (typeof localProgressionPointsQueue !== 'undefined' && localProgressionPointsQueue?.entries?.length > 0) return true;
      const lvTx = window.__VLM_GAME_STATE__ && typeof window.__VLM_GAME_STATE__.getLive === 'function'
        ? window.__VLM_GAME_STATE__.getLive()
        : null;
      if (lvTx && (lvTx.rewardBusy || lvTx.pendingTx || lvTx.storageFrozen || lvTx.storagePending || lvTx.jobsBusy)) return true;
    } catch (_) {
      return true;
    }
    return false;
  }

  function isInCombatInstance(live) {
    return Boolean(live && (live.inTower || live.inDg || live.inSat || live.inBattlefield || live.inVuotAi || live.goldBoss?.active));
  }

  function wantHuntFieldGoldBoss(live, ap) {
    if (!ap || ap.doFieldGoldBoss === false || (Number(live?.lvl) || 0) < 90) {
      state.gbUnknownSince = 0;
      return false;
    }
    const gb = live?.goldBoss;
    if (gb && (gb.done || gb.wait === 'new' || gb.wait === 'weak')) {
      state.gbUnknownSince = 0;
      return false;
    }
    if (gb && gb.known) {
      state.gbUnknownSince = 0;
      return true;
    }
    if (state.gbUnknownSince > 0 && Date.now() - state.gbUnknownSince >= 45000) {
      return false;
    }
    const onFieldNow = Boolean(
      live && !live.town && !live.inTower && !live.inDg && !live.inSat &&
      !live.dead && !live.inWorldBossArena && !live.inVuotAi && !live.inBattlefield
    );
    if (onFieldNow && !state.gbUnknownSince) {
      state.gbUnknownSince = Date.now();
    }
    return true;
  }

  function formatGoldBossHud(gb) {
    if (!gb) return '';
    const ls = Math.max(0, gb.leftSec | 0);
    const mm = Math.floor(ls / 60);
    const ss = String(ls % 60).padStart(2, '0');
    return `👑 Đang hạ Trùm Hoàng Kim (${gb.hpPct || '?'}% · còn ${mm}:${ss} · ${gb.kills | 0}/${(gb.perDay | 0) || 5})`;
  }

  async function runWithTxLock(fn, cooldownMs = 2500) {
    if (state.txBusy || Date.now() < state.txCooldownUntil || isGameTxBusy()) return null;
    state.txBusy = true;
    try {
      return await fn();
    } finally {
      state.txBusy = false;
      state.txCooldownUntil = Date.now() + cooldownMs;
    }
  }

  async function waitTxIdle(maxWaitMs = 4000) {
    const end = Date.now() + maxWaitMs;
    while (Date.now() < end && isGameTxBusy()) {
      await sleep(250);
    }
    return !isGameTxBusy();
  }

  function handleSessionAndRecoveryNotices() {
    const now = Date.now();
    const sessionNotice = document.getElementById('sessionEndedNotice');
    if (sessionNotice && isVisible(sessionNotice)) {
      let lastRelAt = 0;
      let relCnt = 0;
      let winStart = 0;
      try {
        lastRelAt = parseInt(sessionStorage.getItem('__vlm_session_reload_at') || '0', 10) || 0;
        relCnt = parseInt(sessionStorage.getItem('__vlm_session_reload_cnt') || '0', 10) || 0;
        winStart = parseInt(sessionStorage.getItem('__vlm_session_reload_win_start') || '0', 10) || 0;
      } catch (_) {}
      if (!winStart || now - winStart > 120000) {
        winStart = now;
        relCnt = 0;
      }
      const cooldownMs = relCnt >= 4 ? 60000 : 8000;
      if (now - lastRelAt < cooldownMs) {
        setAction(relCnt >= 4 ? 'Phiên kết thúc liên tục — tạm nghỉ 60s' : 'Chờ tải lại phiên đăng nhập...');
        return true;
      }
      try {
        sessionStorage.setItem('__vlm_session_reload_at', String(now));
        sessionStorage.setItem('__vlm_session_reload_cnt', String(relCnt + 1));
        sessionStorage.setItem('__vlm_session_reload_win_start', String(winStart));
      } catch (_) {}
      setAction('Phiên chơi kết thúc — tự bấm [Đăng nhập lại]');
      const btns = Array.from(sessionNotice.querySelectorAll('button'));
      const relBtn = btns.find((b) => /đăng nhập lại/i.test(b.textContent || '')) || btns[0];
      if (relBtn) safeClick(relBtn);
      else try { location.reload(); } catch (_) {}
      return true;
    }

    const eqNotice = document.getElementById('equipmentRecoveryNotice');
    if (eqNotice && isVisible(eqNotice)) {
      const sqlTxt = (document.getElementById('sqliteStatus')?.textContent || '').replace(/\s+/g, ' ').trim();
      if (/phiên chơi đã kết thúc/i.test(sqlTxt)) {
        setAction(`Lỗi khôi phục trang bị: ${sqlTxt.slice(0, 60)}`);
        return true;
      }
      let lastEqAt = 0;
      let eqCnt = 0;
      let eqWinStart = 0;
      try {
        lastEqAt = parseInt(sessionStorage.getItem('__vlm_equip_recover_at') || '0', 10) || 0;
        eqCnt = parseInt(sessionStorage.getItem('__vlm_equip_recover_cnt') || '0', 10) || 0;
        eqWinStart = parseInt(sessionStorage.getItem('__vlm_equip_recover_win') || '0', 10) || 0;
      } catch (_) {}
      if (!eqWinStart || now - eqWinStart > 600000) {
        eqWinStart = now;
        eqCnt = 0;
      }
      if (eqCnt >= 5) {
        setAction('Khôi phục trang bị 5 lần chưa xong — chờ kiểm tra');
        return true;
      }
      if (now - lastEqAt < 8000) return true;
      const eqButtons = Array.from(eqNotice.querySelectorAll('button'));
      const eqBtn = eqButtons.find((b) => /lưu bản gốc và khôi phục trang bị|khôi phục trang bị/i.test(b.textContent || '')) || eqButtons[0];
      if (eqBtn) {
        try {
          sessionStorage.setItem('__vlm_equip_recover_at', String(now));
          sessionStorage.setItem('__vlm_equip_recover_cnt', String(eqCnt + 1));
          sessionStorage.setItem('__vlm_equip_recover_win', String(eqWinStart));
        } catch (_) {}
        setAction('Tự chọn Lưu bản gốc và khôi phục trang bị');
        safeClick(eqBtn);
      }
      return true;
    } else {
      try {
        if (sessionStorage.getItem('__vlm_equip_recover_cnt') !== '0') {
          sessionStorage.setItem('__vlm_equip_recover_cnt', '0');
        }
      } catch (_) {}
    }
    return false;
  }

  // ==================== AUTO LOGIN & LOADING RECOVERY ====================
  function handleLoadingScreen() {
    const loading = document.getElementById('appLoading');
    if (!loading || !isVisible(loading)) {
      state.loadingLastCount = '';
      state.loadingStuckSince = 0;
      state.loadingRetryCount = 0;
      return false;
    }

    const countText = loading.querySelector('[data-loading-count]')?.textContent?.trim() || '';
    const labelText = loading.querySelector('[data-loading-label]')?.textContent?.trim() || '';
    const sig = `${labelText}|${countText}`;
    const now = Date.now();
    if (sig !== state.loadingLastCount) {
      state.loadingLastCount = sig;
      state.loadingStuckSince = now;
      return true;
    }

    const retryBtn = loading.querySelector('button:not([hidden])');
    if (retryBtn && /tải lại trang/i.test(retryBtn.textContent || '')) {
      if (now - state.loadingLastRetryAt >= 12000) {
        state.loadingLastRetryAt = now;
        safeClick(retryBtn);
        setAction('Lỗi tải game — tự tải lại trang...');
      }
      return true;
    }

    // Nếu kẹt quá 6 giây
    if (state.loadingStuckSince && now - state.loadingStuckSince > 6000) {
      if (state.loadingRetryCount < 2 && now - state.loadingLastRetryAt >= 5000) {
        if (retryBtn) {
          safeClick(retryBtn);
          state.loadingRetryCount += 1;
          state.loadingLastRetryAt = now;
          setAction(`Thử tải lại tài nguyên (${state.loadingRetryCount}/2)`);
        }
      } else if (state.loadingRetryCount >= 2 && now - state.loadingLastRetryAt >= 5000) {
        const m = countText.match(/(\d+)\s*\/\s*(\d+)/);
        const loadedNum = m ? Number(m[1]) : 0;
        if (loadedNum > 0) {
          try {
            window.localGameLoading?.finish?.();
          } catch (_) {}
          loading.hidden = true;
          loading.style.display = 'none';
          setAction('Bỏ qua file kẹt, vào thẳng game');
        } else if (now - state.loadingLastRetryAt >= 12000) {
          state.loadingLastRetryAt = now;
          setAction('Tải tài nguyên kẹt 0% — tự tải lại...');
          try { location.reload(); } catch (_) {}
        }
      }
    }
    return true;
  }

  async function checkServerHealthy() {
    const now = Date.now();
    if (now - state.healthCacheAt < 4000) return state.healthCacheOk;
    let ok = false;
    try {
      const r = await fetch('/api/health', { cache: 'no-store', signal: AbortSignal.timeout(8000) });
      ok = Boolean(r && r.ok);
    } catch (_) {
      ok = false;
    }
    state.healthCacheAt = Date.now();
    state.healthCacheOk = ok;
    return ok;
  }

  function isProtectedBattleLive(live) {
    const st = live || (window.__VLM_GAME_STATE__ && typeof window.__VLM_GAME_STATE__.getLive === 'function' ? window.__VLM_GAME_STATE__.getLive() : null);
    return Boolean(st && (st.inVuotAi || st.inVa || st.vaPreparing || st.inWorldBossArena || document.getElementById('vuotAiHud')));
  }

  async function checkEmptyMapReload(live) {
    const townBar = document.getElementById('townBar');
    if (!isInGame() || !live || live.town || live.mode === 'town' || (townBar && isVisible(townBar)) ||
        live.dead || live.inTransition || live.inWorldBossArena || live.inVuotAi || live.vaPreparing ||
        live.goldBoss?.active ||
        document.getElementById('vuotAiHud') ||
        live.rewardBusy || live.pendingTx || live.storageFrozen || live.jobsBusy || live.mapAvailable === false ||
        document.body?.classList?.contains('u20win')) {
      state.emptyMapSince = 0;
      return false;
    }
    if (live.enemyCount !== 0 || live.rawEnemyCount !== 0) {
      state.emptyMapSince = 0;
      return false;
    }
    const now = Date.now();
    if (!state.emptyMapSince) {
      state.emptyMapSince = now;
      return false;
    }
    if (now - state.emptyMapSince < 10000) return false;
    let lastRelAt = 0;
    try {
      lastRelAt = parseInt(sessionStorage.getItem('__vlm_empty_map_reload_at') || '0', 10) || 0;
    } catch (_) {}
    if (lastRelAt && now - lastRelAt < 45000) return false;
    if (!(await checkServerHealthy())) return false;
    try {
      sessionStorage.setItem('__vlm_empty_map_reload_at', String(now));
    } catch (_) {}
    window.__VLM_GAME_ACTIONS__?.flushSaveQuick?.();
    state.emptyMapSince = 0;
    setAction('Toàn map không có quái (10s) — tự tải lại tab...');
    try { location.reload(); } catch (_) {}
    return true;
  }

  function clearStaleRewardPendingKeys() {
    let cleared = 0;
    try {
      const keys = [];
      for (let i = 0; i < localStorage.length; i++) {
        const k = localStorage.key(i);
        if (k && (k.startsWith('vltk_reward_pending:') || k.startsWith('vltk_christmas_pending:'))) keys.push(k);
      }
      for (const k of keys) {
        localStorage.removeItem(k);
        cleared++;
      }
    } catch (_) {}
    // Intentionally do NOT call localGameStorage.unfreeze() before reload so stale local save cannot overwrite server
    return cleared;
  }

  async function handleRewardBlocker() {
    const blocker = findRewardBlocker();
    if (!blocker) {
      state.rewardBlockerSince = 0;
      state.rewardRetryClickAt = 0;
      state.rewardRetryClicks = 0;
      state.rewardBlockerWarn = '';
      return false;
    }
    if (blocker.isStaleStopped) {
      state.rewardBlockerWarn = 'Tab dừng đồng bộ (nhân vật đang mở ở nơi khác)';
      setAction(state.rewardBlockerWarn);
      return true;
    }

    const now = Date.now();
    if (!state.rewardBlockerSince) {
      state.rewardBlockerSince = now;
      state.rewardRetryClickAt = 0;
      state.rewardRetryClicks = 0;
    }
    const elapsed = now - state.rewardBlockerSince;
    const protectedBattle = isProtectedBattleLive(null);

    let cnt = 0;
    let winStart = 0;
    let lastRelAt = 0;
    try {
      cnt = parseInt(sessionStorage.getItem('__vlm_rw_reload_cnt') || '0', 10) || 0;
      winStart = parseInt(sessionStorage.getItem('__vlm_rw_reload_win_start') || '0', 10) || 0;
      lastRelAt = parseInt(sessionStorage.getItem('__vlm_rw_reload_at') || '0', 10) || 0;
    } catch (_) {}

    if (!winStart || now - winStart > 600000) {
      winStart = now;
      cnt = 0;
    }

    if (cnt >= 3) {
      if (protectedBattle) {
        state.rewardBlockerWarn = 'Đang trong VA/Boss HK — tạm hoãn reload khóa giao dịch';
        setAction(state.rewardBlockerWarn);
      } else {
        const waitMs = 180000;
        const sinceLastRel = lastRelAt ? (now - lastRelAt) : waitMs;
        if (sinceLastRel >= waitMs && await checkServerHealthy()) {
          clearStaleRewardPendingKeys();
          try {
            sessionStorage.setItem('__vlm_rw_reload_cnt', '0');
            sessionStorage.setItem('__vlm_rw_reload_at', String(now));
            sessionStorage.setItem('__vlm_rw_reload_win_start', String(now));
          } catch (_) {}
          state.rewardBlockerSince = 0;
          state.rewardRetryClickAt = 0;
          state.rewardRetryClicks = 0;
          state.rewardBlockerWarn = '';
          setAction('Tự dọn khóa giao dịch cũ & tải lại tab...');
          try { location.reload(); } catch (_) {}
          return true;
        }
        const remSec = Math.max(1, Math.ceil(Math.max(0, waitMs - sinceLastRel) / 1000));
        state.rewardBlockerWarn = `Khóa giao dịch lặp 3 lần — tự dọn & tải lại sau ${remSec}s`;
        setAction(state.rewardBlockerWarn);
        return true;
      }
    }

    const recordReload = () => {
      try {
        sessionStorage.setItem('__vlm_rw_reload_cnt', String(cnt + 1));
        sessionStorage.setItem('__vlm_rw_reload_at', String(now));
        sessionStorage.setItem('__vlm_rw_reload_win_start', String(winStart));
      } catch (_) {}
      state.rewardBlockerSince = 0;
      state.rewardRetryClickAt = 0;
      state.rewardRetryClicks = 0;
      state.rewardBlockerWarn = '';
    };

    if (blocker.isDeadlock) {
      if (protectedBattle) {
        state.rewardBlockerWarn = 'Đang trong VA/Boss HK — tạm hoãn reload khóa giao dịch';
        setAction(state.rewardBlockerWarn);
      } else {
        const backoffMs = cnt === 0 ? 6000 : (cnt === 1 ? 15000 : 30000);
        const sinceLastRel = lastRelAt ? (now - lastRelAt) : backoffMs;
        if (elapsed >= backoffMs && sinceLastRel >= backoffMs) {
          if (!(await checkServerHealthy())) {
            state.rewardBlockerWarn = 'Máy chủ đang 502/bảo trì — giữ tab chờ kết nối lại...';
            setAction(state.rewardBlockerWarn);
            return true;
          }
          if (cnt >= 1) clearStaleRewardPendingKeys();
          recordReload();
          setAction('Lỗi khóa giao dịch — đang tự tải lại tab...');
          try { location.reload(); } catch (_) {}
          return true;
        }
        const remSec = Math.max(1, Math.ceil(Math.max(backoffMs - elapsed, lastRelAt ? Math.max(0, backoffMs - sinceLastRel) : 0) / 1000));
        state.rewardBlockerWarn = `Khóa giao dịch — tự reload sau ${remSec}s`;
        setAction(state.rewardBlockerWarn);
        return true;
      }
    }

    if (!protectedBattle && elapsed >= 75000 && (!lastRelAt || now - lastRelAt >= 15000)) {
      if (!(await checkServerHealthy())) {
        state.rewardBlockerWarn = 'Máy chủ đang 502/bảo trì — giữ tab chờ kết nối lại...';
        setAction(state.rewardBlockerWarn);
        return true;
      }
      recordReload();
      setAction('Giao dịch chưa xác nhận quá 75s — đang tự tải lại tab...');
      try { location.reload(); } catch (_) {}
      return true;
    }

    if (protectedBattle && state.rewardRetryClicks >= 3 && elapsed >= 25000 && (!lastRelAt || now - lastRelAt >= 15000)) {
      if (!(await checkServerHealthy())) {
        state.rewardBlockerWarn = 'Máy chủ đang 502/bảo trì — giữ tab chờ kết nối lại...';
        setAction(state.rewardBlockerWarn);
        return true;
      }
      clearStaleRewardPendingKeys();
      recordReload();
      setAction('Khóa giao dịch kẹt sau 3/3 lần thử trong VA — tự dọn & tải lại tab...');
      try { location.reload(); } catch (_) {}
      return true;
    }

    if (blocker.retryBtn && isVisible(blocker.retryBtn) && state.rewardRetryClicks < 3 && now - state.rewardRetryClickAt >= 6000) {
      if (await checkServerHealthy()) {
        const lvRetry = readLiveGameState(null);
        const safeToGoTown = Boolean(lvRetry && !lvRetry.town && !lvRetry.inVuotAi && !lvRetry.inWorldBossArena && !lvRetry.inWb && !lvRetry.dead);
        if (safeToGoTown) {
          const gaRetry = window.__VLM_GAME_ACTIONS__;
          if (gaRetry && typeof gaRetry.goTown === 'function') {
            try { gaRetry.goTown(); } catch (_) {}
          }
          state.rewardRetryClickAt = now;
          setAction('Về thành trước khi thử xác nhận lại giao dịch...');
          return true;
        }
        state.rewardRetryClickAt = now;
        state.rewardRetryClicks += 1;
        setAction(`Tự bấm [Thử xác nhận lại] (${state.rewardRetryClicks}/3)`);
        safeClick(blocker.retryBtn);
      } else {
        state.rewardBlockerWarn = 'Máy chủ đang 502/bảo trì — giữ tab chờ kết nối lại...';
        setAction(state.rewardBlockerWarn);
        return true;
      }
    }

    state.rewardBlockerWarn = `Giao dịch chờ xác nhận (${Math.floor(elapsed / 1000)}s/75s)`;
    return true;
  }

  function handleTabLock() {
    const box = document.getElementById('tabLockBox');
    if (!box || !isVisible(box)) return false;
    const btn = document.getElementById('tabGo');
    if (btn) {
      safeClick(btn);
      setAction('Tự mở khóa trùng tab (#tabGo)');
    }
    return true;
  }

  function handleAccountGate() {
    const gate = document.getElementById('accountGate');
    if (!gate || !isVisible(gate)) {
      state.loginBlockedReason = '';
      state.loginBackoffCount = 0;
      state.loginRetryAfter = 0;
      state.loginLastErrMsg = '';
      return false;
    }

    const msgEl = gate.querySelector('.account-message');
    const msgText = msgEl?.textContent?.trim() || '';
    if (/không đúng|không tồn tại|bị khóa vĩnh viễn|sai mật khẩu/i.test(msgText)) {
      state.loginBlockedReason = msgText;
      setAction(`Dừng đăng nhập: ${msgText}`);
      return true;
    }

    const now = Date.now();
    if (msgText && msgText !== state.loginLastErrMsg &&
        /quá nhiều|429|quá chậm|502|503|504|kết nối|timeout|không phản hồi|hết thời gian/i.test(msgText)) {
      state.loginLastErrMsg = msgText;
      state.loginBackoffCount += 1;
      const waitSec = Math.min(45, 15 * state.loginBackoffCount);
      state.loginRetryAfter = now + waitSec * 1000;
      setAction(`Máy chủ bận (${waitSec}s tự thử lại): ${msgText.slice(0, 42)}`);
      return true;
    }

    if (!state.config.autoLogin || !state.config.username || !state.config.password) {
      return true;
    }

    const uInput = document.getElementById('accountUsername') || gate.querySelector('input[name="username"]');
    const pInput = document.getElementById('accountPassword') || gate.querySelector('input[name="password"]');
    const submitBtn = gate.querySelector('#accountForm button.primary[type="submit"], button.primary[type="submit"]');

    if (submitBtn && submitBtn.disabled) return true;
    if (now < state.loginRetryAfter) {
      const rem = Math.max(1, Math.ceil((state.loginRetryAfter - now) / 1000));
      setAction(`Chờ thử lại đăng nhập (${rem}s)...`);
      return true;
    }
    if (now - state.lastLoginSubmitAt < 11000) return true;

    if (uInput && pInput && submitBtn) {
      setInputValue(uInput, state.config.username);
      setInputValue(pInput, state.config.password);
      state.lastLoginSubmitAt = now;
      state.loginLastErrMsg = '';
      safeClick(submitBtn);
      setAction(`Đang tự đăng nhập (${state.config.username})...`);
    }
    return true;
  }

  function handleCharSelect() {
    const csel = document.getElementById('csel');
    if (!csel || !isVisible(csel)) return false;
    if (!state.config.autoLogin) return true;

    const now = Date.now();
    if (now - state.lastCharGoAt < 4000) return true;

    const wantSlot = [0, 1, 2].includes(Number(state.config.characterSlot))
      ? Number(state.config.characterSlot)
      : 0;

    let slotEl = csel.querySelector(`.cs-slot[data-i="${wantSlot}"]:not(.empty)`);
    if (!slotEl) {
      slotEl = csel.querySelector('.cs-slot:not(.empty)');
    }
    const goBtn = document.getElementById('csGo');
    if (slotEl && goBtn) {
      state.lastCharGoAt = now;
      safeClick(slotEl);
      setTimeout(() => safeClick(goBtn), 250);
      setAction(`Vào nhân vật Ô ${wantSlot + 1}`);
    }
    return true;
  }

  function evalTowerDailyLimit(live, ap) {
    const rawBest = Math.max(0, Math.floor(Number(live?.towerBest) || 0));
    const rawCur = Math.max(0, Math.floor(Number(live?.towerCurFloor) || 0));
    const curBestFl = rawBest > 0 ? rawBest : (rawCur > 1 ? rawCur - 1 : 0);
    const vnDayKey = new Date(Date.now() + 7 * 3600 * 1000).toISOString().slice(0, 10);
    const rawChar = String(live?.name || '').trim().toLowerCase().replace(/[^a-z0-9_\u00c0-\u024f\u1e00-\u1eff]+/gi, '_').slice(0, 40);
    const tdKey = rawChar ? ('vlm_tower_daily_v1_' + rawChar) : 'vlm_tower_daily_v1';
    let td = { date: vnDayKey, startFloor: curBestFl, maxBest: curBestFl, logged: false };
    try {
      const rawTd = localStorage.getItem(tdKey);
      if (rawTd) {
        const parsedTd = JSON.parse(rawTd);
        if (parsedTd && parsedTd.date === vnDayKey && Number(parsedTd.startFloor) > 0) {
          td = {
            date: vnDayKey,
            startFloor: Math.max(0, Math.floor(Number(parsedTd.startFloor) || 0)),
            maxBest: Math.max(0, Math.floor(Number(parsedTd.maxBest) || 0)),
            logged: Boolean(parsedTd.logged)
          };
        }
      }
    } catch {}
    if (ap && ap._towerFloorDate === vnDayKey && Number(ap._towerStartFloorToday) > 0) {
      const syncStart = Math.floor(Number(ap._towerStartFloorToday));
      if (curBestFl <= 0 || syncStart <= curBestFl) {
        if (!td.startFloor || td.startFloor <= 0 || syncStart < td.startFloor) {
          td.startFloor = syncStart;
        }
      }
    }
    if (curBestFl > 0 && (!td.startFloor || td.startFloor <= 0 || curBestFl < td.startFloor)) {
      td.startFloor = curBestFl;
    }
    td.maxBest = Math.max(Number(td.maxBest) || 0, curBestFl);
    if (td.startFloor > 0 || td.maxBest > 0) {
      try { localStorage.setItem(tdKey, JSON.stringify(td)); } catch {}
    }
    const effectiveBest = Math.max(curBestFl, Number(td.maxBest) || 0);
    const localTodayCount = (effectiveBest > 0 && td.startFloor > 0) ? Math.max(0, effectiveBest - td.startFloor) : 0;
    const limit = Math.max(0, Math.floor(Number(ap?.towerDailyLimit ?? 500) || 0));
    const cfgSrvCap = (ap && ap._towerServerCappedDate === vnDayKey) ? (Number(ap._towerServerCapCount) || 0) : 0;
    const paidToday = (typeof live?.towerPaidToday === 'number' && Number.isFinite(live.towerPaidToday) && live.towerPaidToday >= 0)
      ? Math.floor(live.towerPaidToday)
      : -1;
    const paidLimit = (typeof live?.towerPaidLimit === 'number' && Number.isFinite(live.towerPaidLimit) && live.towerPaidLimit > 0)
      ? Math.floor(live.towerPaidLimit)
      : 0;
    const paidBaseBest = Math.max(0, Math.floor(Number(live?.towerPaidBaseBest) || 0));
    const paidCapBest = Math.max(0, Math.floor(Number(live?.towerPaidCapBest) || 0));
    const paidCapped = Boolean(paidToday >= 0 && paidLimit > 0 && paidToday >= paidLimit);
    let todayCount = localTodayCount;
    if (paidToday >= 0) {
      if (paidCapped) {
        const anchorBest = paidCapBest > 0 ? paidCapBest : (paidBaseBest > 0 ? paidBaseBest : effectiveBest);
        todayCount = paidToday + Math.max(0, effectiveBest - anchorBest);
      } else {
        const anchorBest = paidBaseBest > 0 ? paidBaseBest : effectiveBest;
        todayCount = paidToday + Math.max(0, effectiveBest - anchorBest);
      }
    }
    const hasServerPaid = paidToday >= 0 && paidLimit > 0;
    const serverCapCount = Math.max(Number(live?.towerDailyCapCount) || 0, cfgSrvCap, paidCapped ? paidLimit : 0);
    const serverCapped = hasServerPaid
      ? paidCapped
      : Boolean(live?.towerDailyCapped === true || paidCapped || (ap && ap._towerServerCappedDate === vnDayKey));
    const effectiveTodayCount = (paidToday >= 0)
      ? todayCount
      : (serverCapped ? Math.max(todayCount, serverCapCount || limit || 500) : todayCount);
    const effectiveLimit = limit > 0 ? limit : (serverCapCount || paidLimit || 500);
    const reached = Boolean(
      ap?.afterDailyMode === 'tower' &&
      ap?.towerAfterLimitMode !== 'keep' &&
      ((limit > 0 && effectiveTodayCount >= limit) || serverCapped)
    );
    return {
      todayCount: effectiveTodayCount,
      limit,
      effectiveLimit,
      serverCapped,
      serverCapCount,
      serverConfirmed: paidToday >= 0,
      paidToday,
      paidLimit,
      reached,
      td,
      tdKey
    };
  }

  async function checkAutoTowerEase(live, ap, now) {
    if (!ap || !ap.autoTowerEase || state.towerEaseBusy) return false;
    if (now < (state.towerEaseNextAt || 0)) return false;
    if (!live || live.dead || live.inDg || live.inSat || live.inBattlefield || live.inVuotAi || live.vaPreparing || live.inWorldBossArena || live.inWb) return false;
    if (isGameTxBusy() || state.txBusy) return false;
    const bridge = window.__VLM_TOWER_EASE__;
    if (!bridge || typeof bridge.ready !== 'function' || !bridge.ready()) return false;
    state.towerEaseBusy = true;
    try {
      let st = await bridge.getStatus(false);
      if (!st || !st.ok) {
        state.towerEaseNextAt = now + 60000;
        return false;
      }
      const ignorePaidCap = Number(ap.towerDailyLimit) === 0 || Number(ap.towerDailyLimit) > 500;
      if (st.usedToday || (!ignorePaidCap && st.paidSpent)) {
        state.towerEaseNextAt = now + 10 * 60000;
        return false;
      }
      const easeActive = Boolean(st.ease && Number(st.ease.to) > 0 && (Number(st.towerBest) || 0) < Number(st.ease.to));
      if (easeActive) {
        state.towerEaseNextAt = now + 10 * 60000;
        return false;
      }
      if (st.tokens <= 0) {
        if (st.boughtToday || st.knb < st.kim) {
          state.towerEaseNextAt = now + 10 * 60000;
          return false;
        }
        await waitTxIdle(3500);
        const br = await runWithTxLock(() => bridge.buy({ ignorePaidCap }).catch(() => null), 4000);
        if (!br || !br.ok) {
          const reason = (br && br.reason) || (isGameTxBusy() ? 'busy' : 'không rõ');
          if (reason === 'busy') {
            state.towerEaseNextAt = now + 10000;
          } else {
            state.towerEaseNextAt = now + 60000;
            log(`⚠️ Mua LB Hồi Tháp chưa thành công (${reason}), thử lại sau 60s`);
          }
          return false;
        }
        log(`🎫 Đã mua 1 Lệnh Bài Hồi Tháp (-${st.kim} KNB)`);
        await sleep(350);
        st = await bridge.getStatus(true);
        if (!st || !st.ok || st.tokens <= 0) {
          log(`⚠️ Chưa thấy LB Hồi Tháp trong túi sau khi mua, thử lại sau 60s`);
          state.towerEaseNextAt = now + 60000;
          return false;
        }
      }
      if (st.tokens > 0 && !st.usedToday) {
        if (st.inTower || live.inTower) {
          const actions = window.__VLM_GAME_ACTIONS__;
          if (actions && typeof actions.exitTowerForWb === 'function') actions.exitTowerForWb();
          else await withStealth(() => switchMode('farm'));
          const deadline = Date.now() + 4000;
          while (Date.now() < deadline) {
            await sleep(250);
            const cur = readLiveGameState(null);
            if (cur && !cur.inTower) break;
          }
          const afterExit = readLiveGameState(null);
          if (afterExit && afterExit.inTower) {
            state.towerEaseNextAt = now + 3000;
            return true;
          }
        }
        await waitTxIdle(3500);
        const ur = await bridge.use({ ignorePaidCap });
        if (ur && ur.ok) {
          state.towerEaseNextAt = now + 10 * 60000;
          log(`🗼 Đã dùng Lệnh Bài Hồi Tháp (tầng ${ur.from}–${ur.to} dễ như 1–${ur.floors || 500})`);
          setAction(`Đã dùng LB Hồi Tháp (${ur.from}–${ur.to})`);
          return true;
        }
        const urReason = (ur && ur.reason) || 'không rõ';
        if (urReason === 'busy') {
          state.towerEaseNextAt = now + 10000;
        } else {
          state.towerEaseNextAt = now + 60000;
          log(`⚠️ Dùng LB Hồi Tháp chưa thành công (${urReason}), thử lại sau 60s`);
        }
      }
      return false;
    } catch (e) {
      log(`⚠️ Lỗi xử lý LB Hồi Tháp: ${(e && e.message) || e}`);
      state.towerEaseNextAt = now + 60000;
      return false;
    } finally {
      state.towerEaseBusy = false;
    }
  }

  // ==================== AUTOPILOT v622 ACTIONS ====================
  async function switchMode(targetMode) {
    if (isGameTxBusy()) return false;
    if (targetMode === 'tower') {
      const et = window.__VLM_GAME_ACTIONS__?.enterTower?.();
      if (et && et.ok) {
        setAction('Chuyển chế độ: Leo Tháp');
        return true;
      }
    }
    const mswBtn = document.getElementById('mswBtn');
    if (!mswBtn) return false;
    safeClick(mswBtn);
    await sleep(180);
    const btn = document.querySelector(`#mswMenu button[data-msw="${targetMode}"]`);
    if (btn) {
      safeClick(btn);
      await sleep(200);
      setAction(`Chuyển chế độ: ${targetMode}`);
      return true;
    }
    return false;
  }

  async function selectFarmMap(zoneIndex, altIndex) {
    const zoneBtn = document.getElementById('u20zone');
    if (!zoneBtn) return false;
    safeClick(zoneBtn);
    await sleep(220);

    const zl = document.getElementById('u20zl');
    if (!zl) return false;

    let target = null;
    if (Number(altIndex) > 0) {
      target = zl.querySelector(`[data-za="${zoneIndex}:${altIndex}"]`);
    }
    if (!target) {
      target = zl.querySelector(`.zrow[data-z="${zoneIndex}"]`);
    }
    if (target) {
      safeClick(target);
      await sleep(200);
      setAction(`Chọn map luyện công (${zoneIndex}:${altIndex})`);
      return true;
    }
    return false;
  }

  function isTownOnlyBlocked() {
    const actions = window.__VLM_GAME_ACTIONS__;
    return Boolean(actions && typeof actions.isTownOnlyActive === 'function' && actions.isTownOnlyActive() &&
      typeof actions.isTownReady === 'function' && !actions.isTownReady());
  }

  function resolveGoldGrps(ap) {
    const sgMap = {
      kim_phong: [36], dinh_quoc: [32, 33], thien_hoang: [35], nhu_tinh: [38],
      hiep_cot: [37], an_bang: [34], dong_sat: [30], hong_anh: [40]
    };
    const grps = [];
    if (Array.isArray(ap.sellSharedGoldSets)) {
      for (const sid of ap.sellSharedGoldSets) {
        const arr = sgMap[sid];
        if (Array.isArray(arr)) for (const g of arr) if (!grps.includes(g)) grps.push(g);
      }
    }
    return grps;
  }

  function canStartTownTripNow(live, ap, invNearFull) {
    if (!live || live.inVuotAi || live.vaPreparing || live.inWorldBossArena || live.inDg || live.inSat || live.inBattlefield) return false;
    if (ap && ap.doFieldGoldBoss !== false && live.goldBoss?.active) return false;
    if (!invNearFull && ap && ap.doFieldGoldBoss !== false && live.goldBoss && !live.goldBoss.active && !live.goldBoss.done && !live.goldBoss.wait && live.goldBoss.nextSpawnSec >= 0 && live.goldBoss.nextSpawnSec <= 120) return false;
    if (live.dead || (live.tpCd || 0) > 0) return false;
    if (live.inTower) {
      if (!invNearFull) return false;
      const hpPct = typeof live.towerEnemyHpPct === 'number' ? live.towerEnemyHpPct : -1;
      if (hpPct >= 1 && hpPct <= 85) return false;
    }
    return true;
  }

  function computeDongSonPlan(lv, cfg) {
    if (!lv || !cfg || !cfg.evDongSonEnabled) {
      return { enabled: false, opened: 0, target: 8, canOpenCount: 0, needFull: 0, fullReady: false };
    }
    const maxBoxes = Math.max(1, Math.min(8, Number(cfg.evDongSonMaxBoxes) || 8));
    const opened = Number(lv.dongSonOpened) || 0;
    const total = Number(lv.dongSonTotal) || 8;
    const target = Math.min(maxBoxes, total);
    const tokens = Number(lv.tokens) || 0;
    const prices = (Array.isArray(lv.dongSonPrices) && lv.dongSonPrices.length >= total)
      ? lv.dongSonPrices
      : [10, 35, 50, 80, 150, 300, 400, 400];
    let needFull = 0;
    let rem = tokens;
    let canOpenCount = 0;
    for (let i = opened; i < target; i++) {
      const p = Math.max(0, Number(prices[i]) || 0);
      needFull += p;
      if (p > 0 && rem >= p && canOpenCount === (i - opened)) {
        rem -= p;
        canOpenCount++;
      }
    }
    const fullReady = opened < target && needFull > 0 && tokens >= needFull;
    return { enabled: true, opened, target, canOpenCount, needFull, fullReady };
  }

  function wantDongSonOpen(lv, cfg) {
    const plan = computeDongSonPlan(lv, cfg);
    return plan.enabled && plan.canOpenCount > 0;
  }

  function wantDongSonFullTrip(lv, cfg) {
    return computeDongSonPlan(lv, cfg).fullReady;
  }

  function wantDongSonSmartBatchTrip(lv, cfg, nowMs, lastBatchAt) {
    const plan = computeDongSonPlan(lv, cfg);
    if (!plan.enabled || plan.fullReady || plan.canOpenCount <= 0) return false;
    const vnHour = new Date(nowMs + 7 * 3600000).getUTCHours();
    if (vnHour >= 22) return (nowMs - (lastBatchAt || 0)) >= 30 * 60000;
    return plan.canOpenCount >= 3 && (nowMs - (lastBatchAt || 0)) >= 60 * 60000;
  }

  function startTownTrip(live, currentMode, reason, dedicatedDongSon = false) {
    const actions = window.__VLM_GAME_ACTIONS__;
    if (!actions || typeof actions.goTown !== 'function') return false;
    const retMode = live?.inTower ? 'tower' : (currentMode === 'quest' ? 'quest' : (currentMode === 'dg' ? 'dg' : 'farm'));
    state.townTrip = {
      active: true,
      returnMode: retMode,
      reason: String(reason || 'Việc tại thành'),
      dedicatedDongSon: Boolean(dedicatedDongSon),
      startedAt: Date.now(),
      readyAt: 0,
      doneSteps: false,
      lastActionAt: 0
    };
    state.lastTownFullTripAt = Date.now();
    state.lastTownTripAt = Date.now();
    if (!live?.town) {
      try { actions.goTown(); } catch (_) {}
    }
    setAction(`🏙️ Về Biện Kinh (${state.townTrip.reason}) — sẽ quay lại ${retMode === 'tower' ? 'Leo Tháp' : (retMode === 'quest' ? 'Dã Tẩu' : (retMode === 'dg' ? 'Phó Bản' : 'Luyện Công'))}`);
    return true;
  }

  async function stepTownTrip(live, save, ap, now) {
    const trip = state.townTrip;
    if (!trip || !trip.active) return false;
    const actions = window.__VLM_GAME_ACTIONS__;
    if (!actions) { state.townTrip = null; return false; }

    const finishTrip = async (noteTxt) => {
      const retMode = trip.returnMode || 'farm';
      if (!trip.leavingSince) trip.leavingSince = Date.now();
      let returnedOk = false;
      if (window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.confirmReturn === 'function') {
        if (isGameTxBusy() && Date.now() - trip.leavingSince < 12000) {
          trip.leaving = true;
          setAction('Đang chờ đồng bộ xong để rời Biện Kinh...');
          return;
        }
        try {
          const cr = await window.__VLM_TOWN_RUNNER__.confirmReturn(retMode, 6);
          returnedOk = Boolean(cr && cr.returned);
        } catch (_) {}
        if (!returnedOk && Date.now() - trip.leavingSince < 40000) {
          trip.leaving = true;
          setAction('Đang chờ rời Biện Kinh để quay lại hoạt động...');
          return;
        }
        state.townTrip = null;
        state.enteredTownAt = 0;
        state.stuckInTownSince = 0;
      } else {
        state.townTrip = null;
        state.enteredTownAt = 0;
        try {
          if (typeof actions.leaveTown === 'function') actions.leaveTown();
        } catch (_) {}
        if (retMode === 'tower') {
          try { await withStealth(() => switchMode('tower')); } catch (_) {}
        } else if (retMode === 'quest') {
          try { await withStealth(() => switchMode('quest')); } catch (_) {}
        }
        returnedOk = true;
      }
      const backLabel = retMode === 'tower' ? 'Leo Tháp' : (retMode === 'quest' ? 'Dã Tẩu' : 'Luyện Công');
      log(`🏙️ Xong việc tại Biện Kinh${noteTxt ? ` (${noteTxt})` : ''} → ${returnedOk ? 'đã quay lại' : 'đang thử quay lại'} ${backLabel}`);
      setAction(`${returnedOk ? 'Quay lại' : 'Chờ rời BK →'} ${backLabel}${noteTxt ? ` (${noteTxt})` : ''}`);
    };

    if (live?.inVuotAi || live?.vaPreparing || live?.inWorldBossArena) {
      state.townTrip = null;
      return false;
    }

    const townBarEl = document.getElementById('townBar');
    const inTownNow = Boolean(live?.town || (townBarEl && isVisible(townBarEl)));

    if (!inTownNow) {
      if (now - trip.startedAt > 15000) {
        state.townTrip = null;
        return false;
      }
      if (now - trip.lastActionAt > 2500) {
        trip.lastActionAt = now;
        if (typeof actions.goTown === 'function') {
          try { actions.goTown(); } catch (_) {}
        }
      }
      setAction(`Đang về Biện Kinh (${trip.reason})...`);
      return true;
    }

    if (typeof actions.isTownOnlyActive === 'function' && actions.isTownOnlyActive() &&
        typeof actions.isTownReady === 'function' && !actions.isTownReady()) {
      if (now - trip.startedAt > 22000) {
        await finishTrip('quá thời gian xác nhận thành');
        return true;
      }
      setAction('Đang ở Biện Kinh (chờ máy chủ xác nhận thành...)');
      return true;
    }

    if (!trip.readyAt) trip.readyAt = now;
    if (!trip.doneSteps) {
      if (state.txBusy || isGameTxBusy()) {
        setAction('Đang chờ giao dịch hoàn tất tại Biện Kinh...');
        return true;
      }
      const runTownTx = async (fn, didFireFn) => {
        if (!(await waitTxIdle(4000))) return null;
        if (state.txBusy) return null;
        state.txBusy = true;
        let res = null;
        try {
          res = await fn();
        } finally {
          state.txBusy = false;
          state.txCooldownUntil = 0;
        }
        const fired = typeof didFireFn === 'function' ? Boolean(didFireFn(res)) : Boolean(res && res.ok);
        if (fired) {
          await waitTxIdle(4000);
          await sleep(250);
        }
        return res;
      };
      if (!Array.isArray(trip.notes)) trip.notes = [];
      let stepIdx = trip.dedicatedDongSon ? 3 : (trip.stepIdx || 0);
      const invLen = Array.isArray(save?.inv) ? save.inv.length : 0;
      const invMax = Number(live?.invMax) || 60;
      if (stepIdx <= 0) {
        if ((ap.autoSellTown || invLen >= Math.max(45, invMax - 3)) && typeof actions.sellTownTrash === 'function') {
          const sr = await runTownTx(() => actions.sellTownTrash().catch(() => null), (r) => r && r.ok && r.sold > 0);
          if (sr === null && isGameTxBusy()) return true;
          if (sr && sr.ok && sr.sold > 0) {
            state.lastSellAt = Date.now();
            trip.notes.push(`bán ${sr.sold} món`);
          } else {
            state.bagZeroSellAt = Date.now();
            state.bagZeroSellInv = invLen;
          }
        }
        stepIdx = 1;
        trip.stepIdx = 1;
      }
      if (stepIdx <= 1) {
        const keepGoldSetIds = (ap.autoExchangeGoldSets !== false && Array.isArray(ap.exchangeGoldSets)) ? ap.exchangeGoldSets : [];
        if (keepGoldSetIds.length > 0 && typeof actions.exchangeGoldSets === 'function') {
          const er = await runTownTx(() => actions.exchangeGoldSets(keepGoldSetIds).catch(() => null), (r) => r && r.exchanged > 0);
          if (er === null && isGameTxBusy()) return true;
          if (er && er.exchanged > 0) {
            state.lastGoldSetAt = Date.now();
            if (!Array.isArray(window.__VLM_GOLD_SET_LEDGER_QUEUE__)) window.__VLM_GOLD_SET_LEDGER_QUEUE__ = [];
            window.__VLM_GOLD_SET_LEDGER_QUEUE__.push({ exchanged: er.exchanged, kim: Number(er.kim) || 0, sets: er.sets || [] });
            trip.notes.push(`đổi ${er.exchanged} bộ HKC (+${er.kim} KNB)`);
          }
        }
        stepIdx = 2;
        trip.stepIdx = 2;
      }
      if (stepIdx <= 2) {
        const keepGoldSetIds = (ap.autoExchangeGoldSets !== false && Array.isArray(ap.exchangeGoldSets)) ? ap.exchangeGoldSets : [];
        const grps = resolveGoldGrps(ap);
        if (grps.length > 0 && typeof actions.sellSharedGoldByGroups === 'function') {
          const gr = await runTownTx(() => actions.sellSharedGoldByGroups(grps, keepGoldSetIds).catch(() => null), (r) => r && r.sold > 0);
          if (gr === null && isGameTxBusy()) return true;
          if (gr && gr.sold > 0) {
            state.lastSellGoldSetsAt = Date.now();
            trip.notes.push(`bán ${gr.sold} HKC thừa`);
          }
        }
        stepIdx = 3;
        trip.stepIdx = 3;
      }
      if (stepIdx <= 3) {
        if (!trip.dedicatedDongSon && state.buffNeedsTown) {
          state.txCooldownUntil = 0;
          await waitTxIdle(4000);
          try {
            state.lastBuffUseAt = {};
            state.lastBuffBuyAt = {};
            await checkAutoUseBuffs({ inTownBatch: true });
          } catch (_) {
          } finally {
            state.buffNeedsTown = false;
          }
          await waitTxIdle(4000);
          await sleep(250);
        }
        if (!trip.dedicatedDongSon && ap.doDailyGifts) {
          state.txCooldownUntil = 0;
          await waitTxIdle(4000);
          try { await runDailyGifts(); } catch (_) {}
          await waitTxIdle(4000);
          await sleep(250);
        }
        if (!trip.dedicatedDongSon && ap.autoRewards) {
          state.txCooldownUntil = 0;
          await waitTxIdle(4000);
          try { state.rewardsNextAt = 0; state.rewardsNeedsTown = false; await checkRewardsAuto(); } catch (_) {}
          await waitTxIdle(4000);
          await sleep(250);
        }
        const openDsFn = (actions && typeof actions.openDongSonBox === 'function')
          ? actions.openDongSonBox.bind(actions)
          : (window.__VLM_REWARDS__ && typeof window.__VLM_REWARDS__.openDongSonBox === 'function'
            ? window.__VLM_REWARDS__.openDongSonBox.bind(window.__VLM_REWARDS__) : null);
        if (ap.evDongSonEnabled && openDsFn) {
          let dsCount = 0;
          let dsLastFail = '';
          for (let dsTry = 0; dsTry < 8; dsTry++) {
            const lvDs = readLiveGameState(null);
            if (!wantDongSonOpen(lvDs, ap)) break;
            let dsRes = null;
            for (let retryDs = 0; retryDs < 6; retryDs++) {
              state.txCooldownUntil = 0;
              await waitTxIdle(4000);
              dsRes = await openDsFn(Number(lvDs.dongSonOpened) || 0).catch(() => null);
              if (dsRes && dsRes.ok) break;
              const rsn = String(dsRes?.reason || dsRes?.error || '');
              dsLastFail = rsn;
              if (rsn === 'storage_pending' || rsn === 'tx_busy' || rsn === 'equip_busy' || rsn === 'busy' || rsn === 'pending' || rsn === 'need_town') {
                await sleep(1000);
                continue;
              }
              break;
            }
            if (!dsRes || !dsRes.ok) {
              if (dsLastFail) log(`⚠️ Mở Hộp Đông Sơn #${(Number(lvDs.dongSonOpened) || 0) + 1} thất bại: ${dsLastFail}`);
              break;
            }
            dsCount++;
            await sleep(700);
          }
          if (dsCount > 0) trip.notes.push(`mở ${dsCount} Hộp Đông Sơn`);
          else if (trip.dedicatedDongSon || trip.reason.startsWith('Mở Hộp Đông Sơn')) state.lastDongSonTripAt = Date.now() + 10 * 60000;
        }
        if (!trip.dedicatedDongSon && (state.ldtNeedsTown || trip.reason === 'Mua/dùng LBDT')) {
          const actionsLdt = window.__VLM_GAME_ACTIONS__;
          const lvLdt = readLiveGameState(null);
          const ldtCapMaxT = Number(lvLdt?.ldtCap) || 100;
          const ldtMaxBuyT = Number(lvLdt?.ldtMax) || 100;
          const useQtyCfgT = Number(ap.useQtyLdt) || 0;
          const buyQtyCfgT = Number(ap.buyQtyLdt) || 0;
          const useLimT = useQtyCfgT > 0 ? Math.min(ldtCapMaxT, Math.floor(useQtyCfgT)) : ldtCapMaxT;
          const buyLimT = buyQtyCfgT > 0 ? Math.min(ldtMaxBuyT, Math.floor(buyQtyCfgT)) : ldtMaxBuyT;
          const dtTodayT = Number(lvLdt?.dtToday) || 0;
          const ldtMuaT = Number(lvLdt?.ldtMua) || 0;
          const ldtUsedT = Number(lvLdt?.ldtUsed) || 0;
          let ldtBagT = lvLdt?.ldtCount | 0;
          if (ap.autoBuyLdt && ldtMuaT < buyLimT && ldtBagT <= 0 && actionsLdt && typeof actionsLdt.buyKtcItem === 'function') {
            state.txCooldownUntil = 0;
            await waitTxIdle(4000);
            const bRes = await actionsLdt.buyKtcItem('ldt', 1).catch(() => null);
            if (bRes && bRes.ok && bRes.n > 0) {
              ldtBagT += bRes.n;
              trip.notes.push(`mua ${bRes.n} LBDT`);
              await waitTxIdle(4000);
              await sleep(250);
            } else if (bRes && bRes.reason === 'limit_or_currency') {
              state.lastLdtBuyFailAt = Date.now();
            }
          }
          if (ap.autoUseLdt !== false && dtTodayT < 140 && ldtUsedT < useLimT && ldtBagT > 0 && actionsLdt && typeof actionsLdt.useDaTauTicketIfReady === 'function') {
            state.txCooldownUntil = 0;
            await waitTxIdle(4000);
            const uRes = await actionsLdt.useDaTauTicketIfReady(useLimT).catch(() => null);
            if (uRes && uRes.used) {
              state.ldtUseFailStreak = 0;
              state.lastLdtUseFailAt = 0;
              trip.notes.push('dùng LBDT');
              await waitTxIdle(4000);
              await sleep(250);
            } else {
              state.lastLdtUseFailAt = Date.now();
            }
          }
          state.ldtNeedsTown = false;
        }
        if (!trip.dedicatedDongSon && window.__VLM_EXTRAS__ && typeof window.__VLM_EXTRAS__.runTownChores === 'function') {
          state.txCooldownUntil = 0;
          await waitTxIdle(4000);
          try { await window.__VLM_EXTRAS__.runTownChores(); } catch (_) {}
          await waitTxIdle(4000);
          await sleep(250);
        }
        trip.stepIdx = 4;
        trip.doneSteps = true;
        trip.doneNotes = trip.notes.join(', ');
        state.txCooldownUntil = Date.now() + 1500;
        return true;
      }
    }

    const hasPend = typeof actions.hasTownPending === 'function' && actions.hasTownPending();
    if (hasPend && now - trip.readyAt < 1800) {
      setAction('Đang xử lý cất ngựa / ghép đồ tại Biện Kinh...');
      return true;
    }
    if (now - trip.readyAt < 25000 && isGameTxBusy()) {
      setAction('Đang hoàn tất giao dịch tại Biện Kinh...');
      return true;
    }
    await finishTrip(trip.doneNotes || trip.reason);
    return true;
  }

  function maybeRequestTownErrand(live, reason) {
    if (!isTownOnlyBlocked()) return false;
    const actions = window.__VLM_GAME_ACTIONS__;
    if (!actions || typeof actions.goTown !== 'function') return false;
    if (isInCombatInstance(live) || live?.inVuotAi || live?.inWorldBossArena || live?.inTower) return false;
    if (live?.dead || (live?.tpCd || 0) > 0) return false;
    const now = Date.now();
    if (now - (state.lastTownTripAt || 0) < 180000) return false;
    return startTownTrip(live, (readLiveGameState(null)?.mode || 'farm'), reason);
  }

  async function runDailyGifts() {
    const liveNow = readLiveGameState(null);
    if (isGameTxBusy()) return;

    const bridge = window.__VLM_EXTRAS__;
    if (bridge && typeof bridge.getRewardInfo === 'function' && typeof bridge.claimDailyLogin === 'function') {
      if (typeof bridge.inHardCombat === 'function' && bridge.inHardCombat()) return;
      if (typeof bridge.busy === 'function' && bridge.busy()) return;
      if (isTownOnlyBlocked()) {
        const infoCheck = await bridge.getRewardInfo().catch(() => null);
        if (infoCheck && infoCheck.ok && (infoCheck.loginClaimable || infoCheck.levelClaimable > 0 || infoCheck.chestOpenable)) {
          maybeRequestTownErrand(liveNow, 'Nhận quà ngày');
        }
        state.lastDailyGiftAt = Date.now();
        return;
      }
      const doneNotes = [];
      await runWithTxLock(async () => {
        const info = await bridge.getRewardInfo().catch(() => null);
        if (!info || !info.ok) return;
        if (info.loginClaimable) {
          const r = await bridge.claimDailyLogin().catch(() => null);
          if (r && r.ok) doneNotes.push('Điểm danh');
          await sleep(1000);
        }
        if (info.levelClaimable > 0 && typeof bridge.claimLevelMilestones === 'function') {
          const r = await bridge.claimLevelMilestones().catch(() => null);
          if (r && r.ok) doneNotes.push(`Mốc cấp (${info.levelClaimable})`);
          await sleep(1000);
        }
        if (info.chestOpenable && typeof bridge.openPhucDuyenChest === 'function' && liveNow?.town) {
          let opened = 0;
          const cost = Math.max(1, Number(info.fdCost) || 100);
          const maxTry = Math.min(5, Math.floor((Number(info.fd) || 0) / cost));
          for (let i = 0; i < maxTry; i++) {
            if (isGameTxBusy() || (typeof bridge.inHardCombat === 'function' && bridge.inHardCombat())) break;
            const r = await bridge.openPhucDuyenChest().catch(() => null);
            if (!r || !r.ok) break;
            opened++;
            if (i + 1 < maxTry) await sleep(2200);
          }
          if (opened > 0) doneNotes.push(`Phúc Duyên x${opened}`);
        }
      }, 2500);
      state.lastDailyGiftAt = Date.now();
      if (doneNotes.length > 0) {
        setAction(`Đã nhận: ${doneNotes.join(' · ')}`);
      }
      return;
    }

    const giftBtn = document.getElementById('giftBtn');
    if (!giftBtn) return;

    await runWithTxLock(async () => {
      await withStealth(async () => {
        safeClick(giftBtn);
        await sleep(260);

        // 1. Điểm danh
        const loginTab = document.querySelector('#giftTabs button[data-g="login"]');
        if (loginTab) {
          safeClick(loginTab);
          await sleep(220);
          const claimBtns = Array.from(document.querySelectorAll('#modal button:not(:disabled)'));
          for (const b of claimBtns) {
            const t = (b.textContent || '').trim();
            if (/điểm danh|nhận/i.test(t) && b.id !== 'mClose') {
              await waitTxIdle(4000);
              safeClick(b);
              await sleep(250);
              await waitTxIdle(4000);
            }
          }
        }

        // 2. Mốc cấp (#gLvAll)
        const lvmsTab = document.querySelector('#giftTabs button[data-g="lvms"]');
        if (lvmsTab && !isGameTxBusy()) {
          safeClick(lvmsTab);
          await sleep(220);
          const lvAll = document.getElementById('gLvAll');
          if (lvAll && !lvAll.disabled) {
            safeClick(lvAll);
            await waitTxIdle(4000);
          }
        }

        // 3. Mở rương Phúc Duyên (chỉ mở trong thành vì không phải combatIndependent)
        const chestTab = document.querySelector('#giftTabs button[data-g="chest"]');
        if (chestTab && liveNow?.town && !isInCombatInstance(liveNow) && !isGameTxBusy()) {
          safeClick(chestTab);
          await sleep(220);
          const openBtns = document.querySelectorAll('#modal button:not(:disabled)');
          for (const b of openBtns) {
            const t = (b.textContent || '').trim();
            if (/mở|nhận/i.test(t) && b.id !== 'mClose') {
              safeClick(b);
              break;
            }
          }
          await waitTxIdle(4000);
        }
      });
    }, 3000);

    state.lastDailyGiftAt = Date.now();
    setAction('Đã kiểm tra Điểm danh / Mốc cấp / Rương');
  }

  async function runWeeklyBoss(save) {
    const actBtn = document.getElementById('actBtn');
    if (!actBtn) return false;

    let entered = false;
    await withStealth(async () => {
      safeClick(actBtn);
      await sleep(250);
      const wbTab = document.querySelector('#actTabs button[data-a="wb"]');
      if (!wbTab) return;
      safeClick(wbTab);
      await sleep(220);

      const wbClaim = document.getElementById('wbClaim');
      if (wbClaim && !wbClaim.disabled && isVisible(wbClaim)) {
        safeClick(wbClaim);
        await sleep(220);
        setAction('Nhận rương Boss tuần');
      }

      const wbGo = document.getElementById('wbGo');
      if (wbGo && !wbGo.disabled) {
        safeClick(wbGo);
        entered = true;
        await sleep(250);
        setAction('Khiêu chiến Boss tuần');
      }
    });

    state.lastWeeklyBossCheckAt = Date.now();
    return entered;
  }

  async function runDungeonCheck() {
    const actBtn = document.getElementById('actBtn');
    if (!actBtn) return false;

    let entered = false;
    await withStealth(async () => {
      safeClick(actBtn);
      await sleep(250);
      const dgTab = document.querySelector('#actTabs button[data-a="dg"]');
      if (!dgTab) return;
      safeClick(dgTab);
      await sleep(220);

      // Tìm nút vào phó bản khả dụng trong modal
      const btns = Array.from(document.querySelectorAll('#modal button:not(:disabled)'));
      const goBtn = btns.find((b) => b.id !== 'mClose' && /vào|khiêu chiến|bắt đầu/i.test(b.textContent || ''));
      if (goBtn) {
        safeClick(goBtn);
        entered = true;
        await sleep(250);
        setAction('Đang đi Phó bản (dg)');
      }
    });

    state.lastDungeonCheckAt = Date.now();
    return entered;
  }

  function resolveCombatRange() {
    const ap = state.config.autopilot;
    if (ap.towerKiteMode === 'corner') return 'CORNER';
    if (ap.towerKiteMode === 'melee') return 'MELEE';
    if (ap.towerKiteMode === 'ranged') return 'RANGED';
    if (ap.towerKiteMode === 'off') return 'OFF';

    // Tự nhận diện theo danh sách kỹ năng 90/150 trong VLM_GAME_DATA
    const data = window.VLM_GAME_DATA;
    if (data && ap.mainSkillName) {
      const wantSk = String(ap.mainSkillName || '').trim().toLowerCase();
      const found = data.ALL_ATTACK_SKILLS.find((s) => String(s.name || '').trim().toLowerCase() === wantSk);
      if (found) return found.range;
    }
    return 'RANGED';
  }

  function isGameAutoCombatOn(save) {
    const ctrlBtn = document.getElementById('ctrlBtn');
    if (ctrlBtn) {
      if (ctrlBtn.classList.contains('on')) return true;
      if (ctrlBtn.getAttribute('aria-pressed') === 'true') return true;
    }
    if (save && save.ctrl === 'auto') return true;
    return false;
  }

  function ensureAutoCombatEnabled() {
    if (!state.config.autopilot.ensureAutoCombat) return;
    if (state.antiLagRunning) return;
    const ctrlBtn = document.getElementById('ctrlBtn');
    if (!ctrlBtn) return;
    const txt = (ctrlBtn.textContent || '').trim();
    const isOff =
      ctrlBtn.getAttribute('aria-pressed') === 'false' ||
      (!ctrlBtn.classList.contains('on') && /tự điều khiển|manual|thủ công|tắt/i.test(`${txt} ${ctrlBtn.title || ''}`));
    if (isOff) {
      safeClick(ctrlBtn);
      setAction('Bật lại chiến đấu tự động');
    }
  }

  // ==================== THOÁT GÓC LAG (PHƯƠNG ÁN B: ZICZAC 2 NHỊP) ====================
  const ANTI_LAG_PATTERNS = [
    [['ArrowRight', 'ArrowDown'], ['ArrowRight', 'ArrowUp']],
    [['ArrowLeft', 'ArrowUp'], ['ArrowLeft', 'ArrowDown']],
    [['ArrowRight', 'ArrowUp'], ['ArrowLeft', 'ArrowUp']],
    [['ArrowLeft', 'ArrowDown'], ['ArrowRight', 'ArrowDown']],
    [['ArrowDown'], ['ArrowRight', 'ArrowDown']],
    [['ArrowUp'], ['ArrowLeft', 'ArrowUp']],
    [['ArrowRight'], ['ArrowRight', 'ArrowUp']],
    [['ArrowLeft'], ['ArrowLeft', 'ArrowDown']]
  ];

  function dispatchMoveKey(type, key) {
    try {
      const target = document.body || window;
      target.dispatchEvent(new KeyboardEvent(type, { key, bubbles: true, cancelable: true }));
    } catch (_) {}
  }

  async function runAntiLagZigzag() {
    const idx = state.antiLagPatternIdx % ANTI_LAG_PATTERNS.length;
    const [step1Keys, step2Keys] = ANTI_LAG_PATTERNS[idx];
    const saveBefore = readSaveState()?.save || null;
    const wasAuto = isGameAutoCombatOn(saveBefore);

    state.antiLagRunning = true;
    setAction(`Thoát góc lag (${idx + 1}/${ANTI_LAG_PATTERNS.length})`);
    try {
      step1Keys.forEach((k) => dispatchMoveKey('keydown', k));
      await sleep(720);
      step1Keys.forEach((k) => dispatchMoveKey('keyup', k));

      await sleep(60);

      step2Keys.forEach((k) => dispatchMoveKey('keydown', k));
      await sleep(620);
      step2Keys.forEach((k) => dispatchMoveKey('keyup', k));

      await sleep(90);
      if (wasAuto) {
        const ctrlBtn = document.getElementById('ctrlBtn');
        if (ctrlBtn && !ctrlBtn.classList.contains('on')) {
          safeClick(ctrlBtn);
        }
      }
    } finally {
      ['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].forEach((k) => dispatchMoveKey('keyup', k));
      state.antiLagRunning = false;
      state.antiLagPatternIdx = (idx + 1) % ANTI_LAG_PATTERNS.length;
      state.antiLagStuckSince = Date.now();
    }
  }

  function resetAntiLagTracker() {
    state.antiLagStuckSince = 0;
  }

  async function checkAntiLagCorner() {
    const ap = state.config.autopilot;
    if (!ap.antiLagCorner) {
      resetAntiLagTracker();
      return;
    }
    if (state.busy || state.antiLagRunning || !isInGame()) return;

    const save = readSaveState()?.save || null;
    const live = readLiveGameState(save);
    const inBossDom = Boolean(
      document.querySelector('.world-boss-native-hud') ||
      document.getElementById('worldBossArena') ||
      document.getElementById('vuotAiHud')
    );
    if (
      live?.inWb || live?.inDg || live?.aroundActive ||
      live?.inWorldBossArena || live?.inVuotAi || live?.inBattlefield || inBossDom ||
      (live?.inTower && ap.towerKiteMode !== 'off')
    ) {
      resetAntiLagTracker();
      return;
    }
    const townBar = document.getElementById('townBar');
    if (townBar && isVisible(townBar)) {
      resetAntiLagTracker();
      return;
    }
    if (save?.mode === 'town' || !isGameAutoCombatOn(save)) {
      resetAntiLagTracker();
      return;
    }

    const hpText = document.getElementById('hpTxt')?.textContent?.trim() || '';
    if (/^0\s*\//.test(hpText)) {
      resetAntiLagTracker();
      return;
    }

    const now = Date.now();
    if (now - state.lastHumanAt < 4000) {
      state.antiLagStuckSince = now;
      return;
    }
    if (live?.recentlyHit) {
      state.antiLagStuckSince = now;
      return;
    }

    const kills = Number(save?.totalKills ?? 0);
    const xpText = document.getElementById('xpTxt')?.textContent?.trim() || '';
    const stageText = document.getElementById('stageLbl')?.textContent?.trim() || '';

    const changed =
      state.antiLagLastKills === null ||
      kills !== state.antiLagLastKills ||
      xpText !== state.antiLagLastXp ||
      stageText !== state.antiLagLastStage;

    const killedMore = state.antiLagLastKills !== null && kills > state.antiLagLastKills;
    if (changed) {
      state.antiLagLastKills = kills;
      state.antiLagLastXp = xpText;
      state.antiLagLastStage = stageText;
      state.antiLagStuckSince = now;
      if (killedMore) {
        state.antiLagPatternIdx = 0;
      }
      return;
    }

    const delaySec = Math.min(60, Math.max(5, Number(ap.antiLagDelaySec) || 12));
    if (state.antiLagStuckSince && now - state.antiLagStuckSince >= delaySec * 1000) {
      await runAntiLagZigzag();
    }
  }

  function updatePerfMetrics(live, now) {
    if (!live || !isInGame()) return;
    const curLvl = Math.max(0, Number(live.lvl) || 0);
    const curXp = Math.max(0, Number(live.xp) || 0);
    const curXpNext = Math.max(0, Number(live.xpNext) || 0);
    const curGold = Math.max(0, Number(live.gold) || 0);
    if (!state.perfPrev) {
      state.perfPrev = { ts: now, lvl: curLvl, xp: curXp, xpNext: curXpNext, gold: curGold };
      return;
    }
    const dt = now - state.perfPrev.ts;
    if (dt < 4000) return;
    let dExp = 0;
    let dGold = 0;
    if (curLvl < state.perfPrev.lvl) {
      state.perfSamples = [];
    } else {
      if (curLvl > state.perfPrev.lvl) {
        const rem = state.perfPrev.xpNext > 0 ? Math.max(0, state.perfPrev.xpNext - state.perfPrev.xp) : 0;
        dExp = rem + curXp;
      } else {
        dExp = Math.max(0, curXp - state.perfPrev.xp);
      }
      dGold = Math.max(0, curGold - state.perfPrev.gold);
      state.perfSamples.push({ ts: now, dExp, dGold });
      state.perfSamples = state.perfSamples.filter((s) => now - s.ts <= 300_000);
      if (state.perfSamples.length >= 2) {
        const spanMs = now - state.perfSamples[0].ts;
        if (spanMs >= 15_000) {
          let sumExp = 0;
          let sumGold = 0;
          for (let i = 1; i < state.perfSamples.length; i++) {
            sumExp += state.perfSamples[i].dExp;
            sumGold += state.perfSamples[i].dGold;
          }
          state.expPerHour = Math.round((sumExp / spanMs) * 3_600_000);
          state.goldPerMin = Math.round((sumGold / spanMs) * 60_000);
        }
      }
      if (state.farmBench && state.farmBench.phase === 'measuring' && !live.inTower && !live.inDg && !live.town) {
        const b = state.farmBench;
        const curZ = Number(live.zone);
        if (curZ === b.zones[b.idx]) {
          const elap = now - b.startedAt;
          if (elap >= 20_000 && elap <= 200_000) {
            b.expGain[b.idx] += dExp;
            b.measuredMs[b.idx] += dt;
          }
        }
      }
    }
    state.perfPrev = { ts: now, lvl: curLvl, xp: curXp, xpNext: curXpNext, gold: curGold };
  }

  async function runAutoPilotTick() {
    if (document.querySelector('.world-boss-native-hud') || document.getElementById('vuotAiHud')) { return; }
    if (state.busy) return;
    if (!state.config.autopilot.enabled) return;
    if (!isInGame()) return;

    state.busy = true;
    try {
      const ap = state.config.autopilot;
      const saveWrap = readSaveState();
      const save = saveWrap?.save || {};
      const live = readLiveGameState(save);
      if (live && (live.inVuotAi || live.vaPreparing)) {
        if (state.townTrip) state.townTrip = null;
        const stLabel = live.vuotAiStage > 0 ? ('Vượt Ải ' + live.vuotAiStage + '/29') : 'Vượt Ải: chờ phòng';
        setAction(stLabel);
        return;
      }
      try {
        if (window.__VLM_VUOT_AI__ && typeof window.__VLM_VUOT_AI__.restoreIfNeeded === 'function') {
          const rr = window.__VLM_VUOT_AI__.restoreIfNeeded();
          if (rr && rr.restored) log('🔄 Đã tự khôi phục chiêu thức & aura gốc sau Vượt Ải.');
        }
      } catch {}
      const currentMode = live?.mode || save.mode || 'farm';
      const dtLimit = Number(live?.dtLimit) || 140;
      const now = Date.now();
      const overlayBusy = isUserBusyWithOverlay();
      updatePerfMetrics(live, now);

      state.inWeeklyBoss = Boolean(live?.inWb);
      ensureAutoCombatEnabled();

      // Ưu tiên cao nhất khi đang trong trận Boss tuần (75s): giữ Auto đánh liên tục, không chạy thao tác khác làm gián đoạn
      if (live?.inWb) {
        resetAntiLagTracker();
        state.wbFailCount = 0;
        const elap = Math.floor(Number(live.wbElapsed) || 0);
        const lim = Math.round(Number(live.wbLimit) || 75);
        setAction(`Đang đánh Boss tuần (${elap}/${lim}s — full DPS)`);
        return;
      }

      if (live && (live.rewardBusy || live.pendingTx || live.storageFrozen)) {
        if (!state.storageLockSince) state.storageLockSince = now;
        const lockElapsed = now - state.storageLockSince;
        const eqEl = document.getElementById('equipmentRecoveryNotice');
        const eqVisible = Boolean(eqEl && !eqEl.hidden && eqEl.offsetParent !== null);
        const sqlSt = document.getElementById('sqliteStatus');
        const sqlErr = Boolean(sqlSt && !sqlSt.hidden && /khóa|lỗi|chưa|ngắt|mất kết nối/i.test(sqlSt.textContent || ''));
        const isCanonicalGearErr = /canonical gear|allocation budget/i.test(String(live.rwLastErr || ''));
        const lockFlags = [live.rewardBusy ? 'busy' : '', live.pendingTx ? 'pending' : '', live.storageFrozen ? 'frozen' : '', live.rwSourceHb ? 'hb' : ''].filter(Boolean).join('/');
        const lockExtra = [live.pendingUrl || '', live.rwLastErr ? ('err:' + live.rwLastErr) : ''].filter(Boolean).join(' | ');
        if (isCanonicalGearErr) {
          setAction('⚠️ Lỗi trang bị trên server (canonical gear) — cần mở Xem kiểm tra đồ / báo Admin');
        } else if (eqVisible || sqlErr || lockElapsed >= 15000) {
          setAction((live.storageFrozen ? 'Chờ mở khóa lưu dữ liệu...' : 'Chờ máy chủ xác nhận giao dịch...') + (lockFlags ? ` [${lockFlags}${lockExtra ? ' ' + lockExtra : ''}]` : ''));
        }
        // Tự bấm ngay nút "Xác nhận giao dịch Phần thưởng" / "Thử xác nhận lại" nếu đang hiện
        if (!isCanonicalGearErr && now - state.lastRewardRetryClickAt >= 4000) {
          const retryBtn =
            document.getElementById('christmasRewardRetry') ||
            document.getElementById('christmasRetry') ||
            document.getElementById('localRewardRetry') ||
            Array.from(document.querySelectorAll('.christmas-warning button, #mBody button')).find((b) =>
              isVisible(b) && !b.disabled && /xác nhận giao dịch phần thưởng|thử xác nhận lại/i.test((b.textContent || '').trim())
            );
          if (retryBtn && isVisible(retryBtn) && !retryBtn.disabled) {
            if (!live.town && !live.inVuotAi && !live.inWorldBossArena && !live.inWb && !live.dead) {
              try { window.__VLM_GAME_ACTIONS__?.goTown?.(); } catch (_) {}
              state.lastRewardRetryClickAt = now;
              setAction('Về thành trước khi xác nhận giao dịch Phần thưởng...');
              return;
            }
            state.lastRewardRetryClickAt = now;
            safeClick(retryBtn);
            setAction('Tự xác nhận giao dịch Phần thưởng');
          }
        }
        // Phục hồi kẹt giao dịch ngầm (khi reload xong không có popup DOM #localRewardRetry)
        const reloadWaitMs = (live.rwSourceHb && !live.pendingTx) ? 120000 : 75000;
        if (isCanonicalGearErr) {
          return;
        }
        if (live.pendingTx && !live.rewardBusy && lockElapsed >= 12000 &&
            (state.headlessPendingRetries || 0) < 2 &&
            (now - (state.lastHeadlessPendingRetryAt || 0)) >= 15000) {
          if (window.__VLM_REWARDS__ && typeof window.__VLM_REWARDS__.retryPending === 'function' && await checkServerHealthy()) {
            if (!live.town && !live.inVuotAi && !live.inWorldBossArena && !live.inWb && !live.dead) {
              try { window.__VLM_GAME_ACTIONS__?.goTown?.(); } catch (_) {}
              state.lastHeadlessPendingRetryAt = now;
              setAction('Về thành trước khi xác nhận lại giao dịch ngầm...');
              return;
            }
            state.lastHeadlessPendingRetryAt = now;
            state.headlessPendingRetries = (state.headlessPendingRetries || 0) + 1;
            setAction(`Tự xác nhận lại giao dịch ngầm (${state.headlessPendingRetries}/2)...`);
            const rr = await window.__VLM_REWARDS__.retryPending().catch(() => null);
            if (rr && rr.cleared) {
              state.storageLockSince = 0;
              state.headlessPendingRetries = 0;
            }
          }
        } else if (!isProtectedBattleLive(live) && (live.rewardBusy || live.pendingTx || live.storageFrozen) && lockElapsed >= reloadWaitMs) {
          let rwCnt = 0;
          let rwWin = 0;
          let rwLast = 0;
          try {
            rwCnt = parseInt(sessionStorage.getItem('__vlm_rw_reload_cnt') || '0', 10) || 0;
            rwWin = parseInt(sessionStorage.getItem('__vlm_rw_reload_win_start') || '0', 10) || 0;
            rwLast = parseInt(sessionStorage.getItem('__vlm_rw_reload_at') || '0', 10) || 0;
          } catch (_) {}
          if (!rwWin || now - rwWin > 600000) {
            rwWin = now;
            rwCnt = 0;
          }
          const waitMs = rwCnt >= 3 ? 180000 : 12000;
          if ((!rwLast || now - rwLast >= waitMs) && await checkServerHealthy()) {
            clearStaleRewardPendingKeys();
            try {
              sessionStorage.setItem('__vlm_rw_reload_cnt', String(rwCnt >= 3 ? 0 : rwCnt + 1));
              sessionStorage.setItem('__vlm_rw_reload_at', String(now));
              sessionStorage.setItem('__vlm_rw_reload_win_start', String(rwWin));
            } catch (_) {}
            state.storageLockSince = 0;
            state.headlessPendingRetries = 0;
            setAction('Dọn khóa giao dịch treo (>45s) & tải lại tab...');
            try { location.reload(); } catch (_) {}
          }
        }
        return;
      }
      state.storageLockSince = 0;
      state.headlessPendingRetries = 0;

      // 00. Quét nút cảnh báo nền đỏ nhạt "Xác nhận giao dịch Phần thưởng" ngay cả khi không khóa storage
      if (now - state.lastRewardRetryClickAt >= 4000) {
        const rewardRetryBtn =
          document.getElementById('christmasRewardRetry') ||
          document.getElementById('christmasRetry') ||
          document.getElementById('localRewardRetry') ||
          Array.from(document.querySelectorAll('.christmas-warning button, #mBody button')).find((b) =>
            isVisible(b) && !b.disabled && /xác nhận giao dịch phần thưởng|thử xác nhận lại/i.test((b.textContent || '').trim())
          );
        if (rewardRetryBtn && isVisible(rewardRetryBtn) && !rewardRetryBtn.disabled) {
          if (!live?.town && !live?.inVuotAi && !live?.inWorldBossArena && !live?.inWb && !live?.dead) {
            try { window.__VLM_GAME_ACTIONS__?.goTown?.(); } catch (_) {}
            state.lastRewardRetryClickAt = now;
            setAction('Về thành trước khi xác nhận giao dịch Phần thưởng...');
            return;
          }
          state.lastRewardRetryClickAt = now;
          safeClick(rewardRetryBtn);
          setAction('Tự xác nhận giao dịch Phần thưởng');
          return;
        }
      }

      // 0-EV. Khóa tạm thời ngày 01/01/2027 chờ 8h Gieo cây (chỉ khóa 1 lần đầu trong đợt EV)
      if (isEvSeedGateActive(ap)) {
        window.__VLM_BLOCK_DATAU__ = true;
        if (live?.inTower && !live?.dead && now - (state.lastModeSwitchAt || 0) > 4000) {
          state.lastModeSwitchAt = now;
          try { window.__VLM_GAME_ACTIONS__?.exitTowerForWb?.(); } catch (_) {}
          setAction('⏳ Đợi 8h Gieo cây — đang rút khỏi Tháp về Luyện Công (giữ lượt NV EV 300 tầng)');
          return;
        }
        if (currentMode !== 'farm' && !live?.inTower && !live?.inDg && !live?.inSat && !live?.inVuotAi && !live?.inWorldBossArena && !overlayBusy) {
          if (now - (state.lastModeSwitchAt || 0) > 4000) {
            state.lastModeSwitchAt = now;
            await withStealth(() => switchMode('farm'));
          }
        }
        if (ap.doFieldGoldBoss !== false && live?.goldBoss?.active &&
            !live.town && !live.inTower && !live.inDg && !live.inSat && !live.inVuotAi && !live.inWorldBossArena && !live.dead) {
          try { window.__VLM_GAME_ACTIONS__?.focusFieldGoldBoss?.(); } catch (_) {}
          if (ap.ensureAutoCombat !== false) {
            const ctrlEl = document.getElementById('ctrlBtn');
            if (ctrlEl && !ctrlEl.classList.contains('on') && /bật|chạy|tự động/i.test(ctrlEl.textContent || '')) {
              try { safeClick(ctrlEl); } catch (_) {}
            }
          }
          resetAntiLagTracker();
          setAction(formatGoldBossHud(live.goldBoss));
          return;
        }
        setAction('⏳ Đợi 8h Gieo cây — tạm khóa hoạt động, chỉ Luyện Công (Farm)');
        return;
      }

      // 0a. Boss Hoàng Kim Thế Giới (12:00 & 22:00 GMT+7 + lịch động máy chủ + #worldBossNotice)
      state.inBoat = Boolean(live?.inBoat);
      const wbBridge = window.__VLM_WORLD_BOSS__;
      const wbLoc = wbBridge && typeof wbBridge.getLocalState === 'function'
        ? wbBridge.getLocalState()
        : { inArena: Boolean(document.querySelector('.world-boss-native-hud')), hudEnded: false, inTown: Boolean(live?.town) };
      const wbPrevKey = 'vlm_wb_prev_mode:' + String(save?.characterId || save?.name || 'default');
      const readWbPrev = () => { try { return sessionStorage.getItem(wbPrevKey) || ''; } catch (_) { return ''; } };
      const writeWbPrev = (m) => {
        try {
          if (m) sessionStorage.setItem(wbPrevKey, String(m));
          else sessionStorage.removeItem(wbPrevKey);
        } catch (_) {}
      };
      if (ap.doWorldBossHk === false) {
        if (wbLoc.inArena) {
          if ((currentMode === 'tower' || live?.mode === 'tower') && typeof wbBridge?.disarmTowerMode === 'function') {
            wbBridge.disarmTowerMode();
          }
          resetAntiLagTracker();
          setAction('Đang săn Boss Hoàng Kim Thế Giới');
          return;
        }
      } else if (wbBridge && typeof wbBridge.getStatus === 'function') {
        const vnNow = new Date(now + 7 * 3600000);
        const vnMins = vnNow.getUTCHours() * 60 + vnNow.getUTCMinutes();
        const wbNoticeEl = document.getElementById('worldBossNotice');
        const hasWbNotice = Boolean(wbNoticeEl && isVisible(wbNoticeEl) && String(wbNoticeEl.textContent || '').trim().length > 0);
        if (state.adHocWorldBoss && state.adHocWorldBoss.endsAt && now > state.adHocWorldBoss.endsAt + 120000) {
          state.adHocWorldBoss = null;
          window.__VLM_ADHOC_BOSS__ = null;
        }
        const curAdHoc = state.adHocWorldBoss;
        const inAdHocWin = Boolean(
          curAdHoc &&
          curAdHoc.startsAt > 0 &&
          now >= curAdHoc.startsAt - 3 * 60000 &&
          now <= (curAdHoc.endsAt || (curAdHoc.startsAt + 35 * 60000)) + 2 * 60000
        );
        const inWbHkWin = (vnMins >= 11 * 60 + 58 && vnMins <= 12 * 60 + 35) ||
                          (vnMins >= 21 * 60 + 58 && vnMins <= 22 * 60 + 35) ||
                          inAdHocWin;
        const inActiveBoss = Boolean(wbLoc.inArena || state.wbActiveEventId);
        const nearStart = Boolean(curAdHoc && Math.abs(now - curAdHoc.startsAt) <= 60000);

        if (inActiveBoss && !state.worldBossPrevMode) {
          const savedPrev = readWbPrev();
          if (savedPrev && ['farm', 'tower', 'quest'].includes(savedPrev)) state.worldBossPrevMode = savedPrev;
        }
        if (inActiveBoss && (currentMode === 'tower' || live?.mode === 'tower') && typeof wbBridge.disarmTowerMode === 'function') {
          wbBridge.disarmTowerMode();
        }

        let shouldPollWb = false;
        if (inActiveBoss) {
          shouldPollWb = Boolean(wbLoc.hudEnded) || now >= state.worldBossNextAt;
        } else if (inWbHkWin) {
          shouldPollWb = now >= state.worldBossNextAt;
        } else if (hasWbNotice || now >= (state.worldBossSchedNextAt || 0)) {
          shouldPollWb = true;
          state.worldBossSchedNextAt = now + (hasWbNotice ? 60000 : 300000);
        }

        if (shouldPollWb) {
          const under1m = Boolean(state.wbActiveEventId && !state.wbLastHit1m);
          state.worldBossNextAt = now + (inActiveBoss ? (under1m ? 3000 : 5000) : (nearStart ? 5000 : 15000));
          state.worldBossNoticeCheckAt = now + 20000;
          const wbSt = await wbBridge.getStatus().catch(() => null);
          if (wbSt && wbSt.ok) {
            if (wbSt.startsAt > 0) {
              const offset = Date.now() - (wbSt.serverNow || Date.now());
              const localStartsAt = wbSt.startsAt + offset;
              const localEndsAt = (wbSt.endsAt || (wbSt.startsAt + 35 * 60000)) + offset;
              const vnStart = new Date(localStartsAt + 7 * 3600000);
              const startMins = vnStart.getUTCHours() * 60 + vnStart.getUTCMinutes();
              const isScheduledSlot = [12 * 60, 20 * 60, 22 * 60].some((m) => Math.abs(startMins - m) <= 5);
              const isNearWindow = Boolean(wbSt.live) || (localStartsAt >= now - 35 * 60000 && localStartsAt <= now + 6 * 3600000);
              if (!isScheduledSlot && isNearWindow) {
                state.adHocWorldBoss = { startsAt: localStartsAt, endsAt: localEndsAt, live: Boolean(wbSt.live) };
                window.__VLM_ADHOC_BOSS__ = state.adHocWorldBoss;
              } else if (state.adHocWorldBoss && !state.adHocWorldBoss.live) {
                state.adHocWorldBoss = null;
                window.__VLM_ADHOC_BOSS__ = null;
              }
              if (!wbSt.live && localStartsAt > now) {
                state.worldBossNextAt = Math.min(state.worldBossNextAt, Math.max(now + 4000, localStartsAt - 2000));
              }
            }
            const evId = wbSt.eventId || '';
            const alreadyDone = Boolean(evId && evId === state.worldBossDoneEventId);
            if (wbSt.enabled && wbSt.live && !alreadyDone) {
              state.wbActiveEventId = evId || state.wbActiveEventId || 'active';
              state.wbLastDamage = Number(wbSt.myDamage) || 0;
              state.wbLastHit1m = Boolean(wbSt.hit1m);
              if (wbSt.participating) {
                state.wbParticipatedEventId = evId || state.wbActiveEventId || 'live';
              }
              if (!state.worldBossPrevMode && currentMode && ['farm', 'tower', 'quest'].includes(currentMode)) {
                state.worldBossPrevMode = currentMode;
                writeWbPrev(currentMode);
              }
              if ((currentMode === 'tower' || live?.mode === 'tower') && typeof wbBridge.disarmTowerMode === 'function') {
                wbBridge.disarmTowerMode();
              }
              resetAntiLagTracker();
              if ((!wbSt.participating || !wbSt.inArena) && !overlayBusy &&
                  (now - (state.lastWbJoinTryAt || 0) >= 5000) && typeof wbBridge.openAndJoin === 'function') {
                state.lastWbJoinTryAt = now;
                await withStealth(() => wbBridge.openAndJoin());
              }
              const dmgTxt = state.wbLastDamage > 0 ? ` (${Math.round(state.wbLastDamage / 1000).toLocaleString('vi-VN')}K${state.wbLastHit1m ? ' ✓1M' : ''})` : '';
              setAction('Đang săn Boss Hoàng Kim Thế Giới' + dmgTxt);
              return;
            }
            if ((!wbSt.live || wbSt.dead || wbLoc.hudEnded) &&
                (inActiveBoss || state.worldBossPrevMode || wbSt.inArena)) {
              if (evId) state.worldBossDoneEventId = evId;
              else if (state.wbActiveEventId && state.wbActiveEventId !== 'active') {
                state.worldBossDoneEventId = state.wbActiveEventId;
              }
              state.wbActiveEventId = '';
              if (typeof wbBridge.finishAndExitArena === 'function') {
                await wbBridge.finishAndExitArena();
              } else if (typeof wbBridge.closeArenaIfEnded === 'function') {
                wbBridge.closeArenaIfEnded();
              }
              if (state.wbParticipatedEventId && state.wbClaimedMailEventId !== state.wbParticipatedEventId) {
                state.wbClaimedMailEventId = state.wbParticipatedEventId;
                if (window.__VLM_EXTRAS__ && typeof window.__VLM_EXTRAS__.claimAllMail === 'function') {
                  window.__VLM_EXTRAS__.claimAllMail().catch(() => null);
                }
              }
              await sleep(250);
              if (!live.dead && !overlayBusy) {
                const afterLoc = wbBridge.getLocalState ? wbBridge.getLocalState() : { inTown: Boolean(wbSt.inTown || live.town) };
                const prevM = state.worldBossPrevMode || readWbPrev();
                state.worldBossPrevMode = null;
                writeWbPrev('');
                state.lastMapCheckAt = 0;
                if (prevM && ['farm', 'tower', 'quest'].includes(prevM)) {
                  const _tdWb = evalTowerDailyLimit(live, ap);
                  const _inTowerCdWb = Boolean(ap.towerAntiStuck !== false && state.towerStuckUntil > now);
                  const targetPrev = (prevM === 'tower' && (_tdWb.reached || _inTowerCdWb)) ? 'farm' : prevM;
                  const backBtn = document.getElementById('bBack');
                  if (targetPrev === 'farm' && afterLoc.inTown && backBtn && isVisible(backBtn)) {
                    safeClick(backBtn);
                  } else if (currentMode !== targetPrev || afterLoc.inTown) {
                    await withStealth(() => switchMode(targetPrev));
                  }
                  setAction(targetPrev !== prevM ? 'Boss HK đã hạ — đủ tháp/nghỉ tháp, về Luyện Công' : 'Boss HK đã hạ — trở lại hoạt động trước đó');
                  state.worldBossNextAt = now + 5000;
                  return;
                }
              }
            }
          }
        }

        if (inActiveBoss) {
          resetAntiLagTracker();
          const dmgTxt = state.wbLastDamage > 0 ? ` (${Math.round(state.wbLastDamage / 1000).toLocaleString('vi-VN')}K${state.wbLastHit1m ? ' ✓1M' : ''})` : '';
          setAction('Đang săn Boss Hoàng Kim Thế Giới' + dmgTxt);
          return;
        }
      }

      // 0a. Ưu tiên tuyệt đối: Trùm Hoàng Kim đang xuất hiện trên bãi luyện công (khóa mục tiêu & không rời bãi 5p)
      if (ap.doFieldGoldBoss !== false && live?.goldBoss?.active &&
          !live.town && !live.inTower && !live.inDg && !live.inSat && !live.inVuotAi && !live.inWorldBossArena && !live.dead) {
        try { window.__VLM_GAME_ACTIONS__?.focusFieldGoldBoss?.(); } catch (_) {}
        if (ap.ensureAutoCombat !== false) {
          const ctrlEl = document.getElementById('ctrlBtn');
          if (ctrlEl && !ctrlEl.classList.contains('on') && /bật|chạy|tự động/i.test(ctrlEl.textContent || '')) {
            try { safeClick(ctrlEl); } catch (_) {}
          }
        }
        resetAntiLagTracker();
        setAction(formatGoldBossHud(live.goldBoss));
        return;
      }

      // 0b. Tự mở Hộp Đông Sơn (Đông Sơn Kim Tiền) khi đã ở Biện Kinh hoặc khi không bị khóa thành
      // ap.evDongSonMaxBoxes checked in wantDongSonOpen(live, ap)
      if (ap.evDongSonEnabled && !isTownOnlyBlocked() && now - (state.dongSonNextCheckAt || 0) >= 15000 && !overlayBusy) {
        const opened = Number(live?.dongSonOpened) || 0;
        const cost = Number(live?.dongSonNextCost) || 0;
        const act = window.__VLM_GAME_ACTIONS__;
        const openDsFn = (act && typeof act.openDongSonBox === 'function')
          ? act.openDongSonBox.bind(act)
          : (window.__VLM_REWARDS__ && typeof window.__VLM_REWARDS__.openDongSonBox === 'function'
            ? window.__VLM_REWARDS__.openDongSonBox.bind(window.__VLM_REWARDS__) : null);
        if (wantDongSonOpen(live, ap) && openDsFn) {
          state.dongSonNextCheckAt = now;
          const dsRes = await runWithTxLock(() => openDsFn(opened).catch(() => null), 4000);
          if (dsRes && dsRes.ok) {
            setAction(`🪙 Mở Hộp Đông Sơn #${opened + 1} (-${cost} xu)`);
            return;
          }
        }
      }

      // Yield completely while __VLM_TOWN_RUNNER__ is executing town tasks (HKMP / mail / horse share)
      const __townRunnerBusy = Boolean(
        (window.__VLM_TOWN_RUNNER__ && window.__VLM_TOWN_RUNNER__.depth > 0) ||
        Date.now() < (Number(window.__VLM_TOWN_HOLD_UNTIL__) || 0)
      );
      if (__townRunnerBusy) {
        setAction('🏙️ Đang ở Biện Kinh xử lý thư / mảnh HKMP...');
        return;
      }

      // 0a. Chu trình về Biện Kinh bán đồ / đổi bộ HKC / nhận quà → tự quay lại hoạt động cũ (online/town-only-01.js)
      if (state.townTrip && state.townTrip.active) {
        const handledTrip = await stepTownTrip(live, save, ap, now);
        if (handledTrip) return;
      }
      if (live && live.town && !overlayBusy && !isGameTxBusy() && !live.inVuotAi && !live.vaPreparing &&
          window.__VLM_EXTRAS__ && typeof window.__VLM_EXTRAS__.runTownChores === 'function') {
        try { await window.__VLM_EXTRAS__.runTownChores(); } catch (_) {}
      }
      const actionsGold = window.__VLM_GAME_ACTIONS__;
      const keepGoldSetIds = (ap.autoExchangeGoldSets !== false && Array.isArray(ap.exchangeGoldSets))
        ? ap.exchangeGoldSets
        : [];
      if (actionsGold && typeof actionsGold.setGoldSetProtectKeys === 'function') {
        try { actionsGold.setGoldSetProtectKeys(keepGoldSetIds); } catch {}
      }
      const invLenMain = Array.isArray(save.inv) ? save.inv.length : 0;
      const invMaxMain = Number(live?.invMax) || 60;
      const invNearFull = Boolean((ap.autoSellTown && invLenMain >= 45) || (invMaxMain > 0 && invLenMain >= invMaxMain - 3));
      // Đã bỏ hoàn toàn tự bán HKC lấy Bạc để tránh bán nhầm đồ bộ
      const grpsMain = [];
      if (isTownOnlyBlocked() && !live?.town && !overlayBusy && !isGameTxBusy()) {
        const bagZeroBackoff = Boolean(state.bagZeroSellAt && now - state.bagZeroSellAt < 10 * 60000 && invLenMain <= (state.bagZeroSellInv || 0));
        const needSellCd = invNearFull && !bagZeroBackoff && (now - (state.lastTownFullTripAt || 0) >= 120000);
        if (needSellCd && canStartTownTripNow(live, ap, true)) {
          startTownTrip(live, currentMode, `Bán đồ (${invLenMain}/${invMaxMain})`);
          return;
        }
        if (wantDongSonFullTrip(live, ap) && now - (state.lastDongSonTripAt || 0) >= 5 * 60000 && canStartTownTripNow(live, ap, true)) {
          state.lastDongSonTripAt = now;
          startTownTrip(live, currentMode, 'Mở Hộp Đông Sơn (8/8)', true);
          return;
        }
        if (canStartTownTripNow(live, ap, false)) {
          if (state.buffNeedsTown && now - (state.lastTownBuffTripAt || 0) >= 10 * 60000) {
            state.lastTownBuffTripAt = now;
            startTownTrip(live, currentMode, 'Dùng/mua Buff');
            return;
          }
          if (now - (state.lastTownFullTripAt || 0) >= 30 * 60000) {
            const wantExSet = keepGoldSetIds.length > 0 && typeof actionsGold?.hasCompleteGoldSet === 'function' && actionsGold.hasCompleteGoldSet(keepGoldSetIds);
            const wantSellHkc = grpsMain.length > 0 && typeof actionsGold?.hasSellableSharedGold === 'function' && actionsGold.hasSellableSharedGold(grpsMain, keepGoldSetIds);
            const wantRwTown = Boolean(ap.autoRewards && state.rewardsNeedsTown);
            const wantDongSonBatch = wantDongSonSmartBatchTrip(live, ap, now, state.lastDongSonBatchAt);
            if (wantExSet || wantSellHkc || wantRwTown || wantDongSonBatch) {
              if (wantDongSonBatch && !wantExSet && !wantSellHkc && !wantRwTown) state.lastDongSonBatchAt = now;
              const rs = wantExSet ? 'Đổi bộ HKC' : (wantSellHkc ? 'Bán HKC thừa' : (wantDongSonBatch ? 'Mở Hộp Đông Sơn' : 'Mở thưởng'));
              startTownTrip(live, currentMode, rs);
              return;
            }
          }
          if (!state.lastTownPendTripAt) state.lastTownPendTripAt = now;
          const wantPend = typeof actionsGold?.hasTownPending === 'function' && actionsGold.hasTownPending();
          if (wantPend && now - (state.lastTownPendTripAt || 0) >= 60 * 60000) {
            state.lastTownPendTripAt = now;
            startTownTrip(live, currentMode, 'Cất ngựa / Ghép đồ');
            return;
          }
        }
      }
      // Auto-Exit Town Watchdog: tách đồng hồ stuckInTownSince khỏi isGameTxBusy() để nhịp sync 5s không reset đồng hồ về 0
      if (!__townRunnerBusy && (!state.townTrip || !state.townTrip.active) && live?.town && !overlayBusy && !live.dead &&
          !live.inWorldBossArena && !live.inVuotAi && !live.vaPreparing && (now - (state.lastHumanAt || 0) >= 6000)) {
        if (!state.stuckInTownSince) state.stuckInTownSince = now;
        if (now - state.stuckInTownSince >= 8000 && !isGameTxBusy() &&
            window.__VLM_TOWN_RUNNER__ && typeof window.__VLM_TOWN_RUNNER__.confirmReturn === 'function') {
          const _tdWd = evalTowerDailyLimit(live, ap);
          const wantRet = (ap.doQuestHelper && ((live.dtToday < (live.dtLimit || 40)) || questExtrasPending(live, now)))
            ? 'quest'
            : ((ap.afterDailyMode === 'tower' && !_tdWd.reached && !wantHuntFieldGoldBoss(live, ap) && !(ap.towerAntiStuck !== false && state.towerStuckUntil > now)) ? 'tower' : 'farm');
          const wr = await window.__VLM_TOWN_RUNNER__.confirmReturn(wantRet, 6).catch(() => null);
          if (wr && wr.returned) {
            state.stuckInTownSince = 0;
            setAction(`Tự rời Biện Kinh → ${wantRet === 'tower' ? 'Leo Tháp' : (wantRet === 'quest' ? 'Dã Tẩu' : 'Luyện Công')}`);
            return;
          }
          state.stuckInTownSince = now - 5000;
        }
      } else {
        state.stuckInTownSince = 0;
      }
      const canRunGoldSetNow = !isInCombatInstance(live) && !live?.inVuotAi && !live?.vaPreparing && !live?.inWorldBossArena && !isGameTxBusy() && !overlayBusy;
      if (canRunGoldSetNow && keepGoldSetIds.length > 0 &&
          now - (state.lastGoldSetAt || 0) >= 30000 &&
          actionsGold && typeof actionsGold.exchangeGoldSets === 'function' &&
          (typeof actionsGold.hasCompleteGoldSet !== 'function' || actionsGold.hasCompleteGoldSet(keepGoldSetIds))) {
        if (!isTownOnlyBlocked()) {
          state.lastGoldSetAt = now;
          const exRes = await runWithTxLock(() => actionsGold.exchangeGoldSets(keepGoldSetIds).catch(() => null), 5000);
          if (exRes && exRes.exchanged > 0) {
            if (!Array.isArray(window.__VLM_GOLD_SET_LEDGER_QUEUE__)) window.__VLM_GOLD_SET_LEDGER_QUEUE__ = [];
            window.__VLM_GOLD_SET_LEDGER_QUEUE__.push({ exchanged: exRes.exchanged, kim: Number(exRes.kim) || 0, sets: exRes.sets || [] });
            log(`👑 Đã đổi ${exRes.exchanged} bộ HKC (${(exRes.sets || []).join(', ')}) → +${exRes.kim} KNB qua Thư (${exRes.used}/${exRes.daily})`);
            setAction(`Đổi ${exRes.exchanged} bộ HKC (+${exRes.kim} KNB)`);
            return;
          }
        }
      }
      if (canRunGoldSetNow && grpsMain.length > 0 &&
          now - (state.lastSellGoldSetsAt || 0) >= 30000 &&
          actionsGold && typeof actionsGold.sellSharedGoldByGroups === 'function' &&
          (typeof actionsGold.hasSellableSharedGold !== 'function' || actionsGold.hasSellableSharedGold(grpsMain, keepGoldSetIds))) {
        if (!isTownOnlyBlocked()) {
          state.lastSellGoldSetsAt = now;
          const gsRes = await runWithTxLock(() => actionsGold.sellSharedGoldByGroups(grpsMain, keepGoldSetIds).catch(() => null), 4000);
          if (gsRes && gsRes.sold > 0) {
            log(`🪙 Tự bán ${gsRes.sold} món HKC thừa (+${gsRes.gold} lượng${gsRes.kept ? `, giữ ${gsRes.kept} phôi đổi Kim` : ''})`);
            setAction(`Tự bán ${gsRes.sold} món Bộ HK chung (+${gsRes.gold} lượng)`);
            return;
          }
        }
      }

      // 0. Tự bán đồ không khớp lọc nếu hành trang >= 45 món (khi đã ở Biện Kinh hoặc server chưa bật townOnly)
      const openAskBox = document.getElementById('askBox');
      if (ap.autoSellTown && openAskBox && isVisible(openAskBox) && /bán\s+\d+\s+món\s+đồ\s+thừa/i.test(openAskBox.textContent || '')) {
        const askBtns = Array.from(openAskBox.querySelectorAll('button'));
        const okBtn = askBtns.find((b) => /^bán$|^đồng ý$|^xác nhận$/i.test((b.textContent || '').trim()))
          || askBtns.find((b) => !/hủy|cancel|đóng/i.test((b.textContent || '').trim()));
        if (okBtn) {
          safeClick(okBtn);
          state.lastSellAt = Date.now();
          await sleep(300);
        }
      }
      if (ap.autoSellTown && invLenMain >= 45 && !isTownOnlyBlocked() &&
          !isInCombatInstance(live) && !isGameTxBusy() && now - state.lastSellAt > 120000) {
        if (actionsGold && typeof actionsGold.sellTownTrash === 'function') {
          const sr = await runWithTxLock(() => actionsGold.sellTownTrash().catch(() => null), 5000);
          if (sr && sr.ok) {
            state.lastSellAt = Date.now();
            if (sr.sold > 0) setAction(`Bán ${sr.sold} món đồ không khớp lọc`);
          }
        } else {
          const sellBtn = document.getElementById('bSellTown');
          if (sellBtn) {
            await runWithTxLock(async () => {
              safeClick(sellBtn);
              state.lastSellAt = Date.now();
              setAction('Bán đồ không khớp lọc');
              await sleep(350);
              const ab = document.getElementById('askBox');
              if (ab && isVisible(ab)) {
                const btns = Array.from(ab.querySelectorAll('button'));
                const okBtn = btns.find((b) => /^bán$|^đồng ý$|^xác nhận$/i.test((b.textContent || '').trim()))
                  || btns.find((b) => !/hủy|cancel|đóng/i.test((b.textContent || '').trim()));
                if (okBtn) safeClick(okBtn);
                await sleep(250);
              }
            });
          }
        }
      }

      // 1. Điểm danh / Mốc cấp / Rương Phúc Duyên (kiểm tra mỗi 30 phút)
      if (ap.doDailyGifts && !overlayBusy && !isGameTxBusy() && now - state.lastDailyGiftAt > 30 * 60 * 1000) {
        await runDailyGifts();
        return;
      }

      // 1b. Tự đổi KNB hàng ngày từ Bạc (100k lượng / KNB) — chạy ngầm trực tiếp NGAY TRONG THÁP, không thoát Tháp
      const wantKnbCap = Math.min(1000, Math.max(0, Math.floor(Number(ap.autoBuyKnbQty) || 0)));
      const vnDayKnb = new Date(now + 7 * 3600000).toISOString().slice(0, 10);
      const canRunKnbHere = !live?.inDg && !live?.inSat && !live?.inBattlefield && !live?.inVuotAi && !live?.vaPreparing && !live?.inWorldBossArena;
      if (wantKnbCap > 0 && state.knbDoneDate !== vnDayKnb && canRunKnbHere &&
          now - state.lastKnbAt > 60000 && !live?.dead && !overlayBusy && !isGameTxBusy()) {
        const actions = window.__VLM_GAME_ACTIONS__;
        if (actions && typeof actions.getKnbStatus === 'function' && typeof actions.buyKnbBatch === 'function') {
          state.lastKnbAt = now;
          const knbPre = await actions.getKnbStatus().catch(() => null);
          const preTarget = knbPre && knbPre.ok ? Math.min(wantKnbCap, knbPre.limit || 1000) : 0;
          const preRemain = preTarget - (knbPre?.used || 0);
          if (knbPre && knbPre.ok && preRemain <= 0) {
            state.knbDoneDate = vnDayKnb;
          } else if (knbPre && knbPre.ok) {
            const preAfford = Math.floor((knbPre.gold || 0) / (knbPre.price || 100000));
            const preBatch = Math.min(preRemain, preAfford);
            if (preBatch <= 0) {
              state.lastKnbAt = now + 9 * 60 * 1000;
            } else {
              const trKnb = window.__VLM_TOWN_RUNNER__;
              const runKnb = async () => runWithTxLock(async () => {
                await waitTxIdle(3500);
                const knbSt = await actions.getKnbStatus().catch(() => null);
                if (!knbSt || !knbSt.ok) return null;
                const target = Math.min(wantKnbCap, knbSt.limit || 1000);
                const remain = target - (knbSt.used || 0);
                if (remain <= 0) { state.knbDoneDate = vnDayKnb; return null; }
                const canAfford = Math.floor((knbSt.gold || 0) / (knbSt.price || 100000));
                const batch = Math.min(remain, canAfford);
                if (batch <= 0) return null;
                const res = await actions.buyKnbBatch(batch).catch(() => null);
                if (res && res.ok) {
                  if ((knbSt.used || 0) + (res.bought || batch) >= target) state.knbDoneDate = vnDayKnb;
                  return { ...res, target, baseUsed: knbSt.used || 0 };
                }
                return null;
              }, 3000);
              const br = (live?.town || !trKnb || typeof trKnb.run !== 'function')
                ? await runKnb()
                : await trKnb.run(runKnb, { requireTown: true });
              if (br && br.ok) {
                setAction(`Tự đổi +${br.bought} KNB (${br.baseUsed + br.bought}/${br.target})`);
                return;
              }
            }
          }
        }
      }

      // 2. Dã Tẩu / Hẹn giờ Dã Tẩu / Lệnh Bài Dã Tẩu / Kẹt >30p dùng LB Hoàn Thành / Sát Thủ
      const dtEnabledNow = isDaTauActiveNow(ap);
      const dtWaitingSchedule = Boolean(ap.daTauScheduleEnabled && !dtEnabledNow);
      window.__VLM_BLOCK_DATAU__ = dtWaitingSchedule;
      if (dtWaitingSchedule && currentMode === 'quest' && !live?.inSat && !live?.inDg) {
        if (now - state.lastModeSwitchAt > 4000 && !overlayBusy) {
          state.lastModeSwitchAt = now;
          await withStealth(() => switchMode('farm'));
        }
        setAction(`Chờ giờ Dã Tẩu (${ap.daTauScheduleTime || '08:00'}) · rời chế độ Nhiệm vụ`);
        return;
      }
      const dtToday = live?.dtToday != null ? live.dtToday : Number(save?.dt?.today ?? dtLimit);
      const curTaskSig = String(live?.dtTaskSig || '');
      if (!curTaskSig) {
        state.dtTaskSig = '';
        state.dtTaskSince = 0;
      } else if (curTaskSig !== state.dtTaskSig) {
        state.dtTaskSig = curTaskSig;
        state.dtTaskSince = now;
      } else if (
        ap.autoFinishStuckDt &&
        dtEnabledNow &&
        state.dtTaskSince > 0 &&
        (now - state.dtTaskSince) >= 30 * 60 * 1000 &&
        (live?.dtFinishUsed | 0) < 50 &&
        (live?.dthtCount | 0) >= 1 &&
        !isInCombatInstance(live) &&
        !isGameTxBusy() &&
        !overlayBusy &&
        (now - (state.lastDtFinishAt || 0)) >= 30000
      ) {
        const actions = window.__VLM_GAME_ACTIONS__;
        if (actions && typeof actions.useDaTauFinishToken === 'function') {
          state.lastDtFinishAt = now;
          const finRes = await runWithTxLock(async () => {
            return await actions.useDaTauFinishToken();
          }, 3000);
          if (finRes && finRes.ok) {
            state.dtTaskSig = '';
            state.dtTaskSince = 0;
            setAction('Dã Tẩu kẹt >30p: Đã dùng LB Hoàn Thành có sẵn');
            return;
          }
        }
      }
      const ldtUsedNow = Number(live?.ldtUsed) || 0;
      const ldtCapMax = Number(live?.ldtCap) || 100;
      const ldtMuaNow = Number(live?.ldtMua) || 0;
      const ldtMaxBuy = Number(live?.ldtMax) || 100;
      const ldtInBag = (live?.ldtCount | 0);
      const useQtyCfg = Number(ap.useQtyLdt) || 0;
      const buyQtyCfg = Number(ap.buyQtyLdt) || 0;
      const useLimit = useQtyCfg > 0 ? Math.min(ldtCapMax, Math.floor(useQtyCfg)) : ldtCapMax;
      const buyLimit = buyQtyCfg > 0 ? Math.min(ldtMaxBuy, Math.floor(buyQtyCfg)) : ldtMaxBuy;
      const canBuyMoreLdt = Boolean(
        ap.autoBuyLdt &&
        ldtMuaNow < buyLimit &&
        (now - (state.lastLdtBuyFailAt || 0) >= 5 * 60 * 1000)
      );
      const canUseMoreLdt = Boolean(
        ldtInBag > 0 &&
        (now - (state.lastLdtUseFailAt || 0) >= 10 * 60 * 1000)
      );
      const needMoreLdt = Boolean(
        dtEnabledNow &&
        dtToday < 140 &&
        dtToday >= dtLimit &&
        ap.autoUseLdt !== false &&
        ldtUsedNow < useLimit &&
        (canUseMoreLdt || canBuyMoreLdt)
      );
      // Thoát Leo Tháp nếu đến giờ Dã Tẩu hoặc cần mua/dùng thêm LBDT
      if (((dtEnabledNow && dtToday < dtLimit) || needMoreLdt) && live?.inTower && !live?.inDg && !live?.inWb) {
        if (now - state.lastModeSwitchAt > 4000 && !overlayBusy) {
          state.lastModeSwitchAt = now;
          await withStealth(() => switchMode('farm'));
        }
        setAction('Rời Tháp để làm Dã Tẩu / dùng LBDT');
        return;
      }
      if (dtEnabledNow && canBuyMoreLdt &&
          !isInCombatInstance(live) && !isGameTxBusy() && now - (state.lastLdtBuyAt || 0) > 3500 && !overlayBusy) {
        const actions = window.__VLM_GAME_ACTIONS__;
        if (actions && typeof actions.buyKtcItem === 'function') {
          state.lastLdtBuyAt = now;
          const buyRes = await runWithTxLock(async () => {
            return actions.buyKtcItem('ldt', 1).catch(() => null);
          }, 3000);
          if (buyRes && buyRes.ok && buyRes.n > 0) {
            setAction(`Mua Lệnh Bài Dã Tẩu (+${buyRes.n} · ${buyRes.ldtMua || (ldtMuaNow + buyRes.n)}/${buyLimit})`);
            return;
          }
          if (buyRes && buyRes.reason === 'limit_or_currency') {
            state.lastLdtBuyFailAt = now;
          } else if (isTownOnlyBlocked() && !live?.town && canStartTownTripNow(live, ap, false) && now - (state.lastLdtTownTripAt || 0) >= 5 * 60000) {
            state.ldtNeedsTown = true;
            state.lastLdtTownTripAt = now;
            startTownTrip(live, currentMode, 'Mua/dùng LBDT');
            return;
          } else {
            state.lastLdtBuyFailAt = now;
          }
        }
      }
      if (needMoreLdt && canUseMoreLdt &&
          !isInCombatInstance(live) && !isGameTxBusy() && now - (state.lastLdtUseAt || 0) > 3500 && !overlayBusy) {
        const actions = window.__VLM_GAME_ACTIONS__;
        if (actions && typeof actions.useDaTauTicketIfReady === 'function') {
          state.lastLdtUseAt = now;
          const ldtRes = await runWithTxLock(async () => {
            return actions.useDaTauTicketIfReady(useLimit).catch(() => null);
          }, 3000);
          if (ldtRes && ldtRes.used) {
            state.ldtUseFailStreak = 0;
            state.lastLdtUseFailAt = 0;
            setAction(`Dùng Lệnh Bài Dã Tẩu (giới hạn ${ldtRes.limit})`);
            return;
          }
          state.ldtUseFailStreak = (state.ldtUseFailStreak || 0) + 1;
          if (isTownOnlyBlocked() && !live?.town && canStartTownTripNow(live, ap, false) && now - (state.lastLdtTownTripAt || 0) >= 5 * 60000) {
            state.ldtNeedsTown = true;
            state.lastLdtTownTripAt = now;
            startTownTrip(live, currentMode, 'Mua/dùng LBDT');
            return;
          }
          if (state.ldtUseFailStreak >= 2) {
            state.lastLdtUseFailAt = now;
            state.ldtUseFailStreak = 0;
          }
          if (ldtRes && !ldtRes.used && now - (state.lastLdtErrLogAt || 0) >= 60000) {
            state.lastLdtErrLogAt = now;
            setAction(`⚠️ Chưa dùng được LBDT (${ldtRes.reason || 'tạm bỏ qua 10p'})`);
          }
        }
      }
      if (needMoreLdt) {
        if (!isTownOnlyBlocked()) {
          setAction(`Đang chờ mua/dùng LBDT (${dtToday}/${Math.min(140, 40 + useLimit)} · túi ${ldtInBag})`);
          return;
        }
      }
      if (dtEnabledNow && dtToday < dtLimit) {
        if (currentMode !== 'quest') {
          if (now - state.lastModeSwitchAt > 6000 && !overlayBusy) {
            state.lastModeSwitchAt = now;
            await withStealth(() => switchMode('quest'));
          }
        } else {
          setAction(`Đang chạy Dã Tẩu (${dtToday}/${dtLimit})`);
        }
        return;
      }

      // 2b. Sát Thủ (≤ 20 lệnh bài/ngày) & thuyền Phong Lăng Độ: gọi trực tiếp ngoài chế độ Nhiệm vụ để không kích hoạt Dã Tẩu sớm
      if (live?.inSat) {
        setAction('Đang đánh Sát Thủ');
        return;
      }
      if (ap.doAssassinBoat !== false && questExtrasPending(live, now)) {
        const actions = window.__VLM_GAME_ACTIONS__;
        if (live?.town && typeof actions?.leaveTown === 'function') {
          if (now - (state.lastQuestExtraActAt || 0) >= 3500 && !isGameTxBusy()) {
            state.lastQuestExtraActAt = now;
            actions.leaveTown();
            setAction('Rời thành để đi Sát Thủ / Thuyền');
          }
          return;
        }
        if (live?.inTower && !live?.inDg && !live?.inWb && !overlayBusy && !isGameTxBusy()) {
          if (now - state.lastModeSwitchAt > 5000) {
            state.lastModeSwitchAt = now;
            if (actions && typeof actions.exitTowerForWb === 'function') actions.exitTowerForWb();
            else await withStealth(() => switchMode('farm'));
          }
          setAction('Rời Tháp để đi Sát Thủ / Thuyền');
          return;
        }
        const canDirectExtra =
          !live?.town &&
          !isInCombatInstance(live) &&
          !isGameTxBusy() &&
          (now - (state.lastHumanAt || 0)) >= 4000 &&
          now - (state.lastQuestExtraActAt || 0) >= 4000;
        if (live.lb > 0 && live.lbOk && typeof actions?.startAssassin === 'function') {
          if (canDirectExtra) {
            state.lastQuestExtraActAt = now;
            const stRes = actions.startAssassin();
            if (stRes && stRes.ok) {
              setAction(`Gọi Sát Thủ (còn ${Math.max(0, live.lb - 1)} lệnh bài)`);
              return;
            }
          } else {
            setAction(`Chuẩn bị gọi Sát Thủ (lệnh bài ${live.lb})`);
            return;
          }
        }
        if (live.boatLeft > 0 && typeof actions?.startBoat === 'function') {
          if (canDirectExtra) {
            state.lastQuestExtraActAt = now;
            const bRes = actions.startBoat();
            if (bRes && bRes.ok) {
              setAction(`Lên thuyền Phong Lăng Độ (còn ${Math.max(0, live.boatLeft - 1)} chuyến)`);
              return;
            }
          } else {
            setAction(`Chuẩn bị đi thuyền Phong Lăng Độ (còn ${live.boatLeft})`);
            return;
          }
        }
        if (!dtWaitingSchedule && dtEnabledNow) {
          if (currentMode !== 'quest') {
            if (now - state.lastModeSwitchAt > 6000 && !overlayBusy) {
              state.lastModeSwitchAt = now;
              await withStealth(() => switchMode('quest'));
            }
          } else {
            setAction(`Đang chạy Sát Thủ / Thuyền (lệnh bài ${live.lb}, thuyền ${live.boatLeft})`);
          }
          return;
        }
      }

      // 3. Phó bản: dùng chế độ Phó Bản của game (tự vào lần lượt các phó bản còn lượt, hết lượt tự luyện công)
      if (live?.inDg) {
        setAction('Đang đánh Phó bản / Boss tuần');
        return;
      }
      if (ap.doDungeon && live?.dgAvailable) {
        if (currentMode !== 'dg') {
          if (now - state.lastModeSwitchAt > 6000 && !overlayBusy) {
            state.lastModeSwitchAt = now;
            await withStealth(() => switchMode('dg'));
          }
        } else {
          setAction('Đang đi Phó bản (chế độ Phó Bản)');
        }
        return;
      }

      // 4. Boss tuần: đánh đủ lượt (rời Tháp nếu cần, không nhảy sang Tháp giữa các lượt, boost FPS đủ 75s)
      const wbInfo = live?.wb;
      const wbCap = live?.wbMax || 3;
      const hasWbTriesLeft = Boolean(
        wbInfo && (live.lvl >= 20 || live.reborn > 0) && wbInfo.tries < wbCap
      );
      const hasWbClaim = Boolean(wbInfo && wbInfo.rank && !wbInfo.claimed);

      if (!ap.doWeeklyBoss || (!hasWbTriesLeft && !hasWbClaim)) {
        if (!hasWbTriesLeft && !hasWbClaim) state.wbFailCount = 0;
      } else {
        const actions = window.__VLM_GAME_ACTIONS__;
        if (!hasWbTriesLeft && hasWbClaim && !live.inDg && !live.inSat && !live.inVuotAi && !live.inWorldBossArena && !isGameTxBusy()) {
          if (actions && typeof actions.claimWeeklyBoss === 'function') {
            const clRes = actions.claimWeeklyBoss();
            if (clRes && clRes.claimed) {
              setAction(`Nhận rương Boss tuần (Hạng ${clRes.rank})`);
            }
          } else if (!overlayBusy && now - state.lastWeeklyBossCheckAt > 60000) {
            await runWeeklyBoss(save);
          }
        }
        if (hasWbTriesLeft && !live.inDg && !live.inBattlefield && !live.inSat && !live.inVuotAi && !live.inWorldBossArena && !isGameTxBusy()) {
          if (now < state.lastWeeklyBossCheckAt && state.wbFailCount >= 3) {
            // Quá 3 lần vào thất bại liên tiếp -> tạm nhả để tránh kẹt vòng lặp
          } else if (now < state.wbRetryWaitUntil) {
            setAction(`Boss tuần: chuẩn bị lượt ${wbInfo.tries + 1}/${wbCap}...`);
            return;
          } else if (live.dead || (live.town && (live.tpCd || 0) > 0)) {
            state.wbRetryWaitUntil = now + 3000;
            setAction('Boss tuần: chờ hồi phục / Thổ Địa Phù...');
            return;
          } else if (live.inTower) {
            if (actions && typeof actions.exitTowerForWb === 'function') {
              actions.exitTowerForWb();
            } else if (!overlayBusy) {
              await withStealth(() => switchMode('farm'));
            }
            state.wbRetryWaitUntil = now + 2000;
            setAction('Rời Tháp tạm để đánh đủ lượt Boss tuần');
            return;
          } else {
            resetAntiLagTracker();
            let entered = false;
            if (actions && typeof actions.challengeWeeklyBoss === 'function') {
              const chRes = actions.challengeWeeklyBoss();
              entered = Boolean(chRes && chRes.challenged);
            } else if (!overlayBusy) {
              entered = await runWeeklyBoss(save);
            }
            if (entered) {
              state.inWeeklyBoss = true;
              state.wbFailCount = 0;
              state.wbRetryWaitUntil = now + 5000;
              setAction(`Khiêu chiến Boss tuần (${wbInfo.tries + 1}/${wbCap})`);
              return;
            }
            state.wbFailCount = (state.wbFailCount || 0) + 1;
            if (state.wbFailCount < 3) {
              state.wbRetryWaitUntil = now + 5000;
              setAction(`Boss tuần: thử lại lượt ${wbInfo.tries + 1}/${wbCap}...`);
              return;
            }
            state.lastWeeklyBossCheckAt = now + 5 * 60 * 1000;
          }
        }
      }

      // 5. Sau khi xong hoạt động ngày -> Luyện công (39 map) hoặc Leo Tháp (+ chống kẹt Tháp nghỉ ngoài 10p)
      const curLvlMain = Math.max(1, Number(live?.lvl) || Number(save?.lvl) || 1);
      if (state.towerStuckUntil > 0 && (curLvlMain > state.towerStuckLvl || now >= state.towerStuckUntil || ap.towerAntiStuck === false)) {
        state.towerStuckUntil = 0;
        state.towerStuckReason = '';
        state.towerStuckDeaths = 0;
        state.towerStuckSince = 0;
        state.towerMinEnemyHpPct = 101;
        state.towerNoDmgSince = 0;
        log('🗼 Hết thời gian nghỉ kẹt Tháp → quay lại thử Leo Tháp');
      }
      const inTowerCooldown = Boolean(ap.towerAntiStuck !== false && state.towerStuckUntil > now);
      const towerCdRemMin = inTowerCooldown ? Math.max(1, Math.ceil((state.towerStuckUntil - now) / 60000)) : 0;

      // Đếm số tầng Tháp đã vượt trong ngày theo towerBest (reset 00:00 giờ VN, đồng bộ Coordinator)
      window.__VLM_TOWER_KEEP_AFTER_LIMIT__ = (ap.towerAfterLimitMode === 'keep');
      const _towerDaily = evalTowerDailyLimit(live, ap);
      const towerTodayCount = _towerDaily.todayCount;
      state.lastTowerToday = towerTodayCount;
      const towerDisplayLimit = _towerDaily.effectiveLimit;
      const reachedTowerDailyLimit = _towerDaily.reached;
      if (!reachedTowerDailyLimit && _towerDaily.td.logged) {
        _towerDaily.td.logged = false;
        try { localStorage.setItem(_towerDaily.tdKey, JSON.stringify(_towerDaily.td)); } catch {}
      }
      if (reachedTowerDailyLimit && !_towerDaily.td.logged) {
        _towerDaily.td.logged = true;
        try { localStorage.setItem(_towerDaily.tdKey, JSON.stringify(_towerDaily.td)); } catch {}
        log(`🗼 Đã đạt mốc ${towerTodayCount}/${towerDisplayLimit} tầng Tháp hôm nay → chuyển sang Luyện công!`);
      }

      const holdTowerForGoldBoss = Boolean(ap.afterDailyMode === 'tower' && wantHuntFieldGoldBoss(live, ap));
      if (ap.afterDailyMode === 'tower' && !inTowerCooldown && !reachedTowerDailyLimit && !holdTowerForGoldBoss) {
        if (ap.autoTowerEase && !overlayBusy) {
          const usedEase = await checkAutoTowerEase(live, ap, now);
          if (usedEase) return;
        }
        const townReadyToLeave = !live?.town || (Number(live?.tpCd) || 0) <= 0;
        const needEnterTower = currentMode !== 'tower' ||
          (live && !live.inTower && !live.inTransition && !live.dead && townReadyToLeave && !live.inDg && !live.inSat && !live.inWorldBossArena && !live.inVuotAi && !live.inBattlefield);
        if (needEnterTower) {
          const humanRecent = (now - (state.lastHumanAt || 0)) < 4000;
          if (now - state.lastModeSwitchAt > 6000 && !humanRecent && !isGameTxBusy()) {
            const actionsTower = window.__VLM_GAME_ACTIONS__;
            if (actionsTower && typeof actionsTower.enterTower === 'function') {
              state.lastModeSwitchAt = now;
              const etRes = actionsTower.enterTower();
              if (etRes && etRes.ok) {
                setAction('Chuyển chế độ: Leo Tháp');
              } else if (etRes && !etRes.ok) {
                setAction(`Chờ vào Tháp (${etRes.reason || 'busy'})`);
              }
            } else if (!overlayBusy) {
              state.lastModeSwitchAt = now;
              await withStealth(() => switchMode('tower'));
            }
          }
        } else {
          if (ap.towerAntiStuck !== false && live?.inTower && !overlayBusy && !live?.inWorldBossArena && !live?.inVuotAi) {
            const curFl = (Number(live.towerCurFloor) || 0) > 0 ? Number(live.towerCurFloor) : (Number(live.towerBest) || 0);
            if (!state.towerStuckSince || curFl !== state.towerStuckFloor) {
              state.towerStuckFloor = curFl;
              state.towerStuckSince = now;
              state.towerStuckDeaths = 0;
              state.towerMinEnemyHpPct = 101;
              state.towerNoDmgSince = now;
            }
            const hpPct = (typeof live.towerEnemyHpPct === 'number' && Number.isFinite(live.towerEnemyHpPct))
              ? live.towerEnemyHpPct
              : -1;
            if (live.enemyCount <= 0 || live.dead || live.inTransition) {
              state.towerNoDmgSince = now;
            } else if (hpPct >= 0 && (state.towerMinEnemyHpPct > 100 || hpPct <= state.towerMinEnemyHpPct - 2)) {
              state.towerMinEnemyHpPct = hpPct;
              state.towerNoDmgSince = now;
            }
            const isDeadTower = Boolean(live.dead);
            if (isDeadTower && !state.towerLastDead) state.towerStuckDeaths++;
            state.towerLastDead = isDeadTower;
            const maxFloorMin = curFl >= 6000 ? 35 : (curFl >= 3000 ? 25 : (curFl >= 1000 ? 15 : 8));
            const stuckByDeaths = state.towerStuckDeaths >= 3;
            const stuckByNoDmg = hpPct >= 0 && state.towerNoDmgSince > 0 && (now - state.towerNoDmgSince >= 3 * 60 * 1000);
            const bossAlmostDeadActive = hpPct >= 0 && hpPct < 20 && (now - (state.towerNoDmgSince || 0) < 90 * 1000);
            const stuckByTime = state.towerStuckSince > 0 && (now - state.towerStuckSince >= maxFloorMin * 60 * 1000) && !bossAlmostDeadActive;
            if (stuckByDeaths || stuckByNoDmg || stuckByTime) {
              const cdMin = Math.max(2, Math.min(180, Number(ap.towerStuckCooldownMin) || 10));
              state.towerStuckUntil = now + cdMin * 60 * 1000;
              state.towerStuckLvl = curLvlMain;
              state.towerStuckReason = stuckByDeaths
                ? `chết ${state.towerStuckDeaths} lần ở tầng ${curFl}`
                : (stuckByNoDmg ? `3p không giảm HP quái tầng ${curFl}` : `${maxFloorMin}p không qua tầng ${curFl}`);
              state.towerStuckDeaths = 0;
              state.towerStuckSince = 0;
              state.towerMinEnemyHpPct = 101;
              state.towerNoDmgSince = 0;
              log(`🛡️ Kẹt Tháp (${state.towerStuckReason}) → rút ra ngoài ${cdMin}p (Sát Thủ / Luyện công)`);
              const actions = window.__VLM_GAME_ACTIONS__;
              if (actions && typeof actions.exitTowerForWb === 'function') {
                actions.exitTowerForWb();
              } else {
                await withStealth(() => switchMode('farm'));
              }
              setAction(`Rút khỏi Tháp (${state.towerStuckReason}) · nghỉ ${cdMin}p`);
              return;
            }
          }
          const rangeType = resolveCombatRange();
          setAction(
            rangeType === 'OFF'
              ? 'Đang Leo Tháp (Tắt né)'
              : rangeType === 'CORNER'
                ? 'Đang Leo Tháp (Ôm góc)'
                : `Đang Leo Tháp (Né vòng: ${rangeType})`
          );
        }
      } else {
        if (ap.afterDailyMode === 'tower' && (inTowerCooldown || reachedTowerDailyLimit || holdTowerForGoldBoss)) {
          if (live?.inTower) {
            const actions = window.__VLM_GAME_ACTIONS__;
            if (actions && typeof actions.exitTowerForWb === 'function') actions.exitTowerForWb();
            else if (now - state.lastModeSwitchAt > 5000 && !overlayBusy) {
              state.lastModeSwitchAt = now;
              await withStealth(() => switchMode('farm'));
            }
            setAction(holdTowerForGoldBoss
              ? `Rút khỏi Tháp · săn Trùm HK (${live?.goldBoss?.kills | 0}/${(live?.goldBoss?.perDay | 0) || 5})...`
              : (reachedTowerDailyLimit
                ? `✓ Đủ ${towerTodayCount}/${towerDisplayLimit}t Tháp · đang chuyển Luyện công...`
                : `Đang rút khỏi Tháp (tạm nghỉ ${towerCdRemMin}p)...`));
            return;
          }
          if (!reachedTowerDailyLimit && !holdTowerForGoldBoss && ap.doAssassinBoat !== false && live?.lb > 0 && live?.lbOk && satUnderLimit(live, ap) && !live?.dead) {
            if (currentMode !== 'quest' && now - state.lastModeSwitchAt > 6000 && !overlayBusy) {
              state.lastModeSwitchAt = now;
              await withStealth(() => switchMode('quest'));
            }
            setAction(`Nghỉ kẹt Tháp (${towerCdRemMin}p) · xả Sát Thủ (LB:${live.lb})`);
            return;
          }
        }
        const gbTag = holdTowerForGoldBoss
          ? ` · Săn Trùm HK (${live?.goldBoss?.kills | 0}/${(live?.goldBoss?.perDay | 0) || 5}${live?.goldBoss?.nextSpawnSec > 0 ? ', còn ' + Math.ceil(live.goldBoss.nextSpawnSec / 60) + 'p' : ''})`
          : '';
        const cdSuffix = (reachedTowerDailyLimit
          ? ` · Đủ ${towerTodayCount}/${towerDisplayLimit}t Tháp`
          : ((ap.afterDailyMode === 'tower' && inTowerCooldown) ? ` · Nghỉ Tháp ${towerCdRemMin}p` : '')) + gbTag;
        if (currentMode !== 'farm') {
          if (now - state.lastModeSwitchAt > 6000 && !overlayBusy) {
            state.lastModeSwitchAt = now;
            await withStealth(() => switchMode('farm'));
          }
        }
        if (live?.aroundActive) {
          setAction('Đang đánh quanh điểm');
          return;
        }
        const townBarEl = document.getElementById('townBar');
        const inTownNow = Boolean(live?.town || (townBarEl && isVisible(townBarEl)));
        if (!inTownNow) {
          state.enteredTownAt = 0;
        }
        if (inTownNow) {
          if (!state.enteredTownAt) state.enteredTownAt = now;
          if (live?.dead || (live?.tpCd || 0) > 0) {
            setAction('Đang ở thành (chờ hồi phục / Thổ Địa Phù...)');
            return;
          }
          const actionsTown = window.__VLM_GAME_ACTIONS__;
          if (actionsTown && typeof actionsTown.isTownOnlyActive === 'function' && actionsTown.isTownOnlyActive()) {
            const stayedMs = now - state.enteredTownAt;
            if (typeof actionsTown.isTownReady === 'function' && !actionsTown.isTownReady() && stayedMs < 12000) {
              setAction('Đang ở Biện Kinh (chờ máy chủ xác nhận thành...)');
              return;
            }
            if (typeof actionsTown.isTownReady === 'function' && actionsTown.isTownReady() && stayedMs < 15000) {
              const hasPend = typeof actionsTown.hasTownPending === 'function' && actionsTown.hasTownPending();
              const wantRew = Boolean(ap.autoRewards && !state.rewardsBusy && now >= (state.rewardsNextAt || 0));
              if (hasPend || wantRew) {
                setAction('Đang ở Biện Kinh xử lý việc tại thành...');
                return;
              }
            }
          }
          if (now - (state.lastLeaveTownAt || 0) > 5000 && !isGameTxBusy() && !overlayBusy) {
            state.lastLeaveTownAt = now;
            const actions = window.__VLM_GAME_ACTIONS__;
            let left = false;
            try {
              if (actions && typeof actions.leaveTown === 'function') {
                const ltRes = actions.leaveTown();
                if (ltRes && ltRes.ok && ltRes.left) left = true;
              }
            } catch (_) {}
            if (!left) {
              const backBtn = document.getElementById('bBack');
              if (backBtn && isVisible(backBtn) && !backBtn.disabled) {
                safeClick(backBtn);
                left = true;
              }
            }
            setAction(left ? 'Rời thành trở lại bãi luyện công...' : 'Đang ở thành (chờ trở lại bãi...)');
            return;
          }
          setAction('Đang rời thành trở lại bãi luyện công...');
          return;
        }
        const isSmartMap = Boolean(ap.farmSmartMap) || ap.farmMap === '__SMART__';
        const forceGbMapFix = Boolean(ap.doFieldGoldBoss !== false && live?.goldBoss?.wait === 'map');
        const isAutoLevel = !isSmartMap && (Boolean(ap.farmAutoByLevel) || ap.farmMap === '__AUTO__' || forceGbMapFix);
        const curLvl = Math.max(1, Number(live?.lvl) || Number(save?.lvl) || 1);
        const baseZone = Math.min(19, Math.floor(curLvl / 10));
        const isDeadNow = Boolean(live?.dead);

        if (ap.farmBenchmark && !wantHuntFieldGoldBoss(live, ap) && (isSmartMap || isAutoLevel)) {
          const smartCand = isSmartMap ? computeSmartFarmZone(curLvl) : baseZone;
          const zA = baseZone;
          const zB = (isSmartMap && smartCand !== baseZone) ? smartCand : Math.max(0, baseZone - 1);
          if (zA !== zB) {
            if (!state.farmBench || state.farmBench.lvl !== curLvl ||
                (state.farmBench.phase === 'done' && now >= state.farmBench.expiresAt)) {
              state.farmBench = {
                lvl: curLvl,
                zones: [zA, zB],
                idx: 0,
                phase: 'measuring',
                startedAt: now,
                expGain: [0, 0],
                measuredMs: [0, 0],
                dead: [false, false],
                winnerZone: zA,
                winnerExpH: 0,
                expiresAt: 0
              };
            }
            const b = state.farmBench;
            if (b.phase === 'measuring') {
              const curBenchZ = b.zones[b.idx];
              const elap = now - b.startedAt;
              if (isDeadNow && !state.smartMapLastDead && Number(live?.zone) === curBenchZ) {
                b.dead[b.idx] = true;
              }
              state.smartMapLastDead = isDeadNow;
              if (b.dead[b.idx] || elap >= 200_000) {
                if (b.idx === 0) {
                  b.idx = 1;
                  b.startedAt = now;
                  state.lastMapCheckAt = 0;
                } else {
                  const r0 = b.dead[0] ? -1 : (b.measuredMs[0] > 0 ? Math.round((b.expGain[0] / b.measuredMs[0]) * 3_600_000) : 0);
                  const r1 = b.dead[1] ? -1 : (b.measuredMs[1] > 0 ? Math.round((b.expGain[1] / b.measuredMs[1]) * 3_600_000) : 0);
                  const pick1 = !b.dead[1] && (b.dead[0] || r1 >= r0 * 1.10);
                  b.winnerZone = pick1 ? b.zones[1] : b.zones[0];
                  b.winnerExpH = pick1 ? r1 : r0;
                  b.phase = 'done';
                  b.expiresAt = now + 2 * 3600 * 1000;
                  log(`📊 Chốt bãi tối ưu Map ${b.winnerZone} (Map ${b.zones[0]}: ${r0}/h vs Map ${b.zones[1]}: ${r1}/h)`);
                }
              } else if (Number(live?.zone) !== curBenchZ && now - state.lastMapCheckAt > 6000) {
                state.lastMapCheckAt = now;
                const actions = window.__VLM_GAME_ACTIONS__;
                if (actions && typeof actions.selectZone === 'function') {
                  const szRes = actions.selectZone(curBenchZ, 0, false);
                  if (szRes && szRes.ok === false) {
                    b.dead[b.idx] = true;
                  }
                } else if (!overlayBusy) {
                  await withStealth(() => selectFarmMap(curBenchZ, 0)).catch(() => {});
                }
              }
              const remSec = Math.max(0, Math.round((200_000 - Math.min(200_000, now - b.startedAt)) / 1000));
              setAction(`Đo bãi ${b.idx + 1}/2 (Map ${b.zones[b.idx]} · còn ${remSec}s)${cdSuffix}`, true);
              return;
            }
            if (b.phase === 'done') {
              if (isDeadNow && !state.smartMapLastDead && Number(live?.zone) === b.winnerZone) {
                state.smartMapDeaths = (state.smartMapDeaths || []).filter((ts) => now - ts < 180_000);
                state.smartMapDeaths.push(now);
                if (state.smartMapDeaths.length >= 2) {
                  state.smartMapDeaths = [];
                  state.farmBench = null;
                  b.winnerZone = baseZone;
                }
              }
              state.smartMapLastDead = isDeadNow;
              if (Number(live?.zone) !== b.winnerZone && now - state.lastMapCheckAt > 6000) {
                state.lastMapCheckAt = now;
                const actions = window.__VLM_GAME_ACTIONS__;
                if (actions && typeof actions.selectZone === 'function') {
                  actions.selectZone(b.winnerZone, 0, false);
                }
              }
              setAction(`Đang Luyện công (Bãi tối ưu Map ${b.winnerZone} · Lv.${curLvl})${cdSuffix}`);
              return;
            }
          }
        }

        if (isSmartMap) {
          const curZone = Number(live?.zone);
          if (isDeadNow && !state.smartMapLastDead && Number.isFinite(curZone) && curZone > baseZone) {
            state.smartMapDeaths = (state.smartMapDeaths || []).filter((ts) => now - ts < 180_000);
            state.smartMapDeaths.push(now);
            if (state.smartMapDeaths.length >= 2) {
              state.smartMapFallbackUntil = now + 600_000;
              state.smartMapFallbackLvl = curLvl;
              state.smartMapDeaths = [];
            }
          }
          state.smartMapLastDead = isDeadNow;
          if (state.smartMapFallbackUntil > 0 && curLvl > state.smartMapFallbackLvl) {
            state.smartMapFallbackUntil = 0;
            state.smartMapFallbackLvl = 0;
          }
          const smartZone = computeSmartFarmZone(curLvl);
          const inFallback = now < (state.smartMapFallbackUntil || 0) && curLvl <= (state.smartMapFallbackLvl || 0);
          const wantZone = inFallback ? baseZone : smartZone;
          const alreadyOnSmartMap =
            live &&
            live.zone !== null &&
            !live.town &&
            !live.inDg &&
            !live.inTower &&
            live.zone === wantZone &&
            (Number(live.alt) || 0) === 0;
          if (!alreadyOnSmartMap && now - state.lastMapCheckAt > 6000) {
            state.lastMapCheckAt = now;
            const actions = window.__VLM_GAME_ACTIONS__;
            let switched = false;
            try {
              if (actions && typeof actions.selectZone === 'function') {
                const res = actions.selectZone(wantZone, 0, false);
                if (res && res.ok) switched = true;
              }
            } catch (_) {}
            if (!switched && !overlayBusy) {
              try {
                await withStealth(() => selectFarmMap(wantZone, 0));
                switched = true;
              } catch (_) {}
            }
            if (!switched && wantZone > baseZone) {
              state.smartMapFallbackUntil = now + 600_000;
              state.smartMapFallbackLvl = curLvl;
            }
          }
          const mapSuffix = live?.mapName ? ': ' + live.mapName : '';
          setAction(
            (inFallback
              ? `Đang Luyện công (Map thông minh · Lv.${curLvl} · tạm lùi an toàn${mapSuffix})`
              : `Đang Luyện công (Map thông minh · Lv.${curLvl}${mapSuffix})`) + cdSuffix
          );
          return;
        }
        state.smartMapLastDead = isDeadNow;
        if (isAutoLevel) {
          const actions = window.__VLM_GAME_ACTIONS__;
          if (live && live.autoMap === false && now - state.lastMapCheckAt > 6000) {
            state.lastMapCheckAt = now;
            if (actions && typeof actions.setAutoMap === 'function') {
              actions.setAutoMap(true);
            } else {
              const autoChk = document.getElementById('u20za') || document.getElementById('tMap') || document.getElementById('cAutoMap');
              if (autoChk && !autoChk.checked) safeClick(autoChk);
            }
          }
          setAction(`Đang Luyện công (Tự đổi theo cấp · Lv.${curLvl}${live?.mapName ? ': ' + live.mapName : ''})${cdSuffix}`);
          return;
        }
        const wantZone = Number(ap.farmZone) || 0;
        const wantAlt = Number(ap.farmAlt) || 0;
        const mapLabel = `Map ${wantZone}:${wantAlt}`;
        const alreadyOnMap =
          live &&
          live.zone !== null &&
          !live.town &&
          !live.inDg &&
          !live.inTower &&
          live.zone === wantZone &&
          (Number(live.alt) || 0) === wantAlt;
        if (alreadyOnMap) {
          state.lastMapCheckAt = now;
          setAction(`Đang Luyện công (${mapLabel})${cdSuffix}`);
        } else if (now - state.lastMapCheckAt > 60 * 1000) {
          state.lastMapCheckAt = now;
          const actions = window.__VLM_GAME_ACTIONS__;
          let switched = false;
          if (actions && typeof actions.selectZone === 'function') {
            const res = actions.selectZone(wantZone, wantAlt, false);
            if (res && res.ok) {
              switched = true;
              setAction(`Đang Luyện công (${mapLabel})${cdSuffix}`);
            }
          }
          if (!switched && !overlayBusy) {
            await withStealth(() => selectFarmMap(wantZone, wantAlt));
          }
        } else {
          setAction(`Đang Luyện công (${mapLabel})${cdSuffix}`);
        }
      }
    } catch (err) {
      state.lastError = String(err);
    } finally {
      state.busy = false;
    }
  }

  // ==================== TỰ DÙNG & TỰ MUA KTC TIÊN THẢO LỘ / ĐẶC BIỆT / QUẾ HOA TỬU ====================
  async function checkAutoUseBuffs(opts = {}) {
    const inTownBatch = Boolean(opts && opts.inTownBatch);
    const ap = state.config.autopilot;
    const anyActive = ap.autoUseTtsp || ap.autoUseTt || ap.autoUseQht || ap.autoBuyTtsp || ap.autoBuyTt || ap.autoBuyQht;
    if (!anyActive || state.buffBusy) return;
    if (state.inWeeklyBoss || readLiveGameState(null)?.inWb) return;
    const __vaBuff = readLiveGameState(null);
    if (__vaBuff?.inVuotAi || __vaBuff?.vaPreparing) return;
    if (!isInGame()) return;
    const bridge = window.__VLM_GAME_BUFFS__;
    if (!bridge || typeof bridge.getState !== 'function' || typeof bridge.useBuffBottle !== 'function') return;

    const st = bridge.getState();
    if (!st) return;

    const now = Date.now();
    const specs = [
      {
        enabled: ap.autoUseTtsp || ap.autoBuyTtsp,
        autoBuy: Boolean(ap.autoBuyTtsp),
        buyQty: Math.min(100, Math.max(1, Math.floor(Number(ap.buyQtyTtsp) || 1))),
        itemKey: 'ttsp',
        rem: st.tt2Rem,
        count: st.ttspCount,
        label: 'Tiên Thảo Lộ Đặc Biệt'
      },
      {
        enabled: ap.autoUseTt || ap.autoBuyTt,
        autoBuy: Boolean(ap.autoBuyTt),
        buyQty: Math.min(100, Math.max(1, Math.floor(Number(ap.buyQtyTt) || 1))),
        itemKey: 'tt',
        rem: st.ttRem,
        count: st.ttCount,
        label: 'Tiên Thảo Lộ'
      },
      {
        enabled: ap.autoUseQht || ap.autoBuyQht,
        autoBuy: Boolean(ap.autoBuyQht),
        buyQty: Math.min(100, Math.max(1, Math.floor(Number(ap.buyQtyQht) || 1))),
        itemKey: 'qht',
        rem: st.luckRem,
        count: st.qhtCount,
        label: 'Quế Hoa Tửu'
      }
    ];

    state.buffBusy = true;
    try {
      for (const s of specs) {
        if (!s.enabled || s.rem > 0) continue;

        // Ưu tiên 1: Dùng bình sẵn có trong Hành trang trước
        if (s.count > 0) {
          if (now - (state.lastBuffUseAt[s.itemKey] || 0) < 6000) continue;
          state.lastBuffUseAt[s.itemKey] = now;
          const res = bridge.useBuffBottle(s.itemKey);
          if (res && res.reason === 'need_town') {
            state.buffNeedsTown = true;
            return;
          }
          if (res && res.ok) {
            state.buffNeedsTown = false;
            setAction(`Tự dùng 1 ${s.label}`);
            if (inTownBatch) {
              await waitTxIdle(4000);
              await sleep(200);
              continue;
            }
          }
          if (inTownBatch) continue;
          return;
        }

        // Ưu tiên 2: Hành trang hết (0 bình) -> mới tự mua trong Kỳ Trân Các
        if (s.autoBuy && typeof bridge.buyAndUseFromKtc === 'function') {
          if (isGameTxBusy() || state.txBusy || Date.now() < state.txCooldownUntil) return;
          if (now - (state.lastBuffBuyAt[s.itemKey] || 0) < 15000) continue;
          state.lastBuffBuyAt[s.itemKey] = now;
          const buyRes = await runWithTxLock(() => bridge.buyAndUseFromKtc(s.itemKey, s.buyQty), 3000);
          if (buyRes && buyRes.reason === 'need_town') {
            state.buffNeedsTown = true;
            return;
          }
          if (buyRes && buyRes.ok) {
            state.buffNeedsTown = false;
            if (state.lastBuffBuyFailAt) state.lastBuffBuyFailAt[s.itemKey] = 0;
            setAction(`KTC: mua & dùng ${buyRes.bought} ${s.label}`);
            if (inTownBatch) {
              state.txCooldownUntil = 0;
              await waitTxIdle(4000);
              await sleep(250);
              try {
                const stAfter = bridge.getState();
                const mapCnt = { tt: stAfter?.ttCount, ttsp: stAfter?.ttspCount, qht: stAfter?.qhtCount };
                const mapRem = { tt: stAfter?.ttRem, ttsp: stAfter?.tt2Rem, qht: stAfter?.luckRem };
                if ((Number(mapCnt[s.itemKey]) || 0) > 0 && (Number(mapRem[s.itemKey]) || 0) <= 0) {
                  bridge.useBuffBottle(s.itemKey);
                  await waitTxIdle(4000);
                  await sleep(200);
                }
              } catch (_) {}
              continue;
            }
            return;
          }
          if (buyRes && ['limit_or_currency', 'not_enough_currency', 'not_in_ktc', 'cannot_buy', 'restricted'].includes(buyRes.reason)) {
            state.lastBuffBuyFailAt = state.lastBuffBuyFailAt || {};
            state.lastBuffBuyFailAt[s.itemKey] = now;
          }
        }
      }
    } finally {
      state.buffBusy = false;
    }
  }

  // ==================== HOẠT ĐỘNG EV: GIÁNG SINH GIANG HỒ (API + LẬP LỊCH GIỜ SERVER) ====================
  function computeNextChristmasDelayMs(s, ap, slot) {
    const now = Number(s.serverNow) || Date.now();
    const candidates = [];

    if (Number.isSafeInteger(s.nextDayAt) && s.nextDayAt > now) {
      candidates.push(s.nextDayAt + 10000);
    }
    if (ap.evChristmasEscort && s.run && s.run.slot === slot && Number.isSafeInteger(s.run.ready_at)) {
      candidates.push(s.run.ready_at + 3000);
    }
    if (ap.evChristmasBoss && s.boss) {
      const round = s.boss.round;
      if (round && round.phase === 'upcoming' && Number.isSafeInteger(round.startsAt)) {
        candidates.push(round.startsAt + 3000);
      }
      if (round && round.phase === 'active' && !s.boss.escortedToday && s.run && s.run.slot === slot && Number.isSafeInteger(s.run.ready_at)) {
        candidates.push(s.run.ready_at + 3000);
      }
      for (const entry of s.boss.entries || []) {
        if (!entry || entry.claimed || entry.slot !== slot || entry.phase === 'escaped') continue;
        if (entry.readyAt > now) {
          candidates.push(entry.readyAt + 5000);
        } else if (entry.defeatedAt === null && round && round.id === entry.id && round.phase === 'active') {
          candidates.push(now + 60000);
        }
      }
    }

    const future = candidates.filter((t) => Number.isFinite(t) && t > now);
    const baseDelay = future.length ? Math.min(...future) - now : 15 * 60 * 1000;
    const clamped = Math.min(30 * 60 * 1000, Math.max(15000, baseDelay));
    const jitter = (Number(state.config.tabIndex) || 0) * 900 + Math.floor(Math.random() * 2500);
    return clamped + jitter;
  }

  const EV_GH_CUTOVER_MS = 1798736400000; // 2027-01-01T00:00:00+07:00
  const EV_GH_OPEN_MS = 1798765200000;    // 2027-01-01T08:00:00+07:00
  const EV_GH_GATE_END_MS = 1798822800000; // 2027-01-02T00:00:00+07:00

  function getEvNowMs() {
    return Date.now() + (Number(state.ghServerOffsetMs) || 0);
  }

  function isGoldenHarvestActive() {
    return true;
  }

  function getGhGateStorageKey() {
    const cid = String((typeof window !== 'undefined' && window.localGameAuth?.user?.id) || state.config?.username || 'default');
    return 'vlm_gh_gate_done_20270101:' + cid;
  }

  function readGhGateDone() {
    if (state.ghGateDoneLocal || state.ghHasTree) return true;
    try { return localStorage.getItem(getGhGateStorageKey()) === '1'; } catch (_) { return false; }
  }

  function markGhGateDone() {
    state.ghGateDoneLocal = true;
    try { localStorage.setItem(getGhGateStorageKey(), '1'); } catch (_) {}
  }

  function isEvSeedGateActive() {
    return false;
  }

  function syncGhWindowStatus() {
    try {
      window.__VLM_GH_STATUS__ = {
        evGhActive: isGoldenHarvestActive(),
        evGateLocked: isEvSeedGateActive(state.config.autopilot),
        ghGateUnlocked: readGhGateDone(),
        ghSummary: state.ghSummary || null
      };
    } catch (_) {}
  }

  async function checkChristmasEvent() {
    return;
  }
  // ==================== EV HÁI QUẢ HOÀNG KIM (TỪ 01/01/2027) ====================
  function computeGhRipe(s, nowMs) {
    if (!s || !s.tree || !s.rules) return { cycles: 0, next: 0 };
    const endsAt = Number(s.endsAt) || 0;
    const until = endsAt > 0 ? Math.min(nowMs, endsAt) : nowMs;
    const next = Number(s.tree.nextHarvestAt) || 0;
    const cycle = Math.max(1, Number(s.rules.cycleMs) || (6 * 3600000));
    const maxCycles = Math.max(1, Number(s.rules.maxPendingCycles) || 4);
    const due = until < next ? 0 : 1 + Math.floor((until - next) / cycle);
    return { cycles: Math.min(due, maxCycles), next: next + due * cycle, maxCycles };
  }

  async function checkGoldenHarvestEvent() {
    if (!isGoldenHarvestActive()) return;
    if (state.inWeeklyBoss || readLiveGameState(null)?.inWb) return;
    const __vaEv = readLiveGameState(null);
    if (__vaEv?.inVuotAi || __vaEv?.vaPreparing) return;
    if (state.ghBusy || state.txBusy || Date.now() < state.txCooldownUntil || isGameTxBusy() || state.exitingGame || !isInGame()) return;

    const nowWall = Date.now();
    if (nowWall < state.ghNextCheckAt) return;

    const bridge = window.__VLM_GOLDEN_HARVEST__;
    if (!bridge || typeof bridge.fetchState !== 'function') return;
    const ctx = bridge.getContext();
    if (!ctx.ok || ctx.panelOpen) {
      state.ghNextCheckAt = nowWall + 15000;
      return;
    }

    const ap = state.config.autopilot;
    state.ghBusy = true;
    state.txBusy = true;
    try {
      const res = await bridge.fetchState();
      if (!res || !res.ok || !res.state) {
        state.ghNextCheckAt = Date.now() + 60000;
        return;
      }
      let s = res.state;
      if (Number.isSafeInteger(s.serverNow)) {
        state.ghServerOffsetMs = s.serverNow - Date.now();
      }
      const evNow = getEvNowMs();
      const phase = (!s || !['scheduled', 'active', 'harvest'].includes(s.phase))
        ? (s?.phase || 'draft')
        : (evNow < s.startedAt ? 'scheduled' : evNow < s.endsAt ? 'active' : evNow < s.harvestUntil ? 'harvest' : 'closed');

      if (s.tree) {
        state.ghHasTree = true;
        markGhGateDone();
      }

      const ripeInfo = computeGhRipe(s, evNow);
      const specials = Array.isArray(s.rules?.specials) ? s.rules.specials : [];
      const usedToday = (s.special && Array.isArray(s.special.usedToday) && evNow < (Number(s.nextDayAt) || 0))
        ? s.special.usedToday
        : [];
      const choicesShards = Array.isArray(s.choices?.shards) ? s.choices.shards.map((x) => String(x?.name || '')).filter(Boolean) : [];
      state.ghSummary = {
        seasonId: String(s.seasonId || ''),
        phase,
        hasTree: Boolean(s.tree),
        treeLevel: s.tree ? Number(s.tree.level) || 1 : 0,
        cycles: ripeInfo.cycles,
        maxCycles: ripeInfo.maxCycles || Number(s.rules?.maxPendingCycles) || 4,
        nextHarvestAt: s.tree ? Number(s.tree.nextHarvestAt) || 0 : 0,
        tasksClaimed: Number(s.tasksClaimed) || 0,
        tasksPerDay: Number(s.rules?.tasksPerDay) || 0,
        spent: Number(s.special?.spent) || 0,
        usedToday,
        specials: specials.map((t) => ({ kim: Number(t.kim) || 0, shard: Number(t.shard) || 0, sure: Number(t.sure) || 0, redPicture: Number(t.redPicture) || 0 })),
        choicesShards,
        nextDayAt: Number(s.nextDayAt) || 0,
        updatedAt: Date.now()
      };

      const gateWaitingPost8h = false;
      state.ghNextCheckAt = Date.now() + 60000;

      if (ap.evGhAutoPlant && !s.tree && phase === 'active' && !s.needsApproval) {
        const plantRes = await bridge.runAction('plant', {}, s.seasonId);
        if (plantRes && plantRes.ok) {
          state.ghHasTree = true;
          setAction('🌱 EV Hái Quả: Đã tự gieo cây Hoàng Kim');
          state.ghNextCheckAt = Date.now() + 5000;
          return;
        }
      }

      if (!s.tree || !['active', 'harvest'].includes(phase)) return;

      const knbNow = Math.max(0, Number(res.knb) || 0);
      const tickedTiers = Array.isArray(ap.evGhKnbTiers)
        ? [...new Set(ap.evGhKnbTiers.map((x) => Number(x) || 0).filter((x) => x > 0))].sort((a, b) => b - a)
        : [];
      const rawShardChoice = String(ap.evGhKnbShard || '').trim();
      const shardChoice = rawShardChoice || (choicesShards.length > 0 ? choicesShards[0] : '');
      const validShard = Boolean(shardChoice && (choicesShards.length === 0 || choicesShards.includes(shardChoice)));
      const unusedTickedTiers = tickedTiers.filter((kim) => !usedToday.includes(kim) && specials.some((t) => Number(t.kim) === kim));
      const waitingForTopKnbTier = Boolean(
        ap.evGhHarvestEnabled &&
        ap.evGhHarvestMode === 'knb' &&
        phase === 'active' &&
        unusedTickedTiers.length > 0 &&
        unusedTickedTiers[0] >= 10000 &&
        validShard &&
        knbNow >= unusedTickedTiers[0] &&
        ripeInfo.cycles < (ripeInfo.maxCycles || 4)
      );

      // 1. Tự hái quả (Thường Free hoặc Thu hoạch đặc biệt KNB)
      if (ap.evGhHarvestEnabled && ripeInfo.cycles > 0) {
        if (ap.evGhHarvestMode === 'knb') {
          let pickedSpecial = false;
          if (unusedTickedTiers.length > 0 && validShard) {
            const topUnusedKim = unusedTickedTiers[0];
            for (const kim of unusedTickedTiers) {
              if (knbNow < kim) continue;
              if (kim === topUnusedKim && kim >= 10000 && phase === 'active' && ripeInfo.cycles < (ripeInfo.maxCycles || 4)) continue;
              if (isGameTxBusy()) break;
              const trGh = window.__VLM_TOWN_RUNNER__;
              const runSpecial = async () => {
                await waitTxIdle(3500);
                return bridge.runSynced('special', { kim, shard: shardChoice }, s.seasonId);
              };
              const spRes = (__vaEv?.town || !trGh || typeof trGh.run !== 'function')
                ? await runSpecial()
                : await trGh.run(runSpecial, { requireTown: true });
              if (spRes && spRes.ok) {
                if (spRes.state) s = spRes.state;
                log(`🌳 Thu hoạch đặc biệt ${kim.toLocaleString('vi-VN')} KNB (mảnh: ${shardChoice})`);
                setAction(`EV Hái Quả: Thu hoạch ${kim.toLocaleString('vi-VN')} KNB`);
                state.ghNextCheckAt = Date.now() + 4000;
                pickedSpecial = true;
                return;
              }
            }
          }
          const isFull = ripeInfo.cycles >= (ripeInfo.maxCycles || 4);
          const allUsed = tickedTiers.length > 0 && unusedTickedTiers.length === 0;
          if (!pickedSpecial && ap.evGhKnbFallbackFree !== false && (allUsed || (isFull && (!validShard || knbNow < (unusedTickedTiers[unusedTickedTiers.length - 1] || Infinity))))) {
            const hr = await bridge.runAction('harvest', {}, s.seasonId);
            if (hr && hr.ok) {
              log(`🌳 Tự chuyển Hái thường (${ripeInfo.cycles} đợt quả)`);
              setAction(`EV Hái Quả: Hái thường ${ripeInfo.cycles} đợt`);
              state.ghNextCheckAt = Date.now() + 4000;
              return;
            }
          }
        } else {
          const needWait = Boolean(ap.evGhFreeWaitFull && phase === 'active' && ripeInfo.cycles < (ripeInfo.maxCycles || 4));
          if (!needWait) {
            const hr = await bridge.runAction('harvest', {}, s.seasonId);
            if (hr && hr.ok) {
              log(`🌳 Tự Hái thường ${ripeInfo.cycles}/${ripeInfo.maxCycles || 4} đợt quả`);
              setAction(`EV Hái Quả: Hái thường ${ripeInfo.cycles} đợt`);
              state.ghNextCheckAt = Date.now() + 4000;
              return;
            }
          }
        }
      }

      // 2. Tự nhận Nhiệm vụ ngày (Giang Hồ Lệnh)
      if (ap.evGhAutoTasks && phase === 'active' && !isGameTxBusy() &&
          (Number(s.tasksClaimed) || 0) < (Number(s.rules?.tasksPerDay) || 0) &&
          (nowWall - (state.ghLastTaskScanAt || 0) >= 5 * 60 * 1000)) {
        state.ghLastTaskScanAt = nowWall;
        const tasks = Array.isArray(s.tasks) ? s.tasks : [];
        const isNewDay = evNow >= (Number(s.nextDayAt) || 0);
        const pendingTasks = tasks.filter((t) => {
          if (!t || (!isNewDay && t.claimed)) return false;
          const tk = String(t.key || '');
          return Boolean(tk && (nowWall - (state.ghTaskCooldown[tk] || 0) >= 5 * 60 * 1000));
        });
        if (pendingTasks.length > 0) {
          const trGhTask = window.__VLM_TOWN_RUNNER__;
          const runTasksInTown = async () => {
            for (const t of pendingTasks) {
              if (isGameTxBusy()) await waitTxIdle(3500);
              if (isGameTxBusy()) break;
              const tk = String(t.key || '');
              state.ghTaskCooldown[tk] = Date.now();
              const tr = await bridge.runSynced('task', { task: tk }, s.seasonId);
              if (tr && tr.ok) {
                const r = tr.result || {};
                log(`📜 EV Hái Quả: Nhận NV "${t.name || tk}" (+${r.stones || 0} Linh Thạch, +${r.points || 0} điểm TOP)`);
                setAction(`EV Hái Quả: Nhận NV ${t.name || tk}`);
                if (tr.state) s = tr.state;
                await waitTxIdle(3500);
              }
            }
          };
          if (__vaEv?.town || !trGhTask || typeof trGhTask.run !== 'function') {
            await runTasksInTown();
          } else {
            await trGhTask.run(runTasksInTown, { requireTown: true });
          }
        }
      }

      // 3. Tự nâng cấp cây (mặc định KHÔNG dùng Tử Tinh / Huyết Long thay Hoàng Kim)
      if (ap.evGhAutoUpgrade && phase === 'active' && s.rules?.levels && s.tree.level < s.rules.levels.length) {
        const curLvlObj = s.rules.levels[s.tree.level - 1];
        const cost = curLvlObj && curLvlObj.cost;
        const fr = s.tree.fruits || {};
        if (cost && (Number(s.tree.stones) || 0) >= (Number(cost.stones) || 0) && (Number(fr.jade) || 0) >= (Number(cost.jade) || 0)) {
          const needGolden = Number(cost.golden) || 0;
          const haveGolden = Number(fr.golden) || 0;
          const rareSum = (Number(fr.purple) || 0) + (Number(fr.dragon) || 0);
          const enoughGolden = ap.evGhUpgradeUseRare ? (haveGolden + rareSum >= needGolden) : (haveGolden >= needGolden);
          if (enoughGolden) {
            const curRipe = computeGhRipe(s, getEvNowMs());
            if (curRipe.cycles > 0) {
              if (waitingForTopKnbTier) return;
              const hr = await bridge.runAction('harvest', {}, s.seasonId);
              if (!hr || !hr.ok) return;
            }
            const ur = await bridge.runAction('upgrade', { fromLevel: s.tree.level }, s.seasonId);
            if (ur && ur.ok) {
              const nl = ur.result?.level || (s.tree.level + 1);
              log(`🌱 EV Hái Quả: Nâng cấp cây lên cấp ${nl}`);
              setAction(`EV Hái Quả: Cây lên cấp ${nl}`);
              state.ghNextCheckAt = Date.now() + 4000;
            }
          }
        }
      }
    } finally {
      state.ghBusy = false;
      state.txBusy = false;
      state.txCooldownUntil = Date.now() + 2500;
    }
  }

  async function checkVaRunsPeriodic() {
    if (state.exitingGame || !isInGame()) return;
    const nowWall = Date.now();
    if (nowWall < (state.vaRunsNextAt || 0)) return;
    state.vaRunsNextAt = nowWall + 90000;
    try {
      const snap = window.__VLM_VUOT_AI__ && typeof window.__VLM_VUOT_AI__.getSnapshot === 'function'
        ? await window.__VLM_VUOT_AI__.getSnapshot()
        : null;
      if (snap && snap.serverState && snap.serverState.runs) {
        const r = snap.serverState.runs;
        window.__VLM_VA_RUNS__ = {
          free: Math.max(0, Number(r.free) || 0),
          freeLimit: Math.max(0, Number(r.freeLimit ?? 2) || 2),
          paid: Math.max(0, Number(r.paid) || 0),
          paidLimit: Math.max(0, Number(r.paidLimit ?? 2) || 2),
          paidKim: Math.max(0, Number(r.paidKim ?? 100) || 100),
          vnDate: vnDay()
        };
      }
    } catch (_) {}
  }

  // ==================== TÀNG KIM CỐC (BÃI LUYỆN CÔNG VÉ KIM) ====================
  async function checkTangKimCoc() {
    const ap = state.config.autopilot;
    if (!ap || !ap.tkcEnabled || isManualPaused() || state.exitingGame || !isInGame()) return;
    const nowWall = Date.now();
    if (nowWall < (state.tkcNextCheckAt || 0)) return;
    if (state.txBusy || nowWall < state.txCooldownUntil || isGameTxBusy()) return;
    const lv = readLiveGameState(null);
    if (!lv || lv.dead || lv.inTower || lv.inDg || lv.inSat || lv.inBattlefield || lv.inVuotAi || lv.vaPreparing || lv.inWorldBossArena || state.inWeeklyBoss) return;
    if (ap.doFieldGoldBoss !== false && lv.goldBoss?.active) return;

    const tkc = window.__VLM_TANG_KIM_COC__;
    if (!tkc || typeof tkc.getStatus !== 'function') return;
    state.tkcNextCheckAt = nowWall + 60000;
    try {
      let res = await tkc.getStatus();
      if (!res || !res.ok || !res.status) return;
      let s = res.status;
      const rules = s.rules || {};
      const minLvl = Math.max(1, Number(rules.minLevel) || 90);
      const dayMs = Math.max(1, Number(rules.dayMs) || 1);
      const ticketPrice = Math.max(1, Number(rules.kim) || 100);
      const ticketsPerDay = Math.max(1, Number(rules.ticketsPerDay) || 1);
      state.tkcSummary = {
        enabled: Boolean(s.enabled),
        inside: Boolean(s.inside),
        timeMs: Number(s.timeMs) || 0,
        usedMs: Number(s.usedMs) || 0,
        dayMs,
        bought: Number(s.bought) || 0,
        ticketsPerDay,
        weekMs: Number(s.weekMs) || 0,
        weekTargetMs: Number(rules.weekMs) || 0,
        weekPaid: Boolean(s.weekPaid),
        kim: ticketPrice,
        minLevel: minLvl
      };
      if (!s.enabled || (Number(res.lvl) || 1) < minLvl) return;

      const maxBuyToday = Math.min(ticketsPerDay, Math.max(1, Math.min(10, Number(ap.tkcMaxTicketsPerDay) || 1)));
      const minKnbKeep = Math.max(0, Number(ap.tkcMinKnbKeep) ?? 500);
      if (ap.tkcAutoBuy && (Number(s.timeMs) || 0) <= 0 &&
          (Number(s.bought) || 0) < maxBuyToday &&
          (Number(s.usedMs) || 0) < dayMs &&
          !(ap.tkcStopAfterWeekGoal && s.weekPaid) &&
          ((Number(res.knb) || 0) - ticketPrice) >= minKnbKeep &&
          typeof tkc.buy === 'function') {
        const trTkc = window.__VLM_TOWN_RUNNER__;
        const buyFn = async () => runWithTxLock(async () => {
          await waitTxIdle(3500);
          return tkc.buy().catch(() => null);
        }, 6000);
        const buyRes = (lv.town || !trTkc || typeof trTkc.run !== 'function')
          ? await buyFn()
          : await trTkc.run(buyFn, { requireTown: true });
        if (buyRes && buyRes.ok) {
          log(`💰 Tự mua 1 vé Tàng Kim Cốc (-${ticketPrice} KNB)`);
          const refreshed = await tkc.getStatus().catch(() => null);
          if (refreshed && refreshed.ok && refreshed.status) s = refreshed.status;
        } else {
          return;
        }
      }

      if (ap.tkcAutoEnter !== false && !s.inside && (Number(s.timeMs) || 0) > 0 &&
          (Number(s.usedMs) || 0) < dayMs && (lv.mode === 'farm' || !lv.mode) && !lv.town &&
          typeof tkc.enter === 'function') {
        const entRes = await runWithTxLock(() => tkc.enter().catch(() => null), 6000);
        if (entRes && entRes.ok) {
          log('💰 Đã tự vào hang Tàng Kim Cốc');
          setAction('💰 Vào Tàng Kim Cốc');
        }
      }
    } catch (_) {}
  }

  // ==================== TỰ MỞ HỒNG BAO / ĐẠI HỒNG BAO & NHẬN THÀNH TỰU (API PHẦN THƯỞNG) ====================
  async function checkRewardsAuto() {
    const ap = state.config.autopilot;
    if (!ap.autoRewards || state.rewardsBusy || state.exitingGame || !isInGame()) return;
    if (state.inWeeklyBoss || readLiveGameState(null)?.inWb) return;
    const __vaRw = readLiveGameState(null);
    if (__vaRw?.inVuotAi || __vaRw?.vaPreparing) return;
    const nowWall = Date.now();
    if (nowWall < state.rewardsNextAt) return;
    if (state.txBusy || nowWall < state.txCooldownUntil || isGameTxBusy()) return;
    const bridge = window.__VLM_EXTRAS__;
    if (!bridge || typeof bridge.getRewardInfo !== 'function') return;
    const hardBusy = typeof bridge.inHardCombat === 'function' ? bridge.inHardCombat() : bridge.inCombatInstance();
    if (hardBusy) {
      state.rewardsNextAt = nowWall + 30000;
      return;
    }
    if (bridge.busy() || nowWall - state.lastHumanAt < 4000) {
      state.rewardsNextAt = nowWall + 15000;
      return;
    }
    if (!__vaRw?.town || isTownOnlyBlocked()) {
      const infoPeek = await bridge.getRewardInfo().catch(() => null);
      const hasClaimable = Boolean(infoPeek && infoPeek.ok && (
        (ap.doDailyGifts && (infoPeek.loginClaimable || infoPeek.levelClaimable > 0 || infoPeek.chestOpenable)) ||
        infoPeek.dhbOpenable || infoPeek.hbOpenable || infoPeek.achReady > 0
      ));
      state.rewardsNeedsTown = hasClaimable;
      if (hasClaimable) {
        maybeRequestTownErrand(readLiveGameState(null), 'Phần thưởng');
      }
      state.rewardsNextAt = nowWall + (hasClaimable ? 60000 : 10 * 60 * 1000);
      return;
    }
    state.rewardsBusy = true;
    state.txBusy = true;
    try {
      const info = await bridge.getRewardInfo();
      if (!info || !info.ok) {
        state.rewardsNextAt = Date.now() + 5 * 60 * 1000;
        return;
      }
      if (ap.doDailyGifts && info.loginClaimable && typeof bridge.claimDailyLogin === 'function') {
        const r = await bridge.claimDailyLogin();
        if (r && r.ok) {
          setAction('Điểm danh ngày');
          state.rewardsNextAt = Date.now() + 4000;
          return;
        }
      }
      if (ap.doDailyGifts && info.levelClaimable > 0 && typeof bridge.claimLevelMilestones === 'function') {
        const r = await bridge.claimLevelMilestones();
        if (r && r.ok) {
          setAction(`Nhận Mốc cấp (${info.levelClaimable})`);
          state.rewardsNextAt = Date.now() + 4000;
          return;
        }
      }
      if (info.dhbOpenable) {
        const r = await bridge.openWallet('dhb');
        if (r && r.ok) {
          setAction('Mở Đại Hồng Bao');
          state.rewardsNextAt = Date.now() + 4000;
          return;
        }
      }
      if (info.hbOpenable) {
        const r = await bridge.openWallet('hb');
        if (r && r.ok) {
          setAction('Mở Hồng Bao');
          state.rewardsNextAt = Date.now() + 4000;
          return;
        }
      }
      if (info.achReady > 0) {
        const r = await bridge.claimAchievements();
        if (r && r.ok) {
          setAction(`Nhận Thành tựu (${info.achReady})`);
          state.rewardsNextAt = Date.now() + 4000;
          return;
        }
      }
      if (ap.doDailyGifts && info.chestOpenable && typeof bridge.openPhucDuyenChest === 'function') {
        const r = await bridge.openPhucDuyenChest();
        if (r && r.ok) {
          setAction('Mở Rương Phúc Duyên');
          state.rewardsNextAt = Date.now() + 4000;
          return;
        }
      }
      state.rewardsNextAt = Date.now() + 15 * 60 * 1000;
    } finally {
      state.rewardsBusy = false;
      state.txBusy = false;
      state.txCooldownUntil = Date.now() + 2500;
    }
  }

  async function checkAutoClaimMail() {
    const ap = state.config.autopilot;
    if (ap.autoClaimMail === false || state.mailClaimBusy || state.txBusy || state.exitingGame || !isInGame()) return;
    if (state.inWeeklyBoss || readLiveGameState(null)?.inWb) return;
    const __vaMail = readLiveGameState(null);
    if (__vaMail?.inVuotAi || __vaMail?.vaPreparing) return;
    if (window.localGameStorage && window.localGameStorage.frozen) return;
    const nowWall = Date.now();
    if (nowWall < state.mailClaimNextAt) return;
    const bridge = window.__VLM_EXTRAS__;
    const mailHardBusy = bridge && (typeof bridge.inHardCombat === 'function' ? bridge.inHardCombat() : (typeof bridge.inCombatInstance === 'function' && bridge.inCombatInstance()));
    if (mailHardBusy) {
      state.mailClaimNextAt = nowWall + 45000;
      return;
    }
    if ((bridge && typeof bridge.busy === 'function' && bridge.busy()) || nowWall - state.lastHumanAt < 4000) {
      state.mailClaimNextAt = nowWall + 20000;
      return;
    }
    state.mailClaimBusy = true;
    state.txBusy = true;
    try {
      const slot = Number(localStorage.getItem('jxidle_slot') || 0) || 0;
      const boxRes = await fetch('/api/mail?slot=' + encodeURIComponent(slot), {
        credentials: 'same-origin',
        cache: 'no-store'
      });
      if (!boxRes.ok) {
        state.mailClaimNextAt = Date.now() + (360 + Math.floor(Math.random() * 180)) * 1000;
        return;
      }
      const box = await boxRes.json().catch(() => ({}));
      const inbox = box.inbox || box;
      const msgs = Array.isArray(inbox.messages) ? inbox.messages : (Array.isArray(box.messages) ? box.messages : []);
      const unclaimed = msgs.filter((m) => m && !m.claimed && !m.claimedAt && m.status !== 'claimed');
      if (unclaimed.length === 0) {
        state.mailClaimNextAt = Date.now() + (240 + Math.floor(Math.random() * 300)) * 1000;
        return;
      }
      let claimed = 0;
      let lastClaimErr = '';
      const maxBatch = Math.min(6, unclaimed.length);
      for (let i = 0; i < maxBatch; i++) {
        if (state.exitingGame || (window.localGameStorage && window.localGameStorage.frozen)) break;
        if (i > 0) await new Promise((r) => setTimeout(r, 1200 + Math.floor(Math.random() * 2300)));
        try {
          if (bridge && typeof bridge.claimMail === 'function') {
            const cr = await bridge.claimMail(unclaimed[i].id);
            if (cr && cr.ok) claimed++;
            else lastClaimErr = String((cr && (cr.error || cr.reason)) || 'claim_failed');
          } else {
            const reqId = (window.crypto && typeof window.crypto.randomUUID === 'function') ? window.crypto.randomUUID() : ('m-' + Date.now() + '-' + i);
            const cr = await fetch('/api/mail/' + encodeURIComponent(unclaimed[i].id) + '/claim', {
              method: 'POST',
              credentials: 'same-origin',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ slot, requestId: reqId, includeStorage: true })
            });
            if (cr.ok) claimed++;
            else lastClaimErr = 'HTTP ' + cr.status;
          }
        } catch (err) {
          lastClaimErr = String((err && err.message) || err);
        }
      }
      if (claimed === 0 && lastClaimErr && (!state.lastMailErrLogAt || Date.now() - state.lastMailErrLogAt > 120000)) {
        state.lastMailErrLogAt = Date.now();
        log(`⚠️ Tự nhận thư lỗi: ${lastClaimErr}`);
      }
      if (claimed > 0) {
        setAction(`Nhận ${claimed} thư`);
        try {
          if (typeof window.__pcEmitHost === 'function') {
            window.__pcEmitHost('mailClaimed', { claimed });
          } else {
            log(`📬 Tự động nhận ${claimed} thư`);
          }
        } catch (_) {}
      }
      const hasMore = unclaimed.length > maxBatch;
      state.mailClaimNextAt = Date.now() + (hasMore
        ? (120 + Math.floor(Math.random() * 120)) * 1000
        : (240 + Math.floor(Math.random() * 300)) * 1000);
    } catch (_) {
      state.mailClaimNextAt = Date.now() + (300 + Math.floor(Math.random() * 180)) * 1000;
    } finally {
      state.mailClaimBusy = false;
      state.txBusy = false;
      state.txCooldownUntil = Date.now() + 2500;
    }
  }

  // ==================== MAIN LOOP ====================
  setInterval(async () => {
    if (state.exitingGame || state.loopRunning) return;
    state.loopRunning = true;
    try {
      // 0. Xử lý màn hình phiên kết thúc / sai lệch trang bị / khóa giao dịch trước mọi bước khác
      if (handleSessionAndRecoveryNotices()) {
        state.inGameCleanSince = 0;
        state.emptyMapSince = 0;
        return;
      }
      if (await handleRewardBlocker()) {
        state.inGameCleanSince = 0;
        state.emptyMapSince = 0;
        return;
      }

      // 1. Xử lý các màn hình trước khi vào game
      if (handleLoadingScreen() || handleTabLock() || handleAccountGate() || handleCharSelect()) {
        state.inGameCleanSince = 0;
        state.emptyMapSince = 0;
        return;
      }

      // 1b. Phát hiện toàn map không có quái liên tục >= 10s -> tải lại tab
      if (await checkEmptyMapReload(readLiveGameState(null))) {
        return;
      }

      // Vào game ổn định liên tục >= 2 phút -> reset bộ đếm chống lặp khóa giao dịch
      if (isInGame()) {
        if (!state.inGameCleanSince) state.inGameCleanSince = Date.now();
        else if (Date.now() - state.inGameCleanSince >= 120000) {
          try {
            if (sessionStorage.getItem('__vlm_rw_reload_cnt') !== '0') {
              sessionStorage.setItem('__vlm_rw_reload_cnt', '0');
            }
          } catch (_) {}
        }
      } else {
        state.inGameCleanSince = 0;
      }

      state.inWeeklyBoss = Boolean(readLiveGameState(null)?.inWb);

      // 2. Trong game: tự đóng modal/menu khi rảnh (không tự bật full màn hình)
      checkIdleAutoClose();
      if (state.config.ultraLight && isInGame() && !state.busy && !document.body.classList.contains('compact')) {
        syncFullscreenMode(true, true);
      }

      // 3. Chống kẹt góc lag (chạy độc lập nếu bật trong Tuỳ Chọn)
      checkAntiLagCorner();

      // 4. Chạy tuần tự các tác vụ có tương tác server (tránh bắn song song trong cùng 1 nhịp 2s)
      await checkAutoUseBuffs().catch(() => {});
      await checkGoldenHarvestEvent().catch(() => {});
      await checkTangKimCoc().catch(() => {});
      syncGhWindowStatus();
      await checkVaRunsPeriodic().catch(() => {});
      await checkRewardsAuto().catch(() => {});
      await checkAutoClaimMail().catch(() => {});
      await runAutoPilotTick();
    } finally {
      state.loopRunning = false;
    }
  }, 2000);

  // ==================== BRIDGE API ====================
  window.__VLM_PC_BRIDGE__ = {
    updateConfig(nextCfg) {
      if (!nextCfg) return;
      const prevUltra = Boolean(state.config.ultraLight);
      const prevAp = state.config.autopilot || {};
      const nextAp = nextCfg.autopilot || {};
      if (!prevAp.autoRewards && nextAp.autoRewards) state.rewardsNextAt = 0;
      if (!prevAp.evDongSonEnabled && nextAp.evDongSonEnabled) {
        state.dongSonNextCheckAt = 0;
        state.lastDongSonTripAt = 0;
      }
      if (!prevAp.tkcEnabled && nextAp.tkcEnabled) state.tkcNextCheckAt = 0;
      if (prevAp.autoClaimMail === false && nextAp.autoClaimMail !== false) state.mailClaimNextAt = 0;
      state.config = {
        ...state.config,
        ...nextCfg,
        autopilot: {
          ...state.config.autopilot,
          ...nextAp
        }
      };
      const prevDprCap = window.__VLM_DPR_CAP__;
      const effectiveMode = state.config.ultraLight ? 'ultra-light' : (state.config.viewMode || 'normal');
      ensureBaseLayoutFix();
      applyViewMode(effectiveMode);
      syncFullscreenMode(Boolean(state.config.ultraLight), prevUltra);
      window.__VLM_SKIP_DRAW__ = Boolean(window.__PC_FORCE_SKIP_DRAW__ || state.config.ultraLight || state.config.isHiddenTab);
      window.__VLM_DPR_CAP__ = Number(state.config.dprCap) || 1;
      if (prevDprCap !== window.__VLM_DPR_CAP__) {
        try { window.dispatchEvent(new Event('resize')); } catch (_) {}
      }
      window.__VLM_TARGET_PRIO__ = state.config.autopilot.targetPriority || 'near';
      window.__VLM_TOWER_KITE__ = state.config.autopilot.towerKiteMode || 'auto';
      window.__VLM_COMBAT_RANGE__ = resolveCombatRange();
      if (state.config.autopilot.enabled ||
          prevAp.farmAutoByLevel !== nextAp.farmAutoByLevel ||
          prevAp.farmSmartMap !== nextAp.farmSmartMap ||
          prevAp.farmBenchmark !== nextAp.farmBenchmark ||
          prevAp.farmZone !== nextAp.farmZone ||
          prevAp.farmAlt !== nextAp.farmAlt ||
          prevAp.towerAntiStuck !== nextAp.towerAntiStuck) {
        // Reset mốc map để áp dụng map mới ngay khi người dùng đổi cấu hình
        state.lastMapCheckAt = 0;
        state.autoLevelFallback = null;
        state.smartMapDeaths = [];
        state.smartMapFallbackUntil = 0;
        state.smartMapFallbackLvl = 0;
        if (prevAp.farmBenchmark !== nextAp.farmBenchmark ||
            prevAp.farmSmartMap !== nextAp.farmSmartMap ||
            prevAp.farmAutoByLevel !== nextAp.farmAutoByLevel ||
            prevAp.farmZone !== nextAp.farmZone) {
          state.farmBench = null;
        }
        if (prevAp.towerAntiStuck !== nextAp.towerAntiStuck) {
          state.towerStuckUntil = 0;
          state.towerStuckDeaths = 0;
          state.towerStuckSince = 0;
        }
      }
    },
    getStatus() {
      return readTelemetry();
    },
    gracefulExitGame() {
      return gracefulExitGame();
    },
    triggerQuickAction(actionName) {
      if (actionName === 'sell') safeClick(document.getElementById('bSellTown'));
      else if (actionName === 'back') safeClick(document.getElementById('bBack'));
      else if (actionName === 'ride') safeClick(document.getElementById('rideBtn'));
      else if (actionName === 'ctrl') safeClick(document.getElementById('ctrlBtn'));
      else if (actionName === 'compact') safeClick(document.getElementById('compactBtn'));
      else if (actionName === 'closeModal') closeAllOverlays();
      else if (actionName === 'unstuck') {
        closeAllOverlays();
        state.lastMapCheckAt = 0;
        state.lastModeSwitchAt = 0;
        state.lastLeaveTownAt = 0;
        try {
          const live = readLiveGameState(null);
          const actions = window.__VLM_GAME_ACTIONS__;
          if (live && live.town && !live.dead && !(live.tpCd > 0)) {
            if (actions && typeof actions.leaveTown === 'function') actions.leaveTown();
            else safeClick(document.getElementById('bBack'));
          }
          ensureAutoCombatEnabled();
        } catch (_) {}
      }
    }
  };
})();


  function isDaTauActiveNow(ap) {
    if (ap && ap.daTauScheduleEnabled) {
      const m = /^([01]\d|2[0-3]):([0-5]\d)$/.exec(String(ap.daTauScheduleTime || '08:00').trim());
      const targetMin = m ? (Number(m[1]) * 60 + Number(m[2])) : 8 * 60;
      const vnNow = new Date(Date.now() + 7 * 3600 * 1000);
      const curMin = vnNow.getUTCHours() * 60 + vnNow.getUTCMinutes();
      return curMin >= targetMin;
    }
    return Boolean(ap && ap.doQuestHelper);
  }

  function computeSmartFarmZone(lvl) {
    const n = Math.max(1, Number(lvl) || 1);
    return Math.min(19, Math.floor((n + 3) / 10));
  }

  // ==================== __vlmAuto ADAPTER & TELEMETRY (Clone P-A DSTK) ====================
  function mapAutoConfig(raw) {
    var c = raw && typeof raw === 'object' ? raw : {};
    var out = Object.assign({}, c);
    if (typeof c.farmSmartMap === 'boolean') out.farmSmartMap = c.farmSmartMap;
    if (c.farmMap === '__SMART__' || out.farmSmartMap === true) {
      out.farmSmartMap = true;
      out.farmAutoByLevel = false;
      out.farmMap = '__SMART__';
    }
    if (typeof c.farmBenchmark === 'boolean') out.farmBenchmark = c.farmBenchmark;
    if (typeof c.towerAntiStuck === 'boolean') out.towerAntiStuck = c.towerAntiStuck;
    if (typeof c.towerStuckCooldownMin === 'number') {
      out.towerStuckCooldownMin = Math.max(2, Math.min(180, Math.floor(c.towerStuckCooldownMin)));
    }
    if (typeof c.enabled === 'boolean') out.enabled = c.enabled;
    else if (typeof c.on === 'boolean') out.enabled = c.on;
    if (typeof c.doDailyGifts === 'boolean') out.doDailyGifts = c.doDailyGifts;
    else if (typeof c.qua === 'boolean') out.doDailyGifts = c.qua;
    if (typeof c.doQuestHelper === 'boolean') out.doQuestHelper = c.doQuestHelper;
    else if (typeof c.dt === 'boolean') out.doQuestHelper = c.dt;
    else if (typeof c.doDaTau === 'boolean') out.doQuestHelper = c.doDaTau;
    if (typeof c.daTauScheduleEnabled === 'boolean') out.daTauScheduleEnabled = c.daTauScheduleEnabled;
    if (typeof c.daTauScheduleTime === 'string' && /^([01]\d|2[0-3]):([0-5]\d)$/.test(c.daTauScheduleTime.trim())) {
      out.daTauScheduleTime = c.daTauScheduleTime.trim();
    }
    if (out.daTauScheduleEnabled) out.doQuestHelper = false;
    if (typeof c.doDungeon === 'boolean') out.doDungeon = c.doDungeon;
    else if (typeof c.pb === 'boolean') out.doDungeon = c.pb;
    if (typeof c.doWeeklyBoss === 'boolean') out.doWeeklyBoss = c.doWeeklyBoss;
    else if (typeof c.wb === 'boolean') out.doWeeklyBoss = c.wb;
    if (typeof c.doAssassinBoat === 'boolean') out.doAssassinBoat = c.doAssassinBoat;
    else if (typeof c.st === 'boolean') out.doAssassinBoat = c.st;
    if (typeof c.autoUseTt === 'boolean') out.autoUseTt = c.autoUseTt;
    else if (typeof c.ttl === 'boolean') out.autoUseTt = c.ttl;
    if (typeof c.autoBuyTt === 'boolean') out.autoBuyTt = c.autoBuyTt;
    else if (typeof c.ttlMua === 'boolean') out.autoBuyTt = c.ttlMua;
    if (typeof c.autoUseTtsp === 'boolean') out.autoUseTtsp = c.autoUseTtsp;
    else if (typeof c.tt2 === 'boolean') out.autoUseTtsp = c.tt2;
    if (typeof c.autoBuyTtsp === 'boolean') out.autoBuyTtsp = c.autoBuyTtsp;
    else if (typeof c.tt2Mua === 'boolean') out.autoBuyTtsp = c.tt2Mua;
    if (typeof c.autoUseQht === 'boolean') out.autoUseQht = c.autoUseQht;
    else if (typeof c.qht === 'boolean') out.autoUseQht = c.qht;
    if (typeof c.autoBuyQht === 'boolean') out.autoBuyQht = c.autoBuyQht;
    else if (typeof c.qhtMua === 'boolean') out.autoBuyQht = c.qhtMua;
    if (typeof c.autoUseLdt === 'boolean') out.autoUseLdt = c.autoUseLdt;
    if (typeof c.autoBuyLdt === 'boolean') out.autoBuyLdt = c.autoBuyLdt;
    else if (typeof c.ldtMua === 'boolean') out.autoBuyLdt = c.ldtMua;
    if (typeof c.useQtyLdt === 'number') out.useQtyLdt = Math.max(0, Math.min(100, Math.floor(c.useQtyLdt)));
    if (typeof c.buyQtyLdt === 'number') out.buyQtyLdt = Math.max(0, Math.min(100, Math.floor(c.buyQtyLdt)));
    if (typeof c.autoFinishStuckDt === 'boolean') out.autoFinishStuckDt = c.autoFinishStuckDt;
    if (typeof c.autoBuyKnbQty === 'number') out.autoBuyKnbQty = c.autoBuyKnbQty;
    else if (typeof c.knbMua === 'number') out.autoBuyKnbQty = c.knbMua;
    out.autoSellTown = false;
    out.autoSellJunk = false;
    out.sellSharedGoldSets = [];
    if (typeof c.autoExchangeGoldSets === 'boolean') out.autoExchangeGoldSets = c.autoExchangeGoldSets;
    if (Array.isArray(c.exchangeGoldSets)) out.exchangeGoldSets = c.exchangeGoldSets.slice();
    if (typeof c.evDongSonEnabled === 'boolean') out.evDongSonEnabled = c.evDongSonEnabled;
    if (c.evDongSonMaxBoxes !== undefined) out.evDongSonMaxBoxes = Math.max(1, Math.min(8, Math.floor(Number(c.evDongSonMaxBoxes) || 8)));
    if (c.satDailyLimit !== undefined) out.satDailyLimit = Number(c.satDailyLimit) === 40 ? 40 : 20;
    if (typeof c.evGhHarvestEnabled === 'boolean') out.evGhHarvestEnabled = c.evGhHarvestEnabled;
    if (typeof c.evGhAutoPlant === 'boolean') out.evGhAutoPlant = c.evGhAutoPlant;
    if (c.evGhHarvestMode === 'knb' || c.evGhHarvestMode === 'free') out.evGhHarvestMode = c.evGhHarvestMode;
    if (typeof c.evGhFreeWaitFull === 'boolean') out.evGhFreeWaitFull = c.evGhFreeWaitFull;
    if (Array.isArray(c.evGhKnbTiers)) out.evGhKnbTiers = c.evGhKnbTiers.map((n) => Number(n) || 0).filter((n) => n > 0);
    if (typeof c.evGhKnbShard === 'string') out.evGhKnbShard = c.evGhKnbShard.trim();
    if (typeof c.evGhKnbFallbackFree === 'boolean') out.evGhKnbFallbackFree = c.evGhKnbFallbackFree;
    if (typeof c.evGhAutoTasks === 'boolean') out.evGhAutoTasks = c.evGhAutoTasks;
    if (typeof c.evGhAutoUpgrade === 'boolean') out.evGhAutoUpgrade = c.evGhAutoUpgrade;
    if (typeof c.evGhUpgradeUseRare === 'boolean') out.evGhUpgradeUseRare = c.evGhUpgradeUseRare;
    if (typeof c.evGhGateUnlocked === 'boolean') out.evGhGateUnlocked = c.evGhGateUnlocked;
    if (typeof c.tkcEnabled === 'boolean') out.tkcEnabled = c.tkcEnabled;
    if (typeof c.tkcAutoEnter === 'boolean') out.tkcAutoEnter = c.tkcAutoEnter;
    if (typeof c.tkcAutoBuy === 'boolean') out.tkcAutoBuy = c.tkcAutoBuy;
    if (c.tkcMaxTicketsPerDay !== undefined) out.tkcMaxTicketsPerDay = Math.max(1, Math.min(10, Math.floor(Number(c.tkcMaxTicketsPerDay) || 1)));
    if (c.tkcMinKnbKeep !== undefined) out.tkcMinKnbKeep = Math.max(0, Math.min(1000000, Math.floor(Number(c.tkcMinKnbKeep) ?? 500)));
    if (typeof c.tkcStopAfterWeekGoal === 'boolean') out.tkcStopAfterWeekGoal = c.tkcStopAfterWeekGoal;
    if (typeof c.humanMode === 'boolean') out.humanMode = c.humanMode;
    if (c.autoCloseIdleSec !== undefined) {
      var rawIdleClose = Number(c.autoCloseIdleSec);
      out.autoCloseIdleSec = Number.isFinite(rawIdleClose) ? Math.max(0, Math.min(3600, Math.floor(rawIdleClose))) : 300;
    }
    if (typeof c.autoRewards === 'boolean') out.autoRewards = c.autoRewards;
    else if (typeof c.dungDaiHongBao === 'boolean') out.autoRewards = c.dungDaiHongBao;
    if (c.afterDailyMode === 'tower' || (c.thap === true && c.afterDailyFarm !== true)) {
      out.afterDailyMode = 'tower';
    } else if (c.afterDailyMode === 'farm') {
      out.afterDailyMode = 'farm';
    } else if (c.thap === true) {
      out.afterDailyMode = 'tower';
    } else {
      out.afterDailyMode = 'farm';
    }
    if (c.towerDailyLimit !== undefined) {
      out.towerDailyLimit = Math.max(0, Math.min(50000, Math.floor(Number(c.towerDailyLimit) || 0)));
    }
    if (c.towerAfterLimitMode === 'keep' || c.towerAfterLimitMode === 'farm') {
      out.towerAfterLimitMode = c.towerAfterLimitMode;
      window.__VLM_TOWER_KEEP_AFTER_LIMIT__ = (c.towerAfterLimitMode === 'keep');
    }
    if (c.autoTowerEase !== undefined) {
      out.autoTowerEase = Boolean(c.autoTowerEase);
    }
    if (c.autoSellMarketShards !== undefined) {
      out.autoSellMarketShards = Boolean(c.autoSellMarketShards);
    }
    if (c._towerStartFloorToday !== undefined) {
      out._towerStartFloorToday = Math.max(0, Math.floor(Number(c._towerStartFloorToday) || 0));
    }
    if (typeof c._towerFloorDate === 'string') {
      out._towerFloorDate = c._towerFloorDate.slice(0, 10);
    }
    if (typeof c._towerServerCappedDate === 'string') {
      out._towerServerCappedDate = c._towerServerCappedDate.slice(0, 10);
    }
    if (c._towerServerCapCount !== undefined) {
      out._towerServerCapCount = Math.max(0, Math.floor(Number(c._towerServerCapCount) || 0));
    }
    return out;
  }

  var lastTelemetryAt = 0;
  setInterval(function () {
    try {
      if (typeof window.__pcEmitHost !== 'function') return;
      var now = Date.now();
      if (now - lastTelemetryAt < 4500) return;
      lastTelemetryAt = now;
      var st = window.__VLM_PC_BRIDGE__ && typeof window.__VLM_PC_BRIDGE__.getStatus === 'function'
        ? window.__VLM_PC_BRIDGE__.getStatus()
        : null;
      var live = window.__VLM_GAME_STATE__ && typeof window.__VLM_GAME_STATE__.getLive === 'function'
        ? window.__VLM_GAME_STATE__.getLive()
        : null;
      if (st || live) {
        var charName = String((live && live.name) || (st && st.charName) || window.__pcCharName || '').trim();
        var rawGold = live && typeof live.gold === 'number' ? live.gold : null;
        var goldVan = rawGold !== null ? Math.floor(rawGold / 10000) : null;
        var knbNum = live && typeof live.knb === 'number'
          ? live.knb
          : (st && typeof st.knb === 'number' ? st.knb : (st && st.knb != null && !isNaN(Number(String(st.knb).replace(/[^0-9.-]/g, ''))) ? Number(String(st.knb).replace(/[^0-9.-]/g, '')) : null));
        var lvlNum = (live && typeof live.lvl === 'number' && live.lvl > 0)
          ? live.lvl
          : (st && Number(st.level) > 0 ? Number(st.level) : null);
        var dtQuest = (st && typeof st.dtToday === 'number' && typeof st.dtLimit === 'number')
          ? (st.dtToday + '/' + st.dtLimit)
          : '';
        var knbSum = (live && typeof live.knbBoughtToday === 'number' && typeof live.knbDailyLimit === 'number')
          ? (live.knbBoughtToday + '/' + live.knbDailyLimit)
          : '';
        var pbSum = live && typeof live.dgRunsLeft === 'number'
          ? (live.dgRunsLeft <= 0 ? 'Xong' : ('Còn ' + live.dgRunsLeft))
          : (st && typeof st.pbDone === 'boolean' ? (st.pbDone ? 'Xong' : 'Chưa') : '');
        var stSum = live && typeof live.lb === 'number' ? ('LB:' + live.lb) : '';
        var tBest = (live && typeof live.towerBest === 'number') ? live.towerBest : 0;
        var tCur = (live && typeof live.towerCurFloor === 'number') ? live.towerCurFloor : 0;
        var tFloor = tCur > 0 ? tCur : Math.max(tBest, (live && typeof live.towerFloor === 'number') ? live.towerFloor : (st && typeof st.towerFloor === 'number' ? st.towerFloor : 0));
        var tMax = (live && typeof live.towerMax === 'number') ? live.towerMax : 0;

        var xmasCache = window.__VLM_CHRISTMAS_CACHE__ || null;
        var vaRunsVnDay = new Date(Date.now() + 7 * 3600000).toISOString().slice(0, 10);
        var vaRunsCache = (window.__VLM_VA_RUNS__ && window.__VLM_VA_RUNS__.vnDate === vaRunsVnDay) ? window.__VLM_VA_RUNS__ : null;
        var ghWinStatus = window.__VLM_GH_STATUS__ || null;
        window.__pcEmitHost('telemetry', {
          vaRuns: vaRunsCache,
          evGhActive: true,
          dongSonOpened: Number(live?.dongSonOpened) || 0,
          dongSonTotal: Number(live?.dongSonTotal) || 8,
          evGateLocked: ghWinStatus ? Boolean(ghWinStatus.evGateLocked) : false,
          ghGateUnlocked: ghWinStatus ? Boolean(ghWinStatus.ghGateUnlocked) : false,
          ghSummary: ghWinStatus ? ghWinStatus.ghSummary : null,
          actionStatus: String((st && (st.lastActionText || st.action)) || ''),
          goldNow: rawGold,
          knb: knbNum,
          charName: charName,
          level: lvlNum,
          daTauQuest: dtQuest,
          knbSummary: knbSum,
          pbSummary: pbSum,
          stSummary: stSum,
          inTower: Boolean(live && live.inTower),
          towerBest: tBest,
          towerCurFloor: tCur,
          towerFloor: tFloor,
          towerMax: tMax,
          towerToday: (st && typeof st.towerToday === 'number' && st.towerToday >= 0)
            ? st.towerToday
            : ((live && typeof live.towerPaidToday === 'number' && Number.isFinite(live.towerPaidToday) && live.towerPaidToday >= 0) ? Math.floor(live.towerPaidToday) : -1),
          towerPaidToday: (live && typeof live.towerPaidToday === 'number' && Number.isFinite(live.towerPaidToday)) ? live.towerPaidToday : -1,
          towerPaidLimit: (live && Number(live.towerPaidLimit)) || 0,
          towerServerConfirmed: Boolean(live && typeof live.towerPaidToday === 'number' && Number.isFinite(live.towerPaidToday) && live.towerPaidToday >= 0),
          towerDailyCapped: Boolean(live && live.towerDailyCapped),
          towerDailyCapCount: (live && Number(live.towerDailyCapCount)) || 0,
          towerEnemyHpPct: (live && typeof live.towerEnemyHpPct === 'number') ? live.towerEnemyHpPct : -1,
          tokens: live && typeof live.tokens === 'number' ? live.tokens : null,
          inWorldBossArena: Boolean(live && live.inWorldBossArena),
          inVuotAi: Boolean(live && live.inVuotAi),
          vaPreparing: Boolean(live && live.vaPreparing),
          vuotAiStage: (live && Number(live.vuotAiStage)) || 0,
          vuotAiMode: (live && live.vuotAiMode) ? String(live.vuotAiMode) : '',
          vuotAiPhase: (live && live.vuotAiPhase) ? String(live.vuotAiPhase) : '',
          vuotAiCode: (live && live.vuotAiCode) ? String(live.vuotAiCode) : '',
          vuotAiChests: (live && Number(live.vuotAiChests)) || 0,
          vuotAiKeys: (live && Number(live.vuotAiKeys)) || 0,
          vuotAiSouls: (live && Number(live.vuotAiSouls)) || 0,
          vacLocked: (live && Number(live.vacLocked)) || 0,
          ttchLocked: (live && Number(live.ttchLocked)) || 0,
          wbDamage: Math.max((live && Number(live.wbDamage)) || 0, (st && Number(st.wbLastDamage)) || 0),
          wbHit1m: Boolean((live && live.wbHit1m) || (st && st.wbLastHit1m)),
          wbEventId: String((live && live.wbEventId) || (st && st.wbActiveEventId) || ''),
          goldSetLedgerEvents: (() => {
            if (!Array.isArray(window.__VLM_GOLD_SET_LEDGER_QUEUE__) || window.__VLM_GOLD_SET_LEDGER_QUEUE__.length === 0) return [];
            const batch = window.__VLM_GOLD_SET_LEDGER_QUEUE__.slice();
            window.__VLM_GOLD_SET_LEDGER_QUEUE__.length = 0;
            return batch;
          })(),
          adHocWorldBoss: window.__VLM_ADHOC_BOSS__ || null,
          silverBells: xmasCache ? xmasCache.bells : null,
          christmasShop: xmasCache ? xmasCache.shop : null,
          treeContributed: xmasCache ? xmasCache.treeContributed : null,
          treeMinimum: xmasCache ? xmasCache.treeMinimum : null,
          xp: live && typeof live.xp === 'number' ? live.xp : null,
          xpNext: live && typeof live.xpNext === 'number' ? live.xpNext : null,
          sectName: (live && live.sectName) ? String(live.sectName) : '',
          mainSkill: (live && live.mainSkill) ? String(live.mainSkill) : String((st && st.mainSkillName) || ''),
          expPerHour: (st && typeof st.expPerHour === 'number') ? st.expPerHour : 0,
          goldPerMin: (st && typeof st.goldPerMin === 'number') ? st.goldPerMin : 0,
          towerStuckUntil: (st && typeof st.towerStuckUntil === 'number') ? st.towerStuckUntil : 0,
          benchZone: (st && st.benchZone != null) ? st.benchZone : null
        });
        window.__pcEmitHost('gameState', {
          ten: charName,
          knb: knbNum,
          luong: goldVan,
          cap: lvlNum
        });
      }
    } catch (_) {}
  }, 4500);

  window.__vlmAuto = {
    ver: '__VER__',
    setCfg: function (cfg, touchMs, immediate) {
      try {
        var mapped = mapAutoConfig(cfg);
        if (window.__VLM_PC_BRIDGE__) {
          window.__VLM_PC_BRIDGE__.updateConfig({
            tabIndex: __TAB__,
            characterSlot: Number(mapped.characterSlot || 0) || 0,
            autopilot: mapped
          });
        }
      } catch (_) {}
    },
    tick: function () {},
    orbitTick: function () {},
    resetDay: function () {
      try {
        if (window.__VLM_PC_BRIDGE__ && typeof window.__VLM_PC_BRIDGE__.updateConfig === 'function') {
          window.__VLM_PC_BRIDGE__.updateConfig({ tabIndex: __TAB__ });
        }
      } catch (_) {}
    },
    getState: function () {
      return window.__VLM_PC_BRIDGE__ ? window.__VLM_PC_BRIDGE__.getStatus() : null;
    },
    stop: function () {
      if (window.__VLM_PC_BRIDGE__) {
        window.__VLM_PC_BRIDGE__.updateConfig({ autopilot: { enabled: false } });
      }
    }
  };

  try {
    window.__vlmAuto.setCfg(__CFG__, __TOUCH__, __IMMEDIATE__);
  } catch (_) {}

})();
