@echo off
setlocal
set "ROOT=%~dp0"
if "%ROOT:~-1%"=="\" set "ROOT=%ROOT:~0,-1%"

powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$root = '%ROOT%';" ^
  "$pidDir = Join-Path $root '.server_pids';" ^
  "foreach ($name in 'cloudflared.pid','backend.pid') {" ^
  "  $f = Join-Path $pidDir $name;" ^
  "  if (Test-Path $f) {" ^
  "    $p = (Get-Content $f -ErrorAction SilentlyContinue | Select-Object -First 1).Trim();" ^
  "    if ($p -match '^\d+$') { taskkill /PID $p /T /F 2>$null | Out-Null };" ^
  "    Remove-Item $f -Force -ErrorAction SilentlyContinue;" ^
  "  }" ^
  "};" ^
  "Remove-Item (Join-Path $root 'tunnel_url.txt') -Force -ErrorAction SilentlyContinue;" ^
  "Write-Host 'ResQ backend and Cloudflare Tunnel stopped.'"
