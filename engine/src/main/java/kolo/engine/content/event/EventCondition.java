package kolo.engine.content.event;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.TreeSet;
import kolo.engine.content.AspectId;
import kolo.engine.content.DogmaId;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.Development;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.Stat;
import kolo.engine.state.TechBranch;

/**
 * Дерево умов події: логічні операції, перевірки поточного стану й квантори над іншими областями
 * (ADR 0018, {@code docs/EVENTS.md §4}).
 *
 * <p>Словник перевірок закритий і поповнюється разом із системами гри.
 */
public sealed interface EventCondition
        permits EventCondition.All,
                EventCondition.Any,
                EventCondition.Not,
                EventCondition.HasTag,
                EventCondition.HasAnyTag,
                EventCondition.LacksTag,
                EventCondition.StatCheck,
                EventCondition.IdeologyCheck,
                EventCondition.SubIdeologyCheck,
                EventCondition.DevelopmentCheck,
                EventCondition.NuclearCheck,
                EventCondition.SecularCheck,
                EventCondition.ReligionRefCheck,
                EventCondition.ReligionAspectCheck,
                EventCondition.ReligionDogmaCheck,
                EventCondition.YearCheck,
                EventCondition.TurnCheck,
                EventCondition.FlagCheck,
                EventCondition.WorldFlagCheck,
                EventCondition.CounterCheck,
                EventCondition.WorldCounterCheck,
                EventCondition.EventFiredCheck,
                EventCondition.ControlCheck,
                EventCondition.AnyCountry,
                EventCondition.AllCountries,
                EventCondition.CountCountries,
                EventCondition.AnyNeighbor,
                EventCondition.AnyProvince,
                EventCondition.AnyReligion,
                EventCondition.InScope {

    /** Початковий рік гри — нижня межа перевірки {@code year}. */
    int START_YEAR = 1970;

    record All(List<EventCondition> conditions) implements EventCondition {
        public All {
            conditions = nonEmpty("conditions.all", conditions);
        }
    }

    record Any(List<EventCondition> conditions) implements EventCondition {
        public Any {
            conditions = nonEmpty("conditions.any", conditions);
        }
    }

    record Not(EventCondition condition) implements EventCondition {
        public Not {
            Objects.requireNonNull(condition, "condition");
        }
    }

    record HasTag(String tag) implements EventCondition {
        public HasTag {
            Checks.snakeCase("conditions.has_tag", tag);
        }
    }

    record HasAnyTag(List<String> tags) implements EventCondition {
        public HasAnyTag {
            tags = uniqueTags("conditions.has_any_tag", tags);
        }
    }

    record LacksTag(String tag) implements EventCondition {
        public LacksTag {
            Checks.snakeCase("conditions.lacks_tag", tag);
        }
    }

    record StatCheck(Stat stat, LongRange range) implements EventCondition {
        public StatCheck {
            Objects.requireNonNull(stat, "stat");
            Objects.requireNonNull(range, "range");
            range.checkWithin("conditions.stat", stat.min(), stat.max());
        }
    }

    record IdeologyCheck(List<IdeologyId> ideologies) implements EventCondition {
        public IdeologyCheck {
            ideologies = uniqueNonEmpty("conditions.ideology", ideologies);
        }
    }

    record SubIdeologyCheck(List<SubIdeologyId> subIdeologies) implements EventCondition {
        public SubIdeologyCheck {
            subIdeologies = uniqueNonEmpty("conditions.sub_ideology", subIdeologies);
        }
    }

    record DevelopmentCheck(TechBranch branch, LongRange range) implements EventCondition {
        public DevelopmentCheck {
            Objects.requireNonNull(branch, "branch");
            Objects.requireNonNull(range, "range");
            range.checkWithin("conditions.development", Development.MIN, Development.MAX);
        }
    }

    record NuclearCheck(List<NuclearStatus> statuses) implements EventCondition {
        public NuclearCheck {
            statuses = uniqueNonEmpty("conditions.nuclear", statuses);
        }
    }

    record SecularCheck(boolean secular) implements EventCondition {}

    record ReligionRefCheck(VarRef religion) implements EventCondition {
        public ReligionRefCheck {
            Objects.requireNonNull(religion, "religion");
        }
    }

    record ReligionAspectCheck(List<AspectId> aspects) implements EventCondition {
        public ReligionAspectCheck {
            aspects = uniqueNonEmpty("conditions.religion_aspect", aspects);
        }
    }

    record ReligionDogmaCheck(List<DogmaId> dogmas) implements EventCondition {
        public ReligionDogmaCheck {
            dogmas = uniqueNonEmpty("conditions.religion_dogma", dogmas);
        }
    }

    record YearCheck(LongRange range) implements EventCondition {
        public YearCheck {
            Objects.requireNonNull(range, "range");
            range.checkWithin("conditions.year", START_YEAR, Integer.MAX_VALUE);
        }
    }

    record TurnCheck(LongRange range) implements EventCondition {
        public TurnCheck {
            Objects.requireNonNull(range, "range");
            range.checkWithin("conditions.turn", 0, Integer.MAX_VALUE);
        }
    }

    record FlagCheck(String flag) implements EventCondition {
        public FlagCheck {
            Checks.snakeCase("conditions.flag", flag);
        }
    }

    record WorldFlagCheck(String flag) implements EventCondition {
        public WorldFlagCheck {
            Checks.snakeCase("conditions.world_flag", flag);
        }
    }

    record CounterCheck(String counter, LongRange range) implements EventCondition {
        public CounterCheck {
            Checks.snakeCase("conditions.counter", counter);
            Objects.requireNonNull(range, "range");
        }
    }

    record WorldCounterCheck(String counter, LongRange range) implements EventCondition {
        public WorldCounterCheck {
            Checks.snakeCase("conditions.world_counter", counter);
            Objects.requireNonNull(range, "range");
        }
    }

    record EventFiredCheck(EventId eventId, OptionalInt withinYears) implements EventCondition {
        public EventFiredCheck {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(withinYears, "withinYears");
            if (withinYears.isPresent()) {
                Checks.inRange("conditions.event_fired.within_years", withinYears.getAsInt(), 1, Integer.MAX_VALUE);
            }
        }
    }

    /** {@code player == true} відповідає {@code is_player: true} / {@code is_npc: false}. */
    record ControlCheck(boolean player) implements EventCondition {}

    record AnyCountry(EventCondition condition) implements EventCondition {
        public AnyCountry {
            Objects.requireNonNull(condition, "condition");
        }
    }

    record AllCountries(EventCondition condition) implements EventCondition {
        public AllCountries {
            Objects.requireNonNull(condition, "condition");
        }
    }

    record CountCountries(EventCondition where, LongRange count) implements EventCondition {
        public CountCountries {
            Objects.requireNonNull(where, "where");
            Objects.requireNonNull(count, "count");
            count.checkWithin("conditions.count_countries", 0, Integer.MAX_VALUE);
        }
    }

    record AnyNeighbor(EventCondition condition) implements EventCondition {
        public AnyNeighbor {
            Objects.requireNonNull(condition, "condition");
        }
    }

    record AnyProvince(EventCondition condition) implements EventCondition {
        public AnyProvince {
            Objects.requireNonNull(condition, "condition");
        }
    }

    record AnyReligion(EventCondition condition) implements EventCondition {
        public AnyReligion {
            Objects.requireNonNull(condition, "condition");
        }
    }

    record InScope(VarRef target, EventCondition condition) implements EventCondition {
        public InScope {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(condition, "condition");
        }
    }

    private static <T> List<T> nonEmpty(String field, List<T> items) {
        Objects.requireNonNull(items, field);
        if (items.isEmpty()) {
            throw new ValidationException(ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", field));
        }
        return List.copyOf(items);
    }

    private static <T extends Comparable<T>> List<T> uniqueNonEmpty(String field, List<T> items) {
        List<T> copy = nonEmpty(field, items);
        TreeSet<T> seen = new TreeSet<>();
        for (T item : copy) {
            if (!seen.add(item)) {
                throw new ValidationException(ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", field, "value", item));
            }
        }
        return copy;
    }

    private static List<String> uniqueTags(String field, List<String> tags) {
        List<String> copy = nonEmpty(field, tags);
        TreeSet<String> seen = new TreeSet<>();
        for (String tag : copy) {
            Checks.snakeCase(field, tag);
            if (!seen.add(tag)) {
                throw new ValidationException(ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", field, "value", tag));
            }
        }
        return copy;
    }
}
