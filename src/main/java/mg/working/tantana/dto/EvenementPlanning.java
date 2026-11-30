package mg.working.tantana.dto;

import java.time.LocalDate;

/**
 * Un evenement du planning (arrivee de commande, livraison de vente, inventaire).
 *
 * @param lien     URL de la fiche, ou null si l'utilisateur n'y a pas acces
 * @param enRetard date depassee alors que l'operation est encore attendue
 * @param termine  operation faite (commande recue, vente livree, inventaire valide) : affichee en retrait
 */
public record EvenementPlanning(
        Type type,
        LocalDate date,
        String titre,
        String detail,
        String statutLibelle,
        String statutCouleur,
        String lien,
        boolean enRetard,
        boolean termine) {

    /** Titre sans l'annee (CA-2026-0012 -> CA-0012) : tient dans une case du calendrier mensuel. */
    public String getTitreCourt() {
        return titre.replaceFirst("^([A-Z]+)-\\d{4}-", "$1-");
    }

    /** Categorie d'evenement : sert aux filtres, aux couleurs et aux icones (jamais stockee en base). */
    public enum Type {
        ARRIVEE("arrivees", "Arrivées de commandes", "bi-box-arrow-in-down"),
        LIVRAISON("livraisons", "Livraisons de ventes", "bi-truck"),
        INVENTAIRE("inventaires", "Inventaires", "bi-clipboard-check");

        private final String code;
        private final String libelle;
        private final String icone;

        Type(String code, String libelle, String icone) {
            this.code = code;
            this.libelle = libelle;
            this.icone = icone;
        }

        public String getCode() {
            return code;
        }

        public String getLibelle() {
            return libelle;
        }

        public String getIcone() {
            return icone;
        }

        /** Classe CSS de couleur (planning-arrivee, planning-livraison, planning-inventaire). */
        public String getClasse() {
            return "planning-" + name().toLowerCase();
        }
    }
}
