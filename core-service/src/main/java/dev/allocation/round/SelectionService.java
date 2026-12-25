package dev.allocation.round;

import static dev.allocation.round.RoundStatus.DRAFT;
import static dev.allocation.round.RoundStatus.MATCHED;
import static dev.allocation.round.RoundStatus.SELECTING;

import dev.allocation.account.CurrentUser;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import dev.allocation.people.Faculty;
import dev.allocation.people.FacultyRepository;
import dev.allocation.people.Student;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The phase in which students look for a supervisor themselves: they describe an idea, see who fits
 * it, and ask one person at a time. An approved request becomes a project at once. Everyone who has
 * none when the phase ends is grouped and matched.
 */
@Service
public class SelectionService {

    public record Recommendation(long facultyId, String name, String department, String expertise,
                                 double score, String matchedArea, int freePlaces) {
    }

    private static final Logger log = LoggerFactory.getLogger(SelectionService.class);

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final ProjectIdeaRepository ideas;
    private final SupervisionRequestRepository requests;
    private final FacultyRepository faculty;
    private final Places places;
    private final GroupingService grouping;
    private final MatchingService matching;
    private final NlpClient nlp;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    SelectionService(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                     ProjectIdeaRepository ideas, SupervisionRequestRepository requests,
                     FacultyRepository faculty, Places places, GroupingService grouping,
                     MatchingService matching, NlpClient nlp, AuditLog audit, TransactionTemplate tx) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.ideas = ideas;
        this.requests = requests;
        this.faculty = faculty;
        this.places = places;
        this.grouping = grouping;
        this.matching = matching;
        this.nlp = nlp;
        this.audit = audit;
        this.tx = tx;
    }

    /** Opens the phase, or moves the deadline of one that is already open. */
    @Transactional
    public void open(long roundId, Instant deadline, CurrentUser actor) {
        AllocationRound round = lock(roundId);
        round.require(DRAFT, SELECTING);
        if (round.getStatus() == SELECTING) {
            requireOpen(round);
        }
        round.openSelection(deadline);
        audit.record(roundId, actor.email(), "SELECTION_OPEN", "Until " + deadline);
    }

    @Transactional
    public void saveIdea(long roundId, String title, String description, CurrentUser student) {
        lockOpen(roundId, student);
        if (requests.existsByRoundIdAndStudentIdAndStatusIn(roundId, student.studentId(),
                SupervisionRequest.Status.OPEN)) {
            throw ApiException.conflict("Withdraw your request first. The supervisor is reading this idea");
        }
        ProjectIdea idea = ideas.findByRoundIdAndStudentId(roundId, student.studentId())
                .orElseGet(() -> new ProjectIdea(roundId, student.studentId()));
        idea.write(title, description);
        ideas.save(idea);
    }

    /** The five closest supervisors who have room and have not said no to this student. */
    public List<Recommendation> recommend(long roundId, CurrentUser student) {
        Map<Long, Faculty> members = faculty.findAll().stream()
                .collect(Collectors.toMap(Faculty::getId, Function.identity()));
        Map<Long, Integer> free = places.free(members.values());
        Nlp.RecommendRequest request = tx.execute(s -> {
            lockOpen(roundId, student);
            Set<Long> refused = refusedBy(roundId, student.studentId());
            return new Nlp.RecommendRequest(ideaOf(roundId, student).text(), members.values().stream()
                    .filter(f -> !refused.contains(f.getId()))
                    .map(f -> new Nlp.FacultyIn(f.getId(), f.getExpertise(), free.get(f.getId())))
                    .toList(), 5);
        });
        return nlp.recommend(request).recommendations().stream().map(c -> {
            Faculty f = members.get(c.facultyId());
            return new Recommendation(f.getId(), f.getName(), f.getDepartment(), f.getExpertise(),
                    c.score(), c.matchedArea(), free.get(f.getId()));
        }).toList();
    }

    @Transactional
    public void request(long roundId, long facultyId, CurrentUser student) {
        AllocationRound round = lockOpen(roundId, student);
        ideaOf(roundId, student);
        if (requests.existsByRoundIdAndStudentIdAndStatusIn(roundId, student.studentId(),
                SupervisionRequest.Status.OPEN)) {
            throw ApiException.conflict("You can ask one supervisor at a time");
        }
        Faculty chosen = faculty.findById(facultyId)
                .orElseThrow(() -> ApiException.notFound("Faculty member"));
        if (refusedBy(roundId, student.studentId()).contains(facultyId)) {
            throw ApiException.conflict(chosen.getName() + " has already declined your request");
        }
        // Not a reservation: the place is only taken when the supervisor approves.
        if (places.free(List.of(chosen)).get(facultyId) < 1) {
            throw ApiException.conflict(chosen.getName() + " has no free places");
        }
        requests.save(new SupervisionRequest(round, enrolled(round, student), chosen));
        audit.record(roundId, student.email(), "REQUESTED", chosen.getName());
    }

    @Transactional
    public void withdraw(long requestId, CurrentUser student) {
        long roundId = requests.roundIdForStudent(requestId, student.studentId())
                .orElseThrow(() -> ApiException.notFound("Request"));
        lockOpen(roundId, student);
        SupervisionRequest request = pending(requestId);
        request.end(SupervisionRequest.Status.WITHDRAWN, null);
        audit.record(roundId, student.email(), "WITHDRAWN", request.getFaculty().getName());
    }

    @Transactional
    public void answer(long requestId, boolean approve, String reason, CurrentUser member) {
        AllocationRound round = lock(requests.roundIdForFaculty(requestId, member.facultyId())
                .orElseThrow(() -> ApiException.notFound("Request")));
        requireOpen(round);
        SupervisionRequest request = pending(requestId);
        Student student = request.getStudent();
        if (!approve) {
            request.end(SupervisionRequest.Status.REJECTED, reason);
            audit.record(round.getId(), member.email(), "REQUEST_REJECTED",
                    student.getName() + ". Reason: " + reason);
            return;
        }
        Faculty supervisor = faculty.lockAll().stream()
                .filter(f -> f.getId().equals(member.facultyId())).findFirst().orElseThrow();
        if (places.free(List.of(supervisor)).get(supervisor.getId()) < 1) {
            throw ApiException.conflict("You have no free places left");
        }
        request.end(SupervisionRequest.Status.APPROVED, null);
        ProjectIdea idea = ideas.findByRoundIdAndStudentId(round.getId(), student.getId()).orElseThrow();
        int number = teams.lastNumber(round.getId()) + 1;
        Team team = teams.save(Team.chosenBy(student, round, number, idea));
        supervisions.save(Supervision.requested(team, supervisor));
        audit.record(round.getId(), member.email(), "REQUEST_APPROVED",
                student.getName() + " (team " + number + ")");
    }

    /**
     * Ends the phase, then groups and matches whoever has no project. If the NLP service is down
     * the round stays where it is, and the next check of the deadlines tries again.
     */
    public void end(long roundId, CurrentUser actor) {
        boolean everyonePlaced = Boolean.TRUE.equals(tx.execute(s -> stopAccepting(roundId, actor)));
        if (everyonePlaced) {
            return;
        }
        grouping.group(roundId, actor);
        try {
            matching.match(roundId, actor);
        } catch (ApiException e) {
            // The teams are fine. A coordinator can add places and match them by hand.
            log.warn("Round {} was grouped but not matched: {}", roundId, e.getMessage());
            tx.executeWithoutResult(s -> audit.record(roundId, actor.email(), "NOT_MATCHED", e.getMessage()));
        }
    }

    private boolean stopAccepting(long roundId, CurrentUser actor) {
        AllocationRound round = lock(roundId);
        round.require(SELECTING);
        round.endSelection();
        List<SupervisionRequest> unanswered = requests.findByRoundIdAndStatusOrderById(roundId,
                SupervisionRequest.Status.PENDING);
        unanswered.forEach(r -> r.end(SupervisionRequest.Status.EXPIRED, null));
        List<Team> chosen = teams.findByRoundIdOrderByNumber(roundId);
        // Not repeated when this runs again after the NLP service was down.
        if (!audit.has(roundId, "SELECTION_ENDED")) {
            audit.record(roundId, actor.email(), "SELECTION_ENDED", chosen.size()
                    + " students found a supervisor, " + unanswered.size()
                    + " requests were not answered");
        }
        boolean everyonePlaced = chosen.size() == round.getStudents().size();
        if (everyonePlaced) {
            round.moveTo(MATCHED);
        }
        return everyonePlaced;
    }

    private Set<Long> refusedBy(long roundId, long studentId) {
        return requests.findByRoundIdAndStudentIdOrderByIdDesc(roundId, studentId).stream()
                .filter(r -> r.getStatus() == SupervisionRequest.Status.REJECTED)
                .map(r -> r.getFaculty().getId()).collect(Collectors.toSet());
    }

    private ProjectIdea ideaOf(long roundId, CurrentUser student) {
        return ideas.findByRoundIdAndStudentId(roundId, student.studentId())
                .orElseThrow(() -> ApiException.conflict("Describe your project idea first"));
    }

    private SupervisionRequest pending(long requestId) {
        SupervisionRequest request = requests.findById(requestId).orElseThrow();
        if (request.getStatus() != SupervisionRequest.Status.PENDING) {
            throw ApiException.conflict("This request was already " + request.getStatus());
        }
        return request;
    }

    private AllocationRound lockOpen(long roundId, CurrentUser student) {
        AllocationRound round = lock(roundId);
        enrolled(round, student);
        requireOpen(round);
        return round;
    }

    private static void requireOpen(AllocationRound round) {
        round.require(SELECTING);
        if (round.selectionIsOver()) {
            throw ApiException.conflict("The deadline has passed");
        }
    }

    private static Student enrolled(AllocationRound round, CurrentUser student) {
        return round.getStudents().stream().filter(s -> s.getId().equals(student.studentId()))
                .findFirst().orElseThrow(() -> ApiException.notFound("Round"));
    }

    private AllocationRound lock(long roundId) {
        return rounds.lock(roundId).orElseThrow(() -> ApiException.notFound("Round"));
    }
}
