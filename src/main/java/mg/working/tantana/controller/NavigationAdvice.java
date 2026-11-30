package mg.working.tantana.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import mg.working.tantana.service.InventaireService;
import mg.working.tantana.service.ParametreService;
import mg.working.tantana.service.PlanningService;
import mg.working.tantana.service.ReceptionService;
import mg.working.tantana.service.UtilisateurService;
import mg.working.tantana.service.VenteService;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/** Donnees communes a toutes les pages (sidebar). */
@ControllerAdvice
@RequiredArgsConstructor
public class NavigationAdvice {

    private final ReceptionService receptionService;
    private final InventaireService inventaireService;
    private final VenteService venteService;
    private final UtilisateurService utilisateurService;
    private final ParametreService parametreService;
    private final PlanningService planningService;

    /**
     * TVA a 0 % (PME non assujettie) : les ecrans de vente n'affichent ni TVA ni mentions HT / TTC.
     * tvaApplicable, ht (" HT" ou "") et ttc (" TTC" ou "") servent dans les libelles des pages.
     * Les pages d'une vente precise redefinissent ht / ttc selon le taux de CETTE vente.
     */
    @ModelAttribute
    public void tva(Model model) {
        boolean applicable = parametreService.obtenir().isTvaApplicable();
        model.addAttribute("tvaApplicable", applicable);
        model.addAttribute("ht", applicable ? " HT" : "");
        model.addAttribute("ttc", applicable ? " TTC" : "");
    }

    /** URL courante, pour surligner le lien actif du sidebar. */
    @ModelAttribute("urlCourante")
    public String urlCourante(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    /**
     * Base des liens de pagination : URL courante avec tous ses filtres, sauf « page »,
     * prete a recevoir un numero (ex. /ventes?q=rakoto&statut=VALIDEE&page=).
     * Le fragment commun :: pagination n'a donc pas a connaitre les filtres de chaque liste.
     */
    @ModelAttribute("lienPagination")
    public String lienPagination(HttpServletRequest request) {
        String requete = request.getQueryString();
        String filtres = requete == null ? "" : Arrays.stream(requete.split("&"))
                .filter(p -> !p.isBlank() && !p.equals("page") && !p.startsWith("page="))
                .collect(Collectors.joining("&"));
        return request.getRequestURI() + "?" + (filtres.isEmpty() ? "" : filtres + "&") + "page=";
    }

    /** Nombre de receptions en attente de validation (pastille du sidebar). */
    @ModelAttribute("receptionsAValider")
    public long receptionsAValider(Principal principal) {
        return principal == null ? 0 : receptionService.nombreAValider();
    }

    /** Nom complet de l'utilisateur connecte (sidebar et menu du compte). */
    @ModelAttribute("nomUtilisateur")
    public String nomUtilisateur(Principal principal) {
        if (principal == null) {
            return "";
        }
        return utilisateurService.trouverParUsername(principal.getName())
                .map(u -> u.getNomComplet())
                .orElse(principal.getName());
    }

    /** Initiale de l'avatar (jamais vide, meme sans utilisateur). */
    @ModelAttribute("initialeUtilisateur")
    public String initialeUtilisateur(Principal principal) {
        String nom = nomUtilisateur(principal);
        return nom.isBlank() ? "?" : nom.substring(0, 1).toUpperCase();
    }

    /** « Mardi 25 novembre 2026 » pour la barre du haut. */
    @ModelAttribute("dateDuJour")
    public String dateDuJour() {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRANCE));
        return Character.toUpperCase(date.charAt(0)) + date.substring(1);
    }

    /** Nombre d'inventaires dont le comptage attend la validation (pastille du sidebar). */
    @ModelAttribute("inventairesAValider")
    public long inventairesAValider(Principal principal) {
        return principal == null ? 0 : inventaireService.nombreAValider();
    }

    /** Nombre de ventes en attente de controle (pastille du sidebar). */
    @ModelAttribute("ventesAValider")
    public long ventesAValider(Principal principal) {
        return principal == null ? 0 : venteService.nombreAValider();
    }

    /** Arrivees et livraisons en retard visibles par l'utilisateur (pastille Planning du sidebar). */
    @ModelAttribute("planningRetards")
    public long planningRetards(Authentication authentication) {
        return authentication == null || !authentication.isAuthenticated() ? 0
                : planningService.nombreRetards(PlanningController.roles(authentication));
    }
}
