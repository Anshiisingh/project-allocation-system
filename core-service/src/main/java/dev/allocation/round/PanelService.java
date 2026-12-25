package dev.allocation.round;

import static dev.allocation.round.RoundStatus.ACTIVE;

import dev.allocation.account.CurrentUser;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import dev.allocation.people.Faculty;
import dev.allocation.people.FacultyRepository;
import dev.allocation.report.ReportRepository;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Evaluation panels: for each team, people who know the field but do not supervise the team. The
 * work is spread evenly, whatever a person's capacity as a supervisor is.
 */
@Service
public class PanelService {

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final EvaluationRepository evaluations;
    private final FacultyRepository faculty;
    private final ReportRepository reports;
    private final NlpClient nlp;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    PanelService(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                 EvaluationRepository evaluations, FacultyRepository faculty, ReportRepository reports,
                 NlpClient nlp, AuditLog audit, TransactionTemplate tx) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.evaluations = evaluations;
        this.faculty = faculty;
        this.reports = reports;
        this.nlp = nlp;
        this.audit = audit;
        this.tx = tx;
    }

    /** Can be repeated, for example with another size, until the first mark is given. */
    public void form(long roundId, int size, CurrentUser actor) {
        Nlp.PanelRequest request = tx.execute(s -> prepare(roundId, size));
        Nlp.PanelResponse response = nlp.panels(request);
        tx.executeWithoutResult(s -> save(roundId, request, response, actor));
    }

    private Nlp.PanelRequest prepare(long roundId, int size) {
        lockUnmarked(roundId);
        List<Team> all = teams.findByRoundIdOrderByNumber(roundId);
        List<Faculty> members = faculty.findAll();
        // An even share, rounded up, plus one: room to prefer a good fit over a perfect split.
        int maxLoad = Math.min(20, Math.ceilDiv(all.size() * size, members.size()) + 1);
        return new Nlp.PanelRequest(
                all.stream().map(t -> new Nlp.TeamIn(t.getId(), t.matchingText())).toList(),
                members.stream().map(f -> new Nlp.FacultyIn(f.getId(), f.getExpertise(),
                        f.getCapacity())).toList(),
                supervisorByTeam(roundId).entrySet().stream()
                        .map(e -> new Nlp.TeamFaculty(e.getKey(), e.getValue())).toList(),
                size, maxLoad);
    }

    private void save(long roundId, Nlp.PanelRequest request, Nlp.PanelResponse response,
                      CurrentUser actor) {
        lockUnmarked(roundId);
        AllocationCheck.panels(response.panels(), supervisorByTeam(roundId), request.size(),
                request.maxLoad());
        evaluations.deleteByRound(roundId);
        Map<Long, Faculty> members = faculty.findAll().stream()
                .collect(Collectors.toMap(Faculty::getId, Function.identity()));
        for (Nlp.PanelOut panel : response.panels()) {
            Team team = teams.getReferenceById(panel.teamId());
            panel.evaluators().forEach(e -> evaluations.save(
                    new Evaluation(team, members.get(e.facultyId()), e)));
        }
        audit.record(roundId, actor.email(), "PANELS_FORMED", response.panels().size()
                + " panels of " + request.size() + " with " + response.model());
    }

    @Transactional
    public void mark(long evaluationId, int mark, String comment, CurrentUser actor) {
        long roundId = evaluations.roundIdOf(evaluationId, actor.facultyId())
                .orElseThrow(() -> ApiException.notFound("Evaluation"));
        lock(roundId).require(ACTIVE);
        // Panels may have been formed again while this waited for the lock.
        Evaluation evaluation = evaluations.findById(evaluationId)
                .orElseThrow(() -> ApiException.notFound("Evaluation"));
        Team team = evaluation.getTeam();
        if (!reports.teamsWithApprovedFinal(roundId).contains(team.getId())) {
            throw ApiException.conflict("The final report has not been approved yet");
        }
        evaluation.give(mark, comment);
        // The mark itself stays out of the history, which is not the place to look up grades.
        audit.record(roundId, actor.email(), "MARKED", "Team " + team.getNumber());
    }

    private Map<Long, Long> supervisorByTeam(long roundId) {
        return supervisions.findByTeamRoundIdOrderById(roundId).stream()
                .filter(s -> s.getStatus() == SupervisionStatus.ACCEPTED)
                .collect(Collectors.toMap(s -> s.getTeam().getId(), s -> s.getFaculty().getId()));
    }

    private void lockUnmarked(long roundId) {
        lock(roundId).require(ACTIVE);
        if (evaluations.findByTeamRoundIdOrderById(roundId).stream().anyMatch(e -> e.getMark() != null)) {
            throw ApiException.conflict("Panels cannot change once a mark has been given");
        }
    }

    private AllocationRound lock(long roundId) {
        return rounds.lock(roundId).orElseThrow(() -> ApiException.notFound("Round"));
    }
}
