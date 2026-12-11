package kolo.engine.system.economy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import kolo.engine.content.ContentPack;
import kolo.engine.generation.name.TestNames;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.SourceKind;
import kolo.engine.order.Order;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EconomicTrend;
import kolo.engine.state.Stat;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import org.junit.jupiter.api.Test;

class EconomyPhaseTest {

    private static final ContentPack PACK = TestNames.pack(5);

    private static WorldState economyState() {
        WorldState state = TestWorldStates.state();
        for (Country country : state.countries().values()) {
            country.setGdp(10_000L);
            country.setStability(60);
            country.setHdi(50);
            country.setHdiProgress(0);
            country.setInfluence(20);
            country.setLegitimacy(60);
            country.setWarWeariness(0);
            country.setScience(25);
            country.setTreasury(2_000L);
            country.setBudget(PACK.economy().defaultBudget());
            country.setTaxRateBp(2000);
            country.setEconomicTrend(EconomicTrend.STABILITY, 0);
        }
        return state;
    }

    @Test
    void setBudgetUpdatesCountryAndRejectsOutOfRangeTaxOrUnknownCountry() {
        WorldState state = economyState();
        BudgetAllocation nextBudget = new BudgetAllocation(1000, 500, 2000, 2500, 2000, 500, 1500);
        CountryId first = TestWorldStates.FIRST;
        CountryId second = TestWorldStates.SECOND;
        CountryId missing = CountryId.of(99);

        TurnResult result = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(
                        first, List.of(new Order.SetBudget(nextBudget, 2500)),
                        second, List.of(new Order.SetBudget(nextBudget, 9000)),
                        missing, List.of(new Order.SetBudget(nextBudget, 2000))));

        Country north = result.newState().countries().get(first);
        Country south = result.newState().countries().get(second);
        assertThat(north.budget()).isEqualTo(nextBudget);
        assertThat(north.taxRateBp()).isEqualTo(2500);
        assertThat(south.taxRateBp()).isEqualTo(2000);

