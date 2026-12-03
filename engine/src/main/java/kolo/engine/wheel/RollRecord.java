package kolo.engine.wheel;

import java.util.List;
import java.util.Objects;
import kolo.engine.error.Checks;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.ValidationException;
import kolo.engine.state.RollId;
import kolo.engine.state.Season;

/**
 * Запис одного обертання колеса. Клієнт отримує його цілком: цього досить для анімації (колесо лише показує вже
 * відомий результат) і для підказки «чому такі шанси».
 *
 * @param id унікальний id запису в межах ходу ({@code rol_N}); {@code null} під час генерації світу
 * @param kind тип колеса
 * @param sectors фінальні сектори в порядку контенту; сума ваг — 10 000
 * @param advantage застосована перевага
 * @param modifiers пояснення переваги
 * @param resultSectorId id сектора, що випав
 * @param roll випадкове число {@code 0..9 999}, що визначило результат
 * @param turn хід (рік = 1970 + turn)
 * @param season сезонна фаза війни; {@code null}, якщо колесо крутилося поза війною
 */
public record RollRecord(
        RollId id,
        WheelKind kind,
        List<RolledSector> sectors,
        int advantage,
        List<AppliedModifier> modifiers,
        String resultSectorId,
        int roll,
        int turn,
        Season season) {

    public RollRecord {
        Objects.requireNonNull(kind, "kind");
        sectors = List.copyOf(sectors);
        modifiers = List.copyOf(modifiers);
        Checks.inRange("roll", roll, 0, Wheel.TOTAL_BP - 1);
        Checks.inRange("turn", turn, 0, Integer.MAX_VALUE);
        if (find(sectors, resultSectorId) == null) {
            throw new ValidationException(
                    ErrorCode.UNKNOWN_REFERENCE, ErrorDetails.of("field", "result_sector_id", "value", resultSectorId));
        }
    }

    /** Запис без id — для коліс генерації світу до створення {@link kolo.engine.state.WorldState}. */
    public RollRecord(
            WheelKind kind,
            List<RolledSector> sectors,
            int advantage,
            List<AppliedModifier> modifiers,
            String resultSectorId,
            int roll,
            int turn,
            Season season) {
        this(null, kind, sectors, advantage, modifiers, resultSectorId, roll, turn, season);
    }

    /** Повертає копію запису з присвоєним id ходу. */
    public RollRecord withId(RollId newId) {
        Objects.requireNonNull(newId, "newId");
        return new RollRecord(newId, kind, sectors, advantage, modifiers, resultSectorId, roll, turn, season);
    }

    /** Сектор, що випав. */
    public RolledSector result() {
        return find(sectors, resultSectorId);
    }

    private static RolledSector find(List<RolledSector> sectors, String id) {
        for (RolledSector sector : sectors) {
            if (sector.id().equals(id)) {
                return sector;
            }
        }
        return null;
    }
}
