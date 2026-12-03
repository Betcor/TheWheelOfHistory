package kolo.engine.content.event;

import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.Wheel;

/**
 * Колесо наслідків події ({@code docs/EVENTS.md §5.2}).
 *
 * @param id унікальний ключ колеса в контенті
 * @param advantage джерела переваги (підсумок обрізається до {@code -100..100} під час кидка)
 * @param sectors сектори колеса (хоча б один, унікальні id; критичних не більше за ліміт колеса)
 */
public record EventWheelDef(EventWheelId id, List<WheelAdvantageDef> advantage, List<EventWheelSectorDef> sectors) {

    public EventWheelDef {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(advantage, "advantage");
        Objects.requireNonNull(sectors, "sectors");
        advantage = List.copyOf(advantage);
        if (sectors.isEmpty()) {
            throw new ValidationException(
                    ErrorCode.EMPTY_COLLECTION, ErrorDetails.of("field", "wheel." + id + ".sectors"));
        }
        sectors = List.copyOf(sectors);
        TreeSet<String> seen = new TreeSet<>();
        int critical = 0;
        for (EventWheelSectorDef sector : sectors) {
            Objects.requireNonNull(sector, "sector");
            if (!seen.add(sector.id())) {
                throw new ValidationException(
                        ErrorCode.DUPLICATE_ID,
                        ErrorDetails.of("field", "wheel." + id + ".sectors", "value", sector.id()));
            }
            if (sector.tier() == OutcomeTier.CRIT_SUCCESS || sector.tier() == OutcomeTier.CRIT_FAIL) {
                critical++;
            }
        }
        int maxCritical = Wheel.TOTAL_BP / Wheel.MIN_CRITICAL_BP;
        if (critical > maxCritical) {
            throw new ValidationException(
                    ErrorCode.WHEEL_TOO_MANY_CRITICAL, ErrorDetails.of("count", critical, "max", maxCritical));
        }
    }
}
