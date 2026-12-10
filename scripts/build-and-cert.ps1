<#
.SYNOPSIS
    Runs the server's certificate creation script, copies the certificate, updates server IP and port in strings.xml, and builds the APK.
.PARAMETER ServerIp
    The IP address or hostname of the enterprise message server.
.PARAMETER ServerPort
    The TLS port of the server (default: 8443).
.PARAMETER ServerRepoPath
    Path to the adjacent enterprise-messages-server repository (default: "..\enterprise-messages-server").
.EXAMPLE
    .\scripts\build-and-cert.ps1 -ServerIp "192.168.1.115" -ServerPort 8443
#>
param(
    [Parameter(Mandatory=$false)]
    [string]$ServerIp = "192.168.1.115",

    [int]$ServerPort = 8443,

    [string]$ServerRepoPath = "..\enterprise-messages-server"
)

$ErrorActionPreference = "Stop"

Write-Host "=== Step 1: Running server's certificate creation script ==="
$serverCertScript = Join-Path $ServerRepoPath "scripts\create-dev-certificate.ps1"
if (Test-Path (Join-Path $ServerRepoPath "certs\certificate.pem")) {
    Write-Host "Using existing server certificate."
} elseif (Test-Path $serverCertScript) {
    Write-Host "Executing $serverCertScript with IP $ServerIp..."
    & pwsh -File $serverCertScript $ServerIp
    if ($LASTEXITCODE -ne 0) { throw "Certificate creation failed." }
} else {
    Write-Warning "Server certificate script not found at $serverCertScript. Attempting fallback..."
}

Write-Host "=== Step 2: Copying certificate to app/src/debug/res/raw/devserver.crt ==="
$rawDir = "app/src/debug/res/raw"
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

$debugXmlDir = "app/src/debug/res/xml"
New-Item -ItemType Directory -Force -Path $debugXmlDir | Out-Null
Copy-Item -Path "scripts/development-network-security-config.xml" -Destination (Join-Path $debugXmlDir "network_security_config.xml") -Force
# Remove a public certificate exported by older versions of this script.
if (Test-Path "app/src/main/res/raw/devserver.crt") {
    Remove-Item "app/src/main/res/raw/devserver.crt"
}

Write-Host "=== Step 3: Setting server IP ($ServerIp) and port ($ServerPort) in strings.xml ==="
$stringsPath = "app/src/main/res/values/strings.xml"
if (-not (Test-Path $stringsPath)) {
    Write-Error "strings.xml not found at $stringsPath"
    exit 1
}
$stringsContent = Get-Content -Raw -Encoding UTF8 $stringsPath

# Update server_ip
$updatedContent = [System.Text.RegularExpressions.Regex]::Replace($stringsContent, '(<string name="server_ip">)[^<]*(</string>)', '${1}' + $ServerIp + '${2}')

# Update server_port
$updatedContent = [System.Text.RegularExpressions.Regex]::Replace($updatedContent, '(<integer name="server_port">)[^<]*(</integer>)', '${1}' + $ServerPort + '${2}')

if ($stringsContent -eq $updatedContent) {
    Write-Warning "Could not find server_ip or server_port in $stringsPath or values were already set."
} else {
    Set-Content -Path $stringsPath -Value $updatedContent -Encoding UTF8
    Write-Host "Updated server_ip to $ServerIp and server_port to $ServerPort in $stringsPath"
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
