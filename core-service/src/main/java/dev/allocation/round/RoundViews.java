package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import dev.allocation.account.Role;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.people.Faculty;
import dev.allocation.people.FacultyRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side: what each role gets to see of a round. */
@Service
@Transactional(readOnly = true)
public class RoundViews {

    public record RoundSummary(long id, String name, RoundStatus status, int teamSize,
                               double skillWeight) {
    }

    public record RoundDetail(RoundSummary round, List<TeamView> teams, List<Event> events) {
    }

    public record Member(long id, String name, String interests, List<String> skills) {
    }

    public record TeamView(long id, int number, List<String> keywords, Double cohesion,
                           Double skillDiversity, String topicTitle, String topicAbstract,
                           List<Member> members, SupervisionView supervision,
                           List<Refusal> refusals) {
    }

    /** The matching details are for coordinators only, so students and faculty get nulls. */
    public record SupervisionView(long id, long facultyId, String facultyName,
                                  SupervisionStatus status, Supervision.Source source, Double score,
                                  Integer rank, String matchedArea, List<CandidateView> candidates) {
    }

    public record CandidateView(long facultyId, String name, double score, String matchedArea) {
    }

    public record Refusal(String facultyName, String reason) {
    }

    public record Event(Instant at, String actor, String action, String detail) {
    }

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final FacultyRepository faculty;
    private final Access access;
    private final AuditLog audit;

    RoundViews(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
               FacultyRepository faculty, Access access, AuditLog audit) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.faculty = faculty;
        this.access = access;
        this.audit = audit;
    }

    public List<RoundSummary> list(CurrentUser user) {
        return rounds.visibleTo(user.studentId(), user.facultyId()).stream().map(RoundViews::summary)
                .toList();
    }

    public RoundDetail detail(long roundId, CurrentUser user) {
        AllocationRound round = rounds.visibleTo(user.studentId(), user.facultyId()).stream()
                .filter(r -> r.getId() == roundId).findFirst()
                .orElseThrow(() -> ApiException.notFound("Round"));
        boolean coordinator = user.role() == Role.COORDINATOR;
        Map<Long, List<Supervision>> history = supervisions.findByTeamRoundIdOrderById(roundId)
                .stream().collect(Collectors.groupingBy(s -> s.getTeam().getId()));
        Map<Long, String> names = coordinator
                ? faculty.findAll().stream().collect(Collectors.toMap(Faculty::getId, Faculty::getName))
                : Map.of();
        List<TeamView> visible = teams.findByRoundIdOrderByNumber(roundId).stream()
                .filter(t -> coordinator || access.canSee(t.getId(), user))
                .map(t -> team(t, history.getOrDefault(t.getId(), List.of()), names, coordinator))
                .toList();
        List<Event> events = coordinator
                ? audit.latest(roundId).stream()
                        .map(e -> new Event(e.getAt(), e.getActor(), e.getAction(), e.getDetail()))
                        .toList()
                : List.of();
        return new RoundDetail(summary(round), visible, events);
    }

    private static RoundSummary summary(AllocationRound r) {
        return new RoundSummary(r.getId(), r.getName(), r.getStatus(), r.getTeamSize(),
                r.getSkillWeight());
    }

    private static TeamView team(Team t, List<Supervision> history, Map<Long, String> names,
                                 boolean coordinator) {
        SupervisionView current = history.stream()
                .filter(s -> SupervisionStatus.LIVE.contains(s.getStatus())).findFirst()
                .map(s -> supervision(s, names, coordinator)).orElse(null);
        List<Refusal> refusals = !coordinator ? List.of() : history.stream()
                .filter(s -> s.getStatus() == SupervisionStatus.DECLINED)
                .map(s -> new Refusal(s.getFaculty().getName(), s.getNote())).toList();
        return new TeamView(t.getId(), t.getNumber(),
                t.getKeywords().isEmpty() ? List.of() : List.of(t.getKeywords().split(", ")),
                t.getCohesion(), t.getSkillDiversity(), t.getTopicTitle(), t.getTopicAbstract(),
                t.getMembers().stream().map(TeamMember::getStudent)
                        .map(s -> new Member(s.getId(), s.getName(), s.getInterests(),
                                s.getSkills().stream().sorted().toList()))
                        .toList(),
                current, refusals);
    }

    private static SupervisionView supervision(Supervision s, Map<Long, String> names,
                                               boolean coordinator) {
        Faculty f = s.getFaculty();
        if (!coordinator) {
            return new SupervisionView(s.getId(), f.getId(), f.getName(), s.getStatus(), null, null,
                    null, null, List.of());
        }
        return new SupervisionView(s.getId(), f.getId(), f.getName(), s.getStatus(), s.getSource(),
                s.getScore(), s.getMatchRank(), s.getMatchedArea(),
                s.getCandidates().stream().map(c -> new CandidateView(c.facultyId(),
                        names.get(c.facultyId()), c.score(), c.matchedArea())).toList());
    }
}
