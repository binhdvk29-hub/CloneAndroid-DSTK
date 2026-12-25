param(
    [string]$PcDbPath = "D:\DSTKClone-Standalone\DSTKClone\data\db.json",
    [string]$OutPath = (Join-Path $PSScriptRoot "dist\pc-proxy-sync.json")
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path $PcDbPath)) {
    throw "Khong tim thay file PC db.json tai: $PcDbPath"
}

$outDir = Split-Path $OutPath -Parent
if (-not (Test-Path $outDir)) {
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
}

$PcSecretBoxPath = Join-Path (Split-Path $PSScriptRoot -Parent) "PC\src\config\secret-box.js"

$nodeScript = @'
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const [pcDbPath, secretBoxPath, outPath] = process.argv.slice(2);
const raw = JSON.parse(fs.readFileSync(pcDbPath, 'utf8'));
const { createSecretBox } = await import(pathToFileURL(secretBoxPath).href);
const box = createSecretBox(path.dirname(pcDbPath));

const proxyGroups = (raw.proxyGroups || []).map((g) => ({
  id: String(g.id || ''),
  name: String(g.name || g.id || ''),
  proxyUrl: String(g.proxyUrl || ''),
  username: String(g.username || ''),
  password: g.password ? box.decrypt(g.password) : '',
  maxOnline: Number(g.maxOnline) || 2,
  autoPool: Boolean(g.autoPool),
  captainAccountId: String(g.captainAccountId || ''),
  notes: String(g.notes || '')
}));

const accountProxyMap = {};
const nameById = new Map(proxyGroups.map((g) => [g.id, g.name]));
const summary = [];
for (const a of (raw.accounts || [])) {
  if (!a || !a.username) continue;
  const key = String(a.username).trim().toLowerCase();
  const pgId = String(a.proxyGroupId || 'direct').trim() || 'direct';
  accountProxyMap[key] = pgId;
  summary.push(`  ${a.username} -> ${nameById.get(pgId) || pgId}`);
}

const out = {
  version: 1,
  exportedAt: new Date().toISOString(),
  proxyGroups,
  accountProxyMap
};

fs.writeFileSync(outPath, JSON.stringify(out, null, 2), 'utf8');
console.log(`Da xuat file dong bo Proxy: ${outPath}`);
console.log(`Nhom Proxy (${proxyGroups.length}): ${proxyGroups.map((g) => g.name).join(', ')}`);
console.log('Anh xa tai khoan -> proxy:');
for (const line of summary) console.log(line);
'@

$nodeScript | node --input-type=module - $PcDbPath $PcSecretBoxPath $OutPath
if ($LASTEXITCODE -ne 0) { throw "Xuat file pc-proxy-sync.json that bai" }
Write-Host ""
Write-Host "LUU Y: File nay chua cau hinh proxy rieng (khong kem mat khau game)." -ForegroundColor Yellow
Write-Host "Hay copy file vao dien thoai, mo app Android -> Tab Tai khoan & IP -> 'Nhap file dong bo Proxy tu PC' -> chon file la xong!" -ForegroundColor Cyan
