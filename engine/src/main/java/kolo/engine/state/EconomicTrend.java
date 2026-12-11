package kolo.engine.state;

import java.util.Locale;

/**
 * Економічний тренд держави — результат 5-річного колеса економічного циклу (GD §7.2).
 *
 * <p>Порядок — від найгіршого до найкращого.
 */
public enum EconomicTrend {
    CRISIS,
    RECESSION,
    STAGNATION,
    STABILITY,
    GROWTH,
    BOOM;

    /** Ключ у YAML і снапшотах ({@code snake_case}). */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
