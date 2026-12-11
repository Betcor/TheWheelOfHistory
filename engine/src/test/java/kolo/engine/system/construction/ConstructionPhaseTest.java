package kolo.engine.system.construction;

import static kolo.engine.state.TestWorldStates.FIRST;
import static kolo.engine.state.TestWorldStates.FIRST_CAPITAL;
import static kolo.engine.state.TestWorldStates.SECOND;
import static kolo.engine.state.TestWorldStates.SECOND_CAPITAL;
import static kolo.engine.state.TestWorldStates.UNCLAIMED;
import static kolo.engine.system.construction.ConstructionTestWorlds.FAR;
import static kolo.engine.system.construction.ConstructionTestWorlds.MARKET;
import static kolo.engine.system.construction.ConstructionTestWorlds.MINE;
import static kolo.engine.system.construction.ConstructionTestWorlds.PACK;
import static kolo.engine.system.construction.ConstructionTestWorlds.PORT;
import static kolo.engine.system.construction.ConstructionTestWorlds.addProject;
import static kolo.engine.system.construction.ConstructionTestWorlds.broke;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import kolo.engine.content.BuildingId;
import kolo.engine.order.Order;
import kolo.engine.state.ConstructionProject;
import kolo.engine.state.Country;
import kolo.engine.state.CountryId;
import kolo.engine.state.ProjectKind;
import kolo.engine.state.Province;
import kolo.engine.state.ProvinceId;
import kolo.engine.state.WorldInvariants;
import kolo.engine.state.WorldState;
import kolo.engine.turn.GameEvent;
import kolo.engine.turn.TurnPipeline;
import kolo.engine.turn.TurnResult;
import kolo.engine.wheel.RollRecord;
import org.junit.jupiter.api.Test;

class ConstructionPhaseTest {

    private static final int SEEDS = 300;

    @Test
    void buildStartsProjectPaysCostAndUsesSlot() {
        WorldState state = ConstructionTestWorlds.state();
        TurnResult baseline = TurnPipeline.resolve(state, PACK);
        TurnResult result = resolve(state, FIRST, new Order.Build(FIRST_CAPITAL, MARKET));

        GameEvent started = single(result, GameEvent.TYPE_CONSTRUCTION_STARTED);
        long cost = Long.parseLong(started.data().get("cost"));
        assertThat(started.data())
                .containsEntry("country_id", FIRST.value())
                .containsEntry("province_id", FIRST_CAPITAL.value())
                .containsEntry("kind", "build")
                .containsEntry("building_id", "market");
        assertThat(cost).isEqualTo(ConstructionPhase.gdpCost(gdpAfterEconomy(result), 100, 10_000));
        assertThat(treasury(result, FIRST)).isEqualTo(treasury(baseline, FIRST) - cost);
        ConstructionProject project =
                result.newState().projects().values().iterator().next();
        assertThat(project.kind()).isEqualTo(ProjectKind.BUILD);
        assertThat(project.building()).isEqualTo(MARKET);
        assertThat(project.startedTurn()).isZero();
        assertThat(project.completesTurn()).isEqualTo(1);
        assertThat(project.cost()).isEqualTo(cost);
        assertThat(ConstructionPhase.usedSlots(
                        result.newState(), result.newState().provinces().get(FIRST_CAPITAL)))
                .isEqualTo(1);
    }

    @Test
    void developCityStartsProjectWithLevelCost() {
        WorldState state = ConstructionTestWorlds.state();
        state.provinces().get(FIRST_CAPITAL).setUrbanization(3);
        TurnResult result = resolve(state, FIRST, new Order.DevelopCity(FIRST_CAPITAL));

        GameEvent started = single(result, GameEvent.TYPE_CONSTRUCTION_STARTED);
        assertThat(started.data()).containsEntry("kind", "develop_city").doesNotContainKey("building_id");
        ConstructionProject project =
                result.newState().projects().values().iterator().next();
        // Рівень 3 → 4: develop[2] = 400 bp, 4 роки.
        assertThat(project.completesTurn()).isEqualTo(4);
        assertThat(project.cost()).isEqualTo(ConstructionPhase.gdpCost(gdpAfterEconomy(result), 400, 10_000));
        // Розвиток міста слота не займає.
        assertThat(ConstructionPhase.usedSlots(
                        result.newState(), result.newState().provinces().get(FIRST_CAPITAL)))
                .isZero();
    }

