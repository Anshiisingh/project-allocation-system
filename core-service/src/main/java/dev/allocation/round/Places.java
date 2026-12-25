package dev.allocation.round;

import dev.allocation.people.Faculty;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** How much room each supervisor has left, counting every round that is still open. */
@Component
class Places {

    private final SupervisionRepository supervisions;

    Places(SupervisionRepository supervisions) {
        this.supervisions = supervisions;
    }

    Map<Long, Long> used() {
        return supervisions.loads().stream().collect(Collectors.toMap(
                SupervisionRepository.Load::facultyId, SupervisionRepository.Load::teams));
    }

    /** Lock the supervisors first if the answer is used to give a place away. */
    Map<Long, Integer> free(Iterable<Faculty> members) {
        Map<Long, Long> used = used();
        Map<Long, Integer> free = new HashMap<>();
        for (Faculty f : members) {
            free.put(f.getId(), (int) Math.max(0, f.getCapacity() - used.getOrDefault(f.getId(), 0L)));
        }
        return free;
    }
}
