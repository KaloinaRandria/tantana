package mg.working.tantana.service;

import lombok.RequiredArgsConstructor;
import mg.working.tantana.dto.EvenementPlanning;
import mg.working.tantana.dto.EvenementPlanning.Type;
import mg.working.tantana.dto.Planning;
import mg.working.tantana.dto.Planning.Jour;
import mg.working.tantana.dto.Planning.Vue;
import mg.working.tantana.entity.CommandeAchat;
import mg.working.tantana.entity.Inventaire;
import mg.working.tantana.entity.StatutCommande;
import mg.working.tantana.entity.StatutInventaire;
import mg.working.tantana.entity.StatutLivraison;
import mg.working.tantana.entity.StatutVente;
import mg.working.tantana.entity.Vente;
import mg.working.tantana.repository.CommandeAchatRepository;
import mg.working.tantana.repository.InventaireRepository;
import mg.working.tantana.repository.VenteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Planning : arrivees de commandes, livraisons de ventes et inventaires sur un calendrier.
 * Chaque utilisateur ne voit que les modules de ses roles ; le lien vers la fiche n'est donne
 * que si les regles d'acces (SecurityConfig) l'autorisent.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlanningService {

    private static final Locale FR = Locale.FRANCE;
    private static final DateTimeFormatter MOIS = DateTimeFormatter.ofPattern("MMMM yyyy", FR);
    private static final DateTimeFormatter JOUR_MOIS = DateTimeFormatter.ofPattern("d MMM", FR);
    private static final DateTimeFormatter JOUR_MOIS_AN = DateTimeFormatter.ofPattern("d MMM yyyy", FR);

    private static final List<StatutCommande> COMMANDES_EXCLUES = List.of(StatutCommande.BROUILLON, StatutCommande.ANNULEE);
    private static final List<StatutCommande> COMMANDES_ATTENDUES = List.of(StatutCommande.COMMANDEE, StatutCommande.PARTIELLEMENT_RECUE);
    /** Brouillons exclus : la vente n'est pas encore engagee. */
    private static final List<StatutVente> VENTES_ENGAGEES = List.of(StatutVente.A_VALIDER, StatutVente.VALIDEE);
    private static final List<StatutLivraison> LIVRAISONS_AFFICHEES = List.of(StatutLivraison.A_LIVRER, StatutLivraison.LIVREE);

    // Roles qui voient chaque type d'evenement, et roles qui peuvent ouvrir la fiche (cf. SecurityConfig)
    private static final Map<Type, Set<String>> VISIBLE = Map.of(
            Type.ARRIVEE, Set.of("ADMIN", "ACHETEUR", "GESTIONNAIRE_STOCK"),
            Type.LIVRAISON, Set.of("ADMIN", "VENDEUR"),
            Type.INVENTAIRE, Set.of("ADMIN", "GESTIONNAIRE_STOCK", "CHECKER", "ACHETEUR"));
    private static final Map<Type, Set<String>> FICHE = Map.of(
            Type.ARRIVEE, Set.of("ADMIN", "ACHETEUR"),
            Type.LIVRAISON, Set.of("ADMIN", "VENDEUR"),
            Type.INVENTAIRE, Set.of("ADMIN", "GESTIONNAIRE_STOCK", "CHECKER", "ACHETEUR"));

    private final CommandeAchatRepository commandeRepository;
    private final VenteRepository venteRepository;
    private final InventaireRepository inventaireRepository;

    /** Types d'evenement visibles avec ces roles (sans prefixe ROLE_), dans l'ordre d'affichage. */
    public List<Type> typesVisibles(Collection<String> roles) {
        return EnumSet.allOf(Type.class).stream()
                .filter(t -> VISIBLE.get(t).stream().anyMatch(roles::contains))
                .toList();
    }

    /**
     * @param reference jour de reference (le mois ou la semaine qui le contient)
     * @param demandes  types coches dans les filtres ; vide = tous les types visibles
     */
    public Planning planning(Vue vue, LocalDate reference, Collection<Type> demandes, Collection<String> roles) {
        LocalDate aujourdhui = LocalDate.now();
        List<Type> visibles = typesVisibles(roles);
        Set<Type> actifs = EnumSet.noneOf(Type.class);
        visibles.stream().filter(t -> demandes.isEmpty() || demandes.contains(t)).forEach(actifs::add);
        if (actifs.isEmpty()) {
            actifs.addAll(visibles);
        }

        // Periode affichee et grille (toujours des semaines completes du lundi au dimanche)
        LocalDate du;
        LocalDate au;
        LocalDate debutGrille;
        LocalDate finGrille;
        String titre;
        LocalDate precedent;
        LocalDate suivant;
        if (vue == Vue.SEMAINE) {
            du = reference.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            au = du.plusDays(6);
            debutGrille = du;
            finGrille = au;
            titre = "Semaine du " + du.format(du.getYear() == au.getYear() ? JOUR_MOIS : JOUR_MOIS_AN)
                    + " au " + au.format(JOUR_MOIS_AN);
            precedent = du.minusWeeks(1);
            suivant = du.plusWeeks(1);
        } else {
            YearMonth mois = YearMonth.from(reference);
            du = mois.atDay(1);
            au = mois.atEndOfMonth();
            debutGrille = du.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            finGrille = au.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            titre = majuscule(du.format(MOIS));
            precedent = du.minusMonths(1);
            suivant = du.plusMonths(1);
        }

        Set<String> r = Set.copyOf(roles);
        // la grille deborde sur les mois voisins : on charge toute la grille pour remplir ces cases
        List<EvenementPlanning> evenements = evenements(debutGrille, finGrille, actifs, r);
        Map<LocalDate, List<EvenementPlanning>> parJour = evenements.stream()
                .collect(Collectors.groupingBy(EvenementPlanning::date, TreeMap::new, Collectors.toList()));

        List<List<Jour>> semaines = new ArrayList<>();
        List<Jour> joursActifs = new ArrayList<>();
        for (LocalDate lundi = debutGrille; !lundi.isAfter(finGrille); lundi = lundi.plusWeeks(1)) {
            List<Jour> semaine = new ArrayList<>(7);
            for (int i = 0; i < 7; i++) {
                LocalDate d = lundi.plusDays(i);
                boolean dansLaPeriode = !d.isBefore(du) && !d.isAfter(au);
                Jour jour = new Jour(d, dansLaPeriode, d.equals(aujourdhui), parJour.getOrDefault(d, List.of()));
                semaine.add(jour);
                if (dansLaPeriode && !jour.evenements().isEmpty()) {
                    joursActifs.add(jour);
                }
            }
            semaines.add(semaine);
        }

        Map<Type, Integer> totaux = new EnumMap<>(Type.class);
        visibles.forEach(t -> totaux.put(t, 0));
        evenements.stream().filter(e -> !e.date().isBefore(du) && !e.date().isAfter(au))
                .forEach(e -> totaux.merge(e.type(), 1, Integer::sum));

        // Aujourd'hui : deja dans la grille si la periode le contient, sinon une requete d'un jour
        boolean aujourdhuiDansLaGrille = !aujourdhui.isBefore(debutGrille) && !aujourdhui.isAfter(finGrille);
        List<EvenementPlanning> duJour = aujourdhuiDansLaGrille
                ? parJour.getOrDefault(aujourdhui, List.of())
                : evenements(aujourdhui, aujourdhui, actifs, r);

        return new Planning(vue, reference, du, au, titre, precedent, suivant, visibles, actifs,
                semaines, joursActifs, retards(actifs, r), duJour, totaux);
    }

    /** Nombre d'operations en retard visibles avec ces roles (pastille du menu). */
    public long nombreRetards(Collection<String> roles) {
        List<Type> visibles = typesVisibles(roles);
        LocalDate jour = LocalDate.now();
        long n = 0;
        if (visibles.contains(Type.ARRIVEE)) {
            n += commandeRepository.nombreArriveesEnRetard(jour, COMMANDES_ATTENDUES);
        }
        if (visibles.contains(Type.LIVRAISON)) {
            n += venteRepository.nombreLivraisonsEnRetard(jour, VENTES_ENGAGEES, StatutLivraison.A_LIVRER);
        }
        return n;
    }

    // ===================== Construction des evenements =====================

    private List<EvenementPlanning> evenements(LocalDate du, LocalDate au, Set<Type> types, Set<String> roles) {
        List<EvenementPlanning> liste = new ArrayList<>();
        if (types.contains(Type.ARRIVEE)) {
            boolean lien = autorise(Type.ARRIVEE, roles);
            commandeRepository.arriveesPrevues(du, au, COMMANDES_EXCLUES).forEach(c -> liste.add(arrivee(c, lien)));
        }
        if (types.contains(Type.LIVRAISON)) {
            boolean lien = autorise(Type.LIVRAISON, roles);
            venteRepository.livraisons(du, au, VENTES_ENGAGEES, LIVRAISONS_AFFICHEES).forEach(v -> liste.add(livraison(v, lien)));
        }
        if (types.contains(Type.INVENTAIRE)) {
            boolean lien = autorise(Type.INVENTAIRE, roles);
            inventaireRepository.planifies(du, au, StatutInventaire.ANNULE).forEach(i -> liste.add(inventaire(i, lien)));
        }
        // dans une journee : retards d'abord, puis a faire, puis termines
        liste.sort(Comparator.comparing(EvenementPlanning::date)
                .thenComparing(e -> !e.enRetard())
                .thenComparing(EvenementPlanning::termine)
                .thenComparing(EvenementPlanning::type)
                .thenComparing(EvenementPlanning::titre));
        return liste;
    }

    private List<EvenementPlanning> retards(Set<Type> types, Set<String> roles) {
        LocalDate jour = LocalDate.now();
        List<EvenementPlanning> liste = new ArrayList<>();
        if (types.contains(Type.ARRIVEE)) {
            boolean lien = autorise(Type.ARRIVEE, roles);
            commandeRepository.arriveesEnRetard(jour, COMMANDES_ATTENDUES).forEach(c -> liste.add(arrivee(c, lien)));
        }
        if (types.contains(Type.LIVRAISON)) {
            boolean lien = autorise(Type.LIVRAISON, roles);
            venteRepository.livraisonsEnRetard(jour, VENTES_ENGAGEES, StatutLivraison.A_LIVRER)
                    .forEach(v -> liste.add(livraison(v, lien)));
        }
        liste.sort(Comparator.comparing(EvenementPlanning::date).thenComparing(EvenementPlanning::titre));
        return liste;
    }

    private EvenementPlanning arrivee(CommandeAchat c, boolean lien) {
        boolean termine = c.getStatut() == StatutCommande.RECUE || c.getStatut() == StatutCommande.CLOTUREE;
        return new EvenementPlanning(Type.ARRIVEE, c.getDateArriveePrevue(), c.getNumero(), c.getFournisseur().getNom(),
                c.getStatut().getLibelle(), c.getStatut().getCouleur(),
                lien ? "/achats/commandes/" + c.getId() : null, c.isEnRetard(), termine);
    }

    private EvenementPlanning livraison(Vente v, boolean lien) {
        boolean livree = v.getStatutLivraison() == StatutLivraison.LIVREE;
        LocalDate date = livree ? v.getDateLivraisonEffective() : v.getDateLivraisonPrevue();
        String detail = v.getClient().getNom() + " · " + v.getLieuLivraison();
        String statut = v.getStatut() == StatutVente.A_VALIDER
                ? v.getStatutLivraison().getLibelle() + " (vente en contrôle)"
                : v.getStatutLivraison().getLibelle();
        String titre = v.getNumero() != null ? v.getNumero() : "Vente n° " + v.getId();
        return new EvenementPlanning(Type.LIVRAISON, date, titre, detail, statut, v.getStatutLivraison().getCouleur(),
                lien ? "/ventes/" + v.getId() : null, v.isLivraisonEnRetard(), livree);
    }

    private EvenementPlanning inventaire(Inventaire i, boolean lien) {
        return new EvenementPlanning(Type.INVENTAIRE, i.getDateInventaire(), i.getNumero(),
                "Inventaire " + i.getType().getLibelle().toLowerCase(FR),
                i.getStatut().getLibelle(), i.getStatut().getCouleur(),
                lien ? "/stock/inventaires/" + i.getId() : null, false, i.getStatut() == StatutInventaire.VALIDE);
    }

    private static boolean autorise(Type type, Set<String> roles) {
        return FICHE.get(type).stream().anyMatch(roles::contains);
    }

    private static String majuscule(String texte) {
        return Character.toUpperCase(texte.charAt(0)) + texte.substring(1);
    }
}
