package dev.allocation.people;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;
import org.hibernate.annotations.BatchSize;

@Entity
public class Student {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String email;
    private String interests;

    @ElementCollection
    @CollectionTable(name = "student_skill", joinColumns = @JoinColumn(name = "student_id"))
    @Column(name = "skill")
    @BatchSize(size = 100)
    private Set<String> skills = new TreeSet<>();

    protected Student() {
    }

    public Student(String name, String email, String interests, Collection<String> skills) {
        this.name = name;
        this.email = email;
        this.interests = interests;
        this.skills.addAll(skills);
    }

    void update(String name, String interests, Collection<String> skills) {
        this.name = name;
        this.interests = interests;
        this.skills.clear();
        this.skills.addAll(skills);
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getInterests() {
        return interests;
    }

    public Set<String> getSkills() {
        return skills;
    }
}
