package dev.allocation.report;

import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import dev.allocation.report.ReportService.SummaryRequested;
import java.util.Optional;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Summarises a report after it has been saved, on another thread. A slow or broken NLP service can
 * therefore delay a summary, but never a student's submission.
 */
@Component
class Summarizer {

    private static final Logger log = LoggerFactory.getLogger(Summarizer.class);

    private final ReportRepository reports;
    private final NlpClient nlp;
    private final TransactionTemplate tx;

    Summarizer(ReportRepository reports, NlpClient nlp, TransactionTemplate tx) {
        this.reports = reports;
        this.nlp = nlp;
        this.tx = tx;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(SummaryRequested event) {
        Optional<String> content = reports.findById(event.reportId()).map(Report::getContent);
        if (content.isEmpty()) {
            return;
        }
        try {
            Nlp.SummaryResponse response = nlp.summarize(content.get());
            update(event.reportId(), r -> r.summaryReady(response));
        } catch (RuntimeException e) {
            log.warn("No summary for report {}: {}", event.reportId(), e.getMessage());
            update(event.reportId(), Report::summaryFailed);
        }
    }

    private void update(long reportId, Consumer<Report> change) {
        tx.executeWithoutResult(s -> reports.findById(reportId).ifPresent(change));
    }
}
