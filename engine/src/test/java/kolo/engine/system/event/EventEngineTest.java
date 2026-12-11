package kolo.engine.system.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import kolo.engine.content.BalanceDef;
import kolo.engine.content.ContentPack;
import kolo.engine.content.CountRange;
import kolo.engine.content.EventBalanceDef;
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
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventSignal;
import kolo.engine.content.event.EventText;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.content.event.EventWheelId;
import kolo.engine.content.event.EventWheelSectorDef;
import kolo.engine.content.event.VarRef;
import kolo.engine.content.event.WheelAdvantageDef;
import kolo.engine.generation.name.TestNames;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.order.Order;
import kolo.engine.state.Country;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.FateTokens;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.Province;
import kolo.engine.state.Religion;
import kolo.engine.state.Stat;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldState;
import kolo.engine.turn.EmittedSignal;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import kolo.engine.wheel.OutcomeTier;
import org.junit.jupiter.api.Test;

class EventEngineTest {

    @Test
    void executesTagsFlagsCountersModifiersFateTokensAndEveryQuantifiers() {
        EventDef event = new EventDef(
                new EventId("grand_reform"),
                EventScope.WORLD,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.WORLD,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                2,
                false,
                new EventText("title", "Велика реформа {year}"),
                new EventText("text", "Реформа року {year}."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.AddTag("world_reformed"),
                        new EffectDef.SetWorldFlag("reform_done"),
                        new EffectDef.ChangeWorldCounter("reform_steps", 2),
                        new EffectDef.GlobalModifier(new ModifierDef(ModifierTarget.stat(Stat.STABILITY), 10), 2),
                        new EffectDef.EveryCountry(
                                Optional.of(new EventCondition.ControlCheck(true)),
                                List.of(
                                        new EffectDef.AddTag("player_blessed"),
                                        new EffectDef.SetFlag("accepted_reform"),
                                        new EffectDef.ChangeCounter("reform_score", 5),
                                        new EffectDef.AddModifier(new ModifierDef(ModifierTarget.stat(Stat.HDI), 3), 1),
                                        new EffectDef.ChangeFateTokens(3))),
                        new EffectDef.EveryProvince(
                                Optional.of(new EventCondition.LacksTag("player_blessed")),
                                List.of(
                                        new EffectDef.AddTag("surveyed"),
                                        new EffectDef.SetFlag("prov_flag"),
                                        new EffectDef.ChangeCounter("prov_cnt", 1)))),
                false);
        ContentPack pack = packWith(new EventContent(List.of(event), List.of(), List.of()));
        WorldState state = TestWorldStates.state();

        TurnResult turn0 = TurnPipeline.resolve(state, pack);
        WorldState after0 = turn0.newState();

        assertThat(after0.tags()).contains("world_reformed");
        assertThat(after0.flags()).containsEntry("reform_done", 0);
        assertThat(after0.counters()).containsEntry("reform_steps", 2L);
        Country first = after0.countries().get(TestWorldStates.FIRST);
        Country second = after0.countries().get(TestWorldStates.SECOND);
        assertThat(first.tags()).contains("player_blessed");
        assertThat(second.tags()).doesNotContain("player_blessed");
        assertThat(first.flags()).containsEntry("accepted_reform", 0);
        assertThat(first.counters()).containsEntry("reform_score", 5L);
        // Clamped to FateTokens.MAX (3).
        assertThat(first.fateTokens()).isEqualTo(FateTokens.MAX);
        // Global modifier (duration 2 -> expiresAtTurn = 2) + HDI modifier (duration 1 -> expiresAtTurn = 1).
        assertThat(first.modifiers())
                .anyMatch(m -> m.target().equals(ModifierTarget.stat(Stat.HDI))
                        && Integer.valueOf(1).equals(m.expiresAtTurn()));
        assertThat(second.modifiers())
                .anyMatch(m -> m.target().equals(ModifierTarget.stat(Stat.STABILITY))
                        && Integer.valueOf(2).equals(m.expiresAtTurn()));
        for (Province province : after0.provinces().values()) {
            assertThat(province.tags()).contains("surveyed");
            assertThat(province.flags()).containsEntry("prov_flag", 0);
            assertThat(province.counters()).containsEntry("prov_cnt", 1L);
        }
        assertThat(turn0.events()).anySatisfy(e -> {
            assertThat(e.type()).isEqualTo(GameEvent.TYPE_EVENT_FIRED);
            assertThat(e.data()).containsEntry("title", "Велика реформа 1970");
        });

        // Turn 1 recompute removes HDI modifier (expiresAtTurn = 1); global modifier (expiresAtTurn = 2) still active.
        WorldState after1 = TurnPipeline.resolve(after0, pack).newState();
        assertThat(after1.countries().get(TestWorldStates.FIRST).modifiers())
                .noneMatch(m -> m.target().equals(ModifierTarget.stat(Stat.HDI)));
        assertThat(after1.countries().get(TestWorldStates.SECOND).modifiers())
                .anyMatch(m -> m.source().refId().equals("grand_reform"));

        // Turn 2 recompute removes global modifier (expiresAtTurn = 2).
        WorldState after2 = TurnPipeline.resolve(after1, pack).newState();
        assertThat(after2.countries().get(TestWorldStates.SECOND).modifiers())
                .noneMatch(m -> m.source().refId().equals("grand_reform"));
    }

