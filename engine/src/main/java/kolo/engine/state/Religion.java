package kolo.engine.state;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.ArchetypeId;
import kolo.engine.content.AspectId;
import kolo.engine.content.DogmaId;
import kolo.engine.content.FaithFormId;
import kolo.engine.content.ReligionPolityId;

/**
 * Релігія світу (GD §25). Значення: коли релігія зміниться (захоплений святий центр, розкол), стан замінює запис
 * новим.
 *
 * @param aspects аспекти божества в порядку набуття
 * @param dogmas догмати в порядку набуття
 * @param figureSex стать постаті, чиїм ім'ям зветься віра
 * @param figure ім'я постаті з формами відмінків
 * @param name назва віри з формами відмінків
 * @param tags мітки релігії
 * @param holyCenter провінція святого центру
 */
public record Religion(
        ReligionId id,
        ArchetypeId archetype,
        List<AspectId> aspects,
        List<DogmaId> dogmas,
        ReligionPolityId polity,
        FaithFormId faithForm,
        Sex figureSex,
        NounPhrase figure,
        NounPhrase name,
        SortedSet<String> tags,
        ProvinceId holyCenter,
        SortedMap<String, Integer> flags,
        SortedMap<String, Long> counters) {

    public Religion {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(archetype, "archetype");
        aspects = List.copyOf(aspects);
        dogmas = List.copyOf(dogmas);
        Objects.requireNonNull(polity, "polity");
        Objects.requireNonNull(faithForm, "faithForm");
        Objects.requireNonNull(figureSex, "figureSex");
        Objects.requireNonNull(figure, "figure");
        Objects.requireNonNull(name, "name");
        tags = Collections.unmodifiableSortedSet(new TreeSet<>(tags));
        Objects.requireNonNull(holyCenter, "holyCenter");
        flags = Collections.unmodifiableSortedMap(new TreeMap<>(flags));
        counters = Collections.unmodifiableSortedMap(new TreeMap<>(counters));
    }

    public Religion(
            ReligionId id,
            ArchetypeId archetype,
            List<AspectId> aspects,
            List<DogmaId> dogmas,
            ReligionPolityId polity,
            FaithFormId faithForm,
            Sex figureSex,
            NounPhrase figure,
            NounPhrase name,
            SortedSet<String> tags,
            ProvinceId holyCenter) {
        this(
                id,
                archetype,
                aspects,
                dogmas,
                polity,
                faithForm,
                figureSex,
                figure,
                name,
                tags,
                holyCenter,
                Collections.emptySortedMap(),
                Collections.emptySortedMap());
    }

    public Religion withTags(SortedSet<String> newTags) {
        return new Religion(
                id,
                archetype,
                aspects,
                dogmas,
                polity,
                faithForm,
                figureSex,
                figure,
                name,
                newTags,
                holyCenter,
                flags,
                counters);
    }

    public Religion withFlags(Map<String, Integer> newFlags) {
        return new Religion(
                id,
                archetype,
                aspects,
                dogmas,
                polity,
                faithForm,
                figureSex,
                figure,
                name,
                tags,
                holyCenter,
                new TreeMap<>(newFlags),
                counters);
    }

    public Religion withCounters(Map<String, Long> newCounters) {
        return new Religion(
                id,
                archetype,
                aspects,
                dogmas,
                polity,
                faithForm,
                figureSex,
                figure,
                name,
                tags,
                holyCenter,
                flags,
                new TreeMap<>(newCounters));
    }
}
