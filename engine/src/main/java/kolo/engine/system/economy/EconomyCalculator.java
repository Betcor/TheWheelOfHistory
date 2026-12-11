package kolo.engine.system.economy;

import java.util.Objects;
import kolo.engine.content.EconomyDef;
import kolo.engine.error.Checks;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.CountryStats;
import kolo.engine.state.EconomicTrend;
import kolo.engine.state.Stat;
import kolo.engine.util.Fixed;

/**
 * Чисті формули щорічного економічного розрахунку (GD §5.2, §7.1–7.2): лише цілочисельна арифметика, без побічних
 * ефектів.
 */
public final class EconomyCalculator {

    private static final int HDI_UNIT = 100;

    private EconomyCalculator() {}

    /** Оновлений цілий ІЛР і залишок у сотих частках ({@code -99..99}). */
    public record HdiUpdate(int hdi, int progress) {}

    /** Вартість економічної реформи рівня {@code level} зі скарбниці (щонайменше {@code level} млн $). */
    public static long reformCost(EconomyDef.Cycle cycle, long gdp, int level) {
        Objects.requireNonNull(cycle, "cycle");
        Checks.inRange("level", level, 1, Integer.MAX_VALUE);
        long perLevel = Math.max(1L, Fixed.applyBp(Math.max(0L, gdp), cycle.reformCostGdpBp()));
        return Math.multiplyExact(perLevel, level);
    }

    /** Ефективність збору податків у bp залежно від ефективної стабільності (GD §5.2). */
    public static int taxEfficiencyBp(EconomyDef.Tax tax, int effectiveStability) {
        Objects.requireNonNull(tax, "tax");
        long raw = (long) tax.baseEfficiencyBp() + Fixed.mulDiv(effectiveStability, tax.stabilityEfficiencyBp(), 100);
        return Math.clamp(raw, tax.minEfficiencyBp(), tax.maxEfficiencyBp());
    }

    /** Річний дохід бюджету: {@code ВВП × податкова ставка × ефективність} (GD §5.2). */
    public static long annualRevenue(long effectiveGdp, int taxRateBp, int efficiencyBp) {
        long base = Math.max(0L, effectiveGdp);
        long taxed = Fixed.applyBp(base, taxRateBp);
        return Fixed.applyBp(taxed, efficiencyBp);
    }

    /**
     * Річний ріст ВВП у bp: тренд економічного циклу + інфраструктура + податки + стартова розвиненість економіки +
     * ІЛР (GD §5.2).
     */
    public static int gdpGrowthBp(
            EconomyDef eco,
            EconomicTrend trend,
            BudgetAllocation budget,
            int taxRateBp,
            int devEconomy,
            int effectiveHdi,
            DevelopmentEffects effects) {
        Objects.requireNonNull(eco, "eco");
        Objects.requireNonNull(trend, "trend");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(effects, "effects");

        int trendBp = eco.cycle().sector(trend).gdpGrowthBp();
        int infraBp = Fixed.mulDiv(
                budget.infrastructureBp() - eco.gdpGrowth().infrastructureBaselineBp(),
                eco.gdpGrowth().infrastructurePer1000Bp(),
                1000);
        int taxBp = Fixed.mulDiv(taxRateBp - eco.tax().neutralBp(), eco.tax().growthPer1000Bp(), 1000);
        int devBp = devEconomy * eco.gdpGrowth().developmentEconomyBp();
        int hdiBp = Fixed.mulDiv(
                effectiveHdi - eco.gdpGrowth().hdiNeutral(), eco.gdpGrowth().hdiPer10Bp(), 10);

        long total = (long) trendBp + infraBp + taxBp + devBp + hdiBp + effects.gdpGrowthBp();
        return Math.clamp(total, eco.gdpGrowth().minBp(), eco.gdpGrowth().maxBp());
    }

    /** Новий загальний ВВП після річного росту {@code growthBp}. */
    public static long nextGdp(long currentGdp, int growthBp) {
        if (currentGdp <= 0L) {
            return 0L;
        }
        long factor = Fixed.BP_SCALE + growthBp;
        if (factor <= 0L) {
            return 1L;
        }
        return Math.max(1L, Fixed.mulDiv(currentGdp, factor, Fixed.BP_SCALE));
    }

    /** ВВП на душу (умовних доларів 1970 року) за загальним ВВП (млн $) і населенням у тисячах. */
    public static int gdpPerCapita(long gdp, long totalPopulationK) {
        if (gdp <= 0L || totalPopulationK <= 0L) {
            return 0;
        }
        long perCapita = Math.floorDiv(Math.multiplyExact(gdp, 1000L), totalPopulationK);
        return (int) Math.min(Integer.MAX_VALUE, perCapita);
    }

