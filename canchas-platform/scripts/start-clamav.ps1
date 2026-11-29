$ErrorActionPreference = 'Stop'
$image = 'clamav/clamav@sha256:85f35b3eee903dbd96c5ca250c5aa13d230d97987c0f876f7d46f001f9414239'
& docker info --format '{{.ServerVersion}}' *> $null
if ($LASTEXITCODE -ne 0) { throw 'Abre Docker Desktop y vuelve a ejecutar este script.' }
$existing = & docker ps -a --filter 'name=^/canchero-clamav-local$' --format '{{.Names}}'
if ($existing) {
    $actual = & docker inspect canchero-clamav-local --format '{{.Config.Image}}'
    if ($actual -ne $image) { throw 'El contenedor existente usa otra imagen. Revísalo antes de reemplazarlo.' }
    & docker start canchero-clamav-local
} else {
    & docker compose -f (Join-Path $PSScriptRoot 'compose.clamav.dev.yml') up -d
}
if ($LASTEXITCODE -ne 0) { throw 'No se pudo iniciar ClamAV.' }
Write-Output 'ClamAV local iniciado en 127.0.0.1:3310. Espera a que figure healthy antes de subir archivos.'
