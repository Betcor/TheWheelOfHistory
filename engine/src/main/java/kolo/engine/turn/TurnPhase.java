package kolo.engine.turn;

import kolo.engine.state.WorldState;

/** Одна фаза конвеєра {@link TurnPipeline}: змінює чернетку стану й пише події, сигнали й кидки в контекст. */
@FunctionalInterface
public interface TurnPhase {

    void apply(WorldState draft, TurnContext ctx);
}
