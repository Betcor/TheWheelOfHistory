package kolo.server.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import kolo.content.loader.ContentLoader;
import kolo.content.loader.ContentSource;
import kolo.engine.content.ContentPack;
import kolo.engine.content.event.EventChoiceId;
import kolo.engine.generation.map.WorldSizeInput;
import kolo.engine.generation.world.StartWorld;
import kolo.engine.generation.world.WorldGenerator;
import kolo.engine.generation.world.WorldStates;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.CountryId;
import kolo.engine.state.NpcShare;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.PowerCorridor;
import kolo.engine.state.WorldState;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Тест реплею етапу 4а: {@code snapshot(N) + orders(N) → hash(snapshot(N + 1))} на ланцюгу подій із YAML-файлів
 * із розвилкою, чергою, вибором гравця й колесом наслідків.
 */
class EventReplayIntegrationTest {

    @Test
    void yamlEventChainPassesSnapshotReplayTest(@TempDir Path dir) throws IOException {
        Path contentDir = dir.resolve("content");
        ContentPack pack = loadBundledWithChain(contentDir);

        StartWorld start =
                WorldGenerator.generate(Rng.of(2026L), pack, WorldSizeInput.of(1, NpcShare.FEW), PowerCorridor.CLASSIC);
        WorldState state0 = WorldStates.of(2026L, pack, start);
        MapSnapshot map = MapSnapshot.of(state0.map());
        CountryId player = CountryId.of(0);

        Path worldFile = dir.resolve("replay.koloworld");
        List<Map<CountryId, List<Order>>> orderHistory = new ArrayList<>();
        List<String> expectedHashes = new ArrayList<>();

        try (WorldStore store = WorldStore.create(worldFile, "Replay", map, StateSnapshot.of(state0, map), List.of())) {
            WorldState current = state0;
            expectedHashes.add(StateSnapshot.of(current, map).hash());

            for (int turn = 0; turn < 6; turn++) {
                Map<CountryId, List<Order>> orders = ordersFor(current, player);
                orderHistory.add(orders);
                TurnResult result = TurnPipeline.resolve(current, pack, orders);
                current = result.newState();
                StateSnapshot snap = StateSnapshot.of(current, map);
                expectedHashes.add(snap.hash());
                store.saveTurn(snap, List.of());
            }

            // Переконуємося, що сюжет із вибором, чергою й фінальною подією справді пройшов.
            assertThat(current.flags()).containsKeys("chain_started", "chain_finished");
            assertThat(current.countries().get(player).flags()).containsKey("branch_a_taken");
        }

        // Реплей: завантажуємо збережений snapshot(N) з SQLite, проганяємо orders(N) і звіряємо hash(snapshot(N + 1)).
        try (WorldStore reopened = WorldStore.open(worldFile)) {
            for (int turn = 0; turn < orderHistory.size(); turn++) {
                StateSnapshot loaded = reopened.loadState(turn).orElseThrow();
                assertThat(loaded.hash()).isEqualTo(expectedHashes.get(turn));

                TurnResult replayed = TurnPipeline.resolve(loaded.state(), pack, orderHistory.get(turn));
                StateSnapshot replayedNext = StateSnapshot.of(replayed.newState(), reopened.map());
                assertThat(replayedNext.hash()).isEqualTo(expectedHashes.get(turn + 1));
            }
        }
    }

    private static Map<CountryId, List<Order>> ordersFor(WorldState state, CountryId player) {
        TreeMap<CountryId, List<Order>> orders = new TreeMap<>();
        List<Order> playerOrders = new ArrayList<>();
        if (state.turn() == 0) {
            playerOrders.add(new Order.SetBudget(new BudgetAllocation(1500, 1000, 2000, 2000, 2000, 500, 1000), 2200));
            playerOrders.add(new Order.EconomicReform(1));
        } else if (state.turn() == 5) {
            playerOrders.add(new Order.EconomicReform(1));
        }
        for (PendingEventChoice pending : state.pendingChoices().values()) {
            if (pending.chooser().equals(Optional.of(player))) {
                playerOrders.add(new Order.EventChoice(pending.id(), new EventChoiceId("branch_a")));
            }
        }
        if (!playerOrders.isEmpty()) {
            orders.put(player, playerOrders);
        }
        return orders;
    }

    private static ContentPack loadBundledWithChain(Path dir) throws IOException {
        ContentSource bundled = ContentSource.bundled();
        for (String name : ContentLoader.FILES) {
            Path target = dir.resolve(name);
            Files.createDirectories(target.getParent());
            Files.write(target, bundled.read(name).orElseThrow());
        }
        Path eventFile = dir.resolve("events/story/replay_chain.yaml");
        Files.createDirectories(eventFile.getParent());
        Files.writeString(eventFile, """
                events:
                  - id: chain_start
                    scope: country
                    trigger:
                      watch: { chance_bp: 10000 }
                    conditions:
                      is_player: true
                    once: true
                    importance: 3
                    title: Початок ланцюга
                    text: У {country.locative} починається історія {year} року.
                    effects:
                      - set_world_flag: chain_started
                    choices:
                      - id: branch_a
                        text: Обрати гілку А
                        ai_weight: 70
                        outcome: { wheel: branch_wheel }
                        effects:
                          - set_flag: branch_a_taken
                      - id: branch_b
                        text: Обрати гілку Б
                        ai_weight: 30
                        default: true
                        effects:
                          - set_flag: branch_b_taken
                  - id: chain_finish
                    scope: country
                    trigger: queued
                    once: true
                    importance: 2
                    title: Фінал ланцюга
                    text: Події в {country.locative} завершилися.
                    effects:
                      - set_world_flag: chain_finished
                      - add_tag: chain_veteran
                wheels:
                  - id: branch_wheel
                    sectors:
                      - id: forward
                        tier: success
                        weight: 100
                        quality: 80
                        effects:
                          - queue_event: { id: chain_finish, delay: { from: 1, to: 2 } }
                """);
        return ContentLoader.load(ContentSource.directory(dir));
    }
}
