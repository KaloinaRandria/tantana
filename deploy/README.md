# Déploiement de Tantana en production locale (Windows)

L'application tourne comme **service Windows** (WinSW) : `java -jar tantana.war` avec le profil `prod`.
Le war embarque Tomcat 11 : aucun serveur d'applications à installer.

## Contenu du dossier

| Fichier | Rôle |
|---|---|
| `tantana-service.xml.exemple` | Modèle de configuration du service (variables d'environnement, mémoire, redémarrage automatique) |
| `sql/01_creer_base.sql` | Crée l'utilisateur PostgreSQL `tantana` et la base `TANTANA_PROD` (une seule fois) |
| `sql/02_creer_admin.sql` | Crée le premier compte `admin` avec un mot de passe provisoire |
| `installer.ps1` | Première installation du service |
| `mettre-a-jour.ps1` | Sauvegarde, remplacement du war et redémarrage |
| `sauvegarder.ps1` | Sauvegarde `pg_dump` avec rotation (tâche planifiée) |

## Prérequis sur le serveur

- **Java 17+** dans le PATH (`java -version`).
- **PostgreSQL** (15 ou plus récent) ; ajouter `C:\Program Files\PostgreSQL\<version>\bin` au PATH pour `psql` / `pg_dump`.
- **WinSW** : télécharger `WinSW-x64.exe` depuis les releases GitHub du projet winsw/winsw.

## Première installation

Toutes les commandes se lancent depuis la racine du projet, dans un PowerShell **administrateur**.

1. **Construire le war** à partir d'un état commité (idéalement tagué) :
   ```powershell
   ./mvnw.cmd clean package -DskipTests
   ```
   Le fichier produit est `target/tantana.war`. Il n'embarque ni `application-secret.properties`, ni `application-dev.properties`, ni les données `db/dev` et `db/test` (voir `maven-war-plugin` dans le `pom.xml`).

2. **Créer la base** (choisir un vrai mot de passe) :
   ```powershell
   psql -U postgres -v mdp="kaloina1501" -f deploy/sql/01_creer_base.sql
   ```

3. **Préparer le dossier** `C:\tantana`. Ce premier passage crée `tantana-service.xml` puis s'arrête :
   ```powershell
   powershell -ExecutionPolicy Bypass -File deploy\installer.ps1 -WinSW "$env:USERPROFILE\Downloads\winsw\WinSW-x64.exe"
   ```
   Renseigner `DB_PASSWORD` dans `C:\tantana\tantana-service.xml`. Décommenter `<depend>` avec le nom du service PostgreSQL (`Get-Service postgresql*`).

4. **Installer et démarrer le service** (même commande, second passage). Au premier démarrage, Flyway crée tout le schéma.

5. **Créer le premier ADMIN** :
   ```powershell
   psql -U postgres -d TANTANA_PROD -v mdp="tantana" -v email="admin@tantana.mg" -f deploy/sql/02_creer_admin.sql
   ```
   Se connecter sur `http://localhost:8080/tantana` avec `admin` : le changement de mot de passe est imposé. L'admin crée ensuite les autres comptes et saisit les référentiels et paramètres (TVA…) depuis l'application.

## Accès depuis les autres postes

- Ouvrir le port :
  ```powershell
  New-NetFirewallRule -DisplayName "Tantana" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow -Profile Private
  ```
- Le profil prod impose un cookie de session `Secure`. En HTTP simple, la connexion échoue depuis un autre poste (seul `localhost` est toléré par les navigateurs). Deux options :
  - **recommandé** : un proxy HTTPS devant l'application (par exemple Caddy, `reverse_proxy localhost:8080`) ;
  - sur un réseau local de confiance uniquement : décommenter `SERVER_SERVLET_SESSION_COOKIE_SECURE=false` dans `tantana-service.xml`, puis `Restart-Service tantana`.
- Les utilisateurs accèdent à `http://<nom-ou-IP-du-serveur>:8080/tantana`. Donner une IP fixe au serveur (réservation DHCP sur la box ou le routeur).

## Sauvegardes

1. Créer `%APPDATA%\postgresql\pgpass.conf` pour le compte qui exécute la sauvegarde :
   ```
   localhost:5432:TANTANA_PROD:tantana:MotDePasseFort
   ```
2. Tester la sauvegarde :
   ```powershell
   powershell -ExecutionPolicy Bypass -File C:\tantana\sauvegarder.ps1
   ```
3. La planifier tous les jours à 20 h (sous ce même compte) :
   ```powershell
   $action = New-ScheduledTaskAction -Execute powershell.exe -Argument '-ExecutionPolicy Bypass -File C:\tantana\sauvegarder.ps1'
   Register-ScheduledTask -TaskName 'Tantana - sauvegarde' -Action $action -Trigger (New-ScheduledTaskTrigger -Daily -At 20:00)
   ```
4. Copier régulièrement `C:\tantana\backups` **hors de la machine**, et tester une restauration au moins une fois :
   ```powershell
   pg_restore -U tantana -d TANTANA_PROD --clean --if-exists C:\tantana\backups\TANTANA_PROD_<date>.dump
   ```

## Mise à jour

```powershell
./mvnw.cmd clean package -DskipTests
```
```powershell
powershell -ExecutionPolicy Bypass -File deploy\mettre-a-jour.ps1
```
Le script sauvegarde la base, garde l'ancien war (`tantana.war.precedent`), redémarre le service et vérifie que l'application répond.
Flyway applique les nouvelles migrations au démarrage. Ne jamais modifier une migration déjà appliquée : le démarrage serait refusé.

## Exploitation courante

| Action | Commande |
|---|---|
| État / arrêt / démarrage | `Get-Service tantana`, `Stop-Service tantana`, `Start-Service tantana` |
| Logs applicatifs | `Get-Content C:\tantana\logs\tantana.log -Tail 100 -Wait` |
| Désinstaller le service | `C:\tantana\tantana-service.exe uninstall` |
