# Déploiement local de Tantana avec Docker — environnement de préproduction

Ce guide décrit, étape par étape, comment faire tourner Tantana **en local dans Docker** dans une configuration de **préproduction** : même war et même profil Spring que la production (`prod`), mais une base séparée (`TANTANA_PREPROD`), des ports distincts et un accès HTTP simple sur le poste.

> Docker est le seul mode de déploiement de Tantana.

---

## 0. Vue d'ensemble

```
 Navigateur ──► http://localhost:8090/tantana
                     │
          ┌──────────▼──────────┐        ┌──────────────────────────┐
          │ tantana-app         │  JDBC  │ tantana-db               │
          │ eclipse-temurin 17  ├───────►│ postgres:16              │
          │ java -jar war (prod)│        │ base TANTANA_PREPROD     │
          └──────────┬──────────┘        └────────────┬─────────────┘
                     │ volume logs                    │ volume données
               ./docker-data/logs          tantana_preprod_pgdata
```

| Élément | Valeur préprod |
|---|---|
| Profil Spring | `prod` (préprod = configuration de prod, données isolées) |
| URL | `http://localhost:8090/tantana` |
| Base | `TANTANA_PREPROD`, utilisateur `tantana` |
| Port PostgreSQL exposé sur le poste | `5433` (évite le conflit avec un PostgreSQL local sur 5432) |
| Sauvegarde | service `sauvegarde` : chaque vendredi à 20 h dans `docker-data/backups/` (§11) |
| Schéma | créé par **Flyway** au premier démarrage (`db/migration` uniquement, pas de données de dev) |
| Cookie de session | `Secure` désactivé (HTTP local, voir §8) |

Pourquoi le profil `prod` et pas `dev` : `dev` charge `db/dev` (données fictives) et un fichier `application-dev.properties` exclu du war. La préprod doit tester **exactement** l'artefact et la configuration qui iront en production.

---

## 1. Prérequis

| Outil | Vérification | Remarque |
|---|---|---|
| Docker Desktop (Engine ≥ 24) | `docker --version` | doit être démarré |
| Docker Compose v2 | `docker compose version` | intégré à Docker Desktop |
| Git | `git status` | partir d'un état **commité** |
| ~2 Go de RAM libres pour Docker | Docker Desktop → Settings → Resources | |

Java et Maven ne sont **pas** nécessaires sur le poste : le war est compilé dans un conteneur (build multi-étapes).

Se placer à la racine du projet pour toutes les commandes :

```bash
cd ~/Documents/WORKING-DIR/ERP-PROJECT/Tantana/tantana
```

Marquer la version déployée (recommandé, pour savoir ce qui tourne en préprod) :

```bash
git tag preprod-$(date +%Y%m%d-%H%M)
```

---

## 2. Créer le `.dockerignore` (racine du projet)

Il évite d'envoyer au build les secrets locaux, `target/` et le graphe graphify, et accélère le build.

```gitignore
# .dockerignore
target/
graphify-out/
.git/
.idea/
.vscode/
.claude/
docs/
deploy/
docker-data/
*.iml
.env
**/application-secret.properties
**/application-dev.properties
```

> Même sans ce fichier, le war exclut déjà `application-secret.properties`, `application-dev.properties`, `db/dev/**` et `db/test/**` (`maven-war-plugin` dans le `pom.xml`). Le `.dockerignore` est une seconde barrière : les secrets ne doivent même pas entrer dans le contexte de build.

---

## 3. Créer le `Dockerfile` (racine du projet)

Build en deux étapes : compilation Maven, puis image d'exécution légère (JRE seul, utilisateur non root).

```dockerfile
# ---------- Étape 1 : compilation du war ----------
FROM eclipse-temurin:17-jdk AS build
WORKDIR /build

# Dépendances d'abord (mises en cache tant que le pom ne change pas)
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline

# Sources
COPY src src
RUN ./mvnw -q -B clean package -DskipTests

# ---------- Étape 2 : exécution ----------
FROM eclipse-temurin:17-jre
WORKDIR /app

# Fuseau horaire de Madagascar (dates des documents, numérotation annuelle)
ENV TZ=Indian/Antananarivo

RUN groupadd --system tantana && useradd --system --gid tantana tantana \
    && mkdir -p /app/logs && chown -R tantana:tantana /app

COPY --from=build --chown=tantana:tantana /build/target/tantana.war /app/tantana.war

USER tantana
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/tantana.war"]
```

