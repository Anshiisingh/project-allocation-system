package dev.allocation.audit;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface AuditRepository extends JpaRepository<AuditEvent, Long> {

    boolean existsByRoundIdAndAction(Long roundId, String action);

    List<AuditEvent> findTop200ByRoundIdOrderByIdDesc(Long roundId);
}