    @Test
    void modifiesReligionScopeTagsFlagsAndCounters() {
        EventDef relEvent = new EventDef(
                new EventId("faith_council"),
                EventScope.RELIGION,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.SCOPE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                2,
                false,
                new EventText("title", "Собор {religion.genitive}"),
                new EventText("text", "Віряни {religion.genitive} зібралися."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.AddTag("reformed"),
                        new EffectDef.SetFlag("council_held"),
                        new EffectDef.ChangeCounter("councils", 1)),
                false);
        ContentPack pack = packWith(new EventContent(List.of(relEvent), List.of(), List.of()));

        TurnResult res = TurnPipeline.resolve(TestWorldStates.state(), pack);
        Religion faith = res.newState().religions().get(TestWorldStates.FAITH);

        assertThat(faith.tags()).contains("reformed");
        assertThat(faith.flags()).containsEntry("council_held", 0);
        assertThat(faith.counters()).containsEntry("councils", 1L);
        assertThat(res.events())
                .anyMatch(e -> "Собор Шлях Оріна".equals(e.data().get("title")));
    }

    @Test
    void enforcesOnceCooldownExclusiveWithAndDeprecated() {
        EventDef repeating = countryEvent(
                "repeat_cd",
                new EventTrigger.Watch(10_000),
                EventOnce.NONE,
                3,
                List.of(),
                List.of(new EffectDef.ChangeCounter("hits", 1)),
                false);
        EventDef branchA = countryEvent(
                "branch_a",
                new EventTrigger.Watch(10_000),
                EventOnce.SCOPE,
                0,
                List.of(new EventId("branch_b")),
                List.of(new EffectDef.SetFlag("chose_a")),
                false);
        EventDef branchB = countryEvent(
                "branch_b",
                new EventTrigger.Watch(10_000),
                EventOnce.SCOPE,
                0,
                List.of(),
                List.of(new EffectDef.SetFlag("chose_b")),
                false);
        EventDef oldEvent = countryEvent(
                "old_event",
                new EventTrigger.Watch(10_000),
                EventOnce.NONE,
                0,
                List.of(),
                List.of(new EffectDef.SetFlag("old_ran")),
                true);
        ContentPack pack =
                packWith(new EventContent(List.of(repeating, branchA, branchB, oldEvent), List.of(), List.of()));

        WorldState state = TestWorldStates.state();
        for (int t = 0; t < 4; t++) {
            state = TurnPipeline.resolve(state, pack).newState();
        }

        Country first = state.countries().get(TestWorldStates.FIRST);
        // Fired on turn 0 and turn 3 (cooldown 3 blocks turns 1 and 2).
        assertThat(first.counters()).containsEntry("hits", 2L);
        // branch_a comes before branch_b alphabetically, blocking branch_b symmetrically.
        assertThat(first.flags()).containsKey("chose_a").doesNotContainKey("chose_b");
        assertThat(first.flags()).doesNotContainKey("old_ran");
    }

