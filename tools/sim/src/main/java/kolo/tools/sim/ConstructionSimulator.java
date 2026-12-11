package kolo.tools.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.BuildingId;
import kolo.engine.content.BuildingsDef;
import kolo.engine.content.ContentPack;
import kolo.engine.generation.map.WorldSizeInput;
import kolo.engine.generation.world.StartWorld;
import kolo.engine.generation.world.WorldGenerator;
import kolo.engine.generation.world.WorldStates;
import kolo.engine.modifier.Modifiers;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.ConstructionProject;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.GameMap;
import kolo.engine.state.MapTile;
import kolo.engine.state.ProjectKind;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.SeaZoneId;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import kolo.engine.util.Fixed;

/**
 * Симулятор будівництва ({@code construction --seed S --years N}): усі держави щороку роблять один наказ простого
 * детермінованого автобудівельника, а після кожного року перевіряються інваріанти стану.
 *
 * <p>Автобудівельник: розвиток міста у столиці, якщо вистачає коштів; інакше перша дійсна й доступна за ціною будівля
 * (за id провінції, потім за порядком YAML); інакше колонізація першої досяжної вільної провінції.
 */
final class ConstructionSimulator {

    record Result(
            String contentHash,
            ConstructionOptions options,
            int countries,
            long buildingsStarted,
            long developStarted,
            long buildingsCompleted,
            long developCompleted,
            long delays,
            long failures,
            long cancelled,
            long colonizationAttempts,
            long coloniesFounded,
            long ordersFailed,
            long buildingsTotal,
            int urbanizationAvgX100,
            long treasuryTotal,
            List<String> violations) {

        Result {
            Objects.requireNonNull(contentHash, "contentHash");
            Objects.requireNonNull(options, "options");
            violations = List.copyOf(Objects.requireNonNull(violations, "violations"));
        }

        List<String> render() {
            List<String> lines = new ArrayList<>();
            lines.add(SimText.text(
                    "construction.sim.header",
                    options.years(),
                    options.seed(),
                    options.players(),
                    options.npcShare().key(),
                    SimText.text("corridor." + options.corridor().key()),
                    contentHash));
            lines.add(SimText.text("construction.sim.countries", countries));
            lines.add(SimText.text("construction.sim.buildings", buildingsStarted, buildingsCompleted));
            lines.add(SimText.text("construction.sim.develop", developStarted, developCompleted));
            lines.add(SimText.text("construction.sim.problems", delays, failures, cancelled, ordersFailed));
            lines.add(SimText.text("construction.sim.colonies", colonizationAttempts, coloniesFounded));
            lines.add(SimText.text(
                    "construction.sim.summary",
                    buildingsTotal,
                    urbanizationAvgX100 / 100 + "." + String.format("%02d", urbanizationAvgX100 % 100),
                    treasuryTotal));
            lines.add(SimText.text("construction.sim.violations", violations.size()));
            return lines;
        }
    }

    private ConstructionSimulator() {}

