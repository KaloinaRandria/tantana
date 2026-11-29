-- =====================================================================
-- V15 : suivi des livraisons de vente (menu Planning)
--
-- Une vente avec un lieu de livraison a une date prevue et un statut de livraison :
--   A_LIVRER -> LIVREE (date effective + utilisateur qui confirme)
--   A_LIVRER -> ANNULEE (le client retire finalement sur place)
-- Sans lieu de livraison : aucun suivi (colonnes NULL).
-- =====================================================================

CREATE TABLE statut_livraison (
    id      SMALLINT    PRIMARY KEY,
    code    VARCHAR(30) NOT NULL UNIQUE,
    libelle VARCHAR(60) NOT NULL,
    couleur VARCHAR(20) NOT NULL
);
INSERT INTO statut_livraison (id, code, libelle, couleur) VALUES
    (1, 'A_LIVRER', 'À livrer', 'warning'),
    (2, 'LIVREE',   'Livrée',   'success'),
    (3, 'ANNULEE',  'Annulée',  'secondary');

ALTER TABLE vente
    ADD COLUMN date_livraison_prevue    DATE,
    ADD COLUMN statut_livraison_id      SMALLINT REFERENCES statut_livraison (id),
    ADD COLUMN date_livraison_effective DATE,
    ADD COLUMN livraison_confirmee_par_id BIGINT REFERENCES utilisateur (id);

-- Ventes existantes avec un lieu : les factures sont considerees comme deja livrees
-- le jour de la vente ; les brouillons et ventes en controle restent a livrer.
UPDATE vente
SET date_livraison_prevue    = date_vente,
    statut_livraison_id      = CASE WHEN statut_id = 3 THEN 2 ELSE 1 END,
    date_livraison_effective = CASE WHEN statut_id = 3 THEN date_vente END
WHERE lieu_livraison IS NOT NULL;

ALTER TABLE vente
    -- suivi present <=> lieu de livraison renseigne
    ADD CONSTRAINT ck_vente_livraison_suivi
        CHECK ((lieu_livraison IS NULL) = (statut_livraison_id IS NULL)),
    ADD CONSTRAINT ck_vente_livraison_date_prevue
        CHECK (statut_livraison_id IS NULL OR date_livraison_prevue IS NOT NULL),
    -- date effective <=> livree
    ADD CONSTRAINT ck_vente_livraison_effective
        CHECK ((statut_livraison_id IS NOT DISTINCT FROM 2) = (date_livraison_effective IS NOT NULL));

-- Planning : recherche des livraisons et des arrivages par date
CREATE INDEX ix_vente_livraison ON vente (statut_livraison_id, date_livraison_prevue)
    WHERE statut_livraison_id IS NOT NULL;
CREATE INDEX ix_commande_achat_arrivee ON commande_achat (date_arrivee_prevue);