    @Test
    void respectsExtraordinaryMinTurnCooldownAndAllowsQueuedFollowup() {
        EventDef followup = new EventDef(
                new EventId("omen_followup"),
                EventScope.WORLD,
                new EventTrigger.Queued(),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                true,
                new EventText("title", "Наслідок"),
                new EventText("text", "Продовження надзвичайної події."),
                List.of(),
                Optional.empty(),
                List.of(new EffectDef.SetWorldFlag("followup_done")),
                false);
        EventDef root = new EventDef(
                new EventId("omen_root"),
                EventScope.WORLD,
                new EventTrigger.Watch(50),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                true,
                new EventText("title", "Знамення"),
                new EventText("text", "Початок."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.SetWorldFlag("root_done"),
                        new EffectDef.QueueEvent(new EventId("omen_followup"), new CountRange(1, 1), Optional.empty())),
                false);
        // Use custom balance with minTurn = 2, cooldownYears = 5 and trigger root via Signal to make it deterministic.
        EventDef signalRoot = new EventDef(
                new EventId("signal_extra"),
                EventScope.WORLD,
                new EventTrigger.Signal(EventSignal.HOLY_CENTER_DESTROYED),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                true,
                new EventText("title", "Знамення"),
                new EventText("text", "Прорив."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.ChangeWorldCounter("extra_hits", 1),
                        new EffectDef.QueueEvent(new EventId("omen_followup"), new CountRange(1, 1), Optional.empty())),
                false);
        ContentPack pack = packWith(
                new EventContent(List.of(root, signalRoot, followup), List.of(), List.of()),
                new EventBalanceDef(
                        List.of(new EventBalanceDef.GlobalIntervalDef(3, 10_000)),
                        new CountRange(1, 1),
                        new CountRange(1, 1),
                        3,
                        2,
                        5));

        EmittedSignal signal = new EmittedSignal(
                EventSignal.HOLY_CENTER_DESTROYED,
                EventTarget.of(TestWorldStates.FAITH),
                0,
                new TreeMap<>(Map.of(
                        "religion", EventVar.of(TestWorldStates.FAITH),
                        "province", EventVar.of(TestWorldStates.UNCLAIMED),
                        "actor", EventVar.of(TestWorldStates.FIRST))));

        // Turn 1 (< minTurn 2): blocked!
        WorldState state = TestWorldStates.state();
        state.setTurn(1);
        state = TurnPipeline.resolve(state, pack, Map.of(), List.of(signal)).newState();
        assertThat(state.counters()).doesNotContainKey("extra_hits");

        // Turn 2 (>= minTurn 2): fires and queues followup for turn 3!
        state = TurnPipeline.resolve(state, pack, Map.of(), List.of(signal)).newState();
        assertThat(state.counters()).containsEntry("extra_hits", 1L);
        assertThat(state.lastExtraordinaryTurn()).hasValue(2);

        // Turn 3: signal root blocked by cooldown (5), BUT queued followup IS allowed!
        state = TurnPipeline.resolve(state, pack, Map.of(), List.of(signal)).newState();
        assertThat(state.counters()).containsEntry("extra_hits", 1L);
        assertThat(state.flags()).containsKey("followup_done");

        // Turn 7 (2 + 5): cooldown expired -> root can fire again!
        state.setTurn(7);
        state = TurnPipeline.resolve(state, pack, Map.of(), List.of(signal)).newState();
        assertThat(state.counters()).containsEntry("extra_hits", 2L);
    }

