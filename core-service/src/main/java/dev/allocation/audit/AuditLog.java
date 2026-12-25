package dev.allocation.audit;

import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Written in the same transaction as the change it describes, so neither exists alone. */
@Component
public class AuditLog {

    private final AuditRepository events;

    AuditLog(AuditRepository events) {
        this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(long roundId, String actor, String action, String detail) {
        events.save(new AuditEvent(roundId, actor, action, detail));
    }

    public boolean has(long roundId, String action) {
        return events.existsByRoundIdAndAction(roundId, action);
    }

    public List<AuditEvent> latest(long roundId) {
        return events.findTop200ByRoundIdOrderByIdDesc(roundId);
    }
}
