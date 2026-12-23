package dev.allocation.account;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
class BootstrapCoordinator implements ApplicationRunner {

    @ConfigurationProperties("bootstrap")
    record Settings(String coordinatorEmail, String coordinatorPassword) {
    }

    private final Settings settings;
    private final AccountService accounts;

    BootstrapCoordinator(Settings settings, AccountService accounts) {
        this.settings = settings;
        this.accounts = accounts;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!settings.coordinatorEmail().isBlank() && !settings.coordinatorPassword().isBlank()) {
            accounts.createCoordinatorIfMissing(settings.coordinatorEmail(),
                    settings.coordinatorPassword());
        }
    }
}
