package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Students choosing a supervisor, and supervisors answering them. */
@RestController
@RequestMapping("/api")
class SelectionController {

    record Deadline(@NotNull @Future Instant deadline) {
    }

    record Idea(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 4000) String description) {
    }

    record Choice(@NotNull Long facultyId) {
    }

    record Refusal(@NotBlank @Size(max = 500) String reason) {
    }

    private final SelectionService selection;
    private final SelectionViews selectionViews;
    private final RoundViews roundViews;

    SelectionController(SelectionService selection, SelectionViews selectionViews, RoundViews roundViews) {
        this.selection = selection;
        this.selectionViews = selectionViews;
        this.roundViews = roundViews;
    }

    @PutMapping("/rounds/{id}/selection")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail open(@PathVariable long id, @Valid @RequestBody Deadline body,
                                @AuthenticationPrincipal CurrentUser user) {
        selection.open(id, body.deadline(), user);
        return roundViews.detail(id, user);
    }

    @PostMapping("/rounds/{id}/selection/end")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail end(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        selection.end(id, user);
        return roundViews.detail(id, user);
    }

    @GetMapping("/rounds/{id}/participants")
    @PreAuthorize("hasRole('COORDINATOR')")
    List<SelectionViews.Participant> participants(@PathVariable long id) {
        return selectionViews.participants(id);
    }

    @GetMapping("/rounds/{id}/my-selection")
    @PreAuthorize("hasRole('STUDENT')")
    SelectionViews.MySelection mine(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        return selectionViews.mine(id, user);
    }

    @PutMapping("/rounds/{id}/idea")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('STUDENT')")
    void idea(@PathVariable long id, @Valid @RequestBody Idea body,
              @AuthenticationPrincipal CurrentUser user) {
        selection.saveIdea(id, body.title(), body.description(), user);
    }

    @GetMapping("/rounds/{id}/recommendations")
    @PreAuthorize("hasRole('STUDENT')")
    List<SelectionService.Recommendation> recommendations(@PathVariable long id,
                                                          @AuthenticationPrincipal CurrentUser user) {
        return selection.recommend(id, user);
    }

    @PostMapping("/rounds/{id}/requests")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('STUDENT')")
    void request(@PathVariable long id, @Valid @RequestBody Choice body,
                 @AuthenticationPrincipal CurrentUser user) {
        selection.request(id, body.facultyId(), user);
    }

    @PostMapping("/requests/{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('STUDENT')")
    void withdraw(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        selection.withdraw(id, user);
    }

    @GetMapping("/requests")
    @PreAuthorize("hasRole('FACULTY')")
    List<SelectionViews.IncomingRequest> incoming(@AuthenticationPrincipal CurrentUser user) {
        return selectionViews.incoming(user);
    }

    @PostMapping("/requests/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('FACULTY')")
    void approve(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        selection.answer(id, true, null, user);
    }

    @PostMapping("/requests/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('FACULTY')")
    void reject(@PathVariable long id, @Valid @RequestBody Refusal body,
                @AuthenticationPrincipal CurrentUser user) {
        selection.answer(id, false, body.reason(), user);
    }
}
