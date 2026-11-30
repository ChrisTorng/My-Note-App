# One-time signing setup. Run on your own Windows PC; never commit the key.
$ErrorActionPreference = 'Stop'
$repo = 'ChrisTorng/My-Note-App'
$dir = Join-Path $env:LOCALAPPDATA 'MyNoteSigning'
$key = Join-Path $dir 'mynote.p12'
$cert = Join-Path $dir 'mynote-cert.der'
$kt = Get-Command keytool.exe -ErrorAction SilentlyContinue
if (-not $kt -and $env:JAVA_HOME) {
    $kt = Get-Command (Join-Path $env:JAVA_HOME 'bin\keytool.exe') -ErrorAction SilentlyContinue
}
if (-not $kt) { throw 'Install JDK 17 and make keytool.exe available in PATH.' }
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'Install GitHub CLI (winget install GitHub.cli) first.' }
function Check-Exit { if ($LASTEXITCODE -ne 0) { throw "Command failed (exit $LASTEXITCODE)." } }
gh auth status
if ($LASTEXITCODE -ne 0) { gh auth login --web; Check-Exit }
$secretNames = gh secret list --repo $repo --json name | ConvertFrom-Json
Check-Exit
$vars = gh variable list --repo $repo --json name,value | ConvertFrom-Json
Check-Exit
$pin = ($vars | Where-Object name -eq 'MYNOTE_SIGNING_CERT_SHA256').value
if (!(Test-Path $key) -and ($pin -or ($secretNames | Where-Object { $_.name -like 'MYNOTE_SIGNING_*' }))) {
    throw 'Signing configuration already exists. Restore the ORIGINAL local keystore; do not generate another key.'
}
New-Item -ItemType Directory -Path $dir -Force | Out-Null
$secure = Read-Host 'Keystore password (save in your password manager, at least 12 characters)' -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try { $env:MYNOTE_LOCAL_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
try {
    if ($env:MYNOTE_LOCAL_PASSWORD.Length -lt 12) { throw 'Use at least 12 characters.' }
    if (!(Test-Path $key)) {
        $confirm = Read-Host 'Repeat password' -AsSecureString
        $p = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($confirm)
        try { if ([Runtime.InteropServices.Marshal]::PtrToStringBSTR($p) -cne $env:MYNOTE_LOCAL_PASSWORD) { throw 'Passwords differ.' } }
        finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($p) }
        & $kt.Source -genkeypair -noprompt -storetype PKCS12 -keystore $key -alias mynote -keyalg RSA -keysize 3072 -validity 14600 -dname 'CN=My Note App, O=MyNote, C=TW' -storepass:env MYNOTE_LOCAL_PASSWORD -keypass:env MYNOTE_LOCAL_PASSWORD
        Check-Exit
    }
    & $kt.Source -exportcert -storetype PKCS12 -keystore $key -alias mynote -storepass:env MYNOTE_LOCAL_PASSWORD -file $cert
    Check-Exit
    $fingerprint = (Get-FileHash $cert -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($pin -and $pin.ToLowerInvariant() -ne $fingerprint) { throw 'Existing certificate pin does not match this key. Nothing was changed.' }
    if (!$pin) {
        gh variable set MYNOTE_SIGNING_CERT_SHA256 --repo $repo --body $fingerprint
        Check-Exit
    }
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) | gh secret set MYNOTE_SIGNING_KEYSTORE_B64 --repo $repo
    Check-Exit
    $env:MYNOTE_LOCAL_PASSWORD | gh secret set MYNOTE_SIGNING_PASSWORD --repo $repo
    Check-Exit
    Write-Host "Certificate SHA-256: $fingerprint"
    Write-Host "IMPORTANT: back up $key and the password separately. Never upload the key publicly."
    gh workflow run android.yml --repo $repo --ref main
    Check-Exit
    Write-Host 'Signed Android build dispatched. See GitHub Actions for its result.'
}
finally { Remove-Item Env:MYNOTE_LOCAL_PASSWORD -ErrorAction SilentlyContinue }
