#!/usr/bin/env bash
# =====================================================================
# Construit le paquet a installer chez le client (images Docker comprises, sans code source).
#
#   ./deploy/prod/preparer_livraison.sh 1.0.0   ->  livraison/tantana-1.0.0.zip
#
# PLATEFORME=linux/arm64 pour un serveur ARM (defaut : linux/amd64, PC Intel / AMD).
# =====================================================================
set -euo pipefail

VERSION="${1:-}"
PLATEFORME="${PLATEFORME:-linux/amd64}"
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "Usage : $0 <version>, par exemple 1.0.0" >&2; exit 2; }

cd "$(dirname "$0")/../.."
NOM="tantana-$VERSION"
DOSSIER="livraison/$NOM"
[[ ! -e "$DOSSIER" && ! -e "$DOSSIER.zip" ]] || { echo "$DOSSIER existe deja : changer de version ou le supprimer." >&2; exit 1; }
[[ -z "$(git status --porcelain)" ]] || echo "Attention : modifications non commitees incluses dans la version $VERSION." >&2

mkdir -p "$DOSSIER/images" "$DOSSIER/sql" "$DOSSIER/docker/prod"
trap 'echo "Echec : paquet incomplet dans $DOSSIER, a supprimer." >&2' ERR

# Export direct en fichier : les images locales (preprod) ne sont pas touchees
echo ">> Image tantana:$VERSION ($PLATEFORME)"
docker buildx build --platform "$PLATEFORME" --provenance=false -t "tantana:$VERSION" \
    --output "type=docker,dest=$DOSSIER/images/tantana-$VERSION.tar" .
echo ">> Image tantana-postgres:16 ($PLATEFORME)"
echo "FROM postgres:16" | docker buildx build --platform "$PLATEFORME" --provenance=false -t tantana-postgres:16 \
    --output "type=docker,dest=$DOSSIER/images/postgres-16.tar" -

sed "s/VERSION_LIVREE/$VERSION/" docker-compose.prod.yml > "$DOSSIER/docker-compose.yml"
cp -R docker/prod/initdb "$DOSSIER/docker/prod/"
cp -R docker/sauvegarde "$DOSSIER/docker/"
cp deploy/sql/02_creer_admin.sql "$DOSSIER/sql/"
cp deploy/prod/installer.ps1 deploy/prod/env.example deploy/DEPLOIEMENT_DOCKER_PROD.md "$DOSSIER/"
find "$DOSSIER" -name .DS_Store -delete

(cd livraison && zip -qr "$NOM.zip" "$NOM")
echo ">> Paquet pret : $DOSSIER.zip ($(du -h "$DOSSIER.zip" | cut -f1))"
