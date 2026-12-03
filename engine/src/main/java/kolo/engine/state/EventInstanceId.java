package kolo.engine.state;

import kolo.engine.error.Checks;

/**
 * Унікальний id екземпляра події у світі ({@code evt_0}, {@code evt_1}…); видається зі спільного лічильника
 * {@link WorldState#takeId()}.
 */
public record EventInstanceId(String value) implements Comparable<EventInstanceId> {

    public static final String PREFIX = "evt_";

    public EventInstanceId {
        EntityIds.check("event_instance_id", PREFIX, value);
    }

    public static EventInstanceId of(long number) {
        Checks.inRange("event_instance_id", number, 0, Long.MAX_VALUE);
        return new EventInstanceId(PREFIX + number);
    }

    public long number() {
        return EntityIds.number(PREFIX, value);
    }

    @Override
    public int compareTo(EventInstanceId other) {
        return Long.compare(number(), other.number());
    }

    @Override
    public String toString() {
        return value;
    }
}
