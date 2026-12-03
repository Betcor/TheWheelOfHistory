package kolo.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import kolo.content.loader.ContentLoader;
import kolo.content.loader.ContentSource;
import kolo.engine.content.ContentPack;
import kolo.engine.content.event.EventChoiceId;
import kolo.engine.content.event.EventSignal;
import kolo.engine.generation.map.WorldSizeInput;
import kolo.engine.generation.world.StartWorld;
import kolo.engine.generation.world.WorldGenerator;
import kolo.engine.generation.world.WorldStates;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.GrammaticalCase;
import kolo.engine.state.NpcShare;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.PowerCorridor;
import kolo.engine.state.Religion;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.turn.EmittedSignal;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Інтеграція рушія подій із реальним YAML-завантажувачем і вбудованим контентом. */
class EventEngineBundledIntegrationTest {

    @Test
    void runsYamlEventChainWithBranchingChoiceQueueAndInflectedText(@TempDir Path dir) throws IOException {
        ContentPack pack = loadBundledWithEvents(dir, """
                events:
                  - id: holy_omen
                    scope: religion
                    trigger:
                      on: holy_center_destroyed
                    once: world
                    importance: 3
                    title: Знамення {religion.genitive}
                    text: У {year} році віряни {religion.genitive} побачили тривожний знак через дії {actor.genitive}.
                    effects:
                      - set_world_flag: omen_happened
                      - queue_event: { id: council_choice, delay: { from: 1, to: 1 }, scope: $actor }
                  - id: council_choice
                    scope: country
                    trigger: queued
                    once: true
                    importance: 3
                    title: Рада у {country.locative}
                    text: Уряд {country_full.genitive} скликав надзвичайну раду.
                    choices:
                      - id: reform
                        text: Провести реформу
                        ai_weight: 60
                        outcome: { wheel: council_wheel }
                        effects:
                          - set_flag: chose_reform
                      - id: suppress
                        text: Придушити чутки
                        ai_weight: 40
                        default: true
                        effects:
                          - set_flag: chose_suppress
                  - id: golden_decree
                    scope: country
                    trigger: queued
                    once: true
                    importance: 2
                    title: Указ {country.genitive}
                    text: Новий порядок закріплено в {country.locative}.
                    effects:
                      - add_tag: reformed_state
                      - add_modifier: { target: "stat:stability", value: 10, duration: 2 }
                wheels:
                  - id: council_wheel
                    advantage:
                      - { stat: hdi, per: 20, value: 5 }
                    sectors:
                      - id: triumph
                        tier: success
                        weight: 80
                        quality: 85
                        effects:
                          - trigger_event: { id: golden_decree }
                      - id: compromise
                        tier: partial
                        weight: 20
                        quality: 50
                        effects:
                          - change_counter: { compromises: 1 }
                """);

        StartWorld generated =
                WorldGenerator.generate(Rng.of(42L), pack, WorldSizeInput.of(1, NpcShare.FEW), PowerCorridor.CLASSIC);
        WorldState state = WorldStates.of(42L, pack, generated);
        CountryId player = CountryId.of(0);
        Religion religion = state.religions().values().iterator().next();

        EmittedSignal destroyed = new EmittedSignal(
                EventSignal.HOLY_CENTER_DESTROYED,
                EventTarget.of(religion.id()),
                0,
                new TreeMap<>(Map.of(
                        "religion", EventVar.of(religion.id()),
                        "province", EventVar.of(religion.holyCenter()),
                        "actor", EventVar.of(player))));

        TurnResult t0 = TurnPipeline.resolve(state, pack, Map.of(), List.of(destroyed));
        assertThat(t0.newState().flags()).containsKey("omen_happened");
        assertThat(t0.events()).anySatisfy(e -> {
            assertThat(e.type()).isEqualTo(GameEvent.TYPE_EVENT_FIRED);
            assertThat(e.data().get("text"))
                    .contains("1970")
                    .contains(religion.name().form(GrammaticalCase.GENITIVE))
                    .contains(state.countries().get(player).name().shortName().form(GrammaticalCase.GENITIVE));
        });

        TurnResult t1 = TurnPipeline.resolve(t0.newState(), pack);
        assertThat(t1.newState().pendingChoices()).hasSize(1);
        PendingEventChoice pending =
                t1.newState().pendingChoices().values().iterator().next();

        TurnResult t2 = TurnPipeline.resolve(
                t1.newState(),
                pack,
                Map.of(player, List.of(new Order.EventChoice(pending.id(), new EventChoiceId("reform")))));
        WorldInvariants.check(t2.newState());

        Country after = t2.newState().countries().get(player);
        assertThat(after.flags()).containsKey("chose_reform");
        assertThat(t2.rolls()).hasSize(1);
        assertThat(t2.rolls().getFirst().id()).isNotNull();
        // Детермінізм: повторний прогін із тими самими даними дає ідентичний результат.
        TurnResult replay2 = TurnPipeline.resolve(
                t1.newState(),
                pack,
                Map.of(player, List.of(new Order.EventChoice(pending.id(), new EventChoiceId("reform")))));
        assertThat(replay2).isEqualTo(t2);
    }

    @Test
    void bundledInternalEventsFireRenderAndStayDeterministic() {
        ContentPack bundled = ContentLoader.loadBundled();
        assertThat(bundled.events().events()).isNotEmpty();

        StartWorld start = WorldGenerator.generate(
                Rng.of(7L), bundled, WorldSizeInput.of(1, NpcShare.NORMAL), PowerCorridor.CLASSIC);
        WorldState stateA = WorldStates.of(7L, bundled, start);
        WorldState stateB = WorldStates.of(7L, bundled, start);

        int fired = 0;
        int choicesResolved = 0;
        for (int turn = 0; turn < 25; turn++) {
            TurnResult resA = TurnPipeline.resolve(stateA, bundled);
            TurnResult resB = TurnPipeline.resolve(stateB, bundled);
            assertThat(resB).isEqualTo(resA);

            for (GameEvent event : resA.events()) {
                assertThat(event.type()).isNotEqualTo(GameEvent.TYPE_EFFECT_SKIPPED);
                if (GameEvent.TYPE_EVENT_FIRED.equals(event.type())) {
                    fired++;
                    assertThat(event.data().get("title")).isNotBlank().doesNotContain("{", "}");
                    assertThat(event.data().get("text")).isNotBlank().doesNotContain("{", "}");
                } else if (GameEvent.TYPE_EVENT_CHOICE_RESOLVED.equals(event.type())) {
                    choicesResolved++;
                }
            }
            stateA = resA.newState();
            stateB = resB.newState();
            WorldInvariants.check(stateA);
        }

        assertThat(fired).isGreaterThan(0);
        assertThat(choicesResolved).isGreaterThan(0);
    }

    private static ContentPack loadBundledWithEvents(Path dir, String eventYaml) throws IOException {
        ContentSource bundled = ContentSource.bundled();
        for (String name : ContentLoader.FILES) {
            Path target = dir.resolve(name);
            Files.createDirectories(target.getParent());
            Files.write(target, bundled.read(name).orElseThrow());
        }
        Path eventFile = dir.resolve("events/story/test_chain.yaml");
        Files.createDirectories(eventFile.getParent());
        Files.writeString(eventFile, eventYaml);
        return ContentLoader.load(ContentSource.directory(dir));
    }
}
