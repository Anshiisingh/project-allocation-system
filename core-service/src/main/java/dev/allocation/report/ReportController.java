package dev.allocation.report;

import dev.allocation.account.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
class ReportController {

    record NewReport(@NotBlank @Size(min = ReportService.MIN_LENGTH, max = 200_000) String content) {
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
                      List<Report.SummarySentence> summarySentences, String fileName) {
        static ReportView of(Report r, String fileName) {
            return new ReportView(r.getId(), r.getStage(), r.getContent(), r.getSubmittedAt(),
                    r.getReview(), r.getReviewComment(), r.getSummaryStatus(), r.getSummary(),
                    r.getSummaryMethod(), r.getSummaryModel(), List.copyOf(r.getSummarySentences()),
                    fileName);
        }
    }

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/teams/{teamId}/reports")
    List<ReportView> list(@PathVariable long teamId, @AuthenticationPrincipal CurrentUser user) {
        List<Report> found = reports.list(teamId, user);
        Map<Long, String> files = reports.fileNames(found);
        return found.stream().map(r -> ReportView.of(r, files.get(r.getId()))).toList();
    }

    @PostMapping("/teams/{teamId}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('STUDENT')")
    ReportView submit(@PathVariable long teamId, @Valid @RequestBody NewReport body,
                      @AuthenticationPrincipal CurrentUser user) {
        return ReportView.of(reports.submit(teamId, body.content(), user), null);
    }

    /** The same with a PDF or Word file. Its text is what gets summarised. */
    @PostMapping(path = "/teams/{teamId}/reports/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('STUDENT')")
    ReportView upload(@PathVariable long teamId, @RequestParam MultipartFile file,
                      @AuthenticationPrincipal CurrentUser user) throws IOException {
        byte[] content = file.getBytes();
        String text = reports.readFile(teamId, content, user);
        String name = file.getOriginalFilename() == null ? "report" : file.getOriginalFilename();
        return ReportView.of(reports.submitFile(teamId, text, name, content, user), name);
    }

    /** Always as a download. An uploaded file must never open as a page of this site. */
    @GetMapping("/reports/{id}/file")
    ResponseEntity<byte[]> download(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        ReportFile file = reports.file(id, user);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.getName(), StandardCharsets.UTF_8).build().toString())
                .body(file.getContent());
    }

    @PostMapping("/reports/{id}/review")
    @PreAuthorize("hasRole('FACULTY')")
    ReportView review(@PathVariable long id, @Valid @RequestBody Decision body,
                      @AuthenticationPrincipal CurrentUser user) {
        return view(reports.review(id, body.approved(), body.comment(), user));
    }

    @PostMapping("/reports/{id}/summary")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ReportView retrySummary(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        return view(reports.retrySummary(id, user));
    }

    private ReportView view(Report report) {
        return ReportView.of(report, reports.fileNames(List.of(report)).get(report.getId()));
    }
}
