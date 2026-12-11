package kolo.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import kolo.content.loader.ContentLoader;
import kolo.engine.content.ContentPack;
import kolo.engine.generation.map.WorldSizeInput;
import kolo.engine.generation.world.StartWorld;
import kolo.engine.generation.world.WorldGenerator;
import kolo.engine.generation.world.WorldStates;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.CountryId;
import kolo.engine.state.NpcShare;
import kolo.engine.state.PowerCorridor;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.system.economy.EconomicCycleWheel;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import org.junit.jupiter.api.Test;

/** Інтеграційний тест економіки на вбудованому контенті: 35 років пісочниці з наказами, реформами й циклами. */
class EconomyBundledIntegrationTest {

    private static final ContentPack PACK = ContentLoader.loadBundled();

    @Test
    void bundledWorldRunsThirtyFiveYearsDeterministicallyWithEconomyAndReforms() {
        long seed = 1970L;
        StartWorld start =
                WorldGenerator.generate(Rng.of(seed), PACK, WorldSizeInput.of(2, NpcShare.FEW), PowerCorridor.CLASSIC);
        WorldState initial = WorldStates.of(seed, PACK, start);

        CountryId p0 = CountryId.of(0);
        CountryId p1 = CountryId.of(1);
        BudgetAllocation growthBudget = new BudgetAllocation(1000, 500, 2000, 2500, 2500, 500, 1000);
        BudgetAllocation militaryBudget = new BudgetAllocation(3000, 2000, 1000, 1500, 1000, 500, 1000);

        WorldState runA = runYears(initial, p0, p1, growthBudget, militaryBudget, 35);
        WorldState runB = runYears(initial, p0, p1, growthBudget, militaryBudget, 35);

        assertThat(runA).isEqualTo(runB);
        assertThat(runA.turn()).isEqualTo(35);
        assertThat(runA.countries().values()).allSatisfy(country -> {
            assertThat(country.gdp()).isPositive();
            assertThat(country.treasury()).isGreaterThanOrEqualTo(0L);
            assertThat(country.science()).isPositive();
            assertThat(country.economicTrendSinceTurn()).isEqualTo(30);
        });
    }

    private static WorldState runYears(
            WorldState start, CountryId p0, CountryId p1, BudgetAllocation b0, BudgetAllocation b1, int years) {
        WorldState current = start;
        int cycleYearsObserved = 0;
        for (int turn = 0; turn < years; turn++) {
            Map<CountryId, List<Order>> orders;
            if (turn == 0) {
                orders = Map.of(
                        p0, List.of(new Order.SetBudget(b0, 1800), new Order.EconomicReform(1)),
                        p1, List.of(new Order.SetBudget(b1, 2800)));
            } else if (turn % 5 == 0) {
                orders = Map.of(p0, List.of(new Order.EconomicReform(1)));
            } else {
                orders = Map.of();
            }
            TurnResult res = TurnPipeline.resolve(current, PACK, orders);
            long cycles = res.rolls().stream()
                    .filter(r -> r.kind().equals(EconomicCycleWheel.KIND))
                    .count();
            if (turn % 5 == 0) {
                assertThat(cycles).isEqualTo(current.countries().size());
                cycleYearsObserved++;
            } else {
                assertThat(cycles).isZero();
            }
            assertThat(res.events())
                    .filteredOn(e -> e.type().equals(GameEvent.TYPE_ECONOMY_YEARLY))
                    .hasSize(current.countries().size());
            current = res.newState();
            WorldInvariants.check(current);
        }
        assertThat(cycleYearsObserved).isEqualTo(7);
        return current;
    }
}
