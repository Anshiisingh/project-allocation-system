package dev.allocation.round;

import dev.allocation.nlp.Nlp;
import dev.allocation.people.Faculty;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;

/** One evaluator's place on a team's panel, and later their mark for the final report. */
@Entity
public class Evaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id")
    private Team team;
    @ManyToOne
    @JoinColumn(name = "faculty_id")
    private Faculty faculty;
    private double score;
    private String matchedArea;
    private Integer mark;
    private String comment;

    protected Evaluation() {
    }

    Evaluation(Team team, Faculty faculty, Nlp.Candidate candidate) {
        this.team = team;
        this.faculty = faculty;
        this.score = candidate.score();
        this.matchedArea = candidate.matchedArea();
    }

    void give(int mark, String comment) {
        this.mark = mark;
        this.comment = comment;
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

    public double getScore() {
        return score;
    }

    public String getMatchedArea() {
        return matchedArea;
    }

    public Integer getMark() {
        return mark;
    }

    public String getComment() {
        return comment;
    }
}
