package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import dev.allocation.common.ApiException;
import dev.allocation.people.Faculty;
import dev.allocation.people.Student;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side of the selection phase. */
@Service
@Transactional(readOnly = true)
public class SelectionViews {

    /** How far a student is, from having done nothing to having a supervisor. */
    public enum Progress { NOTHING_YET, IDEA, REQUESTED, IN_TEAM, SUPERVISOR_PROPOSED, ASSIGNED }

    public record Participant(long studentId, String name, String email, String ideaTitle,
                              Progress progress, String facultyName) {
    }

    public record MyRequest(long id, String facultyName, SupervisionRequest.Status status,
                            String reason, Instant at) {
    }

    public record MySelection(String title, String description, List<MyRequest> requests) {
    }

    public record IncomingRequest(long id, String roundName, String studentName, String studentEmail,
                                  List<String> skills, String title, String description, Instant at) {
    }

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final ProjectIdeaRepository ideas;
    private final SupervisionRequestRepository requests;

    SelectionViews(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                   ProjectIdeaRepository ideas, SupervisionRequestRepository requests) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.ideas = ideas;
        this.requests = requests;
    }

    public MySelection mine(long roundId, CurrentUser student) {
        rounds.visibleTo(student.studentId(), null).stream().filter(r -> r.getId() == roundId)
                .findFirst().orElseThrow(() -> ApiException.notFound("Round"));
        ProjectIdea idea = ideas.findByRoundIdAndStudentId(roundId, student.studentId()).orElse(null);
        return new MySelection(idea == null ? null : idea.getTitle(),
                idea == null ? null : idea.getDescription(),
                requests.findByRoundIdAndStudentIdOrderByIdDesc(roundId, student.studentId()).stream()
                        .map(r -> new MyRequest(r.getId(), r.getFaculty().getName(), r.getStatus(),
                                r.getReason(), r.getCreatedAt())).toList());
    }

    public List<IncomingRequest> incoming(CurrentUser member) {
        return requests.of(member.facultyId(), SupervisionRequest.Status.PENDING).stream().map(r -> {
            Student s = r.getStudent();
            ProjectIdea idea = ideas.findByRoundIdAndStudentId(r.getRound().getId(), s.getId())
                    .orElseThrow();
            return new IncomingRequest(r.getId(), r.getRound().getName(), s.getName(), s.getEmail(),
                    s.getSkills().stream().sorted().toList(), idea.getTitle(), idea.getDescription(),
                    r.getCreatedAt());
        }).toList();
    }

    public List<Participant> participants(long roundId) {
        AllocationRound round = rounds.findById(roundId).orElseThrow(() -> ApiException.notFound("Round"));
        Map<Long, ProjectIdea> idea = ideas.findByRoundId(roundId).stream()
                .collect(Collectors.toMap(ProjectIdea::getStudentId, Function.identity()));
        Map<Long, Faculty> asked = requests.findByRoundIdAndStatusOrderById(roundId,
                        SupervisionRequest.Status.PENDING).stream()
                .collect(Collectors.toMap(r -> r.getStudent().getId(), SupervisionRequest::getFaculty));
        Map<Long, Supervision> live = supervisions.findByTeamRoundIdOrderById(roundId).stream()
                .filter(s -> SupervisionStatus.LIVE.contains(s.getStatus()))
                .collect(Collectors.toMap(s -> s.getTeam().getId(), Function.identity()));
        Map<Long, Team> teamOf = new HashMap<>();
        teams.findByRoundIdOrderByNumber(roundId).forEach(t ->
                t.getMembers().forEach(m -> teamOf.put(m.getStudent().getId(), t)));

        return round.getStudents().stream().sorted(Comparator.comparing(Student::getName)).map(s -> {
            Team team = teamOf.get(s.getId());
            Supervision supervision = team == null ? null : live.get(team.getId());
            Progress progress;
            Faculty person = null;
            if (supervision != null) {
                progress = supervision.getStatus() == SupervisionStatus.ACCEPTED
                        ? Progress.ASSIGNED : Progress.SUPERVISOR_PROPOSED;
                person = supervision.getFaculty();
            } else if (team != null) {
                progress = Progress.IN_TEAM;
            } else if (asked.containsKey(s.getId())) {
                progress = Progress.REQUESTED;
                person = asked.get(s.getId());
            } else {
                progress = idea.containsKey(s.getId()) ? Progress.IDEA : Progress.NOTHING_YET;
            }
            return new Participant(s.getId(), s.getName(), s.getEmail(),
                    idea.containsKey(s.getId()) ? idea.get(s.getId()).getTitle() : null, progress,
                    person == null ? null : person.getName());
        }).toList();
    }
}
