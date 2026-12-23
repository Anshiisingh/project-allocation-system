package dev.allocation.round;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface TeamRepository extends JpaRepository<Team, Long> {

    List<Team> findByRoundIdOrderByNumber(long roundId);

    @Query("select t.round.id from Team t where t.id = :teamId")
    Optional<Long> roundIdOf(long teamId);

    @Query("select m from TeamMember m where m.roundId = :roundId and m.student.id in :studentIds")
    List<TeamMember> members(long roundId, List<Long> studentIds);

    @Query("select count(m) > 0 from TeamMember m where m.team.id = :teamId and m.student.id = :studentId")
    boolean isMember(long teamId, long studentId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Team t where t.round.id = :roundId")
    void deleteByRound(long roundId);
}
