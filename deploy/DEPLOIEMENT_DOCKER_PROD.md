# Déploiement de Tantana en PRODUCTION chez le client (Windows + Docker Desktop)

Un seul PC Windows sert de serveur : il fait tourner l'application, PostgreSQL et les sauvegardes dans Docker. Les autres postes du réseau local n'ont besoin que d'un navigateur. Ni Java, ni Maven, ni PostgreSQL, ni code source chez le client, et aucun accès Internet une fois Docker Desktop installé.

| Élément | Valeur |
|---|---|
| Adresse | `http://<IP-du-serveur>:8080/tantana` |
| Base | `TANTANA_PROD`, volume Docker `tantana_prod_pgdata`, non exposée sur le réseau |
| Sauvegarde | chaque jour à 17 h dans `docker-data\backups`, 12 semaines conservées |
| Secrets | `.env`, créé à l'installation |

---

## 1. Préparer le paquet (sur le poste de développement)

Committer, lancer Docker, puis :

```bash
./deploy/prod/preparer_livraison.sh 1.0.0
```

Résultat : `livraison/tantana-1.0.0.zip` (environ 370 Mo), à copier sur clé USB. Les images sont construites pour un PC Intel / AMD (`linux/amd64`), même depuis un Mac. Marquer la version livrée :

```bash
git tag v1.0.0
```

---

## 2. Préparer le serveur du client

- Windows 10 ou 11 **64 bits**, à jour. **Windows Server n'est pas pris en charge par Docker Desktop.**
- Virtualisation activée dans le BIOS (Gestionnaire des tâches → Performance → Processeur), 8 Go de RAM ou plus, 20 Go libres.
- Licence : Docker Desktop est payant pour les entreprises d'au moins 250 employés ou 10 M$ de chiffre d'affaires annuel.

Dans PowerShell **administrateur**, installer WSL 2 puis redémarrer :

```powershell
wsl --install --no-distribution
```

Installer ensuite Docker Desktop (site officiel docker.com) avec l'option WSL 2, puis activer **Settings → General → Start Docker Desktop when you sign in**.

Empêcher la mise en veille :

```powershell
powercfg /change standby-timeout-ac 0
```

Ouvrir le port au réseau local uniquement :

```powershell
New-NetFirewallRule -DisplayName "Tantana" -Direction Inbound -Protocol TCP -LocalPort 8080 -RemoteAddress LocalSubnet -Action Allow
```

Donner une **IP fixe** au serveur (réservation DHCP sur la box, de préférence).

> ⚠ Docker Desktop ne démarre qu'**après l'ouverture de la session Windows**. Après une coupure ou un redémarrage, quelqu'un doit ouvrir la session du serveur (elle peut ensuite être verrouillée, mais pas fermée). Un onduleur limite ces arrêts.

---

## 3. Installer

1. Décompresser le paquet et renommer le dossier en `C:\Tantana`. Il doit contenir directement `docker-compose.yml`.
2. Docker Desktop ouvert, dans PowerShell :

```powershell
cd C:\Tantana
```

```powershell
powershell -ExecutionPolicy Bypass -File .\installer.ps1 -EmailAdmin "admin@entreprise.mg"
```

Le script crée `.env` avec un mot de passe aléatoire, charge les images, démarre la pile et crée le compte `admin`. **Noter le mot de passe provisoire affiché à la fin** : il n'est montré qu'une fois et son changement est imposé à la première connexion.

3. **Copier `.env` en lieu sûr, hors du serveur.**
4. Se connecter, créer les comptes (au moins un MAKER et un CHECKER distincts), puis régler les référentiels et la TVA.

### Contrôles avant de partir

- [ ] Connexion depuis **un autre poste** : `http://<IP-du-serveur>:8080/tantana`.
- [ ] `docker compose ps` : les trois services sont `healthy`.
- [ ] Un fichier `.dump` est présent dans `docker-data\backups`.
- [ ] Redémarrer le PC, ouvrir la session : l'application revient seule.
- [ ] Copie des sauvegardes sur disque externe active (§5).

---

## 4. Mettre à jour

1. Préparer le nouveau paquet (§1) avec un **nouveau numéro de version**.
2. Copier le **contenu** de son dossier dans `C:\Tantana` en remplaçant les fichiers. `.env` et `docker-data` ne sont pas dans le paquet : ils sont conservés.
3. Supprimer l'ancien `images\tantana-<ancienne version>.tar`, puis relancer :

