package kolo.server.persistence;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import kolo.engine.content.ArchetypeId;
import kolo.engine.content.AreaLevelId;
import kolo.engine.content.ArmySizeId;
import kolo.engine.content.AspectId;
import kolo.engine.content.BackstoryFragmentId;
import kolo.engine.content.BuildingId;
import kolo.engine.content.BuildingsDef;
import kolo.engine.content.DogmaId;
import kolo.engine.content.FaithFormId;
import kolo.engine.content.GdpLevelId;
import kolo.engine.content.HdiLevelId;
import kolo.engine.content.IdeologyId;
import kolo.engine.content.NameStyleId;
import kolo.engine.content.PopulationLevelId;
import kolo.engine.content.ReligionPolityId;
import kolo.engine.content.ResourceId;
import kolo.engine.content.StreakKind;
import kolo.engine.content.StreakRewardId;
import kolo.engine.content.SubIdeologyId;
import kolo.engine.content.TraitId;
import kolo.engine.content.event.EventId;
import kolo.engine.content.event.EventScope;
import kolo.engine.content.event.VarType;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ErrorDetails;
import kolo.engine.error.SaveFileException;
import kolo.engine.error.SaveVersionException;
import kolo.engine.generation.world.WorldStates;
import kolo.engine.modifier.Modifier;
import kolo.engine.modifier.ModifierSource;
import kolo.engine.modifier.ModifierTarget;
import kolo.engine.modifier.SourceKind;
import kolo.engine.state.BudgetAllocation;
import kolo.engine.state.CellKind;
import kolo.engine.state.Climate;
import kolo.engine.state.ConstructionProject;
import kolo.engine.state.ControlType;
import kolo.engine.state.Country;
import kolo.engine.state.CountryEconomy;
import kolo.engine.state.CountryId;
import kolo.engine.state.CountryOrigin;
import kolo.engine.state.EconomicTrend;
import kolo.engine.state.EventInstanceId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.EventVar;
import kolo.engine.state.FiredEventKey;
import kolo.engine.state.FiredEventRecord;
import kolo.engine.state.GameMap;
import kolo.engine.state.GrammaticalGender;
import kolo.engine.state.GridPoint;
import kolo.engine.state.LocalizedName;
import kolo.engine.state.MapTile;
import kolo.engine.state.NounPhrase;
import kolo.engine.state.NuclearStatus;
import kolo.engine.state.PendingEventChoice;
import kolo.engine.state.Person;
import kolo.engine.state.PersonId;
import kolo.engine.state.PersonKind;
import kolo.engine.state.PowerCorridor;
import kolo.engine.state.ProjectKind;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.QueuedEvent;
import kolo.engine.state.Relief;
import kolo.engine.state.Religion;
import kolo.engine.state.ReligionId;
import kolo.engine.state.RollId;
import kolo.engine.state.SeaZoneId;
import kolo.engine.state.SeaZoneState;
import kolo.engine.state.Season;
import kolo.engine.state.Sex;
import kolo.engine.state.Stat;
import kolo.engine.state.TechBranch;
import kolo.engine.state.Terrain;
import kolo.engine.state.WorldState;
import kolo.engine.wheel.AppliedModifier;
import kolo.engine.wheel.OutcomeTier;
import kolo.engine.wheel.RollRecord;
import kolo.engine.wheel.RolledSector;
import kolo.engine.wheel.WheelKind;

/** Читання снапшота, записаного {@link SnapshotWriter}: структура та значення перевіряються суворо. */
final class SnapshotReader {

    static final String MAP = "map";
    static final String STATE = "state";

    // Дублікати ключів і зайве після кореня — помилка: інакше двоє різних файлів давали б той самий стан.
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /**
     * Пороги населення (тис.) для рівнів урбанізації 2..5 при міграції снапшотів v1–v3 → v4. Мають збігатися з
     * {@code buildings.yaml} (перевіряє {@code StateSnapshotTest}): міграція не має доступу до контенту.
     */
    static final List<Integer> DEFAULT_THRESHOLDS_K = List.of(100, 300, 800, 2000);

    /** Мінімальний рівень урбанізації столиці при міграції; див. {@link #DEFAULT_THRESHOLDS_K}. */
    static final int DEFAULT_CAPITAL_MIN = 3;

