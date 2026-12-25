package dev.allocation.round;

import static dev.allocation.round.RoundStatus.ACTIVE;
import static dev.allocation.round.RoundStatus.CLOSED;
import static dev.allocation.round.RoundStatus.GROUPED;
import static dev.allocation.round.RoundStatus.MATCHED;

import dev.allocation.account.CurrentUser;
import dev.allocation.audit.AuditLog;
import dev.allocation.common.ApiException;
import dev.allocation.people.Student;
import dev.allocation.people.StudentRepository;
import dev.allocation.report.ReportRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class RoundService {

    private final RoundRepository rounds;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final StudentRepository students;
    private final ReportRepository reports;
    private final EvaluationRepository evaluations;
    private final AuditLog audit;

    RoundService(RoundRepository rounds, TeamRepository teams, SupervisionRepository supervisions,
                 StudentRepository students, ReportRepository reports,
                 EvaluationRepository evaluations, AuditLog audit) {
        this.rounds = rounds;
        this.teams = teams;
        this.supervisions = supervisions;
        this.students = students;
        this.reports = reports;
        this.evaluations = evaluations;
        this.audit = audit;
    }

    /** @param studentIds who takes part; null or empty enrols every student */
    public long create(String name, int teamSize, double skillWeight, String academicYear,
                       String semester, boolean protectWeak, Set<Long> studentIds,
                       CurrentUser actor) {
        boolean everyone = studentIds == null || studentIds.isEmpty();
        List<Student> enrolled = everyone ? students.findAll() : students.findAllById(studentIds);
        if (!everyone && enrolled.size() != studentIds.size()) {
            throw ApiException.notFound("One or more students");
        }
        if (enrolled.isEmpty()) {
            throw ApiException.conflict("Add students before creating a round");
        }
        AllocationRound round = rounds.save(
                new AllocationRound(name, teamSize, skillWeight, academicYear, semester, protectWeak,
                        enrolled));
        audit.record(round.getId(), actor.email(), "CREATED", enrolled.size() + " students enrolled");
        return round.getId();
    }

    public void swap(long roundId, long firstStudent, long secondStudent, CurrentUser actor) {
        lock(roundId).require(GROUPED);
        Map<Long, TeamMember> members = teams.members(roundId, List.of(firstStudent, secondStudent))
                .stream().collect(Collectors.toMap(m -> m.getStudent().getId(), Function.identity()));
        if (members.size() != 2) {
            throw ApiException.notFound("One of the students in this round");
        }
        TeamMember a = members.get(firstStudent);
        TeamMember b = members.get(secondStudent);
        Team teamA = a.getTeam();
        Team teamB = b.getTeam();
        if (teamA.getId().equals(teamB.getId())) {
            throw ApiException.conflict("Both students are already in the same team");
        }
        if (teamA.isSelfChosen() || teamB.isSelfChosen()) {
            throw ApiException.conflict("One of them has a project that was arranged with a supervisor");
        }
        a.moveTo(teamB);
        b.moveTo(teamA);
        teamA.clearScores();
        teamB.clearScores();
        audit.record(roundId, actor.email(), "SWAPPED", a.getStudent().getName() + " (team "
                + teamA.getNumber() + ") with " + b.getStudent().getName() + " (team "
                + teamB.getNumber() + ")");
    }

    public void setTopic(long teamId, String title, String description, CurrentUser actor) {
        AllocationRound round = lock(teams.roundIdOf(teamId)
                .orElseThrow(() -> ApiException.notFound("Team")));
        round.require(GROUPED, MATCHED);
        if (supervisions.findByTeamIdAndStatusIn(teamId, SupervisionStatus.LIVE).isPresent()) {
            throw ApiException.conflict("The topic is fixed once a supervisor has been proposed");
        }
        Team team = teams.findById(teamId).orElseThrow();
        team.setTopic(title, description);
        audit.record(round.getId(), actor.email(), "TOPIC_SET",
                "Team " + team.getNumber() + ": " + title);
    }

    public void activate(long roundId, CurrentUser actor) {
        AllocationRound round = lock(roundId);
        round.require(MATCHED);
        long accepted = supervisions.findByTeamRoundIdOrderById(roundId).stream()
                .filter(s -> s.getStatus() == SupervisionStatus.ACCEPTED).count();
        long total = teams.findByRoundIdOrderByNumber(roundId).size();
        if (accepted < total) {
            throw ApiException.conflict((total - accepted) + " of " + total
                    + " teams do not have an accepted supervisor yet");
        }
        round.moveTo(ACTIVE);
        audit.record(roundId, actor.email(), "ACTIVATED", "Reports are open");
    }

    public void close(long roundId, CurrentUser actor) {
        AllocationRound round = lock(roundId);
        round.require(ACTIVE);
        Set<Long> finished = new HashSet<>(reports.teamsWithApprovedFinal(roundId));
        long total = teams.findByRoundIdOrderByNumber(roundId).size();
        if (finished.size() < total) {
            throw ApiException.conflict((total - finished.size()) + " of " + total
                    + " teams do not have an approved final report yet");
        }
        long unmarked = evaluations.findByTeamRoundIdOrderById(roundId).stream()
                .filter(e -> e.getMark() == null).count();
        if (unmarked > 0) {
            throw ApiException.conflict(unmarked + " panel marks are still missing");
        }
        round.moveTo(CLOSED);
        audit.record(roundId, actor.email(), "CLOSED", "All final reports approved and marked");
    }

    private AllocationRound lock(long roundId) {
        return rounds.lock(roundId).orElseThrow(() -> ApiException.notFound("Round"));
    }
}
