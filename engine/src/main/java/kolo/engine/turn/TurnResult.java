package kolo.engine.turn;

import java.util.List;
import java.util.Objects;
import kolo.engine.state.WorldState;
import kolo.engine.wheel.RollRecord;

/**
 * Підсумок року: новий стан, структуровані події звіту й записи коліс із присвоєними {@link kolo.engine.state.RollId}.
 *
 * @param newState стан наприкінці року — нова копія, вхідний стан не змінюється
 * @param events події звіту року в порядку виникнення
 * @param rolls записи коліс року в порядку кидків
 */
public record TurnResult(WorldState newState, List<GameEvent> events, List<RollRecord> rolls) {

    public TurnResult {
        Objects.requireNonNull(newState, "newState");
        events = List.copyOf(Objects.requireNonNull(events, "events"));
        rolls = List.copyOf(Objects.requireNonNull(rolls, "rolls"));
    }
}
