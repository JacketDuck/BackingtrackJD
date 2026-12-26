# Gera o JDBacking-Setup.msi a partir do VST3 ja compilado.
# Fica fora do ci.yml de proposito: ajustes aqui nao exigem editar workflow.
$ErrorActionPreference = 'Stop'
dotnet tool install --global wix --version 5.0.2
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
wix build -arch x64 installer/JDBacking.wxs -o JDBacking-Setup.msi
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
# Copia com o nome antigo: o ci.yml ainda publica o artefato
# BackgroundJD-Setup.msi (workflow so o Wesley edita). Remover a copia
# quando o workflow passar a usar JDBacking-Setup.msi.
Copy-Item JDBacking-Setup.msi BackgroundJD-Setup.msi -Force
exit 0
