package dev.allocation;

import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

/** Answers in a predictable way, and can be told to misbehave. */
class FakeNlp extends NlpClient {

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        FakeNlp fakeNlp() {
            return new FakeNlp();
        }
    }

    volatile boolean ignoreCapacity;
    volatile boolean loseAStudent;
    volatile boolean summariesDown;
    volatile boolean panelOfSupervisors;
    volatile Runnable duringMatch = () -> { };
    volatile Nlp.MatchRequest lastMatch;
    volatile Nlp.RecommendRequest lastRecommend;
    volatile String documentText;

    FakeNlp() {
        super(new Settings("http://unused.invalid", Duration.ofSeconds(1)), RestClient.builder());
    }

    void reset() {
        ignoreCapacity = false;
        loseAStudent = false;
        summariesDown = false;
        panelOfSupervisors = false;
        duringMatch = () -> { };
    }

    @Override
    public Nlp.GroupResponse group(Nlp.GroupRequest request) {
        List<Long> ids = new ArrayList<>(request.students().stream().map(Nlp.StudentIn::id).sorted().toList());
        if (loseAStudent) {
            ids.removeLast();
        }
        List<Nlp.TeamOut> teams = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += request.teamSize()) {
            teams.add(new Nlp.TeamOut(ids.subList(i, Math.min(ids.size(), i + request.teamSize())),
                    List.of("word", "other"), 0.5, 0.9));
        }
        return new Nlp.GroupResponse(teams, "fake");
    }

    @Override
    public Nlp.MatchResponse match(Nlp.MatchRequest request) {
        lastMatch = request;
        duringMatch.run();
        Map<Long, Integer> left = new HashMap<>();
        request.faculty().forEach(f -> left.put(f.id(), ignoreCapacity ? 99 : f.capacity()));
        List<Nlp.MatchOut> matches = new ArrayList<>();
        Map<Long, Long> fixed = new HashMap<>();
        request.current().forEach(c -> fixed.put(c.teamId(), c.facultyId()));
        request.pinned().forEach(p -> {
            fixed.values().removeIf(f -> f == p.facultyId()); // makes room, as if all have one place
            fixed.put(p.teamId(), p.facultyId());
        });
        fixed.values().forEach(f -> left.merge(f, -1, Integer::sum));
        for (Nlp.TeamIn team : request.teams()) {
            if (fixed.containsKey(team.id())) {
                matches.add(new Nlp.MatchOut(team.id(), fixed.get(team.id()), 0.6, "area", 2, List.of()));
                continue;
            }
            Nlp.FacultyIn pick = request.faculty().stream()
                    .filter(f -> left.get(f.id()) > 0)
                    .filter(f -> !request.exclusions().contains(new Nlp.TeamFaculty(team.id(), f.id())))
                    .findFirst().orElseThrow();
            left.merge(pick.id(), -1, Integer::sum);
            matches.add(new Nlp.MatchOut(team.id(), pick.id(), request.protectWeak() ? 0.5 : 0.7, "area", 1,
                    List.of(new Nlp.Candidate(pick.id(), 0.7, "area"))));
        }
        return new Nlp.MatchResponse(matches, "fake");
    }

    @Override
    public Nlp.RecommendResponse recommend(Nlp.RecommendRequest request) {
        lastRecommend = request;
        return new Nlp.RecommendResponse(request.faculty().stream().filter(f -> f.capacity() > 0)
                .limit(request.limit()).map(f -> new Nlp.Candidate(f.id(), 0.8, "area")).toList(), "fake");
    }

    @Override
    public Nlp.BottleneckResponse bottlenecks(Nlp.MatchRequest request) {
        lastMatch = request;
        return new Nlp.BottleneckResponse(0, List.of(new Nlp.Bottleneck(request.faculty().getFirst().id(), 0,
                0.4, List.of(new Nlp.Change(request.teams().getFirst().id(), request.faculty().getLast().id(),
                        request.faculty().getFirst().id(), 0.1, 0.5)))));
    }

    /** Puts everyone who is not excluded in order of id, or the supervisor if told to misbehave. */
    @Override
    public Nlp.PanelResponse panels(Nlp.PanelRequest request) {
        return new Nlp.PanelResponse(request.teams().stream().map(team -> new Nlp.PanelOut(team.id(),
                request.faculty().stream()
                        .filter(f -> panelOfSupervisors == request.exclusions()
                                .contains(new Nlp.TeamFaculty(team.id(), f.id())))
                        .limit(request.size())
                        .map(f -> new Nlp.Candidate(f.id(), 0.6, "area")).toList())).toList(), "fake");
    }

    @Override
    public Nlp.Expertise expertise(String orcid) {
        return new Nlp.Expertise(List.of("A title"), List.of("soil"));
    }

    @Override
    public Nlp.Expertise expertise(List<String> titles) {
        return new Nlp.Expertise(titles, List.of("soil"));
    }

    @Override
    public String readDocument(byte[] content) {
        return documentText;
    }

    @Override
    public Nlp.SummaryResponse summarize(String text) {
        if (summariesDown) {
            throw new IllegalStateException("down");
        }
        return new Nlp.SummaryResponse("Short.", "extractive", "fake",
                List.of(new Nlp.SummarySentence("Short.", "Long.", 0.8, List.of("42"))));
    }
}
