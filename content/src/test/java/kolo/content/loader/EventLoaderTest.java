package kolo.content.loader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import kolo.engine.content.ContentPack;
import kolo.engine.content.event.CountryTemplateDef;
import kolo.engine.content.event.CountryTemplateId;
import kolo.engine.content.event.EffectDef;
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventOnce;
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventSignal;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.EventWheelDef;
import kolo.engine.content.event.EventWheelId;
import kolo.engine.content.event.TemplateNameDef;
import kolo.engine.content.event.VarType;
import kolo.engine.content.event.WheelAdvantageDef;
import kolo.engine.error.ContentException;
import kolo.engine.error.ErrorCode;
import kolo.engine.state.ControlType;
import kolo.engine.state.Stat;
import kolo.engine.wheel.OutcomeTier;
import org.junit.jupiter.api.Test;

class EventLoaderTest {

    @Test
    void loadsEventsWheelsChainsAndCountryTemplates() {
        String internalYaml = """
                events:
                  - id: tech_debate
                    scope: country
                    trigger:
                      pool: internal
                    conditions:
                      all:
                        - ideology: [democracy, totalitarianism]
                        - sub_ideology: liberal_democracy
                        - development: { branch: energy_science, at_least: 1 }
                        - nuclear: [none, program]
                        - secular: false
                        - religion_aspect: [war, knowledge]
                        - religion_dogma: holy_war
                        - stat: { stability: { between: [20, 80] } }
                        - year: { at_least: 1975 }
                        - turn: { below: 100 }
                        - is_player: true
                        - not: { flag: debate_done }
                        - any_country:
                            has_tag: democratic
                        - count_countries:
                            where: { nuclear: arsenal }
                            at_least: 1
                        - any_neighbor:
                            lacks_tag: revanchism
                        - any_province:
                            has_any_tag: [democratic, revanchism]
                        - any_religion:
                            religion_aspect: knowledge
                    weight: 40
                    weight_tags: { democratic: 20 }
                    once: true
                    visibility: involved
                    importance: 2
                    title: Дебати у {country.locative}
                    text: >-
                      У {year} році уряд {country.genitive} обговорює новий курс.
                    choices:
                      - id: reform
                        text: Провести реформу
                        requires: { counter: { unrest: { below: 5 } } }
                        cost: { treasury: 500, fate_tokens: 1 }
                        ai_weight: 60
                        outcome: { wheel: reform_wheel }
                        effects:
                          - change_counter: { unrest: 1 }
                          - fate_tokens: -1
                      - id: delay
                        text: Відкласти
                        ai_weight: 40
                        default: true
                        effects:
                          - set_flag: debate_done
                          - add_tag: delayed_reform
                          - add_modifier: { target: "stat:stability", value: -5, duration: 3 }
                          - queue_event: { id: follow_up, delay: { from: 1, to: 3 } }
                  - id: follow_up
                    scope: country
                    trigger: queued
                    conditions:
                      - event_fired: { id: tech_debate, within_years: 10 }
                      - has_tag: delayed_reform
                    title: Відкладені наслідки
                    text: Рішення {country_full.genitive} далося взнаки.
                    effects:
                      - remove_tag: delayed_reform
                      - clear_flag: debate_done
                      - trigger_event: world_echo
                wheels:
                  - id: reform_wheel
                    advantage:
                      - { stat: stability, per: 10, value: 5 }
                      - { has_tag: democratic, value: 10 }
                    sectors:
                      - { id: breakthrough, tier: crit_success, weight: 10, quality: 95, effects: [ { fate_tokens: 1 } ] }
                      - { id: steady, tier: partial, weight: 80, quality: 50 }
                      - { id: crisis, tier: crit_fail, weight: 10, quality: 10 }
                """;

        String worldAndExtraordinaryYaml = """
                events:
                  - id: world_echo
                    scope: world
                    trigger: queued
                    once: world
                    title: Світовий відгомін
                    text: Подія у світі сколихнула дипломатію.
                    effects:
                      - set_world_flag: echo_heard
                      - change_world_counter: { echoes: 1 }
                      - global_modifier: { target: "stat:stability", value: -2, duration: 2 }
                      - every_country:
                          where: { is_npc: false }
                          effects:
                            - set_flag: saw_echo
                      - every_province:
                          effects:
                            - add_tag: echoed_land
                  - id: shrine_omen
                    scope: religion
                    extraordinary: true
                    trigger: { on: holy_center_destroyed }
                    conditions:
                      - not: { world_flag: shrine_opened }
                      - world_counter: { echoes: { at_least: 0 } }
                      - in: $religion.holy_center.owner
                        ideology: democracy
                      - in:
                          target: $actor
                          where: { religion: $religion }
                    title: Знамення над {religion.instrumental}
                    text: Над руїнами {province.genitive} бачили світло; винен {actor}.
                    effects:
                      - set_world_flag: shrine_opened
                      - clear_world_flag: echo_heard
                """;

        String patternTemplateYaml = """
                id: infernal_legion
                name: { root: азмор, form: republic }
                ideology: infernal
                control: npc
                personality: { aggression: 100, trade: 0, caution: 0 }
                stats: { stability: 100, legitimacy: 50 }
                tech_branches: [infernal]
                army: { strength: 200000, training: 5 }
                tags: [extraordinary, infernal]
                """;

        String fixedTemplateYaml = """
                id: martian_vanguard
                name:
                  short:
                    gender: masculine
                    nominative: Марсіани
                    genitive: Марсіан
                    dative: Марсіанам
                    accusative: Марсіан
                    instrumental: Марсіанами
                    locative: Марсіанах
                    vocative: Марсіани
                  full:
                    gender: masculine
                    nominative: Марсіанський авангард
                    genitive: Марсіанського авангарду
                    dative: Марсіанському авангарду
                    accusative: Марсіанський авангард
                    instrumental: Марсіанським авангардом
                    locative: Марсіанському авангарді
                    vocative: Марсіанський авангарде
                ideology: martian
                control: npc
                personality: { aggression: 80, trade: 10, caution: 20 }
                tags: [extraordinary]
                """;

        ContentPack pack = ContentLoader.load(Files.valid()
                .with("events/internal/tech.yaml", internalYaml)
                .with("events/extraordinary/shrine.yaml", worldAndExtraordinaryYaml)
                .with("templates/countries/infernal_legion.yaml", patternTemplateYaml)
                .with("templates/countries/martian_vanguard.yaml", fixedTemplateYaml)
                .source());

        assertThat(pack.events().events()).hasSize(4);
        assertThat(pack.events().wheels()).hasSize(1);
        assertThat(pack.events().countryTemplates()).hasSize(2);

        EventDef debate = pack.events().event(new EventId("tech_debate")).orElseThrow();
        assertThat(debate.scope()).isEqualTo(EventScope.COUNTRY);
        assertThat(debate.trigger()).isEqualTo(new EventTrigger.Pool(EventPool.INTERNAL));
        assertThat(debate.once()).isEqualTo(EventOnce.SCOPE);
        assertThat(debate.visibility()).isEqualTo(EventVisibility.INVOLVED);
        assertThat(debate.choices()).hasSize(2);
        assertThat(debate.choices().get(1).isDefault()).isTrue();

        EventDef omen = pack.events().event(new EventId("shrine_omen")).orElseThrow();
        assertThat(omen.trigger()).isEqualTo(new EventTrigger.Signal(EventSignal.HOLY_CENTER_DESTROYED));
        assertThat(omen.extraordinary()).isTrue();
        assertThat(pack.events().variablesOf(omen.id()))
                .containsEntry("religion", VarType.RELIGION)
                .containsEntry("province", VarType.PROVINCE)
                .containsEntry("actor", VarType.COUNTRY);

        EventWheelDef wheel =
                pack.events().wheel(new EventWheelId("reform_wheel")).orElseThrow();
        assertThat(wheel.advantage())
                .containsExactly(
                        new WheelAdvantageDef.ByStat(Stat.STABILITY, 10, 5),
                        new WheelAdvantageDef.ByTag("democratic", 10));
        assertThat(wheel.sectors())
                .extracting(s -> s.tier())
                .containsExactly(OutcomeTier.CRIT_SUCCESS, OutcomeTier.PARTIAL, OutcomeTier.CRIT_FAIL);

        CountryTemplateDef legion = pack.events()
                .countryTemplate(new CountryTemplateId("infernal_legion"))
                .orElseThrow();
        assertThat(legion.control()).isEqualTo(ControlType.NPC);
        assertThat(legion.name()).isInstanceOf(TemplateNameDef.Pattern.class);
        assertThat(legion.army()).isPresent();

        CountryTemplateDef martians = pack.events()
                .countryTemplate(new CountryTemplateId("martian_vanguard"))
                .orElseThrow();
        assertThat(martians.name()).isInstanceOfSatisfying(TemplateNameDef.Fixed.class, fixed -> {
            assertThat(fixed.name().shortName().nominative()).isEqualTo("Марсіани");
            assertThat(fixed.name().fullName().nominative()).isEqualTo("Марсіанський авангард");
        });

        // Перевірка, що всі ефекти й умови потрапили в модель.
        EventDef echo = pack.events().event(new EventId("world_echo")).orElseThrow();
        assertThat(echo.effects()).anyMatch(e -> e instanceof EffectDef.EveryCountry);
        assertThat(echo.effects()).anyMatch(e -> e instanceof EffectDef.EveryProvince);
        assertThat(omen.conditions().orElseThrow()).isInstanceOf(EventCondition.All.class);
    }

