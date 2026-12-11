package kolo.engine.system.economy;

import static org.assertj.core.api.Assertions.assertThat;

import kolo.engine.content.EconomyDef;
import kolo.engine.content.TestPower;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.CountryStats;
import kolo.engine.state.EconomicTrend;
import org.junit.jupiter.api.Test;

class EconomyCalculatorTest {

    private static final EconomyDef ECO = TestPower.ECONOMY;

    @Test
    void revenueScalesWithGdpTaxRateAndStabilityEfficiency() {
        int effLow = EconomyCalculator.taxEfficiencyBp(ECO.tax(), 0);
        int effMid = EconomyCalculator.taxEfficiencyBp(ECO.tax(), 50);
        int effHigh = EconomyCalculator.taxEfficiencyBp(ECO.tax(), 100);

        assertThat(effLow).isEqualTo(7000);
        assertThat(effMid).isEqualTo(9000);
        assertThat(effHigh).isEqualTo(11_000);

        // ВВП 10_000, податок 20% → 2000 × 90% = 1800
        assertThat(EconomyCalculator.annualRevenue(10_000L, 2000, effMid)).isEqualTo(1800L);
        assertThat(EconomyCalculator.annualRevenue(0L, 2000, effHigh)).isZero();
    }

    @Test
    void gdpGrowthReflectsTrendInfrastructureTaxDevelopmentAndHdi() {
        BudgetAllocation neutral = ECO.defaultBudget();
        int baseGrowth = EconomyCalculator.gdpGrowthBp(
                ECO, EconomicTrend.STABILITY, neutral, 2000, 0, 50, DevelopmentEffects.ZERO);
        assertThat(baseGrowth).isEqualTo(150);

        // Вища інфраструктура й нижчі податки прискорюють ріст
        BudgetAllocation proGrowth = new BudgetAllocation(1000, 500, 1500, 2000, 3500, 500, 1000);
        int fastGrowth =
                EconomyCalculator.gdpGrowthBp(ECO, EconomicTrend.BOOM, proGrowth, 1000, 2, 80, DevelopmentEffects.ZERO);
        assertThat(fastGrowth).isGreaterThan(baseGrowth);
        assertThat(fastGrowth).isLessThanOrEqualTo(ECO.gdpGrowth().maxBp());

        // Криза й високі податки гальмують економіку
        int slowGrowth = EconomyCalculator.gdpGrowthBp(
                ECO, EconomicTrend.CRISIS, neutral, 5000, -3, 20, DevelopmentEffects.ZERO);
        assertThat(slowGrowth).isLessThan(0);
        assertThat(slowGrowth).isGreaterThanOrEqualTo(ECO.gdpGrowth().minBp());
    }

    @Test
    void nextGdpNeverDropsBelowOneForPositiveEconomyAndUpdatesPerCapita() {
        assertThat(EconomyCalculator.nextGdp(0L, 500)).isZero();
        assertThat(EconomyCalculator.nextGdp(1L, -1500)).isEqualTo(1L);
        assertThat(EconomyCalculator.nextGdp(10_000L, 350)).isEqualTo(10_350L);
        assertThat(EconomyCalculator.gdpPerCapita(10_000L, 5_000L)).isEqualTo(2000);
        assertThat(EconomyCalculator.gdpPerCapita(10_000L, 0L)).isZero();
    }

    @Test
    void stabilityPullsSymmetricallyTowardTargetWithoutOvershootOrStall() {
        CountryStats healthy = new CountryStats(10_000L, 60, 80, 30, 80, 0, 40);
        CountryStats exhausted = new CountryStats(10_000L, 60, 40, 30, 40, 80, 20);

        int highTarget =
                EconomyCalculator.targetStability(ECO, healthy, ECO.defaultBudget(), 2000, DevelopmentEffects.ZERO);
        int lowTarget =
                EconomyCalculator.targetStability(ECO, exhausted, ECO.defaultBudget(), 4000, DevelopmentEffects.ZERO);
        assertThat(highTarget).isGreaterThan(lowTarget);

        // Тяжіння зверху і знизу сходиться рівно до цілі
        int up = 20;
        for (int i = 0; i < 30; i++) {
            up = EconomyCalculator.nextStability(up, 65, ECO.stability().pullStepBp());
        }
        assertThat(up).isEqualTo(65);

        int down = 95;
        for (int i = 0; i < 30; i++) {
            down = EconomyCalculator.nextStability(down, 40, ECO.stability().pullStepBp());
        }
        assertThat(down).isEqualTo(40);

        // Мінімальний крок ±1 за різниці в 1 одиницю
        assertThat(EconomyCalculator.nextStability(59, 60, 100)).isEqualTo(60);
        assertThat(EconomyCalculator.nextStability(61, 60, 100)).isEqualTo(60);
    }

