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

class ColonizationWheelTest {

    private static final BuildingsDef.ColonizationDef DEF = TestPower.BUILDINGS.colonization();
    private static final WheelBalanceDef BALANCE = new WheelBalanceDef(50, new TreeMap<>(), List.of(20, 12, 7, 4));

    @Test
    void distributionAtNeutralAdvantageMatchesWeights() {
        int spins = 100_000;
        Rng rng = Rng.of(2026L);
        EnumMap<ColonizationWheel.Outcome, Integer> counts = new EnumMap<>(ColonizationWheel.Outcome.class);
        for (int i = 0; i < spins; i++) {
            counts.merge(
                    ColonizationWheel.spin(rng, DEF, BALANCE, Advantage.NONE, 0)
                            .outcome()
                            .value(),
                    1,
                    Integer::sum);
        }
        for (BuildingsDef.Sector sector : DEF.sectors()) {
            double actual = counts.getOrDefault(
                            ColonizationWheel.Outcome.valueOf(sector.id().toUpperCase()), 0)
                    / (double) spins;
            assertThat(actual).isCloseTo(sector.weight() / 10_000.0, Offset.offset(0.008));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {-100, 0, 100})
    void boundaryAdvantagesPreserveSumAndCriticalMinimums(int raw) {
        WheelSpin<ColonizationWheel.Outcome> spin = ColonizationWheel.spin(Rng.of(42L), DEF, BALANCE, adv(raw), 3);
        assertThat(spin.record().sectors().stream()
                        .mapToInt(RolledSector::weightBp)
                        .sum())
                .isEqualTo(Wheel.TOTAL_BP);
        for (RolledSector sector : spin.record().sectors()) {
            if (sector.tier() == OutcomeTier.CRIT_FAIL || sector.tier() == OutcomeTier.CRIT_SUCCESS) {
                assertThat(sector.weightBp()).isGreaterThanOrEqualTo(Wheel.MIN_CRITICAL_BP);
            }
        }
        assertThat(spin.record().kind()).isEqualTo(ColonizationWheel.KIND);
    }

    @Test
    void advantageShiftsTowardSuccess() {
        int neg = weight(ColonizationWheel.spin(Rng.of(1L), DEF, BALANCE, adv(-100), 0), "success");
        int zero = weight(ColonizationWheel.spin(Rng.of(1L), DEF, BALANCE, Advantage.NONE, 0), "success");
        int pos = weight(ColonizationWheel.spin(Rng.of(1L), DEF, BALANCE, adv(100), 0), "success");
        assertThat(neg).isLessThan(zero).isLessThan(pos);
        int worstNeg = weight(ColonizationWheel.spin(Rng.of(1L), DEF, BALANCE, adv(-100), 0), "scandal");
        int worstPos = weight(ColonizationWheel.spin(Rng.of(1L), DEF, BALANCE, adv(100), 0), "scandal");
        assertThat(worstNeg).isGreaterThan(worstPos);
    }

    @Test
    void advantageCombinesModifiersAndState() {
        List<Modifier> mods = List.of(new Modifier(
                "m1",
                new ModifierSource(SourceKind.IDEOLOGY, "liberal_democracy"),
                ModifierTarget.wheel(ColonizationWheel.KIND),
                10,
                null,
                "mod.test"));
        // 10 (mod) + (30-50)*N/10
        Advantage advantage = ColonizationWheel.advantage(DEF, 30, mods, 0);
        assertThat(advantage.value())
                .isEqualTo(10
                        + Math.floorDiv(
                                (30 - DEF.advantage().stabilityNeutral())
                                        * DEF.advantage().stabilityPer10(),
                                10));
    }

    private static Advantage adv(int raw) {
        return Advantage.of(List.of(new AppliedModifier("test", "test", raw)));
    }

    private static int weight(WheelSpin<ColonizationWheel.Outcome> spin, String id) {
        return spin.record().sectors().stream()
                .filter(s -> s.id().equals(id))
                .findFirst()
                .orElseThrow()
                .weightBp();
    }
}
