package kolo.engine.state;

import kolo.engine.error.Checks;

/**
 * Історія спрацювань події в конкретній області: скільки разів і на якому ході востаннє.
 *
 * @param count кількість спрацювань ({@code ≥ 1})
 * @param lastTurn хід останнього спрацювання ({@code ≥ 0})
 */
public record FiredEventRecord(int count, int lastTurn) {

    public FiredEventRecord {
        Checks.inRange("fired_event.count", count, 1, Integer.MAX_VALUE);
        Checks.inRange("fired_event.last_turn", lastTurn, 0, Integer.MAX_VALUE);
    }

    /** Новий запис після чергового спрацювання на ході {@code turn}. */
    public FiredEventRecord firedAt(int turn) {
        return new FiredEventRecord(Math.addExact(count, 1), turn);
    }
}
