package dev.allocation.round;

import dev.allocation.people.Faculty;
import dev.allocation.people.Student;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import java.util.Set;

/** A student asking one supervisor to take their project. */
@Entity
public class SupervisionRequest {

    public enum Status {
        PENDING, APPROVED, REJECTED, WITHDRAWN, EXPIRED;

        /** While one of these exists, the student cannot ask anyone else. */
        static final Set<Status> OPEN = Set.of(PENDING, APPROVED);
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "round_id")
    private AllocationRound round;
    @ManyToOne
    @JoinColumn(name = "student_id")
    private Student student;
    @ManyToOne
    @JoinColumn(name = "faculty_id")
    private Faculty faculty;
    @Enumerated(EnumType.STRING)
    private Status status = Status.PENDING;
    private String reason;
    private Instant createdAt = Instant.now();
    private Instant decidedAt;

    protected SupervisionRequest() {
    }

    SupervisionRequest(AllocationRound round, Student student, Faculty faculty) {
        this.round = round;
        this.student = student;
        this.faculty = faculty;
    }

    void end(Status status, String reason) {
        this.status = status;
        this.reason = reason;
        this.decidedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public AllocationRound getRound() {
        return round;
    }

    public Student getStudent() {
        return student;
    }

    public Faculty getFaculty() {
        return faculty;
    }

    public Status getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
