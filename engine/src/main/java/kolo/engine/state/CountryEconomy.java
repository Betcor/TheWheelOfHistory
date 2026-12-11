package kolo.engine.state;

import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.util.Fixed;

/**
 * Економічний стан держави (GD §5.1, §7.1–7.2): базові показники (крім ІЛР, що зберігається окремо), скарбниця,
 * бюджет, податкова ставка й тренд економічного циклу.
 *
 * @param gdp загальний ВВП, млн умовних доларів 1970 року ({@code ≥ 0})
 * @param stability базова стабільність ({@code 0..100})
 * @param hdiProgress накопичені соті частки ІЛР ({@code -99..99}); ±100 переноситься у цілий ІЛР
 * @param influence базовий вплив ({@code 0..100})
 * @param legitimacy базова легітимність ({@code 0..100})
 * @param warWeariness базова втома від війни ({@code 0..100})
 * @param science базовий науковий потенціал, очок/рік ({@code ≥ 0})
 * @param treasury скарбниця, млн умовних доларів 1970 року ({@code ≥ 0})
 * @param budget розподіл бюджету в bp (сума 10 000)
 * @param taxRateBp податкова ставка в bp ({@code 0..10_000})
 * @param economicTrend поточний тренд 5-річного економічного циклу
 * @param economicTrendSinceTurn хід встановлення поточного тренду ({@code ≥ 0})
 */
public record CountryEconomy(
        long gdp,
        int stability,
        int hdiProgress,
        int influence,
        int legitimacy,
        int warWeariness,
        int science,
        long treasury,
        BudgetAllocation budget,
        int taxRateBp,
        EconomicTrend economicTrend,
        int economicTrendSinceTurn) {

    /** Структурно порожня економіка (нульові показники, 100% у резерв) — для мінімальних тестів і міграції. */
    public static final CountryEconomy EMPTY = new CountryEconomy(
            0L,
            0,
            0,
            0,
            0,
            0,
            0,
            0L,
            new BudgetAllocation(0, 0, 0, 0, 0, 0, Fixed.BP_SCALE),
            0,
            EconomicTrend.STABILITY,
            0);

    public static final int HDI_PROGRESS_MAX = 99;

    public CountryEconomy {
        Checks.inRange("economy.gdp", gdp, Stat.GDP.min(), Stat.GDP.max());
        Checks.inRange("economy.stability", stability, Stat.STABILITY.min(), Stat.STABILITY.max());
        Checks.inRange("economy.hdi_progress", hdiProgress, -HDI_PROGRESS_MAX, HDI_PROGRESS_MAX);
        Checks.inRange("economy.influence", influence, Stat.INFLUENCE.min(), Stat.INFLUENCE.max());
        Checks.inRange("economy.legitimacy", legitimacy, Stat.LEGITIMACY.min(), Stat.LEGITIMACY.max());
        Checks.inRange("economy.war_weariness", warWeariness, Stat.WAR_WEARINESS.min(), Stat.WAR_WEARINESS.max());
        Checks.inRange("economy.science", science, Stat.SCIENCE.min(), Stat.SCIENCE.max());
        Checks.inRange("economy.treasury", treasury, 0, Long.MAX_VALUE);
        Objects.requireNonNull(budget, "budget");
        Checks.inRange("economy.tax_rate_bp", taxRateBp, 0, Fixed.BP_SCALE);
        Objects.requireNonNull(economicTrend, "economicTrend");
        Checks.inRange("economy.economic_trend_since_turn", economicTrendSinceTurn, 0, Integer.MAX_VALUE);
    }
}
