package dev.allocation.audit;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface AuditRepository extends JpaRepository<AuditEvent, Long> {

    List<AuditEvent> findTop200ByRoundIdOrderByIdDesc(Long roundId);
}
