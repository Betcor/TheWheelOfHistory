package kolo.engine.state;

import java.util.Objects;
import java.util.Optional;
import kolo.engine.content.BuildingId;
import kolo.engine.error.Checks;

/**
 * Будівельний проєкт, що триває (GD §8, ADR 0058).
 *
 * @param seq номер зі спільного лічильника {@link WorldState#takeId()}; ключ у {@link WorldState#projects()}
 * @param country держава-замовник
 * @param province провінція будівництва
 * @param kind вид проєкту
 * @param building будівля; {@code null} тоді й лише тоді, коли {@code kind} — {@link ProjectKind#DEVELOP_CITY}
 * @param cost сплачена вартість (млн $ 1970); база для перевитрати
 * @param startedTurn хід початку
 * @param completesTurn хід, у якому крутиться колесо завершення
 * @param delayed чи проєкт уже затримувався
 */
public record ConstructionProject(
        long seq,
        CountryId country,
        ProvinceId province,
        ProjectKind kind,
        BuildingId building,
        long cost,
        int startedTurn,
        int completesTurn,
        boolean delayed) {

    public ConstructionProject {
        Checks.inRange("construction_project.seq", seq, 0, Long.MAX_VALUE);
        Objects.requireNonNull(country, "country");
        Objects.requireNonNull(province, "province");
        Objects.requireNonNull(kind, "kind");
        Checks.inRange("construction_project.cost", cost, 1, Long.MAX_VALUE);
        Checks.inRange("construction_project.started_turn", startedTurn, 0, Integer.MAX_VALUE);
        Checks.inRange("construction_project.completes_turn", completesTurn, startedTurn, Integer.MAX_VALUE);
    }

    /** Будівля проєкту {@link ProjectKind#BUILD}; порожньо для розвитку міста. */
    public Optional<BuildingId> buildingId() {
        return Optional.ofNullable(building);
    }

    /** Той самий проєкт, затриманий на {@code years} років. */
    public ConstructionProject delayedBy(int years) {
        return new ConstructionProject(
                seq, country, province, kind, building, cost, startedTurn, completesTurn + years, true);
    }
}
