package kolo.engine.content.event;

import kolo.engine.error.Checks;

/** Ключ колеса наслідків події в контенті ({@code snake_case}). */
public record EventWheelId(String value) implements Comparable<EventWheelId> {

    public EventWheelId {
        Checks.snakeCase("event_wheel_id", value);
    }

    @Override
    public int compareTo(EventWheelId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
