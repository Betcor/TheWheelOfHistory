package kolo.engine.system.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import kolo.engine.content.AspectId;
import kolo.engine.content.DogmaId;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.LongRange;
import kolo.engine.content.event.VarRef;
import kolo.engine.state.Country;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.Stat;
import kolo.engine.state.TechBranch;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldState;
import org.junit.jupiter.api.Test;

class EventEvaluatorTest {

    private final EventEvaluator evaluator = new EventEvaluator(EventContent.EMPTY);

    @Test
    void evaluatesLogicAndTagsAcrossScopes() {
        WorldState state = TestWorldStates.state();
        state.tags().add("world_crisis");
        EventTarget first = EventTarget.of(TestWorldStates.FIRST);

        assertThat(evaluator.matches(state, new EventCondition.HasTag("world_crisis"), EventTarget.WORLD, Map.of(), 0))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.HasTag("democratic"), first, Map.of(), 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.HasAnyTag(List.of("missing", "democratic")), first, Map.of(), 0))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.LacksTag("missing"), first, Map.of(), 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.All(List.of(
                                new EventCondition.HasTag("democratic"),
                                new EventCondition.Not(new EventCondition.HasTag("fascist")))),
                        first,
                        Map.of(),
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.Any(
                                List.of(new EventCondition.HasTag("missing"), new EventCondition.HasTag("democratic"))),
                        first,
                        Map.of(),
                        0))
                .isTrue();
    }

    @Test
    void evaluatesCountryStatsIdeologyDevelopmentNuclearReligionAndControl() {
        WorldState state = TestWorldStates.state();
        EventTarget first = EventTarget.of(TestWorldStates.FIRST);
        EventTarget second = EventTarget.of(TestWorldStates.SECOND);
        Country c1 = state.countries().get(TestWorldStates.FIRST);
        c1.setNuclear(NuclearStatus.ARSENAL, 5);
        Map<String, EventVar> vars = Map.of("faith", EventVar.of(TestWorldStates.FAITH));

        // Base HDI = 60, stability modifier = +5 (from ideology in TestWorldStates).
        assertThat(evaluator.matches(
                        state, new EventCondition.StatCheck(Stat.HDI, LongRange.atLeast(60)), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.StatCheck(Stat.STABILITY, LongRange.atLeast(5)), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.IdeologyCheck(List.of(new IdeologyId("democracy"))), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.SubIdeologyCheck(List.of(new SubIdeologyId("liberal_democracy"))),
                        first,
                        vars,
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.DevelopmentCheck(TechBranch.MILITARY, LongRange.between(-1, 1)),
                        first,
                        vars,
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.NuclearCheck(List.of(NuclearStatus.ARSENAL)), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.SecularCheck(false), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.SecularCheck(true), second, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.ReligionRefCheck(VarRef.parse("r", "$faith")), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.ReligionAspectCheck(List.of(new AspectId("war"))), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.ReligionDogmaCheck(List.of(new DogmaId("holy_war"))),
                        EventTarget.of(TestWorldStates.FAITH),
                        vars,
                        0))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.ControlCheck(true), first, vars, 0))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.ControlCheck(false), second, vars, 0))
                .isTrue();
    }

    @Test
    void evaluatesTimeFlagsCountersAndEventFired() {
        WorldState state = TestWorldStates.state();
        state.flags().put("world_ready", 2);
        state.counters().put("tension", 4L);
        state.countries().get(TestWorldStates.FIRST).flags().put("local_flag", 3);
        state.countries().get(TestWorldStates.FIRST).counters().put("debt", 7L);
        state.recordEventFired(new EventId("crisis"), EventTarget.WORLD, 10);
        EventTarget first = EventTarget.of(TestWorldStates.FIRST);

        assertThat(evaluator.matches(state, new EventCondition.YearCheck(LongRange.atLeast(1985)), first, Map.of(), 15))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.TurnCheck(LongRange.between(10, 20)), first, Map.of(), 15))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.FlagCheck("local_flag"), first, Map.of(), 15))
                .isTrue();
        assertThat(evaluator.matches(state, new EventCondition.WorldFlagCheck("world_ready"), first, Map.of(), 15))
                .isTrue();
        assertThat(evaluator.matches(
                        state, new EventCondition.CounterCheck("debt", LongRange.atLeast(7)), first, Map.of(), 15))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.WorldCounterCheck("tension", LongRange.below(5)),
                        first,
                        Map.of(),
                        15))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.EventFiredCheck(new EventId("crisis"), OptionalInt.of(5)),
                        first,
                        Map.of(),
                        15))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.EventFiredCheck(new EventId("crisis"), OptionalInt.of(4)),
                        first,
                        Map.of(),
                        15))
                .isFalse();
    }

    @Test
    void evaluatesQuantifiersNeighborsAndInScopePropertyChains() {
        WorldState state = TestWorldStates.state();
        state.provinces().get(TestWorldStates.SECOND_CAPITAL).tags().add("border_fort");
        EventTarget first = EventTarget.of(TestWorldStates.FIRST);

        assertThat(evaluator.matches(
                        state,
                        new EventCondition.AnyCountry(new EventCondition.SecularCheck(true)),
                        EventTarget.WORLD,
                        Map.of(),
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.AllCountries(new EventCondition.HasTag("democratic")),
                        EventTarget.WORLD,
                        Map.of(),
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.CountCountries(
                                new EventCondition.HasTag("democratic"), LongRange.between(2, 2)),
                        EventTarget.WORLD,
                        Map.of(),
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.AnyNeighbor(new EventCondition.SecularCheck(true)),
                        first,
                        Map.of(),
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.AnyProvince(new EventCondition.HasTag("border_fort")),
                        EventTarget.WORLD,
                        Map.of(),
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.AnyProvince(new EventCondition.HasTag("border_fort")),
                        first,
                        Map.of(),
                        0))
                .isFalse();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.AnyReligion(
                                new EventCondition.ReligionAspectCheck(List.of(new AspectId("war")))),
                        EventTarget.WORLD,
                        Map.of(),
                        0))
                .isTrue();

        // $country.capital -> prv_0; $religion.holy_center.owner -> empty (unclaimed) -> false, not exception!
        TreeMap<String, EventVar> vars = new TreeMap<>();
        vars.put("country", EventVar.of(TestWorldStates.FIRST));
        vars.put("religion", EventVar.of(TestWorldStates.FAITH));
        state.provinces().get(TestWorldStates.FIRST_CAPITAL).tags().add("capital_tag");

        assertThat(evaluator.matches(
                        state,
                        new EventCondition.InScope(
                                VarRef.parse("in", "$country.capital"), new EventCondition.HasTag("capital_tag")),
                        first,
                        vars,
                        0))
                .isTrue();
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.InScope(
                                VarRef.parse("in", "$religion.holy_center.owner"),
                                new EventCondition.HasTag("democratic")),
                        EventTarget.WORLD,
                        vars,
                        0))
                .isFalse();

        // Assign owner to holy center -> $religion.holy_center.owner now resolves!
        state.provinces().get(TestWorldStates.UNCLAIMED).setOwner(TestWorldStates.SECOND);
        assertThat(evaluator.matches(
                        state,
                        new EventCondition.InScope(
                                VarRef.parse("in", "$religion.holy_center.owner"),
                                new EventCondition.SecularCheck(true)),
                        EventTarget.WORLD,
                        vars,
                        0))
                .isTrue();

        assertThat(evaluator.resolveRef(state, VarRef.parse("r", "$country.religion"), vars))
                .isEqualTo(Optional.of(EventVar.of(TestWorldStates.FAITH)));
    }
}
