package mg.working.tantana.repository;

import java.util.List;
import java.util.Collection;
import java.time.LocalDate;
import mg.working.tantana.entity.StatutCommande;
import jakarta.persistence.LockModeType;
import mg.working.tantana.entity.CommandeAchat;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CommandeAchatRepository extends JpaRepository<CommandeAchat, Long>,
        JpaSpecificationExecutor<CommandeAchat> {

    /** Liste paginee : le fournisseur est charge dans la meme requete. */
    @Override
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "fournisseur")
    Page<CommandeAchat> findAll(Specification<CommandeAchat> spec, Pageable pageable);

    /** Detail complet : fournisseur, createur, lignes et articles. */
    @Query("""
            select distinct c from CommandeAchat c
            join fetch c.fournisseur
            join fetch c.creePar
            left join fetch c.lignes l
            left join fetch l.article
            where c.id = :id
            """)
    Optional<CommandeAchat> findAvecDetails(@Param("id") Long id);

    /** Verrouille la commande pendant la validation d'une reception (quantites recues, statut). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CommandeAchat c where c.id = :id")
    Optional<CommandeAchat> findPourMiseAJour(@Param("id") Long id);

    // ===================== Planning =====================

    /** Commandes dont l'arrivee est prevue dans la periode (hors statuts exclus). */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "fournisseur")
    @Query("""
            select c from CommandeAchat c
            where c.dateArriveePrevue between :du and :au and c.statut not in :exclus
            order by c.dateArriveePrevue, c.numero
            """)
    List<CommandeAchat> arriveesPrevues(@Param("du") LocalDate du, @Param("au") LocalDate au,
                                        @Param("exclus") Collection<StatutCommande> exclus);

    /** Commandes encore attendues dont la date d'arrivee est depassee. */
    @EntityGraph(type = EntityGraph.EntityGraphType.LOAD, attributePaths = "fournisseur")
    @Query("""
            select c from CommandeAchat c
            where c.statut in :attente and c.dateArriveePrevue < :jour
            order by c.dateArriveePrevue, c.numero
            """)
    List<CommandeAchat> arriveesEnRetard(@Param("jour") LocalDate jour,
                                         @Param("attente") Collection<StatutCommande> attente);

    @Query("select count(c) from CommandeAchat c where c.statut in :attente and c.dateArriveePrevue < :jour")
    long nombreArriveesEnRetard(@Param("jour") LocalDate jour, @Param("attente") Collection<StatutCommande> attente);
}
