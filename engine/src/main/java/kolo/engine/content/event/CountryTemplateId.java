package kolo.engine.content.event;

import kolo.engine.error.Checks;

/** Ключ шаблону держави, яку створює подія ({@code snake_case}). */
public record CountryTemplateId(String value) implements Comparable<CountryTemplateId> {

    public CountryTemplateId {
        Checks.snakeCase("country_template_id", value);
    }

    @Override
    public int compareTo(CountryTemplateId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
