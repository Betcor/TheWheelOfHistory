package kolo.engine.turn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import kolo.engine.content.ContentPack;
import kolo.engine.content.event.EventSignal;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.RollId;
import kolo.engine.state.WorldState;
import kolo.engine.wheel.RollRecord;

/**
 * Контекст розв'язання одного ходу: спільний RNG року ({@code mix(worldSeed, turn)}), накази, накопичені сигнали
 * систем, події звіту й записи коліс. Не зберігається в снапшоті.
 */
public final class TurnContext {

    private final WorldState draft;
    private final int turn;
    private final ContentPack content;
    private final Rng rng;
    private final SortedMap<CountryId, List<Order>> orders;
    private final List<EmittedSignal> signals = new ArrayList<>();
    private final List<GameEvent> events = new ArrayList<>();
    private final List<RollRecord> rolls = new ArrayList<>();
    private long nextSignalSeq;

    public TurnContext(
            WorldState draft,
            ContentPack content,
            Map<CountryId, List<Order>> orders,
            List<EmittedSignal> initialSignals) {
        this.draft = Objects.requireNonNull(draft, "draft");
        this.turn = draft.turn();
        this.content = Objects.requireNonNull(content, "content");
        this.rng = Rng.of(Rng.mix(draft.seed(), turn));
        TreeMap<CountryId, List<Order>> sortedOrders = new TreeMap<>();
        for (Map.Entry<CountryId, List<Order>> entry :
                Objects.requireNonNull(orders, "orders").entrySet()) {
            sortedOrders.put(
                    Objects.requireNonNull(entry.getKey(), "countryId"),
                    List.copyOf(Objects.requireNonNull(entry.getValue(), "orders")));
        }
        this.orders = Collections.unmodifiableSortedMap(sortedOrders);
        for (EmittedSignal signal : Objects.requireNonNull(initialSignals, "initialSignals")) {
            Objects.requireNonNull(signal, "signal");
            emitSignal(signal.signal(), signal.target(), signal.vars());
        }
    }

    /** Хід, що розв'язується (до переходу на {@code turn + 1}). */
    public int turn() {
        return turn;
    }

    /** Календарний рік ходу ({@code 1970 + turn}). */
    public int year() {
        return WorldState.year(turn);
    }

    public ContentPack content() {
        return content;
    }

    /** Кореневий RNG року; кожна підсистема має викликати {@link Rng#fork(String)}. */
    public Rng rng() {
        return rng;
    }

    /** Накази держав у порядку зростання {@link CountryId}. */
    public SortedMap<CountryId, List<Order>> orders() {
        return orders;
    }

    /** Публікує сигнал ігрової системи для фази {@code events}. */
    public void emitSignal(EventSignal signal, EventTarget target, Map<String, EventVar> vars) {
        signals.add(new EmittedSignal(signal, target, nextSignalSeq++, new TreeMap<>(vars)));
    }

    /** Накопичені сигнали систем. */
    public List<EmittedSignal> signals() {
        return Collections.unmodifiableList(signals);
    }

    /** Додає структуровану подію до звіту року. */
    public void addEvent(GameEvent event) {
        events.add(Objects.requireNonNull(event, "event"));
    }

    public List<GameEvent> events() {
        return Collections.unmodifiableList(events);
    }

    /** Присвоює запису колеса унікальний {@link RollId}, додає його до звіту року й повертає id. */
    public RollId recordRoll(RollRecord record) {
        Objects.requireNonNull(record, "record");
        RollId id = RollId.of(draft.takeId());
        rolls.add(record.withId(id));
        return id;
    }

    public List<RollRecord> rolls() {
        return Collections.unmodifiableList(rolls);
    }

    /** Видає унікальний id екземпляра події ({@code evt_N}) зі спільного лічильника світу. */
    public EventInstanceId nextEventId() {
        return EventInstanceId.of(draft.takeId());
    }

    /** Видає унікальний порядковий номер зі спільного лічильника світу. */
    public long nextSeq() {
        return draft.takeId();
    }
}
