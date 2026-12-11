package kolo.engine.system.construction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.BuildingId;
import kolo.engine.content.BuildingsDef;
import kolo.engine.content.WheelBalanceDef;
import kolo.engine.content.event.EventVisibility;
import kolo.engine.modifier.Modifiers;
import kolo.engine.order.Order;
import kolo.engine.rng.Rng;
import kolo.engine.state.BudgetCategory;
import kolo.engine.state.ConstructionProject;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EventTarget;
import kolo.engine.state.GameMap;
import kolo.engine.state.MapTile;
import kolo.engine.state.ProjectKind;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.RollId;
import kolo.engine.state.SeaZoneId;
import kolo.engine.state.Stat;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnContext;
import kolo.engine.turn.TurnPhase;
import kolo.engine.util.Fixed;
import kolo.engine.wheel.Advantage;
import kolo.engine.wheel.WheelSpin;

/**
 * Фаза будівництва (GD §8, ADR 0058), після фази економіки:
 *
 * <ol>
 *   <li>Скасовує проєкти в провінціях, що більше не належать замовнику (без повернення коштів).
 *   <li>Держава за державою виконує накази {@link Order.Build} і {@link Order.DevelopCity}: перевірка, оплата, старт
 *       проєкту.
 *   <li>Колонізація: власність фіксується на початку кроку (без ланцюгової колонізації за рік); недійсні накази
 *       відкидаються першими; ціль, на яку претендують кілька держав, — {@code contested_target} для всіх; решта
 *       оплачується й крутить колесо колонізації.
 *   <li>Держава за державою крутить колесо будівництва для проєктів, що завершуються цього року, за {@code seq}.
 * </ol>
 *
 * <p>Недійсні накази не кидають винятків, а породжують {@link GameEvent#TYPE_ORDER_FAILED}. Кожна держава має власний
 * потік випадковості на підсистему ({@code construction:<id>}, {@code colonization:<id>}), тож чужі накази не
 * змінюють її кидків.
 */
public final class ConstructionPhase implements TurnPhase {

    static final String ORDER_BUILD = "build";
    static final String ORDER_DEVELOP_CITY = "develop_city";
    static final String ORDER_COLONIZE = "colonize";

    @Override
    public void apply(WorldState draft, TurnContext ctx) {
        BuildingsDef def = ctx.content().buildings();
        WheelBalanceDef wheelBalance = ctx.content().balance().wheel();

        rejectUnknownCountries(draft, ctx);
        cancelLostProjects(draft, ctx);
        for (Country country : draft.countries().values()) {
            for (Order order : ctx.orders().getOrDefault(country.id(), List.of())) {
                if (order instanceof Order.Build build) {
                    startBuild(draft, ctx, def, country, build);
                } else if (order instanceof Order.DevelopCity develop) {
                    startDevelop(draft, ctx, def, country, develop);
                }
            }
        }
        colonize(draft, ctx, def, wheelBalance);
        completeProjects(draft, ctx, def, wheelBalance);
    }

    private static void rejectUnknownCountries(WorldState draft, TurnContext ctx) {
        for (Map.Entry<CountryId, List<Order>> entry : ctx.orders().entrySet()) {
            if (draft.countries().containsKey(entry.getKey())) {
                continue;
            }
            for (Order order : entry.getValue()) {
                String type = orderType(order);
                if (type != null) {
                    orderFailed(ctx, entry.getKey(), type, "unknown_country");
                }
            }
        }
    }

    private static String orderType(Order order) {
        if (order instanceof Order.Build) {
            return ORDER_BUILD;
        }
        if (order instanceof Order.DevelopCity) {
            return ORDER_DEVELOP_CITY;
        }
        if (order instanceof Order.Colonize) {
            return ORDER_COLONIZE;
        }
        return null;
    }

    // Крок 1 (B10).
    private static void cancelLostProjects(WorldState draft, TurnContext ctx) {
        for (ConstructionProject project : new ArrayList<>(draft.projects().values())) {
            Province province = draft.provinces().get(project.province());
            if (province.owner().equals(Optional.of(project.country()))) {
                continue;
            }
            draft.projects().remove(project.seq());
            ctx.addEvent(projectEvent(ctx, GameEvent.TYPE_CONSTRUCTION_CANCELLED, project, null, List.of(), 1));
        }
    }

