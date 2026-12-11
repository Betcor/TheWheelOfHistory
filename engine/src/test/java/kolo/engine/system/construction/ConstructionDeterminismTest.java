package kolo.engine.system.construction;

import static kolo.engine.state.TestWorldStates.FIRST;
import static kolo.engine.state.TestWorldStates.FIRST_CAPITAL;
import static kolo.engine.state.TestWorldStates.SECOND;
import static kolo.engine.state.TestWorldStates.SECOND_CAPITAL;
import static kolo.engine.state.TestWorldStates.UNCLAIMED;
import static kolo.engine.system.construction.ConstructionTestWorlds.MARKET;
import static kolo.engine.system.construction.ConstructionTestWorlds.MINE;
import static kolo.engine.system.construction.ConstructionTestWorlds.PACK;
import static kolo.engine.system.construction.ConstructionTestWorlds.addProject;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kolo.engine.order.Order;
import kolo.engine.state.CountryId;
import kolo.engine.state.ProjectKind;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

class ConstructionDeterminismTest {

    @Property(tries = 25)
    void sameSeedAndOrdersProduceIdenticalYears(@ForAll long seed) {
        WorldState runA = ConstructionTestWorlds.state(seed);
        WorldState runB = ConstructionTestWorlds.state(seed);
        for (int turn = 0; turn < 8; turn++) {
            Map<CountryId, List<Order>> orders = orders(turn);
            TurnResult resA = TurnPipeline.resolve(runA, PACK, orders);
            TurnResult resB = TurnPipeline.resolve(runB, PACK, orders);
            assertThat(resA.newState()).isEqualTo(resB.newState());
            assertThat(resA.events()).isEqualTo(resB.events());
            assertThat(resA.rolls()).isEqualTo(resB.rolls());
            WorldInvariants.check(resA.newState());
            runA = resA.newState();
            runB = resB.newState();
        }
    }

    @Test
    void otherCountriesOrdersDoNotShiftACountrysRolls() {
        for (long seed = 0; seed < 20; seed++) {
            WorldState state = ConstructionTestWorlds.state(seed);
            addProject(state, FIRST, FIRST_CAPITAL, ProjectKind.BUILD, MARKET, 0, false);
            addProject(state, FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, false);
            TurnResult baseline = TurnPipeline.resolve(state, PACK);
            TurnResult busy = TurnPipeline.resolve(
                    state,
                    PACK,
                    Map.of(
                            SECOND,
                            List.of(
                                    new Order.Colonize(UNCLAIMED),
                                    new Order.Build(SECOND_CAPITAL, MARKET),
                                    new Order.DevelopCity(SECOND_CAPITAL))));

            assertThat(firstRolls(busy)).isEqualTo(firstRolls(baseline));
            assertThat(busy.newState().countries().get(FIRST))
                    .isEqualTo(baseline.newState().countries().get(FIRST));
            assertThat(busy.newState().provinces().get(FIRST_CAPITAL))
                    .isEqualTo(baseline.newState().provinces().get(FIRST_CAPITAL));
        }
    }

    @Test
    void orderMapInsertionOrderDoesNotAffectResult() {
        WorldState state = ConstructionTestWorlds.state(42L);
        List<Order> first = List.of(new Order.Build(FIRST_CAPITAL, MINE), new Order.DevelopCity(FIRST_CAPITAL));
        List<Order> second = List.of(new Order.Colonize(UNCLAIMED), new Order.Build(SECOND_CAPITAL, MARKET));
        LinkedHashMap<CountryId, List<Order>> ab = new LinkedHashMap<>();
        ab.put(FIRST, first);
        ab.put(SECOND, second);
        LinkedHashMap<CountryId, List<Order>> ba = new LinkedHashMap<>();
        ba.put(SECOND, second);
        ba.put(FIRST, first);
        TurnResult r1 = TurnPipeline.resolve(state, PACK, ab);
        TurnResult r2 = TurnPipeline.resolve(state, PACK, ba);
        assertThat(r1.newState()).isEqualTo(r2.newState());
        assertThat(r1.events()).isEqualTo(r2.events());
        assertThat(r1.rolls()).isEqualTo(r2.rolls());
    }

    private static Map<CountryId, List<Order>> orders(int turn) {
        return switch (turn) {
            case 0 ->
                Map.of(
                        FIRST, List.of(new Order.Build(FIRST_CAPITAL, MARKET), new Order.DevelopCity(FIRST_CAPITAL)),
                        SECOND, List.of(new Order.Colonize(UNCLAIMED)));
            case 2 -> Map.of(FIRST, List.of(new Order.Build(FIRST_CAPITAL, MINE)));
            default -> Map.of();
        };
    }

    /** Кидки колеса будівництва першої держави (друга проєктів не має): сектор і число. */
    private static List<String> firstRolls(TurnResult result) {
        return result.rolls().stream()
                .filter(roll -> roll.kind().equals(ConstructionWheel.KIND))
                .map(roll -> roll.resultSectorId() + ":" + roll.roll())
                .toList();
    }
}
