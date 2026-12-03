package kolo.engine.system.event;

import static org.assertj.core.api.Assertions.assertThat;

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
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventOnce;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventSignal;
import kolo.engine.content.event.EventText;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.content.event.EventWheelId;
import kolo.engine.content.event.EventWheelSectorDef;
import kolo.engine.content.event.VarRef;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.order.Order;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.Stat;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.turn.EmittedSignal;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import kolo.engine.wheel.OutcomeTier;
import org.junit.jupiter.api.Test;

/** Смок рушія подій: сигнал → черга → подія з вибором → наказ гравця → колесо наслідків → фінальна подія. */
class EventEngineSmokeTest {

    @Test
    void fullMultiYearBranchingStoryChainRunsEndToEnd() {
        EventWheelDef sealWheel = new EventWheelDef(
                new EventWheelId("seal_attempt"),
                List.of(),
                List.of(new EventWheelSectorDef(
                        "sealed",
                        OutcomeTier.SUCCESS,
                        10_000,
                        90,
                        List.of(
                                new EffectDef.SetWorldFlag("rift_sealed"),
                                new EffectDef.TriggerEvent(new EventId("rift_aftermath"), Optional.empty())))));
        EventDef aftermath = new EventDef(
                new EventId("rift_aftermath"),
                EventScope.WORLD,
                new EventTrigger.Queued(),
                Optional.of(new EventCondition.WorldFlagCheck("rift_sealed")),
                0,
                new TreeMap<>(),
                EventOnce.WORLD,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                false,
                new EventText("t", "Слід розлому"),
                new EventText("x", "Світ оговтується у {year} році."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.AddTag("scarred_world"),
                        new EffectDef.GlobalModifier(new ModifierDef(ModifierTarget.stat(Stat.STABILITY), 5), 2)),
                false);
        EventDef choiceEvent = new EventDef(
                new EventId("rift_response"),
                EventScope.COUNTRY,
                new EventTrigger.Queued(),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.SCOPE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                false,
                new EventText("t", "Відповідь {country.genitive}"),
                new EventText("x", "Уряд {country.genitive} стоїть перед вибором."),
                List.of(
                        new EventChoiceDef(
                                new EventChoiceId("seal"),
                                new EventText("c", "Закрити розлом"),
                                Optional.empty(),
                                new ChoiceCost(0, 1),
                                70,
                                false,
                                Optional.of(new EventWheelId("seal_attempt")),
                                List.of(new EffectDef.SetFlag("sealed_hero"))),
                        new EventChoiceDef(
                                new EventChoiceId("ignore"),
                                new EventText("c", "Ігнорувати"),
                                Optional.empty(),
                                ChoiceCost.NONE,
                                30,
                                true,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("ignored_rift")))),
                Optional.empty(),
                List.of(),
                false);
        EventDef omen = new EventDef(
                new EventId("rift_omen"),
                EventScope.RELIGION,
                new EventTrigger.Signal(EventSignal.HOLY_CENTER_DESTROYED),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.WORLD,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                false,
                new EventText("t", "Знамення {religion.genitive}"),
                new EventText("x", "Земля здригнулася під ногами {actor.genitive}."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.SetWorldFlag("omen_seen"),
                        new EffectDef.QueueEvent(
                                new EventId("rift_response"),
                                new CountRange(1, 1),
                                Optional.of(VarRef.parse("scope", "$actor")))),
                false);

        ContentPack pack = EventEngineTest.packWith(
                new EventContent(List.of(omen, choiceEvent, aftermath), List.of(sealWheel), List.of()));
        WorldState state = TestWorldStates.state();

        // Рік 0: сигнал руйнування святого центру → знамення ставить у чергу rift_response на рік 1.
        EmittedSignal signal = new EmittedSignal(
                EventSignal.HOLY_CENTER_DESTROYED,
                EventTarget.of(TestWorldStates.FAITH),
                0,
                new TreeMap<>(Map.of(
                        "religion", EventVar.of(TestWorldStates.FAITH),
                        "province", EventVar.of(TestWorldStates.UNCLAIMED),
                        "actor", EventVar.of(TestWorldStates.FIRST))));
        TurnResult turn0 = TurnPipeline.resolve(state, pack, Map.of(), List.of(signal));
        state = turn0.newState();
        assertThat(state.flags()).containsKey("omen_seen");
        assertThat(state.eventQueue()).hasSize(1);

        // Рік 1: черга спрацьовує → з'являється очікуваний вибір гравця FIRST.
        TurnResult turn1 = TurnPipeline.resolve(state, pack);
        state = turn1.newState();
        assertThat(state.pendingChoices()).hasSize(1);
        PendingEventChoice pending = state.pendingChoices().values().iterator().next();

        // Рік 2: гравець надсилає наказ «seal» → колесо наслідків → trigger_event rift_aftermath → тег світу.
        TurnResult turn2 = TurnPipeline.resolve(
                state,
                pack,
                Map.of(TestWorldStates.FIRST, List.of(new Order.EventChoice(pending.id(), new EventChoiceId("seal")))));
        state = turn2.newState();
        WorldInvariants.check(state);

        assertThat(state.pendingChoices()).isEmpty();
        assertThat(state.flags()).containsKeys("omen_seen", "rift_sealed");
        assertThat(state.tags()).contains("scarred_world");
        assertThat(state.countries().get(TestWorldStates.FIRST).flags()).containsKey("sealed_hero");
        assertThat(state.countries().get(TestWorldStates.FIRST).fateTokens()).isZero();
        assertThat(turn2.events())
                .anyMatch(e -> e.type().equals(GameEvent.TYPE_EVENT_FIRED)
                        && e.data().get("event_id").equals("rift_aftermath"));
        assertThat(turn2.rolls()).hasSize(1);
        assertThat(turn2.rolls().getFirst().id()).isNotNull();
    }
}
