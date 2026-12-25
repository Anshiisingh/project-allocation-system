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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Proposes supervisors, and handles their answers and the coordinator's overrides. */
@Service
public class MatchingService {

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final FacultyRepository faculty;
    private final Places places;
    private final NlpClient nlp;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    MatchingService(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                    FacultyRepository faculty, Places places, NlpClient nlp, AuditLog audit,
                    TransactionTemplate tx) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.faculty = faculty;
        this.places = places;
        this.nlp = nlp;
        this.audit = audit;
        this.tx = tx;
    }

    /** Matches the teams that have no supervisor yet, so it can be repeated after a decline. */
    public void match(long roundId, CurrentUser actor) {
        match(roundId, null, actor);
    }

    /** @param protectWeak how to match from now on, or null to keep the round's setting */
    public void match(long roundId, Boolean protectWeak, CurrentUser actor) {
        if (protectWeak != null) {
            tx.executeWithoutResult(s -> {
                AllocationRound round = lock(roundId);
                round.require(GROUPED, MATCHED);
                round.setProtectWeak(protectWeak);
            });
        }
        Nlp.MatchRequest request = tx.execute(s -> prepare(roundId));
        Nlp.MatchResponse response = nlp.match(request);
        tx.executeWithoutResult(s -> save(roundId, response, actor));
    }

    Nlp.MatchRequest prepare(long roundId) {
        AllocationRound round = lock(roundId);
        round.require(GROUPED, MATCHED);
        List<Supervision> history = supervisions.findByTeamRoundIdOrderById(roundId);
        List<Team> open = openTeams(roundId, history);
        if (open.isEmpty()) {
            throw ApiException.conflict("Every team already has a supervisor");
        }
        List<Faculty> all = faculty.findAll();
        Map<Long, Integer> free = places.free(all);
        return new Nlp.MatchRequest(
                open.stream().map(t -> new Nlp.TeamIn(t.getId(), t.matchingText())).toList(),
                all.stream().map(f -> new Nlp.FacultyIn(f.getId(), f.getExpertise(),
                        free.get(f.getId()))).toList(),
                declined(history), round.isProtectWeak(), List.of(), List.of());
    }

    private void save(long roundId, Nlp.MatchResponse response, CurrentUser actor) {
        AllocationRound round = lock(roundId);
        round.require(GROUPED, MATCHED);
        Map<Long, Faculty> members = faculty.lockAll().stream()
                .collect(Collectors.toMap(Faculty::getId, Function.identity()));
        List<Supervision> history = supervisions.findByTeamRoundIdOrderById(roundId);
        Map<Long, Team> open = openTeams(roundId, history).stream()
                .collect(Collectors.toMap(Team::getId, Function.identity()));
        AllocationCheck.matches(response.matches(), open.keySet(), places.free(members.values()),
                declined(history));

        for (Nlp.MatchOut m : response.matches()) {
            supervisions.save(Supervision.matched(open.get(m.teamId()), members.get(m.facultyId()), m));
        }
        round.moveTo(MATCHED);
        audit.record(roundId, actor.email(), "MATCHED", "Supervisors proposed for "
                + response.matches().size() + " teams with " + response.model()
                + (round.isProtectWeak() ? ", protecting weak matches" : ""));
    }

    @Transactional
    public void setSupervisor(long teamId, long facultyId, String reason, CurrentUser actor) {
        // Lock first, load after: anything read before the lock could already be out of date.
        AllocationRound round = lock(teams.roundIdOf(teamId)
                .orElseThrow(() -> ApiException.notFound("Team")));
        round.require(GROUPED, MATCHED);
        Team team = teams.findById(teamId).orElseThrow();
        Faculty chosen = faculty.lockAll().stream().filter(f -> f.getId() == facultyId).findFirst()
                .orElseThrow(() -> ApiException.notFound("Faculty member"));
        if (supervisions.existsByTeamIdAndFacultyIdAndStatus(teamId, facultyId,
                SupervisionStatus.DECLINED)) {
            throw ApiException.conflict(chosen.getName() + " has already declined this team");
        }
        supervisions.findByTeamIdAndStatusIn(teamId, SupervisionStatus.LIVE).ifPresent(current -> {
            if (current.getFaculty().getId() == facultyId) {
                throw ApiException.conflict(chosen.getName() + " is already this team's supervisor");
            }
            current.end(SupervisionStatus.REPLACED, reason);
            supervisions.flush();   // free the one-live-supervisor index before the insert
        });
        if (places.free(List.of(chosen)).get(facultyId) < 1) {
            throw ApiException.conflict(chosen.getName() + " has no free places");
        }
        supervisions.save(Supervision.manual(team, chosen, reason));
        round.moveTo(MATCHED);
        audit.record(round.getId(), actor.email(), "SUPERVISOR_SET",
                "Team " + team.getNumber() + ": " + chosen.getName() + ". Reason: " + reason);
    }

    @Transactional
    public void answer(long supervisionId, boolean accept, String reason, CurrentUser actor) {
        AllocationRound round = lock(supervisions.roundIdOf(supervisionId, actor.facultyId())
                .orElseThrow(() -> ApiException.notFound("Proposal")));
        round.require(MATCHED);
        Supervision supervision = supervisions.findById(supervisionId).orElseThrow();
        if (supervision.getStatus() != SupervisionStatus.PROPOSED) {
            throw ApiException.conflict("This proposal was already " + supervision.getStatus());
        }
        int team = supervision.getTeam().getNumber();
        if (accept) {
            supervision.accept();
            audit.record(round.getId(), actor.email(), "ACCEPTED", "Team " + team);
        } else {
            supervision.end(SupervisionStatus.DECLINED, reason);
            audit.record(round.getId(), actor.email(), "DECLINED", "Team " + team + ". Reason: " + reason);
        }
    }

    private List<Team> openTeams(long roundId, List<Supervision> history) {
        Set<Long> taken = history.stream().filter(s -> SupervisionStatus.LIVE.contains(s.getStatus()))
                .map(s -> s.getTeam().getId()).collect(Collectors.toSet());
        return teams.findByRoundIdOrderByNumber(roundId).stream()
                .filter(t -> !taken.contains(t.getId())).toList();
    }

    static List<Nlp.TeamFaculty> declined(List<Supervision> history) {
        return history.stream().filter(s -> s.getStatus() == SupervisionStatus.DECLINED)
                .map(s -> new Nlp.TeamFaculty(s.getTeam().getId(), s.getFaculty().getId())).toList();
    }

    private AllocationRound lock(long roundId) {
        return rounds.lock(roundId).orElseThrow(() -> ApiException.notFound("Round"));
    }
}
