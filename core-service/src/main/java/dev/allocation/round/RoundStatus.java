package dev.allocation.round;

/**
 * DRAFT: students enrolled. SELECTING: students may ask a supervisor themselves until the deadline
 * (this phase can be left out). GROUPED: teams exist. MATCHED: supervisors proposed.
 * ACTIVE: every supervisor accepted, reports are open. CLOSED: every final report approved.
 */
public enum RoundStatus { DRAFT, SELECTING, GROUPED, MATCHED, ACTIVE, CLOSED }
