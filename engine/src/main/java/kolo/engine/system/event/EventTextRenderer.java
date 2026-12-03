package kolo.engine.system.event;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import kolo.engine.content.event.EventText;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventVar;
import kolo.engine.state.GrammaticalGender;
import kolo.engine.state.LocalizedName;
import kolo.engine.state.NounPhrase;
import kolo.engine.state.Person;
import kolo.engine.state.PersonId;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.Religion;
import kolo.engine.state.ReligionId;
import kolo.engine.state.WorldState;

/**
 * Підстановка змінних події у {@link EventText} із відмінками за поточним станом світу ({@code docs/EVENTS.md §7}).
 */
public final class EventTextRenderer {

    private EventTextRenderer() {}

    /** Повертає готовий текст для звіту й хроніки. */
    public static String render(WorldState state, EventText text, Map<String, EventVar> vars, int year) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(vars, "vars");
        TreeMap<String, EventText.Value> values = new TreeMap<>();
        for (Map.Entry<String, EventVar> entry : vars.entrySet()) {
            values.put(entry.getKey(), toValue(state, entry.getValue()));
        }
        return text.render(values, year);
    }

    private static EventText.Value toValue(WorldState state, EventVar var) {
        return switch (var) {
            case EventVar.Country(CountryId id) -> {
                Country country = state.countries().get(id);
                if (country != null) {
                    yield new EventText.Value.CountryName(country.name());
                }
                NounPhrase fallback = invariable(id.value());
                yield new EventText.Value.CountryName(new LocalizedName(fallback, fallback));
            }
            case EventVar.Province(ProvinceId id) -> new EventText.Value.Inflected(invariable(id.value()));
            case EventVar.Religion(ReligionId id) -> {
                Religion religion = state.religions().get(id);
                yield new EventText.Value.Inflected(religion != null ? religion.name() : invariable(id.value()));
            }
            case EventVar.Person(PersonId id) -> {
                Person person = state.people().get(id);
                yield new EventText.Value.Inflected(
                        person != null ? person.name().fullName() : invariable(id.value()));
            }
            case EventVar.Text(String plain) -> new EventText.Value.Plain(plain);
        };
    }

    private static NounPhrase invariable(String label) {
        return new NounPhrase(GrammaticalGender.MASCULINE, List.of(label, label, label, label, label, label, label));
    }
}
