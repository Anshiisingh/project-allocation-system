package dev.allocation.report;

import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import dev.allocation.report.ReportService.SummaryRequested;
import jakarta.annotation.PreDestroy;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Summarises a report after it has been saved, on another thread. A slow or broken NLP service can
 * therefore delay a summary, but never a student's submission. Two at a time: a summary keeps several
 * cores busy for seconds, and a whole class may submit in the same hour.
 */
@Component
class Summarizer {

    private static final Logger log = LoggerFactory.getLogger(Summarizer.class);

    private final ReportRepository reports;
    private final NlpClient nlp;
    private final TransactionTemplate tx;
    private final ExecutorService workers = Executors.newFixedThreadPool(2,
            Thread.ofPlatform().name("summary-", 1).daemon().factory());

    Summarizer(ReportRepository reports, NlpClient nlp, TransactionTemplate tx) {
        this.reports = reports;
        this.nlp = nlp;
        this.tx = tx;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(SummaryRequested event) {
        workers.submit(() -> summarize(event.reportId()));
    }

    /** The queue is only in memory, so pick up what was still waiting when the service stopped. */
    @EventListener(ApplicationReadyEvent.class)
    void resume() {
        reports.withPendingSummary().forEach(id -> workers.submit(() -> summarize(id)));
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }

    private void summarize(long reportId) {
        Optional<String> content = reports.findById(reportId).map(Report::getContent);
        if (content.isEmpty()) {
            return;
        }
        try {
            Nlp.SummaryResponse response = nlp.summarize(content.get());
            update(reportId, r -> r.summaryReady(response));
        } catch (RuntimeException e) {
            log.warn("No summary for report {}: {}", reportId, e.getMessage());
            update(reportId, Report::summaryFailed);
        }
    }

    private void update(long reportId, Consumer<Report> change) {
        tx.executeWithoutResult(s -> reports.findById(reportId).ifPresent(change));
    }
}
