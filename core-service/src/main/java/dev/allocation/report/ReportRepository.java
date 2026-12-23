package dev.allocation.report;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReportRepository extends JpaRepository<Report, Long> {

    List<Report> findByTeamIdOrderById(long teamId);

    @Query("select r.teamId from Report r where r.id = :reportId")
    Optional<Long> teamIdOf(long reportId);

    @Query("select r.id from Report r where r.summaryStatus = PENDING order by r.id")
    List<Long> withPendingSummary();

    @Query("""
            select r.teamId from Report r join Team t on t.id = r.teamId
            where t.round.id = :roundId and r.stage = FINAL and r.review = APPROVED""")
    List<Long> teamsWithApprovedFinal(long roundId);
}
