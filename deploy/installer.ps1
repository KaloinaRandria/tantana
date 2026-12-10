<#
  Premiere installation de Tantana comme service Windows (WinSW).
  A lancer dans un PowerShell ADMINISTRATEUR, depuis la racine du projet,
  apres "./mvnw.cmd clean package -DskipTests" :

    powershell -ExecutionPolicy Bypass -File deploy\installer.ps1 -WinSW C:\Telechargements\WinSW-x64.exe

  Premier passage : cree le dossier de deploiement et tantana-service.xml a
  partir du modele, puis s'arrete pour que vous renseigniez le mot de passe.
  Second passage : installe et demarre le service.
#>
param(
    [string]$Dossier = 'C:\tantana',
    [Parameter(Mandatory = $true)][string]$WinSW,
    [string]$War,
    [int]$Port = 8080
)
$ErrorActionPreference = 'Stop'

# Dossier du script : $PSScriptRoot est vide dans les valeurs par defaut des parametres sous PowerShell 5.1
$scripts = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $War) { $War = Join-Path $scripts '..\target\tantana.war' }

$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $admin) { throw 'Lancer ce script dans un PowerShell administrateur.' }

if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'Java 17+ introuvable dans le PATH.' }
if (-not (Test-Path $War)) { throw "War introuvable : $War (lancer ./mvnw.cmd clean package -DskipTests)" }
if (-not (Test-Path $WinSW)) { throw "WinSW introuvable : $WinSW" }

foreach ($d in @($Dossier, "$Dossier\logs", "$Dossier\backups")) {
    if (-not (Test-Path $d)) { New-Item -ItemType Directory -Path $d | Out-Null }
}

# Configuration du service : creee depuis le modele, jamais ecrasee
$xml = Join-Path $Dossier 'tantana-service.xml'
if (-not (Test-Path $xml)) {
    Copy-Item (Join-Path $scripts 'tantana-service.xml.exemple') $xml
    # Droits : administrateurs et SYSTEM uniquement (le fichier contient le mot de passe BD)
    # (SID plutot que noms : independant de la langue de Windows)
    icacls $Dossier /inheritance:r /grant:r '*S-1-5-32-544:(OI)(CI)F' '*S-1-5-18:(OI)(CI)F' | Out-Null
    Write-Host "Configuration creee : $xml" -ForegroundColor Yellow
    Write-Host 'Renseigner DB_PASSWORD (et verifier DB_URL / PORT), puis relancer ce script.' -ForegroundColor Yellow
    return
}
# Seules les valeurs comptent (le commentaire d'en-tete du modele cite aussi A_REMPLACER)
if (Select-String -Path $xml -Pattern 'value="A_REMPLACER"' -SimpleMatch -Quiet) {
    throw "$xml contient encore des valeurs A_REMPLACER."
}

Copy-Item $War (Join-Path $Dossier 'tantana.war') -Force
Copy-Item $WinSW (Join-Path $Dossier 'tantana-service.exe') -Force
# Script de sauvegarde a cote de l'application (utilise par la tache planifiee)
Copy-Item (Join-Path $scripts 'sauvegarder.ps1') (Join-Path $Dossier 'sauvegarder.ps1') -Force

$exe = Join-Path $Dossier 'tantana-service.exe'
if (-not (Get-Service tantana -ErrorAction SilentlyContinue)) {
    & $exe install
    if ($LASTEXITCODE -ne 0) { throw 'Echec de l''installation du service.' }
}
Start-Service tantana

# Attente de l'application (premier demarrage : Flyway cree le schema)
$url = "http://localhost:$Port/tantana/login"
Write-Host "Attente de $url ..."
$ok = $false
for ($i = 0; $i -lt 60 -and -not $ok; $i++) {
    Start-Sleep -Seconds 3
    try { $ok = (Invoke-WebRequest $url -UseBasicParsing -TimeoutSec 5).StatusCode -eq 200 } catch { }
}
if ($ok) {
    Write-Host "Tantana demarre : http://localhost:$Port/tantana" -ForegroundColor Green
    Write-Host 'Si ce n''est pas deja fait, creer le premier ADMIN : deploy\sql\02_creer_admin.sql'
} else {
    Write-Host "L'application ne repond pas. Consulter $Dossier\logs\" -ForegroundColor Red
    exit 1
}