    @Test
    void hdiAccumulatesHundredthsAndClampsAtBounds() {
        EconomyCalculator.HdiUpdate step1 = EconomyCalculator.nextHdi(50, 0, 60);
        assertThat(step1).isEqualTo(new EconomyCalculator.HdiUpdate(50, 60));

        EconomyCalculator.HdiUpdate step2 = EconomyCalculator.nextHdi(step1.hdi(), step1.progress(), 60);
        assertThat(step2).isEqualTo(new EconomyCalculator.HdiUpdate(51, 20));

        EconomyCalculator.HdiUpdate drop = EconomyCalculator.nextHdi(50, -40, -80);
        assertThat(drop).isEqualTo(new EconomyCalculator.HdiUpdate(49, -20));

        assertThat(EconomyCalculator.nextHdi(100, 0, 75)).isEqualTo(new EconomyCalculator.HdiUpdate(100, 0));
        assertThat(EconomyCalculator.nextHdi(0, 0, -75)).isEqualTo(new EconomyCalculator.HdiUpdate(0, 0));
    }

    @Test
    void reformCostScalesLinearlyWithLevelAndHasMinimumOfLevel() {
        assertThat(EconomyCalculator.reformCost(ECO.cycle(), 10_000L, 1)).isEqualTo(200L);
        assertThat(EconomyCalculator.reformCost(ECO.cycle(), 10_000L, 3)).isEqualTo(600L);
        assertThat(EconomyCalculator.reformCost(ECO.cycle(), 10L, 2)).isEqualTo(2L);
    }

    @Test
    void sciencePotentialReflectsHdiBudgetAndDevelopment() {
        int base = EconomyCalculator.nextScience(ECO.science(), 50, 1500, 0, DevelopmentEffects.ZERO);
        int high = EconomyCalculator.nextScience(ECO.science(), 80, 3000, 2, DevelopmentEffects.ZERO);
        int floor = EconomyCalculator.nextScience(ECO.science(), 0, 0, -3, DevelopmentEffects.ZERO);

        assertThat(high).isGreaterThan(base);
        assertThat(floor).isEqualTo(1);
    }

    @Test
    void positiveDevelopmentEffectsRaiseEachStat() {
        DevelopmentEffects fx = new DevelopmentEffects(40, 3, 2, 5);
        BudgetAllocation neutral = ECO.defaultBudget();
        CountryStats stats = new CountryStats(10_000L, 60, 50, 30, 50, 0, 40);

        assertThat(EconomyCalculator.gdpGrowthBp(ECO, EconomicTrend.STABILITY, neutral, 2000, 0, 50, fx))
                .isEqualTo(EconomyCalculator.gdpGrowthBp(
                                ECO, EconomicTrend.STABILITY, neutral, 2000, 0, 50, DevelopmentEffects.ZERO)
                        + 40);
        assertThat(EconomyCalculator.targetStability(ECO, stats, neutral, 2000, fx))
                .isGreaterThan(EconomyCalculator.targetStability(ECO, stats, neutral, 2000, DevelopmentEffects.ZERO));
        assertThat(EconomyCalculator.hdiDeltaHundredths(ECO, stats, neutral, fx))
                .isGreaterThan(EconomyCalculator.hdiDeltaHundredths(ECO, stats, neutral, DevelopmentEffects.ZERO));
        assertThat(EconomyCalculator.nextScience(ECO.science(), 50, 1500, 0, fx))
                .isGreaterThan(EconomyCalculator.nextScience(ECO.science(), 50, 1500, 0, DevelopmentEffects.ZERO));
    }

    @Test
    void developmentEffectsRespectClamps() {
        DevelopmentEffects huge = new DevelopmentEffects(1_000_000, 1_000_000, 1_000_000, 1_000_000);
        BudgetAllocation neutral = ECO.defaultBudget();
        CountryStats stats = new CountryStats(10_000L, 60, 50, 30, 50, 0, 40);

        assertThat(EconomyCalculator.gdpGrowthBp(ECO, EconomicTrend.BOOM, neutral, 2000, 0, 50, huge))
                .isEqualTo(ECO.gdpGrowth().maxBp());
        assertThat(EconomyCalculator.targetStability(ECO, stats, neutral, 2000, huge))
                .isEqualTo(100);
        assertThat(EconomyCalculator.hdiDeltaHundredths(ECO, stats, neutral, huge))
                .isEqualTo(ECO.hdi().maxDelta());
        // Наука обмежена лише знизу (1) і Stat.SCIENCE.max(): ефект додається повністю.
        assertThat(EconomyCalculator.nextScience(ECO.science(), 50, 1500, 0, huge))
                .isEqualTo(
                        EconomyCalculator.nextScience(ECO.science(), 50, 1500, 0, DevelopmentEffects.ZERO) + 1_000_000);
    }
}
