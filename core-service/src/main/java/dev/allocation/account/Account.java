package dev.allocation.account;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity
class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String email;
    private String passwordHash;
    @Enumerated(EnumType.STRING)
    private Role role;
    private Long studentId;
    private Long facultyId;

    protected Account() {
    }

    Account(String email, String passwordHash, Role role, Long studentId, Long facultyId) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.studentId = studentId;
        this.facultyId = facultyId;
    }

    String getPasswordHash() {
        return passwordHash;
    }

    void changePassword(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    CurrentUser toUser() {
        return new CurrentUser(email, passwordHash, role, studentId, facultyId);
    }
}
