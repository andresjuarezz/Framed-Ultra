param(
    [string]$OutputPath = "framed-ultra-release.p12",
    [string]$Alias = "framedultra"
)

$ErrorActionPreference = "Stop"

function Resolve-Keytool {
    $cmd = Get-Command keytool -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $searchRoots = @(
        "$env:ProgramFiles\Eclipse Adoptium",
        "$env:ProgramFiles\Java",
        "$env:ProgramFiles\Android\Android Studio\jbr\bin"
    )
    foreach ($r in $searchRoots) {
        if (Test-Path $r) {
            $found = Get-ChildItem -Path $r -Recurse -Filter "keytool.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($found) { return $found.FullName }
        }
    }
    throw "No se encontro 'keytool.exe'. Instala JDK 17 (Temurin) o ejecutalo donde tengas Java."
}

$keytool = Resolve-Keytool
$passwordSecure = Read-Host "Escribe una contraseña segura para tu keystore (min. 6 caracteres)" -AsSecureString
$bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($passwordSecure)
$password = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)

if ($password.Length -lt 6) {
    throw "La contraseña debe tener al menos 6 caracteres."
}

if (Test-Path $OutputPath) {
    throw "El archivo '$OutputPath' ya existe. Borralo o usa otro nombre con -OutputPath."
}

& $keytool -genkeypair `
    -v `
    -keystore $OutputPath `
    -storetype PKCS12 `
    -storepass $password `
    -alias $Alias `
    -keypass $password `
    -keyalg RSA `
    -keysize 2048 `
    -validity 10000 `
    -dname "CN=Framed Ultra, O=FramedUltra, C=MX"

if ($LASTEXITCODE -ne 0) {
    throw "keytool fallo al crear el keystore."
}

$bytes = [System.IO.File]::ReadAllBytes((Resolve-Path $OutputPath).Path)
$base64 = [Convert]::ToBase64String($bytes)
$base64 | Set-Clipboard

Write-Host "`nKeystore creado en: $OutputPath (NO lo subas a Git)." -ForegroundColor Green
Write-Host "El contenido Base64 ya se copio al portapapeles." -ForegroundColor Cyan
Write-Host "`nCrea estos 4 Secrets en GitHub -> Settings -> Secrets and variables -> Actions:" -ForegroundColor Yellow
Write-Host "  1. KEYSTORE_BASE64   = (pega desde tu portapapeles)"
Write-Host "  2. KEYSTORE_PASSWORD = (tu contraseña)"
Write-Host "  3. KEY_ALIAS         = $Alias"
Write-Host "  4. KEY_PASSWORD      = (tu contraseña)"
