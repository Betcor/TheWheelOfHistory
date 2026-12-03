package kolo.engine.content.event;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;

/**
 * Опис події з файлів {@code events/**} (ADR 0018, {@code docs/EVENTS.md §2}).
 */
public record EventDef(
        EventId id,
        EventScope scope,
        EventTrigger trigger,
        Optional<EventCondition> conditions,
        int weight,
        SortedMap<String, Integer> weightTags,
        EventOnce once,
        int cooldown,
        List<EventId> exclusiveWith,
        EventVisibility visibility,
        int importance,
        boolean extraordinary,
        EventText title,
        EventText text,
        List<EventChoiceDef> choices,
        Optional<EventWheelId> outcomeWheel,
        List<EffectDef> effects,
        boolean deprecated) {

    public static final int MAX_WEIGHT = 10_000;
    public static final int MIN_CHOICES = 2;
    public static final int MAX_CHOICES = 5;

    public EventDef {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(conditions, "conditions");
        Objects.requireNonNull(once, "once");
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(outcomeWheel, "outcomeWheel");
        Objects.requireNonNull(effects, "effects");
        Objects.requireNonNull(choices, "choices");
        Objects.requireNonNull(exclusiveWith, "exclusiveWith");

        String prefix = "event." + id;
        if (trigger instanceof EventTrigger.Pool(EventPool pool)) {
            if (!pool.allows(scope)) {
                throw new ValidationException(
                        ErrorCode.CONFLICTING_FIELDS,
                        ErrorDetails.of("field", prefix + ".trigger.pool", "value", scope.key()));
            }
            Checks.inRange(prefix + ".weight", weight, 1, MAX_WEIGHT);
        } else {
            if (weight != 0) {
                throw new ValidationException(
                        ErrorCode.CONFLICTING_FIELDS, ErrorDetails.of("field", prefix + ".weight", "value", "trigger"));
            }
        }

        TreeMap<String, Integer> bonuses = new TreeMap<>();
        if (weightTags != null) {
            for (Map.Entry<String, Integer> entry : weightTags.entrySet()) {
                Checks.snakeCase(prefix + ".weight_tags", entry.getKey());
                Integer value = entry.getValue();
                if (value == null) {
                    throw new ValidationException(
                            ErrorCode.BLANK_VALUE, ErrorDetails.of("field", prefix + ".weight_tags." + entry.getKey()));
                }
                Checks.inRange(prefix + ".weight_tags." + entry.getKey(), value, -MAX_WEIGHT, MAX_WEIGHT);
                bonuses.put(entry.getKey(), value);
            }
        }
        if (!bonuses.isEmpty() && !(trigger instanceof EventTrigger.Pool)) {
            throw new ValidationException(
                    ErrorCode.CONFLICTING_FIELDS,
                    ErrorDetails.of("field", prefix + ".weight_tags", "value", "trigger"));
        }
        weightTags = Collections.unmodifiableSortedMap(bonuses);

        Checks.inRange(prefix + ".cooldown", cooldown, 0, Integer.MAX_VALUE);
        if (cooldown > 0 && once != EventOnce.NONE) {
            throw new ValidationException(
                    ErrorCode.CONFLICTING_FIELDS, ErrorDetails.of("field", prefix + ".cooldown", "value", "once"));
        }

        TreeSet<EventId> seenExclusive = new TreeSet<>();
        for (EventId other : exclusiveWith) {
            Objects.requireNonNull(other, "exclusiveWith");
            if (other.equals(id)) {
                throw new ValidationException(
                        ErrorCode.SELF_REFERENCE, ErrorDetails.of("field", prefix + ".exclusive_with"));
            }
            if (!seenExclusive.add(other)) {
                throw new ValidationException(
                        ErrorCode.DUPLICATE_ID, ErrorDetails.of("field", prefix + ".exclusive_with", "value", other));
            }
        }
        exclusiveWith = List.copyOf(exclusiveWith);

        Checks.inRange(prefix + ".importance", importance, 1, 3);

        if (extraordinary) {
            if (trigger instanceof EventTrigger.Pool) {
                throw new ValidationException(
                        ErrorCode.CONFLICTING_FIELDS,
                        ErrorDetails.of("field", prefix + ".extraordinary", "value", "trigger.pool"));
            }
            if (trigger instanceof EventTrigger.Watch(int chanceBp)
                    && chanceBp > EventTrigger.MAX_EXTRAORDINARY_WATCH_BP) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of(
                                "field",
                                prefix + ".trigger.watch.chance_bp",
                                "value",
                                chanceBp,
                                "min",
                                1,
                                "max",
                                EventTrigger.MAX_EXTRAORDINARY_WATCH_BP));
            }
        }

        if (!choices.isEmpty()) {
            if (outcomeWheel.isPresent()) {
                throw new ValidationException(
                        ErrorCode.CONFLICTING_FIELDS,
                        ErrorDetails.of("field", prefix + ".outcome", "value", "choices"));
            }
            if (choices.size() < MIN_CHOICES || choices.size() > MAX_CHOICES) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of(
                                "field",
                                prefix + ".choices",
                                "value",
                                choices.size(),
                                "min",
                                MIN_CHOICES,
                                "max",
                                MAX_CHOICES));
            }
            TreeSet<EventChoiceId> seenChoices = new TreeSet<>();
            int defaults = 0;
            for (EventChoiceDef choice : choices) {
                Objects.requireNonNull(choice, "choice");
                if (!seenChoices.add(choice.id())) {
                    throw new ValidationException(
                            ErrorCode.DUPLICATE_ID,
                            ErrorDetails.of("field", prefix + ".choices", "value", choice.id()));
                }
                if (choice.isDefault()) {
                    defaults++;
                }
            }
            if (defaults != 1) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE,
                        ErrorDetails.of("field", prefix + ".choices.default", "value", defaults, "min", 1, "max", 1));
            }
        }
        choices = List.copyOf(choices);
        effects = List.copyOf(effects);
    }

    /** Ефективна вага події в пулі з урахуванням міток області, у межах {@code 0..MAX_WEIGHT}. */
    public int weightFor(Set<String> tags) {
        Objects.requireNonNull(tags, "tags");
        long total = weight;
        for (Map.Entry<String, Integer> bonus : weightTags.entrySet()) {
            if (tags.contains(bonus.getKey())) {
                total += bonus.getValue();
            }
        }
        return Math.clamp(total, 0, MAX_WEIGHT);
    }
}