    private SnapshotReader() {}

    /** Розбирає JSON і перевіряє версію схеми. */
    static SnapshotNode parse(String part, byte[] json) {
        JsonNode tree;
        try {
            tree = MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            JsonLocation where = e.getLocation();
            throw new SaveFileException(
                    ErrorCode.SAVE_MALFORMED,
                    ErrorDetails.of(
                            "part",
                            part,
                            "location",
                            "$",
                            "problem",
                            "invalid_json",
                            "line",
                            where == null ? 0 : where.getLineNr(),
                            "column",
                            where == null ? 0 : where.getColumnNr()),
                    e);
        } catch (IOException e) {
            // Читання з масиву байтів не має інших помилок вводу-виводу, ніж розбору.
            throw new SaveFileException(ErrorCode.SAVE_FILE_ERROR, ErrorDetails.of("part", part), e);
        }
        if (tree == null || tree.isMissingNode()) {
            throw SnapshotNode.root(part, tree).malformed("empty");
        }
        SnapshotNode root = SnapshotNode.root(part, tree);
        SnapshotNode version = root.field("schema_version");
        int schemaVersion = version.intValue();
        if (schemaVersion > WorldState.SCHEMA_VERSION) {
            throw new SaveVersionException(
                    ErrorDetails.of("version", schemaVersion, "supported", WorldState.SCHEMA_VERSION));
        }
        if (schemaVersion < 1) {
            throw version.malformed("unsupported_schema_version");
        }
        return root;
    }

    // ---- Карта ----

    static GameMap map(SnapshotNode root) {
        int width = root.field("width").intValue();
        int height = root.field("height").intValue();
        List<MapTile> tiles = root.field("tiles").list(SnapshotReader::tile);
        List<SeaZoneState> zones = root.field("sea_zones").list(node -> {
            SeaZoneId id = node.field("id").text(SeaZoneId::new);
            List<Integer> cells = node.field("cells").ints();
            List<SeaZoneId> neighbors = node.field("neighbors").list(n -> n.text(SeaZoneId::new));
            node.end();
            return node.build(() -> new SeaZoneState(id, cells, neighbors));
        });
        root.end();
        return root.build(() -> new GameMap(width, height, tiles, zones));
    }

    private static MapTile tile(SnapshotNode node) {
        SnapshotNode siteNode = node.field("site");
        List<Integer> site = siteNode.ints();
        if (site.size() != 2) {
            throw siteNode.malformed("expected_point");
        }
        SnapshotNode polygonNode = node.field("polygon");
        List<Integer> coordinates = polygonNode.ints();
        if (coordinates.size() % 2 != 0) {
            throw polygonNode.malformed("expected_points");
        }
        List<GridPoint> polygon = new ArrayList<>(coordinates.size() / 2);
        for (int i = 0; i < coordinates.size(); i += 2) {
            polygon.add(new GridPoint(coordinates.get(i), coordinates.get(i + 1)));
        }
        List<Integer> neighbors = node.field("neighbors").ints();
        CellKind kind = node.field("kind").enumValue(CellKind.class);
        OptionalInt continent = optionalInt(node, "continent");
        Optional<SeaZoneId> seaZone = node.optional("sea_zone").map(n -> n.text(SeaZoneId::new));
        List<SeaZoneId> coast = node.field("coast").list(n -> n.text(SeaZoneId::new));
        Optional<Terrain> terrain = node.optional("terrain").map(n -> n.enumValue(Terrain.class));
        Optional<Relief> relief = node.optional("relief").map(n -> n.enumValue(Relief.class));
        Optional<Climate> climate = node.optional("climate").map(n -> n.enumValue(Climate.class));
        OptionalInt tileHeight = optionalInt(node, "height");
        OptionalInt fertility = optionalInt(node, "fertility");
        boolean river = node.field("river").booleanValue();
        OptionalInt downstream = optionalInt(node, "downstream");
        node.end();
        return node.build(() -> new MapTile(
                new GridPoint(site.get(0), site.get(1)),
                polygon,
                neighbors,
                kind,
                continent,
                seaZone,
                coast,
                terrain,
                relief,
                climate,
                tileHeight,
                fertility,
                river,
                downstream));
    }

