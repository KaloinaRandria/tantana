<#
  Mise a jour de Tantana en production. PowerShell ADMINISTRATEUR, depuis la
  racine du projet, apres "./mvnw.cmd clean package -DskipTests" :

    powershell -ExecutionPolicy Bypass -File deploy\mettre-a-jour.ps1

  1. sauvegarde la base (obligatoire : Flyway va appliquer les nouvelles migrations)
  2. arrete le service
  3. conserve l'ancien war (tantana.war.precedent) et installe le nouveau
  4. redemarre et verifie que l'application repond
#>
param(
    [string]$Dossier = 'C:\tantana',
    [string]$War,
    [int]$Port = 8080
)
$ErrorActionPreference = 'Stop'

# Dossier du script : $PSScriptRoot est vide dans les valeurs par defaut des parametres sous PowerShell 5.1
$scripts = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $War) { $War = Join-Path $scripts '..\target\tantana.war' }

if (-not (Test-Path $War)) { throw "War introuvable : $War" }
$cible = Join-Path $Dossier 'tantana.war'
$precedent = Join-Path $Dossier 'tantana.war.precedent'

Write-Host '1/4 Sauvegarde de la base...'
& (Join-Path $scripts 'sauvegarder.ps1') -Dossier (Join-Path $Dossier 'backups')

Write-Host '2/4 Arret du service...'
Stop-Service tantana

Write-Host '3/4 Remplacement du war...'
Copy-Item $cible $precedent -Force
Copy-Item $War $cible -Force

Write-Host '4/4 Redemarrage...'
Start-Service tantana
$url = "http://localhost:$Port/tantana/login"
$ok = $false
for ($i = 0; $i -lt 60 -and -not $ok; $i++) {
    Start-Sleep -Seconds 3
    try { $ok = (Invoke-WebRequest $url -UseBasicParsing -TimeoutSec 5).StatusCode -eq 200 } catch { }
}

if ($ok) {
    Write-Host 'Mise a jour terminee, Tantana repond.' -ForegroundColor Green
} else {
    Write-Host "Tantana ne repond pas apres la mise a jour. Consulter $Dossier\logs\tantana.log" -ForegroundColor Red
    Write-Host 'Retour arriere : Stop-Service tantana ; restaurer la derniere sauvegarde (pg_restore --clean)' -ForegroundColor Red
    Write-Host "si des migrations ont ete appliquees ; Copy-Item $precedent $cible -Force ; Start-Service tantana" -ForegroundColor Red
    exit 1
}
