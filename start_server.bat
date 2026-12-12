@echo off
setlocal
set "ROOT=%~dp0"
if "%ROOT:~-1%"=="\" set "ROOT=%ROOT:~0,-1%"

powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$root = '%ROOT%';" ^
  "$backendDir = Join-Path $root 'backend';" ^
  "$py = Join-Path $backendDir '.venv\Scripts\python.exe';" ^
  "if (-not (Test-Path $py)) { Write-Error 'Missing backend\.venv\Scripts\python.exe'; exit 1 };" ^
  "$cf = (Get-Command cloudflared -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source -First 1);" ^
  "if (-not $cf) { foreach ($p in @('C:\Program Files (x86)\cloudflared\cloudflared.exe','C:\Program Files\cloudflared\cloudflared.exe')) { if (Test-Path $p) { $cf = $p; break } } };" ^
  "if (-not $cf) { Write-Error 'cloudflared not found. Install via: winget install --id Cloudflare.cloudflared'; exit 1 };" ^
  "$pidDir = Join-Path $root '.server_pids';" ^
  "New-Item -ItemType Directory -Force -Path $pidDir | Out-Null;" ^
  "$bePidFile = Join-Path $pidDir 'backend.pid';" ^
  "$cfPidFile = Join-Path $pidDir 'cloudflared.pid';" ^
  "$beOut = Join-Path $pidDir 'backend.out.log';" ^
  "$beErr = Join-Path $pidDir 'backend.err.log';" ^
  "$cfOut = Join-Path $pidDir 'cloudflared.out.log';" ^
  "$cfErr = Join-Path $pidDir 'cloudflared.err.log';" ^
  "$urlFile = Join-Path $root 'tunnel_url.txt';" ^
  "& (Join-Path $root 'stop_server.bat') > $null 2>&1;" ^
  "Remove-Item $beOut,$beErr,$cfOut,$cfErr,$urlFile -ErrorAction SilentlyContinue;" ^
  "Write-Host 'Starting ResQ FastAPI backend on http://0.0.0.0:8000 ...';" ^
  "$be = Start-Process -FilePath $py -ArgumentList '-m','app' -WorkingDirectory $backendDir -WindowStyle Hidden -RedirectStandardOutput $beOut -RedirectStandardError $beErr -PassThru;" ^
  "Set-Content -Path $bePidFile -Value $be.Id;" ^
  "$healthy = $false;" ^
  "for ($i = 0; $i -lt 30; $i++) { try { $r = Invoke-RestMethod -Uri 'http://127.0.0.1:8000/api/v1/health' -TimeoutSec 2; if ($r.status -eq 'ok') { $healthy = $true; break } } catch {}; Start-Sleep -Seconds 1 };" ^
  "if (-not $healthy) { Write-Error 'Backend failed to start. Check .server_pids\backend.err.log'; exit 1 };" ^
  "Write-Host 'Starting Cloudflare Quick Tunnel to http://127.0.0.1:8000 ...';" ^
  "$cfProc = Start-Process -FilePath $cf -ArgumentList 'tunnel','--no-autoupdate','--url','http://127.0.0.1:8000' -WorkingDirectory $root -WindowStyle Hidden -RedirectStandardOutput $cfOut -RedirectStandardError $cfErr -PassThru;" ^
  "Set-Content -Path $cfPidFile -Value $cfProc.Id;" ^
  "$tunnelUrl = $null;" ^
  "for ($i = 0; $i -lt 30; $i++) {" ^
  "  $txt = '';" ^
  "  if (Test-Path $cfOut) { $txt += Get-Content $cfOut -Raw -ErrorAction SilentlyContinue };" ^
  "  if (Test-Path $cfErr) { $txt += Get-Content $cfErr -Raw -ErrorAction SilentlyContinue };" ^
  "  if ($txt -match 'https://[a-z0-9-]+\.trycloudflare\.com') { $tunnelUrl = $Matches[0] + '/'; break };" ^
  "  Start-Sleep -Seconds 1;" ^
  "};" ^
  "if (-not $tunnelUrl) { Write-Error 'Timed out waiting for Cloudflare Quick Tunnel URL. Check .server_pids\cloudflared.err.log'; exit 1 };" ^
  "Write-Host ('Waiting for public endpoint ' + $tunnelUrl + ' to become reachable...');" ^
  "for ($i = 0; $i -lt 20; $i++) { try { $h = Invoke-RestMethod -Uri ($tunnelUrl + 'api/v1/health') -TimeoutSec 3; if ($h.status -eq 'ok') { break } } catch {}; Start-Sleep -Seconds 1 };" ^
  "Set-Content -Path $urlFile -Value $tunnelUrl;" ^
  "Write-Host '';" ^
  "Write-Host '===========================================================';" ^
  "Write-Host ('ResQ Backend Local : http://127.0.0.1:8000/');" ^
  "Write-Host ('ResQ Public Tunnel : ' + $tunnelUrl);" ^
  "Write-Host '===========================================================';" ^
  "Write-Host 'Saved tunnel URL to tunnel_url.txt. Run stop_server.bat to stop.'"

exit /b %ERRORLEVEL%
