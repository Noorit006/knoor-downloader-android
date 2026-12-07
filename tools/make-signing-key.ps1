# One-time: creates the release signing key for K.Noor Downloader (Android)
# and saves it as GitHub secrets so every APK is signed with the same key.
# Run once:  & .\tools\make-signing-key.ps1
$ErrorActionPreference = 'Stop'
$repo = 'Noorit006/knoor-downloader-android'
$root = Split-Path $PSScriptRoot -Parent
$sd = Join-Path $root 'signing'
$ks = Join-Path $sd 'knoor-release.jks'
$keytool = 'C:\Users\acer\Desktop\claude\tools\jdk\jdk-17.0.21.1+2\bin\keytool.exe'

$ErrorActionPreference = 'Continue'
gh auth status 2>&1 | Out-Null
$ErrorActionPreference = 'Stop'
if ($LASTEXITCODE -ne 0) { throw 'GitHub CLI is not logged in here. Use a normal PowerShell window, or run: gh auth login' }
if (Test-Path $ks) { throw "Key already exists: $ks  (do not make a new one, phones could not update)" }
New-Item -ItemType Directory -Force $sd | Out-Null

$bytes = New-Object byte[] 24
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$pass = [Convert]::ToBase64String($bytes) -replace '[+/=]', 'x'

& $keytool -genkeypair -keystore $ks -storetype PKCS12 -alias knoor -keyalg RSA -keysize 4096 `
    -validity 36500 -storepass $pass -keypass $pass -dname 'CN=K.Noor Tools, O=K.Noor Tools, C=SA'
if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }

@"
K.Noor Downloader Android - SIGNING KEY. BACK UP THIS FOLDER (USB / Google Drive). Never share it or upload it publicly.
If this key is lost, phones cannot update the app; users must uninstall and install again.
File: knoor-release.jks
Alias: knoor
Password (store + key): $pass
"@ | Out-File -Encoding utf8 (Join-Path $sd 'KEY-INFO-BACKUP-THIS.txt')

Write-Host "Key saved in $sd - back it up now." -ForegroundColor Green
& (Join-Path $PSScriptRoot 'set-github-secrets.ps1')