    @Test
    void costAppliesIdeologyMultiplierAndIsAtLeastOne() {
        Country country = ConstructionTestWorlds.state().countries().get(FIRST);
        var cheap = new kolo.engine.content.BuildingsDef.BuildingDef(
                MARKET,
                "economy",
                1000,
                1,
                kolo.engine.content.BuildingsDef.Requirement.NONE,
                new TreeMap<>(Map.of(country.ideology(), 5000)),
                kolo.engine.content.BuildingsDef.Effects.ZERO);
        // 10 000 × 10 % × 50 %.
        assertThat(ConstructionPhase.buildCost(country, cheap)).isEqualTo(500);
        assertThat(ConstructionPhase.gdpCost(0, 100, 10_000)).isEqualTo(1);
        assertThat(ConstructionPhase.gdpCost(50, 1, 10_000)).isEqualTo(1);
    }

    @Test
    void invalidBuildAndDevelopOrdersFailWithReasons() {
        assertReasons(
                ConstructionTestWorlds.state(),
                FIRST,
                List.of(
                        new Order.Build(SECOND_CAPITAL, MARKET),
                        new Order.Build(ProvinceId.of(3), MARKET),
                        new Order.Build(FIRST_CAPITAL, new BuildingId("factory")),
                        new Order.DevelopCity(SECOND_CAPITAL),
                        new Order.DevelopCity(ProvinceId.of(40))),
                "not_owner",
                "unknown_province",
                "unknown_building",
                "not_owner",
                "unknown_province");

        WorldState occupied = ConstructionTestWorlds.state();
        occupied.provinces().get(FIRST_CAPITAL).setController(SECOND);
        assertReasons(
                occupied,
                FIRST,
                List.of(new Order.Build(FIRST_CAPITAL, MARKET), new Order.DevelopCity(FIRST_CAPITAL)),
                "occupied",
                "occupied");

        WorldState built = ConstructionTestWorlds.state();
        built.provinces().get(FIRST_CAPITAL).buildings().add(MARKET);
        assertReasons(
                built,
                FIRST,
                List.of(
                        new Order.Build(FIRST_CAPITAL, MARKET),
                        new Order.Build(FIRST_CAPITAL, MINE),
                        new Order.Build(FIRST_CAPITAL, MINE),
                        new Order.Build(FIRST_CAPITAL, PORT)),
                "already_built",
                "in_progress",
                "no_slot");

        WorldState requirements = ConstructionTestWorlds.state();
        requirements.provinces().get(FIRST_CAPITAL).deposits().clear();
        requirements.provinces().get(FIRST_CAPITAL).setUrbanization(2);
        assertReasons(
                requirements,
                FIRST,
                List.of(new Order.Build(FIRST_CAPITAL, MINE), new Order.Build(FIRST_CAPITAL, PORT)),
                "requires_deposit",
                "requires_coast");

        WorldState poor = ConstructionTestWorlds.state();
        broke(poor.countries().get(FIRST));
        assertReasons(
                poor,
                FIRST,
                List.of(new Order.Build(FIRST_CAPITAL, MARKET), new Order.DevelopCity(FIRST_CAPITAL)),
                "insufficient_funds",
                "insufficient_funds");

        WorldState max = ConstructionTestWorlds.state();
        max.provinces().get(FIRST_CAPITAL).setUrbanization(Province.MAX_URBANIZATION);
        assertReasons(max, FIRST, List.of(new Order.DevelopCity(FIRST_CAPITAL)), "max_urbanization");

        assertReasons(
                ConstructionTestWorlds.state(),
                FIRST,
                List.of(new Order.DevelopCity(FIRST_CAPITAL), new Order.DevelopCity(FIRST_CAPITAL)),
                "in_progress");

        assertReasons(
                ConstructionTestWorlds.state(),
                CountryId.of(99),
                List.of(new Order.Build(FIRST_CAPITAL, MARKET), new Order.Colonize(UNCLAIMED)),
                "unknown_country",
                "unknown_country");
    }

