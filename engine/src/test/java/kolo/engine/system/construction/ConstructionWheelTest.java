package kolo.engine.system.construction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.List;
import java.util.TreeMap;
import kolo.engine.content.BuildingsDef;
import kolo.engine.content.TestPower;
import kolo.engine.content.WheelBalanceDef;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierSource;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.SourceKind;
import kolo.engine.rng.Rng;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.AppliedModifier;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.RolledSector;
import kolo.engine.wheel.Wheel;
import kolo.engine.wheel.WheelSpin;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ConstructionWheelTest {

    private static final BuildingsDef.ConstructionWheelDef DEF = TestPower.BUILDINGS.constructionWheel();
    private static final WheelBalanceDef BALANCE = new WheelBalanceDef(50, new TreeMap<>(), List.of(20, 12, 7, 4));

    @Test
    void distributionAtNeutralAdvantageMatchesWeights() {
        int spins = 100_000;
        Rng rng = Rng.of(2026L);
        EnumMap<ConstructionWheel.Outcome, Integer> counts = new EnumMap<>(ConstructionWheel.Outcome.class);
        for (int i = 0; i < spins; i++) {
            counts.merge(
                    ConstructionWheel.spin(rng, DEF, BALANCE, Advantage.NONE, 0)
                            .outcome()
                            .value(),
                    1,
                    Integer::sum);
        }
        for (BuildingsDef.Sector sector : DEF.sectors()) {
            double actual = counts.getOrDefault(
                            ConstructionWheel.Outcome.valueOf(sector.id().toUpperCase()), 0)
                    / (double) spins;
            assertThat(actual).isCloseTo(sector.weight() / 10_000.0, Offset.offset(0.008));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {-100, 0, 100})
    void boundaryAdvantagesPreserveSumAndCriticalMinimums(int raw) {
        WheelSpin<ConstructionWheel.Outcome> spin = ConstructionWheel.spin(Rng.of(42L), DEF, BALANCE, adv(raw), 3);
        assertThat(spin.record().sectors().stream()
                        .mapToInt(RolledSector::weightBp)
                        .sum())
                .isEqualTo(Wheel.TOTAL_BP);
        for (RolledSector sector : spin.record().sectors()) {
            if (sector.tier() == OutcomeTier.CRIT_FAIL || sector.tier() == OutcomeTier.CRIT_SUCCESS) {
                assertThat(sector.weightBp()).isGreaterThanOrEqualTo(Wheel.MIN_CRITICAL_BP);
            }
        }
        assertThat(spin.record().kind()).isEqualTo(ConstructionWheel.KIND);
    }

    @Test
    void advantageShiftsTowardSuccess() {
        int neg = weight(ConstructionWheel.spin(Rng.of(1L), DEF, BALANCE, adv(-100), 0), "success");
        int zero = weight(ConstructionWheel.spin(Rng.of(1L), DEF, BALANCE, Advantage.NONE, 0), "success");
        int pos = weight(ConstructionWheel.spin(Rng.of(1L), DEF, BALANCE, adv(100), 0), "success");
        assertThat(neg).isLessThan(zero).isLessThan(pos);
        int worstNeg = weight(ConstructionWheel.spin(Rng.of(1L), DEF, BALANCE, adv(-100), 0), "failure");
        int worstPos = weight(ConstructionWheel.spin(Rng.of(1L), DEF, BALANCE, adv(100), 0), "failure");
        assertThat(worstNeg).isGreaterThan(worstPos);
    }

    @Test
    void advantageCombinesModifiersAndState() {
        List<Modifier> mods = List.of(new Modifier(
                "m1",
                new ModifierSource(SourceKind.IDEOLOGY, "liberal_democracy"),
                ModifierTarget.wheel(ConstructionWheel.KIND),
                10,
                null,
                "mod.test"));
        // 10 (mod) + (80-50)*4/10 (=12) + (3-1)*5 (=10) + (3500-1500)*5/1000 (=10) = 42
        Advantage advantage = ConstructionWheel.advantage(DEF, 80, 3, 3500, mods, 0);
        assertThat(advantage.value()).isEqualTo(42);
    }

    private static Advantage adv(int raw) {
        return Advantage.of(List.of(new AppliedModifier("test", "test", raw)));
    }

    private static int weight(WheelSpin<ConstructionWheel.Outcome> spin, String id) {
        return spin.record().sectors().stream()
                .filter(s -> s.id().equals(id))
                .findFirst()
                .orElseThrow()
                .weightBp();
    }
}