```powershell
powershell -ExecutionPolicy Bypass -File .\installer.ps1
```

Une sauvegarde est faite avant le changement ; si elle échoue, l'application n'est pas modifiée. Flyway applique ensuite les nouvelles migrations. Pour revenir en arrière : remettre l'ancien `docker-compose.yml`, puis restaurer cette sauvegarde (§6), car l'ancienne version peut refuser le nouveau schéma.

---

## 5. Sauvegardes

Automatiques chaque jour à 17 h. Si le PC était éteint, la sauvegarde est rattrapée au démarrage. Chaque fichier est relu en entier avant d'être conservé. Les réglages sont dans `.env` ; après modification : `docker compose up -d`.

Sauvegarde immédiate :

```powershell
docker compose exec -T sauvegarde bash /opt/sauvegarde/sauvegarder.sh maintenant
```

Journal :

```powershell
Get-Content docker-data\backups\sauvegarde.log -Tail 20
```

### Copie sur un disque externe (indispensable en production)

Sans elle, une panne du disque emporte la base **et** ses sauvegardes. Avec un disque branché en `E:` :

```powershell
New-Item -ItemType Directory -Force E:\Tantana; New-Item -ItemType File -Force E:\Tantana\.tantana-copie
```

Dans `.env`, activer la ligne `SAUVEGARDE_COPIE_DIR=E:/Tantana` (barres `/`), puis :

```powershell
docker compose up -d sauvegarde
```

Le disque doit rester branché : s'il est absent au démarrage, le service `sauvegarde` peut ne pas démarrer du tout. Vérifier chaque semaine que `docker compose ps` l'indique `healthy`. Après avoir rebranché le disque : `docker compose restart sauvegarde`.

Les sauvegardes ne sont pas chiffrées et contiennent toutes les données : en réserver l'accès.

---

## 6. Restaurer

⚠ Remplace **toutes** les données actuelles. Si la base est encore lisible, faire d'abord une sauvegarde immédiate (§5). Le fichier doit se trouver dans `docker-data\backups`.

```powershell
docker compose stop app
```

```powershell
docker compose exec -T db dropdb -U tantana --force TANTANA_PROD
```

```powershell
docker compose exec -T db createdb -U tantana TANTANA_PROD
```

```powershell
docker compose exec -T sauvegarde pg_restore -d TANTANA_PROD --exit-on-error /sauvegardes/TANTANA_PROD_AAAAMMJJ_HHMMSS.dump
```

```powershell
docker compose up -d --wait app
```

**Serveur perdu** : sur le nouveau PC, suivre le §2, décompresser le paquet de la même version, y remettre le `.env` conservé, lancer `installer.ps1`, copier le `.dump` dans `docker-data\backups`, puis restaurer.

---

## 7. Exploitation et dépannage

À lancer depuis `C:\Tantana` :

| Action | Commande |
|---|---|
| État | `docker compose ps` |
| Journal de l'application | `docker compose logs --tail 100 app` |
| Arrêter / redémarrer (données conservées) | `docker compose stop` / `docker compose start` |

> ⛔ Ne jamais lancer `docker compose down -v`, ni « Clean / Purge data » ou « Reset to factory defaults » dans Docker Desktop, ni le désinstaller sans sauvegarde : cela **efface la base**.

| Symptôme | Solution |
|---|---|
| « Docker ne répond pas » | ouvrir Docker Desktop, attendre *Engine running* |
| Docker Desktop refuse de démarrer | virtualisation désactivée dans le BIOS, ou `wsl --update` |
| Accessible sur le serveur, pas depuis les autres postes | règle de pare-feu (§2), IP du serveur, même réseau |
| Port 8080 déjà utilisé | changer `PORT_HTTP` dans `.env` et le port de la règle de pare-feu, puis `docker compose up -d` |
| `password authentication failed` | `.env` modifié après l'installation : remettre l'original |
| Mot de passe provisoire perdu avant la première connexion | aucune donnée saisie : `docker compose down -v`, puis relancer l'installation |

### Sécurité

L'accès se fait en HTTP : sur le réseau local, les mots de passe circulent en clair. C'est acceptable sur un réseau filaire maîtrisé ; sur un Wi-Fi partagé, l'isoler ou placer un proxy HTTPS devant l'application et retirer `SERVER_SERVLET_SESSION_COOKIE_SECURE`. Ne jamais ouvrir le port 8080 sur Internet (redirection de la box).
