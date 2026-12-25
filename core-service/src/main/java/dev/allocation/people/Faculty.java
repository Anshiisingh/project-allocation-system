package dev.allocation.people;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity
public class Faculty {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String email;
    private String department;
    private String expertise;
    private int capacity;
    private String orcid;
    private String scopusId;

    protected Faculty() {
    }

    public Faculty(String name, String email, String department, String expertise, int capacity) {
        this.name = name;
        this.email = email;
        this.department = department;
        this.expertise = expertise;
        this.capacity = capacity;
    }

    void update(String name, String department, String expertise, int capacity, String orcid,
                String scopusId) {
        this.name = name;
        this.department = department;
        this.expertise = expertise;
        this.capacity = capacity;
        this.orcid = orcid;
        this.scopusId = scopusId;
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

    public String getDepartment() {
        return department;
    }

    public String getExpertise() {
        return expertise;
    }

    public int getCapacity() {
        return capacity;
    }

    public String getOrcid() {
        return orcid;
    }

    public String getScopusId() {
        return scopusId;
    }
}