    // Крок 2 (B3).
    private static void startBuild(
            WorldState draft, TurnContext ctx, BuildingsDef def, Country country, Order.Build order) {
        Province province = draft.provinces().get(order.province());
        String reason = ownershipReason(province, country);
        if (reason == null && !def.contains(order.building())) {
            reason = "unknown_building";
        }
        if (reason == null) {
            BuildingsDef.BuildingDef building = def.building(order.building());
            if (province.buildings().contains(building.id())) {
                reason = "already_built";
            } else if (hasProject(draft, province.id(), ProjectKind.BUILD, building.id())) {
                reason = "in_progress";
            } else if (usedSlots(draft, province) >= slots(def, province)) {
                reason = "no_slot";
            } else if (building.requires() == BuildingsDef.Requirement.DEPOSIT
                    && province.deposits().isEmpty()) {
                reason = "requires_deposit";
            } else if (building.requires() == BuildingsDef.Requirement.COAST
                    && draft.map().tile(province.id()).coast().isEmpty()) {
                reason = "requires_coast";
            } else {
                long cost = buildCost(country, building);
                if (country.treasury() < cost) {
                    reason = "insufficient_funds";
                } else {
                    start(draft, ctx, country, province, ProjectKind.BUILD, building.id(), cost, building.years());
                    return;
                }
            }
        }
        orderFailed(ctx, country.id(), ORDER_BUILD, reason);
    }

    // Крок 2 (B4).
    private static void startDevelop(
            WorldState draft, TurnContext ctx, BuildingsDef def, Country country, Order.DevelopCity order) {
        Province province = draft.provinces().get(order.province());
        String reason = ownershipReason(province, country);
        if (reason == null) {
            if (province.urbanization() >= Province.MAX_URBANIZATION) {
                reason = "max_urbanization";
            } else if (hasProject(draft, province.id(), ProjectKind.DEVELOP_CITY, null)) {
                reason = "in_progress";
            } else {
                BuildingsDef.Develop step = def.urbanization().developFrom(province.urbanization());
                long cost = gdpCost(country.gdp(), step.costGdpBp(), Fixed.BP_SCALE);
                if (country.treasury() < cost) {
                    reason = "insufficient_funds";
                } else {
                    start(draft, ctx, country, province, ProjectKind.DEVELOP_CITY, null, cost, step.years());
                    return;
                }
            }
        }
        orderFailed(ctx, country.id(), ORDER_DEVELOP_CITY, reason);
    }

    /** Причина відмови за власністю провінції; {@code null} — провінція наша й не окупована. */
    private static String ownershipReason(Province province, Country country) {
        if (province == null) {
            return "unknown_province";
        }
        if (!province.owner().equals(Optional.of(country.id()))) {
            return "not_owner";
        }
        if (!province.controller().equals(Optional.of(country.id()))) {
            return "occupied";
        }
        return null;
    }

    private static boolean hasProject(WorldState draft, ProvinceId province, ProjectKind kind, BuildingId building) {
        for (ConstructionProject project : draft.projects().values()) {
            if (project.province().equals(province)
                    && project.kind() == kind
                    && (building == null || building.equals(project.building()))) {
                return true;
            }
        }
        return false;
    }

    /** Зайняті слоти: збудовані будівлі й будівлі в процесі (розвиток міста слота не займає). */
    static int usedSlots(WorldState draft, Province province) {
        int used = province.buildings().size();
        for (ConstructionProject project : draft.projects().values()) {
            if (project.province().equals(province.id()) && project.kind() == ProjectKind.BUILD) {
                used++;
            }
        }
        return used;
    }

    static int slots(BuildingsDef def, Province province) {
        return def.urbanization().slotsPerLevel() * province.urbanization();
    }

