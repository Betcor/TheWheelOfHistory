package kolo.tools.sim;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import kolo.content.loader.ContentLoader;
import kolo.content.loader.ContentSource;
import kolo.engine.content.ContentPack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EventsCommandIntegrationTest {

    @Test
    void checkPassesOnBundledContent() {
        Run run = run("events", "--check");

        assertThat(run.code()).isEqualTo(SimMain.OK);
        assertThat(run.out()).contains("Перевірка подій пройшла без помилок і попереджень.");
        assertThat(run.err()).isEmpty();
    }

    @Test
    void checkFailsOnBrokenReferenceAndOnUnreachableEvent(@TempDir Path brokenRefDir, @TempDir Path unreachableDir)
            throws IOException {
        writeBaseWithEvent(brokenRefDir, """
                events:
                  - id: broken_ref
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    title: Бите посилання
                    text: Веде в нікуди.
                    effects:
                      - queue_event: { id: missing_event, delay: 1 }
                """);
        Run brokenRef = run("events", "--check", "--content", brokenRefDir.toString());
        assertThat(brokenRef.code()).isEqualTo(SimMain.GAME_ERROR);
        assertThat(brokenRef.err()).contains("error.invalid_content", "cause=unknown_reference", "missing_event");

        writeBaseWithEvent(unreachableDir, """
                events:
                  - id: dead_queued
                    scope: country
                    trigger: queued
                    title: Недосяжна подія
                    text: Ніхто її не викликає.
                """);
        Run unreachable = run("events", "--check", "--content", unreachableDir.toString());
        assertThat(unreachable.code()).isEqualTo(SimMain.GAME_ERROR);
        assertThat(unreachable.err()).contains("ПОМИЛКА", "event.dead_queued");
    }

    @Test
    void simulationIsDeterministicAndFiresBundledInternalEvents() {
        ContentPack pack = ContentLoader.loadBundled();
        EventsOptions options = EventsOptions.parse(
                List.of("--simulate", "25", "--runs", "3", "--seed", "10", "--players", "1", "--npc", "few"));

        EventSimulator.Result first = EventSimulator.simulate(pack, options);
        EventSimulator.Result second = EventSimulator.simulate(pack, options);

        assertThat(second).isEqualTo(first);
        assertThat(second.render()).isEqualTo(first.render());
        assertThat(first.totalFired()).isGreaterThan(0);
        assertThat(first.totalChoicesResolved()).isGreaterThan(0);
        assertThat(first.totalEffectsSkipped()).isZero();
    }

    private static void writeBaseWithEvent(Path dir, String eventYaml) throws IOException {
        ContentSource bundled = ContentSource.bundled();
        for (String name : ContentLoader.FILES) {
            Path target = dir.resolve(name);
            Files.createDirectories(target.getParent());
            Files.write(target, bundled.read(name).orElseThrow());
        }
        Path eventFile = dir.resolve("events/test/case.yaml");
        Files.createDirectories(eventFile.getParent());
        Files.writeString(eventFile, eventYaml);
    }

    private static Run run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = SimMain.run(
                args,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Run(int code, String out, String err) {}
}
