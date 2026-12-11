package kolo.engine.state;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.event.EventId;
import kolo.engine.error.Checks;
import kolo.engine.wheel.RollRecord;

/**
 * Стан світу — усе, що рушій отримує на вхід ходу й повертає на виході. Змінний: рушій змінює чернетку
 * ({@link #deepCopy()}), а не збережений стан. Колекції — лише впорядковані ({@link TreeMap}), тож обхід однаковий
 * на будь-якій JVM.
 *
 * <p>Id сутностей, які створюють правила (держави, релігії, люди, згодом армії й угоди), беруться зі спільного
 * лічильника {@link #nextIdSeq()}; id провінцій і морських зон — номери карти, бо карта не змінюється.
 */
public final class WorldState {

    /** Версія схеми стану; зміна структури підвищує її й додає міграцію снапшота. */
    public static final int SCHEMA_VERSION = 4;

    /** Календарний рік ходу 0: гра починається 01.01.1970. */
    public static final int START_YEAR = 1970;

    private final int schemaVersion;
    private final String contentHash;
    private final long seed;
    private int turn;
    private long nextIdSeq;
    private final GameMap map;
    private final TreeMap<CountryId, Country> countries;
    private final TreeMap<ProvinceId, Province> provinces;
    private final TreeMap<PersonId, Person> people;
    private final TreeMap<ReligionId, Religion> religions;
    private final List<RollRecord> generationRolls;
    private final TreeSet<String> tags;
    private final TreeMap<String, Integer> flags;
    private final TreeMap<String, Long> counters;
    private final TreeSet<QueuedEvent> eventQueue;
    private final TreeMap<FiredEventKey, FiredEventRecord> firedEvents;
    private final TreeMap<EventInstanceId, PendingEventChoice> pendingChoices;
    private OptionalInt nextGlobalEventTurn;
    private OptionalInt lastExtraordinaryTurn;
    private final TreeMap<Long, ConstructionProject> projects;

    /**
     * @param contentHash хеш контенту, з яким створено світ; клієнт і сервер звіряють його
     * @param seed seed світу
     * @param turn хід; рік = 1970 + turn
     * @param nextIdSeq наступний номер спільного лічильника id
     * @param generationRolls колеса генерації світу (карта, релігії, святі центри) в порядку кидків; колеса держав —
     *     у державах
     */
    public WorldState(
            int schemaVersion,
            String contentHash,
            long seed,
            int turn,
            long nextIdSeq,
            GameMap map,
            Map<CountryId, Country> countries,
            Map<ProvinceId, Province> provinces,
            Map<PersonId, Person> people,
            Map<ReligionId, Religion> religions,
            List<RollRecord> generationRolls) {
        this(
                schemaVersion,
                contentHash,
                seed,
                turn,
                nextIdSeq,
                map,
                countries,
                provinces,
                people,
                religions,
                generationRolls,
                new TreeSet<>(),
                new TreeMap<>(),
                new TreeMap<>(),
                List.of(),
                new TreeMap<>(),
                new TreeMap<>(),
                OptionalInt.empty(),
                OptionalInt.empty());
    }

    public WorldState(
            int schemaVersion,
            String contentHash,
            long seed,
            int turn,
            long nextIdSeq,
            GameMap map,
            Map<CountryId, Country> countries,
            Map<ProvinceId, Province> provinces,
            Map<PersonId, Person> people,
            Map<ReligionId, Religion> religions,
            List<RollRecord> generationRolls,
            SortedSet<String> tags,
            Map<String, Integer> flags,
            Map<String, Long> counters,
            Collection<QueuedEvent> eventQueue,
            Map<FiredEventKey, FiredEventRecord> firedEvents,
            Map<EventInstanceId, PendingEventChoice> pendingChoices,
            OptionalInt nextGlobalEventTurn,
            OptionalInt lastExtraordinaryTurn) {
        this(
                schemaVersion,
                contentHash,
                seed,
                turn,
                nextIdSeq,
                map,
                countries,
                provinces,
                people,
                religions,
                generationRolls,
                tags,
                flags,
                counters,
                eventQueue,
                firedEvents,
                pendingChoices,
                nextGlobalEventTurn,
                lastExtraordinaryTurn,
                new TreeMap<>());
    }

