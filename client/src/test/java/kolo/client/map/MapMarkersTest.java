package kolo.client.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kolo.client.map.MapMarkers.Kind;
import kolo.client.map.MapMarkers.Marker;
import kolo.engine.content.ResourceId;
import kolo.engine.view.CountryCard;
import org.junit.jupiter.api.Test;

class MapMarkersTest {

    // Координати геометрії: рядок 0 карти — внизу, тобто y = 15; рядок 1 — y = 5.
    private static final MapGeometry GEOMETRY = MapGeometry.of(TestMaps.MAP);

    @Test
    void capitalsAndHolyCentersOfAllWithoutDeposits() {
        assertThat(MapMarkers.of(TestMaps.MAP, GEOMETRY, List.of()))
                .containsExactly(
                        new Marker(Kind.HOLY_CENTER, 0, 0, 5, 15, 0, 1),
                        new Marker(Kind.CAPITAL, 1, 1, 15, 15, 0, 1),
                        new Marker(Kind.CAPITAL, 3, 0, 5, 5, 0, 1),
                        new Marker(Kind.HOLY_CENTER, 4, 1, 15, 5, 0, 1));
    }

    @Test
    void depositsShareRowWithOtherMarkersOncePerProvince() {
        List<CountryCard.Deposit> deposits = List.of(
                new CountryCard.Deposit(3, new ResourceId("oil")),
                new CountryCard.Deposit(0, new ResourceId("iron")),
                new CountryCard.Deposit(0, new ResourceId("coal")));

        assertThat(MapMarkers.of(TestMaps.MAP, GEOMETRY, deposits))
                .containsExactly(
                        new Marker(Kind.HOLY_CENTER, 0, 0, 5, 15, 0, 2),
                        new Marker(Kind.DEPOSIT, 0, -1, 5, 15, 1, 2),
                        new Marker(Kind.CAPITAL, 1, 1, 15, 15, 0, 1),
                        new Marker(Kind.CAPITAL, 3, 0, 5, 5, 0, 2),
                        new Marker(Kind.DEPOSIT, 3, -1, 5, 5, 1, 2),
                        new Marker(Kind.HOLY_CENTER, 4, 1, 15, 5, 0, 1));
    }
}