    // ---- Стан ----

    /** Стан на цій карті; хеш карти вже звірено. Старі версії схеми мігруються до {@link WorldState#SCHEMA_VERSION}. */
    static WorldState state(SnapshotNode root, GameMap map, int schemaVersion) {
        String contentHash = root.field("content_hash").text();
        root.field("map_hash");
        long seed = root.field("seed").longValue();
        int turn = root.field("turn").intValue();
        long nextIdSeq = root.field("next_id_seq").longValue();
        boolean v2 = schemaVersion >= 2;
        boolean v3 = schemaVersion >= 3;
        boolean v4 = schemaVersion >= 4;
        TreeMap<CountryId, Country> countries =
                byId(root.field("countries"), node -> country(node, v2, v3), Country::id);
        TreeMap<ProvinceId, Province> provinces =
                byId(root.field("provinces"), node -> province(node, v2, v4), Province::id);
        if (!v3) {
            migrateCountriesEconomy(countries, provinces);
        }
        if (!v4) {
            migrateUrbanization(countries, provinces);
        }
        TreeMap<PersonId, Person> people = byId(root.field("people"), SnapshotReader::person, Person::id);
        TreeMap<ReligionId, Religion> religions =
                byId(root.field("religions"), node -> religion(node, v2), Religion::id);
        List<RollRecord> rolls = root.field("generation_rolls").list(node -> roll(node, v2));
        TreeSet<String> tags = new TreeSet<>();
        TreeMap<String, Integer> flags = new TreeMap<>();
        TreeMap<String, Long> counters = new TreeMap<>();
        List<QueuedEvent> queue = List.of();
        TreeMap<FiredEventKey, FiredEventRecord> firedEvents = new TreeMap<>();
        TreeMap<EventInstanceId, PendingEventChoice> pendingChoices = new TreeMap<>();
        OptionalInt nextGlobalEventTurn = OptionalInt.empty();
        OptionalInt lastExtraordinaryTurn = OptionalInt.empty();
        if (v2) {
            tags.addAll(root.field("tags").texts());
            flags.putAll(intMap(root.field("flags")));
            counters.putAll(longMap(root.field("counters")));
            queue = root.field("event_queue").list(SnapshotReader::queuedEvent);
            for (SnapshotNode entry : root.field("fired_events").elements()) {
                EventId eventId = entry.field("event_id").text(EventId::new);
                EventTarget target = eventTarget(entry.field("target"));
                int count = entry.field("count").intValue();
                int lastTurn = entry.field("last_turn").intValue();
                entry.end();
                FiredEventKey key = entry.build(() -> new FiredEventKey(eventId, target));
                FiredEventRecord record = entry.build(() -> new FiredEventRecord(count, lastTurn));
                if (firedEvents.put(key, record) != null) {
                    throw entry.malformed("duplicate_id");
                }
            }
            pendingChoices = byId(root.field("pending_choices"), SnapshotReader::pendingChoice, PendingEventChoice::id);
            nextGlobalEventTurn = optionalInt(root, "next_global_event_turn");
            lastExtraordinaryTurn = optionalInt(root, "last_extraordinary_turn");
        }
        TreeMap<Long, ConstructionProject> projects = new TreeMap<>();
        if (v4) {
            for (SnapshotNode entry : root.field("projects").elements()) {
                ConstructionProject project = project(entry);
                if (projects.put(project.seq(), project) != null) {
                    throw entry.malformed("duplicate_id");
                }
            }
        }
        root.end();
        List<QueuedEvent> finalQueue = queue;
        TreeMap<EventInstanceId, PendingEventChoice> finalPending = pendingChoices;
        OptionalInt finalNextGlobal = nextGlobalEventTurn;
        OptionalInt finalLastExtraordinary = lastExtraordinaryTurn;
        return root.build(() -> new WorldState(
                WorldState.SCHEMA_VERSION,
                contentHash,
                seed,
                turn,
                nextIdSeq,
                map,
                countries,
                provinces,
                people,
                religions,
                rolls,
                tags,
                flags,
                counters,
                finalQueue,
                firedEvents,
                finalPending,
                finalNextGlobal,
                finalLastExtraordinary,
                projects));
    }