    @Test
    void triggerEventDefersToNextTurnWhenDepthLimitExceeded() {
        EventDef e4 = queuedWorldEvent("step_4", List.of(new EffectDef.SetWorldFlag("reached_4")));
        EventDef e3 = queuedWorldEvent(
                "step_3",
                List.of(
                        new EffectDef.SetWorldFlag("reached_3"),
                        new EffectDef.TriggerEvent(new EventId("step_4"), Optional.empty())));
        EventDef e2 = queuedWorldEvent(
                "step_2",
                List.of(
                        new EffectDef.SetWorldFlag("reached_2"),
                        new EffectDef.TriggerEvent(new EventId("step_3"), Optional.empty())));
        EventDef e1 = new EventDef(
                new EventId("step_1"),
                EventScope.WORLD,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.WORLD,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Крок 1"),
                new EventText("x", "Початок."),
                List.of(),
                Optional.empty(),
                List.of(
                        new EffectDef.SetWorldFlag("reached_1"),
                        new EffectDef.TriggerEvent(new EventId("step_2"), Optional.empty())),
                false);
        // maxChainDepth = 2 -> depth 0 (e1) -> depth 1 (e2) -> depth 2 (e3) -> e4 deferred to turn + 1!
        ContentPack pack = packWith(
                new EventContent(List.of(e1, e2, e3, e4), List.of(), List.of()),
                new EventBalanceDef(
                        List.of(new EventBalanceDef.GlobalIntervalDef(3, 10_000)),
                        new CountRange(1, 1),
                        new CountRange(1, 1),
                        2,
                        10,
                        25));

        WorldState after0 = TurnPipeline.resolve(TestWorldStates.state(), pack).newState();
        assertThat(after0.flags())
                .containsKeys("reached_1", "reached_2", "reached_3")
                .doesNotContainKey("reached_4");
        assertThat(after0.eventQueue()).hasSize(1);
        assertThat(after0.eventQueue().first().eventId()).isEqualTo(new EventId("step_4"));
        assertThat(after0.eventQueue().first().fireTurn()).isEqualTo(1);

        WorldState after1 = TurnPipeline.resolve(after0, pack).newState();
        assertThat(after1.flags()).containsKey("reached_4");
        assertThat(after1.eventQueue()).isEmpty();
    }

    @Test
    void processesPlayerOrdersInvalidOrdersDefaultsNpcChoicesAndOutcomeWheels() {
        EventWheelDef wheel = new EventWheelDef(
                new EventWheelId("crisis_outcome"),
                List.of(new WheelAdvantageDef.ByStat(Stat.HDI, 10, 5), new WheelAdvantageDef.ByTag("democratic", 10)),
                List.of(
                        new EventWheelSectorDef(
                                "victory", OutcomeTier.SUCCESS, 9_000, 80, List.of(new EffectDef.SetFlag("wheel_won"))),
                        new EventWheelSectorDef(
                                "setback", OutcomeTier.FAIL, 1_000, 20, List.of(new EffectDef.SetFlag("wheel_lost")))));
        EventDef crisis = new EventDef(
                new EventId("border_crisis"),
                EventScope.COUNTRY,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.SCOPE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                false,
                new EventText("t", "Криза {country.genitive}"),
                new EventText("x", "Подія у {country_full.locative}."),
                List.of(
                        new EventChoiceDef(
                                new EventChoiceId("bold"),
                                new EventText("c", "Діяти рішуче"),
                                Optional.of(new EventCondition.HasTag("democratic")),
                                new ChoiceCost(0, 1),
                                70,
                                false,
                                Optional.of(new EventWheelId("crisis_outcome")),
                                List.of(new EffectDef.SetFlag("picked_bold"))),
                        new EventChoiceDef(
                                new EventChoiceId("wait"),
                                new EventText("c", "Вичекати"),
                                Optional.empty(),
                                ChoiceCost.NONE,
                                30,
                                true,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("picked_wait")))),
                Optional.empty(),
                List.of(new EffectDef.AddTag("democratic")),
                false);
        ContentPack pack = packWith(new EventContent(List.of(crisis), List.of(wheel), List.of()));

        // Turn 0: crisis fires for both FIRST (player) and SECOND (NPC) -> two pending choices.
        TurnResult turn0 = TurnPipeline.resolve(TestWorldStates.state(), pack);
        WorldState after0 = turn0.newState();
        assertThat(after0.pendingChoices()).hasSize(2);

        PendingEventChoice firstPending = after0.pendingChoices().values().stream()
                .filter(p -> p.chooser().equals(Optional.of(TestWorldStates.FIRST)))
                .findFirst()
                .orElseThrow();
        PendingEventChoice secondPending = after0.pendingChoices().values().stream()
                .filter(p -> p.chooser().equals(Optional.of(TestWorldStates.SECOND)))
                .findFirst()
                .orElseThrow();

