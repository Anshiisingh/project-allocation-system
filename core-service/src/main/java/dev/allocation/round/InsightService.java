package dev.allocation.round;

import static dev.allocation.round.RoundStatus.GROUPED;
import static dev.allocation.round.RoundStatus.MATCHED;

import dev.allocation.account.CurrentUser;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import dev.allocation.people.Faculty;
import dev.allocation.people.FacultyRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lets a coordinator question the proposed supervisors: compare two ways to match, ask what would
 * happen if a team got someone else, and see where one more place would help. Only teams whose
 * supervisor was proposed by the system and has not accepted yet are ever moved.
 */
@Service
public class InsightService {

    /** The same limit as in the NLP service. */
    static final double WEAK = 0.25;

    public record Option(boolean protectWeak, double average, double weakest, long weakMatches,
                         int teams) {
    }

    /** The "from" part is empty for a team without a supervisor, and its score if one was never made. */
    public record Move(long teamId, int teamNumber, String fromName, Double fromScore, long toFacultyId,
                       String toName, double toScore, String matchedArea) {
    }

    public record WhatIf(List<Move> moves, double change) {
    }

    public record Bottleneck(long facultyId, String name, int capacity, int placed, double gain,
                             List<Move> moves) {
    }

    public record Bottlenecks(int withoutPlace, List<Bottleneck> bottlenecks) {
    }

    /** One team going to one supervisor, as the coordinator saw it before agreeing. */
    public record Pair(long teamId, long facultyId) {
    }

    /** What may move, and what it looked like when it was read. A team's supervision can be null. */
    private record Movable(List<Team> teams, Map<Long, Supervision> live, Map<Long, Faculty> faculty,
                           Map<Long, Integer> places, List<Nlp.TeamFaculty> declined, boolean protectWeak) {

        Nlp.MatchRequest request(List<Nlp.TeamFaculty> pinned) {
            return new Nlp.MatchRequest(
                    teams.stream().map(t -> new Nlp.TeamIn(t.getId(), t.matchingText())).toList(),
                    faculty.values().stream().map(f -> new Nlp.FacultyIn(f.getId(), f.getExpertise(),
                            places.get(f.getId()))).toList(),
                    declined, protectWeak, pinned, live.entrySet().stream().map(e ->
                            new Nlp.TeamFaculty(e.getKey(), e.getValue().getFaculty().getId())).toList());
        }

        Map<Long, Long> supervisionIds() {
            return live.entrySet().stream().collect(
                    Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getId()));
        }

        Team team(long id) {
            return teams.stream().filter(t -> t.getId() == id).findFirst().orElseThrow();
        }

