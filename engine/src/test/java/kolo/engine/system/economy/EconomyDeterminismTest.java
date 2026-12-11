package kolo.engine.system.economy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import kolo.engine.content.ContentPack;
import kolo.engine.generation.name.TestNames;
import kolo.engine.order.Order;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EconomicTrend;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import kolo.engine.wheel.RollRecord;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

class EconomyDeterminismTest {

    private static final ContentPack PACK = TestNames.pack(5);

    private static WorldState seededState(long seed) {
        WorldState base = TestWorldStates.state();
        WorldState state = new WorldState(
                base.schemaVersion(),
                base.contentHash(),
                seed,
                0,
                base.nextIdSeq(),
                base.map(),
                base.countries(),
                base.provinces(),
                base.people(),
                base.religions(),
                base.generationRolls());
        for (Country country : state.countries().values()) {
            country.setGdp(12_000L);
            country.setStability(55);
            country.setHdi(55);
            country.setLegitimacy(60);
            country.setInfluence(25);
            country.setScience(30);
            country.setTreasury(3_000L);
            country.setBudget(PACK.economy().defaultBudget());
            country.setTaxRateBp(2000);
            country.setEconomicTrend(EconomicTrend.STABILITY, 0);
        }
        return state;
    }

    @Property(tries = 25)
    void sameSeedAndOrdersProduceIdenticalMultiYearSimulation(
            @ForAll long seed, @ForAll @IntRange(min = 500, max = 6000) int taxRate) {
        BudgetAllocation budget = new BudgetAllocation(1500, 1000, 1500, 2000, 2000, 500, 1500);
        Map<CountryId, List<Order>> orders = Map.of(
                TestWorldStates.FIRST, List.of(new Order.SetBudget(budget, taxRate), new Order.EconomicReform(1)));

        WorldState runA = seededState(seed);
        WorldState runB = seededState(seed);
        for (int turn = 0; turn < 12; turn++) {
            Map<CountryId, List<Order>> turnOrders = turn == 0 ? orders : Map.of();
            TurnResult resA = TurnPipeline.resolve(runA, PACK, turnOrders);
            TurnResult resB = TurnPipeline.resolve(runB, PACK, turnOrders);
            assertThat(resA.newState()).isEqualTo(resB.newState());
            assertThat(resA.events()).isEqualTo(resB.events());
            assertThat(resA.rolls()).isEqualTo(resB.rolls());
            WorldInvariants.check(resA.newState());
            runA = resA.newState();
            runB = resB.newState();
        }
    }

    @Test
    void rngStreamsAreIsolatedBetweenCountries() {
        WorldState state = seededState(1970L);
        TurnResult baseline = TurnPipeline.resolve(state, PACK);
        TurnResult withSouthReform = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(
                        TestWorldStates.SECOND,
                        List.of(
                                new Order.SetBudget(new BudgetAllocation(500, 500, 1000, 3000, 3000, 0, 2000), 1000),
                                new Order.EconomicReform(1))));

        // Зміна наказів і реформи південної держави не зсуває кидок і підсумок північної держави
        Country northBase = baseline.newState().countries().get(TestWorldStates.FIRST);
        Country northOther = withSouthReform.newState().countries().get(TestWorldStates.FIRST);
        assertThat(northOther).isEqualTo(northBase);

        RollRecord northRollBase = baseline.rolls().getFirst();
        RollRecord northRollOther = withSouthReform.rolls().getFirst();
        assertThat(northRollOther.resultSectorId()).isEqualTo(northRollBase.resultSectorId());
        assertThat(northRollOther.roll()).isEqualTo(northRollBase.roll());
    }

    @Test
    void orderMapInsertionOrderDoesNotAffectResult() {
        WorldState state = seededState(42L);
        BudgetAllocation b1 = new BudgetAllocation(1000, 1000, 2000, 2000, 2000, 500, 1500);
        BudgetAllocation b2 = new BudgetAllocation(2500, 1500, 1000, 1500, 1500, 500, 1500);

        TreeMap<CountryId, List<Order>> ab = new TreeMap<>();
        ab.put(TestWorldStates.FIRST, List.of(new Order.SetBudget(b1, 1800)));
        ab.put(TestWorldStates.SECOND, List.of(new Order.SetBudget(b2, 3000)));

        TreeMap<CountryId, List<Order>> ba = new TreeMap<>();
        ba.put(TestWorldStates.SECOND, List.of(new Order.SetBudget(b2, 3000)));
        ba.put(TestWorldStates.FIRST, List.of(new Order.SetBudget(b1, 1800)));

        TurnResult r1 = TurnPipeline.resolve(state, PACK, ab);
        TurnResult r2 = TurnPipeline.resolve(state, PACK, ba);
        assertThat(r1.newState()).isEqualTo(r2.newState());
        assertThat(r1.events()).isEqualTo(r2.events());
        assertThat(r1.rolls()).isEqualTo(r2.rolls());
    }
}
