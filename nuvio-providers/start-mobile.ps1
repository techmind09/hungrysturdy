$ErrorActionPreference = 'Stop'
$config = Get-NetIPConfiguration | Where-Object { $_.IPv4DefaultGateway -and $_.IPv4Address } | Select-Object -First 1
if (-not $config) { throw 'No connected IPv4 network with a default gateway was found.' }
$address = $config.IPv4Address.IPAddress | Select-Object -First 1
$env:HOST = $address
$env:PORT = '7002'
$env:PUBLIC_BASE_URL = "http://${address}:7002"
Write-Host "Mobile manifest: $env:PUBLIC_BASE_URL/manifest.json"
Write-Host 'Keep this window open. Phone and PC must share a reachable network.'
& "$PSScriptRoot\start.cmd"