    private static ConstructionProject project(SnapshotNode node) {
        long seq = node.field("seq").longValue();
        CountryId country = node.field("country").text(CountryId::new);
        ProvinceId province = node.field("province").text(ProvinceId::new);
        ProjectKind kind = node.field("kind").enumValue(ProjectKind.class);
        Optional<SnapshotNode> buildingNode = node.optional("building");
        long cost = node.field("cost").longValue();
        int startedTurn = node.field("started_turn").intValue();
        int completesTurn = node.field("completes_turn").intValue();
        boolean delayed = node.field("delayed").booleanValue();
        node.end();
        // Будівля є тоді й лише тоді, коли проєкт — будівництво.
        if ((kind == ProjectKind.BUILD) != buildingNode.isPresent()) {
            throw (buildingNode.isPresent() ? buildingNode.get() : node).malformed("invalid_kind_building");
        }
        BuildingId building = buildingNode.map(n -> n.text(BuildingId::new)).orElse(null);
        return node.build(() -> new ConstructionProject(
                seq, country, province, kind, building, cost, startedTurn, completesTurn, delayed));
    }

    /** Міграція v1–v3 → v4: початкова урбанізація за правилом {@code WorldStates.initialUrbanization}, без будівель. */
    private static void migrateUrbanization(
            TreeMap<CountryId, Country> countries, TreeMap<ProvinceId, Province> provinces) {
        BuildingsDef.Urbanization rule = new BuildingsDef.Urbanization(
                DEFAULT_THRESHOLDS_K,
                DEFAULT_CAPITAL_MIN,
                1,
                List.of(
                        new BuildingsDef.Develop(1, 1),
                        new BuildingsDef.Develop(1, 1),
                        new BuildingsDef.Develop(1, 1),
                        new BuildingsDef.Develop(1, 1)),
                BuildingsDef.Effects.ZERO);
        for (Province province : provinces.values()) {
            province.setUrbanization(WorldStates.initialUrbanization(rule, province, false));
        }
        for (Country country : countries.values()) {
            Province capital = provinces.get(country.capital());
            if (capital != null) {
                capital.setUrbanization(WorldStates.initialUrbanization(rule, capital, true));
            }
        }
    }

    private static void migrateCountriesEconomy(
            TreeMap<CountryId, Country> countries, TreeMap<ProvinceId, Province> provinces) {
        TreeMap<CountryId, Long> populations = new TreeMap<>();
        for (Province province : provinces.values()) {
            province.owner()
                    .ifPresent(owner -> populations.merge(owner, (long) province.populationK(), Math::addExact));
        }
        BudgetAllocation fallbackBudget = new BudgetAllocation(2000, 1000, 1500, 2000, 1500, 500, 1500);
        for (Country country : countries.values()) {
            long popK = populations.getOrDefault(country.id(), 0L);
            long gdp = popK > 0
                    ? Math.max(1L, Math.floorDiv(Math.multiplyExact((long) country.gdpPerCapita(), popK), 1000L))
                    : 0L;
            country.setGdp(gdp);
            country.setStability(50);
            country.setHdiProgress(0);
            country.setInfluence(20);
            country.setLegitimacy(50);
            country.setWarWeariness(0);
            country.setScience(10);
            country.setTreasury(0L);
            country.setBudget(fallbackBudget);
            country.setTaxRateBp(2000);
            country.setEconomicTrend(EconomicTrend.STABILITY, 0);
        }
    }