    /** Цільова стабільність (0..100): ІЛР, легітимність, втома від війни, соціалка, податки (GD §5.2). */
    public static int targetStability(
            EconomyDef eco,
            CountryStats effective,
            BudgetAllocation budget,
            int taxRateBp,
            DevelopmentEffects effects) {
        Objects.requireNonNull(eco, "eco");
        Objects.requireNonNull(effective, "effective");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(effects, "effects");

        EconomyDef.Stability def = eco.stability();
        int hdiPart = Fixed.applyBp(effective.hdi(), def.hdiWeightBp());
        int legitimacyPart = Fixed.applyBp(effective.legitimacy(), def.legitimacyWeightBp());
        int warPart = Fixed.applyBp(effective.warWeariness(), def.warWearinessWeightBp());
        int socialPart = Fixed.mulDiv(budget.socialBp() - def.socialBaselineBp(), def.socialTargetPer1000Bp(), 1000);
        int taxPart = Fixed.mulDiv(taxRateBp - eco.tax().neutralBp(), eco.tax().stabilityPer1000Bp(), 1000);

        long target = (long) def.baseTarget()
                + hdiPart
                + legitimacyPart
                + warPart
                + socialPart
                + taxPart
                + effects.stability();
        return (int) Stat.STABILITY.clamp(target);
    }

    /**
     * Нова базова стабільність: тягнеться до цільового значення на частку {@code pullStepBp}, але щонайменше на ±1,
     * якщо є розрив, і без перельоту (GD §5.2).
     */
    public static int nextStability(int currentBase, int target, int pullStepBp) {
        int diff = target - currentBase;
        if (diff == 0) {
            return currentBase;
        }
        int distance = Math.abs(diff);
        int step = Math.min(distance, Math.max(1, Fixed.applyBp(distance, pullStepBp)));
        return (int) Stat.STABILITY.clamp(diff > 0 ? currentBase + step : currentBase - step);
    }

    /** Річна зміна ІЛР у сотих частках одиниці (GD §5.2). */
    public static int hdiDeltaHundredths(
            EconomyDef eco, CountryStats effective, BudgetAllocation budget, DevelopmentEffects effects) {
        Objects.requireNonNull(eco, "eco");
        Objects.requireNonNull(effective, "effective");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(effects, "effects");

        EconomyDef.Hdi def = eco.hdi();
        int socialPart = Fixed.mulDiv(budget.socialBp() - def.socialBaselineBp(), def.socialPer1000Bp(), 1000);
        int sciencePart = Fixed.mulDiv(budget.scienceBp() - def.scienceBaselineBp(), def.sciencePer1000Bp(), 1000);
        int peaceOrWar = effective.warWeariness() == 0
                ? def.peaceBonus()
                : Fixed.mulDiv(effective.warWeariness(), def.warWearinessPenaltyPer10(), 10);
        int stabilityPenalty = effective.stability() < def.lowStabilityThreshold() ? def.lowStabilityPenalty() : 0;

        long total = (long) socialPart + sciencePart + peaceOrWar + stabilityPenalty + effects.hdiHundredths();
        return Math.clamp(total, def.minDelta(), def.maxDelta());
    }

    /** Застосовує зміну в сотих частках до ІЛР та його накопиченого залишку. */
    public static HdiUpdate nextHdi(int currentHdi, int currentProgress, int deltaHundredths) {
        int total = currentProgress + deltaHundredths;
        int whole = total / HDI_UNIT;
        int rem = total % HDI_UNIT;
        int raw = currentHdi + whole;
        if (raw >= Stat.HDI.max() || (raw == Stat.HDI.max() && rem > 0)) {
            return new HdiUpdate((int) Stat.HDI.max(), 0);
        }
        if (raw <= Stat.HDI.min() && (raw < Stat.HDI.min() || rem < 0)) {
            return new HdiUpdate((int) Stat.HDI.min(), 0);
        }
        return new HdiUpdate(raw, rem);
    }

    /** Базовий науковий потенціал держави, очок/рік (GD §5.2). */
    public static int nextScience(
            EconomyDef.Science def,
            int effectiveHdi,
            int scienceBudgetBp,
            int devEnergyScience,
            DevelopmentEffects effects) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(effects, "effects");
        long raw = (long) def.basePoints()
                + Fixed.mulDiv(effectiveHdi, def.per10Hdi(), 10)
                + Fixed.mulDiv(scienceBudgetBp, def.per1000BudgetBp(), 1000)
                + (long) devEnergyScience * def.perDevelopmentLevel()
                + effects.science();
        return (int) Math.clamp(raw, 1L, Stat.SCIENCE.max());
    }
}
