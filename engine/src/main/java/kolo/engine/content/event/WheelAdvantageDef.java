package kolo.engine.content.event;

import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.Stat;

/**
 * Джерело переваги для колеса наслідків події ({@code docs/EVENTS.md §5.2}).
 */
public sealed interface WheelAdvantageDef permits WheelAdvantageDef.ByStat, WheelAdvantageDef.ByTag {

    /**
     * Додає {@code value} до переваги за кожні {@code per} одиниць показника {@code stat}.
     *
     * @param per крок показника ({@code ≥ 1})
     * @param value добавка за крок ({@code -100..100}, не 0)
     */
    record ByStat(Stat stat, int per, int value) implements WheelAdvantageDef {
        public ByStat {
            Objects.requireNonNull(stat, "stat");
            Checks.inRange("wheel.advantage.per", per, 1, Integer.MAX_VALUE);
            Checks.inRange("wheel.advantage.value", value, -100, 100);
            if (value == 0) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE, ErrorDetails.of("field", "wheel.advantage.value", "value", 0));
            }
        }
    }

    /**
     * Додає {@code value} до переваги, якщо область має мітку {@code tag}.
     *
     * @param value добавка ({@code -100..100}, не 0)
     */
    record ByTag(String tag, int value) implements WheelAdvantageDef {
        public ByTag {
            Checks.snakeCase("wheel.advantage.has_tag", tag);
            Checks.inRange("wheel.advantage.value", value, -100, 100);
            if (value == 0) {
                throw new ValidationException(
                        ErrorCode.VALUE_OUT_OF_RANGE, ErrorDetails.of("field", "wheel.advantage.value", "value", 0));
            }
        }
    }
}
