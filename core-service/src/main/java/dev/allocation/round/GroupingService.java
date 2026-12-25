package dev.allocation.round;

import static dev.allocation.round.RoundStatus.DRAFT;
import static dev.allocation.round.RoundStatus.GROUPED;
import static dev.allocation.round.RoundStatus.SELECTING;

import dev.allocation.account.CurrentUser;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import dev.allocation.people.Student;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private final ProjectIdeaRepository ideas;
    private final NlpClient nlp;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    GroupingService(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                    ProjectIdeaRepository ideas, NlpClient nlp, AuditLog audit, TransactionTemplate tx) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.ideas = ideas;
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
        Map<Long, String> ideas = ideas(roundId);
        // In a fixed order, so that the same students always give the same teams.
        List<Nlp.StudentIn> students = withoutProject(round).stream()
                .sorted(Comparator.comparing(Student::getId))
                .map(s -> new Nlp.StudentIn(s.getId(), ideas.getOrDefault(s.getId(), s.getInterests()),
                        List.copyOf(s.getSkills())))
                .toList();
        return new Nlp.GroupRequest(students, round.getTeamSize(), round.getSkillWeight());
    }

    private void save(long roundId, Nlp.GroupResponse response, CurrentUser actor) {
        AllocationRound round = lockForGrouping(roundId);
        Map<Long, Student> students = withoutProject(round).stream()
                .collect(Collectors.toMap(Student::getId, Function.identity()));
        AllocationCheck.teams(response.teams(), students.keySet(), round.getTeamSize());

        Map<Long, String> ideas = ideas(roundId);
        teams.deleteFormed(roundId);
        AllocationRound fresh = rounds.findById(roundId).orElseThrow();
        int number = teams.lastNumber(roundId) + 1;
        for (Nlp.TeamOut t : response.teams()) {
            teams.save(new Team(fresh, number++, t.keywords(), t.cohesion(), t.skillDiversity(),
                    t.studentIds().stream().map(students::get).toList(), ideas));
        }
        fresh.moveTo(GROUPED);
        audit.record(roundId, actor.email(), "GROUPED",
                response.teams().size() + " teams formed with " + response.model());
    }

    /** Students who arranged a project with a supervisor themselves keep it. */
    private List<Student> withoutProject(AllocationRound round) {
        Set<Long> placed = teams.findByRoundIdOrderByNumber(round.getId()).stream()
                .filter(Team::isSelfChosen).flatMap(t -> t.getMembers().stream())
                .map(m -> m.getStudent().getId()).collect(Collectors.toSet());
        return round.getStudents().stream().filter(s -> !placed.contains(s.getId())).toList();
    }

    private Map<Long, String> ideas(long roundId) {
        return ideas.findByRoundId(roundId).stream()
                .collect(Collectors.toMap(ProjectIdea::getStudentId, ProjectIdea::text));
    }

    private AllocationRound lockForGrouping(long roundId) {
        AllocationRound round = rounds.lock(roundId).orElseThrow(() -> ApiException.notFound("Round"));
        round.require(DRAFT, SELECTING, GROUPED);
        if (round.getStatus() == SELECTING && !round.selectionIsOver()) {
            throw ApiException.conflict("Students are still choosing. End the selection first");
        }
        boolean started = teams.findByRoundIdOrderByNumber(roundId).stream()
                .anyMatch(t -> !t.isSelfChosen() && t.getTopicTitle() != null)
                || supervisions.findByTeamRoundIdOrderById(roundId).stream()
                .anyMatch(s -> !s.getTeam().isSelfChosen());
        if (started) {
            throw ApiException.conflict("Teams have already started work, so they cannot be rebuilt");
        }
        return round;
    }
}
