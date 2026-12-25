package dev.allocation.round;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface RoundRepository extends JpaRepository<AllocationRound, Long> {

    /** Every change to a round takes this lock first, so changes to one round never interleave. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AllocationRound r where r.id = :id")
    Optional<AllocationRound> lock(long id);

    @Query("select r.id from AllocationRound r where r.status = SELECTING and r.selectionDeadline <= :now")
    List<Long> withSelectionOverdue(Instant now);

    /** Null ids mean "no filter": coordinators see all rounds, others only their own. */
    @Query("""
            select r from AllocationRound r
            where (:studentId is null or exists (
                    select 1 from r.students s where s.id = :studentId))
              and (:facultyId is null or exists (
                    select 1 from Supervision v where v.team.round = r and v.faculty.id = :facultyId
                      and v.status in (PROPOSED, ACCEPTED))
                    or exists (
                    select 1 from Evaluation e where e.team.round = r and e.faculty.id = :facultyId))
            order by r.id desc""")
    List<AllocationRound> visibleTo(Long studentId, Long facultyId);
}
