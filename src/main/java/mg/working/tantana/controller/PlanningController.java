package mg.working.tantana.controller;

import lombok.RequiredArgsConstructor;
import mg.working.tantana.dto.EvenementPlanning;
import mg.working.tantana.dto.Planning;
import mg.working.tantana.service.PlanningService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Calendrier des arrivees de commandes, livraisons de ventes et inventaires. */
@Controller
@RequestMapping("/planning")
@RequiredArgsConstructor
public class PlanningController {

    private final PlanningService planningService;

    /**
     * @param vue   mois (defaut), semaine ou liste
     * @param date  un jour de la periode a afficher (defaut : aujourd'hui)
     * @param types codes des types coches (arrivees, livraisons, inventaires) ; vide = tous
     */
    @GetMapping
    public String planning(@RequestParam(defaultValue = "mois") String vue,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                           @RequestParam(required = false) List<String> types,
                           Authentication authentication, Model model) {
        Planning.Vue v = Arrays.stream(Planning.Vue.values()).filter(x -> x.getCode().equals(vue))
                .findFirst().orElse(Planning.Vue.MOIS);
        Set<EvenementPlanning.Type> demandes = types == null ? Set.of() : Arrays.stream(EvenementPlanning.Type.values())
                .filter(t -> types.contains(t.getCode())).collect(Collectors.toSet());
        Planning planning = planningService.planning(v, date == null ? LocalDate.now() : date,
                demandes, roles(authentication));
        model.addAttribute("planning", planning);
        model.addAttribute("vues", Planning.Vue.values());
        // repris dans les liens de navigation pour garder les filtres
        model.addAttribute("typesCodes", planning.typesActifs().stream().map(EvenementPlanning.Type::getCode).toList());
        return "planning/planning-calendrier";
    }

    /** Roles de l'utilisateur sans le prefixe ROLE_. */
    static Set<String> roles(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(a -> a.getAuthority())
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring(5))
                .collect(Collectors.toSet());
    }
}