    private static Country country(SnapshotNode node, boolean v2, boolean v3) {
        CountryId id = node.field("id").text(CountryId::new);
        ControlType control = node.field("control").enumValue(ControlType.class);
        LocalizedName name = name(node.field("name"));
        NameStyleId nameStyle = node.field("name_style").text(NameStyleId::new);
        ProvinceId capital = node.field("capital").text(ProvinceId::new);
        IdeologyId ideology = node.field("ideology").text(IdeologyId::new);
        SubIdeologyId subIdeology = node.field("sub_ideology").text(SubIdeologyId::new);
        ReligionId religion =
                node.optional("religion").map(n -> n.text(ReligionId::new)).orElse(null);
        SnapshotNode developmentNode = node.field("start_development");
        EnumMap<TechBranch, Integer> development = new EnumMap<>(TechBranch.class);
        for (String branch : developmentNode.fieldNames()) {
            SnapshotNode level = developmentNode.field(branch);
            development.put(techBranch(level, branch), level.intValue());
        }
        int gdpPerCapita = node.field("gdp_per_capita").intValue();
        long gdp = v3 ? node.field("gdp").longValue() : 0L;
        int stability = v3 ? node.field("stability").intValue() : 0;
        int hdi = node.field("hdi").intValue();
        int hdiProgress = v3 ? node.field("hdi_progress").intValue() : 0;
        int influence = v3 ? node.field("influence").intValue() : 0;
        int legitimacy = v3 ? node.field("legitimacy").intValue() : 0;
        int warWeariness = v3 ? node.field("war_weariness").intValue() : 0;
        int science = v3 ? node.field("science").intValue() : 0;
        long treasury = v3 ? node.field("treasury").longValue() : 0L;
        BudgetAllocation budget = v3 ? budget(node.field("budget")) : CountryEconomy.EMPTY.budget();
        int taxRateBp = v3 ? node.field("tax_rate_bp").intValue() : 0;
        EconomicTrend economicTrend = v3 ? economicTrend(node.field("economic_trend")) : EconomicTrend.STABILITY;
        int economicTrendSinceTurn =
                v3 ? node.field("economic_trend_since_turn").intValue() : 0;
        int armyShareBp = node.field("army_share_bp").intValue();
        int training = node.field("training").intValue();
        NuclearStatus nuclear = node.field("nuclear").enumValue(NuclearStatus.class);
        int warheads = node.field("warheads").intValue();
        int fateTokens = node.field("fate_tokens").intValue();
        List<Modifier> modifiers = node.field("modifiers").list(SnapshotReader::modifier);
        List<String> tags = node.field("tags").texts();
        TreeMap<String, Integer> flags = v2 ? intMap(node.field("flags")) : new TreeMap<>();
        TreeMap<String, Long> counters = v2 ? longMap(node.field("counters")) : new TreeMap<>();
        List<PersonId> people = node.field("people").list(n -> n.text(PersonId::new));
        CountryOrigin origin = origin(node.field("origin"));
        List<RollRecord> rolls = node.field("generation_rolls").list(n -> roll(n, v2));
        node.end();
        CountryEconomy economy = node.build(() -> new CountryEconomy(
                gdp,
                stability,
                hdiProgress,
                influence,
                legitimacy,
                warWeariness,
                science,
                treasury,
                budget,
                taxRateBp,
                economicTrend,
                economicTrendSinceTurn));
        return node.build(() -> new Country(
                id,
                control,
                name,
                nameStyle,
                capital,
                ideology,
                subIdeology,
                religion,
                development,
                gdpPerCapita,
                hdi,
                armyShareBp,
                training,
                nuclear,
                warheads,
                fateTokens,
                modifiers,
                new TreeSet<>(tags),
                flags,
                counters,
                people,
                origin,
                rolls,
                economy));
    }

    private static BudgetAllocation budget(SnapshotNode node) {
        int army = node.field("army").intValue();
        int defense = node.field("defense").intValue();
        int science = node.field("science").intValue();
        int social = node.field("social").intValue();
        int infrastructure = node.field("infrastructure").intValue();
        int intel = node.field("intel").intValue();
        int reserve = node.field("reserve").intValue();
        node.end();
        return node.build(() -> new BudgetAllocation(army, defense, science, social, infrastructure, intel, reserve));
    }

    private static EconomicTrend economicTrend(SnapshotNode node) {
        String raw = node.text();
        for (EconomicTrend trend : EconomicTrend.values()) {
            if (trend.key().equals(raw)) {
                return trend;
            }
        }
        throw node.malformed("unknown_enum");
    }

    private static TechBranch techBranch(SnapshotNode at, String key) {
        for (TechBranch branch : TechBranch.values()) {
            if (branch.key().equals(key)) {
                return branch;
            }
        }
        throw at.malformed("unknown_field");
    }