    @Test
    void rejectsUnknownFieldDuplicateKeyTypeCoercionAndUnknownEffect() {
        String unknownField = """
                events:
                  - id: bad_field
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    title: Заголовок
                    text: Текст.
                    typo_field: true
                """;
        assertMalformed("events/bad.yaml", unknownField);

        String duplicateKey = """
                events:
                  - id: dup_key
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    weight: 20
                    title: Заголовок
                    text: Текст.
                """;
        assertMalformed("events/dup.yaml", duplicateKey);

        String stringAsInt = """
                events:
                  - id: bad_type
                    scope: world
                    trigger: { pool: global }
                    weight: "10"
                    title: Заголовок
                    text: Текст.
                """;
        assertMalformed("events/type.yaml", stringAsInt);

        String unknownEffect = """
                events:
                  - id: future_effect
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    title: Заголовок
                    text: Текст.
                    effects:
                      - spawn_dragon: true
                """;
        assertMalformed("events/effect.yaml", unknownEffect);
    }

    @Test
    void reportsExactFileOnDuplicateIdAndCrossEventReferenceErrors() {
        String fileA = """
                events:
                  - id: shared_id
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    title: Перша
                    text: Текст.
                """;
        String fileB = """
                events:
                  - id: shared_id
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    title: Друга
                    text: Текст.
                """;
        assertThatThrownBy(() -> ContentLoader.load(Files.valid()
                        .with("events/a.yaml", fileA)
                        .with("events/b.yaml", fileB)
                        .source()))
                .isInstanceOf(ContentException.class)
                .satisfies(ex -> {
                    ContentException ce = (ContentException) ex;
                    assertThat(ce.code()).isEqualTo(ErrorCode.INVALID_CONTENT);
                    assertThat(ce.details().get("file")).isEqualTo("events/b.yaml");
                    assertThat(ce.details().get("cause")).isEqualTo("duplicate_id");
                });

        String missingTarget = """
                events:
                  - id: broken_chain
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    title: Ланцюг
                    text: Текст.
                    effects:
                      - queue_event: { id: nonexistent_event, delay: 1 }
                """;
        assertThatThrownBy(() -> ContentLoader.load(
                        Files.valid().with("events/chain.yaml", missingTarget).source()))
                .isInstanceOf(ContentException.class)
                .satisfies(ex -> {
                    ContentException ce = (ContentException) ex;
                    assertThat(ce.code()).isEqualTo(ErrorCode.INVALID_CONTENT);
                    assertThat(ce.details().get("file")).isEqualTo("events/chain.yaml");
                    assertThat(ce.details().get("cause")).isEqualTo("unknown_reference");
                });

        String badVarInText = """
                events:
                  - id: bad_text_var
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    title: Невідома змінна
                    text: У країні {country.genitive} сталася подія.
                """;
        assertThatThrownBy(() -> ContentLoader.load(
                        Files.valid().with("events/text.yaml", badVarInText).source()))
                .isInstanceOf(ContentException.class)
                .satisfies(ex -> {
                    ContentException ce = (ContentException) ex;
                    assertThat(ce.code()).isEqualTo(ErrorCode.INVALID_CONTENT);
                    assertThat(ce.details().get("file")).isEqualTo("events/text.yaml");
                    assertThat(ce.details().get("cause")).isEqualTo("invalid_template");
                });
    }

