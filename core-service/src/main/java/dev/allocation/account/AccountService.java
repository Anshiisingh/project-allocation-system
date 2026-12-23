package dev.allocation.account;

import dev.allocation.people.Faculty;
import dev.allocation.people.Student;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AccountService implements UserDetailsService {

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;

    AccountService(AccountRepository accounts, PasswordEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    public void createFor(Student student, String password) {
        accounts.save(new Account(student.getEmail(), encoder.encode(password), Role.STUDENT,
                student.getId(), null));
    }

    public void createFor(Faculty faculty, String password) {
        accounts.save(new Account(faculty.getEmail(), encoder.encode(password), Role.FACULTY,
                null, faculty.getId()));
    }

    public void createCoordinatorIfMissing(String email, String password) {
        if (accounts.findByEmailIgnoreCase(email).isEmpty()) {
            accounts.save(new Account(email, encoder.encode(password), Role.COORDINATOR, null, null));
        }
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        return accounts.findByEmailIgnoreCase(email).map(Account::toUser)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
    }
}
