package dev.allocation.round;

import dev.allocation.nlp.Nlp;
import dev.allocation.people.Faculty;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.BatchSize;

/** One supervisor proposed for one team. Old ones are kept, so the history stays readable. */
@Entity
public class Supervision {

    public enum Source { MATCHED, MANUAL, REQUESTED }

    /** A supervisor who fitted the team well, stored so the choice can be explained later. */
    @Embeddable
    public record Candidate(@Column(name = "faculty_id") long facultyId, double score,
                            String matchedArea) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id")
    private Team team;
    @ManyToOne
    @JoinColumn(name = "faculty_id")
    private Faculty faculty;
    @Enumerated(EnumType.STRING)
    private SupervisionStatus status = SupervisionStatus.PROPOSED;
    @Enumerated(EnumType.STRING)
    private Source source;
    private Double score;
    private Integer matchRank;
    private String matchedArea;
    private String note;
    private Instant createdAt = Instant.now();

    @ElementCollection
    @CollectionTable(name = "supervision_candidate", joinColumns = @JoinColumn(name = "supervision_id"))
    @OrderColumn(name = "position")
    @BatchSize(size = 100)
    private List<Candidate> candidates = new ArrayList<>();

    protected Supervision() {
    }

    static Supervision matched(Team team, Faculty faculty, Nlp.MatchOut match) {
        Supervision s = new Supervision();
        s.team = team;
        s.faculty = faculty;
        s.source = Source.MATCHED;
        s.score = match.score();
        s.matchRank = match.rank();
        s.matchedArea = match.matchedArea();
        match.candidates().forEach(c -> s.candidates.add(
                new Candidate(c.facultyId(), c.score(), c.matchedArea())));
        return s;
    }

    static Supervision manual(Team team, Faculty faculty, String note) {
        Supervision s = new Supervision();
        s.team = team;
        s.faculty = faculty;
        s.source = Source.MANUAL;
        s.note = note;
        return s;
    }

    /** The supervisor has said yes already, by approving the student's request. */
    static Supervision requested(Team team, Faculty faculty) {
        Supervision s = new Supervision();
        s.team = team;
        s.faculty = faculty;
        s.source = Source.REQUESTED;
        s.status = SupervisionStatus.ACCEPTED;
        return s;
    }

    void chosenByHand(String reason) {
        this.source = Source.MANUAL;
        this.note = reason;
    }

    void end(SupervisionStatus status, String note) {
        this.status = status;
        this.note = note;
    }

    void accept() {
        this.status = SupervisionStatus.ACCEPTED;
    }

    public Long getId() {
        return id;
    }

    public Team getTeam() {
        return team;
    }

    public Faculty getFaculty() {
        return faculty;
    }

    public SupervisionStatus getStatus() {
        return status;
    }

    public Source getSource() {
        return source;
    }

    public Double getScore() {
        return score;
    }

    public Integer getMatchRank() {
        return matchRank;
    }

    public String getMatchedArea() {
        return matchedArea;
    }

    public String getNote() {
        return note;
    }

    public List<Candidate> getCandidates() {
        return candidates;
    }
}