    /** @param projects будівельні проєкти за {@code seq} */
    public WorldState(
            int schemaVersion,
            String contentHash,
            long seed,
            int turn,
            long nextIdSeq,
            GameMap map,
            Map<CountryId, Country> countries,
            Map<ProvinceId, Province> provinces,
            Map<PersonId, Person> people,
            Map<ReligionId, Religion> religions,
            List<RollRecord> generationRolls,
            SortedSet<String> tags,
            Map<String, Integer> flags,
            Map<String, Long> counters,
            Collection<QueuedEvent> eventQueue,
            Map<FiredEventKey, FiredEventRecord> firedEvents,
            Map<EventInstanceId, PendingEventChoice> pendingChoices,
            OptionalInt nextGlobalEventTurn,
            OptionalInt lastExtraordinaryTurn,
            Map<Long, ConstructionProject> projects) {
        this.schemaVersion = Checks.inRange("schema_version", schemaVersion, 1, Integer.MAX_VALUE);
        this.contentHash = Checks.notBlank("content_hash", contentHash);
        this.seed = seed;
        this.turn = Checks.inRange("turn", turn, 0, Integer.MAX_VALUE);
        this.nextIdSeq = Checks.inRange("next_id_seq", nextIdSeq, 0, Long.MAX_VALUE);
        this.map = Objects.requireNonNull(map, "map");
        this.countries = new TreeMap<>(countries);
        this.provinces = new TreeMap<>(provinces);
        this.people = new TreeMap<>(people);
        this.religions = new TreeMap<>(religions);
        this.generationRolls = List.copyOf(generationRolls);
        this.tags = new TreeSet<>(tags);
        this.flags = new TreeMap<>(flags);
        this.counters = new TreeMap<>(counters);
        this.eventQueue = new TreeSet<>(eventQueue);
        this.firedEvents = new TreeMap<>(firedEvents);
        this.pendingChoices = new TreeMap<>(pendingChoices);
        this.nextGlobalEventTurn = Objects.requireNonNull(nextGlobalEventTurn, "nextGlobalEventTurn");
        this.lastExtraordinaryTurn = Objects.requireNonNull(lastExtraordinaryTurn, "lastExtraordinaryTurn");
        this.projects = new TreeMap<>(projects);
        if (nextGlobalEventTurn.isPresent()) {
            Checks.inRange("next_global_event_turn", nextGlobalEventTurn.getAsInt(), 0, Integer.MAX_VALUE);
        }
        if (lastExtraordinaryTurn.isPresent()) {
            Checks.inRange("last_extraordinary_turn", lastExtraordinaryTurn.getAsInt(), 0, Integer.MAX_VALUE);
        }
    }

