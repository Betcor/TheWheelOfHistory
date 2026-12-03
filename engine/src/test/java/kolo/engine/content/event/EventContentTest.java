package kolo.engine.content.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import kolo.engine.content.CountRange;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.ModifierDef;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ValidationException;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.state.Stat;
import kolo.engine.wheel.OutcomeTier;
import org.junit.jupiter.api.Test;

class EventContentTest {

    @Test
    void propagatesSignalVariablesThroughWheelToQueuedChain() {
        EventDef tremor = new EventDef(
                new EventId("hell_tremor"),
                EventScope.RELIGION,
                new EventTrigger.Signal(EventSignal.HOLY_CENTER_DESTROYED),
                Optional.of(new EventCondition.Not(new EventCondition.WorldFlagCheck("hell_portal"))),
                0,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                2,
                true,
                new EventText("title", "Земля тремтить"),
                new EventText("text", "Над руїнами {religion.genitive} стоїть світло."),
                List.of(),
                Optional.of(new EventWheelId("hell_fate")),
                List.of(),
                false);

        EventDef opens = new EventDef(
                new EventId("hell_opens"),
                EventScope.RELIGION,
                new EventTrigger.Queued(),
                Optional.of(new EventCondition.InScope(
                        VarRef.parse("in", "$religion.holy_center.owner"),
                        new EventCondition.IdeologyCheck(List.of(new IdeologyId("democracy"))))),
                0,
                new TreeMap<>(),
                EventOnce.WORLD,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                true,
                new EventText("title", "Прорив"),
                new EventText("text", "У {province.locative} розкололася земля, винен {actor}."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.SetWorldFlag("hell_portal"),
                        new EffectDef.AddTag("portal_witness"),
                        new EffectDef.GlobalModifier(new ModifierDef(ModifierTarget.stat(Stat.STABILITY), -5), 3)),
                false);

        EventWheelDef wheel = new EventWheelDef(
                new EventWheelId("hell_fate"),
                List.of(),
                List.of(
                        new EventWheelSectorDef("calm", OutcomeTier.PARTIAL, 70, 50, List.of()),
                        new EventWheelSectorDef(
                                "omen",
                                OutcomeTier.PARTIAL,
                                30,
                                30,
                                List.of(new EffectDef.QueueEvent(
                                        new EventId("hell_opens"), new CountRange(1, 3), Optional.empty())))));

        EventContent content = new EventContent(List.of(tremor, opens), List.of(wheel), List.of());

        assertThat(content.variablesOf(new EventId("hell_opens")))
                .containsEntry("religion", VarType.RELIGION)
                .containsEntry("province", VarType.PROVINCE)
                .containsEntry("actor", VarType.COUNTRY);
        assertThat(content.producedTags()).containsExactly("portal_witness");
    }

