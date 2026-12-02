param(
  [string]$Sub = "11111111-1111-1111-1111-111111111111",
  [ValidateSet("CUSTOMER", "ANALYST", "ADMIN")]
  [string]$Group = "CUSTOMER",
  [string]$Iss = $(if ($env:JWT_ISSUER) { $env:JWT_ISSUER } else { "http://dev-jwt:8090" }),
  [string]$Aud = $(if ($env:JWT_AUDIENCE) { $env:JWT_AUDIENCE } else { "fincore-local" }),
  [int]$Ttl = 3600
)

$ErrorActionPreference = "Stop"
$devJwtUrl = if ($env:DEV_JWT_URL) { $env:DEV_JWT_URL } else { "http://localhost:8090" }

try {
  $health = Invoke-RestMethod -Uri "$devJwtUrl/health" -TimeoutSec 2 -ErrorAction Stop
  if ($health.status -eq "UP") {
    $uri = "$devJwtUrl/token?sub=$([uri]::EscapeDataString($Sub))&group=$Group&iss=$([uri]::EscapeDataString($Iss))&aud=$([uri]::EscapeDataString($Aud))&ttl=$Ttl"
    $resp = Invoke-RestMethod -Uri $uri -TimeoutSec 5
    Write-Output $resp.token
    exit 0
  }
} catch {
  # Fall back to local Java keypair when dev-jwt container is not running
}

$keyDir = Join-Path $PSScriptRoot "dev-jwt\.keys"
$toolPath = Join-Path $PSScriptRoot "dev-jwt\DevJwtTool.java"
& java $toolPath mint --sub $Sub --group $Group --iss $Iss --aud $Aud --ttl $Ttl --key-dir $keyDir
