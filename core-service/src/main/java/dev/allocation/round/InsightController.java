package dev.allocation.round;

import dev.allocation.account.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Questions about the matching. All but the last one only read. */
@RestController
@RequestMapping("/api")
@PreAuthorize("hasRole('COORDINATOR')")
class InsightController {

    record Agreed(@NotNull Long facultyId, @NotBlank @Size(max = 500) String reason,
                  @NotEmpty Set<InsightService.@NotNull Pair> moves) {
    }

    private final InsightService insight;

    InsightController(InsightService insight) {
        this.insight = insight;
    }

    @GetMapping("/rounds/{id}/match-options")
    List<InsightService.Option> compare(@PathVariable long id) {
        return insight.compare(id);
    }

    @GetMapping("/rounds/{id}/bottlenecks")
    InsightService.Bottlenecks bottlenecks(@PathVariable long id) {
        return insight.bottlenecks(id);
    }

    @GetMapping("/teams/{id}/what-if")
    InsightService.WhatIf whatIf(@PathVariable long id, @RequestParam long facultyId) {
        return insight.whatIf(id, facultyId);
    }

    @PostMapping("/teams/{id}/what-if")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void apply(@PathVariable long id, @Valid @RequestBody Agreed body,
               @AuthenticationPrincipal CurrentUser user) {
        insight.apply(id, body.facultyId(), body.reason(), body.moves(), user);
    }
}
