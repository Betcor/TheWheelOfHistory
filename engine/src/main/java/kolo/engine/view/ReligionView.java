package kolo.engine.view;

import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.state.NounPhrase;

/**
 * Релігія світу на карті: святі центри відкриті всім (GD §16.1).
 *
 * @param name назва віри з формами відмінків
 * @param holyCenter комірка святого центру
 */
public record ReligionView(NounPhrase name, int holyCenter) {

    public ReligionView {
        Objects.requireNonNull(name, "name");
        Checks.inRange("holy_center", holyCenter, 0, Integer.MAX_VALUE);
    }
}
