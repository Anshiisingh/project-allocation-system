package dev.allocation.round;

import static dev.allocation.round.RoundStatus.DRAFT;
import static dev.allocation.round.RoundStatus.GROUPED;

import dev.allocation.account.CurrentUser;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import dev.allocation.people.Student;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Builds teams. The NLP call can take seconds, so it runs between two short transactions instead
 * of holding locks; the second one checks that the round is still in a state that allows it.
 */
@Service
public class GroupingService {

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final NlpClient nlp;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    GroupingService(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                    NlpClient nlp, AuditLog audit, TransactionTemplate tx) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.nlp = nlp;
        this.audit = audit;
        this.tx = tx;
    }

    public void group(long roundId, CurrentUser actor) {
        Nlp.GroupRequest request = tx.execute(s -> prepare(roundId));
        Nlp.GroupResponse response = nlp.group(request);
        tx.executeWithoutResult(s -> save(roundId, response, actor));
    }

    private Nlp.GroupRequest prepare(long roundId) {
        AllocationRound round = lockForGrouping(roundId);
        // In a fixed order, so that the same students always give the same teams.
        List<Nlp.StudentIn> students = round.getStudents().stream()
                .sorted(Comparator.comparing(Student::getId))
                .map(s -> new Nlp.StudentIn(s.getId(), s.getInterests(), List.copyOf(s.getSkills())))
                .toList();
        return new Nlp.GroupRequest(students, round.getTeamSize(), round.getSkillWeight());
    }

    private void save(long roundId, Nlp.GroupResponse response, CurrentUser actor) {
        AllocationRound round = lockForGrouping(roundId);
        Map<Long, Student> students = round.getStudents().stream()
                .collect(Collectors.toMap(Student::getId, Function.identity()));
        AllocationCheck.teams(response.teams(), students.keySet(), round.getTeamSize());

        teams.deleteByRound(roundId);
        AllocationRound fresh = rounds.findById(roundId).orElseThrow();
        int number = 1;
        for (Nlp.TeamOut t : response.teams()) {
            teams.save(new Team(fresh, number++, t.keywords(), t.cohesion(), t.skillDiversity(),
                    t.studentIds().stream().map(students::get).toList()));
        }
        fresh.moveTo(GROUPED);
        audit.record(roundId, actor.email(), "GROUPED",
                response.teams().size() + " teams formed with " + response.model());
    }

    private AllocationRound lockForGrouping(long roundId) {
        AllocationRound round = rounds.lock(roundId).orElseThrow(() -> ApiException.notFound("Round"));
        round.require(DRAFT, GROUPED);
        boolean started = teams.findByRoundIdOrderByNumber(roundId).stream()
                .anyMatch(t -> t.getTopicTitle() != null);
        if (started || !supervisions.findByTeamRoundIdOrderById(roundId).isEmpty()) {
            throw ApiException.conflict("Teams have already started work, so they cannot be rebuilt");
        }
        return round;
    }
}
