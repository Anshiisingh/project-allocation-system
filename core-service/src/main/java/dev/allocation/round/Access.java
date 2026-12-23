package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import dev.allocation.common.ApiException;
import org.springframework.stereotype.Component;

/**
 * Who may see or act on a team. Anything out of reach is reported as "not found", so ids cannot
 * be used to discover other people's teams.
 */
@Component
public class Access {

    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final EvaluationRepository evaluations;

    Access(TeamRepository teams, SupervisionRepository supervisions, EvaluationRepository evaluations) {
        this.teams = teams;
        this.supervisions = supervisions;
        this.evaluations = evaluations;
    }

    public boolean canSee(long teamId, CurrentUser user) {
        return switch (user.role()) {
            case COORDINATOR -> true;
            case STUDENT -> teams.isMember(teamId, user.studentId());
            case FACULTY -> supervises(teamId, user)
                    || evaluations.existsByTeamIdAndFacultyId(teamId, user.facultyId());
        };
    }

    public void requireSee(long teamId, CurrentUser user) {
        requireTeam(teams.existsById(teamId) && canSee(teamId, user));
    }

    public void requireMember(long teamId, CurrentUser user) {
        requireTeam(user.studentId() != null && teams.isMember(teamId, user.studentId()));
    }

    public void requireSupervisor(long teamId, CurrentUser user) {
        requireTeam(user.facultyId() != null && supervises(teamId, user));
    }

    private boolean supervises(long teamId, CurrentUser user) {
        return supervisions.findByTeamIdAndStatusIn(teamId, SupervisionStatus.LIVE)
                .filter(s -> s.getFaculty().getId().equals(user.facultyId())).isPresent();
    }

    private static void requireTeam(boolean ok) {
        if (!ok) {
            throw ApiException.notFound("Team");
        }
    }
}
