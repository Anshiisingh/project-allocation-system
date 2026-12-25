package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Ends the selection phase of every round whose deadline has passed. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class SelectionDeadline {

    private static final Logger log = LoggerFactory.getLogger(SelectionDeadline.class);

    private final RoundRepository rounds;
    private final SelectionService selection;

    SelectionDeadline(RoundRepository rounds, SelectionService selection) {
        this.rounds = rounds;
        this.selection = selection;
    }

    /** Reads the deadlines from the database, so a restart or a missed run loses nothing. */
    @Scheduled(fixedDelayString = "${selection.check-every:30s}")
    public void endOverdue() {
        for (long roundId : rounds.withSelectionOverdue(Instant.now())) {
            try {
                selection.end(roundId, CurrentUser.system());
            } catch (RuntimeException e) {
                log.warn("Could not finish the selection of round {}, will try again: {}", roundId,
                        e.getMessage());
            }
        }
    }
}
