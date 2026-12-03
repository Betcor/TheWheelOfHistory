package kolo.client.map;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.view.CountryCard;
import kolo.engine.view.CountryView;
import kolo.engine.view.MapView;
import kolo.engine.view.ReligionView;

/**
 * Позначки на карті (GD §22.2): столиці всіх держав і святі центри релігій — відкриті всім, родовища — лише свої
 * (GD §16.1; чужі з'являться разом із туманом війни). Без JavaFX — тестується без дисплея.
 *
 * <p>Кілька позначок однієї провінції стоять рядом по центру провінції: столиця, святий центр, родовище. Родовище —
 * одна позначка на провінцію, скільки б ресурсів там не було.
 */
public final class MapMarkers {

    /** Вид позначки в порядку, у якому позначки провінції стоять зліва направо. */
    public enum Kind {
        CAPITAL,
        HOLY_CENTER,
        DEPOSIT
    }

    /**
     * Позначка.
     *
     * @param kind вид
     * @param cell провінція
     * @param subject номер держави для столиці, номер релігії в {@link MapView#religions()} для святого центру,
     *     {@code -1} для родовища
     * @param x центр провінції в координатах {@link MapGeometry}
     * @param y центр провінції
     * @param slot місце позначки в рядку позначок провінції, від 0
     * @param slots скільки позначок у провінції
     */
    public record Marker(Kind kind, int cell, int subject, double x, double y, int slot, int slots) {}

    private MapMarkers() {}

    /** @param ownDeposits родовища держави гравця з її картки */
    public static List<Marker> of(MapView view, MapGeometry geometry, List<CountryCard.Deposit> ownDeposits) {
        Objects.requireNonNull(ownDeposits, "ownDeposits");
        record Pending(Kind kind, int cell, int subject) {}
        List<Pending> pending = new ArrayList<>();
        for (CountryView country : view.countries()) {
            pending.add(new Pending(Kind.CAPITAL, country.capital(), country.number()));
        }
        for (int n = 0; n < view.religions().size(); n++) {
            ReligionView religion = view.religions().get(n);
            pending.add(new Pending(Kind.HOLY_CENTER, religion.holyCenter(), n));
        }
        TreeSet<Integer> depositCells = new TreeSet<>();
        for (CountryCard.Deposit deposit : ownDeposits) {
            depositCells.add(deposit.province());
        }
        for (int cell : depositCells) {
            pending.add(new Pending(Kind.DEPOSIT, cell, -1));
        }
        pending.sort((a, b) -> a.cell() != b.cell()
                ? Integer.compare(a.cell(), b.cell())
                : a.kind() != b.kind() ? a.kind().compareTo(b.kind()) : Integer.compare(a.subject(), b.subject()));
        TreeMap<Integer, Integer> slots = new TreeMap<>();
        for (Pending marker : pending) {
            slots.merge(marker.cell(), 1, Integer::sum);
        }
        List<Marker> result = new ArrayList<>(pending.size());
        int slot = 0;
        for (int i = 0; i < pending.size(); i++) {
            Pending marker = pending.get(i);
            slot = i > 0 && pending.get(i - 1).cell() == marker.cell() ? slot + 1 : 0;
            result.add(new Marker(
                    marker.kind(),
                    marker.cell(),
                    marker.subject(),
                    geometry.siteX(marker.cell()),
                    geometry.siteY(marker.cell()),
                    slot,
                    slots.get(marker.cell())));
        }
        return List.copyOf(result);
    }
}
