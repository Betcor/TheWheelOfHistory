package kolo.engine.system.event;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.AspectId;
import kolo.engine.content.DogmaId;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.content.event.EventCondition;
import kolo.engine.content.event.EventContent;
import kolo.engine.content.event.EventDef;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.LongRange;
import kolo.engine.content.event.VarRef;
import kolo.engine.modifier.Modifiers;
import kolo.engine.state.ControlType;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.CountryStats;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.FiredEventRecord;
import kolo.engine.state.MapTile;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.Person;
import kolo.engine.state.PersonId;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.Religion;
import kolo.engine.state.ReligionId;
import kolo.engine.state.Stat;
import kolo.engine.state.TechBranch;
import kolo.engine.state.WorldState;

/**
 * Детермінований обчислювач умов подій ({@link EventCondition}), посилань {@link VarRef} і властивостей областей
 * стану світу (ADR 0018, {@code docs/EVENTS.md §4}).
 */
public final class EventEvaluator {

    private final EventContent events;

    public EventEvaluator(EventContent events) {
        this.events = Objects.requireNonNull(events, "events");
    }

    /** Чи виконується дерево умов {@code condition} для області {@code target} на ході {@code turn}. */
    public boolean matches(
            WorldState state, EventCondition condition, EventTarget target, Map<String, EventVar> vars, int turn) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(vars, "vars");
        if (!exists(state, target)) {
            return false;
        }
        return switch (condition) {
            case EventCondition.All(List<EventCondition> list) -> {
                for (EventCondition inner : list) {
                    if (!matches(state, inner, target, vars, turn)) {
                        yield false;
                    }
                }
                yield true;
            }
            case EventCondition.Any(List<EventCondition> list) -> {
                for (EventCondition inner : list) {
                    if (matches(state, inner, target, vars, turn)) {
                        yield true;
                    }
                }
                yield false;
            }
            case EventCondition.Not(EventCondition inner) -> !matches(state, inner, target, vars, turn);
            case EventCondition.HasTag(String tag) -> tagsOf(state, target).contains(tag);
            case EventCondition.HasAnyTag(List<String> tags) -> {
                SortedSet<String> present = tagsOf(state, target);
                for (String tag : tags) {
                    if (present.contains(tag)) {
                        yield true;
                    }
                }
                yield false;
            }
            case EventCondition.LacksTag(String tag) -> !tagsOf(state, target).contains(tag);
            case EventCondition.StatCheck(Stat stat, LongRange range) ->
                countryOf(state, target)
                        .map(country -> range.matches(effectiveStat(country, stat, turn)))
                        .orElse(false);
            case EventCondition.IdeologyCheck(List<IdeologyId> ideologies) ->
                countryOf(state, target)
                        .map(country -> ideologies.contains(country.ideology()))
                        .orElse(false);
            case EventCondition.SubIdeologyCheck(List<SubIdeologyId> subIdeologies) ->
                countryOf(state, target)
                        .map(country -> subIdeologies.contains(country.subIdeology()))
                        .orElse(false);
            case EventCondition.DevelopmentCheck(TechBranch branch, LongRange range) ->
                countryOf(state, target)
                        .map(country -> {
                            Integer level = country.startDevelopment().get(branch);
                            return level != null && range.matches(level);
                        })
                        .orElse(false);
            case EventCondition.NuclearCheck(List<NuclearStatus> statuses) ->
                countryOf(state, target)
                        .map(country -> statuses.contains(country.nuclear()))
                        .orElse(false);
            case EventCondition.SecularCheck(boolean secular) ->
                countryOf(state, target)
                        .map(country -> country.religion().isEmpty() == secular)
                        .orElse(false);
            case EventCondition.ReligionRefCheck(VarRef ref) -> {
                Optional<Country> country = countryOf(state, target);
                if (country.isEmpty()) {
                    yield false;
                }
                Optional<EventVar> resolved = resolveRef(state, ref, vars);
                if (resolved.isPresent() && resolved.get() instanceof EventVar.Religion(ReligionId expected)) {
                    yield country.get().religion().equals(Optional.of(expected));
                }
                yield false;
            }
            case EventCondition.ReligionAspectCheck(List<AspectId> aspects) ->
                religionOf(state, target)
                        .map(religion -> {
                            for (AspectId aspect : aspects) {
                                if (religion.aspects().contains(aspect)) {
                                    return true;
                                }
                            }
                            return false;
                        })
                        .orElse(false);
            case EventCondition.ReligionDogmaCheck(List<DogmaId> dogmas) ->
                religionOf(state, target)
                        .map(religion -> {
                            for (DogmaId dogma : dogmas) {
                                if (religion.dogmas().contains(dogma)) {
                                    return true;
                                }
                            }
                            return false;
                        })
                        .orElse(false);
            case EventCondition.YearCheck(LongRange range) -> range.matches(WorldState.year(turn));
            case EventCondition.TurnCheck(LongRange range) -> range.matches(turn);
            case EventCondition.FlagCheck(String flag) -> flagsOf(state, target).containsKey(flag);
            case EventCondition.WorldFlagCheck(String flag) -> state.flags().containsKey(flag);
            case EventCondition.CounterCheck(String counter, LongRange range) ->
                range.matches(countersOf(state, target).getOrDefault(counter, 0L));
            case EventCondition.WorldCounterCheck(String counter, LongRange range) ->
                range.matches(state.counters().getOrDefault(counter, 0L));
            case EventCondition.EventFiredCheck(EventId eventId, OptionalInt withinYears) ->
                matchesEventFired(state, eventId, withinYears, target, turn);
            case EventCondition.ControlCheck(boolean player) ->
                countryOf(state, target)
                        .map(country ->
                                player ? country.control() != ControlType.NPC : country.control() == ControlType.NPC)
                        .orElse(false);
            case EventCondition.AnyCountry(EventCondition inner) -> {
                for (CountryId id : state.countries().keySet()) {
                    if (matches(state, inner, EventTarget.of(id), withVar(vars, "country", EventVar.of(id)), turn)) {
                        yield true;
                    }
                }
                yield false;
            }
            case EventCondition.AllCountries(EventCondition inner) -> {
                for (CountryId id : state.countries().keySet()) {
                    if (!matches(state, inner, EventTarget.of(id), withVar(vars, "country", EventVar.of(id)), turn)) {
                        yield false;
                    }
                }
                yield true;
            }
            case EventCondition.CountCountries(EventCondition where, LongRange count) -> {
                long matched = 0;
                for (CountryId id : state.countries().keySet()) {
                    if (matches(state, where, EventTarget.of(id), withVar(vars, "country", EventVar.of(id)), turn)) {
                        matched++;
                    }
                }
                yield count.matches(matched);
            }
            case EventCondition.AnyNeighbor(EventCondition inner) -> {
                if (!(target instanceof EventTarget.Country(CountryId countryId))) {
                    yield false;
                }
                for (CountryId neighbor : neighborsOf(state, countryId)) {
                    if (matches(
                            state,
                            inner,
                            EventTarget.of(neighbor),
                            withVar(vars, "country", EventVar.of(neighbor)),
                            turn)) {
                        yield true;
                    }
                }
                yield false;
            }
            case EventCondition.AnyProvince(EventCondition inner) ->
                matchesAnyProvince(state, inner, target, vars, turn);
            case EventCondition.AnyReligion(EventCondition inner) -> {
                for (ReligionId id : state.religions().keySet()) {
                    if (matches(state, inner, EventTarget.of(id), withVar(vars, "religion", EventVar.of(id)), turn)) {
                        yield true;
                    }
                }
                yield false;
            }
            case EventCondition.InScope(VarRef ref, EventCondition inner) -> {
                Optional<EventTarget> resolved = resolveRef(state, ref, vars).flatMap(EventVar::toTarget);
                yield resolved.isPresent() && matches(state, inner, resolved.get(), vars, turn);
            }
        };
    }

    /** Розв'язує посилання {@code $var.prop1.prop2} у поточному стані; порожньо, якщо сутність чи властивість відсутня. */
    public Optional<EventVar> resolveRef(WorldState state, VarRef ref, Map<String, EventVar> vars) {
        EventVar current = vars.get(ref.root());
        if (current == null || !varExists(state, current)) {
            return Optional.empty();
        }
        for (String property : ref.path()) {
            current = stepProperty(state, current, property).orElse(null);
            if (current == null || !varExists(state, current)) {
                return Optional.empty();
            }
        }
        return Optional.of(current);
    }

    /** Ефективне значення показника держави на ході {@code turn} із урахуванням активних модифікаторів. */
    public long effectiveStat(Country country, Stat stat, int turn) {
        // Базові показники економіки з'являться разом з економікою; поки базу мають ВВП на душу й ІЛР,
        // решта починаються з 0 і приймають модифікатори подій.
        CountryStats base = new CountryStats(country.gdpPerCapita(), 0, country.hdi(), 0, 0, 0, 0);
        return Modifiers.breakdown(base, country.modifiers(), stat, turn).effective();
    }

    /** Чи існує сутність області в поточному стані світу. */
    public boolean exists(WorldState state, EventTarget target) {
        return switch (target) {
            case EventTarget.World ignored -> true;
            case EventTarget.Country(CountryId id) -> state.countries().containsKey(id);
            case EventTarget.Province(ProvinceId id) -> state.provinces().containsKey(id);
            case EventTarget.Religion(ReligionId id) -> state.religions().containsKey(id);
        };
    }

    /** Мітки області; порожня множина, якщо сутність відсутня. */
    public SortedSet<String> tagsOf(WorldState state, EventTarget target) {
        return switch (target) {
            case EventTarget.World ignored -> state.tags();
            case EventTarget.Country(CountryId id) -> {
                Country country = state.countries().get(id);
                yield country == null ? Collections.emptySortedSet() : country.tags();
            }
            case EventTarget.Province(ProvinceId id) -> {
                Province province = state.provinces().get(id);
                yield province == null ? Collections.emptySortedSet() : province.tags();
            }
            case EventTarget.Religion(ReligionId id) -> {
                Religion religion = state.religions().get(id);
                yield religion == null ? Collections.emptySortedSet() : religion.tags();
            }
        };
    }

    /** Прапорці області (не світу). */
    public SortedMap<String, Integer> flagsOf(WorldState state, EventTarget target) {
        return switch (target) {
            case EventTarget.World ignored -> state.flags();
            case EventTarget.Country(CountryId id) -> {
                Country country = state.countries().get(id);
                yield country == null ? Collections.emptySortedMap() : country.flags();
            }
            case EventTarget.Province(ProvinceId id) -> {
                Province province = state.provinces().get(id);
                yield province == null ? Collections.emptySortedMap() : province.flags();
            }
            case EventTarget.Religion(ReligionId id) -> {
                Religion religion = state.religions().get(id);
                yield religion == null ? Collections.emptySortedMap() : religion.flags();
            }
        };
    }

    /** Лічильники області (не світу). */
    public SortedMap<String, Long> countersOf(WorldState state, EventTarget target) {
        return switch (target) {
            case EventTarget.World ignored -> state.counters();
            case EventTarget.Country(CountryId id) -> {
                Country country = state.countries().get(id);
                yield country == null ? Collections.emptySortedMap() : country.counters();
            }
            case EventTarget.Province(ProvinceId id) -> {
                Province province = state.provinces().get(id);
                yield province == null ? Collections.emptySortedMap() : province.counters();
            }
            case EventTarget.Religion(ReligionId id) -> {
                Religion religion = state.religions().get(id);
                yield religion == null ? Collections.emptySortedMap() : religion.counters();
            }
        };
    }

    /** Держава, що обирає варіант у події цієї області (власник/контролер для провінції й святого центру). */
    public Optional<CountryId> chooserOf(WorldState state, EventTarget target) {
        return switch (target) {
            case EventTarget.World ignored -> Optional.empty();
            case EventTarget.Country(CountryId id) ->
                state.countries().containsKey(id) ? Optional.of(id) : Optional.empty();
            case EventTarget.Province(ProvinceId id) -> provinceHolder(state, id);
            case EventTarget.Religion(ReligionId id) -> {
                Religion religion = state.religions().get(id);
                yield religion == null ? Optional.empty() : provinceHolder(state, religion.holyCenter());
            }
        };
    }

    /** Держави-учасниці події для звіту (у порядку зростання {@link CountryId}). */
    public List<CountryId> actorsOf(WorldState state, EventTarget target, Map<String, EventVar> vars) {
        TreeSet<CountryId> actors = new TreeSet<>();
        chooserOf(state, target).ifPresent(actors::add);
        for (EventVar value : vars.values()) {
            if (value instanceof EventVar.Country(CountryId id)
                    && state.countries().containsKey(id)) {
                actors.add(id);
            }
        }
        return List.copyOf(actors);
    }

    private Optional<CountryId> provinceHolder(WorldState state, ProvinceId provinceId) {
        Province province = state.provinces().get(provinceId);
        if (province == null) {
            return Optional.empty();
        }
        return province.controller()
                .or(province::owner)
                .filter(id -> state.countries().containsKey(id));
    }

    private boolean matchesEventFired(
            WorldState state, EventId eventId, OptionalInt withinYears, EventTarget target, int turn) {
        OptionalInt lastTurn = lastFiredTurnForCheck(state, eventId, target);
        if (lastTurn.isEmpty()) {
            return false;
        }
        if (withinYears.isEmpty()) {
            return true;
        }
        int elapsed = turn - lastTurn.getAsInt();
        return elapsed >= 0 && elapsed <= withinYears.getAsInt();
    }

    private OptionalInt lastFiredTurnForCheck(WorldState state, EventId eventId, EventTarget target) {
        Optional<EventDef> def = events.event(eventId);
        if (def.isPresent()) {
            EventScope eventScope = def.get().scope();
            if (eventScope == EventScope.WORLD) {
                return state.firedRecord(eventId, EventTarget.WORLD)
                        .map(r -> OptionalInt.of(r.lastTurn()))
                        .orElse(OptionalInt.empty());
            }
            if (eventScope == target.scope()) {
                return state.firedRecord(eventId, target)
                        .map(r -> OptionalInt.of(r.lastTurn()))
                        .orElse(OptionalInt.empty());
            }
            return state.lastFiredTurn(eventId);
        }
        Optional<FiredEventRecord> direct = state.firedRecord(eventId, target);
        if (direct.isPresent()) {
            return OptionalInt.of(direct.get().lastTurn());
        }
        return state.firedRecord(eventId, EventTarget.WORLD)
                .map(r -> OptionalInt.of(r.lastTurn()))
                .orElseGet(() -> state.lastFiredTurn(eventId));
    }

    private boolean matchesAnyProvince(
            WorldState state, EventCondition inner, EventTarget target, Map<String, EventVar> vars, int turn) {
        if (target instanceof EventTarget.World) {
            for (ProvinceId id : state.provinces().keySet()) {
                if (matches(state, inner, EventTarget.of(id), withVar(vars, "province", EventVar.of(id)), turn)) {
                    return true;
                }
            }
            return false;
        }
        if (target instanceof EventTarget.Country(CountryId countryId)) {
            for (Province province : state.provinces().values()) {
                if (province.owner().equals(Optional.of(countryId))
                        && matches(
                                state,
                                inner,
                                EventTarget.of(province.id()),
                                withVar(vars, "province", EventVar.of(province.id())),
                                turn)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static TreeSet<CountryId> neighborsOf(WorldState state, CountryId countryId) {
        TreeSet<CountryId> neighbors = new TreeSet<>();
        for (Province province : state.provinces().values()) {
            if (!province.owner().equals(Optional.of(countryId))) {
                continue;
            }
            MapTile tile = state.map().tile((int) province.id().number());
            for (int neighborCell : tile.neighbors()) {
                Province neighborProvince = state.provinces().get(ProvinceId.of(neighborCell));
                if (neighborProvince == null) {
                    continue;
                }
                neighborProvince.owner().ifPresent(other -> {
                    if (!other.equals(countryId)) {
                        neighbors.add(other);
                    }
                });
            }
        }
        return neighbors;
    }

    private static Optional<Country> countryOf(WorldState state, EventTarget target) {
        if (target instanceof EventTarget.Country(CountryId id)) {
            return Optional.ofNullable(state.countries().get(id));
        }
        return Optional.empty();
    }

    private static Optional<Religion> religionOf(WorldState state, EventTarget target) {
        if (target instanceof EventTarget.Religion(ReligionId id)) {
            return Optional.ofNullable(state.religions().get(id));
        }
        if (target instanceof EventTarget.Country(CountryId id)) {
            Country country = state.countries().get(id);
            if (country != null && country.religion().isPresent()) {
                return Optional.ofNullable(
                        state.religions().get(country.religion().get()));
            }
        }
        return Optional.empty();
    }

    private static boolean varExists(WorldState state, EventVar value) {
        return switch (value) {
            case EventVar.Country(CountryId id) -> state.countries().containsKey(id);
            case EventVar.Province(ProvinceId id) -> state.provinces().containsKey(id);
            case EventVar.Religion(ReligionId id) -> state.religions().containsKey(id);
            case EventVar.Person(PersonId id) -> state.people().containsKey(id);
            case EventVar.Text ignored -> true;
        };
    }

    private static Optional<EventVar> stepProperty(WorldState state, EventVar current, String property) {
        return switch (current) {
            case EventVar.Country(CountryId id) -> {
                Country country = state.countries().get(id);
                if (country == null) {
                    yield Optional.empty();
                }
                yield switch (property) {
                    case "capital" -> Optional.of(EventVar.of(country.capital()));
                    case "religion" -> country.religion().map(EventVar::of);
                    default -> Optional.empty();
                };
            }
            case EventVar.Province(ProvinceId id) -> {
                Province province = state.provinces().get(id);
                if (province == null) {
                    yield Optional.empty();
                }
                yield switch (property) {
                    case "owner" -> province.owner().map(EventVar::of);
                    case "controller" -> province.controller().map(EventVar::of);
                    default -> Optional.empty();
                };
            }
            case EventVar.Religion(ReligionId id) -> {
                Religion religion = state.religions().get(id);
                if (religion == null) {
                    yield Optional.empty();
                }
                yield "holy_center".equals(property)
                        ? Optional.of(EventVar.of(religion.holyCenter()))
                        : Optional.empty();
            }
            case EventVar.Person(PersonId id) -> {
                Person person = state.people().get(id);
                if (person == null) {
                    yield Optional.empty();
                }
                yield "country".equals(property) ? Optional.of(EventVar.of(person.country())) : Optional.empty();
            }
            case EventVar.Text ignored -> Optional.empty();
        };
    }

    static SortedMap<String, EventVar> withVar(Map<String, EventVar> vars, String name, EventVar value) {
        TreeMap<String, EventVar> copy = new TreeMap<>(vars);
        copy.put(name, value);
        return copy;
    }
}
