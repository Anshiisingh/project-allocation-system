package dev.allocation.round;

import dev.allocation.common.ApiException;
import dev.allocation.nlp.Nlp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Re-checks every result from the NLP service before it is saved. The rules are simple to verify
 * even though a good answer is hard to compute, so nothing here trusts the algorithm.
 */
final class AllocationCheck {

    private AllocationCheck() {
    }

    static void teams(List<Nlp.TeamOut> teams, Set<Long> enrolled, int maxSize) {
        List<Long> placed = teams.stream().flatMap(t -> t.studentIds().stream()).toList();
        require(placed.size() == enrolled.size() && enrolled.equals(new HashSet<>(placed)),
                "every student must be in exactly one team");
        require(teams.stream().allMatch(t -> !t.studentIds().isEmpty() && t.studentIds().size() <= maxSize),
                "no team may be empty or larger than " + maxSize);
    }

    static void matches(List<Nlp.MatchOut> matches, Set<Long> teams, Map<Long, Integer> freePlaces,
                        Collection<Nlp.TeamFaculty> declined) {
        List<Long> matched = matches.stream().map(Nlp.MatchOut::teamId).toList();
        require(matched.size() == teams.size() && teams.equals(new HashSet<>(matched)),
                "every team must get exactly one supervisor");
        Map<Long, Long> load = matches.stream().map(Nlp.MatchOut::facultyId)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        load.forEach((faculty, count) -> require(count <= freePlaces.getOrDefault(faculty, 0),
                "supervisor " + faculty + " has fewer free places than teams"));
        List<Nlp.TeamFaculty> pairs = new ArrayList<>();
        matches.forEach(m -> pairs.add(new Nlp.TeamFaculty(m.teamId(), m.facultyId())));
        require(pairs.stream().noneMatch(declined::contains),
                "a supervisor may not be proposed again to a team they declined");
    }

    static void panels(List<Nlp.PanelOut> panels, Map<Long, Long> supervisorByTeam, int size,
                       int maxLoad) {
        List<Long> teams = panels.stream().map(Nlp.PanelOut::teamId).toList();
        require(teams.size() == supervisorByTeam.size()
                        && supervisorByTeam.keySet().equals(new HashSet<>(teams)),
                "every team must get exactly one panel");
        Map<Long, Integer> load = new HashMap<>();
        for (Nlp.PanelOut panel : panels) {
            Set<Long> people = panel.evaluators().stream().map(Nlp.Candidate::facultyId)
                    .collect(Collectors.toSet());
            require(people.size() == size && panel.evaluators().size() == size,
                    "every panel must have " + size + " different evaluators");
            require(!people.contains(supervisorByTeam.get(panel.teamId())),
                    "supervisors may not evaluate their own team");
            people.forEach(p -> load.merge(p, 1, Integer::sum));
        }
        require(load.values().stream().allMatch(n -> n <= maxLoad),
                "nobody may be on more than " + maxLoad + " panels");
    }

    private static void require(boolean ok, String rule) {
        if (!ok) {
            throw ApiException.conflict("The allocation was rejected: " + rule
                    + ". If something changed meanwhile, run it again.");
        }
    }
}