Points d'attention :
- `mvnw` est exécutable chez vous, mais `chmod +x` garantit le build même depuis un clone Windows.
- Le war Spring Boot embarque Tomcat : `java -jar` suffit, aucun serveur d'applications.
- `logging.file.name=logs/tantana.log` (profil prod) est relatif au `WORKDIR` → `/app/logs/tantana.log`.

---

## 4. Créer le script d'initialisation PostgreSQL

Le conteneur PostgreSQL exécute automatiquement les scripts de `/docker-entrypoint-initdb.d/` **uniquement à la création du volume** (premier démarrage). L'utilisateur et la base sont créés par les variables `POSTGRES_*`, il reste à ajouter `pgcrypto` (nécessaire au script de création du premier admin).

Créer `docker/preprod/initdb/01_extensions.sql` :

```sql
-- Exécuté une seule fois, à la création du volume de données.
-- pgcrypto sert à hacher le mot de passe du premier ADMIN (deploy/sql/02_creer_admin.sql).
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Comme en production : seul le propriétaire se connecte à la base.
REVOKE CONNECT ON DATABASE "TANTANA_PREPROD" FROM PUBLIC;
```

Le schéma (tables, référentiels, rôles) n'est **pas** créé ici : Flyway s'en charge au démarrage de l'application.

---

## 5. Créer le fichier de secrets `.env` (racine du projet, hors git)

`.env` est déjà ignoré par `.gitignore`. Docker Compose le lit automatiquement.

```dotenv
# .env — NE JAMAIS COMMITER
POSTGRES_PASSWORD=ChangerCeMotDePasse_Preprod!
```

Générer un mot de passe solide :

```bash
echo "POSTGRES_PASSWORD=$(openssl rand -base64 24 | tr -d '/+=')" > .env
```

Vérifier qu'il n'apparaît pas dans git :

```bash
git status --short .env
```

(aucune ligne = bien ignoré)

---

## 6. Créer le `docker-compose.preprod.yml` (racine du projet)

```yaml
name: tantana-preprod

services:
  db:
    image: postgres:16
    container_name: tantana-preprod-db
    restart: unless-stopped
    environment:
      POSTGRES_DB: TANTANA_PREPROD
      POSTGRES_USER: tantana
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:?POSTGRES_PASSWORD manquant dans .env}
      POSTGRES_INITDB_ARGS: "--encoding=UTF8"
      TZ: Indian/Antananarivo
    volumes:
      - pgdata:/var/lib/postgresql/data
      - ./docker/preprod/initdb:/docker-entrypoint-initdb.d:ro
    ports:
      - "127.0.0.1:5433:5432"      # accès psql / DBeaver depuis le poste uniquement
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U tantana -d TANTANA_PREPROD"]
      interval: 5s
      timeout: 3s
      retries: 20

  app:
    build:
      context: .
      dockerfile: Dockerfile
    image: tantana:preprod
    container_name: tantana-preprod-app
    restart: unless-stopped
    depends_on:
      db:
        condition: service_healthy   # Flyway ne démarre qu'une fois la base prête
    environment:
      SPRING_PROFILES_ACTIVE: prod
      DB_URL: jdbc:postgresql://db:5432/TANTANA_PREPROD
      DB_USERNAME: tantana
      DB_PASSWORD: ${POSTGRES_PASSWORD}
      PORT: 8080
      LOG_FILE: /app/logs/tantana.log
      # HTTP simple en local : le cookie Secure du profil prod bloquerait la connexion
      # depuis un autre poste. À retirer derrière un proxy HTTPS.
      SERVER_SERVLET_SESSION_COOKIE_SECURE: "false"
      JAVA_OPTS: "-Xms256m -Xmx768m -Duser.timezone=Indian/Antananarivo -Dfile.encoding=UTF-8"
    ports:
      - "8090:8080"
    volumes:
      - ./docker-data/logs:/app/logs

  # Sauvegarde de la base chaque vendredi à 20 h (rattrapée au démarrage si elle a été manquée)
  sauvegarde:
    image: postgres:16               # même version que db : pg_dump doit correspondre au serveur
    container_name: tantana-preprod-sauvegarde
    restart: unless-stopped
    init: true
    depends_on:
      db:
        condition: service_healthy
    command: ["bash", "/opt/sauvegarde/sauvegarder.sh", "planifier"]
    environment:
      PGHOST: db
      PGDATABASE: TANTANA_PREPROD
      PGUSER: tantana
      PGPASSWORD: ${POSTGRES_PASSWORD}
      TZ: Indian/Antananarivo
      SAUVEGARDE_JOUR: ${SAUVEGARDE_JOUR:-5}              # 1 = lundi ... 5 = vendredi
      SAUVEGARDE_HEURE: "${SAUVEGARDE_HEURE:-20:00}"
      SAUVEGARDE_RETENTION: ${SAUVEGARDE_RETENTION:-12}   # semaines conservées
      SAUVEGARDE_COPIE_ACTIVE: ${SAUVEGARDE_COPIE_DIR:+oui}
    volumes:
      - ./docker/sauvegarde:/opt/sauvegarde:ro
      - ./docker-data/backups:/sauvegardes
      # Second emplacement (disque externe, NAS) : renseigner SAUVEGARDE_COPIE_DIR dans .env
      - ${SAUVEGARDE_COPIE_DIR:-./docker-data/backups}:/copie
    tmpfs:
      - /var/lib/postgresql/data   # inutilisé ici : évite un volume anonyme créé par l'image
    healthcheck:
      test: ["CMD", "bash", "/opt/sauvegarde/sauvegarder.sh", "verifier"]
      interval: 5m
      timeout: 10s
      start_period: 2m
      retries: 2

volumes:
  pgdata:
    name: tantana_preprod_pgdata
```

