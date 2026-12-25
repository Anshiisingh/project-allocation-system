package dev.allocation.people;

import dev.allocation.account.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Supervisors keep their own profile up to date. */
@RestController
@RequestMapping("/api/profile")
@PreAuthorize("hasRole('FACULTY')")
public class ProfileController {

    private final FacultyRepository faculty;

    ProfileController(FacultyRepository faculty) {
        this.faculty = faculty;
    }

    @GetMapping
    public PeopleController.FacultyView mine(@AuthenticationPrincipal CurrentUser user) {
        return PeopleController.FacultyView.of(faculty.findById(user.facultyId()).orElseThrow());
    }

    @PutMapping
    @Transactional
    public PeopleController.FacultyView update(@Valid @RequestBody PeopleController.FacultyProfile body,
                                               @AuthenticationPrincipal CurrentUser user) {
        Faculty me = faculty.findById(user.facultyId()).orElseThrow();
        body.applyTo(me);
        return PeopleController.FacultyView.of(me);
    }
}
