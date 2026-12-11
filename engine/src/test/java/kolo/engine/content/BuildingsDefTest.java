package kolo.engine.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import kolo.engine.error.ErrorCode;
import kolo.engine.error.ValidationException;
import kolo.engine.wheel.OutcomeTier;
import org.junit.jupiter.api.Test;

class BuildingsDefTest {

    private static final BuildingsDef VALID = TestPower.BUILDINGS;

    @Test
    void validDefinitionExposesBuildingsAndSectors() {
        assertThat(VALID.building(new BuildingId("mine")).requires()).isEqualTo(BuildingsDef.Requirement.DEPOSIT);
        assertThat(VALID.contains(new BuildingId("market"))).isTrue();
        assertThat(VALID.contains(new BuildingId("absent"))).isFalse();
        assertThat(VALID.constructionWheel().sector("overrun").tier()).isEqualTo(OutcomeTier.FAIL);
        assertThat(VALID.colonization().sector("scandal").tier()).isEqualTo(OutcomeTier.CRIT_FAIL);
        assertThat(VALID.urbanization().developFrom(1).years()).isEqualTo(2);
        assertThat(VALID.urbanization().developFrom(4).costGdpBp()).isEqualTo(800);
        assertThat(VALID.byId().firstKey()).isEqualTo(new BuildingId("market"));
    }

    @Test
    void ideologyCostDefaultsToNeutralAndIsReadFromMap() {
        TreeMap<IdeologyId, Integer> cost = new TreeMap<>();
        cost.put(new IdeologyId("socialism"), 8000);
        BuildingsDef.BuildingDef building = new BuildingsDef.BuildingDef(
                new BuildingId("factory"),
                "industry",
                150,
                2,
                BuildingsDef.Requirement.NONE,
                cost,
                BuildingsDef.Effects.ZERO);

        assertThat(building.ideologyBp(new IdeologyId("socialism"))).isEqualTo(8000);
        assertThat(building.ideologyBp(new IdeologyId("democracy"))).isEqualTo(10_000);
    }

    @Test
    void rejectsDuplicateBuildingIds() {
        List<BuildingsDef.BuildingDef> duplicated = new ArrayList<>(VALID.buildings());
        duplicated.add(VALID.buildings().get(0));

        assertCode(
                () -> new BuildingsDef(
                        VALID.urbanization(), duplicated, VALID.constructionWheel(), VALID.colonization()),
                ErrorCode.DUPLICATE_ID);
    }

    @Test
    void rejectsEmptyBuildings() {
        assertCode(
                () -> new BuildingsDef(
                        VALID.urbanization(), List.of(), VALID.constructionWheel(), VALID.colonization()),
                ErrorCode.EMPTY_COLLECTION);
    }

    @Test
    void rejectsThresholdsNotAscendingOrWrongLength() {
        List<BuildingsDef.Develop> develop = VALID.urbanization().develop();
        BuildingsDef.Effects effects = VALID.urbanization().effectsPerLevel();

        assertCode(
                () -> new BuildingsDef.Urbanization(List.of(100, 100, 800, 2000), 3, 2, develop, effects),
                ErrorCode.OUT_OF_ORDER);
        assertCode(
                () -> new BuildingsDef.Urbanization(List.of(100, 300, 800), 3, 2, develop, effects),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new BuildingsDef.Urbanization(List.of(100, 300, 800, 2000), 3, 2, develop.subList(0, 3), effects),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new BuildingsDef.Urbanization(List.of(100, 300, 800, 2000), 6, 2, develop, effects),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new BuildingsDef.Urbanization(List.of(100, 300, 800, 2000), 3, 0, develop, effects),
                ErrorCode.VALUE_OUT_OF_RANGE);
    }

    @Test
    void rejectsOutOfRangeBuildingValues() {
        assertCode(
                () -> new BuildingsDef.BuildingDef(
                        new BuildingId("x"),
                        "industry",
                        0,
                        1,
                        BuildingsDef.Requirement.NONE,
                        new TreeMap<>(),
                        BuildingsDef.Effects.ZERO),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(
                () -> new BuildingsDef.BuildingDef(
                        new BuildingId("x"),
                        "industry",
                        100,
                        0,
                        BuildingsDef.Requirement.NONE,
                        new TreeMap<>(),
                        BuildingsDef.Effects.ZERO),
                ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(() -> new BuildingsDef.Sector("failure", 0, OutcomeTier.FAIL, 5), ErrorCode.VALUE_OUT_OF_RANGE);
        assertCode(() -> new BuildingsDef.Sector("failure", 100, OutcomeTier.FAIL, 101), ErrorCode.VALUE_OUT_OF_RANGE);
    }

    @Test
    void rejectsSectorsWithDecreasingTierMissingOrReorderedIds() {
        List<BuildingsDef.Sector> good = VALID.constructionWheel().sectors();
        BuildingsDef.ConstructionAdvantage advantage = VALID.constructionWheel().advantage();

        List<BuildingsDef.Sector> decreasing = new ArrayList<>(good);
        decreasing.set(3, new BuildingsDef.Sector("success", 6000, OutcomeTier.FAIL, 80));
        assertCode(() -> new BuildingsDef.ConstructionWheelDef(decreasing, 3000, advantage), ErrorCode.OUT_OF_ORDER);

        assertCode(
                () -> new BuildingsDef.ConstructionWheelDef(good.subList(0, 3), 3000, advantage),
                ErrorCode.MISSING_DEFINITION);

        List<BuildingsDef.Sector> reordered = new ArrayList<>(good);
        reordered.set(0, good.get(1));
        reordered.set(1, good.get(0));
        assertCode(() -> new BuildingsDef.ConstructionWheelDef(reordered, 3000, advantage), ErrorCode.OUT_OF_ORDER);

        List<BuildingsDef.Sector> duplicated = new ArrayList<>(good);
        duplicated.set(1, good.get(0));
        assertCode(() -> new BuildingsDef.ConstructionWheelDef(duplicated, 3000, advantage), ErrorCode.DUPLICATE_ID);

        assertCode(() -> new BuildingsDef.ConstructionWheelDef(List.of(), 3000, advantage), ErrorCode.EMPTY_COLLECTION);
    }

    @Test
    void colonizationRequiresItsOwnSectorSet() {
        // Сектори колеса будівництва не підходять колонізації.
        assertCode(
                () -> new BuildingsDef.ColonizationDef(
                        150,
                        40,
                        VALID.constructionWheel().sectors(),
                        5,
                        5,
                        5,
                        VALID.colonization().advantage()),
                ErrorCode.MISSING_DEFINITION);
    }

    private static void assertCode(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        ValidationException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