    @Test
    void invalidColonizationOrdersFailWithReasons() {
        assertReasons(
                ConstructionTestWorlds.state(),
                FIRST,
                List.of(
                        new Order.Colonize(ProvinceId.of(40)),
                        new Order.Colonize(ProvinceId.of(3)),
                        new Order.Colonize(SECOND_CAPITAL),
                        new Order.Colonize(UNCLAIMED)),
                "unknown_province",
                "not_land",
                "not_unclaimed",
                "not_reachable");

        WorldState unstable = ConstructionTestWorlds.state();
        unstable.countries().get(SECOND).setStability(20);
        assertReasons(unstable, SECOND, List.of(new Order.Colonize(UNCLAIMED)), "low_stability");

        WorldState poor = ConstructionTestWorlds.state();
        broke(poor.countries().get(SECOND));
        assertReasons(poor, SECOND, List.of(new Order.Colonize(UNCLAIMED)), "insufficient_funds");

        TurnResult duplicate = assertReasons(
                ConstructionTestWorlds.state(),
                SECOND,
                List.of(new Order.Colonize(UNCLAIMED), new Order.Colonize(UNCLAIMED)),
                "duplicate_order");
        assertThat(events(duplicate, GameEvent.TYPE_COLONIZATION)).hasSize(1);
    }

