package dev.allocation.account;

import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/** The signed-in person. studentId is set only for students, facultyId only for faculty. */
public record CurrentUser(String email, String passwordHash, Role role, Long studentId,
                          Long facultyId) implements UserDetails {

    /** For work the service starts by itself, so that the history says so. */
    public static CurrentUser system() {
        return new CurrentUser("automatic", "", null, null, null);
    }

    @Override
    public List<GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public String toString() {
        return email + " (" + role + ")";
    }
}