    static Result simulate(ContentPack pack, ConstructionOptions options) {
        Objects.requireNonNull(pack, "pack");
        Objects.requireNonNull(options, "options");
        BuildingsDef def = pack.buildings();

        StartWorld startWorld = WorldGenerator.generate(
                Rng.of(options.seed()),
                pack,
                WorldSizeInput.of(options.players(), options.npcShare()),
                options.corridor());
        WorldState state = WorldStates.of(options.seed(), pack, startWorld);
        int countries = state.countries().size();

        long buildingsStarted = 0;
        long developStarted = 0;
        long buildingsCompleted = 0;
        long developCompleted = 0;
        long delays = 0;
        long failures = 0;
        long cancelled = 0;
        long colonizationAttempts = 0;
        long coloniesFounded = 0;
        long ordersFailed = 0;
        List<String> violations = new ArrayList<>();

        for (int i = 0; i < options.years(); i++) {
            int year = WorldState.year(state.turn());
            TurnResult turn = TurnPipeline.resolve(state, pack, autoOrders(state, def));
            for (GameEvent event : turn.events()) {
                String kind = event.data().get("kind");
                String outcome = event.data().get("outcome");
                boolean build = "build".equals(kind);
                switch (event.type()) {
                    case GameEvent.TYPE_CONSTRUCTION_STARTED -> {
                        if (build) {
                            buildingsStarted++;
                        } else {
                            developStarted++;
                        }
                    }
                    case GameEvent.TYPE_CONSTRUCTION_COMPLETED -> {
                        if ("success".equals(outcome) || "overrun".equals(outcome)) {
                            if (build) {
                                buildingsCompleted++;
                            } else {
                                developCompleted++;
                            }
                        } else if ("delay".equals(outcome)) {
                            delays++;
                        } else {
                            failures++;
                        }
                    }
                    case GameEvent.TYPE_CONSTRUCTION_CANCELLED -> cancelled++;
                    case GameEvent.TYPE_COLONIZATION -> {
                        colonizationAttempts++;
                        if ("success".equals(outcome)) {
                            coloniesFounded++;
                        }
                    }
                    case GameEvent.TYPE_ORDER_FAILED -> ordersFailed++;
                    default -> {}
                }
            }
            state = turn.newState();
            checkInvariants(state, def, year, violations);
        }

        long buildingsTotal = 0;
        long urbanizationSum = 0;
        for (Province province : state.provinces().values()) {
            buildingsTotal += province.buildings().size();
            urbanizationSum += province.urbanization();
        }
        int provinceCount = state.provinces().size();
        int urbanizationAvgX100 = provinceCount == 0 ? 0 : (int) (urbanizationSum * 100 / provinceCount);
        long treasuryTotal = 0;
        for (Country country : state.countries().values()) {
            treasuryTotal += country.treasury();
        }

        return new Result(
                pack.hash(),
                options,
                countries,
                buildingsStarted,
                developStarted,
                buildingsCompleted,
                developCompleted,
                delays,
                failures,
                cancelled,
                colonizationAttempts,
                coloniesFounded,
                ordersFailed,
                buildingsTotal,
                urbanizationAvgX100,
                treasuryTotal,
                violations);
    }

    private static Map<CountryId, List<Order>> autoOrders(WorldState state, BuildingsDef def) {
        TreeMap<CountryId, List<Order>> orders = new TreeMap<>();
        TreeMap<CountryId, List<Province>> owned = new TreeMap<>();
        for (Province province : state.provinces().values()) {
            if (province.owner().isPresent() && province.owner().equals(province.controller())) {
                owned.computeIfAbsent(province.owner().get(), k -> new ArrayList<>())
                        .add(province);
            }
        }
        for (Country country : state.countries().values()) {
            List<Province> mine = owned.getOrDefault(country.id(), List.of());
            Order order = developOrder(state, def, country);
            if (order == null) {
                order = buildOrder(state, def, country, mine);
            }
            if (order == null) {
                order = colonizeOrder(state, def, country);
            }
            if (order != null) {
                orders.put(country.id(), List.of(order));
            }
        }
        return orders;
    }

    private static Order developOrder(WorldState state, BuildingsDef def, Country country) {
        Province capital = state.provinces().get(country.capital());
        if (capital == null
                || !capital.owner().equals(Optional.of(country.id()))
                || !capital.controller().equals(Optional.of(country.id()))
                || capital.urbanization() >= Province.MAX_URBANIZATION
                || hasProject(state, capital.id(), ProjectKind.DEVELOP_CITY, null)) {
            return null;
        }
        BuildingsDef.Develop step = def.urbanization().developFrom(capital.urbanization());
        long cost = gdpCost(country.gdp(), step.costGdpBp(), Fixed.BP_SCALE);
        return country.treasury() >= cost ? new Order.DevelopCity(capital.id()) : null;
    }

    private static Order buildOrder(WorldState state, BuildingsDef def, Country country, List<Province> mine) {
        for (Province province : mine) {
            int used = province.buildings().size();
            for (ConstructionProject project : state.projects().values()) {
                if (project.province().equals(province.id()) && project.kind() == ProjectKind.BUILD) {
                    used++;
                }
            }
            if (used >= def.urbanization().slotsPerLevel() * province.urbanization()) {
                continue;
            }
            for (BuildingsDef.BuildingDef building : def.buildings()) {
                if (province.buildings().contains(building.id())
                        || hasProject(state, province.id(), ProjectKind.BUILD, building.id())) {
                    continue;
                }
                if (building.requires() == BuildingsDef.Requirement.DEPOSIT
                        && province.deposits().isEmpty()) {
                    continue;
                }
                if (building.requires() == BuildingsDef.Requirement.COAST
                        && state.map().tile(province.id()).coast().isEmpty()) {
                    continue;
                }
                long cost = gdpCost(country.gdp(), building.costGdpBp(), building.ideologyBp(country.ideology()));
                if (country.treasury() >= cost) {
                    return new Order.Build(province.id(), building.id());
                }
            }
        }
        return null;
    }

