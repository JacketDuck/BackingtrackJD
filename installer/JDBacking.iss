; JD Backing - instalador Windows (Inno Setup 6)
; Instala o bundle VST3 na pasta VST3 por usuario, sem admin:
;   %LOCALAPPDATA%\Programs\Common\VST3\JD Backing.vst3
; Compilado pelo installer/build-msi.ps1 no CI (windows-latest).

#define MyAppName "JD Backing"
#define MyAppVersion "0.2.0"
#define MyAppPublisher "Jacket Duck"

[Setup]
; AppId estavel: versoes novas atualizam a instalacao anterior.
AppId={{7C4E2A10-0000-4000-8000-000000000001}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
; Sem admin: instala so pro usuario atual.
PrivilegesRequired=lowest
; Pasta do app guarda so o desinstalador; o plugin vai pra pasta VST3.
DefaultDirName={localappdata}\Programs\JD Backing
DisableDirPage=yes
DisableProgramGroupPage=yes
CreateUninstallRegKey=yes
UninstallDisplayName={#MyAppName} VST3
; Saida na raiz do repo (o script roda a partir dela).
OutputDir=..
OutputBaseFilename=JDBacking-Setup
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
; Plugin x64: bloqueia Windows 32 bits.
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible

[Languages]
Name: "brazilianportuguese"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Files]
; Bundle inteiro (Contents\x86_64-win\JD Backing.vst3 e o que mais houver).
Source: "..\build-plugin\BackgroundJDPlugin_artefacts\Release\VST3\JD Backing.vst3\*"; DestDir: "{localappdata}\Programs\Common\VST3\JD Backing.vst3"; Flags: recursesubdirs createallsubdirs ignoreversion

[UninstallDelete]
; Remove o bundle inteiro na desinstalacao (inclusive sobras de versoes antigas).
Type: filesandordirs; Name: "{localappdata}\Programs\Common\VST3\JD Backing.vst3"
