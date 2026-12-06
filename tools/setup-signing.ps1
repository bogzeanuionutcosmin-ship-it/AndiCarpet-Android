# Run once from a trusted Windows PC with GitHub CLI and JDK/Android Studio.
# The key and password remain in a private local folder and encrypted GitHub secrets.
$ErrorActionPreference = 'Stop'
$repo = 'bogzeanuionutcosmin-ship-it/AndiCarpet-Android'
$gh = Get-Command gh -ErrorAction Stop
& $gh.Source auth status
if ($LASTEXITCODE -ne 0) { throw 'Run gh auth login first.' }
$existing = & $gh.Source secret list --repo $repo --json name
if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect repository secrets.' }
$names = ($existing | ConvertFrom-Json).name
if ($names -contains 'SHIVA_SIGNING_KEY' -or $names -contains 'SHIVA_SIGNING_PASSWORD') {
    throw 'Signing secrets already exist. Do not rotate or overwrite them. Inspect the existing setup first.'
}
$keytool = Get-Command keytool -ErrorAction SilentlyContinue
if ($keytool) { $kt = $keytool.Source }
else { $kt = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr\bin\keytool.exe' }
if (!(Test-Path $kt)) { throw 'Install Java JDK or Android Studio first.' }
$dir = Join-Path $env:LOCALAPPDATA 'SHIVA-Signing-Backup'
New-Item -ItemType Directory -Force $dir | Out-Null
$key = Join-Path $dir 'shiva-signing.p12'
$passFile = Join-Path $dir 'password.txt'
if ((Test-Path $key) -ne (Test-Path $passFile)) { throw 'Incomplete local key backup; do not overwrite.' }
if (!(Test-Path $key)) {
    $random = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($random); $rng.Dispose()
    $pass = [Convert]::ToBase64String($random)
    $env:SHIVA_SIGNING_PASSWORD = $pass
    try {
        & $kt -genkeypair -keystore $key -storetype PKCS12 -storepass:env SHIVA_SIGNING_PASSWORD -keypass:env SHIVA_SIGNING_PASSWORD -alias shiva -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=SHIVA Video Downloader'
        if ($LASTEXITCODE -ne 0) { throw 'Key generation failed.' }
        [IO.File]::WriteAllText($passFile,$pass)
    } finally { Remove-Item Env:SHIVA_SIGNING_PASSWORD -ErrorAction SilentlyContinue }
} else { $pass = [IO.File]::ReadAllText($passFile).Trim() }
[Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) | & $gh.Source secret set SHIVA_SIGNING_KEY --repo $repo
if ($LASTEXITCODE -ne 0) { throw 'Failed to save key.' }
$pass | & $gh.Source secret set SHIVA_SIGNING_PASSWORD --repo $repo
if ($LASTEXITCODE -ne 0) { throw 'Key saved, password failed. Do not generate a different key; use the local backup and finish the password secret.' }
Remove-Variable pass
Write-Host "Keep a secure offline backup of the key and password at $dir. Never commit or share them."
& $gh.Source workflow run shiva-apk.yml --repo $repo --ref main
if ($LASTEXITCODE -ne 0) { throw 'Secrets were saved; manually run SHIVA APK in Actions.' }
