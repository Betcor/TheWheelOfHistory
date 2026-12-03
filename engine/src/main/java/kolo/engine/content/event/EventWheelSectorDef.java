package kolo.engine.content.event;

import java.util.List;
import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.wheel.OutcomeTier;

/**
 * Сектор колеса наслідків події ({@code docs/EVENTS.md §5.2}).
 *
 * @param id ключ сектора в межах колеса ({@code snake_case})
 * @param tier рівень результату для дії переваги
 * @param weight відносна вага ({@code 1..10 000})
 * @param quality оцінка якості результату для хроніки й стріків ({@code 0..100})
 * @param effects ефекти, що настають при випаданні сектора
 */
public record EventWheelSectorDef(String id, OutcomeTier tier, int weight, int quality, List<EffectDef> effects) {

    public static final int MAX_WEIGHT = 10_000;

    public EventWheelSectorDef {
        Checks.snakeCase("wheel.sector.id", id);
        Objects.requireNonNull(tier, "tier");
        Checks.inRange("wheel.sector." + id + ".weight", weight, 1, MAX_WEIGHT);
        Checks.inRange("wheel.sector." + id + ".quality", quality, 0, 100);
        Objects.requireNonNull(effects, "effects");
        effects = List.copyOf(effects);
    }
}
