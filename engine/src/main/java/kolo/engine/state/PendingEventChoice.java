package kolo.engine.state;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import kolo.engine.content.event.EventId;
import kolo.engine.error.Checks;

/**
 * Подія з варіантами вибору, яка чекає на наказ {@link kolo.engine.order.Order.EventChoice} (або вибір автопілоту / ШІ)
 * у фазі {@code eventChoices} наступного ходу (GD §26.4, ADR 0018).
 *
 * @param id унікальний id екземпляра події ({@code evt_N})
 * @param eventId id події в контенті
 * @param target область події
 * @param chooser держава, яка має право обрати варіант; порожньо, якщо область без власника (тоді спрацює {@code
 *     default})
 * @param createdTurn хід, у якому подія настала
 * @param vars змінні контексту події для перевірки {@code requires}, тексту й виконання ефектів
 */
public record PendingEventChoice(
        EventInstanceId id,
        EventId eventId,
        EventTarget target,
        Optional<CountryId> chooser,
        int createdTurn,
        SortedMap<String, EventVar> vars) {

    public PendingEventChoice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(chooser, "chooser");
        Checks.inRange("pending_event_choice.created_turn", createdTurn, 0, Integer.MAX_VALUE);
        Objects.requireNonNull(vars, "vars");
        TreeMap<String, EventVar> copy = new TreeMap<>();
        for (Map.Entry<String, EventVar> entry : vars.entrySet()) {
            Checks.snakeCase("pending_event_choice.vars", entry.getKey());
            copy.put(
                    entry.getKey(),
                    Objects.requireNonNull(entry.getValue(), "pending_event_choice.vars." + entry.getKey()));
        }
        vars = Collections.unmodifiableSortedMap(copy);
    }
}