    @Test
    void queuedEventWithMultipleCallersOnlySeesIntersectionOfVariables() {
        EventDef fromSignal = simpleEvent(
                "from_signal",
                EventScope.COUNTRY,
                new EventTrigger.Signal(EventSignal.WAR_DECLARED),
                0,
                List.of(new EffectDef.QueueEvent(new EventId("shared_next"), new CountRange(1, 1), Optional.empty())));
        EventDef fromPool = simpleEvent(
                "from_pool",
                EventScope.COUNTRY,
                new EventTrigger.Pool(EventPool.INTERNAL),
                50,
                List.of(new EffectDef.QueueEvent(new EventId("shared_next"), new CountRange(1, 1), Optional.empty())));
        // from_pool не дає змінної attacker, тож {attacker} не гарантована.
        EventDef badNext = new EventDef(
                new EventId("shared_next"),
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
                new EventText("title", "Наслідок"),
                new EventText("text", "Нападник {attacker}."),
                List.of(),
                Optional.empty(),
                List.of(),
                false);

        assertThatThrownBy(() -> new EventContent(List.of(fromSignal, fromPool, badNext), List.of(), List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);
    }

    @Test
    void rejectsSelfReferenceWithoutDelayButAllowsDelayedRepeat() {
        EventDef selfZero = simpleEvent(
                "loop",
                EventScope.WORLD,
                new EventTrigger.Watch(100),
                0,
                List.of(new EffectDef.QueueEvent(new EventId("loop"), new CountRange(0, 1), Optional.empty())));
        assertThatThrownBy(() -> new EventContent(List.of(selfZero), List.of(), List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.SELF_REFERENCE);

        EventDef selfTrigger = simpleEvent(
                "loop",
                EventScope.WORLD,
                new EventTrigger.Watch(100),
                0,
                List.of(new EffectDef.TriggerEvent(new EventId("loop"), Optional.empty())));
        assertThatThrownBy(() -> new EventContent(List.of(selfTrigger), List.of(), List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.SELF_REFERENCE);

        EventDef delayed = simpleEvent(
                "loop",
                EventScope.WORLD,
                new EventTrigger.Watch(100),
                0,
                List.of(new EffectDef.QueueEvent(new EventId("loop"), new CountRange(1, 2), Optional.empty())));
        assertThat(new EventContent(List.of(delayed), List.of(), List.of()).events())
                .containsKey(new EventId("loop"));
    }

    @Test
    void enforcesScopeCompatibilityForConditionsAndEffects() {
        EventDef statInWorld = new EventDef(
                new EventId("bad_world_stat"),
                EventScope.WORLD,
                new EventTrigger.Pool(EventPool.GLOBAL),
                Optional.of(new EventCondition.StatCheck(Stat.STABILITY, LongRange.below(30))),
                50,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("title", "Помилка"),
                new EventText("text", "Текст."),
                List.of(),
                Optional.empty(),
                List.of(),
                false);
        assertThatThrownBy(() -> new EventContent(List.of(statInWorld), List.of(), List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CONFLICTING_FIELDS);

        EventDef flagInWorld = simpleEvent(
                "bad_world_flag",
                EventScope.WORLD,
                new EventTrigger.Pool(EventPool.GLOBAL),
                50,
                List.of(new EffectDef.SetFlag("local_flag")));
        assertThatThrownBy(() -> new EventContent(List.of(flagInWorld), List.of(), List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CONFLICTING_FIELDS);

        EventDef fateInProvince = simpleEvent(
                "bad_province_fate",
                EventScope.PROVINCE,
                new EventTrigger.Queued(),
                0,
                List.of(new EffectDef.ChangeFateTokens(1)));
        assertThatThrownBy(() -> new EventContent(List.of(fateInProvince), List.of(), List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CONFLICTING_FIELDS);
    }

    @Test
    void enforcesEventDefRulesForChoicesExtraordinaryAndReferences() {
        EventChoiceDef defChoice = new EventChoiceDef(
                new EventChoiceId("ok"),
                new EventText("text", "Погодитися"),
                Optional.empty(),
                ChoiceCost.NONE,
                50,
                true,
                Optional.empty(),
                List.of());
        // Рівно 2..5 варіантів.
        assertThatThrownBy(() -> new EventDef(
                        new EventId("one_choice"),
                        EventScope.COUNTRY,
                        new EventTrigger.Pool(EventPool.INTERNAL),
                        Optional.empty(),
                        50,
                        new TreeMap<>(),
                        EventOnce.NONE,
                        0,
                        List.of(),
                        EventVisibility.PUBLIC,
                        1,
                        false,
                        new EventText("title", "Один варіант"),
                        new EventText("text", "Текст."),
                        List.of(defChoice),
                        Optional.empty(),
                        List.of(),
                        false))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALUE_OUT_OF_RANGE);

        // default не може мати requires або cost.
        assertThatThrownBy(() -> new EventChoiceDef(
                        new EventChoiceId("bad_def"),
                        new EventText("text", "Платити"),
                        Optional.empty(),
                        new ChoiceCost(100, 0),
                        50,
                        true,
                        Optional.empty(),
                        List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CONFLICTING_FIELDS);

        // Надзвичайна подія з watch > 50 bp заборонена.
        assertThatThrownBy(() -> new EventDef(
                        new EventId("too_common"),
                        EventScope.WORLD,
                        new EventTrigger.Watch(51),
                        Optional.empty(),
                        0,
                        new TreeMap<>(),
                        EventOnce.WORLD,
                        0,
                        List.of(),
                        EventVisibility.PUBLIC,
                        3,
                        true,
                        new EventText("title", "Надто часто"),
                        new EventText("text", "Текст."),
                        List.of(),
                        Optional.empty(),
                        List.of(),
                        false))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALUE_OUT_OF_RANGE);

        // Посилання на неіснуючу подію в event_fired.
        EventDef missingFired = new EventDef(
                new EventId("bad_ref"),
                EventScope.WORLD,
                new EventTrigger.Pool(EventPool.GLOBAL),
                Optional.of(new EventCondition.EventFiredCheck(new EventId("ghost"), OptionalInt.of(5))),
                50,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("title", "Посилання"),
                new EventText("text", "Текст."),
                List.of(),
                Optional.empty(),
                List.of(),
                false);
        assertThatThrownBy(() -> new EventContent(List.of(missingFired), List.of(), List.of()))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.UNKNOWN_REFERENCE);
    }

    private static EventDef simpleEvent(
            String id, EventScope scope, EventTrigger trigger, int weight, List<EffectDef> effects) {
        return new EventDef(
                new EventId(id),
                scope,
                trigger,
                Optional.empty(),
                weight,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("title", "Подія"),
                new EventText("text", "Опис події."),
                List.of(),
                Optional.empty(),
                effects,
                false);
    }
}
