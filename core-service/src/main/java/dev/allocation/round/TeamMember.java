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

    protected TeamMember() {
    }

    TeamMember(Team team, Student student) {
        this.roundId = team.getRound().getId();
        this.team = team;
        this.student = student;
    }

    void moveTo(Team team) {
        this.team = team;
    }

    public Team getTeam() {
        return team;
    }

    public Student getStudent() {
        return student;
    }
}