    @Test
    void contentHashChangesWhenEventOrTemplateChanges() {
        ContentPack base = ContentLoader.load(Files.valid().source());
        String eventYaml = """
                events:
                  - id: ping
                    scope: world
                    trigger: { pool: global }
                    weight: 10
                    title: Сигнал
                    text: Текст.
                """;
        ContentPack withEvent = ContentLoader.load(
                Files.valid().with("events/ping.yaml", eventYaml).source());

        assertThat(withEvent.hash()).isNotEqualTo(base.hash());
    }

    @Test
    void parsesChangeStatEffectAndRejectsZeroDelta() {
        String valid = """
                events:
                  - id: austerity_measure
                    scope: country
                    trigger: { pool: internal }
                    weight: 10
                    title: Затягування пасків
                    text: Уряд скорочує видатки.
                    effects:
                      - change_stat: { stability: -10 }
                """;
        ContentPack pack =
                ContentLoader.load(Files.valid().with("events/eco.yaml", valid).source());
        assertThat(pack.events().events()).hasSize(1);

        String zeroDelta = valid.replace("stability: -10", "stability: 0");
        assertThatThrownBy(() -> ContentLoader.load(
                        Files.valid().with("events/eco.yaml", zeroDelta).source()))
                .isInstanceOf(ContentException.class)
                .satisfies(ex -> {
                    ContentException ce = (ContentException) ex;
                    assertThat(ce.code()).isEqualTo(ErrorCode.INVALID_CONTENT);
                    assertThat(ce.details().get("file")).isEqualTo("events/eco.yaml");
                });
    }

    private static void assertMalformed(String file, String yaml) {
        assertThatThrownBy(
                        () -> ContentLoader.load(Files.valid().with(file, yaml).source()))
                .isInstanceOf(ContentException.class)
                .satisfies(ex -> {
                    ContentException ce = (ContentException) ex;
                    assertThat(ce.code()).isEqualTo(ErrorCode.CONTENT_MALFORMED);
                    assertThat(ce.details().get("file")).isEqualTo(file);
                });
    }
}