        // Turn 1: FIRST submits a valid choice + duplicate + wrong-owner + unknown-event orders!
        List<Order> playerOrders = List.of(
                new Order.EventChoice(firstPending.id(), new EventChoiceId("bold")),
                new Order.EventChoice(firstPending.id(), new EventChoiceId("wait")),
                new Order.EventChoice(secondPending.id(), new EventChoiceId("wait")),
                new Order.EventChoice(EventInstanceId.of(999), new EventChoiceId("wait")));

        TurnResult turn1 = TurnPipeline.resolve(after0, pack, Map.of(TestWorldStates.FIRST, playerOrders));
        WorldState after1 = turn1.newState();

        assertThat(after1.pendingChoices()).isEmpty();
        // Player chose "bold": spent 1 fate token (1 -> 0), flag set, outcome wheel spun with RollId!
        Country firstAfter = after1.countries().get(TestWorldStates.FIRST);
        assertThat(firstAfter.fateTokens()).isZero();
        assertThat(firstAfter.flags()).containsKey("picked_bold");
        assertThat(firstAfter.flags().containsKey("wheel_won")
                        || firstAfter.flags().containsKey("wheel_lost"))
                .isTrue();

        // Verify the 3 invalid orders produced ORDER_FAILED events with exact reasons.
        assertThat(turn1.events())
                .filteredOn(e -> e.type().equals(GameEvent.TYPE_ORDER_FAILED))
                .extracting(e -> e.data().get("reason"))
                .containsExactlyInAnyOrder("duplicate_choice", "not_owner", "unknown_event");

        // Verify NPC resolved via AI choice (either bold or wait).
        Country secondAfter = after1.countries().get(TestWorldStates.SECOND);
        assertThat(secondAfter.flags().containsKey("picked_bold")
                        || secondAfter.flags().containsKey("picked_wait"))
                .isTrue();
        assertThat(turn1.events()).anySatisfy(e -> {
            assertThat(e.type()).isEqualTo(GameEvent.TYPE_EVENT_CHOICE_RESOLVED);
            assertThat(e.data())
                    .containsEntry("event_instance_id", firstPending.id().value());
            assertThat(e.data()).containsEntry("choice_source", "player");
            assertThat(e.rollIds()).hasSize(1);
        });
        assertThat(turn1.rolls()).allSatisfy(roll -> assertThat(roll.id()).isNotNull());

