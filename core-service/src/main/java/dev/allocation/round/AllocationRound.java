package dev.allocation.round;

import dev.allocation.common.ApiException;
import dev.allocation.people.Student;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity
public class AllocationRound {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private int teamSize;
    private double skillWeight;
    @Enumerated(EnumType.STRING)
    private RoundStatus status = RoundStatus.DRAFT;
    private Instant createdAt = Instant.now();

    @ManyToMany
    @JoinTable(name = "round_student", joinColumns = @JoinColumn(name = "round_id"),
            inverseJoinColumns = @JoinColumn(name = "student_id"))
    private Set<Student> students = new LinkedHashSet<>();

    protected AllocationRound() {
    }

    public AllocationRound(String name, int teamSize, double skillWeight, Collection<Student> students) {
        this.name = name;
        this.teamSize = teamSize;
        this.skillWeight = skillWeight;
        this.students.addAll(students);
    }

    /** The one place that enforces the order of the life cycle. */
    public void require(RoundStatus... allowed) {
        if (!Arrays.asList(allowed).contains(status)) {
            throw ApiException.conflict("Not possible while the round is " + status);
        }
    }

    void moveTo(RoundStatus next) {
        this.status = next;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public int getTeamSize() {
        return teamSize;
    }

    public double getSkillWeight() {
        return skillWeight;
    }

    public RoundStatus getStatus() {
        return status;
    }

    public Set<Student> getStudents() {
        return students;
    }
}
