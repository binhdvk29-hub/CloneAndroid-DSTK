param(
    [string]$PcDbPath = "D:\DSTKClone-Standalone\DSTKClone\data\db.json",
    [string]$PackageName = "com.volam.cloneandroid.dstk"
)

$ErrorActionPreference = "Stop"

# 1. Verify ADB device connected (ignore adb daemon start stderr message)
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$devicesOut = & adb devices 2>$null
$ErrorActionPreference = $prevEap
$online = $devicesOut | Where-Object { $_ -match '\tdevice$' }
if (-not $online) {
    Write-Host "Chua thay thiet bi Android ket noi qua ADB." -ForegroundColor Yellow
    Write-Host "Hay cam cap USB, bat Go loi USB (USB Debugging), roi chay lai:" -ForegroundColor Cyan
    Write-Host "  powershell -ExecutionPolicy Bypass -File `".\sync-proxy-from-pc.ps1`""
    exit 1
}

if (-not (Test-Path $PcDbPath)) {
    throw "Khong tim thay file PC db.json tai: $PcDbPath"
}

$PcSecretBoxPath = Join-Path (Split-Path $PSScriptRoot -Parent) "PC\src\config\secret-box.js"
$TmpPcJson = [System.IO.Path]::GetTempFileName()
$TmpAdJson = [System.IO.Path]::GetTempFileName()
$TmpOutJson = [System.IO.Path]::GetTempFileName()

try {
    # 2. Export decrypted proxyGroups & username->proxyGroupId map (never mutating PC db.json)
    $nodeExport = @'
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const [pcDbPath, secretBoxPath, outPath] = process.argv.slice(2);
const raw = JSON.parse(fs.readFileSync(pcDbPath, 'utf8'));
const { createSecretBox } = await import(pathToFileURL(secretBoxPath).href);
const box = createSecretBox(path.dirname(pcDbPath));

const proxyGroups = (raw.proxyGroups || []).map((g) => ({
  id: g.id,
  name: g.name,
  type: g.type || (g.id === 'direct' ? 'direct' : 'proxy'),
  proxyUrl: g.proxyUrl || '',
  username: g.username || '',
  password: g.password ? box.decrypt(g.password) : '',
  maxOnline: g.maxOnline || 2
}));

const map = {};
for (const a of (raw.accounts || [])) {
  if (a && a.username) map[String(a.username).trim().toLowerCase()] = String(a.proxyGroupId || 'direct').trim() || 'direct';
}

fs.writeFileSync(outPath, JSON.stringify({ proxyGroups, map }, null, 2), 'utf8');
'@
    $nodeExport | node --input-type=module - $PcDbPath $PcSecretBoxPath $TmpPcJson
    if ($LASTEXITCODE -ne 0) { throw "Khong doc duoc PC db.json" }

    # 3. Pull Android db.json via run-as
    $adRaw = & adb exec-out run-as $PackageName cat files/data/db.json
    if ($LASTEXITCODE -ne 0 -or -not $adRaw) {
        throw "Khong doc duoc files/data/db.json trong $PackageName (hay dam bao ban Debug da cai va mo app it nhat 1 lan)."
    }
    [System.IO.File]::WriteAllText($TmpAdJson, ($adRaw -join "`n"), (New-Object System.Text.UTF8Encoding($false)))

    # 4. Merge proxyGroups & username->proxyGroupId mapping (preserving Android accounts/settings)
    $nodeMerge = @'
import fs from 'node:fs';
const [pcPath, adPath, outPath] = process.argv.slice(2);
const pc = JSON.parse(fs.readFileSync(pcPath, 'utf8'));
const ad = JSON.parse(fs.readFileSync(adPath, 'utf8'));

ad.proxyGroups = pc.proxyGroups;
const nameById = new Map(pc.proxyGroups.map((g) => [g.id, g.name]));
const summary = [];
for (const acc of (ad.accounts || [])) {
  const key = String(acc.username || '').trim().toLowerCase();
  if (Object.prototype.hasOwnProperty.call(pc.map, key)) {
    acc.proxyGroupId = pc.map[key];
    summary.push(`${acc.username} -> ${nameById.get(acc.proxyGroupId) || acc.proxyGroupId}`);
  }
}
fs.writeFileSync(outPath, JSON.stringify(ad, null, 2), 'utf8');
console.log('Da dong bo anh xa tai khoan -> proxy:');
for (const line of summary) console.log('  ' + line);
'@
    $nodeMerge | node --input-type=module - $TmpPcJson $TmpAdJson $TmpOutJson
    if ($LASTEXITCODE -ne 0) { throw "Loi khi gop db.json Android" }

    # 5. Write merged db.json back to Android (Android ConfigStore.load() will encrypt passwords with Android Keystore)
    $remoteTmp = "/data/local/tmp/dstk_sync_db.json"
    & adb push $TmpOutJson $remoteTmp | Out-Null
    & adb shell "run-as $PackageName sh -c 'cp $remoteTmp files/data/db.json' && rm -f $remoteTmp"
    if ($LASTEXITCODE -ne 0) { throw "Khong ghi duoc db.json vao app Android" }

    Write-Host "Hoan tat! Hay tat va mo lai app Android (Force Stop) de tai cau hinh moi." -ForegroundColor Green
} finally {
    Remove-Item -Force -ErrorAction SilentlyContinue $TmpPcJson, $TmpAdJson, $TmpOutJson
}
