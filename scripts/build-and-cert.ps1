<#
.SYNOPSIS
    Runs the server's certificate creation script, copies the certificate, updates strings.xml, and builds the APK.
.PARAMETER ServerIp
    The IP address or hostname of the enterprise message server.
.PARAMETER ServerRepoPath
    Path to the adjacent enterprise-messages-server repository (default: "..\enterprise-messages-server").
.EXAMPLE
    .\scripts\build-and-cert.ps1 -ServerIp "192.168.1.115"
#>
param(
    [Parameter(Mandatory=$false)]
    [string]$ServerIp = "192.168.1.115",

    [string]$ServerRepoPath = "..\enterprise-messages-server"
)

$ErrorActionPreference = "Stop"

Write-Host "=== Step 1: Running server's certificate creation script ==="
$serverCertScript = Join-Path $ServerRepoPath "scripts\create-dev-certificate.ps1"
if (Test-Path $serverCertScript) {
    Write-Host "Executing $serverCertScript with IP $ServerIp..."
    & pwsh -File $serverCertScript $ServerIp
} else {
    Write-Warning "Server certificate script not found at $serverCertScript. Attempting fallback..."
}

Write-Host "=== Step 2: Copying certificate to app/src/main/res/raw/devserver.crt ==="
$rawDir = "app/src/main/res/raw"
if (-not (Test-Path $rawDir)) {
    New-Item -ItemType Directory -Force -Path $rawDir | Out-Null
}
$certDestination = Join-Path $rawDir "devserver.crt"
$serverCertPath = Join-Path $ServerRepoPath "certs\certificate.pem"

if (Test-Path $serverCertPath) {
    Copy-Item -Path $serverCertPath -Destination $certDestination -Force
    Write-Host "Copied server certificate from $serverCertPath to $certDestination"
} else {
    throw "Server certificate not found at $serverCertPath after running creation script."
}

Write-Host "=== Step 3: Setting server IP address ($ServerIp) in strings.xml ==="
$stringsPath = "app/src/main/res/values/strings.xml"
if (-not (Test-Path $stringsPath)) {
    Write-Error "strings.xml not found at $stringsPath"
    exit 1
}
$stringsContent = Get-Content -Raw -Encoding UTF8 $stringsPath
$updatedContent = [System.Text.RegularExpressions.Regex]::Replace($stringsContent, '(<string name="server_ip">)[^<]*(</string>)', '${1}' + $ServerIp + '${2}')

if ($stringsContent -eq $updatedContent) {
    Write-Warning "Could not find <string name=""server_ip""> in $stringsPath or IP was already set to $ServerIp."
} else {
    Set-Content -Path $stringsPath -Value $updatedContent -Encoding UTF8
    Write-Host "Updated server_ip to $ServerIp in $stringsPath"
}

Write-Host "=== Step 4: Building APK via Gradle (assembleDebug) ==="
$gradlew = if ($IsWindows -or $env:OS -like "*Windows*") { ".\gradlew.bat" } else { "./gradlew" }
& $gradlew assembleDebug

if ($LASTEXITCODE -eq 0) {
    Write-Host "=== Build Successful! APK located at app/build/outputs/apk/debug/app-debug.apk ==="
} else {
    Write-Error "Gradle build failed with exit code $LASTEXITCODE"
    exit $LASTEXITCODE
}
