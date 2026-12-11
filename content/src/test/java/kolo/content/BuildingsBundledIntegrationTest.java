package kolo.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kolo.content.loader.ContentLoader;
import kolo.engine.content.BuildingId;
import kolo.engine.content.BuildingsDef;
import kolo.engine.content.ContentPack;
import kolo.engine.content.IdeologyId;
import org.junit.jupiter.api.Test;

/** Інтеграційний тест будівель на вбудованому контенті: форма даних, умови розміщення, ідеології вартості. */
class BuildingsBundledIntegrationTest {

    private static final ContentPack PACK = ContentLoader.loadBundled();
    private static final BuildingsDef BUILDINGS = PACK.buildings();

    @Test
    void urbanizationMatchesProposedBalance() {
        BuildingsDef.Urbanization urbanization = BUILDINGS.urbanization();

        assertThat(urbanization.thresholdsK()).containsExactly(100, 300, 800, 2000);
        assertThat(urbanization.capitalMin()).isEqualTo(3);
        assertThat(urbanization.slotsPerLevel()).isEqualTo(2);
        assertThat(urbanization.develop())
                .extracting(BuildingsDef.Develop::costGdpBp, BuildingsDef.Develop::years)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(100, 2),
                        org.assertj.core.groups.Tuple.tuple(200, 3),
                        org.assertj.core.groups.Tuple.tuple(400, 4),
                        org.assertj.core.groups.Tuple.tuple(800, 5));
        assertThat(urbanization.effectsPerLevel()).isEqualTo(new BuildingsDef.Effects(5, 1, 0, 2));
    }

    @Test
    void tenBuildingsWithRequirementsAndIdeologyDiscounts() {
        assertThat(BUILDINGS.buildings()).hasSize(10);
        assertThat(BUILDINGS.building(new BuildingId("mine")).requires()).isEqualTo(BuildingsDef.Requirement.DEPOSIT);
        assertThat(BUILDINGS.building(new BuildingId("trade_port")).requires())
                .isEqualTo(BuildingsDef.Requirement.COAST);
        assertThat(BUILDINGS.building(new BuildingId("factory")).ideologyBp(new IdeologyId("socialism")))
                .isEqualTo(8000);
        assertThat(BUILDINGS.building(new BuildingId("temple")).ideologyBp(new IdeologyId("theocracy")))
                .isEqualTo(7000);
        for (BuildingsDef.BuildingDef building : BUILDINGS.buildings()) {
            assertThat(building.costGdpBp()).isBetween(50, 300);
            assertThat(building.years()).isBetween(1, 4);
            for (IdeologyId ideology : building.ideologyCostBp().keySet()) {
                assertThat(PACK.ideologies()).containsKey(ideology);
            }
        }
    }

    @Test
    void wheelsMatchProposedBalance() {
        BuildingsDef.ConstructionWheelDef construction = BUILDINGS.constructionWheel();
        assertThat(construction.sectors())
                .extracting(BuildingsDef.Sector::id)
                .isEqualTo(BuildingsDef.CONSTRUCTION_SECTORS);
        assertThat(construction.sectors())
                .extracting(BuildingsDef.Sector::weight)
                .isEqualTo(List.of(800, 1200, 2000, 6000));
        assertThat(construction.overrunBp()).isEqualTo(3000);
        assertThat(construction.advantage()).isEqualTo(new BuildingsDef.ConstructionAdvantage(50, 4, 5, 1500, 5));

        BuildingsDef.ColonizationDef colonization = BUILDINGS.colonization();
        assertThat(colonization.sectors())
                .extracting(BuildingsDef.Sector::id)
                .isEqualTo(BuildingsDef.COLONIZATION_SECTORS);
        assertThat(colonization.sectors())
                .extracting(BuildingsDef.Sector::weight)
                .isEqualTo(List.of(1000, 2500, 1500, 5000));
        assertThat(colonization.costGdpBp()).isEqualTo(150);
        assertThat(colonization.minStability()).isEqualTo(40);
        assertThat(colonization.resistanceStability()).isEqualTo(5);
        assertThat(colonization.scandalInfluence()).isEqualTo(5);
        assertThat(colonization.scandalLegitimacy()).isEqualTo(5);
    }
}
