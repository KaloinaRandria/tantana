package mg.working.tantana.entity;

/**
 * Suivi de la livraison d'une vente (seulement si un lieu de livraison est renseigne) :
 * A_LIVRER -> LIVREE (date effective confirmee) ou ANNULEE (retrait sur place finalement).
 * Stocke en base par son id (vente.statut_livraison_id).
 */
public enum StatutLivraison implements ValeurSysteme {
    A_LIVRER(1),
    LIVREE(2),
    ANNULEE(3);

    private final short id;

    StatutLivraison(int id) {
        this.id = (short) id;
    }

    @Override
    public short getId() {
        return id;
    }

    @Override
    public String getTable() {
        return "statut_livraison";
    }

    /** Libelle affiche (table statut_livraison). */
    public String getLibelle() {
        return LibellesSysteme.libelle(this);
    }

    /** Couleur Bootstrap du badge (text-bg-...). */
    public String getCouleur() {
        return LibellesSysteme.couleur(this);
    }
}