    private static CountryOrigin origin(SnapshotNode node) {
        AreaLevelId area = node.field("area").text(AreaLevelId::new);
        PopulationLevelId population = node.field("population").text(PopulationLevelId::new);
        GdpLevelId gdp = node.field("gdp").text(GdpLevelId::new);
        HdiLevelId hdi = node.field("hdi").text(HdiLevelId::new);
        ArmySizeId armySize = node.field("army_size").text(ArmySizeId::new);
        List<CountryOrigin.Backstory> backstory = node.field("backstory").list(entry -> {
            BackstoryFragmentId fragment = entry.field("fragment").text(BackstoryFragmentId::new);
            int year = entry.field("year").intValue();
            entry.end();
            return entry.build(() -> new CountryOrigin.Backstory(fragment, year));
        });
        Optional<CountryId> neighbor = node.optional("backstory_neighbor").map(n -> n.text(CountryId::new));
        List<CountryOrigin.Streak> streaks = node.field("streaks").list(entry -> {
            StreakKind kind = entry.field("kind").enumValue(StreakKind.class);
            StreakRewardId reward = entry.field("reward").text(StreakRewardId::new);
            entry.end();
            return entry.build(() -> new CountryOrigin.Streak(kind, reward));
        });
        PowerCorridor corridor = node.field("corridor").enumValue(PowerCorridor.class);
        int strengthPct = node.field("strength_pct").intValue();
        node.end();
        return node.build(() -> new CountryOrigin(
                area, population, gdp, hdi, armySize, backstory, neighbor, streaks, corridor, strengthPct));
    }

    private static Modifier modifier(SnapshotNode node) {
        String id = node.field("id").text();
        SnapshotNode sourceNode = node.field("source");
        SourceKind sourceKind = sourceNode.field("kind").enumValue(SourceKind.class);
        String refId = sourceNode.field("ref_id").text();
        sourceNode.end();
        ModifierSource source = sourceNode.build(() -> new ModifierSource(sourceKind, refId));
        ModifierTarget target = target(node.field("target"));
        int value = node.field("value").intValue();
        Integer expiresAtTurn =
                node.optional("expires_at_turn").map(SnapshotNode::intValue).orElse(null);
        String descriptionKey = node.field("description_key").text();
        node.end();
        return node.build(() -> new Modifier(id, source, target, value, expiresAtTurn, descriptionKey));
    }

    private static ModifierTarget target(SnapshotNode node) {
        String text = node.text();
        if (text.startsWith(SnapshotWriter.STAT_PREFIX)) {
            String key = text.substring(SnapshotWriter.STAT_PREFIX.length());
            for (Stat stat : Stat.values()) {
                if (SnapshotWriter.key(stat).equals(key)) {
                    return ModifierTarget.stat(stat);
                }
            }
        } else if (text.startsWith(SnapshotWriter.WHEEL_PREFIX)) {
            return node.build(
                    () -> ModifierTarget.wheel(new WheelKind(text.substring(SnapshotWriter.WHEEL_PREFIX.length()))));
        }
        throw node.malformed("unknown_value");
    }

    private static Province province(SnapshotNode node, boolean v2, boolean v4) {
        ProvinceId id = node.field("id").text(ProvinceId::new);
        CountryId owner =
                node.optional("owner").map(n -> n.text(CountryId::new)).orElse(null);
        CountryId controller =
                node.optional("controller").map(n -> n.text(CountryId::new)).orElse(null);
        int populationK = node.field("population_k").intValue();
        List<ResourceId> deposits = node.field("deposits").list(n -> n.text(ResourceId::new));
        List<String> tags = node.field("tags").texts();
        TreeMap<String, Integer> flags = v2 ? intMap(node.field("flags")) : new TreeMap<>();
        TreeMap<String, Long> counters = v2 ? longMap(node.field("counters")) : new TreeMap<>();
        int urbanization = Province.MIN_URBANIZATION;
        TreeSet<BuildingId> buildings = new TreeSet<>();
        if (v4) {
            SnapshotNode urbanizationNode = node.field("urbanization");
            urbanization = urbanizationNode.intValue();
            if (urbanization < Province.MIN_URBANIZATION || urbanization > Province.MAX_URBANIZATION) {
                throw urbanizationNode.malformed("out_of_range");
            }
            for (SnapshotNode building : node.field("buildings").elements()) {
                if (!buildings.add(building.text(BuildingId::new))) {
                    throw building.malformed("duplicate_id");
                }
            }
        }
        node.end();
        int finalUrbanization = urbanization;
        return node.build(() -> new Province(
                id,
                owner,
                controller,
                populationK,
                new TreeSet<>(deposits),
                new TreeSet<>(tags),
                flags,
                counters,
                finalUrbanization,
                buildings));
    }

