package kolo.engine.system.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import kolo.engine.content.ContentPack;
import kolo.engine.content.CountRange;
import kolo.engine.content.ModifierDef;
import kolo.engine.content.event.ChoiceCost;
import kolo.engine.content.event.EffectDef;
import kolo.engine.content.event.EventChoiceDef;
import kolo.engine.content.event.EventChoiceId;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventOnce;
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventText;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.content.event.EventWheelId;
import kolo.engine.content.event.EventWheelSectorDef;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.order.Order;
import kolo.engine.state.CountryId;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.Stat;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import kolo.engine.wheel.OutcomeTier;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

/** Детермінізм, інваріанти й ізоляція потоків RNG рушія подій. */
class EventEngineDeterminismTest {

    private static final ContentPack PACK = EventEngineTest.packWith(sampleEvents());

    @Property(tries = 25)
    void identicalSeedAndOrdersProduceIdenticalHistoryAndPreserveInvariants(@ForAll long seed) {
        List<TurnResult> runA = simulate(seed, PACK, 15);
        List<TurnResult> runB = simulate(seed, PACK, 15);

        assertThat(runA).isEqualTo(runB);
    }

    @Test
    void addingUnrelatedWatchEventDoesNotShiftOtherEventOutcomes() {
        EventDef extraWatch = new EventDef(
                new EventId("unrelated_watch"),
                EventScope.WORLD,
                new EventTrigger.Watch(500),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Інше"),
                new EventText("x", "Не пов'язано."),
                List.of(),
                Optional.empty(),
                List.of(new EffectDef.ChangeWorldCounter("noise", 1)),
                false);
        EventContent base = sampleEvents();
        List<EventDef> extended = new ArrayList<>(base.events().values());
        extended.add(extraWatch);
        ContentPack packWithExtra = EventEngineTest.packWith(
                new EventContent(extended, List.copyOf(base.wheels().values()), List.of()));

        WorldState baseState = withSeed(TestWorldStates.state(), 777L);
        WorldState extState = withSeed(TestWorldStates.state(), 777L);
        List<String> baseOutcomes = new ArrayList<>();
        List<String> extOutcomes = new ArrayList<>();

        for (int t = 0; t < 15; t++) {
            TurnResult r1 = TurnPipeline.resolve(baseState, PACK);
            TurnResult r2 = TurnPipeline.resolve(extState, packWithExtra);
            baseOutcomes.addAll(r1.rolls().stream()
                    .filter(r -> r.kind().id().equals("trial_wheel"))
                    .map(r -> r.turn() + ":" + r.resultSectorId() + ":" + r.roll())
                    .toList());
            extOutcomes.addAll(r2.rolls().stream()
                    .filter(r -> r.kind().id().equals("trial_wheel"))
                    .map(r -> r.turn() + ":" + r.resultSectorId() + ":" + r.roll())
                    .toList());
            baseState = r1.newState();
            extState = r2.newState();
        }

        assertThat(baseOutcomes).isNotEmpty();
        assertThat(extOutcomes).isEqualTo(baseOutcomes);
    }

    private static List<TurnResult> simulate(long seed, ContentPack pack, int turns) {
        WorldState state = withSeed(TestWorldStates.state(), seed);
        List<TurnResult> history = new ArrayList<>(turns);
        for (int t = 0; t < turns; t++) {
            Map<CountryId, List<Order>> orders = new TreeMap<>();
            for (PendingEventChoice pending : state.pendingChoices().values()) {
                if (pending.chooser().equals(Optional.of(TestWorldStates.FIRST))) {
                    orders.computeIfAbsent(TestWorldStates.FIRST, k -> new ArrayList<>())
                            .add(new Order.EventChoice(pending.id(), new EventChoiceId("act")));
                }
            }
            WorldState before = state.deepCopy();
            TurnResult result = TurnPipeline.resolve(state, pack, orders);
            // Вхідний стан не змінюється.
            assertThat(state).isEqualTo(before);
            WorldInvariants.check(result.newState());
            history.add(result);
            state = result.newState();
        }
        return history;
    }

    private static WorldState withSeed(WorldState base, long seed) {
        return new WorldState(
                base.schemaVersion(),
                base.contentHash(),
                seed,
                base.turn(),
                base.nextIdSeq(),
                base.map(),
                base.countries(),
                base.provinces(),
                base.people(),
                base.religions(),
                base.generationRolls());
    }

    private static EventContent sampleEvents() {
        EventWheelDef wheel = new EventWheelDef(
                new EventWheelId("trial_wheel"),
                List.of(),
                List.of(
                        new EventWheelSectorDef(
                                "good",
                                OutcomeTier.SUCCESS,
                                5_000,
                                75,
                                List.of(new EffectDef.AddModifier(
                                        new ModifierDef(ModifierTarget.stat(Stat.STABILITY), 5), 2))),
                        new EventWheelSectorDef(
                                "bad",
                                OutcomeTier.FAIL,
                                5_000,
                                25,
                                List.of(new EffectDef.ChangeCounter("setbacks", 1)))));
        EventDef followup = new EventDef(
                new EventId("trial_echo"),
                EventScope.COUNTRY,
                new EventTrigger.Queued(),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Відлуння"),
                new EventText("x", "Наслідок у {country.locative}."),
                List.of(),
                Optional.of(new EventWheelId("trial_wheel")),
                List.of(),
                false);
        EventDef watch = new EventDef(
                new EventId("annual_trial"),
                EventScope.COUNTRY,
                new EventTrigger.Watch(4_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.NONE,
                2,
                List.of(),
                EventVisibility.PUBLIC,
                2,
                false,
                new EventText("t", "Випробування"),
                new EventText("x", "Вибір для {country.genitive}."),
                List.of(
                        new EventChoiceDef(
                                new EventChoiceId("act"),
                                new EventText("c", "Діяти"),
                                Optional.empty(),
                                ChoiceCost.NONE,
                                60,
                                false,
                                Optional.of(new EventWheelId("trial_wheel")),
                                List.of(new EffectDef.QueueEvent(
                                        new EventId("trial_echo"), new CountRange(1, 3), Optional.empty()))),
                        new EventChoiceDef(
                                new EventChoiceId("pass"),
                                new EventText("c", "Пропустити"),
                                Optional.empty(),
                                ChoiceCost.NONE,
                                40,
                                true,
                                Optional.empty(),
                                List.of(new EffectDef.ChangeCounter("passed", 1)))),
                Optional.empty(),
                List.of(),
                false);
        EventDef poolEvent = new EventDef(
                new EventId("internal_pulse"),
                EventScope.COUNTRY,
                new EventTrigger.Pool(EventPool.INTERNAL),
                Optional.empty(),
                100,
                new TreeMap<>(),
                EventOnce.NONE,
                1,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Пульс"),
                new EventText("x", "Буденна подія."),
                List.of(),
                Optional.empty(),
                List.of(new EffectDef.ChangeCounter("pulses", 1)),
                false);
        return new EventContent(List.of(watch, followup, poolEvent), List.of(wheel), List.of());
    }
}
