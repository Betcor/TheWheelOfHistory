package kolo.engine.state;

import java.util.Locale;

/**
 * Напрям розподілу бюджету держави (GD §7.1).
 *
 * <p>Порядок переліку — порядок ваг при розподілі доходу в {@link BudgetAllocation#distribute(long)}.
 */
public enum BudgetCategory {
    /** Армія (утримання й навчання). */
    ARMY,
    /** Оборонка (військові заводи, укріплення). */
    DEFENSE,
    /** Наука. */
    SCIENCE,
    /** Соціальна сфера (ІЛР і стабільність). */
    SOCIAL,
    /** Інфраструктура (ріст ВВП). */
    INFRASTRUCTURE,
    /** Розвідка. */
    INTEL,
    /** Резерв (іде в скарбницю). */
    RESERVE;

    /** Ключ у YAML і снапшотах ({@code snake_case}). */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