    private static Person person(SnapshotNode node) {
        PersonId id = node.field("id").text(PersonId::new);
        CountryId country = node.field("country").text(CountryId::new);
        LocalizedName name = name(node.field("name"));
        PersonKind kind = node.field("kind").enumValue(PersonKind.class);
        Sex sex = node.field("sex").enumValue(Sex.class);
        List<TraitId> traits = node.field("traits").list(n -> n.text(TraitId::new));
        int bornTurn = node.field("born_turn").intValue();
        boolean alive = node.field("alive").booleanValue();
        node.end();
        return node.build(() -> new Person(id, country, name, kind, sex, traits, bornTurn, alive));
    }

    private static Religion religion(SnapshotNode node, boolean v2) {
        ReligionId id = node.field("id").text(ReligionId::new);
        ArchetypeId archetype = node.field("archetype").text(ArchetypeId::new);
        List<AspectId> aspects = node.field("aspects").list(n -> n.text(AspectId::new));
        List<DogmaId> dogmas = node.field("dogmas").list(n -> n.text(DogmaId::new));
        ReligionPolityId polity = node.field("polity").text(ReligionPolityId::new);
        FaithFormId faithForm = node.field("faith_form").text(FaithFormId::new);
        Sex figureSex = node.field("figure_sex").enumValue(Sex.class);
        NounPhrase figure = noun(node.field("figure"));
        NounPhrase name = noun(node.field("name"));
        List<String> tags = node.field("tags").texts();
        ProvinceId holyCenter = node.field("holy_center").text(ProvinceId::new);
        TreeMap<String, Integer> flags = v2 ? intMap(node.field("flags")) : new TreeMap<>();
        TreeMap<String, Long> counters = v2 ? longMap(node.field("counters")) : new TreeMap<>();
        node.end();
        return node.build(() -> new Religion(
                id,
                archetype,
                aspects,
                dogmas,
                polity,
                faithForm,
                figureSex,
                figure,
                name,
                new TreeSet<>(tags),
                holyCenter,
                flags,
                counters));
    }

    private static RollRecord roll(SnapshotNode node, boolean v2) {
        RollId id = v2 ? node.optional("id").map(n -> n.text(RollId::new)).orElse(null) : null;
        WheelKind kind = node.field("kind").text(WheelKind::new);
        List<RolledSector> sectors = node.field("sectors").list(sector -> {
            String sectorId = sector.field("id").text();
            int weightBp = sector.field("weight_bp").intValue();
            OutcomeTier tier = sector.field("tier").enumValue(OutcomeTier.class);
            int quality = sector.field("quality").intValue();
            sector.end();
            return new RolledSector(sectorId, weightBp, tier, quality);
        });
        int advantage = node.field("advantage").intValue();
        List<AppliedModifier> modifiers = node.field("modifiers").list(modifier -> {
            String sourceId = modifier.field("source_id").text();
            String descriptionKey = modifier.field("description_key").text();
            int value = modifier.field("value").intValue();
            modifier.end();
            return modifier.build(() -> new AppliedModifier(sourceId, descriptionKey, value));
        });
        String result = node.field("result").text();
        int roll = node.field("roll").intValue();
        int turn = node.field("turn").intValue();
        Season season =
                node.optional("season").map(n -> n.enumValue(Season.class)).orElse(null);
        node.end();
        return node.build(() -> new RollRecord(id, kind, sectors, advantage, modifiers, result, roll, turn, season));
    }

    private static QueuedEvent queuedEvent(SnapshotNode node) {
        int fireTurn = node.field("fire_turn").intValue();
        long seq = node.field("seq").longValue();
        EventId eventId = node.field("event_id").text(EventId::new);
        EventTarget target = eventTarget(node.field("target"));
        TreeMap<String, EventVar> vars = eventVars(node.field("vars"));
        node.end();
        return node.build(() -> new QueuedEvent(fireTurn, seq, eventId, target, vars));
    }

