package kolo.engine.state;

import java.util.Objects;
import kolo.engine.content.event.EventScope;

/**
 * Конкретна ціль (екземпляр області) події: увесь світ, держава, провінція або релігія.
 *
 * <p>Порівняння строго детерміноване: спершу вид області, далі id сутності.
 */
public sealed interface EventTarget extends Comparable<EventTarget>
        permits EventTarget.World, EventTarget.Country, EventTarget.Province, EventTarget.Religion {

    World WORLD = new World();

    EventScope scope();

    /** Канонічний ключ для RNG, снапшотів і звітів: {@code world}, {@code cty_0}, {@code prv_5}, {@code rel_1}. */
    String key();

    static World world() {
        return WORLD;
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

    @Override
    default int compareTo(EventTarget other) {
        int byScope = Integer.compare(scope().ordinal(), other.scope().ordinal());
        if (byScope != 0) {
            return byScope;
        }
        return switch (this) {
            case World ignored -> 0;
            case Country(CountryId id) -> id.compareTo(((Country) other).id());
            case Province(ProvinceId id) -> id.compareTo(((Province) other).id());
            case Religion(ReligionId id) -> id.compareTo(((Religion) other).id());
        };
    }

    record World() implements EventTarget {
        @Override
        public EventScope scope() {
            return EventScope.WORLD;
        }

        @Override
        public String key() {
            return "world";
        }
    }

    record Country(CountryId id) implements EventTarget {
        public Country {
            Objects.requireNonNull(id, "id");
        }

        @Override
        public EventScope scope() {
            return EventScope.COUNTRY;
        }

        @Override
        public String key() {
            return id.value();
        }
    }

    record Province(ProvinceId id) implements EventTarget {
        public Province {
            Objects.requireNonNull(id, "id");
        }

        @Override
        public EventScope scope() {
            return EventScope.PROVINCE;
        }

        @Override
        public String key() {
            return id.value();
        }
    }

    record Religion(ReligionId id) implements EventTarget {
        public Religion {
            Objects.requireNonNull(id, "id");
        }

        @Override
        public EventScope scope() {
            return EventScope.RELIGION;
        }

        @Override
        public String key() {
            return id.value();
        }
    }
}
