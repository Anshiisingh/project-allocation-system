package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import dev.allocation.people.Faculty;
import dev.allocation.people.FacultyRepository;
import dev.allocation.people.StudentRepository;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The figures on the start pages. Everything is counted when asked for, over all open rounds. */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    public record Workload(long facultyId, String name, long teams, int capacity) {
    }

    public record Overview(long students, long faculty, long teams, long accepted, long proposed,
                           long withoutSupervisor, long pendingRequests, List<Workload> workload) {
    }

    public record MyWork(long teams, int capacity, long pendingRequests, long completedProjects) {
    }

    private final StudentRepository students;
    private final FacultyRepository faculty;
    private final TeamRepository teams;
    private final SupervisionRepository supervisions;
    private final SupervisionRequestRepository requests;
    private final Places places;

    DashboardController(StudentRepository students, FacultyRepository faculty, TeamRepository teams,
                        SupervisionRepository supervisions, SupervisionRequestRepository requests,
                        Places places) {
        this.students = students;
        this.faculty = faculty;
        this.teams = teams;
        this.supervisions = supervisions;
        this.requests = requests;
        this.places = places;
    }

    @GetMapping("/overview")
    @PreAuthorize("hasRole('COORDINATOR')")
    @Transactional(readOnly = true)
    public Overview overview() {
        long all = teams.countInOpenRounds();
        long accepted = supervisions.countInOpenRounds(SupervisionStatus.ACCEPTED);
        long proposed = supervisions.countInOpenRounds(SupervisionStatus.PROPOSED);
        Map<Long, Long> used = places.used();
        List<Workload> workload = faculty.findAll(Sort.by("name")).stream()
                .map(f -> new Workload(f.getId(), f.getName(), used.getOrDefault(f.getId(), 0L),
                        f.getCapacity())).toList();
        return new Overview(students.count(), workload.size(), all, accepted, proposed,
                all - accepted - proposed, requests.countByStatus(SupervisionRequest.Status.PENDING),
                workload);
    }

    @GetMapping("/my-work")
    @PreAuthorize("hasRole('FACULTY')")
    @Transactional(readOnly = true)
    public MyWork myWork(@AuthenticationPrincipal CurrentUser user) {
        Faculty me = faculty.findById(user.facultyId()).orElseThrow();
        return new MyWork(places.used().getOrDefault(me.getId(), 0L), me.getCapacity(),
                requests.countByFacultyIdAndStatus(me.getId(), SupervisionRequest.Status.PENDING),
                supervisions.countCompleted(me.getId()));
    }
}
