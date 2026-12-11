package kolo.server.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;
import kolo.engine.content.BuildingId;
import kolo.engine.content.BuildingsDef;
import kolo.engine.content.event.EventId;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.SaveFileException;
import kolo.engine.error.SaveVersionException;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierSource;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.SourceKind;
import kolo.engine.state.ConstructionProject;
import kolo.engine.state.Country;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.GameMap;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.ProjectKind;
import kolo.engine.state.Province;
import kolo.engine.state.QueuedEvent;
import kolo.engine.state.Religion;
import kolo.engine.state.RollId;
import kolo.engine.state.Season;
import kolo.engine.state.WorldState;
import kolo.engine.wheel.AppliedModifier;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.RollRecord;
import kolo.engine.wheel.RolledSector;
import kolo.engine.wheel.WheelKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StateSnapshotTest {

    private static final WorldState STATE = TestWorlds.small();
    private static final MapSnapshot MAP = MapSnapshot.of(STATE.map());
    private static final StateSnapshot SNAPSHOT = StateSnapshot.of(STATE, MAP);

    @Test
    void readGivesTheSameStateAndHash() {
        StateSnapshot read = StateSnapshot.read(SNAPSHOT.json(), MAP);

        assertThat(read.state()).isEqualTo(STATE);
        assertThat(read.hash()).isEqualTo(SNAPSHOT.hash());
        assertThat(read.json()).isEqualTo(SNAPSHOT.json());
    }

    @Test
    void readsOnAMapReadFromItsSnapshot() {
        MapSnapshot map = MapSnapshot.read(MAP.json());

        assertThat(StateSnapshot.read(SNAPSHOT.json(), map).state()).isEqualTo(STATE);
    }

    @Test
    void copyOfStateGivesSameHash() {
        assertThat(StateSnapshot.of(STATE.deepCopy(), MAP).hash()).isEqualTo(SNAPSHOT.hash());
    }

    @Test
    void jsonHasMapHashInsteadOfGeometry() {
        String text = new String(SNAPSHOT.json(), StandardCharsets.UTF_8);

        assertThat(text).contains("\"map_hash\":\"" + MAP.hash() + "\"");
        assertThat(text).doesNotContain("\"polygon\"");
    }

    @Test
    void anyChangeChangesHash() {
        WorldState nextTurn = STATE.deepCopy();
        nextTurn.setTurn(STATE.turn() + 1);
        WorldState moreTokens = STATE.deepCopy();
        Country first = moreTokens.countries().firstEntry().getValue();
        first.setFateTokens(first.fateTokens() == 0 ? 1 : 0);
        WorldState tagged = STATE.deepCopy();
        tagged.provinces().firstEntry().getValue().tags().add("ruins");

        assertThat(List.of(nextTurn, moreTokens, tagged))
                .extracting(state -> StateSnapshot.of(state, MAP).hash())
                .doesNotContain(SNAPSHOT.hash())
                .doesNotHaveDuplicates();
    }

    @Test
    void optionalValuesRoundTrip() {
        WorldState state = STATE.deepCopy();
        Country country = state.countries().firstEntry().getValue();
        country.setReligion(null);
        country.modifiers()
                .add(new Modifier(
                        "event:drought:0",
                        new ModifierSource(SourceKind.EVENT, "drought"),
                        ModifierTarget.wheel(new WheelKind("economic_cycle")),
                        -15,
                        4,
                        "event.drought"));
        Province occupied = state.provinces().get(country.capital());
        occupied.setController(state.countries().lastKey());
        Province wasteland = state.provinces().values().stream()
                .filter(province -> !province.id().equals(country.capital()))
                .findFirst()
                .orElseThrow();
        wasteland.setOwner(null);
        wasteland.setController(null);
        WorldState withRoll = withWorldRoll(state, seasonRoll());

        StateSnapshot read = StateSnapshot.read(StateSnapshot.of(withRoll, MAP).json(), MAP);

        assertThat(read.state()).isEqualTo(withRoll);
        assertThat(read.state().countries().firstEntry().getValue().religion()).isEmpty();
        assertThat(read.state().generationRolls().getLast().season()).isEqualTo(Season.AUTUMN);
    }

    @Test
    void stateOnAnotherMapIsRejected() {
        GameMap map = STATE.map();
        MapSnapshot other = MapSnapshot.of(new GameMap(map.width() + 1, map.height(), map.tiles(), map.seaZones()));

        assertThatThrownBy(() -> StateSnapshot.of(STATE, other)).isInstanceOf(IllegalArgumentException.class);
        assertMalformed(SNAPSHOT.json(), other, "map_hash", "map_hash_mismatch");
    }

    @Test
    void invariantViolationIsMalformed() {
        WorldState broken = STATE.deepCopy();
        broken.countries().firstEntry().getValue().setFateTokens(99);
        byte[] json = StateSnapshot.of(broken, MAP).json();

        assertThatThrownBy(() -> StateSnapshot.read(json, MAP))
                .isInstanceOfSatisfying(
                        SaveFileException.class,
                        e -> assertThat(e.details())
                                .containsEntry("part", "state")
                                .containsEntry("location", "$")
                                .containsEntry("cause", "invariant_violation"));
    }

    @Test
    void duplicateIdIsMalformed() {
        byte[] json = edit(root -> {
            ArrayNode countries = (ArrayNode) root.get("countries");
            countries.add(countries.get(0).deepCopy());
        });
        int last = STATE.countries().size();

        assertMalformed(json, MAP, "countries[" + last + "]", "duplicate_id");
    }

    @Test
    void invalidIdKeepsItsCause() {
        byte[] json = edit(root -> ((ObjectNode) root.get("countries").get(0)).put("capital", "province_1"));

        assertThatThrownBy(() -> StateSnapshot.read(json, MAP))
                .isInstanceOfSatisfying(
                        SaveFileException.class,
                        e -> assertThat(e.details())
                                .containsEntry("location", "countries[0].capital")
                                .containsEntry("cause", "invalid_key_format"));
    }

    @Test
    void unknownFieldIsMalformed() {
        assertMalformed(
                edit(root -> ((ObjectNode) root.get("provinces").get(0)).put("fort_level", 2)),
                MAP,
                "provinces[0].fort_level",
                "unknown_field");
        assertMalformed(
                edit(root -> ((ObjectNode) root.get("countries").get(0).get("start_development")).put("magic", 1)),
                MAP,
                "countries[0].start_development.magic",
                "unknown_field");
    }

    @Test
    void unknownModifierTargetIsMalformed() {
        WorldState state = STATE.deepCopy();
        Country country = state.countries().firstEntry().getValue();
        country.modifiers().clear();
        country.modifiers()
                .add(new Modifier(
                        "event:x:0",
                        new ModifierSource(SourceKind.EVENT, "x"),
                        ModifierTarget.wheel(new WheelKind("x")),
                        1,
                        null,
                        "event.x"));
        byte[] json = SnapshotJson.edit(
                StateSnapshot.of(state, MAP).json(),
                root -> ((ObjectNode)
                                root.get("countries").get(0).get("modifiers").get(0))
                        .put("target", "province:x"));

        assertMalformed(json, MAP, "countries[0].modifiers[0].target", "unknown_value");
    }

    @Test
    void newerSchemaIsRejected() {
        byte[] json = edit(root -> root.put("schema_version", WorldState.SCHEMA_VERSION + 1));

        assertThatThrownBy(() -> StateSnapshot.read(json, MAP)).isInstanceOf(SaveVersionException.class);
    }

    @Test
    void nonCanonicalOrderIsMalformed() {
        // Той самий стан, але поля об'єкта в іншому порядку: хеш байтів відрізнявся б, тож такий запис не приймається.
        byte[] json = edit(root -> {
            ObjectNode province = (ObjectNode) root.get("provinces").get(0);
            province.set("id", province.remove("id"));
        });

        assertMalformed(json, MAP, "$", "not_canonical");
    }

    @Test
    void eventEngineStateRoundTripsInSchemaV2() {
        WorldState state = STATE.deepCopy();
        state.tags().add("world_scar");
        state.flags().put("portal_open", 0);
        state.counters().put("omen_stage", 2L);
        Country first = state.countries().firstEntry().getValue();
        first.flags().put("reformed", 0);
        first.counters().put("unrest", 4L);
        Province cap = state.provinces().get(first.capital());
        cap.flags().put("blessed", 0);
        cap.counters().put("devastation", 3L);
        Religion rel = state.religions().firstEntry().getValue();
        state.religions().put(rel.id(), rel.withFlags(Map.of("council", 0)).withCounters(Map.of("fervor", 7L)));
        state.recordEventFired(new EventId("omen"), EventTarget.WORLD, 0);
        state.recordEventFired(new EventId("local_crisis"), EventTarget.of(first.id()), 0);
        long qSeq = state.takeId();
        TreeMap<String, EventVar> vars = new TreeMap<>();
        vars.put("country", EventVar.of(first.id()));
        vars.put("province", EventVar.of(cap.id()));
        vars.put("religion", EventVar.of(rel.id()));
        vars.put("note", EventVar.of("знамення"));
        state.eventQueue().add(new QueuedEvent(3, qSeq, new EventId("breach"), EventTarget.of(rel.id()), vars));
        EventInstanceId choiceId = EventInstanceId.of(state.takeId());
        state.pendingChoices()
                .put(
                        choiceId,
                        new PendingEventChoice(
                                choiceId,
                                new EventId("crisis_choice"),
                                EventTarget.of(first.id()),
                                Optional.of(first.id()),
                                0,
                                vars));
        state.setNextGlobalEventTurn(5);
        state.setLastExtraordinaryTurn(0);

        RollRecord withId = seasonRoll().withId(RollId.of(state.takeId()));
        WorldState enriched = withWorldRoll(state, withId);

        StateSnapshot snap = StateSnapshot.of(enriched, MAP);
        StateSnapshot read = StateSnapshot.read(snap.json(), MAP);

        assertThat(read.state()).isEqualTo(enriched);
        assertThat(read.hash()).isEqualTo(snap.hash());
        assertThat(read.state().generationRolls().getLast().id()).isEqualTo(withId.id());
    }

    @Test
    void migratesSchemaV1MapAndStateToCurrentVersion(@TempDir Path dir) {
        byte[] v1MapBytes = SnapshotWriter.map(STATE.map(), 1);
        MapSnapshot v1Map = MapSnapshot.read(v1MapBytes);
        assertThat(v1Map.hash()).isEqualTo(Sha256.hex(v1MapBytes));

        // Будуємо справжній снапшот схеми 1: без полів рушія подій, без економіки й без id у записах коліс.
        List<String> economyFields = List.of(
                "gdp",
                "stability",
                "hdi_progress",
                "influence",
                "legitimacy",
                "war_weariness",
                "science",
                "treasury",
                "budget",
                "tax_rate_bp",
                "economic_trend",
                "economic_trend_since_turn");
        byte[] v1StateBytes = SnapshotJson.edit(StateSnapshot.of(STATE, v1Map).json(), root -> {
            root.put("schema_version", 1);
            root.remove(List.of(
                    "tags",
                    "flags",
                    "counters",
                    "event_queue",
                    "fired_events",
                    "pending_choices",
                    "next_global_event_turn",
                    "last_extraordinary_turn"));
            root.get("countries").forEach(node -> {
                ObjectNode obj = (ObjectNode) node;
                obj.remove(List.of("flags", "counters"));
                obj.remove(economyFields);
                obj.get("generation_rolls").forEach(r -> ((ObjectNode) r).remove("id"));
            });
            root.get("provinces")
                    .forEach(node ->
                            ((ObjectNode) node).remove(List.of("flags", "counters", "urbanization", "buildings")));
            root.remove("projects");
            root.get("religions").forEach(node -> ((ObjectNode) node).remove(List.of("flags", "counters")));
            root.get("generation_rolls").forEach(r -> ((ObjectNode) r).remove("id"));
        });

        StateSnapshot migrated = StateSnapshot.read(v1StateBytes, v1Map);

        assertThat(migrated.state().schemaVersion()).isEqualTo(WorldState.SCHEMA_VERSION);
        assertThat(migrated.state().flags()).isEmpty();
        assertThat(migrated.state().eventQueue()).isEmpty();
        assertThat(migrated.state().nextGlobalEventTurn()).isEmpty();
        assertThat(migrated.state().provinces()).isEqualTo(STATE.provinces());
        assertThat(migrated.state().projects()).isEmpty();
        assertThat(migrated.state().countries().values()).allSatisfy(country -> {
            assertThat(country.gdp()).isPositive();
            assertThat(country.stability()).isEqualTo(50);
            assertThat(country.taxRateBp()).isEqualTo(2000);
        });
        // Повторне читання мігрованого v3 снапшота проходить сувору канонічну перевірку.
        assertThat(StateSnapshot.read(migrated.json(), v1Map).hash()).isEqualTo(migrated.hash());
    }

    @Test
    void migratesSchemaV2StateToCurrentVersion() {
        byte[] v2MapBytes = SnapshotWriter.map(STATE.map(), 2);
        MapSnapshot v2Map = MapSnapshot.read(v2MapBytes);
        List<String> economyFields = List.of(
                "gdp",
                "stability",
                "hdi_progress",
                "influence",
                "legitimacy",
                "war_weariness",
                "science",
                "treasury",
                "budget",
                "tax_rate_bp",
                "economic_trend",
                "economic_trend_since_turn");
        byte[] v2StateBytes = SnapshotJson.edit(StateSnapshot.of(STATE, v2Map).json(), root -> {
            root.put("schema_version", 2);
            root.get("countries").forEach(node -> ((ObjectNode) node).remove(economyFields));
            root.get("provinces").forEach(node -> ((ObjectNode) node).remove(List.of("urbanization", "buildings")));
            root.remove("projects");
        });

        StateSnapshot migrated = StateSnapshot.read(v2StateBytes, v2Map);

        assertThat(migrated.state().schemaVersion()).isEqualTo(WorldState.SCHEMA_VERSION);
        assertThat(migrated.state().countries().values()).allSatisfy(country -> {
            assertThat(country.gdp()).isPositive();
            assertThat(country.budget().reserveBp()).isEqualTo(1500);
        });
        assertThat(migrated.state().provinces()).isEqualTo(STATE.provinces());
        assertThat(StateSnapshot.read(migrated.json(), v2Map).hash()).isEqualTo(migrated.hash());
    }

    @Test
    void migratesSchemaV3StateToCurrentVersion() {
        byte[] v3MapBytes = SnapshotWriter.map(STATE.map(), 3);
        MapSnapshot v3Map = MapSnapshot.read(v3MapBytes);
        byte[] v3StateBytes = SnapshotJson.edit(StateSnapshot.of(STATE, v3Map).json(), root -> {
            root.put("schema_version", 3);
            root.get("provinces").forEach(node -> ((ObjectNode) node).remove(List.of("urbanization", "buildings")));
            root.remove("projects");
        });

        StateSnapshot migrated = StateSnapshot.read(v3StateBytes, v3Map);

        assertThat(migrated.state().schemaVersion()).isEqualTo(WorldState.SCHEMA_VERSION);
        assertThat(migrated.state().provinces()).isEqualTo(STATE.provinces());
        assertThat(migrated.state().countries()).isEqualTo(STATE.countries());
        assertThat(migrated.state().projects()).isEmpty();
        assertThat(migrated.state().provinces().values())
                .anySatisfy(province -> assertThat(province.urbanization()).isGreaterThan(1));
        assertThat(StateSnapshot.read(migrated.json(), v3Map).hash()).isEqualTo(migrated.hash());
    }

    @Test
    void migrationConstantsMatchBundledBuildings() {
        BuildingsDef.Urbanization bundled = TestWorlds.PACK.buildings().urbanization();

        assertThat(SnapshotReader.DEFAULT_THRESHOLDS_K).isEqualTo(bundled.thresholdsK());
        assertThat(SnapshotReader.DEFAULT_CAPITAL_MIN).isEqualTo(bundled.capitalMin());
    }

    @Test
    void buildingsAndProjectsRoundTripInSchemaV4() {
        WorldState state = stateWithProjects();

        StateSnapshot read = StateSnapshot.read(StateSnapshot.of(state, MAP).json(), MAP);

        assertThat(read.state()).isEqualTo(state);
        assertThat(read.state().projects()).hasSize(2);
        assertThat(read.state().provinces().values())
                .anySatisfy(province -> assertThat(province.buildings()).isNotEmpty());
        assertThat(read.hash()).isEqualTo(StateSnapshot.of(state, MAP).hash());
    }

    @Test
    void urbanizationOutOfRangeIsMalformed() {
        assertMalformed(
                edit(root -> ((ObjectNode) root.get("provinces").get(0)).put("urbanization", 6)),
                MAP,
                "provinces[0].urbanization",
                "out_of_range");
        assertMalformed(
                edit(root -> ((ObjectNode) root.get("provinces").get(0)).put("urbanization", 0)),
                MAP,
                "provinces[0].urbanization",
                "out_of_range");
    }

    @Test
    void duplicateBuildingIsMalformed() {
        byte[] json = edit(root -> ((ObjectNode) root.get("provinces").get(0))
                .putArray("buildings")
                .add("market")
                .add("market"));

        assertMalformed(json, MAP, "provinces[0].buildings[1]", "duplicate_id");
    }

    @Test
    void duplicateProjectSeqIsMalformed() {
        byte[] json = projectEdit(projects -> projects.add(projects.get(0).deepCopy()));

        assertMalformed(json, MAP, "projects[2]", "duplicate_id");
    }

    @Test
    void buildProjectWithoutBuildingIsMalformed() {
        byte[] json = projectEdit(projects -> ((ObjectNode) projects.get(0)).putNull("building"));

        assertMalformed(json, MAP, "projects[0]", "invalid_kind_building");
    }

    @Test
    void developProjectWithBuildingIsMalformed() {
        byte[] json = projectEdit(projects -> ((ObjectNode) projects.get(1)).put("building", "market"));

        assertMalformed(json, MAP, "projects[1].building", "invalid_kind_building");
    }

    @Test
    void unknownProjectKindIsMalformed() {
        byte[] json = projectEdit(projects -> ((ObjectNode) projects.get(0)).put("kind", "raze"));

        assertMalformed(json, MAP, "projects[0].kind", "unknown_value");
    }

    @Test
    void projectOfForeignProvinceFailsInvariants() {
        WorldState state = stateWithProjects();
        ConstructionProject project = state.projects().firstEntry().getValue();
        Country other = state.countries().values().stream()
                .filter(country -> !country.id().equals(project.country()))
                .findFirst()
                .orElseThrow();
        state.projects()
                .put(
                        project.seq(),
                        new ConstructionProject(
                                project.seq(),
                                other.id(),
                                project.province(),
                                project.kind(),
                                project.building(),
                                project.cost(),
                                project.startedTurn(),
                                project.completesTurn(),
                                project.delayed()));
        byte[] json = StateSnapshot.of(state, MAP).json();

        assertThatThrownBy(() -> StateSnapshot.read(json, MAP))
                .isInstanceOfSatisfying(
                        SaveFileException.class,
                        e -> assertThat(e.details()).containsEntry("cause", "invariant_violation"));
    }

    /** Стан з будівлею в столиці першої країни й двома проєктами (будівництво та розвиток міста). */
    private static WorldState stateWithProjects() {
        WorldState state = STATE.deepCopy();
        Country country = state.countries().firstEntry().getValue();
        Province capital = state.provinces().get(country.capital());
        capital.setUrbanization(Province.MAX_URBANIZATION - 1);
        BuildingId building = TestWorlds.PACK.buildings().byId().firstKey();
        capital.buildings().add(building);
        BuildingId other = TestWorlds.PACK.buildings().byId().lastKey();
        long buildSeq = state.takeId();
        state.projects()
                .put(
                        buildSeq,
                        new ConstructionProject(
                                buildSeq, country.id(), capital.id(), ProjectKind.BUILD, other, 120, 0, 3, false));
        long developSeq = state.takeId();
        state.projects()
                .put(
                        developSeq,
                        new ConstructionProject(
                                developSeq,
                                country.id(),
                                capital.id(),
                                ProjectKind.DEVELOP_CITY,
                                null,
                                80,
                                0,
                                2,
                                true));
        return state;
    }

    private static byte[] projectEdit(Consumer<ArrayNode> change) {
        return SnapshotJson.edit(
                StateSnapshot.of(stateWithProjects(), MAP).json(),
                root -> change.accept((ArrayNode) root.get("projects")));
    }

    private static RollRecord seasonRoll() {
        return new RollRecord(
                new WheelKind("battle"),
                List.of(
                        new RolledSector("win", 6000, OutcomeTier.SUCCESS, 70),
                        new RolledSector("loss", 4000, OutcomeTier.FAIL, 30)),
                10,
                List.of(new AppliedModifier("army:1", "army.training", 10)),
                "loss",
                7777,
                3,
                Season.AUTUMN);
    }

    private static WorldState withWorldRoll(WorldState state, RollRecord roll) {
        List<RollRecord> rolls = new ArrayList<>(state.generationRolls());
        rolls.add(roll);
        return new WorldState(
                state.schemaVersion(),
                state.contentHash(),
                state.seed(),
                state.turn(),
                state.nextIdSeq(),
                state.map(),
                state.countries(),
                state.provinces(),
                state.people(),
                state.religions(),
                rolls,
                state.tags(),
                state.flags(),
                state.counters(),
                state.eventQueue(),
                state.firedEvents(),
                state.pendingChoices(),
                state.nextGlobalEventTurn(),
                state.lastExtraordinaryTurn());
    }

    private static byte[] edit(Consumer<ObjectNode> change) {
        return SnapshotJson.edit(SNAPSHOT.json(), change);
    }

    private static void assertMalformed(byte[] json, MapSnapshot map, String location, String problem) {
        assertThatThrownBy(() -> StateSnapshot.read(json, map)).isInstanceOfSatisfying(SaveFileException.class, e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.SAVE_MALFORMED);
            assertThat(e.details())
                    .containsEntry("part", "state")
                    .containsEntry("location", location)
                    .containsEntry("problem", problem);
        });
    }
}
