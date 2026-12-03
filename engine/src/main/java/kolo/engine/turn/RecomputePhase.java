package kolo.engine.turn;

import java.util.List;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.Modifiers;
import kolo.engine.state.Country;
import kolo.engine.state.FateTokens;
import kolo.engine.state.WorldState;

/**
 * Фаза {@code recompute} (GD §6.2): знімає прострочені модифікатори й обрізає жетони долі до {@value FateTokens#MAX}.
 */
public final class RecomputePhase implements TurnPhase {

    @Override
    public void apply(WorldState draft, TurnContext ctx) {
        int turn = ctx.turn();
        for (Country country : draft.countries().values()) {
            List<Modifier> remaining = Modifiers.withoutExpired(country.modifiers(), turn);
            if (remaining.size() != country.modifiers().size()) {
                country.modifiers().clear();
                country.modifiers().addAll(remaining);
            }
            if (country.fateTokens() > FateTokens.MAX) {
                country.setFateTokens(FateTokens.MAX);
            } else if (country.fateTokens() < 0) {
                country.setFateTokens(0);
            }
        }
    }
}
