package kolo.engine.system.economy;

import static kolo.engine.state.TestWorldStates.FIRST;
import static kolo.engine.state.TestWorldStates.FIRST_CAPITAL;
import static kolo.engine.state.TestWorldStates.SECOND;
import static kolo.engine.state.TestWorldStates.SECOND_CAPITAL;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kolo.engine.content.BuildingId;
import kolo.engine.content.ContentPack;
import kolo.engine.content.TestPower;
import kolo.engine.generation.name.TestNames;
import kolo.engine.state.Country;
import kolo.engine.state.Province;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldState;
import kolo.engine.turn.TurnPipeline;
import org.junit.jupiter.api.Test;

class DevelopmentEffectsTest {

    private static final ContentPack PACK = TestNames.pack(5);

    @Test
    void sumsBuildingsAndUrbanizationAboveFirstLevel() {
        WorldState state = TestWorldStates.state();
        Province capital = state.provinces().get(FIRST_CAPITAL);
        Province other = state.provinces().get(SECOND_CAPITAL);
        assertThat(DevelopmentEffects.of(List.of(capital.copy()), TestPower.BUILDINGS))
                .isEqualTo(perLevel(capital.urbanization() - 1));

        capital.setUrbanization(3);
        capital.buildings().add(new BuildingId("market"));
        capital.buildings().add(new BuildingId("mine"));
        other.setUrbanization(1);
        // Фікстура: за рівень (5, 1, 0, 2); market +5 bp, mine +10 bp.
        assertThat(DevelopmentEffects.of(List.of(capital, other), TestPower.BUILDINGS))
                .isEqualTo(new DevelopmentEffects(2 * 5 + 5 + 10, 2, 0, 4));
        assertThat(DevelopmentEffects.of(List.of(), TestPower.BUILDINGS)).isEqualTo(DevelopmentEffects.ZERO);
    }

    @Test
    void economyPhaseAppliesOwnedProvinceEffects() {
        WorldState plain = TestWorldStates.state();
        plain.provinces().values().forEach(province -> province.setUrbanization(1));
        plain.countries().get(FIRST).setGdp(100_000L);
        WorldState developed = plain.deepCopy();
        developed.provinces().get(FIRST_CAPITAL).setUrbanization(4);
        developed.provinces().get(FIRST_CAPITAL).buildings().add(new BuildingId("market"));

        Country before =
                TurnPipeline.resolve(plain, PACK).newState().countries().get(FIRST);
        Country after =
                TurnPipeline.resolve(developed, PACK).newState().countries().get(FIRST);
        assertThat(after.gdp()).isGreaterThan(before.gdp());
        assertThat(after.science()).isEqualTo(before.science() + 3);
        // Друга держава не отримує чужих ефектів.
        assertThat(TurnPipeline.resolve(developed, PACK).newState().countries().get(SECOND))
                .isEqualTo(
                        TurnPipeline.resolve(plain, PACK).newState().countries().get(SECOND));
    }

    private static DevelopmentEffects perLevel(int levels) {
        return new DevelopmentEffects(5 * levels, levels, 0, 2 * levels);
    }
}
