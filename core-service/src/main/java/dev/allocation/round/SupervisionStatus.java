package dev.allocation.round;

import java.util.EnumSet;
import java.util.Set;

public enum SupervisionStatus {
    PROPOSED, ACCEPTED, DECLINED, REPLACED;

    /** The states that hold a team's supervisor slot and use up a supervisor's capacity. */
    public static final Set<SupervisionStatus> LIVE = EnumSet.of(PROPOSED, ACCEPTED);
}
