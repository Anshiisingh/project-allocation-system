package dev.allocation.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MeController {

    record Me(String email, Role role) {
    }

    record NewPassword(@NotBlank @Size(max = 72) String current,
                       @NotNull @Size(min = 10, max = 72) String next) {
        /** Records print their fields, and these must not end up in a log. */
        @Override
        public String toString() {
            return "NewPassword";
        }
    }

    private final AccountService accounts;

    MeController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PutMapping("/api/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@Valid @RequestBody NewPassword body, @AuthenticationPrincipal CurrentUser user) {
        accounts.changePassword(user.email(), body.current(), body.next());
    }

    @GetMapping("/api/me")
    Me me(@AuthenticationPrincipal CurrentUser user) {
        return new Me(user.email(), user.role());
    }
}
