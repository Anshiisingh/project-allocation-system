package dev.allocation.report;

import dev.allocation.nlp.Nlp;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.BatchSize;

@Entity
public class Report {

    /** In the order a team submits them. */
    public enum Stage { PROPOSAL, MIDTERM, FINAL }

    public enum Review { PENDING, APPROVED, CHANGES_REQUESTED }

    public enum SummaryStatus { PENDING, READY, FAILED }

    /** A summary sentence next to the report sentence it is closest to. */
    @Embeddable
    public record SummarySentence(String sentence, String source, double support,
                                  String unsupportedNumbers) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long teamId;
    @Enumerated(EnumType.STRING)
    private Stage stage;
    private String content;
    private Instant submittedAt = Instant.now();
    @Enumerated(EnumType.STRING)
    private Review review = Review.PENDING;
    private String reviewComment;
    @Enumerated(EnumType.STRING)
    private SummaryStatus summaryStatus = SummaryStatus.PENDING;
    private String summary;
    private String summaryMethod;
    private String summaryModel;

    @ElementCollection
    @CollectionTable(name = "report_summary_sentence", joinColumns = @JoinColumn(name = "report_id"))
    @OrderColumn(name = "position")
    @BatchSize(size = 50)
    private List<SummarySentence> summarySentences = new ArrayList<>();

    protected Report() {
    }

    Report(Long teamId, Stage stage, String content) {
        this.teamId = teamId;
        this.stage = stage;
        this.content = content;
    }

    void decide(boolean approved, String comment) {
        this.review = approved ? Review.APPROVED : Review.CHANGES_REQUESTED;
        this.reviewComment = comment;
    }

    void summaryPending() {
        this.summaryStatus = SummaryStatus.PENDING;
    }

    void summaryFailed() {
        this.summaryStatus = SummaryStatus.FAILED;
    }

    void summaryReady(Nlp.SummaryResponse response) {
        this.summaryStatus = SummaryStatus.READY;
        this.summary = response.summary();
        this.summaryMethod = response.method();
        this.summaryModel = response.model();
        this.summarySentences.clear();
        response.sentences().forEach(s -> summarySentences.add(new SummarySentence(
                s.text(), s.source(), s.support(), String.join(" ", s.unsupportedNumbers()))));
    }

    public Long getId() {
        return id;
    }

    public Long getTeamId() {
        return teamId;
    }

    public Stage getStage() {
        return stage;
    }

    public String getContent() {
        return content;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Review getReview() {
        return review;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public SummaryStatus getSummaryStatus() {
        return summaryStatus;
    }

    public String getSummary() {
        return summary;
    }

    public String getSummaryMethod() {
        return summaryMethod;
    }

    public String getSummaryModel() {
        return summaryModel;
    }

    public List<SummarySentence> getSummarySentences() {
        return summarySentences;
    }
}
