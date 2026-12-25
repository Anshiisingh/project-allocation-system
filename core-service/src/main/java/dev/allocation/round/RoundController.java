package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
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

/** Actions answer with the round as it now stands, so clients need no second request. */
@RestController
@RequestMapping("/api")
class RoundController {

    record NewRound(@NotBlank @Size(max = 120) String name,
                    @Min(2) @Max(10) int teamSize,
                    @NotNull @Min(0) @Max(2) Double skillWeight,
                    @Size(max = 20) String academicYear,
                    @Size(max = 40) String semester,
                    Boolean protectWeak,
                    Set<@NotNull Long> studentIds) {
    }

    record HowToMatch(Boolean protectWeak) {
    }

    record Swap(@NotNull Long firstStudentId, @NotNull Long secondStudentId) {
    }

    record Topic(@NotBlank @Size(max = 200) String title,
                 @NotBlank @Size(max = 4000) String description) {
    }

    record NewSupervisor(@NotNull Long facultyId, @NotBlank @Size(max = 500) String reason) {
    }

    record NewPanels(@Min(1) @Max(5) int size) {
    }

    record Mark(@NotNull @Min(0) @Max(100) Integer mark, @NotBlank @Size(max = 2000) String comment) {
    }

    record Decline(@NotBlank @Size(max = 500) String reason) {
    }

    private final RoundService rounds;
    private final GroupingService grouping;
    private final MatchingService matching;
    private final PanelService panels;
    private final RoundViews views;
    private final Access access;

    RoundController(RoundService rounds, GroupingService grouping, MatchingService matching,
                    PanelService panels,
                    RoundViews views, Access access) {
        this.rounds = rounds;
        this.grouping = grouping;
        this.matching = matching;
        this.panels = panels;
        this.views = views;
        this.access = access;
    }

    @GetMapping("/rounds")
    List<RoundViews.RoundSummary> list(@AuthenticationPrincipal CurrentUser user) {
        return views.list(user);
    }

    @GetMapping("/rounds/{id}")
    RoundViews.RoundDetail get(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        return views.detail(id, user);
    }

    @PostMapping("/rounds")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail create(@Valid @RequestBody NewRound body,
                                  @AuthenticationPrincipal CurrentUser user) {
        long id = rounds.create(body.name(), body.teamSize(), body.skillWeight(),
                body.academicYear(), body.semester(), Boolean.TRUE.equals(body.protectWeak()), body.studentIds(), user);
        return views.detail(id, user);
    }

    @PostMapping("/rounds/{id}/group")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail group(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        grouping.group(id, user);
        return views.detail(id, user);
    }

    @PostMapping("/rounds/{id}/swap")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail swap(@PathVariable long id, @Valid @RequestBody Swap body,
                                @AuthenticationPrincipal CurrentUser user) {
        rounds.swap(id, body.firstStudentId(), body.secondStudentId(), user);
        return views.detail(id, user);
    }

    @PostMapping("/rounds/{id}/match")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail match(@PathVariable long id, @RequestBody(required = false) HowToMatch body,
                                 @AuthenticationPrincipal CurrentUser user) {
        matching.match(id, body == null ? null : body.protectWeak(), user);
        return views.detail(id, user);
    }

    @PostMapping("/rounds/{id}/activate")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail activate(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        rounds.activate(id, user);
        return views.detail(id, user);
    }

    @PostMapping("/rounds/{id}/panels")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail panels(@PathVariable long id, @Valid @RequestBody NewPanels body,
                                  @AuthenticationPrincipal CurrentUser user) {
        panels.form(id, body.size(), user);
        return views.detail(id, user);
    }

    @PostMapping("/evaluations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('FACULTY')")
    void mark(@PathVariable long id, @Valid @RequestBody Mark body,
              @AuthenticationPrincipal CurrentUser user) {
        panels.mark(id, body.mark(), body.comment(), user);
    }

    @PostMapping("/rounds/{id}/close")
    @PreAuthorize("hasRole('COORDINATOR')")
    RoundViews.RoundDetail close(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        rounds.close(id, user);
        return views.detail(id, user);
    }

    @PutMapping("/teams/{id}/topic")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void topic(@PathVariable long id, @Valid @RequestBody Topic body,
               @AuthenticationPrincipal CurrentUser user) {
        access.requireMember(id, user);
        rounds.setTopic(id, body.title(), body.description(), user);
    }

    @PutMapping("/teams/{id}/supervisor")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('COORDINATOR')")
    void supervisor(@PathVariable long id, @Valid @RequestBody NewSupervisor body,
                    @AuthenticationPrincipal CurrentUser user) {
        matching.setSupervisor(id, body.facultyId(), body.reason(), user);
    }

    @PostMapping("/supervisions/{id}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('FACULTY')")
    void accept(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
        matching.answer(id, true, null, user);
    }

    @PostMapping("/supervisions/{id}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('FACULTY')")
    void decline(@PathVariable long id, @Valid @RequestBody Decline body,
                 @AuthenticationPrincipal CurrentUser user) {
        matching.answer(id, false, body.reason(), user);
    }
}