    /** Вартість будівлі для держави: частка ВВП з множником ідеології, не менше 1. */
    static long buildCost(Country country, BuildingsDef.BuildingDef building) {
        return gdpCost(country.gdp(), building.costGdpBp(), building.ideologyBp(country.ideology()));
    }

    static long gdpCost(long gdp, int costGdpBp, int multiplierBp) {
        return Math.max(1L, Fixed.applyBp(Fixed.applyBp(Math.max(0L, gdp), costGdpBp), multiplierBp));
    }

    private static void start(
            WorldState draft,
            TurnContext ctx,
            Country country,
            Province province,
            ProjectKind kind,
            BuildingId building,
            long cost,
            int years) {
        country.setTreasury(country.treasury() - cost);
        ConstructionProject project = new ConstructionProject(
                ctx.nextSeq(),
                country.id(),
                province.id(),
                kind,
                building,
                cost,
                ctx.turn(),
                ctx.turn() + years,
                false);
        draft.projects().put(project.seq(), project);
        ctx.addEvent(projectEvent(ctx, GameEvent.TYPE_CONSTRUCTION_STARTED, project, null, List.of(), 1));
    }

    // Крок 3 (B7, B8).
    private static void colonize(WorldState draft, TurnContext ctx, BuildingsDef def, WheelBalanceDef wheelBalance) {
        BuildingsDef.ColonizationDef colonization = def.colonization();
        GameMap map = draft.map();
        TreeMap<CountryId, TreeSet<ProvinceId>> owned = new TreeMap<>();
        for (Province province : draft.provinces().values()) {
            province.owner()
                    .ifPresent(
                            o -> owned.computeIfAbsent(o, k -> new TreeSet<>()).add(province.id()));
        }

        // Дійсні накази держави в порядку подання й претенденти на кожну ціль.
        TreeMap<CountryId, List<ColonyClaim>> valid = new TreeMap<>();
        TreeMap<ProvinceId, TreeSet<CountryId>> claimants = new TreeMap<>();
        for (Country country : draft.countries().values()) {
            TreeSet<ProvinceId> mine = owned.getOrDefault(country.id(), new TreeSet<>());
            TreeSet<SeaZoneId> coast = coastOf(map, mine);
            int stability = Modifiers.effective(country.baseStats(), country.modifiers(), ctx.turn())
                    .stability();
            long cost = gdpCost(country.gdp(), colonization.costGdpBp(), Fixed.BP_SCALE);
            List<ColonyClaim> claims = new ArrayList<>();
            for (Order order : ctx.orders().getOrDefault(country.id(), List.of())) {
                if (!(order instanceof Order.Colonize colonize)) {
                    continue;
                }
                ProvinceId target = colonize.province();
                String reason = null;
                if (target.number() < 0 || target.number() >= map.tiles().size()) {
                    reason = "unknown_province";
                } else if (!draft.provinces().containsKey(target)) {
                    reason = "not_land";
                } else if (draft.provinces().get(target).owner().isPresent()) {
                    reason = "not_unclaimed";
                } else if (!reachable(map, map.tile(target), mine, coast)) {
                    reason = "not_reachable";
                } else if (stability < colonization.minStability()) {
                    reason = "low_stability";
                } else if (claims.stream().anyMatch(claim -> claim.target().equals(target))) {
                    reason = "duplicate_order";
                } else if (country.treasury() < cost) {
                    // Без резервування: інакше спірна ціль блокує кошти на подальші накази. Але держава без
                    // грошей навіть на одну колонію не стає претендентом і не блокує чужі накази.
                    reason = "insufficient_funds";
                }
                if (reason != null) {
                    orderFailed(ctx, country.id(), ORDER_COLONIZE, reason);
                    continue;
                }
                claims.add(new ColonyClaim(target, cost));
                claimants.computeIfAbsent(target, k -> new TreeSet<>()).add(country.id());
            }
            valid.put(country.id(), claims);
        }

        for (Map.Entry<CountryId, List<ColonyClaim>> entry : valid.entrySet()) {
            Country country = draft.countries().get(entry.getKey());
            Rng rng = null;
            for (ColonyClaim claim : entry.getValue()) {
                if (claimants.get(claim.target()).size() > 1) {
                    orderFailed(ctx, country.id(), ORDER_COLONIZE, "contested_target");
                    continue;
                }
                if (country.treasury() < claim.cost()) {
                    orderFailed(ctx, country.id(), ORDER_COLONIZE, "insufficient_funds");
                    continue;
                }
                if (rng == null) {
                    rng = ctx.rng().fork("colonization:" + country.id().value());
                }
                resolveColony(draft, ctx, colonization, wheelBalance, country, claim, rng);
            }
        }
    }

