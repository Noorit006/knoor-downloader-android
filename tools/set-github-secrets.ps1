# Uploads the EXISTING signing key (signing\knoor-release.jks) to GitHub secrets.
# Run in a normal (not Administrator) PowerShell where `gh auth status` shows you logged in:
#   powershell -ExecutionPolicy Bypass -File .\tools\set-github-secrets.ps1
$ErrorActionPreference = 'Stop'
$repo = 'Noorit006/knoor-downloader-android'
$sd = Join-Path (Split-Path $PSScriptRoot -Parent) 'signing'
$ks = Join-Path $sd 'knoor-release.jks'
$info = Join-Path $sd 'KEY-INFO-BACKUP-THIS.txt'

$ErrorActionPreference = 'Continue'
gh auth status 2>&1 | Out-Null
$ErrorActionPreference = 'Stop'
if ($LASTEXITCODE -ne 0) { throw 'GitHub CLI is not logged in here. Use a normal PowerShell window, or run: gh auth login' }
if (-not (Test-Path $ks)) { throw "Key not found: $ks" }

$line = Select-String -Path $info -Pattern '^Password \(store \+ key\): (.+)$'
if (-not $line) { throw "Password line not found in $info" }
$pass = $line.Matches[0].Groups[1].Value.Trim()

function Set-Secret($name, $value) {
    $value | gh secret set $name -R $repo
    if ($LASTEXITCODE -ne 0) { throw "Could not set secret $name" }
}
Set-Secret 'KS_B64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($ks)))
Set-Secret 'KS_PASS' $pass
Set-Secret 'KS_ALIAS' 'knoor'
gh secret list -R $repo
Write-Host 'Secrets saved on GitHub.' -ForegroundColor Green
