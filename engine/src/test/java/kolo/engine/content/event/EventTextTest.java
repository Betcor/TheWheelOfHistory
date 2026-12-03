package kolo.engine.content.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ValidationException;
import kolo.engine.state.GrammaticalGender;
import kolo.engine.state.LocalizedName;
import kolo.engine.state.NounPhrase;
import org.junit.jupiter.api.Test;

class EventTextTest {

    private static final LocalizedName COUNTRY = new LocalizedName(
            new NounPhrase(
                    GrammaticalGender.FEMININE,
                    List.of(
                            "Республіка Велор",
                            "Республіки Велор",
                            "Республіці Велор",
                            "Республіку Велор",
                            "Республікою Велор",
                            "Республіці Велор",
                            "Республіко Велор")),
            new NounPhrase(
                    GrammaticalGender.MASCULINE,
                    List.of("Велор", "Велору", "Велору", "Велор", "Велором", "Велорі", "Велоре")));

    private static final NounPhrase RELIGION = new NounPhrase(
            GrammaticalGender.MASCULINE,
            List.of(
                    "Шлях Світла",
                    "Шляху Світла",
                    "Шляхові Світла",
                    "Шлях Світла",
                    "Шляхом Світла",
                    "Шляху Світла",
                    "Шляху Світла"));

    @Test
    void rendersCountryReligionPlainAndYear() {
        EventText text = new EventText(
                "text",
                "У {year} році уряд {country.genitive} ({country_full.nominative}) заборонив {religion.accusative} в епоху {old_era}.");

        text.validateVariables(
                "text", Map.of("country", VarType.COUNTRY, "religion", VarType.RELIGION, "old_era", VarType.TEXT));

        String rendered = text.render(
                Map.of(
                        "country", new EventText.Value.CountryName(COUNTRY),
                        "religion", new EventText.Value.Inflected(RELIGION),
                        "old_era", new EventText.Value.Plain("Холодного миру")),
                1984);

        assertThat(rendered)
                .isEqualTo("У 1984 році уряд Велору (Республіка Велор) заборонив Шлях Світла в епоху Холодного миру.");
    }

    @Test
    void rejectsInvalidSyntaxAndWhitespace() {
        assertThatThrownBy(() -> new EventText("text", "   "))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.BLANK_VALUE);
        assertThatThrownBy(() -> new EventText("text", " Текст"))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);
        assertThatThrownBy(() -> new EventText("text", "Незакрита {country"))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);
        assertThatThrownBy(() -> new EventText("text", "Зайва } дужка"))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);
        assertThatThrownBy(() -> new EventText("text", "Невідомий відмінок {country.ablative}"))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);
    }

    @Test
    void rejectsUnknownOrIncompatibleVariables() {
        EventText unknownVar = new EventText("text", "Подія у {attacker.genitive}.");
        assertThatThrownBy(() -> unknownVar.validateVariables("text", Map.of("country", VarType.COUNTRY)))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);

        EventText fullOnReligion = new EventText("text", "Подія у {religion_full}.");
        assertThatThrownBy(() -> fullOnReligion.validateVariables("text", Map.of("religion", VarType.RELIGION)))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);

        EventText caseOnPlain = new EventText("text", "Технологія {tech.genitive}.");
        assertThatThrownBy(() -> caseOnPlain.validateVariables("text", Map.of("tech", VarType.TEXT)))
                .isInstanceOf(ValidationException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.INVALID_TEMPLATE);
    }
}
