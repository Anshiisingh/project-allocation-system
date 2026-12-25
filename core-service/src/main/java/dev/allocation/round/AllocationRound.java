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
    private String academicYear;
    private String semester;
    private boolean protectWeak;
    private Instant selectionDeadline;

    @ManyToMany
    @JoinTable(name = "round_student", joinColumns = @JoinColumn(name = "round_id"),
            inverseJoinColumns = @JoinColumn(name = "student_id"))
    private Set<Student> students = new LinkedHashSet<>();

    protected AllocationRound() {
    }

    public AllocationRound(String name, int teamSize, double skillWeight, String academicYear,
                           String semester, boolean protectWeak, Collection<Student> students) {
        this.name = name;
        this.teamSize = teamSize;
        this.skillWeight = skillWeight;
        this.academicYear = academicYear;
        this.semester = semester;
        this.protectWeak = protectWeak;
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

    void setProtectWeak(boolean protectWeak) {
        this.protectWeak = protectWeak;
    }

    void openSelection(Instant deadline) {
        this.selectionDeadline = deadline;
        this.status = RoundStatus.SELECTING;
    }

    /** The status only changes once the remaining students have been placed. */
    void endSelection() {
        if (!selectionIsOver()) {
            this.selectionDeadline = Instant.now();
        }
    }

    boolean selectionIsOver() {
        return !Instant.now().isBefore(selectionDeadline);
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

    public String getAcademicYear() {
        return academicYear;
    }

    public String getSemester() {
        return semester;
    }

    /** Whether some of the total fit is given up to help the teams with the weakest match. */
    public boolean isProtectWeak() {
        return protectWeak;
    }

    public Instant getSelectionDeadline() {
        return selectionDeadline;
    }

    public Set<Student> getStudents() {
        return students;
    }
}
