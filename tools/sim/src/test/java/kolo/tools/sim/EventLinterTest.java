package kolo.tools.sim;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import kolo.content.loader.ContentLoader;
import kolo.content.loader.ContentSource;
import kolo.engine.content.ContentPack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EventLinterTest {

    @Test
    void bundledEventsPassWithoutErrorsOrWarnings() {
        EventLinter.Report report = EventLinter.check(ContentLoader.loadBundled());

        assertThat(report.activeEvents()).isGreaterThanOrEqualTo(10);
        assertThat(report.issues()).isEmpty();
        assertThat(report.hasErrors()).isFalse();
    }

    @Test
    void detectsUnreachableQueuedEventsIncludingIsolatedCycles(@TempDir Path dir) throws IOException {
        ContentPack pack = loadWithEvents(dir, """
                events:
                  - id: orphan_event
                    scope: country
                    trigger: queued
                    title: Забута подія
                    text: Ніхто не ставить її в чергу.
                  - id: cycle_a
                    scope: country
                    trigger: queued
                    title: Цикл А
                    text: Ставить у чергу цикл Б.
                    effects:
                      - queue_event: { id: cycle_b, delay: 1 }
                  - id: cycle_b
                    scope: country
                    trigger: queued
                    title: Цикл Б
                    text: Ставить у чергу цикл А.
                    effects:
                      - queue_event: { id: cycle_a, delay: 1 }
                """);

        EventLinter.Report report = EventLinter.check(pack);

        assertThat(report.hasErrors()).isTrue();
        assertThat(report.errors())
                .extracting(EventLinter.Issue::code, EventLinter.Issue::location)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(EventLinter.Code.UNREACHABLE_EVENT, "event.orphan_event"),
                        org.assertj.core.groups.Tuple.tuple(EventLinter.Code.UNREACHABLE_EVENT, "event.cycle_a"),
                        org.assertj.core.groups.Tuple.tuple(EventLinter.Code.UNREACHABLE_EVENT, "event.cycle_b"));
    }

    @Test
    void detectsCallToDeprecatedEvent(@TempDir Path dir) throws IOException {
        ContentPack pack = loadWithEvents(dir, """
                events:
                  - id: active_caller
                    scope: country
                    trigger: { pool: internal }
                    weight: 20
                    title: Активна подія
                    text: Викликає застарілу подію.
                    effects:
                      - queue_event: { id: old_event, delay: 1 }
                  - id: old_event
                    scope: country
                    trigger: queued
                    deprecated: true
                    title: Застаріла подія
                    text: Більше не настає.
                """);

        EventLinter.Report report = EventLinter.check(pack);

        assertThat(report.errors())
                .extracting(EventLinter.Issue::code)
                .contains(EventLinter.Code.CALLS_DEPRECATED_EVENT);
    }

    @Test
    void detectsUnsatisfiableConditionsOnEventsAndChoices(@TempDir Path dir) throws IOException {
        ContentPack pack = loadWithEvents(dir, """
                events:
                  - id: tag_conflict
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    conditions:
                      all:
                        - has_tag: poor
                        - lacks_tag: poor
                    title: Суперечка міток
                    text: Мітка є і її немає.
                  - id: regime_conflict
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    conditions:
                      all:
                        - ideology: democracy
                        - sub_ideology: military_junta
                    title: Суперечка ідеології
                    text: Демократія не буває хунтою.
                  - id: secular_religion_conflict
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    conditions:
                      all:
                        - secular: true
                        - religion_aspect: war
                    title: Світська теократія
                    text: Світська держава без державної релігії.
                  - id: year_range_conflict
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    conditions:
                      all:
                        - year: { at_least: 2000 }
                        - turn: { below: 10 }
                    title: Неможливий рік
                    text: Рік 2000+ і хід до 10.
                  - id: bad_choice
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    conditions:
                      ideology: democracy
                    title: Недоступний варіант
                    text: Варіант суперечить умові події.
                    choices:
                      - id: impossible
                        text: Неможливий крок
                        requires:
                          ideology: monarchy
                        ai_weight: 50
                      - id: fallback
                        text: Залишити як є
                        ai_weight: 50
                        default: true
                """);

        EventLinter.Report report = EventLinter.check(pack);

        assertThat(report.errors())
                .extracting(EventLinter.Issue::code, EventLinter.Issue::location)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(
                                EventLinter.Code.UNSATISFIABLE_CONDITION, "event.tag_conflict.conditions"),
                        org.assertj.core.groups.Tuple.tuple(
                                EventLinter.Code.UNSATISFIABLE_CONDITION, "event.regime_conflict.conditions"),
                        org.assertj.core.groups.Tuple.tuple(
                                EventLinter.Code.UNSATISFIABLE_CONDITION, "event.secular_religion_conflict.conditions"),
                        org.assertj.core.groups.Tuple.tuple(
                                EventLinter.Code.UNSATISFIABLE_CONDITION, "event.year_range_conflict.conditions"),
                        org.assertj.core.groups.Tuple.tuple(
                                EventLinter.Code.UNSATISFIABLE_CONDITION,
                                "event.bad_choice.choices.impossible.requires"));
    }

    @Test
    void detectsUnmatchedFlagsAndCounters(@TempDir Path dir) throws IOException {
        ContentPack pack = loadWithEvents(dir, """
                events:
                  - id: flag_hygiene
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    conditions:
                      all:
                        - flag: ghost_flag
                        - world_flag: ghost_world_flag
                        - counter: { ghost_counter: { at_least: 1 } }
                        - world_counter: { ghost_world_counter: { at_least: 1 } }
                    title: Перевірка прапорців
                    text: Усі прапорці й лічильники без пари.
                    effects:
                      - set_flag: unused_flag
                      - set_world_flag: unused_world_flag
                      - change_counter: { unused_counter: 1 }
                      - change_world_counter: { unused_world_counter: 1 }
                """);

        EventLinter.Report report = EventLinter.check(pack);

        assertThat(report.errors())
                .extracting(EventLinter.Issue::code)
                .containsExactlyInAnyOrder(
                        EventLinter.Code.FLAG_NEVER_SET,
                        EventLinter.Code.FLAG_NEVER_READ,
                        EventLinter.Code.WORLD_FLAG_NEVER_SET,
                        EventLinter.Code.WORLD_FLAG_NEVER_READ,
                        EventLinter.Code.COUNTER_NEVER_MODIFIED,
                        EventLinter.Code.COUNTER_NEVER_READ,
                        EventLinter.Code.WORLD_COUNTER_NEVER_MODIFIED,
                        EventLinter.Code.WORLD_COUNTER_NEVER_READ);
    }

    @Test
    void reportsWarningsForUnusedWheelTriggerCycleMissingOmenAndLongTexts(@TempDir Path dir) throws IOException {
        ContentPack pack = loadWithEvents(dir, """
                events:
                  - id: sudden_catastrophe
                    scope: world
                    extraordinary: true
                    trigger:
                      watch: { chance_bp: 10 }
                    title: Надзвичайно довгий заголовок події що точно перевищує шістдесят символів
                    text: Подія без знамення в черзі.
                    choices:
                      - id: wait
                        text: Надзвичайно довгий текст варіанта вибору що точно перевищує шістдесят символів
                        ai_weight: 50
                        default: true
                      - id: trigger_loop
                        text: Запустити цикл
                        ai_weight: 50
                        effects:
                          - trigger_event: { id: loop_second }
                  - id: loop_second
                    scope: world
                    trigger: queued
                    title: Другий крок циклу
                    text: Повертає назад.
                    effects:
                      - trigger_event: { id: sudden_catastrophe }
                wheels:
                  - id: orphan_wheel
                    sectors:
                      - id: only
                        tier: partial
                        weight: 100
                        quality: 50
                """);

        EventLinter.Report report = EventLinter.check(pack);

        assertThat(report.hasErrors()).isFalse();
        assertThat(report.warnings())
                .extracting(EventLinter.Issue::code)
                .containsExactlyInAnyOrder(
                        EventLinter.Code.EXTRAORDINARY_WITHOUT_OMEN,
                        EventLinter.Code.TITLE_TOO_LONG,
                        EventLinter.Code.CHOICE_TEXT_TOO_LONG,
                        EventLinter.Code.TRIGGER_CYCLE,
                        EventLinter.Code.UNUSED_WHEEL);
    }

    private static ContentPack loadWithEvents(Path dir, String eventYaml) throws IOException {
        ContentSource bundled = ContentSource.bundled();
        for (String name : ContentLoader.FILES) {
            Path target = dir.resolve(name);
            Files.createDirectories(target.getParent());
            Files.write(target, bundled.read(name).orElseThrow());
        }
        Path eventFile = dir.resolve("events/test/sample.yaml");
        Files.createDirectories(eventFile.getParent());
        Files.writeString(eventFile, eventYaml);
        return ContentLoader.load(ContentSource.directory(dir));
    }
}
