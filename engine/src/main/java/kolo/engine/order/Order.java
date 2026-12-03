package kolo.engine.order;

import java.util.Objects;
import kolo.engine.content.event.EventChoiceId;
import kolo.engine.state.EventInstanceId;

/**
 * Наказ держави на поточний хід (GD §6, ADR 0018).
 *
 * <p>Недійсний наказ під час {@link kolo.engine.turn.TurnPipeline#resolve} не кидає винятку, а породжує подію
 * {@link kolo.engine.turn.GameEvent#TYPE_ORDER_FAILED}.
 */
public sealed interface Order permits Order.EventChoice {

    /**
     * Вибір варіанта в події минулого року (GD §26.4, ADR 0018).
     *
     * @param eventInstanceId id очікуваної події ({@code evt_N})
     * @param choiceId id обраного варіанта
     */
    record EventChoice(EventInstanceId eventInstanceId, EventChoiceId choiceId) implements Order {
        public EventChoice {
            Objects.requireNonNull(eventInstanceId, "eventInstanceId");
            Objects.requireNonNull(choiceId, "choiceId");
        }
    }
}