        List<GameEvent> failed = result.events().stream()
                .filter(e -> e.type().equals(GameEvent.TYPE_ORDER_FAILED))
                .toList();
        assertThat(failed).hasSize(2);
        assertThat(failed)
                .anyMatch(e -> e.actors().equals(List.of(second))
                        && "tax_rate_out_of_range".equals(e.data().get("reason")));
        assertThat(failed)
                .anyMatch(e -> e.actors().equals(List.of(missing))
                        && "unknown_country".equals(e.data().get("reason")));
    }

    @Test
    void economicReformSpendsTreasuryAddsTemporaryStabilityPenaltyAndBoostsWheel() {
        WorldState state = economyState();
        CountryId northId = TestWorldStates.FIRST;
        long initialTreasury = state.countries().get(northId).treasury();
        long expectedCost = EconomyCalculator.reformCost(PACK.economy().cycle(), 10_000L, 1);

        // Хід 0 — рік економічного циклу (0 % 5 == 0)
        TurnResult year0 = TurnPipeline.resolve(state, PACK, Map.of(northId, List.of(new Order.EconomicReform(1))));
        Country afterYear0 = year0.newState().countries().get(northId);

        assertThat(year0.events())
                .anyMatch(e -> e.type().equals(GameEvent.TYPE_ECONOMIC_REFORM)
                        && e.actors().equals(List.of(northId))
                        && Long.toString(expectedCost).equals(e.data().get("cost")));

        // Модифікатор спаду стабільності діє на ході 0 і ході 1 (тривалість 2), а наприкінці ходу 1 знімається
        assertThat(afterYear0.modifiers())
                .anyMatch(m -> m.source().kind() == SourceKind.ECONOMY
                        && m.target().equals(ModifierTarget.stat(Stat.STABILITY))
                        && m.value() == PACK.economy().cycle().reformStabilityPenalty());

        // Запис колеса циклу містить внесок economic_reform
        assertThat(year0.rolls())
                .anyMatch(r -> r.kind().equals(EconomicCycleWheel.KIND)
                        && r.modifiers().stream().anyMatch(m -> "economic_reform".equals(m.sourceId())));

        // Скарбниця зменшилася на вартість реформи (плюс річний резерв)
        assertThat(afterYear0.treasury()).isGreaterThanOrEqualTo(initialTreasury - expectedCost);

        // На ході 1 (не рік циклу) реформа відхиляється, а тимчасовий модифікатор знімається в RecomputePhase
        TurnResult year1 =
                TurnPipeline.resolve(year0.newState(), PACK, Map.of(northId, List.of(new Order.EconomicReform(1))));
        assertThat(year1.events())
                .anyMatch(e -> e.type().equals(GameEvent.TYPE_ORDER_FAILED)
                        && "not_cycle_year".equals(e.data().get("reason")));
        assertThat(year1.newState().countries().get(northId).modifiers())
                .noneMatch(m -> m.source().kind() == SourceKind.ECONOMY);
    }

    @Test
    void economicReformRejectsInvalidLevelDuplicateAndInsufficientTreasury() {
        WorldState state = economyState();
        CountryId northId = TestWorldStates.FIRST;
        CountryId southId = TestWorldStates.SECOND;
        state.countries().get(southId).setTreasury(10L);

        TurnResult res = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(
                        northId,
                        List.of(new Order.EconomicReform(99), new Order.EconomicReform(1), new Order.EconomicReform(1)),
                        southId,
                        List.of(new Order.EconomicReform(1))));

        List<String> reasons = res.events().stream()
                .filter(e -> e.type().equals(GameEvent.TYPE_ORDER_FAILED))
                .map(e -> e.data().get("reason"))
                .toList();
        assertThat(reasons).containsExactlyInAnyOrder("invalid_level", "duplicate_reform", "insufficient_treasury");
    }

    @Test
    void economicCycleWheelRunsOnlyEveryFiveYears() {
        WorldState state = economyState();
        for (int turn = 0; turn < 11; turn++) {
            TurnResult res = TurnPipeline.resolve(state, PACK);
            long cycleEvents = res.events().stream()
                    .filter(e -> e.type().equals(GameEvent.TYPE_ECONOMIC_CYCLE))
                    .count();
            long cycleRolls = res.rolls().stream()
                    .filter(r -> r.kind().equals(EconomicCycleWheel.KIND))
                    .count();
            if (turn % 5 == 0) {
                assertThat(cycleEvents).isEqualTo(state.countries().size());
                assertThat(cycleRolls).isEqualTo(state.countries().size());
                int expectedSince = turn;
                assertThat(res.newState().countries().values())
                        .allSatisfy(c -> assertThat(c.economicTrendSinceTurn()).isEqualTo(expectedSince));
            } else {
                assertThat(cycleEvents).isZero();
                assertThat(cycleRolls).isZero();
            }
            state = res.newState();
        }
    }

    @Test
    void thirtyYearEconomicSandboxMaintainsInvariantsAndDifferentiatesPolicies() {
        WorldState state = economyState();
        BudgetAllocation socialGrowth = new BudgetAllocation(500, 500, 2000, 3500, 2500, 0, 1000);
        BudgetAllocation austerity = new BudgetAllocation(4000, 2000, 500, 500, 500, 500, 2000);

        Map<CountryId, List<Order>> firstOrders = Map.of(
                TestWorldStates.FIRST, List.of(new Order.SetBudget(socialGrowth, 1500)),
                TestWorldStates.SECOND, List.of(new Order.SetBudget(austerity, 4500)));

        state = TurnPipeline.resolve(state, PACK, firstOrders).newState();
        for (int year = 1; year < 35; year++) {
            // Зафіксуємо однаковий тренд, щоб порівняти чистий ефект політик за 35 років.
            state.countries().get(TestWorldStates.FIRST).setEconomicTrend(EconomicTrend.STABILITY, year);
            state.countries().get(TestWorldStates.SECOND).setEconomicTrend(EconomicTrend.STABILITY, year);
            state = TurnPipeline.resolve(state, PACK).newState();
            WorldInvariants.check(state);
        }

        Country north = state.countries().get(TestWorldStates.FIRST);
        Country south = state.countries().get(TestWorldStates.SECOND);
        assertThat(north.gdp()).isGreaterThan(south.gdp());
        assertThat(north.hdi()).isGreaterThan(south.hdi());
        assertThat(north.stability()).isGreaterThan(south.stability());
        assertThat(north.treasury()).isPositive();
        assertThat(south.treasury()).isPositive();
        assertThat(north.science()).isGreaterThan(south.science());
    }
}
