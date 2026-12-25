package dev.allocation.report;

import dev.allocation.account.CurrentUser;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.nlp.NlpClient;
import dev.allocation.report.Report.Review;
import dev.allocation.report.Report.Stage;
import dev.allocation.report.Report.SummaryStatus;
import dev.allocation.round.Access;
import dev.allocation.round.AllocationRound;
import dev.allocation.round.RoundRepository;
import dev.allocation.round.RoundStatus;
import dev.allocation.round.TeamRepository;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ReportService {

    static final int MIN_LENGTH = 50;

    record SummaryRequested(long reportId) {
    }

    private final ReportRepository reports;
    private final ReportFileRepository files;
    private final TeamRepository teams;
    private final RoundRepository rounds;
    private final Access access;
    private final NlpClient nlp;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    ReportService(ReportRepository reports, ReportFileRepository files, TeamRepository teams,
                  RoundRepository rounds, Access access, NlpClient nlp, AuditLog audit, ApplicationEventPublisher events) {
        this.reports = reports;
        this.files = files;
        this.teams = teams;
        this.rounds = rounds;
        this.access = access;
        this.nlp = nlp;
        this.audit = audit;
        this.events = events;
    }

    /** Reading the file can take seconds, so it happens before the transaction starts. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String readFile(long teamId, byte[] content, CurrentUser user) {
        access.requireMember(teamId, user);
        String text = nlp.readDocument(content);
        if (text.length() < MIN_LENGTH) {
            throw ApiException.conflict("The file has too little text to be a report");
        }
        return text;
    }

    public Report submitFile(long teamId, String text, String name, byte[] content, CurrentUser user) {
        Report report = submit(teamId, text, user);
        files.save(new ReportFile(report.getId(), name, content));
        return report;
    }

    /**
     * The stage is worked out, not chosen: teams cannot skip ahead, and a report sent back for
     * changes is simply submitted again for the same stage.
     */
    public Report submit(long teamId, String content, CurrentUser user) {
        access.requireMember(teamId, user);
        AllocationRound round = lockActive(teamId);
        List<Report> earlier = reports.findByTeamIdOrderById(teamId);
        if (earlier.stream().anyMatch(r -> r.getReview() == Review.PENDING)) {
            throw ApiException.conflict("Your last report is still waiting for review");
        }
        long approved = earlier.stream().filter(r -> r.getReview() == Review.APPROVED).count();
        if (approved == Stage.values().length) {
            throw ApiException.conflict("All reports are approved. There is nothing left to submit");
        }
        Report report = reports.save(new Report(teamId, Stage.values()[(int) approved], content));
        audit.record(round.getId(), user.email(), "REPORT_SUBMITTED", describe(report));
        events.publishEvent(new SummaryRequested(report.getId()));
        return report;
    }

    public Report review(long reportId, boolean approved, String comment, CurrentUser user) {
        long teamId = teamOf(reportId);
        access.requireSupervisor(teamId, user);
        AllocationRound round = lockActive(teamId);
        Report report = reports.findById(reportId).orElseThrow();
        if (report.getReview() != Review.PENDING) {
            throw ApiException.conflict("This report has already been reviewed");
        }
        report.decide(approved, comment);
        audit.record(round.getId(), user.email(), approved ? "REPORT_APPROVED" : "CHANGES_REQUESTED",
                describe(report));
        return load(report);
    }

    public Report retrySummary(long reportId, CurrentUser user) {
        access.requireSee(teamOf(reportId), user);
        Report report = reports.findById(reportId).orElseThrow();
        if (report.getSummaryStatus() == SummaryStatus.READY) {
            throw ApiException.conflict("This report already has a summary");
        }
        report.summaryPending();
        events.publishEvent(new SummaryRequested(reportId));
        return load(report);
    }

    @Transactional(readOnly = true)
    public List<Report> list(long teamId, CurrentUser user) {
        access.requireSee(teamId, user);
        return reports.findByTeamIdOrderById(teamId).stream().map(ReportService::load).toList();
    }

    @Transactional(readOnly = true)
    public ReportFile file(long reportId, CurrentUser user) {
        access.requireSee(teamOf(reportId), user);
        return files.findById(reportId).orElseThrow(() -> ApiException.notFound("File"));
    }

    @Transactional(readOnly = true)
    public Map<Long, String> fileNames(List<Report> reports) {
        return files.names(reports.stream().map(Report::getId).toList()).stream().collect(Collectors.toMap(
                ReportFileRepository.Name::reportId, ReportFileRepository.Name::name));
    }

    private long teamOf(long reportId) {
        return reports.teamIdOf(reportId).orElseThrow(() -> ApiException.notFound("Report"));
    }

    private AllocationRound lockActive(long teamId) {
        AllocationRound round = rounds.lock(teams.roundIdOf(teamId).orElseThrow()).orElseThrow();
        round.require(RoundStatus.ACTIVE);
        return round;
    }

    private String describe(Report report) {
        return "Team " + teams.findById(report.getTeamId()).orElseThrow().getNumber()
                + ", " + report.getStage();
    }

    /** Fetches the lazy sentences while the transaction is still open. */
    private static Report load(Report report) {
        report.getSummarySentences().size();
        return report;
    }
}