Ajouter `docker-data/` au `.gitignore` (logs locaux) :

```bash
printf '\n### Docker préprod ###\ndocker-data/\n' >> .gitignore
```

À ce stade l'arborescence ajoutée est :

```
tantana/
├── .dockerignore
├── .env                          (hors git)
├── Dockerfile
├── docker-compose.preprod.yml
├── docker/preprod/initdb/01_extensions.sql
└── docker/sauvegarde/sauvegarder.sh
```

---

## 7. Construire et démarrer

### 7.1 Valider la configuration Compose

```bash
docker compose -f docker-compose.preprod.yml config --quiet
```

Aucune sortie = fichier valide et `.env` lu correctement.

### 7.2 Construire l'image (premier build : quelques minutes, téléchargement des dépendances)

```bash
docker compose -f docker-compose.preprod.yml build app
```

### 7.3 Démarrer la base puis l'application

```bash
docker compose -f docker-compose.preprod.yml up -d
```

### 7.4 Suivre le démarrage (Flyway puis Tomcat)

```bash
docker compose -f docker-compose.preprod.yml logs -f app
```

À surveiller :
- `Started TantanaApplication in … seconds` → application prête.
- Le profil prod journalise en `WARN` : les messages Flyway et Tomcat n'apparaissent pas. Pour vérifier les migrations :
  ```bash
  docker compose -f docker-compose.preprod.yml exec -T db psql -U tantana -d TANTANA_PREPROD -c "select version, description, success from flyway_schema_history order by installed_rank"
  ```
- Une erreur `Schema-validation: missing table/column` signifie qu'une entité JPA ne correspond pas aux migrations (`ddl-auto=validate`) : corriger par une **nouvelle** migration, jamais en éditant une existante.

Quitter le suivi avec `Ctrl+C` (le conteneur continue de tourner).

### 7.5 Vérifier l'état

```bash
docker compose -f docker-compose.preprod.yml ps
```

```bash
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8090/tantana/login
```

Attendu : `db` et `sauvegarde` en `healthy`, `app` en `running`, et `200` pour la page de connexion.

---

## 8. Créer le premier compte ADMIN

Les comptes ne sont pas créés par Flyway en profil prod. On utilise le script `deploy/sql/02_creer_admin.sql`, exécuté **dans** le conteneur PostgreSQL :

```bash
docker compose -f docker-compose.preprod.yml exec -T db \
  psql -U tantana -d TANTANA_PREPROD \
  -v mdp="Provisoire2026!" -v email="admin@preprod.local" \
  < deploy/sql/02_creer_admin.sql
```

Le script affiche en fin d'exécution la ligne `admin | t | t | ADMIN`.

Puis :
1. Ouvrir `http://localhost:8090/tantana`, se connecter avec `admin` et le mot de passe provisoire.
2. Le changement de mot de passe est **imposé** (`ChangementMotDePasseInterceptor`).
3. Depuis l'application, l'ADMIN crée les autres comptes (au moins un MAKER et un CHECKER **distincts**, pour tester le circuit de validation), saisit les référentiels (unités, modes de paiement, devises…) et les paramètres (TVA).

### Accès depuis un autre poste du réseau

