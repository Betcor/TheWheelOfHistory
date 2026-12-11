package kolo.engine.content;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.InvariantViolationException;
import kolo.engine.error.ValidationException;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.EconomicTrend;
import kolo.engine.state.Stat;
import kolo.engine.util.Fixed;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.Wheel;

/**
 * Налаштування економіки, податків, динаміки ВВП/стабільності/ІЛР/науки й 5-річного колеса економічного циклу
 * (GD §5.2, §7.1–7.2). Усі числа балансу живуть у {@code economy.yaml}.
 */
public record EconomyDef(
        Initial initial,
        BudgetAllocation defaultBudget,
        Tax tax,
        GdpGrowth gdpGrowth,
        Stability stability,
        Hdi hdi,
        Science science,
        Cycle cycle) {

    public EconomyDef {
        Objects.requireNonNull(initial, "initial");
        Objects.requireNonNull(defaultBudget, "defaultBudget");
        Objects.requireNonNull(tax, "tax");
        Objects.requireNonNull(gdpGrowth, "gdpGrowth");
        Objects.requireNonNull(stability, "stability");
        Objects.requireNonNull(hdi, "hdi");
        Objects.requireNonNull(science, "science");
        Objects.requireNonNull(cycle, "cycle");
    }

    /** Стартові економічні показники держави на 1970 рік. */
    public record Initial(int treasuryGdpBp, int stability, int legitimacy, int influence) {
        public Initial {
            Checks.inRange("economy.initial.treasury_gdp_bp", treasuryGdpBp, 0, Fixed.BP_SCALE);
            Checks.inRange(
                    "economy.initial.stability", stability, (int) Stat.STABILITY.min(), (int) Stat.STABILITY.max());
            Checks.inRange(
                    "economy.initial.legitimacy", legitimacy, (int) Stat.LEGITIMACY.min(), (int) Stat.LEGITIMACY.max());
            Checks.inRange(
                    "economy.initial.influence", influence, (int) Stat.INFLUENCE.min(), (int) Stat.INFLUENCE.max());
        }
    }

    /** Податкова ставка, ефективність збору і вплив податків на ріст ВВП та цільову стабільність (GD §5.2, §7.1). */
    public record Tax(
            int defaultBp,
            int minBp,
            int maxBp,
            int neutralBp,
            int baseEfficiencyBp,
            int stabilityEfficiencyBp,
            int minEfficiencyBp,
            int maxEfficiencyBp,
            int growthPer1000Bp,
            int stabilityPer1000Bp) {
        public Tax {
            Checks.inRange("economy.tax.min_bp", minBp, 0, Fixed.BP_SCALE);
            Checks.inRange("economy.tax.max_bp", maxBp, minBp, Fixed.BP_SCALE);
            Checks.inRange("economy.tax.default_bp", defaultBp, minBp, maxBp);
            Checks.inRange("economy.tax.neutral_bp", neutralBp, minBp, maxBp);
            Checks.inRange("economy.tax.base_efficiency_bp", baseEfficiencyBp, 0, 20_000);
            Checks.inRange("economy.tax.stability_efficiency_bp", stabilityEfficiencyBp, 0, 20_000);
            Checks.inRange("economy.tax.min_efficiency_bp", minEfficiencyBp, 0, 20_000);
            Checks.inRange("economy.tax.max_efficiency_bp", maxEfficiencyBp, minEfficiencyBp, 20_000);
            Checks.inRange("economy.tax.growth_per_1000bp", growthPer1000Bp, -1000, 0);
            Checks.inRange("economy.tax.stability_per_1000bp", stabilityPer1000Bp, -50, 0);
        }
    }

    /** Параметри щорічного росту ВВП у базисних пунктах (GD §5.2). */
    public record GdpGrowth(
            int minBp,
            int maxBp,
            int infrastructureBaselineBp,
            int infrastructurePer1000Bp,
            int developmentEconomyBp,
            int hdiNeutral,
            int hdiPer10Bp) {
        public GdpGrowth {
            Checks.inRange("economy.gdp_growth.min_bp", minBp, -5000, 0);
            Checks.inRange("economy.gdp_growth.max_bp", maxBp, 0, 5000);
            Checks.inRange(
                    "economy.gdp_growth.infrastructure_baseline_bp", infrastructureBaselineBp, 0, Fixed.BP_SCALE);
            Checks.inRange("economy.gdp_growth.infrastructure_per_1000bp", infrastructurePer1000Bp, 0, 1000);
            Checks.inRange("economy.gdp_growth.development_economy_bp", developmentEconomyBp, 0, 500);
            Checks.inRange("economy.gdp_growth.hdi_neutral", hdiNeutral, 0, 100);
            Checks.inRange("economy.gdp_growth.hdi_per_10bp", hdiPer10Bp, 0, 500);
        }
    }

    /** Цільова стабільність і швидкість повернення до неї (GD §5.2). */
    public record Stability(
            int baseTarget,
            int hdiWeightBp,
            int legitimacyWeightBp,
            int warWearinessWeightBp,
            int socialBaselineBp,
            int socialTargetPer1000Bp,
            int pullStepBp,
            int unrestThreshold) {
        public Stability {
            Checks.inRange("economy.stability.base_target", baseTarget, 0, 100);
            Checks.inRange("economy.stability.hdi_weight_bp", hdiWeightBp, 0, Fixed.BP_SCALE);
            Checks.inRange("economy.stability.legitimacy_weight_bp", legitimacyWeightBp, 0, Fixed.BP_SCALE);
            Checks.inRange("economy.stability.war_weariness_weight_bp", warWearinessWeightBp, -Fixed.BP_SCALE, 0);
            Checks.inRange("economy.stability.social_baseline_bp", socialBaselineBp, 0, Fixed.BP_SCALE);
            Checks.inRange("economy.stability.social_target_per_1000bp", socialTargetPer1000Bp, 0, 50);
            Checks.inRange("economy.stability.pull_step_bp", pullStepBp, 1, Fixed.BP_SCALE);
            Checks.inRange("economy.stability.unrest_threshold", unrestThreshold, 0, 100);
        }
    }

    /**
     * Повільна динаміка ІЛР у сотих частках одиниці на рік (100 = +1 ІЛР) (GD §5.2).
     *
     * <p>Накопичення в сотих дає плавний ріст на кшталт +0,5 ІЛР/рік без дійсних чисел.
     */
    public record Hdi(
            int socialBaselineBp,
            int socialPer1000Bp,
            int scienceBaselineBp,
            int sciencePer1000Bp,
            int peaceBonus,
            int warWearinessPenaltyPer10,
            int lowStabilityThreshold,
            int lowStabilityPenalty,
            int minDelta,
            int maxDelta) {
        public Hdi {
            Checks.inRange("economy.hdi.social_baseline_bp", socialBaselineBp, 0, Fixed.BP_SCALE);
            Checks.inRange("economy.hdi.social_per_1000bp", socialPer1000Bp, 0, 500);
            Checks.inRange("economy.hdi.science_baseline_bp", scienceBaselineBp, 0, Fixed.BP_SCALE);
            Checks.inRange("economy.hdi.science_per_1000bp", sciencePer1000Bp, 0, 500);
            Checks.inRange("economy.hdi.peace_bonus", peaceBonus, 0, 500);
            Checks.inRange("economy.hdi.war_weariness_penalty_per_10", warWearinessPenaltyPer10, -500, 0);
            Checks.inRange("economy.hdi.low_stability_threshold", lowStabilityThreshold, 0, 100);
            Checks.inRange("economy.hdi.low_stability_penalty", lowStabilityPenalty, -500, 0);
            Checks.inRange("economy.hdi.min_delta", minDelta, -1000, 0);
            Checks.inRange("economy.hdi.max_delta", maxDelta, 0, 1000);
        }
    }

    /** Базовий науковий потенціал держави, очок/рік (GD §5.2). */
    public record Science(int basePoints, int per10Hdi, int per1000BudgetBp, int perDevelopmentLevel) {
        public Science {
            Checks.inRange("economy.science.base_points", basePoints, 0, 1000);
            Checks.inRange("economy.science.per_10_hdi", per10Hdi, 0, 500);
            Checks.inRange("economy.science.per_1000_budget_bp", per1000BudgetBp, 0, 500);
            Checks.inRange("economy.science.per_development_level", perDevelopmentLevel, 0, 500);
        }
    }

    /** Один сектор 5-річного колеса економічного циклу (GD §7.2). */
    public record TrendSector(
            EconomicTrend trend,
            String name,
            String description,
            int weight,
            OutcomeTier tier,
            int quality,
            int gdpGrowthBp) {
        public TrendSector {
            Objects.requireNonNull(trend, "trend");
            Checks.notBlank("economy.cycle.sector.name", name);
            Checks.notBlank("economy.cycle.sector.description", description);
            Checks.inRange("economy.cycle.sector.weight", weight, 1, Wheel.TOTAL_BP);
            Objects.requireNonNull(tier, "tier");
            Checks.inRange("economy.cycle.sector.quality", quality, 0, 100);
            Checks.inRange("economy.cycle.sector.gdp_growth_bp", gdpGrowthBp, -5000, 5000);
        }
    }

    /** Колесо економічного циклу й економічна реформа (GD §7.2). */
    public record Cycle(
            int intervalYears,
            int stabilityNeutral,
            int stabilityAdvantagePer10,
            int hdiNeutral,
            int hdiAdvantagePer10,
            int reformCostGdpBp,
            int reformStabilityPenalty,
            int reformStabilityDuration,
            List<TrendSector> sectors) {

        public Cycle {
            Checks.inRange("economy.cycle.interval_years", intervalYears, 1, 20);
            Checks.inRange("economy.cycle.stability_neutral", stabilityNeutral, 0, 100);
            Checks.inRange("economy.cycle.stability_advantage_per_10", stabilityAdvantagePer10, 0, 30);
            Checks.inRange("economy.cycle.hdi_neutral", hdiNeutral, 0, 100);
            Checks.inRange("economy.cycle.hdi_advantage_per_10", hdiAdvantagePer10, 0, 30);
            Checks.inRange("economy.cycle.reform_cost_gdp_bp", reformCostGdpBp, 1, Fixed.BP_SCALE);
            Checks.inRange("economy.cycle.reform_stability_penalty", reformStabilityPenalty, -50, 0);
            Checks.inRange("economy.cycle.reform_stability_duration", reformStabilityDuration, 1, 20);
            Objects.requireNonNull(sectors, "sectors");
            if (sectors.isEmpty()) {
                throw new ValidationException(
                        ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", "economy.cycle.sectors"));
            }
            EnumMap<EconomicTrend, TrendSector> seen = new EnumMap<>(EconomicTrend.class);
            int prevGrowth = Integer.MIN_VALUE;
            OutcomeTier prevTier = null;
            for (TrendSector sector : sectors) {
                Objects.requireNonNull(sector, "economy.cycle.sectors");
                if (seen.put(sector.trend(), sector) != null) {
                    throw new ValidationException(
                            ErrorCode.DUPLICATE_ID,
                            ErrorDetails.of(
                                    "field",
                                    "economy.cycle.sectors",
                                    "value",
                                    sector.trend().key()));
                }
                if (sector.gdpGrowthBp() <= prevGrowth) {
                    throw new ValidationException(
                            ErrorCode.OUT_OF_ORDER,
                            ErrorDetails.of(
                                    "field",
                                    "economy.cycle.sectors.gdp_growth_bp",
                                    "value",
                                    sector.trend().key()));
                }
                if (prevTier != null && sector.tier().ordinal() < prevTier.ordinal()) {
                    throw new ValidationException(
                            ErrorCode.OUT_OF_ORDER,
                            ErrorDetails.of(
                                    "field",
                                    "economy.cycle.sectors.tier",
                                    "value",
                                    sector.trend().key()));
                }
                prevGrowth = sector.gdpGrowthBp();
                prevTier = sector.tier();
            }
            for (EconomicTrend trend : EconomicTrend.values()) {
                if (!seen.containsKey(trend)) {
                    throw new ValidationException(
                            ErrorCode.MISSING_DEFINITION,
                            ErrorDetails.of("field", "economy.cycle.sectors", "value", trend.key()));
                }
            }
            sectors = List.copyOf(sectors);
        }

        /** Визначення сектора для тренду. */
        public TrendSector sector(EconomicTrend trend) {
            Objects.requireNonNull(trend, "trend");
            for (TrendSector sector : sectors) {
                if (sector.trend() == trend) {
                    return sector;
                }
            }
            throw new InvariantViolationException(
                    ErrorDetails.of("check", "economy_trend_sector", "value", trend.key()));
        }

        /** Мапа тренд → сектор для швидкого доступу. */
        public Map<EconomicTrend, TrendSector> sectorsByTrend() {
            EnumMap<EconomicTrend, TrendSector> map = new EnumMap<>(EconomicTrend.class);
            for (TrendSector sector : sectors) {
                map.put(sector.trend(), sector);
            }
            return Collections.unmodifiableMap(map);
        }
    }
}
