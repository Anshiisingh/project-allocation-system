package dev.allocation.audit;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;

@Entity
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long roundId;
    private Instant at;
    private String actor;
    private String action;
    private String detail;

    protected AuditEvent() {
    }

    AuditEvent(Long roundId, String actor, String action, String detail) {
        this.roundId = roundId;
        this.at = Instant.now();
        this.actor = actor;
        this.action = action;
        this.detail = detail;
    }

    public Instant getAt() {
        return at;
    }

    public String getActor() {
        return actor;
    }

    public String getAction() {
        return action;
    }

    public String getDetail() {
        return detail;
    }
}