        Move move(long teamId, Long from, long to, double score, String area, Double fromScore) {
            return new Move(teamId, team(teamId).getNumber(),
                    from == null ? null : faculty.get(from).getName(), fromScore, to,
                    faculty.get(to).getName(), score, area);
        }
    }

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final FacultyRepository faculty;
    private final Places places;
    private final MatchingService matching;
    private final NlpClient nlp;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    InsightService(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                   FacultyRepository faculty, Places places, MatchingService matching, NlpClient nlp,
                   AuditLog audit, TransactionTemplate tx) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.faculty = faculty;
        this.places = places;
        this.matching = matching;
        this.nlp = nlp;
        this.audit = audit;
        this.tx = tx;
    }

    /** Both ways to match the teams that have no supervisor yet. Saves nothing. */
    public List<Option> compare(long roundId) {
        Nlp.MatchRequest request = tx.execute(s -> matching.prepare(roundId));
        List<Option> options = new ArrayList<>();
        for (boolean protectWeak : List.of(false, true)) {
            List<Double> scores = nlp.match(request.protecting(protectWeak)).matches().stream()
                    .map(Nlp.MatchOut::score).toList();
            options.add(new Option(protectWeak,
                    scores.stream().mapToDouble(d -> d).average().orElseThrow(),
                    scores.stream().mapToDouble(d -> d).min().orElseThrow(),
                    scores.stream().filter(d -> d < WEAK).count(), scores.size()));
        }
        return options;
    }

    /** The best way to give this team that supervisor, with as few other changes as make sense. */
    public WhatIf whatIf(long teamId, long facultyId) {
        Movable movable = tx.execute(s -> movableWith(teamId, facultyId));
        return describe(movable, solve(movable, teamId, facultyId));
    }

    /** Carries out what `whatIf` showed, or refuses if the answer would be a different one by now. */
    public void apply(long teamId, long facultyId, String reason, Set<Pair> agreed, CurrentUser actor) {
        Movable before = tx.execute(s -> movableWith(teamId, facultyId));
        Nlp.MatchResponse response = solve(before, teamId, facultyId);
        WhatIf now = describe(before, response);
        Set<Pair> moves = now.moves().stream().map(m -> new Pair(m.teamId(), m.toFacultyId()))
                .collect(Collectors.toSet());
        if (!moves.equals(agreed)) {
            throw outdated();
        }
        tx.executeWithoutResult(s -> save(before, response, now, teamId, reason, actor));
    }

    /** Where one more place would help the teams that can still move. */
    public Bottlenecks bottlenecks(long roundId) {
        Movable movable = tx.execute(s -> {
            lock(roundId).require(GROUPED, MATCHED);
            return movable(roundId, null);
        });
        if (movable.teams().isEmpty()) {
            return new Bottlenecks(0, List.of());
        }
        Nlp.BottleneckResponse found = nlp.bottlenecks(movable.request(List.of()));
        return new Bottlenecks(found.withoutPlace(), found.bottlenecks().stream().map(b -> {
            Faculty f = movable.faculty().get(b.facultyId());
            return new Bottleneck(f.getId(), f.getName(), f.getCapacity(), b.placed(), b.gain(),
                    b.changes().stream().map(c -> movable.move(c.teamId(), c.fromFacultyId(),
                            c.toFacultyId(), c.toScore(), null, c.fromScore())).toList());
        }).toList());
    }

    private Nlp.MatchResponse solve(Movable movable, long teamId, long facultyId) {
        return nlp.match(movable.request(List.of(new Nlp.TeamFaculty(teamId, facultyId))));
    }

    private static WhatIf describe(Movable movable, Nlp.MatchResponse response) {
        List<Move> moves = new ArrayList<>();
        for (Nlp.MatchOut m : response.matches()) {
            Supervision now = movable.live().get(m.teamId());
            Long from = now == null ? null : now.getFaculty().getId();
            if (from == null || from != m.facultyId()) {
                moves.add(movable.move(m.teamId(), from, m.facultyId(), m.score(), m.matchedArea(),
                        now == null ? null : now.getScore()));
            }
        }
        double change = moves.stream().filter(m -> m.fromScore() != null)
                .mapToDouble(m -> m.toScore() - m.fromScore()).sum();
        return new WhatIf(moves, change);
    }

    private void save(Movable before, Nlp.MatchResponse response, WhatIf agreed, long teamId,
                      String reason, CurrentUser actor) {
        AllocationRound round = lock(teams.roundIdOf(teamId).orElseThrow());
        round.require(MATCHED);
        faculty.lockAll();
        Movable now = movable(round.getId(), teamId);
        if (!now.supervisionIds().equals(before.supervisionIds())) {
            throw outdated();
        }
        AllocationCheck.matches(response.matches(),
                now.teams().stream().map(Team::getId).collect(Collectors.toSet()), now.places(),
                now.declined());
        Map<Long, Nlp.MatchOut> matches = response.matches().stream()
                .collect(Collectors.toMap(Nlp.MatchOut::teamId, Function.identity()));
        for (Move move : agreed.moves()) {
            Supervision old = now.live().get(move.teamId());
            if (old != null) {
                old.end(SupervisionStatus.REPLACED, reason);
            }
        }
        supervisions.flush();   // free the one-live-supervisor index before the inserts
        for (Move move : agreed.moves()) {
            Supervision next = Supervision.matched(now.team(move.teamId()),
                    now.faculty().get(move.toFacultyId()), matches.get(move.teamId()));
            if (move.teamId() == teamId) {
                next.chosenByHand(reason);
            }
            supervisions.save(next);
        }
        String moves = agreed.moves().stream().map(m -> "team " + m.teamNumber() + " to " + m.toName())
                .collect(Collectors.joining(", "));
        audit.record(round.getId(), actor.email(), "REARRANGED", "Moved " + moves + ". Reason: " + reason);
    }

    private Movable movableWith(long teamId, long facultyId) {
        long roundId = teams.roundIdOf(teamId).orElseThrow(() -> ApiException.notFound("Team"));
        lock(roundId).require(MATCHED);
        Movable movable = movable(roundId, teamId);
        Faculty wanted = movable.faculty().get(facultyId);
        if (wanted == null) {
            throw ApiException.notFound("Faculty member");
        }
        Supervision current = movable.live().get(teamId);
        if (movable.teams().stream().noneMatch(t -> t.getId() == teamId)) {
            throw ApiException.conflict("This team's supervisor has already accepted");
        }
        if (current != null && current.getFaculty().getId() == facultyId) {
            throw ApiException.conflict(wanted.getName() + " is already this team's supervisor");
        }
        if (movable.declined().contains(new Nlp.TeamFaculty(teamId, facultyId))) {
            throw ApiException.conflict(wanted.getName() + " has already declined this team");
        }
        if (movable.places().get(facultyId) < 1) {
            throw ApiException.conflict("Every place of " + wanted.getName()
                    + " is taken by a team that cannot be moved");
        }
        return movable;
    }

    /** @param asked a team that may move even if a person chose its supervisor, or null */
    private Movable movable(long roundId, Long asked) {
        List<Supervision> history = supervisions.findByTeamRoundIdOrderById(roundId);
        Map<Long, Supervision> live = history.stream()
                .filter(s -> SupervisionStatus.LIVE.contains(s.getStatus()))
                .collect(Collectors.toMap(s -> s.getTeam().getId(), Function.identity()));
        List<Team> free = teams.findByRoundIdOrderByNumber(roundId).stream().filter(t -> {
            Supervision s = live.get(t.getId());
            return s == null || s.getStatus() == SupervisionStatus.PROPOSED
                    && (s.getSource() == Supervision.Source.MATCHED || t.getId().equals(asked));
        }).toList();
        // The texts are needed after the transaction, when lazy members can no longer be read.
        free.forEach(t -> t.getMembers().size());
        live.keySet().retainAll(free.stream().map(Team::getId).collect(Collectors.toSet()));

        Map<Long, Faculty> members = new LinkedHashMap<>();
        faculty.findAll().forEach(f -> members.put(f.getId(), f));
        Map<Long, Integer> room = new HashMap<>();
        Map<Long, Long> used = places.used();
        Map<Long, Long> movable = live.values().stream()
                .collect(Collectors.groupingBy(s -> s.getFaculty().getId(), Collectors.counting()));
        members.values().forEach(f -> room.put(f.getId(), (int) Math.max(0, f.getCapacity()
                - used.getOrDefault(f.getId(), 0L) + movable.getOrDefault(f.getId(), 0L))));
        return new Movable(free, live, members, room, MatchingService.declined(history),
                rounds.findById(roundId).orElseThrow().isProtectWeak());
    }

    private static ApiException outdated() {
        return ApiException.conflict("Something changed in the meantime. Please look at the changes again");
    }

    private AllocationRound lock(long roundId) {
        return rounds.lock(roundId).orElseThrow(() -> ApiException.notFound("Round"));
    }
}