    /** Глибока копія для чернетки ходу. Незмінні частини (карта, релігії, записи коліс) спільні з оригіналом. */
    public WorldState deepCopy() {
        TreeMap<CountryId, Country> countryCopies = new TreeMap<>();
        countries.forEach((id, country) -> countryCopies.put(id, country.copy()));
        TreeMap<ProvinceId, Province> provinceCopies = new TreeMap<>();
        provinces.forEach((id, province) -> provinceCopies.put(id, province.copy()));
        TreeMap<PersonId, Person> personCopies = new TreeMap<>();
        people.forEach((id, person) -> personCopies.put(id, person.copy()));
        return new WorldState(
                schemaVersion,
                contentHash,
                seed,
                turn,
                nextIdSeq,
                map,
                countryCopies,
                provinceCopies,
                personCopies,
                religions,
                generationRolls,
                tags,
                flags,
                counters,
                eventQueue,
                firedEvents,
                pendingChoices,
                nextGlobalEventTurn,
                lastExtraordinaryTurn,
                projects);
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public String contentHash() {
        return contentHash;
    }

    public long seed() {
        return seed;
    }

    /** Хід; рік = 1970 + turn. */
    public int turn() {
        return turn;
    }

    /** Календарний рік ходу {@code turn}. */
    public static int year(int turn) {
        return START_YEAR + turn;
    }

    public void setTurn(int turn) {
        this.turn = Checks.inRange("turn", turn, 0, Integer.MAX_VALUE);
    }

    /** Наступний номер спільного лічильника id. */
    public long nextIdSeq() {
        return nextIdSeq;
    }

    /** Видає номер для нової сутності й зсуває лічильник. */
    public long takeId() {
        return nextIdSeq++;
    }

    public GameMap map() {
        return map;
    }

    /** Держави за id; змінна мапа стану. */
    public SortedMap<CountryId, Country> countries() {
        return countries;
    }

    /** Провінції — комірки суходолу — за id; змінна мапа стану. */
    public SortedMap<ProvinceId, Province> provinces() {
        return provinces;
    }

    /** Відомі люди за id; змінна мапа стану. */
    public SortedMap<PersonId, Person> people() {
        return people;
    }

    /** Релігії за id; змінна мапа стану. */
    public SortedMap<ReligionId, Religion> religions() {
        return religions;
    }

    /** Колеса генерації світу в порядку кидків. */
    public List<RollRecord> generationRolls() {
        return generationRolls;
    }

    /** Мітки світу; змінний набір стану. */
    public SortedSet<String> tags() {
        return tags;
    }

    /** Прапорці світу (ключ → хід встановлення); змінна мапа стану. */
    public SortedMap<String, Integer> flags() {
        return flags;
    }

    /** Лічильники світу; змінна мапа стану. */
    public SortedMap<String, Long> counters() {
        return counters;
    }

    /** Черга відкладених подій у порядку (fireTurn, seq); змінний набір стану. */
    public SortedSet<QueuedEvent> eventQueue() {
        return eventQueue;
    }

    /** Історія спрацювань подій за (id події, область); змінна мапа стану. */
    public SortedMap<FiredEventKey, FiredEventRecord> firedEvents() {
        return firedEvents;
    }

    /** Позначає, що подія {@code eventId} настала для {@code target} на ході {@code firedTurn}. */
    public void recordEventFired(EventId eventId, EventTarget target, int firedTurn) {
        FiredEventKey key = new FiredEventKey(eventId, target);
        FiredEventRecord prev = firedEvents.get(key);
        firedEvents.put(key, prev == null ? new FiredEventRecord(1, firedTurn) : prev.firedAt(firedTurn));
    }

    /** Запис спрацювань події в конкретній області. */
    public Optional<FiredEventRecord> firedRecord(EventId eventId, EventTarget target) {
        return Optional.ofNullable(firedEvents.get(new FiredEventKey(eventId, target)));
    }

    /** Чи спрацьовувала подія бодай в одній області світу. */
    public boolean hasEventFired(EventId eventId) {
        return lastFiredTurn(eventId).isPresent();
    }

    /** Останній хід спрацювання події в будь-якій області світу. */
    public OptionalInt lastFiredTurn(EventId eventId) {
        int last = -1;
        for (Map.Entry<FiredEventKey, FiredEventRecord> entry : firedEvents.entrySet()) {
            if (entry.getKey().eventId().equals(eventId)) {
                last = Math.max(last, entry.getValue().lastTurn());
            }
        }
        return last < 0 ? OptionalInt.empty() : OptionalInt.of(last);
    }

    /** Події з вибором, що чекають на наказ наступного ходу; змінна мапа стану. */
    public SortedMap<EventInstanceId, PendingEventChoice> pendingChoices() {
        return pendingChoices;
    }

    /** Хід наступної глобальної події; порожньо, доки колесо інтервалу ще не крутилося. */
    public OptionalInt nextGlobalEventTurn() {
        return nextGlobalEventTurn;
    }

    public void setNextGlobalEventTurn(int turn) {
        Checks.inRange("next_global_event_turn", turn, 0, Integer.MAX_VALUE);
        this.nextGlobalEventTurn = OptionalInt.of(turn);
    }

    /** Хід останньої кореневої надзвичайної події у світі; порожньо, якщо ще не було. */
    public OptionalInt lastExtraordinaryTurn() {
        return lastExtraordinaryTurn;
    }

    public void setLastExtraordinaryTurn(int turn) {
        Checks.inRange("last_extraordinary_turn", turn, 0, Integer.MAX_VALUE);
        this.lastExtraordinaryTurn = OptionalInt.of(turn);
    }

    /** Будівельні проєкти, що тривають, за {@code seq}; змінна мапа стану (записи незмінні). */
    public SortedMap<Long, ConstructionProject> projects() {
        return projects;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof WorldState that
                && schemaVersion == that.schemaVersion
                && contentHash.equals(that.contentHash)
                && seed == that.seed
                && turn == that.turn
                && nextIdSeq == that.nextIdSeq
                && map.equals(that.map)
                && countries.equals(that.countries)
                && provinces.equals(that.provinces)
                && people.equals(that.people)
                && religions.equals(that.religions)
                && generationRolls.equals(that.generationRolls)
                && tags.equals(that.tags)
                && flags.equals(that.flags)
                && counters.equals(that.counters)
                && eventQueue.equals(that.eventQueue)
                && firedEvents.equals(that.firedEvents)
                && pendingChoices.equals(that.pendingChoices)
                && nextGlobalEventTurn.equals(that.nextGlobalEventTurn)
                && lastExtraordinaryTurn.equals(that.lastExtraordinaryTurn)
                && projects.equals(that.projects);
    }

    @Override
    public int hashCode() {
        return Objects.hash(contentHash, seed, turn, nextIdSeq, countries.keySet());
    }

    @Override
    public String toString() {
        return "WorldState[seed=" + seed + ", turn=" + turn + ", countries=" + countries.size() + "]";
    }
}
