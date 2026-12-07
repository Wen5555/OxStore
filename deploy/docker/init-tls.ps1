# C-039：生成 compose.https.yml 使用的自签证书到 .\certs（仅课程演示/验收；生产请换正式证书）。
# 已存在则不覆盖；需要重新生成时加 -Force。私钥不入库（certs/ 已在 .gitignore）。
param([switch]$Force)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if ((Test-Path 'certs/server.key') -and -not $Force) {
    Write-Host 'certs/server.key 已存在，未覆盖（需要重新生成请加 -Force）'
    exit 0
}
$openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
if (-not $openssl) {
    foreach ($candidate in 'C:\Program Files\Git\usr\bin\openssl.exe', 'C:\Program Files\Git\mingw64\bin\openssl.exe') {
        if (Test-Path $candidate) { $openssl = $candidate; break }
    }
}
if (-not $openssl) { throw '未找到 openssl（可安装 Git for Windows，或改用 init-tls.sh）' }
New-Item -ItemType Directory -Force certs | Out-Null
& $openssl req -x509 -newkey rsa:2048 -nodes -days 365 -keyout certs/server.key -out certs/server.crt `
    -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1' 2>$null
if ($LASTEXITCODE -ne 0) { throw 'openssl 生成证书失败' }
Write-Host '已生成 certs/server.crt 与 certs/server.key（有效期 365 天，CN=localhost，SAN=localhost,127.0.0.1）'