    private static Order colonizeOrder(WorldState state, BuildingsDef def, Country country) {
        BuildingsDef.ColonizationDef colonization = def.colonization();
        int stability = Modifiers.effective(country.baseStats(), country.modifiers(), state.turn())
                .stability();
        long cost = gdpCost(country.gdp(), colonization.costGdpBp(), Fixed.BP_SCALE);
        if (stability < colonization.minStability() || country.treasury() < cost) {
            return null;
        }
        GameMap map = state.map();
        TreeSet<ProvinceId> mine = new TreeSet<>();
        TreeSet<SeaZoneId> coast = new TreeSet<>();
        for (Province province : state.provinces().values()) {
            if (province.owner().equals(Optional.of(country.id()))) {
                mine.add(province.id());
                coast.addAll(map.tile(province.id()).coast());
            }
        }
        for (Province province : state.provinces().values()) {
            if (province.owner().isEmpty() && reachable(map, map.tile(province.id()), mine, coast)) {
                return new Order.Colonize(province.id());
            }
        }
        return null;
    }

    private static boolean reachable(GameMap map, MapTile target, TreeSet<ProvinceId> owned, TreeSet<SeaZoneId> coast) {
        for (int neighbor : target.neighbors()) {
            if (map.tile(neighbor).isLand() && owned.contains(ProvinceId.of(neighbor))) {
                return true;
            }
        }
        for (SeaZoneId zone : target.coast()) {
            if (coast.contains(zone)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasProject(WorldState state, ProvinceId province, ProjectKind kind, BuildingId building) {
        for (ConstructionProject project : state.projects().values()) {
            if (project.province().equals(province)
                    && project.kind() == kind
                    && (building == null || building.equals(project.building()))) {
                return true;
            }
        }
        return false;
    }

    private static long gdpCost(long gdp, int costGdpBp, int multiplierBp) {
        return Math.max(1L, Fixed.applyBp(Fixed.applyBp(Math.max(0L, gdp), costGdpBp), multiplierBp));
    }

    private static void checkInvariants(WorldState state, BuildingsDef def, int year, List<String> violations) {
        int slotsPerLevel = def.urbanization().slotsPerLevel();
        for (Province province : state.provinces().values()) {
            if (province.urbanization() < Province.MIN_URBANIZATION
                    || province.urbanization() > Province.MAX_URBANIZATION) {
                violation(violations, year, "urbanization_range", province.id().value());
            }
            if (province.buildings().size() > slotsPerLevel * province.urbanization()) {
                violation(violations, year, "slots_exceeded", province.id().value());
            }
            for (BuildingId building : province.buildings()) {
                if (!def.contains(building)) {
                    violation(
                            violations, year, "unknown_building", province.id().value() + "/" + building.value());
                }
            }
            if (province.owner().isPresent()
                    && !state.countries().containsKey(province.owner().get())) {
                violation(violations, year, "unknown_owner", province.id().value());
            }
        }
        TreeSet<String> seen = new TreeSet<>();
        for (var entry : state.projects().entrySet()) {
            ConstructionProject project = entry.getValue();
            String where = "#" + project.seq() + " " + project.province().value();
            if (entry.getKey() != project.seq()) {
                violation(violations, year, "project_key", where);
            }
            Province province = state.provinces().get(project.province());
            if (province == null || !province.owner().equals(Optional.of(project.country()))) {
                violation(violations, year, "project_owner", where);
            } else if (project.kind() == ProjectKind.DEVELOP_CITY
                    && province.urbanization() >= Province.MAX_URBANIZATION) {
                violation(violations, year, "project_max_urbanization", where);
            }
            if (project.kind() == ProjectKind.BUILD) {
                if (project.building() == null || !def.contains(project.building())) {
                    violation(violations, year, "project_building", where);
                } else if (province != null && province.buildings().contains(project.building())) {
                    violation(violations, year, "project_already_built", where);
                }
            } else if (project.building() != null) {
                violation(violations, year, "project_building", where);
            }
            if (project.completesTurn() < state.turn()) {
                violation(violations, year, "project_overdue", where);
            }
            String key = project.province().value() + "/" + project.kind() + "/" + project.building();
            if (!seen.add(key)) {
                violation(violations, year, "project_duplicate", where);
            }
        }
    }

    private static void violation(List<String> violations, int year, String code, String where) {
        violations.add(SimText.text("construction.sim.violation", year, code, where));
    }
}
