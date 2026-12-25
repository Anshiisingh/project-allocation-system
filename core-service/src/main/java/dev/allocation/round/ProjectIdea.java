package dev.allocation.round;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** What one student wants to work on in one round. */
@Entity
public class ProjectIdea {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long roundId;
    private Long studentId;
    private String title;
    private String description;

    protected ProjectIdea() {
    }

    ProjectIdea(long roundId, long studentId) {
        this.roundId = roundId;
        this.studentId = studentId;
    }

    void write(String title, String description) {
        this.title = title;
        this.description = description;
    }

    String text() {
        return title + ". " + description;
    }

    public Long getStudentId() {
        return studentId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }
}
