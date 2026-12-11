package kolo.engine.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import kolo.engine.content.event.CountryTemplateDef;
import kolo.engine.content.event.CountryTemplateId;
import kolo.engine.content.event.EffectDef;
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventOnce;
import kolo.engine.content.event.EventPool;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.EventText;
import kolo.engine.content.event.EventTrigger;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.content.event.TemplateNameDef;
import kolo.engine.content.event.TemplatePersonalityDef;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ValidationException;
import kolo.engine.state.ControlType;
import org.junit.jupiter.api.Test;

/** Перевірки зовнішніх посилань подій і шаблонів держав у {@link ContentPack}. */
class ContentPackEventsTest {

    @Test
    void acceptsTagsProducedByEventsAndCountryTemplates() {
        EventDef producer = countryEvent("add_cult", Optional.empty(), List.of(new EffectDef.AddTag("machine_cult")));
        EventDef consumer = countryEvent(
                "check_cult",
                Optional.of(new EventCondition.All(List.of(
                        new EventCondition.HasTag("machine_cult"),
                        new EventCondition.HasTag("extraordinary"),
                        new EventCondition.IdeologyCheck(List.of(new IdeologyId("democracy")))))),
                List.of());
        CountryTemplateDef template = new CountryTemplateDef(
                new CountryTemplateId("legion"),
                new TemplateNameDef.Pattern("азмор", new StateFormId("republic")),
                new IdeologyId("infernal"),
                ControlType.NPC,
                new TemplatePersonalityDef(100, 0, 0),
                new TreeMap<>(),
                List.of("infernal"),
                Optional.empty(),
                List.of("extraordinary"));

        ContentPack pack = packWith(new EventContent(List.of(producer, consumer), List.of(), List.of(template)));

        assertThat(pack.events().events()).hasSize(2);
        assertThat(pack.events().countryTemplates()).containsKey(new CountryTemplateId("legion"));
    }

    @Test
    void rejectsUnknownIdeologyAspectTagOrStateForm() {
        EventDef badIdeology = countryEvent(
                "bad_ideo",
                Optional.of(new EventCondition.IdeologyCheck(List.of(new IdeologyId("nonexistent")))),
                List.of());
        assertThatThrownBy(() -> packWith(new EventContent(List.of(badIdeology), List.of(), List.of())))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.UNKNOWN_REFERENCE);

        EventDef badAspect = countryEvent(
                "bad_aspect",
                Optional.of(new EventCondition.ReligionAspectCheck(List.of(new AspectId("chaos")))),
                List.of());
        assertThatThrownBy(() -> packWith(new EventContent(List.of(badAspect), List.of(), List.of())))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.UNKNOWN_REFERENCE);

        EventDef badTag = countryEvent("bad_tag", Optional.of(new EventCondition.HasTag("orphan_tag")), List.of());
        assertThatThrownBy(() -> packWith(new EventContent(List.of(badTag), List.of(), List.of())))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.UNKNOWN_REFERENCE);

        CountryTemplateDef badForm = new CountryTemplateDef(
                new CountryTemplateId("bad_tpl"),
                new TemplateNameDef.Pattern("азмор", new StateFormId("missing_form")),
                new IdeologyId("infernal"),
                ControlType.NPC,
                new TemplatePersonalityDef(50, 50, 50),
                new TreeMap<>(),
                List.of(),
                Optional.empty(),
                List.of());
        assertThatThrownBy(() -> packWith(new EventContent(List.of(), List.of(), List.of(badForm))))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.UNKNOWN_REFERENCE);
    }

    private static EventDef countryEvent(String id, Optional<EventCondition> condition, List<EffectDef> effects) {
        return new EventDef(
                new EventId(id),
                EventScope.COUNTRY,
                new EventTrigger.Pool(EventPool.INTERNAL),
                condition,
                50,
                new TreeMap<>(),
                EventOnce.NONE,
                0,
                List.of(),
                EventVisibility.PUBLIC,
                1,
                false,
                new EventText("title", "Подія"),
                new EventText("text", "Опис події для {country.genitive}."),
                List.of(),
                Optional.empty(),
                effects,
                false);
    }

    private static ContentPack packWith(EventContent events) {
        List<IdeologyDef> ideologies = List.of(
                TestContent.ideology("democracy", "liberal_democracy"),
                TestContent.ideology("totalitarianism", "revanchism"));
        return new ContentPack(
                TestContent.HASH,
                ideologies,
                List.of(TestContent.doctrine("armored")),
                List.of(TestContent.resource("iron")),
                TestContent.branches(),
                TestContent.levels(),
                TestContent.nuclearStatuses(),
                TestContent.gdpLevels(),
                TestContent.hdiLevels(),
                TestContent.armySizes(),
                TestContent.trainingLevels(),
                TestContent.personKinds(),
                TestContent.traits(),
                TestContent.names(ideologies),
                TestContent.backstory(),
                TestContent.streaks(),
                TestReligions.content(),
                TestMaps.CONTENT,
                TestContent.balance(),
                TestPower.ECONOMY,
                TestPower.BUILDINGS,
                events);
    }
}
