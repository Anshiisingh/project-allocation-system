package dev.allocation.nlp;

import java.util.List;

/** Messages exchanged with the NLP service. Field names match its JSON. */
public final class Nlp {

    private Nlp() {
    }

    public record StudentIn(long id, String interests, List<String> skills) {
    }

    public record GroupRequest(List<StudentIn> students, int teamSize, double skillWeight) {
    }

    public record TeamOut(List<Long> studentIds, List<String> keywords, double cohesion,
                          double skillDiversity) {
    }

    public record GroupResponse(List<TeamOut> teams, String model) {
    }

    public record TeamIn(long id, String text) {
    }

    public record FacultyIn(long id, String expertise, int capacity) {
    }

    public record TeamFaculty(long teamId, long facultyId) {
    }

    public record MatchRequest(List<TeamIn> teams, List<FacultyIn> faculty,
                               List<TeamFaculty> exclusions, boolean protectWeak,
                               List<TeamFaculty> pinned, List<TeamFaculty> current) {

        public MatchRequest protecting(boolean weak) {
            return new MatchRequest(teams, faculty, exclusions, weak, pinned, current);
        }
    }

    public record Change(long teamId, Long fromFacultyId, long toFacultyId, Double fromScore,
                         double toScore) {
    }

    public record Bottleneck(long facultyId, int placed, double gain, List<Change> changes) {
    }

    public record BottleneckResponse(int withoutPlace, List<Bottleneck> bottlenecks) {
    }

    public record Candidate(long facultyId, double score, String matchedArea) {
    }

    public record MatchOut(long teamId, long facultyId, double score, String matchedArea, int rank,
                           List<Candidate> candidates) {
    }

    public record MatchResponse(List<MatchOut> matches, String model) {
    }

    public record RecommendRequest(String text, List<FacultyIn> faculty, int limit) {
    }

    public record RecommendResponse(List<Candidate> recommendations, String model) {
    }

    public record PanelRequest(List<TeamIn> teams, List<FacultyIn> faculty,
                               List<TeamFaculty> exclusions, int size, int maxLoad) {
    }

    public record PanelOut(long teamId, List<Candidate> evaluators) {
    }

    public record PanelResponse(List<PanelOut> panels, String model) {
    }

    public record TitlesRequest(List<String> titles) {
    }

    public record DocumentText(String text) {
    }

    public record Expertise(List<String> titles, List<String> expertise) {
    }

    public record SummaryRequest(String text) {
    }

    public record SummarySentence(String text, String source, double support,
                                  List<String> unsupportedNumbers) {
    }

    public record SummaryResponse(String summary, String method, String model,
                                  List<SummarySentence> sentences) {
    }
}