        // Also test player NOT submitting an order -> picks default ("wait") without spending fate tokens.
        TurnResult defaultTurn = TurnPipeline.resolve(after0, pack);
        Country firstDefault = defaultTurn.newState().countries().get(TestWorldStates.FIRST);
        assertThat(firstDefault.flags()).containsKey("picked_wait");
        assertThat(firstDefault.fateTokens()).isEqualTo(1);
    }

    @Test
    void rejectsChoiceWhenRequiresNotMetOrInsufficientCostAndFallsBackToDefault() {
        EventDef event = new EventDef(
                new EventId("costly_event"),
                EventScope.COUNTRY,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.SCOPE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                2,
                false,
                new EventText("t", "Витратна подія"),
                new EventText("x", "Потрібен вибір."),
                List.of(
                        new EventChoiceDef(
                                new EventChoiceId("expensive"),
                                new EventText("c", "Витратити жетони"),
                                Optional.empty(),
                                new ChoiceCost(0, 3),
                                50,
                                false,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("expensive_done"))),
                        new EventChoiceDef(
                                new EventChoiceId("guarded"),
                                new EventText("c", "Лише для інших"),
                                Optional.of(new EventCondition.FlagCheck("missing_flag")),
                                ChoiceCost.NONE,
                                50,
                                false,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("guarded_done"))),
                        new EventChoiceDef(
                                new EventChoiceId("safe"),
                                new EventText("c", "Нічого"),
                                Optional.empty(),
                                ChoiceCost.NONE,
                                50,
                                true,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("safe_done")))),
                Optional.empty(),
                List.of(),
                false);
        ContentPack pack = packWith(new EventContent(List.of(event), List.of(), List.of()));
        WorldState after0 = TurnPipeline.resolve(TestWorldStates.state(), pack).newState();
        PendingEventChoice firstPending = after0.pendingChoices().values().stream()
                .filter(p -> p.chooser().equals(Optional.of(TestWorldStates.FIRST)))
                .findFirst()
                .orElseThrow();

        // FIRST only has 1 fate token (needs 3) and lacks "missing_flag".
        TurnResult res = TurnPipeline.resolve(
                after0,
                pack,
                Map.of(
                        TestWorldStates.FIRST,
                        List.of(
                                new Order.EventChoice(firstPending.id(), new EventChoiceId("expensive")),
                                new Order.EventChoice(firstPending.id(), new EventChoiceId("guarded")),
                                new Order.EventChoice(firstPending.id(), new EventChoiceId("no_such")))));

        assertThat(res.events())
                .filteredOn(e -> e.type().equals(GameEvent.TYPE_ORDER_FAILED))
                .extracting(e -> e.data().get("reason"))
                .containsExactly("insufficient_cost", "requires_not_met", "unknown_choice");
        assertThat(res.newState().countries().get(TestWorldStates.FIRST).flags())
                .containsKey("safe_done");
    }

    @Test
    void schedulesGlobalPoolIntervalAndRunsGlobalInternalAndReligiousPools() {
        EventDef globalEvent = new EventDef(
                new EventId("global_boom"),
                EventScope.WORLD,
                new EventTrigger.Pool(EventPool.GLOBAL),
                Optional.empty(),
                100,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                3,
                false,
                new EventText("t", "Світовий бум"),
                new EventText("x", "Економіка світу росте."),
                List.of(),
                Optional.empty(),
                List.of(new EffectDef.ChangeWorldCounter("global_hits", 1)),
                false);
        EventDef internalEvent = new EventDef(
                new EventId("local_festival"),
                EventScope.COUNTRY,
                new EventTrigger.Pool(EventPool.INTERNAL),
                Optional.empty(),
                100,
                new TreeMap<>(Map.of("democratic", 50)),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Свято"),
                new EventText("x", "Свято у {country.locative}."),
                List.of(),
                Optional.empty(),
                List.of(new EffectDef.ChangeCounter("internal_hits", 1), new EffectDef.AddTag("democratic")),
                false);
        EventDef religiousEvent = new EventDef(
                new EventId("holy_pilgrimage"),
                EventScope.COUNTRY,
                new EventTrigger.Pool(EventPool.RELIGION),
                Optional.empty(),
                100,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Паломництво"),
                new EventText("x", "Паломники у {country.locative}."),
                List.of(),
                Optional.empty(),
                List.of(new EffectDef.ChangeCounter("rel_hits", 1)),
                false);
        // Fixed 3-year global interval, 1 internal & 1 religious per year.
        ContentPack pack = packWith(
                new EventContent(List.of(globalEvent, internalEvent, religiousEvent), List.of(), List.of()),
                new EventBalanceDef(
                        List.of(new EventBalanceDef.GlobalIntervalDef(3, 10_000)),
                        new CountRange(1, 1),
                        new CountRange(1, 1),
                        3,
                        10,
                        25));

        WorldState state = TestWorldStates.state();
        // Turn 0 schedules nextGlobalEventTurn = 3 (no global event yet), runs internal for both, religion only for
        // FIRST.
        TurnResult turn0 = TurnPipeline.resolve(state, pack);
        state = turn0.newState();
        assertThat(state.nextGlobalEventTurn()).hasValue(3);
        assertThat(state.counters()).doesNotContainKey("global_hits");
        assertThat(state.countries().get(TestWorldStates.FIRST).counters())
                .containsEntry("internal_hits", 1L)
                .containsEntry("rel_hits", 1L);
        // SECOND is secular -> no religious pool event.
        assertThat(state.countries().get(TestWorldStates.SECOND).counters())
                .containsEntry("internal_hits", 1L)
                .doesNotContainKey("rel_hits");

        // Advance turns 1, 2, 3 -> on turn 3 global event fires and schedules nextGlobalEventTurn = 6!
        for (int t = 1; t <= 3; t++) {
            state = TurnPipeline.resolve(state, pack).newState();
        }
        assertThat(state.counters()).containsEntry("global_hits", 1L);
        assertThat(state.nextGlobalEventTurn()).hasValue(6);
    }

    @Test
    void skipsUnresolvableScopeEffectWithoutCrashingTurn() {
        EventDef targetEvent = queuedCountryEvent("notify_owner", List.of(new EffectDef.SetFlag("notified")));
        EventDef sourceEvent = new EventDef(
                new EventId("check_holy_owner"),
                EventScope.RELIGION,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.SCOPE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Святий центр"),
                new EventText("x", "Перевірка власника."),
                List.of(),
                Optional.empty(),
                // UNCLAIMED holy center has no owner -> $religion.holy_center.owner cannot resolve -> EFFECT_SKIPPED!
                List.of(new EffectDef.QueueEvent(
                        new EventId("notify_owner"),
                        new CountRange(1, 1),
                        Optional.of(VarRef.parse("scope", "$religion.holy_center.owner")))),
                false);
        ContentPack pack = packWith(new EventContent(List.of(sourceEvent, targetEvent), List.of(), List.of()));

        TurnResult res = TurnPipeline.resolve(TestWorldStates.state(), pack);

        assertThat(res.newState().eventQueue()).isEmpty();
        assertThat(res.events()).anySatisfy(e -> {
            assertThat(e.type()).isEqualTo(GameEvent.TYPE_EFFECT_SKIPPED);
            assertThat(e.data()).containsEntry("effect", "queue_event").containsEntry("reason", "scope_unresolved");
        });
    }

    private static EventDef countryEvent(
            String id,
            EventTrigger trigger,
            EventOnce once,
            int cooldown,
            List<EventId> exclusiveWith,
            List<EffectDef> effects,
            boolean deprecated) {
        return new EventDef(
                new EventId(id),
                EventScope.COUNTRY,
                trigger,
                Optional.empty(),
                0,
                new TreeMap<>(),
                once,
                cooldown,
                exclusiveWith,
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Подія"),
                new EventText("x", "Опис."),
                List.of(),
                Optional.empty(),
                effects,
                deprecated);
    }

    @Test
    void changeStatModifiesBaseAndSyncsGdpPerCapita() {
        EventDef shock = countryEvent(
                "economic_shock",
                new EventTrigger.Watch(10_000),
                EventOnce.SCOPE,
                0,
                List.of(),
                List.of(new EffectDef.ChangeStat(Stat.STABILITY, -20), new EffectDef.ChangeStat(Stat.GDP, 5_000L)),
                false);
        ContentPack pack = packWith(new EventContent(List.of(shock), List.of(), List.of()));
        WorldState state = TestWorldStates.state();
        Country north = state.countries().get(TestWorldStates.FIRST);
        north.setStability(70);
        north.setGdp(10_000L);
        north.setBudget(pack.economy().defaultBudget());
        north.setTaxRateBp(2000);

        TurnResult res = TurnPipeline.resolve(state, pack);
        Country after = res.newState().countries().get(TestWorldStates.FIRST);

        // ВВП зріс щонайменше на ~5000 (після річного росту + разового change_stat), ВВП на душу перераховано
        assertThat(after.gdp()).isGreaterThan(13_000L);
        assertThat(after.gdpPerCapita()).isPositive();
        assertThat(after.stability()).isLessThan(60);
    }

    @Test
    void choiceCostTreasuryChecksAffordabilityAndPreventsDoubleSpend() {
        EventDef paidA = new EventDef(
                new EventId("paid_a"),
                EventScope.COUNTRY,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.SCOPE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Оплата А"),
                new EventText("x", "Опис А"),
                List.of(
                        new EventChoiceDef(
                                new EventChoiceId("pay"),
                                new EventText("c1", "Сплатити"),
                                Optional.empty(),
                                new ChoiceCost(600L, 0),
                                50,
                                false,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("paid_a_ok"))),
                        new EventChoiceDef(
                                new EventChoiceId("skip"),
                                new EventText("c2", "Пропустити"),
                                Optional.empty(),
                                ChoiceCost.NONE,
                                50,
                                true,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("paid_a_skip")))),
                Optional.empty(),
                List.of(),
                false);
        EventDef paidB = new EventDef(
                new EventId("paid_b"),
                EventScope.COUNTRY,
                new EventTrigger.Watch(10_000),
                Optional.empty(),
                0,
                new TreeMap<>(),
                EventOnce.SCOPE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("t", "Оплата Б"),
                new EventText("x", "Опис Б"),
                List.of(
                        new EventChoiceDef(
                                new EventChoiceId("pay"),
                                new EventText("c1", "Сплатити"),
                                Optional.empty(),
                                new ChoiceCost(600L, 0),
                                50,
                                false,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("paid_b_ok"))),
                        new EventChoiceDef(
                                new EventChoiceId("skip"),
                                new EventText("c2", "Пропустити"),
                                Optional.empty(),
                                ChoiceCost.NONE,
                                50,
                                true,
                                Optional.empty(),
                                List.of(new EffectDef.SetFlag("paid_b_skip")))),
                Optional.empty(),
                List.of(),
                false);
        ContentPack pack = packWith(new EventContent(List.of(paidA, paidB), List.of(), List.of()));
        WorldState state = TestWorldStates.state();
        state.countries().get(TestWorldStates.FIRST).setTreasury(1_000L);

        // Рік 0: обидві події створюють очікувані вибори
        TurnResult year0 = TurnPipeline.resolve(state, pack);
        List<EventInstanceId> northPending = year0.newState().pendingChoices().values().stream()
                .filter(p -> p.chooser().equals(Optional.of(TestWorldStates.FIRST)))
                .map(PendingEventChoice::id)
                .toList();
        assertThat(northPending).hasSize(2);

        // Рік 1: скарбниці 1000 вистачає лише на один вибір за 600, другий відхиляється як insufficient_cost
        year0.newState().countries().get(TestWorldStates.FIRST).setTreasury(1_000L);
        TurnResult year1 = TurnPipeline.resolve(
                year0.newState(),
                pack,
                Map.of(
                        TestWorldStates.FIRST,
                        List.of(
                                new Order.EventChoice(northPending.get(0), new EventChoiceId("pay")),
                                new Order.EventChoice(northPending.get(1), new EventChoiceId("pay")))));

        Country northAfter = year1.newState().countries().get(TestWorldStates.FIRST);
        assertThat(year1.events())
                .anyMatch(e -> e.type().equals(GameEvent.TYPE_ORDER_FAILED)
                        && "insufficient_cost".equals(e.data().get("reason")));
        assertThat(northAfter.flags()).containsKey("paid_a_ok").containsKey("paid_b_skip");
        assertThat(northAfter.treasury()).isEqualTo(400L);
    }

    private static EventDef queuedWorldEvent(String id, List<EffectDef> effects) {
        return new EventDef(
                new EventId(id),
                EventScope.WORLD,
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
                new EventText("t", "Крок"),
                new EventText("x", "Ланцюг."),
                List.of(),
                Optional.empty(),
                effects,
                false);
    }

    private static EventDef queuedCountryEvent(String id, List<EffectDef> effects) {
        return new EventDef(
                new EventId(id),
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
                new EventText("t", "Повідомлення"),
                new EventText("x", "Для {country.genitive}."),
                List.of(),
                Optional.empty(),
                effects,
                false);
    }

    static ContentPack packWith(EventContent events) {
        ContentPack base = TestNames.pack(5);
        return packWith(events, base.balance().events());
    }

    static ContentPack packWith(EventContent events, EventBalanceDef eventBalance) {
        ContentPack base = TestNames.pack(5);
        BalanceDef b = base.balance();
        BalanceDef balance = new BalanceDef(
                b.wheel(),
                b.streaks(),
                b.corridors(),
                b.generation(),
                b.religion(),
                b.world(),
                b.resources(),
                b.power(),
                b.timers(),
                eventBalance);
        return new ContentPack(
                base.hash(),
                List.copyOf(base.ideologies().values()),
                List.copyOf(base.doctrines().values()),
                List.copyOf(base.resources().values()),
                List.copyOf(base.techBranches().values()),
                List.copyOf(base.developmentLevels().values()),
                List.copyOf(base.nuclearStatuses().values()),
                base.gdpLevels(),
                base.hdiLevels(),
                base.armySizes(),
                List.copyOf(base.trainingLevels().values()),
                List.copyOf(base.personKinds().values()),
                List.copyOf(base.traits().values()),
                base.names(),
                base.backstory(),
                base.streaks(),
                base.religions(),
                base.map(),
                balance,
                base.economy(),
                base.buildings(),
                events);
    }
}
