-- =====================================================================
-- Creation de l'utilisateur PostgreSQL et de la base de production.
-- A executer UNE SEULE FOIS, en superutilisateur (postgres) :
--
--   psql -U postgres -v mdp="MotDePasseFort" -f deploy/sql/01_creer_base.sql
--
-- Le schema n'est PAS cree ici : Flyway l'applique au premier demarrage
-- de l'application (migrations db/migration uniquement en profil prod).
-- =====================================================================

\set ON_ERROR_STOP on

-- Proprietaire de la base, utilise par l'application (jamais "postgres")
CREATE ROLE tantana LOGIN PASSWORD :'mdp';

CREATE DATABASE "TANTANA_PROD"
    OWNER tantana
    ENCODING 'UTF8'
    TEMPLATE template0;

-- Personne d'autre que le proprietaire ne se connecte a la base
REVOKE CONNECT ON DATABASE "TANTANA_PROD" FROM PUBLIC;

-- pgcrypto sert a hacher le mot de passe du premier ADMIN (02_creer_admin.sql)
\connect "TANTANA_PROD"
CREATE EXTENSION IF NOT EXISTS pgcrypto;
