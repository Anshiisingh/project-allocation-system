package dev.allocation.account;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MeController {

    record Me(String email, Role role) {
    }

    @GetMapping("/api/me")
    Me me(@AuthenticationPrincipal CurrentUser user) {
        return new Me(user.email(), user.role());
    }
}
