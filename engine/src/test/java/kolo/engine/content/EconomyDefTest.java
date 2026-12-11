package kolo.engine.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ValidationException;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.BudgetCategory;
import kolo.engine.state.CountryEconomy;
import kolo.engine.state.EconomicTrend;
import kolo.engine.wheel.OutcomeTier;
import org.junit.jupiter.api.Test;

class EconomyDefTest {

    @Test
    void budgetAllocationValidatesSumAndDistributesExactly() {
        BudgetAllocation budget = new BudgetAllocation(2000, 1000, 1500, 2000, 1500, 500, 1500);

        assertThat(budget.bp(BudgetCategory.RESERVE)).isEqualTo(1500);
        EnumMap<BudgetCategory, Long> shares = budget.distribute(1001L);
        long sum = shares.values().stream().mapToLong(Long::longValue).sum();
        assertThat(sum).isEqualTo(1001L);
        // 1001 × 2000 / 10000 = 200.2: ARMY (індекс 0) виграє найбільший залишок при рівності з SOCIAL
        assertThat(shares.get(BudgetCategory.ARMY)).isEqualTo(201L);
        assertThat(shares.get(BudgetCategory.SOCIAL)).isEqualTo(200L);

        BudgetAllocation withZero = new BudgetAllocation(0, 0, 5000, 0, 0, 0, 5000);
        EnumMap<BudgetCategory, Long> zeroShares = withZero.distribute(1L);
        assertThat(zeroShares.get(BudgetCategory.ARMY)).isZero();
        assertThat(zeroShares.get(BudgetCategory.SCIENCE) + zeroShares.get(BudgetCategory.RESERVE))
                .isEqualTo(1L);
    }

    @Test
    void budgetAllocationRejectsWrongSumOrNegativeShare() {
        assertThatThrownBy(() -> new BudgetAllocation(2000, 1000, 1500, 2000, 1500, 500, 1499))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.VALUE_OUT_OF_RANGE));
        assertThatThrownBy(() -> new BudgetAllocation(-100, 1100, 1500, 2000, 1500, 500, 3500))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.VALUE_OUT_OF_RANGE));
    }

    @Test
    void countryEconomyRejectsOutOfRangeValues() {
        assertThatThrownBy(() -> new CountryEconomy(
                        -1L,
                        50,
                        0,
                        20,
                        50,
                        0,
                        10,
                        0L,
                        TestPower.ECONOMY.defaultBudget(),
                        2000,
                        EconomicTrend.STABILITY,
                        0))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> new CountryEconomy(
                        100L,
                        50,
                        100,
                        20,
                        50,
                        0,
                        10,
                        0L,
                        TestPower.ECONOMY.defaultBudget(),
                        2000,
                        EconomicTrend.STABILITY,
                        0))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> new CountryEconomy(
                        100L,
                        101,
                        0,
                        20,
                        50,
                        0,
                        10,
                        0L,
                        TestPower.ECONOMY.defaultBudget(),
                        2000,
                        EconomicTrend.STABILITY,
                        0))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void cycleDefRequiresAllTrendsUniqueAndOrdered() {
        List<EconomyDef.TrendSector> valid = TestPower.ECONOMY.cycle().sectors();

        // Missing trend
        List<EconomyDef.TrendSector> missing = valid.subList(0, valid.size() - 1);
        assertThatThrownBy(() -> new EconomyDef.Cycle(5, 50, 4, 50, 2, 200, -3, 2, missing))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MISSING_DEFINITION));

        // Duplicate trend
        List<EconomyDef.TrendSector> dup = new ArrayList<>(valid);
        dup.set(
                5,
                new EconomyDef.TrendSector(
                        EconomicTrend.CRISIS, "Дубль", "Дубль.", 1000, OutcomeTier.CRIT_SUCCESS, 95, 600));
        assertThatThrownBy(() -> new EconomyDef.Cycle(5, 50, 4, 50, 2, 200, -3, 2, dup))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.DUPLICATE_ID));

        // Out-of-order growth
        List<EconomyDef.TrendSector> badGrowth = new ArrayList<>(valid);
        badGrowth.set(
                1,
                new EconomyDef.TrendSector(
                        EconomicTrend.RECESSION, "Рецесія", "Спад.", 1400, OutcomeTier.FAIL, 20, -500));
        assertThatThrownBy(() -> new EconomyDef.Cycle(5, 50, 4, 50, 2, 200, -3, 2, badGrowth))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUT_OF_ORDER));

        // Out-of-order tier
        List<EconomyDef.TrendSector> badTier = new ArrayList<>(valid);
        badTier.set(
                4,
                new EconomyDef.TrendSector(
                        EconomicTrend.GROWTH, "Ріст", "Пожвавлення.", 2400, OutcomeTier.FAIL, 75, 350));
        assertThatThrownBy(() -> new EconomyDef.Cycle(5, 50, 4, 50, 2, 200, -3, 2, badTier))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUT_OF_ORDER));
    }

    @Test
    void taxDefRejectsDefaultOutsideMinMax() {
        assertThatThrownBy(() -> new EconomyDef.Tax(400, 500, 6000, 2000, 7000, 4000, 2500, 12_500, -60, -8))
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.VALUE_OUT_OF_RANGE));
    }
}
