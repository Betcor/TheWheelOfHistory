package kolo.engine.state;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import kolo.engine.content.event.EventId;
import kolo.engine.error.Checks;

/**
 * Подія в черзі на майбутній хід ({@code queue_event} або перевищення глибини {@code trigger_event}; ADR 0018).
 *
 * @param fireTurn хід, у якому подія має настати
 * @param seq унікальний порядковий номер зі спільного лічильника {@link WorldState#takeId()} для детермінованого
 *     порядку в межах одного ходу
 * @param eventId id події в контенті
 * @param target область події
 * @param vars збережені змінні контексту, що передаються в подію
 */
public record QueuedEvent(int fireTurn, long seq, EventId eventId, EventTarget target, SortedMap<String, EventVar> vars)
        implements Comparable<QueuedEvent> {

    public QueuedEvent {
        Checks.inRange("queued_event.fire_turn", fireTurn, 0, Integer.MAX_VALUE);
        Checks.inRange("queued_event.seq", seq, 0, Long.MAX_VALUE);
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(vars, "vars");
        TreeMap<String, EventVar> copy = new TreeMap<>();
        for (Map.Entry<String, EventVar> entry : vars.entrySet()) {
            Checks.snakeCase("queued_event.vars", entry.getKey());
            copy.put(entry.getKey(), Objects.requireNonNull(entry.getValue(), "queued_event.vars." + entry.getKey()));
        }
        vars = Collections.unmodifiableSortedMap(copy);
    }

    @Override
    public int compareTo(QueuedEvent other) {
        int byTurn = Integer.compare(fireTurn, other.fireTurn);
        return byTurn != 0 ? byTurn : Long.compare(seq, other.seq);
    }
}
