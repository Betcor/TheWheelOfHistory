package kolo.engine.content.event;

import kolo.engine.error.Checks;
import kolo.engine.state.Training;

/**
 * Стартова армія держави з шаблону ({@code docs/EVENTS.md §8}).
 *
 * @param strength чисельність ({@code ≥ 1})
 * @param training рівень вишколу ({@link Training#MIN}..{@link Training#MAX})
 */
public record TemplateArmyDef(int strength, int training) {

    public TemplateArmyDef {
        Checks.inRange("template.army.strength", strength, 1, Integer.MAX_VALUE);
        Training.check("template.army.training", training);
    }
}
