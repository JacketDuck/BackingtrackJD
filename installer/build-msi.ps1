# Gera o instalador Windows do JD Backing com Inno Setup.
# O nome do script continua build-msi.ps1 porque o ci.yml (so o Wesley
# edita) chama esse caminho; a logica fica aqui pra nao exigir editar
# o workflow. WiX/MSI foi aposentado em 2026-12-26.
$ErrorActionPreference = 'Stop'

# 1) Instala o Inno Setup no runner (se ainda nao estiver la).
$iscc = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe"
if (-not (Test-Path $iscc)) {
    choco install innosetup -y --no-progress
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
if (-not (Test-Path $iscc)) {
    Write-Error "ISCC.exe nao encontrado em $iscc"
    exit 1
}

# 2) Compila o instalador: gera JDBacking-Setup.exe na raiz do repo.
& $iscc installer\JDBacking.iss
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
if (-not (Test-Path JDBacking-Setup.exe)) {
    Write-Error "JDBacking-Setup.exe nao foi gerado"
    exit 1
}

# 3) Copia com o nome que o ci.yml publica como artefato.
# ATENCAO: BackgroundJD-Setup.msi e na verdade um .exe do Inno Setup
# com extensao .msi. Funciona se renomear pra .exe antes de abrir.
# Quando o Wesley editar o ci.yml, trocar o path do artefato pra
# JDBacking-Setup.exe (e o nome pra JDBacking-Setup) e remover esta copia.
Copy-Item JDBacking-Setup.exe BackgroundJD-Setup.msi -Force
exit 0
