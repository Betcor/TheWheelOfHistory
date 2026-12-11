package kolo.engine.content;

import kolo.engine.error.Checks;

/** Ключ будівлі в контенті ({@code snake_case}). */
public record BuildingId(String value) implements Comparable<BuildingId> {

    public BuildingId {
        Checks.snakeCase("building_id", value);
    }

    @Override
    public int compareTo(BuildingId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
