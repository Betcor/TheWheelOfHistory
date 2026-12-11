package kolo.server.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import kolo.content.loader.ContentLoader;
import kolo.engine.content.BuildingId;
import kolo.engine.content.ContentPack;
import kolo.engine.generation.map.WorldSizeInput;
import kolo.engine.generation.world.StartWorld;
import kolo.engine.generation.world.WorldGenerator;
import kolo.engine.generation.world.WorldStates;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.MapTile;
import kolo.engine.state.NpcShare;
import kolo.engine.state.PowerCorridor;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Тест реплею будівництва й колонізації: {@code snapshot(N) + orders(N) → hash(snapshot(N + 1))} через SQLite, із
 * проєктом, що охоплює знімок.
 */
class ConstructionReplayIntegrationTest {

    private static final int TURNS = 8;

    @Test
    void constructionOrdersPassSnapshotReplayTest(@TempDir Path dir) {
        ContentPack pack = ContentLoader.loadBundled();

        StartWorld start =
                WorldGenerator.generate(Rng.of(2026L), pack, WorldSizeInput.of(1, NpcShare.FEW), PowerCorridor.CLASSIC);
        WorldState state0 = WorldStates.of(2026L, pack, start);
        CountryId player = CountryId.of(0);
        // Щоб накази гарантовано виконались: багата й стабільна держава.
        Country playerCountry = state0.countries().get(player);
        playerCountry.setTreasury(10_000_000L);
        playerCountry.setStability(90);
        MapSnapshot map = MapSnapshot.of(state0.map());

        Path worldFile = dir.resolve("construction.koloworld");
        List<Map<CountryId, List<Order>>> orderHistory = new ArrayList<>();
        List<String> expectedHashes = new ArrayList<>();
        boolean projectSpannedSnapshot = false;
        int started = 0;

        try (WorldStore store =
                WorldStore.create(worldFile, "Construction", map, StateSnapshot.of(state0, map), List.of())) {
            WorldState current = state0;
            expectedHashes.add(StateSnapshot.of(current, map).hash());

            for (int turn = 0; turn < TURNS; turn++) {
                Map<CountryId, List<Order>> orders = ordersFor(current, player);
                orderHistory.add(orders);
                TurnResult result = TurnPipeline.resolve(current, pack, orders);
                current = result.newState();
                for (GameEvent event : result.events()) {
                    if (GameEvent.TYPE_CONSTRUCTION_STARTED.equals(event.type())) {
                        started++;
                    }
                }
                projectSpannedSnapshot |= !current.projects().isEmpty();
                StateSnapshot snap = StateSnapshot.of(current, map);
                expectedHashes.add(snap.hash());
                store.saveTurn(snap, List.of());
            }

            // Сценарій справді запускав проєкти, і хоча б один охоплював знімок.
            assertThat(started).isGreaterThanOrEqualTo(2);
            assertThat(projectSpannedSnapshot).isTrue();
        }

        // Реплей: завантажуємо snapshot(N) з SQLite, проганяємо orders(N) і звіряємо hash(snapshot(N + 1)).
        boolean loadedWithProject = false;
        try (WorldStore reopened = WorldStore.open(worldFile)) {
            for (int turn = 0; turn < orderHistory.size(); turn++) {
                StateSnapshot loaded = reopened.loadState(turn).orElseThrow();
                assertThat(loaded.hash()).isEqualTo(expectedHashes.get(turn));
                loadedWithProject |= !loaded.state().projects().isEmpty();

                TurnResult replayed = TurnPipeline.resolve(loaded.state(), pack, orderHistory.get(turn));
                StateSnapshot replayedNext = StateSnapshot.of(replayed.newState(), reopened.map());
                assertThat(replayedNext.hash()).isEqualTo(expectedHashes.get(turn + 1));
            }
        }
        assertThat(loadedWithProject).isTrue();
    }

    private static Map<CountryId, List<Order>> ordersFor(WorldState state, CountryId player) {
        TreeMap<CountryId, List<Order>> orders = new TreeMap<>();
        List<Order> playerOrders = new ArrayList<>();
        Country country = state.countries().get(player);
        if (state.turn() == 0) {
            playerOrders.add(new Order.Build(country.capital(), new BuildingId("bank")));
            playerOrders.add(new Order.DevelopCity(country.capital()));
        } else if (state.turn() == 1) {
            findColonyTarget(state, player).ifPresent(target -> playerOrders.add(new Order.Colonize(target)));
        }
        if (!playerOrders.isEmpty()) {
            orders.put(player, playerOrders);
        }
        return orders;
    }

    /** Вільна провінція, суміжна по суходолу з провінцією гравця. */
    private static Optional<ProvinceId> findColonyTarget(WorldState state, CountryId player) {
        for (Province province : state.provinces().values()) {
            if (province.owner().isPresent()) {
                continue;
            }
            MapTile tile = state.map().tile(province.id());
            for (int neighbor : tile.neighbors()) {
                Province other = state.provinces().get(ProvinceId.of(neighbor));
                if (other != null && other.owner().equals(Optional.of(player))) {
                    return Optional.of(province.id());
                }
            }
        }
        return Optional.empty();
    }
}