`SERVER_SERVLET_SESSION_COOKIE_SECURE=false` permet la connexion en HTTP via `http://<IP-du-Mac>:8090/tantana`. Le pare-feu macOS peut demander d'autoriser Docker. Pour une préprod plus fidèle à la production, placer un proxy HTTPS (Caddy, `reverse_proxy app:8080`) devant l'application et retirer cette variable.

---

## 9. Recette de la préprod (checklist)

À dérouler après chaque déploiement :

- [ ] Connexion `admin`, changement de mot de passe forcé.
- [ ] Création d'un utilisateur, désactivation (jamais de suppression).
- [ ] Référentiels : `/admin/referentiels` — ajout / désactivation d'une unité, d'un mode de paiement.
- [ ] Achat → réception : la réception passe en `A_VALIDER` ; validation **refusée** au saisisseur, acceptée par un autre CHECKER ; le stock ne bouge qu'à la validation.
- [ ] Vente : numéro de facture attribué **à la validation** (`FV-2026-0001`), PDF généré (OpenPDF).
- [ ] Inventaire : articles gelés pendant l'inventaire ouvert.
- [ ] Export Excel d'une liste.
- [ ] Mode clair / sombre, assets chargés sans CDN (onglet Réseau du navigateur : aucune requête externe).
- [ ] Logs propres : `tail -n 100 docker-data/logs/tantana.log`.

---

## 10. Mettre à jour la préprod avec une nouvelle version

```bash
git pull
```

```bash
docker compose -f docker-compose.preprod.yml exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant
```

```bash
docker compose -f docker-compose.preprod.yml up -d --build app
```

```bash
docker compose -f docker-compose.preprod.yml logs -f app
```

Seul le conteneur `app` est reconstruit ; la base et son volume sont conservés. Flyway applique uniquement les nouvelles migrations `V<n+1>`. Si une migration déjà appliquée a été modifiée, le démarrage est refusé (`Validate failed: Migration checksum mismatch`) : c'est voulu, ne jamais « réparer » en préprod ce qui casserait la prod.

---

## 11. Sauvegarde et restauration

### 11.1 Sauvegarde automatique du vendredi

Le service `sauvegarde` (script `docker/sauvegarde/sauvegarder.sh`) sauvegarde la base **chaque vendredi à 20 h** (heure de Madagascar) dans `docker-data/backups/`, hors du volume PostgreSQL. Il démarre avec le reste de la pile :

```bash
docker compose -f docker-compose.preprod.yml up -d
```

- **Premier démarrage** : une sauvegarde est faite tout de suite s'il n'en existe aucune.
- **Vendredi manqué** (machine éteinte) : la sauvegarde est rattrapée au démarrage suivant.
- **Échec** : nouvel essai toutes les 15 minutes ; aucune ancienne sauvegarde n'est supprimée.
- **Vérification** : chaque fichier est relu en entier par `pg_restore` avant de recevoir son nom définitif.
- **Conservation** : 12 semaines, et toujours au moins les 12 fichiers les plus récents.

> Docker Desktop doit être lancé pour que la sauvegarde ait lieu : activer son ouverture à la connexion (Settings → General). Après une panne, tout ce qui a été saisi depuis le dernier vendredi est perdu.

Réglages facultatifs dans `.env` (puis relancer `up -d`) :

| Variable | Défaut | Rôle |
|---|---|---|
| `SAUVEGARDE_JOUR` | `5` | jour, de 1 (lundi) à 7 (dimanche) |
| `SAUVEGARDE_HEURE` | `20:00` | heure, format `HH:MM` |
| `SAUVEGARDE_RETENTION` | `12` | semaines conservées |
| `SAUVEGARDE_COPIE_DIR` | vide | second emplacement (§11.3) |

### 11.2 Contrôler et lancer à la main

```bash
docker compose -f docker-compose.preprod.yml ps sauvegarde
```

`healthy` : la dernière échéance est couverte. `unhealthy` : sauvegarde absente depuis plus de 2 h après l'échéance, ou second emplacement en retard. Le détail est dans le journal :

```bash
tail -n 20 docker-data/backups/sauvegarde.log
```

Sauvegarde immédiate :

```bash
docker compose -f docker-compose.preprod.yml exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant
```

### 11.3 Copie vers un second emplacement (recommandé)

Sans elle, une panne du disque peut emporter la base **et** ses sauvegardes. Avec le disque externe ou le NAS monté, par exemple sur `/Volumes/Sauvegardes` :

```bash
mkdir -p /Volumes/Sauvegardes/tantana && touch /Volumes/Sauvegardes/tantana/.tantana-copie
```

