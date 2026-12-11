package kolo.engine.system.construction;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.BuildingId;
import kolo.engine.content.ContentPack;
import kolo.engine.generation.name.TestNames;
import kolo.engine.state.ConstructionProject;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.EconomicTrend;
import kolo.engine.state.GameMap;
import kolo.engine.state.MapTile;
import kolo.engine.state.ProjectKind;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.SeaZoneId;
import kolo.engine.state.SeaZoneState;
import kolo.engine.state.TestWorldStates;
import kolo.engine.state.WorldState;

/** Світи для тестів будівництва на основі {@link TestWorldStates}. */
final class ConstructionTestWorlds {

    static final ContentPack PACK = TestNames.pack(5);
    static final BuildingId MARKET = new BuildingId("market");
    static final BuildingId MINE = new BuildingId("mine");
    static final BuildingId PORT = new BuildingId("trade_port");
    /** Суходіл, що з'являється на місці озера у {@link #withFarLand}. */
    static final ProvinceId FAR = ProvinceId.of(4);

    private ConstructionTestWorlds() {}

    /** Базовий світ: багаті стабільні держави, урбанізація 1. */
    static WorldState state(long seed) {
        WorldState base = TestWorldStates.state();
        WorldState state = new WorldState(
                base.schemaVersion(),
                base.contentHash(),
                seed,
                0,
                base.nextIdSeq(),
                base.map(),
                base.countries(),
                base.provinces(),
                base.people(),
                base.religions(),
                base.generationRolls());
        for (Country country : state.countries().values()) {
            country.setGdp(10_000L);
            country.setStability(60);
            country.setHdi(50);
            country.setInfluence(30);
            country.setLegitimacy(60);
            country.setTreasury(100_000L);
            country.setBudget(PACK.economy().defaultBudget());
            country.setTaxRateBp(2000);
            country.setEconomicTrend(EconomicTrend.STABILITY, 0);
        }
        return state;
    }

    static WorldState state() {
        return state(1970L);
    }

    /** Без доходу й без грошей: жоден наказ не по кишені, а перевитрату не сплатити. */
    static void broke(Country country) {
        country.setTreasury(0);
        country.setTaxRateBp(0);
    }

    /** Той самий світ, але столиця першої держави виходить до моря {@code sea_0}: нічийна земля досяжна морем. */
    static WorldState withFirstCoast(WorldState state) {
        List<MapTile> tiles = new ArrayList<>(state.map().tiles());
        tiles.set(0, TestWorldStates.land(0, List.of(1), List.of(SeaZoneId.of(0))));
        return withMap(
                state,
                new GameMap(
                        state.map().width(),
                        state.map().height(),
                        tiles,
                        state.map().seaZones()),
                null);
    }

    /** Той самий світ, але озеро стає нічийним суходолом {@link #FAR}, сусіднім лише з нічийною {@code prv_2}. */
    static WorldState withFarLand(WorldState state) {
        List<MapTile> tiles = new ArrayList<>(state.map().tiles());
        tiles.set(2, TestWorldStates.land(2, List.of(1, 3, 4), List.of(SeaZoneId.of(0))));
        tiles.set(4, TestWorldStates.land(4, List.of(2), List.of()));
        GameMap map = new GameMap(
                state.map().width(),
                state.map().height(),
                tiles,
                List.of(new SeaZoneState(SeaZoneId.of(0), List.of(3), List.of())));
        return withMap(state, map, new Province(FAR, null, null, 0, new TreeSet<>(), new TreeSet<>()));
    }

    /** Той самий світ, але {@link #FAR} виходить до {@code sea_0} і досяжна морем для першої держави. */
    static WorldState withSecondReachableUnclaimed(WorldState state) {
        WorldState coastal = withFirstCoast(state);
        List<MapTile> tiles = new ArrayList<>(coastal.map().tiles());
        tiles.set(2, TestWorldStates.land(2, List.of(1, 3, 4), List.of(SeaZoneId.of(0))));
        tiles.set(4, TestWorldStates.land(4, List.of(2), List.of(SeaZoneId.of(0))));
        GameMap map = new GameMap(
                coastal.map().width(),
                coastal.map().height(),
                tiles,
                coastal.map().seaZones());
        return withMap(coastal, map, new Province(FAR, null, null, 0, new TreeSet<>(), new TreeSet<>()));
    }

    private static WorldState withMap(WorldState state, GameMap map, Province extra) {
        TreeMap<ProvinceId, Province> provinces = new TreeMap<>(state.provinces());
        if (extra != null) {
            provinces.put(extra.id(), extra);
        }
        return new WorldState(
                state.schemaVersion(),
                state.contentHash(),
                state.seed(),
                state.turn(),
                state.nextIdSeq(),
                map,
                state.countries(),
                provinces,
                state.people(),
                state.religions(),
                state.generationRolls());
    }

    /** Додає проєкт із номером зі спільного лічильника. */
    static ConstructionProject addProject(
            WorldState state,
            CountryId country,
            ProvinceId province,
            ProjectKind kind,
            BuildingId building,
            int completesTurn,
            boolean delayed) {
        ConstructionProject project = new ConstructionProject(
                state.takeId(), country, province, kind, building, 100, 0, completesTurn, delayed);
        state.projects().put(project.seq(), project);
        return project;
    }
}
