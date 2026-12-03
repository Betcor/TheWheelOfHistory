package kolo.engine.content.event;

import kolo.engine.error.Checks;

/** Ключ варіанта вибору в межах події ({@code snake_case}). */
public record EventChoiceId(String value) implements Comparable<EventChoiceId> {

    public EventChoiceId {
        Checks.snakeCase("event_choice_id", value);
    }

    @Override
    public int compareTo(EventChoiceId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
