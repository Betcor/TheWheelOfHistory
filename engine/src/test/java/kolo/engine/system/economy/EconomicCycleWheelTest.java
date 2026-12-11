package kolo.engine.system.economy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.List;
import java.util.TreeMap;
import kolo.engine.content.EconomyDef;
import kolo.engine.content.TestPower;
import kolo.engine.content.WheelBalanceDef;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierSource;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.SourceKind;
import kolo.engine.rng.Rng;
import kolo.engine.state.CountryStats;
import kolo.engine.state.EconomicTrend;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.AppliedModifier;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.RolledSector;
import kolo.engine.wheel.Wheel;
import kolo.engine.wheel.WheelSpin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EconomicCycleWheelTest {

    private static final EconomyDef.Cycle CYCLE = TestPower.ECONOMY.cycle();
    private static final WheelBalanceDef WHEEL_BALANCE =
            new WheelBalanceDef(50, new TreeMap<>(), List.of(20, 12, 7, 4));

    @Test
    void distributionAtNeutralAdvantageMatchesWeights() {
        int spins = 100_000;
        Rng rng = Rng.of(2026L);
        EnumMap<EconomicTrend, Integer> counts = new EnumMap<>(EconomicTrend.class);
        for (EconomicTrend trend : EconomicTrend.values()) {
            counts.put(trend, 0);
        }

        for (int i = 0; i < spins; i++) {
            WheelSpin<EconomyDef.TrendSector> spin =
                    EconomicCycleWheel.spin(rng, CYCLE, WHEEL_BALANCE, Advantage.NONE, 0);
            EconomicTrend trend = spin.outcome().value().trend();
            counts.put(trend, counts.get(trend) + 1);
        }

        for (EconomyDef.TrendSector sector : CYCLE.sectors()) {
            double expected = sector.weight() / 10_000.0;
            double actual = counts.get(sector.trend()) / (double) spins;
            assertThat(actual).isCloseTo(expected, org.assertj.core.data.Offset.offset(0.008));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {-100, 0, 100})
    void boundaryAdvantagesPreserveSumAndCriticalMinimums(int rawAdvantage) {
        Advantage adv = Advantage.of(List.of(new AppliedModifier("test", "test", rawAdvantage)));
        WheelSpin<EconomyDef.TrendSector> spin = EconomicCycleWheel.spin(Rng.of(42L), CYCLE, WHEEL_BALANCE, adv, 5);

        int sum = spin.record().sectors().stream()
                .mapToInt(RolledSector::weightBp)
                .sum();
        assertThat(sum).isEqualTo(Wheel.TOTAL_BP);
        for (RolledSector sector : spin.record().sectors()) {
            if (sector.tier() == OutcomeTier.CRIT_FAIL || sector.tier() == OutcomeTier.CRIT_SUCCESS) {
                assertThat(sector.weightBp()).isGreaterThanOrEqualTo(Wheel.MIN_CRITICAL_BP);
            }
        }
    }

    @Test
    void positiveAdvantageShiftsProbabilityTowardBoomAndNegativeTowardCrisis() {
        WheelSpin<EconomyDef.TrendSector> neg = EconomicCycleWheel.spin(
                Rng.of(1L), CYCLE, WHEEL_BALANCE, Advantage.of(List.of(new AppliedModifier("a", "a", -100))), 0);
        WheelSpin<EconomyDef.TrendSector> zero =
                EconomicCycleWheel.spin(Rng.of(1L), CYCLE, WHEEL_BALANCE, Advantage.NONE, 0);
        WheelSpin<EconomyDef.TrendSector> pos = EconomicCycleWheel.spin(
                Rng.of(1L), CYCLE, WHEEL_BALANCE, Advantage.of(List.of(new AppliedModifier("a", "a", 100))), 0);

        int boomNeg = weightOf(neg, EconomicTrend.BOOM);
        int boomZero = weightOf(zero, EconomicTrend.BOOM);
        int boomPos = weightOf(pos, EconomicTrend.BOOM);
        assertThat(boomNeg).isLessThan(boomZero).isLessThan(boomPos);

        int crisisNeg = weightOf(neg, EconomicTrend.CRISIS);
        int crisisZero = weightOf(zero, EconomicTrend.CRISIS);
        int crisisPos = weightOf(pos, EconomicTrend.CRISIS);
        assertThat(crisisNeg).isGreaterThan(crisisZero).isGreaterThan(crisisPos);
    }

    @Test
    void advantageCombinesModifiersStabilityHdiAndReform() {
        CountryStats stats = new CountryStats(10_000L, 80, 70, 20, 60, 0, 30);
        List<Modifier> mods = List.of(new Modifier(
                "m1",
                new ModifierSource(SourceKind.IDEOLOGY, "liberal_democracy"),
                ModifierTarget.wheel(EconomicCycleWheel.KIND),
                10,
                null,
                "mod.test"));

        Advantage withoutReform = EconomicCycleWheel.advantage(CYCLE, WHEEL_BALANCE, stats, mods, 0, 0);
        // 10 (mod) + (80-50)*4/10 (=12) + (70-50)*2/10 (=4) = 26
        assertThat(withoutReform.value()).isEqualTo(26);

        Advantage withReform2 = EconomicCycleWheel.advantage(CYCLE, WHEEL_BALANCE, stats, mods, 2, 0);
        // 26 + (20 + 12) = 58
        assertThat(withReform2.value()).isEqualTo(58);
        assertThat(withReform2.modifiers())
                .extracting(AppliedModifier::sourceId)
                .contains("economic_reform");
    }

    private static int weightOf(WheelSpin<EconomyDef.TrendSector> spin, EconomicTrend trend) {
        return spin.record().sectors().stream()
                .filter(s -> s.id().equals(trend.key()))
                .findFirst()
                .orElseThrow()
                .weightBp();
    }
}
