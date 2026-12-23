package dev.allocation.round;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface EvaluationRepository extends JpaRepository<Evaluation, Long> {

    List<Evaluation> findByTeamRoundIdOrderById(long roundId);

    boolean existsByTeamIdAndFacultyId(long teamId, long facultyId);

    /** Empty when the evaluation does not exist or belongs to someone else. */
    @Query("""
            select e.team.round.id from Evaluation e
            where e.id = :evaluationId and e.faculty.id = :facultyId""")
    Optional<Long> roundIdOf(long evaluationId, long facultyId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Evaluation e where e.team.id in (select t.id from Team t where t.round.id = :roundId)")
    void deleteByRound(long roundId);
}