```bash
echo "SAUVEGARDE_COPIE_DIR=/Volumes/Sauvegardes/tantana" >> .env
```

```bash
docker compose -f docker-compose.preprod.yml up -d sauvegarde
```

Le fichier `.tantana-copie` prouve que le disque est bien monté : s'il est absent, la copie est refusée et signalée dans le journal. Après avoir rebranché un disque, lancer `docker compose -f docker-compose.preprod.yml restart sauvegarde` : les copies manquantes sont rattrapées.

Les sauvegardes ne sont pas chiffrées et contiennent toutes les données : réserver l'accès à ces dossiers.

### 11.4 Restaurer

⚠ La restauration remplace les données actuelles. Faire d'abord une sauvegarde immédiate (§11.2) si la base est encore lisible, puis arrêter l'application :

```bash
docker compose -f docker-compose.preprod.yml stop app
```

```bash
docker compose -f docker-compose.preprod.yml exec -T db pg_restore -U tantana -d TANTANA_PREPROD --clean --if-exists < docker-data/backups/<fichier>.dump
```

```bash
docker compose -f docker-compose.preprod.yml start app
```

---

## 12. Exploitation courante

| Action | Commande |
|---|---|
| État | `docker compose -f docker-compose.preprod.yml ps` |
| Logs application (temps réel) | `docker compose -f docker-compose.preprod.yml logs -f app` |
| Arrêter (données conservées) | `docker compose -f docker-compose.preprod.yml stop` |
| Redémarrer | `docker compose -f docker-compose.preprod.yml start` |
| Console SQL | `docker compose -f docker-compose.preprod.yml exec db psql -U tantana -d TANTANA_PREPROD` |
| Depuis DBeaver / IntelliJ | `jdbc:postgresql://localhost:5433/TANTANA_PREPROD`, utilisateur `tantana` |
| Supprimer conteneurs (données conservées) | `docker compose -f docker-compose.preprod.yml down` |
| **Tout remettre à zéro** (⚠ efface la base) | `docker compose -f docker-compose.preprod.yml down -v` |

Après un `down -v`, le prochain `up -d` recrée la base vide, rejoue `01_extensions.sql` puis Flyway : il faut recréer l'admin (§8).

---

## 13. Dépannage

| Symptôme | Cause probable | Solution |
|---|---|---|
| `POSTGRES_PASSWORD manquant dans .env` | `.env` absent ou mal nommé | §5 |
| `app` redémarre en boucle, `Connection refused` | base pas encore prête | vérifier `docker compose ... ps` : `db` doit être `healthy` |
| `password authentication failed for user "tantana"` | mot de passe `.env` modifié **après** la création du volume | le mot de passe n'est appliqué qu'à la création : remettre l'ancien, ou `ALTER ROLE tantana PASSWORD '...'` dans psql, ou `down -v` |
| `Schema-validation: missing column` | entité JPA en avance sur les migrations | ajouter une migration `V<n+1>` |
| `Migration checksum mismatch` | migration existante modifiée | annuler la modification, créer une nouvelle migration |
| Connexion OK sur `localhost` mais pas depuis un autre poste | cookie `Secure` | vérifier `SERVER_SERVLET_SESSION_COOKIE_SECURE=false` ou passer en HTTPS |
| `function crypt does not exist` (création admin) | `pgcrypto` absent (volume créé avant le script init) | `docker compose ... exec db psql -U tantana -d TANTANA_PREPROD -c "CREATE EXTENSION pgcrypto;"` |
| Port 8090 ou 5433 déjà utilisé | autre service local | changer la partie gauche du mapping `ports` |
| Build lent à chaque fois | cache Maven invalidé | ne modifier `pom.xml` que si nécessaire ; l'étape `dependency:go-offline` est mise en cache |

---

## 14. Étapes suivantes (après cette première tentative)

1. Commiter `Dockerfile`, `.dockerignore`, `docker-compose.preprod.yml` et `docker/` (jamais `.env`).
2. Ajouter un proxy HTTPS (Caddy) pour retrouver le cookie `Secure` de la production.
3. Envisager `spring-boot-starter-actuator` (`/actuator/health`) pour un vrai `healthcheck` de l'application.
4. Décliner le même compose pour la production (`docker-compose.prod.yml`, base `TANTANA_PROD`) une fois la préprod validée.
5. Mettre à jour `docs/Documentation_Tantana.xlsx` (`docs/generer_documentation.py`) avec la procédure retenue.