    private static PendingEventChoice pendingChoice(SnapshotNode node) {
        EventInstanceId id = node.field("id").text(EventInstanceId::new);
        EventId eventId = node.field("event_id").text(EventId::new);
        EventTarget target = eventTarget(node.field("target"));
        Optional<CountryId> chooser = node.optional("chooser").map(n -> n.text(CountryId::new));
        int createdTurn = node.field("created_turn").intValue();
        TreeMap<String, EventVar> vars = eventVars(node.field("vars"));
        node.end();
        return node.build(() -> new PendingEventChoice(id, eventId, target, chooser, createdTurn, vars));
    }

    private static EventTarget eventTarget(SnapshotNode node) {
        EventScope scope = node.field("scope").enumValue(EventScope.class);
        Optional<SnapshotNode> idNode = node.optional("id");
        node.end();
        return switch (scope) {
            case WORLD -> {
                if (idNode.isPresent()) {
                    throw idNode.get().malformed("expected_null");
                }
                yield EventTarget.WORLD;
            }
            case COUNTRY -> EventTarget.of(requireTargetId(node, idNode).text(CountryId::new));
            case PROVINCE -> EventTarget.of(requireTargetId(node, idNode).text(ProvinceId::new));
            case RELIGION -> EventTarget.of(requireTargetId(node, idNode).text(ReligionId::new));
        };
    }

    private static SnapshotNode requireTargetId(SnapshotNode parent, Optional<SnapshotNode> idNode) {
        return idNode.orElseThrow(() -> parent.malformed("missing_id"));
    }

    private static TreeMap<String, EventVar> eventVars(SnapshotNode node) {
        TreeMap<String, EventVar> vars = new TreeMap<>();
        for (String name : node.fieldNames()) {
            SnapshotNode entry = node.field(name);
            VarType type = entry.field("type").enumValue(VarType.class);
            SnapshotNode valNode = entry.field("value");
            entry.end();
            EventVar value = switch (type) {
                case COUNTRY -> EventVar.of(valNode.text(CountryId::new));
                case PROVINCE -> EventVar.of(valNode.text(ProvinceId::new));
                case RELIGION -> EventVar.of(valNode.text(ReligionId::new));
                case PERSON -> EventVar.of(valNode.text(PersonId::new));
                case TEXT -> valNode.build(() -> EventVar.of(valNode.text()));
            };
            vars.put(name, value);
        }
        return vars;
    }

    private static TreeMap<String, Integer> intMap(SnapshotNode node) {
        TreeMap<String, Integer> map = new TreeMap<>();
        for (String name : node.fieldNames()) {
            map.put(name, node.field(name).intValue());
        }
        return map;
    }

    private static TreeMap<String, Long> longMap(SnapshotNode node) {
        TreeMap<String, Long> map = new TreeMap<>();
        for (String name : node.fieldNames()) {
            map.put(name, node.field(name).longValue());
        }
        return map;
    }

    private static LocalizedName name(SnapshotNode node) {
        NounPhrase full = noun(node.field("full"));
        NounPhrase shortName = noun(node.field("short"));
        node.end();
        return node.build(() -> new LocalizedName(full, shortName));
    }

    private static NounPhrase noun(SnapshotNode node) {
        GrammaticalGender gender = node.field("gender").enumValue(GrammaticalGender.class);
        List<String> forms = node.field("forms").texts();
        node.end();
        return node.build(() -> new NounPhrase(gender, forms));
    }

    // ---- Допоміжне ----

    private static OptionalInt optionalInt(SnapshotNode node, String field) {
        Optional<SnapshotNode> value = node.optional(field);
        return value.isPresent() ? OptionalInt.of(value.get().intValue()) : OptionalInt.empty();
    }

    /** Масив сутностей у мапу за id; повторний id — помилка, а не мовчазна заміна. */
    private static <K extends Comparable<K>, V> TreeMap<K, V> byId(
            SnapshotNode array, Function<SnapshotNode, V> read, Function<V, K> id) {
        TreeMap<K, V> values = new TreeMap<>();
        for (SnapshotNode element : array.elements()) {
            V value = read.apply(element);
            if (values.put(id.apply(value), value) != null) {
                throw element.malformed("duplicate_id");
            }
        }
        return values;
    }
}
