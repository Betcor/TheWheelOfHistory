package kolo.engine.content;

import java.util.List;
import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.wheel.Wheel;

/**
 * Числа балансу рушія подій (GD §12.1, §17.1, §26–27, ADR 0018).
 *
 * @param globalInterval ваги колеса інтервалу між глобальними подіями (роки за зростанням, сума ваг — {@value
 *     Wheel#TOTAL_BP} bp)
 * @param internalPerYear кількість внутрішніх подій на державу щороку ({@code 0..}{@value #MAX_POOL_PER_YEAR})
 * @param religionPerYear кількість релігійних подій на державу з вірою й на релігію щороку ({@code 0..}{@value
 *     #MAX_POOL_PER_YEAR})
 * @param maxChainDepth найбільша глибина миттєвих викликів {@code trigger_event} у межах року ({@code 1..}{@value
 *     #MAX_CHAIN_DEPTH})
 * @param extraordinaryMinTurn найраніший хід для надзвичайної події ({@code ≥ 0})
 * @param extraordinaryCooldownYears найменша пауза між надзвичайними подіями у світі, років ({@code ≥ 0})
 */
public record EventBalanceDef(
        List<GlobalIntervalDef> globalInterval,
        CountRange internalPerYear,
        CountRange religionPerYear,
        int maxChainDepth,
        int extraordinaryMinTurn,
        int extraordinaryCooldownYears) {

    public static final int MAX_POOL_PER_YEAR = 10;
    public static final int MAX_CHAIN_DEPTH = 10;

    public EventBalanceDef {
        Objects.requireNonNull(globalInterval, "globalInterval");
        Objects.requireNonNull(internalPerYear, "internalPerYear");
        Objects.requireNonNull(religionPerYear, "religionPerYear");
        if (globalInterval.isEmpty()) {
            throw new ValidationException(
                    ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", "events.global_interval"));
        }
        int prevYears = 0;
        long totalWeight = 0;
        for (int i = 0; i < globalInterval.size(); i++) {
            GlobalIntervalDef entry = Objects.requireNonNull(globalInterval.get(i), "events.global_interval");
            if (entry.years() <= prevYears) {
                throw new ValidationException(
                        ErrorCode.OUT_OF_ORDER,
                        ErrorDetails.of("field", "events.global_interval[" + i + "].years", "value", entry.years()));
            }
            prevYears = entry.years();
            totalWeight += entry.weightBp();
        }
        if (totalWeight != Wheel.TOTAL_BP) {
            throw new ValidationException(
                    ErrorCode.VALUE_OUT_OF_RANGE,
                    ErrorDetails.of(
                            "field",
                            "events.global_interval.weight_bp",
                            "value",
                            totalWeight,
                            "min",
                            Wheel.TOTAL_BP,
                            "max",
                            Wheel.TOTAL_BP));
        }
        globalInterval = List.copyOf(globalInterval);
        Checks.inRange("events.internal_per_year.max", internalPerYear.max(), 0, MAX_POOL_PER_YEAR);
        Checks.inRange("events.religion_per_year.max", religionPerYear.max(), 0, MAX_POOL_PER_YEAR);
        Checks.inRange("events.max_chain_depth", maxChainDepth, 1, MAX_CHAIN_DEPTH);
        Checks.inRange("events.extraordinary.min_turn", extraordinaryMinTurn, 0, Integer.MAX_VALUE);
        Checks.inRange("events.extraordinary.cooldown_years", extraordinaryCooldownYears, 0, Integer.MAX_VALUE);
    }

    /** Один сектор колеса інтервалу між глобальними подіями. */
    public record GlobalIntervalDef(int years, int weightBp) {
        public GlobalIntervalDef {
            Checks.inRange("events.global_interval.years", years, 1, 100);
            Checks.inRange("events.global_interval.weight_bp", weightBp, 1, Wheel.TOTAL_BP);
        }
    }
}
