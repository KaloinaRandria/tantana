# =====================================================================
# Installation ET mise a jour de Tantana sur le serveur Windows du client.
#
#   powershell -ExecutionPolicy Bypass -File .\installer.ps1
#
# Relancable sans risque : le mot de passe de la base et les donnees existantes
# sont conserves, et une sauvegarde precede tout changement de version.
# Texte sans accents : PowerShell 5.1 lit mal l'UTF-8 sans BOM.
# =====================================================================
param([string]$EmailAdmin = "admin@tantana.local")

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

function Etape($texte) { Write-Host "`n>> $texte" -ForegroundColor Cyan }
function Arreter($texte) { Write-Host "`nERREUR : $texte" -ForegroundColor Red; exit 1 }
function Verifier($texte) { if ($LASTEXITCODE -ne 0) { Arreter $texte } }

# Lettres et chiffres uniquement : aucun caractere a proteger dans .env ou en ligne de commande
function Nouveau-MotDePasse([int]$Longueur) {
    $alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $octet = New-Object byte[] 1
    $resultat = ""
    while ($resultat.Length -lt $Longueur) {
        $rng.GetBytes($octet)
        # Rejet des valeurs hautes : chaque caractere garde la meme probabilite
        if ($octet[0] -lt 224) { $resultat += $alphabet[$octet[0] % $alphabet.Length] }
    }
    return $resultat
}

Etape "Verification de Docker"
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { Arreter "Docker Desktop n'est pas installe." }
$arch = docker version --format "{{.Server.Arch}}"
Verifier "Docker ne repond pas. Ouvrir Docker Desktop et attendre 'Engine running'."
if ($arch -ne "amd64") { Write-Host "Attention : processeur $arch, images prevues pour amd64." -ForegroundColor Yellow }

if (-not (Test-Path ".env")) {
    $volume = docker volume ls -q --filter "name=tantana_prod_pgdata"
    Verifier "Lecture des volumes Docker impossible."
    if ($volume) {
        Arreter "Une base Tantana existe deja mais le fichier .env est absent. Remettre l'ancien .env dans ce dossier, puis relancer."
    }
    Etape "Creation du fichier .env (mot de passe de la base)"
    $contenu = (Get-Content "env.example" -Raw) -replace "A_GENERER", (Nouveau-MotDePasse 32)
    [System.IO.File]::WriteAllText((Join-Path $PSScriptRoot ".env"), $contenu, (New-Object System.Text.ASCIIEncoding))
}

Etape "Chargement des images (quelques minutes)"
foreach ($image in Get-ChildItem "images" -Filter "*.tar") {
    docker load -i $image.FullName
    Verifier "Chargement impossible : $($image.Name)"
}

Etape "Demarrage de la base"
docker compose up -d --wait db
Verifier "La base ne demarre pas. Voir : docker compose logs db"

Etape "Sauvegarde avant changement"
docker compose up -d sauvegarde
Verifier "Le service de sauvegarde ne demarre pas."
docker compose exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant
if ($LASTEXITCODE -eq 3) {
    Write-Host "Sauvegarde faite, mais pas sa copie sur le second emplacement." -ForegroundColor Yellow
} else {
    Verifier "Sauvegarde impossible : l'application n'a pas ete modifiee."
}

Etape "Demarrage de l'application"
docker compose up -d --wait app
Verifier "L'application ne demarre pas. Voir : docker compose logs app"

$nombre = docker compose exec -T db psql -U tantana -d TANTANA_PROD -At -c "select count(*) from utilisateur"
Verifier "Lecture des comptes impossible."
$mdpAdmin = $null
if ("$nombre".Trim() -eq "0") {
    Etape "Creation du compte admin"
    $mdpAdmin = Nouveau-MotDePasse 12
    docker compose exec -T db psql -q -U tantana -d TANTANA_PROD -v "mdp=$mdpAdmin" -v "email=$EmailAdmin" -f /opt/sql/02_creer_admin.sql
    Verifier "Creation du compte admin impossible."
}

$port = "8080"
$ligne = Select-String -Path ".env" -Pattern "^PORT_HTTP=(\d+)" | Select-Object -First 1
if ($ligne) { $port = $ligne.Matches[0].Groups[1].Value }

Write-Host "`nTantana est pret : http://localhost:$port/tantana" -ForegroundColor Green
if ($mdpAdmin) {
    Write-Host "Identifiant : admin"
    Write-Host "Mot de passe provisoire : $mdpAdmin  (a changer a la premiere connexion, il ne sera plus affiche)"
    Write-Host "Conserver une copie du fichier .env en lieu sur."
}
