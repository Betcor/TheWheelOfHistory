package kolo.engine.content.event;

import kolo.engine.error.Checks;

/** Ключ події в контенті ({@code snake_case}). Після випуску не змінюється й не видаляється (ADR 0018). */
public record EventId(String value) implements Comparable<EventId> {

    public EventId {
        Checks.snakeCase("event_id", value);
    }

    @Override
    public int compareTo(EventId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
