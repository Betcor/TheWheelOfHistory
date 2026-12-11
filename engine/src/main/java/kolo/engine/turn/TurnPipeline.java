package kolo.engine.turn;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kolo.engine.content.ContentPack;
import kolo.engine.order.Order;
import kolo.engine.state.CountryId;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.system.construction.ConstructionPhase;
import kolo.engine.system.economy.EconomyPhase;
import kolo.engine.system.event.EventChoicesPhase;
import kolo.engine.system.event.EventsPhase;

/**
 * Конвеєр року (GD §6.2): чернетка ({@link WorldState#deepCopy()}) → фази у строгому порядку → наступний рік →
 * перевірка інваріантів. Однаковий вхід — однаковий вихід.
 */
public final class TurnPipeline {

    private static final List<TurnPhase> PHASES = List.of(
            new EventChoicesPhase(),
            new EconomyPhase(),
            new ConstructionPhase(),
            new EventsPhase(),
            new RecomputePhase());

    private TurnPipeline() {}

    /** Розв'язує рік без наказів і зовнішніх сигналів. */
    public static TurnResult resolve(WorldState state, ContentPack content) {
        return resolve(state, content, Collections.emptySortedMap(), List.of());
    }

    /** Розв'язує рік із наказами держав. */
    public static TurnResult resolve(WorldState state, ContentPack content, Map<CountryId, List<Order>> orders) {
        return resolve(state, content, orders, List.of());
    }

    /**
     * Розв'язує рік із наказами держав і початковими сигналами систем.
     *
     * @param state стан на початку року; не змінюється
     * @param content контент, з яким створено світ
     * @param orders накази держав (недійсні стають подіями {@link GameEvent#TYPE_ORDER_FAILED})
     * @param initialSignals сигнали систем для фази {@code events}
     * @throws kolo.engine.error.InvariantViolationException якщо стан після року неконсистентний — баг рушія
     */
    public static TurnResult resolve(
            WorldState state,
            ContentPack content,
            Map<CountryId, List<Order>> orders,
            List<EmittedSignal> initialSignals) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(orders, "orders");
        Objects.requireNonNull(initialSignals, "initialSignals");
        WorldState draft = state.deepCopy();
        TurnContext ctx = new TurnContext(draft, content, orders, initialSignals);
        for (TurnPhase phase : PHASES) {
            phase.apply(draft, ctx);
        }
        draft.setTurn(state.turn() + 1);
        WorldInvariants.check(draft);
        return new TurnResult(draft, ctx.events(), ctx.rolls());
    }
}
