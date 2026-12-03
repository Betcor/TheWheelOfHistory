package kolo.engine.content.event;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;

/**
 * Варіант вибору гравця чи ШІ в події ({@code docs/EVENTS.md §5.1}).
 *
 * @param id ключ варіанта в межах події
 * @param text текст кнопки варіанта
 * @param requires умова доступності варіанта (порожня для {@code default})
 * @param cost ціна варіанта ({@link ChoiceCost#NONE} для {@code default})
 * @param aiWeight вага вибору для NPC й автопілоту ({@code 1..10 000})
 * @param isDefault чи є варіантом за замовчуванням (рівно один у події)
 * @param outcomeWheel колесо наслідків після вибору цього варіанта
 * @param effects ефекти, що застосовуються при виборі цього варіанта
 */
public record EventChoiceDef(
        EventChoiceId id,
        EventText text,
        Optional<EventCondition> requires,
        ChoiceCost cost,
        int aiWeight,
        boolean isDefault,
        Optional<EventWheelId> outcomeWheel,
        List<EffectDef> effects) {

    public static final int MAX_AI_WEIGHT = 10_000;

    public EventChoiceDef {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(requires, "requires");
        Objects.requireNonNull(cost, "cost");
        Checks.inRange("choice." + id + ".ai_weight", aiWeight, 1, MAX_AI_WEIGHT);
        Objects.requireNonNull(outcomeWheel, "outcomeWheel");
        Objects.requireNonNull(effects, "effects");
        effects = List.copyOf(effects);
        if (isDefault && (requires.isPresent() || !cost.isZero())) {
            throw new ValidationException(
                    ErrorCode.CONFLICTING_FIELDS,
                    ErrorDetails.of(
                            "field", "choice." + id + ".default", "value", requires.isPresent() ? "requires" : "cost"));
        }
    }
}
