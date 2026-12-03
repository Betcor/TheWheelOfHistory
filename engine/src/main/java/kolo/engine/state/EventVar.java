package kolo.engine.state;

import java.util.Objects;
import java.util.Optional;
import kolo.engine.content.event.VarType;
import kolo.engine.error.Checks;

/**
 * Типізоване значення змінної події, що передається ланцюгом ({@code queue_event} / {@code trigger_event}),
 * зберігається в черзі й очікуваних виборах (ADR 0018).
 */
public sealed interface EventVar
        permits EventVar.Country, EventVar.Province, EventVar.Religion, EventVar.Person, EventVar.Text {

    VarType type();

    /** Перетворює значення на область події, якщо його тип може бути областю. */
    default Optional<EventTarget> toTarget() {
        return switch (this) {
            case Country(CountryId id) -> Optional.of(EventTarget.of(id));
            case Province(ProvinceId id) -> Optional.of(EventTarget.of(id));
            case Religion(ReligionId id) -> Optional.of(EventTarget.of(id));
            case Person ignored -> Optional.empty();
            case Text ignored -> Optional.empty();
        };
    }

    static Country of(CountryId id) {
        return new Country(id);
    }

    static Province of(ProvinceId id) {
        return new Province(id);
    }

    static Religion of(ReligionId id) {
        return new Religion(id);
    }

    static Person of(PersonId id) {
        return new Person(id);
    }

    static Text of(String text) {
        return new Text(text);
    }

    static Optional<EventVar> fromTarget(EventTarget target) {
        return switch (target) {
            case EventTarget.World ignored -> Optional.empty();
            case EventTarget.Country(CountryId id) -> Optional.of(of(id));
            case EventTarget.Province(ProvinceId id) -> Optional.of(of(id));
            case EventTarget.Religion(ReligionId id) -> Optional.of(of(id));
        };
    }

    record Country(CountryId id) implements EventVar {
        public Country {
            Objects.requireNonNull(id, "id");
        }

        @Override
        public VarType type() {
            return VarType.COUNTRY;
        }
    }

    record Province(ProvinceId id) implements EventVar {
        public Province {
            Objects.requireNonNull(id, "id");
        }

        @Override
        public VarType type() {
            return VarType.PROVINCE;
        }
    }

    record Religion(ReligionId id) implements EventVar {
        public Religion {
            Objects.requireNonNull(id, "id");
        }

        @Override
        public VarType type() {
            return VarType.RELIGION;
        }
    }

    record Person(PersonId id) implements EventVar {
        public Person {
            Objects.requireNonNull(id, "id");
        }

        @Override
        public VarType type() {
            return VarType.PERSON;
        }
    }

    record Text(String value) implements EventVar {
        public Text {
            Checks.notBlank("event_var.text", value);
        }

        @Override
        public VarType type() {
            return VarType.TEXT;
        }
    }
}
