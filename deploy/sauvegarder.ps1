<#
  Sauvegarde de la base de production (pg_dump, format custom) avec rotation.

    powershell -ExecutionPolicy Bypass -File C:\tantana\sauvegarder.ps1

  Le mot de passe n'est pas passe en parametre : il est lu par pg_dump dans
  %APPDATA%\postgresql\pgpass.conf (une ligne : localhost:5432:TANTANA_PROD:tantana:MotDePasse)
  du compte qui execute le script (y compris la tache planifiee).

  Restauration (base vide ou recreee) :
    pg_restore -U tantana -d TANTANA_PROD --clean --if-exists C:\tantana\backups\TANTANA_PROD_<date>.dump
#>
param(
    [string]$Dossier = 'C:\tantana\backups',
    [string]$Base = 'TANTANA_PROD',
    [string]$Utilisateur = 'tantana',
    [string]$HoteBD = 'localhost',
    [int]$PortBD = 5432,
    [int]$RetentionJours = 30
)
$ErrorActionPreference = 'Stop'

# pg_dump : PATH, sinon derniere version installee de PostgreSQL
$pgDump = (Get-Command pg_dump -ErrorAction SilentlyContinue).Source
if (-not $pgDump) {
    $pgDump = Get-ChildItem 'C:\Program Files\PostgreSQL\*\bin\pg_dump.exe' -ErrorAction SilentlyContinue |
        Sort-Object { [int]$_.Directory.Parent.Name } -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $pgDump) { throw 'pg_dump introuvable (ajouter le dossier bin de PostgreSQL au PATH).' }

if (-not (Test-Path $Dossier)) { New-Item -ItemType Directory -Path $Dossier | Out-Null }
$fichier = Join-Path $Dossier ("{0}_{1}.dump" -f $Base, (Get-Date -Format 'yyyyMMdd_HHmmss'))

& $pgDump -h $HoteBD -p $PortBD -U $Utilisateur -w -Fc -f $fichier $Base
if ($LASTEXITCODE -ne 0) {
    if (Test-Path $fichier) { Remove-Item $fichier }
    throw "Echec de pg_dump (code $LASTEXITCODE)."
}
Write-Host "Sauvegarde : $fichier ($([math]::Round((Get-Item $fichier).Length / 1KB)) Ko)"

# Rotation : suppression des sauvegardes plus anciennes que la retention
Get-ChildItem $Dossier -Filter "${Base}_*.dump" |
    Where-Object { $_.LastWriteTime -lt (Get-Date).AddDays(-$RetentionJours) } |
    Remove-Item

# Rappel : copier aussi les sauvegardes HORS de cette machine (disque externe, NAS...)