    @Test
    void colonizationOutcomesApplyTheirEffects() {
        TreeSet<String> seen = new TreeSet<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            WorldState state = ConstructionTestWorlds.state(seed);
            TurnResult baseline = TurnPipeline.resolve(state, PACK);
            TurnResult result = resolve(state, SECOND, new Order.Colonize(UNCLAIMED));
            GameEvent event = single(result, GameEvent.TYPE_COLONIZATION);
            String outcome = event.data().get("outcome");
            seen.add(outcome);
            Country before = baseline.newState().countries().get(SECOND);
            Country after = result.newState().countries().get(SECOND);
            long cost = Long.parseLong(event.data().get("cost"));
            assertThat(after.treasury()).isEqualTo(before.treasury() - cost);
            assertThat(event.rollIds()).hasSize(1);
            Province target = result.newState().provinces().get(UNCLAIMED);
            var def = PACK.buildings().colonization();
            switch (outcome) {
                case "success" -> {
                    assertThat(target.owner()).contains(SECOND);
                    assertThat(target.controller()).contains(SECOND);
                }
                case "resistance" -> {
                    assertThat(target.owner()).isEmpty();
                    assertThat(after.stability()).isEqualTo(before.stability() - def.resistanceStability());
                }
                case "scandal" -> {
                    assertThat(target.owner()).isEmpty();
                    assertThat(after.influence()).isEqualTo(before.influence() - def.scandalInfluence());
                    assertThat(after.legitimacy()).isEqualTo(before.legitimacy() - def.scandalLegitimacy());
                }
                case "failure" -> {
                    assertThat(target.owner()).isEmpty();
                    assertThat(after).isEqualTo(withTreasury(before, after.treasury()));
                }
                default -> throw new AssertionError(outcome);
            }
        }
        assertThat(seen).containsExactlyInAnyOrder("success", "resistance", "failure", "scandal");
    }

    @Test
    void contestedTargetFailsForAllAndChargesNothing() {
        WorldState state = ConstructionTestWorlds.withFirstCoast(ConstructionTestWorlds.state());
        TurnResult baseline = TurnPipeline.resolve(state, PACK);
        TurnResult result = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(
                        FIRST, List.of(new Order.Colonize(UNCLAIMED)),
                        SECOND, List.of(new Order.Colonize(UNCLAIMED))));

        assertThat(events(result, GameEvent.TYPE_COLONIZATION)).isEmpty();
        assertThat(reasons(result)).containsExactly("contested_target", "contested_target");
        assertThat(treasury(result, FIRST)).isEqualTo(treasury(baseline, FIRST));
        assertThat(treasury(result, SECOND)).isEqualTo(treasury(baseline, SECOND));
        assertThat(result.newState().provinces().get(UNCLAIMED).owner()).isEmpty();
    }

    @Test
    void invalidOrderDoesNotBlockAValidClaim() {
        WorldState state = ConstructionTestWorlds.withFirstCoast(ConstructionTestWorlds.state());
        state.countries().get(SECOND).setStability(10);
        TurnResult result = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(
                        FIRST, List.of(new Order.Colonize(UNCLAIMED)),
                        SECOND, List.of(new Order.Colonize(UNCLAIMED))));

        assertThat(reasons(result)).containsExactly("low_stability");
        assertThat(single(result, GameEvent.TYPE_COLONIZATION).actors()).containsExactly(FIRST);
    }

    @Test
    void noChainColonizationWithinOneYear() {
        for (long seed = 0; seed < 40; seed++) {
            WorldState state = ConstructionTestWorlds.withFarLand(ConstructionTestWorlds.state(seed));
            TurnResult result = TurnPipeline.resolve(
                    state, PACK, Map.of(SECOND, List.of(new Order.Colonize(UNCLAIMED), new Order.Colonize(FAR))));
            assertThat(reasons(result)).containsExactly("not_reachable");
            assertThat(result.newState().provinces().get(FAR).owner()).isEmpty();
        }
    }

    @Test
    void twoColonizeOrdersCannotSpendTheSameFunds() {
        WorldState state = ConstructionTestWorlds.withSecondReachableUnclaimed(ConstructionTestWorlds.state());
        state.countries().get(FIRST).setTaxRateBp(0);
        TurnResult probe = TurnPipeline.resolve(state, PACK);
        long cost = ConstructionPhase.gdpCost(
                gdpAfterEconomy(probe), PACK.buildings().colonization().costGdpBp(), 10_000);
        long netIncome = treasury(probe, FIRST) - state.countries().get(FIRST).treasury();
        state.countries().get(FIRST).setTreasury(cost - netIncome);

        TurnResult baseline = TurnPipeline.resolve(state, PACK);
        TurnResult result = assertReasons(
                state, FIRST, List.of(new Order.Colonize(UNCLAIMED), new Order.Colonize(FAR)), "insufficient_funds");
        assertThat(events(result, GameEvent.TYPE_COLONIZATION)).hasSize(1);
        assertThat(treasury(result, FIRST)).isEqualTo(treasury(baseline, FIRST) - cost);
    }

    @Test
    void contestedClaimDoesNotLockFundsForLaterOrders() {
        WorldState state = ConstructionTestWorlds.withSecondReachableUnclaimed(ConstructionTestWorlds.state());
        state.countries().get(FIRST).setTaxRateBp(0);
        TurnResult probe = TurnPipeline.resolve(state, PACK);
        long cost = ConstructionPhase.gdpCost(
                gdpAfterEconomy(probe), PACK.buildings().colonization().costGdpBp(), 10_000);
        long netIncome = treasury(probe, FIRST) - state.countries().get(FIRST).treasury();
        state.countries().get(FIRST).setTreasury(cost - netIncome);

        TurnResult baseline = TurnPipeline.resolve(state, PACK);
        TurnResult result = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(
                        FIRST, List.of(new Order.Colonize(UNCLAIMED), new Order.Colonize(FAR)),
                        SECOND, List.of(new Order.Colonize(UNCLAIMED))));

        assertThat(reasons(result)).containsExactly("contested_target", "contested_target");
        GameEvent event = single(result, GameEvent.TYPE_COLONIZATION);
        assertThat(event.actors()).containsExactly(FIRST);
        assertThat(event.data()).containsEntry("province_id", FAR.value());
        assertThat(treasury(result, FIRST)).isEqualTo(treasury(baseline, FIRST) - cost);
    }

    @Test
    void brokeClaimantDoesNotContestAffordableClaim() {
        WorldState state = ConstructionTestWorlds.withFirstCoast(ConstructionTestWorlds.state());
        broke(state.countries().get(SECOND));
        TurnResult result = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(
                        FIRST, List.of(new Order.Colonize(UNCLAIMED)),
                        SECOND, List.of(new Order.Colonize(UNCLAIMED))));

        assertThat(reasons(result)).containsExactly("insufficient_funds");
        assertThat(single(result, GameEvent.TYPE_COLONIZATION).actors()).containsExactly(FIRST);
    }

    @Test
    void colonizationRngIsIsolatedFromOtherOrders() {
        WorldState state = ConstructionTestWorlds.withFirstCoast(ConstructionTestWorlds.state());
        TurnResult onlyColonize = resolve(state, FIRST, new Order.Colonize(UNCLAIMED));
        TurnResult withInvalidBuild = TurnPipeline.resolve(
                state,
                PACK,
                Map.of(FIRST, List.of(new Order.Build(SECOND_CAPITAL, MARKET), new Order.Colonize(UNCLAIMED))));

        // Ідентифікатори подій зсуваються через order_failed, тож порівнюємо зміст.
        assertThat(events(withInvalidBuild, GameEvent.TYPE_COLONIZATION).stream()
                        .map(GameEvent::data))
                .containsExactlyElementsOf(events(onlyColonize, GameEvent.TYPE_COLONIZATION).stream()
                        .map(GameEvent::data)
                        .toList());
    }

    @Test
    void projectInLostProvinceIsCancelledWithoutRefund() {
        WorldState state = ConstructionTestWorlds.state();
        state.provinces().get(UNCLAIMED).setOwner(FIRST);
        state.provinces().get(UNCLAIMED).setController(FIRST);
        addProject(state, FIRST, UNCLAIMED, ProjectKind.BUILD, MARKET, 3, false);
        state.provinces().get(UNCLAIMED).setOwner(SECOND);
        state.provinces().get(UNCLAIMED).setController(SECOND);
        TurnResult baseline = TurnPipeline.resolve(withoutProjects(state), PACK);
        TurnResult result = TurnPipeline.resolve(state, PACK);

        GameEvent cancelled = single(result, GameEvent.TYPE_CONSTRUCTION_CANCELLED);
        assertThat(cancelled.data()).containsEntry("building_id", "market");
        assertThat(result.newState().projects()).isEmpty();
        assertThat(result.newState().provinces().get(UNCLAIMED).buildings()).isEmpty();
        assertThat(treasury(result, FIRST)).isEqualTo(treasury(baseline, FIRST));
    }

    @Test
    void completionOutcomesFollowTheWheelAndTheRules() {
        TreeSet<String> rolledSeen = new TreeSet<>();
        TreeSet<String> resultSeen = new TreeSet<>();
        for (boolean delayed : List.of(false, true)) {
            for (boolean poor : List.of(false, true)) {
                for (long seed = 0; seed < SEEDS; seed++) {
                    WorldState state = ConstructionTestWorlds.state(seed);
                    if (poor) {
                        broke(state.countries().get(FIRST));
                    }
                    ConstructionProject project =
                            addProject(state, FIRST, FIRST_CAPITAL, ProjectKind.BUILD, MARKET, 0, delayed);
                    TurnResult baseline = TurnPipeline.resolve(withoutProjects(state), PACK);
                    TurnResult result = TurnPipeline.resolve(state, PACK);
                    GameEvent event = single(result, GameEvent.TYPE_CONSTRUCTION_COMPLETED);
                    String rolled = constructionRoll(result).resultSectorId();
                    String outcome = event.data().get("outcome");
                    rolledSeen.add(rolled);
                    resultSeen.add(outcome);
                    assertThat(outcome).isEqualTo(expected(rolled, delayed, poor));
                    WorldState next = result.newState();
                    boolean built =
                            next.provinces().get(FIRST_CAPITAL).buildings().contains(MARKET);
                    long extra = ConstructionPhase.overrunCost(
                            project, PACK.buildings().constructionWheel());
                    switch (outcome) {
                        case "success" -> {
                            assertThat(built).isTrue();
                            assertThat(next.projects()).isEmpty();
                            assertThat(treasury(result, FIRST)).isEqualTo(treasury(baseline, FIRST));
                        }
                        case "overrun" -> {
                            assertThat(built).isTrue();
                            assertThat(next.projects()).isEmpty();
                            assertThat(treasury(result, FIRST)).isEqualTo(treasury(baseline, FIRST) - extra);
                        }
                        case "delay" -> {
                            assertThat(built).isFalse();
                            ConstructionProject later = next.projects().get(project.seq());
                            assertThat(later.completesTurn()).isEqualTo(1);
                            assertThat(later.delayed()).isTrue();
                        }
                        case "failure" -> {
                            assertThat(built).isFalse();
                            assertThat(next.projects()).isEmpty();
                        }
                        default -> throw new AssertionError(outcome);
                    }
                    WorldInvariants.check(next);
                }
            }
        }
        assertThat(rolledSeen).containsExactlyInAnyOrder("success", "overrun", "delay", "failure");
        assertThat(resultSeen).containsExactlyInAnyOrder("success", "overrun", "delay", "failure");
    }

    @Test
    void developCityCompletionRaisesUrbanization() {
        for (long seed = 0; seed < 40; seed++) {
            WorldState state = ConstructionTestWorlds.state(seed);
            state.provinces().get(FIRST_CAPITAL).setUrbanization(2);
            addProject(state, FIRST, FIRST_CAPITAL, ProjectKind.DEVELOP_CITY, null, 0, false);
            TurnResult result = TurnPipeline.resolve(state, PACK);
            String outcome =
                    single(result, GameEvent.TYPE_CONSTRUCTION_COMPLETED).data().get("outcome");
            int level = result.newState().provinces().get(FIRST_CAPITAL).urbanization();
            assertThat(level).isEqualTo(outcome.equals("success") || outcome.equals("overrun") ? 3 : 2);
        }
    }

    @Test
    void projectNotDueThisYearIsLeftAlone() {
        WorldState state = ConstructionTestWorlds.state();
        ConstructionProject project = addProject(state, FIRST, FIRST_CAPITAL, ProjectKind.BUILD, MARKET, 2, false);
        TurnResult result = TurnPipeline.resolve(state, PACK);
        assertThat(events(result, GameEvent.TYPE_CONSTRUCTION_COMPLETED)).isEmpty();
        assertThat(result.newState().projects()).containsEntry(project.seq(), project);
    }

    private static String expected(String rolled, boolean delayed, boolean poor) {
        return switch (rolled) {
            case "delay" -> delayed ? "success" : "delay";
            case "overrun" -> !poor ? "overrun" : delayed ? "failure" : "delay";
            default -> rolled;
        };
    }

    private static RollRecord constructionRoll(TurnResult result) {
        return result.rolls().stream()
                .filter(roll -> roll.kind().equals(ConstructionWheel.KIND))
                .findFirst()
                .orElseThrow();
    }

    private static TurnResult assertReasons(
            WorldState state, CountryId country, List<Order> orders, String... reasons) {
        TurnResult result = TurnPipeline.resolve(state, PACK, Map.of(country, orders));
        assertThat(reasons(result)).containsExactly(reasons);
        return result;
    }

    private static List<String> reasons(TurnResult result) {
        return events(result, GameEvent.TYPE_ORDER_FAILED).stream()
                .map(event -> event.data().get("reason"))
                .toList();
    }

    private static TurnResult resolve(WorldState state, CountryId country, Order order) {
        return TurnPipeline.resolve(state, PACK, Map.of(country, List.of(order)));
    }

    private static List<GameEvent> events(TurnResult result, String type) {
        return result.events().stream()
                .filter(event -> event.type().equals(type))
                .toList();
    }

    private static GameEvent single(TurnResult result, String type) {
        List<GameEvent> found = events(result, type);
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private static long treasury(TurnResult result, CountryId country) {
        return result.newState().countries().get(country).treasury();
    }

    private static long gdpAfterEconomy(TurnResult result) {
        return result.newState().countries().get(FIRST).gdp();
    }

    private static Country withTreasury(Country country, long treasury) {
        Country copy = country.copy();
        copy.setTreasury(treasury);
        return copy;
    }

    private static WorldState withoutProjects(WorldState state) {
        WorldState copy = state.deepCopy();
        copy.projects().clear();
        return copy;
    }
}
