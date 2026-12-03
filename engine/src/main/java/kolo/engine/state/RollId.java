package kolo.engine.state;

import kolo.engine.error.Checks;

/**
 * Унікальний id запису обертання колеса в ході ({@code rol_0}, {@code rol_1}…); видається зі спільного лічильника
 * {@link WorldState#takeId()}.
 */
public record RollId(String value) implements Comparable<RollId> {

    public static final String PREFIX = "rol_";

    public RollId {
        EntityIds.check("roll_id", PREFIX, value);
    }

    public static RollId of(long number) {
        Checks.inRange("roll_id", number, 0, Long.MAX_VALUE);
        return new RollId(PREFIX + number);
    }

    public long number() {
        return EntityIds.number(PREFIX, value);
    }

    @Override
    public int compareTo(RollId other) {
        return Long.compare(number(), other.number());
    }

    @Override
    public String toString() {
        return value;
    }
}