    private record ColonyClaim(ProvinceId target, long cost) {}

    private static TreeSet<SeaZoneId> coastOf(GameMap map, TreeSet<ProvinceId> provinces) {
        TreeSet<SeaZoneId> zones = new TreeSet<>();
        for (ProvinceId province : provinces) {
            zones.addAll(map.tile(province).coast());
        }
        return zones;
    }

    /** Сусід по суходолу з власною провінцією або спільна морська зона з власним узбережжям. */
    private static boolean reachable(
            GameMap map, MapTile target, TreeSet<ProvinceId> owned, TreeSet<SeaZoneId> ownedCoast) {
        for (int neighbor : target.neighbors()) {
            if (map.tile(neighbor).isLand() && owned.contains(ProvinceId.of(neighbor))) {
                return true;
            }
        }
        for (SeaZoneId zone : target.coast()) {
            if (ownedCoast.contains(zone)) {
                return true;
            }
        }
        return false;
    }

    private static void resolveColony(
            WorldState draft,
            TurnContext ctx,
            BuildingsDef.ColonizationDef colonization,
            WheelBalanceDef wheelBalance,
            Country country,
            ColonyClaim claim,
            Rng rng) {
        country.setTreasury(country.treasury() - claim.cost());
        int stability = Modifiers.effective(country.baseStats(), country.modifiers(), ctx.turn())
                .stability();
        Advantage advantage = ColonizationWheel.advantage(colonization, stability, country.modifiers(), ctx.turn());
        WheelSpin<ColonizationWheel.Outcome> spin =
                ColonizationWheel.spin(rng, colonization, wheelBalance, advantage, ctx.turn());
        RollId rollId = ctx.recordRoll(spin.record());
        ColonizationWheel.Outcome outcome = spin.outcome().value();
        switch (outcome) {
            case SUCCESS -> {
                Province province = draft.provinces().get(claim.target());
                province.setOwner(country.id());
                province.setController(country.id());
            }
            case RESISTANCE -> country.addStat(Stat.STABILITY, -colonization.resistanceStability());
            case SCANDAL -> {
                country.addStat(Stat.INFLUENCE, -colonization.scandalInfluence());
                country.addStat(Stat.LEGITIMACY, -colonization.scandalLegitimacy());
            }
            case FAILURE -> {}
        }
        TreeMap<String, String> data = new TreeMap<>();
        data.put("country_id", country.id().value());
        data.put("province_id", claim.target().value());
        data.put("outcome", outcome.key());
        data.put("cost", Long.toString(claim.cost()));
        ctx.addEvent(new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                GameEvent.TYPE_COLONIZATION,
                EventVisibility.PUBLIC,
                List.of(country.id()),
                Optional.of(new EventTarget.Province(claim.target())),
                data,
                List.of(rollId),
                2,
                List.of("construction", "colonization")));
    }

    // Крок 4 (B5, B6).
    private static void completeProjects(
            WorldState draft, TurnContext ctx, BuildingsDef def, WheelBalanceDef wheelBalance) {
        BuildingsDef.ConstructionWheelDef wheel = def.constructionWheel();
        for (Country country : draft.countries().values()) {
            Rng rng = null;
            for (ConstructionProject project : new ArrayList<>(draft.projects().values())) {
                if (!project.country().equals(country.id()) || project.completesTurn() != ctx.turn()) {
                    continue;
                }
                if (rng == null) {
                    rng = ctx.rng().fork("construction:" + country.id().value());
                }
                Province province = draft.provinces().get(project.province());
                int stability = Modifiers.effective(country.baseStats(), country.modifiers(), ctx.turn())
                        .stability();
                Advantage advantage = ConstructionWheel.advantage(
                        wheel,
                        stability,
                        province.urbanization(),
                        country.budget().bp(BudgetCategory.INFRASTRUCTURE),
                        country.modifiers(),
                        ctx.turn());
                WheelSpin<ConstructionWheel.Outcome> spin =
                        ConstructionWheel.spin(rng, wheel, wheelBalance, advantage, ctx.turn());
                RollId rollId = ctx.recordRoll(spin.record());
                ConstructionWheel.Outcome result = resolve(spin.outcome().value(), project, country, wheel);
                switch (result) {
                    case SUCCESS, OVERRUN -> {
                        draft.projects().remove(project.seq());
                        if (project.kind() == ProjectKind.BUILD) {
                            province.buildings().add(project.building());
                        } else {
                            province.setUrbanization(province.urbanization() + 1);
                        }
                    }
                    case DELAY -> draft.projects().put(project.seq(), project.delayedBy(1));
                    case FAILURE -> draft.projects().remove(project.seq());
                }
                ctx.addEvent(
                        projectEvent(ctx, GameEvent.TYPE_CONSTRUCTION_COMPLETED, project, result, List.of(rollId), 2));
            }
        }
    }

    /**
     * Наслідок сектора з урахуванням скарбниці й попередньої затримки: перевитрату сплачено → {@code OVERRUN}
     * (завершено); не по кишені → затримка, а для вже затриманого проєкту — провал; повторна затримка → успіх.
     */
    private static ConstructionWheel.Outcome resolve(
            ConstructionWheel.Outcome rolled,
            ConstructionProject project,
            Country country,
            BuildingsDef.ConstructionWheelDef wheel) {
        return switch (rolled) {
            case SUCCESS, FAILURE -> rolled;
            case DELAY -> project.delayed() ? ConstructionWheel.Outcome.SUCCESS : ConstructionWheel.Outcome.DELAY;
            case OVERRUN -> {
                long extra = overrunCost(project, wheel);
                if (country.treasury() >= extra) {
                    country.setTreasury(country.treasury() - extra);
                    yield ConstructionWheel.Outcome.OVERRUN;
                }
                yield project.delayed() ? ConstructionWheel.Outcome.FAILURE : ConstructionWheel.Outcome.DELAY;
            }
        };
    }

    static long overrunCost(ConstructionProject project, BuildingsDef.ConstructionWheelDef wheel) {
        return Math.max(1L, Fixed.applyBp(project.cost(), wheel.overrunBp()));
    }

    private static GameEvent projectEvent(
            TurnContext ctx,
            String type,
            ConstructionProject project,
            ConstructionWheel.Outcome outcome,
            List<RollId> rollIds,
            int importance) {
        TreeMap<String, String> data = new TreeMap<>();
        data.put("country_id", project.country().value());
        data.put("province_id", project.province().value());
        data.put("kind", project.kind().name().toLowerCase(Locale.ROOT));
        project.buildingId().ifPresent(building -> data.put("building_id", building.value()));
        data.put("cost", Long.toString(project.cost()));
        if (outcome != null) {
            data.put("outcome", outcome.key());
        }
        return new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                type,
                EventVisibility.PUBLIC,
                List.of(project.country()),
                Optional.of(new EventTarget.Province(project.province())),
                data,
                rollIds,
                importance,
                List.of("construction"));
    }

    private static void orderFailed(TurnContext ctx, CountryId countryId, String orderType, String reason) {
        TreeMap<String, String> data = new TreeMap<>();
        data.put("order_type", orderType);
        data.put("reason", reason);
        ctx.addEvent(new GameEvent(
                ctx.nextEventId(),
                ctx.turn(),
                null,
                GameEvent.TYPE_ORDER_FAILED,
                EventVisibility.SECRET,
                List.of(countryId),
                Optional.of(new EventTarget.Country(countryId)),
                data,
                List.of(),
                1,
                List.of("order_failed")));
    }
}
