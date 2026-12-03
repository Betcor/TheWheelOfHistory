package kolo.engine.content.event;

import kolo.engine.error.Checks;
import kolo.engine.state.FateTokens;

/**
 * Ціна варіанта вибору в події ({@code docs/EVENTS.md §5.1}).
 *
 * @param treasury гроші зі скарбниці ({@code ≥ 0})
 * @param fateTokens жетони долі ({@code 0..}{@value FateTokens#MAX})
 */
public record ChoiceCost(long treasury, int fateTokens) {

    public static final ChoiceCost NONE = new ChoiceCost(0, 0);

    public ChoiceCost {
        Checks.inRange("choice.cost.treasury", treasury, 0, Long.MAX_VALUE);
        Checks.inRange("choice.cost.fate_tokens", fateTokens, 0, FateTokens.MAX);
    }

    public boolean isZero() {
        return treasury == 0 && fateTokens == 0;
    }
}
