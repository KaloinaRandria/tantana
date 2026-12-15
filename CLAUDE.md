# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Tantana : application de gestion commerciale (achats, réceptions, stock, ventes, inventaires) pour une PME malgache. Spring Boot 4.2 / Java 17, rendu serveur Thymeleaf, PostgreSQL + Flyway, packagée en `war`. Le code, les commentaires, les messages et l'UI sont **en français** (identifiants sans accents) — garder cette convention.

## Commandes

```powershell
./mvnw.cmd spring-boot:run                      # profil dev par défaut -> http://localhost:8080/tantana
./mvnw.cmd -DskipTests package                  # construit target/tantana.war (sans secrets ni donnees dev)
./mvnw.cmd test                                 # tests (contextLoads : nécessite PostgreSQL)
./mvnw.cmd test -Dtest=TantanaApplicationTests  # un seul test (ajouter #methode pour une méthode)
```

Lancement pour vérification (configurations de `.claude/launch.json`, à démarrer avec `preview_start`) :
- `tantana-test` : profils `dev,test`, port 8081, base `TANTANA_TEST` (utilisateurs seuls, aucune donnée métier).
- `tantana-verif` : profil `dev`, port 8083, base `TANTANA_DEV_VERIF` (données de dev + simulation).

Pas de linter configuré. La seule suite de tests est `TantanaApplicationTests` (chargement du contexte).

## Configuration et profils

- `application.properties` : context-path `/tantana`, `ddl-auto=validate` (le schéma est **uniquement** géré par Flyway), `open-in-view=false`, import optionnel de `application-secret.properties` (hors git ; modèle : `application-secret.properties.example`). Les variables d'environnement `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` priment.
- `dev` (`application-dev.properties`, hors git) : base `TANTANA_UAT`, Flyway charge `db/migration` + `db/dev`.
- `test` : base `TANTANA_TEST`, Flyway charge `db/migration` + `db/test`.
- `prod` : tout vient de l'environnement, `flyway.clean-disabled`, cache Thymeleaf.

## Déploiement (Docker uniquement)

Guide : `deploy/DEPLOIEMENT_DOCKER_PREPROD.md` ; pile `docker-compose.preprod.yml` (`db`, `app`, `sauvegarde`). Le service `sauvegarde` exécute `docker/sauvegarde/sauvegarder.sh` : `pg_dump` chaque vendredi à 20 h dans `docker-data/backups`, 12 semaines conservées, rattrapage au démarrage. Garder la même version de PostgreSQL pour `db` et `sauvegarde`.

Production chez le client (PC Windows + Docker Desktop, réseau local, sans code source) : guide `deploy/DEPLOIEMENT_DOCKER_PROD.md`, pile `docker-compose.prod.yml` (base `TANTANA_PROD`, sauvegarde quotidienne à 17 h). `deploy/prod/preparer_livraison.sh <version>` construit les images `linux/amd64` et `livraison/tantana-<version>.zip` ; `deploy/prod/installer.ps1` (texte sans accents, PowerShell 5.1) sert à l'installation et aux mises à jour, et doit rester relançable.

## Base de données (Flyway)

- `db/migration/V<n>__*.sql` : migrations versionnées. Toute modification de schéma = nouvelle migration `V<n+1>` ; ne jamais éditer une migration déjà appliquée.
- `db/dev/R__donnees_test.sql`, `R__simulation_activite.sql` : données de dev (répétables). `db/test/R__utilisateurs_test.sql` : comptes de test. Les scripts dev résolvent les identifiants de référentiel avec `pg_temp.ref('table', 'CODE')`.

## Architecture

Packages par couche sous `mg.working.tantana` : `entity` (+ `entity/conversion`), `repository`, `service`, `controller`, `dto`, `exception`, `securite`. Toute nouvelle classe va dans le package de sa couche.

