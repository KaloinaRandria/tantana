package mg.working.tantana.dto;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Contenu de l'ecran Planning pour une periode (mois, semaine ou liste du mois).
 *
 * @param semaines   grille du calendrier : semaines du lundi au dimanche (vues mois et semaine)
 * @param joursActifs jours de la periode qui ont au moins un evenement (vue liste)
 * @param retards    operations en retard, toutes dates confondues
 * @param duJour     evenements d'aujourd'hui
 * @param totaux     nombre d'evenements de la periode par type
 */
public record Planning(
        Vue vue,
        LocalDate reference,
        LocalDate du,
        LocalDate au,
        String titre,
        LocalDate precedent,
        LocalDate suivant,
        List<EvenementPlanning.Type> typesVisibles,
        Set<EvenementPlanning.Type> typesActifs,
        List<List<Jour>> semaines,
        List<Jour> joursActifs,
        List<EvenementPlanning> retards,
        List<EvenementPlanning> duJour,
        Map<EvenementPlanning.Type, Integer> totaux) {

    public enum Vue {
        MOIS, SEMAINE, LISTE;

        public String getCode() {
            return name().toLowerCase();
        }
    }

    /** Une case du calendrier. */
    public record Jour(LocalDate date, boolean dansLaPeriode, boolean aujourdhui, List<EvenementPlanning> evenements) {

        public boolean isWeekEnd() {
            return date.getDayOfWeek().getValue() >= 6;
        }

        /** « lun. », « mar. »... */
        public String getJourCourt() {
            return date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.FRANCE);
        }

        /** « janv. », « févr. »... (affiche le 1er du mois dans la grille) */
        public String getMoisCourt() {
            return date.getMonth().getDisplayName(TextStyle.SHORT, Locale.FRANCE);
        }
    }

    public boolean isVide() {
        return totaux.values().stream().mapToInt(Integer::intValue).sum() == 0;
    }
}
