package dev.allocation.round;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SupervisionRepository extends JpaRepository<Supervision, Long> {

    record Load(long facultyId, long teams) {
    }

    List<Supervision> findByTeamRoundIdOrderById(long roundId);

    Optional<Supervision> findByTeamIdAndStatusIn(long teamId, Collection<SupervisionStatus> statuses);

    /** Empty when the proposal does not exist or is addressed to someone else. */
    @Query("""
            select s.team.round.id from Supervision s
            where s.id = :supervisionId and s.faculty.id = :facultyId""")
    Optional<Long> roundIdOf(long supervisionId, long facultyId);

    boolean existsByTeamIdAndFacultyIdAndStatus(long teamId, long facultyId, SupervisionStatus status);

    @Query("""
            select count(s) from Supervision s
            where s.status = :status and s.team.round.status <> CLOSED""")
    long countInOpenRounds(SupervisionStatus status);

    @Query("""
            select count(s) from Supervision s
            where s.faculty.id = :facultyId and s.status = ACCEPTED and s.team.round.status = CLOSED""")
    long countCompleted(long facultyId);

    /** Teams per supervisor in every round that is still open, not just the current one. */
    @Query("""
            select new dev.allocation.round.SupervisionRepository$Load(s.faculty.id, count(s))
            from Supervision s
            where s.status in (PROPOSED, ACCEPTED) and s.team.round.status <> CLOSED
            group by s.faculty.id""")
    List<Load> loads();
}
