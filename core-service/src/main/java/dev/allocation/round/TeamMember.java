package dev.allocation.round;

import dev.allocation.people.Student;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;

@Entity
public class TeamMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long roundId;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id")
    private Team team;
    @ManyToOne
    @JoinColumn(name = "student_id")
    private Student student;
    private String idea;

    protected TeamMember() {
    }

    TeamMember(Team team, Student student, String idea) {
        this.roundId = team.getRound().getId();
        this.team = team;
        this.student = student;
        this.idea = idea;
    }

    void moveTo(Team team) {
        this.team = team;
    }

    /** The student's own project idea if they described one, otherwise their general interests. */
    String wish() {
        return idea != null ? idea : student.getInterests();
    }

    public Team getTeam() {
        return team;
    }

    public String getIdea() {
        return idea;
    }

    public Student getStudent() {
        return student;
    }
}
