package dev.allocation.account;

import dev.allocation.common.ApiException;
import dev.allocation.people.Faculty;
import dev.allocation.people.Student;
import java.nio.charset.StandardCharsets;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService implements UserDetailsService {

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;

    AccountService(AccountRepository accounts, PasswordEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    public void createFor(Student student, String password) {
        accounts.save(new Account(student.getEmail(), encode(password), Role.STUDENT,
                student.getId(), null));
    }

    public void createFor(Faculty faculty, String password) {
        accounts.save(new Account(faculty.getEmail(), encode(password), Role.FACULTY,
                null, faculty.getId()));
    }

    public void createCoordinatorIfMissing(String email, String password) {
        if (accounts.findByEmailIgnoreCase(email).isEmpty()) {
            accounts.save(new Account(email, encode(password), Role.COORDINATOR, null, null));
        }
    }

    /** Coordinators hand out the first password, so everyone needs a way to replace it. */
    @Transactional
    public void changePassword(String email, String current, String next) {
        Account account = accounts.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.notFound("Account"));
        if (!encoder.matches(current, account.getPasswordHash())) {
            throw ApiException.conflict("The current password is wrong");
        }
        if (current.equals(next)) {
            throw ApiException.conflict("Choose a password that is different from the current one");
        }
        account.changePassword(encode(next));
    }

    private String encode(String password) {
        // BCrypt reads 72 bytes. That is fewer characters when some are not plain English letters.
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw ApiException.conflict("The password is too long");
        }
        return encoder.encode(password);
    }

    @Override
    public UserDetails loadUserByUsername(String email) {
        return accounts.findByEmailIgnoreCase(email).map(Account::toUser)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
    }
}
