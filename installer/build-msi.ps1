# Gera o BackgroundJD-Setup.msi a partir do VST3 ja compilado.
# Fica fora do ci.yml de proposito: ajustes aqui nao exigem editar workflow.
$ErrorActionPreference = 'Stop'
dotnet tool install --global wix --version 5.0.2
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
wix build -arch x64 installer/BackgroundJD.wxs -o BackgroundJD-Setup.msi
exit $LASTEXITCODE