### Référentiels : jamais d'enum en texte
- **Valeurs système** (statuts, types qui pilotent le code) : enum Java implémentant `ValeurSysteme` avec un id `short` figé, stocké en colonne `SMALLINT` via un `Convertisseur*` (`@Converter(autoApply = true)`, base `ConvertisseurValeurSysteme`). Libellé / couleur / description viennent des tables `statut_*` / `type_*`, mis en cache dans `LibellesSysteme` (chargé par `ReferentielSystemeService`). Ne jamais utiliser `@Enumerated(STRING)`. Nouvelle valeur système = enum + convertisseur + table de référence + onglet.
- **Listes métier modifiables** (unité, mode de paiement, motif d'écart, type de frais, devise) : entités héritant de `ReferentielModifiable` (code figé, libellé unique, désactivation plutôt que suppression). Les comportements passent par des drapeaux en base (`reference_obligatoire`, `monnaie_locale`…), jamais par un test sur un code (`'ESPECES'`, `'MGA'`).
- Écran unique : `/admin/referentiels?onglet=...` (`ReferentielController`).
- `@EntityGraph` en `EntityGraphType.LOAD`, sinon les associations EAGER deviennent des proxys et lèvent `LazyInitializationException` dans les vues (open-in-view est désactivé).

### Règles métier transverses
- **Maker / checker** : réceptions, ventes hors plafond et inventaires passent par un statut `A_VALIDER` ; le validateur doit être une autre personne que le saisisseur. Le stock ne bouge qu'à la validation.
- **Stock** : toutes les entrées/sorties passent par `StockService` (méthodes en `Propagation.MANDATORY`, appelées depuis la transaction du document) qui crée un `MouvementStock`. Valorisation en Ariary (MGA) au CMUP ; CMUP d'achat et CMUP de revient sont suivis séparément (revient = achat × taux + frais transitaire répartis au prorata de la valeur, `RepartitionFrais`). Les articles d'un inventaire ouvert sont gelés.
- **Numérotation** : `NumerotationService.prochainNumero(prefixe, date)` (CA, BR, FV, AV, INV… → `FV-2026-0001`), également `MANDATORY` ; le numéro de facture n'est attribué qu'à la validation.
- **TVA** : paramètre global (`ParametreService`) ; `NavigationAdvice` expose `tvaApplicable`, `ht`, `ttc` à toutes les vues, ainsi que les pastilles « à valider » du sidebar et `lienPagination`.
- **Erreurs** : les services lèvent `RegleMetierException` (champ optionnel), `DoublonException`, `ElementIntrouvableException` ; chaque contrôleur les attrape lui-même (pas de `@ControllerAdvice` d'erreur) et les convertit en `erreurs.rejectValue(...)` ou en flash `erreur` / `succes`.

### Sécurité
`SecurityConfig` : accès par préfixe d'URL et par rôle (ADMIN, ACHETEUR, VENDEUR, GESTIONNAIRE_STOCK, MAKER, CHECKER ; utilisateur ↔ rôles en ManyToMany), complété par `@PreAuthorize` sur les services. `ChangementMotDePasseInterceptor` force le changement du mot de passe temporaire à la connexion (l'ADMIN ne choisit jamais le mot de passe). Utilisateurs désactivés, jamais supprimés.

### Vues (Thymeleaf)
- `layout.html` (thymeleaf-layout-dialect) + `fragments/commun.html` (`alertes`, `filtres`, `pagination`, `periode`, `badgeStatut`, `boutonStatut`).
- Nommage : `templates/<module>/<entite>-liste.html`, `-saisie.html` (formulaire), `-fiche.html` (détail) ; pages spéciales préfixées de la même façon (`stock-mouvements`, `inventaire-impression`…).
- Assets en webjars locaux (Bootstrap 5.3, Bootstrap Icons, Tom Select, Chart.js 4.4, Inter) — aucun CDN. Couleurs uniquement via les variables `--tt-*` de `static/css/app.css` (mode clair / sombre, `theme.js`).
- Confirmations : jamais `confirm()` / `alert()`. Utiliser le modal commun via `data-confirmation`, `data-confirmation-titre`, `data-confirmation-bouton`, `data-confirmation-style` sur le `<form>` (`confirmation.js`, chargé avant `loader.js`). `loader.js` ajoute automatiquement un indicateur sur les boutons d'envoi et `a.btn` ; exclure avec `data-sans-loader`.
- Exports : PDF via OpenPDF (`FactureService`), Excel via Apache POI.

## Documentation

`docs/Documentation_Tantana.xlsx` est générée par `docs/generer_documentation.py` (openpyxl) : `python docs/generer_documentation.py docs/Documentation_Tantana.xlsx`. La mettre à jour quand une règle métier change.
