package dev.allocation.report;

import dev.allocation.account.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class ReportController {

    record NewReport(@NotBlank @Size(min = 50, max = 200_000) String content) {
    }

    record Decision(@NotNull Boolean approved, @Size(max = 2000) String comment) {
        @AssertTrue(message = "say what should change")
        boolean isExplained() {
            return !Boolean.FALSE.equals(approved) || (comment != null && !comment.isBlank());
        }
    }

    record ReportView(long id, Report.Stage stage, String content, Instant submittedAt,
                      Report.Review review, String reviewComment, Report.SummaryStatus summaryStatus,
                      String summary, String summaryMethod, String summaryModel,
                      List<Report.SummarySentence> summarySentences) {
        static ReportView of(Report r) {
            return new ReportView(r.getId(), r.getStage(), r.getContent(), r.getSubmittedAt(),
                    r.getReview(), r.getReviewComment(), r.getSummaryStatus(), r.getSummary(),
                    r.getSummaryMethod(), r.getSummaryModel(), List.copyOf(r.getSummarySentences()));
        }
    }

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/teams/{teamId}/reports")
    List<ReportView> list(@PathVariable long teamId, @AuthenticationPrincipal CurrentUser user) {
        return reports.list(teamId, user).stream().map(ReportView::of).toList();
    }

    @PostMapping("/teams/{teamId}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('STUDENT')")
    ReportView submit(@PathVariable long teamId, @Valid @RequestBody NewReport body,
                      @AuthenticationPrincipal CurrentUser user) {
        return ReportView.of(reports.submit(teamId, body.content(), user));
    }

    @PostMapping("/reports/{id}/review")
    @PreAuthorize("hasRole('FACULTY')")
    ReportView review(@PathVariable long id, @Valid @RequestBody Decision body,
                      @AuthenticationPrincipal CurrentUser user) {
        return ReportView.of(reports.review(id, body.approved(), body.comment(), user));
    }

    @PostMapping("/reports/{id}/summary")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ReportView retrySummary(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        return ReportView.of(reports.retrySummary(id, user));
    }
}
